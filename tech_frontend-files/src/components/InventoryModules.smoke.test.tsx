import { renderToStaticMarkup } from 'react-dom/server';
import { MemoryRouter } from 'react-router-dom';
import { makeIdempotencyKey } from '../api';
import Inventory from '../pages/restaurant/Inventory';
import RawMaterials from '../pages/restaurant/RawMaterials';
import StorageManagement from '../pages/restaurant/StorageManagement';
import RecipesProduction from '../pages/restaurant/RecipesProduction';
import VendorsProcurement from '../pages/restaurant/VendorsProcurement';
import WasteManagement from '../pages/restaurant/WasteManagement';
import InventoryReports from '../pages/restaurant/InventoryReports';
import CustomerMenu from '../pages/CustomerMenu';
import DishImage from './restaurant/DishImage';

function assert(condition: boolean, message: string): void {
  if (!condition) {
    throw new Error(`Inventory smoke assertion failed: ${message}`);
  }
}

(globalThis as any).localStorage = {
  getItem: (k: string) => {
    if (k === 'username') return 'manager@billipop.com';
    if (k === 'role') return 'Manager';
    if (k === 'token') return 'smoke-token';
    return null;
  },
  setItem: () => {},
  removeItem: () => {},
  clear: () => {},
};
(globalThis as any).sessionStorage = {
  getItem: () => null,
  setItem: () => {},
};

const k1 = makeIdempotencyKey('po');
const k2 = makeIdempotencyKey('po');
assert(k1.startsWith('po-') && k1 !== k2, 'makeIdempotencyKey must generate unique prefixed keys');

const pages: { name: string; el: React.ReactElement; expectedText: string }[] = [
  { name: 'MenuManagement', el: <Inventory />, expectedText: 'Loading Menu &amp; Inventory Intelligence...' },
  { name: 'RawMaterials', el: <RawMaterials />, expectedText: 'Raw Materials' },
  { name: 'StorageManagement', el: <StorageManagement />, expectedText: 'Storage Management' },
  { name: 'RecipesProduction', el: <RecipesProduction />, expectedText: 'Recipes &amp; Production Management' },
  { name: 'VendorsProcurement', el: <VendorsProcurement />, expectedText: 'Vendors' },
  { name: 'WasteManagement', el: <WasteManagement />, expectedText: 'Waste' },
  { name: 'InventoryReports', el: <InventoryReports />, expectedText: 'Inventory Reports &amp; Food Cost Intelligence' },
];

for (const page of pages) {
  const html = renderToStaticMarkup(<MemoryRouter>{page.el}</MemoryRouter>);
  assert(
    html.includes(page.expectedText) || html.replace(/&amp;/g, '&').includes(page.expectedText.replace(/&amp;/g, '&')),
    `Expected ${page.name} SSR output to contain "${page.expectedText}"`
  );
}

const recipesHtml = renderToStaticMarkup(
  <MemoryRouter>
    <RecipesProduction />
  </MemoryRouter>
);
for (const label of ['Operational Approved', 'Avg Gross Margin', 'Dish Recipes']) {
  assert(recipesHtml.includes(label), `Expected RecipesProduction to include "${label}"`);
}
assert(!recipesHtml.includes('Save Demo Estimates'), 'Expected no demo estimate buttons in RecipesProduction');

const reportsHtml = renderToStaticMarkup(
  <MemoryRouter>
    <InventoryReports />
  </MemoryRouter>
);
for (const label of ['Summary &amp; Branch Stock', 'Actual vs Expected', 'Food Cost &amp; Profit', 'Apply Filters', 'Export CSV']) {
  assert(reportsHtml.includes(label), `Expected InventoryReports to include "${label}"`);
}

const rawMaterialsHtml = renderToStaticMarkup(
  <MemoryRouter>
    <RawMaterials />
  </MemoryRouter>
);
for (const label of [
  '1-Click Auto-PO',
  'Purchase Order Pending',
  'Out of Stock / Missing Config',
  'Restock Suggestions / POs',
  'Reorder Config Required',
]) {
  assert(rawMaterialsHtml.includes(label), `Expected RawMaterials to include "${label}"`);
}
for (const label of ['Extract &amp; Map Ingredients', 'Bulk Configure (Top)', 'FIFO / FEFO Engine', 'Preferred Vendor', 'Suggested Purchase']) {
  assert(!rawMaterialsHtml.includes(label), `Expected RawMaterials to omit "${label}"`);
}
assert(!rawMaterialsHtml.includes('CLIENT DEMO OVERLAY') && !rawMaterialsHtml.includes('Load 10 Demo Materials'),
  'Expected no demo inventory banner/buttons in RawMaterials');

const vendorsHtml = renderToStaticMarkup(
  <MemoryRouter>
    <VendorsProcurement />
  </MemoryRouter>
);
for (const label of ['Auto-PO Low Stock', 'WhatsApp Logs', 'Goods Receiving']) {
  assert(vendorsHtml.includes(label), `Expected VendorsProcurement to include "${label}"`);
}

// DishImage component fallback & valid lazy-loaded rendering tests
const missingHtml = renderToStaticMarkup(<DishImage alt="Unknown Specialty Dish" size="card" />);
assert(missingHtml.includes('Image not available'), 'Expected missing dish image to render "Image not available"');
assert(!missingHtml.includes('<img'), 'Expected missing dish image not to render a broken <img> tag');

const brokenHtml = renderToStaticMarkup(
  <DishImage dish={{ imageBase64: 'broken-local-path', imageVerificationStatus: 'BROKEN_URL' }} alt="Broken Dish" size="card" />
);
assert(brokenHtml.includes('Image not available'), 'Expected BROKEN_URL dish to render "Image not available"');

const validImgHtml = renderToStaticMarkup(
  <DishImage dish={{ imageUrl: '/api/public/dish-images/42?v=2', imageVerificationStatus: 'VERIFIED' }} alt="Paneer Butter Masala" size="card" />
);
assert(validImgHtml.includes('<img') && validImgHtml.includes('loading="lazy"') && validImgHtml.includes('/api/public/dish-images/42?v=2'),
  'Expected verified dish image to render lazy-loaded <img> with canonical /api/public/dish-images URL');

const customerMenuHtml = renderToStaticMarkup(
  <MemoryRouter>
    <CustomerMenu />
  </MemoryRouter>
);
assert(customerMenuHtml.length > 100, 'Expected CustomerMenu SSR output to render cleanly');

console.log('InventoryModules frontend smoke test passed (all 7 inventory pages + CustomerMenu + DishImage placeholder/verified checks).');
