import React, { useEffect, useMemo, useState } from 'react';
import * as Icons from 'lucide-react';
import { apiFetch, fetchInventoryPermissions, makeIdempotencyKey } from '../../api';

interface LocationStock {
  materialId: number;
  materialName: string;
  sku?: string | null;
  consumptionUnit: string;
  quantity: number;
  valuation: number;
}

interface StorageLocation {
  id: number;
  name: string;
  locationCode?: string | null;
  barcode?: string | null;
  zoneType: string;
  parentId?: number | null;
  parentName?: string | null;
  branchId?: number | null;
  branchName?: string | null;
  capacityLimit: number | null;
  capacityUnit: string | null;
  temperatureRange?: string | null;
  description: string | null;
  isActive: boolean;
  isArchived?: boolean;
  childCount?: number;
  hierarchyPath?: string;
  materialCount?: number;
  nonZeroMaterialCount?: number;
  totalQuantity: number;
  totalValuation: number;
  usedCapacity?: number;
  availableCapacity?: number | null;
  utilizationPct?: number | null;
  capacityStatus?: 'NO_LIMIT' | 'NORMAL' | 'NEAR_FULL' | 'FULL';
  unitMismatch?: boolean;
  stocks: LocationStock[];
}

interface Transfer {
  id: number;
  transferNumber: string;
  fromLocationId: number;
  fromLocationName: string;
  toLocationId: number;
  toLocationName: string;
  branchName?: string;
  status: string;
  transferDate?: string;
  reason?: string;
  notes?: string;
  createdBy?: string;
  createdAt: string;
  items: { materialId: number; materialName: string; unit: string; quantity: number }[];
}

interface Movement {
  id: number;
  movementType: string;
  materialId: number;
  materialName: string;
  unit: string;
  locationId?: number | null;
  locationName?: string | null;
  branchName?: string | null;
  quantityDelta: number;
  balanceAfter: number;
  referenceType?: string | null;
  referenceId?: number | null;
  notes?: string | null;
  createdBy?: string | null;
  createdAt: string;
}

interface Material {
  id: number;
  name: string;
  sku?: string;
  consumptionUnit: string;
}

interface BranchOption {
  id: number;
  name: string;
}

interface DashboardSummary {
  totalLocations: number;
  activeLocations: number;
  totalMaterialsStored: number;
  totalValuation: number;
  overallUtilizationPct: number;
  nearFullCount: number;
}

type TabKey = 'overview' | 'hierarchy' | 'stock' | 'transfers' | 'history';

const LOCATION_TYPES = ['WAREHOUSE', 'ZONE', 'ROOM', 'FREEZER', 'REFRIGERATOR', 'RACK', 'SHELF'] as const;
const TRANSFER_REASONS = ['Restocking', 'Kitchen Prep', 'Temperature Control', 'Space Optimization', 'Receiving Putaway', 'Other'];

const S = {
  page: { fontFamily: 'Inter, -apple-system, BlinkMacSystemFont, sans-serif', color: '#0f172a', maxWidth: '1400px' } as React.CSSProperties,
  card: { backgroundColor: '#ffffff', borderRadius: '12px', border: '1px solid #e2e8f0', boxShadow: '0 1px 2px rgba(15,23,42,0.04)' } as React.CSSProperties,
  kpiCard: { backgroundColor: '#ffffff', borderRadius: '12px', border: '1px solid #e2e8f0', padding: '1rem 1.15rem', boxShadow: '0 1px 2px rgba(15,23,42,0.04)' } as React.CSSProperties,
  input: {
    width: '100%', padding: '0.52rem 0.75rem', border: '1px solid #cbd5e1', borderRadius: '8px',
    fontSize: '0.85rem', backgroundColor: '#ffffff', color: '#0f172a', boxSizing: 'border-box', outline: 'none',
  } as React.CSSProperties,
  label: { display: 'block', fontSize: '0.75rem', fontWeight: 600, color: '#475569', marginBottom: '0.3rem' } as React.CSSProperties,
  btn: (bg: string, color = '#ffffff', border = '1px solid transparent'): React.CSSProperties => ({
    display: 'inline-flex', alignItems: 'center', gap: '0.4rem', backgroundColor: bg, color,
    padding: '0.55rem 0.95rem', borderRadius: '8px', border, fontSize: '0.82rem', fontWeight: 600,
    cursor: 'pointer', whiteSpace: 'nowrap',
  }),
  smallBtn: (bg: string, color = '#334155', border = '1px solid #e2e8f0'): React.CSSProperties => ({
    display: 'inline-flex', alignItems: 'center', gap: '0.3rem', backgroundColor: bg, color,
    padding: '0.34rem 0.62rem', borderRadius: '6px', border, fontSize: '0.76rem', fontWeight: 600,
    cursor: 'pointer', whiteSpace: 'nowrap',
  }),
  th: {
    padding: '0.7rem 0.9rem', fontSize: '0.72rem', fontWeight: 700, color: '#64748b',
    textTransform: 'uppercase', letterSpacing: '0.04em', backgroundColor: '#f8fafc',
    borderBottom: '1px solid #e2e8f0', textAlign: 'left', whiteSpace: 'nowrap',
  } as React.CSSProperties,
  td: {
    padding: '0.78rem 0.9rem', fontSize: '0.84rem', borderBottom: '1px solid #f1f5f9',
    color: '#1e293b', verticalAlign: 'middle',
  } as React.CSSProperties,
  badge: (bg: string, color: string, border = 'transparent'): React.CSSProperties => ({
    display: 'inline-flex', alignItems: 'center', gap: '0.25rem',
    padding: '0.18rem 0.55rem', borderRadius: '999px', fontSize: '0.72rem',
    fontWeight: 600, backgroundColor: bg, color, border: `1px solid ${border}`, whiteSpace: 'nowrap',
  }),
  modalOverlay: {
    position: 'fixed', inset: 0, zIndex: 1000, backgroundColor: 'rgba(15,23,42,0.48)',
    display: 'flex', alignItems: 'center', justifyContent: 'center', padding: '1rem',
  } as React.CSSProperties,
  modalBox: (maxWidth = '600px'): React.CSSProperties => ({
    backgroundColor: '#ffffff', borderRadius: '14px', width: '100%', maxWidth,
    maxHeight: '90vh', overflowY: 'auto', boxShadow: '0 20px 40px rgba(15,23,42,0.18)',
    border: '1px solid #e2e8f0',
  }),
};

const emptyLocForm = () => ({
  id: 0,
  name: '',
  locationCode: '',
  barcode: '',
  zoneType: 'WAREHOUSE',
  parentId: '',
  branchId: '',
  capacityLimit: '',
  capacityUnit: 'kg',
  temperatureRange: '',
  description: '',
  isActive: true,
});

const newIdempotencyKey = () => makeIdempotencyKey('trf');

async function fetchJson(url: string, options: RequestInit = {}) {
  const headers: Record<string, string> = {
    ...(options.headers as Record<string, string> || {}),
  };
  if (options.body && !headers['Content-Type']) {
    headers['Content-Type'] = 'application/json';
  }
  const res = await apiFetch(url, { ...options, headers });
  const text = await res.text();
  const data = text ? JSON.parse(text) : null;
  if (!res.ok) {
    throw new Error(data?.message || `Request failed (${res.status})`);
  }
  return data;
}

