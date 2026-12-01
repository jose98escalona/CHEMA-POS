package com.example.data.model

import java.util.Locale

data class PayeeProfile(
    val displayName: String,
    val paymentMethod: String,
    val bank: String,
    val recipientName: String,
    val recipientDocId: String,
    val recipientPhone: String,
    val currency: String,
    val lastPaidMillis: Long,
    val fromPaymentHistory: Boolean
)

fun normalizePayeeKey(raw: String): String =
    raw.trim().lowercase(Locale.getDefault()).replace(Regex("\\s+"), " ")

/**
 * Construye un directorio unificado de beneficiarios y proveedores ordenados del más reciente
 * al más antiguo, combinando el historial real de pagos (`SupplierPaymentEntity`) con la ficha
 * de proveedores (`SupplierEntity`) como respaldo si aún no hay pagos registrados.
 */
fun buildPayeeDirectory(
    supplierPayments: List<SupplierPaymentEntity>,
    suppliers: List<SupplierEntity> = emptyList()
): List<PayeeProfile> {
    val byKey = linkedMapOf<String, PayeeProfile>()
    val supplierByKey = suppliers
        .filter { it.name.isNotBlank() }
        .associateBy { normalizePayeeKey(it.name) }

    supplierPayments
        .sortedByDescending { it.paymentDateMillis }
        .forEach { p ->
            val partyKey = normalizePayeeKey(p.supplierName)
            if (partyKey.isNotBlank() && partyKey !in byKey) {
                val sup = supplierByKey[partyKey]
                val recName = p.recipientName.trim().ifBlank { sup?.contactName?.trim().orEmpty() }
                val recDoc = p.recipientDocId.trim().ifBlank { sup?.rif?.trim().orEmpty() }
                val recPhone = p.recipientPhone.trim().ifBlank { sup?.phone?.trim().orEmpty() }
                byKey[partyKey] = PayeeProfile(
                    displayName = p.supplierName.trim(),
                    paymentMethod = p.paymentMethod.trim().ifBlank { "Pago Móvil" },
                    bank = p.bank.trim(),
                    recipientName = recName,
                    recipientDocId = recDoc,
                    recipientPhone = recPhone,
                    currency = p.currency.trim().uppercase(Locale.US).takeIf { it == "BS" || it == "USD" }
                        ?: if (p.paymentMethod == "Pago Móvil" || p.paymentMethod == "Efectivo (Bs)") "BS" else "USD",
                    lastPaidMillis = p.paymentDateMillis,
                    fromPaymentHistory = true
                )
            }
            val recKey = normalizePayeeKey(p.recipientName)
            if (recKey.isNotBlank() && recKey !in byKey) {
                byKey[recKey] = PayeeProfile(
                    displayName = p.recipientName.trim(),
                    paymentMethod = p.paymentMethod.trim().ifBlank { "Pago Móvil" },
                    bank = p.bank.trim(),
                    recipientName = p.recipientName.trim(),
                    recipientDocId = p.recipientDocId.trim(),
                    recipientPhone = p.recipientPhone.trim(),
                    currency = p.currency.trim().uppercase(Locale.US).takeIf { it == "BS" || it == "USD" }
                        ?: if (p.paymentMethod == "Pago Móvil" || p.paymentMethod == "Efectivo (Bs)") "BS" else "USD",
                    lastPaidMillis = p.paymentDateMillis,
                    fromPaymentHistory = true
                )
            }
        }

    suppliers
        .filter { it.active && it.name.isNotBlank() }
        .forEach { sup ->
            val key = normalizePayeeKey(sup.name)
            if (key !in byKey && (sup.rif.isNotBlank() || sup.phone.isNotBlank() || sup.contactName.isNotBlank())) {
                byKey[key] = PayeeProfile(
                    displayName = sup.name.trim(),
                    paymentMethod = "Pago Móvil",
                    bank = "",
                    recipientName = sup.contactName.trim().ifBlank { sup.name.trim() },
                    recipientDocId = sup.rif.trim(),
                    recipientPhone = sup.phone.trim(),
                    currency = "BS",
                    lastPaidMillis = 0L,
                    fromPaymentHistory = false
                )
            }
        }

    return byKey.values.toList()
}

/**
 * Busca el perfil de pago más reciente para un proveedor, arrendador o empleado dado.
 */
fun resolvePayeeProfile(
    queryName: String,
    supplierPayments: List<SupplierPaymentEntity>,
    suppliers: List<SupplierEntity> = emptyList()
): PayeeProfile? {
    val key = normalizePayeeKey(queryName)
    if (key.isBlank()) return null
    val dir = buildPayeeDirectory(supplierPayments, suppliers)
    return dir.firstOrNull { normalizePayeeKey(it.displayName) == key }
        ?: dir.firstOrNull { normalizePayeeKey(it.recipientName) == key }
}

/**
 * Devuelve todos los nombres históricos sugeridos para autocompletar beneficiarios/proveedores.
 */
fun collectPayeeNameSuggestions(
    invoices: List<SupplierInvoiceEntity>,
    supplierPayments: List<SupplierPaymentEntity>,
    suppliers: List<SupplierEntity>,
    categoryFilter: PayableCategory? = null
): List<String> {
    val result = linkedMapOf<String, String>()
    supplierPayments
        .sortedByDescending { it.paymentDateMillis }
        .forEach { p ->
            val clean = p.supplierName.trim()
            if (clean.isNotBlank()) {
                result.putIfAbsent(normalizePayeeKey(clean), clean)
            }
        }
    invoices
        .filter { categoryFilter == null || PayableCategory.fromRaw(it.payableCategory) == categoryFilter }
        .sortedByDescending { it.createdAtMillis }
        .forEach { inv ->
            val clean = inv.supplierName.trim()
            if (clean.isNotBlank()) {
                result.putIfAbsent(normalizePayeeKey(clean), clean)
            }
        }
    if (categoryFilter == null || categoryFilter == PayableCategory.SUPPLIER) {
        suppliers.filter { it.active && it.name.isNotBlank() }.forEach { sup ->
            val clean = sup.name.trim()
            result.putIfAbsent(normalizePayeeKey(clean), clean)
        }
    }
    return result.values.toList()
}
