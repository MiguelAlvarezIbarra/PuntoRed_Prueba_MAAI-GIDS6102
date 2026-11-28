class AppFormatters {
  AppFormatters._();

  static String formatCurrency(num? value) {
    final amount = (value ?? 0).toDouble();
    final negative = amount < 0;
    final absVal = amount.abs().toStringAsFixed(2);
    final parts = absVal.split('.');
    final intPart = parts[0];
    final decPart = parts[1];

    final buffer = StringBuffer();
    for (int i = 0; i < intPart.length; i++) {
      final posFromRight = intPart.length - i;
      buffer.write(intPart[i]);
      if (posFromRight > 1 && posFromRight % 3 == 1) {
        buffer.write(',');
      }
    }
    return '${negative ? '-' : ''}\$${buffer.toString()}.$decPart';
  }

  static String formatAccountNumber(String? account) {
    if (account == null || account.trim().isEmpty) {
      return '—';
    }
    final clean = account.replaceAll(RegExp(r'\s+'), '');
    final groups = <String>[];
    for (int i = 0; i < clean.length; i += 4) {
      final end = (i + 4 > clean.length) ? clean.length : i + 4;
      groups.add(clean.substring(i, end));
    }
    return groups.join(' ');
  }

  static String formatDateTime(String? iso) {
    if (iso == null || iso.trim().isEmpty) {
      return '—';
    }
    final parsed = DateTime.tryParse(iso);
    if (parsed == null) {
      return iso;
    }
    final local = parsed.toLocal();
    final dd = local.day.toString().padLeft(2, '0');
    final mm = local.month.toString().padLeft(2, '0');
    final hh = local.hour.toString().padLeft(2, '0');
    final min = local.minute.toString().padLeft(2, '0');
    return '$dd/$mm/${local.year} $hh:$min';
  }

  static String cleanUpper(String value) {
    const map = {
      'Á': 'A',
      'É': 'E',
      'Í': 'I',
      'Ó': 'O',
      'Ú': 'U',
      'Ü': 'U',
      'À': 'A',
      'È': 'E',
      'Ì': 'I',
      'Ò': 'O',
      'Ù': 'U',
      'Ñ': 'X',
    };
    final upper = value.trim().toUpperCase();
    final sb = StringBuffer();
    for (int i = 0; i < upper.length; i++) {
      final ch = upper[i];
      sb.write(map[ch] ?? ch);
    }
    return sb.toString().replaceAll(RegExp(r'[^A-Z&\s]'), '');
  }

  static String _nombrePrincipal(String nombresCompletos) {
    final partes = cleanUpper(nombresCompletos)
        .split(RegExp(r'\s+'))
        .where((e) => e.isNotEmpty)
        .toList();
    if (partes.isEmpty) return '';
    int idx = 0;
    while (idx < partes.length - 1 &&
        (partes[idx] == 'JOSE' || partes[idx] == 'MARIA')) {
      idx++;
    }
    return partes[idx];
  }

  static String _primeraConsonanteInterna(String palabra) {
    for (int i = 1; i < palabra.length; i++) {
      final c = palabra[i];
      if (c.codeUnitAt(0) >= 66 &&
          c.codeUnitAt(0) <= 90 &&
          !'AEIOU'.contains(c)) {
        return c;
      }
    }
    return 'X';
  }

  static String _digitoVerificadorCurp(String curp17) {
    const tabla = '0123456789ABCDEFGHIJKLMNÑOPQRSTUVWXYZ';
    int sum = 0;
    for (int i = 0; i < 17; i++) {
      final val = tabla.indexOf(curp17[i]);
      sum += (val < 0 ? 0 : val) * (18 - i);
    }
    final mod = 10 - (sum % 10);
    return mod == 10 ? '0' : '$mod';
  }

  static String prefijoRfcCurp({
    required String nombre,
    required String apellidoPaterno,
    required String apellidoMaterno,
    required String fechaNacimiento,
  }) {
    if (nombre.trim().isEmpty ||
        apellidoPaterno.trim().isEmpty ||
        fechaNacimiento.trim().isEmpty) {
      return '';
    }
    final pat = cleanUpper(apellidoPaterno);
    final mat = cleanUpper(apellidoMaterno);
    final usar = _nombrePrincipal(nombre);

    final primera = pat.isNotEmpty ? pat[0] : 'X';
    String vocal = 'X';
    for (int i = 1; i < pat.length; i++) {
      if ('AEIOU'.contains(pat[i])) {
        vocal = pat[i];
        break;
      }
    }
    final tercera = mat.isNotEmpty ? mat[0] : 'X';
    final cuarta = usar.isNotEmpty ? usar[0] : 'X';
    final m = RegExp(r'^(\d{4})-(\d{2})-(\d{2})$').firstMatch(fechaNacimiento.trim());
    if (m == null) return '';
    return '$primera$vocal$tercera$cuarta${m.group(1)!.substring(2)}${m.group(2)}${m.group(3)}';
  }

  static String calcularCurpCompleta({
    required String nombresCompletos,
    required String apellidoPaterno,
    required String apellidoMaterno,
    required String fechaNacimiento,
    required String sexo,
    required String entidadNacimiento,
  }) {
    final prefijo = prefijoRfcCurp(
      nombre: nombresCompletos,
      apellidoPaterno: apellidoPaterno,
      apellidoMaterno: apellidoMaterno,
      fechaNacimiento: fechaNacimiento,
    );
    if (prefijo.length != 10) return '';
    final pat = cleanUpper(apellidoPaterno);
    final mat = cleanUpper(apellidoMaterno);
    final nom = _nombrePrincipal(nombresCompletos);
    final s = sexo.toUpperCase() == 'M' ? 'M' : 'H';
    final ent = entidadNacimiento.toUpperCase().padRight(2, 'X').substring(0, 2);
    final year = int.tryParse(fechaNacimiento.substring(0, 4)) ?? 1995;
    final sig = year >= 2000 ? 'A' : '0';
    final base17 =
        '$prefijo$s$ent${_primeraConsonanteInterna(pat)}${_primeraConsonanteInterna(mat)}${_primeraConsonanteInterna(nom)}$sig';
    return '$base17${_digitoVerificadorCurp(base17)}';
  }

  static String calcularRfcCompleto({
    required String nombresCompletos,
    required String apellidoPaterno,
    required String apellidoMaterno,
    required String fechaNacimiento,
  }) {
    final prefijo = prefijoRfcCurp(
      nombre: nombresCompletos,
      apellidoPaterno: apellidoPaterno,
      apellidoMaterno: apellidoMaterno,
      fechaNacimiento: fechaNacimiento,
    );
    if (prefijo.length != 10) return '';
    final seed =
        '${cleanUpper(apellidoPaterno)}|${cleanUpper(apellidoMaterno)}|${_nombrePrincipal(nombresCompletos)}|$fechaNacimiento';
    int hash = 0;
    for (int i = 0; i < seed.length; i++) {
      hash = ((hash * 31) + seed.codeUnitAt(i)) & 0x7fffffff;
    }
    const alnum = '123456789ABCDEFGHJKLMNPQRSTUVWXYZ';
    final h1 = alnum[hash % alnum.length];
    final h2 = alnum[(hash ~/ 33) % alnum.length];
    final h3 = '${(hash % 9) + 1}';
    return '$prefijo$h1$h2$h3';
  }

  static bool isStrictEmail(String email) {
    final clean = email.trim().toLowerCase();
    if (clean.isEmpty || clean.length > 100 || clean.contains('..')) {
      return false;
    }
    if (!RegExp(r'^[a-z0-9._%+-]+@[a-z0-9.-]+\.[a-z]{2,15}$').hasMatch(clean)) {
      return false;
    }
    final domain = clean.split('@').last;
    const typos = {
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
    };
    if (typos.contains(domain)) return false;
    const validTlds = {
      'com', 'mx', 'org', 'net', 'edu', 'gob', 'gov', 'io', 'dev',
      'co', 'es', 'us', 'ca', 'uk', 'de', 'fr', 'it', 'pt', 'br',
      'ar', 'cl', 'pe', 'jp', 'info', 'biz', 'app', 'me', 'ai',
      'tech', 'cloud', 'online', 'store', 'tv', 'cc', 'pro',
    };
    final parts = domain.split('.');
    if (parts.any((p) => p.isEmpty || p.startsWith('-') || p.endsWith('-'))) {
      return false;
    }
    return validTlds.contains(parts.last);
  }

  static bool esMayorDeEdad(String fechaNacimiento) {
    final m = RegExp(r'^(\d{4})-(\d{2})-(\d{2})$').firstMatch(fechaNacimiento.trim());
    if (m == null) return false;
    final y = int.tryParse(m.group(1)!);
    final mo = int.tryParse(m.group(2)!);
    final d = int.tryParse(m.group(3)!);
    if (y == null || mo == null || d == null) return false;
    final birth = DateTime(y, mo, d);
    final now = DateTime.now();
    int age = now.year - birth.year;
    if (now.month < birth.month || (now.month == birth.month && now.day < birth.day)) {
      age--;
    }
    return age >= 18;
  }
}
