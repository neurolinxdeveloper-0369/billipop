import { useEffect, useState } from 'react';
import { Outlet, useNavigate, Link, useLocation } from 'react-router-dom';
import * as Icons from 'lucide-react';
import AccountSettingsModal from './AccountSettingsModal';
import { apiFetch } from '../api';

export const INVENTORY_SUBMODULES = [
  { name: "Menu Management", route: "/res-inventory", icon: "book-open" },
  { name: "Raw Materials", route: "/res-raw-materials", icon: "package" },
  { name: "Storage Management", route: "/res-storage-management", icon: "warehouse" },
  { name: "Recipes & Production", route: "/res-recipes", icon: "chef-hat" },
  { name: "Vendors & Procurement", route: "/res-vendors", icon: "truck" },
  { name: "Waste Management", route: "/res-waste", icon: "trash-2" },
  { name: "Inventory Reports", route: "/res-inventory-reports", icon: "bar-chart-2" },
];
const INVENTORY_SUB_ROUTES = INVENTORY_SUBMODULES.map(s => s.route);
const INVENTORY_ROUTE_SET = new Set(INVENTORY_SUB_ROUTES);
const INVENTORY_NAME_SET = new Set(INVENTORY_SUBMODULES.map(s => s.name.toLowerCase()));

export function normalizeSidebarMenus(rawMenus: any[]): any[] {
  if (!Array.isArray(rawMenus)) return [];
  const filtered = rawMenus
    .filter((m: any) => m && m.route !== '/res-qr-ordering' && m.name !== 'QR Ordering')
    .map((m: any) => ({ ...m }));

  const isSubmodule = (m: any) => {
    const r = (m.route || m.frontendRoute || '').trim().toLowerCase();
    const n = (m.name || '').trim().toLowerCase();
    return INVENTORY_ROUTE_SET.has(r) || INVENTORY_NAME_SET.has(n);
  };

  let invParent = filtered.find((m: any) => (m.name || '').trim().toLowerCase() === 'inventory' || m.route === '#');
  if (!invParent && filtered.some(isSubmodule)) {
    invParent = { id: 'inventory_root', name: 'Inventory', route: '#', icon: 'boxes', parentId: 0 };
    filtered.unshift(invParent);
  }

  if (invParent) {
    invParent.parentId = 0;
    filtered.forEach((m: any) => {
      if (m.id !== invParent.id && isSubmodule(m)) {
        m.parentId = invParent.id;
      }
    });
  }

  const deduped: any[] = [];
  const seenKeys = new Set<string>();
  for (const m of filtered) {
    const routeKey = (m.route || m.frontendRoute || '').trim().toLowerCase();
    const nameKey = (m.name || '').trim().toLowerCase();
    const key = routeKey && routeKey !== '#' ? `route:${routeKey}` : `name:${nameKey}`;
    if (!seenKeys.has(key)) {
      seenKeys.add(key);
      deduped.push(m);
    }
  }
  return deduped;
}

export function getInventoryChildItems(menus: any[], invMenuId: string | number): any[] {
  const items: any[] = [];
  for (const sub of INVENTORY_SUBMODULES) {
    const found = menus.find((m: any) => {
      const r = (m.route || m.frontendRoute || '').trim().toLowerCase();
      const n = (m.name || '').trim().toLowerCase();
      return r === sub.route || n === sub.name.toLowerCase();
    });
    if (found) {
      items.push({ ...found, name: sub.name, icon: found.icon || sub.icon, route: sub.route });
    }
  }
  const otherChildren = menus.filter(
    (m: any) =>
      String(m.parentId) === String(invMenuId) &&
      !items.some(c => c.id === m.id || c.route === m.route)
  );
  items.push(...otherChildren);
  return items;
}

