package com.proyecto.servicios.model.catalogo;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class RegistroCatalogosResponse {
    private Integer codigo;
    private String mensaje;
    private String fuentePaises;
    private List<String> paises;
    private List<String> nacionalidades;
    private List<String> profesiones;
    private List<RangoIngresoItem> rangosIngreso;
    private List<EntidadFederativaItem> estadosMexico;

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RangoIngresoItem {
        private String id;
        private String etiqueta;
        private BigDecimal valor;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    public static class EntidadFederativaItem {
        private String clave;
        private String nombre;
    }
}
