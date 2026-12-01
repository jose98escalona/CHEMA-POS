package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.example.data.model.*
import com.example.ui.components.AttachmentPreviewDialog
import com.example.ui.components.BarcodeScannerDialog
import com.example.ui.components.ChemaModalDialog
import com.example.ui.components.fmtBs
import com.example.ui.components.fmtQty
import com.example.ui.components.fmtUsd
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.util.ExcelHelper
import com.example.util.OcrHelper
import com.example.util.PayableAlertSummary
import com.example.util.PayableReminderHelper
import com.example.util.PdfGenerator
import com.example.util.ShareHelper
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

private enum class SupplierFilterMode(val label: String) {
    CURRENT_PERIOD("Período Actual"),
    MONTH("Por Mes"),
    ALL("Histórico")
}

@Composable
fun SupplierInvoicesTab(
    business: BusinessProfileEntity?,
    invoices: List<SupplierInvoiceEntity>,
    bcvRate: Double,
    effectiveRemaining: (SupplierInvoiceEntity) -> Double,
    onNewInvoice: () -> Unit,
    onPayInvoice: (SupplierInvoiceEntity) -> Unit
) {
    val df = remember { SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()) }
    val dtf = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }

    val purchaseInvoices = remember(invoices) {
        invoices.filter { isRealMerchandisePurchase(it) }
    }
    var filterMode by remember { mutableStateOf(SupplierFilterMode.CURRENT_PERIOD) }
    val periodStartMillis = remember(business?.activePeriodStartMillis) { effectivePeriodStartMillis(business) }
    val activePeriodText = remember(business?.activePeriodStartMillis, business?.activePeriodLabel) {
        effectivePeriodLabel(business)
    }
    val availableMonths = remember(purchaseInvoices) {
        val currentKey = monthKeyFromMillis(System.currentTimeMillis())
        (purchaseInvoices.map { monthKeyFromMillis(it.invoiceDateMillis) } + currentKey)
            .distinct()
            .sortedDescending()
    }
    var selectedMonthKey by remember(availableMonths) {
        mutableStateOf(availableMonths.firstOrNull() ?: monthKeyFromMillis(System.currentTimeMillis()))
    }

    val displayedInvoices = remember(purchaseInvoices, filterMode, periodStartMillis, selectedMonthKey) {
        when (filterMode) {
            SupplierFilterMode.CURRENT_PERIOD -> purchaseInvoices.filter { it.invoiceDateMillis >= periodStartMillis }
            SupplierFilterMode.MONTH -> {
                val (mStart, mEndEx) = monthRangeMillis(selectedMonthKey)
                purchaseInvoices.filter { it.invoiceDateMillis in mStart until mEndEx }
            }
            SupplierFilterMode.ALL -> purchaseInvoices
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onNewInvoice,
                    modifier = Modifier.fillMaxWidth().testTag("new_supplier_invoice_button")
                ) {
                    Icon(Icons.Filled.AddShoppingCart, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Registrar Compra / Factura Proveedor")
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(SupplierFilterMode.entries) { mode ->
                        FilterChip(
                            selected = filterMode == mode,
                            onClick = { filterMode = mode },
                            label = {
                                val lbl = if (mode == SupplierFilterMode.CURRENT_PERIOD) "Período: $activePeriodText" else mode.label
                                Text(lbl, fontSize = 11.sp)
                            }
                        )
                    }
                }
                if (filterMode == SupplierFilterMode.MONTH) {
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
            }
        }
        if (displayedInvoices.isEmpty()) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        if (purchaseInvoices.isEmpty()) "Sin compras a proveedores registradas."
                        else "Sin compras en este período/mes. Cambia el filtro a 'Por Mes' o 'Histórico' para consultar fechas anteriores.",
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        } else {
            items(displayedInvoices, key = { it.id }) { inv ->
                val remUsd = effectiveRemaining(inv)
                val isPaid = inv.paid || remUsd <= 0.005
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Text(
                                "${inv.supplierName} • #${inv.invoiceNumber}",
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Badge(
                                containerColor = if (isPaid) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.secondaryContainer
                            ) {
                                Text(
                                    when {
                                        isPaid -> "Pagada"
                                        inv.paidUsd > 0.005 -> "Abono parcial"
                                        else -> "Crédito ${inv.creditDays}d"
                                    }
                                )
                            }
                        }
                        Text(
                            "Compra: ${df.format(Date(inv.invoiceDateMillis))} • Reg: ${dtf.format(Date(inv.createdAtMillis))} • ${inv.items.size} ítem(s)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Column {
                                Text(
                                    "Total: ${fmtUsd(inv.totalUsd)} (${fmtBs(roundBs(inv.totalUsd, bcvRate))})",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold
                                )
                                if (!isPaid) {
                                    Text(
                                        "Pendiente: ${fmtUsd(remUsd)}",
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                            if (!isPaid) {
                                FilledTonalButton(onClick = { onPayInvoice(inv) }) {
                                    Text("Pagar / Abonar", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AccountsPayableTab(
    business: BusinessProfileEntity?,
    invoices: List<SupplierInvoiceEntity>,
    supplierPayments: List<SupplierPaymentEntity>,
    bcvRate: Double,
    alertWindowDays: Long,
    alertSummary: PayableAlertSummary,
    effectiveRemaining: (SupplierInvoiceEntity) -> Double,
    onNewManualPayable: () -> Unit,
    onPayInvoices: (List<SupplierInvoiceEntity>) -> Unit,
    onOpenReceipt: (SupplierPaymentEntity) -> Unit,
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current
    val df = remember { SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()) }
    val dtf = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }

    var subView by remember { mutableIntStateOf(0) } // 0 = Pendientes, 1 = Pagos Realizados
    var paymentsShowAllHistory by remember { mutableStateOf(false) }
    var filterQuery by remember { mutableStateOf("") }
    var selectedSupplierFilter by remember { mutableStateOf("") }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var previewInvoiceAttachment by remember { mutableStateOf<SupplierInvoiceEntity?>(null) }
    val periodStartMillis = remember(business?.activePeriodStartMillis) { effectivePeriodStartMillis(business) }

    val openInvoices = remember(invoices) {
        invoices.filter { effectiveRemaining(it) > 0.005 }
            .sortedWith(
                compareBy<SupplierInvoiceEntity> { if (it.dueDateMillis > 0L) it.dueDateMillis else Long.MAX_VALUE }
                    .thenBy { it.invoiceDateMillis }
            )
    }

    LaunchedEffect(openInvoices) {
        val openSet = openInvoices.map { it.id }.toSet()
        selectedIds = selectedIds.intersect(openSet)
    }

    val openSuppliers = remember(openInvoices) {
        openInvoices.map { it.supplierName.trim() }.filter { it.isNotBlank() }.distinct().sorted()
    }

    val filteredOpenInvoices = remember(openInvoices, filterQuery, selectedSupplierFilter) {
        val q = filterQuery.trim()
        openInvoices.filter { inv ->
            val matchSupplierChip = selectedSupplierFilter.isBlank() ||
                inv.supplierName.equals(selectedSupplierFilter, ignoreCase = true)
            val matchText = q.isBlank() ||
                inv.supplierName.contains(q, ignoreCase = true) ||
                inv.invoiceNumber.contains(q, ignoreCase = true)
            matchSupplierChip && matchText
        }
    }

    val filteredPayments = remember(supplierPayments, filterQuery, selectedSupplierFilter, paymentsShowAllHistory, periodStartMillis) {
        val q = filterQuery.trim()
        supplierPayments.filter { p ->
            val matchPeriod = paymentsShowAllHistory || p.paymentDateMillis >= periodStartMillis
            val matchSupplierChip = selectedSupplierFilter.isBlank() ||
                p.supplierName.equals(selectedSupplierFilter, ignoreCase = true)
            val matchText = q.isBlank() ||
                p.supplierName.contains(q, ignoreCase = true) ||
                p.reference.contains(q, ignoreCase = true) ||
                p.allocations.any { it.invoiceNumber.contains(q, ignoreCase = true) }
            matchPeriod && matchSupplierChip && matchText
        }
    }

    val selectedInvoices = remember(openInvoices, selectedIds) {
        openInvoices.filter { it.id in selectedIds }
    }
    val selectedTotalUsd = remember(selectedInvoices) {
        selectedInvoices.sumOf { effectiveRemaining(it) }
    }
    val totalOpenUsd = remember(openInvoices) {
        openInvoices.sumOf { effectiveRemaining(it) }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = subView == 0,
                onClick = { subView = 0 },
                label = { Text("Pendientes (${openInvoices.size})") },
                leadingIcon = { Icon(Icons.AutoMirrored.Outlined.ReceiptLong, contentDescription = null, modifier = Modifier.size(16.dp)) },
                modifier = Modifier.testTag("ap_pending_tab")
            )
            FilterChip(
                selected = subView == 1,
                onClick = { subView = 1 },
                label = { Text("Pagos Realizados (${filteredPayments.size})") },
                leadingIcon = { Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp)) },
                modifier = Modifier.testTag("ap_payments_tab")
            )
        }
        if (subView == 1) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = !paymentsShowAllHistory,
                    onClick = { paymentsShowAllHistory = false },
                    label = { Text("Período Actual", fontSize = 11.sp) }
                )
                FilterChip(
                    selected = paymentsShowAllHistory,
                    onClick = { paymentsShowAllHistory = true },
                    label = { Text("Histórico Completo", fontSize = 11.sp) }
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                OutlinedTextField(
                    value = filterQuery,
                    onValueChange = { filterQuery = it },
                    label = { Text(if (subView == 0) "Filtrar por proveedor, beneficiario o #..." else "Buscar pago, beneficiario, ref o #...") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (filterQuery.isNotBlank()) {
                            IconButton(onClick = { filterQuery = "" }) {
                                Icon(Icons.Filled.Clear, contentDescription = "Limpiar filtro")
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (openSuppliers.isNotEmpty() && subView == 0) {
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            FilterChip(
                                selected = selectedSupplierFilter.isBlank(),
                                onClick = { selectedSupplierFilter = "" },
                                label = { Text("Todos") }
                            )
                        }
                        items(openSuppliers) { sup ->
                            FilterChip(
                                selected = selectedSupplierFilter.equals(sup, ignoreCase = true),
                                onClick = {
                                    selectedSupplierFilter = if (selectedSupplierFilter.equals(sup, true)) "" else sup
                                },
                                label = { Text(sup) }
                            )
                        }
                    }
                }
            }

            if (subView == 0) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = onNewManualPayable,
                            modifier = Modifier.fillMaxWidth().testTag("open_manual_payable_button")
                        ) {
                            Icon(Icons.Outlined.PostAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Registrar Cuenta / Obligación Manual (Sin Inventario)")
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                enabled = filteredOpenInvoices.isNotEmpty(),
                                onClick = {
                                    val biz = business ?: return@OutlinedButton
                                    val file = ExcelHelper.exportPayablesXlsx(context, biz.name, bcvRate, filteredOpenInvoices, effectiveRemaining)
                                    ShareHelper.shareFile(
                                        context,
                                        file,
                                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                        "Cuentas por Pagar Excel"
                                    )
                                },
                                modifier = Modifier.weight(1f).testTag("export_payables_xlsx_button")
                            ) {
                                Icon(Icons.Outlined.TableChart, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Excel (.xlsx)", fontSize = 12.sp)
                            }
                            OutlinedButton(
                                enabled = filteredOpenInvoices.isNotEmpty(),
                                onClick = {
                                    val biz = business ?: return@OutlinedButton
                                    val file = PdfGenerator.generatePayablesPdf(context, biz, bcvRate, filteredOpenInvoices, effectiveRemaining)
                                    ShareHelper.shareFile(context, file, "application/pdf", "Cuentas por Pagar PDF")
                                },
                                modifier = Modifier.weight(1f).testTag("export_payables_pdf_button")
                            ) {
                                Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("PDF Por Pagar", fontSize = 12.sp)
                            }
                        }
                    }
                }

                if (alertSummary.hasAlerts) {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Filled.NotificationsActive,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        buildString {
                                            if (alertSummary.overdueItems.isNotEmpty()) {
                                                append("${alertSummary.overdueItems.size} vencida(s)")
                                            }
                                            if (alertSummary.overdueItems.isNotEmpty() && alertSummary.dueSoonItems.isNotEmpty()) {
                                                append(" • ")
                                            }
                                            if (alertSummary.dueSoonItems.isNotEmpty()) {
                                                append("${alertSummary.dueSoonItems.size} por vencer (≤${alertWindowDays}d)")
                                            }
                                        },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                    Text(
                                        "Total en alerta: ${fmtUsd(alertSummary.totalAlertUsd)} (${fmtBs(roundBs(alertSummary.totalAlertUsd, bcvRate))})",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = JetBrainsMonoFamily,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("Total Cuentas por Pagar", style = MaterialTheme.typography.labelMedium)
                                Text(
                                    "${openInvoices.size} factura(s) abierta(s)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    fmtUsd(totalOpenUsd),
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp
                                )
                                Text(
                                    fmtBs(roundBs(totalOpenUsd, bcvRate)),
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }
                }

                if (selectedInvoices.isNotEmpty()) {
                    item {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            "Pago Consolidado • ${selectedInvoices.first().supplierName}",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            "${selectedInvoices.size} factura(s): ${selectedInvoices.joinToString { "#${it.invoiceNumber}" }}",
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    TextButton(onClick = { selectedIds = emptySet() }) {
                                        Text("Limpiar")
                                    }
                                }
                                Button(
                                    onClick = { onPayInvoices(selectedInvoices) },
                                    modifier = Modifier.fillMaxWidth().testTag("consolidate_pay_button")
                                ) {
                                    Icon(Icons.Filled.Payments, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Pagar / Abonar (${fmtUsd(selectedTotalUsd)})")
                                }
                            }
                        }
                    }
                }

                if (filteredOpenInvoices.isEmpty()) {
                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "No tienes facturas pendientes que coincidan con el filtro.",
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                } else {
                    items(filteredOpenInvoices, key = { it.id }) { inv ->
                        val now = System.currentTimeMillis()
                        val daysLeft = if (inv.dueDateMillis > 0L) PayableReminderHelper.calendarDaysUntilDue(inv.dueDateMillis, now) else 999L
                        val isUrgent = inv.dueDateMillis > 0L && daysLeft <= alertWindowDays
                        val remUsd = effectiveRemaining(inv)
                        val earlyLimitMillis = inv.invoiceDateMillis + inv.earlyDiscountDays * 86_400_000L
                        val hasEarlyDiscount = inv.earlyDiscountPercent > 0.0 && (inv.earlyDiscountDays <= 0L || now <= earlyLimitMillis)
                        val discountedUsd = roundUsd2(remUsd * (1.0 - inv.earlyDiscountPercent / 100.0))
                        val isChecked = inv.id in selectedIds
                        val hasAttachment = inv.attachmentPath.isNotBlank()

                        fun toggleSelect() {
                            if (isChecked) {
                                selectedIds = selectedIds - inv.id
                            } else {
                                val currentSup = selectedInvoices.firstOrNull()?.supplierName
                                if (currentSup != null && !currentSup.equals(inv.supplierName, ignoreCase = true)) {
                                    selectedIds = setOf(inv.id)
                                    onNotify("Selección cambiada a ${inv.supplierName} (solo mismo titular/acreedor)")
                                } else {
                                    selectedIds = selectedIds + inv.id
                                }
                            }
                        }

                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = when {
                                    isChecked -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                                    isUrgent -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.3f)
                                    else -> MaterialTheme.colorScheme.surface
                                }
                            ),
                            modifier = Modifier.fillMaxWidth().clickable { toggleSelect() }
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Checkbox(
                                            checked = isChecked,
                                            onCheckedChange = { toggleSelect() }
                                        )
                                        Column {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    "${inv.supplierName} (#${inv.invoiceNumber})",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false)
                                                )
                                                val pCat = PayableCategory.fromRaw(inv.payableCategory)
                                                val pRec = PayableRecurrence.fromRaw(inv.recurrence)
                                                if (pCat != PayableCategory.SUPPLIER) {
                                                    Badge(containerColor = MaterialTheme.colorScheme.secondaryContainer) {
                                                        Text(pCat.label, fontSize = 9.sp, color = MaterialTheme.colorScheme.onSecondaryContainer)
                                                    }
                                                } else if (inv.manualPayable) {
                                                    Badge(containerColor = MaterialTheme.colorScheme.tertiaryContainer) {
                                                        Text("Manual", fontSize = 9.sp, color = MaterialTheme.colorScheme.onTertiaryContainer)
                                                    }
                                                }
                                                if (pRec != PayableRecurrence.ONE_TIME) {
                                                    Badge(containerColor = MaterialTheme.colorScheme.primaryContainer) {
                                                        Text(pRec.label, fontSize = 9.sp, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                                    }
                                                }
                                            }
                                            Text(
                                                (if (inv.manualPayable) "Origen: " else "Compra: ") +
                                                    df.format(Date(inv.invoiceDateMillis)) +
                                                    (if (inv.dueDateMillis > 0L) " • Vence: ${df.format(Date(inv.dueDateMillis))}" else "") +
                                                    " • Reg: ${df.format(Date(inv.createdAtMillis))}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    if (inv.dueDateMillis > 0L) {
                                        Badge(
                                            containerColor = when {
                                                daysLeft < 0L -> MaterialTheme.colorScheme.error
                                                isUrgent -> MaterialTheme.colorScheme.tertiary
                                                else -> MaterialTheme.colorScheme.secondaryContainer
                                            }
                                        ) {
                                            Text(
                                                when {
                                                    daysLeft < 0L -> "Vencida (${-daysLeft}d)"
                                                    daysLeft == 0L -> "Vence HOY"
                                                    else -> "En ${daysLeft}d"
                                                },
                                                color = if (daysLeft < 0L) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onSecondaryContainer
                                            )
                                        }
                                    }
                                }

                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                    Text(
                                        "Total: ${fmtUsd(inv.totalUsd)} | Abonado: ${fmtUsd(inv.paidUsd)}",
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        "Saldo: ${fmtUsd(remUsd)} (${fmtBs(roundBs(remUsd, bcvRate))})",
                                        fontFamily = JetBrainsMonoFamily,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }

                                if (inv.notes.isNotBlank()) {
                                    Text(
                                        "Nota: ${inv.notes}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                if (inv.earlyDiscountPercent > 0.0) {
                                    Text(
                                        "Pronto pago (${inv.earlyDiscountDays}d, -${inv.earlyDiscountPercent}%): ${fmtUsd(discountedUsd)} ${if (hasEarlyDiscount) "(Vigente)" else "(Expirado)"}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (hasAttachment) {
                                        OutlinedButton(
                                            onClick = { previewInvoiceAttachment = inv },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                        ) {
                                            Icon(
                                                if (inv.attachmentMimeType.contains("pdf", true) || inv.attachmentPath.endsWith(".pdf", true))
                                                    Icons.Outlined.PictureAsPdf else Icons.Outlined.Image,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(Modifier.width(4.dp))
                                            Text("Comprobante", fontSize = 12.sp)
                                        }
                                    }
                                    FilledTonalButton(
                                        onClick = { onPayInvoices(listOf(inv)) },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Outlined.Payment, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Pagar / Abonar")
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                if (filteredPayments.isEmpty()) {
                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "Aún no hay pagos registrados.",
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                } else {
                    items(filteredPayments, key = { it.id }) { pay ->
                        val payCategory = remember(pay, invoices) {
                            resolvePaymentPayableCategory(pay, invoices)
                        }
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier.fillMaxWidth().clickable { onOpenReceipt(pay) }
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            pay.supplierName,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (payCategory != PayableCategory.SUPPLIER) {
                                            Badge(containerColor = MaterialTheme.colorScheme.secondaryContainer) {
                                                Text(
                                                    payCategory.label,
                                                    fontSize = 9.sp,
                                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        "${fmtUsd(pay.totalPaidUsd)} (${fmtBs(pay.totalPaidBs)})",
                                        fontFamily = JetBrainsMonoFamily,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Text(
                                    "${dtf.format(Date(pay.paymentDateMillis))} • ${pay.paymentMethod}" +
                                        (if (pay.bank.isNotBlank()) " (${pay.bank})" else "") +
                                        (if (pay.reference.isNotBlank()) " • Ref: #${pay.reference}" else ""),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    "${payCategory.appliedSectionLabel}: ${pay.allocations.joinToString(", ") { "#${it.invoiceNumber} (${if (it.settled) "Liquidada" else "Abono"})" }}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Row(Modifier.fillMaxWidth(), Arrangement.End) {
                                    TextButton(onClick = { onOpenReceipt(pay) }) {
                                        Icon(Icons.Outlined.Receipt, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Ver / Compartir Comprobante")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    previewInvoiceAttachment?.let { inv ->
        AttachmentPreviewDialog(
            path = inv.attachmentPath,
            mimeType = inv.attachmentMimeType,
            title = "Comprobante ${inv.supplierName} #${inv.invoiceNumber}",
            onDismiss = { previewInvoiceAttachment = null }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConsolidatedSupplierPaymentDialog(
    invoices: List<SupplierInvoiceEntity>,
    business: BusinessProfileEntity?,
    bcvRate: Double,
    effectiveRemaining: (SupplierInvoiceEntity) -> Double,
    previewAllocations: (List<SupplierInvoiceEntity>, Double, Long, Boolean) -> List<SupplierPaymentAllocation>,
    supplierPayments: List<SupplierPaymentEntity> = emptyList(),
    suppliers: List<SupplierEntity> = emptyList(),
    onDismiss: () -> Unit,
    onConfirm: (
        paymentDateMillis: Long,
        paymentMethod: String,
        bank: String,
        recipientName: String,
        recipientPhone: String,
        recipientDocId: String,
        reference: String,
        currency: String,
        amountOriginal: Double,
        applyEarlyDiscount: Boolean,
        screenshotPath: String,
        notes: String
    ) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dateFmt = remember { SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()) }
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val dateTimeFmt = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }

    val sortedInvoices = remember(invoices) {
        invoices.sortedWith(
            compareBy<SupplierInvoiceEntity> { if (it.dueDateMillis > 0L) it.dueDateMillis else Long.MAX_VALUE }
                .thenBy { it.invoiceDateMillis }
        )
    }
    val primaryPartyName = remember(sortedInvoices) {
        sortedInvoices.firstOrNull()?.supplierName.orEmpty()
    }
    val primaryCategory = remember(sortedInvoices) {
        sortedInvoices.firstOrNull()?.let { PayableCategory.fromRaw(it.payableCategory) } ?: PayableCategory.SUPPLIER
    }
    val totalPendingUsd = remember(sortedInvoices) {
        roundUsd2(sortedInvoices.sumOf { effectiveRemaining(it) })
    }
    val hasAnyDiscount = remember(sortedInvoices) {
        sortedInvoices.any { it.earlyDiscountPercent > 0.0 }
    }
    val safeRate = bcvRate.coerceAtLeast(0.01)

    val payeeDirectory = remember(supplierPayments, suppliers) {
        buildPayeeDirectory(supplierPayments, suppliers)
    }
    val initialProfile = remember(primaryPartyName, supplierPayments, suppliers) {
        resolvePayeeProfile(primaryPartyName, supplierPayments, suppliers)
    }
    val initialPayableUsd = remember(sortedInvoices, hasAnyDiscount) {
        val now = System.currentTimeMillis()
        roundUsd2(
            sortedInvoices.sumOf { inv ->
                val rem = effectiveRemaining(inv)
                val eligible = hasAnyDiscount && inv.earlyDiscountPercent > 0.0 && (
                    inv.earlyDiscountDays <= 0L ||
                        now <= inv.invoiceDateMillis + inv.earlyDiscountDays * 86_400_000L
                    )
                if (eligible) roundUsd2(rem * (1.0 - inv.earlyDiscountPercent / 100.0)) else rem
            }
        )
    }
    val initialMethod = remember(initialProfile) {
        initialProfile?.paymentMethod?.ifBlank { "Pago Móvil" } ?: "Pago Móvil"
    }
    val initialCurrency = remember(initialProfile, initialMethod) {
        initialProfile?.currency?.takeIf { it == "BS" || it == "USD" }
            ?: if (initialMethod == "Pago Móvil" || initialMethod == "Efectivo (Bs)") "BS" else "USD"
    }

    var dateText by remember { mutableStateOf(dateFmt.format(Date())) }
    var timeText by remember { mutableStateOf(timeFmt.format(Date())) }
    var method by remember { mutableStateOf(initialMethod) }
    var bank by remember { mutableStateOf(initialProfile?.bank.orEmpty()) }
    var recipientName by remember { mutableStateOf(initialProfile?.recipientName.orEmpty()) }
    var recipientPhone by remember { mutableStateOf(initialProfile?.recipientPhone.orEmpty()) }
    var recipientDocId by remember { mutableStateOf(initialProfile?.recipientDocId.orEmpty()) }
    var reference by remember { mutableStateOf("") }
    var currency by remember { mutableStateOf(initialCurrency) }
    var amountInput by remember {
        mutableStateOf(
            if (initialCurrency == "BS") roundBs(initialPayableUsd, safeRate).toString()
            else String.format(Locale.US, "%.2f", initialPayableUsd)
        )
    }
    var autoFilledLabel by remember {
        mutableStateOf(
            initialProfile?.let {
                if (it.fromPaymentHistory) "Datos autocompletados del último pago a ${it.displayName} (editables)"
                else "Datos cargados desde ficha de ${it.displayName} (editables)"
            }
        )
    }
    var applyEarlyDiscount by remember { mutableStateOf(hasAnyDiscount) }
    var screenshotPath by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    var isRunningOcr by remember { mutableStateOf(false) }
    var ocrStatusMsg by remember { mutableStateOf("") }
    var previewInvoiceAttachment by remember { mutableStateOf<SupplierInvoiceEntity?>(null) }

    val attachedInvoices = remember(sortedInvoices) {
        sortedInvoices.filter { it.attachmentPath.isNotBlank() }
    }

    val availableBanks = remember(business) {
        ((business?.pagoMovilBanks ?: emptyList()) + (business?.posBanks ?: emptyList()))
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
    }

    val paymentDateMillis = remember(dateText, timeText) {
        runCatching { dateTimeFmt.parse("$dateText $timeText")?.time }.getOrNull() ?: System.currentTimeMillis()
    }

    val parsedAmount = amountInput.replace(",", ".").toDoubleOrNull() ?: 0.0
    val budgetUsd = if (currency == "BS") roundUsd2(parsedAmount / safeRate) else roundUsd2(parsedAmount)
    val allocationsPreview = remember(sortedInvoices, budgetUsd, paymentDateMillis, applyEarlyDiscount) {
        previewAllocations(sortedInvoices, budgetUsd, paymentDateMillis, applyEarlyDiscount)
    }

    val netPayableWithDiscountUsd = remember(sortedInvoices, paymentDateMillis, applyEarlyDiscount) {
        roundUsd2(
            sortedInvoices.sumOf { inv ->
                val rem = effectiveRemaining(inv)
                val eligible = applyEarlyDiscount && inv.earlyDiscountPercent > 0.0 && (
                    inv.earlyDiscountDays <= 0L ||
                        paymentDateMillis <= inv.invoiceDateMillis + inv.earlyDiscountDays * 86_400_000L
                    )
                if (eligible) roundUsd2(rem * (1.0 - inv.earlyDiscountPercent / 100.0)) else rem
            }
        )
    }

    val matchingPayeeProfiles = remember(recipientName, payeeDirectory) {
        val q = recipientName.trim()
        if (q.length < 2) emptyList()
        else payeeDirectory.filter { prof ->
            (prof.displayName.contains(q, ignoreCase = true) || prof.recipientName.contains(q, ignoreCase = true)) &&
                !prof.recipientName.equals(q, ignoreCase = true)
        }.take(4)
    }

    fun analyzeImageOcr(path: String) {
        isRunningOcr = true
        ocrStatusMsg = "Leyendo referencia y banco desde la imagen..."
        scope.launch {
            OcrHelper.extractPaymentDetailsFromImage(context, path)
                .onSuccess { res ->
                    if (res.reference.isNotBlank()) {
                        reference = res.reference
                    }
                    if (res.detectedBank.isNotBlank() && bank.isBlank()) {
                        val matched = availableBanks.firstOrNull {
                            it.equals(res.detectedBank, ignoreCase = true) ||
                                it.contains(res.detectedBank, ignoreCase = true) ||
                                res.detectedBank.contains(it, ignoreCase = true)
                        }
                        bank = matched ?: res.detectedBank
                    }
                    ocrStatusMsg = buildString {
                        if (res.reference.isNotBlank()) append("OCR detectó Ref: #${res.reference}")
                        else append("No se detectó referencia automática")
                        if (res.detectedBank.isNotBlank()) append(" • Banco: ${res.detectedBank}")
                    }
                }
                .onFailure {
                    ocrStatusMsg = "Captura adjuntada. Ingresa o verifica la referencia manualmente."
                }
            isRunningOcr = false
        }
    }

    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { ok ->
        val uri = pendingCameraUri
        if (ok && uri != null) {
            ShareHelper.saveCompressedSupportPhoto(context, uri)?.let { saved ->
                screenshotPath = saved
                analyzeImageOcr(saved)
            }
        }
        pendingCameraUri = null
    }
    val camPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val (_, uri) = ShareHelper.createCameraPhotoFile(context)
            pendingCameraUri = uri
            cameraLauncher.launch(uri)
        }
    }
    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            ShareHelper.saveCompressedSupportPhoto(context, uri)?.let { saved ->
                screenshotPath = saved
                analyzeImageOcr(saved)
            }
        }
    }

    val needsBankOrRecipient = method == "Pago Móvil" || method == "Transferencia"
    val paymentMethods = listOf("Pago Móvil", "Transferencia", "Efectivo ($)", "Efectivo (Bs)", "Digital $ / Zelle")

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
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (sortedInvoices.size > 1) {
                                "Pago Consolidado (${sortedInvoices.size} ${if (primaryCategory == PayableCategory.SUPPLIER) "Facturas" else "Cuentas"})"
                            } else if (primaryCategory == PayableCategory.SUPPLIER) {
                                "Pagar / Abonar Factura"
                            } else {
                                "Pagar / Abonar ${primaryCategory.label}"
                            },
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "${primaryCategory.partyLabel}: ${sortedInvoices.firstOrNull()?.supplierName.orEmpty()}",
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
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())
                ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(Modifier.padding(10.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Text("Saldo total seleccionado:", style = MaterialTheme.typography.bodySmall)
                        Text(
                            "${fmtUsd(totalPendingUsd)} (${fmtBs(roundBs(totalPendingUsd, safeRate))})",
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                autoFilledLabel?.let { hint ->
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                            Text(hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                    }
                }

                if (attachedInvoices.isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        attachedInvoices.forEach { inv ->
                            OutlinedButton(
                                onClick = { previewInvoiceAttachment = inv },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Icon(
                                    if (inv.attachmentMimeType.contains("pdf", true) || inv.attachmentPath.endsWith(".pdf", true))
                                        Icons.Outlined.PictureAsPdf else Icons.Outlined.Image,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("Ver soporte Fac #${inv.invoiceNumber}", fontSize = 11.sp)
                            }
                        }
                    }
                }

                // Date and Time
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = dateText,
                        onValueChange = { dateText = it },
                        label = { Text("Fecha") },
                        singleLine = true,
                        modifier = Modifier.weight(1.1f)
                    )
                    OutlinedTextField(
                        value = timeText,
                        onValueChange = { timeText = it },
                        label = { Text("Hora") },
                        singleLine = true,
                        modifier = Modifier.weight(0.8f)
                    )
                    FilledTonalButton(
                        onClick = {
                            val now = Date()
                            dateText = dateFmt.format(now)
                            timeText = timeFmt.format(now)
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                    ) { Text("Ahora", fontSize = 11.sp) }
                }

                // Method selector (FlowRow so no chip is clipped on the right edge)
                Text("Método de Pago:", style = MaterialTheme.typography.labelMedium)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    paymentMethods.forEach { m ->
                        FilterChip(
                            selected = method == m,
                            onClick = {
                                method = m
                                if (m == "Efectivo (Bs)" || m == "Pago Móvil") {
                                    currency = "BS"
                                    amountInput = roundBs(netPayableWithDiscountUsd, safeRate).toString()
                                }
                            },
                            label = { Text(m, fontSize = 11.sp) }
                        )
                    }
                }

                if (needsBankOrRecipient || method.contains("Digital")) {
                    if (availableBanks.isNotEmpty()) {
                        Text("Banco:", style = MaterialTheme.typography.labelSmall)
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            availableBanks.forEach { b ->
                                FilterChip(
                                    selected = bank.equals(b, ignoreCase = true),
                                    onClick = { bank = b },
                                    label = { Text(b, fontSize = 11.sp) }
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = bank,
                        onValueChange = { bank = it },
                        label = { Text("Banco / Plataforma") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (needsBankOrRecipient) {
                    OutlinedTextField(
                        value = recipientName,
                        onValueChange = { recipientName = it },
                        label = { Text("Nombre / Titular receptor") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (matchingPayeeProfiles.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(matchingPayeeProfiles) { prof ->
                                SuggestionChip(
                                    onClick = {
                                        method = prof.paymentMethod
                                        bank = prof.bank
                                        recipientName = prof.recipientName.ifBlank { prof.displayName }
                                        recipientPhone = prof.recipientPhone
                                        recipientDocId = prof.recipientDocId
                                        if (prof.currency != currency) {
                                            currency = prof.currency
                                            amountInput = if (currency == "BS") {
                                                roundBs(netPayableWithDiscountUsd, safeRate).toString()
                                            } else {
                                                String.format(Locale.US, "%.2f", netPayableWithDiscountUsd)
                                            }
                                        }
                                        autoFilledLabel = "Datos aplicados de ${prof.displayName} (editables)"
                                    },
                                    label = {
                                        Text(
                                            buildString {
                                                append(prof.recipientName.ifBlank { prof.displayName })
                                                if (prof.bank.isNotBlank()) append(" • ${prof.bank}")
                                            },
                                            fontSize = 11.sp
                                        )
                                    }
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = recipientPhone,
                            onValueChange = { recipientPhone = it },
                            label = { Text("Teléfono") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = recipientDocId,
                            onValueChange = { recipientDocId = it },
                            label = { Text("Cédula / RIF") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Screenshot + ML Kit OCR
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Captura de Pago + Lectura OCR de Referencia", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Galería", fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = {
                                    val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                                        PackageManager.PERMISSION_GRANTED
                                    if (granted) {
                                        val (_, uri) = ShareHelper.createCameraPhotoFile(context)
                                        pendingCameraUri = uri
                                        cameraLauncher.launch(uri)
                                    } else {
                                        camPermLauncher.launch(Manifest.permission.CAMERA)
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Outlined.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Cámara", fontSize = 12.sp)
                            }
                        }
                        if (isRunningOcr) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Text(ocrStatusMsg, style = MaterialTheme.typography.bodySmall)
                            }
                        } else if (ocrStatusMsg.isNotBlank()) {
                            Text(ocrStatusMsg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }
                        if (screenshotPath.isNotBlank() && File(screenshotPath).exists()) {
                            Box(modifier = Modifier.fillMaxWidth()) {
                                AsyncImage(
                                    model = File(screenshotPath),
                                    contentDescription = "Captura de pago adjunta",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(8.dp))
                                )
                                FilledTonalIconButton(
                                    onClick = { screenshotPath = ""; ocrStatusMsg = "" },
                                    modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(32.dp)
                                ) {
                                    Icon(Icons.Filled.Close, contentDescription = "Quitar captura", modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = reference,
                    onValueChange = { reference = it },
                    label = { Text("Nro. Referencia (editable)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                // Currency + Amount
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(
                        selected = currency == "USD",
                        onClick = {
                            currency = "USD"
                            amountInput = String.format(Locale.US, "%.2f", netPayableWithDiscountUsd)
                        },
                        label = { Text("USD ($)") }
                    )
                    FilterChip(
                        selected = currency == "BS",
                        onClick = {
                            currency = "BS"
                            amountInput = roundBs(netPayableWithDiscountUsd, safeRate).toString()
                        },
                        label = { Text("Bs") }
                    )
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = {
                        amountInput = if (currency == "BS") {
                            roundBs(netPayableWithDiscountUsd, safeRate).toString()
                        } else {
                            String.format(Locale.US, "%.2f", netPayableWithDiscountUsd)
                        }
                    }) {
                        Text("Liquidar Total", fontSize = 11.sp)
                    }
                }

                OutlinedTextField(
                    value = amountInput,
                    onValueChange = { amountInput = it },
                    label = { Text("Monto pagado ($currency) • Equiv: ${fmtUsd(budgetUsd)}") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (hasAnyDiscount) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = applyEarlyDiscount, onCheckedChange = { applyEarlyDiscount = it })
                        Text("Aplicar descuento por pronto pago si aplica", style = MaterialTheme.typography.bodySmall)
                    }
                }

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Observaciones (opcional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                HorizontalDivider()
                Text(
                    "Distribución en ${if (primaryCategory == PayableCategory.SUPPLIER) "Facturas" else "Obligaciones"} (Liquidación / Abono):",
                    style = MaterialTheme.typography.labelMedium
                )
                allocationsPreview.forEach { alloc ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("#${alloc.invoiceNumber}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                            Text(
                                "Saldo: ${fmtUsd(alloc.previousRemainingUsd)} → Aplica: ${fmtUsd(alloc.amountAppliedUsd)}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFamily
                            )
                        }
                        Badge(
                            containerColor = if (alloc.settled) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                if (alloc.settled) "LIQUIDADA" else "Resta ${fmtUsd(alloc.newRemainingUsd)}",
                                fontSize = 10.sp
                            )
                        }
                    }
                }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) { Text("Cancelar") }
                    Button(
                        enabled = parsedAmount > 0.0,
                        onClick = {
                            onConfirm(
                                paymentDateMillis,
                                method,
                                bank,
                                recipientName,
                                recipientPhone,
                                recipientDocId,
                                reference,
                                currency,
                                parsedAmount,
                                applyEarlyDiscount,
                                screenshotPath,
                                notes
                            )
                        },
                        modifier = Modifier.testTag("confirm_supplier_payment_button")
                    ) {
                        Text("Registrar Pago")
                    }
                }
            }
        }

    previewInvoiceAttachment?.let { inv ->
        AttachmentPreviewDialog(
            path = inv.attachmentPath,
            mimeType = inv.attachmentMimeType,
            title = "Comprobante ${inv.supplierName} #${inv.invoiceNumber}",
            onDismiss = { previewInvoiceAttachment = null }
        )
    }
}

@Composable
fun SupplierPaymentReceiptDialog(
    payment: SupplierPaymentEntity,
    business: BusinessProfileEntity?,
    payableCategory: PayableCategory = PayableCategory.SUPPLIER,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val dtf = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }

    ChemaModalDialog(
        onDismissRequest = onDismiss,
        fillMaxHeight = false,
        maxHeight = 680.dp
    ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(payableCategory.receiptTitleDisplay, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Cerrar")
                    }
                }

                Spacer(Modifier.height(8.dp))

                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                ) {
                    business?.let {
                        Text("${it.name} (${it.rif})", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("${payableCategory.partyLabel}: ${payment.supplierName}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text("Fecha/Hora: ${dtf.format(Date(payment.paymentDateMillis))}", style = MaterialTheme.typography.bodySmall)
                    Text(
                        "Método: ${payment.paymentMethod}" + (if (payment.bank.isNotBlank()) " • ${payment.bank}" else ""),
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (payment.reference.isNotBlank()) {
                        Text("Referencia: #${payment.reference}", fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold)
                    }
                    if (payment.recipientName.isNotBlank() || payment.recipientPhone.isNotBlank() || payment.recipientDocId.isNotBlank()) {
                        Text(
                            "Titular: ${listOf(payment.recipientName, payment.recipientDocId, payment.recipientPhone).filter { it.isNotBlank() }.joinToString(" • ")}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (payment.notes.isNotBlank()) {
                        Text(
                            "Observaciones: ${payment.notes}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                "Total Pagado: ${fmtUsd(payment.totalPaidUsd)} (${fmtBs(payment.totalPaidBs)})",
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            )
                            if (payment.earlyDiscountUsd > 0.005) {
                                Text(
                                    "Descuento pronto pago: -${fmtUsd(payment.earlyDiscountUsd)}",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    HorizontalDivider()
                    Text("${payableCategory.appliedSectionLabel} (${payment.allocations.size}):", style = MaterialTheme.typography.labelMedium)
                    payment.allocations.forEach { a ->
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f)) {
                                Text("${payableCategory.itemLabel} #${a.invoiceNumber}", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                                Text("Aplicado: ${fmtUsd(a.amountAppliedUsd)}", fontFamily = JetBrainsMonoFamily, style = MaterialTheme.typography.labelSmall)
                            }
                            Text(
                                if (a.settled) "LIQUIDADA" else "Resta ${fmtUsd(a.newRemainingUsd)}",
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (a.settled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
                            )
                        }
                    }

                    if (payment.screenshotPath.isNotBlank() && File(payment.screenshotPath).exists()) {
                        HorizontalDivider()
                        Text("Captura Adjunta:", style = MaterialTheme.typography.labelMedium)
                        AsyncImage(
                            model = File(payment.screenshotPath),
                            contentDescription = "Captura adjunta del pago",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(10.dp))
                        )
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) { Text("Cerrar") }
                    FilledTonalButton(onClick = {
                        val biz = business ?: return@FilledTonalButton
                        ShareHelper.shareWhatsAppText(context, ShareHelper.buildSupplierPaymentWhatsApp(biz, payment, payableCategory))
                    }) {
                        Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Compartir")
                    }
                    Button(onClick = {
                        val biz = business ?: return@Button
                        val file = PdfGenerator.generateSupplierPaymentPdf(context, biz, payment, payableCategory)
                        ShareHelper.shareFile(context, file, "application/pdf", payableCategory.receiptTitleDisplay)
                    }) {
                        Icon(Icons.Outlined.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("PDF")
                    }
                }
    }
}

internal fun localMillisToUtcPickerMillis(localMillis: Long): Long {
    val localCal = Calendar.getInstance().apply { timeInMillis = localMillis }
    val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(localCal.get(Calendar.YEAR), localCal.get(Calendar.MONTH), localCal.get(Calendar.DAY_OF_MONTH))
    }
    return utcCal.timeInMillis
}

internal fun utcPickerMillisToLocalMillis(utcMillis: Long): Long {
    val utcCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        timeInMillis = utcMillis
    }
    val localCal = Calendar.getInstance().apply {
        timeInMillis = System.currentTimeMillis()
        set(Calendar.YEAR, utcCal.get(Calendar.YEAR))
        set(Calendar.MONTH, utcCal.get(Calendar.MONTH))
        set(Calendar.DAY_OF_MONTH, utcCal.get(Calendar.DAY_OF_MONTH))
        set(Calendar.HOUR_OF_DAY, 12)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    return localCal.timeInMillis
}

internal fun formatPctClean(value: Double): String =
    if (value % 1.0 == 0.0) value.toInt().toString() else String.format(Locale.US, "%.2f", value)

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SupplierInvoiceDialog(
    products: List<ProductEntity>,
    supplierSuggestions: List<String>,
    bcvRate: Double,
    onDismiss: () -> Unit,
    onSave: (String, String, SupplierPaymentCondition, String, String, Long, Long, Double, List<SupplierLineItem>, Long) -> Unit
) {
    val df = remember { SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()) }
    val dtf = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }

    var supplier by remember { mutableStateOf("") }
    var invoiceNum by remember { mutableStateOf("") }
    var invoiceDateMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var showDatePicker by remember { mutableStateOf(false) }
    var condition by remember { mutableStateOf(SupplierPaymentCondition.CREDIT) }
    var method by remember { mutableStateOf("Transferencia") }
    var reference by remember { mutableStateOf("") }
    var creditDays by remember { mutableStateOf("15") }
    var earlyDays by remember { mutableStateOf("5") }
    var earlyPct by remember { mutableStateOf("0") }

    var lineDesc by remember { mutableStateOf("") }
    var lineCode by remember { mutableStateOf("") }
    var lineQty by remember { mutableStateOf("1") }
    var lineCost by remember { mutableStateOf("") }
    var lineIva by remember { mutableStateOf("0") }
    var lineProfit by remember { mutableStateOf("30") }
    var matchedProduct by remember { mutableStateOf<ProductEntity?>(null) }
    var lastAutoFilledProductId by remember { mutableStateOf<String?>(null) }
    var lines by remember { mutableStateOf<List<SupplierLineItem>>(emptyList()) }
    var showLineScanner by remember { mutableStateOf(false) }
    var formError by remember { mutableStateOf("") }

    val safeRate = bcvRate.coerceAtLeast(0.01)

    fun applyProductMatch(found: ProductEntity) {
        matchedProduct = found
        lastAutoFilledProductId = found.id
        lineDesc = found.description
        lineCost = if (found.unitCostUsd > 0.0) String.format(Locale.US, "%.2f", found.unitCostUsd) else ""
        lineProfit = formatPctClean(found.profitPercent)
    }

    fun handleCodeLookup(rawCode: String, forceApply: Boolean = false) {
        lineCode = rawCode
        formError = ""
        val trimmed = rawCode.trim()
        val found = if (trimmed.isNotBlank()) {
            products.firstOrNull { it.barcode.equals(trimmed, ignoreCase = true) }
        } else null
        matchedProduct = found
        if (found != null && (forceApply || found.id != lastAutoFilledProductId)) {
            applyProductMatch(found)
        } else if (found == null) {
            lastAutoFilledProductId = null
        }
    }

    val matchingProducts = remember(products, lineDesc, lineCode) {
        val q = lineDesc.ifBlank { lineCode }.trim()
        if (q.length < 2) emptyList()
        else products.filter {
            it.description.contains(q, ignoreCase = true) || it.barcode.contains(q, ignoreCase = true)
        }.take(5)
    }

    fun buildDraftLineOrNull(): SupplierLineItem? {
        val q = lineQty.replace(",", ".").toDoubleOrNull() ?: 0.0
        val c = lineCost.replace(",", ".").toDoubleOrNull() ?: -1.0
        val normalizedDesc = normalizeInventoryText(lineDesc)
        val normalizedCode = normalizeInventoryText(lineCode)
        if (normalizedDesc.isBlank() || q <= 0.0 || c < 0.0) return null
        val existing = matchedProduct
            ?: if (normalizedCode.isNotBlank()) {
                products.firstOrNull { it.barcode.equals(normalizedCode, ignoreCase = true) }
            } else {
                products.firstOrNull { it.description.equals(normalizedDesc, ignoreCase = true) }
            }
        return SupplierLineItem(
            productId = existing?.id.orEmpty(),
            barcode = normalizedCode.ifBlank { existing?.barcode.orEmpty() },
            description = normalizedDesc,
            quantity = q,
            unitCostUsd = c,
            ivaPercent = (lineIva.replace(",", ".").toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
            profitPercent = (lineProfit.replace(",", ".").toDoubleOrNull() ?: 30.0).coerceAtLeast(0.0)
        )
    }

    val draftLine = remember(lineDesc, lineCode, lineQty, lineCost, lineIva, lineProfit, matchedProduct, products) {
        buildDraftLineOrNull()
    }
    val linesTotalUsd = remember(lines) {
        roundUsd2(lines.sumOf { it.quantity * it.unitCostUsd * (1.0 + it.ivaPercent / 100.0) })
    }
    val draftSubtotalUsd = draftLine?.let {
        roundUsd2(it.quantity * it.unitCostUsd * (1.0 + it.ivaPercent / 100.0))
    } ?: 0.0
    val liveTotalUsd = roundUsd2(linesTotalUsd + draftSubtotalUsd)
    val liveItemCount = lines.size + if (draftLine != null) 1 else 0

    // Live cost variation & suggested PVP calculation
    val enteredBaseCost = lineCost.replace(",", ".").toDoubleOrNull()
    val ivaPctVal = (lineIva.replace(",", ".").toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
    val profitPctVal = (lineProfit.replace(",", ".").toDoubleOrNull() ?: matchedProduct?.profitPercent ?: 30.0).coerceAtLeast(0.0)
    val effectiveNewCostUsd = enteredBaseCost?.takeIf { it >= 0.0 }?.let { roundUsd2(it * (1.0 + ivaPctVal / 100.0)) }
    val suggestedSaleUsd = effectiveNewCostUsd?.takeIf { it > 0.0 }?.let { roundUsd2(it * (1.0 + profitPctVal / 100.0)) }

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
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Compra / Factura de Proveedor",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Ingresa o escanea productos para cargar inventario y CxP",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Cerrar")
                    }
                }

                Spacer(Modifier.height(8.dp))

                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())
                ) {
                    OutlinedTextField(
                        value = supplier,
                        onValueChange = { supplier = it; formError = "" },
                        label = { Text("Proveedor *") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("supplier_name_input")
                    )
                    if (supplierSuggestions.isNotEmpty() && supplier.isBlank()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(supplierSuggestions) { sup ->
                                SuggestionChip(
                                    onClick = { supplier = sup; formError = "" },
                                    label = { Text(sup, fontSize = 11.sp) }
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = invoiceNum,
                        onValueChange = { invoiceNum = it; formError = "" },
                        label = { Text("Nro. Factura *") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("supplier_invoice_number_input")
                    )

                    // Real Purchase / Invoice Date Selector (distinct from system registration timestamp)
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().clickable { showDatePicker = true }
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "Fecha de Compra / Factura",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        df.format(Date(invoiceDateMillis)),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        "Registro en sistema: ${dtf.format(Date())} (auditoría)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                FilledTonalButton(
                                    onClick = { showDatePicker = true },
                                    modifier = Modifier.testTag("supplier_invoice_date_button")
                                ) {
                                    Icon(Icons.Outlined.CalendarToday, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Fecha", fontSize = 12.sp)
                                }
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                val now = System.currentTimeMillis()
                                val dayMs = 86_400_000L
                                val isToday = df.format(Date(invoiceDateMillis)) == df.format(Date(now))
                                val isYesterday = df.format(Date(invoiceDateMillis)) == df.format(Date(now - dayMs))
                                FilterChip(
                                    selected = isToday,
                                    onClick = { invoiceDateMillis = System.currentTimeMillis() },
                                    label = { Text("Hoy", fontSize = 11.sp) }
                                )
                                FilterChip(
                                    selected = isYesterday,
                                    onClick = { invoiceDateMillis = System.currentTimeMillis() - dayMs },
                                    label = { Text("Ayer", fontSize = 11.sp) }
                                )
                                FilterChip(
                                    selected = df.format(Date(invoiceDateMillis)) == df.format(Date(now - 2 * dayMs)),
                                    onClick = { invoiceDateMillis = System.currentTimeMillis() - 2 * dayMs },
                                    label = { Text("Hace 2 días", fontSize = 11.sp) }
                                )
                            }
                        }
                    }

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        SupplierPaymentCondition.entries.forEach { c ->
                            FilterChip(
                                selected = condition == c,
                                onClick = { condition = c },
                                label = { Text(c.label) }
                            )
                        }
                    }
                    if (condition == SupplierPaymentCondition.CASH) {
                        OutlinedTextField(
                            value = method,
                            onValueChange = { method = it },
                            label = { Text("Método salida (Transf/Efec/PM)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = reference,
                            onValueChange = { reference = it },
                            label = { Text("Referencia") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = creditDays,
                                onValueChange = { creditDays = it },
                                label = { Text("Plazo días") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = earlyDays,
                                onValueChange = { earlyDays = it },
                                label = { Text("Pronto pago d") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = earlyPct,
                                onValueChange = { earlyPct = it },
                                label = { Text("% Desc.") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    HorizontalDivider()
                    Text("Producto a Cargar en Factura:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = lineCode,
                            onValueChange = { handleCodeLookup(it, forceApply = false) },
                            label = { Text("Código / Barras") },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("supplier_line_code_input")
                        )
                        FilledTonalIconButton(
                            onClick = { showLineScanner = true },
                            modifier = Modifier.size(48.dp).testTag("supplier_line_scan_button")
                        ) {
                            Icon(Icons.Filled.QrCodeScanner, contentDescription = "Escanear código de barras")
                        }
                    }

                    matchedProduct?.let { existingProd ->
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                                Text(
                                    "Producto en catálogo: ${existingProd.description}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "Stock actual: ${fmtQty(existingProd.stock, existingProd.soldByWeight)} • Costo ant: ${fmtUsd(existingProd.unitCostUsd)} • PVP: ${fmtUsd(existingProd.salePriceUsd)}" +
                                        if (existingProd.soldByWeight) " • Por peso (kg)" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFamily
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = lineDesc,
                        onValueChange = { lineDesc = it; formError = "" },
                        label = { Text("Descripción del producto *") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("supplier_line_desc_input")
                    )
                    if (matchingProducts.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(matchingProducts) { p ->
                                SuggestionChip(
                                    onClick = {
                                        lineCode = p.barcode
                                        applyProductMatch(p)
                                        formError = ""
                                    },
                                    label = { Text(p.description, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = lineQty,
                            onValueChange = { lineQty = it; formError = "" },
                            label = { Text("Cant. *") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("supplier_line_qty_input")
                        )
                        OutlinedTextField(
                            value = lineCost,
                            onValueChange = { lineCost = it; formError = "" },
                            label = { Text("Costo $ *") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("supplier_line_cost_input")
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = lineIva,
                            onValueChange = { lineIva = it },
                            label = { Text("IVA %") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = lineProfit,
                            onValueChange = { lineProfit = it },
                            label = { Text("% Gan.") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Cost variation warning & suggested PVP preview
                    val prevCostUsd = matchedProduct?.unitCostUsd ?: 0.0
                    val costDiff = if (effectiveNewCostUsd != null && prevCostUsd > 0.0) {
                        roundUsd2(effectiveNewCostUsd - prevCostUsd)
                    } else 0.0

                    if (matchedProduct != null && effectiveNewCostUsd != null && prevCostUsd > 0.0 && abs(costDiff) >= 0.01) {
                        val isIncrease = costDiff > 0.0
                        val pctDelta = ((effectiveNewCostUsd - prevCostUsd) / prevCostUsd) * 100.0
                        Surface(
                            color = if (isIncrease) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().testTag("supplier_cost_variation_notice")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (isIncrease) Icons.Filled.TrendingUp else Icons.Filled.TrendingDown,
                                    contentDescription = null,
                                    tint = if (isIncrease) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        if (isIncrease) {
                                            "Subida de costo (+${fmtUsd(costDiff)} / +${String.format(Locale.US, "%.1f", pctDelta)}%)"
                                        } else {
                                            "Bajada de costo (-${fmtUsd(-costDiff)} / ${String.format(Locale.US, "%.1f", pctDelta)}%)"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        "Anterior: ${fmtUsd(prevCostUsd)} → Nuevo c/IVA: ${fmtUsd(effectiveNewCostUsd)}" +
                                            if (suggestedSaleUsd != null) {
                                                " • Nuevo PVP sugerido (${formatPctClean(profitPctVal)}%): ${fmtUsd(suggestedSaleUsd)} (${fmtBs(roundBs(suggestedSaleUsd, safeRate))})"
                                            } else "",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = JetBrainsMonoFamily
                                    )
                                }
                            }
                        }
                    } else if (suggestedSaleUsd != null) {
                        Text(
                            "PVP sugerido (${formatPctClean(profitPctVal)}%): ${fmtUsd(suggestedSaleUsd)} (${fmtBs(roundBs(suggestedSaleUsd, safeRate))})",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFamily,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    FilledTonalButton(
                        onClick = {
                            val built = buildDraftLineOrNull()
                            if (built == null) {
                                formError = "Ingresa descripción, cantidad mayor a 0 y costo válido para agregar el producto."
                            } else {
                                lines = lines + built
                                lineDesc = ""
                                lineCode = ""
                                lineQty = "1"
                                lineCost = ""
                                matchedProduct = null
                                lastAutoFilledProductId = null
                                formError = ""
                            }
                        },
                        modifier = Modifier.fillMaxWidth().testTag("add_supplier_line_button")
                    ) {
                        Text("+ Agregar a la factura (${lines.size})")
                    }

                    if (lines.isNotEmpty()) {
                        HorizontalDivider()
                        Text("Productos Agregados (${lines.size}):", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        lines.forEachIndexed { idx, item ->
                            val lineSubUsd = roundUsd2(item.quantity * item.unitCostUsd * (1.0 + item.ivaPercent / 100.0))
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            item.description,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            buildString {
                                                if (item.barcode.isNotBlank()) append("[${item.barcode}] • ")
                                                append("${item.quantity} x ${fmtUsd(item.unitCostUsd)}")
                                                if (item.ivaPercent > 0.0) append(" + IVA ${item.ivaPercent}%")
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            "Subtotal: ${fmtUsd(lineSubUsd)} (${fmtBs(roundBs(lineSubUsd, safeRate))})",
                                            fontFamily = JetBrainsMonoFamily,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    IconButton(
                                        onClick = { lines = lines.filterIndexed { i, _ -> i != idx } },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(
                                            Icons.Outlined.Delete,
                                            contentDescription = "Eliminar producto de la factura",
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (formError.isNotBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                formError,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }

                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    "TOTAL DE LA FACTURA",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    "$liveItemCount ítem(s)" + if (draftLine != null && lines.isNotEmpty()) " (incluye ítem en edición)" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    fmtUsd(liveTotalUsd),
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 18.sp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    fmtBs(roundBs(liveTotalUsd, safeRate)),
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = onDismiss) { Text("Cancelar") }
                        Button(
                            onClick = {
                                val finalLines = if (draftLine != null) lines + draftLine else lines
                                val finalTotalUsd = roundUsd2(
                                    finalLines.sumOf { it.quantity * it.unitCostUsd * (1.0 + it.ivaPercent / 100.0) }
                                )
                                when {
                                    supplier.isBlank() -> {
                                        formError = "Ingresa el nombre del proveedor."
                                    }
                                    invoiceNum.isBlank() -> {
                                        formError = "Ingresa el número de factura."
                                    }
                                    finalLines.isEmpty() -> {
                                        formError = "Agrega al menos un producto con descripción, cantidad y costo."
                                    }
                                    finalTotalUsd <= 0.0 -> {
                                        formError = "El total de la factura debe ser mayor a $0.00."
                                    }
                                    else -> {
                                        formError = ""
                                        onSave(
                                            supplier.trim(),
                                            invoiceNum.trim(),
                                            condition,
                                            method.trim(),
                                            reference.trim(),
                                            creditDays.toLongOrNull() ?: 15L,
                                            earlyDays.toLongOrNull() ?: 0L,
                                            earlyPct.replace(",", ".").toDoubleOrNull() ?: 0.0,
                                            finalLines,
                                            invoiceDateMillis
                                        )
                                    }
                                }
                            },
                            modifier = Modifier.testTag("confirm_supplier_invoice_button")
                        ) {
                            Text("Registrar Factura")
                        }
                    }
                }
            }
    }

    if (showDatePicker) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = localMillisToUtcPickerMillis(invoiceDateMillis)
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { utcMs ->
                        invoiceDateMillis = utcPickerMillisToLocalMillis(utcMs)
                    }
                    showDatePicker = false
                }) { Text("Aceptar") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("Cancelar") }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }

    if (showLineScanner) {
        BarcodeScannerDialog(
            onDismiss = { showLineScanner = false },
            onBarcodeDetected = { code ->
                showLineScanner = false
                handleCodeLookup(code.trim(), forceApply = true)
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ManualPayableDialog(
    suppliers: List<SupplierEntity>,
    supplierSuggestions: List<String>,
    bcvRate: Double,
    invoices: List<SupplierInvoiceEntity> = emptyList(),
    supplierPayments: List<SupplierPaymentEntity> = emptyList(),
    onDismiss: () -> Unit,
    onSave: (
        supplierId: String?,
        supplierName: String,
        invoiceNumber: String,
        totalUsd: Double,
        remainingUsd: Double,
        originDateMillis: Long,
        dueDateMillis: Long,
        attachmentPath: String,
        attachmentMimeType: String,
        notes: String,
        payableCategory: PayableCategory,
        recurrence: PayableRecurrence
    ) -> Boolean
) {
    val context = LocalContext.current
    val df = remember { SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()) }
    val safeRate = bcvRate.coerceAtLeast(0.01)

    val activeSuppliers = remember(suppliers) {
        suppliers.filter { it.active }.sortedBy { it.name.lowercase(Locale.getDefault()) }
    }
    var selectedCategory by remember { mutableStateOf(PayableCategory.SUPPLIER) }
    var selectedRecurrence by remember { mutableStateOf(PayableRecurrence.ONE_TIME) }
    var selectedSupplierId by remember { mutableStateOf<String?>(null) }
    var supplierName by remember { mutableStateOf("") }
    var invoiceNumber by remember { mutableStateOf("") }

    val historicalPartyNames = remember(invoices, supplierPayments, suppliers, selectedCategory, supplierSuggestions) {
        val catList = collectPayeeNameSuggestions(invoices, supplierPayments, suppliers, selectedCategory)
        val allList = collectPayeeNameSuggestions(invoices, supplierPayments, suppliers, null)
        (catList + allList + supplierSuggestions)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { normalizePayeeKey(it) }
    }
    val matchedPayeeProfile = remember(supplierName, supplierPayments, suppliers) {
        resolvePayeeProfile(supplierName, supplierPayments, suppliers)
    }
    var totalUsdText by remember { mutableStateOf("") }
    var remainingUsdText by remember { mutableStateOf("") }
    var remainingEditedManually by remember { mutableStateOf(false) }

    var originDateMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var dueDateMillis by remember { mutableLongStateOf(System.currentTimeMillis() + 15L * 86_400_000L) }
    var datePickerMode by remember { mutableIntStateOf(0) } // 0=none, 1=origin, 2=due

    var notes by remember { mutableStateOf("") }
    var attachmentPath by remember { mutableStateOf("") }
    var attachmentMime by remember { mutableStateOf("") }
    var showAttachmentPreview by remember { mutableStateOf(false) }
    var formError by remember { mutableStateOf("") }

    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { ok ->
        val uri = pendingCameraUri
        if (ok && uri != null) {
            ShareHelper.savePayableAttachmentFromUri(context, uri, "image/jpeg")?.let { (p, mime) ->
                attachmentPath = p
                attachmentMime = mime
            }
        }
        pendingCameraUri = null
    }
    val camPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val (_, uri) = ShareHelper.createCameraPhotoFile(context)
            pendingCameraUri = uri
            cameraLauncher.launch(uri)
        }
    }
    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            ShareHelper.savePayableAttachmentFromUri(context, uri, "image/jpeg")?.let { (p, mime) ->
                attachmentPath = p
                attachmentMime = mime
            }
        }
    }
    val pdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            ShareHelper.savePayableAttachmentFromUri(context, uri, null)?.let { (p, mime) ->
                attachmentPath = p
                attachmentMime = mime
            }
        }
    }

    val remVal = remainingUsdText.replace(",", ".").toDoubleOrNull() ?: 0.0
    val totalVal = totalUsdText.replace(",", ".").toDoubleOrNull() ?: remVal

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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Cuenta por Pagar Manual",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Obligación financiera o saldo pendiente • NO modifica inventario",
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
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "Registra obligaciones con proveedores, nómina, alquiler o servicios con alerta de vencimiento. Al pagarla, se registra automáticamente una sola vez en Egresos.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp)
                    )
                }

                Text("Tipo de Obligación:", style = MaterialTheme.typography.labelMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    PayableCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat; formError = "" },
                            label = { Text(cat.label, fontSize = 11.sp) }
                        )
                    }
                }

                Text("Frecuencia / Recurrencia:", style = MaterialTheme.typography.labelMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    PayableRecurrence.entries.forEach { rec ->
                        FilterChip(
                            selected = selectedRecurrence == rec,
                            onClick = { selectedRecurrence = rec },
                            label = { Text(rec.label, fontSize = 11.sp) }
                        )
                    }
                }

                if (selectedCategory == PayableCategory.SUPPLIER && activeSuppliers.isNotEmpty()) {
                    Text("Seleccionar Proveedor / Empresa:", style = MaterialTheme.typography.labelMedium)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(activeSuppliers, key = { it.id }) { sup ->
                            FilterChip(
                                selected = selectedSupplierId == sup.id,
                                onClick = {
                                    selectedSupplierId = sup.id
                                    supplierName = sup.name
                                    formError = ""
                                },
                                label = { Text(sup.name, fontSize = 11.sp) }
                            )
                        }
                    }
                } else if (historicalPartyNames.isNotEmpty()) {
                    val filteredSuggestions = remember(historicalPartyNames, supplierName) {
                        val q = supplierName.trim()
                        if (q.isBlank()) historicalPartyNames.take(8)
                        else historicalPartyNames.filter { it.contains(q, ignoreCase = true) }.take(8)
                    }
                    if (filteredSuggestions.isNotEmpty()) {
                        Text("Beneficiarios / Proveedores guardados:", style = MaterialTheme.typography.labelSmall)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(filteredSuggestions) { nameSug ->
                                SuggestionChip(
                                    onClick = {
                                        selectedSupplierId = null
                                        supplierName = nameSug
                                        formError = ""
                                    },
                                    label = { Text(nameSug, fontSize = 11.sp) }
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = supplierName,
                    onValueChange = {
                        supplierName = it
                        selectedSupplierId = if (selectedCategory == PayableCategory.SUPPLIER) {
                            activeSuppliers.firstOrNull { s -> s.name.equals(it.trim(), ignoreCase = true) }?.id
                        } else null
                        formError = ""
                    },
                    label = {
                        Text(
                            if (selectedCategory == PayableCategory.SUPPLIER) "Proveedor / Empresa *"
                            else "${selectedCategory.partyLabel} *"
                        )
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("manual_payable_supplier_input")
                )

                matchedPayeeProfile?.let { prof ->
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            buildString {
                                append("✓ Historial bancario guardado: ${prof.paymentMethod}")
                                if (prof.bank.isNotBlank()) append(" (${prof.bank})")
                                if (prof.recipientPhone.isNotBlank()) append(" • Tel: ${prof.recipientPhone}")
                                if (prof.recipientDocId.isNotBlank()) append(" • ${prof.recipientDocId}")
                                append(" — se autocompletará al pagar.")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = invoiceNumber,
                    onValueChange = { invoiceNumber = it; formError = "" },
                    label = { Text("Nro. Factura o Referencia *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("manual_payable_invoice_input")
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = totalUsdText,
                        onValueChange = {
                            totalUsdText = it
                            if (!remainingEditedManually) remainingUsdText = it
                            formError = ""
                        },
                        label = { Text("Monto Total ($)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = remainingUsdText,
                        onValueChange = {
                            remainingUsdText = it
                            remainingEditedManually = true
                            formError = ""
                        },
                        label = { Text("Saldo Pendiente ($) *") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("manual_payable_remaining_input")
                    )
                }

                if (remVal > 0.0) {
                    Text(
                        "Equivalente pendiente a tasa BCV: ${fmtBs(roundBs(remVal, safeRate))}",
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = JetBrainsMonoFamily,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f).clickable { datePickerMode = 1 }
                    ) {
                        Column(Modifier.padding(10.dp)) {
                            Text("Fecha Registro / Origen", style = MaterialTheme.typography.labelSmall)
                            Text(df.format(Date(originDateMillis)), fontWeight = FontWeight.Bold)
                        }
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f).clickable { datePickerMode = 2 }
                    ) {
                        Column(Modifier.padding(10.dp)) {
                            Text("Fecha Vencimiento", style = MaterialTheme.typography.labelSmall)
                            Text(df.format(Date(dueDateMillis)), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf("Hoy" to 0L, "+7 días" to 7L, "+15 días" to 15L, "+30 días" to 30L).forEach { (lbl, days) ->
                        FilterChip(
                            selected = PayableReminderHelper.calendarDaysUntilDue(dueDateMillis) == days,
                            onClick = { dueDateMillis = System.currentTimeMillis() + days * 86_400_000L },
                            label = { Text(lbl, fontSize = 11.sp) }
                        )
                    }
                }

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Observación / Concepto (opcional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.4f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Comprobante Adjunto (Foto / Galería / PDF)", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(
                                onClick = {
                                    val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                                        PackageManager.PERMISSION_GRANTED
                                    if (granted) {
                                        val (_, uri) = ShareHelper.createCameraPhotoFile(context)
                                        pendingCameraUri = uri
                                        cameraLauncher.launch(uri)
                                    } else {
                                        camPermLauncher.launch(Manifest.permission.CAMERA)
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Outlined.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Cámara", fontSize = 11.sp)
                            }
                            OutlinedButton(
                                onClick = {
                                    galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Galería", fontSize = 11.sp)
                            }
                            OutlinedButton(
                                onClick = {
                                    pdfLauncher.launch(arrayOf("application/pdf", "image/*"))
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Outlined.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("PDF / Arch.", fontSize = 11.sp)
                            }
                        }

                        if (attachmentPath.isNotBlank() && File(attachmentPath).exists()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        if (attachmentMime.contains("pdf", true)) Icons.Outlined.PictureAsPdf else Icons.Outlined.Image,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        File(attachmentPath).name,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                TextButton(onClick = { showAttachmentPreview = true }) { Text("Ver") }
                                IconButton(onClick = { attachmentPath = ""; attachmentMime = "" }) {
                                    Icon(Icons.Filled.Close, contentDescription = "Quitar adjunto")
                                }
                            }
                        }
                    }
                }
            }

            if (formError.isNotBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                ) {
                    Text(
                        formError,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onDismiss) { Text("Cancelar") }
                Button(
                    onClick = {
                        when {
                            supplierName.isBlank() -> formError = "Ingresa o selecciona el proveedor/acreedor."
                            invoiceNumber.isBlank() -> formError = "Ingresa el número de factura o referencia."
                            remVal <= 0.0 -> formError = "Ingresa un monto pendiente mayor a $0.00."
                            else -> {
                                val ok = onSave(
                                    selectedSupplierId,
                                    supplierName,
                                    invoiceNumber,
                                    maxOf(totalVal, remVal),
                                    remVal,
                                    originDateMillis,
                                    dueDateMillis,
                                    attachmentPath,
                                    attachmentMime,
                                    notes,
                                    selectedCategory,
                                    selectedRecurrence
                                )
                                if (ok) onDismiss()
                            }
                        }
                    },
                    modifier = Modifier.testTag("confirm_manual_payable_button")
                ) {
                    Text("Guardar Cuenta por Pagar")
                }
            }
        }
    }

    if (datePickerMode != 0) {
        val currentMs = if (datePickerMode == 1) originDateMillis else dueDateMillis
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = localMillisToUtcPickerMillis(currentMs)
        )
        DatePickerDialog(
            onDismissRequest = { datePickerMode = 0 },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { utcMs ->
                        val localMs = utcPickerMillisToLocalMillis(utcMs)
                        if (datePickerMode == 1) originDateMillis = localMs else dueDateMillis = localMs
                    }
                    datePickerMode = 0
                }) { Text("Aceptar") }
            },
            dismissButton = {
                TextButton(onClick = { datePickerMode = 0 }) { Text("Cancelar") }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }

    if (showAttachmentPreview && attachmentPath.isNotBlank()) {
        AttachmentPreviewDialog(
            path = attachmentPath,
            mimeType = attachmentMime,
            title = "Vista Previa Comprobante",
            onDismiss = { showAttachmentPreview = false }
        )
    }
}

@Composable
fun SuppliersTab(
    business: BusinessProfileEntity?,
    suppliers: List<SupplierEntity>,
    invoices: List<SupplierInvoiceEntity>,
    bcvRate: Double,
    effectiveRemaining: (SupplierInvoiceEntity) -> Double,
    onSaveSupplier: (
        existingId: String?,
        name: String,
        rif: String,
        phone: String,
        contactName: String,
        address: String,
        notes: String
    ) -> Boolean,
    onDeleteOrArchiveSupplier: (SupplierEntity) -> Unit,
    onRestoreSupplier: (SupplierEntity) -> Unit
) {
    val context = LocalContext.current
    var search by remember { mutableStateOf("") }
    var showArchived by remember { mutableStateOf(false) }
    var editorTarget by remember { mutableStateOf<Pair<Boolean, SupplierEntity?>>(false to null) }
    var deleteTarget by remember { mutableStateOf<SupplierEntity?>(null) }

    val archivedCount = remember(suppliers) { suppliers.count { !it.active } }
    val filteredSuppliers = remember(suppliers, search, showArchived) {
        val q = search.trim()
        suppliers.filter { s ->
            val matchActive = showArchived || s.active
            val matchQ = q.isBlank() ||
                s.name.contains(q, ignoreCase = true) ||
                s.rif.contains(q, ignoreCase = true) ||
                s.contactName.contains(q, ignoreCase = true)
            matchActive && matchQ
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        label = { Text("Buscar proveedor o RIF...") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    FilledIconButton(
                        onClick = { editorTarget = true to null },
                        modifier = Modifier.size(52.dp).testTag("add_supplier_button")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = "Nuevo proveedor")
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        enabled = filteredSuppliers.isNotEmpty(),
                        onClick = {
                            val biz = business ?: return@OutlinedButton
                            val file = ExcelHelper.exportSuppliersXlsx(context, biz.name, bcvRate, filteredSuppliers, invoices, effectiveRemaining)
                            ShareHelper.shareFile(
                                context,
                                file,
                                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                "Proveedores Excel"
                            )
                        },
                        modifier = Modifier.weight(1f).testTag("export_suppliers_xlsx_button")
                    ) {
                        Icon(Icons.Outlined.TableChart, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Excel (.xlsx)", fontSize = 12.sp)
                    }
                    OutlinedButton(
                        enabled = filteredSuppliers.isNotEmpty(),
                        onClick = {
                            val biz = business ?: return@OutlinedButton
                            val file = PdfGenerator.generateSuppliersPdf(context, biz, bcvRate, filteredSuppliers, invoices, effectiveRemaining)
                            ShareHelper.shareFile(context, file, "application/pdf", "Proveedores PDF")
                        },
                        modifier = Modifier.weight(1f).testTag("export_suppliers_pdf_button")
                    ) {
                        Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("PDF Proveedores", fontSize = 12.sp)
                    }
                }
                if (archivedCount > 0) {
                    FilterChip(
                        selected = showArchived,
                        onClick = { showArchived = !showArchived },
                        label = { Text("Ver archivados ($archivedCount)", fontSize = 11.sp) }
                    )
                }
            }
        }

        if (filteredSuppliers.isEmpty()) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "Sin proveedores registrados. Toca + para agregar una empresa o proveedor.",
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        } else {
            items(filteredSuppliers, key = { it.id }) { sup ->
                val supInvoices = invoices.filter {
                    PayableCategory.fromRaw(it.payableCategory) == PayableCategory.SUPPLIER &&
                        (it.supplierId == sup.id || it.supplierName.equals(sup.name, ignoreCase = true))
                }
                val openBalance = roundUsd2(supInvoices.sumOf { effectiveRemaining(it) })
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(sup.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    if (!sup.active) {
                                        Badge(containerColor = MaterialTheme.colorScheme.errorContainer) {
                                            Text("Archivado", fontSize = 9.sp, color = MaterialTheme.colorScheme.onErrorContainer)
                                        }
                                    }
                                }
                                val meta = listOfNotNull(
                                    sup.rif.takeIf { it.isNotBlank() },
                                    sup.phone.takeIf { it.isNotBlank() },
                                    sup.contactName.takeIf { it.isNotBlank() }?.let { "Cont: $it" }
                                ).joinToString(" • ")
                                if (meta.isNotBlank()) {
                                    Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (sup.address.isNotBlank()) {
                                    Text(sup.address, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            if (openBalance > 0.005) {
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(fmtUsd(openBalance), fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                                    Text(fmtBs(roundBs(openBalance, bcvRate)), fontFamily = JetBrainsMonoFamily, fontSize = 11.sp)
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "${supInvoices.size} factura(s) registrada(s)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (!sup.active) {
                                    TextButton(onClick = { onRestoreSupplier(sup) }) {
                                        Text("Restaurar")
                                    }
                                } else {
                                    IconButton(onClick = { editorTarget = true to sup }) {
                                        Icon(Icons.Outlined.Edit, contentDescription = "Editar proveedor")
                                    }
                                    IconButton(onClick = { deleteTarget = sup }) {
                                        Icon(Icons.Outlined.Delete, contentDescription = "Eliminar proveedor", tint = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (editorTarget.first) {
        SupplierEditorDialog(
            existing = editorTarget.second,
            onDismiss = { editorTarget = false to null },
            onSave = { name, rif, phone, contact, addr, notes ->
                val ok = onSaveSupplier(editorTarget.second?.id, name, rif, phone, contact, addr, notes)
                if (ok) editorTarget = false to null
                ok
            }
        )
    }

    deleteTarget?.let { sup ->
        val hasHistory = invoices.any {
            PayableCategory.fromRaw(it.payableCategory) == PayableCategory.SUPPLIER &&
                (it.supplierId == sup.id || it.supplierName.equals(sup.name, ignoreCase = true))
        }
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(if (hasHistory) "Archivar Proveedor" else "Eliminar Proveedor") },
            text = {
                Text(
                    if (hasHistory) {
                        "'${sup.name}' posee facturas registradas. Al archivarlo dejará de aparecer en listas activas pero conservará todo su historial financiero y cuentas por pagar."
                    } else {
                        "¿Deseas eliminar permanentemente a '${sup.name}'? No tiene facturas asociadas."
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteOrArchiveSupplier(sup)
                        deleteTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text(if (hasHistory) "Archivar" else "Eliminar") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancelar") }
            }
        )
    }
}

@Composable
private fun SupplierEditorDialog(
    existing: SupplierEntity?,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, String, String) -> Boolean
) {
    var name by remember(existing?.id) { mutableStateOf(existing?.name.orEmpty()) }
    var rif by remember(existing?.id) { mutableStateOf(existing?.rif.orEmpty()) }
    var phone by remember(existing?.id) { mutableStateOf(existing?.phone.orEmpty()) }
    var contact by remember(existing?.id) { mutableStateOf(existing?.contactName.orEmpty()) }
    var address by remember(existing?.id) { mutableStateOf(existing?.address.orEmpty()) }
    var notes by remember(existing?.id) { mutableStateOf(existing?.notes.orEmpty()) }

    ChemaModalDialog(
        onDismissRequest = onDismiss,
        fillMaxHeight = false,
        maxHeight = 620.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (existing == null) "Nuevo Proveedor / Empresa" else "Editar Proveedor",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onDismiss) {
                Icon(Icons.Filled.Close, contentDescription = "Cerrar")
            }
        }
        Spacer(Modifier.height(8.dp))
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
        ) {
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nombre o Razón Social *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = rif, onValueChange = { rif = it }, label = { Text("RIF") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Teléfono") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = contact, onValueChange = { contact = it }, label = { Text("Persona de Contacto") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Dirección") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notas / Condiciones") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)
        ) {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
            Button(onClick = { onSave(name, rif, phone, contact, address, notes) }) {
                Text("Guardar")
            }
        }
    }
}



