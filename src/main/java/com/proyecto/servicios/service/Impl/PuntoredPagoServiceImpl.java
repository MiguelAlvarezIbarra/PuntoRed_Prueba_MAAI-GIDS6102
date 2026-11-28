package com.proyecto.servicios.service.Impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.proyecto.servicios.client.GestoPagoServiceClient;
import com.proyecto.servicios.client.PuntoredApiClient;
import com.proyecto.servicios.client.PuntoredHttpResult;
import com.proyecto.servicios.config.PuntoredProperties;
import com.proyecto.servicios.config.SeguridadGuard.InfoToken;
import com.proyecto.servicios.entity.Producto;
import com.proyecto.servicios.entity.gestopago.GestoPagoToken;
import com.proyecto.servicios.entity.sf.Cliente;
import com.proyecto.servicios.entity.sf.Cuenta;
import com.proyecto.servicios.entity.sf.TransaccionPago;
import com.proyecto.servicios.entity.sf.Usuario;
import com.proyecto.servicios.exception.MensajeError;
import com.proyecto.servicios.exception.ValidacionException;
import com.proyecto.servicios.model.puntored.CatalogoBusquedaRequest;
import com.proyecto.servicios.model.puntored.CatalogoServicioItem;
import com.proyecto.servicios.model.puntored.CatalogoServiciosResponse;
import com.proyecto.servicios.model.puntored.DetallePagoRequest;
import com.proyecto.servicios.model.puntored.DetallePagoResponse;
import com.proyecto.servicios.model.puntored.HistorialPagoItem;
import com.proyecto.servicios.model.puntored.HistorialPagosRequest;
import com.proyecto.servicios.model.puntored.HistorialPagosResponse;
import com.proyecto.servicios.model.puntored.OpcionMontoConvenio;
import com.proyecto.servicios.model.puntored.PagoPuntoredRequest;
import com.proyecto.servicios.model.puntored.PagoPuntoredResponse;
import com.proyecto.servicios.model.puntored.TicketData;
import com.proyecto.servicios.model.puntored.ValidacionReferenciaResponse;
import com.proyecto.servicios.model.puntored.ValidarReferenciaRequest;
import com.proyecto.servicios.repositorys.ProductoRepository;
import com.proyecto.servicios.repositorys.sf.CuentaRepository;
import com.proyecto.servicios.repositorys.sf.TransaccionPagoRepository;
import com.proyecto.servicios.repositorys.sf.UsuarioRepository;
import com.proyecto.servicios.service.Correo2faService;
import com.proyecto.servicios.service.GestoPagoMxCatalogoFallback;
import com.proyecto.servicios.service.GestoPagoTokenService;
import com.proyecto.servicios.service.PuntoredCatalogoService;
import com.proyecto.servicios.service.PuntoredPagoService;
import com.proyecto.servicios.service.PuntoredTokenService;
import com.proyecto.servicios.util.CryptoUtil;
import com.proyecto.servicios.util.GestoPagoCryptoUtil;
import com.proyecto.servicios.util.HashUtil;
import com.proyecto.servicios.util.InputSanitizer;
import com.proyecto.servicios.util.Roles;
import feign.FeignException;
import lombok.extern.slf4j.Slf4j;
import org.json.JSONObject;
import org.json.XML;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/**
 * Implementacion integral del flujo de pagos PuntoRed H2H V2:
 * 1) Validacion de referencia y reglas de monto con token firmado AES-GCM.
 * 2) Confirmacion explicita + verificacion 2FA + ejecucion contra API real.
 * 3) Diferenciacion explicita de estados EXITOSA, RECHAZADA, PENDIENTE y NO_CONFIRMADA.
 * 4) Historial filtrado por cliente autenticado y reverificacion de transacciones pendientes.
 */
@Service
@Slf4j
public class PuntoredPagoServiceImpl implements PuntoredPagoService {

    private static final String PROVEEDOR_PUNTORED = "PUNTORED";
    private static final String PROVEEDOR_SIMULADO = "PUNTORED_SIMULADO";
    private static final String PROVEEDOR_GESTOPAGO = "GESTOPAGO";
    private static final String PROVEEDOR_GESTOPAGO_SIMULADO = "GESTOPAGO_SIMULADO";
    private static final String MODO_GESTOPAGO_MX = "GESTOPAGO_MX";
    private static final String ESTADO_EXITOSA = "EXITOSA";
    private static final String ESTADO_RECHAZADA = "RECHAZADA";
    private static final String ESTADO_PENDIENTE = "PENDIENTE";
    private static final String ESTADO_NO_CONFIRMADA = "NO_CONFIRMADA";
    private static final String OP_RECARGA = "RECARGA";
    private static final String OP_PAQUETE = "PAQUETE";
    private static final String OP_RECAUDO = "RECAUDO";
    private static final String OP_RECAUDO_V2 = "RECAUDO_V2";
    private static final String OP_PIN = "PIN";
    private static final String CAMPO_DATA = "data";
    private static final String CAMPO_POS = "pointOfSale";
    private static final String CAMPO_TERMINAL = "terminal";
    private static final String CAMPO_TRACE = "trace";
    private static final String CAMPO_TX_PASSWORD = "transactionalPassword";
    private static final String CAMPO_AMOUNT = "amount";
    private static final String CAMPO_PRODUCT_CODE = "productCode";
    private static final String CAMPO_AGREEMENT_ID = "agreementId";

    private static final Pattern PATRON_CELULAR = Pattern.compile("^[0-9]{10}$");
    private static final Pattern PATRON_REFERENCIA_GENERAL = Pattern.compile("^[A-Za-z0-9._-]{4,50}$");
    private static final Pattern PATRON_REFERENCIA_SERVICIO_MX = Pattern.compile("^[0-9]{8,30}$");
    private static final Pattern PATRON_SOLO_CEROS = Pattern.compile("^[A-Za-z]{0,4}0+$");
    private static final DateTimeFormatter FORMATO_HORA = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final DateTimeFormatter FORMATO_HORA_LOCAL_GP = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final long EXPIRACION_TOKEN_VALIDACION_SEGUNDOS = 900L;

    private final PuntoredTokenService tokenService;
    private final PuntoredApiClient apiClient;
    private final PuntoredProperties properties;
    private final CuentaRepository cuentaRepository;
    private final UsuarioRepository usuarioRepository;
    private final TransaccionPagoRepository transaccionPagoRepository;
    private final CryptoUtil cryptoUtil;
    private final HashUtil hashUtil;
    private final ObjectMapper objectMapper;
    private final PuntoredCatalogoService catalogoService;
    private final GestoPagoServiceClient gestoPagoServiceClient;
    private final GestoPagoTokenService gestoPagoTokenService;
    private final GestoPagoCryptoUtil gestoPagoCryptoUtil;
    private final ProductoRepository productoRepository;
    private final String proveedorModo;
    private final boolean respaldoSimuladoGestoPago;
    private final int idDistribuidorGestoPago;

    @Autowired(required = false)
    private Correo2faService correo2faService;
    private com.proyecto.servicios.util.TotpUtil totpUtil = new com.proyecto.servicios.util.TotpUtil();
    private final SecureRandom random = new SecureRandom();
    private final AtomicInteger secuenciaTrace = new AtomicInteger(10);
    private final ConcurrentHashMap<String, Object> locksPorCuenta = new ConcurrentHashMap<>();

    public PuntoredPagoServiceImpl(
            PuntoredTokenService tokenService,
            PuntoredApiClient apiClient,
            PuntoredProperties properties,
            CuentaRepository cuentaRepository,
            UsuarioRepository usuarioRepository,
            TransaccionPagoRepository transaccionPagoRepository,
            CryptoUtil cryptoUtil,
            HashUtil hashUtil,
            ObjectMapper objectMapper) {
        this(
                tokenService, apiClient, properties, cuentaRepository, usuarioRepository,
                transaccionPagoRepository, cryptoUtil, hashUtil, objectMapper, null
        );
    }

    public PuntoredPagoServiceImpl(
            PuntoredTokenService tokenService,
            PuntoredApiClient apiClient,
            PuntoredProperties properties,
            CuentaRepository cuentaRepository,
            UsuarioRepository usuarioRepository,
            TransaccionPagoRepository transaccionPagoRepository,
            CryptoUtil cryptoUtil,
            HashUtil hashUtil,
            ObjectMapper objectMapper,
            PuntoredCatalogoService catalogoService) {
        this(
                tokenService, apiClient, properties, cuentaRepository, usuarioRepository,
                transaccionPagoRepository, cryptoUtil, hashUtil, objectMapper, catalogoService,
                null, null, null, null, "PUNTORED_CO", false, 83
        );
    }

    @Autowired
    public PuntoredPagoServiceImpl(
            PuntoredTokenService tokenService,
            PuntoredApiClient apiClient,
            PuntoredProperties properties,
            CuentaRepository cuentaRepository,
            UsuarioRepository usuarioRepository,
            TransaccionPagoRepository transaccionPagoRepository,
            CryptoUtil cryptoUtil,
            HashUtil hashUtil,
            ObjectMapper objectMapper,
            PuntoredCatalogoService catalogoService,
            ObjectProvider<GestoPagoServiceClient> gestoPagoServiceClientProvider,
            ObjectProvider<GestoPagoTokenService> gestoPagoTokenServiceProvider,
            ObjectProvider<GestoPagoCryptoUtil> gestoPagoCryptoUtilProvider,
            ObjectProvider<ProductoRepository> productoRepositoryProvider,
            @Value("${app.proveedor.modo:GESTOPAGO_MX}") String proveedorModo,
            @Value("${gestopago.simulacion.respaldo-automatico:true}") boolean respaldoSimuladoGestoPago,
            @Value("${gestopago.auth.id-distribuidor:83}") Integer idDistribuidorGestoPago) {
        this(
                tokenService, apiClient, properties, cuentaRepository, usuarioRepository,
                transaccionPagoRepository, cryptoUtil, hashUtil, objectMapper, catalogoService,
                gestoPagoServiceClientProvider != null ? gestoPagoServiceClientProvider.getIfAvailable() : null,
                gestoPagoTokenServiceProvider != null ? gestoPagoTokenServiceProvider.getIfAvailable() : null,
                gestoPagoCryptoUtilProvider != null ? gestoPagoCryptoUtilProvider.getIfAvailable() : null,
                productoRepositoryProvider != null ? productoRepositoryProvider.getIfAvailable() : null,
                proveedorModo, respaldoSimuladoGestoPago,
                idDistribuidorGestoPago != null ? idDistribuidorGestoPago : 83
        );
    }

    public PuntoredPagoServiceImpl(
            PuntoredTokenService tokenService,
            PuntoredApiClient apiClient,
            PuntoredProperties properties,
            CuentaRepository cuentaRepository,
            UsuarioRepository usuarioRepository,
            TransaccionPagoRepository transaccionPagoRepository,
            CryptoUtil cryptoUtil,
            HashUtil hashUtil,
            ObjectMapper objectMapper,
            PuntoredCatalogoService catalogoService,
            GestoPagoServiceClient gestoPagoServiceClient,
            GestoPagoTokenService gestoPagoTokenService,
            GestoPagoCryptoUtil gestoPagoCryptoUtil,
            ProductoRepository productoRepository,
            String proveedorModo,
            boolean respaldoSimuladoGestoPago,
            int idDistribuidorGestoPago) {
        this.tokenService = tokenService;
        this.apiClient = apiClient;
        this.properties = properties;
        this.cuentaRepository = cuentaRepository;
        this.usuarioRepository = usuarioRepository;
        this.transaccionPagoRepository = transaccionPagoRepository;
        this.cryptoUtil = cryptoUtil;
        this.hashUtil = hashUtil;
        this.objectMapper = objectMapper;
        this.catalogoService = catalogoService;
        this.gestoPagoServiceClient = gestoPagoServiceClient;
        this.gestoPagoTokenService = gestoPagoTokenService;
        this.gestoPagoCryptoUtil = gestoPagoCryptoUtil;
        this.productoRepository = productoRepository;
        this.proveedorModo = tieneTexto(proveedorModo) ? proveedorModo.trim().toUpperCase(Locale.ROOT) : "PUNTORED_CO";
        this.respaldoSimuladoGestoPago = respaldoSimuladoGestoPago;
        this.idDistribuidorGestoPago = idDistribuidorGestoPago;
    }

    @Override
    public ValidacionReferenciaResponse validarReferencia(ValidarReferenciaRequest request, InfoToken infoToken) {
        String tipoOp = normalizarOperacion(request.getTipoOperacion());
        String ref1 = request.getReferencia1().trim();
        String ref2 = request.getReferencia2() != null ? request.getReferencia2().trim() : "";
        String trace = generarTraceNumerico();

        if (MODO_GESTOPAGO_MX.equalsIgnoreCase(proveedorModo)) {
            return validarReferenciaGestoPagoMx(request, infoToken, tipoOp, ref1, ref2, trace);
        }

        if (OP_RECAUDO.equals(tipoOp)) {
            return validarRecaudoV1(request, infoToken, ref1, ref2, trace);
        }
        if (OP_RECAUDO_V2.equals(tipoOp)) {
            return validarRecaudoV2(request, infoToken, ref1, trace);
        }
        return validarReferenciaLineaOPin(request, infoToken, tipoOp, ref1, ref2, trace);
    }