export default function MasterLayout({ initialMenus }: { initialMenus?: any[] } = {}) {
  const [menus, setMenus] = useState<any[]>(() => (initialMenus ? normalizeSidebarMenus(initialMenus) : []));
  const [expanded, setExpanded] = useState<Record<string | number, boolean>>({});
  const [branches, setBranches] = useState<any[]>([]);
  const [activeBranchId, setActiveBranchId] = useState<string>(localStorage.getItem('activeBranchId') || 'global');
  const [showBranchMenu, setShowBranchMenu] = useState(false);
  const [showProfileMenu, setShowProfileMenu] = useState(false);
  const [showAccountSettings, setShowAccountSettings] = useState(false);
  const [isMobileMenuOpen, setIsMobileMenuOpen] = useState(false);

  const navigate = useNavigate();
  const location = useLocation();

  const getPageTitle = (pathname: string): string => {
    switch (pathname) {
      case '/res-dashboard': return 'Dashboard';
      case '/res-billing': return 'Billing';
      case '/res-inventory': return 'Menu Management';
      case '/res-raw-materials': return 'Raw Materials';
      case '/res-storage-management': return 'Storage Management';
      case '/res-recipes': return 'Recipes & Production';
      case '/res-vendors': return 'Vendors & Procurement';
      case '/res-waste': return 'Waste Management';
      case '/res-inventory-reports': return 'Inventory Reports';
      case '/res-kitchen': return 'Kitchen';
      case '/res-analytics': return 'Analytics';
      case '/res-reports': return 'Reports';
      case '/res-documents': return 'Documents';
      case '/res-staff': return 'Staff';
      case '/res-settings': return 'Settings';
      case '/res-branches': return 'Branches';
      case '/res-support': return 'Support';
      case '/res-printer': return 'Printer Canvas';
      case '/dashboard': return 'Dashboard';
      case '/clients': return 'Clients';
      case '/settings': return 'Global Settings';
      case '/approvals': return 'Approvals';
      default: return 'Previous Page';
    }
  };

  const isOrdersActive = location.pathname === '/res-orders';

  // Scroll restoration across page navigation
  useEffect(() => {
    const savedScroll = sessionStorage.getItem('pos_scroll_' + location.pathname);
    if (savedScroll) {
      const scrollVal = parseInt(savedScroll, 10);
      if (!isNaN(scrollVal)) {
        setTimeout(() => {
          const mainEl = document.querySelector('.app-main-content');
          if (mainEl) {
            mainEl.scrollTop = scrollVal;
          }
        }, 50);
      }
    }

    return () => {
      const mainEl = document.querySelector('.app-main-content');
      if (mainEl && location.pathname !== '/res-orders') {
        sessionStorage.setItem('pos_scroll_' + location.pathname, mainEl.scrollTop.toString());
      }
    };
  }, [location.pathname]);

  const handleOrdersClick = () => {
    // If already on /res-orders, switch to Tables view
    if (location.pathname === '/res-orders') {
      window.dispatchEvent(new CustomEvent('orders_nav_view', { detail: { viewMode: 'Tables' } }));
      return;
    }

    // Save current scroll position before leaving
    const mainEl = document.querySelector('.app-main-content');
    if (mainEl) {
      sessionStorage.setItem('pos_scroll_' + location.pathname, mainEl.scrollTop.toString());
    }

    const currentPath = location.pathname + location.search;
    const currentTitle = getPageTitle(location.pathname);
    sessionStorage.setItem('pos_orders_return_path', currentPath);
    sessionStorage.setItem('pos_orders_return_title', currentTitle);

    navigate('/res-orders', {
      state: {
        returnTo: currentPath,
        returnTitle: currentTitle,
        viewMode: 'Tables'
      }
    });
  };

  useEffect(() => {
    setIsMobileMenuOpen(false);
  }, [location.pathname]);

  const username = localStorage.getItem('username');
  const todayDateStr = new Date().toLocaleDateString('en-US', { weekday: 'long', year: 'numeric', month: 'long', day: 'numeric' });
  const isMasterAdmin = username === 'admin' || username === 'ceo@rollintechno.in' || username === 'neurolinxdeveloper@gmail.com' || localStorage.getItem('role') === 'Master Admin';
  const companyName = isMasterAdmin ? 'NGPL' : (localStorage.getItem('companyName') || (localStorage.getItem('industryType') === 'Restaurant' ? 'Restaurant POS' : 'Admin Portal'));
  const companyLogo = localStorage.getItem('companyLogo');

  useEffect(() => {
    if (initialMenus) {
      setMenus(normalizeSidebarMenus(initialMenus));
      return;
    }
    if (!localStorage.getItem('token')) {
      navigate('/');
      return;
    }

    if (username === 'admin' || username === 'ceo@rollintechno.in' || username === 'neurolinxdeveloper@gmail.com') {
      setMenus([
        { id: 1001, name: "Dashboard", route: "/dashboard", icon: "layout-dashboard", parentId: 0 },
        { id: 1002, name: "Clients", route: "/clients", icon: "users", parentId: 0 },
        { id: 1003, name: "Device Approvals", route: "/approvals", icon: "shield-check", parentId: 0 },
        { id: 1004, name: "Global Modules", route: "/settings", icon: "settings", parentId: 0 }
      ]);
    } else {
      apiFetch('https://api.rollintechno.in/api/menus/my-menus/' + username)
        .then(res => res.json())
        .then(data => {
          setMenus(normalizeSidebarMenus(data));
        })
        .catch(err => {
          console.error("Failed to load menus", err);
          setMenus([]);
        });
    }

    if (username !== 'admin' && username !== 'ceo@rollintechno.in' && username !== 'neurolinxdeveloper@gmail.com') {
      apiFetch('https://api.rollintechno.in/api/branches')
        .then(res => res.json())
        .then(data => {
          if (Array.isArray(data)) setBranches(data);
        })
        .catch(err => console.error(err));
    }
  }, [navigate, username]);

  // Auto-expand parent menu when current route matches parent route or any child route
  useEffect(() => {
    menus.forEach(menu => {
      const isInv = menu.name === 'Inventory' || menu.route === '/res-inventory';
      if (isInv && INVENTORY_SUB_ROUTES.includes(location.pathname)) {
        setExpanded(prev => ({ ...prev, [menu.id]: true }));
        return;
      }
      const children = menus.filter(m => String(m.parentId) === String(menu.id));
      const isCurrent = location.pathname === menu.route || children.some(c => location.pathname === c.route);
      if (isCurrent && children.length > 0) {
        setExpanded(prev => ({ ...prev, [menu.id]: true }));
      }
    });
  }, [location.pathname, menus]);

  const handleLogout = () => {
    localStorage.clear();
    navigate('/');
  };

  const getMenuOrderIndex = (m: any): number => {
    const name = (m.name || '').toLowerCase().trim();
    const route = (m.route || m.frontendRoute || '').toLowerCase().trim();

    if (route === '/dashboard') return 1;
    if (route === '/clients') return 2;
    if (route === '/approvals') return 3;
    if (route === '/settings') return 4;

    if (name === 'dashboard' || route === '/res-dashboard') return 10;
    if (name === 'orders' || route === '/res-orders') return 20;
    if (name.includes('kitchen') || name.includes('kds') || route === '/res-kitchen') return 30;
    if (name === 'inventory' || route === '/res-inventory' || route === '#') return 40;
    if (name === 'billing' || route === '/res-billing') return 50;
    if (name === 'analytics' || route === '/res-analytics') return 60;
    if (name.includes('report') || route === '/res-reports') return 70;
    if (name === 'documents' || route === '/res-documents') return 80;
    if (name === 'staff' || route === '/res-staff') return 90;
    if (name === 'support' || route === '/res-support') return 100;
    if (name.includes('printer') || route === '/res-printers') return 110;
    if (name === 'branches' || route === '/res-branches') return 120;
    if (name === 'settings' || route === '/res-settings') return 130;
    if (name.includes('qr') || route === '/res-qrordering') return 140;

    return 999;
  };

  const renderIcon = (iconName: string, name?: string) => {
    if (name === 'Inventory' || iconName === 'boxes') return <Icons.Boxes size={20} />;
    if (!iconName) return <Icons.Circle size={16} />;
    const formatted = iconName
      .split('-')
      .map(part => part.charAt(0).toUpperCase() + part.slice(1))
      .join('');
    const IconComponent = (Icons as any)[formatted] || Icons.Circle;
    return <IconComponent size={20} />;
  };

  const toggleExpand = (id: string | number) => {
    setExpanded(prev => ({ ...prev, [id]: !prev[id] }));
  };

  const seenMenuNames = new Set<string>();
  const parentMenus = menus
    .filter(m => {
      const cleanName = (m.name || '').trim().toLowerCase();
      if (INVENTORY_ROUTE_SET.has(m.route) || INVENTORY_NAME_SET.has(cleanName)) return false;
      if (m.parentId && m.parentId !== 0 && m.parentId !== '0') return false;
      if (seenMenuNames.has(cleanName)) return false;
      seenMenuNames.add(cleanName);
      return true;
    })
    .filter(m => {
      // Don't render an empty parent container menu if it has route '#' and 0 children assigned
      if (m.route === '#') {
        const hasChildren = menus.some(child => 
          (String(child.parentId) === String(m.id)) ||
          ((m.name === 'Inventory' || m.name?.toLowerCase().includes('inventory')) && 
           (INVENTORY_ROUTE_SET.has(child.route) || INVENTORY_NAME_SET.has((child.name || '').trim().toLowerCase())))
        );
        return hasChildren;
      }
      return true;
    })
    .sort((a, b) => getMenuOrderIndex(a) - getMenuOrderIndex(b));

  return (
    <div style={{ display: 'flex', height: '100vh', width: '100vw', backgroundColor: '#f9fafb', overflow: 'hidden' }}>
      {/* Mobile Drawer Backdrop */}
      {isMobileMenuOpen && (
        <div 
          className="mobile-sidebar-backdrop"
          onClick={() => setIsMobileMenuOpen(false)}
        />
      )}

      {/* Sidebar Drawer */}
      <aside className={`app-sidebar ${isMobileMenuOpen ? 'open' : ''}`}>
        <div style={{ height: '80px', display: 'flex', alignItems: 'center', justifyContent: 'space-between', padding: '0 1.25rem', borderBottom: '1px solid #f1f5f9', boxSizing: 'border-box' }}>
          <div style={{ display: 'flex', alignItems: 'center', gap: '0.75rem' }}>
            <img src="/billipop_logo.jpg" alt="BilliPoP Logo" style={{ width: '42px', height: '42px', borderRadius: '50%', objectFit: 'cover', boxShadow: '0 2px 8px rgba(232, 130, 25, 0.25)' }} />
            <div style={{ display: 'flex', flexDirection: 'column' }}>
              <div style={{ fontSize: '1.35rem', fontWeight: 800, letterSpacing: '-0.02em', lineHeight: 1.1 }}>
                <span style={{ color: '#E88219' }}>Billi</span><span style={{ color: '#1e293b' }}>PoP</span>
              </div>
              <span style={{ fontSize: '0.62rem', fontWeight: 600, color: '#E88219', letterSpacing: '0.04em', textTransform: 'uppercase' }}>
                Every Bill A Little Easier
              </span>
            </div>
          </div>

          {/* Close Button on Mobile Drawer */}
          <button
            type="button"
            className="sidebar-close-btn"
            onClick={() => setIsMobileMenuOpen(false)}
            title="Close menu"
            aria-label="Close menu"
          >
            <Icons.X size={18} />
          </button>
        </div>

        <nav style={{ flex: 1, padding: '1rem', display: 'flex', flexDirection: 'column', gap: '0.35rem', overflowY: 'auto' }}>
          {parentMenus.map((menu, index) => {
            const isInventory = menu.name === 'Inventory' || (menu.route === '/res-inventory' && (!menu.parentId || menu.parentId === 0)) || (menu.route === '#' && menu.name === 'Inventory');

            let allChildItems: any[];
            if (isInventory) {
              allChildItems = getInventoryChildItems(menus, menu.id);
            } else {
              const directChildren = menus.filter(m => String(m.parentId) === String(menu.id));
              allChildItems = [...directChildren];
              if (directChildren.length > 0 && menu.route && menu.route !== '#' && !allChildItems.some(c => c.route === menu.route)) {
                allChildItems.unshift({
                  id: `primary_${menu.id}`,
                  name: `${menu.name} Overview`,
                  route: menu.route,
                  icon: menu.icon,
                  parentId: menu.id
                });
              }
            }

            const hasChildren = allChildItems.length > 0;
            const isExpanded = !!expanded[menu.id] || (isInventory && INVENTORY_SUB_ROUTES.includes(location.pathname));

            const isParentActive = location.pathname === menu.route || allChildItems.some(c => location.pathname === c.route);
            
            return (
              <div key={menu.id || index}>
                <div style={{ display: 'flex', alignItems: 'center', width: '100%' }}>
                  <Link 
                    to={menu.route && menu.route !== '#' ? menu.route : '#'}
                    onClick={(e) => {
                      if (!menu.route || menu.route === '#') {
                        e.preventDefault();
                        toggleExpand(menu.id);
                      } else if (hasChildren) {
                        // Expand children accordion when clicking the menu
                        setExpanded(prev => ({ ...prev, [menu.id]: true }));
                        setIsMobileMenuOpen(false);
                      } else {
                        setIsMobileMenuOpen(false);
                      }
                    }}
                    style={{ 
                      flex: 1,
                      display: 'flex', alignItems: 'center', justifyContent: 'space-between', 
                      padding: '0.7rem 0.75rem', color: isParentActive ? '#E88219' : '#475569', textDecoration: 'none', 
                      borderRadius: '8px', fontWeight: isParentActive ? '700' : '500',
                      backgroundColor: (location.pathname === menu.route) ? '#FFF7ED' : 'transparent',
                      transition: 'background-color 0.15s ease'
                    }}
                    onMouseOver={e => { e.currentTarget.style.backgroundColor = '#FFF7ED'; e.currentTarget.style.color = '#E88219'; }}
                    onMouseOut={e => { 
                      if (location.pathname !== menu.route) {
                        e.currentTarget.style.backgroundColor = 'transparent'; 
                        e.currentTarget.style.color = isParentActive ? '#E88219' : '#475569'; 
                      }
                    }}
                  >
                    <div style={{ display: 'flex', alignItems: 'center', gap: '0.75rem' }}>
                      {renderIcon(menu.icon, menu.name)}
                      <span>{menu.name === 'Reports' ? 'Reports (CSV)' : menu.name}</span>
                      {hasChildren && (
                        <span style={{ backgroundColor: isParentActive ? '#FFEDD5' : '#e2e8f0', color: isParentActive ? '#C26508' : '#64748b', padding: '0.1rem 0.5rem', borderRadius: '999px', fontSize: '0.7rem', fontWeight: 700 }}>
                          {allChildItems.length}
                        </span>
                      )}
                    </div>
                  </Link>

                  {hasChildren && (
                    <button
                      type="button"
                      onClick={(e) => {
                        e.stopPropagation();
                        toggleExpand(menu.id);
                      }}
                      style={{
                        background: 'none',
                        border: 'none',
                        cursor: 'pointer',
                        padding: '0.7rem 0.5rem',
                        color: isParentActive ? '#E88219' : '#94a3b8',
                        display: 'flex',
                        alignItems: 'center',
                        justifyContent: 'center',
                        borderRadius: '6px'
                      }}
                      title={isExpanded ? 'Collapse submodules' : 'Expand submodules'}
                    >
                      {isExpanded ? <Icons.ChevronDown size={16} /> : <Icons.ChevronRight size={16} />}
                    </button>
                  )}
                </div>

                {hasChildren && isExpanded && (
                  <div style={{ display: 'flex', flexDirection: 'column', marginLeft: '1.25rem', marginTop: '0.2rem', marginBottom: '0.35rem', borderLeft: '2px solid #FED7AA', paddingLeft: '0.6rem', gap: '0.2rem' }}>
                    {allChildItems.map((child: any, cIdx: number) => {
                      const isChildActive = location.pathname === child.route;
                      return (
                        <Link
                          key={child.id || cIdx}
                          to={child.route}
                          onClick={() => setIsMobileMenuOpen(false)}
                          style={{ 
                            display: 'block', padding: '0.45rem 0.75rem', color: isChildActive ? '#E88219' : '#64748b', 
                            textDecoration: 'none', borderRadius: '6px', fontSize: '0.85rem',
                            fontWeight: isChildActive ? 700 : 400,
                            backgroundColor: isChildActive ? '#FFF7ED' : 'transparent',
                            transition: 'background-color 0.15s ease'
                          }}
                          onMouseOver={e => { e.currentTarget.style.backgroundColor = '#FFF7ED'; e.currentTarget.style.color = '#E88219'; }}
                          onMouseOut={e => { 
                            if (!isChildActive) {
                              e.currentTarget.style.backgroundColor = 'transparent'; 
                              e.currentTarget.style.color = '#64748b'; 
                            }
                          }}
                        >
                          {child.name}
                        </Link>
                      );
                    })}
                  </div>
                )}
              </div>
            );
          })}
        </nav>
      </aside>

      {/* Main Content Area */}
      <div style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column' }}>
        <header className="app-header">
          
          {/* Left Side: Hamburger Menu + Company Logo & Title */}
          <div style={{ display: 'flex', alignItems: 'center', gap: '0.75rem' }}>
            <button
              type="button"
              className="hamburger-btn"
              onClick={() => setIsMobileMenuOpen(prev => !prev)}
              title="Toggle Menu"
              aria-label="Open navigation menu"
            >
              <Icons.Menu size={22} />
            </button>

            <div className="header-company-pill" style={{ backgroundColor: 'white', padding: '0.45rem 1rem', borderRadius: '9999px', boxShadow: '0 2px 5px rgba(0,0,0,0.06)', display: 'flex', alignItems: 'center', gap: '0.6rem' }}>
              <img 
                src={companyLogo || "/billipop_logo.jpg"} 
                alt="Logo" 
                onError={(e) => { (e.currentTarget as HTMLImageElement).src = "/billipop_logo.jpg"; }}
                style={{ width: '24px', height: '24px', borderRadius: '50%', objectFit: 'cover' }} 
              />
              <span className="header-company-name" style={{ fontWeight: 800, color: '#0f172a', fontSize: '0.95rem', letterSpacing: '-0.01em', whiteSpace: 'nowrap' }}>
                {companyName || <><span style={{ color: '#E88219' }}>Billi</span><span style={{ color: '#1e293b' }}>PoP</span></>}
              </span>
            </div>
          </div>

          {/* Center Pill: Search & Filters */}
          <div className="header-search-pill" style={{ backgroundColor: 'white', padding: '0.35rem 0.5rem 0.35rem 1.25rem', borderRadius: '9999px', boxShadow: '0 4px 6px -1px rgba(0,0,0,0.08), 0 2px 4px -1px rgba(0,0,0,0.04)', display: 'flex', alignItems: 'center', width: '600px', maxWidth: '50%' }}>
            <Icons.Search size={18} color="#64748b" />
            <input 
              type="text" 
              placeholder="Search anything..." 
              style={{ border: 'none', outline: 'none', background: 'transparent', padding: '0.5rem 0.75rem', flex: 1, fontSize: '0.9rem', color: '#334155' }} 
            />
            <button style={{ background: '#f8fafc', border: '1px solid #e2e8f0', borderRadius: '9999px', width: '32px', height: '32px', display: 'flex', alignItems: 'center', justifyContent: 'center', cursor: 'pointer', color: '#475569' }} title="Filters">
              <Icons.SlidersHorizontal size={14} />
            </button>
          </div>

          <div style={{ display: 'flex', alignItems: 'center', gap: '1rem' }}>
            {/* Date Pill */}
            <div className="header-date-pill" style={{ backgroundColor: 'white', padding: '0.5rem 1.25rem', borderRadius: '9999px', boxShadow: '0 4px 6px -1px rgba(0,0,0,0.08), 0 2px 4px -1px rgba(0,0,0,0.04)', display: 'flex', alignItems: 'center', gap: '0.5rem', color: '#475569', fontSize: '0.85rem', fontWeight: 600 }}>
              <Icons.Calendar size={16} color="#64748b" />
              {todayDateStr}
            </div>

            {/* Right Pill: Profile & Notifications */}
            <div className="header-profile-pill" style={{ backgroundColor: 'white', padding: '0.25rem 0.5rem 0.25rem 1rem', borderRadius: '9999px', boxShadow: '0 4px 6px -1px rgba(0,0,0,0.08), 0 2px 4px -1px rgba(0,0,0,0.04)', display: 'flex', alignItems: 'center', gap: '1rem' }}>
              
              {/* Notification Bell */}
              <button style={{ background: 'none', border: 'none', cursor: 'pointer', position: 'relative', color: '#64748b', display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
                <Icons.Bell size={18} />
                <span style={{ position: 'absolute', top: -1, right: -1, width: 8, height: 8, backgroundColor: '#ef4444', borderRadius: '50%', border: '2px solid white' }}></span>
              </button>
              
              <div style={{ width: '1px', height: '20px', backgroundColor: '#e2e8f0' }}></div>

              {/* Branch Switcher Dropdown */}
              {branches.length > 0 && (
                <div 
                  style={{ position: 'relative', marginRight: '1rem' }}
                  onMouseEnter={() => setShowBranchMenu(true)}
                  onMouseLeave={() => setShowBranchMenu(false)}
                >
                  <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem', cursor: 'pointer', padding: '0.5rem 1rem', backgroundColor: '#f8fafc', borderRadius: '8px', border: '1px solid #e2e8f0' }}>
                    <Icons.Store size={16} color="#64748b" />
                    <span style={{ fontSize: '0.875rem', fontWeight: 600, color: '#334155' }}>
                      {activeBranchId === 'global' ? 'Global (All Branches)' : branches.find(b => b.id.toString() === activeBranchId)?.name || 'Unknown Branch'}
                    </span>
                    <Icons.ChevronDown size={14} color="#94a3b8" />
                  </div>

                  {showBranchMenu && (
                    <div style={{ position: 'absolute', top: '100%', right: 0, paddingTop: '0.5rem', width: '220px', zIndex: 50 }}>
                      <div style={{ backgroundColor: 'white', borderRadius: '12px', boxShadow: '0 20px 25px -5px rgba(0,0,0,0.15)', border: '1px solid #f1f5f9', padding: '0.5rem' }}>
                        <button 
                          onClick={() => { localStorage.setItem('activeBranchId', 'global'); setActiveBranchId('global'); window.dispatchEvent(new Event('branch_changed')); }}
                          style={{ width: '100%', padding: '0.5rem 1rem', display: 'flex', alignItems: 'center', gap: '0.5rem', background: activeBranchId === 'global' ? '#FFF7ED' : 'none', border: 'none', borderRadius: '8px', cursor: 'pointer', color: activeBranchId === 'global' ? '#E88219' : '#334155', fontSize: '0.875rem', fontWeight: 600, textAlign: 'left' }}
                        >
                          Global (All Branches)
                        </button>
                        <div style={{ height: '1px', backgroundColor: '#e2e8f0', margin: '0.25rem 0' }}></div>
                        {branches.map(b => (
                          <button 
                            key={b.id}
                            onClick={() => { localStorage.setItem('activeBranchId', b.id.toString()); setActiveBranchId(b.id.toString()); window.dispatchEvent(new Event('branch_changed')); }}
                            style={{ width: '100%', padding: '0.5rem 1rem', display: 'flex', alignItems: 'center', gap: '0.5rem', background: activeBranchId === b.id.toString() ? '#FFF7ED' : 'none', border: 'none', borderRadius: '8px', cursor: 'pointer', color: activeBranchId === b.id.toString() ? '#E88219' : '#334155', fontSize: '0.875rem', fontWeight: 600, textAlign: 'left' }}
                          >
                            {b.name}
                          </button>
                        ))}
                      </div>
                    </div>
                  )}
                </div>
              )}
              
              {/* User Profile Dropdown */}
              <div 
                style={{ position: 'relative' }}
                onClick={() => setShowProfileMenu(prev => !prev)}
                onMouseEnter={() => setShowProfileMenu(true)}
                onMouseLeave={() => setShowProfileMenu(false)}
              >
                <div style={{ display: 'flex', alignItems: 'center', gap: '0.6rem', cursor: 'pointer' }}>
                  <div className="header-user-info" style={{ display: 'flex', flexDirection: 'column', alignItems: 'flex-end', maxWidth: '120px' }}>
                    <span style={{ color: '#0f172a', fontSize: '0.82rem', fontWeight: 700, lineHeight: '1.2', whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis', width: '100%', textAlign: 'right' }}>
                      {username ? username.split('@')[0] : 'User'}
                    </span>
                    <span style={{ color: '#64748b', fontSize: '0.68rem', fontWeight: 500, lineHeight: '1.2', whiteSpace: 'nowrap' }}>
                      {localStorage.getItem('role') || 'Admin'}
                    </span>
                  </div>
                  <div style={{ width: '34px', height: '34px', borderRadius: '50%', backgroundColor: '#FFF7ED', display: 'flex', alignItems: 'center', justifyContent: 'center', color: '#E88219', fontWeight: 700, border: '1px solid #FED7AA', flexShrink: 0, fontSize: '0.85rem' }}>
                    {username ? username.charAt(0).toUpperCase() : 'U'}
                  </div>
                </div>

                {/* Dropdown Menu */}
                {showProfileMenu && (
                  <div style={{ position: 'absolute', top: '100%', right: 0, paddingTop: '0.5rem', width: '200px', zIndex: 50 }}>
                    <div style={{ backgroundColor: 'white', borderRadius: '16px', boxShadow: '0 20px 25px -5px rgba(0,0,0,0.15), 0 8px 10px -6px rgba(0,0,0,0.1)', border: '1px solid #f1f5f9', padding: '0.5rem' }}>
                      <button 
                        onClick={() => setShowAccountSettings(true)}
                        style={{ width: '100%', padding: '0.75rem 1rem', display: 'flex', alignItems: 'center', gap: '0.75rem', background: 'none', border: 'none', borderRadius: '10px', cursor: 'pointer', color: '#334155', fontSize: '0.875rem', fontWeight: 500, textAlign: 'left' }}
                        onMouseOver={e => e.currentTarget.style.backgroundColor = '#f8fafc'}
                        onMouseOut={e => e.currentTarget.style.backgroundColor = 'transparent'}
                      >
                        <Icons.Settings size={16} />
                        Account Settings
                      </button>
                      
                      <div style={{ height: '1px', backgroundColor: '#e2e8f0', margin: '0.25rem 0' }}></div>
                      
                      <button 
                        onClick={handleLogout}
                        style={{ width: '100%', padding: '0.75rem 1rem', display: 'flex', alignItems: 'center', gap: '0.75rem', background: 'none', border: 'none', borderRadius: '10px', cursor: 'pointer', color: '#ef4444', fontSize: '0.875rem', fontWeight: 500, textAlign: 'left' }}
                        onMouseOver={e => e.currentTarget.style.backgroundColor = '#fef2f2'}
                        onMouseOut={e => e.currentTarget.style.backgroundColor = 'transparent'}
                      >
                        <Icons.LogOut size={16} />
                        Logout
                      </button>
                    </div>
                  </div>
                )}
              </div>
            </div>
          </div>
        </header>
        <main className="app-main-content">
          <Outlet />
        </main>
      </div>

      {/* Persistent Floating Orders Button at Bottom Right (hidden on Orders page) */}
      {!isOrdersActive && (
        <button
          type="button"
          onClick={handleOrdersClick}
          className="floating-orders-fab"
          aria-label="Open Orders"
          title="Orders"
        >
          {/* Bold white letter "P" in center of button */}
          <span className="fab-letter-p">P</span>
        </button>
      )}

      {/* Account Settings Modal */}
      {showAccountSettings && (
        <AccountSettingsModal 
          onClose={() => setShowAccountSettings(false)} 
          username={username} 
        />
      )}
    </div>
  );
}
