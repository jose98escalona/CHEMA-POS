package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.EmployeeRole
import com.example.data.model.PaymentMethodType
import com.example.data.model.ReportModality
import com.example.data.model.TransactionType
import com.example.data.model.computePeriodFinancialSummary
import com.example.data.model.computeTransactionChangeDelivered
import com.example.data.model.computeTransactionProductsSold
import com.example.data.model.computeTransactionRealReceivedExact
import com.example.data.model.effectivePeriodLabel
import com.example.data.model.effectivePeriodStartMillis
import com.example.data.model.formatMonthKeyLabel
import com.example.data.model.monthKeyFromMillis
import com.example.data.model.monthRangeMillis
import com.example.ui.components.*
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.viewmodel.ChemaViewModel
import com.example.util.ExcelHelper
import com.example.util.PdfGenerator
import com.example.util.ShareHelper
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class ReportPeriod(val label: String) {
    CURRENT_PERIOD("Período Actual"),
    TODAY("Hoy"),
    DAY("Día Específico"),
    WEEK("7 Días"),
    MONTH("Por Mes"),
    RANGE("Rango"),
    ALL("Histórico")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportsScreen(
    vm: ChemaViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val business by vm.activeBusiness.collectAsState()
    val activeEmployee by vm.activeEmployee.collectAsState()
    val prefs by vm.prefs.collectAsState()
    val products by vm.products.collectAsState()
    val transactions by vm.transactions.collectAsState()
    val expenses by vm.expenses.collectAsState()

    var selectedPeriod by remember { mutableStateOf(ReportPeriod.CURRENT_PERIOD) }
    var selectedModality by remember { mutableStateOf(ReportModality.COMPLETE) }
    var profitUnlocked by remember { mutableStateOf(false) }
    var showPinDialog by remember { mutableStateOf(false) }
    var showPriceListPdfDialog by remember { mutableStateOf(false) }
    var showFiltersPanel by remember { mutableStateOf(false) }
    var selectedCustomerFilter by remember { mutableStateOf<String?>(null) }
    var selectedProductFilter by remember { mutableStateOf<String?>(null) }
    var selectedMethodFilter by remember { mutableStateOf<PaymentMethodType?>(null) }

    val dateKeyFmt = remember { SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()) }
    val todayKey = remember { dateKeyFmt.format(Date()) }
    var selectedDayKey by remember { mutableStateOf(todayKey) }
    var pickSpecificDay by remember { mutableStateOf(false) }
    var fromDateKey by remember { mutableStateOf(todayKey) }
    var toDateKey by remember { mutableStateOf(todayKey) }
    var pickFromDate by remember { mutableStateOf(false) }
    var pickToDate by remember { mutableStateOf(false) }

    val activePeriodStart = remember(business?.activePeriodStartMillis) {
        effectivePeriodStartMillis(business)
    }
    val activePeriodText = remember(business?.activePeriodStartMillis, business?.activePeriodLabel) {
        effectivePeriodLabel(business)
    }

    val availableMonths = remember(transactions, expenses) {
        val currentKey = monthKeyFromMillis(System.currentTimeMillis())
        (transactions.map { monthKeyFromMillis(it.createdAtMillis) } +
            expenses.map { monthKeyFromMillis(it.createdAtMillis) } +
            currentKey)
            .distinct()
            .sortedDescending()
    }
    var selectedMonthKey by remember(availableMonths) {
        mutableStateOf(availableMonths.firstOrNull() ?: monthKeyFromMillis(System.currentTimeMillis()))
    }

    val customerFilterOptions = remember(transactions) {
        val names = transactions.map { it.customerName.ifBlank { "Contado" } }.distinct().sorted()
        names.take(25)
    }
    val productFilterOptions = remember(transactions) {
        transactions.filter { it.txType != TransactionType.CREDIT_PAYMENT.name }
            .flatMap { tx -> tx.items.map { it.description } }
            .distinct()
            .sorted()
            .take(30)
    }

    val timeRange: Pair<Long, Long?> = remember(selectedPeriod, activePeriodStart, selectedMonthKey, selectedDayKey, fromDateKey, toDateKey) {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        when (selectedPeriod) {
            ReportPeriod.TODAY -> cal.timeInMillis to null
            ReportPeriod.DAY -> {
                val startMs = runCatching { dateKeyFmt.parse(selectedDayKey.trim())?.time }.getOrNull() ?: cal.timeInMillis
                val endMs = Calendar.getInstance().apply {
                    timeInMillis = startMs
                    add(Calendar.DAY_OF_YEAR, 1)
                }.timeInMillis
                startMs to endMs
            }
            ReportPeriod.WEEK -> {
                cal.add(Calendar.DAY_OF_YEAR, -6)
                cal.timeInMillis to null
            }
            ReportPeriod.CURRENT_PERIOD -> activePeriodStart to null
            ReportPeriod.MONTH -> {
                val (mStart, mEnd) = monthRangeMillis(selectedMonthKey)
                mStart to mEnd
            }
            ReportPeriod.RANGE -> {
                val startMs = runCatching {
                    val p = dateKeyFmt.parse(fromDateKey.trim())
                    p?.time ?: 0L
                }.getOrDefault(0L)
                val endMs = runCatching {
                    val p = dateKeyFmt.parse(toDateKey.trim())
                    if (p != null) {
                        Calendar.getInstance().apply {
                            time = p
                            add(Calendar.DAY_OF_YEAR, 1)
                        }.timeInMillis
                    } else null
                }.getOrNull()
                startMs to endMs
            }
            ReportPeriod.ALL -> 0L to null
        }
    }

    val periodExportLabel = remember(selectedPeriod, activePeriodText, selectedMonthKey, selectedDayKey, fromDateKey, toDateKey) {
        when (selectedPeriod) {
            ReportPeriod.CURRENT_PERIOD -> activePeriodText
            ReportPeriod.DAY -> selectedDayKey
            ReportPeriod.MONTH -> formatMonthKeyLabel(selectedMonthKey)
            ReportPeriod.RANGE -> "$fromDateKey al $toDateKey"
            else -> selectedPeriod.label
        }
    }

    val timeFilteredTxs = remember(transactions, timeRange) {
        val (startMs, endMs) = timeRange
        transactions.filter { tx ->
            tx.createdAtMillis >= startMs && (endMs == null || tx.createdAtMillis < endMs)
        }
    }
    val filteredTxs = remember(timeFilteredTxs, selectedCustomerFilter, selectedProductFilter, selectedMethodFilter) {
        timeFilteredTxs.filter { tx ->
            val custLabel = tx.customerName.ifBlank { "Contado" }
            val matchCust = selectedCustomerFilter == null || custLabel.equals(selectedCustomerFilter, ignoreCase = true)
            val matchProd = selectedProductFilter == null || tx.items.any { it.description.equals(selectedProductFilter, ignoreCase = true) }
            val matchMeth = selectedMethodFilter == null || tx.payments.any { it.method == selectedMethodFilter!!.name }
            matchCust && matchProd && matchMeth
        }
    }
    val filteredExps = remember(expenses, timeRange) {
        val (startMs, endMs) = timeRange
        expenses.filter { exp ->
            exp.createdAtMillis >= startMs && (endMs == null || exp.createdAtMillis < endMs)
        }
    }

    val periodSummary = remember(filteredTxs, filteredExps, prefs.bcvRate, periodExportLabel) {
        computePeriodFinancialSummary(
            transactions = filteredTxs,
            expenses = filteredExps,
            fallbackBcvRate = prefs.bcvRate,
            periodLabel = periodExportLabel
        )
    }

    val salesTxs = periodSummary.salesTransactions
    val totalRevenueUsd = periodSummary.totalIncomeUsd
    val totalExpensesUsd = periodSummary.totalExpensesUsd
    val discountedTxs = remember(salesTxs) { salesTxs.filter { it.discountUsd > 0.005 } }
    val totalDiscountsUsd = periodSummary.totalDiscountsUsd
    val estimatedGrossProfitUsd = periodSummary.estimatedGrossProfitUsd
    val canAuditDiscounts = activeEmployee?.role == EmployeeRole.ADMIN.name || profitUnlocked

    val topProductsByRevenue = remember(salesTxs) {
        val map = mutableMapOf<String, Double>()
        salesTxs.filter { it.txType != TransactionType.CREDIT_PAYMENT.name }.forEach { tx ->
            tx.items.forEach { item ->
                map[item.description] = (map[item.description] ?: 0.0) + item.totalUsd
            }
        }
        map.entries.sortedByDescending { it.value }.take(10).map { it.key to it.value }
    }

    val soldInventorySummary = remember(salesTxs) {
        val map = linkedMapOf<String, Triple<Double, Double, Boolean>>()
        salesTxs.filter { it.txType != TransactionType.CREDIT_PAYMENT.name }.forEach { tx ->
            tx.items.forEach { item ->
                val prev = map[item.description] ?: Triple(0.0, 0.0, item.soldByWeight)
                map[item.description] = Triple(prev.first + item.quantity, prev.second + item.totalUsd, prev.third || item.soldByWeight)
            }
        }
        map.entries.sortedByDescending { it.value.second }.take(25)
    }

    val paymentDistribution = remember(periodSummary) {
        periodSummary.methodBreakdowns
            .sortedByDescending { it.amountUsdEq }
            .take(6)
            .map { it.label to it.amountUsdEq }
    }

    val pagoMovilBankBreakdown = periodSummary.pagoMovilBankBreakdowns
    val posBankBreakdown = periodSummary.posBankBreakdowns

    val sellerRanking = remember(salesTxs) {
        val map = mutableMapOf<String, Double>()
        salesTxs.forEach { tx ->
            val name = tx.employeeName.ifBlank { "Caja" }
            map[name] = (map[name] ?: 0.0) + tx.totalUsd
        }
        map.entries.sortedByDescending { it.value }.map { it.key to it.value }
    }

    val criticalProducts = remember(products) {
        products.filter { it.stock <= it.minStock }.sortedBy { it.stock }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Period Selector & Export Buttons
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Período operativo activo: $activePeriodText",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(ReportPeriod.entries) { p ->
                        FilterChip(
                            selected = selectedPeriod == p,
                            onClick = { selectedPeriod = p },
                            label = {
                                val lbl = if (p == ReportPeriod.CURRENT_PERIOD) "Período ($activePeriodText)" else p.label
                                Text(lbl, fontSize = 11.sp)
                            }
                        )
                    }
                }
                if (selectedPeriod == ReportPeriod.DAY) {
                    OutlinedTextField(
                        value = selectedDayKey,
                        onValueChange = { if (it.length <= 10) selectedDayKey = it },
                        label = { Text("Fecha del Día (YYYY-MM-DD)") },
                        leadingIcon = { Icon(Icons.Outlined.CalendarToday, contentDescription = null) },
                        trailingIcon = {
                            IconButton(onClick = { pickSpecificDay = true }) {
                                Icon(Icons.Outlined.EditCalendar, contentDescription = "Elegir día en calendario")
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (selectedPeriod == ReportPeriod.MONTH) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(availableMonths) { mk ->
                            FilterChip(
                                selected = selectedMonthKey == mk,
                                onClick = { selectedMonthKey = mk },
                                label = { Text(formatMonthKeyLabel(mk), fontSize = 11.sp) }
                            )
                        }
                    }
                }
                if (selectedPeriod == ReportPeriod.RANGE) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = fromDateKey,
                            onValueChange = { if (it.length <= 10) fromDateKey = it },
                            label = { Text("Desde (YYYY-MM-DD)") },
                            trailingIcon = {
                                IconButton(onClick = { pickFromDate = true }) {
                                    Icon(Icons.Outlined.EditCalendar, contentDescription = "Elegir fecha inicial")
                                }
                            },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = toDateKey,
                            onValueChange = { if (it.length <= 10) toDateKey = it },
                            label = { Text("Hasta (YYYY-MM-DD)") },
                            trailingIcon = {
                                IconButton(onClick = { pickToDate = true }) {
                                    Icon(Icons.Outlined.EditCalendar, contentDescription = "Elegir fecha final")
                                }
                            },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Modality selector + Filters toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                        items(ReportModality.entries) { m ->
                            FilterChip(
                                selected = selectedModality == m,
                                onClick = { selectedModality = m },
                                label = { Text(m.label, fontSize = 11.sp) }
                            )
                        }
                    }
                    val hasActiveFilters = selectedCustomerFilter != null || selectedProductFilter != null || selectedMethodFilter != null
                    FilterChip(
                        selected = showFiltersPanel || hasActiveFilters,
                        onClick = { showFiltersPanel = !showFiltersPanel },
                        label = { Text("Filtros", fontSize = 11.sp) },
                        leadingIcon = { Icon(Icons.Outlined.FilterList, contentDescription = null, modifier = Modifier.size(15.dp)) }
                    )
                }

                if (showFiltersPanel) {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Filtrar por Método de Pago:", style = MaterialTheme.typography.labelMedium)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                item {
                                    FilterChip(
                                        selected = selectedMethodFilter == null,
                                        onClick = { selectedMethodFilter = null },
                                        label = { Text("Todos", fontSize = 11.sp) }
                                    )
                                }
                                items(PaymentMethodType.entries) { pm ->
                                    FilterChip(
                                        selected = selectedMethodFilter == pm,
                                        onClick = { selectedMethodFilter = if (selectedMethodFilter == pm) null else pm },
                                        label = { Text(pm.label, fontSize = 11.sp) }
                                    )
                                }
                            }
                            if (customerFilterOptions.isNotEmpty()) {
                                Text("Filtrar por Cliente:", style = MaterialTheme.typography.labelMedium)
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    item {
                                        FilterChip(
                                            selected = selectedCustomerFilter == null,
                                            onClick = { selectedCustomerFilter = null },
                                            label = { Text("Todos", fontSize = 11.sp) }
                                        )
                                    }
                                    items(customerFilterOptions) { cname ->
                                        FilterChip(
                                            selected = selectedCustomerFilter == cname,
                                            onClick = { selectedCustomerFilter = if (selectedCustomerFilter == cname) null else cname },
                                            label = { Text(cname, fontSize = 11.sp) }
                                        )
                                    }
                                }
                            }
                            if (productFilterOptions.isNotEmpty()) {
                                Text("Filtrar por Producto:", style = MaterialTheme.typography.labelMedium)
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    item {
                                        FilterChip(
                                            selected = selectedProductFilter == null,
                                            onClick = { selectedProductFilter = null },
                                            label = { Text("Todos", fontSize = 11.sp) }
                                        )
                                    }
                                    items(productFilterOptions) { pname ->
                                        FilterChip(
                                            selected = selectedProductFilter == pname,
                                            onClick = { selectedProductFilter = if (selectedProductFilter == pname) null else pname },
                                            label = { Text(pname, fontSize = 11.sp) }
                                        )
                                    }
                                }
                            }
                            TextButton(
                                onClick = {
                                    selectedCustomerFilter = null
                                    selectedProductFilter = null
                                    selectedMethodFilter = null
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text("Limpiar filtros", fontSize = 12.sp)
                            }
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val biz = business ?: return@OutlinedButton
                            val file = ExcelHelper.exportMonthlyReportXlsx(
                                context = context,
                                businessName = biz.name,
                                periodLabel = periodExportLabel,
                                transactions = filteredTxs,
                                expenses = filteredExps,
                                bcvRate = prefs.bcvRate,
                                modality = selectedModality,
                                summary = periodSummary
                            )
                            ShareHelper.shareFile(context, file, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "Reporte Excel $periodExportLabel")
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.TableChart, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Excel (${selectedModality.label})", fontSize = 12.sp)
                    }
                    Button(
                        onClick = {
                            val biz = business ?: return@Button
                            val file = PdfGenerator.generateMonthlyReportPdf(
                                context = context,
                                business = biz,
                                periodLabel = periodExportLabel,
                                transactions = filteredTxs,
                                expenses = filteredExps,
                                bcvRate = prefs.bcvRate,
                                modality = selectedModality,
                                summary = periodSummary
                            )
                            ShareHelper.shareFile(context, file, "application/pdf", "Reporte PDF $periodExportLabel")
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("PDF (${selectedModality.label})", fontSize = 12.sp)
                    }
                }
                OutlinedButton(
                    onClick = { showPriceListPdfDialog = true },
                    modifier = Modifier.fillMaxWidth().testTag("reports_customer_price_list_pdf_button")
                ) {
                    Icon(Icons.Outlined.RequestQuote, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Exportar Lista de Precios (PDF / Excel)")
                }
            }
        }

        // KPI Rows: Products Sold vs Real Money Received, Expenses, Net Real Balance
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text("Vendido en Productos", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                            Text(fmtUsd(periodSummary.totalProductsSoldUsd), fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            Text(fmtBs(periodSummary.totalProductsSoldBs), fontFamily = JetBrainsMonoFamily, fontSize = 11.sp)
                        }
                    }
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text("Real Recibido / Entrante", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            Text(fmtUsd(totalRevenueUsd), fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            Text(fmtBsExact(periodSummary.totalIncomeBsExact), fontFamily = JetBrainsMonoFamily, fontSize = 11.sp)
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text("Egresos", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                            Text(fmtUsd(totalExpensesUsd), fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            Text(fmtBs(periodSummary.totalExpensesBs), fontFamily = JetBrainsMonoFamily, fontSize = 11.sp)
                        }
                    }
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text("Saldo Neto Real", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(fmtUsd(periodSummary.netCashUsd), fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = MaterialTheme.colorScheme.primary)
                            Text(fmtBsExact(periodSummary.netCashBsExact), fontFamily = JetBrainsMonoFamily, fontSize = 11.sp)
                        }
                    }
                }
            }
        }

        // Unified Consolidado Financiero (same calculation engine as Cierre Diario)
        if (selectedModality != ReportModality.DETAILED) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Consolidado Financiero ($periodExportLabel)", style = MaterialTheme.typography.titleMedium)
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                            Text("Total Vendido en Productos:")
                            Text("${fmtUsd(periodSummary.totalProductsSoldUsd)} (${fmtBs(periodSummary.totalProductsSoldBs)})", fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        }
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                            Text("Total Real Recibido (${salesTxs.size} ops):")
                            Text("${fmtUsd(periodSummary.totalIncomeUsd)} (${fmtBsExact(periodSummary.totalIncomeBsExact)})", fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, fontSize = 12.sp)
                        }
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                            Text("Vueltos Entregados:")
                            Text("-${fmtUsd(periodSummary.totalChangeUsd)} (-${fmtBsExact(periodSummary.totalChangeBsExact)})", fontFamily = JetBrainsMonoFamily, color = MaterialTheme.colorScheme.secondary, fontSize = 12.sp)
                        }
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                            Text("Egresos / Gastos (${filteredExps.size}):")
                            Text("-${fmtUsd(periodSummary.totalExpensesUsd)} (-${fmtBs(periodSummary.totalExpensesBs)})", fontFamily = JetBrainsMonoFamily, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                        }
                        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Text("Saldo Neto Real:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text("${fmtUsd(periodSummary.netCashUsd)} (${fmtBsExact(periodSummary.netCashBsExact)})", fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        }
                        if (periodSummary.methodBreakdowns.isNotEmpty()) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                            Text("Totales por Método de Pago (Real Recibido)", style = MaterialTheme.typography.labelLarge)
                            periodSummary.methodBreakdowns.forEach { m ->
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                    Text(m.label, style = MaterialTheme.typography.bodySmall)
                                    val txt = if (m.currency == "BS") {
                                        "${String.format(Locale.US, "%.2f", m.amountOriginal)} Bs (${fmtUsd(m.amountUsdEq)})"
                                    } else {
                                        "${fmtUsd(m.amountOriginal)} (${fmtBs(m.amountBsEq)})"
                                    }
                                    Text(txt, fontFamily = JetBrainsMonoFamily, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                        if (pagoMovilBankBreakdown.isNotEmpty()) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                            Text("Totales por Banco Pago Móvil (Bs)", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            pagoMovilBankBreakdown.forEach { b ->
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                    Text("PM ${b.bankName}", style = MaterialTheme.typography.bodySmall)
                                    Text("${fmtBsExact(b.amountBsExact)} (${fmtUsd(b.amountUsdEq)})", fontFamily = JetBrainsMonoFamily, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                        if (posBankBreakdown.isNotEmpty()) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                            Text("Totales por Banco POS (Bs)", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            posBankBreakdown.forEach { b ->
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                    Text("Punto ${b.bankName}", style = MaterialTheme.typography.bodySmall)
                                    Text("${fmtBsExact(b.amountBsExact)} (${fmtUsd(b.amountUsdEq)})", fontFamily = JetBrainsMonoFamily, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Utilidad Bruta Estimada / Neta", style = MaterialTheme.typography.titleSmall)
                        Text(
                            if (profitUnlocked) "Bruta: ${fmtUsd(estimatedGrossProfitUsd)} | Neta: ${fmtUsd(estimatedGrossProfitUsd - totalExpensesUsd)}"
                            else "Protegido con PIN de Administrador",
                            fontFamily = if (profitUnlocked) JetBrainsMonoFamily else MaterialTheme.typography.bodySmall.fontFamily,
                            fontWeight = if (profitUnlocked) FontWeight.Bold else FontWeight.Normal,
                            color = if (profitUnlocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (!profitUnlocked) {
                        OutlinedButton(onClick = { showPinDialog = true }) {
                            Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Ver")
                        }
                    }
                }
            }
        }

        // Discount Audit Card (Admin / Unlocked)
        item {
            val dtfDiscount = remember { SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()) }
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Auditoría de Descuentos (${discountedTxs.size})", style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (canAuditDiscounts) "Total descontado: ${fmtUsd(totalDiscountsUsd)}"
                                else "Visible solo para Administrador (ingresa PIN Admin)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (!canAuditDiscounts) {
                            OutlinedButton(onClick = { showPinDialog = true }) {
                                Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Auditar")
                            }
                        }
                    }
                    if (canAuditDiscounts) {
                        if (discountedTxs.isEmpty()) {
                            Text("Sin descuentos aplicados en este período.", style = MaterialTheme.typography.bodySmall)
                        } else {
                            discountedTxs.take(25).forEach { tx ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                            Text(
                                                "#${tx.controlNumber}${tx.suffix} • ${dtfDiscount.format(Date(tx.createdAtMillis))}",
                                                style = MaterialTheme.typography.labelLarge
                                            )
                                            Text(
                                                "-${fmtUsd(tx.discountUsd)}",
                                                fontFamily = JetBrainsMonoFamily,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.error
                                            )
                                        }
                                        Text(
                                            "Autorizó: ${tx.discountAuthorizedByName.ifBlank { tx.employeeName }} (${tx.discountAuthorizedByRole.ifBlank { "Caja" }})",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        if (tx.discountReason.isNotBlank()) {
                                            Text(
                                                "Motivo: ${tx.discountReason}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Chart 1: Top 10 Products
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Top 10 Productos Más Vendidos ($)", style = MaterialTheme.typography.titleMedium)
                    HorizontalBarChart(
                        items = topProductsByRevenue,
                        valueFormatter = { fmtUsd(it) },
                        barColor = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        // Chart 2: Payment Methods & Pago Móvil / POS Banks Distribution
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Distribución por Método, Pago Móvil y POS", style = MaterialTheme.typography.titleMedium)
                    DonutDistributionChart(
                        slices = paymentDistribution,
                        valueFormatter = { fmtUsd(it) }
                    )
                    if (pagoMovilBankBreakdown.isNotEmpty()) {
                        HorizontalDivider()
                        Text("Bancos Pago Móvil", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        pagoMovilBankBreakdown.forEach { b ->
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                Text("PM ${b.bankName}", style = MaterialTheme.typography.bodySmall)
                                Text("${fmtBsExact(b.amountBsExact)} (${fmtUsd(b.amountUsdEq)})", fontFamily = JetBrainsMonoFamily, fontSize = 12.sp)
                            }
                        }
                    }
                    if (posBankBreakdown.isNotEmpty()) {
                        HorizontalDivider()
                        Text("Bancos Punto de Venta (POS)", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        posBankBreakdown.forEach { b ->
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                Text("POS ${b.bankName}", style = MaterialTheme.typography.bodySmall)
                                Text("${fmtBsExact(b.amountBsExact)} (${fmtUsd(b.amountUsdEq)})", fontFamily = JetBrainsMonoFamily, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }

        // Chart 3: Salesperson Ranking
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Ranking de Ventas por Vendedor", style = MaterialTheme.typography.titleMedium)
                    HorizontalBarChart(
                        items = sellerRanking,
                        valueFormatter = { fmtUsd(it) },
                        barColor = MaterialTheme.colorScheme.secondary
                    )
                }
            }
        }

        // Critical Stock Summary
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Stock Crítico / Agotados (${criticalProducts.size})", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
                    if (criticalProducts.isEmpty()) {
                        Text("Todo el inventario está sobre el stock mínimo.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        criticalProducts.take(10).forEach { p ->
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                Text(p.description, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                Text("${fmtQty(p.stock, p.soldByWeight)} / Mín ${p.minStock}", fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }

        if (selectedModality != ReportModality.DETAILED && soldInventorySummary.isNotEmpty()) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Inventario Vendido (Unidades / Peso)", style = MaterialTheme.typography.titleMedium)
                        soldInventorySummary.forEach { (desc, data) ->
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                Text(desc, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                Text("${fmtQty(data.first, data.third)} • ${fmtUsd(data.second)}", fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }

        // Granular Transaction History
        if (selectedModality != ReportModality.SUMMARY) {
            item {
                Text("Detalle de Operaciones (${filteredTxs.size})", style = MaterialTheme.typography.titleMedium)
            }
            items(filteredTxs.take(60), key = { it.id }) { tx ->
                val df = SimpleDateFormat("dd/MM HH:mm", Locale.getDefault())
                val txType = TransactionType.fromRaw(tx.txType)
                val (prodUsd, prodBs) = computeTransactionProductsSold(tx)
                val (recUsd, recBsExact) = computeTransactionRealReceivedExact(tx)
                val (chgUsd, chgBs) = computeTransactionChangeDelivered(tx)
                val payStr = tx.payments.joinToString(" | ") {
                    val bank = if (it.bank.isNotBlank()) "(${it.bank})" else ""
                    val ref = if (it.reference.isNotBlank()) " #${it.reference}" else ""
                    "${PaymentMethodType.fromRaw(it.method).label}$bank: ${String.format(Locale.US, "%.2f", it.amountOriginal)} ${it.currency}$ref"
                }
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                            Text("#${tx.controlNumber}${tx.suffix} [${txType.label}] • ${df.format(Date(tx.createdAtMillis))}", style = MaterialTheme.typography.labelLarge)
                            Text(
                                if (txType == TransactionType.CREDIT_PAYMENT) "Abono: ${fmtUsd(tx.totalUsd)} (${fmtBs(tx.totalBs)})"
                                else "Prod: ${fmtUsd(prodUsd)} (${fmtBs(prodBs)})",
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text("Vend: ${tx.employeeName} | Cliente: ${tx.customerName.ifBlank { "Contado" }}", style = MaterialTheme.typography.bodySmall)
                        tx.items.take(4).forEach { line ->
                            Text("• ${fmtQty(line.quantity, line.soldByWeight)} ${line.description} (${fmtUsd(line.totalUsd)})", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (tx.items.size > 4) {
                            Text("... y ${tx.items.size - 4} producto(s) más", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (payStr.isNotBlank()) {
                            Text(
                                "Real Recibido: ${fmtUsd(recUsd)} (${fmtBsExact(recBsExact)}) • $payStr",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (tx.changes.isNotEmpty()) {
                            val chStr = tx.changes.joinToString(" | ") { "${it.method}: ${String.format(Locale.US, "%.2f", it.amountOriginal)} ${it.currency}" }
                            Text("Vueltos (-${fmtUsd(chgUsd)} / -${fmtBs(chgBs)}): $chStr", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                }
            }
        }
    }

    if (showPinDialog) {
        AdminPinDialog(
            actionTitle = "Ver Utilidades Brutas y Netas",
            verifyPin = { vm.verifyAdminPin(it) },
            onDismiss = { showPinDialog = false },
            onAuthorized = {
                profitUnlocked = true
                showPinDialog = false
            }
        )
    }

    if (showPriceListPdfDialog) {
        business?.let { biz ->
            CustomerPriceListPdfDialog(
                business = biz,
                bcvRate = prefs.bcvRate,
                products = products,
                onDismiss = { showPriceListPdfDialog = false },
                onNotify = { vm.notifyMessage(it) }
            )
        }
    }

    if (pickFromDate) {
        val initMs = runCatching { dateKeyFmt.parse(fromDateKey.trim())?.time }.getOrNull() ?: System.currentTimeMillis()
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = localMillisToUtcPickerMillis(initMs))
        DatePickerDialog(
            onDismissRequest = { pickFromDate = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { utcMs ->
                        fromDateKey = dateKeyFmt.format(Date(utcPickerMillisToLocalMillis(utcMs)))
                    }
                    pickFromDate = false
                }) { Text("Aceptar") }
            },
            dismissButton = {
                TextButton(onClick = { pickFromDate = false }) { Text("Cancelar") }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }

    if (pickToDate) {
        val initMs = runCatching { dateKeyFmt.parse(toDateKey.trim())?.time }.getOrNull() ?: System.currentTimeMillis()
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = localMillisToUtcPickerMillis(initMs))
        DatePickerDialog(
            onDismissRequest = { pickToDate = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { utcMs ->
                        toDateKey = dateKeyFmt.format(Date(utcPickerMillisToLocalMillis(utcMs)))
                    }
                    pickToDate = false
                }) { Text("Aceptar") }
            },
            dismissButton = {
                TextButton(onClick = { pickToDate = false }) { Text("Cancelar") }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }

    if (pickSpecificDay) {
        val initMs = runCatching { dateKeyFmt.parse(selectedDayKey.trim())?.time }.getOrNull() ?: System.currentTimeMillis()
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = localMillisToUtcPickerMillis(initMs))
        DatePickerDialog(
            onDismissRequest = { pickSpecificDay = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { utcMs ->
                        selectedDayKey = dateKeyFmt.format(Date(utcPickerMillisToLocalMillis(utcMs)))
                    }
                    pickSpecificDay = false
                }) { Text("Aceptar") }
            },
            dismissButton = {
                TextButton(onClick = { pickSpecificDay = false }) { Text("Cancelar") }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }
}
