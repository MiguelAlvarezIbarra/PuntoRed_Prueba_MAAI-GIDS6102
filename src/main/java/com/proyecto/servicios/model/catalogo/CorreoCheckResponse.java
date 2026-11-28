package com.proyecto.servicios.model.catalogo;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class CorreoCheckResponse {
    private Integer codigo;
    private String mensaje;
    private String correo;
    private boolean registrado;
    private boolean disponible;
}
