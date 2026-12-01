package com.example.data.model

import kotlin.math.roundToLong

data class MethodBreakdownEntry(
    val method: PaymentMethodType,
    val label: String,
    val currency: String,
    val amountOriginal: Double,
    val amountUsdEq: Double,
    val amountBsEq: Long
)

data class BankBreakdownEntry(
    val bankName: String,
    val amountBs: Long,
    val amountUsdEq: Double,
    val amountBsExact: Double = amountBs.toDouble()
)

data class PeriodFinancialSummary(
    val periodLabel: String,
    val bcvRate: Double,
    val allTransactions: List<PosTransactionEntity>,
    val salesTransactions: List<PosTransactionEntity>,
    val expenses: List<ExpenseEntity>,
    val methodBreakdowns: List<MethodBreakdownEntry>,
    val methodTotals: Map<String, Double>,
    val posBankTotalsBs: Map<String, Long>,
    val posBankBreakdowns: List<BankBreakdownEntry>,
    val pagoMovilBankTotalsBs: Map<String, Long>,
    val pagoMovilBankBreakdowns: List<BankBreakdownEntry>,
    val totalProductsSoldUsd: Double,
    val totalProductsSoldBs: Long,
    val totalIncomeUsd: Double,
    val totalIncomeBs: Long,
    val totalChangeUsd: Double,
    val totalChangeBs: Long,
    val totalExpensesUsd: Double,
    val totalExpensesBs: Long,
    val netCashUsd: Double,
    val netCashBs: Long,
    val totalDiscountsUsd: Double,
    val estimatedGrossProfitUsd: Double,
    val posBankTotalsBsExact: Map<String, Double> = posBankTotalsBs.mapValues { it.value.toDouble() },
    val pagoMovilBankTotalsBsExact: Map<String, Double> = pagoMovilBankTotalsBs.mapValues { it.value.toDouble() },
    val totalIncomeBsExact: Double = totalIncomeBs.toDouble(),
    val totalChangeBsExact: Double = totalChangeBs.toDouble(),
    val netCashBsExact: Double = netCashBs.toDouble()
)

data class SalesSearchTotals(
    val productsSoldUsd: Double,
    val productsSoldBs: Long,
    val realReceivedUsd: Double,
    val realReceivedBs: Long,
    val filterReceivedUsd: Double,
    val filterReceivedBs: Long,
    val realReceivedBsExact: Double = realReceivedBs.toDouble(),
    val filterReceivedBsExact: Double = filterReceivedBs.toDouble()
)

/**
 * Valor real de los productos vendidos en la transacción (excluyendo cobros de deudas previas
 * CREDIT_PAYMENT, avances sin productos, mermas y devoluciones).
 */
fun computeTransactionProductsSold(tx: PosTransactionEntity): Pair<Double, Long> {
    if (tx.txType == TransactionType.WASTE.name ||
        tx.txType == TransactionType.RETURN.name ||
        tx.txType == TransactionType.CREDIT_PAYMENT.name ||
        isManualCreditTransaction(tx)
    ) {
        return 0.0 to 0L
    }
    val rate = tx.bcvRate.coerceAtLeast(0.01)
    return if (tx.items.isNotEmpty()) {
        if (tx.deliveryFeeUsd <= 0.0001 && tx.advanceTotalBs <= 0.0001) {
            val usd = roundUsd2(tx.totalUsd.coerceAtLeast(0.0))
            val bs = if (tx.totalBs > 0L || usd <= 0.0) tx.totalBs else roundBs(usd, rate)
            usd to bs
        } else {
            val itemsSum = tx.items.sumOf { it.totalUsd }
            val netMerchUsd = roundUsd2((itemsSum - minOf(tx.discountUsd, itemsSum)).coerceAtLeast(0.0))
            netMerchUsd to roundBs(netMerchUsd, rate)
        }
    } else if (tx.txType == TransactionType.ADVANCE.name || tx.advanceTotalBs > 0.0001) {
        0.0 to 0L
    } else {
        val usd = roundUsd2(tx.totalUsd.coerceAtLeast(0.0))
        val bs = if (tx.totalBs > 0L || usd <= 0.0) tx.totalBs else roundBs(usd, rate)
        usd to bs
    }
}

