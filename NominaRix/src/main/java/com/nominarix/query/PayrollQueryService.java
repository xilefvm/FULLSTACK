package com.nominarix.query;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.Writer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Servicio de lectura para el historial de ejecuciones, diagnóstico de errores y auditoría de nóminas.
 *
 * <p><b>Fuente de verdad:</b> combina las tablas de metadatos de Spring Batch ({@code BATCH_JOB_EXECUTION},
 * {@code BATCH_JOB_EXECUTION_PARAMS}, {@code BATCH_STEP_EXECUTION}) con las tablas de negocio
 * ({@code payroll_job_metrics}, {@code payroll_processing_errors}, {@code payroll_records}). Así el historial
 * sobrevive a reinicios del navegador y de la aplicación, sin depender de {@code localStorage}.</p>
 *
 * <p>Las consultas son paginadas o acotadas. Los errores de un job están limitados por
 * {@code nominarix.batch.skip-limit}, por lo que el export CSV de errores no requiere streaming de cursor.</p>
 */
@Service
public class PayrollQueryService {

    /** Página de historial de ejecuciones con métricas de idempotencia y totales de steps de procesamiento. */
    private static final String LIST_JOBS_SQL = """
            SELECT e.JOB_EXECUTION_ID                       AS job_execution_id,
                   e.STATUS                                 AS status,
                   e.START_TIME                             AS start_time,
                   e.END_TIME                               AS end_time,
                   p.PARAMETER_VALUE                        AS input_file,
                   COALESCE(m.execution_mode, 'SEQUENTIAL') AS execution_mode,
                   COALESCE(s.read_count, 0)                AS read_count,
                   COALESCE(s.write_count, 0)               AS write_count,
                   COALESCE(m.skipped_count, 0)             AS skipped_count,
                   COALESCE(m.inserted_count, 0)            AS inserted_count,
                   COALESCE(m.duplicate_count, 0)           AS duplicate_count
            FROM BATCH_JOB_EXECUTION e
            LEFT JOIN BATCH_JOB_EXECUTION_PARAMS p
                   ON p.JOB_EXECUTION_ID = e.JOB_EXECUTION_ID AND p.PARAMETER_NAME = 'inputFile'
            LEFT JOIN payroll_job_metrics m
                   ON m.job_execution_id = e.JOB_EXECUTION_ID
            LEFT JOIN (
                    SELECT JOB_EXECUTION_ID,
                           SUM(READ_COUNT)  AS read_count,
                           SUM(WRITE_COUNT) AS write_count
                    FROM BATCH_STEP_EXECUTION
                    WHERE STEP_NAME LIKE 'processPayrollStep%'
                    GROUP BY JOB_EXECUTION_ID
            ) s ON s.JOB_EXECUTION_ID = e.JOB_EXECUTION_ID
            ORDER BY e.JOB_EXECUTION_ID DESC
            LIMIT ? OFFSET ?
            """;

    private static final String COUNT_JOBS_SQL = "SELECT COUNT(*) FROM BATCH_JOB_EXECUTION";

    private static final String ERROR_GROUPS_SQL = """
            SELECT error_code, COUNT(*) AS cnt
            FROM payroll_processing_errors
            WHERE job_execution_id = ?
            GROUP BY error_code
            ORDER BY cnt DESC, error_code
            """;

    private static final String ERROR_SAMPLES_SQL = """
            SELECT line_number, employee_id, error_message
            FROM payroll_processing_errors
            WHERE job_execution_id = ? AND error_code = ?
            ORDER BY id
            LIMIT ?
            """;

    private static final String ERROR_EXPORT_SQL = """
            SELECT line_number, phase, error_code, employee_id, error_message, raw_payload
            FROM payroll_processing_errors
            WHERE job_execution_id = ?
            ORDER BY id
            """;

    private static final String LIST_PAYROLLS_SQL = """
            SELECT id, job_execution_id, employee_id, tax_id, full_name, payroll_period, contract_type,
                   gross_salary, irpf_rate, irpf_amount, ss_employee_amount, ss_employer_amount,
                   net_salary, currency, processed_at
            FROM payroll_records
            WHERE (CAST(? AS VARCHAR) IS NULL OR payroll_period = CAST(? AS VARCHAR))
              AND (CAST(? AS VARCHAR) IS NULL OR employee_id = CAST(? AS VARCHAR))
            ORDER BY id DESC
            LIMIT ? OFFSET ?
            """;

    private static final String COUNT_PAYROLLS_SQL = """
            SELECT COUNT(*) FROM payroll_records
            WHERE (CAST(? AS VARCHAR) IS NULL OR payroll_period = CAST(? AS VARCHAR))
              AND (CAST(? AS VARCHAR) IS NULL OR employee_id = CAST(? AS VARCHAR))
            """;

    private final JdbcTemplate jdbcTemplate;

    public PayrollQueryService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Devuelve una página del historial de ejecuciones, de la más reciente a la más antigua.
     *
     * @param page número de página base 0
     * @param size tamaño de página (acotado por el controlador)
     * @return página con los elementos y el total de ejecuciones
     */
    public Page<Map<String, Object>> listJobs(int page, int size) {
        long total = count(COUNT_JOBS_SQL);
        List<Map<String, Object>> items = jdbcTemplate.queryForList(LIST_JOBS_SQL, size, (long) page * size);
        return new Page<>(items, total, page, size);
    }

