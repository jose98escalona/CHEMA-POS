import { initializeApp, getApps, deleteApp } from 'https://www.gstatic.com/firebasejs/11.4.0/firebase-app.js';
import {
  getAuth,
  setPersistence,
  browserLocalPersistence,
  onAuthStateChanged,
  signInWithEmailAndPassword,
  createUserWithEmailAndPassword,
  sendPasswordResetEmail,
  signOut
} from 'https://www.gstatic.com/firebasejs/11.4.0/firebase-auth.js';
import {
  initializeFirestore,
  getFirestore,
  persistentLocalCache,
  persistentMultipleTabManager,
  collection,
  doc,
  getDoc,
  setDoc,
  updateDoc,
  deleteDoc,
  onSnapshot,
  serverTimestamp
} from 'https://www.gstatic.com/firebasejs/11.4.0/firebase-firestore.js';
import { FIRESTORE_DATABASE_ID, isFirebaseConfigValid } from '../firebase-config.js';

let appInstance = null;
let authInstance = null;
let dbInstance = null;

export function getFirebaseHandles() {
  return { app: appInstance, auth: authInstance, db: dbInstance };
}

export async function initFirebaseServices(config) {
  if (!isFirebaseConfigValid(config)) {
    throw new Error('Falta configurar apiKey y appId de Firebase Web.');
  }
  const existing = getApps();
  if (existing.length > 0 && appInstance) {
    return { app: appInstance, auth: authInstance, db: dbInstance };
  }
  if (existing.length > 0) {
    await Promise.all(existing.map((a) => deleteApp(a).catch(() => {})));
  }

  appInstance = initializeApp({
    apiKey: config.apiKey,
    authDomain: config.authDomain,
    projectId: config.projectId,
    storageBucket: config.storageBucket,
    messagingSenderId: config.messagingSenderId,
    appId: config.appId
  });

  authInstance = getAuth(appInstance);
  await setPersistence(authInstance, browserLocalPersistence).catch(() => {});

  const dbId = config.databaseId || FIRESTORE_DATABASE_ID;
  try {
    dbInstance = initializeFirestore(
      appInstance,
      { localCache: persistentLocalCache({ tabManager: persistentMultipleTabManager() }) },
      dbId
    );
  } catch {
    dbInstance = getFirestore(appInstance, dbId);
  }

  return { app: appInstance, auth: authInstance, db: dbInstance };
}

export function subscribeAuthChanges(cb) {
  if (!authInstance) return () => {};
  return onAuthStateChanged(authInstance, cb);
}

export async function emailSignIn(email, password) {
  if (!authInstance) throw new Error('Firebase no inicializado.');
  return signInWithEmailAndPassword(authInstance, String(email).trim(), password);
}

export async function emailRegister(email, password) {
  if (!authInstance) throw new Error('Firebase no inicializado.');
  return createUserWithEmailAndPassword(authInstance, String(email).trim(), password);
}

export async function emailPasswordReset(email) {
  if (!authInstance) throw new Error('Firebase no inicializado.');
  return sendPasswordResetEmail(authInstance, String(email).trim());
}

export async function firebaseSignOut() {
  if (!authInstance) return;
  await signOut(authInstance);
}

export function mapAuthErrorMessage(err) {
  const code = String(err?.code || '');
  const msg = String(err?.message || '');
  if (code.includes('invalid-credential') || code.includes('wrong-password')) {
    return 'Correo o contraseña incorrectos.';
  }
  if (code.includes('user-not-found')) {
    return 'No existe ninguna cuenta registrada con ese correo.';
  }
  if (code.includes('email-already-in-use')) {
    return 'Ese correo ya está registrado. Cambia a "Iniciar sesión".';
  }
  if (code.includes('invalid-email')) {
    return 'El formato del correo electrónico no es válido.';
  }
  if (code.includes('weak-password')) {
    return 'La contraseña debe tener al menos 6 caracteres.';
  }
  if (code.includes('operation-not-allowed')) {
    return 'Debes activar "Correo electrónico/Contraseña" en Firebase Console → Authentication → Sign-in method.';
  }
  if (code.includes('unauthorized-domain')) {
    return 'Agrega este dominio a Authentication → Settings → Authorized domains en Firebase Console.';
  }
  if (code.includes('network-request-failed')) {
    return 'Sin conexión a internet para autenticar.';
  }
  return msg || 'Error de autenticación en Firebase.';
}

function timestampToMillis(ts) {
  if (!ts) return Date.now();
  if (typeof ts.toMillis === 'function') return ts.toMillis();
  if (typeof ts.seconds === 'number') return ts.seconds * 1000;
  return Date.now();
}

