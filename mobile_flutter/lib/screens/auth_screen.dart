import 'dart:async';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import '../core/constants.dart';
import '../core/formatters.dart';
import '../core/input_formatters.dart';
import '../models/api_models.dart';
import '../services/biometric_service.dart';
import '../state/app_state.dart';
import '../widgets/common_widgets.dart';

class AuthScreen extends StatefulWidget {
  final AppState appState;
  final bool autoPromptBiometrics;

  const AuthScreen({
    super.key,
    required this.appState,
    this.autoPromptBiometrics = true,
  });

  @override
  State<AuthScreen> createState() => _AuthScreenState();
}

class _AuthScreenState extends State<AuthScreen> {
  bool _isLogin = true;
  bool _loading = false;
  bool _obscureLoginPwd = true;
  bool _obscureRegPwd = true;
  bool _useBiometric2fa = true;
  bool _autoPromptDispatched = false;
  String? _errorMessage;
  String? _successMessage;

  // Login controllers
  final _loginFormKey = GlobalKey<FormState>();
  final _loginEmailCtrl = TextEditingController();
  final _loginPwdCtrl = TextEditingController();

  // Register controllers
  final _regFormKey = GlobalKey<FormState>();
  final _regCorreoFieldKey = GlobalKey<FormFieldState<String>>();
  final _nombreCtrl = TextEditingController();
  final _segundoNombreCtrl = TextEditingController();
  final _tercerNombreCtrl = TextEditingController();
  bool _mostrarTercerNombre = false;
  final _paternoCtrl = TextEditingController();
  final _maternoCtrl = TextEditingController();
  final _fechaNacCtrl = TextEditingController();
  final _curpCtrl = TextEditingController();
  final _rfcCtrl = TextEditingController();
  final _regCorreoCtrl = TextEditingController();
  final _telMovilCtrl = TextEditingController();
  final _telAltCtrl = TextEditingController();
  final _ocupacionOtroCtrl = TextEditingController();
  final _empresaCtrl = TextEditingController();
  final _regPwdCtrl = TextEditingController();

  // Domicilio controllers
  final _calleCtrl = TextEditingController();
  final _numExtCtrl = TextEditingController();
  final _numIntCtrl = TextEditingController();
  final _coloniaCtrl = TextEditingController();
  final _municipioCtrl = TextEditingController();
  final _estadoCtrl = TextEditingController();
  final _cpCtrl = TextEditingController();

  String _sexo = 'H';
  String _entidadNacimiento = 'GT';
  bool _curpManual = false;
  bool _rfcManual = false;
  bool _cpLoading = false;
  String? _cpStatus;

  Timer? _emailCheckTimer;
  bool _correoChecking = false;
  String? _correoDuplicadoMsg;
  bool _correoDisponibleOk = false;
  String _ultimoCorreoConsultado = '';

  List<String> _paisesOpts = AppConstants.paises;
  List<String> _nacionalidadesOpts = AppConstants.nacionalidades;
  List<String> _profesionesOpts = AppConstants.profesiones;
  List<RangoIngresoItem> _rangosIngresoOpts = AppConstants.rangosIngreso
      .map((m) => RangoIngresoItem(
            id: m['id']?.toString() ?? '',
            etiqueta: m['etiqueta']?.toString() ?? '',
            valor: (m['valor'] as num?)?.toDouble() ?? 15000.0,
          ))
      .toList();
  List<EntidadFederativaItem> _estadosCurpOpts = AppConstants.estadosMexicoCurp
      .map((m) => EntidadFederativaItem(
            clave: m['clave'] ?? 'GT',
            nombre: m['nombre'] ?? '',
          ))
      .toList();

  String? _profesionSel;
  double _rangoIngresoValor = 15000.0;
  List<String> _coloniasDisponibles = [];
  String? _coloniaSel;

  String _nacionalidad = AppConstants.nacionalidades.first;
  String _estadoCivil = AppConstants.estadosCiviles.first;
  String _pais = AppConstants.paises.first;

