package com.example.data.model

import androidx.annotation.Keep
import com.squareup.moshi.JsonClass
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

enum class LineCreditStatus {
    COVERED,
    PARTIAL,
    PENDING
}

data class InvoiceItemBalance(
    val lineKey: String,
    val productId: String,
    val barcode: String,
    val description: String,
    val soldByWeight: Boolean,
    val originalQty: Double,
    val originalUnitPriceUsd: Double,
    val originalNetUsd: Double,
    val coveredBeforeUsd: Double,
    val coveredBeforeQty: Double,
    val remainingUsd: Double,
    val remainingQty: Double,
    val status: LineCreditStatus,
    val isNonProductFee: Boolean = false
) {
    val coveredPctBefore: Int
        get() = if (originalNetUsd > 0.005) {
            ((coveredBeforeUsd / originalNetUsd) * 100.0).toInt().coerceIn(0, 100)
        } else 0

    val remainingPct: Int
        get() = (100 - coveredPctBefore).coerceIn(0, 100)
}

@Keep
@JsonClass(generateAdapter = true)
data class DebtCollectionLine(
    val sourceTxId: String,
    val sourceControlLabel: String,
    val sourceDateMillis: Long,
    val lineKey: String,
    val productId: String = "",
    val barcode: String = "",
    val description: String = "",
    val originalRemainingQty: Double = 1.0,
    val originalRemainingUsd: Double = 0.0,
    val quantity: Double = 1.0,
    val soldByWeight: Boolean = false,
    val unitPriceUsd: Double = 0.0,
    val totalUsd: Double = 0.0,
    val isNonProductFee: Boolean = false,
    val isPreviouslyPartial: Boolean = false,
    val originalInvoiceItemQty: Double = 1.0,
    val originalInvoiceItemTotalUsd: Double = 0.0
)

const val MANUAL_CREDIT_SOURCE_MARKER = "MANUAL_CREDIT"

fun isManualCreditTransaction(tx: PosTransactionEntity): Boolean =
    tx.sourceTxId == MANUAL_CREDIT_SOURCE_MARKER

data class ManualCreditCartEntry(
    val txId: String,
    val controlLabel: String,
    val description: String,
    val remainingUsd: Double,
    val createdAtMillis: Long
)

data class DebtCollectionLoadResult(
    val productLines: List<DebtCollectionLine>,
    val manualCreditEntries: List<ManualCreditCartEntry>,
    val legacyManualDebtUsd: Double
)

data class CoveredCreditLineDetail(
    val sourceTxId: String,
    val sourceControlLabel: String,
    val lineKey: String,
    val productId: String,
    val barcode: String,
    val description: String,
    val soldByWeight: Boolean,
    val coveredQty: Double,
    val remainingAfterQty: Double,
    val originalQty: Double,
    val coveredUsd: Double,
    val remainingAfterUsd: Double,
    val isPartialFraction: Boolean,
    val isNonProductFee: Boolean
) {
    fun toCartLineItem(): CartLineItem {
        val label = if (isPartialFraction) {
            val pct = if (originalQty > 0.0001) {
                ((coveredQty / originalQty) * 100.0).toInt().coerceIn(1, 99)
            } else 50
            "$description [Abono $pct% $sourceControlLabel • Resta $${String.format(Locale.US, "%.2f", remainingAfterUsd)}]"
        } else {
            "$description ($sourceControlLabel)"
        }
        val safeQty = if (coveredQty > 0.0001) coveredQty else 1.0
        val unitPrice = roundUsd2(coveredUsd / safeQty)
        return CartLineItem(
            productId = productId,
            barcode = barcode,
            description = label,
            quantity = safeQty,
            retailMode = false,
            soldByWeight = soldByWeight,
            unitPriceUsd = unitPrice,
            totalUsd = roundUsd2(coveredUsd),
            unitCostUsd = 0.0
        )
    }
}

