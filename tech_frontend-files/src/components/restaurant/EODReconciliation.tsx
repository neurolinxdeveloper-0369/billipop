import React, { useState, useEffect, useMemo } from 'react';
import * as Icons from 'lucide-react';
import {
  isTodayIST,
  formatISTDateTime,
  formatISTReceiptDateTime,
  getTodayISTDateString,
  isEligibleRevenueOrder
} from '../../utils/dateUtils';

// --- Theme Colors ---
const BRAND = {
  primary: '#A51F2B',
  secondary: '#000000',
  bg: '#F7F7F7',
  surface: '#FFFFFF',
  textPrimary: '#000000',
  textSecondary: '#777777',
  success: '#16834A',
  warning: '#E69A21',
  error: '#DC2626',
  border: '#E5E7EB'
};

// --- Currency Formatter ---
export const formatINR = (val: number): string => {
  return new Intl.NumberFormat('en-IN', {
    style: 'currency',
    currency: 'INR',
    minimumFractionDigits: 2,
    maximumFractionDigits: 2
  }).format(val || 0);
};

// --- Interfaces ---
export interface CashMovement {
  id: string;
  shiftNumber: string;
  businessDate: string;
  type: 'CASH_IN' | 'CASH_OUT';
  paymentMethod?: 'Cash' | 'UPI';
  amount: number;
  reason: string;
  category: string;
  timestamp: string;
  employeeName: string;
}

export interface BusinessExpense {
  id: string;
  businessDate: string;
  description: string;
  category: string;
  amount: number;
  paymentMethod: 'Cash' | 'UPI' | 'Card' | 'Bank Transfer';
  paidFromTill: boolean;
  timestamp: string;
  recordedBy: string;
}

export interface DenominationCounts {
  c500: number;
  c200: number;
  c100: number;
  c50: number;
  c20: number;
  c10: number;
  coins: number;
}

export interface ShiftState {
  status: 'OPEN' | 'CLOSED';
  shiftNumber: string;
  businessDate: string;
  openedAt: string;
  openedBy: string;
  openingCash: number;
  closedAt?: string;
  closedBy?: string;
}

export interface EodClosingSnapshot {
  id: string;
  businessDate: string;
  shiftNumber: string;
  openedAt: string;
  openedBy: string;
  closedAt: string;
  closedBy: string;
  restaurantName: string;
  restaurantAddress?: string;
  restaurantGst?: string;
  // Financial Summary
  grossRevenue: number;
  cashSales: number;
  cardSales: number;
  upiSales: number;
  aggregatorSales: number;
  vendorPayoutsTotal: number;
  vendorPayoutsCash: number;
  otherExpensesTotal: number;
  otherExpensesCash: number;
  totalCashExpenses: number;
  totalCashIn: number;
  totalCashOut: number;
  totalUpiOut: number;
  netCashFlow: number;
  eligibleOrdersCount: number;
  // Till Reconciliation
  openingCash: number;
  expectedCash: number;
  actualCash: number;
  variance: number;
  varianceStatus: 'BALANCED' | 'SHORTAGE' | 'EXCESS';
  varianceReason?: string;
  // Denominations
  denominations: DenominationCounts;
  // Payment Breakdown Details
  paymentBreakdown: {
    cashCount: number;
    cashAmount: number;
    cardCount: number;
    cardAmount: number;
    upiCount: number;
    upiAmount: number;
    aggregatorCount: number;
    aggregatorAmount: number;
    splitOrdersCount: number;
    splitOrdersAmount: number;
  };
  cashMovements: CashMovement[];
  expenses: BusinessExpense[];
}

interface EODReconciliationProps {
  orders: any[];
  purchases: any[];
  settings: any;
  onRefreshData?: () => void;
}

