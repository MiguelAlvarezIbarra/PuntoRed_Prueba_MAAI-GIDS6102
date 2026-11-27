package com.proyecto.servicios.model;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;

/**
 * Filtros de la busqueda dinamica de clientes para el endpoint unico de consulta.
 * Todos los campos son opcionales y se combinan con AND mediante Criteria API (Specification).
 */
@Getter
@Setter
@NoArgsConstructor
public class ClienteSearchRequest {
    @Size(max = 100)
    private String nombre;
    @Size(max = 20)
    private String rfc;
    @Size(max = 20)
    private String curp;
    @JsonAlias("cuenta")
    @Size(max = 25)
    private String numeroCuenta;
    @Size(max = 100)
    private String correo;

    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd")
    private LocalDate fechaDesde;

    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd")
    private LocalDate fechaHasta;

    private Boolean activo;
}
