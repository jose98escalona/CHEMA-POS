package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.model.BusinessProfileEntity
import com.example.data.model.CartLineItem
import com.example.data.model.ChangeSplit
import com.example.data.model.ComboEntity
import com.example.data.model.ComboItemRef
import com.example.data.model.CustomerEntity
import com.example.data.model.DailyClosingEntity
import com.example.data.model.EmployeeEntity
import com.example.data.model.ExpenseEntity
import com.example.data.model.HeldInvoiceEntity
import com.example.data.model.PaymentSplit
import com.example.data.model.PosTransactionEntity
import com.example.data.model.ProductEntity
import com.example.data.model.StockAdjustmentEntity
import com.example.data.model.SupplierEntity
import com.example.data.model.SupplierInvoiceEntity
import com.example.data.model.SupplierLineItem
import com.example.data.model.SupplierPaymentAllocation
import com.example.data.model.SupplierPaymentEntity
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory

class ChemaTypeConverters {
    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()

    private val stringListAdapter = moshi.adapter<List<String>>(
        Types.newParameterizedType(List::class.java, String::class.java)
    )
    private val cartListAdapter = moshi.adapter<List<CartLineItem>>(
        Types.newParameterizedType(List::class.java, CartLineItem::class.java)
    )
    private val paymentListAdapter = moshi.adapter<List<PaymentSplit>>(
        Types.newParameterizedType(List::class.java, PaymentSplit::class.java)
    )
    private val changeListAdapter = moshi.adapter<List<ChangeSplit>>(
        Types.newParameterizedType(List::class.java, ChangeSplit::class.java)
    )
    private val comboListAdapter = moshi.adapter<List<ComboItemRef>>(
        Types.newParameterizedType(List::class.java, ComboItemRef::class.java)
    )
    private val supplierListAdapter = moshi.adapter<List<SupplierLineItem>>(
        Types.newParameterizedType(List::class.java, SupplierLineItem::class.java)
    )
    private val supplierAllocationListAdapter = moshi.adapter<List<SupplierPaymentAllocation>>(
        Types.newParameterizedType(List::class.java, SupplierPaymentAllocation::class.java)
    )

    @TypeConverter
    fun fromStringList(value: List<String>?): String = stringListAdapter.toJson(value ?: emptyList())

    @TypeConverter
    fun toStringList(json: String?): List<String> =
        if (json.isNullOrBlank()) emptyList() else runCatching { stringListAdapter.fromJson(json) }.getOrNull() ?: emptyList()

    @TypeConverter
    fun fromCartList(value: List<CartLineItem>?): String = cartListAdapter.toJson(value ?: emptyList())

    @TypeConverter
    fun toCartList(json: String?): List<CartLineItem> =
        if (json.isNullOrBlank()) emptyList() else runCatching { cartListAdapter.fromJson(json) }.getOrNull() ?: emptyList()

    @TypeConverter
    fun fromPaymentList(value: List<PaymentSplit>?): String = paymentListAdapter.toJson(value ?: emptyList())

    @TypeConverter
    fun toPaymentList(json: String?): List<PaymentSplit> =
        if (json.isNullOrBlank()) emptyList() else runCatching { paymentListAdapter.fromJson(json) }.getOrNull() ?: emptyList()

    @TypeConverter
    fun fromChangeList(value: List<ChangeSplit>?): String = changeListAdapter.toJson(value ?: emptyList())

    @TypeConverter
    fun toChangeList(json: String?): List<ChangeSplit> =
        if (json.isNullOrBlank()) emptyList() else runCatching { changeListAdapter.fromJson(json) }.getOrNull() ?: emptyList()

    @TypeConverter
    fun fromComboList(value: List<ComboItemRef>?): String = comboListAdapter.toJson(value ?: emptyList())

    @TypeConverter
    fun toComboList(json: String?): List<ComboItemRef> =
        if (json.isNullOrBlank()) emptyList() else runCatching { comboListAdapter.fromJson(json) }.getOrNull() ?: emptyList()

    @TypeConverter
    fun fromSupplierList(value: List<SupplierLineItem>?): String = supplierListAdapter.toJson(value ?: emptyList())

    @TypeConverter
    fun toSupplierList(json: String?): List<SupplierLineItem> =
        if (json.isNullOrBlank()) emptyList() else runCatching { supplierListAdapter.fromJson(json) }.getOrNull() ?: emptyList()

    @TypeConverter
    fun fromSupplierAllocationList(value: List<SupplierPaymentAllocation>?): String =
        supplierAllocationListAdapter.toJson(value ?: emptyList())

    @TypeConverter
    fun toSupplierAllocationList(json: String?): List<SupplierPaymentAllocation> =
        if (json.isNullOrBlank()) emptyList() else runCatching { supplierAllocationListAdapter.fromJson(json) }.getOrNull() ?: emptyList()
}

