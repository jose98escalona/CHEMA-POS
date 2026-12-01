package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ManageSearch
import androidx.compose.material.icons.automirrored.outlined.AssignmentReturn
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.*
import com.example.ui.components.*
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.viewmodel.ChemaViewModel
import com.example.ui.viewmodel.DebtPriorityChoice
import com.example.ui.viewmodel.ShortfallChoice
import java.util.Locale
import kotlin.math.abs

import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PosScreen(
    vm: ChemaViewModel,
    onOpenSalesSearch: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val business by vm.activeBusiness.collectAsState()
    val prefs by vm.prefs.collectAsState()
    val employees by vm.employees.collectAsState()
    val activeEmployee by vm.activeEmployee.collectAsState()
    val products by vm.products.collectAsState()
    val combos by vm.combos.collectAsState()
    val customers by vm.customers.collectAsState()
    val heldInvoices by vm.heldInvoices.collectAsState()
    val cart by vm.cart.collectAsState()
    val posPrompt by vm.posPrompt.collectAsState()
    val lastCompletedTx by vm.lastCompletedTx.collectAsState()
    val isProcessing by vm.isProcessingOperation.collectAsState()

    val transactions by vm.transactions.collectAsState()
    val dailyClosings by vm.dailyClosings.collectAsState()
    val bcvRate = remember(cart.customDateKey, prefs.bcvRate, dailyClosings, transactions) {
        vm.resolveCartBcvRate(cart)
    }
    val totals = remember(cart, bcvRate) { vm.computeTotals(cart, bcvRate) }

    val dateKeyFmt = remember { SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()) }
    val todayKey = remember { dateKeyFmt.format(Date()) }
    var showInvoiceDatePicker by remember { mutableStateOf(false) }

    var productQuery by remember { mutableStateOf("") }
    var customerQuery by remember { mutableStateOf("") }
    var showScanner by remember { mutableStateOf(false) }
    var showComboPicker by remember { mutableStateOf(false) }
    var showHeldList by remember { mutableStateOf(false) }
    var showSaveHeldDialog by remember { mutableStateOf(false) }
    var showNewCustomerDialog by remember { mutableStateOf(false) }
    var showPaymentDialog by remember { mutableStateOf(false) }
    var showChangeDialog by remember { mutableStateOf(false) }
    var showEditControlDialog by remember { mutableStateOf(false) }
    var showReturnByInvoiceDialog by remember { mutableStateOf(false) }
    var showDiscountDialog by remember { mutableStateOf(false) }
    var editLineBsIndex by remember { mutableStateOf<Int?>(null) }
    var editLineQtyIndex by remember { mutableStateOf<Int?>(null) }
    var editDebtLineQtyIndex by remember { mutableStateOf<Int?>(null) }
    var pinActionRequest by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    var specialMovementDialog by remember { mutableStateOf<Boolean?>(null) } // true=waste
    var pendingAdminSwitchTarget by remember { mutableStateOf<EmployeeEntity?>(null) }
    var showCustomerPicker by remember { mutableStateOf(false) }
    val isCurrentUserAdmin = activeEmployee?.role == EmployeeRole.ADMIN.name

    val matchingProducts = remember(productQuery, products) {
        val q = productQuery.trim()
        if (q.isBlank()) emptyList()
        else products.filter {
            it.description.contains(q, ignoreCase = true) || it.barcode.contains(q, ignoreCase = true)
        }.take(6)
    }

    val matchingCustomers = remember(customerQuery, customers) {
        val q = customerQuery.trim()
        val qNorm = normalizeCedulaLookupKey(q)
        if (q.isBlank()) emptyList()
        else customers.filter {
            it.active && (
                it.name.contains(q, ignoreCase = true) ||
                    it.docId.contains(q, ignoreCase = true) ||
                    (qNorm.length >= 3 && normalizeCedulaLookupKey(it.docId).contains(qNorm))
                )
        }.take(5)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1. Operational Strip (Control #, Seller, Delivery, Held Invoices)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("FACTURA / CONTROL", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "#${business?.nextControlNumber ?: 1}",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 20.sp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                IconButton(
                                    onClick = { showEditControlDialog = true },
                                    modifier = Modifier.size(32.dp).testTag("edit_control_number_button")
                                ) {
                                    Icon(
                                        Icons.Outlined.Edit,
                                        contentDescription = "Editar correlativo de factura",
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }

                        // Seller quick selector
                        var empMenu by remember { mutableStateOf(false) }
                        Box {
                            OutlinedButton(
                                onClick = { empMenu = true },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("pos_seller_dropdown")
                            ) {
                                Icon(Icons.Outlined.Person, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(activeEmployee?.name ?: "Vendedor", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
                            }
                            DropdownMenu(expanded = empMenu, onDismissRequest = { empMenu = false }) {
                                employees.filter { it.active }.forEach { emp ->
                                    DropdownMenuItem(
                                        text = { Text("${emp.code} - ${emp.name} (${if (emp.role == "ADMIN") "Admin" else "Cajero"})") },
                                        onClick = {
                                            empMenu = false
                                            if (!isCurrentUserAdmin && emp.role == EmployeeRole.ADMIN.name) {
                                                pendingAdminSwitchTarget = emp
                                            } else {
                                                vm.selectEmployee(emp.id)
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // Adjustable Invoice Date row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val activeDateLabel = cart.customDateKey ?: todayKey
                        val isPastDate = cart.customDateKey != null
                        OutlinedButton(
                            onClick = { showInvoiceDatePicker = true },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.testTag("pos_invoice_date_button")
                        ) {
                            Icon(Icons.Outlined.CalendarToday, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (isPastDate) "Fecha venta: $activeDateLabel" else "Fecha venta: Hoy ($todayKey)",
                                fontSize = 11.sp
                            )
                        }
                        if (isPastDate) {
                            TextButton(
                                onClick = { vm.setCartInvoiceDate(null) },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                                modifier = Modifier.testTag("pos_invoice_date_reset_today")
                            ) {
                                Text("Volver a Hoy", fontSize = 11.sp)
                            }
                        }
                    }

                    AnimatedVisibility(visible = cart.customDateKey != null) {
                        val dk = cart.customDateKey.orEmpty()
                        val fromClosing = vm.hasClosingRateForDateKey(dk)
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Fecha ajustada ($dk) • Tasa BCV aplicada: ${String.format(Locale.US, "%.2f", bcvRate)} Bs/$" +
                                    if (fromClosing) " (tasa del cierre de esa fecha)" else " (histórica/vigente)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }

                    // Held Invoices, Delivery & Sales Search row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = { showSaveHeldDialog = true },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Outlined.PauseCircle, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(3.dp))
                            Text("Pausar", fontSize = 11.sp, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { showHeldList = true },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Outlined.RestorePage, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(3.dp))
                            Text("Espera (${heldInvoices.size})", fontSize = 11.sp, maxLines = 1)
                        }
                        FilterChip(
                            selected = cart.deliveryEnabled,
                            onClick = {
                                vm.setDelivery(!cart.deliveryEnabled, cart.deliveryAddress, cart.deliveryFeeInput, cart.deliveryCurrency)
                            },
                            label = { Text("Delivery", fontSize = 11.sp, maxLines = 1) },
                            leadingIcon = { Icon(Icons.Outlined.DeliveryDining, contentDescription = null, modifier = Modifier.size(15.dp)) }
                        )
                        FilledTonalIconButton(
                            onClick = onOpenSalesSearch,
                            modifier = Modifier.size(38.dp).testTag("pos_sales_search_shortcut")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ManageSearch, contentDescription = "Buscar Ventas", modifier = Modifier.size(18.dp))
                        }
                    }

                    AnimatedVisibility(visible = cart.deliveryEnabled) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = cart.deliveryAddress,
                                onValueChange = { vm.setDelivery(true, it, cart.deliveryFeeInput, cart.deliveryCurrency) },
                                label = { Text("Dirección de entrega") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = cart.deliveryFeeInput,
                                    onValueChange = { vm.setDelivery(true, cart.deliveryAddress, it, cart.deliveryCurrency) },
                                    label = { Text("Costo Delivery") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                FilterChip(
                                    selected = cart.deliveryCurrency == "USD",
                                    onClick = { vm.setDelivery(true, cart.deliveryAddress, cart.deliveryFeeInput, "USD") },
                                    label = { Text("$") }
                                )
                                FilterChip(
                                    selected = cart.deliveryCurrency == "BS",
                                    onClick = { vm.setDelivery(true, cart.deliveryAddress, cart.deliveryFeeInput, "BS") },
                                    label = { Text("Bs") }
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Product Search + Scanner + Combo Button
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedTextField(
                            value = productQuery,
                            onValueChange = { productQuery = it },
                            label = { Text("Buscar producto o código...") },
                            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                            trailingIcon = {
                                if (productQuery.isNotBlank()) {
                                    IconButton(onClick = { productQuery = "" }) {
                                        Icon(Icons.Filled.Clear, contentDescription = "Limpiar búsqueda")
                                    }
                                }
                            },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("pos_product_search")
                        )
                        FilledTonalIconButton(
                            onClick = { showScanner = true },
                            modifier = Modifier.size(52.dp).testTag("pos_scan_button")
                        ) {
                            Icon(Icons.Filled.QrCodeScanner, contentDescription = "Escanear código")
                        }
                        FilledTonalIconButton(
                            onClick = { showComboPicker = true },
                            modifier = Modifier.size(52.dp).testTag("pos_combo_button")
                        ) {
                            Icon(Icons.Outlined.Inventory2, contentDescription = "Insertar Combo")
                        }
                    }

                    // Predictive results
                    matchingProducts.forEach { p ->
                        val priceBs = roundBs(p.salePriceUsd, bcvRate)
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    vm.addProductToCart(p, retailMode = p.soldByWeight, qty = 1.0)
                                    productQuery = ""
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(p.description, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "Cod: ${p.barcode} • Stock: ${fmtQty(p.stock, p.soldByWeight)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (p.stock <= p.minStock) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(fmtUsd(p.salePriceUsd), fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold)
                                    Text(fmtBs(priceBs), fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Cart Items + Loaded Debt Products
        if (cart.items.isEmpty() && cart.debtLines.isEmpty() && cart.manualCreditEntries.isEmpty() && cart.manualDebtUsd <= 0.005) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Outlined.ShoppingCart, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            "Carrito vacío. Busca, escanea un producto o registra un Avance / Abono.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        if (cart.debtLines.isNotEmpty()) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "PRODUCTOS DE DEUDA CARGADA (${cart.debtLines.size})",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                "Ya descontados de inventario al fiar. Ajusta cantidad o retira lo que no se pagará hoy.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            val prodDebtUsd = cart.debtLines.sumOf { it.totalUsd }
                            Text(
                                fmtUsd(prodDebtUsd),
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            Text(
                                fmtBs(roundBs(prodDebtUsd, bcvRate)),
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }

            itemsIndexed(cart.debtLines, key = { idx, d -> "${d.sourceTxId}_${d.lineKey}_$idx" }) { idx, dLine ->
                val dLineBs = roundBs(dLine.totalUsd, bcvRate)
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.25f))
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Badge(containerColor = MaterialTheme.colorScheme.secondaryContainer) {
                                        Text(
                                            "Deuda ${dLine.sourceControlLabel}",
                                            fontSize = 10.sp,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                    if (dLine.isPreviouslyPartial) {
                                        Badge(containerColor = MaterialTheme.colorScheme.tertiaryContainer) {
                                            Text("Abono previo", fontSize = 10.sp)
                                        }
                                    }
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(dLine.description, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Saldo línea: ${fmtUsd(dLine.originalRemainingUsd)} • Cant. máx: ${fmtQty(dLine.originalRemainingQty, dLine.soldByWeight)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { vm.removeDebtCartLine(idx) }) {
                                Icon(Icons.Outlined.Delete, contentDescription = "Retirar de este cobro", tint = MaterialTheme.colorScheme.error)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                val step = if (dLine.soldByWeight) 0.25 else 1.0
                                IconButton(
                                    onClick = { vm.updateDebtCartLineQuantity(idx, dLine.quantity - step) },
                                    modifier = Modifier.size(36.dp)
                                ) { Icon(Icons.Filled.RemoveCircleOutline, contentDescription = "Restar deuda") }

                                OutlinedButton(
                                    onClick = { editDebtLineQtyIndex = idx },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text(fmtQty(dLine.quantity, dLine.soldByWeight), fontFamily = JetBrainsMonoFamily)
                                }

                                IconButton(
                                    onClick = { vm.updateDebtCartLineQuantity(idx, dLine.quantity + step) },
                                    enabled = dLine.quantity < dLine.originalRemainingQty - 0.0005,
                                    modifier = Modifier.size(36.dp)
                                ) { Icon(Icons.Filled.AddCircleOutline, contentDescription = "Sumar deuda") }
                            }

                            Column(horizontalAlignment = Alignment.End) {
                                Text(fmtUsd(dLine.totalUsd), fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text(fmtBs(dLineBs), fontFamily = JetBrainsMonoFamily, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }

        if (cart.manualCreditEntries.isNotEmpty()) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "COBRO / ABONO DE CRÉDITO MANUAL (${cart.manualCreditEntries.size})",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Text(
                                "Saldo directo sin productos en carrito. Registra el abono o pago total abajo.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            val manSum = cart.manualCreditEntries.sumOf { it.remainingUsd }
                            Text(
                                fmtUsd(manSum),
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                fmtBs(roundBs(manSum, bcvRate)),
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
            items(cart.manualCreditEntries, key = { "manual_${it.txId}" }) { entry ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.25f))) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Badge(containerColor = MaterialTheme.colorScheme.tertiaryContainer) {
                                Text("Crédito Manual ${entry.controlLabel}", fontSize = 10.sp)
                            }
                            Text(entry.description, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Saldo pendiente: ${fmtUsd(entry.remainingUsd)} (${fmtBs(roundBs(entry.remainingUsd, bcvRate))})",
                                fontFamily = JetBrainsMonoFamily,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(onClick = { vm.removeManualCreditFromCart(entry.txId) }) {
                            Icon(Icons.Outlined.Delete, contentDescription = "Retirar crédito de este cobro", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }

        if (cart.manualDebtUsd > 0.005) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.25f))) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Saldo consolidado previo", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "${fmtUsd(cart.manualDebtUsd)} (${fmtBs(roundBs(cart.manualDebtUsd, bcvRate))})",
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        if (cart.items.isNotEmpty()) {
            itemsIndexed(cart.items) { idx, line ->
                val lineBs = roundBs(line.totalUsd, bcvRate)
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(line.description, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "P.U.: ${fmtUsd(line.unitPriceUsd)} (${fmtBs(roundBs(line.unitPriceUsd, bcvRate))})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { vm.removeCartItem(idx) }) {
                                Icon(Icons.Outlined.Delete, contentDescription = "Quitar", tint = MaterialTheme.colorScheme.error)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                IconButton(
                                    onClick = { vm.updateCartItemQuantity(idx, line.quantity - if (line.soldByWeight) 0.25 else 1.0) },
                                    modifier = Modifier.size(36.dp)
                                ) { Icon(Icons.Filled.RemoveCircleOutline, contentDescription = "Restar") }

                                OutlinedButton(
                                    onClick = { editLineQtyIndex = idx },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text(fmtQty(line.quantity, line.soldByWeight), fontFamily = JetBrainsMonoFamily)
                                }

                                IconButton(
                                    onClick = { vm.updateCartItemQuantity(idx, line.quantity + if (line.soldByWeight) 0.25 else 1.0) },
                                    modifier = Modifier.size(36.dp)
                                ) { Icon(Icons.Filled.AddCircleOutline, contentDescription = "Sumar") }

                                FilterChip(
                                    selected = line.retailMode,
                                    onClick = { vm.toggleCartItemRetailMode(idx) },
                                    label = { Text("Detal", fontSize = 11.sp) }
                                )
                            }

                            Column(
                                horizontalAlignment = Alignment.End,
                                modifier = if (isCurrentUserAdmin) {
                                    Modifier.clickable { editLineBsIndex = idx }
                                } else {
                                    Modifier
                                }
                            ) {
                                Text(fmtUsd(line.totalUsd), fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text(
                                    if (isCurrentUserAdmin) "${fmtBs(lineBs)} ✎" else fmtBs(lineBs),
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 12.sp,
                                    color = if (isCurrentUserAdmin) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // 4. Customer / Debtor + Cash Advance (+10%)
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Cliente / Deudor", style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                onClick = { showCustomerPicker = true },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier.testTag("pos_open_customer_list_button")
                            ) {
                                Icon(Icons.Outlined.Groups, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Ver Lista", fontSize = 12.sp)
                            }
                            TextButton(
                                onClick = { showNewCustomerDialog = true },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier.testTag("pos_new_customer_button")
                            ) {
                                Icon(Icons.Filled.PersonAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("+ Nuevo", fontSize = 12.sp)
                            }
                        }
                    }

                    if (cart.selectedCustomer == null) {
                        OutlinedTextField(
                            value = customerQuery,
                            onValueChange = { customerQuery = it },
                            label = { Text("Contado / Cliente General (buscar Cédula o Nombre)...") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        matchingCustomers.forEach { c ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        vm.selectCartCustomer(c)
                                        customerQuery = ""
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text("${c.name} (${c.docId})", style = MaterialTheme.typography.labelLarge)
                                        if (c.phone.isNotBlank() || c.address.isNotBlank()) {
                                            Text(listOfNotNull(c.phone.takeIf { it.isNotBlank() }, c.address.takeIf { it.isNotBlank() }).joinToString(" • "), style = MaterialTheme.typography.bodySmall)
                                        }
                                        if (c.notes.isNotBlank()) {
                                            Text(c.notes, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    val cDebt = effectiveCustomerPendingDebtUsd(c, transactions)
                                    if (cDebt > 0.005) {
                                        Badge(containerColor = MaterialTheme.colorScheme.secondaryContainer) {
                                            Text("Deuda ${fmtUsd(cDebt)}", color = MaterialTheme.colorScheme.onSecondaryContainer)
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        val cust = cart.selectedCustomer!!
                        val custDebt = remember(cust, transactions) {
                            effectiveCustomerPendingDebtUsd(cust, transactions)
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text("${cust.name} (${cust.docId})", style = MaterialTheme.typography.titleSmall)
                                        if (cust.phone.isNotBlank() || cust.address.isNotBlank()) {
                                            Text(
                                                listOfNotNull(
                                                    cust.phone.takeIf { it.isNotBlank() }?.let { "Tel: $it" },
                                                    cust.address.takeIf { it.isNotBlank() }
                                                ).joinToString(" | "),
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        }
                                        if (cust.notes.isNotBlank()) {
                                            Text("Nota: ${cust.notes}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    IconButton(onClick = { vm.selectCartCustomer(null) }) {
                                        Icon(Icons.Filled.Close, contentDescription = "Quitar cliente")
                                    }
                                }
                                if (custDebt > 0.005) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "Deuda: ${fmtUsd(custDebt)} (${fmtBs(roundBs(custDebt, bcvRate))})",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.secondary
                                        )
                                        if (cart.loadedDebtUsd <= 0.005) {
                                            Button(
                                                onClick = { vm.loadCustomerDebtIntoCart() },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                            ) { Text("Cargar Cuenta", fontSize = 12.sp) }
                                        } else {
                                            Badge(containerColor = MaterialTheme.colorScheme.secondary) {
                                                Text("Deuda cargada en Caja", color = MaterialTheme.colorScheme.onSecondary)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider()

                    // Cash Advance (+10%)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = cart.advanceBsInput,
                            onValueChange = { vm.setAdvanceBs(it) },
                            label = { Text("Avance de Efectivo (Bs)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Cobro (+10%)", style = MaterialTheme.typography.bodySmall)
                            Text(
                                text = "${totals.advanceTotalBs.toLong()} Bs",
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }

        // 5. Multi-Payments, Change & Live Balance Banner
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Multi-Pagos y Vueltos", style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Button(
                                onClick = { showPaymentDialog = true },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("add_payment_button")
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("Pago", fontSize = 11.sp)
                            }
                            OutlinedButton(
                                onClick = { showChangeDialog = true },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Outlined.CurrencyExchange, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("Vuelto", fontSize = 11.sp)
                            }
                            OutlinedButton(
                                onClick = { showDiscountDialog = true },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("open_discount_dialog_button")
                            ) {
                                Icon(Icons.Outlined.Discount, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(3.dp))
                                Text("Desc.", fontSize = 11.sp)
                            }
                        }
                    }

                    cart.payments.forEachIndexed { idx, p ->
                        val methodLabel = PaymentMethodType.fromRaw(p.method).label
                        val extra = listOfNotNull(
                            p.bank.takeIf { it.isNotBlank() },
                            p.reference.takeIf { it.isNotBlank() }?.let { "Ref:$it" }
                        ).joinToString(" • ")
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(methodLabel, style = MaterialTheme.typography.labelLarge)
                                if (extra.isNotBlank()) Text(extra, style = MaterialTheme.typography.bodySmall)
                            }
                            Text(
                                "${String.format(Locale.US, "%.2f", p.amountOriginal)} ${p.currency}",
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold
                            )
                            IconButton(onClick = { vm.removePaymentSplit(idx) }, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Filled.Close, contentDescription = "Eliminar pago", modifier = Modifier.size(16.dp))
                            }
                        }
                    }

                    cart.changes.forEachIndexed { idx, ch ->
                        val cLabel = ChangeMethodType.fromRaw(ch.method).label
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("$cLabel ${if (ch.reference.isNotBlank()) "(${ch.reference})" else ""}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            Text(
                                "-${String.format(Locale.US, "%.2f", ch.amountOriginal)} ${ch.currency}",
                                fontFamily = JetBrainsMonoFamily,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            IconButton(onClick = { vm.removeChangeSplit(idx) }, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Filled.Close, contentDescription = "Eliminar vuelto", modifier = Modifier.size(16.dp))
                            }
                        }
                    }

                    // Live Totals & Balance Box
                    val isSurplus = totals.balanceUsd < -0.01
                    val isSettled = abs(totals.balanceUsd) <= 0.01
                    Surface(
                        color = when {
                            isSettled -> MaterialTheme.colorScheme.primaryContainer
                            isSurplus -> MaterialTheme.colorScheme.secondaryContainer
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (totals.discountUsd > 0.005) {
                                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                    Text("Subtotal:", style = MaterialTheme.typography.bodySmall)
                                    Text(fmtUsd(totals.grossOpTotalUsd), fontFamily = JetBrainsMonoFamily, fontSize = 12.sp)
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            "Descuento (-${fmtUsd(totals.discountUsd)})",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.tertiary
                                        )
                                        Text(
                                            "${cart.discountReason} • Aut: ${cart.discountAuthorizedByName} (${cart.discountAuthorizedByRole})",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    TextButton(
                                        onClick = { vm.clearCartDiscount() },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text("Quitar", fontSize = 11.sp)
                                    }
                                }
                            }
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                Text("Total Operación:", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "${fmtUsd(totals.grandTotalWithDebtUsd)}  •  ${fmtBs(totals.grandTotalBs)}",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                Text("Pagado Neto:", style = MaterialTheme.typography.bodyMedium)
                                Text(fmtUsd(totals.netPaidUsd), fontFamily = JetBrainsMonoFamily)
                            }
                            HorizontalDivider()
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = when {
                                        isSettled -> "SALDO CUADRADO"
                                        isSurplus -> "VUELTO POR ENTREGAR"
                                        else -> "FALTA POR COBRAR"
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = fmtUsd(abs(totals.balanceUsd)),
                                        fontFamily = JetBrainsMonoFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 22.sp,
                                        color = if (isSettled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                    )
                                    Text(
                                        text = fmtBs(abs(totals.balanceBs)),
                                        fontFamily = JetBrainsMonoFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp
                                    )
                                }
                            }
                        }
                    }

                    // Master Processing Button
                    Button(
                        enabled = !isProcessing,
                        onClick = { vm.attemptProcessOperation() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("process_operation_button")
                    ) {
                        if (isProcessing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("PROCESANDO...", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        } else {
                            Icon(Icons.Filled.PointOfSale, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("PROCESAR OPERACIÓN", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        }
                    }

                    // Special Buttons: Merma (_M) and Devolución (_D)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                pinActionRequest = "Registrar Merma (_M) - Requiere PIN Admin" to {
                                    specialMovementDialog = true
                                }
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        ) {
                            Icon(Icons.Outlined.BrokenImage, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Merma (_M)", fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                pinActionRequest = "Devolución por Factura (_D) - Requiere PIN Admin" to {
                                    showReturnByInvoiceDialog = true
                                }
                            },
                            modifier = Modifier.weight(1f).testTag("open_returns_button")
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.AssignmentReturn, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Devolución (_D)", fontSize = 12.sp)
                        }
                        IconButton(onClick = { vm.clearCart() }) {
                            Icon(Icons.Outlined.CleaningServices, contentDescription = "Vaciar Caja")
                        }
                    }
                }
            }
        }
    }

    // --- Dialogs ---
    if (showScanner) {
        BarcodeScannerDialog(
            onDismiss = { showScanner = false },
            onBarcodeDetected = { code ->
                showScanner = false
                if (!vm.addBarcodeToCart(code)) {
                    vm.notifyMessage("Código '$code' no encontrado en inventario")
                }
            }
        )
    }

    if (showComboPicker) {
        val productsById = remember(products) { products.associateBy { it.id } }
        var comboQtyById by remember(showComboPicker) { mutableStateOf<Map<String, Int>>(emptyMap()) }

        AlertDialog(
            onDismissRequest = { showComboPicker = false },
            title = { Text("Insertar Combo") },
            text = {
                if (combos.isEmpty()) {
                    Text("Aún no has creado combos en el módulo de Inventario.")
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                        combos.forEach { combo ->
                            val selectedQty = (comboQtyById[combo.id] ?: 1).coerceAtLeast(1)
                            val itemsSummary = combo.items.joinToString(", ") { ref ->
                                val prod = productsById[ref.productId]
                                val byWeight = prod?.soldByWeight ?: (ref.quantity % 1.0 != 0.0)
                                val label = prod?.description ?: ref.description
                                "${fmtQty(ref.quantity, byWeight)} × $label"
                            }
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth().clickable {
                                    vm.insertComboToCart(combo, selectedQty)
                                    showComboPicker = false
                                }
                            ) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(combo.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                            Text(itemsSummary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            fmtUsd(combo.comboPriceUsd * selectedQty),
                                            fontFamily = JetBrainsMonoFamily,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            IconButton(
                                                onClick = {
                                                    comboQtyById = comboQtyById + (combo.id to (selectedQty - 1).coerceAtLeast(1))
                                                },
                                                enabled = selectedQty > 1,
                                                modifier = Modifier.size(34.dp).testTag("pos_combo_minus_${combo.id}")
                                            ) {
                                                Icon(Icons.Filled.RemoveCircleOutline, contentDescription = "Menos combos", modifier = Modifier.size(18.dp))
                                            }
                                            Text(
                                                "${selectedQty}x",
                                                fontFamily = JetBrainsMonoFamily,
                                                fontWeight = FontWeight.Bold
                                            )
                                            IconButton(
                                                onClick = {
                                                    comboQtyById = comboQtyById + (combo.id to (selectedQty + 1))
                                                },
                                                modifier = Modifier.size(34.dp).testTag("pos_combo_plus_${combo.id}")
                                            ) {
                                                Icon(Icons.Filled.AddCircleOutline, contentDescription = "Más combos", modifier = Modifier.size(18.dp))
                                            }
                                        }
                                        FilledTonalButton(
                                            onClick = {
                                                vm.insertComboToCart(combo, selectedQty)
                                                showComboPicker = false
                                            },
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                            modifier = Modifier.testTag("pos_combo_add_${combo.id}")
                                        ) {
                                            Text("Agregar (${selectedQty})", fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showComboPicker = false }) { Text("Cerrar") } }
        )
    }

    if (showSaveHeldDialog) {
        var label by remember { mutableStateOf(cart.selectedCustomer?.name ?: "") }
        AlertDialog(
            onDismissRequest = { showSaveHeldDialog = false },
            title = { Text("Guardar Factura en Espera") },
            text = {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Etiqueta o nombre del cliente") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    vm.saveCurrentAsHeldInvoice(label)
                    showSaveHeldDialog = false
                }) { Text("Guardar") }
            },
            dismissButton = { TextButton(onClick = { showSaveHeldDialog = false }) { Text("Cancelar") } }
        )
    }

    if (showHeldList) {
        AlertDialog(
            onDismissRequest = { showHeldList = false },
            title = { Text("Facturas en Espera") },
            text = {
                if (heldInvoices.isEmpty()) {
                    Text("No hay facturas pausadas en espera.")
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                        heldInvoices.forEach { h ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f).clickable {
                                        vm.restoreHeldInvoice(h)
                                        showHeldList = false
                                    }) {
                                        Text(h.label, style = MaterialTheme.typography.titleSmall)
                                        Text("${h.items.size} ítems", style = MaterialTheme.typography.bodySmall)
                                    }
                                    IconButton(onClick = { vm.deleteHeldInvoice(h.id) }) {
                                        Icon(Icons.Outlined.Delete, contentDescription = "Borrar")
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showHeldList = false }) { Text("Cerrar") } }
        )
    }

    if (showNewCustomerDialog) {
        CustomerEditorDialog(
            existing = null,
            customers = customers,
            confirmLabel = "Guardar y Seleccionar",
            onDismiss = { showNewCustomerDialog = false },
            onSelectExisting = { existingCustomer ->
                vm.selectCartCustomer(existingCustomer)
                customerQuery = ""
                showNewCustomerDialog = false
                vm.notifyMessage("Cliente seleccionado: ${existingCustomer.name}")
            },
            onSave = { docId, name, phone, address, notes ->
                vm.createOrUpdateCustomer(null, docId, name, phone, address, selectInPos = true, notes = notes)
                showNewCustomerDialog = false
            },
            onNotify = { msg -> vm.notifyMessage(msg) }
        )
    }

    if (showCustomerPicker) {
        var pickerSearch by remember { mutableStateOf("") }
        val activeCustomers = remember(customers, pickerSearch) {
            val q = pickerSearch.trim()
            val qNorm = normalizeCedulaLookupKey(q)
            customers.filter { it.active }
                .filter {
                    q.isBlank() ||
                        it.name.contains(q, true) ||
                        it.docId.contains(q, true) ||
                        (qNorm.length >= 3 && normalizeCedulaLookupKey(it.docId).contains(qNorm)) ||
                        it.phone.contains(q, true) ||
                        it.address.contains(q, true) ||
                        it.notes.contains(q, true)
                }
                .sortedBy { it.name.lowercase(Locale.getDefault()) }
        }
        ChemaModalDialog(
            onDismissRequest = { showCustomerPicker = false },
            fillMaxHeight = true
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Seleccionar Cliente (${activeCustomers.size})", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                IconButton(onClick = { showCustomerPicker = false }) {
                    Icon(Icons.Filled.Close, contentDescription = "Cerrar lista de clientes")
                }
            }
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = pickerSearch,
                onValueChange = { pickerSearch = it },
                label = { Text("Buscar por nombre, cédula/RIF, teléfono o nota...") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (pickerSearch.isNotBlank()) {
                        IconButton(onClick = { pickerSearch = "" }) {
                            Icon(Icons.Filled.Clear, contentDescription = "Limpiar")
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("customer_picker_search")
            )
            Spacer(Modifier.height(8.dp))
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().clickable {
                            vm.selectCartCustomer(null)
                            showCustomerPicker = false
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("Contado / Cliente General", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text("Restablecer a venta sin cliente asignado", style = MaterialTheme.typography.bodySmall)
                            }
                            Icon(Icons.Outlined.PersonOff, contentDescription = null)
                        }
                    }
                }
                items(activeCustomers, key = { it.id }) { cust ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                vm.selectCartCustomer(cust)
                                showCustomerPicker = false
                            }
                            .testTag("customer_picker_item_${cust.id}")
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("${cust.name} (${cust.docId})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                val meta = listOfNotNull(
                                    cust.phone.takeIf { it.isNotBlank() }?.let { "Tel: $it" },
                                    cust.address.takeIf { it.isNotBlank() }
                                ).joinToString(" • ")
                                if (meta.isNotBlank()) Text(meta, style = MaterialTheme.typography.bodySmall)
                                if (cust.notes.isNotBlank()) {
                                    Text("Nota: ${cust.notes}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            val custDebt = effectiveCustomerPendingDebtUsd(cust, transactions)
                            if (custDebt > 0.005) {
                                Badge(containerColor = MaterialTheme.colorScheme.secondaryContainer) {
                                    Text("Deuda ${fmtUsd(custDebt)}", color = MaterialTheme.colorScheme.onSecondaryContainer)
                                }
                            }
                        }
                    }
                }
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { showCustomerPicker = false }) { Text("Cerrar") }
                Button(onClick = {
                    showCustomerPicker = false
                    showNewCustomerDialog = true
                }) {
                    Icon(Icons.Filled.PersonAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Nuevo Cliente")
                }
            }
        }
    }

    editLineQtyIndex?.let { idx ->
        val line = cart.items.getOrNull(idx)
        if (line != null) {
            var qtyTxt by remember { mutableStateOf(line.quantity.toString()) }
            AlertDialog(
                onDismissRequest = { editLineQtyIndex = null },
                title = { Text("Cantidad / Peso (${line.description})") },
                text = {
                    OutlinedTextField(
                        value = qtyTxt,
                        onValueChange = { qtyTxt = it },
                        label = { Text(if (line.soldByWeight) "Peso (kg, ej. 0.310)" else "Unidades") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                },
                confirmButton = {
                    Button(onClick = {
                        val v = qtyTxt.replace(",", ".").toDoubleOrNull()
                        if (v != null) vm.updateCartItemQuantity(idx, v)
                        editLineQtyIndex = null
                    }) { Text("Aplicar") }
                },
                dismissButton = { TextButton(onClick = { editLineQtyIndex = null }) { Text("Cancelar") } }
            )
        }
    }

    editDebtLineQtyIndex?.let { idx ->
        val dLine = cart.debtLines.getOrNull(idx)
        if (dLine != null) {
            var qtyTxt by remember { mutableStateOf(dLine.quantity.toString()) }
            AlertDialog(
                onDismissRequest = { editDebtLineQtyIndex = null },
                title = { Text("Ajustar Deuda (${dLine.description})") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "Máximo adeudado: ${fmtQty(dLine.originalRemainingQty, dLine.soldByWeight)} (${fmtUsd(dLine.originalRemainingUsd)}). Puedes cobrar una fracción.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        OutlinedTextField(
                            value = qtyTxt,
                            onValueChange = { qtyTxt = it },
                            label = { Text(if (dLine.soldByWeight) "Peso a cobrar (kg)" else "Cantidad a cobrar") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        val v = qtyTxt.replace(",", ".").toDoubleOrNull()
                        if (v != null) vm.updateDebtCartLineQuantity(idx, v)
                        editDebtLineQtyIndex = null
                    }) { Text("Aplicar") }
                },
                dismissButton = { TextButton(onClick = { editDebtLineQtyIndex = null }) { Text("Cancelar") } }
            )
        }
    }

    editLineBsIndex?.let { idx ->
        val line = cart.items.getOrNull(idx)
        if (line != null) {
            var bsTxt by remember { mutableStateOf(roundBs(line.totalUsd, bcvRate).toString()) }
            AlertDialog(
                onDismissRequest = { editLineBsIndex = null },
                title = { Text("Editar Total en Bs") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Recalcula proporcionalmente el precio unitario en $ y Bs.", style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(
                            value = bsTxt,
                            onValueChange = { bsTxt = it },
                            label = { Text("Total línea en Bs") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        val v = bsTxt.toLongOrNull()
                        if (v != null && v >= 0L) vm.updateCartItemTotalBs(idx, v)
                        editLineBsIndex = null
                    }) { Text("Actualizar") }
                },
                dismissButton = { TextButton(onClick = { editLineBsIndex = null }) { Text("Cancelar") } }
            )
        }
    }

    if (showPaymentDialog) {
        val posBanks = business?.posBanks ?: listOf("BBVA Provincial", "Banplus", "Mercantil", "Banesco")
        val pmBanks = business?.pagoMovilBanks ?: listOf("Banco de Venezuela", "Banplus", "Banesco", "Mercantil", "BBVA Provincial")
        var selectedMethod by remember { mutableStateOf(PaymentMethodType.PAGO_MOVIL) }
        var selectedPosBank by remember(posBanks) {
            mutableStateOf(prefs.lastPosBank.takeIf { it in posBanks } ?: posBanks.firstOrNull().orEmpty())
        }
        var selectedPmBank by remember(pmBanks) {
            mutableStateOf(prefs.lastPagoMovilBank.takeIf { it in pmBanks } ?: pmBanks.firstOrNull().orEmpty())
        }
        var ref by remember { mutableStateOf("") }
        var hasCustomAmount by remember { mutableStateOf(false) }
        var amountTxt by remember {
            val defaultAmt = if (totals.balanceUsd > 0.01) {
                if (selectedMethod.currency == "BS") totals.balanceBs.toString() else String.format(Locale.US, "%.2f", totals.balanceUsd)
            } else ""
            mutableStateOf(defaultAmt)
        }

        val activeBankList = if (selectedMethod == PaymentMethodType.PAGO_MOVIL) pmBanks else posBanks
        val activeSelectedBank = if (selectedMethod == PaymentMethodType.PAGO_MOVIL) selectedPmBank else selectedPosBank

        AlertDialog(
            onDismissRequest = { showPaymentDialog = false },
            title = { Text("Agregar Pago") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    PaymentMethodType.entries.forEach { method ->
                        FilterChip(
                            selected = selectedMethod == method,
                            onClick = {
                                val prevCurrency = selectedMethod.currency
                                selectedMethod = method
                                if (!hasCustomAmount && totals.balanceUsd > 0.01) {
                                    amountTxt = if (method.currency == "BS") totals.balanceBs.toString()
                                    else String.format(Locale.US, "%.2f", totals.balanceUsd)
                                } else if (prevCurrency != method.currency && amountTxt.isBlank() && totals.balanceUsd > 0.01) {
                                    amountTxt = if (method.currency == "BS") totals.balanceBs.toString()
                                    else String.format(Locale.US, "%.2f", totals.balanceUsd)
                                }
                            },
                            label = { Text(method.label) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (selectedMethod.needsBank) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (selectedMethod == PaymentMethodType.PAGO_MOVIL) "Banco Pago Móvil:" else "Banco Punto de Venta:",
                                style = MaterialTheme.typography.labelMedium
                            )
                            TextButton(
                                onClick = {
                                    showPaymentDialog = false
                                    onOpenSettings()
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text("Config. bancos", fontSize = 11.sp)
                            }
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(activeBankList) { b ->
                                FilterChip(
                                    selected = activeSelectedBank == b,
                                    onClick = {
                                        if (selectedMethod == PaymentMethodType.PAGO_MOVIL) selectedPmBank = b
                                        else selectedPosBank = b
                                    },
                                    label = { Text(b, fontSize = 11.sp) }
                                )
                            }
                        }
                    }
                    if (selectedMethod.needsReference) {
                        OutlinedTextField(
                            value = ref,
                            onValueChange = { ref = it },
                            label = { Text("Referencia / Lote") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    OutlinedTextField(
                        value = amountTxt,
                        onValueChange = {
                            amountTxt = it
                            hasCustomAmount = true
                        },
                        label = { Text("Monto real cobrado (${selectedMethod.currency})") },
                        supportingText = { Text("Acepta centavos exactos (ej. 1149.41)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val bankTag = if (selectedMethod.needsBank && activeSelectedBank.isNotBlank()) " • $activeSelectedBank" else ""
                        Text(
                            text = "Registrando en: ${selectedMethod.label}$bankTag",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val amt = amountTxt.replace(",", ".").toDoubleOrNull()
                    if (amt != null && amt > 0.0) {
                        vm.addPaymentSplit(selectedMethod, activeSelectedBank, ref, amt)
                        showPaymentDialog = false
                    }
                }) { Text("Agregar") }
            },
            dismissButton = { TextButton(onClick = { showPaymentDialog = false }) { Text("Cancelar") } }
        )
    }

    if (showChangeDialog) {
        var selectedChange by remember { mutableStateOf(ChangeMethodType.VUELTO_CASH_BS) }
        var ref by remember { mutableStateOf("") }
        var amountTxt by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showChangeDialog = false },
            title = { Text("Registrar Vuelto Entregado") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChangeMethodType.entries.forEach { m ->
                        FilterChip(
                            selected = selectedChange == m,
                            onClick = { selectedChange = m },
                            label = { Text(m.label) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    OutlinedTextField(value = ref, onValueChange = { ref = it }, label = { Text("Referencia (opcional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(
                        value = amountTxt,
                        onValueChange = { amountTxt = it },
                        label = { Text("Monto (${selectedChange.currency})") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val amt = amountTxt.replace(",", ".").toDoubleOrNull()
                    if (amt != null && amt > 0.0) {
                        vm.addChangeSplit(selectedChange, ref, amt)
                        showChangeDialog = false
                    }
                }) { Text("Registrar Vuelto") }
            },
            dismissButton = { TextButton(onClick = { showChangeDialog = false }) { Text("Cancelar") } }
        )
    }

    // Disambiguation Dialog (Loaded debt + new items + partial pay)
    posPrompt?.takeIf { it.needsDisambiguation }?.let {
        AlertDialog(
            onDismissRequest = { vm.dismissPosPrompt() },
            title = { Text("Desambiguación de Pago Parcial") },
            text = {
                Text("El cliente tiene deuda previa cargada y productos nuevos con pago parcial. ¿Cómo deseas aplicar el pago?")
            },
            confirmButton = {
                Button(
                    enabled = !isProcessing,
                    onClick = { vm.attemptProcessOperation(debtPriority = DebtPriorityChoice.PRIOR_DEBT_FIRST) }
                ) {
                    Text("1. Primero a Deuda Previa")
                }
            },
            dismissButton = {
                OutlinedButton(
                    enabled = !isProcessing,
                    onClick = { vm.attemptProcessOperation(debtPriority = DebtPriorityChoice.NEW_PRODUCTS_FIRST) }
                ) {
                    Text("2. Primero a Productos Nuevos")
                }
            }
        )
    }

    // Shortfall Dialog (Abonar vs Dar de Baja con PIN Admin)
    posPrompt?.takeIf { it.needsShortfallChoice }?.let { prompt ->
        AlertDialog(
            onDismissRequest = { vm.dismissPosPrompt() },
            title = { Text("Saldo Faltante: ${fmtUsd(prompt.shortfallUsd)}") },
            text = { Text("El monto pagado es menor al total. ¿Qué deseas hacer con la diferencia?") },
            confirmButton = {
                Button(
                    enabled = !isProcessing,
                    onClick = { vm.attemptProcessOperation(shortfallChoice = ShortfallChoice.LEAVE_AS_CREDIT) }
                ) {
                    Text("ABONAR (Dejar en Crédito)")
                }
            },
            dismissButton = {
                OutlinedButton(
                    enabled = !isProcessing,
                    onClick = {
                        vm.dismissPosPrompt()
                        pinActionRequest = "Dar de baja / perdonar diferencia de ${fmtUsd(prompt.shortfallUsd)}" to {
                            vm.attemptProcessOperation(shortfallChoice = ShortfallChoice.FORGIVE_DEBT)
                        }
                    }
                ) {
                    Text("DAR DE BAJA (PIN Admin)")
                }
            }
        )
    }

    specialMovementDialog?.let { isWaste ->
        var note by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { specialMovementDialog = null },
            title = { Text(if (isWaste) "Confirmar Merma (_M)" else "Confirmar Devolución (_D)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (isWaste) "Descontará el stock del inventario sin sumar ingreso a caja." else "Reingresará el stock al inventario y registrará la devolución.")
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("Motivo / Observación") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    vm.processSpecialMovement(isWaste, note)
                    specialMovementDialog = null
                }) { Text("Confirmar") }
            },
            dismissButton = { TextButton(onClick = { specialMovementDialog = null }) { Text("Cancelar") } }
        )
    }

    pinActionRequest?.let { (title, action) ->
        AdminPinDialog(
            actionTitle = title,
            verifyPin = { vm.verifyAdminPin(it) },
            onDismiss = { pinActionRequest = null },
            onAuthorized = {
                pinActionRequest = null
                action()
            }
        )
    }

    pendingAdminSwitchTarget?.let { target ->
        AdminPinDialog(
            actionTitle = "Cambiar vendedor a Administrador (${target.name}) - Requiere clave de Administrador",
            verifyPin = { entered ->
                val ok = vm.verifyEmployeeAdminPin(target, entered)
                if (!ok) {
                    vm.notifyMessage("Clave de administrador inválida")
                }
                ok
            },
            onDismiss = { pendingAdminSwitchTarget = null },
            onAuthorized = {
                vm.selectEmployee(target.id)
                pendingAdminSwitchTarget = null
            }
        )
    }

    if (showEditControlDialog) {
        var controlTxt by remember(business?.nextControlNumber) {
            mutableStateOf((business?.nextControlNumber ?: 1L).toString())
        }
        AlertDialog(
            onDismissRequest = { showEditControlDialog = false },
            title = { Text("Fijar Correlativo de Factura") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Establece el próximo número de factura/control. A partir de este valor continuará incrementando automáticamente (+1).",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = controlTxt,
                        onValueChange = { controlTxt = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Próximo Nro. de Factura") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("control_number_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val n = controlTxt.toLongOrNull()
                        if (n != null && n >= 1L) {
                            vm.setNextControlNumber(n)
                            showEditControlDialog = false
                        } else {
                            vm.notifyMessage("Ingresa un número válido mayor o igual a 1")
                        }
                    },
                    modifier = Modifier.testTag("save_control_number_button")
                ) { Text("Aplicar") }
            },
            dismissButton = {
                TextButton(onClick = { showEditControlDialog = false }) { Text("Cancelar") }
            }
        )
    }

    if (showReturnByInvoiceDialog) {
        ReturnByInvoiceDialog(
            transactions = transactions,
            bcvRate = bcvRate,
            computeReturnable = { tx -> vm.computeReturnableQuantities(tx) },
            onDismiss = { showReturnByInvoiceDialog = false },
            onConfirmReturn = { tx, qtyMap, reason ->
                vm.processReturnFromInvoice(tx, qtyMap, reason)
                showReturnByInvoiceDialog = false
            }
        )
    }

    if (showDiscountDialog) {
        var discountCurrency by remember { mutableStateOf("USD") }
        var discountAmountText by remember { mutableStateOf("") }
        var discountReason by remember { mutableStateOf("") }
        var cashierPin by remember { mutableStateOf("") }
        val amtVal = discountAmountText.replace(",", ".").toDoubleOrNull() ?: 0.0
        val eqUsd = if (discountCurrency == "BS") roundUsd2(amtVal / bcvRate.coerceAtLeast(0.01)) else roundUsd2(amtVal)

        ChemaModalDialog(
            onDismissRequest = { showDiscountDialog = false },
            fillMaxHeight = false,
            maxHeight = 560.dp
        ) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Aplicar Descuento en Factura", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        "Usuario activo: ${activeEmployee?.name ?: "No seleccionado"} (${EmployeeRole.fromRaw(activeEmployee?.role ?: "").label})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(onClick = { showDiscountDialog = false }) {
                    Icon(Icons.Filled.Close, contentDescription = "Cerrar")
                }
            }
            Spacer(Modifier.height(8.dp))
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(Modifier.padding(10.dp), Arrangement.SpaceBetween) {
                        Text("Subtotal Operación:", style = MaterialTheme.typography.bodySmall)
                        Text(
                            "${fmtUsd(totals.grossOpTotalUsd)} (${fmtBs(roundBs(totals.grossOpTotalUsd, bcvRate))})",
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = discountCurrency == "USD", onClick = { discountCurrency = "USD" }, label = { Text("USD ($)") })
                    FilterChip(selected = discountCurrency == "BS", onClick = { discountCurrency = "BS" }, label = { Text("Bs") })
                }
                OutlinedTextField(
                    value = discountAmountText,
                    onValueChange = { discountAmountText = it },
                    label = { Text("Monto descuento ($discountCurrency) • Equiv: ${fmtUsd(eqUsd)}") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("discount_amount_input")
                )
                OutlinedTextField(
                    value = discountReason,
                    onValueChange = { discountReason = it },
                    label = { Text("Motivo del descuento (auditoría)") },
                    placeholder = { Text("Ej. Cliente frecuente, cortesía, detalle de empaque") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("discount_reason_input")
                )
                OutlinedTextField(
                    value = cashierPin,
                    onValueChange = { if (it.length <= 8) cashierPin = it },
                    label = { Text("PIN de ${activeEmployee?.name ?: "Cajero"} *") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("discount_cashier_pin_input")
                )
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                TextButton(onClick = { showDiscountDialog = false }) { Text("Cancelar") }
                Button(
                    onClick = {
                        if (vm.applyCartDiscount(amtVal, discountCurrency, discountReason, cashierPin)) {
                            showDiscountDialog = false
                        }
                    },
                    modifier = Modifier.testTag("confirm_discount_button")
                ) { Text("Autorizar Descuento") }
            }
        }
    }

    lastCompletedTx?.let { tx ->
        business?.let { biz ->
            val linkedCustomer = remember(tx.customerId, customers) {
                if (tx.customerId.isNotBlank()) customers.firstOrNull { it.id == tx.customerId } else null
            }
            ReceiptPreviewDialog(
                business = biz,
                tx = tx,
                onDismiss = { vm.dismissCompletedTx() },
                customerPhone = linkedCustomer?.phone,
                canSaveCustomerPhone = linkedCustomer != null,
                onSaveCustomerPhone = { newPhone ->
                    linkedCustomer?.let { vm.updateCustomerPhone(it.id, newPhone) }
                }
            )
        }
    }

    if (showInvoiceDatePicker) {
        val currentTargetKey = cart.customDateKey ?: todayKey
        val initMs = runCatching { dateKeyFmt.parse(currentTargetKey)?.time }.getOrNull() ?: System.currentTimeMillis()
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = localMillisToUtcPickerMillis(initMs))
        DatePickerDialog(
            onDismissRequest = { showInvoiceDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { utcMs ->
                        val pickedKey = dateKeyFmt.format(Date(utcPickerMillisToLocalMillis(utcMs)))
                        if (pickedKey > todayKey) {
                            vm.notifyMessage("No puedes registrar una venta con fecha futura")
                        } else {
                            vm.setCartInvoiceDate(if (pickedKey == todayKey) null else pickedKey)
                        }
                    }
                    showInvoiceDatePicker = false
                }) { Text("Aceptar") }
            },
            dismissButton = {
                Row {
                    if (cart.customDateKey != null) {
                        TextButton(onClick = {
                            vm.setCartInvoiceDate(null)
                            showInvoiceDatePicker = false
                        }) { Text("Hoy") }
                    }
                    TextButton(onClick = { showInvoiceDatePicker = false }) { Text("Cancelar") }
                }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }
}

private enum class ReturnDateFilter(val label: String) {
    TODAY("Hoy"),
    WEEK("7 Días"),
    MONTH("Mes"),
    ALL("Todas"),
    RANGE("Rango")
}

@Composable
private fun ReturnByInvoiceDialog(
    transactions: List<PosTransactionEntity>,
    bcvRate: Double,
    computeReturnable: (PosTransactionEntity) -> Map<Int, Double>,
    onDismiss: () -> Unit,
    onConfirmReturn: (PosTransactionEntity, Map<Int, Double>, String) -> Unit
) {
    val todayKey = remember { SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date()) }
    val df = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }

    var dateFilter by remember { mutableStateOf(ReturnDateFilter.TODAY) }
    var fromDate by remember { mutableStateOf(todayKey) }
    var toDate by remember { mutableStateOf(todayKey) }
    var invoiceSearch by remember { mutableStateOf("") }
    var selectedTx by remember { mutableStateOf<PosTransactionEntity?>(null) }

    val (fromKey, toKey) = remember(dateFilter, fromDate, toDate, todayKey) {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val cal = Calendar.getInstance()
        when (dateFilter) {
            ReturnDateFilter.TODAY -> todayKey to todayKey
            ReturnDateFilter.WEEK -> { cal.add(Calendar.DAY_OF_YEAR, -6); fmt.format(cal.time) to todayKey }
            ReturnDateFilter.MONTH -> { cal.set(Calendar.DAY_OF_MONTH, 1); fmt.format(cal.time) to todayKey }
            ReturnDateFilter.ALL -> "" to ""
            ReturnDateFilter.RANGE -> fromDate.trim() to toDate.trim()
        }
    }

    val eligibleTxs = remember(transactions, fromKey, toKey, invoiceSearch) {
        val q = invoiceSearch.trim()
        transactions.filter { tx ->
            val returnableType = tx.txType != TransactionType.RETURN.name &&
                tx.txType != TransactionType.WASTE.name &&
                tx.txType != TransactionType.CREDIT_PAYMENT.name &&
                tx.items.isNotEmpty()
            val matchFrom = fromKey.length < 10 || tx.dateKey >= fromKey
            val matchTo = toKey.length < 10 || tx.dateKey <= toKey
            val code = "#${tx.controlNumber}${tx.suffix}"
            val matchQ = q.isBlank() ||
                code.contains(q, ignoreCase = true) ||
                tx.controlNumber.toString().contains(q, ignoreCase = true) ||
                tx.customerName.contains(q, ignoreCase = true) ||
                tx.items.any { it.description.contains(q, ignoreCase = true) }
            returnableType && matchFrom && matchTo && matchQ
        }
    }

    ChemaModalDialog(
        onDismissRequest = onDismiss,
        fillMaxHeight = true
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (selectedTx == null) "Devolución por Factura (_D)"
                        else "Devolver de Factura #${selectedTx!!.controlNumber}${selectedTx!!.suffix}",
                        style = MaterialTheme.typography.titleLarge
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Cerrar")
                    }
                }

                if (selectedTx == null) {
                    Text(
                        "1. Filtra por fecha o rango y selecciona la factura de venta.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(ReturnDateFilter.entries) { f ->
                            FilterChip(
                                selected = dateFilter == f,
                                onClick = { dateFilter = f },
                                label = { Text(f.label, fontSize = 11.sp) }
                            )
                        }
                    }
                    if (dateFilter == ReturnDateFilter.RANGE) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = fromDate,
                                onValueChange = { if (it.length <= 10) fromDate = it },
                                label = { Text("Desde (YYYY-MM-DD)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = toDate,
                                onValueChange = { if (it.length <= 10) toDate = it },
                                label = { Text("Hasta (YYYY-MM-DD)") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    OutlinedTextField(
                        value = invoiceSearch,
                        onValueChange = { invoiceSearch = it },
                        label = { Text("Buscar Nro. Factura (#), cliente o producto...") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (eligibleTxs.isEmpty()) {
                            item {
                                Text(
                                    "No hay facturas con productos en el rango seleccionado.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.padding(vertical = 16.dp)
                                )
                            }
                        } else {
                            items(eligibleTxs, key = { it.id }) { tx ->
                                val availMap = remember(tx, transactions) { computeReturnable(tx) }
                                val totalAvailUnits = availMap.values.sum()
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = totalAvailUnits > 0.0001) { selectedTx = tx }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                "#${tx.controlNumber}${tx.suffix} • ${df.format(Date(tx.createdAtMillis))}",
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                "Cliente: ${tx.customerName.ifBlank { "Contado" }} • ${tx.items.size} ítems",
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                            if (totalAvailUnits <= 0.0001) {
                                                Text(
                                                    "Devuelta totalmente",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.error
                                                )
                                            }
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(fmtUsd(tx.totalUsd), fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold)
                                            Text(fmtBs(tx.totalBs), fontFamily = JetBrainsMonoFamily, fontSize = 11.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    val tx = selectedTx!!
                    val availableMap = remember(tx, transactions) { computeReturnable(tx) }
                    val qtyInputs = remember(tx.id) {
                        mutableStateMapOf<Int, Double>().apply {
                            tx.items.indices.forEach { put(it, 0.0) }
                        }
                    }
                    var reasonNote by remember { mutableStateOf("") }

                    val returnTotalUsd = roundUsd2(
                        tx.items.mapIndexed { idx, line ->
                            (qtyInputs[idx] ?: 0.0) * line.unitPriceUsd
                        }.sum()
                    )
                    val returnTotalBs = roundBs(returnTotalUsd, bcvRate)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = { selectedTx = null }) {
                            Text("← Cambiar factura")
                        }
                        TextButton(onClick = {
                            tx.items.indices.forEach { idx ->
                                qtyInputs[idx] = availableMap[idx] ?: 0.0
                            }
                        }) {
                            Text("Devolver toda la disponible")
                        }
                    }

                    Text(
                        "Cliente: ${tx.customerName.ifBlank { "Contado" }} • ${df.format(Date(tx.createdAtMillis))}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(tx.items.size) { idx ->
                            val line = tx.items[idx]
                            val maxAvail = availableMap[idx] ?: 0.0
                            val alreadyRet = (line.quantity - maxAvail).coerceAtLeast(0.0)
                            val curRet = qtyInputs[idx] ?: 0.0
                            val step = if (line.soldByWeight) 0.25 else 1.0

                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                        Text(line.description, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                        Text(fmtUsd(line.unitPriceUsd), fontFamily = JetBrainsMonoFamily, fontSize = 12.sp)
                                    }
                                    Text(
                                        "Vendido: ${fmtQty(line.quantity, line.soldByWeight)}  |  Ya devuelto: ${fmtQty(alreadyRet, line.soldByWeight)}  |  Máx disp: ${fmtQty(maxAvail, line.soldByWeight)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (maxAvail <= 0.0001) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            IconButton(
                                                onClick = { qtyInputs[idx] = (curRet - step).coerceAtLeast(0.0) },
                                                enabled = curRet > 0.0,
                                                modifier = Modifier.size(34.dp)
                                            ) { Icon(Icons.Filled.RemoveCircleOutline, contentDescription = "Restar") }
                                            Text(
                                                fmtQty(curRet, line.soldByWeight),
                                                fontFamily = JetBrainsMonoFamily,
                                                fontWeight = FontWeight.Bold
                                            )
                                            IconButton(
                                                onClick = { qtyInputs[idx] = (curRet + step).coerceAtMost(maxAvail) },
                                                enabled = curRet < maxAvail - 0.0001,
                                                modifier = Modifier.size(34.dp)
                                            ) { Icon(Icons.Filled.AddCircleOutline, contentDescription = "Sumar") }
                                            TextButton(
                                                onClick = { qtyInputs[idx] = maxAvail },
                                                enabled = maxAvail > 0.0001,
                                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                                            ) { Text("Máx", fontSize = 11.sp) }
                                        }
                                        Text(
                                            fmtUsd(curRet * line.unitPriceUsd),
                                            fontFamily = JetBrainsMonoFamily,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = reasonNote,
                            onValueChange = { reasonNote = it },
                            label = { Text("Motivo de devolución (opcional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Total a Devolver:", fontWeight = FontWeight.Bold)
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(fmtUsd(returnTotalUsd), fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                                    Text(fmtBs(returnTotalBs), fontFamily = JetBrainsMonoFamily, fontSize = 12.sp)
                                }
                            }
                        }

                        Button(
                            onClick = { onConfirmReturn(tx, qtyInputs.toMap(), reasonNote) },
                            enabled = returnTotalUsd > 0.0001,
                            modifier = Modifier.fillMaxWidth().height(50.dp)
                        ) {
                            Text("Confirmar Devolución (_D) y Reingresar Stock")
                        }
                    }
                }
            }
        }
}
