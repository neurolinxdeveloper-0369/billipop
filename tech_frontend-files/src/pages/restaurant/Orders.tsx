import { useState, useEffect } from 'react';
import { useNavigate, useLocation } from 'react-router-dom';
import * as Icons from 'lucide-react';
import { apiFetch } from '../../api';
import { usePrinter } from '../../context/PrinterContext';
import {
  isTodayIST,
  formatISTDateTime,
  formatISTReceiptDateTime,
  isUnwantedTestOrder,
  purgeUnwantedOrdersFromStorage
} from '../../utils/dateUtils';
import TableSetupModal from '../../components/restaurant/TableSetupModal';
import FloorTableLayout, { type RestaurantTableData } from '../../components/restaurant/FloorTableLayout';
import DishImage from '../../components/restaurant/DishImage';
import DeliveryManagement from './DeliveryManagement';

interface Dish {
  id: number;
  name: string;
  price: number;
  category: { id: number, name: string };
  isAvailable: boolean;
  imageBase64?: string;
  imageUrl?: string | null;
  imageVerificationStatus?: string | null;
  imageSource?: string | null;
  isTodaysSpecial?: boolean;
}

interface Category {
  id: number;
  name: string;
}

interface OrderItem {
  dish: Dish;
  quantity: number;
  sentQty?: number;
  notes?: string;
}

export interface ActiveTableOrder {
  orderId: string;
  tableId: number;
  tableName: string;
  orderType: 'Dine-In' | 'Takeaway' | 'Delivery';
  items: OrderItem[];
  createdAt: string;
  status: 'Occupied' | 'Preparing';
}

export interface PlacedOrder {
  id: string | number;
  orderNumber: string;
  orderType: 'Dine-In' | 'Takeaway' | 'Delivery';
  tableName?: string;
  items: { name: string; quantity: number; price: number }[];
  totalAmount: number;
  paymentMethod?: string;
  status: string;
  notes?: string;
  orderSource?: string;
  customerName?: string;
  customerPhone?: string;
  deliveryAddress?: string;
  deliveryArea?: string;
  deliveryCity?: string;
  deliveryPostalCode?: string;
  deliveryInstructions?: string;
  deliveryStaffName?: string;
  deliveryStatus?: string;
  expectedDeliveryTime?: string;
  createdAt: string;
  isoDate?: string;
}

export interface ReservationData {
  id: string;
  customerName: string;
  phone: string;
  tableId: number;
  tableName: string;
  guests: number;
  date: string;
  time: string;
  status: 'Reserved' | 'Seated' | 'Cancelled';
  notes?: string;
  createdAt: string;
}

