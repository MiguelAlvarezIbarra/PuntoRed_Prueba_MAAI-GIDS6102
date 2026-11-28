package com.proyecto.servicios.service.Impl;

import com.proyecto.servicios.entity.sf.Cliente;
import com.proyecto.servicios.entity.sf.Usuario;
import com.proyecto.servicios.exception.MensajeError;
import com.proyecto.servicios.exception.ValidacionException;
import com.proyecto.servicios.model.GenericResponse;
import com.proyecto.servicios.model.LoginRequest;
import com.proyecto.servicios.model.LoginResponse;
import com.proyecto.servicios.model.TotpConfigurarResponse;
import com.proyecto.servicios.model.TotpEstadoResponse;
import com.proyecto.servicios.repositorys.sf.UsuarioRepository;
import com.proyecto.servicios.service.UsuarioService;
import com.proyecto.servicios.util.CryptoUtil;
import com.proyecto.servicios.util.HashUtil;
import com.proyecto.servicios.util.JwtUtil;
import com.proyecto.servicios.util.Roles;
import com.proyecto.servicios.util.TotpUtil;
import io.jsonwebtoken.JwtException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneId;

@Service
@Slf4j
public class UsuarioServiceImpl implements UsuarioService {

    private static final String EMISOR_TOTP = "PuntoRed";

    private final UsuarioRepository usuarioRepository;
    private final CryptoUtil cryptoUtil;
    private final HashUtil hashUtil;
    private final JwtUtil jwtUtil;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private TotpUtil totpUtil = new TotpUtil();

    @Value("${seguridad.jwt.expiracion-minutos:15}")
    private long expiracionMinutos;

    public UsuarioServiceImpl(
            UsuarioRepository usuarioRepository,
            CryptoUtil cryptoUtil,
            HashUtil hashUtil,
            JwtUtil jwtUtil) {
        this.usuarioRepository = usuarioRepository;
        this.cryptoUtil = cryptoUtil;
        this.hashUtil = hashUtil;
        this.jwtUtil = jwtUtil;
    }

    @Autowired(required = false)
    public void setTotpUtil(TotpUtil totpUtil) {
        if (totpUtil != null) {
            this.totpUtil = totpUtil;
        }
    }

    @Override
    public void crearUsuarioParaCliente(Cliente cliente, String passwordPlano, Integer rol) {
        Usuario usuario = new Usuario();
        usuario.setCliente(cliente);
        usuario.setCorreoCifrado(cryptoUtil.cifrar(cliente.getCorreo()));
        usuario.setCorreoHash(hashUtil.sha256(cliente.getCorreo()));
        usuario.setPasswordHash(passwordEncoder.encode(passwordPlano));
        usuario.setRol(rol != null ? rol : Roles.USUARIO_NORMAL);
        usuario.setSesionActiva(false);
        usuarioRepository.save(usuario);
    }

