package com.example.data.repository

import android.util.Log
import com.example.data.local.ChemaDao
import com.example.data.model.BusinessProfileEntity
import com.example.data.model.ComboEntity
import com.example.data.model.CustomerEntity
import com.example.data.model.DailyClosingEntity
import com.example.data.model.EmployeeEntity
import com.example.data.model.ExpenseEntity
import com.example.data.model.HeldInvoiceEntity
import com.example.data.model.PosTransactionEntity
import com.example.data.model.ProductEntity
import com.example.data.model.ResetScope
import com.example.data.model.StockAdjustmentEntity
import com.example.data.model.SupplierEntity
import com.example.data.model.SupplierInvoiceEntity
import com.example.data.model.SupplierPaymentEntity
import com.example.data.remote.FirestoreSyncRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class ChemaRepository(
    private val dao: ChemaDao,
    private val remote: FirestoreSyncRepository
) {
    private var syncJobs: List<Job> = emptyList()

    fun observeBusinesses(): Flow<List<BusinessProfileEntity>> = dao.observeBusinesses()
    fun observeEmployees(businessId: String): Flow<List<EmployeeEntity>> = dao.observeEmployees(businessId)
    fun observeProducts(businessId: String): Flow<List<ProductEntity>> = dao.observeProducts(businessId)
    fun observeCombos(businessId: String): Flow<List<ComboEntity>> = dao.observeCombos(businessId)
    fun observeCustomers(businessId: String): Flow<List<CustomerEntity>> = dao.observeCustomers(businessId)
    fun observeTransactions(businessId: String): Flow<List<PosTransactionEntity>> = dao.observeTransactions(businessId)
    fun observeSupplierInvoices(businessId: String): Flow<List<SupplierInvoiceEntity>> = dao.observeSupplierInvoices(businessId)
    fun observeSupplierPayments(businessId: String): Flow<List<SupplierPaymentEntity>> = dao.observeSupplierPayments(businessId)
    fun observeExpenses(businessId: String): Flow<List<ExpenseEntity>> = dao.observeExpenses(businessId)
    fun observeDailyClosings(businessId: String): Flow<List<DailyClosingEntity>> = dao.observeDailyClosings(businessId)
    fun observeHeldInvoices(businessId: String): Flow<List<HeldInvoiceEntity>> = dao.observeHeldInvoices(businessId)
    fun observeStockAdjustments(businessId: String): Flow<List<StockAdjustmentEntity>> = dao.observeStockAdjustments(businessId)
    fun observeSuppliers(businessId: String): Flow<List<SupplierEntity>> = dao.observeSuppliers(businessId)

    fun startCloudSync(scope: CoroutineScope, userId: String) {
        stopCloudSync()
        if (userId.isBlank()) return
        syncJobs = listOf(
            scope.launch(Dispatchers.IO) {
                remote.observeBusinesses(userId)
                    .catch { e -> if (e is CancellationException) throw e; Log.w(TAG, "Businesses sync error", e) }
                    .collect { dao.upsertBusinesses(it) }
            },
            scope.launch(Dispatchers.IO) {
                remote.observeEmployees(userId)
                    .catch { e -> if (e is CancellationException) throw e; Log.w(TAG, "Employees sync error", e) }
                    .collect { dao.upsertEmployees(it) }
            },
            scope.launch(Dispatchers.IO) {
                remote.observeProducts(userId)
                    .catch { e -> if (e is CancellationException) throw e; Log.w(TAG, "Products sync error", e) }
                    .collect { dao.upsertProducts(it) }
            },
            scope.launch(Dispatchers.IO) {
                remote.observeCombos(userId)
                    .catch { e -> if (e is CancellationException) throw e; Log.w(TAG, "Combos sync error", e) }
                    .collect { dao.upsertCombos(it) }
            },
            scope.launch(Dispatchers.IO) {
                remote.observeCustomers(userId)
                    .catch { e -> if (e is CancellationException) throw e; Log.w(TAG, "Customers sync error", e) }
                    .collect { dao.upsertCustomers(it) }
            },
            scope.launch(Dispatchers.IO) {
                remote.observeTransactions(userId)
                    .catch { e -> if (e is CancellationException) throw e; Log.w(TAG, "Transactions sync error", e) }
                    .collect { dao.upsertTransactions(it) }
            },
            scope.launch(Dispatchers.IO) {
                remote.observeSupplierInvoices(userId)
                    .catch { e -> if (e is CancellationException) throw e; Log.w(TAG, "Invoices sync error", e) }
                    .collect { remoteList ->
                        remoteList.forEach { rInv ->
                            val existingLocal = dao.observeSupplierInvoices(rInv.businessId).first()
                                .firstOrNull { it.id == rInv.id }
                            dao.upsertSupplierInvoice(rInv.copy(attachmentPath = existingLocal?.attachmentPath ?: ""))
                        }
                    }
            },
            scope.launch(Dispatchers.IO) {
                remote.observeSupplierPayments(userId)
                    .catch { e -> if (e is CancellationException) throw e; Log.w(TAG, "SupplierPayments sync error", e) }
                    .collect { remoteList ->
                        remoteList.forEach { rp ->
                            val existingLocal = dao.observeSupplierPayments(rp.businessId).first()
                                .firstOrNull { it.id == rp.id }
                            dao.upsertSupplierPayment(rp.copy(screenshotPath = existingLocal?.screenshotPath ?: ""))
                        }
                    }
            },
            scope.launch(Dispatchers.IO) {
                remote.observeExpenses(userId)
                    .catch { e -> if (e is CancellationException) throw e; Log.w(TAG, "Expenses sync error", e) }
                    .collect { dao.upsertExpenses(it) }
            },
            scope.launch(Dispatchers.IO) {
                remote.observeDailyClosings(userId)
                    .catch { e -> if (e is CancellationException) throw e; Log.w(TAG, "Closings sync error", e) }
                    .collect { remoteList ->
                        remoteList.forEach { rc ->
                            val existingLocal = dao.observeDailyClosings(rc.businessId).first()
                                .firstOrNull { it.id == rc.id }
                            dao.upsertDailyClosing(rc.copy(photoPaths = existingLocal?.photoPaths ?: emptyList()))
                        }
                    }
            },
            scope.launch(Dispatchers.IO) {
                remote.observeHeldInvoices(userId)
                    .catch { e -> if (e is CancellationException) throw e; Log.w(TAG, "Held sync error", e) }
                    .collect { dao.upsertHeldInvoices(it) }
            },
            scope.launch(Dispatchers.IO) {
                remote.observeStockAdjustments(userId)
                    .catch { e -> if (e is CancellationException) throw e; Log.w(TAG, "StockAdjustments sync error", e) }
                    .collect { dao.upsertStockAdjustments(it) }
            },
            scope.launch(Dispatchers.IO) {
                remote.observeSuppliers(userId)
                    .catch { e -> if (e is CancellationException) throw e; Log.w(TAG, "Suppliers sync error", e) }
                    .collect { dao.upsertSuppliers(it) }
            }
        )
    }

    fun stopCloudSync() {
        syncJobs.forEach { it.cancel() }
        syncJobs = emptyList()
    }

    suspend fun pushAllLocalToCloud(businessId: String, uid: String?): Result<Int> {
        if (uid.isNullOrBlank()) return Result.failure(IllegalStateException("Sesión de Google requerida"))
        var count = 0
        return try {
            dao.observeBusinesses( ).first().forEach {
                remote.upsertBusiness(it).onSuccess { count++ }
            }
            if (businessId.isNotBlank()) {
                dao.observeEmployees(businessId).first().forEach { remote.upsertEmployee(it).onSuccess { count++ } }
                dao.observeProducts(businessId).first().forEach { remote.upsertProduct(it).onSuccess { count++ } }
                dao.observeCombos(businessId).first().forEach { remote.upsertCombo(it).onSuccess { count++ } }
                dao.observeCustomers(businessId).first().forEach { remote.upsertCustomer(it).onSuccess { count++ } }
                dao.observeTransactions(businessId).first().forEach { remote.upsertTransaction(it).onSuccess { count++ } }
                dao.observeSupplierInvoices(businessId).first().forEach { remote.upsertSupplierInvoice(it).onSuccess { count++ } }
                dao.observeSupplierPayments(businessId).first().forEach { remote.upsertSupplierPayment(it).onSuccess { count++ } }
                dao.observeExpenses(businessId).first().forEach { remote.upsertExpense(it).onSuccess { count++ } }
                dao.observeDailyClosings(businessId).first().forEach { remote.upsertDailyClosing(it).onSuccess { count++ } }
                dao.observeHeldInvoices(businessId).first().forEach { remote.upsertHeldInvoice(it).onSuccess { count++ } }
                dao.observeStockAdjustments(businessId).first().forEach { remote.upsertStockAdjustment(it).onSuccess { count++ } }
                dao.observeSuppliers(businessId).first().forEach { remote.upsertSupplier(it).onSuccess { count++ } }
            }
            Result.success(count)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun saveBusiness(item: BusinessProfileEntity, uid: String?) {
        val updated = item.copy(updatedAtMillis = System.currentTimeMillis())
        dao.upsertBusiness(updated)
        if (!uid.isNullOrBlank()) remote.upsertBusiness(updated)
    }

    suspend fun deleteUnreferencedBusiness(businessId: String, uid: String?) {
        val fullCollections = listOf(
            "employees", "products", "combos", "customers", "suppliers",
            "transactions", "supplierInvoices", "supplierPayments",
            "expenses", "dailyClosings", "heldInvoices", "stockAdjustments"
        )
        if (!uid.isNullOrBlank()) {
            remote.deleteBusinessCollections(fullCollections, businessId)
            remote.deleteDocument("businesses", businessId)
        }
        dao.deleteTransactionsByBusiness(businessId)
        dao.deleteSupplierInvoicesByBusiness(businessId)
        dao.deleteSupplierPaymentsByBusiness(businessId)
        dao.deleteExpensesByBusiness(businessId)
        dao.deleteDailyClosingsByBusiness(businessId)
        dao.deleteHeldInvoicesByBusiness(businessId)
        dao.deleteStockAdjustmentsByBusiness(businessId)
        dao.deleteProductsByBusiness(businessId)
        dao.deleteCombosByBusiness(businessId)
        dao.deleteCustomersByBusiness(businessId)
        dao.deleteSuppliersByBusiness(businessId)
        dao.deleteEmployeesByBusiness(businessId)
        dao.deleteBusiness(businessId)
    }

    suspend fun saveEmployee(item: EmployeeEntity, uid: String?) {
        val updated = item.copy(updatedAtMillis = System.currentTimeMillis())
        dao.upsertEmployee(updated)
        if (!uid.isNullOrBlank()) remote.upsertEmployee(updated)
    }

    suspend fun deleteEmployee(id: String, uid: String?) {
        dao.deleteEmployee(id)
        if (!uid.isNullOrBlank()) remote.deleteDocument("employees", id)
    }

    suspend fun saveProduct(item: ProductEntity, uid: String?) {
        val updated = item.copy(updatedAtMillis = System.currentTimeMillis())
        dao.upsertProduct(updated)
        if (!uid.isNullOrBlank()) remote.upsertProduct(updated)
    }

    suspend fun saveProductsBatch(items: List<ProductEntity>, uid: String?) {
        dao.upsertProducts(items)
        if (!uid.isNullOrBlank()) {
            items.forEach { remote.upsertProduct(it) }
        }
    }

    suspend fun deleteProduct(id: String, uid: String?) {
        dao.deleteProduct(id)
        if (!uid.isNullOrBlank()) remote.deleteDocument("products", id)
    }

    suspend fun saveCombo(item: ComboEntity, uid: String?) {
        val updated = item.copy(updatedAtMillis = System.currentTimeMillis())
        dao.upsertCombo(updated)
        if (!uid.isNullOrBlank()) remote.upsertCombo(updated)
    }

    suspend fun deleteCombo(id: String, uid: String?) {
        dao.deleteCombo(id)
        if (!uid.isNullOrBlank()) remote.deleteDocument("combos", id)
    }

    suspend fun saveCustomer(item: CustomerEntity, uid: String?) {
        val updated = item.copy(updatedAtMillis = System.currentTimeMillis())
        dao.upsertCustomer(updated)
        if (!uid.isNullOrBlank()) remote.upsertCustomer(updated)
    }

    suspend fun deleteCustomer(id: String, uid: String?) {
        dao.deleteCustomer(id)
        if (!uid.isNullOrBlank()) remote.deleteDocument("customers", id)
    }

    suspend fun saveSupplier(item: SupplierEntity, uid: String?) {
        val updated = item.copy(updatedAtMillis = System.currentTimeMillis())
        dao.upsertSupplier(updated)
        if (!uid.isNullOrBlank()) remote.upsertSupplier(updated)
    }

    suspend fun deleteSupplier(id: String, uid: String?) {
        dao.deleteSupplier(id)
        if (!uid.isNullOrBlank()) remote.deleteDocument("suppliers", id)
    }

    suspend fun saveTransaction(item: PosTransactionEntity, uid: String?) {
        val updated = item.copy(updatedAtMillis = System.currentTimeMillis())
        dao.upsertTransaction(updated)
        if (!uid.isNullOrBlank()) remote.upsertTransaction(updated)
    }

    suspend fun deleteTransaction(id: String, uid: String?) {
        dao.deleteTransaction(id)
        if (!uid.isNullOrBlank()) remote.deleteDocument("transactions", id)
    }

    suspend fun saveSupplierInvoice(item: SupplierInvoiceEntity, uid: String?) {
        val updated = item.copy(updatedAtMillis = System.currentTimeMillis())
        dao.upsertSupplierInvoice(updated)
        if (!uid.isNullOrBlank()) remote.upsertSupplierInvoice(updated)
    }

    suspend fun saveSupplierPayment(item: SupplierPaymentEntity, uid: String?) {
        val updated = item.copy(updatedAtMillis = System.currentTimeMillis())
        dao.upsertSupplierPayment(updated)
        if (!uid.isNullOrBlank()) remote.upsertSupplierPayment(updated)
    }

    suspend fun saveExpense(item: ExpenseEntity, uid: String?) {
        val updated = item.copy(updatedAtMillis = System.currentTimeMillis())
        dao.upsertExpense(updated)
        if (!uid.isNullOrBlank()) remote.upsertExpense(updated)
    }

    suspend fun deleteExpense(id: String, uid: String?) {
        dao.deleteExpense(id)
        if (!uid.isNullOrBlank()) remote.deleteDocument("expenses", id)
    }

    suspend fun saveDailyClosing(item: DailyClosingEntity, uid: String?) {
        val updated = item.copy(updatedAtMillis = System.currentTimeMillis())
        dao.upsertDailyClosing(updated)
        if (!uid.isNullOrBlank()) remote.upsertDailyClosing(updated)
    }

    suspend fun saveHeldInvoice(item: HeldInvoiceEntity, uid: String?) {
        val updated = item.copy(updatedAtMillis = System.currentTimeMillis())
        dao.upsertHeldInvoice(updated)
        if (!uid.isNullOrBlank()) remote.upsertHeldInvoice(updated)
    }

    suspend fun deleteHeldInvoice(id: String, uid: String?) {
        dao.deleteHeldInvoice(id)
        if (!uid.isNullOrBlank()) remote.deleteDocument("heldInvoices", id)
    }

    suspend fun saveStockAdjustment(item: StockAdjustmentEntity, uid: String?) {
        val updated = item.copy(updatedAtMillis = System.currentTimeMillis())
        dao.upsertStockAdjustment(updated)
        if (!uid.isNullOrBlank()) remote.upsertStockAdjustment(updated)
    }

    suspend fun resetBusinessData(
        business: BusinessProfileEntity,
        scope: ResetScope,
        uid: String?
    ): Result<Unit> {
        return try {
            val now = System.currentTimeMillis()
            val txCollections = listOf(
                "transactions",
                "supplierInvoices",
                "supplierPayments",
                "expenses",
                "dailyClosings",
                "heldInvoices",
                "stockAdjustments"
            )
            val fullCollections = txCollections + listOf("products", "combos", "customers", "suppliers")
            val targetCollections = if (scope == ResetScope.FULL_RESET) fullCollections else txCollections

            if (!uid.isNullOrBlank()) {
                val remoteDel = remote.deleteBusinessCollections(targetCollections, business.id)
                if (remoteDel.isFailure) {
                    return Result.failure(
                        remoteDel.exceptionOrNull()
                            ?: IllegalStateException("No se pudo limpiar la base de datos en la nube.")
                    )
                }
                if (scope == ResetScope.TRANSACTIONS_ONLY) {
                    val debtReset = remote.resetCustomerDebtsInBusiness(business.id)
                    if (debtReset.isFailure) {
                        return Result.failure(
                            debtReset.exceptionOrNull()
                                ?: IllegalStateException("No se pudo actualizar el saldo de clientes en la nube.")
                        )
                    }
                }
            }

            dao.deleteTransactionsByBusiness(business.id)
            dao.deleteSupplierInvoicesByBusiness(business.id)
            dao.deleteSupplierPaymentsByBusiness(business.id)
            dao.deleteExpensesByBusiness(business.id)
            dao.deleteDailyClosingsByBusiness(business.id)
            dao.deleteHeldInvoicesByBusiness(business.id)
            dao.deleteStockAdjustmentsByBusiness(business.id)

            if (scope == ResetScope.FULL_RESET) {
                dao.deleteProductsByBusiness(business.id)
                dao.deleteCombosByBusiness(business.id)
                dao.deleteCustomersByBusiness(business.id)
                dao.deleteSuppliersByBusiness(business.id)
            } else {
                dao.resetCustomerDebtsByBusiness(business.id, now)
            }

            val updatedBiz = business.copy(
                nextControlNumber = 1L,
                activePeriodStartMillis = now,
                activePeriodLabel = "",
                updatedAtMillis = now
            )
            dao.upsertBusiness(updatedBiz)
            if (!uid.isNullOrBlank()) {
                val bizRes = remote.upsertBusiness(updatedBiz)
                if (bizRes.isFailure) {
                    return Result.failure(
                        bizRes.exceptionOrNull()
                            ?: IllegalStateException("Error actualizando el comercio en la nube tras el reinicio.")
                    )
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun getProductById(id: String): ProductEntity? = dao.getProductById(id)
    suspend fun getCustomerById(id: String): CustomerEntity? = dao.getCustomerById(id)
    suspend fun getBusinessById(id: String): BusinessProfileEntity? = dao.getBusinessById(id)

    private companion object {
        const val TAG = "ChemaRepository"
    }
}
