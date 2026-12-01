package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.credentials.CredentialManager
import com.example.data.model.BusinessProfileEntity
import com.example.data.model.EmployeeEntity
import com.example.data.model.EmployeeRole
import com.example.data.model.ResetScope
import com.example.data.model.currentCalendarMonthStartMillis
import com.example.data.model.effectivePeriodLabel
import com.example.data.model.effectivePeriodStartMillis
import com.example.data.remote.GoogleAuthHelper
import com.example.ui.components.ChemaModalDialog
import com.example.ui.viewmodel.ChemaViewModel
import com.example.util.ExcelHelper
import com.example.util.PdfGenerator
import com.example.util.ShareHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    vm: ChemaViewModel,
    userEmail: String?,
    onRequestSignIn: () -> Unit,
    onSignedOut: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }

    val business by vm.activeBusiness.collectAsState()
    val businesses by vm.businesses.collectAsState()
    val employees by vm.employees.collectAsState()
    val products by vm.products.collectAsState()
    val combos by vm.combos.collectAsState()
    val customers by vm.customers.collectAsState()
    val transactions by vm.transactions.collectAsState()
    val supplierInvoices by vm.supplierInvoices.collectAsState()
    val supplierPayments by vm.supplierPayments.collectAsState()
    val expenses by vm.expenses.collectAsState()
    val dailyClosings by vm.dailyClosings.collectAsState()
    val stockAdjustments by vm.stockAdjustments.collectAsState()
    val isResetting by vm.isResettingData.collectAsState()
    val prefs by vm.prefs.collectAsState()

    var showNewBusinessDialog by remember { mutableStateOf(false) }
    var showArchivedBusinesses by remember { mutableStateOf(false) }
    var businessEditorTarget by remember { mutableStateOf<BusinessProfileEntity?>(null) }
    var businessDeleteTarget by remember { mutableStateOf<BusinessProfileEntity?>(null) }
    var employeeEditorState by remember { mutableStateOf<Pair<Boolean, EmployeeEntity?>>(false to null) }
    var employeeDeleteTarget by remember { mutableStateOf<EmployeeEntity?>(null) }
    var showNewPeriodDialog by remember { mutableStateOf(false) }
    var showResetDataDialog by remember { mutableStateOf(false) }
    var showEmailConnectDialog by remember { mutableStateOf(false) }

    var name by remember(business) { mutableStateOf(business?.name ?: "") }
    var rif by remember(business) { mutableStateOf(business?.rif ?: "") }
    var bizType by remember(business) { mutableStateOf(business?.businessType ?: "Minimarket / Charcutería") }
    var phone by remember(business) { mutableStateOf(business?.phone ?: "") }
    var address by remember(business) { mutableStateOf(business?.address ?: "") }
    var nextControlText by remember(business?.nextControlNumber) {
        mutableStateOf((business?.nextControlNumber ?: 1L).toString())
    }
    var alertDays by remember(business) { mutableStateOf((business?.dueAlertDays ?: 2L).toString()) }
    var pendingLogoUri by remember { mutableStateOf<Uri?>(null) }

    var newPmBank by remember { mutableStateOf("") }
    var newPosBank by remember { mutableStateOf("") }
    var editBankState by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    val dtf = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }

    val logoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri -> pendingLogoUri = uri }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Ajustes, Empresas y Empleados") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Cloud Sync & Account
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Sincronización Multi-Dispositivo (Firebase)", style = MaterialTheme.typography.titleMedium)
                        if (!userEmail.isNullOrBlank()) {
                            Text("Cuenta conectada: $userEmail", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { vm.pushLocalDataToCloud() }, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Subir Respaldo")
                                }
                                OutlinedButton(
                                    onClick = {
                                        GoogleAuthHelper.signOut(credentialManager, scope, onSignOutComplete = onSignedOut)
                                    },
                                    modifier = Modifier.weight(1f)
                                ) { Text("Cerrar Sesión") }
                            }
                        } else {
                            Text("Operando en Modo Local Offline. Inicia sesión con tu correo o Google para sincronizar en tiempo real entre Android, iPhone y PC.", style = MaterialTheme.typography.bodySmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { showEmailConnectDialog = true }, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Filled.Email, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Conectar Correo")
                                }
                                OutlinedButton(onClick = onRequestSignIn, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Filled.CloudSync, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Google")
                                }
                            }
                        }
                    }
                }
            }

            // 2. Multi-Company Switcher
            item {
                val activeBusinesses = remember(businesses) { businesses.filter { it.active } }
                val archivedBusinesses = remember(businesses) { businesses.filter { !it.active } }
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Text("Perfiles de Empresa (${activeBusinesses.size})", style = MaterialTheme.typography.titleMedium)
                            TextButton(onClick = { showNewBusinessDialog = true }) { Text("+ Nueva Empresa") }
                        }
                        activeBusinesses.forEach { b ->
                            val isSelected = b.id == business?.id
                            Surface(
                                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth().clickable { vm.selectBusiness(b.id) }
                            ) {
                                Row(Modifier.padding(12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(b.name, fontWeight = FontWeight.Bold)
                                            if (isSelected) {
                                                Icon(Icons.Filled.CheckCircle, contentDescription = "Activo", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                                            }
                                        }
                                        Text("${b.rif} • ${b.businessType}", style = MaterialTheme.typography.bodySmall)
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(onClick = { businessEditorTarget = b }, modifier = Modifier.size(36.dp)) {
                                            Icon(Icons.Outlined.Edit, contentDescription = "Editar empresa ${b.name}", modifier = Modifier.size(18.dp))
                                        }
                                        IconButton(onClick = { businessDeleteTarget = b }, modifier = Modifier.size(36.dp)) {
                                            Icon(Icons.Outlined.Delete, contentDescription = "Eliminar empresa ${b.name}", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }

                        if (archivedBusinesses.isNotEmpty()) {
                            FilterChip(
                                selected = showArchivedBusinesses,
                                onClick = { showArchivedBusinesses = !showArchivedBusinesses },
                                label = { Text("Ver empresas archivadas (${archivedBusinesses.size})", fontSize = 11.sp) }
                            )
                            if (showArchivedBusinesses) {
                                archivedBusinesses.forEach { b ->
                                    Surface(
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(Modifier.padding(12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                            Column(Modifier.weight(1f)) {
                                                Text("${b.name} (Archivada)", fontWeight = FontWeight.Bold)
                                                Text("${b.rif} • ${b.businessType}", style = MaterialTheme.typography.bodySmall)
                                            }
                                            TextButton(onClick = { vm.restoreBusiness(b) }) {
                                                Text("Restaurar")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. Edit Active Company & Correlative
            if (business != null) {
                val biz = business!!
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Configuración de ${biz.name}", style = MaterialTheme.typography.titleMedium)
                            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nombre") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = rif, onValueChange = { rif = it }, label = { Text("RIF") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Teléfono") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Dirección") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(
                                value = nextControlText,
                                onValueChange = { nextControlText = it.filter { ch -> ch.isDigit() } },
                                label = { Text("Próximo Nro. de Factura / Control") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = alertDays,
                                onValueChange = { alertDays = it },
                                label = { Text("Días de alerta antes de vencimiento proveedores") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { logoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                                    modifier = Modifier.weight(1f)
                                ) { Text("Cambiar Logo") }
                                Button(
                                    onClick = {
                                        vm.updateBusinessSettings(
                                            name = name,
                                            rif = rif,
                                            businessType = bizType,
                                            phone = phone,
                                            address = address,
                                            posBanks = biz.posBanks,
                                            pagoMovilBanks = biz.pagoMovilBanks,
                                            dueAlertDays = alertDays.toLongOrNull() ?: 2L,
                                            nextControlNumber = nextControlText.toLongOrNull(),
                                            logoUri = pendingLogoUri
                                        )
                                    },
                                    modifier = Modifier.weight(1f)
                                ) { Text("Guardar Cambios") }
                            }
                        }
                    }
                }

                // 3b. Bancos Pago Móvil CRUD
                item {
                    BankManagerCard(
                        title = "Bancos Pago Móvil (${biz.pagoMovilBanks.size})",
                        subtitle = "Cuentas receptoras disponibles al cobrar con Pago Móvil.",
                        banks = biz.pagoMovilBanks,
                        newBankInput = newPmBank,
                        onNewBankChange = { newPmBank = it },
                        onAdd = {
                            vm.addBank(isPagoMovil = true, name = newPmBank)
                            newPmBank = ""
                        },
                        onEdit = { old -> editBankState = true to old },
                        onDelete = { bank -> vm.deleteBank(isPagoMovil = true, name = bank) }
                    )
                }

                // 3c. Bancos Punto de Venta (POS) CRUD
                item {
                    BankManagerCard(
                        title = "Bancos Punto de Venta POS (${biz.posBanks.size})",
                        subtitle = "Bancos de puntos de venta para cuadre y cierre de lotes.",
                        banks = biz.posBanks,
                        newBankInput = newPosBank,
                        onNewBankChange = { newPosBank = it },
                        onAdd = {
                            vm.addBank(isPagoMovil = false, name = newPosBank)
                            newPosBank = ""
                        },
                        onEdit = { old -> editBankState = false to old },
                        onDelete = { bank -> vm.deleteBank(isPagoMovil = false, name = bank) }
                    )
                }
            }

            // 4. Employees & PIN Manager
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Text("Vendedores y PIN (${employees.size})", style = MaterialTheme.typography.titleMedium)
                            TextButton(
                                onClick = { employeeEditorState = true to null },
                                modifier = Modifier.testTag("add_employee_button")
                            ) { Text("+ Agregar") }
                        }
                        employees.forEach { emp ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("${emp.code} - ${emp.name}", style = MaterialTheme.typography.titleSmall)
                                    Text("${EmployeeRole.fromRaw(emp.role).label} • PIN: ****", style = MaterialTheme.typography.bodySmall)
                                }
                                Row {
                                    IconButton(
                                        onClick = { employeeEditorState = true to emp },
                                        modifier = Modifier.testTag("edit_employee_button_${emp.id}")
                                    ) {
                                        Icon(Icons.Outlined.Edit, contentDescription = "Editar empleado ${emp.name}")
                                    }
                                    IconButton(onClick = { employeeDeleteTarget = emp }) {
                                        Icon(Icons.Outlined.Delete, contentDescription = "Eliminar empleado ${emp.name}", tint = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 5. Theme Toggle
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Apariencia", style = MaterialTheme.typography.titleMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = prefs.darkTheme == null, onClick = { vm.setDarkTheme(null) }, label = { Text("Sistema") })
                            FilterChip(selected = prefs.darkTheme == false, onClick = { vm.setDarkTheme(false) }, label = { Text("Claro") })
                            FilterChip(selected = prefs.darkTheme == true, onClick = { vm.setDarkTheme(true) }, label = { Text("Oscuro") })
                        }
                    }
                }
            }

            // 6. Period Management & Safe Data Reset
            if (business != null) {
                val biz = business!!
                val activePeriodText = effectivePeriodLabel(biz)
                val activePeriodStart = effectivePeriodStartMillis(biz)
                val isCustomPeriod = biz.activePeriodStartMillis > currentCalendarMonthStartMillis() || biz.activePeriodLabel.isNotBlank()
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Outlined.EventRepeat, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Text("Gestión de Períodos y Reinicio de Datos", style = MaterialTheme.typography.titleMedium)
                            }

                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        "Período Operativo Actual: $activePeriodText",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        "Inicio de corte: ${dtf.format(Date(activePeriodStart))}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        "Al iniciar un nuevo mes o período operativo, el stock actual, productos, proveedores y clientes permanecen intactos. Las ventas, compras y gastos previos siguen accesibles en el historial y filtros.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                Button(
                                    onClick = { showNewPeriodDialog = true },
                                    modifier = Modifier.weight(1f).testTag("start_new_period_button")
                                ) {
                                    Icon(Icons.Filled.CalendarMonth, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Iniciar Nuevo Período / Mes", fontSize = 12.sp)
                                }
                                if (isCustomPeriod) {
                                    OutlinedButton(
                                        onClick = { vm.resetPeriodToCalendarMonth() },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Text("Mes Calendario", fontSize = 11.sp)
                                    }
                                }
                            }

                            HorizontalDivider()

                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Icon(Icons.Outlined.DeleteSweep, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                                        Text(
                                            "Limpieza de Datos de Prueba / Reinicio",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                    Text(
                                        "Borra datos de prueba con doble confirmación obligatoria y PIN de administrador (solo movimientos o reinicio completo). Se sincroniza en local y nube.",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    OutlinedButton(
                                        onClick = { showResetDataDialog = true },
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                        modifier = Modifier.fillMaxWidth().testTag("open_reset_data_dialog_button")
                                    ) {
                                        Icon(Icons.Outlined.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Limpiar Datos de Prueba / Empezar de Cero")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewBusinessDialog) {
        var nName by remember { mutableStateOf("") }
        var nRif by remember { mutableStateOf("") }
        var nType by remember { mutableStateOf("Minimarket / Charcutería") }
        var nPhone by remember { mutableStateOf("") }
        var nAddr by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewBusinessDialog = false },
            title = { Text("Nueva Empresa") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = nName, onValueChange = { nName = it }, label = { Text("Nombre *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = nRif, onValueChange = { nRif = it }, label = { Text("RIF *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = nType, onValueChange = { nType = it }, label = { Text("Tipo de comercio") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = nPhone, onValueChange = { nPhone = it }, label = { Text("Teléfono") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = nAddr, onValueChange = { nAddr = it }, label = { Text("Dirección") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(onClick = {
                    vm.createBusiness(nName, nRif, nType, nPhone, nAddr, null)
                    showNewBusinessDialog = false
                }) { Text("Crear") }
            },
            dismissButton = { TextButton(onClick = { showNewBusinessDialog = false }) { Text("Cancelar") } }
        )
    }

    businessEditorTarget?.let { target ->
        var eName by remember(target.id) { mutableStateOf(target.name) }
        var eRif by remember(target.id) { mutableStateOf(target.rif) }
        var eType by remember(target.id) { mutableStateOf(target.businessType) }
        var ePhone by remember(target.id) { mutableStateOf(target.phone) }
        var eAddr by remember(target.id) { mutableStateOf(target.address) }
        ChemaModalDialog(
            onDismissRequest = { businessEditorTarget = null },
            fillMaxHeight = false,
            maxHeight = 560.dp
        ) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text("Editar Empresa", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                IconButton(onClick = { businessEditorTarget = null }) {
                    Icon(Icons.Filled.Close, contentDescription = "Cerrar")
                }
            }
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(value = eName, onValueChange = { eName = it }, label = { Text("Nombre *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = eRif, onValueChange = { eRif = it }, label = { Text("RIF *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = eType, onValueChange = { eType = it }, label = { Text("Tipo de comercio") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = ePhone, onValueChange = { ePhone = it }, label = { Text("Teléfono") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = eAddr, onValueChange = { eAddr = it }, label = { Text("Dirección") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                TextButton(onClick = { businessEditorTarget = null }) { Text("Cancelar") }
                Button(onClick = {
                    if (vm.updateBusinessProfile(target, eName, eRif, eType, ePhone, eAddr)) {
                        businessEditorTarget = null
                    }
                }) { Text("Guardar") }
            }
        }
    }

    businessDeleteTarget?.let { target ->
        val activeCount = businesses.count { it.active }
        val isLast = target.active && activeCount <= 1
        AlertDialog(
            onDismissRequest = { businessDeleteTarget = null },
            title = { Text(if (isLast) "Acción no permitida" else "Eliminar / Archivar Empresa") },
            text = {
                Text(
                    if (isLast) {
                        "No puedes eliminar ni archivar '${target.name}' porque es la única empresa activa."
                    } else {
                        "Si '${target.name}' tiene movimientos o catálogo registrado se archivará para preservar sus datos; de lo contrario se eliminará definitivamente. ¿Continuar?"
                    }
                )
            },
            confirmButton = {
                if (isLast) {
                    Button(onClick = { businessDeleteTarget = null }) { Text("Entendido") }
                } else {
                    Button(
                        onClick = {
                            vm.deleteOrArchiveBusiness(target)
                            businessDeleteTarget = null
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) { Text("Confirmar") }
                }
            },
            dismissButton = {
                if (!isLast) {
                    TextButton(onClick = { businessDeleteTarget = null }) { Text("Cancelar") }
                }
            }
        )
    }

    if (employeeEditorState.first) {
        val editing = employeeEditorState.second
        var code by remember(editing?.id) {
            mutableStateOf(editing?.code ?: (employees.size + 1).toString().padStart(2, '0'))
        }
        var empName by remember(editing?.id) { mutableStateOf(editing?.name.orEmpty()) }
        var role by remember(editing?.id) {
            mutableStateOf(editing?.let { EmployeeRole.fromRaw(it.role) } ?: EmployeeRole.CASHIER)
        }
        var pin by remember(editing?.id) { mutableStateOf(editing?.pin.orEmpty()) }
        var authorizingAdminPin by remember(editing?.id) { mutableStateOf("") }
        val needsAdminAuth = vm.requiresAdminAuthForEmployeeSave(editing?.id, role)

        ChemaModalDialog(
            onDismissRequest = { employeeEditorState = false to null },
            fillMaxHeight = false,
            maxHeight = 580.dp
        ) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text(
                    if (editing == null) "Nuevo Vendedor / Empleado" else "Editar Empleado",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { employeeEditorState = false to null }) {
                    Icon(Icons.Filled.Close, contentDescription = "Cerrar")
                }
            }
            Spacer(Modifier.height(8.dp))
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
            ) {
                OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Código") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = empName, onValueChange = { empName = it }, label = { Text("Nombre *") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EmployeeRole.entries.forEach { r ->
                        FilterChip(
                            selected = role == r,
                            onClick = { role = r },
                            label = { Text(r.label) },
                            modifier = Modifier.testTag("employee_role_chip_${r.name}")
                        )
                    }
                }
                OutlinedTextField(
                    value = pin,
                    onValueChange = { if (it.length <= 8) pin = it },
                    label = { Text("PIN de usuario (4+ dígitos) *") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (needsAdminAuth) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                            Text(
                                "Para crear o ascender un usuario a Administrador se requiere autorización con el PIN de un Administrador actual.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    OutlinedTextField(
                        value = authorizingAdminPin,
                        onValueChange = { if (it.length <= 8) authorizingAdminPin = it },
                        label = { Text("PIN de Administrador actual *") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("employee_promotion_admin_pin_input")
                    )
                }
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                TextButton(onClick = { employeeEditorState = false to null }) { Text("Cancelar") }
                Button(
                    onClick = {
                        val saved = vm.saveEmployee(
                            existingId = editing?.id,
                            code = code,
                            name = empName,
                            role = role,
                            pin = pin,
                            authorizingAdminPin = authorizingAdminPin
                        )
                        if (saved) employeeEditorState = false to null
                    },
                    modifier = Modifier.testTag("save_employee_button")
                ) { Text("Guardar") }
            }
        }
    }

    employeeDeleteTarget?.let { emp ->
        AlertDialog(
            onDismissRequest = { employeeDeleteTarget = null },
            title = { Text("Eliminar Empleado") },
            text = { Text("¿Deseas eliminar al usuario ${emp.code} - ${emp.name}?") },
            confirmButton = {
                Button(
                    onClick = {
                        vm.deleteEmployee(emp.id)
                        employeeDeleteTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Eliminar") }
            },
            dismissButton = {
                TextButton(onClick = { employeeDeleteTarget = null }) { Text("Cancelar") }
            }
        )
    }

    editBankState?.let { (isPm, oldName) ->
        var renamed by remember(oldName) { mutableStateOf(oldName) }
        AlertDialog(
            onDismissRequest = { editBankState = null },
            title = { Text(if (isPm) "Editar Banco Pago Móvil" else "Editar Banco POS") },
            text = {
                OutlinedTextField(
                    value = renamed,
                    onValueChange = { renamed = it },
                    label = { Text("Nombre del banco") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    vm.renameBank(isPagoMovil = isPm, oldName = oldName, newName = renamed)
                    editBankState = null
                }) { Text("Guardar") }
            },
            dismissButton = { TextButton(onClick = { editBankState = null }) { Text("Cancelar") } }
        )
    }

    if (showNewPeriodDialog && business != null) {
        NewOperationalPeriodDialog(
            currentLabel = effectivePeriodLabel(business),
            onDismiss = { showNewPeriodDialog = false },
            onConfirm = { label ->
                vm.startNewOperationalPeriod(label)
                showNewPeriodDialog = false
            }
        )
    }

    if (showResetDataDialog && business != null) {
        val biz = business!!
        ResetDataDoubleConfirmDialog(
            business = biz,
            bcvRate = prefs.bcvRate,
            isResetting = isResetting,
            isCloudSignedIn = !userEmail.isNullOrBlank(),
            txCount = transactions.size,
            invoiceCount = supplierInvoices.size,
            paymentCount = supplierPayments.size,
            expenseCount = expenses.size,
            closingCount = dailyClosings.size,
            adjustmentCount = stockAdjustments.size,
            productCount = products.size,
            comboCount = combos.size,
            customerCount = customers.size,
            onExportInventoryXlsx = {
                val file = ExcelHelper.exportInventoryXlsx(context, biz.name, prefs.bcvRate, products)
                ShareHelper.shareFile(context, file, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "Respaldo Inventario ${biz.name}")
            },
            onExportMovementsXlsx = {
                val file = ExcelHelper.exportMonthlyReportXlsx(context, biz.name, "Respaldo_Total", transactions)
                ShareHelper.shareFile(context, file, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "Respaldo Movimientos ${biz.name}")
            },
            onExportReportPdf = {
                val file = PdfGenerator.generateMonthlyReportPdf(context, biz, "Respaldo Histórico", transactions)
                ShareHelper.shareFile(context, file, "application/pdf", "Respaldo PDF ${biz.name}")
            },
            onDismiss = { if (!isResetting) showResetDataDialog = false },
            onConfirmReset = { scopeSel, pin ->
                vm.resetBusinessData(scopeSel, pin) { ok ->
                    if (ok) showResetDataDialog = false
                }
            }
        )
    }

    if (showEmailConnectDialog) {
        var emailInput by remember { mutableStateOf("") }
        var passwordInput by remember { mutableStateOf("") }
        var isRegister by remember { mutableStateOf(false) }
        var isBusy by remember { mutableStateOf(false) }
        var authErr by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { if (!isBusy) showEmailConnectDialog = false },
            title = { Text(if (isRegister) "Crear cuenta con Correo" else "Iniciar sesión con Correo") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !isRegister,
                            onClick = { isRegister = false; authErr = null },
                            label = { Text("Iniciar sesión") },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = isRegister,
                            onClick = { isRegister = true; authErr = null },
                            label = { Text("Registrarse") },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = emailInput,
                        onValueChange = { emailInput = it },
                        label = { Text("Correo electrónico") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = passwordInput,
                        onValueChange = { passwordInput = it },
                        label = { Text("Contraseña") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    authErr?.let { err ->
                        Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !isBusy,
                    onClick = {
                        isBusy = true
                        authErr = null
                        if (isRegister) {
                            GoogleAuthHelper.registerWithEmail(
                                email = emailInput,
                                password = passwordInput,
                                scope = scope,
                                onSuccess = {
                                    isBusy = false
                                    showEmailConnectDialog = false
                                    vm.notifyMessage("Cuenta conectada en tiempo real")
                                },
                                onError = { msg ->
                                    isBusy = false
                                    authErr = msg
                                }
                            )
                        } else {
                            GoogleAuthHelper.signInWithEmail(
                                email = emailInput,
                                password = passwordInput,
                                scope = scope,
                                onSuccess = {
                                    isBusy = false
                                    showEmailConnectDialog = false
                                    vm.notifyMessage("Sesión iniciada. Sincronizando...")
                                },
                                onError = { msg ->
                                    isBusy = false
                                    authErr = msg
                                }
                            )
                        }
                    }
                ) { Text(if (isRegister) "Crear y Conectar" else "Entrar") }
            },
            dismissButton = {
                TextButton(enabled = !isBusy, onClick = { showEmailConnectDialog = false }) { Text("Cancelar") }
            }
        )
    }
}

@Composable
private fun NewOperationalPeriodDialog(
    currentLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val suggested = remember {
        SimpleDateFormat("MMMM yyyy", Locale("es", "VE"))
            .format(Date())
            .replaceFirstChar { it.uppercase(Locale("es", "VE")) }
    }
    var label by remember { mutableStateOf(suggested) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.CalendarMonth, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text("Iniciar Nuevo Período / Mes") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Período actual: $currentLabel. Al confirmar el corte desde este momento:",
                    style = MaterialTheme.typography.bodySmall
                )
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("✓ Stock actual e inventario intactos", style = MaterialTheme.typography.bodySmall)
                        Text("✓ Catálogo de productos, clientes y proveedores intactos", style = MaterialTheme.typography.bodySmall)
                        Text("✓ Ventas, compras y gastos pasados conservados en el historial", style = MaterialTheme.typography.bodySmall)
                        Text("✓ Reportes, Ventas y Compras mostrarán este nuevo período por defecto", style = MaterialTheme.typography.bodySmall)
                    }
                }
                OutlinedTextField(
                    value = label,
                    onValueChange = { if (it.length <= 80) label = it },
                    label = { Text("Nombre del nuevo período") },
                    placeholder = { Text(suggested) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("new_period_label_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(label) },
                modifier = Modifier.testTag("confirm_new_period_button")
            ) { Text("Iniciar Período") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}

@Composable
private fun ResetDataDoubleConfirmDialog(
    business: BusinessProfileEntity,
    bcvRate: Double,
    isResetting: Boolean,
    isCloudSignedIn: Boolean,
    txCount: Int,
    invoiceCount: Int,
    paymentCount: Int,
    expenseCount: Int,
    closingCount: Int,
    adjustmentCount: Int,
    productCount: Int,
    comboCount: Int,
    customerCount: Int,
    onExportInventoryXlsx: () -> Unit,
    onExportMovementsXlsx: () -> Unit,
    onExportReportPdf: () -> Unit,
    onDismiss: () -> Unit,
    onConfirmReset: (ResetScope, String) -> Unit
) {
    var step by remember { mutableIntStateOf(1) }
    var selectedScope by remember { mutableStateOf(ResetScope.TRANSACTIONS_ONLY) }
    var confirmWord by remember { mutableStateOf("") }
    var adminPin by remember { mutableStateOf("") }

    ChemaModalDialog(
        onDismissRequest = { if (!isResetting) onDismiss() },
        fillMaxHeight = false,
        maxHeight = 660.dp
    ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.WarningAmber, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        Text(
                            if (step == 1) "Paso 1/2: Alcance del Reinicio" else "Paso 2/2: Confirmación Irreversible",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    IconButton(enabled = !isResetting, onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Cerrar")
                    }
                }

                Spacer(Modifier.height(8.dp))

                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "ADVERTENCIA: Esta acción es IRREVERSIBLE. Los registros eliminados de '${business.name}' se borrarán ${if (isCloudSignedIn) "de este dispositivo y de Firebase en la nube" else "de este dispositivo"} y no podrán recuperarse.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(10.dp)
                        )
                    }

                    if (step == 1) {
                        Text("Elige qué deseas reiniciar:", style = MaterialTheme.typography.labelLarge)

                        Surface(
                            color = if (selectedScope == ResetScope.TRANSACTIONS_ONLY) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().clickable { selectedScope = ResetScope.TRANSACTIONS_ONLY }
                        ) {
                            Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                RadioButton(selected = selectedScope == ResetScope.TRANSACTIONS_ONLY, onClick = { selectedScope = ResetScope.TRANSACTIONS_ONLY })
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("Limpiar solo movimientos transaccionales", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    Text(
                                        "Elimina ventas ($txCount), compras ($invoiceCount), pagos ($paymentCount), gastos ($expenseCount), cierres ($closingCount), ajustes ($adjustmentCount), lleva deudas de clientes a $0.00 y reinicia el correlativo a #1. Mantiene catálogo/stock ($productCount prod.), combos y clientes.",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }

                        Surface(
                            color = if (selectedScope == ResetScope.FULL_RESET) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().clickable { selectedScope = ResetScope.FULL_RESET }
                        ) {
                            Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                RadioButton(selected = selectedScope == ResetScope.FULL_RESET, onClick = { selectedScope = ResetScope.FULL_RESET })
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("Reinicio completo (empezar desde cero)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    Text(
                                        "Elimina todos los movimientos Y ADEMÁS borra productos ($productCount), combos ($comboCount) y clientes ($customerCount). Conserva únicamente la configuración del comercio, bancos, vendedores y tasa BCV (${bcvRate}).",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }

                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Respaldar antes de borrar (recomendado):", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                    OutlinedButton(onClick = onExportInventoryXlsx, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp), modifier = Modifier.weight(1f)) {
                                        Text("Inv. XLSX", fontSize = 11.sp)
                                    }
                                    OutlinedButton(onClick = onExportMovementsXlsx, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp), modifier = Modifier.weight(1f)) {
                                        Text("Mov. XLSX", fontSize = 11.sp)
                                    }
                                    OutlinedButton(onClick = onExportReportPdf, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp), modifier = Modifier.weight(1f)) {
                                        Text("Rep. PDF", fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    } else {
                        Text(
                            if (selectedScope == ResetScope.TRANSACTIONS_ONLY) {
                                "Vas a eliminar permanentemente: $txCount venta(s)/devolución(es), $invoiceCount compra(s), $paymentCount pago(s), $expenseCount gasto(s), $closingCount cierre(s) y $adjustmentCount ajuste(s). Se conservará el inventario actual."
                            } else {
                                "Vas a realizar un REINICIO COMPLETO eliminando movimientos, $productCount producto(s), $comboCount combo(s) y $customerCount cliente(s) de '${business.name}'."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )

                        OutlinedTextField(
                            value = confirmWord,
                            onValueChange = { confirmWord = it },
                            label = { Text("Escribe REINICIAR para confirmar *") },
                            placeholder = { Text("REINICIAR") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("reset_confirm_word_input")
                        )

                        OutlinedTextField(
                            value = adminPin,
                            onValueChange = { if (it.length <= 8) adminPin = it },
                            label = { Text("PIN de Administrador *") },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("reset_admin_pin_input")
                        )
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (step == 1) {
                        TextButton(onClick = onDismiss) { Text("Cancelar") }
                        Button(
                            onClick = { step = 2 },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.testTag("reset_step1_next_button")
                        ) { Text("Continuar al Paso 2") }
                    } else {
                        TextButton(enabled = !isResetting, onClick = { step = 1 }) { Text("Atrás") }
                        Button(
                            enabled = !isResetting &&
                                confirmWord.trim().equals("REINICIAR", ignoreCase = true) &&
                                adminPin.length >= 4,
                            onClick = { onConfirmReset(selectedScope, adminPin) },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.testTag("confirm_final_reset_button")
                        ) {
                            if (isResetting) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onError)
                                Spacer(Modifier.width(6.dp))
                                Text("Limpiando...")
                            } else {
                                Text("Ejecutar Reinicio Definitivo")
                            }
                        }
                    }
                }
    }
}

@Composable
private fun BankManagerCard(
    title: String,
    subtitle: String,
    banks: List<String>,
    newBankInput: String,
    onNewBankChange: (String) -> Unit,
    onAdd: () -> Unit,
    onEdit: (String) -> Unit,
    onDelete: (String) -> Unit
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = newBankInput,
                    onValueChange = onNewBankChange,
                    label = { Text("Agregar banco...") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(onClick = onAdd) {
                    Icon(Icons.Filled.Add, contentDescription = "Agregar banco")
                }
            }
            banks.forEach { bank ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(bank, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        Row {
                            IconButton(onClick = { onEdit(bank) }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Outlined.Edit, contentDescription = "Editar $bank", modifier = Modifier.size(18.dp))
                            }
                            IconButton(onClick = { onDelete(bank) }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Outlined.Delete, contentDescription = "Eliminar $bank", tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}
