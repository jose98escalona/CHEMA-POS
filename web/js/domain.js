// Pure domain logic mirrored 1:1 from Android CHEMA POS & ERP (Kotlin models & reconciliations)

export const MANUAL_CREDIT_SOURCE_MARKER = 'MANUAL_CREDIT';

export const PaymentMethodType = {
  PAGO_MOVIL: { key: 'PAGO_MOVIL', label: 'Pago Móvil (Bs)', currency: 'BS', needsReference: true, needsBank: true },
  POS_BS: { key: 'POS_BS', label: 'Punto de Venta (Bs)', currency: 'BS', needsReference: true, needsBank: true },
  BIOPAGO: { key: 'BIOPAGO', label: 'Biopago (Bs)', currency: 'BS', needsReference: true, needsBank: false },
  CASH_BS: { key: 'CASH_BS', label: 'Efectivo (Bs)', currency: 'BS', needsReference: false, needsBank: false },
  DIGITAL_USD: { key: 'DIGITAL_USD', label: 'Digital $ / Zelle / Binance', currency: 'USD', needsReference: true, needsBank: false },
  CASH_USD: { key: 'CASH_USD', label: 'Efectivo ($)', currency: 'USD', needsReference: false, needsBank: false }
};

export const PAYMENT_METHODS = Object.values(PaymentMethodType);

export function paymentMethodMeta(raw) {
  return PaymentMethodType[raw] || PaymentMethodType.CASH_USD;
}

export const ChangeMethodType = {
  VUELTO_PAGO_MOVIL: { key: 'VUELTO_PAGO_MOVIL', label: 'Vuelto Pago Móvil (Bs)', currency: 'BS' },
  VUELTO_CASH_BS: { key: 'VUELTO_CASH_BS', label: 'Vuelto Efectivo (Bs)', currency: 'BS' },
  VUELTO_DIGITAL_USD: { key: 'VUELTO_DIGITAL_USD', label: 'Vuelto Digital ($)', currency: 'USD' },
  VUELTO_CASH_USD: { key: 'VUELTO_CASH_USD', label: 'Vuelto Efectivo ($)', currency: 'USD' }
};

export const CHANGE_METHODS = Object.values(ChangeMethodType);

export const TransactionType = {
  SALE: { key: 'SALE', suffix: '_V', label: 'Venta' },
  CREDIT: { key: 'CREDIT', suffix: '_C', label: 'Crédito' },
  ADVANCE: { key: 'ADVANCE', suffix: '_A', label: 'Avance' },
  CREDIT_ADVANCE: { key: 'CREDIT_ADVANCE', suffix: '_CA', label: 'Crédito Avance' },
  CREDIT_PAYMENT: { key: 'CREDIT_PAYMENT', suffix: '_PC', label: 'Pago Crédito' },
  WASTE: { key: 'WASTE', suffix: '_M', label: 'Merma' },
  RETURN: { key: 'RETURN', suffix: '_D', label: 'Devolución' }
};

export function txTypeMeta(raw) {
  return TransactionType[raw] || TransactionType.SALE;
}

export const ExpenseCategory = {
  SUPPLIES: { key: 'SUPPLIES', label: 'Insumos del Local' },
  FIXED_SERVICES: { key: 'FIXED_SERVICES', label: 'Servicios y Gastos Fijos' },
  PAYROLL: { key: 'PAYROLL', label: 'Nómina / Adelantos' },
  MERCHANDISE: { key: 'MERCHANDISE', label: 'Mercancía (Contado)' },
  OTHER: { key: 'OTHER', label: 'Otros Egresos' }
};

export const EXPENSE_CATEGORIES = Object.values(ExpenseCategory);

