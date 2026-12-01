package com.example.util

import android.content.Context
import android.net.Uri
import android.util.Xml
import com.example.data.model.CustomerEntity
import com.example.data.model.ExpenseCategory
import com.example.data.model.ExpenseEntity
import com.example.data.model.PayableCategory
import com.example.data.model.PayableRecurrence
import com.example.data.model.PaymentMethodType
import com.example.data.model.PeriodFinancialSummary
import com.example.data.model.PosTransactionEntity
import com.example.data.model.ProductEntity
import com.example.data.model.ReportModality
import com.example.data.model.SupplierEntity
import com.example.data.model.SupplierInvoiceEntity
import com.example.data.model.TransactionType
import com.example.data.model.computePeriodFinancialSummary
import com.example.data.model.computeTransactionProductsSold
import com.example.data.model.computeTransactionRealReceivedExact
import com.example.data.model.effectiveCustomerPendingDebtUsd
import com.example.data.model.newChemaId
import com.example.data.model.normalizeInventoryText
import com.example.data.model.roundBs
import com.example.data.model.roundUsd2
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

sealed class ExcelCell {
    data class Text(val value: String) : ExcelCell()
    data class Num(val value: Double) : ExcelCell()
}

data class ImportedProductPreview(
    val barcode: String,
    val description: String,
    val stock: Double,
    val unitCostUsd: Double,
    val profitPercent: Double,
    val salePriceUsd: Double,
    val retailPercent: Double,
    val retailPriceUsd: Double,
    val minStock: Double = 2.0,
    val soldByWeight: Boolean = false,
    val category: String = "",
    val isUpdate: Boolean = false,
    val observation: String = ""
)

data class ExcelImportSummary(
    val totalProcessed: Int,
    val createdCount: Int,
    val updatedCount: Int,
    val warningCount: Int,
    val observations: List<String>
)

object ExcelHelper {

    fun parseProductsFromUri(context: Context, uri: Uri): Result<List<ImportedProductPreview>> = runCatching {
        val fileName = uri.lastPathSegment?.lowercase(Locale.getDefault()) ?: ""
        val mime = context.contentResolver.getType(uri)?.lowercase(Locale.getDefault()) ?: ""
        val rows: List<List<String>> = if (fileName.endsWith(".csv") || mime.contains("csv") || mime.contains("text")) {
            context.contentResolver.openInputStream(uri)?.use { input ->
                parseCsvRows(BufferedReader(InputStreamReader(input)).readLines())
            } ?: emptyList()
        } else {
            context.contentResolver.openInputStream(uri)?.use { input ->
                parseXlsxRows(input.readBytes())
            } ?: emptyList()
        }

        if (rows.isEmpty()) error("El archivo está vacío o no pudo leerse.")

        // Detect header row
        var headerIdx = 0
        for (i in 0 until minOf(5, rows.size)) {
            val joined = rows[i].joinToString(" ").uppercase(Locale.getDefault())
            if (joined.contains("CODIGO") || joined.contains("DESCRIP") || joined.contains("PRECIO")) {
                headerIdx = i
                break
            }
        }

        val headers = rows[headerIdx].map { normalizeHeader(it) }
        val colCode = findCol(headers, "CODIGO", "COD", "BARCODE", "SKU")
        val colDesc = findCol(headers, "DESCRIPCION", "DESCRIP", "PRODUCTO", "NOMBRE")
        val colStock = findCol(headers, "STOCK", "ENTRADA", "CANTIDAD", "EXISTENCIA")
        val colMinStock = findCol(headers, "STOCK_MINIMO", "STOCK MIN", "MINIMO", "MIN")
        val colCost = findCol(headers, "COSTO_USD", "COSTO U$", "COSTO U", "COSTO", "COST")
        val colProfit = findCol(headers, "GANANCIA_PCT", "% G", "%G", "GANANCIA", "MARGEN")
        val colSale = findCol(headers, "PRECIO_VENTA_USD", "PRECIO V $", "PRECIO V", "PRECIO VENTA", "PVP")
        val colRetailPct = findCol(headers, "DETAL_PCT", "% D", "%D", "DETAL %")
        val colRetailPrice = findCol(headers, "PRECIO_DETAL_USD", "PRECIO DE $", "PRECIO DE", "PRECIO DETAL", "DETAL")
        val colCategory = findCol(headers, "CATEGORIA", "RUBRO", "DEPARTAMENTO", "CATEGORY")

        val result = mutableListOf<ImportedProductPreview>()
        for (r in (headerIdx + 1) until rows.size) {
            val row = rows[r]
            if (row.all { it.isBlank() }) continue
            val rawDesc = row.getOrNull(if (colDesc >= 0) colDesc else 1)?.trim().orEmpty()
            val rawCode = row.getOrNull(if (colCode >= 0) colCode else 0)?.trim().orEmpty()
            if (rawDesc.isBlank() && rawCode.isBlank()) continue

            val notes = mutableListOf<String>()
            val code = if (rawCode.isBlank()) {
                notes.add("Código autogenerado")
                "GEN-$r"
            } else normalizeInventoryText(rawCode)
            val desc = if (rawDesc.isBlank()) {
                notes.add("Descripción asignada por código")
                normalizeInventoryText("PRODUCTO $code")
            } else normalizeInventoryText(rawDesc)
            val stock = parseNum(row.getOrNull(if (colStock >= 0) colStock else 2)).coerceAtLeast(0.0)
            val minStock = if (colMinStock >= 0) parseNum(row.getOrNull(colMinStock)).coerceAtLeast(0.0) else 2.0
            val cost = parseNum(row.getOrNull(if (colCost >= 0) colCost else 4)).coerceAtLeast(0.0)
            val profitPct = parseNum(row.getOrNull(if (colProfit >= 0) colProfit else 5)).let {
                if (it <= 0.0 && cost > 0.0) 30.0 else it
            }
            var sale = parseNum(row.getOrNull(if (colSale >= 0) colSale else 6)).coerceAtLeast(0.0)
            if (sale <= 0.0 && cost > 0.0) {
                sale = roundUsd2(cost * (1.0 + profitPct / 100.0))
                notes.add("Precio venta calculado")
            }
            if (sale <= 0.0) {
                notes.add("Precio venta en $0.00")
            }
            val retailPct = parseNum(row.getOrNull(if (colRetailPct >= 0) colRetailPct else 7)).let {
                if (it <= 0.0) profitPct else it
            }
            var retail = parseNum(row.getOrNull(if (colRetailPrice >= 0) colRetailPrice else 8)).coerceAtLeast(0.0)
            if (retail <= 0.0) {
                retail = if (cost > 0.0) roundUsd2(cost * (1.0 + retailPct / 100.0)) else sale
            }

            val category = if (colCategory >= 0) {
                row.getOrNull(colCategory)?.trim().orEmpty().let { if (it.isNotBlank()) normalizeInventoryText(it) else "" }
            } else ""

            result.add(
                ImportedProductPreview(
                    barcode = code,
                    description = desc,
                    stock = stock,
                    unitCostUsd = roundUsd2(cost),
                    profitPercent = roundUsd2(profitPct),
                    salePriceUsd = roundUsd2(sale),
                    retailPercent = roundUsd2(retailPct),
                    retailPriceUsd = roundUsd2(retail),
                    minStock = minStock,
                    soldByWeight = desc.contains("KG", ignoreCase = true) || desc.contains("PESO", ignoreCase = true),
                    category = category,
                    observation = notes.joinToString(" · ")
                )
            )
        }
        result
    }