/**
 * Suma exacta del dinero real ingresado por los métodos de pago registrados en tx.payments.
 */
fun computeTransactionRealReceived(tx: PosTransactionEntity): Pair<Double, Long> {
    val txRate = tx.bcvRate.coerceAtLeast(0.01)
    var usd = 0.0
    var bs = 0L
    tx.payments.forEach { p ->
        val method = PaymentMethodType.fromRaw(p.method)
        val amtOrig = p.amountOriginal.coerceAtLeast(0.0)
        val isBs = p.currency.equals("BS", ignoreCase = true) || method.currency == "BS"
        if (isBs) {
            bs += amtOrig.roundToLong()
            usd += amtOrig / txRate
        } else {
            usd += amtOrig
            bs += roundBs(amtOrig, txRate)
        }
    }
    return roundUsd2(usd) to bs
}

/**
 * Suma exacta (con centavos en Bs) del dinero real ingresado por los métodos de pago en tx.payments.
 */
fun computeTransactionRealReceivedExact(tx: PosTransactionEntity): Pair<Double, Double> {
    val txRate = tx.bcvRate.coerceAtLeast(0.01)
    var usd = 0.0
    var bsExact = 0.0
    tx.payments.forEach { p ->
        val method = PaymentMethodType.fromRaw(p.method)
        val amtOrig = p.amountOriginal.coerceAtLeast(0.0)
        val isBs = p.currency.equals("BS", ignoreCase = true) || method.currency == "BS"
        if (isBs) {
            bsExact += amtOrig
            usd += amtOrig / txRate
        } else {
            usd += amtOrig
            bsExact += roundBs(amtOrig, txRate).toDouble()
        }
    }
    return roundUsd2(usd) to roundUsd2(bsExact)
}

/**
 * Suma exacta de los vueltos entregados registrados en tx.changes.
 */
fun computeTransactionChangeDelivered(tx: PosTransactionEntity): Pair<Double, Long> {
    val txRate = tx.bcvRate.coerceAtLeast(0.01)
    var usd = 0.0
    var bs = 0L
    tx.changes.forEach { ch ->
        val amtOrig = ch.amountOriginal.coerceAtLeast(0.0)
        if (ch.currency.equals("BS", ignoreCase = true)) {
            bs += amtOrig.roundToLong()
            usd += amtOrig / txRate
        } else {
            usd += amtOrig
            bs += roundBs(amtOrig, txRate)
        }
    }
    return roundUsd2(usd) to bs
}

/**
 * Motor único de cálculo financiero para Cierre Diario, Reporte Mensual/Rango y Búsqueda de Ventas.
 * Regla principal:
 * - Total Vendido en Productos refleja únicamente el valor de la mercancía vendida.
 * - Total Real Recibido / Entrante, Desglose por Método de Pago y Totales por Banco (POS y Pago Móvil)
 *   suman únicamente el monto REAL cobrado/recibido en cada vía (p.amountOriginal), nunca el precio teórico.
 * - Los vueltos registrados explícitamente en tx.changes se descuentan en totalChangeUsd / totalChangeBs
 *   para obtener el Saldo Neto Real.
 */
