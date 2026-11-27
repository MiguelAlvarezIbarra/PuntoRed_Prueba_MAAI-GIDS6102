package com.proyecto.servicios.config;

import com.proyecto.servicios.entity.sf.Cliente;
import com.proyecto.servicios.entity.sf.Usuario;
import com.proyecto.servicios.exception.MensajeError;
import com.proyecto.servicios.exception.ValidacionException;
import com.proyecto.servicios.repositorys.sf.ClienteRepository;
import com.proyecto.servicios.repositorys.sf.UsuarioRepository;
import com.proyecto.servicios.util.JwtUtil;
import com.proyecto.servicios.util.Roles;
import io.jsonwebtoken.JwtException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Control de autorizacion por recurso:
 * Garantiza que cada usuario unicamente pueda acceder a los recursos para los que tiene permisos.
 * - Administradores (rol 1): acceso a cualquier cliente.
 * - Usuarios normales (rol 2): unicamente acceso a su propio registro de cliente.
 * Valida ademas que la sesion del usuario siga activa en BD (bloquea tokens cerrados con logout o inactivos).
 */
@Component
public class SeguridadGuard {

    private static final String PREFIJO_BEARER = "Bearer ";

    private final JwtUtil jwtUtil;
    private final ClienteRepository clienteRepository;
    private final UsuarioRepository usuarioRepository;

    public SeguridadGuard(JwtUtil jwtUtil, ClienteRepository clienteRepository) {
        this(jwtUtil, clienteRepository, (UsuarioRepository) null);
    }

    @Autowired
    public SeguridadGuard(
            JwtUtil jwtUtil,
            ClienteRepository clienteRepository,
            ObjectProvider<UsuarioRepository> usuarioRepositoryProvider) {
        this(jwtUtil, clienteRepository, usuarioRepositoryProvider != null ? usuarioRepositoryProvider.getIfAvailable() : null);
    }

    public SeguridadGuard(JwtUtil jwtUtil, ClienteRepository clienteRepository, UsuarioRepository usuarioRepository) {
        this.jwtUtil = jwtUtil;
        this.clienteRepository = clienteRepository;
        this.usuarioRepository = usuarioRepository;
    }

    /**
     * Valida que la peticion traiga un token valido y que el usuario tenga permisos
     * sobre el cliente identificado por rfcObjetivo.
     */
    public void validarAccesoClientePorRfc(String authorizationHeader, String rfcObjetivo) {
        InfoToken info = exigirToken(authorizationHeader);
        if (info.esAdmin()) {
            return;
        }

        Cliente cliente = clienteRepository.findByRfc(rfcObjetivo)
                .orElseThrow(() -> new ValidacionException(MensajeError.CLIENTE_NO_ENCONTRADO));

        if (!cliente.getId().equals(info.getClienteId())) {
            throw new ValidacionException(MensajeError.ACCESO_DENEGADO);
        }
    }

    /**
     * Extrae la informacion del token si esta presente y valida que la sesion no haya sido revocada.
     * Retorna null si no se envio encabezado de autorizacion.
     */
    public InfoToken extraerInfoToken(String authorizationHeader) {
        if (authorizationHeader == null || !authorizationHeader.startsWith(PREFIJO_BEARER)) {
            return null;
        }

        String token = authorizationHeader.substring(PREFIJO_BEARER.length()).trim();
        if (token.isEmpty()) {
            throw new ValidacionException(MensajeError.TOKEN_INVALIDO);
        }
        try {
            Integer rol = jwtUtil.obtenerRol(token);
            Integer clienteId = jwtUtil.obtenerClienteId(token);
            validarSesionActivaEnBd(clienteId);
            return new InfoToken(clienteId, rol);
        } catch (JwtException e) {
            throw new ValidacionException(MensajeError.TOKEN_INVALIDO);
        }
    }

    private void validarSesionActivaEnBd(Integer clienteId) {
        if (usuarioRepository == null || clienteId == null) {
            return;
        }
        Usuario usuario = usuarioRepository.findByCliente_Id(clienteId)
                .orElseThrow(() -> new ValidacionException(MensajeError.TOKEN_INVALIDO));
        if (!Boolean.TRUE.equals(usuario.getSesionActiva())) {
            throw new ValidacionException(MensajeError.TOKEN_INVALIDO);
        }
        if (usuario.getCliente() != null && Boolean.FALSE.equals(usuario.getCliente().getActivo())) {
            throw new ValidacionException(MensajeError.TOKEN_INVALIDO);
        }
    }

    /**
     * Exige un Bearer token valido y retorna su informacion.
     */
    public InfoToken exigirToken(String authorizationHeader) {
        InfoToken info = extraerInfoToken(authorizationHeader);
        if (info == null) {
            throw new ValidacionException(MensajeError.TOKEN_FALTANTE);
        }
        return info;
    }

    public static class InfoToken {
        private final Integer clienteId;
        private final Integer rol;

        public InfoToken(Integer clienteId, Integer rol) {
            this.clienteId = clienteId;
            this.rol = rol;
        }

        public Integer getClienteId() {
            return clienteId;
        }

        public Integer getRol() {
            return rol;
        }

        public boolean esAdmin() {
            return rol != null && rol.equals(Roles.ADMIN);
        }
    }
}
