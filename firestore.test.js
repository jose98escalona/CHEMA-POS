const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_pos_uid";
const BOB_UID = "bob_pos_uid";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated access is denied across collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/businesses`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/products`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/transactions`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/supplierPayments`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/heldInvoices`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/stockAdjustments`).get());
});

test("Cross-user read and write are denied", async () => {
  const now = new Date(Date.now() - 1000);
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context.firestore().doc(`users/${BOB_UID}/businesses/biz_1`).set({
      userId: BOB_UID,
      name: "Bob Bodegon",
      rif: "J-99999999-0",
      businessType: "Bodegón",
      phone: "",
      address: "",
      posBanks: ["Provincial"],
      nextControlNumber: 1,
      dueAlertDays: 2,
      createdAt: now,
      updatedAt: now,
    });
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(aliceDb.collection(`users/${BOB_UID}/businesses`).get());
  await assertFails(aliceDb.doc(`users/${BOB_UID}/businesses/biz_1`).get());
  await assertFails(
    aliceDb.doc(`users/${BOB_UID}/businesses/biz_1`).update({
      name: "Hijacked",
      updatedAt: now,
    })
  );
});

test("Owner can create and update businesses, employees, products, combos, and customers matching Kotlin payloads", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);
  const updated = new Date(Date.now() - 1000);

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/businesses/biz_1`).set({
      userId: ALICE_UID,
      name: "Hierbabuena Market",
      rif: "J-12345678-9",
      businessType: "Minimarket / Charcutería",
      phone: "0414-0000000",
      address: "Caracas",
      posBanks: ["Provincial", "Banplus", "Mercantil", "Banesco"],
      pagoMovilBanks: ["Banco de Venezuela", "Banesco", "Mercantil"],
      nextControlNumber: 778,
      dueAlertDays: 2,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/businesses/biz_1`).update({
      name: "Hierbabuena Market",
      rif: "J-12345678-9",
      businessType: "Minimarket / Charcutería",
      phone: "0414-0000000",
      address: "Caracas",
      posBanks: ["Provincial", "Banplus", "Mercantil", "Banesco"],
      pagoMovilBanks: ["Banco de Venezuela", "Banesco", "Mercantil", "Bancamiga"],
      nextControlNumber: 1000,
      dueAlertDays: 2,
      activePeriodStartMillis: updated.getTime(),
      activePeriodLabel: "Diciembre 2026",
      updatedAt: updated,
    })
  );

  // Immutable createdAt & userId cannot be mutated
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/businesses/biz_1`).update({
      createdAt: updated,
      updatedAt: updated,
    })
  );
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/businesses/biz_1`).update({
      userId: BOB_UID,
      updatedAt: updated,
    })
  );

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/employees/emp_1`).set({
      userId: ALICE_UID,
      businessId: "biz_1",
      code: "01",
      name: "Carlos Admin",
      role: "ADMIN",
      pin: "1234",
      active: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/employees/emp_2`).set({
      userId: ALICE_UID,
      businessId: "biz_1",
      code: "02",
      name: "Ana Cajera",
      role: "CASHIER",
      pin: "4321",
      active: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Invalid role must fail
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/employees/emp_bad`).set({
      userId: ALICE_UID,
      businessId: "biz_1",
      code: "03",
      name: "Bad",
      role: "SELLER",
      pin: "1234",
      active: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/products/prod_1`).set({
      userId: ALICE_UID,
      businessId: "biz_1",
      barcode: "759123456",
      description: "Queso Paisa",
      stock: 15.5,
      minStock: 3.0,
      unitCostUsd: 4.5,
      profitPercent: 30.0,
      salePriceUsd: 5.85,
      retailPercent: 35.0,
      retailPriceUsd: 6.08,
      soldByWeight: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/products/prod_1`).update({
      barcode: "759123456",
      description: "Queso Paisa",
      stock: 14.5,
      minStock: 3.0,
      unitCostUsd: 4.5,
      profitPercent: 30.0,
      salePriceUsd: 5.85,
      retailPercent: 35.0,
      retailPriceUsd: 6.08,
      soldByWeight: true,
      category: "CHARCUTERIA",
      updatedAt: updated,
    })
  );

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/combos/combo_1`).set({
      userId: ALICE_UID,
      businessId: "biz_1",
      name: "Combo Desayuno",
      comboPriceUsd: 8.5,
      items: [{ productId: "prod_1", description: "Queso Paisa", quantity: 1.0 }],
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/customers/cust_1`).set({
      userId: ALICE_UID,
      businessId: "biz_1",
      docId: "V-26304707",
      name: "Maria Perez",
      phone: "0412-1112233",
      address: "Altamira",
      pendingDebtUsd: 12.5,
      createdAt: created,
      updatedAt: created,
    })
  );
});

test("Owner can create and update transactions, supplierInvoices, expenses, dailyClosings, and heldInvoices", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);
  const updated = new Date(Date.now() - 1000);
  const ts = Date.now() - 5000;

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/transactions/tx_1`).set({
      userId: ALICE_UID,
      businessId: "biz_1",
      controlNumber: 778,
      suffix: "_C",
      txType: "CREDIT",
      employeeId: "emp_1",
      employeeName: "Carlos Admin",
      customerId: "cust_1",
      customerName: "Maria Perez",
      customerDocId: "V-26304707",
      bcvRate: 45.5,
      deliveryEnabled: false,
      deliveryAddress: "",
      deliveryFeeUsd: 0.0,
      advanceAmountBs: 0.0,
      advanceTotalBs: 0.0,
      subtotalUsd: 10.0,
      totalUsd: 10.0,
      totalBs: 455,
      paidUsdEquivalent: 5.0,
      creditRemainingUsd: 5.0,
      creditPaid: false,
      forgivenUsd: 0.0,
      items: [{
        productId: "prod_1",
        barcode: "759123456",
        description: "Queso Paisa",
        quantity: 1.0,
        retailMode: false,
        soldByWeight: true,
        unitPriceUsd: 10.0,
        totalUsd: 10.0,
        unitCostUsd: 4.5,
      }],
      payments: [{
        method: "PAGO_MOVIL",
        bank: "",
        reference: "123456",
        amountOriginal: 228.0,
        currency: "BS",
      }],
      changes: [],
      notes: "",
      dateKey: "2026-11-28",
      sourceTxId: "",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Return transaction referencing sourceTxId
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/transactions/tx_ret_1`).set({
      userId: ALICE_UID,
      businessId: "biz_1",
      controlNumber: 779,
      suffix: "_D",
      txType: "RETURN",
      employeeId: "emp_1",
      employeeName: "Carlos Admin",
      customerId: "cust_1",
      customerName: "Maria Perez",
      customerDocId: "V-26304707",
      bcvRate: 45.5,
      deliveryEnabled: false,
      deliveryAddress: "",
      deliveryFeeUsd: 0.0,
      advanceAmountBs: 0.0,
      advanceTotalBs: 0.0,
      subtotalUsd: 5.0,
      totalUsd: 5.0,
      totalBs: 228,
      paidUsdEquivalent: 5.0,
      creditRemainingUsd: 0.0,
      creditPaid: true,
      forgivenUsd: 0.0,
      items: [{
        productId: "prod_1",
        barcode: "759123456",
        description: "Queso Paisa",
        quantity: 0.5,
        retailMode: false,
        soldByWeight: true,
        unitPriceUsd: 10.0,
        totalUsd: 5.0,
        unitCostUsd: 4.5,
      }],
      payments: [],
      changes: [],
      notes: "Devolución parcial",
      dateKey: "2026-11-28",
      sourceTxId: "tx_1",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Settlement partial update matching FirestoreSyncRepository.upsertTransaction update path
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/transactions/tx_1`).update({
      paidUsdEquivalent: 10.0,
      creditRemainingUsd: 0.0,
      creditPaid: true,
      forgivenUsd: 0.0,
      payments: [
        { method: "PAGO_MOVIL", bank: "Banco de Venezuela", reference: "123456", amountOriginal: 228.0, currency: "BS" },
        { method: "CASH_USD", bank: "", reference: "", amountOriginal: 5.0, currency: "USD" },
      ],
      notes: "Saldado en caja",
      updatedAt: updated,
    })
  );

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/supplierInvoices/sup_1`).set({
      userId: ALICE_UID,
      businessId: "biz_1",
      supplierName: "Distribuidora Polar",
      invoiceNumber: "FAC-0012",
      invoiceDateMillis: ts,
      paymentCondition: "CREDIT",
      paymentMethod: "",
      paymentReference: "",
      creditDays: 15,
      dueDateMillis: ts + 15 * 86400000,
      earlyDiscountDays: 5,
      earlyDiscountPercent: 3.0,
      totalUsd: 250.0,
      paidUsd: 0.0,
      remainingUsd: 250.0,
      paid: false,
      paidDateMillis: 0,
      items: [{
        productId: "prod_1",
        barcode: "759123456",
        description: "Queso Paisa",
        quantity: 50.0,
        unitCostUsd: 5.0,
        ivaPercent: 16.0,
        profitPercent: 30.0,
      }],
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/supplierInvoices/sup_1`).update({
      paidUsd: 100.0,
      remainingUsd: 150.0,
      paid: false,
      paidDateMillis: 0,
      paymentMethod: "Pago Móvil",
      paymentReference: "PM-4412",
      updatedAt: updated,
    })
  );

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/supplierPayments/spay_1`).set({
      userId: ALICE_UID,
      businessId: "biz_1",
      supplierName: "Distribuidora Polar",
      paymentDateMillis: ts,
      paymentMethod: "Pago Móvil",
      bank: "Banesco",
      recipientName: "Distribuidora Polar C.A.",
      recipientPhone: "0414-0001122",
      recipientDocId: "J-00011122-3",
      reference: "PM-4412",
      currency: "USD",
      amountOriginal: 100.0,
      bcvRate: 45.5,
      totalPaidUsd: 100.0,
      totalPaidBs: 4550,
      earlyDiscountUsd: 0.0,
      allocations: [{
        invoiceId: "sup_1",
        invoiceNumber: "FAC-0012",
        invoiceTotalUsd: 250.0,
        previousRemainingUsd: 250.0,
        amountAppliedUsd: 100.0,
        discountAppliedUsd: 0.0,
        newRemainingUsd: 150.0,
        settled: false,
      }],
      notes: "Abono inicial",
      dateKey: "2026-11-28",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Cross-user write on supplierPayments must fail
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(
    bobDb.doc(`users/${ALICE_UID}/supplierPayments/spay_1`).get()
  );

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/expenses/exp_1`).set({
      userId: ALICE_UID,
      businessId: "biz_1",
      category: "FIXED_SERVICES",
      description: "Internet Fibra",
      currency: "USD",
      amountOriginal: 35.0,
      bcvRate: 45.5,
      amountUsd: 35.0,
      amountBs: 1593,
      paymentMethod: "Digital $ / Zelle / Binance",
      reference: "ZEL-991",
      dateKey: "2026-11-28",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/dailyClosings/close_biz_1_20261128`).set({
      userId: ALICE_UID,
      businessId: "biz_1",
      dateKey: "2026-11-28",
      bcvRate: 45.5,
      totalIncomeUsd: 160.0,
      totalIncomeBs: 7280,
      totalChangeBs: 200,
      totalChangeUsd: 4.4,
      totalExpensesUsd: 35.0,
      totalExpensesBs: 1593,
      netCashUsd: 120.6,
      netCashBs: 5487,
      notes: "Cierre cuadrado sin novedad",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/heldInvoices/held_1`).set({
      userId: ALICE_UID,
      businessId: "biz_1",
      label: "Mesa 2 - Maria",
      customerId: "cust_1",
      customerName: "Maria Perez",
      deliveryEnabled: false,
      deliveryAddress: "",
      deliveryFeeUsd: 0.0,
      advanceBs: 0.0,
      items: [{
        productId: "prod_1",
        barcode: "759123456",
        description: "Queso Paisa",
        quantity: 2.0,
        retailMode: false,
        soldByWeight: true,
        unitPriceUsd: 5.85,
        totalUsd: 11.7,
        unitCostUsd: 4.5,
      }],
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/expenses/exp_future`).set({
      userId: ALICE_UID,
      businessId: "biz_1",
      category: "OTHER",
      description: "Futuro",
      currency: "BS",
      amountOriginal: 500.0,
      bcvRate: 45.5,
      amountUsd: 10.99,
      amountBs: 500,
      paymentMethod: "Efectivo",
      reference: "",
      dateKey: "2026-11-28",
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/stockAdjustments/adj_1`).set({
      userId: ALICE_UID,
      businessId: "biz_1",
      productId: "prod_1",
      productBarcode: "759123456",
      productDescription: "Queso Paisa",
      previousStock: 14.5,
      newStock: 16.0,
      delta: 1.5,
      adjustmentMode: "ADD",
      reason: "Conteo físico",
      employeeId: "emp_1",
      employeeName: "Carlos Admin",
      dateKey: "2026-11-28",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Immutable stockAdjustments cannot be updated
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/stockAdjustments/adj_1`).update({
      newStock: 20.0,
      updatedAt: updated,
    })
  );
});

test("Owner can manage suppliers, manual payables, soft archive, and POS discounts", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 5000);
  const updated = new Date(Date.now() - 1000);
  const ts = Date.now() - 5000;

  // Suppliers collection CRUD + cross-user denial
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/suppliers/supp_1`).set({
      userId: ALICE_UID,
      businessId: "biz_1",
      name: "Alimentos Polar C.A.",
      rif: "J-00012345-6",
      phone: "0414-1112233",
      contactName: "Luis Gómez",
      address: "Zona Industrial",
      notes: "Proveedor principal",
      active: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/suppliers/supp_1`).update({
      name: "Alimentos Polar Distribuidora",
      rif: "J-00012345-6",
      phone: "0414-9998877",
      contactName: "Luis Gómez",
      address: "Zona Industrial II",
      notes: "Actualizado",
      active: false,
      updatedAt: updated,
    })
  );

  await assertFails(
    bobDb.doc(`users/${ALICE_UID}/suppliers/supp_1`).get()
  );

  // Manual payable supplierInvoice without inventory items + notes & attachmentMimeType
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/supplierInvoices/sup_manual_1`).set({
      userId: ALICE_UID,
      businessId: "biz_1",
      supplierId: "supp_1",
      supplierName: "Alimentos Polar Distribuidora",
      invoiceNumber: "ANT-8812",
      invoiceDateMillis: ts - 10 * 86400000,
      paymentCondition: "CREDIT",
      paymentMethod: "",
      paymentReference: "",
      creditDays: 15,
      dueDateMillis: ts + 5 * 86400000,
      earlyDiscountDays: 0,
      earlyDiscountPercent: 0.0,
      totalUsd: 120.0,
      paidUsd: 20.0,
      remainingUsd: 100.0,
      paid: false,
      paidDateMillis: 0,
      manualPayable: true,
      attachmentMimeType: "application/pdf",
      notes: "Saldo previo al sistema",
      items: [],
      createdAt: created,
      updatedAt: created,
    })
  );

  // Soft archive customer & business
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/customers/cust_1`).set({
      userId: ALICE_UID,
      businessId: "biz_1",
      docId: "V-12345678",
      name: "Maria Perez",
      phone: "0414-1234567",
      address: "Calle 2",
      pendingDebtUsd: 0.0,
      active: true,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/customers/cust_1`).update({
      docId: "V-12345678",
      name: "Maria Perez",
      phone: "0414-1234567",
      address: "Calle 2",
      pendingDebtUsd: 0.0,
      active: false,
      updatedAt: updated,
    })
  );

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/businesses/biz_1`).set({
      userId: ALICE_UID,
      name: "Chema Market",
      rif: "J-12345678-9",
      businessType: "Abasto",
      phone: "0414-0000000",
      address: "Av. Principal",
      posBanks: ["Banesco"],
      pagoMovilBanks: ["Banco de Venezuela"],
      nextControlNumber: 1,
      dueAlertDays: 2,
      activePeriodStartMillis: 0,
      activePeriodLabel: "",
      active: true,
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/businesses/biz_1`).update({
      name: "Chema Market C.A.",
      rif: "J-12345678-9",
      businessType: "Abasto",
      phone: "0414-0000000",
      address: "Av. Principal",
      posBanks: ["Banesco"],
      pagoMovilBanks: ["Banco de Venezuela"],
      nextControlNumber: 1,
      dueAlertDays: 2,
      activePeriodStartMillis: 0,
      activePeriodLabel: "",
      active: false,
      updatedAt: updated,
    })
  );

  // POS Transaction with cashier PIN-authorized discount
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/transactions/tx_disc_1`).set({
      userId: ALICE_UID,
      businessId: "biz_1",
      controlNumber: 2,
      suffix: "",
      txType: "SALE",
      employeeId: "emp_2",
      employeeName: "Ana Cajera",
      customerId: "",
      customerName: "",
      customerDocId: "",
      bcvRate: 45.5,
      deliveryEnabled: false,
      deliveryAddress: "",
      deliveryFeeUsd: 0.0,
      advanceAmountBs: 0.0,
      advanceTotalBs: 0.0,
      subtotalUsd: 10.50,
      discountUsd: 0.50,
      discountReason: "Redondeo por sencillo",
      discountAuthorizedById: "emp_2",
      discountAuthorizedByName: "Ana Cajera",
      discountAuthorizedByRole: "CASHIER",
      totalUsd: 10.0,
      totalBs: 455,
      paidUsdEquivalent: 10.0,
      creditRemainingUsd: 0.0,
      creditPaid: true,
      forgivenUsd: 0.0,
      items: [],
      payments: [{ method: "CASH_USD", bank: "", reference: "", amountOriginal: 10.0, currency: "USD" }],
      changes: [],
      notes: "",
      dateKey: "2026-11-28",
      sourceTxId: "",
      createdAt: created,
      updatedAt: created,
    })
  );
});

test("Customer notes and recurring/categorized payables enforce validation rules", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 5000);
  const updated = new Date(Date.now() - 1000);
  const ts = Date.now() - 5000;

  // Customer with notes <= 500 chars succeeds on create & update
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/customers/cust_notes_1`).set({
      userId: ALICE_UID,
      businessId: "biz_1",
      docId: "V-20111222",
      name: "Carlos Mendoza",
      phone: "0412-5556677",
      address: "Av. Bolívar",
      notes: "Cliente frecuente, prefiere factura digital",
      pendingDebtUsd: 0.0,
      active: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/customers/cust_notes_1`).update({
      docId: "V-20111222",
      name: "Carlos Mendoza",
      phone: "0412-5556677",
      address: "Av. Bolívar",
      notes: "Actualizado",
      pendingDebtUsd: 0.0,
      active: true,
      updatedAt: updated,
    })
  );

  // Oversized customer notes (> 500 chars) or non-string notes fail
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/customers/cust_notes_bad`).set({
      userId: ALICE_UID,
      businessId: "biz_1",
      docId: "V-20111223",
      name: "Bad Notes",
      phone: "",
      address: "",
      notes: "x".repeat(501),
      pendingDebtUsd: 0.0,
      active: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/customers/cust_notes_type_bad`).set({
      userId: ALICE_UID,
      businessId: "biz_1",
      docId: "V-20111224",
      name: "Bad Type",
      phone: "",
      address: "",
      notes: 12345,
      pendingDebtUsd: 0.0,
      active: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Valid payableCategory and recurrence combinations succeed
  const validCategories = ["SUPPLIER", "PAYROLL", "RENT", "UTILITIES", "OTHER"];
  const validRecurrences = ["ONE_TIME", "WEEKLY", "BIWEEKLY", "MONTHLY"];
  for (let i = 0; i < validCategories.length; i++) {
    const cat = validCategories[i];
    const rec = validRecurrences[i % validRecurrences.length];
    await assertSucceeds(
      aliceDb.doc(`users/${ALICE_UID}/supplierInvoices/sup_cat_${i}`).set({
        userId: ALICE_UID,
        businessId: "biz_1",
        supplierId: "",
        supplierName: `Obligacion ${cat}`,
        invoiceNumber: `OBL-${i}`,
        invoiceDateMillis: ts,
        paymentCondition: "CREDIT",
        paymentMethod: "",
        paymentReference: "",
        creditDays: 7,
        dueDateMillis: ts + 7 * 86400000,
        earlyDiscountDays: 0,
        earlyDiscountPercent: 0.0,
        totalUsd: 150.0,
        paidUsd: 0.0,
        remainingUsd: 150.0,
        paid: false,
        paidDateMillis: 0,
        manualPayable: true,
        payableCategory: cat,
        recurrence: rec,
        attachmentMimeType: "",
        notes: "",
        items: [],
        createdAt: created,
        updatedAt: created,
      })
    );
  }

  // Invalid payableCategory fails
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/supplierInvoices/sup_bad_cat`).set({
      userId: ALICE_UID,
      businessId: "biz_1",
      supplierId: "",
      supplierName: "Invalid Cat",
      invoiceNumber: "OBL-BAD-1",
      invoiceDateMillis: ts,
      paymentCondition: "CREDIT",
      paymentMethod: "",
      paymentReference: "",
      creditDays: 7,
      dueDateMillis: ts + 7 * 86400000,
      earlyDiscountDays: 0,
      earlyDiscountPercent: 0.0,
      totalUsd: 100.0,
      paidUsd: 0.0,
      remainingUsd: 100.0,
      paid: false,
      paidDateMillis: 0,
      manualPayable: true,
      payableCategory: "INVALID_CAT",
      recurrence: "MONTHLY",
      attachmentMimeType: "",
      notes: "",
      items: [],
      createdAt: created,
      updatedAt: created,
    })
  );

  // Invalid recurrence fails
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/supplierInvoices/sup_bad_rec`).set({
      userId: ALICE_UID,
      businessId: "biz_1",
      supplierId: "",
      supplierName: "Invalid Rec",
      invoiceNumber: "OBL-BAD-2",
      invoiceDateMillis: ts,
      paymentCondition: "CREDIT",
      paymentMethod: "",
      paymentReference: "",
      creditDays: 7,
      dueDateMillis: ts + 7 * 86400000,
      earlyDiscountDays: 0,
      earlyDiscountPercent: 0.0,
      totalUsd: 100.0,
      paidUsd: 0.0,
      remainingUsd: 100.0,
      paid: false,
      paidDateMillis: 0,
      manualPayable: true,
      payableCategory: "RENT",
      recurrence: "YEARLY",
      attachmentMimeType: "",
      notes: "",
      items: [],
      createdAt: created,
      updatedAt: created,
    })
  );
});

