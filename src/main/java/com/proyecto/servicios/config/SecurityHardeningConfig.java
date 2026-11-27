package com.proyecto.servicios.config;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.Module;
import com.fasterxml.jackson.databind.deser.std.StdScalarDeserializer;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.proyecto.servicios.util.InputSanitizer;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Endurecimiento transversal de la API REST:
 * 1) Deserializador Jackson que elimina null-bytes y caracteres de control de cualquier JSON String.
 * 2) Filtro de cabeceras de seguridad HTTP (nosniff, DENY framing, CSP restrictiva y no-store).
 */
@Configuration
public class SecurityHardeningConfig {

    @Bean
    public Module jacksonControlCharSanitizerModule() {
        SimpleModule module = new SimpleModule("ControlCharSanitizerModule");
        module.addDeserializer(String.class, new StdScalarDeserializer<String>(String.class) {
            @Override
            public String deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
                String value = p.getValueAsString();
                return InputSanitizer.limpiarControl(value);
            }
        });
        return module;
    }

    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    public OncePerRequestFilter securityHeadersFilter() {
        return new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(
                    HttpServletRequest request,
                    HttpServletResponse response,
                    FilterChain filterChain) throws ServletException, IOException {
                response.setHeader("X-Content-Type-Options", "nosniff");
                response.setHeader("X-Frame-Options", "DENY");
                response.setHeader("Referrer-Policy", "no-referrer");
                response.setHeader("Permissions-Policy", "geolocation=(), camera=(), microphone=()");
                String uri = request.getRequestURI();
                boolean esSwaggerDocs = uri != null
                        && (uri.startsWith("/swagger-ui") || uri.startsWith("/v3/api-docs"));
                if (esSwaggerDocs) {
                    response.setHeader(
                            "Content-Security-Policy",
                            "default-src 'self'; script-src 'self' 'unsafe-inline'; "
                                    + "style-src 'self' 'unsafe-inline'; img-src 'self' data:; "
                                    + "font-src 'self' data:; connect-src 'self'; frame-ancestors 'none'");
                } else {
                    response.setHeader("Cache-Control", "no-store, no-cache, must-revalidate");
                    response.setHeader("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'");
                }
                filterChain.doFilter(request, response);
            }
        };
    }
}