fun computePeriodFinancialSummary(
    transactions: List<PosTransactionEntity>,
    expenses: List<ExpenseEntity>,
    fallbackBcvRate: Double,
    periodLabel: String = ""
): PeriodFinancialSummary {
    val salesTxs = transactions.filter {
        it.txType != TransactionType.WASTE.name && it.txType != TransactionType.RETURN.name
    }

    val methodOrigTotals = linkedMapOf<PaymentMethodType, Double>()
    val methodUsdTotals = linkedMapOf<PaymentMethodType, Double>()
    val methodBsTotals = linkedMapOf<PaymentMethodType, Long>()

    val posBankBsExact = linkedMapOf<String, Double>()
    val posBankUsd = linkedMapOf<String, Double>()

    val pmBankBsExact = linkedMapOf<String, Double>()
    val pmBankUsd = linkedMapOf<String, Double>()

    var productsSoldUsd = 0.0
    var productsSoldBs = 0L
    var incomeUsd = 0.0
    var incomeBs = 0L
    var incomeBsExact = 0.0
    var changeUsd = 0.0
    var changeBs = 0L
    var changeBsExact = 0.0

    salesTxs.forEach { tx ->
        val txRate = tx.bcvRate.coerceAtLeast(0.01)
        val (txProdUsd, txProdBs) = computeTransactionProductsSold(tx)
        productsSoldUsd += txProdUsd
        productsSoldBs += txProdBs

        tx.payments.forEach { p ->
            val method = PaymentMethodType.fromRaw(p.method)
            val amtOrig = p.amountOriginal.coerceAtLeast(0.0)
            val isBs = p.currency.equals("BS", ignoreCase = true) || method.currency == "BS"
            val addBsExact = if (isBs) amtOrig else roundBs(amtOrig, txRate).toDouble()
            val addBs = addBsExact.roundToLong()
            val addUsd = if (isBs) amtOrig / txRate else amtOrig

            methodOrigTotals[method] = (methodOrigTotals[method] ?: 0.0) + amtOrig
            methodUsdTotals[method] = (methodUsdTotals[method] ?: 0.0) + addUsd
            methodBsTotals[method] = (methodBsTotals[method] ?: 0L) + addBs

            incomeUsd += addUsd
            incomeBs += addBs
            incomeBsExact += addBsExact

            if (method == PaymentMethodType.POS_BS) {
                val bankKey = p.bank.trim().ifBlank { "Sin especificar" }
                posBankBsExact[bankKey] = (posBankBsExact[bankKey] ?: 0.0) + amtOrig
                posBankUsd[bankKey] = (posBankUsd[bankKey] ?: 0.0) + (amtOrig / txRate)
            } else if (method == PaymentMethodType.PAGO_MOVIL) {
                val bankKey = p.bank.trim().ifBlank { "Sin especificar" }
                pmBankBsExact[bankKey] = (pmBankBsExact[bankKey] ?: 0.0) + amtOrig
                pmBankUsd[bankKey] = (pmBankUsd[bankKey] ?: 0.0) + (amtOrig / txRate)
            }
        }

        tx.changes.forEach { ch ->
            val amtOrig = ch.amountOriginal.coerceAtLeast(0.0)
            if (ch.currency.equals("BS", ignoreCase = true)) {
                changeBs += amtOrig.roundToLong()
                changeBsExact += amtOrig
                changeUsd += amtOrig / txRate
            } else {
                val chBs = roundBs(amtOrig, txRate)
                changeUsd += amtOrig
                changeBs += chBs
                changeBsExact += chBs.toDouble()
            }
        }
    }

    val methodBreakdowns = PaymentMethodType.entries.mapNotNull { method ->
        val orig = methodOrigTotals[method] ?: return@mapNotNull null
        if (orig <= 0.0001) return@mapNotNull null
        MethodBreakdownEntry(
            method = method,
            label = method.label,
            currency = method.currency,
            amountOriginal = roundUsd2(orig),
            amountUsdEq = roundUsd2(methodUsdTotals[method] ?: 0.0),
            amountBsEq = methodBsTotals[method] ?: 0L
        )
    }

    val methodTotals = linkedMapOf<String, Double>().apply {
        methodBreakdowns.forEach { put(it.label, it.amountOriginal) }
    }

    val posBankTotalsExactClean = linkedMapOf<String, Double>().apply {
        posBankBsExact.forEach { (bank, v) -> put(bank, roundUsd2(v)) }
    }
    val posBankBs = linkedMapOf<String, Long>().apply {
        posBankTotalsExactClean.forEach { (bank, v) -> put(bank, v.roundToLong()) }
    }
    val posBankBreakdowns = posBankTotalsExactClean.entries
        .sortedByDescending { it.value }
        .map { (bank, bsExact) ->
            BankBreakdownEntry(
                bankName = bank,
                amountBs = bsExact.roundToLong(),
                amountUsdEq = roundUsd2(posBankUsd[bank] ?: 0.0),
                amountBsExact = bsExact
            )
        }

    val pmBankTotalsExactClean = linkedMapOf<String, Double>().apply {
        pmBankBsExact.forEach { (bank, v) -> put(bank, roundUsd2(v)) }
    }
    val pmBankBs = linkedMapOf<String, Long>().apply {
        pmBankTotalsExactClean.forEach { (bank, v) -> put(bank, v.roundToLong()) }
    }
    val pagoMovilBankBreakdowns = pmBankTotalsExactClean.entries
        .sortedByDescending { it.value }
        .map { (bank, bsExact) ->
            BankBreakdownEntry(
                bankName = bank,
                amountBs = bsExact.roundToLong(),
                amountUsdEq = roundUsd2(pmBankUsd[bank] ?: 0.0),
                amountBsExact = bsExact
            )
        }

    val expUsd = roundUsd2(expenses.sumOf { it.amountUsd })
    val expBs = expenses.sumOf { it.amountBs }

    val roundedProductsSoldUsd = roundUsd2(productsSoldUsd)
    val roundedIncomeUsd = roundUsd2(incomeUsd)
    val roundedIncomeBsExact = roundUsd2(incomeBsExact)
    val roundedChangeUsd = roundUsd2(changeUsd)
    val roundedChangeBsExact = roundUsd2(changeBsExact)
    val netUsd = roundUsd2(incomeUsd - changeUsd - expUsd)
    val netBs = incomeBs - changeBs - expBs
    val netBsExact = roundUsd2(incomeBsExact - changeBsExact - expBs.toDouble())

    val totalDiscountsUsd = roundUsd2(salesTxs.sumOf { it.discountUsd })
    val grossProfitUsd = roundUsd2(
        salesTxs
            .filter { it.txType != TransactionType.CREDIT_PAYMENT.name }
            .sumOf { tx ->
                tx.items.sumOf { line -> (line.unitPriceUsd - line.unitCostUsd) * line.quantity }
            } - totalDiscountsUsd
    )

    return PeriodFinancialSummary(
        periodLabel = periodLabel,
        bcvRate = fallbackBcvRate.coerceAtLeast(0.01),
        allTransactions = transactions,
        salesTransactions = salesTxs,
        expenses = expenses,
        methodBreakdowns = methodBreakdowns,
        methodTotals = methodTotals,
        posBankTotalsBs = posBankBs,
        posBankBreakdowns = posBankBreakdowns,
        pagoMovilBankTotalsBs = pmBankBs,
        pagoMovilBankBreakdowns = pagoMovilBankBreakdowns,
        totalProductsSoldUsd = roundedProductsSoldUsd,
        totalProductsSoldBs = productsSoldBs,
        totalIncomeUsd = roundedIncomeUsd,
        totalIncomeBs = incomeBs,
        totalChangeUsd = roundedChangeUsd,
        totalChangeBs = changeBs,
        totalExpensesUsd = expUsd,
        totalExpensesBs = expBs,
        netCashUsd = netUsd,
        netCashBs = netBs,
        totalDiscountsUsd = totalDiscountsUsd,
        estimatedGrossProfitUsd = grossProfitUsd,
        posBankTotalsBsExact = posBankTotalsExactClean,
        pagoMovilBankTotalsBsExact = pmBankTotalsExactClean,
        totalIncomeBsExact = roundedIncomeBsExact,
        totalChangeBsExact = roundedChangeBsExact,
        netCashBsExact = netBsExact
    )
}

