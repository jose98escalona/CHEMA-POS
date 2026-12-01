package com.example.data.model

import androidx.annotation.Keep
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.squareup.moshi.JsonClass
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToLong

fun newChemaId(prefix: String): String =
    "${prefix}_${UUID.randomUUID().toString().replace("-", "").take(16)}"

fun normalizeInventoryText(raw: String): String =
    raw.trim().replace(Regex("\\s+"), " ").uppercase(Locale.getDefault())

fun roundBs(usd: Double, bcvRate: Double): Long =
    kotlin.math.max(0L, (usd * bcvRate).roundToLong())

fun roundUsd2(value: Double): Double =
    kotlin.math.round(value * 100.0) / 100.0

fun currentCalendarMonthStartMillis(): Long {
    val cal = Calendar.getInstance()
    cal.set(Calendar.DAY_OF_MONTH, 1)
    cal.set(Calendar.HOUR_OF_DAY, 0)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    return cal.timeInMillis
}

fun effectivePeriodStartMillis(business: BusinessProfileEntity?): Long {
    val custom = business?.activePeriodStartMillis ?: 0L
    return if (custom > 0L) custom else currentCalendarMonthStartMillis()
}

fun effectivePeriodLabel(business: BusinessProfileEntity?): String {
    val custom = business?.activePeriodLabel?.trim().orEmpty()
    if (custom.isNotBlank()) return custom
    val fmt = SimpleDateFormat("MMMM yyyy", Locale("es", "VE"))
    return fmt.format(Date(effectivePeriodStartMillis(business)))
        .replaceFirstChar { it.uppercase(Locale("es", "VE")) }
}

fun monthKeyFromMillis(millis: Long): String =
    SimpleDateFormat("yyyy-MM", Locale.US).format(Date(millis))

fun formatMonthKeyLabel(monthKey: String): String {
    val parts = monthKey.split("-")
    if (parts.size != 2) return monthKey
    val year = parts[0].toIntOrNull() ?: return monthKey
    val month = parts[1].toIntOrNull() ?: return monthKey
    val cal = Calendar.getInstance().apply {
        set(Calendar.YEAR, year)
        set(Calendar.MONTH, (month - 1).coerceIn(0, 11))
        set(Calendar.DAY_OF_MONTH, 1)
    }
    val fmt = SimpleDateFormat("MMM yyyy", Locale("es", "VE"))
    return fmt.format(cal.time).replace(".", "").replaceFirstChar { it.uppercase(Locale("es", "VE")) }
}

fun monthRangeMillis(monthKey: String): Pair<Long, Long> {
    val parts = monthKey.split("-")
    val cal = Calendar.getInstance()
    if (parts.size == 2) {
        val y = parts[0].toIntOrNull()
        val m = parts[1].toIntOrNull()
        if (y != null && m != null) {
            cal.set(Calendar.YEAR, y)
            cal.set(Calendar.MONTH, (m - 1).coerceIn(0, 11))
        }
    }
    cal.set(Calendar.DAY_OF_MONTH, 1)
    cal.set(Calendar.HOUR_OF_DAY, 0)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    val start = cal.timeInMillis
    cal.add(Calendar.MONTH, 1)
    val endExclusive = cal.timeInMillis
    return start to endExclusive
}

@Keep
enum class EmployeeRole(val label: String) {
    ADMIN("Administrador"),
    CASHIER("Cajero/Vendedor");

    companion object {
        fun fromRaw(raw: String?): EmployeeRole =
            entries.firstOrNull { it.name == raw } ?: CASHIER
    }
}

@Keep
enum class TransactionType(val suffix: String, val label: String) {
    SALE("_V", "Venta"),
    CREDIT("_C", "Crédito"),
    ADVANCE("_A", "Avance"),
    CREDIT_ADVANCE("_CA", "Crédito Avance"),
    CREDIT_PAYMENT("_PC", "Pago Crédito"),
    WASTE("_M", "Merma"),
    RETURN("_D", "Devolución");

    companion object {
        fun fromRaw(raw: String?): TransactionType =
            entries.firstOrNull { it.name == raw } ?: SALE
    }
}

@Keep
enum class PaymentMethodType(val label: String, val currency: String, val needsReference: Boolean, val needsBank: Boolean) {
    PAGO_MOVIL("Pago Móvil (Bs)", "BS", true, true),
    POS_BS("Punto de Venta (Bs)", "BS", true, true),
    BIOPAGO("Biopago (Bs)", "BS", true, false),
    CASH_BS("Efectivo (Bs)", "BS", false, false),
    DIGITAL_USD("Digital $ / Zelle / Binance", "USD", true, false),
    CASH_USD("Efectivo ($)", "USD", false, false);

