import React, { useEffect, useMemo, useState } from 'react';
import {
  CAT_NACIONALIDADES,
  CAT_PAISES,
  CAT_PROFESIONES,
  ESTADOS_CIVILES,
  ESTADOS_MEXICO_CURP,
  RANGOS_INGRESO_DEFAULT,
} from '../constants/catalogs';
import { api } from '../services/apiClient';
import type {
  AdminClienteRequest,
  ClienteActualizaRequest,
  ClienteData,
  ClienteRequest,
  EntidadFederativaItem,
  RangoIngresoItem,
} from '../types/api';
import {
  calcularCurpCompleta,
  calcularPrefijoRfcCurp,
  calcularRfcCompleto,
  esMayorDeEdad,
} from '../utils/formatters';
import {
  getFieldLengthError,
  isStrictEmail,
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

const OPCION_OTRA_PROFESION = '__OTRA__';
const OPCION_OTRA_COLONIA = '__OTRA__';

const FieldError: React.FC<{ msg?: string; show: boolean }> = ({ msg, show }) => {
  if (!show || !msg) return null;
  return (
    <div className="invalid-feedback d-block fw-medium" style={{ fontSize: '0.78rem' }}>
      <i className="bi bi-exclamation-circle me-1" />
      {msg}
    </div>
  );
};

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

  // Catalogos dinamicos desde backend con respaldo local inmediato
  const [paisesOpts, setPaisesOpts] = useState<string[]>([...CAT_PAISES]);
  const [nacionalidadesOpts, setNacionalidadesOpts] = useState<string[]>([...CAT_NACIONALIDADES]);
  const [profesionesOpts, setProfesionesOpts] = useState<string[]>([...CAT_PROFESIONES]);
  const [rangosIngresoOpts, setRangosIngresoOpts] = useState<RangoIngresoItem[]>(
    RANGOS_INGRESO_DEFAULT.map((r) => ({ ...r })),
  );
  const [estadosMexicoOpts, setEstadosMexicoOpts] = useState<EntidadFederativaItem[]>(
    ESTADOS_MEXICO_CURP.map((e) => ({ ...e })),
  );
  const [catalogosMeta, setCatalogosMeta] = useState('');

  // Identidad personal
  const [nombre, setNombre] = useState(initialCliente?.nombre || '');
  const [segundoNombre, setSegundoNombre] = useState(initialCliente?.segundoNombre || '');
  const [mostrarTercerNombre, setMostrarTercerNombre] = useState(
    Boolean(initialCliente?.tercerNombre),
  );
  const [tercerNombre, setTercerNombre] = useState(initialCliente?.tercerNombre || '');
  const [apellidoPaterno, setApellidoPaterno] = useState(initialCliente?.apellidoPaterno || '');
  const [apellidoMaterno, setApellidoMaterno] = useState(initialCliente?.apellidoMaterno || '');
  const [fechaNacimiento, setFechaNacimiento] = useState(initialCliente?.fechaNacimiento || '');
  const [sexo, setSexo] = useState<'H' | 'M'>(initialCliente?.sexo || 'H');
  const [entidadNacimiento, setEntidadNacimiento] = useState('GT');

  const [curp, setCurp] = useState(initialCliente?.curp || '');
  const [rfc, setRfc] = useState(initialCliente?.rfc || '');
  const [curpManual, setCurpManual] = useState(Boolean(initialCliente?.curp));
  const [rfcManual, setRfcManual] = useState(Boolean(initialCliente?.rfc));

  const [nacionalidad, setNacionalidad] = useState(initialCliente?.nacionalidad || 'Mexicano');
  const [estadoCivil, setEstadoCivil] = useState(initialCliente?.estadoCivil || 'Soltero');
  const [correo, setCorreo] = useState(initialCliente?.correo || '');
  const [correoCheckLoading, setCorreoCheckLoading] = useState(false);
  const [correoDuplicadoMsg, setCorreoDuplicadoMsg] = useState('');
  const [correoDisponibleOk, setCorreoDisponibleOk] = useState(false);
  const [telefonoMovil, setTelefonoMovil] = useState(initialCliente?.telefonoMovil || '');
  const [telefonoAlternativo, setTelefonoAlternativo] = useState(
    initialCliente?.telefonoAlternativo || '',
  );

  // Informacion laboral (Profesion + Rango de ingresos)
  const initialOcupacion = initialCliente?.ocupacion || '';
  const initialEnCatalogoProf = CAT_PROFESIONES.some(
    (p) => p.toLowerCase() === initialOcupacion.trim().toLowerCase(),
  );
  const [profesionSelect, setProfesionSelect] = useState(
    initialOcupacion
      ? initialEnCatalogoProf
        ? initialOcupacion
        : OPCION_OTRA_PROFESION
      : '',
  );
  const [ocupacionCustom, setOcupacionCustom] = useState(
    initialOcupacion && !initialEnCatalogoProf ? initialOcupacion : '',
  );
  const [empresa, setEmpresa] = useState(initialCliente?.empresa || '');
  const [rangoIngresoValor, setRangoIngresoValor] = useState(() => {
    const val = initialCliente?.ingresoMensual;
    if (!val) return String(RANGOS_INGRESO_DEFAULT[2].valor);
    let closest: RangoIngresoItem = { ...RANGOS_INGRESO_DEFAULT[0] };
    let diff = Math.abs(val - closest.valor);
    for (const r of RANGOS_INGRESO_DEFAULT) {
      const d = Math.abs(val - r.valor);
      if (d < diff) {
        diff = d;
        closest = { ...r };
      }
    }
    return String(closest.valor);
  });

  const [password, setPassword] = useState('');
  const [rol, setRol] = useState<1 | 2>(2);

  // Domicilio + autocompletado por CP
  const [codigoPostal, setCodigoPostal] = useState(initialCliente?.domicilio?.codigoPostal || '');
  const [calle, setCalle] = useState(initialCliente?.domicilio?.calle || '');
  const [numeroExterior, setNumeroExterior] = useState(
    initialCliente?.domicilio?.numeroExterior || '',
  );
  const [numeroInterior, setNumeroInterior] = useState(
    initialCliente?.domicilio?.numeroInterior || '',
  );
  const [coloniasDisponibles, setColoniasDisponibles] = useState<string[]>(
    initialCliente?.domicilio?.colonia ? [initialCliente.domicilio.colonia] : [],
  );
  const [coloniaSelect, setColoniaSelect] = useState(initialCliente?.domicilio?.colonia || '');
  const [coloniaManual, setColoniaManual] = useState('');
  const [municipio, setMunicipio] = useState(initialCliente?.domicilio?.municipio || '');
  const [estado, setEstado] = useState(initialCliente?.domicilio?.estado || '');
  const [pais, setPais] = useState(initialCliente?.domicilio?.pais || 'México');
  const [cpLoading, setCpLoading] = useState(false);
  const [cpStatus, setCpStatus] = useState('');

  const [submitted, setSubmitted] = useState(false);
  const [localError, setLocalError] = useState('');

  // Carga catalogos oficiales (paises, nacionalidades, profesiones, rangos, estados CURP)
  useEffect(() => {
    let active = true;
    api
      .obtenerCatalogosRegistro()
      .then((res) => {
        if (!active || res.codigo !== 0) return;
        if (res.paises?.length) {
          setPaisesOpts(res.paises);
          setCatalogosMeta(`${res.paises.length} países disponibles`);
        }
        if (res.nacionalidades?.length) setNacionalidadesOpts(res.nacionalidades);
        if (res.profesiones?.length) setProfesionesOpts(res.profesiones);
        if (res.rangosIngreso?.length) setRangosIngresoOpts(res.rangosIngreso);
        if (res.estadosMexico?.length) setEstadosMexicoOpts(res.estadosMexico);
      })
      .catch(() => {
        // Conserva catalogos de respaldo locales sin bloquear el formulario
      });
    return () => {
      active = false;
    };
  }, []);

  // Autocompletado de direccion al capturar CP de 5 digitos
  useEffect(() => {
    if (!/^\d{5}$/.test(codigoPostal)) {
      setCpStatus('');
      return;
    }
    let active = true;
    setCpLoading(true);
    setCpStatus('Consultando código postal...');
    api
      .consultarCodigoPostal(codigoPostal)
      .then((res) => {
        if (!active) return;
        if (res.encontrado) {
          if (res.estado) setEstado(res.estado);
          if (res.municipio) setMunicipio(res.municipio);
          const cols = res.colonias?.length ? res.colonias : [];
          setColoniasDisponibles(cols);
          if (cols.length > 0) {
            if (!cols.includes(coloniaSelect)) {
              setColoniaSelect(cols[0]);
              setColoniaManual('');
            }
          } else {
            setColoniaSelect(OPCION_OTRA_COLONIA);
          }
          setCpStatus(
            `Dirección autocompletada (${cols.length} colonia${cols.length === 1 ? '' : 's'} encontradas).`,
          );
        } else {
          setColoniasDisponibles([]);
          setColoniaSelect(OPCION_OTRA_COLONIA);
          setCpStatus(res.mensaje || 'CP no encontrado; captura tu colonia manualmente.');
        }
      })
      .catch(() => {
        if (!active) return;
        setColoniasDisponibles([]);
        setColoniaSelect(OPCION_OTRA_COLONIA);
        setCpStatus('No se pudo consultar el servicio de CP; captura tu colonia manualmente.');
      })
      .finally(() => {
        if (active) setCpLoading(false);
      });
    return () => {
      active = false;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [codigoPostal]);

  const nombresCombinados = useMemo(
    () => [nombre.trim(), segundoNombre.trim(), tercerNombre.trim()].filter(Boolean).join(' '),
    [nombre, segundoNombre, tercerNombre],
  );

  // Verificacion en tiempo real de correo duplicado contra base de datos
  useEffect(() => {
    const correoClean = sanitizeNoSpaces(correo, 100).toLowerCase();
    const initialCorreoNorm = (initialCliente?.correo || '').trim().toLowerCase();

    if (!correoClean || !isStrictEmail(correoClean) || (isEdit && correoClean === initialCorreoNorm)) {
      setCorreoCheckLoading(false);
      setCorreoDuplicadoMsg('');
      setCorreoDisponibleOk(false);
      return;
    }

    let active = true;
    setCorreoCheckLoading(true);
    setCorreoDuplicadoMsg('');
    setCorreoDisponibleOk(false);

    const timer = window.setTimeout(() => {
      api
        .verificarCorreoDisponible(correoClean)
        .then((res) => {
          if (!active) return;
          if (res.registrado) {
            setCorreoDuplicadoMsg(
              res.mensaje || 'Este correo electrónico ya está registrado en la base de datos.',
            );
            setCorreoDisponibleOk(false);
          } else if (res.disponible) {
            setCorreoDuplicadoMsg('');
            setCorreoDisponibleOk(true);
          }
        })
        .catch(() => {
          if (!active) return;
          setCorreoDuplicadoMsg('');
          setCorreoDisponibleOk(false);
        })
        .finally(() => {
          if (active) setCorreoCheckLoading(false);
        });
    }, 380);

    return () => {
      active = false;
      window.clearTimeout(timer);
    };
  }, [correo, isEdit, initialCliente]);

  const prefijoEsperado = useMemo(() => {
    const fechaBase = isEdit ? initialCliente?.fechaNacimiento || '' : fechaNacimiento;
    return calcularPrefijoRfcCurp(nombresCombinados, apellidoPaterno, apellidoMaterno, fechaBase);
  }, [nombresCombinados, apellidoPaterno, apellidoMaterno, fechaNacimiento, isEdit, initialCliente]);

  // Autocalculo de CURP y RFC en tiempo real cuando cambian los datos personales
  useEffect(() => {
    if (isEdit) return;
    if (prefijoEsperado.length !== 10) return;

    if (!curpManual) {
      const autoCurp = calcularCurpCompleta({
        nombresCompletos: nombresCombinados,
        apellidoPaterno,
        apellidoMaterno,
        fechaNacimiento,
        sexo,
        entidadNacimiento,
      });
      if (autoCurp) setCurp(autoCurp);
    }

    if (!rfcManual) {
      const autoRfc = calcularRfcCompleto({
        nombresCompletos: nombresCombinados,
        apellidoPaterno,
        apellidoMaterno,
        fechaNacimiento,
      });
      if (autoRfc) setRfc(autoRfc);
    }
  }, [
    isEdit,
    prefijoEsperado,
    nombresCombinados,
    apellidoPaterno,
    apellidoMaterno,
    fechaNacimiento,
    sexo,
    entidadNacimiento,
    curpManual,
    rfcManual,
  ]);

  const ocupacionFinal =
    profesionSelect === OPCION_OTRA_PROFESION ? ocupacionCustom.trim() : profesionSelect.trim();
  const coloniaFinal =
    coloniaSelect === OPCION_OTRA_COLONIA || coloniasDisponibles.length === 0
      ? coloniaManual.trim() || (coloniaSelect !== OPCION_OTRA_COLONIA ? coloniaSelect.trim() : '')
      : coloniaSelect.trim();

  // Validaciones en vivo por campo (mientras escribe el usuario)
  const fieldErrors = useMemo(() => {
    const errors: Record<string, string> = {};

    const eNom = getFieldLengthError('Nombre', nombre, { min: 3, max: 50, required: true });
    if (eNom) errors.nombre = eNom;

    if (segundoNombre.trim().length > 0) {
      const eSeg = getFieldLengthError('Segundo nombre', segundoNombre, {
        min: 3,
        max: 50,
        required: false,
      });
      if (eSeg) errors.segundoNombre = eSeg;
    }

    if (mostrarTercerNombre && tercerNombre.trim().length > 0) {
      const eTer = getFieldLengthError('Nombres adicionales', tercerNombre, {
        min: 3,
        max: 80,
        required: false,
      });
      if (eTer) errors.tercerNombre = eTer;
    }

    const ePat = getFieldLengthError('Apellido paterno', apellidoPaterno, {
      min: 3,
      max: 50,
      required: true,
    });
    if (ePat) errors.apellidoPaterno = ePat;

    const eMat = getFieldLengthError('Apellido materno', apellidoMaterno, {
      min: 3,
      max: 50,
      required: true,
    });
    if (eMat) errors.apellidoMaterno = eMat;

    if (!isEdit) {
      if (!fechaNacimiento) {
        errors.fechaNacimiento = 'La fecha de nacimiento es obligatoria.';
      } else if (!esMayorDeEdad(fechaNacimiento)) {
        errors.fechaNacimiento = 'Debes ser mayor de 18 años para registrarte.';
      }
    }

    const curpClean = sanitizeNoSpaces(curp, 18).toUpperCase();
    if (!isEdit) {
      if (curpClean.length < 18) {
        errors.curp = `CURP incompleta (${curpClean.length}/18 caracteres).`;
      } else if (!/^[A-Z]{4}\d{6}[HM][A-Z]{5}[A-Z0-9]\d$/.test(curpClean)) {
        errors.curp = 'CURP con formato oficial inválido.';
      } else if (prefijoEsperado && curpClean.slice(0, 10) !== prefijoEsperado) {
        errors.curp = `La CURP debe iniciar con ${prefijoEsperado} según tus datos.`;
      }
    }

    const rfcClean = sanitizeNoSpaces(rfc, 13).toUpperCase();
    if (rfcClean.length < 12) {
      errors.rfc = `RFC incompleto (${rfcClean.length}/13 caracteres).`;
    } else if (!/^[A-ZÑ&]{3,4}\d{6}[A-Z0-9]{2,3}$/.test(rfcClean)) {
      errors.rfc = 'RFC con formato inválido (12 o 13 caracteres).';
    } else if (prefijoEsperado && rfcClean.slice(0, 10) !== prefijoEsperado) {
      errors.rfc = `El RFC debe iniciar con ${prefijoEsperado}.`;
    }

    const correoClean = sanitizeNoSpaces(correo, 100);
    if (!correoClean) {
      errors.correo = 'El correo es obligatorio.';
    } else if (!isStrictEmail(correoClean)) {
      errors.correo = 'Ingresa un correo con dominio real válido (ej. @gmail.com, @empresa.mx).';
    } else if (correoDuplicadoMsg) {
      errors.correo = correoDuplicadoMsg;
    }

    if (telefonoMovil.length !== 10) {
      errors.telefonoMovil = `Teléfono móvil debe tener 10 dígitos (${telefonoMovil.length}/10).`;
    }
    if (telefonoAlternativo.length > 0 && telefonoAlternativo.length !== 10) {
      errors.telefonoAlternativo = 'El teléfono alternativo debe tener 10 dígitos.';
    }

    if (!profesionSelect) {
      errors.ocupacion = 'Selecciona una profesión u ocupación.';
    } else {
      const eOcup = getFieldLengthError('Ocupación / Profesión', ocupacionFinal, {
        min: 3,
        max: 80,
        required: true,
      });
      if (eOcup) errors.ocupacion = eOcup;
    }

    const eEmp = getFieldLengthError('Empresa', empresa, { min: 3, max: 80, required: true });
    if (eEmp) errors.empresa = eEmp;

    if (!isEdit) {
      if (password.length < 8 || password.length > 72) {
        errors.password = `La contraseña debe tener entre 8 y 72 caracteres (${password.length}/8).`;
      } else if (/\s/.test(password)) {
        errors.password = 'La contraseña no puede contener espacios.';
      } else if (!/(?=.*[A-Z])(?=.*[a-z])(?=.*\d)/.test(password)) {
        errors.password = 'Incluye al menos una mayúscula, una minúscula y un número.';
      }
    }

    if (!/^\d{5}$/.test(codigoPostal)) {
      errors.codigoPostal = `El Código Postal debe tener 5 dígitos (${codigoPostal.length}/5).`;
    }

    const eCalle = getFieldLengthError('Calle', calle, { min: 3, max: 100, required: true });
    if (eCalle) errors.calle = eCalle;

    if (!numeroExterior.trim()) {
      errors.numeroExterior = 'El número exterior es obligatorio.';
    }

    const eCol = getFieldLengthError('Colonia', coloniaFinal, { min: 3, max: 100, required: true });
    if (eCol) errors.colonia = eCol;

    const eMun = getFieldLengthError('Municipio / Alcaldía', municipio, {
      min: 3,
      max: 80,
      required: true,
    });
    if (eMun) errors.municipio = eMun;

    const eEst = getFieldLengthError('Estado', estado, { min: 3, max: 80, required: true });
    if (eEst) errors.estado = eEst;

    return errors;
  }, [
    nombre,
    segundoNombre,
    mostrarTercerNombre,
    tercerNombre,
    apellidoPaterno,
    apellidoMaterno,
    isEdit,
    fechaNacimiento,
    curp,
    rfc,
    prefijoEsperado,
    correo,
    correoDuplicadoMsg,
    telefonoMovil,
    telefonoAlternativo,
    profesionSelect,
    ocupacionFinal,
    empresa,
    password,
    codigoPostal,
    calle,
    numeroExterior,
    coloniaFinal,
    municipio,
    estado,
  ]);

  const recalcularCurpRfc = () => {
    setCurpManual(false);
    setRfcManual(false);
    if (prefijoEsperado.length === 10) {
      const nextCurp = calcularCurpCompleta({
        nombresCompletos: nombresCombinados,
        apellidoPaterno,
        apellidoMaterno,
        fechaNacimiento,
        sexo,
        entidadNacimiento,
      });
      const nextRfc = calcularRfcCompleto({
        nombresCompletos: nombresCombinados,
        apellidoPaterno,
        apellidoMaterno,
        fechaNacimiento,
      });
      if (nextCurp) setCurp(nextCurp);
      if (nextRfc) setRfc(nextRfc);
    }
  };

  const handleFormSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setSubmitted(true);
    setLocalError('');

    const errorValues = Object.values(fieldErrors);
    if (errorValues.length > 0) {
      setLocalError(errorValues[0]);
      return;
    }

    const ingresoNum = Number.parseFloat(rangoIngresoValor);
    if (!Number.isFinite(ingresoNum) || ingresoNum <= 0) {
      setLocalError('Selecciona un rango de ingresos mensuales válido.');
      return;
    }

    const nomClean = nombre.trim();
    const segClean = segundoNombre.trim();
    const terClean = mostrarTercerNombre ? tercerNombre.trim() : '';
    const patClean = apellidoPaterno.trim();
    const matClean = apellidoMaterno.trim();
    const correoClean = sanitizeNoSpaces(correo, 100);
    const initialCorreoNorm = (initialCliente?.correo || '').trim().toLowerCase();

    if (!correoDisponibleOk && (!isEdit || correoClean.toLowerCase() !== initialCorreoNorm)) {
      try {
        const dupCheck = await api.verificarCorreoDisponible(correoClean.toLowerCase());
        if (dupCheck.registrado) {
          const msg = dupCheck.mensaje || 'Este correo electrónico ya está registrado en la base de datos.';
          setCorreoDuplicadoMsg(msg);
          setLocalError(msg);
          return;
        }
        setCorreoDisponibleOk(true);
      } catch {
        // Fallback: el backend validara tambien al enviar
      }
    }

    const curpClean = sanitizeNoSpaces(curp, 18).toUpperCase();
    const rfcClean = sanitizeNoSpaces(rfc, 13).toUpperCase();

    const domicilio = {
      calle: calle.trim(),
      numeroExterior: numeroExterior.trim(),
      ...(numeroInterior.trim() ? { numeroInterior: numeroInterior.trim() } : {}),
      colonia: coloniaFinal,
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
        ...(terClean ? { tercerNombre: terClean } : {}),
        apellidoPaterno: patClean,
        apellidoMaterno: matClean,
        sexo,
        nacionalidad,
        estadoCivil,
        correo: correoClean,
        telefonoMovil,
        ...(telefonoAlternativo ? { telefonoAlternativo } : {}),
        ocupacion: ocupacionFinal,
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
      ...(terClean ? { tercerNombre: terClean } : {}),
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
      ocupacion: ocupacionFinal,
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
        <form className="modal-content pr-card border-0" onSubmit={handleFormSubmit} noValidate>
          <div className="modal-header border-bottom">
            <div>
              <h5 className="modal-title fw-bold mb-0">{title}</h5>
              <small className="text-body-secondary">
                Validación instantánea mientras escribes · CURP, RFC y CP automáticos
                {catalogosMeta ? ` · ${catalogosMeta}` : ''}.
              </small>
            </div>
            <button type="button" className="btn-close" onClick={onCancel} aria-label="Cerrar" />
          </div>

          <div className="modal-body">
            {localError && (
              <div className="alert alert-danger py-2 small fw-medium">{localError}</div>
            )}

            {prefijoEsperado && (
              <div className="alert alert-info py-2 px-3 small d-flex flex-wrap justify-content-between align-items-center gap-2 mb-3">
                <span className="d-flex align-items-center gap-2">
                  <i className="bi bi-shield-check fs-5" />
                  <span>
                    Clave oficial calculada para RFC/CURP:{' '}
                    <strong className="pr-account-number">{prefijoEsperado}</strong>
                  </span>
                </span>
                {!isEdit && (
                  <button
                    type="button"
                    className="btn btn-sm btn-outline-primary"
                    onClick={recalcularCurpRfc}
                  >
                    <i className="bi bi-magic me-1" />
                    Autocalcular CURP y RFC
                  </button>
                )}
              </div>
            )}

            {/* Datos personales */}
            <div className="p-3 rounded-3 border bg-body-tertiary mb-4">
              <h6 className="text-uppercase text-primary fw-bold small mb-3">
                <i className="bi bi-person-vcard me-1" /> Datos Personales e Identidad
              </h6>
              <div className="row g-3">
              <div className="col-md-3">
                <label className="form-label small fw-semibold">Nombre (mín. 3 letras) *</label>
                <input
                  type="text"
                  className={`form-control ${(nombre.length > 0 || submitted) && fieldErrors.nombre ? 'is-invalid' : ''}`}
                  value={nombre}
                  onChange={(e) => setNombre(sanitizeNameInput(e.target.value, 50))}
                  onBlur={() => setNombre((v) => v.trim())}
                  maxLength={50}
                />
                <FieldError
                  show={nombre.length > 0 || submitted}
                  msg={fieldErrors.nombre}
                />
              </div>

              <div className="col-md-3">
                <div className="d-flex justify-content-between align-items-center">
                  <label className="form-label small fw-semibold mb-1">Segundo Nombre</label>
                  <button
                    type="button"
                    className="btn btn-link btn-sm p-0 text-decoration-none"
                    style={{ fontSize: '0.75rem' }}
                    onClick={() => setMostrarTercerNombre((v) => !v)}
                  >
                    {mostrarTercerNombre ? '− Ocultar 3er+' : '+ 3er o más nombres'}
                  </button>
                </div>
                <input
                  type="text"
                  className={`form-control ${segundoNombre.length > 0 && fieldErrors.segundoNombre ? 'is-invalid' : ''}`}
                  value={segundoNombre}
                  onChange={(e) => setSegundoNombre(sanitizeNameInput(e.target.value, 50))}
                  onBlur={() => setSegundoNombre((v) => v.trim())}
                  maxLength={50}
                />
                <FieldError
                  show={segundoNombre.length > 0}
                  msg={fieldErrors.segundoNombre}
                />
              </div>

              {mostrarTercerNombre && (
                <div className="col-md-3">
                  <label className="form-label small fw-semibold">
                    3er o más nombres (opcional)
                  </label>
                  <input
                    type="text"
                    className={`form-control ${tercerNombre.length > 0 && fieldErrors.tercerNombre ? 'is-invalid' : ''}`}
                    placeholder="Ej. Guadalupe Antonio"
                    value={tercerNombre}
                    onChange={(e) => setTercerNombre(sanitizeNameInput(e.target.value, 80))}
                    onBlur={() => setTercerNombre((v) => v.trim())}
                    maxLength={80}
                  />
                  <FieldError
                    show={tercerNombre.length > 0}
                    msg={fieldErrors.tercerNombre}
                  />
                </div>
              )}

              <div className="col-md-3">
                <label className="form-label small fw-semibold">
                  Apellido Paterno (mín. 3) *
                </label>
                <input
                  type="text"
                  className={`form-control ${(apellidoPaterno.length > 0 || submitted) && fieldErrors.apellidoPaterno ? 'is-invalid' : ''}`}
                  value={apellidoPaterno}
                  onChange={(e) => setApellidoPaterno(sanitizeNameInput(e.target.value, 50))}
                  onBlur={() => setApellidoPaterno((v) => v.trim())}
                  maxLength={50}
                />
                <FieldError
                  show={apellidoPaterno.length > 0 || submitted}
                  msg={fieldErrors.apellidoPaterno}
                />
              </div>

              <div className="col-md-3">
                <label className="form-label small fw-semibold">
                  Apellido Materno (mín. 3) *
                </label>
                <input
                  type="text"
                  className={`form-control ${(apellidoMaterno.length > 0 || submitted) && fieldErrors.apellidoMaterno ? 'is-invalid' : ''}`}
                  value={apellidoMaterno}
                  onChange={(e) => setApellidoMaterno(sanitizeNameInput(e.target.value, 50))}
                  onBlur={() => setApellidoMaterno((v) => v.trim())}
                  maxLength={50}
                />
                <FieldError
                  show={apellidoMaterno.length > 0 || submitted}
                  msg={fieldErrors.apellidoMaterno}
                />
              </div>

              {!isEdit && (
                <div className="col-md-3">
                  <label className="form-label small fw-semibold">Fecha Nacimiento *</label>
                  <input
                    type="date"
                    className={`form-control ${(fechaNacimiento.length > 0 || submitted) && fieldErrors.fechaNacimiento ? 'is-invalid' : ''}`}
                    value={fechaNacimiento}
                    onChange={(e) => setFechaNacimiento(e.target.value)}
                  />
                  <FieldError
                    show={fechaNacimiento.length > 0 || submitted}
                    msg={fieldErrors.fechaNacimiento}
                  />
                </div>
              )}

              {!isEdit && (
                <div className="col-md-3">
                  <label className="form-label small fw-semibold">
                    Entidad de Nacimiento (CURP) *
                  </label>
                  <select
                    className="form-select"
                    value={entidadNacimiento}
                    onChange={(e) => {
                      setEntidadNacimiento(e.target.value);
                      setCurpManual(false);
                    }}
                  >
                    {estadosMexicoOpts.map((est) => (
                      <option key={est.clave} value={est.clave}>
                        {est.clave} — {est.nombre}
                      </option>
                    ))}
                  </select>
                </div>
              )}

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

              {!isEdit && (
                <div className="col-md-4">
                  <label className="form-label small fw-semibold d-flex justify-content-between">
                    <span>CURP (18 caracteres, automática) *</span>
                    {!curpManual && curp.length === 18 && (
                      <span className="text-success fw-normal">Calculada</span>
                    )}
                  </label>
                  <input
                    type="text"
                    className={`form-control text-uppercase pr-account-number ${(curp.length > 0 || submitted) && fieldErrors.curp ? 'is-invalid' : ''}`}
                    value={curp}
                    onChange={(e) => {
                      setCurpManual(true);
                      setCurp(
                        sanitizeNoSpaces(e.target.value, 18)
                          .toUpperCase()
                          .replace(/[^A-Z0-9]/g, ''),
                      );
                    }}
                    maxLength={18}
                    placeholder="AAAA000000HDFRRR01"
                  />
                  <FieldError show={curp.length > 0 || submitted} msg={fieldErrors.curp} />
                </div>
              )}

              <div className="col-md-3">
                <label className="form-label small fw-semibold d-flex justify-content-between">
                  <span>RFC (12-13 chars, automático) *</span>
                  {!rfcManual && rfc.length === 13 && (
                    <span className="text-success fw-normal">Calculado</span>
                  )}
                </label>
                <input
                  type="text"
                  className={`form-control text-uppercase pr-account-number ${(rfc.length > 0 || submitted) && fieldErrors.rfc ? 'is-invalid' : ''}`}
                  value={rfc}
                  onChange={(e) => {
                    setRfcManual(true);
                    setRfc(
                      sanitizeNoSpaces(e.target.value, 13)
                        .toUpperCase()
                        .replace(/[^A-ZÑ&0-9]/g, ''),
                    );
                  }}
                  maxLength={13}
                  readOnly={isEdit}
                  placeholder="AAAA000000ABC"
                />
                <FieldError show={rfc.length > 0 || submitted} msg={fieldErrors.rfc} />
              </div>

              <div className="col-md-3">
                <label className="form-label small fw-semibold">Nacionalidad *</label>
                <select
                  className="form-select"
                  value={nacionalidad}
                  onChange={(e) => setNacionalidad(e.target.value)}
                >
                  {!nacionalidadesOpts.includes(nacionalidad) && (
                    <option value={nacionalidad}>{nacionalidad}</option>
                  )}
                  {nacionalidadesOpts.map((nac) => (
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
            </div>

            {/* Contacto y Laboral */}
            <div className="p-3 rounded-3 border bg-body-tertiary mb-4">
              <h6 className="text-uppercase text-primary fw-bold small mb-3">
                <i className="bi bi-briefcase me-1" /> Contacto, Cuenta e Información Laboral
              </h6>
              <div className="row g-3">
                <div className="col-md-4">
                  <label className="form-label small fw-semibold d-flex justify-content-between align-items-center">
                    <span>Correo Electrónico *</span>
                    {correoCheckLoading && (
                      <span className="text-primary fw-normal" style={{ fontSize: '0.75rem' }}>
                        <span className="spinner-border spinner-border-sm me-1" style={{ width: '0.7rem', height: '0.7rem' }} />
                        Verificando...
                      </span>
                    )}
                    {!correoCheckLoading && correoDisponibleOk && !fieldErrors.correo && (
                      <span className="text-success fw-semibold" style={{ fontSize: '0.75rem' }}>
                        <i className="bi bi-check-circle-fill me-1" />
                        Disponible
                      </span>
                    )}
                    {!correoCheckLoading && correoDuplicadoMsg && (
                      <span className="text-danger fw-semibold" style={{ fontSize: '0.75rem' }}>
                        <i className="bi bi-x-circle-fill me-1" />
                        Ya registrado
                      </span>
                    )}
                  </label>
                  <input
                    type="email"
                    className={`form-control ${(correo.length > 0 || submitted) && fieldErrors.correo ? 'is-invalid' : correoDisponibleOk && !correoCheckLoading ? 'is-valid' : ''}`}
                    value={correo}
                    onChange={(e) => setCorreo(sanitizeNoSpaces(e.target.value, 100))}
                    placeholder="ejemplo@gmail.com"
                    maxLength={100}
                  />
                  <FieldError show={correo.length > 0 || submitted} msg={fieldErrors.correo} />
                </div>

              <div className="col-md-2">
                <label className="form-label small fw-semibold">Tel. Móvil (10) *</label>
                <input
                  type="tel"
                  inputMode="numeric"
                  className={`form-control ${(telefonoMovil.length > 0 || submitted) && fieldErrors.telefonoMovil ? 'is-invalid' : ''}`}
                  value={telefonoMovil}
                  onChange={(e) => setTelefonoMovil(sanitizeDigitsOnly(e.target.value, 10))}
                  maxLength={10}
                />
                <FieldError
                  show={telefonoMovil.length > 0 || submitted}
                  msg={fieldErrors.telefonoMovil}
                />
              </div>

              <div className="col-md-2">
                <label className="form-label small fw-semibold">Tel. Alternativo</label>
                <input
                  type="tel"
                  inputMode="numeric"
                  className={`form-control ${telefonoAlternativo.length > 0 && fieldErrors.telefonoAlternativo ? 'is-invalid' : ''}`}
                  value={telefonoAlternativo}
                  onChange={(e) => setTelefonoAlternativo(sanitizeDigitsOnly(e.target.value, 10))}
                  maxLength={10}
                />
                <FieldError
                  show={telefonoAlternativo.length > 0}
                  msg={fieldErrors.telefonoAlternativo}
                />
              </div>

              <div className="col-md-4">
                <label className="form-label small fw-semibold">Profesión / Ocupación *</label>
                <select
                  className={`form-select ${submitted && !profesionSelect ? 'is-invalid' : ''}`}
                  value={profesionSelect}
                  onChange={(e) => setProfesionSelect(e.target.value)}
                >
                  <option value="">Selecciona tu profesión u oficio...</option>
                  {profesionesOpts.map((prof) => (
                    <option key={prof} value={prof}>
                      {prof}
                    </option>
                  ))}
                  <option value={OPCION_OTRA_PROFESION}>Otra profesión (especificar)</option>
                </select>
                {profesionSelect === OPCION_OTRA_PROFESION && (
                  <input
                    type="text"
                    className={`form-control mt-2 ${(ocupacionCustom.length > 0 || submitted) && fieldErrors.ocupacion ? 'is-invalid' : ''}`}
                    placeholder="Especifica tu ocupación (mín. 3 letras)"
                    value={ocupacionCustom}
                    onChange={(e) => setOcupacionCustom(sanitizeSingleSpaceText(e.target.value, 80))}
                    onBlur={() => setOcupacionCustom((v) => v.trim())}
                    maxLength={80}
                  />
                )}
                <FieldError
                  show={ocupacionCustom.length > 0 || submitted}
                  msg={fieldErrors.ocupacion}
                />
              </div>

              <div className="col-md-4">
                <label className="form-label small fw-semibold">Empresa (mín. 3 chars) *</label>
                <input
                  type="text"
                  className={`form-control ${(empresa.length > 0 || submitted) && fieldErrors.empresa ? 'is-invalid' : ''}`}
                  value={empresa}
                  onChange={(e) => setEmpresa(sanitizeSingleSpaceText(e.target.value, 80))}
                  onBlur={() => setEmpresa((v) => v.trim())}
                  maxLength={80}
                />
                <FieldError show={empresa.length > 0 || submitted} msg={fieldErrors.empresa} />
              </div>

              <div className="col-md-4">
                <label className="form-label small fw-semibold">
                  Rango de Ganancias Mensuales *
                </label>
                <select
                  className="form-select"
                  value={rangoIngresoValor}
                  onChange={(e) => setRangoIngresoValor(e.target.value)}
                >
                  {rangosIngresoOpts.map((r) => (
                    <option key={r.id} value={String(r.valor)}>
                      {r.etiqueta}
                    </option>
                  ))}
                </select>
              </div>

              {!isEdit && (
                <div className="col-md-4">
                  <label className="form-label small fw-semibold">
                    Contraseña (8-72 chars, sin espacios) *
                  </label>
                  <input
                    type="password"
                    className={`form-control ${(password.length > 0 || submitted) && fieldErrors.password ? 'is-invalid' : ''}`}
                    value={password}
                    onChange={(e) => setPassword(sanitizeNoSpaces(e.target.value, 72))}
                    maxLength={72}
                  />
                  <FieldError
                    show={password.length > 0 || submitted}
                    msg={fieldErrors.password}
                  />
                </div>
              )}
              </div>
            </div>

            {/* Domicilio */}
            <div className="p-3 rounded-3 border bg-body-tertiary mb-2">
              <h6 className="text-uppercase text-primary fw-bold small mb-3">
                <i className="bi bi-geo-alt me-1" /> Domicilio (Ingresa tu Código Postal para autocompletar)
              </h6>
              <div className="row g-3">
              <div className="col-md-3">
                <label className="form-label small fw-semibold">Código Postal (5 dígitos) *</label>
                <div className="input-group">
                  <input
                    type="text"
                    inputMode="numeric"
                    className={`form-control font-monospace fw-semibold ${(codigoPostal.length > 0 || submitted) && fieldErrors.codigoPostal ? 'is-invalid' : ''}`}
                    placeholder="Ej. 37800"
                    value={codigoPostal}
                    onChange={(e) => setCodigoPostal(sanitizeDigitsOnly(e.target.value, 5))}
                    maxLength={5}
                  />
                  {cpLoading && (
                    <span className="input-group-text">
                      <span className="spinner-border spinner-border-sm" />
                    </span>
                  )}
                </div>
                <FieldError
                  show={codigoPostal.length > 0 || submitted}
                  msg={fieldErrors.codigoPostal}
                />
                {cpStatus && (
                  <div className="form-text text-primary" style={{ fontSize: '0.75rem' }}>
                    {cpStatus}
                  </div>
                )}
              </div>

              <div className="col-md-3">
                <label className="form-label small fw-semibold">Estado *</label>
                <input
                  type="text"
                  className={`form-control ${(estado.length > 0 || submitted) && fieldErrors.estado ? 'is-invalid' : ''}`}
                  value={estado}
                  onChange={(e) => setEstado(sanitizeSingleSpaceText(e.target.value, 80))}
                  onBlur={() => setEstado((v) => v.trim())}
                  maxLength={80}
                />
                <FieldError show={estado.length > 0 || submitted} msg={fieldErrors.estado} />
              </div>

              <div className="col-md-3">
                <label className="form-label small fw-semibold">Municipio / Alcaldía *</label>
                <input
                  type="text"
                  className={`form-control ${(municipio.length > 0 || submitted) && fieldErrors.municipio ? 'is-invalid' : ''}`}
                  value={municipio}
                  onChange={(e) => setMunicipio(sanitizeSingleSpaceText(e.target.value, 80))}
                  onBlur={() => setMunicipio((v) => v.trim())}
                  maxLength={80}
                />
                <FieldError
                  show={municipio.length > 0 || submitted}
                  msg={fieldErrors.municipio}
                />
              </div>

              <div className="col-md-3">
                <label className="form-label small fw-semibold">País *</label>
                <select
                  className="form-select"
                  value={pais}
                  onChange={(e) => setPais(e.target.value)}
                >
                  {!paisesOpts.includes(pais) && <option value={pais}>{pais}</option>}
                  {paisesOpts.map((p) => (
                    <option key={p} value={p}>
                      {p}
                    </option>
                  ))}
                </select>
              </div>

              <div className="col-md-4">
                <label className="form-label small fw-semibold">Colonia *</label>
                {coloniasDisponibles.length > 0 ? (
                  <>
                    <select
                      className={`form-select ${submitted && !coloniaFinal ? 'is-invalid' : ''}`}
                      value={coloniaSelect}
                      onChange={(e) => setColoniaSelect(e.target.value)}
                    >
                      {coloniasDisponibles.map((col) => (
                        <option key={col} value={col}>
                          {col}
                        </option>
                      ))}
                      <option value={OPCION_OTRA_COLONIA}>Otra colonia (capturar manual)</option>
                    </select>
                    {coloniaSelect === OPCION_OTRA_COLONIA && (
                      <input
                        type="text"
                        className={`form-control mt-2 ${(coloniaManual.length > 0 || submitted) && fieldErrors.colonia ? 'is-invalid' : ''}`}
                        placeholder="Escribe tu colonia (mín. 3 chars)"
                        value={coloniaManual}
                        onChange={(e) =>
                          setColoniaManual(sanitizeSingleSpaceText(e.target.value, 100))
                        }
                        onBlur={() => setColoniaManual((v) => v.trim())}
                        maxLength={100}
                      />
                    )}
                  </>
                ) : (
                  <input
                    type="text"
                    className={`form-control ${(coloniaManual.length > 0 || coloniaSelect.length > 0 || submitted) && fieldErrors.colonia ? 'is-invalid' : ''}`}
                    placeholder="Ingresa tu CP arriba o escribe tu colonia (mín. 3)"
                    value={coloniaManual || (coloniaSelect !== OPCION_OTRA_COLONIA ? coloniaSelect : '')}
                    onChange={(e) => {
                      const clean = sanitizeSingleSpaceText(e.target.value, 100);
                      setColoniaManual(clean);
                      setColoniaSelect(OPCION_OTRA_COLONIA);
                    }}
                    onBlur={() => setColoniaManual((v) => v.trim())}
                    maxLength={100}
                  />
                )}
                <FieldError
                  show={coloniaFinal.length > 0 || submitted}
                  msg={fieldErrors.colonia}
                />
              </div>

              <div className="col-md-4">
                <label className="form-label small fw-semibold">Calle (mín. 3 chars) *</label>
                <input
                  type="text"
                  className={`form-control ${(calle.length > 0 || submitted) && fieldErrors.calle ? 'is-invalid' : ''}`}
                  value={calle}
                  onChange={(e) => setCalle(sanitizeSingleSpaceText(e.target.value, 100))}
                  onBlur={() => setCalle((v) => v.trim())}
                  maxLength={100}
                />
                <FieldError show={calle.length > 0 || submitted} msg={fieldErrors.calle} />
              </div>

              <div className="col-md-2">
                <label className="form-label small fw-semibold">No. Exterior *</label>
                <input
                  type="text"
                  className={`form-control ${submitted && fieldErrors.numeroExterior ? 'is-invalid' : ''}`}
                  value={numeroExterior}
                  onChange={(e) => setNumeroExterior(sanitizeSingleSpaceText(e.target.value, 20))}
                  onBlur={() => setNumeroExterior((v) => v.trim())}
                  maxLength={20}
                />
                <FieldError show={submitted} msg={fieldErrors.numeroExterior} />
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
