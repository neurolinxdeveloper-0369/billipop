import React, { useState } from 'react';
import * as Icons from 'lucide-react';
import { type DishImageLike, resolveDishImageUrl } from '../../utils/dishImage';

interface DishImageProps {
  dish?: DishImageLike | null;
  src?: string | null;
  alt: string;
  size?: 'thumb' | 'sm' | 'md' | 'card' | 'menu' | 'preview';
  style?: React.CSSProperties;
}

const SIZE_STYLES: Record<NonNullable<DishImageProps['size']>, { container: React.CSSProperties; compact: boolean }> = {
  thumb: {
    container: { width: '40px', height: '40px', borderRadius: '8px', flexShrink: 0 },
    compact: true,
  },
  sm: {
    container: { width: '52px', height: '52px', borderRadius: '8px', flexShrink: 0 },
    compact: true,
  },
  md: {
    container: { width: '100%', maxWidth: '220px', aspectRatio: '4 / 3', borderRadius: '10px' },
    compact: false,
  },
  card: {
    container: { width: '100%', height: '140px', borderRadius: '12px', flexShrink: 0 },
    compact: false,
  },
  menu: {
    container: { width: '100%', height: '180px', borderRadius: '0px', flexShrink: 0 },
    compact: false,
  },
  preview: {
    container: { width: '120px', height: '90px', borderRadius: '10px', flexShrink: 0 },
    compact: false,
  },
};

export const DishImage: React.FC<DishImageProps> = ({ dish, src, alt, size = 'thumb', style }) => {
  const resolved = resolveDishImageUrl(src ?? dish ?? null);
  const [erroredSrc, setErroredSrc] = useState<string | null>(null);
  const errored = Boolean(resolved && erroredSrc === resolved);

  const preset = SIZE_STYLES[size];
  const baseStyle: React.CSSProperties = {
    ...preset.container,
    backgroundColor: '#f8fafc',
    border: '1px solid #e2e8f0',
    overflow: 'hidden',
    display: 'flex',
    alignItems: 'center',
    justifyContent: 'center',
    position: 'relative',
    ...style,
  };

  if (!resolved || errored) {
    return (
      <div
        role="img"
        aria-label={`${alt} — Image not available`}
        title="Image not available"
        style={baseStyle}
      >
        {preset.compact ? (
          <Icons.ImageOff size={16} color="#94a3b8" />
        ) : (
          <div style={{ display: 'flex', flexDirection: 'column', alignItems: 'center', gap: '0.3rem', padding: '0.5rem', textAlign: 'center' }}>
            <Icons.ImageOff size={size === 'preview' ? 20 : 26} color="#94a3b8" />
            <span style={{ fontSize: size === 'preview' ? '0.68rem' : '0.74rem', fontWeight: 600, color: '#64748b' }}>
              Image not available
            </span>
          </div>
        )}
      </div>
    );
  }

  return (
    <div style={baseStyle}>
      <img
        src={resolved}
        alt={alt}
        loading="lazy"
        decoding="async"
        onError={() => setErroredSrc(resolved)}
        style={{ width: '100%', height: '100%', objectFit: 'cover', display: 'block' }}
      />
    </div>
  );
};

export default DishImage;
