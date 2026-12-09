import { apiFetch } from '../api';

export interface SavedPosOrder {
  id: number;
  orderNumber: string;
  status: 'Parked' | 'Completed';
  tableStatus: string | null;
  createdAt: string;
  completedAt: string | null;
  totalAmount: number;
  taxApplied: number;
  discountApplied: number;
  cgstApplied: number;
  sgstApplied: number;
  paymentMethod: string | null;
  items: { dishName: string; quantity: number; price: number }[];
}

export const roundMoney = (value: number) => Math.round((value + Number.EPSILON) * 100) / 100;

export const getPosRegister = () => localStorage.getItem('pos_register_code') || 'MAIN';

export async function savePosOrder(
  payload: Record<string, unknown> & { orderNumber: string; status: SavedPosOrder['status'] },
): Promise<SavedPosOrder> {
  const response = await apiFetch('/api/pos/orders', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ ...payload, registerCode: getPosRegister() }),
  }).catch(() => {
    throw new Error('Could not confirm the save. Your cart is still open. Retry this bill.');
  });

  const result = await response.json().catch(() => null);
  if (!response.ok || response.status !== 200 || !result || result.orderNumber !== payload.orderNumber
      || result.status !== payload.status || !Number.isSafeInteger(result.id) || result.id <= 0
      || ![result.totalAmount, result.taxApplied, result.discountApplied, result.cgstApplied, result.sgstApplied].every(Number.isFinite)
      || !Array.isArray(result.items) || !result.items.length
      || (payload.tableId != null && typeof result.tableStatus !== 'string')) {
    throw new Error(result?.message || 'Could not confirm the save. Your cart is still open. Retry this bill.');
  }
  return result;
}
