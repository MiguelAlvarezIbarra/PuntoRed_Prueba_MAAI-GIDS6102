package com.proyecto.servicios.model.catalogo;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class CorreoCheckRequest {
    @NotBlank(message = "El correo es obligatorio")
    @Size(max = 100, message = "El correo no debe exceder 100 caracteres")
    private String correo;
}
