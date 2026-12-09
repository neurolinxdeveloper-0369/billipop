/**
 * Centralized Date, Time, and Revenue calculation utilities for BilliPoP POS.
 * Ensures consistent Asia/Kolkata (IST) display, proper AM/PM formatting,
 * accurate UTC parsing across web and Android devices, and strict daily revenue reset.
 */

export const IST_TIMEZONE = 'Asia/Kolkata';

/**
 * Parses any date/timestamp input into a JavaScript Date object.
 * When encountering ISO timestamps without a timezone offset (e.g. "2026-11-25T10:48:00"),
 * it treats them as UTC timestamps (as emitted by the backend) by appending 'Z',
 * preventing the browser from misinterpreting UTC as local time.
 */
export function parseUtcDate(input: any): Date | null {
  if (input === null || input === undefined || input === '') {
    return null;
  }
  if (input instanceof Date) {
    return isNaN(input.getTime()) ? null : input;
  }
  if (typeof input === 'number') {
    const d = new Date(input);
    return isNaN(d.getTime()) ? null : d;
  }

  // Handle Jackson array serialization e.g. [year, month, day, hour, min, sec]
  if (Array.isArray(input)) {
    if (input.length >= 3) {
      const year = Number(input[0]);
      const month = Number(input[1]) - 1;
      const day = Number(input[2]);
      const hour = Number(input[3] || 0);
      const min = Number(input[4] || 0);
      const sec = Number(input[5] || 0);
      const d = new Date(Date.UTC(year, month, day, hour, min, sec));
      return isNaN(d.getTime()) ? null : d;
    }
    return null;
  }

  let str = String(input).trim();
  if (!str) return null;

  // Handle "Today, hh:mm AM/PM" or "Today hh:mm"
  if (str.toLowerCase().startsWith('today')) {
    const timeMatch = str.match(/(\d{1,2}):(\d{2})(?::(\d{2}))?\s*(am|pm)?/i);
    if (timeMatch) {
      let hour = parseInt(timeMatch[1], 10);
      const min = parseInt(timeMatch[2], 10);
      const sec = timeMatch[3] ? parseInt(timeMatch[3], 10) : 0;
      const meridiem = (timeMatch[4] || '').toUpperCase();
      if (meridiem === 'PM' && hour < 12) hour += 12;
      if (meridiem === 'AM' && hour === 12) hour = 0;
      const todayStr = getTodayISTDateString();
      const [y, m, d] = todayStr.split('-').map(Number);
      const utcMs = Date.UTC(y, m - 1, d, hour, min, sec) - (5.5 * 3600 * 1000);
      return new Date(utcMs);
    }
  }

  // Handle "Yesterday, hh:mm AM/PM"
  if (str.toLowerCase().startsWith('yesterday')) {
    const timeMatch = str.match(/(\d{1,2}):(\d{2})(?::(\d{2}))?\s*(am|pm)?/i);
    if (timeMatch) {
      let hour = parseInt(timeMatch[1], 10);
      const min = parseInt(timeMatch[2], 10);
      const sec = timeMatch[3] ? parseInt(timeMatch[3], 10) : 0;
      const meridiem = (timeMatch[4] || '').toUpperCase();
      if (meridiem === 'PM' && hour < 12) hour += 12;
      if (meridiem === 'AM' && hour === 12) hour = 0;
      const yestStr = getYesterdayISTDateString();
      const [y, m, d] = yestStr.split('-').map(Number);
      const utcMs = Date.UTC(y, m - 1, d, hour, min, sec) - (5.5 * 3600 * 1000);
      return new Date(utcMs);
    }
  }

  // If already an ISO string without timezone (e.g. "2026-11-25T10:48:00" or "2026-11-25 10:48:00.123")
  if (/^\d{4}-\d{2}-\d{2}[T ]\d{2}:\d{2}(:\d{2}(\.\d+)?)?$/.test(str)) {
    str = str.replace(' ', 'T') + 'Z';
  }

  const d = new Date(str);
  return isNaN(d.getTime()) ? null : d;
}

/**
 * Format time in India Standard Time with 12-hour AM/PM (e.g. "04:18 PM").
 */
export function formatISTTime(input: any): string {
  const d = parseUtcDate(input);
  if (!d) return '--:--';
  const formatter = new Intl.DateTimeFormat('en-US', {
    timeZone: IST_TIMEZONE,
    hour: '2-digit',
    minute: '2-digit',
    hour12: true
  });
  return formatter.format(d);
}