data class CreditInvoiceAllocationResult(
    val originalTx: PosTransactionEntity,
    val previousRemainingUsd: Double,
    val appliedUsd: Double,
    val newRemainingUsd: Double,
    val settled: Boolean,
    val coveredLines: List<CoveredCreditLineDetail>
)

data class CreditAllocationPlan(
    val invoiceResults: List<CreditInvoiceAllocationResult>,
    val coveredLineDetails: List<CoveredCreditLineDetail>,
    val totalAppliedToInvoicesUsd: Double,
    val unallocatedRemainderUsd: Double,
    val updatedTransactionsMap: Map<String, PosTransactionEntity>,
    val summaryNote: String
)

fun roundQtyBalance(q: Double, byWeight: Boolean): Double =
    if (byWeight) round(q * 1000.0) / 1000.0 else round(q * 100.0) / 100.0

/**
 * Devuelve todas las transacciones de crédito abiertas (con saldo pendiente > $0.005)
 * ordenadas cronológicamente (FIFO: más antiguas primero).
 */
fun customerOpenCreditTransactions(
    customerId: String,
    transactions: List<PosTransactionEntity>
): List<PosTransactionEntity> {
    if (customerId.isBlank()) return emptyList()
    return transactions.filter {
        it.customerId == customerId &&
            it.txType != TransactionType.CREDIT_PAYMENT.name &&
            it.txType != TransactionType.RETURN.name &&
            it.txType != TransactionType.WASTE.name &&
            !it.creditPaid &&
            it.creditRemainingUsd > 0.005
    }.sortedBy { it.createdAtMillis }
}

/**
 * Calcula la deuda total acumulada REAL de un cliente sumando todas sus facturas/créditos pendientes.
 * Mantiene compatibilidad con saldos manuales heredados si el cliente no tiene facturas a crédito registradas.
 */
fun effectiveCustomerPendingDebtUsd(
    customer: CustomerEntity,
    transactions: List<PosTransactionEntity>
): Double {
    val openTxs = customerOpenCreditTransactions(customer.id, transactions)
    if (openTxs.isNotEmpty()) {
        return roundUsd2(openTxs.sumOf { it.creditRemainingUsd })
    }
    val hasCreditTxs = transactions.any {
        it.customerId == customer.id &&
            (it.txType == TransactionType.CREDIT.name || it.txType == TransactionType.CREDIT_ADVANCE.name)
    }
    return if (hasCreditTxs) 0.0 else roundUsd2(customer.pendingDebtUsd.coerceAtLeast(0.0))
}

private data class RawInvoiceLine(
    val lineKey: String,
    val productId: String,
    val barcode: String,
    val description: String,
    val soldByWeight: Boolean,
    val originalQty: Double,
    val originalUnitPriceUsd: Double,
    val netUsd: Double,
    val isNonProductFee: Boolean
)

/**
 * Descompone una factura a crédito en sus líneas (productos + delivery/avance si existen),
 * aplicando lo ya pagado previamente (FIFO) para conocer qué quedó cubierto, qué fracción se abonó
 * y qué saldo/cantidad resta pendiente en cada ítem.
 */
