import React, { useEffect, useState } from 'react';
import * as Icons from 'lucide-react';
import { apiFetch } from '../../api';
import DishImage from './DishImage';
import { formatImageStatusMeta, validateUploadImageFile } from '../../utils/dishImage';

interface DishPhotoManagerModalProps {
  dishId: number;
  dishName: string;
  categoryName?: string;
  canManage: boolean;
  onClose: () => void;
  onUpdated: () => void;
  onNotify?: (msg: string, type?: 'success' | 'error') => void;
}

interface Candidate {
  title: string;
  imageUrl: string;
  previewUrl: string;
  source: string;
  attribution: string;
  matchScore: number;
  validationReasons: string[];
  dimensions?: string;
}

interface HistoryItem {
  id: number;
  dishName: string;
  imageUrl?: string;
  imageSource: string;
  verificationStatus: string;
  attribution?: string;
  changedBy?: string;
  changeReason?: string;
  createdAt: string;
  restorable: boolean;
}

export const DishPhotoManagerModal: React.FC<DishPhotoManagerModalProps> = ({
  dishId,
  dishName,
  categoryName,
  canManage,
  onClose,
  onUpdated,
  onNotify,
}) => {
  const [mapping, setMapping] = useState<any>(null);
  const [candidates, setCandidates] = useState<Candidate[]>([]);
  const [history, setHistory] = useState<HistoryItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [searching, setSearching] = useState(false);
  const [busy, setBusy] = useState(false);

  const [pendingFile, setPendingFile] = useState<File | null>(null);
  const [pendingPreviewUrl, setPendingPreviewUrl] = useState<string | null>(null);
  const [errorMsg, setErrorMsg] = useState('');

  const notify = (msg: string, type: 'success' | 'error' = 'success') => {
    if (onNotify) onNotify(msg, type);
  };

  const loadDetails = async () => {
    setLoading(true);
    try {
      const [mapRes, histRes] = await Promise.all([
        apiFetch(`/api/inventory/dish-images/${dishId}`),
        apiFetch(`/api/inventory/dish-images/${dishId}/history`),
      ]);
      if (mapRes.ok) setMapping(await mapRes.json());
      if (histRes.ok) setHistory(await histRes.json());
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadDetails();
    return () => {
      if (pendingPreviewUrl) URL.revokeObjectURL(pendingPreviewUrl);
    };
  }, [dishId]);

  const handleSelectUpload = (e: React.ChangeEvent<HTMLInputElement>) => {
    setErrorMsg('');
    const file = e.target.files?.[0];
    if (!file) return;
    const err = validateUploadImageFile(file);
    if (err) {
      setErrorMsg(err);
      return;
    }
    if (pendingPreviewUrl) URL.revokeObjectURL(pendingPreviewUrl);
    setPendingFile(file);
    setPendingPreviewUrl(URL.createObjectURL(file));
  };

  const handleConfirmUpload = async () => {
    if (!pendingFile) return;
    setBusy(true);
    setErrorMsg('');
    try {
      const fd = new FormData();
      fd.append('file', pendingFile);
      const res = await apiFetch(`/api/inventory/dish-images/${dishId}/upload`, {
        method: 'POST',
        body: fd,
      });
      const data = await res.json().catch(() => ({}));
      if (res.ok) {
        setPendingFile(null);
        if (pendingPreviewUrl) {
          URL.revokeObjectURL(pendingPreviewUrl);
          setPendingPreviewUrl(null);
        }
        setMapping(data);
        notify(`Uploaded verified photo for ${dishName}`);
        await loadDetails();
        onUpdated();
      } else {
        setErrorMsg(data.message || 'Upload failed.');
      }
    } finally {
      setBusy(false);
    }
  };

  const handleSearchSuggestions = async () => {
    setSearching(true);
    setErrorMsg('');
    try {
      const q = new URLSearchParams({ dishId: String(dishId), dishName });
      if (categoryName) q.set('category', categoryName);
      const res = await apiFetch(`/api/inventory/dish-images/suggest?${q.toString()}`);
      const data = await res.json().catch(() => ({}));
      if (res.ok) {
        setCandidates(data.candidates || []);
        if (!data.candidates || data.candidates.length === 0) {
          setErrorMsg('No accurate external match found. Please upload the actual dish photograph.');
        }
      } else {
        setErrorMsg(data.message || 'Could not fetch suggestions.');
      }
    } finally {
      setSearching(false);
    }
  };

  const handleConfirmCandidate = async (cand: Candidate) => {
    setBusy(true);
    setErrorMsg('');
    try {
      const res = await apiFetch(`/api/inventory/dish-images/${dishId}/assign`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          confirmed: true,
          imageUrl: cand.imageUrl,
          title: cand.title,
          attribution: cand.attribution,
          source: cand.source,
        }),
      });
      const data = await res.json().catch(() => ({}));
      if (res.ok) {
        setMapping(data);
        setCandidates([]);
        notify(`Verified photo assigned to ${dishName}`);
        await loadDetails();
        onUpdated();
      } else {
        setErrorMsg(data.message || 'Could not assign selected photo.');
      }
    } finally {
      setBusy(false);
    }
  };

  const handleRemoveImage = async () => {
    setBusy(true);
    setErrorMsg('');
    try {
      const res = await apiFetch(`/api/inventory/dish-images/${dishId}`, { method: 'DELETE' });
      const data = await res.json().catch(() => ({}));
      if (res.ok) {
        setMapping(data);
        notify(`Removed photo for ${dishName} (previous photo saved in history)`);
        await loadDetails();
        onUpdated();
      } else {
        setErrorMsg(data.message || 'Could not remove photo.');
      }
    } finally {
      setBusy(false);
    }
  };

  const handleRestore = async (historyId: number) => {
    setBusy(true);
    setErrorMsg('');
    try {
      const res = await apiFetch(`/api/inventory/dish-images/${dishId}/restore/${historyId}`, { method: 'POST' });
      const data = await res.json().catch(() => ({}));
      if (res.ok) {
        setMapping(data);
        notify(`Restored previous photo for ${dishName}`);
        await loadDetails();
        onUpdated();
      } else {
        setErrorMsg(data.message || 'Could not restore photo.');
      }
    } finally {
      setBusy(false);
    }
  };

  const statusMeta = formatImageStatusMeta(mapping?.verificationStatus, mapping?.imageSource);

  return (
    <div style={{ position: 'fixed', inset: 0, zIndex: 2200, backgroundColor: 'rgba(15, 23, 42, 0.6)', display: 'flex', alignItems: 'center', justifyContent: 'center', padding: '1rem' }} onClick={onClose}>
      <div onClick={(e) => e.stopPropagation()} style={{ backgroundColor: 'white', borderRadius: '14px', maxWidth: '820px', width: '100%', maxHeight: '90vh', overflowY: 'auto', padding: '1.35rem', display: 'flex', flexDirection: 'column', gap: '1rem', fontFamily: 'Inter, sans-serif' }}>
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', borderBottom: '1px solid #e2e8f0', paddingBottom: '0.75rem' }}>
          <div>
            <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem', flexWrap: 'wrap' }}>
              <h2 style={{ margin: 0, fontSize: '1.1rem', fontWeight: 800, color: '#0f172a' }}>Dish Photo Management: {dishName}</h2>
              {mapping && (
                <span style={{ padding: '0.15rem 0.55rem', borderRadius: '999px', fontSize: '0.7rem', fontWeight: 700, backgroundColor: statusMeta.bg, color: statusMeta.color, border: `1px solid ${statusMeta.border}` }}>
                  {statusMeta.label}
                </span>
              )}
            </div>
            <div style={{ fontSize: '0.78rem', color: '#64748b', marginTop: '0.2rem' }}>
              {categoryName || mapping?.categoryName || 'Menu Item'} • ID #{dishId}
              {mapping?.attribution ? ` • ${mapping.attribution}` : ''}
            </div>
          </div>
          <button type="button" onClick={onClose} style={{ background: 'none', border: '1px solid #e2e8f0', borderRadius: '8px', padding: '0.35rem', cursor: 'pointer' }}>
            <Icons.X size={16} />
          </button>
        </div>

        {errorMsg && (
          <div style={{ padding: '0.65rem 0.85rem', borderRadius: '8px', backgroundColor: '#fef2f2', border: '1px solid #fecaca', color: '#b91c1c', fontSize: '0.82rem', fontWeight: 600 }}>
            {errorMsg}
          </div>
        )}

        {loading ? (
          <div style={{ padding: '2rem', textAlign: 'center', color: '#64748b' }}>Loading photo verification metadata...</div>
        ) : (
          <>
            <div style={{ display: 'grid', gridTemplateColumns: 'minmax(180px, 220px) 1fr', gap: '1rem', alignItems: 'start' }}>
              <div>
                <DishImage dish={mapping} alt={dishName} size="md" />
                {mapping?.hasDuplicateWarning && (
                  <div style={{ marginTop: '0.45rem', fontSize: '0.72rem', color: '#b45309', backgroundColor: '#fffbeb', border: '1px solid #fde68a', padding: '0.35rem 0.5rem', borderRadius: '6px' }}>
                    Duplicate checksum with: {(mapping.duplicateDishNames || []).join(', ')}
                  </div>
                )}
              </div>

              <div style={{ display: 'flex', flexDirection: 'column', gap: '0.75rem' }}>
                <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(150px, 1fr))', gap: '0.5rem', backgroundColor: '#f8fafc', padding: '0.75rem', borderRadius: '10px', border: '1px solid #e2e8f0', fontSize: '0.78rem' }}>
                  <div><div style={{ color: '#64748b', fontSize: '0.7rem', fontWeight: 600 }}>Source</div><b>{mapping?.imageSource || 'NONE'}</b></div>
                  <div><div style={{ color: '#64748b', fontSize: '0.7rem', fontWeight: 600 }}>Verification</div><b>{mapping?.verificationStatus || 'MISSING'}</b></div>
                  <div><div style={{ color: '#64748b', fontSize: '0.7rem', fontWeight: 600 }}>Version</div><b>v{mapping?.imageVersion || 1}</b></div>
                </div>

                {canManage ? (
                  <div style={{ display: 'flex', gap: '0.5rem', flexWrap: 'wrap' }}>
                    <label style={{ display: 'inline-flex', alignItems: 'center', gap: '0.4rem', padding: '0.55rem 0.9rem', borderRadius: '8px', backgroundColor: '#0284c7', color: 'white', fontWeight: 600, fontSize: '0.82rem', cursor: 'pointer' }}>
                      <Icons.Upload size={15} /> Upload Dish Photo
                      <input type="file" accept="image/jpeg,image/png,image/webp" onChange={handleSelectUpload} style={{ display: 'none' }} />
                    </label>
                    <button type="button" disabled={searching || busy} onClick={handleSearchSuggestions} style={{ display: 'inline-flex', alignItems: 'center', gap: '0.4rem', padding: '0.55rem 0.9rem', borderRadius: '8px', backgroundColor: '#eff6ff', color: '#1d4ed8', border: '1px solid #bfdbfe', fontWeight: 600, fontSize: '0.82rem', cursor: 'pointer' }}>
                      <Icons.Search size={15} /> {searching ? 'Searching...' : 'Find Verified Photo'}
                    </button>
                    {mapping?.hasImage && (
                      <button type="button" disabled={busy} onClick={handleRemoveImage} style={{ display: 'inline-flex', alignItems: 'center', gap: '0.4rem', padding: '0.55rem 0.9rem', borderRadius: '8px', backgroundColor: '#fef2f2', color: '#dc2626', border: '1px solid #fecaca', fontWeight: 600, fontSize: '0.82rem', cursor: 'pointer' }}>
                        <Icons.Trash2 size={15} /> Remove Photo
                      </button>
                    )}
                  </div>
                ) : (
                  <div style={{ fontSize: '0.78rem', color: '#64748b' }}>Only Owner or Manager roles can upload or change dish images.</div>
                )}

                {pendingPreviewUrl && pendingFile && (
                  <div style={{ padding: '0.75rem', borderRadius: '10px', border: '1px solid #7dd3fc', backgroundColor: '#f0f9ff', display: 'flex', alignItems: 'center', gap: '0.85rem', flexWrap: 'wrap' }}>
                    <img src={pendingPreviewUrl} alt="Upload preview" style={{ width: '80px', height: '64px', borderRadius: '8px', objectFit: 'cover', border: '1px solid #bae6fd' }} />
                    <div style={{ flex: 1, minWidth: '160px' }}>
                      <div style={{ fontWeight: 700, fontSize: '0.82rem', color: '#0c4a6e' }}>Preview Before Saving: {pendingFile.name}</div>
                      <div style={{ fontSize: '0.74rem', color: '#0369a1' }}>{(pendingFile.size / 1024).toFixed(1)} KB • {pendingFile.type}</div>
                    </div>
                    <div style={{ display: 'flex', gap: '0.45rem' }}>
                      <button type="button" onClick={() => { URL.revokeObjectURL(pendingPreviewUrl); setPendingPreviewUrl(null); setPendingFile(null); }} style={{ padding: '0.45rem 0.75rem', borderRadius: '7px', border: '1px solid #cbd5e1', backgroundColor: 'white', color: '#475569', fontSize: '0.78rem', fontWeight: 600, cursor: 'pointer' }}>
                        Discard
                      </button>
                      <button type="button" disabled={busy} onClick={handleConfirmUpload} style={{ padding: '0.45rem 0.85rem', borderRadius: '7px', border: 'none', backgroundColor: '#059669', color: 'white', fontSize: '0.78rem', fontWeight: 700, cursor: 'pointer' }}>
                        {busy ? 'Saving...' : 'Confirm & Save Photo'}
                      </button>
                    </div>
                  </div>
                )}
              </div>
            </div>

            {candidates.length > 0 && (
              <div>
                <div style={{ fontSize: '0.82rem', fontWeight: 700, color: '#0f172a', marginBottom: '0.5rem' }}>
                  Validated Photo Suggestions for &ldquo;{dishName}&rdquo; (Confirmation Required Before Assigning)
                </div>
                <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fill, minmax(220px, 1fr))', gap: '0.75rem' }}>
                  {candidates.map((cand, idx) => (
                    <div key={idx} style={{ border: '1px solid #e2e8f0', borderRadius: '10px', overflow: 'hidden', backgroundColor: '#f8fafc', display: 'flex', flexDirection: 'column' }}>
                      <DishImage src={cand.previewUrl} alt={cand.title} size="card" style={{ border: 'none', borderRadius: 0 }} />
                      <div style={{ padding: '0.65rem', display: 'flex', flexDirection: 'column', gap: '0.35rem', flex: 1 }}>
                        <div style={{ fontWeight: 700, fontSize: '0.79rem', color: '#0f172a' }}>{cand.title}</div>
                        <div style={{ fontSize: '0.7rem', color: '#64748b' }}>{cand.attribution}</div>
                        <div style={{ fontSize: '0.7rem', color: '#059669', fontWeight: 600 }}>Match Score: {cand.matchScore}%</div>
                        <button type="button" disabled={busy} onClick={() => handleConfirmCandidate(cand)} style={{ marginTop: 'auto', padding: '0.45rem 0.7rem', borderRadius: '7px', border: 'none', backgroundColor: '#059669', color: 'white', fontSize: '0.76rem', fontWeight: 700, cursor: 'pointer' }}>
                          {busy ? 'Assigning...' : 'Confirm & Use This Photo'}
                        </button>
                      </div>
                    </div>
                  ))}
                </div>
              </div>
            )}

            {history.length > 0 && (
              <div>
                <div style={{ fontSize: '0.82rem', fontWeight: 700, color: '#0f172a', marginBottom: '0.45rem' }}>
                  Previous Image History ({history.length})
                </div>
                <div style={{ display: 'grid', gap: '0.45rem', maxHeight: '180px', overflowY: 'auto' }}>
                  {history.map((h) => (
                    <div key={h.id} style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', padding: '0.55rem 0.75rem', borderRadius: '8px', border: '1px solid #e2e8f0', backgroundColor: '#f8fafc', fontSize: '0.76rem', gap: '0.75rem' }}>
                      <div>
                        <b>{h.imageSource}</b> ({h.verificationStatus}) — {h.changeReason || 'Previous snapshot'}
                        <div style={{ color: '#64748b', fontSize: '0.7rem' }}>
                          {h.changedBy || 'system'} • {new Date(h.createdAt).toLocaleString()}
                        </div>
                      </div>
                      {canManage && h.restorable && (
                        <button type="button" disabled={busy} onClick={() => handleRestore(h.id)} style={{ padding: '0.35rem 0.65rem', borderRadius: '6px', border: '1px solid #cbd5e1', backgroundColor: 'white', color: '#0284c7', fontWeight: 600, cursor: 'pointer' }}>
                          Restore
                        </button>
                      )}
                    </div>
                  ))}
                </div>
              </div>
            )}
          </>
        )}
      </div>
    </div>
  );
};

export default DishPhotoManagerModal;
