package com.nominarix.batch.listener;

import com.nominarix.domain.exception.PayrollValidationException;
import com.nominarix.domain.model.PayrollInputRecord;
import com.nominarix.domain.model.ProcessedPayroll;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.listener.SkipListener;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.infrastructure.item.file.FlatFileParseException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.Objects;

/**
 * Listener de tolerancia a fallos que captura registros omitidos (<em>skips</em>) en lectura,
 * procesamiento o escritura y los persiste en {@code payroll_processing_errors}.
 *
 * <p><b>Por qué persistir en PostgreSQL en lugar de acumular en memoria:</b> Si un fichero
 * defectuoso contiene miles de errores, mantenerlos en una lista en memoria podría provocar
 * un {@link OutOfMemoryError}. Persistirlos permite que {@link com.nominarix.report.PayrollErrorReportService}
 * los lea en streaming al finalizar el job.</p>
 */
@Component
@StepScope
public class PayrollSkipListener implements SkipListener<PayrollInputRecord, ProcessedPayroll> {

    private static final Logger log = LoggerFactory.getLogger(PayrollSkipListener.class);

    private static final String INSERT_ERROR_SQL = """
            INSERT INTO payroll_processing_errors (
                job_execution_id, step_name, phase, line_number, employee_id,
                error_code, error_message, raw_payload
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private final JdbcTemplate jdbcTemplate;
    private final MeterRegistry meterRegistry;
    private final Long jobExecutionId;
    private final String stepName;

    public PayrollSkipListener(
            JdbcTemplate jdbcTemplate,
            MeterRegistry meterRegistry,
            @Value("#{stepExecution.jobExecutionId}") Long jobExecutionId,
            @Value("#{stepExecution.stepName}") String stepName
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.meterRegistry = meterRegistry;
        this.jobExecutionId = jobExecutionId;
        this.stepName = stepName;
    }

    @Override
    public void onSkipInRead(Throwable t) {
        meterRegistry.counter("nominarix.records.skipped", "phase", "READ").increment();
        Long line = null;
        String raw = null;

        if (t instanceof FlatFileParseException ffpe) {
            line = (long) ffpe.getLineNumber();
            raw = truncate(ffpe.getInput(), 500);
        }

        log.warn("Registro omitido en READ (jobExecutionId={}, line={}): {}", jobExecutionId, line, t.getMessage());
        persistError("READ", line, null, "READ_PARSE_ERROR", truncate(t.getMessage(), 1000), raw);
    }

    @Override
    public void onSkipInProcess(PayrollInputRecord item, Throwable t) {
        meterRegistry.counter("nominarix.records.skipped", "phase", "PROCESS").increment();
        if (t instanceof PayrollValidationException pve) {
            persistError("PROCESS", pve.getLineNumber(), pve.getEmployeeId(),
                    pve.getErrorCode(), truncate(pve.getMessage(), 1000), truncate(pve.getRawPayload(), 500));
        } else {
            persistError("PROCESS", item != null ? item.lineNumber() : null,
                    item != null ? item.employeeId() : null,
                    "PROCESS_ERROR", truncate(t.getMessage(), 1000), null);
        }
    }

    @Override
    public void onSkipInWrite(ProcessedPayroll item, Throwable t) {
        meterRegistry.counter("nominarix.records.skipped", "phase", "WRITE").increment();
        log.warn("Registro omitido en WRITE (jobExecutionId={}, emp={}): {}",
                jobExecutionId, item != null ? item.employeeId() : "unknown", t.getMessage());
        persistError("WRITE", null, item != null ? item.employeeId() : null,
                "WRITE_ERROR", truncate(t.getMessage(), 1000), null);
    }

    private void persistError(String phase, Long lineNumber, String employeeId,
                              String errorCode, String errorMessage, String rawPayload) {
        jdbcTemplate.update(INSERT_ERROR_SQL,
                jobExecutionId, stepName, phase, lineNumber, truncate(employeeId, 61),
                errorCode, Objects.requireNonNullElse(errorMessage, "Error sin detalle"), rawPayload);
    }

    private static String truncate(String s, int maxLen) {
        if (s == null) {
            return null;
        }
        String safe = s.replace('\0', ' ');
        int length = safe.codePointCount(0, safe.length());
        return length <= maxLen ? safe : safe.substring(0, safe.offsetByCodePoints(0, maxLen)) + "...";
    }
}
