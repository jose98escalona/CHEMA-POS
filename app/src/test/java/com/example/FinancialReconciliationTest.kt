package com.example

import com.example.data.model.BusinessProfileEntity
import com.example.data.model.CartLineItem
import com.example.data.model.ChangeMethodType
import com.example.data.model.ChangeSplit
import com.example.data.model.ComboEntity
import com.example.data.model.ComboItemRef
import com.example.data.model.CustomerEntity
import com.example.data.model.LineCreditStatus
import com.example.data.model.MANUAL_CREDIT_SOURCE_MARKER
import com.example.data.model.PayableCategory
import com.example.data.model.PayableRecurrence
import com.example.data.model.PaymentMethodType
import com.example.data.model.PaymentSplit
import com.example.data.model.PosTransactionEntity
import com.example.data.model.ProductEntity
import com.example.data.model.SupplierEntity
import com.example.data.model.SupplierInvoiceEntity
import com.example.data.model.SupplierLineItem
import com.example.data.model.SupplierPaymentAllocation
import com.example.data.model.SupplierPaymentEntity
import com.example.data.model.TransactionType
import com.example.data.model.allocateCreditPayment
import com.example.data.model.buildDebtCollectionLines
import com.example.data.model.buildDebtCollectionLoad
import com.example.data.model.collectPayeeNameSuggestions
import com.example.data.model.computeCartStockDeltas
import com.example.data.model.computeInvoiceItemBalances
import com.example.data.model.computePeriodFinancialSummary
import com.example.data.model.computeSalesSearchDisplayTotals
import com.example.data.model.computeSalesSearchSummary
import com.example.data.model.computeTransactionProductsSold
import com.example.data.model.computeTransactionRealReceived
import com.example.data.model.customerOpenCreditTransactions
import com.example.data.model.effectiveCustomerPendingDebtUsd
import com.example.data.model.extractCedulaDigitsForLookup
import com.example.data.model.findMatchingCustomerByDocId
import com.example.data.model.isManualCreditTransaction
import com.example.data.model.isRealMerchandisePurchase
import com.example.data.model.looksLikeCedulaLookupPayload
import com.example.data.model.mergeComboIntoCartItems
import com.example.data.model.nextRecurringDueDateMillis
import com.example.data.model.normalizeCedulaLookupKey
import com.example.data.model.normalizeComboItems
import com.example.data.model.parseVenezuelanCedulaLookupText
import com.example.data.model.planCleanCreditDeletion
import com.example.data.model.resolvePayeeProfile
import com.example.data.model.resolvePaymentPayableCategory
import com.example.data.model.roundBs
import com.example.data.model.roundUsd2
import com.example.util.ExcelCell
import com.example.util.ExcelHelper
import com.example.util.ShareHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import kotlin.math.roundToLong

class FinancialReconciliationTest {

    @Test
    fun posPayment_usesExactRealAmountCharged_andMatchesSalesSearchTotals() {
        val bcv = 50.0
        // Theoretical product total is $10.00 (500 Bs), but customer paid 520.00 Bs on POS without any change registered
        val tx = PosTransactionEntity(
            id = "tx_pos_1",
            businessId = "biz_1",
            controlNumber = 1L,
            suffix = "_V",
            txType = TransactionType.SALE.name,
            employeeId = "emp_1",
            employeeName = "Cajero 1",
            bcvRate = bcv,
            subtotalUsd = 10.0,
            totalUsd = 10.0,
            totalBs = 500L,
            paidUsdEquivalent = 10.40,
            items = listOf(
                CartLineItem(
                    productId = "p1",
                    barcode = "759001",
                    description = "HARINA",
                    quantity = 1.0,
                    unitPriceUsd = 10.0,
                    totalUsd = 10.0,
                    unitCostUsd = 7.0
                )
            ),
            payments = listOf(
                PaymentSplit(
                    method = PaymentMethodType.POS_BS.name,
                    bank = "Banesco",
                    reference = "123456",
                    amountOriginal = 520.0,
                    currency = "BS"
                )
            ),
            changes = emptyList(),
            dateKey = "2026-11-30"
        )

        val summary = computePeriodFinancialSummary(
            transactions = listOf(tx),
            expenses = emptyList(),
            fallbackBcvRate = bcv,
            periodLabel = "Hoy"
        )
        val (searchUsd, searchBs) = computeSalesSearchDisplayTotals(
            transactions = listOf(tx),
            methodFilter = PaymentMethodType.POS_BS,
            bankFilter = "Banesco"
        )

        val posBreakdown = summary.methodBreakdowns.first { it.method == PaymentMethodType.POS_BS }
        val bankBreakdown = summary.posBankBreakdowns.first { it.bankName == "Banesco" }

        assertEquals(520.0, posBreakdown.amountOriginal, 0.001)
        assertEquals(520L, posBreakdown.amountBsEq)
        assertEquals(520L, bankBreakdown.amountBs)
        assertEquals(520L, summary.totalIncomeBs)
        assertEquals(10.40, summary.totalIncomeUsd, 0.001)
        assertEquals(0L, summary.totalChangeBs)

        // Exact 100% parity with Sales Search filtered by POS_BS + bank
        assertEquals(bankBreakdown.amountBs, searchBs)
        assertEquals(bankBreakdown.amountUsdEq, searchUsd, 0.001)
    }

    @Test
    fun cashPaymentWithExplicitChange_deductsOnlyChange_withoutAlteringGrossPosOrPmTotals() {
        val bcv = 50.0
        val txCashWithChange = PosTransactionEntity(
            id = "tx_cash_1",
            businessId = "biz_1",
            controlNumber = 2L,
            suffix = "_V",
            txType = TransactionType.SALE.name,
            employeeId = "emp_1",
            employeeName = "Cajero 1",
            bcvRate = bcv,
            subtotalUsd = 12.0,
            totalUsd = 12.0,
            totalBs = 600L,
            paidUsdEquivalent = 12.0,
            payments = listOf(
                PaymentSplit(
                    method = PaymentMethodType.CASH_USD.name,
                    amountOriginal = 20.0,
                    currency = "USD"
                )
            ),
            changes = listOf(
                ChangeSplit(
                    method = ChangeMethodType.VUELTO_CASH_BS.name,
                    amountOriginal = 400.0,
                    currency = "BS"
                )
            ),
            dateKey = "2026-11-30"
        )
        val txPosAndPm = PosTransactionEntity(
            id = "tx_pos_pm_2",
            businessId = "biz_1",
            controlNumber = 3L,
            suffix = "_V",
            txType = TransactionType.SALE.name,
            employeeId = "emp_1",
            employeeName = "Cajero 1",
            bcvRate = bcv,
            subtotalUsd = 10.0,
            totalUsd = 10.0,
            totalBs = 500L,
            paidUsdEquivalent = 10.0,
            payments = listOf(
                PaymentSplit(
                    method = PaymentMethodType.POS_BS.name,
                    bank = "Mercantil",
                    amountOriginal = 300.0,
                    currency = "BS"
                ),
                PaymentSplit(
                    method = PaymentMethodType.PAGO_MOVIL.name,
                    bank = "Banco de Venezuela",
                    amountOriginal = 200.0,
                    currency = "BS"
                )
            ),
            changes = emptyList(),
            dateKey = "2026-11-30"
        )

        val summary = computePeriodFinancialSummary(
            transactions = listOf(txCashWithChange, txPosAndPm),
            expenses = emptyList(),
            fallbackBcvRate = bcv
        )

        // Gross POS and Pago Movil remain untouched
        assertEquals(300L, summary.posBankTotalsBs["Mercantil"])
        assertEquals(200L, summary.pagoMovilBankTotalsBs["Banco de Venezuela"])

        // Cash $20 = 1000 Bs + POS 300 Bs + PM 200 Bs = 1500 Bs gross ($30)
        assertEquals(1500L, summary.totalIncomeBs)
        assertEquals(30.0, summary.totalIncomeUsd, 0.001)

        // Change = 400 Bs ($8)
        assertEquals(400L, summary.totalChangeBs)
        assertEquals(8.0, summary.totalChangeUsd, 0.001)

        // Net = 1100 Bs ($22)
        assertEquals(1100L, summary.netCashBs)
        assertEquals(22.0, summary.netCashUsd, 0.001)
    }