/**
 * Returns the date as YYYY-MM-DD in India Standard Time.
 */
export function getISTDateString(input: any): string {
  const d = parseUtcDate(input);
  if (!d) return '';
  const formatter = new Intl.DateTimeFormat('en-CA', {
    timeZone: IST_TIMEZONE,
    year: 'numeric',
    month: '2-digit',
    day: '2-digit'
  });
  return formatter.format(d);
}

/**
 * Returns today's date as YYYY-MM-DD in India Standard Time.
 */
export function getTodayISTDateString(): string {
  return getISTDateString(new Date());
}

/**
 * Returns yesterday's date as YYYY-MM-DD in India Standard Time.
 */
export function getYesterdayISTDateString(): string {
  const now = new Date();
  // Subtract 24 hours from current time
  const yesterday = new Date(now.getTime() - 24 * 60 * 60 * 1000);
  return getISTDateString(yesterday);
}

/**
 * Checks whether an order timestamp belongs to "Today" in India Standard Time (Asia/Kolkata).
 * At midnight (12:00 AM IST), this immediately returns false for all orders from previous days.
 */
export function isTodayIST(input: any): boolean {
  if (!input) return false;
  const orderDateStr = getISTDateString(input);
  if (!orderDateStr) return false;
  return orderDateStr === getTodayISTDateString();
}

/**
 * Checks whether an order timestamp belongs to "Yesterday" in India Standard Time.
 */
export function isYesterdayIST(input: any): boolean {
  if (!input) return false;
  const orderDateStr = getISTDateString(input);
  if (!orderDateStr) return false;
  return orderDateStr === getYesterdayISTDateString();
}

/**
 * Checks whether an order timestamp falls within the current Monday-Sunday week in IST.
 */
export function isThisWeekIST(input: any): boolean {
  const d = parseUtcDate(input);
  if (!d) return false;

  const todayStr = getTodayISTDateString();
  const [tY, tM, tD] = todayStr.split('-').map(Number);
  
  // Construct current date in IST reference
  const currentIst = new Date(Date.UTC(tY, tM - 1, tD));
  const dayOfWeek = (currentIst.getUTCDay() + 6) % 7; // 0=Mon, 6=Sun
  
  const mondayIst = new Date(currentIst.getTime() - dayOfWeek * 24 * 60 * 60 * 1000);
  const sundayIst = new Date(mondayIst.getTime() + 6 * 24 * 60 * 60 * 1000);

  const orderStr = getISTDateString(d);
  if (!orderStr) return false;
  const [oY, oM, oD] = orderStr.split('-').map(Number);
  const orderIst = new Date(Date.UTC(oY, oM - 1, oD));

  return orderIst >= mondayIst && orderIst <= sundayIst;
}

/**
 * Checks whether an order timestamp falls within the current month in IST.
 */
export function isThisMonthIST(input: any): boolean {
  const orderStr = getISTDateString(input);
  if (!orderStr) return false;
  const todayStr = getTodayISTDateString();
  return orderStr.substring(0, 7) === todayStr.substring(0, 7);
}

/**
 * Human-readable IST date & time for Recent Orders & lists (e.g. "Today, 04:18 PM" or "25 Nov, 04:18 PM").
 */
export function formatISTDateTime(input: any): string {
  const d = parseUtcDate(input);
  if (!d) return 'Today';

  const timeStr = formatISTTime(d);
  const orderDateStr = getISTDateString(d);
  const todayDateStr = getTodayISTDateString();
  const yesterdayDateStr = getYesterdayISTDateString();

  if (orderDateStr === todayDateStr) {
    return `Today, ${timeStr}`;
  } else if (orderDateStr === yesterdayDateStr) {
    return `Yesterday, ${timeStr}`;
  } else {
    const dayMonthFormatter = new Intl.DateTimeFormat('en-IN', {
      timeZone: IST_TIMEZONE,
      day: '2-digit',
      month: 'short'
    });
    return `${dayMonthFormatter.format(d)}, ${timeStr}`;
  }
}

/**
 * Formal receipt date & time format for 58mm thermal bills & invoices (e.g. "25/11/2026, 04:18 PM").
 */
export function formatISTReceiptDateTime(input: any): string {
  const d = parseUtcDate(input);
  if (!d) return formatISTReceiptDateTime(new Date());

  const fullFormatter = new Intl.DateTimeFormat('en-IN', {
    timeZone: IST_TIMEZONE,
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    hour12: true
  });
  return fullFormatter.format(d);
}