function cacheKey(uid, colName) {
  return `chema_cache_${uid}_${colName}`;
}

export function loadCachedCollection(uid, colName) {
  try {
    const raw = localStorage.getItem(cacheKey(uid, colName));
    return raw ? JSON.parse(raw) : [];
  } catch {
    return [];
  }
}

function saveCachedCollection(uid, colName, list) {
  try {
    localStorage.setItem(cacheKey(uid, colName), JSON.stringify(list));
  } catch {
    // quota exceeded: ignore silently
  }
}

export const SYNCED_COLLECTIONS = [
  'businesses',
  'employees',
  'products',
  'combos',
  'customers',
  'transactions',
  'supplierInvoices',
  'supplierPayments',
  'expenses',
  'dailyClosings',
  'heldInvoices',
  'stockAdjustments',
  'suppliers'
];

function mapDoc(colName, docSnap) {
  const d = docSnap.data() || {};
  const ts = timestampToMillis(d.createdAt);
  const upd = timestampToMillis(d.updatedAt) || ts;
  const base = { id: docSnap.id, createdAtMillis: ts, updatedAtMillis: upd };

  switch (colName) {
    case 'businesses':
      return {
        ...base,
        name: String(d.name || ''),
        rif: String(d.rif || ''),
        businessType: String(d.businessType || ''),
        phone: String(d.phone || ''),
        address: String(d.address || ''),
        logoBase64: d.logoBase64 || null,
        posBanks: Array.isArray(d.posBanks) ? d.posBanks : ['BBVA Provincial', 'Banplus', 'Mercantil', 'Banesco'],
        pagoMovilBanks: Array.isArray(d.pagoMovilBanks) ? d.pagoMovilBanks : ['Banco de Venezuela', 'Banplus', 'Banesco', 'Mercantil', 'BBVA Provincial'],
        nextControlNumber: Number(d.nextControlNumber || 1),
        dueAlertDays: Number(d.dueAlertDays ?? 2),
        activePeriodStartMillis: Number(d.activePeriodStartMillis || 0),
        activePeriodLabel: String(d.activePeriodLabel || ''),
        active: d.active !== false
      };
    case 'employees':
      return {
        ...base,
        businessId: String(d.businessId || ''),
        code: String(d.code || ''),
        name: String(d.name || ''),
        role: String(d.role || 'CASHIER'),
        pin: String(d.pin || '0000'),
        active: d.active !== false
      };
    case 'products':
      return {
        ...base,
        businessId: String(d.businessId || ''),
        barcode: String(d.barcode || ''),
        description: String(d.description || ''),
        stock: Number(d.stock || 0),
        minStock: Number(d.minStock || 0),
        unitCostUsd: Number(d.unitCostUsd || 0),
        profitPercent: Number(d.profitPercent || 0),
        salePriceUsd: Number(d.salePriceUsd || 0),
        retailPercent: Number(d.retailPercent || 0),
        retailPriceUsd: Number(d.retailPriceUsd || 0),
        soldByWeight: Boolean(d.soldByWeight),
        category: String(d.category || '')
      };
    case 'combos':
      return {
        ...base,
        businessId: String(d.businessId || ''),
        name: String(d.name || ''),
        comboPriceUsd: Number(d.comboPriceUsd || 0),
        items: Array.isArray(d.items) ? d.items : []
      };
    case 'customers':
      return {
        ...base,
        businessId: String(d.businessId || ''),
        docId: String(d.docId || ''),
        name: String(d.name || ''),
        phone: String(d.phone || ''),
        address: String(d.address || ''),
        notes: String(d.notes || ''),
        pendingDebtUsd: Number(d.pendingDebtUsd || 0),
        active: d.active !== false
      };
    case 'transactions':
      return {
        ...base,
        businessId: String(d.businessId || ''),
        controlNumber: Number(d.controlNumber || 1),
        suffix: String(d.suffix || '_V'),
        txType: String(d.txType || 'SALE'),
        employeeId: String(d.employeeId || ''),
        employeeName: String(d.employeeName || ''),
        customerId: String(d.customerId || ''),
        customerName: String(d.customerName || ''),
        customerDocId: String(d.customerDocId || ''),
        bcvRate: Number(d.bcvRate || 1),
        deliveryEnabled: Boolean(d.deliveryEnabled),
        deliveryAddress: String(d.deliveryAddress || ''),
        deliveryFeeUsd: Number(d.deliveryFeeUsd || 0),
        advanceAmountBs: Number(d.advanceAmountBs || 0),
        advanceTotalBs: Number(d.advanceTotalBs || 0),
        subtotalUsd: Number(d.subtotalUsd || 0),
        discountUsd: Number(d.discountUsd || 0),
        discountReason: String(d.discountReason || ''),
        discountAuthorizedById: String(d.discountAuthorizedById || ''),
        discountAuthorizedByName: String(d.discountAuthorizedByName || ''),
        discountAuthorizedByRole: String(d.discountAuthorizedByRole || ''),
        totalUsd: Number(d.totalUsd || 0),
        totalBs: Number(d.totalBs || 0),
        paidUsdEquivalent: Number(d.paidUsdEquivalent || 0),
        creditRemainingUsd: Number(d.creditRemainingUsd || 0),
        creditPaid: d.creditPaid !== false,
        forgivenUsd: Number(d.forgivenUsd || 0),
        items: Array.isArray(d.items) ? d.items : [],
        payments: Array.isArray(d.payments) ? d.payments : [],
        changes: Array.isArray(d.changes) ? d.changes : [],
        notes: String(d.notes || ''),
        dateKey: String(d.dateKey || ''),
        sourceTxId: String(d.sourceTxId || '')
      };
    case 'supplierInvoices':
      return {
        ...base,
        businessId: String(d.businessId || ''),
        supplierId: String(d.supplierId || ''),
        supplierName: String(d.supplierName || ''),
        invoiceNumber: String(d.invoiceNumber || ''),
        invoiceDateMillis: Number(d.invoiceDateMillis || ts),
        paymentCondition: String(d.paymentCondition || 'CASH'),
        paymentMethod: String(d.paymentMethod || ''),
        paymentReference: String(d.paymentReference || ''),
        creditDays: Number(d.creditDays || 0),
        dueDateMillis: Number(d.dueDateMillis || ts),
        earlyDiscountDays: Number(d.earlyDiscountDays || 0),
        earlyDiscountPercent: Number(d.earlyDiscountPercent || 0),
        totalUsd: Number(d.totalUsd || 0),
        paidUsd: Number(d.paidUsd || 0),
        remainingUsd: Number(d.remainingUsd || 0),
        paid: Boolean(d.paid),
        paidDateMillis: Number(d.paidDateMillis || 0),
        manualPayable: Boolean(d.manualPayable),
        payableCategory: String(d.payableCategory || 'SUPPLIER'),
        recurrence: String(d.recurrence || 'ONE_TIME'),
        attachmentMimeType: String(d.attachmentMimeType || ''),
        notes: String(d.notes || ''),
        items: Array.isArray(d.items) ? d.items : []
      };
    case 'supplierPayments':
      return {
        ...base,
        businessId: String(d.businessId || ''),
        supplierName: String(d.supplierName || ''),
        paymentDateMillis: Number(d.paymentDateMillis || ts),
        paymentMethod: String(d.paymentMethod || ''),
        bank: String(d.bank || ''),
        recipientName: String(d.recipientName || ''),
        recipientPhone: String(d.recipientPhone || ''),
        recipientDocId: String(d.recipientDocId || ''),
        reference: String(d.reference || ''),
        currency: String(d.currency || 'USD'),
        amountOriginal: Number(d.amountOriginal || 0),
        bcvRate: Number(d.bcvRate || 1),
        totalPaidUsd: Number(d.totalPaidUsd || 0),
        totalPaidBs: Number(d.totalPaidBs || 0),
        earlyDiscountUsd: Number(d.earlyDiscountUsd || 0),
        allocations: Array.isArray(d.allocations) ? d.allocations : [],
        notes: String(d.notes || ''),
        dateKey: String(d.dateKey || '')
      };
    case 'expenses':
      return {
        ...base,
        businessId: String(d.businessId || ''),
        category: String(d.category || 'OTHER'),
        description: String(d.description || ''),
        currency: String(d.currency || 'BS'),
        amountOriginal: Number(d.amountOriginal || 0),
        bcvRate: Number(d.bcvRate || 1),
        amountUsd: Number(d.amountUsd || 0),
        amountBs: Number(d.amountBs || 0),
        paymentMethod: String(d.paymentMethod || ''),
        reference: String(d.reference || ''),
        dateKey: String(d.dateKey || '')
      };
    case 'dailyClosings':
      return {
        ...base,
        businessId: String(d.businessId || ''),
        dateKey: String(d.dateKey || ''),
        bcvRate: Number(d.bcvRate || 1),
        totalIncomeUsd: Number(d.totalIncomeUsd || 0),
        totalIncomeBs: Number(d.totalIncomeBs || 0),
        totalChangeBs: Number(d.totalChangeBs || 0),
        totalChangeUsd: Number(d.totalChangeUsd || 0),
        totalExpensesUsd: Number(d.totalExpensesUsd || 0),
        totalExpensesBs: Number(d.totalExpensesBs || 0),
        netCashUsd: Number(d.netCashUsd || 0),
        netCashBs: Number(d.netCashBs || 0),
        notes: String(d.notes || '')
      };
    case 'heldInvoices':
      return {
        ...base,
        businessId: String(d.businessId || ''),
        label: String(d.label || ''),
        customerId: String(d.customerId || ''),
        customerName: String(d.customerName || ''),
        deliveryEnabled: Boolean(d.deliveryEnabled),
        deliveryAddress: String(d.deliveryAddress || ''),
        deliveryFeeUsd: Number(d.deliveryFeeUsd || 0),
        advanceBs: Number(d.advanceBs || 0),
        items: Array.isArray(d.items) ? d.items : []
      };
    case 'stockAdjustments':
      return {
        ...base,
        businessId: String(d.businessId || ''),
        productId: String(d.productId || ''),
        productBarcode: String(d.productBarcode || ''),
        productDescription: String(d.productDescription || ''),
        previousStock: Number(d.previousStock || 0),
        newStock: Number(d.newStock || 0),
        delta: Number(d.delta || 0),
        adjustmentMode: String(d.adjustmentMode || 'SET_EXACT'),
        reason: String(d.reason || ''),
        employeeId: String(d.employeeId || ''),
        employeeName: String(d.employeeName || ''),
        dateKey: String(d.dateKey || '')
      };
    case 'suppliers':
      return {
        ...base,
        businessId: String(d.businessId || ''),
        name: String(d.name || ''),
        rif: String(d.rif || ''),
        phone: String(d.phone || ''),
        contactName: String(d.contactName || ''),
        address: String(d.address || ''),
        notes: String(d.notes || ''),
        active: d.active !== false
      };
    default:
      return { ...base, ...d };
  }
}

