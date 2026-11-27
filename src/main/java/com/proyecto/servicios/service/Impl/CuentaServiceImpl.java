package com.proyecto.servicios.service.Impl;

import com.proyecto.servicios.entity.sf.Cliente;
import com.proyecto.servicios.entity.sf.Cuenta;
import com.proyecto.servicios.exception.MensajeError;
import com.proyecto.servicios.exception.ValidacionException;
import com.proyecto.servicios.model.CuentaAbonoRequest;
import com.proyecto.servicios.model.CuentaData;
import com.proyecto.servicios.model.CuentaResponse;
import com.proyecto.servicios.model.ListaCuentasResponse;
import com.proyecto.servicios.model.SaldoResponse;
import com.proyecto.servicios.repositorys.sf.CuentaRepository;
import com.proyecto.servicios.service.CuentaService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

@Service
@Slf4j
public class CuentaServiceImpl implements CuentaService {

    private static final String MENSAJE_EXITO = "Exito";
    private static final String ESTATUS_ACTIVA = "ACTIVA";

    private final CuentaRepository cuentaRepository;
    private final ConcurrentHashMap<String, Object> locksPorCuenta = new ConcurrentHashMap<>();

    public CuentaServiceImpl(CuentaRepository cuentaRepository) {
        this.cuentaRepository = cuentaRepository;
    }

    @Override
    public CuentaResponse obtenerCuentaPorNumero(String numeroCuenta) {
        log.info("Inicio obtenerCuentaPorNumero - numeroCuenta={}", numeroCuenta);
        Cuenta cuenta = cuentaRepository.findByNumeroCuenta(numeroCuenta)
                .orElseThrow(() -> new ValidacionException(MensajeError.CUENTA_NO_ENCONTRADA));

        CuentaResponse response = new CuentaResponse();
        response.setCuenta(toData(cuenta));
        response.setCodigo(0);
        response.setMensaje(MENSAJE_EXITO);
        log.info("Fin obtenerCuentaPorNumero - numeroCuenta={}", numeroCuenta);
        return response;
    }

    @Override
    public ListaCuentasResponse obtenerCuentasActivas() {
        List<CuentaData> data = cuentaRepository.findByEstatus(ESTATUS_ACTIVA).stream()
                .map(this::toData)
                .toList();
        ListaCuentasResponse response = new ListaCuentasResponse();
        response.setCuentas(data);
        response.setCodigo(0);
        response.setMensaje(MENSAJE_EXITO);
        return response;
    }

    @Override
    public ListaCuentasResponse obtenerCuentasActivasPorCliente(Integer clienteId) {
        List<CuentaData> data = cuentaRepository.findByCliente_Id(clienteId).stream()
                .filter(c -> ESTATUS_ACTIVA.equalsIgnoreCase(c.getEstatus()))
                .map(this::toData)
                .toList();
        ListaCuentasResponse response = new ListaCuentasResponse();
        response.setCuentas(data);
        response.setCodigo(0);
        response.setMensaje(MENSAJE_EXITO);
        return response;
    }

    @Override
    public boolean cuentaPerteneceACliente(String numeroCuenta, Integer clienteId) {
        if (numeroCuenta == null || clienteId == null) {
            return false;
        }
        return cuentaRepository.findByNumeroCuenta(numeroCuenta.trim())
                .map(c -> c.getCliente() != null && clienteId.equals(c.getCliente().getId()))
                .orElse(false);
    }

    @Override
    public SaldoResponse consultarSaldo(String numeroCuenta) {
        log.info("Inicio consultarSaldo - numeroCuenta={}", numeroCuenta);
        Cuenta cuenta = cuentaRepository.findByNumeroCuenta(numeroCuenta)
                .orElseThrow(() -> new ValidacionException(MensajeError.CUENTA_NO_ENCONTRADA));
        SaldoResponse response = new SaldoResponse();
        response.setNumeroCuenta(cuenta.getNumeroCuenta());
        response.setSaldo(cuenta.getSaldo());
        response.setCodigo(0);
        response.setMensaje(MENSAJE_EXITO);
        log.info("Fin consultarSaldo - numeroCuenta={}", numeroCuenta);
        return response;
    }

    @Override
    @Transactional
    public SaldoResponse abonarSaldo(CuentaAbonoRequest request) {
        String cuentaKey = request.getNumeroCuenta().trim();
        Object lock = locksPorCuenta.computeIfAbsent(cuentaKey, k -> new Object());
        synchronized (lock) {
            log.info("Inicio abonarSaldo - numeroCuenta={}", cuentaKey);
            Cuenta cuenta = cuentaRepository.findByNumeroCuenta(cuentaKey)
                    .orElseThrow(() -> new ValidacionException(MensajeError.CUENTA_NO_ENCONTRADA));

            Cliente cliente = cuenta.getCliente();
            if (cliente == null || Boolean.FALSE.equals(cliente.getActivo()) || !ESTATUS_ACTIVA.equalsIgnoreCase(cuenta.getEstatus())) {
                throw new ValidacionException(MensajeError.CLIENTE_INACTIVO_MODIFICACION);
            }

            BigDecimal montoLimpio = request.getMonto().setScale(2, RoundingMode.HALF_UP);
            BigDecimal saldoBase = cuenta.getSaldo() != null ? cuenta.getSaldo() : BigDecimal.ZERO;
            cuenta.setSaldo(saldoBase.add(montoLimpio).setScale(2, RoundingMode.HALF_UP));
            cuentaRepository.save(cuenta);

            SaldoResponse response = new SaldoResponse();
            response.setNumeroCuenta(cuenta.getNumeroCuenta());
            response.setSaldo(cuenta.getSaldo());
            response.setCodigo(0);
            response.setMensaje("Abono realizado correctamente");
            log.info("Fin abonarSaldo - numeroCuenta={}", cuentaKey);
            return response;
        }
    }

    private CuentaData toData(Cuenta cuenta) {
        CuentaData data = new CuentaData();
        data.setId(cuenta.getId());
        data.setClienteId(cuenta.getCliente().getId());
        data.setNumeroCuenta(cuenta.getNumeroCuenta());
        data.setSaldo(cuenta.getSaldo());
        data.setEstatus(cuenta.getEstatus());
        data.setFechaApertura(cuenta.getFechaApertura());
        return data;
    }
}
