package com.example.ui.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.ChemaDatabase
import com.example.data.local.ChemaPrefsState
import com.example.data.local.PreferencesStore
import com.example.data.model.*
import com.example.data.remote.FirestoreSyncRepository
import com.example.data.repository.ChemaRepository
import com.example.data.service.BcvService
import com.example.util.ImportedProductPreview
import com.example.util.PayableAlertSummary
import com.example.util.PayableReminderHelper
import com.example.util.ShareHelper
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToLong

enum class DebtPriorityChoice { PRIOR_DEBT_FIRST, NEW_PRODUCTS_FIRST }
enum class ShortfallChoice { LEAVE_AS_CREDIT, FORGIVE_DEBT }

data class PosDialogPrompt(
    val needsDisambiguation: Boolean = false,
    val needsShortfallChoice: Boolean = false,
    val shortfallUsd: Double = 0.0
)

data class PosCartState(
    val items: List<CartLineItem> = emptyList(),
    val debtLines: List<DebtCollectionLine> = emptyList(),
    val manualCreditEntries: List<ManualCreditCartEntry> = emptyList(),
    val targetCreditTxIds: List<String> = emptyList(),
    val manualDebtUsd: Double = 0.0,
    val selectedCustomer: CustomerEntity? = null,
    val loadedDebtUsd: Double = 0.0,
    val deliveryEnabled: Boolean = false,
    val deliveryAddress: String = "",
    val deliveryFeeInput: String = "",
    val deliveryCurrency: String = "USD",
    val advanceBsInput: String = "",
    val payments: List<PaymentSplit> = emptyList(),
    val changes: List<ChangeSplit> = emptyList(),
    val discountUsd: Double = 0.0,
    val discountReason: String = "",
    val discountAuthorizedById: String = "",
    val discountAuthorizedByName: String = "",
    val discountAuthorizedByRole: String = "",
    val notes: String = "",
    val customDateKey: String? = null
)

