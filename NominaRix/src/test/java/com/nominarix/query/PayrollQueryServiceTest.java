package com.nominarix.query;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Pruebas de las utilidades de presentación de {@link PayrollQueryService}.
 */
class PayrollQueryServiceTest {

    @Test
    void maskTaxIdKeepsOnlyLastFourCharacters() {
        assertEquals("*****678Z", PayrollQueryService.maskTaxId("12345678Z"));
    }

    @Test
    void maskTaxIdHidesShortValuesCompletely() {
        assertEquals("****", PayrollQueryService.maskTaxId("AB1"));
        assertEquals("****", PayrollQueryService.maskTaxId(null));
    }
}
