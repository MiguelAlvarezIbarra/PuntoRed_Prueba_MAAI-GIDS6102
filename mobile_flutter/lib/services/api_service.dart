import 'dart:async';
import 'dart:convert';
import 'package:http/http.dart' as http;
import '../core/constants.dart';
import '../models/api_models.dart';

class ApiClientException implements Exception {
  final String message;
  final int codigo;
  final int status;

  ApiClientException(this.message, {this.codigo = 99, this.status = 500});

  @override
  String toString() => message;
}

class ApiService {
  final http.Client _client;
  String _baseUrl;
  String? _token;
  void Function()? onUnauthorized;

  ApiService({
    http.Client? client,
    String initialBaseUrl = AppConstants.renderApiUrl,
    this.onUnauthorized,
  })  : _client = client ?? http.Client(),
        _baseUrl = initialBaseUrl;

  String get baseUrl => _baseUrl;

  void setBaseUrl(String url) {
    _baseUrl = url.trim().replaceAll(RegExp(r'/+$'), '');
  }

  void setToken(String? token) {
    _token = token;
  }

  Future<Map<String, dynamic>> _request(
    String path, {
    String method = 'GET',
    Map<String, dynamic>? body,
    bool auth = true,
  }) async {
    final uri = Uri.parse('$_baseUrl$path');
    final headers = <String, String>{
      'Accept': 'application/json',
      if (body != null) 'Content-Type': 'application/json',
      if (auth && _token != null && _token!.isNotEmpty)
        'Authorization': 'Bearer $_token',
    };

    try {
      late http.Response resp;
      final encoded = body == null ? null : jsonEncode(body);
      // Render Free puede tardar ~50s en despertar del modo suspendido.
      const timeout = Duration(seconds: 90);
      switch (method) {
        case 'POST':
          resp = await _client.post(uri, headers: headers, body: encoded).timeout(timeout);
          break;
        case 'PUT':
          resp = await _client.put(uri, headers: headers, body: encoded).timeout(timeout);
          break;
        case 'PATCH':
          resp = await _client.patch(uri, headers: headers, body: encoded).timeout(timeout);
          break;
        case 'DELETE':
          resp = await _client.delete(uri, headers: headers, body: encoded).timeout(timeout);
          break;
        default:
          resp = await _client.get(uri, headers: headers).timeout(timeout);
      }

      Map<String, dynamic> payload = {};
      if (resp.bodyBytes.isNotEmpty) {
        final rawBody = utf8.decode(resp.bodyBytes, allowMalformed: true);
        try {
          final decoded = jsonDecode(rawBody);
          if (decoded is Map<String, dynamic>) {
            payload = decoded;
          }
        } catch (_) {
          payload = {'codigo': resp.statusCode, 'mensaje': rawBody};
        }
      }

      if (resp.statusCode < 200 || resp.statusCode >= 300) {
        final code = payload['codigo'] is int
            ? payload['codigo'] as int
            : resp.statusCode;
        if (auth && (resp.statusCode == 401 || code == 9) && path != '/auth/logout') {
          onUnauthorized?.call();
        }
        throw ApiClientException(
          payload['mensaje']?.toString() ?? 'Error HTTP ${resp.statusCode}',
          codigo: code,
          status: resp.statusCode,
        );
      }

      return payload;
    } on ApiClientException {
      rethrow;
    } on TimeoutException {
      throw ApiClientException(
        'Tiempo de espera agotado al conectar con el servidor.',
        codigo: 21,
        status: 504,
      );
    } catch (_) {
      throw ApiClientException(
        'No fue posible conectar con el servidor API. Verifica la URL y tu red.',
        codigo: 22,
        status: 503,
      );
    }
  }

  Future<AuthSession> login(String correo, String password) async {
    final json = await _request(
      '/auth/login',
      method: 'POST',
      auth: false,
      body: {'correo': correo, 'password': password},
    );
    return AuthSession(
      jwt: json['jwt']?.toString() ?? '',
      clienteId: (json['clienteId'] as num?)?.toInt() ?? 0,
      rol: (json['rol'] as num?)?.toInt() ?? 2,
      correo: correo,
      expiraEnSegundos: (json['expiraEnSegundos'] as num?)?.toInt() ?? 900,
      loginAtMs: DateTime.now().millisecondsSinceEpoch,
    );
  }

