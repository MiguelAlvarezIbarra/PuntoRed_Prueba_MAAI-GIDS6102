package com.proyecto.servicios.model.puntored;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;

/**
 * Solicitud para validar una referencia/linea antes de habilitar la confirmacion de pago.
 */
@Data
public class ValidarReferenciaRequest {

    @NotBlank(message = "Código 1: El tipo de operación es obligatorio")
    @Pattern(regexp = "^(RECARGA|PAQUETE|RECAUDO|RECAUDO_V2|PIN)$", message = "Código 1: Tipo de operación no válido")
    private String tipoOperacion;

    @Size(max = 40)
    private String idConvenio;

    @Size(max = 40)
    private String codigoProducto;

    @Size(max = 60)
    private String codigoProveedor;

    @NotBlank(message = "Código 1: La referencia o línea a validar es obligatoria")
    @Size(max = 50, message = "Código 1: La referencia no debe exceder 50 caracteres")
    private String referencia1;

    @Size(max = 50, message = "Código 1: La referencia secundaria no debe exceder 50 caracteres")
    private String referencia2;

    @DecimalMin(value = "0.01", message = "Código 31: El monto de referencia debe ser positivo")
    @DecimalMax(value = "1000000.00", message = "Código 31: El monto de referencia excede el límite permitido")
    private BigDecimal montoReferencia;

    @Size(max = 40)
    private String codigoIac;

    @Size(max = 40)
    private String tipoCuenta;

    private Integer tipoReferencia;

    private Boolean usarRespaldoSimulado;
}
