import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import '../core/formatters.dart';
import '../core/input_formatters.dart';
import '../models/api_models.dart';
import '../services/api_service.dart';
import '../services/biometric_service.dart';
import '../state/app_state.dart';
import '../widgets/common_widgets.dart';

class PaymentScreen extends StatefulWidget {
  final AppState appState;
  final CatalogoServicioItem? selectedService;
  final String? preselectedAccount;
  final VoidCallback onPickFromCatalog;
  final VoidCallback onOpenHistory;

  const PaymentScreen({
    super.key,
    required this.appState,
    this.selectedService,
    this.preselectedAccount,
    required this.onPickFromCatalog,
    required this.onOpenHistory,
  });

  @override
  State<PaymentScreen> createState() => _PaymentScreenState();
}

class _PaymentScreenState extends State<PaymentScreen> {
  final _scrollCtrl = ScrollController();
  final _resultCardKey = GlobalKey();
  final _ref1Ctrl = TextEditingController();
  final _ref2Ctrl = TextEditingController();
  final _montoCtrl = TextEditingController();
  final _iacCtrl = TextEditingController();

  List<CuentaData> _cuentas = [];
  List<CatalogoServicioItem> _catalogo = [];
  CuentaData? _cuentaSeleccionada;
  CatalogoServicioItem? _servicioSeleccionado;
  ValidacionReferenciaResponse? _validacion;
  OpcionMontoConvenio? _opcionSeleccionada;
  PagoPuntoredResponse? _resultadoPago;

  bool _loadingInit = true;
  bool _validando = false;
  bool _procesando = false;
  bool _consultandoEstado = false;
  String? _error;
  String _resultadoSimulado = '1';
  late bool _lastRespaldoSetting;

  @override
  void initState() {
    super.initState();
    _lastRespaldoSetting = widget.appState.usarRespaldoSimulado;
    widget.appState.addListener(_onAppStateChanged);
    _servicioSeleccionado = widget.selectedService;
    if (_servicioSeleccionado?.precioSugerido != null) {
      _montoCtrl.text = _servicioSeleccionado!.precioSugerido!.toStringAsFixed(2);
    }
    _cargarInicial();
  }

  void _onAppStateChanged() {
    if (!mounted) return;
    final current = widget.appState.usarRespaldoSimulado;
    if (current != _lastRespaldoSetting) {
      _lastRespaldoSetting = current;
      setState(() {
        _validacion = null;
        _opcionSeleccionada = null;
        _resultadoPago = null;
        _error = null;
      });
    }
  }

  @override
  void didUpdateWidget(covariant PaymentScreen oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (widget.selectedService != null &&
        widget.selectedService!.claveUnica != _servicioSeleccionado?.claveUnica) {
      setState(() {
        _servicioSeleccionado = widget.selectedService;
        _validacion = null;
        _opcionSeleccionada = null;
        _resultadoPago = null;
        _error = null;
        _ref1Ctrl.clear();
        _ref2Ctrl.clear();
        _montoCtrl.text = widget.selectedService!.precioSugerido != null
            ? widget.selectedService!.precioSugerido!.toStringAsFixed(2)
            : '';
      });
    }
    if (widget.preselectedAccount != null && _cuentas.isNotEmpty) {
      final match = _cuentas.where((c) => c.numeroCuenta == widget.preselectedAccount);
      if (match.isNotEmpty) {
        setState(() => _cuentaSeleccionada = match.first);
      }
    }
  }

  @override
  void dispose() {
    widget.appState.removeListener(_onAppStateChanged);
    _scrollCtrl.dispose();
    _ref1Ctrl.dispose();
    _ref2Ctrl.dispose();
    _montoCtrl.dispose();
    _iacCtrl.dispose();
    super.dispose();
  }

  Future<void> _cargarInicial() async {
    setState(() {
      _loadingInit = true;
      _error = null;
    });
    try {
      final results = await Future.wait([
        widget.appState.api.obtenerMisCuentas(),
        widget.appState.api.buscarCatalogo(usarRespaldoSimulado: true),
      ]);
      final cuentas = results[0] as List<CuentaData>;
      final catResp = results[1] as CatalogoServiciosResponse;

      if (mounted) {
        setState(() {
          _cuentas = cuentas;
          _catalogo = catResp.servicios;
          if (widget.preselectedAccount != null) {
            final match = cuentas.where((c) => c.numeroCuenta == widget.preselectedAccount);
            _cuentaSeleccionada = match.isNotEmpty
                ? match.first
                : (cuentas.isNotEmpty ? cuentas.first : null);
          } else if (cuentas.isNotEmpty) {
            _cuentaSeleccionada = cuentas.first;
          }
          _servicioSeleccionado ??=
              _catalogo.isNotEmpty ? _catalogo.first : null;
          if (_montoCtrl.text.isEmpty && _servicioSeleccionado?.precioSugerido != null) {
            _montoCtrl.text = _servicioSeleccionado!.precioSugerido!.toStringAsFixed(2);
          }
        });
      }
    } catch (e) {
      if (mounted) setState(() => _error = e.toString());
    } finally {
      if (mounted) setState(() => _loadingInit = false);
    }
  }

  void _invalidateReferenceValidation() {
    if (_validacion != null || _resultadoPago != null) {
      setState(() {
        _validacion = null;
        _opcionSeleccionada = null;
        _resultadoPago = null;
      });
    }
  }

  bool get _esRecaudoServicio {
    final srv = _servicioSeleccionado;
    return srv != null &&
        (srv.tipoOperacion == 'RECAUDO' || srv.tipoOperacion == 'RECAUDO_V2');
  }

  int get _maxRefLen => _esRecaudoServicio ? 30 : 10;

  bool get _isPrecioFijoServicio {
    final srv = _servicioSeleccionado;
    return srv != null &&
        srv.precioSugerido != null &&
        srv.precioSugerido! > 0 &&
        (srv.tipoOperacion == 'RECARGA' ||
            srv.tipoOperacion == 'PAQUETE' ||
            srv.tipoOperacion == 'PIN');
  }

