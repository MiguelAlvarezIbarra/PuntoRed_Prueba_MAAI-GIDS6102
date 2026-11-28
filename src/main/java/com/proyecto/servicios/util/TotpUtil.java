package com.proyecto.servicios.util;

import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Locale;

/**
 * Utilidad TOTP (RFC 6238 / RFC 4226) compatible con Google Authenticator:
 * - Secreto aleatorio de 160 bits codificado en Base32 (32 caracteres sin padding).
 * - HMAC-SHA1 sobre ventanas de 30 segundos, 6 digitos decimales.
 * - Tolerancia de +/- 1 ventana (+/- 30s) ante desfase de reloj entre servidor y celular.
 */
@Component
public class TotpUtil {

    private static final String BASE32_ALFABETO = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    private static final int TAMANO_SECRETO_BYTES = 20;
    private static final long PERIODO_SEGUNDOS = 30L;
    private static final int DIGITOS = 6;
    private static final String ALGORITMO_HMAC = "HmacSHA1";

    private final SecureRandom secureRandom = new SecureRandom();

    public String generarSecretoBase32() {
        byte[] bytes = new byte[TAMANO_SECRETO_BYTES];
        secureRandom.nextBytes(bytes);
        return codificarBase32(bytes);
    }

    public String generarOtpAuthUri(String emisor, String correoCuenta, String secretoBase32) {
        String issuerLimpio = (emisor == null || emisor.isBlank()) ? "PuntoRed" : emisor.trim();
        String cuentaLimpia = correoCuenta == null ? "usuario" : correoCuenta.trim();
        String issuerEnc = codificarUrl(issuerLimpio);
        String etiqueta = issuerEnc + ":" + codificarUrl(cuentaLimpia);
        String secretoNorm = normalizarBase32(secretoBase32);
        return "otpauth://totp/" + etiqueta
                + "?secret=" + secretoNorm
                + "&issuer=" + issuerEnc
                + "&algorithm=SHA1&digits=" + DIGITOS + "&period=" + PERIODO_SEGUNDOS;
    }

    public boolean verificarCodigo(String secretoBase32, String codigoIngresado) {
        return verificarCodigoEnInstante(secretoBase32, codigoIngresado, Instant.now().getEpochSecond());
    }

    public boolean verificarCodigoEnInstante(String secretoBase32, String codigoIngresado, long epochSegundos) {
        if (secretoBase32 == null || secretoBase32.isBlank() || codigoIngresado == null) {
            return false;
        }
        String codigo = codigoIngresado.trim();
        if (!codigo.matches("^[0-9]{6}$")) {
            return false;
        }
        byte[] codigoBytes = codigo.getBytes(StandardCharsets.US_ASCII);
        long ventanaActual = Math.floorDiv(epochSegundos, PERIODO_SEGUNDOS);
        for (long delta = -1L; delta <= 1L; delta++) {
            String esperado = generarCodigoParaVentana(secretoBase32, ventanaActual + delta);
            if (MessageDigest.isEqual(codigoBytes, esperado.getBytes(StandardCharsets.US_ASCII))) {
                return true;
            }
        }
        return false;
    }

    public String generarCodigoEnInstante(String secretoBase32, long epochSegundos) {
        long ventana = Math.floorDiv(epochSegundos, PERIODO_SEGUNDOS);
        return generarCodigoParaVentana(secretoBase32, ventana);
    }

    public String generarCodigoParaVentana(String secretoBase32, long ventanaTiempo) {
        byte[] clave = decodificarBase32(secretoBase32);
        if (clave.length == 0) {
            throw new IllegalArgumentException("Secreto TOTP Base32 invalido o vacio");
        }
        byte[] contador = new byte[8];
        long val = ventanaTiempo;
        for (int i = 7; i >= 0; i--) {
            contador[i] = (byte) (val & 0xFFL);
            val >>>= 8;
        }
        try {
            Mac mac = Mac.getInstance(ALGORITMO_HMAC);
            mac.init(new SecretKeySpec(clave, ALGORITMO_HMAC));
            byte[] hash = mac.doFinal(contador);
            int offset = hash[hash.length - 1] & 0x0F;
            int binario = ((hash[offset] & 0x7F) << 24)
                    | ((hash[offset + 1] & 0xFF) << 16)
                    | ((hash[offset + 2] & 0xFF) << 8)
                    | (hash[offset + 3] & 0xFF);
            int otp = binario % 1_000_000;
            return String.format(Locale.ROOT, "%06d", otp);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("No fue posible calcular codigo TOTP HmacSHA1", e);
        }
    }

    public static String codificarBase32(byte[] data) {
        if (data == null || data.length == 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder(((data.length + 4) / 5) * 8);
        int buffer = data[0] & 0xFF;
        int bitsRestantes = 8;
        int idx = 1;
        while (bitsRestantes > 0 || idx < data.length) {
            if (bitsRestantes < 5) {
                if (idx < data.length) {
                    buffer = (buffer << 8) | (data[idx++] & 0xFF);
                    bitsRestantes += 8;
                } else {
                    int pad = 5 - bitsRestantes;
                    buffer <<= pad;
                    bitsRestantes += pad;
                }
            }
            int indice = (buffer >> (bitsRestantes - 5)) & 0x1F;
            bitsRestantes -= 5;
            sb.append(BASE32_ALFABETO.charAt(indice));
        }
        return sb.toString();
    }

    public static byte[] decodificarBase32(String raw) {
        String limpio = normalizarBase32(raw);
        if (limpio.isEmpty()) {
            return new byte[0];
        }
        int salidaMax = (limpio.length() * 5) / 8;
        byte[] out = new byte[salidaMax];
        int buffer = 0;
        int bits = 0;
        int pos = 0;
        for (int i = 0; i < limpio.length(); i++) {
            char c = limpio.charAt(i);
            int val = BASE32_ALFABETO.indexOf(c);
            if (val < 0) {
                throw new IllegalArgumentException("Caracter Base32 no valido: " + c);
            }
            buffer = (buffer << 5) | val;
            bits += 5;
            if (bits >= 8 && pos < out.length) {
                out[pos++] = (byte) ((buffer >> (bits - 8)) & 0xFF);
                bits -= 8;
            }
        }
        if (pos == out.length) {
            return out;
        }
        byte[] exacto = new byte[pos];
        System.arraycopy(out, 0, exacto, 0, pos);
        return exacto;
    }

    private static String normalizarBase32(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim()
                .toUpperCase(Locale.ROOT)
                .replaceAll("[\\s=-]", "");
    }

    private static String codificarUrl(String texto) {
        return URLEncoder.encode(texto, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
