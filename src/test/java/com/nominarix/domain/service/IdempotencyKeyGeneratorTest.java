package com.nominarix.domain.service;

import org.junit.jupiter.api.Test;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mockStatic;

/**
 * Pruebas de la clave de idempotencia: determinista, normalizada y tolerante a nulos.
 */
class IdempotencyKeyGeneratorTest {

    @Test
    void sameBusinessKeyProducesTheSameHash() {
        String a = IdempotencyKeyGenerator.generate("EMP001", "2026-12", "12345678A");
        String b = IdempotencyKeyGenerator.generate("EMP001", "2026-12", "12345678A");

        assertThat(a).isEqualTo(b).hasSize(64).matches("[0-9a-f]{64}");
    }

    @Test
    void caseAndSurroundingSpacesDoNotChangeTheKey() {
        String clean = IdempotencyKeyGenerator.generate("EMP001", "2026-12", "12345678A");
        String messy = IdempotencyKeyGenerator.generate(" emp001 ", " 2026-12 ", "12345678a");

        assertThat(messy).isEqualTo(clean);
    }

    @Test
    void differentPeriodsProduceDifferentKeys() {
        String dec = IdempotencyKeyGenerator.generate("EMP001", "2026-12", "12345678A");
        String jan = IdempotencyKeyGenerator.generate("EMP001", "2027-01", "12345678A");

        assertThat(dec).isNotEqualTo(jan);
    }

    @Test
    void nullPartsAreTreatedAsEmptyText() {
        String key = IdempotencyKeyGenerator.generate(null, null, null);

        assertThat(key).hasSize(64);
        assertThat(key).isEqualTo(IdempotencyKeyGenerator.generate("", "", ""));
    }

    @Test
    void missingSha256ProviderIsReportedAsIllegalState() {
        try (var digests = mockStatic(MessageDigest.class)) {
            digests.when(() -> MessageDigest.getInstance("SHA-256"))
                    .thenThrow(new NoSuchAlgorithmException("sin proveedor"));

            assertThatThrownBy(() -> IdempotencyKeyGenerator.generate("EMP1", "2026-12", "1"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("SHA-256");
        }
    }
}
