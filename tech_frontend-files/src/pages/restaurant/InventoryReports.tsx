import React, { useEffect, useMemo, useState } from 'react';
import * as Icons from 'lucide-react';
import { apiFetch, fetchInventoryPermissions } from '../../api';
import DishImage from '../../components/restaurant/DishImage';

type ReportTab =
  | 'SUMMARY'
  | 'LOW_STOCK'
  | 'VALUATION'
  | 'CONSUMPTION'
  | 'PRODUCTION'
  | 'VARIANCE'
  | 'PURCHASES'
  | 'WASTE'
  | 'MOVEMENTS'
  | 'FOOD_COST'
  | 'AUDIT_LOGS';

const S = {
  page: { fontFamily: 'Inter, sans-serif', color: '#1e293b' } as React.CSSProperties,
  card: { backgroundColor: 'white', borderRadius: '12px', border: '1px solid #e2e8f0', boxShadow: '0 1px 3px rgba(0,0,0,0.05)' } as React.CSSProperties,
  input: { padding: '0.45rem 0.65rem', border: '1px solid #cbd5e1', borderRadius: '8px', fontSize: '0.82rem', backgroundColor: 'white', color: '#1e293b' } as React.CSSProperties,
  th: { padding: '0.75rem 1rem', fontSize: '0.72rem', fontWeight: 700, color: '#64748b', textTransform: 'uppercase', backgroundColor: '#f8fafc', borderBottom: '1px solid #e2e8f0', textAlign: 'left' } as React.CSSProperties,
  td: { padding: '0.8rem 1rem', fontSize: '0.85rem', borderBottom: '1px solid #f1f5f9', color: '#334155' } as React.CSSProperties,
};

const EMPTY_FILTERS = {
  startDate: '',
  endDate: '',
  branchId: '',
  categoryId: '',
  dishId: '',
  materialId: '',
  vendorId: '',
};

const inDateRange = (isoDate: string | null | undefined, start: string, end: string) => {
  if (!start && !end) return true;
  if (!isoDate) return false;
  const day = String(isoDate).slice(0, 10);
  if (start && day < start) return false;
  if (end && day > end) return false;
  return true;
};

