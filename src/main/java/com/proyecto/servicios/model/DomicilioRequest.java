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
public class DomicilioRequest {

    @NotBlank(message = "La calle es obligatoria")
    @Pattern(
            regexp = "^(?=.{3,100}$)[\\p{L}0-9.,#()'/-]+(?: [\\p{L}0-9.,#()'/-]+)*$",
            message = "La calle debe tener entre 3 y 100 caracteres validos"
    )
    private String calle;

    @NotBlank(message = "El numero exterior es obligatorio")
    @Pattern(
            regexp = "^(?=.{1,20}$)[\\p{L}0-9.#/-]+(?: [\\p{L}0-9.#/-]+)*$",
            message = "El numero exterior contiene caracteres o espacios invalidos"
    )
    private String numeroExterior;

    @Pattern(
            regexp = "^(?:(?=.{1,20}$)[\\p{L}0-9.#/-]+(?: [\\p{L}0-9.#/-]+)*)?$",
            message = "El numero interior contiene caracteres o espacios invalidos"
    )
    private String numeroInterior;

    @NotBlank(message = "La colonia es obligatoria")
    @Pattern(
            regexp = "^(?=.{3,100}$)[\\p{L}0-9.,#()'/-]+(?: [\\p{L}0-9.,#()'/-]+)*$",
            message = "La colonia debe tener entre 3 y 100 caracteres validos"
    )
    private String colonia;

    @NotBlank(message = "El municipio es obligatorio")
    @Pattern(
            regexp = "^(?=.{3,80}$)[\\p{L}0-9.,()'/-]+(?: [\\p{L}0-9.,()'/-]+)*$",
            message = "El municipio debe tener entre 3 y 80 caracteres validos"
    )
    private String municipio;

    @NotBlank(message = "El estado es obligatorio")
    @Pattern(
            regexp = "^(?=.{3,80}$)[\\p{L}0-9.,()'/-]+(?: [\\p{L}0-9.,()'/-]+)*$",
            message = "El estado debe tener entre 3 y 80 caracteres validos"
    )
    private String estado;

    @NotBlank(message = "El codigo postal es obligatorio")
    @Pattern(regexp = "^\\d{5}$", message = "El codigo postal debe contener exactamente 5 digitos")
    private String codigoPostal;

    @NotBlank(message = "El pais es obligatorio")
    @Size(max = 60, message = "El pais no debe exceder 60 caracteres")
    private String pais;
}