  Future<void> logout() async {
    await _request('/auth/logout', method: 'POST', auth: true);
  }

  Future<Map<String, dynamic>> registrarClientePublico(Map<String, dynamic> payload) {
    return _request('/clientes', method: 'POST', body: payload, auth: false);
  }

  Future<Map<String, dynamic>> registrarClienteAdmin(Map<String, dynamic> payload) {
    return _request('/admin/clientes', method: 'POST', body: payload, auth: true);
  }

  Future<List<ClienteData>> buscarClientes([Map<String, dynamic>? filtros]) async {
    final json = await _request(
      '/clientes/search',
      method: 'POST',
      body: filtros ?? {},
      auth: true,
    );
    final list = json['clientes'] as List<dynamic>? ?? [];
    return list.map((e) => ClienteData.fromJson(e as Map<String, dynamic>)).toList();
  }

  Future<Map<String, dynamic>> actualizarCliente(Map<String, dynamic> payload) {
    return _request('/clientes', method: 'PUT', body: payload, auth: true);
  }

  Future<Map<String, dynamic>> darBajaCliente(String rfc, {String? motivo}) {
    return _request(
      '/clientes',
      method: 'DELETE',
      body: {'rfc': rfc, 'motivo': ?motivo},
      auth: true,
    );
  }

  Future<Map<String, dynamic>> reactivarCliente(String rfc) {
    return _request('/clientes/reactivar', method: 'PATCH', body: {'rfc': rfc}, auth: true);
  }

  Future<List<CuentaData>> obtenerMisCuentas() async {
    final json = await _request('/cuentas/mias', method: 'GET', auth: true);
    final list = json['cuentas'] as List<dynamic>? ?? [];
    return list.map((e) => CuentaData.fromJson(e as Map<String, dynamic>)).toList();
  }

  Future<CuentaData> consultarCuenta(String numeroCuenta) async {
    final json = await _request(
      '/cuentas/consulta',
      method: 'POST',
      body: {'numeroCuenta': numeroCuenta},
      auth: true,
    );
    return CuentaData.fromJson(json['cuenta'] as Map<String, dynamic>);
  }

  Future<double> consultarSaldo(String numeroCuenta) async {
    final json = await _request(
      '/cuentas/saldo',
      method: 'POST',
      body: {'numeroCuenta': numeroCuenta},
      auth: true,
    );
    return (json['saldo'] as num?)?.toDouble() ?? 0.0;
  }

  Future<double> abonarSaldo(String numeroCuenta, double monto) async {
    final json = await _request(
      '/cuentas/abonar',
      method: 'POST',
      body: {'numeroCuenta': numeroCuenta, 'monto': monto},
      auth: true,
    );
    return (json['saldo'] as num?)?.toDouble() ?? 0.0;
  }

  Future<CatalogoServiciosResponse> buscarCatalogo({
    bool forzarRecarga = false,
    bool? usarRespaldoSimulado,
    String? tipoOperacion,
    String? texto,
  }) async {
    final json = await _request(
      '/api/catalogo/buscar',
      method: 'POST',
      body: {
        'forzarRecarga': forzarRecarga,
        'usarRespaldoSimulado': ?usarRespaldoSimulado,
        if (tipoOperacion != null && tipoOperacion.isNotEmpty)
          'tipoOperacion': tipoOperacion,
        if (texto != null && texto.isNotEmpty) 'texto': texto,
      },
      auth: true,
    );
    return CatalogoServiciosResponse.fromJson(json);
  }

  Future<ValidacionReferenciaResponse> validarReferencia(
      Map<String, dynamic> payload) async {
    final json = await _request(
      '/pagos/validar-referencia',
      method: 'POST',
      body: payload,
      auth: true,
    );
    return ValidacionReferenciaResponse.fromJson(json);
  }

  Future<Map<String, dynamic>> enviarPin2fa(String numeroCuenta) {
    return _request(
      '/pagos/enviar-pin',
      method: 'POST',
      body: {'numeroCuenta': numeroCuenta},
      auth: true,
    );
  }

  Future<PagoPuntoredResponse> realizarPagoPuntored(
      Map<String, dynamic> payload) async {
    final json = await _request(
      '/pagos/puntored',
      method: 'POST',
      body: payload,
      auth: true,
    );
    return PagoPuntoredResponse.fromJson(json);
  }