    fun annotateAgainstExisting(
        previews: List<ImportedProductPreview>,
        existingProducts: List<ProductEntity>
    ): List<ImportedProductPreview> {
        val byCode = existingProducts.associateBy { it.barcode.trim().lowercase(Locale.getDefault()) }
        return previews.map { item ->
            val exists = byCode.containsKey(item.barcode.trim().lowercase(Locale.getDefault()))
            item.copy(isUpdate = exists)
        }
    }

    fun exportInventoryTemplateXlsx(context: Context): File {
        val templateRows = listOf(
            listOf(
                "CODIGO",
                "DESCRIPCION",
                "STOCK",
                "STOCK_MINIMO",
                "COSTO_USD",
                "GANANCIA_PCT",
                "PRECIO_VENTA_USD",
                "DETAL_PCT",
                "PRECIO_DETAL_USD",
                "CATEGORIA"
            ),
            listOf("7591234000112", "Harina PAN 1Kg", "40", "10", "0.95", "30", "1.24", "35", "1.28", "VIVERES"),
            listOf("7591234000228", "Arroz Blanco Premium 1Kg", "25", "8", "1.10", "30", "1.43", "35", "1.49", "VIVERES"),
            listOf("KG-QUESO-01", "Queso Blanco Duro KG", "12.500", "3", "4.20", "32", "5.54", "38", "5.80", "CHARCUTERIA")
        )
        val guideRows = listOf(
            listOf("COLUMNA", "OBLIGATORIO", "FORMATO / EJEMPLO", "DESCRIPCION Y REGLAS"),
            listOf("CODIGO", "SI", "7591234000112 o PROD-01", "Código de barras o SKU único. Si ya existe en CHEMA, actualiza el producto."),
            listOf("DESCRIPCION", "SI", "Harina PAN 1Kg", "Nombre comercial. Si incluye 'KG' o 'PESO', se marca venta por peso."),
            listOf("STOCK", "SI", "40 o 12.500", "Cantidad disponible en inventario (admite decimales para kilos)."),
            listOf("STOCK_MINIMO", "NO", "10", "Nivel de alerta de stock bajo. Por defecto 2."),
            listOf("COSTO_USD", "NO", "0.95", "Costo unitario en dólares ($)."),
            listOf("GANANCIA_PCT", "NO", "30", "Porcentaje de ganancia base sobre el costo (por defecto 30%)."),
            listOf("PRECIO_VENTA_USD", "NO", "1.24", "Precio de venta al público en $. Si se deja en 0, se calcula con COSTO + GANANCIA_PCT."),
            listOf("DETAL_PCT", "NO", "35", "Porcentaje de ganancia para modo Detal."),
            listOf("PRECIO_DETAL_USD", "NO", "1.28", "Precio alternativo en modo Detal ($). Si se deja en 0, usa DETAL_PCT o PRECIO_VENTA_USD."),
            listOf("CATEGORIA", "NO", "VIVERES", "Categoría opcional para agrupar y filtrar lista de precios.")
        )
        val outFile = File(context.cacheDir, "Plantilla_Inventario_CHEMA.xlsx")
        writeMultiSheetXlsx(
            file = outFile,
            sheets = listOf(
                "Plantilla_Inventario" to templateRows,
                "Guia_Llenado" to guideRows
            )
        )
        return outFile
    }

