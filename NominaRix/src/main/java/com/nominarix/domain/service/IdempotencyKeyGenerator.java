package com.nominarix.domain.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Generador determinista de claves de idempotencia mediante SHA-256.
 *
 * <p><b>Por qué existe:</b> Si un lote se reejecuta tras un fallo parcial o por error operativo,
 * la clave de idempotencia garantiza que PostgreSQL ({@code ON CONFLICT (idempotency_key) DO NOTHING})
 * ignore los registros ya liquidados sin generar nóminas duplicadas.</p>
 */
public final class IdempotencyKeyGenerator {

    private IdempotencyKeyGenerator() {
    }

    /**
     * Calcula el hash SHA-256 hexadecimal (64 caracteres) a partir de la clave de negocio normalizada.
     *
     * @param employeeId    Identificador del empleado.
     * @param payrollPeriod Periodo de nómina ({@code YYYY-MM}).
     * @param taxId         Identificador fiscal del empleado.
     * @return Cadena hexadecimal en minúsculas de 64 caracteres.
     */
    public static String generate(String employeeId, String payrollPeriod, String taxId) {
        String canonical = normalize(employeeId) + "|" + trim(payrollPeriod) + "|" + normalize(taxId);
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Algoritmo SHA-256 no disponible en la JVM", e);
        }
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toUpperCase();
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
