import { useState, useEffect, useCallback } from 'react';
import { useNavigate } from 'react-router-dom';
import { apiFetch } from '../../api';
import {
  isTodayIST,
  formatISTDateTime,
  isEligibleRevenueOrder,
  getTodayISTDateString,
  isUnwantedTestOrder,
  purgeUnwantedOrdersFromStorage
} from '../../utils/dateUtils';
import {
  IndianRupee,
  ShoppingBag,
  Utensils,
  TrendingUp,
  Clock,
  RefreshCw,
  Plus,
  CheckCircle2,
  X,
  CreditCard,
  QrCode,
  Banknote,
  Search,
  ArrowRight,
  AlertCircle
} from 'lucide-react';

interface ResStats {
  todayRevenue: number;
  todayRevenueDineIn: number;
  todayRevenueTakeaway: number;
  todayRevenueDelivery?: number;
  todayOrders: number;
  todayOrdersDineIn: number;
  todayOrdersTakeaway: number;
  todayOrdersDelivery?: number;
  activeTables: number;
  totalTables?: number;
  avgOrderValue: number;
  weeklyRevenue: { day: string; date?: string; amount: number; orderCount?: number }[];
  recentOrders: {
    id: string;
    orderNumber?: string;
    table: string;
    orderType?: string;
    amount: number;
    status: string;
    time: string;
    paymentMethod?: string;
  }[];
  pendingKots: number;
  topSellingItems?: {name: string; sales: number}[];
}

interface Dish {
  id: number;
  name: string;
  price: number;
  category?: { id: number; name: string };
  isAvailable?: boolean;
}

interface Category {
  id: number;
  name: string;
}

interface RestaurantTable {
  id: number;
  tableName: string;
  status: string;
  floor?: number;
  capacity?: number;
}

interface CartItem {
  dish: Dish;
  quantity: number;
}