export const PayableCategory = {
  SUPPLIER: {
    key: 'SUPPLIER',
    label: 'Proveedor',
    defaultExpenseCategory: 'MERCHANDISE',
    receiptTitleUpper: 'COMPROBANTE PAGO A PROVEEDOR',
    partyLabel: 'Proveedor',
    itemLabel: 'Factura',
    appliedSectionLabel: 'Facturas Aplicadas'
  },
  PAYROLL: {
    key: 'PAYROLL',
    label: 'Nómina / Sueldos',
    defaultExpenseCategory: 'PAYROLL',
    receiptTitleUpper: 'COMPROBANTE PAGO DE NÓMINA',
    partyLabel: 'Empleado / Beneficiario',
    itemLabel: 'Recibo / Ref.',
    appliedSectionLabel: 'Recibos / Períodos Aplicados'
  },
  RENT: {
    key: 'RENT',
    label: 'Alquiler',
    defaultExpenseCategory: 'FIXED_SERVICES',
    receiptTitleUpper: 'COMPROBANTE PAGO DE ALQUILER',
    partyLabel: 'Arrendador / Beneficiario',
    itemLabel: 'Recibo / Ref.',
    appliedSectionLabel: 'Recibos / Cuotas Aplicadas'
  },
  UTILITIES: {
    key: 'UTILITIES',
    label: 'Servicios (Luz/Agua/Int.)',
    defaultExpenseCategory: 'FIXED_SERVICES',
    receiptTitleUpper: 'COMPROBANTE PAGO DE SERVICIOS',
    partyLabel: 'Empresa / Servicio',
    itemLabel: 'Recibo / Ref.',
    appliedSectionLabel: 'Recibos / Servicios Aplicados'
  },
  OTHER: {
    key: 'OTHER',
    label: 'Otra Obligación',
    defaultExpenseCategory: 'OTHER',
    receiptTitleUpper: 'COMPROBANTE PAGO DE OBLIGACIÓN',
    partyLabel: 'Beneficiario / Acreedor',
    itemLabel: 'Obligación / Ref.',
    appliedSectionLabel: 'Obligaciones Aplicadas'
  }
};

export const PAYABLE_CATEGORIES = Object.values(PayableCategory);

export function payableCategoryMeta(raw) {
  return PayableCategory[raw] || PayableCategory.SUPPLIER;
}

export const PayableRecurrence = {
  ONE_TIME: { key: 'ONE_TIME', label: 'Único' },
  WEEKLY: { key: 'WEEKLY', label: 'Semanal' },
  BIWEEKLY: { key: 'BIWEEKLY', label: 'Quincenal' },
  MONTHLY: { key: 'MONTHLY', label: 'Mensual' }
};

export const PAYABLE_RECURRENCES = Object.values(PayableRecurrence);

export function roundUsd2(value) {
  const num = Number(value) || 0;
  return Math.round(num * 100) / 100;
}

export function roundBs(usd, bcvRate) {
  const val = (Number(usd) || 0) * (Number(bcvRate) || 0);
  return Math.max(0, Math.round(val));
}

export function fmtUsd(value) {
  return `$${roundUsd2(value).toFixed(2)}`;
}

export function fmtBs(bs) {
  return `${Math.round(Number(bs) || 0)} Bs`;
}

export function fmtBsExact(bs) {
  const num = Number(bs) || 0;
  const rounded = Math.round(num);
  if (Math.abs(num - rounded) < 0.005) return `${rounded} Bs`;
  return `${num.toFixed(2)} Bs`;
}

export function fmtQty(q, byWeight = false) {
  const num = Number(q) || 0;
  if (byWeight) return `${num.toFixed(3)} kg`;
  if (Math.abs(num - Math.round(num)) < 0.0001) return String(Math.round(num));
  return num.toFixed(2);
}

export function newChemaId(prefix) {
  const hex = (crypto?.randomUUID ? crypto.randomUUID().replace(/-/g, '') : `${Date.now().toString(16)}${Math.random().toString(16).slice(2)}`).slice(0, 16);
  return `${prefix}_${hex}`;
}

