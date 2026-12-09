const configuredBaseUrl = import.meta.env.VITE_API_BASE_URL?.trim().replace(/\/+$/, '');
export const PRIMARY_API_URL = 'https://api.rollintechno.in';
export const FALLBACK_API_URL = 'https://erp-api.neurolinx.in';

export const API_BASE_URL = configuredBaseUrl || (import.meta.env.DEV ? '/api' : PRIMARY_API_URL);

const apiRoot = API_BASE_URL.endsWith('/api') ? API_BASE_URL : `${API_BASE_URL}/api`;

const resolveApiUrl = (url: string, baseUrl: string = apiRoot) => {
  const root = baseUrl.endsWith('/api') ? baseUrl : `${baseUrl}/api`;
  const apiPath = url.replace(/^https?:\/\/(?:api\.rollintechno\.in|erp-api\.neurolinx\.in)(?=\/|$)/i, '');
  if (apiPath === '/api' || apiPath.startsWith('/api/') || apiPath.startsWith('/api?')) {
    return `${root}${apiPath.slice(4)}`;
  }
  if (url.startsWith('/')) {
    return `${root}${url.startsWith('/api') ? url.slice(4) : url}`;
  }
  return url;
};

export const apiFetch = async (url: string, options: RequestInit = {}) => {
  const primaryUrl = resolveApiUrl(url, apiRoot);
  const canFailOver = ['GET', 'HEAD'].includes((options.method || 'GET').toUpperCase());

  let token = localStorage.getItem('token');
  
  const headers = new Headers(options.headers || {});
  if (token) {
    headers.set('Authorization', `Bearer ${token}`);
  }
  
  const branchId = localStorage.getItem('activeBranchId');
  if (branchId && branchId !== 'global') {
    headers.set('X-Branch-Id', branchId);
  }

  let res: Response;
  try {
    res = await fetch(primaryUrl, { ...options, headers });
  } catch (netErr) {
    if (!canFailOver) throw netErr;
    // If primary host failed with network error, attempt fallback host
    const fallbackRoot = primaryUrl.includes('rollintechno.in') ? FALLBACK_API_URL : PRIMARY_API_URL;
    const fallbackUrl = resolveApiUrl(url, fallbackRoot);
    try {
      res = await fetch(fallbackUrl, { ...options, headers });
    } catch {
      throw netErr;
    }
  }

  // If server responded with Gateway 502/503/504 error, attempt failover host
  if (canFailOver && [502, 503, 504].includes(res.status)) {
    const fallbackRoot = primaryUrl.includes('rollintechno.in') ? FALLBACK_API_URL : PRIMARY_API_URL;
    const fallbackUrl = resolveApiUrl(url, fallbackRoot);
    try {
      const fallbackRes = await fetch(fallbackUrl, { ...options, headers });
      if (fallbackRes.ok || (fallbackRes.status !== 502 && fallbackRes.status !== 503)) {
        res = fallbackRes;
      }
    } catch (ignored) {}
  }
  
  const isPublicEndpoint = primaryUrl.includes('/api/auth/') || primaryUrl.includes('/public/') || primaryUrl.includes('/customer-menu');
  const contentType = res.headers.get('content-type') || '';
  let isAppLevelForbidden = false;
  if (res.status === 403 && contentType.includes('application/json')) {
    try {
      const cloned = await res.clone().json();
      if (cloned && typeof cloned.message === 'string' && cloned.message.length > 0) {
        isAppLevelForbidden = true;
      }
    } catch {
      // Ignore parse error
    }
  }

  if ((res.status === 401 || (canFailOver && res.status === 403 && !isAppLevelForbidden)) && token && !isPublicEndpoint) {
    const refreshToken = localStorage.getItem('refreshToken');
    if (refreshToken) {
      const refreshRes = await fetch(resolveApiUrl('/api/auth/refresh'), {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ refreshToken })
      });
      if (refreshRes.ok) {
        const data = await refreshRes.json();
        localStorage.setItem('token', data.token);
        headers.set('Authorization', `Bearer ${data.token}`);
        // Retry original request
        res = await fetch(primaryUrl, { ...options, headers }); 
      } else {
        localStorage.clear();
        window.location.href = '/';
      }
    } else {
      localStorage.clear();
      window.location.href = '/';
    }
  }
  return res;
};

export interface InventoryPermissionInfo {
  username: string;
  role: string;
  permissions: string[];
}

export const fetchInventoryPermissions = async (): Promise<InventoryPermissionInfo> => {
  try {
    const res = await apiFetch('/api/inventory/controls/permissions');
    if (res.ok) {
      return await res.json();
    }
  } catch {
    // Fallback below
  }
  return {
    username: localStorage.getItem('username') || '',
    role: localStorage.getItem('role') || '',
    permissions: [],
  };
};

export const makeIdempotencyKey = (prefix: string): string => {
  const rand = typeof crypto !== 'undefined' && crypto.randomUUID
    ? crypto.randomUUID()
    : `${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;
  return `${prefix}-${rand}`;
};
