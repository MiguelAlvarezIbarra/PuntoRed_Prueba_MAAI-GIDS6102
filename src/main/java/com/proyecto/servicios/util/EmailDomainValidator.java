package com.proyecto.servicios.util;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Verifica que el correo electrónico cuente con estructura válida y un dominio con TLD real,
 * rechazando typos frecuentes o extensiones inexistentes (.con, .cm, etc.).
 */
public class EmailDomainValidator implements ConstraintValidator<ValidEmailDomain, String> {

    private static final Pattern STRICT_EMAIL_PATTERN = Pattern.compile(
            "^[A-Za-z0-9](?:[A-Za-z0-9._+-]*[A-Za-z0-9])?@"
                    + "(?:[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?\\.)+[A-Za-z]{2,15}$"
    );

    private static final Set<String> VALID_TLDS = Set.of(
            "com", "mx", "org", "net", "edu", "gob", "gov", "io", "dev", "co",
            "es", "us", "ca", "uk", "de", "fr", "it", "pt", "br", "ar", "cl",
            "pe", "jp", "info", "biz", "app", "me", "ai", "tech", "cloud",
            "online", "store", "tv", "cc", "pro"
    );

    private static final Set<String> TYPO_DOMAINS = Set.of(
            "gmial.com", "gmal.com", "gmai.com", "gmail.con", "gmail.cm", "gmail.co",
            "hotmal.com", "hotmial.com", "hotmail.con", "hotmail.cm",
            "outlok.com", "outlook.con", "outlook.cm",
            "yaho.com", "yahoo.con", "icloud.con", "live.con", "localhost.com"
    );

    public static boolean esCorreoConDominioValido(String raw) {
        if (raw == null) {
            return false;
        }
        String correo = raw.trim().toLowerCase(Locale.ROOT);
        if (correo.isEmpty() || correo.length() > 100 || correo.contains("..")) {
            return false;
        }
        if (!STRICT_EMAIL_PATTERN.matcher(correo).matches()) {
            return false;
        }
        int atIdx = correo.indexOf('@');
        if (atIdx <= 0 || atIdx >= correo.length() - 1) {
            return false;
        }
        String domain = correo.substring(atIdx + 1);
        if (TYPO_DOMAINS.contains(domain)) {
            return false;
        }
        int lastDot = domain.lastIndexOf('.');
        if (lastDot <= 0 || lastDot >= domain.length() - 1) {
            return false;
        }
        String tld = domain.substring(lastDot + 1);
        return VALID_TLDS.contains(tld);
    }

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        if (value == null || value.isBlank()) {
            return true; // @NotBlank se encarga de obligatoriedad
        }
        return esCorreoConDominioValido(value);
    }
}