export function todayDateKey(date = new Date()) {
  const y = date.getFullYear();
  const m = String(date.getMonth() + 1).padStart(2, '0');
  const d = String(date.getDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

export function dateKeyFromMillis(ms) {
  return todayDateKey(new Date(Number(ms) || Date.now()));
}

export function formatDateTime(ms) {
  if (!ms) return '';
  const d = new Date(Number(ms));
  const dd = String(d.getDate()).padStart(2, '0');
  const mm = String(d.getMonth() + 1).padStart(2, '0');
  const yyyy = d.getFullYear();
  const hh = String(d.getHours()).padStart(2, '0');
  const min = String(d.getMinutes()).padStart(2, '0');
  return `${dd}/${mm}/${yyyy} ${hh}:${min}`;
}

export function formatDateShort(ms) {
  if (!ms) return '';
  const d = new Date(Number(ms));
  const dd = String(d.getDate()).padStart(2, '0');
  const mm = String(d.getMonth() + 1).padStart(2, '0');
  const yyyy = d.getFullYear();
  return `${dd}/${mm}/${yyyy}`;
}

export function monthKeyFromMillis(ms) {
  const d = new Date(Number(ms) || Date.now());
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}`;
}

export function formatMonthKeyLabel(monthKey) {
  const parts = String(monthKey || '').split('-');
  if (parts.length !== 2) return monthKey;
  const year = parseInt(parts[0], 10);
  const month = parseInt(parts[1], 10);
  if (Number.isNaN(year) || Number.isNaN(month)) return monthKey;
  const d = new Date(year, Math.max(0, Math.min(11, month - 1)), 1);
  const lbl = d.toLocaleDateString('es-VE', { month: 'short', year: 'numeric' }).replace('.', '');
  return lbl.charAt(0).toUpperCase() + lbl.slice(1);
}

export function monthRangeMillis(monthKey) {
  const parts = String(monthKey || '').split('-');
  const now = new Date();
  const y = parts.length === 2 ? (parseInt(parts[0], 10) || now.getFullYear()) : now.getFullYear();
  const m = parts.length === 2 ? ((parseInt(parts[1], 10) || 1) - 1) : now.getMonth();
  const start = new Date(y, m, 1, 0, 0, 0, 0).getTime();
  const endExclusive = new Date(y, m + 1, 1, 0, 0, 0, 0).getTime();
  return [start, endExclusive];
}

export function currentCalendarMonthStartMillis() {
  const now = new Date();
  return new Date(now.getFullYear(), now.getMonth(), 1, 0, 0, 0, 0).getTime();
}

export function effectivePeriodStartMillis(business) {
  const custom = Number(business?.activePeriodStartMillis || 0);
  return custom > 0 ? custom : currentCalendarMonthStartMillis();
}

export function effectivePeriodLabel(business) {
  const custom = String(business?.activePeriodLabel || '').trim();
  if (custom) return custom;
  const d = new Date(effectivePeriodStartMillis(business));
  const lbl = d.toLocaleDateString('es-VE', { month: 'long', year: 'numeric' });
  return lbl.charAt(0).toUpperCase() + lbl.slice(1);
}

export function escapeHtml(str) {
  return String(str ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

export function isManualCreditTransaction(tx) {
  return tx?.sourceTxId === MANUAL_CREDIT_SOURCE_MARKER;
}

export function computeTransactionProductsSold(tx) {
  if (!tx) return { usd: 0, bs: 0 };
  if (
    tx.txType === 'WASTE' ||
    tx.txType === 'RETURN' ||
    tx.txType === 'CREDIT_PAYMENT' ||
    isManualCreditTransaction(tx)
  ) {
    return { usd: 0, bs: 0 };
  }
  const rate = Math.max(0.01, Number(tx.bcvRate) || 1);
  const items = Array.isArray(tx.items) ? tx.items : [];
  if (items.length > 0) {
    if ((Number(tx.deliveryFeeUsd) || 0) <= 0.0001 && (Number(tx.advanceTotalBs) || 0) <= 0.0001) {
      const usd = roundUsd2(Math.max(0, Number(tx.totalUsd) || 0));
      const bs = (Number(tx.totalBs) > 0 || usd <= 0) ? Math.round(Number(tx.totalBs) || 0) : roundBs(usd, rate);
      return { usd, bs };
    }
    const itemsSum = items.reduce((s, it) => s + (Number(it.totalUsd) || 0), 0);
    const netMerchUsd = roundUsd2(Math.max(0, itemsSum - Math.min(Number(tx.discountUsd) || 0, itemsSum)));
    return { usd: netMerchUsd, bs: roundBs(netMerchUsd, rate) };
  }
  if (tx.txType === 'ADVANCE' || (Number(tx.advanceTotalBs) || 0) > 0.0001) {
    return { usd: 0, bs: 0 };
  }
  const usd = roundUsd2(Math.max(0, Number(tx.totalUsd) || 0));
  const bs = (Number(tx.totalBs) > 0 || usd <= 0) ? Math.round(Number(tx.totalBs) || 0) : roundBs(usd, rate);
  return { usd, bs };
}

export function computeTransactionRealReceivedExact(tx) {
  const txRate = Math.max(0.01, Number(tx?.bcvRate) || 1);
  let usd = 0;
  let bsExact = 0;
  for (const p of (tx?.payments || [])) {
    const meta = paymentMethodMeta(p.method);
    const amtOrig = Math.max(0, Number(p.amountOriginal) || 0);
    const isBs = String(p.currency || '').toUpperCase() === 'BS' || meta.currency === 'BS';
    if (isBs) {
      bsExact += amtOrig;
      usd += amtOrig / txRate;
    } else {
      usd += amtOrig;
      bsExact += roundBs(amtOrig, txRate);
    }
  }
  return { usd: roundUsd2(usd), bsExact: roundUsd2(bsExact), bs: Math.round(bsExact) };
}

export function computeTransactionChangeDelivered(tx) {
  const txRate = Math.max(0.01, Number(tx?.bcvRate) || 1);
  let usd = 0;
  let bs = 0;
  for (const ch of (tx?.changes || [])) {
    const amtOrig = Math.max(0, Number(ch.amountOriginal) || 0);
    if (String(ch.currency || '').toUpperCase() === 'BS') {
      bs += Math.round(amtOrig);
      usd += amtOrig / txRate;
    } else {
      usd += amtOrig;
      bs += roundBs(amtOrig, txRate);
    }
  }
  return { usd: roundUsd2(usd), bs };
}

export function computePeriodFinancialSummary(transactions, expenses, fallbackBcvRate, periodLabel = '') {
  const salesTxs = (transactions || []).filter((t) => t.txType !== 'WASTE' && t.txType !== 'RETURN');

  const methodOrigTotals = {};
  const methodUsdTotals = {};
  const methodBsTotals = {};
  const posBankBsExact = {};
  const posBankUsd = {};
  const pmBankBsExact = {};
  const pmBankUsd = {};

  let productsSoldUsd = 0;
  let productsSoldBs = 0;
  let incomeUsd = 0;
  let incomeBs = 0;
  let incomeBsExact = 0;
  let changeUsd = 0;
  let changeBs = 0;
  let changeBsExact = 0;
  let totalDiscountsUsd = 0;
  let grossProfitUsd = 0;

  for (const tx of salesTxs) {
    const txRate = Math.max(0.01, Number(tx.bcvRate) || fallbackBcvRate || 1);
    const prodSold = computeTransactionProductsSold(tx);
    productsSoldUsd += prodSold.usd;
    productsSoldBs += prodSold.bs;
    totalDiscountsUsd += Math.max(0, Number(tx.discountUsd) || 0);

    if (tx.txType !== 'CREDIT_PAYMENT' && !isManualCreditTransaction(tx)) {
      const itemsCost = (tx.items || []).reduce((s, it) => s + ((Number(it.unitCostUsd) || 0) * (Number(it.quantity) || 0)), 0);
      grossProfitUsd += (prodSold.usd - itemsCost);
    }

    for (const p of (tx.payments || [])) {
      const meta = paymentMethodMeta(p.method);
      const amtOrig = Math.max(0, Number(p.amountOriginal) || 0);
      const isBs = String(p.currency || '').toUpperCase() === 'BS' || meta.currency === 'BS';
      const addBsExact = isBs ? amtOrig : roundBs(amtOrig, txRate);
      const addBs = Math.round(addBsExact);
      const addUsd = isBs ? (amtOrig / txRate) : amtOrig;

      methodOrigTotals[meta.key] = (methodOrigTotals[meta.key] || 0) + amtOrig;
      methodUsdTotals[meta.key] = (methodUsdTotals[meta.key] || 0) + addUsd;
      methodBsTotals[meta.key] = (methodBsTotals[meta.key] || 0) + addBs;

      incomeUsd += addUsd;
      incomeBs += addBs;
      incomeBsExact += addBsExact;

      if (meta.key === 'POS_BS') {
        const bankKey = String(p.bank || '').trim() || 'Sin especificar';
        posBankBsExact[bankKey] = (posBankBsExact[bankKey] || 0) + amtOrig;
        posBankUsd[bankKey] = (posBankUsd[bankKey] || 0) + (amtOrig / txRate);
      } else if (meta.key === 'PAGO_MOVIL') {
        const bankKey = String(p.bank || '').trim() || 'Sin especificar';
        pmBankBsExact[bankKey] = (pmBankBsExact[bankKey] || 0) + amtOrig;
        pmBankUsd[bankKey] = (pmBankUsd[bankKey] || 0) + (amtOrig / txRate);
      }
    }

    for (const ch of (tx.changes || [])) {
      const amtOrig = Math.max(0, Number(ch.amountOriginal) || 0);
      if (String(ch.currency || '').toUpperCase() === 'BS') {
        changeBs += Math.round(amtOrig);
        changeBsExact += amtOrig;
        changeUsd += amtOrig / txRate;
      } else {
        const chBs = roundBs(amtOrig, txRate);
        changeUsd += amtOrig;
        changeBs += chBs;
        changeBsExact += chBs;
      }
    }
  }

  const methodBreakdowns = PAYMENT_METHODS
    .filter((m) => (methodOrigTotals[m.key] || 0) > 0.0001)
    .map((m) => ({
      method: m,
      label: m.label,
      currency: m.currency,
      amountOriginal: roundUsd2(methodOrigTotals[m.key]),
      amountUsdEq: roundUsd2(methodUsdTotals[m.key]),
      amountBsEq: Math.round(methodBsTotals[m.key])
    }));

  const posBankBreakdowns = Object.entries(posBankBsExact)
    .map(([bankName, exact]) => ({
      bankName,
      amountBsExact: roundUsd2(exact),
      amountBs: Math.round(exact),
      amountUsdEq: roundUsd2(posBankUsd[bankName] || 0)
    }))
    .sort((a, b) => b.amountBsExact - a.amountBsExact);

  const pagoMovilBankBreakdowns = Object.entries(pmBankBsExact)
    .map(([bankName, exact]) => ({
      bankName,
      amountBsExact: roundUsd2(exact),
      amountBs: Math.round(exact),
      amountUsdEq: roundUsd2(pmBankUsd[bankName] || 0)
    }))
    .sort((a, b) => b.amountBsExact - a.amountBsExact);

  const totalExpensesUsd = roundUsd2((expenses || []).reduce((s, e) => s + (Number(e.amountUsd) || 0), 0));
  const totalExpensesBs = (expenses || []).reduce((s, e) => s + Math.round(Number(e.amountBs) || 0), 0);

  return {
    periodLabel,
    bcvRate: fallbackBcvRate,
    allTransactions: transactions || [],
    salesTransactions: salesTxs,
    expenses: expenses || [],
    methodBreakdowns,
    posBankBreakdowns,
    pagoMovilBankBreakdowns,
    totalProductsSoldUsd: roundUsd2(productsSoldUsd),
    totalProductsSoldBs: Math.round(productsSoldBs),
    totalIncomeUsd: roundUsd2(incomeUsd),
    totalIncomeBs: Math.round(incomeBsExact),
    totalIncomeBsExact: roundUsd2(incomeBsExact),
    totalChangeUsd: roundUsd2(changeUsd),
    totalChangeBs: Math.round(changeBsExact),
    totalExpensesUsd,
    totalExpensesBs,
    netCashUsd: roundUsd2(incomeUsd - changeUsd - totalExpensesUsd),
    netCashBs: Math.round(incomeBsExact - changeBsExact - totalExpensesBs),
    netCashBsExact: roundUsd2(incomeBsExact - changeBsExact - totalExpensesBs),
    totalDiscountsUsd: roundUsd2(totalDiscountsUsd),
    estimatedGrossProfitUsd: roundUsd2(grossProfitUsd)
  };
}

// --- Credits & Reconciliation ---
export function customerOpenCreditTransactions(customerId, transactions) {
  if (!customerId) return [];
  return (transactions || [])
    .filter((tx) =>
      tx.customerId === customerId &&
      tx.txType !== 'CREDIT_PAYMENT' &&
      tx.txType !== 'RETURN' &&
      tx.txType !== 'WASTE' &&
      !tx.creditPaid &&
      (Number(tx.creditRemainingUsd) || 0) > 0.005
    )
    .sort((a, b) => (Number(a.createdAtMillis) || 0) - (Number(b.createdAtMillis) || 0));
}

export function effectiveCustomerPendingDebtUsd(customer, transactions) {
  if (!customer) return 0;
  const openTxs = customerOpenCreditTransactions(customer.id, transactions);
  if (openTxs.length > 0) {
    return roundUsd2(openTxs.reduce((s, t) => s + (Number(t.creditRemainingUsd) || 0), 0));
  }
  const hasCreditTxs = (transactions || []).some((t) =>
    t.customerId === customer.id && (t.txType === 'CREDIT' || t.txType === 'CREDIT_ADVANCE')
  );
  return hasCreditTxs ? 0 : roundUsd2(Math.max(0, Number(customer.pendingDebtUsd) || 0));
}

export function allocateCreditPayment(openCredits, amountToApplyUsd, targetInvoiceId = null) {
  const ordered = targetInvoiceId
    ? openCredits.filter((t) => t.id === targetInvoiceId)
    : [...openCredits].sort((a, b) => (Number(a.createdAtMillis) || 0) - (Number(b.createdAtMillis) || 0));

  let remainingBudget = roundUsd2(Math.max(0, amountToApplyUsd));
  const results = [];
  const updatedMap = {};

  for (const tx of ordered) {
    if (remainingBudget <= 0.005) break;
    const prevRem = roundUsd2(Math.max(0, Number(tx.creditRemainingUsd) || 0));
    if (prevRem <= 0.005) continue;
    const applied = roundUsd2(Math.min(remainingBudget, prevRem));
    const newRem = roundUsd2(Math.max(0, prevRem - applied));
    const settled = newRem <= 0.009;
    const finalNewRem = settled ? 0 : newRem;
    remainingBudget = roundUsd2(Math.max(0, remainingBudget - applied));

    const updatedTx = {
      ...tx,
      creditRemainingUsd: finalNewRem,
      creditPaid: settled,
      paidUsdEquivalent: roundUsd2((Number(tx.paidUsdEquivalent) || 0) + applied)
    };
    updatedMap[tx.id] = updatedTx;
    results.push({ originalTx: tx, previousRemainingUsd: prevRem, appliedUsd: applied, newRemainingUsd: finalNewRem, settled });
  }

  const totalApplied = roundUsd2(results.reduce((s, r) => s + r.appliedUsd, 0));
  const summaryNote = results.map((r) => {
    const tag = r.settled ? 'CANCELADA' : `Abono (Resta ${fmtUsd(r.newRemainingUsd)})`;
    return `#${r.originalTx.controlNumber}${r.originalTx.suffix}: ${fmtUsd(r.appliedUsd)} ${tag}`;
  }).join(' | ');

  return {
    results,
    totalAppliedToInvoicesUsd: totalApplied,
    unallocatedRemainderUsd: remainingBudget,
    updatedTransactionsMap: updatedMap,
    summaryNote
  };
}

