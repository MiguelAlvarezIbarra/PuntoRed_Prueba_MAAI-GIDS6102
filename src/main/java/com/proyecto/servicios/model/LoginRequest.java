package com.proyecto.servicios.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class LoginRequest {

    @NotBlank(message = "El correo es obligatorio")
    @Pattern(
            regexp = "^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,15}$",
            message = "El correo debe tener un formato valido sin espacios"
    )
    @Size(max = 100, message = "El correo no debe exceder 100 caracteres")
    private String correo;

    @NotBlank(message = "El password es obligatorio")
    @Pattern(regexp = "^\\S.*\\S$|^\\S$", message = "La contraseña no puede iniciar ni terminar con espacios ni contener solo espacios")
    @Size(min = 1, max = 128, message = "La contraseña no debe exceder 128 caracteres")
    private String password;

    @Pattern(regexp = "^([0-9]{6})?$", message = "El código de Google Authenticator debe tener 6 dígitos")
    private String codigoTotp;

    @Size(max = 20, message = "El canal excede la longitud permitida")
    private String canal;
}
