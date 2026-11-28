export function formatCurrency(value?: number | string | null): string {
  const num = typeof value === 'string' ? Number.parseFloat(value) : (value ?? 0);
  if (Number.isNaN(num)) {
    return '$0.00';
  }
  return new Intl.NumberFormat('es-MX', {
    style: 'currency',
    currency: 'MXN',
    minimumFractionDigits: 2,
    maximumFractionDigits: 2,
  }).format(num);
}

export function formatAccountNumber(account?: string | null): string {
  if (!account) {
    return '—';
  }
  const clean = account.replace(/\s+/g, '');
  return clean.replace(/(.{4})/g, '$1 ').trim();
}

export function formatDateTime(iso?: string | null): string {
  if (!iso) {
    return '—';
  }
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) {
    return iso;
  }
  return new Intl.DateTimeFormat('es-MX', {
    dateStyle: 'medium',
    timeStyle: 'short',
  }).format(date);
}

function cleanSpanishUpper(input: string): string {
  return input
    .trim()
    .toUpperCase()
    .replace(/Ñ/g, 'X')
    .replace(/Ü/g, 'U')
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '');
}

const RENAPO_DIGITO_CHARS = '0123456789ABCDEFGHIJKLMNÑOPQRSTUVWXYZ';

function obtenerNombrePrincipal(nombresCompletos: string): string {
  const partesNombre = cleanSpanishUpper(nombresCompletos).split(/\s+/).filter(Boolean);
  if (partesNombre.length === 0) return '';
  let idx = 0;
  while (
    idx < partesNombre.length - 1 &&
    (partesNombre[idx] === 'JOSE' || partesNombre[idx] === 'MARIA')
  ) {
    idx += 1;
  }
  return partesNombre[idx] || '';
}

function primeraConsonanteInterna(palabra: string): string {
  for (let i = 1; i < palabra.length; i += 1) {
    const c = palabra.charAt(i);
    if (c >= 'B' && c <= 'Z' && !'AEIOU'.includes(c)) {
      return c;
    }
  }
  return 'X';
}

function calcularDigitoVerificadorCurp(curp17: string): string {
  let sum = 0;
  for (let i = 0; i < 17; i += 1) {
    const ch = curp17.charAt(i);
    const val = Math.max(0, RENAPO_DIGITO_CHARS.indexOf(ch));
    sum += val * (18 - i);
  }
  const mod = 10 - (sum % 10);
  return mod === 10 ? '0' : String(mod);
}

/**
 * Replica exactamente la lógica del backend (ValidadorRfcCurp.java)
 * para mostrar al usuario la clave esperada de 10 caracteres al capturar RFC/CURP.
 */
export function calcularPrefijoRfcCurp(
  nombre: string,
  apellidoPaterno: string,
  apellidoMaterno: string,
  fechaNacimiento: string,
): string {
  if (!nombre || !apellidoPaterno || !apellidoMaterno || !fechaNacimiento) {
    return '';
  }
  const pat = cleanSpanishUpper(apellidoPaterno);
  const mat = cleanSpanishUpper(apellidoMaterno);
  const nom = obtenerNombrePrincipal(nombre);

  const primera = pat.charAt(0) || 'X';
  let vocal = 'X';
  for (let i = 1; i < pat.length; i += 1) {
    if ('AEIOU'.includes(pat.charAt(i))) {
      vocal = pat.charAt(i);
      break;
    }
  }
  const tercera = mat.charAt(0) || 'X';
  const cuarta = nom.charAt(0) || 'X';

  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(fechaNacimiento);
  if (!match) {
    return '';
  }
  const yy = match[1].slice(2);
  const mm = match[2];
  const dd = match[3];
  return `${primera}${vocal}${tercera}${cuarta}${yy}${mm}${dd}`;
}

export function calcularCurpCompleta(params: {
  nombresCompletos: string;
  apellidoPaterno: string;
  apellidoMaterno: string;
  fechaNacimiento: string;
  sexo: 'H' | 'M';
  entidadNacimiento: string;
}): string {
  const prefijo10 = calcularPrefijoRfcCurp(
    params.nombresCompletos,
    params.apellidoPaterno,
    params.apellidoMaterno,
    params.fechaNacimiento,
  );
  if (prefijo10.length !== 10) return '';
  const pat = cleanSpanishUpper(params.apellidoPaterno);
  const mat = cleanSpanishUpper(params.apellidoMaterno);
  const nom = obtenerNombrePrincipal(params.nombresCompletos);

  const sexoChar = params.sexo === 'M' ? 'M' : 'H';
  const entidad = (params.entidadNacimiento || 'GT').toUpperCase().slice(0, 2).padEnd(2, 'X');
  const consPat = primeraConsonanteInterna(pat);
  const consMat = primeraConsonanteInterna(mat);
  const consNom = primeraConsonanteInterna(nom);
  const year = Number.parseInt(params.fechaNacimiento.slice(0, 4), 10) || 1995;
  const sig = year >= 2000 ? 'A' : '0';
  const curp17 = `${prefijo10}${sexoChar}${entidad}${consPat}${consMat}${consNom}${sig}`;
  return `${curp17}${calcularDigitoVerificadorCurp(curp17)}`;
}

export function calcularRfcCompleto(params: {
  nombresCompletos: string;
  apellidoPaterno: string;
  apellidoMaterno: string;
  fechaNacimiento: string;
}): string {
  const prefijo10 = calcularPrefijoRfcCurp(
    params.nombresCompletos,
    params.apellidoPaterno,
    params.apellidoMaterno,
    params.fechaNacimiento,
  );
  if (prefijo10.length !== 10) return '';
  const seed = `${cleanSpanishUpper(params.apellidoPaterno)}|${cleanSpanishUpper(params.apellidoMaterno)}|${obtenerNombrePrincipal(params.nombresCompletos)}|${params.fechaNacimiento}`;
  let hash = 0;
  for (let i = 0; i < seed.length; i += 1) {
    hash = (hash * 31 + seed.charCodeAt(i)) >>> 0;
  }
  const alnum = '123456789ABCDEFGHJKLMNPQRSTUVWXYZ';
  const h1 = alnum.charAt(hash % alnum.length);
  const h2 = alnum.charAt(Math.floor(hash / 33) % alnum.length);
  const h3 = String((hash % 9) + 1);
  return `${prefijo10}${h1}${h2}${h3}`;
}

export function esMayorDeEdad(fechaNacimiento: string): boolean {
  if (!fechaNacimiento) {
    return false;
  }
  const birth = new Date(`${fechaNacimiento}T00:00:00`);
  if (Number.isNaN(birth.getTime())) {
    return false;
  }
  const today = new Date();
  let age = today.getFullYear() - birth.getFullYear();
  const monthDiff = today.getMonth() - birth.getMonth();
  if (monthDiff < 0 || (monthDiff === 0 && today.getDate() < birth.getDate())) {
    age -= 1;
  }
  return age >= 18;
}
