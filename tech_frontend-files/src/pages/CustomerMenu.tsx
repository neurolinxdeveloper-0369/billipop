import { useState, useEffect, useMemo } from 'react';
import { useParams, useSearchParams } from 'react-router-dom';
import * as Icons from 'lucide-react';
import { API_BASE_URL } from '../api';
import DishImage from '../components/restaurant/DishImage';
import { resolveDishImageUrl } from '../utils/dishImage';

// BilliPoP Digital Customer Menu - Live Database Realtime Sync
interface MenuItem {
  id: number;
  name: string;
  category: string;
  price: number;
  isVeg: boolean;
  description: string;
  imageUrl?: string | null;
  imageBase64?: string | null;
  imageVerificationStatus?: string | null;
  isAvailable?: boolean;
  isSpecial?: boolean;
}

const resolveDishImage = (_dishName: string, _category: string, existingImg?: string | null, status?: string | null): string => {
  if (status === 'MISSING' || status === 'BROKEN_URL') return '';
  return resolveDishImageUrl(existingImg) || '';
};



export default function CustomerMenu() {
  const { slug } = useParams();
  const [searchParams] = useSearchParams();

  const slugParam = slug || searchParams.get('slug') || 'spicyfood';
  const tableParam = searchParams.get('table');

  const [restaurantName, setRestaurantName] = useState('Spicy Food');
  const [restaurantLogo, setRestaurantLogo] = useState('');
  const [menuItems, setMenuItems] = useState<MenuItem[]>([]);
  const [categories, setCategories] = useState<string[]>(['All']);
  const [activeCategory, setActiveCategory] = useState<string>('All');
  const [dietFilter, setDietFilter] = useState<'ALL' | 'VEG' | 'NON_VEG'>('ALL');
  const [searchQuery, setSearchQuery] = useState('');
  const [isLoading, setIsLoading] = useState<boolean>(true);

  // Load restaurant dishes and categories from database with live sync
  useEffect(() => {
    let isMounted = true;

    const loadMenuFromDatabase = async (silent: boolean = false) => {
      if (!silent) setIsLoading(true);
      const base = (API_BASE_URL || '').replace(/\/+$/, '');
      let dishesFound: MenuItem[] = [];
      let categoriesFound: string[] = ['All'];

      // 1. Try public client menu endpoint from database (always bypasses cache)
      try {
        const res = await fetch(`${base}/api/auth/client/${slugParam}/menu?_t=${Date.now()}`);
        if (res.ok) {
          const data = await res.json();
          if (data.restaurantName && isMounted) setRestaurantName(data.restaurantName.trim());
          if (data.logo && isMounted) setRestaurantLogo(data.logo);
          
          // Always extract categories even if 0 dishes exist yet
          if (Array.isArray(data.categories) && data.categories.length > 0) {
            const rawCats: string[] = data.categories
              .map((c: any) => (typeof c === 'string' ? c : c.name || '').trim())
              .filter((n: string) => n.length > 0);
            if (rawCats.length > 0) {
              categoriesFound = ['All', ...Array.from(new Set<string>(rawCats))];
            }
          }

          // Extract dishes if any
          if (Array.isArray(data.dishes) && data.dishes.length > 0) {
            dishesFound = data.dishes.map((d: any) => {
              const catName = (d.category?.name || d.categoryName || 'Main Course').trim();
              const isExplicitVeg = typeof d.isVeg === 'boolean' ? d.isVeg : (typeof d.veg === 'boolean' ? d.veg : null);
              const isNonVeg = isExplicitVeg !== null ? !isExplicitVeg : /chicken|mutton|fish|prawn|egg|meat|seafood|beef|pork/i.test(d.name + ' ' + catName);
              return {
                id: d.id,
                name: d.name,
                category: catName,
                price: typeof d.price === 'number' ? d.price : parseFloat(d.price) || 0,
                isVeg: !isNonVeg,
                description: d.description || 'Freshly prepared specialty dish with aromatic spices.',
                imageUrl: resolveDishImage(d.name, catName, d.imageUrl || d.imageBase64, d.imageVerificationStatus),
                imageVerificationStatus: d.imageVerificationStatus,
                isAvailable: d.isAvailable !== false,
                isSpecial: d.isTodaysSpecial || false
              };
            });
          }
        }
      } catch (err) {
        console.warn('Client menu fetch error:', err);
      }

      // 2. If nothing found, try public menu endpoint fallback
      if (dishesFound.length === 0 && categoriesFound.length <= 1) {
        try {
          const pubRes = await fetch(`${base}/api/public/menu/${slugParam}?_t=${Date.now()}`);
          if (pubRes.ok) {
            const pubData = await pubRes.json();
            if (pubData.restaurantName && isMounted) setRestaurantName(pubData.restaurantName.trim());
            if (pubData.logo && isMounted) setRestaurantLogo(pubData.logo);
            if (Array.isArray(pubData.categories) && pubData.categories.length > 0) {
              const rawPubCats: string[] = pubData.categories
                .map((c: any) => (typeof c === 'string' ? c : c.name || '').trim())
                .filter((n: string) => n.length > 0);
              categoriesFound = ['All', ...Array.from(new Set<string>(rawPubCats))];
            }
            if (Array.isArray(pubData.dishes) && pubData.dishes.length > 0) {
              dishesFound = pubData.dishes.map((d: any) => {
                const catName = (d.category?.name || d.categoryName || 'Main Course').trim();
                const isExplicitVeg = typeof d.isVeg === 'boolean' ? d.isVeg : (typeof d.veg === 'boolean' ? d.veg : null);
                const isNonVeg = isExplicitVeg !== null ? !isExplicitVeg : /chicken|mutton|fish|prawn|egg|meat|seafood|beef|pork/i.test(d.name + ' ' + catName);
                return {
                  id: d.id,
                  name: d.name,
                  category: catName,
                  price: typeof d.price === 'number' ? d.price : parseFloat(d.price) || 0,
                  isVeg: !isNonVeg,
                  description: d.description || 'Freshly prepared specialty dish with aromatic spices.',
                  imageUrl: resolveDishImage(d.name, catName, d.imageUrl || d.imageBase64, d.imageVerificationStatus),
                  imageVerificationStatus: d.imageVerificationStatus,
                  isAvailable: d.isAvailable !== false,
                  isSpecial: d.isTodaysSpecial || false
                };
              });
            }
          }
        } catch (pubErr) {
          console.warn('Public menu fallback error:', pubErr);
        }
      }

      // 3. Fallback to local POS cache if available in browser
      if (dishesFound.length === 0 && categoriesFound.length <= 1) {
        try {
          const cachedDishes = localStorage.getItem('pos_cached_dishes');
          const cachedCats = localStorage.getItem('pos_cached_categories');
          if (cachedDishes) {
            const parsed = JSON.parse(cachedDishes);
            if (Array.isArray(parsed) && parsed.length > 0) {
              dishesFound = parsed.map((d: any, idx: number) => {
                const catName = (d.category?.name || d.categoryName || 'Main Course').trim();
                const isExplicitVeg = typeof d.isVeg === 'boolean' ? d.isVeg : (typeof d.veg === 'boolean' ? d.veg : null);
                const isNonVeg = isExplicitVeg !== null ? !isExplicitVeg : /chicken|mutton|fish|prawn|egg|meat|seafood|beef|pork/i.test(d.name + ' ' + catName);
                return {
                  id: d.id || (1000 + idx),
                  name: d.name,
                  category: catName,
                  price: typeof d.price === 'number' ? d.price : parseFloat(d.price) || 0,
                  isVeg: !isNonVeg,
                  description: d.description || 'Freshly prepared specialty dish with aromatic spices.',
                  imageUrl: resolveDishImage(d.name, catName, d.imageUrl || d.imageBase64, d.imageVerificationStatus),
                  imageVerificationStatus: d.imageVerificationStatus,
                  isAvailable: d.isAvailable !== false,
                  isSpecial: d.isTodaysSpecial || false
                };
              });
              if (cachedCats) {
                const parsedCats = JSON.parse(cachedCats);
                if (Array.isArray(parsedCats) && parsedCats.length > 0) {
                  const posCatList: string[] = parsedCats.map((c: any) => String(c.name || c));
                  categoriesFound = ['All', ...Array.from(new Set<string>(posCatList))];
                }
              }
            }
          }
        } catch (cacheErr) {
          console.warn('Cache read error:', cacheErr);
        }
      }

      // Always merge all categories from any loaded dishes as well
      if (dishesFound.length > 0) {
        const dishCats: string[] = dishesFound.map(d => d.category.trim()).filter(Boolean);
        const existingCats = categoriesFound.filter(c => c !== 'All');
        categoriesFound = ['All', ...Array.from(new Set<string>([...existingCats, ...dishCats]))];
      }

      if (isMounted) {
        setMenuItems(dishesFound);
        setCategories(categoriesFound);
        setIsLoading(false);
      }
    };

    // Initial load
    loadMenuFromDatabase(false);

    // Live auto-refresh every 12 seconds so new categories/dishes appear automatically
    const pollInterval = setInterval(() => {
      loadMenuFromDatabase(true);
    }, 12000);

    // Also auto-refresh whenever user switches to this tab
    const handleFocus = () => {
      loadMenuFromDatabase(true);
    };
    window.addEventListener('focus', handleFocus);
    document.addEventListener('visibilitychange', handleFocus);

    return () => {
      isMounted = false;
      clearInterval(pollInterval);
      window.removeEventListener('focus', handleFocus);
      document.removeEventListener('visibilitychange', handleFocus);
    };
  }, [slugParam]);

  // Filtered dishes
  const filteredDishes = useMemo(() => {
    return menuItems.filter(dish => {
      const categoryMatch = activeCategory === 'All' || 
        dish.category.toLowerCase().includes(activeCategory.toLowerCase()) ||
        activeCategory.toLowerCase().includes(dish.category.toLowerCase());

      const dietMatch = dietFilter === 'ALL' ? true : dietFilter === 'VEG' ? dish.isVeg : !dish.isVeg;

      const searchMatch = !searchQuery.trim() || 
        dish.name.toLowerCase().includes(searchQuery.toLowerCase()) ||
        dish.description.toLowerCase().includes(searchQuery.toLowerCase()) ||
        dish.category.toLowerCase().includes(searchQuery.toLowerCase());

      return categoryMatch && dietMatch && searchMatch;
    });
  }, [menuItems, activeCategory, dietFilter, searchQuery]);

  return (
    <div style={{
      minHeight: '100vh',
      backgroundColor: '#F8FAFC',
      color: '#1E293B',
      fontFamily: '-apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, "Helvetica Neue", sans-serif',
      paddingBottom: '4rem'
    }}>
      {/* Header with BilliPoP Signature Brand Styling (#E88219) */}
      <header style={{
        position: 'sticky',
        top: 0,
        zIndex: 50,
        backgroundColor: '#FFFFFF',
        boxShadow: '0 2px 10px rgba(0, 0, 0, 0.05)',
        borderBottom: '2px solid #FFF7ED',
        padding: '0.85rem 1.25rem'
      }}>
        <div style={{
          maxWidth: '1200px',
          margin: '0 auto',
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'space-between',
          gap: '1rem'
        }}>
          {/* Brand Logo & Name */}
          <div style={{ display: 'flex', alignItems: 'center', gap: '0.85rem' }}>
            <img
              src={restaurantLogo || "/billipop_logo.jpg"}
              alt="BilliPoP Logo"
              onError={(e) => { (e.currentTarget as HTMLImageElement).src = "/billipop_logo.jpg"; }}
              style={{
                width: '46px',
                height: '46px',
                borderRadius: '50%',
                objectFit: 'cover',
                boxShadow: '0 3px 10px rgba(232, 130, 25, 0.25)',
                border: '2px solid #FFF7ED'
              }}
            />
            <div>
              <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
                <h1 style={{
                  margin: 0,
                  fontSize: '1.25rem',
                  fontWeight: 900,
                  color: '#1E293B',
                  letterSpacing: '-0.02em'
                }}>
                  {restaurantName}
                </h1>
                <span style={{
                  backgroundColor: '#FFF7ED',
                  color: '#E88219',
                  border: '1px solid #FED7AA',
                  padding: '2px 8px',
                  borderRadius: '999px',
                  fontSize: '0.7rem',
                  fontWeight: 800,
                  textTransform: 'uppercase'
                }}>
                  Live Menu
                </span>
              </div>
              <p style={{ margin: '2px 0 0', fontSize: '0.78rem', color: '#64748B', fontWeight: 500 }}>
                Powered by <strong style={{ color: '#E88219' }}>Billi</strong><strong style={{ color: '#1E293B' }}>PoP</strong>
                {tableParam && <span> • Table: <strong style={{ color: '#E88219' }}>{tableParam}</strong></span>}
              </p>
            </div>
          </div>

          {/* Quick Stats Pill */}
          <div style={{
            display: 'flex',
            alignItems: 'center',
            gap: '0.5rem',
            backgroundColor: '#FFF7ED',
            padding: '0.45rem 0.95rem',
            borderRadius: '999px',
            border: '1px solid #FFEDD5',
            color: '#E88219',
            fontWeight: 700,
            fontSize: '0.85rem'
          }}>
            <Icons.BookOpen size={16} />
            <span>{filteredDishes.length} Delicacies</span>
          </div>
        </div>

        {/* Search Bar */}
        <div style={{ maxWidth: '1200px', margin: '0.75rem auto 0' }}>
          <div style={{
            position: 'relative',
            display: 'flex',
            alignItems: 'center',
            backgroundColor: '#F8FAFC',
            borderRadius: '12px',
            border: '1.5px solid #E2E8F0',
            padding: '0.45rem 0.85rem',
            transition: 'border-color 0.2s'
          }}>
            <Icons.Search size={18} color="#94A3B8" style={{ marginRight: '0.5rem' }} />
            <input
              type="text"
              placeholder="Search by dish name, category, or ingredients..."
              value={searchQuery}
              onChange={(e) => setSearchQuery(e.target.value)}
              style={{
                width: '100%',
                background: 'transparent',
                border: 'none',
                outline: 'none',
                fontSize: '0.9rem',
                color: '#1E293B'
              }}
            />
            {searchQuery && (
              <button
                onClick={() => setSearchQuery('')}
                style={{ background: 'none', border: 'none', cursor: 'pointer', padding: '2px', color: '#64748B' }}
              >
                <Icons.X size={16} />
              </button>
            )}
          </div>
        </div>
      </header>

      {/* Main Catalog View */}
      <main style={{ maxWidth: '1200px', margin: '0 auto', padding: '1.25rem' }}>
        {/* Category Navigation Bar & Dietary Filters */}
        <div style={{ marginBottom: '1.5rem' }}>
          <div style={{
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            marginBottom: '0.85rem',
            flexWrap: 'wrap',
            gap: '0.75rem'
          }}>
            <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
              <Icons.UtensilsCrossed size={20} color="#E88219" />
              <h2 style={{ margin: 0, fontSize: '1.25rem', fontWeight: 800, color: '#1E293B' }}>
                Menu Categories
              </h2>
            </div>

            {/* Veg / Non-Veg Quick Dietary Switch */}
            <div style={{
              display: 'flex',
              alignItems: 'center',
              backgroundColor: '#FFFFFF',
              padding: '3px',
              borderRadius: '999px',
              border: '1px solid #E2E8F0',
              boxShadow: '0 1px 3px rgba(0,0,0,0.03)'
            }}>
              <button
                onClick={() => setDietFilter('ALL')}
                style={{
                  border: 'none',
                  padding: '5px 12px',
                  borderRadius: '999px',
                  fontSize: '0.78rem',
                  fontWeight: 700,
                  cursor: 'pointer',
                  backgroundColor: dietFilter === 'ALL' ? '#E88219' : 'transparent',
                  color: dietFilter === 'ALL' ? '#FFFFFF' : '#64748B',
                  transition: 'all 0.2s'
                }}
              >
                All Dishes
              </button>
              <button
                onClick={() => setDietFilter('VEG')}
                style={{
                  border: 'none',
                  padding: '5px 12px',
                  borderRadius: '999px',
                  fontSize: '0.78rem',
                  fontWeight: 700,
                  cursor: 'pointer',
                  backgroundColor: dietFilter === 'VEG' ? '#16A34A' : 'transparent',
                  color: dietFilter === 'VEG' ? '#FFFFFF' : '#16A34A',
                  display: 'flex',
                  alignItems: 'center',
                  gap: '5px',
                  transition: 'all 0.2s'
                }}
              >
                <span style={{ width: '8px', height: '8px', borderRadius: '50%', backgroundColor: dietFilter === 'VEG' ? '#FFFFFF' : '#16A34A' }}></span>
                Pure Veg
              </button>
              <button
                onClick={() => setDietFilter('NON_VEG')}
                style={{
                  border: 'none',
                  padding: '5px 12px',
                  borderRadius: '999px',
                  fontSize: '0.78rem',
                  fontWeight: 700,
                  cursor: 'pointer',
                  backgroundColor: dietFilter === 'NON_VEG' ? '#DC2626' : 'transparent',
                  color: dietFilter === 'NON_VEG' ? '#FFFFFF' : '#DC2626',
                  display: 'flex',
                  alignItems: 'center',
                  gap: '5px',
                  transition: 'all 0.2s'
                }}
              >
                <span style={{ width: '8px', height: '8px', borderRadius: '50%', backgroundColor: dietFilter === 'NON_VEG' ? '#FFFFFF' : '#DC2626' }}></span>
                Non-Veg
              </button>
            </div>
          </div>

          {/* Horizontal Scrollable Categories */}
          <div style={{
            display: 'flex',
            gap: '0.65rem',
            overflowX: 'auto',
            paddingBottom: '8px',
            scrollbarWidth: 'none',
            whiteSpace: 'nowrap'
          }}>
            {categories.map(cat => {
              const isSelected = activeCategory === cat;
              return (
                <button
                  key={cat}
                  onClick={() => setActiveCategory(cat)}
                  style={{
                    padding: '0.6rem 1.25rem',
                    borderRadius: '999px',
                    border: isSelected ? '1px solid #E88219' : '1px solid #E2E8F0',
                    backgroundColor: isSelected ? '#E88219' : '#FFFFFF',
                    color: isSelected ? '#FFFFFF' : '#334155',
                    fontSize: '0.875rem',
                    fontWeight: 700,
                    cursor: 'pointer',
                    boxShadow: isSelected ? '0 4px 12px rgba(232, 130, 25, 0.3)' : '0 1px 3px rgba(0,0,0,0.02)',
                    transition: 'all 0.2s',
                    flexShrink: 0
                  }}
                >
                  {cat}
                </button>
              );
            })}
          </div>
        </div>

        {/* Pure Menu Cards Grid (Dishes Only, No Cart / No Place Order) */}
        <div style={{
          display: 'grid',
          gridTemplateColumns: 'repeat(auto-fill, minmax(290px, 1fr))',
          gap: '1.25rem'
        }}>
          {isLoading ? (
            <div style={{
              gridColumn: '1 / -1',
              backgroundColor: '#FFFFFF',
              borderRadius: '16px',
              padding: '4rem 1.5rem',
              textAlign: 'center',
              border: '1px solid #E2E8F0'
            }}>
              <div style={{
                width: '36px',
                height: '36px',
                border: '3px solid #FED7AA',
                borderTop: '3px solid #E88219',
                borderRadius: '50%',
                margin: '0 auto 1rem',
                animation: 'spin 1s linear infinite'
              }} />
              <h3 style={{ margin: 0, fontSize: '1.15rem', fontWeight: 800, color: '#1E293B' }}>
                Loading menu from database...
              </h3>
            </div>
          ) : menuItems.length === 0 ? (
            <div style={{
              gridColumn: '1 / -1',
              backgroundColor: '#FFFFFF',
              borderRadius: '20px',
              padding: '4rem 1.5rem',
              textAlign: 'center',
              border: '1px solid #E2E8F0',
              boxShadow: '0 4px 20px -2px rgba(0, 0, 0, 0.05)'
            }}>
              <div style={{
                width: '64px',
                height: '64px',
                borderRadius: '50%',
                backgroundColor: '#FFF7ED',
                color: '#E88219',
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'center',
                margin: '0 auto 1.25rem'
              }}>
                <Icons.UtensilsCrossed size={32} />
              </div>
              <h3 style={{ margin: '0 0 0.5rem', fontSize: '1.4rem', fontWeight: 800, color: '#1E293B' }}>
                Menu is empty
              </h3>
              <p style={{ margin: '0 0 0.5rem', fontSize: '0.95rem', color: '#64748B', maxWidth: '440px', marginInline: 'auto' }}>
                {categories.length > 1 ? (
                  <>
                    Active categories from database: <strong>{categories.filter(c => c !== 'All').join(', ')}</strong>. No dishes have been added yet.
                  </>
                ) : (
                  <>There are currently no menu items or categories found in the database for <strong>{restaurantName}</strong>.</>
                )}
              </p>
              <p style={{ margin: 0, fontSize: '0.825rem', color: '#94A3B8' }}>
                Dishes added in your POS inventory will appear here immediately.
              </p>
            </div>
          ) : filteredDishes.length === 0 ? (
            <div style={{
              gridColumn: '1 / -1',
              backgroundColor: '#FFFFFF',
              borderRadius: '16px',
              padding: '3.5rem 1.5rem',
              textAlign: 'center',
              border: '1px solid #E2E8F0'
            }}>
              <Icons.UtensilsCrossed size={44} color="#CBD5E1" style={{ marginBottom: '1rem' }} />
              <h3 style={{ margin: 0, fontSize: '1.15rem', fontWeight: 800, color: '#1E293B' }}>
                No dishes matching your criteria
              </h3>
              <p style={{ margin: '0.35rem 0 1rem', fontSize: '0.85rem', color: '#64748B' }}>
                Try selecting a different category or clear the search filters.
              </p>
              <button
                onClick={() => { setActiveCategory('All'); setDietFilter('ALL'); setSearchQuery(''); }}
                style={{
                  padding: '0.6rem 1.35rem',
                  backgroundColor: '#E88219',
                  color: '#FFFFFF',
                  border: 'none',
                  borderRadius: '10px',
                  fontWeight: 700,
                  cursor: 'pointer'
                }}
              >
                View All Dishes
              </button>
            </div>
          ) : (
            filteredDishes.map(dish => (
              <div
                key={dish.id}
                style={{
                  backgroundColor: '#FFFFFF',
                  borderRadius: '18px',
                  overflow: 'hidden',
                  border: '1px solid #F1F5F9',
                  boxShadow: '0 4px 20px -2px rgba(0, 0, 0, 0.05)',
                  display: 'flex',
                  flexDirection: 'column',
                  transition: 'transform 0.2s, box-shadow 0.2s'
                }}
              >
                {/* Food Image */}
                <div style={{
                  position: 'relative',
                  width: '100%',
                  height: '180px',
                  backgroundColor: '#F8FAFC',
                  overflow: 'hidden'
                }}>
                  <DishImage
                    src={resolveDishImage(dish.name, dish.category, dish.imageUrl || dish.imageBase64, dish.imageVerificationStatus)}
                    alt={dish.name}
                    size="menu"
                    style={{ border: 'none' }}
                  />

                  {/* Chef Special Badge */}
                  {dish.isSpecial && (
                    <span style={{
                      position: 'absolute',
                      top: '12px',
                      left: '12px',
                      backgroundColor: '#E88219',
                      color: '#FFFFFF',
                      fontSize: '0.65rem',
                      fontWeight: 800,
                      textTransform: 'uppercase',
                      padding: '4px 10px',
                      borderRadius: '8px',
                      letterSpacing: '0.5px',
                      boxShadow: '0 2px 8px rgba(232, 130, 25, 0.35)'
                    }}>
                      Chef Special
                    </span>
                  )}

                  {/* Veg / Non-Veg Indicator Badge */}
                  <div style={{
                    position: 'absolute',
                    top: '12px',
                    right: '12px',
                    width: '20px',
                    height: '20px',
                    backgroundColor: '#FFFFFF',
                    borderRadius: '4px',
                    border: dish.isVeg ? '2px solid #16A34A' : '2px solid #DC2626',
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'center',
                    boxShadow: '0 2px 6px rgba(0,0,0,0.18)'
                  }}>
                    <div style={{
                      width: '9px',
                      height: '9px',
                      borderRadius: '50%',
                      backgroundColor: dish.isVeg ? '#16A34A' : '#DC2626'
                    }} />
                  </div>
                </div>

                {/* Dish Information */}
                <div style={{ padding: '1.15rem', display: 'flex', flexDirection: 'column', flex: 1 }}>
                  {/* Category Pill & Availability */}
                  <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', marginBottom: '0.35rem' }}>
                    <span style={{
                      fontSize: '0.72rem',
                      fontWeight: 700,
                      color: '#E88219',
                      backgroundColor: '#FFF7ED',
                      padding: '2px 8px',
                      borderRadius: '6px'
                    }}>
                      {dish.category}
                    </span>
                    <span style={{ fontSize: '0.72rem', fontWeight: 600, color: '#16A34A' }}>
                      ● Freshly Made
                    </span>
                  </div>

                  {/* Dish Name */}
                  <h3 style={{
                    margin: '0 0 0.35rem',
                    fontSize: '1.1rem',
                    fontWeight: 800,
                    color: '#1E293B',
                    lineHeight: 1.3
                  }}>
                    {dish.name}
                  </h3>

                  {/* Description */}
                  <p style={{
                    margin: '0 0 1rem',
                    fontSize: '0.835rem',
                    color: '#64748B',
                    lineHeight: 1.45,
                    flex: 1
                  }}>
                    {dish.description}
                  </p>

                  {/* Price Tag (BilliPoP Signature Orange) */}
                  <div style={{
                    display: 'flex',
                    alignItems: 'baseline',
                    gap: '4px',
                    paddingTop: '0.75rem',
                    borderTop: '1px solid #F1F5F9'
                  }}>
                    <span style={{ fontSize: '0.85rem', fontWeight: 700, color: '#64748B' }}>Price:</span>
                    <span style={{ fontSize: '1.35rem', fontWeight: 900, color: '#E88219' }}>
                      ₹{dish.price}
                    </span>
                  </div>
                </div>
              </div>
            ))
          )}
        </div>
      </main>

      {/* Clean Footer with BilliPoP Signature */}
      <footer style={{
        marginTop: '3rem',
        padding: '2rem 1rem',
        textAlign: 'center',
        borderTop: '1px solid #E2E8F0',
        backgroundColor: '#FFFFFF',
        color: '#64748B',
        fontSize: '0.85rem'
      }}>
        <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'center', gap: '0.5rem', marginBottom: '0.5rem' }}>
          <img
            src="/billipop_logo.jpg"
            alt="BilliPoP Logo"
            style={{ width: '24px', height: '24px', borderRadius: '50%', objectFit: 'cover' }}
          />
          <span style={{ fontWeight: 800, color: '#1E293B' }}>
            <span style={{ color: '#E88219' }}>Billi</span>PoP Restaurant ERP
          </span>
        </div>
        <p style={{ margin: 0 }}>
          Digital Restaurant Menu for <strong>{restaurantName}</strong>. All taxes and preparation as per restaurant policy.
        </p>
      </footer>
    </div>
  );
}
