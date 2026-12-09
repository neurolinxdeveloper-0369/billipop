import React, { useState, useEffect } from 'react';
import * as Icons from 'lucide-react';
import { apiFetch } from '../../api';

interface Ticket {
  id: string | number;
  ticketNumber?: string;
  subject: string;
  category: string;
  priority: 'Low' | 'Medium' | 'High' | 'Urgent';
  description: string;
  contactName: string;
  contactPhone: string;
  contactEmail: string;
  status: 'Open' | 'In Review' | 'Resolved';
  createdAt: string;
}

export default function Support() {
  const [tickets, setTickets] = useState<Ticket[]>([]);
  const [isLoading, setIsLoading] = useState(true);
  const [showRaiseModal, setShowRaiseModal] = useState(false);
  const [toastMessage, setToastMessage] = useState<string | null>(null);
  const [copiedEmail, setCopiedEmail] = useState(false);

  // Form State
  const [subject, setSubject] = useState('');
  const [category, setCategory] = useState('POS & Billing');
  const [priority, setPriority] = useState<'Low' | 'Medium' | 'High' | 'Urgent'>('Medium');
  const [description, setDescription] = useState('');
  const [contactName, setContactName] = useState('');
  const [contactPhone, setContactPhone] = useState('');
  const [contactEmail, setContactEmail] = useState('');

  const supportEmail = 'support@rollintechno.in';
  const supportPhone = '+91 91590 40555';

  const fetchTickets = () => {
    setIsLoading(true);
    apiFetch('https://api.rollintechno.in/api/support/tickets')
      .then(res => res.ok ? res.json() : null)
      .then(data => {
        if (Array.isArray(data)) {
          setTickets(data);
          try {
            localStorage.setItem('billipop_support_tickets', JSON.stringify(data));
          } catch (e) {}
        } else {
          // Fallback to local cache if offline
          try {
            const cached = localStorage.getItem('billipop_support_tickets');
            if (cached) setTickets(JSON.parse(cached));
            else setTickets([]);
          } catch (e) {
            setTickets([]);
          }
        }
        setIsLoading(false);
      })
      .catch(() => {
        try {
          const cached = localStorage.getItem('billipop_support_tickets');
          if (cached) setTickets(JSON.parse(cached));
          else setTickets([]);
        } catch (e) {
          setTickets([]);
        }
        setIsLoading(false);
      });
  };

  useEffect(() => {
    fetchTickets();

    // Auto-fill contact details from store settings if available
    try {
      const cachedSettings = localStorage.getItem('pos_store_settings');
      if (cachedSettings) {
        const parsed = JSON.parse(cachedSettings);
        if (parsed.storeName && !contactName) setContactName(parsed.storeName);
        if (parsed.contactPhone && !contactPhone) setContactPhone(parsed.contactPhone);
        if (parsed.contactEmail && !contactEmail) setContactEmail(parsed.contactEmail);
      }
    } catch (e) {}
  }, []);

  const showToast = (msg: string) => {
    setToastMessage(msg);
    setTimeout(() => setToastMessage(null), 3500);
  };

  const copyToClipboard = (text: string) => {
    navigator.clipboard.writeText(text);
    setCopiedEmail(true);
    showToast('Support email copied to clipboard!');
    setTimeout(() => setCopiedEmail(false), 2000);
  };

  const handleRaiseTicket = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!subject.trim() || !description.trim()) {
      alert('Please fill in both subject and description.');
      return;
    }

    const payload = {
      subject: subject.trim(),
      category,
      priority,
      description: description.trim(),
      contactName: contactName.trim(),
      contactPhone: contactPhone.trim(),
      contactEmail: contactEmail.trim()
    };

    try {
      const res = await apiFetch('https://api.rollintechno.in/api/support/tickets', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(payload)
      });

      if (res.ok) {
        const saved = await res.json();
        const updated = [saved, ...tickets.filter(t => t.id !== saved.id)];
        setTickets(updated);
        try {
          localStorage.setItem('billipop_support_tickets', JSON.stringify(updated));
        } catch (e) {}
        showToast(`Ticket #${saved.ticketNumber || saved.id} submitted successfully!`);
      } else {
        // Fallback for offline / network issues
        const offlineTicket: Ticket = {
          id: 'TKT-' + Math.floor(10000 + Math.random() * 90000),
          ticketNumber: 'TKT-' + Math.floor(10000 + Math.random() * 90000),
          ...payload,
          status: 'Open',
          createdAt: new Date().toISOString()
        };
        const updated = [offlineTicket, ...tickets];
        setTickets(updated);
        try {
          localStorage.setItem('billipop_support_tickets', JSON.stringify(updated));
        } catch (e) {}
        showToast(`Ticket #${offlineTicket.ticketNumber} submitted!`);
      }
    } catch (err) {
      const offlineTicket: Ticket = {
        id: 'TKT-' + Math.floor(10000 + Math.random() * 90000),
        ticketNumber: 'TKT-' + Math.floor(10000 + Math.random() * 90000),
        ...payload,
        status: 'Open',
        createdAt: new Date().toISOString()
      };
      const updated = [offlineTicket, ...tickets];
      setTickets(updated);
      try {
        localStorage.setItem('billipop_support_tickets', JSON.stringify(updated));
      } catch (e) {}
      showToast(`Ticket #${offlineTicket.ticketNumber} saved locally.`);
    }

    setShowRaiseModal(false);
    setSubject('');
    setDescription('');
    setCategory('POS & Billing');
    setPriority('Medium');
  };

  const handleStatusToggle = async (tkt: Ticket) => {
    const nextStatus: Ticket['status'] = tkt.status === 'Open' ? 'In Review' : (tkt.status === 'In Review' ? 'Resolved' : 'Open');
    
    // Optimistic local update
    const updated = tickets.map(t => (t.id === tkt.id ? { ...t, status: nextStatus } : t));
    setTickets(updated);
    try {
      localStorage.setItem('billipop_support_tickets', JSON.stringify(updated));
    } catch (e) {}

    // Server update
    try {
      await apiFetch(`https://api.rollintechno.in/api/support/tickets/${tkt.id}/status`, {
        method: 'PUT',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ status: nextStatus })
      });
      showToast(`Ticket #${tkt.ticketNumber || tkt.id} marked as ${nextStatus}.`);
    } catch (e) {
      showToast(`Status updated to ${nextStatus}.`);
    }
  };

  return (
    <div style={{ padding: '0.5rem 0 3rem 0', maxWidth: '1200px', margin: '0 auto', fontFamily: 'Inter, sans-serif' }}>
      
      {/* Toast Notification */}
      {toastMessage && (
        <div style={{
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
          backgroundColor: '#0284c7',
          boxShadow: '0 10px 25px -5px rgba(0,0,0,0.2)',
          fontWeight: 600
        }}>
          <Icons.CheckCircle2 size={20} />
          <span>{toastMessage}</span>
        </div>
      )}

      {/* Header */}
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: '2rem', flexWrap: 'wrap', gap: '1rem' }}>
        <div>
          <h1 style={{ margin: '0 0 0.5rem 0', fontSize: '1.75rem', color: '#0f172a', fontWeight: 800 }}>
            Help & Customer Support
          </h1>
          <p style={{ margin: 0, color: '#64748b', fontSize: '0.95rem' }}>
            Get instant technical assistance, raise troubleshooting tickets, or contact our engineering desk.
          </p>
        </div>
        <button
          onClick={() => setShowRaiseModal(true)}
          style={{
            display: 'flex',
            alignItems: 'center',
            gap: '0.5rem',
            backgroundColor: '#0284c7',
            color: 'white',
            border: 'none',
            padding: '0.75rem 1.5rem',
            borderRadius: '10px',
            fontWeight: 700,
            cursor: 'pointer',
            boxShadow: '0 2px 4px rgba(2,132,199,0.2)'
          }}
        >
          <Icons.PlusCircle size={20} /> Raise Support Ticket
        </button>
      </div>

      {/* Contact Support Channels (Cards) */}
      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(280px, 1fr))', gap: '1.25rem', marginBottom: '2.5rem' }}>
        
        {/* Email Card */}
        <div style={{ backgroundColor: 'white', borderRadius: '16px', padding: '1.5rem', border: '1px solid #e2e8f0', boxShadow: '0 2px 4px rgba(0,0,0,0.02)' }}>
          <div style={{ display: 'flex', alignItems: 'center', gap: '1rem', marginBottom: '1rem' }}>
            <div style={{ width: '48px', height: '48px', borderRadius: '12px', backgroundColor: '#eff6ff', display: 'flex', alignItems: 'center', justifyContent: 'center', color: '#0284c7' }}>
              <Icons.Mail size={24} />
            </div>
            <div>
              <div style={{ fontSize: '0.85rem', color: '#64748b', fontWeight: 600 }}>Official Email Support</div>
              <div style={{ fontSize: '1.05rem', fontWeight: 700, color: '#0f172a' }}>{supportEmail}</div>
            </div>
          </div>
          <p style={{ fontSize: '0.85rem', color: '#64748b', margin: '0 0 1.25rem 0', lineHeight: 1.5 }}>
            Send logs, screenshots, or billing queries directly to our technical support team.
          </p>
          <div style={{ display: 'flex', gap: '0.5rem' }}>
            <a
              href={`mailto:${supportEmail}?subject=BilliPoP%20POS%20Help%20Request`}
              style={{
                flex: 1,
                textAlign: 'center',
                backgroundColor: '#0284c7',
                color: 'white',
                padding: '0.65rem 1rem',
                borderRadius: '8px',
                fontWeight: 600,
                fontSize: '0.875rem',
                textDecoration: 'none'
              }}
            >
              Compose Email
            </a>
            <button
              onClick={() => copyToClipboard(supportEmail)}
              title="Copy Email"
              style={{
                backgroundColor: '#f1f5f9',
                color: '#475569',
                border: '1px solid #cbd5e1',
                padding: '0.65rem 0.85rem',
                borderRadius: '8px',
                cursor: 'pointer',
                display: 'flex',
                alignItems: 'center',
                gap: '0.4rem',
                fontWeight: 600,
                fontSize: '0.85rem'
              }}
            >
              <Icons.Copy size={16} /> {copiedEmail ? 'Copied' : 'Copy'}
            </button>
          </div>
        </div>

        {/* Phone Hotline Card */}
        <div style={{ backgroundColor: 'white', borderRadius: '16px', padding: '1.5rem', border: '1px solid #e2e8f0', boxShadow: '0 2px 4px rgba(0,0,0,0.02)' }}>
          <div style={{ display: 'flex', alignItems: 'center', gap: '1rem', marginBottom: '1rem' }}>
            <div style={{ width: '48px', height: '48px', borderRadius: '12px', backgroundColor: '#f0fdf4', display: 'flex', alignItems: 'center', justifyContent: 'center', color: '#16a34a' }}>
              <Icons.PhoneCall size={24} />
            </div>
            <div>
              <div style={{ fontSize: '0.85rem', color: '#64748b', fontWeight: 600 }}>Helpline & WhatsApp</div>
              <div style={{ fontSize: '1.05rem', fontWeight: 700, color: '#0f172a' }}>{supportPhone}</div>
            </div>
          </div>
          <p style={{ fontSize: '0.85rem', color: '#64748b', margin: '0 0 1.25rem 0', lineHeight: 1.5 }}>
            Immediate phone desk for urgent billing, hardware printer lockups, or POS offline issues.
          </p>
          <a
            href={`tel:${supportPhone.replace(/\s+/g, '')}`}
            style={{
              display: 'block',
              textAlign: 'center',
              backgroundColor: '#16a34a',
              color: 'white',
              padding: '0.65rem 1rem',
              borderRadius: '8px',
              fontWeight: 600,
              fontSize: '0.875rem',
              textDecoration: 'none'
            }}
          >
            Call Support Desk
          </a>
        </div>

        {/* Operational Hours */}
        <div style={{ backgroundColor: 'white', borderRadius: '16px', padding: '1.5rem', border: '1px solid #e2e8f0', boxShadow: '0 2px 4px rgba(0,0,0,0.02)' }}>
          <div style={{ display: 'flex', alignItems: 'center', gap: '1rem', marginBottom: '1rem' }}>
            <div style={{ width: '48px', height: '48px', borderRadius: '12px', backgroundColor: '#fff7ed', display: 'flex', alignItems: 'center', justifyContent: 'center', color: '#ea580c' }}>
              <Icons.Clock size={24} />
            </div>
            <div>
              <div style={{ fontSize: '0.85rem', color: '#64748b', fontWeight: 600 }}>Service Coverage</div>
              <div style={{ fontSize: '1.05rem', fontWeight: 700, color: '#0f172a' }}>24/7 Priority Desk</div>
            </div>
          </div>
          <p style={{ fontSize: '0.85rem', color: '#64748b', margin: '0 0 1.25rem 0', lineHeight: 1.5 }}>
            Active monitoring and support during restaurant peak service hours and evening shifts.
          </p>
          <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem', color: '#16a34a', fontSize: '0.875rem', fontWeight: 600 }}>
            <span style={{ width: '10px', height: '10px', borderRadius: '50%', backgroundColor: '#16a34a', display: 'inline-block' }}></span>
            Support Systems Operational
          </div>
        </div>

      </div>

      {/* Tickets Section */}
      <div style={{ backgroundColor: 'white', borderRadius: '16px', border: '1px solid #e2e8f0', overflow: 'hidden', boxShadow: '0 2px 6px rgba(0,0,0,0.02)', marginBottom: '2.5rem' }}>
        <div style={{ padding: '1.25rem 1.5rem', borderBottom: '1px solid #e2e8f0', display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: '0.75rem' }}>
          <div>
            <h2 style={{ margin: 0, fontSize: '1.2rem', color: '#0f172a', fontWeight: 700 }}>Your Raised Tickets</h2>
            <p style={{ margin: '0.2rem 0 0 0', fontSize: '0.85rem', color: '#64748b' }}>Track ongoing resolutions and ticket statuses</p>
          </div>
          <div style={{ display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
            <button
              onClick={fetchTickets}
              title="Refresh Tickets"
              style={{
                background: 'none',
                border: '1px solid #cbd5e1',
                padding: '0.35rem 0.65rem',
                borderRadius: '6px',
                color: '#475569',
                fontSize: '0.8rem',
                cursor: 'pointer',
                display: 'inline-flex',
                alignItems: 'center',
                gap: '0.3rem'
              }}
            >
              <Icons.RefreshCw size={14} /> Refresh
            </button>
            <span style={{ backgroundColor: '#f1f5f9', color: '#475569', padding: '0.35rem 0.75rem', borderRadius: '999px', fontSize: '0.8rem', fontWeight: 700 }}>
              {tickets.length} {tickets.length === 1 ? 'Ticket' : 'Tickets'}
            </span>
          </div>
        </div>

        {isLoading ? (
          <div style={{ padding: '3rem', textAlign: 'center', color: '#64748b' }}>
            <Icons.Loader2 size={28} className="animate-spin" style={{ margin: '0 auto 0.5rem auto' }} />
            <div>Loading your tickets...</div>
          </div>
        ) : tickets.length === 0 ? (
          <div style={{ padding: '3.5rem 1.5rem', textAlign: 'center', color: '#94a3b8' }}>
            <Icons.Ticket size={48} color="#cbd5e1" style={{ marginBottom: '1rem' }} />
            <div style={{ fontSize: '1.1rem', fontWeight: 600, color: '#475569' }}>No support tickets raised yet</div>
            <p style={{ fontSize: '0.875rem', margin: '0.5rem auto 1.5rem auto', maxWidth: '440px', lineHeight: 1.5 }}>
              All tickets submitted by your team will appear here in real time. Encountering an issue with billing, kitchen printing, or menu inventory? Raise a ticket and our engineering team will assist.
            </p>
            <button
              onClick={() => setShowRaiseModal(true)}
              style={{
                backgroundColor: '#0284c7',
                color: 'white',
                border: 'none',
                padding: '0.75rem 1.5rem',
                borderRadius: '8px',
                fontWeight: 600,
                cursor: 'pointer',
                boxShadow: '0 2px 4px rgba(2,132,199,0.2)'
              }}
            >
              Raise a Support Ticket
            </button>
          </div>
        ) : (
          <div className="table-responsive" style={{ overflowX: 'auto', WebkitOverflowScrolling: 'touch' }}>
            <table style={{ width: '100%', borderCollapse: 'collapse', minWidth: '700px' }}>
              <thead>
                <tr style={{ backgroundColor: '#f8fafc', borderBottom: '1px solid #e2e8f0', textAlign: 'left' }}>
                  <th style={{ padding: '1rem', fontSize: '0.75rem', fontWeight: 700, color: '#64748b', textTransform: 'uppercase' }}>Ticket ID</th>
                  <th style={{ padding: '1rem', fontSize: '0.75rem', fontWeight: 700, color: '#64748b', textTransform: 'uppercase' }}>Subject & Category</th>
                  <th style={{ padding: '1rem', fontSize: '0.75rem', fontWeight: 700, color: '#64748b', textTransform: 'uppercase' }}>Priority</th>
                  <th style={{ padding: '1rem', fontSize: '0.75rem', fontWeight: 700, color: '#64748b', textTransform: 'uppercase' }}>Date</th>
                  <th style={{ padding: '1rem', fontSize: '0.75rem', fontWeight: 700, color: '#64748b', textTransform: 'uppercase' }}>Status</th>
                  <th style={{ padding: '1rem', fontSize: '0.75rem', fontWeight: 700, color: '#64748b', textTransform: 'uppercase', textAlign: 'right' }}>Action</th>
                </tr>
              </thead>
              <tbody>
                {tickets.map(t => {
                  const displayId = t.ticketNumber || (typeof t.id === 'string' && t.id.startsWith('TKT-') ? t.id : `TKT-${t.id}`);
                  return (
                    <tr key={t.id} style={{ borderBottom: '1px solid #f1f5f9' }}>
                      <td style={{ padding: '1rem', fontWeight: 700, color: '#0284c7', fontSize: '0.9rem' }}>
                        {displayId}
                      </td>
                      <td style={{ padding: '1rem' }}>
                        <div style={{ fontWeight: 600, color: '#0f172a', fontSize: '0.95rem' }}>{t.subject}</div>
                        <div style={{ fontSize: '0.78rem', color: '#64748b', marginTop: '3px' }}>
                          <span style={{ backgroundColor: '#f1f5f9', padding: '0.15rem 0.45rem', borderRadius: '4px', fontWeight: 500 }}>{t.category}</span>
                          {t.contactName && ` • ${t.contactName}`}
                          {t.contactPhone && ` (${t.contactPhone})`}
                        </div>
                        <p style={{ margin: '6px 0 0 0', fontSize: '0.82rem', color: '#475569', lineHeight: 1.4 }}>
                          {t.description}
                        </p>
                      </td>
                      <td style={{ padding: '1rem' }}>
                        <span style={{
                          padding: '0.25rem 0.6rem',
                          borderRadius: '999px',
                          fontSize: '0.75rem',
                          fontWeight: 700,
                          backgroundColor: t.priority === 'Urgent' ? '#fef2f2' : (t.priority === 'High' ? '#fff7ed' : (t.priority === 'Medium' ? '#f0fdf4' : '#f8fafc')),
                          color: t.priority === 'Urgent' ? '#ef4444' : (t.priority === 'High' ? '#ea580c' : (t.priority === 'Medium' ? '#16a34a' : '#64748b')),
                          border: `1px solid ${t.priority === 'Urgent' ? '#fecaca' : (t.priority === 'High' ? '#fed7aa' : (t.priority === 'Medium' ? '#bbf7d0' : '#e2e8f0'))}`
                        }}>
                          {t.priority}
                        </span>
                      </td>
                      <td style={{ padding: '1rem', color: '#64748b', fontSize: '0.85rem' }}>
                        {new Date(t.createdAt).toLocaleDateString('en-IN', { day: '2-digit', month: 'short', year: 'numeric' })}
                      </td>
                      <td style={{ padding: '1rem' }}>
                        <span style={{
                          display: 'inline-flex',
                          alignItems: 'center',
                          gap: '0.35rem',
                          padding: '0.25rem 0.65rem',
                          borderRadius: '999px',
                          fontSize: '0.75rem',
                          fontWeight: 700,
                          backgroundColor: t.status === 'Resolved' ? '#dcfce7' : (t.status === 'In Review' ? '#fef3c7' : '#e0f2fe'),
                          color: t.status === 'Resolved' ? '#15803d' : (t.status === 'In Review' ? '#b45309' : '#0369a1')
                        }}>
                          <span style={{ width: '6px', height: '6px', borderRadius: '50%', backgroundColor: t.status === 'Resolved' ? '#15803d' : (t.status === 'In Review' ? '#b45309' : '#0369a1') }}></span>
                          {t.status}
                        </span>
                      </td>
                      <td style={{ padding: '1rem', textAlign: 'right' }}>
                        <div style={{ display: 'flex', gap: '0.4rem', justifyContent: 'flex-end' }}>
                          <button
                            onClick={() => handleStatusToggle(t)}
                            title="Toggle status (Open -> In Review -> Resolved)"
                            style={{
                              padding: '0.4rem 0.75rem',
                              borderRadius: '6px',
                              backgroundColor: '#f1f5f9',
                              border: '1px solid #cbd5e1',
                              fontSize: '0.78rem',
                              fontWeight: 600,
                              color: '#334155',
                              cursor: 'pointer'
                            }}
                          >
                            Change Status
                          </button>
                          <a
                            href={`mailto:${supportEmail}?subject=${encodeURIComponent(`[Ticket #${displayId}] ${t.subject}`)}&body=${encodeURIComponent(`Ticket ID: ${displayId}\nCategory: ${t.category}\nPriority: ${t.priority}\n\nDescription:\n${t.description}\n\nContact: ${t.contactName} (${t.contactPhone || t.contactEmail})`)}`}
                            style={{
                              padding: '0.4rem 0.75rem',
                              borderRadius: '6px',
                              backgroundColor: '#eff6ff',
                              border: '1px solid #bfdbfe',
                              fontSize: '0.78rem',
                              fontWeight: 600,
                              color: '#0284c7',
                              textDecoration: 'none',
                              display: 'inline-flex',
                              alignItems: 'center',
                              gap: '0.3rem'
                            }}
                          >
                            <Icons.Send size={12} /> Email Desk
                          </a>
                        </div>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
      </div>

      {/* Frequently Asked Questions / Quick Troubleshooting */}
      <div style={{ backgroundColor: 'white', borderRadius: '16px', padding: '1.75rem', border: '1px solid #e2e8f0' }}>
        <h3 style={{ margin: '0 0 1.25rem 0', color: '#0f172a', fontSize: '1.15rem', fontWeight: 700, display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
          <Icons.HelpCircle size={20} color="#0284c7" /> Frequently Asked Troubleshooting
        </h3>
        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(300px, 1fr))', gap: '1.25rem' }}>
          <div style={{ backgroundColor: '#f8fafc', padding: '1rem 1.25rem', borderRadius: '12px', border: '1px solid #e2e8f0' }}>
            <div style={{ fontWeight: 700, color: '#1e293b', fontSize: '0.9rem', marginBottom: '0.4rem' }}>
              Thermal Printer Not Printing?
            </div>
            <p style={{ margin: 0, fontSize: '0.825rem', color: '#64748b', lineHeight: 1.5 }}>
              Check whether the Android terminal has printer permissions enabled in Settings. Ensure the 58mm paper roll is loaded facing upward. Visit the <strong>Printers</strong> tab to send a test print.
            </p>
          </div>
          <div style={{ backgroundColor: '#f8fafc', padding: '1rem 1.25rem', borderRadius: '12px', border: '1px solid #e2e8f0' }}>
            <div style={{ fontWeight: 700, color: '#1e293b', fontSize: '0.9rem', marginBottom: '0.4rem' }}>
              How to perform End of Day (EOD) Reconciliation?
            </div>
            <p style={{ margin: 0, fontSize: '0.825rem', color: '#64748b', lineHeight: 1.5 }}>
              Navigate to <strong>Billing & Accounting</strong> &gt; <strong>EOD Reconciliation</strong>. Count the physical cash drawer and enter the actual cash to automatically compute variance against completed orders.
            </p>
          </div>
          <div style={{ backgroundColor: '#f8fafc', padding: '1rem 1.25rem', borderRadius: '12px', border: '1px solid #e2e8f0' }}>
            <div style={{ fontWeight: 700, color: '#1e293b', fontSize: '0.9rem', marginBottom: '0.4rem' }}>
              Dish Out of Stock in POS?
            </div>
            <p style={{ margin: 0, fontSize: '0.825rem', color: '#64748b', lineHeight: 1.5 }}>
              Head to <strong>Menu Management</strong> and check if the dish has recipe ingredients linked with zero stock, or simply toggle the availability slider directly on the dish card.
            </p>
          </div>
        </div>
      </div>

      {/* Raise Ticket Modal */}
      {showRaiseModal && (
        <div style={{
          position: 'fixed',
          inset: 0,
          backgroundColor: 'rgba(15, 23, 42, 0.6)',
          backdropFilter: 'blur(3px)',
          zIndex: 9999,
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'center',
          padding: '1rem'
        }}>
          <div style={{
            backgroundColor: 'white',
            borderRadius: '16px',
            width: '100%',
            maxWidth: '560px',
            boxShadow: '0 20px 25px -5px rgba(0,0,0,0.1), 0 8px 10px -6px rgba(0,0,0,0.1)',
            overflow: 'hidden',
            maxHeight: '90vh',
            display: 'flex',
            flexDirection: 'column'
          }}>
            {/* Modal Header */}
            <div style={{
              padding: '1.25rem 1.5rem',
              borderBottom: '1px solid #e2e8f0',
              display: 'flex',
              justifyContent: 'space-between',
              alignItems: 'center'
            }}>
              <div>
                <h3 style={{ margin: 0, fontSize: '1.25rem', color: '#0f172a', fontWeight: 800 }}>
                  Raise Support Ticket
                </h3>
                <p style={{ margin: '0.25rem 0 0 0', fontSize: '0.85rem', color: '#64748b' }}>
                  Our engineering team usually responds within 15–30 minutes.
                </p>
              </div>
              <button
                onClick={() => setShowRaiseModal(false)}
                style={{
                  background: 'none',
                  border: 'none',
                  color: '#94a3b8',
                  cursor: 'pointer',
                  padding: '0.4rem',
                  borderRadius: '6px'
                }}
              >
                <Icons.X size={20} />
              </button>
            </div>

            {/* Modal Body */}
            <form onSubmit={handleRaiseTicket} style={{ padding: '1.5rem', overflowY: 'auto', display: 'flex', flexDirection: 'column', gap: '1.25rem' }}>
              <div>
                <label style={{ display: 'block', fontSize: '0.875rem', fontWeight: 600, color: '#334155', marginBottom: '0.4rem' }}>
                  Subject / Summary *
                </label>
                <input
                  required
                  type="text"
                  placeholder="e.g. Printer does not cut paper on invoice generation"
                  value={subject}
                  onChange={e => setSubject(e.target.value)}
                  style={{
                    width: '100%',
                    padding: '0.75rem',
                    borderRadius: '8px',
                    border: '1px solid #cbd5e1',
                    fontSize: '0.9rem',
                    outline: 'none',
                    boxSizing: 'border-box'
                  }}
                />
              </div>

              <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(200px, 1fr))', gap: '1rem' }}>
                <div>
                  <label style={{ display: 'block', fontSize: '0.875rem', fontWeight: 600, color: '#334155', marginBottom: '0.4rem' }}>
                    Issue Category *
                  </label>
                  <select
                    value={category}
                    onChange={e => setCategory(e.target.value)}
                    style={{
                      width: '100%',
                      padding: '0.75rem',
                      borderRadius: '8px',
                      border: '1px solid #cbd5e1',
                      fontSize: '0.9rem',
                      outline: 'none',
                      backgroundColor: 'white',
                      boxSizing: 'border-box'
                    }}
                  >
                    <option value="POS & Billing">POS & Billing</option>
                    <option value="Kitchen Display / KOT">Kitchen Display / KOT</option>
                    <option value="Thermal Printer & Hardware">Thermal Printer & Hardware</option>
                    <option value="Inventory & Menu Management">Inventory & Menu Management</option>
                    <option value="Account & Subscription">Account & Subscription</option>
                    <option value="Other / Feature Request">Other / Feature Request</option>
                  </select>
                </div>

                <div>
                  <label style={{ display: 'block', fontSize: '0.875rem', fontWeight: 600, color: '#334155', marginBottom: '0.4rem' }}>
                    Priority Level *
                  </label>
                  <select
                    value={priority}
                    onChange={e => setPriority(e.target.value as any)}
                    style={{
                      width: '100%',
                      padding: '0.75rem',
                      borderRadius: '8px',
                      border: '1px solid #cbd5e1',
                      fontSize: '0.9rem',
                      outline: 'none',
                      backgroundColor: 'white',
                      boxSizing: 'border-box'
                    }}
                  >
                    <option value="Low">Low (General inquiry)</option>
                    <option value="Medium">Medium (Minor glitch / question)</option>
                    <option value="High">High (Impacting order flow)</option>
                    <option value="Urgent">Urgent (Store operations halted)</option>
                  </select>
                </div>
              </div>

              <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(160px, 1fr))', gap: '1rem' }}>
                <div>
                  <label style={{ display: 'block', fontSize: '0.875rem', fontWeight: 600, color: '#334155', marginBottom: '0.4rem' }}>
                    Contact Person Name
                  </label>
                  <input
                    type="text"
                    placeholder="e.g. Ramesh Kumar"
                    value={contactName}
                    onChange={e => setContactName(e.target.value)}
                    style={{
                      width: '100%',
                      padding: '0.75rem',
                      borderRadius: '8px',
                      border: '1px solid #cbd5e1',
                      fontSize: '0.9rem',
                      outline: 'none',
                      boxSizing: 'border-box'
                    }}
                  />
                </div>
                <div>
                  <label style={{ display: 'block', fontSize: '0.875rem', fontWeight: 600, color: '#334155', marginBottom: '0.4rem' }}>
                    Contact Phone / WhatsApp
                  </label>
                  <input
                    type="text"
                    placeholder="e.g. +91 98765 43210"
                    value={contactPhone}
                    onChange={e => setContactPhone(e.target.value)}
                    style={{
                      width: '100%',
                      padding: '0.75rem',
                      borderRadius: '8px',
                      border: '1px solid #cbd5e1',
                      fontSize: '0.9rem',
                      outline: 'none',
                      boxSizing: 'border-box'
                    }}
                  />
                </div>
                <div>
                  <label style={{ display: 'block', fontSize: '0.875rem', fontWeight: 600, color: '#334155', marginBottom: '0.4rem' }}>
                    Contact Email
                  </label>
                  <input
                    type="email"
                    placeholder="e.g. store@example.com"
                    value={contactEmail}
                    onChange={e => setContactEmail(e.target.value)}
                    style={{
                      width: '100%',
                      padding: '0.75rem',
                      borderRadius: '8px',
                      border: '1px solid #cbd5e1',
                      fontSize: '0.9rem',
                      outline: 'none',
                      boxSizing: 'border-box'
                    }}
                  />
                </div>
              </div>

              <div>
                <label style={{ display: 'block', fontSize: '0.875rem', fontWeight: 600, color: '#334155', marginBottom: '0.4rem' }}>
                  Issue Description & Steps to Reproduce *
                </label>
                <textarea
                  required
                  rows={4}
                  placeholder="Describe what happened, what screen you were on, and any error message displayed..."
                  value={description}
                  onChange={e => setDescription(e.target.value)}
                  style={{
                    width: '100%',
                    padding: '0.75rem',
                    borderRadius: '8px',
                    border: '1px solid #cbd5e1',
                    fontSize: '0.9rem',
                    outline: 'none',
                    boxSizing: 'border-box',
                    fontFamily: 'inherit',
                    resize: 'vertical'
                  }}
                />
              </div>

              <div style={{
                display: 'flex',
                justifyContent: 'flex-end',
                gap: '0.75rem',
                borderTop: '1px solid #e2e8f0',
                paddingTop: '1.25rem',
                marginTop: '0.5rem'
              }}>
                <button
                  type="button"
                  onClick={() => setShowRaiseModal(false)}
                  style={{
                    padding: '0.75rem 1.25rem',
                    borderRadius: '8px',
                    backgroundColor: '#f1f5f9',
                    border: '1px solid #cbd5e1',
                    fontWeight: 600,
                    color: '#475569',
                    cursor: 'pointer'
                  }}
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  style={{
                    padding: '0.75rem 1.5rem',
                    borderRadius: '8px',
                    backgroundColor: '#0284c7',
                    border: 'none',
                    fontWeight: 700,
                    color: 'white',
                    cursor: 'pointer',
                    boxShadow: '0 2px 4px rgba(2,132,199,0.2)'
                  }}
                >
                  Submit Ticket
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

    </div>
  );
}
