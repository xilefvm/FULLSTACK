package com.nominarix.batch;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Testcontainers
class PayrollJobIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired
    private JobOperator jobOperator;

    @Autowired
    private Job payrollProcessingJob;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @TempDir
    Path tempDir;

    @Test
    void migratesExistingBatchFiveJobInstancesWithoutReusingIds() {
        var migration = Flyway.configure()
                .dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
                .schemas("legacy_batch");
        migration.target("2").load().migrate();
        jdbcTemplate.execute("CREATE TABLE legacy_batch.batch_job_instance (LIKE public.batch_job_instance INCLUDING ALL)");
        jdbcTemplate.execute("CREATE SEQUENCE legacy_batch.batch_job_seq START WITH 73");
        jdbcTemplate.update("""
                INSERT INTO legacy_batch.batch_job_instance (job_instance_id, job_name, job_key)
                VALUES (73, 'payrollProcessingJob', 'legacy-key')
                """);

        migration.target("3").load().migrate();

        assertThat(jdbcTemplate.queryForObject("""
                SELECT job_key FROM legacy_batch.batch_job_instance WHERE job_instance_id = 73
                """, String.class)).isEqualTo("legacy-key");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT nextval('legacy_batch.batch_job_instance_seq')", Long.class)).isEqualTo(74L);
    }

    @Test
    void failedLoadStillGeneratesReportAndLeavesJobFailed() throws Exception {
        Path malformedJson = Files.writeString(tempDir.resolve("malformed.json"), "{\"not\": \"an array\"}");
        JobParameters params = new JobParametersBuilder()
                .addString("inputFile", malformedJson.toString())
                .addString("inputFormat", "JSON")
                .toJobParameters();

        JobExecution execution = jobOperator.start(payrollProcessingJob, params);

        assertThat(execution.getStatus()).isEqualTo(BatchStatus.FAILED);
        assertThat(execution.getStepExecutions())
                .anySatisfy(step -> {
                    assertThat(step.getStepName()).isEqualTo("generateErrorReportStep");
                    assertThat(step.getStatus()).isEqualTo(BatchStatus.COMPLETED);
                });
    }

    @Test
    void shouldProcessValidRecordsSkipInvalidOnesEnsureIdempotencyAndGeneratePdfReport() throws Exception {
        Path csvFile = tempDir.resolve("test-payroll.csv");
        Files.writeString(csvFile, """
                employeeId,taxId,fullName,payrollPeriod,contractType,iban,baseSalary,overtimePay,bonuses,currency
                EMP001,12345678A,Carlos Ruiz,2026-12,INDEFINIDO,ES9121000418450200051332,2500.00,100.00,0.00,EUR
                EMP002,87654321B,Laura Gómez,2026-12,TEMPORAL,ES9121000418450200051333,1800.00,0.00,200.00,EUR
                EMP003,11111111C,Pedro Malo,2026-12,INDEFINIDO,BAD_IBAN,2000.00,0.00,0.00,EUR
                EMP004,22222222D,Marta Error,2026-99,INDEFINIDO,ES9121000418450200051334,2000.00,0.00,0.00,EUR
                """);

        JobParameters params1 = new JobParametersBuilder()
                .addString("inputFile", csvFile.toAbsolutePath().toString())
                .addString("inputFormat", "CSV")
                .addLong("runTimestamp", 1L)
                .toJobParameters();

        JobExecution exec1 = jobOperator.start(payrollProcessingJob, params1);
        assertThat(exec1.getStatus()).isEqualTo(BatchStatus.COMPLETED);

        Integer validCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM payroll_records", Integer.class);
        Integer errorCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM payroll_processing_errors WHERE job_execution_id = ?",
                Integer.class, exec1.getId());

        assertThat(validCount).isEqualTo(2);
        assertThat(errorCount).isEqualTo(2);

        String pdfPath = exec1.getExecutionContext().getString("errorReportPath");
        assertThat(pdfPath).isNotBlank();
        assertThat(Files.exists(Path.of(pdfPath))).isTrue();
        assertThat(Files.size(Path.of(pdfPath))).isGreaterThan(500L);

        // Re-run same file: idempotency must prevent duplicate rows in payroll_records
        JobParameters params2 = new JobParametersBuilder()
                .addString("inputFile", csvFile.toAbsolutePath().toString())
                .addString("inputFormat", "CSV")
                .addString("executionMode", "PARALLEL")
                .addLong("runTimestamp", 2L)
                .toJobParameters();

        JobExecution exec2 = jobOperator.start(payrollProcessingJob, params2);
        assertThat(exec2.getStatus()).isEqualTo(BatchStatus.COMPLETED);

        Integer validCountAfterRerun = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM payroll_records", Integer.class);
        assertThat(validCountAfterRerun).isEqualTo(2);

        // Métricas exactas por ejecución (payroll_job_metrics)
        var m1 = jdbcTemplate.queryForMap(
                "SELECT execution_mode, inserted_count, duplicate_count, skipped_count FROM payroll_job_metrics WHERE job_execution_id = ?",
                exec1.getId());
        assertThat(m1.get("execution_mode")).isEqualTo("SEQUENTIAL");
        assertThat(((Number) m1.get("inserted_count")).longValue()).isEqualTo(2L);
        assertThat(((Number) m1.get("duplicate_count")).longValue()).isZero();
        assertThat(((Number) m1.get("skipped_count")).longValue()).isEqualTo(2L);

        var m2 = jdbcTemplate.queryForMap(
                "SELECT execution_mode, inserted_count, duplicate_count, skipped_count FROM payroll_job_metrics WHERE job_execution_id = ?",
                exec2.getId());
        assertThat(m2.get("execution_mode")).isEqualTo("PARALLEL");
        assertThat(((Number) m2.get("inserted_count")).longValue()).isZero();
        assertThat(((Number) m2.get("duplicate_count")).longValue()).isEqualTo(2L);
        assertThat(((Number) m2.get("skipped_count")).longValue()).isEqualTo(2L);

        // El modo PARALLEL debe enrutar al step paralelo
        Integer parallelSteps = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM BATCH_STEP_EXECUTION WHERE JOB_EXECUTION_ID = ? AND STEP_NAME = 'processPayrollStepParallel'",
                Integer.class, exec2.getId());
        assertThat(parallelSteps).isEqualTo(1);
    }
}
