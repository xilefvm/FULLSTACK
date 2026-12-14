package com.nominarix.api;

import com.nominarix.batch.config.PayrollProperties;
import com.nominarix.files.DatasetFileService;
import com.nominarix.query.PayrollQueryService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.repository.explore.JobExplorer;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Controlador REST para operar el motor batch de Nominarix:
 * lanzar ejecuciones, consultar métricas/estado, descargar el informe PDF de errores
 * y generar datasets sintéticos de prueba (+100.000 registros).
 */
@RestController
@RequestMapping("/api/v1")
@Validated
public class PayrollJobController {

    private final JobLauncher jobLauncher;
    private final Job payrollProcessingJob;
    private final JobExplorer jobExplorer;
    private final PayrollDatasetGenerator datasetGenerator;
    private final PayrollProperties properties;
    private final DatasetFileService fileService;
    private final PayrollQueryService queryService;

    public PayrollJobController(
            @Qualifier("payrollApiJobLauncher") JobLauncher jobLauncher,
            Job payrollProcessingJob,
            JobExplorer jobExplorer,
            PayrollDatasetGenerator datasetGenerator,
            PayrollProperties properties,
            DatasetFileService fileService,
            PayrollQueryService queryService
    ) {
        this.jobLauncher = jobLauncher;
        this.payrollProcessingJob = payrollProcessingJob;
        this.jobExplorer = jobExplorer;
        this.datasetGenerator = datasetGenerator;
        this.properties = properties;
        this.fileService = fileService;
        this.queryService = queryService;
    }

    /**
     * Petición para lanzar el procesamiento de un fichero CSV o JSON.
     *
     * @param inputFile   Ruta relativa dentro de {@code nominarix.batch.input-dir} o ruta al fichero dentro del directorio permitido.
     * @param inputFormat Formato opcional ({@code CSV} o {@code JSON}).
     */
    public record LaunchJobRequest(
            @NotBlank String inputFile,
            @Pattern(regexp = "(?i)\\s*(?:CSV|JSON)?\\s*", message = "inputFormat debe ser CSV o JSON")
            String inputFormat,
            @Pattern(regexp = "SEQUENTIAL|PARALLEL", message = "executionMode debe ser SEQUENTIAL o PARALLEL")
            String executionMode
    ) {
    }

    /**
     * Lanza una nueva ejecución de {@code payrollProcessingJob} validando previamente que el fichero
     * exista y resida dentro del directorio de entrada configurado (prevención de <em>path traversal</em>).
     *
     * <p>Calcula la huella SHA-256 antes de lanzar para avisar si el contenido ya fue procesado, y la
     * asocia a la ejecución al terminar. El modo {@code PARALLEL} usa {@code nominarix.batch.concurrency} hilos.</p>
     */
    @PostMapping("/jobs/payroll")
    public ResponseEntity<Map<String, Object>> launchPayrollJob(@Valid @RequestBody LaunchJobRequest request) throws Exception {
        Path resolvedInput = resolveSafeInputPath(request.inputFile());
        if (!Files.exists(resolvedInput) || !Files.isRegularFile(resolvedInput)) {
            throw new IllegalArgumentException("El fichero de entrada no existe: " + resolvedInput);
        }

        Path realInput = resolvedInput.toRealPath();
        requireInsideInputDirectory(Path.of(properties.inputDir()).toRealPath(), realInput);
        String mode = request.executionMode() != null ? request.executionMode() : "SEQUENTIAL";
        String sha = fileService.sha256(realInput);
        Long previousJob = fileService.previousJobFor(sha).orElse(null);

        JobParameters params = new JobParametersBuilder()
                .addString("inputFile", realInput.toString())
                .addString("inputFormat", request.inputFormat() != null ? request.inputFormat() : "")
                .addString("executionMode", mode)
                .addString("requestId", java.util.UUID.randomUUID().toString())
                .toJobParameters();

        long fileSize = Files.size(realInput);
        JobExecution execution = jobLauncher.run(payrollProcessingJob, params);
        fileService.recordLaunch(resolvedInput.getFileName().toString(), sha,
                fileSize, execution.getId());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("jobExecutionId", execution.getId());
        body.put("status", execution.getStatus().name());
        body.put("executionMode", mode);
        body.put("sha256", sha);
        body.put("alreadyProcessed", previousJob != null);
        body.put("previousJobExecutionId", previousJob);
        body.put("errorReportUrl", "/api/v1/jobs/" + execution.getId() + "/error-report");
        return ResponseEntity.accepted().body(body);
    }

