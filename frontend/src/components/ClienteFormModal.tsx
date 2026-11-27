import React, { useMemo, useState } from 'react';
import { CAT_NACIONALIDADES, CAT_PAISES, ESTADOS_CIVILES } from '../constants/catalogs';
import type {
  AdminClienteRequest,
  ClienteActualizaRequest,
  ClienteData,
  ClienteRequest,
} from '../types/api';
import { calcularPrefijoRfcCurp, esMayorDeEdad } from '../utils/formatters';
import {
  isStrictEmail,
  sanitizeDecimalInput,
  sanitizeDigitsOnly,
  sanitizeNameInput,
  sanitizeNoSpaces,
  sanitizeSingleSpaceText,
} from '../utils/inputSanitizers';

export type ClienteFormMode = 'public-register' | 'admin-create' | 'edit';

interface ClienteFormModalProps {
  mode: ClienteFormMode;
  initialCliente?: ClienteData | null;
  submitting: boolean;
  onCancel: () => void;
  onSubmitPublic?: (payload: ClienteRequest) => Promise<void>;
  onSubmitAdmin?: (payload: AdminClienteRequest) => Promise<void>;
  onSubmitUpdate?: (payload: ClienteActualizaRequest) => Promise<void>;
}

export const ClienteFormModal: React.FC<ClienteFormModalProps> = ({
  mode,
  initialCliente,
  submitting,
  onCancel,
  onSubmitPublic,
  onSubmitAdmin,
  onSubmitUpdate,
}) => {
  const isEdit = mode === 'edit';
  const isAdminCreate = mode === 'admin-create';

  const [nombre, setNombre] = useState(initialCliente?.nombre || '');
  const [segundoNombre, setSegundoNombre] = useState(initialCliente?.segundoNombre || '');
  const [apellidoPaterno, setApellidoPaterno] = useState(initialCliente?.apellidoPaterno || '');
  const [apellidoMaterno, setApellidoMaterno] = useState(initialCliente?.apellidoMaterno || '');
  const [fechaNacimiento, setFechaNacimiento] = useState(initialCliente?.fechaNacimiento || '');
  const [curp, setCurp] = useState(initialCliente?.curp || '');
  const [rfc, setRfc] = useState(initialCliente?.rfc || '');
  const [sexo, setSexo] = useState<'H' | 'M'>(initialCliente?.sexo || 'H');
  const [nacionalidad, setNacionalidad] = useState(initialCliente?.nacionalidad || 'Mexicano');
  const [estadoCivil, setEstadoCivil] = useState(initialCliente?.estadoCivil || 'Soltero');
  const [correo, setCorreo] = useState(initialCliente?.correo || '');
  const [telefonoMovil, setTelefonoMovil] = useState(initialCliente?.telefonoMovil || '');
  const [telefonoAlternativo, setTelefonoAlternativo] = useState(
    initialCliente?.telefonoAlternativo || '',
  );
  const [ocupacion, setOcupacion] = useState(initialCliente?.ocupacion || '');
  const [empresa, setEmpresa] = useState(initialCliente?.empresa || '');
  const [ingresoMensual, setIngresoMensual] = useState(
    initialCliente?.ingresoMensual ? String(initialCliente.ingresoMensual) : '',
  );
  const [password, setPassword] = useState('');
  const [rol, setRol] = useState<1 | 2>(2);

  // Domicilio
  const [calle, setCalle] = useState(initialCliente?.domicilio?.calle || '');
  const [numeroExterior, setNumeroExterior] = useState(
    initialCliente?.domicilio?.numeroExterior || '',
  );
  const [numeroInterior, setNumeroInterior] = useState(
    initialCliente?.domicilio?.numeroInterior || '',
  );
  const [colonia, setColonia] = useState(initialCliente?.domicilio?.colonia || '');
  const [municipio, setMunicipio] = useState(initialCliente?.domicilio?.municipio || '');
  const [estado, setEstado] = useState(initialCliente?.domicilio?.estado || '');
  const [codigoPostal, setCodigoPostal] = useState(initialCliente?.domicilio?.codigoPostal || '');
  const [pais, setPais] = useState(initialCliente?.domicilio?.pais || 'México');

  const [localError, setLocalError] = useState('');

  const prefijoEsperado = useMemo(() => {
    const fechaBase = isEdit ? initialCliente?.fechaNacimiento || '' : fechaNacimiento;
    return calcularPrefijoRfcCurp(nombre, apellidoPaterno, apellidoMaterno, fechaBase);
  }, [nombre, apellidoPaterno, apellidoMaterno, fechaNacimiento, isEdit, initialCliente]);

  const handleFormSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setLocalError('');

    const nomClean = nombre.trim();
    const segClean = segundoNombre.trim();
    const patClean = apellidoPaterno.trim();
    const matClean = apellidoMaterno.trim();
    const correoClean = sanitizeNoSpaces(correo, 100);
    const curpClean = sanitizeNoSpaces(curp, 18).toUpperCase();
    const rfcClean = sanitizeNoSpaces(rfc, 13).toUpperCase();

    if (nomClean.length < 3 || patClean.length < 3 || matClean.length < 3) {
      setLocalError('Nombre y apellidos requieren al menos 3 letras y máximo un espacio entre palabras.');
      return;
    }

    if (!isEdit && !esMayorDeEdad(fechaNacimiento)) {
      setLocalError('El cliente debe ser mayor de edad (18 años o más).');
      return;
    }

    if (!isStrictEmail(correoClean)) {
      setLocalError('Ingresa un correo electrónico válido sin espacios.');
      return;
    }

    if (!isEdit && !/^[A-Z]{4}\d{6}[HM][A-Z]{5}[A-Z0-9]\d$/.test(curpClean)) {
      setLocalError('La CURP debe tener los 18 caracteres del formato oficial.');
      return;
    }

    if (!/^[A-ZÑ&]{3,4}\d{6}[A-Z0-9]{2,3}$/.test(rfcClean)) {
      setLocalError('El RFC debe tener 12 o 13 caracteres válidos.');
      return;
    }

    if (!/^\d{10}$/.test(telefonoMovil)) {
      setLocalError('El teléfono móvil debe tener exactamente 10 dígitos.');
      return;
    }

    if (telefonoAlternativo && !/^\d{10}$/.test(telefonoAlternativo)) {
      setLocalError('El teléfono alternativo debe tener 10 dígitos.');
      return;
    }

    if (!/^\d{5}$/.test(codigoPostal)) {
      setLocalError('El código postal debe tener exactamente 5 dígitos.');
      return;
    }

    if (!isEdit && (password.length < 8 || password.length > 72 || /\s/.test(password))) {
      setLocalError('La contraseña debe tener entre 8 y 72 caracteres sin espacios en blanco.');
      return;
    }

    const ingresoNum = Number.parseFloat(ingresoMensual);
    if (!Number.isFinite(ingresoNum) || ingresoNum <= 0 || ingresoNum > 99999999.99) {
      setLocalError('El ingreso mensual debe ser mayor a cero y menor a $100,000,000.');
      return;
    }

    if (!ocupacion.trim() || ocupacion.trim().length < 2 || !empresa.trim() || empresa.trim().length < 2) {
      setLocalError('Ocupación y empresa requieren al menos 2 caracteres válidos.');
      return;
    }

    if (
      calle.trim().length < 2 ||
      !numeroExterior.trim() ||
      colonia.trim().length < 2 ||
      municipio.trim().length < 2 ||
      estado.trim().length < 2
    ) {
      setLocalError('Completa todos los campos obligatorios del domicilio sin dejar espacios vacíos.');
      return;
    }

    const domicilio = {
      calle: calle.trim(),
      numeroExterior: numeroExterior.trim(),
      ...(numeroInterior.trim() ? { numeroInterior: numeroInterior.trim() } : {}),
      colonia: colonia.trim(),
      municipio: municipio.trim(),
      estado: estado.trim(),
      codigoPostal: codigoPostal.trim(),
      pais,
    };

    if (isEdit && onSubmitUpdate) {
      const payload: ClienteActualizaRequest = {
        rfc: rfcClean,
        nombre: nomClean,
        ...(segClean ? { segundoNombre: segClean } : {}),
        apellidoPaterno: patClean,
        apellidoMaterno: matClean,
        sexo,
        nacionalidad,
        estadoCivil,
        correo: correoClean,
        telefonoMovil,
        ...(telefonoAlternativo ? { telefonoAlternativo } : {}),
        ocupacion: ocupacion.trim(),
        empresa: empresa.trim(),
        ingresoMensual: Number(ingresoNum.toFixed(2)),
        domicilio,
      };
      await onSubmitUpdate(payload);
      return;
    }

    const basePayload: ClienteRequest = {
      nombre: nomClean,
      ...(segClean ? { segundoNombre: segClean } : {}),
      apellidoPaterno: patClean,
      apellidoMaterno: matClean,
      fechaNacimiento,
      curp: curpClean,
      rfc: rfcClean,
      sexo,
      nacionalidad,
      estadoCivil,
      correo: correoClean,
      telefonoMovil,
      ...(telefonoAlternativo ? { telefonoAlternativo } : {}),
      ocupacion: ocupacion.trim(),
      empresa: empresa.trim(),
      ingresoMensual: Number(ingresoNum.toFixed(2)),
      domicilio,
      password,
    };

    if (isAdminCreate && onSubmitAdmin) {
      await onSubmitAdmin({ ...basePayload, rol });
    } else if (onSubmitPublic) {
      await onSubmitPublic(basePayload);
    }
  };

  const title = isEdit
    ? `Actualizar Cliente (${rfc})`
    : isAdminCreate
      ? 'Alta de Usuario por Administrador'
      : 'Registro de Nuevo Cliente';

  return (
    <div
      className="modal d-block"
      tabIndex={-1}
      style={{ backgroundColor: 'rgba(10, 22, 40, 0.72)' }}
      role="dialog"
    >
      <div className="modal-dialog modal-xl modal-dialog-scrollable modal-dialog-centered">
        <form className="modal-content pr-card border-0" onSubmit={handleFormSubmit}>
          <div className="modal-header border-bottom">
            <div>
              <h5 className="modal-title fw-bold mb-0">{title}</h5>
              <small className="text-body-secondary">
                Todos los campos cumplen con las validaciones del modelo y catálogos oficiales.
              </small>
            </div>
            <button type="button" className="btn-close" onClick={onCancel} aria-label="Cerrar" />
          </div>

          <div className="modal-body">
            {localError && (
              <div className="alert alert-danger py-2 small fw-medium">{localError}</div>
            )}

            {prefijoEsperado && (
              <div className="alert alert-info py-2 px-3 small d-flex align-items-center gap-2 mb-3">
                <i className="bi bi-shield-check fs-5" />
                <span>
                  Prefijo oficial calculado para RFC/CURP: <strong className="pr-account-number">{prefijoEsperado}</strong>
                </span>
              </div>
            )}

            {/* Datos personales */}
            <h6 className="text-uppercase text-primary fw-bold small mb-2">
              <i className="bi bi-person-vcard me-1" /> Datos Personales e Identidad
            </h6>
            <div className="row g-3 mb-4">
              <div className="col-md-3">
                <label className="form-label small fw-semibold">Nombre *</label>
                <input
                  type="text"
                  className="form-control"
                  value={nombre}
                  onChange={(e) => setNombre(sanitizeNameInput(e.target.value, 50))}
                  onBlur={() => setNombre((v) => v.trim())}
                  minLength={3}
                  maxLength={50}
                  required
                />
              </div>
              <div className="col-md-3">
                <label className="form-label small fw-semibold">Segundo Nombre</label>
                <input
                  type="text"
                  className="form-control"
                  value={segundoNombre}
                  onChange={(e) => setSegundoNombre(sanitizeNameInput(e.target.value, 50))}
                  onBlur={() => setSegundoNombre((v) => v.trim())}
                  maxLength={50}
                />
              </div>
              <div className="col-md-3">
                <label className="form-label small fw-semibold">Apellido Paterno *</label>
                <input
                  type="text"
                  className="form-control"
                  value={apellidoPaterno}
                  onChange={(e) => setApellidoPaterno(sanitizeNameInput(e.target.value, 50))}
                  onBlur={() => setApellidoPaterno((v) => v.trim())}
                  minLength={3}
                  maxLength={50}
                  required
                />
              </div>
              <div className="col-md-3">
                <label className="form-label small fw-semibold">Apellido Materno *</label>
                <input
                  type="text"
                  className="form-control"
                  value={apellidoMaterno}
                  onChange={(e) => setApellidoMaterno(sanitizeNameInput(e.target.value, 50))}
                  onBlur={() => setApellidoMaterno((v) => v.trim())}
                  minLength={3}
                  maxLength={50}
                  required
                />
              </div>

              {!isEdit && (
                <div className="col-md-3">
                  <label className="form-label small fw-semibold">Fecha Nacimiento *</label>
                  <input
                    type="date"
                    className="form-control"
                    value={fechaNacimiento}
                    onChange={(e) => setFechaNacimiento(e.target.value)}
                    required
                  />
                </div>
              )}

              {!isEdit && (
                <div className="col-md-4">
                  <label className="form-label small fw-semibold">CURP (18 caracteres) *</label>
                  <input
                    type="text"
                    className="form-control text-uppercase pr-account-number"
                    value={curp}
                    onChange={(e) =>
                      setCurp(
                        sanitizeNoSpaces(e.target.value, 18)
                          .toUpperCase()
                          .replace(/[^A-Z0-9]/g, ''),
                      )
                    }
                    minLength={18}
                    maxLength={18}
                    placeholder="AAAA000000HDFRRR01"
                    required
                  />
                </div>
              )}

              <div className="col-md-3">
                <label className="form-label small fw-semibold">RFC (12-13 caracteres) *</label>
                <input
                  type="text"
                  className="form-control text-uppercase pr-account-number"
                  value={rfc}
                  onChange={(e) =>
                    setRfc(
                      sanitizeNoSpaces(e.target.value, 13)
                        .toUpperCase()
                        .replace(/[^A-ZÑ&0-9]/g, ''),
                    )
                  }
                  minLength={12}
                  maxLength={13}
                  readOnly={isEdit}
                  placeholder="AAAA000000ABC"
                  required
                />
              </div>

              <div className="col-md-2">
                <label className="form-label small fw-semibold">Sexo *</label>
                <select
                  className="form-select"
                  value={sexo}
                  onChange={(e) => setSexo(e.target.value as 'H' | 'M')}
                >
                  <option value="H">H (Hombre)</option>
                  <option value="M">M (Mujer)</option>
                </select>
              </div>

              <div className="col-md-3">
                <label className="form-label small fw-semibold">Nacionalidad *</label>
                <select
                  className="form-select"
                  value={nacionalidad}
                  onChange={(e) => setNacionalidad(e.target.value)}
                >
                  {CAT_NACIONALIDADES.map((nac) => (
                    <option key={nac} value={nac}>
                      {nac}
                    </option>
                  ))}
                </select>
              </div>

              <div className="col-md-3">
                <label className="form-label small fw-semibold">Estado Civil *</label>
                <select
                  className="form-select"
                  value={estadoCivil}
                  onChange={(e) => setEstadoCivil(e.target.value)}
                >
                  {ESTADOS_CIVILES.map((ec) => (
                    <option key={ec} value={ec}>
                      {ec}
                    </option>
                  ))}
                </select>
              </div>

              {isAdminCreate && (
                <div className="col-md-3">
                  <label className="form-label small fw-semibold">Rol del Usuario *</label>
                  <select
                    className="form-select"
                    value={rol}
                    onChange={(e) => setRol(Number(e.target.value) as 1 | 2)}
                  >
                    <option value={2}>2 - Usuario Normal (Cliente)</option>
                    <option value={1}>1 - Administrador</option>
                  </select>
                </div>
              )}
            </div>

            {/* Contacto y Laboral */}
            <h6 className="text-uppercase text-primary fw-bold small mb-2">
              <i className="bi bi-briefcase me-1" /> Contacto e Información Laboral
            </h6>
            <div className="row g-3 mb-4">
              <div className="col-md-4">
                <label className="form-label small fw-semibold">Correo Electrónico *</label>
                <input
                  type="email"
                  className="form-control"
                  value={correo}
                  onChange={(e) => setCorreo(sanitizeNoSpaces(e.target.value, 100))}
                  maxLength={100}
                  required
                />
              </div>
              <div className="col-md-2">
                <label className="form-label small fw-semibold">Tel. Móvil (10) *</label>
                <input
                  type="tel"
                  inputMode="numeric"
                  className="form-control"
                  value={telefonoMovil}
                  onChange={(e) => setTelefonoMovil(sanitizeDigitsOnly(e.target.value, 10))}
                  pattern="\d{10}"
                  maxLength={10}
                  required
                />
              </div>
              <div className="col-md-2">
                <label className="form-label small fw-semibold">Tel. Alternativo</label>
                <input
                  type="tel"
                  inputMode="numeric"
                  className="form-control"
                  value={telefonoAlternativo}
                  onChange={(e) => setTelefonoAlternativo(sanitizeDigitsOnly(e.target.value, 10))}
                  pattern="\d{10}"
                  maxLength={10}
                />
              </div>
              <div className="col-md-4">
                <label className="form-label small fw-semibold">Ocupación *</label>
                <input
                  type="text"
                  className="form-control"
                  value={ocupacion}
                  onChange={(e) => setOcupacion(sanitizeSingleSpaceText(e.target.value, 80))}
                  onBlur={() => setOcupacion((v) => v.trim())}
                  minLength={2}
                  maxLength={80}
                  required
                />
              </div>
              <div className="col-md-4">
                <label className="form-label small fw-semibold">Empresa *</label>
                <input
                  type="text"
                  className="form-control"
                  value={empresa}
                  onChange={(e) => setEmpresa(sanitizeSingleSpaceText(e.target.value, 80))}
                  onBlur={() => setEmpresa((v) => v.trim())}
                  minLength={2}
                  maxLength={80}
                  required
                />
              </div>
              <div className="col-md-4">
                <label className="form-label small fw-semibold">Ingreso Mensual (MXN) *</label>
                <input
                  type="text"
                  inputMode="decimal"
                  className="form-control"
                  value={ingresoMensual}
                  onChange={(e) => setIngresoMensual(sanitizeDecimalInput(e.target.value, 8, 2))}
                  placeholder="15000.00"
                  required
                />
              </div>
              {!isEdit && (
                <div className="col-md-4">
                  <label className="form-label small fw-semibold">
                    Contraseña (8-72 chars, sin espacios) *
                  </label>
                  <input
                    type="password"
                    className="form-control"
                    value={password}
                    onChange={(e) => setPassword(sanitizeNoSpaces(e.target.value, 72))}
                    minLength={8}
                    maxLength={72}
                    required
                  />
                </div>
              )}
            </div>

            {/* Domicilio */}
            <h6 className="text-uppercase text-primary fw-bold small mb-2">
              <i className="bi bi-geo-alt me-1" /> Domicilio Fiscal
            </h6>
            <div className="row g-3">
              <div className="col-md-4">
                <label className="form-label small fw-semibold">Calle *</label>
                <input
                  type="text"
                  className="form-control"
                  value={calle}
                  onChange={(e) => setCalle(sanitizeSingleSpaceText(e.target.value, 100))}
                  onBlur={() => setCalle((v) => v.trim())}
                  minLength={2}
                  maxLength={100}
                  required
                />
              </div>
              <div className="col-md-2">
                <label className="form-label small fw-semibold">No. Exterior *</label>
                <input
                  type="text"
                  className="form-control"
                  value={numeroExterior}
                  onChange={(e) => setNumeroExterior(sanitizeSingleSpaceText(e.target.value, 20))}
                  onBlur={() => setNumeroExterior((v) => v.trim())}
                  maxLength={20}
                  required
                />
              </div>
              <div className="col-md-2">
                <label className="form-label small fw-semibold">No. Interior</label>
                <input
                  type="text"
                  className="form-control"
                  value={numeroInterior}
                  onChange={(e) => setNumeroInterior(sanitizeSingleSpaceText(e.target.value, 20))}
                  onBlur={() => setNumeroInterior((v) => v.trim())}
                  maxLength={20}
                />
              </div>
              <div className="col-md-4">
                <label className="form-label small fw-semibold">Colonia *</label>
                <input
                  type="text"
                  className="form-control"
                  value={colonia}
                  onChange={(e) => setColonia(sanitizeSingleSpaceText(e.target.value, 100))}
                  onBlur={() => setColonia((v) => v.trim())}
                  minLength={2}
                  maxLength={100}
                  required
                />
              </div>
              <div className="col-md-3">
                <label className="form-label small fw-semibold">Municipio / Alcaldía *</label>
                <input
                  type="text"
                  className="form-control"
                  value={municipio}
                  onChange={(e) => setMunicipio(sanitizeSingleSpaceText(e.target.value, 80))}
                  onBlur={() => setMunicipio((v) => v.trim())}
                  minLength={2}
                  maxLength={80}
                  required
                />
              </div>
              <div className="col-md-3">
                <label className="form-label small fw-semibold">Estado *</label>
                <input
                  type="text"
                  className="form-control"
                  value={estado}
                  onChange={(e) => setEstado(sanitizeSingleSpaceText(e.target.value, 80))}
                  onBlur={() => setEstado((v) => v.trim())}
                  minLength={2}
                  maxLength={80}
                  required
                />
              </div>
              <div className="col-md-3">
                <label className="form-label small fw-semibold">Código Postal (5) *</label>
                <input
                  type="text"
                  inputMode="numeric"
                  className="form-control"
                  value={codigoPostal}
                  onChange={(e) => setCodigoPostal(sanitizeDigitsOnly(e.target.value, 5))}
                  pattern="\d{5}"
                  maxLength={5}
                  required
                />
              </div>
              <div className="col-md-3">
                <label className="form-label small fw-semibold">País *</label>
                <select
                  className="form-select"
                  value={pais}
                  onChange={(e) => setPais(e.target.value)}
                >
                  {CAT_PAISES.map((p) => (
                    <option key={p} value={p}>
                      {p}
                    </option>
                  ))}
                </select>
              </div>
            </div>
          </div>

          <div className="modal-footer border-top">
            <button type="button" className="btn btn-outline-secondary" onClick={onCancel}>
              Cancelar
            </button>
            <button type="submit" className="btn btn-primary px-4" disabled={submitting}>
              {submitting ? (
                <>
                  <span className="spinner-border spinner-border-sm me-2" />
                  Procesando...
                </>
              ) : isEdit ? (
                'Guardar Cambios'
              ) : (
                'Registrar Cliente'
              )}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
};