    @Override
    public LoginResponse login(LoginRequest request) {
        log.info("Intento de login - correoHash calculado");
        String correoLimpio = request.getCorreo() != null ? request.getCorreo().trim() : "";
        String correoHash = hashUtil.sha256(correoLimpio);

        Usuario usuario = usuarioRepository.findByCorreoHash(correoHash)
                .or(() -> usuarioRepository.findByCorreoHash(hashUtil.sha256(correoLimpio.toLowerCase())))
                .orElseThrow(() -> new ValidacionException(MensajeError.CREDENCIALES_INVALIDAS));

        if (!passwordEncoder.matches(request.getPassword(), usuario.getPasswordHash())) {
            throw new ValidacionException(MensajeError.CREDENCIALES_INVALIDAS);
        }

        if (Boolean.FALSE.equals(usuario.getCliente().getActivo())) {
            throw new ValidacionException(MensajeError.SESION_INACTIVA_LOGIN);
        }

        boolean totpActivo = Boolean.TRUE.equals(usuario.getTotpActivo())
                && usuario.getTotpSecretCifrado() != null
                && !usuario.getTotpSecretCifrado().isBlank();
        boolean canalWeb = "WEB".equalsIgnoreCase(request.getCanal() != null ? request.getCanal().trim() : "");
        String codigoTotp = request.getCodigoTotp() != null ? request.getCodigoTotp().trim() : "";

        if (canalWeb && !totpActivo) {
            String secreto = totpUtil.generarSecretoBase32();
            usuario.setTotpSecretCifrado(cryptoUtil.cifrar(secreto));
            usuario.setTotpActivo(false);
            usuarioRepository.save(usuario);

            String correoCuenta = usuario.getCliente() != null && usuario.getCliente().getCorreo() != null
                    ? usuario.getCliente().getCorreo()
                    : correoLimpio;
            LoginResponse onboarding = new LoginResponse();
            onboarding.setCodigo(0);
            onboarding.setClienteId(usuario.getCliente().getId());
            onboarding.setRol(usuario.getRol());
            onboarding.setTotpActivo(false);
            onboarding.setTotpRequerido(false);
            onboarding.setTotpConfiguracionRequerida(true);
            onboarding.setSetupToken(jwtUtil.generarTokenSetupTotp(usuario.getCliente().getId(), correoHash, usuario.getRol()));
            onboarding.setSecretoManual(secreto);
            onboarding.setOtpauthUri(totpUtil.generarOtpAuthUri(EMISOR_TOTP, correoCuenta, secreto));
            onboarding.setCuenta(correoCuenta);
            onboarding.setMensaje("Debes vincular Google Authenticator en tu cuenta para ingresar.");
            return onboarding;
        }

        if (totpActivo && (canalWeb || !codigoTotp.isEmpty())) {
            if (codigoTotp.isEmpty()) {
                LoginResponse desafio = new LoginResponse();
                desafio.setCodigo(0);
                desafio.setClienteId(usuario.getCliente().getId());
                desafio.setRol(usuario.getRol());
                desafio.setTotpActivo(true);
                desafio.setTotpRequerido(true);
                desafio.setTotpConfiguracionRequerida(false);
                desafio.setMensaje("Ingresa el código de 6 dígitos de Google Authenticator para continuar");
                return desafio;
            }
            String secreto = cryptoUtil.descifrar(usuario.getTotpSecretCifrado());
            if (!totpUtil.verificarCodigo(secreto, codigoTotp)) {
                throw new ValidacionException(MensajeError.TOTP_INVALIDO);
            }
        }

        String jwt = jwtUtil.generar(usuario.getCliente().getId(), correoHash, usuario.getRol());
        usuario.setJwtCifrado(cryptoUtil.cifrar(jwt));
        usuario.setSesionActiva(true);
        usuario.setUltimaActividad(LocalDateTime.now(ZoneId.systemDefault()));
        usuarioRepository.save(usuario);

        LoginResponse response = new LoginResponse();
        response.setClienteId(usuario.getCliente().getId());
        response.setJwt(jwt);
        response.setRol(usuario.getRol());
        response.setExpiraEnSegundos(expiracionMinutos * 60);
        response.setTotpRequerido(false);
        response.setTotpActivo(totpActivo);
        response.setTotpConfiguracionRequerida(false);
        response.setCodigo(0);
        response.setMensaje("Login exitoso");
        log.info("Login exitoso - clienteId={}", usuario.getCliente().getId());
        return response;
    }

    @Override
    public GenericResponse logout(String token) {
        GenericResponse response = new GenericResponse();
        try {
            Integer clienteId = jwtUtil.obtenerClienteId(token);
            usuarioRepository.findByCliente_Id(clienteId).ifPresent(usuario -> {
                usuario.setSesionActiva(false);
                usuario.setJwtCifrado(null);
                usuarioRepository.save(usuario);
            });
            response.setCodigo(0);
            response.setMensaje("Sesion cerrada correctamente");
        } catch (JwtException e) {
            log.warn("Logout con token invalido: {}", e.getMessage());
            response.setCodigo(1);
            response.setMensaje("Token invalido o ya expirado");
        }
        return response;
    }