export default function StorageManagement() {
  const [activeTab, setActiveTab] = useState<TabKey>('overview');
  const [summary, setSummary] = useState<DashboardSummary>({
    totalLocations: 0, activeLocations: 0, totalMaterialsStored: 0,
    totalValuation: 0, overallUtilizationPct: 0, nearFullCount: 0,
  });
  const [locations, setLocations] = useState<StorageLocation[]>([]);
  const [branches, setBranches] = useState<BranchOption[]>([]);
  const [transfers, setTransfers] = useState<Transfer[]>([]);
  const [movements, setMovements] = useState<Movement[]>([]);
  const [materials, setMaterials] = useState<Material[]>([]);
  const [permissions, setPermissions] = useState<string[] | null>(null);
  const [loading, setLoading] = useState(true);

  const canPerm = (perm: string) => permissions === null || permissions.includes(perm);

  const [search, setSearch] = useState('');
  const [typeFilter, setTypeFilter] = useState('');
  const [branchFilter, setBranchFilter] = useState('');
  const [statusFilter, setStatusFilter] = useState<'ACTIVE' | 'INACTIVE' | 'ARCHIVED' | 'ALL'>('ACTIVE');

  const [movLocFilter, setMovLocFilter] = useState('');
  const [movMatFilter, setMovMatFilter] = useState('');
  const [movTypeFilter, setMovTypeFilter] = useState('');

  const [showLocModal, setShowLocModal] = useState(false);
  const [locForm, setLocForm] = useState(emptyLocForm());

  const [detailLoc, setDetailLoc] = useState<StorageLocation | null>(null);
  const [assignMaterialId, setAssignMaterialId] = useState('');

  const [showTransferModal, setShowTransferModal] = useState(false);
  const [transferForm, setTransferForm] = useState({
    fromLocationId: '',
    toLocationId: '',
    materialId: '',
    quantity: '',
    transferDate: new Date().toISOString().slice(0, 10),
    reason: 'Restocking',
    notes: '',
    idempotencyKey: newIdempotencyKey(),
  });
  const [submitting, setSubmitting] = useState(false);

  const [showBarcodeModal, setShowBarcodeModal] = useState(false);
  const [barcodeQuery, setBarcodeQuery] = useState('');
  const [barcodeResult, setBarcodeResult] = useState<StorageLocation | null>(null);

  const [materialHistoryTarget, setMaterialHistoryTarget] = useState<{ id: number; name: string } | null>(null);
  const [materialHistoryRows, setMaterialHistoryRows] = useState<Movement[]>([]);

  const [toast, setToast] = useState<{ msg: string; type: 'success' | 'error' } | null>(null);

  const notify = (msg: string, type: 'success' | 'error' = 'success') => {
    setToast({ msg, type });
    setTimeout(() => setToast(null), 3800);
  };

  const loadAll = async () => {
    setLoading(true);
    try {
      const includeArchived = statusFilter === 'ARCHIVED' || statusFilter === 'ALL';
      const branchParam = branchFilter ? `&branchId=${encodeURIComponent(branchFilter)}` : '';
      const [dash, trf, mov, mats, permRes] = await Promise.all([
        fetchJson(`/api/inventory/storage/dashboard?includeArchived=${includeArchived}${branchParam}`),
        fetchJson(`/api/inventory/storage/transfers${branchFilter ? `?branchId=${encodeURIComponent(branchFilter)}` : ''}`),
        fetchJson(`/api/inventory/storage/movements${branchFilter ? `?branchId=${encodeURIComponent(branchFilter)}` : ''}`),
        fetchJson('/api/inventory/materials?activeOnly=true'),
        fetchInventoryPermissions().catch(() => null),
      ]);
      if (permRes && Array.isArray(permRes.permissions)) {
        setPermissions(permRes.permissions);
      }
      setSummary(dash.summary || {
        totalLocations: 0, activeLocations: 0, totalMaterialsStored: 0,
        totalValuation: 0, overallUtilizationPct: 0, nearFullCount: 0,
      });
      setLocations(Array.isArray(dash.locations) ? dash.locations : []);
      setBranches(Array.isArray(dash.branches) ? dash.branches : []);
      setTransfers(Array.isArray(trf) ? trf : []);
      setMovements(Array.isArray(mov) ? mov : []);
      setMaterials(Array.isArray(mats) ? mats : []);
    } catch (e: any) {
      notify(e.message || 'Failed to load storage data', 'error');
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadAll();
  }, [branchFilter, statusFilter]);

  useEffect(() => {
    const onBranchChanged = () => {
      loadAll();
    };
    window.addEventListener('branch_changed', onBranchChanged);
    return () => window.removeEventListener('branch_changed', onBranchChanged);
  }, [branchFilter, statusFilter]);

  const filteredLocations = useMemo(() => {
    const q = search.trim().toLowerCase();
    return locations.filter((loc) => {
      if (statusFilter === 'ACTIVE' && (!loc.isActive || loc.isArchived)) return false;
      if (statusFilter === 'INACTIVE' && (loc.isActive || loc.isArchived)) return false;
      if (statusFilter === 'ARCHIVED' && !loc.isArchived) return false;
      if (typeFilter && loc.zoneType !== typeFilter) return false;
      if (q) {
        const hay = `${loc.name} ${loc.locationCode || ''} ${loc.barcode || ''} ${loc.zoneType} ${loc.branchName || ''}`.toLowerCase();
        if (!hay.includes(q)) return false;
      }
      return true;
    });
  }, [locations, search, typeFilter, statusFilter]);

  const filteredMovements = useMemo(() => {
    return movements.filter((m) => {
      if (movLocFilter && String(m.locationId || '') !== movLocFilter) return false;
      if (movMatFilter && String(m.materialId || '') !== movMatFilter) return false;
      if (movTypeFilter && m.movementType !== movTypeFilter) return false;
      return true;
    });
  }, [movements, movLocFilter, movMatFilter, movTypeFilter]);

  const hierarchyNodes = useMemo(() => {
    const byParent = new Map<number | null, StorageLocation[]>();
    const visibleIds = new Set(filteredLocations.map((l) => l.id));
    for (const loc of filteredLocations) {
      const pKey = loc.parentId && visibleIds.has(loc.parentId) ? loc.parentId : null;
      const arr = byParent.get(pKey) || [];
      arr.push(loc);
      byParent.set(pKey, arr);
    }
    const flat: { loc: StorageLocation; depth: number }[] = [];
    const visited = new Set<number>();
    const walk = (parentId: number | null, depth: number) => {
      const children = (byParent.get(parentId) || []).sort((a, b) => a.name.localeCompare(b.name));
      for (const child of children) {
        if (!visited.add(child.id)) continue;
        flat.push({ loc: child, depth });
        walk(child.id, depth + 1);
      }
    };
    walk(null, 0);
    return flat;
  }, [filteredLocations]);

  const openCreateLocation = (presetParentId?: number) => {
    setLocForm({
      ...emptyLocForm(),
      parentId: presetParentId ? String(presetParentId) : '',
      branchId: branchFilter || '',
    });
    setShowLocModal(true);
  };

  const openEditLocation = (loc: StorageLocation) => {
    setLocForm({
      id: loc.id,
      name: loc.name,
      locationCode: loc.locationCode || '',
      barcode: loc.barcode || '',
      zoneType: loc.zoneType || 'WAREHOUSE',
      parentId: loc.parentId ? String(loc.parentId) : '',
      branchId: loc.branchId ? String(loc.branchId) : '',
      capacityLimit: loc.capacityLimit != null ? String(loc.capacityLimit) : '',
      capacityUnit: loc.capacityUnit || 'kg',
      temperatureRange: loc.temperatureRange || '',
      description: loc.description || '',
      isActive: loc.isActive,
    });
    setShowLocModal(true);
  };

  const handleSaveLocation = async (e: React.FormEvent) => {
    e.preventDefault();
    setSubmitting(true);
    try {
      const payload: Record<string, unknown> = {
        name: locForm.name.trim(),
        locationCode: locForm.locationCode.trim() || null,
        barcode: locForm.barcode.trim() || null,
        zoneType: locForm.zoneType,
        parentId: locForm.parentId ? Number(locForm.parentId) : null,
        branchId: locForm.branchId ? Number(locForm.branchId) : null,
        capacityLimit: locForm.capacityLimit ? Number(locForm.capacityLimit) : null,
        capacityUnit: locForm.capacityUnit.trim() || null,
        temperatureRange: locForm.temperatureRange.trim() || null,
        description: locForm.description.trim() || null,
        isActive: locForm.isActive,
      };
      if (locForm.id) {
        await fetchJson(`/api/inventory/storage/locations/${locForm.id}`, {
          method: 'PUT',
          body: JSON.stringify(payload),
        });
        notify('Storage location updated');
      } else {
        await fetchJson('/api/inventory/storage/locations', {
          method: 'POST',
          body: JSON.stringify(payload),
        });
        notify('Storage location created');
      }
      setShowLocModal(false);
      await loadAll();
    } catch (err: any) {
      notify(err.message || 'Failed to save location', 'error');
    } finally {
      setSubmitting(false);
    }
  };

  const handleToggleActive = async (loc: StorageLocation) => {
    try {
      await fetchJson(`/api/inventory/storage/locations/${loc.id}/status`, {
        method: 'PATCH',
        body: JSON.stringify({ isActive: !loc.isActive }),
      });
      notify(loc.isActive ? `${loc.name} deactivated` : `${loc.name} activated`);
      await loadAll();
    } catch (err: any) {
      notify(err.message || 'Failed to update status', 'error');
    }
  };

  const handleArchiveLocation = async (loc: StorageLocation) => {
    try {
      await fetchJson(`/api/inventory/storage/locations/${loc.id}`, { method: 'DELETE' });
      notify(`${loc.name} archived`);
      if (detailLoc?.id === loc.id) setDetailLoc(null);
      await loadAll();
    } catch (err: any) {
      notify(err.message || 'Cannot archive location', 'error');
    }
  };

  const handleAssignMaterial = async (locationId: number) => {
    if (!assignMaterialId) return;
    try {
      await fetchJson(`/api/inventory/storage/locations/${locationId}/assign-material`, {
        method: 'POST',
        body: JSON.stringify({ materialId: Number(assignMaterialId) }),
      });
      notify('Raw material assigned to storage location');
      setAssignMaterialId('');
      await loadAll();
    } catch (err: any) {
      notify(err.message || 'Assignment failed', 'error');
    }
  };

  const openTransferModal = (fromLocId?: number, matId?: number) => {
    setTransferForm({
      fromLocationId: fromLocId ? String(fromLocId) : '',
      toLocationId: '',
      materialId: matId ? String(matId) : '',
      quantity: '',
      transferDate: new Date().toISOString().slice(0, 10),
      reason: 'Restocking',
      notes: '',
      idempotencyKey: newIdempotencyKey(),
    });
    setShowTransferModal(true);
  };

  const selectedSourceLocation = useMemo(
    () => locations.find((l) => String(l.id) === transferForm.fromLocationId) || null,
    [locations, transferForm.fromLocationId]
  );

  const selectedDestLocation = useMemo(
    () => locations.find((l) => String(l.id) === transferForm.toLocationId) || null,
    [locations, transferForm.toLocationId]
  );

  const selectedSourceStock = useMemo(() => {
    if (!selectedSourceLocation || !transferForm.materialId) return null;
    return selectedSourceLocation.stocks.find((s) => String(s.materialId) === transferForm.materialId) || null;
  }, [selectedSourceLocation, transferForm.materialId]);

  const handleTransferSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setSubmitting(true);
    try {
      await fetchJson('/api/inventory/storage/transfers', {
        method: 'POST',
        body: JSON.stringify({
          fromLocationId: Number(transferForm.fromLocationId),
          toLocationId: Number(transferForm.toLocationId),
          transferDate: transferForm.transferDate,
          reason: transferForm.reason,
          notes: transferForm.notes.trim() || null,
          idempotencyKey: transferForm.idempotencyKey,
          items: [{
            materialId: Number(transferForm.materialId),
            quantity: Number(transferForm.quantity),
          }],
        }),
      });
      notify('Stock transfer completed successfully');
      setShowTransferModal(false);
      await loadAll();
    } catch (err: any) {
      notify(err.message || 'Stock transfer failed', 'error');
    } finally {
      setSubmitting(false);
    }
  };

  const handleBarcodeLookup = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!barcodeQuery.trim()) return;
    try {
      const found = await fetchJson(`/api/inventory/storage/locations/lookup?barcode=${encodeURIComponent(barcodeQuery.trim())}`);
      setBarcodeResult(found);
    } catch (err: any) {
      setBarcodeResult(null);
      notify(err.message || 'No location found for barcode', 'error');
    }
  };

  const openMaterialHistory = async (materialId: number, materialName: string) => {
    setMaterialHistoryTarget({ id: materialId, name: materialName });
    try {
      const rows = await fetchJson(`/api/inventory/storage/materials/${materialId}/history`);
      setMaterialHistoryRows(Array.isArray(rows) ? rows : []);
    } catch (err: any) {
      setMaterialHistoryRows([]);
      notify(err.message || 'Failed to load material history', 'error');
    }
  };

  const printLocationLabel = (loc: StorageLocation) => {
    const win = window.open('', '_blank', 'width=420,height=320');
    if (!win) {
      notify('Popup blocked — allow popups to print labels', 'error');
      return;
    }
    const code = loc.locationCode || `LOC-${loc.id}`;
    const barcode = loc.barcode || code;
    win.document.write(`
      <html><head><title>Location Label - ${loc.name}</title>
      <style>
        body { font-family: Arial, sans-serif; padding: 18px; color: #0f172a; }
        .label { border: 2px solid #0f172a; border-radius: 10px; padding: 14px; }
        .brand { font-size: 11px; font-weight: 700; color: #ea580c; text-transform: uppercase; letter-spacing: 0.08em; }
        .title { font-size: 18px; font-weight: 800; margin: 4px 0; }
        .meta { font-size: 12px; color: #475569; margin-bottom: 10px; }
        .barcode { font-family: monospace; font-size: 15px; font-weight: 700; letter-spacing: 2px; background: #f8fafc; border: 1px dashed #94a3b8; padding: 8px 10px; text-align: center; }
      </style></head><body>
        <div class="label">
          <div class="brand">Billipop Storage Label</div>
          <div class="title">${loc.name}</div>
          <div class="meta">Code: <b>${code}</b> &bull; Type: <b>${loc.zoneType}</b>${loc.temperatureRange ? ` &bull; Temp: <b>${loc.temperatureRange}</b>` : ''}</div>
          <div class="meta">Branch: ${loc.branchName || 'Global'}</div>
          <div class="barcode">*${barcode}*</div>
        </div>
        <script>window.onload = function(){ window.print(); };</script>
      </body></html>
    `);
    win.document.close();
  };

  const renderCapacityBar = (loc: StorageLocation) => {
    if (loc.capacityLimit == null || loc.capacityLimit <= 0) {
      return <span style={{ fontSize: '0.78rem', color: '#94a3b8' }}>No limit set</span>;
    }
    const pct = Math.min(100, Number(loc.utilizationPct || 0));
    const color = loc.capacityStatus === 'FULL'
      ? '#dc2626'
      : loc.capacityStatus === 'NEAR_FULL'
        ? '#ea580c'
        : '#16a34a';
    return (
      <div style={{ minWidth: '145px' }}>
        <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: '0.75rem', marginBottom: '0.22rem' }}>
          <span style={{ fontWeight: 600, color: '#334155' }}>
            {Number(loc.usedCapacity || 0).toFixed(1)} / {Number(loc.capacityLimit).toFixed(1)} {loc.capacityUnit || ''}
          </span>
          <span style={{ fontWeight: 700, color }}>{Number(loc.utilizationPct || 0).toFixed(0)}%</span>
        </div>
        <div style={{ width: '100%', height: '6px', backgroundColor: '#f1f5f9', borderRadius: '999px', overflow: 'hidden' }}>
          <div style={{ width: `${pct}%`, height: '100%', backgroundColor: color, borderRadius: '999px' }} />
        </div>
        {loc.unitMismatch && (
          <div style={{ fontSize: '0.68rem', color: '#d97706', marginTop: '0.2rem' }}>Mixed units stored</div>
        )}
      </div>
    );
  };

  const activeNonArchivedLocations = useMemo(
    () => locations.filter((l) => l.isActive && !l.isArchived),
    [locations]
  );

  return (
    <div style={S.page}>
      {toast && (
        <div style={{
          position: 'fixed', top: '1.1rem', right: '1.1rem', zIndex: 1200,
          padding: '0.75rem 1.05rem', borderRadius: '10px', fontWeight: 600, fontSize: '0.84rem',
          backgroundColor: toast.type === 'error' ? '#fef2f2' : '#fff7ed',
          color: toast.type === 'error' ? '#b91c1c' : '#c2410c',
          border: `1px solid ${toast.type === 'error' ? '#fecaca' : '#fed7aa'}`,
          boxShadow: '0 10px 25px rgba(15,23,42,0.12)',
        }}>
          {toast.msg}
        </div>
      )}

      {/* Header */}
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', flexWrap: 'wrap', gap: '1rem', marginBottom: '1.25rem' }}>
        <div>
          <h1 style={{ margin: 0, fontSize: '1.5rem', fontWeight: 800, color: '#0f172a', letterSpacing: '-0.02em' }}>
            Storage Management
          </h1>
          <p style={{ margin: '0.25rem 0 0 0', fontSize: '0.85rem', color: '#64748b' }}>
            Manage storage hierarchy, capacity utilization, material placement, and controlled stock transfers
          </p>
        </div>
        <div style={{ display: 'flex', gap: '0.6rem', flexWrap: 'wrap' }}>
          <button style={S.btn('#ffffff', '#1e293b', '1px solid #cbd5e1')} onClick={() => { setBarcodeResult(null); setBarcodeQuery(''); setShowBarcodeModal(true); }}>
            <Icons.ScanBarcode size={16} /> Barcode Lookup
          </button>
          {canPerm('TRANSFER_STOCK') && (
            <button style={S.btn('#0f172a', '#ffffff')} onClick={() => openTransferModal()}>
              <Icons.ArrowLeftRight size={16} /> Stock Transfer
            </button>
          )}
          {canPerm('MANAGE_STORAGE') && (
            <button style={S.btn('#f97316', '#ffffff')} onClick={() => openCreateLocation()}>
              <Icons.Plus size={16} /> Add Location
            </button>
          )}
        </div>
      </div>

      {/* 4 Compact KPI Cards */}
      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(220px, 1fr))', gap: '0.9rem', marginBottom: '1.25rem' }}>
        <div style={S.kpiCard}>
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
            <span style={{ fontSize: '0.74rem', fontWeight: 700, color: '#64748b', textTransform: 'uppercase' }}>Total Storage Locations</span>
            <Icons.Warehouse size={16} color="#f97316" />
          </div>
          <div style={{ fontSize: '1.65rem', fontWeight: 800, color: '#0f172a', margin: '0.35rem 0 0.15rem' }}>{summary.totalLocations}</div>
          <div style={{ fontSize: '0.76rem', color: '#64748b' }}>Across {branches.length || 1} branch scope</div>
        </div>

        <div style={S.kpiCard}>
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
            <span style={{ fontSize: '0.74rem', fontWeight: 700, color: '#64748b', textTransform: 'uppercase' }}>Active Locations</span>
            <Icons.CheckCircle2 size={16} color="#16a34a" />
          </div>
          <div style={{ fontSize: '1.65rem', fontWeight: 800, color: '#16a34a', margin: '0.35rem 0 0.15rem' }}>{summary.activeLocations}</div>
          <div style={{ fontSize: '0.76rem', color: '#64748b' }}>
            {Math.max(0, summary.totalLocations - summary.activeLocations)} inactive locations
          </div>
        </div>

        <div style={S.kpiCard}>
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
            <span style={{ fontSize: '0.74rem', fontWeight: 700, color: '#64748b', textTransform: 'uppercase' }}>Total Materials Stored</span>
            <Icons.Boxes size={16} color="#0f172a" />
          </div>
          <div style={{ fontSize: '1.65rem', fontWeight: 800, color: '#0f172a', margin: '0.35rem 0 0.15rem' }}>{summary.totalMaterialsStored}</div>
          <div style={{ fontSize: '0.76rem', color: '#64748b' }}>
            Stock value ₹{Number(summary.totalValuation || 0).toFixed(2)}
          </div>
        </div>

        <div style={S.kpiCard}>
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
            <span style={{ fontSize: '0.74rem', fontWeight: 700, color: '#64748b', textTransform: 'uppercase' }}>Storage Utilization</span>
            <Icons.Gauge size={16} color={summary.nearFullCount > 0 ? '#ea580c' : '#0f172a'} />
          </div>
          <div style={{ fontSize: '1.65rem', fontWeight: 800, color: summary.nearFullCount > 0 ? '#ea580c' : '#0f172a', margin: '0.35rem 0 0.15rem' }}>
            {Number(summary.overallUtilizationPct || 0).toFixed(1)}%
          </div>
          <div style={{ fontSize: '0.76rem', color: summary.nearFullCount > 0 ? '#ea580c' : '#64748b', fontWeight: summary.nearFullCount > 0 ? 600 : 400 }}>
            {summary.nearFullCount > 0 ? `${summary.nearFullCount} location(s) near/at capacity` : 'Healthy capacity headroom'}
          </div>
        </div>
      </div>

      {/* Underline Tabs */}
      <div style={{ display: 'flex', gap: '1.5rem', borderBottom: '1px solid #e2e8f0', marginBottom: '1.15rem', overflowX: 'auto' }}>
        {([
          ['overview', 'Storage Overview', Icons.LayoutGrid],
          ['hierarchy', 'Location Hierarchy', Icons.GitFork],
          ['stock', 'Stock by Location', Icons.PackageCheck],
          ['transfers', `Stock Transfers (${transfers.length})`, Icons.ArrowLeftRight],
          ['history', `Movement History (${movements.length})`, Icons.History],
        ] as [TabKey, string, any][]).map(([key, label, IconComp]) => {
          const active = activeTab === key;
          return (
            <button
              key={key}
              onClick={() => setActiveTab(key)}
              style={{
                display: 'inline-flex', alignItems: 'center', gap: '0.45rem',
                padding: '0.72rem 0.15rem', background: 'none', border: 'none',
                borderBottom: active ? '2px solid #f97316' : '2px solid transparent',
                color: active ? '#ea580c' : '#64748b', fontWeight: active ? 700 : 600,
                fontSize: '0.86rem', cursor: 'pointer', whiteSpace: 'nowrap',
              }}
            >
              <IconComp size={15} /> {label}
            </button>
          );
        })}
      </div>

      {/* Filters Bar (for overview, hierarchy, stock) */}
      {(activeTab === 'overview' || activeTab === 'hierarchy' || activeTab === 'stock') && (
        <div style={{ display: 'flex', gap: '0.7rem', flexWrap: 'wrap', marginBottom: '1rem', alignItems: 'center' }}>
          <div style={{ position: 'relative', flex: '1 1 240px', maxWidth: '340px' }}>
            <Icons.Search size={15} color="#94a3b8" style={{ position: 'absolute', left: '0.7rem', top: '50%', transform: 'translateY(-50%)' }} />
            <input
              style={{ ...S.input, paddingLeft: '2.15rem' }}
              placeholder="Search name, code, barcode..."
              value={search}
              onChange={(e) => setSearch(e.target.value)}
            />
          </div>
          <select style={{ ...S.input, width: 'auto', minWidth: '150px' }} value={typeFilter} onChange={(e) => setTypeFilter(e.target.value)}>
            <option value="">All Types</option>
            {LOCATION_TYPES.map((t) => <option key={t} value={t}>{t}</option>)}
          </select>
          <select style={{ ...S.input, width: 'auto', minWidth: '160px' }} value={branchFilter} onChange={(e) => setBranchFilter(e.target.value)}>
            <option value="">All Branches</option>
            {branches.map((b) => <option key={b.id} value={b.id}>{b.name}</option>)}
          </select>
          <select style={{ ...S.input, width: 'auto', minWidth: '140px' }} value={statusFilter} onChange={(e) => setStatusFilter(e.target.value as any)}>
            <option value="ACTIVE">Active</option>
            <option value="INACTIVE">Inactive</option>
            <option value="ARCHIVED">Archived</option>
            <option value="ALL">All Statuses</option>
          </select>
        </div>
      )}

      {/* Empty State */}
      {!loading && locations.length === 0 && (activeTab === 'overview' || activeTab === 'hierarchy' || activeTab === 'stock') && (
        <div style={{ ...S.card, padding: '3rem 1.5rem', textAlign: 'center' }}>
          <Icons.Warehouse size={40} color="#f97316" style={{ marginBottom: '0.75rem' }} />
          <h3 style={{ margin: '0 0 0.35rem', fontSize: '1.05rem', fontWeight: 700, color: '#0f172a' }}>No Storage Locations Configured</h3>
          <p style={{ margin: '0 auto 1.15rem', maxWidth: '460px', fontSize: '0.85rem', color: '#64748b' }}>
            Create your warehouse, dry storage, freezer, refrigerator, racks, and shelves to track stock placement and controlled transfers.
          </p>
          <button style={S.btn('#f97316', '#ffffff')} onClick={() => openCreateLocation()}>
            <Icons.Plus size={16} /> Create First Storage Location
          </button>
        </div>
      )}

      {/* TAB 1: Storage Overview */}
      {activeTab === 'overview' && locations.length > 0 && (
        <div style={{ ...S.card, overflowX: 'auto' }}>
          <table style={{ width: '100%', borderCollapse: 'collapse' }}>
            <thead>
              <tr>
                <th style={S.th}>Location</th>
                <th style={S.th}>Type & Temp</th>
                <th style={S.th}>Branch</th>
                <th style={S.th}>Capacity & Utilization</th>
                <th style={S.th}>Materials</th>
                <th style={S.th}>Status</th>
                <th style={{ ...S.th, textAlign: 'right' }}>Actions</th>
              </tr>
            </thead>
            <tbody>
              {filteredLocations.map((loc) => (
                <tr key={loc.id}>
                  <td style={S.td}>
                    <div style={{ fontWeight: 700, color: '#0f172a' }}>{loc.name}</div>
                    <div style={{ fontSize: '0.74rem', color: '#64748b', marginTop: '0.15rem' }}>
                      {loc.locationCode ? `Code: ${loc.locationCode}` : `ID #${loc.id}`}
                      {loc.barcode ? ` • Barcode: ${loc.barcode}` : ''}
                    </div>
                    {loc.parentName && (
                      <div style={{ fontSize: '0.72rem', color: '#ea580c', marginTop: '0.15rem' }}>
                        {loc.hierarchyPath}
                      </div>
                    )}
                  </td>
                  <td style={S.td}>
                    <span style={S.badge('#f8fafc', '#1e293b', '#e2e8f0')}>{loc.zoneType}</span>
                    {loc.temperatureRange && (
                      <div style={{ fontSize: '0.74rem', color: '#0284c7', marginTop: '0.25rem', fontWeight: 600 }}>
                        {loc.temperatureRange}
                      </div>
                    )}
                  </td>
                  <td style={S.td}>{loc.branchName || 'Global'}</td>
                  <td style={S.td}>{renderCapacityBar(loc)}</td>
                  <td style={S.td}>
                    <div style={{ fontWeight: 700 }}>{loc.nonZeroMaterialCount || 0} active</div>
                    <div style={{ fontSize: '0.74rem', color: '#64748b' }}>₹{Number(loc.totalValuation || 0).toFixed(2)}</div>
                  </td>
                  <td style={S.td}>
                    {loc.isArchived ? (
                      <span style={S.badge('#f1f5f9', '#64748b', '#cbd5e1')}>Archived</span>
                    ) : loc.isActive ? (
                      <span style={S.badge('#f0fdf4', '#15803d', '#bbf7d0')}>Active</span>
                    ) : (
                      <span style={S.badge('#fef2f2', '#b91c1c', '#fecaca')}>Inactive</span>
                    )}
                  </td>
                  <td style={{ ...S.td, textAlign: 'right' }}>
                    <div style={{ display: 'inline-flex', gap: '0.35rem', flexWrap: 'wrap', justifyContent: 'flex-end' }}>
                      <button style={S.smallBtn('#ffffff')} onClick={() => setDetailLoc(loc)}>Details</button>
                      {!loc.isArchived && (
                        <>
                          <button style={S.smallBtn('#ffffff')} onClick={() => openEditLocation(loc)}>Edit</button>
                          <button style={S.smallBtn('#fff7ed', '#c2410c', '#fed7aa')} onClick={() => printLocationLabel(loc)}>
                            <Icons.Printer size={12} /> Label
                          </button>
                          <button style={S.smallBtn('#ffffff')} onClick={() => handleToggleActive(loc)}>
                            {loc.isActive ? 'Deactivate' : 'Activate'}
                          </button>
                          <button style={S.smallBtn('#fef2f2', '#b91c1c', '#fecaca')} onClick={() => handleArchiveLocation(loc)}>
                            Archive
                          </button>
                        </>
                      )}
                    </div>
                  </td>
                </tr>
              ))}
              {filteredLocations.length === 0 && (
                <tr>
                  <td colSpan={7} style={{ ...S.td, textAlign: 'center', color: '#64748b', padding: '2rem' }}>
                    No storage locations match your current filters.
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>
      )}

      {/* TAB 2: Location Hierarchy */}
      {activeTab === 'hierarchy' && locations.length > 0 && (
        <div style={S.card}>
          <div style={{ padding: '0.9rem 1.1rem', borderBottom: '1px solid #e2e8f0', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
            <span style={{ fontWeight: 700, fontSize: '0.92rem' }}>Parent → Child Storage Structure</span>
            <span style={{ fontSize: '0.78rem', color: '#64748b' }}>Warehouse → Zone → Room / Freezer / Refrigerator → Rack → Shelf</span>
          </div>
          <div style={{ padding: '0.75rem 1.1rem' }}>
            {hierarchyNodes.map(({ loc, depth }) => (
              <div
                key={loc.id}
                style={{
                  display: 'flex', alignItems: 'center', justifyContent: 'space-between', flexWrap: 'wrap', gap: '0.75rem',
                  padding: '0.72rem 0.9rem', marginLeft: `${depth * 24}px`, marginBottom: '0.45rem',
                  borderRadius: '10px', border: '1px solid #e2e8f0',
                  backgroundColor: depth === 0 ? '#f8fafc' : '#ffffff',
                }}
              >
                <div style={{ display: 'flex', alignItems: 'center', gap: '0.65rem' }}>
                  {depth > 0 && <Icons.CornerDownRight size={15} color="#94a3b8" />}
                  <span style={S.badge('#fff7ed', '#c2410c', '#fed7aa')}>{loc.zoneType}</span>
                  <div>
                    <div style={{ fontWeight: 700, fontSize: '0.88rem', color: '#0f172a' }}>{loc.name}</div>
                    <div style={{ fontSize: '0.74rem', color: '#64748b' }}>
                      {loc.locationCode || `LOC-${loc.id}`}
                      {loc.temperatureRange ? ` • ${loc.temperatureRange}` : ''}
                      {` • ${loc.nonZeroMaterialCount || 0} materials`}
                    </div>
                  </div>
                </div>
                <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
                  {renderCapacityBar(loc)}
                  {!loc.isArchived && (
                    <button style={S.smallBtn('#fff7ed', '#c2410c', '#fed7aa')} onClick={() => openCreateLocation(loc.id)}>
                      <Icons.Plus size={12} /> Add Child
                    </button>
                  )}
                  <button style={S.smallBtn('#ffffff')} onClick={() => setDetailLoc(loc)}>Inspect</button>
                </div>
              </div>
            ))}
          </div>
        </div>
      )}

      {/* TAB 3: Stock by Location */}
      {activeTab === 'stock' && locations.length > 0 && (
        <div style={{ display: 'grid', gap: '1rem' }}>
          {filteredLocations.map((loc) => (
            <div key={loc.id} style={S.card}>
              <div style={{
                padding: '0.85rem 1.1rem', borderBottom: '1px solid #e2e8f0', backgroundColor: '#f8fafc',
                display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: '0.75rem',
              }}>
                <div>
                  <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
                    <span style={{ fontWeight: 800, fontSize: '0.96rem', color: '#0f172a' }}>{loc.name}</span>
                    <span style={S.badge('#ffffff', '#334155', '#cbd5e1')}>{loc.zoneType}</span>
                    {loc.locationCode && <span style={{ fontSize: '0.76rem', color: '#64748b' }}>#{loc.locationCode}</span>}
                  </div>
                  <div style={{ fontSize: '0.75rem', color: '#64748b', marginTop: '0.15rem' }}>
                    {loc.hierarchyPath} • {loc.branchName}
                  </div>
                </div>
                <div style={{ display: 'flex', alignItems: 'center', gap: '0.55rem' }}>
                  {renderCapacityBar(loc)}
                  {!loc.isArchived && (
                    <button style={S.smallBtn('#0f172a', '#ffffff', '1px solid #0f172a')} onClick={() => openTransferModal(loc.id)}>
                      <Icons.ArrowLeftRight size={13} /> Move Stock
                    </button>
                  )}
                  <button style={S.smallBtn('#fff7ed', '#c2410c', '#fed7aa')} onClick={() => setDetailLoc(loc)}>
                    + Assign Material
                  </button>
                </div>
              </div>
              {loc.stocks.length === 0 ? (
                <div style={{ padding: '1rem 1.1rem', fontSize: '0.82rem', color: '#94a3b8' }}>
                  No raw materials assigned to this storage location yet.
                </div>
              ) : (
                <table style={{ width: '100%', borderCollapse: 'collapse' }}>
                  <thead>
                    <tr>
                      <th style={S.th}>Material</th>
                      <th style={S.th}>SKU</th>
                      <th style={S.th}>Available Qty</th>
                      <th style={S.th}>Valuation</th>
                      <th style={{ ...S.th, textAlign: 'right' }}>Actions</th>
                    </tr>
                  </thead>
                  <tbody>
                    {loc.stocks.map((st) => (
                      <tr key={st.materialId}>
                        <td style={{ ...S.td, fontWeight: 600 }}>{st.materialName}</td>
                        <td style={{ ...S.td, color: '#64748b' }}>{st.sku || '—'}</td>
                        <td style={{ ...S.td, fontWeight: 700 }}>{Number(st.quantity).toFixed(2)} {st.consumptionUnit}</td>
                        <td style={S.td}>₹{Number(st.valuation || 0).toFixed(2)}</td>
                        <td style={{ ...S.td, textAlign: 'right' }}>
                          <div style={{ display: 'inline-flex', gap: '0.35rem' }}>
                            {!loc.isArchived && Number(st.quantity) > 0 && (
                              <button style={S.smallBtn('#ffffff')} onClick={() => openTransferModal(loc.id, st.materialId)}>
                                Move
                              </button>
                            )}
                            <button style={S.smallBtn('#ffffff')} onClick={() => openMaterialHistory(st.materialId, st.materialName)}>
                              History
                            </button>
                          </div>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              )}
            </div>
          ))}
        </div>
      )}

      {/* TAB 4: Stock Transfers */}
      {activeTab === 'transfers' && (
        <div style={S.card}>
          <div style={{ padding: '0.9rem 1.1rem', borderBottom: '1px solid #e2e8f0', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
            <span style={{ fontWeight: 700, fontSize: '0.94rem' }}>Controlled Stock Transfers</span>
            <button style={S.btn('#f97316', '#ffffff')} onClick={() => openTransferModal()}>
              <Icons.Plus size={15} /> New Stock Transfer
            </button>
          </div>
          <div style={{ overflowX: 'auto' }}>
            <table style={{ width: '100%', borderCollapse: 'collapse' }}>
              <thead>
                <tr>
                  <th style={S.th}>Transfer #</th>
                  <th style={S.th}>Date</th>
                  <th style={S.th}>Source → Destination</th>
                  <th style={S.th}>Materials</th>
                  <th style={S.th}>Reason / Notes</th>
                  <th style={S.th}>By</th>
                  <th style={S.th}>Status</th>
                </tr>
              </thead>
              <tbody>
                {transfers.map((t) => (
                  <tr key={t.id}>
                    <td style={{ ...S.td, fontWeight: 700 }}>{t.transferNumber}</td>
                    <td style={S.td}>{t.transferDate || new Date(t.createdAt).toLocaleDateString()}</td>
                    <td style={S.td}>
                      <span style={{ fontWeight: 600 }}>{t.fromLocationName}</span>
                      <span style={{ color: '#f97316', margin: '0 0.4rem', fontWeight: 700 }}>→</span>
                      <span style={{ fontWeight: 600 }}>{t.toLocationName}</span>
                    </td>
                    <td style={S.td}>
                      {t.items.map((it, idx) => (
                        <div key={idx} style={{ fontSize: '0.82rem' }}>
                          <b>{it.materialName}</b>: {Number(it.quantity).toFixed(2)} {it.unit}
                        </div>
                      ))}
                    </td>
                    <td style={S.td}>
                      <div style={{ fontWeight: 600 }}>{t.reason || '—'}</div>
                      {t.notes && <div style={{ fontSize: '0.75rem', color: '#64748b' }}>{t.notes}</div>}
                    </td>
                    <td style={S.td}>{t.createdBy || '—'}</td>
                    <td style={S.td}><span style={S.badge('#f0fdf4', '#15803d', '#bbf7d0')}>{t.status}</span></td>
                  </tr>
                ))}
                {transfers.length === 0 && (
                  <tr>
                    <td colSpan={7} style={{ ...S.td, textAlign: 'center', color: '#64748b', padding: '2rem' }}>
                      No stock transfers recorded yet.
                    </td>
                  </tr>
                )}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {/* TAB 5: Movement History */}
      {activeTab === 'history' && (
        <div style={S.card}>
          <div style={{ padding: '0.9rem 1.1rem', borderBottom: '1px solid #e2e8f0', display: 'flex', gap: '0.65rem', flexWrap: 'wrap', alignItems: 'center' }}>
            <span style={{ fontWeight: 700, fontSize: '0.94rem', marginRight: 'auto' }}>Immutable Storage Movement Audit Trail</span>
            <select style={{ ...S.input, width: 'auto', minWidth: '170px' }} value={movLocFilter} onChange={(e) => setMovLocFilter(e.target.value)}>
              <option value="">All Locations</option>
              {locations.map((l) => <option key={l.id} value={l.id}>{l.name}</option>)}
            </select>
            <select style={{ ...S.input, width: 'auto', minWidth: '170px' }} value={movMatFilter} onChange={(e) => setMovMatFilter(e.target.value)}>
              <option value="">All Materials</option>
              {materials.map((m) => <option key={m.id} value={m.id}>{m.name}</option>)}
            </select>
            <select style={{ ...S.input, width: 'auto', minWidth: '170px' }} value={movTypeFilter} onChange={(e) => setMovTypeFilter(e.target.value)}>
              <option value="">All Movement Types</option>
              {['GOODS_RECEIPT', 'TRANSFER_OUT', 'TRANSFER_IN', 'PRODUCTION_DEDUCTION', 'PRODUCTION_RESTORATION', 'WASTE', 'ADJUSTMENT'].map((t) => (
                <option key={t} value={t}>{t}</option>
              ))}
            </select>
          </div>
          <div style={{ overflowX: 'auto' }}>
            <table style={{ width: '100%', borderCollapse: 'collapse' }}>
              <thead>
                <tr>
                  <th style={S.th}>Date / Time</th>
                  <th style={S.th}>Type</th>
                  <th style={S.th}>Material</th>
                  <th style={S.th}>Location</th>
                  <th style={S.th}>Qty Delta</th>
                  <th style={S.th}>Balance After</th>
                  <th style={S.th}>Reference / Notes</th>
                  <th style={S.th}>User</th>
                </tr>
              </thead>
              <tbody>
                {filteredMovements.map((m) => {
                  const isOut = Number(m.quantityDelta) < 0;
                  return (
                    <tr key={m.id}>
                      <td style={{ ...S.td, whiteSpace: 'nowrap', fontSize: '0.78rem', color: '#64748b' }}>
                        {new Date(m.createdAt).toLocaleString()}
                      </td>
                      <td style={S.td}>
                        <span style={S.badge(isOut ? '#fef2f2' : '#f0fdf4', isOut ? '#b91c1c' : '#15803d', isOut ? '#fecaca' : '#bbf7d0')}>
                          {m.movementType}
                        </span>
                      </td>
                      <td style={{ ...S.td, fontWeight: 600 }}>{m.materialName}</td>
                      <td style={S.td}>{m.locationName || '—'}</td>
                      <td style={{ ...S.td, fontWeight: 700, color: isOut ? '#dc2626' : '#16a34a' }}>
                        {Number(m.quantityDelta) > 0 ? `+${Number(m.quantityDelta).toFixed(2)}` : Number(m.quantityDelta).toFixed(2)} {m.unit}
                      </td>
                      <td style={S.td}>{Number(m.balanceAfter).toFixed(2)} {m.unit}</td>
                      <td style={{ ...S.td, fontSize: '0.78rem', color: '#475569' }}>
                        {m.referenceType ? `[${m.referenceType}#${m.referenceId || ''}] ` : ''}{m.notes || '—'}
                      </td>
                      <td style={S.td}>{m.createdBy || 'system'}</td>
                    </tr>
                  );
                })}
                {filteredMovements.length === 0 && (
                  <tr>
                    <td colSpan={8} style={{ ...S.td, textAlign: 'center', color: '#64748b', padding: '2rem' }}>
                      No storage movements match your current filters.
                    </td>
                  </tr>
                )}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {/* Add / Edit Location Modal */}
      {showLocModal && (
        <div style={S.modalOverlay} onClick={() => setShowLocModal(false)}>
          <div style={S.modalBox('620px')} onClick={(e) => e.stopPropagation()}>
            <div style={{ padding: '1rem 1.25rem', borderBottom: '1px solid #e2e8f0', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
              <h3 style={{ margin: 0, fontSize: '1.05rem', fontWeight: 800 }}>
                {locForm.id ? 'Edit Storage Location' : 'Add Storage Location'}
              </h3>
              <button style={S.smallBtn('#ffffff')} onClick={() => setShowLocModal(false)}><Icons.X size={15} /></button>
            </div>
            <form onSubmit={handleSaveLocation} style={{ padding: '1.15rem 1.25rem', display: 'grid', gap: '0.85rem' }}>
              <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '0.75rem' }}>
                <div>
                  <label style={S.label}>Location Name *</label>
                  <input style={S.input} required value={locForm.name} onChange={(e) => setLocForm({ ...locForm, name: e.target.value })} placeholder="e.g. Freezer 1" />
                </div>
                <div>
                  <label style={S.label}>Location Code</label>
                  <input style={S.input} value={locForm.locationCode} onChange={(e) => setLocForm({ ...locForm, locationCode: e.target.value })} placeholder="e.g. WH-FRZ-01" />
                </div>
              </div>

              <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '0.75rem' }}>
                <div>
                  <label style={S.label}>Location Type *</label>
                  <select style={S.input} value={locForm.zoneType} onChange={(e) => setLocForm({ ...locForm, zoneType: e.target.value })}>
                    {LOCATION_TYPES.map((t) => <option key={t} value={t}>{t}</option>)}
                  </select>
                </div>
                <div>
                  <label style={S.label}>Parent Location</label>
                  <select style={S.input} value={locForm.parentId} onChange={(e) => setLocForm({ ...locForm, parentId: e.target.value })}>
                    <option value="">None (Top-Level Location)</option>
                    {locations.filter((l) => l.id !== locForm.id && !l.isArchived).map((l) => (
                      <option key={l.id} value={l.id}>{l.hierarchyPath || l.name}</option>
                    ))}
                  </select>
                </div>
              </div>

              <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '0.75rem' }}>
                <div>
                  <label style={S.label}>Branch</label>
                  <select style={S.input} value={locForm.branchId} onChange={(e) => setLocForm({ ...locForm, branchId: e.target.value })}>
                    <option value="">Global / All Branches</option>
                    {branches.map((b) => <option key={b.id} value={b.id}>{b.name}</option>)}
                  </select>
                </div>
                <div>
                  <label style={S.label}>Barcode</label>
                  <div style={{ display: 'flex', gap: '0.4rem' }}>
                    <input style={S.input} value={locForm.barcode} onChange={(e) => setLocForm({ ...locForm, barcode: e.target.value })} placeholder="Scan or enter barcode" />
                    <button
                      type="button"
                      style={S.smallBtn('#f8fafc')}
                      onClick={() => setLocForm({ ...locForm, barcode: `BLP-${Math.floor(100000 + Math.random() * 900000)}` })}
                    >
                      Generate
                    </button>
                  </div>
                </div>
              </div>

              <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr 1fr', gap: '0.75rem' }}>
                <div>
                  <label style={S.label}>Capacity Limit</label>
                  <input style={S.input} type="number" step="0.01" min="0" value={locForm.capacityLimit} onChange={(e) => setLocForm({ ...locForm, capacityLimit: e.target.value })} placeholder="e.g. 500" />
                </div>
                <div>
                  <label style={S.label}>Capacity Unit</label>
                  <input style={S.input} value={locForm.capacityUnit} onChange={(e) => setLocForm({ ...locForm, capacityUnit: e.target.value })} placeholder="kg / litre / pcs" />
                </div>
                <div>
                  <label style={S.label}>Temperature Range</label>
                  <input style={S.input} value={locForm.temperatureRange} onChange={(e) => setLocForm({ ...locForm, temperatureRange: e.target.value })} placeholder="-18°C to -22°C" />
                </div>
              </div>

              <div>
                <label style={S.label}>Description</label>
                <textarea style={{ ...S.input, minHeight: '64px', resize: 'vertical' }} value={locForm.description} onChange={(e) => setLocForm({ ...locForm, description: e.target.value })} placeholder="Notes on shelving, access, or temperature rules..." />
              </div>

              <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '0.6rem', paddingTop: '0.4rem' }}>
                <button type="button" style={S.btn('#ffffff', '#334155', '1px solid #cbd5e1')} onClick={() => setShowLocModal(false)}>Cancel</button>
                <button type="submit" disabled={submitting} style={S.btn('#f97316', '#ffffff')}>
                  {submitting ? 'Saving...' : (locForm.id ? 'Update Location' : 'Create Location')}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Location Details & Material Assignment Modal */}
      {detailLoc && (
        <div style={S.modalOverlay} onClick={() => setDetailLoc(null)}>
          <div style={S.modalBox('660px')} onClick={(e) => e.stopPropagation()}>
            <div style={{ padding: '1rem 1.25rem', borderBottom: '1px solid #e2e8f0', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
              <div>
                <h3 style={{ margin: 0, fontSize: '1.05rem', fontWeight: 800 }}>{detailLoc.name}</h3>
                <div style={{ fontSize: '0.76rem', color: '#64748b' }}>{detailLoc.hierarchyPath}</div>
              </div>
              <div style={{ display: 'flex', gap: '0.4rem' }}>
                <button style={S.smallBtn('#fff7ed', '#c2410c', '#fed7aa')} onClick={() => printLocationLabel(detailLoc)}>
                  <Icons.Printer size={13} /> Print Label
                </button>
                <button style={S.smallBtn('#ffffff')} onClick={() => setDetailLoc(null)}><Icons.X size={15} /></button>
              </div>
            </div>
            <div style={{ padding: '1.15rem 1.25rem', display: 'grid', gap: '1rem' }}>
              <div style={{ display: 'grid', gridTemplateColumns: 'repeat(3, 1fr)', gap: '0.65rem', backgroundColor: '#f8fafc', padding: '0.85rem', borderRadius: '10px', border: '1px solid #e2e8f0' }}>
                <div><div style={S.label}>Code</div><b>{detailLoc.locationCode || '—'}</b></div>
                <div><div style={S.label}>Barcode</div><b>{detailLoc.barcode || '—'}</b></div>
                <div><div style={S.label}>Temperature</div><b>{detailLoc.temperatureRange || 'Ambient'}</b></div>
              </div>

              {!detailLoc.isArchived && (
                <div style={{ display: 'flex', gap: '0.55rem', alignItems: 'flex-end' }}>
                  <div style={{ flex: 1 }}>
                    <label style={S.label}>Assign Existing Raw Material (Multi-Location Placement)</label>
                    <select style={S.input} value={assignMaterialId} onChange={(e) => setAssignMaterialId(e.target.value)}>
                      <option value="">Select raw material...</option>
                      {materials.map((m) => <option key={m.id} value={m.id}>{m.name} ({m.consumptionUnit})</option>)}
                    </select>
                  </div>
                  <button style={S.btn('#0f172a', '#ffffff')} onClick={() => handleAssignMaterial(detailLoc.id)}>Assign</button>
                </div>
              )}

              <div>
                <div style={{ fontWeight: 700, fontSize: '0.86rem', marginBottom: '0.45rem' }}>Stored Materials ({detailLoc.stocks.length})</div>
                {detailLoc.stocks.length === 0 ? (
                  <div style={{ fontSize: '0.82rem', color: '#94a3b8' }}>No materials assigned yet.</div>
                ) : (
                  <table style={{ width: '100%', borderCollapse: 'collapse' }}>
                    <thead>
                      <tr>
                        <th style={S.th}>Material</th>
                        <th style={S.th}>Qty</th>
                        <th style={S.th}>Valuation</th>
                      </tr>
                    </thead>
                    <tbody>
                      {detailLoc.stocks.map((st) => (
                        <tr key={st.materialId}>
                          <td style={S.td}>{st.materialName}</td>
                          <td style={{ ...S.td, fontWeight: 700 }}>{Number(st.quantity).toFixed(2)} {st.consumptionUnit}</td>
                          <td style={S.td}>₹{Number(st.valuation || 0).toFixed(2)}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                )}
              </div>
            </div>
          </div>
        </div>
      )}

      {/* Controlled Stock Transfer Modal */}
      {showTransferModal && (
        <div style={S.modalOverlay} onClick={() => setShowTransferModal(false)}>
          <div style={S.modalBox('560px')} onClick={(e) => e.stopPropagation()}>
            <div style={{ padding: '1rem 1.25rem', borderBottom: '1px solid #e2e8f0', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
              <h3 style={{ margin: 0, fontSize: '1.05rem', fontWeight: 800 }}>Controlled Stock Transfer</h3>
              <button style={S.smallBtn('#ffffff')} onClick={() => setShowTransferModal(false)}><Icons.X size={15} /></button>
            </div>
            <form onSubmit={handleTransferSubmit} style={{ padding: '1.15rem 1.25rem', display: 'grid', gap: '0.85rem' }}>
              <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '0.75rem' }}>
                <div>
                  <label style={S.label}>Source Location *</label>
                  <select style={S.input} required value={transferForm.fromLocationId} onChange={(e) => setTransferForm({ ...transferForm, fromLocationId: e.target.value })}>
                    <option value="">Select source...</option>
                    {activeNonArchivedLocations.map((l) => <option key={l.id} value={l.id}>{l.name}</option>)}
                  </select>
                </div>
                <div>
                  <label style={S.label}>Destination Location *</label>
                  <select style={S.input} required value={transferForm.toLocationId} onChange={(e) => setTransferForm({ ...transferForm, toLocationId: e.target.value })}>
                    <option value="">Select destination...</option>
                    {activeNonArchivedLocations.filter((l) => String(l.id) !== transferForm.fromLocationId).map((l) => (
                      <option key={l.id} value={l.id}>{l.name}</option>
                    ))}
                  </select>
                </div>
              </div>

              <div>
                <label style={S.label}>Raw Material *</label>
                <select style={S.input} required value={transferForm.materialId} onChange={(e) => setTransferForm({ ...transferForm, materialId: e.target.value })}>
                  <option value="">Select material...</option>
                  {(selectedSourceLocation ? selectedSourceLocation.stocks : materials.map((m) => ({ materialId: m.id, materialName: m.name, consumptionUnit: m.consumptionUnit, quantity: 0 }))).map((s: any) => (
                    <option key={s.materialId} value={s.materialId}>
                      {s.materialName} {selectedSourceLocation ? `(Avail: ${Number(s.quantity).toFixed(2)} ${s.consumptionUnit})` : `(${s.consumptionUnit})`}
                    </option>
                  ))}
                </select>
              </div>

              <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '0.75rem' }}>
                <div>
                  <label style={S.label}>
                    Transfer Quantity * {selectedSourceStock ? `(Max ${Number(selectedSourceStock.quantity).toFixed(2)} ${selectedSourceStock.consumptionUnit})` : ''}
                  </label>
                  <input
                    style={S.input}
                    type="number"
                    step="0.01"
                    min="0.01"
                    required
                    value={transferForm.quantity}
                    onChange={(e) => setTransferForm({ ...transferForm, quantity: e.target.value })}
                  />
                </div>
                <div>
                  <label style={S.label}>Transfer Date *</label>
                  <input style={S.input} type="date" required value={transferForm.transferDate} onChange={(e) => setTransferForm({ ...transferForm, transferDate: e.target.value })} />
                </div>
              </div>

              {selectedDestLocation && selectedDestLocation.availableCapacity != null && Number(transferForm.quantity || 0) > Number(selectedDestLocation.availableCapacity) && (
                <div style={{ padding: '0.55rem 0.75rem', borderRadius: '8px', backgroundColor: '#fef3c7', border: '1px solid #fcd34d', color: '#92400e', fontSize: '0.78rem', fontWeight: 600 }}>
                  Capacity warning: {selectedDestLocation.name} has {Number(selectedDestLocation.availableCapacity).toFixed(2)} {selectedDestLocation.capacityUnit || ''} remaining capacity.
                </div>
              )}

              <div>
                <label style={S.label}>Reason</label>
                <select style={S.input} value={transferForm.reason} onChange={(e) => setTransferForm({ ...transferForm, reason: e.target.value })}>
                  {TRANSFER_REASONS.map((r) => <option key={r} value={r}>{r}</option>)}
                </select>
              </div>

              <div>
                <label style={S.label}>Notes</label>
                <input style={S.input} value={transferForm.notes} onChange={(e) => setTransferForm({ ...transferForm, notes: e.target.value })} placeholder="Optional transfer remarks" />
              </div>

              <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '0.6rem', paddingTop: '0.4rem' }}>
                <button type="button" style={S.btn('#ffffff', '#334155', '1px solid #cbd5e1')} onClick={() => setShowTransferModal(false)}>Cancel</button>
                <button type="submit" disabled={submitting} style={S.btn('#f97316', '#ffffff')}>
                  {submitting ? 'Transferring...' : 'Confirm Transfer'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Barcode Lookup Modal */}
      {showBarcodeModal && (
        <div style={S.modalOverlay} onClick={() => setShowBarcodeModal(false)}>
          <div style={S.modalBox('480px')} onClick={(e) => e.stopPropagation()}>
            <div style={{ padding: '1rem 1.25rem', borderBottom: '1px solid #e2e8f0', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
              <h3 style={{ margin: 0, fontSize: '1.05rem', fontWeight: 800 }}>Storage Barcode Lookup</h3>
              <button style={S.smallBtn('#ffffff')} onClick={() => setShowBarcodeModal(false)}><Icons.X size={15} /></button>
            </div>
            <div style={{ padding: '1.15rem 1.25rem' }}>
              <form onSubmit={handleBarcodeLookup} style={{ display: 'flex', gap: '0.5rem', marginBottom: '1rem' }}>
                <input style={S.input} autoFocus value={barcodeQuery} onChange={(e) => setBarcodeQuery(e.target.value)} placeholder="Scan or enter location barcode..." />
                <button type="submit" style={S.btn('#f97316', '#ffffff')}>Lookup</button>
              </form>
              {barcodeResult && (
                <div style={{ padding: '0.9rem', borderRadius: '10px', border: '1px solid #e2e8f0', backgroundColor: '#f8fafc' }}>
                  <div style={{ fontWeight: 800, fontSize: '0.98rem' }}>{barcodeResult.name}</div>
                  <div style={{ fontSize: '0.78rem', color: '#64748b', margin: '0.2rem 0 0.65rem' }}>
                    {barcodeResult.hierarchyPath} • {barcodeResult.zoneType}
                  </div>
                  <div style={{ display: 'flex', gap: '0.5rem' }}>
                    <button style={S.smallBtn('#ffffff')} onClick={() => { setShowBarcodeModal(false); setDetailLoc(barcodeResult); }}>Open Details</button>
                    <button style={S.smallBtn('#0f172a', '#ffffff', '1px solid #0f172a')} onClick={() => { setShowBarcodeModal(false); openTransferModal(barcodeResult.id); }}>Transfer From Here</button>
                  </div>
                </div>
              )}
            </div>
          </div>
        </div>
      )}

      {/* Material Storage History Modal */}
      {materialHistoryTarget && (
        <div style={S.modalOverlay} onClick={() => setMaterialHistoryTarget(null)}>
          <div style={S.modalBox('700px')} onClick={(e) => e.stopPropagation()}>
            <div style={{ padding: '1rem 1.25rem', borderBottom: '1px solid #e2e8f0', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
              <h3 style={{ margin: 0, fontSize: '1.05rem', fontWeight: 800 }}>Storage History: {materialHistoryTarget.name}</h3>
              <button style={S.smallBtn('#ffffff')} onClick={() => setMaterialHistoryTarget(null)}><Icons.X size={15} /></button>
            </div>
            <div style={{ padding: '1rem 1.25rem', overflowX: 'auto' }}>
              <table style={{ width: '100%', borderCollapse: 'collapse' }}>
                <thead>
                  <tr>
                    <th style={S.th}>Date</th>
                    <th style={S.th}>Type</th>
                    <th style={S.th}>Location</th>
                    <th style={S.th}>Delta</th>
                    <th style={S.th}>Notes</th>
                  </tr>
                </thead>
                <tbody>
                  {materialHistoryRows.map((r) => (
                    <tr key={r.id}>
                      <td style={{ ...S.td, fontSize: '0.78rem' }}>{new Date(r.createdAt).toLocaleString()}</td>
                      <td style={S.td}>{r.movementType}</td>
                      <td style={S.td}>{r.locationName || '—'}</td>
                      <td style={{ ...S.td, fontWeight: 700 }}>{Number(r.quantityDelta).toFixed(2)} {r.unit}</td>
                      <td style={{ ...S.td, fontSize: '0.78rem', color: '#64748b' }}>{r.notes || '—'}</td>
                    </tr>
                  ))}
                  {materialHistoryRows.length === 0 && (
                    <tr>
                      <td colSpan={5} style={{ ...S.td, textAlign: 'center', color: '#94a3b8' }}>No storage movements found for this material.</td>
                    </tr>
                  )}
                </tbody>
              </table>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