fun computeInvoiceItemBalances(tx: PosTransactionEntity): List<InvoiceItemBalance> {
    val invoiceTotal = roundUsd2(tx.totalUsd.coerceAtLeast(0.0))
    val remainingTarget = roundUsd2(tx.creditRemainingUsd.coerceIn(0.0, maxOf(invoiceTotal, tx.creditRemainingUsd)))
    val alreadyPaid = roundUsd2((invoiceTotal - remainingTarget).coerceAtLeast(0.0))

    val rawLines = mutableListOf<RawInvoiceLine>()
    val itemsSum = tx.items.sumOf { it.totalUsd.coerceAtLeast(0.0) }
    val deliveryUsd = if (tx.deliveryEnabled && tx.deliveryFeeUsd > 0.005) roundUsd2(tx.deliveryFeeUsd) else 0.0
    val advanceUsd = if (tx.advanceTotalBs > 0.005) roundUsd2(tx.advanceTotalBs / tx.bcvRate.coerceAtLeast(0.01)) else 0.0
    val grossSum = itemsSum + deliveryUsd + advanceUsd
    val discountRatio = if (tx.discountUsd > 0.005 && grossSum > 0.005) {
        (invoiceTotal / grossSum).coerceIn(0.0, 1.0)
    } else 1.0

    tx.items.forEachIndexed { idx, item ->
        val net = roundUsd2(item.totalUsd.coerceAtLeast(0.0) * discountRatio)
        if (net > 0.0001 || item.totalUsd <= 0.0001) {
            rawLines.add(
                RawInvoiceLine(
                    lineKey = "item_$idx",
                    productId = item.productId,
                    barcode = item.barcode,
                    description = item.description,
                    soldByWeight = item.soldByWeight,
                    originalQty = item.quantity.coerceAtLeast(0.0),
                    originalUnitPriceUsd = item.unitPriceUsd.coerceAtLeast(0.0),
                    netUsd = net,
                    isNonProductFee = false
                )
            )
        }
    }
    if (deliveryUsd > 0.005) {
        rawLines.add(
            RawInvoiceLine(
                lineKey = "delivery",
                productId = "",
                barcode = "",
                description = "Delivery${if (tx.deliveryAddress.isNotBlank()) " (${tx.deliveryAddress})" else ""}",
                soldByWeight = false,
                originalQty = 1.0,
                originalUnitPriceUsd = roundUsd2(deliveryUsd * discountRatio),
                netUsd = roundUsd2(deliveryUsd * discountRatio),
                isNonProductFee = true
            )
        )
    }
    if (advanceUsd > 0.005) {
        rawLines.add(
            RawInvoiceLine(
                lineKey = "advance",
                productId = "",
                barcode = "",
                description = "Avance de Efectivo (+10%: ${tx.advanceTotalBs.toLong()} Bs)",
                soldByWeight = false,
                originalQty = 1.0,
                originalUnitPriceUsd = roundUsd2(advanceUsd * discountRatio),
                netUsd = roundUsd2(advanceUsd * discountRatio),
                isNonProductFee = true
            )
        )
    }

    if (rawLines.isEmpty()) {
        val synthTotal = maxOf(invoiceTotal, remainingTarget)
        val manualConcept = if (isManualCreditTransaction(tx)) {
            tx.notes.substringBefore(" | [").trim().ifBlank { "Crédito manual #${tx.controlNumber}${tx.suffix}" }
        } else {
            "Saldo Factura #${tx.controlNumber}${tx.suffix}"
        }
        rawLines.add(
            RawInvoiceLine(
                lineKey = "manual",
                productId = "",
                barcode = "",
                description = manualConcept,
                soldByWeight = false,
                originalQty = 1.0,
                originalUnitPriceUsd = synthTotal,
                netUsd = synthTotal,
                isNonProductFee = true
            )
        )
    } else {
        // Reconciliar cualquier centavo de diferencia por redondeo de descuento o tasa
        val currentSum = roundUsd2(rawLines.sumOf { it.netUsd })
        val expectedTotal = maxOf(invoiceTotal, remainingTarget)
        val diff = roundUsd2(expectedTotal - currentSum)
        if (abs(diff) >= 0.01 && rawLines.last().netUsd + diff > 0.005) {
            val last = rawLines.last()
            rawLines[rawLines.lastIndex] = last.copy(netUsd = roundUsd2(last.netUsd + diff))
        }
    }

    var paidLeft = alreadyPaid
    val mutableResult = rawLines.map { line ->
        val covUsd = roundUsd2(minOf(paidLeft, line.netUsd))
        val remUsd = roundUsd2((line.netUsd - covUsd).coerceAtLeast(0.0))
        paidLeft = roundUsd2((paidLeft - covUsd).coerceAtLeast(0.0))

        val status: LineCreditStatus
        val covQty: Double
        val remQty: Double
        when {
            line.netUsd <= 0.0001 || remUsd <= 0.005 -> {
                status = LineCreditStatus.COVERED
                covQty = line.originalQty
                remQty = 0.0
            }
            covUsd <= 0.005 -> {
                status = LineCreditStatus.PENDING
                covQty = 0.0
                remQty = line.originalQty
            }
            else -> {
                status = LineCreditStatus.PARTIAL
                val remRatio = (remUsd / line.netUsd).coerceIn(0.0, 1.0)
                val rawRemQty = roundQtyBalance(line.originalQty * remRatio, line.soldByWeight)
                remQty = if (rawRemQty <= 0.0001) {
                    if (line.soldByWeight) 0.001 else 0.01
                } else {
                    rawRemQty
                }
                covQty = roundQtyBalance((line.originalQty - remQty).coerceAtLeast(0.0), line.soldByWeight)
            }
        }

        InvoiceItemBalance(
            lineKey = line.lineKey,
            productId = line.productId,
            barcode = line.barcode,
            description = line.description,
            soldByWeight = line.soldByWeight,
            originalQty = line.originalQty,
            originalUnitPriceUsd = line.originalUnitPriceUsd,
            originalNetUsd = line.netUsd,
            coveredBeforeUsd = covUsd,
            coveredBeforeQty = covQty,
            remainingUsd = if (status == LineCreditStatus.COVERED) 0.0 else remUsd,
            remainingQty = remQty,
            status = status,
            isNonProductFee = line.isNonProductFee
        )
    }.toMutableList()

    // Garantizar que la suma exacta de remainingUsd de las líneas coincida al centavo con creditRemainingUsd
    val sumRem = roundUsd2(mutableResult.sumOf { it.remainingUsd })
    val remDiff = roundUsd2(remainingTarget - sumRem)
    if (abs(remDiff) >= 0.01) {
        val targetIdx = mutableResult.indexOfLast { it.remainingUsd > 0.005 }
            .takeIf { it >= 0 } ?: mutableResult.lastIndex
        val t = mutableResult[targetIdx]
        val fixedRem = roundUsd2((t.remainingUsd + remDiff).coerceAtLeast(0.0))
        mutableResult[targetIdx] = t.copy(
            remainingUsd = fixedRem,
            status = when {
                fixedRem <= 0.005 -> LineCreditStatus.COVERED
                t.coveredBeforeUsd > 0.005 -> LineCreditStatus.PARTIAL
                else -> LineCreditStatus.PENDING
            }
        )
    }

    return mutableResult
}