    @Override
    public void registrarActividad(Integer clienteId) {
        usuarioRepository.findByCliente_Id(clienteId).ifPresent(usuario -> {
            if (Boolean.TRUE.equals(usuario.getSesionActiva())) {
                usuario.setUltimaActividad(LocalDateTime.now(ZoneId.systemDefault()));
                usuarioRepository.save(usuario);
            }
        });
    }

    @Override
    public TotpEstadoResponse obtenerEstadoTotp(Integer clienteId) {
        Usuario usuario = usuarioRepository.findByCliente_Id(clienteId)
                .orElseThrow(() -> new ValidacionException(MensajeError.CLIENTE_NO_ENCONTRADO));
        boolean activo = Boolean.TRUE.equals(usuario.getTotpActivo())
                && usuario.getTotpSecretCifrado() != null
                && !usuario.getTotpSecretCifrado().isBlank();
        boolean pendiente = !activo
                && usuario.getTotpSecretCifrado() != null
                && !usuario.getTotpSecretCifrado().isBlank();

        TotpEstadoResponse res = new TotpEstadoResponse();
        res.setCodigo(0);
        res.setActivo(activo);
        res.setConfiguradoPendiente(pendiente);
        res.setMensaje(activo
                ? "Google Authenticator está activo en tu cuenta"
                : "Google Authenticator aún no está activado");
        return res;
    }

    @Override
    public TotpConfigurarResponse configurarTotp(Integer clienteId) {
        Usuario usuario = usuarioRepository.findByCliente_Id(clienteId)
                .orElseThrow(() -> new ValidacionException(MensajeError.CLIENTE_NO_ENCONTRADO));
        if (Boolean.TRUE.equals(usuario.getTotpActivo())
                && usuario.getTotpSecretCifrado() != null
                && !usuario.getTotpSecretCifrado().isBlank()) {
            throw new ValidacionException(
                    MensajeError.VALIDACION_GENERAL,
                    "Google Authenticator ya está activo. Desactívalo primero si deseas generar un código QR nuevo."
            );
        }

        String secreto = totpUtil.generarSecretoBase32();
        usuario.setTotpSecretCifrado(cryptoUtil.cifrar(secreto));
        usuario.setTotpActivo(false);
        usuarioRepository.save(usuario);

        String correo = usuario.getCliente() != null && usuario.getCliente().getCorreo() != null
                ? usuario.getCliente().getCorreo()
                : "usuario@puntored";

        TotpConfigurarResponse res = new TotpConfigurarResponse();
        res.setCodigo(0);
        res.setActivo(false);
        res.setSecretoManual(secreto);
        res.setCuenta(correo);
        res.setEmisor(EMISOR_TOTP);
        res.setOtpauthUri(totpUtil.generarOtpAuthUri(EMISOR_TOTP, correo, secreto));
        res.setMensaje("Escanea el código QR en Google Authenticator e ingresa el código de 6 dígitos para activar.");
        return res;
    }

    @Override
    public TotpEstadoResponse activarTotp(Integer clienteId, String codigoTotp) {
        Usuario usuario = usuarioRepository.findByCliente_Id(clienteId)
                .orElseThrow(() -> new ValidacionException(MensajeError.CLIENTE_NO_ENCONTRADO));
        if (usuario.getTotpSecretCifrado() == null || usuario.getTotpSecretCifrado().isBlank()) {
            throw new ValidacionException(MensajeError.TOTP_NO_CONFIGURADO);
        }
        String secreto = cryptoUtil.descifrar(usuario.getTotpSecretCifrado());
        if (!totpUtil.verificarCodigo(secreto, codigoTotp)) {
            throw new ValidacionException(MensajeError.TOTP_INVALIDO);
        }

        usuario.setTotpActivo(true);
        usuarioRepository.save(usuario);

        TotpEstadoResponse res = new TotpEstadoResponse();
        res.setCodigo(0);
        res.setActivo(true);
        res.setConfiguradoPendiente(false);
        res.setMensaje("Google Authenticator activado correctamente para inicio de sesión y pagos.");
        return res;
    }

