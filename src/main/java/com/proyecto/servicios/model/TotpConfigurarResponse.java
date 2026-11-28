package com.proyecto.servicios.model;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class TotpConfigurarResponse extends GenericResponse {
    private boolean activo;
    private String secretoManual;
    private String otpauthUri;
    private String cuenta;
    private String emisor;
}
