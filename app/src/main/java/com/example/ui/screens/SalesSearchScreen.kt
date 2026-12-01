package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.example.data.model.PaymentMethodType
import com.example.data.model.PaymentSplit
import com.example.data.model.PosTransactionEntity
import com.example.data.model.TransactionType
import com.example.data.model.computeSalesSearchSummary
import com.example.data.model.computeTransactionChangeDelivered
import com.example.data.model.computeTransactionProductsSold
import com.example.data.model.computeTransactionRealReceivedExact
import com.example.data.model.effectivePeriodLabel
import com.example.data.model.CustomerEntity
import com.example.data.model.effectivePeriodStartMillis
import com.example.data.model.formatMonthKeyLabel
import com.example.data.model.monthKeyFromMillis
import com.example.data.model.monthRangeMillis
import com.example.ui.components.AdminPinDialog
import com.example.ui.components.EditTransactionPaymentsDialog
import com.example.ui.components.ReceiptPreviewDialog
import com.example.ui.components.WhatsAppPhonePromptDialog
import com.example.ui.components.fmtBs
import com.example.ui.components.fmtBsExact
import com.example.ui.components.fmtQty
import com.example.ui.components.fmtUsd
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.viewmodel.ChemaViewModel
import com.example.util.PdfGenerator
import com.example.util.ShareHelper
import com.example.util.TicketPaperSize
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private enum class SearchDatePreset(val label: String) {
    CURRENT_PERIOD("Período Actual"),
    TODAY("Hoy"),
    WEEK("7 Días"),
    MONTH("Por Mes"),
    RANGE("Rango"),
    ALL("Histórico")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SalesSearchScreen(
    vm: ChemaViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val business by vm.activeBusiness.collectAsState()
    val transactions by vm.transactions.collectAsState()
    val employees by vm.employees.collectAsState()
    val customers by vm.customers.collectAsState()

    var query by remember { mutableStateOf("") }
    var showAdvancedFilters by remember { mutableStateOf(false) }
    var datePreset by remember { mutableStateOf(SearchDatePreset.CURRENT_PERIOD) }
    val dateKeyFmt = remember { SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()) }
    val todayKey = remember { dateKeyFmt.format(Date()) }
    var fromDateKey by remember { mutableStateOf(todayKey) }
    var toDateKey by remember { mutableStateOf(todayKey) }
    var pickFromDate by remember { mutableStateOf(false) }
    var pickToDate by remember { mutableStateOf(false) }
    var selectedSeller by remember { mutableStateOf<String?>(null) }
    var selectedMethod by remember { mutableStateOf<PaymentMethodType?>(null) }
    var selectedBank by remember { mutableStateOf<String?>(null) }
    var minAmountTxt by remember { mutableStateOf("") }
    var maxAmountTxt by remember { mutableStateOf("") }

    var detailTx by remember { mutableStateOf<PosTransactionEntity?>(null) }
    var whatsappPromptTarget by remember { mutableStateOf<Pair<PosTransactionEntity, CustomerEntity?>?>(null) }
    var pinVerifyEditTarget by remember { mutableStateOf<PosTransactionEntity?>(null) }
    var editPaymentsTx by remember { mutableStateOf<PosTransactionEntity?>(null) }
    var verifiedAdminPin by remember { mutableStateOf("") }

    val activePeriodStart = remember(business?.activePeriodStartMillis) {
        effectivePeriodStartMillis(business)
    }
    val activePeriodText = remember(business?.activePeriodStartMillis, business?.activePeriodLabel) {
        effectivePeriodLabel(business)
    }
    val availableMonths = remember(transactions) {
        val currentKey = monthKeyFromMillis(System.currentTimeMillis())
        (transactions.map { monthKeyFromMillis(it.createdAtMillis) } + currentKey)
            .distinct()
            .sortedDescending()
    }
    var selectedMonthKey by remember(availableMonths) {
        mutableStateOf(availableMonths.firstOrNull() ?: monthKeyFromMillis(System.currentTimeMillis()))
    }

    val allConfiguredBanks = remember(business) {
        val pm = business?.pagoMovilBanks.orEmpty()
        val pos = business?.posBanks.orEmpty()
        (pm + pos).distinct()
    }

    val (presetFromKey, presetToKey) = remember(datePreset, fromDateKey, toDateKey, todayKey) {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val cal = Calendar.getInstance()
        when (datePreset) {
            SearchDatePreset.ALL, SearchDatePreset.CURRENT_PERIOD, SearchDatePreset.MONTH -> "" to ""
            SearchDatePreset.TODAY -> todayKey to todayKey
            SearchDatePreset.WEEK -> {
                cal.add(Calendar.DAY_OF_YEAR, -6)
                fmt.format(cal.time) to todayKey
            }
            SearchDatePreset.RANGE -> fromDateKey.trim() to toDateKey.trim()
        }
    }

    val filteredTransactions = remember(
        transactions,
        query,
        datePreset,
        activePeriodStart,
        selectedMonthKey,
        presetFromKey,
        presetToKey,
        selectedSeller,
        selectedMethod,
        selectedBank,
        minAmountTxt,
        maxAmountTxt
    ) {
        val q = query.trim()
        val minAmt = minAmountTxt.replace(",", ".").toDoubleOrNull()
        val maxAmt = maxAmountTxt.replace(",", ".").toDoubleOrNull()
        val (mStart, mEndEx) = if (datePreset == SearchDatePreset.MONTH) monthRangeMillis(selectedMonthKey) else (0L to 0L)

        transactions.filter { tx ->
            val invoiceCode = "#${tx.controlNumber}${tx.suffix}"
            val matchQuery = q.isBlank() ||
                invoiceCode.contains(q, ignoreCase = true) ||
                tx.controlNumber.toString().contains(q, ignoreCase = true) ||
                tx.customerName.contains(q, ignoreCase = true) ||
                tx.customerDocId.contains(q, ignoreCase = true) ||
                tx.employeeName.contains(q, ignoreCase = true) ||
                tx.discountReason.contains(q, ignoreCase = true) ||
                tx.discountAuthorizedByName.contains(q, ignoreCase = true) ||
                tx.notes.contains(q, ignoreCase = true) ||
                tx.items.any {
                    it.description.contains(q, ignoreCase = true) ||
                        it.barcode.contains(q, ignoreCase = true)
                } ||
                tx.payments.any {
                    it.reference.contains(q, ignoreCase = true) ||
                        it.bank.contains(q, ignoreCase = true)
                }

            val matchPeriod = when (datePreset) {
                SearchDatePreset.CURRENT_PERIOD -> tx.createdAtMillis >= activePeriodStart
                SearchDatePreset.MONTH -> tx.createdAtMillis in mStart until mEndEx
                else -> true
            }
            val matchFrom = presetFromKey.length < 10 || tx.dateKey >= presetFromKey
            val matchTo = presetToKey.length < 10 || tx.dateKey <= presetToKey
            val matchSeller = selectedSeller == null || tx.employeeName.equals(selectedSeller, ignoreCase = true)
            val matchMethod = selectedMethod == null || tx.payments.any { it.method == selectedMethod!!.name }
            val matchBank = selectedBank == null || tx.payments.any { it.bank.equals(selectedBank, ignoreCase = true) }
            val matchMin = minAmt == null || tx.totalUsd >= minAmt
            val matchMax = maxAmt == null || tx.totalUsd <= maxAmt

            matchQuery && matchPeriod && matchFrom && matchTo && matchSeller && matchMethod && matchBank && matchMin && matchMax
        }
    }

    val searchTotals = remember(filteredTransactions, selectedMethod, selectedBank) {
        computeSalesSearchSummary(filteredTransactions, selectedMethod, selectedBank)
    }

    val df = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Búsqueda de Ventas y Comprobantes", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Toca cualquier factura para compartir o reimprimir en PDF.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        FilterChip(
                            selected = showAdvancedFilters,
                            onClick = { showAdvancedFilters = !showAdvancedFilters },
                            label = { Text("Filtros", fontSize = 11.sp) },
                            leadingIcon = { Icon(Icons.Outlined.FilterList, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        )
                    }

                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("Buscar factura (#), cliente, producto, ref...") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        trailingIcon = {
                            if (query.isNotBlank()) {
                                IconButton(onClick = { query = "" }) {
                                    Icon(Icons.Filled.Clear, contentDescription = "Limpiar")
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("sales_search_input")
                    )

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(SearchDatePreset.entries) { preset ->
                            FilterChip(
                                selected = datePreset == preset,
                                onClick = { datePreset = preset },
                                label = {
                                    val lbl = if (preset == SearchDatePreset.CURRENT_PERIOD) "Período ($activePeriodText)" else preset.label
                                    Text(lbl, fontSize = 11.sp)
                                }
                            )
                        }
                    }

                    if (datePreset == SearchDatePreset.MONTH) {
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

                    if (datePreset == SearchDatePreset.RANGE) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = fromDateKey,
                                onValueChange = { if (it.length <= 10) fromDateKey = it },
                                label = { Text("Desde (YYYY-MM-DD)") },
                                trailingIcon = {
                                    IconButton(onClick = { pickFromDate = true }) {
                                        Icon(Icons.Outlined.EditCalendar, contentDescription = "Elegir fecha desde")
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
                                        Icon(Icons.Outlined.EditCalendar, contentDescription = "Elegir fecha hasta")
                                    }
                                },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    if (showAdvancedFilters) {
                        HorizontalDivider()
                        Text("Vendedor:", style = MaterialTheme.typography.labelMedium)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            item {
                                FilterChip(
                                    selected = selectedSeller == null,
                                    onClick = { selectedSeller = null },
                                    label = { Text("Todos", fontSize = 11.sp) }
                                )
                            }
                            items(employees.map { it.name }.distinct()) { empName ->
                                FilterChip(
                                    selected = selectedSeller == empName,
                                    onClick = { selectedSeller = if (selectedSeller == empName) null else empName },
                                    label = { Text(empName, fontSize = 11.sp) }
                                )
                            }
                        }

                        Text("Método de Pago:", style = MaterialTheme.typography.labelMedium)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            item {
                                FilterChip(
                                    selected = selectedMethod == null,
                                    onClick = { selectedMethod = null },
                                    label = { Text("Todos", fontSize = 11.sp) }
                                )
                            }
                            items(PaymentMethodType.entries) { m ->
                                FilterChip(
                                    selected = selectedMethod == m,
                                    onClick = { selectedMethod = if (selectedMethod == m) null else m },
                                    label = { Text(m.label, fontSize = 11.sp) }
                                )
                            }
                        }

                        if (allConfiguredBanks.isNotEmpty()) {
                            Text("Banco (Pago Móvil / POS):", style = MaterialTheme.typography.labelMedium)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                item {
                                    FilterChip(
                                        selected = selectedBank == null,
                                        onClick = { selectedBank = null },
                                        label = { Text("Todos", fontSize = 11.sp) }
                                    )
                                }
                                items(allConfiguredBanks) { b ->
                                    FilterChip(
                                        selected = selectedBank == b,
                                        onClick = { selectedBank = if (selectedBank == b) null else b },
                                        label = { Text(b, fontSize = 11.sp) }
                                    )
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = minAmountTxt,
                                onValueChange = { minAmountTxt = it },
                                label = { Text("Monto Mín ($)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = maxAmountTxt,
                                onValueChange = { maxAmountTxt = it },
                                label = { Text("Monto Máx ($)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        TextButton(
                            onClick = {
                                query = ""
                                datePreset = SearchDatePreset.CURRENT_PERIOD
                                selectedSeller = null
                                selectedMethod = null
                                selectedBank = null
                                minAmountTxt = ""
                                maxAmountTxt = ""
                            }
                        ) {
                            Text("Limpiar filtros")
                        }
                    }
                }
            }
        }

        // Totals Bar
        item {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                val hasPaymentFilter = selectedMethod != null || !selectedBank.isNullOrBlank()
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (hasPaymentFilter) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "${filteredTransactions.size} op(s) • Real cobrado filtro",
                                style = MaterialTheme.typography.labelLarge
                            )
                            Text(
                                "${fmtUsd(searchTotals.filterReceivedUsd)}  •  ${fmtBsExact(searchTotals.filterReceivedBsExact)}",
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Vendido en Productos (${filteredTransactions.size} op):",
                                style = MaterialTheme.typography.labelMedium
                            )
                            Text(
                                "${fmtUsd(searchTotals.productsSoldUsd)}  •  ${fmtBs(searchTotals.productsSoldBs)}",
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Real Recibido / Entrante:",
                                style = MaterialTheme.typography.labelLarge
                            )
                            Text(
                                "${fmtUsd(searchTotals.realReceivedUsd)}  •  ${fmtBsExact(searchTotals.realReceivedBsExact)}",
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }

        if (filteredTransactions.isEmpty()) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "No hay ventas ni movimientos que coincidan con los filtros actuales.",
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        } else {
            items(filteredTransactions, key = { it.id }) { tx ->
                val txType = TransactionType.fromRaw(tx.txType)
                val (prodUsd, prodBs) = computeTransactionProductsSold(tx)
                val (recUsd, recBsExact) = computeTransactionRealReceivedExact(tx)
                val (chgUsd, chgBs) = computeTransactionChangeDelivered(tx)
                val itemsSummary = tx.items.take(3).joinToString(", ") {
                    "${fmtQty(it.quantity, it.soldByWeight)} ${it.description}"
                } + if (tx.items.size > 3) " (+${tx.items.size - 3})" else ""
                val paymentsSummary = tx.payments.joinToString(" · ") { p ->
                    val lbl = PaymentMethodType.fromRaw(p.method).label
                    val bank = if (p.bank.isNotBlank()) " [${p.bank}]" else ""
                    val ref = if (p.reference.isNotBlank()) " #${p.reference}" else ""
                    "$lbl$bank: ${String.format(Locale.US, "%.2f", p.amountOriginal)} ${p.currency}$ref"
                }

                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { detailTx = tx }
                        .testTag("sales_search_item_${tx.controlNumber}")
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    "#${tx.controlNumber}${tx.suffix}",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Badge(
                                    containerColor = when (txType) {
                                        TransactionType.RETURN -> MaterialTheme.colorScheme.errorContainer
                                        TransactionType.CREDIT, TransactionType.CREDIT_ADVANCE -> MaterialTheme.colorScheme.secondaryContainer
                                        else -> MaterialTheme.colorScheme.primaryContainer
                                    }
                                ) {
                                    Text(txType.label, fontSize = 10.sp)
                                }
                            }
                            Text(
                                if (txType == TransactionType.CREDIT_PAYMENT) "Abono: ${fmtUsd(tx.totalUsd)} (${fmtBs(tx.totalBs)})"
                                else "Prod: ${fmtUsd(prodUsd)} (${fmtBs(prodBs)})",
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Text(
                            "${df.format(Date(tx.createdAtMillis))} • Vend: ${tx.employeeName} • Cliente: ${tx.customerName.ifBlank { "Contado" }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (itemsSummary.isNotBlank()) {
                            Text(
                                itemsSummary,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (paymentsSummary.isNotBlank()) {
                            Text(
                                "Recibido real: ${fmtUsd(recUsd)} (${fmtBsExact(recBsExact)}) • $paymentsSummary",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (tx.changes.isNotEmpty()) {
                            val chStr = tx.changes.joinToString(" · ") { "${it.method}: ${String.format(Locale.US, "%.2f", it.amountOriginal)} ${it.currency}" }
                            Text(
                                "Vueltos (-${fmtUsd(chgUsd)} / -${fmtBs(chgBs)}): $chStr",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (tx.discountUsd > 0.005) {
                            Text(
                                "Descuento: -${fmtUsd(tx.discountUsd)}" +
                                    (if (tx.discountAuthorizedByName.isNotBlank()) " • Aut: ${tx.discountAuthorizedByName}" else "") +
                                    (if (tx.discountReason.isNotBlank()) " (${tx.discountReason})" else ""),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (tx.creditRemainingUsd > 0.005) {
                            Text(
                                "Crédito pendiente: ${fmtUsd(tx.creditRemainingUsd)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (txType != TransactionType.RETURN && txType != TransactionType.WASTE) {
                                TextButton(
                                    onClick = { pinVerifyEditTarget = tx },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    modifier = Modifier.testTag("edit_tx_payment_button_${tx.controlNumber}")
                                ) {
                                    Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Corregir Pago", fontSize = 11.sp)
                                }
                            }
                            TextButton(
                                onClick = {
                                    business?.let { biz ->
                                        val linkedCust = if (tx.customerId.isNotBlank()) {
                                            customers.firstOrNull { it.id == tx.customerId }
                                        } else null
                                        val msg = ShareHelper.buildWhatsAppReceipt(biz, tx)
                                        if (ShareHelper.hasValidWhatsAppPhone(linkedCust?.phone)) {
                                            ShareHelper.shareWhatsAppText(context, msg, linkedCust?.phone)
                                        } else if (tx.customerId.isNotBlank() || tx.customerName.isNotBlank()) {
                                            whatsappPromptTarget = tx to linkedCust
                                        } else {
                                            ShareHelper.shareWhatsAppText(context, msg, null)
                                        }
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Compartir", fontSize = 11.sp)
                            }
                            TextButton(
                                onClick = {
                                    business?.let { biz ->
                                        val file = PdfGenerator.generateTransactionTicketPdf(context, biz, tx, TicketPaperSize.MM_80)
                                        ShareHelper.shareFile(context, file, "application/pdf", "Comprobante #${tx.controlNumber}${tx.suffix}")
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("PDF", fontSize = 11.sp)
                            }
                            TextButton(
                                onClick = { detailTx = tx },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text("Detalle / 58mm / Carta", fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    detailTx?.let { tx ->
        business?.let { biz ->
            val linkedCust = remember(tx.customerId, customers) {
                if (tx.customerId.isNotBlank()) customers.firstOrNull { it.id == tx.customerId } else null
            }
            ReceiptPreviewDialog(
                business = biz,
                tx = tx,
                onDismiss = { detailTx = null },
                customerPhone = linkedCust?.phone,
                canSaveCustomerPhone = linkedCust != null,
                onSaveCustomerPhone = { newPhone ->
                    linkedCust?.let { vm.updateCustomerPhone(it.id, newPhone) }
                }
            )
        }
    }

    whatsappPromptTarget?.let { (tx, linkedCust) ->
        business?.let { biz ->
            WhatsAppPhonePromptDialog(
                customerName = linkedCust?.name ?: tx.customerName.ifBlank { "Cliente" },
                initialPhone = linkedCust?.phone.orEmpty(),
                canSaveToCustomer = linkedCust != null,
                onDismiss = { whatsappPromptTarget = null },
                onSendWithPhone = { enteredPhone, saveToCustomer ->
                    whatsappPromptTarget = null
                    if (saveToCustomer && linkedCust != null) {
                        vm.updateCustomerPhone(linkedCust.id, enteredPhone)
                    }
                    val msg = ShareHelper.buildWhatsAppReceipt(biz, tx)
                    ShareHelper.shareWhatsAppText(context, msg, enteredPhone)
                },
                onShareWithoutPhone = {
                    whatsappPromptTarget = null
                    val msg = ShareHelper.buildWhatsAppReceipt(biz, tx)
                    ShareHelper.shareWhatsAppText(context, msg, null)
                }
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

    pinVerifyEditTarget?.let { targetTx ->
        AdminPinDialog(
            actionTitle = "Corregir método de pago / banco en #${targetTx.controlNumber}${targetTx.suffix} (Requiere PIN Admin)",
            verifyPin = { pin ->
                val ok = vm.verifyAdminPin(pin.trim())
                if (ok) {
                    verifiedAdminPin = pin.trim()
                } else {
                    vm.notifyMessage("Clave de administrador inválida")
                }
                ok
            },
            onDismiss = { pinVerifyEditTarget = null },
            onAuthorized = {
                editPaymentsTx = targetTx
                pinVerifyEditTarget = null
            }
        )
    }

    editPaymentsTx?.let { targetTx ->
        EditTransactionPaymentsDialog(
            tx = targetTx,
            posBanks = business?.posBanks ?: listOf("BBVA Provincial", "Banplus", "Mercantil", "Banesco"),
            pagoMovilBanks = business?.pagoMovilBanks ?: listOf("Banco de Venezuela", "Banplus", "Banesco", "Mercantil", "BBVA Provincial"),
            onDismiss = {
                editPaymentsTx = null
                verifiedAdminPin = ""
            },
            onSave = { updatedSplits, reason ->
                if (vm.updateTransactionPayments(targetTx.id, updatedSplits, verifiedAdminPin, reason)) {
                    editPaymentsTx = null
                    verifiedAdminPin = ""
                }
            }
        )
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
}

