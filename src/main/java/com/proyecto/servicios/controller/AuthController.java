package com.proyecto.servicios.controller;

import com.proyecto.servicios.config.SeguridadGuard;
import com.proyecto.servicios.config.SeguridadGuard.InfoToken;
import com.proyecto.servicios.exception.MensajeError;
import com.proyecto.servicios.exception.ValidacionException;
import com.proyecto.servicios.model.GenericResponse;
import com.proyecto.servicios.model.LoginRequest;
import com.proyecto.servicios.model.LoginResponse;
import com.proyecto.servicios.model.TotpCodigoRequest;
import com.proyecto.servicios.model.TotpCompletarVinculacionRequest;
import com.proyecto.servicios.model.TotpConfigurarResponse;
import com.proyecto.servicios.model.TotpEstadoResponse;
import com.proyecto.servicios.service.UsuarioService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Controlador de autenticacion JWT y 2FA con Google Authenticator (TOTP).
 */
@RestController
@RequestMapping("/auth")
public class AuthController {

    private static final String PREFIJO_BEARER = "Bearer ";

    private final UsuarioService usuarioService;

    @Autowired(required = false)
    private SeguridadGuard seguridadGuard;

    public AuthController(UsuarioService usuarioService) {
        this.usuarioService = usuarioService;
    }

    public void setSeguridadGuard(SeguridadGuard seguridadGuard) {
        this.seguridadGuard = seguridadGuard;
    }

    @PostMapping(value = "/login", produces = MediaType.APPLICATION_JSON_VALUE, consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
        return new ResponseEntity<>(usuarioService.login(request), HttpStatus.OK);
    }

    @PostMapping(value = "/logout", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<GenericResponse> logout(@RequestHeader("Authorization") String authorization) {
        String token = authorization.startsWith(PREFIJO_BEARER)
                ? authorization.substring(PREFIJO_BEARER.length())
                : authorization;
        return new ResponseEntity<>(usuarioService.logout(token), HttpStatus.OK);
    }

    @GetMapping(value = "/2fa/estado", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<TotpEstadoResponse> estadoTotp(
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        InfoToken info = exigirUsuario(authorization);
        return new ResponseEntity<>(usuarioService.obtenerEstadoTotp(info.getClienteId()), HttpStatus.OK);
    }

    @PostMapping(value = "/2fa/configurar", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<TotpConfigurarResponse> configurarTotp(
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        InfoToken info = exigirUsuario(authorization);
        return new ResponseEntity<>(usuarioService.configurarTotp(info.getClienteId()), HttpStatus.OK);
    }

    @PostMapping(value = "/2fa/activar", produces = MediaType.APPLICATION_JSON_VALUE, consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<TotpEstadoResponse> activarTotp(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @Valid @RequestBody TotpCodigoRequest request) {
        InfoToken info = exigirUsuario(authorization);
        return new ResponseEntity<>(usuarioService.activarTotp(info.getClienteId(), request.getCodigoTotp()), HttpStatus.OK);
    }

    @PostMapping(value = "/2fa/desactivar", produces = MediaType.APPLICATION_JSON_VALUE, consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<TotpEstadoResponse> desactivarTotp(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @Valid @RequestBody TotpCodigoRequest request) {
        InfoToken info = exigirUsuario(authorization);
        return new ResponseEntity<>(usuarioService.desactivarTotp(info.getClienteId(), request.getCodigoTotp()), HttpStatus.OK);
    }

    @PostMapping(value = "/2fa/completar-vinculacion", produces = MediaType.APPLICATION_JSON_VALUE, consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<LoginResponse> completarVinculacionYLogin(
            @Valid @RequestBody TotpCompletarVinculacionRequest request) {
        return new ResponseEntity<>(
                usuarioService.completarVinculacionYLogin(request.getSetupToken(), request.getCodigoTotp()),
                HttpStatus.OK
        );
    }

    private InfoToken exigirUsuario(String authorization) {
        if (seguridadGuard == null) {
            throw new ValidacionException(MensajeError.TOKEN_FALTANTE);
        }
        return seguridadGuard.exigirToken(authorization);
    }
}