/**
 * Calcula tanto el valor vendido en productos como el dinero real recibido (y el cobrado por filtro)
 * para Búsqueda de Ventas, manteniendo 100% de coherencia con Cierre Diario y Reportes.
 */
fun computeSalesSearchSummary(
    transactions: List<PosTransactionEntity>,
    methodFilter: PaymentMethodType?,
    bankFilter: String?
): SalesSearchTotals {
    val sales = transactions.filter {
        it.txType != TransactionType.WASTE.name && it.txType != TransactionType.RETURN.name
    }
    var prodUsd = 0.0
    var prodBs = 0L
    var realUsd = 0.0
    var realBs = 0L
    var realBsExact = 0.0
    var filterUsd = 0.0
    var filterBs = 0L
    var filterBsExact = 0.0

    sales.forEach { tx ->
        val txRate = tx.bcvRate.coerceAtLeast(0.01)
        val (pUsd, pBs) = computeTransactionProductsSold(tx)
        prodUsd += pUsd
        prodBs += pBs

        val (rUsd, rBs) = computeTransactionRealReceived(tx)
        val (_, rBsExact) = computeTransactionRealReceivedExact(tx)
        realUsd += rUsd
        realBs += rBs
        realBsExact += rBsExact

        if (methodFilter != null || !bankFilter.isNullOrBlank()) {
            tx.payments.forEach { p ->
                val m = PaymentMethodType.fromRaw(p.method)
                val matchMethod = methodFilter == null || m == methodFilter
                val matchBank = bankFilter.isNullOrBlank() || p.bank.equals(bankFilter, ignoreCase = true)
                if (matchMethod && matchBank) {
                    val amt = p.amountOriginal.coerceAtLeast(0.0)
                    val isBs = p.currency.equals("BS", ignoreCase = true) || m.currency == "BS"
                    if (isBs) {
                        filterBs += amt.roundToLong()
                        filterBsExact += amt
                        filterUsd += amt / txRate
                    } else {
                        val addedBs = roundBs(amt, txRate)
                        filterUsd += amt
                        filterBs += addedBs
                        filterBsExact += addedBs.toDouble()
                    }
                }
            }
        }
    }

    val cleanRealUsd = roundUsd2(realUsd)
    val cleanRealBsExact = roundUsd2(realBsExact)
    val hasFilter = methodFilter != null || !bankFilter.isNullOrBlank()
    return SalesSearchTotals(
        productsSoldUsd = roundUsd2(prodUsd),
        productsSoldBs = prodBs,
        realReceivedUsd = cleanRealUsd,
        realReceivedBs = realBs,
        filterReceivedUsd = if (hasFilter) roundUsd2(filterUsd) else cleanRealUsd,
        filterReceivedBs = if (hasFilter) filterBs else realBs,
        realReceivedBsExact = cleanRealBsExact,
        filterReceivedBsExact = if (hasFilter) roundUsd2(filterBsExact) else cleanRealBsExact
    )
}

/**
 * Calcula el total exacto mostrado en la barra de Búsqueda de Ventas:
 * - Si hay filtro de método o banco activo, suma exactamente los cobros reales recibidos
 *   por ese método/banco (coincidiendo 100% con Cierre Diario y Reportes).
 * - Si no hay filtro de método/banco, suma el total real recibido de ventas válidas.
 */
fun computeSalesSearchDisplayTotals(
    transactions: List<PosTransactionEntity>,
    methodFilter: PaymentMethodType?,
    bankFilter: String?
): Pair<Double, Long> {
    val totals = computeSalesSearchSummary(transactions, methodFilter, bankFilter)
    return if (methodFilter == null && bankFilter.isNullOrBlank()) {
        totals.realReceivedUsd to totals.realReceivedBs
    } else {
        totals.filterReceivedUsd to totals.filterReceivedBs
    }
}
