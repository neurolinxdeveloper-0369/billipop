import React, { useEffect, useMemo, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import * as Icons from 'lucide-react';
import { apiFetch, fetchInventoryPermissions, makeIdempotencyKey } from '../../api';
import DishImage from '../../components/restaurant/DishImage';
import DishPhotoManagerModal from '../../components/restaurant/DishPhotoManagerModal';

interface Material {
  id: number;
  name: string;
  purchaseUnit?: string;
  consumptionUnit: string;
  conversionFactor?: number;
  purchasePrice?: number;
  averageCost?: number;
  currentStock?: number;
}

interface StorageLocation {
  id: number;
  name: string;
}

interface RecipeItemDto {
  id?: number;
  materialId?: number | null;
  materialName?: string | null;
  ingredientName?: string | null;
  quantity: number;
  quantityPerServing?: number;
  unit: string;
  consumptionUnit?: string;
  prepLossPercent?: number;
  acceptableVariancePercent?: number | null;
  preparationNotes?: string | null;
  unitCost: number;
  estimatedUnitPrice?: number;
  priceSource?: 'ACTUAL_COST' | 'ILLUSTRATIVE_DEMO' | string;
  missingMaterial?: boolean;
  missingPrice?: boolean;
  lineCost: number;
}

interface DemoEstimateInfo {
  recipeStatus: string;
  isDemoEstimate: boolean;
  yieldQuantity: number;
  yieldUnit: string;
  totalRecipeCost: number;
  costPerServing: number;
  foodCostPercent: number;
  grossProfit: number;
  grossMarginPercent: number;
  hasMissingMaterial: boolean;
  hasMissingPrice: boolean;
  items: RecipeItemDto[];
}

interface DishCatalogEntry {
  dishId: number;
  dishName: string;
  categoryName: string;
  imageBase64?: string | null;
  imageUrl?: string | null;
  imageSource?: string | null;
  imageVerificationStatus?: string | null;
  sellingPrice: number;
  isAvailable: boolean;
  mapped: boolean;
  recipeStatus: 'Mapped' | 'Not Mapped';
  approvalStatus?: 'ESTIMATED_NEEDS_CONFIRMATION' | 'REVIEWED_PENDING_APPROVAL' | 'APPROVED_OPERATIONAL' | string;
  isDemoEstimate?: boolean;
  hasMissingMaterial?: boolean;
  hasMissingPrice?: boolean;
  reviewedBy?: string | null;
  approvedBy?: string | null;
  recipeId: number | null;
  yieldQuantity: number;
  yieldUnit?: string;
  consumptionMode?: 'MADE_TO_ORDER' | 'BATCH_PRODUCTION';
  currentVersion?: number;
  finishedDishStock?: number;
  linkedIngredientsCount: number;
  totalRecipeCost: number;
  costPerServing: number;
  foodCostPercent?: number;
  grossProfit: number;
  grossMargin: number;
  grossMarginPercent: number;
  notes?: string | null;
  items: RecipeItemDto[];
  demoEstimate?: DemoEstimateInfo | null;
}

interface Recipe {
  id: number;
  dishId: number;
  dishName: string;
  imageUrl?: string | null;
  imageBase64?: string | null;
  imageVerificationStatus?: string | null;
  sellingPrice: number;
  yieldQuantity: number;
  yieldUnit?: string;
  consumptionMode?: 'MADE_TO_ORDER' | 'BATCH_PRODUCTION';
  recipeStatus?: string;
  approvalStatus?: string;
  isDemoEstimate?: boolean;
  currentVersion?: number;
  totalRecipeCost: number;
  costPerServing: number;
  foodCostPercent?: number;
  grossProfit: number;
  grossMargin: number;
  grossMarginPercent: number;
  reviewedBy?: string | null;
  approvedBy?: string | null;
  isActive: boolean;
  items: RecipeItemDto[];
}

interface ProductionBatchItem {
  materialId: number;
  materialName: string;
  locationId?: number;
  locationName: string;
  expectedQty: number;
  actualQty: number;
  quantityDeducted: number;
  varianceQty: number;
  variancePercent: number;
  varianceCost: number;
  wasteReason?: string;
  unit: string;
  unitCost: number;
  lineCost: number;
}

interface ProductionBatch {
  id: number;
  batchNumber: string;
  recipeId: number;
  dishId: number;
  dishName: string;
  imageUrl?: string | null;
  imageBase64?: string | null;
  consumptionMode?: string;
  branchName?: string;
  plannedQty: number;
  producedQty: number;
  yieldUnit?: string;
  expectedTotalCost?: number;
  actualTotalCost?: number;
  totalMaterialCost: number;
  totalVarianceCost?: number;
  status: 'DRAFT' | 'PLANNED' | 'IN_PROGRESS' | 'COMPLETED' | 'CANCELLED';
  notes?: string;
  createdBy?: string;
  confirmedBy?: string;
  createdAt: string;
  items: ProductionBatchItem[];
}

interface RecipeFormRow {
  materialId: string;
  ingredientName: string;
  quantity: string;
  unit: string;
  quantityPerServing: string;
  prepLossPercent: string;
  acceptableVariancePercent: string;
  preparationNotes: string;
  estimatedUnitPrice: string;
  priceSource: string;
}

const UNIT_OPTIONS = ['kg', 'g', 'litre', 'ml', 'pcs', 'pack', 'dozen'];
const YIELD_UNITS = ['servings', 'kg', 'portions', 'litres', 'pcs'];
const WASTE_REASONS = [
  { value: '', label: 'No waste reason (normal)' },
  { value: 'SPILLAGE', label: 'Spillage' },
  { value: 'OVER_PREPARATION', label: 'Over-preparation' },
  { value: 'SPOILAGE', label: 'Spoilage' },
  { value: 'COOKING_LOSS', label: 'Cooking loss' },
  { value: 'MEASUREMENT_ERROR', label: 'Measurement error' },
  { value: 'OTHER', label: 'Other' },
];

function normalizeUnit(u?: string): string {
  const s = (u || '').trim().toLowerCase();
  if (['g', 'gm', 'gms', 'gram', 'grams'].includes(s)) return 'g';
  if (['kg', 'kgs', 'kilogram', 'kilograms'].includes(s)) return 'kg';
  if (['l', 'ltr', 'ltrs', 'litre', 'litres', 'liter', 'liters'].includes(s)) return 'litre';
  if (['ml', 'millilitre', 'millilitres', 'milliliter', 'milliliters'].includes(s)) return 'ml';
  if (['pc', 'pcs', 'piece', 'pieces', 'unit', 'units'].includes(s)) return 'pcs';
  if (['doz', 'dozen', 'dozens'].includes(s)) return 'dozen';
  return s;
}

function convertQtyClient(qty: number, fromUnit: string, mat?: Material): number {
  if (!mat || !qty) return qty;
  const f = normalizeUnit(fromUnit);
  const t = normalizeUnit(mat.consumptionUnit);
  if (!f || !t || f === t) return qty;
  if (f === 'kg' && t === 'g') return qty * 1000;
  if (f === 'g' && t === 'kg') return qty / 1000;
  if (f === 'litre' && t === 'ml') return qty * 1000;
  if (f === 'ml' && t === 'litre') return qty / 1000;
  if (f === 'dozen' && t === 'pcs') return qty * 12;
  if (f === 'pcs' && t === 'dozen') return qty / 12;
  if (f === normalizeUnit(mat.purchaseUnit) && mat.conversionFactor && mat.conversionFactor > 0) {
    return qty * mat.conversionFactor;
  }
  return qty;
}

function effectiveMatCost(mat?: Material): number {
  if (!mat) return 0;
  if (mat.averageCost && mat.averageCost > 0) return mat.averageCost;
  if (mat.purchasePrice && mat.purchasePrice > 0) {
    const factor = mat.conversionFactor && mat.conversionFactor > 0 ? mat.conversionFactor : 1;
    return mat.purchasePrice / factor;
  }
  return 0;
}

const S = {
  page: { fontFamily: 'Inter, -apple-system, BlinkMacSystemFont, sans-serif', color: '#1e293b', maxWidth: '1400px' } as React.CSSProperties,
  card: { backgroundColor: 'white', borderRadius: '12px', border: '1px solid #e2e8f0', boxShadow: '0 1px 3px rgba(0,0,0,0.05)' } as React.CSSProperties,
  kpi: { backgroundColor: 'white', borderRadius: '12px', border: '1px solid #e2e8f0', padding: '0.95rem 1.1rem', boxShadow: '0 1px 2px rgba(0,0,0,0.04)' } as React.CSSProperties,
  input: { width: '100%', padding: '0.5rem 0.7rem', border: '1px solid #cbd5e1', borderRadius: '8px', fontSize: '0.85rem', backgroundColor: 'white', color: '#1e293b', boxSizing: 'border-box' } as React.CSSProperties,
  label: { display: 'block', fontSize: '0.74rem', fontWeight: 600, color: '#475569', marginBottom: '0.28rem' } as React.CSSProperties,
  btn: (bg: string, color = 'white', border = 'none'): React.CSSProperties => ({
    display: 'inline-flex', alignItems: 'center', gap: '0.45rem', backgroundColor: bg, color,
    padding: '0.55rem 0.95rem', borderRadius: '8px', border, fontSize: '0.84rem', fontWeight: 600, cursor: 'pointer', whiteSpace: 'nowrap',
  }),
  smallBtn: (bg: string, color = '#334155', border = '1px solid #cbd5e1'): React.CSSProperties => ({
    display: 'inline-flex', alignItems: 'center', gap: '0.3rem', backgroundColor: bg, color,
    padding: '0.35rem 0.68rem', borderRadius: '7px', border, fontSize: '0.76rem', fontWeight: 600, cursor: 'pointer', whiteSpace: 'nowrap',
  }),
  th: { padding: '0.72rem 0.9rem', fontSize: '0.72rem', fontWeight: 700, color: '#64748b', textTransform: 'uppercase', backgroundColor: '#f8fafc', borderBottom: '1px solid #e2e8f0', textAlign: 'left', whiteSpace: 'nowrap' } as React.CSSProperties,
  td: { padding: '0.78rem 0.9rem', fontSize: '0.85rem', borderBottom: '1px solid #f1f5f9', color: '#334155', verticalAlign: 'middle' } as React.CSSProperties,
  modalOverlay: { position: 'fixed', inset: 0, zIndex: 1000, backgroundColor: 'rgba(15,23,42,0.48)', display: 'flex', alignItems: 'center', justifyContent: 'center', padding: '1rem' } as React.CSSProperties,
};

const formatApprovalStatus = (status?: string) => {
  if (status === 'APPROVED_OPERATIONAL') return 'Approved — Operational Recipe';
  if (status === 'REVIEWED_PENDING_APPROVAL') return 'Reviewed — Pending Approval';
  return 'Estimated — Needs Confirmation';
};

const emptyRow = (): RecipeFormRow => ({
  materialId: '',
  ingredientName: '',
  quantity: '',
  unit: 'kg',
  quantityPerServing: '',
  prepLossPercent: '0',
  acceptableVariancePercent: '',
  preparationNotes: '',
  estimatedUnitPrice: '0',
  priceSource: 'ACTUAL_COST',
});

export default function RecipesProduction() {
  const [searchParams, setSearchParams] = useSearchParams();
  const [catalog, setCatalog] = useState<DishCatalogEntry[]>([]);
  const [recipes, setRecipes] = useState<Recipe[]>([]);
  const [batches, setBatches] = useState<ProductionBatch[]>([]);
  const [dishStocks, setDishStocks] = useState<any[]>([]);
  const [materials, setMaterials] = useState<Material[]>([]);
  const [locations, setLocations] = useState<StorageLocation[]>([]);
  const [perms, setPerms] = useState<string[]>([]);
  const [activeTab, setActiveTab] = useState<'RECIPES' | 'PRODUCTION' | 'HISTORY' | 'COGS' | 'BCG'>('RECIPES');

  const [search, setSearch] = useState('');
  const [categoryFilter, setCategoryFilter] = useState('');
  const [statusFilter, setStatusFilter] = useState<'ALL' | 'APPROVED' | 'ESTIMATED' | 'UNMAPPED'>('ALL');

  const [showRecipeModal, setShowRecipeModal] = useState(false);
  const [showProdModal, setShowProdModal] = useState(false);
  const [versionsModal, setVersionsModal] = useState<{ dishName: string; versions: any[] } | null>(null);
  const [confirmBatchModal, setConfirmBatchModal] = useState<ProductionBatch | null>(null);
  const [actualProducedQty, setActualProducedQty] = useState('');
  const [actualRows, setActualRows] = useState<{ materialId: number; materialName: string; expectedQty: number; actualQty: string; unit: string; unitCost: number; wasteReason: string; notes: string }[]>([]);

  const [saving, setSaving] = useState(false);
  const [bulkDemoBusy, setBulkDemoBusy] = useState(false);
  const [photoModalDish, setPhotoModalDish] = useState<{ id: number; name: string; categoryName?: string } | null>(null);
  const [scaledPreview, setScaledPreview] = useState<any>(null);
  const [calcTargetQty, setCalcTargetQty] = useState('1');

  const [recipeForm, setRecipeForm] = useState<{
    recipeId: number | null;
    dishId: string;
    yieldQuantity: string;
    yieldUnit: string;
    consumptionMode: 'MADE_TO_ORDER' | 'BATCH_PRODUCTION';
    recipeStatus: string;
    isDemoEstimate: boolean;
    changeSummary: string;
    notes: string;
    items: RecipeFormRow[];
  }>({
    recipeId: null,
    dishId: '',
    yieldQuantity: '1',
    yieldUnit: 'servings',
    consumptionMode: 'MADE_TO_ORDER',
    recipeStatus: 'ESTIMATED_NEEDS_CONFIRMATION',
    isDemoEstimate: false,
    changeSummary: '',
    notes: '',
    items: [emptyRow()],
  });

  const [prodForm, setProdForm] = useState({ recipeId: '', plannedQty: '1', status: 'COMPLETED', locationId: '', notes: '' });
  const [toast, setToast] = useState<{ msg: string; type: 'success' | 'error' } | null>(null);

  const canManageRecipes = perms.length === 0 || perms.includes('MANAGE_RECIPES');
  const canManageProduction = perms.length === 0 || perms.includes('MANAGE_PRODUCTION');
  const canApproveRecipes =
    perms.includes('APPROVE_RECIPES') ||
    (perms.length === 0 && typeof localStorage !== 'undefined' && /admin|owner|manager/i.test(localStorage.getItem('role') || ''));

  const notify = (msg: string, type: 'success' | 'error' = 'success') => {
    setToast({ msg, type });
    setTimeout(() => setToast(null), 3500);
  };

  const loadData = async () => {
    const [catRes, recRes, prodRes, dsRes, matRes, locRes, permInfo] = await Promise.all([
      apiFetch('/api/inventory/recipes/dish-catalog'),
      apiFetch('/api/inventory/recipes'),
      apiFetch('/api/inventory/production'),
      apiFetch('/api/inventory/production/dish-stocks'),
      apiFetch('/api/inventory/materials?activeOnly=true'),
      apiFetch('/api/inventory/storage/locations'),
      fetchInventoryPermissions(),
    ]);
    setCatalog(catRes.ok ? await catRes.json() : []);
    setRecipes(recRes.ok ? await recRes.json() : []);
    setBatches(prodRes.ok ? await prodRes.json() : []);
    setDishStocks(dsRes.ok ? await dsRes.json() : []);
    setMaterials(matRes.ok ? await matRes.json() : []);
    setLocations(locRes.ok ? await locRes.json() : []);
    setPerms(permInfo.permissions || []);
  };

  useEffect(() => {
    loadData();
    const onBranchChange = () => loadData();
    window.addEventListener('branch_changed', onBranchChange);
    return () => window.removeEventListener('branch_changed', onBranchChange);
  }, []);

  useEffect(() => {
    const dishParam = searchParams.get('dishId');
    if (!dishParam || catalog.length === 0) return;
    const entry = catalog.find((d) => String(d.dishId) === dishParam);
    if (entry) {
      openRecipeEditor(entry);
      const next = new URLSearchParams(searchParams);
      next.delete('dishId');
      setSearchParams(next, { replace: true });
    }
  }, [catalog, searchParams]);

  useEffect(() => {
    const qty = Number(prodForm.plannedQty || 0);
    if (!showProdModal || !prodForm.recipeId || qty <= 0) {
      setScaledPreview(null);
      return;
    }
    let active = true;
    apiFetch(`/api/inventory/recipes/${prodForm.recipeId}/scale?quantity=${qty}`)
      .then((res) => (res.ok ? res.json() : null))
      .then((data) => { if (active) setScaledPreview(data); })
      .catch(() => { if (active) setScaledPreview(null); });
    return () => { active = false; };
  }, [showProdModal, prodForm.recipeId, prodForm.plannedQty]);

  const categories = useMemo(
    () => Array.from(new Set(catalog.map((d) => d.categoryName).filter(Boolean))).sort(),
    [catalog]
  );

  const filteredCatalog = useMemo(() => {
    const q = search.trim().toLowerCase();
    return catalog.filter((d) => {
      const appStatus = d.approvalStatus || (d.mapped ? 'APPROVED_OPERATIONAL' : 'ESTIMATED_NEEDS_CONFIRMATION');
      const isApproved = d.mapped && appStatus === 'APPROVED_OPERATIONAL' && !d.isDemoEstimate;
      if (statusFilter === 'APPROVED' && !isApproved) return false;
      if (statusFilter === 'ESTIMATED' && isApproved) return false;
      if (statusFilter === 'UNMAPPED' && d.mapped) return false;
      if (categoryFilter && d.categoryName !== categoryFilter) return false;
      if (q) {
        const hay = `${d.dishName} ${d.categoryName}`.toLowerCase();
        if (!hay.includes(q)) return false;
      }
      return true;
    });
  }, [catalog, search, categoryFilter, statusFilter]);

  const approvedCount = useMemo(
    () => catalog.filter((d) => d.mapped && (d.approvalStatus || 'APPROVED_OPERATIONAL') === 'APPROVED_OPERATIONAL').length,
    [catalog]
  );
  const estimatedDraftCount = useMemo(
    () => catalog.filter((d) => d.mapped && d.approvalStatus && d.approvalStatus !== 'APPROVED_OPERATIONAL').length,
    [catalog]
  );
  const unmappedCount = useMemo(() => catalog.filter((d) => !d.mapped).length, [catalog]);
  const avgMarginDisplay = useMemo(() => {
    const margins = catalog
      .filter((d) => d.mapped)
      .map((d) => Number(d.grossMarginPercent || 0));
    if (margins.length === 0) return 0;
    return margins.reduce((acc, v) => acc + v, 0) / margins.length;
  }, [catalog]);

  const openRecipeEditor = (entry?: DishCatalogEntry) => {
    if (!entry) {
      setCalcTargetQty('1');
      setRecipeForm({
        recipeId: null,
        dishId: '',
        yieldQuantity: '1',
        yieldUnit: 'servings',
        consumptionMode: 'MADE_TO_ORDER',
        recipeStatus: 'ESTIMATED_NEEDS_CONFIRMATION',
        isDemoEstimate: false,
        changeSummary: '',
        notes: '',
        items: [emptyRow()],
      });
      setShowRecipeModal(true);
      return;
    }

    const sourceItems = entry.mapped && entry.items.length > 0 ? entry.items : [];
    const baseYield = entry.mapped ? entry.yieldQuantity || 1 : 1;
    const baseUnit = entry.mapped ? entry.yieldUnit || 'servings' : 'servings';

    const items: RecipeFormRow[] = sourceItems.length > 0
      ? sourceItems.map((it) => ({
          materialId: it.materialId ? String(it.materialId) : '',
          ingredientName: it.ingredientName || it.materialName || '',
          quantity: String(it.quantity),
          unit: it.unit || it.consumptionUnit || 'kg',
          quantityPerServing: String(it.quantityPerServing ?? (Number(it.quantity) / Math.max(1, Number(baseYield)))),
          prepLossPercent: String(it.prepLossPercent ?? 0),
          acceptableVariancePercent: it.acceptableVariancePercent != null ? String(it.acceptableVariancePercent) : '',
          preparationNotes: it.preparationNotes || '',
          estimatedUnitPrice: '0',
          priceSource: it.materialId ? 'ACTUAL_COST' : 'MISSING_COST',
        }))
      : [emptyRow()];

    setCalcTargetQty(String(baseYield));
    setRecipeForm({
      recipeId: entry.recipeId,
      dishId: String(entry.dishId),
      yieldQuantity: String(baseYield),
      yieldUnit: baseUnit,
      consumptionMode: entry.consumptionMode || 'MADE_TO_ORDER',
      recipeStatus: entry.mapped
        ? entry.approvalStatus || 'APPROVED_OPERATIONAL'
        : 'ESTIMATED_NEEDS_CONFIRMATION',
      isDemoEstimate: false,
      changeSummary: '',
      notes: entry.notes || '',
      items,
    });
    setShowRecipeModal(true);
  };

  const openVersions = async (recipeId: number, dishName: string) => {
    const res = await apiFetch(`/api/inventory/recipes/${recipeId}/versions`);
    if (res.ok) {
      setVersionsModal({ dishName, versions: await res.json() });
    }
  };

  const selectedDish = useMemo(
    () => catalog.find((d) => String(d.dishId) === recipeForm.dishId) || null,
    [catalog, recipeForm.dishId]
  );

  const liveCosting = useMemo(() => {
    const yieldQty = Math.max(0.0001, Number(recipeForm.yieldQuantity || 1));
    const scaleFactor = Math.max(0.0001, Number(calcTargetQty || yieldQty)) / yieldQty;
    let totalCost = 0;
    let hasMissingMaterial = false;
    let hasDemoPrice = false;
    const rowCosts = recipeForm.items.map((row) => {
      const mat = materials.find((m) => String(m.id) === row.materialId);
      const qty = Number(row.quantity || 0);
      const loss = Math.max(0, Number(row.prepLossPercent || 0));
      if (!mat) hasMissingMaterial = true;
      const matCost = effectiveMatCost(mat);
      const unitCost = mat && matCost > 0 ? matCost : 0;
      if (!mat || matCost <= 0) hasDemoPrice = true;
      if (qty <= 0) return { cost: 0, scaledQty: 0, scaledCost: 0 };
      const effQty = qty * (1 + loss / 100);
      const converted = mat ? convertQtyClient(effQty, row.unit || mat.consumptionUnit, mat) : effQty;
      const cost = converted * unitCost;
      totalCost += cost;
      return {
        cost,
        scaledQty: qty * scaleFactor,
        scaledCost: cost * scaleFactor,
      };
    });
    const costPerServing = totalCost / yieldQty;
    const sellingPrice = Number(selectedDish?.sellingPrice || 0);
    const grossProfit = sellingPrice - costPerServing;
    const grossMarginPercent = sellingPrice > 0 ? (grossProfit * 100) / sellingPrice : 0;
    const foodCostPercent = sellingPrice > 0 ? (costPerServing * 100) / sellingPrice : 0;
    const scaledBatchCost = totalCost * scaleFactor;
    return {
      totalCost,
      costPerServing,
      sellingPrice,
      grossProfit,
      grossMarginPercent,
      foodCostPercent,
      scaledBatchCost,
      hasMissingMaterial,
      hasDemoPrice,
      rowCosts,
    };
  }, [recipeForm, materials, selectedDish, calcTargetQty]);

  const submitRecipeWithMode = async (mode: 'DEMO_DRAFT' | 'CONFIRM_REVIEW' | 'APPROVE') => {
    if (!recipeForm.dishId) {
      notify('Please select a dish', 'error');
      return;
    }
    if (recipeForm.items.length === 0) {
      notify('Add at least one ingredient before saving', 'error');
      return;
    }
    const missingAnyMaterial = recipeForm.items.some((i) => !i.materialId);
    if (mode !== 'DEMO_DRAFT' && missingAnyMaterial) {
      notify('Map all missing ingredients to real raw materials before confirming or approving', 'error');
      return;
    }

    setSaving(true);
    try {
      const res = await apiFetch('/api/inventory/recipes', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          dishId: Number(recipeForm.dishId),
          yieldQuantity: Number(recipeForm.yieldQuantity || 1),
          yieldUnit: recipeForm.yieldUnit,
          consumptionMode: recipeForm.consumptionMode,
          recipeStatus: 'ESTIMATED_NEEDS_CONFIRMATION',
          isDemoEstimate: false,
          changeSummary: recipeForm.changeSummary.trim() || (mode === 'DEMO_DRAFT' ? 'Saved recipe draft' : mode === 'CONFIRM_REVIEW' ? 'Reviewed & mapped recipe' : 'Confirmed operational recipe'),
          notes: recipeForm.notes.trim() || null,
          items: recipeForm.items.map((i) => ({
            materialId: i.materialId ? Number(i.materialId) : null,
            ingredientName: i.ingredientName.trim() || null,
            quantity: Number(i.quantity),
            quantityPerServing: i.quantityPerServing ? Number(i.quantityPerServing) : undefined,
            unit: i.unit,
            prepLossPercent: Number(i.prepLossPercent || 0),
            acceptableVariancePercent: i.acceptableVariancePercent ? Number(i.acceptableVariancePercent) : null,
            preparationNotes: i.preparationNotes.trim() || null,
            estimatedUnitPrice: 0,
          })),
        }),
      });
      if (!res.ok) {
        const err = await res.json().catch(() => ({}));
        notify(err.message || 'Failed to save recipe', 'error');
        return;
      }
      const saved = await res.json();
      if (mode === 'CONFIRM_REVIEW' || mode === 'APPROVE') {
        const cRes = await apiFetch(`/api/inventory/recipes/${saved.id}/confirm`, { method: 'POST' });
        if (!cRes.ok) {
          const err = await cRes.json().catch(() => ({}));
          notify(err.message || 'Saved draft, but confirmation failed', 'error');
          await loadData();
          return;
        }
      }
      if (mode === 'APPROVE') {
        const aRes = await apiFetch(`/api/inventory/recipes/${saved.id}/approve`, { method: 'POST' });
        if (!aRes.ok) {
          const err = await aRes.json().catch(() => ({}));
          notify(err.message || 'Reviewed, but approval requires Manager/Owner role', 'error');
          await loadData();
          return;
        }
        notify('Operational recipe approved and active for production');
      } else if (mode === 'CONFIRM_REVIEW') {
        notify('Recipe reviewed — pending Manager approval');
      } else {
        notify('Recipe draft saved (zero stock deducted)');
      }
      setShowRecipeModal(false);
      await loadData();
    } finally {
      setSaving(false);
    }
  };

  const handleSaveRecipe = async (e: React.FormEvent) => {
    e.preventDefault();
    const hasMissing = recipeForm.items.some((i) => !i.materialId);
    await submitRecipeWithMode(hasMissing || recipeForm.isDemoEstimate ? 'DEMO_DRAFT' : 'CONFIRM_REVIEW');
  };

  const handleConfirmRecipe = async (recipeId: number) => {
    const res = await apiFetch(`/api/inventory/recipes/${recipeId}/confirm`, { method: 'POST' });
    if (res.ok) {
      notify('Recipe marked as Reviewed — Pending Approval');
      await loadData();
    } else {
      const err = await res.json().catch(() => ({}));
      notify(err.message || 'Cannot confirm recipe', 'error');
    }
  };

  const handleApproveRecipe = async (recipeId: number) => {
    const res = await apiFetch(`/api/inventory/recipes/${recipeId}/approve`, { method: 'POST' });
    if (res.ok) {
      notify('Operational recipe approved');
      await loadData();
    } else {
      const err = await res.json().catch(() => ({}));
      notify(err.message || 'Approval requires authorized role and mapped raw materials', 'error');
    }
  };

  const handleCreateBatch = async (e: React.FormEvent) => {
    e.preventDefault();
    const res = await apiFetch('/api/inventory/production', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        recipeId: Number(prodForm.recipeId),
        plannedQty: Number(prodForm.plannedQty),
        producedQty: Number(prodForm.plannedQty),
        status: prodForm.status,
        locationId: prodForm.locationId ? Number(prodForm.locationId) : null,
        notes: prodForm.notes,
        idempotencyKey: makeIdempotencyKey('prd'),
      }),
    });
    if (res.ok) {
      notify(prodForm.status === 'COMPLETED'
        ? 'Production confirmed & raw-material stock deducted'
        : `Production batch created (${prodForm.status})`);
      setShowProdModal(false);
      await loadData();
    } else {
      const err = await res.json().catch(() => ({}));
      notify(err.message || 'Production failed', 'error');
    }
  };

  const handleStartBatch = async (id: number) => {
    const res = await apiFetch(`/api/inventory/production/${id}/start`, { method: 'POST' });
    if (res.ok) {
      const data = await res.json();
      notify(data.warnings?.length ? `Started with warnings: ${data.warnings[0]}` : 'Batch started (In Progress)');
      await loadData();
    } else {
      const err = await res.json().catch(() => ({}));
      notify(err.message || 'Unable to start batch', 'error');
    }
  };

  const openConfirmActualModal = (batch: ProductionBatch) => {
    setConfirmBatchModal(batch);
    setActualProducedQty(String(batch.producedQty && batch.producedQty > 0 ? batch.producedQty : batch.plannedQty));
    setActualRows(batch.items.map((it) => ({
      materialId: it.materialId,
      materialName: it.materialName,
      expectedQty: Number(it.expectedQty || it.quantityDeducted || 0),
      actualQty: String(it.actualQty && it.actualQty > 0 ? it.actualQty : (it.expectedQty || it.quantityDeducted || 0)),
      unit: it.unit,
      unitCost: Number(it.unitCost || 0),
      wasteReason: it.wasteReason || '',
      notes: '',
    })));
  };

  const handleSubmitConfirmOrActuals = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!confirmBatchModal) return;
    const isCompleted = confirmBatchModal.status === 'COMPLETED';
    const endpoint = isCompleted
      ? `/api/inventory/production/${confirmBatchModal.id}/actual-usage`
      : `/api/inventory/production/${confirmBatchModal.id}/confirm`;

    const res = await apiFetch(endpoint, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        actualProducedQty: Number(actualProducedQty),
        actualItems: actualRows.map((r) => ({
          materialId: r.materialId,
          actualQty: Number(r.actualQty),
          wasteReason: r.wasteReason || null,
          notes: r.notes || null,
        })),
      }),
    });
    if (res.ok) {
      notify(isCompleted ? 'Actual ingredient usage & variance recorded' : 'Production confirmed & stock deducted');
      setConfirmBatchModal(null);
      await loadData();
    } else {
      const err = await res.json().catch(() => ({}));
      notify(err.message || 'Failed to record usage', 'error');
    }
  };

  const handleSyncMaterialsFromRecipes = async () => {
    setBulkDemoBusy(true);
    try {
      const res = await apiFetch('/api/inventory/materials/ingredient-extraction/sync', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ idempotencyKey: makeIdempotencyKey('recipe-mat-sync'), autoCreateMissing: true }),
      });
      const data = await res.json().catch(() => ({}));
      if (res.ok) {
        notify(`Created ${data.createdMaterialsCount || 0} zero-stock raw material(s) & mapped ${data.linkedRecipeItemsCount || 0} ingredient(s)`);
        await loadData();
      } else {
        notify(data.message || 'Auto-map failed', 'error');
      }
    } finally {
      setBulkDemoBusy(false);
    }
  };

  const handleCancelBatch = async (id: number) => {
    const res = await apiFetch(`/api/inventory/production/${id}/cancel`, { method: 'POST' });
    if (res.ok) {
      notify('Production cancelled & stock movements safely reversed');
      await loadData();
    } else {
      const err = await res.json().catch(() => ({}));
      notify(err.message || 'Cancel failed', 'error');
    }
  };

  const activeRecipes = recipes.filter((r) => r.isActive);
  const operationalRecipes = activeRecipes.filter((r) => (r.approvalStatus || 'APPROVED_OPERATIONAL') === 'APPROVED_OPERATIONAL' && !r.isDemoEstimate);
  const activeBatches = batches.filter((b) => ['DRAFT', 'PLANNED', 'IN_PROGRESS'].includes(b.status));
  const historicalBatches = batches.filter((b) => ['COMPLETED', 'CANCELLED'].includes(b.status));

  return (
    <div style={S.page}>
      {toast && (
        <div style={{
          position: 'fixed', top: '1.25rem', right: '1.25rem', zIndex: 1100, padding: '0.75rem 1.15rem',
          borderRadius: '8px', color: 'white', fontWeight: 600, fontSize: '0.875rem',
          backgroundColor: toast.type === 'error' ? '#dc2626' : '#059669',
          boxShadow: '0 10px 25px rgba(15,23,42,0.16)',
        }}>
          {toast.msg}
        </div>
      )}

      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', flexWrap: 'wrap', gap: '1rem', marginBottom: '1.15rem' }}>
        <div>
          <div style={{ display: 'flex', alignItems: 'center', gap: '0.65rem', flexWrap: 'wrap' }}>
            <h1 style={{ fontSize: '1.5rem', fontWeight: 700, color: '#0f172a', margin: 0 }}>Recipes & Production Management</h1>
            <span style={{ padding: '0.2rem 0.6rem', fontSize: '0.75rem', fontWeight: 600, borderRadius: '6px', backgroundColor: '#e0f2fe', color: '#0284c7' }}>
              Batch & Made-to-Order
            </span>
          </div>
          <p style={{ color: '#64748b', margin: '0.3rem 0 0 0', fontSize: '0.86rem' }}>
            Recipe mapping, review &amp; approval workflow, batch scaling, actual usage variance, and POS deduction mode
          </p>
        </div>
        <div style={{ display: 'flex', gap: '0.55rem', flexWrap: 'wrap' }}>
          {canManageRecipes && (
            <button disabled={bulkDemoBusy} onClick={handleSyncMaterialsFromRecipes} style={S.btn('#0f766e')}>
              <Icons.Link size={15} /> {bulkDemoBusy ? 'Syncing...' : 'Sync Missing Materials'}
            </button>
          )}
          {canManageProduction && (
            <button onClick={() => setShowProdModal(true)} style={S.btn('white', '#334155', '1px solid #cbd5e1')}>
              <Icons.Flame size={16} color="#f97316" /> New Production Batch
            </button>
          )}
          {canManageRecipes && (
            <button onClick={() => openRecipeEditor()} style={S.btn('#0284c7')}>
              <Icons.Plus size={16} /> Map Recipe
            </button>
          )}
        </div>
      </div>

      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(190px, 1fr))', gap: '0.85rem', marginBottom: '0.9rem' }}>
        <div style={S.kpi}>
          <div style={{ fontSize: '0.72rem', fontWeight: 700, color: '#64748b', textTransform: 'uppercase' }}>Total Menu Dishes</div>
          <div style={{ fontSize: '1.55rem', fontWeight: 800, color: '#0f172a', marginTop: '0.25rem' }}>{catalog.length}</div>
        </div>
        <div style={S.kpi}>
          <div style={{ fontSize: '0.72rem', fontWeight: 700, color: '#64748b', textTransform: 'uppercase' }}>Operational Approved</div>
          <div style={{ fontSize: '1.55rem', fontWeight: 800, color: '#059669', marginTop: '0.25rem' }}>{approvedCount} / {catalog.length}</div>
          <div style={{ fontSize: '0.73rem', color: '#64748b' }}>{estimatedDraftCount} awaiting review/mapping</div>
        </div>
        <div style={S.kpi}>
          <div style={{ fontSize: '0.72rem', fontWeight: 700, color: '#64748b', textTransform: 'uppercase' }}>Active Kitchen Batches</div>
          <div style={{ fontSize: '1.55rem', fontWeight: 800, color: '#f97316', marginTop: '0.25rem' }}>{activeBatches.length}</div>
        </div>
        <div style={S.kpi}>
          <div style={{ fontSize: '0.72rem', fontWeight: 700, color: '#64748b', textTransform: 'uppercase' }}>Avg Gross Margin</div>
          <div style={{ fontSize: '1.55rem', fontWeight: 800, color: '#0284c7', marginTop: '0.25rem' }}>{avgMarginDisplay.toFixed(1)}%</div>
        </div>
      </div>

      <div style={{ borderBottom: '1px solid #e2e8f0', display: 'flex', gap: '1.5rem', flexWrap: 'wrap', marginBottom: '1.15rem' }}>
        {[
          { id: 'RECIPES', label: `Dish Recipes (${catalog.length})`, icon: Icons.ChefHat },
          { id: 'PRODUCTION', label: `Active Production (${activeBatches.length})`, icon: Icons.Flame },
          { id: 'HISTORY', label: `Production History (${historicalBatches.length})`, icon: Icons.History },
          { id: 'COGS', label: 'Expected vs Actual Cost', icon: Icons.Scale },
          { id: 'BCG', label: 'Menu Margin Matrix', icon: Icons.PieChart },
        ].map((t) => {
          const active = activeTab === t.id;
          const TabIcon = t.icon;
          return (
            <button
              key={t.id}
              onClick={() => setActiveTab(t.id as any)}
              style={{
                display: 'inline-flex', alignItems: 'center', gap: '0.45rem', padding: '0.6rem 0.15rem',
                background: 'none', border: 'none', borderBottom: active ? '2px solid #0284c7' : '2px solid transparent',
                color: active ? '#0284c7' : '#475569', fontWeight: active ? 700 : 500, fontSize: '0.86rem', cursor: 'pointer',
              }}
            >
              <TabIcon size={15} /> {t.label}
            </button>
          );
        })}
      </div>

      {activeTab === 'RECIPES' && (
        <div style={{ ...S.card, overflow: 'hidden' }}>
          <div style={{ padding: '0.85rem 1rem', borderBottom: '1px solid #e2e8f0', display: 'flex', gap: '0.65rem', flexWrap: 'wrap', alignItems: 'center' }}>
            <div style={{ position: 'relative', flex: '1 1 240px', maxWidth: '340px' }}>
              <Icons.Search size={15} color="#94a3b8" style={{ position: 'absolute', left: '0.7rem', top: '50%', transform: 'translateY(-50%)' }} />
              <input style={{ ...S.input, paddingLeft: '2.1rem' }} placeholder="Search dishes or categories..." value={search} onChange={(e) => setSearch(e.target.value)} />
            </div>
            <select style={{ ...S.input, width: 'auto', minWidth: '170px' }} value={categoryFilter} onChange={(e) => setCategoryFilter(e.target.value)}>
              <option value="">All Categories</option>
              {categories.map((c) => <option key={c} value={c}>{c}</option>)}
            </select>
            <select style={{ ...S.input, width: 'auto', minWidth: '175px' }} value={statusFilter} onChange={(e) => setStatusFilter(e.target.value as any)}>
              <option value="ALL">All Statuses ({catalog.length})</option>
              <option value="APPROVED">Approved Operational ({approvedCount})</option>
              <option value="ESTIMATED">Estimated / Pending ({estimatedDraftCount})</option>
              <option value="UNMAPPED">Not Saved in DB ({unmappedCount})</option>
            </select>
          </div>

          <div style={{ overflowX: 'auto' }}>
            <table style={{ width: '100%', borderCollapse: 'collapse' }}>
              <thead>
                <tr>
                  <th style={S.th}>Menu Dish</th>
                  <th style={S.th}>Category</th>
                  <th style={S.th}>Mode / Base Qty</th>
                  <th style={S.th}>Ingredients</th>
                  <th style={{ ...S.th, textAlign: 'right' }}>Selling Price</th>
                  <th style={{ ...S.th, textAlign: 'right' }}>Cost / Unit</th>
                  <th style={{ ...S.th, textAlign: 'right' }}>Gross Margin</th>
                  <th style={{ ...S.th, textAlign: 'right' }}>Actions</th>
                </tr>
              </thead>
              <tbody>
                {filteredCatalog.length === 0 ? (
                  <tr><td colSpan={8} style={{ ...S.td, textAlign: 'center', color: '#94a3b8', padding: '2rem' }}>No menu dishes found.</td></tr>
                ) : filteredCatalog.map((d) => {
                  const displayItems = d.mapped ? d.items : [];
                  const displayCost = d.mapped ? Number(d.costPerServing || 0) : 0;
                  const displayProfit = d.mapped ? Number(d.grossProfit || 0) : 0;
                  const displayMarginPct = d.mapped ? Number(d.grossMarginPercent || 0) : 0;
                  const displayFoodCostPct = d.mapped ? Number(d.foodCostPercent || 0) : 0;
                  const displayYieldQty = d.mapped ? d.yieldQuantity : 1;
                  const displayYieldUnit = d.mapped ? d.yieldUnit || 'servings' : 'servings';
                  const appStatus = d.approvalStatus || (d.mapped ? 'APPROVED_OPERATIONAL' : 'MISSING');
                  const isApproved = d.mapped && appStatus === 'APPROVED_OPERATIONAL';
                  const isReviewed = d.mapped && appStatus === 'REVIEWED_PENDING_APPROVAL';
                  const missingMat = d.mapped ? Boolean(d.hasMissingMaterial) : false;

                  return (
                    <tr key={d.dishId}>
                      <td style={S.td}>
                        <div style={{ display: 'flex', alignItems: 'center', gap: '0.65rem' }}>
                          <DishImage dish={d} alt={d.dishName} size="thumb" />
                          <div>
                            <div style={{ fontWeight: 700, color: '#0f172a' }}>{d.dishName}</div>
                            <div style={{ display: 'flex', gap: '0.35rem', flexWrap: 'wrap', marginTop: '0.2rem' }}>
                              <span style={{
                                display: 'inline-block', padding: '0.12rem 0.5rem', borderRadius: '999px', fontSize: '0.69rem', fontWeight: 700,
                                backgroundColor: isApproved ? '#dcfce7' : isReviewed ? '#dbeafe' : (d.mapped ? '#fef3c7' : '#f1f5f9'),
                                color: isApproved ? '#15803d' : isReviewed ? '#1d4ed8' : (d.mapped ? '#b45309' : '#64748b'),
                              }}>
                                {d.mapped ? `${formatApprovalStatus(appStatus)} • v${d.currentVersion || 1}` : 'Recipe Missing'}
                              </span>
                            </div>
                          </div>
                        </div>
                      </td>
                      <td style={S.td}>{d.categoryName}</td>
                      <td style={S.td}>
                        <div style={{ fontWeight: 600, fontSize: '0.78rem' }}>
                          {d.consumptionMode === 'BATCH_PRODUCTION' ? 'Model A: Batch Prep' : 'Model B: Made-to-Order'}
                        </div>
                        <div style={{ fontSize: '0.72rem', color: '#64748b' }}>
                          Base: {displayYieldQty} {displayYieldUnit}
                          {d.mapped && d.consumptionMode === 'BATCH_PRODUCTION' ? ` • Ready Stock: ${Number(d.finishedDishStock || 0)}` : ''}
                        </div>
                      </td>
                      <td style={S.td}>
                        {displayItems.length > 0 ? (
                          <div>
                              <div style={{ fontWeight: 600, color: '#0f172a', fontSize: '0.8rem' }}>
                              {displayItems.length} ingredients
                              {missingMat && <span style={{ color: '#b45309', marginLeft: '0.35rem', fontSize: '0.72rem' }}>(Needs Mapping)</span>}
                            </div>
                            <div style={{ fontSize: '0.73rem', color: '#64748b' }}>
                              {displayItems.map((i) => `${i.materialName || i.ingredientName} (${i.quantity} ${i.unit}${!i.materialId ? '*' : ''})`).join(', ')}
                            </div>
                          </div>
                        ) : <span style={{ fontSize: '0.78rem', color: '#94a3b8' }}>No ingredients linked</span>}
                      </td>
                      <td style={{ ...S.td, textAlign: 'right', fontWeight: 600 }}>₹{Number(d.sellingPrice).toFixed(2)}</td>
                      <td style={{ ...S.td, textAlign: 'right', fontWeight: 600 }}>
                        <div>₹{displayCost.toFixed(2)}</div>
                        {!isApproved && <div style={{ fontSize: '0.68rem', color: '#b45309' }}>Est. Cost</div>}
                      </td>
                      <td style={{ ...S.td, textAlign: 'right', fontWeight: 700, color: displayProfit >= 0 ? '#059669' : '#dc2626' }}>
                        <div>₹{displayProfit.toFixed(2)} ({displayMarginPct.toFixed(1)}%)</div>
                        <div style={{ fontSize: '0.69rem', fontWeight: 500, color: '#64748b' }}>Food Cost: {displayFoodCostPct.toFixed(1)}%</div>
                      </td>
                      <td style={{ ...S.td, textAlign: 'right', whiteSpace: 'nowrap' }}>
                        <div style={{ display: 'inline-flex', gap: '0.35rem', alignItems: 'center' }}>
                          {d.mapped && d.recipeId && (
                            <button style={S.smallBtn('#ffffff', '#475569')} onClick={() => openVersions(d.recipeId!, d.dishName)} title="Version History">
                              <Icons.History size={13} /> v{d.currentVersion || 1}
                            </button>
                          )}
                          {d.mapped && d.recipeId && appStatus === 'ESTIMATED_NEEDS_CONFIRMATION' && canManageRecipes && !missingMat && (
                            <button style={S.smallBtn('#eff6ff', '#1d4ed8', '1px solid #bfdbfe')} onClick={() => handleConfirmRecipe(d.recipeId!)}>
                              Confirm
                            </button>
                          )}
                          {d.mapped && d.recipeId && appStatus !== 'APPROVED_OPERATIONAL' && canApproveRecipes && !missingMat && (
                            <button style={S.smallBtn('#ecfdf5', '#047857', '1px solid #a7f3d0')} onClick={() => handleApproveRecipe(d.recipeId!)}>
                              Approve
                            </button>
                          )}
                          {canManageRecipes && (
                            <button
                              style={S.smallBtn('#ffffff', '#334155', '1px solid #cbd5e1')}
                              onClick={() => setPhotoModalDish({ id: d.dishId, name: d.dishName, categoryName: d.categoryName })}
                              title="Manage Dish Photo"
                            >
                              <Icons.Camera size={13} />
                            </button>
                          )}
                          {canManageRecipes && (
                            <button
                              style={isApproved ? S.smallBtn('#ffffff', '#0284c7', '1px solid #bae6fd') : S.smallBtn('#f97316', '#ffffff', '1px solid #f97316')}
                              onClick={() => openRecipeEditor(d)}
                            >
                              {d.mapped ? <><Icons.Pencil size={13} /> Edit</> : <><Icons.Sliders size={13} /> Review Estimate</>}
                            </button>
                          )}
                        </div>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {activeTab === 'PRODUCTION' && (
        <div style={{ display: 'flex', flexDirection: 'column', gap: '1rem' }}>
          <div style={{ ...S.card, overflow: 'hidden' }}>
            <div style={{ padding: '0.9rem 1rem', borderBottom: '1px solid #e2e8f0', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
              <span style={{ fontWeight: 700 }}>Active Production Queue (Draft / Planned / In Progress)</span>
              {canManageProduction && <button onClick={() => setShowProdModal(true)} style={S.btn('#0284c7')}>+ New Batch</button>}
            </div>
            <div style={{ overflowX: 'auto' }}>
              <table style={{ width: '100%', borderCollapse: 'collapse' }}>
                <thead>
                  <tr>
                    <th style={S.th}>Batch #</th><th style={S.th}>Dish</th><th style={{ ...S.th, textAlign: 'right' }}>Planned Qty</th>
                    <th style={{ ...S.th, textAlign: 'right' }}>Est. Cost</th><th style={S.th}>Status</th><th style={{ ...S.th, textAlign: 'right' }}>Actions</th>
                  </tr>
                </thead>
                <tbody>
                  {activeBatches.length === 0 ? (
                    <tr><td colSpan={6} style={{ ...S.td, textAlign: 'center', color: '#94a3b8', padding: '2rem' }}>No active/planned batches. Click "+ New Batch" to plan or confirm cooking.</td></tr>
                  ) : activeBatches.map((b) => (
                    <tr key={b.id}>
                      <td style={{ ...S.td, fontWeight: 600 }}>{b.batchNumber}</td>
                      <td style={S.td}>
                        <div style={{ display: 'flex', alignItems: 'center', gap: '0.55rem' }}>
                          <DishImage dish={b} alt={b.dishName} size="thumb" />
                          <span>{b.dishName}</span>
                        </div>
                      </td>
                      <td style={{ ...S.td, textAlign: 'right' }}>{b.plannedQty} {b.yieldUnit || ''}</td>
                      <td style={{ ...S.td, textAlign: 'right' }}>₹{Number(b.expectedTotalCost || b.totalMaterialCost).toFixed(2)}</td>
                      <td style={S.td}>
                        <span style={{ padding: '0.2rem 0.6rem', borderRadius: '999px', fontSize: '0.75rem', fontWeight: 600, backgroundColor: b.status === 'IN_PROGRESS' ? '#fef3c7' : '#e0f2fe', color: b.status === 'IN_PROGRESS' ? '#b45309' : '#0369a1' }}>
                          {b.status}
                        </span>
                      </td>
                      <td style={{ ...S.td, textAlign: 'right', whiteSpace: 'nowrap' }}>
                        {canManageProduction && (
                          <>
                            {(b.status === 'DRAFT' || b.status === 'PLANNED') && (
                              <button onClick={() => handleStartBatch(b.id)} style={{ ...S.smallBtn('#fef3c7', '#b45309', '1px solid #fde68a'), marginRight: '0.4rem' }}>
                                Start Cooking
                              </button>
                            )}
                            <button onClick={() => openConfirmActualModal(b)} style={{ ...S.smallBtn('#059669', 'white', 'none'), marginRight: '0.4rem' }}>
                              Confirm & Actuals
                            </button>
                            <button onClick={() => handleCancelBatch(b.id)} style={S.smallBtn('#fef2f2', '#dc2626', '1px solid #fecaca')}>
                              Cancel
                            </button>
                          </>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </div>

          {dishStocks.length > 0 && (
            <div style={{ ...S.card, overflow: 'hidden' }}>
              <div style={{ padding: '0.9rem 1rem', borderBottom: '1px solid #e2e8f0', fontWeight: 700 }}>
                Finished Dish Stock (Batch Production — Model A)
              </div>
              <table style={{ width: '100%', borderCollapse: 'collapse' }}>
                <thead>
                  <tr><th style={S.th}>Dish</th><th style={S.th}>Branch</th><th style={{ ...S.th, textAlign: 'right' }}>Ready Quantity</th></tr>
                </thead>
                <tbody>
                  {dishStocks.map((ds) => (
                    <tr key={ds.id}>
                      <td style={{ ...S.td, fontWeight: 600 }}>{ds.dishName}</td>
                      <td style={S.td}>{ds.branchName}</td>
                      <td style={{ ...S.td, textAlign: 'right', fontWeight: 700, color: '#059669' }}>{ds.quantity} {ds.unit}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      )}

      {activeTab === 'HISTORY' && (
        <div style={{ ...S.card, overflow: 'hidden' }}>
          <div style={{ overflowX: 'auto' }}>
            <table style={{ width: '100%', borderCollapse: 'collapse' }}>
              <thead>
                <tr>
                  <th style={S.th}>Batch #</th><th style={S.th}>Dish / Chef</th>
                  <th style={{ ...S.th, textAlign: 'right' }}>Planned / Produced</th>
                  <th style={{ ...S.th, textAlign: 'right' }}>Expected Cost</th>
                  <th style={{ ...S.th, textAlign: 'right' }}>Actual Cost</th>
                  <th style={{ ...S.th, textAlign: 'right' }}>Variance</th>
                  <th style={S.th}>Status</th><th style={{ ...S.th, textAlign: 'right' }}>Action</th>
                </tr>
              </thead>
              <tbody>
                {historicalBatches.length === 0 ? (
                  <tr><td colSpan={8} style={{ ...S.td, textAlign: 'center', color: '#94a3b8', padding: '2rem' }}>No completed or cancelled batches yet.</td></tr>
                ) : historicalBatches.map((b) => (
                  <tr key={b.id}>
                    <td style={{ ...S.td, fontWeight: 600 }}>
                      <div>{b.batchNumber}</div>
                      <div style={{ fontSize: '0.72rem', color: '#94a3b8' }}>{(b.createdAt || '').slice(0, 16).replace('T', ' ')}</div>
                    </td>
                    <td style={S.td}>
                      <div style={{ display: 'flex', alignItems: 'center', gap: '0.55rem' }}>
                        <DishImage dish={b} alt={b.dishName} size="thumb" />
                        <div>
                          <div style={{ fontWeight: 600 }}>{b.dishName}</div>
                          <div style={{ fontSize: '0.72rem', color: '#64748b' }}>By: {b.confirmedBy || b.createdBy || '-'} • {b.branchName || 'All'}</div>
                        </div>
                      </div>
                    </td>
                    <td style={{ ...S.td, textAlign: 'right' }}>{b.plannedQty} / <strong>{b.producedQty}</strong> {b.yieldUnit || ''}</td>
                    <td style={{ ...S.td, textAlign: 'right' }}>₹{Number(b.expectedTotalCost || b.totalMaterialCost).toFixed(2)}</td>
                    <td style={{ ...S.td, textAlign: 'right', fontWeight: 700 }}>₹{Number(b.actualTotalCost || b.totalMaterialCost).toFixed(2)}</td>
                    <td style={{ ...S.td, textAlign: 'right', fontWeight: 700, color: Number(b.totalVarianceCost || 0) > 0 ? '#dc2626' : '#059669' }}>
                      {Number(b.totalVarianceCost || 0) > 0 ? `+₹${Number(b.totalVarianceCost).toFixed(2)}` : `₹${Number(b.totalVarianceCost || 0).toFixed(2)}`}
                    </td>
                    <td style={S.td}>
                      <span style={{ padding: '0.2rem 0.6rem', borderRadius: '999px', fontSize: '0.75rem', fontWeight: 600, backgroundColor: b.status === 'COMPLETED' ? '#d1fae5' : '#f1f5f9', color: b.status === 'COMPLETED' ? '#047857' : '#475569' }}>
                        {b.status}
                      </span>
                    </td>
                    <td style={{ ...S.td, textAlign: 'right', whiteSpace: 'nowrap' }}>
                      {b.status === 'COMPLETED' && canManageProduction && (
                        <>
                          <button onClick={() => openConfirmActualModal(b)} style={{ ...S.smallBtn('#eff6ff', '#0284c7', '1px solid #bae6fd'), marginRight: '0.4rem' }}>
                            Actual Usage
                          </button>
                          <button onClick={() => handleCancelBatch(b.id)} style={{ background: 'none', border: 'none', color: '#dc2626', fontWeight: 600, fontSize: '0.78rem', cursor: 'pointer' }}>
                            Cancel & Restore
                          </button>
                        </>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {(activeTab === 'COGS' || activeTab === 'BCG') && (
        <div style={{ ...S.card, overflow: 'hidden' }}>
          <div style={{ overflowX: 'auto' }}>
            <table style={{ width: '100%', borderCollapse: 'collapse' }}>
              <thead>
                <tr>
                  <th style={S.th}>Dish</th>
                  <th style={S.th}>Ingredients</th>
                  <th style={{ ...S.th, textAlign: 'right' }}>Selling Price</th>
                  <th style={{ ...S.th, textAlign: 'right' }}>Cost / Unit</th>
                  <th style={{ ...S.th, textAlign: 'right' }}>Gross Margin</th>
                  {activeTab === 'BCG' && <th style={S.th}>Margin Tier</th>}
                </tr>
              </thead>
              <tbody>
                {activeRecipes.length === 0 ? (
                  <tr><td colSpan={6} style={{ ...S.td, textAlign: 'center', color: '#94a3b8', padding: '2rem' }}>No saved recipes configured yet.</td></tr>
                ) : activeRecipes.map((r) => (
                  <tr key={r.id}>
                    <td style={{ ...S.td, fontWeight: 600, color: '#0f172a' }}>
                      <div style={{ display: 'flex', alignItems: 'center', gap: '0.55rem' }}>
                        <DishImage dish={r} alt={r.dishName} size="thumb" />
                        <div>
                          <div>{r.dishName}</div>
                          {r.recipeStatus !== 'APPROVED_OPERATIONAL' && (
                            <span style={{ display: 'inline-block', marginTop: '0.15rem', padding: '0.1rem 0.45rem', borderRadius: '999px', fontSize: '0.67rem', fontWeight: 700, backgroundColor: '#ffedd5', color: '#c2410c' }}>
                              {formatApprovalStatus(r.recipeStatus)}
                            </span>
                          )}
                        </div>
                      </div>
                    </td>
                    <td style={S.td}>{r.items.map((i) => `${i.materialName || i.ingredientName} (${i.quantity} ${i.unit})`).join(', ')}</td>
                    <td style={{ ...S.td, textAlign: 'right' }}>₹{Number(r.sellingPrice).toFixed(2)}</td>
                    <td style={{ ...S.td, textAlign: 'right' }}>₹{Number(r.costPerServing).toFixed(2)}</td>
                    <td style={{ ...S.td, textAlign: 'right', fontWeight: 700, color: Number(r.grossMargin) >= 0 ? '#059669' : '#dc2626' }}>
                      ₹{Number(r.grossMargin).toFixed(2)} ({Number(r.grossMarginPercent).toFixed(1)}%)
                    </td>
                    {activeTab === 'BCG' && (
                      <td style={S.td}>
                        <span style={{ padding: '0.2rem 0.6rem', borderRadius: '999px', fontSize: '0.75rem', fontWeight: 600, backgroundColor: Number(r.grossMarginPercent) >= 60 ? '#d1fae5' : '#fef3c7', color: Number(r.grossMarginPercent) >= 60 ? '#047857' : '#b45309' }}>
                          {Number(r.grossMarginPercent) >= 60 ? 'Star / High Margin' : 'Standard'}
                        </span>
                      </td>
                    )}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {/* Recipe Editor & Read-Only Production Scaling Modal */}
      {showRecipeModal && (
        <div style={S.modalOverlay} onClick={() => setShowRecipeModal(false)}>
          <form onSubmit={handleSaveRecipe} onClick={(e) => e.stopPropagation()} style={{ ...S.card, maxWidth: '1000px', width: '100%', padding: '1.35rem', maxHeight: '92vh', overflowY: 'auto', display: 'flex', flexDirection: 'column', gap: '0.9rem' }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', borderBottom: '1px solid #e2e8f0', paddingBottom: '0.7rem' }}>
              <div style={{ display: 'flex', alignItems: 'center', gap: '0.75rem' }}>
                {selectedDish && <DishImage dish={selectedDish} alt={selectedDish.dishName} size="sm" />}
                <div>
                  <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem', flexWrap: 'wrap' }}>
                    <h2 style={{ margin: 0, fontSize: '1.1rem', fontWeight: 800 }}>
                      {selectedDish?.mapped ? `Edit Recipe: ${selectedDish.dishName}` : selectedDish ? `Map Recipe: ${selectedDish.dishName}` : 'Map Dish Recipe'}
                    </h2>
                    <span style={{
                      padding: '0.15rem 0.55rem', borderRadius: '999px', fontSize: '0.7rem', fontWeight: 700,
                      backgroundColor: recipeForm.recipeStatus === 'APPROVED_OPERATIONAL' ? '#dcfce7' : '#fef3c7',
                      color: recipeForm.recipeStatus === 'APPROVED_OPERATIONAL' ? '#15803d' : '#b45309',
                    }}>
                      {formatApprovalStatus(recipeForm.recipeStatus)}
                    </span>
                  </div>
                  <div style={{ fontSize: '0.76rem', color: '#64748b', marginTop: '0.2rem' }}>
                    Review ingredients, raw material mappings, and production scaling. Draft recipes never deduct stock or create production batches.
                  </div>
                </div>
              </div>
              <button type="button" style={S.smallBtn('#ffffff')} onClick={() => setShowRecipeModal(false)}><Icons.X size={15} /></button>
            </div>

            <div style={{ display: 'grid', gridTemplateColumns: '2fr 1fr 1fr 1.3fr', gap: '0.65rem' }}>
              <div>
                <label style={S.label}>Menu Dish *</label>
                <select required value={recipeForm.dishId} onChange={(e) => {
                  const entry = catalog.find((d) => String(d.dishId) === e.target.value);
                  if (entry) openRecipeEditor(entry);
                  else setRecipeForm({ ...recipeForm, dishId: e.target.value });
                }} style={S.input}>
                  <option value="">Select menu dish...</option>
                  {catalog.map((d) => <option key={d.dishId} value={d.dishId}>{d.dishName} ({d.categoryName}) [{formatApprovalStatus(d.approvalStatus)}]</option>)}
                </select>
              </div>
              <div>
                <label style={S.label}>Standard Qty *</label>
                <input required type="number" step="0.01" min="0.01" value={recipeForm.yieldQuantity} onChange={(e) => setRecipeForm({ ...recipeForm, yieldQuantity: e.target.value })} style={S.input} />
              </div>
              <div>
                <label style={S.label}>Yield Unit *</label>
                <select value={recipeForm.yieldUnit} onChange={(e) => setRecipeForm({ ...recipeForm, yieldUnit: e.target.value })} style={S.input}>
                  {YIELD_UNITS.map((u) => <option key={u} value={u}>{u}</option>)}
                </select>
              </div>
              <div>
                <label style={S.label}>POS Consumption Model</label>
                <select value={recipeForm.consumptionMode} onChange={(e) => setRecipeForm({ ...recipeForm, consumptionMode: e.target.value as any })} style={S.input}>
                  <option value="MADE_TO_ORDER">Model B: Made-to-Order</option>
                  <option value="BATCH_PRODUCTION">Model A: Batch Prep</option>
                </select>
              </div>
            </div>

            {/* Read-only Production Quantity Scaling Preview */}
            <div style={{ padding: '0.65rem 0.85rem', borderRadius: '10px', backgroundColor: '#f0f9ff', border: '1px solid #bae6fd', display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: '0.6rem' }}>
              <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem', flexWrap: 'wrap' }}>
                <span style={{ fontSize: '0.78rem', fontWeight: 700, color: '#0369a1' }}>Production Scaling Preview (Read-only):</span>
                {['1', '5', '10', '20'].map((q) => (
                  <button
                    key={q}
                    type="button"
                    onClick={() => setCalcTargetQty(q)}
                    style={S.smallBtn(calcTargetQty === q ? '#0284c7' : '#ffffff', calcTargetQty === q ? '#ffffff' : '#0369a1', '1px solid #7dd3fc')}
                  >
                    {q} {recipeForm.yieldUnit}
                  </button>
                ))}
                <input
                  type="number"
                  step="0.5"
                  min="0.1"
                  value={calcTargetQty}
                  onChange={(e) => setCalcTargetQty(e.target.value)}
                  style={{ ...S.input, width: '80px', padding: '0.28rem 0.5rem' }}
                  aria-label="Custom scaling quantity"
                />
              </div>
              <div style={{ fontSize: '0.8rem', fontWeight: 700, color: '#0c4a6e' }}>
                Est. Cost for {calcTargetQty || 1} {recipeForm.yieldUnit}: ₹{liveCosting.scaledBatchCost.toFixed(2)}
              </div>
            </div>

            {liveCosting.hasMissingMaterial && (
              <div style={{ padding: '0.6rem 0.85rem', borderRadius: '8px', backgroundColor: '#fffbeb', border: '1px solid #fde68a', color: '#92400e', fontSize: '0.78rem' }}>
                <b>Missing Raw Material Mapping:</b> Link all ingredients to existing raw materials in inventory to approve this operational recipe.
              </div>
            )}

            <div>
              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '0.45rem' }}>
                <span style={{ fontSize: '0.8rem', fontWeight: 700, color: '#0f172a' }}>Ingredients ({recipeForm.items.length})</span>
                <button type="button" onClick={() => setRecipeForm({ ...recipeForm, items: [...recipeForm.items, emptyRow()] })} style={S.smallBtn('#eff6ff', '#0284c7', '1px solid #bae6fd')}>
                  <Icons.Plus size={13} /> Add Ingredient
                </button>
              </div>
              <div style={{ display: 'grid', gap: '0.55rem' }}>
                {recipeForm.items.map((item, idx) => {
                  const selectedMat = materials.find((m) => String(m.id) === item.materialId);
                  const matActualCost = effectiveMatCost(selectedMat);
                  const usingDemoPrice = !selectedMat || matActualCost <= 0;
                  const rowSummary = liveCosting.rowCosts[idx] || { cost: 0, scaledQty: 0, scaledCost: 0 };
                  return (
                    <div key={idx} style={{ padding: '0.65rem', borderRadius: '10px', border: !item.materialId ? '1px solid #fed7aa' : '1px solid #e2e8f0', backgroundColor: !item.materialId ? '#fff7ed' : '#f8fafc', display: 'grid', gap: '0.45rem' }}>
                      <div style={{ display: 'grid', gridTemplateColumns: '1.8fr 1.2fr 0.85fr 0.75fr 0.75fr 0.9fr auto', gap: '0.45rem', alignItems: 'end' }}>
                        <div>
                          <label style={S.label}>Raw Material {!item.materialId && <span style={{ color: '#c2410c' }}>(Needs Mapping)</span>}</label>
                          <select value={item.materialId} onChange={(e) => {
                            const mat = materials.find((m) => String(m.id) === e.target.value);
                            const next = [...recipeForm.items];
                            const mCost = effectiveMatCost(mat);
                            next[idx] = {
                              ...next[idx],
                              materialId: e.target.value,
                              ingredientName: mat ? mat.name : next[idx].ingredientName,
                              unit: mat?.consumptionUnit || next[idx].unit,
                              priceSource: mat && mCost > 0 ? 'ACTUAL_COST' : 'ILLUSTRATIVE_DEMO',
                            };
                            setRecipeForm({ ...recipeForm, items: next });
                          }} style={S.input}>
                            <option value="">— Select Raw Material —</option>
                            {materials.map((m) => <option key={m.id} value={m.id}>{m.name} ({m.consumptionUnit})</option>)}
                          </select>
                        </div>
                        <div>
                          <label style={S.label}>Ingredient Label</label>
                          <input
                            value={item.ingredientName}
                            placeholder="e.g. Basmati Rice"
                            onChange={(e) => {
                              const next = [...recipeForm.items];
                              next[idx] = { ...next[idx], ingredientName: e.target.value };
                              setRecipeForm({ ...recipeForm, items: next });
                            }}
                            style={S.input}
                          />
                        </div>
                        <div>
                          <label style={S.label}>Qty *</label>
                          <input required type="number" step="0.0001" min="0.0001" value={item.quantity} onChange={(e) => {
                            const next = [...recipeForm.items];
                            const q = e.target.value;
                            const y = Math.max(0.0001, Number(recipeForm.yieldQuantity || 1));
                            next[idx] = { ...next[idx], quantity: q, quantityPerServing: q ? (Number(q) / y).toFixed(4) : '' };
                            setRecipeForm({ ...recipeForm, items: next });
                          }} style={S.input} />
                        </div>
                        <div>
                          <label style={S.label}>Unit</label>
                          <select value={item.unit} onChange={(e) => {
                            const next = [...recipeForm.items];
                            next[idx] = { ...next[idx], unit: e.target.value };
                            setRecipeForm({ ...recipeForm, items: next });
                          }} style={S.input}>
                            {UNIT_OPTIONS.map((u) => <option key={u} value={u}>{u}</option>)}
                          </select>
                        </div>
                        <div>
                          <label style={S.label}>Loss %</label>
                          <input type="number" step="0.1" min="0" max="99" value={item.prepLossPercent} onChange={(e) => {
                            const next = [...recipeForm.items];
                            next[idx] = { ...next[idx], prepLossPercent: e.target.value };
                            setRecipeForm({ ...recipeForm, items: next });
                          }} style={S.input} />
                        </div>
                        <div>
                          <label style={S.label}>Unit Cost (₹)</label>
                          <input
                            type="text"
                            disabled
                            value={usingDemoPrice ? 'Cost Not Set' : `₹${matActualCost.toFixed(2)}`}
                            style={{ ...S.input, backgroundColor: '#f1f5f9', color: usingDemoPrice ? '#b45309' : '#059669', fontWeight: 600 }}
                          />
                        </div>
                        <button type="button" onClick={() => setRecipeForm({ ...recipeForm, items: recipeForm.items.filter((_, i) => i !== idx) })} style={S.smallBtn('#fef2f2', '#dc2626', '1px solid #fecaca')}>
                          <Icons.Trash2 size={14} />
                        </button>
                      </div>
                      <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: '0.73rem', color: '#475569' }}>
                        <span>
                          Scaled for {calcTargetQty || 1} {recipeForm.yieldUnit}: <b>{rowSummary.scaledQty.toFixed(3)} {item.unit}</b>
                          {item.preparationNotes ? ` • ${item.preparationNotes}` : ''}
                        </span>
                        <span>
                          Line Cost: <b>₹{rowSummary.cost.toFixed(2)}</b> ({usingDemoPrice ? 'Missing Material Cost' : 'Inventory Avg/Purchase Cost'})
                        </span>
                      </div>
                    </div>
                  );
                })}
              </div>
            </div>

            <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '0.65rem' }}>
              <div>
                <label style={S.label}>Recipe Notes</label>
                <input style={S.input} value={recipeForm.notes} onChange={(e) => setRecipeForm({ ...recipeForm, notes: e.target.value })} placeholder="Kitchen SOP..." />
              </div>
              <div>
                <label style={S.label}>Version Change Summary</label>
                <input style={S.input} value={recipeForm.changeSummary} onChange={(e) => setRecipeForm({ ...recipeForm, changeSummary: e.target.value })} placeholder="Reason for recipe update..." />
              </div>
            </div>

            <div style={{ display: 'grid', gridTemplateColumns: 'repeat(6, 1fr)', gap: '0.6rem', backgroundColor: '#f8fafc', padding: '0.85rem', borderRadius: '10px', border: '1px solid #e2e8f0' }}>
              <div><div style={S.label}>Total Recipe Cost</div><b>₹{liveCosting.totalCost.toFixed(2)}</b></div>
              <div><div style={S.label}>Cost / {recipeForm.yieldUnit}</div><b>₹{liveCosting.costPerServing.toFixed(2)}</b></div>
              <div><div style={S.label}>Food Cost %</div><b>{liveCosting.foodCostPercent.toFixed(1)}%</b></div>
              <div><div style={S.label}>Selling Price</div><b>₹{liveCosting.sellingPrice.toFixed(2)}</b></div>
              <div><div style={S.label}>Gross Profit</div><b style={{ color: liveCosting.grossProfit >= 0 ? '#059669' : '#dc2626' }}>₹{liveCosting.grossProfit.toFixed(2)}</b></div>
              <div><div style={S.label}>Gross Margin %</div><b style={{ color: '#0284c7' }}>{liveCosting.grossMarginPercent.toFixed(1)}%</b></div>
            </div>

            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: '0.6rem' }}>
              <div style={{ fontSize: '0.73rem', color: '#64748b' }}>
                {liveCosting.hasDemoPrice ? 'Update raw material prices in Raw Materials to calculate missing costs.' : 'Priced 100% from real inventory costs.'}
              </div>
              <div style={{ display: 'flex', gap: '0.55rem', flexWrap: 'wrap' }}>
                <button type="button" onClick={() => setShowRecipeModal(false)} style={S.btn('white', '#475569', '1px solid #cbd5e1')}>Cancel</button>
                <button type="button" disabled={saving} onClick={() => submitRecipeWithMode('DEMO_DRAFT')} style={S.btn('#fef3c7', '#b45309', '1px solid #fde68a')}>
                  {saving ? 'Saving...' : 'Save Draft'}
                </button>
                <button type="button" disabled={saving || liveCosting.hasMissingMaterial} onClick={() => submitRecipeWithMode('CONFIRM_REVIEW')} style={S.btn('#0284c7')}>
                  {saving ? 'Saving...' : 'Confirm Review'}
                </button>
                {canApproveRecipes && (
                  <button type="button" disabled={saving || liveCosting.hasMissingMaterial} onClick={() => submitRecipeWithMode('APPROVE')} style={S.btn('#059669')}>
                    <Icons.CheckCircle2 size={15} /> Approve Operational
                  </button>
                )}
              </div>
            </div>
          </form>
        </div>
      )}

      {/* New Production Batch Modal with Real-time Scaling & Stock Check */}
      {showProdModal && (
        <div style={S.modalOverlay} onClick={() => setShowProdModal(false)}>
          <form onSubmit={handleCreateBatch} onClick={(e) => e.stopPropagation()} style={{ ...S.card, maxWidth: '640px', width: '100%', padding: '1.5rem', maxHeight: '90vh', overflowY: 'auto', display: 'flex', flexDirection: 'column', gap: '0.8rem' }}>
            <h2 style={{ margin: 0, fontSize: '1.1rem', fontWeight: 700 }}>New Production Batch</h2>
            {operationalRecipes.length < activeRecipes.length && (
              <div style={{ padding: '0.55rem 0.8rem', borderRadius: '8px', backgroundColor: '#fffbeb', border: '1px solid #fde68a', color: '#92400e', fontSize: '0.78rem' }}>
                Only <b>Approved — Operational</b> recipes can deduct stock during production. Unapproved draft recipes are excluded.
              </div>
            )}
            <div style={{ display: 'grid', gridTemplateColumns: '2fr 1fr', gap: '0.65rem' }}>
              <div>
                <label style={S.label}>Dish / Recipe *</label>
                <select required value={prodForm.recipeId} onChange={(e) => setProdForm({ ...prodForm, recipeId: e.target.value })} style={S.input}>
                  <option value="">Select approved recipe</option>
                  {operationalRecipes.map((r) => <option key={r.id} value={r.id}>{r.dishName} (base: {r.yieldQuantity} {r.yieldUnit || 'servings'})</option>)}
                </select>
              </div>
              <div>
                <label style={S.label}>Production Quantity *</label>
                <input required type="number" step="0.01" min="0.01" value={prodForm.plannedQty} onChange={(e) => setProdForm({ ...prodForm, plannedQty: e.target.value })} style={S.input} />
              </div>
            </div>
            <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '0.65rem' }}>
              <div>
                <label style={S.label}>Stage</label>
                <select value={prodForm.status} onChange={(e) => setProdForm({ ...prodForm, status: e.target.value })} style={S.input}>
                  <option value="PLANNED">Planned (reserve & check stock)</option>
                  <option value="IN_PROGRESS">In Progress</option>
                  <option value="COMPLETED">Completed (deduct stock now)</option>
                </select>
              </div>
              <div>
                <label style={S.label}>Deduction Storage Location</label>
                <select value={prodForm.locationId} onChange={(e) => setProdForm({ ...prodForm, locationId: e.target.value })} style={S.input}>
                  <option value="">Use Material Default Location</option>
                  {locations.map((l) => <option key={l.id} value={l.id}>{l.name}</option>)}
                </select>
              </div>
            </div>

            {scaledPreview && (
              <div style={{ border: '1px solid #e2e8f0', borderRadius: '10px', padding: '0.85rem', backgroundColor: '#f8fafc' }}>
                <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '0.5rem' }}>
                  <strong style={{ fontSize: '0.84rem' }}>Auto-Scaled Ingredient Requirements ({scaledPreview.targetQuantity} {scaledPreview.yieldUnit})</strong>
                  <span style={{ fontSize: '0.78rem', fontWeight: 700, color: scaledPreview.allIngredientsSufficient ? '#059669' : '#dc2626' }}>
                    Est. ₹{Number(scaledPreview.estimatedTotalCost).toFixed(2)} • {scaledPreview.allIngredientsSufficient ? 'Stock Sufficient' : 'Low Stock Warning!'}
                  </span>
                </div>
                {scaledPreview.warnings?.length > 0 && (
                  <div style={{ backgroundColor: '#fef2f2', border: '1px solid #fecaca', borderRadius: '6px', padding: '0.5rem', fontSize: '0.76rem', color: '#b91c1c', marginBottom: '0.5rem' }}>
                    {scaledPreview.warnings.map((w: string, i: number) => <div key={i}>{w}</div>)}
                  </div>
                )}
                <div style={{ display: 'grid', gap: '0.3rem', fontSize: '0.8rem' }}>
                  {scaledPreview.items.map((it: any) => (
                    <div key={it.materialId} style={{ display: 'flex', justifyContent: 'space-between' }}>
                      <span>{it.materialName}</span>
                      <span style={{ color: it.sufficient ? '#0f172a' : '#dc2626', fontWeight: 600 }}>
                        Req: {it.requiredConsumptionQty} {it.consumptionUnit} (Avail: {it.availableStock})
                      </span>
                    </div>
                  ))}
                </div>
              </div>
            )}

            <input placeholder="Batch notes (optional)" value={prodForm.notes} onChange={(e) => setProdForm({ ...prodForm, notes: e.target.value })} style={S.input} />
            <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '0.6rem' }}>
              <button type="button" onClick={() => setShowProdModal(false)} style={S.btn('white', '#475569', '1px solid #cbd5e1')}>Cancel</button>
              <button type="submit" style={S.btn('#0284c7')}>Submit Batch</button>
            </div>
          </form>
        </div>
      )}

      {/* Confirm & Actual Ingredient Usage Modal */}
      {confirmBatchModal && (
        <div style={S.modalOverlay} onClick={() => setConfirmBatchModal(null)}>
          <form onSubmit={handleSubmitConfirmOrActuals} onClick={(e) => e.stopPropagation()} style={{ ...S.card, maxWidth: '760px', width: '100%', padding: '1.5rem', maxHeight: '90vh', overflowY: 'auto', display: 'flex', flexDirection: 'column', gap: '0.85rem' }}>
            <h2 style={{ margin: 0, fontSize: '1.1rem', fontWeight: 700 }}>
              {confirmBatchModal.status === 'COMPLETED' ? 'Record Actual Usage' : 'Confirm Production'} — {confirmBatchModal.batchNumber} ({confirmBatchModal.dishName})
            </h2>
            <div>
              <label style={S.label}>Actual Produced Quantity ({confirmBatchModal.yieldUnit || 'units'})</label>
              <input required type="number" step="0.01" min="0.01" value={actualProducedQty} onChange={(e) => setActualProducedQty(e.target.value)} style={{ ...S.input, maxWidth: '220px' }} />
            </div>
            <div style={{ fontSize: '0.78rem', color: '#64748b' }}>
              Expected values are pre-filled. Adjust only ingredients that differed and pick a quick waste reason if applicable.
            </div>
            <div style={{ display: 'grid', gap: '0.5rem' }}>
              {actualRows.map((row, idx) => {
                const actualNum = Number(row.actualQty || 0);
                const diff = actualNum - row.expectedQty;
                const pct = row.expectedQty > 0 ? (diff * 100) / row.expectedQty : 0;
                return (
                  <div key={row.materialId} style={{ display: 'grid', gridTemplateColumns: '1.6fr 0.9fr 1fr 1.2fr', gap: '0.5rem', alignItems: 'center', padding: '0.55rem', borderRadius: '8px', backgroundColor: '#f8fafc', border: '1px solid #e2e8f0' }}>
                    <div>
                      <div style={{ fontWeight: 600, fontSize: '0.84rem' }}>{row.materialName}</div>
                      <div style={{ fontSize: '0.72rem', color: '#64748b' }}>Expected: {row.expectedQty} {row.unit}</div>
                    </div>
                    <div>
                      <label style={S.label}>Actual ({row.unit})</label>
                      <input required type="number" step="0.0001" min="0.0001" value={row.actualQty} onChange={(e) => {
                        const next = [...actualRows];
                        next[idx] = { ...next[idx], actualQty: e.target.value };
                        setActualRows(next);
                      }} style={S.input} />
                    </div>
                    <div style={{ fontSize: '0.78rem', fontWeight: 700, color: Math.abs(pct) > 5 ? '#dc2626' : '#059669' }}>
                      {diff === 0 ? 'Matched' : `${diff > 0 ? '+' : ''}${diff.toFixed(3)} (${pct.toFixed(1)}%)`}
                    </div>
                    <select value={row.wasteReason} onChange={(e) => {
                      const next = [...actualRows];
                      next[idx] = { ...next[idx], wasteReason: e.target.value };
                      setActualRows(next);
                    }} style={S.input}>
                      {WASTE_REASONS.map((w) => <option key={w.value} value={w.value}>{w.label}</option>)}
                    </select>
                  </div>
                );
              })}
            </div>
            <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '0.6rem' }}>
              <button type="button" onClick={() => setConfirmBatchModal(null)} style={S.btn('white', '#475569', '1px solid #cbd5e1')}>Cancel</button>
              <button type="submit" style={S.btn('#059669')}>Save & Confirm</button>
            </div>
          </form>
        </div>
      )}

      {/* Recipe Version History Modal */}
      {versionsModal && (
        <div style={S.modalOverlay} onClick={() => setVersionsModal(null)}>
          <div onClick={(e) => e.stopPropagation()} style={{ ...S.card, maxWidth: '640px', width: '100%', padding: '1.5rem', maxHeight: '85vh', overflowY: 'auto' }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '1rem' }}>
              <h2 style={{ margin: 0, fontSize: '1.1rem', fontWeight: 700 }}>Recipe Version History — {versionsModal.dishName}</h2>
              <button onClick={() => setVersionsModal(null)} style={{ background: 'none', border: 'none', cursor: 'pointer' }}><Icons.X size={18} /></button>
            </div>
            {versionsModal.versions.length === 0 ? (
              <div style={{ color: '#94a3b8', fontSize: '0.85rem' }}>No version history recorded yet.</div>
            ) : versionsModal.versions.map((v) => (
              <div key={v.id} style={{ padding: '0.75rem', borderBottom: '1px solid #f1f5f9', fontSize: '0.84rem' }}>
                <div style={{ display: 'flex', justifyContent: 'space-between', fontWeight: 700 }}>
                  <span>v{v.versionNumber} • {v.consumptionMode} ({v.yieldQuantity} {v.yieldUnit})</span>
                  <span>Cost: ₹{Number(v.totalCost).toFixed(2)}</span>
                </div>
                <div style={{ fontSize: '0.76rem', color: '#64748b', marginTop: '0.2rem' }}>
                  {v.changeSummary} • By {v.editedBy} • {(v.createdAt || '').slice(0, 16).replace('T', ' ')}
                </div>
              </div>
            ))}
          </div>
        </div>
      )}

      {photoModalDish && (
        <DishPhotoManagerModal
          dishId={photoModalDish.id}
          dishName={photoModalDish.name}
          categoryName={photoModalDish.categoryName}
          canManage={canApproveRecipes}
          onClose={() => setPhotoModalDish(null)}
          onUpdated={loadData}
          onNotify={notify}
        />
      )}
    </div>
  );
}