// --- Combos & Stock Capacity ---
export function computeComboStockCapacity(combo, products) {
  const byId = new Map((products || []).map((p) => [p.id, p]));
  const items = Array.isArray(combo?.items) ? combo.items : [];
  if (items.length === 0) return 0;
  let minCap = Infinity;
  for (const it of items) {
    const req = Number(it.quantity) || 0;
    if (req <= 0) continue;
    const prod = byId.get(it.productId);
    if (!prod) return 0;
    const cap = Math.floor((Number(prod.stock) || 0) / req);
    if (cap < minCap) minCap = cap;
  }
  return Number.isFinite(minCap) ? Math.max(0, minCap) : 0;
}

export function computeCartStockDeltas(cartItems) {
  const deltas = {};
  for (const item of (cartItems || [])) {
    if (!item.productId) continue;
    deltas[item.productId] = (deltas[item.productId] || 0) + (Number(item.quantity) || 0);
  }
  return deltas;
}

export function isRealMerchandisePurchase(inv) {
  if (!inv) return false;
  if (inv.manualPayable && inv.payableCategory && inv.payableCategory !== 'SUPPLIER') return false;
  return !inv.manualPayable || (Array.isArray(inv.items) && inv.items.length > 0);
}

export function effectiveInvoiceRemaining(inv) {
  if (!inv || inv.paid) return 0;
  const rem = Number(inv.remainingUsd);
  const total = Number(inv.totalUsd) || 0;
  const paidUsd = Number(inv.paidUsd) || 0;
  if (rem > 0.005) return roundUsd2(rem);
  return roundUsd2(Math.max(0, total - paidUsd));
}