/**
 * Construye las líneas de deuda para cargar en Caja desde Créditos o desde la ficha del cliente.
 */
fun buildDebtCollectionLoad(
    customer: CustomerEntity,
    transactions: List<PosTransactionEntity>,
    targetInvoiceId: String? = null
): DebtCollectionLoadResult {
    val allOpen = customerOpenCreditTransactions(customer.id, transactions)
    val selectedTxs = if (targetInvoiceId.isNullOrBlank()) {
        allOpen
    } else {
        allOpen.filter { it.id == targetInvoiceId }
    }
    if (selectedTxs.isEmpty()) {
        val manual = if (targetInvoiceId.isNullOrBlank() && allOpen.isEmpty()) {
            roundUsd2(customer.pendingDebtUsd.coerceAtLeast(0.0))
        } else 0.0
        return DebtCollectionLoadResult(
            productLines = emptyList(),
            manualCreditEntries = emptyList(),
            legacyManualDebtUsd = manual
        )
    }

    val lines = mutableListOf<DebtCollectionLine>()
    val manualEntries = mutableListOf<ManualCreditCartEntry>()
    selectedTxs.forEach { tx ->
        val controlLabel = "#${tx.controlNumber}${tx.suffix}"
        if (isManualCreditTransaction(tx)) {
            val rem = roundUsd2(tx.creditRemainingUsd.coerceAtLeast(0.0))
            if (rem > 0.005) {
                val concept = tx.notes.substringBefore(" | [").trim().ifBlank { "Crédito manual" }
                manualEntries.add(
                    ManualCreditCartEntry(
                        txId = tx.id,
                        controlLabel = controlLabel,
                        description = concept,
                        remainingUsd = rem,
                        createdAtMillis = tx.createdAtMillis
                    )
                )
            }
        } else {
            val balances = computeInvoiceItemBalances(tx)
            balances.filter { it.remainingUsd > 0.005 }.forEach { bal ->
                val qty = if (bal.remainingQty > 0.0001) bal.remainingQty else 1.0
                val unitPrice = bal.remainingUsd / qty
                lines.add(
                    DebtCollectionLine(
                        sourceTxId = tx.id,
                        sourceControlLabel = controlLabel,
                        sourceDateMillis = tx.createdAtMillis,
                        lineKey = bal.lineKey,
                        productId = bal.productId,
                        barcode = bal.barcode,
                        description = bal.description,
                        originalRemainingQty = qty,
                        originalRemainingUsd = bal.remainingUsd,
                        quantity = qty,
                        soldByWeight = bal.soldByWeight,
                        unitPriceUsd = unitPrice,
                        totalUsd = bal.remainingUsd,
                        isNonProductFee = bal.isNonProductFee,
                        isPreviouslyPartial = bal.status == LineCreditStatus.PARTIAL,
                        originalInvoiceItemQty = bal.originalQty,
                        originalInvoiceItemTotalUsd = bal.originalNetUsd
                    )
                )
            }
        }
    }
    return DebtCollectionLoadResult(
        productLines = lines,
        manualCreditEntries = manualEntries,
        legacyManualDebtUsd = 0.0
    )
}