    @Override
    public TotpEstadoResponse desactivarTotp(Integer clienteId, String codigoTotp) {
        Usuario usuario = usuarioRepository.findByCliente_Id(clienteId)
                .orElseThrow(() -> new ValidacionException(MensajeError.CLIENTE_NO_ENCONTRADO));
        if (Boolean.TRUE.equals(usuario.getTotpActivo())
                && usuario.getTotpSecretCifrado() != null
                && !usuario.getTotpSecretCifrado().isBlank()) {
            String secreto = cryptoUtil.descifrar(usuario.getTotpSecretCifrado());
            if (!totpUtil.verificarCodigo(secreto, codigoTotp)) {
                throw new ValidacionException(MensajeError.TOTP_INVALIDO);
            }
        }

        usuario.setTotpActivo(false);
        usuario.setTotpSecretCifrado(null);
        usuarioRepository.save(usuario);

        TotpEstadoResponse res = new TotpEstadoResponse();
        res.setCodigo(0);
        res.setActivo(false);
        res.setConfiguradoPendiente(false);
        res.setMensaje("Google Authenticator desactivado de tu cuenta.");
        return res;
    }

    @Override
    public LoginResponse completarVinculacionYLogin(String setupToken, String codigoTotp) {
        final Integer clienteId;
        try {
            clienteId = jwtUtil.validarSetupTokenTotp(setupToken);
        } catch (JwtException e) {
            throw new ValidacionException(MensajeError.TOKEN_INVALIDO);
        }

        Usuario usuario = usuarioRepository.findByCliente_Id(clienteId)
                .orElseThrow(() -> new ValidacionException(MensajeError.CLIENTE_NO_ENCONTRADO));
        if (Boolean.FALSE.equals(usuario.getCliente().getActivo())) {
            throw new ValidacionException(MensajeError.SESION_INACTIVA_LOGIN);
        }
        if (usuario.getTotpSecretCifrado() == null || usuario.getTotpSecretCifrado().isBlank()) {
            throw new ValidacionException(MensajeError.TOTP_NO_CONFIGURADO);
        }

        String secreto = cryptoUtil.descifrar(usuario.getTotpSecretCifrado());
        if (!totpUtil.verificarCodigo(secreto, codigoTotp)) {
            throw new ValidacionException(MensajeError.TOTP_INVALIDO);
        }

        String correoHash = usuario.getCorreoHash();
        if (correoHash == null || correoHash.isBlank()) {
            String correoCliente = usuario.getCliente().getCorreo() != null ? usuario.getCliente().getCorreo() : "";
            correoHash = hashUtil.sha256(correoCliente);
        }

        usuario.setTotpActivo(true);
        String jwt = jwtUtil.generar(usuario.getCliente().getId(), correoHash, usuario.getRol());
        usuario.setJwtCifrado(cryptoUtil.cifrar(jwt));
        usuario.setSesionActiva(true);
        usuario.setUltimaActividad(LocalDateTime.now(ZoneId.systemDefault()));
        usuarioRepository.save(usuario);

        LoginResponse response = new LoginResponse();
        response.setCodigo(0);
        response.setClienteId(usuario.getCliente().getId());
        response.setRol(usuario.getRol());
        response.setJwt(jwt);
        response.setExpiraEnSegundos(expiracionMinutos * 60);
        response.setTotpActivo(true);
        response.setTotpRequerido(false);
        response.setTotpConfiguracionRequerida(false);
        response.setCuenta(usuario.getCliente().getCorreo());
        response.setMensaje("Google Authenticator vinculado y sesión iniciada");
        log.info("Vinculacion obligatoria TOTP completada - clienteId={}", usuario.getCliente().getId());
        return response;
    }
}