    @Test
    fun fractionalBsAndUsdRounding_matchesRoundToLongAcrossPeriodAndSearch() {
        val bcv = 51.37
        val tx = PosTransactionEntity(
            id = "tx_round_1",
            businessId = "biz_1",
            controlNumber = 4L,
            suffix = "_V",
            txType = TransactionType.SALE.name,
            employeeId = "emp_1",
            employeeName = "Cajero 1",
            bcvRate = bcv,
            subtotalUsd = 10.0,
            totalUsd = 10.0,
            totalBs = roundBs(10.0, bcv),
            payments = listOf(
                PaymentSplit(
                    method = PaymentMethodType.POS_BS.name,
                    bank = "Banesco",
                    amountOriginal = 257.6,
                    currency = "BS"
                ),
                PaymentSplit(
                    method = PaymentMethodType.DIGITAL_USD.name,
                    amountOriginal = 3.33,
                    currency = "USD"
                )
            ),
            dateKey = "2026-11-30"
        )

        val summary = computePeriodFinancialSummary(listOf(tx), emptyList(), bcv)
        val (posUsd, posBs) = computeSalesSearchDisplayTotals(listOf(tx), PaymentMethodType.POS_BS, "Banesco")
        val (digUsd, digBs) = computeSalesSearchDisplayTotals(listOf(tx), PaymentMethodType.DIGITAL_USD, null)

        val expectedPosBs = 257.6.roundToLong() // 258
        val expectedDigBs = roundBs(3.33, bcv)  // round(171.0621) = 171

        assertEquals(expectedPosBs, posBs)
        assertEquals(expectedPosBs, summary.posBankTotalsBs["Banesco"])
        assertEquals(expectedDigBs, digBs)
        assertEquals(expectedPosBs + expectedDigBs, summary.totalIncomeBs)
        assertEquals(roundUsd2(257.6 / bcv), posUsd, 0.001)
        assertEquals(3.33, digUsd, 0.001)
    }

    @Test
    fun nextRecurringDueDateMillis_computesWeeklyBiweeklyAndMonthlyAccurately() {
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.JANUARY, 15, 10, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val baseMillis = cal.timeInMillis

        val weekly = Calendar.getInstance().apply { timeInMillis = nextRecurringDueDateMillis(baseMillis, PayableRecurrence.WEEKLY) }
        assertEquals(2026, weekly.get(Calendar.YEAR))
        assertEquals(Calendar.JANUARY, weekly.get(Calendar.MONTH))
        assertEquals(22, weekly.get(Calendar.DAY_OF_MONTH))

        val biweekly = Calendar.getInstance().apply { timeInMillis = nextRecurringDueDateMillis(baseMillis, PayableRecurrence.BIWEEKLY) }
        assertEquals(2026, biweekly.get(Calendar.YEAR))
        assertEquals(Calendar.JANUARY, biweekly.get(Calendar.MONTH))
        assertEquals(29, biweekly.get(Calendar.DAY_OF_MONTH))

        val monthly = Calendar.getInstance().apply { timeInMillis = nextRecurringDueDateMillis(baseMillis, PayableRecurrence.MONTHLY) }
        assertEquals(2026, monthly.get(Calendar.YEAR))
        assertEquals(Calendar.FEBRUARY, monthly.get(Calendar.MONTH))
        assertEquals(15, monthly.get(Calendar.DAY_OF_MONTH))

        assertEquals(0L, nextRecurringDueDateMillis(baseMillis, PayableRecurrence.ONE_TIME))
    }

    @Test
    fun excelWorksheetXml_outputsNumericVTagAndPreservesLeadingZerosInInlineStr() {
        val xml = ExcelHelper.buildWorksheetXml(
            listOf(
                listOf(
                    ExcelCell.Num(0.95),
                    ExcelCell.Text("04141234567"),
                    ExcelCell.Num(120.50),
                    ExcelCell.Text("000012_V")
                )
            )
        )

        assertTrue(xml.contains("""<c r="A1"><v>0.95</v></c>"""))
        assertTrue(xml.contains("""<c r="B1" t="inlineStr"><is><t>04141234567</t></is></c>"""))
        assertTrue(xml.contains("""<c r="C1"><v>120.5</v></c>"""))
        assertTrue(xml.contains("""<c r="D1" t="inlineStr"><is><t>000012_V</t></is></c>"""))
    }

    @Test
    fun pagoMovil_usesExactRealAmountWhenLowerOrHigherThanProductPrice_andPreservesHistoricalBcvRate() {
        // Day 1 @ 45.00 Bs/$: Product costs $10 (450 Bs), Pago Movil received 430 Bs (lower than theoretical)
        val txLower = PosTransactionEntity(
            id = "tx_pm_low",
            businessId = "biz_1",
            controlNumber = 10L,
            suffix = "_V",
            txType = TransactionType.SALE.name,
            employeeId = "emp_1",
            employeeName = "Cajero 1",
            bcvRate = 45.0,
            subtotalUsd = 10.0,
            totalUsd = 10.0,
            totalBs = 450L,
            payments = listOf(
                PaymentSplit(
                    method = PaymentMethodType.PAGO_MOVIL.name,
                    bank = "Banco de Venezuela",
                    reference = "990011",
                    amountOriginal = 430.0,
                    currency = "BS"
                )
            ),
            dateKey = "2026-11-28"
        )
        // Day 2 @ 55.00 Bs/$: Product costs $10 (550 Bs), Pago Movil received 580 Bs (higher than theoretical)
        val txHigher = PosTransactionEntity(
            id = "tx_pm_high",
            businessId = "biz_1",
            controlNumber = 11L,
            suffix = "_V",
            txType = TransactionType.SALE.name,
            employeeId = "emp_1",
            employeeName = "Cajero 1",
            bcvRate = 55.0,
            subtotalUsd = 10.0,
            totalUsd = 10.0,
            totalBs = 550L,
            payments = listOf(
                PaymentSplit(
                    method = PaymentMethodType.PAGO_MOVIL.name,
                    bank = "Banco de Venezuela",
                    reference = "990022",
                    amountOriginal = 580.0,
                    currency = "BS"
                )
            ),
            dateKey = "2026-11-29"
        )

        // Even if fallbackBcvRate today is 60.0, each tx uses its own historical bcvRate
        val summary = computePeriodFinancialSummary(
            transactions = listOf(txLower, txHigher),
            expenses = emptyList(),
            fallbackBcvRate = 60.0,
            periodLabel = "Rango Histórico"
        )
        val (searchUsd, searchBs) = computeSalesSearchDisplayTotals(
            transactions = listOf(txLower, txHigher),
            methodFilter = PaymentMethodType.PAGO_MOVIL,
            bankFilter = "Banco de Venezuela"
        )

        val expectedBs = 430L + 580L // 1010 Bs exact real received
        val expectedUsd = roundUsd2((430.0 / 45.0) + (580.0 / 55.0))

        assertEquals(expectedBs, summary.totalIncomeBs)
        assertEquals(expectedBs, summary.pagoMovilBankTotalsBs["Banco de Venezuela"])
        assertEquals(expectedUsd, summary.totalIncomeUsd, 0.001)
        assertEquals(expectedBs, searchBs)
        assertEquals(expectedUsd, searchUsd, 0.001)
    }

