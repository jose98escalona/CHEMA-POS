package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.CustomerEntity
import com.example.data.model.LineCreditStatus
import com.example.data.model.PaymentMethodType
import com.example.data.model.PosTransactionEntity
import com.example.data.model.TransactionType
import com.example.data.model.computeInvoiceItemBalances
import com.example.data.model.computeTransactionRealReceivedExact
import com.example.data.model.customerOpenCreditTransactions
import com.example.data.model.effectiveCustomerPendingDebtUsd
import com.example.data.model.effectivePeriodLabel
import com.example.data.model.effectivePeriodStartMillis
import com.example.data.model.isManualCreditTransaction
import com.example.data.model.roundBs
import com.example.data.model.roundUsd2
import com.example.ui.components.AdminPinDialog
import com.example.ui.components.ChemaModalDialog
import com.example.ui.components.CustomerEditorDialog
import com.example.ui.components.ReceiptPreviewDialog
import com.example.ui.components.WhatsAppPhonePromptDialog
import com.example.ui.components.fmtBs
import com.example.ui.components.fmtBsExact
import com.example.ui.components.fmtQty
import com.example.ui.components.fmtUsd
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.viewmodel.ChemaViewModel
import com.example.util.ExcelHelper
import com.example.util.PdfGenerator
import com.example.util.ShareHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CreditsScreen(
    vm: ChemaViewModel,
    onNavigateToPosCollect: (CustomerEntity, String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val business by vm.activeBusiness.collectAsState()
    val prefs by vm.prefs.collectAsState()
    val customers by vm.customers.collectAsState()
    val transactions by vm.transactions.collectAsState()
    val isProcessing by vm.isProcessingOperation.collectAsState()

    val bcvRate = prefs.bcvRate
    var selectedTab by remember { mutableIntStateOf(0) } // 0=Pendientes, 1=Cancelados, 2=Clientes
    var search by remember { mutableStateOf("") }
    var detailCustomer by remember { mutableStateOf<CustomerEntity?>(null) }
    var receiptPreviewTx by remember { mutableStateOf<PosTransactionEntity?>(null) }
    var showAllSettledHistory by remember { mutableStateOf(false) }
    var showArchivedCustomers by remember { mutableStateOf(false) }
    var customerEditorState by remember { mutableStateOf<Pair<Boolean, CustomerEntity?>>(false to null) }
    var deleteCustomerTarget by remember { mutableStateOf<CustomerEntity?>(null) }
    var showManualCreditDialog by remember { mutableStateOf(false) }
    var whatsappStatementPromptCustomer by remember { mutableStateOf<Pair<CustomerEntity, String>?>(null) }
    var pendingDeleteConfirm by remember { mutableStateOf<CreditDeletionRequest?>(null) }
    var pendingDeletePinAuth by remember { mutableStateOf<CreditDeletionRequest?>(null) }

    val periodStartMillis = remember(business?.activePeriodStartMillis) {
        effectivePeriodStartMillis(business)
    }
    val activePeriodText = remember(business?.activePeriodStartMillis, business?.activePeriodLabel) {
        effectivePeriodLabel(business)
    }

    val activeCustomersCount = remember(customers) { customers.count { it.active } }
    val archivedCustomersCount = remember(customers) { customers.count { !it.active } }

    // Mapa real de deuda acumulada y cantidad de facturas abiertas por cliente
    val customerDebtMap = remember(customers, transactions) {
        customers.associate { it.id to effectiveCustomerPendingDebtUsd(it, transactions) }
    }
    val customerOpenInvoicesCountMap = remember(customers, transactions) {
        customers.associate { it.id to customerOpenCreditTransactions(it.id, transactions).size }
    }

    val pendingCustomers = remember(customers, customerDebtMap, search) {
        customers.filter { (customerDebtMap[it.id] ?: 0.0) > 0.005 }
            .filter { search.isBlank() || it.name.contains(search, true) || it.docId.contains(search, true) }
            .sortedByDescending { customerDebtMap[it.id] ?: 0.0 }
    }

    val filteredCatalogCustomers = remember(customers, search, showArchivedCustomers) {
        customers.filter { showArchivedCustomers || it.active }
            .filter {
                search.isBlank() ||
                    it.name.contains(search, true) ||
                    it.docId.contains(search, true) ||
                    it.phone.contains(search, true) ||
                    it.address.contains(search, true) ||
                    it.notes.contains(search, true)
            }
            .sortedBy { it.name.lowercase(Locale.getDefault()) }
    }

    val settledCreditTxs = remember(transactions, search, showAllSettledHistory, periodStartMillis) {
        transactions.filter {
            (it.txType == TransactionType.CREDIT.name ||
                it.txType == TransactionType.CREDIT_ADVANCE.name ||
                it.txType == TransactionType.CREDIT_PAYMENT.name) && it.creditPaid
        }.filter {
            showAllSettledHistory ||
                it.updatedAtMillis >= periodStartMillis ||
                it.createdAtMillis >= periodStartMillis
        }.filter {
            search.isBlank() ||
                it.customerName.contains(search, true) ||
                it.customerDocId.contains(search, true) ||
                "#${it.controlNumber}${it.suffix}".contains(search, true) ||
                it.items.any { item -> item.description.contains(search, true) } ||
                it.payments.any { p -> p.reference.contains(search, true) || p.bank.contains(search, true) }
        }.sortedByDescending { maxOf(it.updatedAtMillis, it.createdAtMillis) }
    }

    val totalPendingUsd = remember(pendingCustomers, customerDebtMap) {
        roundUsd2(pendingCustomers.sumOf { customerDebtMap[it.id] ?: 0.0 })
    }

    Column(modifier = modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = selectedTab) {
            Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Pendientes (${pendingCustomers.size})") })
            Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Cancelados (${settledCreditTxs.size})") })
            Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Clientes ($activeCustomersCount)") })
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    label = { Text("Buscar cliente, factura, producto o referencia...") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (search.isNotBlank()) {
                            IconButton(onClick = { search = "" }) {
                                Icon(Icons.Filled.Clear, contentDescription = "Limpiar búsqueda")
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (selectedTab == 0) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text("CARTERA POR COBRAR", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                                    Text("Suma acumulada de facturas pendientes", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(fmtUsd(totalPendingUsd), fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                                    Text(fmtBs(roundBs(totalPendingUsd, bcvRate)), fontFamily = JetBrainsMonoFamily, fontSize = 13.sp)
                                }
                            }
                        }
                        FilledTonalButton(
                            onClick = { showManualCreditDialog = true },
                            modifier = Modifier.fillMaxWidth().testTag("add_manual_credit_button")
                        ) {
                            Icon(Icons.Outlined.PostAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Agregar Crédito Manual")
                        }
                    }
                }

                if (pendingCustomers.isEmpty()) {
                    item {
                        Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                            Text("No hay créditos pendientes.", modifier = Modifier.padding(16.dp))
                        }
                    }
                } else {
                    items(pendingCustomers, key = { it.id }) { cust ->
                        val custDebt = customerDebtMap[cust.id] ?: 0.0
                        val openCount = customerOpenInvoicesCountMap[cust.id] ?: 0
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier.fillMaxWidth().clickable { detailCustomer = cust }
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(cust.name, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "${cust.docId}${if (cust.phone.isNotBlank()) " • ${cust.phone}" else ""}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (openCount > 0) {
                                        Text(
                                            if (openCount == 1) "1 factura pendiente" else "$openCount facturas pendientes",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(fmtUsd(custDebt), fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.secondary, fontSize = 16.sp)
                                    Text(fmtBs(roundBs(custDebt, bcvRate)), fontFamily = JetBrainsMonoFamily, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            } else if (selectedTab == 1) {
                val df = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !showAllSettledHistory,
                            onClick = { showAllSettledHistory = false },
                            label = { Text("Período ($activePeriodText)", fontSize = 11.sp) }
                        )
                        FilterChip(
                            selected = showAllSettledHistory,
                            onClick = { showAllSettledHistory = true },
                            label = { Text("Histórico Completo", fontSize = 11.sp) }
                        )
                    }
                }
                if (settledCreditTxs.isEmpty()) {
                    item {
                        Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
                            Text("No hay créditos cancelados en el período seleccionado.", modifier = Modifier.padding(16.dp))
                        }
                    }
                } else {
                    items(settledCreditTxs, key = { it.id }) { tx ->
                        val isCollectionReceipt = tx.txType == TransactionType.CREDIT_PAYMENT.name
                        val (recUsd, recBsExact) = computeTransactionRealReceivedExact(tx)
                        val linkedPayments = remember(tx.id, transactions) {
                            if (isCollectionReceipt) emptyList()
                            else {
                                val docCode = "#${tx.controlNumber}${tx.suffix}"
                                transactions.filter { cand ->
                                    cand.txType == TransactionType.CREDIT_PAYMENT.name &&
                                        cand.customerId == tx.customerId &&
                                        (cand.sourceTxId == tx.id || cand.notes.contains(docCode))
                                }.sortedBy { it.createdAtMillis }
                            }
                        }

                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier.fillMaxWidth().clickable { receiptPreviewTx = tx }
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                "${tx.customerName.ifBlank { "Cliente" }} • #${tx.controlNumber}${tx.suffix}",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        Text(
                                            "${df.format(Date(tx.createdAtMillis))} • Vend: ${tx.employeeName}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            fmtUsd(tx.totalUsd),
                                            fontFamily = JetBrainsMonoFamily,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            fmtBs(tx.totalBs),
                                            fontFamily = JetBrainsMonoFamily,
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Badge(containerColor = MaterialTheme.colorScheme.primaryContainer) {
                                            Text(if (isCollectionReceipt) "Cobro / Abono" else "Cancelado", fontSize = 10.sp)
                                        }
                                    }
                                }

                                // Productos cubiertos
                                if (tx.items.isNotEmpty() || tx.advanceTotalBs > 0.0 || (tx.deliveryEnabled && tx.deliveryFeeUsd > 0.0)) {
                                    HorizontalDivider()
                                    Text(
                                        if (isCollectionReceipt) "Productos / Fracciones Cubiertas:" else "Productos:",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    tx.items.forEach { item ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                "• ${fmtQty(item.quantity, item.soldByWeight)} x ${item.description}",
                                                style = MaterialTheme.typography.bodySmall,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Text(
                                                fmtUsd(item.totalUsd),
                                                fontFamily = JetBrainsMonoFamily,
                                                fontSize = 11.sp
                                            )
                                        }
                                    }
                                    if (tx.deliveryEnabled && tx.deliveryFeeUsd > 0.0) {
                                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                            Text("• Delivery", style = MaterialTheme.typography.bodySmall)
                                            Text(fmtUsd(tx.deliveryFeeUsd), fontFamily = JetBrainsMonoFamily, fontSize = 11.sp)
                                        }
                                    }
                                    if (tx.advanceTotalBs > 0.0) {
                                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                            Text("• Avance de Efectivo (+10%)", style = MaterialTheme.typography.bodySmall)
                                            Text("${tx.advanceTotalBs.toLong()} Bs", fontFamily = JetBrainsMonoFamily, fontSize = 11.sp)
                                        }
                                    }
                                } else if (tx.notes.isNotBlank()) {
                                    Text(tx.notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }

                                // Detalle exacto del pago
                                HorizontalDivider()
                                if (tx.payments.isNotEmpty()) {
                                    Text(
                                        "Pago Recibido (${fmtUsd(recUsd)} / ${fmtBsExact(recBsExact)}):",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    tx.payments.forEach { p ->
                                        val mLabel = PaymentMethodType.fromRaw(p.method).label
                                        val bankTxt = if (p.bank.isNotBlank()) " • Banco: ${p.bank}" else ""
                                        val refTxt = if (p.reference.isNotBlank()) " • Ref: #${p.reference}" else ""
                                        Text(
                                            "• $mLabel$bankTxt • ${String.format(Locale.US, "%.2f", p.amountOriginal)} ${p.currency}$refTxt",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                                if (linkedPayments.isNotEmpty()) {
                                    Text(
                                        if (tx.payments.isEmpty()) "Liquidado mediante:" else "Abonos / Liquidación posterior:",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    linkedPayments.forEach { pc ->
                                        val paySummary = pc.payments.joinToString(" | ") { p ->
                                            val mLabel = PaymentMethodType.fromRaw(p.method).label
                                            val bk = if (p.bank.isNotBlank()) " (${p.bank})" else ""
                                            val rf = if (p.reference.isNotBlank()) " Ref:#${p.reference}" else ""
                                            "$mLabel$bk: ${String.format(Locale.US, "%.2f", p.amountOriginal)} ${p.currency}$rf"
                                        }
                                        Text(
                                            "• #${pc.controlNumber}${pc.suffix} (${df.format(Date(pc.createdAtMillis))}): ${paySummary.ifBlank { fmtUsd(pc.totalUsd) }}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                } else if (tx.payments.isEmpty() && tx.notes.isNotBlank()) {
                                    Text(
                                        tx.notes,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                if (tx.forgivenUsd > 0.005) {
                                    Text(
                                        "Condonación / Baja autorizada: -${fmtUsd(tx.forgivenUsd)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                                if (isCollectionReceipt && tx.notes.isNotBlank() && tx.items.isNotEmpty()) {
                                    Text(
                                        tx.notes,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = { customerEditorState = true to null },
                                modifier = Modifier.weight(1f).testTag("add_customer_button")
                            ) {
                                Icon(Icons.Filled.PersonAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Nuevo Cliente")
                            }
                            if (archivedCustomersCount > 0) {
                                FilterChip(
                                    selected = showArchivedCustomers,
                                    onClick = { showArchivedCustomers = !showArchivedCustomers },
                                    label = { Text("Archivados ($archivedCustomersCount)", fontSize = 11.sp) }
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                enabled = filteredCatalogCustomers.isNotEmpty(),
                                onClick = {
                                    val biz = business ?: return@OutlinedButton
                                    val file = ExcelHelper.exportCustomersXlsx(context, biz.name, bcvRate, filteredCatalogCustomers, transactions)
                                    ShareHelper.shareFile(
                                        context,
                                        file,
                                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                        "Clientes ${biz.name}"
                                    )
                                },
                                modifier = Modifier.weight(1f).testTag("export_customers_xlsx_button")
                            ) {
                                Icon(Icons.Outlined.TableChart, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Excel (.xlsx)", fontSize = 12.sp)
                            }
                            OutlinedButton(
                                enabled = filteredCatalogCustomers.isNotEmpty(),
                                onClick = {
                                    val biz = business ?: return@OutlinedButton
                                    val file = PdfGenerator.generateCustomersPdf(context, biz, bcvRate, filteredCatalogCustomers, transactions)
                                    ShareHelper.shareFile(context, file, "application/pdf", "Directorio Clientes ${biz.name}")
                                },
                                modifier = Modifier.weight(1f).testTag("export_customers_pdf_button")
                            ) {
                                Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("PDF Clientes", fontSize = 12.sp)
                            }
                        }
                    }
                }

                if (filteredCatalogCustomers.isEmpty()) {
                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "No hay clientes registrados con ese filtro.",
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                } else {
                    items(filteredCatalogCustomers, key = { it.id }) { cust ->
                        val custDebt = customerDebtMap[cust.id] ?: 0.0
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(cust.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                            if (!cust.active) {
                                                Badge(containerColor = MaterialTheme.colorScheme.errorContainer) {
                                                    Text("Archivado", fontSize = 9.sp, color = MaterialTheme.colorScheme.onErrorContainer)
                                                }
                                            }
                                        }
                                        Text(
                                            "${cust.docId}${if (cust.phone.isNotBlank()) " • ${cust.phone}" else ""}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (cust.address.isNotBlank()) {
                                            Text(cust.address, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        if (cust.notes.isNotBlank()) {
                                            Text("Nota: ${cust.notes}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                    if (custDebt > 0.005) {
                                        Badge(containerColor = MaterialTheme.colorScheme.secondaryContainer) {
                                            Text(
                                                "Deuda ${fmtUsd(custDebt)}",
                                                color = MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (!cust.active) {
                                        TextButton(onClick = { vm.restoreCustomer(cust) }) {
                                            Text("Restaurar")
                                        }
                                    } else {
                                        IconButton(onClick = { customerEditorState = true to cust }) {
                                            Icon(Icons.Outlined.Edit, contentDescription = "Editar cliente")
                                        }
                                        IconButton(onClick = { deleteCustomerTarget = cust }) {
                                            Icon(Icons.Outlined.Delete, contentDescription = "Eliminar cliente", tint = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    detailCustomer?.let { cust ->
        val liveCust = remember(cust, customers) {
            customers.firstOrNull { it.id == cust.id } ?: cust
        }
        val custPendingTxs = remember(transactions, liveCust.id) {
            customerOpenCreditTransactions(liveCust.id, transactions)
        }
        val effectiveDebtUsd = remember(liveCust, transactions) {
            effectiveCustomerPendingDebtUsd(liveCust, transactions)
        }
        val df = remember { SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()) }

        AlertDialog(
            onDismissRequest = { detailCustomer = null },
            title = { Text(liveCust.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text("CI/RIF: ${liveCust.docId} • Tel: ${liveCust.phone.ifBlank { "N/A" }}", style = MaterialTheme.typography.bodySmall)
                    if (liveCust.address.isNotBlank()) {
                        Text("Dirección: ${liveCust.address}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (liveCust.notes.isNotBlank()) {
                        Text("Notas: ${liveCust.notes}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Deuda Total Acumulada: ${fmtUsd(effectiveDebtUsd)}", fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold)
                            Text("Equivalente BCV: ${fmtBs(roundBs(effectiveDebtUsd, bcvRate))}", fontFamily = JetBrainsMonoFamily)
                            if (custPendingTxs.isNotEmpty()) {
                                Text(
                                    "${custPendingTxs.size} factura(s) pendiente(s)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        }
                    }
                    Text("Facturas y Productos Fiados:", style = MaterialTheme.typography.labelLarge)
                    if (custPendingTxs.isEmpty()) {
                        Text("Saldo consolidado manual.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        custPendingTxs.forEach { tx ->
                            val itemBalances = remember(tx.id, tx.creditRemainingUsd, tx.totalUsd) {
                                computeInvoiceItemBalances(tx)
                            }
                            val alreadyPaid = roundUsd2((tx.totalUsd - tx.creditRemainingUsd).coerceAtLeast(0.0))
                            Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                        Text("${df.format(Date(tx.createdAtMillis))} • #${tx.controlNumber}${tx.suffix}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                        Text("Resta: ${fmtUsd(tx.creditRemainingUsd)}", fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.secondary)
                                    }
                                    if (alreadyPaid > 0.005) {
                                        Text(
                                            "Original: ${fmtUsd(tx.totalUsd)} • Abonado: ${fmtUsd(alreadyPaid)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    if (isManualCreditTransaction(tx)) {
                                        val concept = tx.notes.substringBefore(" | [").trim().ifBlank { "Crédito manual / Saldo inicial" }
                                        Badge(containerColor = MaterialTheme.colorScheme.tertiaryContainer) {
                                            Text("Crédito Manual", fontSize = 10.sp)
                                        }
                                        Text(
                                            "Concepto: $concept",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    } else {
                                        itemBalances.forEach { bal ->
                                            val qtyTxt = fmtQty(bal.originalQty, bal.soldByWeight)
                                            when (bal.status) {
                                                LineCreditStatus.COVERED -> {
                                                    Text(
                                                        "✓ $qtyTxt ${bal.description} (${fmtUsd(bal.originalNetUsd)}) — Cubierto",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                                LineCreditStatus.PARTIAL -> {
                                                    val remQtyTxt = fmtQty(bal.remainingQty, bal.soldByWeight)
                                                    Text(
                                                        "◐ $qtyTxt ${bal.description} — Abonado ${fmtUsd(bal.coveredBeforeUsd)} | Pendiente $remQtyTxt (${fmtUsd(bal.remainingUsd)})",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.tertiary
                                                    )
                                                }
                                                LineCreditStatus.PENDING -> {
                                                    Text(
                                                        "• $qtyTxt ${bal.description} (${fmtUsd(bal.remainingUsd)})",
                                                        style = MaterialTheme.typography.bodySmall
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        TextButton(
                                            enabled = !isProcessing,
                                            onClick = {
                                                pendingDeleteConfirm = CreditDeletionRequest.SingleInvoice(liveCust, tx)
                                            },
                                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                            modifier = Modifier.testTag("delete_credit_tx_${tx.controlNumber}")
                                        ) {
                                            Icon(Icons.Outlined.DeleteForever, contentDescription = "Eliminar crédito #${tx.controlNumber}${tx.suffix}", modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Eliminar", fontSize = 11.sp)
                                        }
                                        if (custPendingTxs.size > 1) {
                                            TextButton(
                                                onClick = {
                                                    detailCustomer = null
                                                    onNavigateToPosCollect(liveCust, tx.id)
                                                },
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                            ) {
                                                Icon(Icons.Filled.PointOfSale, contentDescription = null, modifier = Modifier.size(14.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Cobrar esta factura", fontSize = 11.sp)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        onClick = {
                            detailCustomer = null
                            onNavigateToPosCollect(liveCust, null)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.PointOfSale, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (custPendingTxs.size > 1) "Cobrar / Abonar Deuda Total"
                            else "Llevar a Caja para Cobrar/Abonar"
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            val biz = business ?: return@OutlinedButton
                            val msg = ShareHelper.buildCustomerAccountStatement(biz, liveCust, bcvRate, custPendingTxs)
                            if (ShareHelper.hasValidWhatsAppPhone(liveCust.phone)) {
                                ShareHelper.shareWhatsAppText(context, msg, liveCust.phone)
                            } else {
                                whatsappStatementPromptCustomer = liveCust to msg
                            }
                        },
                        modifier = Modifier.fillMaxWidth().testTag("send_statement_whatsapp_button")
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Enviar Estado de Cuenta WhatsApp")
                    }
                    OutlinedButton(
                        onClick = {
                            detailCustomer = null
                            customerEditorState = true to liveCust
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Editar Datos del Cliente")
                    }
                    if (effectiveDebtUsd > 0.005 || custPendingTxs.isNotEmpty()) {
                        OutlinedButton(
                            enabled = !isProcessing,
                            onClick = {
                                pendingDeleteConfirm = CreditDeletionRequest.AllCustomerDebt(
                                    customer = liveCust,
                                    openCount = custPendingTxs.size,
                                    totalDebtUsd = effectiveDebtUsd
                                )
                            },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.fillMaxWidth().testTag("delete_all_customer_debt_button")
                        ) {
                            Icon(Icons.Outlined.DeleteSweep, contentDescription = "Eliminar toda la deuda pendiente", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Eliminar Toda la Deuda Pendiente")
                        }
                    }
                }
            },
            dismissButton = { TextButton(onClick = { detailCustomer = null }) { Text("Cerrar") } }
        )
    }

    pendingDeleteConfirm?.let { req ->
        val titleText = when (req) {
            is CreditDeletionRequest.SingleInvoice ->
                "Eliminar Crédito #${req.tx.controlNumber}${req.tx.suffix}"
            is CreditDeletionRequest.AllCustomerDebt ->
                "Eliminar Toda la Deuda Pendiente"
        }
        val bodyText = when (req) {
            is CreditDeletionRequest.SingleInvoice ->
                "¿Deseas eliminar el registro #${req.tx.controlNumber}${req.tx.suffix} (${fmtUsd(req.tx.creditRemainingUsd)}) de ${req.customer.name}?\n\nEsta acción eliminará el crédito y sus movimientos vinculados de forma limpia, sin registrar pagos ni abonos y sin dejar rastro en cierres diarios ni reportes de ventas."
            is CreditDeletionRequest.AllCustomerDebt ->
                "¿Deseas eliminar toda la deuda pendiente de ${req.customer.name} (${fmtUsd(req.totalDebtUsd)}${if (req.openCount > 0) " en ${req.openCount} factura(s)/crédito(s)" else ""})?\n\nEsta acción eliminará la cuenta pendiente y sus movimientos vinculados de forma limpia, sin registrar pagos ni abonos y sin dejar rastro en cierres diarios ni reportes de ventas."
        }
        AlertDialog(
            onDismissRequest = { pendingDeleteConfirm = null },
            icon = { Icon(Icons.Outlined.DeleteForever, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text(titleText) },
            text = { Text(bodyText) },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeletePinAuth = req
                        pendingDeleteConfirm = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_clean_credit_delete_button")
                ) {
                    Text("Continuar (PIN Admin)")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteConfirm = null }) {
                    Text("Cancelar")
                }
            }
        )
    }

    pendingDeletePinAuth?.let { req ->
        val actionLabel = when (req) {
            is CreditDeletionRequest.SingleInvoice ->
                "Autorizar eliminación limpia del crédito #${req.tx.controlNumber}${req.tx.suffix} (${req.customer.name})"
            is CreditDeletionRequest.AllCustomerDebt ->
                "Autorizar eliminación limpia de toda la deuda de ${req.customer.name}"
        }
        AdminPinDialog(
            actionTitle = actionLabel,
            verifyPin = { pin -> vm.verifyAdminPin(pin.trim()) },
            onDismiss = { pendingDeletePinAuth = null },
            onAuthorized = {},
            onAuthorizedPin = { validPin ->
                when (req) {
                    is CreditDeletionRequest.SingleInvoice -> {
                        val remainingOpenCount = customerOpenCreditTransactions(req.customer.id, transactions)
                            .count { it.id != req.tx.id }
                        vm.deleteSpecificCreditWithoutTrace(req.customer, req.tx, validPin) { success ->
                            if (success && remainingOpenCount == 0) {
                                detailCustomer = null
                            }
                        }
                    }
                    is CreditDeletionRequest.AllCustomerDebt -> {
                        vm.deleteAllCustomerPendingCreditsWithoutTrace(req.customer, validPin) { success ->
                            if (success) {
                                detailCustomer = null
                            }
                        }
                    }
                }
                pendingDeletePinAuth = null
            }
        )
    }

    receiptPreviewTx?.let { tx ->
        business?.let { biz ->
            val linkedCust = remember(tx.customerId, customers) {
                if (tx.customerId.isNotBlank()) customers.firstOrNull { it.id == tx.customerId } else null
            }
            ReceiptPreviewDialog(
                business = biz,
                tx = tx,
                onDismiss = { receiptPreviewTx = null },
                customerPhone = linkedCust?.phone,
                canSaveCustomerPhone = linkedCust != null,
                onSaveCustomerPhone = { newPhone ->
                    linkedCust?.let { vm.updateCustomerPhone(it.id, newPhone) }
                }
            )
        }
    }

    whatsappStatementPromptCustomer?.let { (cust, msg) ->
        WhatsAppPhonePromptDialog(
            customerName = cust.name,
            initialPhone = cust.phone,
            canSaveToCustomer = true,
            onDismiss = { whatsappStatementPromptCustomer = null },
            onSendWithPhone = { enteredPhone, saveToCustomer ->
                whatsappStatementPromptCustomer = null
                if (saveToCustomer) {
                    vm.updateCustomerPhone(cust.id, enteredPhone)
                    detailCustomer = detailCustomer?.takeIf { it.id == cust.id }?.copy(phone = enteredPhone.trim())
                }
                ShareHelper.shareWhatsAppText(context, msg, enteredPhone)
            },
            onShareWithoutPhone = {
                whatsappStatementPromptCustomer = null
                ShareHelper.shareWhatsAppText(context, msg, null)
            }
        )
    }

    if (showManualCreditDialog) {
        ManualCreditDialog(
            customers = customers,
            bcvRate = bcvRate,
            isSaving = isProcessing,
            onDismiss = { if (!isProcessing) showManualCreditDialog = false },
            onSave = { existingId, newName, newDoc, newPhone, amountUsd, concept ->
                vm.registerManualCredit(
                    existingCustomerId = existingId,
                    newCustomerName = newName,
                    newCustomerDocId = newDoc,
                    newCustomerPhone = newPhone,
                    amountUsd = amountUsd,
                    concept = concept
                ) {
                    showManualCreditDialog = false
                }
            }
        )
    }

    if (customerEditorState.first) {
        val editing = customerEditorState.second
        CustomerEditorDialog(
            existing = editing,
            customers = customers,
            confirmLabel = "Guardar",
            onDismiss = { customerEditorState = false to null },
            onSelectExisting = { existingCustomer ->
                customerEditorState = false to null
                selectedTab = 2
                search = existingCustomer.name
                vm.notifyMessage("Cliente ya registrado: ${existingCustomer.name}")
            },
            onSave = { docId, custName, custPhone, custAddr, custNotes ->
                vm.createOrUpdateCustomer(editing?.id, docId, custName, custPhone, custAddr, selectInPos = false, notes = custNotes)
                customerEditorState = false to null
            },
            onNotify = { msg -> vm.notifyMessage(msg) }
        )
    }

    deleteCustomerTarget?.let { cust ->
        val effectiveDebt = customerDebtMap[cust.id] ?: 0.0
        val hasDebt = effectiveDebt > 0.005
        val hasHistory = transactions.any { it.customerId == cust.id }
        AlertDialog(
            onDismissRequest = { deleteCustomerTarget = null },
            title = {
                Text(
                    when {
                        hasDebt -> "Cliente con Deuda Pendiente"
                        hasHistory -> "Archivar Cliente"
                        else -> "Eliminar Cliente"
                    }
                )
            },
            text = {
                Text(
                    when {
                        hasDebt ->
                            "${cust.name} tiene una deuda pendiente de ${fmtUsd(effectiveDebt)}. Cobra o liquida su saldo antes de eliminar o archivar."
                        hasHistory ->
                            "${cust.name} tiene operaciones registradas en el historial. Al archivarlo dejará de aparecer en búsquedas activas sin perder sus facturas."
                        else ->
                            "¿Deseas eliminar permanentemente a ${cust.name}? No tiene operaciones registradas."
                    }
                )
            },
            confirmButton = {
                if (hasDebt) {
                    Button(onClick = { deleteCustomerTarget = null }) { Text("Entendido") }
                } else {
                    Button(
                        onClick = {
                            vm.deleteOrArchiveCustomer(cust)
                            deleteCustomerTarget = null
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) { Text(if (hasHistory) "Archivar" else "Eliminar") }
                }
            },
            dismissButton = {
                if (!hasDebt) {
                    TextButton(onClick = { deleteCustomerTarget = null }) { Text("Cancelar") }
                }
            }
        )
    }
}

private sealed interface CreditDeletionRequest {
    val customer: CustomerEntity
    data class SingleInvoice(
        override val customer: CustomerEntity,
        val tx: PosTransactionEntity
    ) : CreditDeletionRequest
    data class AllCustomerDebt(
        override val customer: CustomerEntity,
        val openCount: Int,
        val totalDebtUsd: Double
    ) : CreditDeletionRequest
}

@Composable
private fun ManualCreditDialog(
    customers: List<CustomerEntity>,
    bcvRate: Double,
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onSave: (
        existingCustomerId: String?,
        newCustomerName: String,
        newCustomerDocId: String,
        newCustomerPhone: String,
        amountUsd: Double,
        concept: String
    ) -> Unit
) {
    var customerQuery by remember { mutableStateOf("") }
    var selectedCustomer by remember { mutableStateOf<CustomerEntity?>(null) }
    var newDocId by remember { mutableStateOf("") }
    var newPhone by remember { mutableStateOf("") }
    var amountInput by remember { mutableStateOf("") }
    var conceptInput by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val matchingCustomers = remember(customerQuery, customers) {
        val active = customers.filter { it.active }
        val q = customerQuery.trim()
        if (q.isBlank()) {
            active.sortedBy { it.name.lowercase(Locale.getDefault()) }.take(5)
        } else {
            active.filter {
                it.name.contains(q, ignoreCase = true) ||
                    it.docId.contains(q, ignoreCase = true) ||
                    it.phone.contains(q, ignoreCase = true)
            }.take(6)
        }
    }
    val parsedAmount = amountInput.replace(",", ".").toDoubleOrNull() ?: 0.0

    ChemaModalDialog(
        onDismissRequest = onDismiss,
        fillMaxHeight = true
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Agregar Crédito Manual",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Saldos iniciales o deudas de sistemas anteriores • Sin carrito de productos",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = "Cerrar")
                }
            }
            Spacer(Modifier.height(8.dp))

            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("1. Cliente", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)

                if (selectedCustomer != null) {
                    val sel = selectedCustomer!!
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(sel.name, fontWeight = FontWeight.Bold)
                                Text(
                                    "Cliente registrado • ${sel.docId}${if (sel.phone.isNotBlank()) " • ${sel.phone}" else ""}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                            TextButton(onClick = {
                                selectedCustomer = null
                                customerQuery = ""
                            }) { Text("Cambiar") }
                        }
                    }
                } else {
                    OutlinedTextField(
                        value = customerQuery,
                        onValueChange = { customerQuery = it; errorMsg = null },
                        label = { Text("Buscar cliente o escribir nombre nuevo *") },
                        placeholder = { Text("Ej. María Pérez") },
                        leadingIcon = { Icon(Icons.Filled.PersonSearch, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("manual_credit_customer_input")
                    )

                    if (matchingCustomers.isNotEmpty()) {
                        Text("Clientes registrados coincidentes (toca para seleccionar):", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            matchingCustomers.forEach { cust ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            selectedCustomer = cust
                                            customerQuery = cust.name
                                            errorMsg = null
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(cust.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                            Text(
                                                "${cust.docId}${if (cust.phone.isNotBlank()) " • ${cust.phone}" else ""}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Icon(Icons.Filled.CheckCircleOutline, contentDescription = "Seleccionar cliente", tint = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }
                    }

                    if (customerQuery.isNotBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    "Si '${customerQuery.trim()}' es un cliente nuevo, se guardará automáticamente en tu listado general de clientes:",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = newDocId,
                                        onValueChange = { newDocId = it },
                                        label = { Text("Cédula / RIF (opcional)") },
                                        placeholder = { Text("Ej. V-12345678") },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedTextField(
                                        value = newPhone,
                                        onValueChange = { newPhone = it },
                                        label = { Text("Teléfono (opcional)") },
                                        placeholder = { Text("0414-1234567") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }

                Text("2. Monto y Concepto", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)

                OutlinedTextField(
                    value = amountInput,
                    onValueChange = { amountInput = it; errorMsg = null },
                    label = { Text("Monto de la deuda en USD ($) *") },
                    placeholder = { Text("Ej. 25.00") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("manual_credit_amount_input")
                )

                if (parsedAmount > 0.005) {
                    Text(
                        "Equivalente BCV: ${fmtBs(roundBs(parsedAmount, bcvRate))}",
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                OutlinedTextField(
                    value = conceptInput,
                    onValueChange = { conceptInput = it },
                    label = { Text("Descripción / Concepto (opcional)") },
                    placeholder = { Text("Ej. Cuenta vieja de sistema pasado") },
                    singleLine = false,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth().testTag("manual_credit_concept_input")
                )

                errorMsg?.let { err ->
                    Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)
            ) {
                TextButton(enabled = !isSaving, onClick = onDismiss) { Text("Cancelar") }
                Button(
                    enabled = !isSaving,
                    onClick = {
                        when {
                            selectedCustomer == null && customerQuery.isBlank() -> {
                                errorMsg = "Selecciona un cliente o escribe el nombre del cliente nuevo."
                            }
                            parsedAmount <= 0.005 -> {
                                errorMsg = "Ingresa un monto válido en USD mayor a 0."
                            }
                            else -> {
                                onSave(
                                    selectedCustomer?.id,
                                    customerQuery.trim(),
                                    newDocId.trim(),
                                    newPhone.trim(),
                                    roundUsd2(parsedAmount),
                                    conceptInput.trim()
                                )
                            }
                        }
                    },
                    modifier = Modifier.testTag("save_manual_credit_button")
                ) {
                    if (isSaving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Guardando...")
                    } else {
                        Text("Guardar Crédito")
                    }
                }
            }
        }
    }
}
