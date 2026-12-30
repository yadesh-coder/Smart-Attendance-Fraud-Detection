/**
 * Centralized client-side authentication session & expiry coordination.
 *
 * SECURITY NOTE:
 * Decoding the JWT payload `exp` claim here is STRICTLY for proactive UX redirection
 * and never replaces server-side signature, issuer, audience, revocation, or pwdVer checks.
 * Never persists passwords, form drafts, biometric data, or raw tokens in sessionStorage.
 */

export const SESSION_EXPIRED_MESSAGE = 'Your session has expired. Please sign in again.';
export const ACCOUNT_DISABLED_MESSAGE = 'Your account is currently inactive. Please contact administration.';
export const SESSION_EXPIRED_STORAGE_KEY = 'smart_attendance_session_expired';

const EXPIRED_401_CODES = new Set([
  '',
  'UNAUTHORIZED',
  'TOKEN_REVOKED',
  'SESSION_INVALIDATED',
  'INVALID_TOKEN',
  'TOKEN_EXPIRED',
]);

const DISABLED_403_CODES = new Set([
  'ACCOUNT_DISABLED',
  'ACCOUNT_INACTIVE',
  'USER_DISABLED',
  'USER_INACTIVE',
]);

let sessionGeneration = 0;
let expiryDispatchedForGen = -1;
const listeners = new Set();

export function getAuthSessionGeneration() {
  return sessionGeneration;
}

export function bumpAuthSessionGeneration() {
  sessionGeneration += 1;
  expiryDispatchedForGen = -1;
  return sessionGeneration;
}

function decodeBase64Url(segment) {
  const normalized = segment.replace(/-/g, '+').replace(/_/g, '/');
  const padLen = (4 - (normalized.length % 4)) % 4;
  const padded = normalized + '='.repeat(padLen);
  if (typeof atob === 'function') {
    return atob(padded);
  }
  return Buffer.from(padded, 'base64').toString('binary');
}

/** Returns true ONLY when a JWT carries a valid numeric `exp` claim in the past (plus skewMs). */
export function isJwtExpiredClientSide(token, skewMs = 5000) {
  if (!token || typeof token !== 'string') return false;
  if (token.startsWith('demo-token-')) return false;
  const parts = token.split('.');
  if (parts.length !== 3) return false;
  try {
    const payload = JSON.parse(decodeBase64Url(parts[1]));
    if (!payload || typeof payload.exp !== 'number' || !Number.isFinite(payload.exp)) {
      return false;
    }
    return Date.now() + skewMs >= payload.exp * 1000;
  } catch {
    return false;
  }
}

/**
 * Classifies whether a failed HTTP response represents a confirmed terminated session
 * versus invalid login credentials, insufficient role permission, mandatory password change,
 * or transient backend/network failure.
 */
export function shouldTriggerSessionExpiry({ endpoint = '', httpStatus = null, code = '', hasToken = false } = {}) {
  const cleanPath = String(endpoint || '').split('?')[0].toLowerCase();
  if (!hasToken) return { expired: false };
  if (cleanPath.endsWith('/api/auth/login') || cleanPath.endsWith('/api/auth/logout')) {
    return { expired: false };
  }
  const normCode = String(code || '').trim().toUpperCase();
  if (httpStatus === 403 && DISABLED_403_CODES.has(normCode)) {
    return { expired: true, reason: normCode, message: ACCOUNT_DISABLED_MESSAGE };
  }
  if (httpStatus === 401 && EXPIRED_401_CODES.has(normCode)) {
    return {
      expired: true,
      reason: normCode || 'UNAUTHORIZED',
      message: SESSION_EXPIRED_MESSAGE,
    };
  }
  return { expired: false };
}

export function subscribeSessionExpired(listener) {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

export function emitSessionExpired({ reason = 'UNAUTHORIZED', message = SESSION_EXPIRED_MESSAGE, generation = sessionGeneration } = {}) {
  // Ignore stale responses from an earlier session generation or duplicate concurrent failures.
  if (generation !== sessionGeneration || expiryDispatchedForGen === sessionGeneration) {
    return false;
  }
  expiryDispatchedForGen = sessionGeneration;
  storeSessionExpiredMessage(message);
  for (const listener of listeners) {
    try {
      listener({ reason, message, generation });
    } catch {
      // Never let a subscriber exception block session cleanup.
    }
  }
  return true;
}

export function storeSessionExpiredMessage(message) {
  if (typeof sessionStorage === 'undefined' || !message) return;
  try {
    sessionStorage.setItem(SESSION_EXPIRED_STORAGE_KEY, String(message));
  } catch {
    // Ignore storage quota/privacy mode failures.
  }
}

export function consumeSessionExpiredMessage() {
  if (typeof sessionStorage === 'undefined') return '';
  try {
    const msg = sessionStorage.getItem(SESSION_EXPIRED_STORAGE_KEY) || '';
    if (msg) sessionStorage.removeItem(SESSION_EXPIRED_STORAGE_KEY);
    return msg;
  } catch {
    return '';
  }
}

export function clearSessionExpiredMessage() {
  if (typeof sessionStorage === 'undefined') return;
  try {
    sessionStorage.removeItem(SESSION_EXPIRED_STORAGE_KEY);
  } catch {
    // Ignore
  }
}
