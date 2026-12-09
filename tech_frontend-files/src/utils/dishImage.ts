import { API_BASE_URL } from '../api';

export type DishImageSource =
  | 'OWNER_UPLOADED'
  | 'EXISTING_VERIFIED'
  | 'CURATED_VERIFIED'
  | 'IMAGE_SEARCH_CONFIRMED'
  | 'NONE'
  | string;

export type DishImageVerificationStatus =
  | 'VERIFIED'
  | 'NEEDS_REVIEW'
  | 'SUGGESTED_UNCONFIRMED'
  | 'BROKEN_URL'
  | 'MISSING'
  | 'UNVERIFIED'
  | string;

export interface DishImageLike {
  imageUrl?: string | null;
  imageBase64?: string | null;
  imageVerificationStatus?: DishImageVerificationStatus | null;
  imageSource?: DishImageSource | null;
}

export const ALLOWED_IMAGE_MIME_TYPES = ['image/jpeg', 'image/png', 'image/webp'];
export const MAX_DISH_IMAGE_SIZE_BYTES = 5 * 1024 * 1024;

export function isValidDishImageRef(raw?: string | null): boolean {
  if (!raw) return false;
  const t = raw.trim();
  if (!t || t === 'null' || t === 'undefined') return false;
  if (t.startsWith('/api/public/dish-images/')) return true;
  if (t.startsWith('blob:')) return true;
  if (/^data:image\/(jpeg|jpg|png|webp);base64,[A-Za-z0-9+/=]{32,}$/i.test(t)) return true;
  if (t.startsWith('https://')) return true;
  return false;
}

export function resolveDishImageUrl(input?: DishImageLike | string | null): string | null {
  if (!input) return null;
  if (typeof input !== 'string') {
    if (input.imageVerificationStatus === 'MISSING' || input.imageVerificationStatus === 'BROKEN_URL') {
      return null;
    }
    const candidate = isValidDishImageRef(input.imageUrl)
      ? input.imageUrl!.trim()
      : isValidDishImageRef(input.imageBase64)
      ? input.imageBase64!.trim()
      : null;
    if (!candidate) return null;
    return normalizeApiImagePath(candidate);
  }
  const trimmed = input.trim();
  if (!isValidDishImageRef(trimmed)) return null;
  return normalizeApiImagePath(trimmed);
}

function normalizeApiImagePath(candidate: string): string {
  if (candidate.startsWith('/api/')) {
    const cleanBase = API_BASE_URL.endsWith('/api')
      ? API_BASE_URL.slice(0, -4)
      : API_BASE_URL.replace(/\/+$/, '');
    return `${cleanBase}${candidate}`;
  }
  return candidate;
}

export function formatImageStatusMeta(
  status?: DishImageVerificationStatus | null,
  source?: DishImageSource | null
): { label: string; bg: string; color: string; border: string } {
  if (status === 'VERIFIED') {
    if (source === 'OWNER_UPLOADED') {
      return { label: 'Owner Uploaded', bg: '#dcfce7', color: '#15803d', border: '#86efac' };
    }
    return { label: 'Verified Photo', bg: '#dbeafe', color: '#1d4ed8', border: '#93c5fd' };
  }
  if (status === 'BROKEN_URL') {
    return { label: 'Broken URL', bg: '#fee2e2', color: '#b91c1c', border: '#fca5a5' };
  }
  if (status === 'NEEDS_REVIEW') {
    return { label: 'Needs Review', bg: '#fef3c7', color: '#b45309', border: '#fde68a' };
  }
  return { label: 'Image not available', bg: '#f1f5f9', color: '#475569', border: '#cbd5e1' };
}

export function validateUploadImageFile(file: File): string | null {
  if (!ALLOWED_IMAGE_MIME_TYPES.includes(file.type.toLowerCase())) {
    return 'Unsupported image format. Please choose a JPEG, PNG, or WebP file.';
  }
  if (file.size <= 0) {
    return 'Selected image file is empty.';
  }
  if (file.size > MAX_DISH_IMAGE_SIZE_BYTES) {
    return 'Image file exceeds the 5 MB upload limit.';
  }
  return null;
}
