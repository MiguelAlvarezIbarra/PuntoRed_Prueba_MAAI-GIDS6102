import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { AlertBanner, type AlertBannerState } from '../components/AlertBanner';
import { ServiceLogo } from '../components/ServiceLogo';
import { useAuth } from '../context/AuthContext';
import { api, ApiClientError } from '../services/apiClient';
import type { CatalogoCategoriaItem, CatalogoServicioItem } from '../types/api';
import { formatCurrency } from '../utils/formatters';

interface ProductosPageProps {
  onSelectServicioParaPago: (servicio: CatalogoServicioItem) => void;
}

const MODULOS = [
  { id: 'TODOS', label: 'Todos', icon: 'bi-grid-3x3-gap' },
  { id: 'RECARGA', label: 'Recargas', icon: 'bi-phone' },
  { id: 'PAQUETE', label: 'Paquetes', icon: 'bi-wifi' },
  { id: 'RECAUDO', label: 'Servicios / Recaudos', icon: 'bi-receipt-cutoff' },
  { id: 'PIN', label: 'Pines Digitales', icon: 'bi-controller' },
] as const;

export const ProductosPage: React.FC<ProductosPageProps> = ({ onSelectServicioParaPago }) => {
  const { usarRespaldoSimulado, setUsarRespaldoSimulado } = useAuth();
  const [servicios, setServicios] = useState<CatalogoServicioItem[]>([]);
  const [categorias, setCategorias] = useState<CatalogoCategoriaItem[]>([]);
  const [fuenteDatos, setFuenteDatos] = useState<string>('GESTOPAGO_MX');
  const [saldoComercio, setSaldoComercio] = useState<string | null>(null);
  const [falloProveedorOficial, setFalloProveedorOficial] = useState(false);
  const [codigoProveedor, setCodigoProveedor] = useState<string | null>(null);
  const [mensajeProveedor, setMensajeProveedor] = useState<string | null>(null);
  const [respuestaRealProveedor, setRespuestaRealProveedor] = useState<string | null>(null);

  const [tipoOperacion, setTipoOperacion] = useState<string>('TODOS');
  const [categoriaSeleccionada, setCategoriaSeleccionada] = useState<string>('TODAS');
  const [busqueda, setBusqueda] = useState('');
  const [loading, setLoading] = useState(true);
  const [syncing, setSyncing] = useState(false);
  const [alert, setAlert] = useState<AlertBannerState | null>(null);

  const cargarCatalogo = useCallback(
    async (forzarRecarga = false, respaldoActivo = usarRespaldoSimulado) => {
      if (forzarRecarga) {
        setSyncing(true);
      } else {
        setLoading(true);
      }
      setAlert(null);
      try {
        const res = await api.buscarCatalogoPuntored({
          forzarRecarga,
          usarRespaldoSimulado: respaldoActivo,
        });
        setServicios(res.servicios || []);
        setCategorias(res.categorias || []);
        setFuenteDatos(res.fuenteDatos || 'GESTOPAGO_MX');
        setSaldoComercio(res.saldoComercio || null);
        setFalloProveedorOficial(Boolean(res.falloProveedorOficial));
        setCodigoProveedor(res.codigoRespuestaProveedor || null);
        setMensajeProveedor(res.mensajeProveedor || null);
        setRespuestaRealProveedor(res.respuestaRealProveedor || null);
        if (forzarRecarga || (!respaldoActivo && res.falloProveedorOficial)) {
          const esSimulado = (res.fuenteDatos || '').includes('SIMULADO');
          if (!respaldoActivo && res.falloProveedorOficial) {
            setAlert({
              type: 'danger',
              title: `Respuesta real GestoPago (Código ${res.codigoRespuestaProveedor || 'ERR'})`,
              message:
                res.mensajeProveedor ||
                res.mensaje ||
                'El servidor oficial de GestoPago rechazó la solicitud.',
            });
          } else {
            setAlert({
              type: esSimulado ? 'warning' : 'success',
              title: esSimulado
                ? 'Catálogo sincronizado con respaldo simulado (GestoPago MX)'
                : 'Catálogo actualizado desde GestoPago México',
              message: `Se obtuvieron ${res.servicios?.length ?? 0} productos y servicios activos en MXN.`,
            });
          }
        }
      } catch (err) {
        setAlert({
          type: 'danger',
          title: 'No se pudo cargar el catálogo dinámico de PuntoRed',
          codigo: err instanceof ApiClientError ? err.codigo : undefined,
          message: err instanceof Error ? err.message : 'Verifica la conexión con el backend.',
        });
      } finally {
        setLoading(false);
        setSyncing(false);
      }
    },
    [usarRespaldoSimulado],
  );

  useEffect(() => {
    void cargarCatalogo(false, usarRespaldoSimulado);
  }, [cargarCatalogo, usarRespaldoSimulado]);

  const categoriasDisponibles = useMemo(() => {
    const set = new Set<string>();
    servicios.forEach((s) => {
      if (tipoOperacion === 'TODOS'
        || (tipoOperacion === 'RECAUDO' && (s.tipoOperacion === 'RECAUDO' || s.tipoOperacion === 'RECAUDO_V2'))
        || s.tipoOperacion === tipoOperacion) {
        if (s.categoria) {
          set.add(s.categoria);
        }
      }
    });
    return ['TODAS', ...Array.from(set).sort((a, b) => a.localeCompare(b))];
  }, [servicios, tipoOperacion]);

  const serviciosFiltrados = useMemo(() => {
    const q = busqueda.trim().toLowerCase();
    return servicios.filter((s) => {
      if (tipoOperacion !== 'TODOS') {
        const esRecaudo = tipoOperacion === 'RECAUDO'
          && (s.tipoOperacion === 'RECAUDO' || s.tipoOperacion === 'RECAUDO_V2');
        if (!esRecaudo && s.tipoOperacion !== tipoOperacion) {
          return false;
        }
      }
      if (categoriaSeleccionada !== 'TODAS' && s.categoria !== categoriaSeleccionada) {
        return false;
      }
      if (!q) {
        return true;
      }
      return (
        s.nombreServicio.toLowerCase().includes(q)
        || s.nombreProducto.toLowerCase().includes(q)
        || (s.descripcion || '').toLowerCase().includes(q)
        || (s.categoria || '').toLowerCase().includes(q)
        || (s.proveedorNombre || '').toLowerCase().includes(q)
        || (s.codigoProducto || '').includes(q)
        || (s.idConvenio || '').includes(q)
      );
    });
  }, [servicios, tipoOperacion, categoriaSeleccionada, busqueda]);

  const conteosPorModulo = useMemo(() => {
    const counts: Record<string, number> = {
      TODOS: servicios.length,
      RECARGA: 0,
      PAQUETE: 0,
      RECAUDO: 0,
      PIN: 0,
    };
    servicios.forEach((s) => {
      if (s.tipoOperacion === 'RECAUDO' || s.tipoOperacion === 'RECAUDO_V2') {
        counts.RECAUDO += 1;
      } else if (counts[s.tipoOperacion] !== undefined) {
        counts[s.tipoOperacion] += 1;
      }
    });
    return counts;
  }, [servicios]);

  const badgeTipoOperacion = (tipo: string) => {
    switch (tipo) {
      case 'RECARGA':
        return { label: 'Recarga', cls: 'text-bg-primary' };
      case 'PAQUETE':
        return { label: 'Paquete', cls: 'text-bg-info' };
      case 'RECAUDO':
      case 'RECAUDO_V2':
        return { label: 'Recaudo / Factura', cls: 'text-bg-success' };
      case 'PIN':
        return { label: 'PIN Digital', cls: 'text-bg-warning' };
      default:
        return { label: tipo, cls: 'text-bg-secondary' };
    }
  };

  return (
    <div className="d-flex flex-column gap-4">
      <AlertBanner alert={alert} onDismiss={() => setAlert(null)} />

      {/* Header dinámico PuntoRed */}
      <div className="pr-card p-4">
        <div className="d-flex flex-wrap justify-content-between align-items-center gap-3 mb-3">
          <div>
            <h5 className="fw-bold mb-1">
              <i className="bi bi-grid-3x3-gap-fill text-primary me-2" />
              Catálogo de Servicios México (GestoPago)
            </h5>
            <p className="text-body-secondary small mb-0">
              {fuenteDatos.includes('SIMULADO')
                ? `Respaldo simulado automático en BD (${fuenteDatos})`
                : `Catálogo en BD / API oficial (${fuenteDatos})`}{' '}
              · <strong>{serviciosFiltrados.length}</strong> de {servicios.length} servicios visibles
              {saldoComercio ? (
                <span className="ms-2 badge text-bg-light border">
                  Saldo Comercio: {formatCurrency(saldoComercio)}
                </span>
              ) : null}
            </p>
          </div>
          <div className="d-flex align-items-center gap-3 flex-wrap">
            <div className="form-check form-switch m-0 px-3 py-2 rounded-3 border bg-body-tertiary">
              <input
                id="chkCatalogoRespaldoSwitch"
                type="checkbox"
                role="switch"
                className="form-check-input"
                checked={usarRespaldoSimulado}
                disabled={syncing || loading}
                onChange={(e) => setUsarRespaldoSimulado(e.target.checked)}
              />
              <label className="form-check-label small fw-semibold" htmlFor="chkCatalogoRespaldoSwitch">
                {usarRespaldoSimulado ? 'Respaldo IP activo (Fallback)' : 'Modo Normal (Solo API Real)'}
              </label>
            </div>
            <button
              type="button"
              className="btn btn-primary"
              disabled={syncing || loading}
              onClick={() => void cargarCatalogo(true, usarRespaldoSimulado)}
            >
              {syncing ? (
                <>
                  <span className="spinner-border spinner-border-sm me-2" />
                  Consultando GestoPago...
                </>
              ) : (
                <>
                  <i className="bi bi-arrow-repeat me-2" />
                  {usarRespaldoSimulado ? 'Actualizar Catálogo' : 'Consultar API Real'}
                </>
              )}
            </button>
          </div>
        </div>

        {/* Pestañas de módulos PuntoRed */}
        <div className="d-flex flex-wrap gap-2 mb-3">
          {MODULOS.map((m) => (
            <button
              key={m.id}
              type="button"
              className={`btn btn-sm ${
                tipoOperacion === m.id ? 'btn-primary' : 'btn-outline-secondary'
              }`}
              onClick={() => {
                setTipoOperacion(m.id);
                setCategoriaSeleccionada('TODAS');
              }}
            >
              <i className={`bi ${m.icon} me-1`} />
              {m.label}{' '}
              <span className="badge bg-white bg-opacity-25 ms-1">
                {conteosPorModulo[m.id] ?? 0}
              </span>
            </button>
          ))}
        </div>

        {/* Buscador y filtro por categoría */}
        <div className="row g-2 align-items-center">
          <div className="col-md-7">
            <div className="input-group">
              <span className="input-group-text">
                <i className="bi bi-search" />
              </span>
              <input
                type="text"
                className="form-control"
                placeholder="Buscar servicio, convenio, operador, descripción o código..."
                value={busqueda}
                onChange={(e) => setBusqueda(e.target.value)}
              />
              {busqueda && (
                <button
                  type="button"
                  className="btn btn-outline-secondary"
                  onClick={() => setBusqueda('')}
                >
                  Limpiar
                </button>
              )}
            </div>
          </div>

          <div className="col-md-5">
            <select
              className="form-select"
              value={categoriaSeleccionada}
              onChange={(e) => setCategoriaSeleccionada(e.target.value)}
            >
              {categoriasDisponibles.map((cat) => (
                <option key={cat} value={cat}>
                  {cat === 'TODAS' ? 'Todas las categorías disponibles' : cat}
                </option>
              ))}
            </select>
          </div>
        </div>

        {/* Destacados visuales de categorías con logo */}
        {categorias.some((c) => c.logoUrl) && (
          <div className="d-flex gap-2 overflow-auto pt-3 pb-1">
            {categorias
              .filter((c) => Boolean(c.logoUrl) && (tipoOperacion === 'TODOS' || c.tipoOperacion === tipoOperacion))
              .slice(0, 12)
              .map((cat) => (
                <button
                  key={`${cat.tipoOperacion}-${cat.idCategoria}-${cat.nombreCategoria}`}
                  type="button"
                  className="btn btn-sm btn-outline-secondary d-flex align-items-center gap-2 flex-shrink-0"
                  onClick={() => {
                    setTipoOperacion(cat.tipoOperacion);
                    setBusqueda(cat.nombreCategoria);
                  }}
                >
                  <ServiceLogo logoUrl={cat.logoUrl} name={cat.nombreCategoria} size={22} />
                  <span>{cat.nombreCategoria}</span>
                </button>
              ))}
          </div>
        )}
      </div>

      {/* Grid de productos y servicios o respuesta cruda oficial */}
      {loading ? (
        <div className="pr-card p-5 text-center">
          <div className="spinner-border text-primary mb-2" />
          <div className="text-body-secondary">
            Consultando proveedores, convenios y logotipos reales en GestoPago...
          </div>
        </div>
      ) : !usarRespaldoSimulado && falloProveedorOficial ? (
        <div className="pr-card p-4 border-danger border-2">
          <div className="d-flex justify-content-between align-items-start flex-wrap gap-2 mb-3">
            <div>
              <span className="badge text-bg-danger mb-2">RESPUESTA REAL DE GESTOPAGO (SIN FALLBACK)</span>
              <h5 className="fw-bold mb-1">
                Código {codigoProveedor || 'ERR'}: {mensajeProveedor || 'Sin respuesta oficial'}
              </h5>
              <p className="small text-body-secondary mb-0">
                El servidor oficial respondió directamente desde <code>gestopago.portalventas.net</code> sin
                sustituir el resultado con simulación. Activa el switch <strong>Respaldo IP</strong> para usar
                el catálogo y flujo simulado.
              </p>
            </div>
            <button
              type="button"
              className="btn btn-primary btn-sm"
              onClick={() => setUsarRespaldoSimulado(true)}
            >
              <i className="bi bi-toggle-on me-1" />
              Activar Respaldo Simulado
            </button>
          </div>
          {respuestaRealProveedor && (
            <div className="p-3 rounded-3 bg-dark text-light small font-monospace overflow-auto">
              <div className="text-info fw-semibold mb-1">XML / Respuesta recibida del proveedor:</div>
              <pre className="mb-0" style={{ whiteSpace: 'pre-wrap' }}>
                {respuestaRealProveedor}
              </pre>
            </div>
          )}
        </div>
      ) : serviciosFiltrados.length === 0 ? (
        <div className="pr-card p-5 text-center text-body-secondary">
          <i className="bi bi-inbox fs-1 d-block mb-2" />
          No hay productos ni convenios que coincidan con tu filtro.
        </div>
      ) : (
        <div className="row g-3">
          {serviciosFiltrados.slice(0, 120).map((s) => {
            const badge = badgeTipoOperacion(s.tipoOperacion);
            return (
              <div key={s.claveUnica} className="col-md-6 col-xl-4">
                <div className="pr-card p-3 h-100 d-flex flex-column justify-content-between">
                  <div>
                    <div className="d-flex align-items-start gap-3 mb-2">
                      <ServiceLogo
                        logoUrl={s.logoUrl}
                        name={s.nombreServicio}
                        tipoOperacion={s.tipoOperacion}
                        size={48}
                      />
                      <div className="flex-grow-1 min-w-0">
                        <div className="d-flex justify-content-between align-items-start gap-2">
                          <span className={`badge ${badge.cls}`}>{badge.label}</span>
                          {s.precioSugerido != null && s.precioSugerido > 0 && (
                            <span className="fw-bold text-primary">
                              {formatCurrency(s.precioSugerido)}
                            </span>
                          )}
                        </div>
                        <h6 className="fw-bold mt-1 mb-0 text-truncate" title={s.nombreProducto}>
                          {s.nombreProducto}
                        </h6>
                        <div className="small text-body-secondary text-truncate">
                          {s.nombreServicio} · {s.categoria}
                        </div>
                      </div>
                    </div>

                    {s.descripcion && (
                      <p className="small text-body-secondary mb-2">{s.descripcion}</p>
                    )}

                    <div className="d-flex flex-wrap gap-1 mb-3">
                      {s.codigoProducto && (
                        <span className="badge text-bg-light border">
                          Prod: {s.codigoProducto}
                        </span>
                      )}
                      {s.idConvenio && (
                        <span className="badge text-bg-light border">
                          Convenio: {s.idConvenio}
                        </span>
                      )}
                      {s.sku && (
                        <span className="badge text-bg-light border">SKU: {s.sku}</span>
                      )}
                      {s.nombreBanco && (
                        <span className="badge text-bg-light border">{s.nombreBanco}</span>
                      )}
                    </div>
                  </div>

                  <button
                    type="button"
                    className="btn btn-outline-primary btn-sm w-100 mt-auto"
                    onClick={() => onSelectServicioParaPago(s)}
                  >
                    <i className="bi bi-shield-check me-2" />
                    Validar Referencia y Pagar
                  </button>
                </div>
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
};