  Future<void> _validarReferencia() async {
    final srv = _servicioSeleccionado;
    final ref1 = _ref1Ctrl.text.replaceAll(RegExp(r'\D'), '');
    if (ref1 != _ref1Ctrl.text) {
      _ref1Ctrl.text = ref1;
    }
    if (srv == null) {
      setState(() => _error = 'Selecciona primero un servicio del catálogo.');
      return;
    }
    if (ref1.isEmpty) {
      setState(() => _error = 'Ingresa la referencia o línea numérica antes de validar.');
      return;
    }
    if (!_esRecaudoServicio &&
        (!RegExp(r'^\d{10}$').hasMatch(ref1) || RegExp(r'^0+$').hasMatch(ref1))) {
      setState(() => _error =
          'El número celular o línea debe tener exactamente 10 dígitos numéricos válidos.');
      return;
    }
    if (_esRecaudoServicio &&
        (!RegExp(r'^\d{8,30}$').hasMatch(ref1) || RegExp(r'^0+$').hasMatch(ref1))) {
      setState(() => _error =
          'La referencia debe tener entre 8 y 30 dígitos numéricos (sin letras ni espacios).');
      return;
    }
    setState(() {
      _validando = true;
      _error = null;
      _validacion = null;
      _opcionSeleccionada = null;
      _resultadoPago = null;
    });

    try {
      final resp = await widget.appState.api.validarReferencia({
        'tipoOperacion': srv.tipoOperacion,
        if (srv.idConvenio != null) 'idConvenio': srv.idConvenio,
        if (srv.codigoProducto != null) 'codigoProducto': srv.codigoProducto,
        if (srv.proveedorCodigo != null) 'codigoProveedor': srv.proveedorCodigo,
        'referencia1': ref1,
        if (_ref2Ctrl.text.trim().isNotEmpty) 'referencia2': _ref2Ctrl.text.trim(),
        // En paquetes y pines digitales enviamos el precio oficial del catálogo, nunca un valor editado antes de validar.
        if (_isPrecioFijoServicio) 'montoReferencia': srv.precioSugerido,
        if (_iacCtrl.text.trim().isNotEmpty) 'codigoIac': _iacCtrl.text.trim(),
        'usarRespaldoSimulado': widget.appState.usarRespaldoSimulado,
      });
      if (mounted) {
        setState(() {
          _validacion = resp;
          if (!resp.referenciaValida) {
            _error = resp.mensaje;
          } else {
            if (resp.opciones.isNotEmpty) {
              _opcionSeleccionada = resp.opciones.first;
              if (_opcionSeleccionada?.monto != null) {
                _montoCtrl.text = _opcionSeleccionada!.monto!.toStringAsFixed(2);
              }
            } else if (resp.montoSugerido != null && resp.montoSugerido! > 0) {
              _montoCtrl.text = resp.montoSugerido!.toStringAsFixed(2);
            } else if (_isPrecioFijoServicio) {
              _montoCtrl.text = srv.precioSugerido!.toStringAsFixed(2);
            }
          }
        });
      }
    } catch (e) {
      if (mounted) setState(() => _error = e.toString());
    } finally {
      if (mounted) setState(() => _validando = false);
    }
  }