/**
 * Returns the hour of the day (0-23) in Asia/Kolkata timezone.
 */
export function getISTHour(input: any): number {
  const d = parseUtcDate(input);
  if (!d) return 0;
  const formatter = new Intl.DateTimeFormat('en-US', {
    timeZone: IST_TIMEZONE,
    hour: 'numeric',
    hour12: false
  });
  return parseInt(formatter.format(d), 10) || 0;
}

/**
 * Calculates elapsed minutes from the order timestamp in IST.
 * Accurately parses UTC timestamps, preventing false +330 min elapsed offsets.
 */
export function getElapsedMinutesIST(input: any): number {
  const d = parseUtcDate(input);
  if (!d) return 0;
  return Math.max(0, Math.floor((Date.now() - d.getTime()) / 60000));
}

/**
 * Strict Revenue Eligibility Rule:
 * Only eligible completed and paid transactions should contribute to revenue.
 * Excludes:
 * - Parked orders
 * - Pending orders
 * - Unpaid orders
 * - Cancelled orders
 * - Voided orders
 * - Unwanted Monday test orders (#260001 - #260009)
 */
export function isEligibleRevenueOrder(order: any): boolean {
  if (!order) return false;
  if (isUnwantedTestOrder(order)) return false;
  const status = String(order.status || '').trim().toLowerCase();
  if (status !== 'completed') {
    return false;
  }
  const payMethod = String(order.paymentMethod || '').trim().toLowerCase();
  if (!payMethod || payMethod === 'unpaid' || payMethod === 'null' || payMethod === 'none') {
    return false;
  }
  const amount = Number(order.totalAmount || order.amount || 0);
  if (isNaN(amount) || amount <= 0) {
    return false;
  }
  return true;
}

/**
 * Checks if an order is an unwanted test order (#260001 - #260009, or Monday 23/11/2026 test order).
 */
export function isUnwantedTestOrder(order: any): boolean {
  if (!order) return false;

  const rawId = String(
    order.orderNumber ||
    order.order_number ||
    order.invoiceNumber ||
    order.invoice_number ||
    order.billNo ||
    order.billNumber ||
    order.orderNo ||
    order.orderId ||
    order.id ||
    ''
  ).trim();
  const cleanId = rawId.replace(/^#/, '').trim();

  if (
    cleanId.startsWith('26000') ||
    cleanId.includes('26000') ||
    /^26000[1-9]$/.test(cleanId) ||
    ['260001', '260002', '260003', '260004', '260005', '260006', '260007', '260008', '260009'].includes(cleanId)
  ) {
    return true;
  }

  const rawDate = order.createdAt || order.created_at || order.date || order.orderDate || order.timestamp || order.isoDate;
  if (rawDate) {
    const istDate = getISTDateString(rawDate);
    if (istDate === '2026-11-23') {
      return true;
    }
    const rawStr = String(rawDate);
    if (rawStr.includes('2026-11-23') || rawStr.includes('23/11/2026') || rawStr.includes('23-11-2026')) {
      return true;
    }
  }

  return false;
}

/**
 * Automatically purges unwanted Monday test orders from browser local storage caches.
 */
export function purgeUnwantedOrdersFromStorage(): void {
  try {
    if (typeof window === 'undefined' || !window.localStorage) return;
    const keysToClean = ['pos_recent_orders', 'pos_active_table_orders', 'restaurant_orders', 'offline_orders', 'allOrders', 'orders'];
    for (const key of keysToClean) {
      const data = localStorage.getItem(key);
      if (data) {
        try {
          const parsed = JSON.parse(data);
          if (parsed && typeof parsed === 'object') {
            if (Array.isArray(parsed)) {
              const cleaned = parsed.filter(o => !isUnwantedTestOrder(o));
              if (cleaned.length !== parsed.length) {
                localStorage.setItem(key, JSON.stringify(cleaned));
              }
            } else {
              let modified = false;
              const copy = { ...parsed };
              for (const [k, v] of Object.entries(copy)) {
                if (isUnwantedTestOrder(v)) {
                  delete copy[k];
                  modified = true;
                }
              }
              if (modified) {
                localStorage.setItem(key, JSON.stringify(copy));
              }
            }
          }
        } catch (e) {}
      }
    }
  } catch (e) {}
}

if (typeof window !== 'undefined') {
  purgeUnwantedOrdersFromStorage();
}
