package com.proyecto.servicios.model.catalogo;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class CodigoPostalResponse {
    private Integer codigo;
    private String mensaje;
    private boolean encontrado;
    private String codigoPostal;
    private String estado;
    private String municipio;
    private List<String> colonias;
    private String fuente;
}
