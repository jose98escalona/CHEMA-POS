package com.example

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ManageSearch
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.local.ChemaPrefsState
import com.example.data.local.PreferencesStore
import com.example.data.model.PayableCategory
import com.example.data.model.PayableRecurrence
import com.example.data.remote.GoogleAuthHelper
import com.example.ui.components.BcvEditDialog
import com.example.ui.components.ChemaSafeScreenBounds
import com.example.ui.components.ChemaTopHeader
import com.example.ui.components.LocalChemaSafeScreenBounds
import com.example.ui.components.fmtUsd
import com.example.ui.screens.*
import com.example.ui.theme.ChemaTheme
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.viewmodel.ChemaViewModel
import com.example.util.PayableReminderHelper
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable object PosRoute
@Serializable object InventoryRoute
@Serializable object CreditsRoute
@Serializable object ClosingRoute
@Serializable object ReportsRoute
@Serializable object SalesSearchRoute
@Serializable object SettingsRoute

private data class ChemaTabItem<T : Any>(
    val route: T,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val CHEMA_TABS = listOf(
    ChemaTabItem(
        route = PosRoute,
        label = "Caja",
        selectedIcon = Icons.Filled.PointOfSale,
        unselectedIcon = Icons.Outlined.PointOfSale,
        testTag = "nav_tab_caja"
    ),
    ChemaTabItem(
        route = InventoryRoute,
        label = "Inventario",
        selectedIcon = Icons.Filled.Inventory2,
        unselectedIcon = Icons.Outlined.Inventory2,
        testTag = "nav_tab_inventario"
    ),
    ChemaTabItem(
        route = CreditsRoute,
        label = "Créditos",
        selectedIcon = Icons.Filled.CreditScore,
        unselectedIcon = Icons.Outlined.CreditScore,
        testTag = "nav_tab_creditos"
    ),
    ChemaTabItem(
        route = ClosingRoute,
        label = "Cierre",
        selectedIcon = Icons.AutoMirrored.Filled.ReceiptLong,
        unselectedIcon = Icons.AutoMirrored.Outlined.ReceiptLong,
        testTag = "nav_tab_cierre"
    ),
    ChemaTabItem(
        route = ReportsRoute,
        label = "Reportes",
        selectedIcon = Icons.Filled.BarChart,
        unselectedIcon = Icons.Outlined.BarChart,
        testTag = "nav_tab_reportes"
    )
)

class MainActivity : ComponentActivity() {
    private val openPayablesFromIntent = MutableStateFlow(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        checkPayableIntent(intent)
        setContent {
            val pendingOpenPayables by openPayablesFromIntent.collectAsStateWithLifecycle()
            ChemaRoot(
                pendingOpenPayables = pendingOpenPayables,
                onConsumeOpenPayables = { openPayablesFromIntent.value = false }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        checkPayableIntent(intent)
    }

    private fun checkPayableIntent(intent: Intent?) {
        if (intent?.getStringExtra(PayableReminderHelper.EXTRA_OPEN_SECTION) == PayableReminderHelper.SECTION_PAYABLES) {
            openPayablesFromIntent.value = true
            intent.removeExtra(PayableReminderHelper.EXTRA_OPEN_SECTION)
        }
    }
}

@Composable
private fun ChemaRoot(
    pendingOpenPayables: Boolean = false,
    onConsumeOpenPayables: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefsStore = remember { PreferencesStore(context.applicationContext) }
    val prefs by prefsStore.prefsFlow.collectAsStateWithLifecycle(initialValue = ChemaPrefsState())
    val credentialManager = remember { CredentialManager.create(context) }

    var currentUser by remember { mutableStateOf<FirebaseUser?>(Firebase.auth.currentUser) }
    var checkingAutoSignIn by remember { mutableStateOf(Firebase.auth.currentUser == null) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    LaunchedEffect(currentUser?.uid) {
        if (currentUser != null && prefs.localOfflineMode) {
            prefsStore.setLocalOfflineMode(false)
        }
    }

    LaunchedEffect(prefs.localOfflineMode) {
        if (Firebase.auth.currentUser == null && !prefs.localOfflineMode) {
            GoogleAuthHelper.attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                onAuthSuccess = {
                    currentUser = Firebase.auth.currentUser
                    checkingAutoSignIn = false
                },
                onUnauthenticated = {
                    checkingAutoSignIn = false
                },
                scope = scope
            )
        } else {
            checkingAutoSignIn = false
        }
    }

    val useDarkTheme = prefs.darkTheme ?: isSystemInDarkTheme()

    ChemaTheme(darkTheme = useDarkTheme) {
        val activitySafePadding = WindowInsets.safeDrawing.asPaddingValues()
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            CompositionLocalProvider(
                LocalChemaSafeScreenBounds provides ChemaSafeScreenBounds(
                    fullHeight = maxHeight,
                    safePadding = activitySafePadding
                )
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
            if (checkingAutoSignIn && currentUser == null && !prefs.localOfflineMode) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else if (currentUser == null && !prefs.localOfflineMode) {
                AuthScreen(
                    onAuthSuccess = {
                        scope.launch { prefsStore.setLocalOfflineMode(false) }
                        currentUser = Firebase.auth.currentUser
                    },
                    onContinueOffline = {
                        scope.launch { prefsStore.setLocalOfflineMode(true) }
                    }
                )
            } else {
                val accountKey = currentUser?.uid ?: "local"
                key(accountKey) {
                    val vm: ChemaViewModel = viewModel(
                        key = "chema_vm_$accountKey",
                        factory = ChemaViewModel.Factory(context, currentUser?.uid)
                    )
                    ChemaAppShell(
                        vm = vm,
                        userEmail = currentUser?.email,
                        pendingOpenPayables = pendingOpenPayables,
                        onConsumeOpenPayables = onConsumeOpenPayables,
                        onRequestSignIn = {
                            GoogleAuthHelper.onGoogleSignInClicked(
                                context = context,
                                credentialManager = credentialManager,
                                onAuthSuccess = {
                                    scope.launch { prefsStore.setLocalOfflineMode(false) }
                                    currentUser = Firebase.auth.currentUser
                                },
                                onAuthError = { msg -> vm.notifyMessage(msg) },
                                scope = scope
                            )
                        },
                        onSignedOut = {
                            scope.launch { prefsStore.setLocalOfflineMode(false) }
                            currentUser = null
                        }
                    )
                }
            }
        }
            }
        }
    }
}

@Composable
private fun ChemaAppShell(
    vm: ChemaViewModel,
    userEmail: String?,
    pendingOpenPayables: Boolean,
    onConsumeOpenPayables: () -> Unit,
    onRequestSignIn: () -> Unit,
    onSignedOut: () -> Unit
) {
    val context = LocalContext.current
    val isBusinessesLoaded by vm.isBusinessesLoaded.collectAsStateWithLifecycle()
    val businesses by vm.businesses.collectAsStateWithLifecycle()
    val activeBusiness by vm.activeBusiness.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val isOnline by vm.isOnline.collectAsStateWithLifecycle()
    val isBcvSyncing by vm.isBcvSyncing.collectAsStateWithLifecycle()
    val payableAlertSummary by vm.payableAlertSummary.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(vm) {
        vm.toastEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
        }
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            vm.evaluateAndPostPayableNotification()
        }
    }

    LaunchedEffect(businesses.isNotEmpty(), payableAlertSummary) {
        if (businesses.isNotEmpty()) {
            PayableReminderHelper.ensureChannel(context)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !PayableReminderHelper.hasNotificationPermission(context) &&
                payableAlertSummary.hasAlerts
            ) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                vm.evaluateAndPostPayableNotification()
            }
        }
    }

    if (!isBusinessesLoaded) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    if (businesses.isEmpty()) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            contentWindowInsets = WindowInsets(0, 0, 0, 0)
        ) { innerPadding ->
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                BusinessOnboardingScreen(
                    onCreateBusiness = { name, rif, type, phone, address, logoUri ->
                        vm.createBusiness(name, rif, type, phone, address, logoUri)
                    }
                )
            }
        }
        return
    }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val isSettingsRoute = currentDestination?.hasRoute<SettingsRoute>() == true

    var showBcvDialog by remember { mutableStateOf(false) }
    var hasShownPayableAlert by remember { mutableStateOf(false) }
    var showPayableAlertDialog by remember { mutableStateOf(false) }

    fun navigateToTab(route: Any) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    LaunchedEffect(pendingOpenPayables) {
        if (pendingOpenPayables) {
            vm.requestOpenPayablesTab()
            navigateToTab(InventoryRoute)
            onConsumeOpenPayables()
        }
    }

    LaunchedEffect(payableAlertSummary.hasAlerts, activeBusiness?.id) {
        if (payableAlertSummary.hasAlerts && !hasShownPayableAlert) {
            hasShownPayableAlert = true
            showPayableAlertDialog = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                if (!isSettingsRoute) {
                    ChemaTopHeader(
                        business = activeBusiness,
                        prefs = prefs,
                        isOnline = isOnline,
                        isBcvSyncing = isBcvSyncing,
                        onEditBcvClick = { showBcvDialog = true },
                        onSyncBcvClick = { vm.syncBcvNow() },
                        onOpenSalesSearchClick = { navigateToTab(SalesSearchRoute) },
                        onOpenSettingsClick = {
                            navController.navigate(SettingsRoute) {
                                launchSingleTop = true
                            }
                        }
                    )
                }
            },
            bottomBar = {
                if (!isSettingsRoute && !useRail) {
                    NavigationBar {
                        CHEMA_TABS.forEach { tab ->
                            val selected = currentDestination?.hierarchy?.any {
                                it.hasRoute(tab.route::class)
                            } == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateToTab(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = {
                                    Text(
                                        text = tab.label,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (!isSettingsRoute && useRail) {
                    NavigationRail {
                        Spacer(Modifier.height(8.dp))
                        CHEMA_TABS.forEach { tab ->
                            val selected = currentDestination?.hierarchy?.any {
                                it.hasRoute(tab.route::class)
                            } == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateToTab(tab.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label, maxLines = 1) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                        val salesSelected = currentDestination?.hierarchy?.any {
                            it.hasRoute(SalesSearchRoute::class)
                        } == true
                        NavigationRailItem(
                            selected = salesSelected,
                            onClick = { navigateToTab(SalesSearchRoute) },
                            icon = { Icon(Icons.AutoMirrored.Filled.ManageSearch, contentDescription = "Ventas") },
                            label = { Text("Ventas", maxLines = 1) },
                            modifier = Modifier.testTag("nav_rail_ventas")
                        )
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = PosRoute,
                    modifier = Modifier.weight(1f).fillMaxHeight()
                ) {
                    composable<PosRoute> {
                        PosScreen(
                            vm = vm,
                            onOpenSalesSearch = { navigateToTab(SalesSearchRoute) },
                            onOpenSettings = {
                                navController.navigate(SettingsRoute) { launchSingleTop = true }
                            }
                        )
                    }
                    composable<InventoryRoute> {
                        InventoryScreen(vm = vm)
                    }
                    composable<CreditsRoute> {
                        CreditsScreen(
                            vm = vm,
                            onNavigateToPosCollect = { customer, targetInvoiceId ->
                                vm.loadCustomerForCreditCollection(customer, targetInvoiceId)
                                navigateToTab(PosRoute)
                            }
                        )
                    }
                    composable<ClosingRoute> {
                        ClosingAndExpensesScreen(
                            vm = vm,
                            onOpenSettings = {
                                navController.navigate(SettingsRoute) { launchSingleTop = true }
                            }
                        )
                    }
                    composable<ReportsRoute> {
                        ReportsScreen(vm = vm)
                    }
                    composable<SalesSearchRoute> {
                        SalesSearchScreen(vm = vm)
                    }
                    composable<SettingsRoute> {
                        SettingsScreen(
                            vm = vm,
                            userEmail = userEmail,
                            onRequestSignIn = onRequestSignIn,
                            onSignedOut = onSignedOut,
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
            }
        }
    }

    if (showBcvDialog) {
        BcvEditDialog(
            currentRate = prefs.bcvRate,
            onDismiss = { showBcvDialog = false },
            onConfirm = { newRate -> vm.setManualBcvRate(newRate) }
        )
    }

    if (showPayableAlertDialog && payableAlertSummary.hasAlerts) {
        AlertDialog(
            onDismissRequest = { showPayableAlertDialog = false },
            icon = {
                Icon(
                    Icons.Filled.NotificationsActive,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = { Text("Recordatorio de Cuentas por Pagar") },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = buildString {
                            if (payableAlertSummary.overdueItems.isNotEmpty()) {
                                append("Tienes ${payableAlertSummary.overdueItems.size} cuenta(s) VENCIDA(S). ")
                            }
                            if (payableAlertSummary.dueSoonItems.isNotEmpty()) {
                                append("Tienes ${payableAlertSummary.dueSoonItems.size} cuenta(s) próxima(s) a vencer.")
                            }
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            payableAlertSummary.allAlertItems.take(6).forEach { alert ->
                                val status = when {
                                    alert.daysUntilDue < 0L -> "Vencida hace ${-alert.daysUntilDue}d"
                                    alert.daysUntilDue == 0L -> "Vence HOY"
                                    else -> "Vence en ${alert.daysUntilDue}d"
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val catLbl = PayableCategory.fromRaw(alert.invoice.payableCategory).label
                                    val rec = PayableRecurrence.fromRaw(alert.invoice.recurrence)
                                    val recTag = if (rec != PayableRecurrence.ONE_TIME) " • ${rec.label}" else ""
                                    Text(
                                        "[$catLbl$recTag] ${alert.invoice.supplierName} (#${alert.invoice.invoiceNumber})",
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        "$status • ${fmtUsd(alert.remainingUsd)}",
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (alert.isOverdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            if (payableAlertSummary.allAlertItems.size > 6) {
                                Text(
                                    "+${payableAlertSummary.allAlertItems.size - 6} cuenta(s) adicional(es)",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                    Text(
                        "Total en alerta: ${fmtUsd(payableAlertSummary.totalAlertUsd)}",
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showPayableAlertDialog = false
                        vm.requestOpenPayablesTab()
                        navigateToTab(InventoryRoute)
                    },
                    modifier = Modifier.testTag("payable_alert_view_button")
                ) {
                    Text("Ver Cuentas por Pagar")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPayableAlertDialog = false }) {
                    Text("Recordar después")
                }
            }
        )
    }
}