  Future<void> _abrirConfirmacionExplicita() async {
    final cuenta = _cuentaSeleccionada;
    final srv = _servicioSeleccionado;
    final val = _validacion;
    final monto = double.tryParse(_montoCtrl.text.trim());

    if (cuenta == null || srv == null || val == null || !val.referenciaValida) {
      setState(() => _error = 'Debes validar correctamente la referencia antes de pagar.');
      return;
    }
    if (monto == null || monto < 1) {
      setState(() => _error = 'El monto debe ser mayor o igual a \$1.00 MXN.');
      return;
    }
    if (monto > cuenta.saldo) {
      setState(() => _error = 'Saldo insuficiente en la cuenta seleccionada.');
      return;
    }

    final bioReady = widget.appState.biometricAvailable;
    final bioStatus = widget.appState.biometricStatus;
    final permitirRespaldo = widget.appState.usarRespaldoSimulado;
    bool useBiometrics = bioReady;
    final pinCtrl = TextEditingController();
    bool confirmedCheck = false;
    bool sendingPin = false;
    bool verifyingBio = false;
    String? pinHint;
    bool pinHintIsWarning = false;
    String? dialogError;

    final confirmedPayload = await showDialog<Map<String, String>>(
      context: context,
      barrierDismissible: false,
      builder: (ctx) => StatefulBuilder(
        builder: (ctx, setModalState) {
          final bioIcon = (bioStatus.supportsFace && !bioStatus.supportsFingerprint)
              ? Icons.face_retouching_natural_rounded
              : Icons.fingerprint_rounded;
          final cs = Theme.of(ctx).colorScheme;
          final busy = sendingPin || verifyingBio;

          return AlertDialog(
            insetPadding: const EdgeInsets.symmetric(horizontal: 16, vertical: 20),
            title: const Text('Confirmación Explícita de Pago'),
            content: SizedBox(
              width: double.maxFinite,
              child: SingleChildScrollView(
                child: Column(
                mainAxisSize: MainAxisSize.min,
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  Row(
                    children: [
                      ServiceLogoWidget(
                        logoUrl: srv.logoUrl,
                        name: srv.nombreServicio,
                        tipoOperacion: srv.tipoOperacion,
                        size: 42,
                      ),
                      const SizedBox(width: 10),
                      Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Text(srv.nombreServicio,
                                style: const TextStyle(fontWeight: FontWeight.bold)),
                            Text(srv.nombreProducto, style: Theme.of(ctx).textTheme.bodySmall),
                          ],
                        ),
                      ),
                    ],
                  ),
                  const Divider(height: 18),
                  _summaryRow('Cuenta origen', AppFormatters.formatAccountNumber(cuenta.numeroCuenta)),
                  _summaryRow('Referencia', _ref1Ctrl.text.trim()),
                  _summaryRow('Importe a pagar', AppFormatters.formatCurrency(monto)),
                  _summaryRow('Nuevo saldo estimado',
                      AppFormatters.formatCurrency(cuenta.saldo - monto)),
                  _summaryRow(
                    'Modo (Switch)',
                    permitirRespaldo
                        ? 'Oficial + Respaldo IP'
                        : 'Solo API Real (GestoPago)',
                  ),
                  const SizedBox(height: 14),
                  Text(
                    'Método de verificación 2FA',
                    style: Theme.of(ctx)
                        .textTheme
                        .labelLarge
                        ?.copyWith(fontWeight: FontWeight.w600),
                  ),
                  const SizedBox(height: 8),
                  SegmentedButton<bool>(
                    key: const ValueKey('payment2faMethodToggle'),
                    showSelectedIcon: false,
                    style: ButtonStyle(
                      visualDensity: VisualDensity.compact,
                      tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                    ),
                    segments: [
                      ButtonSegment<bool>(
                        value: true,
                        icon: Icon(bioIcon, size: 18),
                        label: Text(
                          bioStatus.supportsFace && !bioStatus.supportsFingerprint
                              ? 'Face ID'
                              : 'Huella/Face',
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                        ),
                      ),
                      const ButtonSegment<bool>(
                        value: false,
                        icon: Icon(Icons.mark_email_read_rounded, size: 18),
                        label: Text(
                          'Correo',
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                        ),
                      ),
                    ],
                    selected: <bool>{useBiometrics},
                    onSelectionChanged: busy
                        ? null
                        : (sel) {
                            setModalState(() {
                              useBiometrics = sel.first;
                              dialogError = null;
                            });
                          },
                  ),
                  const SizedBox(height: 12),
                  if (useBiometrics) ...[
                    Container(
                      key: const ValueKey('biometricPaymentBox'),
                      padding: const EdgeInsets.all(12),
                      decoration: BoxDecoration(
                        color: bioReady
                            ? cs.primaryContainer.withValues(alpha: 0.35)
                            : cs.errorContainer.withValues(alpha: 0.45),
                        borderRadius: BorderRadius.circular(12),
                        border: Border.all(
                          color: bioReady
                              ? cs.primary.withValues(alpha: 0.35)
                              : cs.error.withValues(alpha: 0.35),
                        ),
                      ),
                      child: Row(
                        children: [
                          Icon(
                            bioReady ? bioIcon : Icons.warning_amber_rounded,
                            color: bioReady ? cs.primary : cs.error,
                          ),
                          const SizedBox(width: 10),
                          Expanded(
                            child: Text(
                              bioReady
                                  ? 'Se pedirá tu ${bioStatus.shortLabel.toLowerCase()} al confirmar este pago. Sin esperar códigos por correo.'
                                  : '${bioStatus.description} Cambia al método Correo o registra tu biometría en Ajustes.',
                              style: Theme.of(ctx).textTheme.bodySmall,
                            ),
                          ),
                        ],
                      ),
                    ),
                  ] else ...[
                    if ((widget.appState.session?.correo ?? '').isNotEmpty)
                      Padding(
                        padding: const EdgeInsets.only(bottom: 6),
                        child: Text(
                          'Correo destino: ${widget.appState.session!.correo}',
                          style: Theme.of(ctx)
                              .textTheme
                              .bodySmall
                              ?.copyWith(color: cs.onSurfaceVariant),
                        ),
                      ),
                    OutlinedButton.icon(
                      key: const ValueKey('sendPinEmailButton'),
                      onPressed: busy
                          ? null
                          : () async {
                              setModalState(() {
                                sendingPin = true;
                                dialogError = null;
                              });
                              try {
                                final r = await widget.appState.api
                                    .enviarPin2fa(cuenta.numeroCuenta);
                                final sentReal = r['correoEnviado'] == true;
                                final demoPin = r['pin2fa']?.toString();
                                if (demoPin != null && demoPin.isNotEmpty) {
                                  pinCtrl.text = demoPin;
                                }
                                setModalState(() {
                                  if (demoPin != null && demoPin.isNotEmpty) {
                                    pinHintIsWarning = !sentReal;
                                    pinHint = sentReal
                                        ? 'PIN enviado a ${r['correoDestino']} (Modo pruebas: $demoPin autocompletado).'
                                        : 'El servidor no tiene correo configurado (no salió email a ${r['correoDestino'] ?? 'tu correo'}). PIN temporal autocompletado: $demoPin';
                                  } else {
                                    pinHintIsWarning = false;
                                    pinHint =
                                        'PIN 2FA enviado a ${r['correoDestino'] ?? 'tu correo'}. Revisa tu bandeja o spam.';
                                  }
                                });
                              } catch (e) {
                                setModalState(() => dialogError = e.toString());
                              } finally {
                                if (ctx.mounted) {
                                  setModalState(() => sendingPin = false);
                                }
                              }
                            },
                      icon: sendingPin
                          ? const SizedBox(
                              width: 16,
                              height: 16,
                              child: CircularProgressIndicator(strokeWidth: 2),
                            )
                          : const Icon(Icons.mark_email_read_rounded),
                      label: const Text('Enviar PIN 2FA a mi correo'),
                    ),
                    if (pinHint != null) ...[
                      const SizedBox(height: 8),
                      Container(
                        padding: const EdgeInsets.all(10),
                        decoration: BoxDecoration(
                          color: pinHintIsWarning
                              ? const Color(0xFFFEF3C7)
                              : cs.primaryContainer.withValues(alpha: 0.4),
                          borderRadius: BorderRadius.circular(10),
                        ),
                        child: Text(
                          pinHint!,
                          style: TextStyle(
                            fontSize: 12,
                            color: pinHintIsWarning
                                ? const Color(0xFF92400E)
                                : cs.primary,
                            fontWeight: FontWeight.w600,
                          ),
                        ),
                      ),
                    ],
                    const SizedBox(height: 10),
                    TextField(
                      key: const ValueKey('paymentPinField'),
                      controller: pinCtrl,
                      keyboardType: TextInputType.number,
                      inputFormatters: [
                        FilteringTextInputFormatter.digitsOnly,
                        LengthLimitingTextInputFormatter(6),
                      ],
                      maxLength: 6,
                      decoration: const InputDecoration(
                        labelText: 'PIN de seguridad 2FA (6 dígitos)',
                        border: OutlineInputBorder(),
                        counterText: '',
                      ),
                    ),
                  ],
                  const SizedBox(height: 8),
                  CheckboxListTile(
                    key: const ValueKey('confirmExplicitCheckbox'),
                    value: confirmedCheck,
                    contentPadding: EdgeInsets.zero,
                    controlAffinity: ListTileControlAffinity.leading,
                    title: const Text(
                      'Confirmo explícitamente el servicio, referencia e importe de esta operación.',
                      style: TextStyle(fontSize: 13),
                    ),
                    onChanged: busy
                        ? null
                        : (v) => setModalState(() => confirmedCheck = v ?? false),
                  ),
                  if (dialogError != null)
                    Padding(
                      padding: const EdgeInsets.only(top: 6),
                      child: Text(
                        dialogError!,
                        style: TextStyle(color: cs.error, fontSize: 12),
                      ),
                    ),
                ],
              ),
            ),
            ),
            actions: [
              TextButton(
                onPressed: busy ? null : () => Navigator.of(ctx).pop(null),
                child: const Text('Cancelar'),
              ),
              FilledButton.icon(
                key: const ValueKey('authorizePaymentButton'),
                onPressed: busy || (useBiometrics && !bioReady)
                    ? null
                    : () async {
                        if (!confirmedCheck) {
                          setModalState(() => dialogError =
                              'Marca la casilla de confirmación explícita.');
                          return;
                        }
                        if (useBiometrics) {
                          setModalState(() {
                            verifyingBio = true;
                            dialogError = null;
                          });
                          try {
                            await widget.appState.biometric.verify(
                              localizedReason:
                                  'Autoriza el pago de ${AppFormatters.formatCurrency(monto)} en ${srv.nombreServicio}',
                              signInTitle: 'Autorizar Pago PuntoRed',
                              signInHint: 'Usa tu huella o Face ID para confirmar',
                            );
                            if (ctx.mounted) {
                              Navigator.of(ctx).pop(<String, String>{
                                'method': 'BIOMETRIA_MOVIL',
                              });
                            }
                          } on BiometricAuthException catch (e) {
                            if (ctx.mounted) {
                              setModalState(() => dialogError = e.message);
                            }
                          } catch (e) {
                            if (ctx.mounted) {
                              setModalState(() => dialogError = e.toString());
                            }
                          } finally {
                            if (ctx.mounted) {
                              setModalState(() => verifyingBio = false);
                            }
                          }
                          return;
                        }

                        final pin = pinCtrl.text.trim();
                        if (!RegExp(r'^\d{6}$').hasMatch(pin)) {
                          setModalState(() => dialogError =
                              'Ingresa o solicita el PIN 2FA de 6 dígitos.');
                          return;
                        }
                        Navigator.of(ctx).pop(<String, String>{
                          'method': 'PIN_CORREO',
                          'pin': pin,
                        });
                      },
                icon: verifyingBio
                    ? const SizedBox(
                        width: 16,
                        height: 16,
                        child: CircularProgressIndicator(strokeWidth: 2),
                      )
                    : Icon(useBiometrics ? bioIcon : Icons.verified_user_rounded),
                label: Text(
                  useBiometrics
                      ? (verifyingBio ? 'Verificando...' : 'Autorizar con Huella')
                      : 'Autorizar y Pagar',
                ),
              ),
            ],
          );
        },
      ),
    );
    pinCtrl.dispose();

    if (confirmedPayload != null) {
      await _ejecutarPago(
        metodo2fa: confirmedPayload['method'] ?? 'PIN_CORREO',
        pin2fa: confirmedPayload['pin'],
      );
    }
  }

  Future<void> _ejecutarPago({
    required String metodo2fa,
    String? pin2fa,
  }) async {
    final cuenta = _cuentaSeleccionada;
    final srv = _servicioSeleccionado;
    final val = _validacion;
    final monto = double.tryParse(_montoCtrl.text.trim().replaceAll(',', '.'));
    if (cuenta == null || srv == null || val == null || monto == null || monto < 1) {
      if (mounted) {
        setState(() => _error = 'Verifica los datos del servicio, referencia y monto antes de pagar.');
      }
      return;
    }
    final aval = val.camposAdicionalesAval ?? {};

    setState(() {
      _procesando = true;
      _error = null;
    });

    final basePayload = <String, dynamic>{
      'numeroCuenta': cuenta.numeroCuenta,
      'tipoOperacion': srv.tipoOperacion,
      'nombreServicio': srv.nombreServicio,
      'nombreProducto': srv.nombreProducto,
      'categoria': srv.categoria,
      if (srv.logoUrl != null) 'logoUrl': srv.logoUrl,
      'referencia1': _ref1Ctrl.text.trim(),
      if (_ref2Ctrl.text.trim().isNotEmpty) 'referencia2': _ref2Ctrl.text.trim(),
      'monto': monto,
      if (srv.idConvenio != null) 'idConvenio': srv.idConvenio,
      if (srv.proveedorCodigo != null) 'codigoProveedor': srv.proveedorCodigo,
      if (srv.codigoCategoria != null) 'codigoCategoria': srv.codigoCategoria,
      if (srv.codigoProducto != null) 'codigoProducto': srv.codigoProducto,
      if (srv.sku != null) 'sku': srv.sku,
      if (srv.idPin != null) 'idPin': srv.idPin,
      if (srv.idSubcategoriaPin != null)
        'idSubcategoriaPin': srv.idSubcategoriaPin,
      if (_opcionSeleccionada?.codigoRegistro != null)
        'codigoRegistro': _opcionSeleccionada!.codigoRegistro,
      if (_iacCtrl.text.trim().isNotEmpty) 'codigoIac': _iacCtrl.text.trim(),
      if (val.trace != null) 'traceValidacion': val.trace,
      'tokenValidacion': val.tokenValidacion ?? '',
      if (aval['montoQuery'] != null) 'montoQuery': aval['montoQuery'],
      if (aval['aditionalValue54Eco'] != null)
        'aditionalValue54Eco': aval['aditionalValue54Eco'],
      if (aval['aditionalValue62Eco'] != null)
        'aditionalValue62Eco': aval['aditionalValue62Eco'],
      if (aval['accountDataAcredited'] != null)
        'accountDataAcredited': aval['accountDataAcredited'],
      if (aval['additionalCompanyCode'] != null)
        'additionalCompanyCode': aval['additionalCompanyCode'],
      'confirmacionExplicita': true,
      'usarRespaldoSimulado': widget.appState.usarRespaldoSimulado,
      if (widget.appState.usarRespaldoSimulado)
        'resultadoSimulado': _resultadoSimulado,
      if ((srv.leyenda ?? srv.descripcion ?? '').isNotEmpty)
        'leyendaProducto': srv.leyenda ?? srv.descripcion,
    };

    try {
      PagoPuntoredResponse resp;
      if (metodo2fa == 'BIOMETRIA_MOVIL') {
        try {
          resp = await widget.appState.api.realizarPagoPuntored({
            ...basePayload,
            'metodo2fa': 'BIOMETRIA_MOVIL',
            'biometriaVerificada': true,
          });
        } on ApiClientException catch (e) {
          // Compatibilidad temporal mientras el servidor previo en Render no tenga BIOMETRIA_MOVIL.
          if (e.status == 400 && (e.codigo == 1 || e.codigo == 16)) {
            final pinResp =
                await widget.appState.api.enviarPin2fa(cuenta.numeroCuenta);
            final fallbackPin = pinResp['pin2fa']?.toString();
            if (fallbackPin == null || fallbackPin.isEmpty) {
              rethrow;
            }
            resp = await widget.appState.api.realizarPagoPuntored({
              ...basePayload,
              'pin2fa': fallbackPin,
            });
          } else {
            rethrow;
          }
        }
      } else {
        resp = await widget.appState.api.realizarPagoPuntored({
          ...basePayload,
          'metodo2fa': 'PIN_CORREO',
          'pin2fa': pin2fa ?? '',
        });
      }

      await _refrescarSaldosSinBloquear();
      if (mounted) {
        setState(() {
          _resultadoPago = resp;
        });
        WidgetsBinding.instance.addPostFrameCallback((_) {
          final ctx = _resultCardKey.currentContext;
          if (ctx != null) {
            Scrollable.ensureVisible(
              ctx,
              duration: const Duration(milliseconds: 350),
              curve: Curves.easeOut,
            );
          }
        });
        final norm = resp.estado.toUpperCase();
        final snackText = norm == 'EXITOSA'
            ? 'Pago aplicado correctamente (${AppFormatters.formatCurrency(resp.monto)}).'
            : (norm == 'RECHAZADA'
                ? 'Pago rechazado por PuntoRed${resp.codigoRespuestaProveedor != null ? ' (${resp.codigoRespuestaProveedor})' : ''}. No se descontó saldo.'
                : 'Operación en estado $norm. Consulta el detalle abajo.');
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(
            content: Text(snackText),
            behavior: SnackBarBehavior.floating,
          ),
        );
      }
    } catch (e) {
      if (mounted) setState(() => _error = e.toString());
    } finally {
      if (mounted) setState(() => _procesando = false);
    }
  }

  Future<void> _refrescarSaldosSinBloquear() async {
    try {
      final cuentas = await widget.appState.api.obtenerMisCuentas();
      if (mounted) {
        setState(() {
          _cuentas = cuentas;
          if (_cuentaSeleccionada != null) {
            final m = cuentas.where((c) => c.numeroCuenta == _cuentaSeleccionada!.numeroCuenta);
            if (m.isNotEmpty) _cuentaSeleccionada = m.first;
          }
        });
      }
    } catch (_) {
      // Mantiene resultado del pago aunque falle recarga secundaria.
    }
  }

  Future<void> _verificarEstadoPendiente() async {
    final id = _resultadoPago?.idTransaccionLocal;
    if (id == null) return;
    setState(() {
      _consultandoEstado = true;
      _error = null;
    });
    try {
      final det = await widget.appState.api.consultarDetallePago(
        id,
        consultarEstadoProveedor: true,
      );
      final tx = det.transaccion;
      if (mounted) {
        setState(() {
          _resultadoPago = PagoPuntoredResponse(
            codigo: tx.estado == 'EXITOSA' ? 0 : (tx.estado == 'RECHAZADA' ? 29 : 30),
            mensaje: det.mensaje.isNotEmpty ? det.mensaje : tx.mensajeRespuesta,
            estado: tx.estado,
            transaccionConfirmada: tx.estado == 'EXITOSA',
            idTransaccionLocal: tx.id,
            idTransaccionProveedor: tx.idTransaccionProveedor,
            codigoAutorizacion: tx.codigoAutorizacion,
            trace: tx.trace,
            mensajeProveedor: tx.mensajeRespuesta,
            numeroCuenta: tx.numeroCuenta,
            nombreServicio: tx.nombreServicio,
            nombreProducto: tx.nombreProducto,
            logoUrl: tx.logoUrl,
            referencia1: tx.referencia1,
            monto: tx.monto,
            saldoAnterior: _resultadoPago?.saldoAnterior ?? tx.monto,
            saldoNuevo: _resultadoPago?.saldoNuevo ?? tx.monto,
            ticket: tx.ticket,
            fechaRegistro: tx.fechaRegistro,
          );
        });
      }
      await _refrescarSaldosSinBloquear();
    } catch (e) {
      if (mounted) setState(() => _error = e.toString());
    } finally {
      if (mounted) setState(() => _consultandoEstado = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    final tt = Theme.of(context).textTheme;

    if (_loadingInit) {
      return const Center(child: CircularProgressIndicator());
    }

    final validacionOk = _validacion?.referenciaValida == true;

    return ListView(
      controller: _scrollCtrl,
      padding: const EdgeInsets.all(16),
      children: [
        Row(
          mainAxisAlignment: MainAxisAlignment.spaceBetween,
          children: [
            Expanded(
              child: Text(
                'Realizar Pago',
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: tt.titleLarge?.copyWith(fontWeight: FontWeight.bold),
              ),
            ),
            TextButton.icon(
              onPressed: widget.onPickFromCatalog,
              icon: const Icon(Icons.grid_view_rounded),
              label: const Text('Catálogo'),
            ),
          ],
        ),
        if (_error != null)
          Card(
            color: cs.errorContainer,
            child: Padding(
              padding: const EdgeInsets.all(12),
              child: Text(_error!, style: TextStyle(color: cs.onErrorContainer)),
            ),
          ),
        Card(
          child: Padding(
            padding: const EdgeInsets.all(16),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Text('1. Cuenta de cargo y Servicio',
                    style: tt.titleMedium?.copyWith(fontWeight: FontWeight.bold)),
                const SizedBox(height: 12),
                DropdownButtonFormField<String>(
                  initialValue: _cuentaSeleccionada?.numeroCuenta,
                  isExpanded: true,
                  decoration: const InputDecoration(
                    labelText: 'Cuenta de origen',
                    border: OutlineInputBorder(),
                  ),
                  items: _cuentas
                      .map((c) => DropdownMenuItem(
                            value: c.numeroCuenta,
                            child: Text(
                              '${AppFormatters.formatAccountNumber(c.numeroCuenta)} (${AppFormatters.formatCurrency(c.saldo)})',
                              overflow: TextOverflow.ellipsis,
                            ),
                          ))
                      .toList(),
                  onChanged: (val) {
                    final matched = _cuentas.where((c) => c.numeroCuenta == val);
                    if (matched.isEmpty) return;
                    setState(() {
                      _cuentaSeleccionada = matched.first;
                    });
                  },
                ),
                const SizedBox(height: 12),
                InkWell(
                  key: const ValueKey('paymentServicePicker'),
                  borderRadius: BorderRadius.circular(8),
                  onTap: _catalogo.isEmpty ? null : _openServicePicker,
                  child: InputDecorator(
                    decoration: const InputDecoration(
                      labelText: 'Servicio / Producto Puntored',
                      border: OutlineInputBorder(),
                      suffixIcon: Icon(Icons.manage_search_rounded),
                    ),
                    child: Text(
                      _servicioSeleccionado != null
                          ? '${_servicioSeleccionado!.nombreServicio} • ${_servicioSeleccionado!.nombreProducto} (${_servicioSeleccionado!.tipoOperacion})'
                          : 'Toca para buscar en ${_catalogo.length} servicios...',
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: _servicioSeleccionado == null
                          ? TextStyle(color: cs.onSurfaceVariant)
                          : null,
                    ),
                  ),
                ),
                if (_servicioSeleccionado != null) ...[
                  const SizedBox(height: 12),
                  ListTile(
                    contentPadding: EdgeInsets.zero,
                    leading: ServiceLogoWidget(
                      logoUrl: _servicioSeleccionado!.logoUrl,
                      name: _servicioSeleccionado!.nombreServicio,
                      tipoOperacion: _servicioSeleccionado!.tipoOperacion,
                    ),
                    title: Text(_servicioSeleccionado!.nombreServicio,
                        style: const TextStyle(fontWeight: FontWeight.bold)),
                    subtitle: Text(
                      '${_servicioSeleccionado!.categoria} • ${_servicioSeleccionado!.nombreProducto}',
                    ),
                  ),
                ],
              ],
            ),
          ),
        ),
        const SizedBox(height: 12),
        Card(
          child: Padding(
            padding: const EdgeInsets.all(16),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Text('2. Consulta y Validación de Referencia',
                    style: tt.titleMedium?.copyWith(fontWeight: FontWeight.bold)),
                const SizedBox(height: 4),
                Text(
                  'Es obligatorio validar la referencia en el proveedor antes de habilitar el pago.',
                  style: tt.bodySmall?.copyWith(color: cs.onSurfaceVariant),
                ),
                const SizedBox(height: 12),
                TextField(
                  key: const ValueKey('payReferenceField'),
                  controller: _ref1Ctrl,
                  keyboardType: TextInputType.number,
                  inputFormatters: [
                    FilteringTextInputFormatter.digitsOnly,
                    LengthLimitingTextInputFormatter(_maxRefLen),
                  ],
                  onChanged: (_) => _invalidateReferenceValidation(),
                  decoration: InputDecoration(
                    labelText: _servicioSeleccionado?.etiquetaReferencia1 ??
                        (_esRecaudoServicio
                            ? 'Referencia numérica (8 a 30 dígitos)'
                            : 'Número celular (10 dígitos)'),
                    hintText: _esRecaudoServicio ? 'Solo dígitos numéricos' : 'Ej. 5512345678',
                    border: const OutlineInputBorder(),
                  ),
                ),
                if (_servicioSeleccionado?.etiquetaReferencia2 != null ||
                    _servicioSeleccionado?.tipoOperacion == 'RECAUDO_V2') ...[
                  const SizedBox(height: 10),
                  TextField(
                    controller: _ref2Ctrl,
                    keyboardType: TextInputType.number,
                    inputFormatters: [
                      FilteringTextInputFormatter.digitsOnly,
                      LengthLimitingTextInputFormatter(30),
                    ],
                    onChanged: (_) => _invalidateReferenceValidation(),
                    decoration: InputDecoration(
                      labelText:
                          _servicioSeleccionado?.etiquetaReferencia2 ?? 'Referencia secundaria',
                      border: const OutlineInputBorder(),
                    ),
                  ),
                ],
                if (_servicioSeleccionado?.tipoOperacion == 'RECAUDO_V2') ...[
                  const SizedBox(height: 10),
                  TextField(
                    controller: _iacCtrl,
                    keyboardType: TextInputType.number,
                    inputFormatters: [
                      FilteringTextInputFormatter.digitsOnly,
                      LengthLimitingTextInputFormatter(20),
                    ],
                    onChanged: (_) => _invalidateReferenceValidation(),
                    decoration: const InputDecoration(
                      labelText: 'Código IAC / Barra (opcional)',
                      border: OutlineInputBorder(),
                    ),
                  ),
                ],
                const SizedBox(height: 12),
                FilledButton.tonalIcon(
                  key: const ValueKey('validateRefButton'),
                  onPressed: _validando ? null : _validarReferencia,
                  icon: _validando
                      ? const SizedBox(
                          width: 18,
                          height: 18,
                          child: CircularProgressIndicator(strokeWidth: 2),
                        )
                      : const Icon(Icons.fact_check_rounded),
                  label: Text(_validando ? 'Validando con Puntored...' : 'Validar Referencia'),
                ),
                if (_validacion != null) ...[
                  const SizedBox(height: 12),
                  Container(
                    padding: const EdgeInsets.all(12),
                    decoration: BoxDecoration(
                      color: validacionOk
                          ? const Color(0xFFD1FAE5)
                          : cs.errorContainer.withValues(alpha: 0.55),
                      borderRadius: BorderRadius.circular(12),
                    ),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Row(
                          children: [
                            Icon(
                              validacionOk
                                  ? Icons.verified_rounded
                                  : Icons.error_outline_rounded,
                              color: validacionOk
                                  ? const Color(0xFF065F46)
                                  : cs.error,
                              size: 18,
                            ),
                            const SizedBox(width: 6),
                            Expanded(
                              child: Text(
                                validacionOk
                                    ? 'Referencia válida — Pago habilitado'
                                    : 'Referencia rechazada — Respuesta del proveedor',
                                style: TextStyle(
                                  color: validacionOk
                                      ? const Color(0xFF065F46)
                                      : cs.onErrorContainer,
                                  fontWeight: FontWeight.bold,
                                ),
                              ),
                            ),
                          ],
                        ),
                        if (_validacion?.mensajeConvenio != null)
                          Text(
                            _validacion!.mensajeConvenio!,
                            style: TextStyle(
                              color: validacionOk
                                  ? const Color(0xFF065F46)
                                  : cs.onErrorContainer,
                              fontSize: 12,
                            ),
                          ),
                        if (_validacion?.trace != null)
                          Text(
                            'Trace validación: ${_validacion!.trace}',
                            style: TextStyle(
                              color: validacionOk
                                  ? const Color(0xFF065F46)
                                  : cs.onErrorContainer,
                              fontSize: 12,
                            ),
                          ),
                      ],
                    ),
                  ),
                ],
              ],
            ),
          ),
        ),
        const SizedBox(height: 12),
        Card(
          child: Padding(
            padding: const EdgeInsets.all(16),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Text('3. Importe y Confirmación',
                    style: tt.titleMedium?.copyWith(fontWeight: FontWeight.bold)),
                const SizedBox(height: 12),
                if (_validacion != null && _validacion!.opciones.isNotEmpty) ...[
                  DropdownButtonFormField<String>(
                    initialValue: _opcionSeleccionada?.codigoRegistro,
                    isExpanded: true,
                    decoration: const InputDecoration(
                      labelText: 'Opción devuelta por el convenio',
                      border: OutlineInputBorder(),
                    ),
                    items: _validacion!.opciones
                        .map((o) => DropdownMenuItem(
                              value: o.codigoRegistro ?? '',
                              child: Text(
                                '${o.descripcionRegistro ?? 'Opción'} (${AppFormatters.formatCurrency(o.monto)})',
                                overflow: TextOverflow.ellipsis,
                              ),
                            ))
                        .toList(),
                    onChanged: (val) {
                      final matched = _validacion!.opciones
                          .where((o) => (o.codigoRegistro ?? '') == val);
                      if (matched.isEmpty) return;
                      final op = matched.first;
                      setState(() {
                        _opcionSeleccionada = op;
                        if (op.monto != null) {
                          _montoCtrl.text = op.monto!.toStringAsFixed(2);
                        }
                      });
                    },
                  ),
                  const SizedBox(height: 12),
                ],
                TextField(
                  controller: _montoCtrl,
                  readOnly: !validacionOk ||
                      _isPrecioFijoServicio ||
                      !(_validacion?.montoEditable ?? true),
                  keyboardType: const TextInputType.numberWithOptions(decimal: true),
                  inputFormatters: [DecimalInputFormatter(maxIntegerDigits: 7, maxDecimalDigits: 2)],
                  decoration: InputDecoration(
                    labelText: 'Monto a pagar (MXN)',
                    prefixText: '\$ ',
                    helperText: (_isPrecioFijoServicio ||
                            _validacion?.montoEditable == false)
                        ? 'Precio fijo preestablecido por el producto (no editable)'
                        : !validacionOk
                            ? 'Valida primero la referencia para habilitar el importe'
                            : (_validacion?.montoMinimo != null ||
                                    _validacion?.montoMaximo != null)
                                ? 'Rango permitido: ${AppFormatters.formatCurrency(_validacion?.montoMinimo)} a ${AppFormatters.formatCurrency(_validacion?.montoMaximo)}'
                                : null,
                    border: const OutlineInputBorder(),
                  ),
                ),
                const SizedBox(height: 14),
                if (widget.appState.usarRespaldoSimulado) ...[
                  Text(
                    'Escenario en caso de simulación (-1 / 1)',
                    style: tt.bodySmall?.copyWith(fontWeight: FontWeight.w600),
                  ),
                  const SizedBox(height: 6),
                  SegmentedButton<String>(
                    segments: const [
                      ButtonSegment(
                        value: '1',
                        label: Text('1 · Aceptada'),
                        icon: Icon(Icons.check_circle_outline, size: 16),
                      ),
                      ButtonSegment(
                        value: '-1',
                        label: Text('-1 · Rechazada'),
                        icon: Icon(Icons.cancel_outlined, size: 16),
                      ),
                    ],
                    selected: {_resultadoSimulado},
                    onSelectionChanged: (sel) =>
                        setState(() => _resultadoSimulado = sel.first),
                  ),
                  const SizedBox(height: 12),
                ],
                FilledButton.icon(
                  key: const ValueKey('openConfirmPaymentButton'),
                  onPressed: (!validacionOk || _procesando) ? null : _abrirConfirmacionExplicita,
                  icon: _procesando
                      ? const SizedBox(
                          width: 18,
                          height: 18,
                          child: CircularProgressIndicator(strokeWidth: 2),
                        )
                      : const Icon(Icons.lock_clock_rounded),
                  label: Text(
                    validacionOk
                        ? (_procesando ? 'Procesando pago...' : 'Continuar a Confirmación')
                        : 'Valida la referencia para continuar',
                  ),
                ),
              ],
            ),
          ),
        ),
        if (_resultadoPago != null) ...[
          const SizedBox(height: 12),
          _buildResultCard(_resultadoPago!, tt, cs),
        ],
      ],
    );
  }

  Widget _buildResultCard(PagoPuntoredResponse r, TextTheme tt, ColorScheme cs) {
    final norm = r.estado.toUpperCase();
    final isOk = norm == 'EXITOSA';
    final isReject = norm == 'RECHAZADA';

    return Card(
      key: _resultCardKey,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(14),
        side: BorderSide(
          color: isOk
              ? const Color(0xFF10B981)
              : (isReject ? cs.error : const Color(0xFFF59E0B)),
          width: 1.5,
        ),
      ),
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Row(
              mainAxisAlignment: MainAxisAlignment.spaceBetween,
              children: [
                Expanded(
                  child: Text(
                    'Resultado de la Operación',
                    style: tt.titleMedium?.copyWith(fontWeight: FontWeight.bold),
                  ),
                ),
                const SizedBox(width: 8),
                StatusBadge(estado: r.estado),
              ],
            ),
            const SizedBox(height: 8),
            Text(r.mensaje, style: tt.bodyMedium?.copyWith(fontWeight: FontWeight.w600)),
            if (r.correoComprobante != null && r.correoComprobante!.isNotEmpty) ...[
              const SizedBox(height: 8),
              Container(
                padding: const EdgeInsets.all(10),
                decoration: BoxDecoration(
                  color: (r.comprobanteEnviadoCorreo == true
                          ? const Color(0xFF10B981)
                          : cs.secondary)
                      .withValues(alpha: 0.12),
                  borderRadius: BorderRadius.circular(10),
                ),
                child: Row(
                  children: [
                    Icon(
                      Icons.mark_email_read_outlined,
                      size: 18,
                      color: r.comprobanteEnviadoCorreo == true
                          ? const Color(0xFF065F46)
                          : cs.onSurfaceVariant,
                    ),
                    const SizedBox(width: 8),
                    Expanded(
                      child: Text(
                        r.comprobanteEnviadoCorreo == true
                            ? 'Comprobante enviado al correo ${r.correoComprobante}'
                            : 'Comprobante generado para ${r.correoComprobante}',
                        style: const TextStyle(fontSize: 12, fontWeight: FontWeight.w600),
                      ),
                    ),
                  ],
                ),
              ),
            ],
            if (r.esSimulada) ...[
              const SizedBox(height: 8),
              Container(
                padding: const EdgeInsets.all(10),
                decoration: BoxDecoration(
                  color: cs.primaryContainer.withValues(alpha: 0.4),
                  borderRadius: BorderRadius.circular(10),
                ),
                child: Row(
                  children: [
                    Icon(Icons.science_rounded, size: 18, color: cs.primary),
                    const SizedBox(width: 8),
                    Expanded(
                      child: Text(
                        'Simulación transparente (sin cobro real al proveedor).',
                        style: TextStyle(
                          color: cs.onSurface,
                          fontSize: 12,
                          fontWeight: FontWeight.w600,
                        ),
                      ),
                    ),
                  ],
                ),
              ),
            ],
            if (isReject) ...[
              const SizedBox(height: 10),
              Container(
                padding: const EdgeInsets.all(10),
                decoration: BoxDecoration(
                  color: cs.errorContainer.withValues(alpha: 0.45),
                  borderRadius: BorderRadius.circular(10),
                ),
                child: Text(
                  r.codigoRespuestaProveedor == 'HE11'
                      ? 'PuntoRed en ambiente de pruebas rechazó esta operación (código HE11). No se realizó ningún descuento a tu cuenta.'
                      : 'La operación fue rechazada por el proveedor. Tu saldo permanece intacto.',
                  style: TextStyle(color: cs.onErrorContainer, fontSize: 12),
                ),
              ),
            ],
            const Divider(height: 18),
            _summaryRow(
              'Producto',
              (r.nombreProducto != null && r.nombreProducto!.isNotEmpty)
                  ? r.nombreProducto!
                  : r.nombreServicio,
            ),
            _summaryRow('Servicio', r.nombreServicio),
            _summaryRow(
              'Resultado (-1 / 1)',
              (r.indicadorResultado ?? (isOk ? 1 : -1)) == 1
                  ? '1 (Operación Aceptada)'
                  : '-1 (Operación Rechazada)',
            ),
            if (r.upc != null && r.upc!.isNotEmpty) _summaryRow('UPC enviado', r.upc!),
            _summaryRow('Referencia', r.referencia1),
            _summaryRow('Importe', AppFormatters.formatCurrency(r.monto)),
            if (r.codigoRespuestaProveedor != null && r.codigoRespuestaProveedor!.isNotEmpty)
              _summaryRow('Código proveedor', r.codigoRespuestaProveedor!),
            if (r.codigoAutorizacion != null && r.codigoAutorizacion!.isNotEmpty)
              _summaryRow('Autorización / Folio', r.codigoAutorizacion!),
            if (r.idTransaccionProveedor != null && r.idTransaccionProveedor!.isNotEmpty)
              _summaryRow('ID Proveedor', r.idTransaccionProveedor!),
            if (r.trace != null && r.trace!.isNotEmpty) _summaryRow('Trace', r.trace!),
            if (r.pinContenido != null && r.pinContenido!.isNotEmpty)
              _summaryRow('Contenido PIN', r.pinContenido!),
            _summaryRow('Saldo anterior', AppFormatters.formatCurrency(r.saldoAnterior)),
            _summaryRow('Saldo actual', AppFormatters.formatCurrency(r.saldoNuevo)),
            if (!isOk && !isReject) ...[
              const SizedBox(height: 10),
              Container(
                padding: const EdgeInsets.all(10),
                decoration: BoxDecoration(
                  color: const Color(0xFFFEF3C7),
                  borderRadius: BorderRadius.circular(10),
                ),
                child: const Text(
                  'Esta operación no ha sido confirmada por el proveedor. No se marca como exitosa hasta recibir confirmación definitiva.',
                  style: TextStyle(color: Color(0xFF92400E), fontSize: 12),
                ),
              ),
              const SizedBox(height: 10),
              OutlinedButton.icon(
                onPressed: _consultandoEstado ? null : _verificarEstadoPendiente,
                icon: _consultandoEstado
                    ? const SizedBox(
                        width: 16,
                        height: 16,
                        child: CircularProgressIndicator(strokeWidth: 2),
                      )
                    : const Icon(Icons.sync_rounded),
                label: const Text('Consultar Estado en Tiempo Real'),
              ),
            ],
            if (r.ticket != null) ...[
              const SizedBox(height: 12),
              TicketCard(ticket: r.ticket!),
            ],
            const SizedBox(height: 10),
            Wrap(
              alignment: WrapAlignment.spaceBetween,
              spacing: 8,
              runSpacing: 6,
              children: [
                OutlinedButton.icon(
                  onPressed: () async {
                    final texto = [
                      'COMPROBANTE PUNTORED (${r.estado})',
                      'Servicio: ${r.nombreServicio}',
                      'Referencia: ${r.referencia1}',
                      'Importe: ${AppFormatters.formatCurrency(r.monto)}',
                      if (r.codigoAutorizacion != null) 'Autorización: ${r.codigoAutorizacion}',
                      if (r.idTransaccionProveedor != null) 'Folio: ${r.idTransaccionProveedor}',
                      if (r.trace != null) 'Trace: ${r.trace}',
                      'Saldo actual: ${AppFormatters.formatCurrency(r.saldoNuevo)}',
                    ].join('\n');
                    await Clipboard.setData(ClipboardData(text: texto));
                    if (mounted) {
                      ScaffoldMessenger.of(context).showSnackBar(
                        const SnackBar(content: Text('Comprobante copiado al portapapeles.')),
                      );
                    }
                  },
                  icon: const Icon(Icons.copy_all_rounded, size: 18),
                  label: const Text('Copiar Comprobante'),
                ),
                TextButton.icon(
                  onPressed: widget.onOpenHistory,
                  icon: const Icon(Icons.history_rounded),
                  label: const Text('Ver en Historial de Pagos'),
                ),
              ],
            ),
          ],
        ),
      ),
    );
  }

  Widget _summaryRow(String label, String value) {
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 2),
      child: Row(
        mainAxisAlignment: MainAxisAlignment.spaceBetween,
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Flexible(
            flex: 2,
            child: Text(
              label,
              style: const TextStyle(color: Colors.grey, fontSize: 13),
            ),
          ),
          const SizedBox(width: 10),
          Flexible(
            flex: 3,
            child: Text(
              value,
              textAlign: TextAlign.end,
              style: const TextStyle(fontWeight: FontWeight.w600, fontSize: 13),
            ),
          ),
        ],
      ),
    );
  }

  Future<void> _openServicePicker() async {
    final chosen = await showModalBottomSheet<CatalogoServicioItem>(
      context: context,
      isScrollControlled: true,
      useSafeArea: true,
      builder: (ctx) => _ServicePickerSheet(
        catalogo: _catalogo,
        selected: _servicioSeleccionado,
      ),
    );
    if (chosen == null || !mounted) return;
    setState(() {
      _servicioSeleccionado = chosen;
      _validacion = null;
      _opcionSeleccionada = null;
      _resultadoPago = null;
      _error = null;
      _ref1Ctrl.clear();
      _ref2Ctrl.clear();
      _iacCtrl.clear();
      _montoCtrl.text = chosen.precioSugerido != null
          ? chosen.precioSugerido!.toStringAsFixed(2)
          : '';
    });
  }
}