    @Override
    @Transactional
    public PagoPuntoredResponse realizarPago(PagoPuntoredRequest request, InfoToken infoToken) {
        if (!Boolean.TRUE.equals(request.getConfirmacionExplicita())) {
            throw new ValidacionException(MensajeError.CONFIRMACION_PAGO_REQUERIDA);
        }

        String cuentaLockKey = request.getNumeroCuenta() != null ? request.getNumeroCuenta().trim() : "";
        Object accountLock = locksPorCuenta.computeIfAbsent(cuentaLockKey, k -> new Object());
        synchronized (accountLock) {
            String tipoOp = normalizarOperacion(request.getTipoOperacion());
            TokenValidacionPayload validacion = verificarTokenValidacion(request, infoToken, tipoOp);
            Cuenta cuenta = validarCuentaYPermisos(request.getNumeroCuenta(), infoToken, request.getMonto());

            String trace = tieneTexto(request.getTraceValidacion())
                    ? request.getTraceValidacion().trim()
                    : (tieneTexto(validacion.trace) ? validacion.trace : generarTraceNumerico());
            if (transaccionPagoRepository != null && tieneTexto(trace)) {
                Optional<TransaccionPago> previa = transaccionPagoRepository.findByTrace(trace);
                if (previa.isPresent() && ESTADO_EXITOSA.equalsIgnoreCase(previa.get().getEstado())) {
                    throw new ValidacionException(MensajeError.PUNTORED_REFERENCIA_NO_VALIDADA);
                }
            }

            validarAutorizacion2fa(request, cuenta.getCliente().getId());
            sanitizarCamposVisualesPago(request);

            PagoPuntoredResponse response;
            if (MODO_GESTOPAGO_MX.equalsIgnoreCase(proveedorModo)) {
                response = procesarPagoGestoPagoMx(request, cuenta, tipoOp, trace);
            } else if (Boolean.TRUE.equals(request.getSimularPago()) && !Boolean.FALSE.equals(request.getUsarRespaldoSimulado())) {
                if (!properties.isPermitirSimulacion()) {
                    throw new ValidacionException(MensajeError.DATOS_NO_VALIDOS,
                            "La simulación de pagos está deshabilitada en este entorno");
                }
                response = procesarPagoSimulado(request, cuenta, tipoOp, trace);
            } else {
                PuntoredHttpResult resultadoProveedor = ejecutarPagoEnProveedor(request, tipoOp, trace);
                response = procesarYPersistirResultadoPago(request, cuenta, tipoOp, trace, resultadoProveedor);
            }

            notificarComprobantePorCorreo(cuenta, response);
            return response;
        }
    }

    public void setCorreo2faService(Correo2faService correo2faService) {
        this.correo2faService = correo2faService;
    }

    private void notificarComprobantePorCorreo(Cuenta cuenta, PagoPuntoredResponse response) {
        if (response == null || cuenta == null || cuenta.getCliente() == null) {
            return;
        }
        String correoDestino = cuenta.getCliente().getCorreo();
        if (!tieneTexto(correoDestino)) {
            return;
        }
        response.setCorreoComprobante(enmascararCorreoComprobante(correoDestino));
        if (correo2faService == null) {
            response.setComprobanteEnviadoCorreo(false);
            return;
        }
        try {
            boolean enviado = correo2faService.enviarComprobantePago(
                    correoDestino,
                    cuenta.getCliente().getNombre(),
                    response
            );
            response.setComprobanteEnviadoCorreo(enviado);
        } catch (Exception ex) {
            log.warn("No se pudo enviar el comprobante por correo ({}); la respuesta del pago no se ve afectada.",
                    ex.getMessage());
            response.setComprobanteEnviadoCorreo(false);
        }
    }

    private String enmascararCorreoComprobante(String correo) {
        int at = correo.indexOf('@');
        if (at <= 1) {
            return correo;
        }
        return correo.charAt(0) + "***" + correo.substring(at);
    }

    private void sanitizarCamposVisualesPago(PagoPuntoredRequest request) {
        request.setLogoUrl(InputSanitizer.limpiarUrlImagen(request.getLogoUrl()));
        if (request.getNombreServicio() != null) {
            request.setNombreServicio(InputSanitizer.limpiarTextoSeguro(request.getNombreServicio(), 120));
        }
        if (request.getNombreProducto() != null) {
            request.setNombreProducto(InputSanitizer.limpiarTextoSeguro(request.getNombreProducto(), 150));
        }
        if (request.getCategoria() != null) {
            request.setCategoria(InputSanitizer.limpiarTextoSeguro(request.getCategoria(), 100));
        }
    }

    @Override
    public HistorialPagosResponse consultarHistorial(HistorialPagosRequest request, InfoToken infoToken) {
        boolean esAdmin = esAdmin(infoToken);
        List<TransaccionPago> transacciones = esAdmin
                ? transaccionPagoRepository.findAllByOrderByFechaRegistroDesc()
                : transaccionPagoRepository.findByCuenta_Cliente_IdOrderByFechaRegistroDesc(infoToken.getClienteId());

        String filtroCuenta = request != null && tieneTexto(request.getNumeroCuenta())
                ? request.getNumeroCuenta().trim() : null;
        String filtroEstado = request != null && tieneTexto(request.getEstado())
                ? request.getEstado().trim().toUpperCase(Locale.ROOT) : null;
        String filtroTipo = request != null && tieneTexto(request.getTipoOperacion())
                ? request.getTipoOperacion().trim().toUpperCase(Locale.ROOT) : null;
        int limite = request != null && request.getLimite() != null && request.getLimite() > 0
                ? Math.min(request.getLimite(), 200) : 100;

        List<HistorialPagoItem> items = transacciones.stream()
                .filter(tx -> filtroCuenta == null || filtroCuenta.equals(tx.getNumeroCuenta()))
                .filter(tx -> filtroEstado == null || filtroEstado.equalsIgnoreCase(tx.getEstado()))
                .filter(tx -> filtroTipo == null || filtroTipo.equalsIgnoreCase(tx.getTipoPago()))
                .limit(limite)
                .map(this::mapearHistorialItem)
                .toList();

        HistorialPagosResponse response = new HistorialPagosResponse();
        response.setCodigo(0);
        response.setMensaje("Historial de pagos consultado exitosamente");
        response.setTotal(items.size());
        response.setTransacciones(items);
        return response;
    }

    @Override
    public DetallePagoResponse consultarDetalleYReverificar(DetallePagoRequest request, InfoToken infoToken) {
        TransaccionPago tx = transaccionPagoRepository.findById(request.getIdTransaccion())
                .orElseThrow(() -> new ValidacionException(MensajeError.PUNTORED_TRANSACCION_NO_ENCONTRADA));

        Integer ownerId = tx.getCuenta() != null && tx.getCuenta().getCliente() != null
                ? tx.getCuenta().getCliente().getId() : null;
        if (!esAdmin(infoToken) && !infoToken.getClienteId().equals(ownerId)) {
            throw new ValidacionException(MensajeError.ACCESO_DENEGADO);
        }

        boolean actualizado = false;
        if (Boolean.TRUE.equals(request.getConsultarEstadoProveedor()) && PROVEEDOR_PUNTORED.equalsIgnoreCase(tx.getProveedor())) {
            actualizado = reverificarEstadoEnPuntored(tx);
        }

        DetallePagoResponse response = new DetallePagoResponse();
        response.setCodigo(0);
        response.setMensaje(actualizado
                ? "Detalle consultado y estado actualizado ante PuntoRed"
                : "Detalle de transaccion consultado exitosamente");
        response.setTransaccion(mapearHistorialItem(tx));
        response.setEstadoActualizado(actualizado);
        return response;
    }

    private ValidacionReferenciaResponse validarReferenciaLineaOPin(
            ValidarReferenciaRequest request,
            InfoToken infoToken,
            String tipoOp,
            String ref1,
            String ref2,
            String trace) {
        boolean esBetPlay = "87".equals(request.getCodigoProducto()) || "87".equals(request.getCodigoProveedor());
        boolean formatoValido = esBetPlay
                ? PATRON_REFERENCIA_GENERAL.matcher(ref1).matches()
                : PATRON_CELULAR.matcher(ref1).matches();

        if (!formatoValido) {
            return construirValidacionFallida(
                    tipoOp,
                    request.getIdConvenio(),
                    request.getCodigoProducto(),
                    ref1,
                    ref2,
                    "FORMAT_ERROR",
                    esBetPlay
                            ? "La referencia debe tener entre 4 y 50 caracteres alfanumericos sin espacios"
                            : "El numero de celular debe tener exactamente 10 digitos numericos",
                    trace
            );
        }

        final boolean esRecarga = OP_RECARGA.equals(tipoOp);
        BigDecimal sugerido = esRecarga
                ? (request.getMontoReferencia() != null && request.getMontoReferencia().compareTo(BigDecimal.ZERO) > 0
                        ? request.getMontoReferencia()
                        : null)
                : resolverPrecioFijoLineaOPin(
                        tipoOp, request.getCodigoProducto(), request.getCodigoProveedor(), request.getMontoReferencia());
        boolean editable = esRecarga || sugerido == null || sugerido.compareTo(BigDecimal.ZERO) <= 0;
        BigDecimal min = esRecarga ? new BigDecimal("1000.00") : (editable ? null : sugerido);
        BigDecimal max = esRecarga ? new BigDecimal("500000.00") : (editable ? null : sugerido);

        ValidacionReferenciaResponse res = new ValidacionReferenciaResponse();
        res.setCodigo(0);
        res.setMensaje("Referencia validada correctamente");
        res.setReferenciaValida(true);
        res.setTipoOperacion(tipoOp);
        res.setCodigoProducto(request.getCodigoProducto());
        res.setReferencia1(ref1);
        res.setReferencia2(ref2);
        res.setCodigoRespuestaConvenio("00");
        res.setMensajeConvenio(esBetPlay
                ? "Documento / cuenta BetPlay con formato valido"
                : "Linea celular validada (10 digitos)");
        res.setMontoSugerido(sugerido);
        res.setMontoMinimo(min);
        res.setMontoMaximo(max);
        res.setMontoEditable(editable);
        res.setTrace(trace);
        res.setTokenValidacion(generarTokenValidacion(
                infoToken, tipoOp, request.getCodigoProducto(), ref1, trace, sugerido, min, max, editable));
        return res;
    }

    private BigDecimal resolverPrecioFijoLineaOPin(
            String tipoOp,
            String codigoProducto,
            String codigoProveedor,
            BigDecimal montoCliente) {
        if (catalogoService != null && tieneTexto(codigoProducto)) {
            try {
                CatalogoServiciosResponse cat = catalogoService.consultarCatalogo(new CatalogoBusquedaRequest());
                List<CatalogoServicioItem> items = cat != null && cat.getServicios() != null
                        ? cat.getServicios()
                        : Collections.emptyList();
                List<BigDecimal> preciosCoincidentes = items.stream()
                        .filter(item -> tipoOp.equalsIgnoreCase(item.getTipoOperacion()))
                        .filter(item -> codigoProducto.equals(item.getCodigoProducto()))
                        .filter(item -> !tieneTexto(codigoProveedor)
                                || !tieneTexto(item.getProveedorCodigo())
                                || codigoProveedor.equals(item.getProveedorCodigo()))
                        .map(CatalogoServicioItem::getPrecioSugerido)
                        .filter(p -> p != null && p.compareTo(BigDecimal.ZERO) > 0)
                        .distinct()
                        .toList();
                if (preciosCoincidentes.size() == 1) {
                    return preciosCoincidentes.get(0);
                }
                if (preciosCoincidentes.size() > 1) {
                    if (montoCliente != null) {
                        for (BigDecimal candidato : preciosCoincidentes) {
                            if (candidato.compareTo(montoCliente) == 0) {
                                return candidato;
                            }
                        }
                    }
                    return preciosCoincidentes.get(0);
                }
            } catch (Exception ex) {
                log.debug("No se pudo contrastar precio fijo de {} contra catalogo ({}): {}",
                        tipoOp, codigoProducto, ex.getMessage());
            }
        }
        return montoCliente != null && montoCliente.compareTo(BigDecimal.ZERO) > 0 ? montoCliente : null;
    }

