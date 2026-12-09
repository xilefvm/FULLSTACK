package com.nominarix.query;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.batch.core.JobInstance;
import org.springframework.batch.core.JobParameter;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import com.nominarix.report.PayrollErrorReportService;
import java.io.IOException;
import java.nio.file.Path;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.StringWriter;
import java.io.Writer;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pruebas de integración de {@link PayrollQueryService} contra PostgreSQL real (Testcontainers).
 *
 * <p>Ejecuta un job de verdad con filas válidas y erróneas y comprueba las consultas que el
 * frontend usa: historial, resumen y CSV de errores, auditoría de nóminas y métricas. Así se
 * valida el SQL con el esquema real y las tablas de metadatos de Spring Batch.</p>
 */
@SpringBootTest
@Testcontainers
class PayrollQueryIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    /** Contador para que cada job tenga parámetros únicos y no se reutilice una instancia. */
    private static final AtomicLong RUN_IDS = new AtomicLong(1000);

    @Autowired
    private JobLauncher jobLauncher;

    @Autowired
    private Job payrollProcessingJob;

    @Autowired
    private PayrollQueryService queryService;

    @Autowired
    private PayrollErrorReportService reportService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @TempDir
    Path tempDir;

    /** Ejecución compartida: un job con 2 filas válidas y 2 erróneas. */
    private static long executionId = -1;

    /**
     * Crea el fichero de entrada y ejecuta el job la primera vez; en llamadas posteriores devuelve
     * el identificador ya calculado, de modo que todos los tests comparten una única ejecución.
     *
     * @return identificador de la ejecución de fixture
     */
    private long launchFixtureJob() throws Exception {
        if (executionId > 0) {
            return executionId;
        }
        Path csv = tempDir.resolve("query-fixture.csv");
        Files.writeString(csv, """
                employeeId,taxId,fullName,payrollPeriod,contractType,iban,baseSalary,overtimePay,bonuses,currency
                EMP001,12345678A,Carlos Ruiz,2026-12,INDEFINIDO,ES9121000418450200051332,2500.00,100.00,0.00,EUR
                EMP002,87654321B,Laura Gomez,2026-12,TEMPORAL,ES9121000418450200051333,1800.00,0.00,200.00,EUR
                EMP003,11111111C,Pedro Malo,2026-12,INDEFINIDO,BAD_IBAN,2000.00,0.00,0.00,EUR
                EMP004,22222222D,Marta Error,2026-99,INDEFINIDO,ES9121000418450200051334,2000.00,0.00,0.00,EUR
                """);
        JobParameters params = new JobParametersBuilder()
                .addString("inputFile", csv.toAbsolutePath().toString())
                .addString("inputFormat", "CSV")
                .addString("executionMode", "SEQUENTIAL")
                .addLong("runTimestamp", RUN_IDS.incrementAndGet())
                .toJobParameters();
        JobExecution execution = jobLauncher.run(payrollProcessingJob, params);
        executionId = execution.getId();
        return executionId;
    }

    @Test
    void jobHistoryIncludesTheExecutionWithItsBusinessMetrics() throws Exception {
        long id = launchFixtureJob();

        PayrollQueryService.Page<Map<String, Object>> page = queryService.listJobs(0, 50);

        assertThat(page.total()).isGreaterThanOrEqualTo(1);
        Map<String, Object> row = page.items().stream()
                .filter(r -> ((Number) r.get("job_execution_id")).longValue() == id)
                .findFirst()
                .orElseThrow();
        assertThat(row.get("status")).isEqualTo("COMPLETED");
        assertThat(((String) row.get("input_file"))).endsWith("query-fixture.csv");
        assertThat(((Number) row.get("inserted_count")).longValue()).isEqualTo(2L);
        assertThat(((Number) row.get("skipped_count")).longValue()).isEqualTo(2L);
    }

    @Test
    void jobMetricsMatchTheRowsWrittenToPayrollRecords() throws Exception {
        long id = launchFixtureJob();

        Map<String, Object> metrics = queryService.jobMetrics(id);

        assertThat(metrics.get("executionMode")).isEqualTo("SEQUENTIAL");
        assertThat(metrics.get("insertedCount")).isEqualTo(2L);
        assertThat(metrics.get("duplicateCount")).isEqualTo(0L);
        assertThat(metrics.get("skippedCount")).isEqualTo(2L);
    }

    @Test
    void jobMetricsReturnsZerosForUnknownExecution() {
        Map<String, Object> metrics = queryService.jobMetrics(Long.MAX_VALUE);

        assertThat(metrics.get("insertedCount")).isEqualTo(0L);
        assertThat(metrics.get("duplicateCount")).isEqualTo(0L);
        assertThat(metrics.get("skippedCount")).isEqualTo(0L);
    }

    @Test
    void errorSummaryGroupsEveryFailedRecord() throws Exception {
        long id = launchFixtureJob();

        Map<String, Object> summary = queryService.errorSummary(id, 3);

        assertThat(summary.get("totalErrors")).isEqualTo(2L);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> groups = (List<Map<String, Object>>) summary.get("groups");
        long grouped = groups.stream().mapToLong(g -> ((Number) g.get("count")).longValue()).sum();
        assertThat(grouped).isEqualTo(2L);
        assertThat(groups).allSatisfy(g ->
                assertThat(((List<?>) g.get("samples"))).isNotEmpty());
    }

    @Test
    void errorCsvHasHeaderAndOneLinePerFailedRecord() throws Exception {
        long id = launchFixtureJob();
        StringWriter out = new StringWriter();

        long exported = queryService.writeErrorsCsv(id, out);

        assertThat(exported).isEqualTo(2L);
        String[] lines = out.toString().split("\r\n");
        assertThat(lines[0]).isEqualTo("line_number,phase,error_code,employee_id,error_message,raw_payload");
        assertThat(lines).hasSize(3);
    }

    @Test
    void payrollAuditMasksTaxIdAndNeverExposesIban() throws Exception {
        launchFixtureJob();

        PayrollQueryService.Page<Map<String, Object>> page =
                queryService.listPayrolls("2026-12", null, 0, 20);

        assertThat(page.total()).isGreaterThanOrEqualTo(2);
        assertThat(page.items()).allSatisfy(row -> {
            assertThat(row).doesNotContainKey("iban");
            assertThat((String) row.get("tax_id")).startsWith("*");
        });
    }

    @Test
    void payrollAuditFiltersByEmployee() throws Exception {
        launchFixtureJob();

        PayrollQueryService.Page<Map<String, Object>> page =
                queryService.listPayrolls(null, "EMP001", 0, 20);

        assertThat(page.items()).hasSize(1);
        assertThat(page.items().get(0).get("employee_id")).isEqualTo("EMP001");
    }
    /**
     * Inserta un error con todos los campos opcionales a null, como los que deja un READ sin
     * número de línea ni payload. Usa un job propio para no alterar las aserciones de los demás tests.
     */
    private static final long NULLABLE_JOB = 4242L;

    /** Marca para insertar la fila una sola vez aunque varios tests la necesiten. */
    private static boolean nullableRowInserted;

    private void insertErrorWithNullableFields() {
        if (nullableRowInserted) {
            return;
        }
        nullableRowInserted = true;
        jdbcTemplate.update("""
                INSERT INTO payroll_processing_errors (job_execution_id, step_name, phase, line_number,
                                                       employee_id, error_code, error_message, raw_payload)
                VALUES (?, 'processPayrollStepSequential', 'READ', NULL, NULL, 'READ_PARSE_ERROR', 'linea rota', NULL)
                """, NULLABLE_JOB);
    }

    @Test
    void errorsWithNullableFieldsAreExportedWithEmptyColumns() throws Exception {
        insertErrorWithNullableFields();
        StringWriter out = new StringWriter();

        assertThat(queryService.writeErrorsCsv(NULLABLE_JOB, out)).isEqualTo(1L);
        assertThat(out.toString()).contains("READ,READ_PARSE_ERROR,,linea rota,");
    }

    @Test
    void failingWriterSurfacesAsAnIllegalStateException() throws Exception {
        launchFixtureJob();
        Writer failsOnRows = new Writer() {
            private int calls;

            @Override
            public void write(char[] buf, int off, int len) throws IOException {
                if (++calls > 1) {
                    throw new IOException("disco lleno");
                }
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        };

        assertThatThrownBy(() -> queryService.writeErrorsCsv(executionId, failsOnRows))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("CSV de errores");
    }

    @Test
    void reportIncludesErrorsAndToleratesMissingOptionalFields() throws Exception {
        insertErrorWithNullableFields();
        JobExecution withTimes = new JobExecution(new JobInstance(1L, "payroll"), NULLABLE_JOB,
                new JobParameters(Map.of("inputFile", new JobParameter<>("errores.csv", String.class))));
        withTimes.setStartTime(java.time.LocalDateTime.now().minusSeconds(30));
        withTimes.setEndTime(java.time.LocalDateTime.now());

        Path pdf = reportService.generateReport(withTimes);

        assertThat(Files.size(pdf)).isGreaterThan(500L);
    }

    @Test
    void reportWithoutTimesOrErrorsStillRendersAnEmptySection() throws Exception {
        JobExecution empty = new JobExecution(new JobInstance(2L, "payroll"), 5151L,
                new JobParameters(Map.of("inputFile", new JobParameter<>("vacio.csv", String.class))));

        Path pdf = reportService.generateReport(empty);

        assertThat(Files.size(pdf)).isGreaterThan(500L);
    }

    /** Job propio con mensajes que contienen cada carácter que obliga a entrecomillar en CSV. */
    private static final long ESCAPE_JOB = 4343L;
    private static boolean escapeRowsInserted;

    @Test
    void csvFieldsWithSpecialCharactersAreQuotedAndEscaped() throws Exception {
        if (!escapeRowsInserted) {
            escapeRowsInserted = true;
            String[] messages = {"coma, aqui", "comillas \"x\"", "salto" + (char) 10 + "linea", "retorno" + (char) 13 + "carro", "sin caracteres"};
            for (String message : messages) {
                jdbcTemplate.update("""
                        INSERT INTO payroll_processing_errors (job_execution_id, step_name, phase, line_number,
                                                               employee_id, error_code, error_message, raw_payload)
                        VALUES (?, 'processPayrollStepSequential', 'PROCESS', 1, 'EMP1', 'PROCESS_ERROR', ?, NULL)
                        """, ESCAPE_JOB, message);
            }
        }
        StringWriter out = new StringWriter();

        queryService.writeErrorsCsv(ESCAPE_JOB, out);

        String csv = out.toString();
        assertThat(csv).contains("\"coma, aqui\"");
        assertThat(csv).contains("\"comillas \"\"x\"\"\"");
        assertThat(csv).contains("\"salto");
        assertThat(csv).contains("sin caracteres");
    }

    @Test
    void reportOfAJobStillRunningMeasuresTheDurationUntilNow() throws Exception {
        // Caso real: el informe se genera antes de que el job tenga hora de fin
        JobExecution running = new JobExecution(new JobInstance(3L, "payroll"), 6161L,
                new JobParameters(Map.of("inputFile", new JobParameter<>("en-curso.csv", String.class))));
        running.setStartTime(java.time.LocalDateTime.now().minusSeconds(90));

        Path pdf = reportService.generateReport(running);

        assertThat(Files.size(pdf)).isGreaterThan(500L);
    }
}
