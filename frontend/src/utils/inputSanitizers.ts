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

export function isStrictEmail(email: string): boolean {
  return /^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,15}$/.test(email.trim());
}