    fun toProductEntities(
        previews: List<ImportedProductPreview>,
        existingProducts: List<ProductEntity>,
        businessId: String
    ): List<ProductEntity> {
        val byCode = existingProducts.associateBy { it.barcode.trim().lowercase(Locale.getDefault()) }
        val now = System.currentTimeMillis()
        return previews.map { p ->
            val match = byCode[p.barcode.trim().lowercase(Locale.getDefault())]
            ProductEntity(
                id = match?.id ?: newChemaId("prod"),
                businessId = businessId,
                barcode = normalizeInventoryText(p.barcode),
                description = normalizeInventoryText(p.description),
                stock = if (match != null) p.stock else p.stock,
                minStock = p.minStock,
                unitCostUsd = p.unitCostUsd,
                profitPercent = p.profitPercent,
                salePriceUsd = p.salePriceUsd,
                retailPercent = p.retailPercent,
                retailPriceUsd = p.retailPriceUsd,
                soldByWeight = match?.soldByWeight ?: p.soldByWeight,
                category = p.category.ifBlank { match?.category.orEmpty() },
                createdAtMillis = match?.createdAtMillis ?: now,
                updatedAtMillis = now
            )
        }
    }

    fun exportInventoryXlsx(
        context: Context,
        businessName: String,
        bcvRate: Double,
        products: List<ProductEntity>
    ): File {
        val headers = listOf(
            "CODIGO", "DESCRIPCION", "CATEGORIA", "STOCK", "STOCK MIN", "COSTO U$",
            "COSTO TOTAL$", "% G", "PRECIO V $", "PRECIO V BS", "% D", "PRECIO DE $", "PRECIO DE BS"
        ).map { ExcelCell.Text(it) }
        val rows = mutableListOf<List<ExcelCell>>(headers)
        products.forEach { p ->
            rows.add(
                listOf(
                    ExcelCell.Text(p.barcode),
                    ExcelCell.Text(p.description),
                    ExcelCell.Text(p.category),
                    ExcelCell.Num(p.stock),
                    ExcelCell.Num(p.minStock),
                    ExcelCell.Num(roundUsd2(p.unitCostUsd)),
                    ExcelCell.Num(roundUsd2(p.unitCostUsd * p.stock)),
                    ExcelCell.Num(roundUsd2(p.profitPercent)),
                    ExcelCell.Num(roundUsd2(p.salePriceUsd)),
                    ExcelCell.Num(roundBs(p.salePriceUsd, bcvRate).toDouble()),
                    ExcelCell.Num(roundUsd2(p.retailPercent)),
                    ExcelCell.Num(roundUsd2(p.retailPriceUsd)),
                    ExcelCell.Num(roundBs(p.retailPriceUsd, bcvRate).toDouble())
                )
            )
        }
        val outFile = File(context.cacheDir, "Inventario_${sanitizeName(businessName)}_${System.currentTimeMillis()}.xlsx")
        writeTypedMultiSheetXlsx(outFile, listOf("Inventario" to rows))
        return outFile
    }

    fun exportPriceListXlsx(
        context: Context,
        businessName: String,
        bcvRate: Double,
        products: List<ProductEntity>,
        includeBarcode: Boolean = true,
        filterLabel: String = "Catálogo"
    ): File {
        val sorted = products.sortedBy { it.description.lowercase(Locale.getDefault()) }
        val rows = mutableListOf<List<ExcelCell>>()
        rows.add(listOf(ExcelCell.Text("LISTA DE PRECIOS - $businessName")))
        rows.add(
            listOf(
                ExcelCell.Text("Filtro: $filterLabel"),
                ExcelCell.Text("Tasa BCV (Bs/$):"),
                ExcelCell.Num(roundUsd2(bcvRate))
            )
        )
        rows.add(emptyList())
        val headers = buildList {
            if (includeBarcode) add(ExcelCell.Text("CODIGO"))
            add(ExcelCell.Text("PRODUCTO"))
            add(ExcelCell.Text("CATEGORIA"))
            add(ExcelCell.Text("STOCK"))
            add(ExcelCell.Text("PRECIO VENTA $"))
            add(ExcelCell.Text("PRECIO VENTA Bs"))
            add(ExcelCell.Text("PRECIO DETAL $"))
            add(ExcelCell.Text("PRECIO DETAL Bs"))
        }
        rows.add(headers)
        sorted.forEach { p ->
            val ventaUsd = roundUsd2(p.salePriceUsd)
            val detalUsd = roundUsd2(if (p.retailPriceUsd > 0.0) p.retailPriceUsd else p.salePriceUsd)
            rows.add(
                buildList {
                    if (includeBarcode) add(ExcelCell.Text(p.barcode))
                    add(ExcelCell.Text(p.description + if (p.soldByWeight) " (x KG)" else ""))
                    add(ExcelCell.Text(p.category))
                    add(ExcelCell.Num(p.stock))
                    add(ExcelCell.Num(ventaUsd))
                    add(ExcelCell.Num(roundBs(ventaUsd, bcvRate).toDouble()))
                    add(ExcelCell.Num(detalUsd))
                    add(ExcelCell.Num(roundBs(detalUsd, bcvRate).toDouble()))
                }
            )
        }
        val outFile = File(context.cacheDir, "Lista_Precios_${sanitizeName(businessName)}_${System.currentTimeMillis()}.xlsx")
        writeTypedMultiSheetXlsx(outFile, listOf("Lista Precios" to rows))
        return outFile
    }