    companion object {
        fun fromRaw(raw: String?): PaymentMethodType =
            entries.firstOrNull { it.name == raw } ?: CASH_USD
    }
}

@Keep
enum class ChangeMethodType(val label: String, val currency: String) {
    VUELTO_PAGO_MOVIL("Vuelto Pago Móvil (Bs)", "BS"),
    VUELTO_CASH_BS("Vuelto Efectivo (Bs)", "BS"),
    VUELTO_DIGITAL_USD("Vuelto Digital ($)", "USD"),
    VUELTO_CASH_USD("Vuelto Efectivo ($)", "USD");

    companion object {
        fun fromRaw(raw: String?): ChangeMethodType =
            entries.firstOrNull { it.name == raw } ?: VUELTO_CASH_BS
    }
}

@Keep
enum class ExpenseCategory(val label: String) {
    SUPPLIES("Insumos del Local"),
    FIXED_SERVICES("Servicios y Gastos Fijos"),
    PAYROLL("Nómina / Adelantos"),
    MERCHANDISE("Mercancía (Contado)"),
    OTHER("Otros Egresos");

    companion object {
        fun fromRaw(raw: String?): ExpenseCategory =
            entries.firstOrNull { it.name == raw } ?: OTHER
    }
}

@Keep
enum class SupplierPaymentCondition(val label: String) {
    CASH("Contado"),
    CREDIT("A Crédito");

    companion object {
        fun fromRaw(raw: String?): SupplierPaymentCondition =
            entries.firstOrNull { it.name == raw } ?: CASH
    }
}

@Keep
enum class StockAdjustmentMode(val label: String) {
    ADD("+ Sumar"),
    SUBTRACT("- Restar"),
    SET_EXACT("= Fijar exacto");

    companion object {
        fun fromRaw(raw: String?): StockAdjustmentMode =
            entries.firstOrNull { it.name == raw } ?: SET_EXACT
    }
}

@Keep
enum class ResetScope(val label: String) {
    TRANSACTIONS_ONLY("Limpiar solo movimientos"),
    FULL_RESET("Reinicio completo (desde cero)")
}

@Keep
enum class PayableCategory(
    val label: String,
    val defaultExpenseCategory: ExpenseCategory,
    val receiptTitleUpper: String,
    val receiptTitleDisplay: String,
    val partyLabel: String,
    val itemLabel: String,
    val appliedSectionLabel: String,
    val pdfPrefix: String
) {
    SUPPLIER(
        label = "Proveedor",
        defaultExpenseCategory = ExpenseCategory.MERCHANDISE,
        receiptTitleUpper = "COMPROBANTE PAGO A PROVEEDOR",
        receiptTitleDisplay = "Comprobante Pago a Proveedor",
        partyLabel = "Proveedor",
        itemLabel = "Factura",
        appliedSectionLabel = "Facturas Aplicadas",
        pdfPrefix = "PagoProveedor"
    ),
    PAYROLL(
        label = "Nómina / Sueldos",
        defaultExpenseCategory = ExpenseCategory.PAYROLL,
        receiptTitleUpper = "COMPROBANTE PAGO DE NÓMINA",
        receiptTitleDisplay = "Comprobante Pago de Nómina",
        partyLabel = "Empleado / Beneficiario",
        itemLabel = "Recibo / Ref.",
        appliedSectionLabel = "Recibos / Períodos Aplicados",
        pdfPrefix = "PagoNomina"
    ),
    RENT(
        label = "Alquiler",
        defaultExpenseCategory = ExpenseCategory.FIXED_SERVICES,
        receiptTitleUpper = "COMPROBANTE PAGO DE ALQUILER",
        receiptTitleDisplay = "Comprobante Pago de Alquiler",
        partyLabel = "Arrendador / Beneficiario",
        itemLabel = "Recibo / Ref.",
        appliedSectionLabel = "Recibos / Cuotas Aplicadas",
        pdfPrefix = "PagoAlquiler"
    ),
    UTILITIES(
        label = "Servicios (Luz/Agua/Int.)",
        defaultExpenseCategory = ExpenseCategory.FIXED_SERVICES,
        receiptTitleUpper = "COMPROBANTE PAGO DE SERVICIOS",
        receiptTitleDisplay = "Comprobante Pago de Servicios",
        partyLabel = "Empresa / Servicio",
        itemLabel = "Recibo / Ref.",
        appliedSectionLabel = "Recibos / Servicios Aplicados",
        pdfPrefix = "PagoServicios"
    ),
    OTHER(
        label = "Otra Obligación",
        defaultExpenseCategory = ExpenseCategory.OTHER,
        receiptTitleUpper = "COMPROBANTE PAGO DE OBLIGACIÓN",
        receiptTitleDisplay = "Comprobante Pago de Obligación",
        partyLabel = "Beneficiario / Acreedor",
        itemLabel = "Obligación / Ref.",
        appliedSectionLabel = "Obligaciones Aplicadas",
        pdfPrefix = "PagoObligacion"
    );

    companion object {
        fun fromRaw(raw: String?): PayableCategory =
            entries.firstOrNull { it.name == raw } ?: SUPPLIER
    }
}

