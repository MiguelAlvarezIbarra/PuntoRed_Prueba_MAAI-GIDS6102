package com.proyecto.servicios.model.puntored;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * Filtros opcionales para consultar el historial de pagos del usuario autenticado.
 */
@Data
public class HistorialPagosRequest {
    @Size(max = 30)
    private String numeroCuenta;
    @Size(max = 30)
    private String estado;
    @Size(max = 30)
    private String tipoOperacion;
    @Min(1)
    @Max(200)
    private Integer limite;
}