@Database(
    entities = [
        BusinessProfileEntity::class,
        EmployeeEntity::class,
        ProductEntity::class,
        ComboEntity::class,
        CustomerEntity::class,
        PosTransactionEntity::class,
        SupplierInvoiceEntity::class,
        SupplierPaymentEntity::class,
        ExpenseEntity::class,
        DailyClosingEntity::class,
        HeldInvoiceEntity::class,
        StockAdjustmentEntity::class,
        SupplierEntity::class
    ],
    version = 5,
    exportSchema = false
)
@TypeConverters(ChemaTypeConverters::class)
abstract class ChemaDatabase : RoomDatabase() {
    abstract fun chemaDao(): ChemaDao

    companion object {
        @Volatile
        private var INSTANCE: ChemaDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE businesses ADD COLUMN pagoMovilBanks TEXT NOT NULL DEFAULT '[\"Banco de Venezuela\",\"Banplus\",\"Banesco\",\"Mercantil\",\"BBVA Provincial\"]'"
                )
                db.execSQL(
                    "ALTER TABLE transactions ADD COLUMN sourceTxId TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "ALTER TABLE supplier_invoices ADD COLUMN paidUsd REAL NOT NULL DEFAULT 0.0"
                )
                db.execSQL(
                    "ALTER TABLE supplier_invoices ADD COLUMN remainingUsd REAL NOT NULL DEFAULT 0.0"
                )
                db.execSQL(
                    "UPDATE supplier_invoices SET paidUsd = CASE WHEN paid = 1 THEN totalUsd ELSE 0.0 END, remainingUsd = CASE WHEN paid = 1 THEN 0.0 ELSE totalUsd END"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS supplier_payments (
                        id TEXT NOT NULL PRIMARY KEY,
                        businessId TEXT NOT NULL,
                        supplierName TEXT NOT NULL,
                        paymentDateMillis INTEGER NOT NULL,
                        paymentMethod TEXT NOT NULL,
                        bank TEXT NOT NULL,
                        recipientName TEXT NOT NULL,
                        recipientPhone TEXT NOT NULL,
                        recipientDocId TEXT NOT NULL,
                        reference TEXT NOT NULL,
                        currency TEXT NOT NULL,
                        amountOriginal REAL NOT NULL,
                        bcvRate REAL NOT NULL,
                        totalPaidUsd REAL NOT NULL,
                        totalPaidBs INTEGER NOT NULL,
                        earlyDiscountUsd REAL NOT NULL,
                        screenshotPath TEXT NOT NULL,
                        allocations TEXT NOT NULL,
                        notes TEXT NOT NULL,
                        dateKey TEXT NOT NULL,
                        createdAtMillis INTEGER NOT NULL,
                        updatedAtMillis INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE businesses ADD COLUMN activePeriodStartMillis INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE businesses ADD COLUMN activePeriodLabel TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE products ADD COLUMN category TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS stock_adjustments (
                        id TEXT NOT NULL PRIMARY KEY,
                        businessId TEXT NOT NULL,
                        productId TEXT NOT NULL,
                        productBarcode TEXT NOT NULL,
                        productDescription TEXT NOT NULL,
                        previousStock REAL NOT NULL,
                        newStock REAL NOT NULL,
                        delta REAL NOT NULL,
                        adjustmentMode TEXT NOT NULL,
                        reason TEXT NOT NULL,
                        employeeId TEXT NOT NULL,
                        employeeName TEXT NOT NULL,
                        dateKey TEXT NOT NULL,
                        createdAtMillis INTEGER NOT NULL,
                        updatedAtMillis INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE businesses ADD COLUMN active INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE customers ADD COLUMN active INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE transactions ADD COLUMN discountUsd REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE transactions ADD COLUMN discountReason TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE transactions ADD COLUMN discountAuthorizedById TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE transactions ADD COLUMN discountAuthorizedByName TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE transactions ADD COLUMN discountAuthorizedByRole TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE supplier_invoices ADD COLUMN supplierId TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE supplier_invoices ADD COLUMN manualPayable INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE supplier_invoices ADD COLUMN attachmentPath TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE supplier_invoices ADD COLUMN attachmentMimeType TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE supplier_invoices ADD COLUMN notes TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS suppliers (
                        id TEXT NOT NULL PRIMARY KEY,
                        businessId TEXT NOT NULL,
                        name TEXT NOT NULL,
                        rif TEXT NOT NULL,
                        phone TEXT NOT NULL,
                        contactName TEXT NOT NULL,
                        address TEXT NOT NULL,
                        notes TEXT NOT NULL,
                        active INTEGER NOT NULL,
                        createdAtMillis INTEGER NOT NULL,
                        updatedAtMillis INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE customers ADD COLUMN notes TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE supplier_invoices ADD COLUMN payableCategory TEXT NOT NULL DEFAULT 'SUPPLIER'")
                db.execSQL("ALTER TABLE supplier_invoices ADD COLUMN recurrence TEXT NOT NULL DEFAULT 'ONE_TIME'")
            }
        }

        fun getInstance(context: Context): ChemaDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ChemaDatabase::class.java,
                    "chema_pos.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                    .fallbackToDestructiveMigration(false)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
