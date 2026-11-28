import 'dart:async';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import '../core/constants.dart';
import '../core/formatters.dart';
import '../core/input_formatters.dart';
import '../models/api_models.dart';
import '../state/app_state.dart';

class ClientsAdminScreen extends StatefulWidget {
  final AppState appState;

  const ClientsAdminScreen({super.key, required this.appState});

  @override
  State<ClientsAdminScreen> createState() => _ClientsAdminScreenState();
}

class _ClientsAdminScreenState extends State<ClientsAdminScreen> {
  final _searchCtrl = TextEditingController();
  final _rfcCtrl = TextEditingController();
  final _curpCtrl = TextEditingController();
  final _correoFilterCtrl = TextEditingController();
  bool _showFilters = false;

  List<ClienteData> _clientes = [];
  bool _loading = true;
  String? _error;
  String? _notice;

  @override
  void initState() {
    super.initState();
    _buscar();
  }

  @override
  void dispose() {
    _searchCtrl.dispose();
    _rfcCtrl.dispose();
    _curpCtrl.dispose();
    _correoFilterCtrl.dispose();
    super.dispose();
  }

  Future<void> _buscar() async {
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final filtros = <String, dynamic>{};
      if (_searchCtrl.text.trim().isNotEmpty) {
        filtros['nombre'] = _searchCtrl.text.trim();
      }
      if (_rfcCtrl.text.trim().isNotEmpty) {
        filtros['rfc'] = _rfcCtrl.text.trim().toUpperCase();
      }
      if (_curpCtrl.text.trim().isNotEmpty) {
        filtros['curp'] = _curpCtrl.text.trim().toUpperCase();
      }
      if (_correoFilterCtrl.text.trim().isNotEmpty) {
        filtros['correo'] = _correoFilterCtrl.text.trim();
      }
      final list = await widget.appState.api.buscarClientes(filtros);
      if (mounted) setState(() => _clientes = list);
    } catch (e) {
      if (mounted) setState(() => _error = e.toString());
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  Future<void> _toggleActivo(ClienteData c) async {
    setState(() {
      _error = null;
      _notice = null;
    });
    try {
      if (c.activo) {
        await widget.appState.api.darBajaCliente(c.rfc, motivo: 'Baja desde panel móvil');
        _notice = 'Cliente ${c.rfc} dado de baja.';
      } else {
        await widget.appState.api.reactivarCliente(c.rfc);
        _notice = 'Cliente ${c.rfc} reactivado.';
      }
      await _buscar();
    } catch (e) {
      if (mounted) setState(() => _error = e.toString());
    }
  }

  Future<void> _abrirFormularioCliente({ClienteData? existing}) async {
    final isEdit = existing != null;
    final dom = existing?.domicilio ?? <String, dynamic>{};

    final formKey = GlobalKey<FormState>();
    final nombre = TextEditingController(text: existing?.nombre ?? '');
    final segNombre = TextEditingController(text: existing?.segundoNombre ?? '');
    final terNombre = TextEditingController(text: existing?.tercerNombre ?? '');
    bool mostrarTercerNombre = (existing?.tercerNombre?.trim().isNotEmpty ?? false);
    final pat = TextEditingController(text: existing?.apellidoPaterno ?? '');
    final mat = TextEditingController(text: existing?.apellidoMaterno ?? '');
    final fecha = TextEditingController(text: '1995-05-15');
    final curp = TextEditingController(text: existing?.curp ?? '');
    final rfc = TextEditingController(text: existing?.rfc ?? '');
    final correo = TextEditingController(text: existing?.correo ?? '');
    final tel = TextEditingController(text: existing?.telefono ?? '');
    final ocup = TextEditingController(text: existing?.ocupacion ?? 'Ingeniero(a) en Sistemas / Software');
    final emp = TextEditingController(text: existing?.empresa ?? 'PuntoRed');
    final pwd = TextEditingController();
    final calle = TextEditingController(text: dom['calle']?.toString() ?? '');
    final ext = TextEditingController(text: dom['numeroExterior']?.toString() ?? '');
    final col = TextEditingController(text: dom['colonia']?.toString() ?? '');
    final mun = TextEditingController(text: dom['municipio']?.toString() ?? '');
    final est = TextEditingController(text: dom['estado']?.toString() ?? '');
    final cp = TextEditingController(text: dom['codigoPostal']?.toString() ?? '');

    String sexo = existing?.sexo == 'M' ? 'M' : 'H';
    String entidadCurp = 'GT';
    double rangoIngreso = AppConstants.rangosIngreso
        .map((r) => (r['valor'] as num).toDouble())
        .reduce((a, b) => (a - (existing?.ingresoMensual ?? 15000)).abs() <
                (b - (existing?.ingresoMensual ?? 15000)).abs()
            ? a
            : b);
    String nacionalidad = AppConstants.nacionalidades.contains(existing?.nacionalidad)
        ? existing!.nacionalidad
        : 'Mexicano';
    String estadoCivil = AppConstants.estadosCiviles.contains(existing?.estadoCivil)
        ? existing!.estadoCivil
        : 'Soltero';
    String pais = AppConstants.paises.contains(dom['pais']?.toString())
        ? dom['pais'].toString()
        : 'México';
    String profesionSel = AppConstants.profesiones.contains(ocup.text)
        ? ocup.text
        : AppConstants.profesiones.first;
    List<String> adminColonias = [];
    String? adminColoniaSel;
    bool adminCpLoading = false;
    String? adminCpStatus;
    int rol = AppConstants.rolUsuario;
    String? dlgError;
    final correoFieldKey = GlobalKey<FormFieldState<String>>();
    final initialCorreoNorm = (existing?.correo ?? '').trim().toLowerCase();
    Timer? emailCheckTimer;
    bool correoChecking = false;
    String? correoDuplicadoMsg;
    bool correoDisponibleOk = false;
    String ultimoCorreoConsultado = '';

    final saved = await showDialog<bool>(
      context: context,
      builder: (ctx) => StatefulBuilder(
        builder: (ctx, setModalState) => AlertDialog(
          insetPadding: const EdgeInsets.symmetric(horizontal: 14, vertical: 20),
          title: Text(isEdit ? 'Editar Cliente (${existing.rfc})' : 'Nuevo Usuario (Admin)'),
          content: SizedBox(
            width: double.maxFinite,
            child: SingleChildScrollView(
              child: Form(
                key: formKey,
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    _dlgSection(ctx, '1. Información Personal'),
                    if (!isEdit) ...[
                      DropdownButtonFormField<int>(
                        initialValue: rol,
                        decoration: const InputDecoration(
                          labelText: 'Rol',
                          border: OutlineInputBorder(),
                        ),
                        items: const [
                          DropdownMenuItem(value: 2, child: Text('Usuario Normal (2)')),
                          DropdownMenuItem(value: 1, child: Text('Administrador (1)')),
                        ],
                        onChanged: (v) => setModalState(() => rol = v ?? 2),
                      ),
                      const SizedBox(height: 14),
                    ],
                    _dlgField(
                      nombre,
                      'Nombre (mín. 3) *',
                      caps: TextCapitalization.words,
                      inputFormatters: [SingleSpaceTextFormatter(lettersOnly: true, maxLength: 50)],
                      validator: (v) => (v == null || v.trim().length < 3) ? 'Mínimo 3 letras' : null,
                    ),
                    _dlgField(
                      segNombre,
                      'Segundo nombre (opcional)',
                      caps: TextCapitalization.words,
                      inputFormatters: [SingleSpaceTextFormatter(lettersOnly: true, maxLength: 50)],
                      validator: (v) => (v != null && v.trim().isNotEmpty && v.trim().length < 3)
                          ? 'Mínimo 3 letras'
                          : null,
                    ),
                    Align(
                      alignment: Alignment.centerLeft,
                      child: TextButton.icon(
                        onPressed: () =>
                            setModalState(() => mostrarTercerNombre = !mostrarTercerNombre),
                        icon: Icon(mostrarTercerNombre ? Icons.remove : Icons.add, size: 16),
                        label: Text(mostrarTercerNombre ? 'Ocultar 3er+ nombre' : '+ 3er o más nombres'),
                      ),
                    ),
                    if (mostrarTercerNombre)
                      _dlgField(
                        terNombre,
                        '3er o más nombres',
                        caps: TextCapitalization.words,
                        inputFormatters: [SingleSpaceTextFormatter(lettersOnly: true, maxLength: 80)],
                        validator: (v) => (v != null && v.trim().isNotEmpty && v.trim().length < 3)
                            ? 'Mínimo 3 letras'
                            : null,
                      ),
                    _dlgField(
                      pat,
                      'Apellido paterno (mín. 3) *',
                      caps: TextCapitalization.words,
                      inputFormatters: [SingleSpaceTextFormatter(lettersOnly: true, maxLength: 50)],
                      validator: (v) => (v == null || v.trim().length < 3) ? 'Mínimo 3 letras' : null,
                    ),
                    _dlgField(
                      mat,
                      'Apellido materno (mín. 3) *',
                      caps: TextCapitalization.words,
                      inputFormatters: [SingleSpaceTextFormatter(lettersOnly: true, maxLength: 50)],
                      validator: (v) => (v == null || v.trim().length < 3) ? 'Mínimo 3 letras' : null,
                    ),
                    _dlgSection(ctx, '2. Identificación Fiscal (CURP y RFC)'),
                    if (!isEdit) ...[
                      _dlgField(
                        fecha,
                        'Fecha nacimiento (AAAA-MM-DD) *',
                        keyboard: TextInputType.datetime,
                        inputFormatters: [
                          NoWhitespaceFormatter(
                            maxLength: 10,
                            denyPattern: RegExp(r'[^0-9-]'),
                          ),
                        ],
                        validator: (v) => (v == null ||
                                !RegExp(r'^\d{4}-\d{2}-\d{2}$').hasMatch(v.trim()) ||
                                !AppFormatters.esMayorDeEdad(v.trim()))
                            ? 'Formato AAAA-MM-DD (mayor de 18 años)'
                            : null,
                      ),
                      Align(
                        alignment: Alignment.centerRight,
                        child: TextButton.icon(
                          onPressed: () {
                            final allNames = [
                              nombre.text.trim(),
                              segNombre.text.trim(),
                              if (mostrarTercerNombre) terNombre.text.trim(),
                            ].where((e) => e.isNotEmpty).join(' ');
                            final c = AppFormatters.calcularCurpCompleta(
                              nombresCompletos: allNames,
                              apellidoPaterno: pat.text,
                              apellidoMaterno: mat.text,
                              fechaNacimiento: fecha.text,
                              sexo: sexo,
                              entidadNacimiento: entidadCurp,
                            );
                            final r = AppFormatters.calcularRfcCompleto(
                              nombresCompletos: allNames,
                              apellidoPaterno: pat.text,
                              apellidoMaterno: mat.text,
                              fechaNacimiento: fecha.text,
                            );
                            if (c.isNotEmpty) curp.text = c;
                            if (r.isNotEmpty) rfc.text = r;
                          },
                          icon: const Icon(Icons.auto_fix_high, size: 16),
                          label: const Text('Autocalcular CURP y RFC'),
                        ),
                      ),
                      _dlgField(
                        curp,
                        'CURP (18) *',
                        caps: TextCapitalization.characters,
                        inputFormatters: [
                          NoWhitespaceFormatter(
                            maxLength: 18,
                            uppercase: true,
                            denyPattern: RegExp(r'[^A-Z0-9]'),
                          ),
                        ],
                        validator: (v) =>
                            (v == null || !RegExp(r'^[A-Z0-9]{18}$').hasMatch(v.trim().toUpperCase()))
                                ? 'CURP de 18 caracteres alfanuméricos'
                                : null,
                      ),
                      _dlgField(
                        rfc,
                        'RFC (12-13) *',
                        caps: TextCapitalization.characters,
                        inputFormatters: [
                          NoWhitespaceFormatter(
                            maxLength: 13,
                            uppercase: true,
                            denyPattern: RegExp(r'[^A-Z0-9Ñ&]'),
                          ),
                        ],
                        validator: (v) =>
                            (v == null || !RegExp(r'^[A-Z0-9Ñ&]{12,13}$').hasMatch(v.trim().toUpperCase()))
                                ? 'RFC de 12 o 13 caracteres válidos'
                                : null,
                      ),
                    ],
                    DropdownButtonFormField<String>(
                      initialValue: sexo,
                      decoration: const InputDecoration(
                        labelText: 'Sexo',
                        border: OutlineInputBorder(),
                        isDense: true,
                      ),
                      items: const [
                        DropdownMenuItem(value: 'H', child: Text('Hombre (H)')),
                        DropdownMenuItem(value: 'M', child: Text('Mujer (M)')),
                      ],
                      onChanged: (v) => setModalState(() => sexo = v ?? 'H'),
                    ),
                    const SizedBox(height: 8),
                    DropdownButtonFormField<String>(
                      initialValue: nacionalidad,
                      isExpanded: true,
                      decoration: const InputDecoration(
                        labelText: 'Nacionalidad',
                        border: OutlineInputBorder(),
                        isDense: true,
                      ),
                      items: AppConstants.nacionalidades
                          .map((n) => DropdownMenuItem(value: n, child: Text(n)))
                          .toList(),
                      onChanged: (v) => setModalState(() => nacionalidad = v ?? 'Mexicano'),
                    ),
                    const SizedBox(height: 8),
                    DropdownButtonFormField<String>(
                      initialValue: estadoCivil,
                      isExpanded: true,
                      decoration: const InputDecoration(
                        labelText: 'Estado civil',
                        border: OutlineInputBorder(),
                        isDense: true,
                      ),
                      items: AppConstants.estadosCiviles
                          .map((e) => DropdownMenuItem(value: e, child: Text(e)))
                          .toList(),
                      onChanged: (v) => setModalState(() => estadoCivil = v ?? 'Soltero'),
                    ),
                    const SizedBox(height: 14),
                    _dlgSection(ctx, '3. Contacto e Información Laboral'),
                    Padding(
                      padding: const EdgeInsets.only(bottom: 14),
                      child: TextFormField(
                        key: correoFieldKey,
                        controller: correo,
                        autovalidateMode: AutovalidateMode.onUserInteraction,
                        keyboardType: TextInputType.emailAddress,
                        inputFormatters: [NoWhitespaceFormatter(maxLength: 100)],
                        decoration: InputDecoration(
                          labelText: 'Correo *',
                          border: const OutlineInputBorder(),
                          isDense: true,
                          helperText: correoChecking
                              ? 'Verificando en base de datos...'
                              : (correoDisponibleOk && correoDuplicadoMsg == null
                                  ? 'Correo disponible'
                                  : null),
                          helperStyle: TextStyle(
                            color: correoDisponibleOk ? Colors.green.shade700 : Theme.of(ctx).colorScheme.primary,
                            fontWeight: FontWeight.w500,
                          ),
                          suffixIcon: correoChecking
                              ? const Padding(
                                  padding: EdgeInsets.all(10),
                                  child: SizedBox(
                                    width: 14,
                                    height: 14,
                                    child: CircularProgressIndicator(strokeWidth: 2),
                                  ),
                                )
                              : (correoDuplicadoMsg != null
                                  ? Icon(Icons.error_outline, color: Theme.of(ctx).colorScheme.error)
                                  : (correoDisponibleOk
                                      ? Icon(Icons.check_circle_outline, color: Colors.green.shade700)
                                      : null)),
                        ),
                        onChanged: (raw) {
                          emailCheckTimer?.cancel();
                          final norm = raw.trim().toLowerCase();
                          if (!AppFormatters.isStrictEmail(norm) || (isEdit && norm == initialCorreoNorm)) {
                            setModalState(() {
                              correoChecking = false;
                              correoDuplicadoMsg = null;
                              correoDisponibleOk = false;
                              ultimoCorreoConsultado = '';
                            });
                            return;
                          }
                          if (norm == ultimoCorreoConsultado && !correoChecking) return;
                          setModalState(() {
                            correoChecking = true;
                            correoDuplicadoMsg = null;
                            correoDisponibleOk = false;
                          });
                          emailCheckTimer = Timer(const Duration(milliseconds: 400), () async {
                            final res = await widget.appState.api.verificarCorreoDisponible(norm);
                            if (!ctx.mounted || correo.text.trim().toLowerCase() != norm) return;
                            setModalState(() {
                              correoChecking = false;
                              ultimoCorreoConsultado = norm;
                              if (res.registrado) {
                                correoDuplicadoMsg = res.mensaje.isNotEmpty
                                    ? res.mensaje
                                    : 'Este correo electrónico ya está registrado en la base de datos.';
                                correoDisponibleOk = false;
                              } else {
                                correoDuplicadoMsg = null;
                                correoDisponibleOk = res.disponible;
                              }
                            });
                            correoFieldKey.currentState?.validate();
                          });
                        },
                        validator: (v) {
                          if (v == null || !AppFormatters.isStrictEmail(v)) {
                            return 'Correo con dominio inválido';
                          }
                          if (correoDuplicadoMsg != null) {
                            return correoDuplicadoMsg;
                          }
                          return null;
                        },
                      ),
                    ),
                    _dlgField(
                      tel,
                      'Teléfono móvil (10) *',
                      keyboard: TextInputType.phone,
                      inputFormatters: [
                        FilteringTextInputFormatter.digitsOnly,
                        LengthLimitingTextInputFormatter(10),
                      ],
                      validator: (v) =>
                          (v == null || !RegExp(r'^\d{10}$').hasMatch(v.trim()))
                              ? 'Debe tener 10 dígitos'
                              : null,
                    ),
                    DropdownButtonFormField<String>(
                      initialValue: profesionSel,
                      isExpanded: true,
                      decoration: const InputDecoration(
                        labelText: 'Profesión / Ocupación *',
                        border: OutlineInputBorder(),
                        isDense: true,
                      ),
                      items: AppConstants.profesiones
                          .map((p) => DropdownMenuItem(value: p, child: Text(p, overflow: TextOverflow.ellipsis)))
                          .toList(),
                      onChanged: (v) => setModalState(() {
                        profesionSel = v ?? AppConstants.profesiones.first;
                        ocup.text = profesionSel;
                      }),
                    ),
                    const SizedBox(height: 8),
                    _dlgField(
                      emp,
                      'Empresa (mín. 3) *',
                      inputFormatters: [SingleSpaceTextFormatter(maxLength: 80)],
                      validator: (v) => (v == null || v.trim().length < 3) ? 'Mínimo 3 caracteres' : null,
                    ),
                    DropdownButtonFormField<double>(
                      initialValue: rangoIngreso,
                      isExpanded: true,
                      decoration: const InputDecoration(
                        labelText: 'Rango de ingresos mensuales *',
                        border: OutlineInputBorder(),
                        isDense: true,
                      ),
                      items: AppConstants.rangosIngreso
                          .map((r) => DropdownMenuItem<double>(
                                value: (r['valor'] as num).toDouble(),
                                child: Text(r['etiqueta']?.toString() ?? ''),
                              ))
                          .toList(),
                      onChanged: (v) => setModalState(() => rangoIngreso = v ?? 15000.0),
                    ),
                    const SizedBox(height: 14),
                    if (!isEdit) ...[
                      _dlgSection(ctx, '4. Seguridad de la Cuenta'),
                      _dlgField(
                        pwd,
                        'Contraseña (mín 8) *',
                        obscure: true,
                        inputFormatters: [NoWhitespaceFormatter(maxLength: 72)],
                        validator: (v) => (v == null || !RegExp(r'^\S{8,72}$').hasMatch(v))
                            ? '8 a 72 caracteres sin espacios'
                            : null,
                      ),
                    ],
                    _dlgSection(ctx, isEdit ? '4. Domicilio' : '5. Domicilio'),
                    _dlgField(
                      calle,
                      'Calle (mín. 3) *',
                      inputFormatters: [SingleSpaceTextFormatter(maxLength: 100)],
                      validator: (v) => (v == null || v.trim().length < 3) ? 'Mínimo 3 caracteres' : null,
                    ),
                    _dlgField(
                      ext,
                      'Núm. exterior *',
                      inputFormatters: [SingleSpaceTextFormatter(maxLength: 20)],
                    ),
                    Padding(
                      padding: const EdgeInsets.only(bottom: 8),
                      child: TextFormField(
                        controller: cp,
                        autovalidateMode: AutovalidateMode.onUserInteraction,
                        keyboardType: TextInputType.number,
                        inputFormatters: [
                          FilteringTextInputFormatter.digitsOnly,
                          LengthLimitingTextInputFormatter(5),
                        ],
                        decoration: InputDecoration(
                          labelText: 'Código Postal (5) *',
                          border: const OutlineInputBorder(),
                          isDense: true,
                          helperText: adminCpStatus,
                          suffixIcon: adminCpLoading
                              ? const Padding(
                                  padding: EdgeInsets.all(10),
                                  child: SizedBox(
                                    width: 14,
                                    height: 14,
                                    child: CircularProgressIndicator(strokeWidth: 2),
                                  ),
                                )
                              : null,
                        ),
                        validator: (v) =>
                            (v == null || !RegExp(r'^\d{5}$').hasMatch(v.trim()))
                                ? '5 dígitos requeridos'
                                : null,
                        onChanged: (val) async {
                          final digits = val.trim();
                          if (digits.length != 5) {
                            setModalState(() => adminCpStatus = null);
                            return;
                          }
                          setModalState(() {
                            adminCpLoading = true;
                            adminCpStatus = 'Buscando CP $digits...';
                          });
                          try {
                            final res = await widget.appState.api.consultarCodigoPostal(digits);
                            if (!ctx.mounted || cp.text.trim() != digits) return;
                            setModalState(() {
                              adminCpLoading = false;
                              if (res.encontrado) {
                                if (res.estado.isNotEmpty) est.text = res.estado;
                                if (res.municipio.isNotEmpty) mun.text = res.municipio;
                                adminColonias = res.colonias;
                                if (res.colonias.isNotEmpty) {
                                  adminColoniaSel = res.colonias.first;
                                  col.text = res.colonias.first;
                                }
                                adminCpStatus = '${res.colonias.length} colonias cargadas';
                              } else {
                                adminColonias = [];
                                adminCpStatus = res.mensaje;
                              }
                            });
                          } catch (_) {
                            if (ctx.mounted) {
                              setModalState(() {
                                adminCpLoading = false;
                                adminCpStatus = 'Captura manual habilitada';
                              });
                            }
                          }
                        },
                      ),
                    ),
                    if (adminColonias.isNotEmpty) ...[
                      DropdownButtonFormField<String>(
                        key: ValueKey('adm-col-${cp.text}-${adminColonias.length}'),
                        initialValue: adminColonias.contains(adminColoniaSel)
                            ? adminColoniaSel
                            : adminColonias.first,
                        isExpanded: true,
                        decoration: const InputDecoration(
                          labelText: 'Colonia *',
                          border: OutlineInputBorder(),
                          isDense: true,
                        ),
                        items: [
                          ...adminColonias.map((c) => DropdownMenuItem(
                                value: c,
                                child: Text(c, overflow: TextOverflow.ellipsis),
                              )),
                          const DropdownMenuItem(
                            value: '__OTRA__',
                            child: Text('Otra colonia (manual)'),
                          ),
                        ],
                        onChanged: (v) => setModalState(() {
                          adminColoniaSel = v;
                          if (v != null && v != '__OTRA__') col.text = v;
                        }),
                      ),
                      const SizedBox(height: 8),
                    ],
                    if (adminColonias.isEmpty || adminColoniaSel == '__OTRA__')
                      _dlgField(
                        col,
                        'Colonia (mín. 3) *',
                        inputFormatters: [SingleSpaceTextFormatter(maxLength: 100)],
                        validator: (v) => (v == null || v.trim().length < 3) ? 'Mínimo 3 caracteres' : null,
                      ),
                    _dlgField(
                      mun,
                      'Municipio (mín. 3) *',
                      inputFormatters: [SingleSpaceTextFormatter(maxLength: 80)],
                      validator: (v) => (v == null || v.trim().length < 3) ? 'Mínimo 3 caracteres' : null,
                    ),
                    _dlgField(
                      est,
                      'Estado (mín. 3) *',
                      inputFormatters: [SingleSpaceTextFormatter(maxLength: 80)],
                      validator: (v) => (v == null || v.trim().length < 3) ? 'Mínimo 3 caracteres' : null,
                    ),
                    DropdownButtonFormField<String>(
                      initialValue: pais,
                      isExpanded: true,
                      decoration: const InputDecoration(
                        labelText: 'País',
                        border: OutlineInputBorder(),
                        isDense: true,
                      ),
                      items: AppConstants.paises
                          .map((p) => DropdownMenuItem(value: p, child: Text(p)))
                          .toList(),
                      onChanged: (v) => setModalState(() => pais = v ?? 'México'),
                    ),
                    if (dlgError != null) ...[
                      const SizedBox(height: 8),
                      Text(dlgError!, style: TextStyle(color: Theme.of(ctx).colorScheme.error)),
                    ],
                  ],
                ),
              ),
            ),
          ),
          actions: [
            TextButton(onPressed: () => Navigator.of(ctx).pop(false), child: const Text('Cerrar')),
            FilledButton(
              onPressed: () async {
                if (!(formKey.currentState?.validate() ?? false)) return;
                if (correoDuplicadoMsg != null) {
                  setModalState(() => dlgError = correoDuplicadoMsg);
                  return;
                }
                final correoNorm = correo.text.trim().toLowerCase();
                if ((!isEdit || correoNorm != initialCorreoNorm) &&
                    (!correoDisponibleOk || ultimoCorreoConsultado != correoNorm)) {
                  final check = await widget.appState.api.verificarCorreoDisponible(correoNorm);
                  if (!ctx.mounted) return;
                  if (check.registrado) {
                    final msg = check.mensaje.isNotEmpty
                        ? check.mensaje
                        : 'Este correo electrónico ya está registrado en la base de datos.';
                    setModalState(() {
                      correoDuplicadoMsg = msg;
                      correoDisponibleOk = false;
                      dlgError = msg;
                    });
                    correoFieldKey.currentState?.validate();
                    return;
                  }
                }
                try {
                  String cleanSpaces(String raw) =>
                      raw.trim().replaceAll(RegExp(r'\s+'), ' ');
                  final domicilioPayload = <String, dynamic>{
                    'calle': cleanSpaces(calle.text),
                    'numeroExterior': cleanSpaces(ext.text),
                    'colonia': cleanSpaces(col.text),
                    'municipio': cleanSpaces(mun.text),
                    'estado': cleanSpaces(est.text),
                    'codigoPostal': cp.text.trim(),
                    'pais': pais,
                  };
                  if (isEdit) {
                    await widget.appState.api.actualizarCliente({
                      'rfc': existing.rfc,
                      'nombre': cleanSpaces(nombre.text),
                      if (cleanSpaces(segNombre.text).isNotEmpty)
                        'segundoNombre': cleanSpaces(segNombre.text),
                      if (mostrarTercerNombre && cleanSpaces(terNombre.text).isNotEmpty)
                        'tercerNombre': cleanSpaces(terNombre.text),
                      'apellidoPaterno': cleanSpaces(pat.text),
                      'apellidoMaterno': cleanSpaces(mat.text),
                      'sexo': sexo,
                      'nacionalidad': nacionalidad,
                      'estadoCivil': estadoCivil,
                      'correo': correo.text.trim().toLowerCase(),
                      'telefonoMovil': tel.text.trim(),
                      if (existing.telefonoAlternativo != null)
                        'telefonoAlternativo': existing.telefonoAlternativo,
                      'ocupacion': profesionSel,
                      'empresa': cleanSpaces(emp.text),
                      'ingresoMensual': rangoIngreso,
                      'domicilio': domicilioPayload,
                    });
                  } else {
                    await widget.appState.api.registrarClienteAdmin({
                      'rol': rol,
                      'nombre': cleanSpaces(nombre.text),
                      if (cleanSpaces(segNombre.text).isNotEmpty)
                        'segundoNombre': cleanSpaces(segNombre.text),
                      if (mostrarTercerNombre && cleanSpaces(terNombre.text).isNotEmpty)
                        'tercerNombre': cleanSpaces(terNombre.text),
                      'apellidoPaterno': cleanSpaces(pat.text),
                      'apellidoMaterno': cleanSpaces(mat.text),
                      'fechaNacimiento': fecha.text.trim(),
                      'curp': curp.text.trim().toUpperCase(),
                      'rfc': rfc.text.trim().toUpperCase(),
                      'sexo': sexo,
                      'nacionalidad': nacionalidad,
                      'estadoCivil': estadoCivil,
                      'correo': correo.text.trim().toLowerCase(),
                      'telefonoMovil': tel.text.trim(),
                      'ocupacion': profesionSel,
                      'empresa': cleanSpaces(emp.text),
                      'ingresoMensual': rangoIngreso,
                      'password': pwd.text.trim(),
                      'domicilio': domicilioPayload,
                    });
                  }
                  if (ctx.mounted) Navigator.of(ctx).pop(true);
                } catch (e) {
                  setModalState(() => dlgError = e.toString());
                }
              },
              child: Text(isEdit ? 'Guardar Cambios' : 'Crear Usuario'),
            ),
          ],
        ),
      ),
    );

