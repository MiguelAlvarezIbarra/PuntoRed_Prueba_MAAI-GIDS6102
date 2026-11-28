package com.proyecto.servicios.service.Impl;

import com.proyecto.servicios.config.SeguridadGuard;
import com.proyecto.servicios.config.SeguridadGuard.InfoToken;
import com.proyecto.servicios.entity.sf.CatNacionalidad;
import com.proyecto.servicios.entity.sf.CatPais;
import com.proyecto.servicios.entity.sf.Cliente;
import com.proyecto.servicios.entity.sf.Cuenta;
import com.proyecto.servicios.entity.sf.Domicilio;
import com.proyecto.servicios.exception.MensajeError;
import com.proyecto.servicios.exception.ValidacionException;
import com.proyecto.servicios.model.ClienteActualizaRequest;
import com.proyecto.servicios.model.ClienteBajaRequest;
import com.proyecto.servicios.model.ClienteData;
import com.proyecto.servicios.model.ClienteReactivarRequest;
import com.proyecto.servicios.model.ClienteRequest;
import com.proyecto.servicios.model.ClienteResponse;
import com.proyecto.servicios.model.ClienteSearchRequest;
import com.proyecto.servicios.model.DomicilioRequest;
import com.proyecto.servicios.model.GenericResponse;
import com.proyecto.servicios.model.ListaClientesResponse;
import com.proyecto.servicios.repositorys.sf.CatNacionalidadRepository;
import com.proyecto.servicios.repositorys.sf.CatPaisRepository;
import com.proyecto.servicios.repositorys.sf.ClienteRepository;
import com.proyecto.servicios.repositorys.sf.ClienteSpecification;
import com.proyecto.servicios.repositorys.sf.CuentaRepository;
import com.proyecto.servicios.repositorys.sf.DomicilioRepository;
import com.proyecto.servicios.service.ClienteService;
import com.proyecto.servicios.service.RegistroCatalogoService;
import com.proyecto.servicios.service.UsuarioService;
import com.proyecto.servicios.util.GeneradorCuenta;
import com.proyecto.servicios.util.Roles;
import com.proyecto.servicios.util.ValidadorRfcCurp;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.util.List;

@Service
@Slf4j
public class ClienteServiceImpl implements ClienteService {

    private static final int EDAD_MINIMA = 18;
    private static final int INTENTOS_MAX_NUMERO_CUENTA = 20;
    private static final String ESTATUS_ACTIVA = "ACTIVA";
    private static final String ESTATUS_INACTIVA = "INACTIVA";

    private final ClienteRepository clienteRepository;
    private final DomicilioRepository domicilioRepository;
    private final CuentaRepository cuentaRepository;
    private final CatPaisRepository catPaisRepository;
    private final CatNacionalidadRepository catNacionalidadRepository;
    private final UsuarioService usuarioService;
    private final SeguridadGuard seguridadGuard;
    private final GeneradorCuenta generadorCuenta = new GeneradorCuenta();

    @Autowired(required = false)
    private RegistroCatalogoService registroCatalogoService;

    @Value("${cuenta.saldo-inicial:0.00}")
    private BigDecimal saldoInicial = BigDecimal.ZERO;

    @Autowired
    public ClienteServiceImpl(
            ClienteRepository clienteRepository,
            DomicilioRepository domicilioRepository,
            CuentaRepository cuentaRepository,
            CatPaisRepository catPaisRepository,
            CatNacionalidadRepository catNacionalidadRepository,
            UsuarioService usuarioService,
            SeguridadGuard seguridadGuard) {
        this.clienteRepository = clienteRepository;
        this.domicilioRepository = domicilioRepository;
        this.cuentaRepository = cuentaRepository;
        this.catPaisRepository = catPaisRepository;
        this.catNacionalidadRepository = catNacionalidadRepository;
        this.usuarioService = usuarioService;
        this.seguridadGuard = seguridadGuard;
    }

    @Override
    public ClienteResponse creaCliente(ClienteRequest request) {
        return creaClienteInterno(request, Roles.USUARIO_NORMAL);
    }