    @Test
    fun productValueSold_vs_realMoneyReceived_areSeparatedForPosAndPagoMovilRounding() {
        val bcv = 50.0
        // Example 1: Products = 5,000 Bs ($100.00), POS terminal charged 5,020 Bs (no vuelto)
        val txPosOvercharge = PosTransactionEntity(
            id = "tx_sep_1",
            businessId = "biz_1",
            controlNumber = 101L,
            suffix = "_V",
            txType = TransactionType.SALE.name,
            employeeId = "emp_1",
            employeeName = "Cajero 1",
            bcvRate = bcv,
            subtotalUsd = 100.0,
            totalUsd = 100.0,
            totalBs = 5000L,
            paidUsdEquivalent = 100.40,
            items = listOf(
                CartLineItem(
                    productId = "p1",
                    barcode = "001",
                    description = "ACEITE",
                    quantity = 2.0,
                    unitPriceUsd = 50.0,
                    totalUsd = 100.0,
                    unitCostUsd = 35.0
                )
            ),
            payments = listOf(
                PaymentSplit(
                    method = PaymentMethodType.POS_BS.name,
                    bank = "Banesco",
                    reference = "441122",
                    amountOriginal = 5020.0,
                    currency = "BS"
                )
            ),
            changes = emptyList(),
            dateKey = "2026-11-30"
        )

        // Example 2: Products = 4,990 Bs ($99.80), Pago Móvil sent 5,000 Bs to round up (no vuelto)
        val txPmRound = PosTransactionEntity(
            id = "tx_sep_2",
            businessId = "biz_1",
            controlNumber = 102L,
            suffix = "_V",
            txType = TransactionType.SALE.name,
            employeeId = "emp_1",
            employeeName = "Cajero 1",
            bcvRate = bcv,
            subtotalUsd = 99.80,
            totalUsd = 99.80,
            totalBs = 4990L,
            paidUsdEquivalent = 100.0,
            items = listOf(
                CartLineItem(
                    productId = "p2",
                    barcode = "002",
                    description = "QUESO",
                    quantity = 1.0,
                    unitPriceUsd = 99.80,
                    totalUsd = 99.80,
                    unitCostUsd = 70.0
                )
            ),
            payments = listOf(
                PaymentSplit(
                    method = PaymentMethodType.PAGO_MOVIL.name,
                    bank = "Mercantil",
                    reference = "889900",
                    amountOriginal = 5000.0,
                    currency = "BS"
                )
            ),
            changes = emptyList(),
            dateKey = "2026-11-30"
        )

        // Example 3: Credit collection (abono de deuda previa) does NOT inflate Total Vendido en Productos
        val txCreditCollection = PosTransactionEntity(
            id = "tx_sep_3",
            businessId = "biz_1",
            controlNumber = 103L,
            suffix = "_PC",
            txType = TransactionType.CREDIT_PAYMENT.name,
            employeeId = "emp_1",
            employeeName = "Cajero 1",
            bcvRate = bcv,
            subtotalUsd = 0.0,
            totalUsd = 10.0,
            totalBs = 500L,
            paidUsdEquivalent = 10.0,
            items = emptyList(),
            payments = listOf(
                PaymentSplit(
                    method = PaymentMethodType.CASH_USD.name,
                    amountOriginal = 10.0,
                    currency = "USD"
                )
            ),
            dateKey = "2026-11-30"
        )

        val txs = listOf(txPosOvercharge, txPmRound, txCreditCollection)
        val summary = computePeriodFinancialSummary(txs, emptyList(), bcv, "2026-11-30")
        val search = computeSalesSearchSummary(txs, methodFilter = null, bankFilter = null)

        // Per-tx helpers
        assertEquals(100.0 to 5000L, computeTransactionProductsSold(txPosOvercharge))
        assertEquals(100.40 to 5020L, computeTransactionRealReceived(txPosOvercharge))
        assertEquals(99.80 to 4990L, computeTransactionProductsSold(txPmRound))
        assertEquals(100.0 to 5000L, computeTransactionRealReceived(txPmRound))
        assertEquals(0.0 to 0L, computeTransactionProductsSold(txCreditCollection))
        assertEquals(10.0 to 500L, computeTransactionRealReceived(txCreditCollection))

        // Summary separation: Products = 5000 + 4990 = 9990 Bs ($199.80)
        assertEquals(9990L, summary.totalProductsSoldBs)
        assertEquals(199.80, summary.totalProductsSoldUsd, 0.001)

        // Real money received = 5020 (POS) + 5000 (PM) + 500 (Cash $10) = 10520 Bs ($210.40)
        assertEquals(10520L, summary.totalIncomeBs)
        assertEquals(210.40, summary.totalIncomeUsd, 0.001)
        assertEquals(10520L, summary.netCashBs)
        assertEquals(210.40, summary.netCashUsd, 0.001)

        // Method & bank totals strictly equal real money received
        assertEquals(5020L, summary.posBankTotalsBs["Banesco"])
        assertEquals(5020.0, summary.methodBreakdowns.first { it.method == PaymentMethodType.POS_BS }.amountOriginal, 0.001)
        assertEquals(5000L, summary.pagoMovilBankTotalsBs["Mercantil"])
        assertEquals(5000.0, summary.methodBreakdowns.first { it.method == PaymentMethodType.PAGO_MOVIL }.amountOriginal, 0.001)
        assertEquals(10.0, summary.methodBreakdowns.first { it.method == PaymentMethodType.CASH_USD }.amountOriginal, 0.001)

        // 100% parity with Sales Search summary
        assertEquals(summary.totalProductsSoldBs, search.productsSoldBs)
        assertEquals(summary.totalProductsSoldUsd, search.productsSoldUsd, 0.001)
        assertEquals(summary.totalIncomeBs, search.realReceivedBs)
        assertEquals(summary.totalIncomeUsd, search.realReceivedUsd, 0.001)
    }

    @Test
    fun posBatchWithCentavos_matchesPhysicalTerminalSlipExactly() {
        val bcv = 930.0
        val posAmounts = listOf(6872.80, 2000.00, 1021.00, 1709.00, 1149.41, 2581.00)
        val posTxs = posAmounts.mapIndexed { idx, amt ->
            PosTransactionEntity(
                id = "tx_lote_${idx + 1}",
                businessId = "biz_1",
                controlNumber = (idx + 1).toLong(),
                suffix = "_V",
                txType = TransactionType.SALE.name,
                employeeId = "emp_1",
                employeeName = "Cajero 1",
                bcvRate = bcv,
                subtotalUsd = roundUsd2(amt / bcv),
                totalUsd = roundUsd2(amt / bcv),
                totalBs = roundBs(amt / bcv, bcv),
                payments = listOf(
                    PaymentSplit(
                        method = PaymentMethodType.POS_BS.name,
                        bank = "BBVA Provincial",
                        reference = "085${idx + 3}",
                        amountOriginal = amt,
                        currency = "BS"
                    )
                ),
                dateKey = "2026-11-29"
            )
        }
        val txCash = PosTransactionEntity(
            id = "tx_lote_7",
            businessId = "biz_1",
            controlNumber = 7L,
            suffix = "_V",
            txType = TransactionType.SALE.name,
            employeeId = "emp_1",
            employeeName = "Cajero 1",
            bcvRate = bcv,
            subtotalUsd = 0.80,
            totalUsd = 0.80,
            totalBs = 743L,
            payments = listOf(
                PaymentSplit(
                    method = PaymentMethodType.CASH_BS.name,
                    amountOriginal = 800.00,
                    currency = "BS"
                )
            ),
            dateKey = "2026-11-29"
        )
        val txPm = PosTransactionEntity(
            id = "tx_lote_8",
            businessId = "biz_1",
            controlNumber = 8L,
            suffix = "_V",
            txType = TransactionType.SALE.name,
            employeeId = "emp_1",
            employeeName = "Cajero 1",
            bcvRate = bcv,
            subtotalUsd = 2.55,
            totalUsd = 2.55,
            totalBs = 2368L,
            payments = listOf(
                PaymentSplit(
                    method = PaymentMethodType.PAGO_MOVIL.name,
                    bank = "Banplus",
                    reference = "0817",
                    amountOriginal = 2368.00,
                    currency = "BS"
                )
            ),
            dateKey = "2026-11-29"
        )

        val allTxs = posTxs + txCash + txPm
        val summary = computePeriodFinancialSummary(allTxs, emptyList(), bcv, "2026-11-29")
        val search = computeSalesSearchSummary(allTxs, PaymentMethodType.POS_BS, "BBVA Provincial")

        assertEquals(15333.21, summary.methodBreakdowns.first { it.method == PaymentMethodType.POS_BS }.amountOriginal, 0.001)
        assertEquals(15333.21, summary.posBankBreakdowns.first { it.bankName == "BBVA Provincial" }.amountBsExact, 0.001)
        assertEquals(15333.21, summary.posBankTotalsBsExact["BBVA Provincial"] ?: 0.0, 0.001)
        assertEquals(2368.00, summary.pagoMovilBankBreakdowns.first { it.bankName == "Banplus" }.amountBsExact, 0.001)
        assertEquals(18501.21, summary.totalIncomeBsExact, 0.001)
        assertEquals(18501.21, summary.netCashBsExact, 0.001)
        assertEquals(15333.21, search.filterReceivedBsExact, 0.001)
        assertEquals(18501.21, search.realReceivedBsExact, 0.001)
    }

    @Test
    fun accumulatedCustomerDebt_sumsAllPendingInvoices_evenIfCustomerFieldIsStale() {
        val cust = CustomerEntity(
            id = "cust_1",
            businessId = "biz_1",
            docId = "V-12345678",
            name = "María Pérez",
            pendingDebtUsd = 30.0 // stale field holding only last credit
        )
        val tx1 = PosTransactionEntity(
            id = "tx_c1",
            businessId = "biz_1",
            controlNumber = 10L,
            suffix = "_C",
            txType = TransactionType.CREDIT.name,
            employeeId = "emp_1",
            employeeName = "Cajero",
            customerId = "cust_1",
            customerName = "María Pérez",
            bcvRate = 50.0,
            totalUsd = 20.0,
            totalBs = 1000L,
            creditRemainingUsd = 20.0,
            creditPaid = false,
            items = listOf(
                CartLineItem(productId = "p1", description = "HARINA PAN", quantity = 4.0, unitPriceUsd = 5.0, totalUsd = 20.0)
            ),
            dateKey = "2026-11-28",
            createdAtMillis = 1000L
        )
        val tx2 = PosTransactionEntity(
            id = "tx_c2",
            businessId = "biz_1",
            controlNumber = 12L,
            suffix = "_C",
            txType = TransactionType.CREDIT.name,
            employeeId = "emp_1",
            employeeName = "Cajero",
            customerId = "cust_1",
            customerName = "María Pérez",
            bcvRate = 50.0,
            totalUsd = 30.0,
            totalBs = 1500L,
            creditRemainingUsd = 30.0,
            creditPaid = false,
            items = listOf(
                CartLineItem(productId = "p2", description = "ARROZ", quantity = 1.0, unitPriceUsd = 10.0, totalUsd = 10.0),
                CartLineItem(productId = "p3", description = "CARNE", quantity = 1.0, soldByWeight = true, unitPriceUsd = 20.0, totalUsd = 20.0)
            ),
            dateKey = "2026-11-29",
            createdAtMillis = 2000L
        )

        val txs = listOf(tx1, tx2)
        assertEquals(50.0, effectiveCustomerPendingDebtUsd(cust, txs), 0.001)
        val (debtLines, manualUsd) = buildDebtCollectionLines(cust, txs)
        assertEquals(0.0, manualUsd, 0.001)
        assertEquals(3, debtLines.size)
        assertEquals(50.0, debtLines.sumOf { it.totalUsd }, 0.001)
    }