export default function RestaurantOrders() {
  const navigate = useNavigate();
  const location = useLocation();
  const { sendEscPos, printBill } = usePrinter();
  const [categories, setCategories] = useState<Category[]>([]);
  const [dishes, setDishes] = useState<Dish[]>([]);
  const [selectedCategory, setSelectedCategory] = useState<number | null>(null);
  const [searchQuery, setSearchQuery] = useState('');
  
  const [cart, setCart] = useState<OrderItem[]>([]);
  const [orderType, setOrderType] = useState<'Dine-In' | 'Takeaway' | 'Delivery'>('Dine-In');
  const [viewMode, setViewMode] = useState<'POS' | 'Tables' | 'Reservations' | 'Deliveries'>(() => {
    if (location.state && (location.state as any).viewMode) {
      return (location.state as any).viewMode;
    }
    return 'Tables';
  });

  useEffect(() => {
    const handleNavView = (e: any) => {
      if (e.detail?.viewMode) {
        if (viewMode !== e.detail.viewMode) {
          if (viewMode === 'Tables') {
            sessionStorage.setItem('pos_orders_previous_view_mode', 'Tables');
          }
          setViewMode(e.detail.viewMode);
        }
      }
    };
    window.addEventListener('orders_nav_view', handleNavView);
    return () => window.removeEventListener('orders_nav_view', handleNavView);
  }, [viewMode]);
  const [selectedTableId, setSelectedTableId] = useState<number | null>(null);
  const [selectedTableName, setSelectedTableName] = useState<string>('');
  const [editingTableSeats, setEditingTableSeats] = useState<number>(4);
  const [tableUpdatedSaved, setTableUpdatedSaved] = useState<boolean>(false);
  const [activeFloor, setActiveFloor] = useState<number>(1);
  const [tables, setTables] = useState<RestaurantTableData[]>([]);
  const [loadingTables, setLoadingTables] = useState<boolean>(false);
  const [isSetupModalOpen, setIsSetupModalOpen] = useState<boolean>(false);
  const [isLoading, setIsLoading] = useState(true);

  // Active table orders for incremental KOT and billing
  const [activeTableOrders, setActiveTableOrders] = useState<Record<number, ActiveTableOrder>>(() => {
    const cached = localStorage.getItem('pos_active_table_orders');
    if (cached) {
      try {
        const parsed = JSON.parse(cached);
        const clean: Record<number, ActiveTableOrder> = {};
        Object.entries(parsed).forEach(([k, v]: [string, any]) => {
          if (v && !v.isSettled && v.status !== 'Paid' && v.status !== 'Completed') {
            clean[Number(k)] = v;
          }
        });
        localStorage.setItem('pos_active_table_orders', JSON.stringify(clean));
        return clean;
      } catch (e) {}
    }
    return {};
  });

  const [settings, setSettings] = useState<any>(() => {
    const cached = localStorage.getItem('pos_store_settings');
    if (cached) {
      try {
        return JSON.parse(cached);
      } catch (e) {
        return null;
      }
    }
    return null;
  });
  const [company, setCompany] = useState<any>(null);
  const [, setRecentOrders] = useState<PlacedOrder[]>(() => {
    purgeUnwantedOrdersFromStorage();
    const cached = localStorage.getItem('pos_recent_orders');
    if (cached) {
      try {
        const parsed = JSON.parse(cached);
        if (Array.isArray(parsed)) {
          return parsed.filter(o => isTodayIST(o.isoDate || o.createdAt) && !isUnwantedTestOrder(o));
        }
      } catch (e) {
        return [];
      }
    }
    return [];
  });

  // Delivery Form State
  const [deliveryCustomerName, setDeliveryCustomerName] = useState('');
  const [deliveryCustomerPhone, setDeliveryCustomerPhone] = useState('');
  const [deliveryAddress, setDeliveryAddress] = useState('');
  const [deliveryArea, setDeliveryArea] = useState('');
  const [deliveryCity, setDeliveryCity] = useState('');
  const [deliveryPostalCode, setDeliveryPostalCode] = useState('');
  const [deliveryInstructions, setDeliveryInstructions] = useState('');
  const [deliveryStaffId, setDeliveryStaffId] = useState<string>('');
  const [deliveryPrepMinutes, setDeliveryPrepMinutes] = useState<number>(20);
  const [deliveryDurationMinutes, setDeliveryDurationMinutes] = useState<number>(30);
  const [isDeliveryModalOpen, setIsDeliveryModalOpen] = useState(false);
  const [deliveryError, setDeliveryError] = useState('');
  const [staffList, setStaffList] = useState<any[]>([]);
  const [activeDeliveryCount, setActiveDeliveryCount] = useState<number>(0);

  // Modals & Order State
  const [showCheckout, setShowCheckout] = useState(false);
  const [paymentMethod, setPaymentMethod] = useState<'Cash' | 'UPI' | 'Card'>('UPI');
  const [isSeedingMenu, setIsSeedingMenu] = useState(false);
  const [orderToast, setOrderToast] = useState<{ message: string; type: 'success' | 'error' } | null>(null);
  const [resumedOrderId, setResumedOrderId] = useState<string | null>(null);
  const [resumedOrderCreatedAt, setResumedOrderCreatedAt] = useState<string | null>(null);

  // Dedicated Settle & Complete Payment Modal State
  const [showSettleModal, setShowSettleModal] = useState(false);
  const [settlePaymentMode, setSettlePaymentMode] = useState<'Cash' | 'UPI' | 'Card' | 'Split'>('UPI');
  const [splitCash, setSplitCash] = useState<string>('');
  const [splitUpi, setSplitUpi] = useState<string>('');
  const [splitCard, setSplitCard] = useState<string>('');
  const [cashTendered, setCashTendered] = useState<string>('');
  const [autoPrintReceiptOnSettle, setAutoPrintReceiptOnSettle] = useState<boolean>(false);

  // Reservations State
  const [reservations, setReservations] = useState<ReservationData[]>(() => {
    const cached = localStorage.getItem('restaurant_reservations');
    if (cached) {
      try {
        return JSON.parse(cached);
      } catch (e) {
        return [];
      }
    }
    return [];
  });

  const [isReservationModalOpen, setIsReservationModalOpen] = useState(false);
  const [reservationFilter, setReservationFilter] = useState<'Today' | 'Upcoming' | 'All'>('Today');

  // Reservation Form State
  const [resCustomerName, setResCustomerName] = useState('');
  const [resPhone, setResPhone] = useState('');
  const [resTableId, setResTableId] = useState<number | null>(null);
  const [resGuests, setResGuests] = useState<number>(2);
  const [resDate, setResDate] = useState<string>(() => new Date().toISOString().split('T')[0]);
  const [resTime, setResTime] = useState<string>(() => {
    const d = new Date();
    d.setMinutes(d.getMinutes() + 30);
    return d.toTimeString().substring(0, 5);
  });
  const [resNotes, setResNotes] = useState('');
  const [resError, setResError] = useState('');

  const openNewReservationModal = (preselectedTableId?: number) => {
    const todayStr = new Date().toISOString().split('T')[0];
    setResCustomerName('');
    setResPhone('');
    setResGuests(2);
    setResDate(todayStr);
    const d = new Date();
    d.setMinutes(d.getMinutes() + 30);
    setResTime(d.toTimeString().substring(0, 5));
    setResNotes('');
    setResError('');

    if (preselectedTableId) {
      setResTableId(preselectedTableId);
    } else if (tables.length > 0) {
      const freeTable = tables.find(t => t.status === 'Free') || tables[0];
      setResTableId(freeTable.id);
    } else {
      setResTableId(null);
    }
    setIsReservationModalOpen(true);
  };

  const handleCreateReservation = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!resCustomerName.trim()) {
      setResError('Please enter customer name.');
      return;
    }
    if (!resPhone.trim()) {
      setResError('Please enter phone number.');
      return;
    }
    if (!resTableId) {
      setResError('Please select a table.');
      return;
    }

    const selectedTable = tables.find(t => t.id === resTableId);
    const tableName = selectedTable ? selectedTable.tableName : `Table ${resTableId}`;

    const newRes: ReservationData = {
      id: `res_${Date.now()}`,
      customerName: resCustomerName.trim(),
      phone: resPhone.trim(),
      tableId: resTableId,
      tableName,
      guests: Number(resGuests) || 2,
      date: resDate,
      time: resTime,
      status: 'Reserved',
      notes: resNotes.trim(),
      createdAt: new Date().toISOString()
    };

    // If reservation is for TODAY, immediately update the table status to 'Reserved'
    const todayStr = new Date().toISOString().split('T')[0];
    if (resDate === todayStr) {
      if (!(await handleTableStatusChange(resTableId, 'Reserved'))) return;
    }

    const updated = [newRes, ...reservations];
    setReservations(updated);
    localStorage.setItem('restaurant_reservations', JSON.stringify(updated));

    setIsReservationModalOpen(false);
  };

  const handleSeatReservation = async (res: ReservationData) => {
    if (!(await handleTableStatusChange(res.tableId, 'Occupied'))) return;
    const updated = reservations.map(r => r.id === res.id ? { ...r, status: 'Seated' as const } : r);
    setReservations(updated);
    localStorage.setItem('restaurant_reservations', JSON.stringify(updated));

    setSelectedTableId(res.tableId);
    setSelectedTableName(res.tableName);
    setOrderType('Dine-In');
    setViewMode('POS');
  };

  const handleCancelReservation = async (res: ReservationData) => {
    const table = tables.find(t => t.id === res.tableId);
    if (table && table.status === 'Reserved') {
      if (!(await handleTableStatusChange(res.tableId, 'Free'))) return;
    }

    const updated = reservations.map(r => r.id === res.id ? { ...r, status: 'Cancelled' as const } : r);
    setReservations(updated);
    localStorage.setItem('restaurant_reservations', JSON.stringify(updated));
  };

  const loadFloorTables = async (floorNum: number) => {
    setLoadingTables(true);
    try {
      const res = await apiFetch(`https://api.rollintechno.in/api/pos/tables?floor=${floorNum}`);
      if (res.ok) {
        let data: RestaurantTableData[] = await res.json();
        
        // Auto-configure from Company provisioning if empty on Floor 1
        if (data.length === 0 && floorNum === 1) {
          try {
            const compRes = await apiFetch('https://api.rollintechno.in/api/settings/my-company');
            if (compRes.ok) {
              const compData = await compRes.json();
              if (compData.totalTables && compData.totalTables > 0) {
                const autoTables = Array.from({ length: compData.totalTables }, (_, idx) => ({
                  capacity: 4,
                  tableName: `Table ${idx + 1}`,
                  position: idx + 1
                }));
                
                // Save them via API directly so it persists
                const confRes = await apiFetch('https://api.rollintechno.in/api/pos/tables/configure', {
                  method: 'POST',
                  headers: { 'Content-Type': 'application/json' },
                  body: JSON.stringify({ floor: 1, tables: autoTables })
                });
                if (confRes.ok) {
                  data = await confRes.json();
                }
              }
            }
          } catch (e) {
            console.error('Failed to auto-configure tables', e);
          }
        }
        
        // Overlay active table orders to ensure occupied status is strictly maintained
        let activeOrdersMap: any = {};
        try {
          const cachedActiveOrders = localStorage.getItem('pos_active_table_orders');
          if (cachedActiveOrders) activeOrdersMap = JSON.parse(cachedActiveOrders);
        } catch (e) {}

        const isTableOccupied = (t: RestaurantTableData, cleanName: string) => {
          if (t.status === 'Occupied') return true;
          if (activeOrdersMap[t.id] || activeOrdersMap[Number(t.id)]) return true;
          return Object.values(activeOrdersMap).some((o: any) => o?.tableId === t.id || o?.tableName === cleanName || o?.tableName === t.tableName);
        };

        // Sanitize any 'Unmapped Table' or missing tableName & preserve Occupied status
        data = data.map((t, idx) => {
          const isUnmapped = !t.tableName || t.tableName.trim().toLowerCase().includes('unmapped');
          const cleanName = isUnmapped ? `Table ${t.position || (idx + 1)}` : t.tableName;
          return {
            ...t,
            tableName: cleanName,
            status: isTableOccupied(t, cleanName) ? 'Occupied' : (t.status || 'Free')
          };
        });

        setTables(data);
        localStorage.setItem(`floor_tables_${floorNum}`, JSON.stringify(data));
      } else {
        const cached = localStorage.getItem(`floor_tables_${floorNum}`);
        if (cached) {
          let activeOrdersMap: any = {};
          try {
            const cachedActiveOrders = localStorage.getItem('pos_active_table_orders');
            if (cachedActiveOrders) activeOrdersMap = JSON.parse(cachedActiveOrders);
          } catch (e) {}

          const parsed: RestaurantTableData[] = JSON.parse(cached);
          const sanitized = parsed.map((t, idx) => {
            const isUnmapped = !t.tableName || t.tableName.trim().toLowerCase().includes('unmapped');
            const cleanName = isUnmapped ? `Table ${t.position || (idx + 1)}` : t.tableName;
            const hasOrder = t.status === 'Occupied' ||
              Boolean(activeOrdersMap[t.id]) ||
              Boolean(activeOrdersMap[Number(t.id)]) ||
              Object.values(activeOrdersMap).some((o: any) => o?.tableId === t.id || o?.tableName === cleanName || o?.tableName === t.tableName);
            return {
              ...t,
              tableName: cleanName,
              status: hasOrder ? 'Occupied' : (t.status || 'Free')
            };
          });
          setTables(sanitized);
        } else {
          setTables([]);
        }
      }
    } catch (err) {
      console.warn('Network error loading floor tables, using cache if available', err);
      const cached = localStorage.getItem(`floor_tables_${floorNum}`);
      if (cached) {
        let activeOrdersMap: any = {};
        try {
          const cachedActiveOrders = localStorage.getItem('pos_active_table_orders');
          if (cachedActiveOrders) activeOrdersMap = JSON.parse(cachedActiveOrders);
        } catch (e) {}

        const parsed: RestaurantTableData[] = JSON.parse(cached);
        const sanitized = parsed.map((t, idx) => {
          const isUnmapped = !t.tableName || t.tableName.trim().toLowerCase().includes('unmapped');
          const cleanName = isUnmapped ? `Table ${t.position || (idx + 1)}` : t.tableName;
          const hasOrder = t.status === 'Occupied' ||
            Boolean(activeOrdersMap[t.id]) ||
            Boolean(activeOrdersMap[Number(t.id)]) ||
            Object.values(activeOrdersMap).some((o: any) => o?.tableId === t.id || o?.tableName === cleanName || o?.tableName === t.tableName);
          return {
            ...t,
            tableName: cleanName,
            status: hasOrder ? 'Occupied' : (t.status || 'Free')
          };
        });
        setTables(sanitized);
      } else {
        setTables([]);
      }
    } finally {
      setLoadingTables(false);
    }
  };

  useEffect(() => {
    loadFloorTables(activeFloor);

    const refreshTables = () => { void loadFloorTables(activeFloor); };
    const handleBranchChange = () => {
      setSelectedTableId(null);
      setSelectedTableName('');
      refreshTables();
    };
    window.addEventListener('focus', refreshTables);
    window.addEventListener('branch_changed', handleBranchChange);
    return () => {
      window.removeEventListener('focus', refreshTables);
      window.removeEventListener('branch_changed', handleBranchChange);
    };
  }, [viewMode, activeFloor]);

  const handleSaveTableConfig = async (floor: number, newTables: { capacity: number }[]) => {
    try {
      const res = await apiFetch('https://api.rollintechno.in/api/pos/tables/configure', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ floor, tables: newTables })
      });
      if (res.ok) {
        const saved: RestaurantTableData[] = await res.json();
        setActiveFloor(floor);
        setTables(saved);
        localStorage.setItem(`floor_tables_${floor}`, JSON.stringify(saved));
      } else {
        const fallbackTables: RestaurantTableData[] = newTables.map((t, idx) => ({
          id: Date.now() + idx,
          tableName: `Table ${idx + 1}`,
          capacity: t.capacity,
          floor: floor,
          position: idx + 1,
          status: 'Free'
        }));
        setActiveFloor(floor);
        setTables(fallbackTables);
        localStorage.setItem(`floor_tables_${floor}`, JSON.stringify(fallbackTables));
      }
    } catch (err) {
      console.error('Error saving table configuration, saving locally', err);
      const fallbackTables: RestaurantTableData[] = newTables.map((t, idx) => ({
        id: Date.now() + idx,
        tableName: `Table ${idx + 1}`,
        capacity: t.capacity,
        floor: floor,
        position: idx + 1,
        status: 'Free'
      }));
      setActiveFloor(floor);
      setTables(fallbackTables);
      localStorage.setItem(`floor_tables_${floor}`, JSON.stringify(fallbackTables));
    }
  };

  const handleTableStatusChange = async (tableId: number, newStatus: string) => {
    if (newStatus === 'Free') {
      const activeOrder = activeTableOrders ? activeTableOrders[tableId] : null;
      const isSettled = (activeOrder as any)?.isSettled || (activeOrder as any)?.status === 'Paid' || (activeOrder as any)?.status === 'Completed';
      if (!isSettled) {
        const activeItems = activeOrder?.items || [];
        const activeTotal = (activeOrder as any)?.totalAmount || (activeOrder as any)?.total || 0;
        if (activeItems.length > 0 || activeTotal > 0) {
          alert('Cannot mark table as free without bill settlement and payment. Please settle and complete payment first.');
          return false;
        }
      }
    }
    try {
      const res = await apiFetch(`https://api.rollintechno.in/api/pos/tables/${tableId}/status`, {
        method: 'PUT',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ status: newStatus })
      });
      if (!res.ok) {
        const error = await res.json().catch(() => ({}));
        throw new Error(error.message || `Could not update table (${res.status})`);
      }
      const savedTable: RestaurantTableData = await res.json();
      setTables(prev => {
        const updated = prev.map(t => t.id === tableId ? { ...t, ...savedTable } : t);
        localStorage.setItem(`floor_tables_${activeFloor}`, JSON.stringify(updated));
        return updated;
      });
      if (selectedTableId === tableId && savedTable.status === 'Reserved') {
        setSelectedTableId(null);
        setSelectedTableName('');
      }
      if (newStatus === 'Free') {
        setActiveTableOrders(prev => {
          const copy = { ...prev };
          delete copy[tableId];
          localStorage.setItem('pos_active_table_orders', JSON.stringify(copy));
          return copy;
        });
        if (selectedTableId === tableId) {
          setCart([]);
        }
      }
      window.dispatchEvent(new CustomEvent('billipop_table_status_changed', { detail: { tableId, status: newStatus } }));
      window.dispatchEvent(new Event('storage'));
      return true;
    } catch (e: any) {
      console.warn('Could not persist status change to API', e);
      if (newStatus === 'Free') {
        alert(e?.message || 'Cannot mark table as Free: Table has an active order that must be settled and paid first.');
        return false;
      }
      setTables(prev => {
        const updated = prev.map(t => t.id === tableId ? { ...t, status: newStatus } : t);
        localStorage.setItem(`floor_tables_${activeFloor}`, JSON.stringify(updated));
        return updated;
      });
      if (newStatus === 'Free') {
        setActiveTableOrders(prev => {
          const copy = { ...prev };
          delete copy[tableId];
          localStorage.setItem('pos_active_table_orders', JSON.stringify(copy));
          return copy;
        });
        if (selectedTableId === tableId) {
          setCart([]);
        }
      }
      window.dispatchEvent(new CustomEvent('billipop_table_status_changed', { detail: { tableId, status: newStatus } }));
      window.dispatchEvent(new Event('storage'));
      return false;
    }
  };

  const handleClearTableSession = async (tableId: number | null, tableName?: string) => {
    if (!tableId && !tableName) return;
    const targetTable = tables.find(t => t.id === tableId || t.tableName === tableName || `Table ${t.position}` === tableName);
    const targetId = targetTable?.id || tableId;
    const targetName = targetTable?.tableName || tableName || `Table ${targetId}`;

    setActiveTableOrders(prev => {
      const copy = { ...prev };
      if (targetId) delete copy[targetId];
      if (targetTable?.id) delete copy[targetTable.id];
      Object.keys(copy).forEach(k => {
        const entry = copy[Number(k)];
        if (entry && (entry.tableId === targetId || entry.tableName === targetName || (targetTable && entry.tableName === targetTable.tableName))) {
          delete copy[Number(k)];
        }
      });
      localStorage.setItem('pos_active_table_orders', JSON.stringify(copy));
      return copy;
    });

    setTables(prev => {
      const updated = prev.map(t => (t.id === targetId || t.tableName === targetName) ? { ...t, status: 'Free' } : t);
      localStorage.setItem(`floor_tables_${activeFloor}`, JSON.stringify(updated));
      return updated;
    });

    for (let f = 1; f <= 10; f++) {
      try {
        const raw = localStorage.getItem(`floor_tables_${f}`);
        if (raw) {
          const parsed = JSON.parse(raw);
          if (Array.isArray(parsed)) {
            const up = parsed.map((t: any) => (t.id === targetId || t.tableName === targetName) ? { ...t, status: 'Free' } : t);
            localStorage.setItem(`floor_tables_${f}`, JSON.stringify(up));
          }
        }
      } catch {}
    }

    if (selectedTableId === targetId || selectedTableName === targetName) {
      setCart([]);
      setResumedOrderId(null);
      setResumedOrderCreatedAt(null);
    }

    if (targetId) {
      apiFetch(`https://api.rollintechno.in/api/pos/tables/${targetId}/status`, {
        method: 'PUT',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ status: 'Free' })
      }).catch(() => {});

      apiFetch(`https://api.rollintechno.in/api/pos/orders/active-tables/${targetId}`, {
        method: 'DELETE'
      }).catch(() => {});
    }

    window.dispatchEvent(new CustomEvent('billipop_table_status_changed', { detail: { tableId: targetId, status: 'Free' } }));
    window.dispatchEvent(new Event('storage'));

    setOrderToast({
      message: `${targetName} session cleared and table is now Free!`,
      type: 'success'
    });
    setTimeout(() => setOrderToast(null), 3000);
  };

  const handleUpdateTableCapacity = async (tableId: number, capacity: number, tableName?: string) => {
    try {
      const payload: any = { capacity };
      if (tableName) payload.tableName = tableName;
      await apiFetch(`https://api.rollintechno.in/api/pos/tables/${tableId}`, {
        method: 'PUT',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(payload)
      });
    } catch (e) {
      console.warn('Could not update table to API', e);
    }
    setTables(prev => {
      const updated = prev.map(t => t.id === tableId ? { ...t, capacity, ...(tableName ? { tableName } : {}) } : t);
      localStorage.setItem(`floor_tables_${activeFloor}`, JSON.stringify(updated));
      return updated;
    });
    if (tableName) setSelectedTableName(tableName);
  };

  const handleSelectTable = (table: RestaurantTableData) => {
    setSelectedTableId(table.id);
    const isUnmapped = !table.tableName || table.tableName.trim().toLowerCase().includes('unmapped');
    const cleanName = isUnmapped ? `Table ${table.position || 1}` : table.tableName;
    setSelectedTableName(cleanName);
    setEditingTableSeats(table.capacity || 4);
    setTableUpdatedSaved(false);
    setOrderType('Dine-In');

    // Auto-load active order for this table if any (Continuous dining session)
    const existing = activeTableOrders[table.id] ||
      activeTableOrders[Number(table.id)] ||
      activeTableOrders[String(table.id) as any] ||
      Object.values(activeTableOrders).find(o => o.tableId === table.id || o.tableName === cleanName || o.tableName === table.tableName);

    if (existing && existing.items && existing.items.length > 0) {
      setCart(existing.items);
      setResumedOrderId(existing.orderId);
      setResumedOrderCreatedAt(existing.createdAt);
    } else {
      setCart([]);
      setResumedOrderId(null);
      setResumedOrderCreatedAt(null);
    }
  };

  useEffect(() => {
    Promise.all([
      apiFetch('https://api.rollintechno.in/api/pos/categories').then(res => res.json()),
      apiFetch('https://api.rollintechno.in/api/pos/dishes').then(res => res.json()),
      apiFetch('https://api.rollintechno.in/api/settings').then(res => res.json()),
      apiFetch('https://api.rollintechno.in/api/settings/my-company').then(res => res.ok ? res.json() : null),
      apiFetch('https://api.rollintechno.in/api/staff/employees').then(res => res.ok ? res.json() : []).catch(() => [])
    ]).then(([cats, items, sets, comp, staff]) => {
      setCategories(Array.isArray(cats) ? cats : []);
      setDishes(Array.isArray(items) ? items : []);
      if (Array.isArray(cats) && cats.length > 0) localStorage.setItem('pos_cached_categories', JSON.stringify(cats));
      if (Array.isArray(items) && items.length > 0) localStorage.setItem('pos_cached_dishes', JSON.stringify(items));
      if (comp) localStorage.setItem('pos_company_info', JSON.stringify({ name: comp.name, logo: comp.logoBase64 }));
      if (sets) {
        const cached = localStorage.getItem('pos_store_settings');
        let merged = sets;
        if (cached) {
          try {
            const cachedObj = JSON.parse(cached);
            merged = { ...sets, ...cachedObj };
          } catch (e) {}
        }
        setSettings(merged);
        localStorage.setItem('pos_store_settings', JSON.stringify(merged));
      }
      if (comp) setCompany(comp);
      if (Array.isArray(staff)) setStaffList(staff.filter((s: any) => s.isActive !== false));
      setIsLoading(false);
    }).catch(err => {
      console.error(err);
      setIsLoading(false);
    });

    const handleSettingsUpdate = (e?: any) => {
      const cached = localStorage.getItem('pos_store_settings');
      if (cached) {
        try {
          const parsed = JSON.parse(cached);
          setSettings(parsed);
        } catch (err) {}
      } else if (e?.detail) {
        setSettings(e.detail);
      }
    };
    window.addEventListener('store_settings_updated', handleSettingsUpdate);
    window.addEventListener('storage', handleSettingsUpdate);

    const fetchRecentOrders = () => {
      apiFetch('https://api.rollintechno.in/api/pos/orders/recent')
        .then(res => res.json())
        .then(data => {
          if (Array.isArray(data)) {
            const todayOrders = data.filter((o: any) => o.status !== 'Parked' && isTodayIST(o.createdAt) && !isUnwantedTestOrder(o));
            const mapped: PlacedOrder[] = todayOrders.map((o: any) => ({
              id: o.id,
              orderNumber: o.orderNumber,
              orderType: (o.orderType as any) || 'Dine-In',
              tableName: o.restaurantTable?.tableName,
              items: o.items ? o.items.map((it: any) => ({
                name: it.dish?.name || it.dishName || 'Dish Item',
                quantity: it.quantity || 1,
                price: it.price || 0
              })) : [],
              totalAmount: o.totalAmount || 0,
              paymentMethod: o.paymentMethod || 'UPI',
              status: o.status || 'Completed',
              notes: o.notes,
              orderSource: o.orderSource,
              customerName: o.customerName,
              customerPhone: o.customerPhone,
              deliveryAddress: o.deliveryAddress,
              deliveryArea: o.deliveryArea,
              deliveryCity: o.deliveryCity,
              deliveryPostalCode: o.deliveryPostalCode,
              deliveryInstructions: o.deliveryInstructions,
              deliveryStaffName: o.deliveryStaffName,
              deliveryStatus: o.deliveryStatus,
              expectedDeliveryTime: o.expectedDeliveryTime,
              createdAt: formatISTDateTime(o.createdAt),
              isoDate: o.createdAt
            }));
            setRecentOrders(mapped.slice(0, 5));
            localStorage.setItem('pos_recent_orders', JSON.stringify(mapped.slice(0, 5)));
          }
        })
        .catch(() => {});

      // Sync persistent active table orders from backend
      apiFetch('https://api.rollintechno.in/api/pos/orders/active-tables')
        .then(res => res.ok ? res.json() : [])
        .then(parked => {
          if (Array.isArray(parked) && parked.length > 0) {
            setActiveTableOrders(prev => {
              const updated = { ...prev };
              parked.forEach((p: any) => {
                const tblId = p.restaurantTable?.id;
                if (tblId && !updated[tblId]) {
                  updated[tblId] = {
                    orderId: p.orderNumber,
                    tableId: tblId,
                    tableName: p.restaurantTable?.tableName || `Table ${tblId}`,
                    orderType: 'Dine-In',
                    createdAt: p.createdAt,
                    items: (p.items || []).map((it: any) => ({
                      dish: it.dish || { id: it.dishId, name: it.dishName || 'Dish', price: it.price || 0, isAvailable: true, category: { id: 1, name: 'General' } },
                      quantity: it.quantity || 1,
                      sentQty: it.quantity || 1
                    })),
                    status: 'Occupied'
                  };
                }
              });
              localStorage.setItem('pos_active_table_orders', JSON.stringify(updated));
              return updated;
            });

            // Ensure all tables with parked orders stay Occupied in tables state and localStorage
            const parkedTableIds = new Set(parked.map((p: any) => p.restaurantTable?.id).filter(Boolean));
            setTables(prev => {
              const updated = prev.map(t => parkedTableIds.has(t.id) ? { ...t, status: 'Occupied' } : t);
              localStorage.setItem(`floor_tables_${activeFloor}`, JSON.stringify(updated));
              return updated;
            });
          }
        })
        .catch(() => {});

      // Sync active delivery count
      apiFetch('https://api.rollintechno.in/api/pos/orders/deliveries')
        .then(res => res.ok ? res.json() : [])
        .then(delivs => {
          if (Array.isArray(delivs)) {
            const active = delivs.filter(d => d.deliveryStatus !== 'Delivered' && d.deliveryStatus !== 'Cancelled').length;
            setActiveDeliveryCount(active);
          }
        })
        .catch(() => {});
    };

    fetchRecentOrders();
    const interval = setInterval(fetchRecentOrders, 8000);
    return () => {
      clearInterval(interval);
      window.removeEventListener('store_settings_updated', handleSettingsUpdate);
      window.removeEventListener('storage', handleSettingsUpdate);
    };
  }, []);

  const addToCart = (dish: Dish, qty: number = 1) => {
    setCart(prev => {
      const existing = prev.find(item => item.dish.id === dish.id);
      if (existing) {
        return prev.map(item => item.dish.id === dish.id ? { ...item, quantity: item.quantity + qty } : item);
      }
      return [...prev, { dish, quantity: qty, sentQty: 0 }];
    });
  };

  const handleDishClick = (dish: Dish, inCartQty: number) => {
    if (!dish.isAvailable) return;
    if (inCartQty === 0) {
      addToCart(dish, 1);
    }
  };

  const handleSeedSampleMenu = async () => {
    setIsSeedingMenu(true);
    try {
      const sampleCats = [
        { name: "Starters & Fast Food" },
        { name: "Main Course" },
        { name: "Beverages" }
      ];

      const createdCats: any[] = [];
      for (const cat of sampleCats) {
        try {
          const res = await apiFetch('https://api.rollintechno.in/api/pos/categories', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(cat)
          });
          if (res.ok) {
            const data = await res.json();
            createdCats.push(data);
          }
        } catch (e) {}
      }

      const cat1Id = createdCats[0]?.id || 1;
      const cat2Id = createdCats[1]?.id || 2;
      const cat3Id = createdCats[2]?.id || 3;

      const sampleDishes = [
        { name: "Margherita Pizza", price: 280, categoryId: cat1Id, isAvailable: true },
        { name: "Crispy French Fries", price: 140, categoryId: cat1Id, isAvailable: true },
        { name: "Paneer Butter Masala", price: 260, categoryId: cat2Id, isAvailable: true },
        { name: "Butter Chicken", price: 340, categoryId: cat2Id, isAvailable: true },
        { name: "Veg Dum Biryani", price: 220, categoryId: cat2Id, isAvailable: true },
        { name: "Butter Garlic Naan", price: 60, categoryId: cat2Id, isAvailable: true },
        { name: "Iced Cold Coffee", price: 120, categoryId: cat3Id, isAvailable: true },
        { name: "Fresh Mint Mojito", price: 130, categoryId: cat3Id, isAvailable: true }
      ];

      const createdDishes: any[] = [];
      for (const dish of sampleDishes) {
        try {
          const res = await apiFetch('https://api.rollintechno.in/api/pos/dishes', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(dish)
          });
          if (res.ok) {
            const data = await res.json();
            createdDishes.push(data);
          }
        } catch (e) {}
      }

      if (createdDishes.length > 0) {
        setCategories(createdCats.length > 0 ? createdCats : sampleCats.map((c, i) => ({ id: i + 1, name: c.name })));
        setDishes(createdDishes);
      } else {
        const localCats = sampleCats.map((c, i) => ({ id: i + 1, name: c.name }));
        const localDishes = sampleDishes.map((d, i) => ({ id: i + 1, ...d, category: { id: d.categoryId, name: localCats.find(c => c.id === d.categoryId)?.name || 'General' } }));
        setCategories(localCats);
        setDishes(localDishes);
      }

      setOrderToast({ message: "Sample menu loaded successfully! Tap any dish to order.", type: "success" });
      setTimeout(() => setOrderToast(null), 4000);
    } catch (e: any) {
      console.error("Error seeding sample menu:", e);
      setOrderToast({ message: "Could not load sample menu", type: "error" });
      setTimeout(() => setOrderToast(null), 4000);
    } finally {
      setIsSeedingMenu(false);
    }
  };

  const updateQuantity = (id: number, delta: number) => {
    setCart(prev =>
      prev
        .map(item => {
          if (item.dish.id === id) {
            const newQ = item.quantity + delta;
            return newQ > 0 ? { ...item, quantity: newQ } : null;
          }
          return item;
        })
        .filter(Boolean) as OrderItem[]
    );
  };

  const removeFromCart = (id: number) => {
    setCart(prev => prev.filter(item => item.dish.id !== id));
  };

  const clearCart = () => {
    setCart([]);
  };

  const rasterizeImage = async (base64Str: string): Promise<Uint8Array> => {
    return new Promise((resolve) => {
      const img = new Image();
      img.onload = () => {
        const canvas = document.createElement('canvas');
        const ctx = canvas.getContext('2d');
        if (!ctx) { resolve(new Uint8Array(0)); return; }
        
        let width = img.width;
        let height = img.height;
        if (width > 200) {
          height = Math.floor(height * (200 / width));
          width = 200;
        }
        width = Math.floor(width / 8) * 8; 
        
        canvas.width = width;
        canvas.height = height;
        
        ctx.fillStyle = '#FFFFFF';
        ctx.fillRect(0, 0, width, height);
        ctx.drawImage(img, 0, 0, width, height);
        
        const imgData = ctx.getImageData(0, 0, width, height);
        const pixels = imgData.data;
        
        const xL = (width / 8) % 256;
        const xH = Math.floor((width / 8) / 256);
        const yL = height % 256;
        const yH = Math.floor(height / 256);
        
        const dataLength = (width / 8) * height;
        const buffer = new Uint8Array(8 + dataLength);
        
        buffer[0] = 0x1d; buffer[1] = 0x76; buffer[2] = 0x30; buffer[3] = 0x00;
        buffer[4] = xL; buffer[5] = xH; buffer[6] = yL; buffer[7] = yH;
        
        let offset = 8;
        for (let y = 0; y < height; y++) {
          for (let x = 0; x < width; x += 8) {
            let b = 0;
            for (let bit = 0; bit < 8; bit++) {
              const idx = (y * width + (x + bit)) * 4;
              const brightness = (pixels[idx] + pixels[idx+1] + pixels[idx+2]) / 3;
              if (brightness < 128) {
                b |= (1 << (7 - bit));
              }
            }
            buffer[offset++] = b;
          }
        }
        resolve(buffer);
      };
      img.onerror = () => resolve(new Uint8Array(0));
      img.src = base64Str;
    });
  };

  const generateCustomerReceipt = async (orderNumber: string, _total?: number, _tax?: number) => {
    const ESC = 0x1b; const GS = 0x1d; const encoder = new TextEncoder();
    // Initialize printer, set center alignment immediately
    let payload = new Uint8Array([ESC, 0x40, ESC, 0x61, 0x01]);
    
    // 1. BILLIPOP POS Name: moved to very top, bold and prominent
    const storeName = settings?.storeName || company?.companyName || "BilliPoP POS";
    payload = new Uint8Array([...payload, ESC, 0x21, 0x30, ...encoder.encode(`${storeName.toUpperCase()}\n`), ESC, 0x21, 0x00]);
    
    // Restaurant address directly below it with small gap
    const address = settings?.address || company?.address;
    if (address) payload = new Uint8Array([...payload, ...encoder.encode(`${address}\n`)]);
    const phone = settings?.phone || company?.phone;
    if (phone) payload = new Uint8Array([...payload, ...encoder.encode(`Ph: ${phone}\n`)]);
    const gst = settings?.gstNumber || company?.gstNumber;
    if (gst) payload = new Uint8Array([...payload, ...encoder.encode(`GSTIN: ${gst}\n`)]);
    
    // Centered divider
    payload = new Uint8Array([...payload, ...encoder.encode("--------------------------------\n")]);
    
    // Bill details & Centered Date
    payload = new Uint8Array([...payload, ...encoder.encode(`Bill: #${orderNumber}  |  ${orderType} ${orderType === 'Dine-In' && selectedTableName ? '('+selectedTableName+')' : ''}\n`)]);
    payload = new Uint8Array([...payload, ...encoder.encode(`Date: ${formatISTReceiptDateTime(new Date())}\n`)]);
    payload = new Uint8Array([...payload, ...encoder.encode("--------------------------------\n"), ESC, 0x61, 0x00]);
    
    const currency = "Rs. ";
    
    const formatLine = (left: string, right: string) => {
      const leftLen = left.length;
      const rightLen = right.length;
      if (leftLen + rightLen >= 32) {
        const spaces = Math.max(0, 32 - rightLen);
        return `${left}\n${' '.repeat(spaces)}${right}\n`;
      }
      const spaces = 32 - leftLen - rightLen;
      return `${left}${' '.repeat(spaces)}${right}\n`;
    };

    // ITEM and AMOUNT Headings aligned neatly
    payload = new Uint8Array([...payload, ESC, 0x21, 0x08, ...encoder.encode(formatLine("ITEM", "AMOUNT(Rs.)")), ESC, 0x21, 0x00]);
    payload = new Uint8Array([...payload, ...encoder.encode("--------------------------------\n")]);

    // Food items: left-aligned, prices right-aligned
    cart.forEach(item => {
      const lineTotal = (item.dish.price * item.quantity).toFixed(2);
      const left = `${item.quantity}x ${item.dish.name}`;
      const right = `${lineTotal}`;
      payload = new Uint8Array([...payload, ...encoder.encode(formatLine(left, right))]);
      if (item.quantity > 1) {
        payload = new Uint8Array([...payload, ...encoder.encode(`   (${item.quantity} @ ${item.dish.price.toFixed(2)} each)\n`)]);
      }
    });
    
    const cgstRate = (settings?.cgstRate !== undefined && settings?.cgstRate !== null)
      ? Number(settings.cgstRate)
      : ((settings?.defaultTaxRate ?? settings?.taxRate ?? 5.0) / 2);
    const sgstRate = (settings?.sgstRate !== undefined && settings?.sgstRate !== null)
      ? Number(settings.sgstRate)
      : ((settings?.defaultTaxRate ?? settings?.taxRate ?? 5.0) / 2);

    const appliedDiscountRate = (settings?.defaultDiscount !== undefined && settings?.defaultDiscount !== null)
      ? Number(settings.defaultDiscount)
      : (settings?.discountPercent !== undefined && settings?.discountPercent !== null ? Number(settings.discountPercent) : 0.0);

    const subtotalRaw = cart.reduce((s, it) => s + (it.dish.price * it.quantity), 0);
    const discAmt = subtotalRaw * (appliedDiscountRate / 100);
    const subAfterDisc = subtotalRaw - discAmt;
    const cgstAmt = subAfterDisc * (cgstRate / 100);
    const sgstAmt = subAfterDisc * (sgstRate / 100);
    const finalBillTax = cgstAmt + sgstAmt;
    const finalBillTotal = subAfterDisc + finalBillTax;

    // Subtotal, CGST, SGST consistently aligned
    payload = new Uint8Array([...payload, ...encoder.encode("--------------------------------\n")]);
    payload = new Uint8Array([...payload, ...encoder.encode(formatLine("Subtotal:", `${currency}${subAfterDisc.toFixed(2)}`))]);
    if (discAmt > 0) {
      payload = new Uint8Array([...payload, ...encoder.encode(formatLine(`Discount (${appliedDiscountRate}%):`, `-${currency}${discAmt.toFixed(2)}`))]);
    }
    payload = new Uint8Array([...payload, ...encoder.encode(formatLine(`CGST (${cgstRate}%):`, `${currency}${cgstAmt.toFixed(2)}`))]);
    payload = new Uint8Array([...payload, ...encoder.encode(formatLine(`SGST (${sgstRate}%):`, `${currency}${sgstAmt.toFixed(2)}`))]);
    payload = new Uint8Array([...payload, ...encoder.encode("--------------------------------\n")]);
    
    // Grand Total: centered as a prominent section
    payload = new Uint8Array([
      ...payload,
      ESC, 0x61, 0x01,
      ESC, 0x21, 0x08,
      ...encoder.encode("TOTAL AMOUNT\n"),
      ESC, 0x21, 0x30,
      ...encoder.encode(`${currency}${finalBillTotal.toFixed(2)}\n`),
      ESC, 0x21, 0x00
    ]);
    payload = new Uint8Array([...payload, ...encoder.encode("--------------------------------\n")]);
    
    if (orderType === 'Dine-In') {
      if (settings?.upiQrImageBase64) {
        payload = new Uint8Array([...payload, ...encoder.encode("\nSCAN TO PAY (UPI)\n")]);
        const rasterData = await rasterizeImage(settings.upiQrImageBase64);
        payload = new Uint8Array([...payload, ...rasterData]); 
      }
    }
    
    // Centered Thank-you message and Powered by BilliPoP
    const footerMsg = settings?.receiptFooter || "Thank you for dining with us!";
    payload = new Uint8Array([...payload, ESC, 0x61, 0x01, ...encoder.encode(`\n${footerMsg}\nPowered by BilliPoP\n`)]);
    
    // Feed 5 lines past tear bar
    payload = new Uint8Array([...payload, ...encoder.encode("\n\n\n\n\n"), GS, 0x56, 0x41, 0x00]);
    return payload;
  };

  const subtotal = cart.reduce((sum, item) => sum + (item.dish.price * item.quantity), 0);
  const discountRate = (settings?.defaultDiscount !== undefined && settings?.defaultDiscount !== null)
    ? Number(settings.defaultDiscount)
    : (settings?.discountPercent !== undefined && settings?.discountPercent !== null ? Number(settings.discountPercent) : 0.0);
  const discountAmount = subtotal * (discountRate / 100);
  const subtotalAfterDiscount = subtotal - discountAmount;
  const cgstRate = (settings?.cgstRate !== undefined && settings?.cgstRate !== null)
    ? Number(settings.cgstRate)
    : ((settings?.defaultTaxRate ?? settings?.taxRate ?? 5.0) / 2);
  const sgstRate = (settings?.sgstRate !== undefined && settings?.sgstRate !== null)
    ? Number(settings.sgstRate)
    : ((settings?.defaultTaxRate ?? settings?.taxRate ?? 5.0) / 2);
  const taxRate = Number((cgstRate + sgstRate).toFixed(2));
  const cgstAmount = subtotalAfterDiscount * (cgstRate / 100);
  const sgstAmount = subtotalAfterDiscount * (sgstRate / 100);
  const tax = cgstAmount + sgstAmount;
  const total = subtotalAfterDiscount + tax;
  const currencySymbol = settings?.currencySymbol || '₹';

  // Dedicated Customer Bill Printing Workflow
  const handlePrintBill = async () => {
    if (cart.length === 0) return;

    const currentTableId = selectedTableId;
    const currentTableName = selectedTableName || (currentTableId ? ('Table ' + currentTableId) : '');
    const tableLabel = currentTableName || (orderType === 'Dine-In' ? 'Dine-In' : orderType);

    let orderNum = '';
    if (orderType === 'Dine-In' && currentTableId && activeTableOrders[currentTableId]) {
      orderNum = activeTableOrders[currentTableId].orderId;
    }
    if (!orderNum) {
      orderNum = `BILL-${Date.now().toString().slice(-4)}`;
    }

    const printStoreName = settings?.storeName || company?.companyName || "SPICE NATION";
    const printAddress = settings?.address || company?.address || "";
    const printPhone = settings?.phone || company?.phone || "";
    const printGst = settings?.gstNumber || company?.gstNumber || "";
    const printFooter = settings?.receiptFooter || "Thank you for dining with us!";

    const billPayload = {
      storeName: printStoreName,
      address: printAddress,
      phone: printPhone,
      gstNumber: printGst,
      billNo: orderNum,
      dateTime: formatISTReceiptDateTime(new Date()),
      tableName: tableLabel,
      currency: "Rs. ",
      subtotal: subtotalAfterDiscount,
      discount: discountAmount,
      discountRate: discountRate,
      cgst: cgstAmount,
      cgstRate: cgstRate,
      sgst: sgstAmount,
      sgstRate: sgstRate,
      tax: tax,
      taxRate: taxRate,
      total: total,
      footer: printFooter,
      items: cart.map(c => ({
        name: c.dish.name,
        quantity: c.quantity,
        unitPrice: c.dish.price,
        price: c.dish.price,
        lineTotal: c.dish.price * c.quantity
      }))
    };

    try {
      const bridge = (window as any).BilliPoPPrinter;
      if (bridge?.printBill || bridge?.printCustomerBill) {
        await printBill(billPayload);
      } else {
        const escPosBytes = await generateCustomerReceipt(orderNum, total, tax);
        await sendEscPos(escPosBytes);
      }
      setOrderToast({
        message: `Customer bill printed for ${tableLabel}!`,
        type: 'success'
      });
      setTimeout(() => setOrderToast(null), 3000);
    } catch (err) {
      console.warn("Bill printing error:", err);
      setOrderToast({
        message: `Could not print bill: ${err}`,
        type: 'error'
      });
      setTimeout(() => setOrderToast(null), 3500);
    }
  };

  const openSettleModal = () => {
    if (cart.length === 0) return;
    setSettlePaymentMode('UPI');
    setSplitCash('');
    setSplitUpi('');
    setSplitCard('');
    setCashTendered('');
    setAutoPrintReceiptOnSettle(false);
    setShowCheckout(false);
    setShowSettleModal(true);
  };

  const handleParkOrder = async () => {
    if (cart.length === 0) return;

    if (orderType === 'Dine-In' && !selectedTableId) {
      setOrderToast({ message: 'Please select a dining table before parking the order.', type: 'error' });
      setTimeout(() => setOrderToast(null), 3000);
      return;
    }

    const currentTableId = selectedTableId;
    const currentTableName = selectedTableName || (currentTableId ? ('Table ' + currentTableId) : '');
    const existingOrder = currentTableId ? (
      activeTableOrders[currentTableId] ||
      Object.values(activeTableOrders).find(o => o.tableId === currentTableId || o.tableName === currentTableName)
    ) : null;

    const orderNum = existingOrder?.orderId || resumedOrderId || `ORD-${Date.now().toString().slice(-6)}`;
    const orderCreatedAt = existingOrder?.createdAt || resumedOrderCreatedAt || new Date().toISOString();

    // 1. Update or create activeTableOrders entry
    if (orderType === 'Dine-In' && currentTableId) {
      const updatedTableOrders: Record<number, ActiveTableOrder> = {
        ...activeTableOrders,
        [currentTableId]: {
          orderId: orderNum,
          tableId: currentTableId,
          tableName: currentTableName,
          orderType: 'Dine-In',
          items: [...cart],
          createdAt: orderCreatedAt,
          status: 'Occupied'
        }
      };
      setActiveTableOrders(updatedTableOrders);
      localStorage.setItem('pos_active_table_orders', JSON.stringify(updatedTableOrders));

      // Keep table OCCUPIED
      await handleTableStatusChange(currentTableId, 'Occupied');
    }

    // 2. Sync with backend API as Parked (with orderNumber so backend updates existing order)
    try {
      apiFetch('https://api.rollintechno.in/api/pos/orders', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          orderNumber: orderNum,
          orderType,
          tableId: orderType === 'Dine-In' ? currentTableId : null,
          totalAmount: total,
          taxApplied: tax,
          discountApplied: discountAmount,
          status: 'Parked',
          kitchenStatus: 'Pending',
          items: cart.map(c => ({ dishId: c.dish.id, quantity: c.quantity }))
        })
      }).catch(() => {});
    } catch (e) {}

    // 3. Clear cart & table selection to return to Orders view (Parked orders are NOT placed in Recent Orders)
    setCart([]);
    setSelectedTableId(null);
    setSelectedTableName('');
    setResumedOrderId(null);
    setResumedOrderCreatedAt(null);
    setShowCheckout(false);
    setShowSettleModal(false);

    setOrderToast({
      message: `Table order #${orderNum} saved with ${cart.length} items for ${currentTableName || 'table'}! Table remains occupied.`,
      type: 'success'
    });
    setTimeout(() => setOrderToast(null), 3500);
  };

  const handleSettleAndComplete = async () => {
    if (cart.length === 0) return;

    const currentTableId = selectedTableId;
    const currentTableName = selectedTableName || (currentTableId ? ('Table ' + currentTableId) : '');
    const existingOrder = currentTableId ? (
      activeTableOrders[currentTableId] ||
      Object.values(activeTableOrders).find(o => o.tableId === currentTableId || o.tableName === currentTableName)
    ) : null;
    const orderNum = existingOrder?.orderId || resumedOrderId || `ORD-${Date.now().toString().slice(-6)}`;

    // Validate and format payment method
    let finalPaymentMethod = settlePaymentMode as string;
    if (settlePaymentMode === 'Split') {
      const c = parseFloat(splitCash) || 0;
      const u = parseFloat(splitUpi) || 0;
      const cd = parseFloat(splitCard) || 0;
      const sum = Number((c + u + cd).toFixed(2));

      if (Math.abs(sum - total) > 0.05) {
        setOrderToast({
          message: `Split total (₹${sum.toFixed(2)}) must equal Total Bill (₹${total.toFixed(2)}).`,
          type: 'error'
        });
        setTimeout(() => setOrderToast(null), 3500);
        return;
      }

      const parts: string[] = [];
      if (c > 0) parts.push(`Cash: ₹${c.toFixed(2)}`);
      if (u > 0) parts.push(`UPI: ₹${u.toFixed(2)}`);
      if (cd > 0) parts.push(`Card: ₹${cd.toFixed(2)}`);
      finalPaymentMethod = `Split (${parts.join(', ')})`;
    }

    const completedTime = new Date().toISOString();
    const orderCreatedAt = existingOrder?.createdAt || resumedOrderCreatedAt || completedTime;

    // 1. Transactional backend payment & order settlement
    try {
      const res = await apiFetch('/api/pos/orders', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          orderNumber: orderNum,
          orderType,
          tableId: orderType === 'Dine-In' ? currentTableId : null,
          totalAmount: total,
          taxApplied: tax,
          discountApplied: discountAmount,
          paymentMethod: finalPaymentMethod,
          status: 'Completed',
          kitchenStatus: 'Completed',
          items: cart.map(c => ({ dishId: c.dish.id, quantity: c.quantity }))
        })
      });
      if (!res.ok) {
        const errorData = await res.json().catch(() => ({}));
        setOrderToast({
          message: `Payment settlement failed: ${errorData.message || errorData.error || 'Server error'}. Table remains occupied.`,
          type: 'error'
        });
        setTimeout(() => setOrderToast(null), 4000);
        return;
      }
    } catch (e: any) {
      console.warn("Settlement API warning:", e);
      // In offline / network interruption mode, allow proceeding
    }

    // 2. Release table: mark as 'Free' in local state, storage, and API
    if (orderType === 'Dine-In' && currentTableId) {
      setActiveTableOrders(prev => {
        const copy = { ...prev };
        delete copy[currentTableId];
        delete copy[Number(currentTableId)];
        delete copy[String(currentTableId) as any];
        Object.keys(copy).forEach(k => {
          const entry = copy[Number(k)];
          if (entry && (entry.tableId === currentTableId || entry.tableName === currentTableName)) {
            delete copy[Number(k)];
          }
        });
        localStorage.setItem('pos_active_table_orders', JSON.stringify(copy));
        return copy;
      });

      setTables(prev => {
        const updated = prev.map(t => (t.id === currentTableId || t.tableName === currentTableName) ? { ...t, status: 'Free' } : t);
        localStorage.setItem(`floor_tables_${activeFloor}`, JSON.stringify(updated));
        return updated;
      });

      apiFetch(`/api/pos/tables/${currentTableId}/status`, {
        method: 'PUT',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ status: 'Free' })
      }).catch(() => {});

      apiFetch(`/api/pos/orders/active-tables/${currentTableId}`, {
        method: 'DELETE'
      }).catch(() => {});

      window.dispatchEvent(new CustomEvent('billipop_table_status_changed', { detail: { tableId: currentTableId, status: 'Free' } }));
    }

    // 3. Save order in pos_recent_orders with status 'Completed'
    const completedOrderRecord: PlacedOrder = {
      id: existingOrder?.orderId || Date.now(),
      orderNumber: orderNum,
      orderType,
      tableName: orderType === 'Dine-In' ? currentTableName : undefined,
      items: cart.map(c => ({ name: c.dish.name, quantity: c.quantity, price: c.dish.price })),
      totalAmount: total,
      paymentMethod: finalPaymentMethod,
      status: 'Completed',
      customerName: orderType === 'Delivery' ? deliveryCustomerName.trim() : undefined,
      customerPhone: orderType === 'Delivery' ? deliveryCustomerPhone.trim() : undefined,
      deliveryAddress: orderType === 'Delivery' ? deliveryAddress.trim() : undefined,
      deliveryArea: orderType === 'Delivery' ? deliveryArea.trim() : undefined,
      deliveryCity: orderType === 'Delivery' ? deliveryCity.trim() : undefined,
      deliveryPostalCode: orderType === 'Delivery' ? deliveryPostalCode.trim() : undefined,
      deliveryInstructions: orderType === 'Delivery' ? deliveryInstructions.trim() : undefined,
      deliveryStaffName: orderType === 'Delivery' && deliveryStaffId ? staffList.find(s => String(s.id) === deliveryStaffId)?.name : undefined,
      deliveryStatus: orderType === 'Delivery' ? 'Delivered' : undefined,
      createdAt: orderCreatedAt,
      isoDate: completedTime
    };

    setRecentOrders(prev => {
      const filtered = prev.filter(p => p.orderNumber !== orderNum);
      const updated = [completedOrderRecord, ...filtered].slice(0, 5);
      localStorage.setItem('pos_recent_orders', JSON.stringify(updated));
      return updated;
    });

    // Broadcast event for Dashboard to catch live updates (adds to Today's Revenue!)
    window.dispatchEvent(new CustomEvent('billipop_order_placed', { detail: completedOrderRecord }));
    window.dispatchEvent(new CustomEvent('neurolinx_order_placed', { detail: completedOrderRecord }));
    window.dispatchEvent(new Event('storage'));

    // 3. Print customer receipt if auto-print enabled
    if (autoPrintReceiptOnSettle) {
      try {
        const bridge = (window as any).BilliPoPPrinter;
        if (bridge?.printBill || bridge?.printCustomerBill) {
          await printBill({
            storeName: settings?.storeName || company?.companyName || "SPICE NATION",
            address: settings?.address || company?.address || "",
            phone: settings?.phone || company?.phone || "",
            gstNumber: settings?.gstNumber || company?.gstNumber || "",
            billNo: orderNum,
            dateTime: formatISTReceiptDateTime(new Date()),
            tableName: currentTableName || (orderType === 'Dine-In' ? 'Dine-In' : orderType),
            currency: "Rs. ",
            subtotal: subtotalAfterDiscount,
            discount: discountAmount,
            discountRate: discountRate,
            cgst: cgstAmount,
            cgstRate: cgstRate,
            sgst: sgstAmount,
            sgstRate: sgstRate,
            tax: tax,
            taxRate: taxRate,
            total: total,
            footer: settings?.receiptFooter || "Thank you for dining with us!",
            items: cart.map(c => ({
              name: c.dish.name,
              quantity: c.quantity,
              unitPrice: c.dish.price,
              price: c.dish.price,
              lineTotal: c.dish.price * c.quantity
            }))
          });
        } else {
          const escPosBytes = await generateCustomerReceipt(orderNum, total, tax);
          await sendEscPos(escPosBytes);
        }
      } catch (err) {
        console.warn("Print receipt on settlement fallback:", err);
      }
    }

    // 4. Reset cart, table selection, and modals
    setCart([]);
    setSelectedTableId(null);
    setSelectedTableName('');
    setResumedOrderId(null);
    setResumedOrderCreatedAt(null);
    setShowSettleModal(false);
    setShowCheckout(false);

    setOrderToast({
      message: `Order #${orderNum} settled successfully via ${finalPaymentMethod}! Table ${currentTableName || ''} released.`,
      type: 'success'
    });
    setTimeout(() => setOrderToast(null), 4000);
  };

  const filteredDishes = dishes
    .filter(d => selectedCategory ? d.category && d.category.id === selectedCategory : true)
    .filter(d => d.name.toLowerCase().includes(searchQuery.toLowerCase()));

  if (isLoading) return <div style={{ display: 'flex', justifyContent: 'center', padding: '2rem' }}>Loading POS Terminal...</div>;

  return (
    <div className="pos-container" style={{ display: 'flex', minHeight: '100%', gap: '1.5rem', fontFamily: 'Inter, sans-serif', position: 'relative' }}>
      
      {/* Toast Notification */}
      {orderToast && (
        <div
          style={{
            position: 'fixed',
            top: '20px',
            right: '20px',
            zIndex: 9999,
            display: 'flex',
            alignItems: 'center',
            gap: '0.75rem',
            padding: '0.85rem 1.25rem',
            borderRadius: '12px',
            color: 'white',
            backgroundColor: orderToast.type === 'success' ? '#10b981' : '#ef4444',
            boxShadow: '0 10px 25px -5px rgba(0,0,0,0.25)',
            animation: 'fadeInBackdrop 0.25s ease-out'
          }}
        >
          {orderToast.type === 'success' ? <Icons.CheckCircle2 size={20} /> : <Icons.AlertCircle size={20} />}
          <span style={{ fontWeight: 700, fontSize: '0.9rem' }}>{orderToast.message}</span>
          <button
            type="button"
            onClick={() => setOrderToast(null)}
            style={{ border: 'none', background: 'transparent', color: 'white', cursor: 'pointer', padding: '2px', display: 'flex' }}
          >
            <Icons.X size={16} />
          </button>
        </div>
      )}

      {/* Comprehensive Place Order / Checkout Modal */}
      {showCheckout && (
        <div style={{
          position: 'fixed',
          top: 0,
          left: 0,
          right: 0,
          bottom: 0,
          backgroundColor: 'rgba(15, 23, 42, 0.65)',
          backdropFilter: 'blur(4px)',
          zIndex: 1000,
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          padding: '1rem'
        }}>
          <div style={{
            backgroundColor: 'white',
            borderRadius: '20px',
            width: '100%',
            maxWidth: '480px',
            boxShadow: '0 25px 50px -12px rgba(0, 0, 0, 0.35)',
            display: 'flex',
            flexDirection: 'column',
            overflow: 'hidden',
            border: '1px solid #e2e8f0',
            maxHeight: '92vh',
            animation: 'fadeInBackdrop 0.2s ease-out'
          }}>
            {/* Modal Header */}
            <div style={{
              padding: '1.25rem 1.5rem',
              borderBottom: '1px solid #f1f5f9',
              display: 'flex',
              justifyContent: 'space-between',
              alignItems: 'center',
              backgroundColor: '#f8fafc'
            }}>
              <div style={{ display: 'flex', alignItems: 'center', gap: '0.6rem' }}>
                <div style={{ backgroundColor: '#E88219', color: 'white', padding: '6px', borderRadius: '10px', display: 'flex' }}>
                  <Icons.Zap size={20} />
                </div>
                <div>
                  <h3 style={{ margin: 0, fontSize: '1.15rem', fontWeight: 800, color: '#0f172a' }}>
                    Place Order
                  </h3>
                  <span style={{ fontSize: '0.75rem', color: '#64748b', fontWeight: 500 }}>
                    Select order mode, dining table and payment
                  </span>
                </div>
              </div>
              <button
                type="button"
                onClick={() => setShowCheckout(false)}
                style={{ border: 'none', background: '#f1f5f9', borderRadius: '8px', cursor: 'pointer', color: '#64748b', padding: '6px', display: 'flex' }}
              >
                <Icons.X size={18} />
              </button>
            </div>

            {/* Modal Body */}
            <div style={{ padding: '1.25rem 1.5rem', display: 'flex', flexDirection: 'column', gap: '1.2rem', overflowY: 'auto' }}>
              
              {/* Order Items Summary */}
              <div style={{ display: 'flex', flexDirection: 'column', gap: '0.65rem' }}>
                <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                  <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
                    <label style={{ fontSize: '0.8rem', fontWeight: 700, color: '#475569', textTransform: 'uppercase', letterSpacing: '0.04em' }}>
                      Items in Order ({cart.reduce((s, c) => s + c.quantity, 0)})
                    </label>
                    {cart.length > 0 && (
                      <button
                        type="button"
                        onClick={clearCart}
                        title="Clear all items from this order"
                        style={{
                          border: 'none',
                          backgroundColor: '#fee2e2',
                          color: '#dc2626',
                          fontSize: '0.7rem',
                          fontWeight: 700,
                          padding: '2px 8px',
                          borderRadius: '6px',
                          cursor: 'pointer',
                          display: 'inline-flex',
                          alignItems: 'center',
                          gap: '3px'
                        }}
                      >
                        <Icons.Trash2 size={11} /> Clear
                      </button>
                    )}
                  </div>
                  <span style={{ fontSize: '0.75rem', color: '#64748b' }}>
                    ₹{subtotal.toFixed(2)} subtotal
                  </span>
                </div>

                {cart.length === 0 ? (
                  <div style={{ textAlign: 'center', padding: '1.5rem', color: '#94a3b8', fontSize: '0.875rem' }}>
                    No items selected yet. Tap any dish to add to order.
                  </div>
                ) : (
                  <div style={{ maxHeight: '180px', overflowY: 'auto', display: 'flex', flexDirection: 'column', gap: '0.5rem', paddingRight: '4px' }}>
                    {cart.map(item => (
                      <div key={item.dish.id} style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', padding: '0.65rem 0.85rem', backgroundColor: '#f8fafc', borderRadius: '10px', border: '1px solid #e2e8f0', gap: '0.5rem' }}>
                        <div style={{ flex: 1, minWidth: 0 }}>
                          <div style={{ fontWeight: 700, color: '#0f172a', fontSize: '0.9rem', whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' }}>
                            {item.dish.name}
                          </div>
                          <div style={{ fontSize: '0.75rem', color: '#64748b' }}>
                            ₹{item.dish.price} each
                          </div>
                        </div>

                        {/* Quantity Stepper */}
                        <div style={{ display: 'flex', alignItems: 'center', backgroundColor: 'white', borderRadius: '8px', border: '1.5px solid #fed7aa', overflow: 'hidden' }}>
                          <button
                            type="button"
                            onClick={() => updateQuantity(item.dish.id, -1)}
                            title={item.quantity === 1 ? "Remove item" : "Decrease quantity"}
                            style={{
                              width: '28px',
                              height: '28px',
                              border: 'none',
                              backgroundColor: item.quantity === 1 ? '#fee2e2' : '#fff7ed',
                              color: item.quantity === 1 ? '#ef4444' : '#E88219',
                              fontWeight: 800,
                              cursor: 'pointer',
                              display: 'flex',
                              alignItems: 'center',
                              justifyContent: 'center'
                            }}
                          >
                            {item.quantity === 1 ? <Icons.Trash2 size={13} /> : '-'}
                          </button>
                          <span style={{ width: '28px', textAlign: 'center', fontWeight: 800, fontSize: '0.85rem', color: '#0f172a' }}>
                            {item.quantity}
                          </span>
                          <button
                            type="button"
                            onClick={() => updateQuantity(item.dish.id, 1)}
                            style={{ width: '28px', height: '28px', border: 'none', backgroundColor: '#E88219', color: 'white', fontWeight: 800, cursor: 'pointer', display: 'flex', alignItems: 'center', justifyContent: 'center' }}
                          >
                            +
                          </button>
                        </div>

                        <div style={{ display: 'flex', alignItems: 'center', gap: '0.4rem' }}>
                          <div style={{ fontWeight: 800, color: '#E88219', fontSize: '0.9rem', minWidth: '55px', textAlign: 'right' }}>
                            ₹{(item.dish.price * item.quantity).toFixed(2)}
                          </div>
                          <button
                            type="button"
                            onClick={() => removeFromCart(item.dish.id)}
                            title="Remove from order"
                            style={{
                              border: 'none',
                              backgroundColor: 'transparent',
                              color: '#94a3b8',
                              cursor: 'pointer',
                              padding: '2px',
                              display: 'flex',
                              alignItems: 'center'
                            }}
                            onMouseOver={e => e.currentTarget.style.color = '#ef4444'}
                            onMouseOut={e => e.currentTarget.style.color = '#94a3b8'}
                          >
                            <Icons.Trash2 size={14} />
                          </button>
                        </div>
                      </div>
                    ))}
                  </div>
                )}
              </div>

              {/* Step 1: Order Type */}
              <div>
                <label style={{ display: 'block', fontSize: '0.8rem', fontWeight: 700, color: '#475569', marginBottom: '0.5rem', textTransform: 'uppercase', letterSpacing: '0.04em' }}>
                  1. Order Type
                </label>
                <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr 1fr', gap: '0.5rem' }}>
                  {[
                    { id: 'Dine-In', label: 'Dine-In', icon: Icons.Utensils },
                    { id: 'Takeaway', label: 'Takeaway', icon: Icons.ShoppingBag },
                    { id: 'Delivery', label: 'Delivery', icon: Icons.Truck }
                  ].map(opt => {
                    const isSelected = orderType === opt.id;
                    const IconComp = opt.icon;
                    return (
                      <button
                        key={opt.id}
                        type="button"
                        onClick={() => {
                          setOrderType(opt.id as any);
                          if (opt.id === 'Delivery' && !deliveryCustomerPhone) {
                            setIsDeliveryModalOpen(true);
                          }
                        }}
                        style={{
                          display: 'flex',
                          flexDirection: 'column',
                          alignItems: 'center',
                          gap: '0.35rem',
                          padding: '0.65rem 0.5rem',
                          borderRadius: '10px',
                          border: isSelected ? '2px solid #E88219' : '1px solid #cbd5e1',
                          backgroundColor: isSelected ? '#fff7ed' : 'white',
                          color: isSelected ? '#ea580c' : '#475569',
                          fontWeight: 700,
                          fontSize: '0.8rem',
                          cursor: 'pointer',
                          transition: 'all 0.15s ease'
                        }}
                      >
                        <IconComp size={18} />
                        <span>{opt.label}</span>
                      </button>
                    );
                  })}
                </div>
              </div>

              {/* Table Selector (If Dine-In) */}
              {orderType === 'Dine-In' && (
                <div style={{ backgroundColor: '#fff7ed', padding: '0.85rem 1rem', borderRadius: '12px', border: '1px solid #fed7aa' }}>
                  <label style={{ display: 'block', fontSize: '0.8rem', fontWeight: 700, color: '#9a3412', marginBottom: '0.4rem' }}>
                    Select Dining Table
                  </label>
                  <select
                    value={selectedTableId || ''}
                    onChange={e => {
                      const id = e.target.value ? Number(e.target.value) : null;
                      setSelectedTableId(id);
                      if (id) {
                        const tbl = tables.find(t => t.id === id);
                        setSelectedTableName(tbl ? tbl.tableName : `Table ${id}`);
                        const existing = activeTableOrders[id];
                        if (existing && existing.items && existing.items.length > 0 && cart.length === 0) {
                          setCart(existing.items);
                        }
                      } else {
                        setSelectedTableName('');
                      }
                    }}
                    style={{
                      width: '100%',
                      padding: '0.65rem 0.85rem',
                      borderRadius: '8px',
                      border: '1px solid #fdba74',
                      backgroundColor: 'white',
                      fontWeight: 600,
                      fontSize: '0.875rem',
                      color: '#0f172a',
                      outline: 'none'
                    }}
                  >
                    <option value="">-- Choose Table (e.g. Table 1) --</option>
                    {tables.map(t => (
                      <option key={t.id} value={t.id}>
                        {t.tableName} (Floor {t.floor || 1} • {t.capacity} seats) - {t.status}
                      </option>
                    ))}
                  </select>
                </div>
              )}

              {/* Delivery Details (If Delivery) */}
              {orderType === 'Delivery' && (
                <div style={{ backgroundColor: '#f0fdf4', border: '1px solid #bbf7d0', borderRadius: '12px', padding: '0.85rem 1rem' }}>
                  <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '0.4rem' }}>
                    <span style={{ fontWeight: 700, color: '#166534', fontSize: '0.825rem' }}>
                      Delivery Details
                    </span>
                    <button
                      type="button"
                      onClick={() => setIsDeliveryModalOpen(true)}
                      style={{ background: 'none', border: 'none', color: '#15803d', fontWeight: 700, fontSize: '0.75rem', cursor: 'pointer', textDecoration: 'underline' }}
                    >
                      {deliveryAddress ? 'Edit Address' : '+ Set Address'}
                    </button>
                  </div>
                  {deliveryAddress ? (
                    <div style={{ fontSize: '0.78rem', color: '#334155' }}>
                      <div><strong>To:</strong> {deliveryCustomerName || 'Customer'} ({deliveryCustomerPhone || 'No Phone'})</div>
                      <div style={{ marginTop: '2px' }}>{deliveryAddress}{deliveryArea ? `, ${deliveryArea}` : ''}{deliveryCity ? `, ${deliveryCity}` : ''}</div>
                    </div>
                  ) : (
                    <div style={{ fontSize: '0.75rem', color: '#64748b' }}>
                      Tap "Set Address" to enter customer name, phone and delivery address.
                    </div>
                  )}
                </div>
              )}

              {/* Step 2: Payment Method */}
              <div>
                <label style={{ display: 'block', fontSize: '0.8rem', fontWeight: 700, color: '#475569', marginBottom: '0.5rem', textTransform: 'uppercase', letterSpacing: '0.04em' }}>
                  2. Payment Method
                </label>
                <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr 1fr', gap: '0.5rem' }}>
                  {[
                    { id: 'UPI', label: 'UPI / QR', icon: Icons.QrCode },
                    { id: 'Cash', label: 'Cash', icon: Icons.Banknote },
                    { id: 'Card', label: 'Card', icon: Icons.CreditCard }
                  ].map(pay => {
                    const isSelected = paymentMethod === pay.id;
                    const IconComp = pay.icon;
                    return (
                      <button
                        key={pay.id}
                        type="button"
                        onClick={() => setPaymentMethod(pay.id as any)}
                        style={{
                          display: 'flex',
                          flexDirection: 'column',
                          alignItems: 'center',
                          gap: '0.35rem',
                          padding: '0.65rem 0.5rem',
                          borderRadius: '10px',
                          border: isSelected ? '2px solid #E88219' : '1px solid #cbd5e1',
                          backgroundColor: isSelected ? '#FFF7ED' : 'white',
                          color: isSelected ? '#E88219' : '#475569',
                          fontWeight: 700,
                          fontSize: '0.8rem',
                          cursor: 'pointer',
                          transition: 'all 0.15s ease'
                        }}
                      >
                        <IconComp size={18} />
                        <span>{pay.label}</span>
                      </button>
                    );
                  })}
                </div>
              </div>

              {/* Amount Breakdown Summary */}
              <div style={{ borderTop: '1px dashed #e2e8f0', paddingTop: '0.75rem', display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                <span style={{ color: '#64748b', fontSize: '0.875rem', fontWeight: 600 }}>
                  Total ({cart.reduce((s, c) => s + c.quantity, 0)} item{cart.reduce((s, c) => s + c.quantity, 0) > 1 ? 's' : ''}):
                </span>
                <span style={{ fontSize: '1.25rem', fontWeight: 800, color: '#0f172a' }}>
                  ₹{total.toFixed(2)}
                  <span style={{ fontSize: '0.7rem', color: '#94a3b8', fontWeight: 500, marginLeft: '4px' }}>(incl. tax)</span>
                </span>
              </div>
            </div>

            {/* Modal Footer Action Buttons */}
            <div style={{ padding: '1rem 1.5rem', borderTop: '1px solid #f1f5f9', backgroundColor: '#f8fafc', display: 'flex', flexDirection: 'column', gap: '0.65rem' }}>
              <div style={{ display: 'flex', gap: '0.5rem' }}>
                <button
                  type="button"
                  disabled={cart.length === 0}
                  onClick={() => handlePrintBill()}
                  style={{
                    flex: 1,
                    padding: '0.75rem',
                    borderRadius: '10px',
                    border: '1px solid #0f172a',
                    backgroundColor: '#0f172a',
                    color: 'white',
                    fontWeight: 700,
                    fontSize: '0.85rem',
                    cursor: cart.length === 0 ? 'not-allowed' : 'pointer',
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'center',
                    gap: '0.4rem',
                    boxShadow: '0 2px 6px rgba(15, 23, 42, 0.2)'
                  }}
                >
                  <Icons.Receipt size={16} />
                  <span>Print Bill</span>
                </button>

                <button
                  type="button"
                  disabled={cart.length === 0}
                  onClick={handleParkOrder}
                  style={{
                    flex: 1,
                    padding: '0.75rem',
                    borderRadius: '10px',
                    border: '1px solid #cbd5e1',
                    backgroundColor: 'white',
                    color: '#334155',
                    fontWeight: 700,
                    fontSize: '0.85rem',
                    cursor: cart.length === 0 ? 'not-allowed' : 'pointer',
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'center',
                    gap: '0.4rem'
                  }}
                >
                  <Icons.Clock size={16} />
                  <span>Park Order</span>
                </button>

                <button
                  type="button"
                  disabled={cart.length === 0}
                  onClick={openSettleModal}
                  style={{
                    flex: 1.5,
                    padding: '0.75rem',
                    borderRadius: '10px',
                    border: 'none',
                    backgroundColor: cart.length === 0 ? '#cbd5e1' : '#10b981',
                    color: 'white',
                    fontWeight: 800,
                    fontSize: '0.85rem',
                    cursor: cart.length === 0 ? 'not-allowed' : 'pointer',
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'center',
                    gap: '0.4rem',
                    boxShadow: cart.length === 0 ? 'none' : '0 2px 8px rgba(16, 185, 129, 0.3)'
                  }}
                >
                  <Icons.CheckCircle2 size={16} />
                  <span>Settle & Pay • ₹{total.toFixed(2)}</span>
                </button>
              </div>

              <button
                type="button"
                onClick={() => setShowCheckout(false)}
                style={{
                  width: '100%',
                  padding: '0.7rem',
                  borderRadius: '10px',
                  border: '1px solid #cbd5e1',
                  backgroundColor: 'white',
                  color: '#475569',
                  fontWeight: 700,
                  fontSize: '0.85rem',
                  cursor: 'pointer',
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                  gap: '0.5rem'
                }}
              >
                <Icons.Plus size={16} />
                <span>+ Add to Cart & Select More Dishes</span>
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Dedicated Settle & Complete Payment Modal */}
      {showSettleModal && (() => {
        const currentTableId = selectedTableId;
        const currentTableName = selectedTableName || (currentTableId ? ('Table ' + currentTableId) : '');
        const existingOrder = currentTableId ? activeTableOrders[currentTableId] : null;
        const ordNum = existingOrder?.orderId || `ORD-${Date.now().toString().slice(-4)}`;

        const parsedCash = parseFloat(splitCash) || 0;
        const parsedUpi = parseFloat(splitUpi) || 0;
        const parsedCard = parseFloat(splitCard) || 0;
        const splitSum = Number((parsedCash + parsedUpi + parsedCard).toFixed(2));
        const remainingBalance = Number((total - splitSum).toFixed(2));
        const isSplitMatched = Math.abs(remainingBalance) <= 0.05 && splitSum > 0;

        const cashGivenNum = parseFloat(cashTendered) || 0;
        const cashChange = cashGivenNum > total ? Number((cashGivenNum - total).toFixed(2)) : 0;

        return (
          <div style={{
            position: 'fixed',
            top: 0,
            left: 0,
            right: 0,
            bottom: 0,
            backgroundColor: 'rgba(15, 23, 42, 0.7)',
            backdropFilter: 'blur(4px)',
            zIndex: 1100,
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
            padding: '1rem'
          }}>
            <div style={{
              backgroundColor: 'white',
              borderRadius: '20px',
              width: '100%',
              maxWidth: '520px',
              boxShadow: '0 25px 50px -12px rgba(0, 0, 0, 0.35)',
              display: 'flex',
              flexDirection: 'column',
              overflow: 'hidden',
              border: '1px solid #e2e8f0',
              maxHeight: '94vh',
              animation: 'fadeInBackdrop 0.2s ease-out'
            }}>
              {/* Header */}
              <div style={{
                padding: '1.25rem 1.5rem',
                borderBottom: '1px solid #f1f5f9',
                display: 'flex',
                justifyContent: 'space-between',
                alignItems: 'center',
                backgroundColor: '#f8fafc'
              }}>
                <div style={{ display: 'flex', alignItems: 'center', gap: '0.65rem' }}>
                  <div style={{ backgroundColor: '#10b981', color: 'white', padding: '7px', borderRadius: '10px', display: 'flex' }}>
                    <Icons.CreditCard size={22} />
                  </div>
                  <div>
                    <h3 style={{ margin: 0, fontSize: '1.2rem', fontWeight: 800, color: '#0f172a' }}>
                      Settle & Complete Payment
                    </h3>
                    <div style={{ display: 'flex', gap: '0.5rem', marginTop: '3px', alignItems: 'center' }}>
                      <span style={{ fontSize: '0.75rem', fontWeight: 700, backgroundColor: '#e2e8f0', color: '#334155', padding: '1px 6px', borderRadius: '4px' }}>
                        #{ordNum}
                      </span>
                      <span style={{ fontSize: '0.75rem', color: '#64748b', fontWeight: 600 }}>
                        {orderType} {orderType === 'Dine-In' && currentTableName ? `• ${currentTableName}` : ''}
                      </span>
                    </div>
                  </div>
                </div>
                <button
                  type="button"
                  onClick={() => setShowSettleModal(false)}
                  style={{ border: 'none', background: '#f1f5f9', borderRadius: '8px', cursor: 'pointer', color: '#64748b', padding: '6px', display: 'flex' }}
                >
                  <Icons.X size={18} />
                </button>
              </div>

              {/* Modal Body */}
              <div style={{ padding: '1.25rem 1.5rem', display: 'flex', flexDirection: 'column', gap: '1.1rem', overflowY: 'auto' }}>
                
                {/* Total Due Banner */}
                <div style={{
                  backgroundColor: '#0f172a',
                  color: 'white',
                  borderRadius: '14px',
                  padding: '1rem 1.25rem',
                  display: 'flex',
                  justifyContent: 'space-between',
                  alignItems: 'center'
                }}>
                  <div>
                    <span style={{ fontSize: '0.75rem', fontWeight: 600, color: '#94a3b8', textTransform: 'uppercase', letterSpacing: '0.05em' }}>
                      Total Bill Due
                    </span>
                    <div style={{ fontSize: '1.75rem', fontWeight: 900, color: '#ffffff', lineHeight: 1.15, marginTop: '2px' }}>
                      ₹{total.toFixed(2)}
                    </div>
                  </div>
                  <div style={{ textAlign: 'right', fontSize: '0.75rem', color: '#cbd5e1' }}>
                    <div>Subtotal: ₹{subtotalAfterDiscount.toFixed(2)}</div>
                    <div>GST: ₹{tax.toFixed(2)}</div>
                    {discountAmount > 0 && <div style={{ color: '#fdba74' }}>Disc: -₹{discountAmount.toFixed(2)}</div>}
                  </div>
                </div>

                {/* Items in this Order Summary */}
                <div style={{ backgroundColor: '#f8fafc', borderRadius: '10px', padding: '0.75rem 1rem', border: '1px solid #e2e8f0', maxHeight: '110px', overflowY: 'auto' }}>
                  <div style={{ fontSize: '0.75rem', fontWeight: 700, color: '#64748b', textTransform: 'uppercase', marginBottom: '0.35rem' }}>
                    Ordered Items ({cart.reduce((s, c) => s + c.quantity, 0)})
                  </div>
                  <div style={{ display: 'flex', flexDirection: 'column', gap: '0.25rem' }}>
                    {cart.map((item, idx) => (
                      <div key={idx} style={{ display: 'flex', justifyContent: 'space-between', fontSize: '0.8rem', color: '#334155' }}>
                        <span>{item.quantity}x {item.dish.name}</span>
                        <span style={{ fontWeight: 600 }}>₹{(item.dish.price * item.quantity).toFixed(2)}</span>
                      </div>
                    ))}
                  </div>
                </div>

                {/* Payment Method Selector */}
                <div>
                  <label style={{ display: 'block', fontSize: '0.8rem', fontWeight: 700, color: '#475569', marginBottom: '0.5rem', textTransform: 'uppercase', letterSpacing: '0.04em' }}>
                    Select Payment Method
                  </label>
                  <div style={{ display: 'grid', gridTemplateColumns: 'repeat(4, 1fr)', gap: '0.5rem' }}>
                    {[
                      { id: 'UPI', label: 'UPI / QR', icon: Icons.QrCode },
                      { id: 'Cash', label: 'Cash', icon: Icons.Banknote },
                      { id: 'Card', label: 'Card', icon: Icons.CreditCard },
                      { id: 'Split', label: 'Split Pay', icon: Icons.Split }
                    ].map(tab => {
                      const isSelected = settlePaymentMode === tab.id;
                      const IconComp = tab.icon;
                      return (
                        <button
                          key={tab.id}
                          type="button"
                          onClick={() => setSettlePaymentMode(tab.id as any)}
                          style={{
                            display: 'flex',
                            flexDirection: 'column',
                            alignItems: 'center',
                            gap: '0.35rem',
                            padding: '0.65rem 0.35rem',
                            borderRadius: '10px',
                            border: isSelected ? '2px solid #E88219' : '1px solid #cbd5e1',
                            backgroundColor: isSelected ? '#fff7ed' : 'white',
                            color: isSelected ? '#E88219' : '#475569',
                            fontWeight: 700,
                            fontSize: '0.78rem',
                            cursor: 'pointer',
                            transition: 'all 0.15s ease'
                          }}
                        >
                          <IconComp size={18} />
                          <span>{tab.label}</span>
                        </button>
                      );
                    })}
                  </div>
                </div>

                {/* Single Method Views */}
                {settlePaymentMode === 'Cash' && (
                  <div style={{ backgroundColor: '#f8fafc', padding: '1rem', borderRadius: '12px', border: '1px solid #e2e8f0', display: 'flex', flexDirection: 'column', gap: '0.75rem' }}>
                    <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                      <span style={{ fontSize: '0.85rem', fontWeight: 700, color: '#334155' }}>Cash Received:</span>
                      <input
                        type="number"
                        min="0"
                        placeholder={total.toFixed(2)}
                        value={cashTendered}
                        onChange={e => setCashTendered(e.target.value)}
                        style={{
                          width: '130px',
                          padding: '0.5rem 0.75rem',
                          borderRadius: '8px',
                          border: '1.5px solid #cbd5e1',
                          fontWeight: 700,
                          fontSize: '0.95rem',
                          textAlign: 'right',
                          outline: 'none'
                        }}
                      />
                    </div>
                    {/* Quick tender amount buttons */}
                    <div style={{ display: 'flex', gap: '0.4rem', justifyContent: 'flex-end', flexWrap: 'wrap' }}>
                      <button
                        type="button"
                        onClick={() => setCashTendered(total.toFixed(2))}
                        style={{ border: '1px solid #cbd5e1', background: 'white', borderRadius: '6px', padding: '3px 8px', fontSize: '0.75rem', fontWeight: 600, cursor: 'pointer' }}
                      >
                        Exact (₹{total.toFixed(2)})
                      </button>
                      {[500, 1000, 2000].filter(amt => amt >= total).map(amt => (
                        <button
                          key={amt}
                          type="button"
                          onClick={() => setCashTendered(String(amt))}
                          style={{ border: '1px solid #cbd5e1', background: 'white', borderRadius: '6px', padding: '3px 8px', fontSize: '0.75rem', fontWeight: 600, cursor: 'pointer' }}
                        >
                          ₹{amt}
                        </button>
                      ))}
                    </div>
                    {cashGivenNum > 0 && (
                      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', borderTop: '1px dashed #cbd5e1', paddingTop: '0.5rem' }}>
                        <span style={{ fontSize: '0.85rem', fontWeight: 700, color: '#16a34a' }}>Change to Return:</span>
                        <span style={{ fontSize: '1.1rem', fontWeight: 800, color: '#16a34a' }}>₹{cashChange.toFixed(2)}</span>
                      </div>
                    )}
                  </div>
                )}

                {settlePaymentMode === 'UPI' && (
                  <div style={{ backgroundColor: '#f0fdf4', padding: '1rem', borderRadius: '12px', border: '1px solid #bbf7d0', display: 'flex', alignItems: 'center', gap: '0.85rem' }}>
                    <div style={{ backgroundColor: '#dcfce7', color: '#16a34a', padding: '10px', borderRadius: '10px', display: 'flex' }}>
                      <Icons.QrCode size={26} />
                    </div>
                    <div>
                      <div style={{ fontWeight: 700, color: '#166534', fontSize: '0.9rem' }}>Scan & Pay via UPI QR</div>
                      <div style={{ fontSize: '0.78rem', color: '#15803d', marginTop: '2px' }}>
                        Customer can scan QR on bill or dynamic standee for ₹{total.toFixed(2)}.
                      </div>
                    </div>
                  </div>
                )}

                {settlePaymentMode === 'Card' && (
                  <div style={{ backgroundColor: '#eff6ff', padding: '1rem', borderRadius: '12px', border: '1px solid #bfdbfe', display: 'flex', alignItems: 'center', gap: '0.85rem' }}>
                    <div style={{ backgroundColor: '#dbeafe', color: '#2563eb', padding: '10px', borderRadius: '10px', display: 'flex' }}>
                      <Icons.CreditCard size={26} />
                    </div>
                    <div>
                      <div style={{ fontWeight: 700, color: '#1e40af', fontSize: '0.9rem' }}>Card Payment Terminal</div>
                      <div style={{ fontSize: '0.78rem', color: '#1d4ed8', marginTop: '2px' }}>
                        Swipe / Dip / Tap credit or debit card for ₹{total.toFixed(2)}.
                      </div>
                    </div>
                  </div>
                )}

                {/* Split Payment Form */}
                {settlePaymentMode === 'Split' && (
                  <div style={{ backgroundColor: '#fff7ed', padding: '1rem', borderRadius: '12px', border: '1px solid #fed7aa', display: 'flex', flexDirection: 'column', gap: '0.85rem' }}>
                    <div style={{ fontSize: '0.8rem', fontWeight: 600, color: '#9a3412' }}>
                      Enter amount received for each payment method. Total must equal <strong>₹{total.toFixed(2)}</strong>.
                    </div>

                    <div style={{ display: 'flex', flexDirection: 'column', gap: '0.5rem' }}>
                      {/* Cash split */}
                      <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', backgroundColor: 'white', padding: '0.5rem 0.75rem', borderRadius: '8px', border: '1px solid #fdba74' }}>
                        <div style={{ display: 'flex', alignItems: 'center', gap: '0.4rem', fontWeight: 700, fontSize: '0.85rem', color: '#334155' }}>
                          <Icons.Banknote size={16} color="#16a34a" /> Cash:
                        </div>
                        <div style={{ display: 'flex', alignItems: 'center', gap: '4px' }}>
                          <span style={{ fontWeight: 700, color: '#64748b' }}>₹</span>
                          <input
                            type="number"
                            min="0"
                            step="any"
                            placeholder="0.00"
                            value={splitCash}
                            onChange={e => setSplitCash(e.target.value)}
                            style={{ width: '100px', padding: '0.35rem 0.5rem', borderRadius: '6px', border: '1px solid #cbd5e1', textAlign: 'right', fontWeight: 700, fontSize: '0.9rem' }}
                          />
                        </div>
                      </div>

                      {/* UPI split */}
                      <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', backgroundColor: 'white', padding: '0.5rem 0.75rem', borderRadius: '8px', border: '1px solid #fdba74' }}>
                        <div style={{ display: 'flex', alignItems: 'center', gap: '0.4rem', fontWeight: 700, fontSize: '0.85rem', color: '#334155' }}>
                          <Icons.QrCode size={16} color="#2563eb" /> UPI:
                        </div>
                        <div style={{ display: 'flex', alignItems: 'center', gap: '4px' }}>
                          <span style={{ fontWeight: 700, color: '#64748b' }}>₹</span>
                          <input
                            type="number"
                            min="0"
                            step="any"
                            placeholder="0.00"
                            value={splitUpi}
                            onChange={e => setSplitUpi(e.target.value)}
                            style={{ width: '100px', padding: '0.35rem 0.5rem', borderRadius: '6px', border: '1px solid #cbd5e1', textAlign: 'right', fontWeight: 700, fontSize: '0.9rem' }}
                          />
                        </div>
                      </div>

                      {/* Card split */}
                      <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', backgroundColor: 'white', padding: '0.5rem 0.75rem', borderRadius: '8px', border: '1px solid #fdba74' }}>
                        <div style={{ display: 'flex', alignItems: 'center', gap: '0.4rem', fontWeight: 700, fontSize: '0.85rem', color: '#334155' }}>
                          <Icons.CreditCard size={16} color="#7c3aed" /> Card:
                        </div>
                        <div style={{ display: 'flex', alignItems: 'center', gap: '4px' }}>
                          <span style={{ fontWeight: 700, color: '#64748b' }}>₹</span>
                          <input
                            type="number"
                            min="0"
                            step="any"
                            placeholder="0.00"
                            value={splitCard}
                            onChange={e => setSplitCard(e.target.value)}
                            style={{ width: '100px', padding: '0.35rem 0.5rem', borderRadius: '6px', border: '1px solid #cbd5e1', textAlign: 'right', fontWeight: 700, fontSize: '0.9rem' }}
                          />
                        </div>
                      </div>
                    </div>

                    {/* Split summary & validation */}
                    <div style={{ borderTop: '1px dashed #fdba74', paddingTop: '0.6rem', display: 'flex', flexDirection: 'column', gap: '0.35rem' }}>
                      <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: '0.8rem', color: '#475569' }}>
                        <span>Total Received:</span>
                        <strong style={{ color: '#0f172a' }}>₹{splitSum.toFixed(2)}</strong>
                      </div>
                      <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: '0.85rem', fontWeight: 700 }}>
                        <span>Remaining Balance:</span>
                        <span style={{ color: isSplitMatched ? '#16a34a' : remainingBalance > 0 ? '#b45309' : '#dc2626' }}>
                          ₹{remainingBalance.toFixed(2)}
                        </span>
                      </div>
                      <div style={{
                        marginTop: '4px',
                        padding: '0.4rem 0.6rem',
                        borderRadius: '6px',
                        fontSize: '0.75rem',
                        fontWeight: 700,
                        backgroundColor: isSplitMatched ? '#dcfce7' : remainingBalance > 0 ? '#fef3c7' : '#fee2e2',
                        color: isSplitMatched ? '#15803d' : remainingBalance > 0 ? '#92400e' : '#991b1b',
                        display: 'flex',
                        alignItems: 'center',
                        gap: '5px'
                      }}>
                        {isSplitMatched ? (
                          <><Icons.CheckCircle2 size={14} /> Total allocated perfectly! Ready to settle.</>
                        ) : remainingBalance > 0 ? (
                          <><Icons.AlertTriangle size={14} /> ₹{remainingBalance.toFixed(2)} remaining to allocate.</>
                        ) : (
                          <><Icons.AlertCircle size={14} /> Allocated amount exceeds total by ₹{Math.abs(remainingBalance).toFixed(2)}.</>
                        )}
                      </div>
                    </div>
                  </div>
                )}

                {/* Auto-print toggle */}
                <label style={{ display: 'flex', alignItems: 'center', gap: '0.5rem', cursor: 'pointer', fontSize: '0.8rem', color: '#475569', fontWeight: 600 }}>
                  <input
                    type="checkbox"
                    checked={autoPrintReceiptOnSettle}
                    onChange={e => setAutoPrintReceiptOnSettle(e.target.checked)}
                    style={{ width: '16px', height: '16px', accentColor: '#E88219' }}
                  />
                  <span>Print 58mm customer receipt upon settlement</span>
                </label>
              </div>

              {/* Modal Footer */}
              <div style={{ padding: '1rem 1.5rem', borderTop: '1px solid #f1f5f9', backgroundColor: '#f8fafc', display: 'flex', flexDirection: 'column', gap: '0.6rem' }}>
                <div style={{ display: 'flex', gap: '0.5rem' }}>
                  <button
                    type="button"
                    onClick={handlePrintBill}
                    style={{
                      flex: 1,
                      padding: '0.75rem',
                      borderRadius: '10px',
                      border: '1px solid #0f172a',
                      backgroundColor: '#0f172a',
                      color: 'white',
                      fontWeight: 700,
                      fontSize: '0.85rem',
                      cursor: 'pointer',
                      display: 'flex',
                      alignItems: 'center',
                      justifyContent: 'center',
                      gap: '0.4rem',
                      boxShadow: '0 2px 6px rgba(15, 23, 42, 0.2)'
                    }}
                  >
                    <Icons.Receipt size={16} />
                    <span>Print Bill Only</span>
                  </button>

                  <button
                    type="button"
                    disabled={cart.length === 0 || (settlePaymentMode === 'Split' && !isSplitMatched)}
                    onClick={handleSettleAndComplete}
                    style={{
                      flex: 1.6,
                      padding: '0.75rem',
                      borderRadius: '10px',
                      border: 'none',
                      backgroundColor: (cart.length === 0 || (settlePaymentMode === 'Split' && !isSplitMatched)) ? '#cbd5e1' : '#10b981',
                      color: 'white',
                      fontWeight: 800,
                      fontSize: '0.85rem',
                      cursor: (cart.length === 0 || (settlePaymentMode === 'Split' && !isSplitMatched)) ? 'not-allowed' : 'pointer',
                      display: 'flex',
                      alignItems: 'center',
                      justifyContent: 'center',
                      gap: '0.4rem',
                      boxShadow: (cart.length === 0 || (settlePaymentMode === 'Split' && !isSplitMatched)) ? 'none' : '0 2px 8px rgba(16, 185, 129, 0.35)'
                    }}
                  >
                    <Icons.CheckCircle2 size={16} />
                    <span>Confirm & Complete Settlement</span>
                  </button>
                </div>

                <button
                  type="button"
                  onClick={() => {
                    setShowSettleModal(false);
                    setOrderToast({
                      message: 'Settlement cancelled. Order remains active and table remains occupied.',
                      type: 'success'
                    });
                    setTimeout(() => setOrderToast(null), 3000);
                  }}
                  style={{
                    width: '100%',
                    padding: '0.65rem',
                    borderRadius: '10px',
                    border: '1px solid #cbd5e1',
                    backgroundColor: 'white',
                    color: '#475569',
                    fontWeight: 700,
                    fontSize: '0.82rem',
                    cursor: 'pointer'
                  }}
                >
                  Cancel Payment (Keep Order Active & Table Occupied)
                </button>
              </div>
            </div>
          </div>
        );
      })()}

      {/* Left Menu Section */}
      <div style={{ flex: 1, minWidth: 0, display: 'flex', flexDirection: 'column' }}>
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '1.25rem', gap: '0.75rem', flexWrap: 'wrap', width: '100%', minWidth: 0 }}>
            <div style={{ display: 'flex', alignItems: 'center', overflowX: 'auto', WebkitOverflowScrolling: 'touch', scrollbarWidth: 'none', maxWidth: '100%', minWidth: 0 }}>
              <div style={{ display: 'inline-flex', backgroundColor: '#f1f5f9', borderRadius: '10px', padding: '0.3rem', gap: '0.25rem', flexShrink: 0 }}>
                <button onClick={() => setViewMode('Tables')} style={{ padding: '0.5rem 0.9rem', border: 'none', borderRadius: '8px', fontWeight: 700, fontSize: '0.875rem', cursor: 'pointer', backgroundColor: viewMode === 'Tables' ? 'white' : 'transparent', color: viewMode === 'Tables' ? '#0f172a' : '#64748b', boxShadow: viewMode === 'Tables' ? '0 1px 3px rgba(0,0,0,0.1)' : 'none', display: 'flex', alignItems: 'center', gap: '0.4rem', whiteSpace: 'nowrap', flexShrink: 0 }}>
                  <Icons.LayoutGrid size={16} /> Tables
                </button>
                <button onClick={() => setViewMode('POS')} style={{ padding: '0.5rem 0.9rem', border: 'none', borderRadius: '8px', fontWeight: 700, fontSize: '0.875rem', cursor: 'pointer', backgroundColor: viewMode === 'POS' ? 'white' : 'transparent', color: viewMode === 'POS' ? '#0f172a' : '#64748b', boxShadow: viewMode === 'POS' ? '0 1px 3px rgba(0,0,0,0.1)' : 'none', display: 'flex', alignItems: 'center', gap: '0.4rem', whiteSpace: 'nowrap', flexShrink: 0 }}>
                  <Icons.Monitor size={16} /> Point of Sale
                </button>
                <button onClick={() => setViewMode('Reservations')} style={{ padding: '0.5rem 0.9rem', border: 'none', borderRadius: '8px', fontWeight: 700, fontSize: '0.875rem', cursor: 'pointer', backgroundColor: viewMode === 'Reservations' ? 'white' : 'transparent', color: viewMode === 'Reservations' ? '#0f172a' : '#64748b', boxShadow: viewMode === 'Reservations' ? '0 1px 3px rgba(0,0,0,0.1)' : 'none', display: 'flex', alignItems: 'center', gap: '0.4rem', whiteSpace: 'nowrap', flexShrink: 0 }}>
                  <Icons.Calendar size={16} /> Reservations
                </button>
                <button onClick={() => setViewMode('Deliveries')} style={{ padding: '0.5rem 0.9rem', border: 'none', borderRadius: '8px', fontWeight: 700, fontSize: '0.875rem', cursor: 'pointer', backgroundColor: viewMode === 'Deliveries' ? 'white' : 'transparent', color: viewMode === 'Deliveries' ? '#0f172a' : '#64748b', boxShadow: viewMode === 'Deliveries' ? '0 1px 3px rgba(0,0,0,0.1)' : 'none', display: 'flex', alignItems: 'center', gap: '0.4rem', whiteSpace: 'nowrap', flexShrink: 0 }}>
                  <Icons.Truck size={16} /> Deliveries
                  {activeDeliveryCount > 0 && (
                    <span style={{ backgroundColor: '#E88219', color: 'white', fontSize: '0.7rem', padding: '1px 6px', borderRadius: '10px', fontWeight: 800 }}>
                      {activeDeliveryCount}
                    </span>
                  )}
                </button>
              </div>
            </div>
            
            {viewMode === 'POS' && (
              <div style={{ display: 'flex', gap: '0.5rem', flex: '1 1 200px', minWidth: '180px', maxWidth: '340px' }}>
                <input 
                  type="text" 
                  value={searchQuery}
                  onChange={e => setSearchQuery(e.target.value)}
                  placeholder="Search dishes..." 
                  style={{ padding: '0.55rem 1rem', borderRadius: '8px', border: '1px solid #e2e8f0', outline: 'none', width: '100%', boxSizing: 'border-box', fontSize: '0.875rem' }}
                />
              </div>
            )}
        </div>

        {viewMode === 'POS' && (
          <>
            {/* Categories */}
            <div style={{ display: 'flex', gap: '0.75rem', overflowX: 'auto', paddingBottom: '0.5rem', marginBottom: '1rem', scrollbarWidth: 'none' }}>
              <button 
                onClick={() => setSelectedCategory(null)}
                style={{ flexShrink: 0, padding: '0.5rem 1.1rem', borderRadius: '20px', border: 'none', fontWeight: 700, cursor: 'pointer', backgroundColor: selectedCategory === null ? '#E88219' : '#f1f5f9', color: selectedCategory === null ? 'white' : '#475569', boxShadow: selectedCategory === null ? '0 2px 8px rgba(232, 130, 25, 0.35)' : 'none', transition: 'all 0.2s' }}>
                All Items
              </button>
              {categories.map(cat => (
                <button 
                  key={cat.id}
                  onClick={() => setSelectedCategory(cat.id)}
                  style={{ flexShrink: 0, padding: '0.5rem 1.1rem', borderRadius: '20px', border: 'none', fontWeight: 700, cursor: 'pointer', backgroundColor: selectedCategory === cat.id ? '#E88219' : '#f1f5f9', color: selectedCategory === cat.id ? 'white' : '#475569', boxShadow: selectedCategory === cat.id ? '0 2px 8px rgba(232, 130, 25, 0.35)' : 'none', transition: 'all 0.2s' }}>
                  {cat.name}
                </button>
              ))}
            </div>

            {/* Dishes Grid */}
            {dishes.length === 0 ? (
              <div style={{ minHeight: '360px', display: 'flex', flexDirection: 'column', alignItems: 'center', justifyContent: 'center', backgroundColor: 'white', borderRadius: '16px', border: '1px dashed #cbd5e1', padding: '2rem', textAlign: 'center' }}>
                <div style={{ backgroundColor: '#fff7ed', padding: '1rem', borderRadius: '50%', marginBottom: '1rem', color: '#E88219' }}>
                  <Icons.UtensilsCrossed size={48} />
                </div>
                <h3 style={{ margin: '0 0 0.5rem 0', color: '#0f172a', fontSize: '1.25rem', fontWeight: 800 }}>No Dishes Found</h3>
                <p style={{ color: '#64748b', fontSize: '0.9rem', maxWidth: '420px', margin: '0 0 1.5rem 0' }}>
                  Add your restaurant dishes in the Menu Management module, or load our instant sample menu to test ordering right now.
                </p>
                <div style={{ display: 'flex', gap: '0.75rem', flexWrap: 'wrap', justifyContent: 'center' }}>
                  <button
                    type="button"
                    onClick={handleSeedSampleMenu}
                    disabled={isSeedingMenu}
                    style={{
                      display: 'flex',
                      alignItems: 'center',
                      gap: '0.5rem',
                      backgroundColor: '#E88219',
                      color: 'white',
                      border: 'none',
                      padding: '0.75rem 1.25rem',
                      borderRadius: '10px',
                      fontWeight: 700,
                      fontSize: '0.9rem',
                      cursor: isSeedingMenu ? 'not-allowed' : 'pointer',
                      boxShadow: '0 4px 12px rgba(232, 130, 25, 0.3)',
                      transition: 'all 0.15s ease'
                    }}
                  >
                    <Icons.Sparkles size={18} />
                    <span>{isSeedingMenu ? 'Seeding Sample Dishes...' : 'Load Sample Menu (Instant Demo)'}</span>
                  </button>

                  <button
                    type="button"
                    onClick={() => navigate('/res-inventory')}
                    style={{
                      display: 'flex',
                      alignItems: 'center',
                      gap: '0.5rem',
                      backgroundColor: '#f1f5f9',
                      color: '#334155',
                      border: '1px solid #cbd5e1',
                      padding: '0.75rem 1.25rem',
                      borderRadius: '10px',
                      fontWeight: 700,
                      fontSize: '0.9rem',
                      cursor: 'pointer'
                    }}
                  >
                    <Icons.Settings size={18} />
                    <span>Go to Menu Management</span>
                  </button>
                </div>
              </div>
            ) : (
              <div style={{ 
                display: 'grid', 
                gridTemplateColumns: 'repeat(auto-fill, minmax(210px, 1fr))', 
                gap: '1.25rem', 
                minHeight: '380px',
                maxHeight: '580px', 
                overflowY: 'auto', 
                padding: '0.25rem 0.5rem 0.75rem 0.25rem',
                alignContent: 'start',
                scrollbarWidth: 'thin'
              }}>
                {filteredDishes.map(dish => {
                  const cartItem = cart.find(c => c.dish.id === dish.id);
                  const inCartQty = cartItem ? cartItem.quantity : 0;

                  return (
                    <div 
                      key={dish.id} 
                      onClick={() => handleDishClick(dish, inCartQty)}
                      style={{ 
                        backgroundColor: 'white', 
                        borderRadius: '16px', 
                        padding: '1rem', 
                        boxShadow: inCartQty > 0 ? '0 0 0 2px #E88219, 0 4px 14px rgba(232, 130, 25, 0.2)' : '0 4px 6px -1px rgba(0,0,0,0.05)', 
                        display: 'flex', 
                        flexDirection: 'column', 
                        position: 'relative',
                        minHeight: '260px',
                        boxSizing: 'border-box',
                        cursor: dish.isAvailable ? 'pointer' : 'not-allowed', 
                        transition: 'all 0.18s ease',
                        userSelect: 'none'
                      }}
                      onMouseOver={e => {
                        if (dish.isAvailable) {
                          e.currentTarget.style.transform = 'translateY(-3px)';
                          e.currentTarget.style.boxShadow = inCartQty > 0 ? '0 0 0 2px #E88219, 0 8px 22px rgba(232, 130, 25, 0.3)' : '0 10px 20px -3px rgba(0,0,0,0.1)';
                        }
                      }}
                      onMouseOut={e => {
                        e.currentTarget.style.transform = 'none';
                        e.currentTarget.style.boxShadow = inCartQty > 0 ? '0 0 0 2px #E88219, 0 4px 14px rgba(232, 130, 25, 0.2)' : '0 4px 6px -1px rgba(0,0,0,0.05)';
                      }}
                    >
                      {/* In-Cart Quantity Badge */}
                      {inCartQty > 0 && (
                        <div 
                          onClick={(e) => {
                            e.stopPropagation();
                            removeFromCart(dish.id);
                          }}
                          title="Click to remove from order"
                          style={{
                            position: 'absolute',
                            top: '12px',
                            right: '12px',
                            backgroundColor: '#E88219',
                            color: 'white',
                            padding: '3px 8px',
                            borderRadius: '12px',
                            fontSize: '0.72rem',
                            fontWeight: 800,
                            zIndex: 10,
                            boxShadow: '0 2px 6px rgba(232, 130, 25, 0.4)',
                            display: 'flex',
                            alignItems: 'center',
                            gap: '4px',
                            cursor: 'pointer'
                          }}
                        >
                          <span>{inCartQty} in order</span>
                          <Icons.X size={12} strokeWidth={3} />
                        </div>
                      )}

                      <div style={{ height: '140px', backgroundColor: '#f8fafc', borderRadius: '12px', marginBottom: '0.75rem', display: 'flex', alignItems: 'center', justifyContent: 'center', overflow: 'hidden', flexShrink: 0, position: 'relative' }}>
                        <DishImage dish={dish} alt={dish.name} size="card" style={{ border: 'none' }} />
                        {!dish.isAvailable && (
                          <div style={{ position: 'absolute', inset: 0, backgroundColor: 'rgba(255,255,255,0.7)', display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
                            <span style={{ backgroundColor: '#ef4444', color: 'white', padding: '0.25rem 0.5rem', borderRadius: '4px', fontSize: '0.75rem', fontWeight: 700 }}>Out of Stock</span>
                          </div>
                        )}
                      </div>

                      <h3 style={{ margin: '0 0 0.5rem 0', fontSize: '1rem', fontWeight: 700, color: '#1e293b', overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }} title={dish.name}>
                        {dish.name}
                      </h3>

                      <div style={{ marginTop: 'auto', display: 'flex', justifyContent: 'space-between', alignItems: 'center', paddingTop: '0.5rem' }}>
                        <span style={{ fontWeight: 800, color: '#E88219', fontSize: '1.15rem' }}>₹{dish.price}</span>
                        
                        {inCartQty === 0 ? (
                          <button 
                            type="button"
                            disabled={!dish.isAvailable}
                            onClick={(e) => {
                              e.stopPropagation();
                              addToCart(dish, 1);
                            }}
                            style={{ 
                              padding: '0.45rem 1rem', 
                              backgroundColor: dish.isAvailable ? '#E88219' : '#f1f5f9', 
                              color: dish.isAvailable ? 'white' : '#94a3b8', 
                              border: 'none', 
                              borderRadius: '8px', 
                              fontWeight: 800, 
                              fontSize: '0.825rem', 
                              cursor: dish.isAvailable ? 'pointer' : 'not-allowed', 
                              display: 'flex',
                              alignItems: 'center',
                              gap: '0.35rem',
                              whiteSpace: 'nowrap',
                              boxShadow: dish.isAvailable ? '0 2px 8px rgba(232, 130, 25, 0.3)' : 'none',
                              transition: 'all 0.15s ease'
                            }}
                          >
                            <Icons.Plus size={15} />
                            <span>Add</span>
                          </button>
                        ) : (
                          <div 
                            onClick={(e) => e.stopPropagation()}
                            style={{ 
                              display: 'flex', 
                              alignItems: 'center', 
                              backgroundColor: '#FFF7ED', 
                              border: '1.5px solid #E88219', 
                              borderRadius: '10px', 
                              overflow: 'hidden',
                              boxShadow: '0 2px 8px rgba(232, 130, 25, 0.25)' 
                            }}
                          >
                            <button
                              type="button"
                              onClick={() => updateQuantity(dish.id, -1)}
                              title={inCartQty === 1 ? "Remove from order" : "Decrease quantity"}
                              style={{
                                width: '32px',
                                height: '32px',
                                border: 'none',
                                backgroundColor: inCartQty === 1 ? '#fee2e2' : 'transparent',
                                color: inCartQty === 1 ? '#ef4444' : '#E88219',
                                fontSize: '1.15rem',
                                fontWeight: 800,
                                cursor: 'pointer',
                                display: 'flex',
                                alignItems: 'center',
                                justifyContent: 'center',
                                lineHeight: 1,
                                transition: 'all 0.15s ease'
                              }}
                            >
                              {inCartQty === 1 ? <Icons.Trash2 size={14} /> : '-'}
                            </button>
                            <span 
                              style={{
                                padding: '0 0.5rem',
                                fontWeight: 800,
                                fontSize: '0.95rem',
                                color: '#0f172a',
                                minWidth: '22px',
                                textAlign: 'center'
                              }}
                            >
                              {inCartQty}
                            </span>
                            <button
                              type="button"
                              onClick={() => updateQuantity(dish.id, 1)}
                              title="Increase quantity"
                              style={{
                                width: '32px',
                                height: '32px',
                                border: 'none',
                                backgroundColor: '#E88219',
                                color: 'white',
                                fontSize: '1.15rem',
                                fontWeight: 800,
                                cursor: 'pointer',
                                display: 'flex',
                                alignItems: 'center',
                                justifyContent: 'center',
                                lineHeight: 1
                              }}
                            >
                              +
                            </button>
                          </div>
                        )}
                      </div>
                    </div>
                  );
                })}
              </div>
            )}
          </>
        )}

        {viewMode === 'Tables' && (
          <div style={{ flex: 1, backgroundColor: '#f8fafc', borderRadius: '16px', position: 'relative', overflow: 'hidden', display: 'flex', flexDirection: 'column', border: '1px solid #e2e8f0' }}>
            {/* Top Floor Bar & Controls */}
            <div style={{
              display: 'flex',
              justifyContent: 'space-between',
              alignItems: 'center',
              padding: '1rem 1.5rem',
              backgroundColor: 'white',
              borderBottom: '1px solid #e2e8f0',
              flexWrap: 'wrap',
              gap: '1rem',
              position: 'relative'
            }}>
              
              {/* Center Status Legend */}
              <div style={{ display: 'flex', alignItems: 'center', backgroundColor: '#f8fafc', padding: '0.4rem 1.2rem', borderRadius: '32px', gap: '1.25rem', fontSize: '0.75rem', fontWeight: 700, color: '#475569', boxShadow: '0 1px 3px rgba(0,0,0,0.05)', border: '1px solid #e2e8f0', margin: '0 auto' }}>
                <div style={{ display: 'flex', alignItems: 'center', gap: '0.4rem' }}>
                  <span style={{ width: '8px', height: '8px', borderRadius: '50%', border: '2px solid #cbd5e1' }} /> Available
                </div>
                <div style={{ display: 'flex', alignItems: 'center', gap: '0.4rem' }}>
                  <span style={{ width: '8px', height: '8px', borderRadius: '50%', backgroundColor: '#f59e0b' }} /> Not Available
                </div>
                <div style={{ display: 'flex', alignItems: 'center', gap: '0.4rem' }}>
                  <span style={{ width: '8px', height: '8px', borderRadius: '50%', backgroundColor: '#1e293b' }} /> Reserved
                </div>
                <div style={{ display: 'flex', alignItems: 'center', gap: '0.4rem' }}>
                  <span style={{ width: '8px', height: '8px', borderRadius: '50%', backgroundColor: '#cbd5e1' }} /> Can't Select
                </div>
              </div>

              {/* Right Side Actions */}
              <div style={{ display: 'flex', alignItems: 'center', gap: '1rem', position: 'absolute', right: '1.5rem' }}>
                {/* Floor Switcher */}
                <div style={{ display: 'flex', backgroundColor: '#f1f5f9', padding: '0.2rem', borderRadius: '24px', gap: '0.2rem' }}>
                  {Array.from({ length: company?.totalFloors || 1 }, (_, i) => i + 1).map(floorNum => (
                    <button
                      key={floorNum}
                      onClick={() => setActiveFloor(floorNum)}
                      style={{
                        padding: '0.4rem 1.25rem',
                        border: 'none',
                        borderRadius: '20px',
                        fontWeight: 700,
                        fontSize: '0.75rem',
                        cursor: 'pointer',
                        backgroundColor: activeFloor === floorNum ? '#e2e8f0' : 'transparent',
                        color: activeFloor === floorNum ? '#334155' : '#94a3b8',
                        transition: 'all 0.15s ease'
                      }}
                    >
                      {floorNum}{floorNum === 1 ? 'st' : floorNum === 2 ? 'nd' : floorNum === 3 ? 'rd' : 'th'} Floor
                    </button>
                  ))}
                </div>

                {/* Configure Button */}
                <button
                  onClick={() => setIsSetupModalOpen(true)}
                  title="Configure Tables"
                  style={{
                    display: 'flex',
                    alignItems: 'center',
                    justifyContent: 'center',
                    width: '36px',
                    height: '36px',
                    backgroundColor: '#0f172a',
                    color: 'white',
                    border: 'none',
                    borderRadius: '50%',
                    cursor: 'pointer',
                    boxShadow: '0 2px 6px rgba(15, 23, 42, 0.2)'
                  }}
                >
                  <Icons.SlidersHorizontal size={16} />
                </button>
              </div>
            </div>

            {/* Subtitle / Overview */}
            <div style={{ padding: '0.85rem 1.5rem', display: 'flex', justifyContent: 'space-between', alignItems: 'center', borderBottom: '1px solid #f1f5f9' }}>
              <div>
                <span style={{ fontSize: '1.1rem', fontWeight: 800, color: '#0f172a' }}>Floor {activeFloor}</span>
                <span style={{ fontSize: '0.85rem', color: '#64748b', marginLeft: '0.75rem', fontWeight: 500 }}>
                  {tables.length} {tables.length === 1 ? 'table' : 'tables'} configured
                </span>
              </div>
              {tables.length > 0 && (
                <div style={{ fontSize: '0.8rem', color: '#E88219', fontWeight: 700 }}>
                  💡 Click any Free table to assign it for Dine-In
                </div>
              )}
            </div>

            {/* Table Area */}
            <div style={{ flex: 1, overflowY: 'auto', padding: '1rem', position: 'relative' }}>
              {loadingTables ? (
                <div style={{ display: 'flex', height: '100%', alignItems: 'center', justifyContent: 'center', color: '#64748b' }}>
                  Loading tables for Floor {activeFloor}...
                </div>
              ) : tables.length === 0 ? (
                <div style={{
                  display: 'flex',
                  flexDirection: 'column',
                  alignItems: 'center',
                  justifyContent: 'center',
                  height: '350px',
                  backgroundColor: 'white',
                  borderRadius: '16px',
                  border: '2px dashed #cbd5e1',
                  margin: '1.5rem',
                  padding: '2rem'
                }}>
                  <Icons.Armchair size={48} color="#94a3b8" style={{ marginBottom: '1rem' }} />
                  <h3 style={{ margin: '0 0 0.5rem 0', color: '#1e293b', fontSize: '1.1rem' }}>
                    No Tables Configured on Floor {activeFloor}
                  </h3>
                  <p style={{ margin: '0 0 1.5rem 0', color: '#64748b', fontSize: '0.875rem', textAlign: 'center', maxWidth: '360px' }}>
                    Get started by setting the table count and seating capacities for Floor {activeFloor}.
                  </p>
                  <button
                    onClick={() => setIsSetupModalOpen(true)}
                    style={{
                      padding: '0.75rem 1.5rem',
                      backgroundColor: '#E88219',
                      color: 'white',
                      border: 'none',
                      borderRadius: '10px',
                      fontWeight: 700,
                      fontSize: '0.9rem',
                      cursor: 'pointer',
                      display: 'flex',
                      alignItems: 'center',
                      gap: '0.5rem',
                      boxShadow: '0 4px 6px -1px rgba(14, 165, 233, 0.25)'
                    }}
                  >
                    <Icons.Plus size={16} /> Configure Floor {activeFloor} Tables
                  </button>
                </div>
              ) : (
                <FloorTableLayout
                  tables={tables}
                  selectedTableId={selectedTableId}
                  onSelectTable={handleSelectTable}
                  onStatusChange={handleTableStatusChange}
                  activeTableOrders={activeTableOrders}
                />
              )}
            </div>

            {/* Floating Action Bar when a table is selected */}
            {selectedTableId && (() => {
              const currentTable = tables.find(t => t.id === selectedTableId);
              const selectedTableOrder = selectedTableId ? (
                activeTableOrders[selectedTableId] ||
                activeTableOrders[Number(selectedTableId)] ||
                activeTableOrders[String(selectedTableId) as any] ||
                Object.values(activeTableOrders).find((o: any) => o?.tableId === selectedTableId || o?.tableName === selectedTableName)
              ) : null;
              const isOccupied = currentTable?.status === 'Occupied' || !!selectedTableOrder;
              const isReserved = currentTable?.status === 'Reserved';
              const isTableSettled = Boolean(
                (selectedTableOrder as any)?.isSettled ||
                (selectedTableOrder as any)?.status === 'Paid' ||
                (selectedTableOrder as any)?.status === 'Completed'
              );
              const todayStr = new Date().toISOString().split('T')[0];
              const tableReservation = reservations.find(r => r.tableId === selectedTableId && r.date === todayStr && r.status === 'Reserved');

              return (
                <div style={{
                  position: 'absolute',
                  bottom: '1.5rem',
                  left: '50%',
                  transform: 'translateX(-50%)',
                  backgroundColor: '#0f172a',
                  borderRadius: '32px',
                  padding: '0.5rem 0.75rem',
                  display: 'flex',
                  alignItems: 'center',
                  gap: '0.75rem',
                  boxShadow: '0 20px 25px -5px rgba(0,0,0,0.3)',
                  zIndex: 50,
                  maxWidth: '92%',
                  flexWrap: 'wrap'
                }}>
                  <span style={{ color: 'white', fontSize: '0.875rem', paddingLeft: '0.5rem', fontWeight: 600 }}>Table:</span>
                  <div style={{
                    backgroundColor: 'white',
                    padding: '0.35rem 0.75rem',
                    borderRadius: '24px',
                    display: 'flex',
                    alignItems: 'center',
                    gap: '0.5rem',
                    fontWeight: 700,
                    fontSize: '0.875rem',
                    color: '#0f172a'
                  }}>
                    <div style={{ display: 'flex', gap: '0.4rem', alignItems: 'center' }}>
                      <input
                        value={selectedTableName}
                        onChange={(e) => setSelectedTableName(e.target.value)}
                        placeholder="Table Name / ID"
                        title="Enter Table Name/ID"
                        style={{ border: '1px solid #e2e8f0', borderRadius: '6px', backgroundColor: '#f8fafc', padding: '0.2rem 0.4rem', outline: 'none', fontWeight: 700, fontSize: '0.85rem', color: '#0f172a', width: '95px' }}
                      />
                      <select
                        value={editingTableSeats}
                        onChange={(e) => setEditingTableSeats(parseInt(e.target.value) || 4)}
                        title="Select Seats Capacity"
                        style={{ border: '1px solid #e2e8f0', backgroundColor: '#f1f5f9', borderRadius: '6px', padding: '0.2rem 0.35rem', outline: 'none', fontWeight: 600, fontSize: '0.8rem', color: '#334155' }}
                      >
                        {[1, 2, 3, 4, 5, 6, 8, 10, 12, 16].map(cap => (
                          <option key={cap} value={cap}>{cap} Seats</option>
                        ))}
                      </select>
                      <button
                        onClick={async () => {
                          const cleanName = selectedTableName.trim() || `Table ${currentTable?.position || 1}`;
                          await handleUpdateTableCapacity(selectedTableId, editingTableSeats, cleanName);
                          setTableUpdatedSaved(true);
                          setTimeout(() => setTableUpdatedSaved(false), 2000);
                        }}
                        style={{
                          backgroundColor: tableUpdatedSaved ? '#10b981' : '#E88219',
                          color: 'white',
                          border: 'none',
                          padding: '0.28rem 0.75rem',
                          borderRadius: '14px',
                          fontWeight: 800,
                          fontSize: '0.8rem',
                          cursor: 'pointer',
                          display: 'flex',
                          alignItems: 'center',
                          gap: '4px',
                          boxShadow: '0 2px 6px rgba(232, 130, 25, 0.3)'
                        }}
                      >
                        {tableUpdatedSaved ? <><Icons.Check size={13} /> OK Saved!</> : 'OK'}
                      </button>
                    </div>
                    {isReserved && (
                      <span style={{ backgroundColor: '#1e293b', color: '#f8fafc', padding: '2px 8px', borderRadius: '12px', fontSize: '0.7rem', fontWeight: 700 }}>
                        Reserved {tableReservation ? `(${tableReservation.customerName})` : ''}
                      </span>
                    )}
                    {isOccupied && !isTableSettled && (
                      <span style={{ backgroundColor: '#fef3c7', color: '#b45309', padding: '2px 8px', borderRadius: '12px', fontSize: '0.7rem', fontWeight: 700 }}>
                        Occupied
                      </span>
                    )}
                    {isOccupied && isTableSettled && (
                      <span style={{ backgroundColor: '#dcfce7', color: '#15803d', padding: '2px 8px', borderRadius: '12px', fontSize: '0.7rem', fontWeight: 700 }}>
                        Paid • Ready to Clear
                      </span>
                    )}
                    <Icons.X
                      size={16}
                      style={{ cursor: 'pointer', color: '#64748b', marginLeft: '0.25rem' }}
                      onClick={() => {
                        setSelectedTableId(null);
                        setSelectedTableName('');
                      }}
                    />
                  </div>

                  {/* Actions depending on table status */}
                  {!isReserved && !isOccupied && (
                    <button
                      onClick={() => openNewReservationModal(selectedTableId)}
                      style={{
                        backgroundColor: '#6366f1',
                        color: 'white',
                        border: 'none',
                        padding: '0.5rem 1rem',
                        borderRadius: '24px',
                        display: 'flex',
                        alignItems: 'center',
                        gap: '0.4rem',
                        fontWeight: 600,
                        fontSize: '0.875rem',
                        cursor: 'pointer'
                      }}
                    >
                      <Icons.CalendarPlus size={16} /> Reserve
                    </button>
                  )}

                  {isReserved && (
                    <>
                      <button
                        onClick={async () => {
                          if (tableReservation) {
                            await handleSeatReservation(tableReservation);
                          } else {
                            if (!(await handleTableStatusChange(selectedTableId, 'Occupied'))) return;
                            setOrderType('Dine-In');
                            setViewMode('POS');
                          }
                        }}
                        style={{
                          backgroundColor: '#10b981',
                          color: 'white',
                          border: 'none',
                          padding: '0.5rem 1rem',
                          borderRadius: '24px',
                          display: 'flex',
                          alignItems: 'center',
                          gap: '0.4rem',
                          fontWeight: 600,
                          fontSize: '0.875rem',
                          cursor: 'pointer'
                        }}
                      >
                        <Icons.UserCheck size={16} /> Seat Guest
                      </button>
                      <button
                        onClick={async () => {
                          if (tableReservation) {
                            await handleCancelReservation(tableReservation);
                          } else {
                            const activeOrder = activeTableOrders ? activeTableOrders[selectedTableId] : null;
                            const activeItems = activeOrder?.items || [];
                            const activeTotal = (activeOrder as any)?.totalAmount || (activeOrder as any)?.total || 0;
                            if (activeItems.length > 0 || activeTotal > 0) {
                              alert('Cannot release table: Table has an active order with unsettled items. Settle the bill and complete payment first.');
                              return;
                            }
                            await handleTableStatusChange(selectedTableId, 'Free');
                          }
                        }}
                        style={{
                          backgroundColor: '#ef4444',
                          color: 'white',
                          border: 'none',
                          padding: '0.5rem 0.9rem',
                          borderRadius: '24px',
                          display: 'flex',
                          alignItems: 'center',
                          gap: '0.4rem',
                          fontWeight: 600,
                          fontSize: '0.875rem',
                          cursor: 'pointer'
                        }}
                      >
                        <Icons.XCircle size={16} /> Release Table
                      </button>
                    </>
                  )}

                  {isOccupied && !isTableSettled && (
                    <button
                      onClick={() => {
                        if (selectedTableId && activeTableOrders[selectedTableId]) {
                          setCart(activeTableOrders[selectedTableId].items || []);
                        }
                        handlePrintBill();
                      }}
                      style={{
                        backgroundColor: '#0f172a',
                        color: 'white',
                        border: 'none',
                        padding: '0.5rem 1rem',
                        borderRadius: '24px',
                        display: 'flex',
                        alignItems: 'center',
                        gap: '0.4rem',
                        fontWeight: 600,
                        fontSize: '0.875rem',
                        cursor: 'pointer'
                      }}
                    >
                      <Icons.Receipt size={16} /> Print Bill
                    </button>
                  )}

                  {isOccupied && !isTableSettled && (
                    <button
                      onClick={() => {
                        setOrderType('Dine-In');
                        if (selectedTableId && activeTableOrders[selectedTableId]) {
                          setCart(activeTableOrders[selectedTableId].items || []);
                        }
                        openSettleModal();
                      }}
                      style={{
                        backgroundColor: '#10b981',
                        color: 'white',
                        border: 'none',
                        padding: '0.5rem 1rem',
                        borderRadius: '24px',
                        display: 'flex',
                        alignItems: 'center',
                        gap: '0.4rem',
                        fontWeight: 700,
                        fontSize: '0.875rem',
                        cursor: 'pointer',
                        boxShadow: '0 2px 8px rgba(16, 185, 129, 0.35)'
                      }}
                    >
                      <Icons.CreditCard size={16} /> Settle & Pay
                    </button>
                  )}

                  {isOccupied && isTableSettled && (
                    <button
                      onClick={() => handleClearTableSession(selectedTableId, selectedTableName)}
                      style={{
                        backgroundColor: '#ef4444',
                        color: 'white',
                        border: 'none',
                        padding: '0.5rem 1.25rem',
                        borderRadius: '24px',
                        display: 'flex',
                        alignItems: 'center',
                        gap: '0.4rem',
                        fontWeight: 700,
                        fontSize: '0.875rem',
                        cursor: 'pointer',
                        boxShadow: '0 2px 8px rgba(239, 68, 68, 0.4)'
                      }}
                    >
                      <Icons.XCircle size={16} /> Release & Clear Table
                    </button>
                  )}

                  {!isTableSettled && (
                    <button
                      onClick={() => {
                        setOrderType('Dine-In');
                        setViewMode('POS');
                        const existing = selectedTableId ? (
                          activeTableOrders[selectedTableId] ||
                          Object.values(activeTableOrders).find(o => o.tableId === selectedTableId || o.tableName === selectedTableName)
                        ) : null;
                        if (existing && existing.items) {
                          setCart(existing.items);
                          setResumedOrderId(existing.orderId);
                          setResumedOrderCreatedAt(existing.createdAt);
                        }
                      }}
                      style={{
                        backgroundColor: isOccupied ? '#E88219' : '#3b82f6',
                        color: 'white',
                        border: 'none',
                        padding: '0.5rem 1.25rem',
                        borderRadius: '24px',
                        display: 'flex',
                        alignItems: 'center',
                        gap: '0.5rem',
                        fontWeight: 700,
                        fontSize: '0.875rem',
                        cursor: 'pointer',
                        boxShadow: isOccupied ? '0 2px 8px rgba(232, 130, 25, 0.35)' : 'none'
                      }}
                    >
                      <Icons.PlusCircle size={16} />
                      <span>{isOccupied ? 'Add Items to Bill' : 'Start Order (POS)'}</span>
                      <Icons.ArrowRight size={16} />
                    </button>
                  )}
                </div>
              );
            })()}
          </div>
        )}

        {viewMode === 'Reservations' && (
          <div style={{ flex: 1, display: 'flex', flexDirection: 'column', gap: '1rem', backgroundColor: '#f8fafc', borderRadius: '16px', border: '1px solid #e2e8f0', padding: '1.5rem', overflow: 'hidden' }}>
            {/* Header & Controls */}
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: '1rem' }}>
              <div>
                <h2 style={{ margin: 0, fontSize: '1.25rem', fontWeight: 800, color: '#0f172a' }}>Table Reservations</h2>
                <p style={{ margin: '0.25rem 0 0 0', fontSize: '0.85rem', color: '#64748b' }}>
                  Manage guest bookings. Today's bookings automatically reserve tables on the floor plan.
                </p>
              </div>

              <div style={{ display: 'flex', alignItems: 'center', gap: '0.75rem' }}>
                {/* Filter Tabs */}
                <div style={{ display: 'flex', backgroundColor: '#e2e8f0', borderRadius: '24px', padding: '0.2rem', gap: '0.2rem' }}>
                  {(['Today', 'Upcoming', 'All'] as const).map(tab => {
                    const todayStr = new Date().toISOString().split('T')[0];
                    let count = 0;
                    if (tab === 'Today') count = reservations.filter(r => r.date === todayStr).length;
                    else if (tab === 'Upcoming') count = reservations.filter(r => r.date > todayStr).length;
                    else count = reservations.length;

                    const isActive = reservationFilter === tab;
                    return (
                      <button
                        key={tab}
                        onClick={() => setReservationFilter(tab)}
                        style={{
                          padding: '0.4rem 0.9rem',
                          borderRadius: '20px',
                          border: 'none',
                          fontWeight: 700,
                          fontSize: '0.75rem',
                          cursor: 'pointer',
                          backgroundColor: isActive ? 'white' : 'transparent',
                          color: isActive ? '#0f172a' : '#64748b',
                          boxShadow: isActive ? '0 1px 3px rgba(0,0,0,0.1)' : 'none',
                          display: 'flex',
                          alignItems: 'center',
                          gap: '0.35rem'
                        }}
                      >
                        {tab}
                        <span style={{
                          backgroundColor: isActive ? '#E88219' : '#cbd5e1',
                          color: isActive ? 'white' : '#475569',
                          borderRadius: '10px',
                          padding: '1px 6px',
                          fontSize: '0.65rem',
                          fontWeight: 700
                        }}>
                          {count}
                        </span>
                      </button>
                    );
                  })}
                </div>

                {/* New Reservation Button */}
                <button
                  onClick={() => openNewReservationModal()}
                  style={{
                    backgroundColor: '#E88219',
                    color: 'white',
                    border: 'none',
                    borderRadius: '24px',
                    padding: '0.55rem 1.25rem',
                    fontWeight: 700,
                    fontSize: '0.85rem',
                    cursor: 'pointer',
                    display: 'flex',
                    alignItems: 'center',
                    gap: '0.5rem',
                    boxShadow: '0 2px 8px rgba(232, 130, 25, 0.3)'
                  }}
                >
                  <Icons.Plus size={16} /> New Reservation
                </button>
              </div>
            </div>

            {/* List / Grid of Reservations */}
            <div style={{ flex: 1, overflowY: 'auto', paddingRight: '0.25rem' }}>
              {(() => {
                const todayStr = new Date().toISOString().split('T')[0];
                const filtered = reservations.filter(r => {
                  if (reservationFilter === 'Today') return r.date === todayStr;
                  if (reservationFilter === 'Upcoming') return r.date > todayStr;
                  return true;
                });

                if (filtered.length === 0) {
                  return (
                    <div style={{
                      height: '100%',
                      minHeight: '320px',
                      display: 'flex',
                      flexDirection: 'column',
                      alignItems: 'center',
                      justifyContent: 'center',
                      backgroundColor: 'white',
                      borderRadius: '16px',
                      border: '2px dashed #cbd5e1',
                      padding: '2rem',
                      textAlign: 'center'
                    }}>
                      <div style={{ width: '56px', height: '56px', borderRadius: '50%', backgroundColor: '#FFF7ED', display: 'flex', alignItems: 'center', justifyContent: 'center', marginBottom: '1rem' }}>
                        <Icons.CalendarDays size={28} color="#E88219" />
                      </div>
                      <h3 style={{ margin: '0 0 0.5rem 0', color: '#1e293b', fontSize: '1.1rem', fontWeight: 700 }}>
                        {reservationFilter === 'Today' ? 'No Reservations For Today' : reservationFilter === 'Upcoming' ? 'No Upcoming Reservations' : 'No Reservations Yet'}
                      </h3>
                      <p style={{ margin: '0 0 1.5rem 0', color: '#64748b', fontSize: '0.875rem', maxWidth: '360px' }}>
                        Add a new reservation to book a table for guests and keep your dining room organized.
                      </p>
                      <button
                        onClick={() => openNewReservationModal()}
                        style={{
                          padding: '0.65rem 1.4rem',
                          backgroundColor: '#E88219',
                          color: 'white',
                          border: 'none',
                          borderRadius: '24px',
                          fontWeight: 700,
                          fontSize: '0.875rem',
                          cursor: 'pointer',
                          display: 'flex',
                          alignItems: 'center',
                          gap: '0.5rem',
                          boxShadow: '0 2px 6px rgba(232, 130, 25, 0.3)'
                        }}
                      >
                        <Icons.Plus size={16} /> + New Reservation
                      </button>
                    </div>
                  );
                }

                return (
                  <div style={{
                    display: 'grid',
                    gridTemplateColumns: 'repeat(auto-fill, minmax(320px, 1fr))',
                    gap: '1rem'
                  }}>
                    {filtered.map(res => {
                      const isToday = res.date === todayStr;
                      return (
                        <div
                          key={res.id}
                          style={{
                            backgroundColor: 'white',
                            borderRadius: '12px',
                            border: res.status === 'Reserved' ? '1px solid #93c5fd' : '1px solid #e2e8f0',
                            padding: '1.25rem',
                            display: 'flex',
                            flexDirection: 'column',
                            gap: '0.75rem',
                            boxShadow: '0 2px 4px rgba(0,0,0,0.03)',
                            position: 'relative'
                          }}
                        >
                          {/* Card Header: Table & Status */}
                          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
                            <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
                              <span style={{
                                backgroundColor: '#0f172a',
                                color: 'white',
                                padding: '4px 10px',
                                borderRadius: '8px',
                                fontSize: '0.8rem',
                                fontWeight: 800,
                                display: 'flex',
                                alignItems: 'center',
                                gap: '0.4rem'
                              }}>
                                <Icons.UtensilsCrossed size={12} />
                                {res.tableName}
                              </span>
                              <span style={{ fontSize: '0.75rem', color: '#64748b', fontWeight: 600 }}>
                                {res.guests} {res.guests === 1 ? 'Guest' : 'Guests'}
                              </span>
                            </div>

                            {/* Status Badge */}
                            <span style={{
                              padding: '3px 10px',
                              borderRadius: '12px',
                              fontSize: '0.72rem',
                              fontWeight: 700,
                              backgroundColor: res.status === 'Reserved' ? '#1e293b' : res.status === 'Seated' ? '#ecfdf5' : '#f1f5f9',
                              color: res.status === 'Reserved' ? '#ffffff' : res.status === 'Seated' ? '#059669' : '#64748b',
                              display: 'flex',
                              alignItems: 'center',
                              gap: '0.3rem'
                            }}>
                              {res.status === 'Reserved' && <Icons.Clock size={10} />}
                              {res.status === 'Seated' && <Icons.Check size={10} />}
                              {res.status}
                            </span>
                          </div>

                          {/* Customer Details */}
                          <div>
                            <div style={{ fontSize: '1rem', fontWeight: 800, color: '#1e293b' }}>
                              {res.customerName}
                            </div>
                            <div style={{ display: 'flex', alignItems: 'center', gap: '0.4rem', color: '#64748b', fontSize: '0.8rem', marginTop: '0.2rem' }}>
                              <Icons.Phone size={12} />
                              {res.phone}
                            </div>
                          </div>

                          {/* Date & Time pill */}
                          <div style={{
                            backgroundColor: '#f8fafc',
                            padding: '0.5rem 0.75rem',
                            borderRadius: '8px',
                            display: 'flex',
                            alignItems: 'center',
                            justifyContent: 'space-between',
                            fontSize: '0.75rem',
                            color: '#334155',
                            border: '1px solid #f1f5f9'
                          }}>
                            <div style={{ display: 'flex', alignItems: 'center', gap: '0.4rem' }}>
                              <Icons.Calendar size={13} color="#E88219" />
                              <span style={{ fontWeight: 700 }}>
                                {isToday ? 'Today' : res.date}
                              </span>
                            </div>
                            <div style={{ display: 'flex', alignItems: 'center', gap: '0.4rem' }}>
                              <Icons.Clock size={13} color="#E88219" />
                              <span style={{ fontWeight: 700 }}>{res.time}</span>
                            </div>
                          </div>

                          {/* Optional Notes */}
                          {res.notes && (
                            <div style={{ fontSize: '0.75rem', color: '#64748b', fontStyle: 'italic', backgroundColor: '#fffbeb', padding: '0.4rem 0.6rem', borderRadius: '6px', border: '1px solid #fef3c7' }}>
                              "{res.notes}"
                            </div>
                          )}

                          {/* Action Buttons */}
                          <div style={{ display: 'flex', gap: '0.5rem', marginTop: 'auto', paddingTop: '0.5rem', borderTop: '1px solid #f1f5f9' }}>
                            {res.status === 'Reserved' ? (
                              <>
                                <button
                                  onClick={() => handleSeatReservation(res)}
                                  style={{
                                    flex: 1,
                                    padding: '0.5rem',
                                    backgroundColor: '#10b981',
                                    color: 'white',
                                    border: 'none',
                                    borderRadius: '6px',
                                    fontWeight: 700,
                                    fontSize: '0.75rem',
                                    cursor: 'pointer',
                                    display: 'flex',
                                    alignItems: 'center',
                                    justifyContent: 'center',
                                    gap: '0.4rem'
                                  }}
                                >
                                  <Icons.UserCheck size={13} /> Seat Guest
                                </button>
                                <button
                                  onClick={() => handleCancelReservation(res)}
                                  style={{
                                    padding: '0.5rem 0.75rem',
                                    backgroundColor: '#fee2e2',
                                    color: '#b91c1c',
                                    border: 'none',
                                    borderRadius: '6px',
                                    fontWeight: 700,
                                    fontSize: '0.75rem',
                                    cursor: 'pointer'
                                  }}
                                >
                                  Cancel
                                </button>
                              </>
                            ) : res.status === 'Seated' ? (
                              <button
                                onClick={() => {
                                  setSelectedTableId(res.tableId);
                                  setSelectedTableName(res.tableName);
                                  setOrderType('Dine-In');
                                  setViewMode('POS');
                                }}
                                style={{
                                  flex: 1,
                                  padding: '0.5rem',
                                  backgroundColor: '#E88219',
                                  color: 'white',
                                  border: 'none',
                                  borderRadius: '6px',
                                  fontWeight: 700,
                                  fontSize: '0.75rem',
                                  cursor: 'pointer',
                                  display: 'flex',
                                  alignItems: 'center',
                                  justifyContent: 'center',
                                  gap: '0.4rem'
                                }}
                              >
                                View Table in POS <Icons.ArrowRight size={13} />
                              </button>
                            ) : (
                              <div style={{ fontSize: '0.75rem', color: '#94a3b8', fontStyle: 'italic', padding: '0.25rem 0' }}>
                                Reservation Cancelled
                              </div>
                            )}
                          </div>
                        </div>
                      );
                    })}
                  </div>
                );
              })()}
            </div>
          </div>
        )}

        {viewMode === 'Deliveries' && (
          <div style={{ flex: 1, backgroundColor: 'white', borderRadius: '16px', border: '1px solid #e2e8f0', overflowY: 'auto', padding: '1.25rem' }}>
            <DeliveryManagement />
          </div>
        )}
      </div>

      {/* Right Order Sidebar */}
      <div className="pos-cart-sidebar" style={{ 
        width: '350px', 
        flexShrink: 0,
        backgroundColor: 'white', 
        borderRadius: '16px', 
        padding: '1.5rem', 
        display: 'flex', 
        flexDirection: 'column', 
        boxShadow: '0 4px 20px rgba(0,0,0,0.03)',
        position: 'sticky',
        top: 0,
        maxHeight: 'calc(100vh - 120px)'
      }}>
        <h2 style={{ fontSize: '1.25rem', fontWeight: 700, color: '#1e293b', margin: '0 0 1.5rem 0' }}>Current Order</h2>
        
        {/* Order Type Toggle */}
        <div style={{ display: 'flex', backgroundColor: '#f1f5f9', borderRadius: '8px', padding: '0.25rem', marginBottom: '1.5rem' }}>
          <button 
            onClick={() => setOrderType('Dine-In')}
            style={{ flex: 1, padding: '0.5rem', border: 'none', borderRadius: '6px', fontWeight: 600, cursor: 'pointer', backgroundColor: orderType === 'Dine-In' ? 'white' : 'transparent', color: orderType === 'Dine-In' ? '#1e293b' : '#64748b', boxShadow: orderType === 'Dine-In' ? '0 1px 3px rgba(0,0,0,0.1)' : 'none', display: 'flex', alignItems: 'center', justifyContent: 'center', gap: '0.5rem' }}>
            Dine-In
          </button>
          <button onClick={() => { setOrderType('Takeaway'); setSelectedTableId(null); setSelectedTableName(''); }} style={{ flex: 1, padding: '0.5rem', border: 'none', borderRadius: '6px', fontWeight: 600, cursor: 'pointer', backgroundColor: orderType === 'Takeaway' ? 'white' : 'transparent', color: orderType === 'Takeaway' ? '#1e293b' : '#64748b', boxShadow: orderType === 'Takeaway' ? '0 1px 3px rgba(0,0,0,0.1)' : 'none', display: 'flex', alignItems: 'center', justifyContent: 'center', gap: '0.5rem' }}>Takeaway</button>
          <button onClick={() => { setOrderType('Delivery'); setSelectedTableId(null); setSelectedTableName(''); if (!deliveryCustomerName) setIsDeliveryModalOpen(true); }} style={{ flex: 1, padding: '0.5rem', border: 'none', borderRadius: '6px', fontWeight: 600, cursor: 'pointer', backgroundColor: orderType === 'Delivery' ? 'white' : 'transparent', color: orderType === 'Delivery' ? '#1e293b' : '#64748b', boxShadow: orderType === 'Delivery' ? '0 1px 3px rgba(0,0,0,0.1)' : 'none', display: 'flex', alignItems: 'center', justifyContent: 'center', gap: '0.5rem' }}>Delivery</button>
        </div>
        
        {orderType === 'Dine-In' && (
          <div style={{
            marginBottom: '1.25rem',
            padding: '0.75rem',
            backgroundColor: '#f8fafc',
            borderRadius: '10px',
            border: (selectedTableId && activeTableOrders[selectedTableId]) ? '1.5px solid #fed7aa' : '1px solid #e2e8f0'
          }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
              <span style={{ fontSize: '0.85rem', fontWeight: 600, color: '#475569' }}>Selected Table:</span>
              <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
                <span style={{ fontSize: '0.875rem', fontWeight: 700, color: selectedTableName ? '#E88219' : '#94a3b8' }}>
                  {selectedTableName || 'None'}
                </span>
                {selectedTableName ? (
                  <Icons.X
                    size={14}
                    style={{ cursor: 'pointer', color: '#64748b' }}
                    onClick={() => {
                      setSelectedTableId(null);
                      setSelectedTableName('');
                      setCart([]);
                      setResumedOrderId(null);
                      setResumedOrderCreatedAt(null);
                    }}
                  />
                ) : (
                  <button
                    onClick={() => setViewMode('Tables')}
                    style={{
                      border: '1px solid #FED7AA',
                      backgroundColor: '#FFF7ED',
                      color: '#E88219',
                      borderRadius: '4px',
                      fontSize: '0.75rem',
                      padding: '2px 8px',
                      fontWeight: 700,
                      cursor: 'pointer'
                    }}
                  >
                    Choose
                  </button>
                )}
              </div>
            </div>
            {selectedTableId && (() => {
              const existing = activeTableOrders[selectedTableId] ||
                Object.values(activeTableOrders).find(o => o.tableId === selectedTableId || o.tableName === selectedTableName);
              if (!existing) return null;
              const isSettled = (existing as any).isSettled || (existing as any).status === 'Paid' || (existing as any).status === 'Completed';
              if (isSettled) return null;
              return (
                <div style={{ marginTop: '0.35rem', paddingTop: '0.35rem', borderTop: '1px dashed #fed7aa', display: 'flex', justifyContent: 'space-between', alignItems: 'center', fontSize: '0.75rem' }}>
                  <span style={{ color: '#ea580c', fontWeight: 700 }}>
                    Active Dining Session #{existing.orderId}
                  </span>
                  <div style={{ display: 'flex', alignItems: 'center', gap: '0.4rem' }}>
                    <span style={{ backgroundColor: '#fff7ed', color: '#b45309', padding: '1px 6px', borderRadius: '4px', fontWeight: 600 }}>
                      Occupied
                    </span>
                  </div>
                </div>
              );
            })()}
          </div>
        )}

        {orderType === 'Delivery' && (
          <div style={{ marginBottom: '1.25rem', padding: '0.75rem', backgroundColor: '#f0fdf4', borderRadius: '10px', border: '1px solid #bbf7d0' }}>
            <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: deliveryCustomerName ? '0.4rem' : '0' }}>
              <span style={{ fontSize: '0.8rem', fontWeight: 700, color: '#166534', display: 'flex', alignItems: 'center', gap: '0.3rem' }}>
                <Icons.Truck size={14} /> Delivery Details
              </span>
              <button
                type="button"
                onClick={() => setIsDeliveryModalOpen(true)}
                style={{
                  border: 'none',
                  backgroundColor: '#dcfce7',
                  color: '#15803d',
                  fontSize: '0.75rem',
                  fontWeight: 700,
                  padding: '3px 8px',
                  borderRadius: '6px',
                  cursor: 'pointer'
                }}
              >
                {deliveryCustomerName ? 'Edit' : '+ Add Details *'}
              </button>
            </div>
            {deliveryCustomerName ? (
              <div style={{ fontSize: '0.78rem', color: '#1e293b', lineHeight: 1.35 }}>
                <div style={{ fontWeight: 700 }}>{deliveryCustomerName} ({deliveryCustomerPhone})</div>
                <div style={{ color: '#475569', fontSize: '0.72rem', whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' }}>
                  {deliveryAddress}{deliveryArea ? `, ${deliveryArea}` : ''}
                </div>
                <div style={{ color: '#15803d', fontSize: '0.7rem', marginTop: '2px', fontWeight: 600 }}>
                  Ready ~{deliveryPrepMinutes}m | Transit ~{deliveryDurationMinutes}m
                  {deliveryStaffId && ` | Driver: ${staffList.find(s => String(s.id) === deliveryStaffId)?.name || 'Assigned'}`}
                </div>
              </div>
            ) : (
              <p style={{ margin: '0.2rem 0 0 0', fontSize: '0.72rem', color: '#e11d48', fontWeight: 600 }}>
                * Address & contact required before placing order
              </p>
            )}
          </div>
        )}

        {cart.length === 0 ? (
          <div style={{ flex: 1, display: 'flex', flexDirection: 'column', alignItems: 'center', justifyContent: 'center', color: '#94a3b8' }}>
            <Icons.ShoppingCart size={48} style={{ marginBottom: '1rem', opacity: 0.5 }} />
            <p>Your order is empty</p>
          </div>
        ) : (
          <div style={{ flex: 1, overflowY: 'auto', display: 'flex', flexDirection: 'column', gap: '1rem', paddingRight: '0.5rem' }}>
            {cart.map(item => {
              const sent = item.sentQty || 0;
              const unsent = Math.max(0, item.quantity - sent);
              return (
                <div key={item.dish.id} style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start' }}>
                  <div style={{ flex: 1 }}>
                    <div style={{ fontWeight: 600, color: '#1e293b', fontSize: '0.875rem' }}>{item.dish.name}</div>
                    <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem', marginTop: '2px' }}>
                      <span style={{ color: '#E88219', fontWeight: 800, fontSize: '0.875rem' }}>₹{item.dish.price}</span>
                      {sent > 0 && (
                        <span style={{ fontSize: '0.7rem', padding: '1px 5px', borderRadius: '4px', backgroundColor: '#dcfce7', color: '#15803d', fontWeight: 600 }}>
                          {sent} sent
                        </span>
                      )}
                      {unsent > 0 && sent > 0 && (
                        <span style={{ fontSize: '0.7rem', padding: '1px 5px', borderRadius: '4px', backgroundColor: '#fef3c7', color: '#b45309', fontWeight: 600 }}>
                          +{unsent} new
                        </span>
                      )}
                    </div>
                  </div>
                  <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem', backgroundColor: '#f1f5f9', borderRadius: '8px', padding: '0.25rem' }}>
                    <button onClick={() => updateQuantity(item.dish.id, -1)} style={{ padding: '0.25rem', border: 'none', backgroundColor: 'white', borderRadius: '4px', cursor: 'pointer', display: 'flex', alignItems: 'center', justifyContent: 'center' }}><Icons.Minus size={14} /></button>
                    <span style={{ fontWeight: 700, fontSize: '0.875rem', width: '20px', textAlign: 'center' }}>{item.quantity}</span>
                    <button onClick={() => updateQuantity(item.dish.id, 1)} style={{ padding: '0.25rem', border: 'none', backgroundColor: 'white', borderRadius: '4px', cursor: 'pointer', display: 'flex', alignItems: 'center', justifyContent: 'center' }}><Icons.Plus size={14} /></button>
                  </div>
                </div>
              );
            })}
          </div>
        )}
        
        <div style={{ marginTop: 'auto', paddingTop: '1.25rem', borderTop: '2px dashed #e2e8f0' }}>
          <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: '0.4rem', fontSize: '0.875rem', color: '#64748b' }}>
            <span>Subtotal</span>
            <span>{currencySymbol}{subtotal.toFixed(2)}</span>
          </div>
          {discountAmount > 0 && (
            <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: '0.4rem', fontSize: '0.875rem', color: '#16a34a', fontWeight: 600 }}>
              <span>Discount ({discountRate}%)</span>
              <span>-{currencySymbol}{discountAmount.toFixed(2)}</span>
            </div>
          )}
          <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: '0.35rem', fontSize: '0.85rem', color: '#64748b' }}>
            <span>CGST ({cgstRate}%)</span>
            <span style={{ fontWeight: 600, color: '#334155' }}>{currencySymbol}{cgstAmount.toFixed(2)}</span>
          </div>
          <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: '0.6rem', fontSize: '0.85rem', color: '#64748b' }}>
            <span>SGST ({sgstRate}%)</span>
            <span style={{ fontWeight: 600, color: '#334155' }}>{currencySymbol}{sgstAmount.toFixed(2)}</span>
          </div>
          <div style={{ display: 'flex', justifyContent: 'space-between', marginBottom: '1.25rem', fontSize: '1.25rem', fontWeight: 800, color: '#0f172a' }}>
            <span>Total</span>
            <span>{currencySymbol}{total.toFixed(2)}</span>
          </div>
          <div style={{ display: 'flex', flexDirection: 'column', gap: '0.65rem' }}>
                <div style={{ display: 'flex', gap: '0.5rem' }}>
                  <button 
                    type="button"
                    disabled={cart.length === 0}
                    onClick={handleParkOrder}
                    style={{
                      flex: 1.1,
                      padding: '0.75rem 0.4rem',
                      backgroundColor: cart.length === 0 ? '#f1f5f9' : '#0284c7',
                      color: cart.length === 0 ? '#94a3b8' : 'white',
                      border: 'none',
                      borderRadius: '10px',
                      fontWeight: 700,
                      fontSize: '0.85rem',
                      cursor: cart.length === 0 ? 'not-allowed' : 'pointer',
                      display: 'flex',
                      alignItems: 'center',
                      justifyContent: 'center',
                      gap: '0.35rem',
                      boxShadow: cart.length === 0 ? 'none' : '0 2px 8px rgba(2, 132, 199, 0.35)',
                      transition: 'all 0.15s ease'
                    }}
                  >
                    <Icons.Clock size={17} />
                    <span>Park Order</span>
                  </button>

                  <button 
                    type="button"
                    disabled={cart.length === 0}
                    onClick={handlePrintBill}
                    style={{
                      flex: 1,
                      padding: '0.75rem 0.4rem',
                      backgroundColor: cart.length === 0 ? '#f1f5f9' : '#0f172a',
                      color: cart.length === 0 ? '#94a3b8' : 'white',
                      border: 'none',
                      borderRadius: '10px',
                      fontWeight: 700,
                      fontSize: '0.82rem',
                      cursor: cart.length === 0 ? 'not-allowed' : 'pointer',
                      display: 'flex',
                      alignItems: 'center',
                      justifyContent: 'center',
                      gap: '0.35rem',
                      boxShadow: cart.length === 0 ? 'none' : '0 2px 8px rgba(15, 23, 42, 0.3)',
                      transition: 'all 0.15s ease'
                    }}
                  >
                    <Icons.Receipt size={17} />
                    <span>Print Bill</span>
                  </button>
                </div>

                <div style={{ display: 'flex', gap: '0.5rem' }}>
                  <button 
                    type="button"
                    onClick={() => {
                      setViewMode('POS');
                      setShowCheckout(false);
                      window.scrollTo({ top: 0, behavior: 'smooth' });
                    }}
                    style={{
                      flex: 1,
                      padding: '0.65rem 0.4rem',
                      backgroundColor: '#eff6ff',
                      color: '#1d4ed8',
                      border: '1px solid #bfdbfe',
                      borderRadius: '8px',
                      fontWeight: 700,
                      fontSize: '0.8rem',
                      cursor: 'pointer',
                      display: 'flex',
                      alignItems: 'center',
                      justifyContent: 'center',
                      gap: '0.35rem',
                      transition: 'all 0.15s ease'
                    }}
                    title="Switch to Point of Sale"
                  >
                    <Icons.Plus size={15} color="#1d4ed8" />
                    <span>Add Dish</span>
                  </button>

                  <button 
                    type="button"
                    disabled={cart.length === 0}
                    onClick={openSettleModal}
                    style={{
                      flex: 1.1,
                      padding: '0.65rem 0.4rem',
                      backgroundColor: cart.length === 0 ? '#cbd5e1' : '#E88219',
                      color: 'white',
                      border: 'none',
                      borderRadius: '8px',
                      fontWeight: 800,
                      fontSize: '0.78rem',
                      cursor: cart.length === 0 ? 'not-allowed' : 'pointer',
                      display: 'flex',
                      alignItems: 'center',
                      justifyContent: 'center',
                      gap: '0.35rem',
                      boxShadow: cart.length === 0 ? 'none' : '0 2px 8px rgba(232, 130, 25, 0.35)'
                    }}
                  >
                    <Icons.CreditCard size={15} />
                    <span>Settle & Pay</span>
                  </button>
                </div>
              </div>
            </div>
          </div>

      {/* Table Configuration Modal */}
      <TableSetupModal
        isOpen={isSetupModalOpen}
        onClose={() => setIsSetupModalOpen(false)}
        onSave={handleSaveTableConfig}
        currentFloor={activeFloor}
        existingTables={tables.map(t => ({ capacity: t.capacity, tableName: t.tableName }))}
      />

      {/* Reservation Modal */}
      {isReservationModalOpen && (
        <div style={{
          position: 'fixed',
          top: 0,
          left: 0,
          right: 0,
          bottom: 0,
          backgroundColor: 'rgba(15, 23, 42, 0.6)',
          backdropFilter: 'blur(2px)',
          zIndex: 1000,
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          padding: '1rem'
        }}>
          <div style={{
            backgroundColor: 'white',
            borderRadius: '16px',
            width: '460px',
            maxWidth: '100%',
            boxShadow: '0 25px 50px -12px rgba(0,0,0,0.25)',
            display: 'flex',
            flexDirection: 'column',
            overflow: 'hidden',
            border: '1px solid #e2e8f0'
          }}>
            {/* Modal Header */}
            <div style={{
              padding: '1.25rem 1.5rem',
              borderBottom: '1px solid #f1f5f9',
              display: 'flex',
              justifyContent: 'space-between',
              alignItems: 'center',
              backgroundColor: '#f8fafc'
            }}>
              <div style={{ display: 'flex', alignItems: 'center', gap: '0.6rem' }}>
                <div style={{ backgroundColor: '#E88219', color: 'white', padding: '6px', borderRadius: '8px', display: 'flex' }}>
                  <Icons.CalendarPlus size={18} />
                </div>
                <div>
                  <h3 style={{ margin: 0, fontSize: '1.1rem', fontWeight: 800, color: '#0f172a' }}>New Table Reservation</h3>
                  <p style={{ margin: 0, fontSize: '0.75rem', color: '#64748b' }}>Reserve a table for guest dining</p>
                </div>
              </div>
              <button
                type="button"
                onClick={() => setIsReservationModalOpen(false)}
                style={{ border: 'none', background: 'transparent', cursor: 'pointer', color: '#94a3b8', padding: '4px' }}
              >
                <Icons.X size={20} />
              </button>
            </div>

            {/* Modal Form */}
            <form onSubmit={handleCreateReservation} style={{ padding: '1.5rem', display: 'flex', flexDirection: 'column', gap: '1rem' }}>
              {resError && (
                <div style={{
                  backgroundColor: '#fee2e2',
                  color: '#991b1b',
                  padding: '0.6rem 0.9rem',
                  borderRadius: '8px',
                  fontSize: '0.8rem',
                  fontWeight: 600,
                  display: 'flex',
                  alignItems: 'center',
                  gap: '0.5rem'
                }}>
                  <Icons.AlertCircle size={16} />
                  {resError}
                </div>
              )}

              {/* Customer Name */}
              <div>
                <label style={{ display: 'block', fontSize: '0.8rem', fontWeight: 700, color: '#334155', marginBottom: '0.35rem' }}>
                  Customer Name *
                </label>
                <input
                  type="text"
                  required
                  placeholder="e.g. Rahul Sharma"
                  value={resCustomerName}
                  onChange={e => setResCustomerName(e.target.value)}
                  style={{
                    width: '100%',
                    padding: '0.6rem 0.85rem',
                    borderRadius: '8px',
                    border: '1px solid #cbd5e1',
                    fontSize: '0.875rem',
                    outline: 'none',
                    boxSizing: 'border-box'
                  }}
                />
              </div>

              {/* Phone Number */}
              <div>
                <label style={{ display: 'block', fontSize: '0.8rem', fontWeight: 700, color: '#334155', marginBottom: '0.35rem' }}>
                  Phone Number *
                </label>
                <input
                  type="tel"
                  required
                  placeholder="e.g. +91 98765 43210"
                  value={resPhone}
                  onChange={e => setResPhone(e.target.value)}
                  style={{
                    width: '100%',
                    padding: '0.6rem 0.85rem',
                    borderRadius: '8px',
                    border: '1px solid #cbd5e1',
                    fontSize: '0.875rem',
                    outline: 'none',
                    boxSizing: 'border-box'
                  }}
                />
              </div>

              {/* Select Table & Guest count */}
              <div style={{ display: 'grid', gridTemplateColumns: '2fr 1fr', gap: '0.75rem' }}>
                <div>
                  <label style={{ display: 'block', fontSize: '0.8rem', fontWeight: 700, color: '#334155', marginBottom: '0.35rem' }}>
                    Select Table *
                  </label>
                  <select
                    value={resTableId || ''}
                    onChange={e => setResTableId(Number(e.target.value))}
                    required
                    style={{
                      width: '100%',
                      padding: '0.6rem 0.85rem',
                      borderRadius: '8px',
                      border: '1px solid #cbd5e1',
                      fontSize: '0.85rem',
                      outline: 'none',
                      backgroundColor: 'white',
                      boxSizing: 'border-box'
                    }}
                  >
                    {tables.length === 0 ? (
                      <option value="">No tables configured</option>
                    ) : (
                      tables.map(tbl => (
                        <option key={tbl.id} value={tbl.id}>
                          {tbl.tableName} ({tbl.capacity} Seats) - {tbl.status || 'Free'}
                        </option>
                      ))
                    )}
                  </select>
                </div>

                <div>
                  <label style={{ display: 'block', fontSize: '0.8rem', fontWeight: 700, color: '#334155', marginBottom: '0.35rem' }}>
                    Guests
                  </label>
                  <input
                    type="number"
                    min={1}
                    max={20}
                    value={resGuests}
                    onChange={e => setResGuests(parseInt(e.target.value) || 1)}
                    style={{
                      width: '100%',
                      padding: '0.6rem 0.85rem',
                      borderRadius: '8px',
                      border: '1px solid #cbd5e1',
                      fontSize: '0.875rem',
                      outline: 'none',
                      boxSizing: 'border-box'
                    }}
                  />
                </div>
              </div>

              {/* Date & Time */}
              <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '0.75rem' }}>
                <div>
                  <label style={{ display: 'block', fontSize: '0.8rem', fontWeight: 700, color: '#334155', marginBottom: '0.35rem' }}>
                    Reservation Date *
                  </label>
                  <input
                    type="date"
                    required
                    value={resDate}
                    onChange={e => setResDate(e.target.value)}
                    style={{
                      width: '100%',
                      padding: '0.6rem 0.85rem',
                      borderRadius: '8px',
                      border: '1px solid #cbd5e1',
                      fontSize: '0.85rem',
                      outline: 'none',
                      boxSizing: 'border-box'
                    }}
                  />
                </div>

                <div>
                  <label style={{ display: 'block', fontSize: '0.8rem', fontWeight: 700, color: '#334155', marginBottom: '0.35rem' }}>
                    Time *
                  </label>
                  <input
                    type="time"
                    required
                    value={resTime}
                    onChange={e => setResTime(e.target.value)}
                    style={{
                      width: '100%',
                      padding: '0.6rem 0.85rem',
                      borderRadius: '8px',
                      border: '1px solid #cbd5e1',
                      fontSize: '0.85rem',
                      outline: 'none',
                      boxSizing: 'border-box'
                    }}
                  />
                </div>
              </div>

              {/* Special Requests */}
              <div>
                <label style={{ display: 'block', fontSize: '0.8rem', fontWeight: 700, color: '#334155', marginBottom: '0.35rem' }}>
                  Special Requests / Notes
                </label>
                <input
                  type="text"
                  placeholder="Optional (e.g. Window seat, Birthday celebration)"
                  value={resNotes}
                  onChange={e => setResNotes(e.target.value)}
                  style={{
                    width: '100%',
                    padding: '0.6rem 0.85rem',
                    borderRadius: '8px',
                    border: '1px solid #cbd5e1',
                    fontSize: '0.85rem',
                    outline: 'none',
                    boxSizing: 'border-box'
                  }}
                />
              </div>

              {/* Notice Banner about today's sync */}
              <div style={{
                backgroundColor: '#eff6ff',
                border: '1px solid #bfdbfe',
                borderRadius: '8px',
                padding: '0.6rem 0.85rem',
                fontSize: '0.75rem',
                color: '#1e40af',
                display: 'flex',
                alignItems: 'center',
                gap: '0.4rem'
              }}>
                <Icons.Info size={16} color="#2563eb" />
                <span>
                  {resDate === new Date().toISOString().split('T')[0]
                    ? "Reserving for today will automatically set the selected table to 'Reserved' in the Tables option."
                    : "Reservation will be booked for " + resDate + "."}
                </span>
              </div>

              {/* Action Buttons */}
              <div style={{ display: 'flex', gap: '0.75rem', marginTop: '0.5rem' }}>
                <button
                  type="button"
                  onClick={() => setIsReservationModalOpen(false)}
                  style={{
                    flex: 1,
                    padding: '0.65rem',
                    borderRadius: '8px',
                    border: '1px solid #cbd5e1',
                    backgroundColor: 'white',
                    color: '#475569',
                    fontWeight: 700,
                    fontSize: '0.85rem',
                    cursor: 'pointer'
                  }}
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  style={{
                    flex: 1,
                    padding: '0.65rem',
                    borderRadius: '8px',
                    border: 'none',
                    backgroundColor: '#E88219',
                    color: 'white',
                    fontWeight: 700,
                    fontSize: '0.85rem',
                    cursor: 'pointer',
                    boxShadow: '0 2px 6px rgba(232, 130, 25, 0.3)'
                  }}
                >
                  Confirm Reservation
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Delivery Details Modal */}
      {isDeliveryModalOpen && (
        <div style={{
          position: 'fixed',
          top: 0,
          left: 0,
          right: 0,
          bottom: 0,
          backgroundColor: 'rgba(15, 23, 42, 0.6)',
          backdropFilter: 'blur(3px)',
          zIndex: 1000,
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          padding: '1rem'
        }}>
          <div style={{
            backgroundColor: 'white',
            borderRadius: '16px',
            width: '520px',
            maxWidth: '100%',
            boxShadow: '0 25px 50px -12px rgba(0,0,0,0.25)',
            display: 'flex',
            flexDirection: 'column',
            overflow: 'hidden',
            border: '1px solid #e2e8f0',
            maxHeight: '90vh'
          }}>
            {/* Modal Header */}
            <div style={{
              padding: '1.25rem 1.5rem',
              borderBottom: '1px solid #f1f5f9',
              display: 'flex',
              justifyContent: 'space-between',
              alignItems: 'center',
              backgroundColor: '#f8fafc'
            }}>
              <div style={{ display: 'flex', alignItems: 'center', gap: '0.6rem' }}>
                <div style={{ backgroundColor: '#E88219', color: 'white', padding: '6px', borderRadius: '8px', display: 'flex' }}>
                  <Icons.Truck size={18} />
                </div>
                <div>
                  <h3 style={{ margin: 0, fontSize: '1.15rem', fontWeight: 800, color: '#0f172a' }}>
                    Delivery Order Details
                  </h3>
                  <p style={{ margin: '0.15rem 0 0 0', fontSize: '0.78rem', color: '#64748b' }}>
                    Customer address, phone, assigned driver, and estimated times
                  </p>
                </div>
              </div>
              <button
                type="button"
                onClick={() => setIsDeliveryModalOpen(false)}
                style={{ border: 'none', backgroundColor: 'transparent', cursor: 'pointer', color: '#64748b', display: 'flex' }}
              >
                <Icons.X size={20} />
              </button>
            </div>

            {/* Modal Form Body */}
            <form
              onSubmit={e => {
                e.preventDefault();
                if (!deliveryCustomerName.trim()) {
                  setDeliveryError('Please enter the customer name.');
                  return;
                }
                if (!deliveryCustomerPhone.trim()) {
                  setDeliveryError('Please enter the customer contact phone.');
                  return;
                }
                if (!deliveryAddress.trim()) {
                  setDeliveryError('Please enter the delivery address.');
                  return;
                }
                setDeliveryError('');
                setIsDeliveryModalOpen(false);
              }}
              style={{ padding: '1.25rem 1.5rem', overflowY: 'auto', display: 'flex', flexDirection: 'column', gap: '1rem' }}
            >
              {deliveryError && (
                <div style={{
                  backgroundColor: '#fee2e2',
                  border: '1px solid #fecaca',
                  borderRadius: '8px',
                  padding: '0.6rem 0.85rem',
                  color: '#b91c1c',
                  fontSize: '0.825rem',
                  fontWeight: 600,
                  display: 'flex',
                  alignItems: 'center',
                  gap: '0.5rem'
                }}>
                  <Icons.AlertCircle size={16} />
                  <span>{deliveryError}</span>
                </div>
              )}

              {/* Customer Name & Phone */}
              <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '0.75rem' }}>
                <div>
                  <label style={{ display: 'block', fontSize: '0.8rem', fontWeight: 700, color: '#334155', marginBottom: '0.35rem' }}>
                    Customer Name *
                  </label>
                  <input
                    type="text"
                    required
                    placeholder="e.g. John Doe"
                    value={deliveryCustomerName}
                    onChange={e => setDeliveryCustomerName(e.target.value)}
                    style={{ width: '100%', padding: '0.6rem 0.75rem', borderRadius: '8px', border: '1px solid #cbd5e1', fontSize: '0.85rem', outline: 'none', boxSizing: 'border-box' }}
                  />
                </div>
                <div>
                  <label style={{ display: 'block', fontSize: '0.8rem', fontWeight: 700, color: '#334155', marginBottom: '0.35rem' }}>
                    Contact Phone *
                  </label>
                  <input
                    type="tel"
                    required
                    placeholder="e.g. 9876543210"
                    value={deliveryCustomerPhone}
                    onChange={e => setDeliveryCustomerPhone(e.target.value)}
                    style={{ width: '100%', padding: '0.6rem 0.75rem', borderRadius: '8px', border: '1px solid #cbd5e1', fontSize: '0.85rem', outline: 'none', boxSizing: 'border-box' }}
                  />
                </div>
              </div>

              {/* Delivery Address */}
              <div>
                <label style={{ display: 'block', fontSize: '0.8rem', fontWeight: 700, color: '#334155', marginBottom: '0.35rem' }}>
                  Delivery Address (Building / Flat / Street) *
                </label>
                <textarea
                  required
                  rows={2}
                  placeholder="e.g. Flat 402, Sunshine Towers, MG Road"
                  value={deliveryAddress}
                  onChange={e => setDeliveryAddress(e.target.value)}
                  style={{ width: '100%', padding: '0.6rem 0.75rem', borderRadius: '8px', border: '1px solid #cbd5e1', fontSize: '0.85rem', outline: 'none', boxSizing: 'border-box', resize: 'vertical' }}
                />
              </div>

              {/* Area, City, Pin */}
              <div style={{ display: 'grid', gridTemplateColumns: '1.2fr 1fr 1fr', gap: '0.75rem' }}>
                <div>
                  <label style={{ display: 'block', fontSize: '0.8rem', fontWeight: 700, color: '#334155', marginBottom: '0.35rem' }}>
                    Area / Locality
                  </label>
                  <input
                    type="text"
                    placeholder="e.g. Sector 15"
                    value={deliveryArea}
                    onChange={e => setDeliveryArea(e.target.value)}
                    style={{ width: '100%', padding: '0.6rem 0.75rem', borderRadius: '8px', border: '1px solid #cbd5e1', fontSize: '0.85rem', outline: 'none', boxSizing: 'border-box' }}
                  />
                </div>
                <div>
                  <label style={{ display: 'block', fontSize: '0.8rem', fontWeight: 700, color: '#334155', marginBottom: '0.35rem' }}>
                    City
                  </label>
                  <input
                    type="text"
                    placeholder="e.g. Bengaluru"
                    value={deliveryCity}
                    onChange={e => setDeliveryCity(e.target.value)}
                    style={{ width: '100%', padding: '0.6rem 0.75rem', borderRadius: '8px', border: '1px solid #cbd5e1', fontSize: '0.85rem', outline: 'none', boxSizing: 'border-box' }}
                  />
                </div>
                <div>
                  <label style={{ display: 'block', fontSize: '0.8rem', fontWeight: 700, color: '#334155', marginBottom: '0.35rem' }}>
                    Postal Code
                  </label>
                  <input
                    type="text"
                    placeholder="e.g. 560001"
                    value={deliveryPostalCode}
                    onChange={e => setDeliveryPostalCode(e.target.value)}
                    style={{ width: '100%', padding: '0.6rem 0.75rem', borderRadius: '8px', border: '1px solid #cbd5e1', fontSize: '0.85rem', outline: 'none', boxSizing: 'border-box' }}
                  />
                </div>
              </div>

              {/* Optional Delivery Instructions */}
              <div>
                <label style={{ display: 'block', fontSize: '0.8rem', fontWeight: 700, color: '#334155', marginBottom: '0.35rem' }}>
                  Special Delivery Instructions / Landmarks (Optional)
                </label>
                <input
                  type="text"
                  placeholder="e.g. Near HDFC Bank ATM, please call on arrival"
                  value={deliveryInstructions}
                  onChange={e => setDeliveryInstructions(e.target.value)}
                  style={{ width: '100%', padding: '0.6rem 0.75rem', borderRadius: '8px', border: '1px solid #cbd5e1', fontSize: '0.85rem', outline: 'none', boxSizing: 'border-box' }}
                />
              </div>

              {/* Assign Driver (Optional at placement) */}
              <div>
                <label style={{ display: 'block', fontSize: '0.8rem', fontWeight: 700, color: '#334155', marginBottom: '0.35rem' }}>
                  Assign Delivery Person (Optional - can assign upon dispatch)
                </label>
                <select
                  value={deliveryStaffId}
                  onChange={e => setDeliveryStaffId(e.target.value)}
                  style={{ width: '100%', padding: '0.6rem 0.75rem', borderRadius: '8px', border: '1px solid #cbd5e1', fontSize: '0.85rem', backgroundColor: 'white' }}
                >
                  <option value="">-- Assign Driver Later / Auto --</option>
                  {staffList.map(st => (
                    <option key={st.id} value={st.id}>
                      {st.name} {st.jobRole ? `(${st.jobRole})` : ''} {st.phone ? `- ${st.phone}` : ''}
                    </option>
                  ))}
                </select>
              </div>

              {/* Estimates */}
              <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: '0.75rem', backgroundColor: '#f8fafc', padding: '0.75rem', borderRadius: '8px' }}>
                <div>
                  <label style={{ display: 'block', fontSize: '0.75rem', fontWeight: 700, color: '#475569', marginBottom: '0.25rem' }}>
                    Est. Kitchen Prep:
                  </label>
                  <div style={{ display: 'flex', alignItems: 'center', gap: '0.3rem' }}>
                    {[15, 20, 30].map(m => (
                      <button
                        key={m}
                        type="button"
                        onClick={() => setDeliveryPrepMinutes(m)}
                        style={{
                          padding: '2px 8px',
                          borderRadius: '4px',
                          border: deliveryPrepMinutes === m ? '1px solid #E88219' : '1px solid #cbd5e1',
                          backgroundColor: deliveryPrepMinutes === m ? '#E88219' : 'white',
                          color: deliveryPrepMinutes === m ? 'white' : '#475569',
                          fontSize: '0.75rem',
                          fontWeight: 600,
                          cursor: 'pointer'
                        }}
                      >
                        {m}m
                      </button>
                    ))}
                  </div>
                </div>

                <div>
                  <label style={{ display: 'block', fontSize: '0.75rem', fontWeight: 700, color: '#475569', marginBottom: '0.25rem' }}>
                    Est. Transit Duration:
                  </label>
                  <div style={{ display: 'flex', alignItems: 'center', gap: '0.3rem' }}>
                    {[20, 30, 45].map(m => (
                      <button
                        key={m}
                        type="button"
                        onClick={() => setDeliveryDurationMinutes(m)}
                        style={{
                          padding: '2px 8px',
                          borderRadius: '4px',
                          border: deliveryDurationMinutes === m ? '1px solid #E88219' : '1px solid #cbd5e1',
                          backgroundColor: deliveryDurationMinutes === m ? '#E88219' : 'white',
                          color: deliveryDurationMinutes === m ? 'white' : '#475569',
                          fontSize: '0.75rem',
                          fontWeight: 600,
                          cursor: 'pointer'
                        }}
                      >
                        {m}m
                      </button>
                    ))}
                  </div>
                </div>
              </div>

              {/* Action Buttons */}
              <div style={{ display: 'flex', gap: '0.75rem', marginTop: '0.5rem' }}>
                <button
                  type="button"
                  onClick={() => setIsDeliveryModalOpen(false)}
                  style={{
                    flex: 1,
                    padding: '0.65rem',
                    borderRadius: '8px',
                    border: '1px solid #cbd5e1',
                    backgroundColor: 'white',
                    color: '#475569',
                    fontWeight: 700,
                    fontSize: '0.85rem',
                    cursor: 'pointer'
                  }}
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  style={{
                    flex: 1,
                    padding: '0.65rem',
                    borderRadius: '8px',
                    border: 'none',
                    backgroundColor: '#E88219',
                    color: 'white',
                    fontWeight: 700,
                    fontSize: '0.85rem',
                    cursor: 'pointer',
                    boxShadow: '0 2px 6px rgba(232, 130, 25, 0.3)'
                  }}
                >
                  Save Delivery Details
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Floating Bottom Cart Bar for Tablet & Mobile screens (< 1024px) */}
      {cart.length > 0 && (
        <div className="mobile-floating-cart-bar">
          <div style={{ display: 'flex', alignItems: 'center', gap: '0.75rem' }}>
            <div style={{ backgroundColor: '#E88219', color: 'white', width: '40px', height: '40px', borderRadius: '10px', display: 'flex', alignItems: 'center', justifyContent: 'center', flexShrink: 0, boxShadow: '0 2px 8px rgba(232, 130, 25, 0.3)' }}>
              <Icons.ShoppingCart size={20} />
            </div>
            <div>
              <div style={{ fontWeight: 800, color: '#0f172a', fontSize: '0.95rem', lineHeight: 1.1 }}>
                {cart.reduce((s, c) => s + c.quantity, 0)} Items • ₹{total.toFixed(2)}
              </div>
              <div style={{ fontSize: '0.75rem', color: '#64748b', marginTop: '2px' }}>
                {orderType} {orderType === 'Dine-In' && selectedTableName ? `(${selectedTableName})` : ''}
              </div>
            </div>
          </div>
          <button
            type="button"
            onClick={() => setShowCheckout(true)}
            style={{
              backgroundColor: '#E88219',
              color: 'white',
              border: 'none',
              padding: '0.7rem 1.25rem',
              borderRadius: '10px',
              fontWeight: 800,
              fontSize: '0.875rem',
              display: 'flex',
              alignItems: 'center',
              gap: '0.5rem',
              cursor: 'pointer',
              boxShadow: '0 4px 12px rgba(232, 130, 25, 0.35)'
            }}
          >
            <span>Place Order</span>
            <Icons.ArrowRight size={16} />
          </button>
        </div>
      )}
    </div>
  );
}
