package com.example.data.remote

import android.content.Context
import android.util.Log
import com.example.R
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
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class FirestoreSyncRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String =
        auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Debe iniciar sesión con Google para sincronizar con Firestore.")

    private fun userDoc(uid: String) = db.collection("users").document(uid)

    private fun <T> safeCollectionFlow(
        collectionName: String,
        uid: String,
        mapper: (DocumentSnapshot) -> T?
    ): Flow<List<T>> {
        val path = "users/$uid/$collectionName"
        return userDoc(uid).collection(collectionName)
            .snapshots()
            .map { snapshot -> snapshot.documents.mapNotNull(mapper) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val ex = firestoreError ?: (error as? Exception)
                if (ex != null && auth.currentUser?.uid == uid) {
                    handleFirestoreError(ex, OperationType.LIST, path)
                }
                Log.w(TAG, "Error observing $path", ex ?: error)
                throw error
            }
    }

    fun observeBusinesses(uid: String): Flow<List<BusinessProfileEntity>> =
        safeCollectionFlow("businesses", uid) { doc ->
            val d = doc.data ?: return@safeCollectionFlow null
            @Suppress("UNCHECKED_CAST")
            val banks = (d["posBanks"] as? List<*>)?.mapNotNull { it as? String }
                ?: listOf("BBVA Provincial", "Banplus", "Mercantil", "Banesco")
            val pmBanks = (d["pagoMovilBanks"] as? List<*>)?.mapNotNull { it as? String }
                ?: listOf("Banco de Venezuela", "Banplus", "Banesco", "Mercantil", "BBVA Provincial")
            val ts = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time
                ?: System.currentTimeMillis()
            val upd = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: ts
            BusinessProfileEntity(
                id = doc.id,
                name = (d["name"] as? String).orEmpty(),
                rif = (d["rif"] as? String).orEmpty(),
                businessType = (d["businessType"] as? String).orEmpty(),
                phone = (d["phone"] as? String).orEmpty(),
                address = (d["address"] as? String).orEmpty(),
                logoBase64 = d["logoBase64"] as? String,
                posBanks = banks,
                pagoMovilBanks = pmBanks,
                nextControlNumber = (d["nextControlNumber"] as? Number)?.toLong() ?: 1L,
                dueAlertDays = (d["dueAlertDays"] as? Number)?.toLong() ?: 2L,
                activePeriodStartMillis = (d["activePeriodStartMillis"] as? Number)?.toLong() ?: 0L,
                activePeriodLabel = (d["activePeriodLabel"] as? String).orEmpty(),
                active = d["active"] as? Boolean ?: true,
                createdAtMillis = ts,
                updatedAtMillis = upd
            )
        }

    fun observeEmployees(uid: String): Flow<List<EmployeeEntity>> =
        safeCollectionFlow("employees", uid) { doc ->
            val d = doc.data ?: return@safeCollectionFlow null
            val ts = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time
                ?: System.currentTimeMillis()
            val upd = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: ts
            EmployeeEntity(
                id = doc.id,
                businessId = (d["businessId"] as? String).orEmpty(),
                code = (d["code"] as? String).orEmpty(),
                name = (d["name"] as? String).orEmpty(),
                role = (d["role"] as? String).orEmpty(),
                pin = (d["pin"] as? String).orEmpty(),
                active = d["active"] as? Boolean ?: true,
                createdAtMillis = ts,
                updatedAtMillis = upd
            )
        }

    fun observeProducts(uid: String): Flow<List<ProductEntity>> =
        safeCollectionFlow("products", uid) { doc ->
            val d = doc.data ?: return@safeCollectionFlow null
            val ts = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time
                ?: System.currentTimeMillis()
            val upd = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: ts
            ProductEntity(
                id = doc.id,
                businessId = (d["businessId"] as? String).orEmpty(),
                barcode = (d["barcode"] as? String).orEmpty(),
                description = (d["description"] as? String).orEmpty(),
                stock = (d["stock"] as? Number)?.toDouble() ?: 0.0,
                minStock = (d["minStock"] as? Number)?.toDouble() ?: 0.0,
                unitCostUsd = (d["unitCostUsd"] as? Number)?.toDouble() ?: 0.0,
                profitPercent = (d["profitPercent"] as? Number)?.toDouble() ?: 0.0,
                salePriceUsd = (d["salePriceUsd"] as? Number)?.toDouble() ?: 0.0,
                retailPercent = (d["retailPercent"] as? Number)?.toDouble() ?: 0.0,
                retailPriceUsd = (d["retailPriceUsd"] as? Number)?.toDouble() ?: 0.0,
                soldByWeight = d["soldByWeight"] as? Boolean ?: false,
                category = (d["category"] as? String).orEmpty(),
                createdAtMillis = ts,
                updatedAtMillis = upd
            )
        }

    fun observeCombos(uid: String): Flow<List<ComboEntity>> =
        safeCollectionFlow("combos", uid) { doc ->
            val d = doc.data ?: return@safeCollectionFlow null
            val ts = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time
                ?: System.currentTimeMillis()
            val upd = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: ts
            val rawItems = (d["items"] as? List<*>)?.mapNotNull { entry ->
                val m = entry as? Map<*, *> ?: return@mapNotNull null
                ComboItemRef(
                    productId = (m["productId"] as? String).orEmpty(),
                    description = (m["description"] as? String).orEmpty(),
                    quantity = (m["quantity"] as? Number)?.toDouble() ?: 1.0
                )
            } ?: emptyList()
            ComboEntity(
                id = doc.id,
                businessId = (d["businessId"] as? String).orEmpty(),
                name = (d["name"] as? String).orEmpty(),
                comboPriceUsd = (d["comboPriceUsd"] as? Number)?.toDouble() ?: 0.0,
                items = rawItems,
                createdAtMillis = ts,
                updatedAtMillis = upd
            )
        }

    fun observeCustomers(uid: String): Flow<List<CustomerEntity>> =
        safeCollectionFlow("customers", uid) { doc ->
            val d = doc.data ?: return@safeCollectionFlow null
            val ts = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time
                ?: System.currentTimeMillis()
            val upd = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: ts
            CustomerEntity(
                id = doc.id,
                businessId = (d["businessId"] as? String).orEmpty(),
                docId = (d["docId"] as? String).orEmpty(),
                name = (d["name"] as? String).orEmpty(),
                phone = (d["phone"] as? String).orEmpty(),
                address = (d["address"] as? String).orEmpty(),
                notes = (d["notes"] as? String).orEmpty(),
                pendingDebtUsd = (d["pendingDebtUsd"] as? Number)?.toDouble() ?: 0.0,
                active = d["active"] as? Boolean ?: true,
                createdAtMillis = ts,
                updatedAtMillis = upd
            )
        }

    fun observeTransactions(uid: String): Flow<List<PosTransactionEntity>> =
        safeCollectionFlow("transactions", uid) { doc ->
            val d = doc.data ?: return@safeCollectionFlow null
            val ts = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time
                ?: System.currentTimeMillis()
            val upd = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: ts
            PosTransactionEntity(
                id = doc.id,
                businessId = (d["businessId"] as? String).orEmpty(),
                controlNumber = (d["controlNumber"] as? Number)?.toLong() ?: 1L,
                suffix = (d["suffix"] as? String).orEmpty(),
                txType = (d["txType"] as? String).orEmpty(),
                employeeId = (d["employeeId"] as? String).orEmpty(),
                employeeName = (d["employeeName"] as? String).orEmpty(),
                customerId = (d["customerId"] as? String).orEmpty(),
                customerName = (d["customerName"] as? String).orEmpty(),
                customerDocId = (d["customerDocId"] as? String).orEmpty(),
                bcvRate = (d["bcvRate"] as? Number)?.toDouble() ?: 1.0,
                deliveryEnabled = d["deliveryEnabled"] as? Boolean ?: false,
                deliveryAddress = (d["deliveryAddress"] as? String).orEmpty(),
                deliveryFeeUsd = (d["deliveryFeeUsd"] as? Number)?.toDouble() ?: 0.0,
                advanceAmountBs = (d["advanceAmountBs"] as? Number)?.toDouble() ?: 0.0,
                advanceTotalBs = (d["advanceTotalBs"] as? Number)?.toDouble() ?: 0.0,
                subtotalUsd = (d["subtotalUsd"] as? Number)?.toDouble() ?: 0.0,
                discountUsd = (d["discountUsd"] as? Number)?.toDouble() ?: 0.0,
                discountReason = (d["discountReason"] as? String).orEmpty(),
                discountAuthorizedById = (d["discountAuthorizedById"] as? String).orEmpty(),
                discountAuthorizedByName = (d["discountAuthorizedByName"] as? String).orEmpty(),
                discountAuthorizedByRole = (d["discountAuthorizedByRole"] as? String).orEmpty(),
                totalUsd = (d["totalUsd"] as? Number)?.toDouble() ?: 0.0,
                totalBs = (d["totalBs"] as? Number)?.toLong() ?: 0L,
                paidUsdEquivalent = (d["paidUsdEquivalent"] as? Number)?.toDouble() ?: 0.0,
                creditRemainingUsd = (d["creditRemainingUsd"] as? Number)?.toDouble() ?: 0.0,
                creditPaid = d["creditPaid"] as? Boolean ?: true,
                forgivenUsd = (d["forgivenUsd"] as? Number)?.toDouble() ?: 0.0,
                items = parseCartItems(d["items"]),
                payments = parsePaymentSplits(d["payments"]),
                changes = parseChangeSplits(d["changes"]),
                notes = (d["notes"] as? String).orEmpty(),
                dateKey = (d["dateKey"] as? String).orEmpty(),
                sourceTxId = (d["sourceTxId"] as? String).orEmpty(),
                createdAtMillis = ts,
                updatedAtMillis = upd
            )
        }

    fun observeSupplierInvoices(uid: String): Flow<List<SupplierInvoiceEntity>> =
        safeCollectionFlow("supplierInvoices", uid) { doc ->
            val d = doc.data ?: return@safeCollectionFlow null
            val ts = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time
                ?: System.currentTimeMillis()
            val upd = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: ts
            val items = (d["items"] as? List<*>)?.mapNotNull { entry ->
                val m = entry as? Map<*, *> ?: return@mapNotNull null
                SupplierLineItem(
                    productId = (m["productId"] as? String).orEmpty(),
                    barcode = (m["barcode"] as? String).orEmpty(),
                    description = (m["description"] as? String).orEmpty(),
                    quantity = (m["quantity"] as? Number)?.toDouble() ?: 1.0,
                    unitCostUsd = (m["unitCostUsd"] as? Number)?.toDouble() ?: 0.0,
                    ivaPercent = (m["ivaPercent"] as? Number)?.toDouble() ?: 0.0,
                    profitPercent = (m["profitPercent"] as? Number)?.toDouble() ?: 30.0
                )
            } ?: emptyList()
            val totalUsd = (d["totalUsd"] as? Number)?.toDouble() ?: 0.0
            val isPaid = d["paid"] as? Boolean ?: true
            val paidUsd = (d["paidUsd"] as? Number)?.toDouble() ?: if (isPaid) totalUsd else 0.0
            val remainingUsd = (d["remainingUsd"] as? Number)?.toDouble() ?: if (isPaid) 0.0 else totalUsd
            SupplierInvoiceEntity(
                id = doc.id,
                businessId = (d["businessId"] as? String).orEmpty(),
                supplierId = (d["supplierId"] as? String).orEmpty(),
                supplierName = (d["supplierName"] as? String).orEmpty(),
                invoiceNumber = (d["invoiceNumber"] as? String).orEmpty(),
                invoiceDateMillis = (d["invoiceDateMillis"] as? Number)?.toLong() ?: ts,
                paymentCondition = (d["paymentCondition"] as? String).orEmpty(),
                paymentMethod = (d["paymentMethod"] as? String).orEmpty(),
                paymentReference = (d["paymentReference"] as? String).orEmpty(),
                creditDays = (d["creditDays"] as? Number)?.toLong() ?: 0L,
                dueDateMillis = (d["dueDateMillis"] as? Number)?.toLong() ?: 0L,
                earlyDiscountDays = (d["earlyDiscountDays"] as? Number)?.toLong() ?: 0L,
                earlyDiscountPercent = (d["earlyDiscountPercent"] as? Number)?.toDouble() ?: 0.0,
                totalUsd = totalUsd,
                paidUsd = paidUsd,
                remainingUsd = remainingUsd,
                paid = isPaid,
                paidDateMillis = (d["paidDateMillis"] as? Number)?.toLong() ?: 0L,
                manualPayable = d["manualPayable"] as? Boolean ?: false,
                payableCategory = (d["payableCategory"] as? String).orEmpty().ifBlank { "SUPPLIER" },
                recurrence = (d["recurrence"] as? String).orEmpty().ifBlank { "ONE_TIME" },
                attachmentPath = "",
                attachmentMimeType = (d["attachmentMimeType"] as? String).orEmpty(),
                notes = (d["notes"] as? String).orEmpty(),
                items = items,
                createdAtMillis = ts,
                updatedAtMillis = upd
            )
        }

    fun observeSupplierPayments(uid: String): Flow<List<SupplierPaymentEntity>> =
        safeCollectionFlow("supplierPayments", uid) { doc ->
            val d = doc.data ?: return@safeCollectionFlow null
            val ts = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time
                ?: System.currentTimeMillis()
            val upd = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: ts
            val allocations = (d["allocations"] as? List<*>)?.mapNotNull { entry ->
                val m = entry as? Map<*, *> ?: return@mapNotNull null
                SupplierPaymentAllocation(
                    invoiceId = (m["invoiceId"] as? String).orEmpty(),
                    invoiceNumber = (m["invoiceNumber"] as? String).orEmpty(),
                    invoiceTotalUsd = (m["invoiceTotalUsd"] as? Number)?.toDouble() ?: 0.0,
                    previousRemainingUsd = (m["previousRemainingUsd"] as? Number)?.toDouble() ?: 0.0,
                    amountAppliedUsd = (m["amountAppliedUsd"] as? Number)?.toDouble() ?: 0.0,
                    discountAppliedUsd = (m["discountAppliedUsd"] as? Number)?.toDouble() ?: 0.0,
                    newRemainingUsd = (m["newRemainingUsd"] as? Number)?.toDouble() ?: 0.0,
                    settled = m["settled"] as? Boolean ?: false
                )
            } ?: emptyList()
            SupplierPaymentEntity(
                id = doc.id,
                businessId = (d["businessId"] as? String).orEmpty(),
                supplierName = (d["supplierName"] as? String).orEmpty(),
                paymentDateMillis = (d["paymentDateMillis"] as? Number)?.toLong() ?: ts,
                paymentMethod = (d["paymentMethod"] as? String).orEmpty(),
                bank = (d["bank"] as? String).orEmpty(),
                recipientName = (d["recipientName"] as? String).orEmpty(),
                recipientPhone = (d["recipientPhone"] as? String).orEmpty(),
                recipientDocId = (d["recipientDocId"] as? String).orEmpty(),
                reference = (d["reference"] as? String).orEmpty(),
                currency = (d["currency"] as? String).orEmpty(),
                amountOriginal = (d["amountOriginal"] as? Number)?.toDouble() ?: 0.0,
                bcvRate = (d["bcvRate"] as? Number)?.toDouble() ?: 1.0,
                totalPaidUsd = (d["totalPaidUsd"] as? Number)?.toDouble() ?: 0.0,
                totalPaidBs = (d["totalPaidBs"] as? Number)?.toLong() ?: 0L,
                earlyDiscountUsd = (d["earlyDiscountUsd"] as? Number)?.toDouble() ?: 0.0,
                screenshotPath = "",
                allocations = allocations,
                notes = (d["notes"] as? String).orEmpty(),
                dateKey = (d["dateKey"] as? String).orEmpty(),
                createdAtMillis = ts,
                updatedAtMillis = upd
            )
        }

    fun observeExpenses(uid: String): Flow<List<ExpenseEntity>> =
        safeCollectionFlow("expenses", uid) { doc ->
            val d = doc.data ?: return@safeCollectionFlow null
            val ts = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time
                ?: System.currentTimeMillis()
            val upd = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: ts
            ExpenseEntity(
                id = doc.id,
                businessId = (d["businessId"] as? String).orEmpty(),
                category = (d["category"] as? String).orEmpty(),
                description = (d["description"] as? String).orEmpty(),
                currency = (d["currency"] as? String).orEmpty(),
                amountOriginal = (d["amountOriginal"] as? Number)?.toDouble() ?: 0.0,
                bcvRate = (d["bcvRate"] as? Number)?.toDouble() ?: 1.0,
                amountUsd = (d["amountUsd"] as? Number)?.toDouble() ?: 0.0,
                amountBs = (d["amountBs"] as? Number)?.toLong() ?: 0L,
                paymentMethod = (d["paymentMethod"] as? String).orEmpty(),
                reference = (d["reference"] as? String).orEmpty(),
                dateKey = (d["dateKey"] as? String).orEmpty(),
                createdAtMillis = ts,
                updatedAtMillis = upd
            )
        }

    fun observeDailyClosings(uid: String): Flow<List<DailyClosingEntity>> =
        safeCollectionFlow("dailyClosings", uid) { doc ->
            val d = doc.data ?: return@safeCollectionFlow null
            val ts = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time
                ?: System.currentTimeMillis()
            val upd = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: ts
            DailyClosingEntity(
                id = doc.id,
                businessId = (d["businessId"] as? String).orEmpty(),
                dateKey = (d["dateKey"] as? String).orEmpty(),
                bcvRate = (d["bcvRate"] as? Number)?.toDouble() ?: 1.0,
                totalIncomeUsd = (d["totalIncomeUsd"] as? Number)?.toDouble() ?: 0.0,
                totalIncomeBs = (d["totalIncomeBs"] as? Number)?.toLong() ?: 0L,
                totalChangeBs = (d["totalChangeBs"] as? Number)?.toLong() ?: 0L,
                totalChangeUsd = (d["totalChangeUsd"] as? Number)?.toDouble() ?: 0.0,
                totalExpensesUsd = (d["totalExpensesUsd"] as? Number)?.toDouble() ?: 0.0,
                totalExpensesBs = (d["totalExpensesBs"] as? Number)?.toLong() ?: 0L,
                netCashUsd = (d["netCashUsd"] as? Number)?.toDouble() ?: 0.0,
                netCashBs = (d["netCashBs"] as? Number)?.toLong() ?: 0L,
                photoPaths = emptyList(),
                notes = (d["notes"] as? String).orEmpty(),
                createdAtMillis = ts,
                updatedAtMillis = upd
            )
        }

    fun observeHeldInvoices(uid: String): Flow<List<HeldInvoiceEntity>> =
        safeCollectionFlow("heldInvoices", uid) { doc ->
            val d = doc.data ?: return@safeCollectionFlow null
            val ts = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time
                ?: System.currentTimeMillis()
            val upd = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: ts
            HeldInvoiceEntity(
                id = doc.id,
                businessId = (d["businessId"] as? String).orEmpty(),
                label = (d["label"] as? String).orEmpty(),
                customerId = (d["customerId"] as? String).orEmpty(),
                customerName = (d["customerName"] as? String).orEmpty(),
                deliveryEnabled = d["deliveryEnabled"] as? Boolean ?: false,
                deliveryAddress = (d["deliveryAddress"] as? String).orEmpty(),
                deliveryFeeUsd = (d["deliveryFeeUsd"] as? Number)?.toDouble() ?: 0.0,
                advanceBs = (d["advanceBs"] as? Number)?.toDouble() ?: 0.0,
                items = parseCartItems(d["items"]),
                createdAtMillis = ts,
                updatedAtMillis = upd
            )
        }

    fun observeStockAdjustments(uid: String): Flow<List<StockAdjustmentEntity>> =
        safeCollectionFlow("stockAdjustments", uid) { doc ->
            val d = doc.data ?: return@safeCollectionFlow null
            val ts = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time
                ?: System.currentTimeMillis()
            val upd = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: ts
            StockAdjustmentEntity(
                id = doc.id,
                businessId = (d["businessId"] as? String).orEmpty(),
                productId = (d["productId"] as? String).orEmpty(),
                productBarcode = (d["productBarcode"] as? String).orEmpty(),
                productDescription = (d["productDescription"] as? String).orEmpty(),
                previousStock = (d["previousStock"] as? Number)?.toDouble() ?: 0.0,
                newStock = (d["newStock"] as? Number)?.toDouble() ?: 0.0,
                delta = (d["delta"] as? Number)?.toDouble() ?: 0.0,
                adjustmentMode = (d["adjustmentMode"] as? String).orEmpty(),
                reason = (d["reason"] as? String).orEmpty(),
                employeeId = (d["employeeId"] as? String).orEmpty(),
                employeeName = (d["employeeName"] as? String).orEmpty(),
                dateKey = (d["dateKey"] as? String).orEmpty(),
                createdAtMillis = ts,
                updatedAtMillis = upd
            )
        }

    suspend fun upsertBusiness(item: BusinessProfileEntity): Result<Unit> = safeWrite("businesses", item.id) { uid ->
        val ref = userDoc(uid).collection("businesses").document(item.id)
        val snap = ref.get().await()
        if (snap.exists()) {
            val patch = mutableMapOf<String, Any>(
                "name" to item.name.take(120),
                "rif" to item.rif.take(40),
                "businessType" to item.businessType.take(60),
                "phone" to item.phone.take(40),
                "address" to item.address.take(300),
                "posBanks" to item.posBanks.take(30),
                "pagoMovilBanks" to item.pagoMovilBanks.take(30),
                "nextControlNumber" to item.nextControlNumber.coerceAtLeast(1L),
                "dueAlertDays" to item.dueAlertDays.coerceIn(0L, 30L),
                "activePeriodStartMillis" to item.activePeriodStartMillis.coerceAtLeast(0L),
                "activePeriodLabel" to item.activePeriodLabel.take(80),
                "active" to item.active,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            item.logoBase64?.takeIf { it.length <= 250_000 }?.let { patch["logoBase64"] = it }
            ref.update(patch).await()
        } else {
            val payload = mutableMapOf<String, Any>(
                "userId" to uid,
                "name" to item.name.take(120),
                "rif" to item.rif.take(40),
                "businessType" to item.businessType.take(60),
                "phone" to item.phone.take(40),
                "address" to item.address.take(300),
                "posBanks" to item.posBanks.take(30),
                "pagoMovilBanks" to item.pagoMovilBanks.take(30),
                "nextControlNumber" to item.nextControlNumber.coerceAtLeast(1L),
                "dueAlertDays" to item.dueAlertDays.coerceIn(0L, 30L),
                "activePeriodStartMillis" to item.activePeriodStartMillis.coerceAtLeast(0L),
                "activePeriodLabel" to item.activePeriodLabel.take(80),
                "active" to item.active,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            item.logoBase64?.takeIf { it.length <= 250_000 }?.let { payload["logoBase64"] = it }
            ref.set(payload).await()
        }
    }

    suspend fun upsertEmployee(item: EmployeeEntity): Result<Unit> = safeWrite("employees", item.id) { uid ->
        val ref = userDoc(uid).collection("employees").document(item.id)
        val snap = ref.get().await()
        if (snap.exists()) {
            ref.update(
                mapOf(
                    "code" to item.code.take(20),
                    "name" to item.name.take(80),
                    "role" to item.role,
                    "pin" to item.pin.take(8),
                    "active" to item.active,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        } else {
            ref.set(
                mapOf(
                    "userId" to uid,
                    "businessId" to item.businessId,
                    "code" to item.code.take(20),
                    "name" to item.name.take(80),
                    "role" to item.role,
                    "pin" to item.pin.take(8),
                    "active" to item.active,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
    }

    suspend fun upsertProduct(item: ProductEntity): Result<Unit> = safeWrite("products", item.id) { uid ->
        val ref = userDoc(uid).collection("products").document(item.id)
        val snap = ref.get().await()
        if (snap.exists()) {
            ref.update(
                mapOf(
                    "barcode" to item.barcode.take(80),
                    "description" to item.description.take(200),
                    "stock" to item.stock,
                    "minStock" to item.minStock.coerceAtLeast(0.0),
                    "unitCostUsd" to item.unitCostUsd.coerceAtLeast(0.0),
                    "profitPercent" to item.profitPercent.coerceAtLeast(0.0),
                    "salePriceUsd" to item.salePriceUsd.coerceAtLeast(0.0),
                    "retailPercent" to item.retailPercent.coerceAtLeast(0.0),
                    "retailPriceUsd" to item.retailPriceUsd.coerceAtLeast(0.0),
                    "soldByWeight" to item.soldByWeight,
                    "category" to item.category.take(80),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        } else {
            ref.set(
                mapOf(
                    "userId" to uid,
                    "businessId" to item.businessId,
                    "barcode" to item.barcode.take(80),
                    "description" to item.description.take(200),
                    "stock" to item.stock,
                    "minStock" to item.minStock.coerceAtLeast(0.0),
                    "unitCostUsd" to item.unitCostUsd.coerceAtLeast(0.0),
                    "profitPercent" to item.profitPercent.coerceAtLeast(0.0),
                    "salePriceUsd" to item.salePriceUsd.coerceAtLeast(0.0),
                    "retailPercent" to item.retailPercent.coerceAtLeast(0.0),
                    "retailPriceUsd" to item.retailPriceUsd.coerceAtLeast(0.0),
                    "soldByWeight" to item.soldByWeight,
                    "category" to item.category.take(80),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
    }

    suspend fun upsertCombo(item: ComboEntity): Result<Unit> = safeWrite("combos", item.id) { uid ->
        val ref = userDoc(uid).collection("combos").document(item.id)
        val snap = ref.get().await()
        val itemMaps = item.items.take(30).map {
            mapOf("productId" to it.productId, "description" to it.description, "quantity" to it.quantity)
        }
        if (snap.exists()) {
            ref.update(
                mapOf(
                    "name" to item.name.take(120),
                    "comboPriceUsd" to item.comboPriceUsd.coerceAtLeast(0.0),
                    "items" to itemMaps,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        } else {
            ref.set(
                mapOf(
                    "userId" to uid,
                    "businessId" to item.businessId,
                    "name" to item.name.take(120),
                    "comboPriceUsd" to item.comboPriceUsd.coerceAtLeast(0.0),
                    "items" to itemMaps,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
    }

    suspend fun upsertCustomer(item: CustomerEntity): Result<Unit> = safeWrite("customers", item.id) { uid ->
        val ref = userDoc(uid).collection("customers").document(item.id)
        val snap = ref.get().await()
        if (snap.exists()) {
            ref.update(
                mapOf(
                    "docId" to item.docId.take(40),
                    "name" to item.name.take(120),
                    "phone" to item.phone.take(40),
                    "address" to item.address.take(300),
                    "notes" to item.notes.take(500),
                    "pendingDebtUsd" to item.pendingDebtUsd.coerceAtLeast(0.0),
                    "active" to item.active,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        } else {
            ref.set(
                mapOf(
                    "userId" to uid,
                    "businessId" to item.businessId,
                    "docId" to item.docId.take(40),
                    "name" to item.name.take(120),
                    "phone" to item.phone.take(40),
                    "address" to item.address.take(300),
                    "notes" to item.notes.take(500),
                    "pendingDebtUsd" to item.pendingDebtUsd.coerceAtLeast(0.0),
                    "active" to item.active,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
    }

    fun observeSuppliers(uid: String): Flow<List<SupplierEntity>> =
        safeCollectionFlow("suppliers", uid) { doc ->
            val d = doc.data ?: return@safeCollectionFlow null
            val ts = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time
                ?: System.currentTimeMillis()
            val upd = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: ts
            SupplierEntity(
                id = doc.id,
                businessId = (d["businessId"] as? String).orEmpty(),
                name = (d["name"] as? String).orEmpty(),
                rif = (d["rif"] as? String).orEmpty(),
                phone = (d["phone"] as? String).orEmpty(),
                contactName = (d["contactName"] as? String).orEmpty(),
                address = (d["address"] as? String).orEmpty(),
                notes = (d["notes"] as? String).orEmpty(),
                active = d["active"] as? Boolean ?: true,
                createdAtMillis = ts,
                updatedAtMillis = upd
            )
        }

    suspend fun upsertSupplier(item: SupplierEntity): Result<Unit> = safeWrite("suppliers", item.id) { uid ->
        val ref = userDoc(uid).collection("suppliers").document(item.id)
        val snap = ref.get().await()
        if (snap.exists()) {
            ref.update(
                mapOf(
                    "name" to item.name.take(120),
                    "rif" to item.rif.take(40),
                    "phone" to item.phone.take(40),
                    "contactName" to item.contactName.take(120),
                    "address" to item.address.take(300),
                    "notes" to item.notes.take(500),
                    "active" to item.active,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        } else {
            ref.set(
                mapOf(
                    "userId" to uid,
                    "businessId" to item.businessId,
                    "name" to item.name.take(120),
                    "rif" to item.rif.take(40),
                    "phone" to item.phone.take(40),
                    "contactName" to item.contactName.take(120),
                    "address" to item.address.take(300),
                    "notes" to item.notes.take(500),
                    "active" to item.active,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
    }

    suspend fun upsertTransaction(item: PosTransactionEntity): Result<Unit> = safeWrite("transactions", item.id) { uid ->
        val ref = userDoc(uid).collection("transactions").document(item.id)
        val snap = ref.get().await()
        val paymentMaps = item.payments.take(20).map {
            mapOf(
                "method" to it.method,
                "bank" to it.bank,
                "reference" to it.reference,
                "amountOriginal" to it.amountOriginal,
                "currency" to it.currency
            )
        }
        if (snap.exists()) {
            ref.update(
                mapOf(
                    "paidUsdEquivalent" to item.paidUsdEquivalent.coerceAtLeast(0.0),
                    "creditRemainingUsd" to item.creditRemainingUsd.coerceAtLeast(0.0),
                    "creditPaid" to item.creditPaid,
                    "forgivenUsd" to item.forgivenUsd.coerceAtLeast(0.0),
                    "payments" to paymentMaps,
                    "notes" to item.notes.take(500),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        } else {
            val itemMaps = item.items.take(100).map {
                mapOf(
                    "productId" to it.productId,
                    "barcode" to it.barcode,
                    "description" to it.description,
                    "quantity" to it.quantity,
                    "retailMode" to it.retailMode,
                    "soldByWeight" to it.soldByWeight,
                    "unitPriceUsd" to it.unitPriceUsd,
                    "totalUsd" to it.totalUsd,
                    "unitCostUsd" to it.unitCostUsd
                )
            }
            val changeMaps = item.changes.take(10).map {
                mapOf(
                    "method" to it.method,
                    "reference" to it.reference,
                    "amountOriginal" to it.amountOriginal,
                    "currency" to it.currency
                )
            }
            ref.set(
                mapOf(
                    "userId" to uid,
                    "businessId" to item.businessId,
                    "controlNumber" to item.controlNumber.coerceAtLeast(1L),
                    "suffix" to item.suffix.take(10),
                    "txType" to item.txType,
                    "employeeId" to item.employeeId.take(128),
                    "employeeName" to item.employeeName.take(80),
                    "customerId" to item.customerId.take(128),
                    "customerName" to item.customerName.take(120),
                    "customerDocId" to item.customerDocId.take(40),
                    "bcvRate" to item.bcvRate.coerceAtLeast(0.01),
                    "deliveryEnabled" to item.deliveryEnabled,
                    "deliveryAddress" to item.deliveryAddress.take(300),
                    "deliveryFeeUsd" to item.deliveryFeeUsd.coerceAtLeast(0.0),
                    "advanceAmountBs" to item.advanceAmountBs.coerceAtLeast(0.0),
                    "advanceTotalBs" to item.advanceTotalBs.coerceAtLeast(0.0),
                    "subtotalUsd" to item.subtotalUsd.coerceAtLeast(0.0),
                    "discountUsd" to item.discountUsd.coerceAtLeast(0.0),
                    "discountReason" to item.discountReason.take(200),
                    "discountAuthorizedById" to item.discountAuthorizedById.take(128),
                    "discountAuthorizedByName" to item.discountAuthorizedByName.take(80),
                    "discountAuthorizedByRole" to item.discountAuthorizedByRole.take(20),
                    "totalUsd" to item.totalUsd.coerceAtLeast(0.0),
                    "totalBs" to item.totalBs.coerceAtLeast(0L),
                    "paidUsdEquivalent" to item.paidUsdEquivalent.coerceAtLeast(0.0),
                    "creditRemainingUsd" to item.creditRemainingUsd.coerceAtLeast(0.0),
                    "creditPaid" to item.creditPaid,
                    "forgivenUsd" to item.forgivenUsd.coerceAtLeast(0.0),
                    "items" to itemMaps,
                    "payments" to paymentMaps,
                    "changes" to changeMaps,
                    "notes" to item.notes.take(500),
                    "dateKey" to item.dateKey.take(10).padEnd(10, '0'),
                    "sourceTxId" to item.sourceTxId.take(128),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
    }

    suspend fun upsertSupplierInvoice(item: SupplierInvoiceEntity): Result<Unit> =
        safeWrite("supplierInvoices", item.id) { uid ->
            val ref = userDoc(uid).collection("supplierInvoices").document(item.id)
            val snap = ref.get().await()
            if (snap.exists()) {
                ref.update(
                    mapOf(
                        "supplierId" to item.supplierId.take(128),
                        "supplierName" to item.supplierName.take(120),
                        "paidUsd" to item.paidUsd.coerceAtLeast(0.0),
                        "remainingUsd" to item.remainingUsd.coerceAtLeast(0.0),
                        "paid" to item.paid,
                        "paidDateMillis" to item.paidDateMillis.coerceAtLeast(0L),
                        "paymentMethod" to item.paymentMethod.take(60),
                        "paymentReference" to item.paymentReference.take(80),
                        "attachmentMimeType" to item.attachmentMimeType.take(80),
                        "notes" to item.notes.take(500),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                val itemMaps = item.items.take(100).map {
                    mapOf(
                        "productId" to it.productId,
                        "barcode" to it.barcode,
                        "description" to it.description,
                        "quantity" to it.quantity,
                        "unitCostUsd" to it.unitCostUsd,
                        "ivaPercent" to it.ivaPercent,
                        "profitPercent" to it.profitPercent
                    )
                }
                ref.set(
                    mapOf(
                        "userId" to uid,
                        "businessId" to item.businessId,
                        "supplierId" to item.supplierId.take(128),
                        "supplierName" to item.supplierName.take(120),
                        "invoiceNumber" to item.invoiceNumber.take(60),
                        "invoiceDateMillis" to item.invoiceDateMillis.coerceAtLeast(0L),
                        "paymentCondition" to item.paymentCondition,
                        "paymentMethod" to item.paymentMethod.take(60),
                        "paymentReference" to item.paymentReference.take(80),
                        "creditDays" to item.creditDays.coerceAtLeast(0L),
                        "dueDateMillis" to item.dueDateMillis.coerceAtLeast(0L),
                        "earlyDiscountDays" to item.earlyDiscountDays.coerceAtLeast(0L),
                        "earlyDiscountPercent" to item.earlyDiscountPercent.coerceAtLeast(0.0),
                        "totalUsd" to item.totalUsd.coerceAtLeast(0.0),
                        "paidUsd" to item.paidUsd.coerceAtLeast(0.0),
                        "remainingUsd" to item.remainingUsd.coerceAtLeast(0.0),
                        "paid" to item.paid,
                        "paidDateMillis" to item.paidDateMillis.coerceAtLeast(0L),
                        "manualPayable" to item.manualPayable,
                        "payableCategory" to item.payableCategory,
                        "recurrence" to item.recurrence,
                        "attachmentMimeType" to item.attachmentMimeType.take(80),
                        "notes" to item.notes.take(500),
                        "items" to itemMaps,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
        }

    suspend fun upsertSupplierPayment(item: SupplierPaymentEntity): Result<Unit> =
        safeWrite("supplierPayments", item.id) { uid ->
            val ref = userDoc(uid).collection("supplierPayments").document(item.id)
            val allocMaps = item.allocations.take(50).map {
                mapOf(
                    "invoiceId" to it.invoiceId,
                    "invoiceNumber" to it.invoiceNumber,
                    "invoiceTotalUsd" to it.invoiceTotalUsd,
                    "previousRemainingUsd" to it.previousRemainingUsd,
                    "amountAppliedUsd" to it.amountAppliedUsd,
                    "discountAppliedUsd" to it.discountAppliedUsd,
                    "newRemainingUsd" to it.newRemainingUsd,
                    "settled" to it.settled
                )
            }
            val snap = ref.get().await()
            if (snap.exists()) {
                ref.update(
                    mapOf(
                        "reference" to item.reference.take(80),
                        "bank" to item.bank.take(80),
                        "recipientName" to item.recipientName.take(120),
                        "recipientPhone" to item.recipientPhone.take(40),
                        "recipientDocId" to item.recipientDocId.take(40),
                        "notes" to item.notes.take(500),
                        "allocations" to allocMaps,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                ref.set(
                    mapOf(
                        "userId" to uid,
                        "businessId" to item.businessId,
                        "supplierName" to item.supplierName.take(120),
                        "paymentDateMillis" to item.paymentDateMillis.coerceAtLeast(0L),
                        "paymentMethod" to item.paymentMethod.take(60),
                        "bank" to item.bank.take(80),
                        "recipientName" to item.recipientName.take(120),
                        "recipientPhone" to item.recipientPhone.take(40),
                        "recipientDocId" to item.recipientDocId.take(40),
                        "reference" to item.reference.take(80),
                        "currency" to item.currency.take(10),
                        "amountOriginal" to item.amountOriginal.coerceAtLeast(0.0),
                        "bcvRate" to item.bcvRate.coerceAtLeast(0.01),
                        "totalPaidUsd" to item.totalPaidUsd.coerceAtLeast(0.0),
                        "totalPaidBs" to item.totalPaidBs.coerceAtLeast(0L),
                        "earlyDiscountUsd" to item.earlyDiscountUsd.coerceAtLeast(0.0),
                        "allocations" to allocMaps,
                        "notes" to item.notes.take(500),
                        "dateKey" to item.dateKey.take(10),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
        }

    suspend fun upsertExpense(item: ExpenseEntity): Result<Unit> = safeWrite("expenses", item.id) { uid ->
        val ref = userDoc(uid).collection("expenses").document(item.id)
        val snap = ref.get().await()
        if (snap.exists()) {
            ref.update(
                mapOf(
                    "category" to item.category,
                    "description" to item.description.take(200),
                    "currency" to item.currency,
                    "amountOriginal" to item.amountOriginal.coerceAtLeast(0.0),
                    "bcvRate" to item.bcvRate.coerceAtLeast(0.01),
                    "amountUsd" to item.amountUsd.coerceAtLeast(0.0),
                    "amountBs" to item.amountBs.coerceAtLeast(0L),
                    "paymentMethod" to item.paymentMethod.take(60),
                    "reference" to item.reference.take(80),
                    "dateKey" to item.dateKey.take(10),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        } else {
            ref.set(
                mapOf(
                    "userId" to uid,
                    "businessId" to item.businessId,
                    "category" to item.category,
                    "description" to item.description.take(200),
                    "currency" to item.currency,
                    "amountOriginal" to item.amountOriginal.coerceAtLeast(0.0),
                    "bcvRate" to item.bcvRate.coerceAtLeast(0.01),
                    "amountUsd" to item.amountUsd.coerceAtLeast(0.0),
                    "amountBs" to item.amountBs.coerceAtLeast(0L),
                    "paymentMethod" to item.paymentMethod.take(60),
                    "reference" to item.reference.take(80),
                    "dateKey" to item.dateKey.take(10),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
    }

    suspend fun upsertDailyClosing(item: DailyClosingEntity): Result<Unit> =
        safeWrite("dailyClosings", item.id) { uid ->
            val ref = userDoc(uid).collection("dailyClosings").document(item.id)
            val snap = ref.get().await()
            if (snap.exists()) {
                ref.update(
                    mapOf(
                        "bcvRate" to item.bcvRate.coerceAtLeast(0.01),
                        "totalIncomeUsd" to item.totalIncomeUsd.coerceAtLeast(0.0),
                        "totalIncomeBs" to item.totalIncomeBs.coerceAtLeast(0L),
                        "totalChangeBs" to item.totalChangeBs.coerceAtLeast(0L),
                        "totalChangeUsd" to item.totalChangeUsd.coerceAtLeast(0.0),
                        "totalExpensesUsd" to item.totalExpensesUsd.coerceAtLeast(0.0),
                        "totalExpensesBs" to item.totalExpensesBs.coerceAtLeast(0L),
                        "netCashUsd" to item.netCashUsd,
                        "netCashBs" to item.netCashBs,
                        "notes" to item.notes.take(500),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                ref.set(
                    mapOf(
                        "userId" to uid,
                        "businessId" to item.businessId,
                        "dateKey" to item.dateKey.take(10),
                        "bcvRate" to item.bcvRate.coerceAtLeast(0.01),
                        "totalIncomeUsd" to item.totalIncomeUsd.coerceAtLeast(0.0),
                        "totalIncomeBs" to item.totalIncomeBs.coerceAtLeast(0L),
                        "totalChangeBs" to item.totalChangeBs.coerceAtLeast(0L),
                        "totalChangeUsd" to item.totalChangeUsd.coerceAtLeast(0.0),
                        "totalExpensesUsd" to item.totalExpensesUsd.coerceAtLeast(0.0),
                        "totalExpensesBs" to item.totalExpensesBs.coerceAtLeast(0L),
                        "netCashUsd" to item.netCashUsd,
                        "netCashBs" to item.netCashBs,
                        "notes" to item.notes.take(500),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
        }

    suspend fun upsertHeldInvoice(item: HeldInvoiceEntity): Result<Unit> =
        safeWrite("heldInvoices", item.id) { uid ->
            val ref = userDoc(uid).collection("heldInvoices").document(item.id)
            val itemMaps = item.items.take(100).map {
                mapOf(
                    "productId" to it.productId,
                    "barcode" to it.barcode,
                    "description" to it.description,
                    "quantity" to it.quantity,
                    "retailMode" to it.retailMode,
                    "soldByWeight" to it.soldByWeight,
                    "unitPriceUsd" to it.unitPriceUsd,
                    "totalUsd" to it.totalUsd,
                    "unitCostUsd" to it.unitCostUsd
                )
            }
            val snap = ref.get().await()
            if (snap.exists()) {
                ref.update(
                    mapOf(
                        "label" to item.label.take(100),
                        "customerId" to item.customerId.take(128),
                        "customerName" to item.customerName.take(120),
                        "deliveryEnabled" to item.deliveryEnabled,
                        "deliveryAddress" to item.deliveryAddress.take(300),
                        "deliveryFeeUsd" to item.deliveryFeeUsd.coerceAtLeast(0.0),
                        "advanceBs" to item.advanceBs.coerceAtLeast(0.0),
                        "items" to itemMaps,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                ref.set(
                    mapOf(
                        "userId" to uid,
                        "businessId" to item.businessId,
                        "label" to item.label.take(100),
                        "customerId" to item.customerId.take(128),
                        "customerName" to item.customerName.take(120),
                        "deliveryEnabled" to item.deliveryEnabled,
                        "deliveryAddress" to item.deliveryAddress.take(300),
                        "deliveryFeeUsd" to item.deliveryFeeUsd.coerceAtLeast(0.0),
                        "advanceBs" to item.advanceBs.coerceAtLeast(0.0),
                        "items" to itemMaps,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
        }

    suspend fun deleteDocument(collection: String, docId: String): Result<Unit> {
        val uid = auth.currentUser?.uid
        val path = "users/${uid ?: "unauthenticated"}/$collection/$docId"
        return try {
            val validUid = requireUserId()
            require(docId.isNotBlank()) { "Document ID cannot be blank" }
            userDoc(validUid).collection(collection).document(docId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun upsertStockAdjustment(item: StockAdjustmentEntity): Result<Unit> =
        safeWrite("stockAdjustments", item.id) { uid ->
            val ref = userDoc(uid).collection("stockAdjustments").document(item.id)
            ref.set(
                mapOf(
                    "userId" to uid,
                    "businessId" to item.businessId,
                    "productId" to item.productId,
                    "productBarcode" to item.productBarcode.take(80),
                    "productDescription" to item.productDescription.take(200),
                    "previousStock" to item.previousStock.coerceAtLeast(0.0),
                    "newStock" to item.newStock.coerceAtLeast(0.0),
                    "delta" to item.delta,
                    "adjustmentMode" to item.adjustmentMode,
                    "reason" to item.reason.take(200),
                    "employeeId" to item.employeeId.take(128),
                    "employeeName" to item.employeeName.take(80),
                    "dateKey" to item.dateKey.take(10),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }

    suspend fun deleteBusinessCollections(collections: List<String>, businessId: String): Result<Int> {
        val uid = auth.currentUser?.uid
        val path = "users/${uid ?: "unauthenticated"}/reset/$businessId"
        return try {
            val validUid = requireUserId()
            require(businessId.isNotBlank()) { "Business ID cannot be blank" }
            var totalDeleted = 0
            for (collectionName in collections) {
                val snap = userDoc(validUid).collection(collectionName)
                    .whereEqualTo("businessId", businessId)
                    .get()
                    .await()
                val docs = snap.documents
                for (chunk in docs.chunked(400)) {
                    val batch = db.batch()
                    chunk.forEach { doc -> batch.delete(doc.reference) }
                    batch.commit().await()
                    totalDeleted += chunk.size
                }
            }
            Result.success(totalDeleted)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun resetCustomerDebtsInBusiness(businessId: String): Result<Unit> {
        val uid = auth.currentUser?.uid
        val path = "users/${uid ?: "unauthenticated"}/customers"
        return try {
            val validUid = requireUserId()
            require(businessId.isNotBlank()) { "Business ID cannot be blank" }
            val snap = userDoc(validUid).collection("customers")
                .whereEqualTo("businessId", businessId)
                .get()
                .await()
            val docs = snap.documents.filter { ((it.data?.get("pendingDebtUsd") as? Number)?.toDouble() ?: 0.0) > 0.0 }
            for (chunk in docs.chunked(400)) {
                val batch = db.batch()
                chunk.forEach { doc ->
                    batch.update(
                        doc.reference,
                        mapOf(
                            "pendingDebtUsd" to 0.0,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    private suspend fun safeWrite(
        collection: String,
        docId: String,
        block: suspend (String) -> Unit
    ): Result<Unit> {
        val uid = auth.currentUser?.uid
        val path = "users/${uid ?: "unauthenticated"}/$collection/$docId"
        return try {
            val validUid = requireUserId()
            require(docId.isNotBlank()) { "Document ID cannot be blank" }
            block(validUid)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    private fun parseCartItems(raw: Any?): List<CartLineItem> =
        (raw as? List<*>)?.mapNotNull { entry ->
            val m = entry as? Map<*, *> ?: return@mapNotNull null
            CartLineItem(
                productId = (m["productId"] as? String).orEmpty(),
                barcode = (m["barcode"] as? String).orEmpty(),
                description = (m["description"] as? String).orEmpty(),
                quantity = (m["quantity"] as? Number)?.toDouble() ?: 1.0,
                retailMode = m["retailMode"] as? Boolean ?: false,
                soldByWeight = m["soldByWeight"] as? Boolean ?: false,
                unitPriceUsd = (m["unitPriceUsd"] as? Number)?.toDouble() ?: 0.0,
                totalUsd = (m["totalUsd"] as? Number)?.toDouble() ?: 0.0,
                unitCostUsd = (m["unitCostUsd"] as? Number)?.toDouble() ?: 0.0
            )
        } ?: emptyList()

    private fun parsePaymentSplits(raw: Any?): List<PaymentSplit> =
        (raw as? List<*>)?.mapNotNull { entry ->
            val m = entry as? Map<*, *> ?: return@mapNotNull null
            PaymentSplit(
                method = (m["method"] as? String).orEmpty(),
                bank = (m["bank"] as? String).orEmpty(),
                reference = (m["reference"] as? String).orEmpty(),
                amountOriginal = (m["amountOriginal"] as? Number)?.toDouble() ?: 0.0,
                currency = (m["currency"] as? String).orEmpty()
            )
        } ?: emptyList()

    private fun parseChangeSplits(raw: Any?): List<ChangeSplit> =
        (raw as? List<*>)?.mapNotNull { entry ->
            val m = entry as? Map<*, *> ?: return@mapNotNull null
            ChangeSplit(
                method = (m["method"] as? String).orEmpty(),
                reference = (m["reference"] as? String).orEmpty(),
                amountOriginal = (m["amountOriginal"] as? Number)?.toDouble() ?: 0.0,
                currency = (m["currency"] as? String).orEmpty()
            )
        } ?: emptyList()

    private companion object {
        const val TAG = "FirestoreSyncRepo"
    }
}
