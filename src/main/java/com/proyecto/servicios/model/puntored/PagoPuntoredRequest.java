package com.proyecto.servicios.model.puntored;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;

/**
 * Solicitud para confirmar y ejecutar un pago o compra de servicio/recarga/paquete/pin en Puntored H2H V2.
 */
@Data
public class PagoPuntoredRequest {

    @NotBlank(message = "Código 1: El número de cuenta es obligatorio")
    @Pattern(regexp = "^[0-9]{18}$", message = "Código 1: La cuenta debe tener exactamente 18 dígitos numéricos")
    private String numeroCuenta;

    @NotBlank(message = "Código 1: El tipo de operación es obligatorio")
    @Pattern(regexp = "^(RECARGA|PAQUETE|RECAUDO|RECAUDO_V2|PIN)$", message = "Código 1: Tipo de operación no válido")
    private String tipoOperacion;

    @NotBlank(message = "Código 1: El nombre del servicio es obligatorio")
    @Size(max = 120, message = "Código 1: El nombre del servicio excede la longitud permitida")
    private String nombreServicio;

    @Size(max = 150, message = "Código 1: El nombre del producto excede la longitud permitida")
    private String nombreProducto;

    @Size(max = 100, message = "Código 1: La categoría excede la longitud permitida")
    private String categoria;

    @Size(max = 500, message = "Código 1: URL de logotipo inválida")
    private String logoUrl;

    @NotBlank(message = "Código 1: La referencia o línea es obligatoria")
    @Pattern(regexp = "^[0-9A-Za-z._-]{4,50}$", message = "Código 28: La referencia contiene caracteres inválidos o espacios")
    private String referencia1;

    @Size(max = 50, message = "Código 1: La referencia secundaria no debe exceder 50 caracteres")
    private String referencia2;

    @NotNull(message = "Código 1: El monto es obligatorio")
    @DecimalMin(value = "1.00", message = "Código 1: El monto debe ser mayor o igual a 1.00")
    @DecimalMax(value = "1000000.00", message = "Código 31: El monto excede el máximo permitido")
    @Digits(integer = 8, fraction = 2, message = "Código 6: El monto solo permite hasta 2 decimales")
    private BigDecimal monto;

    @Size(max = 40)
    private String idConvenio;
    @Size(max = 60)
    private String codigoProveedor;
    @Size(max = 40)
    private String codigoCategoria;
    @Size(max = 40)
    private String codigoProducto;
    @Size(max = 60)
    private String sku;
    @Size(max = 40)
    private String idPin;
    @Size(max = 40)
    private String idSubcategoriaPin;
    @Size(max = 60)
    private String codigoRegistro;
    @Size(max = 40)
    private String codigoIac;
    @Size(max = 40)
    private String tipoCuenta;
    private Integer tipoReferencia;
    @Size(max = 40)
    private String traceValidacion;

    @NotBlank(message = "Código 28: Se requiere el token de validación de referencia antes de pagar")
    @Size(max = 2000, message = "Código 28: Token de validación inválido")
    private String tokenValidacion;

    private BigDecimal montoQuery;
    private String aditionalValue54Eco;
    private String aditionalValue62Eco;
    private String accountDataAcredited;
    private String additionalCompanyCode;

    @NotNull(message = "Código 33: Se requiere confirmación explícita del resumen de pago")
    private Boolean confirmacionExplicita;

    /**
     * Metodo 2FA opcional: "PIN_CORREO" (predeterminado), "BIOMETRIA_MOVIL" o "TOTP_AUTHENTICATOR".
     */
    private String metodo2fa;

    private Boolean biometriaVerificada;

    /**
     * Modo opcional de simulacion transparente en sandbox (solo si esta habilitado en el servidor).
     */
    private Boolean simularPago;

    /**
     * Controla si ante bloqueo de IP / fallo tecnico oficial se activa el respaldo simulado (true)
     * o se expone directamente la respuesta real del proveedor (false).
     */
    private Boolean usarRespaldoSimulado;

    /**
     * Resultado esperado cuando se prueba en simulacion: "1" / "ACEPTADO" (predeterminado) o "-1" / "RECHAZADO".
     */
    @Pattern(regexp = "^(ACEPTADO|RECHAZADO|1|-1)?$", message = "Código 1: Resultado simulado no válido")
    private String resultadoSimulado;

    /**
     * Leyenda oficial del producto (si ya fue recibida en catalogo) para incluir en ticket.
     */
    @Size(max = 600, message = "Código 1: La leyenda excede la longitud permitida")
    private String leyendaProducto;

    @Pattern(regexp = "^([0-9]{6})?$", message = "Código 1: El PIN 2FA debe tener exactamente 6 dígitos")
    private String pin2fa;

    @JsonIgnore
    @AssertTrue(message = "Código 1: Se requiere código 2FA de 6 dígitos (Correo o Google Authenticator)")
    public boolean isAutorizacion2faValida() {
        if ("BIOMETRIA_MOVIL".equalsIgnoreCase(metodo2fa != null ? metodo2fa.trim() : "")) {
            return Boolean.TRUE.equals(biometriaVerificada);
        }
        return pin2fa != null && pin2fa.trim().matches("^[0-9]{6}$");
    }
}
