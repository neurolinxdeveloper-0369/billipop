import React, { useEffect, useRef, useState } from 'react';
import * as Icons from 'lucide-react';
import { apiFetch, fetchInventoryPermissions, makeIdempotencyKey } from '../../api';

interface WasteEntry {
  id: number;
  materialName: string;
  unit: string;
  locationName: string;
  quantity: number;
  reason: string;
  entryClassification?: string;
  reviewStatus?: string;
  costImpact: number;
  notes?: string;
  recordedBy?: string;
  recordedAt: string;
}

interface ProductionVariance {
  id: number;
  batchNumber: string;
  dishName: string;
  materialName: string;
  unit: string;
  locationName: string;
  expectedQty: number;
  actualQty: number;
  varianceQty: number;
  variancePercent: number;
  varianceCost: number;
  acceptableLimitPercent: number;
  classification: string;
  wasteReason?: string;
  reviewStatus: string;
  notes?: string;
  submittedBy?: string;
  reviewedBy?: string;
  reviewNotes?: string;
  createdAt: string;
}

interface Material { id: number; name: string; consumptionUnit: string; }
interface StorageLocation { id: number; name: string; }

const WASTE_REASONS = [
  { code: 'SPILLAGE', label: 'Spillage' },
  { code: 'OVER_PREPARATION', label: 'Over-preparation' },
  { code: 'SPOILAGE', label: 'Spoilage' },
  { code: 'COOKING_LOSS', label: 'Cooking loss' },
  { code: 'MEASUREMENT_ERROR', label: 'Measurement error' },
  { code: 'OTHER', label: 'Other' },
];

const S = {
  page: { fontFamily: 'Inter, sans-serif', color: '#1e293b' } as React.CSSProperties,
  card: { backgroundColor: 'white', borderRadius: '12px', border: '1px solid #e2e8f0', boxShadow: '0 1px 3px rgba(0,0,0,0.05)' } as React.CSSProperties,
  input: { width: '100%', padding: '0.55rem 0.75rem', border: '1px solid #cbd5e1', borderRadius: '8px', fontSize: '0.875rem', backgroundColor: 'white', color: '#1e293b', boxSizing: 'border-box' } as React.CSSProperties,
  label: { display: 'block', fontSize: '0.74rem', fontWeight: 600, color: '#475569', marginBottom: '0.28rem' } as React.CSSProperties,
  btn: (bg: string, color = 'white', border = 'none'): React.CSSProperties => ({
    display: 'inline-flex', alignItems: 'center', gap: '0.45rem', backgroundColor: bg, color,
    padding: '0.58rem 0.95rem', borderRadius: '8px', border, fontSize: '0.84rem', fontWeight: 600, cursor: 'pointer',
  }),
  smallBtn: (bg: string, color = '#334155', border = '1px solid #cbd5e1'): React.CSSProperties => ({
    display: 'inline-flex', alignItems: 'center', gap: '0.3rem', backgroundColor: bg, color,
    padding: '0.32rem 0.62rem', borderRadius: '6px', border, fontSize: '0.75rem', fontWeight: 600, cursor: 'pointer',
  }),
  th: { padding: '0.75rem 1rem', fontSize: '0.72rem', fontWeight: 700, color: '#64748b', textTransform: 'uppercase', backgroundColor: '#f8fafc', borderBottom: '1px solid #e2e8f0', textAlign: 'left' } as React.CSSProperties,
  td: { padding: '0.8rem 1rem', fontSize: '0.875rem', borderBottom: '1px solid #f1f5f9', color: '#334155' } as React.CSSProperties,
  modalOverlay: { position: 'fixed', inset: 0, zIndex: 1000, backgroundColor: 'rgba(15,23,42,0.45)', display: 'flex', alignItems: 'center', justifyContent: 'center', padding: '1rem' } as React.CSSProperties,
};