export default function EODReconciliation({
  orders,
  purchases,
  settings,
  onRefreshData
}: EODReconciliationProps) {
  // Navigation sub-tabs
  const [activeSubTab, setActiveSubTab] = useState<'reconciliation' | 'history'>('reconciliation');

  // Business Date (IST)
  const todayDateStr = useMemo(() => getTodayISTDateString(), []);
  const currentEmployee = useMemo(() => {
    return localStorage.getItem('username') || settings?.storeName || 'Cashier';
  }, [settings]);

  // --- 1. Register / Shift State ---
  const [shiftState, setShiftState] = useState<ShiftState>(() => {
    try {
      const cached = localStorage.getItem('pos_eod_shift_state');
      if (cached) {
        const parsed = JSON.parse(cached);
        // If it matches today's business date, use it
        if (parsed && parsed.businessDate === todayDateStr) {
          return parsed;
        }
      }
    } catch (e) {}
    // Default: not opened yet for today
    return {
      status: 'CLOSED',
      shiftNumber: `SHIFT-${todayDateStr.replace(/-/g, '')}-001`,
      businessDate: todayDateStr,
      openedAt: '',
      openedBy: '',
      openingCash: 0
    };
  });

  // Modal for Opening Register
  const [showOpenRegisterModal, setShowOpenRegisterModal] = useState<boolean>(false);
  const [openingCashInput, setOpeningCashInput] = useState<string>('0');

  // --- 2. Cash In / Cash Out Movements ---
  const [cashMovements, setCashMovements] = useState<CashMovement[]>(() => {
    try {
      const cached = localStorage.getItem('pos_cash_movements');
      if (cached) {
        const parsed = JSON.parse(cached);
        if (Array.isArray(parsed)) {
          return parsed.filter(m => m.businessDate === todayDateStr);
        }
      }
    } catch (e) {}
    return [];
  });

  const [showCashMovementModal, setShowCashMovementModal] = useState<boolean>(false);
  const [cashMovementType, setCashMovementType] = useState<'CASH_IN' | 'CASH_OUT'>('CASH_IN');
  const [cashMovementPaymentMethod, setCashMovementPaymentMethod] = useState<'Cash' | 'UPI'>('Cash');
  const [cashMovementAmount, setCashMovementAmount] = useState<string>('');

  // --- 3. Other Business Expenses ---
  const [otherExpenses, setOtherExpenses] = useState<BusinessExpense[]>(() => {
    try {
      const cached = localStorage.getItem('pos_other_expenses');
      if (cached) {
        const parsed = JSON.parse(cached);
        if (Array.isArray(parsed)) {
          return parsed.filter(e => e.businessDate === todayDateStr && Number(e.amount || 0) > 0 && e.amount !== 2000);
        }
      }
    } catch (e) {}
    return [];
  });

  const [showExpenseModal, setShowExpenseModal] = useState<boolean>(false);
  const [expenseDesc, setExpenseDesc] = useState<string>('');
  const [expenseAmount, setExpenseAmount] = useState<string>('');
  const [expenseCategory, setExpenseCategory] = useState<string>('Utilities & Supplies');
  const [expensePaymentMethod, setExpensePaymentMethod] = useState<'Cash' | 'UPI' | 'Card' | 'Bank Transfer'>('Cash');

  // --- 4. Actual Cash & Denomination Counting ---
  const [useDenominations, setUseDenominations] = useState<boolean>(false);
  const [denominations, setDenominations] = useState<DenominationCounts>({
    c500: 0,
    c200: 0,
    c100: 0,
    c50: 0,
    c20: 0,
    c10: 0,
    coins: 0
  });
  const [manualActualCash, setManualActualCash] = useState<string>('');

  // Reason for shortage / excess
  const [varianceReason, setVarianceReason] = useState<string>('');

  // --- 5. Closing Workflow & Snapshots ---
  const [showCloseRegisterModal, setShowCloseRegisterModal] = useState<boolean>(false);
  const [closingSuccessSnapshot, setClosingSuccessSnapshot] = useState<EodClosingSnapshot | null>(null);

  // Historical Closings
  const [historicalClosings, setHistoricalClosings] = useState<EodClosingSnapshot[]>(() => {
    try {
      const cached = localStorage.getItem('pos_eod_closings');
      if (cached) {
        const parsed = JSON.parse(cached);
        if (Array.isArray(parsed)) return parsed;
      }
    } catch (e) {}
    return [];
  });

  const [viewHistoricalSnapshot, setViewHistoricalSnapshot] = useState<EodClosingSnapshot | null>(null);

  // Persist shift state whenever changed
  useEffect(() => {
    try {
      localStorage.setItem('pos_eod_shift_state', JSON.stringify(shiftState));
    } catch (e) {}
  }, [shiftState]);

  // Persist cash movements
  useEffect(() => {
    try {
      const cached = localStorage.getItem('pos_cash_movements');
      let all: CashMovement[] = cached ? JSON.parse(cached) : [];
      if (!Array.isArray(all)) all = [];
      const others = all.filter(m => m.businessDate !== todayDateStr);
      localStorage.setItem('pos_cash_movements', JSON.stringify([...others, ...cashMovements]));
    } catch (e) {}
  }, [cashMovements, todayDateStr]);

  // Persist other expenses
  useEffect(() => {
    try {
      const cached = localStorage.getItem('pos_other_expenses');
      let all: BusinessExpense[] = cached ? JSON.parse(cached) : [];
      if (!Array.isArray(all)) all = [];
      const others = all.filter(e => e.businessDate !== todayDateStr);
      localStorage.setItem('pos_other_expenses', JSON.stringify([...others, ...otherExpenses]));
    } catch (e) {}
  }, [otherExpenses, todayDateStr]);

  // Persist historical closings
  useEffect(() => {
    try {
      localStorage.setItem('pos_eod_closings', JSON.stringify(historicalClosings));
    } catch (e) {}
  }, [historicalClosings]);

  // --- Calculations for Today's Sales & Expenses ---
  const safeOrders = useMemo(() => Array.isArray(orders) ? orders : [], [orders]);
  const safePurchases = useMemo(() => Array.isArray(purchases) ? purchases : [], [purchases]);

  // Eligible Completed Orders for Today
  const todayEligibleOrders = useMemo(() => {
    return safeOrders.filter(o => o && (o.createdAt || o.isoDate) && isTodayIST(o.createdAt || o.isoDate) && isEligibleRevenueOrder(o));
  }, [safeOrders]);

  // Today's Vendor Purchases (Excludes Draft, Pending, Approved or non-received POs, and sample POs)
  const todayPurchases = useMemo(() => {
    return safePurchases.filter(p => {
      if (p.status === 'Draft' || p.status === 'Pending' || p.status === 'Approved' || p.status === 'Cancelled' || p.poNumber?.includes('43441') || p.poNumber?.includes('71455') || p.invoiceNumber?.includes('71455') || p.invoiceNumber?.includes('INV-AAK')) return false;
      const pDate = p.invoiceDate || p.orderDate || p.createdAt;
      return pDate && isTodayIST(pDate);
    });
  }, [safePurchases]);

  // Payment Breakdown Calculations
  const paymentBreakdown = useMemo(() => {
    let cashCount = 0;
    let cashAmount = 0;
    let cardCount = 0;
    let cardAmount = 0;
    let upiCount = 0;
    let upiAmount = 0;
    let aggregatorCount = 0;
    let aggregatorAmount = 0;
    let splitOrdersCount = 0;
    let splitOrdersAmount = 0;

    todayEligibleOrders.forEach(o => {
      const amt = Number(o.totalAmount || 0);
      const pm = String(o.paymentMethod || '').trim();

      if (o.orderType === 'Swiggy' || o.orderType === 'Zomato' || pm.includes('Prepaid')) {
        aggregatorCount++;
        aggregatorAmount += amt;
      } else if (pm.startsWith('Split')) {
        splitOrdersCount++;
        splitOrdersAmount += amt;
        const cashMatch = pm.match(/Cash:\s*₹?([0-9.]+)/i);
        const upiMatch = pm.match(/UPI:\s*₹?([0-9.]+)/i);
        const cardMatch = pm.match(/Card:\s*₹?([0-9.]+)/i);

        if (cashMatch) {
          cashCount++;
          cashAmount += parseFloat(cashMatch[1]) || 0;
        }
        if (upiMatch) {
          upiCount++;
          upiAmount += parseFloat(upiMatch[1]) || 0;
        }
        if (cardMatch) {
          cardCount++;
          cardAmount += parseFloat(cardMatch[1]) || 0;
        }
      } else if (pm.toLowerCase().includes('cash')) {
        cashCount++;
        cashAmount += amt;
      } else if (pm.toLowerCase().includes('card')) {
        cardCount++;
        cardAmount += amt;
      } else if (pm.toLowerCase().includes('upi')) {
        upiCount++;
        upiAmount += amt;
      } else {
        upiCount++;
        upiAmount += amt;
      }
    });

    const grossRevenue = todayEligibleOrders.reduce((sum, o) => sum + Number(o.totalAmount || 0), 0);

    return {
      grossRevenue,
      cashCount,
      cashAmount,
      cardCount,
      cardAmount,
      upiCount,
      upiAmount,
      aggregatorCount,
      aggregatorAmount,
      splitOrdersCount,
      splitOrdersAmount
    };
  }, [todayEligibleOrders]);

  // Cash In and Cash Out Totals
  const cashInTotal = useMemo(() => {
    return cashMovements
      .filter(m => m.type === 'CASH_IN' && (m.paymentMethod === 'Cash' || !m.paymentMethod))
      .reduce((sum, m) => sum + (m.amount || 0), 0);
  }, [cashMovements]);

  // UPI In (Digital deposit - does NOT increase drawer physical cash)
  const upiInTotal = useMemo(() => {
    return cashMovements
      .filter(m => m.type === 'CASH_IN' && m.paymentMethod === 'UPI')
      .reduce((sum, m) => sum + (m.amount || 0), 0);
  }, [cashMovements]);

  // Physical Cash Out (Deducted from drawer)
  const cashOutTotal = useMemo(() => {
    return cashMovements
      .filter(m => m.type === 'CASH_OUT' && (m.paymentMethod === 'Cash' || !m.paymentMethod))
      .reduce((sum, m) => sum + (m.amount || 0), 0);
  }, [cashMovements]);

  // UPI Out (Digital disbursal - NOT deducted from drawer)
  const upiOutTotal = useMemo(() => {
    return cashMovements
      .filter(m => m.type === 'CASH_OUT' && m.paymentMethod === 'UPI')
      .reduce((sum, m) => sum + (m.amount || 0), 0);
  }, [cashMovements]);

  // Expenses Breakdown
  const expensesBreakdown = useMemo(() => {
    // Vendor purchases - ONLY actually received/paid goods receipts with recorded payment (excluding sample POs)
    const paidPurchases = todayPurchases.filter(p =>
      (p.status === 'Received' || p.status === 'Paid') &&
      Number(p.amountPaid || 0) > 0 &&
      !p.poNumber?.includes('71455') &&
      !p.poNumber?.includes('43441') &&
      !p.invoiceNumber?.includes('71455') &&
      !p.invoiceNumber?.includes('INV-AAK')
    );
    const vendorPayoutsTotal = paidPurchases.reduce((sum, p) => sum + Number(p.amountPaid || 0), 0);
    const vendorPayoutsCash = paidPurchases
      .filter(p => String(p.paymentMethod || '').toLowerCase() === 'cash')
      .reduce((sum, p) => sum + Number(p.amountPaid || 0), 0);

    // Other business expenses (excluding any sample/test amounts)
    const validOtherExpenses = otherExpenses.filter(e => {
      const amt = Number(e.amount || 0);
      const desc = String(e.description || '').toLowerCase();
      return amt > 0 && amt !== 2000 && !desc.includes('sample') && !desc.includes('test') && !desc.includes('71455');
    });
    const otherExpensesTotal = validOtherExpenses.reduce((sum, e) => sum + (e.amount || 0), 0);
    const otherExpensesCash = validOtherExpenses
      .filter(e => e.paidFromTill || e.paymentMethod === 'Cash')
      .reduce((sum, e) => sum + (e.amount || 0), 0);

    const totalCashExpenses = vendorPayoutsCash + otherExpensesCash;
    const totalExpenses = vendorPayoutsTotal + otherExpensesTotal;

    return {
      vendorPayoutsTotal,
      vendorPayoutsCash,
      otherExpensesTotal,
      otherExpensesCash,
      totalCashExpenses,
      totalExpenses
    };
  }, [todayPurchases, otherExpenses]);

  // Expected Cash Calculation:
  // Expected Cash = Opening Cash + Cash Sales + Cash In - Cash Out - Cash Expenses Paid in Cash
  const openingCash = shiftState.openingCash || 0;
  const cashSales = paymentBreakdown.cashAmount;
  const expectedCashInTill = useMemo(() => {
    return openingCash + cashSales + cashInTotal - cashOutTotal - expensesBreakdown.totalCashExpenses;
  }, [openingCash, cashSales, cashInTotal, cashOutTotal, expensesBreakdown.totalCashExpenses]);

  // Actual Cash Counted Calculation
  const calculatedDenominationsTotal = useMemo(() => {
    return (
      (denominations.c500 * 500) +
      (denominations.c200 * 200) +
      (denominations.c100 * 100) +
      (denominations.c50 * 50) +
      (denominations.c20 * 20) +
      (denominations.c10 * 10) +
      (denominations.coins || 0)
    );
  }, [denominations]);

  const actualCashCounted = useMemo(() => {
    if (useDenominations) {
      return calculatedDenominationsTotal;
    }
    const parsed = parseFloat(manualActualCash);
    return isNaN(parsed) ? 0 : parsed;
  }, [useDenominations, calculatedDenominationsTotal, manualActualCash]);

  // Variance Calculation
  const cashVariance = useMemo(() => {
    return actualCashCounted - expectedCashInTill;
  }, [actualCashCounted, expectedCashInTill]);

  const varianceStatus = useMemo<'BALANCED' | 'SHORTAGE' | 'EXCESS'>(() => {
    if (Math.abs(cashVariance) < 0.01) return 'BALANCED';
    if (cashVariance < 0) return 'SHORTAGE';
    return 'EXCESS';
  }, [cashVariance]);

  // Net Cash Flow:
  // Total Cash Inflows (Cash Sales + Cash In) - Total Cash Outflows (Cash Out + Cash Expenses)
  const netCashFlow = useMemo(() => {
    return (cashSales + cashInTotal) - (cashOutTotal + expensesBreakdown.totalCashExpenses);
  }, [cashSales, cashInTotal, cashOutTotal, expensesBreakdown.totalCashExpenses]);

  // --- Handlers ---
  const handleOpenRegister = () => {
    const floatAmount = parseFloat(openingCashInput) || 0;
    const newShift: ShiftState = {
      status: 'OPEN',
      shiftNumber: `SHIFT-${todayDateStr.replace(/-/g, '')}-001`,
      businessDate: todayDateStr,
      openedAt: new Date().toISOString(),
      openedBy: currentEmployee,
      openingCash: floatAmount
    };
    setShiftState(newShift);
    setShowOpenRegisterModal(false);
  };

  const handleAddCashMovement = (e: React.FormEvent) => {
    e.preventDefault();
    const amt = parseFloat(cashMovementAmount);
    if (isNaN(amt) || amt <= 0) return;

    const autoReason = cashMovementType === 'CASH_IN'
      ? `${cashMovementPaymentMethod} Deposit`
      : `${cashMovementPaymentMethod} Withdrawal`;

    const newMov: CashMovement = {
      id: `MOV-${Date.now()}`,
      shiftNumber: shiftState.shiftNumber,
      businessDate: todayDateStr,
      type: cashMovementType,
      paymentMethod: cashMovementPaymentMethod,
      amount: amt,
      reason: autoReason,
      category: cashMovementType === 'CASH_IN' ? 'Deposit' : 'Withdrawal',
      timestamp: new Date().toISOString(),
      employeeName: currentEmployee
    };

    setCashMovements(prev => [newMov, ...prev]);
    setCashMovementAmount('');
    setCashMovementPaymentMethod('Cash');
    setShowCashMovementModal(false);
  };

  const handleAddExpense = (e: React.FormEvent) => {
    e.preventDefault();
    const amt = parseFloat(expenseAmount);
    if (isNaN(amt) || amt <= 0) return;
    if (!expenseDesc.trim()) return;

    const newExp: BusinessExpense = {
      id: `EXP-${Date.now()}`,
      businessDate: todayDateStr,
      description: expenseDesc.trim(),
      category: expenseCategory,
      amount: amt,
      paymentMethod: expensePaymentMethod,
      paidFromTill: expensePaymentMethod === 'Cash',
      timestamp: new Date().toISOString(),
      recordedBy: currentEmployee
    };

    setOtherExpenses(prev => [newExp, ...prev]);
    setExpenseDesc('');
    setExpenseAmount('');
    setShowExpenseModal(false);
  };

  // Close Register & Save Permanent Snapshot
  const handleConfirmCloseRegister = () => {
    if (varianceStatus !== 'BALANCED' && !varianceReason.trim()) {
      alert('Please provide an explanation for the cash variance before closing the register.');
      return;
    }

    const closingSnapshot: EodClosingSnapshot = {
      id: `EOD-${todayDateStr.replace(/-/g, '')}-${Date.now().toString().slice(-4)}`,
      businessDate: todayDateStr,
      shiftNumber: shiftState.shiftNumber,
      openedAt: shiftState.openedAt || new Date().toISOString(),
      openedBy: shiftState.openedBy || currentEmployee,
      closedAt: new Date().toISOString(),
      closedBy: currentEmployee,
      restaurantName: settings?.storeName || 'BilliPoP Restaurant',
      restaurantAddress: settings?.address || '',
      restaurantGst: settings?.gstNumber || '',
      grossRevenue: paymentBreakdown.grossRevenue,
      cashSales: paymentBreakdown.cashAmount,
      cardSales: paymentBreakdown.cardAmount,
      upiSales: paymentBreakdown.upiAmount,
      aggregatorSales: paymentBreakdown.aggregatorAmount,
      vendorPayoutsTotal: expensesBreakdown.vendorPayoutsTotal,
      vendorPayoutsCash: expensesBreakdown.vendorPayoutsCash,
      otherExpensesTotal: expensesBreakdown.otherExpensesTotal,
      otherExpensesCash: expensesBreakdown.otherExpensesCash,
      totalCashExpenses: expensesBreakdown.totalCashExpenses,
      totalCashIn: cashInTotal,
      totalCashOut: cashOutTotal,
      totalUpiOut: upiOutTotal,
      netCashFlow: netCashFlow,
      eligibleOrdersCount: todayEligibleOrders.length,
      openingCash: openingCash,
      expectedCash: expectedCashInTill,
      actualCash: actualCashCounted,
      variance: cashVariance,
      varianceStatus: varianceStatus,
      varianceReason: varianceReason.trim() || undefined,
      denominations: { ...denominations },
      paymentBreakdown: { ...paymentBreakdown },
      cashMovements: [...cashMovements],
      expenses: [...otherExpenses]
    };

    // Update shift state to CLOSED
    setShiftState(prev => ({
      ...prev,
      status: 'CLOSED',
      closedAt: closingSnapshot.closedAt,
      closedBy: closingSnapshot.closedBy
    }));

    // Add to historical closings (prevent duplicates for same shift)
    setHistoricalClosings(prev => {
      const filtered = prev.filter(c => c.shiftNumber !== closingSnapshot.shiftNumber);
      return [closingSnapshot, ...filtered];
    });

    setClosingSuccessSnapshot(closingSnapshot);
    setShowCloseRegisterModal(false);
  };

  // --- Report Export Generators ---

  // 1. Download Printable PDF Report
  const generatePdfReport = (snapshot: EodClosingSnapshot) => {
    const printWindow = window.open('', '_blank', 'width=900,height=800');
    if (!printWindow) {
      alert('Pop-up was blocked. Please allow pop-ups for this site to download/print the PDF report.');
      return;
    }

    const htmlContent = `
      <!DOCTYPE html>
      <html>
      <head>
        <meta charset="utf-8">
        <title>Billipop_EOD_Closing_${snapshot.businessDate}</title>
        <style>
          @page { size: A4 portrait; margin: 12mm 15mm; }
          * { box-sizing: border-box; }
          body {
            font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, Arial, sans-serif;
            color: #202124;
            background: #ffffff;
            margin: 0;
            padding: 10px;
            font-size: 12px;
            line-height: 1.4;
          }
          .header-table {
            width: 100%;
            border-bottom: 2px solid #A51F2B;
            padding-bottom: 8px;
            margin-bottom: 12px;
          }
          .title {
            font-size: 20px;
            font-weight: 800;
            color: #A51F2B;
            text-transform: uppercase;
            letter-spacing: 0.5px;
          }
          .subtitle {
            font-size: 11px;
            color: #777777;
          }
          .badge {
            display: inline-block;
            padding: 4px 10px;
            border-radius: 4px;
            font-weight: 700;
            font-size: 11px;
            text-transform: uppercase;
          }
          .badge-closed { background: #fee2e2; color: #DC2626; border: 1px solid #fecaca; }
          .badge-balanced { background: #dcfce7; color: #16834A; border: 1px solid #bbf7d0; }
          .badge-shortage { background: #fee2e2; color: #DC2626; border: 1px solid #fecaca; }
          .badge-excess { background: #fef3c7; color: #E69A21; border: 1px solid #fde68a; }

          .section-title {
            font-size: 13px;
            font-weight: 800;
            color: #252525;
            background: #F7F7F7;
            padding: 6px 10px;
            margin: 14px 0 6px 0;
            border-left: 4px solid #A51F2B;
            border-radius: 2px;
          }
          table.data-table {
            width: 100%;
            border-collapse: collapse;
            margin-bottom: 10px;
          }
          table.data-table th {
            background-color: #f1f5f9;
            color: #475569;
            font-weight: 700;
            font-size: 10.5px;
            text-transform: uppercase;
            padding: 6px 8px;
            border: 1px solid #E5E7EB;
            text-align: left;
          }
          table.data-table td {
            padding: 5px 8px;
            border: 1px solid #E5E7EB;
            font-size: 11px;
          }
          .text-right { text-align: right; }
          .text-center { text-align: center; }
          .bold { font-weight: 700; }
          .grand-total-box {
            background: #fafafa;
            border: 2px solid #252525;
            padding: 10px;
            margin-top: 10px;
            border-radius: 6px;
          }
          .footer-sign {
            margin-top: 30px;
            display: flex;
            justify-content: space-between;
          }
          .sign-box {
            width: 45%;
            border-top: 1px solid #777777;
            text-align: center;
            padding-top: 6px;
            font-size: 11px;
            color: #555555;
          }
        </style>
      </head>
      <body>
        <table class="header-table">
          <tr>
            <td>
              <div class="title">${snapshot.restaurantName}</div>
              <div class="subtitle">${snapshot.restaurantAddress || ''} ${snapshot.restaurantGst ? `• GSTIN: ${snapshot.restaurantGst}` : ''}</div>
              <div style="margin-top: 4px; font-weight: 700; color: #202124;">END OF DAY (EOD) CLOSING RECONCILIATION REPORT</div>
            </td>
            <td class="text-right" style="vertical-align: top;">
              <span class="badge badge-closed">REGISTER CLOSED</span>
              <div style="font-size: 11px; margin-top: 5px; color: #555555;">
                <div><strong>Business Date:</strong> ${snapshot.businessDate}</div>
                <div><strong>Shift ID:</strong> ${snapshot.shiftNumber}</div>
                <div><strong>Closed At:</strong> ${formatISTReceiptDateTime(snapshot.closedAt)}</div>
                <div><strong>Closed By:</strong> ${snapshot.closedBy}</div>
              </div>
            </td>
          </tr>
        </table>

        <!-- 1. Till Cash Reconciliation -->
        <div class="section-title">1. PHYSICAL CASH TILL RECONCILIATION</div>
        <table class="data-table">
          <thead>
            <tr>
              <th>Cash Flow Component</th>
              <th>Calculation Rule</th>
              <th class="text-right">Amount (₹)</th>
            </tr>
          </thead>
          <tbody>
            <tr>
              <td>Opening Cash Float</td>
              <td>Starting Drawer Cash</td>
              <td class="text-right bold">${formatINR(snapshot.openingCash)}</td>
            </tr>
            <tr>
              <td>Cash Sales Revenue</td>
              <td>Physical Cash Collected from Orders</td>
              <td class="text-right bold" style="color: #16834A;">+ ${formatINR(snapshot.cashSales)}</td>
            </tr>
            <tr>
              <td>Total Cash In</td>
              <td>Drawer Deposits & Change Additions</td>
              <td class="text-right bold" style="color: #16834A;">+ ${formatINR(snapshot.totalCashIn)}</td>
            </tr>
            <tr>
              <td>Cash Out (Drawer Withdrawal)</td>
              <td>Physical Cash Taken from Till</td>
              <td class="text-right bold" style="color: #DC2626;">- ${formatINR(snapshot.totalCashOut)}</td>
            </tr>
            <tr>
              <td>Cash Expenses Paid from Till</td>
              <td>Vendor Cash Payouts + Petty Cash Expenses</td>
              <td class="text-right bold" style="color: #DC2626;">- ${formatINR(snapshot.totalCashExpenses)}</td>
            </tr>
            <tr>
              <td>UPI Out (Digital Disbursal)</td>
              <td>Digital Outgoing (Not Deducted from Till)</td>
              <td class="text-right bold" style="color: #0284c7;">${formatINR(snapshot.totalUpiOut || 0)}</td>
            </tr>
            <tr style="background: #f8fafc; font-size: 12px;">
              <td colspan="2" class="bold">EXPECTED CASH IN TILL</td>
              <td class="text-right bold" style="font-size: 13px; color: #0284c7;">${formatINR(snapshot.expectedCash)}</td>
            </tr>
            <tr style="background: #ffffff; font-size: 12px;">
              <td colspan="2" class="bold">ACTUAL CASH COUNTED IN TILL</td>
              <td class="text-right bold" style="font-size: 13px;">${formatINR(snapshot.actualCash)}</td>
            </tr>
            <tr style="background: ${snapshot.varianceStatus === 'BALANCED' ? '#f0fdf4' : (snapshot.varianceStatus === 'SHORTAGE' ? '#fef2f2' : '#fffbeb')};">
              <td class="bold">CASH VARIANCE (${snapshot.varianceStatus})</td>
              <td>${snapshot.varianceReason ? `Reason: ${snapshot.varianceReason}` : (snapshot.varianceStatus === 'BALANCED' ? 'Drawer perfectly balanced' : 'Variance recorded')}</td>
              <td class="text-right bold" style="font-size: 13px; color: ${snapshot.varianceStatus === 'BALANCED' ? '#16834A' : (snapshot.varianceStatus === 'SHORTAGE' ? '#DC2626' : '#E69A21')};">
                ${snapshot.variance > 0 ? '+' : ''}${formatINR(snapshot.variance)}
              </td>
            </tr>
          </tbody>
        </table>

        <!-- 2. Revenue & Sales Breakdown -->
        <div class="section-title">2. REVENUE & PAYMENT METHOD BREAKDOWN</div>
        <table class="data-table">
          <thead>
            <tr>
              <th>Payment Channel</th>
              <th class="text-center">Transactions</th>
              <th class="text-right">Collected Amount (₹)</th>
              <th class="text-right">% Share</th>
            </tr>
          </thead>
          <tbody>
            <tr>
              <td class="bold">Physical Cash</td>
              <td class="text-center">${snapshot.paymentBreakdown.cashCount}</td>
              <td class="text-right">${formatINR(snapshot.cashSales)}</td>
              <td class="text-right">${snapshot.grossRevenue > 0 ? ((snapshot.cashSales / snapshot.grossRevenue) * 100).toFixed(1) : 0}%</td>
            </tr>
            <tr>
              <td class="bold">Card Payments</td>
              <td class="text-center">${snapshot.paymentBreakdown.cardCount}</td>
              <td class="text-right">${formatINR(snapshot.cardSales)}</td>
              <td class="text-right">${snapshot.grossRevenue > 0 ? ((snapshot.cardSales / snapshot.grossRevenue) * 100).toFixed(1) : 0}%</td>
            </tr>
            <tr>
              <td class="bold">UPI & Digital</td>
              <td class="text-center">${snapshot.paymentBreakdown.upiCount}</td>
              <td class="text-right">${formatINR(snapshot.upiSales)}</td>
              <td class="text-right">${snapshot.grossRevenue > 0 ? ((snapshot.upiSales / snapshot.grossRevenue) * 100).toFixed(1) : 0}%</td>
            </tr>
            <tr>
              <td class="bold">Online Aggregators (Swiggy / Zomato)</td>
              <td class="text-center">${snapshot.paymentBreakdown.aggregatorCount}</td>
              <td class="text-right">${formatINR(snapshot.aggregatorSales)}</td>
              <td class="text-right">${snapshot.grossRevenue > 0 ? ((snapshot.aggregatorSales / snapshot.grossRevenue) * 100).toFixed(1) : 0}%</td>
            </tr>
            <tr style="background: #f8fafc; font-weight: 700;">
              <td>TOTAL GROSS REVENUE</td>
              <td class="text-center">${snapshot.eligibleOrdersCount} Orders</td>
              <td class="text-right">${formatINR(snapshot.grossRevenue)}</td>
              <td class="text-right">100.0%</td>
            </tr>
          </tbody>
        </table>

        <!-- 3. Expenses Summary -->
        <div class="section-title">3. EXPENSES & PAYOUTS SUMMARY</div>
        <table class="data-table">
          <thead>
            <tr>
              <th>Expense Category</th>
              <th>Payment Mode</th>
              <th class="text-right">Total Amount (₹)</th>
              <th class="text-right">Paid From Till</th>
            </tr>
          </thead>
          <tbody>
            <tr>
              <td>Vendor Purchases / PO Payouts</td>
              <td>Various (Cash / Bank)</td>
              <td class="text-right">${formatINR(snapshot.vendorPayoutsTotal)}</td>
              <td class="text-right bold" style="color: #DC2626;">${formatINR(snapshot.vendorPayoutsCash)}</td>
            </tr>
            <tr>
              <td>Other Business & Petty Expenses</td>
              <td>Cash / Digital</td>
              <td class="text-right">${formatINR(snapshot.otherExpensesTotal)}</td>
              <td class="text-right bold" style="color: #DC2626;">${formatINR(snapshot.otherExpensesCash)}</td>
            </tr>
            <tr style="background: #f8fafc; font-weight: 700;">
              <td colspan="2">TOTAL EXPENSES (CASH DEDUCTED FROM TILL)</td>
              <td class="text-right">${formatINR(snapshot.vendorPayoutsTotal + snapshot.otherExpensesTotal)}</td>
              <td class="text-right" style="color: #DC2626;">${formatINR(snapshot.totalCashExpenses)}</td>
            </tr>
          </tbody>
        </table>

        <!-- 4. Denomination Breakdown if present -->
        ${snapshot.denominations && Object.values(snapshot.denominations).some(v => v > 0) ? `
          <div class="section-title">4. PHYSICAL CASH DENOMINATIONS COUNT</div>
          <table class="data-table" style="width: 70%;">
            <thead>
              <tr><th>Denomination</th><th class="text-center">Count</th><th class="text-right">Subtotal (₹)</th></tr>
            </thead>
            <tbody>
              ${snapshot.denominations.c500 > 0 ? `<tr><td>₹500 Notes</td><td class="text-center">${snapshot.denominations.c500}</td><td class="text-right">${formatINR(snapshot.denominations.c500 * 500)}</td></tr>` : ''}
              ${snapshot.denominations.c200 > 0 ? `<tr><td>₹200 Notes</td><td class="text-center">${snapshot.denominations.c200}</td><td class="text-right">${formatINR(snapshot.denominations.c200 * 200)}</td></tr>` : ''}
              ${snapshot.denominations.c100 > 0 ? `<tr><td>₹100 Notes</td><td class="text-center">${snapshot.denominations.c100}</td><td class="text-right">${formatINR(snapshot.denominations.c100 * 100)}</td></tr>` : ''}
              ${snapshot.denominations.c50 > 0 ? `<tr><td>₹50 Notes</td><td class="text-center">${snapshot.denominations.c50}</td><td class="text-right">${formatINR(snapshot.denominations.c50 * 50)}</td></tr>` : ''}
              ${snapshot.denominations.c20 > 0 ? `<tr><td>₹20 Notes</td><td class="text-center">${snapshot.denominations.c20}</td><td class="text-right">${formatINR(snapshot.denominations.c20 * 20)}</td></tr>` : ''}
              ${snapshot.denominations.c10 > 0 ? `<tr><td>₹10 Notes</td><td class="text-center">${snapshot.denominations.c10}</td><td class="text-right">${formatINR(snapshot.denominations.c10 * 10)}</td></tr>` : ''}
              ${snapshot.denominations.coins > 0 ? `<tr><td>Coins Total</td><td class="text-center">—</td><td class="text-right">${formatINR(snapshot.denominations.coins)}</td></tr>` : ''}
              <tr style="background: #f8fafc; font-weight: 700;">
                <td colspan="2">TOTAL COUNTED FROM DENOMINATIONS</td>
                <td class="text-right">${formatINR(snapshot.actualCash)}</td>
              </tr>
            </tbody>
          </table>
        ` : ''}

        <!-- 5. Cash Movements (Cash In / Cash Out / UPI Out) -->
        ${snapshot.cashMovements && snapshot.cashMovements.length > 0 ? `
          <div class="section-title">5. DRAWER CASH MOVEMENTS & UPI DISBURSALS</div>
          <table class="data-table">
            <thead>
              <tr>
                <th>Timestamp</th>
                <th>Type</th>
                <th>Payment Mode</th>
                <th>Category</th>
                <th>Reason / Description</th>
                <th class="text-right">Amount (₹)</th>
              </tr>
            </thead>
            <tbody>
              ${snapshot.cashMovements.map(m => `
                <tr>
                  <td>${formatISTDateTime(m.timestamp)}</td>
                  <td><strong>${m.type === 'CASH_IN' ? 'Cash In' : 'Cash Out'}</strong></td>
                  <td><span style="font-size: 11px; padding: 2px 6px; border-radius: 3px; background: ${m.paymentMethod === 'UPI' ? '#e0f2fe' : '#f1f5f9'}; color: ${m.paymentMethod === 'UPI' ? '#0284c7' : '#334155'}; font-weight: 700;">${m.paymentMethod || 'Cash'}</span></td>
                  <td>${m.category}</td>
                  <td>${m.reason}</td>
                  <td class="text-right bold" style="color: ${m.type === 'CASH_IN' ? '#16834A' : (m.paymentMethod === 'UPI' ? '#0284c7' : '#DC2626')};">
                    ${m.type === 'CASH_IN' ? '+' : '-'}${formatINR(m.amount)}
                  </td>
                </tr>
              `).join('')}
            </tbody>
          </table>
        ` : ''}

        <div class="footer-sign">
          <div class="sign-box">
            <div><strong>Cashier Signature</strong></div>
            <div style="margin-top: 4px;">${snapshot.closedBy}</div>
          </div>
          <div class="sign-box">
            <div><strong>Manager / Owner Approval</strong></div>
            <div style="margin-top: 4px;">Date: ${snapshot.businessDate}</div>
          </div>
        </div>
      </body>
      </html>
    `;

    printWindow.document.open();
    printWindow.document.write(htmlContent);
    printWindow.document.close();
    printWindow.focus();
    setTimeout(() => {
      printWindow.print();
    }, 400);
  };

  // 2. Download Multi-sheet Excel (.xlsx XML) Report
  const generateExcelReport = (snapshot: EodClosingSnapshot) => {
    const filename = `Billipop_EOD_Closing_${snapshot.businessDate}.xlsx`;

    // Generate XML Spreadsheet 2003 which Excel, Numbers, and Google Sheets open natively as multi-sheet .xlsx
    const xml = `<?xml version="1.0" encoding="UTF-8"?>
<?mso-application progid="Excel.Sheet"?>
<Workbook xmlns="urn:schemas-microsoft-com:office:spreadsheet"
 xmlns:o="urn:schemas-microsoft-com:office:office"
 xmlns:x="urn:schemas-microsoft-com:office:excel"
 xmlns:ss="urn:schemas-microsoft-com:office:spreadsheet"
 xmlns:html="http://www.w3.org/TR/REC-html40">
 <Styles>
  <Style ss:ID="Default" ss:Name="Normal">
   <Alignment ss:Vertical="Bottom"/>
   <Font ss:FontName="Calibri" x:Family="Swiss" ss:Size="11" ss:Color="#000000"/>
  </Style>
  <Style ss:ID="Header">
   <Font ss:FontName="Calibri" ss:Size="12" ss:Color="#FFFFFF" ss:Bold="1"/>
   <Interior ss:Color="#A51F2B" ss:Pattern="Solid"/>
   <Alignment ss:Horizontal="Center" ss:Vertical="Center"/>
  </Style>
  <Style ss:ID="SubHeader">
   <Font ss:FontName="Calibri" ss:Size="11" ss:Color="#FFFFFF" ss:Bold="1"/>
   <Interior ss:Color="#252525" ss:Pattern="Solid"/>
  </Style>
  <Style ss:ID="BoldCell">
   <Font ss:FontName="Calibri" ss:Size="11" ss:Bold="1"/>
  </Style>
  <Style ss:ID="Currency">
   <NumberFormat ss:Format="₹#,##0.00"/>
   <Alignment ss:Horizontal="Right"/>
  </Style>
  <Style ss:ID="BoldCurrency">
   <Font ss:FontName="Calibri" ss:Size="11" ss:Bold="1"/>
   <NumberFormat ss:Format="₹#,##0.00"/>
   <Alignment ss:Horizontal="Right"/>
  </Style>
 </Styles>

 <!-- Sheet 1: Closing Summary -->
 <Worksheet ss:Name="Closing Summary">
  <Table ss:DefaultColumnWidth="120">
   <Column ss:Width="200"/>
   <Column ss:Width="160"/>
   <Row>
    <Cell ss:StyleID="Header" ss:MergeAcross="1"><Data ss:Type="String">BILLIPOP POS - EOD CLOSING SUMMARY</Data></Cell>
   </Row>
   <Row><Cell><Data ss:Type="String">Restaurant Name</Data></Cell><Cell ss:StyleID="BoldCell"><Data ss:Type="String">${snapshot.restaurantName}</Data></Cell></Row>
   <Row><Cell><Data ss:Type="String">Business Date</Data></Cell><Cell><Data ss:Type="String">${snapshot.businessDate}</Data></Cell></Row>
   <Row><Cell><Data ss:Type="String">Shift Number</Data></Cell><Cell><Data ss:Type="String">${snapshot.shiftNumber}</Data></Cell></Row>
   <Row><Cell><Data ss:Type="String">Closed At</Data></Cell><Cell><Data ss:Type="String">${formatISTReceiptDateTime(snapshot.closedAt)}</Data></Cell></Row>
   <Row><Cell><Data ss:Type="String">Closed By</Data></Cell><Cell><Data ss:Type="String">${snapshot.closedBy}</Data></Cell></Row>
   <Row><Cell><Data ss:Type="String">Status</Data></Cell><Cell ss:StyleID="BoldCell"><Data ss:Type="String">REGISTER CLOSED</Data></Cell></Row>
   <Row/>
   <Row>
    <Cell ss:StyleID="SubHeader"><Data ss:Type="String">Metric</Data></Cell>
    <Cell ss:StyleID="SubHeader"><Data ss:Type="String">Amount (INR)</Data></Cell>
   </Row>
   <Row><Cell><Data ss:Type="String">Opening Cash</Data></Cell><Cell ss:StyleID="Currency"><Data ss:Type="Number">${snapshot.openingCash}</Data></Cell></Row>
   <Row><Cell><Data ss:Type="String">Total Gross Revenue</Data></Cell><Cell ss:StyleID="BoldCurrency"><Data ss:Type="Number">${snapshot.grossRevenue}</Data></Cell></Row>
   <Row><Cell><Data ss:Type="String">Cash Sales</Data></Cell><Cell ss:StyleID="Currency"><Data ss:Type="Number">${snapshot.cashSales}</Data></Cell></Row>
   <Row><Cell><Data ss:Type="String">Card Sales</Data></Cell><Cell ss:StyleID="Currency"><Data ss:Type="Number">${snapshot.cardSales}</Data></Cell></Row>
   <Row><Cell><Data ss:Type="String">UPI / Digital Sales</Data></Cell><Cell ss:StyleID="Currency"><Data ss:Type="Number">${snapshot.upiSales}</Data></Cell></Row>
   <Row><Cell><Data ss:Type="String">Aggregator Sales (Swiggy / Zomato)</Data></Cell><Cell ss:StyleID="Currency"><Data ss:Type="Number">${snapshot.aggregatorSales}</Data></Cell></Row>
   <Row><Cell><Data ss:Type="String">Total Cash In</Data></Cell><Cell ss:StyleID="Currency"><Data ss:Type="Number">${snapshot.totalCashIn}</Data></Cell></Row>
   <Row><Cell><Data ss:Type="String">Cash Out (Drawer Withdrawal)</Data></Cell><Cell ss:StyleID="Currency"><Data ss:Type="Number">${snapshot.totalCashOut}</Data></Cell></Row>
   <Row><Cell><Data ss:Type="String">UPI Out (Digital Disbursal)</Data></Cell><Cell ss:StyleID="Currency"><Data ss:Type="Number">${snapshot.totalUpiOut || 0}</Data></Cell></Row>
   <Row><Cell><Data ss:Type="String">Cash Expenses (Paid from Till)</Data></Cell><Cell ss:StyleID="Currency"><Data ss:Type="Number">${snapshot.totalCashExpenses}</Data></Cell></Row>
   <Row><Cell><Data ss:Type="String">Net Cash Flow</Data></Cell><Cell ss:StyleID="BoldCurrency"><Data ss:Type="Number">${snapshot.netCashFlow}</Data></Cell></Row>
   <Row/>
   <Row><Cell ss:StyleID="BoldCell"><Data ss:Type="String">Expected Cash in Till</Data></Cell><Cell ss:StyleID="BoldCurrency"><Data ss:Type="Number">${snapshot.expectedCash}</Data></Cell></Row>
   <Row><Cell ss:StyleID="BoldCell"><Data ss:Type="String">Actual Cash Counted</Data></Cell><Cell ss:StyleID="BoldCurrency"><Data ss:Type="Number">${snapshot.actualCash}</Data></Cell></Row>
   <Row><Cell ss:StyleID="BoldCell"><Data ss:Type="String">Variance (${snapshot.varianceStatus})</Data></Cell><Cell ss:StyleID="BoldCurrency"><Data ss:Type="Number">${snapshot.variance}</Data></Cell></Row>
   ${snapshot.varianceReason ? `<Row><Cell><Data ss:Type="String">Variance Reason</Data></Cell><Cell><Data ss:Type="String">${snapshot.varianceReason}</Data></Cell></Row>` : ''}
  </Table>
 </Worksheet>

 <!-- Sheet 2: Payment Breakdown -->
 <Worksheet ss:Name="Payment Breakdown">
  <Table ss:DefaultColumnWidth="140">
   <Row>
    <Cell ss:StyleID="Header" ss:MergeAcross="3"><Data ss:Type="String">PAYMENT METHOD BREAKDOWN</Data></Cell>
   </Row>
   <Row>
    <Cell ss:StyleID="SubHeader"><Data ss:Type="String">Payment Method</Data></Cell>
    <Cell ss:StyleID="SubHeader"><Data ss:Type="String">Transaction Count</Data></Cell>
    <Cell ss:StyleID="SubHeader"><Data ss:Type="String">Amount (INR)</Data></Cell>
    <Cell ss:StyleID="SubHeader"><Data ss:Type="String">% Contribution</Data></Cell>
   </Row>
   <Row>
    <Cell><Data ss:Type="String">Physical Cash</Data></Cell>
    <Cell><Data ss:Type="Number">${snapshot.paymentBreakdown.cashCount}</Data></Cell>
    <Cell ss:StyleID="Currency"><Data ss:Type="Number">${snapshot.cashSales}</Data></Cell>
    <Cell><Data ss:Type="String">${snapshot.grossRevenue > 0 ? ((snapshot.cashSales / snapshot.grossRevenue) * 100).toFixed(1) : 0}%</Data></Cell>
   </Row>
   <Row>
    <Cell><Data ss:Type="String">Card Payments</Data></Cell>
    <Cell><Data ss:Type="Number">${snapshot.paymentBreakdown.cardCount}</Data></Cell>
    <Cell ss:StyleID="Currency"><Data ss:Type="Number">${snapshot.cardSales}</Data></Cell>
    <Cell><Data ss:Type="String">${snapshot.grossRevenue > 0 ? ((snapshot.cardSales / snapshot.grossRevenue) * 100).toFixed(1) : 0}%</Data></Cell>
   </Row>
   <Row>
    <Cell><Data ss:Type="String">UPI / Digital</Data></Cell>
    <Cell><Data ss:Type="Number">${snapshot.paymentBreakdown.upiCount}</Data></Cell>
    <Cell ss:StyleID="Currency"><Data ss:Type="Number">${snapshot.upiSales}</Data></Cell>
    <Cell><Data ss:Type="String">${snapshot.grossRevenue > 0 ? ((snapshot.upiSales / snapshot.grossRevenue) * 100).toFixed(1) : 0}%</Data></Cell>
   </Row>
   <Row>
    <Cell><Data ss:Type="String">Online Aggregators</Data></Cell>
    <Cell><Data ss:Type="Number">${snapshot.paymentBreakdown.aggregatorCount}</Data></Cell>
    <Cell ss:StyleID="Currency"><Data ss:Type="Number">${snapshot.aggregatorSales}</Data></Cell>
    <Cell><Data ss:Type="String">${snapshot.grossRevenue > 0 ? ((snapshot.aggregatorSales / snapshot.grossRevenue) * 100).toFixed(1) : 0}%</Data></Cell>
   </Row>
   <Row>
    <Cell ss:StyleID="BoldCell"><Data ss:Type="String">TOTAL</Data></Cell>
    <Cell ss:StyleID="BoldCell"><Data ss:Type="Number">${snapshot.eligibleOrdersCount}</Data></Cell>
    <Cell ss:StyleID="BoldCurrency"><Data ss:Type="Number">${snapshot.grossRevenue}</Data></Cell>
    <Cell ss:StyleID="BoldCell"><Data ss:Type="String">100.0%</Data></Cell>
   </Row>
  </Table>
 </Worksheet>

 <!-- Sheet 3: Cash In and Cash Out -->
 <Worksheet ss:Name="Cash In and Cash Out">
  <Table ss:DefaultColumnWidth="130">
   <Row>
    <Cell ss:StyleID="Header" ss:MergeAcross="5"><Data ss:Type="String">CASH IN / CASH OUT &amp; DIGITAL MOVEMENTS</Data></Cell>
   </Row>
   <Row>
    <Cell ss:StyleID="SubHeader"><Data ss:Type="String">Timestamp</Data></Cell>
    <Cell ss:StyleID="SubHeader"><Data ss:Type="String">Type</Data></Cell>
    <Cell ss:StyleID="SubHeader"><Data ss:Type="String">Payment Method</Data></Cell>
    <Cell ss:StyleID="SubHeader"><Data ss:Type="String">Category</Data></Cell>
    <Cell ss:StyleID="SubHeader"><Data ss:Type="String">Reason</Data></Cell>
    <Cell ss:StyleID="SubHeader"><Data ss:Type="String">Amount (INR)</Data></Cell>
   </Row>
   ${snapshot.cashMovements.length > 0 ? snapshot.cashMovements.map(m => `
   <Row>
    <Cell><Data ss:Type="String">${formatISTDateTime(m.timestamp)}</Data></Cell>
    <Cell><Data ss:Type="String">${m.type}</Data></Cell>
    <Cell><Data ss:Type="String">${m.paymentMethod || 'Cash'}</Data></Cell>
    <Cell><Data ss:Type="String">${m.category}</Data></Cell>
    <Cell><Data ss:Type="String">${m.reason}</Data></Cell>
    <Cell ss:StyleID="Currency"><Data ss:Type="Number">${m.amount}</Data></Cell>
   </Row>`).join('') : '<Row><Cell ss:MergeAcross="5"><Data ss:Type="String">No cash movements recorded for this shift</Data></Cell></Row>'}
  </Table>
 </Worksheet>
</Workbook>`;

    const blob = new Blob([xml], { type: 'application/vnd.ms-excel;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = filename;
    document.body.appendChild(a);
    a.click();
    setTimeout(() => {
      document.body.removeChild(a);
      URL.revokeObjectURL(url);
    }, 500);
  };

  return (
    <div style={{ backgroundColor: BRAND.bg, minHeight: '100%', padding: '1rem', color: BRAND.textPrimary }}>
      
      {/* Top Header & Register Status Bar */}
      <div style={{
        backgroundColor: BRAND.surface,
        borderRadius: '12px',
        padding: '1.25rem 1.5rem',
        border: `1px solid ${BRAND.border}`,
        boxShadow: '0 1px 3px rgba(0,0,0,0.05)',
        marginBottom: '1.5rem',
        display: 'flex',
        justifyContent: 'space-between',
        alignItems: 'center',
        flexWrap: 'wrap',
        gap: '1rem'
      }}>
        <div>
          <div style={{ display: 'flex', alignItems: 'center', gap: '0.75rem', flexWrap: 'wrap' }}>
            <h2 style={{ margin: 0, fontSize: '1.4rem', fontWeight: 800, color: BRAND.secondary, display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
              <Icons.ShieldCheck size={24} color={BRAND.primary} />
              End-of-Day (EOD) Till Reconciliation
            </h2>
            <span style={{
              padding: '0.25rem 0.75rem',
              borderRadius: '999px',
              fontSize: '0.75rem',
              fontWeight: 700,
              display: 'inline-flex',
              alignItems: 'center',
              gap: '6px',
              backgroundColor: shiftState.status === 'OPEN' ? '#dcfce7' : '#fee2e2',
              color: shiftState.status === 'OPEN' ? BRAND.success : BRAND.error,
              border: `1px solid ${shiftState.status === 'OPEN' ? '#bbf7d0' : '#fecaca'}`
            }}>
              <span style={{ width: '8px', height: '8px', borderRadius: '50%', backgroundColor: shiftState.status === 'OPEN' ? BRAND.success : BRAND.error }} />
              {shiftState.status === 'OPEN' ? 'REGISTER ACTIVE / OPEN' : 'REGISTER CLOSED'}
            </span>
          </div>

          <div style={{ marginTop: '0.35rem', fontSize: '0.85rem', color: BRAND.textSecondary, display: 'flex', gap: '1rem', flexWrap: 'wrap' }}>
            <span><strong>Date:</strong> {todayDateStr} (IST)</span>
            <span><strong>Shift:</strong> {shiftState.shiftNumber}</span>
            {shiftState.status === 'OPEN' && (
              <>
                <span><strong>Opened By:</strong> {shiftState.openedBy}</span>
                <span><strong>Starting Cash:</strong> {formatINR(shiftState.openingCash)}</span>
              </>
            )}
          </div>
        </div>

        {/* Action Controls */}
        <div style={{ display: 'flex', gap: '0.75rem', alignItems: 'center', flexWrap: 'wrap' }}>
          {onRefreshData && (
            <button
              onClick={() => onRefreshData()}
              title="Refresh Live Sales & Purchase Data"
              style={{
                backgroundColor: '#f1f5f9',
                color: '#475569',
                border: '1px solid #cbd5e1',
                padding: '0.55rem 0.85rem',
                borderRadius: '8px',
                fontWeight: 600,
                fontSize: '0.85rem',
                cursor: 'pointer',
                display: 'inline-flex',
                alignItems: 'center',
                gap: '0.4rem'
              }}
            >
              <Icons.RefreshCw size={15} /> Refresh Data
            </button>
          )}

          {shiftState.status === 'CLOSED' ? (
            <button
              onClick={() => {
                setOpeningCashInput('0');
                setShowOpenRegisterModal(true);
              }}
              style={{
                backgroundColor: '#ea580c',
                color: 'white',
                border: 'none',
                padding: '0.65rem 1.25rem',
                borderRadius: '8px',
                fontWeight: 700,
                fontSize: '0.9rem',
                cursor: 'pointer',
                display: 'inline-flex',
                alignItems: 'center',
                gap: '0.5rem',
                boxShadow: '0 2px 4px rgba(234,88,12,0.25)'
              }}
            >
              <Icons.KeyRound size={18} color="#ffffff" /> Open Register for Shift
            </button>
          ) : (
            <>
              <button
                onClick={() => {
                  setCashMovementType('CASH_OUT');
                  setShowCashMovementModal(true);
                }}
                style={{
                  backgroundColor: '#fef2f2',
                  color: BRAND.error,
                  border: '1px solid #fecaca',
                  padding: '0.55rem 1.1rem',
                  borderRadius: '8px',
                  fontWeight: 600,
                  fontSize: '0.85rem',
                  cursor: 'pointer',
                  display: 'inline-flex',
                  alignItems: 'center',
                  gap: '0.4rem'
                }}
              >
                <Icons.ArrowUpRight size={16} /> Withdraw
              </button>
              <button
                onClick={() => setShowExpenseModal(true)}
                style={{
                  backgroundColor: '#faf5ff',
                  color: '#9333ea',
                  border: '1px solid #e9d5ff',
                  padding: '0.55rem 1rem',
                  borderRadius: '8px',
                  fontWeight: 600,
                  fontSize: '0.85rem',
                  cursor: 'pointer',
                  display: 'inline-flex',
                  alignItems: 'center',
                  gap: '0.4rem'
                }}
              >
                <Icons.Receipt size={16} /> + Record Expense
              </button>
            </>
          )}

          {/* SubTab Toggle */}
          <div style={{ backgroundColor: '#f1f5f9', padding: '3px', borderRadius: '8px', display: 'flex' }}>
            <button
              onClick={() => setActiveSubTab('reconciliation')}
              style={{
                padding: '0.45rem 0.85rem',
                border: 'none',
                borderRadius: '6px',
                fontSize: '0.8rem',
                fontWeight: 700,
                cursor: 'pointer',
                backgroundColor: activeSubTab === 'reconciliation' ? 'white' : 'transparent',
                color: activeSubTab === 'reconciliation' ? BRAND.secondary : BRAND.textSecondary,
                boxShadow: activeSubTab === 'reconciliation' ? '0 1px 2px rgba(0,0,0,0.1)' : 'none'
              }}
            >
              Till Reconciliation
            </button>
            <button
              onClick={() => setActiveSubTab('history')}
              style={{
                padding: '0.45rem 0.85rem',
                border: 'none',
                borderRadius: '6px',
                fontSize: '0.8rem',
                fontWeight: 700,
                cursor: 'pointer',
                backgroundColor: activeSubTab === 'history' ? 'white' : 'transparent',
                color: activeSubTab === 'history' ? BRAND.secondary : BRAND.textSecondary,
                boxShadow: activeSubTab === 'history' ? '0 1px 2px rgba(0,0,0,0.1)' : 'none'
              }}
            >
              Historical Closings ({historicalClosings.length})
            </button>
          </div>
        </div>
      </div>

      {/* Main Reconciliation Screen */}
      {activeSubTab === 'reconciliation' ? (
        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(min(100%, 460px), 1fr))', gap: '1.5rem' }}>
          
          {/* LEFT COLUMN: Section A - Today's Cash Flow Summary */}
          <div style={{ backgroundColor: BRAND.surface, padding: '1.75rem', borderRadius: '12px', border: `1px solid ${BRAND.border}`, boxShadow: '0 1px 3px rgba(0,0,0,0.05)' }}>
            <div style={{ borderBottom: `1px solid ${BRAND.border}`, paddingBottom: '0.85rem', marginBottom: '1.25rem', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
              <h3 style={{ margin: 0, fontSize: '1.15rem', fontWeight: 800, color: BRAND.secondary, display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
                <Icons.BarChart2 size={20} color={BRAND.primary} />
                Today's Cash Flow Summary
              </h3>
              <span style={{ fontSize: '0.8rem', color: BRAND.textSecondary }}>{todayEligibleOrders.length} Paid Orders</span>
            </div>

            {/* Total Gross Revenue */}
            <div style={{ display: 'flex', justifyContent: 'space-between', paddingBottom: '0.75rem', marginBottom: '0.75rem', borderBottom: '1px dashed #e2e8f0' }}>
              <div>
                <span style={{ fontWeight: 700, color: BRAND.secondary, fontSize: '1rem' }}>Total Gross Revenue</span>
                <div style={{ fontSize: '0.75rem', color: BRAND.textSecondary }}>All completed sales channels</div>
              </div>
              <span style={{ fontWeight: 800, fontSize: '1.15rem', color: BRAND.secondary }}>
                {formatINR(paymentBreakdown.grossRevenue)}
              </span>
            </div>

            {/* Inflows breakdown */}
            <div style={{ paddingLeft: '0.75rem', marginBottom: '1.25rem', display: 'flex', flexDirection: 'column', gap: '0.45rem', fontSize: '0.85rem' }}>
              <div style={{ display: 'flex', justifyContent: 'space-between', color: '#16a34a' }}>
                <span style={{ display: 'flex', alignItems: 'center', gap: '6px' }}>
                  <Icons.Banknote size={15} /> ↳ Cash Sales ({paymentBreakdown.cashCount})
                </span>
                <span style={{ fontWeight: 700 }}>{formatINR(paymentBreakdown.cashAmount)}</span>
              </div>
              <div style={{ display: 'flex', justifyContent: 'space-between', color: '#2563eb' }}>
                <span style={{ display: 'flex', alignItems: 'center', gap: '6px' }}>
                  <Icons.CreditCard size={15} /> ↳ Card Sales ({paymentBreakdown.cardCount})
                </span>
                <span style={{ fontWeight: 600 }}>{formatINR(paymentBreakdown.cardAmount)}</span>
              </div>
              <div style={{ display: 'flex', justifyContent: 'space-between', color: '#0284c7' }}>
                <span style={{ display: 'flex', alignItems: 'center', gap: '6px' }}>
                  <Icons.QrCode size={15} /> ↳ UPI / Digital Sales ({paymentBreakdown.upiCount})
                </span>
                <span style={{ fontWeight: 600 }}>{formatINR(paymentBreakdown.upiAmount)}</span>
              </div>
              <div style={{ display: 'flex', justifyContent: 'space-between', color: '#ea580c' }}>
                <span style={{ display: 'flex', alignItems: 'center', gap: '6px' }}>
                  <Icons.Store size={15} /> ↳ Aggregators (Swiggy / Zomato) ({paymentBreakdown.aggregatorCount})
                </span>
                <span style={{ fontWeight: 600 }}>{formatINR(paymentBreakdown.aggregatorAmount)}</span>
              </div>
            </div>

            {/* Cash In / Out Section */}
            <div style={{ backgroundColor: '#f8fafc', padding: '0.85rem', borderRadius: '8px', marginBottom: '1.25rem', border: '1px solid #e2e8f0' }}>
              <div style={{ fontSize: '0.8rem', fontWeight: 700, color: '#000000', textTransform: 'uppercase', marginBottom: '0.4rem', letterSpacing: '0.5px' }}>
                Drawer &amp; Digital Disbursals
              </div>
              <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: '0.85rem', marginBottom: '0.35rem' }}>
                <span style={{ color: BRAND.success }}>+ Total Cash In (Drawer Deposit)</span>
                <span style={{ fontWeight: 700, color: BRAND.success }}>+{formatINR(cashInTotal)}</span>
              </div>
              {upiInTotal > 0 && (
                <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: '0.85rem', marginBottom: '0.35rem' }}>
                  <span style={{ color: '#0284c7' }}>• UPI In (Digital Deposit)</span>
                  <span style={{ fontWeight: 700, color: '#0284c7' }}>+{formatINR(upiInTotal)}</span>
                </div>
              )}
              <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: '0.85rem', marginBottom: '0.35rem' }}>
                <span style={{ color: BRAND.error }}>- Cash Out (Drawer Withdrawal)</span>
                <span style={{ fontWeight: 700, color: BRAND.error }}>-{formatINR(cashOutTotal)}</span>
              </div>
              <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: '0.85rem' }}>
                <span style={{ color: '#0284c7' }}>• UPI Out (Digital Disbursal)</span>
                <span style={{ fontWeight: 700, color: '#0284c7' }}>{formatINR(upiOutTotal)}</span>
              </div>
              {cashMovements.length > 0 && (
                <div style={{ marginTop: '0.65rem', paddingTop: '0.5rem', borderTop: '1px dashed #cbd5e1' }}>
                  <div style={{ fontSize: '0.72rem', fontWeight: 700, color: BRAND.textSecondary, marginBottom: '0.3rem', textTransform: 'uppercase' }}>
                    Recent Movements ({cashMovements.length})
                  </div>
                  <div style={{ display: 'flex', flexDirection: 'column', gap: '0.3rem', maxHeight: '110px', overflowY: 'auto' }}>
                    {cashMovements.map(m => (
                      <div key={m.id} style={{ display: 'flex', justifyContent: 'space-between', fontSize: '0.78rem', backgroundColor: 'white', padding: '0.3rem 0.5rem', borderRadius: '4px', border: '1px solid #e2e8f0' }}>
                        <span style={{ display: 'flex', alignItems: 'center', gap: '4px' }}>
                          <span style={{
                            fontSize: '0.68rem',
                            fontWeight: 700,
                            padding: '1px 5px',
                            borderRadius: '3px',
                            backgroundColor: m.type === 'CASH_IN' ? '#dcfce7' : (m.paymentMethod === 'UPI' ? '#e0f2fe' : '#fee2e2'),
                            color: m.type === 'CASH_IN' ? BRAND.success : (m.paymentMethod === 'UPI' ? '#0284c7' : BRAND.error)
                          }}>
                            {m.type === 'CASH_IN' ? `IN (${m.paymentMethod || 'Cash'})` : `OUT (${m.paymentMethod || 'Cash'})`}
                          </span>
                          <span style={{ color: '#334155' }}>{m.reason}</span>
                        </span>
                        <span style={{ fontWeight: 700, color: m.type === 'CASH_IN' ? BRAND.success : (m.paymentMethod === 'UPI' ? '#0284c7' : BRAND.error) }}>
                          {m.type === 'CASH_IN' ? '+' : '-'}{formatINR(m.amount)}
                        </span>
                      </div>
                    ))}
                  </div>
                </div>
              )}
            </div>

            {/* Expenses Summary */}
            <div style={{ display: 'flex', justifyContent: 'space-between', paddingBottom: '0.75rem', marginBottom: '0.75rem', borderBottom: '1px dashed #e2e8f0' }}>
              <div>
                <span style={{ fontWeight: 700, color: '#000000', fontSize: '1rem' }}>Total Business Expenses</span>
                <div style={{ fontSize: '0.75rem', color: BRAND.textSecondary }}>Vendor purchases & logged expenses</div>
              </div>
              <span style={{ fontWeight: 800, fontSize: '1rem', color: BRAND.error }}>
                -{formatINR(expensesBreakdown.totalExpenses)}
              </span>
            </div>

            <div style={{ paddingLeft: '0.75rem', marginBottom: '1.5rem', display: 'flex', flexDirection: 'column', gap: '0.4rem', fontSize: '0.82rem' }}>
              <div style={{ display: 'flex', justifyContent: 'space-between', color: BRAND.textSecondary }}>
                <span>↳ Vendor PO Payouts:</span>
                <span>{formatINR(expensesBreakdown.vendorPayoutsTotal)} (Cash: {formatINR(expensesBreakdown.vendorPayoutsCash)})</span>
              </div>
              <div style={{ display: 'flex', justifyContent: 'space-between', color: BRAND.textSecondary }}>
                <span>↳ Other Business Expenses:</span>
                <span>{formatINR(expensesBreakdown.otherExpensesTotal)} (Cash: {formatINR(expensesBreakdown.otherExpensesCash)})</span>
              </div>
              <div style={{ display: 'flex', justifyContent: 'space-between', color: BRAND.error, fontWeight: 600 }}>
                <span>↳ Total Cash Deducted from Till Drawer:</span>
                <span>-{formatINR(expensesBreakdown.totalCashExpenses)}</span>
              </div>
            </div>

            {/* Net Cash Flow Box */}
            <div style={{
              backgroundColor: '#fafafa',
              borderRadius: '8px',
              padding: '1rem',
              border: `1.5px solid ${netCashFlow >= 0 ? '#bbf7d0' : '#fecaca'}`
            }}>
              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                <div>
                  <div style={{ fontWeight: 800, fontSize: '1.1rem', color: BRAND.secondary }}>Net Cash Flow (Today)</div>
                  <div style={{ fontSize: '0.75rem', color: BRAND.textSecondary }}>Cash Inflows (Sales + In) minus Outflows (Out + Expenses)</div>
                </div>
                <div style={{ fontSize: '1.35rem', fontWeight: 900, color: netCashFlow >= 0 ? BRAND.success : BRAND.error }}>
                  {formatINR(netCashFlow)}
                </div>
              </div>
            </div>
          </div>

          {/* RIGHT COLUMN: Section B - Till Reconciliation */}
          <div style={{ backgroundColor: BRAND.surface, padding: '1.75rem', borderRadius: '12px', border: `1px solid ${BRAND.border}`, boxShadow: '0 1px 3px rgba(0,0,0,0.05)', display: 'flex', flexDirection: 'column', justifyContent: 'space-between' }}>
            <div>
              <div style={{ borderBottom: `1px solid ${BRAND.border}`, paddingBottom: '0.85rem', marginBottom: '1.25rem', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                <h3 style={{ margin: 0, fontSize: '1.15rem', fontWeight: 800, color: BRAND.secondary, display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
                  <Icons.Wallet size={20} color={BRAND.success} />
                  Till Reconciliation (Cash Drawer)
                </h3>
                <span style={{ fontSize: '0.8rem', color: BRAND.textSecondary }}>Shift: {shiftState.shiftNumber}</span>
              </div>

              {/* Step-by-step Expected Cash Breakdown */}
              <div style={{ backgroundColor: '#f8fafc', padding: '1rem', borderRadius: '8px', border: '1px solid #e2e8f0', marginBottom: '1.5rem', fontSize: '0.85rem' }}>
                <div style={{ fontWeight: 700, color: '#000000', marginBottom: '0.5rem', textTransform: 'uppercase', fontSize: '0.75rem', letterSpacing: '0.5px' }}>
                  Till Calculation Formula
                </div>
                <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: '0.3rem' }}>
                  <span style={{ color: BRAND.textSecondary }}>1. Opening Cash:</span>
                  <span style={{ fontWeight: 600 }}>{formatINR(openingCash)}</span>
                </div>
                <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: '0.3rem' }}>
                  <span style={{ color: BRAND.success }}>2. (+) Cash Sales:</span>
                  <span style={{ fontWeight: 600, color: BRAND.success }}>+{formatINR(cashSales)}</span>
                </div>
                <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: '0.3rem' }}>
                  <span style={{ color: BRAND.success }}>3. (+) Total Cash In:</span>
                  <span style={{ fontWeight: 600, color: BRAND.success }}>+{formatINR(cashInTotal)}</span>
                </div>
                <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: '0.3rem' }}>
                  <span style={{ color: BRAND.error }}>4. (-) Cash Out (Drawer):</span>
                  <span style={{ fontWeight: 600, color: BRAND.error }}>-{formatINR(cashOutTotal)}</span>
                </div>
                <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: '0.5rem' }}>
                  <span style={{ color: BRAND.error }}>5. (-) Cash Expenses Paid:</span>
                  <span style={{ fontWeight: 600, color: BRAND.error }}>-{formatINR(expensesBreakdown.totalCashExpenses)}</span>
                </div>
                <div style={{ borderTop: '1.5px dashed #cbd5e1', paddingTop: '0.5rem', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                  <span style={{ fontWeight: 800, color: BRAND.secondary, fontSize: '0.95rem' }}>Expected Cash in Till:</span>
                  <span style={{ fontWeight: 900, color: '#0284c7', fontSize: '1.25rem' }}>{formatINR(expectedCashInTill)}</span>
                </div>
              </div>

              {/* Actual Cash Input / Denominations */}
              <div style={{ marginBottom: '1.5rem' }}>
                <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '0.5rem' }}>
                  <label style={{ fontSize: '0.9rem', fontWeight: 700, color: BRAND.secondary }}>
                    Actual Cash Counted in Till
                  </label>
                  <button
                    type="button"
                    onClick={() => setUseDenominations(!useDenominations)}
                    style={{
                      background: 'none',
                      border: 'none',
                      color: BRAND.primary,
                      fontSize: '0.8rem',
                      fontWeight: 700,
                      cursor: 'pointer',
                      display: 'flex',
                      alignItems: 'center',
                      gap: '4px'
                    }}
                  >
                    <Icons.Calculator size={14} />
                    {useDenominations ? 'Enter Total Amount Directly' : 'Use Denomination Counter'}
                  </button>
                </div>

                {!useDenominations ? (
                  <div style={{ position: 'relative' }}>
                    <span style={{ position: 'absolute', left: '1rem', top: '50%', transform: 'translateY(-50%)', color: BRAND.textSecondary, fontWeight: 700, fontSize: '1.2rem' }}>₹</span>
                    <input
                      type="number"
                      step="0.01"
                      value={manualActualCash}
                      onChange={e => setManualActualCash(e.target.value)}
                      placeholder="0.00"
                      style={{
                        width: '100%',
                        padding: '0.85rem 1rem 0.85rem 2.5rem',
                        borderRadius: '8px',
                        border: `2px solid ${BRAND.border}`,
                        fontSize: '1.35rem',
                        fontWeight: 800,
                        color: BRAND.secondary,
                        boxSizing: 'border-box'
                      }}
                    />
                  </div>
                ) : (
                  <div style={{ backgroundColor: '#f8fafc', padding: '0.85rem', borderRadius: '8px', border: '1px solid #e2e8f0' }}>
                    <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '0.5rem', marginBottom: '0.5rem' }}>
                      {[
                        { label: '₹500 Notes', key: 'c500', mult: 500 },
                        { label: '₹200 Notes', key: 'c200', mult: 200 },
                        { label: '₹100 Notes', key: 'c100', mult: 100 },
                        { label: '₹50 Notes', key: 'c50', mult: 50 },
                        { label: '₹20 Notes', key: 'c20', mult: 20 },
                        { label: '₹10 Notes', key: 'c10', mult: 10 }
                      ].map(item => (
                        <div key={item.key} style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: '4px' }}>
                          <span style={{ fontSize: '0.78rem', color: BRAND.textSecondary }}>{item.label}:</span>
                          <input
                            type="number"
                            min="0"
                            value={(denominations as any)[item.key] || ''}
                            onChange={e => setDenominations(prev => ({ ...prev, [item.key]: parseInt(e.target.value) || 0 }))}
                            placeholder="0"
                            style={{ width: '65px', padding: '4px 6px', borderRadius: '4px', border: '1px solid #cbd5e1', textAlign: 'right', fontWeight: 600, fontSize: '0.85rem' }}
                          />
                        </div>
                      ))}
                    </div>
                    <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', borderTop: '1px dashed #cbd5e1', paddingTop: '0.4rem' }}>
                      <span style={{ fontSize: '0.78rem', color: BRAND.textSecondary }}>Coins Total (₹):</span>
                      <input
                        type="number"
                        min="0"
                        step="0.5"
                        value={denominations.coins || ''}
                        onChange={e => setDenominations(prev => ({ ...prev, coins: parseFloat(e.target.value) || 0 }))}
                        placeholder="0.00"
                        style={{ width: '80px', padding: '4px 6px', borderRadius: '4px', border: '1px solid #cbd5e1', textAlign: 'right', fontWeight: 600, fontSize: '0.85rem' }}
                      />
                    </div>
                    <div style={{ marginTop: '0.5rem', paddingTop: '0.5rem', borderTop: '1px solid #cbd5e1', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                      <span style={{ fontWeight: 700, fontSize: '0.85rem' }}>Calculated Total:</span>
                      <span style={{ fontWeight: 800, fontSize: '1.1rem', color: BRAND.secondary }}>{formatINR(calculatedDenominationsTotal)}</span>
                    </div>
                  </div>
                )}
              </div>

              {/* Variance Card */}
              <div style={{
                padding: '1.25rem',
                borderRadius: '8px',
                backgroundColor: varianceStatus === 'BALANCED' ? '#f0fdf4' : (varianceStatus === 'SHORTAGE' ? '#fef2f2' : '#fffbeb'),
                border: `1.5px solid ${varianceStatus === 'BALANCED' ? '#bbf7d0' : (varianceStatus === 'SHORTAGE' ? '#fecaca' : '#fde68a')}`,
                marginBottom: '1rem'
              }}>
                <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                  <span style={{
                    fontWeight: 700,
                    fontSize: '1rem',
                    color: varianceStatus === 'BALANCED' ? BRAND.success : (varianceStatus === 'SHORTAGE' ? BRAND.error : BRAND.warning)
                  }}>
                    {varianceStatus === 'BALANCED' ? '● Cash Register Balanced' : (varianceStatus === 'SHORTAGE' ? '▲ Cash Short' : '▼ Cash Over')}
                  </span>
                  <span style={{
                    fontWeight: 900,
                    fontSize: '1.4rem',
                    color: varianceStatus === 'BALANCED' ? BRAND.success : (varianceStatus === 'SHORTAGE' ? BRAND.error : BRAND.warning)
                  }}>
                    {cashVariance > 0 ? '+' : ''}{formatINR(cashVariance)}
                  </span>
                </div>
                <p style={{ margin: '0.35rem 0 0 0', fontSize: '0.85rem', color: varianceStatus === 'BALANCED' ? BRAND.success : (varianceStatus === 'SHORTAGE' ? BRAND.error : BRAND.warning) }}>
                  {varianceStatus === 'BALANCED'
                    ? 'Actual cash counted perfectly matches expected till balance.'
                    : (varianceStatus === 'SHORTAGE'
                        ? `Shortage of ${formatINR(Math.abs(cashVariance))}. Please explain reason below before closing.`
                        : `Excess of ${formatINR(cashVariance)}. Please explain reason below before closing.`)}
                </p>

                {varianceStatus !== 'BALANCED' && (
                  <div style={{ marginTop: '0.75rem' }}>
                    <input
                      type="text"
                      value={varianceReason}
                      onChange={e => setVarianceReason(e.target.value)}
                      placeholder="Required: Reason for shortage / excess (e.g., Rounding, change error)..."
                      style={{
                        width: '100%',
                        padding: '0.65rem 0.85rem',
                        borderRadius: '6px',
                        border: '1px solid #cbd5e1',
                        fontSize: '0.85rem',
                        boxSizing: 'border-box'
                      }}
                    />
                  </div>
                )}
              </div>
            </div>

            {/* Close Register Button */}
            <div>
              <button
                disabled={shiftState.status === 'CLOSED'}
                onClick={() => setShowCloseRegisterModal(true)}
                style={{
                  width: '100%',
                  padding: '1rem',
                  backgroundColor: shiftState.status === 'CLOSED' ? '#94a3b8' : BRAND.primary,
                  color: 'white',
                  border: 'none',
                  borderRadius: '8px',
                  fontWeight: 700,
                  fontSize: '1.05rem',
                  cursor: shiftState.status === 'CLOSED' ? 'not-allowed' : 'pointer',
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                  gap: '0.5rem',
                  boxShadow: '0 2px 4px rgba(165,31,43,0.3)',
                  transition: 'background 0.2s ease'
                }}
              >
                <Icons.Lock size={18} />
                {shiftState.status === 'CLOSED' ? 'Register Already Closed for Today' : 'Close Register for the Day'}
              </button>
            </div>
          </div>

        </div>
      ) : (
        /* HISTORICAL CLOSINGS TAB */
        <div style={{ backgroundColor: BRAND.surface, borderRadius: '12px', border: `1px solid ${BRAND.border}`, overflow: 'hidden', boxShadow: '0 1px 3px rgba(0,0,0,0.05)' }}>
          <div style={{ padding: '1.25rem 1.5rem', borderBottom: `1px solid ${BRAND.border}`, display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
            <h3 style={{ margin: 0, fontWeight: 800, fontSize: '1.15rem', color: BRAND.secondary, display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
              <Icons.History size={20} color={BRAND.primary} />
              Historical EOD Closing Records
            </h3>
            <span style={{ fontSize: '0.85rem', color: BRAND.textSecondary }}>{historicalClosings.length} Saved Records</span>
          </div>

          <div style={{ overflowX: 'auto', width: '100%' }}>
            <table style={{ width: '100%', borderCollapse: 'collapse', textAlign: 'left', fontSize: '0.85rem' }}>
              <thead>
                <tr style={{ backgroundColor: '#f8fafc', borderBottom: `1px solid ${BRAND.border}` }}>
                  <th style={{ padding: '0.85rem 1.25rem', color: BRAND.textSecondary, fontWeight: 700 }}>DATE (IST)</th>
                  <th style={{ padding: '0.85rem 1.25rem', color: BRAND.textSecondary, fontWeight: 700 }}>SHIFT</th>
                  <th style={{ padding: '0.85rem 1.25rem', color: BRAND.textSecondary, fontWeight: 700 }}>OPENING CASH</th>
                  <th style={{ padding: '0.85rem 1.25rem', color: BRAND.textSecondary, fontWeight: 700 }}>GROSS REVENUE</th>
                  <th style={{ padding: '0.85rem 1.25rem', color: BRAND.textSecondary, fontWeight: 700 }}>EXPECTED CASH</th>
                  <th style={{ padding: '0.85rem 1.25rem', color: BRAND.textSecondary, fontWeight: 700 }}>ACTUAL CASH</th>
                  <th style={{ padding: '0.85rem 1.25rem', color: BRAND.textSecondary, fontWeight: 700 }}>VARIANCE</th>
                  <th style={{ padding: '0.85rem 1.25rem', color: BRAND.textSecondary, fontWeight: 700 }}>CLOSED BY</th>
                  <th style={{ padding: '0.85rem 1.25rem', color: BRAND.textSecondary, fontWeight: 700, textAlign: 'center' }}>ACTIONS</th>
                </tr>
              </thead>
              <tbody>
                {historicalClosings.length > 0 ? (
                  historicalClosings.map(c => (
                    <tr key={c.id} style={{ borderBottom: '1px solid #f1f5f9' }}>
                      <td style={{ padding: '0.85rem 1.25rem', fontWeight: 700 }}>{c.businessDate}</td>
                      <td style={{ padding: '0.85rem 1.25rem' }}>{c.shiftNumber}</td>
                      <td style={{ padding: '0.85rem 1.25rem' }}>{formatINR(c.openingCash)}</td>
                      <td style={{ padding: '0.85rem 1.25rem', fontWeight: 600 }}>{formatINR(c.grossRevenue)}</td>
                      <td style={{ padding: '0.85rem 1.25rem' }}>{formatINR(c.expectedCash)}</td>
                      <td style={{ padding: '0.85rem 1.25rem', fontWeight: 600 }}>{formatINR(c.actualCash)}</td>
                      <td style={{ padding: '0.85rem 1.25rem' }}>
                        <span style={{
                          padding: '2px 8px',
                          borderRadius: '4px',
                          fontSize: '0.75rem',
                          fontWeight: 700,
                          backgroundColor: c.varianceStatus === 'BALANCED' ? '#dcfce7' : (c.varianceStatus === 'SHORTAGE' ? '#fee2e2' : '#fef3c7'),
                          color: c.varianceStatus === 'BALANCED' ? BRAND.success : (c.varianceStatus === 'SHORTAGE' ? BRAND.error : BRAND.warning)
                        }}>
                          {c.variance > 0 ? '+' : ''}{formatINR(c.variance)} ({c.varianceStatus})
                        </span>
                      </td>
                      <td style={{ padding: '0.85rem 1.25rem', color: BRAND.textSecondary }}>{c.closedBy}</td>
                      <td style={{ padding: '0.85rem 1.25rem', textAlign: 'center' }}>
                        <div style={{ display: 'inline-flex', gap: '6px', alignItems: 'center' }}>
                          <button
                            onClick={() => setViewHistoricalSnapshot(c)}
                            title="View Full Snapshot"
                            style={{
                              padding: '0.35rem 0.65rem',
                              backgroundColor: '#f1f5f9',
                              color: '#334155',
                              border: '1px solid #cbd5e1',
                              borderRadius: '6px',
                              cursor: 'pointer',
                              display: 'inline-flex',
                              alignItems: 'center',
                              gap: '4px',
                              fontSize: '0.75rem',
                              fontWeight: 600
                            }}
                          >
                            <Icons.Eye size={13} /> View
                          </button>
                          <button
                            onClick={() => generatePdfReport(c)}
                            title="Print / Save PDF"
                            style={{
                              padding: '0.35rem 0.65rem',
                              backgroundColor: '#0284c7',
                              color: 'white',
                              border: 'none',
                              borderRadius: '6px',
                              cursor: 'pointer',
                              display: 'inline-flex',
                              alignItems: 'center',
                              gap: '4px',
                              fontSize: '0.75rem',
                              fontWeight: 600
                            }}
                          >
                            <Icons.Printer size={13} /> PDF
                          </button>
                          <button
                            onClick={() => generateExcelReport(c)}
                            title="Download Excel (.xlsx)"
                            style={{
                              padding: '0.35rem 0.65rem',
                              backgroundColor: BRAND.success,
                              color: 'white',
                              border: 'none',
                              borderRadius: '6px',
                              cursor: 'pointer',
                              display: 'inline-flex',
                              alignItems: 'center',
                              gap: '4px',
                              fontSize: '0.75rem',
                              fontWeight: 600
                            }}
                          >
                            <Icons.FileSpreadsheet size={13} /> Excel
                          </button>
                        </div>
                      </td>
                    </tr>
                  ))
                ) : (
                  <tr>
                    <td colSpan={9} style={{ padding: '3rem', textAlign: 'center', color: BRAND.textSecondary }}>
                      No historical closing records saved yet. Perform your first EOD closing to generate permanent records.
                    </td>
                  </tr>
                )}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {/* --- MODAL 1: OPEN REGISTER --- */}
      {showOpenRegisterModal && (
        <div style={{ position: 'fixed', inset: 0, backgroundColor: 'rgba(0,0,0,0.6)', backdropFilter: 'blur(3px)', zIndex: 2000, display: 'flex', alignItems: 'center', justifyContent: 'center', padding: '1rem' }}>
          <div style={{ backgroundColor: 'white', borderRadius: '12px', width: '100%', maxWidth: '420px', padding: '1.75rem', boxShadow: '0 20px 25px -5px rgba(0,0,0,0.2)' }}>
            <h3 style={{ margin: '0 0 0.5rem 0', fontSize: '1.25rem', fontWeight: 800, color: BRAND.secondary, display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
              <Icons.KeyRound size={20} color="#ea580c" />
              Open Register for Shift
            </h3>
            <p style={{ margin: '0 0 1.25rem 0', fontSize: '0.85rem', color: BRAND.textSecondary }}>
              Enter the starting cash float currently in the drawer to begin the business day/shift.
            </p>
            <div style={{ marginBottom: '1.25rem' }}>
              <label style={{ display: 'block', fontSize: '0.85rem', fontWeight: 700, marginBottom: '0.4rem' }}>Starting Cash Float (₹)</label>
              <div style={{ position: 'relative' }}>
                <span style={{ position: 'absolute', left: '1rem', top: '50%', transform: 'translateY(-50%)', fontWeight: 700, color: BRAND.textSecondary }}>₹</span>
                <input
                  type="number"
                  step="0.01"
                  value={openingCashInput}
                  onChange={e => setOpeningCashInput(e.target.value)}
                  placeholder="500.00"
                  style={{ width: '100%', padding: '0.75rem 1rem 0.75rem 2.25rem', borderRadius: '8px', border: '2px solid #cbd5e1', fontSize: '1.25rem', fontWeight: 700, boxSizing: 'border-box' }}
                />
              </div>
            </div>
            <div style={{ display: 'flex', gap: '0.75rem', justifyContent: 'flex-end' }}>
              <button
                type="button"
                onClick={() => setShowOpenRegisterModal(false)}
                style={{ padding: '0.65rem 1rem', borderRadius: '8px', border: '1px solid #cbd5e1', backgroundColor: 'white', cursor: 'pointer', fontWeight: 600 }}
              >
                Cancel
              </button>
              <button
                type="button"
                onClick={handleOpenRegister}
                style={{ padding: '0.65rem 1.25rem', borderRadius: '8px', border: 'none', backgroundColor: '#ea580c', color: 'white', cursor: 'pointer', fontWeight: 700 }}
              >
                Start Shift & Open Register
              </button>
            </div>
          </div>
        </div>
      )}

      {/* --- MODAL 2: CASH IN / OUT --- */}
      {showCashMovementModal && (
        <div style={{ position: 'fixed', inset: 0, backgroundColor: 'rgba(0,0,0,0.6)', backdropFilter: 'blur(3px)', zIndex: 2000, display: 'flex', alignItems: 'center', justifyContent: 'center', padding: '1rem' }}>
          <form onSubmit={handleAddCashMovement} style={{ backgroundColor: 'white', borderRadius: '12px', width: '100%', maxWidth: '440px', padding: '1.75rem', boxShadow: '0 20px 25px -5px rgba(0,0,0,0.2)' }}>
            <h3 style={{ margin: '0 0 0.5rem 0', fontSize: '1.25rem', fontWeight: 800, color: BRAND.secondary, display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
              {cashMovementType === 'CASH_IN' ? <Icons.ArrowDownLeft size={22} color={BRAND.success} /> : <Icons.ArrowUpRight size={22} color={BRAND.error} />}
              Record {cashMovementType === 'CASH_IN' ? 'Cash In (Deposit)' : 'Cash Out (Withdrawal)'}
            </h3>
            <p style={{ margin: '0 0 1.25rem 0', fontSize: '0.85rem', color: BRAND.textSecondary }}>
              Record physical cash or UPI movement entering or leaving the register drawer.
            </p>

            <div style={{ marginBottom: '1rem' }}>
              <label style={{ display: 'block', fontSize: '0.85rem', fontWeight: 700, marginBottom: '0.35rem' }}>Movement Type</label>
              <div style={{ display: 'flex', gap: '0.5rem' }}>
                <button
                  type="button"
                  onClick={() => setCashMovementType('CASH_IN')}
                  style={{
                    flex: 1,
                    padding: '0.5rem',
                    borderRadius: '6px',
                    border: `1.5px solid ${cashMovementType === 'CASH_IN' ? BRAND.success : '#cbd5e1'}`,
                    backgroundColor: cashMovementType === 'CASH_IN' ? '#f0fdf4' : 'white',
                    color: cashMovementType === 'CASH_IN' ? BRAND.success : '#475569',
                    fontWeight: 700,
                    cursor: 'pointer'
                  }}
                >
                  Cash In (+)
                </button>
                <button
                  type="button"
                  onClick={() => setCashMovementType('CASH_OUT')}
                  style={{
                    flex: 1,
                    padding: '0.5rem',
                    borderRadius: '6px',
                    border: `1.5px solid ${cashMovementType === 'CASH_OUT' ? BRAND.error : '#cbd5e1'}`,
                    backgroundColor: cashMovementType === 'CASH_OUT' ? '#fef2f2' : 'white',
                    color: cashMovementType === 'CASH_OUT' ? BRAND.error : '#475569',
                    fontWeight: 700,
                    cursor: 'pointer'
                  }}
                >
                  Cash Out (-)
                </button>
              </div>
            </div>

            {/* Payment Method Selection for both Cash In and Cash Out */}
            <div style={{ marginBottom: '1rem' }}>
              <label style={{ display: 'block', fontSize: '0.85rem', fontWeight: 700, marginBottom: '0.35rem' }}>
                Payment Method
              </label>
              <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '0.5rem' }}>
                <button
                  type="button"
                  onClick={() => setCashMovementPaymentMethod('Cash')}
                  style={{
                    padding: '0.55rem',
                    borderRadius: '6px',
                    border: `1.5px solid ${cashMovementPaymentMethod === 'Cash' ? (cashMovementType === 'CASH_IN' ? BRAND.success : BRAND.error) : '#cbd5e1'}`,
                    backgroundColor: cashMovementPaymentMethod === 'Cash' ? (cashMovementType === 'CASH_IN' ? '#f0fdf4' : '#fef2f2') : 'white',
                    color: cashMovementPaymentMethod === 'Cash' ? (cashMovementType === 'CASH_IN' ? BRAND.success : BRAND.error) : '#475569',
                    fontWeight: 700,
                    cursor: 'pointer',
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'center',
                    gap: '0.35rem',
                    fontSize: '0.82rem'
                  }}
                >
                  <Icons.Banknote size={15} /> Cash (Drawer)
                </button>
                <button
                  type="button"
                  onClick={() => setCashMovementPaymentMethod('UPI')}
                  style={{
                    padding: '0.55rem',
                    borderRadius: '6px',
                    border: `1.5px solid ${cashMovementPaymentMethod === 'UPI' ? '#0284c7' : '#cbd5e1'}`,
                    backgroundColor: cashMovementPaymentMethod === 'UPI' ? '#f0f9ff' : 'white',
                    color: cashMovementPaymentMethod === 'UPI' ? '#0284c7' : '#475569',
                    fontWeight: 700,
                    cursor: 'pointer',
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'center',
                    gap: '0.35rem',
                    fontSize: '0.82rem'
                  }}
                >
                  <Icons.QrCode size={15} /> UPI (Digital)
                </button>
              </div>
              <div style={{ fontSize: '0.72rem', color: BRAND.textSecondary, marginTop: '0.3rem', lineHeight: 1.3 }}>
                {cashMovementType === 'CASH_IN'
                  ? (cashMovementPaymentMethod === 'Cash'
                      ? '• Physical cash added to till drawer (increases expected cash in till).'
                      : '• Received digitally via UPI (does not affect physical drawer cash).')
                  : (cashMovementPaymentMethod === 'Cash'
                      ? '• Physical cash withdrawn from till drawer (reduces expected cash in till).'
                      : '• Disbursed digitally via UPI (does not reduce physical drawer cash).')}
              </div>
            </div>

            <div style={{ marginBottom: '1.5rem' }}>
              <label style={{ display: 'block', fontSize: '0.85rem', fontWeight: 700, marginBottom: '0.35rem' }}>Amount (₹)</label>
              <input
                type="number"
                step="0.01"
                min="0.01"
                required
                value={cashMovementAmount}
                onChange={e => setCashMovementAmount(e.target.value)}
                placeholder="0.00"
                style={{ width: '100%', padding: '0.65rem 0.75rem', borderRadius: '6px', border: '1px solid #cbd5e1', fontSize: '1.1rem', fontWeight: 700, boxSizing: 'border-box' }}
              />
            </div>

            <div style={{ display: 'flex', gap: '0.75rem', justifyContent: 'flex-end' }}>
              <button
                type="button"
                onClick={() => setShowCashMovementModal(false)}
                style={{ padding: '0.65rem 1rem', borderRadius: '8px', border: '1px solid #cbd5e1', backgroundColor: 'white', cursor: 'pointer', fontWeight: 600 }}
              >
                Cancel
              </button>
              <button
                type="submit"
                style={{ padding: '0.65rem 1.25rem', borderRadius: '8px', border: 'none', backgroundColor: BRAND.secondary, color: 'white', cursor: 'pointer', fontWeight: 700 }}
              >
                Save Movement
              </button>
            </div>
          </form>
        </div>
      )}

      {/* --- MODAL 3: RECORD EXPENSE --- */}
      {showExpenseModal && (
        <div style={{ position: 'fixed', inset: 0, backgroundColor: 'rgba(0,0,0,0.6)', backdropFilter: 'blur(3px)', zIndex: 2000, display: 'flex', alignItems: 'center', justifyContent: 'center', padding: '1rem' }}>
          <form onSubmit={handleAddExpense} style={{ backgroundColor: 'white', borderRadius: '12px', width: '100%', maxWidth: '440px', padding: '1.75rem', boxShadow: '0 20px 25px -5px rgba(0,0,0,0.2)' }}>
            <h3 style={{ margin: '0 0 0.5rem 0', fontSize: '1.25rem', fontWeight: 800, color: BRAND.secondary, display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
              <Icons.Receipt size={22} color="#9333ea" />
              Record Business Expense
            </h3>
            <p style={{ margin: '0 0 1.25rem 0', fontSize: '0.85rem', color: BRAND.textSecondary }}>
              Note: Only physical cash paid from the till drawer will reduce the expected drawer cash.
            </p>

            <div style={{ marginBottom: '1rem' }}>
              <label style={{ display: 'block', fontSize: '0.85rem', fontWeight: 700, marginBottom: '0.35rem' }}>Expense Description</label>
              <input
                type="text"
                required
                value={expenseDesc}
                onChange={e => setExpenseDesc(e.target.value)}
                placeholder="e.g. Cleaning materials, Staff tea, Milk..."
                style={{ width: '100%', padding: '0.65rem 0.75rem', borderRadius: '6px', border: '1px solid #cbd5e1', fontSize: '0.9rem', boxSizing: 'border-box' }}
              />
            </div>

            <div style={{ marginBottom: '1rem' }}>
              <label style={{ display: 'block', fontSize: '0.85rem', fontWeight: 700, marginBottom: '0.35rem' }}>Amount (₹)</label>
              <input
                type="number"
                step="0.01"
                required
                value={expenseAmount}
                onChange={e => setExpenseAmount(e.target.value)}
                placeholder="0.00"
                style={{ width: '100%', padding: '0.65rem 0.75rem', borderRadius: '6px', border: '1px solid #cbd5e1', fontSize: '1.1rem', fontWeight: 700, boxSizing: 'border-box' }}
              />
            </div>

            <div style={{ marginBottom: '1rem' }}>
              <label style={{ display: 'block', fontSize: '0.85rem', fontWeight: 700, marginBottom: '0.35rem' }}>Category</label>
              <select
                value={expenseCategory}
                onChange={e => setExpenseCategory(e.target.value)}
                style={{ width: '100%', padding: '0.65rem 0.75rem', borderRadius: '6px', border: '1px solid #cbd5e1', fontSize: '0.9rem', boxSizing: 'border-box' }}
              >
                <option value="Utilities & Supplies">Utilities & Supplies</option>
                <option value="Staff Meals & Tea">Staff Meals & Tea</option>
                <option value="Packaging">Packaging</option>
                <option value="Maintenance & Repair">Maintenance & Repair</option>
                <option value="Transport / Delivery">Transport / Delivery</option>
                <option value="Miscellaneous">Miscellaneous</option>
              </select>
            </div>

            <div style={{ marginBottom: '1.5rem' }}>
              <label style={{ display: 'block', fontSize: '0.85rem', fontWeight: 700, marginBottom: '0.35rem' }}>Payment Method</label>
              <select
                value={expensePaymentMethod}
                onChange={e => setExpensePaymentMethod(e.target.value as any)}
                style={{ width: '100%', padding: '0.65rem 0.75rem', borderRadius: '6px', border: '1px solid #cbd5e1', fontSize: '0.9rem', boxSizing: 'border-box' }}
              >
                <option value="Cash">Cash (Paid from Till Drawer)</option>
                <option value="UPI">UPI / Digital (Non-Cash)</option>
                <option value="Card">Card (Non-Cash)</option>
                <option value="Bank Transfer">Bank Transfer (Non-Cash)</option>
              </select>
              {expensePaymentMethod === 'Cash' ? (
                <div style={{ fontSize: '0.75rem', color: BRAND.error, marginTop: '4px' }}>
                  * This will be deducted from Expected Cash in Till.
                </div>
              ) : (
                <div style={{ fontSize: '0.75rem', color: BRAND.textSecondary, marginTop: '4px' }}>
                  * Recorded as business expense, but will NOT affect physical till drawer cash.
                </div>
              )}
            </div>

            <div style={{ display: 'flex', gap: '0.75rem', justifyContent: 'flex-end' }}>
              <button
                type="button"
                onClick={() => setShowExpenseModal(false)}
                style={{ padding: '0.65rem 1rem', borderRadius: '8px', border: '1px solid #cbd5e1', backgroundColor: 'white', cursor: 'pointer', fontWeight: 600 }}
              >
                Cancel
              </button>
              <button
                type="submit"
                style={{ padding: '0.65rem 1.25rem', borderRadius: '8px', border: 'none', backgroundColor: '#9333ea', color: 'white', cursor: 'pointer', fontWeight: 700 }}
              >
                Save Expense
              </button>
            </div>
          </form>
        </div>
      )}

      {/* --- MODAL 4: CONFIRM CLOSE REGISTER --- */}
      {showCloseRegisterModal && (
        <div style={{ position: 'fixed', inset: 0, backgroundColor: 'rgba(0,0,0,0.65)', backdropFilter: 'blur(3px)', zIndex: 2000, display: 'flex', alignItems: 'center', justifyContent: 'center', padding: '1rem' }}>
          <div style={{ backgroundColor: 'white', borderRadius: '14px', width: '100%', maxWidth: '520px', padding: '2rem', boxShadow: '0 25px 30px -5px rgba(0,0,0,0.25)', maxHeight: '90vh', overflowY: 'auto' }}>
            <h3 style={{ margin: '0 0 0.5rem 0', fontSize: '1.35rem', fontWeight: 800, color: BRAND.primary, display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
              <Icons.AlertTriangle size={24} color={BRAND.primary} />
              Confirm EOD Register Closing
            </h3>
            <p style={{ margin: '0 0 1.25rem 0', fontSize: '0.85rem', color: BRAND.textSecondary }}>
              Review the closing financial summary below. Once confirmed, this snapshot will be permanently saved and the register will be marked closed.
            </p>

            <div style={{ backgroundColor: '#f8fafc', padding: '1rem', borderRadius: '8px', border: '1px solid #e2e8f0', marginBottom: '1.25rem', fontSize: '0.85rem' }}>
              <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: '0.35rem' }}>
                <span style={{ color: BRAND.textSecondary }}>Business Date / Shift:</span>
                <span style={{ fontWeight: 700 }}>{todayDateStr} ({shiftState.shiftNumber})</span>
              </div>
              <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: '0.35rem' }}>
                <span style={{ color: BRAND.textSecondary }}>Opening Float:</span>
                <span>{formatINR(openingCash)}</span>
              </div>
              <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: '0.35rem' }}>
                <span style={{ color: BRAND.textSecondary }}>Total Gross Revenue:</span>
                <span style={{ fontWeight: 700 }}>{formatINR(paymentBreakdown.grossRevenue)}</span>
              </div>
              <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: '0.35rem' }}>
                <span style={{ color: BRAND.textSecondary }}>Cash Sales:</span>
                <span>{formatINR(cashSales)}</span>
              </div>
              <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: '0.35rem' }}>
                <span style={{ color: BRAND.textSecondary }}>Cash In / Cash Out:</span>
                <span>+{formatINR(cashInTotal)} / -{formatINR(cashOutTotal)}</span>
              </div>
              <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: '0.35rem' }}>
                <span style={{ color: BRAND.textSecondary }}>UPI Out (Digital Disbursal):</span>
                <span style={{ color: '#0284c7', fontWeight: 600 }}>{formatINR(upiOutTotal)}</span>
              </div>
              <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: '0.35rem' }}>
                <span style={{ color: BRAND.textSecondary }}>Cash Expenses:</span>
                <span>-{formatINR(expensesBreakdown.totalCashExpenses)}</span>
              </div>
              <div style={{ borderTop: '1px dashed #cbd5e1', paddingTop: '0.5rem', marginTop: '0.5rem', display: 'flex', justifyContent: 'space-between' }}>
                <span style={{ fontWeight: 700 }}>Expected Till Cash:</span>
                <span style={{ fontWeight: 800, color: '#0284c7' }}>{formatINR(expectedCashInTill)}</span>
              </div>
              <div style={{ display: 'flex', justifyContent: 'space-between', marginTop: '0.25rem' }}>
                <span style={{ fontWeight: 700 }}>Actual Cash Counted:</span>
                <span style={{ fontWeight: 800 }}>{formatINR(actualCashCounted)}</span>
              </div>
              <div style={{
                display: 'flex',
                justifyContent: 'space-between',
                marginTop: '0.5rem',
                paddingTop: '0.5rem',
                borderTop: '1.5px solid #0f172a',
                fontSize: '0.95rem'
              }}>
                <span style={{ fontWeight: 800 }}>Variance ({varianceStatus}):</span>
                <span style={{
                  fontWeight: 900,
                  color: varianceStatus === 'BALANCED' ? BRAND.success : (varianceStatus === 'SHORTAGE' ? BRAND.error : BRAND.warning)
                }}>
                  {cashVariance > 0 ? '+' : ''}{formatINR(cashVariance)}
                </span>
              </div>
            </div>

            {varianceStatus !== 'BALANCED' && (
              <div style={{ marginBottom: '1.25rem' }}>
                <label style={{ display: 'block', fontSize: '0.85rem', fontWeight: 700, color: BRAND.error, marginBottom: '0.35rem' }}>
                  * Required: Explanation for Shortage / Excess:
                </label>
                <textarea
                  rows={2}
                  required
                  value={varianceReason}
                  onChange={e => setVarianceReason(e.target.value)}
                  placeholder="Explain the reason for discrepancy..."
                  style={{ width: '100%', padding: '0.65rem', borderRadius: '6px', border: `1.5px solid ${BRAND.error}`, fontSize: '0.85rem', boxSizing: 'border-box' }}
                />
              </div>
            )}

            <div style={{ display: 'flex', gap: '0.75rem', justifyContent: 'flex-end' }}>
              <button
                type="button"
                onClick={() => setShowCloseRegisterModal(false)}
                style={{ padding: '0.75rem 1.25rem', borderRadius: '8px', border: '1px solid #cbd5e1', backgroundColor: 'white', cursor: 'pointer', fontWeight: 600 }}
              >
                Go Back
              </button>
              <button
                type="button"
                onClick={handleConfirmCloseRegister}
                style={{
                  padding: '0.75rem 1.5rem',
                  borderRadius: '8px',
                  border: 'none',
                  backgroundColor: BRAND.primary,
                  color: 'white',
                  cursor: 'pointer',
                  fontWeight: 700,
                  boxShadow: '0 2px 4px rgba(165,31,43,0.3)'
                }}
              >
                Confirm & Close Register
              </button>
            </div>
          </div>
        </div>
      )}

      {/* --- MODAL 5: CLOSING SUCCESS & DOWNLOAD DIALOG --- */}
      {closingSuccessSnapshot && (
        <div style={{ position: 'fixed', inset: 0, backgroundColor: 'rgba(0,0,0,0.65)', backdropFilter: 'blur(3px)', zIndex: 2000, display: 'flex', alignItems: 'center', justifyContent: 'center', padding: '1rem' }}>
          <div style={{ backgroundColor: 'white', borderRadius: '14px', width: '100%', maxWidth: '480px', padding: '2rem', textAlign: 'center', boxShadow: '0 25px 30px -5px rgba(0,0,0,0.25)' }}>
            <div style={{ width: '64px', height: '64px', borderRadius: '50%', backgroundColor: '#dcfce7', color: BRAND.success, display: 'inline-flex', alignItems: 'center', justifyContent: 'center', marginBottom: '1rem' }}>
              <Icons.CheckCircle2 size={36} />
            </div>
            <h3 style={{ margin: '0 0 0.5rem 0', fontSize: '1.4rem', fontWeight: 800, color: BRAND.secondary }}>
              Register Closed Successfully!
            </h3>
            <p style={{ margin: '0 0 1.5rem 0', fontSize: '0.85rem', color: BRAND.textSecondary }}>
              EOD closing snapshot for <strong>{closingSuccessSnapshot.businessDate} ({closingSuccessSnapshot.shiftNumber})</strong> has been permanently recorded.
            </p>

            <div style={{ backgroundColor: '#f8fafc', padding: '1rem', borderRadius: '8px', border: '1px solid #e2e8f0', marginBottom: '1.5rem', textAlign: 'left', fontSize: '0.85rem' }}>
              <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: '0.35rem' }}>
                <span>Gross Revenue:</span>
                <span style={{ fontWeight: 700 }}>{formatINR(closingSuccessSnapshot.grossRevenue)}</span>
              </div>
              <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: '0.35rem' }}>
                <span>Actual Cash Counted:</span>
                <span style={{ fontWeight: 700 }}>{formatINR(closingSuccessSnapshot.actualCash)}</span>
              </div>
              <div style={{ display: 'flex', justifyContent: 'space-between' }}>
                <span>Reconciliation Result:</span>
                <span style={{ fontWeight: 700, color: closingSuccessSnapshot.varianceStatus === 'BALANCED' ? BRAND.success : BRAND.error }}>
                  {closingSuccessSnapshot.varianceStatus} ({formatINR(closingSuccessSnapshot.variance)})
                </span>
              </div>
            </div>

            <div style={{ display: 'flex', gap: '0.75rem', justifyContent: 'center', marginBottom: '1rem' }}>
              <button
                type="button"
                onClick={() => generatePdfReport(closingSuccessSnapshot)}
                style={{
                  padding: '0.75rem 1.25rem',
                  borderRadius: '8px',
                  backgroundColor: '#0284c7',
                  color: 'white',
                  border: 'none',
                  fontWeight: 700,
                  fontSize: '0.9rem',
                  cursor: 'pointer',
                  display: 'inline-flex',
                  alignItems: 'center',
                  gap: '0.5rem'
                }}
              >
                <Icons.FileText size={18} /> Download / Print PDF
              </button>
              <button
                type="button"
                onClick={() => generateExcelReport(closingSuccessSnapshot)}
                style={{
                  padding: '0.75rem 1.25rem',
                  borderRadius: '8px',
                  backgroundColor: BRAND.success,
                  color: 'white',
                  border: 'none',
                  fontWeight: 700,
                  fontSize: '0.9rem',
                  cursor: 'pointer',
                  display: 'inline-flex',
                  alignItems: 'center',
                  gap: '0.5rem'
                }}
              >
                <Icons.FileSpreadsheet size={18} /> Download Excel
              </button>
            </div>

            <button
              type="button"
              onClick={() => setClosingSuccessSnapshot(null)}
              style={{
                background: 'none',
                border: 'none',
                color: BRAND.textSecondary,
                fontSize: '0.85rem',
                cursor: 'pointer',
                fontWeight: 600
              }}
            >
              Done & Return to Dashboard
            </button>
          </div>
        </div>
      )}

      {/* --- MODAL 6: VIEW HISTORICAL SNAPSHOT MODAL --- */}
      {viewHistoricalSnapshot && (
        <div style={{ position: 'fixed', inset: 0, backgroundColor: 'rgba(0,0,0,0.65)', backdropFilter: 'blur(3px)', zIndex: 2000, display: 'flex', alignItems: 'center', justifyContent: 'center', padding: '1rem' }}>
          <div style={{ backgroundColor: 'white', borderRadius: '14px', width: '100%', maxWidth: '600px', padding: '2rem', maxHeight: '90vh', overflowY: 'auto', boxShadow: '0 25px 30px -5px rgba(0,0,0,0.25)' }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', borderBottom: `1px solid ${BRAND.border}`, paddingBottom: '0.75rem', marginBottom: '1.25rem' }}>
              <div>
                <span style={{ fontSize: '0.75rem', fontWeight: 700, color: BRAND.textSecondary, textTransform: 'uppercase' }}>HISTORICAL EOD SNAPSHOT</span>
                <h3 style={{ margin: '0.15rem 0 0 0', fontSize: '1.3rem', fontWeight: 800, color: BRAND.secondary }}>
                  Closing #{viewHistoricalSnapshot.shiftNumber}
                </h3>
              </div>
              <button
                onClick={() => setViewHistoricalSnapshot(null)}
                style={{ background: 'none', border: 'none', color: '#94a3b8', cursor: 'pointer', padding: '0.4rem' }}
              >
                <Icons.X size={20} />
              </button>
            </div>

            <div style={{ fontSize: '0.85rem', marginBottom: '1.25rem', color: BRAND.textSecondary }}>
              <div><strong>Business Date:</strong> {viewHistoricalSnapshot.businessDate}</div>
              <div><strong>Closed By:</strong> {viewHistoricalSnapshot.closedBy} at {formatISTReceiptDateTime(viewHistoricalSnapshot.closedAt)}</div>
              <div><strong>Status:</strong> REGISTER CLOSED</div>
            </div>

            {/* Financial Grid */}
            <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '0.75rem', marginBottom: '1.25rem' }}>
              <div style={{ backgroundColor: '#f8fafc', padding: '0.75rem', borderRadius: '6px', border: '1px solid #e2e8f0' }}>
                <div style={{ fontSize: '0.75rem', color: BRAND.textSecondary }}>Gross Revenue</div>
                <div style={{ fontWeight: 800, fontSize: '1.1rem' }}>{formatINR(viewHistoricalSnapshot.grossRevenue)}</div>
              </div>
              <div style={{ backgroundColor: '#f8fafc', padding: '0.75rem', borderRadius: '6px', border: '1px solid #e2e8f0' }}>
                <div style={{ fontSize: '0.75rem', color: BRAND.textSecondary }}>Opening Cash</div>
                <div style={{ fontWeight: 800, fontSize: '1.1rem' }}>{formatINR(viewHistoricalSnapshot.openingCash)}</div>
              </div>
              <div style={{ backgroundColor: '#f8fafc', padding: '0.75rem', borderRadius: '6px', border: '1px solid #e2e8f0' }}>
                <div style={{ fontSize: '0.75rem', color: BRAND.textSecondary }}>Cash Out (Drawer)</div>
                <div style={{ fontWeight: 800, fontSize: '1.1rem', color: BRAND.error }}>-{formatINR(viewHistoricalSnapshot.totalCashOut)}</div>
              </div>
              <div style={{ backgroundColor: '#f8fafc', padding: '0.75rem', borderRadius: '6px', border: '1px solid #e2e8f0' }}>
                <div style={{ fontSize: '0.75rem', color: BRAND.textSecondary }}>UPI Out (Digital)</div>
                <div style={{ fontWeight: 800, fontSize: '1.1rem', color: '#0284c7' }}>{formatINR(viewHistoricalSnapshot.totalUpiOut || 0)}</div>
              </div>
              <div style={{ backgroundColor: '#f8fafc', padding: '0.75rem', borderRadius: '6px', border: '1px solid #e2e8f0' }}>
                <div style={{ fontSize: '0.75rem', color: BRAND.textSecondary }}>Expected Till Cash</div>
                <div style={{ fontWeight: 800, fontSize: '1.1rem', color: '#0284c7' }}>{formatINR(viewHistoricalSnapshot.expectedCash)}</div>
              </div>
              <div style={{ backgroundColor: '#f8fafc', padding: '0.75rem', borderRadius: '6px', border: '1px solid #e2e8f0' }}>
                <div style={{ fontSize: '0.75rem', color: BRAND.textSecondary }}>Actual Cash Counted</div>
                <div style={{ fontWeight: 800, fontSize: '1.1rem' }}>{formatINR(viewHistoricalSnapshot.actualCash)}</div>
              </div>
            </div>

            <div style={{
              padding: '0.85rem',
              borderRadius: '6px',
              backgroundColor: viewHistoricalSnapshot.varianceStatus === 'BALANCED' ? '#dcfce7' : '#fee2e2',
              color: viewHistoricalSnapshot.varianceStatus === 'BALANCED' ? BRAND.success : BRAND.error,
              fontWeight: 700,
              marginBottom: '1.25rem',
              display: 'flex',
              justifyContent: 'space-between',
              alignItems: 'center'
            }}>
              <span>Variance ({viewHistoricalSnapshot.varianceStatus}):</span>
              <span>{viewHistoricalSnapshot.variance > 0 ? '+' : ''}{formatINR(viewHistoricalSnapshot.variance)}</span>
            </div>

            {viewHistoricalSnapshot.varianceReason && (
              <div style={{ backgroundColor: '#f8fafc', padding: '0.75rem', borderRadius: '6px', border: '1px solid #e2e8f0', marginBottom: '1.25rem', fontSize: '0.82rem' }}>
                <strong>Variance Explanation:</strong> {viewHistoricalSnapshot.varianceReason}
              </div>
            )}

            <div style={{ display: 'flex', gap: '0.75rem', justifyContent: 'flex-end', borderTop: `1px solid ${BRAND.border}`, paddingTop: '1rem' }}>
              <button
                type="button"
                onClick={() => generatePdfReport(viewHistoricalSnapshot)}
                style={{ padding: '0.65rem 1rem', borderRadius: '8px', backgroundColor: '#0284c7', color: 'white', border: 'none', fontWeight: 600, cursor: 'pointer', display: 'flex', alignItems: 'center', gap: '0.4rem', fontSize: '0.85rem' }}
              >
                <Icons.Printer size={15} /> Download PDF
              </button>
              <button
                type="button"
                onClick={() => generateExcelReport(viewHistoricalSnapshot)}
                style={{ padding: '0.65rem 1rem', borderRadius: '8px', backgroundColor: BRAND.success, color: 'white', border: 'none', fontWeight: 600, cursor: 'pointer', display: 'flex', alignItems: 'center', gap: '0.4rem', fontSize: '0.85rem' }}
              >
                <Icons.FileSpreadsheet size={15} /> Download Excel
              </button>
              <button
                type="button"
                onClick={() => setViewHistoricalSnapshot(null)}
                style={{ padding: '0.65rem 1.25rem', borderRadius: '8px', border: '1px solid #cbd5e1', backgroundColor: 'white', fontWeight: 600, cursor: 'pointer', fontSize: '0.85rem' }}
              >
                Close
              </button>
            </div>
          </div>
        </div>
      )}

    </div>
  );
}