  Future<List<HistorialPagoItem>> consultarHistorialPagos({
    String? estado,
    String? tipoOperacion,
    String? numeroCuenta,
  }) async {
    final json = await _request(
      '/pagos/historial',
      method: 'POST',
      body: {
        if (estado != null && estado.isNotEmpty) 'estado': estado,
        if (tipoOperacion != null && tipoOperacion.isNotEmpty)
          'tipoOperacion': tipoOperacion,
        if (numeroCuenta != null && numeroCuenta.isNotEmpty)
          'numeroCuenta': numeroCuenta,
      },
      auth: true,
    );
    final list = json['transacciones'] as List<dynamic>? ?? [];
    return list
        .map((e) => HistorialPagoItem.fromJson(e as Map<String, dynamic>))
        .toList();
  }

  Future<DetallePagoResponsePayload> consultarDetallePago(
    int idTransaccion, {
    bool consultarEstadoProveedor = false,
  }) async {
    final json = await _request(
      '/pagos/detalle',
      method: 'POST',
      body: {
        'idTransaccion': idTransaccion,
        'consultarEstadoProveedor': consultarEstadoProveedor,
      },
      auth: true,
    );
    return DetallePagoResponsePayload(
      mensaje: json['mensaje']?.toString() ?? '',
      estadoActualizado: json['estadoActualizado'] == true,
      transaccion: HistorialPagoItem.fromJson(
        json['transaccion'] as Map<String, dynamic>,
      ),
    );
  }

  Future<RegistroCatalogosResponse> obtenerCatalogosRegistro() async {
    try {
      final uri = Uri.parse('$_baseUrl/api/catalogos-registro');
      final resp = await _client
          .get(uri, headers: const {'Accept': 'application/json'})
          .timeout(const Duration(seconds: 5));
      if (resp.statusCode >= 200 && resp.statusCode < 300 && resp.bodyBytes.isNotEmpty) {
        final decoded = jsonDecode(utf8.decode(resp.bodyBytes, allowMalformed: true));
        if (decoded is Map<String, dynamic> && (decoded['paises'] is List)) {
          return RegistroCatalogosResponse.fromJson(decoded);
        }
      }
    } catch (_) {}

    if (_baseUrl != AppConstants.renderApiUrl) {
      try {
        final uri = Uri.parse('${AppConstants.renderApiUrl}/api/catalogos-registro');
        final resp = await _client
            .get(uri, headers: const {'Accept': 'application/json'})
            .timeout(const Duration(seconds: 15));
        if (resp.statusCode >= 200 && resp.statusCode < 300 && resp.bodyBytes.isNotEmpty) {
          final decoded = jsonDecode(utf8.decode(resp.bodyBytes, allowMalformed: true));
          if (decoded is Map<String, dynamic> && (decoded['paises'] is List)) {
            return RegistroCatalogosResponse.fromJson(decoded);
          }
        }
      } catch (_) {}
    }

    // Respaldo directo con API internacional de paises (flagcdn) + catalogos integrados
    List<String> paises = List<String>.from(AppConstants.paises);
    try {
      final resp = await _client
          .get(Uri.parse('https://flagcdn.com/es/codes.json'))
          .timeout(const Duration(seconds: 8));
      if (resp.statusCode == 200 && resp.bodyBytes.isNotEmpty) {
        final map = jsonDecode(utf8.decode(resp.bodyBytes, allowMalformed: true));
        if (map is Map<String, dynamic>) {
          final set = <String>{...AppConstants.paises};
          map.forEach((k, v) {
            final nombre = v?.toString().trim() ?? '';
            if (k.length == 2 && !k.startsWith('us-') && k != 'eu' && k != 'un' && nombre.isNotEmpty) {
              set.add(nombre);
            }
          });
          final sorted = set.toList()..remove('México')..sort();
          paises = ['México', ...sorted];
        }
      }
    } catch (_) {}

    return RegistroCatalogosResponse(
      paises: paises,
      nacionalidades: AppConstants.nacionalidades,
      profesiones: AppConstants.profesiones,
      rangosIngreso: AppConstants.rangosIngreso
          .map((m) => RangoIngresoItem(
                id: m['id']?.toString() ?? '',
                etiqueta: m['etiqueta']?.toString() ?? '',
                valor: (m['valor'] as num?)?.toDouble() ?? 15000.0,
              ))
          .toList(),
      estadosMexico: AppConstants.estadosMexicoCurp
          .map((m) => EntidadFederativaItem(
                clave: m['clave'] ?? 'GT',
                nombre: m['nombre'] ?? '',
              ))
          .toList(),
    );
  }

