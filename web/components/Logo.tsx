// The One For Many mark: three small dots (your accounts) joined to one ring (the hub).
export function Logo({ size = 40 }: { size?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 48 48" role="img" aria-label="One For Many">
      <rect width="48" height="48" rx="12" fill="var(--brand)" />
      <path d="M24 26 L12 14 M24 26 L24 11 M24 26 L36 14" stroke="#fff" strokeWidth="2.4" strokeLinecap="round" opacity=".75" />
      <circle cx="12" cy="13" r="4" fill="#fff" />
      <circle cx="24" cy="10" r="4" fill="#fff" />
      <circle cx="36" cy="13" r="4" fill="#fff" />
      <circle cx="24" cy="31" r="8" fill="none" stroke="#fff" strokeWidth="3.2" />
    </svg>
  );
}

// A plain, generic mark for the app asking for access (we don't draw other companies' logos).
export function ClientMark({ name, size = 40 }: { name: string; size?: number }) {
  const letter = (name.trim()[0] ?? "?").toUpperCase();
  return (
    <svg width={size} height={size} viewBox="0 0 48 48" role="img" aria-label={name}>
      <rect width="48" height="48" rx="12" fill="var(--surface-2)" stroke="var(--line)" />
      <text x="24" y="31" textAnchor="middle" fontSize="22" fontWeight="600" fill="var(--ink)">
        {letter}
      </text>
    </svg>
  );
}