/**
 * Construye las líneas de deuda para cargar en Caja desde Créditos o desde la ficha del cliente.
 */
fun buildDebtCollectionLines(
    customer: CustomerEntity,
    transactions: List<PosTransactionEntity>,
    targetInvoiceId: String? = null
): Pair<List<DebtCollectionLine>, Double> {
    val load = buildDebtCollectionLoad(customer, transactions, targetInvoiceId)
    val manualUsd = roundUsd2(load.manualCreditEntries.sumOf { it.remainingUsd } + load.legacyManualDebtUsd)
    return load.productLines to manualUsd
}

/**
 * Aplica un abono o liquidación de deuda sobre las facturas seleccionadas (o en orden FIFO)
 * sin borrar ni tocar facturas no cubiertas, y calcula con precisión qué productos o fracciones
 * quedaron cubiertos y qué saldo resta pendiente.
 */
fun allocateCreditPayment(
    openTxs: List<PosTransactionEntity>,
    debtLinesInCart: List<DebtCollectionLine>,
    targetCreditTxIds: List<String>,
    amountToApplyUsd: Double,
    paymentControlLabel: String = "",
    paymentSummaryLabel: String = "",
    nowMillis: Long = System.currentTimeMillis()
): CreditAllocationPlan {
    val cleanTargetAmount = roundUsd2(amountToApplyUsd.coerceAtLeast(0.0))
    if (cleanTargetAmount <= 0.005 || openTxs.isEmpty()) {
        return CreditAllocationPlan(
            invoiceResults = emptyList(),
            coveredLineDetails = emptyList(),
            totalAppliedToInvoicesUsd = 0.0,
            unallocatedRemainderUsd = cleanTargetAmount,
            updatedTransactionsMap = emptyMap(),
            summaryNote = ""
        )
    }

    val orderedOpen = openTxs.sortedBy { it.createdAtMillis }
    val cartSourceIds = debtLinesInCart.map { it.sourceTxId }.toSet()
    val explicitIds = targetCreditTxIds.toSet()
    val combinedTargetIds = cartSourceIds + explicitIds

    val candidateTxs = if (combinedTargetIds.isNotEmpty()) {
        orderedOpen.filter { it.id in combinedTargetIds }
    } else {
        orderedOpen
    }

    var remainingPayment = cleanTargetAmount
    val invoiceResults = mutableListOf<CreditInvoiceAllocationResult>()
    val allCoveredDetails = mutableListOf<CoveredCreditLineDetail>()
    val updatedTxs = linkedMapOf<String, PosTransactionEntity>()

    candidateTxs.forEach { tx ->
        if (remainingPayment <= 0.005) return@forEach
        val prevRem = roundUsd2(tx.creditRemainingUsd.coerceAtLeast(0.0))
        if (prevRem <= 0.005) return@forEach

        val keptLinesForTx = debtLinesInCart.filter { it.sourceTxId == tx.id }
        val maxIntendedForTx = if (keptLinesForTx.isNotEmpty()) {
            minOf(prevRem, roundUsd2(keptLinesForTx.sumOf { it.totalUsd.coerceAtLeast(0.0) }))
        } else {
            prevRem
        }
        val appliedToTx = roundUsd2(minOf(remainingPayment, maxIntendedForTx))
        if (appliedToTx <= 0.005) return@forEach

        val balances = computeInvoiceItemBalances(tx).filter { it.remainingUsd > 0.005 }
        val keptByKey = keptLinesForTx.associateBy { it.lineKey }
        val orderedBalances = if (keptByKey.isNotEmpty()) {
            // Priorizar los ítems que el cajero mantuvo en Caja, luego el resto si hubiera excedente
            val kept = balances.filter { it.lineKey in keptByKey }
            val others = balances.filter { it.lineKey !in keptByKey }
            kept + others
        } else {
            balances
        }

        val controlLabel = "#${tx.controlNumber}${tx.suffix}"
        var leftForTxItems = appliedToTx
        val coveredForTx = mutableListOf<CoveredCreditLineDetail>()

        orderedBalances.forEach { bal ->
            if (leftForTxItems <= 0.005) return@forEach
            val lineRemBefore = bal.remainingUsd
            val keptEdit = keptByKey[bal.lineKey]
            val targetCapForLine = if (keptEdit != null && keptEdit.totalUsd > 0.005 && keptEdit.totalUsd < lineRemBefore) {
                minOf(lineRemBefore, roundUsd2(keptEdit.totalUsd))
            } else {
                lineRemBefore
            }

            val covUsd = roundUsd2(minOf(leftForTxItems, targetCapForLine))
            if (covUsd <= 0.005) return@forEach

            val remAfterUsd = roundUsd2((lineRemBefore - covUsd).coerceAtLeast(0.0))
            val isFullLineCleared = remAfterUsd <= 0.005
            val coveredQty: Double
            val remAfterQty: Double
            if (isFullLineCleared) {
                coveredQty = bal.remainingQty
                remAfterQty = 0.0
            } else {
                val frac = (covUsd / bal.originalNetUsd.coerceAtLeast(0.01)).coerceIn(0.0, 1.0)
                val rawCovQty = roundQtyBalance(bal.originalQty * frac, bal.soldByWeight)
                coveredQty = if (rawCovQty <= 0.0001) {
                    if (bal.soldByWeight) 0.001 else 0.01
                } else {
                    rawCovQty.coerceAtMost(bal.remainingQty)
                }
                remAfterQty = roundQtyBalance((bal.remainingQty - coveredQty).coerceAtLeast(0.0), bal.soldByWeight)
            }

            val detail = CoveredCreditLineDetail(
                sourceTxId = tx.id,
                sourceControlLabel = controlLabel,
                lineKey = bal.lineKey,
                productId = bal.productId,
                barcode = bal.barcode,
                description = bal.description,
                soldByWeight = bal.soldByWeight,
                coveredQty = coveredQty,
                remainingAfterQty = remAfterQty,
                originalQty = bal.originalQty,
                coveredUsd = covUsd,
                remainingAfterUsd = if (isFullLineCleared) 0.0 else remAfterUsd,
                isPartialFraction = !isFullLineCleared,
                isNonProductFee = bal.isNonProductFee
            )
            coveredForTx.add(detail)
            allCoveredDetails.add(detail)
            leftForTxItems = roundUsd2((leftForTxItems - covUsd).coerceAtLeast(0.0))
        }

        val rawNewRem = roundUsd2((prevRem - appliedToTx).coerceAtLeast(0.0))
        val settled = rawNewRem <= 0.01
        val finalRem = if (settled) 0.0 else rawNewRem

        val auditChunk = buildString {
            if (paymentControlLabel.isNotBlank()) {
                append("[$paymentControlLabel")
                if (paymentSummaryLabel.isNotBlank()) append(" $paymentSummaryLabel")
                append(": $${String.format(Locale.US, "%.2f", appliedToTx)}")
                if (settled) append(" (Liquidada)") else append(" (Resta $${String.format(Locale.US, "%.2f", finalRem)})")
                append("]")
            }
        }
        val nextNotes = if (auditChunk.isNotBlank()) {
            buildString {
                if (tx.notes.isNotBlank()) {
                    append(tx.notes.trim())
                    append(" | ")
                }
                append(auditChunk)
            }.take(500)
        } else {
            tx.notes
        }

        updatedTxs[tx.id] = tx.copy(
            creditRemainingUsd = finalRem,
            creditPaid = settled,
            notes = nextNotes,
            updatedAtMillis = nowMillis
        )
        invoiceResults.add(
            CreditInvoiceAllocationResult(
                originalTx = tx,
                previousRemainingUsd = prevRem,
                appliedUsd = appliedToTx,
                newRemainingUsd = finalRem,
                settled = settled,
                coveredLines = coveredForTx
            )
        )
        remainingPayment = roundUsd2((remainingPayment - appliedToTx).coerceAtLeast(0.0))
    }

    val totalApplied = roundUsd2(invoiceResults.sumOf { it.appliedUsd })
    val summaryNote = invoiceResults.joinToString(", ") { res ->
        val lbl = "#${res.originalTx.controlNumber}${res.originalTx.suffix}"
        if (res.settled) {
            "$lbl (Liquidada $${String.format(Locale.US, "%.2f", res.appliedUsd)})"
        } else {
            "$lbl (Abono $${String.format(Locale.US, "%.2f", res.appliedUsd)}, resta $${String.format(Locale.US, "%.2f", res.newRemainingUsd)})"
        }
    }

    return CreditAllocationPlan(
        invoiceResults = invoiceResults,
        coveredLineDetails = allCoveredDetails,
        totalAppliedToInvoicesUsd = totalApplied,
        unallocatedRemainderUsd = remainingPayment,
        updatedTransactionsMap = updatedTxs,
        summaryNote = summaryNote
    )
}