export function observeAllUserCollections(uid, onCollectionUpdate, onError) {
  if (!dbInstance || !uid) return () => {};
  const unsubs = SYNCED_COLLECTIONS.map((colName) => {
    const colRef = collection(dbInstance, 'users', uid, colName);
    return onSnapshot(
      colRef,
      { includeMetadataChanges: true },
      (snapshot) => {
        const list = snapshot.docs.map((docSnap) => mapDoc(colName, docSnap));
        saveCachedCollection(uid, colName, list);
        onCollectionUpdate(colName, list, { fromCache: snapshot.metadata.fromCache, hasPendingWrites: snapshot.metadata.hasPendingWrites });
      },
      (err) => {
        if (onError) onError(colName, err);
      }
    );
  });
  return () => unsubs.forEach((u) => { try { u(); } catch {} });
}

function sanitizeId(id) {
  return String(id || '').replace(/[^a-zA-Z0-9_-]/g, '_').slice(0, 128);
}

async function upsertDoc(uid, colName, id, buildUpdatePatch, buildCreatePayload) {
  if (!dbInstance || !uid) throw new Error('Inicia sesión para guardar en la nube.');
  const docId = sanitizeId(id);
  const ref = doc(dbInstance, 'users', uid, colName, docId);
  const snap = await getDoc(ref);
  if (snap.exists()) {
    await updateDoc(ref, { ...buildUpdatePatch(), updatedAt: serverTimestamp() });
  } else {
    await setDoc(ref, { ...buildCreatePayload(uid), createdAt: serverTimestamp(), updatedAt: serverTimestamp() });
  }
}