    /**
     * Agrupa los errores de un job por código de motivo, con conteo y hasta {@code samplePerCode} ejemplos.
     *
     * @param jobExecutionId     identificador de la ejecución
     * @param samplePerCode      número máximo de registros de muestra por código
     * @return resumen con total de errores y grupos ordenados por frecuencia
     */
    public Map<String, Object> errorSummary(long jobExecutionId, int samplePerCode) {
        List<Map<String, Object>> groups = new ArrayList<>();
        long total = 0;

        for (Map<String, Object> row : jdbcTemplate.queryForList(ERROR_GROUPS_SQL, jobExecutionId)) {
            String code = (String) row.get("error_code");
            long count = ((Number) row.get("cnt")).longValue();
            total += count;

            List<Map<String, Object>> samples = jdbcTemplate.queryForList(
                    ERROR_SAMPLES_SQL, jobExecutionId, code, samplePerCode);

            Map<String, Object> group = new LinkedHashMap<>();
            group.put("errorCode", code);
            group.put("count", count);
            group.put("samples", samples);
            groups.add(group);
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("jobExecutionId", jobExecutionId);
        summary.put("totalErrors", total);
        summary.put("groups", groups);
        return summary;
    }

    /**
     * Escribe los errores de un job como CSV para su corrección y reproceso.
     *
     * <p>Columnas: {@code line_number,phase,error_code,employee_id,error_message,raw_payload}.
     * Los campos se escapan según RFC 4180 (comillas dobles duplicadas y campo entre comillas
     * si contiene coma, comilla o salto de línea).</p>
     *
     * @param jobExecutionId identificador de la ejecución
     * @param out            destino de escritura (no se cierra aquí)
     * @return número de filas exportadas
     * @throws IOException si falla la escritura
     */
    public long writeErrorsCsv(long jobExecutionId, Writer out) throws IOException {
        out.write("line_number,phase,error_code,employee_id,error_message,raw_payload\r\n");
        long[] written = {0};
        jdbcTemplate.query(ERROR_EXPORT_SQL, rs -> {
            try {
                out.write(csvLine(
                        rs.getObject("line_number"),
                        rs.getString("phase"),
                        rs.getString("error_code"),
                        rs.getString("employee_id"),
                        rs.getString("error_message"),
                        rs.getString("raw_payload")));
                written[0]++;
            } catch (IOException e) {
                throw new IllegalStateException("Error escribiendo CSV de errores", e);
            }
        }, jobExecutionId);
        out.flush();
        return written[0];
    }

    /**
     * Devuelve una página de nóminas persistidas, con filtros opcionales.
     *
     * <p>Por seguridad el IBAN nunca se expone y el identificador fiscal se enmascara
     * (solo los 4 últimos caracteres visibles).</p>
     *
     * @param period     periodo {@code YYYY-MM} o {@code null}
     * @param employeeId identificador de empleado o {@code null}
     * @param page       página base 0
     * @param size       tamaño de página
     */
    public Page<Map<String, Object>> listPayrolls(String period, String employeeId, int page, int size) {
        long total = jdbcTemplate.queryForObject(COUNT_PAYROLLS_SQL, Long.class,
                period, period, employeeId, employeeId);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(LIST_PAYROLLS_SQL,
                period, period, employeeId, employeeId, size, (long) page * size);
        for (Map<String, Object> row : rows) {
            row.put("tax_id", maskTaxId((String) row.get("tax_id")));
        }
        return new Page<>(rows, total, page, size);
    }

    /**
     * Métricas de negocio de una ejecución: insertados nuevos, duplicados ignorados por idempotencia
     * y registros omitidos por error.
     *
     * @param jobExecutionId identificador de la ejecución
     * @return mapa con {@code insertedCount}, {@code duplicateCount}, {@code skippedCount} y {@code executionMode}
     */
    public Map<String, Object> jobMetrics(long jobExecutionId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT execution_mode, inserted_count, duplicate_count, skipped_count
                FROM payroll_job_metrics WHERE job_execution_id = ?
                """, jobExecutionId);
        Map<String, Object> metrics = new LinkedHashMap<>();
        if (rows.isEmpty()) {
            metrics.put("executionMode", "SEQUENTIAL");
            metrics.put("insertedCount", 0L);
            metrics.put("duplicateCount", 0L);
            metrics.put("skippedCount", 0L);
            return metrics;
        }
        Map<String, Object> row = rows.get(0);
        metrics.put("executionMode", row.get("execution_mode"));
        metrics.put("insertedCount", ((Number) row.get("inserted_count")).longValue());
        metrics.put("duplicateCount", ((Number) row.get("duplicate_count")).longValue());
        metrics.put("skippedCount", ((Number) row.get("skipped_count")).longValue());
        return metrics;
    }

    private long count(String sql) {
        Long value = jdbcTemplate.queryForObject(sql, Long.class);
        return value != null ? value : 0L;
    }

    /** Enmascara un identificador fiscal dejando visibles solo los 4 últimos caracteres. */
    static String maskTaxId(String taxId) {
        if (taxId == null || taxId.length() <= 4) {
            return "****";
        }
        return "*".repeat(taxId.length() - 4) + taxId.substring(taxId.length() - 4);
    }

    private static String csvLine(Object... values) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < values.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(escape(values[i] == null ? "" : String.valueOf(values[i])));
        }
        return sb.append("\r\n").toString();
    }

    private static String escape(String value) {
        if (value.indexOf(',') >= 0 || value.indexOf('"') >= 0 || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
            return '"' + value.replace("\"", "\"\"") + '"';
        }
        return value;
    }

    /**
     * Página genérica de resultados.
     *
     * @param items lista de elementos de la página
     * @param total número total de elementos sin paginar
     * @param page  página base 0
     * @param size  tamaño de página
     */
    public record Page<T>(List<T> items, long total, int page, int size) {
    }
}
