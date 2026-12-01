package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.model.*
import com.example.ui.components.*
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.viewmodel.ChemaViewModel
import com.example.util.ExcelHelper
import com.example.util.ExcelImportSummary
import com.example.util.ImportedProductPreview
import com.example.util.PdfGenerator
import com.example.util.ShareHelper
import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

import androidx.compose.ui.text.input.PasswordVisualTransformation

@Composable
fun InventoryScreen(
    vm: ChemaViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val business by vm.activeBusiness.collectAsState()
    val prefs by vm.prefs.collectAsState()
    val products by vm.products.collectAsState()
    val combos by vm.combos.collectAsState()
    val invoices by vm.supplierInvoices.collectAsState()
    val supplierPayments by vm.supplierPayments.collectAsState()
    val expenses by vm.expenses.collectAsState()
    val completedPayment by vm.lastCompletedSupplierPayment.collectAsState()
    val stockAdjustments by vm.stockAdjustments.collectAsState()
    val suppliers by vm.suppliers.collectAsState()
    val payableAlertSummary by vm.payableAlertSummary.collectAsState()
    val requestedTab by vm.inventoryInitialTab.collectAsState()

    val bcvRate = prefs.bcvRate
    var selectedTab by remember { mutableIntStateOf(0) } // 0=Catálogo, 1=Combos, 2=Compras, 3=Por Pagar, 4=Proveedores
    LaunchedEffect(requestedTab) {
        requestedTab?.let { tab ->
            selectedTab = tab.coerceIn(0, 4)
            vm.consumeInventoryInitialTab()
        }
    }

    var search by remember { mutableStateOf("") }
    var lowStockOnly by remember { mutableStateOf(false) }

    var showScanner by remember { mutableStateOf(false) }
    var productEditorState by remember { mutableStateOf<Pair<ProductEntity?, String>?>(null) }
    var comboEditorTarget by remember { mutableStateOf<ComboEntity?>(null) }
    var showNewCombo by remember { mutableStateOf(false) }
    var showSupplierForm by remember { mutableStateOf(false) }
    var showManualPayableDialog by remember { mutableStateOf(false) }
    var importPreviewList by remember { mutableStateOf<List<ImportedProductPreview>?>(null) }
    var importSummaryResult by remember { mutableStateOf<ExcelImportSummary?>(null) }
    var pinActionRequest by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    var paymentDialogInvoices by remember { mutableStateOf<List<SupplierInvoiceEntity>?>(null) }
    var adjustStockTarget by remember { mutableStateOf<ProductEntity?>(null) }
    var showAdjustmentsHistoryDialog by remember { mutableStateOf(false) }
    var showCustomerPriceListDialog by remember { mutableStateOf(false) }

    val excelPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            ExcelHelper.parseProductsFromUri(context, uri)
                .onSuccess { list -> importPreviewList = list }
                .onFailure { err -> vm.notifyMessage(err.localizedMessage ?: "Error leyendo archivo Excel/CSV") }
        }
    }

    val filteredProducts = remember(products, search, lowStockOnly) {
        products.filter { p ->
            val matchQ = search.isBlank() ||
                p.description.contains(search, ignoreCase = true) ||
                p.barcode.contains(search, ignoreCase = true)
            val matchLow = !lowStockOnly || p.stock <= p.minStock
            matchQ && matchLow
        }
    }

    val activeSuppliers = remember(suppliers) { suppliers.filter { it.active } }
    val purchaseInvoices = remember(invoices) {
        invoices.filter { isRealMerchandisePurchase(it) }
    }
    val supplierSuggestions = remember(activeSuppliers, purchaseInvoices) {
        (activeSuppliers.map { it.name.trim() } + purchaseInvoices.map { it.supplierName.trim() })
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()
    }
    val existingCategories = remember(products) {
        products.map { it.category.trim() }.filter { it.isNotBlank() }.distinct().sorted()
    }

    val openCreditInvoices = remember(invoices) {
        invoices.filter { vm.effectiveInvoiceRemaining(it) > 0.005 }
    }
    val alertWindowDays = business?.dueAlertDays ?: 2L
    val urgentInvoicesCount = payableAlertSummary.allAlertItems.size

    Column(modifier = modifier.fillMaxSize()) {
        ScrollableTabRow(selectedTabIndex = selectedTab, edgePadding = 12.dp) {
            Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Catálogo (${products.size})") })
            Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Combos (${combos.size})") })
            Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Compras (${purchaseInvoices.size})") })
            Tab(
                selected = selectedTab == 3,
                onClick = { selectedTab = 3 },
                text = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Por Pagar")
                        if (openCreditInvoices.isNotEmpty()) {
                            Badge(
                                containerColor = if (urgentInvoicesCount > 0) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.primary
                            ) {
                                Text(
                                    openCreditInvoices.size.toString(),
                                    color = if (urgentInvoicesCount > 0) MaterialTheme.colorScheme.onError
                                    else MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                    }
                }
            )
            Tab(selected = selectedTab == 4, onClick = { selectedTab = 4 }, text = { Text("Proveedores (${activeSuppliers.size})") })
        }

        when (selectedTab) {
            0 -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = search,
                                    onValueChange = { search = it },
                                    label = { Text("Buscar código o descripción...") },
                                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                FilledTonalIconButton(onClick = { showScanner = true }, modifier = Modifier.size(52.dp)) {
                                    Icon(Icons.Filled.QrCodeScanner, contentDescription = "Escanear producto")
                                }
                                FilledIconButton(
                                    onClick = { productEditorState = null to "" },
                                    modifier = Modifier.size(52.dp).testTag("add_product_button")
                                ) {
                                    Icon(Icons.Filled.Add, contentDescription = "Nuevo producto")
                                }
                            }

                            LazyRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                item {
                                    FilterChip(
                                        selected = lowStockOnly,
                                        onClick = { lowStockOnly = !lowStockOnly },
                                        label = { Text("Stock Bajo", fontSize = 11.sp) },
                                        leadingIcon = { Icon(Icons.Outlined.WarningAmber, contentDescription = null, modifier = Modifier.size(15.dp)) }
                                    )
                                }
                                item {
                                    OutlinedButton(
                                        onClick = {
                                            val file = ExcelHelper.exportInventoryTemplateXlsx(context)
                                            ShareHelper.shareFile(
                                                context,
                                                file,
                                                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                                "Plantilla Excel Inventario"
                                            )
                                            vm.notifyMessage("Plantilla oficial Excel generada")
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.testTag("download_template_excel_button")
                                    ) {
                                        Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Plantilla Excel", fontSize = 11.sp)
                                    }
                                }
                                item {
                                    OutlinedButton(
                                        onClick = {
                                            excelPicker.launch(
                                                arrayOf(
                                                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                                    "text/csv",
                                                    "text/comma-separated-values",
                                                    "*/*"
                                                )
                                            )
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.testTag("import_excel_button")
                                    ) {
                                        Icon(Icons.Outlined.UploadFile, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Importar Excel", fontSize = 11.sp)
                                    }
                                }
                                item {
                                    OutlinedButton(
                                        onClick = {
                                            val biz = business ?: return@OutlinedButton
                                            val file = ExcelHelper.exportInventoryXlsx(context, biz.name, bcvRate, products)
                                            ShareHelper.shareFile(context, file, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "Exportar Inventario Excel")
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) { Text("Excel (.xlsx)", fontSize = 11.sp) }
                                }
                                item {
                                    OutlinedButton(
                                        onClick = {
                                            val biz = business ?: return@OutlinedButton
                                            val file = PdfGenerator.generateInventoryPdf(context, biz, bcvRate, products)
                                            ShareHelper.shareFile(context, file, "application/pdf", "Exportar Inventario PDF")
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                    ) { Text("Inv. PDF", fontSize = 11.sp) }
                                }
                                item {
                                    FilledTonalButton(
                                        onClick = { showCustomerPriceListDialog = true },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.testTag("open_customer_price_list_pdf_button")
                                    ) {
                                        Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Lista Precios (PDF/Excel)", fontSize = 11.sp)
                                    }
                                }
                                item {
                                    OutlinedButton(
                                        onClick = { showAdjustmentsHistoryDialog = true },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.testTag("open_stock_adjustments_log_button")
                                    ) {
                                        Icon(Icons.Outlined.History, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Ajustes (${stockAdjustments.size})", fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }

                    if (filteredProducts.isEmpty()) {
                        item {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    "Sin productos aún. Toca + para crear, descarga Plantilla Excel o Importar Excel (.xlsx/.csv).",
                                    modifier = Modifier.padding(16.dp),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    } else {
                        items(filteredProducts, key = { it.id }) { p ->
                            val isCritical = p.stock <= p.minStock
                            val saleBs = roundBs(p.salePriceUsd, bcvRate)
                            val retailBs = roundBs(p.retailPriceUsd, bcvRate)
                            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text(p.description, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(
                                                "Cod: ${p.barcode} • Costo: ${fmtUsd(p.unitCostUsd)}" +
                                                    if (p.category.isNotBlank()) " • ${p.category}" else "",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Badge(
                                            containerColor = if (isCritical) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer
                                        ) {
                                            Text(
                                                "Stock: ${fmtQty(p.stock, p.soldByWeight)}",
                                                color = if (isCritical) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                        }
                                    }

                                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                        Column(Modifier.weight(1f)) {
                                            Text("Venta: ${fmtUsd(p.salePriceUsd)} (${fmtBs(saleBs)})", fontFamily = JetBrainsMonoFamily, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                            Text("Detal: ${fmtUsd(p.retailPriceUsd)} (${fmtBs(retailBs)})", fontFamily = JetBrainsMonoFamily, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            FilledTonalButton(
                                                onClick = { adjustStockTarget = p },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                modifier = Modifier.testTag("adjust_stock_button_${p.id}")
                                            ) {
                                                Icon(Icons.Outlined.Tune, contentDescription = null, modifier = Modifier.size(15.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Ajustar Stock", fontSize = 11.sp)
                                            }
                                            IconButton(onClick = {
                                                pinActionRequest = "Editar producto/costos (${p.description})" to {
                                                    productEditorState = p to p.barcode
                                                }
                                            }) { Icon(Icons.Outlined.Edit, contentDescription = "Editar producto") }
                                            IconButton(onClick = {
                                                pinActionRequest = "Eliminar producto '${p.description}'" to {
                                                    vm.deleteProduct(p.id)
                                                }
                                            }) { Icon(Icons.Outlined.Delete, contentDescription = "Eliminar producto", tint = MaterialTheme.colorScheme.error) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            1 -> {
                val productsById = remember(products) { products.associateBy { it.id } }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Button(
                            onClick = {
                                comboEditorTarget = null
                                showNewCombo = true
                            },
                            modifier = Modifier.fillMaxWidth().testTag("create_combo_button")
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Crear Combo / Paquete")
                        }
                    }
                    if (combos.isEmpty()) {
                        item {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    "Aún no has creado combos. Toca 'Crear Combo / Paquete' para armar uno con cantidades exactas.",
                                    modifier = Modifier.padding(16.dp),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                    items(combos, key = { it.id }) { combo ->
                        val missingItemsCount = combo.items.count { it.productId !in productsById }
                        val itemsSummary = combo.items.joinToString(", ") { ref ->
                            val prod = productsById[ref.productId]
                            val byWeight = prod?.soldByWeight ?: (ref.quantity % 1.0 != 0.0)
                            val label = prod?.description ?: ref.description
                            "${fmtQty(ref.quantity, byWeight)} × $label"
                        }
                        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(combo.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    Text(
                                        itemsSummary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (missingItemsCount > 0) {
                                        Text(
                                            "$missingItemsCount producto(s) ya no están en catálogo",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                                Spacer(Modifier.width(8.dp))
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(fmtUsd(combo.comboPriceUsd), fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                    Text(fmtBs(roundBs(combo.comboPriceUsd, bcvRate)), fontFamily = JetBrainsMonoFamily, fontSize = 11.sp)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = {
                                            showNewCombo = false
                                            comboEditorTarget = combo
                                        },
                                        modifier = Modifier.testTag("edit_combo_button_${combo.id}")
                                    ) {
                                        Icon(Icons.Outlined.Edit, contentDescription = "Editar combo", tint = MaterialTheme.colorScheme.primary)
                                    }
                                    IconButton(
                                        onClick = { vm.deleteCombo(combo.id) },
                                        modifier = Modifier.testTag("delete_combo_button_${combo.id}")
                                    ) {
                                        Icon(Icons.Outlined.Delete, contentDescription = "Eliminar combo", tint = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            2 -> {
                SupplierInvoicesTab(
                    business = business,
                    invoices = purchaseInvoices,
                    bcvRate = bcvRate,
                    effectiveRemaining = { vm.effectiveInvoiceRemaining(it) },
                    onNewInvoice = { showSupplierForm = true },
                    onPayInvoice = { inv -> paymentDialogInvoices = listOf(inv) }
                )
            }

            3 -> {
                AccountsPayableTab(
                    business = business,
                    invoices = invoices,
                    supplierPayments = supplierPayments,
                    bcvRate = bcvRate,
                    alertWindowDays = alertWindowDays,
                    alertSummary = payableAlertSummary,
                    effectiveRemaining = { vm.effectiveInvoiceRemaining(it) },
                    onNewManualPayable = { showManualPayableDialog = true },
                    onPayInvoices = { selectedList -> paymentDialogInvoices = selectedList },
                    onOpenReceipt = { pay -> vm.openSupplierPaymentReceipt(pay) },
                    onNotify = { msg -> vm.notifyMessage(msg) }
                )
            }

            4 -> {
                SuppliersTab(
                    business = business,
                    suppliers = suppliers,
                    invoices = invoices,
                    bcvRate = bcvRate,
                    effectiveRemaining = { vm.effectiveInvoiceRemaining(it) },
                    onSaveSupplier = { existingId, name, rif, phone, contact, address, notes ->
                        vm.saveSupplier(existingId, name, rif, phone, contact, address, notes)
                    },
                    onDeleteOrArchiveSupplier = { sup -> vm.deleteOrArchiveSupplier(sup) },
                    onRestoreSupplier = { sup -> vm.restoreSupplier(sup) }
                )
            }
        }
    }

    // --- Dialogs ---
    if (showScanner) {
        BarcodeScannerDialog(
            onDismiss = { showScanner = false },
            onBarcodeDetected = { code ->
                showScanner = false
                val match = products.firstOrNull { it.barcode.equals(code.trim(), ignoreCase = true) }
                if (match != null) {
                    pinActionRequest = "Editar producto escaneado (${match.description})" to {
                        productEditorState = match to match.barcode
                    }
                } else {
                    productEditorState = null to code.trim()
                }
            }
        )
    }

    productEditorState?.let { (existing, prefillCode) ->
        ProductEditorDialog(
            existing = existing,
            products = products,
            prefillCode = prefillCode,
            bcvRate = bcvRate,
            supplierSuggestions = supplierSuggestions,
            existingCategories = existingCategories,
            onDismiss = { productEditorState = null },
            onSave = { effectiveExistingId, code, desc, stock, minS, cost, pct, sale, rPct, rSale, byWeight, category,
                       regPurchase, supName, invNum, purCond, cDays, dDays, dPct, pMeth, pRef, pQty, invDateMs ->
                vm.saveProduct(
                    existingId = effectiveExistingId,
                    barcode = code,
                    description = desc,
                    stock = stock,
                    minStock = minS,
                    unitCostUsd = cost,
                    profitPercent = pct,
                    salePriceUsd = sale,
                    retailPercent = rPct,
                    retailPriceUsd = rSale,
                    soldByWeight = byWeight,
                    category = category,
                    registerPurchase = regPurchase,
                    supplierName = supName,
                    invoiceNumber = invNum,
                    purchaseCondition = purCond,
                    creditDays = cDays,
                    earlyDiscountDays = dDays,
                    earlyDiscountPercent = dPct,
                    purchasePaymentMethod = pMeth,
                    purchasePaymentRef = pRef,
                    purchasedQuantity = pQty,
                    invoiceDateMillis = invDateMs
                )
                productEditorState = null
            }
        )
    }

    if (showNewCombo || comboEditorTarget != null) {
        ComboEditorDialog(
            existing = comboEditorTarget,
            products = products,
            onDismiss = { showNewCombo = false; comboEditorTarget = null },
            onSave = { name, price, items ->
                vm.saveCombo(comboEditorTarget?.id, name, price, items)
                showNewCombo = false; comboEditorTarget = null
            }
        )
    }

    if (showSupplierForm) {
        SupplierInvoiceDialog(
            products = products,
            supplierSuggestions = supplierSuggestions,
            bcvRate = bcvRate,
            onDismiss = { showSupplierForm = false },
            onSave = { sup, num, cond, meth, ref, cDays, dDays, dPct, lines, invDateMs ->
                vm.registerSupplierInvoice(sup, num, cond, meth, ref, cDays, dDays, dPct, lines, invDateMs)
                showSupplierForm = false
            }
        )
    }

    if (showManualPayableDialog) {
        ManualPayableDialog(
            suppliers = suppliers,
            supplierSuggestions = supplierSuggestions,
            bcvRate = bcvRate,
            invoices = invoices,
            supplierPayments = supplierPayments,
            onDismiss = { showManualPayableDialog = false },
            onSave = { supId, supName, invNum, totalUsd, remUsd, originMs, dueMs, attPath, attMime, notes, cat, rec ->
                vm.registerManualPayable(
                    supplierId = supId,
                    supplierName = supName,
                    invoiceNumber = invNum,
                    totalUsd = totalUsd,
                    remainingUsd = remUsd,
                    invoiceDateMillis = originMs,
                    dueDateMillis = dueMs,
                    attachmentPath = attPath,
                    attachmentMimeType = attMime,
                    notes = notes,
                    payableCategory = cat,
                    recurrence = rec
                )
            }
        )
    }

    importPreviewList?.let { list ->
        val annotated = remember(list, products) { ExcelHelper.annotateAgainstExisting(list, products) }
        val newCount = annotated.count { !it.isUpdate }
        val updateCount = annotated.count { it.isUpdate }
        val obsCount = annotated.count { it.observation.isNotBlank() }

        ChemaModalDialog(
            onDismissRequest = { importPreviewList = null },
            fillMaxHeight = true
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Vista Previa Excel (${annotated.size} filas)",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { importPreviewList = null }) {
                            Icon(Icons.Filled.Close, contentDescription = "Cerrar")
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                        AssistChip(onClick = {}, label = { Text("Nuevos: $newCount", fontSize = 11.sp) })
                        AssistChip(onClick = {}, label = { Text("Actualizan: $updateCount", fontSize = 11.sp) })
                        if (obsCount > 0) {
                            AssistChip(onClick = {}, label = { Text("Obs: $obsCount", fontSize = 11.sp) })
                        }
                    }
                    HorizontalDivider()

                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(annotated) { p ->
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "${p.barcode} | ${p.description}",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Badge(
                                        containerColor = if (p.isUpdate) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer
                                    ) {
                                        Text(if (p.isUpdate) "ACTUALIZA" else "NUEVO", fontSize = 9.sp)
                                    }
                                }
                                Text(
                                    "Stock: ${p.stock} | Costo: ${fmtUsd(p.unitCostUsd)} | Venta: ${fmtUsd(p.salePriceUsd)} | Detal: ${fmtUsd(p.retailPriceUsd)}",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (p.observation.isNotBlank()) {
                                    Text("Obs: ${p.observation}", fontSize = 10.sp, color = MaterialTheme.colorScheme.tertiary)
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
                        TextButton(onClick = { importPreviewList = null }) { Text("Cancelar") }
                        Button(
                            onClick = {
                                val summary = vm.importProductsFromPreviews(list)
                                importPreviewList = null
                                importSummaryResult = summary
                            },
                            modifier = Modifier.testTag("confirm_excel_import_button")
                        ) { Text("Confirmar Carga") }
                    }
                }
            }
    }

    importSummaryResult?.let { sum ->
        AlertDialog(
            onDismissRequest = { importSummaryResult = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Resumen de Importación")
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text("Filas procesadas: ${sum.totalProcessed}", fontWeight = FontWeight.Bold)
                    Text("• Productos nuevos creados: ${sum.createdCount}")
                    Text("• Productos existentes actualizados: ${sum.updatedCount}")
                    if (sum.observations.isNotEmpty()) {
                        HorizontalDivider()
                        Text("Observaciones (${sum.observations.size}):", style = MaterialTheme.typography.labelMedium)
                        sum.observations.take(20).forEach { obs ->
                            Text("• $obs", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else {
                        Text("Sin observaciones ni advertencias.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            },
            confirmButton = {
                Button(onClick = { importSummaryResult = null }) { Text("Entendido") }
            }
        )
    }

    paymentDialogInvoices?.let { selectedList ->
        ConsolidatedSupplierPaymentDialog(
            invoices = selectedList,
            business = business,
            bcvRate = bcvRate,
            effectiveRemaining = { vm.effectiveInvoiceRemaining(it) },
            previewAllocations = { invs, budget, dt, disc ->
                vm.previewSupplierPaymentAllocations(invs, budget, dt, disc)
            },
            supplierPayments = supplierPayments,
            suppliers = suppliers,
            onDismiss = { paymentDialogInvoices = null },
            onConfirm = { dateMs, meth, bank, recName, recPhone, recDoc, ref, cur, amtOrig, disc, shotPath, notes ->
                vm.registerConsolidatedSupplierPayment(
                    invoices = selectedList,
                    paymentDateMillis = dateMs,
                    paymentMethod = meth,
                    bank = bank,
                    recipientName = recName,
                    recipientPhone = recPhone,
                    recipientDocId = recDoc,
                    reference = ref,
                    currency = cur,
                    amountOriginal = amtOrig,
                    applyEarlyDiscount = disc,
                    screenshotPath = shotPath,
                    notes = notes
                )
                paymentDialogInvoices = null
            }
        )
    }

    completedPayment?.let { payment ->
        val paymentCategory = remember(payment, invoices, expenses) {
            resolvePaymentPayableCategory(payment, invoices, expenses)
        }
        SupplierPaymentReceiptDialog(
            payment = payment,
            business = business,
            payableCategory = paymentCategory,
            onDismiss = { vm.dismissCompletedSupplierPayment() }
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

    adjustStockTarget?.let { prod ->
        ManualStockAdjustmentDialog(
            product = prod,
            recentAdjustments = stockAdjustments.filter { it.productId == prod.id }.take(5),
            onDismiss = { adjustStockTarget = null },
            onApply = { mode, qtyInput, reason, pin ->
                if (vm.adjustProductStockManually(prod, mode, qtyInput, reason, pin)) {
                    adjustStockTarget = null
                }
            }
        )
    }

    if (showAdjustmentsHistoryDialog) {
        StockAdjustmentsHistoryDialog(
            adjustments = stockAdjustments,
            onDismiss = { showAdjustmentsHistoryDialog = false }
        )
    }

    if (showCustomerPriceListDialog && business != null) {
        CustomerPriceListPdfDialog(
            business = business!!,
            bcvRate = bcvRate,
            products = products,
            onDismiss = { showCustomerPriceListDialog = false },
            onNotify = { msg -> vm.notifyMessage(msg) }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun ProductEditorDialog(
    existing: ProductEntity?,
    products: List<ProductEntity>,
    prefillCode: String,
    bcvRate: Double,
    supplierSuggestions: List<String>,
    existingCategories: List<String>,
    onDismiss: () -> Unit,
    onSave: (
        String?, String, String, Double, Double, Double, Double, Double, Double, Double, Boolean, String,
        Boolean, String, String, SupplierPaymentCondition, Long, Long, Double, String, String, Double?, Long
    ) -> Unit
) {
    val df = remember { SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()) }
    val dtf = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }

    var matchedExisting by remember(existing?.id) { mutableStateOf(existing) }
    var lastAutoFilledId by remember(existing?.id) { mutableStateOf(existing?.id) }

    var code by remember { mutableStateOf(existing?.barcode ?: prefillCode) }
    var desc by remember { mutableStateOf(existing?.description ?: "") }
    var category by remember { mutableStateOf(existing?.category ?: "") }
    var stock by remember { mutableStateOf((existing?.stock ?: 0.0).toString()) }
    var minStock by remember { mutableStateOf((existing?.minStock ?: 2.0).toString()) }
    var cost by remember { mutableStateOf((existing?.unitCostUsd ?: 0.0).toString()) }
    var profitPct by remember { mutableStateOf((existing?.profitPercent ?: 30.0).toString()) }
    var saleUsd by remember { mutableStateOf((existing?.salePriceUsd ?: 0.0).toString()) }
    var retailPct by remember { mutableStateOf((existing?.retailPercent ?: 35.0).toString()) }
    var retailUsd by remember { mutableStateOf((existing?.retailPriceUsd ?: 0.0).toString()) }
    var byWeight by remember { mutableStateOf(existing?.soldByWeight ?: false) }

    var showScanner by remember { mutableStateOf(false) }

    // Purchase / credit registration option
    var registerPurchase by remember { mutableStateOf(false) }
    var invoiceDateMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var showDatePicker by remember { mutableStateOf(false) }
    var supplierName by remember { mutableStateOf("") }
    var invoiceNumber by remember { mutableStateOf("") }
    var purchasedQty by remember { mutableStateOf("") }
    var purchaseCondition by remember { mutableStateOf(SupplierPaymentCondition.CREDIT) }
    var creditDays by remember { mutableStateOf("15") }
    var earlyDays by remember { mutableStateOf("5") }
    var earlyPct by remember { mutableStateOf("0") }
    var cashMethod by remember { mutableStateOf("Transferencia") }
    var cashRef by remember { mutableStateOf("") }

    fun recalcPrices(newCostStr: String, newPctStr: String, newRPctStr: String) {
        val c = newCostStr.replace(",", ".").toDoubleOrNull() ?: 0.0
        val p = newPctStr.replace(",", ".").toDoubleOrNull() ?: 0.0
        val rp = newRPctStr.replace(",", ".").toDoubleOrNull() ?: 0.0
        if (c > 0.0) {
            saleUsd = String.format(Locale.US, "%.2f", c * (1.0 + p / 100.0))
            retailUsd = String.format(Locale.US, "%.2f", c * (1.0 + rp / 100.0))
        }
    }

    fun handleCodeLookup(rawCode: String, forceApply: Boolean = false) {
        code = rawCode
        if (existing != null) return
        val trimmed = rawCode.trim()
        val found = if (trimmed.isNotBlank()) {
            products.firstOrNull { it.barcode.equals(trimmed, ignoreCase = true) }
        } else null
        matchedExisting = found
        if (found != null && (forceApply || found.id != lastAutoFilledId)) {
            lastAutoFilledId = found.id
            desc = found.description
            category = found.category
            stock = found.stock.toString()
            minStock = found.minStock.toString()
            cost = String.format(Locale.US, "%.2f", found.unitCostUsd)
            profitPct = formatPctClean(found.profitPercent)
            saleUsd = String.format(Locale.US, "%.2f", found.salePriceUsd)
            retailPct = formatPctClean(found.retailPercent)
            retailUsd = String.format(Locale.US, "%.2f", found.retailPriceUsd)
            byWeight = found.soldByWeight
        } else if (found == null) {
            lastAutoFilledId = null
        }
    }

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
                    Text(
                        if (matchedExisting == null) "Nuevo Producto" else "Editar / Cargar Producto",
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
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = code,
                            onValueChange = { handleCodeLookup(it, forceApply = false) },
                            label = { Text("Código / Barras") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        FilledTonalIconButton(
                            onClick = { showScanner = true },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Filled.QrCodeScanner, contentDescription = "Escanear código")
                        }
                    }

                    if (existing == null && matchedExisting != null) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "Producto existente en catálogo (Stock: ${fmtQty(matchedExisting!!.stock, matchedExisting!!.soldByWeight)} • Costo ant: ${fmtUsd(matchedExisting!!.unitCostUsd)}). Se actualizará al guardar.",
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }

                    OutlinedTextField(
                        value = desc,
                        onValueChange = { desc = it },
                        label = { Text("Descripción *") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = category,
                        onValueChange = { if (it.length <= 80) category = it },
                        label = { Text("Categoría (opcional, ej. Víveres, Charcutería)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (existingCategories.isNotEmpty() && category.isBlank()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(existingCategories) { cat ->
                                SuggestionChip(onClick = { category = cat }, label = { Text(cat, fontSize = 11.sp) })
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = stock, onValueChange = { stock = it }, label = { Text("Stock") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = minStock, onValueChange = { minStock = it }, label = { Text("Mínimo") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = cost,
                            onValueChange = { cost = it; recalcPrices(it, profitPct, retailPct) },
                            label = { Text("Costo U$") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = profitPct,
                            onValueChange = { profitPct = it; recalcPrices(cost, it, retailPct) },
                            label = { Text("% Gan.") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    val prevCost = matchedExisting?.unitCostUsd ?: 0.0
                    val enteredCostNum = cost.replace(",", ".").toDoubleOrNull()
                    if (matchedExisting != null && prevCost > 0.0 && enteredCostNum != null && enteredCostNum >= 0.0) {
                        val diff = roundUsd2(enteredCostNum - prevCost)
                        if (abs(diff) >= 0.01) {
                            val isUp = diff > 0.0
                            val pctDelta = ((enteredCostNum - prevCost) / prevCost) * 100.0
                            Surface(
                                color = if (isUp) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (isUp) Icons.Filled.TrendingUp else Icons.Filled.TrendingDown,
                                        contentDescription = null
                                    )
                                    Text(
                                        if (isUp) "Subida de costo: ${fmtUsd(prevCost)} → ${fmtUsd(enteredCostNum)} (+${fmtUsd(diff)} / +${String.format(Locale.US, "%.1f", pctDelta)}%). Precio recalculado."
                                        else "Bajada de costo: ${fmtUsd(prevCost)} → ${fmtUsd(enteredCostNum)} (-${fmtUsd(-diff)} / ${String.format(Locale.US, "%.1f", pctDelta)}%). Precio recalculado.",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }
                    }

                    val sVal = saleUsd.replace(",", ".").toDoubleOrNull() ?: 0.0
                    OutlinedTextField(
                        value = saleUsd,
                        onValueChange = { saleUsd = it },
                        label = { Text("Precio Venta $ (${roundBs(sVal, bcvRate)} Bs)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = retailPct,
                            onValueChange = { retailPct = it; recalcPrices(cost, profitPct, it) },
                            label = { Text("% Detal") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        val rVal = retailUsd.replace(",", ".").toDoubleOrNull() ?: 0.0
                        OutlinedTextField(
                            value = retailUsd,
                            onValueChange = { retailUsd = it },
                            label = { Text("Detal $ (${roundBs(rVal, bcvRate)} Bs)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = byWeight, onCheckedChange = { byWeight = it })
                        Text("Venta al peso / granel (kg)")
                    }

                    HorizontalDivider()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = registerPurchase, onCheckedChange = { registerPurchase = it })
                        Column {
                            Text("Registrar Compra / Factura Proveedor", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall)
                            Text("Si es a Crédito, se agrega directo a Cuentas por Pagar", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    if (registerPurchase) {
                        OutlinedTextField(
                            value = supplierName,
                            onValueChange = { supplierName = it },
                            label = { Text("Proveedor *") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (supplierSuggestions.isNotEmpty() && supplierName.isBlank()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(supplierSuggestions) { sup ->
                                    SuggestionChip(onClick = { supplierName = sup }, label = { Text(sup, fontSize = 11.sp) })
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = invoiceNumber,
                                onValueChange = { invoiceNumber = it },
                                label = { Text("Nro. Factura *") },
                                singleLine = true,
                                modifier = Modifier.weight(1.2f)
                            )
                            OutlinedTextField(
                                value = purchasedQty,
                                onValueChange = { purchasedQty = it },
                                label = { Text("Cant. (opc)") },
                                placeholder = { Text(stock) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(0.9f)
                            )
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth().clickable { showDatePicker = true }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Fecha de Compra: ${df.format(Date(invoiceDateMillis))}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                    Text("Registro en sistema: ${dtf.format(Date())}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                TextButton(onClick = { showDatePicker = true }) { Text("Cambiar") }
                            }
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            SupplierPaymentCondition.entries.forEach { cond ->
                                FilterChip(
                                    selected = purchaseCondition == cond,
                                    onClick = { purchaseCondition = cond },
                                    label = { Text(cond.label) }
                                )
                            }
                        }
                        if (purchaseCondition == SupplierPaymentCondition.CREDIT) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedTextField(value = creditDays, onValueChange = { creditDays = it }, label = { Text("Plazo d") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(value = earlyDays, onValueChange = { earlyDays = it }, label = { Text("Pronto d") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(value = earlyPct, onValueChange = { earlyPct = it }, label = { Text("% Desc") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                            }
                        } else {
                            OutlinedTextField(value = cashMethod, onValueChange = { cashMethod = it }, label = { Text("Método Pago Contado") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = cashRef, onValueChange = { cashRef = it }, label = { Text("Referencia") }, singleLine = true, modifier = Modifier.fillMaxWidth())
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
                        onClick = {
                            val stockNum = stock.replace(",", ".").toDoubleOrNull() ?: 0.0
                            val pQty = purchasedQty.replace(",", ".").toDoubleOrNull()
                            onSave(
                                matchedExisting?.id,
                                code,
                                desc,
                                stockNum,
                                minStock.replace(",", ".").toDoubleOrNull() ?: 2.0,
                                cost.replace(",", ".").toDoubleOrNull() ?: 0.0,
                                profitPct.replace(",", ".").toDoubleOrNull() ?: 30.0,
                                saleUsd.replace(",", ".").toDoubleOrNull() ?: 0.0,
                                retailPct.replace(",", ".").toDoubleOrNull() ?: 35.0,
                                retailUsd.replace(",", ".").toDoubleOrNull() ?: 0.0,
                                byWeight,
                                category,
                                registerPurchase,
                                supplierName,
                                invoiceNumber,
                                purchaseCondition,
                                creditDays.toLongOrNull() ?: 15L,
                                earlyDays.toLongOrNull() ?: 0L,
                                earlyPct.replace(",", ".").toDoubleOrNull() ?: 0.0,
                                cashMethod,
                                cashRef,
                                pQty,
                                invoiceDateMillis
                            )
                        },
                        modifier = Modifier.testTag("save_product_button")
                    ) { Text("Guardar") }
                }
            }
        }

    if (showScanner) {
        BarcodeScannerDialog(
            onDismiss = { showScanner = false },
            onBarcodeDetected = { scanned ->
                showScanner = false
                handleCodeLookup(scanned.trim(), forceApply = true)
            }
        )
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
}

private data class EditableComboItem(
    val productId: String,
    val description: String,
    val soldByWeight: Boolean,
    val unitPriceUsd: Double,
    val stock: Double,
    val qtyText: String
)

private fun formatComboQtyInput(qty: Double): String {
    val clean = roundComboQty(qty)
    if (clean <= 0.0) return ""
    return if (clean % 1.0 == 0.0) {
        clean.toLong().toString()
    } else {
        BigDecimal.valueOf(clean).stripTrailingZeros().toPlainString()
    }
}

private fun parseComboQtyInput(raw: String): Double? =
    raw.trim().replace(",", ".").toDoubleOrNull()?.let { roundComboQty(it) }

@Composable
private fun ComboEditorDialog(
    existing: ComboEntity?,
    products: List<ProductEntity>,
    onDismiss: () -> Unit,
    onSave: (String, Double, List<ComboItemRef>) -> Unit
) {
    val productsById = remember(products) { products.associateBy { it.id } }
    var name by remember(existing?.id) { mutableStateOf(existing?.name.orEmpty()) }
    var comboPrice by remember(existing?.id) {
        mutableStateOf(
            existing?.comboPriceUsd?.takeIf { it > 0.0 }?.let { String.format(Locale.US, "%.2f", it) }.orEmpty()
        )
    }
    var draftItems by remember(existing?.id) {
        mutableStateOf(
            existing?.items?.map { ref ->
                val prod = productsById[ref.productId]
                EditableComboItem(
                    productId = ref.productId,
                    description = prod?.description ?: ref.description,
                    soldByWeight = prod?.soldByWeight ?: (ref.quantity % 1.0 != 0.0),
                    unitPriceUsd = prod?.salePriceUsd ?: 0.0,
                    stock = prod?.stock ?: 0.0,
                    qtyText = formatComboQtyInput(ref.quantity)
                )
            } ?: emptyList()
        )
    }
    var search by remember { mutableStateOf("") }
    var highlightedProductId by remember { mutableStateOf<String?>(null) }
    var infoBanner by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val matchingProducts = remember(search, products) {
        val q = search.trim()
        if (q.isBlank()) emptyList()
        else products.filter {
            it.description.contains(q, ignoreCase = true) ||
                it.barcode.contains(q, ignoreCase = true)
        }.take(6)
    }

    val normalCatalogValueUsd = remember(draftItems) {
        roundUsd2(
            draftItems.sumOf { item ->
                val qty = parseComboQtyInput(item.qtyText) ?: 0.0
                (item.unitPriceUsd * qty).coerceAtLeast(0.0)
            }
        )
    }
    val parsedPrice = comboPrice.trim().replace(",", ".").toDoubleOrNull()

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
                        if (existing == null) "Crear Combo" else "Editar Combo",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Configura productos y cantidades exactas por combo",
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
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; errorMsg = null },
                    label = { Text("Nombre del Combo *") },
                    placeholder = { Text("Ej. Combo Desayuno Familiar") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("combo_name_input")
                )
                OutlinedTextField(
                    value = comboPrice,
                    onValueChange = { comboPrice = it; errorMsg = null },
                    label = { Text("Precio Especial ($) *") },
                    placeholder = { Text("0.00") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("combo_price_input")
                )

                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it; infoBanner = null },
                    label = { Text("Agregar producto (nombre o código)...") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (search.isNotBlank()) {
                            IconButton(onClick = { search = "" }) {
                                Icon(Icons.Filled.Clear, contentDescription = "Limpiar búsqueda")
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("combo_product_search_input")
                )

                if (matchingProducts.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        matchingProducts.forEach { p ->
                            val alreadyIndex = draftItems.indexOfFirst { it.productId == p.id }
                            val alreadyInCombo = alreadyIndex >= 0
                            val unitLabel = if (p.soldByWeight) "Por peso (kg)" else "Por unidad"
                            Surface(
                                color = if (alreadyInCombo) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                                },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        val step = if (p.soldByWeight) 0.25 else 1.0
                                        if (alreadyInCombo) {
                                            draftItems = draftItems.map { item ->
                                                if (item.productId == p.id) {
                                                    val current = parseComboQtyInput(item.qtyText) ?: 0.0
                                                    val nextQty = roundComboQty(current + step)
                                                    item.copy(qtyText = formatComboQtyInput(nextQty))
                                                } else item
                                            }
                                            highlightedProductId = p.id
                                            infoBanner = "Cantidad incrementada en '${p.description}' (+${formatComboQtyInput(step)} ${if (p.soldByWeight) "kg" else "und"})"
                                        } else {
                                            draftItems = draftItems + EditableComboItem(
                                                productId = p.id,
                                                description = p.description,
                                                soldByWeight = p.soldByWeight,
                                                unitPriceUsd = p.salePriceUsd,
                                                stock = p.stock,
                                                qtyText = "1"
                                            )
                                            highlightedProductId = p.id
                                            infoBanner = null
                                        }
                                        errorMsg = null
                                        search = ""
                                    }
                                    .testTag("combo_search_result_${p.id}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(p.description, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            "$unitLabel • Stock: ${fmtQty(p.stock, p.soldByWeight)} • ${fmtUsd(p.salePriceUsd)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        if (alreadyInCombo) "+ Sumar" else "+ Agregar",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }

                infoBanner?.let { msg ->
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            msg,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }

                Text(
                    "Productos incluidos en el combo (${draftItems.size})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )

                if (draftItems.isEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "Busca y selecciona productos arriba para incluirlos y configurar sus cantidades.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                } else {
                    draftItems.forEach { item ->
                        val parsedItemQty = parseComboQtyInput(item.qtyText)
                        val isInvalidQty = parsedItemQty == null || parsedItemQty <= 0.0001
                        val isHighlighted = highlightedProductId == item.productId
                        val step = if (item.soldByWeight) 0.25 else 1.0
                        val minStep = if (item.soldByWeight) 0.05 else 1.0
                        val unitLabel = if (item.soldByWeight) "kg (acepta decimales ej. 0.300)" else "unidad(es)"

                        Surface(
                            color = if (isHighlighted) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            item.description,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            "Unidad: $unitLabel • Inv.: ${fmtQty(item.stock, item.soldByWeight)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            draftItems = draftItems.filterNot { it.productId == item.productId }
                                            if (highlightedProductId == item.productId) highlightedProductId = null
                                            errorMsg = null
                                        },
                                        modifier = Modifier.size(36.dp).testTag("remove_combo_item_${item.productId}")
                                    ) {
                                        Icon(
                                            Icons.Outlined.Delete,
                                            contentDescription = "Quitar producto del combo",
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(
                                        onClick = {
                                            val current = parsedItemQty ?: step
                                            val next = roundComboQty((current - step).coerceAtLeast(minStep))
                                            draftItems = draftItems.map {
                                                if (it.productId == item.productId) it.copy(qtyText = formatComboQtyInput(next)) else it
                                            }
                                            errorMsg = null
                                        },
                                        modifier = Modifier.size(40.dp).testTag("combo_item_minus_${item.productId}")
                                    ) {
                                        Icon(Icons.Filled.RemoveCircleOutline, contentDescription = "Disminuir cantidad")
                                    }

                                    OutlinedTextField(
                                        value = item.qtyText,
                                        onValueChange = { raw ->
                                            val filtered = raw.filter { it.isDigit() || it == '.' || it == ',' }
                                            draftItems = draftItems.map {
                                                if (it.productId == item.productId) it.copy(qtyText = filtered) else it
                                            }
                                            errorMsg = null
                                        },
                                        label = { Text(if (item.soldByWeight) "Cant. (kg)" else "Cantidad") },
                                        suffix = { Text(if (item.soldByWeight) "kg" else "und", fontSize = 11.sp) },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        singleLine = true,
                                        isError = isInvalidQty,
                                        modifier = Modifier.weight(1f).testTag("combo_item_qty_${item.productId}")
                                    )

                                    IconButton(
                                        onClick = {
                                            val current = parsedItemQty ?: 0.0
                                            val next = roundComboQty(current + step)
                                            draftItems = draftItems.map {
                                                if (it.productId == item.productId) it.copy(qtyText = formatComboQtyInput(next)) else it
                                            }
                                            errorMsg = null
                                        },
                                        modifier = Modifier.size(40.dp).testTag("combo_item_plus_${item.productId}")
                                    ) {
                                        Icon(Icons.Filled.AddCircleOutline, contentDescription = "Aumentar cantidad")
                                    }
                                }
                            }
                        }
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "Valor individual por separado: ${fmtUsd(normalCatalogValueUsd)}",
                                fontFamily = JetBrainsMonoFamily,
                                style = MaterialTheme.typography.bodySmall
                            )
                            if (parsedPrice != null && parsedPrice > 0.0 && normalCatalogValueUsd > parsedPrice) {
                                Text(
                                    "Ahorro del combo: ${fmtUsd(normalCatalogValueUsd - parsedPrice)}",
                                    fontFamily = JetBrainsMonoFamily,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                errorMsg?.let { err ->
                    Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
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
                        val cleanName = name.trim()
                        val cleanPrice = parsedPrice ?: 0.0
                        val resolvedRefs = draftItems.mapNotNull { item ->
                            val q = parseComboQtyInput(item.qtyText)
                            if (q != null && q > 0.0001) {
                                ComboItemRef(
                                    productId = item.productId,
                                    description = item.description,
                                    quantity = q
                                )
                            } else null
                        }
                        when {
                            cleanName.isBlank() -> {
                                errorMsg = "Ingresa el nombre del combo."
                            }
                            cleanPrice <= 0.005 -> {
                                errorMsg = "Ingresa un precio especial válido en USD mayor a 0."
                            }
                            draftItems.isEmpty() -> {
                                errorMsg = "Agrega al menos un producto al combo."
                            }
                            resolvedRefs.size != draftItems.size -> {
                                errorMsg = "Todas las cantidades de los productos deben ser mayores a 0."
                            }
                            else -> {
                                onSave(cleanName, roundUsd2(cleanPrice), resolvedRefs)
                            }
                        }
                    },
                    modifier = Modifier.testTag("save_combo_button")
                ) {
                    Text(if (existing == null) "Guardar Combo" else "Guardar Cambios")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ManualStockAdjustmentDialog(
    product: ProductEntity,
    recentAdjustments: List<StockAdjustmentEntity>,
    onDismiss: () -> Unit,
    onApply: (StockAdjustmentMode, Double, String, String) -> Unit
) {
    var mode by remember { mutableStateOf(StockAdjustmentMode.ADD) }
    var quantityInput by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf("") }
    var adminPin by remember { mutableStateOf("") }
    val dtf = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }

    val parsedQty = quantityInput.replace(",", ".").toDoubleOrNull()
    val resultingStock = remember(mode, parsedQty, product.stock) {
        if (parsedQty == null || parsedQty < 0.0) null
        else when (mode) {
            StockAdjustmentMode.ADD -> product.stock + parsedQty
            StockAdjustmentMode.SUBTRACT -> product.stock - parsedQty
            StockAdjustmentMode.SET_EXACT -> parsedQty
        }
    }
    val isNegativeResult = resultingStock != null && resultingStock < -0.0001
    val isValidQty = parsedQty != null && parsedQty >= 0.0 &&
        (mode == StockAdjustmentMode.SET_EXACT || parsedQty > 0.0) &&
        !isNegativeResult

    ChemaModalDialog(
        onDismissRequest = onDismiss,
        fillMaxHeight = false,
        maxHeight = 640.dp
    ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Ajustar Stock Manual", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(product.description, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Cerrar")
                    }
                }

                Spacer(Modifier.height(8.dp))

                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("Código: ${product.barcode}", style = MaterialTheme.typography.labelSmall)
                                Text("Stock Actual:", style = MaterialTheme.typography.bodySmall)
                            }
                            Text(
                                fmtQty(product.stock, product.soldByWeight),
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    Text("Tipo de ajuste:", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        StockAdjustmentMode.entries.forEach { m ->
                            FilterChip(
                                selected = mode == m,
                                onClick = { mode = m },
                                label = { Text(m.label) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = quantityInput,
                        onValueChange = { quantityInput = it },
                        label = {
                            Text(
                                when (mode) {
                                    StockAdjustmentMode.ADD -> "Cantidad a sumar *"
                                    StockAdjustmentMode.SUBTRACT -> "Cantidad a restar *"
                                    StockAdjustmentMode.SET_EXACT -> "Nuevo stock exacto *"
                                }
                            )
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        isError = isNegativeResult,
                        modifier = Modifier.fillMaxWidth().testTag("manual_stock_qty_input")
                    )

                    if (resultingStock != null) {
                        Surface(
                            color = if (isNegativeResult) MaterialTheme.colorScheme.errorContainer
                            else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (isNegativeResult) "El stock resultante no puede ser negativo."
                                else "Nuevo stock resultante: ${fmtQty(resultingStock.coerceAtLeast(0.0), product.soldByWeight)}",
                                modifier = Modifier.padding(10.dp),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (isNegativeResult) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }

                    OutlinedTextField(
                        value = reason,
                        onValueChange = { if (it.length <= 200) reason = it },
                        label = { Text("Motivo breve (opcional, ej. Conteo físico)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("manual_stock_reason_input")
                    )

                    OutlinedTextField(
                        value = adminPin,
                        onValueChange = { if (it.length <= 8) adminPin = it },
                        label = { Text("PIN de Administrador *") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("manual_stock_admin_pin_input")
                    )

                    if (recentAdjustments.isNotEmpty()) {
                        HorizontalDivider()
                        Text("Últimos ajustes de este producto:", style = MaterialTheme.typography.labelMedium)
                        recentAdjustments.forEach { adj ->
                            val sign = if (adj.delta >= 0) "+" else ""
                            Text(
                                "• ${dtf.format(Date(adj.createdAtMillis))}: ${fmtQty(adj.previousStock, product.soldByWeight)} → ${fmtQty(adj.newStock, product.soldByWeight)} ($sign${fmtQty(adj.delta, product.soldByWeight)})" +
                                    if (adj.reason.isNotBlank()) " · ${adj.reason}" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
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
                        enabled = isValidQty && adminPin.length >= 4,
                        onClick = {
                            val qtyVal = parsedQty ?: return@Button
                            onApply(mode, qtyVal, reason, adminPin)
                        },
                        modifier = Modifier.testTag("confirm_manual_stock_adjustment_button")
                    ) { Text("Aplicar Ajuste") }
                }
    }
}

@Composable
private fun StockAdjustmentsHistoryDialog(
    adjustments: List<StockAdjustmentEntity>,
    onDismiss: () -> Unit
) {
    val dtf = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }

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
                    Text("Bitácora de Ajustes de Stock (${adjustments.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Cerrar")
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                if (adjustments.isEmpty()) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text("Aún no se han registrado ajustes manuales de stock.", style = MaterialTheme.typography.bodyMedium)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(adjustments, key = { it.id }) { adj ->
                            val sign = if (adj.delta >= 0) "+" else ""
                            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                                        Text(adj.productDescription, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            "$sign${String.format(Locale.US, "%.2f", adj.delta).removeSuffix(".00")}",
                                            fontFamily = JetBrainsMonoFamily,
                                            fontWeight = FontWeight.Bold,
                                            color = if (adj.delta >= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                        )
                                    }
                                    Text(
                                        "${dtf.format(Date(adj.createdAtMillis))} • ${StockAdjustmentMode.fromRaw(adj.adjustmentMode).label} • ${adj.previousStock} → ${adj.newStock}",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    Text(
                                        "Resp: ${adj.employeeName.ifBlank { "Admin" }}" + if (adj.reason.isNotBlank()) " • ${adj.reason}" else "",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Cerrar") }
                }
            }
        }
}
