package com.proyecto.servicios.model.puntored;

import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * Criterios opcionales para consultar el catalogo dinamico de Puntored.
 */
@Data
public class CatalogoBusquedaRequest {
    @Size(max = 30)
    private String tipoOperacion;
    @Size(max = 100)
    private String categoria;
    @Size(max = 40)
    private String idCategoriaRecaudo;
    @Size(max = 40)
    private String idTipoPin;
    @Size(max = 40)
    private String idSubcategoriaPin;
    @Size(max = 100)
    private String texto;
    private Boolean forzarRecarga;
    private Boolean usarRespaldoSimulado;
}
