package com.nominarix.batch.config;

import com.fasterxml.jackson.core.JsonParseException;
import com.nominarix.batch.listener.PayrollMetricsListener;
import com.nominarix.batch.listener.PayrollSkipListener;
import com.nominarix.batch.processor.PayrollItemProcessor;
import com.nominarix.batch.reader.PayrollItemReaderFactory;
import com.nominarix.batch.writer.IdempotentPayrollWriter;
import com.nominarix.domain.exception.PayrollValidationException;
import com.nominarix.domain.model.PayrollInputRecord;
import com.nominarix.domain.model.ProcessedPayroll;
import com.nominarix.report.GenerateErrorReportTasklet;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.job.flow.JobExecutionDecider;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.flow.FlowExecutionStatus;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.launch.support.RunIdIncrementer;
import org.springframework.batch.core.launch.support.TaskExecutorJobLauncher;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.item.ItemStreamReader;
import org.springframework.batch.item.file.FlatFileParseException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.core.task.TaskExecutor;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.retry.backoff.ExponentialBackOffPolicy;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Configuración central de Spring Batch para el procesamiento masivo de nóminas.
 *
 * <p><b>Arquitectura del Job ({@code payrollProcessingJob}):</b></p>
 * <ol>
 *   <li>{@code executionModeDecider}: enruta según el job parameter {@code executionMode}.</li>
 *   <li>{@code processPayrollStepSequential} o {@code processPayrollStepParallel}: lectura en streaming,
 *       validación/cálculo y escritura idempotente en chunks. El modo paralelo reparte chunks entre
 *       {@code nominarix.batch.concurrency} hilos; el reader está sincronizado y el resto de
 *       componentes son stateless por chunk.</li>
 *   <li>{@code generateErrorReportStep}: tasklet de cierre que genera el informe PDF de errores.</li>
 * </ol>
 *
 * <p><b>Tolerancia a fallos:</b> los errores de negocio o de parseo se <i>omiten</i> (skip) hasta
 * {@code skip-limit}; los errores transitorios de BD ({@link TransientDataAccessException},
 * {@link CannotAcquireLockException}) se <i>reintentan</i> con backoff exponencial hasta
 * {@code retry-limit} y, si persisten, fallan el step.</p>
 */
@Configuration
@EnableConfigurationProperties(PayrollProperties.class)
public class BatchConfig {

    /** Nombre del step secuencial; el listener de métricas lo usa para registrar {@code skipped_count}. */
    public static final String STEP_SEQUENTIAL = "processPayrollStepSequential";
    /** Nombre del step paralelo. */
    public static final String STEP_PARALLEL = "processPayrollStepParallel";

    /**
     * Enruta el job según {@code executionMode}. Cualquier valor distinto de {@code PARALLEL}
     * se trata como {@code SEQUENTIAL} (valor por defecto).
     */
    @Bean
    public JobExecutionDecider executionModeDecider() {
        return (JobExecution jobExecution, StepExecution stepExecution) -> {
            String mode = jobExecution.getJobParameters().getString("executionMode", "SEQUENTIAL");
            return new FlowExecutionStatus("PARALLEL".equalsIgnoreCase(mode) ? "PARALLEL" : "SEQUENTIAL");
        };
    }