    @Test
    fun targetedSingleInvoiceCollection_doesNotEraseOtherPendingInvoices() {
        val cust = CustomerEntity(id = "cust_1", businessId = "biz_1", docId = "V-123", name = "Carlos")
        val tx1 = PosTransactionEntity(
            id = "tx_c1",
            businessId = "biz_1",
            controlNumber = 1L,
            suffix = "_C",
            txType = TransactionType.CREDIT.name,
            employeeId = "emp_1",
            employeeName = "Cajero",
            customerId = "cust_1",
            customerName = "Carlos",
            bcvRate = 50.0,
            totalUsd = 20.0,
            totalBs = 1000L,
            creditRemainingUsd = 20.0,
            creditPaid = false,
            items = listOf(CartLineItem(productId = "p1", description = "QUESO", quantity = 2.0, unitPriceUsd = 10.0, totalUsd = 20.0)),
            dateKey = "2026-11-28",
            createdAtMillis = 1000L
        )
        val tx2 = PosTransactionEntity(
            id = "tx_c2",
            businessId = "biz_1",
            controlNumber = 2L,
            suffix = "_C",
            txType = TransactionType.CREDIT.name,
            employeeId = "emp_1",
            employeeName = "Cajero",
            customerId = "cust_1",
            customerName = "Carlos",
            bcvRate = 50.0,
            totalUsd = 30.0,
            totalBs = 1500L,
            creditRemainingUsd = 30.0,
            creditPaid = false,
            items = listOf(CartLineItem(productId = "p2", description = "POLLO", quantity = 3.0, unitPriceUsd = 10.0, totalUsd = 30.0)),
            dateKey = "2026-11-29",
            createdAtMillis = 2000L
        )

        val allTxs = listOf(tx1, tx2)
        // Load ONLY invoice tx_c2 ($30) into Caja and pay $30
        val (selectedLines, _) = buildDebtCollectionLines(cust, allTxs, targetInvoiceId = "tx_c2")
        assertEquals(1, selectedLines.size)
        assertEquals(30.0, selectedLines.sumOf { it.totalUsd }, 0.001)

        val plan = allocateCreditPayment(
            openTxs = customerOpenCreditTransactions(cust.id, allTxs),
            debtLinesInCart = selectedLines,
            targetCreditTxIds = listOf("tx_c2"),
            amountToApplyUsd = 30.0,
            paymentControlLabel = "#3_PC"
        )

        assertFalse(plan.updatedTransactionsMap.containsKey("tx_c1"))
        val updatedTx2 = plan.updatedTransactionsMap["tx_c2"]!!
        assertTrue(updatedTx2.creditPaid)
        assertEquals(0.0, updatedTx2.creditRemainingUsd, 0.001)

        val afterTxs = listOf(tx1, updatedTx2)
        assertEquals(20.0, effectiveCustomerPendingDebtUsd(cust, afterTxs), 0.001)
    }

    @Test
    fun partialPayment40Of50_allocatesFifoWithFractionalProduct_andFollowUp10SettlesCleanly() {
        val cust = CustomerEntity(id = "cust_1", businessId = "biz_1", docId = "V-999", name = "Ana")
        val tx1 = PosTransactionEntity(
            id = "tx_c1",
            businessId = "biz_1",
            controlNumber = 10L,
            suffix = "_C",
            txType = TransactionType.CREDIT.name,
            employeeId = "emp_1",
            employeeName = "Cajero",
            customerId = "cust_1",
            customerName = "Ana",
            bcvRate = 50.0,
            totalUsd = 20.0,
            totalBs = 1000L,
            creditRemainingUsd = 20.0,
            creditPaid = false,
            items = listOf(
                CartLineItem(productId = "p1", description = "PAN", quantity = 2.0, unitPriceUsd = 2.5, totalUsd = 5.0),
                CartLineItem(productId = "p2", description = "JAMON", quantity = 1.0, soldByWeight = true, unitPriceUsd = 15.0, totalUsd = 15.0)
            ),
            dateKey = "2026-11-28",
            createdAtMillis = 1000L
        )
        val tx2 = PosTransactionEntity(
            id = "tx_c2",
            businessId = "biz_1",
            controlNumber = 12L,
            suffix = "_C",
            txType = TransactionType.CREDIT.name,
            employeeId = "emp_1",
            employeeName = "Cajero",
            customerId = "cust_1",
            customerName = "Ana",
            bcvRate = 50.0,
            totalUsd = 30.0,
            totalBs = 1500L,
            creditRemainingUsd = 30.0,
            creditPaid = false,
            items = listOf(
                CartLineItem(productId = "p3", description = "ARROZ", quantity = 1.0, unitPriceUsd = 10.0, totalUsd = 10.0),
                CartLineItem(productId = "p4", description = "CARNE", quantity = 2.0, soldByWeight = true, unitPriceUsd = 10.0, totalUsd = 20.0)
            ),
            dateKey = "2026-11-29",
            createdAtMillis = 2000L
        )

        val initialTxs = listOf(tx1, tx2)
        val (cartLines, _) = buildDebtCollectionLines(cust, initialTxs)
        // Customer pays $40 of $50
        val plan1 = allocateCreditPayment(
            openTxs = customerOpenCreditTransactions(cust.id, initialTxs),
            debtLinesInCart = cartLines,
            targetCreditTxIds = listOf("tx_c1", "tx_c2"),
            amountToApplyUsd = 40.0,
            paymentControlLabel = "#15_PC",
            paymentSummaryLabel = "Efectivo ($) 40.00 USD"
        )

        assertEquals(40.0, plan1.totalAppliedToInvoicesUsd, 0.001)
        val u1 = plan1.updatedTransactionsMap["tx_c1"]!!
        val u2 = plan1.updatedTransactionsMap["tx_c2"]!!
        assertTrue(u1.creditPaid)
        assertEquals(0.0, u1.creditRemainingUsd, 0.001)
        assertFalse(u2.creditPaid)
        assertEquals(10.0, u2.creditRemainingUsd, 0.001)

        // Verify fractional allocation on CARNE (1.000 kg of 2.000 kg covered = $10, leaving 1.000 kg = $10 pending)
        val carneCovered = plan1.coveredLineDetails.first { it.description == "CARNE" }
        assertTrue(carneCovered.isPartialFraction)
        assertEquals(1.0, carneCovered.coveredQty, 0.001)
        assertEquals(10.0, carneCovered.coveredUsd, 0.001)
        assertEquals(1.0, carneCovered.remainingAfterQty, 0.001)
        assertEquals(10.0, carneCovered.remainingAfterUsd, 0.001)

        // Verify remaining balances on u2 for WhatsApp Statement & Créditos detail
        val u2Balances = computeInvoiceItemBalances(u2)
        assertEquals(LineCreditStatus.COVERED, u2Balances[0].status) // ARROZ covered
        assertEquals(LineCreditStatus.PARTIAL, u2Balances[1].status) // CARNE partial
        assertEquals(1.0, u2Balances[1].remainingQty, 0.001)
        assertEquals(10.0, u2Balances[1].remainingUsd, 0.001)

        // Verify WhatsApp statement includes products, partial fraction & accumulated debt
        val biz = BusinessProfileEntity(id = "biz_1", name = "Chema Market", rif = "J-12345", businessType = "Minimarket")
        val stmt = ShareHelper.buildCustomerAccountStatement(biz, cust, 50.0, listOf(u1, u2))
        assertTrue(stmt.contains("Deuda Total Acumulada: $10.00 (500 Bs)"))
        assertTrue(stmt.contains("#12_C"))
        assertTrue(stmt.contains("ARROZ"))
        assertTrue(stmt.contains("CARNE"))
        assertTrue(stmt.contains("Resta 1.000 kg ($10.00 / 500 Bs)"))

        // Verify _PC covered CartLineItems do NOT double-count products sold or gross profit
        val pcTx = PosTransactionEntity(
            id = "tx_pc1",
            businessId = "biz_1",
            controlNumber = 15L,
            suffix = "_PC",
            txType = TransactionType.CREDIT_PAYMENT.name,
            employeeId = "emp_1",
            employeeName = "Cajero",
            customerId = "cust_1",
            customerName = "Ana",
            bcvRate = 50.0,
            totalUsd = 40.0,
            totalBs = 2000L,
            paidUsdEquivalent = 40.0,
            items = plan1.coveredLineDetails.map { it.toCartLineItem() },
            payments = listOf(PaymentSplit(method = PaymentMethodType.CASH_USD.name, amountOriginal = 40.0, currency = "USD")),
            dateKey = "2026-11-30"
        )
        val summary = computePeriodFinancialSummary(listOf(pcTx), emptyList(), 50.0, "Hoy")
        assertEquals(0.0, summary.totalProductsSoldUsd, 0.001)
        assertEquals(0.0, summary.estimatedGrossProfitUsd, 0.001)
        assertEquals(40.0, summary.totalIncomeUsd, 0.001)

        // Now Ana pays the remaining $10
        val afterFirstPay = listOf(u1, u2)
        val (lines2, _) = buildDebtCollectionLines(cust, afterFirstPay)
        assertEquals(1, lines2.size)
        assertEquals("CARNE", lines2[0].description)
        assertEquals(10.0, lines2[0].totalUsd, 0.001)

        val plan2 = allocateCreditPayment(
            openTxs = customerOpenCreditTransactions(cust.id, afterFirstPay),
            debtLinesInCart = lines2,
            targetCreditTxIds = listOf("tx_c2"),
            amountToApplyUsd = 10.0,
            paymentControlLabel = "#16_PC"
        )
        val finalU2 = plan2.updatedTransactionsMap["tx_c2"]!!
        assertTrue(finalU2.creditPaid)
        assertEquals(0.0, finalU2.creditRemainingUsd, 0.001)
        assertEquals(0.0, effectiveCustomerPendingDebtUsd(cust, listOf(u1, finalU2)), 0.001)
    }

