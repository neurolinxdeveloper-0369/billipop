import { renderToStaticMarkup } from 'react-dom/server';
import { MemoryRouter } from 'react-router-dom';
import MasterLayout, { INVENTORY_SUBMODULES, normalizeSidebarMenus, getInventoryChildItems } from './MasterLayout';

function assert(condition: boolean, message: string): void {
  if (!condition) {
    throw new Error(`Sidebar assertion failed: ${message}`);
  }
}

const decodeHtml = (html: string) => html.replace(/&amp;/g, '&');

// Provide minimal browser globals for SSR rendering of MasterLayout
(globalThis as any).localStorage = {
  getItem: (k: string) => {
    if (k === 'username') return 'admin@aakash.com';
    if (k === 'role') return 'Company Admin';
    if (k === 'companyName') return 'Aakash Food Spicy';
    if (k === 'token') return 'test-token';
    return null;
  },
  setItem: () => {},
  clear: () => {},
};
(globalThis as any).sessionStorage = {
  getItem: () => null,
  setItem: () => {},
};

const ALL_SEVEN_API_MENUS = [
  { id: 1, name: 'Dashboard', route: '/res-dashboard', icon: 'layout-dashboard', parentId: 0 },
  { id: 4, name: 'Inventory', route: '#', icon: 'boxes', parentId: 0 },
  { id: 5, name: 'Menu Management', route: '/res-inventory', icon: 'book-open', parentId: 4 },
  { id: 6, name: 'Raw Materials', route: '/res-raw-materials', icon: 'package', parentId: 4 },
  { id: 7, name: 'Storage Management', route: '/res-storage-management', icon: 'warehouse', parentId: 4 },
  { id: 8, name: 'Recipes & Production', route: '/res-recipes', icon: 'chef-hat', parentId: 4 },
  { id: 9, name: 'Vendors & Procurement', route: '/res-vendors', icon: 'truck', parentId: 4 },
  { id: 10, name: 'Waste Management', route: '/res-waste', icon: 'trash-2', parentId: 4 },
  { id: 11, name: 'Inventory Reports', route: '/res-inventory-reports', icon: 'bar-chart-2', parentId: 4 },
];

// 1. Render sidebar directly on /res-storage-management
const storageHtml = decodeHtml(
  renderToStaticMarkup(
    <MemoryRouter initialEntries={['/res-storage-management']}>
      <MasterLayout initialMenus={ALL_SEVEN_API_MENUS} />
    </MemoryRouter>
  )
);

const expectedLabels = INVENTORY_SUBMODULES.map((m) => m.name);
let lastIndex = -1;
for (const label of expectedLabels) {
  const idx = storageHtml.indexOf(label);
  assert(idx > -1, `Expected sidebar to render "${label}"`);
  assert(idx > lastIndex, `Expected "${label}" to appear in exact order`);
  lastIndex = idx;
}
assert(storageHtml.includes('href="/res-storage-management"'), 'Expected link to /res-storage-management');
assert(storageHtml.includes('href="/res-inventory-reports"'), 'Expected link to /res-inventory-reports');
assert(storageHtml.includes('>7<'), 'Expected dynamic Inventory badge to display 7');

// 2. Render sidebar directly on /res-inventory-reports without Inventory parent or with mismatched parentIds
const orphanedMenus = ALL_SEVEN_API_MENUS.filter((m) => m.route !== '#').map((m) => ({ ...m, parentId: 999 }));
const reportsHtml = decodeHtml(
  renderToStaticMarkup(
    <MemoryRouter initialEntries={['/res-inventory-reports']}>
      <MasterLayout initialMenus={orphanedMenus} />
    </MemoryRouter>
  )
);
for (const label of expectedLabels) {
  assert(reportsHtml.includes(label), `Orphaned parent repair should still render "${label}"`);
}
assert(reportsHtml.includes('>7<'), 'Orphaned parent repair should still compute badge 7');

// 3. Dynamic badge reflects 5 when only 5 are permitted (never hardcoded to 7)
const fiveOnlyMenus = ALL_SEVEN_API_MENUS.filter(
  (m) => m.route !== '/res-storage-management' && m.route !== '/res-inventory-reports'
);
const fiveHtml = decodeHtml(
  renderToStaticMarkup(
    <MemoryRouter initialEntries={['/res-inventory']}>
      <MasterLayout initialMenus={fiveOnlyMenus} />
    </MemoryRouter>
  )
);
assert(fiveHtml.includes('>5<'), 'Dynamic badge must display 5 when only 5 modules are permitted');

// 4. Deduplication prevents duplicate entries
const dupMenus = [...ALL_SEVEN_API_MENUS, { ...ALL_SEVEN_API_MENUS[3], id: 999 }];
const normalized = normalizeSidebarMenus(dupMenus);
const childItems = getInventoryChildItems(normalized, 4);
assert(childItems.length === 7, `Deduplication must yield exactly 7 child items, got ${childItems.length}`);

console.log('MasterLayout rendered-sidebar verification passed (all 7 modules, exact order, dynamic badge 7/5, orphan repair, deduplication).');
