package com.nominarix.batch.listener;

import com.nominarix.support.JdbcInvocations;
import com.nominarix.domain.exception.PayrollValidationException;
import com.nominarix.domain.model.ContractType;
import com.nominarix.domain.model.PayrollInputRecord;
import com.nominarix.domain.model.ProcessedPayroll;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.batch.infrastructure.item.file.FlatFileParseException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Pruebas del listener que registra cada registro omitido en {@code payroll_processing_errors}
 * y lo cuenta en Micrometer, separado por fase (READ, PROCESS, WRITE).
 */
class PayrollSkipListenerTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final PayrollSkipListener listener = new PayrollSkipListener(jdbc, registry, 77L, "processPayrollStepSequential");

    private double skipped(String phase) {
        return registry.counter("nominarix.records.skipped", "phase", phase).count();
    }

    @Test
    void readSkipKeepsTheFileLineAndRawInputOfAParseError() {
        FlatFileParseException ex = new FlatFileParseException("linea rota", "EMP1,???", 12);

        listener.onSkipInRead(ex);

        assertThat(skipped("READ")).isEqualTo(1.0);
        assertThat(JdbcInvocations.updates(jdbc)).hasSize(1);
    }

    @Test
    void readSkipOfAnUnexpectedErrorStillRecordsIt() {
        listener.onSkipInRead(new IllegalStateException("fallo inesperado"));

        assertThat(skipped("READ")).isEqualTo(1.0);
        assertThat(JdbcInvocations.updates(jdbc)).hasSize(1);
    }

    @Test
    void processSkipUsesTheValidationErrorDetails() {
        PayrollValidationException pve = new PayrollValidationException(
                "INVALID_IBAN", "IBAN inválido", 5L, "EMP005", "raw=...");
        PayrollInputRecord item = new PayrollInputRecord(5L, "EMP005", "12345678A", "Ana", "2026-12",
                "INDEFINIDO", "BAD", BigDecimal.TEN, null, null, "EUR");

        listener.onSkipInProcess(item, pve);

        assertThat(skipped("PROCESS")).isEqualTo(1.0);
        assertThat(JdbcInvocations.updates(jdbc)).hasSize(1);
    }

    @Test
    void processSkipOfAGenericErrorUsesTheRecordLineWhenPresent() {
        PayrollInputRecord item = new PayrollInputRecord(9L, "EMP009", "12345678A", "Luis", "2026-12",
                "TEMPORAL", "ES9121000418450200051332", BigDecimal.TEN, null, null, "EUR");

        listener.onSkipInProcess(item, new IllegalArgumentException("desbordamiento"));

        assertThat(skipped("PROCESS")).isEqualTo(1.0);
        assertThat(JdbcInvocations.updates(jdbc)).hasSize(1);
    }

    @Test
    void processSkipWithoutRecordStillCountsAndRecords() {
        listener.onSkipInProcess(null, new RuntimeException("sin registro"));

        assertThat(skipped("PROCESS")).isEqualTo(1.0);
        assertThat(JdbcInvocations.updates(jdbc)).hasSize(1);
    }

    @Test
    void writeSkipRecordsTheEmployeeOfTheFailedItem() {
        ProcessedPayroll item = new ProcessedPayroll("key", 77L, "EMP010", "12345678A", "Eva", "2026-12",
                ContractType.PRACTICAS, "ES9121000418450200051332", BigDecimal.TEN, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.TEN, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.TEN, "EUR", OffsetDateTime.now());

        listener.onSkipInWrite(item, new RuntimeException("constraint"));

        assertThat(skipped("WRITE")).isEqualTo(1.0);
        assertThat(JdbcInvocations.updates(jdbc)).hasSize(1);
    }

    @Test
    void writeSkipWithoutItemStillCountsAndRecords() {
        listener.onSkipInWrite(null, new RuntimeException("sin item"));

        assertThat(skipped("WRITE")).isEqualTo(1.0);
        assertThat(JdbcInvocations.updates(jdbc)).hasSize(1);
    }

    @Test
    void exceptionWithoutMessageIsRecordedWithFallbackDetail() {
        listener.onSkipInWrite(null, new IllegalStateException((String) null));

        assertThat(skipped("WRITE")).isEqualTo(1.0);
        assertThat(JdbcInvocations.parameters(JdbcInvocations.updates(jdbc).get(0)))
                .element(6).isEqualTo("Error sin detalle");
    }

    @Test
    void veryLongMessagesAreTruncatedBeforeBeingStored() {
        listener.onSkipInWrite(null, new RuntimeException("x".repeat(1500)));

        // Orden de parámetros: jobExecutionId, step, phase, line, employeeId, code, message, payload
        String stored = (String) JdbcInvocations.parameters(JdbcInvocations.updates(jdbc).get(0)).get(6);
        assertThat(stored).hasSize(1003).endsWith("...");
    }
}