export async function upsertBusinessCloud(uid, item) {
  const baseFields = {
    name: String(item.name || '').slice(0, 120),
    rif: String(item.rif || '').slice(0, 40),
    businessType: String(item.businessType || 'Minimarket / Charcutería').slice(0, 60),
    phone: String(item.phone || '').slice(0, 40),
    address: String(item.address || '').slice(0, 300),
    posBanks: (item.posBanks || ['BBVA Provincial', 'Banplus', 'Mercantil', 'Banesco']).slice(0, 30),
    pagoMovilBanks: (item.pagoMovilBanks || ['Banco de Venezuela', 'Banplus', 'Banesco', 'Mercantil', 'BBVA Provincial']).slice(0, 30),
    nextControlNumber: Math.max(1, Math.round(Number(item.nextControlNumber) || 1)),
    dueAlertDays: Math.min(30, Math.max(0, Math.round(Number(item.dueAlertDays ?? 2)))),
    activePeriodStartMillis: Math.max(0, Math.round(Number(item.activePeriodStartMillis) || 0)),
    activePeriodLabel: String(item.activePeriodLabel || '').slice(0, 80),
    active: item.active !== false
  };
  if (item.logoBase64 && String(item.logoBase64).length <= 250000) {
    baseFields.logoBase64 = String(item.logoBase64);
  }
  await upsertDoc(
    uid,
    'businesses',
    item.id,
    () => baseFields,
    (userId) => ({ userId, ...baseFields })
  );
}