// --- Venezuelan Cédula Normalization & sistemaspnp.com Clipboard Parser ---
export function normalizeCedulaLookupKey(raw) {
  const clean = String(raw || '').trim().toUpperCase().replace(/[^A-Z0-9]/g, '');
  if (!clean) return '';
  return clean.replace(/^[VE]/, '');
}

export function extractCedulaDigitsForLookup(raw) {
  return String(raw || '').replace(/\D/g, '');
}

export function findMatchingCustomerByDocId(customers, rawDocId, excludeCustomerId = null) {
  const key = normalizeCedulaLookupKey(rawDocId);
  if (key.length < 4 || key === 'SD') return null;
  return (customers || []).find((c) =>
    c.active !== false &&
    c.id !== excludeCustomerId &&
    normalizeCedulaLookupKey(c.docId) === key
  ) || null;
}

const LOOKUP_BOUNDARY_RE = /(?:^|[\s\n\r|•;])(Consultar\s+(?:otra|nueva)\s+c[eé]dula\s*:?|N[uú]mero\s+de\s+C[eé]dula\s*:?|Nro\.?\s*C[eé]dula\s*:?|C[eé]dula\s*:|C\.?I\.?\s*:|Nacionalidad\s*:|R\.?I\.?F\.?\s*:|Primer\s+Nombre\s*\/\s*Nombres\s*:|Nombre\s+del\s+Centro\s*:|Nombres?\s*:|Primer\s+Apellido\s*:|1er\.?\s+Apellido\s*:|Segundo\s+Apellido\s*:|2do\.?\s+Apellido\s*:|Apellidos?\s*:|Datos\s+CNE(?:\s*:|\b)|Registro\s+Electoral(?:\s*:|\b)|Datos\s+Electorales(?:\s*:|\b)|Estado\s*:|Municipio\s*:|Parroquia\s*:|Centro(?:\s+Electoral|\s+de\s+Votaci[oó]n)?\s*:|Direcci[oó]n(?:\s+del\s+Centro)?\s*:|Sexo\s*:|Fecha\s+de\s+Nacimiento\s*:|Objeci[oó]n\s*:|Fallecido\s*:|Nueva\s+b[uú]squeda\b|Imprimir\b)/gi;

