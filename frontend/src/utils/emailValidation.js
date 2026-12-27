export const COLLEGE_EMAIL_LABEL = 'College Email Address';
export const COLLEGE_EMAIL_PLACEHOLDER = 'Enter your college email address';
export const COLLEGE_EMAIL_ERROR =
  'Only college email addresses ending in @college.edu are allowed.';

const COLLEGE_EMAIL_REGEX = /^[a-z0-9._%+-]+@college\.edu$/;

export function normalizeCollegeEmail(rawEmail) {
  return String(rawEmail ?? '').trim().toLowerCase();
}

export function isValidCollegeEmail(rawEmail) {
  const normalized = normalizeCollegeEmail(rawEmail);
  return COLLEGE_EMAIL_REGEX.test(normalized);
}

export function validateCollegeEmail(rawEmail) {
  const normalized = normalizeCollegeEmail(rawEmail);
  if (!normalized) {
    return { valid: false, email: '', error: 'College email address is required.' };
  }
  if (!COLLEGE_EMAIL_REGEX.test(normalized)) {
    return { valid: false, email: normalized, error: COLLEGE_EMAIL_ERROR };
  }
  return { valid: true, email: normalized, error: null };
}
