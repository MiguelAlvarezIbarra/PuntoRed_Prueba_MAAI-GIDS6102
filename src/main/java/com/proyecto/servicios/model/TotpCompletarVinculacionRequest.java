package com.proyecto.servicios.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class TotpCompletarVinculacionRequest {

    @NotBlank(message = "El token de configuración es obligatorio")
    private String setupToken;

    @NotBlank(message = "El código de Google Authenticator es obligatorio")
    @Pattern(regexp = "^[0-9]{6}$", message = "El código de Google Authenticator debe tener exactamente 6 dígitos")
    private String codigoTotp;
}
