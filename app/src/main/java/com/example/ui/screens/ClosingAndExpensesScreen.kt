package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.example.data.model.ExpenseCategory
import com.example.data.model.PaymentMethodType
import com.example.data.model.PosTransactionEntity
import com.example.data.model.ReportModality
import com.example.data.model.TransactionType
import com.example.data.model.computeTransactionChangeDelivered
import com.example.data.model.computeTransactionProductsSold
import com.example.data.model.computeTransactionRealReceivedExact
import com.example.data.model.effectivePeriodLabel
import com.example.data.model.effectivePeriodStartMillis
import com.example.data.model.formatMonthKeyLabel
import com.example.data.model.monthKeyFromMillis
import com.example.data.model.monthRangeMillis
import com.example.data.model.roundBs
import com.example.ui.components.AdminPinDialog
import com.example.ui.components.EditTransactionPaymentsDialog
import com.example.ui.components.fmtBs
import com.example.ui.components.fmtBsExact
import com.example.ui.components.fmtQty
import com.example.ui.components.fmtUsd
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.viewmodel.ChemaViewModel
import com.example.util.ExcelHelper
import com.example.util.PdfGenerator
import com.example.util.ShareHelper
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class ExpenseFilterMode(val label: String) {
    DAY("Día Seleccionado"),
    CURRENT_PERIOD("Período Actual"),
    MONTH("Por Mes"),
    ALL("Histórico")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClosingAndExpensesScreen(
    vm: ChemaViewModel,
    onOpenSettings: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val business by vm.activeBusiness.collectAsState()
    val prefs by vm.prefs.collectAsState()
    val transactions by vm.transactions.collectAsState()
    val expenses by vm.expenses.collectAsState()
    val closings by vm.dailyClosings.collectAsState()
    val photoDrafts by vm.closingPhotoDrafts.collectAsState()

    val dateKeyFmt = remember { SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()) }
    var selectedDateKey by remember { mutableStateOf(dateKeyFmt.format(Date())) }
    var showDatePicker by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableIntStateOf(0) } // 0=Cierre Diario, 1=Gastos y Egresos
    var selectedModality by remember { mutableStateOf(ReportModality.COMPLETE) }
    var expenseFilterMode by remember { mutableStateOf(ExpenseFilterMode.DAY) }
    var pinVerifyEditTarget by remember { mutableStateOf<PosTransactionEntity?>(null) }
    var editPaymentsTx by remember { mutableStateOf<PosTransactionEntity?>(null) }
    var verifiedAdminPin by remember { mutableStateOf("") }

    val activePeriodStart = remember(business?.activePeriodStartMillis) {
        effectivePeriodStartMillis(business)
    }
    val activePeriodText = remember(business?.activePeriodStartMillis, business?.activePeriodLabel) {
        effectivePeriodLabel(business)
    }
    val availableExpenseMonths = remember(expenses) {
        val currentKey = monthKeyFromMillis(System.currentTimeMillis())
        (expenses.map { monthKeyFromMillis(it.createdAtMillis) } + currentKey)
            .distinct()
            .sortedDescending()
    }
    var selectedExpenseMonth by remember(availableExpenseMonths) {
        mutableStateOf(availableExpenseMonths.firstOrNull() ?: monthKeyFromMillis(System.currentTimeMillis()))
    }

    val summary = remember(selectedDateKey, transactions, expenses, closings, photoDrafts, prefs.bcvRate) {
        vm.computeDailySummary(selectedDateKey)
    }

    var closingNotes by remember(selectedDateKey, summary.savedClosing) {
        mutableStateOf(summary.savedClosing?.notes ?: "")
    }

    var pendingCameraPath by remember { mutableStateOf<String?>(null) }
    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { ok ->
        if (ok && pendingCameraPath != null) {
            vm.addClosingSupportPhoto(selectedDateKey, pendingCameraPath!!)
        }
        pendingCameraPath = null
    }

    val camPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val (file, uri) = ShareHelper.createCameraPhotoFile(context)
            pendingCameraPath = file.absolutePath
            cameraLauncher.launch(uri)
        } else {
            vm.notifyMessage("Permiso de cámara denegado")
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            ShareHelper.saveCompressedSupportPhoto(context, uri)?.let { path ->
                vm.addClosingSupportPhoto(selectedDateKey, path)
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = selectedTab) {
            Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Cierre Diario") })
            Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Gastos y Egresos") })
        }

        if (selectedTab == 0) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    OutlinedTextField(
                        value = selectedDateKey,
                        onValueChange = { if (it.length <= 10) selectedDateKey = it },
                        label = { Text("Fecha del Cierre (YYYY-MM-DD)") },
                        leadingIcon = { Icon(Icons.Outlined.CalendarToday, contentDescription = null) },
                        trailingIcon = {
                            IconButton(onClick = { showDatePicker = true }) {
                                Icon(Icons.Outlined.EditCalendar, contentDescription = "Seleccionar fecha en calendario")
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Modalidad de Cierre y Exportación", style = MaterialTheme.typography.labelMedium)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(ReportModality.entries) { m ->
                                FilterChip(
                                    selected = selectedModality == m,
                                    onClick = { selectedModality = m },
                                    label = { Text(m.label, fontSize = 12.sp) }
                                )
                            }
                        }
                    }
                }

                if (selectedModality != ReportModality.DETAILED) {
                    // Financial Summary Card
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Resumen del Día ($selectedDateKey)", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "BCV: ${String.format(Locale.US, "%.2f", summary.bcvRate)} Bs",
                                        fontFamily = JetBrainsMonoFamily,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                val salesOpsCount = summary.dayTransactions.count {
                                    it.txType != TransactionType.WASTE.name && it.txType != TransactionType.RETURN.name
                                }
                                val productOpsCount = summary.dayTransactions.count {
                                    it.txType != TransactionType.WASTE.name &&
                                        it.txType != TransactionType.RETURN.name &&
                                        it.txType != TransactionType.CREDIT_PAYMENT.name &&
                                        it.txType != TransactionType.ADVANCE.name &&
                                        !com.example.data.model.isManualCreditTransaction(it)
                                }
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                    Text("Vendido en Productos ($productOpsCount):", style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        "${fmtUsd(summary.totalProductsSoldUsd)} (${fmtBs(summary.totalProductsSoldBs)})",
                                        fontFamily = JetBrainsMonoFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                    Text("Real Recibido / Entrante ($salesOpsCount ops):", style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        "${fmtUsd(summary.totalIncomeUsd)} (${fmtBsExact(summary.totalIncomeBsExact)})",
                                        fontFamily = JetBrainsMonoFamily,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                    Text("Vueltos Entregados:")
                                    Text("-${fmtUsd(summary.totalChangeUsd)} (-${fmtBsExact(summary.totalChangeBsExact)})", fontFamily = JetBrainsMonoFamily, color = MaterialTheme.colorScheme.secondary)
                                }
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                    Text("Egresos / Gastos (${summary.dayExpenses.size}):")
                                    Text("-${fmtUsd(summary.totalExpensesUsd)} (-${fmtBs(summary.totalExpensesBs)})", fontFamily = JetBrainsMonoFamily, color = MaterialTheme.colorScheme.error)
                                }
                                HorizontalDivider()
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                    Text("SALDO NETO REAL", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(fmtUsd(summary.netCashUsd), fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = MaterialTheme.colorScheme.primary)
                                        Text(fmtBsExact(summary.netCashBsExact), fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }

                    // Breakdown by Payment Method, Pago Móvil Banks & POS Banks
                    item {
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Desglose por Método de Pago", style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            "Dinero real ingresado por vía y banco",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    TextButton(onClick = onOpenSettings, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)) {
                                        Text("Config. Bancos", fontSize = 11.sp)
                                    }
                                }
                                if (summary.methodBreakdowns.isEmpty()) {
                                    Text("Sin ingresos registrados en esta fecha.", style = MaterialTheme.typography.bodySmall)
                                } else {
                                    summary.methodBreakdowns.forEach { m ->
                                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                            Text(m.label, style = MaterialTheme.typography.bodyMedium)
                                            val rightTxt = if (m.currency == "BS") {
                                                "${String.format(Locale.US, "%.2f", m.amountOriginal)} Bs (${fmtUsd(m.amountUsdEq)})"
                                            } else {
                                                "${fmtUsd(m.amountOriginal)} (${fmtBs(m.amountBsEq)})"
                                            }
                                            Text(rightTxt, fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                        }
                                    }
                                }
                                if (summary.pagoMovilBankBreakdowns.isNotEmpty()) {
                                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                                    Text("Totales por Banco Pago Móvil (Bs)", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                                    summary.pagoMovilBankBreakdowns.forEach { b ->
                                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                            Text("PM ${b.bankName}", style = MaterialTheme.typography.bodyMedium)
                                            Text("${fmtBsExact(b.amountBsExact)} (${fmtUsd(b.amountUsdEq)})", fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                        }
                                    }
                                }
                                if (summary.posBankBreakdowns.isNotEmpty()) {
                                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                                    Text("Totales por Banco POS (Bs)", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                                    summary.posBankBreakdowns.forEach { b ->
                                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                            Text("Punto ${b.bankName}", style = MaterialTheme.typography.bodyMedium)
                                            Text("${fmtBsExact(b.amountBsExact)} (${fmtUsd(b.amountUsdEq)})", fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (selectedModality != ReportModality.SUMMARY) {
                    item {
                        Text(
                            "Operaciones Detalladas (${summary.dayTransactions.size})",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    if (summary.dayTransactions.isEmpty()) {
                        item {
                            Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                Text("Sin operaciones en esta fecha.", modifier = Modifier.padding(14.dp), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    } else {
                        val tf = SimpleDateFormat("HH:mm", Locale.getDefault())
                        items(summary.dayTransactions, key = { "close_tx_${it.id}" }) { tx ->
                            val txType = TransactionType.fromRaw(tx.txType)
                            val (prodUsd, prodBs) = computeTransactionProductsSold(tx)
                            val (recUsd, recBsExact) = computeTransactionRealReceivedExact(tx)
                            val (chgUsd, chgBs) = computeTransactionChangeDelivered(tx)
                            val payStr = tx.payments.joinToString(" | ") { p ->
                                val bk = if (p.bank.isNotBlank()) " (${p.bank})" else ""
                                val rf = if (p.reference.isNotBlank()) " #${p.reference}" else ""
                                "${PaymentMethodType.fromRaw(p.method).label}$bk: ${String.format(Locale.US, "%.2f", p.amountOriginal)} ${p.currency}$rf"
                            }
                            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                        Text("#${tx.controlNumber}${tx.suffix} [${txType.label}] • ${tf.format(Date(tx.createdAtMillis))}", style = MaterialTheme.typography.labelLarge)
                                        Text(
                                            if (txType == TransactionType.CREDIT_PAYMENT) "Abono: ${fmtUsd(tx.totalUsd)} (${fmtBs(tx.totalBs)})"
                                            else "Prod: ${fmtUsd(prodUsd)} (${fmtBs(prodBs)})",
                                            fontFamily = JetBrainsMonoFamily,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Text("Vend: ${tx.employeeName} | Cliente: ${tx.customerName.ifBlank { "Contado" }}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    tx.items.forEach { item ->
                                        Text("• ${fmtQty(item.quantity, item.soldByWeight)} ${item.description} (${fmtUsd(item.totalUsd)})", style = MaterialTheme.typography.bodySmall)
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
                                    if (txType != TransactionType.RETURN && txType != TransactionType.WASTE) {
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                            TextButton(
                                                onClick = { pinVerifyEditTarget = tx },
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                            ) {
                                                Icon(Icons.Outlined.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Corregir Pago", fontSize = 11.sp)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (summary.dayExpenses.isNotEmpty()) {
                        item {
                            Text("Egresos del Día (${summary.dayExpenses.size})", style = MaterialTheme.typography.titleMedium)
                        }
                        items(summary.dayExpenses, key = { "close_exp_${it.id}" }) { exp ->
                            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                                Row(Modifier.fillMaxWidth().padding(12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(exp.description, style = MaterialTheme.typography.labelLarge)
                                        Text("${ExpenseCategory.fromRaw(exp.category).label} • ${exp.paymentMethod}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Text("-${fmtUsd(exp.amountUsd)} (-${fmtBs(exp.amountBs)})", fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                // Photographic Supports
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Soportes Fotográficos (Lotes POS / Comprobantes)", style = MaterialTheme.typography.titleSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                                        if (granted) {
                                            val (file, uri) = ShareHelper.createCameraPhotoFile(context)
                                            pendingCameraPath = file.absolutePath
                                            cameraLauncher.launch(uri)
                                        } else {
                                            camPermLauncher.launch(Manifest.permission.CAMERA)
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Outlined.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Tomar Foto", fontSize = 12.sp)
                                }
                                OutlinedButton(
                                    onClick = {
                                        galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Galería", fontSize = 12.sp)
                                }
                            }

                            if (summary.photoPaths.isNotEmpty()) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(summary.photoPaths) { path ->
                                        Box {
                                            AsyncImage(
                                                model = File(path),
                                                contentDescription = "Soporte de cierre",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .size(90.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                            )
                                            FilledIconButton(
                                                onClick = { vm.removeClosingSupportPhoto(selectedDateKey, path) },
                                                modifier = Modifier.align(Alignment.TopEnd).size(24.dp),
                                                colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.error)
                                            ) {
                                                Icon(Icons.Filled.Close, contentDescription = "Quitar foto", modifier = Modifier.size(14.dp))
                                            }
                                        }
                                    }
                                }
                            }

                            OutlinedTextField(
                                value = closingNotes,
                                onValueChange = { closingNotes = it },
                                label = { Text("Notas u observaciones del cierre") },
                                minLines = 2,
                                modifier = Modifier.fillMaxWidth()
                            )

                            Button(
                                onClick = { vm.saveDailyClosing(summary, closingNotes) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Guardar Cierre")
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        val biz = business ?: return@OutlinedButton
                                        vm.saveDailyClosing(summary, closingNotes) ?: return@OutlinedButton
                                        val xlsx = ExcelHelper.exportDailyClosingXlsx(
                                            context = context,
                                            businessName = biz.name,
                                            dateKey = selectedDateKey,
                                            summary = summary.toPeriodFinancialSummary(),
                                            modality = selectedModality
                                        )
                                        ShareHelper.shareFile(
                                            context,
                                            xlsx,
                                            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                            "Cierre Diario Excel $selectedDateKey"
                                        )
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Outlined.TableChart, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Excel (${selectedModality.label})", fontSize = 12.sp)
                                }
                                OutlinedButton(
                                    onClick = {
                                        val biz = business ?: return@OutlinedButton
                                        val closing = vm.saveDailyClosing(summary, closingNotes) ?: return@OutlinedButton
                                        val pdf = PdfGenerator.generateDailyClosingPdf(
                                            context = context,
                                            business = biz,
                                            closing = closing,
                                            methodTotals = summary.methodTotals,
                                            bankTotalsBs = summary.bankTotalsBs,
                                            pagoMovilBankTotalsBs = summary.pagoMovilBankTotalsBs,
                                            dayTransactions = summary.dayTransactions,
                                            dayExpenses = summary.dayExpenses,
                                            modality = selectedModality,
                                            summary = summary.toPeriodFinancialSummary()
                                        )
                                        ShareHelper.shareFile(context, pdf, "application/pdf", "Cierre Diario $selectedDateKey")
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("PDF (${selectedModality.label})", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Expenses Tab
            var category by remember { mutableStateOf(ExpenseCategory.SUPPLIES) }
            var desc by remember { mutableStateOf("") }
            var currency by remember { mutableStateOf("BS") }
            var amountTxt by remember { mutableStateOf("") }
            var method by remember { mutableStateOf("Pago Móvil") }
            var reference by remember { mutableStateOf("") }
            val displayedExpenses = remember(expenses, expenseFilterMode, selectedDateKey, activePeriodStart, selectedExpenseMonth) {
                when (expenseFilterMode) {
                    ExpenseFilterMode.DAY -> expenses.filter { it.dateKey == selectedDateKey }
                    ExpenseFilterMode.CURRENT_PERIOD -> expenses.filter { it.createdAtMillis >= activePeriodStart }
                    ExpenseFilterMode.MONTH -> {
                        val (mStart, mEndEx) = monthRangeMillis(selectedExpenseMonth)
                        expenses.filter { it.createdAtMillis in mStart until mEndEx }
                    }
                    ExpenseFilterMode.ALL -> expenses
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "Egresos Eventuales / Salidas Inmediatas de Caja",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "Registra aquí gastos puntuales o pagos inmediatos sin factura por pagar previa. Los pagos realizados en Cuentas por Pagar (proveedores, nómina, alquiler, servicios) se reflejan aquí automáticamente sin duplicarse.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Registrar Egreso Eventual", style = MaterialTheme.typography.titleMedium)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(ExpenseCategory.entries.filter { it != ExpenseCategory.MERCHANDISE }) { cat ->
                                    FilterChip(
                                        selected = category == cat,
                                        onClick = { category = cat },
                                        label = { Text(cat.label, fontSize = 11.sp) }
                                    )
                                }
                            }
                            OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Descripción del gasto *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = amountTxt,
                                    onValueChange = { amountTxt = it },
                                    label = { Text("Monto *") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                FilterChip(selected = currency == "BS", onClick = { currency = "BS" }, label = { Text("Bs") })
                                FilterChip(selected = currency == "USD", onClick = { currency = "USD" }, label = { Text("$") })
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(value = method, onValueChange = { method = it }, label = { Text("Método") }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(value = reference, onValueChange = { reference = it }, label = { Text("Ref.") }, singleLine = true, modifier = Modifier.weight(1f))
                            }
                            Button(
                                onClick = {
                                    val amt = amountTxt.replace(",", ".").toDoubleOrNull() ?: 0.0
                                    vm.registerExpense(category, desc, currency, amt, method, reference, selectedDateKey)
                                    desc = ""; amountTxt = ""; reference = ""
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Registrar Egreso")
                            }
                        }
                    }
                }

                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(ExpenseFilterMode.entries) { mode ->
                                FilterChip(
                                    selected = expenseFilterMode == mode,
                                    onClick = { expenseFilterMode = mode },
                                    label = {
                                        val lbl = when (mode) {
                                            ExpenseFilterMode.DAY -> "Día ($selectedDateKey)"
                                            ExpenseFilterMode.CURRENT_PERIOD -> "Período ($activePeriodText)"
                                            else -> mode.label
                                        }
                                        Text(lbl, fontSize = 11.sp)
                                    }
                                )
                            }
                        }
                        if (expenseFilterMode == ExpenseFilterMode.MONTH) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(availableExpenseMonths) { mk ->
                                    FilterChip(
                                        selected = selectedExpenseMonth == mk,
                                        onClick = { selectedExpenseMonth = mk },
                                        label = { Text(formatMonthKeyLabel(mk), fontSize = 11.sp) }
                                    )
                                }
                            }
                        }
                    }
                }

                items(displayedExpenses, key = { it.id }) { exp ->
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(exp.description, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f, fill = false))
                                    if (exp.id.startsWith("exp_spay_")) {
                                        Badge(containerColor = MaterialTheme.colorScheme.tertiaryContainer) {
                                            Text("Auto CxP", fontSize = 9.sp, color = MaterialTheme.colorScheme.onTertiaryContainer)
                                        }
                                    }
                                }
                                val datePrefix = if (expenseFilterMode != ExpenseFilterMode.DAY) "${exp.dateKey} • " else ""
                                Text(
                                    "$datePrefix${ExpenseCategory.fromRaw(exp.category).label} • ${exp.paymentMethod} ${if (exp.reference.isNotBlank()) "Ref:${exp.reference}" else ""}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("-${fmtUsd(exp.amountUsd)}", fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                                Text("-${fmtBs(exp.amountBs)}", fontFamily = JetBrainsMonoFamily, fontSize = 11.sp)
                            }
                            IconButton(onClick = { vm.deleteExpense(exp.id) }) {
                                Icon(Icons.Outlined.Delete, contentDescription = "Eliminar gasto")
                            }
                        }
                    }
                }
            }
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

    if (showDatePicker) {
        val initMs = runCatching { dateKeyFmt.parse(selectedDateKey.trim())?.time }.getOrNull() ?: System.currentTimeMillis()
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = localMillisToUtcPickerMillis(initMs))
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { utcMs ->
                        selectedDateKey = dateKeyFmt.format(Date(utcPickerMillisToLocalMillis(utcMs)))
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
}
