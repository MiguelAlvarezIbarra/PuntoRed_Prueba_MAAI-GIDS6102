package com.proyecto.servicios.config;

import com.proyecto.servicios.entity.sf.Usuario;
import com.proyecto.servicios.exception.MensajeError;
import com.proyecto.servicios.exception.ValidacionException;
import com.proyecto.servicios.repositorys.sf.UsuarioRepository;
import com.proyecto.servicios.util.JwtUtil;
import com.proyecto.servicios.util.Roles;
import io.jsonwebtoken.JwtException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Verifica que el header Authorization traiga un JWT valido, con sesion activa y que su rol sea ADMIN.
 * Utiliza MensajeError enum para estandarizar los mensajes.
 */
@Component
public class AdminGuard {

    private static final String PREFIJO_BEARER = "Bearer ";

    private final JwtUtil jwtUtil;
    private final UsuarioRepository usuarioRepository;

    public AdminGuard(JwtUtil jwtUtil) {
        this(jwtUtil, (UsuarioRepository) null);
    }

    @Autowired
    public AdminGuard(JwtUtil jwtUtil, ObjectProvider<UsuarioRepository> usuarioRepositoryProvider) {
        this(jwtUtil, usuarioRepositoryProvider != null ? usuarioRepositoryProvider.getIfAvailable() : null);
    }

    public AdminGuard(JwtUtil jwtUtil, UsuarioRepository usuarioRepository) {
        this.jwtUtil = jwtUtil;
        this.usuarioRepository = usuarioRepository;
    }

    /**
     * @return el clienteId del admin que hizo la peticion (util para logs)
     */
    public Integer exigirAdmin(String authorizationHeader) {
        if (authorizationHeader == null || !authorizationHeader.startsWith(PREFIJO_BEARER)) {
            throw new ValidacionException(MensajeError.TOKEN_FALTANTE);
        }

        String token = authorizationHeader.substring(PREFIJO_BEARER.length()).trim();
        if (token.isEmpty()) {
            throw new ValidacionException(MensajeError.TOKEN_INVALIDO);
        }
        try {
            Integer rol = jwtUtil.obtenerRol(token);
            if (rol == null || !rol.equals(Roles.ADMIN)) {
                throw new ValidacionException(MensajeError.ACCESO_DENEGADO_ADMIN);
            }
            Integer clienteId = jwtUtil.obtenerClienteId(token);
            if (usuarioRepository != null && clienteId != null) {
                Usuario usuario = usuarioRepository.findByCliente_Id(clienteId)
                        .orElseThrow(() -> new ValidacionException(MensajeError.TOKEN_INVALIDO));
                if (!Boolean.TRUE.equals(usuario.getSesionActiva())
                        || (usuario.getCliente() != null && Boolean.FALSE.equals(usuario.getCliente().getActivo()))) {
                    throw new ValidacionException(MensajeError.TOKEN_INVALIDO);
                }
            }
            return clienteId;
        } catch (JwtException e) {
            throw new ValidacionException(MensajeError.TOKEN_INVALIDO);
        }
    }
}