function stripAccentsLower(input) {
  return String(input || '')
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .toLowerCase();
}

function classifyBoundaryLabel(rawLabel) {
  const norm = stripAccentsLower(rawLabel).replace(/:/g, '').replace(/\s+/g, ' ').trim();
  if (norm === 'cedula' || norm === 'c.i.' || norm === 'ci' || norm === 'numero de cedula' || norm === 'nro. cedula' || norm === 'nro cedula') return 'CEDULA';
  if (norm === 'nacionalidad') return 'NATIONALITY';
  if (norm === 'nombres' || norm === 'nombre' || norm === 'primer nombre / nombres') return 'NOMBRES';
  if (norm === 'primer apellido' || norm === '1er apellido' || norm === '1er. apellido') return 'PRIMER_APELLIDO';
  if (norm === 'segundo apellido' || norm === '2do apellido' || norm === '2do. apellido') return 'SEGUNDO_APELLIDO';
  if (norm === 'apellidos' || norm === 'apellido') return 'APELLIDOS';
  return 'OTHER';
}

function cleanLookupFieldValue(slice) {
  const lines = String(slice || '')
    .replace(/\u00A0/g, ' ')
    .split('\n')
    .map((line) => line.replace(/\t/g, ' ').replace(/\s+/g, ' ').trim().replace(/^[|•;:]+|[|•;:]+$/g, '').trim())
    .filter(Boolean);
  const first = lines[0] || '';
  const lower = stripAccentsLower(first);
  if (!lower || lower === '-' || lower === '--' || lower === '---' || lower === 'n/a' || lower === 'na' || lower === 'null' || lower === 'ninguno' || lower === 'no posee' || lower === 'sin informacion') {
    return '';
  }
  return first;
}