export default function WasteManagement() {
  const [entries, setEntries] = useState<WasteEntry[]>([]);
  const [variances, setVariances] = useState<ProductionVariance[]>([]);
  const [materials, setMaterials] = useState<Material[]>([]);
  const [locations, setLocations] = useState<StorageLocation[]>([]);
  const [perms, setPerms] = useState<string[]>([]);

  const [activeTab, setActiveTab] = useState<'VARIANCE_REVIEW' | 'WASTE_LOG'>('VARIANCE_REVIEW');
  const [reasonFilter, setReasonFilter] = useState('ALL');
  const [varianceFilter, setVarianceFilter] = useState('ALL');
  const [fromDate, setFromDate] = useState('');
  const [toDate, setToDate] = useState('');

  const [showModal, setShowModal] = useState(false);
  const [form, setForm] = useState({ materialId: '', locationId: '', quantity: '', reason: 'SPOILAGE', notes: '' });
  const [reviewItem, setReviewItem] = useState<ProductionVariance | null>(null);
  const [reviewForm, setReviewForm] = useState({ decision: 'APPROVED_AS_WASTE', wasteReason: 'COOKING_LOSS', reviewNotes: '' });
  const [toast, setToast] = useState<{ msg: string; type: 'success' | 'error' } | null>(null);

  const canRecordWaste = perms.length === 0 || perms.includes('RECORD_WASTE');
  const canReviewVariance = perms.length === 0 || perms.includes('REVIEW_VARIANCE');

  const notify = (msg: string, type: 'success' | 'error' = 'success') => {
    setToast({ msg, type });
    setTimeout(() => setToast(null), 3500);
  };

  const loadData = async () => {
    const [wRes, vRes, mRes, lRes, permInfo] = await Promise.all([
      apiFetch('/api/inventory/waste'),
      apiFetch('/api/inventory/variances'),
      apiFetch('/api/inventory/materials?activeOnly=true'),
      apiFetch('/api/inventory/storage/locations'),
      fetchInventoryPermissions(),
    ]);
    setEntries(wRes.ok ? await wRes.json() : []);
    setVariances(vRes.ok ? await vRes.json() : []);
    setMaterials(mRes.ok ? await mRes.json() : []);
    setLocations(lRes.ok ? await lRes.json() : []);
    setPerms(permInfo.permissions || []);
  };

  useEffect(() => {
    loadData();
    const onBranchChange = () => loadData();
    window.addEventListener('branch_changed', onBranchChange);
    return () => window.removeEventListener('branch_changed', onBranchChange);
  }, []);

  const submission = useRef<{ signature: string; key: string } | null>(null);
  const submitting = useRef(false);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (submitting.current) return;
    const payload = {
        materialId: Number(form.materialId),
        locationId: Number(form.locationId),
        quantity: Number(form.quantity),
        reason: form.reason,
        notes: form.notes,
      };
    const signature = JSON.stringify([localStorage.getItem('activeBranchId'), payload]);
    if (submission.current?.signature !== signature) {
      submission.current = { signature, key: makeIdempotencyKey('waste') };
    }
    submitting.current = true;
    try {
      const res = await apiFetch('/api/inventory/waste', {
        method: 'POST', headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ ...payload, idempotencyKey: submission.current.key }),
      });
      if (res.ok) {
        submission.current = null;
        notify('Waste logged & stock deducted');
        setShowModal(false);
        setForm({ materialId: '', locationId: '', quantity: '', reason: 'SPOILAGE', notes: '' });
        void loadData();
      } else {
        const err = await res.json().catch(() => ({}));
        notify(err.message || 'Failed to record waste', 'error');
      }
    } catch {
      notify('Could not confirm the save. Retry the same entry to check it safely.', 'error');
    } finally {
      submitting.current = false;
    }
  };

  const handleReviewSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!reviewItem) return;
    const res = await apiFetch(`/api/inventory/variances/${reviewItem.id}/review`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(reviewForm),
    });
    if (res.ok) {
      notify('Variance classified & reviewed');
      setReviewItem(null);
      loadData();
    } else {
      const err = await res.json().catch(() => ({}));
      notify(err.message || 'Review failed', 'error');
    }
  };

  const filteredEntries = entries.filter(e => {
    if (reasonFilter !== 'ALL' && e.reason !== reasonFilter) return false;
    const d = (e.recordedAt || '').slice(0, 10);
    if (fromDate && d < fromDate) return false;
    if (toDate && d > toDate) return false;
    return true;
  });

  const filteredVariances = variances.filter(v => {
    if (varianceFilter !== 'ALL' && v.reviewStatus !== varianceFilter) return false;
    const d = (v.createdAt || '').slice(0, 10);
    if (fromDate && d < fromDate) return false;
    if (toDate && d > toDate) return false;
    return true;
  });

  const pendingReviewCount = variances.filter(v => v.reviewStatus === 'PENDING_REVIEW').length;
  const confirmedWasteCost = filteredEntries.reduce((s, e) => s + Number(e.costImpact || 0), 0);
  const unexplainedVarianceCost = variances
    .filter(v => v.classification === 'UNEXPLAINED_VARIANCE')
    .reduce((s, v) => s + Math.abs(Number(v.varianceCost || 0)), 0);

  return (
    <div style={S.page}>
      {toast && (
        <div style={{ position: 'fixed', top: '1.25rem', right: '1.25rem', zIndex: 1100, padding: '0.75rem 1.15rem', borderRadius: '8px', color: 'white', fontWeight: 600, fontSize: '0.875rem', backgroundColor: toast.type === 'error' ? '#dc2626' : '#059669' }}>
          {toast.msg}
        </div>
      )}

      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: '1rem', marginBottom: '1.25rem' }}>
        <div>
          <div style={{ display: 'flex', alignItems: 'center', gap: '0.65rem', flexWrap: 'wrap' }}>
            <h1 style={{ fontSize: '1.5rem', fontWeight: 700, color: '#0f172a', margin: 0 }}>Waste & Variance Intelligence</h1>
            <span style={{ padding: '0.2rem 0.6rem', fontSize: '0.75rem', fontWeight: 600, borderRadius: '6px', backgroundColor: '#ffe4e6', color: '#dc2626' }}>
              Auto Variance Detection
            </span>
          </div>
          <p style={{ color: '#64748b', margin: '0.35rem 0 0 0', fontSize: '0.875rem' }}>
            Compare expected recipe usage vs actual consumption, review unusual variances, and track confirmed waste
          </p>
        </div>
        <div style={{ display: 'flex', gap: '0.55rem', alignItems: 'center', flexWrap: 'wrap' }}>
          <input type="date" value={fromDate} onChange={e => setFromDate(e.target.value)} style={{ ...S.input, width: 'auto' }} />
          <input type="date" value={toDate} onChange={e => setToDate(e.target.value)} style={{ ...S.input, width: 'auto' }} />
          {canRecordWaste && (
            <button onClick={() => setShowModal(true)} style={S.btn('#dc2626')}>
              <Icons.Plus size={16} /> Log Direct Waste
            </button>
          )}
        </div>
      </div>

      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(220px, 1fr))', gap: '1rem', marginBottom: '1.25rem' }}>
        <div style={{ ...S.card, padding: '1rem 1.25rem' }}>
          <div style={{ fontSize: '0.75rem', fontWeight: 700, color: '#64748b', textTransform: 'uppercase' }}>Confirmed Waste Loss</div>
          <div style={{ fontSize: '1.6rem', fontWeight: 700, color: '#dc2626', marginTop: '0.3rem' }}>₹{confirmedWasteCost.toFixed(2)}</div>
          <div style={{ fontSize: '0.75rem', color: '#94a3b8', marginTop: '0.2rem' }}>{filteredEntries.length} confirmed waste incidents</div>
        </div>
        <div style={{ ...S.card, padding: '1rem 1.25rem' }}>
          <div style={{ fontSize: '0.75rem', fontWeight: 700, color: '#64748b', textTransform: 'uppercase' }}>Unexplained Variance Value</div>
          <div style={{ fontSize: '1.6rem', fontWeight: 700, color: '#f97316', marginTop: '0.3rem' }}>₹{unexplainedVarianceCost.toFixed(2)}</div>
          <div style={{ fontSize: '0.75rem', color: '#94a3b8', marginTop: '0.2rem' }}>Tracked separately from confirmed waste</div>
        </div>
        <div onClick={() => { setActiveTab('VARIANCE_REVIEW'); setVarianceFilter('PENDING_REVIEW'); }} style={{ ...S.card, padding: '1rem 1.25rem', cursor: 'pointer', borderColor: pendingReviewCount > 0 ? '#fde68a' : '#e2e8f0' }}>
          <div style={{ fontSize: '0.75rem', fontWeight: 700, color: '#64748b', textTransform: 'uppercase' }}>Pending Manager Review</div>
          <div style={{ fontSize: '1.6rem', fontWeight: 700, color: pendingReviewCount > 0 ? '#d97706' : '#059669', marginTop: '0.3rem' }}>{pendingReviewCount}</div>
          <div style={{ fontSize: '0.75rem', color: '#94a3b8', marginTop: '0.2rem' }}>Variances exceeding configured limit</div>
        </div>
      </div>

      <div style={{ borderBottom: '1px solid #e2e8f0', display: 'flex', gap: '1.5rem', flexWrap: 'wrap', marginBottom: '1.15rem' }}>
        <button onClick={() => setActiveTab('VARIANCE_REVIEW')} style={{ padding: '0.6rem 0.15rem', background: 'none', border: 'none', borderBottom: activeTab === 'VARIANCE_REVIEW' ? '2px solid #dc2626' : '2px solid transparent', color: activeTab === 'VARIANCE_REVIEW' ? '#dc2626' : '#64748b', fontWeight: activeTab === 'VARIANCE_REVIEW' ? 700 : 500, cursor: 'pointer' }}>
          Usage Variance & Review Queue ({variances.length})
        </button>
        <button onClick={() => setActiveTab('WASTE_LOG')} style={{ padding: '0.6rem 0.15rem', background: 'none', border: 'none', borderBottom: activeTab === 'WASTE_LOG' ? '2px solid #dc2626' : '2px solid transparent', color: activeTab === 'WASTE_LOG' ? '#dc2626' : '#64748b', fontWeight: activeTab === 'WASTE_LOG' ? 700 : 500, cursor: 'pointer' }}>
          Confirmed Waste Log ({entries.length})
        </button>
      </div>

      {activeTab === 'VARIANCE_REVIEW' && (
        <div style={{ ...S.card, overflow: 'hidden' }}>
          <div style={{ padding: '0.85rem 1rem', borderBottom: '1px solid #e2e8f0', display: 'flex', gap: '0.5rem', flexWrap: 'wrap', alignItems: 'center' }}>
            {['ALL', 'PENDING_REVIEW', 'AUTO_RECORDED', 'APPROVED_AS_WASTE', 'APPROVED_NORMAL', 'UNEXPLAINED_VARIANCE'].map(st => (
              <button key={st} onClick={() => setVarianceFilter(st)} style={{
                padding: '0.35rem 0.7rem', borderRadius: '8px', fontSize: '0.76rem', fontWeight: 600, cursor: 'pointer',
                backgroundColor: varianceFilter === st ? '#ffe4e6' : 'white', color: varianceFilter === st ? '#be123c' : '#475569',
                border: varianceFilter === st ? '1px solid #fecdd3' : '1px solid #e2e8f0',
              }}>
                {st.replace(/_/g, ' ')}
              </button>
            ))}
          </div>
          <div style={{ overflowX: 'auto' }}>
            <table style={{ width: '100%', borderCollapse: 'collapse' }}>
              <thead>
                <tr>
                  <th style={S.th}>Batch / Dish</th><th style={S.th}>Material</th>
                  <th style={{ ...S.th, textAlign: 'right' }}>Expected</th><th style={{ ...S.th, textAlign: 'right' }}>Actual</th>
                  <th style={{ ...S.th, textAlign: 'right' }}>Variance (%)</th><th style={{ ...S.th, textAlign: 'right' }}>Value Impact</th>
                  <th style={S.th}>Classification / Review</th><th style={{ ...S.th, textAlign: 'right' }}>Action</th>
                </tr>
              </thead>
              <tbody>
                {filteredVariances.length === 0 ? (
                  <tr><td colSpan={8} style={{ ...S.td, textAlign: 'center', color: '#94a3b8', padding: '2rem' }}>No production variances detected.</td></tr>
                ) : filteredVariances.map(v => (
                  <tr key={v.id}>
                    <td style={S.td}>
                      <div style={{ fontWeight: 600 }}>{v.batchNumber}</div>
                      <div style={{ fontSize: '0.74rem', color: '#64748b' }}>{v.dishName}</div>
                    </td>
                    <td style={{ ...S.td, fontWeight: 600 }}>{v.materialName}</td>
                    <td style={{ ...S.td, textAlign: 'right' }}>{v.expectedQty} {v.unit}</td>
                    <td style={{ ...S.td, textAlign: 'right', fontWeight: 600 }}>{v.actualQty} {v.unit}</td>
                    <td style={{ ...S.td, textAlign: 'right', fontWeight: 700, color: Number(v.varianceQty) > 0 ? '#dc2626' : '#059669' }}>
                      {Number(v.varianceQty) > 0 ? `+${v.varianceQty}` : v.varianceQty} ({v.variancePercent}%)
                      <div style={{ fontSize: '0.7rem', color: '#94a3b8' }}>Limit: ±{v.acceptableLimitPercent}%</div>
                    </td>
                    <td style={{ ...S.td, textAlign: 'right', fontWeight: 700 }}>₹{Number(v.varianceCost).toFixed(2)}</td>
                    <td style={S.td}>
                      <div style={{ fontWeight: 700, fontSize: '0.75rem' }}>{v.classification}</div>
                      <span style={{ fontSize: '0.72rem', color: v.reviewStatus === 'PENDING_REVIEW' ? '#b45309' : '#059669', fontWeight: 600 }}>
                        {v.reviewStatus}{v.wasteReason ? ` • ${v.wasteReason}` : ''}
                      </span>
                    </td>
                    <td style={{ ...S.td, textAlign: 'right' }}>
                      {canReviewVariance && (
                        <button onClick={() => {
                          setReviewItem(v);
                          setReviewForm({ decision: 'APPROVED_AS_WASTE', wasteReason: v.wasteReason || 'COOKING_LOSS', reviewNotes: '' });
                        }} style={S.smallBtn('#eff6ff', '#0284c7', '1px solid #bae6fd')}>
                          {v.reviewStatus === 'PENDING_REVIEW' ? 'Review' : 'Reclassify'}
                        </button>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {activeTab === 'WASTE_LOG' && (
        <div style={{ ...S.card, overflow: 'hidden' }}>
          <div style={{ padding: '0.9rem 1rem', borderBottom: '1px solid #e2e8f0', display: 'flex', gap: '0.5rem', flexWrap: 'wrap', alignItems: 'center' }}>
            <span style={{ fontSize: '0.8rem', fontWeight: 600, color: '#475569', marginRight: '0.25rem' }}>Reason:</span>
            {['ALL', ...WASTE_REASONS.map(r => r.code)].map(r => (
              <button key={r} onClick={() => setReasonFilter(r)} style={{
                padding: '0.4rem 0.75rem', borderRadius: '8px', fontSize: '0.78rem', fontWeight: 600, cursor: 'pointer',
                backgroundColor: reasonFilter === r ? '#e0f2fe' : 'white', color: reasonFilter === r ? '#0284c7' : '#475569',
                border: reasonFilter === r ? '1px solid #7dd3fc' : '1px solid #e2e8f0',
              }}>
                {r === 'ALL' ? `All (${entries.length})` : r.replace('_', ' ')}
              </button>
            ))}
          </div>

          <div style={{ overflowX: 'auto' }}>
            <table style={{ width: '100%', borderCollapse: 'collapse' }}>
              <thead>
                <tr>
                  <th style={S.th}>Date</th><th style={S.th}>Location</th><th style={S.th}>Raw Material</th>
                  <th style={{ ...S.th, textAlign: 'right' }}>Quantity Lost</th><th style={S.th}>Reason / Class</th>
                  <th style={S.th}>Logged By</th><th style={{ ...S.th, textAlign: 'right' }}>Cost Impact</th>
                </tr>
              </thead>
              <tbody>
                {filteredEntries.length === 0 ? (
                  <tr><td colSpan={7} style={{ ...S.td, textAlign: 'center', color: '#94a3b8', padding: '2rem' }}>No waste entries found matching filter.</td></tr>
                ) : filteredEntries.map(e => (
                  <tr key={e.id}>
                    <td style={S.td}>{(e.recordedAt || '').slice(0, 10)}</td>
                    <td style={S.td}>{e.locationName}</td>
                    <td style={{ ...S.td, fontWeight: 600, color: '#0f172a' }}>{e.materialName}</td>
                    <td style={{ ...S.td, textAlign: 'right' }}>{e.quantity} {e.unit}</td>
                    <td style={S.td}>
                      <span style={{ padding: '0.2rem 0.55rem', borderRadius: '999px', fontSize: '0.75rem', fontWeight: 600, backgroundColor: '#ffe4e6', color: '#be123c' }}>{e.reason}</span>
                      <div style={{ fontSize: '0.7rem', color: '#64748b', marginTop: '0.15rem' }}>{e.entryClassification || 'CONFIRMED_WASTE'}</div>
                    </td>
                    <td style={S.td}>{e.recordedBy || '-'}</td>
                    <td style={{ ...S.td, textAlign: 'right', fontWeight: 700, color: '#dc2626' }}>₹{Number(e.costImpact).toFixed(2)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}

      {showModal && (
        <div style={S.modalOverlay}>
          <form onSubmit={handleSubmit} style={{ ...S.card, maxWidth: '440px', width: '100%', padding: '1.5rem', display: 'flex', flexDirection: 'column', gap: '0.75rem' }}>
            <h2 style={{ margin: 0, fontSize: '1.1rem', fontWeight: 700 }}>Log Direct Waste / Spoilage</h2>
            <select required value={form.materialId} onChange={e => setForm({ ...form, materialId: e.target.value })} style={S.input}>
              <option value="">Select material *</option>
              {materials.map(m => <option key={m.id} value={m.id}>{m.name} ({m.consumptionUnit})</option>)}
            </select>
            <select required value={form.locationId} onChange={e => setForm({ ...form, locationId: e.target.value })} style={S.input}>
              <option value="">Select storage location *</option>
              {locations.map(l => <option key={l.id} value={l.id}>{l.name}</option>)}
            </select>
            <input required type="number" step="0.0001" min="0.0001" placeholder="Quantity *" value={form.quantity} onChange={e => setForm({ ...form, quantity: e.target.value })} style={S.input} />
            <select value={form.reason} onChange={e => setForm({ ...form, reason: e.target.value })} style={S.input}>
              {WASTE_REASONS.map(r => <option key={r.code} value={r.code}>{r.label}</option>)}
            </select>
            <input placeholder="Notes" value={form.notes} onChange={e => setForm({ ...form, notes: e.target.value })} style={S.input} />
            <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '0.6rem', marginTop: '0.5rem' }}>
              <button type="button" onClick={() => setShowModal(false)} style={S.btn('white', '#475569', '1px solid #cbd5e1')}>Cancel</button>
              <button type="submit" style={S.btn('#dc2626')}>Log Waste</button>
            </div>
          </form>
        </div>
      )}

      {reviewItem && (
        <div style={S.modalOverlay}>
          <form onSubmit={handleReviewSubmit} style={{ ...S.card, maxWidth: '460px', width: '100%', padding: '1.5rem', display: 'flex', flexDirection: 'column', gap: '0.75rem' }}>
            <h2 style={{ margin: 0, fontSize: '1.1rem', fontWeight: 700 }}>Manager Variance Review</h2>
            <div style={{ fontSize: '0.84rem', color: '#475569', backgroundColor: '#f8fafc', padding: '0.75rem', borderRadius: '8px' }}>
              <strong>{reviewItem.materialName}</strong> ({reviewItem.batchNumber})<br />
              Expected: {reviewItem.expectedQty} • Actual: {reviewItem.actualQty} {reviewItem.unit} ({reviewItem.variancePercent}%) • Value: ₹{Number(reviewItem.varianceCost).toFixed(2)}
            </div>
            <div>
              <label style={S.label}>Classification Decision *</label>
              <select value={reviewForm.decision} onChange={e => setReviewForm({ ...reviewForm, decision: e.target.value })} style={S.input}>
                <option value="APPROVED_AS_WASTE">Confirm as Waste (logs to Confirmed Waste)</option>
                <option value="APPROVED_NORMAL">Approve as Normal Variation</option>
                <option value="UNEXPLAINED_VARIANCE">Keep as Unexplained Variance</option>
              </select>
            </div>
            <div>
              <label style={S.label}>Waste Reason</label>
              <select value={reviewForm.wasteReason} onChange={e => setReviewForm({ ...reviewForm, wasteReason: e.target.value })} style={S.input}>
                {WASTE_REASONS.map(r => <option key={r.code} value={r.code}>{r.label}</option>)}
              </select>
            </div>
            <input placeholder="Manager review notes" value={reviewForm.reviewNotes} onChange={e => setReviewForm({ ...reviewForm, reviewNotes: e.target.value })} style={S.input} />
            <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '0.6rem' }}>
              <button type="button" onClick={() => setReviewItem(null)} style={S.btn('white', '#475569', '1px solid #cbd5e1')}>Cancel</button>
              <button type="submit" style={S.btn('#059669')}>Save Decision</button>
            </div>
          </form>
        </div>
      )}
    </div>
  );
}