    @Override
    public ClienteResponse creaClienteConRol(ClienteRequest request, Integer rol) {
        if (rol == null || (rol != Roles.ADMIN && rol != Roles.USUARIO_NORMAL)) {
            throw new ValidacionException(MensajeError.ROL_INVALIDO);
        }
        return creaClienteInterno(request, rol);
    }

    private ClienteResponse creaClienteInterno(ClienteRequest request, Integer rol) {
        log.info("Inicio creaCliente - curp={} rol={}", request.getCurp(), rol);

        validarMayorEdad(request.getFechaNacimiento());
        validarPasswordPresente(request.getPassword());
        validarUnicidad(request);
        validarCatalogos(request);

        Cliente cliente = new Cliente();
        copiarDatosBasicos(cliente, request);
        clienteRepository.save(cliente);

        Domicilio domicilio = mapearDomicilio(request.getDomicilio(), cliente);
        domicilioRepository.save(domicilio);

        Cuenta cuenta = crearCuentaParaCliente(cliente);

        usuarioService.crearUsuarioParaCliente(cliente, request.getPassword(), rol);

        ClienteResponse response = construirRespuesta(cliente, domicilio, cuenta, 0, "Cliente registrado correctamente");
        log.info("Fin creaCliente - clienteId={} numeroCuenta={}", cliente.getId(), cuenta.getNumeroCuenta());
        return response;
    }

    @Override
    public ClienteResponse actualizaCliente(ClienteActualizaRequest request) {
        String rfc = request.getRfc();
        log.info("Inicio actualizaCliente - rfc={}", rfc);

        Cliente cliente = clienteRepository.findByRfc(rfc)
                .orElseThrow(() -> new ValidacionException(MensajeError.CLIENTE_NO_ENCONTRADO));

        if (Boolean.FALSE.equals(cliente.getActivo())) {
            throw new ValidacionException(MensajeError.CLIENTE_INACTIVO_MODIFICACION);
        }

        validarCatalogosActualiza(request);
        ValidadorRfcCurp.validarActualizacion(request, cliente.getFechaNacimiento());

        if (request.getCorreo() != null && !request.getCorreo().equalsIgnoreCase(cliente.getCorreo())) {
            if (clienteRepository.existsByCorreo(request.getCorreo())) {
                throw new ValidacionException(MensajeError.CORREO_DUPLICADO);
            }
            cliente.setCorreo(request.getCorreo());
        }

        cliente.setNombre(request.getNombre());
        cliente.setSegundoNombre(limpiarOpcional(request.getSegundoNombre()));
        cliente.setTercerNombre(limpiarOpcional(request.getTercerNombre()));
        cliente.setApellidoPaterno(request.getApellidoPaterno());
        cliente.setApellidoMaterno(request.getApellidoMaterno());
        cliente.setSexo(request.getSexo());
        cliente.setNacionalidad(request.getNacionalidad());
        cliente.setEstadoCivil(request.getEstadoCivil());
        cliente.setTelefonoMovil(request.getTelefonoMovil());
        cliente.setTelefonoAlternativo(request.getTelefonoAlternativo());
        cliente.setOcupacion(request.getOcupacion());
        cliente.setEmpresa(request.getEmpresa());
        cliente.setIngresoMensual(request.getIngresoMensual());
        clienteRepository.save(cliente);

        Domicilio domicilio = domicilioRepository.findByCliente_Id(cliente.getId())
                .orElseGet(() -> {
                    Domicilio nuevo = new Domicilio();
                    nuevo.setCliente(cliente);
                    return nuevo;
                });
        aplicarDomicilio(domicilio, request.getDomicilio());
        domicilioRepository.save(domicilio);

        Cuenta cuenta = cuentaRepository.findByCliente_Id(cliente.getId()).stream().findFirst().orElse(null);

        ClienteResponse response = construirRespuesta(cliente, domicilio, cuenta, 0, "Cliente actualizado correctamente");
        log.info("Fin actualizaCliente - rfc={}", rfc);
        return response;
    }

