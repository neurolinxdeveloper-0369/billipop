import { useState, useEffect } from 'react';
import { apiFetch } from '../../api';
import * as Icons from 'lucide-react';
import {
  isTodayIST,
  isThisWeekIST,
  isThisMonthIST,
  formatISTReceiptDateTime,
  isEligibleRevenueOrder,
  getISTDateString,
  getTodayISTDateString,
  isUnwantedTestOrder,
  purgeUnwantedOrdersFromStorage
} from '../../utils/dateUtils';

export default function Reports() {
  const [orders, setOrders] = useState<any[]>([]);
  const [productionLogs, setProductionLogs] = useState<any[]>([]);
  const [ingredients, setIngredients] = useState<any[]>([]);
  const [isLoading, setIsLoading] = useState(true);
  const [reportType, setReportType] = useState('sales_summary');
  const [dateRange, setDateRange] = useState('this_month');
  const [selectedCustomDate, setSelectedCustomDate] = useState('');
  const [previewOrder, setPreviewOrder] = useState<any | null>(null);
  const [settings, setSettings] = useState<any>(() => {
    try {
      const cached = localStorage.getItem('pos_store_settings');
      return cached ? JSON.parse(cached) : null;
    } catch { return null; }
  });
  const [tables, setTables] = useState<any[]>(() => {
    try {
      const cached = localStorage.getItem('pos_restaurant_tables');
      return cached ? JSON.parse(cached) : [];
    } catch { return []; }
  });

  // Helper to reliably resolve table name
  const resolveOrderTableName = (ord: any, tablesList?: any[]): string | null => {
    if (!ord) return null;

    // 1. Direct tableName string if valid
    if (ord.tableName && typeof ord.tableName === 'string' && ord.tableName.trim()) {
      const t = ord.tableName.trim();
      if (!t.toLowerCase().includes('unmapped')) {
        return t.toLowerCase().startsWith('table') ? t : `Table ${t}`;
      }
    }

    // 2. restaurantTable nested object from backend
    if (ord.restaurantTable) {
      const rt = ord.restaurantTable;
      if (rt.tableName && typeof rt.tableName === 'string' && rt.tableName.trim() && !rt.tableName.toLowerCase().includes('unmapped')) {
        const s = rt.tableName.trim();
        return s.toLowerCase().startsWith('table') ? s : `Table ${s}`;
      }
      if (rt.position) {
        return `Table ${rt.position}`;
      }
      if (rt.id && tablesList && tablesList.length > 0) {
        const match = tablesList.find((tb: any) => tb.id === rt.id || String(tb.id) === String(rt.id));
        if (match) {
          if (match.tableName && !match.tableName.toLowerCase().includes('unmapped')) {
            const s = match.tableName.trim();
            return s.toLowerCase().startsWith('table') ? s : `Table ${s}`;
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
        const s = t.trim();
        return s.toLowerCase().startsWith('table') ? s : `Table ${s}`;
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
            const s = match.tableName.trim();
            return s.toLowerCase().startsWith('table') ? s : `Table ${s}`;
          }
          return `Table ${match.position || match.id}`;
        }
      }
      return `Table ${tblId}`;
    }

    // 6. Check notes if mentions table
    if (ord.notes && typeof ord.notes === 'string') {
      const match = ord.notes.match(/table\s*[:#-]?\s*(\w+)/i);
      if (match && match[1]) {
        return `Table ${match[1]}`;
      }
    }

    return null;
  };
  
  const fetchOrders = () => {
    setIsLoading(true);
    purgeUnwantedOrdersFromStorage();
    Promise.all([
      apiFetch('/api/pos/orders/all').then(res => res.ok ? res.json() : []).catch(() => []),
      apiFetch('/api/settings').then(res => res.ok ? res.json() : null).catch(() => null),
      apiFetch('/api/pos/tables').then(res => res.ok ? res.json() : []).catch(() => []),
      Promise.resolve([]),
      Promise.resolve([])
    ])
      .then(([data, sets, tblData, prodData, ingData]) => {
        let currentTables = tables;
        if (Array.isArray(tblData) && tblData.length > 0) {
          setTables(tblData);
          currentTables = tblData;
          try { localStorage.setItem('pos_restaurant_tables', JSON.stringify(tblData)); } catch {}
        }

        if (Array.isArray(prodData)) {
          setProductionLogs(prodData);
        }
        if (Array.isArray(ingData)) {
          setIngredients(ingData);
        }

        const filteredServerData = Array.isArray(data)
          ? data.filter((o: any) => !isUnwantedTestOrder(o))
          : [];

        const allOrders: any[] = [...filteredServerData];
        try {
          const cached = localStorage.getItem('pos_recent_orders');
          if (cached) {
            const parsed = JSON.parse(cached);
            if (Array.isArray(parsed)) {
              const cleaned = parsed.filter((loc: any) => !isUnwantedTestOrder(loc));
              localStorage.setItem('pos_recent_orders', JSON.stringify(cleaned));
              cleaned.forEach((loc: any) => {
                if (!allOrders.some((o: any) => o.orderNumber === loc.orderNumber || o.id === loc.id)) {
                  allOrders.push(loc);
                }
              });
            }
          }
        } catch {}

        const normalizedOrders = allOrders.map((ord: any) => {
          const resolved = resolveOrderTableName(ord, currentTables);
          return {
            ...ord,
            tableName: resolved || ord.tableName || null
          };
        });

        setOrders(normalizedOrders.filter((o: any) => isEligibleRevenueOrder(o) && !isUnwantedTestOrder(o)));
        if (sets) {
          setSettings(sets);
          try { localStorage.setItem('pos_store_settings', JSON.stringify(sets)); } catch {}
        }
        setIsLoading(false);
      })
      .catch(e => { console.error(e); setIsLoading(false); });
  };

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
          .divider {
            border-top: 1px dashed #000000;
            margin: 6px 0;
            width: 100%;
          }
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
          .totals-section {
            margin-top: 4px;
            font-size: 12px;
          }
          .totals-section .totals-row {
            display: flex;
            justify-content: space-between;
            margin: 2px 0;
          }
          .totals-section .grand-total-box {
            border-top: 1.5px solid #000000;
            border-bottom: 1.5px solid #000000;
            padding: 5px 0;
            margin: 6px 0;
            text-align: center;
          }
          .grand-total-box .total-label {
            font-size: 11px;
            font-weight: 800;
            letter-spacing: 1px;
            text-transform: uppercase;
          }
          .grand-total-box .total-val {
            font-size: 20px;
            font-weight: 900;
            margin-top: 2px;
          }
          .footer {
            text-align: center;
            margin-top: 8px;
            font-size: 11px;
            line-height: 1.3;
          }
        </style>
      </head>
      <body>
        <div class="receipt-container">
          <div class="header">
            <h1>${printStoreName}</h1>
            ${printAddress ? `<div class="location">${printAddress}</div>` : ''}
            ${printGst ? `<div class="gst">GSTIN: ${printGst}</div>` : ''}
          </div>
          <div class="divider"></div>
          <div class="order-meta">
            <div class="bill-row">
              <span>Bill #${order.orderNumber}</span>
              <span>${(order.tableName || resolveOrderTableName(order, tables)) ? `${order.tableName || resolveOrderTableName(order, tables)} • ` : ''}${order.orderType || 'Dine In'}</span>
            </div>
            <div class="date-row">${formatISTReceiptDateTime(order.isoDate || order.createdAt)}</div>
          </div>
          <div class="divider"></div>
          <table class="items-table">
            <thead>
              <tr>
                <th style="text-align: left;">ITEM</th>
                <th style="text-align: right;">AMOUNT</th>
              </tr>
            </thead>
            <tbody>
              ${itemsHtml}
            </tbody>
          </table>
          <div class="divider"></div>
          <div class="totals-section">
            <div class="totals-row">
              <span>Subtotal:</span>
              <span>${printCurrency}${subtotalCalc.toFixed(2)}</span>
            </div>
            ${discountCalc > 0 ? `
              <div class="totals-row" style="color: #16a34a;">
                <span>Discount:</span>
                <span>-${printCurrency}${discountCalc.toFixed(2)}</span>
              </div>
            ` : ''}
            <div class="totals-row">
              <span>CGST (${cRate}%):</span>
              <span>${printCurrency}${cgstVal.toFixed(2)}</span>
            </div>
            <div class="totals-row">
              <span>SGST (${sRate}%):</span>
              <span>${printCurrency}${sgstVal.toFixed(2)}</span>
            </div>
            <div class="grand-total-box">
              <div class="total-label">TOTAL AMOUNT</div>
              <div class="total-val">${printCurrency}${Number(order.totalAmount || 0).toFixed(2)}</div>
            </div>
            <div class="totals-row" style="font-weight: 700; margin-top: 4px;">
              <span>Payment Mode:</span>
              <span>${order.paymentMethod || 'Paid'}</span>
            </div>
          </div>
          <div class="divider"></div>
          <div class="footer">
            <p style="margin: 0; font-weight: 700;">${printFooter}</p>
            <p style="margin: 3px 0 0 0; font-size: 9px; color: #555555;">Powered by BilliPoP</p>
          </div>
        </div>
      </body>
      </html>
    `;

    // 1. Android native printer support
    try {
      const bridge = (window as any).BilliPoPPrinter;
      if (bridge?.printBill || bridge?.printCustomerBill) {
        bridge.printBill(JSON.stringify({
          storeName: printStoreName,
          address: printAddress,
          gstNumber: printGst,
          billNo: order.orderNumber,
          dateTime: formatISTReceiptDateTime(order.isoDate || order.createdAt),
          currency: printCurrency,
          subtotal: subtotalCalc,
          discount: discountCalc,
          tax: totTax,
          cgst: cgstVal,
          cgstRate: cRate,
          sgst: sgstVal,
          sgstRate: sRate,
          total: Number(order.totalAmount || 0),
          paymentMode: order.paymentMethod || 'Cash',
          items: (order.items || []).map((it: any) => ({
            name: it.dish?.name || it.name || 'Item',
            quantity: it.quantity || 1,
            price: it.price || 0
          }))
        }));
        return;
      }
    } catch (e) {}

    // 2. Standard Web iframe print
    const printFrame = document.createElement('iframe');
    printFrame.style.position = 'fixed';
    printFrame.style.right = '0';
    printFrame.style.bottom = '0';
    printFrame.style.width = '0';
    printFrame.style.height = '0';
    printFrame.style.border = '0';
    document.body.appendChild(printFrame);

    const doc = printFrame.contentWindow?.document;
    if (doc) {
      doc.open();
      doc.write(html);
      doc.close();
      printFrame.contentWindow?.focus();
      setTimeout(() => {
        printFrame.contentWindow?.print();
        setTimeout(() => {
          document.body.removeChild(printFrame);
        }, 1000);
      }, 300);
    }
  };

  useEffect(() => {
    fetchOrders();
    const handleBranchChange = () => fetchOrders();
    window.addEventListener('branch_changed', handleBranchChange);
    return () => window.removeEventListener('branch_changed', handleBranchChange);
  }, []);

  // Filter orders by date range in Asia/Kolkata (IST)
  const safeOrders = Array.isArray(orders) ? orders.filter(o => !isUnwantedTestOrder(o)) : [];
  const filteredOrders = safeOrders.filter(o => {
    const orderDate = o.isoDate || o.createdAt;
    if (!orderDate) return false;
    if (!isEligibleRevenueOrder(o)) return false;
    
    if (dateRange === 'today') {
      return isTodayIST(orderDate);
    } else if (dateRange === 'this_week') {
      return isThisWeekIST(orderDate);
    } else if (dateRange === 'this_month') {
      return isThisMonthIST(orderDate);
    } else if (dateRange === 'custom') {
      if (!selectedCustomDate) return true;
      const orderDateStr = getISTDateString(orderDate);
      return orderDateStr === selectedCustomDate;
    }
    return true; // all_time
  });

  const filteredProductionLogs = (Array.isArray(productionLogs) ? productionLogs : []).filter(p => {
    if (!p.createdAt) return true;
    if (dateRange === 'today') return isTodayIST(p.createdAt);
    if (dateRange === 'this_week') return isThisWeekIST(p.createdAt);
    if (dateRange === 'this_month') return isThisMonthIST(p.createdAt);
    if (dateRange === 'custom') {
      if (!selectedCustomDate) return true;
      return getISTDateString(p.createdAt) === selectedCustomDate;
    }
    return true;
  });

  // Calculate payment method breakdown (including components inside split payments)
  let totalCash = 0;
  let totalUpi = 0;
  let totalCard = 0;
  let splitOrdersCount = 0;
  let splitOrdersAmount = 0;
  let cashOrdersCount = 0;
  let upiOrdersCount = 0;
  let cardOrdersCount = 0;

  filteredOrders.forEach(o => {
    const pm = String(o.paymentMethod || '').trim();
    const amt = Number(o.totalAmount || 0);

    if (pm.startsWith('Split')) {
      splitOrdersCount++;
      splitOrdersAmount += amt;
      const cashMatch = pm.match(/Cash:\s*₹?([0-9.]+)/i);
      const upiMatch = pm.match(/UPI:\s*₹?([0-9.]+)/i);
      const cardMatch = pm.match(/Card:\s*₹?([0-9.]+)/i);

      if (cashMatch) {
        totalCash += parseFloat(cashMatch[1]) || 0;
        cashOrdersCount++;
      }
      if (upiMatch) {
        totalUpi += parseFloat(upiMatch[1]) || 0;
        upiOrdersCount++;
      }
      if (cardMatch) {
        totalCard += parseFloat(cardMatch[1]) || 0;
        cardOrdersCount++;
      }
    } else if (pm.toLowerCase().includes('cash')) {
      totalCash += amt;
      cashOrdersCount++;
    } else if (pm.toLowerCase().includes('card')) {
      totalCard += amt;
      cardOrdersCount++;
    } else if (pm.toLowerCase().includes('upi')) {
      totalUpi += amt;
      upiOrdersCount++;
    } else {
      totalUpi += amt; // Default digital
      upiOrdersCount++;
    }
  });

  const totalFilteredRevenue = filteredOrders.reduce((sum, o) => sum + (Number(o.totalAmount) || 0), 0);

  const exportToCSV = () => {
    let csvContent = "data:text/csv;charset=utf-8,";
    
    if (reportType === 'sales_summary') {
      csvContent += "Order No,Table No,Date,Type,Payment,Subtotal,Tax,Total\n";
      filteredOrders.forEach(o => {
        const subtotal = o.totalAmount - (o.taxApplied || 0);
        const tbl = o.tableName || resolveOrderTableName(o, tables) || '—';
        csvContent += `${o.orderNumber},${tbl},${formatISTReceiptDateTime(o.isoDate || o.createdAt)},${o.orderType},${o.paymentMethod},${subtotal.toFixed(2)},${(o.taxApplied || 0).toFixed(2)},${o.totalAmount.toFixed(2)}\n`;
      });
    } else if (reportType === 'payment_breakdown') {
      csvContent += "Payment Method,Transactions,Total Amount,Revenue Share\n";
      csvContent += `Cash,${cashOrdersCount},${totalCash.toFixed(2)},${totalFilteredRevenue > 0 ? ((totalCash / totalFilteredRevenue) * 100).toFixed(1) : 0}%\n`;
      csvContent += `UPI,${upiOrdersCount},${totalUpi.toFixed(2)},${totalFilteredRevenue > 0 ? ((totalUpi / totalFilteredRevenue) * 100).toFixed(1) : 0}%\n`;
      csvContent += `Card,${cardOrdersCount},${totalCard.toFixed(2)},${totalFilteredRevenue > 0 ? ((totalCard / totalFilteredRevenue) * 100).toFixed(1) : 0}%\n`;
      csvContent += `Split Payment Orders,${splitOrdersCount},${splitOrdersAmount.toFixed(2)},${totalFilteredRevenue > 0 ? ((splitOrdersAmount / totalFilteredRevenue) * 100).toFixed(1) : 0}%\n`;
      csvContent += `Total Sales,${filteredOrders.length},${totalFilteredRevenue.toFixed(2)},100%\n`;
    } else if (reportType === 'item_sales') {
      csvContent += "Item Name,Quantity Sold,Revenue Generated\n";
      const itemMap: Record<string, {qty: number, rev: number}> = {};
      filteredOrders.forEach(o => {
        o.items?.forEach((item: any) => {
          const name = item.dish?.name || item.name || 'Unknown';
          if (!itemMap[name]) itemMap[name] = { qty: 0, rev: 0 };
          itemMap[name].qty += item.quantity;
          itemMap[name].rev += (item.quantity * item.price);
        });
      });
      Object.entries(itemMap).forEach(([name, stats]) => {
        csvContent += `"${name}",${stats.qty},${stats.rev.toFixed(2)}\n`;
      });
    } else if (reportType === 'tax_report') {
      csvContent += "Order No,Total Sales,Tax Collected\n";
      filteredOrders.forEach(o => {
        csvContent += `${o.orderNumber},${o.totalAmount.toFixed(2)},${(o.taxApplied || 0).toFixed(2)}\n`;
      });
    } else if (reportType === 'production_report') {
      csvContent += "Production Code,Date,Dish Name,Planned Qty,Actual Yield,Loss,Batch Cost,Chef\n";
      filteredProductionLogs.forEach(p => {
        csvContent += `${p.productionCode || ''},${p.createdAt ? new Date(p.createdAt).toLocaleDateString('en-IN') : ''},"${p.dishName || ''}",${p.plannedQuantity || 0} ${p.unit || ''},${p.actualQuantity || 0} ${p.unit || ''},${p.productionLoss || 0} ${p.unit || ''},${Number(p.totalCost || 0).toFixed(2)},"${p.producedBy || ''}"\n`;
      });
    } else if (reportType === 'inventory_valuation') {
      csvContent += "Raw Material,Current Stock,Unit,Min Stock Level,Avg Unit Cost,Valuation,Status\n";
      (Array.isArray(ingredients) ? ingredients : []).forEach(i => {
        const val = (i.currentStock || 0) * (i.costPerUnit || 0);
        const st = (i.currentStock || 0) <= 0 ? 'Out of Stock' : ((i.currentStock || 0) < (i.minimumStockLevel || 0) ? 'Low Stock' : 'Optimal');
        csvContent += `"${i.name || ''}",${i.currentStock || 0},${i.unit || ''},${i.minimumStockLevel || 0},${Number(i.costPerUnit || 0).toFixed(2)},${val.toFixed(2)},${st}\n`;
      });
    }

    const encodedUri = encodeURI(csvContent);
    const link = document.createElement("a");
    link.setAttribute("href", encodedUri);
    link.setAttribute("download", `restaurant_report_${reportType}_${new Date().getTime()}.csv`);
    document.body.appendChild(link);
    link.click();
    document.body.removeChild(link);
  };

  return (
    <div style={{ padding: '2rem', maxWidth: '1200px', margin: '0 auto', fontFamily: 'Inter, sans-serif' }}>
      <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: '1.5rem' }}>
        <div>
          <h2 style={{ margin: 0, color: '#0f172a', fontWeight: 800 }}>Advanced Reporting Engine</h2>
          <p style={{ color: '#64748b', margin: '4px 0 0 0', fontSize: '0.9rem' }}>
            Generate, filter, and export daily and monthly revenue reports with payment breakdowns.
          </p>
        </div>
      </div>

      {/* KPI Cards: Sales Breakdown by Payment Method */}
      <div style={{
        display: 'grid',
        gridTemplateColumns: 'repeat(auto-fit, minmax(200px, 1fr))',
        gap: '1rem',
        marginBottom: '1.5rem'
      }}>
        {/* Total Revenue */}
        <div style={{ backgroundColor: 'white', padding: '1.25rem', borderRadius: '12px', border: '1px solid #e2e8f0', boxShadow: '0 1px 3px rgba(0,0,0,0.05)' }}>
          <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', marginBottom: '0.5rem' }}>
            <span style={{ fontSize: '0.8rem', fontWeight: 600, color: '#64748b', textTransform: 'uppercase' }}>Net Revenue</span>
            <div style={{ width: '32px', height: '32px', borderRadius: '8px', backgroundColor: '#ecfdf5', color: '#059669', display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
              <Icons.TrendingUp size={16} />
            </div>
          </div>
          <div style={{ fontSize: '1.4rem', fontWeight: 800, color: '#0f172a' }}>₹{totalFilteredRevenue.toFixed(2)}</div>
          <span style={{ fontSize: '0.75rem', color: '#64748b' }}>{filteredOrders.length} completed orders</span>
        </div>

        {/* Cash Sales */}
        <div style={{ backgroundColor: 'white', padding: '1.25rem', borderRadius: '12px', border: '1px solid #e2e8f0', boxShadow: '0 1px 3px rgba(0,0,0,0.05)' }}>
          <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', marginBottom: '0.5rem' }}>
            <span style={{ fontSize: '0.8rem', fontWeight: 600, color: '#64748b', textTransform: 'uppercase' }}>Cash Sales</span>
            <div style={{ width: '32px', height: '32px', borderRadius: '8px', backgroundColor: '#f0fdf4', color: '#16a34a', display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
              <Icons.Banknote size={16} />
            </div>
          </div>
          <div style={{ fontSize: '1.4rem', fontWeight: 800, color: '#16a34a' }}>₹{totalCash.toFixed(2)}</div>
          <span style={{ fontSize: '0.75rem', color: '#64748b' }}>{cashOrdersCount} txns (incl. split cash)</span>
        </div>

        {/* UPI Sales */}
        <div style={{ backgroundColor: 'white', padding: '1.25rem', borderRadius: '12px', border: '1px solid #e2e8f0', boxShadow: '0 1px 3px rgba(0,0,0,0.05)' }}>
          <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', marginBottom: '0.5rem' }}>
            <span style={{ fontSize: '0.8rem', fontWeight: 600, color: '#64748b', textTransform: 'uppercase' }}>UPI / Digital</span>
            <div style={{ width: '32px', height: '32px', borderRadius: '8px', backgroundColor: '#eff6ff', color: '#2563eb', display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
              <Icons.QrCode size={16} />
            </div>
          </div>
          <div style={{ fontSize: '1.4rem', fontWeight: 800, color: '#2563eb' }}>₹{totalUpi.toFixed(2)}</div>
          <span style={{ fontSize: '0.75rem', color: '#64748b' }}>{upiOrdersCount} txns (incl. split upi)</span>
        </div>

        {/* Card Sales */}
        <div style={{ backgroundColor: 'white', padding: '1.25rem', borderRadius: '12px', border: '1px solid #e2e8f0', boxShadow: '0 1px 3px rgba(0,0,0,0.05)' }}>
          <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', marginBottom: '0.5rem' }}>
            <span style={{ fontSize: '0.8rem', fontWeight: 600, color: '#64748b', textTransform: 'uppercase' }}>Card Sales</span>
            <div style={{ width: '32px', height: '32px', borderRadius: '8px', backgroundColor: '#fef3c7', color: '#d97706', display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
              <Icons.CreditCard size={16} />
            </div>
          </div>
          <div style={{ fontSize: '1.4rem', fontWeight: 800, color: '#d97706' }}>₹{totalCard.toFixed(2)}</div>
          <span style={{ fontSize: '0.75rem', color: '#64748b' }}>{cardOrdersCount} txns</span>
        </div>

        {/* Split Payments */}
        <div style={{ backgroundColor: 'white', padding: '1.25rem', borderRadius: '12px', border: '1px solid #e2e8f0', boxShadow: '0 1px 3px rgba(0,0,0,0.05)' }}>
          <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', marginBottom: '0.5rem' }}>
            <span style={{ fontSize: '0.8rem', fontWeight: 600, color: '#64748b', textTransform: 'uppercase' }}>Split Payments</span>
            <div style={{ width: '32px', height: '32px', borderRadius: '8px', backgroundColor: '#faf5ff', color: '#9333ea', display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
              <Icons.Split size={16} />
            </div>
          </div>
          <div style={{ fontSize: '1.4rem', fontWeight: 800, color: '#9333ea' }}>₹{splitOrdersAmount.toFixed(2)}</div>
          <span style={{ fontSize: '0.75rem', color: '#64748b' }}>{splitOrdersCount} split orders</span>
        </div>
      </div>

      {/* Filter and Export Toolbar */}
      <div style={{ backgroundColor: 'white', padding: '1.5rem', borderRadius: '12px', border: '1px solid #e2e8f0', marginBottom: '1.5rem' }}>
        <div style={{ display: 'flex', gap: '1.5rem', flexWrap: 'wrap', alignItems: 'flex-end' }}>
          <div style={{ flex: 1, minWidth: '250px' }}>
            <label style={{ display: 'block', fontSize: '0.875rem', marginBottom: '0.5rem', fontWeight: 600, color: '#334155' }}>
              Select Report Type
            </label>
            <select
              value={reportType}
              onChange={e => setReportType(e.target.value)}
              style={{ width: '100%', padding: '0.75rem', borderRadius: '8px', border: '1px solid #cbd5e1', outline: 'none', backgroundColor: 'white', fontSize: '0.9rem' }}
            >
              <option value="sales_summary">Sales Summary (Invoice Level)</option>
              <option value="payment_breakdown">Payment Method Breakdown (Cash, UPI, Card, Split)</option>
              <option value="item_sales">Item-wise Sales (Product Level)</option>
              <option value="tax_report">Tax & GST Summary</option>
              <option value="production_report">Daily Production & Finished Yield Logs</option>
              <option value="inventory_valuation">Raw Material Inventory & Stock Valuation</option>
            </select>
          </div>
          <div style={{ flex: 1, minWidth: '250px' }}>
            <label style={{ display: 'block', fontSize: '0.875rem', marginBottom: '0.5rem', fontWeight: 600, color: '#334155' }}>
              Date Range (IST)
            </label>
            <select
              value={dateRange}
              onChange={e => {
                setDateRange(e.target.value);
                if (e.target.value === 'custom' && !selectedCustomDate) {
                  setSelectedCustomDate(getTodayISTDateString());
                }
              }}
              style={{ width: '100%', padding: '0.75rem', borderRadius: '8px', border: '1px solid #cbd5e1', outline: 'none', backgroundColor: 'white', fontSize: '0.9rem' }}
            >
              <option value="today">Today (Daily Report)</option>
              <option value="this_week">This Week</option>
              <option value="this_month">This Month (Monthly Report)</option>
              <option value="custom">Select Specific Date...</option>
              <option value="all_time">All Time Historical</option>
            </select>
            {dateRange === 'custom' && (
              <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem', marginTop: '0.5rem', flexWrap: 'wrap' }}>
                <label style={{ fontSize: '0.75rem', fontWeight: 600, color: '#475569' }}>Date:</label>
                <input
                  type="date"
                  value={selectedCustomDate}
                  onChange={e => setSelectedCustomDate(e.target.value)}
                  style={{ padding: '0.35rem 0.6rem', borderRadius: '6px', border: '1px solid #cbd5e1', fontSize: '0.8rem', outline: 'none' }}
                />
              </div>
            )}
          </div>
          <div style={{ display: 'flex', alignItems: 'flex-end' }}>
            <button
              onClick={exportToCSV}
              style={{
                padding: '0.75rem 1.5rem',
                backgroundColor: '#10b981',
                color: 'white',
                border: 'none',
                borderRadius: '8px',
                cursor: 'pointer',
                display: 'flex',
                alignItems: 'center',
                gap: '0.5rem',
                fontWeight: 700,
                boxShadow: '0 2px 8px rgba(16, 185, 129, 0.3)'
              }}
            >
              <Icons.Download size={18} /> Export as CSV
            </button>
          </div>
        </div>
      </div>

      {isLoading ? (
        <div style={{ padding: '3rem', textAlign: 'center', color: '#64748b' }}>Compiling Report Data...</div>
      ) : (
        <div style={{ backgroundColor: 'white', borderRadius: '12px', border: '1px solid #e2e8f0', overflow: 'hidden', boxShadow: '0 1px 3px rgba(0,0,0,0.05)' }}>
          <div style={{ padding: '1.25rem 1.5rem', borderBottom: '1px solid #e2e8f0', backgroundColor: '#f8fafc', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
            <h3 style={{ margin: 0, display: 'flex', alignItems: 'center', gap: '0.5rem', fontSize: '1rem', fontWeight: 700, color: '#0f172a' }}>
              <Icons.FileText size={18} color="#0284c7" />
              <span>
                {reportType === 'payment_breakdown'
                  ? 'Payment Method Breakdown'
                  : reportType === 'item_sales'
                  ? 'Item-wise Sales Breakdown'
                  : reportType === 'tax_report'
                  ? 'Tax & GST Summary'
                  : reportType === 'production_report'
                  ? 'Daily Production & Kitchen Yield Logs'
                  : reportType === 'inventory_valuation'
                  ? 'Raw Material Inventory & Valuation Report'
                  : 'Sales Invoices'}
              </span>
              <span style={{ fontSize: '0.8rem', color: '#64748b', fontWeight: 500 }}>
                ({reportType === 'production_report' ? filteredProductionLogs.length : (reportType === 'inventory_valuation' ? ingredients.length : filteredOrders.length)} eligible records)
              </span>
            </h3>
          </div>

          <div className="table-responsive" style={{ overflowX: 'auto', WebkitOverflowScrolling: 'touch', width: '100%' }}>
            <table style={{ width: '100%', minWidth: '650px', borderCollapse: 'collapse', textAlign: 'left', fontSize: '0.875rem' }}>
              
              {/* Report 1: Sales Summary */}
              {reportType === 'sales_summary' && (
                <>
                  <thead style={{ backgroundColor: '#f1f5f9', color: '#475569', fontSize: '0.75rem', textTransform: 'uppercase', letterSpacing: '0.05em' }}>
                    <tr>
                      <th style={{ padding: '0.85rem 1.25rem' }}>Order No</th>
                      <th style={{ padding: '0.85rem 1.25rem' }}>Table No</th>
                      <th style={{ padding: '0.85rem 1.25rem' }}>Date & Time (IST)</th>
                      <th style={{ padding: '0.85rem 1.25rem' }}>Type</th>
                      <th style={{ padding: '0.85rem 1.25rem' }}>Payment Method</th>
                      <th style={{ padding: '0.85rem 1.25rem', textAlign: 'right' }}>Tax</th>
                      <th style={{ padding: '0.85rem 1.25rem', textAlign: 'right' }}>Total</th>
                      <th style={{ padding: '0.85rem 1.25rem', textAlign: 'center' }}>Action</th>
                    </tr>
                  </thead>
                  <tbody>
                    {filteredOrders.slice(0, 50).map((o, idx) => {
                      const isSplit = String(o.paymentMethod || '').startsWith('Split');
                      const tblDisplay = o.tableName || resolveOrderTableName(o, tables);
                      return (
                        <tr key={idx} style={{ borderBottom: '1px solid #f1f5f9', backgroundColor: idx % 2 === 0 ? 'white' : '#fafafa' }}>
                          <td style={{ padding: '0.85rem 1.25rem', fontWeight: 700, color: '#0f172a' }}>#{o.orderNumber}</td>
                          <td style={{ padding: '0.85rem 1.25rem' }}>
                            {tblDisplay ? (
                              <span style={{ fontWeight: 700, color: '#0f172a' }}>{tblDisplay}</span>
                            ) : (
                              <span style={{ color: '#94a3b8' }}>—</span>
                            )}
                          </td>
                          <td style={{ padding: '0.85rem 1.25rem', color: '#64748b' }}>{formatISTReceiptDateTime(o.isoDate || o.createdAt)}</td>
                          <td style={{ padding: '0.85rem 1.25rem' }}>{o.orderType}</td>
                          <td style={{ padding: '0.85rem 1.25rem' }}>
                            <span style={{
                              display: 'inline-flex',
                              alignItems: 'center',
                              gap: '4px',
                              padding: '2px 8px',
                              borderRadius: '4px',
                              fontSize: '0.75rem',
                              fontWeight: 600,
                              backgroundColor: isSplit ? '#faf5ff' : o.paymentMethod === 'Cash' ? '#f0fdf4' : (o.paymentMethod === 'Card' ? '#fef3c7' : '#eff6ff'),
                              color: isSplit ? '#9333ea' : o.paymentMethod === 'Cash' ? '#16a34a' : (o.paymentMethod === 'Card' ? '#d97706' : '#2563eb'),
                              border: `1px solid ${isSplit ? '#e9d5ff' : o.paymentMethod === 'Cash' ? '#bbf7d0' : (o.paymentMethod === 'Card' ? '#fde68a' : '#bfdbfe')}`
                            }}>
                              {isSplit && <Icons.Split size={12} />}
                              {o.paymentMethod}
                            </span>
                          </td>
                          <td style={{ padding: '0.85rem 1.25rem', textAlign: 'right', color: '#64748b' }}>₹{(o.taxApplied || 0).toFixed(2)}</td>
                          <td style={{ padding: '0.85rem 1.25rem', textAlign: 'right', fontWeight: 700, color: '#0f172a' }}>₹{Number(o.totalAmount).toFixed(2)}</td>
                          <td style={{ padding: '0.85rem 1.25rem', textAlign: 'center' }}>
                            <div style={{ display: 'inline-flex', gap: '6px', alignItems: 'center', justifyContent: 'center' }}>
                              <button
                                onClick={() => setPreviewOrder(o)}
                                title="Preview Invoice"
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
                                <Icons.Eye size={13} /> Preview
                              </button>
                              <button
                                onClick={() => handlePrint(o)}
                                title="Print Receipt"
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
                                  fontWeight: 600,
                                  boxShadow: '0 1px 2px rgba(2,132,199,0.2)'
                                }}
                              >
                                <Icons.Printer size={13} /> Print
                              </button>
                            </div>
                          </td>
                        </tr>
                      );
                    })}
                  </tbody>
                </>
              )}

              {/* Report 2: Payment Method Breakdown */}
              {reportType === 'payment_breakdown' && (
                <>
                  <thead style={{ backgroundColor: '#f1f5f9', color: '#475569', fontSize: '0.75rem', textTransform: 'uppercase', letterSpacing: '0.05em' }}>
                    <tr>
                      <th style={{ padding: '0.85rem 1.25rem' }}>Payment Method</th>
                      <th style={{ padding: '0.85rem 1.25rem', textAlign: 'center' }}>Transactions Count</th>
                      <th style={{ padding: '0.85rem 1.25rem', textAlign: 'right' }}>Total Collected</th>
                      <th style={{ padding: '0.85rem 1.25rem', textAlign: 'right' }}>% Contribution</th>
                    </tr>
                  </thead>
                  <tbody>
                    <tr style={{ borderBottom: '1px solid #f1f5f9' }}>
                      <td style={{ padding: '0.85rem 1.25rem', fontWeight: 700, color: '#16a34a', display: 'flex', alignItems: 'center', gap: '8px' }}>
                        <Icons.Banknote size={16} /> Cash (Direct + Split)
                      </td>
                      <td style={{ padding: '0.85rem 1.25rem', textAlign: 'center' }}>{cashOrdersCount}</td>
                      <td style={{ padding: '0.85rem 1.25rem', textAlign: 'right', fontWeight: 700, color: '#16a34a' }}>₹{totalCash.toFixed(2)}</td>
                      <td style={{ padding: '0.85rem 1.25rem', textAlign: 'right', color: '#64748b' }}>
                        {totalFilteredRevenue > 0 ? ((totalCash / totalFilteredRevenue) * 100).toFixed(1) : 0}%
                      </td>
                    </tr>
                    <tr style={{ borderBottom: '1px solid #f1f5f9' }}>
                      <td style={{ padding: '0.85rem 1.25rem', fontWeight: 700, color: '#2563eb', display: 'flex', alignItems: 'center', gap: '8px' }}>
                        <Icons.QrCode size={16} /> UPI / Digital (Direct + Split)
                      </td>
                      <td style={{ padding: '0.85rem 1.25rem', textAlign: 'center' }}>{upiOrdersCount}</td>
                      <td style={{ padding: '0.85rem 1.25rem', textAlign: 'right', fontWeight: 700, color: '#2563eb' }}>₹{totalUpi.toFixed(2)}</td>
                      <td style={{ padding: '0.85rem 1.25rem', textAlign: 'right', color: '#64748b' }}>
                        {totalFilteredRevenue > 0 ? ((totalUpi / totalFilteredRevenue) * 100).toFixed(1) : 0}%
                      </td>
                    </tr>
                    <tr style={{ borderBottom: '1px solid #f1f5f9' }}>
                      <td style={{ padding: '0.85rem 1.25rem', fontWeight: 700, color: '#d97706', display: 'flex', alignItems: 'center', gap: '8px' }}>
                        <Icons.CreditCard size={16} /> Card (Direct + Split)
                      </td>
                      <td style={{ padding: '0.85rem 1.25rem', textAlign: 'center' }}>{cardOrdersCount}</td>
                      <td style={{ padding: '0.85rem 1.25rem', textAlign: 'right', fontWeight: 700, color: '#d97706' }}>₹{totalCard.toFixed(2)}</td>
                      <td style={{ padding: '0.85rem 1.25rem', textAlign: 'right', color: '#64748b' }}>
                        {totalFilteredRevenue > 0 ? ((totalCard / totalFilteredRevenue) * 100).toFixed(1) : 0}%
                      </td>
                    </tr>
                    <tr style={{ borderBottom: '1px solid #f1f5f9', backgroundColor: '#faf5ff' }}>
                      <td style={{ padding: '0.85rem 1.25rem', fontWeight: 700, color: '#9333ea', display: 'flex', alignItems: 'center', gap: '8px' }}>
                        <Icons.Split size={16} /> Split Payment Orders (Composite)
                      </td>
                      <td style={{ padding: '0.85rem 1.25rem', textAlign: 'center' }}>{splitOrdersCount}</td>
                      <td style={{ padding: '0.85rem 1.25rem', textAlign: 'right', fontWeight: 700, color: '#9333ea' }}>₹{splitOrdersAmount.toFixed(2)}</td>
                      <td style={{ padding: '0.85rem 1.25rem', textAlign: 'right', color: '#64748b' }}>
                        {totalFilteredRevenue > 0 ? ((splitOrdersAmount / totalFilteredRevenue) * 100).toFixed(1) : 0}%
                      </td>
                    </tr>
                    <tr style={{ backgroundColor: '#f8fafc', fontWeight: 800 }}>
                      <td style={{ padding: '1rem 1.25rem', color: '#0f172a' }}>TOTAL NET SALES</td>
                      <td style={{ padding: '1rem 1.25rem', textAlign: 'center' }}>{filteredOrders.length}</td>
                      <td style={{ padding: '1rem 1.25rem', textAlign: 'right', color: '#0f172a', fontSize: '1rem' }}>₹{totalFilteredRevenue.toFixed(2)}</td>
                      <td style={{ padding: '1rem 1.25rem', textAlign: 'right', color: '#0f172a' }}>100%</td>
                    </tr>
                  </tbody>
                </>
              )}

              {/* Report 3: Item-wise Sales */}
              {reportType === 'item_sales' && (
                <>
                  <thead style={{ backgroundColor: '#f1f5f9', color: '#475569', fontSize: '0.75rem', textTransform: 'uppercase', letterSpacing: '0.05em' }}>
                    <tr>
                      <th style={{ padding: '0.85rem 1.25rem' }}>Item Name</th>
                      <th style={{ padding: '0.85rem 1.25rem', textAlign: 'right' }}>Quantity Sold</th>
                      <th style={{ padding: '0.85rem 1.25rem', textAlign: 'right' }}>Revenue Generated</th>
                    </tr>
                  </thead>
                  <tbody>
                    {(() => {
                      const itemMap: Record<string, {qty: number, rev: number}> = {};
                      filteredOrders.forEach(o => {
                        o.items?.forEach((item: any) => {
                          const name = item.dish?.name || item.name || 'Unknown';
                          if (!itemMap[name]) itemMap[name] = { qty: 0, rev: 0 };
                          itemMap[name].qty += item.quantity;
                          itemMap[name].rev += (item.quantity * item.price);
                        });
                      });
                      return Object.entries(itemMap).sort((a,b) => b[1].rev - a[1].rev).slice(0, 50).map(([name, stats], idx) => (
                        <tr key={idx} style={{ borderBottom: '1px solid #f1f5f9', backgroundColor: idx % 2 === 0 ? 'white' : '#fafafa' }}>
                          <td style={{ padding: '0.85rem 1.25rem', fontWeight: 600 }}>{name}</td>
                          <td style={{ padding: '0.85rem 1.25rem', textAlign: 'right' }}>{stats.qty}</td>
                          <td style={{ padding: '0.85rem 1.25rem', textAlign: 'right', fontWeight: 700, color: '#0f172a' }}>₹{stats.rev.toFixed(2)}</td>
                        </tr>
                      ));
                    })()}
                  </tbody>
                </>
              )}

              {/* Report 4: Tax Summary */}
              {reportType === 'tax_report' && (
                <>
                  <thead style={{ backgroundColor: '#f1f5f9', color: '#475569', fontSize: '0.75rem', textTransform: 'uppercase', letterSpacing: '0.05em' }}>
                    <tr>
                      <th style={{ padding: '0.85rem 1.25rem' }}>Order No</th>
                      <th style={{ padding: '0.85rem 1.25rem', textAlign: 'right' }}>Total Sales (Incl. Tax)</th>
                      <th style={{ padding: '0.85rem 1.25rem', textAlign: 'right' }}>Tax Collected</th>
                    </tr>
                  </thead>
                  <tbody>
                    {filteredOrders.slice(0, 50).map((o, idx) => (
                      <tr key={idx} style={{ borderBottom: '1px solid #f1f5f9', backgroundColor: idx % 2 === 0 ? 'white' : '#fafafa' }}>
                        <td style={{ padding: '0.85rem 1.25rem', fontWeight: 700 }}>#{o.orderNumber}</td>
                        <td style={{ padding: '0.85rem 1.25rem', textAlign: 'right' }}>₹{Number(o.totalAmount).toFixed(2)}</td>
                        <td style={{ padding: '0.85rem 1.25rem', textAlign: 'right', fontWeight: 700, color: '#ef4444' }}>₹{(o.taxApplied || 0).toFixed(2)}</td>
                      </tr>
                    ))}
                  </tbody>
                </>
              )}

              {/* Report 5: Daily Production & Finished Yield Logs */}
              {reportType === 'production_report' && (
                <>
                  <thead style={{ backgroundColor: '#f1f5f9', color: '#475569', fontSize: '0.75rem', textTransform: 'uppercase', letterSpacing: '0.05em' }}>
                    <tr>
                      <th style={{ padding: '0.85rem 1.25rem' }}>Batch Code</th>
                      <th style={{ padding: '0.85rem 1.25rem' }}>Date & Time</th>
                      <th style={{ padding: '0.85rem 1.25rem' }}>Dish / Menu Item</th>
                      <th style={{ padding: '0.85rem 1.25rem' }}>Planned Qty</th>
                      <th style={{ padding: '0.85rem 1.25rem' }}>Actual Yield</th>
                      <th style={{ padding: '0.85rem 1.25rem' }}>Prep Loss</th>
                      <th style={{ padding: '0.85rem 1.25rem', textAlign: 'right' }}>Batch Cost</th>
                      <th style={{ padding: '0.85rem 1.25rem' }}>Cook / Chef</th>
                    </tr>
                  </thead>
                  <tbody>
                    {filteredProductionLogs.slice(0, 50).map((p, idx) => (
                      <tr key={idx} style={{ borderBottom: '1px solid #f1f5f9', backgroundColor: idx % 2 === 0 ? 'white' : '#fafafa' }}>
                        <td style={{ padding: '0.85rem 1.25rem', fontWeight: 700, color: '#0284c7' }}>
                          {p.productionCode}
                          {p.isTestData && (
                            <span style={{ marginLeft: '4px', fontSize: '0.65rem', backgroundColor: '#fef3c7', color: '#92400e', padding: '1px 4px', borderRadius: '3px' }}>
                              TEST
                            </span>
                          )}
                        </td>
                        <td style={{ padding: '0.85rem 1.25rem', color: '#64748b' }}>
                          {p.createdAt ? new Date(p.createdAt).toLocaleString('en-IN') : '—'}
                        </td>
                        <td style={{ padding: '0.85rem 1.25rem', fontWeight: 700, color: '#0f172a' }}>
                          {p.dishName}
                        </td>
                        <td style={{ padding: '0.85rem 1.25rem' }}>
                          {p.plannedQuantity} {p.unit}
                        </td>
                        <td style={{ padding: '0.85rem 1.25rem', fontWeight: 700, color: '#166534' }}>
                          {p.actualQuantity} {p.unit}
                        </td>
                        <td style={{ padding: '0.85rem 1.25rem', color: (p.productionLoss || 0) > 0 ? '#dc2626' : '#64748b' }}>
                          {Number(p.productionLoss || 0).toFixed(2)} {p.unit}
                        </td>
                        <td style={{ padding: '0.85rem 1.25rem', textAlign: 'right', fontWeight: 700, color: '#dc2626' }}>
                          ₹{Number(p.totalCost || 0).toFixed(2)}
                        </td>
                        <td style={{ padding: '0.85rem 1.25rem' }}>
                          {p.producedBy || 'Kitchen Staff'}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </>
              )}

              {/* Report 6: Raw Material Inventory & Stock Valuation */}
              {reportType === 'inventory_valuation' && (
                <>
                  <thead style={{ backgroundColor: '#f1f5f9', color: '#475569', fontSize: '0.75rem', textTransform: 'uppercase', letterSpacing: '0.05em' }}>
                    <tr>
                      <th style={{ padding: '0.85rem 1.25rem' }}>Raw Material</th>
                      <th style={{ padding: '0.85rem 1.25rem' }}>Current Stock</th>
                      <th style={{ padding: '0.85rem 1.25rem' }}>Min Stock Level</th>
                      <th style={{ padding: '0.85rem 1.25rem', textAlign: 'right' }}>Avg Unit Cost</th>
                      <th style={{ padding: '0.85rem 1.25rem', textAlign: 'right' }}>Total Valuation</th>
                      <th style={{ padding: '0.85rem 1.25rem', textAlign: 'center' }}>Stock Status</th>
                    </tr>
                  </thead>
                  <tbody>
                    {(Array.isArray(ingredients) ? ingredients : []).slice(0, 50).map((ing, idx) => {
                      const stockVal = (ing.currentStock || 0) * (ing.costPerUnit || 0);
                      const isLow = (ing.currentStock || 0) < (ing.minimumStockLevel || 0);
                      const isOut = (ing.currentStock || 0) <= 0;
                      return (
                        <tr key={idx} style={{ borderBottom: '1px solid #f1f5f9', backgroundColor: idx % 2 === 0 ? 'white' : '#fafafa' }}>
                          <td style={{ padding: '0.85rem 1.25rem', fontWeight: 700, color: '#0f172a' }}>
                            {ing.name}
                            {ing.isTestData && (
                              <span style={{ marginLeft: '4px', fontSize: '0.65rem', backgroundColor: '#fef3c7', color: '#92400e', padding: '1px 4px', borderRadius: '3px' }}>
                                TEST
                              </span>
                            )}
                          </td>
                          <td style={{ padding: '0.85rem 1.25rem', fontWeight: 600 }}>
                            {Number(ing.currentStock || 0).toFixed(2)} {ing.unit}
                          </td>
                          <td style={{ padding: '0.85rem 1.25rem', color: '#64748b' }}>
                            {Number(ing.minimumStockLevel || 0).toFixed(2)} {ing.unit}
                          </td>
                          <td style={{ padding: '0.85rem 1.25rem', textAlign: 'right' }}>
                            ₹{Number(ing.costPerUnit || 0).toFixed(2)}
                          </td>
                          <td style={{ padding: '0.85rem 1.25rem', textAlign: 'right', fontWeight: 700, color: '#0f172a' }}>
                            ₹{stockVal.toFixed(2)}
                          </td>
                          <td style={{ padding: '0.85rem 1.25rem', textAlign: 'center' }}>
                            <span style={{
                              padding: '2px 8px',
                              borderRadius: '4px',
                              fontSize: '0.75rem',
                              fontWeight: 700,
                              backgroundColor: isOut ? '#fee2e2' : (isLow ? '#fef3c7' : '#dcfce7'),
                              color: isOut ? '#991b1b' : (isLow ? '#92400e' : '#166534')
                            }}>
                              {isOut ? 'Out of Stock' : (isLow ? 'Low Stock' : 'Optimal')}
                            </span>
                          </td>
                        </tr>
                      );
                    })}
                  </tbody>
                </>
              )}

            </table>
            {filteredOrders.length > 50 && (
              <div style={{ padding: '1rem', textAlign: 'center', color: '#64748b', backgroundColor: '#f8fafc', fontSize: '0.85rem' }}>
                Preview limited to top 50 records. Export as CSV to view all {filteredOrders.length} records.
              </div>
            )}
            {reportType === 'production_report' && filteredProductionLogs.length === 0 && (
              <div style={{ padding: '3rem', textAlign: 'center', color: '#64748b' }}>
                No kitchen production logs found for the selected date range.
              </div>
            )}
            {reportType === 'inventory_valuation' && ingredients.length === 0 && (
              <div style={{ padding: '3rem', textAlign: 'center', color: '#64748b' }}>
                No raw materials found in the inventory database.
              </div>
            )}
            {reportType !== 'production_report' && reportType !== 'inventory_valuation' && filteredOrders.length === 0 && (
              <div style={{ padding: '3rem', textAlign: 'center', color: '#64748b' }}>
                No completed orders found for the selected date range.
              </div>
            )}
          </div>
        </div>
      )}

      {/* Invoice Preview Modal */}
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
            maxWidth: '500px',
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
                  Sales Invoice Preview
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

            {/* Receipt Preview Canvas */}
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
                <div style={{ textAlign: 'center', borderBottom: '1px dashed #cbd5e1', paddingBottom: '0.75rem', marginBottom: '0.75rem' }}>
                  <h2 style={{ margin: '0 0 0.2rem 0', fontSize: '1.35rem', fontWeight: 900, color: '#0f172a', textTransform: 'uppercase', letterSpacing: '0.5px' }}>
                    {settings?.storeName || 'BilliPoP POS'}
                  </h2>
                  {settings?.address && <div style={{ fontSize: '0.75rem', color: '#475569' }}>{settings.address}</div>}
                  {settings?.gstNumber && <div style={{ fontSize: '0.75rem', fontWeight: 700, color: '#334155', marginTop: '2px' }}>GSTIN: {settings.gstNumber}</div>}
                </div>

                <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: '0.8rem', fontWeight: 700, color: '#1e293b', marginBottom: '0.25rem' }}>
                  <span>Bill #{previewOrder.orderNumber}</span>
                  <span>
                    {(previewOrder.tableName || resolveOrderTableName(previewOrder, tables)) ? `${previewOrder.tableName || resolveOrderTableName(previewOrder, tables)} • ` : ''}
                    {previewOrder.orderType}
                  </span>
                </div>
                <div style={{ textAlign: 'center', fontSize: '0.75rem', color: '#64748b', marginBottom: '0.75rem', borderBottom: '1px dashed #cbd5e1', paddingBottom: '0.5rem' }}>
                  {formatISTReceiptDateTime(previewOrder.isoDate || previewOrder.createdAt)}
                </div>

                {/* Items */}
                <table style={{ width: '100%', borderCollapse: 'collapse', marginBottom: '0.75rem', fontSize: '0.82rem' }}>
                  <thead>
                    <tr style={{ borderBottom: '1px dashed #cbd5e1', color: '#475569', fontSize: '0.75rem' }}>
                      <th style={{ padding: '0.35rem 0', textAlign: 'left', fontWeight: 700 }}>ITEM</th>
                      <th style={{ padding: '0.35rem 0', textAlign: 'right', fontWeight: 700 }}>AMOUNT</th>
                    </tr>
                  </thead>
                  <tbody>
                    {previewOrder.items && previewOrder.items.length > 0 ? (
                      previewOrder.items.map((item: any, idx: number) => (
                        <tr key={idx} style={{ borderBottom: '1px dashed #f1f5f9' }}>
                          <td style={{ padding: '0.4rem 0', color: '#1e293b', textAlign: 'left' }}>
                            {item.quantity}x {item.dish?.name || item.name || 'Item'}
                          </td>
                          <td style={{ padding: '0.4rem 0', textAlign: 'right', fontWeight: 600, color: '#0f172a' }}>
                            ₹{((item.price || 0) * (item.quantity || 1)).toFixed(2)}
                          </td>
                        </tr>
                      ))
                    ) : (
                      <tr>
                        <td colSpan={2} style={{ padding: '0.5rem 0', color: '#94a3b8', fontStyle: 'italic', textAlign: 'center' }}>
                          Order details summarized
                        </td>
                      </tr>
                    )}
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

                      <div style={{
                        borderTop: '1.5px solid #0f172a',
                        borderBottom: '1.5px solid #0f172a',
                        padding: '0.65rem 0',
                        marginTop: '0.4rem',
                        textAlign: 'center'
                      }}>
                        <div style={{ fontSize: '0.75rem', fontWeight: 800, color: '#475569', textTransform: 'uppercase' }}>
                          TOTAL AMOUNT
                        </div>
                        <div style={{ fontSize: '1.45rem', fontWeight: 900, color: '#0f172a', marginTop: '0.15rem' }}>
                          ₹{Number(previewOrder.totalAmount || 0).toFixed(2)}
                        </div>
                      </div>
                      <div style={{ display: 'flex', justifyContent: 'space-between', fontWeight: 700, marginTop: '0.25rem' }}>
                        <span>Payment Mode:</span>
                        <span>{previewOrder.paymentMethod || 'Paid'}</span>
                      </div>
                    </div>
                  );
                })()}

                <div style={{ textAlign: 'center', marginTop: '1rem', paddingTop: '0.5rem', color: '#64748b', fontSize: '0.75rem' }}>
                  <p style={{ margin: '0 0 0.2rem 0', fontWeight: 700, color: '#334155' }}>{settings?.receiptFooter || 'Thank you for dining with us!'}</p>
                  <p style={{ margin: 0, color: '#94a3b8', fontSize: '0.7rem' }}>Powered by BilliPoP</p>
                </div>
              </div>
            </div>

            {/* Modal Actions */}
            <div style={{ padding: '1rem 1.5rem', backgroundColor: 'white', borderTop: '1px solid #e2e8f0', display: 'flex', gap: '0.75rem', justifyContent: 'flex-end', alignItems: 'center' }}>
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
                <Icons.Printer size={16} /> Print Receipt
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
