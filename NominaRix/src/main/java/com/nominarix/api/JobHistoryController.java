package com.nominarix.api;

import com.nominarix.query.PayrollQueryService;
import com.nominarix.query.PayrollQueryService.Page;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Historial persistido de ejecuciones y diagnóstico de errores.
 *
 * <p>Sustituye el historial volátil de {@code localStorage} por consultas reales sobre PostgreSQL.</p>
 */
@RestController
@RequestMapping("/api/v1/jobs")
@Validated
public class JobHistoryController {

    private final PayrollQueryService queryService;

    public JobHistoryController(PayrollQueryService queryService) {
        this.queryService = queryService;
    }

    /**
     * Historial paginado de ejecuciones, con métricas exactas de idempotencia por job.
     *
     * @param page página base 0
     * @param size tamaño de página, entre 1 y 100
     */
    @GetMapping
    public ResponseEntity<Page<Map<String, Object>>> listJobs(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(queryService.listJobs(page, size));
    }

    /**
     * Errores de un job agrupados por código de motivo, con conteo y muestra de registros.
     *
     * @param executionId identificador de la ejecución
     * @param samples     registros de muestra por código, entre 1 y 20
     */
    @GetMapping("/{executionId}/errors/summary")
    public ResponseEntity<Map<String, Object>> errorSummary(
            @PathVariable long executionId,
            @RequestParam(defaultValue = "3") @Min(1) @Max(20) int samples
    ) {
        return ResponseEntity.ok(queryService.errorSummary(executionId, samples));
    }

    /**
     * Descarga en CSV los registros fallidos de un job para corregirlos y reprocesarlos.
     *
     * @param executionId identificador de la ejecución
     */
    @GetMapping(value = "/{executionId}/errors/export-csv", produces = "text/csv")
    public ResponseEntity<StreamingResponseBody> exportErrorsCsv(@PathVariable long executionId) {
        StreamingResponseBody body = outputStream -> {
            try (var writer = new java.io.OutputStreamWriter(outputStream, StandardCharsets.UTF_8)) {
                queryService.writeErrorsCsv(executionId, writer);
            }
        };
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"errors-job-" + executionId + ".csv\"")
                .body(body);
    }
}
