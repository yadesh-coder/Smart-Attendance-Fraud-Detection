export const MAX_BCRYPT_BYTES = 72;

export function getUtf8ByteLength(value) {
  if (!value) return 0;
  if (typeof TextEncoder !== 'undefined') {
    return new TextEncoder().encode(value).length;
  }
  return unescape(encodeURIComponent(value)).length;
}

export function evaluatePasswordRules(password = '') {
  const pwd = String(password || '');
  return {
    minLength: pwd.length >= 8,
    hasUppercase: /[A-Z]/.test(pwd),
    hasNumber: /[0-9]/.test(pwd),
    hasSpecial: /[^A-Za-z0-9]/.test(pwd),
    withinByteLimit: getUtf8ByteLength(pwd) <= MAX_BCRYPT_BYTES,
  };
}

export function isPasswordPolicyValid(password = '') {
  const r = evaluatePasswordRules(password);
  return r.minLength && r.hasUppercase && r.hasNumber && r.hasSpecial && r.withinByteLimit;
}
