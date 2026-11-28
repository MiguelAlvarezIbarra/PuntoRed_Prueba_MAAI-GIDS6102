package com.proyecto.servicios.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.proyecto.servicios.client.GestoPagoServiceClient;
import com.proyecto.servicios.client.PuntoredApiClient;
import com.proyecto.servicios.client.PuntoredHttpResult;
import com.proyecto.servicios.config.PuntoredProperties;
import com.proyecto.servicios.config.SeguridadGuard;
import com.proyecto.servicios.config.SeguridadGuard.InfoToken;
import com.proyecto.servicios.controller.CatalogoController;
import com.proyecto.servicios.controller.CuentaUsuarioController;
import com.proyecto.servicios.controller.PuntoredPagoController;
import com.proyecto.servicios.entity.CatalogoPuntoredCache;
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
import com.proyecto.servicios.model.puntored.HistorialPagosRequest;
import com.proyecto.servicios.model.puntored.HistorialPagosResponse;
import com.proyecto.servicios.model.puntored.PagoPuntoredRequest;
import com.proyecto.servicios.model.puntored.PagoPuntoredResponse;
import com.proyecto.servicios.model.puntored.ValidacionReferenciaResponse;
import com.proyecto.servicios.model.puntored.ValidarReferenciaRequest;
import com.proyecto.servicios.repositorys.CatalogoPuntoredCacheRepository;
import com.proyecto.servicios.repositorys.ProductoRepository;
import com.proyecto.servicios.repositorys.sf.CuentaRepository;
import com.proyecto.servicios.repositorys.sf.TransaccionPagoRepository;
import com.proyecto.servicios.repositorys.sf.UsuarioRepository;
import com.proyecto.servicios.service.Impl.PuntoredCatalogoServiceImpl;
import com.proyecto.servicios.service.Impl.PuntoredPagoServiceImpl;
import com.proyecto.servicios.service.Impl.PuntoredTokenServiceImpl;
import com.proyecto.servicios.util.CryptoUtil;
import com.proyecto.servicios.util.GestoPagoCryptoUtil;
import com.proyecto.servicios.util.HashUtil;
import com.proyecto.servicios.util.Roles;
import feign.FeignException;
import feign.Request;
import feign.RequestTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PuntoredServicesTest {

    private static final String TEST_AES_KEY = "u/EC0kzidACsyNCTbbea/7Wj1t86k5i3Qrhu5HYxCMM=";
    private static final String CUENTA_18 = "123456789012345678";
    private static final String PIN_2FA = "482910";

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final CryptoUtil cryptoUtil = new CryptoUtil(TEST_AES_KEY);
    private final HashUtil hashUtil = new HashUtil();

    private PuntoredProperties properties;

    @Mock
    private PuntoredApiClient apiClient;

    @Mock
    private PuntoredTokenService tokenService;

    @Mock
    private CuentaRepository cuentaRepository;

    @Mock
    private UsuarioRepository usuarioRepository;

    @Mock
    private TransaccionPagoRepository transaccionPagoRepository;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    private PuntoredCatalogoServiceImpl catalogoService;
    private PuntoredPagoServiceImpl pagoService;

    @BeforeEach
    void setUp() {
        properties = new PuntoredProperties();
        properties.setUrl("https://services.preprodcxr.co/puntored/api/v1");
        properties.setCommerce("539998");
        properties.setPointOfSale(271826);
        properties.setTerminal("383149");
        properties.setUsername("PRUEBACONEXRED");
        properties.setPassword("hash-password");
        properties.setTransactionalPassword("123456");

        lenient().when(tokenService.obtenerTokenValido()).thenReturn("puntored-jwt");
        lenient().when(tokenService.renovarToken()).thenReturn("puntored-jwt-refreshed");

        catalogoService = new PuntoredCatalogoServiceImpl(
                tokenService, apiClient, properties, objectMapper, redisTemplate, 3600L);
        pagoService = new PuntoredPagoServiceImpl(
                tokenService,
                apiClient,
                properties,
                cuentaRepository,
                usuarioRepository,
                transaccionPagoRepository,
                cryptoUtil,
                hashUtil,
                objectMapper
        );
    }

    @Test
    void apiClient_manejaExito404YTimeoutCorrectamente() {
        RestTemplate restTemplate = mock(RestTemplate.class);
        PuntoredApiClient clientReal = new PuntoredApiClient(properties, objectMapper, restTemplate);

        when(restTemplate.exchange(anyString(), eq(HttpMethod.POST), any(HttpEntity.class), eq(String.class)))
                .thenReturn(ResponseEntity.ok("{\"state\":true,\"code\":\"00\",\"message\":\"OK\",\"data\":{\"balance\":\"100\"}}"))
                .thenThrow(HttpClientErrorException.create(
                        HttpStatus.NOT_FOUND,
                        "Not Found",
                        null,
                        "{\"state\":false,\"code\":\"HE04\",\"message\":\"Factura invalida\"}".getBytes(StandardCharsets.UTF_8),
                        StandardCharsets.UTF_8))
                .thenThrow(new ResourceAccessException("Read timed out", new SocketTimeoutException("timed out")));

        PuntoredHttpResult ok = clientReal.postJson("/query/balance-commerce", java.util.Map.of(), "tok");
        assertThat(ok.esTransaccionExitosa()).isTrue();
        assertThat(ok.obtenerCodigo()).isEqualTo("00");

        PuntoredHttpResult notFound = clientReal.postJson("/payment-collection/check-agreement", java.util.Map.of(), "tok");
        assertThat(notFound.esTransaccionExitosa()).isFalse();
        assertThat(notFound.esEstadoIncierto()).isFalse();
        assertThat(notFound.obtenerCodigo()).isEqualTo("HE04");

        PuntoredHttpResult timeout = clientReal.postJson("/recharge/buy", java.util.Map.of(), "tok");
        assertThat(timeout.esEstadoIncierto()).isTrue();
        assertThat(timeout.timedOut()).isTrue();
        assertThat(timeout.obtenerCodigo()).isEqualTo("TIMEOUT");
    }

    @Test
    void tokenService_cacheaYRenuevaTokenCorrectamente() throws Exception {
        PuntoredTokenServiceImpl impl = new PuntoredTokenServiceImpl(apiClient, properties);
        when(apiClient.postJson(eq("/auth"), any(), eq(null)))
                .thenReturn(okResult("{\"state\":true,\"code\":\"00\",\"message\":\"OK\",\"data\":{\"token\":\"tk-1\",\"expiration\":\"2099-01-01T00:00:00Z\"}}"));

        assertThat(impl.obtenerTokenValido()).isEqualTo("tk-1");
        assertThat(impl.obtenerTokenValido()).isEqualTo("tk-1");
        impl.invalidarToken();
        assertThat(impl.renovarToken()).isEqualTo("tk-1");

        PuntoredProperties vacias = new PuntoredProperties();
        PuntoredTokenServiceImpl sinConfig = new PuntoredTokenServiceImpl(apiClient, vacias);
        sinConfig.renovarPeriodicamente();
        assertThatThrownBy(sinConfig::obtenerTokenValido)
                .isInstanceOf(ValidacionException.class)
                .extracting("codigo").isEqualTo(MensajeError.PUNTORED_CONFIG_FALTANTE.getCodigo());
    }

    @Test
    void catalogoService_cargaModulosYFiltraConLogosReales() throws Exception {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(anyString())).thenReturn(null);

        when(apiClient.postJson(eq("/query/balance-commerce"), any(), anyString()))
                .thenReturn(okResult("{\"state\":true,\"code\":\"00\",\"data\":{\"balance\":\"3626567.87\"}}"));
        when(apiClient.postJson(eq("/recharge/find-suppliers"), any(), anyString()))
                .thenReturn(okResult("{\"state\":true,\"code\":\"00\",\"data\":{\"suppliers\":[{\"supplierCode\":\"737\",\"supplierDescription\":\"CLARO\",\"supplierLogo\":\"https://cdn.example/claro.webp\"}]}}"));
        when(apiClient.postJson(eq("/package/find-data-packages"), any(), anyString()))
                .thenReturn(okResult("{\"state\":true,\"code\":\"00\",\"data\":{\"dataPackages\":[{\"supplier\":{\"supplierCode\":\"1\",\"supplierDescription\":\"TIGO\",\"supplierLogo\":\"https://cdn.example/tigo.webp\"},\"categories\":[{\"category\":{\"categoryCode\":\"2\",\"categoryDescription\":\"DATOS\"},\"packages\":[{\"productCode\":\"99\",\"sku\":\"SKU1\",\"amount\":6000,\"description\":\"2GB Navegacion\",\"completeName\":\"Paquete 2GB\",\"validity\":\"7 dias\"}]}]}]}}"));
        when(apiClient.postJson(eq("/payment-collection/v2/find-agreements-for-point-sale"), any(), anyString()))
                .thenReturn(okResult("{\"state\":true,\"code\":\"00\",\"data\":{\"agreements\":[{\"agreementId\":\"501\",\"agreementName\":\"BANCOLOMBIA\",\"productCode\":\"482\",\"bankName\":\"Bancolombia\",\"reference1Description\":\"Cuenta\"}]}}"));
        when(apiClient.postJson(eq("/payment-collection/find-categories"), any(), anyString()))
                .thenReturn(okResult("{\"state\":true,\"code\":\"00\",\"data\":{\"agreementsCategories\":[{\"categoryId\":6,\"categoryName\":\"Servicios Publicos\",\"categoryLogoName\":\"servicios\"}]}}"));
        when(apiClient.postJson(eq("/payment-collection/find-agreements-by-category"), any(), anyString()))
                .thenReturn(okResult("{\"state\":true,\"code\":\"00\",\"data\":{\"agreements\":[{\"agreementId\":100,\"agreementName\":\"EPM ENERGIA\",\"reference1Description\":\"Contrato\",\"reference2Description\":null,\"bankName\":\"EPM\",\"agreementType\":1}]}}"));
        when(apiClient.postJson(eq("/pin/find-categories"), any(), anyString()))
                .thenReturn(okResult("{\"state\":true,\"code\":\"00\",\"data\":[{\"categoryId\":2,\"categoryName\":\"STREAMING\",\"categoryImage\":\"https://cdn.example/str.webp\"}]}}"));
        when(apiClient.postJson(eq("/pin/find-types-categories"), any(), anyString()))
                .thenReturn(okResult("{\"state\":true,\"code\":\"00\",\"data\":[{\"typeIdCategory\":10,\"typeNameCategory\":\"SPOTIFY\",\"typeImageCategory\":\"https://cdn.example/sp.webp\"}]}}"));
        when(apiClient.postJson(eq("/pin/find-sub-categories"), any(), anyString()))
                .thenReturn(okResult("{\"state\":true,\"code\":\"00\",\"data\":[{\"subCategoryId\":15,\"subCategoryDescription\":\"SPOTIFY PREMIUM\"}]}}"));
        when(apiClient.postJson(eq("/pin/consult"), any(), anyString()))
                .thenReturn(okResult("{\"state\":true,\"code\":\"00\",\"data\":[{\"pinId\":\"3\",\"sku\":\"SKU-SP\",\"productCode\":\"571\",\"supplierCode\":\"108\",\"name\":\"SPOTIFY 1 MES\",\"summary\":\"Plan individual\",\"amount\":16900}]}}"));

        CatalogoServiciosResponse completo = catalogoService.consultarCatalogo(new CatalogoBusquedaRequest());
        assertThat(completo.getFuenteDatos()).isEqualTo("PUNTORED_H2H_V2");
        assertThat(completo.getSaldoComercio()).isEqualTo("3626567.87");
        assertThat(completo.getServicios()).hasSize(5);
        assertThat(completo.getServicios())
                .anySatisfy(s -> {
                    assertThat(s.getTipoOperacion()).isEqualTo("PIN");
                    assertThat(s.getLogoUrl()).isEqualTo("https://cdn.example/sp.webp");
                });

        CatalogoBusquedaRequest filtro = new CatalogoBusquedaRequest();
        filtro.setTipoOperacion("RECAUDO");
        filtro.setTexto("EPM");
        CatalogoServiciosResponse filtrado = catalogoService.consultarCatalogo(filtro);
        assertThat(filtrado.getFuenteDatos()).isEqualTo("CACHE_MEMORIA");
        assertThat(filtrado.getServicios()).hasSize(1);
        assertThat(filtrado.getServicios().get(0).getNombreServicio()).isEqualTo("EPM ENERGIA");
    }

    @Test
    void validarReferencia_bloqueaFormatoInvalidoYHabilitaConvenioValido() throws Exception {
        InfoToken user = new InfoToken(7, Roles.USUARIO_NORMAL);

        ValidarReferenciaRequest telMal = new ValidarReferenciaRequest();
        telMal.setTipoOperacion("RECARGA");
        telMal.setCodigoProducto("737");
        telMal.setReferencia1("12345");
        ValidacionReferenciaResponse failTel = pagoService.validarReferencia(telMal, user);
        assertThat(failTel.getReferenciaValida()).isFalse();
        assertThat(failTel.getTokenValidacion()).isNull();

        ValidarReferenciaRequest recaudoReq = new ValidarReferenciaRequest();
        recaudoReq.setTipoOperacion("RECAUDO_V2");
        recaudoReq.setIdConvenio("501");
        recaudoReq.setCodigoProducto("482");
        recaudoReq.setReferencia1("REF998877");

        when(apiClient.postJson(eq("/payment-collection/v2/check-agreement"), any(), anyString()))
                .thenReturn(okResult("{\"state\":true,\"code\":\"00\",\"message\":\"OK\",\"data\":[{\"codeRecord\":\"REC1\",\"descriptionRecord\":\"Factura Energia\",\"amount\":45000,\"typeAmount\":1,\"minAmount\":45000,\"maxAmount\":45000}]}"));

        ValidacionReferenciaResponse okRec = pagoService.validarReferencia(recaudoReq, user);
        assertThat(okRec.getReferenciaValida()).isTrue();
        assertThat(okRec.getMontoSugerido()).isEqualByComparingTo("45000");
        assertThat(okRec.getMontoEditable()).isFalse();
        assertThat(okRec.getTokenValidacion()).isNotBlank();
    }

    @Test
    void realizarPago_diferenciaExitosaRechazadaYPendienteConSeguridad() throws Exception {
        InfoToken owner = new InfoToken(7, Roles.USUARIO_NORMAL);
        Cuenta cuenta = crearCuentaConSaldo(7, new BigDecimal("100000.00"));
        Usuario usuario = crearUsuarioConPin(PIN_2FA);

        when(cuentaRepository.findByNumeroCuenta(CUENTA_18)).thenReturn(Optional.of(cuenta));
        when(usuarioRepository.findByCliente_Id(7)).thenReturn(Optional.of(usuario));
        when(transaccionPagoRepository.save(any(TransaccionPago.class))).thenAnswer(inv -> {
            TransaccionPago tx = inv.getArgument(0);
            tx.setId(55);
            tx.setFechaRegistro(LocalDateTime.now(ZoneId.systemDefault()));
            return tx;
        });

        ValidarReferenciaRequest valReq = new ValidarReferenciaRequest();
        valReq.setTipoOperacion("RECARGA");
        valReq.setCodigoProducto("737");
        valReq.setReferencia1("3001234567");
        ValidacionReferenciaResponse valRes = pagoService.validarReferencia(valReq, owner);

        // 1. Timeout / NO_CONFIRMADA -> NO descuenta saldo
        PagoPuntoredRequest reqPago = construirPagoRequest(valRes, new BigDecimal("10000.00"));
        when(apiClient.postJson(eq("/recharge/buy"), any(), anyString()))
                .thenReturn(new PuntoredHttpResult(504, true, false, null, null));

        PagoPuntoredResponse noConf = pagoService.realizarPago(reqPago, owner);
        assertThat(noConf.getEstado()).isEqualTo("NO_CONFIRMADA");
        assertThat(noConf.getTransaccionConfirmada()).isFalse();
        assertThat(noConf.getSaldoNuevo()).isEqualByComparingTo("100000.00");

        // Regenerar PIN para segundo intento -> RECHAZADA -> NO descuenta saldo
        usuario = crearUsuarioConPin(PIN_2FA);
        when(usuarioRepository.findByCliente_Id(7)).thenReturn(Optional.of(usuario));
        when(apiClient.postJson(eq("/recharge/buy"), any(), anyString()))
                .thenReturn(new PuntoredHttpResult(400, false, false,
                        objectMapper.readTree("{\"state\":false,\"code\":\"HE11\",\"message\":\"Sin cupo\"}"), ""));

        PagoPuntoredResponse rechazada = pagoService.realizarPago(reqPago, owner);
        assertThat(rechazada.getEstado()).isEqualTo("RECHAZADA");
        assertThat(rechazada.getTransaccionConfirmada()).isFalse();
        assertThat(rechazada.getSaldoNuevo()).isEqualByComparingTo("100000.00");

        // Tercer intento -> EXITOSA -> SI descuenta saldo y entrega tirilla
        usuario = crearUsuarioConPin(PIN_2FA);
        when(usuarioRepository.findByCliente_Id(7)).thenReturn(Optional.of(usuario));
        when(apiClient.postJson(eq("/recharge/buy"), any(), anyString()))
                .thenReturn(okResult("{\"state\":true,\"code\":\"00\",\"message\":\"Exitoso\",\"data\":{\"transactionId\":\"998877\",\"authorizationCode\":\"AUT123\",\"trace\":\"" + valRes.getTrace() + "\",\"message\":\"[00] - OK\",\"ticket\":{\"header\":\"PUNTORED\",\"title\":\"RECIBO\",\"body\":{\"Valor\":\"$10.000\"},\"footer\":\"Gracias\",\"logo\":\"https://cdn.example/claro.webp\"}}}"));

        PagoPuntoredResponse exitosa = pagoService.realizarPago(reqPago, owner);
        assertThat(exitosa.getEstado()).isEqualTo("EXITOSA");
        assertThat(exitosa.getTransaccionConfirmada()).isTrue();
        assertThat(exitosa.getIdTransaccionProveedor()).isEqualTo("998877");
        assertThat(exitosa.getSaldoNuevo()).isEqualByComparingTo("90000.00");
        assertThat(exitosa.getTicket().getTitulo()).isEqualTo("RECIBO");

        // Acceso denegado a otro cliente
        InfoToken intruso = new InfoToken(999, Roles.USUARIO_NORMAL);
        assertThatThrownBy(() -> pagoService.realizarPago(reqPago, intruso))
                .isInstanceOf(ValidacionException.class)
                .extracting("codigo").isEqualTo(MensajeError.ACCESO_DENEGADO.getCodigo());
    }

    @Test
    void historialYDetalle_filtraPorUsuarioYReconciliaPendiente() throws Exception {
        InfoToken owner = new InfoToken(7, Roles.USUARIO_NORMAL);
        InfoToken otro = new InfoToken(8, Roles.USUARIO_NORMAL);
        Cuenta cuenta = crearCuentaConSaldo(7, new BigDecimal("50000.00"));

        TransaccionPago pendiente = new TransaccionPago();
        pendiente.setId(10);
        pendiente.setCuenta(cuenta);
        pendiente.setNumeroCuenta(CUENTA_18);
        pendiente.setIdServicio(737);
        pendiente.setIdProducto(737);
        pendiente.setTipoPago("RECARGA");
        pendiente.setTelefonoReferencia("3001234567");
        pendiente.setMonto(new BigDecimal("10000.00"));
        pendiente.setProveedor("PUNTORED");
        pendiente.setNombreServicio("CLARO");
        pendiente.setTrace("1234567890");
        pendiente.setEstado("NO_CONFIRMADA");
        pendiente.setCodigoRespuesta("TIMEOUT");
        pendiente.setMensajeRespuesta("Sin confirmar");
        pendiente.setFechaRegistro(LocalDateTime.now(ZoneId.systemDefault()));

        when(transaccionPagoRepository.findByCuenta_Cliente_IdOrderByFechaRegistroDesc(7))
                .thenReturn(List.of(pendiente));
        HistorialPagosResponse historial = pagoService.consultarHistorial(new HistorialPagosRequest(), owner);
        assertThat(historial.getTotal()).isEqualTo(1);
        verify(transaccionPagoRepository, never()).findAllByOrderByFechaRegistroDesc();

        when(transaccionPagoRepository.findById(10)).thenReturn(Optional.of(pendiente));
        DetallePagoRequest detReq = new DetallePagoRequest();
        detReq.setIdTransaccion(10);
        detReq.setConsultarEstadoProveedor(true);

        assertThatThrownBy(() -> pagoService.consultarDetalleYReverificar(detReq, otro))
                .isInstanceOf(ValidacionException.class)
                .extracting("codigo").isEqualTo(MensajeError.ACCESO_DENEGADO.getCodigo());

        when(apiClient.postJson(eq("/query/transaction-status-trace"), any(), anyString()))
                .thenReturn(okResult("{\"state\":true,\"code\":\"00\",\"data\":[{\"transactionId\":776655,\"status\":\"APROBADA\",\"trace\":\"1234567890\"}]}"));
        when(apiClient.postJson(eq("/query/transaction-ticket"), any(), anyString()))
                .thenReturn(okResult("{\"state\":true,\"code\":\"00\",\"data\":{\"authorizationCode\":\"OK77\",\"ticket\":{\"title\":\"TIRILLA\",\"body\":{\"Valor\":\"$10.000\"}}}}"));

        DetallePagoResponse detalle = pagoService.consultarDetalleYReverificar(detReq, owner);
        assertThat(detalle.getEstadoActualizado()).isTrue();
        assertThat(detalle.getTransaccion().getEstado()).isEqualTo("EXITOSA");
        assertThat(cuenta.getSaldo()).isEqualByComparingTo("40000.00");
    }

    @Test
    void controladoresNuevos_deleganYProtegenCorrectamente() {
        SeguridadGuard guard = mock(SeguridadGuard.class);
        InfoToken user = new InfoToken(7, Roles.USUARIO_NORMAL);
        when(guard.exigirToken("Bearer ok")).thenReturn(user);

        PuntoredCatalogoService catSvc = mock(PuntoredCatalogoService.class);
        when(catSvc.consultarCatalogo(any())).thenReturn(new CatalogoServiciosResponse());
        CatalogoController catCtrl = new CatalogoController(catSvc, guard);
        assertThat(catCtrl.obtenerCatalogoCompleto("Bearer ok").getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(catCtrl.buscarCatalogo("Bearer ok", null).getStatusCode()).isEqualTo(HttpStatus.OK);

        PuntoredPagoService paySvc = mock(PuntoredPagoService.class);
        when(paySvc.validarReferencia(any(), any())).thenReturn(new ValidacionReferenciaResponse());
        when(paySvc.realizarPago(any(), any())).thenReturn(new PagoPuntoredResponse());
        when(paySvc.consultarHistorial(any(), any())).thenReturn(new HistorialPagosResponse());
        when(paySvc.consultarDetalleYReverificar(any(), any())).thenReturn(new DetallePagoResponse());

        PuntoredPagoController payCtrl = new PuntoredPagoController(paySvc, guard);
        assertThat(payCtrl.validarReferencia("Bearer ok", new ValidarReferenciaRequest()).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(payCtrl.realizarPagoPuntored("Bearer ok", new PagoPuntoredRequest()).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(payCtrl.consultarHistorial("Bearer ok", null).getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(payCtrl.consultarDetalle("Bearer ok", new DetallePagoRequest()).getStatusCode()).isEqualTo(HttpStatus.OK);

        when(cuentaRepository.findByCliente_Id(7)).thenReturn(List.of(crearCuentaConSaldo(7, new BigDecimal("25000"))));
        CuentaUsuarioController ctaCtrl = new CuentaUsuarioController(cuentaRepository, guard);
        assertThat(ctaCtrl.obtenerMisCuentas("Bearer ok").getBody().getCuentas()).hasSize(1);
    }

    @Test
    void realizarPago_permiteBiometriaMovilCuandoEstaVerificadaYRechazaSiFalta() throws Exception {
        InfoToken owner = new InfoToken(7, Roles.USUARIO_NORMAL);
        Cuenta cuenta = crearCuentaConSaldo(7, new BigDecimal("50000.00"));
        Usuario usuario = crearUsuarioConPin(PIN_2FA);
        usuario.setPin2faHash(null);
        usuario.setPin2faExpiracion(null);

        when(cuentaRepository.findByNumeroCuenta(CUENTA_18)).thenReturn(Optional.of(cuenta));
        when(usuarioRepository.findByCliente_Id(7)).thenReturn(Optional.of(usuario));
        when(transaccionPagoRepository.save(any(TransaccionPago.class))).thenAnswer(inv -> {
            TransaccionPago tx = inv.getArgument(0);
            tx.setId(88);
            tx.setFechaRegistro(LocalDateTime.now(ZoneId.systemDefault()));
            return tx;
        });

        ValidarReferenciaRequest valReq = new ValidarReferenciaRequest();
        valReq.setTipoOperacion("RECARGA");
        valReq.setCodigoProducto("737");
        valReq.setReferencia1("3001234567");
        ValidacionReferenciaResponse valRes = pagoService.validarReferencia(valReq, owner);

        PagoPuntoredRequest reqSinConfirmar = construirPagoRequest(valRes, new BigDecimal("10000.00"));
        reqSinConfirmar.setPin2fa(null);
        reqSinConfirmar.setMetodo2fa("BIOMETRIA_MOVIL");
        reqSinConfirmar.setBiometriaVerificada(false);
        assertThat(reqSinConfirmar.isAutorizacion2faValida()).isFalse();
        assertThatThrownBy(() -> pagoService.realizarPago(reqSinConfirmar, owner))
                .isInstanceOf(ValidacionException.class)
                .extracting("codigo").isEqualTo(MensajeError.PIN_2FA_NO_SOLICITADO.getCodigo());

        PagoPuntoredRequest reqBiometria = construirPagoRequest(valRes, new BigDecimal("10000.00"));
        reqBiometria.setPin2fa(null);
        reqBiometria.setMetodo2fa("BIOMETRIA_MOVIL");
        reqBiometria.setBiometriaVerificada(true);
        assertThat(reqBiometria.isAutorizacion2faValida()).isTrue();

        when(apiClient.postJson(eq("/recharge/buy"), any(), anyString()))
                .thenReturn(okResult("{\"state\":true,\"code\":\"00\",\"message\":\"Exitoso\",\"data\":{\"transactionId\":\"BIO-1\",\"authorizationCode\":\"AUT-BIO\",\"trace\":\"" + valRes.getTrace() + "\",\"message\":\"OK\"}}"));

        PagoPuntoredResponse resp = pagoService.realizarPago(reqBiometria, owner);
        assertThat(resp.getEstado()).isEqualTo("EXITOSA");
        assertThat(resp.getSaldoNuevo()).isEqualByComparingTo("40000.00");
    }

    @Test
    void realizarPago_simulacionTransparenteDescuentaSaldoYNoLlamaProveedorExterno() {
        InfoToken owner = new InfoToken(7, Roles.USUARIO_NORMAL);
        Cuenta cuenta = crearCuentaConSaldo(7, new BigDecimal("50000.00"));
        Usuario usuario = crearUsuarioConPin(PIN_2FA);

        when(cuentaRepository.findByNumeroCuenta(CUENTA_18)).thenReturn(Optional.of(cuenta));
        when(usuarioRepository.findByCliente_Id(7)).thenReturn(Optional.of(usuario));
        when(transaccionPagoRepository.save(any(TransaccionPago.class))).thenAnswer(inv -> {
            TransaccionPago tx = inv.getArgument(0);
            tx.setId(101);
            tx.setFechaRegistro(LocalDateTime.now(ZoneId.systemDefault()));
            return tx;
        });

        ValidarReferenciaRequest valReq = new ValidarReferenciaRequest();
        valReq.setTipoOperacion("RECARGA");
        valReq.setCodigoProducto("906");
        valReq.setReferencia1("3001234567");
        ValidacionReferenciaResponse valRes = pagoService.validarReferencia(valReq, owner);

        PagoPuntoredRequest reqSim = construirPagoRequest(valRes, new BigDecimal("2000.00"));
        reqSim.setPin2fa(null);
        reqSim.setMetodo2fa("BIOMETRIA_MOVIL");
        reqSim.setBiometriaVerificada(true);
        reqSim.setSimularPago(true);

        PagoPuntoredResponse resp = pagoService.realizarPago(reqSim, owner);
        assertThat(resp.getEstado()).isEqualTo("EXITOSA");
        assertThat(resp.getSimulada()).isTrue();
        assertThat(resp.getProveedor()).isEqualTo("PUNTORED_SIMULADO");
        assertThat(resp.getCodigoAutorizacion()).startsWith("SIM");
        assertThat(resp.getTicket().getTitulo()).contains("SIMULADO");
        assertThat(resp.getSaldoNuevo()).isEqualByComparingTo("48000.00");
        verify(apiClient, never()).postJson(eq("/recharge/buy"), any(), anyString());

        properties.setPermitirSimulacion(false);
        assertThatThrownBy(() -> pagoService.realizarPago(reqSim, owner))
                .isInstanceOf(ValidacionException.class)
                .extracting("codigo").isEqualTo(MensajeError.DATOS_NO_VALIDOS.getCodigo());
        properties.setPermitirSimulacion(true);
    }

    @Test
    void validarReferencia_bloqueaPrecioFijoDePaqueteDesdeCatalogoYMantieneRecargaEditable() {
        InfoToken owner = new InfoToken(7, Roles.USUARIO_NORMAL);
        CatalogoServicioItem pkg = new CatalogoServicioItem();
        pkg.setTipoOperacion("PAQUETE");
        pkg.setCodigoProducto("PKG15");
        pkg.setProveedorCodigo("CLARO");
        pkg.setPrecioSugerido(new BigDecimal("15600.00"));

        CatalogoServiciosResponse catResp = new CatalogoServiciosResponse();
        catResp.setServicios(List.of(pkg));
        PuntoredCatalogoService mockCatalogo = mock(PuntoredCatalogoService.class);
        when(mockCatalogo.consultarCatalogo(any())).thenReturn(catResp);

        PuntoredPagoServiceImpl pagoConCatalogo = new PuntoredPagoServiceImpl(
                tokenService, apiClient, properties, cuentaRepository,
                usuarioRepository, transaccionPagoRepository,
                cryptoUtil, hashUtil, objectMapper, mockCatalogo
        );

        // Paquete: aunque el cliente intente mandar otro montoReferencia, prevalece el precio fijo del catalogo
        ValidarReferenciaRequest pkgReq = new ValidarReferenciaRequest();
        pkgReq.setTipoOperacion("PAQUETE");
        pkgReq.setCodigoProducto("PKG15");
        pkgReq.setCodigoProveedor("CLARO");
        pkgReq.setReferencia1("3001234567");
        pkgReq.setMontoReferencia(new BigDecimal("1000.00"));

        ValidacionReferenciaResponse pkgRes = pagoConCatalogo.validarReferencia(pkgReq, owner);
        assertThat(pkgRes.getReferenciaValida()).isTrue();
        assertThat(pkgRes.getMontoEditable()).isFalse();
        assertThat(pkgRes.getMontoSugerido()).isEqualByComparingTo("15600.00");

        PagoPuntoredRequest alteredPago = construirPagoRequest(pkgRes, new BigDecimal("1000.00"));
        alteredPago.setTipoOperacion("PAQUETE");
        alteredPago.setCodigoProducto("PKG15");
        assertThatThrownBy(() -> pagoConCatalogo.realizarPago(alteredPago, owner))
                .isInstanceOf(ValidacionException.class)
                .extracting("codigo").isEqualTo(MensajeError.PUNTORED_MONTO_INVALIDO.getCodigo());

        // Recarga: sigue siendo editable entre 1,000 y 500,000 aunque traiga montoReferencia sugerido
        ValidarReferenciaRequest recReq = new ValidarReferenciaRequest();
        recReq.setTipoOperacion("RECARGA");
        recReq.setCodigoProducto("737");
        recReq.setReferencia1("3001234567");
        recReq.setMontoReferencia(new BigDecimal("5000.00"));

        ValidacionReferenciaResponse recRes = pagoConCatalogo.validarReferencia(recReq, owner);
        assertThat(recRes.getReferenciaValida()).isTrue();
        assertThat(recRes.getMontoEditable()).isTrue();
        assertThat(recRes.getMontoMinimo()).isEqualByComparingTo("1000.00");
        assertThat(recRes.getMontoMaximo()).isEqualByComparingTo("500000.00");
    }

    @Test
    void catalogoService_usaPersistenciaEnBdYRespaldoAnteCaidaExterna() throws Exception {
        CatalogoPuntoredCacheRepository cacheRepo = mock(CatalogoPuntoredCacheRepository.class);
        CatalogoServicioItem item = new CatalogoServicioItem();
        item.setClaveUnica("RECARGA-737");
        item.setTipoOperacion("RECARGA");
        item.setCategoria("Recargas");
        item.setNombreServicio("CLARO");
        item.setNombreProducto("Recarga CLARO");

        PuntoredCatalogoServiceImpl.CatalogoSnapshot snap = new PuntoredCatalogoServiceImpl.CatalogoSnapshot(
                "PUNTORED_H2H_V2", "1000.00", List.of(), List.of(item), java.util.Map.of()
        );
        CatalogoPuntoredCache vigente = new CatalogoPuntoredCache();
        vigente.setClave("PUNTORED_CATALOGO_V1");
        vigente.setFuenteDatos("PUNTORED_H2H_V2");
        vigente.setTotalServicios(1);
        vigente.setPayloadJson(objectMapper.writeValueAsString(snap));
        vigente.setActualizadoEn(LocalDateTime.now(ZoneId.systemDefault()).minusMinutes(10));

        when(cacheRepo.findById("PUNTORED_CATALOGO_V1")).thenReturn(Optional.of(vigente));

        PuntoredCatalogoServiceImpl conBd = new PuntoredCatalogoServiceImpl(
                tokenService, apiClient, properties, objectMapper, null, cacheRepo, 3600L, 86400L);

        CatalogoServiciosResponse desdeBd = conBd.consultarCatalogo(new CatalogoBusquedaRequest());
        assertThat(desdeBd.getFuenteDatos()).isEqualTo("CACHE_BASE_DATOS");
        assertThat(desdeBd.getServicios()).hasSize(1);
        verify(apiClient, never()).postJson(anyString(), any(), anyString());

        // Si se fuerza recarga y la API externa falla, cae al respaldo guardado en BD
        when(apiClient.postJson(anyString(), any(), anyString()))
                .thenReturn(new PuntoredHttpResult(503, false, true, null, null));

        CatalogoBusquedaRequest forzado = new CatalogoBusquedaRequest();
        forzado.setForzarRecarga(true);
        CatalogoServiciosResponse respaldo = conBd.consultarCatalogo(forzado);
        assertThat(respaldo.getFuenteDatos()).isEqualTo("CACHE_BASE_DATOS_RESPALDO");
        assertThat(respaldo.getServicios()).hasSize(1);
    }

    @Test
    void gestoPagoMx_intentaApiOficialYHaceFallbackSimuladoAnteCodigo05() {
        GestoPagoServiceClient gpClient = mock(GestoPagoServiceClient.class);
        GestoPagoTokenService gpTokenSvc = mock(GestoPagoTokenService.class);
        ProductoRepository prodRepo = mock(ProductoRepository.class);
        GestoPagoCryptoUtil gpCrypto = new GestoPagoCryptoUtil(
                "HPo7OLqB4Fkk4E2yGOtwqw8H5fHR9kNx67OR4g4UdlA=",
                "p5ldmBPdd/9pjC0bDC/nSg=="
        );

        GestoPagoToken gpTok = new GestoPagoToken();
        gpTok.setToken("gp-jwt-ok");
        when(gpTokenSvc.obtenerTokenActual()).thenReturn(Optional.of(gpTok));

        Producto att50 = new Producto();
        att50.setIdProducto(3002);
        att50.setIdServicio(115);
        att50.setNombreServicio("AT&T");
        att50.setNombreProducto("AT&T $50");
        att50.setPrecio("50.00");
        att50.setTipoFront(1);
        att50.setTipoOperacion("RECARGA");
        when(prodRepo.findFirstByIdProductoAndIdServicioOrderByFechaActualizacionDesc(3002, 115))
                .thenReturn(Optional.of(att50));

        String xmlBloqueoIp = "<?xml version='1.0' encoding='UTF-8'?>"
                + "<RESPONSE><NUM_AUTORIZACION>-1</NUM_AUTORIZACION>"
                + "<MENSAJE><CODIGO>05</CODIGO><TEXTO>Origen Valido</TEXTO></MENSAJE></RESPONSE>";
        when(gpClient.sendTx(eq("Bearer gp-jwt-ok"), anyString())).thenReturn(xmlBloqueoIp);
        when(gpClient.verifyReference(eq("Bearer gp-jwt-ok"), anyString())).thenReturn(xmlBloqueoIp);

        PuntoredPagoServiceImpl pagoMx = new PuntoredPagoServiceImpl(
                tokenService, apiClient, properties, cuentaRepository, usuarioRepository,
                transaccionPagoRepository, cryptoUtil, hashUtil, objectMapper, catalogoService,
                gpClient, gpTokenSvc, gpCrypto, prodRepo, "GESTOPAGO_MX", true, 83
        );

        InfoToken owner = new InfoToken(10, Roles.USUARIO_NORMAL);
        Cuenta cuenta = crearCuentaConSaldo(10, new BigDecimal("500.00"));
        Usuario usuario = crearUsuarioConPin(PIN_2FA);
        when(cuentaRepository.findByNumeroCuenta(CUENTA_18)).thenReturn(Optional.of(cuenta));
        when(usuarioRepository.findByCliente_Id(10)).thenReturn(Optional.of(usuario));
        when(transaccionPagoRepository.save(any(TransaccionPago.class))).thenAnswer(inv -> {
            TransaccionPago tx = inv.getArgument(0);
            tx.setId(99);
            return tx;
        });

        // 1. Validacion de recarga AT&T $50 bloquea precio fijo en 50.00 MXN
        ValidarReferenciaRequest valRec = new ValidarReferenciaRequest();
        valRec.setTipoOperacion("RECARGA");
        valRec.setIdConvenio("115");
        valRec.setCodigoProducto("3002");
        valRec.setReferencia1("5512345678");
        ValidacionReferenciaResponse valRes = pagoMx.validarReferencia(valRec, owner);
        assertThat(valRes.getReferenciaValida()).isTrue();
        assertThat(valRes.getMontoEditable()).isFalse();
        assertThat(valRes.getMontoSugerido()).isEqualByComparingTo("50.00");

        // 2. Pago en modo Real intenta sendTx oficial -> recibe CODIGO 05 -> cae a respaldo simulado automaticamente
        PagoPuntoredRequest pagoReq = construirPagoRequest(valRes, new BigDecimal("50.00"));
        pagoReq.setIdConvenio("115");
        pagoReq.setCodigoProducto("3002");
        pagoReq.setNombreServicio("AT&T");
        pagoReq.setNombreProducto("AT&T $50");
        pagoReq.setReferencia1("5512345678");
        pagoReq.setSimularPago(false);

        PagoPuntoredResponse pagoRes = pagoMx.realizarPago(pagoReq, owner);
        assertThat(pagoRes.getEstado()).isEqualTo("EXITOSA");
        assertThat(pagoRes.getSimulada()).isTrue();
        assertThat(pagoRes.getProveedor()).isEqualTo("GESTOPAGO_SIMULADO");
        assertThat(pagoRes.getSaldoNuevo()).isEqualByComparingTo("450.00");
        verify(gpClient).sendTx(eq("Bearer gp-jwt-ok"), anyString());

        // 3. Validacion de Recaudo (CFE) intenta verifyReference oficial -> CODIGO 05 -> respaldo simulado
        ValidarReferenciaRequest valCfe = new ValidarReferenciaRequest();
        valCfe.setTipoOperacion("RECAUDO");
        valCfe.setIdConvenio("166");
        valCfe.setCodigoProducto("597");
        valCfe.setReferencia1("123456789012");
        ValidacionReferenciaResponse cfeRes = pagoMx.validarReferencia(valCfe, owner);
        assertThat(cfeRes.getReferenciaValida()).isTrue();
        assertThat(cfeRes.getMontoSugerido()).isGreaterThan(BigDecimal.ZERO);
        verify(gpClient).verifyReference(eq("Bearer gp-jwt-ok"), anyString());

        // 4. Resiliencia: si la consulta al repositorio falla, no lanza Codigo 99 y usa montoReferencia
        when(prodRepo.findFirstByIdProductoAndIdServicioOrderByFechaActualizacionDesc(3002, 115))
                .thenThrow(new RuntimeException("duplicate rows"));
        valRec.setMontoReferencia(new BigDecimal("50.00"));
        ValidacionReferenciaResponse valResiliente = pagoMx.validarReferencia(valRec, owner);
        assertThat(valResiliente.getCodigo()).isZero();
        assertThat(valResiliente.getReferenciaValida()).isTrue();
        assertThat(valResiliente.getMontoSugerido()).isEqualByComparingTo("50.00");

        // 5. Switch Solo API Real (usarRespaldoSimulado = false): expone la respuesta real 05 sin simular
        ValidarReferenciaRequest valCfeReal = new ValidarReferenciaRequest();
        valCfeReal.setTipoOperacion("RECAUDO");
        valCfeReal.setIdConvenio("166");
        valCfeReal.setCodigoProducto("597");
        valCfeReal.setReferencia1("123456789012");
        valCfeReal.setUsarRespaldoSimulado(false);
        ValidacionReferenciaResponse cfeRealRes = pagoMx.validarReferencia(valCfeReal, owner);
        assertThat(cfeRealRes.getReferenciaValida()).isFalse();
        assertThat(cfeRealRes.getCodigoRespuestaConvenio()).isEqualTo("05");
        assertThat(cfeRealRes.getMensajeConvenio()).contains("Origen Valido");
        assertThat(cfeRealRes.getMensajeConvenio()).doesNotContain("<RESPONSE>");

        // Pago de recarga con usarRespaldoSimulado = false ante token 403 expirado -> renueva token y reintenta
        ValidarReferenciaRequest valRecReal = new ValidarReferenciaRequest();
        valRecReal.setTipoOperacion("RECARGA");
        valRecReal.setIdConvenio("115");
        valRecReal.setCodigoProducto("3002");
        valRecReal.setReferencia1("5512345678");
        valRecReal.setMontoReferencia(new BigDecimal("50.00"));
        valRecReal.setUsarRespaldoSimulado(false);
        ValidacionReferenciaResponse recRealVal = pagoMx.validarReferencia(valRecReal, owner);
        assertThat(recRealVal.getReferenciaValida()).isTrue();

        Request feignReq = Request.create(Request.HttpMethod.POST, "/sendTx.do",
                Collections.emptyMap(), null, StandardCharsets.UTF_8, new RequestTemplate());
        GestoPagoToken gpTokRenovado = new GestoPagoToken();
        gpTokRenovado.setToken("gp-jwt-nuevo");
        when(gpTokenSvc.obtenerTokenActual())
                .thenReturn(Optional.of(gpTok))
                .thenReturn(Optional.of(gpTokRenovado));
        when(gpClient.sendTx(eq("Bearer gp-jwt-ok"), anyString()))
                .thenThrow(new FeignException.Forbidden("403", feignReq, null, null));
        when(gpClient.sendTx(eq("Bearer gp-jwt-nuevo"), anyString()))
                .thenReturn(xmlBloqueoIp);

        BigDecimal saldoAntesRechazo = cuenta.getSaldo();
        usuario = crearUsuarioConPin(PIN_2FA);
        when(usuarioRepository.findByCliente_Id(10)).thenReturn(Optional.of(usuario));
        PagoPuntoredRequest pagoRealReq = construirPagoRequest(recRealVal, new BigDecimal("50.00"));
        pagoRealReq.setIdConvenio("115");
        pagoRealReq.setCodigoProducto("3002");
        pagoRealReq.setNombreServicio("AT&T");
        pagoRealReq.setNombreProducto("AT&T $50");
        pagoRealReq.setReferencia1("5512345678");
        pagoRealReq.setSimularPago(false);
        pagoRealReq.setUsarRespaldoSimulado(false);

        PagoPuntoredResponse pagoRealRes = pagoMx.realizarPago(pagoRealReq, owner);
        verify(gpTokenSvc).renovarToken();
        verify(gpClient).sendTx(eq("Bearer gp-jwt-nuevo"), anyString());
        assertThat(pagoRealRes.getEstado()).isEqualTo("RECHAZADA");
        assertThat(pagoRealRes.getSimulada()).isFalse();
        assertThat(pagoRealRes.getProveedor()).isEqualTo("GESTOPAGO");
        assertThat(pagoRealRes.getCodigoRespuestaProveedor()).isEqualTo("05");
        assertThat(pagoRealRes.getMensajeProveedor()).contains("Origen Valido");
        assertThat(pagoRealRes.getMensajeProveedor()).doesNotContain("<RESPONSE>");
        assertThat(pagoRealRes.getSaldoNuevo()).isEqualByComparingTo(saldoAntesRechazo);

        // 6. En GestoPago MX bloquea letras en referencia de servicio y nunca filtra validIPS en codigo 55
        ValidarReferenciaRequest recaudoLetras = new ValidarReferenciaRequest();
        recaudoLetras.setTipoOperacion("RECAUDO");
        recaudoLetras.setIdConvenio("166");
        recaudoLetras.setCodigoProducto("597");
        recaudoLetras.setReferencia1("ABC1234567");
        ValidacionReferenciaResponse refLetrasRes = pagoMx.validarReferencia(recaudoLetras, owner);
        assertThat(refLetrasRes.getReferenciaValida()).isFalse();
        assertThat(refLetrasRes.getMensajeConvenio()).contains("digitos numericos");

        String xmlCodigo55Filtrado = "<RESPONSE><MENSAJE><CODIGO>55</CODIGO>"
                + "<TEXTO>{validationCompleted=false, IP=74.220.48.143, isValid=false, validIPS=(83): [10.0.0.1], message=Origen Valido}</TEXTO>"
                + "</MENSAJE></RESPONSE>";
        when(gpClient.verifyReference(eq("Bearer gp-jwt-ok"), anyString())).thenReturn(xmlCodigo55Filtrado);
        ValidacionReferenciaResponse cod55Res = pagoMx.validarReferencia(valCfeReal, owner);
        assertThat(cod55Res.getReferenciaValida()).isFalse();
        assertThat(cod55Res.getMensajeConvenio()).doesNotContain("validIPS").doesNotContain("10.0.0.1");

        // 7. Part B & C: Ticket completo con UPC, resultado (-1 o 1), leyenda y envio al correo en Modo Real (-1) y Simulado (-1 y 1)
        var correoSvcMock = org.mockito.Mockito.mock(Correo2faService.class);
        when(correoSvcMock.enviarComprobantePago(anyString(), anyString(), any())).thenReturn(true);
        pagoMx.setCorreo2faService(correoSvcMock);

        String xmlRechazoRealConAutMenosUno = "<RESPONSE><MENSAJE><CODIGO>24</CODIGO>"
                + "<TEXTO>Operacion rechazada por saldo insuficiente en terminal</TEXTO>"
                + "<legend>Para dudas, aclaraciones o quejas llame al 800 101 0288.</legend>"
                + "</MENSAJE><ID_TX>998877</ID_TX><NUM_AUTORIZACION>-1</NUM_AUTORIZACION></RESPONSE>";
        when(gpClient.sendTx(eq("Bearer gp-jwt-ok"), anyString())).thenReturn(xmlRechazoRealConAutMenosUno);
        when(gpTokenSvc.obtenerTokenActual()).thenReturn(Optional.of(gpTok));

        ValidacionReferenciaResponse valRealRechazo = pagoMx.validarReferencia(valRecReal, owner);
        PagoPuntoredRequest reqRealMenosUno = construirPagoRequest(valRealRechazo, new BigDecimal("50.00"));
        reqRealMenosUno.setIdConvenio("115");
        reqRealMenosUno.setCodigoProducto("3002");
        reqRealMenosUno.setNombreServicio("AT&T");
        reqRealMenosUno.setNombreProducto("AT&T $50");
        reqRealMenosUno.setReferencia1("5512345678");
        reqRealMenosUno.setSimularPago(false);
        reqRealMenosUno.setUsarRespaldoSimulado(false);
        usuario = crearUsuarioConPin(PIN_2FA);
        when(usuarioRepository.findByCliente_Id(10)).thenReturn(Optional.of(usuario));

        PagoPuntoredResponse resRealMenosUno = pagoMx.realizarPago(reqRealMenosUno, owner);
        assertThat(resRealMenosUno.getEstado()).isEqualTo("RECHAZADA");
        assertThat(resRealMenosUno.getIndicadorResultado()).isEqualTo(-1);
        assertThat(resRealMenosUno.getUpc()).startsWith("GP");
        assertThat(resRealMenosUno.getComprobanteEnviadoCorreo()).isTrue();
        assertThat(resRealMenosUno.getCorreoComprobante()).isEqualTo("a***@correo.com");
        assertThat(resRealMenosUno.getTicket()).isNotNull();
        assertThat(resRealMenosUno.getTicket().getTitulo()).contains("RECHAZADA").contains("-1");
        assertThat(resRealMenosUno.getTicket().getCuerpo())
                .containsEntry("Producto", "AT&T $50")
                .containsEntry("Estado", "Operación Rechazada")
                .containsEntry("Resultado (-1 / 1)", "-1")
                .containsKey("UPC");
        assertThat(String.valueOf(resRealMenosUno.getTicket().getCuerpo().get("Leyenda / Quejas y Apelaciones")))
                .contains("800 101 0288");

        // Simulado RECHAZADO (-1): no descuenta saldo pero genera ticket completo y envia comprobante de rechazo al correo
        BigDecimal saldoPreSimRechazo = cuenta.getSaldo();
        ValidarReferenciaRequest valSimReq = new ValidarReferenciaRequest();
        valSimReq.setTipoOperacion("RECARGA");
        valSimReq.setIdConvenio("133");
        valSimReq.setCodigoProducto("582");
        valSimReq.setReferencia1("5512345678");
        valSimReq.setMontoReferencia(new BigDecimal("20.00"));
        valSimReq.setUsarRespaldoSimulado(true);
        ValidacionReferenciaResponse valSim = pagoMx.validarReferencia(valSimReq, owner);
        PagoPuntoredRequest reqSimRechazo = construirPagoRequest(valSim, new BigDecimal("20.00"));
        reqSimRechazo.setIdConvenio("133");
        reqSimRechazo.setCodigoProducto("582");
        reqSimRechazo.setNombreServicio("Telcel");
        reqSimRechazo.setNombreProducto("Telcel $20");
        reqSimRechazo.setReferencia1("5512345678");
        reqSimRechazo.setSimularPago(true);
        reqSimRechazo.setUsarRespaldoSimulado(true);
        reqSimRechazo.setResultadoSimulado("-1");
        usuario = crearUsuarioConPin(PIN_2FA);
        when(usuarioRepository.findByCliente_Id(10)).thenReturn(Optional.of(usuario));

        PagoPuntoredResponse resSimRechazo = pagoMx.realizarPago(reqSimRechazo, owner);
        assertThat(resSimRechazo.getEstado()).isEqualTo("RECHAZADA");
        assertThat(resSimRechazo.getSimulada()).isTrue();
        assertThat(resSimRechazo.getIndicadorResultado()).isEqualTo(-1);
        assertThat(resSimRechazo.getUpc()).startsWith("GP");
        assertThat(resSimRechazo.getComprobanteEnviadoCorreo()).isTrue();
        assertThat(resSimRechazo.getSaldoNuevo()).isEqualByComparingTo(saldoPreSimRechazo);
        assertThat(resSimRechazo.getTicket()).isNotNull();
        assertThat(resSimRechazo.getTicket().getCuerpo())
                .containsEntry("Producto", "Telcel $20")
                .containsEntry("Estado", "Operación Rechazada")
                .containsEntry("Resultado (-1 / 1)", "-1");
        assertThat(String.valueOf(resSimRechazo.getTicket().getCuerpo().get("Leyenda / Quejas y Apelaciones")))
                .contains("800 710 5687");
        org.mockito.Mockito.verify(correoSvcMock, org.mockito.Mockito.times(2))
                .enviarComprobantePago(eq("ana@correo.com"), eq("Ana"), any());

        // 8. Pago autorizado con Google Authenticator (TOTP_AUTHENTICATOR)
        var totpUtil = new com.proyecto.servicios.util.TotpUtil();
        String secretoTotp = totpUtil.generarSecretoBase32();
        Usuario usrTotp = new Usuario();
        usrTotp.setId(2);
        usrTotp.setTotpActivo(true);
        usrTotp.setTotpSecretCifrado(cryptoUtil.cifrar(secretoTotp));
        when(usuarioRepository.findByCliente_Id(10)).thenReturn(Optional.of(usrTotp));

        PagoPuntoredRequest reqTotp = construirPagoRequest(valSim, new BigDecimal("20.00"));
        reqTotp.setIdConvenio("133");
        reqTotp.setCodigoProducto("582");
        reqTotp.setNombreServicio("Telcel");
        reqTotp.setNombreProducto("Telcel $20");
        reqTotp.setReferencia1("5512345678");
        reqTotp.setSimularPago(true);
        reqTotp.setUsarRespaldoSimulado(true);
        reqTotp.setResultadoSimulado("1");
        reqTotp.setMetodo2fa("TOTP_AUTHENTICATOR");
        reqTotp.setPin2fa("000000");
        assertThatThrownBy(() -> pagoMx.realizarPago(reqTotp, owner))
                .isInstanceOf(ValidacionException.class);

        reqTotp.setPin2fa(totpUtil.generarCodigoEnInstante(secretoTotp, java.time.Instant.now().getEpochSecond()));
        PagoPuntoredResponse resTotp = pagoMx.realizarPago(reqTotp, owner);
        assertThat(resTotp.getEstado()).isEqualTo("EXITOSA");
    }

    private PuntoredHttpResult okResult(String json) throws Exception {
        return new PuntoredHttpResult(200, false, false, objectMapper.readTree(json), json);
    }

    private Cuenta crearCuentaConSaldo(int clienteId, BigDecimal saldo) {
        Cliente cliente = new Cliente();
        cliente.setId(clienteId);
        cliente.setNombre("Ana");
        cliente.setApellidoPaterno("Lopez");
        cliente.setApellidoMaterno("Perez");
        cliente.setCorreo("ana@correo.com");
        cliente.setActivo(true);

        Cuenta cuenta = new Cuenta();
        cuenta.setId(clienteId * 10);
        cuenta.setCliente(cliente);
        cuenta.setNumeroCuenta(CUENTA_18);
        cuenta.setSaldo(saldo);
        cuenta.setEstatus("ACTIVA");
        return cuenta;
    }

    private Usuario crearUsuarioConPin(String pin) {
        Usuario u = new Usuario();
        u.setId(1);
        u.setPin2faHash(hashUtil.sha256(pin));
        u.setPin2faExpiracion(LocalDateTime.now(ZoneId.systemDefault()).plusMinutes(5));
        return u;
    }

    private PagoPuntoredRequest construirPagoRequest(ValidacionReferenciaResponse valRes, BigDecimal monto) {
        PagoPuntoredRequest req = new PagoPuntoredRequest();
        req.setNumeroCuenta(CUENTA_18);
        req.setTipoOperacion("RECARGA");
        req.setNombreServicio("CLARO");
        req.setNombreProducto("Recarga CLARO");
        req.setCategoria("Recargas");
        req.setCodigoProducto("737");
        req.setCodigoProveedor("737");
        req.setReferencia1("3001234567");
        req.setMonto(monto);
        req.setTraceValidacion(valRes.getTrace());
        req.setTokenValidacion(valRes.getTokenValidacion());
        req.setConfirmacionExplicita(true);
        req.setPin2fa(PIN_2FA);
        return req;
    }
}