    /**
     * Pool acotado para el modo {@code PARALLEL}. El tamaño se limita a {@code concurrency} para
     * no saturar HikariCP (pool máximo de 20 conexiones en {@code application.yml}).
     */
    @Bean(destroyMethod = "shutdown")
    public ThreadPoolTaskExecutor payrollParallelTaskExecutor(PayrollProperties properties) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(properties.concurrency());
        executor.setMaxPoolSize(properties.concurrency());
        executor.setThreadNamePrefix("payroll-");
        executor.initialize();
        return executor;
    }

    @Bean
    public ThreadPoolTaskExecutor payrollLaunchExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(16);
        executor.setThreadNamePrefix("payroll-job-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(25);
        return executor;
    }

    @Bean
    public TaskExecutorJobLauncher payrollApiJobLauncher(
            JobRepository jobRepository,
            @Qualifier("payrollLaunchExecutor") TaskExecutor payrollLaunchExecutor
    ) {
        TaskExecutorJobLauncher launcher = new TaskExecutorJobLauncher();
        launcher.setJobRepository(jobRepository);
        launcher.setTaskExecutor(payrollLaunchExecutor);
        return launcher;
    }

    /**
     * Define el job principal con {@link RunIdIncrementer} para permitir múltiples ejecuciones
     * parametrizadas y trazabilidad completa en {@code BATCH_JOB_EXECUTION}.
     */
    @Bean
    public Job payrollProcessingJob(
            JobRepository jobRepository,
            JobExecutionDecider executionModeDecider,
            Step processPayrollStepSequential,
            Step processPayrollStepParallel,
            Step generateErrorReportStep,
            PayrollMetricsListener metricsListener
    ) {
        JobExecutionDecider processingOutcome = (execution, reportStep) -> {
            boolean allStepsCompleted = execution.getStepExecutions().stream()
                    .allMatch(step -> step.getStatus() == BatchStatus.COMPLETED);
            return new FlowExecutionStatus(allStepsCompleted ? "COMPLETED" : "FAILED");
        };

        return new JobBuilder("payrollProcessingJob", jobRepository)
                .incrementer(new RunIdIncrementer())
                .listener(metricsListener)
                .start(executionModeDecider)
                    .on("PARALLEL").to(processPayrollStepParallel)
                .from(executionModeDecider)
                    .on("SEQUENTIAL").to(processPayrollStepSequential)
                .from(processPayrollStepParallel)
                    .on("*").to(generateErrorReportStep)
                .from(processPayrollStepSequential)
                    .on("*").to(generateErrorReportStep)
                .from(generateErrorReportStep)
                    .on("*").to(processingOutcome)
                .from(processingOutcome)
                    .on("FAILED").fail()
                .from(processingOutcome)
                    .on("COMPLETED").end()
                .end()
                .build();
    }

    /**
     * Step de procesamiento en modo secuencial (un único hilo, {@link SyncTaskExecutor}).
     */
    @Bean
    public Step processPayrollStepSequential(
            JobRepository jobRepository,
            PlatformTransactionManager transactionManager,
            PayrollProperties properties,
            ItemStreamReader<PayrollInputRecord> payrollItemReader,
            PayrollItemProcessor payrollItemProcessor,
            IdempotentPayrollWriter payrollWriter,
            PayrollSkipListener skipListener,
            PayrollMetricsListener metricsListener
    ) {
        return buildProcessStep(STEP_SEQUENTIAL, jobRepository, transactionManager, properties,
                payrollItemReader, payrollItemProcessor, payrollWriter, skipListener, metricsListener,
                new SyncTaskExecutor(), 1);
    }

    /**
     * Step de procesamiento en modo paralelo: chunks distribuidos en el pool acotado de {@code concurrency} hilos.
     */
    @Bean
    public Step processPayrollStepParallel(
            JobRepository jobRepository,
            PlatformTransactionManager transactionManager,
            PayrollProperties properties,
            ItemStreamReader<PayrollInputRecord> payrollItemReader,
            PayrollItemProcessor payrollItemProcessor,
            IdempotentPayrollWriter payrollWriter,
            PayrollSkipListener skipListener,
            PayrollMetricsListener metricsListener,
            @Qualifier("payrollParallelTaskExecutor") ThreadPoolTaskExecutor payrollParallelTaskExecutor
    ) {
        return buildProcessStep(STEP_PARALLEL, jobRepository, transactionManager, properties,
                payrollItemReader, payrollItemProcessor, payrollWriter, skipListener, metricsListener,
                payrollParallelTaskExecutor, properties.concurrency());
    }

    /**
     * Construye el step de procesamiento común a ambos modos.
     *
     * <p><b>Por qué {@code noRollback(PayrollValidationException.class)}:</b> evita que Spring Batch
     * deshaga el chunk entero cuando un único registro falla en {@code ItemProcessor}.</p>
     */
    private Step buildProcessStep(
            String name,
            JobRepository jobRepository,
            PlatformTransactionManager transactionManager,
            PayrollProperties properties,
            ItemStreamReader<PayrollInputRecord> reader,
            PayrollItemProcessor processor,
            IdempotentPayrollWriter writer,
            PayrollSkipListener skipListener,
            PayrollMetricsListener metricsListener,
            TaskExecutor executor,
            int throttleLimit
    ) {
        ExponentialBackOffPolicy backOff = new ExponentialBackOffPolicy();
        backOff.setInitialInterval(500L);
        backOff.setMultiplier(2.0);
        backOff.setMaxInterval(5_000L);

        return new StepBuilder(name, jobRepository)
                .<PayrollInputRecord, ProcessedPayroll>chunk(properties.chunkSize(), transactionManager)
                .reader(reader)
                .processor(processor)
                .writer(writer)
                .faultTolerant()
                .skipLimit(properties.skipLimit())
                .skip(PayrollValidationException.class)
                .skip(FlatFileParseException.class)
                .skip(JsonParseException.class)
                .skip(IllegalArgumentException.class)
                .noRollback(PayrollValidationException.class)
                .retryLimit(properties.retryLimit())
                .retry(TransientDataAccessException.class)
                .retry(CannotAcquireLockException.class)
                .backOffPolicy(backOff)
                .listener(skipListener)
                .listener(metricsListener)
                .taskExecutor(executor)
                .throttleLimit(throttleLimit)
                .build();
    }

    /**
     * Step final encargado de generar el informe PDF con el resumen y detalle de errores del job.
     */
    @Bean
    public Step generateErrorReportStep(
            JobRepository jobRepository,
            PlatformTransactionManager transactionManager,
            GenerateErrorReportTasklet generateErrorReportTasklet
    ) {
        return new StepBuilder("generateErrorReportStep", jobRepository)
                .tasklet(generateErrorReportTasklet, transactionManager)
                .build();
    }

    /**
     * Reader {@code @StepScope} instanciado dinámicamente según los {@code JobParameters} de cada ejecución.
     */
    @Bean
    @StepScope
    public ItemStreamReader<PayrollInputRecord> payrollItemReader(
            PayrollItemReaderFactory readerFactory,
            @Value("#{jobParameters['inputFile']}") String inputFile,
            @Value("#{jobParameters['inputFormat']}") String inputFormat
    ) {
        return readerFactory.createReader(inputFile, inputFormat);
    }
}
