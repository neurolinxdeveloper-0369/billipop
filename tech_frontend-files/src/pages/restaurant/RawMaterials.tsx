import React, { useEffect, useState } from 'react';
import * as Icons from 'lucide-react';
import { apiFetch, fetchInventoryPermissions, makeIdempotencyKey } from '../../api';

interface Category { id: number; name: string; }
interface Vendor { id: number; name: string; isActive?: boolean; }
interface StorageLocation { id: number; name: string; }

interface Material {
  id: number;
  name: string;
  sku?: string;
  barcode?: string;
  description?: string;
  categoryId: number | null;
  categoryName: string;
  purchaseUnit: string;
  consumptionUnit: string;
  conversionFactor: number;
  purchasePrice: number;
  currentStock: number;
  actualCurrentStock?: number;
  minimumStock: number;
  reorderLevel: number;
  targetStock?: number;
  reorderConfigured?: boolean;
  configurationStatus?: 'CONFIGURED' | 'REORDER_CONFIG_REQUIRED';
  onOrderStock?: number;
  reservedStock?: number;
  suggestedPurchaseQty?: number;
  hasPendingPo?: boolean;
  operationalStatus?: 'IN_STOCK' | 'LOW_STOCK' | 'REORDER_REQUIRED' | 'OUT_OF_STOCK' | 'PO_PENDING';
  calculationBreakdown?: string;
  capacityWarning?: string;
  linkedRecipesCount?: number;
  allocationStrategy?: 'FEFO' | 'FIFO';
  expiryTracking?: boolean;
  shelfLifeDays?: number | null;
  minOrderQty?: number;
  leadTimeDays?: number;
  acceptableVariancePercent?: number;
  averageCost: number;
  stockValuation: number;
  stockStatus: 'HEALTHY' | 'LOW_STOCK' | 'OUT_OF_STOCK';
  defaultVendorId: number | null;
  defaultVendorName?: string;
  defaultVendorWhatsappVerified?: boolean;
  defaultLocationId: number | null;
  defaultLocationName?: string;
  isActive: boolean;
  locationStocks?: { locationId: number; locationName: string; quantity: number }[];
}

const SUPPORTED_UNITS = ['kg', 'gram', 'g', 'litre', 'ml', 'piece', 'pcs', 'packet', 'box', 'dozen'];

const EMPTY_FORM = {
  id: 0, name: '', sku: '', barcode: '', description: '', categoryId: '',
  purchaseUnit: 'kg', consumptionUnit: 'gram', conversionFactor: '1000',
  purchasePrice: '0', minimumStock: '0', reorderLevel: '0', targetStock: '0',
  allocationStrategy: 'FEFO', expiryTracking: false, shelfLifeDays: '',
  minOrderQty: '1', leadTimeDays: '1', acceptableVariancePercent: '5',
  openingStock: '0',
  defaultVendorId: '', defaultLocationId: '',
};

const S = {
  page: { fontFamily: 'Inter, sans-serif', color: '#1e293b' } as React.CSSProperties,
  card: { backgroundColor: 'white', borderRadius: '12px', border: '1px solid #e2e8f0', boxShadow: '0 1px 3px rgba(0,0,0,0.05)' } as React.CSSProperties,
  input: { width: '100%', padding: '0.55rem 0.75rem', border: '1px solid #cbd5e1', borderRadius: '8px', fontSize: '0.875rem', backgroundColor: 'white', color: '#1e293b' } as React.CSSProperties,
  label: { display: 'block', fontSize: '0.75rem', fontWeight: 600, color: '#475569', marginBottom: '0.3rem' } as React.CSSProperties,
  btn: (bg: string, color = 'white', border = 'none'): React.CSSProperties => ({
    display: 'inline-flex', alignItems: 'center', gap: '0.45rem', backgroundColor: bg, color,
    padding: '0.6rem 1rem', borderRadius: '8px', border, fontSize: '0.85rem', fontWeight: 600, cursor: 'pointer',
  }),
  th: { padding: '0.75rem 1rem', fontSize: '0.72rem', fontWeight: 700, color: '#64748b', textTransform: 'uppercase', letterSpacing: '0.04em', backgroundColor: '#f8fafc', borderBottom: '1px solid #e2e8f0', textAlign: 'left' } as React.CSSProperties,
  td: { padding: '0.8rem 1rem', fontSize: '0.875rem', borderBottom: '1px solid #f1f5f9', color: '#334155' } as React.CSSProperties,
  modalOverlay: { position: 'fixed', inset: 0, zIndex: 1000, backgroundColor: 'rgba(15,23,42,0.45)', display: 'flex', alignItems: 'center', justifyContent: 'center', padding: '1rem' } as React.CSSProperties,
};

