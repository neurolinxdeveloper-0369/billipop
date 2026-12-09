import { useState, useEffect } from 'react';
import * as Icons from 'lucide-react';
import { usePrinter } from '../../context/PrinterContext';
import { formatISTReceiptDateTime } from '../../utils/dateUtils';

export default function PrinterCanvas() {
  const { 
    sendEscPos, 
    printTestReceipt,
    printKotData,
    printCustomerBillData,
    getHardwareStatus
  } = usePrinter();

  const [hwStatus, setHwStatus] = useState<string>("Ready (USB)");
  const [isPrinting, setIsPrinting] = useState<string | null>(null);
  const [toastMessage, setToastMessage] = useState<string | null>(null);

  const showToast = (msg: string) => {
    setToastMessage(msg);
    setTimeout(() => setToastMessage(null), 3500);
  };

  useEffect(() => { 
    if (getHardwareStatus) {
      try {
        const s = getHardwareStatus();
        if (s?.description) {
          setHwStatus(s.description);
        }
      } catch (e) {}
    }
  }, [getHardwareStatus]);

  const handleTestReceipt = async () => {
    setIsPrinting('receipt');
    try {
      if ((window as any).BilliPoPPrinter?.printTestReceipt) {
        await printTestReceipt();
        showToast('Receipt printed successfully!');
        return;
      }
      const ESC = 0x1b; const encoder = new TextEncoder();
      const payload = new Uint8Array([
        ESC, 0x40,
        ESC, 0x61, 0x01, // Center align
        ESC, 0x21, 0x10, // Double height
        ...encoder.encode("SPICE NATION\n"),
        ESC, 0x21, 0x00, // Normal font
        ...encoder.encode("BUILT-IN PRINTER TEST\n"),
        ...encoder.encode("iMin M2 Max\n"),
        ...encoder.encode("58mm Thermal Printer\n"),
        ...encoder.encode("Printing Successful\n"),
        ...encoder.encode("\n\n\n\n"),
        0x1d, 0x56, 0x41, 0x00
      ]);
      await sendEscPos(payload);
      showToast('Receipt printed successfully!');
    } catch (err: any) {
      showToast(`Print Error: ${err.message || 'Check printer'}`);
    } finally {
      setIsPrinting(null);
    }
  };

  const testKotPrint = async () => {
    setIsPrinting('kot');
    try {
      if ((window as any).BilliPoPPrinter?.printKot) {
        await printKotData({
          orderId: "KOT-101",
          tableNumber: "12",
          orderType: "Dine-In",
          items: [
            { name: "Butter Chicken", quantity: 1, variant: "Full" },
            { name: "Butter Naan", quantity: 2 },
            { name: "Jeera Rice", quantity: 1 }
          ],
          notes: "Medium Spicy"
        });
        showToast('KOT printed successfully!');
        return;
      }

      const ESC = 0x1b; const GS = 0x1d; const encoder = new TextEncoder();
      const payload = new Uint8Array([
        ESC, 0x40,
        ESC, 0x61, 0x01, // Center align
        ESC, 0x21, 0x10, // Double height
        ...encoder.encode("** KOT **\n"),
        ESC, 0x21, 0x00, // Normal font
        ...encoder.encode("Table: 12  |  Dine-In\n"),
        ESC, 0x61, 0x00, // Left align
        ...encoder.encode("--------------------------------\n"),
        ESC, 0x21, 0x08, // Bold
        ...encoder.encode("1x Butter Chicken\n"),
        ...encoder.encode("2x Roti\n"),
        ESC, 0x21, 0x00, // Normal
        ...encoder.encode("--------------------------------\n"),
        ...encoder.encode("\n\n\n\n"),
        GS, 0x56, 0x41, 0x00 // Cut
      ]);
      await sendEscPos(payload);
      showToast('KOT printed successfully!');
    } catch (err: any) {
      showToast(`KOT Print Error: ${err.message || 'Check printer'}`);
    } finally {
      setIsPrinting(null);
    }
  };

  const testCustomerBill = async () => {
    setIsPrinting('bill');
    try {
      const cachedSettings = localStorage.getItem('pos_store_settings');
      let sets: any = null;
      if (cachedSettings) {
        try { sets = JSON.parse(cachedSettings); } catch (e) {}
      }
      const storeName = sets?.storeName || "Spice Nation";
      const address = sets?.address || "123 Culinary Avenue, Food Street";
      const gst = sets?.gstNumber || "GSTIN29ABCDE1234F1Z5";
      const phone = sets?.phone || "+91 9876543210";
      const footerMsg = sets?.receiptFooter || "Thank you for dining with us!";
      const currency = "Rs. ";
      const cgstRate = sets?.cgstRate !== undefined ? Number(sets.cgstRate) : ((sets?.defaultTaxRate ?? sets?.taxRate ?? 5.0) / 2);
      const sgstRate = sets?.sgstRate !== undefined ? Number(sets.sgstRate) : ((sets?.defaultTaxRate ?? sets?.taxRate ?? 5.0) / 2);
      const taxRate = Number((cgstRate + sgstRate).toFixed(2));
      const subtotal = 380.00;
      const cgstVal = subtotal * (cgstRate / 100);
      const sgstVal = subtotal * (sgstRate / 100);
      const taxVal = cgstVal + sgstVal;
      const totalVal = subtotal + taxVal;

      if ((window as any).BilliPoPPrinter?.printCustomerBill) {
        await printCustomerBillData({
          storeName: storeName,
          address: address,
          gstNumber: gst,
          phone: phone,
          billNumber: "BILL-2025-001",
          tableNumber: "12",
          orderType: "Dine-In",
          dateTime: formatISTReceiptDateTime(new Date()),
          currency: currency,
          subtotal: subtotal,
          cgst: cgstVal,
          cgstRate: cgstRate,
          sgst: sgstVal,
          sgstRate: sgstRate,
          tax: taxVal,
          taxRate: taxRate,
          total: totalVal,
          footer: footerMsg,
          items: [
            { name: "Butter Chicken", quantity: 1, unitPrice: 280.00, price: 280.00, lineTotal: 280.00 },
            { name: "Garlic Naan", quantity: 2, unitPrice: 50.00, price: 50.00, lineTotal: 100.00 }
          ]
        });
        showToast('Bill printed successfully!');
        return;
      }

      const ESC = 0x1b; const GS = 0x1d; const encoder = new TextEncoder();
      let textPayload = `${storeName.toUpperCase()}\n`;
      textPayload += `${address}\n`;
      if (gst) textPayload += `GSTIN: ${gst}\n`;
      textPayload += "--------------------------------\n";
      textPayload += "Receipt: #TEST-58MM\n";
      textPayload += `Date: ${formatISTReceiptDateTime(new Date())}\n`;
      textPayload += "--------------------------------\n";
      textPayload += "ITEM                     AMOUNT \n";
      textPayload += "--------------------------------\n";
      textPayload += `1x Butter Chicken       ${currency}280.00\n`;
      textPayload += `2x Garlic Naan          ${currency}100.00\n`;
      textPayload += "--------------------------------\n";
      textPayload += `Subtotal:               ${currency}${subtotal.toFixed(2)}\n`;
      textPayload += `CGST (${cgstRate}%):            ${currency}${cgstVal.toFixed(2)}\n`;
      textPayload += `SGST (${sgstRate}%):            ${currency}${sgstVal.toFixed(2)}\n`;
      textPayload += "--------------------------------\n";
      textPayload += "          TOTAL AMOUNT          \n";
      textPayload += `          ${currency}${totalVal.toFixed(2)}\n`;
      textPayload += "--------------------------------\n";
      
      let baseCmds = [ESC, 0x40, ESC, 0x61, 0x01]; // init, center
      let textBuffer = encoder.encode(textPayload);
      let footer = [
        ...encoder.encode(`\n${footerMsg}\nPowered by BilliPoP\n\n\n\n\n\n`),
        GS, 0x56, 0x41, 0x00
      ];

      const payload = new Uint8Array([...baseCmds, ...textBuffer, ...footer]);
      await sendEscPos(payload);
      showToast('Bill printed successfully!');
    } catch (err: any) {
      showToast(`Bill Print Error: ${err.message || 'Check printer'}`);
    } finally {
      setIsPrinting(null);
    }
  };

  return (
    <div style={{ padding: '1.25rem', fontFamily: 'Inter, sans-serif', maxWidth: '1000px', margin: '0 auto' }}>
      {/* Toast Feedback */}
      {toastMessage && (
        <div style={{
          position: 'fixed',
          top: '20px',
          right: '20px',
          backgroundColor: '#0f172a',
          color: '#ffffff',
          padding: '0.85rem 1.5rem',
          borderRadius: '10px',
          fontSize: '0.875rem',
          fontWeight: 600,
          zIndex: 9999,
          boxShadow: '0 10px 25px -5px rgba(0,0,0,0.3)',
          display: 'flex',
          alignItems: 'center',
          gap: '0.5rem'
        }}>
          <Icons.CheckCircle size={18} color="#22c55e" />
          <span>{toastMessage}</span>
        </div>
      )}

      {/* Page Header */}
      <div style={{ marginBottom: '1.5rem' }}>
        <div style={{ display: 'flex', alignItems: 'center', gap: '0.75rem', marginBottom: '0.35rem' }}>
          <h1 style={{ fontSize: '1.75rem', fontWeight: 700, color: '#0f172a', margin: 0 }}>
            Printer Canvas
          </h1>
          <span style={{
            backgroundColor: '#dcfce7',
            color: '#15803d',
            fontSize: '0.75rem',
            fontWeight: 700,
            padding: '0.25rem 0.75rem',
            borderRadius: '999px',
            display: 'inline-flex',
            alignItems: 'center',
            gap: '0.35rem'
          }}>
            <span style={{ width: '8px', height: '8px', borderRadius: '50%', backgroundColor: '#16a34a', display: 'inline-block' }} />
            Operational
          </span>
        </div>
        <p style={{ color: '#64748b', margin: 0, fontSize: '0.925rem' }}>
          Inbuilt 58mm Thermal Printer Hardware (iMin M2 Max / POS Handheld Terminal)
        </p>
      </div>

      {/* Main Hardware Card */}
      <div style={{
        backgroundColor: '#ffffff',
        border: '1.5px solid #86efac',
        borderRadius: '18px',
        padding: '1.75rem',
        marginBottom: '1.75rem',
        boxShadow: '0 4px 12px rgba(22, 163, 74, 0.08)'
      }}>
        <div style={{
          display: 'flex',
          justifyContent: 'space-between',
          alignItems: 'flex-start',
          flexWrap: 'wrap',
          gap: '1.25rem',
          marginBottom: '1.5rem'
        }}>
          <div style={{ display: 'flex', alignItems: 'flex-start', gap: '1rem' }}>
            <div style={{
              width: '54px',
              height: '54px',
              borderRadius: '14px',
              backgroundColor: '#dcfce7',
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'center',
              border: '1px solid #86efac',
              flexShrink: 0
            }}>
              <Icons.Zap size={28} color="#15803d" />
            </div>
            <div>
              <div style={{ display: 'flex', alignItems: 'center', gap: '0.6rem', flexWrap: 'wrap', marginBottom: '0.25rem' }}>
                <h2 style={{ margin: 0, fontSize: '1.25rem', fontWeight: 700, color: '#14532d' }}>
                  iMin M2 Max Inbuilt 58mm Thermal Printer
                </h2>
                <span style={{
                  backgroundColor: '#22c55e',
                  color: 'white',
                  padding: '0.2rem 0.65rem',
                  borderRadius: '999px',
                  fontSize: '0.72rem',
                  fontWeight: 700,
                  letterSpacing: '0.5px'
                }}>
                  READY & INTEGRATED
                </span>
              </div>
              <p style={{ margin: 0, fontSize: '0.875rem', color: '#166534', lineHeight: 1.5 }}>
                Internal high-speed thermal head wired directly to device motherboard. Receipts and KOTs route directly without Bluetooth or Wi-Fi setup.
              </p>
            </div>
          </div>

          <div style={{
            display: 'inline-flex',
            alignItems: 'center',
            gap: '0.5rem',
            backgroundColor: '#f0fdf4',
            padding: '0.5rem 0.85rem',
            borderRadius: '10px',
            border: '1px solid #bbf7d0',
            fontSize: '0.825rem',
            color: '#15803d',
            fontWeight: 600
          }}>
            <Icons.CheckCircle size={16} color="#16a34a" />
            <span>Hardware Status: <strong>{hwStatus}</strong></span>
          </div>
        </div>

        {/* Hardware Specifications Badges */}
        <div style={{
          display: 'grid',
          gridTemplateColumns: 'repeat(auto-fit, minmax(200px, 1fr))',
          gap: '0.85rem',
          padding: '1rem',
          backgroundColor: '#f8fafc',
          borderRadius: '12px',
          border: '1px solid #e2e8f0',
          marginBottom: '1.75rem'
        }}>
          <div>
            <div style={{ fontSize: '0.72rem', fontWeight: 700, color: '#64748b', textTransform: 'uppercase', letterSpacing: '0.05em' }}>
              Paper Format
            </div>
            <div style={{ fontSize: '0.875rem', fontWeight: 600, color: '#1e293b', marginTop: '0.2rem' }}>
              58mm Roll (384 dots/line)
            </div>
          </div>
          <div>
            <div style={{ fontSize: '0.72rem', fontWeight: 700, color: '#64748b', textTransform: 'uppercase', letterSpacing: '0.05em' }}>
              Interface Type
            </div>
            <div style={{ fontSize: '0.875rem', fontWeight: 600, color: '#1e293b', marginTop: '0.2rem' }}>
              Direct USB / Internal Serial
            </div>
          </div>
          <div>
            <div style={{ fontSize: '0.72rem', fontWeight: 700, color: '#64748b', textTransform: 'uppercase', letterSpacing: '0.05em' }}>
              Command Protocol
            </div>
            <div style={{ fontSize: '0.875rem', fontWeight: 600, color: '#1e293b', marginTop: '0.2rem' }}>
              Standard ESC/POS
            </div>
          </div>
          <div>
            <div style={{ fontSize: '0.72rem', fontWeight: 700, color: '#64748b', textTransform: 'uppercase', letterSpacing: '0.05em' }}>
              Auto Routing
            </div>
            <div style={{ fontSize: '0.875rem', fontWeight: 600, color: '#15803d', marginTop: '0.2rem' }}>
              Enabled (POS, KOT, Bills)
            </div>
          </div>
        </div>

        {/* Test Actions Section */}
        <div>
          <div style={{ fontSize: '0.85rem', fontWeight: 700, color: '#1e293b', marginBottom: '0.75rem' }}>
            Hardware Print Diagnostics & Testing
          </div>
          <div style={{
            display: 'grid',
            gridTemplateColumns: 'repeat(auto-fit, minmax(200px, 1fr))',
            gap: '1rem'
          }}>
            <button
              onClick={handleTestReceipt}
              disabled={isPrinting !== null}
              style={{
                padding: '0.85rem 1.25rem',
                backgroundColor: '#e11d48',
                color: 'white',
                border: 'none',
                borderRadius: '10px',
                fontWeight: 600,
                cursor: isPrinting !== null ? 'not-allowed' : 'pointer',
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'center',
                gap: '0.6rem',
                fontSize: '0.9rem',
                boxShadow: '0 2px 6px rgba(225, 29, 72, 0.25)',
                transition: 'all 0.15s ease'
              }}
            >
              <Icons.Printer size={18} />
              <span>{isPrinting === 'receipt' ? 'Printing...' : 'Test Inbuilt Receipt'}</span>
            </button>

            <button
              onClick={testKotPrint}
              disabled={isPrinting !== null}
              style={{
                padding: '0.85rem 1.25rem',
                backgroundColor: '#15803d',
                color: 'white',
                border: 'none',
                borderRadius: '10px',
                fontWeight: 600,
                cursor: isPrinting !== null ? 'not-allowed' : 'pointer',
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'center',
                gap: '0.6rem',
                fontSize: '0.9rem',
                boxShadow: '0 2px 6px rgba(21, 128, 61, 0.25)',
                transition: 'all 0.15s ease'
              }}
            >
              <Icons.ChefHat size={18} />
              <span>{isPrinting === 'kot' ? 'Printing...' : 'Test Inbuilt KOT'}</span>
            </button>

            <button
              onClick={testCustomerBill}
              disabled={isPrinting !== null}
              style={{
                padding: '0.85rem 1.25rem',
                backgroundColor: '#0284c7',
                color: 'white',
                border: 'none',
                borderRadius: '10px',
                fontWeight: 600,
                cursor: isPrinting !== null ? 'not-allowed' : 'pointer',
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'center',
                gap: '0.6rem',
                fontSize: '0.9rem',
                boxShadow: '0 2px 6px rgba(2, 132, 199, 0.25)',
                transition: 'all 0.15s ease'
              }}
            >
              <Icons.Receipt size={18} />
              <span>{isPrinting === 'bill' ? 'Printing...' : 'Test Inbuilt Bill'}</span>
            </button>
          </div>
        </div>
      </div>

      {/* Operational Information Guide */}
      <div style={{
        backgroundColor: '#ffffff',
        border: '1px solid #e2e8f0',
        borderRadius: '16px',
        padding: '1.5rem',
        boxShadow: '0 2px 6px rgba(0,0,0,0.02)'
      }}>
        <h3 style={{ margin: '0 0 1rem 0', fontSize: '1rem', fontWeight: 700, color: '#0f172a', display: 'flex', alignItems: 'center', gap: '0.5rem' }}>
          <Icons.Info size={18} color="#2563eb" />
          <span>Automatic Printing Workflow</span>
        </h3>
        
        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(260px, 1fr))', gap: '1.25rem' }}>
          <div style={{ backgroundColor: '#f8fafc', padding: '1rem', borderRadius: '12px', border: '1px solid #f1f5f9' }}>
            <div style={{ fontWeight: 700, fontSize: '0.875rem', color: '#1e293b', marginBottom: '0.35rem', display: 'flex', alignItems: 'center', gap: '0.4rem' }}>
              <Icons.Utensils size={15} color="#d97706" />
              Kitchen Order Tickets (KOT)
            </div>
            <p style={{ margin: 0, fontSize: '0.8rem', color: '#64748b', lineHeight: 1.5 }}>
              Orders placed from tables or quick orders automatically send KOT slips to this printer with dish names, variants, quantities, and kitchen notes.
            </p>
          </div>

          <div style={{ backgroundColor: '#f8fafc', padding: '1rem', borderRadius: '12px', border: '1px solid #f1f5f9' }}>
            <div style={{ fontWeight: 700, fontSize: '0.875rem', color: '#1e293b', marginBottom: '0.35rem', display: 'flex', alignItems: 'center', gap: '0.4rem' }}>
              <Icons.Receipt size={15} color="#0284c7" />
              Customer Billing Invoices
            </div>
            <p style={{ margin: 0, fontSize: '0.8rem', color: '#64748b', lineHeight: 1.5 }}>
              Upon settling an order or completing checkout, complete tax invoices print formatted with store headers, GST details, items breakdown, and custom footer.
            </p>
          </div>

          <div style={{ backgroundColor: '#f8fafc', padding: '1rem', borderRadius: '12px', border: '1px solid #f1f5f9' }}>
            <div style={{ fontWeight: 700, fontSize: '0.875rem', color: '#1e293b', marginBottom: '0.35rem', display: 'flex', alignItems: 'center', gap: '0.4rem' }}>
              <Icons.CheckCircle size={15} color="#16a34a" />
              Zero Configuration
            </div>
            <p style={{ margin: 0, fontSize: '0.8rem', color: '#64748b', lineHeight: 1.5 }}>
              The printer is hardware-bound to the Android OS layer. Simply ensure 58mm thermal paper roll is loaded correctly in the top chamber.
            </p>
          </div>
        </div>
      </div>
    </div>
  );
}
