/**
 * Centralized frontend backend mode helpers.
 * Supported modes: development (default), public, cloud_demo, production.
 * Only public Vite environment variables are read here; never secrets.
 */

export const BACKEND_MODE_STORAGE_KEY = 'smart_attendance_backend_mode';

export function getBackendMode() {
  return String(import.meta.env?.VITE_BACKEND_MODE || 'development').trim().toLowerCase();
}

export function isProductionMode() {
  return getBackendMode() === 'production';
}

export function isCloudDemoMode() {
  return getBackendMode() === 'cloud_demo';
}

export function getApiBaseUrl() {
  const raw = String(import.meta.env?.VITE_API_BASE_URL || '').trim();
  if (!raw) return '';
  // Normalize trailing slashes and trailing /api so callers always append /api/... cleanly.
  return raw.replace(/\/+$/, '').replace(/\/api$/i, '');
}

export function isValidHttpUrl(url) {
  if (!url) return false;
  try {
    const parsed = new URL(url);
    return parsed.protocol === 'https:' || parsed.protocol === 'http:';
  } catch {
    return false;
  }
}

export function isLoopbackUrl(url) {
  if (!url) return false;
  try {
    const host = new URL(url).hostname.toLowerCase();
    return host === 'localhost' || host === '127.0.0.1' || host === '::1';
  } catch {
    return false;
  }
}

export function isDemoMockEnabled() {
  // Production mode must NEVER serve synthetic mock responses, even if VITE_DEMO_MODE is mis-set.
  if (isProductionMode() || isCloudDemoMode()) return false;
  return import.meta.env?.VITE_DEMO_MODE === 'true';
}