export function parseVenezuelanCedulaLookupText(rawText) {
  if (!rawText || !String(rawText).trim()) return null;
  const input = String(rawText).replace(/\r\n/g, '\n').replace(/\r/g, '\n').replace(/\u00A0/g, ' ');
  LOOKUP_BOUNDARY_RE.lastIndex = 0;
  const boundaries = [];
  let m;
  while ((m = LOOKUP_BOUNDARY_RE.exec(input)) !== null) {
    const labelStr = m[1];
    const startIdx = m.index + m[0].indexOf(labelStr);
    const contentStart = m.index + m[0].length;
    boundaries.push({ kind: classifyBoundaryLabel(labelStr), startIndex: startIdx, contentStartIndex: contentStart });
  }
  if (boundaries.length === 0) return null;

  let rawCedula = '';
  let rawNationality = '';
  let nombres = '';
  let primerApellido = '';
  let segundoApellido = '';
  let apellidosFallback = '';

  boundaries.forEach((b, i) => {
    const nextStart = boundaries[i + 1]?.startIndex ?? input.length;
    if (nextStart <= b.contentStartIndex) return;
    const val = cleanLookupFieldValue(input.slice(b.contentStartIndex, nextStart));
    if (!val) return;
    if (b.kind === 'CEDULA' && !rawCedula) rawCedula = val;
    else if (b.kind === 'NATIONALITY' && !rawNationality) rawNationality = val;
    else if (b.kind === 'NOMBRES' && !nombres) nombres = val;
    else if (b.kind === 'PRIMER_APELLIDO' && !primerApellido) primerApellido = val;
    else if (b.kind === 'SEGUNDO_APELLIDO' && !segundoApellido) segundoApellido = val;
    else if (b.kind === 'APELLIDOS' && !apellidosFallback) apellidosFallback = val;
  });

  const cedulaDigits = extractCedulaDigitsForLookup(rawCedula);
  const upNat = rawNationality.toUpperCase();
  const upCed = rawCedula.toUpperCase();
  const prefix = (upCed.startsWith('E') || upNat.startsWith('E')) ? 'E' : (upCed.startsWith('P') ? 'P' : 'V');
  const formattedDocId = cedulaDigits ? `${prefix}-${cedulaDigits}` : '';

  const resolvedPrimer = primerApellido || apellidosFallback;
  const resolvedSegundo = primerApellido ? segundoApellido : '';
  const fullName = [nombres, resolvedPrimer, resolvedSegundo].filter(Boolean).join(' ').replace(/\s+/g, ' ').trim();

  const valid = (cedulaDigits.length >= 4 && Boolean(fullName)) || (Boolean(nombres) && Boolean(resolvedPrimer || resolvedSegundo));
  if (!valid) return null;

  return {
    cedulaDigits,
    nationality: prefix,
    formattedDocId,
    nombres,
    primerApellido: resolvedPrimer,
    segundoApellido: resolvedSegundo,
    fullName
  };
}

export function looksLikeCedulaLookupPayload(raw) {
  return parseVenezuelanCedulaLookupText(raw) !== null;
}