    fun exportDailyClosingXlsx(
        context: Context,
        businessName: String,
        dateKey: String,
        summary: PeriodFinancialSummary,
        modality: ReportModality = ReportModality.COMPLETE
    ): File {
        val sheets = buildFinancialReportSheets(
            businessName = businessName,
            title = "CIERRE DIARIO DE CAJA",
            periodLabel = dateKey,
            summary = summary,
            modality = modality
        )
        val outFile = File(context.cacheDir, "Cierre_${sanitizeName(businessName)}_${dateKey}.xlsx")
        writeTypedMultiSheetXlsx(outFile, sheets)
        return outFile
    }

    fun exportMonthlyReportXlsx(
        context: Context,
        businessName: String,
        periodLabel: String,
        transactions: List<PosTransactionEntity>,
        expenses: List<ExpenseEntity> = emptyList(),
        bcvRate: Double = 1.0,
        modality: ReportModality = ReportModality.COMPLETE,
        summary: PeriodFinancialSummary? = null
    ): File {
        val resolvedSummary = summary ?: computePeriodFinancialSummary(
            transactions = transactions,
            expenses = expenses,
            fallbackBcvRate = bcvRate,
            periodLabel = periodLabel
        )
        val sheets = buildFinancialReportSheets(
            businessName = businessName,
            title = "REPORTE DE VENTAS",
            periodLabel = periodLabel,
            summary = resolvedSummary,
            modality = modality
        )
        val outFile = File(context.cacheDir, "Reporte_${sanitizeName(businessName)}_${sanitizeName(periodLabel)}.xlsx")
        writeTypedMultiSheetXlsx(outFile, sheets)
        return outFile
    }

    fun exportCustomersXlsx(
        context: Context,
        businessName: String,
        bcvRate: Double,
        customers: List<CustomerEntity>,
        transactions: List<PosTransactionEntity> = emptyList()
    ): File {
        val headers = listOf(
            "CEDULA / RIF", "NOMBRE / RAZON SOCIAL", "TELEFONO",
            "DIRECCION", "DEUDA PENDIENTE $", "DEUDA PENDIENTE Bs", "NOTAS", "ESTADO"
        ).map { ExcelCell.Text(it) }
        val rows = mutableListOf<List<ExcelCell>>(headers)
        customers.sortedBy { it.name.lowercase(Locale.getDefault()) }.forEach { c ->
            val debtUsd = if (transactions.isNotEmpty()) {
                effectiveCustomerPendingDebtUsd(c, transactions)
            } else {
                roundUsd2(c.pendingDebtUsd)
            }
            rows.add(
                listOf(
                    ExcelCell.Text(c.docId),
                    ExcelCell.Text(c.name),
                    ExcelCell.Text(c.phone),
                    ExcelCell.Text(c.address),
                    ExcelCell.Num(debtUsd),
                    ExcelCell.Num(roundBs(debtUsd, bcvRate).toDouble()),
                    ExcelCell.Text(c.notes),
                    ExcelCell.Text(if (c.active) "Activo" else "Archivado")
                )
            )
        }
        val outFile = File(context.cacheDir, "Clientes_${sanitizeName(businessName)}_${System.currentTimeMillis()}.xlsx")
        writeTypedMultiSheetXlsx(outFile, listOf("Clientes" to rows))
        return outFile
    }

    fun exportSuppliersXlsx(
        context: Context,
        businessName: String,
        bcvRate: Double,
        suppliers: List<SupplierEntity>,
        invoices: List<SupplierInvoiceEntity>,
        effectiveRemaining: (SupplierInvoiceEntity) -> Double
    ): File {
        val headers = listOf(
            "PROVEEDOR / EMPRESA", "RIF", "TELEFONO", "CONTACTO",
            "DIRECCION", "FACTURAS", "SALDO PENDIENTE $", "SALDO PENDIENTE Bs", "NOTAS", "ESTADO"
        ).map { ExcelCell.Text(it) }
        val rows = mutableListOf<List<ExcelCell>>(headers)
        suppliers.sortedBy { it.name.lowercase(Locale.getDefault()) }.forEach { s ->
            val supInvs = invoices.filter {
                PayableCategory.fromRaw(it.payableCategory) == PayableCategory.SUPPLIER &&
                    (it.supplierId == s.id || it.supplierName.equals(s.name, ignoreCase = true))
            }
            val openBal = roundUsd2(supInvs.sumOf { effectiveRemaining(it) })
            rows.add(
                listOf(
                    ExcelCell.Text(s.name),
                    ExcelCell.Text(s.rif),
                    ExcelCell.Text(s.phone),
                    ExcelCell.Text(s.contactName),
                    ExcelCell.Text(s.address),
                    ExcelCell.Num(supInvs.size.toDouble()),
                    ExcelCell.Num(openBal),
                    ExcelCell.Num(roundBs(openBal, bcvRate).toDouble()),
                    ExcelCell.Text(s.notes),
                    ExcelCell.Text(if (s.active) "Activo" else "Archivado")
                )
            )
        }
        val outFile = File(context.cacheDir, "Proveedores_${sanitizeName(businessName)}_${System.currentTimeMillis()}.xlsx")
        writeTypedMultiSheetXlsx(outFile, listOf("Proveedores" to rows))
        return outFile
    }

