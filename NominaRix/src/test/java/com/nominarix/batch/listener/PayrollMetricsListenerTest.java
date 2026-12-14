package com.nominarix.batch.listener;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.nominarix.support.JdbcInvocations;

/**
 * Pruebas del listener de métricas por step: solo el step de procesamiento registra los omitidos en BD
 * y solo se incrementa el contador de procesados si hubo escrituras.
 */
class PayrollMetricsListenerTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final PayrollMetricsListener listener = new PayrollMetricsListener(registry, jdbc);

    private StepExecution step(String name, long writes) {
        StepExecution step = mock(StepExecution.class);
        when(step.getStepName()).thenReturn(name);
        when(step.getWriteCount()).thenReturn(writes);
        when(step.getReadCount()).thenReturn(writes);
        when(step.getSkipCount()).thenReturn(0L);
        when(step.getCommitCount()).thenReturn(1L);
        when(step.getExitStatus()).thenReturn(ExitStatus.COMPLETED);
        when(step.getJobExecutionId()).thenReturn(3L);
        when(step.getJobParameters()).thenReturn(new JobParameters());
        return step;
    }

    @Test
    void reportStepWithoutWritesRecordsNothingButTheStatus() {
        listener.afterStep(step("generateErrorReportStep", 0));

        assertThat(registry.find("nominarix.records.processed").counter()).isNull();
        assertThat(JdbcInvocations.updates(jdbc)).isEmpty();
    }

    @Test
    void processingStepCountsWritesAndStoresTheSkipMetricsInTheDatabase() {
        listener.afterStep(step("processPayrollStepSequential", 40));

        assertThat(registry.counter("nominarix.records.processed", "step", "processPayrollStepSequential").count())
                .isEqualTo(40.0);
        assertThat(JdbcInvocations.updates(jdbc)).hasSize(1);
    }

    @Test
    void theModeDefaultsToSequentialWhenTheJobParameterIsMissing() {
        listener.afterStep(step("processPayrollStepParallel", 1));

        List<Object> params = JdbcInvocations.parameters(JdbcInvocations.updates(jdbc).get(0));
        assertThat(params.get(1)).isEqualTo("SEQUENTIAL");
    }
}