export async function upsertEmployeeCloud(uid, item) {
  const updateFields = {
    code: String(item.code || 'E01').slice(0, 20),
    name: String(item.name || '').slice(0, 80),
    role: item.role === 'ADMIN' ? 'ADMIN' : 'CASHIER',
    pin: String(item.pin || '0000').slice(0, 8).padEnd(4, '0'),
    active: item.active !== false
  };
  await upsertDoc(
    uid,
    'employees',
    item.id,
    () => updateFields,
    (userId) => ({ userId, businessId: sanitizeId(item.businessId), ...updateFields })
  );
}

export async function upsertProductCloud(uid, item) {
  const updateFields = {
    barcode: String(item.barcode || 'SIN-COD').slice(0, 80),
    description: String(item.description || '').slice(0, 200),
    stock: Number(item.stock) || 0,
    minStock: Math.max(0, Number(item.minStock) || 0),
    unitCostUsd: Math.max(0, Number(item.unitCostUsd) || 0),
    profitPercent: Math.max(0, Number(item.profitPercent) || 0),
    salePriceUsd: Math.max(0, Number(item.salePriceUsd) || 0),
    retailPercent: Math.max(0, Number(item.retailPercent) || 0),
    retailPriceUsd: Math.max(0, Number(item.retailPriceUsd) || 0),
    soldByWeight: Boolean(item.soldByWeight),
    category: String(item.category || '').slice(0, 80)
  };
  await upsertDoc(
    uid,
    'products',
    item.id,
    () => updateFields,
    (userId) => ({ userId, businessId: sanitizeId(item.businessId), ...updateFields })
  );
}

export async function upsertComboCloud(uid, item) {
  const items = (item.items || []).slice(0, 30).map((it) => ({
    productId: String(it.productId || ''),
    description: String(it.description || ''),
    quantity: Number(it.quantity) || 1
  }));
  const updateFields = {
    name: String(item.name || '').slice(0, 120),
    comboPriceUsd: Math.max(0, Number(item.comboPriceUsd) || 0),
    items
  };
  await upsertDoc(
    uid,
    'combos',
    item.id,
    () => updateFields,
    (userId) => ({ userId, businessId: sanitizeId(item.businessId), ...updateFields })
  );
}

export async function upsertCustomerCloud(uid, item) {
  const updateFields = {
    docId: String(item.docId || 'S/D').slice(0, 40),
    name: String(item.name || '').slice(0, 120),
    phone: String(item.phone || '').slice(0, 40),
    address: String(item.address || '').slice(0, 300),
    notes: String(item.notes || '').slice(0, 500),
    pendingDebtUsd: Math.max(0, Number(item.pendingDebtUsd) || 0),
    active: item.active !== false
  };
  await upsertDoc(
    uid,
    'customers',
    item.id,
    () => updateFields,
    (userId) => ({ userId, businessId: sanitizeId(item.businessId), ...updateFields })
  );
}

