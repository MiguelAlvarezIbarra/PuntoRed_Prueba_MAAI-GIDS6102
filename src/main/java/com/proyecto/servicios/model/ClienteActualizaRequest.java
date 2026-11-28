package com.proyecto.servicios.model;

import com.proyecto.servicios.util.ValidEmailDomain;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * DTO para la actualizacion de clientes.
 * El RFC identifica al cliente a actualizar.
 * Campos controlados por el servidor como id, curp, cuenta, fechaRegistro y activo
 * no se pueden alterar a traves de este DTO.
 */
@Getter
@Setter
@NoArgsConstructor
public class ClienteActualizaRequest {

    @NotBlank(message = "El RFC del cliente a actualizar es obligatorio")
    @Pattern(
            regexp = "^[A-ZÑ&]{3,4}\\d{6}[A-Z0-9]{2,3}$",
            message = "El RFC debe tener formato valido de 12 o 13 caracteres"
    )
    private String rfc;

    @NotBlank(message = "El nombre es obligatorio")
    @Pattern(regexp = "^(?=.{3,50}$)[\\p{L}]+(?: [\\p{L}]+)*$", message = "El nombre solo permite letras con un solo espacio entre palabras (3 a 50 caracteres)")
    private String nombre;

    @Pattern(regexp = "^(?:(?=.{3,50}$)[\\p{L}]+(?: [\\p{L}]+)*)?$", message = "El segundo nombre debe tener al menos 3 letras y un solo espacio entre palabras")
    private String segundoNombre;

    @Pattern(regexp = "^(?:(?=.{3,80}$)[\\p{L}]+(?: [\\p{L}]+)*)?$", message = "Los nombres adicionales deben tener entre 3 y 80 letras con un solo espacio entre palabras")
    private String tercerNombre;

    @NotBlank(message = "El apellido paterno es obligatorio")
    @Pattern(regexp = "^(?=.{3,50}$)[\\p{L}]+(?: [\\p{L}]+)*$", message = "El apellido paterno solo permite letras con un solo espacio entre palabras (3 a 50 caracteres)")
    private String apellidoPaterno;

    @NotBlank(message = "El apellido materno es obligatorio")
    @Pattern(regexp = "^(?=.{3,50}$)[\\p{L}]+(?: [\\p{L}]+)*$", message = "El apellido materno solo permite letras con un solo espacio entre palabras (3 a 50 caracteres)")
    private String apellidoMaterno;

    @NotBlank(message = "El sexo es obligatorio")
    @Pattern(regexp = "^[HM]$", message = "El sexo debe ser 'H' o 'M'")
    private String sexo;

    @NotBlank(message = "La nacionalidad es obligatoria")
    @Size(max = 60, message = "La nacionalidad no debe exceder 60 caracteres")
    private String nacionalidad;

    @NotBlank(message = "El estado civil es obligatorio")
    @Pattern(
            regexp = "^(Soltero|Casado|Divorciado|Viudo|Union Libre)$",
            message = "El estado civil debe ser uno de: Soltero, Casado, Divorciado, Viudo, Union Libre"
    )
    private String estadoCivil;

    @NotBlank(message = "El correo es obligatorio")
    @ValidEmailDomain(message = "El correo debe incluir un dominio valido (por ejemplo @gmail.com o @empresa.mx)")
    @Size(max = 100, message = "El correo no debe exceder 100 caracteres")
    private String correo;

    @NotBlank(message = "El telefono movil es obligatorio")
    @Pattern(regexp = "^\\d{10}$", message = "El telefono movil debe contener exactamente 10 digitos")
    private String telefonoMovil;

    @Pattern(regexp = "^(\\d{10})?$", message = "El telefono alternativo debe contener exactamente 10 digitos")
    private String telefonoAlternativo;

    @NotBlank(message = "La ocupacion es obligatoria")
    @Pattern(
            regexp = "^(?=.{3,80}$)[\\p{L}0-9.,&()'/-]+(?: [\\p{L}0-9.,&()'/-]+)*$",
            message = "La ocupacion requiere entre 3 y 80 caracteres validos"
    )
    private String ocupacion;

    @NotBlank(message = "La empresa es obligatoria")
    @Pattern(
            regexp = "^(?=.{3,80}$)[\\p{L}0-9.,&()'/-]+(?: [\\p{L}0-9.,&()'/-]+)*$",
            message = "La empresa requiere entre 3 y 80 caracteres validos"
    )
    private String empresa;

    @NotNull(message = "El ingreso mensual es obligatorio")
    @DecimalMin(value = "0.01", message = "El ingreso mensual debe ser mayor a cero")
    @DecimalMax(value = "99999999.99", message = "El ingreso mensual excede el limite permitido")
    @Digits(integer = 8, fraction = 2, message = "Formato de dinero inválido (máximo 2 decimales)")
    private BigDecimal ingresoMensual;

    @NotNull(message = "El domicilio es obligatorio")
    @Valid
    private DomicilioRequest domicilio;
}