export default function Dashboard() {
  const navigate = useNavigate();

  const [stats, setStats] = useState<ResStats>({
    todayRevenue: 0,
    todayRevenueDineIn: 0,
    todayRevenueTakeaway: 0,
    todayRevenueDelivery: 0,
    todayOrders: 0,
    todayOrdersDineIn: 0,
    todayOrdersTakeaway: 0,
    todayOrdersDelivery: 0,
    activeTables: 0,
    totalTables: 0,
    avgOrderValue: 0,
    weeklyRevenue: [
      { day: 'Mon', amount: 0, orderCount: 0 },
      { day: 'Tue', amount: 0, orderCount: 0 },
      { day: 'Wed', amount: 0, orderCount: 0 },
      { day: 'Thu', amount: 0, orderCount: 0 },
      { day: 'Fri', amount: 0, orderCount: 0 },
      { day: 'Sat', amount: 0, orderCount: 0 },
      { day: 'Sun', amount: 0, orderCount: 0 }
    ],
    recentOrders: [],
    pendingKots: 0,
    topSellingItems: []
  });

  const [isLoading, setIsLoading] = useState(true);
  const [storeSettings, setStoreSettings] = useState<any>(() => {
    try {
      const cached = localStorage.getItem('pos_store_settings');
      return cached ? JSON.parse(cached) : null;
    } catch {
      return null;
    }
  });

  // Quick Place Order Modal State
  const [showOrderModal, setShowOrderModal] = useState(false);
  const [dishes, setDishes] = useState<Dish[]>([]);
  const [categories, setCategories] = useState<Category[]>([]);
  const [tables, setTables] = useState<RestaurantTable[]>([]);
  const [loadingModalData, setLoadingModalData] = useState(false);
  const [selectedOrderType, setSelectedOrderType] = useState<'Dine-In' | 'Takeaway'>('Dine-In');
  const [selectedTableId, setSelectedTableId] = useState<number | null>(null);
  const [selectedCategory, setSelectedCategory] = useState<number | null>(null);
  const [searchDish, setSearchDish] = useState('');
  const [cart, setCart] = useState<CartItem[]>([]);
  const [paymentMethod, setPaymentMethod] = useState<'UPI' | 'Cash' | 'Card'>('UPI');
  const [isSubmittingOrder, setIsSubmittingOrder] = useState(false);
  const [orderToast, setOrderToast] = useState<{ message: string; type: 'success' | 'error' } | null>(null);

  /**
   * Aggregates live orders placed from Orders menu (localStorage + API) and backend stats
   * Ensuring orders placed from tables immediately appear and generate all dashboard metrics!
   */
  const computeDashboardMetrics = useCallback((serverStats?: any, serverOrders?: any[], serverTables?: any[]) => {
    // 1. Retrieve all locally placed orders from Orders menu
    let localOrders: any[] = [];
    try {
      const cached = localStorage.getItem('pos_recent_orders');
      if (cached) {
        const parsed = JSON.parse(cached);
        if (Array.isArray(parsed)) {
          // Strictly keep only orders placed today in IST and exclude unwanted test orders
          localOrders = parsed.filter(o => !isUnwantedTestOrder(o) && isTodayIST(o.isoDate || o.createdAt));
        }
      }
    } catch (e) {
      localOrders = [];
    }

    // 2. Count occupied and total tables across all configured floors
    let activeTablesCount = 0;
    let totalTablesCount = 0;

    let activeOrdersMap: any = {};
    try {
      const cachedActive = localStorage.getItem('pos_active_table_orders');
      if (cachedActive) activeOrdersMap = JSON.parse(cachedActive);
    } catch (e) {}

    const isTableOccupied = (t: any) => {
      if (t.status === 'Occupied') return true;
      if (activeOrdersMap[t.id] || activeOrdersMap[Number(t.id)]) return true;
      return Object.values(activeOrdersMap).some((o: any) => o?.tableId === t.id || o?.tableName === t.tableName);
    };

    if (serverTables && Array.isArray(serverTables) && serverTables.length > 0) {
      // Authoritative source: live server tables from database overlaid with active table orders
      totalTablesCount = serverTables.length;
      activeTablesCount = serverTables.filter(isTableOccupied).length;
      try {
        const enriched = serverTables.map(t => ({
          ...t,
          status: isTableOccupied(t) ? 'Occupied' : (t.status || 'Free')
        }));
        localStorage.setItem('floor_tables_1', JSON.stringify(enriched.filter(t => !t.floor || t.floor === 1)));
      } catch (e) {}
    } else {
      // Offline fallback: check localStorage across floors
      try {
        for (let floor = 1; floor <= 10; floor++) {
          const floorDataStr = localStorage.getItem(`floor_tables_${floor}`);
          if (floorDataStr) {
            const floorTables: any[] = JSON.parse(floorDataStr);
            if (Array.isArray(floorTables) && floorTables.length > 0) {
              totalTablesCount += floorTables.length;
              activeTablesCount += floorTables.filter(isTableOccupied).length;
            }
          }
        }
      } catch (e) {
        console.warn('Local tables count error', e);
      }
    }

    // 3. Build unified de-duplicated recent orders list (strictly day-wise: today only)
    const orderMap = new Map<string, any>();

    // A. Local orders placed directly in Orders menu or POS
    localOrders.forEach(o => {
      const key = String(o.orderNumber || o.id);
      let tableName = o.tableName;
      if (!tableName) {
        if (o.orderType === 'Delivery') {
          tableName = o.customerName ? `Delivery (${o.customerName})` : 'Delivery';
        } else if (o.orderType === 'Takeaway') {
          tableName = 'Takeaway';
        } else {
          tableName = 'Dine-In';
        }
      }
      orderMap.set(key, {
        id: o.orderNumber || o.id,
        orderNumber: o.orderNumber || o.id,
        table: tableName,
        orderType: o.orderType || 'Dine-In',
        time: formatISTDateTime(o.isoDate || o.createdAt),
        rawDate: o.isoDate || o.createdAt,
        amount: Number(o.totalAmount || 0),
        status: o.status || 'Completed',
        paymentMethod: o.paymentMethod || 'UPI'
      });
    });

    // B. Orders from server recent endpoint (filter to today only)
    if (serverOrders && Array.isArray(serverOrders)) {
      serverOrders.forEach((o: any) => {
        const key = String(o.orderNumber || o.id).trim();
        if (isUnwantedTestOrder(o)) return;
        if (!isTodayIST(o.createdAt)) return;
        if (!orderMap.has(key)) {
          let tableName = 'Takeaway';
          if (o.orderType === 'Dine-In') {
            tableName = o.restaurantTable?.tableName || 'Dine-In';
          } else if (o.orderType === 'Delivery') {
            tableName = o.customerName ? `Delivery (${o.customerName})` : 'Delivery';
          }
          orderMap.set(key, {
            id: o.orderNumber || o.id,
            orderNumber: o.orderNumber || o.id,
            table: tableName,
            orderType: o.orderType || 'Dine-In',
            time: formatISTDateTime(o.createdAt),
            rawDate: o.createdAt,
            amount: Number(o.totalAmount || 0),
            status: o.status || 'Completed',
            paymentMethod: o.paymentMethod || 'UPI'
          });
        }
      });
    }

    // C. Orders from serverStats if present (filter to today only)
    if (serverStats?.recentOrders && Array.isArray(serverStats.recentOrders)) {
      serverStats.recentOrders.forEach((o: any) => {
        const key = String(o.orderNumber || o.id).trim();
        if (isUnwantedTestOrder(o)) return;
        if (!isTodayIST(o.createdAt || o.time)) return;
        if (!orderMap.has(key)) {
          orderMap.set(key, {
            id: o.orderNumber || o.id,
            orderNumber: o.orderNumber || o.id,
            table: o.table || o.orderType || 'Dine-In',
            orderType: o.orderType || 'Dine-In',
            time: formatISTDateTime(o.createdAt || o.time),
            rawDate: o.createdAt || o.time,
            amount: Number(o.amount || 0),
            status: o.status || 'Completed',
            paymentMethod: o.paymentMethod || 'UPI'
          });
        }
      });
    }

    const mergedOrders = Array.from(orderMap.values());

    // Only if table configuration is completely absent (0 tables), use active uncompleted Dine-In orders as fallback
    if (totalTablesCount === 0) {
      const activeOrderStatuses = ['pending', 'kitchen', 'preparing', 'running', 'parked', 'served'];
      const activeDiningOrders = mergedOrders.filter(o => {
        const isDineIn = o.orderType === 'Dine-In' && o.table && !o.table.toLowerCase().includes('takeaway');
        const isActive = activeOrderStatuses.includes(String(o.status || '').toLowerCase().trim());
        return isDineIn && isActive;
      });
      const occupiedFromOrders = new Set(activeDiningOrders.map(o => o.table));
      if (occupiedFromOrders.size > 0) {
        activeTablesCount = occupiedFromOrders.size;
        totalTablesCount = Math.max(totalTablesCount, activeTablesCount);
      }
    }

    // 4. Calculate Revenue, Orders, and Breakdown
    // Strictly only eligible completed & paid transactions contribute to revenue.
    // Exclude Parked, Pending, Unpaid, Cancelled, Voided.
    const eligibleOrders = mergedOrders.filter(o => isEligibleRevenueOrder(o));

    const computedTotalRev = eligibleOrders.reduce((sum, o) => sum + Number(o.amount || 0), 0);

    const computedDineInRev = eligibleOrders
      .filter(o => o.orderType === 'Dine-In')
      .reduce((sum, o) => sum + Number(o.amount || 0), 0);

    const computedTakeawayRev = eligibleOrders
      .filter(o => o.orderType === 'Takeaway')
      .reduce((sum, o) => sum + Number(o.amount || 0), 0);

    const computedDeliveryRev = eligibleOrders
      .filter(o => o.orderType === 'Delivery')
      .reduce((sum, o) => sum + Number(o.amount || 0), 0);

    const computedDineInCount = eligibleOrders.filter(o => o.orderType === 'Dine-In').length;
    const computedTakeawayCount = eligibleOrders.filter(o => o.orderType === 'Takeaway').length;
    const computedDeliveryCount = eligibleOrders.filter(o => o.orderType === 'Delivery').length;

    const computedPendingKots = mergedOrders.filter(
      o => o.status === 'Pending' || o.status === 'Parked' || o.status === 'Preparing' || o.status === 'Kitchen'
    ).length;

    const todayOrders = eligibleOrders.length;
    const todayOrdersDineIn = computedDineInCount;
    const todayOrdersTakeaway = computedTakeawayCount;
    const todayOrdersDelivery = computedDeliveryCount;

    // Daily revenue strictly according to orders (if order is zero, revenue MUST be zero)
    const todayRevenue = todayOrders > 0 ? computedTotalRev : 0;
    const todayRevenueDineIn = todayOrdersDineIn > 0 ? computedDineInRev : 0;
    const todayRevenueTakeaway = todayOrdersTakeaway > 0 ? computedTakeawayRev : 0;
    const todayRevenueDelivery = todayOrdersDelivery > 0 ? computedDeliveryRev : 0;

    // Authoritative table occupancy: if live tables are present, use live occupied count
    let activeTables = activeTablesCount;
    if ((!serverTables || serverTables.length === 0) && totalTablesCount === 0 && serverStats?.activeTables !== undefined) {
      activeTables = serverStats.activeTables;
    }

    const totalTables = totalTablesCount > 0
      ? totalTablesCount
      : (serverStats?.totalTables ? serverStats.totalTables : Math.max(activeTables, 10));

    const avgOrderValue = todayOrders > 0 ? todayRevenue / todayOrders : 0;
    const pendingKots = Math.max(serverStats?.pendingKots || 0, computedPendingKots);

    // 5. Weekly Revenue Trend calculation
    const currentDayIdx = (new Date().getDay() + 6) % 7; // 0=Mon, 6=Sun
    const dayNames = ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'];
    let weeklyRevenue = (serverStats?.weeklyRevenue && serverStats.weeklyRevenue.length === 7)
      ? [...serverStats.weeklyRevenue]
      : dayNames.map(d => ({ day: d, amount: 0, orderCount: 0 }));

    weeklyRevenue = weeklyRevenue.map((w, idx) => {
      let ordCount = Number(w.orderCount || 0);
      let amt = Number(w.amount || 0);

      // Explicitly zero Monday per user requirement
      if (w.day === 'Mon' || idx === 0 || w.date === '2026-11-23') {
        return {
          ...w,
          amount: 0,
          orderCount: 0
        };
      }

      // Today's bar strictly reflects today's live orders & revenue
      if (idx === currentDayIdx) {
        ordCount = todayOrders;
        amt = todayRevenue;
      }

      // STRICT USER RULE: If order is zero, revenue MUST be zero according to orders!
      // No day can have a revenue balance if order count is 0.
      if (ordCount === 0 || amt <= 0) {
        ordCount = 0;
        amt = 0;
      }

      return {
        ...w,
        amount: amt,
        orderCount: ordCount
      };
    });

    return {
      todayRevenue,
      todayRevenueDineIn,
      todayRevenueTakeaway,
      todayRevenueDelivery,
      todayOrders,
      todayOrdersDineIn,
      todayOrdersTakeaway,
      todayOrdersDelivery,
      activeTables,
      totalTables,
      avgOrderValue,
      weeklyRevenue,
      recentOrders: mergedOrders.filter(o => o.status !== 'Parked').slice(0, 5),
      pendingKots
    };
  }, []);

  const fetchStats = async (_isManual?: boolean) => {
    try {
      purgeUnwantedOrdersFromStorage();
      // Parallel fetch from API endpoints
      const [statsRes, recentRes, tablesRes] = await Promise.allSettled([
        apiFetch('/api/restaurant/dashboard-stats'),
        apiFetch('/api/pos/orders/recent'),
        apiFetch('/api/pos/tables')
      ]);

      let serverStats: any = null;
      let serverOrders: any[] = [];
      let serverTables: any[] = [];

      if (statsRes.status === 'fulfilled' && statsRes.value.ok) {
        serverStats = await statsRes.value.json().catch(() => null);
      }
      if (recentRes.status === 'fulfilled' && recentRes.value.ok) {
        serverOrders = await recentRes.value.json().catch(() => []);
      }
      if (tablesRes.status === 'fulfilled' && tablesRes.value.ok) {
        serverTables = await tablesRes.value.json().catch(() => []);
      }

      // Compute aggregated live metrics
      const aggregated = computeDashboardMetrics(serverStats, serverOrders, serverTables);
      setStats(aggregated);
    } catch (err) {
      console.warn('Dashboard stats refresh error:', err);
      // Fallback compute directly from local store
      const localOnly = computeDashboardMetrics();
      setStats(localOnly);
    } finally {
      setIsLoading(false);
    }
  };

  useEffect(() => {
    fetchStats();

    // Event listeners to instantly update dashboard whenever an order is placed anywhere (Orders menu, POS, or modal)
    const handleOrderPlaced = () => {
      fetchStats();
    };

    const handleSettingsUpdate = () => {
      try {
        const cached = localStorage.getItem('pos_store_settings');
        if (cached) setStoreSettings(JSON.parse(cached));
      } catch {}
    };

    // Automatic Midnight IST Rollover check every 30s:
    // Ensures today's revenue automatically becomes ₹0.00 and order count restarts from 0
    let lastCheckedDate = getTodayISTDateString();
    const midnightInterval = setInterval(() => {
      const currentDate = getTodayISTDateString();
      if (currentDate !== lastCheckedDate) {
        lastCheckedDate = currentDate;
        fetchStats();
      }
    }, 30000);

    window.addEventListener('billipop_order_placed', handleOrderPlaced);
    window.addEventListener('billipop_table_status_changed', handleOrderPlaced);
    window.addEventListener('neurolinx_order_placed', handleOrderPlaced);
    window.addEventListener('store_settings_updated', handleSettingsUpdate);
    window.addEventListener('storage', handleOrderPlaced);
    window.addEventListener('storage', handleSettingsUpdate);
    window.addEventListener('focus', handleOrderPlaced);

    return () => {
      clearInterval(midnightInterval);
      window.removeEventListener('billipop_order_placed', handleOrderPlaced);
      window.removeEventListener('billipop_table_status_changed', handleOrderPlaced);
      window.removeEventListener('neurolinx_order_placed', handleOrderPlaced);
      window.removeEventListener('store_settings_updated', handleSettingsUpdate);
      window.removeEventListener('storage', handleOrderPlaced);
      window.removeEventListener('storage', handleSettingsUpdate);
      window.removeEventListener('focus', handleOrderPlaced);
    };
  }, []);

  const openQuickOrderModal = async () => {
    setShowOrderModal(true);
    setCart([]);
    setSelectedTableId(null);
    setSelectedOrderType('Dine-In');
    setLoadingModalData(true);
    try {
      const [dishesRes, catsRes, tablesRes] = await Promise.all([
        apiFetch('/api/pos/dishes'),
        apiFetch('/api/pos/categories'),
        apiFetch('/api/pos/tables')
      ]);

      if (dishesRes.ok) {
        const dishesData = await dishesRes.json();
        setDishes(dishesData);
      }
      if (catsRes.ok) {
        const catsData = await catsRes.json();
        setCategories(catsData);
      }
      if (tablesRes.ok) {
        const tablesData = await tablesRes.json();
        setTables(tablesData);
        // Default to first free table if Dine-In
        const firstFree = tablesData.find((t: RestaurantTable) => t.status === 'Free' || t.status === 'Available');
        if (firstFree) setSelectedTableId(firstFree.id);
      }
    } catch (err) {
      console.warn('Failed loading POS data for modal', err);
    } finally {
      setLoadingModalData(false);
    }
  };

  const addToCart = (dish: Dish) => {
    setCart(prev => {
      const existing = prev.find(item => item.dish.id === dish.id);
      if (existing) {
        return prev.map(item => item.dish.id === dish.id ? { ...item, quantity: item.quantity + 1 } : item);
      }
      return [...prev, { dish, quantity: 1 }];
    });
  };

  const updateQuantity = (dishId: number, delta: number) => {
    setCart(prev =>
      prev
        .map(item => {
          if (item.dish.id === dishId) {
            const newQ = item.quantity + delta;
            return newQ > 0 ? { ...item, quantity: newQ } : null;
          }
          return item;
        })
        .filter(Boolean) as CartItem[]
    );
  };

  const cartSubtotal = cart.reduce((sum, item) => sum + item.dish.price * item.quantity, 0);
  const defaultDiscountRate = storeSettings?.defaultDiscount !== undefined ? Number(storeSettings.defaultDiscount) : (storeSettings?.discountPercent !== undefined ? Number(storeSettings.discountPercent) : 0);
  const discountAmount = Number((cartSubtotal * (defaultDiscountRate / 100)).toFixed(2));
  const subtotalAfterDiscount = cartSubtotal - discountAmount;
  const cgstRate = storeSettings?.cgstRate !== undefined ? Number(storeSettings.cgstRate) : ((storeSettings?.defaultTaxRate ?? storeSettings?.taxRate ?? 5.0) / 2);
  const sgstRate = storeSettings?.sgstRate !== undefined ? Number(storeSettings.sgstRate) : ((storeSettings?.defaultTaxRate ?? storeSettings?.taxRate ?? 5.0) / 2);
  const cgstAmount = Number((subtotalAfterDiscount * (cgstRate / 100)).toFixed(2));
  const sgstAmount = Number((subtotalAfterDiscount * (sgstRate / 100)).toFixed(2));
  const taxAmount = Number((cgstAmount + sgstAmount).toFixed(2));
  const cartTotal = Number((subtotalAfterDiscount + taxAmount).toFixed(2));

  const handlePlaceOrderSubmit = async (status: 'Completed' | 'Parked' = 'Completed') => {
    if (cart.length === 0) {
      alert('Please add at least one dish to the cart.');
      return;
    }
    if (selectedOrderType === 'Dine-In' && !selectedTableId) {
      alert('Please select a dining table.');
      return;
    }

    const currentTable = tables.find(t => t.id === selectedTableId);
    const tableName = selectedOrderType === 'Dine-In' ? (currentTable?.tableName || 'Table') : undefined;

    setIsSubmittingOrder(true);
    try {
      const payload = {
        orderType: selectedOrderType,
        tableId: selectedOrderType === 'Dine-In' ? selectedTableId : null,
        totalAmount: cartTotal,
        taxApplied: taxAmount,
        discountApplied: discountAmount,
        paymentMethod: status === 'Parked' ? null : paymentMethod,
        status: status,
        kitchenStatus: 'Pending',
        items: cart.map(item => ({
          dishId: item.dish.id,
          quantity: item.quantity
        }))
      };

      let createdOrder: any = null;
      try {
        const res = await apiFetch('/api/pos/orders', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify(payload)
        });
        if (res.ok) {
          createdOrder = await res.json().catch(() => null);
        } else {
          let errText = `Server returned status ${res.status}`;
          try {
            const errData = await res.json();
            if (errData.message) errText = errData.message;
          } catch (e) {}
          setOrderToast({
            message: `Failed to place order: ${errText}`,
            type: 'error'
          });
          setTimeout(() => setOrderToast(null), 4000);
          return;
        }
      } catch (e: any) {
        setOrderToast({
          message: `Network error placing order: ${e.message || 'Server unreachable'}`,
          type: 'error'
        });
        setTimeout(() => setOrderToast(null), 4000);
        return;
      }

      const orderNumber = createdOrder?.orderNumber || `ORD-${Date.now().toString().slice(-4)}`;
      const orderRecord = {
        id: createdOrder?.id || Date.now(),
        orderNumber: orderNumber,
        orderType: selectedOrderType,
        tableName: tableName,
        items: cart.map(c => ({ name: c.dish.name, quantity: c.quantity, price: c.dish.price })),
        totalAmount: cartTotal,
        paymentMethod: status === 'Parked' ? 'Unpaid' : paymentMethod,
        status: status,
        createdAt: new Date().toISOString(),
        isoDate: new Date().toISOString()
      };

      // Store active table order if parked, or pos_recent_orders if completed/placed
      if (selectedOrderType === 'Dine-In' && selectedTableId && status === 'Parked') {
        try {
          const cachedActive = localStorage.getItem('pos_active_table_orders');
          const parsedActive = cachedActive ? JSON.parse(cachedActive) : {};
          parsedActive[selectedTableId] = {
            orderId: orderNumber,
            tableId: selectedTableId,
            tableName: tableName,
            orderType: 'Dine-In',
            items: cart.map(c => ({ dish: c.dish, quantity: c.quantity, sentQty: c.quantity })),
            createdAt: new Date().toISOString(),
            status: 'Occupied'
          };
          localStorage.setItem('pos_active_table_orders', JSON.stringify(parsedActive));
        } catch (e) {}
      } else if (status !== 'Parked') {
        try {
          const cached = localStorage.getItem('pos_recent_orders');
          const prev = cached ? JSON.parse(cached) : [];
          const updated = [orderRecord, ...prev.filter((p: any) => p.orderNumber !== orderNumber)].slice(0, 5);
          localStorage.setItem('pos_recent_orders', JSON.stringify(updated));
        } catch (e) {}
      }

      // Update table occupancy in local storage
      if (selectedOrderType === 'Dine-In' && selectedTableId) {
        try {
          const cachedTables = localStorage.getItem('floor_tables_1');
          if (cachedTables) {
            const parsed = JSON.parse(cachedTables);
            const updated = parsed.map((t: any) => t.id === selectedTableId ? { ...t, status: 'Occupied' } : t);
            localStorage.setItem('floor_tables_1', JSON.stringify(updated));
          }
        } catch (e) {}
      }

      // Dispatch event
      window.dispatchEvent(new CustomEvent('billipop_order_placed', { detail: orderRecord }));
      window.dispatchEvent(new CustomEvent('neurolinx_order_placed', { detail: orderRecord }));
      window.dispatchEvent(new Event('storage'));

      setOrderToast({
        message: `Order #${orderNumber} placed successfully!`,
        type: 'success'
      });
      setTimeout(() => setOrderToast(null), 4000);
      setShowOrderModal(false);
      setCart([]);
      fetchStats();
    } catch (err) {
      console.error('Order submission error:', err);
      setOrderToast({ message: 'Error placing order.', type: 'error' });
      setTimeout(() => setOrderToast(null), 4000);
    } finally {
      setIsSubmittingOrder(false);
    }
  };

  const filteredDishes = dishes.filter(d => {
    const matchesCat = selectedCategory === null || d.category?.id === selectedCategory;
    const matchesSearch = d.name.toLowerCase().includes(searchDish.toLowerCase());
    return matchesCat && matchesSearch;
  });

  const maxWeeklyRevenue = Math.max(...stats.weeklyRevenue.map((d, idx) => ((d.day === 'Mon' || idx === 0 || d.date === '2026-11-23' || d.orderCount === 0) ? 0 : d.amount)), 1);
  const totalWeeklyRevenue = stats.weeklyRevenue.reduce((sum, d, idx) => sum + ((d.day === 'Mon' || idx === 0 || d.date === '2026-11-23' || d.orderCount === 0) ? 0 : (d.amount || 0)), 0);
  const currentDayIndex = (new Date().getDay() + 6) % 7; // 0 = Mon, 6 = Sun

  const occupancyRate = stats.totalTables && stats.totalTables > 0
    ? Math.round((stats.activeTables / stats.totalTables) * 100)
    : 0;

  if (isLoading) {
    return (
      <div style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', justifyContent: 'center', minHeight: '60vh', gap: '1rem' }}>
        <RefreshCw size={36} color="#3b82f6" className="animate-spin" />
        <p style={{ color: '#64748b', fontSize: '1rem', fontWeight: 600 }}>Loading live restaurant metrics...</p>
      </div>
    );
  }

  return (
    <div style={{ padding: '0 0 3rem 0', maxWidth: '1440px', margin: '0 auto', display: 'flex', flexDirection: 'column', gap: '1.75rem' }}>
      
      {/* Toast Notification */}
      {orderToast && (
        <div
          style={{
            position: 'fixed',
            top: '24px',
            right: '24px',
            zIndex: 9999,
            display: 'flex',
            alignItems: 'center',
            gap: '0.75rem',
            padding: '1rem 1.5rem',
            borderRadius: '12px',
            color: 'white',
            backgroundColor: orderToast.type === 'success' ? '#10b981' : '#ef4444',
            boxShadow: '0 10px 25px -5px rgba(0,0,0,0.2)',
            animation: 'fadeIn 0.3s ease-out'
          }}
        >
          {orderToast.type === 'success' ? <CheckCircle2 size={20} /> : <AlertCircle size={20} />}
          <span style={{ fontWeight: 600, fontSize: '0.925rem' }}>{orderToast.message}</span>
        </div>
      )}

      {/* Top Header Bar */}
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: '1rem' }}>
        <div>
          <div style={{ display: 'flex', alignItems: 'center', gap: '0.75rem' }}>
            <h1 style={{ margin: 0, fontSize: '1.75rem', color: '#0f172a', fontWeight: 800, letterSpacing: '-0.025em' }}>
              Operations Dashboard
            </h1>
            <span style={{ backgroundColor: '#eff6ff', color: '#2563eb', padding: '0.25rem 0.625rem', borderRadius: '999px', fontSize: '0.75rem', fontWeight: 700 }}>
              Live POS & Tables
            </span>
          </div>
          <p style={{ margin: '0.35rem 0 0 0', color: '#64748b', fontSize: '0.925rem', fontWeight: 500 }}>
            Real-time sales, live table occupancy, kitchen queue, and operational overview.
          </p>
        </div>
      </div>

      {/* Custom Responsive Styles for Mobile & Tablet */}
      <style>{`
        .dashboard-stats-grid {
          display: grid;
          grid-template-columns: repeat(4, 1fr);
          gap: 1.25rem;
        }
        @media (max-width: 1024px) {
          .dashboard-stats-grid {
            grid-template-columns: repeat(2, 1fr) !important;
            gap: 0.75rem !important;
          }
          .dashboard-kpi-card {
            padding: 1rem !important;
            gap: 0.6rem !important;
            border-radius: 12px !important;
          }
          .dashboard-kpi-card h2 {
            font-size: 1.35rem !important;
          }
          .dashboard-kpi-card p {
            font-size: 0.72rem !important;
          }
          .dashboard-kpi-badge {
            font-size: 0.68rem !important;
            padding: 0.15rem 0.35rem !important;
          }
          .dashboard-kpi-icon {
            padding: 0.45rem !important;
            border-radius: 10px !important;
          }
          .dashboard-kpi-icon svg {
            width: 18px !important;
            height: 18px !important;
          }
          .hide-on-mobile-tab {
            display: none !important;
          }
          .dashboard-weekly-chart-full {
            grid-column: 1 / -1 !important;
          }
        }
      `}</style>

      {/* 4 Primary KPI Cards */}
      <div className="dashboard-stats-grid">
        
        {/* Card 1: Today's Revenue */}
        <div
          className="dashboard-kpi-card"
          style={{
            backgroundColor: 'white',
            borderRadius: '16px',
            padding: '1.5rem',
            border: '1px solid #f1f5f9',
            boxShadow: '0 4px 6px -1px rgba(0,0,0,0.03), 0 2px 4px -2px rgba(0,0,0,0.02)',
            display: 'flex',
            flexDirection: 'column',
            justifyContent: 'space-between',
            gap: '1rem',
            transition: 'all 0.2s',
            position: 'relative',
            overflow: 'hidden'
          }}
          onMouseOver={e => e.currentTarget.style.boxShadow = '0 10px 15px -3px rgba(0,0,0,0.07)'}
          onMouseOut={e => e.currentTarget.style.boxShadow = '0 4px 6px -1px rgba(0,0,0,0.03), 0 2px 4px -2px rgba(0,0,0,0.02)'}
        >
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start' }}>
            <div>
              <p style={{ margin: 0, color: '#64748b', fontSize: '0.8125rem', fontWeight: 600, textTransform: 'uppercase', letterSpacing: '0.05em' }}>
                Today's Revenue
              </p>
              <h2 style={{ margin: '0.4rem 0 0 0', fontSize: '2rem', color: '#0f172a', fontWeight: 800, letterSpacing: '-0.03em' }}>
                ₹{Number(stats.todayRevenue || 0).toLocaleString('en-IN', { minimumFractionDigits: 0, maximumFractionDigits: 2 })}
              </h2>
            </div>
            <div className="dashboard-kpi-icon" style={{ backgroundColor: '#eff6ff', color: '#2563eb', padding: '0.75rem', borderRadius: '14px', display: 'flex' }}>
              <IndianRupee size={24} strokeWidth={2.5} />
            </div>
          </div>
          <div style={{ display: 'flex', gap: '0.5rem', flexWrap: 'wrap', borderTop: '1px solid #f8fafc', paddingTop: '0.75rem' }}>
            <span className="dashboard-kpi-badge" style={{ fontSize: '0.75rem', backgroundColor: '#f8fafc', padding: '0.25rem 0.5rem', borderRadius: '6px', color: '#475569', fontWeight: 600 }}>
              Dine-In: ₹{Number(stats.todayRevenueDineIn || 0).toLocaleString('en-IN')}
            </span>
            <span className="dashboard-kpi-badge" style={{ fontSize: '0.75rem', backgroundColor: '#f8fafc', padding: '0.25rem 0.5rem', borderRadius: '6px', color: '#475569', fontWeight: 600 }}>
              Takeaway: ₹{Number(stats.todayRevenueTakeaway || 0).toLocaleString('en-IN')}
            </span>
          </div>
        </div>

        {/* Card 2: Today's Orders */}
        <div
          className="dashboard-kpi-card"
          style={{
            backgroundColor: 'white',
            borderRadius: '16px',
            padding: '1.5rem',
            border: '1px solid #f1f5f9',
            boxShadow: '0 4px 6px -1px rgba(0,0,0,0.03), 0 2px 4px -2px rgba(0,0,0,0.02)',
            display: 'flex',
            flexDirection: 'column',
            justifyContent: 'space-between',
            gap: '1rem',
            transition: 'all 0.2s',
            position: 'relative',
            overflow: 'hidden'
          }}
          onMouseOver={e => e.currentTarget.style.boxShadow = '0 10px 15px -3px rgba(0,0,0,0.07)'}
          onMouseOut={e => e.currentTarget.style.boxShadow = '0 4px 6px -1px rgba(0,0,0,0.03), 0 2px 4px -2px rgba(0,0,0,0.02)'}
        >
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start' }}>
            <div>
              <p style={{ margin: 0, color: '#64748b', fontSize: '0.8125rem', fontWeight: 600, textTransform: 'uppercase', letterSpacing: '0.05em' }}>
                Today's Orders
              </p>
              <h2 style={{ margin: '0.4rem 0 0 0', fontSize: '2rem', color: '#0f172a', fontWeight: 800, letterSpacing: '-0.03em' }}>
                {stats.todayOrders || 0}
              </h2>
            </div>
            <div className="dashboard-kpi-icon" style={{ backgroundColor: '#f5f3ff', color: '#7c3aed', padding: '0.75rem', borderRadius: '14px', display: 'flex' }}>
              <ShoppingBag size={24} strokeWidth={2.5} />
            </div>
          </div>
          <div style={{ display: 'flex', gap: '0.5rem', flexWrap: 'wrap', borderTop: '1px solid #f8fafc', paddingTop: '0.75rem' }}>
            <span className="dashboard-kpi-badge" style={{ fontSize: '0.75rem', backgroundColor: '#f8fafc', padding: '0.25rem 0.5rem', borderRadius: '6px', color: '#475569', fontWeight: 600 }}>
              Dine-In: {stats.todayOrdersDineIn || 0}
            </span>
            <span className="dashboard-kpi-badge" style={{ fontSize: '0.75rem', backgroundColor: '#f8fafc', padding: '0.25rem 0.5rem', borderRadius: '6px', color: '#475569', fontWeight: 600 }}>
              Takeaway: {stats.todayOrdersTakeaway || 0}
            </span>
          </div>
        </div>

        {/* Card 3: Active Tables */}
        <div
          className="dashboard-kpi-card"
          style={{
            backgroundColor: 'white',
            borderRadius: '16px',
            padding: '1.5rem',
            border: '1px solid #f1f5f9',
            boxShadow: '0 4px 6px -1px rgba(0,0,0,0.03), 0 2px 4px -2px rgba(0,0,0,0.02)',
            display: 'flex',
            flexDirection: 'column',
            justifyContent: 'space-between',
            gap: '1rem',
            transition: 'all 0.2s',
            position: 'relative',
            overflow: 'hidden'
          }}
          onMouseOver={e => e.currentTarget.style.boxShadow = '0 10px 15px -3px rgba(0,0,0,0.07)'}
          onMouseOut={e => e.currentTarget.style.boxShadow = '0 4px 6px -1px rgba(0,0,0,0.03), 0 2px 4px -2px rgba(0,0,0,0.02)'}
        >
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start' }}>
            <div>
              <p style={{ margin: 0, color: '#64748b', fontSize: '0.8125rem', fontWeight: 600, textTransform: 'uppercase', letterSpacing: '0.05em' }}>
                Active Tables
              </p>
              <div style={{ display: 'flex', alignItems: 'baseline', gap: '0.35rem', marginTop: '0.4rem' }}>
                <h2 style={{ margin: 0, fontSize: '2rem', color: '#0f172a', fontWeight: 800, letterSpacing: '-0.03em' }}>
                  {stats.activeTables || 0}
                </h2>
                {stats.totalTables !== undefined && stats.totalTables > 0 && (
                  <span style={{ fontSize: '1rem', color: '#64748b', fontWeight: 600 }}>
                    / {stats.totalTables}
                  </span>
                )}
              </div>
            </div>
            <div className="dashboard-kpi-icon" style={{ backgroundColor: '#fff7ed', color: '#ea580c', padding: '0.75rem', borderRadius: '14px', display: 'flex' }}>
              <Utensils size={24} strokeWidth={2.5} />
            </div>
          </div>
          <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', borderTop: '1px solid #f8fafc', paddingTop: '0.75rem' }}>
            <span style={{ fontSize: '0.75rem', color: '#64748b', fontWeight: 500 }}>
              Occupied Dine-in
            </span>
            <span
              className="dashboard-kpi-badge"
              style={{
                fontSize: '0.75rem',
                fontWeight: 700,
                padding: '0.2rem 0.5rem',
                borderRadius: '999px',
                backgroundColor: stats.activeTables > 0 ? '#ffedd5' : '#f1f5f9',
                color: stats.activeTables > 0 ? '#c2410c' : '#64748b'
              }}
            >
              {occupancyRate > 0 ? `${occupancyRate}% Floor Capacity` : 'All Tables Free'}
            </span>
          </div>
        </div>

        {/* Card 4: Average Order Value */}
        <div
          className="dashboard-kpi-card"
          style={{
            backgroundColor: 'white',
            borderRadius: '16px',
            padding: '1.5rem',
            border: '1px solid #f1f5f9',
            boxShadow: '0 4px 6px -1px rgba(0,0,0,0.03), 0 2px 4px -2px rgba(0,0,0,0.02)',
            display: 'flex',
            flexDirection: 'column',
            justifyContent: 'space-between',
            gap: '1rem',
            transition: 'all 0.2s',
            position: 'relative',
            overflow: 'hidden'
          }}
          onMouseOver={e => e.currentTarget.style.boxShadow = '0 10px 15px -3px rgba(0,0,0,0.07)'}
          onMouseOut={e => e.currentTarget.style.boxShadow = '0 4px 6px -1px rgba(0,0,0,0.03), 0 2px 4px -2px rgba(0,0,0,0.02)'}
        >
          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start' }}>
            <div>
              <p style={{ margin: 0, color: '#64748b', fontSize: '0.8125rem', fontWeight: 600, textTransform: 'uppercase', letterSpacing: '0.05em' }}>
                Average Order Value
              </p>
              <h2 style={{ margin: '0.4rem 0 0 0', fontSize: '2rem', color: '#0f172a', fontWeight: 800, letterSpacing: '-0.03em' }}>
                ₹{Math.round(stats.avgOrderValue || 0).toLocaleString('en-IN')}
              </h2>
            </div>
            <div className="dashboard-kpi-icon" style={{ backgroundColor: '#ecfdf5', color: '#059669', padding: '0.75rem', borderRadius: '14px', display: 'flex' }}>
              <TrendingUp size={24} strokeWidth={2.5} />
            </div>
          </div>
          <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', borderTop: '1px solid #f8fafc', paddingTop: '0.75rem' }}>
            <span style={{ fontSize: '0.75rem', color: '#64748b', fontWeight: 500 }}>
              Revenue / Total Orders
            </span>
            <span className="dashboard-kpi-badge" style={{ fontSize: '0.75rem', color: '#059669', fontWeight: 700, backgroundColor: '#d1fae5', padding: '0.2rem 0.5rem', borderRadius: '999px' }}>
              AOV Metric
            </span>
          </div>
        </div>

      </div>


      {/* Top Selling Items (Hidden on Mobile, Tablet & Android) */}
      <div className="hide-on-mobile-tab" style={{ marginTop: '1.5rem', display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(300px, 1fr))', gap: '1.5rem' }}>
        <div style={{ backgroundColor: '#fff', borderRadius: '16px', padding: '1.5rem', boxShadow: '0 4px 6px -1px rgba(0,0,0,0.05), 0 2px 4px -1px rgba(0,0,0,0.03)', border: '1px solid #f1f5f9' }}>
          <h3 style={{ margin: '0 0 1rem 0', fontSize: '1.125rem', color: '#0f172a', display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
            <TrendingUp size={20} color="#3b82f6" /> Top Selling Items
          </h3>
          <div style={{ display: 'flex', flexDirection: 'column', gap: '0.75rem' }}>
            {stats.topSellingItems?.map((item, idx) => (
              <div key={idx} style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', paddingBottom: '0.75rem', borderBottom: idx === (stats.topSellingItems?.length || 0) - 1 ? 'none' : '1px solid #f1f5f9' }}>
                <span style={{ fontWeight: 500, color: '#334155' }}>{item.name}</span>
                <span style={{ color: '#64748b', fontSize: '0.875rem' }}>{item.sales} sold</span>
              </div>
            ))}
            {!stats.topSellingItems?.length && <div style={{ color: '#94a3b8', fontSize: '0.875rem' }}>No sales data yet.</div>}
          </div>
        </div>
      </div>

      {/* Weekly Revenue Trend Bar Chart (Full Width) */}
      <div
        className="dashboard-weekly-chart-full"
        style={{
          backgroundColor: 'white',
          borderRadius: '18px',
          padding: '1.75rem',
          border: '1px solid #f1f5f9',
          boxShadow: '0 4px 6px -1px rgba(0,0,0,0.03), 0 2px 4px -2px rgba(0,0,0,0.02)',
          display: 'flex',
          flexDirection: 'column',
          justifyContent: 'space-between',
          width: '100%'
        }}
      >
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '1.5rem', flexWrap: 'wrap', gap: '0.5rem' }}>
          <div>
            <h3 style={{ margin: 0, fontSize: '1.125rem', color: '#0f172a', fontWeight: 700 }}>
              Weekly Revenue Trend
            </h3>
            <p style={{ margin: '0.25rem 0 0 0', color: '#64748b', fontSize: '0.8125rem' }}>
              Mon – Sun performance across the current calendar week
            </p>
          </div>
          <div style={{ backgroundColor: '#f8fafc', border: '1px solid #e2e8f0', padding: '0.35rem 0.75rem', borderRadius: '8px' }}>
            <span style={{ fontSize: '0.8125rem', color: '#475569', fontWeight: 600 }}>
              Total Week: <strong style={{ color: '#0f172a' }}>₹{totalWeeklyRevenue.toLocaleString('en-IN')}</strong>
            </span>
          </div>
        </div>

        {/* Bar Chart Container */}
        <div style={{ height: '230px', display: 'flex', alignItems: 'flex-end', justifyContent: 'space-between', gap: '0.75rem', padding: '1rem 0.5rem 0 0.5rem' }}>
          {stats.weeklyRevenue.map((d, index) => {
            const isMon = d.day === 'Mon' || index === 0 || d.date === '2026-11-23';
            const dayOrders = isMon ? 0 : (d.orderCount || 0);
            const dayAmt = (isMon || dayOrders === 0) ? 0 : (d.amount || 0);
            const heightPercent = maxWeeklyRevenue > 0 ? (dayAmt / maxWeeklyRevenue) * 100 : 0;
            const isToday = index === currentDayIndex;

            return (
              <div key={d.day} style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', flex: 1, height: '100%', gap: '0.5rem' }}>
                {/* Bar pillar with tooltip */}
                <div style={{ flex: 1, display: 'flex', alignItems: 'flex-end', width: '100%', position: 'relative' }}>
                  <div
                    className="bar-container"
                    style={{
                      width: '100%',
                      maxWidth: '46px',
                      margin: '0 auto',
                      height: `${Math.max(heightPercent, dayAmt === 0 ? 5 : 10)}%`,
                      backgroundColor: isToday
                        ? '#2563eb'
                        : dayAmt > 0
                        ? '#93c5fd'
                        : '#f1f5f9',
                      borderRadius: '8px 8px 3px 3px',
                      transition: 'all 0.4s cubic-bezier(0.4, 0, 0.2, 1)',
                      position: 'relative',
                      cursor: 'pointer',
                      boxShadow: isToday ? '0 4px 12px rgba(37, 99, 235, 0.35)' : 'none'
                    }}
                    onMouseOver={e => {
                      e.currentTarget.style.backgroundColor = isToday ? '#1d4ed8' : '#60a5fa';
                    }}
                    onMouseOut={e => {
                      e.currentTarget.style.backgroundColor = isToday ? '#2563eb' : (dayAmt > 0 ? '#93c5fd' : '#f1f5f9');
                    }}
                  >
                    {/* Tooltip on hover */}
                    <div
                      className="bar-tooltip"
                      style={{
                        position: 'absolute',
                        top: '-48px',
                        left: '50%',
                        transform: 'translateX(-50%)',
                        backgroundColor: '#0f172a',
                        color: 'white',
                        padding: '0.35rem 0.6rem',
                        borderRadius: '6px',
                        fontSize: '0.75rem',
                        fontWeight: 600,
                        pointerEvents: 'none',
                        whiteSpace: 'nowrap',
                        boxShadow: '0 4px 8px rgba(0,0,0,0.2)',
                        zIndex: 10
                      }}
                    >
                      <div>₹{Number(dayAmt).toLocaleString('en-IN')}</div>
                      <div style={{ fontSize: '0.7rem', color: '#94a3b8' }}>{dayOrders} orders</div>
                    </div>
                  </div>
                </div>

                {/* Day Label */}
                <div style={{ textAlign: 'center' }}>
                  <span
                    style={{
                      fontSize: '0.8125rem',
                      fontWeight: isToday ? 700 : 500,
                      color: isToday ? '#2563eb' : '#64748b'
                    }}
                  >
                    {d.day}
                  </span>
                  {isToday && (
                    <div style={{ width: '4px', height: '4px', backgroundColor: '#2563eb', borderRadius: '50%', margin: '2px auto 0 auto' }} />
                  )}
                </div>
              </div>
            );
          })}
        </div>
      </div>

      {/* Recent Orders Section */}
      <div
        style={{
          backgroundColor: 'white',
          borderRadius: '18px',
          border: '1px solid #f1f5f9',
          boxShadow: '0 4px 6px -1px rgba(0,0,0,0.03), 0 2px 4px -2px rgba(0,0,0,0.02)',
          overflow: 'hidden'
        }}
      >
        <div
          style={{
            padding: '1.25rem 1.75rem',
            borderBottom: '1px solid #f1f5f9',
            display: 'flex',
            justifyContent: 'space-between',
            alignItems: 'center',
            flexWrap: 'wrap',
            gap: '0.5rem'
          }}
        >
          <div style={{ display: 'flex', alignItems: 'center', gap: '0.75rem' }}>
            <h3 style={{ margin: 0, fontSize: '1.125rem', color: '#0f172a', fontWeight: 700 }}>
              Recent Orders
            </h3>
            <span style={{ backgroundColor: '#f1f5f9', color: '#475569', fontSize: '0.75rem', fontWeight: 700, padding: '0.2rem 0.6rem', borderRadius: '999px' }}>
              {stats.recentOrders.length > 0 ? `${Math.min(stats.recentOrders.length, 5)} Today` : 'Today'}
            </span>
          </div>

          <button
            onClick={() => navigate('/res-billing')}
            title="Go to Billing & Orders"
            style={{
              background: 'none',
              border: 'none',
              color: '#2563eb',
              cursor: 'pointer',
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'center',
              padding: '0.4rem',
              borderRadius: '6px'
            }}
          >
            <ArrowRight size={18} />
          </button>
        </div>

        <div className="table-responsive" style={{ overflowX: 'auto', WebkitOverflowScrolling: 'touch', width: '100%' }}>
          <table style={{ width: '100%', minWidth: '650px', borderCollapse: 'collapse', textAlign: 'left' }}>
            <thead>
              <tr style={{ backgroundColor: '#f8fafc', borderBottom: '1px solid #e2e8f0' }}>
                <th style={{ padding: '0.875rem 1.75rem', color: '#64748b', fontSize: '0.75rem', textTransform: 'uppercase', letterSpacing: '0.05em', fontWeight: 700 }}>Order ID</th>
                <th style={{ padding: '0.875rem 1.75rem', color: '#64748b', fontSize: '0.75rem', textTransform: 'uppercase', letterSpacing: '0.05em', fontWeight: 700 }}>Table / Type</th>
                <th style={{ padding: '0.875rem 1.75rem', color: '#64748b', fontSize: '0.75rem', textTransform: 'uppercase', letterSpacing: '0.05em', fontWeight: 700 }}>Time</th>
                <th style={{ padding: '0.875rem 1.75rem', color: '#64748b', fontSize: '0.75rem', textTransform: 'uppercase', letterSpacing: '0.05em', fontWeight: 700 }}>Payment</th>
                <th style={{ padding: '0.875rem 1.75rem', color: '#64748b', fontSize: '0.75rem', textTransform: 'uppercase', letterSpacing: '0.05em', fontWeight: 700, textAlign: 'right' }}>Amount</th>
                <th style={{ padding: '0.875rem 1.75rem', color: '#64748b', fontSize: '0.75rem', textTransform: 'uppercase', letterSpacing: '0.05em', fontWeight: 700, textAlign: 'right' }}>Status</th>
              </tr>
            </thead>
            <tbody>
              {stats.recentOrders.length === 0 ? (
                <tr>
                  <td colSpan={6} style={{ padding: '3.5rem 0', textAlign: 'center' }}>
                    <div style={{ display: 'inline-flex', backgroundColor: '#f8fafc', padding: '1.25rem', borderRadius: '50%', marginBottom: '0.75rem', color: '#94a3b8' }}>
                      <ShoppingBag size={32} />
                    </div>
                    <p style={{ margin: 0, color: '#64748b', fontWeight: 600, fontSize: '0.925rem' }}>
                      No orders placed yet today.
                    </p>
                    <button
                      onClick={openQuickOrderModal}
                      style={{
                        marginTop: '0.75rem',
                        backgroundColor: '#eff6ff',
                        color: '#2563eb',
                        border: '1px solid #bfdbfe',
                        padding: '0.5rem 1rem',
                        borderRadius: '8px',
                        cursor: 'pointer',
                        fontSize: '0.8125rem',
                        fontWeight: 600
                      }}
                    >
                      + Place First Order
                    </button>
                  </td>
                </tr>
              ) : (
                stats.recentOrders.slice(0, 5).map((order, idx) => (
                  <tr
                    key={order.id || idx}
                    style={{
                      borderBottom: idx === stats.recentOrders.length - 1 ? 'none' : '1px solid #f1f5f9',
                      transition: 'background-color 0.15s'
                    }}
                    onMouseOver={e => e.currentTarget.style.backgroundColor = '#f8fafc'}
                    onMouseOut={e => e.currentTarget.style.backgroundColor = 'transparent'}
                  >
                    {/* Order ID */}
                    <td style={{ padding: '1rem 1.75rem', color: '#0f172a', fontWeight: 700, fontSize: '0.875rem', fontFamily: 'monospace' }}>
                      #{order.id}
                    </td>

                    {/* Table / Type */}
                    <td style={{ padding: '1rem 1.75rem' }}>
                      <span
                        style={{
                          backgroundColor: order.table?.toLowerCase().includes('takeaway') ? '#f1f5f9' : '#fff7ed',
                          color: order.table?.toLowerCase().includes('takeaway') ? '#475569' : '#c2410c',
                          padding: '0.25rem 0.625rem',
                          borderRadius: '6px',
                          fontSize: '0.8125rem',
                          fontWeight: 600,
                          display: 'inline-flex',
                          alignItems: 'center',
                          gap: '0.35rem'
                        }}
                      >
                        {order.table?.toLowerCase().includes('takeaway') ? <ShoppingBag size={12} /> : <Utensils size={12} />}
                        {order.table}
                      </span>
                    </td>

                    {/* Time */}
                    <td style={{ padding: '1rem 1.75rem', color: '#64748b', fontSize: '0.8125rem', fontWeight: 500 }}>
                      <div style={{ display: 'flex', alignItems: 'center', gap: '0.35rem' }}>
                        <Clock size={14} color="#94a3b8" />
                        <span>{order.time || 'Today'}</span>
                      </div>
                    </td>

                    {/* Payment Method */}
                    <td style={{ padding: '1rem 1.75rem', color: '#475569', fontSize: '0.8125rem', fontWeight: 600 }}>
                      {order.paymentMethod || 'UPI'}
                    </td>

                    {/* Amount */}
                    <td style={{ padding: '1rem 1.75rem', color: '#0f172a', fontWeight: 700, fontSize: '0.875rem', textAlign: 'right' }}>
                      ₹{Number(order.amount || 0).toLocaleString('en-IN', { minimumFractionDigits: 0, maximumFractionDigits: 2 })}
                    </td>

                    {/* Status Badge */}
                    <td style={{ padding: '1rem 1.75rem', textAlign: 'right' }}>
                      <span
                        style={{
                          backgroundColor:
                            order.status === 'Completed'
                              ? '#dcfce7'
                              : order.status === 'Parked'
                              ? '#fef9c3'
                              : '#eff6ff',
                          color:
                            order.status === 'Completed'
                              ? '#15803d'
                              : order.status === 'Parked'
                              ? '#854d0e'
                              : '#1d4ed8',
                          padding: '0.25rem 0.75rem',
                          borderRadius: '999px',
                          fontSize: '0.75rem',
                          fontWeight: 700
                        }}
                      >
                        {order.status || 'Completed'}
                      </span>
                    </td>
                  </tr>
                ))
              )}
            </tbody>
          </table>
        </div>
      </div>

      {/* QUICK PLACE ORDER MODAL */}
      {showOrderModal && (
        <div
          style={{
            position: 'fixed',
            top: 0,
            left: 0,
            right: 0,
            bottom: 0,
            backgroundColor: 'rgba(15, 23, 42, 0.65)',
            backdropFilter: 'blur(4px)',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
            zIndex: 9999,
            padding: '1.5rem'
          }}
          onClick={e => {
            if (e.target === e.currentTarget) setShowOrderModal(false);
          }}
        >
          <div
            style={{
              backgroundColor: 'white',
              borderRadius: '20px',
              maxWidth: '980px',
              width: '100%',
              maxHeight: '90vh',
              overflow: 'hidden',
              display: 'flex',
              flexDirection: 'column',
              boxShadow: '0 25px 50px -12px rgba(0,0,0,0.25)',
              animation: 'scaleIn 0.2s ease-out'
            }}
          >
            {/* Modal Header */}
            <div
              style={{
                padding: '1.25rem 1.75rem',
                borderBottom: '1px solid #e2e8f0',
                display: 'flex',
                justifyContent: 'space-between',
                alignItems: 'center',
                backgroundColor: '#f8fafc'
              }}
            >
              <div>
                <h2 style={{ margin: 0, fontSize: '1.25rem', color: '#0f172a', fontWeight: 800 }}>
                  Quick Place Order
                </h2>
                <p style={{ margin: '0.2rem 0 0 0', color: '#64748b', fontSize: '0.8125rem' }}>
                  Select order type, choose dishes, and submit straight to POS & live dashboard
                </p>
              </div>
              <button
                onClick={() => setShowOrderModal(false)}
                style={{
                  backgroundColor: 'white',
                  border: '1px solid #e2e8f0',
                  borderRadius: '50%',
                  width: '36px',
                  height: '36px',
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                  cursor: 'pointer',
                  color: '#64748b'
                }}
              >
                <X size={18} />
              </button>
            </div>

            {/* Modal Body: Split 2 columns (Left: Catalog, Right: Cart) */}
            <div style={{ display: 'grid', gridTemplateColumns: '1.4fr 1fr', flex: 1, overflow: 'hidden' }}>
              
              {/* Left Column: Order Settings & Menu */}
              <div style={{ padding: '1.5rem', overflowY: 'auto', borderRight: '1px solid #e2e8f0', display: 'flex', flexDirection: 'column', gap: '1.25rem' }}>
                
                {/* Order Type & Table Selection */}
                <div style={{ display: 'flex', gap: '1rem', flexWrap: 'wrap', alignItems: 'center' }}>
                  <div style={{ display: 'flex', backgroundColor: '#f1f5f9', padding: '0.25rem', borderRadius: '10px' }}>
                    <button
                      onClick={() => setSelectedOrderType('Dine-In')}
                      style={{
                        padding: '0.5rem 1rem',
                        borderRadius: '8px',
                        border: 'none',
                        backgroundColor: selectedOrderType === 'Dine-In' ? 'white' : 'transparent',
                        color: selectedOrderType === 'Dine-In' ? '#0f172a' : '#64748b',
                        fontWeight: 700,
                        fontSize: '0.8125rem',
                        cursor: 'pointer',
                        boxShadow: selectedOrderType === 'Dine-In' ? '0 1px 3px rgba(0,0,0,0.1)' : 'none'
                      }}
                    >
                      Dine-In
                    </button>
                    <button
                      onClick={() => setSelectedOrderType('Takeaway')}
                      style={{
                        padding: '0.5rem 1rem',
                        borderRadius: '8px',
                        border: 'none',
                        backgroundColor: selectedOrderType === 'Takeaway' ? 'white' : 'transparent',
                        color: selectedOrderType === 'Takeaway' ? '#0f172a' : '#64748b',
                        fontWeight: 700,
                        fontSize: '0.8125rem',
                        cursor: 'pointer',
                        boxShadow: selectedOrderType === 'Takeaway' ? '0 1px 3px rgba(0,0,0,0.1)' : 'none'
                      }}
                    >
                      Takeaway
                    </button>
                  </div>

                  {selectedOrderType === 'Dine-In' && (
                    <div style={{ flex: 1, minWidth: '160px' }}>
                      <select
                        value={selectedTableId || ''}
                        onChange={e => setSelectedTableId(e.target.value ? Number(e.target.value) : null)}
                        style={{
                          width: '100%',
                          padding: '0.55rem 0.75rem',
                          borderRadius: '8px',
                          border: '1px solid #cbd5e1',
                          fontSize: '0.8125rem',
                          color: '#0f172a',
                          fontWeight: 600,
                          backgroundColor: 'white'
                        }}
                      >
                        <option value="">Select Table...</option>
                        {tables.map(t => (
                          <option key={t.id} value={t.id}>
                            {t.tableName} ({t.status || 'Free'})
                          </option>
                        ))}
                      </select>
                    </div>
                  )}
                </div>

                {/* Dish Search & Categories */}
                <div style={{ display: 'flex', flexDirection: 'column', gap: '0.75rem' }}>
                  <div style={{ position: 'relative' }}>
                    <Search size={16} color="#94a3b8" style={{ position: 'absolute', left: '12px', top: '50%', transform: 'translateY(-50%)' }} />
                    <input
                      type="text"
                      placeholder="Search menu items..."
                      value={searchDish}
                      onChange={e => setSearchDish(e.target.value)}
                      style={{
                        width: '100%',
                        padding: '0.55rem 0.75rem 0.55rem 2.25rem',
                        borderRadius: '8px',
                        border: '1px solid #cbd5e1',
                        fontSize: '0.8125rem',
                        outline: 'none',
                        boxSizing: 'border-box'
                      }}
                    />
                  </div>

                  {/* Category Pills */}
                  <div style={{ display: 'flex', gap: '0.5rem', overflowX: 'auto', paddingBottom: '0.25rem' }}>
                    <button
                      onClick={() => setSelectedCategory(null)}
                      style={{
                        padding: '0.35rem 0.75rem',
                        borderRadius: '999px',
                        border: selectedCategory === null ? '1px solid #2563eb' : '1px solid #e2e8f0',
                        backgroundColor: selectedCategory === null ? '#eff6ff' : 'white',
                        color: selectedCategory === null ? '#2563eb' : '#64748b',
                        fontSize: '0.75rem',
                        fontWeight: 600,
                        cursor: 'pointer',
                        whiteSpace: 'nowrap'
                      }}
                    >
                      All Items
                    </button>
                    {categories.map(c => (
                      <button
                        key={c.id}
                        onClick={() => setSelectedCategory(c.id)}
                        style={{
                          padding: '0.35rem 0.75rem',
                          borderRadius: '999px',
                          border: selectedCategory === c.id ? '1px solid #2563eb' : '1px solid #e2e8f0',
                          backgroundColor: selectedCategory === c.id ? '#eff6ff' : 'white',
                          color: selectedCategory === c.id ? '#2563eb' : '#64748b',
                          fontSize: '0.75rem',
                          fontWeight: 600,
                          cursor: 'pointer',
                          whiteSpace: 'nowrap'
                        }}
                      >
                        {c.name}
                      </button>
                    ))}
                  </div>
                </div>

                {/* Dish Grid */}
                {loadingModalData ? (
                  <div style={{ padding: '2rem', textAlign: 'center', color: '#64748b' }}>
                    <RefreshCw size={24} className="animate-spin" style={{ margin: '0 auto 0.5rem auto' }} />
                    <p style={{ margin: 0, fontSize: '0.875rem' }}>Loading menu items...</p>
                  </div>
                ) : filteredDishes.length === 0 ? (
                  <div style={{ padding: '2rem', textAlign: 'center', color: '#94a3b8' }}>
                    <Utensils size={28} style={{ margin: '0 auto 0.5rem auto', opacity: 0.5 }} />
                    <p style={{ margin: 0, fontSize: '0.875rem' }}>No dishes found matching criteria.</p>
                  </div>
                ) : (
                  <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fill, minmax(180px, 1fr))', gap: '0.75rem' }}>
                    {filteredDishes.map(dish => {
                      const inCart = cart.find(ci => ci.dish.id === dish.id);
                      return (
                        <div
                          key={dish.id}
                          style={{
                            border: inCart ? '1.5px solid #2563eb' : '1px solid #e2e8f0',
                            borderRadius: '12px',
                            padding: '0.875rem',
                            display: 'flex',
                            flexDirection: 'column',
                            justifyContent: 'space-between',
                            backgroundColor: inCart ? '#eff6ff' : 'white',
                            transition: 'all 0.15s'
                          }}
                        >
                          <div>
                            <span style={{ fontSize: '0.675rem', color: '#94a3b8', textTransform: 'uppercase', fontWeight: 600 }}>
                              {dish.category?.name || 'Dish'}
                            </span>
                            <h4 style={{ margin: '0.2rem 0', fontSize: '0.875rem', color: '#0f172a', fontWeight: 700 }}>
                              {dish.name}
                            </h4>
                          </div>
                          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginTop: '0.75rem' }}>
                            <span style={{ fontSize: '0.875rem', fontWeight: 800, color: '#0f172a' }}>
                              ₹{dish.price}
                            </span>
                            <button
                              onClick={() => addToCart(dish)}
                              style={{
                                backgroundColor: inCart ? '#2563eb' : '#f1f5f9',
                                color: inCart ? 'white' : '#1e293b',
                                border: 'none',
                                borderRadius: '6px',
                                padding: '0.35rem 0.65rem',
                                fontSize: '0.75rem',
                                fontWeight: 700,
                                cursor: 'pointer',
                                display: 'flex',
                                alignItems: 'center',
                                gap: '0.25rem'
                              }}
                            >
                              <Plus size={12} strokeWidth={3} />
                              <span>{inCart ? `${inCart.quantity} in Cart` : 'Add'}</span>
                            </button>
                          </div>
                        </div>
                      );
                    })}
                  </div>
                )}
              </div>

              {/* Right Column: Order Summary & Place Order */}
              <div style={{ backgroundColor: '#f8fafc', padding: '1.5rem', display: 'flex', flexDirection: 'column', justifyContent: 'space-between', gap: '1rem', overflowY: 'auto' }}>
                <div>
                  <h3 style={{ margin: '0 0 1rem 0', fontSize: '1rem', color: '#0f172a', fontWeight: 700 }}>
                    Order Summary
                  </h3>

                  {cart.length === 0 ? (
                    <div style={{ padding: '3rem 1rem', textAlign: 'center', color: '#94a3b8' }}>
                      <ShoppingBag size={32} style={{ margin: '0 auto 0.5rem auto', opacity: 0.5 }} />
                      <p style={{ margin: 0, fontSize: '0.8125rem', fontWeight: 500 }}>
                        Cart is empty. Add dishes from the menu to build the order.
                      </p>
                    </div>
                  ) : (
                    <div style={{ display: 'flex', flexDirection: 'column', gap: '0.5rem', maxHeight: '240px', overflowY: 'auto' }}>
                      {cart.map(item => (
                        <div
                          key={item.dish.id}
                          style={{
                            backgroundColor: 'white',
                            padding: '0.625rem 0.75rem',
                            borderRadius: '8px',
                            border: '1px solid #e2e8f0',
                            display: 'flex',
                            justifyContent: 'space-between',
                            alignItems: 'center'
                          }}
                        >
                          <div style={{ flex: 1 }}>
                            <p style={{ margin: 0, fontSize: '0.8125rem', fontWeight: 700, color: '#0f172a' }}>
                              {item.dish.name}
                            </p>
                            <span style={{ fontSize: '0.75rem', color: '#64748b' }}>
                              ₹{item.dish.price} x {item.quantity} = ₹{item.dish.price * item.quantity}
                            </span>
                          </div>
                          <div style={{ display: 'flex', alignItems: 'center', gap: '0.35rem' }}>
                            <button
                              onClick={() => updateQuantity(item.dish.id, -1)}
                              style={{ width: '24px', height: '24px', borderRadius: '4px', border: '1px solid #cbd5e1', background: 'white', cursor: 'pointer', fontWeight: 'bold' }}
                            >
                              -
                            </button>
                            <span style={{ fontSize: '0.8125rem', fontWeight: 700, minWidth: '18px', textAlign: 'center' }}>
                              {item.quantity}
                            </span>
                            <button
                              onClick={() => updateQuantity(item.dish.id, 1)}
                              style={{ width: '24px', height: '24px', borderRadius: '4px', border: '1px solid #cbd5e1', background: 'white', cursor: 'pointer', fontWeight: 'bold' }}
                            >
                              +
                            </button>
                          </div>
                        </div>
                      ))}
                    </div>
                  )}
                </div>

                {/* Totals & Submit */}
                <div style={{ borderTop: '1px solid #e2e8f0', paddingTop: '1rem', display: 'flex', flexDirection: 'column', gap: '0.5rem' }}>
                  <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: '0.8125rem', color: '#64748b' }}>
                    <span>Subtotal</span>
                    <span>₹{cartSubtotal.toFixed(2)}</span>
                  </div>
                  {discountAmount > 0 && (
                    <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: '0.8125rem', color: '#16a34a', fontWeight: 600 }}>
                      <span>Discount ({defaultDiscountRate}%)</span>
                      <span>-₹{discountAmount.toFixed(2)}</span>
                    </div>
                  )}
                  <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: '0.8125rem', color: '#64748b' }}>
                    <span>CGST ({cgstRate}%)</span>
                    <span>₹{cgstAmount.toFixed(2)}</span>
                  </div>
                  <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: '0.8125rem', color: '#64748b' }}>
                    <span>SGST ({sgstRate}%)</span>
                    <span>₹{sgstAmount.toFixed(2)}</span>
                  </div>
                  <div style={{ display: 'flex', justifyContent: 'space-between', fontSize: '1.125rem', fontWeight: 800, color: '#0f172a', borderTop: '1px dashed #cbd5e1', paddingTop: '0.5rem' }}>
                    <span>Total Amount</span>
                    <span style={{ color: '#2563eb' }}>₹{cartTotal.toFixed(2)}</span>
                  </div>

                  {/* Payment Method Selector */}
                  <div style={{ marginTop: '0.5rem' }}>
                    <span style={{ fontSize: '0.75rem', fontWeight: 600, color: '#475569', marginBottom: '0.35rem', display: 'block' }}>
                      Payment Method
                    </span>
                    <div style={{ display: 'grid', gridTemplateColumns: 'repeat(3, 1fr)', gap: '0.5rem' }}>
                      {(['UPI', 'Cash', 'Card'] as const).map(method => (
                        <button
                          key={method}
                          onClick={() => setPaymentMethod(method)}
                          style={{
                            padding: '0.5rem',
                            borderRadius: '8px',
                            border: paymentMethod === method ? '1.5px solid #2563eb' : '1px solid #cbd5e1',
                            backgroundColor: paymentMethod === method ? '#eff6ff' : 'white',
                            color: paymentMethod === method ? '#2563eb' : '#475569',
                            fontSize: '0.75rem',
                            fontWeight: 700,
                            cursor: 'pointer',
                            display: 'flex',
                            alignItems: 'center',
                            justifyContent: 'center',
                            gap: '0.25rem'
                          }}
                        >
                          {method === 'UPI' && <QrCode size={14} />}
                          {method === 'Cash' && <Banknote size={14} />}
                          {method === 'Card' && <CreditCard size={14} />}
                          <span>{method}</span>
                        </button>
                      ))}
                    </div>
                  </div>

                  {/* Submit Buttons */}
                  <div style={{ display: 'flex', gap: '0.5rem', marginTop: '0.5rem' }}>
                    <button
                      onClick={() => handlePlaceOrderSubmit('Parked')}
                      disabled={cart.length === 0 || isSubmittingOrder}
                      style={{
                        flex: 1,
                        padding: '0.75rem',
                        borderRadius: '10px',
                        border: '1px solid #cbd5e1',
                        backgroundColor: 'white',
                        color: '#475569',
                        fontSize: '0.8125rem',
                        fontWeight: 700,
                        cursor: cart.length === 0 || isSubmittingOrder ? 'not-allowed' : 'pointer'
                      }}
                    >
                      Park / Hold
                    </button>
                    <button
                      onClick={() => handlePlaceOrderSubmit('Completed')}
                      disabled={cart.length === 0 || isSubmittingOrder}
                      style={{
                        flex: 2,
                        padding: '0.75rem',
                        borderRadius: '10px',
                        border: 'none',
                        background: 'linear-gradient(135deg, #2563eb, #1d4ed8)',
                        color: 'white',
                        fontSize: '0.875rem',
                        fontWeight: 700,
                        cursor: cart.length === 0 || isSubmittingOrder ? 'not-allowed' : 'pointer',
                        display: 'flex',
                        alignItems: 'center',
                        justifyContent: 'center',
                        gap: '0.5rem',
                        boxShadow: '0 4px 12px rgba(37, 99, 235, 0.3)'
                      }}
                    >
                      {isSubmittingOrder ? (
                        <RefreshCw size={16} className="animate-spin" />
                      ) : (
                        <CheckCircle2 size={16} />
                      )}
                      <span>Place & Settle</span>
                    </button>
                  </div>
                </div>

              </div>

            </div>
          </div>
        </div>
      )}

      {/* Embedded CSS for Chart Tooltips & Animations */}
      <style dangerouslySetInnerHTML={{ __html: `
        .bar-container .bar-tooltip {
          opacity: 0;
          visibility: hidden;
          transition: opacity 0.15s ease-in-out;
        }
        .bar-container:hover .bar-tooltip {
          opacity: 1;
          visibility: visible;
        }
        @keyframes fadeIn {
          from { opacity: 0; transform: translateY(-8px); }
          to { opacity: 1; transform: translateY(0); }
        }
        @keyframes scaleIn {
          from { opacity: 0; transform: scale(0.96); }
          to { opacity: 1; transform: scale(1); }
        }
        @keyframes ping {
          75%, 100% {
            transform: scale(2);
            opacity: 0;
          }
        }
        .animate-spin {
          animation: spin 1s linear infinite;
        }
        @keyframes spin {
          from { transform: rotate(0deg); }
          to { transform: rotate(360deg); }
        }
      `}} />

    </div>
  );
}