@Keep
enum class PayableRecurrence(val label: String) {
    ONE_TIME("Único"),
    WEEKLY("Semanal"),
    BIWEEKLY("Quincenal"),
    MONTHLY("Mensual");

    companion object {
        fun fromRaw(raw: String?): PayableRecurrence =
            entries.firstOrNull { it.name == raw } ?: ONE_TIME
    }
}

@Keep
enum class ReportModality(val label: String) {
    SUMMARY("Resumido"),
    DETAILED("Detallado"),
    COMPLETE("Completo")
}

fun nextRecurringDueDateMillis(currentDueMillis: Long, recurrence: PayableRecurrence): Long {
    val base = if (currentDueMillis > 0L) currentDueMillis else System.currentTimeMillis()
    val cal = Calendar.getInstance().apply { timeInMillis = base }
    when (recurrence) {
        PayableRecurrence.ONE_TIME -> return 0L
        PayableRecurrence.WEEKLY -> cal.add(Calendar.DAY_OF_YEAR, 7)
        PayableRecurrence.BIWEEKLY -> cal.add(Calendar.DAY_OF_YEAR, 14)
        PayableRecurrence.MONTHLY -> cal.add(Calendar.MONTH, 1)
    }
    return cal.timeInMillis
}

@Keep
@JsonClass(generateAdapter = true)
data class CartLineItem(
    val productId: String = "",
    val barcode: String = "",
    val description: String = "",
    val quantity: Double = 1.0,
    val retailMode: Boolean = false,
    val soldByWeight: Boolean = false,
    val unitPriceUsd: Double = 0.0,
    val totalUsd: Double = 0.0,
    val unitCostUsd: Double = 0.0
)

@Keep
@JsonClass(generateAdapter = true)
data class PaymentSplit(
    val method: String = PaymentMethodType.CASH_USD.name,
    val bank: String = "",
    val reference: String = "",
    val amountOriginal: Double = 0.0,
    val currency: String = "USD"
)

@Keep
@JsonClass(generateAdapter = true)
data class ChangeSplit(
    val method: String = ChangeMethodType.VUELTO_CASH_BS.name,
    val reference: String = "",
    val amountOriginal: Double = 0.0,
    val currency: String = "BS"
)

@Keep
@JsonClass(generateAdapter = true)
data class ComboItemRef(
    val productId: String = "",
    val description: String = "",
    val quantity: Double = 1.0
)

@Keep
@JsonClass(generateAdapter = true)
data class SupplierLineItem(
    val productId: String = "",
    val barcode: String = "",
    val description: String = "",
    val quantity: Double = 1.0,
    val unitCostUsd: Double = 0.0,
    val ivaPercent: Double = 0.0,
    val profitPercent: Double = 30.0
)

@Entity(tableName = "businesses")
data class BusinessProfileEntity(
    @PrimaryKey val id: String,
    val name: String,
    val rif: String,
    val businessType: String,
    val phone: String = "",
    val address: String = "",
    val logoBase64: String? = null,
    val posBanks: List<String> = listOf("BBVA Provincial", "Banplus", "Mercantil", "Banesco"),
    val pagoMovilBanks: List<String> = listOf("Banco de Venezuela", "Banplus", "Banesco", "Mercantil", "BBVA Provincial"),
    val nextControlNumber: Long = 1L,
    val dueAlertDays: Long = 2L,
    val activePeriodStartMillis: Long = 0L,
    val activePeriodLabel: String = "",
    val active: Boolean = true,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "employees")
data class EmployeeEntity(
    @PrimaryKey val id: String,
    val businessId: String,
    val code: String,
    val name: String,
    val role: String = EmployeeRole.CASHIER.name,
    val pin: String = "0000",
    val active: Boolean = true,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "products")