    /**
     * Consulta el estado de una ejecución de job y el resumen de cada step (leídos, escritos, omitidos).
     */
    @GetMapping("/jobs/{executionId}")
    public ResponseEntity<Map<String, Object>> getJobStatus(@PathVariable Long executionId) {
        JobExecution execution = jobExplorer.getJobExecution(executionId);
        if (execution == null) {
            return ResponseEntity.notFound().build();
        }

        var stepSummary = execution.getStepExecutions().stream()
                .map(se -> Map.of(
                        "stepName", se.getStepName(),
                        "readCount", se.getReadCount(),
                        "writeCount", se.getWriteCount(),
                        "skipCount", se.getSkipCount(),
                        "status", se.getStatus().name()
                ))
                .toList();

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("jobExecutionId", execution.getId());
        body.put("status", execution.getStatus().name());
        body.put("executionMode", execution.getJobParameters().getString("executionMode", "SEQUENTIAL"));
        body.put("startTime", String.valueOf(execution.getStartTime()));
        body.put("endTime", String.valueOf(execution.getEndTime()));
        body.put("errorReportPath", execution.getExecutionContext().getString("errorReportPath", ""));
        body.put("metrics", queryService.jobMetrics(execution.getId()));
        body.put("steps", stepSummary);
        return ResponseEntity.ok(body);
    }

    /**
     * Descarga el informe PDF de errores generado al finalizar el job.
     */
    @GetMapping("/jobs/{executionId}/error-report")
    public ResponseEntity<Resource> downloadErrorReport(@PathVariable Long executionId) {
        JobExecution execution = jobExplorer.getJobExecution(executionId);
        if (execution == null) {
            return ResponseEntity.notFound().build();
        }
        Path reportPath = resolveReportPath(execution);
        if (reportPath == null) {
            return ResponseEntity.notFound().build();
        }

        Resource resource = new FileSystemResource(reportPath);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"error-report-job-" + executionId + ".pdf\"")
                .body(resource);
    }

    /**
     * Localiza el PDF del informe. La ruta guardada en el contexto puede apuntar a otra máquina
     * (p. ej. una ejecución lanzada desde Windows y consultada desde el contenedor), así que si no
     * existe se busca el mismo nombre dentro del {@code report-dir} configurado.
     */
    private Path resolveReportPath(JobExecution execution) {
        String stored = execution.getExecutionContext().getString("errorReportPath", null);
        if (stored != null && Files.exists(Path.of(stored))) {
            return Path.of(stored);
        }
        Path fallback = Path.of(properties.reportDir()).toAbsolutePath().normalize()
                .resolve("error-report-job-" + execution.getId() + ".pdf");
        return Files.exists(fallback) ? fallback : null;
    }

    /**
     * Genera un dataset sintético (por defecto 100.000 registros con un 3% de errores) en {@code input-dir}.
     */
    @PostMapping("/datasets/generate")
    public ResponseEntity<Map<String, Object>> generateDataset(
            @RequestParam(defaultValue = "CSV") String format,
            @RequestParam(defaultValue = "100000") @Min(1) @Max(1_000_000) int count,
            @RequestParam(defaultValue = "0.03") @DecimalMin("0.0") @DecimalMax("1.0") double invalidRate,
            @RequestParam(defaultValue = "2026-12") String period,
            @RequestParam(required = false) String fileName
    ) throws IOException {
        Path generated = datasetGenerator.generate(fileName, format, count, invalidRate, period);
        return ResponseEntity.ok(Map.of(
                "filePath", generated.toAbsolutePath().toString(),
                "format", format.toUpperCase(),
                "records", count,
                "invalidRate", invalidRate
        ));
    }

    private Path resolveSafeInputPath(String requestedFile) {
        Path baseDir = Path.of(properties.inputDir()).toAbsolutePath().normalize();
        Path candidate = Path.of(requestedFile);
        Path resolved = candidate.isAbsolute()
                ? candidate.normalize()
                : baseDir.resolve(candidate).normalize();

        requireInsideInputDirectory(baseDir, resolved);
        return resolved;
    }

    private static void requireInsideInputDirectory(Path baseDir, Path resolved) {
        if (!resolved.startsWith(baseDir)) {
            throw new IllegalArgumentException(
                    "Acceso denegado: el fichero debe residir dentro de " + baseDir);
        }
    }
}