    @Test
    fun realPurchases_strictlyExcludePayrollRentUtilitiesAndManualObligations() {
        val merchandisePurchase = SupplierInvoiceEntity(
            id = "inv_buy_1",
            businessId = "biz_1",
            supplierName = "Distribuidora Polar",
            invoiceNumber = "FAC-100",
            invoiceDateMillis = 1000L,
            manualPayable = false,
            payableCategory = PayableCategory.SUPPLIER.name,
            items = listOf(SupplierLineItem(description = "Harina PAN", quantity = 10.0, unitCostUsd = 1.0))
        )
        val supplierNoItemsNonManual = SupplierInvoiceEntity(
            id = "inv_buy_2",
            businessId = "biz_1",
            supplierName = "Distribuidora Central",
            invoiceNumber = "FAC-101",
            invoiceDateMillis = 1500L,
            manualPayable = false,
            payableCategory = PayableCategory.SUPPLIER.name,
            items = emptyList()
        )
        val manualSupplierDebt = SupplierInvoiceEntity(
            id = "inv_man_sup",
            businessId = "biz_1",
            supplierName = "Proveedor Saldo Viejo",
            invoiceNumber = "MAN-01",
            invoiceDateMillis = 2000L,
            manualPayable = true,
            payableCategory = PayableCategory.SUPPLIER.name
        )
        val payrollObligation = SupplierInvoiceEntity(
            id = "inv_nom_1",
            businessId = "biz_1",
            supplierName = "Carlos Gómez",
            invoiceNumber = "NOM-01",
            invoiceDateMillis = 3000L,
            manualPayable = true,
            payableCategory = PayableCategory.PAYROLL.name
        )
        val rentObligation = SupplierInvoiceEntity(
            id = "inv_rent_1",
            businessId = "biz_1",
            supplierName = "Local Comercial",
            invoiceNumber = "ALQ-01",
            invoiceDateMillis = 4000L,
            manualPayable = true,
            payableCategory = PayableCategory.RENT.name
        )
        val utilityObligation = SupplierInvoiceEntity(
            id = "inv_util_1",
            businessId = "biz_1",
            supplierName = "Corpoelec",
            invoiceNumber = "LUZ-01",
            invoiceDateMillis = 5000L,
            manualPayable = true,
            payableCategory = PayableCategory.UTILITIES.name
        )
        val otherObligation = SupplierInvoiceEntity(
            id = "inv_oth_1",
            businessId = "biz_1",
            supplierName = "Alcaldía",
            invoiceNumber = "IMP-01",
            invoiceDateMillis = 6000L,
            manualPayable = true,
            payableCategory = PayableCategory.OTHER.name
        )

        val all = listOf(
            merchandisePurchase,
            supplierNoItemsNonManual,
            manualSupplierDebt,
            payrollObligation,
            rentObligation,
            utilityObligation,
            otherObligation
        )
        val filteredCompras = all.filter { isRealMerchandisePurchase(it) }
        assertEquals(listOf("inv_buy_1", "inv_buy_2"), filteredCompras.map { it.id })
        assertFalse(isRealMerchandisePurchase(payrollObligation))
        assertFalse(isRealMerchandisePurchase(rentObligation))
        assertFalse(isRealMerchandisePurchase(utilityObligation))
        assertFalse(isRealMerchandisePurchase(otherObligation))
        assertFalse(isRealMerchandisePurchase(manualSupplierDebt))
    }

    @Test
    fun payableReceiptAndWhatsApp_adaptTitleAndLabelsPerObligationCategory() {
        val biz = BusinessProfileEntity(id = "biz_1", name = "Chema Market", rif = "J-12345", businessType = "Minimarket")
        val payrollInv = SupplierInvoiceEntity(
            id = "inv_nom_1",
            businessId = "biz_1",
            supplierName = "María Pérez",
            invoiceNumber = "NOM-15",
            invoiceDateMillis = 1000L,
            manualPayable = true,
            payableCategory = PayableCategory.PAYROLL.name,
            totalUsd = 120.0,
            remainingUsd = 120.0,
            paid = false
        )
        val rentInv = SupplierInvoiceEntity(
            id = "inv_rent_1",
            businessId = "biz_1",
            supplierName = "Inmobiliaria Lara",
            invoiceNumber = "ALQ-11",
            invoiceDateMillis = 2000L,
            manualPayable = true,
            payableCategory = PayableCategory.RENT.name,
            totalUsd = 300.0,
            remainingUsd = 300.0,
            paid = false
        )
        val utilInv = SupplierInvoiceEntity(
            id = "inv_util_1",
            businessId = "biz_1",
            supplierName = "Cantv Fibra",
            invoiceNumber = "SERV-09",
            invoiceDateMillis = 3000L,
            manualPayable = true,
            payableCategory = PayableCategory.UTILITIES.name,
            totalUsd = 45.0,
            remainingUsd = 45.0,
            paid = false
        )
        val supInv = SupplierInvoiceEntity(
            id = "inv_sup_1",
            businessId = "biz_1",
            supplierName = "Alimentos Polar",
            invoiceNumber = "FAC-777",
            invoiceDateMillis = 4000L,
            manualPayable = false,
            payableCategory = PayableCategory.SUPPLIER.name,
            totalUsd = 200.0,
            remainingUsd = 200.0,
            paid = false
        )

        val allInvs = listOf(payrollInv, rentInv, utilInv, supInv)

        val payrollPay = SupplierPaymentEntity(
            id = "spay_nom",
            businessId = "biz_1",
            supplierName = "María Pérez",
            paymentDateMillis = 5000L,
            paymentMethod = "Pago Móvil",
            totalPaidUsd = 120.0,
            totalPaidBs = 6000L,
            allocations = listOf(
                SupplierPaymentAllocation("inv_nom_1", "NOM-15", 120.0, 120.0, 120.0, 0.0, 0.0, true)
            )
        )
        val payCat = resolvePaymentPayableCategory(payrollPay, allInvs)
        assertEquals(PayableCategory.PAYROLL, payCat)
        val payrollMsg = ShareHelper.buildSupplierPaymentWhatsApp(biz, payrollPay, payCat)
        assertTrue(payrollMsg.contains("*COMPROBANTE PAGO DE NÓMINA*"))
        assertTrue(payrollMsg.contains("Empleado / Beneficiario: *María Pérez*"))
        assertFalse(payrollMsg.contains("COMPROBANTE PAGO A PROVEEDOR"))

        val rentPay = payrollPay.copy(
            id = "spay_rent",
            supplierName = "Inmobiliaria Lara",
            allocations = listOf(SupplierPaymentAllocation("inv_rent_1", "ALQ-11", 300.0, 300.0, 300.0, 0.0, 0.0, true))
        )
        val rentCat = resolvePaymentPayableCategory(rentPay, allInvs)
        assertEquals(PayableCategory.RENT, rentCat)
        val rentMsg = ShareHelper.buildSupplierPaymentWhatsApp(biz, rentPay, rentCat)
        assertTrue(rentMsg.contains("*COMPROBANTE PAGO DE ALQUILER*"))
        assertTrue(rentMsg.contains("Arrendador / Beneficiario: *Inmobiliaria Lara*"))

        val utilPay = payrollPay.copy(
            id = "spay_util",
            supplierName = "Cantv Fibra",
            allocations = listOf(SupplierPaymentAllocation("inv_util_1", "SERV-09", 45.0, 45.0, 45.0, 0.0, 0.0, true))
        )
        val utilCat = resolvePaymentPayableCategory(utilPay, allInvs)
        assertEquals(PayableCategory.UTILITIES, utilCat)
        val utilMsg = ShareHelper.buildSupplierPaymentWhatsApp(biz, utilPay, utilCat)
        assertTrue(utilMsg.contains("*COMPROBANTE PAGO DE SERVICIOS*"))

        val supPay = payrollPay.copy(
            id = "spay_sup",
            supplierName = "Alimentos Polar",
            allocations = listOf(SupplierPaymentAllocation("inv_sup_1", "FAC-777", 200.0, 200.0, 200.0, 0.0, 0.0, true))
        )
        val supCat = resolvePaymentPayableCategory(supPay, allInvs)
        assertEquals(PayableCategory.SUPPLIER, supCat)
        val supMsg = ShareHelper.buildSupplierPaymentWhatsApp(biz, supPay, supCat)
        assertTrue(supMsg.contains("*COMPROBANTE PAGO A PROVEEDOR*"))
        assertTrue(supMsg.contains("Proveedor: *Alimentos Polar*"))
    }

