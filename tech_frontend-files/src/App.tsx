import { HashRouter, Routes, Route, Navigate } from 'react-router-dom';
import Login from './components/Login';
import MasterLayout from './components/MasterLayout';
import AdminDashboard from './pages/admin/Dashboard';
import GlobalModules from './pages/admin/GlobalModules';
import ClientProvisioning from './pages/admin/ClientProvisioning';
import DeviceApprovals from './pages/admin/DeviceApprovals';
import CustomerMenu from './pages/CustomerMenu';

// Industry specific modules
import RestaurantDashboard from './pages/restaurant/Dashboard';
import PrinterCanvas from './pages/restaurant/PrinterCanvas';
import RestaurantSettings from './pages/restaurant/Settings';
import { PrinterProvider } from './context/PrinterContext';
import RestaurantOrders from './pages/restaurant/Orders';
import RestaurantInventory from './pages/restaurant/Inventory';
import RawMaterials from './pages/restaurant/RawMaterials';
import StorageManagement from './pages/restaurant/StorageManagement';
import RecipesProduction from './pages/restaurant/RecipesProduction';
import VendorsProcurement from './pages/restaurant/VendorsProcurement';
import WasteManagement from './pages/restaurant/WasteManagement';
import InventoryReports from './pages/restaurant/InventoryReports';
import RestaurantBilling from './pages/restaurant/Billing';
import Staff from './pages/restaurant/Staff';
import Analytics from './pages/restaurant/Analytics';
import Reports from './pages/restaurant/Reports';
import KitchenDisplay from './pages/restaurant/Kitchen';
import Branches from './pages/restaurant/Branches';
import Support from './pages/restaurant/Support';
import PlaceholderModule from './components/PlaceholderModule';

function App() {
  return (
    <PrinterProvider>
      <HashRouter>
        <Routes>
          <Route path="/" element={<Login />} />

          {/* Protected Routes Wrapper (renders the Sidebar + Topnav) */}
          <Route element={<MasterLayout />}>
            {/* Master Admin Routes */}
            <Route path="/dashboard" element={<AdminDashboard />} />
            <Route path="/clients" element={<ClientProvisioning />} />
            <Route path="/welcome" element={<div style={{padding: '2rem', fontSize: '1.5rem', fontWeight: 'bold'}}>Welcome to BilliPoP ERP. Your industry-specific dashboard is under construction!</div>} />
            <Route path="/settings" element={<GlobalModules />} />
            <Route path="/approvals" element={<DeviceApprovals />} />
            
            {/* Client Modules */}
            <Route path="/res-dashboard" element={<RestaurantDashboard />} />
              <Route path="/res-orders" element={<RestaurantOrders />} />
              <Route path="/res-kitchen" element={<KitchenDisplay />} />
              <Route path="/res-inventory" element={<RestaurantInventory />} />
              <Route path="/res-raw-materials" element={<RawMaterials />} />
              <Route path="/res-storage-management" element={<StorageManagement />} />
              <Route path="/res-recipes" element={<RecipesProduction />} />
              <Route path="/res-vendors" element={<VendorsProcurement />} />
              <Route path="/res-waste" element={<WasteManagement />} />
              <Route path="/res-inventory-reports" element={<InventoryReports />} />
              <Route path="/res-billing" element={<RestaurantBilling />} />
              <Route path="/res-analytics" element={<Analytics />} />
              <Route path="/res-reports" element={<Reports />} />
              <Route path="/res-documents" element={<PlaceholderModule title="Documents" iconName="FileText" description="Store compliance documents, licenses, and contracts." />} />
              <Route path="/res-staff" element={<Staff />} />
              <Route path="/res-support" element={<Support />} />
              <Route path="/res-printers" element={<PrinterCanvas />} />
              <Route path="/res-branches" element={<Branches />} />
              <Route path="/res-settings" element={<RestaurantSettings />} />
              <Route path="/hybs-dashboard" element={<PlaceholderModule title="Hybrid Dashboard" iconName="LayoutDashboard" description="Hybrid Software & Hardware Dashboard is under construction." />} />
          </Route>
          
          {/* Public Customer Ordering Digital Menu (No Auth Required) */}
          <Route path="/spicyfood" element={<CustomerMenu />} />
          <Route path="/customer-menu" element={<CustomerMenu />} />
          <Route path="/customer-menu/:slug" element={<CustomerMenu />} />
          <Route path="/:slug" element={<CustomerMenu />} />
          <Route path="*" element={<Navigate to="/" replace />} />
        </Routes>
      </HashRouter>
    </PrinterProvider>
  );
}

export default App;