export default function RawMaterials() {
  const [materials, setMaterials] = useState<Material[]>([]);
  const [categories, setCategories] = useState<Category[]>([]);
  const [vendors, setVendors] = useState<Vendor[]>([]);
  const [locations, setLocations] = useState<StorageLocation[]>([]);
  const [summary, setSummary] = useState<any>(null);
  const [movements, setMovements] = useState<any[]>([]);
  const [perms, setPerms] = useState<string[]>([]);

  const [activeTab, setActiveTab] = useState<'STOCK' | 'ALERTS' | 'LEDGER'>('STOCK');
  const [search, setSearch] = useState('');
  const [categoryFilter, setCategoryFilter] = useState('');
  const [statusFilter, setStatusFilter] = useState<'ALL' | 'IN_STOCK' | 'LOW_STOCK' | 'OUT_OF_STOCK' | 'PO_PENDING' | 'UNCONFIGURED' | 'ARCHIVED'>('ALL');
  const [locationFilter, setLocationFilter] = useState('');
  const [scanBusy, setScanBusy] = useState<boolean>(false);
  const [suggestionFilter, setSuggestionFilter] = useState<'ALL' | 'OUT_OF_STOCK' | 'LOW_STOCK' | 'UNCONFIGURED'>('ALL');
  const [isLoading, setIsLoading] = useState(true);

  const [showModal, setShowModal] = useState(false);
  const [viewItem, setViewItem] = useState<Material | null>(null);
  const [viewDetails, setViewDetails] = useState<{ linkedRecipes: any[]; movements: any[]; reorderHistory: any[] }>({ linkedRecipes: [], movements: [], reorderHistory: [] });
  const [reorderItem, setReorderItem] = useState<Material | null>(null);
  const [reorderForm, setReorderForm] = useState({
    minimumStock: '0', reorderLevel: '0', targetStock: '0',
    defaultVendorId: '', purchaseUnit: 'kg', conversionFactor: '1', minOrderQty: '1', leadTimeDays: '1',
  });
  const [reorderHistoryRows, setReorderHistoryRows] = useState<any[]>([]);
  const [showBulkReorderModal, setShowBulkReorderModal] = useState(false);
  const [bulkRows, setBulkRows] = useState<any[]>([]);

  const [adjustItem, setAdjustItem] = useState<Material | null>(null);
  const [adjustForm, setAdjustForm] = useState({ locationId: '', quantityDelta: '', allowNegative: false, notes: '' });
  const [showAutoPoModal, setShowAutoPoModal] = useState(false);
  const [autoPoBusy, setAutoPoBusy] = useState(false);
  const [autoPoForm, setAutoPoForm] = useState<{
    vendorId: string;
    newVendorName: string;
    newVendorPhone: string;
    includeUnconfiguredOutOfStock: boolean;
    materialIds: number[] | null;
  }>({ vendorId: '', newVendorName: '', newVendorPhone: '', includeUnconfiguredOutOfStock: false, materialIds: null });

  const [form, setForm] = useState(EMPTY_FORM);
  const [newCategory, setNewCategory] = useState('');
  const [toast, setToast] = useState<{ msg: string; type: 'success' | 'error' } | null>(null);

  const canManageMaterials = perms.length === 0 || perms.includes('MANAGE_MATERIALS');
  const canConfigureReorder = perms.length === 0 || perms.includes('CONFIGURE_REORDER_LIMITS');
  const canAdjustStock = perms.length === 0 || perms.includes('ADJUST_STOCK');
  const canAllowNegative = perms.includes('ALLOW_NEGATIVE_STOCK');
  const canCreatePo = perms.length === 0 || perms.includes('CREATE_PO');

  const notify = (msg: string, type: 'success' | 'error' = 'success') => {
    setToast({ msg, type });
    setTimeout(() => setToast(null), 3500);
  };

  const loadData = async () => {
    setIsLoading(true);
    try {
      const [matRes, catRes, venRes, locRes, sumRes, movRes, permInfo] = await Promise.all([
        apiFetch('/api/inventory/materials'),
        apiFetch('/api/inventory/categories'),
        apiFetch('/api/inventory/procurement/vendors'),
        apiFetch('/api/inventory/storage/locations'),
        apiFetch('/api/inventory/controls/summary'),
        apiFetch('/api/inventory/controls/movements'),
        fetchInventoryPermissions(),
      ]);
      setMaterials(matRes.ok ? await matRes.json() : []);
      setCategories(catRes.ok ? await catRes.json() : []);
      setVendors(venRes.ok ? await venRes.json() : []);
      setLocations(locRes.ok ? await locRes.json() : []);
      setSummary(sumRes.ok ? await sumRes.json() : null);
      setMovements(movRes.ok ? await movRes.json() : []);
      setPerms(permInfo.permissions || []);
    } catch {
      notify('Failed to load raw materials', 'error');
    } finally {
      setIsLoading(false);
    }
  };

  useEffect(() => {
    loadData();
    const onBranchChange = () => loadData();
    window.addEventListener('branch_changed', onBranchChange);
    return () => window.removeEventListener('branch_changed', onBranchChange);
  }, []);

  const handleSave = async (e: React.FormEvent) => {
    e.preventDefault();
    const isEdit = form.id > 0;
    const res = await apiFetch(isEdit ? `/api/inventory/materials/${form.id}` : '/api/inventory/materials', {
      method: isEdit ? 'PUT' : 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        name: form.name, sku: form.sku, barcode: form.barcode, description: form.description,
        categoryId: form.categoryId || null, purchaseUnit: form.purchaseUnit, consumptionUnit: form.consumptionUnit,
        conversionFactor: Number(form.conversionFactor || 1), purchasePrice: Number(form.purchasePrice || 0),
        minimumStock: Number(form.minimumStock || 0), reorderLevel: Number(form.reorderLevel || 0),
        targetStock: Number(form.targetStock || 0),
        allocationStrategy: form.allocationStrategy,
        expiryTracking: form.expiryTracking,
        shelfLifeDays: form.shelfLifeDays ? Number(form.shelfLifeDays) : null,
        minOrderQty: Number(form.minOrderQty || 1),
        leadTimeDays: Number(form.leadTimeDays || 1),
        acceptableVariancePercent: Number(form.acceptableVariancePercent || 5),
        openingStock: !isEdit && Number(form.openingStock || 0) > 0 ? Number(form.openingStock) : 0,
        defaultVendorId: form.defaultVendorId || null, defaultLocationId: form.defaultLocationId || null,
      }),
    });
    if (res.ok) {
      notify(isEdit ? 'Material updated' : 'Material saved');
      setShowModal(false);
      setForm(EMPTY_FORM);
      loadData();
    } else {
      const err = await res.json().catch(() => ({}));
      notify(err.message || 'Unable to save material', 'error');
    }
  };

  const handleAddCategory = async () => {
    if (!newCategory.trim()) return;
    const res = await apiFetch('/api/inventory/categories', {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ name: newCategory.trim() }),
    });
    if (res.ok) {
      const created = await res.json();
      setNewCategory('');
      await loadData();
      setForm(prev => ({ ...prev, categoryId: String(created.id) }));
      notify('Category added');
    }
  };

  const handleToggleArchive = async (m: Material) => {
    const res = await apiFetch(`/api/inventory/materials/${m.id}/status`, {
      method: 'PATCH', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ isActive: !m.isActive }),
    });
    if (res.ok) {
      notify(m.isActive ? 'Material archived' : 'Material restored');
      loadData();
    } else {
      const err = await res.json().catch(() => ({}));
      notify(err.message || 'Action denied', 'error');
    }
  };

  const handleAdjustStock = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!adjustItem) return;
    const res = await apiFetch(`/api/inventory/materials/${adjustItem.id}/adjust`, {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        locationId: adjustForm.locationId ? Number(adjustForm.locationId) : null,
        quantityDelta: Number(adjustForm.quantityDelta),
        allowNegative: adjustForm.allowNegative,
        notes: adjustForm.notes,
        idempotencyKey: makeIdempotencyKey(`adj-${adjustItem.id}`),
      }),
    });
    if (res.ok) {
      notify('Stock adjusted with audit movement');
      setAdjustItem(null);
      setAdjustForm({ locationId: '', quantityDelta: '', allowNegative: false, notes: '' });
      loadData();
    } else {
      const err = await res.json().catch(() => ({}));
      notify(err.message || 'Adjustment failed', 'error');
    }
  };

  const openAutoPoAssistant = (targetMaterialIds: number[] | null = null, forceUnconfiguredOut = false) => {
    const activeVens = vendors.filter(v => v.isActive !== false);
    setAutoPoForm({
      vendorId: activeVens.length > 0 ? String(activeVens[0].id) : '',
      newVendorName: '',
      newVendorPhone: '',
      includeUnconfiguredOutOfStock: forceUnconfiguredOut || (suggestionCount === 0 && outCount > 0),
      materialIds: targetMaterialIds,
    });
    setShowAutoPoModal(true);
  };

  const handleOneClickAutoPo = async (targetMaterialIds?: number[], forceUnconfiguredOut = false) => {
    const activeVens = vendors.filter(v => v.isActive !== false);
    const idsList = Array.isArray(targetMaterialIds) && targetMaterialIds.length > 0 ? targetMaterialIds : null;
    if (activeVens.length === 0) {
      openAutoPoAssistant(idsList, forceUnconfiguredOut);
      return;
    }
    const res = await apiFetch('/api/inventory/procurement/auto-po', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        initialStatus: 'PENDING_APPROVAL',
        includeUnconfiguredOutOfStock: forceUnconfiguredOut,
        materialIds: idsList,
      }),
    });
    if (res.ok) {
      const created = await res.json();
      if (Array.isArray(created) && created.length > 0) {
        notify(`Generated ${created.length} Pending-Approval PO(s) for low & out-of-stock materials`);
        loadData();
      } else if ((outCount > 0 || lowCount > 0) && !forceUnconfiguredOut) {
        openAutoPoAssistant(idsList, true);
      } else {
        notify('All low/out-of-stock items already have pending Purchase Orders');
      }
    } else {
      const err = await res.json().catch(() => ({}));
      if (res.status === 400) {
        openAutoPoAssistant(idsList, forceUnconfiguredOut);
      } else {
        notify(err.message || 'Unable to generate Auto-PO', 'error');
      }
    }
  };

  const handleSubmitAutoPoModal = async (e: React.FormEvent) => {
    e.preventDefault();
    setAutoPoBusy(true);
    try {
      let vendorIdNum: number | null = autoPoForm.vendorId ? Number(autoPoForm.vendorId) : null;
      if (!vendorIdNum && autoPoForm.newVendorName.trim()) {
        const vRes = await apiFetch('/api/inventory/procurement/vendors', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({
            name: autoPoForm.newVendorName.trim(),
            phone: autoPoForm.newVendorPhone.trim() || null,
            whatsappNumber: autoPoForm.newVendorPhone.trim() || null,
            whatsappVerified: false,
            leadTimeDays: 2,
          }),
        });
        const vData = await vRes.json().catch(() => ({}));
        if (!vRes.ok) {
          notify(vData.message || 'Failed to add vendor', 'error');
          return;
        }
        vendorIdNum = Number(vData.id);
      }
      if (!vendorIdNum) {
        notify('Please select an existing Vendor or enter a new Vendor name', 'error');
        return;
      }
      const res = await apiFetch('/api/inventory/procurement/auto-po', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          initialStatus: 'PENDING_APPROVAL',
          vendorId: vendorIdNum,
          includeUnconfiguredOutOfStock: autoPoForm.includeUnconfiguredOutOfStock,
          materialIds: autoPoForm.materialIds,
        }),
      });
      const data = await res.json().catch(() => ([]));
      if (res.ok) {
        const count = Array.isArray(data) ? data.length : 0;
        if (count > 0) {
          notify(`Generated ${count} Purchase Order(s) awaiting manager approval`);
          setShowAutoPoModal(false);
          loadData();
        } else {
          notify('No eligible items without existing pending Purchase Orders matched the selected filters', 'error');
        }
      } else {
        notify(data?.message || 'Unable to generate Auto-PO', 'error');
      }
    } finally {
      setAutoPoBusy(false);
    }
  };

  const openEdit = (m: Material) => {
    setForm({
      id: m.id, name: m.name, sku: m.sku || '', barcode: m.barcode || '', description: m.description || '',
      categoryId: m.categoryId ? String(m.categoryId) : '', purchaseUnit: m.purchaseUnit, consumptionUnit: m.consumptionUnit,
      conversionFactor: String(m.conversionFactor), purchasePrice: String(m.purchasePrice || 0),
      minimumStock: String(m.minimumStock), reorderLevel: String(m.reorderLevel),
      targetStock: String(m.targetStock || m.reorderLevel || 0),
      allocationStrategy: m.allocationStrategy || 'FEFO',
      expiryTracking: Boolean(m.expiryTracking),
      shelfLifeDays: m.shelfLifeDays ? String(m.shelfLifeDays) : '',
      minOrderQty: String(m.minOrderQty || 1),
      leadTimeDays: String(m.leadTimeDays || 1),
      acceptableVariancePercent: String(m.acceptableVariancePercent || 5),
      openingStock: '0',
      defaultVendorId: m.defaultVendorId ? String(m.defaultVendorId) : '', defaultLocationId: m.defaultLocationId ? String(m.defaultLocationId) : '',
    });
    setShowModal(true);
  };

  const openViewDetails = async (m: Material) => {
    setViewItem(m);
    setViewDetails({ linkedRecipes: [], movements: [], reorderHistory: [] });
    const [recRes, movRes, histRes] = await Promise.all([
      apiFetch(`/api/inventory/materials/${m.id}/linked-recipes`),
      apiFetch(`/api/inventory/storage/materials/${m.id}/history`),
      apiFetch(`/api/inventory/materials/${m.id}/reorder-history`),
    ]);
    setViewDetails({
      linkedRecipes: recRes.ok ? await recRes.json() : [],
      movements: movRes.ok ? await movRes.json() : [],
      reorderHistory: histRes.ok ? await histRes.json() : [],
    });
  };

  const openReorderModal = async (m: Material) => {
    setReorderItem(m);
    setReorderForm({
      minimumStock: String(m.minimumStock || 0),
      reorderLevel: String(m.reorderLevel || 0),
      targetStock: String(m.targetStock && Number(m.targetStock) > Number(m.reorderLevel) ? m.targetStock : Math.max(Number(m.reorderLevel || 0) + 1, 1)),
      defaultVendorId: m.defaultVendorId ? String(m.defaultVendorId) : '',
      purchaseUnit: m.purchaseUnit || 'kg',
      conversionFactor: String(m.conversionFactor || 1),
      minOrderQty: String(m.minOrderQty || 1),
      leadTimeDays: String(m.leadTimeDays || 1),
    });
    const histRes = await apiFetch(`/api/inventory/materials/${m.id}/reorder-history`);
    setReorderHistoryRows(histRes.ok ? await histRes.json() : []);
  };

  const handleSaveReorderConfig = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!reorderItem) return;
    if (Number(reorderForm.targetStock) <= Number(reorderForm.reorderLevel)) {
      notify('Target stock must be strictly greater than reorder level', 'error');
      return;
    }
    const res = await apiFetch(`/api/inventory/materials/${reorderItem.id}/reorder-config`, {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        minimumStock: Number(reorderForm.minimumStock || 0),
        reorderLevel: Number(reorderForm.reorderLevel || 0),
        targetStock: Number(reorderForm.targetStock || 0),
        defaultVendorId: reorderForm.defaultVendorId || null,
        purchaseUnit: reorderForm.purchaseUnit,
        conversionFactor: Number(reorderForm.conversionFactor || 1),
        minOrderQty: Number(reorderForm.minOrderQty || 1),
        leadTimeDays: Number(reorderForm.leadTimeDays || 1),
      }),
    });
    const data = await res.json().catch(() => ({}));
    if (res.ok) {
      notify(`Saved reorder configuration for ${reorderItem.name}`);
      setReorderItem(null);
      loadData();
    } else {
      notify(data.message || 'Unable to configure reorder limits', 'error');
    }
  };

  const openBulkReorderModal = () => {
    const targetMats = materials.filter(m => m.isActive && !m.reorderConfigured);
    setBulkRows(targetMats.map(m => ({
      materialId: m.id,
      name: m.name,
      consumptionUnit: m.consumptionUnit,
      purchaseUnit: m.purchaseUnit,
      minimumStock: String(m.minimumStock || 0),
      reorderLevel: String(m.reorderLevel || 0),
      targetStock: String(m.targetStock && Number(m.targetStock) > Number(m.reorderLevel) ? m.targetStock : ''),
      defaultVendorId: m.defaultVendorId ? String(m.defaultVendorId) : '',
      minOrderQty: String(m.minOrderQty || 1),
      leadTimeDays: String(m.leadTimeDays || 1),
    })));
    setShowBulkReorderModal(true);
  };

  const handleEvaluateAlerts = async () => {
    setScanBusy(true);
    try {
      const res = await apiFetch('/api/inventory/materials/evaluate-alerts', { method: 'POST' });
      const data = await res.json().catch(() => ({}));
      if (res.ok) {
        notify(`Scanned ${data.evaluatedCount || 0} active material(s) & updated alert history`);
        loadData();
      } else {
        notify(data.message || 'Alert evaluation failed', 'error');
      }
    } finally {
      setScanBusy(false);
    }
  };

  const handleSaveBulkReorder = async (e: React.FormEvent) => {
    e.preventDefault();
    const validRows = bulkRows.filter(r => r.targetStock !== '' && Number(r.targetStock) > 0);
    if (validRows.length === 0) {
      notify('Enter a positive Target Stock level for at least one material row', 'error');
      return;
    }
    for (const r of validRows) {
      if (Number(r.targetStock) <= Number(r.reorderLevel || 0)) {
        notify(`${r.name}: Target stock must exceed reorder level`, 'error');
        return;
      }
    }
    const res = await apiFetch('/api/inventory/materials/reorder-config/bulk', {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        items: validRows.map(r => ({
          materialId: r.materialId,
          minimumStock: Number(r.minimumStock || 0),
          reorderLevel: Number(r.reorderLevel || 0),
          targetStock: Number(r.targetStock),
          defaultVendorId: r.defaultVendorId || null,
          minOrderQty: Number(r.minOrderQty || 1),
          leadTimeDays: Number(r.leadTimeDays || 1),
        })),
      }),
    });
    const data = await res.json().catch(() => ({}));
    if (res.ok) {
      notify(`Updated reorder limits for ${data.updatedCount || validRows.length} material(s)`);
      setShowBulkReorderModal(false);
      loadData();
    } else {
      notify(data.message || 'Bulk reorder update failed', 'error');
    }
  };

  const getEffStock = (m: Material) => Number(m.actualCurrentStock ?? m.currentStock ?? 0);

  const getEffReorder = (m: Material) => Number(m.reorderLevel || 0);

  const getEffTarget = (m: Material) => Number(m.targetStock || 0);

  const isEffConfigured = (m: Material) => Boolean(m.reorderConfigured);


  const getEffStatus = (m: Material): 'IN_STOCK' | 'LOW_STOCK' | 'OUT_OF_STOCK' | 'ARCHIVED' => {
    if (!m.isActive) return 'ARCHIVED';
    const avail = getEffStock(m);
    if (avail <= 0) return 'OUT_OF_STOCK';
    const threshold = Math.max(getEffReorder(m), Number(m.minimumStock || 0));
    if (threshold > 0) {
      const net = avail + Number(m.onOrderStock || 0) - Number(m.reservedStock || 0);
      if (avail < threshold || net < threshold) return 'LOW_STOCK';
    }
    return 'IN_STOCK';
  };

  const filtered = materials.filter(m => {
    const q = search.toLowerCase();
    const matchesSearch = m.name.toLowerCase().includes(q) || (m.sku || '').toLowerCase().includes(q) ||
      (m.barcode || '').toLowerCase().includes(q) || m.categoryName.toLowerCase().includes(q);
    if (!matchesSearch) return false;
    if (categoryFilter && String(m.categoryId || '') !== categoryFilter) return false;
    if (locationFilter && String(m.defaultLocationId || '') !== locationFilter) return false;
    if (statusFilter === 'ARCHIVED') return !m.isActive;
    if (!m.isActive) return false;
    const effStatus = getEffStatus(m);
    if (statusFilter === 'IN_STOCK') return effStatus === 'IN_STOCK';
    if (statusFilter === 'LOW_STOCK') return effStatus === 'LOW_STOCK';
    if (statusFilter === 'OUT_OF_STOCK') return effStatus === 'OUT_OF_STOCK';
    if (statusFilter === 'PO_PENDING') return Boolean(m.hasPendingPo) || Number(m.onOrderStock || 0) > 0;
    if (statusFilter === 'UNCONFIGURED') return !isEffConfigured(m);
    return true;
  });

  const activeMaterials = materials.filter(m => m.isActive);
  const lowCount = summary ? Number(summary.lowStockCount || 0) : activeMaterials.filter(m => getEffStatus(m) === 'LOW_STOCK').length;
  const outCount = summary ? Number(summary.outOfStockCount || 0) : activeMaterials.filter(m => getEffStatus(m) === 'OUT_OF_STOCK').length;
  const inStockCount = summary ? Number(summary.inStockCount || 0) : activeMaterials.filter(m => getEffStatus(m) === 'IN_STOCK').length;
  const poPendingCount = summary ? Number(summary.poPendingCount || 0) : activeMaterials.filter(m => m.hasPendingPo || Number(m.onOrderStock || 0) > 0).length;
  const unconfiguredCount = summary ? Number(summary.unconfiguredCount || 0) : activeMaterials.filter(m => !isEffConfigured(m)).length;
  const suggestionCount = Number(summary?.suggestionCount || 0);
  const totalValue = summary ? Number(summary.totalStockValuation || 0) : activeMaterials.reduce((sum, m) => sum + Number(m.stockValuation || 0), 0);

  return (
    <div style={S.page}>
      {toast && (
        <div style={{ position: 'fixed', top: '1.25rem', right: '1.25rem', zIndex: 1100, padding: '0.75rem 1.15rem', borderRadius: '8px', color: 'white', fontWeight: 600, fontSize: '0.875rem', backgroundColor: toast.type === 'error' ? '#dc2626' : '#059669', boxShadow: '0 8px 20px rgba(0,0,0,0.15)' }}>
          {toast.msg}
        </div>
      )}

      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', flexWrap: 'wrap', gap: '1rem', marginBottom: '1.25rem' }}>
        <div>
          <h1 style={{ fontSize: '1.5rem', fontWeight: 700, color: '#0f172a', margin: 0 }}>Raw Materials & Commissary</h1>
          <p style={{ color: '#64748b', margin: '0.35rem 0 0 0', fontSize: '0.875rem' }}>
            Intelligent stock balances, unit conversions, expiry tracking, target par levels, and immutable ledger
          </p>
        </div>
        <div style={{ display: 'flex', gap: '0.65rem', flexWrap: 'wrap' }}>
          {canCreatePo && (
            <button onClick={() => setActiveTab('ALERTS')} style={S.btn('#f59e0b')}>
              <Icons.Zap size={16} /> 1-Click Auto-PO
            </button>
          )}
          {canManageMaterials && (
            <button onClick={() => { setForm(EMPTY_FORM); setShowModal(true); }} style={S.btn('#0284c7')}>
              <Icons.Plus size={16} /> Add Material
            </button>
          )}
        </div>
      </div>

      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(190px, 1fr))', gap: '0.9rem', marginBottom: '1.25rem' }}>
        <div style={{ ...S.card, padding: '1rem 1.15rem' }}>
          <div style={{ fontSize: '0.78rem', fontWeight: 600, color: '#64748b' }}>Total Inventory Valuation</div>
          <div style={{ fontSize: '1.5rem', fontWeight: 700, color: '#0f172a', marginTop: '0.3rem' }}>
            ₹{totalValue.toFixed(2)}
          </div>
          <div style={{ fontSize: '0.75rem', fontWeight: 600, color: '#059669', marginTop: '0.25rem' }}>
            Active Operational Balance
          </div>
        </div>
        <div onClick={() => setStatusFilter('ALL')} style={{ ...S.card, padding: '1rem 1.15rem', cursor: 'pointer' }}>
          <div style={{ fontSize: '0.78rem', fontWeight: 600, color: '#64748b' }}>Tracked Materials</div>
          <div style={{ fontSize: '1.5rem', fontWeight: 700, color: '#0f172a', marginTop: '0.3rem' }}>{activeMaterials.length}</div>
          <div style={{ fontSize: '0.75rem', color: '#059669', marginTop: '0.25rem' }}>
            {inStockCount} In Stock • {locations.length} Zones
          </div>
        </div>
        <div onClick={() => { setActiveTab('STOCK'); setStatusFilter('LOW_STOCK'); }} style={{ ...S.card, padding: '1rem 1.15rem', borderColor: '#fde68a', cursor: 'pointer' }}>
          <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: '0.78rem', fontWeight: 600, color: '#b45309' }}>
            <span>Low Stock (&lt; Reorder)</span>
            <Icons.AlertTriangle size={16} color="#d97706" />
          </div>
          <div style={{ fontSize: '1.5rem', fontWeight: 700, color: '#d97706', marginTop: '0.3rem' }}>{lowCount}</div>
          <div style={{ fontSize: '0.75rem', color: '#b45309', marginTop: '0.25rem' }}>Click to filter low stock</div>
        </div>
        <div onClick={() => { setActiveTab('STOCK'); setStatusFilter('OUT_OF_STOCK'); }} style={{ ...S.card, padding: '1rem 1.15rem', borderColor: '#fecdd3', cursor: 'pointer' }}>
          <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: '0.78rem', fontWeight: 600, color: '#be123c' }}>
            <span>Out of Stock / Missing Config</span>
            <Icons.AlertCircle size={16} color="#e11d48" />
          </div>
          <div style={{ fontSize: '1.5rem', fontWeight: 700, color: '#dc2626', marginTop: '0.3rem' }}>
            {outCount} <span style={{ fontSize: '0.9rem', fontWeight: 600, color: '#94a3b8' }}>/ {unconfiguredCount} uncfg</span>
          </div>
          <div style={{ fontSize: '0.75rem', color: '#e11d48', marginTop: '0.25rem' }}>
            {summary?.expiryAlertCount ? `${summary.expiryAlertCount} expiring batch alerts` : (outCount === 0 ? 'Zero stock deficit' : `${unconfiguredCount} need reorder config`)}
          </div>
        </div>
        <div onClick={() => setActiveTab('ALERTS')} style={{ ...S.card, padding: '1rem 1.15rem', borderColor: '#bae6fd', cursor: 'pointer' }}>
          <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: '0.78rem', fontWeight: 600, color: '#0369a1' }}>
            <span>Restock Suggestions / POs</span>
            <Icons.Truck size={16} color="#0284c7" />
          </div>
          <div style={{ fontSize: '1.5rem', fontWeight: 700, color: '#0284c7', marginTop: '0.3rem' }}>{suggestionCount}</div>
          <div style={{ fontSize: '0.75rem', color: '#0284c7', marginTop: '0.25rem' }}>
            {poPendingCount} PO pending • {movements.length} ledger
          </div>
        </div>
      </div>

      <div style={{ borderBottom: '1px solid #e2e8f0', display: 'flex', gap: '1.5rem', flexWrap: 'wrap', marginBottom: '1.25rem' }}>
        {[
          { id: 'STOCK', label: 'Stock Overview & Par Levels', icon: Icons.LayoutGrid },
          { id: 'ALERTS', label: `Restock & Alert History (${(summary?.alerts || []).length})`, icon: Icons.Zap },
          { id: 'LEDGER', label: 'Audit Trail Ledger', icon: Icons.FileText },
        ].map(tab => {
          const active = activeTab === tab.id;
          const TabIcon = tab.icon;
          return (
            <button
              key={tab.id}
              onClick={() => setActiveTab(tab.id as any)}
              style={{
                display: 'inline-flex', alignItems: 'center', gap: '0.45rem', padding: '0.6rem 0.15rem',
                background: 'none', border: 'none', borderBottom: active ? '2px solid #0284c7' : '2px solid transparent',
                color: active ? '#0284c7' : '#64748b', fontWeight: active ? 700 : 500, fontSize: '0.875rem', cursor: 'pointer',
              }}
            >
              <TabIcon size={15} /> {tab.label}
            </button>
          );
        })}
      </div>

      {activeTab === 'STOCK' && (
        <div style={{ ...S.card, overflow: 'hidden' }}>
          <div style={{ padding: '0.9rem 1rem', borderBottom: '1px solid #e2e8f0', display: 'flex', gap: '0.75rem', flexWrap: 'wrap', alignItems: 'center' }}>
            <div style={{ position: 'relative', flex: '1 1 220px' }}>
              <Icons.Search size={16} color="#94a3b8" style={{ position: 'absolute', left: '0.75rem', top: '50%', transform: 'translateY(-50%)' }} />
              <input value={search} onChange={e => setSearch(e.target.value)} placeholder="Search material, SKU, barcode..." style={{ ...S.input, paddingLeft: '2.2rem' }} />
            </div>
            <select value={categoryFilter} onChange={e => setCategoryFilter(e.target.value)} style={{ ...S.input, width: 'auto', minWidth: '150px' }}>
              <option value="">All Categories</option>
              {categories.map(c => <option key={c.id} value={c.id}>{c.name}</option>)}
            </select>
            <select value={locationFilter} onChange={e => setLocationFilter(e.target.value)} style={{ ...S.input, width: 'auto', minWidth: '150px' }}>
              <option value="">All Locations</option>
              {locations.map(l => <option key={l.id} value={l.id}>{l.name}</option>)}
            </select>
            <select value={statusFilter} onChange={e => setStatusFilter(e.target.value as any)} style={{ ...S.input, width: 'auto', minWidth: '185px' }}>
              <option value="ALL">Active (All)</option>
              <option value="IN_STOCK">In Stock</option>
              <option value="LOW_STOCK">Low Stock (&lt; Reorder)</option>
              <option value="OUT_OF_STOCK">Out of Stock</option>
              <option value="PO_PENDING">Purchase Order Pending</option>
              <option value="UNCONFIGURED">Reorder Config Required</option>
              <option value="ARCHIVED">Archived</option>
            </select>
          </div>

          <div style={{ overflowX: 'auto' }}>
            <table style={{ width: '100%', borderCollapse: 'collapse' }}>
              <thead>
                <tr>
                  <th style={S.th}>Material</th>
                  <th style={S.th}>Category</th>
                  <th style={{ ...S.th, textAlign: 'right' }}>Current Stock</th>
                  <th style={{ ...S.th, textAlign: 'right' }}>Reorder Level</th>
                  <th style={{ ...S.th, textAlign: 'right' }}>Target Stock</th>
                  <th style={S.th}>Stock Status</th>
                  <th style={{ ...S.th, textAlign: 'right' }}>Actions</th>
                </tr>
              </thead>
              <tbody>
                {isLoading ? (
                  <tr><td colSpan={7} style={{ ...S.td, textAlign: 'center', color: '#94a3b8', padding: '2rem' }}>Loading materials...</td></tr>
                ) : filtered.length === 0 ? (
                  <tr><td colSpan={7} style={{ ...S.td, textAlign: 'center', color: '#94a3b8', padding: '2rem' }}>No raw materials found.</td></tr>
                ) : filtered.map(m => {
                  const effStatus = getEffStatus(m);
                  const effStock = getEffStock(m);
                  const effReorder = getEffReorder(m);
                  const effTarget = getEffTarget(m);
                  const effConfigured = isEffConfigured(m);
                  const statusLabel = effStatus === 'ARCHIVED' ? 'Archived'
                    : effStatus === 'OUT_OF_STOCK' ? 'Out of Stock'
                    : effStatus === 'LOW_STOCK' ? 'Low Stock' : 'In Stock';
                  const statusBg = effStatus === 'ARCHIVED' ? '#f1f5f9'
                    : effStatus === 'OUT_OF_STOCK' ? '#ffe4e6'
                    : effStatus === 'LOW_STOCK' ? '#fef3c7' : '#d1fae5';
                  const statusColor = effStatus === 'ARCHIVED' ? '#475569'
                    : effStatus === 'OUT_OF_STOCK' ? '#be123c'
                    : effStatus === 'LOW_STOCK' ? '#b45309' : '#047857';
                  return (
                    <tr key={m.id}>
                      <td style={S.td}>
                        <div style={{ fontWeight: 600, color: '#0f172a' }}>{m.name}</div>
                        <div style={{ fontSize: '0.73rem', color: '#64748b' }}>
                          {[m.sku, `1 ${m.purchaseUnit} = ${m.conversionFactor} ${m.consumptionUnit}`].filter(Boolean).join(' • ')}
                          {(m.linkedRecipesCount || 0) > 0 && (
                            <span style={{ marginLeft: '0.4rem', color: '#0284c7', fontWeight: 600 }}>• {m.linkedRecipesCount} recipe(s)</span>
                          )}
                        </div>
                      </td>
                      <td style={S.td}>{m.categoryName}</td>
                      <td style={{ ...S.td, textAlign: 'right', fontWeight: 700, color: '#0f172a' }}>
                        <div>{effStock.toFixed(2)} {m.consumptionUnit}</div>
                        {Number(m.reservedStock || 0) > 0 && (
                          <div style={{ fontSize: '0.7rem', color: '#b45309' }}>Res: {Number(m.reservedStock).toFixed(1)}</div>
                        )}
                      </td>
                      <td style={{ ...S.td, textAlign: 'right', fontSize: '0.82rem', color: effConfigured ? '#475569' : '#b45309' }}>
                        {effConfigured ? `${effReorder.toFixed(1)} ${m.consumptionUnit}` : 'Not set'}
                      </td>
                      <td style={{ ...S.td, textAlign: 'right', fontSize: '0.82rem', color: effConfigured ? '#475569' : '#94a3b8' }}>
                        {effConfigured ? `${effTarget.toFixed(1)} ${m.consumptionUnit}` : '—'}
                      </td>
                      <td style={S.td}>
                        <span style={{ padding: '0.2rem 0.6rem', borderRadius: '999px', fontSize: '0.73rem', fontWeight: 600, backgroundColor: statusBg, color: statusColor }}>
                          {statusLabel}
                        </span>
                        {!effConfigured && m.isActive && (
                          <div style={{ marginTop: '0.2rem' }}>
                            <span style={{ padding: '0.12rem 0.45rem', borderRadius: '999px', fontSize: '0.66rem', fontWeight: 600, backgroundColor: '#fffbeb', color: '#b45309', border: '1px solid #fde68a' }}>
                              Reorder Configuration Required
                            </span>
                          </div>
                        )}
                        {(Boolean(m.hasPendingPo) || Number(m.onOrderStock || 0) > 0) && (
                          <div style={{ fontSize: '0.7rem', color: '#1d4ed8', marginTop: '0.15rem', fontWeight: 600 }}>
                            PO Pending (+{Number(m.onOrderStock || 0).toFixed(1)} {m.consumptionUnit})
                          </div>
                        )}
                      </td>
                      <td style={{ ...S.td, textAlign: 'right', whiteSpace: 'nowrap' }}>
                        <button onClick={() => openViewDetails(m)} style={{ background: 'none', border: 'none', color: '#475569', fontWeight: 600, fontSize: '0.78rem', cursor: 'pointer', marginRight: '0.5rem' }}>View</button>
                        {canConfigureReorder && (
                          <button onClick={() => openReorderModal(m)} style={{ background: 'none', border: 'none', color: '#0f766e', fontWeight: 600, fontSize: '0.78rem', cursor: 'pointer', marginRight: '0.5rem' }}>Reorder</button>
                        )}
                        {canManageMaterials && (
                          <>
                            <button onClick={() => openEdit(m)} style={{ background: 'none', border: 'none', color: '#0284c7', fontWeight: 600, fontSize: '0.78rem', cursor: 'pointer', marginRight: '0.5rem' }}>Edit</button>
                            <button onClick={() => handleToggleArchive(m)} style={{ background: 'none', border: 'none', color: '#d97706', fontWeight: 600, fontSize: '0.78rem', cursor: 'pointer' }}>
                              {m.isActive ? 'Archive' : 'Restore'}
                            </button>
                          </>
                        )}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {activeTab === 'ALERTS' && (() => {
        const allSuggestions = ((summary?.poSuggestions || []) as any[]).map(s => ({ ...s, _rowType: 'SUGGESTION' as const }));
        const uncfgItems = ((summary?.unconfiguredRestockItems || []) as any[]).map(u => ({ ...u, _rowType: 'UNCONFIGURED' as const }));
        const combinedRows = [...allSuggestions, ...uncfgItems];
        const outSugCount = combinedRows.filter(r => r.severity === 'OUT_OF_STOCK').length;
        const lowSugCount = combinedRows.filter(r => r.severity === 'LOW_STOCK').length;
        const visibleRows = combinedRows.filter(r => {
          if (suggestionFilter === 'OUT_OF_STOCK') return r.severity === 'OUT_OF_STOCK';
          if (suggestionFilter === 'LOW_STOCK') return r.severity === 'LOW_STOCK';
          if (suggestionFilter === 'UNCONFIGURED') return r._rowType === 'UNCONFIGURED';
          return true;
        });

        return (
        <div style={{ display: 'flex', flexDirection: 'column', gap: '1rem' }}>
          <div style={{ ...S.card, overflow: 'hidden' }}>
            <div style={{ padding: '0.9rem 1rem', borderBottom: '1px solid #e2e8f0', display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: '0.75rem' }}>
              <div>
                <span style={{ fontWeight: 700, color: '#0f172a' }}>Intelligent Restock Suggestions</span>
              </div>
              <div style={{ display: 'flex', gap: '0.5rem', flexWrap: 'wrap' }}>
                {uncfgItems.length > 0 && canConfigureReorder && (
                  <button onClick={openBulkReorderModal} style={S.btn('white', '#b45309', '1px solid #fcd34d')}>
                    <Icons.SlidersHorizontal size={14} /> Bulk Configure Missing ({uncfgItems.length})
                  </button>
                )}
                {canManageMaterials && (
                  <button disabled={scanBusy} onClick={handleEvaluateAlerts} style={S.btn('white', '#334155', '1px solid #cbd5e1')}>
                    <Icons.RefreshCw size={14} /> Scan & Log Alerts
                  </button>
                )}
                {canCreatePo && (
                  <button onClick={() => handleOneClickAutoPo()} style={S.btn('#f59e0b')}>
                    <Icons.Zap size={14} /> Generate Auto-PO
                  </button>
                )}
              </div>
            </div>

            <div style={{ padding: '0.65rem 1rem', borderBottom: '1px solid #f1f5f9', backgroundColor: '#f8fafc', display: 'flex', gap: '0.5rem', flexWrap: 'wrap' }}>
              {[
                { key: 'ALL', label: `All Suggestions (${combinedRows.length})` },
                { key: 'OUT_OF_STOCK', label: `Out of Stock (${outSugCount})` },
                { key: 'LOW_STOCK', label: `Low Stock (${lowSugCount})` },
                { key: 'UNCONFIGURED', label: `Reorder Configuration Required (${uncfgItems.length})` },
              ].map(f => {
                const active = suggestionFilter === f.key;
                return (
                  <button
                    key={f.key}
                    onClick={() => setSuggestionFilter(f.key as any)}
                    style={{
                      padding: '0.35rem 0.75rem', borderRadius: '999px', fontSize: '0.75rem', fontWeight: 600, cursor: 'pointer',
                      border: active ? '1px solid #0284c7' : '1px solid #cbd5e1',
                      backgroundColor: active ? '#0284c7' : 'white',
                      color: active ? 'white' : '#475569',
                    }}
                  >
                    {f.label}
                  </button>
                );
              })}
            </div>

            {visibleRows.length === 0 ? (
              <div style={{ padding: '2rem', textAlign: 'center', color: '#94a3b8', fontSize: '0.875rem' }}>
                No restock alerts matching this filter.
              </div>
            ) : (
              <div style={{ overflowX: 'auto' }}>
                <table style={{ width: '100%', borderCollapse: 'collapse' }}>
                  <thead>
                    <tr>
                      <th style={S.th}>Material</th>
                      <th style={{ ...S.th, textAlign: 'right' }}>Available Stock</th>
                      <th style={{ ...S.th, textAlign: 'right' }}>Reorder Level</th>
                      <th style={{ ...S.th, textAlign: 'right' }}>Target Stock</th>
                      <th style={{ ...S.th, textAlign: 'right' }}>On-Order / Reserved</th>
                      <th style={{ ...S.th, textAlign: 'right' }}>Suggested Purchase</th>
                      <th style={S.th}>Preferred Vendor / Value</th>
                      <th style={S.th}>Reason</th>
                      <th style={{ ...S.th, textAlign: 'right' }}>Actions</th>
                    </tr>
                  </thead>
                  <tbody>
                    {visibleRows.map((row: any) => {
                      const isUncfg = row._rowType === 'UNCONFIGURED';
                      const matchedMat = materials.find(m => m.id === Number(row.materialId));
                      return (
                        <tr key={`${row._rowType}-${row.materialId}`}>
                          <td style={S.td}>
                            <div style={{ display: 'flex', alignItems: 'center', gap: '0.35rem', flexWrap: 'wrap' }}>
                              <span style={{ fontWeight: 600, color: '#0f172a' }}>{row.materialName}</span>
                              <span style={{
                                padding: '0.12rem 0.45rem', borderRadius: '999px', fontSize: '0.66rem', fontWeight: 700,
                                backgroundColor: row.severity === 'OUT_OF_STOCK' ? '#ffe4e6' : '#fef3c7',
                                color: row.severity === 'OUT_OF_STOCK' ? '#be123c' : '#b45309',
                              }}>
                                {row.severity === 'OUT_OF_STOCK' ? 'Out of Stock' : 'Low Stock'}
                              </span>
                            </div>
                            <div style={{ fontSize: '0.72rem', color: '#64748b' }}>{row.categoryName || 'Uncategorized'}</div>
                          </td>
                          <td style={{ ...S.td, textAlign: 'right', fontWeight: 700, color: Number(row.currentStock || 0) <= 0 ? '#dc2626' : '#0f172a' }}>
                            {Number(row.currentStock || 0).toFixed(2)} {row.consumptionUnit}
                          </td>
                          <td style={{ ...S.td, textAlign: 'right', fontSize: '0.82rem' }}>
                            {isUncfg ? <span style={{ color: '#b45309', fontWeight: 600 }}>Not Configured</span> : `${Number(row.reorderLevel || 0).toFixed(1)} ${row.consumptionUnit}`}
                          </td>
                          <td style={{ ...S.td, textAlign: 'right', fontSize: '0.82rem' }}>
                            {isUncfg ? '—' : `${Number(row.targetStock || 0).toFixed(1)} ${row.consumptionUnit}`}
                          </td>
                          <td style={{ ...S.td, textAlign: 'right', fontSize: '0.78rem', color: '#475569' }}>
                            <div>On-Order: {Number(row.onOrderStock || 0).toFixed(1)} {row.consumptionUnit}</div>
                            <div>Reserved: {Number(row.reservedStock || 0).toFixed(1)} {row.consumptionUnit}</div>
                          </td>
                          <td style={{ ...S.td, textAlign: 'right' }}>
                            {isUncfg ? (
                              <span style={{ padding: '0.18rem 0.55rem', borderRadius: '999px', fontSize: '0.7rem', fontWeight: 700, backgroundColor: '#fffbeb', color: '#b45309', border: '1px solid #fde68a' }}>
                                Reorder Configuration Required
                              </span>
                            ) : (
                              <div>
                                <div style={{ fontWeight: 700, color: '#0284c7' }}>
                                  {Number(row.suggestedQty).toFixed(2)} {row.purchaseUnit}
                                </div>
                                {row.calculationBreakdown && (
                                  <div style={{ fontSize: '0.68rem', color: '#64748b', maxWidth: '230px', marginLeft: 'auto' }}>{row.calculationBreakdown}</div>
                                )}
                              </div>
                            )}
                          </td>
                          <td style={S.td}>
                            <div style={{ fontWeight: 500, fontSize: '0.8rem' }}>{row.vendorName || 'Unassigned'}</div>
                            {!isUncfg && (
                              <div style={{ fontSize: '0.72rem', color: '#059669' }}>
                                Est. ₹{Number(row.estimatedPurchaseValue || 0).toFixed(2)}
                              </div>
                            )}
                          </td>
                          <td style={{ ...S.td, fontSize: '0.78rem', color: '#475569', maxWidth: '220px' }}>
                            {row.reason || 'Stock deficit'}
                          </td>
                          <td style={{ ...S.td, textAlign: 'right', whiteSpace: 'nowrap' }}>
                            {matchedMat && canConfigureReorder && (
                              <button onClick={() => openReorderModal(matchedMat)} style={{ ...S.btn('white', '#0f766e', '1px solid #99f6e4'), padding: '0.35rem 0.6rem', fontSize: '0.74rem', marginRight: '0.35rem' }}>
                                {isUncfg ? 'Configure Reorder' : 'Edit Limits'}
                              </button>
                            )}
                            {canCreatePo && (
                              <button
                                onClick={() => handleOneClickAutoPo([Number(row.materialId)], isUncfg)}
                                style={{ ...S.btn(isUncfg ? '#f59e0b' : '#0284c7'), padding: '0.35rem 0.6rem', fontSize: '0.74rem' }}
                              >
                                {isUncfg ? 'Order MOQ' : 'Create PO'}
                              </button>
                            )}
                          </td>
                        </tr>
                      );
                    })}
                  </tbody>
                </table>
              </div>
            )}
          </div>
        </div>
        );
      })()}

      {activeTab === 'LEDGER' && (
        <div style={{ ...S.card, overflow: 'hidden' }}>
          <div style={{ overflowX: 'auto' }}>
            <table style={{ width: '100%', borderCollapse: 'collapse' }}>
              <thead>
                <tr>
                  <th style={S.th}>ID / Time</th>
                  <th style={S.th}>Type</th>
                  <th style={S.th}>Material</th>
                  <th style={S.th}>Location</th>
                  <th style={{ ...S.th, textAlign: 'right' }}>Before</th>
                  <th style={{ ...S.th, textAlign: 'right' }}>Delta</th>
                  <th style={{ ...S.th, textAlign: 'right' }}>After</th>
                  <th style={S.th}>User / Notes</th>
                </tr>
              </thead>
              <tbody>
                {movements.length === 0 ? (
                  <tr><td colSpan={8} style={{ ...S.td, textAlign: 'center', color: '#94a3b8', padding: '2rem' }}>No stock movements recorded.</td></tr>
                ) : movements.map(mov => (
                  <tr key={mov.id}>
                    <td style={{ ...S.td, fontSize: '0.75rem', color: '#64748b' }}>
                      #{mov.id}<br />{(mov.createdAt || '').slice(0, 16).replace('T', ' ')}
                    </td>
                    <td style={{ ...S.td, fontWeight: 600, fontSize: '0.78rem' }}>{mov.movementType}</td>
                    <td style={{ ...S.td, fontWeight: 600 }}>{mov.materialName}</td>
                    <td style={S.td}>{mov.locationName}</td>
                    <td style={{ ...S.td, textAlign: 'right' }}>{mov.balanceBefore ?? '-'} {mov.unit}</td>
                    <td style={{ ...S.td, textAlign: 'right', fontWeight: 700, color: Number(mov.quantityDelta) >= 0 ? '#059669' : '#dc2626' }}>
                      {Number(mov.quantityDelta) >= 0 ? `+${mov.quantityDelta}` : mov.quantityDelta} {mov.unit}
                    </td>
                    <td style={{ ...S.td, textAlign: 'right', fontWeight: 600 }}>{mov.balanceAfter} {mov.unit}</td>
                    <td style={{ ...S.td, fontSize: '0.8rem' }}>
                      <div>{mov.createdBy || 'system'}</div>
                      <div style={{ color: '#64748b', fontSize: '0.75rem' }}>{mov.reason || mov.notes || '-'}</div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {showModal && (
        <div style={S.modalOverlay}>
          <form onSubmit={handleSave} style={{ ...S.card, maxWidth: '640px', width: '100%', padding: '1.5rem', maxHeight: '90vh', overflowY: 'auto' }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '1rem' }}>
              <h2 style={{ margin: 0, fontSize: '1.15rem', fontWeight: 700 }}>{form.id ? 'Edit Material' : 'Add Material'}</h2>
              <button type="button" onClick={() => setShowModal(false)} style={{ background: 'none', border: 'none', cursor: 'pointer', color: '#64748b' }}><Icons.X size={20} /></button>
            </div>
            <div style={{ display: 'grid', gridTemplateColumns: 'repeat(2, 1fr)', gap: '0.75rem' }}>
              <div style={{ gridColumn: 'span 2' }}>
                <label style={S.label}>Material Name *</label>
                <input required value={form.name} onChange={e => setForm({ ...form, name: e.target.value })} style={S.input} />
              </div>
              <div>
                <label style={S.label}>SKU / Code</label>
                <input value={form.sku} onChange={e => setForm({ ...form, sku: e.target.value })} style={S.input} />
              </div>
              <div>
                <label style={S.label}>Barcode</label>
                <input value={form.barcode} onChange={e => setForm({ ...form, barcode: e.target.value })} style={S.input} />
              </div>
              <div style={{ gridColumn: 'span 2' }}>
                <label style={S.label}>Category</label>
                <div style={{ display: 'flex', gap: '0.5rem' }}>
                  <select value={form.categoryId} onChange={e => setForm({ ...form, categoryId: e.target.value })} style={{ ...S.input, flex: 1 }}>
                    <option value="">Uncategorized</option>
                    {categories.map(c => <option key={c.id} value={c.id}>{c.name}</option>)}
                  </select>
                  <input value={newCategory} onChange={e => setNewCategory(e.target.value)} placeholder="New category" style={{ ...S.input, width: '140px' }} />
                  <button type="button" onClick={handleAddCategory} style={S.btn('#f1f5f9', '#334155', '1px solid #cbd5e1')}>Add</button>
                </div>
              </div>
              <div>
                <label style={S.label}>Purchase Unit *</label>
                <select value={form.purchaseUnit} onChange={e => setForm({ ...form, purchaseUnit: e.target.value })} style={S.input}>
                  {SUPPORTED_UNITS.map(u => <option key={u} value={u}>{u}</option>)}
                </select>
              </div>
              <div>
                <label style={S.label}>Consumption Unit *</label>
                <select value={form.consumptionUnit} onChange={e => setForm({ ...form, consumptionUnit: e.target.value })} style={S.input}>
                  {SUPPORTED_UNITS.map(u => <option key={u} value={u}>{u}</option>)}
                </select>
              </div>
              <div>
                <label style={S.label}>Conversion (1 {form.purchaseUnit} = ? {form.consumptionUnit}) *</label>
                <input required type="number" step="0.0001" min="0.0001" value={form.conversionFactor} onChange={e => setForm({ ...form, conversionFactor: e.target.value })} style={S.input} />
              </div>
              <div>
                <label style={S.label}>Purchase Price (per {form.purchaseUnit})</label>
                <input type="number" step="0.01" min="0" value={form.purchasePrice} onChange={e => setForm({ ...form, purchasePrice: e.target.value })} style={S.input} />
              </div>
              <div>
                <label style={S.label}>Minimum Stock ({form.consumptionUnit})</label>
                <input type="number" step="0.01" min="0" value={form.minimumStock} onChange={e => setForm({ ...form, minimumStock: e.target.value })} style={S.input} />
              </div>
              <div>
                <label style={S.label}>Reorder Level ({form.consumptionUnit})</label>
                <input type="number" step="0.01" min="0" value={form.reorderLevel} onChange={e => setForm({ ...form, reorderLevel: e.target.value })} style={S.input} />
              </div>
              <div>
                <label style={S.label}>Target Stock Level ({form.consumptionUnit})</label>
                <input type="number" step="0.01" min="0" value={form.targetStock} onChange={e => setForm({ ...form, targetStock: e.target.value })} style={S.input} />
              </div>
              <div>
                <label style={S.label}>Min Order Qty ({form.purchaseUnit})</label>
                <input type="number" step="0.01" min="0.01" value={form.minOrderQty} onChange={e => setForm({ ...form, minOrderQty: e.target.value })} style={S.input} />
              </div>
              <div>
                <label style={S.label}>Allocation Strategy</label>
                <select value={form.allocationStrategy} onChange={e => setForm({ ...form, allocationStrategy: e.target.value as any })} style={S.input}>
                  <option value="FEFO">FEFO (First Expired, First Out)</option>
                  <option value="FIFO">FIFO (First In, First Out)</option>
                </select>
              </div>
              <div>
                <label style={S.label}>Acceptable Variance (%)</label>
                <input type="number" step="0.1" min="0" max="100" value={form.acceptableVariancePercent} onChange={e => setForm({ ...form, acceptableVariancePercent: e.target.value })} style={S.input} />
              </div>
              <div>
                <label style={S.label}>Preferred Vendor</label>
                <select value={form.defaultVendorId} onChange={e => setForm({ ...form, defaultVendorId: e.target.value })} style={S.input}>
                  <option value="">None</option>
                  {vendors.map(v => <option key={v.id} value={v.id}>{v.name}</option>)}
                </select>
              </div>
              <div>
                <label style={S.label}>Default Storage Location</label>
                <select value={form.defaultLocationId} onChange={e => setForm({ ...form, defaultLocationId: e.target.value })} style={S.input}>
                  <option value="">None</option>
                  {locations.map(l => <option key={l.id} value={l.id}>{l.name}</option>)}
                </select>
              </div>
              <div>
                <label style={{ ...S.label, display: 'flex', alignItems: 'center', gap: '0.45rem', marginTop: '0.4rem' }}>
                  <input type="checkbox" checked={form.expiryTracking} onChange={e => setForm({ ...form, expiryTracking: e.target.checked })} />
                  Enable Expiry Tracking
                </label>
              </div>
              <div>
                <label style={S.label}>Default Shelf Life (days)</label>
                <input type="number" min="1" placeholder="Optional" value={form.shelfLifeDays} onChange={e => setForm({ ...form, shelfLifeDays: e.target.value })} style={S.input} />
              </div>
              {!form.id && (
                <div style={{ gridColumn: 'span 2' }}>
                  <label style={S.label}>Opening Stock ({form.consumptionUnit}) — optional, audited on creation</label>
                  <input type="number" step="0.0001" min="0" value={form.openingStock} onChange={e => setForm({ ...form, openingStock: e.target.value })} style={S.input} />
                </div>
              )}
            </div>
            <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '0.6rem', marginTop: '1.25rem' }}>
              <button type="button" onClick={() => setShowModal(false)} style={S.btn('white', '#475569', '1px solid #cbd5e1')}>Cancel</button>
              <button type="submit" style={S.btn('#0284c7')}>Save Material</button>
            </div>
          </form>
        </div>
      )}

      {viewItem && (
        <div style={S.modalOverlay} onClick={() => setViewItem(null)}>
          <div onClick={e => e.stopPropagation()} style={{ ...S.card, maxWidth: '680px', width: '100%', padding: '1.5rem', maxHeight: '90vh', overflowY: 'auto' }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '1rem' }}>
              <h2 style={{ margin: 0, fontSize: '1.15rem', fontWeight: 700 }}>{viewItem.name}</h2>
              <button onClick={() => setViewItem(null)} style={{ background: 'none', border: 'none', cursor: 'pointer', color: '#64748b' }}><Icons.X size={20} /></button>
            </div>
            <div style={{ fontSize: '0.86rem', color: '#475569', display: 'flex', flexDirection: 'column', gap: '0.45rem' }}>
              <div><strong>Category:</strong> {viewItem.categoryName} • <strong>Strategy:</strong> {viewItem.allocationStrategy || 'FEFO'}</div>
              <div><strong>SKU / Barcode:</strong> {viewItem.sku || '-'} / {viewItem.barcode || '-'}</div>
              <div><strong>Conversion:</strong> 1 {viewItem.purchaseUnit} = {viewItem.conversionFactor} {viewItem.consumptionUnit}</div>
              <div><strong>Stock Position:</strong> Avail {viewItem.currentStock} {viewItem.consumptionUnit} • On-Order {viewItem.onOrderStock || 0} • Reserved {viewItem.reservedStock || 0}</div>
              <div><strong>Limits:</strong> Min {viewItem.minimumStock} • Reorder {viewItem.reorderLevel} • Target {viewItem.targetStock || 0} {viewItem.consumptionUnit}</div>
              <div><strong>Preferred Vendor:</strong> {viewItem.defaultVendorName || '-'} • <strong>Location:</strong> {viewItem.defaultLocationName || '-'}</div>
              {viewItem.calculationBreakdown && <div style={{ color: '#0369a1', fontSize: '0.78rem' }}>{viewItem.calculationBreakdown}</div>}
              {viewItem.locationStocks && viewItem.locationStocks.length > 0 && (
                <div style={{ marginTop: '0.4rem', backgroundColor: '#f8fafc', padding: '0.65rem', borderRadius: '8px', border: '1px solid #e2e8f0' }}>
                  <div style={{ fontWeight: 700, fontSize: '0.78rem', marginBottom: '0.35rem' }}>Location Breakdown</div>
                  {viewItem.locationStocks.map(ls => (
                    <div key={ls.locationId} style={{ display: 'flex', justifyContent: 'space-between', fontSize: '0.8rem' }}>
                      <span>{ls.locationName}</span>
                      <strong>{ls.quantity} {viewItem.consumptionUnit}</strong>
                    </div>
                  ))}
                </div>
              )}

              <div style={{ marginTop: '0.5rem', backgroundColor: '#f8fafc', padding: '0.65rem', borderRadius: '8px', border: '1px solid #e2e8f0' }}>
                <div style={{ fontWeight: 700, fontSize: '0.78rem', marginBottom: '0.35rem' }}>Linked Recipes ({viewDetails.linkedRecipes.length})</div>
                {viewDetails.linkedRecipes.length === 0 ? (
                  <div style={{ fontSize: '0.76rem', color: '#94a3b8' }}>Not linked to any recipe yet.</div>
                ) : viewDetails.linkedRecipes.map((r: any, idx: number) => (
                  <div key={idx} style={{ display: 'flex', justifyContent: 'space-between', fontSize: '0.78rem', padding: '0.18rem 0' }}>
                    <span>{r.dishName} ({r.approvalStatus})</span>
                    <strong>{r.quantity} {r.unit} / {r.yieldQuantity} {r.yieldUnit}</strong>
                  </div>
                ))}
              </div>

              <div style={{ marginTop: '0.4rem', backgroundColor: '#f8fafc', padding: '0.65rem', borderRadius: '8px', border: '1px solid #e2e8f0' }}>
                <div style={{ fontWeight: 700, fontSize: '0.78rem', marginBottom: '0.35rem' }}>Recent Stock Movements ({viewDetails.movements.length})</div>
                {viewDetails.movements.length === 0 ? (
                  <div style={{ fontSize: '0.76rem', color: '#94a3b8' }}>No stock movements recorded.</div>
                ) : viewDetails.movements.slice(0, 8).map((mv: any) => (
                  <div key={mv.id} style={{ display: 'flex', justifyContent: 'space-between', fontSize: '0.76rem', padding: '0.18rem 0' }}>
                    <span>{mv.movementType} ({mv.locationName}) — {mv.createdBy || 'system'}</span>
                    <strong style={{ color: Number(mv.quantityDelta) >= 0 ? '#059669' : '#dc2626' }}>
                      {Number(mv.quantityDelta) >= 0 ? `+${mv.quantityDelta}` : mv.quantityDelta} ({mv.balanceBefore} → {mv.balanceAfter})
                    </strong>
                  </div>
                ))}
              </div>

              <div style={{ marginTop: '0.4rem', backgroundColor: '#f8fafc', padding: '0.65rem', borderRadius: '8px', border: '1px solid #e2e8f0' }}>
                <div style={{ fontWeight: 700, fontSize: '0.78rem', marginBottom: '0.35rem' }}>Reorder Threshold History ({viewDetails.reorderHistory.length})</div>
                {viewDetails.reorderHistory.length === 0 ? (
                  <div style={{ fontSize: '0.76rem', color: '#94a3b8' }}>No reorder limit changes recorded.</div>
                ) : viewDetails.reorderHistory.slice(0, 8).map((rh: any) => (
                  <div key={rh.id} style={{ fontSize: '0.75rem', padding: '0.2rem 0', borderBottom: '1px solid #e2e8f0' }}>
                    <div style={{ fontWeight: 600 }}>{rh.summary}</div>
                    <div style={{ color: '#64748b', fontSize: '0.7rem' }}>By {rh.actor || 'system'} ({rh.actorRole || '-'}) • {(rh.createdAt || '').slice(0, 16).replace('T', ' ')}</div>
                  </div>
                ))}
              </div>
            </div>
            <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '0.5rem', marginTop: '1.1rem', paddingTop: '0.75rem', borderTop: '1px solid #f1f5f9' }}>
              {canConfigureReorder && (
                <button onClick={() => { const m = viewItem; setViewItem(null); openReorderModal(m); }} style={S.btn('#0f766e')}>
                  Configure Reorder
                </button>
              )}
              {canAdjustStock && (
                <button
                  onClick={() => {
                    setAdjustItem(viewItem);
                    setAdjustForm({ locationId: viewItem.defaultLocationId ? String(viewItem.defaultLocationId) : (locations[0]?.id ? String(locations[0].id) : ''), quantityDelta: '', allowNegative: false, notes: '' });
                    setViewItem(null);
                  }}
                  style={S.btn('#0284c7')}
                >
                  Adjust Stock
                </button>
              )}
            </div>
          </div>
        </div>
      )}

      {reorderItem && (
        <div style={S.modalOverlay} onClick={() => setReorderItem(null)}>
          <form onSubmit={handleSaveReorderConfig} onClick={e => e.stopPropagation()} style={{ ...S.card, maxWidth: '580px', width: '100%', padding: '1.5rem', maxHeight: '90vh', overflowY: 'auto' }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '0.9rem' }}>
              <h2 style={{ margin: 0, fontSize: '1.1rem', fontWeight: 700 }}>Configure Reorder Limits — {reorderItem.name}</h2>
              <button type="button" onClick={() => setReorderItem(null)} style={{ background: 'none', border: 'none', cursor: 'pointer', color: '#64748b' }}><Icons.X size={18} /></button>
            </div>
            <div style={{ display: 'grid', gridTemplateColumns: 'repeat(2, 1fr)', gap: '0.7rem' }}>
              <div>
                <label style={S.label}>Minimum Stock ({reorderItem.consumptionUnit})</label>
                <input type="number" step="0.01" min="0" value={reorderForm.minimumStock} onChange={e => setReorderForm({ ...reorderForm, minimumStock: e.target.value })} style={S.input} />
              </div>
              <div>
                <label style={S.label}>Reorder Level ({reorderItem.consumptionUnit}) *</label>
                <input required type="number" step="0.01" min="0" value={reorderForm.reorderLevel} onChange={e => setReorderForm({ ...reorderForm, reorderLevel: e.target.value })} style={S.input} />
              </div>
              <div>
                <label style={S.label}>Target Stock Level ({reorderItem.consumptionUnit}) * (&gt; Reorder)</label>
                <input required type="number" step="0.01" min="0.01" value={reorderForm.targetStock} onChange={e => setReorderForm({ ...reorderForm, targetStock: e.target.value })} style={S.input} />
              </div>
              <div>
                <label style={S.label}>Preferred Vendor</label>
                <select value={reorderForm.defaultVendorId} onChange={e => setReorderForm({ ...reorderForm, defaultVendorId: e.target.value })} style={S.input}>
                  <option value="">None</option>
                  {vendors.map(v => <option key={v.id} value={v.id}>{v.name}</option>)}
                </select>
              </div>
              <div>
                <label style={S.label}>Purchase Unit</label>
                <select value={reorderForm.purchaseUnit} onChange={e => setReorderForm({ ...reorderForm, purchaseUnit: e.target.value })} style={S.input}>
                  {SUPPORTED_UNITS.map(u => <option key={u} value={u}>{u}</option>)}
                </select>
              </div>
              <div>
                <label style={S.label}>Conversion (1 {reorderForm.purchaseUnit} = ? {reorderItem.consumptionUnit})</label>
                <input required type="number" step="0.0001" min="0.0001" value={reorderForm.conversionFactor} onChange={e => setReorderForm({ ...reorderForm, conversionFactor: e.target.value })} style={S.input} />
              </div>
              <div>
                <label style={S.label}>Minimum Order Qty ({reorderForm.purchaseUnit})</label>
                <input required type="number" step="0.01" min="0.01" value={reorderForm.minOrderQty} onChange={e => setReorderForm({ ...reorderForm, minOrderQty: e.target.value })} style={S.input} />
              </div>
              <div>
                <label style={S.label}>Supplier Lead Time (days)</label>
                <input required type="number" min="0" value={reorderForm.leadTimeDays} onChange={e => setReorderForm({ ...reorderForm, leadTimeDays: e.target.value })} style={S.input} />
              </div>
            </div>
            {reorderHistoryRows.length > 0 && (
              <div style={{ marginTop: '0.9rem', padding: '0.6rem', backgroundColor: '#f8fafc', borderRadius: '8px', border: '1px solid #e2e8f0' }}>
                <div style={{ fontWeight: 700, fontSize: '0.76rem', marginBottom: '0.3rem' }}>Change History</div>
                {reorderHistoryRows.slice(0, 5).map((r: any) => (
                  <div key={r.id} style={{ fontSize: '0.73rem', color: '#475569', padding: '0.15rem 0' }}>
                    {r.summary} • <strong>{r.actor}</strong> ({(r.createdAt || '').slice(0, 16).replace('T', ' ')})
                  </div>
                ))}
              </div>
            )}
            <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '0.6rem', marginTop: '1rem' }}>
              <button type="button" onClick={() => setReorderItem(null)} style={S.btn('white', '#475569', '1px solid #cbd5e1')}>Cancel</button>
              <button type="submit" style={S.btn('#0f766e')}>Save Reorder Limits</button>
            </div>
          </form>
        </div>
      )}

      {showBulkReorderModal && (
        <div style={S.modalOverlay} onClick={() => setShowBulkReorderModal(false)}>
          <form onSubmit={handleSaveBulkReorder} onClick={e => e.stopPropagation()} style={{ ...S.card, maxWidth: '860px', width: '100%', padding: '1.5rem', maxHeight: '90vh', overflowY: 'auto' }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '0.75rem' }}>
              <h2 style={{ margin: 0, fontSize: '1.1rem', fontWeight: 700 }}>Bulk Configure Reorder &amp; Par Levels</h2>
              <button type="button" onClick={() => setShowBulkReorderModal(false)} style={{ background: 'none', border: 'none', cursor: 'pointer', color: '#64748b' }}><Icons.X size={18} /></button>
            </div>
            <div style={{ fontSize: '0.78rem', color: '#64748b', marginBottom: '0.75rem' }}>
              Target stock must be strictly greater than Reorder level. Only rows with Target Stock &gt; 0 will be updated.
            </div>
            <table style={{ width: '100%', borderCollapse: 'collapse', fontSize: '0.8rem' }}>
              <thead>
                <tr>
                  <th style={S.th}>Material</th>
                  <th style={S.th}>Min</th>
                  <th style={S.th}>Reorder</th>
                  <th style={S.th}>Target (&gt; Reorder)</th>
                  <th style={S.th}>MOQ</th>
                  <th style={S.th}>Lead (d)</th>
                  <th style={S.th}>Vendor</th>
                </tr>
              </thead>
              <tbody>
                {bulkRows.map((row, idx) => (
                  <tr key={row.materialId}>
                    <td style={S.td}><strong>{row.name}</strong> ({row.consumptionUnit})</td>
                    <td style={S.td}><input type="number" step="0.1" min="0" value={row.minimumStock} onChange={e => { const n = [...bulkRows]; n[idx].minimumStock = e.target.value; setBulkRows(n); }} style={{ ...S.input, width: '75px' }} /></td>
                    <td style={S.td}><input type="number" step="0.1" min="0" value={row.reorderLevel} onChange={e => { const n = [...bulkRows]; n[idx].reorderLevel = e.target.value; setBulkRows(n); }} style={{ ...S.input, width: '75px' }} /></td>
                    <td style={S.td}><input type="number" step="0.1" min="0" placeholder="Target" value={row.targetStock} onChange={e => { const n = [...bulkRows]; n[idx].targetStock = e.target.value; setBulkRows(n); }} style={{ ...S.input, width: '85px' }} /></td>
                    <td style={S.td}><input type="number" step="0.1" min="0.01" value={row.minOrderQty} onChange={e => { const n = [...bulkRows]; n[idx].minOrderQty = e.target.value; setBulkRows(n); }} style={{ ...S.input, width: '70px' }} /></td>
                    <td style={S.td}><input type="number" min="0" value={row.leadTimeDays} onChange={e => { const n = [...bulkRows]; n[idx].leadTimeDays = e.target.value; setBulkRows(n); }} style={{ ...S.input, width: '65px' }} /></td>
                    <td style={S.td}>
                      <select value={row.defaultVendorId} onChange={e => { const n = [...bulkRows]; n[idx].defaultVendorId = e.target.value; setBulkRows(n); }} style={S.input}>
                        <option value="">None</option>
                        {vendors.map(v => <option key={v.id} value={v.id}>{v.name}</option>)}
                      </select>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
            <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '0.6rem', marginTop: '1rem' }}>
              <button type="button" onClick={() => setShowBulkReorderModal(false)} style={S.btn('white', '#475569', '1px solid #cbd5e1')}>Cancel</button>
              <button type="submit" style={S.btn('#0f766e')}>Apply Bulk Reorder Limits</button>
            </div>
          </form>
        </div>
      )}

      {adjustItem && (
        <div style={S.modalOverlay}>
          <form onSubmit={handleAdjustStock} style={{ ...S.card, maxWidth: '440px', width: '100%', padding: '1.5rem', display: 'flex', flexDirection: 'column', gap: '0.75rem' }}>
            <h2 style={{ margin: 0, fontSize: '1.1rem', fontWeight: 700 }}>Adjust Stock — {adjustItem.name}</h2>
            <select required value={adjustForm.locationId} onChange={e => setAdjustForm({ ...adjustForm, locationId: e.target.value })} style={S.input}>
              <option value="">Select storage location *</option>
              {locations.map(l => <option key={l.id} value={l.id}>{l.name}</option>)}
            </select>
            <input required type="number" step="0.0001" placeholder={`Quantity delta in ${adjustItem.consumptionUnit} (e.g. +500 or -100)`} value={adjustForm.quantityDelta} onChange={e => setAdjustForm({ ...adjustForm, quantityDelta: e.target.value })} style={S.input} />
            <input required placeholder="Reason / Audit Note *" value={adjustForm.notes} onChange={e => setAdjustForm({ ...adjustForm, notes: e.target.value })} style={S.input} />
            {canAllowNegative && (
              <label style={{ display: 'flex', alignItems: 'center', gap: '0.45rem', fontSize: '0.8rem', color: '#b45309', fontWeight: 600 }}>
                <input type="checkbox" checked={adjustForm.allowNegative} onChange={e => setAdjustForm({ ...adjustForm, allowNegative: e.target.checked })} />
                Permit negative stock override (Admin/Owner only)
              </label>
            )}
            <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '0.6rem', marginTop: '0.5rem' }}>
              <button type="button" onClick={() => setAdjustItem(null)} style={S.btn('white', '#475569', '1px solid #cbd5e1')}>Cancel</button>
              <button type="submit" style={S.btn('#0284c7')}>Apply Adjustment</button>
            </div>
          </form>
        </div>
      )}

      {showAutoPoModal && (
        <div style={S.modalOverlay}>
          <form onSubmit={handleSubmitAutoPoModal} style={{ ...S.card, maxWidth: '500px', width: '100%', padding: '1.5rem', display: 'flex', flexDirection: 'column', gap: '0.85rem' }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
              <h2 style={{ margin: 0, fontSize: '1.1rem', fontWeight: 700, color: '#0f172a' }}>Generate Purchase Orders (Low & Out of Stock)</h2>
              <button type="button" onClick={() => setShowAutoPoModal(false)} style={{ background: 'none', border: 'none', color: '#64748b', cursor: 'pointer', fontSize: '1.1rem' }}>✕</button>
            </div>
            <div>
              <label style={S.label}>Supplier / Fallback Vendor (used when material vendor is Unassigned)</label>
              <select
                value={autoPoForm.vendorId}
                onChange={e => setAutoPoForm(prev => ({ ...prev, vendorId: e.target.value }))}
                style={S.input}
              >
                <option value="">-- Select existing active Vendor or add below --</option>
                {vendors.filter(v => v.isActive !== false).map(v => (
                  <option key={v.id} value={v.id}>{v.name}</option>
                ))}
              </select>
            </div>
            {!autoPoForm.vendorId && (
              <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '0.6rem', backgroundColor: '#fffbeb', padding: '0.75rem', borderRadius: '8px', border: '1px solid #fde68a' }}>
                <div>
                  <label style={S.label}>New Supplier Name *</label>
                  <input
                    required={!autoPoForm.vendorId}
                    placeholder="e.g. Fresh Agro Wholesale"
                    value={autoPoForm.newVendorName}
                    onChange={e => setAutoPoForm(prev => ({ ...prev, newVendorName: e.target.value }))}
                    style={S.input}
                  />
                </div>
                <div>
                  <label style={S.label}>WhatsApp / Phone (optional)</label>
                  <input
                    placeholder="+919876543210"
                    value={autoPoForm.newVendorPhone}
                    onChange={e => setAutoPoForm(prev => ({ ...prev, newVendorPhone: e.target.value }))}
                    style={S.input}
                  />
                </div>
              </div>
            )}
            <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '0.6rem', marginTop: '0.25rem' }}>
              <button type="button" onClick={() => setShowAutoPoModal(false)} style={S.btn('white', '#475569', '1px solid #cbd5e1')}>Cancel</button>
              <button disabled={autoPoBusy} type="submit" style={S.btn('#f59e0b')}>
                {autoPoBusy ? 'Generating POs...' : 'Generate Purchase Order(s)'}
              </button>
            </div>
          </form>
        </div>
      )}
    </div>
  );
}
