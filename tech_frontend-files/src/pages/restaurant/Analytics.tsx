import { useState, useEffect } from 'react';
import { apiFetch } from '../../api';
import * as Icons from 'lucide-react';
import { LineChart, Line, BarChart, Bar, XAxis, YAxis, CartesianGrid, Tooltip, Legend, ResponsiveContainer, PieChart, Pie, Cell } from 'recharts';
import {
  isEligibleRevenueOrder,
  getISTHour,
  parseUtcDate,
  isUnwantedTestOrder,
  purgeUnwantedOrdersFromStorage
} from '../../utils/dateUtils';

const COLORS = ['#E88219', '#10b981', '#f59e0b', '#ef4444', '#8b5cf6', '#ec4899'];

export default function Analytics() {
  const [orders, setOrders] = useState<any[]>([]);
  const [isLoading, setIsLoading] = useState(true);
  const [activeBranchId, setActiveBranchId] = useState<string>(localStorage.getItem('activeBranchId') || 'global');

  useEffect(() => {
    // Listen for branch changes from MasterLayout top nav
    const handleBranchChange = () => {
      setActiveBranchId(localStorage.getItem('activeBranchId') || 'global');
    };
    window.addEventListener('branch_changed', handleBranchChange);
    return () => window.removeEventListener('branch_changed', handleBranchChange);
  }, []);

  useEffect(() => {
    setIsLoading(true);

    purgeUnwantedOrdersFromStorage();

    apiFetch('/api/pos/orders/all')
      .then(res => res.ok ? res.json() : [])
      .catch(() => [])
      .then(data => {
        const validOrders = Array.isArray(data)
          ? data.filter((o: any) => o && o.status === 'Completed' && !isUnwantedTestOrder(o))
          : [];
        setOrders(validOrders);
        setIsLoading(false);
      })
      .catch(e => { console.error(e); setIsLoading(false); });
  }, [activeBranchId]); // Refetch when branch context changes!

  // Analytics Engine - Revenue strictly from eligible completed and paid transactions
  const safeOrders = Array.isArray(orders) ? orders.filter((o: any) => !isUnwantedTestOrder(o)) : [];
  const eligibleOrders = safeOrders.filter(isEligibleRevenueOrder);
  const totalRevenue = eligibleOrders.length > 0 ? eligibleOrders.reduce((sum, o) => sum + (o?.totalAmount || 0), 0) : 0;
  
  // 1. Branch Performance (Only relevant if in 'global' view)
  const branchSales: Record<string, number> = {};
  eligibleOrders.forEach(o => {
    const bName = o.branch?.name || 'Headquarters / Unassigned';
    if (!branchSales[bName]) branchSales[bName] = 0;
    branchSales[bName] += (o.totalAmount || 0);
  });
  const branchChartData = Object.entries(branchSales).map(([name, revenue]) => ({ name, revenue })).sort((a, b) => b.revenue - a.revenue);

  // 2. Daily Sales Trend (Last 7 Days in IST)
  const last7DaysData: Record<string, number> = {};
  for (let i = 6; i >= 0; i--) {
    const d = new Date(Date.now() - i * 24 * 60 * 60 * 1000);
    const dateLabel = new Intl.DateTimeFormat('en-US', { timeZone: 'Asia/Kolkata', month: 'short', day: 'numeric' }).format(d);
    last7DaysData[dateLabel] = 0;
  }
  
  eligibleOrders.forEach(o => {
    if (o.createdAt) {
      const d = parseUtcDate(o.createdAt);
      if (d) {
        const dateStr = new Intl.DateTimeFormat('en-US', { timeZone: 'Asia/Kolkata', month: 'short', day: 'numeric' }).format(d);
        if (last7DaysData[dateStr] !== undefined) {
          last7DaysData[dateStr] += (o.totalAmount || 0);
        }
      }
    }
  });
  const trendChartData = Object.entries(last7DaysData).map(([date, revenue]) => ({ date, revenue }));

  // 3. Top Selling Items
  const dishSales: Record<string, { qty: number, rev: number }> = {};
  eligibleOrders.forEach(o => {
    if (o.items) {
      o.items.forEach((item: any) => {
        const dishName = item.dish?.name || item.name || 'Unknown';
        if (!dishSales[dishName]) dishSales[dishName] = { qty: 0, rev: 0 };
        dishSales[dishName].qty += item.quantity;
        dishSales[dishName].rev += (item.quantity * item.price);
      });
    }
  });
  const topDishes = Object.entries(dishSales).map(([name, stats]) => ({ name, value: stats.qty })).sort((a, b) => b.value - a.value).slice(0, 5);
  const topDishesRev = Object.entries(dishSales).map(([name, stats]) => ({ name, revenue: stats.rev })).sort((a, b) => b.revenue - a.revenue).slice(0, 5);

  // 4. Sales by Time Period (Asia/Kolkata hour)
  const salesByTime: Record<string, number> = {
    'Morning': 0, 'Afternoon': 0, 'Evening': 0, 'Late Night': 0
  };
  eligibleOrders.forEach(o => {
    if (o.createdAt) {
      const hour = getISTHour(o.createdAt);
      if (hour >= 6 && hour < 12) salesByTime['Morning'] += (o.totalAmount || 0);
      else if (hour >= 12 && hour < 17) salesByTime['Afternoon'] += (o.totalAmount || 0);
      else if (hour >= 17 && hour < 22) salesByTime['Evening'] += (o.totalAmount || 0);
      else salesByTime['Late Night'] += (o.totalAmount || 0);
    }
  });
  const timeChartData = Object.entries(salesByTime).map(([name, value]) => ({ name, value }));

  return (
    <div style={{ padding: '1rem', maxWidth: '1400px', margin: '0 auto', fontFamily: 'Inter, sans-serif' }}>
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '1.5rem', flexWrap: 'wrap', gap: '0.75rem' }}>
        <div>
          <h2 style={{ margin: 0, fontSize: '1.5rem', color: '#0f172a' }}>Advanced BI Dashboard</h2>
          <p style={{ color: '#64748b', margin: '0.25rem 0 0 0', fontSize: '0.875rem' }}>
            {activeBranchId === 'global' ? 'Showing global analytics across all branches.' : `Showing analytics for specific branch context.`}
          </p>
        </div>
      </div>

      {/* Responsive Styles for 2 cards per row on mobile & tablet */}
      <style>{`
        .analytics-stats-grid {
          display: grid;
          grid-template-columns: repeat(4, 1fr);
          gap: 1.25rem;
          margin-bottom: 1.5rem;
        }
        @media (max-width: 1024px) {
          .analytics-stats-grid {
            grid-template-columns: repeat(2, 1fr) !important;
            gap: 0.75rem !important;
          }
          .analytics-kpi-card {
            padding: 0.85rem !important;
            gap: 0.65rem !important;
            border-radius: 10px !important;
          }
          .analytics-kpi-card h3 {
            font-size: 1.15rem !important;
          }
          .analytics-kpi-card p {
            font-size: 0.75rem !important;
          }
          .analytics-kpi-icon {
            padding: 0.55rem !important;
          }
          .analytics-kpi-icon svg {
            width: 18px !important;
            height: 18px !important;
          }
        }
      `}</style>

      {isLoading ? <div>Loading Analytics...</div> : (
        <>
          <div className="analytics-stats-grid">
            <div className="analytics-kpi-card" style={{ backgroundColor: 'white', padding: '1.25rem', borderRadius: '12px', border: '1px solid #e2e8f0', display: 'flex', alignItems: 'center', gap: '1rem', boxShadow: '0 1px 3px rgba(0,0,0,0.05)' }}>
              <div className="analytics-kpi-icon" style={{ padding: '0.85rem', backgroundColor: '#FFF7ED', color: '#E88219', borderRadius: '12px', display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
                <Icons.TrendingUp size={24} />
              </div>
              <div style={{ minWidth: 0, overflow: 'hidden' }}>
                <p style={{ margin: 0, color: '#64748b', fontSize: '0.85rem', fontWeight: 600 }}>Total Revenue</p>
                <h3 style={{ margin: '0.25rem 0 0 0', color: '#0f172a', fontSize: '1.35rem', fontWeight: 800 }}>₹{totalRevenue.toFixed(2)}</h3>
              </div>
            </div>
            <div className="analytics-kpi-card" style={{ backgroundColor: 'white', padding: '1.25rem', borderRadius: '12px', border: '1px solid #e2e8f0', display: 'flex', alignItems: 'center', gap: '1rem', boxShadow: '0 1px 3px rgba(0,0,0,0.05)' }}>
              <div className="analytics-kpi-icon" style={{ padding: '0.85rem', backgroundColor: '#d1fae5', color: '#10b981', borderRadius: '12px', display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
                <Icons.ShoppingBag size={24} />
              </div>
              <div style={{ minWidth: 0, overflow: 'hidden' }}>
                <p style={{ margin: 0, color: '#64748b', fontSize: '0.85rem', fontWeight: 600 }}>Completed Orders</p>
                <h3 style={{ margin: '0.25rem 0 0 0', color: '#0f172a', fontSize: '1.35rem', fontWeight: 800 }}>{eligibleOrders.length}</h3>
              </div>
            </div>
            <div className="analytics-kpi-card" style={{ backgroundColor: 'white', padding: '1.25rem', borderRadius: '12px', border: '1px solid #e2e8f0', display: 'flex', alignItems: 'center', gap: '1rem', boxShadow: '0 1px 3px rgba(0,0,0,0.05)' }}>
              <div className="analytics-kpi-icon" style={{ padding: '0.85rem', backgroundColor: '#f3e8ff', color: '#a855f7', borderRadius: '12px', display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
                <Icons.Utensils size={24} />
              </div>
              <div style={{ minWidth: 0, overflow: 'hidden' }}>
                <p style={{ margin: 0, color: '#64748b', fontSize: '0.85rem', fontWeight: 600 }}>Items Sold</p>
                <h3 style={{ margin: '0.25rem 0 0 0', color: '#0f172a', fontSize: '1.35rem', fontWeight: 800 }}>{Object.values(dishSales).reduce((sum, s) => sum + s.qty, 0)}</h3>
              </div>
            </div>
            <div className="analytics-kpi-card" style={{ backgroundColor: 'white', padding: '1.25rem', borderRadius: '12px', border: '1px solid #e2e8f0', display: 'flex', alignItems: 'center', gap: '1rem', boxShadow: '0 1px 3px rgba(0,0,0,0.05)' }}>
              <div className="analytics-kpi-icon" style={{ padding: '0.85rem', backgroundColor: '#fef3c7', color: '#d97706', borderRadius: '12px', display: 'flex', alignItems: 'center', justifyContent: 'center' }}>
                <Icons.Clock size={24} />
              </div>
              <div style={{ minWidth: 0, overflow: 'hidden' }}>
                <p style={{ margin: 0, color: '#64748b', fontSize: '0.85rem', fontWeight: 600 }}>Busiest Time</p>
                <h3 style={{ margin: '0.25rem 0 0 0', color: '#0f172a', fontSize: '1.35rem', fontWeight: 800 }}>{timeChartData.sort((a,b) => b.value - a.value)[0]?.name || 'N/A'}</h3>
              </div>
            </div>
          </div>

          <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(min(100%, 360px), 1fr))', gap: '1.5rem', marginBottom: '1.5rem' }}>
            <div style={{ backgroundColor: 'white', padding: '1.25rem', borderRadius: '8px', border: '1px solid #e2e8f0', minWidth: 0 }}>
              <h3 style={{ marginTop: 0, marginBottom: '1.25rem', color: '#334155', fontSize: '1.1rem' }}>7-Day Revenue Trend</h3>
              <div style={{ width: '100%', height: 300 }}>
                <ResponsiveContainer width="100%" height="100%">
                  <LineChart data={trendChartData}>
                    <CartesianGrid strokeDasharray="3 3" vertical={false} />
                    <XAxis dataKey="date" axisLine={false} tickLine={false} tick={{fill: '#64748b', fontSize: 12}} dy={10} />
                    <YAxis axisLine={false} tickLine={false} tick={{fill: '#64748b', fontSize: 12}} tickFormatter={(value: any) => `₹${value}`} dx={-10} />
                    <Tooltip formatter={(value: any) => [`₹${value.toFixed(2)}`, 'Revenue']} contentStyle={{ borderRadius: '8px', border: 'none', boxShadow: '0 4px 6px -1px rgba(0,0,0,0.1)' }} />
                    <Line type="monotone" dataKey="revenue" stroke="#E88219" strokeWidth={3} dot={{ r: 4, fill: '#E88219', strokeWidth: 2, stroke: '#fff' }} activeDot={{ r: 6 }} />
                  </LineChart>
                </ResponsiveContainer>
              </div>
            </div>

            <div style={{ backgroundColor: 'white', padding: '1.25rem', borderRadius: '8px', border: '1px solid #e2e8f0', minWidth: 0 }}>
              <h3 style={{ marginTop: 0, marginBottom: '1.25rem', color: '#334155', fontSize: '1.1rem' }}>Sales by Time Period</h3>
              <div style={{ width: '100%', height: 300 }}>
                <ResponsiveContainer width="100%" height="100%">
                  <PieChart>
                    <Pie data={timeChartData} cx="50%" cy="50%" innerRadius={55} outerRadius={95} paddingAngle={5} dataKey="value">
                      {timeChartData.map((_entry, index) => (
                        <Cell key={`cell-${index}`} fill={COLORS[index % COLORS.length]} />
                      ))}
                    </Pie>
                    <Tooltip formatter={(value: any) => [`₹${value.toFixed(2)}`, 'Revenue']} />
                    <Legend verticalAlign="bottom" height={36} iconType="circle" />
                  </PieChart>
                </ResponsiveContainer>
              </div>
            </div>
          </div>

          <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(min(100%, 340px), 1fr))', gap: '1.5rem' }}>
            {activeBranchId === 'global' && (
              <div style={{ backgroundColor: 'white', padding: '1.25rem', borderRadius: '8px', border: '1px solid #e2e8f0', minWidth: 0 }}>
                <h3 style={{ marginTop: 0, marginBottom: '1.25rem', color: '#334155', fontSize: '1.1rem' }}>Branch Comparison (Revenue)</h3>
                <div style={{ width: '100%', height: 300 }}>
                  <ResponsiveContainer width="100%" height="100%">
                    <BarChart data={branchChartData} layout="vertical" margin={{ top: 5, right: 30, left: 20, bottom: 5 }}>
                      <CartesianGrid strokeDasharray="3 3" horizontal={true} vertical={false} />
                      <XAxis type="number" axisLine={false} tickLine={false} tickFormatter={(value: any) => `₹${value}`} />
                      <YAxis dataKey="name" type="category" axisLine={false} tickLine={false} width={100} />
                      <Tooltip formatter={(value: any) => [`₹${value.toFixed(2)}`, 'Revenue']} cursor={{fill: '#f1f5f9'}} />
                      <Bar dataKey="revenue" fill="#10b981" radius={[0, 4, 4, 0]} />
                    </BarChart>
                  </ResponsiveContainer>
                </div>
              </div>
            )}

            <div style={{ backgroundColor: 'white', padding: '1.25rem', borderRadius: '8px', border: '1px solid #e2e8f0', minWidth: 0 }}>
              <h3 style={{ marginTop: 0, marginBottom: '1.25rem', color: '#334155', fontSize: '1.1rem' }}>Top Selling Items (Quantity)</h3>
              <div style={{ width: '100%', height: 300 }}>
                <ResponsiveContainer width="100%" height="100%">
                  <BarChart data={topDishes}>
                    <CartesianGrid strokeDasharray="3 3" vertical={false} />
                    <XAxis dataKey="name" axisLine={false} tickLine={false} />
                    <YAxis axisLine={false} tickLine={false} />
                    <Tooltip formatter={(value: any) => [`${value} units`, 'Quantity Sold']} cursor={{fill: '#f1f5f9'}} />
                    <Bar dataKey="value" fill="#8b5cf6" radius={[4, 4, 0, 0]} />
                  </BarChart>
                </ResponsiveContainer>
              </div>
            </div>

            <div style={{ backgroundColor: 'white', padding: '1.25rem', borderRadius: '8px', border: '1px solid #e2e8f0', minWidth: 0 }}>
              <h3 style={{ marginTop: 0, marginBottom: '1.25rem', color: '#334155', fontSize: '1.1rem' }}>Top Revenue Generators</h3>
              <div style={{ width: '100%', height: 300 }}>
                <ResponsiveContainer width="100%" height="100%">
                  <BarChart data={topDishesRev}>
                    <CartesianGrid strokeDasharray="3 3" vertical={false} />
                    <XAxis dataKey="name" axisLine={false} tickLine={false} />
                    <YAxis axisLine={false} tickLine={false} tickFormatter={(value: any) => `₹${value}`} />
                    <Tooltip formatter={(value: any) => [`₹${value.toFixed(2)}`, 'Revenue']} cursor={{fill: '#f1f5f9'}} />
                    <Bar dataKey="revenue" fill="#f59e0b" radius={[4, 4, 0, 0]} />
                  </BarChart>
                </ResponsiveContainer>
              </div>
            </div>
          </div>
        </>
      )}
    </div>
  );
}
