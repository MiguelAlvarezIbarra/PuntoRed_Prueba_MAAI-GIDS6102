package com.proyecto.servicios.util;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Utilidad centralizada de sanitizacion defensiva contra caracteres de control/null-bytes,
 * etiquetas HTML/XSS, URLs peligrosas y exceso de espacios en blanco.
 */
public final class InputSanitizer {

    private static final Pattern CONTROL_CHARS = Pattern.compile("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F\\u007F]");
    private static final Pattern MULTI_WHITESPACE = Pattern.compile("\\s+");
    private static final Pattern TAGS_Y_CORCHETES = Pattern.compile("[<>]");

    private InputSanitizer() {
    }

    /**
     * Elimina bytes nulos (\u0000, que provocan error 500 en PostgreSQL UTF8)
     * y caracteres de control peligrosos manteniendo saltos/espacios normales.
     */
    public static String limpiarControl(String raw) {
        if (raw == null) {
            return null;
        }
        return CONTROL_CHARS.matcher(raw).replaceAll("");
    }

    /**
     * Normaliza espacios: recorta extremos y colapsa multiples espacios internos en uno solo.
     */
    public static String colapsarEspacios(String raw) {
        if (raw == null) {
            return null;
        }
        String sinControl = limpiarControl(raw);
        return MULTI_WHITESPACE.matcher(sinControl.trim()).replaceAll(" ");
    }

    /**
     * Sanitiza texto visible en tickets/campos libres eliminando corchetes angulares HTML y control chars.
     */
    public static String limpiarTextoSeguro(String raw, int maxLen) {
        if (raw == null) {
            return null;
        }
        String limpio = TAGS_Y_CORCHETES.matcher(colapsarEspacios(raw)).replaceAll("");
        if (limpio.length() > maxLen) {
            return limpio.substring(0, maxLen);
        }
        return limpio;
    }

    /**
     * Acepta exclusivamente URLs http:// o https:// para evitar inyecciones javascript: o data:.
     */
    public static String limpiarUrlImagen(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String clean = limpiarControl(raw).trim();
        String lower = clean.toLowerCase(Locale.ROOT);
        if ((lower.startsWith("https://") || lower.startsWith("http://")) && clean.length() <= 500) {
            return clean;
        }
        return null;
    }
}
