package com.nominarix.batch.listener;

import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.listener.JobExecutionListener;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.batch.core.listener.StepExecutionListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Listener de observabilidad que publica métricas personalizadas en Micrometer/Prometheus
 * y registra trazas estructuradas de inicio y fin de cada job y step.
 */
@Component
public class PayrollMetricsListener implements JobExecutionListener, StepExecutionListener {

    private static final Logger log = LoggerFactory.getLogger(PayrollMetricsListener.class);

    private final MeterRegistry meterRegistry;
    private final JdbcTemplate jdbcTemplate;

    public PayrollMetricsListener(MeterRegistry meterRegistry, JdbcTemplate jdbcTemplate) {
        this.meterRegistry = meterRegistry;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void beforeJob(JobExecution jobExecution) {
        log.info("Iniciando job Nominarix jobExecutionId={} params={}",
                jobExecution.getId(), jobExecution.getJobParameters());
    }

    @Override
    public void afterJob(JobExecution jobExecution) {
        log.info("Finalizado job Nominarix jobExecutionId={} status={}",
                jobExecution.getId(), jobExecution.getStatus());
    }

    @Override
    public ExitStatus afterStep(StepExecution stepExecution) {
        long written = stepExecution.getWriteCount();
        if (written > 0) {
            meterRegistry.counter("nominarix.records.processed", "step", stepExecution.getStepName())
                    .increment(written);
        }
        if (stepExecution.getStepName().startsWith("processPayrollStep")) {
            String mode = stepExecution.getJobParameters().getString("executionMode", "SEQUENTIAL");
            jdbcTemplate.update("""
                    INSERT INTO payroll_job_metrics (job_execution_id, execution_mode, skipped_count, updated_at)
                    VALUES (?, ?, ?, NOW())
                    ON CONFLICT (job_execution_id) DO UPDATE SET
                        skipped_count = EXCLUDED.skipped_count,
                        updated_at = NOW()
                    """, stepExecution.getJobExecutionId(), mode, stepExecution.getSkipCount());
        }
        log.info("Step {} finalizado: read={}, write={}, skip={}, commitCount={}",
                stepExecution.getStepName(),
                stepExecution.getReadCount(),
                stepExecution.getWriteCount(),
                stepExecution.getSkipCount(),
                stepExecution.getCommitCount());
        return stepExecution.getExitStatus();
    }
}
