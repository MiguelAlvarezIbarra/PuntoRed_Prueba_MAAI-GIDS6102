package com.proyecto.servicios.util;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;

/**
 * Genera y valida los JWT de sesion. Es una implementacion PROPIA y temporal
 * (segun lo indicado en el proyecto), no depende de un proveedor externo de identidad.
 * El token vive poco tiempo (ver seguridad.jwt.expiracion-minutos) porque la sesion real
 * se controla con la bandera sesionActiva + ultimaActividad en la tabla usuarios.
 */
@Component
public class JwtUtil {

    private final SecretKey llave;
    private final long expiracionMinutos;

    public JwtUtil(
            @Value("${seguridad.jwt.llave}") String llaveBase64,
            @Value("${seguridad.jwt.expiracion-minutos:15}") long expiracionMinutos
    ) {
        this.llave = Keys.hmacShaKeyFor(Base64.getDecoder().decode(llaveBase64.trim()));
        this.expiracionMinutos = expiracionMinutos;
    }

    private static final String PROPOSITO_2FA_ENROLLMENT = "2FA_ENROLLMENT";

    public String generar(Integer clienteId, String correoHash, Integer rol) {
        Instant ahora = Instant.now();
        Instant expira = ahora.plusSeconds(expiracionMinutos * 60);

        return Jwts.builder()
                .subject(String.valueOf(clienteId))
                .claim("correoHash", correoHash)
                .claim("rol", rol)
                .issuedAt(Date.from(ahora))
                .expiration(Date.from(expira))
                .signWith(llave)
                .compact();
    }

    public String generarTokenSetupTotp(Integer clienteId, String correoHash, Integer rol) {
        Instant ahora = Instant.now();
        Instant expira = ahora.plusSeconds(600);

        return Jwts.builder()
                .subject(String.valueOf(clienteId))
                .claim("correoHash", correoHash)
                .claim("rol", rol)
                .claim("proposito", PROPOSITO_2FA_ENROLLMENT)
                .issuedAt(Date.from(ahora))
                .expiration(Date.from(expira))
                .signWith(llave)
                .compact();
    }

    public Integer validarSetupTokenTotp(String token) {
        Claims claims = validarYObtenerClaims(token);
        if (!PROPOSITO_2FA_ENROLLMENT.equals(claims.get("proposito"))) {
            throw new JwtException("Token no autorizado para vinculación 2FA");
        }
        return Integer.valueOf(claims.getSubject());
    }

    public Integer obtenerRol(String token) {
        Claims claims = validarClaimsDeSesion(token);
        Object rol = claims.get("rol");
        return rol == null ? null : Integer.valueOf(rol.toString());
    }

    public Claims validarYObtenerClaims(String token) {
        try {
            return Jwts.parser()
                    .verifyWith(llave)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
        } catch (JwtException | IllegalArgumentException e) {
            throw new JwtException("Token invalido o expirado", e);
        }
    }

    private Claims validarClaimsDeSesion(String token) {
        Claims claims = validarYObtenerClaims(token);
        if (PROPOSITO_2FA_ENROLLMENT.equals(claims.get("proposito"))) {
            throw new JwtException("Completa primero la vinculación de Google Authenticator");
        }
        return claims;
    }

    public Integer obtenerClienteId(String token) {
        return Integer.valueOf(validarClaimsDeSesion(token).getSubject());
    }
}
