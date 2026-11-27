import 'package:flutter/material.dart';
import '../core/formatters.dart';
import '../models/api_models.dart';
import '../state/app_state.dart';
import '../widgets/common_widgets.dart';

class CatalogScreen extends StatefulWidget {
  final AppState appState;
  final void Function(CatalogoServicioItem servicio) onSelectServicio;

  const CatalogScreen({
    super.key,
    required this.appState,
    required this.onSelectServicio,
  });

  @override
  State<CatalogScreen> createState() => _CatalogScreenState();
}

class _CatalogScreenState extends State<CatalogScreen> {
  static const _modulos = [
    ('TODOS', 'Todos'),
    ('RECARGA', 'Recargas'),
    ('PAQUETE', 'Paquetes'),
    ('RECAUDO', 'Recaudos'),
    ('PIN', 'Pines'),
  ];

  List<CatalogoServicioItem> _servicios = [];
  String _fuente = 'GESTOPAGO_MX';
  String? _saldoComercio;
  bool _falloOficial = false;
  String? _codigoProveedor;
  String? _mensajeProveedor;
  String? _respuestaRealProveedor;
  late bool _lastRespaldoSetting;
  String _moduloSeleccionado = 'TODOS';
  String _busqueda = '';
  bool _loading = true;
  String? _error;

  @override
  void initState() {
    super.initState();
    _lastRespaldoSetting = widget.appState.usarRespaldoSimulado;
    widget.appState.addListener(_onAppStateChanged);
    _cargar(forzar: false);
  }

  @override
  void dispose() {
    widget.appState.removeListener(_onAppStateChanged);
    super.dispose();
  }

  void _onAppStateChanged() {
    if (!mounted) return;
    final current = widget.appState.usarRespaldoSimulado;
    if (current != _lastRespaldoSetting) {
      _lastRespaldoSetting = current;
      _cargar(forzar: !current);
    }
  }