  @override
  void initState() {
    super.initState();
    _useBiometric2fa = widget.appState.biometricAvailable
        ? widget.appState.biometric2faEnabled
        : false;
    final savedEmail = widget.appState.savedBiometricEmail;
    if (savedEmail != null &&
        savedEmail.isNotEmpty &&
        _loginEmailCtrl.text.isEmpty) {
      _loginEmailCtrl.text = savedEmail;
    }
    _cargarCatalogosRegistro();
    if (widget.autoPromptBiometrics &&
        widget.appState.biometricAvailable &&
        widget.appState.hasSavedBiometricAccount &&
        widget.appState.biometric2faEnabled &&
        !widget.appState.lastLogoutWasManual) {
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (!mounted || _autoPromptDispatched || _loading) return;
        _autoPromptDispatched = true;
        _submitBiometricLogin(silentOnCancel: true);
      });
    }
  }

  Future<void> _cargarCatalogosRegistro() async {
    try {
      final res = await widget.appState.api.obtenerCatalogosRegistro();
      if (!mounted) return;
      setState(() {
        if (res.paises.isNotEmpty) {
          _paisesOpts = res.paises;
          if (!_paisesOpts.contains(_pais)) _pais = _paisesOpts.first;
        }
        if (res.nacionalidades.isNotEmpty) {
          _nacionalidadesOpts = res.nacionalidades;
          if (!_nacionalidadesOpts.contains(_nacionalidad)) {
            _nacionalidad = _nacionalidadesOpts.first;
          }
        }
        if (res.profesiones.isNotEmpty) {
          _profesionesOpts = res.profesiones;
        }
        if (res.rangosIngreso.isNotEmpty) {
          _rangosIngresoOpts = res.rangosIngreso;
          if (!_rangosIngresoOpts.any((r) => r.valor == _rangoIngresoValor)) {
            _rangoIngresoValor = _rangosIngresoOpts.first.valor;
          }
        }
        if (res.estadosMexico.isNotEmpty) {
          _estadosCurpOpts = res.estadosMexico;
        }
      });
    } catch (_) {
      // Mantiene los catalogos locales de respaldo
    }
  }

  String get _nombresCombinados => [
        _nombreCtrl.text.trim(),
        _segundoNombreCtrl.text.trim(),
        if (_mostrarTercerNombre) _tercerNombreCtrl.text.trim(),
      ].where((s) => s.isNotEmpty).join(' ');

  void _recalcularCurpRfc({bool force = false}) {
    if (force) {
      _curpManual = false;
      _rfcManual = false;
    }
    final prefix = AppFormatters.prefijoRfcCurp(
      nombre: _nombresCombinados,
      apellidoPaterno: _paternoCtrl.text,
      apellidoMaterno: _maternoCtrl.text,
      fechaNacimiento: _fechaNacCtrl.text,
    );
    if (prefix.length != 10) return;
    if (!_curpManual) {
      final autoCurp = AppFormatters.calcularCurpCompleta(
        nombresCompletos: _nombresCombinados,
        apellidoPaterno: _paternoCtrl.text,
        apellidoMaterno: _maternoCtrl.text,
        fechaNacimiento: _fechaNacCtrl.text,
        sexo: _sexo,
        entidadNacimiento: _entidadNacimiento,
      );
      if (autoCurp.isNotEmpty && _curpCtrl.text != autoCurp) {
        _curpCtrl.text = autoCurp;
      }
    }
    if (!_rfcManual) {
      final autoRfc = AppFormatters.calcularRfcCompleto(
        nombresCompletos: _nombresCombinados,
        apellidoPaterno: _paternoCtrl.text,
        apellidoMaterno: _maternoCtrl.text,
        fechaNacimiento: _fechaNacCtrl.text,
      );
      if (autoRfc.isNotEmpty && _rfcCtrl.text != autoRfc) {
        _rfcCtrl.text = autoRfc;
      }
    }
  }

  Future<void> _consultarCodigoPostal(String cp) async {
    if (!RegExp(r'^\d{5}$').hasMatch(cp)) {
      setState(() {
        _cpStatus = null;
        _cpLoading = false;
      });
      return;
    }
    setState(() {
      _cpLoading = true;
      _cpStatus = 'Buscando CP $cp...';
    });
    try {
      final res = await widget.appState.api.consultarCodigoPostal(cp);
      if (!mounted || _cpCtrl.text.trim() != cp) return;
      setState(() {
        _cpLoading = false;
        if (res.encontrado) {
          if (res.estado.isNotEmpty) _estadoCtrl.text = res.estado;
          if (res.municipio.isNotEmpty) _municipioCtrl.text = res.municipio;
          _coloniasDisponibles = res.colonias;
          if (res.colonias.isNotEmpty) {
            _coloniaSel = res.colonias.first;
            _coloniaCtrl.text = res.colonias.first;
          } else {
            _coloniaSel = '__OTRA__';
          }
          _cpStatus =
              'Dirección autocompletada (${res.colonias.length} colonia${res.colonias.length == 1 ? '' : 's'})';
        } else {
          _coloniasDisponibles = [];
          _coloniaSel = '__OTRA__';
          _cpStatus = res.mensaje.isNotEmpty
              ? res.mensaje
              : 'CP no encontrado; captura tu colonia manualmente';
        }
      });
    } catch (_) {
      if (!mounted) return;
      setState(() {
        _cpLoading = false;
        _coloniasDisponibles = [];
        _coloniaSel = '__OTRA__';
        _cpStatus = 'Sin conexión al servicio de CP; captura manual habilitada';
      });
    }
  }

  @override
  void dispose() {
    _emailCheckTimer?.cancel();
    _loginEmailCtrl.dispose();
    _loginPwdCtrl.dispose();
    _nombreCtrl.dispose();
    _segundoNombreCtrl.dispose();
    _tercerNombreCtrl.dispose();
    _paternoCtrl.dispose();
    _maternoCtrl.dispose();
    _fechaNacCtrl.dispose();
    _curpCtrl.dispose();
    _rfcCtrl.dispose();
    _regCorreoCtrl.dispose();
    _telMovilCtrl.dispose();
    _telAltCtrl.dispose();
    _ocupacionOtroCtrl.dispose();
    _empresaCtrl.dispose();
    _regPwdCtrl.dispose();
    _calleCtrl.dispose();
    _numExtCtrl.dispose();
    _numIntCtrl.dispose();
    _coloniaCtrl.dispose();
    _municipioCtrl.dispose();
    _estadoCtrl.dispose();
    _cpCtrl.dispose();
    super.dispose();
  }

  static final RegExp _pwdNoSpacesRe =
      RegExp(r'^(?=.*[A-Z])(?=.*[a-z])(?=.*\d)\S{8,72}$');

  String _cleanSpaces(String raw) =>
      raw.trim().replaceAll(RegExp(r'\s+'), ' ');

  Future<void> _submitLogin() async {
    if (!(_loginFormKey.currentState?.validate() ?? false)) return;
    setState(() {
      _loading = true;
      _errorMessage = null;
      _successMessage = null;
    });
    try {
      await widget.appState.login(
        _loginEmailCtrl.text.trim().toLowerCase(),
        _loginPwdCtrl.text.trim(),
        enableBiometric2fa:
            widget.appState.biometricAvailable ? _useBiometric2fa : false,
      );
    } catch (e) {
      if (mounted) {
        setState(() => _errorMessage = e.toString());
      }
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  Future<void> _submitBiometricLogin({bool silentOnCancel = false}) async {
    if (_loading) return;
    setState(() {
      _loading = true;
      _errorMessage = null;
      _successMessage = null;
    });
    try {
      await widget.appState.loginWithBiometrics();
    } on BiometricAuthException catch (e) {
      if (mounted) {
        setState(() {
          if (silentOnCancel && e.wasCanceled) {
            _successMessage =
                'Verificación pendiente: toca entrar con huella/Face ID o usa tu contraseña.';
          } else {
            _errorMessage = e.message;
          }
        });
      }
    } catch (e) {
      if (mounted) {
        setState(() => _errorMessage = e.toString());
      }
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  Future<void> _pickBirthDate() async {
    final now = DateTime.now();
    final initial = DateTime(now.year - 25, now.month, now.day);
    final picked = await showDatePicker(
      context: context,
      initialDate: initial,
      firstDate: DateTime(1920, 1, 1),
      lastDate: now,
    );
    if (picked != null) {
      final y = picked.year.toString().padLeft(4, '0');
      final m = picked.month.toString().padLeft(2, '0');
      final d = picked.day.toString().padLeft(2, '0');
      setState(() {
        _fechaNacCtrl.text = '$y-$m-$d';
        _recalcularCurpRfc();
      });
    }
  }

  void _onRegCorreoChanged(String raw) {
    _emailCheckTimer?.cancel();
    final correo = raw.trim().toLowerCase();
    if (!AppFormatters.isStrictEmail(correo)) {
      if (_correoChecking ||
          _correoDuplicadoMsg != null ||
          _correoDisponibleOk ||
          _ultimoCorreoConsultado.isNotEmpty) {
        setState(() {
          _correoChecking = false;
          _correoDuplicadoMsg = null;
          _correoDisponibleOk = false;
          _ultimoCorreoConsultado = '';
        });
      }
      return;
    }
    if (correo == _ultimoCorreoConsultado && !_correoChecking) return;

    setState(() {
      _correoChecking = true;
      _correoDuplicadoMsg = null;
      _correoDisponibleOk = false;
    });
    _emailCheckTimer = Timer(const Duration(milliseconds: 400), () async {
      final res = await widget.appState.api.verificarCorreoDisponible(correo);
      if (!mounted || _regCorreoCtrl.text.trim().toLowerCase() != correo) return;
      setState(() {
        _correoChecking = false;
        _ultimoCorreoConsultado = correo;
        if (res.registrado) {
          _correoDuplicadoMsg = res.mensaje.isNotEmpty
              ? res.mensaje
              : 'Este correo electrónico ya está registrado en la base de datos.';
          _correoDisponibleOk = false;
        } else {
          _correoDuplicadoMsg = null;
          _correoDisponibleOk = res.disponible;
        }
      });
      _regCorreoFieldKey.currentState?.validate();
    });
  }

  Future<void> _submitRegister() async {
    if (!(_regFormKey.currentState?.validate() ?? false)) return;
    if (_correoDuplicadoMsg != null) {
      setState(() => _errorMessage = _correoDuplicadoMsg);
      return;
    }
    if (!AppFormatters.esMayorDeEdad(_fechaNacCtrl.text.trim())) {
      setState(() => _errorMessage = 'El cliente debe ser mayor de 18 años.');
      return;
    }

    final correoNorm = _regCorreoCtrl.text.trim().toLowerCase();
    if (!_correoDisponibleOk || _ultimoCorreoConsultado != correoNorm) {
      setState(() => _correoChecking = true);
      final dupCheck = await widget.appState.api.verificarCorreoDisponible(correoNorm);
      if (!mounted) return;
      setState(() {
        _correoChecking = false;
        _ultimoCorreoConsultado = correoNorm;
      });
      if (dupCheck.registrado) {
        final msg = dupCheck.mensaje.isNotEmpty
            ? dupCheck.mensaje
            : 'Este correo electrónico ya está registrado en la base de datos.';
        setState(() {
          _correoDuplicadoMsg = msg;
          _correoDisponibleOk = false;
          _errorMessage = msg;
        });
        _regCorreoFieldKey.currentState?.validate();
        return;
      }
    }

    final ocupacionFinal = _profesionSel == '__OTRA__'
        ? _cleanSpaces(_ocupacionOtroCtrl.text)
        : (_profesionSel ?? '').trim();
    final coloniaFinal =
        (_coloniasDisponibles.isNotEmpty && _coloniaSel != null && _coloniaSel != '__OTRA__')
            ? _coloniaSel!
            : _cleanSpaces(_coloniaCtrl.text);

    setState(() {
      _loading = true;
      _errorMessage = null;
      _successMessage = null;
    });

    final payload = <String, dynamic>{
      'nombre': _cleanSpaces(_nombreCtrl.text),
      if (_cleanSpaces(_segundoNombreCtrl.text).isNotEmpty)
        'segundoNombre': _cleanSpaces(_segundoNombreCtrl.text),
      if (_mostrarTercerNombre && _cleanSpaces(_tercerNombreCtrl.text).isNotEmpty)
        'tercerNombre': _cleanSpaces(_tercerNombreCtrl.text),
      'apellidoPaterno': _cleanSpaces(_paternoCtrl.text),
      'apellidoMaterno': _cleanSpaces(_maternoCtrl.text),
      'fechaNacimiento': _fechaNacCtrl.text.trim(),
      'curp': _curpCtrl.text.trim().toUpperCase(),
      'rfc': _rfcCtrl.text.trim().toUpperCase(),
      'sexo': _sexo,
      'nacionalidad': _nacionalidad,
      'estadoCivil': _estadoCivil,
      'correo': _regCorreoCtrl.text.trim().toLowerCase(),
      'telefonoMovil': _telMovilCtrl.text.trim(),
      if (_telAltCtrl.text.trim().isNotEmpty)
        'telefonoAlternativo': _telAltCtrl.text.trim(),
      'ocupacion': ocupacionFinal,
      'empresa': _cleanSpaces(_empresaCtrl.text),
      'ingresoMensual': _rangoIngresoValor,
      'password': _regPwdCtrl.text.trim(),
      'domicilio': {
        'calle': _cleanSpaces(_calleCtrl.text),
        'numeroExterior': _cleanSpaces(_numExtCtrl.text),
        if (_cleanSpaces(_numIntCtrl.text).isNotEmpty)
          'numeroInterior': _cleanSpaces(_numIntCtrl.text),
        'colonia': coloniaFinal,
        'municipio': _cleanSpaces(_municipioCtrl.text),
        'estado': _cleanSpaces(_estadoCtrl.text),
        'codigoPostal': _cpCtrl.text.trim(),
        'pais': _pais,
      },
    };

    try {
      final resp = await widget.appState.api.registrarClientePublico(payload);
      final cuenta = resp['numeroCuenta']?.toString() ?? '';
      if (mounted) {
        setState(() {
          _loginEmailCtrl.text = _regCorreoCtrl.text.trim();
          _isLogin = true;
          _successMessage = cuenta.isNotEmpty
              ? 'Registro exitoso. Se creó tu cuenta $cuenta. Ya puedes iniciar sesión.'
              : (resp['mensaje']?.toString() ??
                  'Registro exitoso. Ya puedes iniciar sesión con tus credenciales.');
        });
      }
    } catch (e) {
      if (mounted) setState(() => _errorMessage = e.toString());
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    final tt = Theme.of(context).textTheme;
    final prefixHint = AppFormatters.prefijoRfcCurp(
      nombre: _nombresCombinados,
      apellidoPaterno: _paternoCtrl.text,
      apellidoMaterno: _maternoCtrl.text,
      fechaNacimiento: _fechaNacCtrl.text,
    );

    return Scaffold(
      body: SafeArea(
        child: Center(
          child: SingleChildScrollView(
            padding: const EdgeInsets.all(20),
            child: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 540),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  Row(
                    children: [
                      Expanded(
                        child: Row(
                          children: [
                            Container(
                              padding: const EdgeInsets.all(10),
                              decoration: BoxDecoration(
                                color: cs.primary,
                                borderRadius: BorderRadius.circular(14),
                              ),
                              child: Icon(Icons.bolt_rounded, color: cs.onPrimary, size: 28),
                            ),
                            const SizedBox(width: 12),
                            Expanded(
                              child: Column(
                                crossAxisAlignment: CrossAxisAlignment.start,
                                children: [
                                  Text(
                                    'PuntoRed',
                                    maxLines: 1,
                                    overflow: TextOverflow.ellipsis,
                                    style: tt.headlineSmall?.copyWith(fontWeight: FontWeight.bold),
                                  ),
                                  Text(
                                    'Plataforma H2H V2 • App Móvil',
                                    maxLines: 1,
                                    overflow: TextOverflow.ellipsis,
                                    style: tt.bodySmall?.copyWith(color: cs.onSurfaceVariant),
                                  ),
                                ],
                              ),
                            ),
                          ],
                        ),
                      ),
                      Row(
                        mainAxisSize: MainAxisSize.min,
                        children: [
                          IconButton(
                            tooltip: 'Cambiar tema',
                            onPressed: widget.appState.toggleTheme,
                            icon: Icon(
                              widget.appState.themeMode == ThemeMode.dark
                                  ? Icons.light_mode_rounded
                                  : Icons.dark_mode_rounded,
                            ),
                          ),
                          IconButton(
                            tooltip: 'Configurar Servidor API',
                            onPressed: () => showEnvironmentDialog(context, widget.appState),
                            icon: const Icon(Icons.dns_rounded),
                          ),
                        ],
                      ),
                    ],
                  ),
                  const SizedBox(height: 16),
                  if (widget.appState.sessionNotice != null)
                    Container(
                      margin: const EdgeInsets.only(bottom: 12),
                      padding: const EdgeInsets.all(12),
                      decoration: BoxDecoration(
                        color: cs.tertiaryContainer,
                        borderRadius: BorderRadius.circular(12),
                      ),
                      child: Row(
                        children: [
                          Icon(Icons.info_outline_rounded, color: cs.onTertiaryContainer),
                          const SizedBox(width: 10),
                          Expanded(
                            child: Text(
                              widget.appState.sessionNotice!,
                              style: TextStyle(color: cs.onTertiaryContainer),
                            ),
                          ),
                        ],
                      ),
                    ),
                  if (_errorMessage != null)
                    Container(
                      margin: const EdgeInsets.only(bottom: 12),
                      padding: const EdgeInsets.all(12),
                      decoration: BoxDecoration(
                        color: cs.errorContainer,
                        borderRadius: BorderRadius.circular(12),
                      ),
                      child: Row(
                        children: [
                          Icon(Icons.error_outline_rounded, color: cs.onErrorContainer),
                          const SizedBox(width: 10),
                          Expanded(
                            child: Text(
                              _errorMessage!,
                              style: TextStyle(color: cs.onErrorContainer),
                            ),
                          ),
                        ],
                      ),
                    ),
                  if (_successMessage != null)
                    Container(
                      margin: const EdgeInsets.only(bottom: 12),
                      padding: const EdgeInsets.all(12),
                      decoration: BoxDecoration(
                        color: const Color(0xFFD1FAE5),
                        borderRadius: BorderRadius.circular(12),
                      ),
                      child: Row(
                        children: [
                          const Icon(Icons.check_circle_rounded, color: Color(0xFF065F46)),
                          const SizedBox(width: 10),
                          Expanded(
                            child: Text(
                              _successMessage!,
                              style: const TextStyle(color: Color(0xFF065F46)),
                            ),
                          ),
                        ],
                      ),
                    ),
                  Card(
                    child: Padding(
                      padding: const EdgeInsets.all(20),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.stretch,
                        children: [
                          SegmentedButton<bool>(
                            segments: const [
                              ButtonSegment<bool>(
                                value: true,
                                label: Text('Iniciar Sesión'),
                                icon: Icon(Icons.login_rounded),
                              ),
                              ButtonSegment<bool>(
                                value: false,
                                label: Text('Crear Cuenta'),
                                icon: Icon(Icons.person_add_alt_1_rounded),
                              ),
                            ],
                            selected: {_isLogin},
                            onSelectionChanged: (sel) {
                              setState(() {
                                _isLogin = sel.first;
                                _errorMessage = null;
                                _successMessage = null;
                              });
                            },
                          ),
                          const SizedBox(height: 20),
                          if (_isLogin)
                            _buildLoginForm(tt, cs)
                          else
                            _buildRegisterForm(tt, cs, prefixHint),
                        ],
                      ),
                    ),
                  ),
                  const SizedBox(height: 12),
                  Text(
                    'API actual: ${widget.appState.api.baseUrl}',
                    textAlign: TextAlign.center,
                    style: tt.bodySmall?.copyWith(color: cs.onSurfaceVariant),
                  ),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }

  Widget _buildLoginForm(TextTheme tt, ColorScheme cs) {
    final appState = widget.appState;
    final showQuickBiometric =
        appState.biometricAvailable && appState.hasSavedBiometricAccount;
    final bioIcon = (appState.biometricStatus.supportsFace &&
            !appState.biometricStatus.supportsFingerprint)
        ? Icons.face_retouching_natural_rounded
        : Icons.fingerprint_rounded;

    return Form(
      key: _loginFormKey,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(
            'Acceso Seguro PuntoRed Móvil',
            style: tt.titleMedium?.copyWith(fontWeight: FontWeight.bold),
          ),
          const SizedBox(height: 4),
          Text(
            'Usa tus credenciales registradas en la plataforma con protección biométrica 2FA para consultar servicios y pagar.',
            style: tt.bodySmall?.copyWith(color: cs.onSurfaceVariant),
          ),
          if (showQuickBiometric) ...[
            const SizedBox(height: 16),
            Container(
              padding: const EdgeInsets.all(14),
              decoration: BoxDecoration(
                color: cs.primaryContainer.withValues(alpha: 0.35),
                borderRadius: BorderRadius.circular(14),
                border: Border.all(
                  color: cs.primary.withValues(alpha: 0.35),
                ),
              ),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  Row(
                    children: [
                      CircleAvatar(
                        backgroundColor: cs.primary,
                        foregroundColor: cs.onPrimary,
                        child: Icon(bioIcon),
                      ),
                      const SizedBox(width: 12),
                      Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Text(
                              'Acceso rápido 2FA',
                              style: tt.titleSmall
                                  ?.copyWith(fontWeight: FontWeight.bold),
                            ),
                            Text(
                              appState.savedBiometricEmail ?? '',
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                              style: tt.bodySmall
                                  ?.copyWith(color: cs.onSurfaceVariant),
                            ),
                          ],
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: 12),
                  FilledButton.icon(
                    key: const ValueKey('biometricLoginButton'),
                    onPressed: _loading ? null : () => _submitBiometricLogin(),
                    icon: Icon(bioIcon),
                    label: Text(
                      'Entrar con ${appState.biometricStatus.shortLabel}',
                    ),
                  ),
                  Align(
                    alignment: Alignment.centerRight,
                    child: TextButton(
                      key: const ValueKey('unlinkBiometricButton'),
                      onPressed: _loading
                          ? null
                          : () async {
                              await appState.unlinkBiometricAccount();
                              if (mounted) {
                                setState(() {
                                  _loginEmailCtrl.clear();
                                  _useBiometric2fa = false;
                                });
                              }
                            },
                      child: const Text('Desvincular cuenta biométrica'),
                    ),
                  ),
                ],
              ),
            ),
            const SizedBox(height: 14),
            Row(
              children: [
                const Expanded(child: Divider()),
                Padding(
                  padding: const EdgeInsets.symmetric(horizontal: 10),
                  child: Text(
                    'o ingresa con contraseña',
                    style: tt.labelSmall?.copyWith(color: cs.onSurfaceVariant),
                  ),
                ),
                const Expanded(child: Divider()),
              ],
            ),
          ],
          const SizedBox(height: 16),
          TextFormField(
            key: const ValueKey('loginEmailField'),
            controller: _loginEmailCtrl,
            keyboardType: TextInputType.emailAddress,
            inputFormatters: [
              NoWhitespaceFormatter(maxLength: 100),
            ],
            decoration: const InputDecoration(
              labelText: 'Correo electrónico',
              prefixIcon: Icon(Icons.email_outlined),
              border: OutlineInputBorder(),
            ),
            validator: (v) {
              if (v == null || !AppFormatters.isStrictEmail(v)) {
                return 'Ingresa un correo electrónico válido';
              }
              return null;
            },
          ),
          const SizedBox(height: 14),
          TextFormField(
            key: const ValueKey('loginPasswordField'),
            controller: _loginPwdCtrl,
            obscureText: _obscureLoginPwd,
            inputFormatters: [
              SingleSpaceTextFormatter(maxLength: 72),
            ],
            decoration: InputDecoration(
              labelText: 'Contraseña',
              prefixIcon: const Icon(Icons.lock_outline_rounded),
              border: const OutlineInputBorder(),
              suffixIcon: IconButton(
                onPressed: () =>
                    setState(() => _obscureLoginPwd = !_obscureLoginPwd),
                icon: Icon(
                  _obscureLoginPwd
                      ? Icons.visibility_rounded
                      : Icons.visibility_off_rounded,
                ),
              ),
            ),
            validator: (v) {
              if (v == null || v.trim().isEmpty) return 'Ingresa tu contraseña';
              return null;
            },
          ),
          if (appState.biometricAvailable) ...[
            const SizedBox(height: 10),
            SwitchListTile.adaptive(
              key: const ValueKey('biometric2faSwitch'),
              contentPadding: EdgeInsets.zero,
              secondary: Icon(Icons.verified_user_outlined, color: cs.primary),
              title: Text(
                '2FA con ${appState.biometricStatus.shortLabel}',
                style: tt.bodyMedium?.copyWith(fontWeight: FontWeight.w600),
              ),
              subtitle: Text(
                'Verificar biometría al entrar y guardar acceso rápido cifrado',
                style: tt.bodySmall?.copyWith(color: cs.onSurfaceVariant),
              ),
              value: _useBiometric2fa,
              onChanged: _loading
                  ? null
                  : (v) => setState(() => _useBiometric2fa = v),
            ),
          ] else if (appState.biometricStatus.hardwareAvailable &&
              !appState.biometricStatus.hasEnrolledBiometrics) ...[
            const SizedBox(height: 10),
            Container(
              padding: const EdgeInsets.all(10),
              decoration: BoxDecoration(
                color: cs.surfaceContainerHighest.withValues(alpha: 0.5),
                borderRadius: BorderRadius.circular(10),
              ),
              child: Row(
                children: [
                  Icon(Icons.info_outline_rounded,
                      size: 18, color: cs.onSurfaceVariant),
                  const SizedBox(width: 8),
                  Expanded(
                    child: Text(
                      'Registra huella o Face ID en Ajustes del celular para habilitar el 2FA biométrico.',
                      style: tt.bodySmall?.copyWith(color: cs.onSurfaceVariant),
                    ),
                  ),
                ],
              ),
            ),
          ],
          const SizedBox(height: 18),
          FilledButton.icon(
            key: const ValueKey('loginSubmitButton'),
            onPressed: _loading ? null : _submitLogin,
            icon: _loading
                ? const SizedBox(
                    width: 18,
                    height: 18,
                    child: CircularProgressIndicator(strokeWidth: 2),
                  )
                : const Icon(Icons.login_rounded),
            label: Text(
              _loading
                  ? (appState.biometricAvailable && _useBiometric2fa
                      ? 'Validando acceso y 2FA...'
                      : 'Validando acceso...')
                  : 'Entrar a la Plataforma',
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildRegisterForm(TextTheme tt, ColorScheme cs, String prefixHint) {
    return Form(
      key: _regFormKey,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(
            'Registro de Nuevo Usuario',
            style: tt.titleMedium?.copyWith(fontWeight: FontWeight.bold),
          ),
          const SizedBox(height: 4),
          Text(
            'Validación instantánea mientras escribes · CURP, RFC y dirección por CP automáticos.',
            style: tt.bodySmall?.copyWith(color: cs.onSurfaceVariant),
          ),
          const SizedBox(height: 18),
          _sectionCard(
            title: '1. Información Personal e Identidad',
            subtitle: 'Nombre completo, fecha y entidad de nacimiento',
            icon: Icons.badge_outlined,
            cs: cs,
            tt: tt,
            children: [
              _field(
                _nombreCtrl,
                'Nombre (mín. 3 letras) *',
                caps: TextCapitalization.words,
                inputFormatters: [SingleSpaceTextFormatter(lettersOnly: true, maxLength: 50)],
                validator: _minLenValidator('Nombre', 3, max: 50),
                onChangedCustom: () => _recalcularCurpRfc(),
              ),
              _field(
                _segundoNombreCtrl,
                'Segundo nombre (opcional)',
                caps: TextCapitalization.words,
                inputFormatters: [SingleSpaceTextFormatter(lettersOnly: true, maxLength: 50)],
                validator: _optionalMinLenValidator('Segundo nombre', 3, max: 50),
                onChangedCustom: () => _recalcularCurpRfc(),
              ),
              Align(
                alignment: Alignment.centerLeft,
                child: Padding(
                  padding: const EdgeInsets.only(bottom: 10),
                  child: TextButton.icon(
                    onPressed: () {
                      setState(() {
                        _mostrarTercerNombre = !_mostrarTercerNombre;
                        _recalcularCurpRfc();
                      });
                    },
                    icon: Icon(
                      _mostrarTercerNombre ? Icons.remove_circle_outline : Icons.add_circle_outline,
                      size: 18,
                    ),
                    label: Text(
                      _mostrarTercerNombre ? 'Ocultar 3er o más nombres' : 'Agregar 3er o más nombres',
                      style: const TextStyle(fontSize: 13),
                    ),
                  ),
                ),
              ),
              if (_mostrarTercerNombre)
                _field(
                  _tercerNombreCtrl,
                  'Tercer nombre o adicionales (opcional)',
                  caps: TextCapitalization.words,
                  inputFormatters: [SingleSpaceTextFormatter(lettersOnly: true, maxLength: 80)],
                  validator: _optionalMinLenValidator('Nombres adicionales', 3, max: 80),
                  onChangedCustom: () => _recalcularCurpRfc(),
                ),
              _field(
                _paternoCtrl,
                'Apellido paterno (mín. 3 letras) *',
                caps: TextCapitalization.words,
                inputFormatters: [SingleSpaceTextFormatter(lettersOnly: true, maxLength: 50)],
                validator: _minLenValidator('Apellido paterno', 3, max: 50),
                onChangedCustom: () => _recalcularCurpRfc(),
              ),
              _field(
                _maternoCtrl,
                'Apellido materno (mín. 3 letras) *',
                caps: TextCapitalization.words,
                inputFormatters: [SingleSpaceTextFormatter(lettersOnly: true, maxLength: 50)],
                validator: _minLenValidator('Apellido materno', 3, max: 50),
                onChangedCustom: () => _recalcularCurpRfc(),
              ),
              Padding(
                padding: const EdgeInsets.only(bottom: 16),
                child: TextFormField(
                  controller: _fechaNacCtrl,
                  readOnly: true,
                  onTap: _pickBirthDate,
                  decoration: InputDecoration(
                    labelText: 'Fecha de nacimiento *',
                    hintText: 'AAAA-MM-DD',
                    border: const OutlineInputBorder(),
                    suffixIcon: IconButton(
                      onPressed: _pickBirthDate,
                      icon: const Icon(Icons.calendar_month_rounded),
                    ),
                  ),
                  validator: (v) {
                    if (v == null || v.trim().isEmpty) return 'Selecciona tu fecha de nacimiento';
                    if (!AppFormatters.esMayorDeEdad(v.trim())) {
                      return 'Debes ser mayor de 18 años';
                    }
                    return null;
                  },
                ),
              ),
              Padding(
                padding: const EdgeInsets.only(bottom: 16),
                child: DropdownButtonFormField<String>(
                  initialValue: _estadosCurpOpts.any((e) => e.clave == _entidadNacimiento)
                      ? _entidadNacimiento
                      : _estadosCurpOpts.first.clave,
                  isExpanded: true,
                  decoration: const InputDecoration(
                    labelText: 'Entidad de nacimiento (CURP) *',
                    border: OutlineInputBorder(),
                  ),
                  items: _estadosCurpOpts
                      .map((e) => DropdownMenuItem(
                            value: e.clave,
                            child: Text('${e.clave} — ${e.nombre}', overflow: TextOverflow.ellipsis),
                          ))
                      .toList(),
                  onChanged: (val) => setState(() {
                    _entidadNacimiento = val ?? 'GT';
                    _curpManual = false;
                    _recalcularCurpRfc();
                  }),
                ),
              ),
            ],
          ),
          _sectionCard(
            title: '2. Identificación Fiscal y Demográfica',
            subtitle: 'CURP y RFC calculados automáticamente + datos civiles',
            icon: Icons.fingerprint_rounded,
            cs: cs,
            tt: tt,
            children: [
          if (prefixHint.isNotEmpty)
            Padding(
              padding: const EdgeInsets.only(bottom: 10),
              child: Row(
                children: [
                  Expanded(
                    child: Text(
                      'Clave CURP/RFC calculada: $prefixHint',
                      style: tt.bodySmall?.copyWith(color: cs.primary, fontWeight: FontWeight.w600),
                    ),
                  ),
                  TextButton.icon(
                    onPressed: () => setState(() => _recalcularCurpRfc(force: true)),
                    icon: const Icon(Icons.auto_fix_high_rounded, size: 16),
                    label: const Text('Recalcular'),
                  ),
                ],
              ),
            ),
          _field(
            _curpCtrl,
            'CURP (18 caracteres, automática) *',
            caps: TextCapitalization.characters,
            inputFormatters: [
              NoWhitespaceFormatter(
                maxLength: 18,
                uppercase: true,
                denyPattern: RegExp(r'[^A-Z0-9]'),
              ),
            ],
            validator: (v) {
              final clean = v?.trim().toUpperCase() ?? '';
              if (!RegExp(r'^[A-Z0-9]{18}$').hasMatch(clean)) {
                return 'CURP debe tener 18 caracteres (${clean.length}/18)';
              }
              if (prefixHint.length == 10 && !clean.startsWith(prefixHint)) {
                return 'CURP debe iniciar con $prefixHint';
              }
              return null;
            },
            onChangedCustom: () => _curpManual = true,
          ),
          _field(
            _rfcCtrl,
            'RFC (12 o 13 caracteres, automático) *',
            caps: TextCapitalization.characters,
            inputFormatters: [
              NoWhitespaceFormatter(
                maxLength: 13,
                uppercase: true,
                denyPattern: RegExp(r'[^A-Z0-9Ñ&]'),
              ),
            ],
            validator: (v) {
              final clean = v?.trim().toUpperCase() ?? '';
              if (!RegExp(r'^[A-Z0-9Ñ&]{12,13}$').hasMatch(clean)) {
                return 'RFC debe tener 12 o 13 caracteres válidos (${clean.length}/13)';
              }
              if (prefixHint.length == 10 && !clean.startsWith(prefixHint)) {
                return 'RFC debe iniciar con $prefixHint';
              }
              return null;
            },
            onChangedCustom: () => _rfcManual = true,
          ),
          Padding(
            padding: const EdgeInsets.only(bottom: 12),
            child: DropdownButtonFormField<String>(
              initialValue: _sexo,
              isExpanded: true,
              decoration: const InputDecoration(
                labelText: 'Sexo *',
                border: OutlineInputBorder(),
              ),
              items: const [
                DropdownMenuItem(value: 'H', child: Text('Hombre (H)')),
                DropdownMenuItem(value: 'M', child: Text('Mujer (M)')),
              ],
              onChanged: (val) => setState(() {
                _sexo = val ?? 'H';
                _recalcularCurpRfc();
              }),
            ),
          ),
          Padding(
            padding: const EdgeInsets.only(bottom: 16),
            child: DropdownButtonFormField<String>(
              initialValue: _nacionalidadesOpts.contains(_nacionalidad)
                  ? _nacionalidad
                  : _nacionalidadesOpts.first,
              isExpanded: true,
              decoration: const InputDecoration(
                labelText: 'Nacionalidad *',
                border: OutlineInputBorder(),
              ),
              items: _nacionalidadesOpts
                  .map((n) => DropdownMenuItem(
                        value: n,
                        child: Text(n, overflow: TextOverflow.ellipsis),
                      ))
                  .toList(),
              onChanged: (val) =>
                  setState(() => _nacionalidad = val ?? _nacionalidadesOpts.first),
            ),
          ),
          Padding(
            padding: const EdgeInsets.only(bottom: 16),
            child: DropdownButtonFormField<String>(
              initialValue: _estadoCivil,
              isExpanded: true,
              decoration: const InputDecoration(
                labelText: 'Estado civil *',
                border: OutlineInputBorder(),
              ),
              items: AppConstants.estadosCiviles
                  .map((e) => DropdownMenuItem(
                        value: e,
                        child: Text(e, overflow: TextOverflow.ellipsis),
                      ))
                  .toList(),
              onChanged: (val) =>
                  setState(() => _estadoCivil = val ?? AppConstants.estadosCiviles.first),
            ),
          ),
            ],
          ),
          _sectionCard(
            title: '3. Contacto e Información Laboral',
            subtitle: 'Validación instantánea de correo único, teléfonos e ingresos',
            icon: Icons.work_outline_rounded,
            cs: cs,
            tt: tt,
            children: [
              Padding(
                padding: const EdgeInsets.only(bottom: 16),
                child: TextFormField(
                  key: _regCorreoFieldKey,
                  controller: _regCorreoCtrl,
                  autovalidateMode: AutovalidateMode.onUserInteraction,
                  keyboardType: TextInputType.emailAddress,
                  inputFormatters: [NoWhitespaceFormatter(maxLength: 100)],
                  decoration: InputDecoration(
                    labelText: 'Correo electrónico (ej. usuario@gmail.com) *',
                    border: const OutlineInputBorder(),
                    helperText: _correoChecking
                        ? 'Verificando disponibilidad en base de datos...'
                        : (_correoDisponibleOk && _correoDuplicadoMsg == null
                            ? 'Correo electrónico disponible'
                            : null),
                    helperStyle: TextStyle(
                      color: _correoDisponibleOk ? Colors.green.shade700 : cs.primary,
                      fontWeight: FontWeight.w500,
                    ),
                    suffixIcon: _correoChecking
                        ? const Padding(
                            padding: EdgeInsets.all(12),
                            child: SizedBox(
                              width: 18,
                              height: 18,
                              child: CircularProgressIndicator(strokeWidth: 2),
                            ),
                          )
                        : (_correoDuplicadoMsg != null
                            ? Icon(Icons.error_outline_rounded, color: cs.error)
                            : (_correoDisponibleOk
                                ? Icon(Icons.check_circle_outline_rounded, color: Colors.green.shade700)
                                : null)),
                  ),
                  onChanged: _onRegCorreoChanged,
                  validator: (v) {
                    if (v == null || !AppFormatters.isStrictEmail(v)) {
                      return 'Correo inválido: usa un dominio válido sin errores de dedo';
                    }
                    if (_correoDuplicadoMsg != null) {
                      return _correoDuplicadoMsg;
                    }
                    return null;
                  },
                ),
              ),
          _field(
            _telMovilCtrl,
            'Teléfono móvil (10 dígitos) *',
            keyboard: TextInputType.phone,
            inputFormatters: [
              FilteringTextInputFormatter.digitsOnly,
              LengthLimitingTextInputFormatter(10),
            ],
            validator: (v) =>
                (v == null || !RegExp(r'^\d{10}$').hasMatch(v.trim()))
                    ? 'Debe contener exactamente 10 dígitos numéricos'
                    : null,
          ),
          _field(
            _telAltCtrl,
            'Teléfono alternativo (10 dígitos, opcional)',
            keyboard: TextInputType.phone,
            inputFormatters: [
              FilteringTextInputFormatter.digitsOnly,
              LengthLimitingTextInputFormatter(10),
            ],
            validator: (v) {
              if (v == null || v.trim().isEmpty) return null;
              if (!RegExp(r'^\d{10}$').hasMatch(v.trim())) {
                return 'Debe contener exactamente 10 dígitos';
              }
              return null;
            },
          ),
          Padding(
            padding: const EdgeInsets.only(bottom: 16),
            child: DropdownButtonFormField<String>(
              initialValue: _profesionSel != null &&
                      (_profesionSel == '__OTRA__' || _profesionesOpts.contains(_profesionSel))
                  ? _profesionSel
                  : null,
              isExpanded: true,
              decoration: const InputDecoration(
                labelText: 'Profesión / Ocupación *',
                border: OutlineInputBorder(),
              ),
              items: [
                ..._profesionesOpts.map((p) => DropdownMenuItem(
                      value: p,
                      child: Text(p, overflow: TextOverflow.ellipsis),
                    )),
                const DropdownMenuItem(
                  value: '__OTRA__',
                  child: Text('Otra profesión (especificar)'),
                ),
              ],
              validator: (v) => (v == null || v.isEmpty) ? 'Selecciona tu profesión u oficio' : null,
              onChanged: (val) => setState(() => _profesionSel = val),
            ),
          ),
          if (_profesionSel == '__OTRA__')
            _field(
              _ocupacionOtroCtrl,
              'Especifica tu profesión (mín. 3 letras) *',
              caps: TextCapitalization.sentences,
              inputFormatters: [SingleSpaceTextFormatter(maxLength: 80)],
              validator: _minLenValidator('Profesión', 3, max: 80),
            ),
          _field(
            _empresaCtrl,
            'Empresa (mín. 3 letras) *',
            caps: TextCapitalization.words,
            inputFormatters: [SingleSpaceTextFormatter(maxLength: 80)],
            validator: _minLenValidator('Empresa', 3, max: 80),
          ),
          Padding(
            padding: const EdgeInsets.only(bottom: 16),
            child: DropdownButtonFormField<double>(
              initialValue: _rangosIngresoOpts.any((r) => r.valor == _rangoIngresoValor)
                  ? _rangoIngresoValor
                  : _rangosIngresoOpts.first.valor,
              isExpanded: true,
              decoration: const InputDecoration(
                labelText: 'Rango de ganancias mensuales (MXN) *',
                border: OutlineInputBorder(),
              ),
              items: _rangosIngresoOpts
                  .map((r) => DropdownMenuItem(
                        value: r.valor,
                        child: Text(r.etiqueta, overflow: TextOverflow.ellipsis),
                      ))
                  .toList(),
              onChanged: (val) =>
                  setState(() => _rangoIngresoValor = val ?? _rangosIngresoOpts.first.valor),
            ),
          ),
            ],
          ),
          _sectionCard(
            title: '4. Seguridad de la Cuenta',
            subtitle: 'Contraseña de acceso a la plataforma',
            icon: Icons.lock_outline_rounded,
            cs: cs,
            tt: tt,
            children: [
              Padding(
                padding: const EdgeInsets.only(bottom: 16),
                child: TextFormField(
                  controller: _regPwdCtrl,
                  autovalidateMode: AutovalidateMode.onUserInteraction,
                  obscureText: _obscureRegPwd,
                  inputFormatters: [NoWhitespaceFormatter(maxLength: 72)],
                  decoration: InputDecoration(
                    labelText: 'Contraseña (8-72 chars, mayús/minús/número) *',
                    border: const OutlineInputBorder(),
                    suffixIcon: IconButton(
                      onPressed: () => setState(() => _obscureRegPwd = !_obscureRegPwd),
                      icon: Icon(
                        _obscureRegPwd ? Icons.visibility_rounded : Icons.visibility_off_rounded,
                      ),
                    ),
                  ),
                  validator: (v) {
                    if (v == null || v.length < 8 || v.length > 72) {
                      return 'Contraseña requiere entre 8 y 72 caracteres';
                    }
                    if (!_pwdNoSpacesRe.hasMatch(v)) {
                      return 'Incluye mayúscula, minúscula y número sin espacios';
                    }
                    return null;
                  },
                ),
              ),
            ],
          ),
          _sectionCard(
            title: '5. Domicilio Actual',
            subtitle: 'Ingresa tu Código Postal de 5 dígitos para autocompletar',
            icon: Icons.location_on_outlined,
            cs: cs,
            tt: tt,
            children: [
              Padding(
                padding: const EdgeInsets.only(bottom: 16),
                child: TextFormField(
                  controller: _cpCtrl,
              autovalidateMode: AutovalidateMode.onUserInteraction,
              keyboardType: TextInputType.number,
              inputFormatters: [
                FilteringTextInputFormatter.digitsOnly,
                LengthLimitingTextInputFormatter(5),
              ],
              decoration: InputDecoration(
                labelText: 'Código Postal (5 dígitos) *',
                border: const OutlineInputBorder(),
                helperText: _cpStatus,
                suffixIcon: _cpLoading
                    ? const Padding(
                        padding: EdgeInsets.all(12),
                        child: SizedBox(
                          width: 16,
                          height: 16,
                          child: CircularProgressIndicator(strokeWidth: 2),
                        ),
                      )
                    : null,
              ),
              validator: (v) =>
                  (v == null || !RegExp(r'^\d{5}$').hasMatch(v.trim()))
                      ? 'Código postal debe tener exactamente 5 dígitos'
                      : null,
              onChanged: (val) {
                if (val.trim().length == 5) {
                  _consultarCodigoPostal(val.trim());
                } else if (_coloniasDisponibles.isNotEmpty || _cpStatus != null) {
                  setState(() => _cpStatus = null);
                }
              },
            ),
          ),
          _field(
            _estadoCtrl,
            'Estado (mín. 3 letras) *',
            caps: TextCapitalization.words,
            inputFormatters: [SingleSpaceTextFormatter(maxLength: 80)],
            validator: _minLenValidator('Estado', 3, max: 80),
          ),
          _field(
            _municipioCtrl,
            'Municipio / Alcaldía (mín. 3 letras) *',
            caps: TextCapitalization.words,
            inputFormatters: [SingleSpaceTextFormatter(maxLength: 80)],
            validator: _minLenValidator('Municipio / Alcaldía', 3, max: 80),
          ),
          if (_coloniasDisponibles.isNotEmpty) ...[
            Padding(
              padding: const EdgeInsets.only(bottom: 12),
              child: DropdownButtonFormField<String>(
                key: ValueKey('reg-colonia-${_cpCtrl.text}-${_coloniasDisponibles.length}'),
                initialValue: (_coloniaSel == '__OTRA__' || _coloniasDisponibles.contains(_coloniaSel))
                    ? _coloniaSel
                    : _coloniasDisponibles.first,
                isExpanded: true,
                decoration: const InputDecoration(
                  labelText: 'Colonia *',
                  border: OutlineInputBorder(),
                ),
                items: [
                  ..._coloniasDisponibles.map((c) => DropdownMenuItem(
                        value: c,
                        child: Text(c, overflow: TextOverflow.ellipsis),
                      )),
                  const DropdownMenuItem(
                    value: '__OTRA__',
                    child: Text('Otra colonia (capturar manual)'),
                  ),
                ],
                validator: (v) => (v == null || v.isEmpty) ? 'Selecciona tu colonia' : null,
                onChanged: (val) => setState(() {
                  _coloniaSel = val;
                  if (val != null && val != '__OTRA__') {
                    _coloniaCtrl.text = val;
                  }
                }),
              ),
            ),
            if (_coloniaSel == '__OTRA__')
              _field(
                _coloniaCtrl,
                'Escribe tu colonia (mín. 3 letras) *',
                caps: TextCapitalization.words,
                inputFormatters: [SingleSpaceTextFormatter(maxLength: 100)],
                validator: _minLenValidator('Colonia', 3, max: 100),
              ),
          ] else
            _field(
              _coloniaCtrl,
              'Colonia (mín. 3 letras) *',
              caps: TextCapitalization.words,
              inputFormatters: [SingleSpaceTextFormatter(maxLength: 100)],
              validator: _minLenValidator('Colonia', 3, max: 100),
            ),
          _field(
            _calleCtrl,
            'Calle (mín. 3 letras) *',
            caps: TextCapitalization.words,
            inputFormatters: [SingleSpaceTextFormatter(maxLength: 100)],
            validator: _minLenValidator('Calle', 3, max: 100),
          ),
          _field(
            _numExtCtrl,
            'Número exterior *',
            inputFormatters: [SingleSpaceTextFormatter(maxLength: 20)],
            validator: _requiredValidator('Número exterior'),
          ),
          _field(
            _numIntCtrl,
            'Número interior (opcional)',
            inputFormatters: [SingleSpaceTextFormatter(maxLength: 20)],
          ),
          Padding(
            padding: const EdgeInsets.only(bottom: 16),
            child: DropdownButtonFormField<String>(
              initialValue: _paisesOpts.contains(_pais) ? _pais : _paisesOpts.first,
              isExpanded: true,
              decoration: const InputDecoration(
                labelText: 'País *',
                border: OutlineInputBorder(),
              ),
              items: _paisesOpts
                  .map((p) => DropdownMenuItem(
                        value: p,
                        child: Text(p, overflow: TextOverflow.ellipsis),
                      ))
                  .toList(),
              onChanged: (val) => setState(() => _pais = val ?? _paisesOpts.first),
            ),
          ),
            ],
          ),
          const SizedBox(height: 4),
          FilledButton.icon(
            onPressed: _loading ? null : _submitRegister,
            icon: _loading
                ? const SizedBox(
                    width: 18,
                    height: 18,
                    child: CircularProgressIndicator(strokeWidth: 2),
                  )
                : const Icon(Icons.person_add_alt_1_rounded),
            label: Text(_loading ? 'Creando cuenta...' : 'Registrarme y Abrir Cuenta'),
          ),
        ],
      ),
    );
  }

  Widget _sectionCard({
    required String title,
    required IconData icon,
    required List<Widget> children,
    required ColorScheme cs,
    required TextTheme tt,
    String? subtitle,
  }) {
    return Container(
      margin: const EdgeInsets.only(bottom: 18),
      padding: const EdgeInsets.fromLTRB(16, 16, 16, 6),
      decoration: BoxDecoration(
        color: cs.surfaceContainerLowest,
        borderRadius: BorderRadius.circular(14),
        border: Border.all(color: cs.outlineVariant.withValues(alpha: 0.75)),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            children: [
              Container(
                padding: const EdgeInsets.all(7),
                decoration: BoxDecoration(
                  color: cs.primaryContainer.withValues(alpha: 0.7),
                  borderRadius: BorderRadius.circular(9),
                ),
                child: Icon(icon, size: 18, color: cs.primary),
              ),
              const SizedBox(width: 10),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      title,
                      style: tt.titleSmall?.copyWith(
                        fontWeight: FontWeight.w700,
                        color: cs.primary,
                      ),
                    ),
                    if (subtitle != null)
                      Text(
                        subtitle,
                        style: tt.bodySmall?.copyWith(
                          color: cs.onSurfaceVariant,
                          fontSize: 11.5,
                        ),
                      ),
                  ],
                ),
              ),
            ],
          ),
          const SizedBox(height: 16),
          ...children,
        ],
      ),
    );
  }

  Widget _field(
    TextEditingController ctrl,
    String label, {
    TextInputType? keyboard,
    TextCapitalization caps = TextCapitalization.none,
    List<TextInputFormatter>? inputFormatters,
    String? Function(String?)? validator,
    VoidCallback? onChangedCustom,
  }) {
    return Padding(
      padding: const EdgeInsets.only(bottom: 16),
      child: TextFormField(
        controller: ctrl,
        autovalidateMode: AutovalidateMode.onUserInteraction,
        keyboardType: keyboard,
        textCapitalization: caps,
        inputFormatters: inputFormatters,
        decoration: InputDecoration(
          labelText: label,
          border: const OutlineInputBorder(),
        ),
        validator: validator,
        onChanged: (_) {
          onChangedCustom?.call();
          setState(() {});
        },
      ),
    );
  }

  String? Function(String?) _requiredValidator(String field) {
    return (v) => (v == null || v.trim().isEmpty) ? '$field es obligatorio' : null;
  }

  String? Function(String?) _minLenValidator(String field, int min, {int max = 100}) {
    return (v) {
      final clean = _cleanSpaces(v ?? '');
      if (clean.length < min) {
        return '$field debe tener al menos $min caracteres';
      }
      if (clean.length > max) {
        return '$field no puede exceder $max caracteres';
      }
      return null;
    };
  }

  String? Function(String?) _optionalMinLenValidator(String field, int min, {int max = 80}) {
    return (v) {
      final clean = _cleanSpaces(v ?? '');
      if (clean.isEmpty) return null;
      if (clean.length < min) {
        return '$field debe tener al menos $min caracteres';
      }
      if (clean.length > max) {
        return '$field no puede exceder $max caracteres';
      }
      return null;
    };
  }
}