    @Override
    public GenericResponse eliminaCliente(ClienteBajaRequest request) {
        String rfc = request.getRfc();
        log.info("Inicio eliminaCliente (baja logica) - rfc={}", rfc);
        Cliente cliente = clienteRepository.findByRfc(rfc)
                .orElseThrow(() -> new ValidacionException(MensajeError.CLIENTE_NO_ENCONTRADO));

        if (Boolean.FALSE.equals(cliente.getActivo())) {
            throw new ValidacionException(MensajeError.CLIENTE_YA_INACTIVO);
        }

        cliente.setActivo(false);
        clienteRepository.save(cliente);

        actualizarEstatusCuentas(cliente.getId(), ESTATUS_ACTIVA, ESTATUS_INACTIVA);

        GenericResponse response = new GenericResponse();
        response.setCodigo(0);
        response.setMensaje("Cliente dado de baja correctamente");
        log.info("Fin eliminaCliente - rfc={}", rfc);
        return response;
    }

    @Override
    public GenericResponse reactivarCliente(ClienteReactivarRequest request) {
        String rfc = request.getRfc();
        log.info("Inicio reactivarCliente - rfc={}", rfc);
        Cliente cliente = clienteRepository.findByRfc(rfc)
                .orElseThrow(() -> new ValidacionException(MensajeError.CLIENTE_NO_ENCONTRADO));

        if (Boolean.TRUE.equals(cliente.getActivo())) {
            throw new ValidacionException(MensajeError.CLIENTE_YA_ACTIVO);
        }

        cliente.setActivo(true);
        clienteRepository.save(cliente);

        actualizarEstatusCuentas(cliente.getId(), ESTATUS_INACTIVA, ESTATUS_ACTIVA);

        GenericResponse response = new GenericResponse();
        response.setCodigo(0);
        response.setMensaje("Cliente reactivado correctamente");
        log.info("Fin reactivarCliente - rfc={}", rfc);
        return response;
    }

    @Override
    public ListaClientesResponse buscarDinamico(ClienteSearchRequest request, String authorizationHeader) {
        log.info("Inicio buscarDinamico");
        InfoToken infoToken = seguridadGuard.extraerInfoToken(authorizationHeader);
        if (infoToken == null) {
            throw new ValidacionException(MensajeError.TOKEN_FALTANTE);
        }

        Integer clienteIdRestringido = infoToken.esAdmin() ? null : infoToken.getClienteId();

        if (request != null && request.getActivo() == null && !infoToken.esAdmin()) {
            request.setActivo(true);
        }

        List<ClienteData> data = clienteRepository.findAll(
                        ClienteSpecification.buscar(request, clienteIdRestringido))
                .stream()
                .map(this::toClienteData)
                .toList();
        log.info("Fin buscarDinamico - resultados={}", data.size());
        return construirLista(data);
    }

    private void actualizarEstatusCuentas(Integer clienteId, String estatusActual, String nuevoEstatus) {
        if (cuentaRepository.existsByCliente_IdAndEstatus(clienteId, estatusActual)) {
            List<Cuenta> cuentas = cuentaRepository.findByCliente_Id(clienteId);
            for (Cuenta cuenta : cuentas) {
                cuenta.setEstatus(nuevoEstatus);
            }
            cuentaRepository.saveAll(cuentas);
        }
    }

    private void validarCatalogos(ClienteRequest request) {
        ValidadorRfcCurp.validar(request);
        validarNacionalidadYPais(request.getNacionalidad(), request.getDomicilio());
    }

    private void validarCatalogosActualiza(ClienteActualizaRequest request) {
        validarNacionalidadYPais(request.getNacionalidad(), request.getDomicilio());
    }

