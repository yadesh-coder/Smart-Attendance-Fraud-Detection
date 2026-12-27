import React from 'react';

/**
 * Lightweight inline SVG flowing electric-lime mathematical wireframe waves.
 * Pure vector geometry (no images, no faces, pointer-events-none, aria-hidden).
 */
export const WireframeTerrain = ({
  className = '',
  opacity = 0.4,
  variant = 'corner',
  preserveAspectRatio,
}) => {
  const paths = [];
  const count = variant === 'hero' ? 16 : 10;
  const width = variant === 'wide' ? 920 : 680;
  const height = variant === 'hero' || variant === 'wide' ? 380 : 240;

  for (let i = 0; i < count; i++) {
    const t = i / (count - 1);
    const yBase =
      variant === 'hero' || variant === 'wide' ? 86 + t * 242 : 52 + t * 172;
    const amp =
      variant === 'hero' || variant === 'wide'
        ? 44 + Math.sin(t * Math.PI) * 34
        : 26 + Math.sin(t * Math.PI) * 20;
    const phase = i * 0.32;
    let d = '';
    const steps = 44;
    for (let s = 0; s <= steps; s++) {
      const u = s / steps;
      const x = -16 + u * (width + 32);
      const env = Math.sin(u * Math.PI);
      const y =
        yBase -
        Math.sin(u * Math.PI * 2.4 + phase) * amp * (0.45 + 0.55 * env) -
        Math.cos(u * Math.PI * 1.15 - phase * 0.7) * (amp * 0.34);
      d += `${s === 0 ? 'M' : ' L'}${x.toFixed(1)} ${y.toFixed(1)}`;
    }
    const strokeOpacity = (0.16 + Math.sin(t * Math.PI) * 0.74).toFixed(2);
    const strokeWidth = i % 4 === 0 ? '1.2' : '0.85';
    paths.push(
      <path
        key={`w-${i}`}
        d={d}
        stroke="#D4FF00"
        strokeWidth={strokeWidth}
        strokeOpacity={strokeOpacity}
      />
    );
  }

  const ribs = [];
  const ribCount = variant === 'wide' ? 12 : variant === 'hero' ? 9 : 6;
  for (let r = 0; r < ribCount; r++) {
    const u = (r + 0.5) / ribCount;
    const x1 = u * width;
    const x2 = width * 0.52 + (u - 0.5) * width * 0.82;
    ribs.push(
      <line
        key={`r-${r}`}
        x1={x1.toFixed(1)}
        y1={height}
        x2={x2.toFixed(1)}
        y2={variant === 'hero' || variant === 'wide' ? 24 : 18}
        stroke="#D4FF00"
        strokeWidth="0.65"
        strokeOpacity="0.14"
      />
    );
  }

  const par =
    preserveAspectRatio ||
    (variant === 'wide'
      ? 'xMidYMax slice'
      : variant === 'hero'
      ? 'xMidYMid slice'
      : 'xMaxYMax slice');

  return (
    <svg
      viewBox={`0 0 ${width} ${height}`}
      fill="none"
      xmlns="http://www.w3.org/2000/svg"
      aria-hidden="true"
      preserveAspectRatio={par}
      style={{ opacity }}
      className={`pointer-events-none select-none ${className}`}
    >
      <g>{ribs}</g>
      <g>{paths}</g>
      {(variant === 'hero' || variant === 'wide') && (
        <g>
          <circle
            cx={variant === 'wide' ? 290 : 212}
            cy="146"
            r="3"
            fill="#D4FF00"
            fillOpacity="0.92"
          />
          <circle
            cx={variant === 'wide' ? 290 : 212}
            cy="146"
            r="9"
            stroke="#D4FF00"
            strokeOpacity="0.28"
            strokeWidth="1"
          />
          <circle
            cx={variant === 'wide' ? 650 : 486}
            cy="196"
            r="2.5"
            fill="#D4FF00"
            fillOpacity="0.82"
          />
          <circle
            cx={variant === 'wide' ? 650 : 486}
            cy="196"
            r="7.5"
            stroke="#D4FF00"
            strokeOpacity="0.24"
            strokeWidth="0.9"
          />
          <circle
            cx={variant === 'wide' ? 500 : 378}
            cy="108"
            r="2"
            fill="#D4FF00"
            fillOpacity="0.68"
          />
        </g>
      )}
    </svg>
  );
};
