import { useState, useEffect } from 'react';
import { apiFetch } from '../../api';
import * as Icons from 'lucide-react';
import EODReconciliation from '../../components/restaurant/EODReconciliation';
import {
  isTodayIST,
  isYesterdayIST,
  isThisWeekIST,
  isThisMonthIST,
  formatISTReceiptDateTime,
  getISTDateString,
  getTodayISTDateString,
  isUnwantedTestOrder,
  purgeUnwantedOrdersFromStorage
} from '../../utils/dateUtils';

export default function RestaurantBilling() {
  const [orders, setOrders] = useState<any[]>([]);
  const [tables, setTables] = useState<any[]>([]);
  const [purchases, setPurchases] = useState<any[]>([]);
  const [isLoading, setIsLoading] = useState(true);
  const [activeTab, setActiveTab] = useState<'history' | 'reconciliation'>('history');
  const [settings, setSettings] = useState<any>(() => {
    const cached = localStorage.getItem('pos_store_settings');
    if (cached) {
      try { return JSON.parse(cached); } catch (e) {}
    }
    return null;
  });

  // Filters & Advanced Preview states
  const [searchQuery, setSearchQuery] = useState('');
  const [dateFilter, setDateFilter] = useState<'ALL' | 'TODAY' | 'YESTERDAY' | 'WEEK' | 'MONTH' | 'CUSTOM'>('ALL');
  const [selectedCustomDate, setSelectedCustomDate] = useState('');
  const [paymentFilter, setPaymentFilter] = useState('ALL');
  const [orderTypeFilter, setOrderTypeFilter] = useState('ALL');
  const [previewOrder, setPreviewOrder] = useState<any | null>(null);
  const [copyToast, setCopyToast] = useState(false);

  // Helper to reliably extract table name from any order format
  const resolveOrderTableName = (ord: any, tablesList?: any[], activeMap?: any): string | null => {
    if (!ord) return null;

    // 1. Direct tableName string if valid
    if (ord.tableName && typeof ord.tableName === 'string' && ord.tableName.trim()) {
      const t = ord.tableName.trim();
      if (!t.toLowerCase().includes('unmapped')) {
        return t;
      }
    }

    // 2. restaurantTable nested object from backend
    if (ord.restaurantTable) {
      const rt = ord.restaurantTable;
      if (rt.tableName && typeof rt.tableName === 'string' && rt.tableName.trim() && !rt.tableName.toLowerCase().includes('unmapped')) {
        return rt.tableName.trim();
      }
      if (rt.position) {
        return `Table ${rt.position}`;
      }
      if (rt.id && tablesList && tablesList.length > 0) {
        const match = tablesList.find((tb: any) => tb.id === rt.id || String(tb.id) === String(rt.id));
        if (match) {
          if (match.tableName && !match.tableName.toLowerCase().includes('unmapped')) {
            return match.tableName.trim();
          }
          return `Table ${match.position || match.id}`;
        }
      }
      if (rt.id) {
        return `Table ${rt.id}`;
      }
    }

    // 3. table nested object
    if (ord.table) {
      const t = ord.table.tableName || ord.table.name;
      if (t && typeof t === 'string' && t.trim() && !t.toLowerCase().includes('unmapped')) {
        return t.trim();
      }
      if (ord.table.position) {
        return `Table ${ord.table.position}`;
      }
      if (ord.table.id) {
        return `Table ${ord.table.id}`;
      }
    }

    // 4. tableNumber / tableNo property
    const tNum = ord.tableNumber || ord.tableNo;
    if (tNum) {
      const s = String(tNum).trim();
      return s.toLowerCase().startsWith('table') ? s : `Table ${s}`;
    }

    // 5. tableId / table_id lookup in tablesList
    const tblId = ord.tableId || ord.table_id || ord.restaurantTableId;
    if (tblId) {
      if (tablesList && tablesList.length > 0) {
        const match = tablesList.find((tb: any) => tb.id === tblId || String(tb.id) === String(tblId));
        if (match) {
          if (match.tableName && !match.tableName.toLowerCase().includes('unmapped')) {
            return match.tableName.trim();
          }
          return `Table ${match.position || match.id}`;
        }
      }
      return `Table ${tblId}`;
    }

    // 6. Look up in active table orders map
    if (activeMap && ord.orderNumber) {
      const foundEntry = Object.values(activeMap).find((entry: any) => entry?.orderNumber === ord.orderNumber);
      if (foundEntry && (foundEntry as any).tableName) {
        return (foundEntry as any).tableName;
      }
    }

    // 7. Check notes if mentions table
    if (ord.notes && typeof ord.notes === 'string') {
      const m = ord.notes.match(/table\s*[:#-]?\s*(\d+)/i);
      if (m && m[1]) return `Table ${m[1]}`;
    }

    return null;
  };

  const fetchData = () => {
    setIsLoading(true);
    purgeUnwantedOrdersFromStorage();
    Promise.all([
      apiFetch('https://api.rollintechno.in/api/pos/orders/all').then(res => res.ok ? res.json() : []).catch(() => []),
      Promise.resolve([]),
      apiFetch('https://api.rollintechno.in/api/settings').then(res => res.ok ? res.json() : null).catch(() => null),
      apiFetch('https://api.rollintechno.in/api/pos/tables').then(res => res.ok ? res.json() : []).catch(() => [])
    ]).then(([o, p, sets, tbls]) => {
      let effectiveTables: any[] = Array.isArray(tbls) && tbls.length > 0 ? tbls : [];
      try {
        const cachedTbls = localStorage.getItem('pos_restaurant_tables');
        if (cachedTbls) {
          const parsedT = JSON.parse(cachedTbls);
          if (Array.isArray(parsedT) && parsedT.length > 0) {
            effectiveTables = effectiveTables.length > 0 ? effectiveTables : parsedT;
          }
        }
      } catch (e) {}
      setTables(effectiveTables);

      let activeTableOrdersMap: any = {};
      try {
        const cachedActive = localStorage.getItem('pos_active_table_orders');
        if (cachedActive) activeTableOrdersMap = JSON.parse(cachedActive);
      } catch (e) {}

      let allOrdersList: any[] = Array.isArray(o)
        ? o.filter((ord: any) => !isUnwantedTestOrder(ord) && (ord?.status || '').toString().trim().toLowerCase() !== 'parked')
        : [];
      try {
        const cached = localStorage.getItem('pos_recent_orders');
        if (cached) {
          const parsed = JSON.parse(cached);
          if (Array.isArray(parsed)) {
            const cleaned = parsed.filter((localOrd: any) => !isUnwantedTestOrder(localOrd) && (localOrd?.status || '').toString().trim().toLowerCase() !== 'parked');
            localStorage.setItem('pos_recent_orders', JSON.stringify(cleaned));
            cleaned.forEach((localOrd: any) => {
              if (localOrd && !allOrdersList.some((srv: any) => srv.orderNumber === localOrd.orderNumber || (localOrd.id && srv.id === localOrd.id))) {
                allOrdersList.unshift(localOrd);
              }
            });
          }
        }
      } catch (e) {}

      // Keep only completed/settled/paid historical orders (never include Parked orders in Order History)
      const validOrders = allOrdersList.filter((order: any) => Boolean(order && (order.orderNumber || order.id) && !isUnwantedTestOrder(order) && (order.status || '').toString().trim().toLowerCase() !== 'parked'));
      validOrders.sort((a: any, b: any) => {
        const dateA = new Date(a.createdAt || a.isoDate || 0).getTime();
        const dateB = new Date(b.createdAt || b.isoDate || 0).getTime();
        return dateB - dateA;
      });

      // Normalize table names on all orders so search, preview, and table column always have the exact table name
      const normalizedOrders = validOrders.map((ord: any) => {
        const resolved = resolveOrderTableName(ord, effectiveTables, activeTableOrdersMap);
        return {
          ...ord,
          tableName: resolved || ord.tableName || null
        };
      });

      const validPurchases = Array.isArray(p) ? p : [];
      setOrders(normalizedOrders);
      setPurchases(validPurchases);
      if (sets) {
        const cached = localStorage.getItem('pos_store_settings');
        let merged = sets;
        if (cached) {
          try { merged = { ...sets, ...JSON.parse(cached) }; } catch (e) {}
        }
        setSettings(merged);
        localStorage.setItem('pos_store_settings', JSON.stringify(merged));
      }

      setIsLoading(false);
    }).catch(e => { console.error(e); setIsLoading(false); });
  };

  useEffect(() => {
    fetchData();
    const handleBranchChange = () => fetchData();
    const handleSettingsUpdate = () => {
      const cached = localStorage.getItem('pos_store_settings');
      if (cached) {
        try { setSettings(JSON.parse(cached)); } catch (e) {}
      }
    };
    window.addEventListener('branch_changed', handleBranchChange);
    window.addEventListener('store_settings_updated', handleSettingsUpdate);
    window.addEventListener('storage', handleSettingsUpdate);
    return () => {
      window.removeEventListener('branch_changed', handleBranchChange);
      window.removeEventListener('store_settings_updated', handleSettingsUpdate);
      window.removeEventListener('storage', handleSettingsUpdate);
    };
  }, []);

  const handlePrint = (order: any) => {
    const printStoreName = settings?.storeName || 'BilliPoP POS';
    const printAddress = settings?.address || '';
    const printGst = settings?.gstNumber || '';
    const printFooter = settings?.receiptFooter || 'Thank you for dining with us!';
    const printCurrency = settings?.currencySymbol || '₹';

    let itemsHtml = '';
    if (order.items) {
      order.items.forEach((item: any) => {
        itemsHtml += `
          <tr class="item-row">
            <td class="item-name">${item.quantity}x ${item.dish?.name || item.name || 'Item'}</td>
            <td class="item-amount">${printCurrency}${(item.price * item.quantity).toFixed(2)}</td>
          </tr>
        `;
      });
    }

    const subtotalCalc = ((order.totalAmount || 0) - (order.taxApplied || 0) + (order.discountApplied || 0));
    const discountCalc = order.discountApplied || 0;
    const totTax = order.taxApplied || 0;
    const cRate = settings?.cgstRate !== undefined ? Number(settings.cgstRate) : ((settings?.defaultTaxRate ?? settings?.taxRate ?? 5.0) / 2);
    const sRate = settings?.sgstRate !== undefined ? Number(settings.sgstRate) : ((settings?.defaultTaxRate ?? settings?.taxRate ?? 5.0) / 2);
    const sumR = (cRate + sRate) || 5.0;
    const cgstVal = totTax > 0 ? (totTax * (cRate / sumR)) : 0;
    const sgstVal = totTax > 0 ? (totTax * (sRate / sumR)) : 0;

    const html = `
      <!DOCTYPE html>
      <html>
      <head>
        <meta charset="utf-8">
        <title>Receipt - ${order.orderNumber}</title>
        <style>
          @page { size: 58mm auto; margin: 0; }
          * { box-sizing: border-box; }
          html, body {
            margin: 0;
            padding: 0;
            width: 100%;
            background: #ffffff;
            color: #000000;
            font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, "Courier New", monospace;
            -webkit-print-color-adjust: exact;
            print-color-adjust: exact;
          }
          body {
            display: flex;
            justify-content: center;
          }
          .receipt-container {
            width: 224px;
            margin: 0 auto;
            padding: 2px 0 16px 0;
          }
          /* 1. Header moved up, reduced blank space, bold and prominent */
          .header {
            text-align: center;
            margin: 0 0 5px 0;
            padding: 0;
          }
          .header h1 {
            margin: 0 0 2px 0;
            font-size: 17px;
            font-weight: 900;
            letter-spacing: 0.5px;
            text-transform: uppercase;
            line-height: 1.15;
          }
          .header .location {
            margin: 2px 0 0 0;
            font-size: 11px;
            line-height: 1.25;
            color: #1e293b;
          }
          .header .gst {
            margin: 2px 0 0 0;
            font-size: 10px;
            font-weight: 700;
            color: #334155;
          }
          /* Consistent centered dividers */
          .divider {
            border-top: 1px dashed #000000;
            margin: 6px 0;
            width: 100%;
          }
          /* Order meta */
          .order-meta {
            text-align: center;
            font-size: 12px;
            margin: 4px 0;
          }
          .order-meta .bill-row {
            display: flex;
            justify-content: space-between;
            font-weight: 700;
            margin-bottom: 2px;
          }
          .order-meta .date-row {
            font-size: 11px;
            color: #333333;
            margin-top: 1px;
          }
          .delivery-info {
            font-size: 11px;
            margin: 4px 0;
            text-align: left;
            background: #f8fafc;
            padding: 5px;
            border: 1px dashed #cccccc;
            line-height: 1.3;
          }
          /* Items table: left-aligned items, right-aligned amount */
          .items-table {
            width: 100%;
            border-collapse: collapse;
            margin: 4px 0;
            font-size: 12.5px;
          }
          .items-table thead th {
            font-size: 11px;
            font-weight: 800;
            padding: 4px 0;
            border-bottom: 1px dashed #000000;
            letter-spacing: 0.5px;
          }
          .items-table tbody td {
            padding: 3px 0;
            vertical-align: top;
          }
          .items-table .item-name {
            text-align: left;
            width: 68%;
            line-height: 1.2;
            word-break: break-word;
          }
          .items-table .item-amount {
            text-align: right;
            width: 32%;
            white-space: nowrap;
            font-variant-numeric: tabular-nums;
          }
          /* Subtotals and Taxes */
          .totals-section {
            margin-top: 4px;
            font-size: 12px;
          }
          .totals-row {
            display: flex;
            justify-content: space-between;
            padding: 2px 0;
          }
          /* Grand total: centered prominent section */
          .grand-total-section {
            border-top: 1.5px solid #000000;
            border-bottom: 1.5px solid #000000;
            padding: 6px 0;
            margin: 6px 0;
            text-align: center;
          }
          .grand-total-label {
            font-size: 11px;
            font-weight: 800;
            letter-spacing: 1px;
            text-transform: uppercase;
          }
          .grand-total-amount {
            font-size: 19px;
            font-weight: 900;
            line-height: 1.15;
            margin-top: 2px;
          }
          /* Footer: centered thank-you and powered by */
          .footer {
            text-align: center;
            margin-top: 8px;
            padding-top: 2px;
          }
          .footer .thank-you {
            margin: 0 0 3px 0;
            font-weight: 700;
            font-size: 11.5px;
          }
          .footer .powered-by {
            margin: 0;
            font-size: 10px;
            color: #444444;
          }
        </style>
      </head>
      <body>
        <div class="receipt-container">
          <div class="header">
            <h1>${printStoreName}</h1>
            ${printAddress ? `<p class="location">${printAddress}</p>` : ''}
            ${printGst ? `<p class="gst">GSTIN: ${printGst}</p>` : ''}
          </div>
          <div class="divider"></div>
          <div class="order-meta">
            <div class="bill-row">
              <span>Order #${order.orderNumber}</span>
              <span>${order.orderType}${order.tableName ? ' • ' + order.tableName : ''}</span>
            </div>
            <div class="date-row">${formatISTReceiptDateTime(order.createdAt || Date.now())}</div>
          </div>
          ${order.orderType === 'Delivery' ? `
            <div class="delivery-info">
              <div><strong>Customer:</strong> ${order.customerName || 'N/A'} (${order.customerPhone || 'N/A'})</div>
              <div><strong>Address:</strong> ${order.deliveryAddress || ''}${order.deliveryArea ? ', ' + order.deliveryArea : ''}${order.deliveryCity ? ', ' + order.deliveryCity : ''}${order.deliveryPostalCode ? ' - ' + order.deliveryPostalCode : ''}</div>
              ${order.deliveryStaffName ? `<div><strong>Driver:</strong> ${order.deliveryStaffName}</div>` : ''}
              ${order.deliveryInstructions ? `<div><strong>Notes:</strong> ${order.deliveryInstructions}</div>` : ''}
            </div>
          ` : ''}
          <div class="divider"></div>
          <table class="items-table">
            <thead>
              <tr>
                <th style="text-align: left;">ITEM</th>
                <th style="text-align: right;">AMOUNT</th>
              </tr>
            </thead>
            <tbody>${itemsHtml}</tbody>
          </table>
          <div class="divider"></div>
          <div class="totals-section">
            <div class="totals-row"><span>Subtotal</span> <span>${printCurrency}${subtotalCalc.toFixed(2)}</span></div>
            ${discountCalc > 0 ? `<div class="totals-row"><span>Discount</span> <span>-${printCurrency}${discountCalc.toFixed(2)}</span></div>` : ''}
            <div class="totals-row"><span>CGST (${cRate}%)</span> <span>${printCurrency}${cgstVal.toFixed(2)}</span></div>
            <div class="totals-row"><span>SGST (${sRate}%)</span> <span>${printCurrency}${sgstVal.toFixed(2)}</span></div>
          </div>
          <div class="grand-total-section">
            <div class="grand-total-label">TOTAL AMOUNT</div>
            <div class="grand-total-amount">${printCurrency}${(order.totalAmount || 0).toFixed(2)}</div>
          </div>
          <div class="footer">
            <p class="thank-you">${printFooter}</p>
            <p class="powered-by">Powered by BilliPoP</p>
          </div>
        </div>
      </body>
      </html>
    `;

    // 1. Android Native BilliPoP Print Spooler (never opens external web browser)
    if ((window as any).BilliPoPPrinter?.printHtml) {
      (window as any).BilliPoPPrinter.printHtml(html);
      return;
    }

    // 2. Hidden iframe print for desktop
    try {
      let iframe = document.getElementById('billing-print-frame') as HTMLIFrameElement;
      if (!iframe) {
        iframe = document.createElement('iframe');
        iframe.id = 'billing-print-frame';
        iframe.style.position = 'fixed';
        iframe.style.right = '0';
        iframe.style.bottom = '0';
        iframe.style.width = '0';
        iframe.style.height = '0';
        iframe.style.border = '0';
        iframe.style.visibility = 'hidden';
        document.body.appendChild(iframe);
      }
      const doc = iframe.contentWindow?.document || iframe.contentDocument;
      if (doc) {
        doc.open();
        doc.write(html);
        doc.close();
        setTimeout(() => {
          try {
            iframe.contentWindow?.focus();
            iframe.contentWindow?.print();
          } catch (e) {
            console.warn('Iframe print error', e);
          }
        }, 250);
        return;
      }
    } catch (e) {
      console.warn('Hidden iframe print error:', e);
    }

    // 3. Fallback only on desktop / PC
    const isAndroid = /android/i.test(navigator.userAgent);
    if (!isAndroid) {
      const printWindow = window.open('', '_blank', 'width=400,height=600');
      if (printWindow) {
        printWindow.document.write(html);
        printWindow.document.close();
        printWindow.focus();
        setTimeout(() => { printWindow.print(); }, 250);
      }
    }
  };

  // EOD Calculation Logic (For today's transactions only - exclude Parked draft orders)
  const safeOrders = Array.isArray(orders) ? orders.filter(o => !isUnwantedTestOrder(o) && (o?.status || '').toString().trim().toLowerCase() !== 'parked') : [];

  const handleCopySummary = (ord: any) => {
    const totalTax = ord.taxApplied || 0;
    const discountAmt = ord.discountApplied || 0;
    const subtotal = (ord.totalAmount || 0) - totalTax + discountAmt;
    const cRate = settings?.cgstRate !== undefined ? Number(settings.cgstRate) : ((settings?.defaultTaxRate ?? settings?.taxRate ?? 5.0) / 2);
    const sRate = settings?.sgstRate !== undefined ? Number(settings.sgstRate) : ((settings?.defaultTaxRate ?? settings?.taxRate ?? 5.0) / 2);
    const sumR = (cRate + sRate) || 5.0;
    const cgstVal = totalTax > 0 ? (totalTax * (cRate / sumR)) : 0;
    const sgstVal = totalTax > 0 ? (totalTax * (sRate / sumR)) : 0;

    let summary = `Invoice #${ord.orderNumber}\nDate: ${formatISTReceiptDateTime(ord.createdAt)}\nType: ${ord.orderType}${ord.tableName ? ' - ' + ord.tableName : ''}\n\n`;
    if (ord.items) {
      ord.items.forEach((it: any) => {
        summary += `${it.quantity}x ${it.dish?.name || it.name} - ₹${((it.price || 0) * (it.quantity || 1)).toFixed(2)}\n`;
      });
    }
    summary += `\nSubtotal: ₹${subtotal.toFixed(2)}\n`;
    if (discountAmt > 0) summary += `Discount: -₹${discountAmt.toFixed(2)}\n`;
    summary += `CGST (${cRate}%): ₹${cgstVal.toFixed(2)}\n`;
    summary += `SGST (${sRate}%): ₹${sgstVal.toFixed(2)}\n`;
    summary += `Total Amount: ₹${(ord.totalAmount || 0).toFixed(2)}\nPayment: ${ord.paymentMethod || 'N/A'}`;
    navigator.clipboard.writeText(summary);
    setCopyToast(true);
    setTimeout(() => setCopyToast(false), 2000);
  };

  const handleDeleteOrder = async (orderToDelete: any, e?: React.MouseEvent) => {
    if (e) e.stopPropagation();
    const orderNum = orderToDelete.orderNumber || orderToDelete.id;
    if (!window.confirm(`Are you sure you want to delete Order #${orderNum} and its invoice? This will permanently remove it.`)) return;

    try {
      const res = await apiFetch(`/api/pos/orders/${orderToDelete.id || orderNum}`, {
        method: 'DELETE'
      });
      if (res.ok) {
        try {
          const cached = localStorage.getItem('pos_recent_orders');
          if (cached) {
            const parsed = JSON.parse(cached);
            if (Array.isArray(parsed)) {
              const updated = parsed.filter((o: any) => o.orderNumber !== orderToDelete.orderNumber && o.id !== orderToDelete.id);
              localStorage.setItem('pos_recent_orders', JSON.stringify(updated));
            }
          }
        } catch {}

        setOrders(prev => prev.filter(o => o.orderNumber !== orderToDelete.orderNumber && o.id !== orderToDelete.id));
        if (previewOrder?.orderNumber === orderToDelete.orderNumber || previewOrder?.id === orderToDelete.id) {
          setPreviewOrder(null);
        }
      } else {
        const err = await res.json().catch(() => ({}));
        alert(err.message || 'Failed to delete order');
      }
    } catch (err: any) {
      alert(err?.message || 'Error deleting order');
    }
  };

  const filteredOrders = safeOrders.filter(ord => {
    if (!ord || (ord.status || '').toString().trim().toLowerCase() === 'parked') return false;
    
    // Search query
    if (searchQuery.trim()) {
      const q = searchQuery.toLowerCase().trim();
      const numMatch = (ord.orderNumber || '').toString().toLowerCase().includes(q);
      const custMatch = (ord.customerName || '').toLowerCase().includes(q);
      const phoneMatch = (ord.customerPhone || '').toLowerCase().includes(q);
      const tableMatch = (ord.tableName || '').toLowerCase().includes(q);
      if (!numMatch && !custMatch && !phoneMatch && !tableMatch) return false;
    }

    // Date filter in Asia/Kolkata (IST)
    if (dateFilter !== 'ALL' && (ord.createdAt || ord.isoDate)) {
      const orderDate = ord.createdAt || ord.isoDate;
      if (dateFilter === 'TODAY') {
        if (!isTodayIST(orderDate)) return false;
      } else if (dateFilter === 'YESTERDAY') {
        if (!isYesterdayIST(orderDate)) return false;
      } else if (dateFilter === 'WEEK') {
        if (!isThisWeekIST(orderDate)) return false;
      } else if (dateFilter === 'MONTH') {
        if (!isThisMonthIST(orderDate)) return false;
      } else if (dateFilter === 'CUSTOM') {
        if (!selectedCustomDate) return true;
        const orderDateStr = getISTDateString(orderDate);
        if (orderDateStr !== selectedCustomDate) return false;
      }
    }

    // Payment method filter
    if (paymentFilter !== 'ALL') {
      if (paymentFilter === 'Aggregator') {
        if (ord.orderType !== 'Swiggy' && ord.orderType !== 'Zomato' && !(ord.paymentMethod && ord.paymentMethod.includes('Prepaid'))) {
          return false;
        }
      } else if (paymentFilter === 'Split') {
        if (!String(ord.paymentMethod || '').startsWith('Split')) return false;
      } else if (ord.paymentMethod !== paymentFilter && !String(ord.paymentMethod || '').includes(paymentFilter)) {
        return false;
      }
    }

    // Order type filter
    if (orderTypeFilter !== 'ALL') {
      if (ord.orderType !== orderTypeFilter) return false;
    }

    return true;
  });

  return (
    <div style={{ padding: '0.5rem 0 3rem 0', maxWidth: '1240px', margin: '0 auto', fontFamily: 'Inter, sans-serif' }}>
      
      {/* Toast Notification */}
      {copyToast && (
        <div style={{
          position: 'fixed',
          top: '24px',
          right: '24px',
          zIndex: 9999,
          display: 'flex',
          alignItems: 'center',
          gap: '0.75rem',
          padding: '1rem 1.5rem',
          borderRadius: '12px',
          color: 'white',
          backgroundColor: '#10b981',
          boxShadow: '0 10px 25px -5px rgba(0,0,0,0.2)',
          fontWeight: 600
        }}>
          <Icons.CheckCircle2 size={20} />
          <span>Bill summary copied to clipboard!</span>
        </div>
      )}

      <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: '1.75rem', flexWrap: 'wrap', gap: '1rem' }}>
        <div>
          <h1 style={{ margin: '0 0 0.5rem 0', fontSize: '1.75rem', color: '#0f172a', fontWeight: 800 }}>Billing & Accounting</h1>
          <p style={{ color: '#64748b', margin: 0, fontSize: '0.95rem' }}>Manage invoices, filter past sales records, preview receipts, and perform End of Day (EOD) till reconciliation.</p>
        </div>
      </div>

      <div style={{ display: 'flex', borderBottom: '1px solid #e2e8f0', marginBottom: '1.75rem', flexWrap: 'wrap' }}>
        <button onClick={() => setActiveTab('history')} style={{ padding: '0.75rem 1.5rem', background: 'none', border: 'none', borderBottom: activeTab === 'history' ? '3px solid #ea580c' : '3px solid transparent', color: activeTab === 'history' ? '#ea580c' : '#64748b', fontWeight: 700, cursor: 'pointer', fontSize: '0.95rem', display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
          <Icons.Receipt size={18} /> Order History ({safeOrders.length})
        </button>
        <button onClick={() => setActiveTab('reconciliation')} style={{ padding: '0.75rem 1.5rem', background: 'none', border: 'none', borderBottom: activeTab === 'reconciliation' ? '3px solid #ea580c' : '3px solid transparent', color: activeTab === 'reconciliation' ? '#ea580c' : '#64748b', fontWeight: 700, cursor: 'pointer', fontSize: '0.95rem', display: 'flex', gap: '0.5rem', alignItems: 'center' }}>
          <Icons.Calculator size={18} /> EOD Till Reconciliation
        </button>
      </div>

      {isLoading ? <div>Loading records...</div> : (
        <>
          {activeTab === 'history' && (
            <div>
              {/* Comprehensive Filters Bar */}
              <div style={{ backgroundColor: 'white', padding: '1.25rem', borderRadius: '14px', border: '1px solid #e2e8f0', boxShadow: '0 2px 4px rgba(0,0,0,0.02)', marginBottom: '1.5rem' }}>
                <div style={{ display: 'flex', gap: '1rem', flexWrap: 'wrap', alignItems: 'center', marginBottom: '1rem' }}>
                  
                  {/* Search Bar */}
                  <div style={{ position: 'relative', flex: '1 1 260px' }}>
                    <Icons.Search size={18} color="#94a3b8" style={{ position: 'absolute', left: '1rem', top: '50%', transform: 'translateY(-50%)' }} />
                    <input
                      type="text"
                      placeholder="Search order #, customer, phone, table..."
                      value={searchQuery}
                      onChange={e => setSearchQuery(e.target.value)}
                      style={{
                        width: '100%',
                        padding: '0.75rem 1rem 0.75rem 2.6rem',
                        borderRadius: '8px',
                        border: '1px solid #cbd5e1',
                        outline: 'none',
                        boxSizing: 'border-box',
                        fontSize: '0.9rem'
                      }}
                    />
                    {searchQuery && (
                      <button
                        onClick={() => setSearchQuery('')}
                        style={{ position: 'absolute', right: '0.75rem', top: '50%', transform: 'translateY(-50%)', background: 'none', border: 'none', color: '#94a3b8', cursor: 'pointer' }}
                      >
                        <Icons.X size={16} />
                      </button>
                    )}
                  </div>

                  {/* Payment Method Filter */}
                  <div style={{ minWidth: '160px' }}>
                    <select
                      value={paymentFilter}
                      onChange={e => setPaymentFilter(e.target.value)}
                      style={{ width: '100%', padding: '0.75rem', borderRadius: '8px', border: '1px solid #cbd5e1', outline: 'none', backgroundColor: 'white', fontSize: '0.9rem', color: '#334155' }}
                    >
                      <option value="ALL">All Payments</option>
                      <option value="Cash">Cash</option>
                      <option value="Card">Card</option>
                      <option value="UPI">UPI / Digital</option>
                      <option value="Split">Split Payment</option>
                      <option value="Aggregator">Swiggy / Zomato</option>
                    </select>
                  </div>

                  {/* Order Type Filter */}
                  <div style={{ minWidth: '160px' }}>
                    <select
                      value={orderTypeFilter}
                      onChange={e => setOrderTypeFilter(e.target.value)}
                      style={{ width: '100%', padding: '0.75rem', borderRadius: '8px', border: '1px solid #cbd5e1', outline: 'none', backgroundColor: 'white', fontSize: '0.9rem', color: '#334155' }}
                    >
                      <option value="ALL">All Order Types</option>
                      <option value="Dine-In">Dine-In</option>
                      <option value="Takeaway">Takeaway</option>
                      <option value="Delivery">Delivery</option>
                      <option value="Swiggy">Swiggy</option>
                      <option value="Zomato">Zomato</option>
                    </select>
                  </div>

                  {/* Reset Button */}
                  {(searchQuery || dateFilter !== 'ALL' || paymentFilter !== 'ALL' || orderTypeFilter !== 'ALL' || selectedCustomDate) && (
                    <button
                      onClick={() => {
                        setSearchQuery('');
                        setDateFilter('ALL');
                        setPaymentFilter('ALL');
                        setOrderTypeFilter('ALL');
                        setSelectedCustomDate('');
                      }}
                      style={{
                        padding: '0.75rem 1rem',
                        borderRadius: '8px',
                        border: '1px solid #cbd5e1',
                        backgroundColor: '#f8fafc',
                        color: '#64748b',
                        fontWeight: 600,
                        fontSize: '0.85rem',
                        cursor: 'pointer',
                        display: 'flex',
                        alignItems: 'center',
                        gap: '0.4rem'
                      }}
                    >
                      <Icons.RotateCcw size={14} /> Reset Filters
                    </button>
                  )}
                </div>

                {/* Date Quick Filter Pills */}
                <div style={{ display: 'flex', gap: '0.5rem', flexWrap: 'wrap', alignItems: 'center', borderTop: '1px solid #f1f5f9', paddingTop: '0.85rem' }}>
                  <span style={{ fontSize: '0.8rem', fontWeight: 600, color: '#64748b', marginRight: '0.5rem' }}>Date Filter:</span>
                  {(['ALL', 'TODAY', 'YESTERDAY', 'WEEK', 'MONTH', 'CUSTOM'] as const).map(df => (
                    <button
                      key={df}
                      onClick={() => {
                        setDateFilter(df);
                        if (df === 'CUSTOM' && !selectedCustomDate) {
                          setSelectedCustomDate(getTodayISTDateString());
                        }
                      }}
                      style={{
                        padding: '0.4rem 0.85rem',
                        borderRadius: '6px',
                        fontSize: '0.8rem',
                        fontWeight: 600,
                        cursor: 'pointer',
                        border: '1px solid',
                        borderColor: dateFilter === df ? '#0284c7' : '#e2e8f0',
                        backgroundColor: dateFilter === df ? '#0284c7' : 'white',
                        color: dateFilter === df ? 'white' : '#64748b',
                        display: 'inline-flex',
                        alignItems: 'center',
                        gap: '4px'
                      }}
                    >
                      {df === 'CUSTOM' && <Icons.Calendar size={13} />}
                      {df === 'ALL' ? 'All Time' : (df === 'TODAY' ? 'Today' : (df === 'YESTERDAY' ? 'Yesterday' : (df === 'WEEK' ? 'Last 7 Days' : (df === 'MONTH' ? 'This Month' : 'Select Date'))))}
                    </button>
                  ))}
                </div>

                {/* Custom Single Date Picker */}
                {dateFilter === 'CUSTOM' && (
                  <div style={{
                    display: 'flex',
                    alignItems: 'center',
                    gap: '0.75rem',
                    flexWrap: 'wrap',
                    backgroundColor: '#f0f9ff',
                    padding: '0.65rem 1rem',
                    borderRadius: '8px',
                    border: '1px solid #bae6fd',
                    marginTop: '0.65rem'
                  }}>
                    <span style={{ fontSize: '0.85rem', fontWeight: 700, color: '#0369a1', display: 'flex', alignItems: 'center', gap: '6px' }}>
                      <Icons.Calendar size={15} /> Select Date:
                    </span>
                    <input
                      type="date"
                      value={selectedCustomDate}
                      onChange={e => setSelectedCustomDate(e.target.value)}
                      style={{
                        padding: '0.4rem 0.75rem',
                        borderRadius: '6px',
                        border: '1px solid #cbd5e1',
                        fontSize: '0.85rem',
                        fontWeight: 600,
                        color: '#0f172a',
                        backgroundColor: 'white',
                        outline: 'none',
                        cursor: 'pointer'
                      }}
                    />
                    <button
                      type="button"
                      onClick={() => setSelectedCustomDate(getTodayISTDateString())}
                      style={{
                        padding: '0.35rem 0.75rem',
                        borderRadius: '6px',
                        border: '1px solid #cbd5e1',
                        backgroundColor: 'white',
                        color: '#0284c7',
                        fontSize: '0.8rem',
                        fontWeight: 600,
                        cursor: 'pointer'
                      }}
                    >
                      Today
                    </button>
                    {selectedCustomDate && (
                      <button
                        type="button"
                        onClick={() => setSelectedCustomDate('')}
                        style={{
                          padding: '0.35rem 0.75rem',
                          borderRadius: '6px',
                          border: '1px solid #e2e8f0',
                          backgroundColor: 'white',
                          color: '#64748b',
                          fontSize: '0.8rem',
                          fontWeight: 600,
                          cursor: 'pointer'
                        }}
                      >
                        Clear
                      </button>
                    )}
                  </div>
                )}
              </div>

              {/* Invoices Table */}
              <div className="table-responsive" style={{ backgroundColor: 'white', borderRadius: '14px', border: '1px solid #e2e8f0', overflowX: 'auto', WebkitOverflowScrolling: 'touch', width: '100%', boxShadow: '0 2px 4px rgba(0,0,0,0.02)' }}>
                <table style={{ width: '100%', borderCollapse: 'collapse', minWidth: '750px' }}>
                  <thead>
                    <tr style={{ backgroundColor: '#f8fafc', textAlign: 'left', borderBottom: '1px solid #e2e8f0' }}>
                      <th style={{ padding: '1rem', fontSize: '0.75rem', fontWeight: 700, color: '#64748b', textTransform: 'uppercase' }}>ORDER ID</th>
                      <th style={{ padding: '1rem', fontSize: '0.75rem', fontWeight: 700, color: '#64748b', textTransform: 'uppercase' }}>TABLE NO</th>
                      <th style={{ padding: '1rem', fontSize: '0.75rem', fontWeight: 700, color: '#64748b', textTransform: 'uppercase' }}>TYPE</th>
                      <th style={{ padding: '1rem', fontSize: '0.75rem', fontWeight: 700, color: '#64748b', textTransform: 'uppercase' }}>TIME</th>
                      <th style={{ padding: '1rem', fontSize: '0.75rem', fontWeight: 700, color: '#64748b', textTransform: 'uppercase' }}>PAYMENT</th>
                      <th style={{ padding: '1rem', fontSize: '0.75rem', fontWeight: 700, color: '#64748b', textTransform: 'uppercase' }}>AMOUNT</th>
                      <th style={{ padding: '1rem', fontSize: '0.75rem', fontWeight: 700, color: '#64748b', textTransform: 'uppercase' }}>STATUS</th>
                      <th style={{ padding: '1rem', fontSize: '0.75rem', fontWeight: 700, color: '#64748b', textTransform: 'uppercase', textAlign: 'center' }}>ACTION</th>
                    </tr>
                  </thead>
                  <tbody>
                    {filteredOrders.map(ord => (
                      <tr key={ord.id} style={{ borderBottom: '1px solid #f1f5f9', cursor: 'pointer' }} onClick={() => setPreviewOrder(ord)}>
                        {/* 1. ORDER ID */}
                        <td style={{ padding: '1rem', fontWeight: 700, color: '#0284c7' }}>
                          <span style={{ backgroundColor: '#eff6ff', padding: '0.25rem 0.6rem', borderRadius: '6px', border: '1px solid #bfdbfe' }}>
                            #{ord.orderNumber}
                          </span>
                        </td>

                        {/* 2. TABLE NO */}
                        <td style={{ padding: '1rem' }}>
                          {(() => {
                            const tbl = resolveOrderTableName(ord, tables) || ord.tableName;
                            if (tbl) {
                              const cleanTbl = tbl.toLowerCase().startsWith('table') ? tbl : `Table ${tbl}`;
                              return (
                                <span style={{ fontWeight: 700, color: '#0f172a', fontSize: '0.85rem' }}>
                                  {cleanTbl}
                                </span>
                              );
                            }
                            return <span style={{ color: '#94a3b8', fontSize: '0.85rem' }}>—</span>;
                          })()}
                        </td>

                        {/* 3. TYPE */}
                        <td style={{ padding: '1rem' }}>
                          <span style={{
                            padding: '0.2rem 0.6rem',
                            borderRadius: '4px',
                            fontSize: '0.75rem',
                            fontWeight: 700,
                            backgroundColor: ord.orderType === 'Swiggy' ? '#fff7ed' : (ord.orderType === 'Zomato' ? '#fef2f2' : (ord.orderType === 'Delivery' ? '#eff6ff' : (ord.orderType === 'Takeaway' ? '#f8fafc' : '#eff6ff'))),
                            color: ord.orderType === 'Swiggy' ? '#ea580c' : (ord.orderType === 'Zomato' ? '#dc2626' : (ord.orderType === 'Delivery' ? '#2563eb' : (ord.orderType === 'Takeaway' ? '#475569' : '#1d4ed8'))),
                            border: `1px solid ${ord.orderType === 'Swiggy' ? '#fed7aa' : (ord.orderType === 'Zomato' ? '#fecaca' : (ord.orderType === 'Delivery' ? '#bfdbfe' : '#cbd5e1'))}`,
                            whiteSpace: 'nowrap'
                          }}>
                            {ord.orderType || 'Dine-In'}
                          </span>
                          {ord.customerName && (
                            <div style={{ fontSize: '0.75rem', color: '#64748b', marginTop: '4px' }}>
                              {ord.customerName} {ord.customerPhone ? `• ${ord.customerPhone}` : ''}
                              {ord.deliveryArea ? ` (${ord.deliveryArea})` : ''}
                            </div>
                          )}
                        </td>

                        {/* 3. TIME */}
                        <td style={{ padding: '1rem', color: '#64748b', fontSize: '0.85rem', whiteSpace: 'nowrap' }}>
                          {formatISTReceiptDateTime(ord.createdAt)}
                        </td>

                        {/* 4. PAYMENT */}
                        <td style={{ padding: '1rem' }}>
                          {(() => {
                            const isSplit = String(ord.paymentMethod || '').startsWith('Split');
                            return (
                              <span style={{
                                padding: '0.25rem 0.75rem',
                                borderRadius: '999px',
                                fontSize: '0.75rem',
                                backgroundColor: isSplit ? '#faf5ff' : ord.paymentMethod === 'Cash' ? '#f0fdf4' : (ord.paymentMethod === 'UPI' ? '#eff6ff' : '#f1f5f9'),
                                color: isSplit ? '#9333ea' : ord.paymentMethod === 'Cash' ? '#16a34a' : (ord.paymentMethod === 'UPI' ? '#0284c7' : '#475569'),
                                fontWeight: 700,
                                border: `1px solid ${isSplit ? '#e9d5ff' : ord.paymentMethod === 'Cash' ? '#bbf7d0' : (ord.paymentMethod === 'UPI' ? '#bfdbfe' : '#e2e8f0')}`,
                                display: 'inline-flex',
                                alignItems: 'center',
                                gap: '4px',
                                whiteSpace: 'nowrap'
                              }}>
                                {isSplit && <Icons.Split size={12} />}
                                {ord.paymentMethod || '—'}
                              </span>
                            );
                          })()}
                        </td>

                        {/* 5. AMOUNT */}
                        <td style={{ padding: '1rem', fontWeight: 800, color: '#0f172a', fontSize: '0.95rem', whiteSpace: 'nowrap' }}>
                          ₹{Number(ord.totalAmount || 0).toFixed(2)}
                        </td>

                        {/* 6. STATUS */}
                        <td style={{ padding: '1rem' }}>
                          {(() => {
                            const st = ord.status || 'Completed';
                            const isDone = st === 'Completed' || st === 'PAID';
                            const isParked = st === 'Parked';
                            const isCancel = st === 'Cancelled' || st === 'Voided';
                            return (
                              <span style={{
                                padding: '0.25rem 0.65rem',
                                borderRadius: '12px',
                                fontSize: '0.72rem',
                                fontWeight: 700,
                                backgroundColor: isDone ? '#ecfdf5' : isParked ? '#fff7ed' : isCancel ? '#fef2f2' : '#eff6ff',
                                color: isDone ? '#059669' : isParked ? '#ea580c' : isCancel ? '#dc2626' : '#2563eb',
                                border: `1px solid ${isDone ? '#a7f3d0' : isParked ? '#fed7aa' : isCancel ? '#fecaca' : '#bfdbfe'}`,
                                whiteSpace: 'nowrap'
                              }}>
                                {st}
                              </span>
                            );
                          })()}
                        </td>

                        {/* 8. ACTION */}
                        <td style={{ padding: '0.75rem 1rem', textAlign: 'center' }} onClick={e => e.stopPropagation()}>
                          <button
                            type="button"
                            title="Delete Order & Invoice"
                            onClick={(e) => handleDeleteOrder(ord, e)}
                            style={{
                              backgroundColor: '#fef2f2',
                              border: '1px solid #fecaca',
                              color: '#ef4444',
                              borderRadius: '6px',
                              padding: '0.35rem 0.65rem',
                              cursor: 'pointer',
                              display: 'inline-flex',
                              alignItems: 'center',
                              gap: '0.3rem',
                              fontSize: '0.75rem',
                              fontWeight: 600
                            }}
                          >
                            <Icons.Trash2 size={13} /> Delete
                          </button>
                        </td>
                      </tr>
                    ))}
                    {filteredOrders.length === 0 && (
                      <tr>
                        <td colSpan={8} style={{ padding: '3.5rem 1rem', textAlign: 'center', color: '#94a3b8' }}>
                          <Icons.SearchX size={44} color="#cbd5e1" style={{ marginBottom: '0.75rem' }} />
                          <div style={{ fontWeight: 600, fontSize: '1rem', color: '#475569' }}>No invoices match your selected filters.</div>
                          <p style={{ margin: '0.35rem 0 0 0', fontSize: '0.85rem' }}>Try clearing your search query or selecting a different date range.</p>
                        </td>
                      </tr>
                    )}
                  </tbody>
                </table>
              </div>
            </div>
          )}

          {activeTab === 'reconciliation' && (
            <EODReconciliation
              orders={orders}
              purchases={purchases}
              settings={settings}
              onRefreshData={fetchData}
            />
          )}
        </>
      )}

      {/* Advanced Billing Preview Modal */}
      {previewOrder && (
        <div style={{
          position: 'fixed',
          inset: 0,
          backgroundColor: 'rgba(15, 23, 42, 0.65)',
          backdropFilter: 'blur(3px)',
          zIndex: 2000,
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          padding: '1rem',
          boxSizing: 'border-box'
        }}>
          <div style={{
            backgroundColor: 'white',
            borderRadius: '16px',
            width: '100%',
            maxWidth: '520px',
            boxShadow: '0 20px 25px -5px rgba(0,0,0,0.2), 0 10px 10px -5px rgba(0,0,0,0.1)',
            overflow: 'hidden',
            maxHeight: '92vh',
            display: 'flex',
            flexDirection: 'column'
          }}>
            {/* Header */}
            <div style={{
              padding: '1.25rem 1.5rem',
              backgroundColor: '#0f172a',
              color: 'white',
              display: 'flex',
              justifyContent: 'space-between',
              alignItems: 'center'
            }}>
              <div>
                <span style={{ fontSize: '0.75rem', textTransform: 'uppercase', letterSpacing: '0.05em', color: '#94a3b8', fontWeight: 700 }}>
                  Billing & Invoice Preview
                </span>
                <h3 style={{ margin: '0.2rem 0 0 0', fontSize: '1.25rem', fontWeight: 800 }}>
                  Order #{previewOrder.orderNumber}
                </h3>
              </div>
              <button
                onClick={() => setPreviewOrder(null)}
                style={{
                  background: 'none',
                  border: 'none',
                  color: '#94a3b8',
                  cursor: 'pointer',
                  padding: '0.4rem',
                  borderRadius: '6px'
                }}
              >
                <Icons.X size={20} />
              </button>
            </div>

            {/* Receipt Preview Scrollable Canvas */}
            <div style={{ padding: '1.5rem', overflowY: 'auto', backgroundColor: '#f8fafc' }}>
              <div style={{
                backgroundColor: 'white',
                borderRadius: '12px',
                padding: '1.25rem',
                border: '1px solid #e2e8f0',
                boxShadow: '0 4px 6px -1px rgba(0,0,0,0.05)',
                maxWidth: '360px',
                margin: '0 auto'
              }}>
                {/* 1. Store Header - Moved closer to top, bold & prominent */}
                <div style={{ textAlign: 'center', borderBottom: '1px dashed #cbd5e1', paddingBottom: '0.75rem', marginBottom: '0.75rem' }}>
                  <h2 style={{ margin: '0 0 0.2rem 0', fontSize: '1.35rem', fontWeight: 900, color: '#0f172a', textTransform: 'uppercase', letterSpacing: '0.5px', lineHeight: '1.2' }}>
                    {settings?.storeName || 'BilliPoP POS'}
                  </h2>
                  {settings?.address && (
                    <p style={{ margin: '0 0 0.2rem 0', fontSize: '0.8rem', color: '#475569', lineHeight: '1.3' }}>
                      {settings.address}
                    </p>
                  )}
                  {settings?.gstNumber && (
                    <p style={{ margin: '0 0 0.2rem 0', fontSize: '0.75rem', fontWeight: 700, color: '#334155' }}>
                      GSTIN: {settings.gstNumber}
                    </p>
                  )}
                  <div style={{ marginTop: '0.4rem', display: 'flex', justifyContent: 'center', gap: '0.4rem', flexWrap: 'wrap' }}>
                    <span style={{
                      padding: '0.2rem 0.55rem',
                      borderRadius: '4px',
                      fontSize: '0.72rem',
                      fontWeight: 700,
                      backgroundColor: previewOrder.orderType === 'Swiggy' ? '#fff7ed' : (previewOrder.orderType === 'Zomato' ? '#fef2f2' : (previewOrder.orderType === 'Delivery' ? '#eff6ff' : '#f1f5f9')),
                      color: previewOrder.orderType === 'Swiggy' ? '#ea580c' : (previewOrder.orderType === 'Zomato' ? '#dc2626' : (previewOrder.orderType === 'Delivery' ? '#2563eb' : '#334155'))
                    }}>
                      {previewOrder.orderType} {previewOrder.tableName ? `• ${previewOrder.tableName}` : ''}
                    </span>
                    <span style={{ padding: '0.2rem 0.55rem', borderRadius: '4px', fontSize: '0.72rem', fontWeight: 700, backgroundColor: '#dcfce7', color: '#16a34a' }}>
                      PAID • {previewOrder.paymentMethod}
                    </span>
                  </div>
                </div>

                {/* Delivery Customer Details if applicable */}
                {previewOrder.orderType === 'Delivery' && (
                  <div style={{ backgroundColor: '#f8fafc', padding: '0.65rem', borderRadius: '6px', marginBottom: '0.75rem', fontSize: '0.78rem', color: '#334155', border: '1px dashed #cbd5e1' }}>
                    <div style={{ fontWeight: 700 }}>Customer: {previewOrder.customerName || 'N/A'} ({previewOrder.customerPhone || 'N/A'})</div>
                    {previewOrder.deliveryAddress && <div>Address: {previewOrder.deliveryAddress}{previewOrder.deliveryArea ? `, ${previewOrder.deliveryArea}` : ''}</div>}
                    {previewOrder.deliveryStaffName && <div>Assigned Rider: {previewOrder.deliveryStaffName}</div>}
                  </div>
                )}

                {/* Bill details and Centered Date & Time */}
                <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: '0.8rem', fontWeight: 700, color: '#1e293b', marginBottom: '0.25rem' }}>
                  <span>Bill #{previewOrder.orderNumber}</span>
                  <span>{previewOrder.orderType}</span>
                </div>
                <div style={{ textAlign: 'center', fontSize: '0.75rem', color: '#64748b', marginBottom: '0.75rem', borderBottom: '1px dashed #cbd5e1', paddingBottom: '0.5rem' }}>
                  {formatISTReceiptDateTime(previewOrder.createdAt)}
                </div>

                {/* Line Items Table: ITEM left, AMOUNT right */}
                <table style={{ width: '100%', borderCollapse: 'collapse', marginBottom: '0.75rem', fontSize: '0.82rem' }}>
                  <thead>
                    <tr style={{ borderBottom: '1px dashed #cbd5e1', color: '#475569', fontSize: '0.75rem' }}>
                      <th style={{ padding: '0.35rem 0', textAlign: 'left', fontWeight: 700, letterSpacing: '0.5px' }}>ITEM</th>
                      <th style={{ padding: '0.35rem 0', textAlign: 'right', fontWeight: 700, letterSpacing: '0.5px' }}>AMOUNT</th>
                    </tr>
                  </thead>
                  <tbody>
                    {previewOrder.items && previewOrder.items.map((item: any, idx: number) => (
                      <tr key={idx} style={{ borderBottom: '1px dashed #f1f5f9' }}>
                        <td style={{ padding: '0.4rem 0', fontWeight: 500, color: '#1e293b', textAlign: 'left' }}>
                          {item.quantity}x {item.dish?.name || item.name || 'Item'}
                        </td>
                        <td style={{ padding: '0.4rem 0', textAlign: 'right', fontWeight: 600, color: '#0f172a', whiteSpace: 'nowrap' }}>
                          ₹{((item.price || 0) * (item.quantity || 1)).toFixed(2)}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>

                {/* Subtotals & Taxes */}
                {(() => {
                  const prevTax = previewOrder.taxApplied || 0;
                  const prevDisc = previewOrder.discountAmount || previewOrder.discountApplied || 0;
                  const prevSub = (previewOrder.totalAmount || 0) - prevTax + prevDisc;
                  const cRate = settings?.cgstRate !== undefined ? Number(settings.cgstRate) : ((settings?.defaultTaxRate ?? settings?.taxRate ?? 5.0) / 2);
                  const sRate = settings?.sgstRate !== undefined ? Number(settings.sgstRate) : ((settings?.defaultTaxRate ?? settings?.taxRate ?? 5.0) / 2);
                  const sumR = (cRate + sRate) || 5.0;
                  const cgstPart = prevTax > 0 ? (prevTax * (cRate / sumR)) : 0;
                  const sgstPart = prevTax > 0 ? (prevTax * (sRate / sumR)) : 0;
                  return (
                    <div style={{ borderTop: '1px dashed #cbd5e1', paddingTop: '0.65rem', display: 'flex', flexDirection: 'column', gap: '0.3rem', fontSize: '0.82rem' }}>
                      <div style={{ display: 'flex', justifyContent: 'space-between', color: '#475569' }}>
                        <span>Subtotal</span>
                        <span style={{ fontWeight: 600 }}>₹{prevSub.toFixed(2)}</span>
                      </div>
                      {prevDisc > 0 && (
                        <div style={{ display: 'flex', justifyContent: 'space-between', color: '#16a34a' }}>
                          <span>Discount</span>
                          <span style={{ fontWeight: 600 }}>-₹{prevDisc.toFixed(2)}</span>
                        </div>
                      )}
                      <div style={{ display: 'flex', justifyContent: 'space-between', color: '#475569' }}>
                        <span>CGST ({cRate}%)</span>
                        <span style={{ fontWeight: 600 }}>₹{cgstPart.toFixed(2)}</span>
                      </div>
                      <div style={{ display: 'flex', justifyContent: 'space-between', color: '#475569' }}>
                        <span>SGST ({sRate}%)</span>
                        <span style={{ fontWeight: 600 }}>₹{sgstPart.toFixed(2)}</span>
                      </div>

                      {/* Grand Total - Prominent Centered Section */}
                      <div style={{
                        borderTop: '1.5px solid #0f172a',
                        borderBottom: '1.5px solid #0f172a',
                        padding: '0.65rem 0',
                        marginTop: '0.4rem',
                        textAlign: 'center'
                      }}>
                        <div style={{ fontSize: '0.75rem', fontWeight: 800, color: '#475569', letterSpacing: '1px', textTransform: 'uppercase' }}>
                          TOTAL AMOUNT
                        </div>
                        <div style={{ fontSize: '1.45rem', fontWeight: 900, color: '#0f172a', lineHeight: '1.15', marginTop: '0.15rem' }}>
                          ₹{(previewOrder.totalAmount || 0).toFixed(2)}
                        </div>
                      </div>
                    </div>
                  );
                })()}

                {/* Footer: Centered Thank you & Powered by BilliPoP */}
                <div style={{ textAlign: 'center', marginTop: '1rem', paddingTop: '0.5rem', color: '#64748b', fontSize: '0.75rem' }}>
                  <p style={{ margin: '0 0 0.2rem 0', fontWeight: 700, color: '#334155' }}>{settings?.receiptFooter || 'Thank you for dining with us!'}</p>
                  <p style={{ margin: 0, color: '#94a3b8', fontSize: '0.7rem' }}>Powered by BilliPoP</p>
                </div>
              </div>
            </div>

            {/* Modal Actions */}
            <div style={{ padding: '1rem 1.5rem', backgroundColor: 'white', borderTop: '1px solid #e2e8f0', display: 'flex', gap: '0.75rem', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap' }}>
              <button
                type="button"
                onClick={() => handleCopySummary(previewOrder)}
                style={{
                  display: 'flex',
                  alignItems: 'center',
                  gap: '0.4rem',
                  padding: '0.65rem 1rem',
                  borderRadius: '8px',
                  backgroundColor: '#f1f5f9',
                  border: '1px solid #cbd5e1',
                  color: '#475569',
                  fontWeight: 600,
                  fontSize: '0.85rem',
                  cursor: 'pointer'
                }}
              >
                <Icons.Copy size={16} /> Copy Summary
              </button>
              <div style={{ display: 'flex', gap: '0.75rem', alignItems: 'center' }}>
                <button
                  type="button"
                  onClick={() => handleDeleteOrder(previewOrder)}
                  style={{
                    display: 'flex',
                    alignItems: 'center',
                    gap: '0.4rem',
                    padding: '0.65rem 1rem',
                    borderRadius: '8px',
                    backgroundColor: '#fef2f2',
                    border: '1px solid #fecaca',
                    color: '#dc2626',
                    fontWeight: 600,
                    fontSize: '0.85rem',
                    cursor: 'pointer'
                  }}
                >
                  <Icons.Trash2 size={16} /> Delete Invoice
                </button>
                <button
                  type="button"
                  onClick={() => setPreviewOrder(null)}
                  style={{
                    padding: '0.65rem 1.25rem',
                    borderRadius: '8px',
                    border: '1px solid #cbd5e1',
                    backgroundColor: 'white',
                    color: '#475569',
                    fontWeight: 600,
                    cursor: 'pointer'
                  }}
                >
                  Close
                </button>
                <button
                  type="button"
                  onClick={() => handlePrint(previewOrder)}
                  style={{
                    display: 'flex',
                    alignItems: 'center',
                    gap: '0.5rem',
                    padding: '0.65rem 1.5rem',
                    borderRadius: '8px',
                    backgroundColor: '#0284c7',
                    border: 'none',
                    color: 'white',
                    fontWeight: 700,
                    cursor: 'pointer',
                    boxShadow: '0 2px 4px rgba(2,132,199,0.2)'
                  }}
                >
                  <Icons.Printer size={16} /> Print Bill
                </button>
              </div>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