class ChemaViewModel(
    private val appContext: Context,
    private val repo: ChemaRepository,
    private val prefsStore: PreferencesStore,
    private val bcvService: BcvService,
    private val initialUserId: String?
) : ViewModel() {

    private var activeUid: String? = initialUserId
    private val dateKeyFmt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())

    val prefs: StateFlow<ChemaPrefsState> = prefsStore.prefsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), ChemaPrefsState())

    val isOnline: StateFlow<Boolean> = bcvService.isOnline
    val isBcvSyncing: StateFlow<Boolean> = bcvService.isSyncing

    val businesses: StateFlow<List<BusinessProfileEntity>> = repo.observeBusinesses()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val isBusinessesLoaded: StateFlow<Boolean> = repo.observeBusinesses()
        .map { true }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val activeBusiness: StateFlow<BusinessProfileEntity?> = combine(businesses, prefs) { list, p ->
        list.firstOrNull { it.id == p.activeBusinessId && it.active }
            ?: list.firstOrNull { it.active }
            ?: list.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    private val activeBizId: Flow<String> = activeBusiness.map { it?.id.orEmpty() }.distinctUntilChanged()

    @OptIn(ExperimentalCoroutinesApi::class)
    val employees: StateFlow<List<EmployeeEntity>> = activeBizId.flatMapLatest { bizId ->
        if (bizId.isBlank()) flowOf(emptyList()) else repo.observeEmployees(bizId)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val activeEmployee: StateFlow<EmployeeEntity?> = combine(employees, prefs) { list, p ->
        list.firstOrNull { it.id == p.activeEmployeeId && it.active }
            ?: list.firstOrNull { it.active }
            ?: list.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val products: StateFlow<List<ProductEntity>> = activeBizId.flatMapLatest { bizId ->
        if (bizId.isBlank()) flowOf(emptyList()) else repo.observeProducts(bizId)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val combos: StateFlow<List<ComboEntity>> = activeBizId.flatMapLatest { bizId ->
        if (bizId.isBlank()) flowOf(emptyList()) else repo.observeCombos(bizId)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val customers: StateFlow<List<CustomerEntity>> = activeBizId.flatMapLatest { bizId ->
        if (bizId.isBlank()) flowOf(emptyList()) else repo.observeCustomers(bizId)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val transactions: StateFlow<List<PosTransactionEntity>> = activeBizId.flatMapLatest { bizId ->
        if (bizId.isBlank()) flowOf(emptyList()) else repo.observeTransactions(bizId)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val supplierInvoices: StateFlow<List<SupplierInvoiceEntity>> = activeBizId.flatMapLatest { bizId ->
        if (bizId.isBlank()) flowOf(emptyList()) else repo.observeSupplierInvoices(bizId)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val supplierPayments: StateFlow<List<SupplierPaymentEntity>> = activeBizId.flatMapLatest { bizId ->
        if (bizId.isBlank()) flowOf(emptyList()) else repo.observeSupplierPayments(bizId)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val expenses: StateFlow<List<ExpenseEntity>> = activeBizId.flatMapLatest { bizId ->
        if (bizId.isBlank()) flowOf(emptyList()) else repo.observeExpenses(bizId)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val dailyClosings: StateFlow<List<DailyClosingEntity>> = activeBizId.flatMapLatest { bizId ->
        if (bizId.isBlank()) flowOf(emptyList()) else repo.observeDailyClosings(bizId)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val heldInvoices: StateFlow<List<HeldInvoiceEntity>> = activeBizId.flatMapLatest { bizId ->
        if (bizId.isBlank()) flowOf(emptyList()) else repo.observeHeldInvoices(bizId)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val stockAdjustments: StateFlow<List<StockAdjustmentEntity>> = activeBizId.flatMapLatest { bizId ->
        if (bizId.isBlank()) flowOf(emptyList()) else repo.observeStockAdjustments(bizId)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val suppliers: StateFlow<List<SupplierEntity>> = activeBizId.flatMapLatest { bizId ->
        if (bizId.isBlank()) flowOf(emptyList()) else repo.observeSuppliers(bizId)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val payableAlertSummary: StateFlow<PayableAlertSummary> = combine(supplierInvoices, activeBusiness) { invList, biz ->
        val alertDays = biz?.dueAlertDays ?: 2L
        PayableReminderHelper.evaluatePayables(invList, alertDays, ::effectiveInvoiceRemaining)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), PayableAlertSummary())

    private val _inventoryInitialTab = MutableStateFlow<Int?>(null)
    val inventoryInitialTab: StateFlow<Int?> = _inventoryInitialTab.asStateFlow()

    private val _isResettingData = MutableStateFlow(false)
    val isResettingData: StateFlow<Boolean> = _isResettingData.asStateFlow()

    private val _isProcessingOperation = MutableStateFlow(false)
    val isProcessingOperation: StateFlow<Boolean> = _isProcessingOperation.asStateFlow()

    private val _cart = MutableStateFlow(PosCartState())
    val cart: StateFlow<PosCartState> = _cart.asStateFlow()

    private val _posPrompt = MutableStateFlow<PosDialogPrompt?>(null)
    val posPrompt: StateFlow<PosDialogPrompt?> = _posPrompt.asStateFlow()

    private val _lastCompletedTx = MutableStateFlow<PosTransactionEntity?>(null)
    val lastCompletedTx: StateFlow<PosTransactionEntity?> = _lastCompletedTx.asStateFlow()

    private val _lastCompletedSupplierPayment = MutableStateFlow<SupplierPaymentEntity?>(null)
    val lastCompletedSupplierPayment: StateFlow<SupplierPaymentEntity?> = _lastCompletedSupplierPayment.asStateFlow()

    private val _toastEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val toastEvents: SharedFlow<String> = _toastEvents.asSharedFlow()

    private val _closingPhotoDrafts = MutableStateFlow<Map<String, List<String>>>(emptyMap())
    val closingPhotoDrafts: StateFlow<Map<String, List<String>>> = _closingPhotoDrafts.asStateFlow()

    init {
        if (!initialUserId.isNullOrBlank()) {
            repo.startCloudSync(viewModelScope, initialUserId)
        }
        bcvService.startAutoSync(viewModelScope) { newRate ->
            _toastEvents.tryEmit("Tasa BCV actualizada automáticamente: ${BcvService.formatRate(newRate)} Bs/$")
        }
    }

    override fun onCleared() {
        super.onCleared()
        repo.stopCloudSync()
        bcvService.stop()
    }

    fun setLocalOfflineMode(enabled: Boolean) {
        viewModelScope.launch { prefsStore.setLocalOfflineMode(enabled) }
    }

    fun setDarkTheme(dark: Boolean?) {
        viewModelScope.launch { prefsStore.setDarkTheme(dark) }
    }

    fun notifyMessage(msg: String) {
        _toastEvents.tryEmit(msg)
    }

    fun requestOpenPayablesTab() {
        _inventoryInitialTab.value = 3
    }

    fun consumeInventoryInitialTab() {
        _inventoryInitialTab.value = null
    }

    fun evaluateAndPostPayableNotification() {
        val summary = payableAlertSummary.value
        if (!summary.hasAlerts) return
        val todayKey = dateKeyFmt.format(Date())
        val lastKey = prefs.value.lastPayableReminderDateKey
        if (lastKey == todayKey) return
        val posted = PayableReminderHelper.postDailyReminderIfNeeded(
            context = appContext,
            summary = summary,
            todayKey = todayKey,
            lastNotifiedDateKey = lastKey
        )
        if (posted) {
            viewModelScope.launch {
                prefsStore.setLastPayableReminderDateKey(todayKey)
            }
        }
    }

    // --- BCV Rate ---
    fun syncBcvNow() {
        viewModelScope.launch {
            val res = bcvService.syncBcvRate(force = true)
            if (res != null) _toastEvents.tryEmit(res.message)
        }
    }

    fun setManualBcvRate(rate: Double) {
        viewModelScope.launch {
            if (bcvService.setManualRate(rate)) {
                _toastEvents.tryEmit("Tasa Manual fijada en ${BcvService.formatRate(rate)} Bs/$")
            } else {
                _toastEvents.tryEmit("Ingresa una tasa BCV válida mayor a cero")
            }
        }
    }

    // --- Business & Onboarding ---
    fun createBusiness(
        name: String,
        rif: String,
        businessType: String,
        phone: String,
        address: String,
        logoUri: Uri?
    ) {
        if (name.isBlank() || rif.isBlank()) {
            _toastEvents.tryEmit("Nombre y RIF son obligatorios")
            return
        }
        viewModelScope.launch {
            val bizId = newChemaId("biz")
            val logoBase64 = logoUri?.let { ShareHelper.compressLogoBase64(appContext, it) }
            val biz = BusinessProfileEntity(
                id = bizId,
                name = name.trim(),
                rif = rif.trim().uppercase(Locale.getDefault()),
                businessType = businessType.trim().ifBlank { "Otro" },
                phone = phone.trim(),
                address = address.trim(),
                logoBase64 = logoBase64
            )
            repo.saveBusiness(biz, activeUid)
            val admin = EmployeeEntity(
                id = newChemaId("emp"),
                businessId = bizId,
                code = "01",
                name = "Administrador",
                role = EmployeeRole.ADMIN.name,
                pin = "1234",
                active = true
            )
            repo.saveEmployee(admin, activeUid)
            prefsStore.setActiveBusinessId(bizId)
            prefsStore.setActiveEmployeeId(admin.id)
            _toastEvents.tryEmit("Comercio ${biz.name} configurado (PIN Admin inicial: 1234)")
        }
    }

    fun updateBusinessSettings(
        name: String,
        rif: String,
        businessType: String,
        phone: String,
        address: String,
        posBanks: List<String>,
        pagoMovilBanks: List<String>,
        dueAlertDays: Long,
        nextControlNumber: Long? = null,
        logoUri: Uri?
    ) {
        val biz = activeBusiness.value ?: return
        viewModelScope.launch {
            val newLogo = logoUri?.let { ShareHelper.compressLogoBase64(appContext, it) } ?: biz.logoBase64
            repo.saveBusiness(
                biz.copy(
                    name = name.trim().ifBlank { biz.name },
                    rif = rif.trim().ifBlank { biz.rif },
                    businessType = businessType,
                    phone = phone.trim(),
                    address = address.trim(),
                    posBanks = posBanks.map { it.trim() }.filter { it.isNotBlank() }.distinct().ifEmpty { listOf("BBVA Provincial") },
                    pagoMovilBanks = pagoMovilBanks.map { it.trim() }.filter { it.isNotBlank() }.distinct().ifEmpty { listOf("Banco de Venezuela") },
                    dueAlertDays = dueAlertDays.coerceIn(0L, 30L),
                    nextControlNumber = (nextControlNumber ?: biz.nextControlNumber).coerceAtLeast(1L),
                    logoBase64 = newLogo
                ),
                activeUid
            )
            _toastEvents.tryEmit("Ajustes de empresa guardados")
        }
    }

    fun setNextControlNumber(nextNum: Long) {
        val biz = activeBusiness.value ?: return
        if (nextNum < 1L) {
            _toastEvents.tryEmit("El correlativo debe ser mayor o igual a 1")
            return
        }
        viewModelScope.launch {
            repo.saveBusiness(biz.copy(nextControlNumber = nextNum), activeUid)
            _toastEvents.tryEmit("Próximo correlativo fijado en #$nextNum")
        }
    }

    fun startNewOperationalPeriod(label: String) {
        val biz = activeBusiness.value ?: return
        val now = System.currentTimeMillis()
        val defaultLabel = SimpleDateFormat("MMMM yyyy", Locale("es", "VE"))
            .format(Date(now))
            .replaceFirstChar { it.uppercase(Locale("es", "VE")) }
        val cleanLabel = label.trim().ifBlank { defaultLabel }.take(80)
        viewModelScope.launch {
            repo.saveBusiness(
                biz.copy(
                    activePeriodStartMillis = now,
                    activePeriodLabel = cleanLabel
                ),
                activeUid
            )
            _toastEvents.tryEmit("Nuevo período operativo iniciado: $cleanLabel")
        }
    }

    fun resetPeriodToCalendarMonth() {
        val biz = activeBusiness.value ?: return
        viewModelScope.launch {
            repo.saveBusiness(
                biz.copy(
                    activePeriodStartMillis = currentCalendarMonthStartMillis(),
                    activePeriodLabel = ""
                ),
                activeUid
            )
            _toastEvents.tryEmit("Período operativo sincronizado con el mes calendario actual")
        }
    }

    fun resetBusinessData(
        scope: ResetScope,
        adminPin: String,
        onResult: (Boolean) -> Unit
    ) {
        if (!verifyAdminPin(adminPin)) {
            _toastEvents.tryEmit("Clave de administrador incorrecta")
            onResult(false)
            return
        }
        val biz = activeBusiness.value ?: run {
            onResult(false)
            return
        }
        if (_isResettingData.value) {
            onResult(false)
            return
        }
        viewModelScope.launch {
            _isResettingData.value = true
            try {
                val res = repo.resetBusinessData(biz, scope, activeUid)
                res.onSuccess {
                    _cart.value = PosCartState()
                    _closingPhotoDrafts.value = emptyMap()
                    _lastCompletedTx.value = null
                    _lastCompletedSupplierPayment.value = null
                    val msg = if (scope == ResetScope.TRANSACTIONS_ONLY) {
                        "Movimientos limpiados y correlativo en #1. Inventario, proveedores y clientes conservados."
                    } else {
                        "Sistema reiniciado desde cero y correlativo en #1."
                    }
                    _toastEvents.tryEmit(msg)
                    onResult(true)
                }.onFailure { err ->
                    _toastEvents.tryEmit(
                        err.localizedMessage
                            ?: "No se pudo completar el reinicio (verifica tu conexión para limpiar la nube)"
                    )
                    onResult(false)
                }
            } finally {
                _isResettingData.value = false
            }
        }
    }

    fun addBank(isPagoMovil: Boolean, name: String) {
        val biz = activeBusiness.value ?: return
        val clean = name.trim()
        if (clean.isBlank()) {
            _toastEvents.tryEmit("Escribe el nombre del banco")
            return
        }
        val current = if (isPagoMovil) biz.pagoMovilBanks else biz.posBanks
        if (current.any { it.equals(clean, ignoreCase = true) }) {
            _toastEvents.tryEmit("Ese banco ya está en la lista")
            return
        }
        val updated = current + clean
        viewModelScope.launch {
            repo.saveBusiness(
                if (isPagoMovil) biz.copy(pagoMovilBanks = updated) else biz.copy(posBanks = updated),
                activeUid
            )
            _toastEvents.tryEmit("Banco '$clean' agregado")
        }
    }

    fun renameBank(isPagoMovil: Boolean, oldName: String, newName: String) {
        val biz = activeBusiness.value ?: return
        val clean = newName.trim()
        if (clean.isBlank()) {
            _toastEvents.tryEmit("El nombre del banco no puede estar vacío")
            return
        }
        val current = if (isPagoMovil) biz.pagoMovilBanks else biz.posBanks
        if (current.any { !it.equals(oldName, ignoreCase = true) && it.equals(clean, ignoreCase = true) }) {
            _toastEvents.tryEmit("Ya existe otro banco con ese nombre")
            return
        }
        val updated = current.map { if (it == oldName) clean else it }
        viewModelScope.launch {
            repo.saveBusiness(
                if (isPagoMovil) biz.copy(pagoMovilBanks = updated) else biz.copy(posBanks = updated),
                activeUid
            )
            _toastEvents.tryEmit("Banco actualizado a '$clean'")
        }
    }

    fun deleteBank(isPagoMovil: Boolean, name: String) {
        val biz = activeBusiness.value ?: return
        val current = if (isPagoMovil) biz.pagoMovilBanks else biz.posBanks
        if (current.size <= 1) {
            _toastEvents.tryEmit("Debe permanecer al menos un banco configurado")
            return
        }
        val updated = current.filterNot { it == name }
        viewModelScope.launch {
            repo.saveBusiness(
                if (isPagoMovil) biz.copy(pagoMovilBanks = updated) else biz.copy(posBanks = updated),
                activeUid
            )
            _toastEvents.tryEmit("Banco eliminado")
        }
    }

    fun selectBusiness(businessId: String) {
        val target = businesses.value.firstOrNull { it.id == businessId }
        if (target != null && !target.active) {
            _toastEvents.tryEmit("Restaura la empresa '${target.name}' antes de seleccionarla")
            return
        }
        viewModelScope.launch {
            prefsStore.setActiveBusinessId(businessId)
            _cart.value = PosCartState()
        }
    }

    fun updateBusinessProfile(
        target: BusinessProfileEntity,
        name: String,
        rif: String,
        businessType: String,
        phone: String,
        address: String
    ): Boolean {
        val cleanName = name.trim()
        val cleanRif = rif.trim().uppercase(Locale.getDefault())
        if (cleanName.isBlank() || cleanRif.isBlank()) {
            _toastEvents.tryEmit("Nombre y RIF son obligatorios")
            return false
        }
        viewModelScope.launch {
            repo.saveBusiness(
                target.copy(
                    name = cleanName,
                    rif = cleanRif,
                    businessType = businessType.trim().ifBlank { target.businessType },
                    phone = phone.trim(),
                    address = address.trim()
                ),
                activeUid
            )
            _toastEvents.tryEmit("Empresa '$cleanName' actualizada")
        }
        return true
    }

    fun deleteOrArchiveBusiness(target: BusinessProfileEntity) {
        val activeCount = businesses.value.count { it.active }
        if (target.active && activeCount <= 1) {
            _toastEvents.tryEmit("Debe permanecer al menos una empresa activa")
            return
        }
        viewModelScope.launch {
            val hasRefs = repo.observeTransactions(target.id).first().isNotEmpty() ||
                repo.observeSupplierInvoices(target.id).first().isNotEmpty() ||
                repo.observeSupplierPayments(target.id).first().isNotEmpty() ||
                repo.observeExpenses(target.id).first().isNotEmpty() ||
                repo.observeDailyClosings(target.id).first().isNotEmpty() ||
                repo.observeProducts(target.id).first().isNotEmpty() ||
                repo.observeCustomers(target.id).first().isNotEmpty()

            if (hasRefs) {
                repo.saveBusiness(target.copy(active = false), activeUid)
                _toastEvents.tryEmit("Empresa '${target.name}' archivada para preservar su historial")
            } else {
                repo.deleteUnreferencedBusiness(target.id, activeUid)
                _toastEvents.tryEmit("Empresa '${target.name}' eliminada")
            }
            if (activeBusiness.value?.id == target.id) {
                val nextBiz = businesses.value.firstOrNull { it.id != target.id && it.active }
                if (nextBiz != null) {
                    prefsStore.setActiveBusinessId(nextBiz.id)
                    _cart.value = PosCartState()
                }
            }
        }
    }

    fun restoreBusiness(target: BusinessProfileEntity) {
        viewModelScope.launch {
            repo.saveBusiness(target.copy(active = true), activeUid)
            _toastEvents.tryEmit("Empresa '${target.name}' restaurada")
        }
    }

    fun pushLocalDataToCloud() {
        val uid = activeUid
        val bizId = activeBusiness.value?.id.orEmpty()
        viewModelScope.launch {
            val res = repo.pushAllLocalToCloud(bizId, uid)
            res.onSuccess { count ->
                _toastEvents.tryEmit("Sincronización completa: $count registros respaldados en la nube")
            }.onFailure { err ->
                _toastEvents.tryEmit(err.localizedMessage ?: "Error al sincronizar con Firebase")
            }
        }
    }

    // --- Employees & PIN ---
    fun selectEmployee(employeeId: String) {
        viewModelScope.launch { prefsStore.setActiveEmployeeId(employeeId) }
    }

    fun hasActiveAdmin(): Boolean =
        employees.value.any { it.role == EmployeeRole.ADMIN.name && it.active }

    fun requiresAdminAuthForEmployeeSave(existingId: String?, targetRole: EmployeeRole): Boolean {
        if (targetRole != EmployeeRole.ADMIN) return false
        if (!hasActiveAdmin()) return false
        val existing = existingId?.let { id -> employees.value.firstOrNull { it.id == id } }
        return existing == null || existing.role != EmployeeRole.ADMIN.name
    }

    fun saveEmployee(
        existingId: String?,
        code: String,
        name: String,
        role: EmployeeRole,
        pin: String,
        authorizingAdminPin: String = ""
    ): Boolean {
        val biz = activeBusiness.value ?: return false
        if (name.isBlank() || pin.length < 4) {
            _toastEvents.tryEmit("Nombre y PIN de 4 dígitos requeridos")
            return false
        }
        val existing = existingId?.let { id -> employees.value.firstOrNull { it.id == id } }
        val activeAdmins = employees.value.filter { it.role == EmployeeRole.ADMIN.name && it.active }
        if (existing != null &&
            existing.role == EmployeeRole.ADMIN.name &&
            role != EmployeeRole.ADMIN &&
            activeAdmins.size <= 1
        ) {
            _toastEvents.tryEmit("No puedes degradar al último Administrador activo")
            return false
        }
        if (requiresAdminAuthForEmployeeSave(existingId, role)) {
            if (!verifyAdminPin(authorizingAdminPin)) {
                _toastEvents.tryEmit("PIN de Administrador actual incorrecto para otorgar rol Administrador")
                return false
            }
        }
        viewModelScope.launch {
            val entity = EmployeeEntity(
                id = existing?.id ?: newChemaId("emp"),
                businessId = biz.id,
                code = code.ifBlank { (employees.value.size + 1).toString().padStart(2, '0') },
                name = name.trim(),
                role = role.name,
                pin = pin.take(8),
                active = true,
                createdAtMillis = existing?.createdAtMillis ?: System.currentTimeMillis()
            )
            repo.saveEmployee(entity, activeUid)
            _toastEvents.tryEmit("Empleado ${entity.name} guardado")
        }
        return true
    }

    fun deleteEmployee(id: String) {
        if (employees.value.size <= 1) {
            _toastEvents.tryEmit("Debe existir al menos un usuario activo")
            return
        }
        val target = employees.value.firstOrNull { it.id == id }
        val activeAdmins = employees.value.filter { it.role == EmployeeRole.ADMIN.name && it.active }
        if (target?.role == EmployeeRole.ADMIN.name && activeAdmins.size <= 1) {
            _toastEvents.tryEmit("No puedes eliminar al último Administrador activo")
            return
        }
        viewModelScope.launch {
            repo.deleteEmployee(id, activeUid)
            _toastEvents.tryEmit("Usuario eliminado")
        }
    }

    fun verifyAdminPin(pin: String): Boolean {
        val admins = employees.value.filter { it.role == EmployeeRole.ADMIN.name && it.active }
        if (admins.isEmpty()) return pin == "1234"
        return admins.any { it.pin == pin }
    }

    fun verifyEmployeeAdminPin(targetAdmin: EmployeeEntity, enteredPin: String): Boolean {
        val clean = enteredPin.trim()
        if (clean.isEmpty()) return false
        if (targetAdmin.role == EmployeeRole.ADMIN.name && targetAdmin.pin == clean) return true
        return verifyAdminPin(clean)
    }

    // --- Products & Combos ---
    fun saveProduct(
        existingId: String?,
        barcode: String,
        description: String,
        stock: Double,
        minStock: Double,
        unitCostUsd: Double,
        profitPercent: Double,
        salePriceUsd: Double,
        retailPercent: Double,
        retailPriceUsd: Double,
        soldByWeight: Boolean,
        category: String = "",
        registerPurchase: Boolean = false,
        supplierName: String = "",
        invoiceNumber: String = "",
        purchaseCondition: SupplierPaymentCondition = SupplierPaymentCondition.CASH,
        creditDays: Long = 15L,
        earlyDiscountDays: Long = 0L,
        earlyDiscountPercent: Double = 0.0,
        purchasePaymentMethod: String = "Efectivo ($)",
        purchasePaymentRef: String = "",
        purchasedQuantity: Double? = null,
        invoiceDateMillis: Long = System.currentTimeMillis()
    ) {
        val biz = activeBusiness.value ?: return
        val normalizedDesc = normalizeInventoryText(description)
        if (normalizedDesc.isBlank()) {
            _toastEvents.tryEmit("La descripción del producto es obligatoria")
            return
        }
        val cleanSupplier = supplierName.trim().replace(Regex("\\s+"), " ")
        val cleanInvoiceNum = invoiceNumber.trim()
        if (registerPurchase && (cleanSupplier.isBlank() || cleanInvoiceNum.isBlank())) {
            _toastEvents.tryEmit("Para registrar compra/crédito ingresa proveedor y número de factura")
            return
        }
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val effectiveInvoiceDate = invoiceDateMillis.takeIf { it > 0L } ?: now
            val existing = existingId?.let { id -> products.value.firstOrNull { it.id == id } }
            val normalizedCode = normalizeInventoryText(barcode).ifBlank { "SKU-${now.toString().takeLast(6)}" }
            val normalizedCat = category.trim().let { if (it.isBlank()) "" else normalizeInventoryText(it).take(80) }
            val entity = ProductEntity(
                id = existing?.id ?: newChemaId("prod"),
                businessId = biz.id,
                barcode = normalizedCode,
                description = normalizedDesc,
                stock = stock,
                minStock = minStock.coerceAtLeast(0.0),
                unitCostUsd = roundUsd2(unitCostUsd.coerceAtLeast(0.0)),
                profitPercent = roundUsd2(profitPercent.coerceAtLeast(0.0)),
                salePriceUsd = roundUsd2(salePriceUsd.coerceAtLeast(0.0)),
                retailPercent = roundUsd2(retailPercent.coerceAtLeast(0.0)),
                retailPriceUsd = roundUsd2(retailPriceUsd.coerceAtLeast(0.0)),
                soldByWeight = soldByWeight,
                category = normalizedCat,
                createdAtMillis = existing?.createdAtMillis ?: now
            )
            repo.saveProduct(entity, activeUid)

            if (registerPurchase) {
                val qty = (purchasedQuantity ?: stock).coerceAtLeast(0.0)
                val totalUsd = roundUsd2(entity.unitCostUsd * qty)
                val isCredit = purchaseCondition == SupplierPaymentCondition.CREDIT
                val dueMillis = if (isCredit) effectiveInvoiceDate + creditDays.coerceAtLeast(1L) * 86_400_000L else 0L
                val resolvedSupplier = ensureSupplierEntity(biz.id, cleanSupplier)
                val lineItem = SupplierLineItem(
                    productId = entity.id,
                    barcode = entity.barcode,
                    description = entity.description,
                    quantity = qty,
                    unitCostUsd = entity.unitCostUsd,
                    ivaPercent = 0.0,
                    profitPercent = entity.profitPercent
                )
                val inv = SupplierInvoiceEntity(
                    id = newChemaId("inv"),
                    businessId = biz.id,
                    supplierId = resolvedSupplier?.id.orEmpty(),
                    supplierName = resolvedSupplier?.name ?: cleanSupplier,
                    invoiceNumber = cleanInvoiceNum,
                    invoiceDateMillis = effectiveInvoiceDate,
                    paymentCondition = purchaseCondition.name,
                    paymentMethod = if (isCredit) "" else purchasePaymentMethod,
                    paymentReference = if (isCredit) "" else purchasePaymentRef.trim(),
                    creditDays = if (isCredit) creditDays else 0L,
                    dueDateMillis = dueMillis,
                    earlyDiscountDays = if (isCredit) earlyDiscountDays else 0L,
                    earlyDiscountPercent = if (isCredit) earlyDiscountPercent else 0.0,
                    totalUsd = totalUsd,
                    paidUsd = if (isCredit) 0.0 else totalUsd,
                    remainingUsd = if (isCredit) totalUsd else 0.0,
                    paid = !isCredit,
                    paidDateMillis = if (isCredit) 0L else effectiveInvoiceDate,
                    items = listOf(lineItem),
                    createdAtMillis = now,
                    updatedAtMillis = now
                )
                repo.saveSupplierInvoice(inv, activeUid)
                if (!isCredit && totalUsd > 0.0) {
                    val rate = prefs.value.bcvRate.coerceAtLeast(0.01)
                    repo.saveExpense(
                        ExpenseEntity(
                            id = newChemaId("exp"),
                            businessId = biz.id,
                            category = ExpenseCategory.MERCHANDISE.name,
                            description = "Compra Fac #$cleanInvoiceNum ($cleanSupplier) - ${entity.description}",
                            currency = "USD",
                            amountOriginal = totalUsd,
                            bcvRate = rate,
                            amountUsd = totalUsd,
                            amountBs = roundBs(totalUsd, rate),
                            paymentMethod = purchasePaymentMethod.ifBlank { "Efectivo ($)" },
                            reference = purchasePaymentRef.trim(),
                            dateKey = dateKeyFmt.format(Date(effectiveInvoiceDate)),
                            createdAtMillis = effectiveInvoiceDate
                        ),
                        activeUid
                    )
                }
                _toastEvents.tryEmit(
                    if (isCredit) "Producto guardado y Fac #$cleanInvoiceNum cargada a Cuentas por Pagar"
                    else "Producto y compra de contado registrados"
                )
            } else {
                _toastEvents.tryEmit("Producto guardado en catálogo")
            }
        }
    }

    fun deleteProduct(id: String) {
        viewModelScope.launch {
            repo.deleteProduct(id, activeUid)
            _toastEvents.tryEmit("Producto eliminado")
        }
    }

    fun adjustProductStockManually(
        product: ProductEntity,
        mode: StockAdjustmentMode,
        quantityInput: Double,
        reason: String,
        adminPin: String
    ): Boolean {
        val biz = activeBusiness.value ?: return false
        if (!verifyAdminPin(adminPin)) {
            _toastEvents.tryEmit("Clave de administrador incorrecta")
            return false
        }
        if (quantityInput < 0.0) {
            _toastEvents.tryEmit("La cantidad ingresada no puede ser negativa")
            return false
        }
        if ((mode == StockAdjustmentMode.ADD || mode == StockAdjustmentMode.SUBTRACT) && quantityInput <= 0.0) {
            _toastEvents.tryEmit("Ingresa una cantidad mayor a cero")
            return false
        }
        val rawNewStock = when (mode) {
            StockAdjustmentMode.ADD -> product.stock + quantityInput
            StockAdjustmentMode.SUBTRACT -> product.stock - quantityInput
            StockAdjustmentMode.SET_EXACT -> quantityInput
        }
        if (rawNewStock < -0.0001) {
            _toastEvents.tryEmit("El stock resultante no puede ser negativo")
            return false
        }
        val cleanPrev = roundQty(product.stock.coerceAtLeast(0.0), product.soldByWeight)
        val cleanNew = roundQty(rawNewStock.coerceAtLeast(0.0), product.soldByWeight)
        val cleanDelta = roundQty(cleanNew - cleanPrev, product.soldByWeight)
        val emp = activeEmployee.value
        val now = System.currentTimeMillis()
        viewModelScope.launch {
            repo.saveProduct(
                product.copy(
                    stock = cleanNew,
                    updatedAtMillis = now
                ),
                activeUid
            )
            repo.saveStockAdjustment(
                StockAdjustmentEntity(
                    id = newChemaId("adj"),
                    businessId = biz.id,
                    productId = product.id,
                    productBarcode = product.barcode,
                    productDescription = product.description,
                    previousStock = cleanPrev,
                    newStock = cleanNew,
                    delta = cleanDelta,
                    adjustmentMode = mode.name,
                    reason = reason.trim().take(200),
                    employeeId = emp?.id.orEmpty(),
                    employeeName = emp?.name ?: "Administrador",
                    dateKey = dateKeyFmt.format(Date(now)),
                    createdAtMillis = now,
                    updatedAtMillis = now
                ),
                activeUid
            )
            val qtyStr = if (product.soldByWeight) String.format(Locale.US, "%.3f kg", cleanNew)
            else cleanNew.toString().removeSuffix(".0")
            _toastEvents.tryEmit("Stock ajustado (${product.description}): $qtyStr")
        }
        return true
    }

    fun importProductsFromPreviews(previews: List<ImportedProductPreview>): com.example.util.ExcelImportSummary? {
        val biz = activeBusiness.value ?: return null
        val annotated = com.example.util.ExcelHelper.annotateAgainstExisting(previews, products.value)
        val entities = com.example.util.ExcelHelper.toProductEntities(annotated, products.value, biz.id)
        val created = annotated.count { !it.isUpdate }
        val updated = annotated.count { it.isUpdate }
        val warnings = annotated.mapNotNull { row ->
            row.observation.takeIf { it.isNotBlank() }?.let { "${row.barcode} (${row.description}): $it" }
        }
        viewModelScope.launch {
            repo.saveProductsBatch(entities, activeUid)
            _toastEvents.tryEmit("${entities.size} productos procesados ($created nuevos, $updated actualizados)")
        }
        return com.example.util.ExcelImportSummary(
            totalProcessed = entities.size,
            createdCount = created,
            updatedCount = updated,
            warningCount = warnings.size,
            observations = warnings
        )
    }

    fun saveCombo(existingId: String?, name: String, comboPriceUsd: Double, items: List<ComboItemRef>) {
        val biz = activeBusiness.value ?: return
        val normalizedName = normalizeInventoryText(name)
        val cleanPrice = roundUsd2(comboPriceUsd.coerceAtLeast(0.0))
        val catalog = products.value.associateBy { it.id }
        val normalizedItems = normalizeComboItems(items, catalog)
            .map { it.copy(description = normalizeInventoryText(it.description)) }
        if (normalizedName.isBlank()) {
            _toastEvents.tryEmit("El nombre del combo es obligatorio")
            return
        }
        if (cleanPrice <= 0.005) {
            _toastEvents.tryEmit("Ingresa un precio especial válido mayor a $0.00")
            return
        }
        if (normalizedItems.isEmpty()) {
            _toastEvents.tryEmit("Agrega al menos un producto con cantidad mayor a 0")
            return
        }
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val existing = existingId?.let { id -> combos.value.firstOrNull { it.id == id } }
            repo.saveCombo(
                ComboEntity(
                    id = existing?.id ?: newChemaId("combo"),
                    businessId = biz.id,
                    name = normalizedName,
                    comboPriceUsd = cleanPrice,
                    items = normalizedItems,
                    createdAtMillis = existing?.createdAtMillis ?: now,
                    updatedAtMillis = now
                ),
                activeUid
            )
            _toastEvents.tryEmit(
                if (existing != null) "Combo $normalizedName actualizado"
                else "Combo $normalizedName guardado"
            )
        }
    }

    fun deleteCombo(id: String) {
        viewModelScope.launch { repo.deleteCombo(id, activeUid) }
    }

    // --- Suppliers CRUD & Manual Payables ---
    private suspend fun ensureSupplierEntity(businessId: String, supplierName: String): SupplierEntity? {
        val clean = supplierName.trim().replace(Regex("\\s+"), " ")
        if (clean.isBlank()) return null
        val existing = suppliers.value.firstOrNull { it.name.equals(clean, ignoreCase = true) }
        if (existing != null) {
            if (!existing.active) {
                val restored = existing.copy(active = true)
                repo.saveSupplier(restored, activeUid)
                return restored
            }
            return existing
        }
        val created = SupplierEntity(
            id = newChemaId("sup"),
            businessId = businessId,
            name = clean
        )
        repo.saveSupplier(created, activeUid)
        return created
    }

    fun saveSupplier(
        existingId: String?,
        name: String,
        rif: String,
        phone: String,
        contactName: String,
        address: String,
        notes: String
    ): Boolean {
        val biz = activeBusiness.value ?: return false
        val cleanName = name.trim().replace(Regex("\\s+"), " ")
        if (cleanName.isBlank()) {
            _toastEvents.tryEmit("El nombre del proveedor/empresa es obligatorio")
            return false
        }
        val dup = suppliers.value.firstOrNull {
            it.id != existingId && it.name.equals(cleanName, ignoreCase = true)
        }
        if (dup != null) {
            _toastEvents.tryEmit("Ya existe un proveedor con el nombre '$cleanName'")
            return false
        }
        viewModelScope.launch {
            val existing = existingId?.let { id -> suppliers.value.firstOrNull { it.id == id } }
            val entity = SupplierEntity(
                id = existing?.id ?: newChemaId("sup"),
                businessId = biz.id,
                name = cleanName,
                rif = rif.trim().uppercase(Locale.getDefault()),
                phone = phone.trim(),
                contactName = contactName.trim(),
                address = address.trim(),
                notes = notes.trim(),
                active = existing?.active ?: true,
                createdAtMillis = existing?.createdAtMillis ?: System.currentTimeMillis()
            )
            repo.saveSupplier(entity, activeUid)

            if (existing != null && !existing.name.equals(cleanName, ignoreCase = false)) {
                supplierInvoices.value
                    .filter { it.supplierId == existing.id || it.supplierName.equals(existing.name, ignoreCase = true) }
                    .forEach { inv ->
                        repo.saveSupplierInvoice(
                            inv.copy(supplierId = entity.id, supplierName = cleanName),
                            activeUid
                        )
                    }
            }
            _toastEvents.tryEmit("Proveedor '${entity.name}' guardado")
        }
        return true
    }

    fun deleteOrArchiveSupplier(supplier: SupplierEntity) {
        val hasInvoices = supplierInvoices.value.any {
            it.supplierId == supplier.id || it.supplierName.equals(supplier.name, ignoreCase = true)
        }
        val hasPayments = supplierPayments.value.any {
            it.supplierName.equals(supplier.name, ignoreCase = true)
        }
        viewModelScope.launch {
            if (hasInvoices || hasPayments) {
                repo.saveSupplier(supplier.copy(active = false), activeUid)
                _toastEvents.tryEmit("Proveedor '${supplier.name}' archivado para preservar su historial")
            } else {
                repo.deleteSupplier(supplier.id, activeUid)
                _toastEvents.tryEmit("Proveedor '${supplier.name}' eliminado")
            }
        }
    }

    fun restoreSupplier(supplier: SupplierEntity) {
        viewModelScope.launch {
            repo.saveSupplier(supplier.copy(active = true), activeUid)
            _toastEvents.tryEmit("Proveedor '${supplier.name}' restaurado")
        }
    }

    fun registerManualPayable(
        supplierId: String?,
        supplierName: String,
        invoiceNumber: String,
        totalUsd: Double,
        remainingUsd: Double,
        invoiceDateMillis: Long,
        dueDateMillis: Long,
        attachmentPath: String,
        attachmentMimeType: String,
        notes: String,
        payableCategory: PayableCategory = PayableCategory.SUPPLIER,
        recurrence: PayableRecurrence = PayableRecurrence.ONE_TIME
    ): Boolean {
        val biz = activeBusiness.value ?: return false
        val cleanSupplier = supplierName.trim().replace(Regex("\\s+"), " ")
        val cleanInvoiceNum = invoiceNumber.trim()
        val cleanRemaining = roundUsd2(remainingUsd.coerceAtLeast(0.0))
        val cleanTotal = roundUsd2(maxOf(totalUsd, cleanRemaining))
        if (cleanSupplier.isBlank() || cleanInvoiceNum.isBlank()) {
            _toastEvents.tryEmit("Ingresa el proveedor/acreedor y número de factura o referencia")
            return false
        }
        if (cleanRemaining <= 0.0) {
            _toastEvents.tryEmit("El monto pendiente debe ser mayor a $0.00")
            return false
        }
        val now = System.currentTimeMillis()
        val effectiveOrigin = invoiceDateMillis.takeIf { it > 0L } ?: now
        val effectiveDue = dueDateMillis.takeIf { it > 0L } ?: (effectiveOrigin + 15L * 86_400_000L)
        val creditDays = ((PayableReminderHelper.localMidnightMillis(effectiveDue) -
            PayableReminderHelper.localMidnightMillis(effectiveOrigin)) / 86_400_000L).coerceAtLeast(0L)
        val paidUsd = roundUsd2((cleanTotal - cleanRemaining).coerceAtLeast(0.0))

        viewModelScope.launch {
            val resolvedSupplier = if (payableCategory == PayableCategory.SUPPLIER) {
                supplierId?.takeIf { it.isNotBlank() }?.let { sid ->
                    suppliers.value.firstOrNull { it.id == sid }
                } ?: ensureSupplierEntity(biz.id, cleanSupplier)
            } else {
                null
            }

            val inv = SupplierInvoiceEntity(
                id = newChemaId("inv"),
                businessId = biz.id,
                supplierId = resolvedSupplier?.id.orEmpty(),
                supplierName = resolvedSupplier?.name ?: cleanSupplier,
                invoiceNumber = cleanInvoiceNum,
                invoiceDateMillis = effectiveOrigin,
                paymentCondition = SupplierPaymentCondition.CREDIT.name,
                creditDays = creditDays,
                dueDateMillis = effectiveDue,
                totalUsd = cleanTotal,
                paidUsd = paidUsd,
                remainingUsd = cleanRemaining,
                paid = false,
                manualPayable = true,
                payableCategory = payableCategory.name,
                recurrence = recurrence.name,
                attachmentPath = attachmentPath.trim(),
                attachmentMimeType = attachmentMimeType.trim(),
                notes = notes.trim().take(400),
                items = emptyList(), // Manual payable: zero inventory mutation
                createdAtMillis = now,
                updatedAtMillis = now
            )
            repo.saveSupplierInvoice(inv, activeUid)
            _toastEvents.tryEmit(
                "Cuenta por pagar #$cleanInvoiceNum (${payableCategory.label}) registrada (${'$'}${String.format(Locale.US, "%.2f", cleanRemaining)})"
            )
        }
        return true
    }

    // --- Supplier Invoices ---
    fun registerSupplierInvoice(
        supplierName: String,
        invoiceNumber: String,
        paymentCondition: SupplierPaymentCondition,
        paymentMethod: String,
        paymentReference: String,
        creditDays: Long,
        earlyDiscountDays: Long,
        earlyDiscountPercent: Double,
        items: List<SupplierLineItem>,
        invoiceDateMillis: Long = System.currentTimeMillis()
    ) {
        val biz = activeBusiness.value ?: return
        val cleanSupplier = supplierName.trim().replace(Regex("\\s+"), " ")
        val cleanInvoiceNum = invoiceNumber.trim()
        if (cleanSupplier.isBlank() || cleanInvoiceNum.isBlank() || items.isEmpty()) {
            _toastEvents.tryEmit("Completa proveedor, número de factura y al menos un producto")
            return
        }
        val normalizedItems = items.map { line ->
            line.copy(
                barcode = normalizeInventoryText(line.barcode),
                description = normalizeInventoryText(line.description)
            )
        }
        val now = System.currentTimeMillis()
        val effectiveInvoiceDate = invoiceDateMillis.takeIf { it > 0L } ?: now
        val totalUsd = roundUsd2(normalizedItems.sumOf {
            val costWithIva = it.unitCostUsd * (1.0 + it.ivaPercent / 100.0)
            costWithIva * it.quantity
        })
        if (totalUsd <= 0.0) {
            _toastEvents.tryEmit("El total de la factura debe ser mayor a $0.00")
            return
        }
        viewModelScope.launch {
            val dueMillis = if (paymentCondition == SupplierPaymentCondition.CREDIT) {
                effectiveInvoiceDate + creditDays.coerceAtLeast(1L) * 86_400_000L
            } else 0L

            val resolvedSupplier = ensureSupplierEntity(biz.id, cleanSupplier)
            val isCash = paymentCondition == SupplierPaymentCondition.CASH
            val invoice = SupplierInvoiceEntity(
                id = newChemaId("inv"),
                businessId = biz.id,
                supplierId = resolvedSupplier?.id.orEmpty(),
                supplierName = resolvedSupplier?.name ?: cleanSupplier,
                invoiceNumber = cleanInvoiceNum,
                invoiceDateMillis = effectiveInvoiceDate,
                paymentCondition = paymentCondition.name,
                paymentMethod = paymentMethod,
                paymentReference = paymentReference.trim(),
                creditDays = creditDays,
                dueDateMillis = dueMillis,
                earlyDiscountDays = earlyDiscountDays,
                earlyDiscountPercent = earlyDiscountPercent,
                totalUsd = totalUsd,
                paidUsd = if (isCash) totalUsd else 0.0,
                remainingUsd = if (isCash) 0.0 else totalUsd,
                paid = isCash,
                paidDateMillis = if (isCash) effectiveInvoiceDate else 0L,
                items = normalizedItems,
                createdAtMillis = now,
                updatedAtMillis = now
            )
            repo.saveSupplierInvoice(invoice, activeUid)

            // Update inventory stock and costs or create new products automatically
            normalizedItems.forEachIndexed { idx, line ->
                val prod = line.productId.takeIf { it.isNotBlank() }?.let { repo.getProductById(it) }
                    ?: line.barcode.takeIf { it.isNotBlank() }?.let { code ->
                        products.value.firstOrNull { it.barcode.equals(code, ignoreCase = true) }
                    }
                val costWithIva = roundUsd2(line.unitCostUsd * (1.0 + line.ivaPercent / 100.0))
                val newSale = roundUsd2(costWithIva * (1.0 + line.profitPercent / 100.0))
                if (prod != null) {
                    val normalizedDesc = normalizeInventoryText(line.description.ifBlank { prod.description })
                    val normalizedCode = normalizeInventoryText(prod.barcode.ifBlank { line.barcode })
                        .ifBlank { "SUP-${now.toString().takeLast(5)}-${idx + 1}" }
                    val updated = prod.copy(
                        barcode = normalizedCode,
                        description = normalizedDesc,
                        stock = prod.stock + line.quantity,
                        unitCostUsd = costWithIva,
                        profitPercent = line.profitPercent,
                        salePriceUsd = newSale,
                        retailPriceUsd = roundUsd2(costWithIva * (1.0 + prod.retailPercent / 100.0)),
                        updatedAtMillis = now
                    )
                    repo.saveProduct(updated, activeUid)
                } else {
                    val normalizedDesc = normalizeInventoryText(line.description)
                    val isWeight = normalizedDesc.contains("KG", ignoreCase = true) ||
                        normalizedDesc.contains("PESO", ignoreCase = true)
                    repo.saveProduct(
                        ProductEntity(
                            id = newChemaId("prod"),
                            businessId = biz.id,
                            barcode = line.barcode.ifBlank { "SUP-${now.toString().takeLast(5)}-${idx + 1}" },
                            description = normalizedDesc,
                            stock = line.quantity,
                            unitCostUsd = costWithIva,
                            profitPercent = line.profitPercent,
                            salePriceUsd = newSale,
                            retailPercent = line.profitPercent + 5.0,
                            retailPriceUsd = roundUsd2(costWithIva * (1.0 + (line.profitPercent + 5.0) / 100.0)),
                            soldByWeight = isWeight,
                            createdAtMillis = now,
                            updatedAtMillis = now
                        ),
                        activeUid
                    )
                }
            }

            // If cash purchase, automatically log Merchandise Expense
            if (isCash) {
                val rate = prefs.value.bcvRate
                repo.saveExpense(
                    ExpenseEntity(
                        id = newChemaId("exp"),
                        businessId = biz.id,
                        category = ExpenseCategory.MERCHANDISE.name,
                        description = "Compra Fac #$cleanInvoiceNum ($cleanSupplier)",
                        currency = "USD",
                        amountOriginal = totalUsd,
                        bcvRate = rate,
                        amountUsd = totalUsd,
                        amountBs = roundBs(totalUsd, rate),
                        paymentMethod = paymentMethod.ifBlank { "Efectivo ($)" },
                        reference = paymentReference.trim(),
                        dateKey = dateKeyFmt.format(Date(effectiveInvoiceDate)),
                        createdAtMillis = effectiveInvoiceDate
                    ),
                    activeUid
                )
            }
            _toastEvents.tryEmit(
                if (isCash) "Factura #$cleanInvoiceNum ingresada e inventario actualizado"
                else "Factura #$cleanInvoiceNum cargada en Por Pagar (${'$'}$totalUsd) e inventario actualizado"
            )
        }
    }

    fun markSupplierInvoicePaid(invoice: SupplierInvoiceEntity, paymentMethod: String, reference: String, applyEarlyDiscount: Boolean) {
        registerConsolidatedSupplierPayment(
            invoices = listOf(invoice),
            paymentDateMillis = System.currentTimeMillis(),
            paymentMethod = paymentMethod,
            bank = "",
            recipientName = "",
            recipientPhone = "",
            recipientDocId = "",
            reference = reference,
            currency = "USD",
            amountOriginal = if (applyEarlyDiscount && invoice.earlyDiscountPercent > 0.0) {
                val baseRem = effectiveInvoiceRemaining(invoice)
                roundUsd2(baseRem * (1.0 - invoice.earlyDiscountPercent / 100.0))
            } else effectiveInvoiceRemaining(invoice),
            applyEarlyDiscount = applyEarlyDiscount,
            screenshotPath = "",
            notes = ""
        )
    }

    fun effectiveInvoiceRemaining(inv: SupplierInvoiceEntity): Double {
        if (inv.paid) return 0.0
        return if (inv.remainingUsd > 0.005 || inv.paidUsd > 0.005) inv.remainingUsd.coerceAtLeast(0.0)
        else inv.totalUsd.coerceAtLeast(0.0)
    }

    fun previewSupplierPaymentAllocations(
        invoices: List<SupplierInvoiceEntity>,
        totalBudgetUsd: Double,
        paymentDateMillis: Long,
        applyEarlyDiscount: Boolean
    ): List<SupplierPaymentAllocation> {
        var budget = roundUsd2(totalBudgetUsd.coerceAtLeast(0.0))
        val sorted = invoices.sortedWith(
            compareBy<SupplierInvoiceEntity> { if (it.dueDateMillis > 0L) it.dueDateMillis else Long.MAX_VALUE }
                .thenBy { it.invoiceDateMillis }
        )
        return sorted.map { inv ->
            val prevRem = effectiveInvoiceRemaining(inv)
            if (prevRem <= 0.005) {
                SupplierPaymentAllocation(
                    invoiceId = inv.id,
                    invoiceNumber = inv.invoiceNumber,
                    invoiceTotalUsd = inv.totalUsd,
                    previousRemainingUsd = 0.0,
                    amountAppliedUsd = 0.0,
                    discountAppliedUsd = 0.0,
                    newRemainingUsd = 0.0,
                    settled = true
                )
            } else {
                val discountEligible = applyEarlyDiscount && inv.earlyDiscountPercent > 0.0 && (
                    inv.earlyDiscountDays <= 0L ||
                        paymentDateMillis <= inv.invoiceDateMillis + inv.earlyDiscountDays * 86_400_000L
                    )
                val potentialDiscount = if (discountEligible) {
                    roundUsd2(prevRem * (inv.earlyDiscountPercent / 100.0))
                } else 0.0
                val netToSettle = roundUsd2((prevRem - potentialDiscount).coerceAtLeast(0.0))

                if (budget + 0.01 >= netToSettle && netToSettle > 0.0) {
                    val applied = minOf(budget, netToSettle)
                    budget = roundUsd2((budget - applied).coerceAtLeast(0.0))
                    SupplierPaymentAllocation(
                        invoiceId = inv.id,
                        invoiceNumber = inv.invoiceNumber,
                        invoiceTotalUsd = inv.totalUsd,
                        previousRemainingUsd = prevRem,
                        amountAppliedUsd = applied,
                        discountAppliedUsd = potentialDiscount,
                        newRemainingUsd = 0.0,
                        settled = true
                    )
                } else {
                    val applied = minOf(budget, prevRem)
                    budget = roundUsd2((budget - applied).coerceAtLeast(0.0))
                    val newRem = roundUsd2((prevRem - applied).coerceAtLeast(0.0))
                    SupplierPaymentAllocation(
                        invoiceId = inv.id,
                        invoiceNumber = inv.invoiceNumber,
                        invoiceTotalUsd = inv.totalUsd,
                        previousRemainingUsd = prevRem,
                        amountAppliedUsd = applied,
                        discountAppliedUsd = 0.0,
                        newRemainingUsd = newRem,
                        settled = newRem <= 0.01
                    )
                }
            }
        }
    }

    fun registerConsolidatedSupplierPayment(
        invoices: List<SupplierInvoiceEntity>,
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
    ) {
        val biz = activeBusiness.value ?: return
        if (invoices.isEmpty()) {
            _toastEvents.tryEmit("Selecciona al menos una factura pendiente")
            return
        }
        val distinctSuppliers = invoices.map { it.supplierName.trim().lowercase(Locale.getDefault()) }.distinct()
        if (distinctSuppliers.size > 1) {
            _toastEvents.tryEmit("Solo puedes consolidar cuentas del mismo proveedor o beneficiario")
            return
        }
        if (amountOriginal <= 0.0) {
            _toastEvents.tryEmit("Ingresa un monto válido mayor a cero")
            return
        }

        val rate = prefs.value.bcvRate.coerceAtLeast(0.01)
        val totalPaidUsd = if (currency == "BS") roundUsd2(amountOriginal / rate) else roundUsd2(amountOriginal)
        val totalPaidBs = if (currency == "BS") amountOriginal.roundToLong() else roundBs(totalPaidUsd, rate)
        val allocations = previewSupplierPaymentAllocations(
            invoices = invoices,
            totalBudgetUsd = totalPaidUsd,
            paymentDateMillis = paymentDateMillis,
            applyEarlyDiscount = applyEarlyDiscount
        )
        val totalDiscount = roundUsd2(allocations.sumOf { it.discountAppliedUsd })
        val supplierName = invoices.first().supplierName
        val primaryCategory = PayableCategory.fromRaw(invoices.first().payableCategory)
        val dateKey = dateKeyFmt.format(Date(paymentDateMillis))
        val paymentId = newChemaId("spay")

        viewModelScope.launch {
            val invById = invoices.associateBy { it.id }
            var recurringGenerated = 0
            allocations.forEach { alloc ->
                if (alloc.amountAppliedUsd > 0.001 || alloc.discountAppliedUsd > 0.001) {
                    val inv = invById[alloc.invoiceId] ?: return@forEach
                    val newPaidUsd = roundUsd2(inv.paidUsd + alloc.amountAppliedUsd)
                    repo.saveSupplierInvoice(
                        inv.copy(
                            paidUsd = newPaidUsd,
                            remainingUsd = if (alloc.settled) 0.0 else alloc.newRemainingUsd,
                            paid = alloc.settled,
                            paidDateMillis = if (alloc.settled) paymentDateMillis else inv.paidDateMillis,
                            paymentMethod = paymentMethod,
                            paymentReference = reference.trim()
                        ),
                        activeUid
                    )

                    val rec = PayableRecurrence.fromRaw(inv.recurrence)
                    if (alloc.settled && rec != PayableRecurrence.ONE_TIME) {
                        val currentDue = inv.dueDateMillis.takeIf { it > 0L } ?: inv.invoiceDateMillis
                        val nextDue = nextRecurringDueDateMillis(currentDue, rec)
                        val nextCycleTag = dateKeyFmt.format(Date(nextDue))
                        val baseNumber = inv.invoiceNumber.substringBefore(" [")
                        val nextInvoiceNumber = "$baseNumber [$nextCycleTag]"
                        val alreadyScheduled = supplierInvoices.value.any { existing ->
                            existing.supplierName.equals(inv.supplierName, ignoreCase = true) &&
                                existing.payableCategory == inv.payableCategory &&
                                PayableReminderHelper.localMidnightMillis(existing.dueDateMillis) ==
                                    PayableReminderHelper.localMidnightMillis(nextDue) &&
                                !existing.paid
                        }
                        if (!alreadyScheduled) {
                            val cycleDays = ((PayableReminderHelper.localMidnightMillis(nextDue) -
                                PayableReminderHelper.localMidnightMillis(paymentDateMillis)) / 86_400_000L).coerceAtLeast(1L)
                            val nowCycle = System.currentTimeMillis()
                            repo.saveSupplierInvoice(
                                SupplierInvoiceEntity(
                                    id = newChemaId("inv"),
                                    businessId = biz.id,
                                    supplierId = inv.supplierId,
                                    supplierName = inv.supplierName,
                                    invoiceNumber = nextInvoiceNumber,
                                    invoiceDateMillis = paymentDateMillis,
                                    paymentCondition = SupplierPaymentCondition.CREDIT.name,
                                    creditDays = cycleDays,
                                    dueDateMillis = nextDue,
                                    totalUsd = inv.totalUsd,
                                    paidUsd = 0.0,
                                    remainingUsd = inv.totalUsd,
                                    paid = false,
                                    manualPayable = true,
                                    payableCategory = inv.payableCategory,
                                    recurrence = inv.recurrence,
                                    notes = inv.notes,
                                    items = emptyList(),
                                    createdAtMillis = nowCycle,
                                    updatedAtMillis = nowCycle
                                ),
                                activeUid
                            )
                            recurringGenerated++
                        }
                    }
                }
            }

            val payment = SupplierPaymentEntity(
                id = paymentId,
                businessId = biz.id,
                supplierName = supplierName,
                paymentDateMillis = paymentDateMillis,
                paymentMethod = paymentMethod,
                bank = bank.trim(),
                recipientName = recipientName.trim(),
                recipientPhone = recipientPhone.trim(),
                recipientDocId = recipientDocId.trim(),
                reference = reference.trim(),
                currency = currency,
                amountOriginal = roundUsd2(amountOriginal),
                bcvRate = rate,
                totalPaidUsd = totalPaidUsd,
                totalPaidBs = totalPaidBs,
                earlyDiscountUsd = totalDiscount,
                screenshotPath = screenshotPath,
                allocations = allocations,
                notes = notes.trim(),
                dateKey = dateKey,
                createdAtMillis = paymentDateMillis
            )
            repo.saveSupplierPayment(payment, activeUid)

            val deterministicExpId = "exp_$paymentId"
            if (expenses.value.none { it.id == deterministicExpId }) {
                val invSummary = allocations.joinToString(", ") { "#${it.invoiceNumber}" }
                repo.saveExpense(
                    ExpenseEntity(
                        id = deterministicExpId,
                        businessId = biz.id,
                        category = primaryCategory.defaultExpenseCategory.name,
                        description = "Pago CxP (${primaryCategory.label}): $supplierName ($invSummary)",
                        currency = currency,
                        amountOriginal = roundUsd2(amountOriginal),
                        bcvRate = rate,
                        amountUsd = totalPaidUsd,
                        amountBs = totalPaidBs,
                        paymentMethod = if (bank.isNotBlank()) "$paymentMethod ($bank)" else paymentMethod,
                        reference = reference.trim(),
                        dateKey = dateKey,
                        createdAtMillis = paymentDateMillis,
                        updatedAtMillis = System.currentTimeMillis()
                    ),
                    activeUid
                )
            }

            _lastCompletedSupplierPayment.value = payment
            val settledCount = allocations.count { it.settled }
            val msg = buildString {
                if (primaryCategory == PayableCategory.SUPPLIER) {
                    append("Pago registrado: $settledCount factura(s) liquidada(s)")
                } else {
                    append("Pago de ${primaryCategory.label} registrado: $settledCount cuenta(s) liquidada(s)")
                }
                if (recurringGenerated > 0) {
                    append(" • Próximo ciclo programado automáticamente")
                }
            }
            _toastEvents.tryEmit(msg)
        }
    }

    fun openSupplierPaymentReceipt(payment: SupplierPaymentEntity) {
        _lastCompletedSupplierPayment.value = payment
    }

    fun dismissCompletedSupplierPayment() {
        _lastCompletedSupplierPayment.value = null
    }

    // --- Customers ---
    fun createOrUpdateCustomer(
        existingId: String?,
        docId: String,
        name: String,
        phone: String,
        address: String,
        selectInPos: Boolean = false,
        notes: String = ""
    ) {
        val biz = activeBusiness.value ?: return
        if (docId.isBlank() || name.isBlank()) {
            _toastEvents.tryEmit("Cédula/RIF y Nombre son obligatorios")
            return
        }
        viewModelScope.launch {
            val existing = existingId?.let { id -> customers.value.firstOrNull { it.id == id } }
            val duplicate = if (existing == null) {
                findMatchingCustomerByDocId(customers.value, docId)
            } else {
                null
            }
            if (duplicate != null) {
                if (selectInPos) {
                    _cart.update {
                        it.copy(
                            selectedCustomer = duplicate,
                            deliveryAddress = it.deliveryAddress.ifBlank { duplicate.address }
                        )
                    }
                }
                _toastEvents.tryEmit("Cliente ya registrado: ${duplicate.name} (${duplicate.docId})")
                return@launch
            }
            val entity = CustomerEntity(
                id = existing?.id ?: newChemaId("cust"),
                businessId = biz.id,
                docId = docId.trim().uppercase(Locale.getDefault()),
                name = name.trim(),
                phone = phone.trim(),
                address = address.trim(),
                notes = notes.trim().take(500),
                pendingDebtUsd = existing?.pendingDebtUsd ?: 0.0,
                active = existing?.active ?: true,
                createdAtMillis = existing?.createdAtMillis ?: System.currentTimeMillis()
            )
            repo.saveCustomer(entity, activeUid)
            if (selectInPos) {
                _cart.update {
                    it.copy(
                        selectedCustomer = entity,
                        deliveryAddress = it.deliveryAddress.ifBlank { entity.address }
                    )
                }
            }
            _toastEvents.tryEmit("Cliente ${entity.name} guardado")
        }
    }

    fun updateCustomerPhone(customerId: String, phone: String) {
        val cleanPhone = phone.trim()
        if (cleanPhone.isBlank()) return
        val existing = customers.value.firstOrNull { it.id == customerId } ?: return
        val updated = existing.copy(phone = cleanPhone)
        viewModelScope.launch {
            repo.saveCustomer(updated, activeUid)
            _cart.update { state ->
                if (state.selectedCustomer?.id == customerId) {
                    state.copy(selectedCustomer = updated)
                } else state
            }
            _toastEvents.tryEmit("Teléfono guardado para ${updated.name}")
        }
    }

    fun registerManualCredit(
        existingCustomerId: String?,
        newCustomerName: String,
        newCustomerDocId: String,
        newCustomerPhone: String,
        amountUsd: Double,
        concept: String,
        onCompleted: (CustomerEntity?) -> Unit = {}
    ) {
        if (_isProcessingOperation.value) return
        val biz = activeBusiness.value ?: return
        val emp = activeEmployee.value
        val cleanAmount = roundUsd2(amountUsd.coerceAtLeast(0.0))
        if (cleanAmount <= 0.005) {
            _toastEvents.tryEmit("Ingresa un monto de deuda válido mayor a $0.00")
            return
        }
        val cleanName = newCustomerName.trim()
        val existingCustomer = existingCustomerId?.let { id -> customers.value.firstOrNull { it.id == id } }
        if (existingCustomer == null && cleanName.isBlank()) {
            _toastEvents.tryEmit("Selecciona o escribe el nombre del cliente")
            return
        }
        _isProcessingOperation.value = true
        viewModelScope.launch {
            try {
                val now = System.currentTimeMillis()
                val targetCustomer = if (existingCustomer != null) {
                    val updatedPhone = existingCustomer.phone.ifBlank { newCustomerPhone.trim() }
                    if (updatedPhone != existingCustomer.phone) {
                        existingCustomer.copy(phone = updatedPhone)
                    } else existingCustomer
                } else {
                    val cleanDoc = newCustomerDocId.trim().uppercase(Locale.getDefault()).ifBlank { "S/D" }
                    CustomerEntity(
                        id = newChemaId("cust"),
                        businessId = biz.id,
                        docId = cleanDoc,
                        name = cleanName,
                        phone = newCustomerPhone.trim(),
                        address = "",
                        notes = "",
                        pendingDebtUsd = 0.0,
                        active = true,
                        createdAtMillis = now
                    )
                }

                val rate = prefs.value.bcvRate.coerceAtLeast(0.01)
                val control = biz.nextControlNumber
                val cleanConcept = concept.trim().ifBlank { "Saldo inicial / Crédito manual" }.take(300)
                val tx = PosTransactionEntity(
                    id = newChemaId("tx"),
                    businessId = biz.id,
                    controlNumber = control,
                    suffix = TransactionType.CREDIT.suffix,
                    txType = TransactionType.CREDIT.name,
                    employeeId = emp?.id.orEmpty(),
                    employeeName = emp?.name ?: "Admin",
                    customerId = targetCustomer.id,
                    customerName = targetCustomer.name,
                    customerDocId = targetCustomer.docId,
                    bcvRate = rate,
                    subtotalUsd = cleanAmount,
                    totalUsd = cleanAmount,
                    totalBs = roundBs(cleanAmount, rate),
                    paidUsdEquivalent = 0.0,
                    creditRemainingUsd = cleanAmount,
                    creditPaid = false,
                    items = emptyList(),
                    payments = emptyList(),
                    changes = emptyList(),
                    notes = cleanConcept,
                    dateKey = dateKeyFmt.format(Date(now)),
                    sourceTxId = MANUAL_CREDIT_SOURCE_MARKER,
                    createdAtMillis = now,
                    updatedAtMillis = now
                )

                val updatedTxsForCustomer = transactions.value.filter { it.customerId == targetCustomer.id } + tx
                val newAccumulatedDebt = roundUsd2(
                    customerOpenCreditTransactions(targetCustomer.id, updatedTxsForCustomer)
                        .sumOf { it.creditRemainingUsd }
                )
                val savedCustomer = targetCustomer.copy(pendingDebtUsd = newAccumulatedDebt)
                repo.saveCustomer(savedCustomer, activeUid)
                repo.saveTransaction(tx, activeUid)
                repo.saveBusiness(biz.copy(nextControlNumber = control + 1L), activeUid)

                _toastEvents.tryEmit(
                    "Crédito manual #${control}${TransactionType.CREDIT.suffix} registrado a ${savedCustomer.name} ($${String.format(Locale.US, "%.2f", cleanAmount)})"
                )
                onCompleted(savedCustomer)
            } finally {
                _isProcessingOperation.value = false
            }
        }
    }

    fun deleteSpecificCreditWithoutTrace(
        customer: CustomerEntity,
        tx: PosTransactionEntity,
        adminPin: String,
        onCompleted: (Boolean) -> Unit = {}
    ): Boolean {
        if (!verifyAdminPin(adminPin.trim())) {
            _toastEvents.tryEmit("PIN incorrecto o sin rol Administrador")
            onCompleted(false)
            return false
        }
        if (_isProcessingOperation.value) {
            onCompleted(false)
            return false
        }
        _isProcessingOperation.value = true
        viewModelScope.launch {
            try {
                val plan = planCleanCreditDeletion(
                    customer = customer,
                    targetCreditTxIds = setOf(tx.id),
                    allTransactions = transactions.value,
                    deletingAllPending = false
                )
                if (plan.deletedCreditTxIds.isEmpty()) {
                    _toastEvents.tryEmit("No se encontró el crédito seleccionado")
                    onCompleted(false)
                    return@launch
                }
                executeCleanCreditDeletionPlan(customer, plan)
                _toastEvents.tryEmit("Crédito #${tx.controlNumber}${tx.suffix} eliminado sin dejar rastro")
                onCompleted(true)
            } finally {
                _isProcessingOperation.value = false
            }
        }
        return true
    }

    fun deleteAllCustomerPendingCreditsWithoutTrace(
        customer: CustomerEntity,
        adminPin: String,
        onCompleted: (Boolean) -> Unit = {}
    ): Boolean {
        if (!verifyAdminPin(adminPin.trim())) {
            _toastEvents.tryEmit("PIN incorrecto o sin rol Administrador")
            onCompleted(false)
            return false
        }
        if (_isProcessingOperation.value) {
            onCompleted(false)
            return false
        }
        _isProcessingOperation.value = true
        viewModelScope.launch {
            try {
                val plan = planCleanCreditDeletion(
                    customer = customer,
                    targetCreditTxIds = emptySet(),
                    allTransactions = transactions.value,
                    deletingAllPending = true
                )
                executeCleanCreditDeletionPlan(customer, plan)
                _toastEvents.tryEmit("Toda la deuda pendiente de ${customer.name} eliminada sin dejar rastro")
                onCompleted(true)
            } finally {
                _isProcessingOperation.value = false
            }
        }
        return true
    }

    private suspend fun executeCleanCreditDeletionPlan(
        customer: CustomerEntity,
        plan: CleanCreditDeletionPlan
    ) {
        plan.stockDeltaByProductId.forEach { (productId, deltaQty) ->
            val prod = repo.getProductById(productId)
            if (prod != null && deltaQty > 0.0001) {
                val nextStock = roundQty(prod.stock + deltaQty, prod.soldByWeight)
                repo.saveProduct(prod.copy(stock = nextStock), activeUid)
            }
        }
        plan.allTxIdsToDelete.forEach { txId ->
            repo.deleteTransaction(txId, activeUid)
        }
        val latestCustomer = repo.getCustomerById(customer.id) ?: customer
        val updatedCustomer = latestCustomer.copy(pendingDebtUsd = plan.updatedPendingDebtUsd)
        repo.saveCustomer(updatedCustomer, activeUid)

        if (_lastCompletedTx.value?.id in plan.allTxIdsToDelete) {
            _lastCompletedTx.value = null
        }
        _cart.update { state ->
            if (state.selectedCustomer?.id != customer.id) {
                state
            } else {
                val remainingDebtLines = state.debtLines.filterNot { it.sourceTxId in plan.allTxIdsToDelete }
                val remainingManualEntries = state.manualCreditEntries.filterNot { it.txId in plan.allTxIdsToDelete }
                val remainingTargetIds = state.targetCreditTxIds.filterNot { it in plan.allTxIdsToDelete }
                val nextManualDebtUsd = if (plan.updatedPendingDebtUsd <= 0.005) {
                    0.0
                } else {
                    roundUsd2(remainingManualEntries.sumOf { it.remainingUsd })
                }
                val nextLoadedDebt = roundUsd2(
                    remainingDebtLines.sumOf { it.totalUsd } + nextManualDebtUsd
                )
                state.copy(
                    selectedCustomer = updatedCustomer,
                    debtLines = remainingDebtLines,
                    manualCreditEntries = remainingManualEntries,
                    targetCreditTxIds = remainingTargetIds,
                    manualDebtUsd = nextManualDebtUsd,
                    loadedDebtUsd = nextLoadedDebt
                )
            }
        }
    }

    fun effectiveCustomerDebtUsd(customer: CustomerEntity): Double =
        effectiveCustomerPendingDebtUsd(customer, transactions.value)

    fun deleteOrArchiveCustomer(customer: CustomerEntity) {
        val currentDebt = effectiveCustomerPendingDebtUsd(customer, transactions.value)
        if (currentDebt > 0.005) {
            _toastEvents.tryEmit(
                "No se puede eliminar/archivar a ${customer.name} porque tiene deuda pendiente ($${String.format(Locale.US, "%.2f", currentDebt)})"
            )
            return
        }
        val hasTxs = transactions.value.any { it.customerId == customer.id }
        viewModelScope.launch {
            if (hasTxs) {
                repo.saveCustomer(customer.copy(active = false), activeUid)
                _toastEvents.tryEmit("Cliente '${customer.name}' archivado para preservar historial")
            } else {
                repo.deleteCustomer(customer.id, activeUid)
                _toastEvents.tryEmit("Cliente '${customer.name}' eliminado")
            }
            if (_cart.value.selectedCustomer?.id == customer.id) {
                _cart.update {
                    it.copy(
                        selectedCustomer = null,
                        loadedDebtUsd = 0.0,
                        debtLines = emptyList(),
                        manualCreditEntries = emptyList(),
                        targetCreditTxIds = emptyList(),
                        manualDebtUsd = 0.0
                    )
                }
            }
        }
    }

    fun restoreCustomer(customer: CustomerEntity) {
        viewModelScope.launch {
            repo.saveCustomer(customer.copy(active = true), activeUid)
            _toastEvents.tryEmit("Cliente '${customer.name}' restaurado")
        }
    }

    // --- POS Cart Operations ---
    fun addProductToCart(product: ProductEntity, retailMode: Boolean = false, qty: Double = 1.0) {
        val unitPrice = if (retailMode && product.retailPriceUsd > 0.0) product.retailPriceUsd else product.salePriceUsd
        _cart.update { state ->
            val existingIdx = state.items.indexOfFirst { it.productId == product.id && it.retailMode == retailMode }
            val newItems = if (existingIdx >= 0) {
                state.items.mapIndexed { idx, line ->
                    if (idx == existingIdx) {
                        val newQty = roundQty(line.quantity + qty, product.soldByWeight)
                        line.copy(quantity = newQty, totalUsd = roundUsd2(newQty * line.unitPriceUsd))
                    } else line
                }
            } else {
                val cleanQty = roundQty(qty, product.soldByWeight)
                state.items + CartLineItem(
                    productId = product.id,
                    barcode = product.barcode,
                    description = product.description + if (retailMode) " (Detal)" else "",
                    quantity = cleanQty,
                    retailMode = retailMode,
                    soldByWeight = product.soldByWeight,
                    unitPriceUsd = unitPrice,
                    totalUsd = roundUsd2(cleanQty * unitPrice),
                    unitCostUsd = product.unitCostUsd
                )
            }
            state.copy(items = newItems)
        }
    }

    fun addBarcodeToCart(barcode: String): Boolean {
        val clean = barcode.trim()
        val prod = products.value.firstOrNull { it.barcode.equals(clean, ignoreCase = true) } ?: return false
        addProductToCart(prod, retailMode = prod.soldByWeight, qty = 1.0)
        _toastEvents.tryEmit("Agregado: ${prod.description}")
        return true
    }

    fun insertComboToCart(combo: ComboEntity, comboQuantity: Int = 1) {
        val qtyToAdd = comboQuantity.coerceAtLeast(1)
        val catalog = products.value.associateBy { it.id }
        val validCount = combo.items.count { it.productId in catalog && it.quantity > 0.0001 }
        if (validCount == 0) {
            _toastEvents.tryEmit("Los productos de '${combo.name}' ya no están disponibles en el inventario")
            return
        }
        _cart.update { state ->
            state.copy(
                items = mergeComboIntoCartItems(
                    combo = combo,
                    comboQuantity = qtyToAdd,
                    productsById = catalog,
                    existingItems = state.items
                )
            )
        }
        if (validCount < combo.items.size) {
            _toastEvents.tryEmit("Combo '${combo.name}' agregado (algunos ítems sin registro en catálogo fueron omitidos)")
        } else if (qtyToAdd > 1) {
            _toastEvents.tryEmit("${qtyToAdd}x Combo '${combo.name}' insertado al carrito")
        } else {
            _toastEvents.tryEmit("Combo '${combo.name}' insertado al carrito")
        }
    }

    fun updateCartItemQuantity(index: Int, newQty: Double) {
        _cart.update { state ->
            if (index !in state.items.indices) return@update state
            if (newQty <= 0.0) {
                return@update state.copy(items = state.items.filterIndexed { i, _ -> i != index })
            }
            val updated = state.items.mapIndexed { idx, line ->
                if (idx == index) {
                    line.copy(quantity = newQty, totalUsd = roundUsd2(newQty * line.unitPriceUsd))
                } else line
            }
            state.copy(items = updated)
        }
    }

    fun toggleCartItemRetailMode(index: Int) {
        _cart.update { state ->
            val line = state.items.getOrNull(index) ?: return@update state
            val prod = products.value.firstOrNull { it.id == line.productId } ?: return@update state
            val nextRetail = !line.retailMode
            val newUnit = if (nextRetail && prod.retailPriceUsd > 0.0) prod.retailPriceUsd else prod.salePriceUsd
            val updated = state.items.mapIndexed { idx, item ->
                if (idx == index) {
                    item.copy(
                        retailMode = nextRetail,
                        description = prod.description + if (nextRetail) " (Detal)" else "",
                        unitPriceUsd = newUnit,
                        totalUsd = roundUsd2(item.quantity * newUnit)
                    )
                } else item
            }
            state.copy(items = updated)
        }
    }

    fun updateCartItemTotalBs(index: Int, newTotalBs: Long) {
        val emp = activeEmployee.value
        if (emp?.role != EmployeeRole.ADMIN.name) {
            _toastEvents.tryEmit("Solo un Administrador puede editar precios directamente. Usa Descuento (PIN).")
            return
        }
        val rate = resolveCartBcvRate().coerceAtLeast(0.01)
        _cart.update { state ->
            val line = state.items.getOrNull(index) ?: return@update state
            val newTotalUsd = roundUsd2(newTotalBs.toDouble() / rate)
            val newUnitUsd = if (line.quantity > 0.0) newTotalUsd / line.quantity else newTotalUsd
            val updated = state.items.mapIndexed { idx, item ->
                if (idx == index) {
                    item.copy(unitPriceUsd = newUnitUsd, totalUsd = newTotalUsd)
                } else item
            }
            state.copy(items = updated)
        }
    }

    fun applyCartDiscount(
        amountInput: Double,
        currency: String,
        reason: String,
        employeePin: String
    ): Boolean {
        val emp = activeEmployee.value
        if (emp == null) {
            _toastEvents.tryEmit("Selecciona un usuario/cajero activo en Caja")
            return false
        }
        if (employeePin.isBlank() || emp.pin != employeePin) {
            _toastEvents.tryEmit("PIN incorrecto para ${emp.name}")
            return false
        }
        val rate = resolveCartBcvRate().coerceAtLeast(0.01)
        val totals = computeTotals(_cart.value, rate)
        if (totals.grossOpTotalUsd <= 0.005) {
            _toastEvents.tryEmit("Agrega productos antes de aplicar un descuento")
            return false
        }
        if (amountInput <= 0.0) {
            _toastEvents.tryEmit("El descuento debe ser mayor a cero")
            return false
        }
        val rawDiscountUsd = if (currency == "BS") roundUsd2(amountInput / rate) else roundUsd2(amountInput)
        if (rawDiscountUsd > totals.grossOpTotalUsd + 0.005) {
            _toastEvents.tryEmit("El descuento no puede superar el subtotal ($${String.format(Locale.US, "%.2f", totals.grossOpTotalUsd)})")
            return false
        }
        val appliedUsd = roundUsd2(rawDiscountUsd.coerceIn(0.0, totals.grossOpTotalUsd))
        val cleanReason = reason.trim().ifBlank { "Descuento autorizado en caja" }.take(200)
        val roleLabel = EmployeeRole.fromRaw(emp.role).label
        _cart.update {
            it.copy(
                discountUsd = appliedUsd,
                discountReason = cleanReason,
                discountAuthorizedById = emp.id,
                discountAuthorizedByName = emp.name,
                discountAuthorizedByRole = roleLabel
            )
        }
        _toastEvents.tryEmit("Descuento aplicado (-$${String.format(Locale.US, "%.2f", appliedUsd)}) por ${emp.name}")
        return true
    }

    fun clearCartDiscount() {
        _cart.update {
            it.copy(
                discountUsd = 0.0,
                discountReason = "",
                discountAuthorizedById = "",
                discountAuthorizedByName = "",
                discountAuthorizedByRole = ""
            )
        }
        _toastEvents.tryEmit("Descuento retirado")
    }

    fun removeCartItem(index: Int) {
        _cart.update { state ->
            state.copy(items = state.items.filterIndexed { i, _ -> i != index })
        }
    }

    fun selectCartCustomer(customer: CustomerEntity?) {
        _cart.update {
            val customerChanged = customer?.id != it.selectedCustomer?.id
            it.copy(
                selectedCustomer = customer,
                loadedDebtUsd = if (customer == null || customerChanged) 0.0 else it.loadedDebtUsd,
                debtLines = if (customer == null || customerChanged) emptyList() else it.debtLines,
                manualCreditEntries = if (customer == null || customerChanged) emptyList() else it.manualCreditEntries,
                targetCreditTxIds = if (customer == null || customerChanged) emptyList() else it.targetCreditTxIds,
                manualDebtUsd = if (customer == null || customerChanged) 0.0 else it.manualDebtUsd,
                deliveryAddress = if (customer != null && it.deliveryAddress.isBlank()) customer.address else it.deliveryAddress
            )
        }
    }

    fun loadCustomerDebtIntoCart(targetInvoiceId: String? = null) {
        val c = _cart.value.selectedCustomer ?: return
        val load = buildDebtCollectionLoad(c, transactions.value, targetInvoiceId)
        val totalToLoad = roundUsd2(
            load.productLines.sumOf { it.totalUsd } +
                load.manualCreditEntries.sumOf { it.remainingUsd } +
                load.legacyManualDebtUsd
        )
        if (totalToLoad <= 0.005) {
            _toastEvents.tryEmit("${c.name} no posee deuda pendiente")
            return
        }
        val txIds = (load.productLines.map { it.sourceTxId } + load.manualCreditEntries.map { it.txId }).distinct()
        _cart.update {
            it.copy(
                debtLines = load.productLines,
                manualCreditEntries = load.manualCreditEntries,
                targetCreditTxIds = txIds,
                manualDebtUsd = load.legacyManualDebtUsd,
                loadedDebtUsd = totalToLoad
            )
        }
        if (targetInvoiceId != null) {
            val invLabel = load.productLines.firstOrNull()?.sourceControlLabel
                ?: load.manualCreditEntries.firstOrNull()?.controlLabel.orEmpty()
            _toastEvents.tryEmit("Crédito $invLabel cargado: $${String.format(Locale.US, "%.2f", totalToLoad)}")
        } else if (load.productLines.isEmpty() && load.manualCreditEntries.isNotEmpty()) {
            _toastEvents.tryEmit("Crédito manual cargado: $${String.format(Locale.US, "%.2f", totalToLoad)}")
        } else {
            _toastEvents.tryEmit("Deuda cargada: $${String.format(Locale.US, "%.2f", totalToLoad)} (${load.productLines.size} ítem(s))")
        }
    }

    fun loadCustomerForCreditCollection(customer: CustomerEntity, targetInvoiceId: String? = null) {
        val load = buildDebtCollectionLoad(customer, transactions.value, targetInvoiceId)
        val totalToLoad = roundUsd2(
            load.productLines.sumOf { it.totalUsd } +
                load.manualCreditEntries.sumOf { it.remainingUsd } +
                load.legacyManualDebtUsd
        )
        val txIds = (load.productLines.map { it.sourceTxId } + load.manualCreditEntries.map { it.txId }).distinct()
        _cart.value = PosCartState(
            selectedCustomer = customer,
            debtLines = load.productLines,
            manualCreditEntries = load.manualCreditEntries,
            targetCreditTxIds = txIds,
            manualDebtUsd = load.legacyManualDebtUsd,
            loadedDebtUsd = totalToLoad,
            deliveryAddress = customer.address
        )
        if (totalToLoad > 0.005) {
            if (targetInvoiceId != null) {
                val invLabel = load.productLines.firstOrNull()?.sourceControlLabel
                    ?: load.manualCreditEntries.firstOrNull()?.controlLabel.orEmpty()
                _toastEvents.tryEmit("Crédito $invLabel de ${customer.name} cargado en Caja ($${String.format(Locale.US, "%.2f", totalToLoad)})")
            } else {
                _toastEvents.tryEmit("Deuda total de ${customer.name} cargada en Caja ($${String.format(Locale.US, "%.2f", totalToLoad)})")
            }
        }
    }

    fun updateDebtCartLineQuantity(index: Int, newQty: Double) {
        _cart.update { state ->
            val line = state.debtLines.getOrNull(index) ?: return@update state
            if (newQty <= 0.0001) {
                val filtered = state.debtLines.filterIndexed { i, _ -> i != index }
                val newDebt = roundUsd2(
                    filtered.sumOf { it.totalUsd } +
                        state.manualCreditEntries.sumOf { it.remainingUsd } +
                        state.manualDebtUsd
                )
                return@update state.copy(
                    debtLines = filtered,
                    targetCreditTxIds = (filtered.map { it.sourceTxId } + state.manualCreditEntries.map { it.txId }).distinct(),
                    loadedDebtUsd = newDebt
                )
            }
            val cleanRequested = roundQty(newQty, line.soldByWeight)
            val clampedQty = if (cleanRequested > line.originalRemainingQty + 0.0005) {
                _toastEvents.tryEmit("La cantidad no puede superar el saldo adeudado (${line.originalRemainingQty})")
                line.originalRemainingQty
            } else {
                cleanRequested
            }
            val newTotal = if (abs(clampedQty - line.originalRemainingQty) < 0.0005) {
                line.originalRemainingUsd
            } else {
                roundUsd2((clampedQty * line.unitPriceUsd).coerceIn(0.0, line.originalRemainingUsd))
            }
            val updated = state.debtLines.mapIndexed { idx, item ->
                if (idx == index) item.copy(quantity = clampedQty, totalUsd = newTotal) else item
            }
            val newDebt = roundUsd2(
                updated.sumOf { it.totalUsd } +
                    state.manualCreditEntries.sumOf { it.remainingUsd } +
                    state.manualDebtUsd
            )
            state.copy(
                debtLines = updated,
                targetCreditTxIds = (updated.map { it.sourceTxId } + state.manualCreditEntries.map { it.txId }).distinct(),
                loadedDebtUsd = newDebt
            )
        }
    }

    fun removeDebtCartLine(index: Int) {
        _cart.update { state ->
            if (index !in state.debtLines.indices) return@update state
            val remaining = state.debtLines.filterIndexed { i, _ -> i != index }
            val newDebt = roundUsd2(
                remaining.sumOf { it.totalUsd } +
                    state.manualCreditEntries.sumOf { it.remainingUsd } +
                    state.manualDebtUsd
            )
            state.copy(
                debtLines = remaining,
                targetCreditTxIds = (remaining.map { it.sourceTxId } + state.manualCreditEntries.map { it.txId }).distinct(),
                loadedDebtUsd = newDebt
            )
        }
    }

    fun removeManualCreditFromCart(txId: String) {
        _cart.update { state ->
            val remainingManual = state.manualCreditEntries.filterNot { it.txId == txId }
            val newDebt = roundUsd2(
                state.debtLines.sumOf { it.totalUsd } +
                    remainingManual.sumOf { it.remainingUsd } +
                    state.manualDebtUsd
            )
            state.copy(
                manualCreditEntries = remainingManual,
                targetCreditTxIds = (state.debtLines.map { it.sourceTxId } + remainingManual.map { it.txId }).distinct(),
                loadedDebtUsd = newDebt
            )
        }
    }

    fun setDelivery(enabled: Boolean, address: String, feeInput: String, currency: String) {
        _cart.update {
            it.copy(
                deliveryEnabled = enabled,
                deliveryAddress = address,
                deliveryFeeInput = feeInput,
                deliveryCurrency = currency
            )
        }
    }

    fun setAdvanceBs(input: String) {
        _cart.update { it.copy(advanceBsInput = input) }
    }

    fun addPaymentSplit(method: PaymentMethodType, bank: String, reference: String, amount: Double) {
        if (amount <= 0.0) return
        if (method == PaymentMethodType.POS_BS && bank.isNotBlank()) {
            viewModelScope.launch { prefsStore.setLastPosBank(bank) }
        }
        if (method == PaymentMethodType.PAGO_MOVIL && bank.isNotBlank()) {
            viewModelScope.launch { prefsStore.setLastPagoMovilBank(bank) }
        }
        _cart.update {
            it.copy(
                payments = it.payments + PaymentSplit(
                    method = method.name,
                    bank = if (method.needsBank) bank else "",
                    reference = reference.trim(),
                    amountOriginal = amount,
                    currency = method.currency
                )
            )
        }
    }

    fun removePaymentSplit(index: Int) {
        _cart.update { it.copy(payments = it.payments.filterIndexed { i, _ -> i != index }) }
    }

    fun addChangeSplit(method: ChangeMethodType, reference: String, amount: Double) {
        if (amount <= 0.0) return
        _cart.update {
            it.copy(
                changes = it.changes + ChangeSplit(
                    method = method.name,
                    reference = reference.trim(),
                    amountOriginal = amount,
                    currency = method.currency
                )
            )
        }
    }

    fun removeChangeSplit(index: Int) {
        _cart.update { it.copy(changes = it.changes.filterIndexed { i, _ -> i != index }) }
    }

    fun setCartInvoiceDate(dateKey: String?) {
        val todayKey = dateKeyFmt.format(Date())
        val clean = dateKey?.trim()?.takeIf { it.length == 10 && it != todayKey }
        _cart.update { it.copy(customDateKey = clean) }
    }

    fun hasClosingRateForDateKey(dateKey: String): Boolean {
        val closing = dailyClosings.value.firstOrNull { it.dateKey == dateKey }
        return closing != null && closing.bcvRate > 0.0
    }

    fun resolveBcvRateForDateKey(dateKey: String): Double {
        val todayKey = dateKeyFmt.format(Date())
        if (dateKey.isBlank() || dateKey == todayKey) return prefs.value.bcvRate
        val closingRate = dailyClosings.value.firstOrNull { it.dateKey == dateKey }?.bcvRate?.takeIf { it > 0.0 }
        if (closingRate != null) return closingRate
        val txRate = transactions.value.firstOrNull { it.dateKey == dateKey }?.bcvRate?.takeIf { it > 0.0 }
        if (txRate != null) return txRate
        val expRate = expenses.value.firstOrNull { it.dateKey == dateKey }?.bcvRate?.takeIf { it > 0.0 }
        if (expRate != null) return expRate
        return prefs.value.bcvRate
    }

    fun resolveCartBcvRate(c: PosCartState = _cart.value): Double {
        val dk = c.customDateKey
        return if (dk.isNullOrBlank()) prefs.value.bcvRate else resolveBcvRateForDateKey(dk)
    }

    private fun combineDateKeyWithCurrentTime(dateKey: String?): Pair<String, Long> {
        val now = System.currentTimeMillis()
        val todayKey = dateKeyFmt.format(Date(now))
        val targetKey = dateKey?.trim()?.takeIf { it.length == 10 } ?: todayKey
        if (targetKey == todayKey) return todayKey to now
        val parsed = runCatching { dateKeyFmt.parse(targetKey) }.getOrNull() ?: return todayKey to now
        val nowCal = Calendar.getInstance().apply { timeInMillis = now }
        val targetCal = Calendar.getInstance().apply {
            time = parsed
            set(Calendar.HOUR_OF_DAY, nowCal.get(Calendar.HOUR_OF_DAY))
            set(Calendar.MINUTE, nowCal.get(Calendar.MINUTE))
            set(Calendar.SECOND, nowCal.get(Calendar.SECOND))
            set(Calendar.MILLISECOND, nowCal.get(Calendar.MILLISECOND))
        }
        val combined = minOf(targetCal.timeInMillis, now)
        return targetKey to combined
    }

    fun clearCart() {
        _cart.value = PosCartState()
    }

    fun saveCurrentAsHeldInvoice(label: String) {
        val biz = activeBusiness.value ?: return
        val c = _cart.value
        if (c.items.isEmpty() && (c.advanceBsInput.toDoubleOrNull() ?: 0.0) <= 0.0) {
            _toastEvents.tryEmit("Agrega productos antes de pausar la factura")
            return
        }
        viewModelScope.launch {
            val held = HeldInvoiceEntity(
                id = newChemaId("held"),
                businessId = biz.id,
                label = label.ifBlank { c.selectedCustomer?.name ?: "Factura en espera" },
                customerId = c.selectedCustomer?.id.orEmpty(),
                customerName = c.selectedCustomer?.name.orEmpty(),
                deliveryEnabled = c.deliveryEnabled,
                deliveryAddress = c.deliveryAddress,
                deliveryFeeUsd = computeDeliveryFeeUsd(c, resolveCartBcvRate(c)),
                advanceBs = c.advanceBsInput.toDoubleOrNull() ?: 0.0,
                items = c.items
            )
            repo.saveHeldInvoice(held, activeUid)
            _cart.value = PosCartState()
            _toastEvents.tryEmit("Factura guardada en espera")
        }
    }

    fun restoreHeldInvoice(held: HeldInvoiceEntity) {
        val cust = customers.value.firstOrNull { it.id == held.customerId }
        _cart.value = PosCartState(
            items = held.items,
            selectedCustomer = cust,
            deliveryEnabled = held.deliveryEnabled,
            deliveryAddress = held.deliveryAddress,
            deliveryFeeInput = if (held.deliveryFeeUsd > 0) String.format(Locale.US, "%.2f", held.deliveryFeeUsd) else "",
            deliveryCurrency = "USD",
            advanceBsInput = if (held.advanceBs > 0) held.advanceBs.toLong().toString() else ""
        )
        viewModelScope.launch { repo.deleteHeldInvoice(held.id, activeUid) }
        _toastEvents.tryEmit("Factura '${held.label}' cargada en Caja")
    }

    fun deleteHeldInvoice(id: String) {
        viewModelScope.launch { repo.deleteHeldInvoice(id, activeUid) }
    }

    // --- Totals & Master Processing Engine ---
    fun computeDeliveryFeeUsd(c: PosCartState, rate: Double): Double {
        if (!c.deliveryEnabled) return 0.0
        val raw = c.deliveryFeeInput.replace(",", ".").toDoubleOrNull() ?: 0.0
        if (raw <= 0.0) return 0.0
        return if (c.deliveryCurrency == "BS") roundUsd2(raw / rate.coerceAtLeast(0.01)) else roundUsd2(raw)
    }

    fun computeTotals(c: PosCartState, rate: Double): PosTotals {
        val itemsSubUsd = roundUsd2(c.items.sumOf { it.totalUsd })
        val deliveryUsd = computeDeliveryFeeUsd(c, rate)
        val advanceRawBs = (c.advanceBsInput.replace(",", ".").toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
        val advanceTotalBs = if (advanceRawBs > 0.0) (advanceRawBs * 1.10).roundToLong().toDouble() else 0.0
        val advanceUsd = if (advanceTotalBs > 0.0) roundUsd2(advanceTotalBs / rate.coerceAtLeast(0.01)) else 0.0

        val grossOpTotalUsd = roundUsd2(itemsSubUsd + deliveryUsd + advanceUsd)
        val discountUsd = roundUsd2(c.discountUsd.coerceIn(0.0, grossOpTotalUsd))
        val currentOpTotalUsd = roundUsd2((grossOpTotalUsd - discountUsd).coerceAtLeast(0.0))
        val grandTotalWithDebtUsd = roundUsd2(currentOpTotalUsd + c.loadedDebtUsd)
        val grandTotalBs = roundBs(grandTotalWithDebtUsd, rate)

        val paidUsdEq = roundUsd2(c.payments.sumOf {
            if (it.currency == "BS") it.amountOriginal / rate.coerceAtLeast(0.01) else it.amountOriginal
        })
        val changeUsdEq = roundUsd2(c.changes.sumOf {
            if (it.currency == "BS") it.amountOriginal / rate.coerceAtLeast(0.01) else it.amountOriginal
        })
        val netPaidUsd = roundUsd2((paidUsdEq - changeUsdEq).coerceAtLeast(0.0))
        val balanceUsd = roundUsd2(grandTotalWithDebtUsd - netPaidUsd)
        val balanceBs = if (balanceUsd >= 0) roundBs(balanceUsd, rate) else -roundBs(abs(balanceUsd), rate)

        return PosTotals(
            itemsSubtotalUsd = itemsSubUsd,
            deliveryUsd = deliveryUsd,
            advanceRawBs = advanceRawBs,
            advanceTotalBs = advanceTotalBs,
            advanceUsd = advanceUsd,
            grossOpTotalUsd = grossOpTotalUsd,
            discountUsd = discountUsd,
            currentOpTotalUsd = currentOpTotalUsd,
            loadedDebtUsd = c.loadedDebtUsd,
            grandTotalWithDebtUsd = grandTotalWithDebtUsd,
            grandTotalBs = grandTotalBs,
            paidUsdEquivalent = paidUsdEq,
            changeUsdEquivalent = changeUsdEq,
            netPaidUsd = netPaidUsd,
            balanceUsd = balanceUsd,
            balanceBs = balanceBs
        )
    }

    fun dismissPosPrompt() {
        _posPrompt.value = null
    }

    fun dismissCompletedTx() {
        _lastCompletedTx.value = null
    }

    fun openTransactionReceipt(tx: PosTransactionEntity) {
        _lastCompletedTx.value = tx
    }

    fun attemptProcessOperation(
        debtPriority: DebtPriorityChoice? = null,
        shortfallChoice: ShortfallChoice? = null
    ) {
        if (_isProcessingOperation.value) return
        val c = _cart.value
        val rate = resolveCartBcvRate(c)
        val totals = computeTotals(c, rate)

        if (totals.grandTotalWithDebtUsd <= 0.001) {
            _toastEvents.tryEmit("Agrega productos, avance o deuda para procesar")
            return
        }

        val hasLoadedDebt = totals.loadedDebtUsd > 0.005
        val hasNewOp = totals.currentOpTotalUsd > 0.005
        val isPartialMixed = hasLoadedDebt && hasNewOp && totals.netPaidUsd > 0.005 && totals.balanceUsd > 0.01

        if (isPartialMixed && debtPriority == null) {
            _posPrompt.value = PosDialogPrompt(needsDisambiguation = true, shortfallUsd = totals.balanceUsd)
            return
        }

        if (totals.balanceUsd > 0.01) {
            if (c.selectedCustomer == null) {
                _toastEvents.tryEmit("Falta saldo ($${String.format(Locale.US, "%.2f", totals.balanceUsd)}). Selecciona o crea un cliente para Crédito.")
                return
            }
            if (shortfallChoice == null) {
                _posPrompt.value = PosDialogPrompt(needsShortfallChoice = true, shortfallUsd = totals.balanceUsd)
                return
            }
        }

        _posPrompt.value = null
        commitOperation(
            debtPriority = debtPriority ?: DebtPriorityChoice.PRIOR_DEBT_FIRST,
            shortfallChoice = shortfallChoice ?: ShortfallChoice.LEAVE_AS_CREDIT
        )
    }

    private fun commitOperation(
        debtPriority: DebtPriorityChoice,
        shortfallChoice: ShortfallChoice
    ) {
        if (_isProcessingOperation.value) return
        val biz = activeBusiness.value ?: return
        val emp = activeEmployee.value
        val c = _cart.value
        val rate = resolveCartBcvRate(c)
        val t = computeTotals(c, rate)

        _isProcessingOperation.value = true
        viewModelScope.launch {
            try {
            val (effectiveDateKey, effectiveCreatedAt) = combineDateKeyWithCurrentTime(c.customDateKey)
            val control = biz.nextControlNumber

            var appliedToDebtUsd = 0.0
            var appliedToNewOpUsd = 0.0

            if (t.loadedDebtUsd > 0.005 && t.currentOpTotalUsd > 0.005) {
                if (debtPriority == DebtPriorityChoice.PRIOR_DEBT_FIRST) {
                    appliedToDebtUsd = minOf(t.netPaidUsd, t.loadedDebtUsd)
                    appliedToNewOpUsd = minOf((t.netPaidUsd - appliedToDebtUsd).coerceAtLeast(0.0), t.currentOpTotalUsd)
                } else {
                    appliedToNewOpUsd = minOf(t.netPaidUsd, t.currentOpTotalUsd)
                    appliedToDebtUsd = minOf((t.netPaidUsd - appliedToNewOpUsd).coerceAtLeast(0.0), t.loadedDebtUsd)
                }
            } else if (t.loadedDebtUsd > 0.005) {
                appliedToDebtUsd = minOf(t.netPaidUsd, t.loadedDebtUsd)
            } else {
                appliedToNewOpUsd = minOf(t.netPaidUsd, t.currentOpTotalUsd)
            }

            val isForgiven = shortfallChoice == ShortfallChoice.FORGIVE_DEBT
            val forgivenTotal = if (isForgiven && t.balanceUsd > 0.01) t.balanceUsd else 0.0
            val newCreditFromOp = if (!isForgiven) roundUsd2((t.currentOpTotalUsd - appliedToNewOpUsd).coerceAtLeast(0.0)) else 0.0

            val txType = when {
                t.loadedDebtUsd > 0.005 && t.currentOpTotalUsd <= 0.005 -> TransactionType.CREDIT_PAYMENT
                t.advanceTotalBs > 0.0 && c.items.isEmpty() && newCreditFromOp > 0.01 -> TransactionType.CREDIT_ADVANCE
                t.advanceTotalBs > 0.0 && c.items.isEmpty() -> TransactionType.ADVANCE
                newCreditFromOp > 0.01 && t.advanceTotalBs > 0.0 -> TransactionType.CREDIT_ADVANCE
                newCreditFromOp > 0.01 -> TransactionType.CREDIT
                else -> TransactionType.SALE
            }

            val controlLabel = "#${control}${txType.suffix}"
            val paymentSummaryLabel = c.payments.joinToString(", ") { p ->
                val mLbl = PaymentMethodType.fromRaw(p.method).label
                val bk = if (p.bank.isNotBlank()) " (${p.bank})" else ""
                val rf = if (p.reference.isNotBlank()) " #${p.reference}" else ""
                "$mLbl$bk ${String.format(Locale.US, "%.2f", p.amountOriginal)} ${p.currency}$rf"
            }.take(140)

            val amountToSettleDebt = if (appliedToDebtUsd > 0.005 || isForgiven) {
                if (isForgiven) roundUsd2(appliedToDebtUsd + forgivenTotal) else appliedToDebtUsd
            } else 0.0

            val debtAllocation = if (c.selectedCustomer != null && amountToSettleDebt > 0.005) {
                allocateCreditPayment(
                    openTxs = customerOpenCreditTransactions(c.selectedCustomer.id, transactions.value),
                    debtLinesInCart = c.debtLines,
                    targetCreditTxIds = c.targetCreditTxIds,
                    amountToApplyUsd = amountToSettleDebt,
                    paymentControlLabel = controlLabel,
                    paymentSummaryLabel = paymentSummaryLabel,
                    nowMillis = System.currentTimeMillis()
                )
            } else null

            val manualEntryTxIds = c.manualCreditEntries.map { it.txId }.toSet()
            val txItems = if (txType == TransactionType.CREDIT_PAYMENT) {
                debtAllocation?.coveredLineDetails
                    ?.filter { it.sourceTxId !in manualEntryTxIds }
                    ?.map { it.toCartLineItem() }
                    .orEmpty()
            } else {
                c.items
            }
            val creditSourceTxId = if (txType == TransactionType.CREDIT_PAYMENT) {
                when {
                    c.targetCreditTxIds.size == 1 -> c.targetCreditTxIds.first()
                    debtAllocation?.invoiceResults?.size == 1 -> debtAllocation.invoiceResults.first().originalTx.id
                    else -> ""
                }
            } else ""

            val settledManualNotes = c.manualCreditEntries
                .filter { entry -> debtAllocation?.updatedTransactionsMap?.containsKey(entry.txId) == true }
                .joinToString("; ") { "${it.controlLabel}: ${it.description}" }

            val tx = PosTransactionEntity(
                id = newChemaId("tx"),
                businessId = biz.id,
                controlNumber = control,
                suffix = txType.suffix,
                txType = txType.name,
                employeeId = emp?.id.orEmpty(),
                employeeName = emp?.name ?: "Caja",
                customerId = c.selectedCustomer?.id.orEmpty(),
                customerName = c.selectedCustomer?.name.orEmpty(),
                customerDocId = c.selectedCustomer?.docId.orEmpty(),
                bcvRate = rate,
                deliveryEnabled = c.deliveryEnabled,
                deliveryAddress = c.deliveryAddress.trim(),
                deliveryFeeUsd = t.deliveryUsd,
                advanceAmountBs = t.advanceRawBs,
                advanceTotalBs = t.advanceTotalBs,
                subtotalUsd = t.grossOpTotalUsd,
                discountUsd = t.discountUsd,
                discountReason = c.discountReason,
                discountAuthorizedById = c.discountAuthorizedById,
                discountAuthorizedByName = c.discountAuthorizedByName,
                discountAuthorizedByRole = c.discountAuthorizedByRole,
                totalUsd = if (txType == TransactionType.CREDIT_PAYMENT) roundUsd2(appliedToDebtUsd + forgivenTotal) else t.currentOpTotalUsd,
                totalBs = if (txType == TransactionType.CREDIT_PAYMENT) roundBs(appliedToDebtUsd + forgivenTotal, rate) else roundBs(t.currentOpTotalUsd, rate),
                paidUsdEquivalent = t.netPaidUsd,
                creditRemainingUsd = newCreditFromOp,
                creditPaid = newCreditFromOp <= 0.01,
                forgivenUsd = forgivenTotal,
                items = txItems,
                payments = c.payments,
                changes = c.changes,
                notes = buildString {
                    if (c.notes.isNotBlank()) append(c.notes)
                    if (settledManualNotes.isNotBlank()) {
                        if (isNotEmpty()) append(" | ")
                        append("Concepto: $settledManualNotes")
                    }
                    if (appliedToDebtUsd > 0.005) {
                        if (isNotEmpty()) append(" | ")
                        append("Abono deuda previa: $${String.format(Locale.US, "%.2f", appliedToDebtUsd)}")
                    }
                    debtAllocation?.summaryNote?.takeIf { it.isNotBlank() }?.let { note ->
                        if (isNotEmpty()) append(" | ")
                        append("Facturas: $note")
                    }
                    if (isForgiven && forgivenTotal > 0.005) {
                        if (isNotEmpty()) append(" | ")
                        append("Deuda perdonada: $${String.format(Locale.US, "%.2f", forgivenTotal)}")
                    }
                }.take(500),
                dateKey = effectiveDateKey,
                sourceTxId = creditSourceTxId,
                createdAtMillis = effectiveCreatedAt,
                updatedAtMillis = System.currentTimeMillis()
            )

            repo.saveTransaction(tx, activeUid)

            // Deduct stock ONLY for newly sold items in c.items (never double-deduct debtLines!),
            // aggregating by productId so combos + loose items deduct exact totals cleanly.
            computeCartStockDeltas(c.items).forEach { (productId, totalQtyToDeduct) ->
                val prod = repo.getProductById(productId)
                if (prod != null) {
                    val nextStock = roundComboQty(prod.stock - totalQtyToDeduct)
                    repo.saveProduct(prod.copy(stock = nextStock), activeUid)
                }
            }

            // Persist targeted/settled credit transactions and recompute true accumulated customer debt
            c.selectedCustomer?.let { cust ->
                debtAllocation?.updatedTransactionsMap?.values?.forEach { updatedOldTx ->
                    repo.saveTransaction(updatedOldTx, activeUid)
                }

                val updatedCustomerTxs = transactions.value
                    .filter { it.customerId == cust.id }
                    .map { debtAllocation?.updatedTransactionsMap?.get(it.id) ?: it } +
                    (if (newCreditFromOp > 0.01) listOf(tx) else emptyList())

                val remainingInvoicesDebt = roundUsd2(
                    customerOpenCreditTransactions(cust.id, updatedCustomerTxs).sumOf { it.creditRemainingUsd }
                )
                val remainingManual = if (c.manualDebtUsd > 0.005) {
                    val usedOnManual = (amountToSettleDebt - (debtAllocation?.totalAppliedToInvoicesUsd ?: 0.0)).coerceAtLeast(0.0)
                    roundUsd2((c.manualDebtUsd - usedOnManual).coerceAtLeast(0.0))
                } else 0.0

                val newCustomerDebt = roundUsd2((remainingInvoicesDebt + remainingManual).coerceAtLeast(0.0))
                repo.saveCustomer(cust.copy(pendingDebtUsd = newCustomerDebt), activeUid)
            }

            // Advance control number
            repo.saveBusiness(biz.copy(nextControlNumber = control + 1L), activeUid)
            _cart.value = PosCartState()
            _lastCompletedTx.value = tx
            _toastEvents.tryEmit("Operación #${control}${txType.suffix} procesada")
            } finally {
                _isProcessingOperation.value = false
            }
        }
    }

    fun processSpecialMovement(isWaste: Boolean, reasonNote: String) {
        val biz = activeBusiness.value ?: return
        val emp = activeEmployee.value
        val c = _cart.value
        if (c.items.isEmpty()) {
            _toastEvents.tryEmit("Agrega productos al carrito para registrar ${if (isWaste) "Merma" else "Devolución"}")
            return
        }
        val rate = resolveCartBcvRate(c)
        val totalUsd = roundUsd2(c.items.sumOf { it.totalUsd })
        val txType = if (isWaste) TransactionType.WASTE else TransactionType.RETURN

        viewModelScope.launch {
            val (effectiveDateKey, effectiveCreatedAt) = combineDateKeyWithCurrentTime(c.customDateKey)
            val control = biz.nextControlNumber
            val tx = PosTransactionEntity(
                id = newChemaId("tx"),
                businessId = biz.id,
                controlNumber = control,
                suffix = txType.suffix,
                txType = txType.name,
                employeeId = emp?.id.orEmpty(),
                employeeName = emp?.name ?: "Admin",
                customerId = c.selectedCustomer?.id.orEmpty(),
                customerName = c.selectedCustomer?.name.orEmpty(),
                customerDocId = c.selectedCustomer?.docId.orEmpty(),
                bcvRate = rate,
                subtotalUsd = totalUsd,
                totalUsd = totalUsd,
                totalBs = roundBs(totalUsd, rate),
                paidUsdEquivalent = 0.0,
                creditRemainingUsd = 0.0,
                creditPaid = true,
                items = c.items,
                notes = reasonNote.ifBlank { txType.label },
                dateKey = effectiveDateKey,
                createdAtMillis = effectiveCreatedAt,
                updatedAtMillis = System.currentTimeMillis()
            )
            repo.saveTransaction(tx, activeUid)

            computeCartStockDeltas(c.items).forEach { (productId, totalQty) ->
                val prod = repo.getProductById(productId)
                if (prod != null) {
                    val nextStock = if (isWaste) {
                        roundComboQty(prod.stock - totalQty)
                    } else {
                        roundComboQty(prod.stock + totalQty)
                    }
                    repo.saveProduct(prod.copy(stock = nextStock), activeUid)
                }
            }
            repo.saveBusiness(biz.copy(nextControlNumber = control + 1L), activeUid)
            _cart.value = PosCartState()
            _lastCompletedTx.value = tx
            _toastEvents.tryEmit("${txType.label} #${control}${txType.suffix} registrada")
        }
    }

    fun computeReturnableQuantities(originalTx: PosTransactionEntity): Map<Int, Double> {
        val priorReturns = transactions.value.filter {
            it.txType == TransactionType.RETURN.name && it.sourceTxId == originalTx.id
        }
        val returnedByKey = mutableMapOf<String, Double>()
        priorReturns.forEach { ret ->
            ret.items.forEach { item ->
                val key = "${item.productId}|${item.retailMode}|${item.description}"
                returnedByKey[key] = (returnedByKey[key] ?: 0.0) + item.quantity
            }
        }
        val remainingReturned = returnedByKey.toMutableMap()
        val result = mutableMapOf<Int, Double>()
        originalTx.items.forEachIndexed { idx, line ->
            val key = "${line.productId}|${line.retailMode}|${line.description}"
            val already = remainingReturned[key] ?: 0.0
            val avail = (line.quantity - already).coerceAtLeast(0.0)
            val consumed = minOf(line.quantity, already)
            remainingReturned[key] = (already - consumed).coerceAtLeast(0.0)
            result[idx] = roundQty(avail, line.soldByWeight)
        }
        return result
    }

    fun processReturnFromInvoice(
        originalTx: PosTransactionEntity,
        lineReturnQtys: Map<Int, Double>,
        reasonNote: String
    ) {
        val biz = activeBusiness.value ?: return
        val emp = activeEmployee.value
        val availableMap = computeReturnableQuantities(originalTx)

        val returnLines = mutableListOf<CartLineItem>()
        lineReturnQtys.forEach { (idx, reqQty) ->
            val line = originalTx.items.getOrNull(idx) ?: return@forEach
            val maxAvail = availableMap[idx] ?: 0.0
            val clamped = reqQty.coerceAtLeast(0.0).coerceAtMost(maxAvail)
            if (clamped > 0.0001) {
                val cleanQty = roundQty(clamped, line.soldByWeight)
                returnLines.add(
                    line.copy(
                        quantity = cleanQty,
                        totalUsd = roundUsd2(cleanQty * line.unitPriceUsd)
                    )
                )
            }
        }
        if (returnLines.isEmpty()) {
            _toastEvents.tryEmit("Selecciona al menos una cantidad válida a devolver")
            return
        }

        val rate = prefs.value.bcvRate.coerceAtLeast(0.01)
        val totalUsd = roundUsd2(returnLines.sumOf { it.totalUsd })
        val totalBs = roundBs(totalUsd, rate)

        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val control = biz.nextControlNumber
            val noteText = buildString {
                append("Devolución de Fac #${originalTx.controlNumber}${originalTx.suffix}")
                if (reasonNote.isNotBlank()) append(" · ${reasonNote.trim()}")
            }
            val tx = PosTransactionEntity(
                id = newChemaId("tx"),
                businessId = biz.id,
                controlNumber = control,
                suffix = TransactionType.RETURN.suffix,
                txType = TransactionType.RETURN.name,
                employeeId = emp?.id.orEmpty(),
                employeeName = emp?.name ?: "Admin",
                customerId = originalTx.customerId,
                customerName = originalTx.customerName,
                customerDocId = originalTx.customerDocId,
                bcvRate = rate,
                subtotalUsd = totalUsd,
                totalUsd = totalUsd,
                totalBs = totalBs,
                paidUsdEquivalent = 0.0,
                creditRemainingUsd = 0.0,
                creditPaid = true,
                items = returnLines,
                notes = noteText,
                dateKey = dateKeyFmt.format(Date(now)),
                sourceTxId = originalTx.id,
                createdAtMillis = now
            )
            repo.saveTransaction(tx, activeUid)

            computeCartStockDeltas(returnLines).forEach { (productId, totalReturnQty) ->
                val prod = repo.getProductById(productId)
                if (prod != null) {
                    repo.saveProduct(prod.copy(stock = roundComboQty(prod.stock + totalReturnQty)), activeUid)
                }
            }

            repo.saveBusiness(biz.copy(nextControlNumber = control + 1L), activeUid)
            _lastCompletedTx.value = tx
            _toastEvents.tryEmit("Devolución #${control}_D registrada y reingresada al inventario")
        }
    }

    // --- Expenses & Daily Closing ---
    fun registerExpense(
        category: ExpenseCategory,
        description: String,
        currency: String,
        amountOriginal: Double,
        paymentMethod: String,
        reference: String,
        dateKey: String
    ) {
        val biz = activeBusiness.value ?: return
        if (description.isBlank() || amountOriginal <= 0.0) {
            _toastEvents.tryEmit("Completa descripción y monto válido")
            return
        }
        viewModelScope.launch {
            val cleanDateKey = dateKey.take(10).padEnd(10, '0')
            val (effectiveDateKey, effectiveCreatedAt) = combineDateKeyWithCurrentTime(cleanDateKey)
            val rate = resolveBcvRateForDateKey(effectiveDateKey).coerceAtLeast(0.01)
            val usd = if (currency == "BS") roundUsd2(amountOriginal / rate) else roundUsd2(amountOriginal)
            val bs = if (currency == "BS") amountOriginal.roundToLong() else roundBs(usd, rate)
            repo.saveExpense(
                ExpenseEntity(
                    id = newChemaId("exp"),
                    businessId = biz.id,
                    category = category.name,
                    description = description.trim(),
                    currency = currency,
                    amountOriginal = amountOriginal,
                    bcvRate = rate,
                    amountUsd = usd,
                    amountBs = bs,
                    paymentMethod = paymentMethod.trim().ifBlank { "Efectivo" },
                    reference = reference.trim(),
                    dateKey = effectiveDateKey,
                    createdAtMillis = effectiveCreatedAt,
                    updatedAtMillis = System.currentTimeMillis()
                ),
                activeUid
            )
            _toastEvents.tryEmit("Gasto registrado")
        }
    }

    fun deleteExpense(id: String) {
        viewModelScope.launch { repo.deleteExpense(id, activeUid) }
    }

    fun updateTransactionPayments(
        txId: String,
        updatedPayments: List<PaymentSplit>,
        adminPin: String,
        reasonNote: String
    ): Boolean {
        if (!verifyAdminPin(adminPin.trim())) {
            _toastEvents.tryEmit("Clave de administrador inválida")
            return false
        }
        val tx = transactions.value.firstOrNull { it.id == txId } ?: return false
        val cleanPayments = updatedPayments.filter { it.amountOriginal > 0.0 }.map { split ->
            val m = PaymentMethodType.fromRaw(split.method)
            split.copy(
                method = m.name,
                bank = if (m.needsBank) split.bank.trim() else "",
                reference = if (m.needsReference) split.reference.trim() else "",
                currency = m.currency
            )
        }
        if (cleanPayments.isEmpty() && tx.txType != TransactionType.CREDIT.name) {
            _toastEvents.tryEmit("Debe existir al menos un pago válido mayor a 0")
            return false
        }
        val rate = tx.bcvRate.coerceAtLeast(0.01)
        val paidUsd = roundUsd2(
            cleanPayments.sumOf { p ->
                if (p.currency.equals("BS", true)) p.amountOriginal / rate else p.amountOriginal
            }
        )
        val changeUsd = roundUsd2(
            tx.changes.sumOf { ch ->
                if (ch.currency.equals("BS", true)) ch.amountOriginal / rate else ch.amountOriginal
            }
        )
        val netPaidUsd = roundUsd2((paidUsd - changeUsd).coerceAtLeast(0.0))
        val newCreditRemaining = if (tx.txType == TransactionType.CREDIT_PAYMENT.name) {
            tx.creditRemainingUsd
        } else {
            roundUsd2((tx.totalUsd - netPaidUsd - tx.forgivenUsd).coerceAtLeast(0.0))
        }
        val auditTag = buildString {
            append("[Pago editado ")
            append(dateKeyFmt.format(Date()))
            if (reasonNote.isNotBlank()) append(": ${reasonNote.trim()}")
            append("]")
        }
        val updatedNotes = buildString {
            if (tx.notes.isNotBlank()) {
                append(tx.notes.trim())
                append(" | ")
            }
            append(auditTag)
        }.take(500)

        viewModelScope.launch {
            val updatedTx = tx.copy(
                payments = cleanPayments,
                paidUsdEquivalent = netPaidUsd,
                creditRemainingUsd = newCreditRemaining,
                creditPaid = newCreditRemaining <= 0.01,
                notes = updatedNotes,
                updatedAtMillis = System.currentTimeMillis()
            )
            repo.saveTransaction(updatedTx, activeUid)

            val deltaCredit = newCreditRemaining - tx.creditRemainingUsd
            if (tx.customerId.isNotBlank() && abs(deltaCredit) > 0.005) {
                customers.value.firstOrNull { it.id == tx.customerId }?.let { cust ->
                    val refreshedTxs = transactions.value.map { if (it.id == updatedTx.id) updatedTx else it }
                    val nextDebt = effectiveCustomerPendingDebtUsd(cust, refreshedTxs)
                    repo.saveCustomer(cust.copy(pendingDebtUsd = nextDebt), activeUid)
                }
            }
            _toastEvents.tryEmit("Pago de factura #${tx.controlNumber}${tx.suffix} actualizado")
        }
        return true
    }

    fun addClosingSupportPhoto(dateKey: String, path: String) {
        _closingPhotoDrafts.update { map ->
            val current = map[dateKey] ?: dailyClosings.value.firstOrNull { it.dateKey == dateKey }?.photoPaths ?: emptyList()
            map + (dateKey to (current + path))
        }
    }

    fun removeClosingSupportPhoto(dateKey: String, path: String) {
        _closingPhotoDrafts.update { map ->
            val current = map[dateKey] ?: dailyClosings.value.firstOrNull { it.dateKey == dateKey }?.photoPaths ?: emptyList()
            map + (dateKey to current.filterNot { it == path })
        }
    }

    fun computeDailySummary(dateKey: String): DailyClosingSummary {
        val rate = resolveBcvRateForDateKey(dateKey)
        val dayTxs = transactions.value.filter { it.dateKey == dateKey }
        val dayExps = expenses.value.filter { it.dateKey == dateKey }
        val financial = computePeriodFinancialSummary(
            transactions = dayTxs,
            expenses = dayExps,
            fallbackBcvRate = rate,
            periodLabel = dateKey
        )

        val saved = dailyClosings.value.firstOrNull { it.dateKey == dateKey }
        val photos = _closingPhotoDrafts.value[dateKey] ?: saved?.photoPaths ?: emptyList()

        return DailyClosingSummary(
            dateKey = dateKey,
            bcvRate = rate,
            dayTransactions = dayTxs,
            dayExpenses = dayExps,
            methodTotals = financial.methodTotals,
            methodBreakdowns = financial.methodBreakdowns,
            bankTotalsBs = financial.posBankTotalsBs,
            posBankBreakdowns = financial.posBankBreakdowns,
            pagoMovilBankTotalsBs = financial.pagoMovilBankTotalsBs,
            pagoMovilBankBreakdowns = financial.pagoMovilBankBreakdowns,
            totalProductsSoldUsd = financial.totalProductsSoldUsd,
            totalProductsSoldBs = financial.totalProductsSoldBs,
            totalIncomeUsd = financial.totalIncomeUsd,
            totalIncomeBs = financial.totalIncomeBs,
            totalChangeUsd = financial.totalChangeUsd,
            totalChangeBs = financial.totalChangeBs,
            totalExpensesUsd = financial.totalExpensesUsd,
            totalExpensesBs = financial.totalExpensesBs,
            netCashUsd = financial.netCashUsd,
            netCashBs = financial.netCashBs,
            photoPaths = photos,
            savedClosing = saved,
            totalIncomeBsExact = financial.totalIncomeBsExact,
            totalChangeBsExact = financial.totalChangeBsExact,
            netCashBsExact = financial.netCashBsExact
        )
    }

    fun saveDailyClosing(summary: DailyClosingSummary, notes: String): DailyClosingEntity? {
        val biz = activeBusiness.value ?: return null
        val closing = DailyClosingEntity(
            id = summary.savedClosing?.id ?: "close_${biz.id}_${summary.dateKey.replace("-", "")}",
            businessId = biz.id,
            dateKey = summary.dateKey,
            bcvRate = summary.bcvRate,
            totalIncomeUsd = summary.totalIncomeUsd,
            totalIncomeBs = summary.totalIncomeBs,
            totalChangeBs = summary.totalChangeBs,
            totalChangeUsd = summary.totalChangeUsd,
            totalExpensesUsd = summary.totalExpensesUsd,
            totalExpensesBs = summary.totalExpensesBs,
            netCashUsd = summary.netCashUsd,
            netCashBs = summary.netCashBs,
            photoPaths = summary.photoPaths,
            notes = notes.trim()
        )
        viewModelScope.launch {
            repo.saveDailyClosing(closing, activeUid)
            _toastEvents.tryEmit("Cierre diario ${summary.dateKey} guardado")
        }
        return closing
    }

    private fun roundQty(q: Double, byWeight: Boolean): Double =
        if (byWeight) kotlin.math.round(q * 1000.0) / 1000.0 else kotlin.math.round(q * 100.0) / 100.0

    class Factory(
        private val context: Context,
        private val userId: String?
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val appCtx = context.applicationContext
            val db = ChemaDatabase.getInstance(appCtx)
            val prefs = PreferencesStore(appCtx)
            val bcv = BcvService(appCtx, prefs)
            val remote = FirestoreSyncRepository(appCtx)
            val repo = ChemaRepository(db.chemaDao(), remote)
            return ChemaViewModel(appCtx, repo, prefs, bcv, userId) as T
        }
    }
}

data class PosTotals(
    val itemsSubtotalUsd: Double,
    val deliveryUsd: Double,
    val advanceRawBs: Double,
    val advanceTotalBs: Double,
    val advanceUsd: Double,
    val grossOpTotalUsd: Double,
    val discountUsd: Double,
    val currentOpTotalUsd: Double,
    val loadedDebtUsd: Double,
    val grandTotalWithDebtUsd: Double,
    val grandTotalBs: Long,
    val paidUsdEquivalent: Double,
    val changeUsdEquivalent: Double,
    val netPaidUsd: Double,
    val balanceUsd: Double,
    val balanceBs: Long
)

data class DailyClosingSummary(
    val dateKey: String,
    val bcvRate: Double,
    val dayTransactions: List<PosTransactionEntity>,
    val dayExpenses: List<ExpenseEntity>,
    val methodTotals: Map<String, Double>,
    val methodBreakdowns: List<MethodBreakdownEntry> = emptyList(),
    val bankTotalsBs: Map<String, Long>,
    val posBankBreakdowns: List<BankBreakdownEntry> = emptyList(),
    val pagoMovilBankTotalsBs: Map<String, Long> = emptyMap(),
    val pagoMovilBankBreakdowns: List<BankBreakdownEntry> = emptyList(),
    val totalProductsSoldUsd: Double = 0.0,
    val totalProductsSoldBs: Long = 0L,
    val totalIncomeUsd: Double,
    val totalIncomeBs: Long,
    val totalChangeUsd: Double,
    val totalChangeBs: Long,
    val totalExpensesUsd: Double,
    val totalExpensesBs: Long,
    val netCashUsd: Double,
    val netCashBs: Long,
    val photoPaths: List<String>,
    val savedClosing: DailyClosingEntity?,
    val totalIncomeBsExact: Double = totalIncomeBs.toDouble(),
    val totalChangeBsExact: Double = totalChangeBs.toDouble(),
    val netCashBsExact: Double = netCashBs.toDouble()
) {
    fun toPeriodFinancialSummary(): PeriodFinancialSummary =
        computePeriodFinancialSummary(
            transactions = dayTransactions,
            expenses = dayExpenses,
            fallbackBcvRate = bcvRate,
            periodLabel = dateKey
        )
}
