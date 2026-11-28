const CONTROL_CHARS_RE = /[\u0000-\u001F\u007F]/g;
const HTML_BRACKETS_RE = /[<>]/g;

/**
 * Permite unicamente letras Unicode (incluyendo acentos y ñ) y un solo espacio entre palabras.
 * Bloquea espacios iniciales, multiples espacios seguidos, numeros y simbolos.
 */
export function sanitizeNameInput(raw: string, maxLen = 50): string {
  return raw
    .replace(CONTROL_CHARS_RE, '')
    .replace(/[^\p{L} ]/gu, '')
    .replace(/^ +/, '')
    .replace(/ {2,}/g, ' ')
    .slice(0, maxLen);
}

/**
 * Permite texto libre seguro con maximo un espacio consecutivo entre palabras,
 * eliminando etiquetas HTML (< >), caracteres de control y espacios al inicio.
 */
export function sanitizeSingleSpaceText(raw: string, maxLen = 100): string {
  return raw
    .replace(CONTROL_CHARS_RE, '')
    .replace(HTML_BRACKETS_RE, '')
    .replace(/\s/g, ' ')
    .replace(/^ +/, '')
    .replace(/ {2,}/g, ' ')
    .slice(0, maxLen);
}

/**
 * Elimina cualquier espacio en blanco o caracter de control (para correo, password de registro, CURP/RFC).
 */
export function sanitizeNoSpaces(raw: string, maxLen = 128): string {
  return raw
    .replace(CONTROL_CHARS_RE, '')
    .replace(/\s+/g, '')
    .slice(0, maxLen);
}

/**
 * Limpia el input de contraseña en login evitando espacios iniciales o múltiples seguidos.
 */
export function sanitizeLoginPassword(raw: string, maxLen = 128): string {
  return raw
    .replace(CONTROL_CHARS_RE, '')
    .replace(/^\s+/, '')
    .replace(/ {2,}/g, ' ')
    .slice(0, maxLen);
}

/**
 * Permite unicamente digitos numericos (sin letras, signos ni espacios).
 */
export function sanitizeDigitsOnly(raw: string, maxLen = 30): string {
  return raw.replace(/\D/g, '').slice(0, maxLen);
}

/**
 * Permite montos decimales positivos con maximo N enteros y M decimales.
 */
export function sanitizeDecimalInput(
  raw: string,
  maxIntDigits = 8,
  maxDecDigits = 2,
): string {
  const normalized = raw.replace(/,/g, '.').replace(/[^\d.]/g, '');
  const dotIdx = normalized.indexOf('.');
  if (dotIdx === -1) {
    return normalized.slice(0, maxIntDigits);
  }
  const intPart = normalized.slice(0, dotIdx).slice(0, maxIntDigits);
  const decPart = normalized
    .slice(dotIdx + 1)
    .replace(/\./g, '')
    .slice(0, maxDecDigits);
  return `${intPart || '0'}.${decPart}`;
}

const TYPO_DOMAINS = new Set([
  'gmial.com',
  'gmal.com',
  'gmai.com',
  'gmil.com',
  'gamil.com',
  'hotmal.com',
  'hotmial.com',
  'outlok.com',
  'yaho.com',
  'protonmal.com',
]);

const VALID_TLDS = new Set([
  'com', 'mx', 'org', 'net', 'edu', 'gob', 'gov', 'io', 'dev',
  'co', 'es', 'us', 'ca', 'uk', 'de', 'fr', 'it', 'pt', 'br',
  'ar', 'cl', 'pe', 'jp', 'info', 'biz', 'app', 'me', 'ai',
  'tech', 'cloud', 'online', 'store', 'tv', 'cc', 'pro',
]);

export function isStrictEmail(email: string): boolean {
  const clean = email.trim().toLowerCase();
  if (!clean || clean.length > 120) return false;
  if (!/^[a-z0-9._%+-]+@[a-z0-9.-]+\.[a-z]{2,15}$/.test(clean)) return false;
  if (clean.includes('..')) return false;
  const [, domain] = clean.split('@');
  if (!domain || domain.startsWith('-') || domain.endsWith('-')) return false;
  if (TYPO_DOMAINS.has(domain)) return false;
  const labels = domain.split('.');
  if (labels.some((l) => !l || l.startsWith('-') || l.endsWith('-'))) return false;
  const tld = labels[labels.length - 1];
  return VALID_TLDS.has(tld);
}

/**
 * Validacion en tiempo real mientras el usuario escribe:
 * devuelve mensaje de error claro o cadena vacia si es valido.
 */
export function getFieldLengthError(
  label: string,
  value: string,
  { min = 3, max = 100, required = true }: { min?: number; max?: number; required?: boolean } = {},
): string {
  const trimmed = value.trim();
  if (!trimmed) {
    return required ? `${label} es obligatorio (mínimo ${min} caracteres).` : '';
  }
  if (trimmed.length < min) {
    return `${label} debe tener al menos ${min} caracteres.`;
  }
  if (trimmed.length > max) {
    return `${label} no puede exceder ${max} caracteres.`;
  }
  return '';
}