export default function InventoryReports() {
  const [activeTab, setActiveTab] = useState<ReportTab>('SUMMARY');
  const [summary, setSummary] = useState<any>(null);
  const [intel, setIntel] = useState<any>(null);
  const [materials, setMaterials] = useState<any[]>([]);
  const [categories, setCategories] = useState<any[]>([]);
  const [vendors, setVendors] = useState<any[]>([]);
  const [branches, setBranches] = useState<any[]>([]);
  const [movements, setMovements] = useState<any[]>([]);
  const [grns, setGrns] = useState<any[]>([]);
  const [waste, setWaste] = useState<any[]>([]);
  const [recipes, setRecipes] = useState<any[]>([]);
  const [auditLogs, setAuditLogs] = useState<any[]>([]);
  const [perms, setPerms] = useState<string[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const [filters, setFilters] = useState(EMPTY_FILTERS);

  const canViewFinancial = perms.length === 0 || perms.includes('VIEW_FINANCIAL_REPORTS');

  const loadData = async (overrideFilters = filters) => {
    setLoading(true);
    setError(null);
    try {
      const params = new URLSearchParams();
      if (overrideFilters.startDate) params.set('startDate', overrideFilters.startDate);
      if (overrideFilters.endDate) params.set('endDate', overrideFilters.endDate);
      if (overrideFilters.branchId) params.set('branchId', overrideFilters.branchId);
      if (overrideFilters.categoryId) params.set('categoryId', overrideFilters.categoryId);
      if (overrideFilters.dishId) params.set('dishId', overrideFilters.dishId);
      if (overrideFilters.materialId) params.set('materialId', overrideFilters.materialId);
      if (overrideFilters.vendorId) params.set('vendorId', overrideFilters.vendorId);

      const [sumRes, intelRes, matRes, catRes, venRes, dashRes, movRes, grnRes, wstRes, recRes, permInfo] = await Promise.all([
        apiFetch('/api/inventory/controls/summary'),
        apiFetch(`/api/inventory/controls/intelligence-report?${params.toString()}`),
        apiFetch('/api/inventory/materials'),
        apiFetch('/api/inventory/categories'),
        apiFetch('/api/inventory/procurement/vendors'),
        apiFetch('/api/inventory/storage/dashboard'),
        apiFetch('/api/inventory/controls/movements'),
        apiFetch('/api/inventory/procurement/goods-receipts'),
        apiFetch('/api/inventory/waste'),
        apiFetch('/api/inventory/recipes'),
        fetchInventoryPermissions(),
      ]);

      setSummary(sumRes.ok ? await sumRes.json() : null);
      setIntel(intelRes.ok ? await intelRes.json() : null);
      setMaterials(matRes.ok ? await matRes.json() : []);
      setCategories(catRes.ok ? await catRes.json() : []);
      setVendors(venRes.ok ? await venRes.json() : []);
      if (dashRes.ok) {
        const dash = await dashRes.json();
        setBranches(dash.branches || []);
      }
      setMovements(movRes.ok ? await movRes.json() : []);
      setGrns(grnRes.ok ? await grnRes.json() : []);
      setWaste(wstRes.ok ? await wstRes.json() : []);
      setRecipes(recRes.ok ? await recRes.json() : []);
      setPerms(permInfo.permissions || []);

      if ((permInfo.permissions || []).includes('VIEW_FINANCIAL_REPORTS') || (permInfo.permissions || []).length === 0) {
        const audRes = await apiFetch('/api/inventory/controls/audit-logs');
        setAuditLogs(audRes.ok ? await audRes.json() : []);
      }
    } catch (e: any) {
      setError(e?.message || 'Failed to load inventory reports.');
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadData();
    const onBranchChange = () => loadData();
    window.addEventListener('branch_changed', onBranchChange);
    return () => window.removeEventListener('branch_changed', onBranchChange);
  }, []);

  const filteredMaterials = useMemo(() => {
    return materials.filter(m => {
      if (filters.categoryId && String(m.categoryId || '') !== filters.categoryId) return false;
      if (filters.materialId && String(m.id || '') !== filters.materialId) return false;
      if (filters.vendorId && String(m.defaultVendorId || '') !== filters.vendorId) return false;
      return true;
    });
  }, [materials, filters.categoryId, filters.materialId, filters.vendorId]);

  const filteredMatIds = useMemo(() => new Set(filteredMaterials.map(m => String(m.id))), [filteredMaterials]);

  const filteredAlerts = useMemo(() => {
    return (summary?.alerts || []).filter((a: any) => !filters.materialId && !filters.categoryId && !filters.vendorId
      ? true
      : filteredMatIds.has(String(a.materialId)));
  }, [summary, filteredMatIds, filters.materialId, filters.categoryId, filters.vendorId]);

  const filteredExpiryAlerts = useMemo(() => {
    return (summary?.expiryAlerts || []).filter((b: any) => !filters.materialId && !filters.categoryId && !filters.vendorId
      ? true
      : filteredMatIds.has(String(b.materialId)));
  }, [summary, filteredMatIds, filters.materialId, filters.categoryId, filters.vendorId]);

  const filteredMovements = useMemo(() => {
    return movements.filter(m => {
      if (filters.materialId && String(m.materialId || '') !== filters.materialId) return false;
      if (filters.branchId && m.branchId != null && String(m.branchId) !== filters.branchId) return false;
      if (!inDateRange(m.createdAt, filters.startDate, filters.endDate)) return false;
      return true;
    });
  }, [movements, filters]);

  const filteredWaste = useMemo(() => {
    return waste.filter(w => {
      if (filters.materialId && String(w.materialId || '') !== filters.materialId) return false;
      if (filters.branchId && w.branchId != null && String(w.branchId) !== filters.branchId) return false;
      if (!inDateRange(w.recordedAt, filters.startDate, filters.endDate)) return false;
      return true;
    });
  }, [waste, filters]);

  const filteredGrns = useMemo(() => {
    return grns.filter(g => {
      if (filters.vendorId && g.vendorId != null && String(g.vendorId) !== filters.vendorId) return false;
      if (!inDateRange(g.receivedAt, filters.startDate, filters.endDate)) return false;
      return true;
    });
  }, [grns, filters]);

  const filteredRecipes = useMemo(() => {
    return recipes.filter(r => {
      if (filters.dishId && String(r.dishId || '') !== filters.dishId) return false;
      if (filters.materialId && !(r.items || []).some((it: any) => String(it.materialId) === filters.materialId)) return false;
      return true;
    });
  }, [recipes, filters.dishId, filters.materialId]);

  const filteredAuditLogs = useMemo(() => {
    return auditLogs.filter(a => inDateRange(a.createdAt, filters.startDate, filters.endDate));
  }, [auditLogs, filters.startDate, filters.endDate]);

  const totalFilteredValuation = useMemo(() => {
    return filteredMaterials.reduce((acc, m) => acc + Number(m.stockValuation || 0), 0);
  }, [filteredMaterials]);

  const exportCsv = (filename: string, headers: string[], rows: (string | number)[][]) => {
    const esc = (v: any) => `"${String(v ?? '').replace(/"/g, '""')}"`;
    const csv = [headers.map(esc).join(','), ...rows.map(r => r.map(esc).join(','))].join('\n');
    const blob = new Blob([csv], { type: 'text/csv;charset=utf-8;' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = filename;
    a.click();
    URL.revokeObjectURL(url);
  };

  const handleExportCurrentTab = () => {
    if (activeTab === 'SUMMARY' || activeTab === 'VALUATION') {
      exportCsv('inventory-valuation.csv', ['Material', 'Category', 'Current Stock', 'Unit', 'Avg Cost', 'Valuation'],
        filteredMaterials.map(m => [m.name, m.categoryName, m.currentStock, m.consumptionUnit, m.averageCost, m.stockValuation]));
    } else if (activeTab === 'LOW_STOCK') {
      exportCsv('low-stock-and-expiry.csv', ['Type', 'Material', 'Location/Details', 'Current/Remaining', 'Threshold/Expiry', 'Severity'], [
        ...filteredAlerts.map((a: any) => ['LOW_STOCK', a.materialName, '-', `${a.currentStock} ${a.consumptionUnit}`, a.reorderLevel, a.severity]),
        ...filteredExpiryAlerts.map((b: any) => ['EXPIRY', `${b.materialName} (${b.batchNumber})`, b.locationName, `${b.remainingQty} ${b.unit}`, b.expiryDate, b.severity]),
      ]);
    } else if (activeTab === 'CONSUMPTION') {
      exportCsv('material-consumption.csv', ['Material', 'Consumed Qty', 'Unit', 'Consumed Cost', 'Remaining Stock', 'Valuation'],
        (intel?.materialConsumption || []).map((c: any) => [c.materialName, c.consumedQty, c.unit, c.consumedCost, c.currentStock, c.valuation]));
    } else if (activeTab === 'PRODUCTION') {
      exportCsv('production-history.csv', ['Batch', 'Dish', 'Status', 'Planned', 'Produced', 'Expected Cost', 'Actual Cost', 'Variance', 'Cost/Unit'],
        (intel?.productionHistory || []).map((p: any) => [p.batchNumber, p.dishName, p.status, p.plannedQty, p.producedQty, p.expectedCost, p.actualCost, p.varianceCost, p.costPerUnit]));
    } else if (activeTab === 'VARIANCE') {
      exportCsv('usage-variance.csv', ['Batch', 'Material', 'Expected', 'Actual', 'Variance', 'Variance %', 'Value', 'Classification', 'Review Status'],
        (intel?.variances || []).map((v: any) => [v.batchNumber, v.materialName, v.expectedQty, v.actualQty, v.varianceQty, v.variancePercent, v.varianceCost, v.classification, v.reviewStatus]));
    } else if (activeTab === 'PURCHASES') {
      exportCsv('vendor-purchases.csv', ['Vendor', 'PO Count', 'Fulfilled', 'Discrepancies', 'Total Spend'],
        (intel?.vendorPerformance || []).map((v: any) => [v.vendorName, v.poCount, v.receivedCount, v.discrepancyCount, v.totalSpend]));
    } else if (activeTab === 'WASTE') {
      exportCsv('waste-report.csv', ['Date', 'Material', 'Location', 'Quantity', 'Unit', 'Reason', 'Classification', 'Cost Impact', 'Recorded By'],
        filteredWaste.map(w => [w.recordedAt, w.materialName, w.locationName, w.quantity, w.unit, w.reason, w.entryClassification || 'CONFIRMED_WASTE', w.costImpact, w.recordedBy || '-']));
    } else if (activeTab === 'MOVEMENTS') {
      exportCsv('stock-movements.csv', ['ID', 'Date', 'Type', 'Material', 'Location', 'Before', 'Delta', 'After', 'Unit', 'User', 'Reason'],
        filteredMovements.map(m => [m.id, m.createdAt, m.movementType, m.materialName, m.locationName, m.balanceBefore, m.quantityDelta, m.balanceAfter, m.unit, m.createdBy, m.reason || m.notes]));
    } else if (activeTab === 'AUDIT_LOGS') {
      exportCsv('inventory-audit-logs.csv', ['Time', 'Module', 'Action', 'Actor', 'Summary'],
        filteredAuditLogs.map(a => [a.createdAt, a.module, a.action, a.actor, a.summary]));
    } else {
      exportCsv('food-cost-recipes.csv', ['Dish', 'Mode', 'Selling Price', 'Cost/Unit', 'Gross Profit', 'Margin %'],
        filteredRecipes.map(r => [r.dishName, r.consumptionMode, r.sellingPrice, r.costPerServing, r.grossProfit, r.grossMarginPercent]));
    }
  };

  const tabs: { id: ReportTab; label: string }[] = [
    { id: 'SUMMARY', label: 'Summary & Branch Stock' },
    { id: 'LOW_STOCK', label: 'Low-Stock & Expiry' },
    { id: 'VALUATION', label: 'Stock Valuation' },
    { id: 'CONSUMPTION', label: 'Material Consumption' },
    { id: 'PRODUCTION', label: 'Production & Cost/kg' },
    { id: 'VARIANCE', label: 'Actual vs Expected' },
    { id: 'PURCHASES', label: 'Purchases & Vendors' },
    { id: 'WASTE', label: 'Waste Report' },
    { id: 'MOVEMENTS', label: 'Movement Ledger' },
    { id: 'FOOD_COST', label: 'Food Cost & Profit' },
    ...(canViewFinancial ? [{ id: 'AUDIT_LOGS' as ReportTab, label: 'Audit Trail' }] : []),
  ];

  return (
    <div style={S.page}>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: '1rem', marginBottom: '1rem' }}>
        <div>
          <h1 style={{ fontSize: '1.5rem', fontWeight: 700, color: '#0f172a', margin: 0 }}>Inventory Reports & Food Cost Intelligence</h1>
          <p style={{ color: '#64748b', margin: '0.3rem 0 0 0', fontSize: '0.875rem' }}>
            Real-time stock valuation, production cost/kg, usage variances, vendor performance, and food cost %
          </p>
        </div>
        <div style={{ display: 'flex', gap: '0.5rem', flexWrap: 'wrap' }}>
          <button onClick={handleExportCurrentTab} style={{ display: 'inline-flex', alignItems: 'center', gap: '0.4rem', backgroundColor: '#059669', color: 'white', padding: '0.55rem 0.95rem', borderRadius: '8px', border: 'none', fontSize: '0.84rem', fontWeight: 600, cursor: 'pointer' }}>
            <Icons.Download size={15} /> Export CSV
          </button>
          <button onClick={() => window.print()} style={{ display: 'inline-flex', alignItems: 'center', gap: '0.4rem', backgroundColor: 'white', color: '#334155', padding: '0.55rem 0.95rem', borderRadius: '8px', border: '1px solid #cbd5e1', fontSize: '0.84rem', fontWeight: 600, cursor: 'pointer' }}>
            <Icons.Printer size={15} /> Print
          </button>
          <button onClick={() => loadData()} style={{ display: 'inline-flex', alignItems: 'center', gap: '0.4rem', backgroundColor: 'white', color: '#334155', padding: '0.55rem 0.95rem', borderRadius: '8px', border: '1px solid #cbd5e1', fontSize: '0.84rem', fontWeight: 600, cursor: 'pointer' }}>
            <Icons.RefreshCw size={15} /> {loading ? 'Refreshing...' : 'Refresh'}
          </button>
        </div>
      </div>

      {error && (
        <div style={{ padding: '0.75rem 1rem', borderRadius: '8px', backgroundColor: '#fef2f2', color: '#b91c1c', border: '1px solid #fecaca', marginBottom: '1rem', fontSize: '0.85rem', fontWeight: 600 }}>
          {error}
        </div>
      )}

      {/* Filters */}
      <div style={{ ...S.card, padding: '0.8rem 1rem', marginBottom: '1.1rem', display: 'flex', gap: '0.6rem', flexWrap: 'wrap', alignItems: 'center' }}>
        <input type="date" value={filters.startDate} onChange={e => setFilters({ ...filters, startDate: e.target.value })} style={S.input} title="Start Date" />
        <input type="date" value={filters.endDate} onChange={e => setFilters({ ...filters, endDate: e.target.value })} style={S.input} title="End Date" />
        <select value={filters.branchId} onChange={e => setFilters({ ...filters, branchId: e.target.value })} style={S.input}>
          <option value="">All Branches</option>
          {branches.map(b => <option key={b.id} value={b.id}>{b.name}</option>)}
        </select>
        <select value={filters.categoryId} onChange={e => setFilters({ ...filters, categoryId: e.target.value })} style={S.input}>
          <option value="">All Categories</option>
          {categories.map(c => <option key={c.id} value={c.id}>{c.name}</option>)}
        </select>
        <select value={filters.dishId} onChange={e => setFilters({ ...filters, dishId: e.target.value })} style={S.input}>
          <option value="">All Dishes</option>
          {recipes.map(r => <option key={r.dishId} value={r.dishId}>{r.dishName}</option>)}
        </select>
        <select value={filters.materialId} onChange={e => setFilters({ ...filters, materialId: e.target.value })} style={S.input}>
          <option value="">All Materials</option>
          {materials.map(m => <option key={m.id} value={m.id}>{m.name}</option>)}
        </select>
        <select value={filters.vendorId} onChange={e => setFilters({ ...filters, vendorId: e.target.value })} style={S.input}>
          <option value="">All Vendors</option>
          {vendors.map(v => <option key={v.id} value={v.id}>{v.name}</option>)}
        </select>
        <button onClick={() => loadData()} style={{ padding: '0.48rem 0.9rem', backgroundColor: '#0284c7', color: 'white', border: 'none', borderRadius: '8px', fontSize: '0.82rem', fontWeight: 600, cursor: 'pointer' }}>
          Apply Filters
        </button>
        <button onClick={() => { setFilters(EMPTY_FILTERS); loadData(EMPTY_FILTERS); }} style={{ padding: '0.48rem 0.75rem', backgroundColor: '#f8fafc', color: '#475569', border: '1px solid #cbd5e1', borderRadius: '8px', fontSize: '0.82rem', fontWeight: 600, cursor: 'pointer' }}>
          Reset
        </button>
      </div>

      {summary && (
        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(185px, 1fr))', gap: '0.85rem', marginBottom: '1.15rem' }}>
          <div style={{ ...S.card, padding: '0.95rem 1.15rem' }}>
            <div style={{ fontSize: '0.75rem', fontWeight: 600, color: '#64748b' }}>Total Stock Valuation</div>
            <div style={{ fontSize: '1.45rem', fontWeight: 700, color: '#059669', marginTop: '0.2rem' }}>₹{Number(summary.totalStockValuation || 0).toFixed(2)}</div>
            <div style={{ fontSize: '0.7rem', color: '#94a3b8' }}>Filtered view: ₹{totalFilteredValuation.toFixed(2)}</div>
          </div>
          <div style={{ ...S.card, padding: '0.95rem 1.15rem' }}>
            <div style={{ fontSize: '0.75rem', fontWeight: 600, color: '#64748b' }}>POS Revenue (Period)</div>
            <div style={{ fontSize: '1.45rem', fontWeight: 700, color: '#0f172a', marginTop: '0.2rem' }}>₹{Number(intel?.posRevenue || 0).toFixed(2)}</div>
          </div>
          <div style={{ ...S.card, padding: '0.95rem 1.15rem' }}>
            <div style={{ fontSize: '0.75rem', fontWeight: 600, color: '#64748b' }}>Food Cost %</div>
            <div style={{ fontSize: '1.45rem', fontWeight: 700, color: '#0284c7', marginTop: '0.2rem' }}>{Number(intel?.foodCostPercent || 0).toFixed(1)}%</div>
            <div style={{ fontSize: '0.7rem', color: '#94a3b8' }}>COGS ₹{Number(intel?.totalConsumptionCost || 0).toFixed(2)}</div>
          </div>
          <div style={{ ...S.card, padding: '0.95rem 1.15rem' }}>
            <div style={{ fontSize: '0.75rem', fontWeight: 600, color: '#64748b' }}>Low Stock / Expiry</div>
            <div style={{ fontSize: '1.45rem', fontWeight: 700, color: '#d97706', marginTop: '0.2rem' }}>{filteredAlerts.length} / {filteredExpiryAlerts.length}</div>
            <div style={{ fontSize: '0.7rem', color: '#94a3b8' }}>{summary.pendingVarianceCount || 0} variance review(s)</div>
          </div>
          <div style={{ ...S.card, padding: '0.95rem 1.15rem' }}>
            <div style={{ fontSize: '0.75rem', fontWeight: 600, color: '#64748b' }}>Total Waste Cost</div>
            <div style={{ fontSize: '1.45rem', fontWeight: 700, color: '#dc2626', marginTop: '0.2rem' }}>₹{Number(summary.totalWasteCost || 0).toFixed(2)}</div>
          </div>
        </div>
      )}

      <div style={{ borderBottom: '1px solid #e2e8f0', display: 'flex', gap: '1.1rem', flexWrap: 'wrap', marginBottom: '1.15rem' }}>
        {tabs.map(t => {
          const active = activeTab === t.id;
          return (
            <button key={t.id} onClick={() => setActiveTab(t.id)} style={{
              padding: '0.55rem 0.1rem', background: 'none', border: 'none',
              borderBottom: active ? '2px solid #0284c7' : '2px solid transparent',
              color: active ? '#0284c7' : '#64748b', fontWeight: active ? 700 : 500, fontSize: '0.83rem', cursor: 'pointer',
            }}>
              {t.label}
            </button>
          );
        })}
      </div>

      {loading && !summary ? (
        <div style={{ ...S.card, padding: '2.5rem', textAlign: 'center', color: '#64748b' }}>Loading inventory intelligence reports...</div>
      ) : (
        <>
          {activeTab === 'SUMMARY' && (
            <div style={{ display: 'flex', flexDirection: 'column', gap: '1rem' }}>
              {(intel?.branchInventory || []).length > 0 && (
                <div style={{ ...S.card, overflow: 'hidden' }}>
                  <div style={{ padding: '0.85rem 1rem', borderBottom: '1px solid #e2e8f0', fontWeight: 700 }}>Branch-Wise Stock Valuation</div>
                  <table style={{ width: '100%', borderCollapse: 'collapse' }}>
                    <thead><tr><th style={S.th}>Branch</th><th style={{ ...S.th, textAlign: 'right' }}>Stock Valuation</th></tr></thead>
                    <tbody>
                      {intel.branchInventory.map((b: any) => (
                        <tr key={b.branchId}><td style={{ ...S.td, fontWeight: 600 }}>{b.branchName}</td><td style={{ ...S.td, textAlign: 'right', fontWeight: 700 }}>₹{Number(b.stockValuation).toFixed(2)}</td></tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
              <div style={{ ...S.card, overflow: 'hidden' }}>
                <div style={{ padding: '0.85rem 1rem', borderBottom: '1px solid #e2e8f0', fontWeight: 700 }}>Current Stock Summary</div>
                <table style={{ width: '100%', borderCollapse: 'collapse' }}>
                  <thead><tr><th style={S.th}>Material</th><th style={S.th}>Category</th><th style={{ ...S.th, textAlign: 'right' }}>Stock</th><th style={{ ...S.th, textAlign: 'right' }}>Avg Cost</th><th style={{ ...S.th, textAlign: 'right' }}>Valuation</th></tr></thead>
                  <tbody>
                    {filteredMaterials.map(m => (
                      <tr key={m.id}>
                        <td style={{ ...S.td, fontWeight: 600 }}>{m.name}</td><td style={S.td}>{m.categoryName}</td>
                        <td style={{ ...S.td, textAlign: 'right' }}>{Number(m.currentStock).toFixed(2)} {m.consumptionUnit}</td>
                        <td style={{ ...S.td, textAlign: 'right' }}>₹{Number(m.averageCost).toFixed(2)}</td>
                        <td style={{ ...S.td, textAlign: 'right', fontWeight: 700 }}>₹{Number(m.stockValuation).toFixed(2)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </div>
          )}

          {activeTab === 'VALUATION' && (
            <div style={{ ...S.card, overflow: 'hidden' }}>
              <table style={{ width: '100%', borderCollapse: 'collapse' }}>
                <thead><tr><th style={S.th}>Material</th><th style={S.th}>Category</th><th style={{ ...S.th, textAlign: 'right' }}>Stock</th><th style={{ ...S.th, textAlign: 'right' }}>Avg Cost</th><th style={{ ...S.th, textAlign: 'right' }}>Valuation</th></tr></thead>
                <tbody>
                  {filteredMaterials.map(m => (
                    <tr key={m.id}>
                      <td style={{ ...S.td, fontWeight: 600 }}>{m.name}</td><td style={S.td}>{m.categoryName}</td>
                      <td style={{ ...S.td, textAlign: 'right' }}>{Number(m.currentStock).toFixed(2)} {m.consumptionUnit}</td>
                      <td style={{ ...S.td, textAlign: 'right' }}>₹{Number(m.averageCost).toFixed(2)}</td>
                      <td style={{ ...S.td, textAlign: 'right', fontWeight: 700 }}>₹{Number(m.stockValuation).toFixed(2)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}

          {activeTab === 'LOW_STOCK' && (
            <div style={{ display: 'flex', flexDirection: 'column', gap: '1rem' }}>
              <div style={{ ...S.card, overflow: 'hidden' }}>
                <div style={{ padding: '0.85rem 1rem', borderBottom: '1px solid #e2e8f0', fontWeight: 700 }}>Low-Stock & Out-of-Stock Alerts</div>
                {filteredAlerts.length === 0 ? <div style={{ padding: '1.5rem', textAlign: 'center', color: '#94a3b8' }}>All filtered materials are above reorder levels.</div> : filteredAlerts.map((a: any) => (
                  <div key={a.materialId} style={{ padding: '0.85rem 1rem', borderBottom: '1px solid #f1f5f9', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                    <div><strong>{a.materialName}</strong><div style={{ fontSize: '0.75rem', color: '#64748b' }}>Current: {a.currentStock} {a.consumptionUnit} • Reorder: {a.reorderLevel}</div></div>
                    <span style={{ padding: '0.2rem 0.55rem', borderRadius: '999px', fontSize: '0.75rem', fontWeight: 600, backgroundColor: a.severity === 'OUT_OF_STOCK' ? '#ffe4e6' : '#fef3c7', color: a.severity === 'OUT_OF_STOCK' ? '#be123c' : '#b45309' }}>{a.severity}</span>
                  </div>
                ))}
              </div>
              <div style={{ ...S.card, overflow: 'hidden' }}>
                <div style={{ padding: '0.85rem 1rem', borderBottom: '1px solid #e2e8f0', fontWeight: 700 }}>Expiry / Near-Expiry Batches</div>
                {filteredExpiryAlerts.length === 0 ? <div style={{ padding: '1.5rem', textAlign: 'center', color: '#94a3b8' }}>No expired or expiring batches.</div> : filteredExpiryAlerts.map((b: any) => (
                  <div key={b.batchId} style={{ padding: '0.85rem 1rem', borderBottom: '1px solid #f1f5f9', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                    <div><strong>{b.materialName} ({b.batchNumber})</strong><div style={{ fontSize: '0.75rem', color: '#64748b' }}>{b.locationName} • Qty: {b.remainingQty} {b.unit} • Expiry: {b.expiryDate}</div></div>
                    <span style={{ padding: '0.2rem 0.55rem', borderRadius: '999px', fontSize: '0.75rem', fontWeight: 600, backgroundColor: b.severity === 'EXPIRED' ? '#ffe4e6' : '#fef3c7', color: b.severity === 'EXPIRED' ? '#be123c' : '#b45309' }}>{b.severity}</span>
                  </div>
                ))}
              </div>
            </div>
          )}

          {activeTab === 'CONSUMPTION' && (
            <div style={{ ...S.card, overflow: 'hidden' }}>
              <table style={{ width: '100%', borderCollapse: 'collapse' }}>
                <thead><tr><th style={S.th}>Material</th><th style={{ ...S.th, textAlign: 'right' }}>Consumed Qty</th><th style={{ ...S.th, textAlign: 'right' }}>Consumed Cost</th><th style={{ ...S.th, textAlign: 'right' }}>Remaining Stock</th></tr></thead>
                <tbody>
                  {(intel?.materialConsumption || []).map((c: any) => (
                    <tr key={c.materialId}>
                      <td style={{ ...S.td, fontWeight: 600 }}>{c.materialName}</td>
                      <td style={{ ...S.td, textAlign: 'right', fontWeight: 600 }}>{c.consumedQty} {c.unit}</td>
                      <td style={{ ...S.td, textAlign: 'right', color: '#dc2626', fontWeight: 700 }}>₹{Number(c.consumedCost).toFixed(2)}</td>
                      <td style={{ ...S.td, textAlign: 'right' }}>{c.currentStock} {c.unit}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}

          {activeTab === 'PRODUCTION' && (
            <div style={{ ...S.card, overflow: 'hidden' }}>
              <table style={{ width: '100%', borderCollapse: 'collapse' }}>
                <thead><tr><th style={S.th}>Batch #</th><th style={S.th}>Dish</th><th style={S.th}>Status</th><th style={{ ...S.th, textAlign: 'right' }}>Produced</th><th style={{ ...S.th, textAlign: 'right' }}>Actual Cost</th><th style={{ ...S.th, textAlign: 'right' }}>Cost / Unit</th><th style={S.th}>Chef</th></tr></thead>
                <tbody>
                  {(intel?.productionHistory || []).map((p: any) => (
                    <tr key={p.batchNumber}>
                      <td style={{ ...S.td, fontWeight: 600 }}>{p.batchNumber}</td>
                      <td style={S.td}>{p.dishName}</td>
                      <td style={S.td}>{p.status}</td>
                      <td style={{ ...S.td, textAlign: 'right' }}>{p.producedQty} {p.yieldUnit}</td>
                      <td style={{ ...S.td, textAlign: 'right', fontWeight: 700 }}>₹{Number(p.actualCost).toFixed(2)}</td>
                      <td style={{ ...S.td, textAlign: 'right', color: '#0284c7', fontWeight: 700 }}>₹{Number(p.costPerUnit).toFixed(2)}/{p.yieldUnit}</td>
                      <td style={S.td}>{p.createdBy}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}

          {activeTab === 'VARIANCE' && (
            <div style={{ ...S.card, overflow: 'hidden' }}>
              <table style={{ width: '100%', borderCollapse: 'collapse' }}>
                <thead><tr><th style={S.th}>Batch</th><th style={S.th}>Material</th><th style={{ ...S.th, textAlign: 'right' }}>Expected</th><th style={{ ...S.th, textAlign: 'right' }}>Actual</th><th style={{ ...S.th, textAlign: 'right' }}>Variance %</th><th style={S.th}>Classification</th></tr></thead>
                <tbody>
                  {(intel?.variances || []).map((v: any) => (
                    <tr key={v.id}>
                      <td style={{ ...S.td, fontWeight: 600 }}>{v.batchNumber}</td>
                      <td style={S.td}>{v.materialName}</td>
                      <td style={{ ...S.td, textAlign: 'right' }}>{v.expectedQty} {v.unit}</td>
                      <td style={{ ...S.td, textAlign: 'right' }}>{v.actualQty} {v.unit}</td>
                      <td style={{ ...S.td, textAlign: 'right', fontWeight: 700, color: Number(v.varianceQty) > 0 ? '#dc2626' : '#059669' }}>{v.varianceQty} ({v.variancePercent}%)</td>
                      <td style={S.td}>{v.classification} ({v.reviewStatus})</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}

          {activeTab === 'PURCHASES' && (
            <div style={{ display: 'flex', flexDirection: 'column', gap: '1rem' }}>
              <div style={{ ...S.card, overflow: 'hidden' }}>
                <div style={{ padding: '0.85rem 1rem', borderBottom: '1px solid #e2e8f0', fontWeight: 700 }}>Vendor Performance</div>
                <table style={{ width: '100%', borderCollapse: 'collapse' }}>
                  <thead><tr><th style={S.th}>Vendor</th><th style={{ ...S.th, textAlign: 'right' }}>Total POs</th><th style={{ ...S.th, textAlign: 'right' }}>Fulfilled</th><th style={{ ...S.th, textAlign: 'right' }}>Discrepancies</th><th style={{ ...S.th, textAlign: 'right' }}>Total Spend</th></tr></thead>
                  <tbody>
                    {(intel?.vendorPerformance || []).map((v: any) => (
                      <tr key={v.vendorId}>
                        <td style={{ ...S.td, fontWeight: 600 }}>{v.vendorName}</td>
                        <td style={{ ...S.td, textAlign: 'right' }}>{v.poCount}</td>
                        <td style={{ ...S.td, textAlign: 'right' }}>{v.receivedCount}</td>
                        <td style={{ ...S.td, textAlign: 'right', color: v.discrepancyCount > 0 ? '#dc2626' : '#059669', fontWeight: 600 }}>{v.discrepancyCount}</td>
                        <td style={{ ...S.td, textAlign: 'right', fontWeight: 700 }}>₹{Number(v.totalSpend).toFixed(2)}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              <div style={{ ...S.card, overflow: 'hidden' }}>
                <div style={{ padding: '0.85rem 1rem', borderBottom: '1px solid #e2e8f0', fontWeight: 700 }}>Invoice Discrepancies & Goods Receipts</div>
                <table style={{ width: '100%', borderCollapse: 'collapse' }}>
                  <thead><tr><th style={S.th}>GRN # / Invoice</th><th style={S.th}>Vendor</th><th style={S.th}>Location / Summary</th><th style={{ ...S.th, textAlign: 'right' }}>Amount</th></tr></thead>
                  <tbody>
                    {filteredGrns.map(g => (
                      <tr key={g.id}><td style={{ ...S.td, fontWeight: 600 }}>{g.grnNumber}</td><td style={S.td}>{g.vendorName}</td><td style={S.td}>{g.locationName}</td><td style={{ ...S.td, textAlign: 'right', fontWeight: 600 }}>₹{Number(g.totalAmount).toFixed(2)}</td></tr>
                    ))}
                    {(intel?.invoiceDiscrepancies || []).map((d: any) => (
                      <tr key={`inv-${d.id}`}><td style={{ ...S.td, fontWeight: 600 }}>Inv: {d.invoiceNumber}</td><td style={S.td}>{d.vendorName}</td><td style={S.td}>{d.status} — {d.discrepancySummary}</td><td style={{ ...S.td, textAlign: 'right', fontWeight: 600 }}>₹{Number(d.totalAmount).toFixed(2)}</td></tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </div>
          )}

          {activeTab === 'WASTE' && (
            <div style={{ ...S.card, overflow: 'hidden' }}>
              <table style={{ width: '100%', borderCollapse: 'collapse' }}>
                <thead><tr><th style={S.th}>Material</th><th style={S.th}>Location</th><th style={{ ...S.th, textAlign: 'right' }}>Quantity</th><th style={S.th}>Reason / Class</th><th style={{ ...S.th, textAlign: 'right' }}>Cost Impact</th></tr></thead>
                <tbody>
                  {filteredWaste.map(w => (
                    <tr key={w.id}><td style={{ ...S.td, fontWeight: 600 }}>{w.materialName}</td><td style={S.td}>{w.locationName}</td><td style={{ ...S.td, textAlign: 'right' }}>{w.quantity} {w.unit}</td><td style={{ ...S.td, color: '#be123c', fontWeight: 600 }}>{w.reason} ({w.entryClassification || 'CONFIRMED_WASTE'})</td><td style={{ ...S.td, textAlign: 'right', fontWeight: 700, color: '#dc2626' }}>₹{Number(w.costImpact).toFixed(2)}</td></tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}

          {activeTab === 'MOVEMENTS' && (
            <div style={{ ...S.card, overflow: 'hidden' }}>
              <table style={{ width: '100%', borderCollapse: 'collapse' }}>
                <thead>
                  <tr><th style={S.th}>ID / Time</th><th style={S.th}>Type</th><th style={S.th}>Material</th><th style={S.th}>Location</th><th style={{ ...S.th, textAlign: 'right' }}>Before</th><th style={{ ...S.th, textAlign: 'right' }}>Delta</th><th style={{ ...S.th, textAlign: 'right' }}>After</th><th style={S.th}>User / Notes</th></tr>
                </thead>
                <tbody>
                  {filteredMovements.map(m => (
                    <tr key={m.id}>
                      <td style={{ ...S.td, fontSize: '0.75rem' }}>#{m.id}<br />{(m.createdAt || '').slice(0, 16).replace('T', ' ')}</td>
                      <td style={{ ...S.td, fontWeight: 600, fontSize: '0.78rem' }}>{m.movementType}</td>
                      <td style={{ ...S.td, fontWeight: 600 }}>{m.materialName}</td>
                      <td style={S.td}>{m.locationName}</td>
                      <td style={{ ...S.td, textAlign: 'right' }}>{m.balanceBefore ?? '-'} {m.unit}</td>
                      <td style={{ ...S.td, textAlign: 'right', fontWeight: 700, color: Number(m.quantityDelta) >= 0 ? '#059669' : '#dc2626' }}>{Number(m.quantityDelta) >= 0 ? `+${m.quantityDelta}` : m.quantityDelta} {m.unit}</td>
                      <td style={{ ...S.td, textAlign: 'right' }}>{m.balanceAfter} {m.unit}</td>
                      <td style={S.td}>{m.createdBy || '-'} • {m.reason || m.notes || '-'}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}

          {activeTab === 'FOOD_COST' && (
            <div style={{ ...S.card, overflow: 'hidden' }}>
              <table style={{ width: '100%', borderCollapse: 'collapse' }}>
                <thead>
                  <tr><th style={S.th}>Dish</th><th style={S.th}>POS Mode</th><th style={{ ...S.th, textAlign: 'right' }}>Selling Price</th><th style={{ ...S.th, textAlign: 'right' }}>Recipe Cost / Unit</th><th style={{ ...S.th, width: '180px' }}>Food Cost %</th><th style={{ ...S.th, textAlign: 'right' }}>Gross Profit</th></tr>
                </thead>
                <tbody>
                  {filteredRecipes.map(r => {
                    const fcPct = Number(r.sellingPrice) > 0 ? (Number(r.costPerServing) * 100) / Number(r.sellingPrice) : 0;
                    const barColor = fcPct > 38 ? '#dc2626' : (fcPct > 28 ? '#d97706' : '#059669');
                    return (
                      <tr key={r.id}>
                        <td style={{ ...S.td, fontWeight: 600 }}>
                          <div style={{ display: 'flex', alignItems: 'center', gap: '0.55rem' }}>
                            <DishImage dish={r} alt={r.dishName} size="thumb" />
                            <span>{r.dishName}</span>
                          </div>
                        </td>
                        <td style={S.td}>{r.consumptionMode || 'MADE_TO_ORDER'}</td>
                        <td style={{ ...S.td, textAlign: 'right' }}>₹{Number(r.sellingPrice).toFixed(2)}</td>
                        <td style={{ ...S.td, textAlign: 'right' }}>₹{Number(r.costPerServing).toFixed(2)}</td>
                        <td style={S.td}>
                          <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: '0.76rem', fontWeight: 700, color: barColor, marginBottom: '0.2rem' }}>
                            <span>{fcPct.toFixed(1)}%</span>
                          </div>
                          <div style={{ width: '100%', height: '6px', backgroundColor: '#f1f5f9', borderRadius: '999px', overflow: 'hidden' }}>
                            <div style={{ width: `${Math.min(100, fcPct)}%`, height: '100%', backgroundColor: barColor, borderRadius: '999px' }} />
                          </div>
                        </td>
                        <td style={{ ...S.td, textAlign: 'right', fontWeight: 700, color: '#059669' }}>₹{Number(r.grossMargin).toFixed(2)} ({Number(r.grossMarginPercent).toFixed(1)}%)</td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          )}

          {activeTab === 'AUDIT_LOGS' && (
            <div style={{ ...S.card, overflow: 'hidden' }}>
              <table style={{ width: '100%', borderCollapse: 'collapse' }}>
                <thead><tr><th style={S.th}>Time</th><th style={S.th}>Module / Action</th><th style={S.th}>Actor</th><th style={S.th}>Summary</th></tr></thead>
                <tbody>
                  {filteredAuditLogs.length === 0 ? <tr><td colSpan={4} style={{ ...S.td, textAlign: 'center', color: '#94a3b8' }}>No audit log records yet.</td></tr> : filteredAuditLogs.map(a => (
                    <tr key={a.id}>
                      <td style={{ ...S.td, fontSize: '0.76rem' }}>{(a.createdAt || '').slice(0, 16).replace('T', ' ')}</td>
                      <td style={{ ...S.td, fontWeight: 600 }}>{a.module} / {a.action}</td>
                      <td style={S.td}>{a.actor}</td>
                      <td style={S.td}>{a.summary}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </>
      )}
    </div>
  );
}
