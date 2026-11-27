package com.proyecto.servicios.controller;

import com.proyecto.servicios.config.SeguridadGuard;
import com.proyecto.servicios.config.SeguridadGuard.InfoToken;
import com.proyecto.servicios.exception.MensajeError;
import com.proyecto.servicios.exception.ValidacionException;
import com.proyecto.servicios.model.CuentaAbonoRequest;
import com.proyecto.servicios.model.CuentaConsultaRequest;
import com.proyecto.servicios.model.CuentaResponse;
import com.proyecto.servicios.model.ListaCuentasResponse;
import com.proyecto.servicios.model.SaldoResponse;
import com.proyecto.servicios.service.CuentaService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/cuentas")
public class CuentaController {

    private final CuentaService cuentaService;
    private final SeguridadGuard seguridadGuard;

    public CuentaController(CuentaService cuentaService, SeguridadGuard seguridadGuard) {
        this.cuentaService = cuentaService;
        this.seguridadGuard = seguridadGuard;
    }

    @PostMapping(value = "/consulta", produces = MediaType.APPLICATION_JSON_VALUE, consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<CuentaResponse> obtenerCuenta(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @Valid @RequestBody CuentaConsultaRequest request) {
        InfoToken info = seguridadGuard.exigirToken(authorization);
        validarAccesoCuenta(info, request.getNumeroCuenta());
        return new ResponseEntity<>(cuentaService.obtenerCuentaPorNumero(request.getNumeroCuenta()), HttpStatus.OK);
    }

    @GetMapping(value = "/activas", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ListaCuentasResponse> obtenerActivas(
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        InfoToken info = seguridadGuard.exigirToken(authorization);
        ListaCuentasResponse body = info.esAdmin()
                ? cuentaService.obtenerCuentasActivas()
                : cuentaService.obtenerCuentasActivasPorCliente(info.getClienteId());
        return new ResponseEntity<>(body, HttpStatus.OK);
    }

    @PostMapping(value = "/saldo", produces = MediaType.APPLICATION_JSON_VALUE, consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<SaldoResponse> consultarSaldo(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @Valid @RequestBody CuentaConsultaRequest request) {
        InfoToken info = seguridadGuard.exigirToken(authorization);
        validarAccesoCuenta(info, request.getNumeroCuenta());
        return new ResponseEntity<>(cuentaService.consultarSaldo(request.getNumeroCuenta()), HttpStatus.OK);
    }

    @PostMapping(value = "/abonar", produces = MediaType.APPLICATION_JSON_VALUE, consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<SaldoResponse> abonarSaldo(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @Valid @RequestBody CuentaAbonoRequest request) {
        InfoToken info = seguridadGuard.exigirToken(authorization);
        validarAccesoCuenta(info, request.getNumeroCuenta());
        return new ResponseEntity<>(cuentaService.abonarSaldo(request), HttpStatus.OK);
    }

    private void validarAccesoCuenta(InfoToken info, String numeroCuenta) {
        if (!info.esAdmin() && !cuentaService.cuentaPerteneceACliente(numeroCuenta, info.getClienteId())) {
            throw new ValidacionException(MensajeError.ACCESO_DENEGADO);
        }
    }
}
