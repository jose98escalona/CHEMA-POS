package com.example.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.util.Base64
import com.example.data.model.BusinessProfileEntity
import com.example.data.model.ChangeMethodType
import com.example.data.model.CustomerEntity
import com.example.data.model.DailyClosingEntity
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
import com.example.data.model.SupplierPaymentEntity
import com.example.data.model.TransactionType
import com.example.data.model.computePeriodFinancialSummary
import com.example.data.model.computeTransactionChangeDelivered
import com.example.data.model.computeTransactionProductsSold
import com.example.data.model.computeTransactionRealReceivedExact
import com.example.data.model.effectiveCustomerPendingDebtUsd
import com.example.data.model.roundBs
import com.example.data.model.roundUsd2
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

enum class TicketPaperSize(val label: String, val widthPt: Int) {
    MM_58("Ticket 58mm", 164),
    MM_80("Ticket 80mm", 226),
    LETTER("Carta", 612)
}

object PdfGenerator {

    private val dateTimeFmt = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())

    fun generateTransactionTicketPdf(
        context: Context,
        business: BusinessProfileEntity,
        tx: PosTransactionEntity,
        paperSize: TicketPaperSize
    ): File {
        val doc = PdfDocument()
        val pageWidth = paperSize.widthPt
        val isThermal = paperSize != TicketPaperSize.LETTER
        val margin = if (isThermal) 10f else 36f
        val textSizeTitle = if (isThermal) 10f else 15f
        val textSizeBody = if (isThermal) 7.5f else 10.5f
        val lineGap = if (isThermal) 10f else 15f

        val discountLines = if (tx.discountUsd > 0.005) 3 else 0
        val estimatedHeight = (360 + tx.items.size * 22 + tx.payments.size * 14 + tx.changes.size * 14 + discountLines * 14)
            .coerceAtLeast(if (isThermal) 340 else 792)

        val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, estimatedHeight, 1).create()
        val page = doc.startPage(pageInfo)
        val c = page.canvas
        var y = margin + 10f

        val boldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = textSizeTitle
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = textSizeBody
            typeface = Typeface.MONOSPACE
        }
        val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.DKGRAY
            textSize = textSizeBody - 0.5f
        }
        val linePaint = Paint().apply {
            color = Color.GRAY
            strokeWidth = 0.8f
        }

        // Logo if present
        decodeLogoBitmap(business.logoBase64)?.let { bmp ->
            val logoDim = if (isThermal) 36 else 52
            val left = (pageWidth - logoDim) / 2
            c.drawBitmap(bmp, null, Rect(left, y.toInt(), left + logoDim, (y + logoDim).toInt()), null)
            y += logoDim + 8f
        }

        fun drawCentered(text: String, paint: Paint) {
            val w = paint.measureText(text)
            c.drawText(text, ((pageWidth - w) / 2f).coerceAtLeast(margin), y, paint)
            y += lineGap
        }

        drawCentered(business.name, boldPaint)
        drawCentered("RIF: ${business.rif}", bodyPaint)
        if (business.phone.isNotBlank()) drawCentered("Tel: ${business.phone}", mutedPaint)
        if (business.address.isNotBlank()) drawCentered(business.address.take(45), mutedPaint)
        y += 4f
        c.drawLine(margin, y, pageWidth - margin, y, linePaint)
        y += lineGap

        c.drawText("CONTROL: #${tx.controlNumber}${tx.suffix}", margin, y, boldPaint.apply { textSize = textSizeBody + 1f })
        y += lineGap
        c.drawText("Fecha: ${dateTimeFmt.format(Date(tx.createdAtMillis))}", margin, y, bodyPaint)
        y += lineGap
        c.drawText("Vendedor: ${tx.employeeName}", margin, y, bodyPaint)
        y += lineGap
        if (tx.customerName.isNotBlank()) {
            c.drawText("Cliente: ${tx.customerName}", margin, y, bodyPaint)
            y += lineGap
            if (tx.customerDocId.isNotBlank()) {
                c.drawText("CI/RIF: ${tx.customerDocId}", margin, y, bodyPaint)
                y += lineGap
            }
        }
        c.drawText("Tasa BCV: ${String.format(Locale.US, "%.2f", tx.bcvRate)} Bs/$", margin, y, bodyPaint)
        y += lineGap - 2f
        c.drawLine(margin, y, pageWidth - margin, y, linePaint)
        y += lineGap

        if (tx.items.isNotEmpty()) {
            c.drawText("DETALLE:", margin, y, boldPaint.apply { textSize = textSizeBody })
            y += lineGap
            tx.items.forEach { item ->
                val qtyLabel = if (item.soldByWeight) String.format(Locale.US, "%.3f kg", item.quantity)
                else String.format(Locale.US, "%.2f", item.quantity).removeSuffix(".00")
                c.drawText(item.description.take(if (isThermal) 24 else 48), margin, y, bodyPaint)
                y += lineGap - 2f
                val lineTotalBs = roundBs(item.totalUsd, tx.bcvRate)
                val lineInfo = "  $qtyLabel x $${usd(item.unitPriceUsd)} = $${usd(item.totalUsd)} (${lineTotalBs} Bs)"
                c.drawText(lineInfo, margin, y, mutedPaint)
                y += lineGap
            }
        }

        if (tx.deliveryEnabled && tx.deliveryFeeUsd > 0) {
            c.drawText("Delivery: $${usd(tx.deliveryFeeUsd)} (${roundBs(tx.deliveryFeeUsd, tx.bcvRate)} Bs)", margin, y, bodyPaint)
            y += lineGap
        }
        if (tx.advanceAmountBs > 0) {
            c.drawText("Avance Efectivo: ${tx.advanceAmountBs.toLong()} Bs", margin, y, bodyPaint)
            y += lineGap
            c.drawText("Total Avance (+10%): ${tx.advanceTotalBs.toLong()} Bs", margin, y, bodyPaint)
            y += lineGap
        }

        c.drawLine(margin, y, pageWidth - margin, y, linePaint)
        y += lineGap
        if (tx.discountUsd > 0.005) {
            c.drawText("Subtotal: $${usd(tx.subtotalUsd)}", margin, y, bodyPaint)
            y += lineGap
            c.drawText("Descuento: -$${usd(tx.discountUsd)} (-${roundBs(tx.discountUsd, tx.bcvRate)} Bs)", margin, y, bodyPaint)
            y += lineGap
            val reasonPart = tx.discountReason.take(if (isThermal) 20 else 40)
            val authPart = tx.discountAuthorizedByName.take(20)
            val metaTxt = listOfNotNull(
                reasonPart.takeIf { it.isNotBlank() },
                authPart.takeIf { it.isNotBlank() }?.let { "Aut: $it" }
            ).joinToString(" | ")
            if (metaTxt.isNotBlank()) {
                c.drawText(metaTxt, margin, y, mutedPaint)
                y += lineGap
            }
        }
        c.drawText("TOTAL $: $${usd(tx.totalUsd)}", margin, y, boldPaint.apply { textSize = textSizeBody + 2f })
        y += lineGap
        c.drawText("TOTAL Bs: ${tx.totalBs} Bs", margin, y, boldPaint.apply { textSize = textSizeBody + 2f })
        y += lineGap

        if (tx.payments.isNotEmpty()) {
            y += 2f
            c.drawText("PAGOS:", margin, y, boldPaint.apply { textSize = textSizeBody })
            y += lineGap
            tx.payments.forEach { p ->
                val mLabel = PaymentMethodType.fromRaw(p.method).label
                val bankTxt = if (p.bank.isNotBlank()) " [${p.bank}]" else ""
                val refTxt = if (p.reference.isNotBlank()) " #${p.reference}" else ""
                c.drawText("$mLabel$bankTxt: ${usd(p.amountOriginal)} ${p.currency}$refTxt", margin, y, mutedPaint)
                y += lineGap
            }
        }
        if (tx.changes.isNotEmpty()) {
            c.drawText("VUELTOS:", margin, y, boldPaint.apply { textSize = textSizeBody })
            y += lineGap
            tx.changes.forEach { ch ->
                val cLabel = ChangeMethodType.fromRaw(ch.method).label
                c.drawText("$cLabel: ${usd(ch.amountOriginal)} ${ch.currency}", margin, y, mutedPaint)
                y += lineGap
            }
        }
        if (tx.creditRemainingUsd > 0.005) {
            c.drawText("SALDO PENDIENTE: $${usd(tx.creditRemainingUsd)}", margin, y, boldPaint.apply { textSize = textSizeBody })
            y += lineGap
        }
        if (tx.txType == TransactionType.CREDIT_PAYMENT.name && tx.notes.isNotBlank()) {
            c.drawText(tx.notes.take(if (isThermal) 34 else 72), margin, y, mutedPaint)
            y += lineGap
        }

        y += 6f
        drawCentered("Gracias por su compra - CHEMA POS", mutedPaint)

        doc.finishPage(page)
        val outFile = File(context.cacheDir, "Ticket_${tx.controlNumber}${tx.suffix}.pdf")
        FileOutputStream(outFile).use { doc.writeTo(it) }
        doc.close()
        return outFile
    }

    fun generateDailyClosingPdf(
        context: Context,
        business: BusinessProfileEntity,
        closing: DailyClosingEntity,
        methodTotals: Map<String, Double>,
        bankTotalsBs: Map<String, Long>,
        pagoMovilBankTotalsBs: Map<String, Long> = emptyMap(),
        dayTransactions: List<PosTransactionEntity>,
        dayExpenses: List<ExpenseEntity>,
        modality: ReportModality = ReportModality.COMPLETE,
        summary: PeriodFinancialSummary? = null
    ): File {
        val resolvedSummary = summary ?: computePeriodFinancialSummary(
            transactions = dayTransactions,
            expenses = dayExpenses,
            fallbackBcvRate = closing.bcvRate,
            periodLabel = closing.dateKey
        )
        val doc = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        val margin = 36f
        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
        var c = page.canvas
        var y = 44f

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(4, 120, 87)
            textSize = 17f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val h2Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 12.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val boldSmall = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 10f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 10f
        }
        val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.DKGRAY
            textSize = 9f
        }
        val divPaint = Paint().apply {
            color = Color.LTGRAY
            strokeWidth = 0.8f
        }

        fun ensureSpace(needed: Float) {
            if (y + needed > pageHeight - 40f) {
                doc.finishPage(page)
                pageNum++
                page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                c = page.canvas
                y = 44f
            }
        }

        c.drawText("CIERRE DIARIO DE CAJA (${modality.label.uppercase(Locale.getDefault())}) - ${business.name}", margin, y, titlePaint)
        y += 17f
        c.drawText("RIF: ${business.rif}  |  Fecha: ${closing.dateKey}  |  Tasa BCV: ${usd(closing.bcvRate)} Bs/$", margin, y, mutedPaint)
        y += 20f

        if (modality == ReportModality.SUMMARY || modality == ReportModality.COMPLETE) {
            c.drawText("RESUMEN FINANCIERO", margin, y, h2Paint); y += 16f
            c.drawText("Total Vendido en Productos: $${usd(resolvedSummary.totalProductsSoldUsd)}  (${resolvedSummary.totalProductsSoldBs} Bs)", margin, y, bodyPaint); y += 14f
            c.drawText("Total Real Recibido / Entrante (${resolvedSummary.salesTransactions.size} ops): $${usd(resolvedSummary.totalIncomeUsd)}  (${bsExact(resolvedSummary.totalIncomeBsExact)} Bs)", margin, y, boldSmall); y += 14f
            c.drawText("Vueltos Entregados: -$${usd(resolvedSummary.totalChangeUsd)}  (-${bsExact(resolvedSummary.totalChangeBsExact)} Bs)", margin, y, bodyPaint); y += 14f
            c.drawText("Gastos / Egresos del Día (${dayExpenses.size}): -$${usd(resolvedSummary.totalExpensesUsd)}  (-${resolvedSummary.totalExpensesBs} Bs)", margin, y, bodyPaint); y += 14f
            c.drawText("SALDO NETO REAL EN CAJA: $${usd(resolvedSummary.netCashUsd)}  (${bsExact(resolvedSummary.netCashBsExact)} Bs)", margin, y, h2Paint); y += 20f

            if (resolvedSummary.methodBreakdowns.isNotEmpty()) {
                ensureSpace(26f)
                c.drawText("DESGLOSE POR MÉTODO DE PAGO", margin, y, h2Paint); y += 16f
                resolvedSummary.methodBreakdowns.forEach { m ->
                    ensureSpace(15f)
                    val amtText = if (m.currency == "BS") "${usd(m.amountOriginal)} Bs (~$${usd(m.amountUsdEq)})" else "$${usd(m.amountOriginal)} (${m.amountBsEq} Bs)"
                    c.drawText("• ${m.label}: $amtText", margin + 8f, y, bodyPaint); y += 14f
                }
                y += 8f
            }

            if (resolvedSummary.pagoMovilBankBreakdowns.isNotEmpty()) {
                ensureSpace(24f)
                c.drawText("TOTALES POR BANCO PAGO MÓVIL (Bs)", margin, y, h2Paint); y += 16f
                resolvedSummary.pagoMovilBankBreakdowns.forEach { b ->
                    ensureSpace(15f)
                    c.drawText("• PM ${b.bankName}: ${bsExact(b.amountBsExact)} Bs (~$${usd(b.amountUsdEq)})", margin + 8f, y, bodyPaint); y += 14f
                }
                y += 8f
            }

            if (resolvedSummary.posBankBreakdowns.isNotEmpty()) {
                ensureSpace(24f)
                c.drawText("TOTALES POR BANCO PUNTO DE VENTA (POS)", margin, y, h2Paint); y += 16f
                resolvedSummary.posBankBreakdowns.forEach { b ->
                    ensureSpace(15f)
                    c.drawText("• Punto ${b.bankName}: ${bsExact(b.amountBsExact)} Bs (~$${usd(b.amountUsdEq)})", margin + 8f, y, bodyPaint); y += 14f
                }
                y += 10f
            }
        }

        if (modality == ReportModality.DETAILED || modality == ReportModality.COMPLETE) {
            ensureSpace(28f)
            c.drawText("OPERACIONES DETALLADAS DEL DÍA (${dayTransactions.size})", margin, y, h2Paint); y += 16f
            dayTransactions.forEach { tx ->
                val txType = TransactionType.fromRaw(tx.txType)
                val txTypeLabel = txType.label
                val (prodUsd, prodBs) = computeTransactionProductsSold(tx)
                val (recUsd, recBsExact) = computeTransactionRealReceivedExact(tx)
                val (chgUsd, chgBs) = computeTransactionChangeDelivered(tx)
                val valText = if (txType == TransactionType.CREDIT_PAYMENT) {
                    "Abono: $${usd(tx.totalUsd)} (${tx.totalBs} Bs)"
                } else {
                    "Prod: $${usd(prodUsd)} (${prodBs} Bs)"
                }
                val blockNeeded = 42f + tx.items.size * 12f + if (tx.payments.isNotEmpty()) 14f else 0f
                ensureSpace(blockNeeded.coerceAtMost(150f))
                c.drawText(
                    "#${tx.controlNumber}${tx.suffix} [$txTypeLabel] • ${dateTimeFmt.format(Date(tx.createdAtMillis))} • ${tx.employeeName} • ${tx.customerName.ifBlank { "Contado" }} • $valText",
                    margin,
                    y,
                    boldSmall
                )
                y += 13f
                tx.items.forEach { item ->
                    ensureSpace(13f)
                    val qTxt = if (item.soldByWeight) "${String.format(Locale.US, "%.3f", item.quantity)} kg"
                    else if (item.quantity % 1.0 == 0.0) item.quantity.toLong().toString() else String.format(Locale.US, "%.2f", item.quantity)
                    c.drawText("   • $qTxt x ${item.description.take(40)} @ $${usd(item.unitPriceUsd)} = $${usd(item.totalUsd)}", margin, y, mutedPaint)
                    y += 11.5f
                }
                if (tx.payments.isNotEmpty()) {
                    ensureSpace(13f)
                    val payStr = tx.payments.joinToString(" | ") { p ->
                        val b = if (p.bank.isNotBlank()) " [${p.bank}]" else ""
                        val r = if (p.reference.isNotBlank()) " #${p.reference}" else ""
                        "${PaymentMethodType.fromRaw(p.method).label}$b: ${usd(p.amountOriginal)} ${p.currency}$r"
                    }
                    c.drawText("   Real Recibido: $${usd(recUsd)} (${bsExact(recBsExact)} Bs) • ${payStr.take(78)}", margin, y, bodyPaint)
                    y += 12f
                }
                if (tx.changes.isNotEmpty()) {
                    ensureSpace(13f)
                    val chStr = tx.changes.joinToString(" | ") { "${it.method}: ${usd(it.amountOriginal)} ${it.currency}" }
                    c.drawText("   Vueltos (-$${usd(chgUsd)} / -${chgBs} Bs): ${chStr.take(74)}", margin, y, mutedPaint)
                    y += 12f
                }
                c.drawLine(margin, y, pageWidth - margin, y, divPaint)
                y += 7f
            }
            y += 6f

            if (dayExpenses.isNotEmpty()) {
                ensureSpace(24f)
                c.drawText("GASTOS Y EGRESOS (${dayExpenses.size})", margin, y, h2Paint); y += 16f
                dayExpenses.forEach { exp ->
                    ensureSpace(15f)
                    val cat = ExpenseCategory.fromRaw(exp.category).label
                    val refPart = if (exp.reference.isNotBlank()) " Ref:${exp.reference}" else ""
                    c.drawText("• [$cat] ${exp.description} - $${usd(exp.amountUsd)} (${exp.amountBs} Bs) ${exp.paymentMethod}$refPart", margin, y, mutedPaint)
                    y += 13f
                }
                y += 8f
            }
        }

        if (closing.notes.isNotBlank()) {
            ensureSpace(24f)
            c.drawText("Notas: ${closing.notes}", margin, y, bodyPaint); y += 18f
        }

        // Embed compressed support photos!
        closing.photoPaths.forEachIndexed { index, path ->
            val file = File(path)
            if (file.exists()) {
                val bmp = BitmapFactory.decodeFile(file.absolutePath)
                if (bmp != null) {
                    val maxW = (pageWidth - margin * 2).toInt()
                    val scale = (maxW.toFloat() / bmp.width.toFloat()).coerceAtMost(1f)
                    val targetW = (bmp.width * scale).toInt()
                    val targetH = (bmp.height * scale).toInt().coerceAtMost(320)
                    ensureSpace(targetH + 34f)
                    c.drawText("Soporte Fotográfico #${index + 1}", margin, y, h2Paint); y += 12f
                    c.drawBitmap(bmp, null, Rect(margin.toInt(), y.toInt(), margin.toInt() + targetW, y.toInt() + targetH), null)
                    y += targetH + 18f
                }
            }
        }

        doc.finishPage(page)
        val outFile = File(context.cacheDir, "Cierre_${closing.dateKey}_${modality.name}.pdf")
        FileOutputStream(outFile).use { doc.writeTo(it) }
        doc.close()
        return outFile
    }

    fun generateInventoryPdf(
        context: Context,
        business: BusinessProfileEntity,
        bcvRate: Double,
        products: List<ProductEntity>
    ): File {
        val doc = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        val margin = 32f
        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
        var c: Canvas = page.canvas
        var y = 42f

        val h1 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(4, 120, 87)
            textSize = 16f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 9.5f }

        c.drawText("INVENTARIO - ${business.name} (${business.rif})", margin, y, h1); y += 16f
        c.drawText("Tasa BCV: ${usd(bcvRate)} Bs/$  |  Productos: ${products.size}", margin, y, body); y += 20f

        products.forEach { p ->
            if (y > pageHeight - 40f) {
                doc.finishPage(page)
                pageNum++
                page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                c = page.canvas
                y = 42f
            }
            val line = "${p.barcode} | ${p.description.take(28)} | Stock:${String.format(Locale.US, "%.2f", p.stock)} | Venta:$${usd(p.salePriceUsd)} (${roundBs(p.salePriceUsd, bcvRate)} Bs)"
            c.drawText(line, margin, y, body)
            y += 14f
        }
        doc.finishPage(page)
        val outFile = File(context.cacheDir, "Inventario_${System.currentTimeMillis()}.pdf")
        FileOutputStream(outFile).use { doc.writeTo(it) }
        doc.close()
        return outFile
    }

    fun generateCustomerPriceListPdf(
        context: Context,
        business: BusinessProfileEntity,
        bcvRate: Double,
        products: List<ProductEntity>,
        includeBarcode: Boolean,
        filterLabel: String
    ): File {
        val sortedProducts = products.sortedBy { it.description.lowercase(Locale.getDefault()) }
        val doc = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        val margin = 32f
        val contentRight = pageWidth - margin

        val headerBgPaint = Paint().apply {
            color = Color.rgb(236, 253, 245)
            style = Paint.Style.FILL
        }
        val rowAltPaint = Paint().apply {
            color = Color.rgb(248, 250, 252)
            style = Paint.Style.FILL
        }
        val accentPaint = Paint().apply {
            color = Color.rgb(4, 120, 87)
            style = Paint.Style.FILL
        }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(6, 78, 59)
            textSize = 17f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(4, 120, 87)
            textSize = 11.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.DKGRAY
            textSize = 9f
        }
        val tableHeaderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 9.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val descPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42)
            textSize = 9.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val codePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(71, 85, 105)
            textSize = 8.5f
            typeface = Typeface.MONOSPACE
        }
        val priceUsdPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(4, 120, 87)
            textSize = 10f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }
        val priceBsPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(30, 41, 59)
            textSize = 9.5f
            textAlign = Paint.Align.RIGHT
        }
        val borderPaint = Paint().apply {
            color = Color.rgb(226, 232, 240)
            strokeWidth = 0.8f
        }
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.GRAY
            textSize = 8f
        }

        val colCodeX = margin + 6f
        val colDescX = if (includeBarcode) margin + 108f else margin + 8f
        val colUsdX = contentRight - 96f
        val colBsX = contentRight - 8f

        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
        var c: Canvas = page.canvas
        var y = 34f

        fun drawTableHeader() {
            c.drawRect(margin, y, contentRight, y + 22f, accentPaint)
            val textY = y + 14.5f
            if (includeBarcode) {
                c.drawText("CÓDIGO / SKU", colCodeX, textY, tableHeaderPaint)
            }
            c.drawText("PRODUCTO", colDescX, textY, tableHeaderPaint)
            val usdHeaderPaint = Paint(tableHeaderPaint).apply { textAlign = Paint.Align.RIGHT }
            c.drawText("PRECIO ($)", colUsdX, textY, usdHeaderPaint)
            c.drawText("PRECIO (Bs)", colBsX, textY, usdHeaderPaint)
            y += 24f
        }

        fun drawBusinessHeader() {
            val boxTop = y
            val logoBmp = decodeLogoBitmap(business.logoBase64)
            val headerHeight = if (business.address.isNotBlank()) 84f else 72f
            c.drawRect(margin, boxTop, contentRight, boxTop + headerHeight, headerBgPaint)

            var textLeft = margin + 12f
            if (logoBmp != null) {
                val dim = 48
                val lTop = (boxTop + 12f).toInt()
                c.drawBitmap(logoBmp, null, Rect(textLeft.toInt(), lTop, textLeft.toInt() + dim, lTop + dim), null)
                textLeft += dim + 12f
            }

            c.drawText(business.name, textLeft, boxTop + 22f, titlePaint)
            c.drawText("LISTA DE PRECIOS / CATÁLOGO", textLeft, boxTop + 37f, subtitlePaint)
            val infoLine = listOfNotNull(
                business.rif.takeIf { it.isNotBlank() }?.let { "RIF: $it" },
                business.phone.takeIf { it.isNotBlank() }?.let { "Tel: $it" }
            ).joinToString("  •  ")
            if (infoLine.isNotBlank()) {
                c.drawText(infoLine, textLeft, boxTop + 51f, metaPaint)
            }
            if (business.address.isNotBlank()) {
                c.drawText(business.address.take(78), textLeft, boxTop + 63f, metaPaint)
            }
            val rightMetaPaint = Paint(metaPaint).apply { textAlign = Paint.Align.RIGHT }
            c.drawText("Emisión: ${dateTimeFmt.format(Date())}", contentRight - 10f, boxTop + 22f, rightMetaPaint)
            c.drawText("Tasa BCV: ${usd(bcvRate)} Bs/$", contentRight - 10f, boxTop + 36f, Paint(subtitlePaint).apply { textAlign = Paint.Align.RIGHT; textSize = 10f })
            c.drawText("$filterLabel (${sortedProducts.size} prod.)", contentRight - 10f, boxTop + 51f, rightMetaPaint)

            y = boxTop + headerHeight + 10f
            drawTableHeader()
        }

        fun drawFooter(num: Int) {
            c.drawLine(margin, pageHeight - 30f, contentRight, pageHeight - 30f, borderPaint)
            c.drawText("${business.name} • Precios referenciales sujetos a tasa BCV vigente", margin, pageHeight - 16f, footerPaint)
            val rightFooter = Paint(footerPaint).apply { textAlign = Paint.Align.RIGHT }
            c.drawText("Página $num", contentRight, pageHeight - 16f, rightFooter)
        }

        drawBusinessHeader()

        sortedProducts.forEachIndexed { index, p ->
            val hasCat = p.category.isNotBlank()
            val rowHeight = if (hasCat) 28f else 20f
            if (y + rowHeight > pageHeight - 42f) {
                drawFooter(pageNum)
                doc.finishPage(page)
                pageNum++
                page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                c = page.canvas
                y = 32f
                c.drawText("${business.name} — Lista de Precios (Cont.)", margin, y + 10f, subtitlePaint)
                c.drawText("Tasa BCV: ${usd(bcvRate)} Bs/$", contentRight, y + 10f, Paint(metaPaint).apply { textAlign = Paint.Align.RIGHT })
                y += 18f
                drawTableHeader()
            }

            if (index % 2 == 1) {
                c.drawRect(margin, y, contentRight, y + rowHeight, rowAltPaint)
            }
            val lineY = y + 13.5f
            if (includeBarcode) {
                c.drawText(p.barcode.take(15), colCodeX, lineY, codePaint)
            }
            val maxDescChars = if (includeBarcode) 38 else 54
            val unitSuffix = if (p.soldByWeight) " (x KG)" else ""
            val cleanDesc = (p.description + unitSuffix).take(maxDescChars)
            c.drawText(cleanDesc, colDescX, lineY, descPaint)
            if (hasCat) {
                c.drawText(p.category.take(36), colDescX, lineY + 10.5f, codePaint)
            }
            val bsAmount = roundBs(p.salePriceUsd, bcvRate)
            c.drawText("$${usd(p.salePriceUsd)}", colUsdX, lineY, priceUsdPaint)
            c.drawText("$bsAmount Bs", colBsX, lineY, priceBsPaint)

            y += rowHeight
            c.drawLine(margin, y, contentRight, y, borderPaint)
        }

        drawFooter(pageNum)
        doc.finishPage(page)
        val safeBiz = business.name.replace("[^a-zA-Z0-9_-]".toRegex(), "_").take(20)
        val outFile = File(context.cacheDir, "Lista_Precios_${safeBiz}_${System.currentTimeMillis()}.pdf")
        FileOutputStream(outFile).use { doc.writeTo(it) }
        doc.close()
        return outFile
    }

    fun generateMonthlyReportPdf(
        context: Context,
        business: BusinessProfileEntity,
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
        val doc = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        val margin = 32f
        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
        var c: Canvas = page.canvas
        var y = 42f

        val h1 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(4, 120, 87)
            textSize = 15.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val h2 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 11.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bold = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 9.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.DKGRAY; textSize = 8.8f }
        val divPaint = Paint().apply { color = Color.LTGRAY; strokeWidth = 0.7f }

        fun ensureSpace(needed: Float) {
            if (y + needed > pageHeight - 40f) {
                doc.finishPage(page)
                pageNum++
                page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                c = page.canvas
                y = 42f
            }
        }

        c.drawText("REPORTE DE VENTAS (${modality.label.uppercase(Locale.getDefault())}) - ${business.name}", margin, y, h1); y += 16f
        c.drawText("RIF: ${business.rif}  |  Período: $periodLabel  |  Operaciones: ${transactions.size}", margin, y, bold); y += 18f

        if (modality == ReportModality.SUMMARY || modality == ReportModality.COMPLETE) {
            c.drawText("RESUMEN CONSOLIDADO DEL PERÍODO", margin, y, h2); y += 14f
            c.drawText("Total Vendido en Productos: $${usd(resolvedSummary.totalProductsSoldUsd)} (${resolvedSummary.totalProductsSoldBs} Bs)", margin, y, body); y += 13f
            c.drawText("Total Real Recibido / Entrante (${resolvedSummary.salesTransactions.size} ops): $${usd(resolvedSummary.totalIncomeUsd)} (${bsExact(resolvedSummary.totalIncomeBsExact)} Bs)", margin, y, bold); y += 13f
            c.drawText("Vueltos Entregados: -$${usd(resolvedSummary.totalChangeUsd)} (-${bsExact(resolvedSummary.totalChangeBsExact)} Bs)", margin, y, body); y += 13f
            c.drawText("Egresos / Gastos (${expenses.size}): -$${usd(resolvedSummary.totalExpensesUsd)} (-${resolvedSummary.totalExpensesBs} Bs)", margin, y, body); y += 13f
            c.drawText("SALDO NETO REAL: $${usd(resolvedSummary.netCashUsd)} (${bsExact(resolvedSummary.netCashBsExact)} Bs)", margin, y, h2); y += 18f

            if (resolvedSummary.methodBreakdowns.isNotEmpty()) {
                ensureSpace(22f)
                c.drawText("POR MÉTODO DE PAGO", margin, y, h2); y += 14f
                resolvedSummary.methodBreakdowns.forEach { m ->
                    ensureSpace(14f)
                    val amtText = if (m.currency == "BS") "${usd(m.amountOriginal)} Bs (~$${usd(m.amountUsdEq)})" else "$${usd(m.amountOriginal)} (${m.amountBsEq} Bs)"
                    c.drawText("• ${m.label}: $amtText", margin + 6f, y, body); y += 12.5f
                }
                y += 6f
            }
            if (resolvedSummary.pagoMovilBankBreakdowns.isNotEmpty()) {
                ensureSpace(22f)
                c.drawText("BANCOS PAGO MÓVIL", margin, y, h2); y += 14f
                resolvedSummary.pagoMovilBankBreakdowns.forEach { b ->
                    ensureSpace(13f)
                    c.drawText("• PM ${b.bankName}: ${bsExact(b.amountBsExact)} Bs (~$${usd(b.amountUsdEq)})", margin + 6f, y, body); y += 12.5f
                }
                y += 6f
            }
            if (resolvedSummary.posBankBreakdowns.isNotEmpty()) {
                ensureSpace(22f)
                c.drawText("BANCOS PUNTO DE VENTA (POS)", margin, y, h2); y += 14f
                resolvedSummary.posBankBreakdowns.forEach { b ->
                    ensureSpace(13f)
                    c.drawText("• Punto ${b.bankName}: ${bsExact(b.amountBsExact)} Bs (~$${usd(b.amountUsdEq)})", margin + 6f, y, body); y += 12.5f
                }
                y += 8f
            }
        }

        if (modality == ReportModality.DETAILED || modality == ReportModality.COMPLETE) {
            ensureSpace(24f)
            c.drawText("DETALLE DE OPERACIONES (${transactions.size})", margin, y, h2); y += 15f
            transactions.forEach { tx ->
                val txType = TransactionType.fromRaw(tx.txType)
                val (prodUsd, prodBs) = computeTransactionProductsSold(tx)
                val (recUsd, recBsExact) = computeTransactionRealReceivedExact(tx)
                val (chgUsd, chgBs) = computeTransactionChangeDelivered(tx)
                val valText = if (txType == TransactionType.CREDIT_PAYMENT) {
                    "Abono: $${usd(tx.totalUsd)} / ${tx.totalBs} Bs"
                } else {
                    "Prod: $${usd(prodUsd)} / ${prodBs} Bs"
                }
                ensureSpace(40f)
                c.drawText(
                    "${dateTimeFmt.format(Date(tx.createdAtMillis))} | #${tx.controlNumber}${tx.suffix} [${txType.label}] | ${tx.customerName.ifBlank { "Contado" }} | Vend:${tx.employeeName} | $valText",
                    margin, y, bold
                )
                y += 12f
                tx.items.forEach { item ->
                    ensureSpace(12f)
                    val qTxt = if (item.soldByWeight) "${String.format(Locale.US, "%.3f", item.quantity)} kg"
                    else if (item.quantity % 1.0 == 0.0) item.quantity.toLong().toString() else String.format(Locale.US, "%.2f", item.quantity)
                    c.drawText("   • $qTxt x ${item.description.take(42)} = $${usd(item.totalUsd)}", margin, y, body)
                    y += 11f
                }
                val payStr = tx.payments.joinToString(" | ") {
                    val bk = if (it.bank.isNotBlank()) " [${it.bank}]" else ""
                    val rf = if (it.reference.isNotBlank()) " #${it.reference}" else ""
                    "${PaymentMethodType.fromRaw(it.method).label}$bk: ${usd(it.amountOriginal)} ${it.currency}$rf"
                }
                if (payStr.isNotBlank()) {
                    ensureSpace(12f)
                    c.drawText("   Real Recibido: $${usd(recUsd)} (${bsExact(recBsExact)} Bs) • ${payStr.take(80)}", margin, y, body)
                    y += 11f
                }
                if (tx.changes.isNotEmpty()) {
                    ensureSpace(12f)
                    val chStr = tx.changes.joinToString(" | ") { "${it.method}: ${usd(it.amountOriginal)} ${it.currency}" }
                    c.drawText("   Vueltos (-$${usd(chgUsd)} / -${chgBs} Bs): ${chStr.take(76)}", margin, y, body)
                    y += 11f
                }
                c.drawLine(margin, y, pageWidth - margin, y, divPaint)
                y += 6f
            }
        }

        doc.finishPage(page)
        val outFile = File(context.cacheDir, "Reporte_${modality.name}_${System.currentTimeMillis()}.pdf")
        FileOutputStream(outFile).use { doc.writeTo(it) }
        doc.close()
        return outFile
    }

    fun generateCustomersPdf(
        context: Context,
        business: BusinessProfileEntity,
        bcvRate: Double,
        customers: List<CustomerEntity>,
        transactions: List<PosTransactionEntity> = emptyList()
    ): File {
        val doc = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        val margin = 32f
        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
        var c: Canvas = page.canvas
        var y = 42f

        val h1 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(4, 120, 87)
            textSize = 16f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bold = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 9.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.DKGRAY; textSize = 8.8f }
        val div = Paint().apply { color = Color.LTGRAY; strokeWidth = 0.7f }

        c.drawText("DIRECTORIO DE CLIENTES - ${business.name}", margin, y, h1); y += 16f
        c.drawText("RIF: ${business.rif}  |  Clientes: ${customers.size}  |  Emisión: ${dateTimeFmt.format(Date())}", margin, y, body); y += 18f

        customers.sortedBy { it.name.lowercase(Locale.getDefault()) }.forEach { cust ->
            if (y > pageHeight - 54f) {
                doc.finishPage(page)
                pageNum++
                page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                c = page.canvas
                y = 42f
            }
            val debtUsd = if (transactions.isNotEmpty()) {
                effectiveCustomerPendingDebtUsd(cust, transactions)
            } else {
                cust.pendingDebtUsd
            }
            val debtTxt = if (debtUsd > 0.005) " | Deuda: $${usd(debtUsd)} (${roundBs(debtUsd, bcvRate)} Bs)" else ""
            c.drawText("${cust.name} (${cust.docId})${if (!cust.active) " [ARCHIVADO]" else ""}$debtTxt", margin, y, bold); y += 12f
            val sub = listOfNotNull(
                cust.phone.takeIf { it.isNotBlank() }?.let { "Tel: $it" },
                cust.address.takeIf { it.isNotBlank() }?.let { "Dir: ${it.take(55)}" },
                cust.notes.takeIf { it.isNotBlank() }?.let { "Nota: ${it.take(45)}" }
            ).joinToString(" • ")
            if (sub.isNotBlank()) {
                c.drawText("  $sub", margin, y, body); y += 11f
            }
            c.drawLine(margin, y, pageWidth - margin, y, div); y += 6f
        }
        doc.finishPage(page)
        val outFile = File(context.cacheDir, "Clientes_${System.currentTimeMillis()}.pdf")
        FileOutputStream(outFile).use { doc.writeTo(it) }
        doc.close()
        return outFile
    }

    fun generateSuppliersPdf(
        context: Context,
        business: BusinessProfileEntity,
        bcvRate: Double,
        suppliers: List<SupplierEntity>,
        invoices: List<SupplierInvoiceEntity>,
        effectiveRemaining: (SupplierInvoiceEntity) -> Double
    ): File {
        val doc = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        val margin = 32f
        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
        var c: Canvas = page.canvas
        var y = 42f

        val h1 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(4, 120, 87)
            textSize = 16f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bold = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 9.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.DKGRAY; textSize = 8.8f }
        val div = Paint().apply { color = Color.LTGRAY; strokeWidth = 0.7f }

        c.drawText("CATÁLOGO DE PROVEEDORES - ${business.name}", margin, y, h1); y += 16f
        c.drawText("RIF: ${business.rif}  |  Proveedores: ${suppliers.size}  |  Emisión: ${dateTimeFmt.format(Date())}", margin, y, body); y += 18f

        suppliers.sortedBy { it.name.lowercase(Locale.getDefault()) }.forEach { sup ->
            if (y > pageHeight - 54f) {
                doc.finishPage(page)
                pageNum++
                page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                c = page.canvas
                y = 42f
            }
            val supInvs = invoices.filter {
                PayableCategory.fromRaw(it.payableCategory) == PayableCategory.SUPPLIER &&
                    (it.supplierId == sup.id || it.supplierName.equals(sup.name, ignoreCase = true))
            }
            val openBal = roundUsd2(supInvs.sumOf { effectiveRemaining(it) })
            val balTxt = if (openBal > 0.005) " | Saldo: $${usd(openBal)} (${roundBs(openBal, bcvRate)} Bs)" else ""
            c.drawText("${sup.name}${if (sup.rif.isNotBlank()) " (${sup.rif})" else ""}${if (!sup.active) " [ARCHIVADO]" else ""}$balTxt", margin, y, bold); y += 12f
            val sub = listOfNotNull(
                sup.phone.takeIf { it.isNotBlank() }?.let { "Tel: $it" },
                sup.contactName.takeIf { it.isNotBlank() }?.let { "Contacto: $it" },
                sup.address.takeIf { it.isNotBlank() }?.let { "Dir: ${it.take(45)}" },
                "${supInvs.size} fac."
            ).joinToString(" • ")
            c.drawText("  $sub", margin, y, body); y += 11f
            c.drawLine(margin, y, pageWidth - margin, y, div); y += 6f
        }
        doc.finishPage(page)
        val outFile = File(context.cacheDir, "Proveedores_${System.currentTimeMillis()}.pdf")
        FileOutputStream(outFile).use { doc.writeTo(it) }
        doc.close()
        return outFile
    }

    fun generatePayablesPdf(
        context: Context,
        business: BusinessProfileEntity,
        bcvRate: Double,
        openInvoices: List<SupplierInvoiceEntity>,
        effectiveRemaining: (SupplierInvoiceEntity) -> Double
    ): File {
        val df = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())
        val doc = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        val margin = 32f
        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
        var c: Canvas = page.canvas
        var y = 42f

        val h1 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(4, 120, 87)
            textSize = 16f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bold = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 9.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.DKGRAY; textSize = 8.8f }
        val div = Paint().apply { color = Color.LTGRAY; strokeWidth = 0.7f }

        val totalOpen = roundUsd2(openInvoices.sumOf { effectiveRemaining(it) })
        c.drawText("CUENTAS POR PAGAR - ${business.name}", margin, y, h1); y += 16f
        c.drawText("Cuentas Abiertas: ${openInvoices.size}  |  Total Pendiente: $${usd(totalOpen)} (${roundBs(totalOpen, bcvRate)} Bs)", margin, y, bold); y += 18f

        openInvoices.forEach { inv ->
            if (y > pageHeight - 54f) {
                doc.finishPage(page)
                pageNum++
                page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                c = page.canvas
                y = 42f
            }
            val rem = roundUsd2(effectiveRemaining(inv))
            val cat = PayableCategory.fromRaw(inv.payableCategory).label
            val rec = PayableRecurrence.fromRaw(inv.recurrence).label
            c.drawText("[$cat] ${inv.supplierName} (#${inv.invoiceNumber}) • Saldo: $${usd(rem)} (${roundBs(rem, bcvRate)} Bs)", margin, y, bold); y += 12f
            val dueTxt = if (inv.dueDateMillis > 0L) "Vence: ${df.format(Date(inv.dueDateMillis))}" else "Sin vencimiento"
            c.drawText("  Emisión: ${df.format(Date(inv.invoiceDateMillis))} • $dueTxt • Frecuencia: $rec", margin, y, body); y += 11f
            if (inv.notes.isNotBlank()) {
                c.drawText("  Nota: ${inv.notes.take(80)}", margin, y, body); y += 11f
            }
            c.drawLine(margin, y, pageWidth - margin, y, div); y += 6f
        }
        doc.finishPage(page)
        val outFile = File(context.cacheDir, "Cuentas_Por_Pagar_${System.currentTimeMillis()}.pdf")
        FileOutputStream(outFile).use { doc.writeTo(it) }
        doc.close()
        return outFile
    }

    fun generateSupplierPaymentPdf(
        context: Context,
        business: BusinessProfileEntity,
        payment: SupplierPaymentEntity,
        payableCategory: PayableCategory = PayableCategory.SUPPLIER
    ): File {
        val doc = PdfDocument()
        val pageWidth = 595
        val pageHeight = 842
        val margin = 36f
        var pageNum = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
        var c: Canvas = page.canvas
        var y = 44f

        val h1 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(4, 120, 87)
            textSize = 16f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val h2 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 12f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val body = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 10f
        }
        val muted = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.DKGRAY
            textSize = 9f
        }
        val linePaint = Paint().apply {
            color = Color.LTGRAY
            strokeWidth = 1f
        }

        fun ensureSpace(needed: Float) {
            if (y + needed > pageHeight - 40f) {
                doc.finishPage(page)
                pageNum++
                page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                c = page.canvas
                y = 44f
            }
        }

        decodeLogoBitmap(business.logoBase64)?.let { bmp ->
            c.drawBitmap(bmp, null, Rect(margin.toInt(), y.toInt(), margin.toInt() + 44, y.toInt() + 44), null)
            c.drawText(business.name, margin + 54f, y + 16f, h1)
            c.drawText("RIF: ${business.rif}  |  Tel: ${business.phone}", margin + 54f, y + 32f, muted)
            y += 56f
        } ?: run {
            c.drawText(business.name, margin, y, h1); y += 16f
            c.drawText("RIF: ${business.rif}  |  Tel: ${business.phone}", margin, y, muted); y += 18f
        }

        c.drawText(payableCategory.receiptTitleUpper, margin, y, h2); y += 14f
        c.drawLine(margin, y, pageWidth - margin, y, linePaint); y += 16f

        c.drawText("${payableCategory.partyLabel}: ${payment.supplierName}", margin, y, h2); y += 15f
        c.drawText("Fecha / Hora: ${dateTimeFmt.format(Date(payment.paymentDateMillis))}", margin, y, body); y += 14f
        c.drawText("Forma de Pago: ${payment.paymentMethod}${if (payment.bank.isNotBlank()) " — Banco: ${payment.bank}" else ""}", margin, y, body); y += 14f
        if (payment.reference.isNotBlank()) {
            c.drawText("Nro. Referencia: ${payment.reference}", margin, y, h2); y += 14f
        }
        if (payment.recipientName.isNotBlank() || payment.recipientPhone.isNotBlank() || payment.recipientDocId.isNotBlank()) {
            val titular = listOfNotNull(
                payment.recipientName.takeIf { it.isNotBlank() }?.let { "Titular: $it" },
                payment.recipientDocId.takeIf { it.isNotBlank() }?.let { "CI/RIF: $it" },
                payment.recipientPhone.takeIf { it.isNotBlank() }?.let { "Tel: $it" }
            ).joinToString("  |  ")
            c.drawText(titular, margin, y, muted); y += 14f
        }
        c.drawText("Tasa BCV: ${usd(payment.bcvRate)} Bs/$", margin, y, body); y += 14f
        c.drawText(
            "Monto Pagado: $${usd(payment.totalPaidUsd)}  (${payment.totalPaidBs} Bs)  [Orig: ${usd(payment.amountOriginal)} ${payment.currency}]",
            margin, y, h2
        ); y += 15f
        if (payment.earlyDiscountUsd > 0.005) {
            c.drawText("Descuento Pronto Pago Aplicado: -$${usd(payment.earlyDiscountUsd)}", margin, y, body); y += 14f
        }
        if (payment.notes.isNotBlank()) {
            c.drawText("Notas: ${payment.notes}", margin, y, muted); y += 14f
        }

        y += 8f
        c.drawLine(margin, y, pageWidth - margin, y, linePaint); y += 16f
        c.drawText("${payableCategory.appliedSectionLabel.uppercase(Locale.getDefault())} (${payment.allocations.size})", margin, y, h2); y += 16f

        payment.allocations.forEach { alloc ->
            ensureSpace(34f)
            val status = if (alloc.settled) "LIQUIDADA" else "ABONO (Resta $${usd(alloc.newRemainingUsd)})"
            c.drawText(
                "• ${payableCategory.itemLabel} #${alloc.invoiceNumber}  |  Total: $${usd(alloc.invoiceTotalUsd)}  |  Saldo Ant: $${usd(alloc.previousRemainingUsd)}",
                margin, y, h2
            ); y += 13f
            val discText = if (alloc.discountAppliedUsd > 0.005) "  |  Desc: $${usd(alloc.discountAppliedUsd)}" else ""
            c.drawText(
                "   Pagado: $${usd(alloc.amountAppliedUsd)}$discText  |  Estado: $status",
                margin, y, body
            ); y += 15f
        }

        if (payment.screenshotPath.isNotBlank()) {
            val file = File(payment.screenshotPath)
            if (file.exists()) {
                val bmp = BitmapFactory.decodeFile(file.absolutePath)
                if (bmp != null) {
                    val maxW = (pageWidth - margin * 2).toInt().coerceAtMost(360)
                    val scale = (maxW.toFloat() / bmp.width.toFloat()).coerceAtMost(1f)
                    val targetW = (bmp.width * scale).toInt().coerceAtLeast(1)
                    val targetH = (bmp.height * scale).toInt().coerceAtMost(320).coerceAtLeast(1)
                    ensureSpace(targetH + 34f)
                    y += 8f
                    c.drawText("Captura / Comprobante Adjunto:", margin, y, h2); y += 10f
                    c.drawBitmap(bmp, null, Rect(margin.toInt(), y.toInt(), margin.toInt() + targetW, y.toInt() + targetH), null)
                    y += targetH + 14f
                }
            }
        }

        doc.finishPage(page)
        val outFile = File(context.cacheDir, "${payableCategory.pdfPrefix}_${payment.supplierName.take(16).replace(" ", "_")}_${System.currentTimeMillis()}.pdf")
        FileOutputStream(outFile).use { doc.writeTo(it) }
        doc.close()
        return outFile
    }

    private fun decodeLogoBitmap(base64: String?): Bitmap? {
        if (base64.isNullOrBlank()) return null
        return runCatching {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull()
    }

    private fun usd(value: Double): String = String.format(Locale.US, "%.2f", value)

    private fun bsExact(value: Double): String {
        val rounded = value.roundToLong()
        return if (abs(value - rounded.toDouble()) < 0.005) "$rounded"
        else String.format(Locale.US, "%.2f", value)
    }
}
