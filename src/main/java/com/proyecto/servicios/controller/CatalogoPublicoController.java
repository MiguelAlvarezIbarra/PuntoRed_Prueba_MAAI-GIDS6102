package com.proyecto.servicios.controller;

import com.proyecto.servicios.model.catalogo.CodigoPostalRequest;
import com.proyecto.servicios.model.catalogo.CodigoPostalResponse;
import com.proyecto.servicios.model.catalogo.CorreoCheckRequest;
import com.proyecto.servicios.model.catalogo.CorreoCheckResponse;
import com.proyecto.servicios.model.catalogo.RegistroCatalogosResponse;
import com.proyecto.servicios.service.RegistroCatalogoService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Endpoints publicos de catalogos para registro (paises, profesiones, rangos salariales,
 * entidades federativas y autocompletado por codigo postal).
 */
@RestController
@RequestMapping("/api/catalogos-registro")
public class CatalogoPublicoController {

    private final RegistroCatalogoService registroCatalogoService;

    public CatalogoPublicoController(RegistroCatalogoService registroCatalogoService) {
        this.registroCatalogoService = registroCatalogoService;
    }

    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<RegistroCatalogosResponse> obtenerCatalogosRegistro() {
        return new ResponseEntity<>(registroCatalogoService.obtenerCatalogosRegistro(), HttpStatus.OK);
    }

    @PostMapping(
            value = "/codigo-postal",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<CodigoPostalResponse> consultarCodigoPostal(
            @Valid @RequestBody CodigoPostalRequest request) {
        return new ResponseEntity<>(
                registroCatalogoService.consultarCodigoPostal(request.getCodigoPostal()),
                HttpStatus.OK
        );
    }

    @PostMapping(
            value = "/verificar-correo",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<CorreoCheckResponse> verificarCorreo(
            @Valid @RequestBody CorreoCheckRequest request) {
        return new ResponseEntity<>(
                registroCatalogoService.verificarCorreoDisponible(request.getCorreo()),
                HttpStatus.OK
        );
    }
}
