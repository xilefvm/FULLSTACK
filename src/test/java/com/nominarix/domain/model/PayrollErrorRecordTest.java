package com.nominarix.domain.model;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pruebas del registro de error de dominio que alimenta el informe PDF.
 */
class PayrollErrorRecordTest {

    @Test
    void keepsAllErrorFieldsAsDeclared() {
        PayrollErrorRecord record = new PayrollErrorRecord(4L, "processPayrollStepSequential",
                "PROCESS", 17L, "EMP017", "INVALID_IBAN", "IBAN inválido", "raw");

        assertThat(record.jobExecutionId()).isEqualTo(4L);
        assertThat(record.stepName()).isEqualTo("processPayrollStepSequential");
        assertThat(record.phase()).isEqualTo("PROCESS");
        assertThat(record.lineNumber()).isEqualTo(17L);
        assertThat(record.employeeId()).isEqualTo("EMP017");
        assertThat(record.errorCode()).isEqualTo("INVALID_IBAN");
        assertThat(record.errorMessage()).isEqualTo("IBAN inválido");
        assertThat(record.rawPayload()).isEqualTo("raw");
    }
}