  Future<void> _cargar({bool forzar = false}) async {
    final usarRespaldo = widget.appState.usarRespaldoSimulado;
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final res = await widget.appState.api.buscarCatalogo(
        forzarRecarga: forzar,
        usarRespaldoSimulado: usarRespaldo,
      );
      if (!mounted) return;
      setState(() {
        _servicios = res.servicios;
        _fuente = res.fuenteDatos;
        _saldoComercio = res.saldoComercio;
        _falloOficial = res.falloProveedorOficial;
        _codigoProveedor = res.codigoRespuestaProveedor;
        _mensajeProveedor = res.mensajeProveedor;
        _respuestaRealProveedor = res.respuestaRealProveedor;
      });
    } catch (e) {
      if (!mounted) return;
      setState(() => _error = e.toString());
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  List<CatalogoServicioItem> get _filtrados {
    final q = _busqueda.trim().toLowerCase();
    return _servicios.where((s) {
      if (_moduloSeleccionado != 'TODOS') {
        final esRec = _moduloSeleccionado == 'RECAUDO' &&
            (s.tipoOperacion == 'RECAUDO' || s.tipoOperacion == 'RECAUDO_V2');
        if (!esRec && s.tipoOperacion != _moduloSeleccionado) return false;
      }
      if (q.isEmpty) return true;
      return s.nombreServicio.toLowerCase().contains(q) ||
          s.nombreProducto.toLowerCase().contains(q) ||
          s.categoria.toLowerCase().contains(q) ||
          (s.descripcion ?? '').toLowerCase().contains(q) ||
          (s.codigoProducto ?? '').contains(q) ||
          (s.idConvenio ?? '').contains(q);
    }).toList();
  }

  @override
  Widget build(BuildContext context) {
    final filtrados = _filtrados;
    final cs = Theme.of(context).colorScheme;

    return Column(
      children: [
        Padding(
          padding: const EdgeInsets.fromLTRB(16, 12, 16, 8),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Row(
                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                children: [
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          'Catálogo GestoPago México',
                          style: Theme.of(context)
                              .textTheme
                              .titleMedium
                              ?.copyWith(fontWeight: FontWeight.bold),
                        ),
                        Text(
                          '${filtrados.length} servicios · $_fuente${_saldoComercio != null ? ' · Comercio ${AppFormatters.formatCurrency(double.tryParse(_saldoComercio!))}' : ''}',
                          style: Theme.of(context).textTheme.bodySmall,
                        ),
                      ],
                    ),
                  ),
                  IconButton.filledTonal(
                    onPressed: _loading ? null : () => _cargar(forzar: true),
                    icon: const Icon(Icons.sync_rounded),
                    tooltip: 'Actualizar desde PuntoRed',
                  ),
                ],
              ),
              const SizedBox(height: 10),
              TextField(
                decoration: const InputDecoration(
                  hintText: 'Buscar servicio, operador, convenio o código...',
                  prefixIcon: Icon(Icons.search_rounded),
                  isDense: true,
                  border: OutlineInputBorder(),
                ),
                onChanged: (v) => setState(() => _busqueda = v),
              ),
              const SizedBox(height: 10),
              SingleChildScrollView(
                scrollDirection: Axis.horizontal,
                child: Row(
                  children: _modulos.map((m) {
                    final selected = _moduloSeleccionado == m.$1;
                    return Padding(
                      padding: const EdgeInsets.only(right: 8),
                      child: FilterChip(
                        label: Text(m.$2),
                        selected: selected,
                        onSelected: (_) =>
                            setState(() => _moduloSeleccionado = m.$1),
                      ),
                    );
                  }).toList(),
                ),
              ),
            ],
          ),
        ),
        if (_error != null)
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: 16),
            child: Card(
              color: cs.errorContainer,
              child: Padding(
                padding: const EdgeInsets.all(12),
                child: Text(_error!, style: TextStyle(color: cs.onErrorContainer)),
              ),
            ),
          ),
        Expanded(
          child: _loading
              ? const Center(child: CircularProgressIndicator())
              : !widget.appState.usarRespaldoSimulado && _falloOficial
                  ? ListView(
                      padding: const EdgeInsets.all(16),
                      children: [
                        Card(
                          color: cs.errorContainer.withValues(alpha: 0.45),
                          shape: RoundedRectangleBorder(
                            borderRadius: BorderRadius.circular(14),
                            side: BorderSide(color: cs.error),
                          ),
                          child: Padding(
                            padding: const EdgeInsets.all(16),
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.stretch,
                              children: [
                                Text(
                                  'RESPUESTA REAL DE GESTOPAGO (SIN FALLBACK)',
                                  style: TextStyle(
                                    color: cs.error,
                                    fontSize: 11,
                                    fontWeight: FontWeight.w800,
                                  ),
                                ),
                                const SizedBox(height: 6),
                                Text(
                                  'Código ${_codigoProveedor ?? 'ERR'}: ${_mensajeProveedor ?? 'Sin respuesta oficial'}',
                                  style: Theme.of(context)
                                      .textTheme
                                      .titleMedium
                                      ?.copyWith(fontWeight: FontWeight.bold),
                                ),
                                const SizedBox(height: 6),
                                Text(
                                  'Con el switch en Solo API Real, la app muestra directamente lo que responde gestopago.portalventas.net sin sustituirlo con catálogo simulado.',
                                  style: Theme.of(context).textTheme.bodySmall,
                                ),
                                if (_respuestaRealProveedor != null &&
                                    _respuestaRealProveedor!.isNotEmpty) ...[
                                  const SizedBox(height: 12),
                                  Container(
                                    padding: const EdgeInsets.all(10),
                                    decoration: BoxDecoration(
                                      color: const Color(0xFF0F172A),
                                      borderRadius: BorderRadius.circular(10),
                                    ),
                                    child: SelectableText(
                                      _respuestaRealProveedor!,
                                      style: const TextStyle(
                                        color: Color(0xFFE2E8F0),
                                        fontFamily: 'monospace',
                                        fontSize: 11,
                                      ),
                                    ),
                                  ),
                                ],
                                const SizedBox(height: 12),
                                FilledButton.icon(
                                  onPressed: () =>
                                      widget.appState.setUsarRespaldoSimulado(true),
                                  icon: const Icon(Icons.toggle_on_rounded),
                                  label: const Text('Activar Respaldo Simulado'),
                                ),
                              ],
                            ),
                          ),
                        ),
                      ],
                    )
                  : filtrados.isEmpty
                  ? const Center(
                      child: Text('No se encontraron servicios con este filtro.'),
                    )
                  : RefreshIndicator(
                      onRefresh: () => _cargar(forzar: true),
                      child: ListView.builder(
                        padding: const EdgeInsets.fromLTRB(16, 4, 16, 24),
                        itemCount: filtrados.length > 150 ? 150 : filtrados.length,
                        itemBuilder: (ctx, idx) {
                          final item = filtrados[idx];
                          return Card(
                            margin: const EdgeInsets.only(bottom: 10),
                            child: Padding(
                              padding: const EdgeInsets.all(12),
                              child: Row(
                                crossAxisAlignment: CrossAxisAlignment.start,
                                children: [
                                  ServiceLogoWidget(
                                    logoUrl: item.logoUrl,
                                    name: item.nombreServicio,
                                    tipoOperacion: item.tipoOperacion,
                                    size: 50,
                                  ),
                                  const SizedBox(width: 12),
                                  Expanded(
                                    child: Column(
                                      crossAxisAlignment: CrossAxisAlignment.start,
                                      children: [
                                        Row(
                                          children: [
                                            Expanded(
                                              child: Text(
                                                item.nombreProducto,
                                                style: const TextStyle(
                                                  fontWeight: FontWeight.bold,
                                                  fontSize: 15,
                                                ),
                                              ),
                                            ),
                                            if (item.precioSugerido != null &&
                                                item.precioSugerido! > 0)
                                              Text(
                                                AppFormatters.formatCurrency(
                                                    item.precioSugerido),
                                                style: TextStyle(
                                                  color: cs.primary,
                                                  fontWeight: FontWeight.bold,
                                                ),
                                              ),
                                          ],
                                        ),
                                        const SizedBox(height: 2),
                                        Text(
                                          '${item.nombreServicio} · ${item.categoria}',
                                          style: Theme.of(context).textTheme.bodySmall,
                                        ),
                                        if (item.descripcion != null &&
                                            item.descripcion!.isNotEmpty) ...[
                                          const SizedBox(height: 4),
                                          Text(
                                            item.descripcion!,
                                            maxLines: 2,
                                            overflow: TextOverflow.ellipsis,
                                            style: Theme.of(context).textTheme.bodySmall,
                                          ),
                                        ],
                                        const SizedBox(height: 8),
                                        Wrap(
                                          spacing: 8,
                                          runSpacing: 8,
                                          crossAxisAlignment:
                                              WrapCrossAlignment.center,
                                          alignment:
                                              WrapAlignment.spaceBetween,
                                          children: [
                                            Wrap(
                                              spacing: 6,
                                              runSpacing: 4,
                                              crossAxisAlignment:
                                                  WrapCrossAlignment.center,
                                              children: [
                                                Chip(
                                                  visualDensity:
                                                      VisualDensity.compact,
                                                  label: Text(
                                                    item.tipoOperacion,
                                                    style: const TextStyle(
                                                      fontSize: 11,
                                                    ),
                                                  ),
                                                ),
                                                if (item.codigoProducto != null)
                                                  Text(
                                                    'Cód: ${item.codigoProducto}',
                                                    style: Theme.of(context)
                                                        .textTheme
                                                        .labelSmall,
                                                  ),
                                              ],
                                            ),
                                            FilledButton.tonalIcon(
                                              onPressed: () =>
                                                  widget.onSelectServicio(item),
                                              icon: const Icon(
                                                Icons.verified_user_outlined,
                                                size: 16,
                                              ),
                                              label: const Text('Pagar'),
                                            ),
                                          ],
                                        ),
                                      ],
                                    ),
                                  ),
                                ],
                              ),
                            ),
                          );
                        },
                      ),
                    ),
        ),
      ],
    );
  }
}
