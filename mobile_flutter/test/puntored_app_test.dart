import 'dart:convert';
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:local_auth/local_auth.dart';
import 'package:puntored_mobile/core/formatters.dart';
import 'package:puntored_mobile/core/input_formatters.dart';
import 'package:puntored_mobile/models/api_models.dart';
import 'package:puntored_mobile/screens/auth_screen.dart';
import 'package:puntored_mobile/screens/payment_screen.dart';
import 'package:puntored_mobile/services/api_service.dart';
import 'package:puntored_mobile/services/biometric_service.dart';
import 'package:puntored_mobile/state/app_state.dart';
import 'package:puntored_mobile/widgets/common_widgets.dart';
import 'package:shared_preferences/shared_preferences.dart';

class _MemorySecureVault implements SecureVault {
  final Map<String, String> _store = {};

  @override
  Future<void> delete(String key) async {
    _store.remove(key);
  }

  @override
  Future<String?> read(String key) async => _store[key];

  @override
  Future<void> write(String key, String value) async {
    _store[key] = value;
  }
}

class _FakeBiometricDriver implements BiometricDriver {
  bool supported;
  List<BiometricType> enrolled;
  bool authenticateResult;
  BiometricAuthException? errorToThrow;
  int authenticateCalls = 0;

  _FakeBiometricDriver({
    this.supported = true,
    this.enrolled = const [BiometricType.fingerprint, BiometricType.face],
    this.authenticateResult = true,
    this.errorToThrow,
  });

  @override
  Future<bool> get canCheckBiometrics async => supported;

  @override
  Future<List<BiometricType>> getAvailableBiometrics() async => enrolled;

  @override
  Future<bool> isDeviceSupported() async => supported;

  @override
  Future<bool> authenticate({
    required String localizedReason,
    bool biometricOnly = true,
    String? signInTitle,
    String? signInHint,
    String? cancelButton,
  }) async {
    authenticateCalls++;
    if (errorToThrow != null) throw errorToThrow!;
    return authenticateResult;
  }
}

