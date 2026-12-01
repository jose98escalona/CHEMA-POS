package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.data.model.BusinessProfileEntity
import com.example.data.model.ComboEntity
import com.example.data.model.CustomerEntity
import com.example.data.model.DailyClosingEntity
import com.example.data.model.EmployeeEntity
import com.example.data.model.ExpenseEntity
import com.example.data.model.HeldInvoiceEntity
import com.example.data.model.PosTransactionEntity
import com.example.data.model.ProductEntity
import com.example.data.model.StockAdjustmentEntity
import com.example.data.model.SupplierEntity
import com.example.data.model.SupplierInvoiceEntity
import com.example.data.model.SupplierPaymentEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ChemaDao {
    // Businesses
    @Query("SELECT * FROM businesses ORDER BY createdAtMillis ASC")
    fun observeBusinesses(): Flow<List<BusinessProfileEntity>>

    @Query("SELECT * FROM businesses WHERE id = :id LIMIT 1")
    suspend fun getBusinessById(id: String): BusinessProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBusiness(business: BusinessProfileEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBusinesses(items: List<BusinessProfileEntity>)

    @Query("DELETE FROM businesses WHERE id = :id")
    suspend fun deleteBusiness(id: String)

    // Employees
    @Query("SELECT * FROM employees WHERE businessId = :businessId ORDER BY code ASC")
    fun observeEmployees(businessId: String): Flow<List<EmployeeEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEmployee(employee: EmployeeEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEmployees(items: List<EmployeeEntity>)

    @Query("DELETE FROM employees WHERE id = :id")
    suspend fun deleteEmployee(id: String)

    @Query("DELETE FROM employees WHERE businessId = :businessId")
    suspend fun deleteEmployeesByBusiness(businessId: String)

    // Suppliers
    @Query("SELECT * FROM suppliers WHERE businessId = :businessId ORDER BY name ASC")
    fun observeSuppliers(businessId: String): Flow<List<SupplierEntity>>

    @Query("SELECT * FROM suppliers WHERE id = :id LIMIT 1")
    suspend fun getSupplierById(id: String): SupplierEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSupplier(supplier: SupplierEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSuppliers(items: List<SupplierEntity>)

    @Query("DELETE FROM suppliers WHERE id = :id")
    suspend fun deleteSupplier(id: String)

    // Products
    @Query("SELECT * FROM products WHERE businessId = :businessId ORDER BY description ASC")
    fun observeProducts(businessId: String): Flow<List<ProductEntity>>

    @Query("SELECT * FROM products WHERE businessId = :businessId AND barcode = :barcode LIMIT 1")
    suspend fun findProductByBarcode(businessId: String, barcode: String): ProductEntity?

    @Query("SELECT * FROM products WHERE id = :id LIMIT 1")
    suspend fun getProductById(id: String): ProductEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProduct(product: ProductEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProducts(items: List<ProductEntity>)

    @Query("DELETE FROM products WHERE id = :id")
    suspend fun deleteProduct(id: String)

    // Combos
    @Query("SELECT * FROM combos WHERE businessId = :businessId ORDER BY name ASC")
    fun observeCombos(businessId: String): Flow<List<ComboEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCombo(combo: ComboEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCombos(items: List<ComboEntity>)

    @Query("DELETE FROM combos WHERE id = :id")
    suspend fun deleteCombo(id: String)

    // Customers
    @Query("SELECT * FROM customers WHERE businessId = :businessId ORDER BY name ASC")
    fun observeCustomers(businessId: String): Flow<List<CustomerEntity>>

    @Query("SELECT * FROM customers WHERE id = :id LIMIT 1")
    suspend fun getCustomerById(id: String): CustomerEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCustomer(customer: CustomerEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCustomers(items: List<CustomerEntity>)

    @Query("DELETE FROM customers WHERE id = :id")
    suspend fun deleteCustomer(id: String)

    // Transactions
    @Query("SELECT * FROM transactions WHERE businessId = :businessId ORDER BY createdAtMillis DESC")
    fun observeTransactions(businessId: String): Flow<List<PosTransactionEntity>>

    @Query("SELECT * FROM transactions WHERE id = :id LIMIT 1")
    suspend fun getTransactionById(id: String): PosTransactionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTransaction(tx: PosTransactionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTransactions(items: List<PosTransactionEntity>)

    @Query("DELETE FROM transactions WHERE id = :id")
    suspend fun deleteTransaction(id: String)

    // Supplier Invoices
    @Query("SELECT * FROM supplier_invoices WHERE businessId = :businessId ORDER BY invoiceDateMillis DESC")
    fun observeSupplierInvoices(businessId: String): Flow<List<SupplierInvoiceEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSupplierInvoice(invoice: SupplierInvoiceEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSupplierInvoices(items: List<SupplierInvoiceEntity>)

    @Query("DELETE FROM supplier_invoices WHERE id = :id")
    suspend fun deleteSupplierInvoice(id: String)

    // Supplier Payments
    @Query("SELECT * FROM supplier_payments WHERE businessId = :businessId ORDER BY paymentDateMillis DESC")
    fun observeSupplierPayments(businessId: String): Flow<List<SupplierPaymentEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSupplierPayment(payment: SupplierPaymentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSupplierPayments(items: List<SupplierPaymentEntity>)

    @Query("DELETE FROM supplier_payments WHERE id = :id")
    suspend fun deleteSupplierPayment(id: String)

    // Expenses
    @Query("SELECT * FROM expenses WHERE businessId = :businessId ORDER BY createdAtMillis DESC")
    fun observeExpenses(businessId: String): Flow<List<ExpenseEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertExpense(expense: ExpenseEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertExpenses(items: List<ExpenseEntity>)

    @Query("DELETE FROM expenses WHERE id = :id")
    suspend fun deleteExpense(id: String)

    // Daily Closings
    @Query("SELECT * FROM daily_closings WHERE businessId = :businessId ORDER BY dateKey DESC")
    fun observeDailyClosings(businessId: String): Flow<List<DailyClosingEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDailyClosing(closing: DailyClosingEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDailyClosings(items: List<DailyClosingEntity>)

    // Held Invoices
    @Query("SELECT * FROM held_invoices WHERE businessId = :businessId ORDER BY createdAtMillis DESC")
    fun observeHeldInvoices(businessId: String): Flow<List<HeldInvoiceEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHeldInvoice(held: HeldInvoiceEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHeldInvoices(items: List<HeldInvoiceEntity>)

    @Query("DELETE FROM held_invoices WHERE id = :id")
    suspend fun deleteHeldInvoice(id: String)

    // Stock Adjustments
    @Query("SELECT * FROM stock_adjustments WHERE businessId = :businessId ORDER BY createdAtMillis DESC")
    fun observeStockAdjustments(businessId: String): Flow<List<StockAdjustmentEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStockAdjustment(adjustment: StockAdjustmentEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStockAdjustments(items: List<StockAdjustmentEntity>)

    // Business-scoped Reset Helpers
    @Query("DELETE FROM transactions WHERE businessId = :businessId")
    suspend fun deleteTransactionsByBusiness(businessId: String)

    @Query("DELETE FROM supplier_invoices WHERE businessId = :businessId")
    suspend fun deleteSupplierInvoicesByBusiness(businessId: String)

    @Query("DELETE FROM supplier_payments WHERE businessId = :businessId")
    suspend fun deleteSupplierPaymentsByBusiness(businessId: String)

    @Query("DELETE FROM expenses WHERE businessId = :businessId")
    suspend fun deleteExpensesByBusiness(businessId: String)

    @Query("DELETE FROM daily_closings WHERE businessId = :businessId")
    suspend fun deleteDailyClosingsByBusiness(businessId: String)

    @Query("DELETE FROM held_invoices WHERE businessId = :businessId")
    suspend fun deleteHeldInvoicesByBusiness(businessId: String)

    @Query("DELETE FROM stock_adjustments WHERE businessId = :businessId")
    suspend fun deleteStockAdjustmentsByBusiness(businessId: String)

    @Query("DELETE FROM products WHERE businessId = :businessId")
    suspend fun deleteProductsByBusiness(businessId: String)

    @Query("DELETE FROM combos WHERE businessId = :businessId")
    suspend fun deleteCombosByBusiness(businessId: String)

    @Query("DELETE FROM customers WHERE businessId = :businessId")
    suspend fun deleteCustomersByBusiness(businessId: String)

    @Query("DELETE FROM suppliers WHERE businessId = :businessId")
    suspend fun deleteSuppliersByBusiness(businessId: String)

    @Query("UPDATE customers SET pendingDebtUsd = 0.0, updatedAtMillis = :updatedAtMillis WHERE businessId = :businessId")
    suspend fun resetCustomerDebtsByBusiness(businessId: String, updatedAtMillis: Long)
}