export async function upsertTransactionCloud(uid, item) {
  const paymentMaps = (item.payments || []).slice(0, 20).map((p) => ({
    method: String(p.method || 'CASH_USD'),
    bank: String(p.bank || ''),
    reference: String(p.reference || ''),
    amountOriginal: Math.max(0, Number(p.amountOriginal) || 0),
    currency: String(p.currency || 'USD')
  }));

  await upsertDoc(
    uid,
    'transactions',
    item.id,
    () => ({
      paidUsdEquivalent: Math.max(0, Number(item.paidUsdEquivalent) || 0),
      creditRemainingUsd: Math.max(0, Number(item.creditRemainingUsd) || 0),
      creditPaid: Boolean(item.creditPaid),
      forgivenUsd: Math.max(0, Number(item.forgivenUsd) || 0),
      payments: paymentMaps,
      notes: String(item.notes || '').slice(0, 500)
    }),
    (userId) => ({
      userId,
      businessId: sanitizeId(item.businessId),
      controlNumber: Math.max(1, Math.round(Number(item.controlNumber) || 1)),
      suffix: String(item.suffix || '_V').slice(0, 10),
      txType: String(item.txType || 'SALE'),
      employeeId: String(item.employeeId || '').slice(0, 128),
      employeeName: String(item.employeeName || '').slice(0, 80),
      customerId: String(item.customerId || '').slice(0, 128),
      customerName: String(item.customerName || '').slice(0, 120),
      customerDocId: String(item.customerDocId || '').slice(0, 40),
      bcvRate: Math.max(0.01, Number(item.bcvRate) || 1),
      deliveryEnabled: Boolean(item.deliveryEnabled),
      deliveryAddress: String(item.deliveryAddress || '').slice(0, 300),
      deliveryFeeUsd: Math.max(0, Number(item.deliveryFeeUsd) || 0),
      advanceAmountBs: Math.max(0, Number(item.advanceAmountBs) || 0),
      advanceTotalBs: Math.max(0, Number(item.advanceTotalBs) || 0),
      subtotalUsd: Math.max(0, Number(item.subtotalUsd) || 0),
      discountUsd: Math.max(0, Number(item.discountUsd) || 0),
      discountReason: String(item.discountReason || '').slice(0, 200),
      discountAuthorizedById: String(item.discountAuthorizedById || '').slice(0, 128),
      discountAuthorizedByName: String(item.discountAuthorizedByName || '').slice(0, 80),
      discountAuthorizedByRole: String(item.discountAuthorizedByRole || '').slice(0, 20),
      totalUsd: Math.max(0, Number(item.totalUsd) || 0),
      totalBs: Math.max(0, Math.round(Number(item.totalBs) || 0)),
      paidUsdEquivalent: Math.max(0, Number(item.paidUsdEquivalent) || 0),
      creditRemainingUsd: Math.max(0, Number(item.creditRemainingUsd) || 0),
      creditPaid: Boolean(item.creditPaid),
      forgivenUsd: Math.max(0, Number(item.forgivenUsd) || 0),
      items: (item.items || []).slice(0, 100).map((it) => ({
        productId: String(it.productId || ''),
        barcode: String(it.barcode || ''),
        description: String(it.description || ''),
        quantity: Number(it.quantity) || 1,
        retailMode: Boolean(it.retailMode),
        soldByWeight: Boolean(it.soldByWeight),
        unitPriceUsd: Number(it.unitPriceUsd) || 0,
        totalUsd: Number(it.totalUsd) || 0,
        unitCostUsd: Number(it.unitCostUsd) || 0
      })),
      payments: paymentMaps,
      changes: (item.changes || []).slice(0, 10).map((ch) => ({
        method: String(ch.method || 'VUELTO_CASH_BS'),
        reference: String(ch.reference || ''),
        amountOriginal: Math.max(0, Number(ch.amountOriginal) || 0),
        currency: String(ch.currency || 'BS')
      })),
      notes: String(item.notes || '').slice(0, 500),
      dateKey: String(item.dateKey || '').slice(0, 10).padEnd(10, '0'),
      sourceTxId: String(item.sourceTxId || '').slice(0, 128)
    })
  );
}

export async function upsertSupplierCloud(uid, item) {
  const updateFields = {
    name: String(item.name || '').slice(0, 120),
    rif: String(item.rif || '').slice(0, 40),
    phone: String(item.phone || '').slice(0, 40),
    contactName: String(item.contactName || '').slice(0, 120),
    address: String(item.address || '').slice(0, 300),
    notes: String(item.notes || '').slice(0, 500),
    active: item.active !== false
  };
  await upsertDoc(
    uid,
    'suppliers',
    item.id,
    () => updateFields,
    (userId) => ({ userId, businessId: sanitizeId(item.businessId), ...updateFields })
  );
}