data class CleanCreditDeletionPlan(
    val customerId: String,
    val deletedCreditTxIds: Set<String>,
    val deletedRelatedTxIds: Set<String>,
    val allTxIdsToDelete: Set<String>,
    val stockDeltaByProductId: Map<String, Double>,
    val updatedPendingDebtUsd: Double
)

private fun containsExactControlCode(notes: String, code: String): Boolean {
    if (notes.isBlank() || code.isBlank()) return false
    val pattern = Regex("(?<![A-Za-z0-9_])${Regex.escape(code)}(?![A-Za-z0-9_])")
    return pattern.containsMatchIn(notes)
}

/**
 * Planifica la eliminación limpia de uno o todos los créditos pendientes de un cliente
 * sin registrar pagos, abonos ni ajustes de caja, y removiendo únicamente los movimientos
 * directamente vinculados para no dejar rastro en cierres ni reportes.
 */
fun planCleanCreditDeletion(
    customer: CustomerEntity,
    targetCreditTxIds: Set<String>,
    allTransactions: List<PosTransactionEntity>,
    deletingAllPending: Boolean = false
): CleanCreditDeletionPlan {
    val openCredits = customerOpenCreditTransactions(customer.id, allTransactions)
    val creditsToDelete = if (deletingAllPending) {
        openCredits
    } else {
        allTransactions.filter {
            it.id in targetCreditTxIds &&
                it.customerId == customer.id &&
                it.txType != TransactionType.CREDIT_PAYMENT.name &&
                it.txType != TransactionType.RETURN.name &&
                it.txType != TransactionType.WASTE.name
        }
    }

    val deletedCreditIds = creditsToDelete.map { it.id }.toSet()
    val deletedDocCodes = creditsToDelete.map { "#${it.controlNumber}${it.suffix}" }.toSet()
    val remainingCustomerCredits = allTransactions.filter {
        it.customerId == customer.id &&
            it.id !in deletedCreditIds &&
            (it.txType == TransactionType.CREDIT.name || it.txType == TransactionType.CREDIT_ADVANCE.name)
    }
    val remainingDocCodes = remainingCustomerCredits.map { "#${it.controlNumber}${it.suffix}" }.toSet()

    val deletedRelatedIds = allTransactions.filter { cand ->
        if (cand.id in deletedCreditIds) return@filter false
        when (cand.txType) {
            TransactionType.RETURN.name -> cand.sourceTxId in deletedCreditIds
            TransactionType.CREDIT_PAYMENT.name -> {
                if (cand.sourceTxId in deletedCreditIds) {
                    true
                } else if (cand.customerId == customer.id && cand.sourceTxId.isBlank() && deletedDocCodes.isNotEmpty()) {
                    val referencesDeleted = deletedDocCodes.any { containsExactControlCode(cand.notes, it) }
                    val referencesRemaining = remainingDocCodes.any { containsExactControlCode(cand.notes, it) }
                    referencesDeleted && !referencesRemaining
                } else {
                    false
                }
            }
            else -> false
        }
    }.map { it.id }.toSet()

    val allToDelete = deletedCreditIds + deletedRelatedIds

    // Revertir stock únicamente de los ítems aún no devueltos de las facturas a crédito eliminadas
    val stockDelta = linkedMapOf<String, Double>()
    creditsToDelete.forEach { tx ->
        if (!isManualCreditTransaction(tx) && tx.items.isNotEmpty()) {
            val priorReturns = allTransactions.filter {
                it.txType == TransactionType.RETURN.name && it.sourceTxId == tx.id
            }
            val returnedByKey = mutableMapOf<String, Double>()
            priorReturns.forEach { ret ->
                ret.items.forEach { rItem ->
                    val key = "${rItem.productId}|${rItem.retailMode}|${rItem.description}"
                    returnedByKey[key] = (returnedByKey[key] ?: 0.0) + rItem.quantity
                }
            }
            tx.items.forEach { line ->
                if (line.productId.isNotBlank() && line.quantity > 0.0001) {
                    val key = "${line.productId}|${line.retailMode}|${line.description}"
                    val alreadyReturned = returnedByKey[key] ?: 0.0
                    val consumed = minOf(line.quantity, alreadyReturned)
                    returnedByKey[key] = (alreadyReturned - consumed).coerceAtLeast(0.0)
                    val netToRestore = roundQtyBalance((line.quantity - consumed).coerceAtLeast(0.0), line.soldByWeight)
                    if (netToRestore > 0.0001) {
                        stockDelta[line.productId] = (stockDelta[line.productId] ?: 0.0) + netToRestore
                    }
                }
            }
        }
    }

    val updatedPendingDebt = if (deletingAllPending) {
        0.0
    } else {
        val remainingTransactions = allTransactions.filter { it.id !in allToDelete }
        val remainingOpen = customerOpenCreditTransactions(customer.id, remainingTransactions)
        roundUsd2(remainingOpen.sumOf { it.creditRemainingUsd }.coerceAtLeast(0.0))
    }

    return CleanCreditDeletionPlan(
        customerId = customer.id,
        deletedCreditTxIds = deletedCreditIds,
        deletedRelatedTxIds = deletedRelatedIds,
        allTxIdsToDelete = allToDelete,
        stockDeltaByProductId = stockDelta,
        updatedPendingDebtUsd = updatedPendingDebt
    )
}