  Future<CodigoPostalResponse> consultarCodigoPostal(String codigoPostal) async {
    final cp = codigoPostal.trim();
    if (!RegExp(r'^\d{5}$').hasMatch(cp)) {
      return CodigoPostalResponse(
        encontrado: false,
        codigoPostal: cp,
        estado: '',
        municipio: '',
        colonias: const [],
        mensaje: 'El código postal debe tener 5 dígitos',
      );
    }

    // 1. Intentar backend configurado y luego Render oficial (con timeout rapido)
    final candidatos = <String>[
      _baseUrl,
      if (_baseUrl != AppConstants.renderApiUrl) AppConstants.renderApiUrl,
    ];
    for (final base in candidatos) {
      try {
        final uri = Uri.parse('$base/api/catalogos-registro/codigo-postal');
        final resp = await _client
            .post(
              uri,
              headers: const {
                'Accept': 'application/json',
                'Content-Type': 'application/json',
              },
              body: jsonEncode({'codigoPostal': cp}),
            )
            .timeout(const Duration(seconds: 4));
        if (resp.statusCode >= 200 && resp.statusCode < 300 && resp.bodyBytes.isNotEmpty) {
          final decoded = jsonDecode(utf8.decode(resp.bodyBytes, allowMalformed: true));
          if (decoded is Map<String, dynamic>) {
            final parsed = CodigoPostalResponse.fromJson(decoded);
            if (parsed.encontrado) return parsed;
          }
        }
      } catch (_) {}
    }

    // 2. Respaldo directo en el dispositivo: Zippopotam + Nominatim OSM (instantaneo)
    String estadoZip = '';
    final colonias = <String>{};
    try {
      final zipResp = await _client
          .get(Uri.parse('https://api.zippopotam.us/mx/$cp'))
          .timeout(const Duration(seconds: 10));
      if (zipResp.statusCode == 200 && zipResp.bodyBytes.isNotEmpty) {
        final decoded = jsonDecode(utf8.decode(zipResp.bodyBytes, allowMalformed: true));
        if (decoded is Map<String, dynamic>) {
          final places = decoded['places'] as List<dynamic>? ?? [];
          for (final p in places) {
            if (p is Map<String, dynamic>) {
              if (estadoZip.isEmpty) {
                estadoZip = _normalizarEstadoMx(p['state']?.toString() ?? '');
              }
              final col = p['place name']?.toString().trim() ?? '';
              if (col.length >= 3) colonias.add(col);
            }
          }
        }
      }
    } catch (_) {}

    String municipio = '';
    String estadoNom = '';
    try {
      final nomResp = await _client
          .get(
            Uri.parse(
              'https://nominatim.openstreetmap.org/search?postalcode=$cp&country=Mexico&format=json&addressdetails=1&limit=1',
            ),
            headers: const {'User-Agent': 'PuntoRedMobile/1.0'},
          )
          .timeout(const Duration(seconds: 8));
      if (nomResp.statusCode == 200 && nomResp.bodyBytes.isNotEmpty) {
        final decoded = jsonDecode(utf8.decode(nomResp.bodyBytes, allowMalformed: true));
        if (decoded is List && decoded.isNotEmpty && decoded.first is Map<String, dynamic>) {
          final addr = (decoded.first as Map<String, dynamic>)['address'];
          if (addr is Map<String, dynamic>) {
            for (final key in ['borough', 'county', 'city', 'town', 'municipality']) {
              final val = addr[key]?.toString().trim() ?? '';
              if (val.isNotEmpty) {
                municipio = val;
                break;
              }
            }
            estadoNom = _normalizarEstadoMx(addr['state']?.toString() ?? '');
          }
        }
      }
    } catch (_) {}

    const respaldoLocal = <String, Map<String, dynamic>>{
      '37800': {
        'estado': 'Guanajuato',
        'municipio': 'Dolores Hidalgo',
        'colonias': ['Ciudad Dolores Hidalgo', 'Centro', '15 de Septiembre', 'San Cristobal', 'Loma Bonita'],
      },
      '06600': {
        'estado': 'Ciudad de México',
        'municipio': 'Cuauhtémoc',
        'colonias': ['Juárez'],
      },
      '44100': {
        'estado': 'Jalisco',
        'municipio': 'Guadalajara',
        'colonias': ['Guadalajara Centro'],
      },
      '64000': {
        'estado': 'Nuevo León',
        'municipio': 'Monterrey',
        'colonias': ['Monterrey Centro', 'Centro'],
      },
      '76000': {
        'estado': 'Querétaro',
        'municipio': 'Querétaro',
        'colonias': ['Centro', 'Centro Histórico'],
      },
    };

    final local = respaldoLocal[cp];
    final estadoFinal = estadoNom.isNotEmpty
        ? estadoNom
        : (estadoZip.isNotEmpty ? estadoZip : (local?['estado']?.toString() ?? ''));
    final municipioFinal = municipio.isNotEmpty
        ? municipio
        : (local?['municipio']?.toString() ??
            (estadoFinal == 'Ciudad de México' ? 'Ciudad de México' : ''));
    if (colonias.isEmpty && local != null) {
      for (final c in (local['colonias'] as List<dynamic>)) {
        colonias.add(c.toString());
      }
    }

    if (colonias.isNotEmpty || estadoFinal.isNotEmpty) {
      return CodigoPostalResponse(
        encontrado: true,
        codigoPostal: cp,
        estado: estadoFinal,
        municipio: municipioFinal,
        colonias: colonias.toList(),
        mensaje: 'Dirección encontrada',
      );
    }

    return CodigoPostalResponse(
      encontrado: false,
      codigoPostal: cp,
      estado: '',
      municipio: '',
      colonias: const [],
      mensaje: 'Código postal no encontrado; captura tu dirección manualmente',
    );
  }