export async function upsertSupplierInvoiceCloud(uid, item) {
  await upsertDoc(
    uid,
    'supplierInvoices',
    item.id,
    () => ({
      supplierId: String(item.supplierId || '').slice(0, 128),
      supplierName: String(item.supplierName || '').slice(0, 120),
      paidUsd: Math.max(0, Number(item.paidUsd) || 0),
      remainingUsd: Math.max(0, Number(item.remainingUsd) || 0),
      paid: Boolean(item.paid),
      paidDateMillis: Math.max(0, Math.round(Number(item.paidDateMillis) || 0)),
      paymentMethod: String(item.paymentMethod || '').slice(0, 60),
      paymentReference: String(item.paymentReference || '').slice(0, 80),
      attachmentMimeType: String(item.attachmentMimeType || '').slice(0, 80),
      notes: String(item.notes || '').slice(0, 500)
    }),
    (userId) => ({
      userId,
      businessId: sanitizeId(item.businessId),
      supplierId: String(item.supplierId || '').slice(0, 128),
      supplierName: String(item.supplierName || '').slice(0, 120),
      invoiceNumber: String(item.invoiceNumber || 'S/N').slice(0, 60),
      invoiceDateMillis: Math.max(0, Math.round(Number(item.invoiceDateMillis) || Date.now())),
      paymentCondition: item.paymentCondition === 'CREDIT' ? 'CREDIT' : 'CASH',
      paymentMethod: String(item.paymentMethod || '').slice(0, 60),
      paymentReference: String(item.paymentReference || '').slice(0, 80),
      creditDays: Math.max(0, Math.round(Number(item.creditDays) || 0)),
      dueDateMillis: Math.max(0, Math.round(Number(item.dueDateMillis) || Date.now())),
      earlyDiscountDays: Math.max(0, Math.round(Number(item.earlyDiscountDays) || 0)),
      earlyDiscountPercent: Math.max(0, Number(item.earlyDiscountPercent) || 0),
      totalUsd: Math.max(0, Number(item.totalUsd) || 0),
      paidUsd: Math.max(0, Number(item.paidUsd) || 0),
      remainingUsd: Math.max(0, Number(item.remainingUsd) || 0),
      paid: Boolean(item.paid),
      paidDateMillis: Math.max(0, Math.round(Number(item.paidDateMillis) || 0)),
      manualPayable: Boolean(item.manualPayable),
      payableCategory: String(item.payableCategory || 'SUPPLIER'),
      recurrence: String(item.recurrence || 'ONE_TIME'),
      attachmentMimeType: String(item.attachmentMimeType || '').slice(0, 80),
      notes: String(item.notes || '').slice(0, 500),
      items: (item.items || []).slice(0, 100)
    })
  );
}

export async function upsertSupplierPaymentCloud(uid, item) {
  const allocs = (item.allocations || []).slice(0, 50);
  await upsertDoc(
    uid,
    'supplierPayments',
    item.id,
    () => ({
      reference: String(item.reference || '').slice(0, 80),
      bank: String(item.bank || '').slice(0, 80),
      recipientName: String(item.recipientName || '').slice(0, 120),
      recipientPhone: String(item.recipientPhone || '').slice(0, 40),
      recipientDocId: String(item.recipientDocId || '').slice(0, 40),
      notes: String(item.notes || '').slice(0, 500),
      allocations: allocs
    }),
    (userId) => ({
      userId,
      businessId: sanitizeId(item.businessId),
      supplierName: String(item.supplierName || '').slice(0, 120),
      paymentDateMillis: Math.max(0, Math.round(Number(item.paymentDateMillis) || Date.now())),
      paymentMethod: String(item.paymentMethod || 'Efectivo ($)').slice(0, 60),
      bank: String(item.bank || '').slice(0, 80),
      recipientName: String(item.recipientName || '').slice(0, 120),
      recipientPhone: String(item.recipientPhone || '').slice(0, 40),
      recipientDocId: String(item.recipientDocId || '').slice(0, 40),
      reference: String(item.reference || '').slice(0, 80),
      currency: item.currency === 'BS' ? 'BS' : 'USD',
      amountOriginal: Math.max(0, Number(item.amountOriginal) || 0),
      bcvRate: Math.max(0.01, Number(item.bcvRate) || 1),
      totalPaidUsd: Math.max(0, Number(item.totalPaidUsd) || 0),
      totalPaidBs: Math.max(0, Math.round(Number(item.totalPaidBs) || 0)),
      earlyDiscountUsd: Math.max(0, Number(item.earlyDiscountUsd) || 0),
      allocations: allocs,
      notes: String(item.notes || '').slice(0, 500),
      dateKey: String(item.dateKey || '').slice(0, 10)
    })
  );
}

export async function upsertExpenseCloud(uid, item) {
  const updateFields = {
    category: String(item.category || 'OTHER').slice(0, 80),
    description: String(item.description || '').slice(0, 200),
    currency: item.currency === 'USD' ? 'USD' : 'BS',
    amountOriginal: Math.max(0, Number(item.amountOriginal) || 0),
    bcvRate: Math.max(0.01, Number(item.bcvRate) || 1),
    amountUsd: Math.max(0, Number(item.amountUsd) || 0),
    amountBs: Math.max(0, Math.round(Number(item.amountBs) || 0)),
    paymentMethod: String(item.paymentMethod || '').slice(0, 60),
    reference: String(item.reference || '').slice(0, 80),
    dateKey: String(item.dateKey || '').slice(0, 10)
  };
  await upsertDoc(
    uid,
    'expenses',
    item.id,
    () => updateFields,
    (userId) => ({ userId, businessId: sanitizeId(item.businessId), ...updateFields })
  );
}