    @Test
    fun whatsappPhoneFormatting_normalizesLocalAndInternationalNumbers() {
        assertEquals("584141234567", ShareHelper.formatWhatsAppPhone("0414-123 4567"))
        assertEquals("584141234567", ShareHelper.formatWhatsAppPhone("4141234567"))
        assertEquals("584129876543", ShareHelper.formatWhatsAppPhone("+58 (412) 987-6543"))
        assertEquals("584245551122", ShareHelper.formatWhatsAppPhone("0058 424 5551122"))
        assertEquals("584161112233", ShareHelper.formatWhatsAppPhone("+58 0416 1112233"))
        assertEquals("13055550199", ShareHelper.formatWhatsAppPhone("+1 305 555 0199"))
        assertNull(ShareHelper.formatWhatsAppPhone(""))
        assertNull(ShareHelper.formatWhatsAppPhone("041412"))
        assertTrue(ShareHelper.hasValidWhatsAppPhone("0414-1234567"))
        assertFalse(ShareHelper.hasValidWhatsAppPhone("123"))
    }

    @Test
    fun manualCredit_doesNotInflateProductSales_loadsWithoutCartProducts_andSettlesPartialAndFull() {
        val biz = BusinessProfileEntity(id = "biz_1", name = "Hierbabuena", rif = "J-1", businessType = "Market")
        val cust = CustomerEntity(id = "cust_m", businessId = "biz_1", docId = "V-999", name = "Carlos Viejo", phone = "04141234567")

        val manualTx = PosTransactionEntity(
            id = "tx_man_1",
            businessId = "biz_1",
            controlNumber = 50L,
            suffix = "_C",
            txType = TransactionType.CREDIT.name,
            employeeId = "emp_1",
            employeeName = "Admin",
            customerId = cust.id,
            customerName = cust.name,
            customerDocId = cust.docId,
            bcvRate = 50.0,
            subtotalUsd = 40.0,
            totalUsd = 40.0,
            totalBs = 2000L,
            paidUsdEquivalent = 0.0,
            creditRemainingUsd = 40.0,
            creditPaid = false,
            items = emptyList(),
            notes = "Cuenta vieja de sistema pasado",
            dateKey = "2026-12-01",
            sourceTxId = MANUAL_CREDIT_SOURCE_MARKER,
            createdAtMillis = 1_000L
        )

        assertTrue(isManualCreditTransaction(manualTx))
        assertEquals(0.0 to 0L, computeTransactionProductsSold(manualTx))
        val summary = computePeriodFinancialSummary(listOf(manualTx), emptyList(), 50.0)
        assertEquals(0.0, summary.totalProductsSoldUsd, 0.001)
        assertEquals(0.0, summary.totalIncomeUsd, 0.001)

        // Cargar en Caja NO debe cargar productos al carrito, sino una entrada manual con su concepto
        val load = buildDebtCollectionLoad(cust, listOf(manualTx))
        assertTrue(load.productLines.isEmpty())
        assertEquals(1, load.manualCreditEntries.size)
        assertEquals(40.0, load.manualCreditEntries.first().remainingUsd, 0.001)
        assertEquals("Cuenta vieja de sistema pasado", load.manualCreditEntries.first().description)

        // Estado de cuenta WhatsApp incluye el concepto
        val stmt = ShareHelper.buildCustomerAccountStatement(biz, cust, 50.0, listOf(manualTx))
        assertTrue(stmt.contains("Cuenta vieja de sistema pasado"))
        assertTrue(stmt.contains("$40.00"))

        // Abono parcial de $15 sobre la deuda manual de $40 -> resta $25
        val partialPlan = allocateCreditPayment(
            openTxs = listOf(manualTx),
            debtLinesInCart = load.productLines,
            targetCreditTxIds = load.manualCreditEntries.map { it.txId },
            amountToApplyUsd = 15.0,
            paymentControlLabel = "#51_PC",
            nowMillis = 2_000L
        )
        val afterPartial = partialPlan.updatedTransactionsMap["tx_man_1"]!!
        assertEquals(25.0, afterPartial.creditRemainingUsd, 0.001)
        assertFalse(afterPartial.creditPaid)
        assertEquals(25.0, effectiveCustomerPendingDebtUsd(cust, listOf(afterPartial)), 0.001)

        // Cancelación del saldo restante ($25)
        val finalPlan = allocateCreditPayment(
            openTxs = listOf(afterPartial),
            debtLinesInCart = emptyList(),
            targetCreditTxIds = listOf("tx_man_1"),
            amountToApplyUsd = 25.0,
            paymentControlLabel = "#52_PC",
            nowMillis = 3_000L
        )
        val settled = finalPlan.updatedTransactionsMap["tx_man_1"]!!
        assertEquals(0.0, settled.creditRemainingUsd, 0.001)
        assertTrue(settled.creditPaid)
        assertEquals(0.0, effectiveCustomerPendingDebtUsd(cust, listOf(settled)), 0.001)
    }

    @Test
    fun payeeDirectory_autofillsLatestSavedBankingDetailsForPartyAndSupplierFallback() {
        val olderRentPay = SupplierPaymentEntity(
            id = "pay_old",
            businessId = "biz_1",
            supplierName = "Señor Josué",
            paymentDateMillis = 1_000L,
            paymentMethod = "Transferencia",
            bank = "Banesco",
            recipientName = "Josué Mendoza",
            recipientPhone = "04120001111",
            recipientDocId = "V-10111222",
            currency = "USD",
            totalPaidUsd = 200.0,
            totalPaidBs = 10000L
        )
        val newerRentPay = SupplierPaymentEntity(
            id = "pay_new",
            businessId = "biz_1",
            supplierName = "Señor   Josué",
            paymentDateMillis = 5_000L,
            paymentMethod = "Pago Móvil",
            bank = "Banplus",
            recipientName = "Josué Mendoza",
            recipientPhone = "04149998877",
            recipientDocId = "V-10111222",
            currency = "BS",
            totalPaidUsd = 200.0,
            totalPaidBs = 10000L
        )
        val newSupplier = SupplierEntity(
            id = "sup_new",
            businessId = "biz_1",
            name = "Distribuidora Sol",
            rif = "J-40123456-0",
            phone = "04241112233",
            contactName = "Ana Sol"
        )

        val josueProfile = resolvePayeeProfile("señor josué", listOf(olderRentPay, newerRentPay), listOf(newSupplier))
        assertNotNull(josueProfile)
        assertTrue(josueProfile!!.fromPaymentHistory)
        assertEquals("Pago Móvil", josueProfile.paymentMethod)
        assertEquals("Banplus", josueProfile.bank)
        assertEquals("04149998877", josueProfile.recipientPhone)
        assertEquals("V-10111222", josueProfile.recipientDocId)
        assertEquals("BS", josueProfile.currency)

        val solProfile = resolvePayeeProfile("Distribuidora Sol", listOf(olderRentPay, newerRentPay), listOf(newSupplier))
        assertNotNull(solProfile)
        assertFalse(solProfile!!.fromPaymentHistory)
        assertEquals("J-40123456-0", solProfile.recipientDocId)
        assertEquals("04241112233", solProfile.recipientPhone)
        assertEquals("Ana Sol", solProfile.recipientName)

        val suggestions = collectPayeeNameSuggestions(emptyList(), listOf(olderRentPay, newerRentPay), listOf(newSupplier))
        assertTrue(suggestions.any { it.contains("Josué") })
        assertTrue(suggestions.any { it == "Distribuidora Sol" })
    }