data class ProductEntity(
    @PrimaryKey val id: String,
    val businessId: String,
    val barcode: String,
    val description: String,
    val stock: Double = 0.0,
    val minStock: Double = 2.0,
    val unitCostUsd: Double = 0.0,
    val profitPercent: Double = 30.0,
    val salePriceUsd: Double = 0.0,
    val retailPercent: Double = 35.0,
    val retailPriceUsd: Double = 0.0,
    val soldByWeight: Boolean = false,
    val category: String = "",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "combos")
data class ComboEntity(
    @PrimaryKey val id: String,
    val businessId: String,
    val name: String,
    val comboPriceUsd: Double,
    val items: List<ComboItemRef> = emptyList(),
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "customers")
data class CustomerEntity(
    @PrimaryKey val id: String,
    val businessId: String,
    val docId: String,
    val name: String,
    val phone: String = "",
    val address: String = "",
    val notes: String = "",
    val pendingDebtUsd: Double = 0.0,
    val active: Boolean = true,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "transactions")
data class PosTransactionEntity(
    @PrimaryKey val id: String,
    val businessId: String,
    val controlNumber: Long,
    val suffix: String,
    val txType: String,
    val employeeId: String,
    val employeeName: String,
    val customerId: String = "",
    val customerName: String = "",
    val customerDocId: String = "",
    val bcvRate: Double,
    val deliveryEnabled: Boolean = false,
    val deliveryAddress: String = "",
    val deliveryFeeUsd: Double = 0.0,
    val advanceAmountBs: Double = 0.0,
    val advanceTotalBs: Double = 0.0,
    val subtotalUsd: Double = 0.0,
    val discountUsd: Double = 0.0,
    val discountReason: String = "",
    val discountAuthorizedById: String = "",
    val discountAuthorizedByName: String = "",
    val discountAuthorizedByRole: String = "",
    val totalUsd: Double = 0.0,
    val totalBs: Long = 0L,
    val paidUsdEquivalent: Double = 0.0,
    val creditRemainingUsd: Double = 0.0,
    val creditPaid: Boolean = true,
    val forgivenUsd: Double = 0.0,
    val items: List<CartLineItem> = emptyList(),
    val payments: List<PaymentSplit> = emptyList(),
    val changes: List<ChangeSplit> = emptyList(),
    val notes: String = "",
    val dateKey: String,
    val sourceTxId: String = "",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Keep
@JsonClass(generateAdapter = true)
data class SupplierPaymentAllocation(
    val invoiceId: String = "",
    val invoiceNumber: String = "",
    val invoiceTotalUsd: Double = 0.0,
    val previousRemainingUsd: Double = 0.0,
    val amountAppliedUsd: Double = 0.0,
    val discountAppliedUsd: Double = 0.0,
    val newRemainingUsd: Double = 0.0,
    val settled: Boolean = false
)

@Entity(tableName = "suppliers")
data class SupplierEntity(
    @PrimaryKey val id: String,
    val businessId: String,
    val name: String,
    val rif: String = "",
    val phone: String = "",
    val contactName: String = "",
    val address: String = "",
    val notes: String = "",
    val active: Boolean = true,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "supplier_invoices")
data class SupplierInvoiceEntity(
    @PrimaryKey val id: String,
    val businessId: String,
    val supplierId: String = "",
    val supplierName: String,
    val invoiceNumber: String,
    val invoiceDateMillis: Long,
    val paymentCondition: String = SupplierPaymentCondition.CASH.name,
    val paymentMethod: String = "",
    val paymentReference: String = "",
    val creditDays: Long = 0L,
    val dueDateMillis: Long = 0L,
    val earlyDiscountDays: Long = 0L,
    val earlyDiscountPercent: Double = 0.0,
    val totalUsd: Double = 0.0,
    val paidUsd: Double = 0.0,
    val remainingUsd: Double = 0.0,
    val paid: Boolean = true,
    val paidDateMillis: Long = 0L,
    val manualPayable: Boolean = false,
    val payableCategory: String = PayableCategory.SUPPLIER.name,
    val recurrence: String = PayableRecurrence.ONE_TIME.name,
    val attachmentPath: String = "",
    val attachmentMimeType: String = "",
    val notes: String = "",
    val items: List<SupplierLineItem> = emptyList(),
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "supplier_payments")
data class SupplierPaymentEntity(
    @PrimaryKey val id: String,
    val businessId: String,
    val supplierName: String,
    val paymentDateMillis: Long,
    val paymentMethod: String,
    val bank: String = "",
    val recipientName: String = "",
    val recipientPhone: String = "",
    val recipientDocId: String = "",
    val reference: String = "",
    val currency: String = "USD",
    val amountOriginal: Double = 0.0,
    val bcvRate: Double = 1.0,
    val totalPaidUsd: Double = 0.0,
    val totalPaidBs: Long = 0L,
    val earlyDiscountUsd: Double = 0.0,
    val screenshotPath: String = "",
    val allocations: List<SupplierPaymentAllocation> = emptyList(),
    val notes: String = "",
    val dateKey: String = "",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

fun isRealMerchandisePurchase(invoice: SupplierInvoiceEntity): Boolean =
    PayableCategory.fromRaw(invoice.payableCategory) == PayableCategory.SUPPLIER &&
        !invoice.manualPayable

fun resolvePaymentPayableCategory(
    payment: SupplierPaymentEntity,
    invoices: List<SupplierInvoiceEntity>,
    expenses: List<ExpenseEntity> = emptyList()
): PayableCategory {
    val allocIds = payment.allocations
        .mapNotNull { it.invoiceId.takeIf { id -> id.isNotBlank() } }
        .toSet()
    if (allocIds.isNotEmpty()) {
        val matched = invoices.filter { it.id in allocIds }
        if (matched.isNotEmpty()) {
            val nonSupplier = matched.firstOrNull {
                PayableCategory.fromRaw(it.payableCategory) != PayableCategory.SUPPLIER
            }
            return if (nonSupplier != null) {
                PayableCategory.fromRaw(nonSupplier.payableCategory)
            } else {
                PayableCategory.fromRaw(matched.first().payableCategory)
            }
        }
    }
    val allocNums = payment.allocations
        .mapNotNull { it.invoiceNumber.trim().lowercase(Locale.getDefault()).takeIf { n -> n.isNotBlank() } }
        .toSet()
    if (allocNums.isNotEmpty()) {
        val matchedByNum = invoices.filter {
            it.supplierName.equals(payment.supplierName, ignoreCase = true) &&
                it.invoiceNumber.trim().lowercase(Locale.getDefault()) in allocNums
        }
        if (matchedByNum.isNotEmpty()) {
            val nonSupplier = matchedByNum.firstOrNull {
                PayableCategory.fromRaw(it.payableCategory) != PayableCategory.SUPPLIER
            }
            return if (nonSupplier != null) {
                PayableCategory.fromRaw(nonSupplier.payableCategory)
            } else {
                PayableCategory.fromRaw(matchedByNum.first().payableCategory)
            }
        }
    }
    val linkedExp = expenses.firstOrNull { it.id == "exp_${payment.id}" }
    if (linkedExp != null) {
        PayableCategory.entries.firstOrNull { cat ->
            linkedExp.description.contains("(${cat.label})", ignoreCase = true)
        }?.let { return it }
    }
    return PayableCategory.SUPPLIER
}

@Entity(tableName = "expenses")
data class ExpenseEntity(
    @PrimaryKey val id: String,
    val businessId: String,
    val category: String,
    val description: String,
    val currency: String,
    val amountOriginal: Double,
    val bcvRate: Double,
    val amountUsd: Double,
    val amountBs: Long,
    val paymentMethod: String,
    val reference: String = "",
    val dateKey: String,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "daily_closings")
data class DailyClosingEntity(
    @PrimaryKey val id: String,
    val businessId: String,
    val dateKey: String,
    val bcvRate: Double,
    val totalIncomeUsd: Double,
    val totalIncomeBs: Long,
    val totalChangeBs: Long,
    val totalChangeUsd: Double,
    val totalExpensesUsd: Double,
    val totalExpensesBs: Long,
    val netCashUsd: Double,
    val netCashBs: Long,
    val photoPaths: List<String> = emptyList(),
    val notes: String = "",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "held_invoices")
data class HeldInvoiceEntity(
    @PrimaryKey val id: String,
    val businessId: String,
    val label: String,
    val customerId: String = "",
    val customerName: String = "",
    val deliveryEnabled: Boolean = false,
    val deliveryAddress: String = "",
    val deliveryFeeUsd: Double = 0.0,
    val advanceBs: Double = 0.0,
    val items: List<CartLineItem> = emptyList(),
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "stock_adjustments")
data class StockAdjustmentEntity(
    @PrimaryKey val id: String,
    val businessId: String,
    val productId: String,
    val productBarcode: String = "",
    val productDescription: String,
    val previousStock: Double,
    val newStock: Double,
    val delta: Double,
    val adjustmentMode: String = StockAdjustmentMode.SET_EXACT.name,
    val reason: String = "",
    val employeeId: String = "",
    val employeeName: String = "",
    val dateKey: String = "",
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
)