export async function upsertDailyClosingCloud(uid, item) {
  const updateFields = {
    bcvRate: Math.max(0.01, Number(item.bcvRate) || 1),
    totalIncomeUsd: Math.max(0, Number(item.totalIncomeUsd) || 0),
    totalIncomeBs: Math.max(0, Math.round(Number(item.totalIncomeBs) || 0)),
    totalChangeBs: Math.max(0, Math.round(Number(item.totalChangeBs) || 0)),
    totalChangeUsd: Math.max(0, Number(item.totalChangeUsd) || 0),
    totalExpensesUsd: Math.max(0, Number(item.totalExpensesUsd) || 0),
    totalExpensesBs: Math.max(0, Math.round(Number(item.totalExpensesBs) || 0)),
    netCashUsd: Number(item.netCashUsd) || 0,
    netCashBs: Math.round(Number(item.netCashBs) || 0),
    notes: String(item.notes || '').slice(0, 500)
  };
  await upsertDoc(
    uid,
    'dailyClosings',
    item.id,
    () => updateFields,
    (userId) => ({
      userId,
      businessId: sanitizeId(item.businessId),
      dateKey: String(item.dateKey || '').slice(0, 10),
      ...updateFields
    })
  );
}

export async function upsertHeldInvoiceCloud(uid, item) {
  const updateFields = {
    label: String(item.label || 'Espera').slice(0, 100),
    customerId: String(item.customerId || '').slice(0, 128),
    customerName: String(item.customerName || '').slice(0, 120),
    deliveryEnabled: Boolean(item.deliveryEnabled),
    deliveryAddress: String(item.deliveryAddress || '').slice(0, 300),
    deliveryFeeUsd: Math.max(0, Number(item.deliveryFeeUsd) || 0),
    advanceBs: Math.max(0, Number(item.advanceBs) || 0),
    items: (item.items || []).slice(0, 100)
  };
  await upsertDoc(
    uid,
    'heldInvoices',
    item.id,
    () => updateFields,
    (userId) => ({ userId, businessId: sanitizeId(item.businessId), ...updateFields })
  );
}

export async function createStockAdjustmentCloud(uid, item) {
  if (!dbInstance || !uid) throw new Error('Inicia sesión para guardar.');
  const ref = doc(dbInstance, 'users', uid, 'stockAdjustments', sanitizeId(item.id));
  await setDoc(ref, {
    userId: uid,
    businessId: sanitizeId(item.businessId),
    productId: String(item.productId || '').slice(0, 128),
    productBarcode: String(item.productBarcode || '').slice(0, 80),
    productDescription: String(item.productDescription || '').slice(0, 200),
    previousStock: Math.max(0, Number(item.previousStock) || 0),
    newStock: Math.max(0, Number(item.newStock) || 0),
    delta: Number(item.delta) || 0,
    adjustmentMode: ['ADD', 'SUBTRACT', 'SET_EXACT'].includes(item.adjustmentMode) ? item.adjustmentMode : 'SET_EXACT',
    reason: String(item.reason || '').slice(0, 200),
    employeeId: String(item.employeeId || '').slice(0, 128),
    employeeName: String(item.employeeName || '').slice(0, 80),
    dateKey: String(item.dateKey || '').slice(0, 10),
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  });
}

export async function deleteDocCloud(uid, colName, id) {
  if (!dbInstance || !uid) throw new Error('Inicia sesión para eliminar.');
  const ref = doc(dbInstance, 'users', uid, colName, sanitizeId(id));
  await deleteDoc(ref);
}

export async function fetchBcvRateFromWeb() {
  // Primary CORS-friendly official rate endpoint + allorigins BCV HTML fallback
  try {
    const res = await fetch('https://ve.dolarapi.com/v1/dolares/oficial', { cache: 'no-store' });
    if (res.ok) {
      const json = await res.json();
      const val = Number(json?.promedio);
      if (val > 0) return val;
    }
  } catch {
    // fallback below
  }
  try {
    const target = encodeURIComponent('https://www.bcv.org.ve/');
    const res = await fetch(`https://api.allorigins.win/get?url=${target}`, { cache: 'no-store' });
    if (res.ok) {
      const json = await res.json();
      const html = String(json?.contents || '');
      const m = html.match(/id\s*=\s*["']dolar["'][\s\S]{0,1200}?<strong>\s*([0-9.,\s]+)\s*<\/strong>/i);
      if (m && m[1]) {
        const clean = m[1].trim().replace(/[^0-9.,]/g, '');
        const normalized = clean.includes(',') ? clean.replace(/\./g, '').replace(',', '.') : clean;
        const val = parseFloat(normalized);
        if (val > 0) return val;
      }
    }
  } catch {
    // ignore
  }
  return null;
}
