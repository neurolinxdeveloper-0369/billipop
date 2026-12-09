import React, { useState, useEffect, useMemo, useRef } from 'react';
import * as Icons from 'lucide-react';
import { apiFetch, fetchInventoryPermissions } from '../../api';
import DishImage from '../../components/restaurant/DishImage';
import { formatImageStatusMeta, validateUploadImageFile } from '../../utils/dishImage';

interface Category { id: number; name: string; }
interface Dish {
  id: number;
  name: string;
  price: number;
  isAvailable: boolean;
  category: Category | null;
  imageBase64?: string;
  imageUrl?: string | null;
  imageSource?: string | null;
  imageVerificationStatus?: string | null;
  imageAttribution?: string | null;
  isTodaysSpecial?: boolean;
}

interface DishCatalogItem {
  dishId: number;
  mapped: boolean;
  approvalStatus?: string;
  hasMissingMaterial?: boolean;
  yieldQuantity?: number;
  yieldUnit?: string;
  linkedIngredientsCount?: number;
  costPerServing?: number;
  items?: unknown[];
}

export default function RestaurantInventory() {
  const [categories, setCategories] = useState<Category[]>([]);
  const [dishes, setDishes] = useState<Dish[]>([]);
  const [catalog, setCatalog] = useState<DishCatalogItem[]>([]);
  const [activeTab, setActiveTab] = useState<'Dishes' | 'Categories'>('Dishes');
  const [isLoading, setIsLoading] = useState(true);
  const [searchQuery, setSearchQuery] = useState('');
  const [filterMode, setFilterMode] = useState<'ALL' | 'APPROVED' | 'MISSING' | 'LOW_MARGIN'>('ALL');

  // Forms
  const [showForm, setShowForm] = useState(false);
  const [newCategoryName, setNewCategoryName] = useState('');
  const [toastMessage, setToastMessage] = useState<{ message: string; type: 'success' | 'error' } | null>(null);

  // Dish Form State
  const [dishForm, setDishForm] = useState<{
    id: number;
    name: string;
    price: string;
    categoryId: string;
    imageBase64: string;
    confirmedImage: any | null;
    isTodaysSpecial: boolean;
  }>({ id: 0, name: '', price: '', categoryId: '', imageBase64: '', confirmedImage: null, isTodaysSpecial: false });
  const [isEditingDish, setIsEditingDish] = useState(false);
  const [formSuggestions, setFormSuggestions] = useState<any[]>([]);
  const [searchingFormImg, setSearchingFormImg] = useState(false);

  const didInitialImageSyncRef = useRef(false);
  const showToast = (message: string, type: 'success' | 'error' = 'success') => {
    setToastMessage({ message, type });
    setTimeout(() => setToastMessage(null), 3500);
  };

  const fetchData = () => {
    setIsLoading(true);
    Promise.all([
      apiFetch('https://api.rollintechno.in/api/pos/categories')
        .then(res => res.ok ? res.json() : [])
        .catch(() => []),
      apiFetch('https://api.rollintechno.in/api/pos/dishes')
        .then(res => res.ok ? res.json() : [])
        .catch(() => []),
      apiFetch('/api/inventory/recipes/dish-catalog')
        .then(res => res.ok ? res.json() : [])
        .catch(() => []),
      fetchInventoryPermissions().catch(() => ({ permissions: [] })),
    ]).then(async ([cats, items, catData, permInfo]) => {
      const itemList: Dish[] = Array.isArray(items) ? items : [];
      const permList: string[] = Array.isArray((permInfo as any)?.permissions) ? (permInfo as any).permissions : [];
      setCategories(Array.isArray(cats) ? cats : []);
      setDishes(itemList);
      setCatalog(Array.isArray(catData) ? catData : []);
      setIsLoading(false);

      const canAutoSync =
        permList.includes('MANAGE_DISH_IMAGES') ||
        (permList.length === 0 && typeof localStorage !== 'undefined' && /admin|owner|manager/i.test(localStorage.getItem('role') || ''));
      const needsAudit = itemList.some(d => !d.imageVerificationStatus || d.imageVerificationStatus === 'UNVERIFIED' || d.imageVerificationStatus === 'BROKEN_URL');
      if (!didInitialImageSyncRef.current && canAutoSync && needsAudit) {
        didInitialImageSyncRef.current = true;
        try {
          const syncRes = await apiFetch('/api/inventory/dish-images/sync-verified', { method: 'POST' });
          if (syncRes.ok) {
            const [refreshedDishes, refreshedCatalog] = await Promise.all([
              apiFetch('https://api.rollintechno.in/api/pos/dishes').then(r => r.ok ? r.json() : itemList).catch(() => itemList),
              apiFetch('/api/inventory/recipes/dish-catalog').then(r => r.ok ? r.json() : catData).catch(() => catData),
            ]);
            if (Array.isArray(refreshedDishes)) setDishes(refreshedDishes);
            if (Array.isArray(refreshedCatalog)) setCatalog(refreshedCatalog);
          }
        } catch {
          // Non-blocking audit sync
        }
      }
    }).catch(err => {
      console.error(err);
      setCategories([]);
      setDishes([]);
      setCatalog([]);
      setIsLoading(false);
    });
  };

  useEffect(() => {
    fetchData();
  }, []);

  const deleteCategory = async (id: number) => {
    if (!window.confirm('Are you sure you want to delete this category?')) return;
    try {
      await apiFetch(`https://api.rollintechno.in/api/pos/categories/${id}`, { method: 'DELETE' });
      fetchData();
    } catch (e) { console.error(e); }
  };

  const deleteDish = async (id: number) => {
    if (!window.confirm('Are you sure you want to delete this dish?')) return;
    try {
      await apiFetch(`https://api.rollintechno.in/api/pos/dishes/${id}`, { method: 'DELETE' });
      fetchData();
    } catch (e) { console.error(e); }
  };

  const handleCreateCategory = (e: React.FormEvent) => {
    e.preventDefault();
    const catName = newCategoryName;
    apiFetch('https://api.rollintechno.in/api/pos/categories', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ name: catName })
    }).then(() => {
      setNewCategoryName('');
      setShowForm(false);
      showToast(`Category "${catName}" added successfully!`);
      fetchData();
    }).catch(() => {
      showToast('Failed to create category.', 'error');
    });
  };

  const handleSaveDish = (e: React.FormEvent) => {
    e.preventDefault();
    const dishName = dishForm.name;
    const wasEditing = isEditingDish;
    const endpoint = wasEditing ? `https://api.rollintechno.in/api/pos/dishes/${dishForm.id}` : 'https://api.rollintechno.in/api/pos/dishes';
    const method = wasEditing ? 'PUT' : 'POST';

    apiFetch(endpoint, {
      method,
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({
        name: dishForm.name,
        price: parseFloat(dishForm.price),
        categoryId: parseInt(dishForm.categoryId),
        imageBase64: dishForm.imageBase64,
        confirmedImage: dishForm.confirmedImage,
        isTodaysSpecial: dishForm.isTodaysSpecial
      })
    }).then(async (res) => {
      if (!res.ok) {
        const err = await res.json().catch(() => ({}));
        showToast(err.message || 'Failed to save dish.', 'error');
        return;
      }
      resetDishForm();
      showToast(wasEditing ? `Dish "${dishName}" updated successfully!` : `Dish "${dishName}" added successfully!`);
      fetchData();
    }).catch(() => {
      showToast('Failed to save dish.', 'error');
    });
  };

  const resetDishForm = () => {
    setDishForm({ id: 0, name: '', price: '', categoryId: '', imageBase64: '', confirmedImage: null, isTodaysSpecial: false });
    setFormSuggestions([]);
    setIsEditingDish(false);
    setShowForm(false);
  };

  const handleEditDish = (dish: Dish) => {
    setDishForm({
      id: dish.id,
      name: dish.name,
      price: dish.price.toString(),
      categoryId: dish.category ? dish.category.id.toString() : '',
      imageBase64: dish.imageUrl || dish.imageBase64 || '',
      confirmedImage: null,
      isTodaysSpecial: dish.isTodaysSpecial || false
    });
    setFormSuggestions([]);
    setIsEditingDish(true);
    setShowForm(true);
  };

  const handleImageUpload = (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (file) {
      const validationError = validateUploadImageFile(file);
      if (validationError) {
        showToast(validationError, 'error');
        return;
      }
      const reader = new FileReader();
      reader.onloadend = () => {
        setDishForm({ ...dishForm, imageBase64: reader.result as string, confirmedImage: null });
      };
      reader.readAsDataURL(file);
    }
  };

  const handleSuggestForForm = async () => {
    if (!dishForm.name.trim()) {
      showToast('Enter a dish name first to search verified food photos.', 'error');
      return;
    }
    setSearchingFormImg(true);
    try {
      const catObj = safeCategories.find(c => String(c.id) === dishForm.categoryId);
      const q = new URLSearchParams({ dishName: dishForm.name.trim() });
      if (dishForm.id) q.set('dishId', String(dishForm.id));
      if (catObj?.name) q.set('category', catObj.name);
      const res = await apiFetch(`/api/inventory/dish-images/suggest?${q.toString()}`);
      const data = await res.json().catch(() => ({}));
      if (res.ok) {
        setFormSuggestions(data.candidates || []);
        if (!data.candidates || data.candidates.length === 0) {
          showToast('No accurate external match found. Please upload your own dish photograph.', 'error');
        }
      }
    } finally {
      setSearchingFormImg(false);
    }
  };

  const toggleAvailability = (dishId: number, currentStatus: boolean) => {
    apiFetch(`https://api.rollintechno.in/api/pos/dishes/${dishId}/availability`, {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ isAvailable: !currentStatus })
    }).then(fetchData);
  };

  // Safe array references
  const safeDishes = Array.isArray(dishes) ? dishes : [];
  const safeCategories = Array.isArray(categories) ? categories : [];
  const safeCatalog = Array.isArray(catalog) ? catalog : [];

  const catalogMap = useMemo(() => {
    const map = new Map<number, DishCatalogItem>();
    safeCatalog.forEach(c => {
      if (c && c.dishId) map.set(c.dishId, c);
    });
    return map;
  }, [safeCatalog]);

  const dishDisplayRows = useMemo(() => {
    return safeDishes.map(d => {
      const entry = catalogMap.get(d.id);
      const isPersisted = !!entry?.mapped;
      const approvalStatus = entry?.approvalStatus || (isPersisted ? 'APPROVED_OPERATIONAL' : 'MISSING');
      const isApproved = isPersisted && approvalStatus === 'APPROVED_OPERATIONAL';
      const costPerServing = isPersisted ? Number(entry?.costPerServing || 0) : 0;
      const sellingPrice = Number(d.price || 0);
      const grossProfit = isPersisted ? sellingPrice - costPerServing : 0;
      const marginPercent = isPersisted && sellingPrice > 0 ? (grossProfit * 100) / sellingPrice : 0;
      const itemCount = isPersisted ? Number(entry?.linkedIngredientsCount || entry?.items?.length || 0) : 0;
      const yieldQty = isPersisted ? Number(entry?.yieldQuantity || 1) : 1;
      const yieldUnit = isPersisted ? (entry?.yieldUnit || 'servings') : 'servings';
      const hasMissingMaterial = isPersisted ? !!entry?.hasMissingMaterial : false;
      return {
        dish: d,
        isPersisted,
        isApproved,
        marginPercent,
        itemCount,
        yieldQty,
        yieldUnit,
        hasMissingMaterial,
      };
    });
  }, [safeDishes, catalogMap]);

  // Compute KPI metrics from live DB results
  const totalDishes = dishDisplayRows.length;
  const approvedCount = dishDisplayRows.filter(r => r.isApproved).length;
  const persistedCount = dishDisplayRows.filter(r => r.isPersisted).length;
  const unpersistedCount = dishDisplayRows.filter(r => !r.isPersisted).length;
  const mappedRows = dishDisplayRows.filter(r => r.isPersisted);
  const lowMarginCount = mappedRows.filter(r => r.marginPercent < 50).length;

  const avgEstimatedMargin = mappedRows.length > 0
    ? (mappedRows.reduce((acc, r) => acc + r.marginPercent, 0) / mappedRows.length).toFixed(1)
    : '0.0';

  const filteredRows = dishDisplayRows.filter(r => {
    const d = r.dish;
    const matchesSearch = (d.name || '').toLowerCase().includes(searchQuery.toLowerCase()) ||
                          (d.category?.name || '').toLowerCase().includes(searchQuery.toLowerCase());
    if (!matchesSearch) return false;
    if (filterMode === 'APPROVED') return r.isApproved;
    if (filterMode === 'MISSING') return !r.isPersisted || r.hasMissingMaterial;
    if (filterMode === 'LOW_MARGIN') return r.isPersisted && r.marginPercent < 50;
    return true;
  });

  if (isLoading) return <div style={{ padding: '2rem' }}>Loading Menu & Inventory Intelligence...</div>;

  return (
    <div style={{ fontFamily: 'Inter, sans-serif' }}>
      {/* Header */}
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '1.5rem', flexWrap: 'wrap', gap: '1rem' }}>
        <div>
          <h1 style={{ fontSize: '1.5rem', fontWeight: 700, color: '#1e293b', margin: '0 0 0.5rem 0' }}>Menu & Food Cost Intelligence</h1>
          <p style={{ color: '#64748b', margin: 0 }}>Sync dishes with live recipes, cost per serving/kg, and gross margin.</p>
        </div>
        <div style={{ display: 'flex', gap: '0.6rem', flexWrap: 'wrap' }}>
          <button
            onClick={() => { resetDishForm(); setShowForm(!showForm); }}
            style={{ display: 'flex', alignItems: 'center', gap: '0.5rem', backgroundColor: '#0284c7', color: 'white', padding: '0.68rem 1.15rem', borderRadius: '8px', border: 'none', fontWeight: 600, cursor: 'pointer' }}>
            <Icons.Plus size={18} /> Add {activeTab === 'Dishes' ? 'Dish' : 'Category'}
          </button>
        </div>
      </div>

      {/* KPI Cards */}
      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(195px, 1fr))', gap: '0.9rem', marginBottom: '1.5rem' }}>
        <div style={{ backgroundColor: 'white', padding: '1.15rem', borderRadius: '12px', border: '1px solid #e2e8f0', boxShadow: '0 1px 3px rgba(0,0,0,0.05)' }}>
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '0.4rem' }}>
            <span style={{ fontSize: '0.82rem', fontWeight: 600, color: '#64748b' }}>Total Menu Dishes</span>
            <Icons.UtensilsCrossed size={17} color="#0284c7" />
          </div>
          <div style={{ fontSize: '1.45rem', fontWeight: 700, color: '#1e293b' }}>{totalDishes}</div>
          <div style={{ fontSize: '0.74rem', color: '#94a3b8', marginTop: '0.2rem' }}>Across {categories.length} categories</div>
        </div>

        <div style={{ backgroundColor: 'white', padding: '1.15rem', borderRadius: '12px', border: '1px solid #e2e8f0', boxShadow: '0 1px 3px rgba(0,0,0,0.05)' }}>
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '0.4rem' }}>
            <span style={{ fontSize: '0.82rem', fontWeight: 600, color: '#64748b' }}>Recipes Configured</span>
            <Icons.Layers size={17} color="#10b981" />
          </div>
          <div style={{ fontSize: '1.45rem', fontWeight: 700, color: '#1e293b' }}>
            {approvedCount} <span style={{ fontSize: '0.82rem', fontWeight: 500, color: '#64748b' }}>/ {totalDishes} Approved</span>
          </div>
          <div style={{ fontSize: '0.74rem', color: '#0284c7', marginTop: '0.2rem' }}>
            {persistedCount} saved • {approvedCount} approved
          </div>
        </div>

        <div style={{ backgroundColor: 'white', padding: '1.15rem', borderRadius: '12px', border: '1px solid #e2e8f0', boxShadow: '0 1px 3px rgba(0,0,0,0.05)' }}>
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '0.4rem' }}>
            <span style={{ fontSize: '0.82rem', fontWeight: 600, color: '#64748b' }}>Avg Gross Margin</span>
            <Icons.TrendingUp size={17} color="#8b5cf6" />
          </div>
          <div style={{ fontSize: '1.45rem', fontWeight: 700, color: '#1e293b' }}>{avgEstimatedMargin}%</div>
          <div style={{ fontSize: '0.74rem', color: '#64748b', marginTop: '0.2rem' }}>Across mapped recipes</div>
        </div>

        <div style={{ backgroundColor: 'white', padding: '1.15rem', borderRadius: '12px', border: '1px solid #e2e8f0', boxShadow: '0 1px 3px rgba(0,0,0,0.05)' }}>
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '0.4rem' }}>
            <span style={{ fontSize: '0.82rem', fontWeight: 600, color: '#64748b' }}>Missing Recipes</span>
            <Icons.AlertTriangle size={17} color={unpersistedCount > 0 ? '#ef4444' : '#10b981'} />
          </div>
          <div style={{ fontSize: '1.45rem', fontWeight: 700, color: unpersistedCount > 0 ? '#ef4444' : '#10b981' }}>{unpersistedCount}</div>
          <div style={{ fontSize: '0.74rem', color: '#64748b', marginTop: '0.2rem' }}>Not yet saved to operational DB</div>
        </div>
      </div>

      {/* Search & Filter Bar */}
      <div style={{ marginBottom: '1.5rem', display: 'flex', gap: '1rem', alignItems: 'center', flexWrap: 'wrap' }}>
        <div style={{ position: 'relative', flex: 1, minWidth: '250px' }}>
          <Icons.Search size={18} color="#94a3b8" style={{ position: 'absolute', left: '1rem', top: '50%', transform: 'translateY(-50%)' }} />
          <input
            type="text"
            placeholder="Search dishes by name or category..."
            value={searchQuery}
            onChange={(e) => setSearchQuery(e.target.value)}
            style={{ width: '100%', padding: '0.75rem 1rem 0.75rem 2.5rem', borderRadius: '8px', border: '1px solid #cbd5e1', outline: 'none', boxSizing: 'border-box' }}
          />
        </div>

        {activeTab === 'Dishes' && (
          <div style={{ display: 'flex', gap: '0.5rem', flexWrap: 'wrap' }}>
            <button onClick={() => setFilterMode('ALL')} style={{ padding: '0.5rem 0.85rem', borderRadius: '6px', fontSize: '0.8rem', fontWeight: 600, cursor: 'pointer', border: '1px solid #cbd5e1', backgroundColor: filterMode === 'ALL' ? '#1e293b' : 'white', color: filterMode === 'ALL' ? 'white' : '#64748b' }}>
              All Dishes ({totalDishes})
            </button>
            <button onClick={() => setFilterMode('APPROVED')} style={{ padding: '0.5rem 0.85rem', borderRadius: '6px', fontSize: '0.8rem', fontWeight: 600, cursor: 'pointer', border: '1px solid #cbd5e1', backgroundColor: filterMode === 'APPROVED' ? '#10b981' : 'white', color: filterMode === 'APPROVED' ? 'white' : '#64748b' }}>
              Approved Recipes ({approvedCount})
            </button>
            <button onClick={() => setFilterMode('MISSING')} style={{ padding: '0.5rem 0.85rem', borderRadius: '6px', fontSize: '0.8rem', fontWeight: 600, cursor: 'pointer', border: '1px solid #cbd5e1', backgroundColor: filterMode === 'MISSING' ? '#6366f1' : 'white', color: filterMode === 'MISSING' ? 'white' : '#64748b' }}>
              Missing Recipes ({unpersistedCount})
            </button>
            <button onClick={() => setFilterMode('LOW_MARGIN')} style={{ padding: '0.5rem 0.85rem', borderRadius: '6px', fontSize: '0.8rem', fontWeight: 600, cursor: 'pointer', border: '1px solid #cbd5e1', backgroundColor: filterMode === 'LOW_MARGIN' ? '#ef4444' : 'white', color: filterMode === 'LOW_MARGIN' ? 'white' : '#64748b' }}>
              Low Gross Margin ({lowMarginCount})
            </button>
          </div>
        )}
      </div>

      {/* Tabs */}
      <div style={{ display: 'flex', gap: '2rem', borderBottom: '1px solid #e2e8f0', marginBottom: '2rem' }}>
        <button onClick={() => { setActiveTab('Dishes'); setShowForm(false); }} style={{ background: 'none', border: 'none', padding: '0 0 1rem 0', fontWeight: 600, color: activeTab === 'Dishes' ? '#0284c7' : '#64748b', borderBottom: activeTab === 'Dishes' ? '2px solid #0284c7' : '2px solid transparent', cursor: 'pointer' }}>
          Dishes ({safeDishes.length})
        </button>
        <button onClick={() => { setActiveTab('Categories'); setShowForm(false); }} style={{ background: 'none', border: 'none', padding: '0 0 1rem 0', fontWeight: 600, color: activeTab === 'Categories' ? '#0284c7' : '#64748b', borderBottom: activeTab === 'Categories' ? '2px solid #0284c7' : '2px solid transparent', cursor: 'pointer' }}>
          Categories ({safeCategories.length})
        </button>
      </div>

      {/* Toast Notification */}
      {toastMessage && (
        <div style={{
          position: 'fixed', top: '24px', right: '24px', zIndex: 9999, display: 'flex', alignItems: 'center', gap: '0.75rem',
          padding: '1rem 1.5rem', borderRadius: '12px', color: 'white',
          backgroundColor: toastMessage.type === 'success' ? '#10b981' : '#ef4444',
          boxShadow: '0 10px 25px -5px rgba(0,0,0,0.2)', fontWeight: 600
        }}>
          {toastMessage.type === 'success' ? <Icons.CheckCircle2 size={20} /> : <Icons.AlertCircle size={20} />}
          <span>{toastMessage.message}</span>
        </div>
      )}

      {/* Modal Popup for Add Dish / Add Category */}
      {showForm && (
        <div style={{ position: 'fixed', inset: 0, backgroundColor: 'rgba(15, 23, 42, 0.65)', backdropFilter: 'blur(3px)', zIndex: 2000, display: 'flex', alignItems: 'center', justifyContent: 'center', padding: '1rem', boxSizing: 'border-box' }}>
          <div style={{ backgroundColor: 'white', borderRadius: '16px', width: '100%', maxWidth: '580px', boxShadow: '0 20px 25px -5px rgba(0,0,0,0.2)', overflow: 'hidden', maxHeight: '92vh', display: 'flex', flexDirection: 'column' }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', padding: '1.25rem 1.5rem', borderBottom: '1px solid #e2e8f0' }}>
              <div>
                <h3 style={{ margin: 0, color: '#0f172a', fontSize: '1.25rem', fontWeight: 800 }}>
                  {isEditingDish ? 'Edit Dish' : `Add New ${activeTab === 'Dishes' ? 'Dish' : 'Category'}`}
                </h3>
                <p style={{ margin: '0.2rem 0 0 0', fontSize: '0.825rem', color: '#64748b' }}>
                  {activeTab === 'Dishes' ? 'Enter dish specifications, pricing, and category mapping.' : 'Create a category to group your menu offerings.'}
                </p>
              </div>
              <button onClick={() => setShowForm(false)} style={{ background: 'none', border: 'none', cursor: 'pointer', color: '#94a3b8', padding: '0.4rem', borderRadius: '6px' }}>
                <Icons.X size={20} />
              </button>
            </div>
            <div style={{ padding: '1.5rem', overflowY: 'auto' }}>
              {activeTab === 'Categories' ? (
                <form onSubmit={handleCreateCategory} style={{ display: 'flex', flexDirection: 'column', gap: '1.25rem' }}>
                  <div>
                    <label style={{ display: 'block', fontSize: '0.875rem', fontWeight: 600, color: '#334155', marginBottom: '0.5rem' }}>Category Name *</label>
                    <input required type="text" value={newCategoryName} onChange={e => setNewCategoryName(e.target.value)} placeholder="e.g. Main Course, Desserts, Starters" style={{ width: '100%', padding: '0.75rem', borderRadius: '8px', border: '1px solid #cbd5e1', outline: 'none', boxSizing: 'border-box', fontSize: '0.95rem' }} />
                  </div>
                  <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '0.75rem', marginTop: '0.5rem' }}>
                    <button type="button" onClick={() => setShowForm(false)} style={{ padding: '0.75rem 1.25rem', borderRadius: '8px', border: '1px solid #cbd5e1', backgroundColor: '#f1f5f9', color: '#475569', fontWeight: 600, cursor: 'pointer' }}>Cancel</button>
                    <button type="submit" style={{ backgroundColor: '#0284c7', color: 'white', padding: '0.75rem 1.5rem', borderRadius: '8px', border: 'none', fontWeight: 700, cursor: 'pointer' }}>Save Category</button>
                  </div>
                </form>
              ) : (
                <form onSubmit={handleSaveDish} style={{ display: 'flex', flexDirection: 'column', gap: '1.25rem' }}>
                  <div style={{ display: 'flex', gap: '1rem', flexWrap: 'wrap' }}>
                    <div style={{ flex: '1 1 200px' }}>
                      <label style={{ display: 'block', fontSize: '0.875rem', fontWeight: 600, color: '#334155', marginBottom: '0.5rem' }}>Dish Name *</label>
                      <input required type="text" value={dishForm.name} onChange={e => setDishForm({ ...dishForm, name: e.target.value })} placeholder="e.g. Butter Chicken" style={{ width: '100%', padding: '0.75rem', borderRadius: '8px', border: '1px solid #cbd5e1', outline: 'none', boxSizing: 'border-box', fontSize: '0.95rem' }} />
                    </div>
                    <div style={{ flex: '1 1 120px' }}>
                      <label style={{ display: 'block', fontSize: '0.875rem', fontWeight: 600, color: '#334155', marginBottom: '0.5rem' }}>Selling Price (₹) *</label>
                      <input required type="number" step="0.01" value={dishForm.price} onChange={e => setDishForm({ ...dishForm, price: e.target.value })} placeholder="0.00" style={{ width: '100%', padding: '0.75rem', borderRadius: '8px', border: '1px solid #cbd5e1', outline: 'none', boxSizing: 'border-box', fontSize: '0.95rem' }} />
                    </div>
                  </div>
                  <div>
                    <label style={{ display: 'block', fontSize: '0.875rem', fontWeight: 600, color: '#334155', marginBottom: '0.5rem' }}>Category *</label>
                    <select required value={dishForm.categoryId} onChange={e => setDishForm({ ...dishForm, categoryId: e.target.value })} style={{ width: '100%', padding: '0.75rem', borderRadius: '8px', border: '1px solid #cbd5e1', outline: 'none', backgroundColor: 'white', boxSizing: 'border-box', fontSize: '0.95rem' }}>
                      <option value="">Select Category</option>
                      {safeCategories.map(c => <option key={c.id} value={c.id}>{c.name}</option>)}
                    </select>
                  </div>
                  <div>
                    <label style={{ display: 'block', fontSize: '0.875rem', fontWeight: 600, color: '#334155', marginBottom: '0.5rem' }}>Dish Image (Upload or Confirm Verified Match)</label>
                    <div style={{ display: 'flex', alignItems: 'center', gap: '0.85rem', flexWrap: 'wrap' }}>
                      <DishImage src={dishForm.confirmedImage?.previewUrl || dishForm.imageBase64} alt={dishForm.name || 'Dish Preview'} size="preview" />
                      <div style={{ display: 'flex', flexDirection: 'column', gap: '0.45rem' }}>
                        <div style={{ display: 'flex', gap: '0.5rem', flexWrap: 'wrap' }}>
                          <label style={{ padding: '0.55rem 0.95rem', backgroundColor: '#f1f5f9', color: '#334155', borderRadius: '8px', cursor: 'pointer', fontWeight: 600, fontSize: '0.82rem', border: '1px dashed #cbd5e1', display: 'inline-flex', alignItems: 'center', gap: '0.45rem' }}>
                            <Icons.Upload size={15} /> Upload Photo
                            <input type="file" accept="image/jpeg,image/png,image/webp" onChange={handleImageUpload} style={{ display: 'none' }} />
                          </label>
                          <button type="button" disabled={searchingFormImg} onClick={handleSuggestForForm} style={{ padding: '0.55rem 0.9rem', backgroundColor: '#eff6ff', color: '#1d4ed8', borderRadius: '8px', cursor: 'pointer', fontWeight: 600, fontSize: '0.82rem', border: '1px solid #bfdbfe', display: 'inline-flex', alignItems: 'center', gap: '0.4rem' }}>
                            <Icons.Search size={15} /> {searchingFormImg ? 'Searching...' : 'Suggest Photo'}
                          </button>
                          {(dishForm.imageBase64 || dishForm.confirmedImage) && (
                            <button type="button" onClick={() => setDishForm({ ...dishForm, imageBase64: '', confirmedImage: null })} style={{ background: 'none', border: 'none', color: '#ef4444', fontSize: '0.8rem', cursor: 'pointer', fontWeight: 600 }}>Remove</button>
                          )}
                        </div>
                        {dishForm.confirmedImage && (
                          <div style={{ fontSize: '0.74rem', color: '#059669', fontWeight: 600 }}>
                            Confirmed suggestion: {dishForm.confirmedImage.title}
                          </div>
                        )}
                      </div>
                    </div>
                    {formSuggestions.length > 0 && (
                      <div style={{ marginTop: '0.65rem', padding: '0.65rem', borderRadius: '8px', backgroundColor: '#f8fafc', border: '1px solid #e2e8f0' }}>
                        <div style={{ fontSize: '0.74rem', fontWeight: 700, color: '#334155', marginBottom: '0.45rem' }}>Click to confirm a matching photograph (never auto-assigned):</div>
                        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fill, minmax(145px, 1fr))', gap: '0.5rem' }}>
                          {formSuggestions.map((s, idx) => (
                            <button
                              key={idx}
                              type="button"
                              onClick={() => {
                                setDishForm({ ...dishForm, imageBase64: '', confirmedImage: { ...s, confirmed: true } });
                                setFormSuggestions([]);
                              }}
                              style={{ padding: '0.35rem', borderRadius: '8px', border: '1px solid #cbd5e1', backgroundColor: 'white', cursor: 'pointer', textAlign: 'left', display: 'flex', flexDirection: 'column', gap: '0.3rem' }}
                            >
                              <DishImage src={s.previewUrl} alt={s.title} size="preview" style={{ width: '100%', height: '72px' }} />
                              <span style={{ fontSize: '0.7rem', fontWeight: 600, color: '#0f172a' }}>{s.title}</span>
                              <span style={{ fontSize: '0.65rem', color: '#059669', fontWeight: 700 }}>Confirm Match ({s.matchScore}%)</span>
                            </button>
                          ))}
                        </div>
                      </div>
                    )}
                  </div>
                  <label style={{ display: 'flex', alignItems: 'center', gap: '0.6rem', cursor: 'pointer', userSelect: 'none', padding: '0.5rem 0' }}>
                    <input type="checkbox" checked={dishForm.isTodaysSpecial} onChange={e => setDishForm({ ...dishForm, isTodaysSpecial: e.target.checked })} style={{ width: '18px', height: '18px', cursor: 'pointer' }} />
                    <span style={{ fontSize: '0.875rem', fontWeight: 600, color: '#334155' }}>Mark as Today's Special Dish</span>
                  </label>
                  <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '0.75rem', borderTop: '1px solid #e2e8f0', paddingTop: '1.25rem', marginTop: '0.5rem' }}>
                    <button type="button" onClick={() => setShowForm(false)} style={{ padding: '0.75rem 1.25rem', borderRadius: '8px', border: '1px solid #cbd5e1', backgroundColor: '#f1f5f9', color: '#475569', fontWeight: 600, cursor: 'pointer' }}>Cancel</button>
                    <button type="submit" style={{ backgroundColor: '#0284c7', color: 'white', padding: '0.75rem 1.5rem', borderRadius: '8px', border: 'none', fontWeight: 700, cursor: 'pointer' }}>
                      {isEditingDish ? 'Update Dish' : 'Save Dish'}
                    </button>
                  </div>
                </form>
              )}
            </div>
          </div>
        </div>
      )}

      {/* Lists */}
      {activeTab === 'Categories' ? (
        <div className="table-responsive" style={{ backgroundColor: 'white', borderRadius: '12px', border: '1px solid #e2e8f0', overflowX: 'auto', WebkitOverflowScrolling: 'touch', width: '100%' }}>
          {safeCategories.length === 0 ? (
            <div style={{ padding: '3rem', textAlign: 'center', color: '#94a3b8' }}>No categories created yet.</div>
          ) : (
            <table style={{ width: '100%', minWidth: '550px', borderCollapse: 'collapse' }}>
              <thead>
                <tr style={{ backgroundColor: '#f8fafc', borderBottom: '1px solid #e2e8f0', textAlign: 'left' }}>
                  <th style={{ padding: '1rem', fontSize: '0.75rem', fontWeight: 600, color: '#64748b', textTransform: 'uppercase' }}>Category Name</th>
                  <th style={{ padding: '1rem', fontSize: '0.75rem', fontWeight: 600, color: '#64748b', textTransform: 'uppercase' }}>Items Count</th>
                  <th style={{ padding: '1rem', fontSize: '0.75rem', fontWeight: 600, color: '#64748b', textTransform: 'uppercase', textAlign: 'right' }}>Actions</th>
                </tr>
              </thead>
              <tbody>
                {safeCategories.filter(c => (c.name || '').toLowerCase().includes(searchQuery.toLowerCase())).map(c => (
                  <tr key={c.id} style={{ borderBottom: '1px solid #f1f5f9' }}>
                    <td style={{ padding: '1rem', color: '#1e293b', fontWeight: 500 }}>{c.name}</td>
                    <td style={{ padding: '1rem', color: '#64748b' }}>{safeDishes.filter(d => d.category?.id === c.id).length} dishes</td>
                    <td style={{ padding: '1rem', textAlign: 'right', display: 'flex', gap: '0.5rem', justifyContent: 'flex-end' }}>
                      <button onClick={() => deleteCategory(c.id)} title="Delete Category" style={{ padding: '0.5rem', borderRadius: '6px', backgroundColor: '#fee2e2', color: '#ef4444', border: 'none', cursor: 'pointer' }}>
                        <Icons.Trash2 size={16} />
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </div>
      ) : (
        <div className="table-responsive" style={{ backgroundColor: 'white', borderRadius: '12px', border: '1px solid #e2e8f0', overflowX: 'auto', WebkitOverflowScrolling: 'touch', width: '100%', boxShadow: '0 1px 3px rgba(0,0,0,0.05)' }}>
          {filteredRows.length === 0 ? (
            <div style={{ padding: '3rem', textAlign: 'center', color: '#94a3b8' }}>
              {searchQuery || filterMode !== 'ALL' ? 'No dishes match the selected filter.' : 'No dishes created yet.'}
            </div>
          ) : (
            <table style={{ width: '100%', minWidth: '560px', borderCollapse: 'collapse' }}>
              <thead>
                <tr style={{ backgroundColor: '#f8fafc', borderBottom: '1px solid #e2e8f0', textAlign: 'left' }}>
                  <th style={{ padding: '0.9rem 1rem', fontSize: '0.73rem', fontWeight: 600, color: '#64748b', textTransform: 'uppercase' }}>Dish</th>
                  <th style={{ padding: '0.9rem 1rem', fontSize: '0.73rem', fontWeight: 600, color: '#64748b', textTransform: 'uppercase' }}>Category</th>
                  <th style={{ padding: '0.9rem 1rem', fontSize: '0.73rem', fontWeight: 600, color: '#64748b', textTransform: 'uppercase' }}>Selling Price</th>
                  <th style={{ padding: '0.9rem 1rem', fontSize: '0.73rem', fontWeight: 600, color: '#64748b', textTransform: 'uppercase', textAlign: 'right' }}>Actions</th>
                </tr>
              </thead>
              <tbody>
                {filteredRows.map(r => {
                  const d = r.dish;
                  return (
                    <tr key={d.id} style={{ borderBottom: '1px solid #f1f5f9' }}>
                      <td style={{ padding: '0.9rem 1rem', color: '#1e293b', fontWeight: 500, display: 'flex', alignItems: 'center', gap: '0.75rem' }}>
                        <DishImage dish={d} alt={d.name} size="thumb" />
                        <div>
                          <div style={{ display: 'flex', alignItems: 'center', gap: '0.45rem', flexWrap: 'wrap' }}>
                            <span style={{ fontWeight: 600 }}>{d.name}</span>
                            {d.isTodaysSpecial && (
                              <span style={{ backgroundColor: '#fef08a', color: '#854d0e', fontSize: '0.65rem', padding: '0.1rem 0.4rem', borderRadius: '999px', fontWeight: 600 }}>SPECIAL</span>
                            )}
                            {(() => {
                              const imgMeta = formatImageStatusMeta(d.imageVerificationStatus, d.imageSource);
                              return (
                                <span style={{ backgroundColor: imgMeta.bg, color: imgMeta.color, border: `1px solid ${imgMeta.border}`, fontSize: '0.63rem', padding: '0.07rem 0.38rem', borderRadius: '999px', fontWeight: 700 }}>
                                  {imgMeta.label}
                                </span>
                              );
                            })()}
                          </div>
                          <span style={{ fontSize: '0.7rem', color: '#64748b' }}>
                            {r.isPersisted ? `${r.itemCount} ingredients (${r.yieldQty} ${r.yieldUnit})` : 'No recipe ingredients mapped'}{r.hasMissingMaterial ? ' • Needs Mapping' : ''}
                          </span>
                        </div>
                      </td>

                      <td style={{ padding: '0.9rem 1rem', color: '#64748b', fontSize: '0.85rem' }}>{d.category?.name || 'Uncategorized'}</td>

                      <td style={{ padding: '0.9rem 1rem', color: '#1e293b', fontWeight: 700, fontSize: '0.88rem' }}>
                        ₹{Number(d.price).toFixed(2)}
                        <div style={{ marginTop: '0.2rem' }}>
                          <span onClick={() => toggleAvailability(d.id, d.isAvailable)} title="Click to toggle availability" style={{ backgroundColor: d.isAvailable ? '#dcfce7' : '#fee2e2', color: d.isAvailable ? '#166534' : '#991b1b', padding: '0.1rem 0.45rem', borderRadius: '999px', fontSize: '0.65rem', fontWeight: 600, cursor: 'pointer' }}>
                            {d.isAvailable ? 'Active' : 'Disabled'}
                          </span>
                        </div>
                      </td>

                      <td style={{ padding: '0.9rem 1rem', textAlign: 'right', whiteSpace: 'nowrap' }}>
                        <div style={{ display: 'flex', gap: '0.4rem', justifyContent: 'flex-end', alignItems: 'center' }}>
                          <button onClick={() => handleEditDish(d)} title="Edit Dish" style={{ padding: '0.45rem', borderRadius: '6px', backgroundColor: '#e0f2fe', color: '#0284c7', border: 'none', cursor: 'pointer' }}>
                            <Icons.Edit size={15} />
                          </button>
                          <button onClick={() => deleteDish(d.id)} title="Delete Dish" style={{ padding: '0.45rem', borderRadius: '6px', backgroundColor: '#fee2e2', color: '#ef4444', border: 'none', cursor: 'pointer' }}>
                            <Icons.Trash2 size={15} />
                          </button>
                        </div>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          )}
        </div>
      )}
    </div>
  );
}