class _ServicePickerSheet extends StatefulWidget {
  final List<CatalogoServicioItem> catalogo;
  final CatalogoServicioItem? selected;

  const _ServicePickerSheet({
    required this.catalogo,
    required this.selected,
  });

  @override
  State<_ServicePickerSheet> createState() => _ServicePickerSheetState();
}

class _ServicePickerSheetState extends State<_ServicePickerSheet> {
  final _searchCtrl = TextEditingController();
  String _query = '';

  @override
  void dispose() {
    _searchCtrl.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final q = _query.trim().toLowerCase();
    final filtered = q.isEmpty
        ? widget.catalogo
        : widget.catalogo.where((s) {
            return s.nombreServicio.toLowerCase().contains(q) ||
                s.nombreProducto.toLowerCase().contains(q) ||
                s.categoria.toLowerCase().contains(q) ||
                s.tipoOperacion.toLowerCase().contains(q) ||
                (s.codigoProducto?.toString().contains(q) ?? false);
          }).toList();
    final visible = filtered.length > 200 ? filtered.sublist(0, 200) : filtered;

    return FractionallySizedBox(
      heightFactor: 0.88,
      child: Padding(
        padding: EdgeInsets.only(
          left: 16,
          right: 16,
          top: 12,
          bottom: MediaQuery.viewInsetsOf(context).bottom + 12,
        ),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Row(
              children: [
                Expanded(
                  child: Text(
                    'Seleccionar Servicio (${filtered.length})',
                    style: Theme.of(context)
                        .textTheme
                        .titleMedium
                        ?.copyWith(fontWeight: FontWeight.bold),
                  ),
                ),
                IconButton(
                  onPressed: () => Navigator.of(context).pop(),
                  icon: const Icon(Icons.close_rounded),
                ),
              ],
            ),
            const SizedBox(height: 8),
            TextField(
              controller: _searchCtrl,
              autofocus: true,
              inputFormatters: [SingleSpaceTextFormatter(maxLength: 80)],
              decoration: InputDecoration(
                hintText: 'Buscar CFE, Telcel, código o producto...',
                prefixIcon: const Icon(Icons.search_rounded),
                border: const OutlineInputBorder(),
                suffixIcon: _query.isNotEmpty
                    ? IconButton(
                        onPressed: () {
                          _searchCtrl.clear();
                          setState(() => _query = '');
                        },
                        icon: const Icon(Icons.clear_rounded),
                      )
                    : null,
              ),
              onChanged: (v) => setState(() => _query = v),
            ),
            const SizedBox(height: 10),
            Expanded(
              child: visible.isEmpty
                  ? const Center(
                      child: Text('No hay servicios que coincidan con tu búsqueda.'),
                    )
                  : ListView.separated(
                      itemCount: visible.length,
                      separatorBuilder: (_, _) => const Divider(height: 1),
                      itemBuilder: (context, idx) {
                        final item = visible[idx];
                        final isSelected =
                            widget.selected?.claveUnica == item.claveUnica;
                        return ListTile(
                          leading: ServiceLogoWidget(
                            logoUrl: item.logoUrl,
                            name: item.nombreServicio,
                            tipoOperacion: item.tipoOperacion,
                            size: 38,
                          ),
                          title: Text(
                            item.nombreServicio,
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: const TextStyle(fontWeight: FontWeight.w600),
                          ),
                          subtitle: Text(
                            '${item.nombreProducto} • ${item.tipoOperacion}${item.codigoProducto != null ? ' • Cód ${item.codigoProducto}' : ''}',
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                          ),
                          trailing: isSelected
                              ? Icon(
                                  Icons.check_circle_rounded,
                                  color: Theme.of(context).colorScheme.primary,
                                )
                              : null,
                          onTap: () => Navigator.of(context).pop(item),
                        );
                      },
                    ),
            ),
          ],
        ),
      ),
    );
  }
}
