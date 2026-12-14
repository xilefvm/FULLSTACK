package com.nominarix.api;

import com.nominarix.batch.config.PayrollProperties;
import com.nominarix.files.DatasetFileService;
import com.nominarix.files.DatasetFileService.StoredFile;
import com.nominarix.query.PayrollQueryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.batch.core.repository.explore.JobExplorer;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.infrastructure.item.ExecutionContext;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pruebas del controlador de jobs: lanzamiento, estado, informe PDF, generación de datasets y subida.
 *
 * <p>Se centran en el contrato HTTP y en la seguridad de rutas: un {@code inputFile} fuera de
 * {@code input-dir} debe rechazarse antes de tocar el batch. El lanzador y los servicios se simulan.</p>
 */
class PayrollJobControllerTest {

    @TempDir
    Path inputDir;

    private JobLauncher jobLauncher;
    private JobExplorer jobExplorer;
    private DatasetFileService fileService;
    private PayrollDatasetGenerator generator;
    private MockMvc mvc;

    @BeforeEach
    void setUp() throws Exception {
        jobLauncher = mock(JobLauncher.class);
        jobExplorer = mock(JobExplorer.class);
        fileService = mock(DatasetFileService.class);
        generator = mock(PayrollDatasetGenerator.class);
        PayrollProperties props = new PayrollProperties(
                inputDir.toString(), inputDir.resolve("reports").toString(), 500, 5000, 3, 2000, 4);

        PayrollJobController controller = new PayrollJobController(
                jobLauncher,
                mock(Job.class),
                jobExplorer,
                generator,
                props,
                fileService,
                mock(PayrollQueryService.class));

        mvc = MockMvcBuilders.standaloneSetup(controller, new DatasetUploadController(fileService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        // Huella y auditoría simuladas: el fichero no se ha procesado antes
        when(fileService.sha256(any(Path.class))).thenReturn("abc123");
        when(fileService.previousJobFor(anyString())).thenReturn(Optional.empty());
    }

    /** Simula una ejecución de Spring Batch completada con el identificador indicado. */
    private JobExecution completedExecution(long id) {
        JobExecution execution = mock(JobExecution.class);
        when(execution.getId()).thenReturn(id);
        when(execution.getStatus()).thenReturn(BatchStatus.COMPLETED);
        return execution;
    }

    /** Ejecución de consulta con modo, contexto y, opcionalmente, un step ya terminado. */
    private JobExecution queryableExecution(long id, String mode, ExecutionContext context) {
        JobExecution execution = completedExecution(id);
        when(execution.getJobParameters()).thenReturn(new JobParametersBuilder().addString("executionMode", mode).toJobParameters());
        when(execution.getExecutionContext()).thenReturn(context);
        when(execution.getStartTime()).thenReturn(null);
        when(execution.getEndTime()).thenReturn(null);
        return execution;
    }

    // ---------- Lanzamiento ----------

    @Test
    void launchesTheJobInParallelModeWhenRequested() throws Exception {
        Files.writeString(inputDir.resolve("nominas.csv"), "cabecera\n");
        JobExecution execution = completedExecution(11L);
        when(jobLauncher.run(any(), any(JobParameters.class))).thenReturn(execution);

        mvc.perform(post("/api/v1/jobs/payroll")
                        .contentType("application/json")
                        .content("{\"inputFile\":\"nominas.csv\",\"executionMode\":\"PARALLEL\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.jobExecutionId").value(11))
                .andExpect(jsonPath("$.executionMode").value("PARALLEL"))
                .andExpect(jsonPath("$.alreadyProcessed").value(false));
    }

    @Test
    void defaultsToSequentialModeWhenNotProvided() throws Exception {
        Files.writeString(inputDir.resolve("nominas.csv"), "cabecera\n");
        JobExecution execution = completedExecution(12L);
        when(jobLauncher.run(any(), any(JobParameters.class))).thenReturn(execution);

        mvc.perform(post("/api/v1/jobs/payroll")
                        .contentType("application/json")
                        .content("{\"inputFile\":\"nominas.csv\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.executionMode").value("SEQUENTIAL"));
    }

    @Test
    void reportsAlreadyProcessedWithThePreviousJobId() throws Exception {
        Files.writeString(inputDir.resolve("repetido.csv"), "cabecera\n");
        when(fileService.previousJobFor(anyString())).thenReturn(Optional.of(4L));
        JobExecution execution = completedExecution(13L);
        when(jobLauncher.run(any(), any(JobParameters.class))).thenReturn(execution);

        mvc.perform(post("/api/v1/jobs/payroll")
                        .contentType("application/json")
                        .content("{\"inputFile\":\"repetido.csv\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.alreadyProcessed").value(true))
                .andExpect(jsonPath("$.previousJobExecutionId").value(4));
    }

    @Test
    void acceptsAnAbsolutePathThatLiesInsideTheInputDirectory() throws Exception {
        Path file = inputDir.resolve("absoluto.csv");
        Files.writeString(file, "cabecera\n");
        JobExecution execution = completedExecution(14L);
        when(jobLauncher.run(any(), any(JobParameters.class))).thenReturn(execution);

        mvc.perform(post("/api/v1/jobs/payroll")
                        .contentType("application/json")
                        .content("{\"inputFile\":\"" + file.toAbsolutePath().toString().replace("\\", "\\\\") + "\"}"))
                .andExpect(status().isAccepted());
    }

    @Test
    void rejectsAPathOutsideTheInputDirectory() throws Exception {
        mvc.perform(post("/api/v1/jobs/payroll")
                        .contentType("application/json")
                        .content("{\"inputFile\":\"../../secreto.csv\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsAnAbsolutePathOutsideTheInputDirectory() throws Exception {
        Path outside = Files.createTempFile("fuera-", ".csv");
        try {
            mvc.perform(post("/api/v1/jobs/payroll")
                            .contentType("application/json")
                            .content("{\"inputFile\":\"" + outside.toAbsolutePath().toString().replace("\\", "\\\\") + "\"}"))
                    .andExpect(status().isBadRequest());
        } finally {
            Files.deleteIfExists(outside);
        }
    }

    @Test
    void rejectsAFileThatDoesNotExist() throws Exception {
        mvc.perform(post("/api/v1/jobs/payroll")
                        .contentType("application/json")
                        .content("{\"inputFile\":\"no-existe.csv\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsAnUnknownInputFormatBeforeLaunchingTheJob() throws Exception {
        Files.writeString(inputDir.resolve("nominas.csv"), "cabecera\n");
        mvc.perform(post("/api/v1/jobs/payroll")
                        .contentType("application/json")
                        .content("{\"inputFile\":\"nominas.csv\",\"inputFormat\":\"XML\"}"))
                .andExpect(status().isBadRequest());
        org.mockito.Mockito.verifyNoInteractions(jobLauncher);
    }

    @Test
    void rejectsAnUnknownExecutionMode() throws Exception {
        Files.writeString(inputDir.resolve("nominas.csv"), "cabecera\n");

        mvc.perform(post("/api/v1/jobs/payroll")
                        .contentType("application/json")
                        .content("{\"inputFile\":\"nominas.csv\",\"executionMode\":\"TURBO\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void passesAnExplicitInputFormatToTheJob() throws Exception {
        Files.writeString(inputDir.resolve("formato.json"), "[]");
        JobExecution execution = completedExecution(15L);
        when(jobLauncher.run(any(), any(JobParameters.class))).thenReturn(execution);

        mvc.perform(post("/api/v1/jobs/payroll")
                        .contentType("application/json")
                        .content("{\"inputFile\":\"formato.json\",\"inputFormat\":\"JSON\"}"))
                .andExpect(status().isAccepted());
    }

    // ---------- Estado e informe ----------

    @Test
    void statusReturnsNotFoundForAnUnknownExecution() throws Exception {
        when(jobExplorer.getJobExecution(anyLong())).thenReturn(null);

        mvc.perform(get("/api/v1/jobs/999")).andExpect(status().isNotFound());
    }

    @Test
    void statusIncludesModeMetricsAndStepSummaries() throws Exception {
        JobExecution execution = queryableExecution(5L, "PARALLEL", new ExecutionContext());
        StepExecution step = mock(StepExecution.class);
        when(step.getStepName()).thenReturn("processPayrollStepParallel");
        when(step.getReadCount()).thenReturn(100L);
        when(step.getWriteCount()).thenReturn(95L);
        when(step.getSkipCount()).thenReturn(5L);
        when(step.getStatus()).thenReturn(BatchStatus.COMPLETED);
        when(execution.getStepExecutions()).thenReturn(Set.of(step));
        when(jobExplorer.getJobExecution(5L)).thenReturn(execution);

        PayrollQueryService queryService = mock(PayrollQueryService.class);
        when(queryService.jobMetrics(5L)).thenReturn(Map.of("insertedCount", 95L));
        PayrollJobController controller = new PayrollJobController(jobLauncher, mock(Job.class), jobExplorer,
                generator, new PayrollProperties(inputDir.toString(), inputDir.toString(), 1, 1, 1, 1, 1),
                fileService, queryService);
        MockMvc local = MockMvcBuilders.standaloneSetup(controller).build();

        local.perform(get("/api/v1/jobs/5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.executionMode").value("PARALLEL"))
                .andExpect(jsonPath("$.metrics.insertedCount").value(95))
                .andExpect(jsonPath("$.steps[0].stepName").value("processPayrollStepParallel"))
                .andExpect(jsonPath("$.steps[0].skipCount").value(5));
    }

    @Test
    void errorReportIsNotFoundWhenTheExecutionIsUnknown() throws Exception {
        when(jobExplorer.getJobExecution(anyLong())).thenReturn(null);

        mvc.perform(get("/api/v1/jobs/77/error-report")).andExpect(status().isNotFound());
    }

    @Test
    void errorReportIsNotFoundWhenNoReportWasGenerated() throws Exception {
        ExecutionContext context = new ExecutionContext();
        context.putString("errorReportPath", inputDir.resolve("no-generado.pdf").toString());
        JobExecution ex78 = queryableExecution(78L, "SEQUENTIAL", context);
        when(jobExplorer.getJobExecution(78L)).thenReturn(ex78);

        mvc.perform(get("/api/v1/jobs/78/error-report")).andExpect(status().isNotFound());
    }

    @Test
    void errorReportIsServedAsPdfAttachmentWhenItExists() throws Exception {
        Path pdf = inputDir.resolve("informe.pdf");
        Files.write(pdf, "%PDF-1.4 contenido".getBytes(StandardCharsets.US_ASCII));
        ExecutionContext context = new ExecutionContext();
        context.putString("errorReportPath", pdf.toString());
        JobExecution ex79 = queryableExecution(79L, "SEQUENTIAL", context);
        when(jobExplorer.getJobExecution(79L)).thenReturn(ex79);

        mvc.perform(get("/api/v1/jobs/79/error-report"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/pdf"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                        .string("Content-Disposition", "attachment; filename=\"error-report-job-79.pdf\""));
    }

    // ---------- Generación de datasets ----------

    @Test
    void generateDatasetReturnsTheFilePathAndDefaults() throws Exception {
        Path generated = inputDir.resolve("payroll-100000.csv");
        when(generator.generate(any(), anyString(), anyInt(), anyDouble(), anyString()))
                .thenReturn(generated);

        mvc.perform(post("/api/v1/datasets/generate"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.format").value("CSV"))
                .andExpect(jsonPath("$.records").value(100000))
                .andExpect(jsonPath("$.filePath").value(generated.toAbsolutePath().toString()));
    }

    // ---------- Subida ----------

    @Test
    void uploadReturnsTheStoredFileMetadata() throws Exception {
        StoredFile stored = new StoredFile("20261209-120000-datos.csv", 8L, "abc", false, null);
        when(fileService.store(any())).thenReturn(stored);
        MockMultipartFile file = new MockMultipartFile("file", "datos.csv", "text/csv",
                "a,b\n".getBytes(StandardCharsets.UTF_8));

        mvc.perform(multipart("/api/v1/datasets/upload").file(file))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fileName").value("20261209-120000-datos.csv"))
                .andExpect(jsonPath("$.alreadyProcessed").value(false));
    }


    @Test
    void rejectsAPathThatIsADirectoryInsteadOfAFile() throws Exception {
        Files.createDirectories(inputDir.resolve("carpeta"));

        mvc.perform(post("/api/v1/jobs/payroll")
                        .contentType("application/json")
                        .content("{\"inputFile\":\"carpeta\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void errorReportFallsBackToTheReportDirWhenTheRecordedPathDoesNotExist() throws Exception {
        Path reportDir = inputDir.resolve("reports");
        Files.createDirectories(reportDir);
        Files.write(reportDir.resolve("error-report-job-81.pdf"), "%PDF-1.4 fallback".getBytes(StandardCharsets.US_ASCII));
        ExecutionContext context = new ExecutionContext();
        context.putString("errorReportPath", "C:\\otra-maquina\\error-report-job-81.pdf");
        JobExecution ex81 = queryableExecution(81L, "SEQUENTIAL", context);
        when(jobExplorer.getJobExecution(81L)).thenReturn(ex81);

        mvc.perform(get("/api/v1/jobs/81/error-report"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/pdf"));
    }

    @Test
    void errorReportIsNotFoundWhenTheExecutionHasNoReportPathRecorded() throws Exception {
        JobExecution ex = queryableExecution(80L, "SEQUENTIAL", new ExecutionContext());
        when(jobExplorer.getJobExecution(80L)).thenReturn(ex);

        mvc.perform(get("/api/v1/jobs/80/error-report")).andExpect(status().isNotFound());
    }
}