    private ValidacionReferenciaResponse validarRecaudoV1(
            ValidarReferenciaRequest request,
            InfoToken infoToken,
            String ref1,
            String ref2,
            String trace) {
        if (!tieneTexto(request.getIdConvenio())) {
            throw new ValidacionException(MensajeError.PUNTORED_REFERENCIA_INVALIDA);
        }
        if (!PATRON_REFERENCIA_GENERAL.matcher(ref1).matches()) {
            return construirValidacionFallida(OP_RECAUDO, request.getIdConvenio(), request.getCodigoProducto(),
                    ref1, ref2, "FORMAT_ERROR", "La referencia del convenio debe contener entre 4 y 50 caracteres validos", trace);
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(CAMPO_POS, properties.getPointOfSale());
        payload.put(CAMPO_TERMINAL, properties.getTerminal());
        payload.put("date", LocalDate.now(ZoneId.systemDefault()).toString());
        payload.put(CAMPO_TRACE, trace);
        payload.put(CAMPO_AGREEMENT_ID, parseEnteroSeguro(request.getIdConvenio()));
        payload.put("reference1", ref1);
        payload.put("reference2", ref2);
        payload.put("iac", parseEnteroSeguro(request.getCodigoIac()));
        payload.put(CAMPO_AMOUNT, request.getMontoReferencia() != null ? request.getMontoReferencia().intValue() : 0);

        PuntoredHttpResult result = postAutenticado("/payment-collection/check-agreement", payload);
        if (result.esEstadoIncierto()) {
            throw new ValidacionException(MensajeError.PUNTORED_TIMEOUT);
        }

        JsonNode data = result.body() != null ? result.body().path(CAMPO_DATA) : null;
        String agMsg = data != null ? textoOpcional(data.path("agreementMessage")) : null;
        String agCode = data != null ? textoOpcional(data.path("agreementCode")) : null;

        if (!result.esTransaccionExitosa()) {
            String detalle = tieneTexto(agMsg) ? agMsg : result.obtenerMensaje();
            return construirValidacionFallida(OP_RECAUDO, request.getIdConvenio(), request.getCodigoProducto(),
                    ref1, ref2, tieneTexto(agCode) ? agCode : result.obtenerCodigo(), detalle, trace);
        }

        BigDecimal amount = parseDecimal(data.path(CAMPO_AMOUNT));
        String requiresAmount = textoOpcional(data.path("requiresAmount"));
        boolean editable = "1".equals(requiresAmount) || amount == null || amount.compareTo(BigDecimal.ZERO) <= 0;

        Map<String, Object> aval = new LinkedHashMap<>();
        aval.put("aditionalValue54Eco", textoOpcional(data.path("aditionalValue54Eco")));
        aval.put("aditionalValue62Eco", textoOpcional(data.path("aditionalValue62Eco")));
        aval.put("accountDataAcredited", textoOpcional(data.path("accountDataAcredited")));
        aval.put("additionalCompanyCode", textoOpcional(data.path("additionalCompanyCode")));

        ValidacionReferenciaResponse res = new ValidacionReferenciaResponse();
        res.setCodigo(0);
        res.setMensaje("Referencia de convenio validada ante PuntoRed");
        res.setReferenciaValida(true);
        res.setTipoOperacion(OP_RECAUDO);
        res.setIdConvenio(request.getIdConvenio());
        res.setCodigoProducto(request.getCodigoProducto());
        res.setReferencia1(ref1);
        res.setReferencia2(ref2);
        res.setCodigoRespuestaConvenio(tieneTexto(agCode) ? agCode : "00");
        res.setMensajeConvenio(tieneTexto(agMsg) ? agMsg : "Referencia habilitada para pago");
        res.setMontoSugerido(amount);
        res.setMontoEditable(editable);
        res.setTrace(trace);
        res.setCamposAdicionalesAval(aval);
        res.setTokenValidacion(generarTokenValidacion(
                infoToken, OP_RECAUDO, request.getIdConvenio(), ref1, trace, amount, null, null, editable));
        return res;
    }

    private ValidacionReferenciaResponse validarRecaudoV2(
            ValidarReferenciaRequest request,
            InfoToken infoToken,
            String ref1,
            String trace) {
        if (!tieneTexto(request.getIdConvenio())) {
            throw new ValidacionException(MensajeError.PUNTORED_REFERENCIA_INVALIDA);
        }
        if (!PATRON_REFERENCIA_GENERAL.matcher(ref1).matches()) {
            return construirValidacionFallida(OP_RECAUDO_V2, request.getIdConvenio(), request.getCodigoProducto(),
                    ref1, null, "FORMAT_ERROR", "La referencia debe contener entre 4 y 50 caracteres validos", trace);
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put(CAMPO_POS, properties.getPointOfSale());
        payload.put(CAMPO_AGREEMENT_ID, parseEnteroSeguro(request.getIdConvenio()));
        payload.put("reference", ref1);
        if (tieneTexto(request.getCodigoProducto())) {
            payload.put(CAMPO_PRODUCT_CODE, request.getCodigoProducto());
        }
        payload.put(CAMPO_TRACE, trace);
        payload.put(CAMPO_TERMINAL, properties.getTerminal());
        if (tieneTexto(request.getTipoCuenta())) {
            payload.put("accountType", request.getTipoCuenta());
        }
        if (request.getTipoReferencia() != null) {
            payload.put("typeReference", request.getTipoReferencia());
        }

        PuntoredHttpResult result = postAutenticado("/payment-collection/v2/check-agreement", payload);
        if (result.esEstadoIncierto()) {
            throw new ValidacionException(MensajeError.PUNTORED_TIMEOUT);
        }
        if (!result.esTransaccionExitosa() || result.body() == null) {
            return construirValidacionFallida(OP_RECAUDO_V2, request.getIdConvenio(), request.getCodigoProducto(),
                    ref1, null, result.obtenerCodigo(), result.obtenerMensaje(), trace);
        }

        JsonNode data = result.body().path(CAMPO_DATA);
        List<OpcionMontoConvenio> opciones = extraerOpcionesV2(data);
        OpcionMontoConvenio primera = opciones.isEmpty() ? null : opciones.get(0);
        BigDecimal sug = primera != null ? primera.getMonto() : null;
        BigDecimal min = primera != null ? primera.getMontoMinimo() : null;
        BigDecimal max = primera != null ? primera.getMontoMaximo() : null;
        boolean editable = primera == null || !Integer.valueOf(1).equals(primera.getTipoMonto());

        ValidacionReferenciaResponse res = new ValidacionReferenciaResponse();
        res.setCodigo(0);
        res.setMensaje("Convenio V2 validado exitosamente ante PuntoRed");
        res.setReferenciaValida(true);
        res.setTipoOperacion(OP_RECAUDO_V2);
        res.setIdConvenio(request.getIdConvenio());
        res.setCodigoProducto(request.getCodigoProducto());
        res.setReferencia1(ref1);
        res.setCodigoRespuestaConvenio("00");
        res.setMensajeConvenio(textoOpcional(data.path("supplierMessage")) != null
                ? textoOpcional(data.path("supplierMessage"))
                : "Referencia habilitada para recaudo");
        res.setMontoSugerido(sug);
        res.setMontoMinimo(min);
        res.setMontoMaximo(max);
        res.setMontoEditable(editable);
        res.setTrace(trace);
        res.setOpciones(opciones);
        res.setTokenValidacion(generarTokenValidacion(
                infoToken, OP_RECAUDO_V2, request.getIdConvenio(), ref1, trace, sug, min, max, editable));
        return res;
    }

    private List<OpcionMontoConvenio> extraerOpcionesV2(JsonNode data) {
        JsonNode lista = data.isArray() ? data : data.path("agreements");
        if (!lista.isArray()) {
            return Collections.emptyList();
        }
        List<OpcionMontoConvenio> opciones = new ArrayList<>();
        for (JsonNode item : lista) {
            OpcionMontoConvenio op = new OpcionMontoConvenio();
            op.setCodigoRegistro(textoOpcional(item.path("codeRecord")));
            op.setDescripcionRegistro(textoOpcional(item.path("descriptionRecord")));
            op.setMonto(parseDecimal(item.path(CAMPO_AMOUNT)));
            op.setTipoMonto(item.hasNonNull("typeAmount") ? item.get("typeAmount").asInt() : 0);
            op.setMontoMinimo(parseDecimal(item.path("minAmount")));
            op.setMontoMaximo(parseDecimal(item.path("maxAmount")));
            op.setRequiereMonto(!Integer.valueOf(1).equals(op.getTipoMonto()));
            opciones.add(op);
        }
        return opciones;
    }

    private PuntoredHttpResult ejecutarPagoEnProveedor(
            PagoPuntoredRequest request,
            String tipoOp,
            String trace) {
        return switch (tipoOp) {
            case OP_RECARGA -> postAutenticado("/recharge/buy", payloadRecarga(request, trace));
            case OP_PAQUETE -> postAutenticado("/package/buy", payloadPaquete(request, trace));
            case OP_RECAUDO -> postAutenticado("/payment-collection/manual-payment-collection", payloadRecaudoV1(request, trace));
            case OP_RECAUDO_V2 -> postAutenticado("/payment-collection/v2/manual-payment-collection", payloadRecaudoV2(request, trace));
            case OP_PIN -> postAutenticado("/pin/buy", payloadPin(request, trace));
            default -> throw new ValidacionException(MensajeError.DATOS_NO_VALIDOS);
        };
    }

    private Map<String, Object> payloadRecarga(PagoPuntoredRequest req, String trace) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put(CAMPO_POS, properties.getPointOfSale());
        body.put(CAMPO_TERMINAL, properties.getTerminal());
        body.put(CAMPO_TX_PASSWORD, properties.getTransactionalPassword());
        body.put("number", req.getReferencia1().trim());
        body.put(CAMPO_AMOUNT, req.getMonto().intValue());
        body.put(CAMPO_TRACE, trace);
        body.put(CAMPO_PRODUCT_CODE, tieneTexto(req.getCodigoProducto()) ? req.getCodigoProducto() : req.getCodigoProveedor());
        return body;
    }

    private Map<String, Object> payloadPaquete(PagoPuntoredRequest req, String trace) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put(CAMPO_POS, properties.getPointOfSale());
        body.put(CAMPO_TERMINAL, properties.getTerminal());
        body.put(CAMPO_TX_PASSWORD, properties.getTransactionalPassword());
        body.put(CAMPO_TRACE, trace);
        body.put("supplierCode", req.getCodigoProveedor());
        body.put("categoryCode", req.getCodigoCategoria());
        body.put(CAMPO_PRODUCT_CODE, req.getCodigoProducto());
        body.put("sku", req.getSku());
        body.put(CAMPO_AMOUNT, req.getMonto().intValue());
        body.put("number", req.getReferencia1().trim());
        return body;
    }