    emailCheckTimer?.cancel();
    for (final c in [
      nombre, segNombre, terNombre, pat, mat, fecha, curp, rfc, correo, tel, ocup, emp, pwd, calle, ext, col, mun,
      est, cp,
    ]) {
      c.dispose();
    }

    if (saved == true && mounted) {
      setState(() => _notice = isEdit ? 'Cliente actualizado correctamente.' : 'Cliente creado exitosamente.');
      await _buscar();
    }
  }

  Widget _dlgSection(BuildContext ctx, String title) {
    final cs = Theme.of(ctx).colorScheme;
    return Padding(
      padding: const EdgeInsets.only(top: 6, bottom: 10),
      child: Row(
        children: [
          Container(
            width: 4,
            height: 16,
            decoration: BoxDecoration(
              color: cs.primary,
              borderRadius: BorderRadius.circular(2),
            ),
          ),
          const SizedBox(width: 8),
          Text(
            title,
            style: Theme.of(ctx).textTheme.labelLarge?.copyWith(
                  color: cs.primary,
                  fontWeight: FontWeight.w700,
                ),
          ),
        ],
      ),
    );
  }

  Widget _dlgField(
    TextEditingController c,
    String label, {
    bool obscure = false,
    TextInputType? keyboard,
    TextCapitalization caps = TextCapitalization.none,
    List<TextInputFormatter>? inputFormatters,
    String? Function(String?)? validator,
  }) {
    return Padding(
      padding: const EdgeInsets.only(bottom: 14),
      child: TextFormField(
        controller: c,
        autovalidateMode: AutovalidateMode.onUserInteraction,
        obscureText: obscure,
        keyboardType: keyboard,
        textCapitalization: caps,
        inputFormatters: inputFormatters,
        decoration: InputDecoration(
          labelText: label,
          border: const OutlineInputBorder(),
          isDense: true,
        ),
        validator: validator ?? (v) => (v == null || v.trim().isEmpty) ? 'Requerido' : null,
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final tt = Theme.of(context).textTheme;
    final cs = Theme.of(context).colorScheme;

    return Column(
      children: [
        Padding(
          padding: const EdgeInsets.fromLTRB(16, 16, 16, 8),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Row(
                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                children: [
                  Expanded(
                    child: Text(
                      'Gestión de Clientes',
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: tt.titleLarge?.copyWith(fontWeight: FontWeight.bold),
                    ),
                  ),
                  if (widget.appState.isAdmin)
                    FilledButton.icon(
                      onPressed: () => _abrirFormularioCliente(),
                      icon: const Icon(Icons.person_add_alt_1_rounded),
                      label: const Text('Nuevo'),
                    ),
                ],
              ),
              const SizedBox(height: 10),
              Row(
                children: [
                  Expanded(
                    child: TextField(
                      controller: _searchCtrl,
                      inputFormatters: [SingleSpaceTextFormatter(maxLength: 80)],
                      decoration: const InputDecoration(
                        hintText: 'Filtrar por nombre...',
                        prefixIcon: Icon(Icons.search_rounded),
                        border: OutlineInputBorder(),
                        isDense: true,
                      ),
                      onSubmitted: (_) => _buscar(),
                    ),
                  ),
                  const SizedBox(width: 6),
                  IconButton.outlined(
                    tooltip: 'Más filtros (RFC, CURP, Correo)',
                    onPressed: () => setState(() => _showFilters = !_showFilters),
                    icon: Icon(_showFilters ? Icons.filter_alt_off_rounded : Icons.tune_rounded),
                  ),
                  const SizedBox(width: 4),
                  IconButton.filledTonal(
                    onPressed: _loading ? null : _buscar,
                    icon: const Icon(Icons.refresh_rounded),
                  ),
                ],
              ),
              if (_showFilters) ...[
                const SizedBox(height: 8),
                Row(
                  children: [
                    Expanded(
                      child: TextField(
                        controller: _rfcCtrl,
                        textCapitalization: TextCapitalization.characters,
                        inputFormatters: [
                          NoWhitespaceFormatter(
                            maxLength: 13,
                            uppercase: true,
                            denyPattern: RegExp(r'[^A-Z0-9Ñ&]'),
                          ),
                        ],
                        decoration: const InputDecoration(
                          labelText: 'RFC',
                          border: OutlineInputBorder(),
                          isDense: true,
                        ),
                        onSubmitted: (_) => _buscar(),
                      ),
                    ),
                    const SizedBox(width: 8),
                    Expanded(
                      child: TextField(
                        controller: _curpCtrl,
                        textCapitalization: TextCapitalization.characters,
                        inputFormatters: [
                          NoWhitespaceFormatter(
                            maxLength: 18,
                            uppercase: true,
                            denyPattern: RegExp(r'[^A-Z0-9]'),
                          ),
                        ],
                        decoration: const InputDecoration(
                          labelText: 'CURP',
                          border: OutlineInputBorder(),
                          isDense: true,
                        ),
                        onSubmitted: (_) => _buscar(),
                      ),
                    ),
                  ],
                ),
                const SizedBox(height: 8),
                Row(
                  children: [
                    Expanded(
                      child: TextField(
                        controller: _correoFilterCtrl,
                        inputFormatters: [NoWhitespaceFormatter(maxLength: 100)],
                        decoration: const InputDecoration(
                          labelText: 'Correo',
                          border: OutlineInputBorder(),
                          isDense: true,
                        ),
                        onSubmitted: (_) => _buscar(),
                      ),
                    ),
                    const SizedBox(width: 8),
                    TextButton(
                      onPressed: () {
                        _searchCtrl.clear();
                        _rfcCtrl.clear();
                        _curpCtrl.clear();
                        _correoFilterCtrl.clear();
                        _buscar();
                      },
                      child: const Text('Limpiar'),
                    ),
                  ],
                ),
              ],
            ],
          ),
        ),
        if (_error != null)
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: 16),
            child: Card(
              color: cs.errorContainer,
              child: Padding(
                padding: const EdgeInsets.all(10),
                child: Text(_error!, style: TextStyle(color: cs.onErrorContainer)),
              ),
            ),
          ),
        if (_notice != null)
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: 16),
            child: Card(
              color: const Color(0xFFD1FAE5),
              child: Padding(
                padding: const EdgeInsets.all(10),
                child: Text(_notice!, style: const TextStyle(color: Color(0xFF065F46))),
              ),
            ),
          ),
        Expanded(
          child: _loading
              ? const Center(child: CircularProgressIndicator())
              : _clientes.isEmpty
                  ? const Center(child: Text('No hay clientes que coincidan con el filtro.'))
                  : ListView.builder(
                      padding: const EdgeInsets.fromLTRB(16, 4, 16, 20),
                      itemCount: _clientes.length,
                      itemBuilder: (ctx, idx) {
                        final c = _clientes[idx];
                        return Card(
                          margin: const EdgeInsets.only(bottom: 10),
                          child: Padding(
                            padding: const EdgeInsets.all(12),
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                Row(
                                  children: [
                                    CircleAvatar(
                                      backgroundColor:
                                          c.activo ? cs.primaryContainer : cs.errorContainer,
                                      child: Icon(
                                        c.activo ? Icons.person_rounded : Icons.person_off_rounded,
                                        color: c.activo
                                            ? cs.onPrimaryContainer
                                            : cs.onErrorContainer,
                                      ),
                                    ),
                                    const SizedBox(width: 12),
                                    Expanded(
                                      child: Column(
                                        crossAxisAlignment: CrossAxisAlignment.start,
                                        children: [
                                          Text(
                                            c.nombreCompleto,
                                            style: const TextStyle(fontWeight: FontWeight.bold),
                                          ),
                                          Text(
                                            'RFC: ${c.rfc} • ${c.correo}',
                                            style: tt.bodySmall,
                                          ),
                                          if (c.numeroCuenta != null)
                                            Text(
                                              'Cuenta: ${AppFormatters.formatAccountNumber(c.numeroCuenta)}',
                                              style: tt.bodySmall?.copyWith(fontFamily: 'monospace'),
                                            ),
                                        ],
                                      ),
                                    ),
                                    Chip(
                                      label: Text(c.activo ? 'Activo' : 'Inactivo'),
                                      visualDensity: VisualDensity.compact,
                                    ),
                                  ],
                                ),
                                if (widget.appState.isAdmin) ...[
                                  const SizedBox(height: 8),
                                  Wrap(
                                    spacing: 8,
                                    children: [
                                      OutlinedButton.icon(
                                        onPressed: () => _abrirFormularioCliente(existing: c),
                                        icon: const Icon(Icons.edit_outlined, size: 16),
                                        label: const Text('Editar'),
                                      ),
                                      TextButton(
                                        onPressed: () => _toggleActivo(c),
                                        child: Text(c.activo ? 'Dar de baja' : 'Reactivar'),
                                      ),
                                    ],
                                  ),
                                ],
                              ],
                            ),
                          ),
                        );
                      },
                    ),
        ),
      ],
    );
  }
}