    private void validarNacionalidadYPais(String nacionalidad, DomicilioRequest domicilio) {
        if (!catNacionalidadRepository.existsByNombre(nacionalidad)) {
            if (registroCatalogoService != null
                    && registroCatalogoService.obtenerCatalogosRegistro().getNacionalidades()
                    .stream().anyMatch(n -> n.equalsIgnoreCase(nacionalidad.trim()))) {
                CatNacionalidad nuevaNac = new CatNacionalidad();
                nuevaNac.setNombre(nacionalidad.trim());
                catNacionalidadRepository.save(nuevaNac);
            } else {
                throw new ValidacionException(MensajeError.CATALOGO_NACIONALIDAD_INVALIDA);
            }
        }
        if (domicilio != null && domicilio.getPais() != null && !catPaisRepository.existsByNombre(domicilio.getPais())) {
            String pais = domicilio.getPais().trim();
            if (registroCatalogoService != null && registroCatalogoService.esPaisReconocido(pais)) {
                CatPais nuevoPais = new CatPais();
                nuevoPais.setNombre(pais);
                catPaisRepository.save(nuevoPais);
            } else {
                throw new ValidacionException(MensajeError.CATALOGO_PAIS_INVALIDO);
            }
        }
    }

    private static String limpiarOpcional(String valor) {
        if (valor == null) {
            return null;
        }
        String trimmed = valor.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private void validarMayorEdad(LocalDate fechaNacimiento) {
        int edad = Period.between(fechaNacimiento, LocalDate.now(ZoneId.systemDefault())).getYears();
        if (edad < EDAD_MINIMA) {
            throw new ValidacionException(MensajeError.MAYOR_EDAD_REQUERIDO);
        }
    }

    private void validarPasswordPresente(String password) {
        if (password == null || password.isBlank()) {
            throw new ValidacionException(MensajeError.PASSWORD_OBLIGATORIO);
        }
    }

    private void validarUnicidad(ClienteRequest request) {
        if (clienteRepository.existsByCurp(request.getCurp())) {
            throw new ValidacionException(MensajeError.CURP_DUPLICADA);
        }
        if (clienteRepository.existsByRfc(request.getRfc())) {
            throw new ValidacionException(MensajeError.RFC_DUPLICADO);
        }
        if (clienteRepository.existsByCorreo(request.getCorreo())) {
            throw new ValidacionException(MensajeError.CORREO_DUPLICADO);
        }
    }

    private void copiarDatosBasicos(Cliente cliente, ClienteRequest request) {
        cliente.setNombre(request.getNombre());
        cliente.setSegundoNombre(limpiarOpcional(request.getSegundoNombre()));
        cliente.setTercerNombre(limpiarOpcional(request.getTercerNombre()));
        cliente.setApellidoPaterno(request.getApellidoPaterno());
        cliente.setApellidoMaterno(request.getApellidoMaterno());
        cliente.setFechaNacimiento(request.getFechaNacimiento());
        cliente.setCurp(request.getCurp());
        cliente.setRfc(request.getRfc());
        cliente.setSexo(request.getSexo());
        cliente.setNacionalidad(request.getNacionalidad());
        cliente.setEstadoCivil(request.getEstadoCivil());
        cliente.setCorreo(request.getCorreo());
        cliente.setTelefonoMovil(request.getTelefonoMovil());
        cliente.setTelefonoAlternativo(request.getTelefonoAlternativo());
        cliente.setOcupacion(request.getOcupacion());
        cliente.setEmpresa(request.getEmpresa());
        cliente.setIngresoMensual(request.getIngresoMensual());
        cliente.setActivo(true);
    }

    private Domicilio mapearDomicilio(DomicilioRequest req, Cliente cliente) {
        Domicilio domicilio = new Domicilio();
        domicilio.setCliente(cliente);
        aplicarDomicilio(domicilio, req);
        return domicilio;
    }

    private void aplicarDomicilio(Domicilio domicilio, DomicilioRequest req) {
        domicilio.setCalle(req.getCalle());
        domicilio.setNumeroExterior(req.getNumeroExterior());
        domicilio.setNumeroInterior(req.getNumeroInterior());
        domicilio.setColonia(req.getColonia());
        domicilio.setMunicipio(req.getMunicipio());
        domicilio.setEstado(req.getEstado());
        domicilio.setCodigoPostal(req.getCodigoPostal());
        domicilio.setPais(req.getPais());
    }

    private Cuenta crearCuentaParaCliente(Cliente cliente) {
        String numero = null;
        for (int intento = 0; intento < INTENTOS_MAX_NUMERO_CUENTA; intento++) {
            String candidato = generadorCuenta.generarCandidato();
            if (!cuentaRepository.existsByNumeroCuenta(candidato)) {
                numero = candidato;
                break;
            }
        }
        if (numero == null) {
            throw new ValidacionException(MensajeError.CUENTA_NO_GENERADA);
        }

        Cuenta cuenta = new Cuenta();
        cuenta.setCliente(cliente);
        cuenta.setNumeroCuenta(numero);
        cuenta.setSaldo(saldoInicial.compareTo(BigDecimal.ZERO) < 0 ? BigDecimal.ZERO : saldoInicial);
        cuenta.setEstatus(ESTATUS_ACTIVA);
        cuentaRepository.save(cuenta);
        return cuenta;
    }

    private ClienteResponse construirRespuesta(Cliente cliente, Domicilio domicilio, Cuenta cuenta, Integer codigo, String mensaje) {
        ClienteResponse response = new ClienteResponse();
        response.setCliente(toClienteData(cliente, domicilio, cuenta));
        response.setCodigo(codigo);
        response.setMensaje(mensaje);
        return response;
    }

    private ListaClientesResponse construirLista(List<ClienteData> data) {
        ListaClientesResponse response = new ListaClientesResponse();
        response.setClientes(data);
        response.setCodigo(0);
        response.setMensaje("Exito");
        return response;
    }

    private ClienteData toClienteData(Cliente cliente) {
        Domicilio domicilio = domicilioRepository.findByCliente_Id(cliente.getId()).orElse(null);
        Cuenta cuenta = cuentaRepository.findByCliente_Id(cliente.getId()).stream().findFirst().orElse(null);
        return toClienteData(cliente, domicilio, cuenta);
    }

    private ClienteData toClienteData(Cliente cliente, Domicilio domicilio, Cuenta cuenta) {
        ClienteData data = new ClienteData();
        data.setNombre(cliente.getNombre());
        data.setSegundoNombre(cliente.getSegundoNombre());
        data.setTercerNombre(cliente.getTercerNombre());
        data.setApellidoPaterno(cliente.getApellidoPaterno());
        data.setApellidoMaterno(cliente.getApellidoMaterno());
        data.setFechaNacimiento(cliente.getFechaNacimiento());
        data.setCurp(cliente.getCurp());
        data.setRfc(cliente.getRfc());
        data.setSexo(cliente.getSexo());
        data.setNacionalidad(cliente.getNacionalidad());
        data.setEstadoCivil(cliente.getEstadoCivil());
        data.setCorreo(cliente.getCorreo());
        data.setTelefonoMovil(cliente.getTelefonoMovil());
        data.setTelefonoAlternativo(cliente.getTelefonoAlternativo());
        data.setOcupacion(cliente.getOcupacion());
        data.setEmpresa(cliente.getEmpresa());
        data.setIngresoMensual(cliente.getIngresoMensual());
        data.setActivo(cliente.getActivo());
        data.setFechaRegistro(cliente.getFechaRegistro());

        if (domicilio != null) {
            DomicilioRequest domicilioDto = new DomicilioRequest();
            domicilioDto.setCalle(domicilio.getCalle());
            domicilioDto.setNumeroExterior(domicilio.getNumeroExterior());
            domicilioDto.setNumeroInterior(domicilio.getNumeroInterior());
            domicilioDto.setColonia(domicilio.getColonia());
            domicilioDto.setMunicipio(domicilio.getMunicipio());
            domicilioDto.setEstado(domicilio.getEstado());
            domicilioDto.setCodigoPostal(domicilio.getCodigoPostal());
            domicilioDto.setPais(domicilio.getPais());
            data.setDomicilio(domicilioDto);
        }

        if (cuenta != null) {
            data.setNumeroCuenta(cuenta.getNumeroCuenta());
        }

        return data;
    }
}