    @Test
    fun cleanCreditDeletion_removesDuplicateOrManualCreditWithoutTraceAndPreservesValidOnes() {
        val cust = CustomerEntity(
            id = "cust_clean_1",
            businessId = "biz_1",
            docId = "V-12345678",
            name = "Carlos Ruiz",
            pendingDebtUsd = 50.0
        )
        val validCredit = PosTransactionEntity(
            id = "tx_valid",
            businessId = "biz_1",
            controlNumber = 10L,
            suffix = TransactionType.CREDIT.suffix,
            txType = TransactionType.CREDIT.name,
            employeeId = "emp_1",
            employeeName = "Admin",
            customerId = cust.id,
            customerName = cust.name,
            bcvRate = 50.0,
            subtotalUsd = 20.0,
            totalUsd = 20.0,
            totalBs = 1000L,
            creditRemainingUsd = 20.0,
            creditPaid = false,
            items = listOf(
                CartLineItem(
                    productId = "p_rice",
                    barcode = "101",
                    description = "ARROZ",
                    quantity = 2.0,
                    unitPriceUsd = 10.0,
                    totalUsd = 20.0,
                    unitCostUsd = 7.0
                )
            ),
            dateKey = "2026-12-01"
        )
        val duplicateManualCredit = PosTransactionEntity(
            id = "tx_dup_manual",
            businessId = "biz_1",
            controlNumber = 11L,
            suffix = TransactionType.CREDIT.suffix,
            txType = TransactionType.CREDIT.name,
            employeeId = "emp_1",
            employeeName = "Admin",
            customerId = cust.id,
            customerName = cust.name,
            bcvRate = 50.0,
            subtotalUsd = 30.0,
            totalUsd = 30.0,
            totalBs = 1500L,
            creditRemainingUsd = 30.0,
            creditPaid = false,
            sourceTxId = MANUAL_CREDIT_SOURCE_MARKER,
            notes = "Saldo duplicado",
            dateKey = "2026-12-01"
        )
        val linkedPartialPay = PosTransactionEntity(
            id = "tx_pc_dup",
            businessId = "biz_1",
            controlNumber = 12L,
            suffix = TransactionType.CREDIT_PAYMENT.suffix,
            txType = TransactionType.CREDIT_PAYMENT.name,
            employeeId = "emp_1",
            employeeName = "Admin",
            customerId = cust.id,
            customerName = cust.name,
            bcvRate = 50.0,
            subtotalUsd = 5.0,
            totalUsd = 5.0,
            totalBs = 250L,
            paidUsdEquivalent = 5.0,
            creditPaid = true,
            payments = listOf(
                PaymentSplit(method = PaymentMethodType.CASH_USD.name, amountOriginal = 5.0, currency = "USD")
            ),
            sourceTxId = duplicateManualCredit.id,
            dateKey = "2026-12-01"
        )
        val cashSale = PosTransactionEntity(
            id = "tx_cash_sale",
            businessId = "biz_1",
            controlNumber = 13L,
            suffix = TransactionType.SALE.suffix,
            txType = TransactionType.SALE.name,
            employeeId = "emp_1",
            employeeName = "Admin",
            bcvRate = 50.0,
            subtotalUsd = 10.0,
            totalUsd = 10.0,
            totalBs = 500L,
            paidUsdEquivalent = 10.0,
            creditPaid = true,
            payments = listOf(
                PaymentSplit(method = PaymentMethodType.POS_BS.name, bank = "Banesco", amountOriginal = 500.0, currency = "BS")
            ),
            dateKey = "2026-12-01"
        )
        val allTxs = listOf(validCredit, duplicateManualCredit, linkedPartialPay, cashSale)

        // 1. Borrar solo el crédito manual duplicado y su abono vinculado directamente
        val singlePlan = planCleanCreditDeletion(
            customer = cust,
            targetCreditTxIds = setOf(duplicateManualCredit.id),
            allTransactions = allTxs,
            deletingAllPending = false
        )
        assertEquals(setOf("tx_dup_manual"), singlePlan.deletedCreditTxIds)
        assertEquals(setOf("tx_pc_dup"), singlePlan.deletedRelatedTxIds)
        assertEquals(20.0, singlePlan.updatedPendingDebtUsd, 0.001)
        assertTrue(singlePlan.stockDeltaByProductId.isEmpty())

        val afterSingleDelete = allTxs.filter { it.id !in singlePlan.allTxIdsToDelete }
        val updatedCustSingle = cust.copy(pendingDebtUsd = singlePlan.updatedPendingDebtUsd)
        assertEquals(20.0, effectiveCustomerPendingDebtUsd(updatedCustSingle, afterSingleDelete), 0.001)

        // Verificar que en Cierre/Reportes solo queda la venta POS (500 Bs) + la factura válida (20 USD productos), sin rastro del abono borrado
        val summaryAfterSingle = computePeriodFinancialSummary(afterSingleDelete, emptyList(), 50.0)
        assertEquals(500L, summaryAfterSingle.totalIncomeBs)
        assertEquals(10.0, summaryAfterSingle.totalIncomeUsd, 0.001)
        assertEquals(30.0, summaryAfterSingle.totalProductsSoldUsd, 0.001)

        // 2. Borrar toda la deuda pendiente del cliente (incluyendo el crédito de productos)
        val allPlan = planCleanCreditDeletion(
            customer = updatedCustSingle,
            targetCreditTxIds = emptySet(),
            allTransactions = afterSingleDelete,
            deletingAllPending = true
        )
        assertEquals(setOf("tx_valid"), allPlan.deletedCreditTxIds)
        assertEquals(2.0, allPlan.stockDeltaByProductId["p_rice"] ?: 0.0, 0.001)
        assertEquals(0.0, allPlan.updatedPendingDebtUsd, 0.001)

        val afterAllDelete = afterSingleDelete.filter { it.id !in allPlan.allTxIdsToDelete }
        val updatedCustCleared = updatedCustSingle.copy(pendingDebtUsd = allPlan.updatedPendingDebtUsd)
        assertEquals(0.0, effectiveCustomerPendingDebtUsd(updatedCustCleared, afterAllDelete), 0.001)

        val summaryAfterAll = computePeriodFinancialSummary(afterAllDelete, emptyList(), 50.0)
        val searchAfterAll = computeSalesSearchSummary(afterAllDelete, null, null)
        assertEquals(1, summaryAfterAll.salesTransactions.size)
        assertEquals(10.0, summaryAfterAll.totalProductsSoldUsd, 0.001)
        assertEquals(500L, summaryAfterAll.totalIncomeBs)
        assertEquals(10.0, searchAfterAll.productsSoldUsd, 0.001)
        assertEquals(500L, searchAfterAll.realReceivedBs)
    }

