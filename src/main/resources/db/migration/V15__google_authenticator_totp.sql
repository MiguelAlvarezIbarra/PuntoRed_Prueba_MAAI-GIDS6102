-- =====================================================================
-- V15: Soporte 2FA TOTP (Google Authenticator) por usuario en web/Render.
--      Mantiene compatibilidad completa con autenticacion movil y PIN correo.
-- =====================================================================

ALTER TABLE public.usuarios
    ADD COLUMN IF NOT EXISTS totp_secret_cifrado TEXT,
    ADD COLUMN IF NOT EXISTS totp_activo         BOOLEAN NOT NULL DEFAULT FALSE;