    private Map<String, Object> payloadRecaudoV1(PagoPuntoredRequest req, String trace) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put(CAMPO_POS, properties.getPointOfSale());
        body.put("h2hPointOfSale", String.valueOf(properties.getPointOfSale()));
        body.put(CAMPO_TERMINAL, properties.getTerminal());
        body.put(CAMPO_TX_PASSWORD, properties.getTransactionalPassword());
        body.put("date", LocalDate.now(ZoneId.systemDefault()).toString());
        body.put(CAMPO_TRACE, trace);
        body.put(CAMPO_AGREEMENT_ID, parseEnteroSeguro(req.getIdConvenio()));
        body.put("reference1", req.getReferencia1().trim());
        body.put("reference2", req.getReferencia2() != null ? req.getReferencia2().trim() : "");
        body.put(CAMPO_AMOUNT, req.getMonto().intValue());
        body.put("amountQuery", req.getMontoQuery() != null ? req.getMontoQuery().intValue() : req.getMonto().intValue());
        body.put("iac", parseEnteroSeguro(req.getCodigoIac()));
        body.put("ip", "127.0.0.1");
        agregarOpcional(body, "aditionalValue54Eco", req.getAditionalValue54Eco());
        agregarOpcional(body, "aditionalValue62Eco", req.getAditionalValue62Eco());
        agregarOpcional(body, "accountDataAcredited", req.getAccountDataAcredited());
        agregarOpcional(body, "additionalCompanyCode", req.getAdditionalCompanyCode());
        return body;
    }

    private Map<String, Object> payloadRecaudoV2(PagoPuntoredRequest req, String trace) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put(CAMPO_POS, properties.getPointOfSale());
        body.put("h2hPointOfSale", String.valueOf(properties.getPointOfSale()));
        body.put(CAMPO_TERMINAL, properties.getTerminal());
        body.put(CAMPO_TX_PASSWORD, properties.getTransactionalPassword());
        body.put(CAMPO_AGREEMENT_ID, parseEnteroSeguro(req.getIdConvenio()));
        body.put("reference", req.getReferencia1().trim());
        body.put("codeRecord", tieneTexto(req.getCodigoRegistro()) ? req.getCodigoRegistro() : req.getReferencia1().trim());
        body.put(CAMPO_PRODUCT_CODE, req.getCodigoProducto());
        body.put(CAMPO_AMOUNT, req.getMonto().intValue());
        body.put(CAMPO_TRACE, trace);
        agregarOpcional(body, "accountType", req.getTipoCuenta());
        if (req.getTipoReferencia() != null) {
            body.put("typeReference", String.valueOf(req.getTipoReferencia()));
        }
        return body;
    }

    private Map<String, Object> payloadPin(PagoPuntoredRequest req, String trace) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put(CAMPO_POS, properties.getPointOfSale());
        body.put(CAMPO_TERMINAL, properties.getTerminal());
        body.put(CAMPO_TX_PASSWORD, properties.getTransactionalPassword());
        body.put("pinId", req.getIdPin());
        body.put(CAMPO_PRODUCT_CODE, req.getCodigoProducto());
        body.put("subCategoryId", req.getIdSubcategoriaPin());
        body.put("supplierCode", req.getCodigoProveedor());
        body.put(CAMPO_TRACE, trace);
        body.put(CAMPO_AMOUNT, req.getMonto().intValue());
        body.put("sku", req.getSku());
        body.put("number", req.getReferencia1().trim());
        return body;
    }

    private PagoPuntoredResponse procesarYPersistirResultadoPago(
            PagoPuntoredRequest request,
            Cuenta cuenta,
            String tipoOp,
            String trace,
            PuntoredHttpResult result) {
        BigDecimal monto = limpiarMonto(request.getMonto());
        BigDecimal saldoAnterior = limpiarMonto(cuenta.getSaldo());
        BigDecimal saldoNuevo = saldoAnterior;

        JsonNode data = result.body() != null ? result.body().path(CAMPO_DATA) : null;
        String idTxProveedor = data != null ? textoOpcional(data.path("transactionId")) : null;
        String authCode = data != null ? textoOpcional(data.path("authorizationCode")) : null;
        String pinContenido = data != null ? textoOpcional(data.path("pin")) : null;
        String codigoProveedor = result.obtenerCodigo();
        String msgRaiz = result.obtenerMensaje();
        String msgData = data != null ? textoOpcional(data.path("message")) : null;
        String mensajeProveedor;
        if (!tieneTexto(msgData) || msgData.equals(request.getReferencia1().trim())) {
            mensajeProveedor = tieneTexto(msgRaiz)
                    ? msgRaiz + (tieneTexto(codigoProveedor) ? " (" + codigoProveedor + ")" : "")
                    : "Rechazado por PuntoRed (" + codigoProveedor + ")";
        } else {
            mensajeProveedor = msgData;
        }

        String estado;
        boolean confirmada = false;
        if (result.esTransaccionExitosa() && tieneTexto(idTxProveedor)) {
            estado = ESTADO_EXITOSA;
            confirmada = true;
            saldoNuevo = limpiarMonto(saldoAnterior.subtract(monto));
            cuenta.setSaldo(saldoNuevo);
            cuentaRepository.save(cuenta);
        } else if (result.esEstadoIncierto() || result.esTransaccionExitosa()) {
            estado = result.timedOut() ? ESTADO_NO_CONFIRMADA : ESTADO_PENDIENTE;
        } else {
            estado = ESTADO_RECHAZADA;
        }

        TicketData ticket = extraerTicket(data, request.getLogoUrl());
        TransaccionPago tx = construirEntidadTransaccion(
                request, cuenta, tipoOp, trace, monto, idTxProveedor, authCode,
                codigoProveedor, mensajeProveedor, estado, ticket
        );
        TransaccionPago guardada = transaccionPagoRepository.save(tx);

        PagoPuntoredResponse response = new PagoPuntoredResponse();
        response.setCodigo(confirmada ? 0 : (ESTADO_RECHAZADA.equals(estado) ? 29 : 26));
        response.setMensaje(confirmada
                ? "Pago confirmado y aplicado exitosamente"
                : (ESTADO_RECHAZADA.equals(estado)
                        ? "Pago rechazado por el proveedor: " + mensajeProveedor
                        : "Operacion pendiente o no confirmada por intermitencia de red; verifica su estado en el historial"));
        response.setEstado(estado);
        response.setTransaccionConfirmada(confirmada);
        response.setSimulada(false);
        response.setProveedor(PROVEEDOR_PUNTORED);
        response.setIdTransaccionLocal(guardada.getId());
        response.setIdTransaccionProveedor(idTxProveedor);
        response.setCodigoAutorizacion(authCode);
        response.setTrace(trace);
        response.setPinContenido(pinContenido);
        response.setCodigoRespuestaProveedor(codigoProveedor);
        response.setMensajeProveedor(mensajeProveedor);
        response.setNumeroCuenta(cuenta.getNumeroCuenta());
        response.setNombreServicio(request.getNombreServicio());
        response.setNombreProducto(request.getNombreProducto());
        response.setCategoria(request.getCategoria());
        response.setLogoUrl(request.getLogoUrl());
        response.setReferencia1(request.getReferencia1().trim());
        response.setReferencia2(request.getReferencia2());
        response.setMonto(monto);
        response.setSaldoAnterior(saldoAnterior);
        response.setSaldoNuevo(saldoNuevo);
        response.setTicket(ticket);
        response.setFechaRegistro(guardada.getFechaRegistro());
        return response;
    }

    private PagoPuntoredResponse procesarPagoSimulado(
            PagoPuntoredRequest request,
            Cuenta cuenta,
            String tipoOp,
            String trace) {
        BigDecimal monto = limpiarMonto(request.getMonto());
        BigDecimal saldoAnterior = limpiarMonto(cuenta.getSaldo());
        BigDecimal saldoNuevo = limpiarMonto(saldoAnterior.subtract(monto));
        cuenta.setSaldo(saldoNuevo);
        cuentaRepository.save(cuenta);

        String authCode = String.format("SIM%06d", random.nextInt(1_000_000));
        String idTxProveedor = "SIM-" + trace;
        String mensajeSimulacion = "Simulación exitosa (sin cobro real en proveedor)";

        TicketData ticket = construirTicketSimulado(request, tipoOp, trace, authCode, monto);
        TransaccionPago tx = construirEntidadTransaccion(
                request, cuenta, tipoOp, trace, monto, idTxProveedor, authCode,
                "00", mensajeSimulacion, ESTADO_EXITOSA, ticket
        );
        tx.setProveedor(PROVEEDOR_SIMULADO);
        tx.setSenTxCifrado("SIMULACION_SANDBOX:" + trace);
        TransaccionPago guardada = transaccionPagoRepository.save(tx);

        PagoPuntoredResponse response = new PagoPuntoredResponse();
        response.setCodigo(0);
        response.setMensaje("Simulación de pago aplicada exitosamente (sin cargo real en proveedor)");
        response.setEstado(ESTADO_EXITOSA);
        response.setTransaccionConfirmada(true);
        response.setSimulada(true);
        response.setProveedor(PROVEEDOR_SIMULADO);
        response.setIdTransaccionLocal(guardada.getId());
        response.setIdTransaccionProveedor(idTxProveedor);
        response.setCodigoAutorizacion(authCode);
        response.setTrace(trace);
        response.setCodigoRespuestaProveedor("00");
        response.setMensajeProveedor(mensajeSimulacion);
        response.setNumeroCuenta(cuenta.getNumeroCuenta());
        response.setNombreServicio(request.getNombreServicio());
        response.setNombreProducto(request.getNombreProducto());
        response.setCategoria(request.getCategoria());
        response.setLogoUrl(request.getLogoUrl());
        response.setReferencia1(request.getReferencia1().trim());
        response.setReferencia2(request.getReferencia2());
        response.setMonto(monto);
        response.setSaldoAnterior(saldoAnterior);
        response.setSaldoNuevo(saldoNuevo);
        response.setTicket(ticket);
        response.setFechaRegistro(guardada.getFechaRegistro());
        log.info("Pago simulado registrado transparentemente - idTx={} cuenta={} monto={}",
                guardada.getId(), cuenta.getNumeroCuenta(), monto);
        return response;
    }

    private TicketData construirTicketSimulado(
            PagoPuntoredRequest req,
            String tipoOp,
            String trace,
            String authCode,
            BigDecimal monto) {
        TicketData ticket = new TicketData();
        ticket.setEncabezado("PUNTORED H2H V2 • MODO SIMULACIÓN");
        ticket.setTitulo("COMPROBANTE SIMULADO (SIN COBRO REAL)");
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("Operación", tipoOp);
        cuerpo.put("Servicio", req.getNombreServicio());
        if (tieneTexto(req.getNombreProducto())) {
            cuerpo.put("Producto", req.getNombreProducto());
        }
        cuerpo.put("Referencia", req.getReferencia1().trim());
        cuerpo.put("Importe", "$" + monto);
        cuerpo.put("Autorización", authCode);
        cuerpo.put("Trace", trace);
        cuerpo.put("Modalidad", "SIMULACIÓN TRANSPARENTE");
        ticket.setCuerpo(cuerpo);
        ticket.setPiePagina("Comprobante generado en modo simulación tras validar referencia y 2FA. No representa un cargo en PuntoRed real.");
        ticket.setLogoUrl(req.getLogoUrl());
        return ticket;
    }

    private ValidacionReferenciaResponse validarReferenciaGestoPagoMx(
            ValidarReferenciaRequest request,
            InfoToken infoToken,
            String tipoOp,
            String ref1,
            String ref2,
            String trace) {
        boolean permitirRespaldo = resolverRespaldoSimulado(request.getUsarRespaldoSimulado());
        if (OP_RECAUDO.equals(tipoOp) || OP_RECAUDO_V2.equals(tipoOp)) {
            return validarRecaudoGestoPagoMx(request, infoToken, ref1, ref2, trace, permitirRespaldo);
        }

        if (!PATRON_CELULAR.matcher(ref1).matches() || PATRON_SOLO_CEROS.matcher(ref1).matches()) {
            return construirValidacionFallida(
                    tipoOp,
                    request.getIdConvenio(),
                    request.getCodigoProducto(),
                    ref1,
                    ref2,
                    "02",
                    "Por favor ingresa un numero celular valido de 10 digitos numericos en Mexico",
                    trace
            );
        }

        BigDecimal precioFijo = resolverPrecioProductoGestoPagoMx(
                request.getCodigoProducto(), request.getIdConvenio(), request.getCodigoProveedor(), request.getMontoReferencia());
        boolean editable = precioFijo == null || precioFijo.compareTo(BigDecimal.ZERO) <= 0;
        BigDecimal min = editable ? new BigDecimal("10.00") : precioFijo;
        BigDecimal max = editable ? new BigDecimal("10000.00") : precioFijo;

        ValidacionReferenciaResponse res = new ValidacionReferenciaResponse();
        res.setCodigo(0);
        res.setMensaje("Referencia validada correctamente");
        res.setReferenciaValida(true);
        res.setTipoOperacion(tipoOp);
        res.setIdConvenio(request.getIdConvenio());
        res.setCodigoProducto(request.getCodigoProducto());
        res.setReferencia1(ref1);
        res.setReferencia2(ref2);
        res.setCodigoRespuestaConvenio("01");
        if (permitirRespaldo) {
            res.setMensajeConvenio(editable
                    ? "Linea celular Mexico validada (10 digitos)"
                    : "Linea celular Mexico validada · Precio fijo $" + precioFijo + " MXN");
        } else {
            res.setMensajeConvenio(editable
                    ? "Linea celular validada · Modo Solo API Real (el cobro ira directo a sendTx.do)"
                    : "Linea celular validada · Precio fijo $" + precioFijo + " MXN · Modo Solo API Real (sendTx.do directo)");
        }
        res.setMontoSugerido(precioFijo);
        res.setMontoMinimo(min);
        res.setMontoMaximo(max);
        res.setMontoEditable(editable);
        res.setTrace(trace);
        res.setTokenValidacion(generarTokenValidacion(
                infoToken, tipoOp, request.getCodigoProducto(), ref1, trace, precioFijo, min, max, editable));
        return res;
    }

    private ValidacionReferenciaResponse validarRecaudoGestoPagoMx(
            ValidarReferenciaRequest request,
            InfoToken infoToken,
            String ref1,
            String ref2,
            String trace,
            boolean permitirRespaldo) {
        if (!PATRON_REFERENCIA_SERVICIO_MX.matcher(ref1).matches() || PATRON_SOLO_CEROS.matcher(ref1).matches()) {
            return construirValidacionFallida(
                    OP_RECAUDO,
                    request.getIdConvenio(),
                    request.getCodigoProducto(),
                    ref1,
                    ref2,
                    "02",
                    "Referencia invalida: ingresa unicamente digitos numericos (entre 8 y 30 digitos, sin letras ni espacios)",
                    trace
            );
        }

        int idProducto = parseEnteroSeguro(request.getCodigoProducto());
        int idServicio = parseEnteroSeguro(tieneTexto(request.getIdConvenio())
                ? request.getIdConvenio() : request.getCodigoProveedor());

        String rawXml = null;
        GestoPagoXmlResultado ultimoParsed = null;
        String errorTecnico = null;

        // 1. Intentar validacion oficial contra GestoPago verifyReference.do
        if (gestoPagoServiceClient != null && gestoPagoCryptoUtil != null && idProducto > 0 && idServicio > 0) {
            try {
                String token = obtenerTokenGestoPago();
                if (tieneTexto(token)) {
                    JSONObject payloadJson = new JSONObject();
                    payloadJson.put("idProducto", idProducto);
                    payloadJson.put("idServicio", idServicio);
                    payloadJson.put("referencia", ref1);
                    String signed = gestoPagoCryptoUtil.cifrarTexto(payloadJson.toString());
                    String formBody = "random=" + URLEncoder.encode(System.currentTimeMillis() + "_rand", StandardCharsets.UTF_8)
                            + "&signed=" + URLEncoder.encode(signed, StandardCharsets.UTF_8);
                    String xml = ejecutarVerifyReferenceConRenovacion(token, formBody);
                    rawXml = xml;
                    GestoPagoXmlResultado parsed = parsearXmlGestoPago(xml);
                    ultimoParsed = parsed;

                    if ("01".equals(parsed.codigo)) {
                        BigDecimal saldoOficial = parsed.saldo != null && parsed.saldo.compareTo(BigDecimal.ZERO) > 0
                                ? parsed.saldo : null;
                        boolean editable = saldoOficial == null;
                        return construirValidacionExitosaRecaudoMx(
                                request, infoToken, ref1, ref2, trace,
                                "01", tieneTexto(parsed.texto) ? parsed.texto : "Referencia Valida (GestoPago oficial)",
                                saldoOficial, editable ? new BigDecimal("20.00") : saldoOficial,
                                editable ? new BigDecimal("10000.00") : saldoOficial, editable
                        );
                    }
                    if (!esBloqueoIpOErrorTecnicoGestoPago(parsed.codigo, parsed.texto)) {
                        return construirValidacionFallida(
                                OP_RECAUDO, request.getIdConvenio(), request.getCodigoProducto(), ref1, ref2,
                                parsed.codigo,
                                formatearMensajeLimpioGestoPago(parsed.codigo, parsed.texto), trace
                        );
                    }
                    log.warn("GestoPago oficial verifyReference.do rechazo origen/IP (codigo={}, texto={}); permitirRespaldo={}.",
                            parsed.codigo, parsed.texto, permitirRespaldo);
                } else {
                    errorTecnico = "No se pudo autenticar el dispositivo con GestoPago.";
                }
            } catch (Exception ex) {
                errorTecnico = formatearErrorComunicacionGestoPago(ex);
                log.warn("Error consultando verifyReference.do oficial ({}); permitirRespaldo={}.",
                        ex.getMessage(), permitirRespaldo);
            }
        } else if (!permitirRespaldo) {
            errorTecnico = "Servicio oficial de validación no disponible en este entorno.";
        }

        if (!permitirRespaldo) {
            String realCode = ultimoParsed != null && tieneTexto(ultimoParsed.codigo) ? ultimoParsed.codigo : "ERR_API";
            String realTexto = ultimoParsed != null && tieneTexto(ultimoParsed.texto)
                    ? ultimoParsed.texto
                    : (tieneTexto(errorTecnico) ? errorTecnico : "Sin respuesta del servidor de GestoPago.");
            return construirValidacionFallida(
                    OP_RECAUDO, request.getIdConvenio(), request.getCodigoProducto(), ref1, ref2,
                    realCode,
                    formatearMensajeLimpioGestoPago(realCode, realTexto),
                    trace
            );
        }

        // 2. Respaldo simulado determinista en MXN
        int baseCents = Math.abs(ref1.hashCode() % 650) + 250;
        BigDecimal saldoSimulado = BigDecimal.valueOf(baseCents).setScale(2, RoundingMode.HALF_UP);
        ValidacionReferenciaResponse sim = construirValidacionExitosaRecaudoMx(
                request, infoToken, ref1, ref2, trace,
                "01",
                "Referencia valida · Saldo estimado $" + saldoSimulado + " MXN (respaldo simulado por IP bloqueada en GestoPago oficial)",
                saldoSimulado,
                new BigDecimal("20.00"),
                new BigDecimal("10000.00"),
                true
        );
        sim.setRespuestaRealProveedor(rawXml);
        return sim;
    }

    private ValidacionReferenciaResponse construirValidacionExitosaRecaudoMx(
            ValidarReferenciaRequest request,
            InfoToken infoToken,
            String ref1,
            String ref2,
            String trace,
            String codigoConvenio,
            String mensajeConvenio,
            BigDecimal montoSugerido,
            BigDecimal min,
            BigDecimal max,
            boolean editable) {
        ValidacionReferenciaResponse res = new ValidacionReferenciaResponse();
        res.setCodigo(0);
        res.setMensaje("Referencia validada correctamente");
        res.setReferenciaValida(true);
        res.setTipoOperacion(OP_RECAUDO);
        res.setIdConvenio(request.getIdConvenio());
        res.setCodigoProducto(request.getCodigoProducto());
        res.setReferencia1(ref1);
        res.setReferencia2(ref2);
        res.setCodigoRespuestaConvenio(codigoConvenio);
        res.setMensajeConvenio(mensajeConvenio);
        res.setMontoSugerido(montoSugerido);
        res.setMontoMinimo(min);
        res.setMontoMaximo(max);
        res.setMontoEditable(editable);
        res.setTrace(trace);
        res.setTokenValidacion(generarTokenValidacion(
                infoToken, OP_RECAUDO,
                tieneTexto(request.getIdConvenio()) ? request.getIdConvenio() : request.getCodigoProducto(),
                ref1, trace, montoSugerido, min, max, editable));
        return res;
    }

    private boolean resolverRespaldoSimulado(Boolean flagPeticion) {
        return flagPeticion != null ? flagPeticion : respaldoSimuladoGestoPago;
    }

    private PagoPuntoredResponse procesarPagoGestoPagoMx(
            PagoPuntoredRequest request,
            Cuenta cuenta,
            String tipoOp,
            String trace) {
        if (Boolean.TRUE.equals(request.getSimularPago()) && !Boolean.FALSE.equals(request.getUsarRespaldoSimulado())) {
            if (!properties.isPermitirSimulacion()) {
                throw new ValidacionException(MensajeError.DATOS_NO_VALIDOS,
                        "La simulación de pagos está deshabilitada en este entorno");
            }
            return procesarPagoSimuladoGestoPagoMx(
                    request, cuenta, tipoOp, trace,
                    "Simulación de pago GestoPago México aplicada exitosamente (sin cobro real en proveedor)",
                    null);
        }

        boolean permitirRespaldo = resolverRespaldoSimulado(request.getUsarRespaldoSimulado());
        String rawXml = null;
        String signed = null;
        GestoPagoXmlResultado ultimoParsed = null;
        String errorComunicacion = null;
        boolean fueTimeout = false;

        // 1. Intentar pago oficial contra GestoPago sendTx.do
        if (gestoPagoServiceClient != null && gestoPagoCryptoUtil != null) {
            try {
                String token = obtenerTokenGestoPago();
                if (tieneTexto(token)) {
                    int idProducto = parseEnteroSeguro(request.getCodigoProducto());
                    int idServicio = parseEnteroSeguro(tieneTexto(request.getIdConvenio())
                            ? request.getIdConvenio() : request.getCodigoProveedor());
                    JSONObject senTx = construirPayloadSenTxGestoPagoMx(request, tipoOp, trace, idProducto, idServicio);
                    signed = gestoPagoCryptoUtil.cifrarTexto(senTx.toString());
                    String formBody = "random=" + URLEncoder.encode(System.currentTimeMillis() + "_rand", StandardCharsets.UTF_8)
                            + "&signed=" + URLEncoder.encode(signed, StandardCharsets.UTF_8);

                    String xml = ejecutarSendTxConRenovacion(token, formBody);
                    rawXml = xml;
                    GestoPagoXmlResultado parsed = parsearXmlGestoPago(xml);
                    ultimoParsed = parsed;

                    boolean autRechazoExplicit = parsed.numAutorizacion != null
                            && "-1".equals(parsed.numAutorizacion.trim());
                    if ("01".equals(parsed.codigo) && !autRechazoExplicit) {
                        return registrarPagoExitosoGestoPagoOficial(request, cuenta, tipoOp, trace, signed, parsed, null);
                    }
                    if (!esBloqueoIpOErrorTecnicoGestoPago(parsed.codigo, parsed.texto)) {
                        GestoPagoXmlResultado parsedLimpio = new GestoPagoXmlResultado(
                                parsed.codigo,
                                formatearMensajeLimpioGestoPago(parsed.codigo, parsed.texto),
                                parsed.idTx,
                                tieneTexto(parsed.numAutorizacion) ? parsed.numAutorizacion : "-1",
                                parsed.pin,
                                parsed.legend,
                                parsed.saldo
                        );
                        return registrarPagoNoExitosoGestoPagoOficial(
                                request, cuenta, tipoOp, trace, signed, parsedLimpio, ESTADO_RECHAZADA, null);
                    }
                    fueTimeout = "82".equals(parsed.codigo);
                    log.warn("GestoPago oficial sendTx.do devolvio codigo {} ({}); permitirRespaldo={}.",
                            parsed.codigo, parsed.texto, permitirRespaldo);
                } else {
                    errorComunicacion = "No se pudo obtener autorización vigente ante GestoPago.";
                }
            } catch (Exception ex) {
                fueTimeout = esExcepcionTimeout(ex);
                errorComunicacion = formatearErrorComunicacionGestoPago(ex);
                log.warn("Fallo comunicacion con GestoPago oficial sendTx.do ({}); permitirRespaldo={}.",
                        ex.getMessage(), permitirRespaldo);
            }
        } else if (!permitirRespaldo) {
            errorComunicacion = "Servicio oficial de pagos GestoPago no disponible en este contexto.";
        }

        if (!permitirRespaldo) {
            String realCode = ultimoParsed != null && tieneTexto(ultimoParsed.codigo)
                    ? ultimoParsed.codigo
                    : (fueTimeout ? "82" : "ERR_API");
            String realTexto = ultimoParsed != null && tieneTexto(ultimoParsed.texto)
                    ? ultimoParsed.texto
                    : (tieneTexto(errorComunicacion) ? errorComunicacion : "Sin respuesta del proveedor GestoPago.");
            String estadoFinal = fueTimeout ? ESTADO_NO_CONFIRMADA : ESTADO_RECHAZADA;
            GestoPagoXmlResultado resultadoReal = new GestoPagoXmlResultado(
                    realCode,
                    formatearMensajeLimpioGestoPago(realCode, realTexto),
                    ultimoParsed != null ? ultimoParsed.idTx : null,
                    ultimoParsed != null ? ultimoParsed.numAutorizacion : null,
                    ultimoParsed != null ? ultimoParsed.pin : null,
                    ultimoParsed != null ? ultimoParsed.legend : null,
                    ultimoParsed != null ? ultimoParsed.saldo : null
            );
            return registrarPagoNoExitosoGestoPagoOficial(
                    request, cuenta, tipoOp, trace,
                    tieneTexto(signed) ? signed : "GESTOPAGO_REAL_ERROR",
                    resultadoReal,
                    estadoFinal,
                    null
            );
        }

        return procesarPagoSimuladoGestoPagoMx(
                request, cuenta, tipoOp, trace,
                "Pago exitoso en respaldo simulado GestoPago México (API oficial con IP bloqueada código 05)",
                null);
    }

    private String ejecutarVerifyReferenceConRenovacion(String token, String formBody) {
        try {
            return gestoPagoServiceClient.verifyReference("Bearer " + token, formBody);
        } catch (FeignException.Unauthorized | FeignException.Forbidden ex) {
            log.warn("Token GestoPago expirado en verifyReference.do (HTTP {}); renovando y reintentando...", ex.status());
            gestoPagoTokenService.renovarToken();
            String nuevoToken = obtenerTokenGestoPago();
            return gestoPagoServiceClient.verifyReference("Bearer " + (nuevoToken != null ? nuevoToken : ""), formBody);
        }
    }

    private String ejecutarSendTxConRenovacion(String token, String formBody) {
        try {
            return gestoPagoServiceClient.sendTx("Bearer " + token, formBody);
        } catch (FeignException.Unauthorized | FeignException.Forbidden ex) {
            log.warn("Token GestoPago expirado en sendTx.do (HTTP {}); renovando y reintentando...", ex.status());
            gestoPagoTokenService.renovarToken();
            String nuevoToken = obtenerTokenGestoPago();
            return gestoPagoServiceClient.sendTx("Bearer " + (nuevoToken != null ? nuevoToken : ""), formBody);
        }
    }

    private boolean esExcepcionTimeout(Exception ex) {
        Throwable curr = ex;
        while (curr != null) {
            if (curr instanceof java.net.SocketTimeoutException) {
                return true;
            }
            curr = curr.getCause();
        }
        return ex.getMessage() != null && ex.getMessage().toLowerCase(Locale.ROOT).contains("timeout");
    }

    private String formatearErrorComunicacionGestoPago(Exception ex) {
        if (esExcepcionTimeout(ex)) {
            return "Tiempo de espera agotado al comunicarse con GestoPago; la operación quedó pendiente de confirmación.";
        }
        if (ex instanceof FeignException fe) {
            if (fe.status() == 401 || fe.status() == 403) {
                return "El servidor de GestoPago rechazó la autorización de acceso para esta operación.";
            }
            return "El servidor de GestoPago respondió con un error temporal (HTTP " + fe.status() + ").";
        }
        return "No fue posible establecer comunicación con el servidor de GestoPago en este momento.";
    }

    private String formatearMensajeLimpioGestoPago(String codigo, String textoXml) {
        String lower = textoXml != null ? textoXml.toLowerCase(Locale.ROOT) : "";
        if ("05".equals(codigo)
                || lower.contains("origen valido")
                || lower.contains("validips")
                || lower.contains("isvalid=false")
                || lower.contains("validationcompleted=false")) {
            String codMostrar = tieneTexto(codigo) ? codigo : "05";
            return "Código " + codMostrar + ": Origen Valido — La IP del servidor no está autorizada por GestoPago en este momento.";
        }
        if ("82".equals(codigo)) {
            return "Código 82: Tiempo de espera agotado en GestoPago; la operación no fue aplicada.";
        }
        if ("ERR_API".equals(codigo)) {
            return tieneTexto(textoXml)
                    ? textoXml
                    : "No fue posible completar la operación con GestoPago en este momento.";
        }
        String limpio = tieneTexto(textoXml) ? InputSanitizer.limpiarTextoSeguro(textoXml, 250) : "Operación rechazada por el proveedor.";
        if (limpio.contains("{") || limpio.contains("http://") || limpio.contains("https://")) {
            limpio = "El proveedor rechazó la solicitud en este momento.";
        }
        return tieneTexto(codigo) ? "Código " + codigo + ": " + limpio : limpio;
    }

    private JSONObject construirPayloadSenTxGestoPagoMx(
            PagoPuntoredRequest request,
            String tipoOp,
            String trace,
            int idProducto,
            int idServicio) {
        JSONObject json = new JSONObject();
        json.put("idProducto", idProducto > 0 ? idProducto : 1);
        json.put("idServicio", idServicio > 0 ? idServicio : 1);
        json.put("horaLocal", LocalDateTime.now(ZoneId.systemDefault()).format(FORMATO_HORA_LOCAL_GP));
        json.put("upc", construirUpcGestoPago(trace));
        json.put("unidad", String.format("%03d", idDistribuidorGestoPago));

        String ref1 = request.getReferencia1().trim();
        if (OP_PIN.equals(tipoOp)) {
            json.put("telefono", "#1111111111");
            json.put("referencia", ref1);
        } else if (OP_RECAUDO.equals(tipoOp) || OP_RECAUDO_V2.equals(tipoOp)) {
            json.put("telefono", "1111111111");
            json.put("referencia", ref1);
            json.put("montoPago", limpiarMonto(request.getMonto()));
        } else {
            json.put("telefono", ref1);
        }
        return json;
    }

    private PagoPuntoredResponse registrarPagoExitosoGestoPagoOficial(
            PagoPuntoredRequest request,
            Cuenta cuenta,
            String tipoOp,
            String trace,
            String signed,
            GestoPagoXmlResultado parsed,
            String rawXml) {
        BigDecimal monto = limpiarMonto(request.getMonto());
        BigDecimal saldoAnterior = limpiarMonto(cuenta.getSaldo());
        BigDecimal saldoNuevo = limpiarMonto(saldoAnterior.subtract(monto));
        cuenta.setSaldo(saldoNuevo);
        cuentaRepository.save(cuenta);

        String upc = construirUpcGestoPago(trace);
        String idTx = tieneTexto(parsed.idTx) ? parsed.idTx : "GP-" + trace;
        String auth = tieneTexto(parsed.numAutorizacion) ? parsed.numAutorizacion : trace;
        String msg = tieneTexto(parsed.texto) ? parsed.texto : "Operacion realizada con exito";
        String leyenda = resolverLeyendaProductoGestoPagoMx(request, parsed.legend);

        TicketData ticket = construirTicketGestoPagoMx(
                request, tipoOp, trace, upc, auth, monto, parsed.pin, leyenda, false, true, msg);
        TransaccionPago tx = construirEntidadTransaccion(
                request, cuenta, tipoOp, trace, monto, idTx, auth, "01", msg, ESTADO_EXITOSA, ticket);
        tx.setProveedor(PROVEEDOR_GESTOPAGO);
        tx.setSenTxCifrado(signed);
        tx.setUpc(upc);
        TransaccionPago guardada = transaccionPagoRepository.save(tx);

        PagoPuntoredResponse resp = construirRespuestaPagoMx(
                guardada, request, cuenta, saldoAnterior, saldoNuevo,
                monto, idTx, auth, trace, "01", msg, ESTADO_EXITOSA, false, PROVEEDOR_GESTOPAGO, ticket, leyenda);
        resp.setPinContenido(parsed.pin);
        resp.setRespuestaRealProveedor(rawXml);
        return resp;
    }

    private PagoPuntoredResponse registrarPagoNoExitosoGestoPagoOficial(
            PagoPuntoredRequest request,
            Cuenta cuenta,
            String tipoOp,
            String trace,
            String signed,
            GestoPagoXmlResultado parsed,
            String estado,
            String rawXml) {
        BigDecimal monto = limpiarMonto(request.getMonto());
        BigDecimal saldoAnterior = limpiarMonto(cuenta.getSaldo());
        String upc = construirUpcGestoPago(trace);
        String msg = tieneTexto(parsed.texto) ? parsed.texto : "Operación rechazada por GestoPago";
        String authMostrar = tieneTexto(parsed.numAutorizacion) ? parsed.numAutorizacion.trim() : "-1";
        String leyenda = resolverLeyendaProductoGestoPagoMx(request, parsed.legend);

        TicketData ticket = construirTicketGestoPagoMx(
                request, tipoOp, trace, upc, authMostrar, monto, parsed.pin, leyenda, false, false, msg);
        TransaccionPago tx = construirEntidadTransaccion(
                request, cuenta, tipoOp, trace, monto, parsed.idTx, authMostrar,
                parsed.codigo, msg, estado, ticket);
        tx.setProveedor(PROVEEDOR_GESTOPAGO);
        tx.setSenTxCifrado(signed);
        tx.setUpc(upc);
        TransaccionPago guardada = transaccionPagoRepository.save(tx);

        PagoPuntoredResponse resp = construirRespuestaPagoMx(
                guardada, request, cuenta, saldoAnterior, saldoAnterior,
                monto, parsed.idTx, authMostrar, trace, parsed.codigo, msg,
                estado, false, PROVEEDOR_GESTOPAGO, ticket, leyenda);
        resp.setRespuestaRealProveedor(rawXml);
        return resp;
    }

    private PagoPuntoredResponse procesarPagoSimuladoGestoPagoMx(
            PagoPuntoredRequest request,
            Cuenta cuenta,
            String tipoOp,
            String trace,
            String mensajeDetalle,
            String rawXmlOficialPrevio) {
        BigDecimal monto = limpiarMonto(request.getMonto());
        BigDecimal saldoAnterior = limpiarMonto(cuenta.getSaldo());
        String upc = construirUpcGestoPago(trace);

        String simMode = tieneTexto(request.getResultadoSimulado())
                ? request.getResultadoSimulado().trim().toUpperCase(Locale.ROOT)
                : "";
        boolean rechazarSimulacion = "RECHAZADO".equals(simMode) || "-1".equals(simMode);
        String leyenda = resolverLeyendaProductoGestoPagoMx(request, null);

        if (rechazarSimulacion) {
            String msgRechazo = "Operación rechazada en simulación GestoPago (-1). No se realizó cargo a tu cuenta.";
            String idTxRechazo = "GPSIM-REJ-" + trace;
            String authRechazo = "-1";
            TicketData ticketRechazo = construirTicketGestoPagoMx(
                    request, tipoOp, trace, upc, authRechazo, monto, null, leyenda, true, false, msgRechazo);
            TransaccionPago txRechazo = construirEntidadTransaccion(
                    request, cuenta, tipoOp, trace, monto, idTxRechazo, authRechazo,
                    "-1", msgRechazo, ESTADO_RECHAZADA, ticketRechazo);
            txRechazo.setProveedor(PROVEEDOR_GESTOPAGO_SIMULADO);
            txRechazo.setSenTxCifrado("GESTOPAGO_SIMULADO_RECHAZO:" + trace);
            txRechazo.setUpc(upc);
            TransaccionPago guardadaRechazo = transaccionPagoRepository.save(txRechazo);

            log.info("Pago GestoPago MX simulado RECHAZADO (-1) registrado - idTx={} cuenta={} upc={}",
                    guardadaRechazo.getId(), cuenta.getNumeroCuenta(), upc);
            PagoPuntoredResponse respRechazo = construirRespuestaPagoMx(
                    guardadaRechazo, request, cuenta, saldoAnterior, saldoAnterior,
                    monto, idTxRechazo, authRechazo, trace, "-1", msgRechazo,
                    ESTADO_RECHAZADA, true, PROVEEDOR_GESTOPAGO_SIMULADO, ticketRechazo, leyenda);
            respRechazo.setRespuestaRealProveedor(rawXmlOficialPrevio);
            return respRechazo;
        }

        BigDecimal saldoNuevo = limpiarMonto(saldoAnterior.subtract(monto));
        cuenta.setSaldo(saldoNuevo);
        cuentaRepository.save(cuenta);

        String authCode = String.format("AUT%06d", random.nextInt(1_000_000));
        String idTxProveedor = "GPSIM-" + trace;
        String pinDigital = OP_PIN.equals(tipoOp)
                ? String.format("GP%04d-%04d-%04d", random.nextInt(10_000), random.nextInt(10_000), random.nextInt(10_000))
                : null;
        if (OP_PIN.equals(tipoOp) && tieneTexto(leyenda)) {
            leyenda = "PIN digital listo para canje en el portal oficial del proveedor. " + leyenda;
        }

        TicketData ticket = construirTicketGestoPagoMx(
                request, tipoOp, trace, upc, authCode, monto, pinDigital, leyenda, true, true, mensajeDetalle);
        TransaccionPago tx = construirEntidadTransaccion(
                request, cuenta, tipoOp, trace, monto, idTxProveedor, authCode,
                "01", mensajeDetalle, ESTADO_EXITOSA, ticket);
        tx.setProveedor(PROVEEDOR_GESTOPAGO_SIMULADO);
        tx.setSenTxCifrado("GESTOPAGO_SIMULADO:" + trace);
        tx.setUpc(upc);
        TransaccionPago guardada = transaccionPagoRepository.save(tx);

        log.info("Pago GestoPago MX simulado ACEPTADO (1) registrado - idTx={} cuenta={} monto={} upc={}",
                guardada.getId(), cuenta.getNumeroCuenta(), monto, upc);
        PagoPuntoredResponse resp = construirRespuestaPagoMx(
                guardada, request, cuenta, saldoAnterior, saldoNuevo,
                monto, idTxProveedor, authCode, trace, "01", mensajeDetalle,
                ESTADO_EXITOSA, true, PROVEEDOR_GESTOPAGO_SIMULADO, ticket, leyenda);
        resp.setPinContenido(pinDigital);
        resp.setRespuestaRealProveedor(rawXmlOficialPrevio);
        return resp;
    }

    private PagoPuntoredResponse construirRespuestaPagoMx(
            TransaccionPago guardada,
            PagoPuntoredRequest request,
            Cuenta cuenta,
            BigDecimal saldoAnterior,
            BigDecimal saldoNuevo,
            BigDecimal monto,
            String idTxProveedor,
            String authCode,
            String trace,
            String codigoProveedor,
            String mensajeProveedor,
            String estado,
            boolean simulada,
            String proveedor,
            TicketData ticket,
            String leyenda) {
        boolean exitosa = ESTADO_EXITOSA.equals(estado);
        PagoPuntoredResponse response = new PagoPuntoredResponse();
        response.setCodigo(exitosa ? 0 : MensajeError.PUNTORED_PAGO_RECHAZADO.getCodigo());
        response.setMensaje(mensajeProveedor);
        response.setEstado(estado);
        response.setTransaccionConfirmada(exitosa);
        response.setSimulada(simulada);
        response.setProveedor(proveedor);
        response.setIdTransaccionLocal(guardada.getId());
        response.setIdTransaccionProveedor(idTxProveedor);
        response.setCodigoAutorizacion(authCode);
        response.setUpc(guardada.getUpc());
        response.setIndicadorResultado(exitosa ? 1 : -1);
        response.setLeyenda(leyenda);
        response.setTrace(trace);
        response.setCodigoRespuestaProveedor(codigoProveedor);
        response.setMensajeProveedor(mensajeProveedor);
        response.setNumeroCuenta(cuenta.getNumeroCuenta());
        response.setNombreServicio(request.getNombreServicio());
        response.setNombreProducto(request.getNombreProducto());
        response.setCategoria(request.getCategoria());
        response.setLogoUrl(request.getLogoUrl());
        response.setReferencia1(request.getReferencia1().trim());
        response.setReferencia2(request.getReferencia2());
        response.setMonto(monto);
        response.setSaldoAnterior(saldoAnterior);
        response.setSaldoNuevo(saldoNuevo);
        response.setTicket(ticket);
        response.setFechaRegistro(guardada.getFechaRegistro());
        return response;
    }

    private TicketData construirTicketGestoPagoMx(
            PagoPuntoredRequest req,
            String tipoOp,
            String trace,
            String upc,
            String authCode,
            BigDecimal monto,
            String pinDigital,
            String legend,
            boolean simulado,
            boolean aceptada,
            String mensajeResultado) {
        TicketData ticket = new TicketData();
        String indicadorStr = aceptada ? "1" : "-1";
        String estadoDesc = aceptada ? "Operación Aceptada" : "Operación Rechazada";
        String nombreProd = tieneTexto(req.getNombreProducto()) ? req.getNombreProducto().trim() : req.getNombreServicio();

        ticket.setEncabezado(simulado
                ? "GESTOPAGO / PUNTORED MÉXICO • RESPALDO SIMULADO"
                : "GESTOPAGO / PUNTORED MÉXICO • COMPROBANTE OFICIAL");
        ticket.setTitulo(aceptada
                ? (simulado ? "OPERACIÓN ACEPTADA • SIMULACIÓN (1)" : "OPERACIÓN ACEPTADA • OFICIAL (1)")
                : (simulado ? "OPERACIÓN RECHAZADA • SIMULACIÓN (-1)" : "OPERACIÓN RECHAZADA • OFICIAL (-1)"));
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("Producto", nombreProd);
        cuerpo.put("Servicio", req.getNombreServicio());
        cuerpo.put("Operación", tipoOp);
        cuerpo.put("Estado", estadoDesc);
        cuerpo.put("Resultado (-1 / 1)", indicadorStr);
        cuerpo.put("UPC", upc);
        cuerpo.put("Referencia / Línea", req.getReferencia1().trim());
        cuerpo.put("Importe", "$" + monto + " MXN");
        cuerpo.put("Autorización / Folio", tieneTexto(authCode) ? authCode : indicadorStr);
        cuerpo.put("Trace", trace);
        if (!aceptada && tieneTexto(mensajeResultado)) {
            cuerpo.put("Motivo", mensajeResultado);
        }
        if (aceptada && tieneTexto(pinDigital)) {
            cuerpo.put("PIN Digital", pinDigital);
        }
        if (tieneTexto(legend)) {
            cuerpo.put("Leyenda / Quejas y Apelaciones", legend);
        }
        cuerpo.put("Modalidad", simulado ? "SIMULACIÓN / RESPALDO AUTOMÁTICO" : "GESTOPAGO OFICIAL");
        ticket.setCuerpo(cuerpo);
        ticket.setPiePagina(tieneTexto(legend)
                ? legend
                : (aceptada
                        ? "Conserva este comprobante para cualquier aclaración ante el proveedor."
                        : "Operación no aplicada. Para aclaraciones o apelaciones comunícate al soporte indicado."));
        ticket.setLogoUrl(req.getLogoUrl());
        return ticket;
    }

    private String construirUpcGestoPago(String trace) {
        String raw = "GP" + (tieneTexto(trace) ? trace.trim() : "0");
        return raw.substring(0, Math.min(15, raw.length()));
    }

    private String resolverLeyendaProductoGestoPagoMx(PagoPuntoredRequest req, String legendXml) {
        if (tieneTexto(legendXml)) {
            return InputSanitizer.limpiarTextoSeguro(legendXml, 500);
        }
        int idProd = parseEnteroSeguro(req.getCodigoProducto());
        int idServ = parseEnteroSeguro(tieneTexto(req.getIdConvenio()) ? req.getIdConvenio() : req.getCodigoProveedor());
        if (productoRepository != null && idProd > 0 && idServ > 0) {
            try {
                Optional<Producto> prodOpt = productoRepository
                        .findFirstByIdProductoAndIdServicioOrderByFechaActualizacionDesc(idProd, idServ);
                if (prodOpt.isPresent() && tieneTexto(prodOpt.get().getDescripcion())) {
                    String desc = prodOpt.get().getDescripcion().trim();
                    String lower = desc.toLowerCase(Locale.ROOT);
                    if (lower.contains("800") || lower.contains("queja") || lower.contains("aclar")
                            || lower.contains("apelac") || lower.contains("tel")) {
                        return desc;
                    }
                }
            } catch (Exception ignored) {
            }
        }
        if (tieneTexto(req.getLeyendaProducto())) {
            return InputSanitizer.limpiarTextoSeguro(req.getLeyendaProducto(), 500);
        }
        return GestoPagoMxCatalogoFallback.resolverLeyendaPorServicio(idServ > 0 ? idServ : null, req.getNombreServicio());
    }

    private BigDecimal resolverPrecioProductoGestoPagoMx(
            String codigoProducto,
            String idConvenio,
            String codigoProveedor,
            BigDecimal montoCliente) {
        int idProd = parseEnteroSeguro(codigoProducto);
        int idServ = parseEnteroSeguro(tieneTexto(idConvenio) ? idConvenio : codigoProveedor);
        if (productoRepository != null && idProd > 0 && idServ > 0) {
            try {
                Optional<Producto> prodOpt = productoRepository
                        .findFirstByIdProductoAndIdServicioOrderByFechaActualizacionDesc(idProd, idServ);
                if (prodOpt.isPresent() && tieneTexto(prodOpt.get().getPrecio())) {
                    BigDecimal p = new BigDecimal(prodOpt.get().getPrecio().trim().replace(",", ""));
                    if (p.compareTo(BigDecimal.ZERO) > 0) {
                        return p.setScale(2, RoundingMode.HALF_UP);
                    }
                }
            } catch (Exception ex) {
                log.warn("No se pudo consultar precio en tabla productos para idProducto={} idServicio={}: {}",
                        idProd, idServ, ex.getMessage());
            }
        }
        if (catalogoService != null && tieneTexto(codigoProducto)) {
            BigDecimal desdeCat = resolverPrecioFijoLineaOPin(OP_RECARGA, codigoProducto, codigoProveedor, null);
            if (desdeCat != null && desdeCat.compareTo(BigDecimal.ZERO) > 0) {
                return desdeCat;
            }
            desdeCat = resolverPrecioFijoLineaOPin(OP_PAQUETE, codigoProducto, codigoProveedor, null);
            if (desdeCat != null && desdeCat.compareTo(BigDecimal.ZERO) > 0) {
                return desdeCat;
            }
            desdeCat = resolverPrecioFijoLineaOPin(OP_PIN, codigoProducto, codigoProveedor, null);
            if (desdeCat != null && desdeCat.compareTo(BigDecimal.ZERO) > 0) {
                return desdeCat;
            }
        }
        return montoCliente != null && montoCliente.compareTo(BigDecimal.ZERO) > 0
                ? montoCliente.setScale(2, RoundingMode.HALF_UP) : null;
    }

    private String obtenerTokenGestoPago() {
        if (gestoPagoTokenService == null) {
            return null;
        }
        Optional<GestoPagoToken> tokOpt = gestoPagoTokenService.obtenerTokenActual();
        if (tokOpt.isEmpty()) {
            gestoPagoTokenService.renovarToken();
            tokOpt = gestoPagoTokenService.obtenerTokenActual();
        }
        return tokOpt.map(GestoPagoToken::getToken).orElse(null);
    }

    private boolean esBloqueoIpOErrorTecnicoGestoPago(String codigo, String texto) {
        if ("05".equals(codigo) || "55".equals(codigo) || "82".equals(codigo) || "99".equals(codigo) || !tieneTexto(codigo)) {
            return true;
        }
        if (texto == null) {
            return false;
        }
        String lower = texto.toLowerCase(Locale.ROOT);
        return lower.contains("origen valido")
                || lower.contains("validips")
                || lower.contains("isvalid=false")
                || lower.contains("validationcompleted=false")
                || lower.contains("ip no autorizada");
    }

    private GestoPagoXmlResultado parsearXmlGestoPago(String xml) {
        if (!tieneTexto(xml)) {
            return new GestoPagoXmlResultado("99", "Respuesta vacia de GestoPago", null, null, null, null, null);
        }
        try {
            JSONObject json = XML.toJSONObject(xml);
            JSONObject resp = json.optJSONObject("RESPONSE");
            if (resp == null) {
                return new GestoPagoXmlResultado("99", "XML sin nodo RESPONSE", null, null, null, null, null);
            }
            JSONObject msg = resp.optJSONObject("MENSAJE");
            String codRaw = msg != null && msg.has("CODIGO") ? String.valueOf(msg.opt("CODIGO")).trim() : "99";
            if (codRaw.length() == 1 && Character.isDigit(codRaw.charAt(0))) {
                codRaw = "0" + codRaw;
            }
            String texto = msg != null ? msg.optString("TEXTO", "") : "";
            String idTx = resp.has("ID_TX") ? String.valueOf(resp.opt("ID_TX")) : null;
            String numAut = resp.has("NUM_AUTORIZACION") ? String.valueOf(resp.opt("NUM_AUTORIZACION")) : null;
            String pin = msg != null && msg.has("PIN") ? String.valueOf(msg.opt("PIN")) : (resp.has("PIN") ? String.valueOf(resp.opt("PIN")) : null);
            String legend = msg != null && msg.has("legend")
                    ? String.valueOf(msg.opt("legend"))
                    : (msg != null && msg.has("LEYENDA")
                            ? String.valueOf(msg.opt("LEYENDA"))
                            : (resp.has("legend")
                                    ? String.valueOf(resp.opt("legend"))
                                    : (resp.has("LEYENDA") ? String.valueOf(resp.opt("LEYENDA")) : null)));
            BigDecimal saldo = null;
            Object saldoObj = msg != null && msg.has("SALDO") ? msg.opt("SALDO") : resp.opt("SALDO");
            if (saldoObj != null && !String.valueOf(saldoObj).isBlank()) {
                try {
                    saldo = new BigDecimal(String.valueOf(saldoObj).trim().replace(",", ""));
                } catch (Exception ignored) {
                    saldo = null;
                }
            }
            return new GestoPagoXmlResultado(codRaw, texto, idTx, numAut, pin, legend, saldo);
        } catch (Exception ex) {
            return new GestoPagoXmlResultado("99", "Error leyendo XML de GestoPago", null, null, null, null, null);
        }
    }

    private record GestoPagoXmlResultado(
            String codigo,
            String texto,
            String idTx,
            String numAutorizacion,
            String pin,
            String legend,
            BigDecimal saldo
    ) {
    }

    private boolean reverificarEstadoEnPuntored(TransaccionPago tx) {
        if (tx.getProveedor() != null && tx.getProveedor().toUpperCase(Locale.ROOT).contains("SIMULADO")) {
            return false;
        }
        if (PROVEEDOR_GESTOPAGO.equalsIgnoreCase(tx.getProveedor())) {
            return false;
        }
        PuntoredHttpResult statusRes;
        if (tieneTexto(tx.getIdTxGestoPago())) {
            statusRes = postAutenticado("/query/transaction-status", Map.of(
                    CAMPO_POS, properties.getPointOfSale(),
                    "transactionId", parseEnteroSeguro(tx.getIdTxGestoPago())
            ));
        } else if (tieneTexto(tx.getTrace())) {
            statusRes = postAutenticado("/query/transaction-status-trace", Map.of(
                    CAMPO_POS, properties.getPointOfSale(),
                    CAMPO_TRACE, parseEnteroSeguro(tx.getTrace())
            ));
        } else {
            return false;
        }

        if (!statusRes.esTransaccionExitosa() || statusRes.body() == null) {
            return false;
        }

        JsonNode dataNode = statusRes.body().path(CAMPO_DATA);
        JsonNode item = dataNode.isArray() && !dataNode.isEmpty() ? dataNode.get(0) : dataNode;
        String statusRemoto = textoOpcional(item.path("status"));
        if (!tieneTexto(statusRemoto)) {
            return false;
        }

        String nuevoEstado = interpretarEstadoRemoto(statusRemoto);
        if (nuevoEstado.equalsIgnoreCase(tx.getEstado())) {
            return false;
        }

        String idTxRemoto = textoOpcional(item.path("transactionId"));
        if (tieneTexto(idTxRemoto)) {
            tx.setIdTxGestoPago(idTxRemoto);
        }
        if (ESTADO_EXITOSA.equals(nuevoEstado) && !ESTADO_EXITOSA.equals(tx.getEstado())) {
            Cuenta cuenta = tx.getCuenta();
            BigDecimal saldo = limpiarMonto(cuenta.getSaldo());
            if (saldo.compareTo(tx.getMonto()) < 0) {
                throw new ValidacionException(MensajeError.SALDO_INSUFICIENTE);
            }
            cuenta.setSaldo(limpiarMonto(saldo.subtract(tx.getMonto())));
            cuentaRepository.save(cuenta);
            cargarTicketRemoto(tx);
        }
        tx.setEstado(nuevoEstado);
        tx.setMensajeRespuesta("Estado actualizado desde PuntoRed: " + statusRemoto);
        transaccionPagoRepository.save(tx);
        return true;
    }

    private void cargarTicketRemoto(TransaccionPago tx) {
        if (!tieneTexto(tx.getIdTxGestoPago())) {
            return;
        }
        PuntoredHttpResult ticketRes = postAutenticado("/query/transaction-ticket", Map.of(
                CAMPO_POS, properties.getPointOfSale(),
                "transactionId", parseEnteroSeguro(tx.getIdTxGestoPago())
        ));
        if (ticketRes.esTransaccionExitosa() && ticketRes.body() != null) {
            JsonNode data = ticketRes.body().path(CAMPO_DATA);
            TicketData ticket = extraerTicket(data, tx.getLogoUrl());
            if (ticket != null) {
                tx.setTicketJson(serializarTicket(ticket));
            }
            String auth = textoOpcional(data.path("authorizationCode"));
            if (tieneTexto(auth)) {
                tx.setNumAutorizacion(auth);
            }
        }
    }

    private String interpretarEstadoRemoto(String statusRemoto) {
        String norm = statusRemoto.trim().toUpperCase(Locale.ROOT);
        if (norm.contains("APROB") || norm.contains("EXIT") || "OK".equals(norm)) {
            return ESTADO_EXITOSA;
        }
        if (norm.contains("RECHAZ") || norm.contains("DECLIN") || norm.contains("FALL") || norm.contains("ERROR")) {
            return ESTADO_RECHAZADA;
        }
        return ESTADO_PENDIENTE;
    }

    private TransaccionPago construirEntidadTransaccion(
            PagoPuntoredRequest req,
            Cuenta cuenta,
            String tipoOp,
            String trace,
            BigDecimal monto,
            String idTxProveedor,
            String authCode,
            String codigoResp,
            String mensajeResp,
            String estado,
            TicketData ticket) {
        TransaccionPago tx = new TransaccionPago();
        tx.setCuenta(cuenta);
        tx.setNumeroCuenta(cuenta.getNumeroCuenta());
        tx.setIdServicio(parseEnteroSeguro(tieneTexto(req.getIdConvenio()) ? req.getIdConvenio() : req.getCodigoProveedor()));
        tx.setIdProducto(parseEnteroSeguro(tieneTexto(req.getCodigoProducto()) ? req.getCodigoProducto() : req.getIdPin()));
        tx.setTipoPago(tipoOp);
        tx.setTelefonoReferencia(req.getReferencia1().trim());
        tx.setReferenciaSecundaria(req.getReferencia2());
        tx.setMonto(monto);
        tx.setUpc(tieneTexto(req.getSku()) ? req.getSku() : "0");
        tx.setUnidad(tieneTexto(properties.getTerminal()) ? properties.getTerminal() : "H2H");
        tx.setHoraLocal(LocalDateTime.now(ZoneId.systemDefault()).format(FORMATO_HORA));
        tx.setSenTxCifrado("PUNTORED_H2H_V2:" + trace);
        tx.setIdTxGestoPago(idTxProveedor);
        tx.setNumAutorizacion(authCode);
        tx.setCodigoRespuesta(tieneTexto(codigoResp) ? codigoResp : "N/A");
        tx.setMensajeRespuesta(tieneTexto(mensajeResp) ? mensajeResp : estado);
        tx.setNombreServicio(req.getNombreServicio());
        tx.setNombreProducto(req.getNombreProducto());
        tx.setCategoria(req.getCategoria());
        tx.setLogoUrl(req.getLogoUrl());
        tx.setTrace(trace);
        tx.setEstado(estado);
        tx.setProveedor(PROVEEDOR_PUNTORED);
        tx.setCodigoProductoExterno(req.getCodigoProducto());
        tx.setCodigoConvenioExterno(req.getIdConvenio());
        tx.setTicketJson(serializarTicket(ticket));
        return tx;
    }

    private TokenValidacionPayload verificarTokenValidacion(
            PagoPuntoredRequest request,
            InfoToken infoToken,
            String tipoOp) {
        try {
            String plano = cryptoUtil.descifrar(request.getTokenValidacion());
            TokenValidacionPayload payload = objectMapper.readValue(plano, TokenValidacionPayload.class);
            if (payload.expiraEpoch <= Instant.now().getEpochSecond()) {
                throw new ValidacionException(MensajeError.PUNTORED_REFERENCIA_NO_VALIDADA);
            }
            if (!esAdmin(infoToken) && !infoToken.getClienteId().equals(payload.clienteId)) {
                throw new ValidacionException(MensajeError.ACCESO_DENEGADO);
            }
            if (!tipoOp.equalsIgnoreCase(payload.tipoOperacion)
                    || !request.getReferencia1().trim().equals(payload.referencia1)) {
                throw new ValidacionException(MensajeError.PUNTORED_REFERENCIA_NO_VALIDADA);
            }
            validarReglasMonto(request.getMonto(), payload);
            return payload;
        } catch (ValidacionException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ValidacionException(MensajeError.PUNTORED_REFERENCIA_NO_VALIDADA);
        }
    }

    private void validarReglasMonto(BigDecimal monto, TokenValidacionPayload payload) {
        if (Boolean.FALSE.equals(payload.montoEditable)
                && payload.montoSugerido != null
                && payload.montoSugerido.compareTo(BigDecimal.ZERO) > 0
                && monto.compareTo(payload.montoSugerido) != 0) {
            throw new ValidacionException(
                    MensajeError.PUNTORED_MONTO_INVALIDO,
                    "Debe corresponder exactamente a $" + payload.montoSugerido
            );
        }
        if (payload.montoMinimo != null
                && payload.montoMinimo.compareTo(BigDecimal.ZERO) > 0
                && monto.compareTo(payload.montoMinimo) < 0) {
            throw new ValidacionException(
                    MensajeError.PUNTORED_MONTO_INVALIDO,
                    "Monto minimo permitido: $" + payload.montoMinimo
            );
        }
        if (payload.montoMaximo != null
                && payload.montoMaximo.compareTo(BigDecimal.ZERO) > 0
                && monto.compareTo(payload.montoMaximo) > 0) {
            throw new ValidacionException(
                    MensajeError.PUNTORED_MONTO_INVALIDO,
                    "Monto maximo permitido: $" + payload.montoMaximo
            );
        }
    }

    private Cuenta validarCuentaYPermisos(String numeroCuenta, InfoToken infoToken, BigDecimal monto) {
        Cuenta cuenta = cuentaRepository.findByNumeroCuenta(numeroCuenta)
                .orElseThrow(() -> new ValidacionException(MensajeError.CUENTA_NO_ENCONTRADA));
        Cliente cliente = cuenta.getCliente();
        if (cliente == null) {
            throw new ValidacionException(MensajeError.CLIENTE_NO_ENCONTRADO);
        }
        if (!esAdmin(infoToken) && !cliente.getId().equals(infoToken.getClienteId())) {
            throw new ValidacionException(MensajeError.ACCESO_DENEGADO);
        }
        if (Boolean.FALSE.equals(cliente.getActivo())) {
            throw new ValidacionException(MensajeError.CLIENTE_INACTIVO_COMPRA);
        }
        if (!"ACTIVA".equalsIgnoreCase(cuenta.getEstatus())) {
            throw new ValidacionException(MensajeError.CUENTA_INACTIVA_COMPRA);
        }
        if (limpiarMonto(cuenta.getSaldo()).compareTo(limpiarMonto(monto)) < 0) {
            throw new ValidacionException(MensajeError.SALDO_INSUFICIENTE);
        }
        return cuenta;
    }

    private void validarAutorizacion2fa(PagoPuntoredRequest request, Integer clienteId) {
        String metodo = request.getMetodo2fa() != null
                ? request.getMetodo2fa().trim().toUpperCase(Locale.ROOT)
                : "PIN_CORREO";
        if ("BIOMETRIA_MOVIL".equals(metodo)) {
            if (!Boolean.TRUE.equals(request.getBiometriaVerificada())) {
                throw new ValidacionException(MensajeError.PIN_2FA_NO_SOLICITADO);
            }
            usuarioRepository.findByCliente_Id(clienteId)
                    .orElseThrow(() -> new ValidacionException(MensajeError.CLIENTE_NO_ENCONTRADO));
            return;
        }
        if ("TOTP_AUTHENTICATOR".equals(metodo)) {
            if (!tieneTexto(request.getPin2fa()) || !request.getPin2fa().trim().matches("^[0-9]{6}$")) {
                throw new ValidacionException(MensajeError.TOTP_INVALIDO);
            }
            validarCodigoTotpUsuario(clienteId, request.getPin2fa().trim());
            return;
        }
        if (!tieneTexto(request.getPin2fa()) || !request.getPin2fa().trim().matches("^[0-9]{6}$")) {
            throw new ValidacionException(MensajeError.PIN_2FA_NO_SOLICITADO);
        }
        validarYConsumirPin2fa(clienteId, request.getPin2fa().trim());
    }

    private void validarCodigoTotpUsuario(Integer clienteId, String codigoTotp) {
        Usuario usuario = usuarioRepository.findByCliente_Id(clienteId)
                .orElseThrow(() -> new ValidacionException(MensajeError.CLIENTE_NO_ENCONTRADO));
        if (!Boolean.TRUE.equals(usuario.getTotpActivo())
                || !tieneTexto(usuario.getTotpSecretCifrado())) {
            throw new ValidacionException(MensajeError.TOTP_NO_CONFIGURADO);
        }
        String secreto = cryptoUtil.descifrar(usuario.getTotpSecretCifrado());
        if (!totpUtil.verificarCodigo(secreto, codigoTotp)) {
            throw new ValidacionException(MensajeError.TOTP_INVALIDO);
        }
    }

    private void validarYConsumirPin2fa(Integer clienteId, String pinIngresado) {
        Usuario usuario = usuarioRepository.findByCliente_Id(clienteId)
                .orElseThrow(() -> new ValidacionException(MensajeError.CLIENTE_NO_ENCONTRADO));

        if (usuario.getPin2faHash() == null || usuario.getPin2faExpiracion() == null) {
            throw new ValidacionException(MensajeError.PIN_2FA_NO_SOLICITADO);
        }
        if (LocalDateTime.now(ZoneId.systemDefault()).isAfter(usuario.getPin2faExpiracion())) {
            usuario.setPin2faHash(null);
            usuario.setPin2faExpiracion(null);
            usuarioRepository.save(usuario);
            throw new ValidacionException(MensajeError.PIN_2FA_EXPIRADO);
        }
        if (!hashUtil.sha256(pinIngresado).equals(usuario.getPin2faHash())) {
            throw new ValidacionException(MensajeError.PIN_2FA_INVALIDO);
        }
        usuario.setPin2faHash(null);
        usuario.setPin2faExpiracion(null);
        usuarioRepository.save(usuario);
    }

    private String generarTokenValidacion(
            InfoToken infoToken,
            String tipoOp,
            String objetivoId,
            String ref1,
            String trace,
            BigDecimal sugerido,
            BigDecimal min,
            BigDecimal max,
            boolean editable) {
        try {
            TokenValidacionPayload payload = new TokenValidacionPayload();
            payload.clienteId = infoToken.getClienteId();
            payload.tipoOperacion = tipoOp;
            payload.objetivoId = objetivoId;
            payload.referencia1 = ref1;
            payload.trace = trace;
            payload.montoSugerido = sugerido;
            payload.montoMinimo = min;
            payload.montoMaximo = max;
            payload.montoEditable = editable;
            payload.expiraEpoch = Instant.now().getEpochSecond() + EXPIRACION_TOKEN_VALIDACION_SEGUNDOS;
            return cryptoUtil.cifrar(objectMapper.writeValueAsString(payload));
        } catch (Exception ex) {
            throw new IllegalStateException("No fue posible generar token de validacion de referencia", ex);
        }
    }

    private ValidacionReferenciaResponse construirValidacionFallida(
            String tipoOp,
            String idConvenio,
            String codigoProducto,
            String ref1,
            String ref2,
            String codigoConvenio,
            String mensajeDetalle,
            String trace) {
        ValidacionReferenciaResponse res = new ValidacionReferenciaResponse();
        res.setCodigo(28);
        res.setMensaje(tieneTexto(mensajeDetalle) ? mensajeDetalle : "Referencia no valida para pago");
        res.setReferenciaValida(false);
        res.setTokenValidacion(null);
        res.setTipoOperacion(tipoOp);
        res.setIdConvenio(idConvenio);
        res.setCodigoProducto(codigoProducto);
        res.setReferencia1(ref1);
        res.setReferencia2(ref2);
        res.setCodigoRespuestaConvenio(codigoConvenio);
        res.setMensajeConvenio(res.getMensaje());
        res.setMontoEditable(false);
        res.setTrace(trace);
        return res;
    }

    private HistorialPagoItem mapearHistorialItem(TransaccionPago tx) {
        HistorialPagoItem item = new HistorialPagoItem();
        item.setId(tx.getId());
        item.setNumeroCuenta(tx.getNumeroCuenta());
        item.setProveedor(tieneTexto(tx.getProveedor()) ? tx.getProveedor() : "GESTOPAGO");
        item.setTipoOperacion(tx.getTipoPago());
        item.setNombreServicio(tieneTexto(tx.getNombreServicio()) ? tx.getNombreServicio() : "Servicio #" + tx.getIdServicio());
        item.setNombreProducto(tieneTexto(tx.getNombreProducto()) ? tx.getNombreProducto() : "Producto #" + tx.getIdProducto());
        item.setCategoria(tx.getCategoria());
        item.setLogoUrl(tx.getLogoUrl());
        item.setReferencia1(tx.getTelefonoReferencia());
        item.setReferencia2(tx.getReferenciaSecundaria());
        item.setMonto(tx.getMonto());
        item.setIdTransaccionProveedor(tx.getIdTxGestoPago());
        item.setCodigoAutorizacion(tx.getNumAutorizacion());
        item.setUpc(tx.getUpc());
        item.setTrace(tx.getTrace());
        item.setCodigoRespuesta(tx.getCodigoRespuesta());
        item.setMensajeRespuesta(tx.getMensajeRespuesta());
        String estadoNorm = tieneTexto(tx.getEstado()) ? tx.getEstado() : ESTADO_EXITOSA;
        item.setEstado(estadoNorm);
        item.setIndicadorResultado(ESTADO_EXITOSA.equalsIgnoreCase(estadoNorm) ? 1 : -1);
        TicketData ticketItem = deserializarTicket(tx.getTicketJson());
        item.setTicket(ticketItem);
        if (ticketItem != null && ticketItem.getCuerpo() != null) {
            Object ley = ticketItem.getCuerpo().get("Leyenda / Quejas y Apelaciones");
            if (ley != null && tieneTexto(String.valueOf(ley))) {
                item.setLeyenda(String.valueOf(ley));
            }
        }
        item.setFechaRegistro(tx.getFechaRegistro());
        return item;
    }

    private TicketData extraerTicket(JsonNode data, String fallbackLogo) {
        if (data == null || data.isMissingNode() || !data.has("ticket") || data.path("ticket").isNull()) {
            return null;
        }
        JsonNode t = data.path("ticket");
        TicketData ticket = new TicketData();
        ticket.setEncabezado(textoOpcional(t.path("header")));
        ticket.setTitulo(textoOpcional(t.path("title")));
        ticket.setPiePagina(textoOpcional(t.path("footer")));
        String logoTicket = textoOpcional(t.path("logo"));
        ticket.setLogoUrl(tieneTexto(logoTicket) ? logoTicket : fallbackLogo);
        if (t.has("body") && t.get("body").isObject()) {
            ticket.setCuerpo(objectMapper.convertValue(
                    t.get("body"),
                    new TypeReference<Map<String, Object>>() {}
            ));
        }
        return ticket;
    }

    private String serializarTicket(TicketData ticket) {
        if (ticket == null) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(ticket);
        } catch (Exception ex) {
            return null;
        }
    }

    private TicketData deserializarTicket(String json) {
        if (!tieneTexto(json)) {
            return null;
        }
        try {
            return objectMapper.readValue(json, TicketData.class);
        } catch (Exception ex) {
            return null;
        }
    }

    private PuntoredHttpResult postAutenticado(String path, Object payload) {
        String token = tokenService.obtenerTokenValido();
        PuntoredHttpResult result = apiClient.postJson(path, payload, token);
        if (result.httpStatus() == 401) {
            tokenService.invalidarToken();
            String nuevo = tokenService.renovarToken();
            result = apiClient.postJson(path, payload, nuevo);
        }
        return result;
    }

    private String generarTraceNumerico() {
        long base = Instant.now().toEpochMilli() % 1_000_000_000L;
        int seq = secuenciaTrace.updateAndGet(v -> v >= 99 ? 10 : v + 1);
        int rand = random.nextInt(9);
        return String.format("%09d%02d%d", base, seq, rand);
    }

    private boolean esAdmin(InfoToken infoToken) {
        return infoToken != null && infoToken.getRol() != null && infoToken.getRol().equals(Roles.ADMIN);
    }

    private BigDecimal limpiarMonto(BigDecimal monto) {
        return monto.setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal parseDecimal(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        try {
            String raw = node.asText("").trim();
            return raw.isEmpty() ? null : new BigDecimal(raw);
        } catch (Exception ex) {
            return null;
        }
    }

    private Integer parseEnteroSeguro(String raw) {
        if (!tieneTexto(raw)) {
            return 0;
        }
        try {
            return Integer.valueOf(raw.trim());
        } catch (Exception ex) {
            return 0;
        }
    }

    private void agregarOpcional(Map<String, Object> target, String key, String value) {
        if (tieneTexto(value)) {
            target.put(key, value.trim());
        }
    }

    private String normalizarOperacion(String raw) {
        return raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
    }

    private String textoOpcional(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        String text = node.asText();
        return (text == null || text.isBlank() || "null".equalsIgnoreCase(text.trim())) ? null : text.trim();
    }

    private boolean tieneTexto(String value) {
        return value != null && !value.isBlank();
    }

    public static class TokenValidacionPayload {
        public Integer clienteId;
        public String tipoOperacion;
        public String objetivoId;
        public String referencia1;
        public String trace;
        public BigDecimal montoSugerido;
        public BigDecimal montoMinimo;
        public BigDecimal montoMaximo;
        public Boolean montoEditable;
        public long expiraEpoch;
    }
}