  static String _normalizarEstadoMx(String raw) {
    final norm = raw.trim();
    if (norm.isEmpty) return '';
    final lower = norm.toLowerCase();
    if (lower.contains('distrito federal') || lower.contains('ciudad de mexico') || lower == 'cdmx') {
      return 'Ciudad de México';
    }
    if (lower.contains('mexico') && lower.contains('estado')) return 'Estado de México';
    if (lower.contains('nuevo leon')) return 'Nuevo León';
    if (lower.contains('queretaro')) return 'Querétaro';
    if (lower.contains('michoacan')) return 'Michoacán';
    if (lower.contains('yucatan')) return 'Yucatán';
    if (lower.contains('san luis potosi')) return 'San Luis Potosí';
    return norm;
  }

  Future<CorreoCheckResponse> verificarCorreoDisponible(String correo) async {
    final normalized = correo.trim().toLowerCase();
    final candidatos = <String>[
      _baseUrl,
      if (_baseUrl != AppConstants.renderApiUrl) AppConstants.renderApiUrl,
    ];
    for (final base in candidatos) {
      try {
        final uri = Uri.parse('$base/api/catalogos-registro/verificar-correo');
        final resp = await _client
            .post(
              uri,
              headers: const {
                'Accept': 'application/json',
                'Content-Type': 'application/json',
              },
              body: jsonEncode({'correo': normalized}),
            )
            .timeout(const Duration(seconds: 4));
        if (resp.statusCode >= 200 && resp.statusCode < 300 && resp.bodyBytes.isNotEmpty) {
          final decoded = jsonDecode(utf8.decode(resp.bodyBytes, allowMalformed: true));
          if (decoded is Map<String, dynamic>) {
            return CorreoCheckResponse.fromJson(decoded);
          }
        }
      } catch (_) {}
    }

    return CorreoCheckResponse(
      codigo: 0,
      mensaje: 'Validación local temporal',
      correo: normalized,
      registrado: false,
      disponible: true,
    );
  }
}

class DetallePagoResponsePayload {
  final String mensaje;
  final bool estadoActualizado;
  final HistorialPagoItem transaccion;

  const DetallePagoResponsePayload({
    required this.mensaje,
    required this.estadoActualizado,
    required this.transaccion,
  });
}
