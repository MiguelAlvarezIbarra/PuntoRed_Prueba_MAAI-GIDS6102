import React, { useEffect, useState } from 'react';
import QRCode from 'qrcode';
import { AlertBanner, type AlertBannerState } from '../components/AlertBanner';
import { useAuth } from '../context/AuthContext';
import { ApiClientError } from '../services/apiClient';
import { sanitizeDigitsOnly } from '../utils/inputSanitizers';

export const GoogleAuthenticatorPage: React.FC = () => {
  const {
    theme,
    toggleTheme,
    pendingTotpSetup,
    pendingTotpVerify,
    completeMandatoryTotpSetup,
    regenerateMandatoryTotpSetup,
    completeTotpVerifyLogin,
    cancelPendingTotp,
  } = useAuth();

  const isMandatorySetup = Boolean(pendingTotpSetup);
  const correo = pendingTotpSetup?.correo || pendingTotpVerify?.correo || '';

  const [qrDataUrl, setQrDataUrl] = useState<string>('');
  const [codigoTotp, setCodigoTotp] = useState('');
  const [copiedSecret, setCopiedSecret] = useState(false);
  const [loading, setLoading] = useState(false);
  const [alert, setAlert] = useState<AlertBannerState | null>(null);

  useEffect(() => {
    let active = true;
    if (!pendingTotpSetup?.otpauthUri) {
      setQrDataUrl('');
      return;
    }
    QRCode.toDataURL(pendingTotpSetup.otpauthUri, { width: 220, margin: 2 })
      .then((url) => {
        if (active) setQrDataUrl(url);
      })
      .catch(() => {
        if (active) setQrDataUrl('');
      });
    return () => {
      active = false;
    };
  }, [pendingTotpSetup?.otpauthUri]);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setAlert(null);
    const code = sanitizeDigitsOnly(codigoTotp, 6);
    if (code.length !== 6) {
      setAlert({
        type: 'warning',
        title: 'Código incompleto',
        message: 'Ingresa los 6 dígitos actuales de Google Authenticator.',
      });
      return;
    }
    setLoading(true);
    try {
      if (isMandatorySetup) {
        await completeMandatoryTotpSetup(code);
      } else {
        await completeTotpVerifyLogin(code);
      }
    } catch (err) {
      const apiErr = err instanceof ApiClientError ? err : null;
      setAlert({
        type: 'danger',
        title: 'Código incorrecto o expirado',
        codigo: apiErr?.codigo,
        message:
          err instanceof Error
            ? err.message
            : 'Verifica el código vigente en la app Google Authenticator.',
      });
    } finally {
      setLoading(false);
    }
  };

  const handleRegenerarQr = async () => {
    setAlert(null);
    setLoading(true);
    setCopiedSecret(false);
    try {
      await regenerateMandatoryTotpSetup();
      setCodigoTotp('');
    } catch (err) {
      setAlert({
        type: 'danger',
        title: 'No se pudo regenerar el QR',
        message: err instanceof Error ? err.message : 'Vuelve a iniciar sesión e intenta de nuevo.',
      });
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="pr-auth-wrapper d-flex align-items-center justify-content-center p-3 p-md-4">
      <div className="container" style={{ maxWidth: 980 }}>
        <div className="row g-0 pr-card overflow-hidden border-0 shadow-lg">
          {/* Panel Corporativo Izquierdo */}
          <div className="col-lg-5 pr-auth-brand-panel p-4 p-lg-5 d-flex flex-column justify-content-between">
            <div>
              <div className="d-flex align-items-center gap-2 mb-4">
                <span className="pr-kpi-icon bg-primary text-white">
                  <i className="bi bi-qr-code-scan" />
                </span>
                <div>
                  <div className="fw-bold fs-5 brand-font text-white">PuntoRed</div>
                  <div className="small text-white-50">Seguridad 2FA Obligatoria</div>
                </div>
              </div>

              <span className="badge pr-gold-pill px-3 py-2 rounded-pill mb-3">
                <i className="bi bi-shield-lock me-1" />
                {isMandatorySetup ? 'Paso 2 de 2 · Vinculación Obligatoria' : 'Paso 2 de 2 · Código TOTP'}
              </span>

              <h2 className="fw-bold text-white mb-3">
                {isMandatorySetup
                  ? 'Vincula tu cuenta con Google Authenticator.'
                  : 'Confirma tu identidad con Google Authenticator.'}
              </h2>

              <p className="text-white-50 small lh-lg mb-4">
                {isMandatorySetup
                  ? 'Por seguridad, antes de acceder al portal por primera vez debes asociar tu cuenta con Google Authenticator escaneando el código QR.'
                  : 'Tu cuenta ya está vinculada con Google Authenticator. Ingresa el código temporal de 6 dígitos para abrir tu sesión.'}
              </p>
            </div>

            <div className="border-top border-white border-opacity-10 pt-3 small text-white-50">
              <div className="d-flex align-items-center gap-2 mb-1">
                <i className="bi bi-check-circle-fill text-success" />
                <span>Compatible con Google Authenticator (iOS / Android)</span>
              </div>
              <div className="d-flex align-items-center gap-2 mb-1">
                <i className="bi bi-check-circle-fill text-success" />
                <span>Estándar TOTP RFC 6238 cada 30 segundos</span>
              </div>
              <div className="d-flex align-items-center gap-2">
                <i className="bi bi-check-circle-fill text-success" />
                <span>También autoriza tus pagos web en PuntoRed</span>
              </div>
            </div>
          </div>

          {/* Panel Derecho Interactivo */}
          <div className="col-lg-7 p-4 p-lg-5">
            <div className="d-flex justify-content-between align-items-center gap-2 mb-3">
              <div>
                <h4 className="fw-bold mb-1">
                  {isMandatorySetup
                    ? 'Vincular Google Authenticator'
                    : 'Verificación Google Authenticator'}
                </h4>
                <p className="text-body-secondary small mb-0">
                  Cuenta: <strong className="text-body">{correo}</strong>
                </p>
              </div>
              <button
                type="button"
                className="btn btn-sm btn-outline-secondary"
                onClick={toggleTheme}
                title="Cambiar tema claro / oscuro"
              >
                <i className={`bi ${theme === 'dark' ? 'bi-sun' : 'bi-moon-stars'}`} />
              </button>
            </div>

            <AlertBanner alert={alert} onDismiss={() => setAlert(null)} />

            {isMandatorySetup && pendingTotpSetup && (
              <div className="p-3 rounded-3 border bg-body-tertiary mb-4">
                <div className="row g-3 align-items-center">
                  <div className="col-sm-auto text-center">
                    {qrDataUrl ? (
                      <div className="p-2 bg-white rounded-3 border d-inline-block shadow-sm">
                        <img
                          src={qrDataUrl}
                          alt="Código QR Google Authenticator"
                          style={{ width: 185, height: 185 }}
                        />
                      </div>
                    ) : (
                      <div
                        className="d-flex align-items-center justify-content-center border rounded-3 bg-white text-muted"
                        style={{ width: 185, height: 185 }}
                      >
                        Generando QR...
                      </div>
                    )}
                  </div>

                  <div className="col-sm small">
                    <div className="fw-bold text-primary mb-2">
                      1. Escanea el QR desde Google Authenticator
                    </div>
                    <p className="text-body-secondary mb-2">
                      Abre <strong>Google Authenticator</strong> en tu teléfono, toca{' '}
                      <strong>+ → Escanear un código QR</strong> (o ingresa la clave manual):
                    </p>
                    <label className="form-label fw-semibold mb-1">Clave secreta manual (Base32)</label>
                    <div className="input-group input-group-sm mb-2">
                      <input
                        type="text"
                        readOnly
                        className="form-control font-monospace fw-bold"
                        value={pendingTotpSetup.secretoManual}
                      />
                      <button
                        type="button"
                        className="btn btn-outline-secondary"
                        onClick={() => {
                          void navigator.clipboard?.writeText(pendingTotpSetup.secretoManual);
                          setCopiedSecret(true);
                        }}
                      >
                        <i className={`bi ${copiedSecret ? 'bi-check2' : 'bi-clipboard'} me-1`} />
                        {copiedSecret ? 'Copiado' : 'Copiar'}
                      </button>
                    </div>
                    <button
                      type="button"
                      className="btn btn-link btn-sm p-0 text-decoration-none"
                      disabled={loading}
                      onClick={() => void handleRegenerarQr()}
                    >
                      <i className="bi bi-arrow-clockwise me-1" />
                      Generar un código QR nuevo
                    </button>
                  </div>
                </div>
              </div>
            )}

            {!isMandatorySetup && (
              <div className="p-3 rounded-3 border border-primary bg-primary bg-opacity-10 mb-4 small">
                <div className="fw-bold text-primary mb-1">
                  <i className="bi bi-phone-vibrate me-1" />
                  Autenticación en 2 pasos requerida
                </div>
                <div className="text-body-secondary">
                  Abre la app Google Authenticator en tu dispositivo móvil e introduce el código de 6
                  dígitos correspondiente a <strong>PuntoRed</strong>.
                </div>
              </div>
            )}

            <form onSubmit={handleSubmit}>
              <div className="mb-4">
                <label className="form-label fw-semibold small">
                  {isMandatorySetup
                    ? '2. Ingresa el código de 6 dígitos que aparece en la app *'
                    : 'Código de Google Authenticator (6 dígitos) *'}
                </label>
                <input
                  type="text"
                  inputMode="numeric"
                  autoFocus
                  maxLength={6}
                  className="form-control form-control-lg font-monospace text-center fw-bold fs-3"
                  placeholder="000000"
                  value={codigoTotp}
                  onChange={(e) => setCodigoTotp(sanitizeDigitsOnly(e.target.value, 6))}
                  required
                />
              </div>

              <div className="d-grid gap-2">
                <button
                  type="submit"
                  className="btn btn-primary btn-lg fw-semibold"
                  disabled={loading || codigoTotp.length !== 6}
                >
                  {loading ? (
                    <>
                      <span className="spinner-border spinner-border-sm me-2" />
                      {isMandatorySetup ? 'Vinculando cuenta...' : 'Verificando código...'}
                    </>
                  ) : (
                    <>
                      <i className="bi bi-shield-check me-2" />
                      {isMandatorySetup ? 'Vincular e Ingresar al Portal' : 'Verificar e Ingresar'}
                    </>
                  )}
                </button>

                <button
                  type="button"
                  className="btn btn-outline-secondary"
                  disabled={loading}
                  onClick={cancelPendingTotp}
                >
                  <i className="bi bi-arrow-left me-1" />
                  Cancelar y volver a correo y contraseña
                </button>
              </div>
            </form>
          </div>
        </div>
      </div>
    </div>
  );
};