    fun exportPayablesXlsx(
        context: Context,
        businessName: String,
        bcvRate: Double,
        openInvoices: List<SupplierInvoiceEntity>,
        effectiveRemaining: (SupplierInvoiceEntity) -> Double
    ): File {
        val df = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())
        val headers = listOf(
            "CATEGORIA", "PROVEEDOR / ACREEDOR", "FACTURA / REF", "FRECUENCIA",
            "EMISION", "VENCIMIENTO", "TOTAL $", "ABONADO $", "PENDIENTE $", "PENDIENTE Bs", "ORIGEN", "NOTAS"
        ).map { ExcelCell.Text(it) }
        val rows = mutableListOf<List<ExcelCell>>(headers)
        openInvoices.forEach { inv ->
            val remUsd = roundUsd2(effectiveRemaining(inv))
            rows.add(
                listOf(
                    ExcelCell.Text(PayableCategory.fromRaw(inv.payableCategory).label),
                    ExcelCell.Text(inv.supplierName),
                    ExcelCell.Text(inv.invoiceNumber),
                    ExcelCell.Text(PayableRecurrence.fromRaw(inv.recurrence).label),
                    ExcelCell.Text(df.format(Date(inv.invoiceDateMillis))),
                    ExcelCell.Text(if (inv.dueDateMillis > 0L) df.format(Date(inv.dueDateMillis)) else ""),
                    ExcelCell.Num(roundUsd2(inv.totalUsd)),
                    ExcelCell.Num(roundUsd2(inv.paidUsd)),
                    ExcelCell.Num(remUsd),
                    ExcelCell.Num(roundBs(remUsd, bcvRate).toDouble()),
                    ExcelCell.Text(if (inv.manualPayable) "Manual" else "Compra"),
                    ExcelCell.Text(inv.notes)
                )
            )
        }
        val outFile = File(context.cacheDir, "Cuentas_Por_Pagar_${sanitizeName(businessName)}_${System.currentTimeMillis()}.xlsx")
        writeTypedMultiSheetXlsx(outFile, listOf("Por Pagar" to rows))
        return outFile
    }

    private fun buildFinancialReportSheets(
        businessName: String,
        title: String,
        periodLabel: String,
        summary: PeriodFinancialSummary,
        modality: ReportModality
    ): List<Pair<String, List<List<ExcelCell>>>> {
        val df = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
        val sheets = mutableListOf<Pair<String, List<List<ExcelCell>>>>()

        if (modality == ReportModality.SUMMARY || modality == ReportModality.COMPLETE) {
            val sRows = mutableListOf<List<ExcelCell>>()
            sRows.add(listOf(ExcelCell.Text("$title - $businessName")))
            sRows.add(
                listOf(
                    ExcelCell.Text("Período:"),
                    ExcelCell.Text(periodLabel),
                    ExcelCell.Text("Modalidad:"),
                    ExcelCell.Text(modality.label),
                    ExcelCell.Text("Tasa BCV (Bs/$):"),
                    ExcelCell.Num(roundUsd2(summary.bcvRate))
                )
            )
            sRows.add(emptyList())
            sRows.add(listOf(ExcelCell.Text("RESUMEN FINANCIERO CONSOLIDADO"), ExcelCell.Text("MONTO USD ($)"), ExcelCell.Text("MONTO Bs")))
            sRows.add(listOf(ExcelCell.Text("Total Vendido en Productos"), ExcelCell.Num(summary.totalProductsSoldUsd), ExcelCell.Num(summary.totalProductsSoldBs.toDouble())))
            sRows.add(listOf(ExcelCell.Text("Total Real Recibido / Entrante (${summary.salesTransactions.size} ops)"), ExcelCell.Num(summary.totalIncomeUsd), ExcelCell.Num(summary.totalIncomeBsExact)))
            sRows.add(listOf(ExcelCell.Text("Vueltos Entregados"), ExcelCell.Num(summary.totalChangeUsd), ExcelCell.Num(summary.totalChangeBsExact)))
            sRows.add(listOf(ExcelCell.Text("Egresos / Gastos (${summary.expenses.size})"), ExcelCell.Num(summary.totalExpensesUsd), ExcelCell.Num(summary.totalExpensesBs.toDouble())))
            sRows.add(listOf(ExcelCell.Text("SALDO NETO REAL"), ExcelCell.Num(summary.netCashUsd), ExcelCell.Num(summary.netCashBsExact)))

            sRows.add(emptyList())
            sRows.add(listOf(ExcelCell.Text("DESGLOSE POR METODO DE PAGO (REAL RECIBIDO)"), ExcelCell.Text("MONEDA"), ExcelCell.Text("MONTO ORIGINAL"), ExcelCell.Text("EQUIV. USD ($)"), ExcelCell.Text("EQUIV. Bs")))
            summary.methodBreakdowns.forEach { m ->
                sRows.add(
                    listOf(
                        ExcelCell.Text(m.label),
                        ExcelCell.Text(m.currency),
                        ExcelCell.Num(m.amountOriginal),
                        ExcelCell.Num(m.amountUsdEq),
                        ExcelCell.Num(if (m.currency == "BS") m.amountOriginal else m.amountBsEq.toDouble())
                    )
                )
            }

            if (summary.pagoMovilBankBreakdowns.isNotEmpty()) {
                sRows.add(emptyList())
                sRows.add(listOf(ExcelCell.Text("TOTALES POR BANCO PAGO MOVIL"), ExcelCell.Text("TOTAL Bs"), ExcelCell.Text("EQUIV. USD ($)")))
                summary.pagoMovilBankBreakdowns.forEach { b ->
                    sRows.add(listOf(ExcelCell.Text("PM ${b.bankName}"), ExcelCell.Num(b.amountBsExact), ExcelCell.Num(b.amountUsdEq)))
                }
            }

            if (summary.posBankBreakdowns.isNotEmpty()) {
                sRows.add(emptyList())
                sRows.add(listOf(ExcelCell.Text("TOTALES POR BANCO PUNTO DE VENTA (POS)"), ExcelCell.Text("TOTAL Bs"), ExcelCell.Text("EQUIV. USD ($)")))
                summary.posBankBreakdowns.forEach { b ->
                    sRows.add(listOf(ExcelCell.Text("Punto ${b.bankName}"), ExcelCell.Num(b.amountBsExact), ExcelCell.Num(b.amountUsdEq)))
                }
            }

            val soldMap = linkedMapOf<String, Triple<String, Double, Double>>()
            summary.salesTransactions
                .filter { it.txType != TransactionType.CREDIT_PAYMENT.name }
                .forEach { tx ->
                    tx.items.forEach { line ->
                        val key = line.description
                        val prev = soldMap[key] ?: Triple(line.barcode, 0.0, 0.0)
                        soldMap[key] = Triple(prev.first, prev.second + line.quantity, prev.third + line.totalUsd)
                    }
                }
            if (soldMap.isNotEmpty()) {
                sRows.add(emptyList())
                sRows.add(listOf(ExcelCell.Text("RESUMEN DE INVENTARIO VENDIDO"), ExcelCell.Text("CODIGO"), ExcelCell.Text("CANTIDAD / PESO"), ExcelCell.Text("TOTAL USD ($)")))
                soldMap.entries.sortedByDescending { it.value.third }.forEach { (desc, data) ->
                    sRows.add(
                        listOf(
                            ExcelCell.Text(desc),
                            ExcelCell.Text(data.first),
                            ExcelCell.Num(data.second),
                            ExcelCell.Num(roundUsd2(data.third))
                        )
                    )
                }
            }

            sheets.add("Resumen" to sRows)
        }

        if (modality == ReportModality.DETAILED || modality == ReportModality.COMPLETE) {
            val headers = listOf(
                "FECHA / HORA", "NRO FACTURA", "TIPO", "CLIENTE", "VENDEDOR",
                "PRODUCTO", "CANTIDAD / PESO", "PRECIO U$", "SUBTOTAL LINEA $",
                "TOTAL PRODUCTOS OP $", "TOTAL PRODUCTOS OP Bs",
                "REAL RECIBIDO OP $", "REAL RECIBIDO OP Bs",
                "DESCUENTO $", "METODOS DE PAGO Y BANCOS", "VUELTOS", "NOTAS"
            ).map { ExcelCell.Text(it) }
            val dRows = mutableListOf<List<ExcelCell>>(headers)

            summary.allTransactions.forEach { tx ->
                val txTypeLabel = TransactionType.fromRaw(tx.txType).label
                val (prodUsd, prodBs) = computeTransactionProductsSold(tx)
                val (recUsd, recBsExact) = computeTransactionRealReceivedExact(tx)
                val paymentDesc = tx.payments.joinToString(" | ") { p ->
                    val lbl = PaymentMethodType.fromRaw(p.method).label
                    val bankPart = if (p.bank.isNotBlank()) " (${p.bank})" else ""
                    val refPart = if (p.reference.isNotBlank()) " Ref:${p.reference}" else ""
                    "$lbl$bankPart: ${String.format(Locale.US, "%.2f", p.amountOriginal)} ${p.currency}$refPart"
                }.ifBlank { if (tx.creditRemainingUsd > 0.005) "A Crédito (${String.format(Locale.US, "%.2f", tx.creditRemainingUsd)})" else "" }
                val changeDesc = tx.changes.joinToString(" | ") { ch ->
                    "${ch.method}: ${String.format(Locale.US, "%.2f", ch.amountOriginal)} ${ch.currency}"
                }
                val dateStr = df.format(Date(tx.createdAtMillis))
                val docNum = "#${tx.controlNumber}${tx.suffix}"
                val custLabel = tx.customerName.ifBlank { "Contado" }

                if (tx.items.isEmpty()) {
                    dRows.add(
                        listOf(
                            ExcelCell.Text(dateStr),
                            ExcelCell.Text(docNum),
                            ExcelCell.Text(txTypeLabel),
                            ExcelCell.Text(custLabel),
                            ExcelCell.Text(tx.employeeName),
                            ExcelCell.Text(tx.notes.ifBlank { txTypeLabel }),
                            ExcelCell.Num(1.0),
                            ExcelCell.Num(roundUsd2(tx.totalUsd)),
                            ExcelCell.Num(roundUsd2(tx.totalUsd)),
                            ExcelCell.Num(roundUsd2(prodUsd)),
                            ExcelCell.Num(prodBs.toDouble()),
                            ExcelCell.Num(roundUsd2(recUsd)),
                            ExcelCell.Num(recBsExact),
                            ExcelCell.Num(roundUsd2(tx.discountUsd)),
                            ExcelCell.Text(paymentDesc),
                            ExcelCell.Text(changeDesc),
                            ExcelCell.Text(tx.notes)
                        )
                    )
                } else {
                    tx.items.forEachIndexed { index, item ->
                        dRows.add(
                            listOf(
                                ExcelCell.Text(dateStr),
                                ExcelCell.Text(docNum),
                                ExcelCell.Text(txTypeLabel),
                                ExcelCell.Text(custLabel),
                                ExcelCell.Text(tx.employeeName),
                                ExcelCell.Text(item.description),
                                ExcelCell.Num(item.quantity),
                                ExcelCell.Num(roundUsd2(item.unitPriceUsd)),
                                ExcelCell.Num(roundUsd2(item.totalUsd)),
                                ExcelCell.Num(if (index == 0) roundUsd2(prodUsd) else 0.0),
                                ExcelCell.Num(if (index == 0) prodBs.toDouble() else 0.0),
                                ExcelCell.Num(if (index == 0) roundUsd2(recUsd) else 0.0),
                                ExcelCell.Num(if (index == 0) recBsExact else 0.0),
                                ExcelCell.Num(if (index == 0) roundUsd2(tx.discountUsd) else 0.0),
                                ExcelCell.Text(if (index == 0) paymentDesc else ""),
                                ExcelCell.Text(if (index == 0) changeDesc else ""),
                                ExcelCell.Text(if (index == 0) tx.notes else "")
                            )
                        )
                    }
                }
            }
            sheets.add("Operaciones" to dRows)

            if (summary.expenses.isNotEmpty()) {
                val eHeaders = listOf(
                    "FECHA", "CATEGORIA", "DESCRIPCION", "METODO", "REFERENCIA", "MONTO USD ($)", "MONTO Bs"
                ).map { ExcelCell.Text(it) }
                val eRows = mutableListOf<List<ExcelCell>>(eHeaders)
                summary.expenses.forEach { exp ->
                    eRows.add(
                        listOf(
                            ExcelCell.Text(exp.dateKey),
                            ExcelCell.Text(ExpenseCategory.fromRaw(exp.category).label),
                            ExcelCell.Text(exp.description),
                            ExcelCell.Text(exp.paymentMethod),
                            ExcelCell.Text(exp.reference),
                            ExcelCell.Num(roundUsd2(exp.amountUsd)),
                            ExcelCell.Num(exp.amountBs.toDouble())
                        )
                    )
                }
                sheets.add("Egresos" to eRows)
            }
        }

        return sheets
    }

    private fun normalizeHeader(raw: String): String =
        raw.trim().uppercase(Locale.getDefault()).replace("\\s+".toRegex(), " ")

    private fun findCol(headers: List<String>, vararg aliases: String): Int {
        for (alias in aliases) {
            val exact = headers.indexOfFirst { it == alias }
            if (exact >= 0) return exact
        }
        for (alias in aliases) {
            val partial = headers.indexOfFirst { it.contains(alias) }
            if (partial >= 0) return partial
        }
        return -1
    }

    private fun parseNum(raw: String?): Double {
        if (raw.isNullOrBlank()) return 0.0
        val clean = raw.trim().replace("$", "").replace("%", "").replace("Bs", "", true).trim()
        val normalized = if (clean.contains(",") && !clean.contains(".")) {
            clean.replace(",", ".")
        } else if (clean.contains(",") && clean.contains(".")) {
            clean.replace(".", "").replace(",", ".")
        } else clean
        return normalized.toDoubleOrNull() ?: 0.0
    }

    private fun parseCsvRows(lines: List<String>): List<List<String>> {
        if (lines.isEmpty()) return emptyList()
        val sep = if (lines.first().count { it == ';' } > lines.first().count { it == ',' }) ';' else ','
        return lines.map { line ->
            val cells = mutableListOf<String>()
            val sb = StringBuilder()
            var inQuotes = false
            for (ch in line) {
                when {
                    ch == '"' -> inQuotes = !inQuotes
                    ch == sep && !inQuotes -> {
                        cells.add(sb.toString().trim())
                        sb.clear()
                    }
                    else -> sb.append(ch)
                }
            }
            cells.add(sb.toString().trim())
            cells
        }
    }

    private fun parseXlsxRows(bytes: ByteArray): List<List<String>> {
        val entries = mutableMapOf<String, ByteArray>()
        ZipInputStream(bytes.inputStream()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    entries[entry.name] = zis.readBytes()
                }
                entry = zis.nextEntry
            }
        }
        val sharedStrings = entries["xl/sharedStrings.xml"]?.let { parseSharedStrings(it) } ?: emptyList()
        val sheetBytes = entries["xl/worksheets/sheet1.xml"]
            ?: entries.entries.firstOrNull { it.key.startsWith("xl/worksheets/sheet") && it.key.endsWith(".xml") }?.value
            ?: return emptyList()

        val rows = mutableListOf<List<String>>()
        val parser = Xml.newPullParser()
        parser.setInput(sheetBytes.inputStream(), "UTF-8")
        var currentRow = mutableListOf<String>()
        var currentColIdx = 0
        var cellType: String? = null
        var inVal = false
        var inInline = false
        val textBuf = StringBuilder()

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "row" -> {
                            currentRow = mutableListOf()
                            currentColIdx = 0
                        }
                        "c" -> {
                            val ref = parser.getAttributeValue(null, "r")
                            val targetCol = ref?.let { colRefToIndex(it) } ?: currentColIdx
                            while (currentRow.size < targetCol) currentRow.add("")
                            currentColIdx = targetCol + 1
                            cellType = parser.getAttributeValue(null, "t")
                        }
                        "v" -> {
                            inVal = true
                            textBuf.clear()
                        }
                        "t" -> if (cellType == "inlineStr") {
                            inInline = true
                            textBuf.clear()
                        }
                    }
                }
                XmlPullParser.TEXT -> {
                    if (inVal || inInline) textBuf.append(parser.text)
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name) {
                        "v" -> {
                            inVal = false
                            val raw = textBuf.toString()
                            val value = if (cellType == "s") {
                                raw.toIntOrNull()?.let { sharedStrings.getOrNull(it) } ?: raw
                            } else raw
                            currentRow.add(value)
                        }
                        "t" -> if (inInline) {
                            inInline = false
                            currentRow.add(textBuf.toString())
                        }
                        "row" -> rows.add(currentRow)
                    }
                }
            }
            event = parser.next()
        }
        return rows
    }

    private fun parseSharedStrings(bytes: ByteArray): List<String> {
        val list = mutableListOf<String>()
        val parser = Xml.newPullParser()
        parser.setInput(bytes.inputStream(), "UTF-8")
        var inSi = false
        var inT = false
        val sb = StringBuilder()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    if (parser.name == "si") {
                        inSi = true
                        sb.clear()
                    } else if (parser.name == "t" && inSi) {
                        inT = true
                    }
                }
                XmlPullParser.TEXT -> if (inT) sb.append(parser.text)
                XmlPullParser.END_TAG -> {
                    if (parser.name == "t") inT = false
                    else if (parser.name == "si") {
                        inSi = false
                        list.add(sb.toString())
                    }
                }
            }
            event = parser.next()
        }
        return list
    }

    private fun colRefToIndex(ref: String): Int {
        var idx = 0
        for (ch in ref) {
            if (ch in 'A'..'Z') idx = idx * 26 + (ch - 'A' + 1)
            else break
        }
        return (idx - 1).coerceAtLeast(0)
    }

    private fun writeSimpleXlsx(file: File, sheetName: String, rows: List<List<String>>) {
        writeMultiSheetXlsx(file, listOf(sheetName to rows))
    }

    private fun writeMultiSheetXlsx(file: File, sheets: List<Pair<String, List<List<String>>>>) {
        val typed = sheets.map { (name, rows) ->
            name to rows.map { row ->
                row.map { cell ->
                    val numVal = cell.toDoubleOrNull()
                    val isPlainNumeric = numVal != null &&
                        numVal.isFinite() &&
                        (!cell.startsWith("0") || cell == "0" || cell.startsWith("0.")) &&
                        !cell.contains("-") &&
                        cell.length <= 14
                    if (isPlainNumeric) ExcelCell.Num(numVal) else ExcelCell.Text(cell)
                }
            }
        }
        writeTypedMultiSheetXlsx(file, typed)
    }

    private fun writeTypedMultiSheetXlsx(file: File, sheets: List<Pair<String, List<List<ExcelCell>>>>) {
        ZipOutputStream(FileOutputStream(file)).use { zip ->
            fun addEntry(name: String, content: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }

            val overrideSheets = sheets.indices.joinToString("\n") { idx ->
                """  <Override PartName="/xl/worksheets/sheet${idx + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>"""
            }
            addEntry(
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
$overrideSheets
</Types>"""
            )
            addEntry(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""
            )
            val sheetTags = sheets.mapIndexed { idx, (name, _) ->
                """<sheet name="${escapeXml(name.take(31))}" sheetId="${idx + 1}" r:id="rId${idx + 1}"/>"""
            }.joinToString("")
            addEntry(
                "xl/workbook.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>$sheetTags</sheets>
</workbook>"""
            )
            val relTags = sheets.indices.joinToString("\n") { idx ->
                """  <Relationship Id="rId${idx + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${idx + 1}.xml"/>"""
            }
            addEntry(
                "xl/_rels/workbook.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
$relTags
</Relationships>"""
            )

            sheets.forEachIndexed { idx, (_, rows) ->
                addEntry("xl/worksheets/sheet${idx + 1}.xml", buildWorksheetXml(rows))
            }
        }
    }

    internal fun buildWorksheetXml(rows: List<List<ExcelCell>>): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
        rows.forEachIndexed { rIdx, row ->
            sb.append("""<row r="${rIdx + 1}">""")
            row.forEachIndexed { cIdx, cell ->
                val colRef = indexToColRef(cIdx) + (rIdx + 1)
                when (cell) {
                    is ExcelCell.Num -> {
                        val safe = formatExcelNumber(cell.value)
                        sb.append("""<c r="$colRef"><v>$safe</v></c>""")
                    }
                    is ExcelCell.Text -> {
                        sb.append("""<c r="$colRef" t="inlineStr"><is><t>${escapeXml(cell.value)}</t></is></c>""")
                    }
                }
            }
            sb.append("</row>")
        }
        sb.append("</sheetData></worksheet>")
        return sb.toString()
    }

    internal fun formatExcelNumber(value: Double): String {
        if (!value.isFinite()) return "0"
        val bd = BigDecimal.valueOf(value).stripTrailingZeros()
        return if (bd.compareTo(BigDecimal.ZERO) == 0) "0" else bd.toPlainString()
    }

    private fun indexToColRef(index: Int): String {
        var n = index + 1
        val sb = StringBuilder()
        while (n > 0) {
            val rem = (n - 1) % 26
            sb.insert(0, ('A'.code + rem).toChar())
            n = (n - 1) / 26
        }
        return sb.toString()
    }

    private fun escapeXml(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace("\"", "&quot;").replace("'", "&apos;")

    private fun sanitizeName(s: String): String =
        s.replace("[^a-zA-Z0-9_-]".toRegex(), "_").take(24)
}