    @Test
    fun comboNormalizationMergingAndStockDeduction_handlesDecimalsAndMultipleCombosAccurately() {
        val eggs = ProductEntity(
            id = "p_eggs",
            businessId = "biz_1",
            barcode = "1001",
            description = "HUEVOS",
            stock = 100.0,
            unitCostUsd = 0.14,
            salePriceUsd = 0.20,
            soldByWeight = false
        )
        val mortadela = ProductEntity(
            id = "p_mort",
            businessId = "biz_1",
            barcode = "1002",
            description = "MORTADELA",
            stock = 20.0,
            unitCostUsd = 1.40,
            salePriceUsd = 2.00,
            soldByWeight = false
        )
        val ham = ProductEntity(
            id = "p_ham",
            businessId = "biz_1",
            barcode = "1003",
            description = "JAMÓN",
            stock = 5.0,
            unitCostUsd = 7.00,
            salePriceUsd = 10.00,
            soldByWeight = true
        )
        val cheese = ProductEntity(
            id = "p_cheese",
            businessId = "biz_1",
            barcode = "1004",
            description = "QUESO",
            stock = 4.0,
            unitCostUsd = 5.50,
            salePriceUsd = 8.00,
            soldByWeight = true
        )
        val catalog = listOf(eggs, mortadela, ham, cheese).associateBy { it.id }

        // Normalizar ítems con decimales exactos, duplicado accidental y cantidad inválida
        val normalized = normalizeComboItems(
            items = listOf(
                ComboItemRef("p_eggs", "Huevos", 10.0),
                ComboItemRef("p_eggs", "Huevos", 5.0),
                ComboItemRef("p_mort", "Mortadela", 1.0),
                ComboItemRef("p_ham", "Jamón", 0.300),
                ComboItemRef("p_cheese", "Queso", 0.250),
                ComboItemRef("p_ignored", "Cero", 0.0)
            ),
            productsById = catalog
        )
        assertEquals(4, normalized.size)
        assertEquals(15.0, normalized.first { it.productId == "p_eggs" }.quantity, 0.0001)
        assertEquals(1.0, normalized.first { it.productId == "p_mort" }.quantity, 0.0001)
        assertEquals(0.3, normalized.first { it.productId == "p_ham" }.quantity, 0.0001)
        assertEquals(0.25, normalized.first { it.productId == "p_cheese" }.quantity, 0.0001)

        val combo = ComboEntity(
            id = "combo_desayuno",
            businessId = "biz_1",
            name = "DESAYUNO",
            comboPriceUsd = 8.99,
            items = normalized
        )

        // Agregar 1 combo y luego 1 más (total 2 combos) + 5 huevos sueltos
        val looseEggs = CartLineItem(
            productId = "p_eggs",
            barcode = eggs.barcode,
            description = eggs.description,
            quantity = 5.0,
            soldByWeight = false,
            unitPriceUsd = 0.20,
            totalUsd = 1.00,
            unitCostUsd = 0.14
        )
        val cartAfterFirst = mergeComboIntoCartItems(combo, 1, catalog, listOf(looseEggs))
        val cartAfterSecond = mergeComboIntoCartItems(combo, 1, catalog, cartAfterFirst)

        // Debe fusionar las líneas del mismo combo sin duplicar filas (1 suelta + 4 del combo)
        assertEquals(5, cartAfterSecond.size)

        val comboLines = cartAfterSecond.filter { it.description.endsWith("[DESAYUNO]") }
        assertEquals(4, comboLines.size)
        // Suma exacta de 2 combos a $8.99 = $17.98 al centavo
        assertEquals(17.98, roundUsd2(comboLines.sumOf { it.totalUsd }), 0.001)

        // Descuento total de inventario agrupado por productId (2 combos + 5 huevos sueltos)
        val deltas = computeCartStockDeltas(cartAfterSecond)
        assertEquals(35.0, deltas["p_eggs"] ?: 0.0, 0.0001) // 15*2 + 5
        assertEquals(2.0, deltas["p_mort"] ?: 0.0, 0.0001)  // 1*2
        assertEquals(0.6, deltas["p_ham"] ?: 0.0, 0.0001)   // 0.3*2
        assertEquals(0.5, deltas["p_cheese"] ?: 0.0, 0.0001)// 0.25*2

        // Verificar reversión exacta de stock si se elimina una factura a crédito que contenía estos combos
        val cust = CustomerEntity(id = "c1", businessId = "biz_1", docId = "V-1", name = "Pedro", pendingDebtUsd = 18.98)
        val creditWithCombo = PosTransactionEntity(
            id = "tx_combo_credit",
            businessId = "biz_1",
            controlNumber = 99L,
            suffix = TransactionType.CREDIT.suffix,
            txType = TransactionType.CREDIT.name,
            employeeId = "emp_1",
            employeeName = "Admin",
            customerId = cust.id,
            customerName = cust.name,
            bcvRate = 50.0,
            subtotalUsd = 18.98,
            totalUsd = 18.98,
            totalBs = 949L,
            creditRemainingUsd = 18.98,
            creditPaid = false,
            items = cartAfterSecond,
            dateKey = "2026-12-01"
        )
        val revertPlan = planCleanCreditDeletion(cust, setOf(creditWithCombo.id), listOf(creditWithCombo))
        assertEquals(35.0, revertPlan.stockDeltaByProductId["p_eggs"] ?: 0.0, 0.0001)
        assertEquals(2.0, revertPlan.stockDeltaByProductId["p_mort"] ?: 0.0, 0.0001)
        assertEquals(0.6, revertPlan.stockDeltaByProductId["p_ham"] ?: 0.0, 0.0001)
        assertEquals(0.5, revertPlan.stockDeltaByProductId["p_cheese"] ?: 0.0, 0.0001)
    }

    @Test
    fun customerLookup_normalizesDocIdAndFindsSavedDuplicate() {
        assertEquals("8046610", normalizeCedulaLookupKey("V-8046610"))
        assertEquals("8046610", normalizeCedulaLookupKey("v 8.046.610"))
        assertEquals("8046610", normalizeCedulaLookupKey("E-8046610"))
        assertEquals("8046610", extractCedulaDigitsForLookup("V-8.046.610"))
        assertEquals("J508229436", normalizeCedulaLookupKey("J-50822943-6"))

        val saved = listOf(
            CustomerEntity(id = "c1", businessId = "b1", docId = "V-8046610", name = "ISABEL TERESA GONZALEZ DE GUILLEN", active = true),
            CustomerEntity(id = "c2", businessId = "b1", docId = "V-12345678", name = "CLIENTE ARCHIVADO", active = false)
        )

        val match1 = findMatchingCustomerByDocId(saved, "8046610")
        assertNotNull(match1)
        assertEquals("c1", match1?.id)

        val match2 = findMatchingCustomerByDocId(saved, "v-8.046.610")
        assertNotNull(match2)
        assertEquals("c1", match2?.id)

        // Archived customer does not block new registration
        assertNull(findMatchingCustomerByDocId(saved, "12345678"))
        // Partial short prefix (< 4 chars) does not trigger false duplicate
        assertNull(findMatchingCustomerByDocId(saved, "804"))
    }

    @Test
    fun parseVenezuelanCedulaLookupText_extractsFullPageCopyAndOmitsNoise() {
        val fullPageDump = """
            Inicio  Consultar Cédula  Contacto
            Resultado de la Consulta
            Cédula: 8046610
            RIF: V080466100
            Nombres: ISABEL TERESA
            Primer Apellido: GONZALEZ
            Segundo Apellido: DE GUILLEN
            Datos CNE
            Estado: LARA
            Municipio: IRIBARREN
            Parroquia: CONCEPCION
            Centro Electoral: ESCUELA BASICA NACIONAL
            Nueva búsqueda   Imprimir
        """.trimIndent()

        assertTrue(looksLikeCedulaLookupPayload(fullPageDump))
        val parsed = parseVenezuelanCedulaLookupText(fullPageDump)
        assertNotNull(parsed)
        assertEquals("8046610", parsed?.cedulaDigits)
        assertEquals("V-8046610", parsed?.formattedDocId)
        assertEquals("ISABEL TERESA", parsed?.nombres)
        assertEquals("GONZALEZ", parsed?.primerApellido)
        assertEquals("DE GUILLEN", parsed?.segundoApellido)
        assertEquals("ISABEL TERESA GONZALEZ DE GUILLEN", parsed?.fullName)
    }

    @Test
    fun parseVenezuelanCedulaLookupText_handlesMultilineSingleLineAndMissingSecondSurname() {
        // 1. HTML table Select-All with newlines between labels and values + missing second surname ("-")
        val multilineMissingSecond = """
            Cédula:
            18234567
            Nacionalidad:
            E
            Nombres:
            JUAN CARLOS
            Primer Apellido:
            PEREZ
            Segundo Apellido:
            -
            Estado:
            MIRANDA
        """.trimIndent()

        val parsed1 = parseVenezuelanCedulaLookupText(multilineMissingSecond)
        assertNotNull(parsed1)
        assertEquals("E-18234567", parsed1?.formattedDocId)
        assertEquals("JUAN CARLOS PEREZ", parsed1?.fullName)

        // 2. Flattened single-line paste (when OutlinedTextField singleLine strips newlines)
        val flattened = "Cédula: 8046610 RIF: V080466100 Primer Apellido: GONZALEZ Segundo Apellido: DE GUILLEN Nombres: ISABEL TERESA Datos CNE Estado: LARA"
        val parsed2 = parseVenezuelanCedulaLookupText(flattened)
        assertNotNull(parsed2)
        assertEquals("V-8046610", parsed2?.formattedDocId)
        assertEquals("ISABEL TERESA GONZALEZ DE GUILLEN", parsed2?.fullName)

        // 3. Empty Segundo Apellido followed immediately by next label without value
        val emptySecond = "Cédula: 20111222\nNombres: MARIA JOSE\nPrimer Apellido: ROJAS\nSegundo Apellido:\nEstado: CARABOBO"
        val parsed3 = parseVenezuelanCedulaLookupText(emptySecond)
        assertNotNull(parsed3)
        assertEquals("V-20111222", parsed3?.formattedDocId)
        assertEquals("MARIA JOSE ROJAS", parsed3?.fullName)

        // 4. Random non-lookup clipboard text must be ignored cleanly
        assertNull(parseVenezuelanCedulaLookupText("https://www.sistemaspnp.com/cedula/"))
        assertNull(parseVenezuelanCedulaLookupText("0414-1234567"))
        assertFalse(looksLikeCedulaLookupPayload("ISABEL TERESA GONZALEZ"))
    }
}





