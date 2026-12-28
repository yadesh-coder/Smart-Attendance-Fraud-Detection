/**
 * Lightweight, per-user, in-memory query cache with request deduplication
 * and prefix-based invalidation.
 *
 * Security guarantees:
 * - In-memory only (never persisted to localStorage/sessionStorage).
 * - Scoped by authenticated user id + role (never includes raw JWTs).
 * - Hard blocklist prevents caching sensitive endpoints (auth, face, device,
 *   location, QR tokens, attendance codes, verification decisions, live sessions).
 * - Cleared automatically on logout and user account changes.
 */

export const CACHE_TTL = {
  PROFILE: 2 * 60 * 1000,       // 2 minutes
  DEPARTMENTS: 5 * 60 * 1000,   // 5 minutes
  SUBJECTS: 2 * 60 * 1000,      // 2 minutes
  LIST: 30 * 1000,              // 30 seconds
  DASHBOARD: 20 * 1000,         // 20 seconds
  HISTORY: 20 * 1000,           // 20 seconds
  REPORTS: 30 * 1000,           // 30 seconds
  ANALYTICS: 30 * 1000,         // 30 seconds
  FRAUD: 15 * 1000,             // 15 seconds
  SETTINGS: 60 * 1000,          // 60 seconds
  SESSIONS_LIST: 15 * 1000,     // 15 seconds (list metadata only)
};

const NEVER_CACHE_PATTERNS = [
  '/api/auth/',
  '/api/health',
  '/api/ready',
  '/api/student/face/',
  '/api/student/device/',
  '/api/student/location/',
  '/api/student/attendance/verify-',
  '/api/student/attendance/evaluate',
  '/api/student/attendance/live-sessions',
  '/api/fraud/assessments/',
  '/api/ml/',
];

const MAX_CACHE_ENTRIES = 150;
const cache = new Map();
const inFlight = new Map();
let activeUserScope = 'anon';

export function setCacheUserScope(user) {
  const nextScope = user
    ? `${user.id || user.userId || user.email || 'u'}:${user.role || 'r'}`
    : 'anon';
  if (nextScope !== activeUserScope) {
    // User changed: isolate strictly by wiping prior user's cached responses.
    clearQueryCache();
    activeUserScope = nextScope;
  }
}

export function getCacheUserScope() {
  if (activeUserScope !== 'anon') return activeUserScope;
  try {
    const raw = typeof localStorage !== 'undefined' ? localStorage.getItem('smart_attendance_user') : null;
    if (raw) {
      const parsed = JSON.parse(raw);
      if (parsed && (parsed.id || parsed.userId || parsed.email)) {
        activeUserScope = `${parsed.id || parsed.userId || parsed.email}:${parsed.role || 'r'}`;
        return activeUserScope;
      }
    }
  } catch {}
  return 'anon';
}

export function isCacheableEndpoint(endpoint) {
  const clean = String(endpoint || '').split('?')[0];
  if (NEVER_CACHE_PATTERNS.some((p) => clean.startsWith(p))) {
    return false;
  }
  // Never cache individual faculty session details (contain QR token / attendance code) or live participants.
  if (/^\/api\/faculty\/attendance\/sessions\/[^/]+/.test(clean)) {
    return false;
  }
  return true;
}

function makeKey(endpoint) {
  return `${getCacheUserScope()}::${endpoint}`;
}

export function getCachedEntry(endpoint) {
  if (!isCacheableEndpoint(endpoint)) return null;
  const key = makeKey(endpoint);
  const entry = cache.get(key);
  if (!entry) return null;
  return entry;
}

export function setCachedEntry(endpoint, data, staleTimeMs) {
  if (!isCacheableEndpoint(endpoint)) return;
  if (cache.size >= MAX_CACHE_ENTRIES) {
    const oldestKey = cache.keys().next().value;
    if (oldestKey) cache.delete(oldestKey);
  }
  cache.set(makeKey(endpoint), {
    data,
    updatedAt: Date.now(),
    staleTimeMs: Math.max(0, staleTimeMs || 0),
  });
}

export function getInFlight(endpoint) {
  return inFlight.get(makeKey(endpoint)) || null;
}

export function setInFlight(endpoint, promise) {
  const key = makeKey(endpoint);
  inFlight.set(key, promise);
  promise.finally(() => {
    if (inFlight.get(key) === promise) {
      inFlight.delete(key);
    }
  });
  return promise;
}

export function invalidateCachePrefixes(prefixes = []) {
  if (!Array.isArray(prefixes) || prefixes.length === 0) return;
  const scopePrefix = `${getCacheUserScope()}::`;
  for (const key of Array.from(cache.keys())) {
    if (!key.startsWith(scopePrefix)) continue;
    const ep = key.slice(scopePrefix.length);
    if (prefixes.some((p) => ep.startsWith(p))) {
      cache.delete(key);
    }
  }
}

export function clearQueryCache() {
  cache.clear();
  inFlight.clear();
}