void main() {
  group('AppFormatters', () {
    test('formatea moneda y cuentas de 18 digitos', () {
      expect(AppFormatters.formatCurrency(1250.5), r'$1,250.50');
      expect(
        AppFormatters.formatAccountNumber('400123456789012345'),
        '4001 2345 6789 0123 45',
      );
      expect(
        AppFormatters.prefijoRfcCurp(
          nombre: 'María Fernanda',
          apellidoPaterno: 'Pérez',
          apellidoMaterno: 'López',
          fechaNacimiento: '1998-07-14',
        ),
        'PELF980714',
      );
      expect(AppFormatters.esMayorDeEdad('1998-07-14'), isTrue);
      expect(AppFormatters.esMayorDeEdad('2020-01-01'), isFalse);
    });
  });

  group('Modelos Puntored H2H V2', () {
    test('parsea estados EXITOSA, RECHAZADA y NO_CONFIRMADA sin confundirlos', () {
      final validacion = ValidacionReferenciaResponse.fromJson({
        'codigo': 0,
        'mensaje': 'Referencia valida',
        'referenciaValida': true,
        'tokenValidacion': 'tok-123',
        'tipoOperacion': 'RECAUDO',
        'referencia1': '5512345678',
        'montoSugerido': 245.0,
        'montoEditable': false,
        'opciones': [
          {'codigoRegistro': '1', 'descripcionRegistro': 'Pago total', 'monto': 245.0, 'tipoMonto': 1}
        ],
      });
      expect(validacion.referenciaValida, isTrue);
      expect(validacion.tokenValidacion, 'tok-123');
      expect(validacion.opciones.single.monto, 245.0);

      final exitosa = PagoPuntoredResponse.fromJson({
        'codigo': 0,
        'mensaje': 'Pago exitoso',
        'estado': 'EXITOSA',
        'transaccionConfirmada': true,
        'idTransaccionLocal': 10,
        'codigoAutorizacion': 'AUT9988',
        'numeroCuenta': '400123456789012345',
        'nombreServicio': 'CFE',
        'referencia1': '5512345678',
        'monto': 245.0,
        'saldoAnterior': 1000.0,
        'saldoNuevo': 755.0,
        'ticket': {
          'titulo': 'TIRILLA CFE',
          'cuerpo': {'Folio': 'AUT9988'},
        },
      });
      expect(exitosa.transaccionConfirmada, isTrue);
      expect(exitosa.ticket?.cuerpo?['Folio'], 'AUT9988');

      final noConfirmada = PagoPuntoredResponse.fromJson({
        'codigo': 30,
        'mensaje': 'Timeout del proveedor',
        'estado': 'NO_CONFIRMADA',
        'transaccionConfirmada': false,
        'numeroCuenta': '400123456789012345',
        'nombreServicio': 'CFE',
        'referencia1': '5512345678',
        'monto': 245.0,
        'saldoAnterior': 1000.0,
        'saldoNuevo': 755.0,
      });
      expect(noConfirmada.estado, 'NO_CONFIRMADA');
      expect(noConfirmada.transaccionConfirmada, isFalse);
    });
  });

  group('ApiService HTTP', () {
    test('login exitoso y auto-logout al recibir HTTP 401', () async {
      bool unauthorizedCalled = false;
      final mockClient = MockClient((req) async {
        if (req.url.path.endsWith('/auth/login')) {
          expect(req.headers.containsKey('Authorization'), isFalse);
          return http.Response(
            jsonEncode({
              'jwt': 'jwt-token-demo',
              'clienteId': 42,
              'rol': 2,
              'expiraEnSegundos': 900,
            }),
            200,
          );
        }
        expect(req.headers['Authorization'], 'Bearer jwt-token-demo');
        return http.Response(
          jsonEncode({'codigo': 9, 'mensaje': 'Token expirado'}),
          401,
        );
      });

      final service = ApiService(
        client: mockClient,
        initialBaseUrl: 'https://api.test',
        onUnauthorized: () => unauthorizedCalled = true,
      );

      final session = await service.login('user@test.com', 'Password123!');
      expect(session.jwt, 'jwt-token-demo');
      service.setToken(session.jwt);

      await expectLater(
        () => service.obtenerMisCuentas(),
        throwsA(isA<ApiClientException>()),
      );
      expect(unauthorizedCalled, isTrue);
    });
  });

  group('Widgets UI', () {
    testWidgets('StatusBadge diferencia los 4 estados visuales', (tester) async {
      await tester.pumpWidget(
        const MaterialApp(
          home: Scaffold(
            body: Column(
              children: [
                StatusBadge(estado: 'EXITOSA'),
                StatusBadge(estado: 'RECHAZADA'),
                StatusBadge(estado: 'PENDIENTE'),
                StatusBadge(estado: 'NO_CONFIRMADA'),
              ],
            ),
          ),
        ),
      );

      expect(find.text('Exitosa'), findsOneWidget);
      expect(find.text('Rechazada'), findsOneWidget);
      expect(find.text('Pendiente'), findsOneWidget);
      expect(find.text('No Confirmada'), findsOneWidget);
    });

    testWidgets('AuthScreen permite alternar Login / Crear Cuenta y valida campos',
        (tester) async {
      final state = AppState(
        apiService: ApiService(
          client: MockClient((_) async => http.Response('{}', 200)),
          initialBaseUrl: 'https://api.test',
        ),
      );

      await tester.pumpWidget(
        MaterialApp(
          home: AuthScreen(appState: state),
        ),
      );

      expect(find.text('Iniciar Sesión'), findsOneWidget);
      expect(find.text('Crear Cuenta'), findsOneWidget);

      await tester.tap(find.byKey(const ValueKey('loginSubmitButton')));
      await tester.pump();
      expect(find.text('Ingresa un correo electrónico válido'), findsOneWidget);

      await tester.tap(find.text('Crear Cuenta'));
      await tester.pumpAndSettle();
      expect(find.text('Registro de Nuevo Usuario'), findsOneWidget);
    });
  });

  group('Autenticación Biométrica 2FA', () {
    test('login exige biometría cuando 2FA está activo y guarda credenciales en vault',
        () async {
      SharedPreferences.setMockInitialValues({});
      final vault = _MemorySecureVault();
      final driver = _FakeBiometricDriver();
      final bioService = BiometricService(driver: driver, vault: vault);

      final client = MockClient((req) async {
        if (req.url.path.endsWith('/auth/login')) {
          return http.Response(
            jsonEncode({
              'jwt': 'jwt-bio-ok',
              'clienteId': 1,
              'rol': 1,
              'expiraEnSegundos': 900,
            }),
            200,
          );
        }
        return http.Response('{}', 200);
      });

      final state = AppState(
        apiService: ApiService(client: client, initialBaseUrl: 'https://api.test'),
        biometricService: bioService,
      );
      addTearDown(state.dispose);
      await state.init();
      expect(state.biometricAvailable, isTrue);
      expect(state.biometric2faEnabled, isTrue);

      final session = await state.login('mijelito333@gmail.com', 'ClaveTest1!');
      expect(session.jwt, 'jwt-bio-ok');
      expect(driver.authenticateCalls, 1);
      expect(state.session, isNotNull);
      expect(state.savedBiometricEmail, 'mijelito333@gmail.com');
    });

    test('cancelar Huella / Face ID revoca sesión en servidor y bloquea el acceso',
        () async {
      SharedPreferences.setMockInitialValues({});
      final vault = _MemorySecureVault();
      final driver = _FakeBiometricDriver(
        errorToThrow: const BiometricAuthException(
          'Verificación biométrica cancelada por el usuario.',
          wasCanceled: true,
        ),
      );
      final bioService = BiometricService(driver: driver, vault: vault);
      bool logoutCalled = false;

      final client = MockClient((req) async {
        if (req.url.path.endsWith('/auth/login')) {
          return http.Response(
            jsonEncode({
              'jwt': 'jwt-temp-2fa',
              'clienteId': 1,
              'rol': 1,
              'expiraEnSegundos': 900,
            }),
            200,
          );
        }
        if (req.url.path.endsWith('/auth/logout')) {
          logoutCalled = true;
          expect(req.headers['Authorization'], 'Bearer jwt-temp-2fa');
          return http.Response('{}', 200);
        }
        return http.Response('{}', 404);
      });

      final state = AppState(
        apiService: ApiService(client: client, initialBaseUrl: 'https://api.test'),
        biometricService: bioService,
      );
      addTearDown(state.dispose);
      await state.init();

      await expectLater(
        () => state.login('mijelito333@gmail.com', 'ClaveTest1!'),
        throwsA(isA<BiometricAuthException>()),
      );
      expect(logoutCalled, isTrue);
      expect(state.session, isNull);
      expect(state.hasSavedBiometricAccount, isFalse);
    });

    test('loginWithBiometrics autentica 1-tap usando vault cifrado', () async {
      SharedPreferences.setMockInitialValues({});
      final vault = _MemorySecureVault();
      final driver = _FakeBiometricDriver();
      final bioService = BiometricService(driver: driver, vault: vault);
      await bioService.set2faEnabled(true);
      await bioService.saveCredentials('mijelito333@gmail.com', 'ClaveTest1!');

      int loginCalls = 0;
      final client = MockClient((req) async {
        if (req.url.path.endsWith('/auth/login')) {
          loginCalls++;
          final body = jsonDecode(req.body) as Map<String, dynamic>;
          expect(body['correo'], 'mijelito333@gmail.com');
          expect(body['password'], 'ClaveTest1!');
          return http.Response(
            jsonEncode({
              'jwt': 'jwt-quick-1tap',
              'clienteId': 1,
              'rol': 1,
              'expiraEnSegundos': 900,
            }),
            200,
          );
        }
        return http.Response('{}', 200);
      });

      final state = AppState(
        apiService: ApiService(client: client, initialBaseUrl: 'https://api.test'),
        biometricService: bioService,
      );
      addTearDown(state.dispose);
      await state.init();

      final session = await state.loginWithBiometrics();
      expect(driver.authenticateCalls, 1);
      expect(loginCalls, 1);
      expect(session.jwt, 'jwt-quick-1tap');
      expect(state.session, isNotNull);
    });

    test('dispositivo sin soporte ni biometría rechaza acceso rápido', () async {
      SharedPreferences.setMockInitialValues({});
      final noHwState = AppState(
        apiService: ApiService(
          client: MockClient((_) async => http.Response('{}', 200)),
          initialBaseUrl: 'https://api.test',
        ),
        biometricService: BiometricService(
          driver: _FakeBiometricDriver(supported: false, enrolled: const []),
          vault: _MemorySecureVault(),
        ),
      );
      await noHwState.init();
      expect(noHwState.biometricAvailable, isFalse);
      expect(noHwState.biometric2faEnabled, isFalse);

      final failDriver = _FakeBiometricDriver(authenticateResult: false);
      final rejectBio = BiometricService(
        driver: failDriver,
        vault: _MemorySecureVault(),
      );
      await expectLater(
        () => rejectBio.verify(localizedReason: 'Verificar'),
        throwsA(isA<BiometricAuthException>()),
      );
    });

    testWidgets('AuthScreen muestra acceso biométrico rápido y permite entrar',
        (tester) async {
      SharedPreferences.setMockInitialValues({});
      final vault = _MemorySecureVault();
      final driver = _FakeBiometricDriver();
      final bioService = BiometricService(driver: driver, vault: vault);
      await bioService.set2faEnabled(true);
      await bioService.saveCredentials('mijelito333@gmail.com', 'ClaveTest1!');

      final client = MockClient((req) async {
        if (req.url.path.endsWith('/auth/login')) {
          return http.Response(
            jsonEncode({
              'jwt': 'jwt-widget-bio',
              'clienteId': 1,
              'rol': 1,
              'expiraEnSegundos': 900,
            }),
            200,
          );
        }
        return http.Response('{}', 200);
      });

      final state = AppState(
        apiService: ApiService(client: client, initialBaseUrl: 'https://api.test'),
        biometricService: bioService,
      );
      addTearDown(state.dispose);
      await state.init();

      await tester.pumpWidget(
        MaterialApp(
          home: AuthScreen(appState: state, autoPromptBiometrics: false),
        ),
      );
      await tester.pumpAndSettle();

      expect(find.byKey(const ValueKey('biometricLoginButton')), findsOneWidget);
      expect(find.text('Entrar con Huella o Face ID'), findsOneWidget);

      await tester.tap(find.byKey(const ValueKey('biometricLoginButton')));
      await tester.pumpAndSettle();

      expect(driver.authenticateCalls, 1);
      expect(state.session, isNotNull);
    });

    testWidgets(
        'PaymentScreen permite alternar entre Huella/Face y Correo y autocompleta PIN sin SMTP',
        (tester) async {
      tester.view.physicalSize = const Size(1080, 2400);
      tester.view.devicePixelRatio = 3.0;
      addTearDown(tester.view.resetPhysicalSize);
      addTearDown(tester.view.resetDevicePixelRatio);

      SharedPreferences.setMockInitialValues({});
      final vault = _MemorySecureVault();
      final driver = _FakeBiometricDriver();
      final bioService = BiometricService(driver: driver, vault: vault);

      String? capturedMetodo2fa;
      bool? capturedBiometria;
      bool? capturedRespaldo;
      bool? capturedSimularPago;

      final client = MockClient((req) async {
        final path = req.url.path;
        if (path.endsWith('/auth/login')) {
          return http.Response(
            jsonEncode({
              'jwt': 'jwt-pay-test',
              'clienteId': 1,
              'rol': 1,
              'expiraEnSegundos': 900,
            }),
            200,
          );
        }
        if (path.endsWith('/cuentas/mias')) {
          return http.Response(
            jsonEncode({
              'cuentas': [
                {
                  'id': 1,
                  'numeroCuenta': '848380128311868821',
                  'saldo': 5000.0,
                  'estatus': 'ACTIVA',
                }
              ],
            }),
            200,
          );
        }
        if (path.endsWith('/api/catalogo/buscar')) {
          return http.Response(
            jsonEncode({
              'total': 1,
              'servicios': [
                {
                  'tipoOperacion': 'RECARGA',
                  'categoria': 'Recargas',
                  'codigoProducto': 737,
                  'nombreServicio': 'TELCEL',
                  'nombreProducto': 'Recarga 50',
                  'precioSugerido': 50.0,
                }
              ],
            }),
            200,
          );
        }
        if (path.endsWith('/pagos/validar-referencia')) {
          return http.Response(
            jsonEncode({
              'codigo': 0,
              'mensaje': 'OK',
              'referenciaValida': true,
              'trace': 'TRACE-1',
              'tokenValidacion': 'tok-val-1',
              'montoSugerido': 50.0,
              'montoEditable': true,
            }),
            200,
          );
        }
        if (path.endsWith('/pagos/enviar-pin')) {
          return http.Response(
            jsonEncode({
              'codigo': 0,
              'mensaje': 'Servidor sin proveedor de correo activo',
              'numeroCuenta': '848380128311868821',
              'correoDestino': 'mi***@gmail.com',
              'expiraEnSegundos': 300,
              'correoEnviado': false,
              'pin2fa': '654321',
            }),
            200,
          );
        }
        if (path.endsWith('/pagos/puntored')) {
          final body = jsonDecode(req.body) as Map<String, dynamic>;
          capturedMetodo2fa = body['metodo2fa']?.toString();
          capturedBiometria = body['biometriaVerificada'] as bool?;
          capturedRespaldo = body['usarRespaldoSimulado'] as bool?;
          capturedSimularPago = body['simularPago'] as bool?;
          final esSimulada = capturedRespaldo == true;
          return http.Response(
            jsonEncode({
              'codigo': 0,
              'mensaje': 'Simulación de pago aplicada exitosamente',
              'estado': 'EXITOSA',
              'transaccionConfirmada': true,
              'simulada': esSimulada,
              'proveedor': esSimulada ? 'GESTOPAGO_SIMULADO' : 'GESTOPAGO',
              'idTransaccionLocal': 99,
              'numeroCuenta': '848380128311868821',
              'nombreServicio': 'TELCEL',
              'nombreProducto': 'Recarga 50',
              'referencia1': '5512345678',
              'monto': 50.0,
              'saldoAnterior': 5000.0,
              'saldoNuevo': 4950.0,
            }),
            200,
            headers: {'content-type': 'application/json; charset=utf-8'},
          );
        }
        return http.Response('{}', 200);
      });

      final state = AppState(
        apiService: ApiService(client: client, initialBaseUrl: 'https://api.test'),
        biometricService: bioService,
      );
      addTearDown(state.dispose);
      await state.init();
      await state.login('mijelito333@gmail.com', 'ClavePruebaDemo1!');

      await tester.pumpWidget(
        MaterialApp(
          home: Scaffold(
            body: PaymentScreen(
              appState: state,
              onPickFromCatalog: () {},
              onOpenHistory: () {},
            ),
          ),
        ),
      );
      await tester.pumpAndSettle();

      // Ingresar referencia y validar
      await tester.enterText(
          find.byKey(const ValueKey('payReferenceField')), '5512345678');
      final mainScrollable = find.byType(Scrollable).first;
      final validateBtn = find.byKey(const ValueKey('validateRefButton'));
      await tester.scrollUntilVisible(validateBtn, 200,
          scrollable: mainScrollable);
      await tester.ensureVisible(validateBtn);
      await tester.pumpAndSettle();
      await tester.tap(validateBtn);
      await tester.pumpAndSettle();

      // Abrir diálogo de confirmación explícita
      final openBtn = find.byKey(const ValueKey('openConfirmPaymentButton'));
      await tester.scrollUntilVisible(openBtn, 200, scrollable: mainScrollable);
      await tester.ensureVisible(openBtn);
      await tester.pumpAndSettle();
      await tester.tap(openBtn);
      await tester.pumpAndSettle();

      // Usa directamente el switch global (sin toggle duplicado Real/Simulación) y Huella/Face seleccionado
      expect(find.byKey(const ValueKey('paymentSimulationToggle')), findsNothing);
      expect(find.text('Oficial + Respaldo IP'), findsOneWidget);
      expect(find.byKey(const ValueKey('payment2faMethodToggle')), findsOneWidget);
      expect(find.byKey(const ValueKey('biometricPaymentBox')), findsOneWidget);
      expect(find.text('Autorizar con Huella'), findsOneWidget);

      // Cambiar toggle a Correo y solicitar PIN
      await tester.tap(find.text('Correo'));
      await tester.pumpAndSettle();
      final sendPinBtn = find.byKey(const ValueKey('sendPinEmailButton'));
      expect(sendPinBtn, findsOneWidget);
      await tester.ensureVisible(sendPinBtn);
      await tester.pumpAndSettle();

      await tester.tap(sendPinBtn);
      await tester.pumpAndSettle();
      expect(find.textContaining('PIN temporal autocompletado: 654321'), findsOneWidget);

      // Volver a Huella/Face, marcar checkbox y autorizar pago simulado biométrico
      await tester.ensureVisible(find.text('Huella/Face'));
      await tester.tap(find.text('Huella/Face'));
      await tester.pumpAndSettle();
      final checkBox = find.byKey(const ValueKey('confirmExplicitCheckbox'));
      await tester.ensureVisible(checkBox);
      await tester.tap(checkBox);
      await tester.pumpAndSettle();

      await tester.tap(find.byKey(const ValueKey('authorizePaymentButton')));
      await tester.pumpAndSettle();

      expect(driver.authenticateCalls, 2); // 1 en login + 1 al autorizar pago
      expect(capturedMetodo2fa, 'BIOMETRIA_MOVIL');
      expect(capturedBiometria, isTrue);
      expect(capturedRespaldo, isTrue);
      expect(capturedSimularPago, isNull);
      await tester.scrollUntilVisible(
        find.text('Resultado de la Operación'),
        200,
        scrollable: mainScrollable,
      );
      expect(find.text('Resultado de la Operación'), findsOneWidget);
      expect(find.textContaining('Simulación transparente'), findsOneWidget);
    });

    test('switch global usarRespaldoSimulado persiste preferencia y viaja en peticiones', () async {
      SharedPreferences.setMockInitialValues({});
      bool? capturedFallbackCatalogo;
      bool? capturedFallbackValidacion;
      bool? capturedFallbackPago;

      final client = MockClient((req) async {
        final path = req.url.path;
        if (path.endsWith('/api/catalogo/buscar')) {
          final body = jsonDecode(req.body) as Map<String, dynamic>;
          capturedFallbackCatalogo = body['usarRespaldoSimulado'] as bool?;
          return http.Response(
            jsonEncode({
              'codigo': 0,
              'mensaje': 'Respuesta real GestoPago [05]: Origen Valido',
              'fuenteDatos': 'GESTOPAGO_MX_OFICIAL',
              'falloProveedorOficial': true,
              'codigoRespuestaProveedor': '05',
              'mensajeProveedor': 'Origen Valido',
              'respuestaRealProveedor': '<RESPONSE><MENSAJE><CODIGO>05</CODIGO></MENSAJE></RESPONSE>',
              'servicios': [],
            }),
            200,
            headers: {'content-type': 'application/json; charset=utf-8'},
          );
        }
        if (path.endsWith('/pagos/validar-referencia')) {
          final body = jsonDecode(req.body) as Map<String, dynamic>;
          capturedFallbackValidacion = body['usarRespaldoSimulado'] as bool?;
          return http.Response(
            jsonEncode({
              'codigo': 28,
              'mensaje': 'Respuesta real GestoPago [05]: Origen Valido',
              'referenciaValida': false,
              'tipoOperacion': 'RECAUDO',
              'referencia1': '123456789012',
              'codigoRespuestaConvenio': '05',
              'respuestaRealProveedor': '<RESPONSE><MENSAJE><CODIGO>05</CODIGO></MENSAJE></RESPONSE>',
            }),
            200,
            headers: {'content-type': 'application/json; charset=utf-8'},
          );
        }
        if (path.endsWith('/pagos/puntored')) {
          final body = jsonDecode(req.body) as Map<String, dynamic>;
          capturedFallbackPago = body['usarRespaldoSimulado'] as bool?;
          return http.Response(
            jsonEncode({
              'codigo': 29,
              'mensaje':
                  'Código 05: Origen Valido — La IP del servidor no está autorizada por GestoPago en este momento.',
              'estado': 'RECHAZADA',
              'transaccionConfirmada': false,
              'simulada': false,
              'proveedor': 'GESTOPAGO',
              'codigoRespuestaProveedor': '05',
              'mensajeProveedor':
                  'Código 05: Origen Valido — La IP del servidor no está autorizada por GestoPago en este momento.',
              'numeroCuenta': '848380128311868821',
              'nombreServicio': 'AT&T',
              'referencia1': '5512345678',
              'monto': 50.0,
              'saldoAnterior': 5000.0,
              'saldoNuevo': 5000.0,
            }),
            200,
            headers: {'content-type': 'application/json; charset=utf-8'},
          );
        }
        return http.Response('{}', 200);
      });

      final state = AppState(
        apiService: ApiService(client: client, initialBaseUrl: 'https://api.test'),
        biometricService: BiometricService(
          driver: _FakeBiometricDriver(),
          vault: _MemorySecureVault(),
        ),
      );
      addTearDown(state.dispose);
      await state.init();
      expect(state.usarRespaldoSimulado, isTrue);

      await state.setUsarRespaldoSimulado(false);
      expect(state.usarRespaldoSimulado, isFalse);

      final cat = await state.api.buscarCatalogo(
        usarRespaldoSimulado: state.usarRespaldoSimulado,
      );
      expect(capturedFallbackCatalogo, isFalse);
      expect(cat.falloProveedorOficial, isTrue);
      expect(cat.codigoRespuestaProveedor, '05');

      final val = await state.api.validarReferencia({
        'tipoOperacion': 'RECAUDO',
        'referencia1': '123456789012',
        'usarRespaldoSimulado': state.usarRespaldoSimulado,
      });
      expect(capturedFallbackValidacion, isFalse);
      expect(val.referenciaValida, isFalse);

      final pago = await state.api.realizarPagoPuntored({
        'numeroCuenta': '848380128311868821',
        'usarRespaldoSimulado': state.usarRespaldoSimulado,
      });
      expect(capturedFallbackPago, isFalse);
      expect(pago.estado, 'RECHAZADA');
      expect(pago.esSimulada, isFalse);
      expect(pago.mensaje, contains('Origen Valido'));
      expect(pago.mensaje, isNot(contains('<RESPONSE>')));
    });

    test('InputFormatters impiden multiples espacios, caracteres SQL/HTML y letras en montos', () {
      final nameFormatter = SingleSpaceTextFormatter(lettersOnly: true, maxLength: 50);

      // Permite "Miguel Ibarra", colapsa múltiples espacios al pegar o escribir y quita espacios iniciales
      final pasted = nameFormatter.formatEditUpdate(
        const TextEditingValue(text: ''),
        const TextEditingValue(
          text: '   Miguel       Ibarra   ',
          selection: TextSelection.collapsed(offset: 25),
        ),
      );
      expect(pasted.text, 'Miguel Ibarra ');

      // Intentar teclear un segundo espacio seguido mantiene sin cambios el texto previo
      final secondSpace = nameFormatter.formatEditUpdate(
        const TextEditingValue(
          text: 'Miguel ',
          selection: TextSelection.collapsed(offset: 7),
        ),
        const TextEditingValue(
          text: 'Miguel  ',
          selection: TextSelection.collapsed(offset: 8),
        ),
      );
      expect(secondSpace.text, 'Miguel ');

      // Neutraliza dígitos, comillas SQL y símbolos en nombres
      final sqliName = nameFormatter.formatEditUpdate(
        const TextEditingValue(text: ''),
        const TextEditingValue(
          text: "Miguel'; DROP TABLE clientes;-- 123",
          selection: TextSelection.collapsed(offset: 35),
        ),
      );
      expect(sqliName.text, isNot(contains("'")));
      expect(sqliName.text, isNot(contains(';')));
      expect(sqliName.text, isNot(contains('1')));

      // NoWhitespaceFormatter bloquea espacios y etiquetas HTML
      final noWs = NoWhitespaceFormatter(maxLength: 72);
      final pwdVal = noWs.formatEditUpdate(
        const TextEditingValue(text: ''),
        const TextEditingValue(
          text: '  Cla ve<123>  ',
          selection: TextSelection.collapsed(offset: 15),
        ),
      );
      expect(pwdVal.text, 'Clave123');

      // DecimalInputFormatter limita a decimales válidos positivos
      final decimalFmt = DecimalInputFormatter(maxIntegerDigits: 6, maxDecimalDigits: 2);
      final dec = decimalFmt.formatEditUpdate(
        const TextEditingValue(text: ''),
        const TextEditingValue(
          text: 'abc125,459',
          selection: TextSelection.collapsed(offset: 10),
        ),
      );
      expect(dec.text, '125.45');
    });

    test('CURP/RFC con 3 nombres, validacion estricta de correo y ticket -1 / UPC / leyenda', () {
      final curp = AppFormatters.calcularCurpCompleta(
        nombresCompletos: 'Jose Maria Antonio',
        apellidoPaterno: 'Ñañez',
        apellidoMaterno: 'Aguilar',
        fechaNacimiento: '1990-05-15',
        sexo: 'H',
        entidadNacimiento: 'GT',
      );
      expect(curp.length, 18);
      expect(curp.startsWith('XAAA900515HGT'), isTrue);

      final rfc = AppFormatters.calcularRfcCompleto(
        nombresCompletos: 'Jose Maria Antonio',
        apellidoPaterno: 'Ñañez',
        apellidoMaterno: 'Aguilar',
        fechaNacimiento: '1990-05-15',
      );
      expect(rfc.length, 13);
      expect(rfc.startsWith('XAAA900515'), isTrue);

      expect(AppFormatters.isStrictEmail('usuario@gmail.com'), isTrue);
      expect(AppFormatters.isStrictEmail('alumno@utng.edu.mx'), isTrue);
      expect(AppFormatters.isStrictEmail('error@gmial.com'), isFalse);
      expect(AppFormatters.isStrictEmail('mal@dominio.con'), isFalse);

      final rejected = PagoPuntoredResponse.fromJson({
        'codigo': 24,
        'mensaje': 'Operación rechazada',
        'estado': 'RECHAZADA',
        'transaccionConfirmada': false,
        'simulada': true,
        'numeroCuenta': '848380128311868821',
        'nombreServicio': 'AT&T',
        'nombreProducto': 'AT&T \$50',
        'referencia1': '5512345678',
        'monto': 50.0,
        'saldoAnterior': 500.0,
        'saldoNuevo': 500.0,
        'upc': 'GP2611270001234',
        'indicadorResultado': -1,
        'leyenda': 'Para quejas llame al 800 101 0288',
        'comprobanteEnviadoCorreo': true,
        'correoComprobante': 'a***@gmail.com',
        'ticket': {
          'titulo': 'OPERACIÓN RECHAZADA (-1)',
          'cuerpo': {
            'Producto': 'AT&T \$50',
            'Estado': 'Operación Rechazada',
            'Resultado (-1 / 1)': '-1',
            'UPC': 'GP2611270001234',
          },
        },
      });
      expect(rejected.indicadorResultado, -1);
      expect(rejected.upc, 'GP2611270001234');
      expect(rejected.comprobanteEnviadoCorreo, isTrue);
      expect(rejected.ticket?.cuerpo?['Resultado (-1 / 1)'], '-1');
    });

    test('ApiService.consultarCodigoPostal hace fallback automatico a Zippopotam/Nominatim si backend no responde', () async {
      final mockClient = MockClient((request) async {
        final url = request.url.toString();
        if (url.contains('/api/catalogos-registro/codigo-postal')) {
          return http.Response('{"codigo":404,"mensaje":"No encontrado"}', 404);
        }
        if (url.contains('api.zippopotam.us/mx/37800')) {
          return http.Response(
            jsonEncode({
              'country': 'Mexico',
              'post code': '37800',
              'places': [
                {'place name': '15 de Septiembre', 'state': 'Guanajuato'},
                {'place name': 'Ciudad Dolores Hidalgo', 'state': 'Guanajuato'},
              ],
            }),
            200,
          );
        }
        if (url.contains('nominatim.openstreetmap.org')) {
          return http.Response(
            jsonEncode([
              {
                'address': {
                  'county': 'Dolores Hidalgo',
                  'state': 'Guanajuato',
                },
              },
            ]),
            200,
          );
        }
        return http.Response('{}', 404);
      });

      final api = ApiService(
        client: mockClient,
        initialBaseUrl: 'https://puntored-prueba-maai-gids6102.onrender.com',
      );
      final res = await api.consultarCodigoPostal('37800');
      expect(res.encontrado, isTrue);
      expect(res.estado, 'Guanajuato');
      expect(res.municipio, 'Dolores Hidalgo');
      expect(res.colonias, containsAll(['15 de Septiembre', 'Ciudad Dolores Hidalgo']));
    });

    test('ApiService.verificarCorreoDisponible detecta correo duplicado y disponible', () async {
      final mockClient = MockClient((request) async {
        expect(request.url.path, '/api/catalogos-registro/verificar-correo');
        final body = jsonDecode(request.body) as Map<String, dynamic>;
        final correo = (body['correo'] ?? '').toString().toLowerCase();
        if (correo == 'repetido@gmail.com') {
          return http.Response.bytes(
            utf8.encode(
              jsonEncode({
                'codigo': 0,
                'mensaje': 'Este correo electrónico ya está registrado en la base de datos.',
                'correo': correo,
                'registrado': true,
                'disponible': false,
              }),
            ),
            200,
            headers: const {'content-type': 'application/json; charset=utf-8'},
          );
        }
        return http.Response.bytes(
          utf8.encode(
            jsonEncode({
              'codigo': 0,
              'mensaje': 'Correo electrónico disponible.',
              'correo': correo,
              'registrado': false,
              'disponible': true,
            }),
          ),
          200,
          headers: const {'content-type': 'application/json; charset=utf-8'},
        );
      });

      final api = ApiService(
        client: mockClient,
        initialBaseUrl: 'https://puntored-prueba-maai-gids6102.onrender.com',
      );
      final dup = await api.verificarCorreoDisponible('REPETIDO@gmail.com');
      expect(dup.registrado, isTrue);
      expect(dup.disponible, isFalse);
      expect(dup.mensaje, contains('ya está registrado'));

      final ok = await api.verificarCorreoDisponible('nuevo.cliente@gmail.com');
      expect(ok.registrado, isFalse);
      expect(ok.disponible, isTrue);
    });
  });
}
