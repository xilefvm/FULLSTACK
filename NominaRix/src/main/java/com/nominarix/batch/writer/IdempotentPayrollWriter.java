package com.nominarix.batch.writer;

import com.nominarix.domain.model.ProcessedPayroll;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.infrastructure.item.Chunk;
import org.springframework.batch.infrastructure.item.ItemWriter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.Array;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;

/**
 * Escritor batch idempotente con conteo <b>exacto</b> de insertados frente a duplicados.
 *
 * <p><b>Por qué un único {@code INSERT ... SELECT unnest(...)} y no {@code batchUpdate}:</b>
 * con {@code reWriteBatchedInserts=true} el driver PostgreSQL devuelve {@code SUCCESS_NO_INFO}
 * para cada fila del lote, así que no es posible saber cuántas filas se insertaron realmente.
 * Al enviar el chunk como arrays SQL, PostgreSQL ejecuta una sola sentencia cuyo
 * {@code executeUpdate()} es exactamente el número de filas insertadas; los duplicados
 * (ya existentes en BD o repetidos dentro del mismo chunk) son {@code tamaño - insertados}.</p>
 *
 * <p>Los contadores se acumulan en {@code payroll_job_metrics} dentro de la misma transacción
 * del chunk, de modo que un rollback no deja métricas inconsistentes. Además se publican
 * contadores Micrometer para Prometheus/Grafana.</p>
 */
@Component
@StepScope
public class IdempotentPayrollWriter implements ItemWriter<ProcessedPayroll> {

    /**
     * Inserción set-based. Cada parámetro es un array paralelo a las columnas de {@code payroll_records}.
     * {@code ON CONFLICT DO NOTHING} evita duplicados tanto contra BD como dentro del propio chunk.
     */
    static final String INSERT_SET_SQL = """
            INSERT INTO payroll_records (
                idempotency_key, job_execution_id, employee_id, tax_id, full_name,
                payroll_period, contract_type, iban, base_salary, overtime_pay, bonuses,
                gross_salary, irpf_rate, irpf_amount, ss_employee_amount, ss_employer_amount,
                net_salary, currency, processed_at
            )
            SELECT * FROM unnest(
                ?::varchar[], ?::bigint[], ?::varchar[], ?::varchar[], ?::varchar[],
                ?::varchar[], ?::varchar[], ?::varchar[], ?::numeric[], ?::numeric[], ?::numeric[],
                ?::numeric[], ?::numeric[], ?::numeric[], ?::numeric[], ?::numeric[],
                ?::numeric[], ?::varchar[], ?::timestamptz[]
            )
            ON CONFLICT (idempotency_key) DO NOTHING
            """;

    private static final String UPSERT_METRICS_SQL = """
            INSERT INTO payroll_job_metrics (job_execution_id, execution_mode, inserted_count, duplicate_count, updated_at)
            VALUES (?, ?, ?, ?, NOW())
            ON CONFLICT (job_execution_id) DO UPDATE SET
                execution_mode  = EXCLUDED.execution_mode,
                inserted_count  = payroll_job_metrics.inserted_count + EXCLUDED.inserted_count,
                duplicate_count = payroll_job_metrics.duplicate_count + EXCLUDED.duplicate_count,
                updated_at      = NOW()
            """;

    private final JdbcTemplate jdbcTemplate;
    private final MeterRegistry meterRegistry;
    private final Long jobExecutionId;
    private final String executionMode;

    /**
     * @param jdbcTemplate    Plantilla JDBC participante de la transacción del chunk.
     * @param meterRegistry   Registro Micrometer para exponer contadores a Prometheus.
     * @param jobExecutionId  ID de la ejecución de job propietaria del step.
     * @param executionMode   Modo de ejecución ({@code SEQUENTIAL} o {@code PARALLEL}) desde los job parameters.
     */
    public IdempotentPayrollWriter(
            JdbcTemplate jdbcTemplate,
            MeterRegistry meterRegistry,
            @Value("#{stepExecution.jobExecutionId}") Long jobExecutionId,
            @Value("#{jobParameters['executionMode'] ?: 'SEQUENTIAL'}") String executionMode
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.meterRegistry = meterRegistry;
        this.jobExecutionId = jobExecutionId;
        this.executionMode = executionMode;
    }

    /**
     * Persiste un chunk de nóminas y actualiza los contadores de inserción y duplicado.
     *
     * @param chunk Elementos ya validados y calculados por el processor.
     */
    @Override
    public void write(Chunk<? extends ProcessedPayroll> chunk) {
        List<? extends ProcessedPayroll> items = chunk.getItems();
        if (items.isEmpty()) {
            return;
        }

        long inserted = jdbcTemplate.execute((java.sql.Connection connection) -> insertChunk(connection, items));
        long duplicates = items.size() - inserted;

        if (inserted > 0) {
            meterRegistry.counter("nominarix.records.inserted", "mode", executionMode).increment(inserted);
        }
        if (duplicates > 0) {
            meterRegistry.counter("nominarix.records.duplicates", "mode", executionMode).increment(duplicates);
        }

        jdbcTemplate.update(UPSERT_METRICS_SQL, jobExecutionId, executionMode, inserted, duplicates);
    }

    /**
     * Ejecuta la inserción set-based sobre la conexión de la transacción actual.
     *
     * @return número exacto de filas realmente insertadas (no ignoradas por {@code ON CONFLICT}).
     */
    private long insertChunk(Connection connection, List<? extends ProcessedPayroll> items) throws SQLException {
        int n = items.size();
        String[] keys = new String[n];
        long[] jobIds = new long[n];
        String[] employeeIds = new String[n];
        String[] taxIds = new String[n];
        String[] fullNames = new String[n];
        String[] periods = new String[n];
        String[] contracts = new String[n];
        String[] ibans = new String[n];
        BigDecimal[] baseSalaries = new BigDecimal[n];
        BigDecimal[] overtimes = new BigDecimal[n];
        BigDecimal[] bonuses = new BigDecimal[n];
        BigDecimal[] grosses = new BigDecimal[n];
        BigDecimal[] irpfRates = new BigDecimal[n];
        BigDecimal[] irpfAmounts = new BigDecimal[n];
        BigDecimal[] ssEmployees = new BigDecimal[n];
        BigDecimal[] ssEmployers = new BigDecimal[n];
        BigDecimal[] nets = new BigDecimal[n];
        String[] currencies = new String[n];
        Timestamp[] processed = new Timestamp[n];

        for (int i = 0; i < n; i++) {
            ProcessedPayroll p = items.get(i);
            keys[i] = p.idempotencyKey();
            jobIds[i] = p.jobExecutionId();
            employeeIds[i] = p.employeeId();
            taxIds[i] = p.taxId();
            fullNames[i] = p.fullName();
            periods[i] = p.payrollPeriod();
            contracts[i] = p.contractType().name();
            ibans[i] = p.iban();
            baseSalaries[i] = p.baseSalary();
            overtimes[i] = p.overtimePay();
            bonuses[i] = p.bonuses();
            grosses[i] = p.grossSalary();
            irpfRates[i] = p.irpfRate();
            irpfAmounts[i] = p.irpfAmount();
            ssEmployees[i] = p.ssEmployeeAmount();
            ssEmployers[i] = p.ssEmployerAmount();
            nets[i] = p.netSalary();
            currencies[i] = p.currency();
            processed[i] = Timestamp.from(p.processedAt().toInstant());
        }

        try (PreparedStatement ps = connection.prepareStatement(INSERT_SET_SQL)) {
            ps.setArray(1, arr(connection, "varchar", keys));
            ps.setArray(2, arrLong(connection, jobIds));
            ps.setArray(3, arr(connection, "varchar", employeeIds));
            ps.setArray(4, arr(connection, "varchar", taxIds));
            ps.setArray(5, arr(connection, "varchar", fullNames));
            ps.setArray(6, arr(connection, "varchar", periods));
            ps.setArray(7, arr(connection, "varchar", contracts));
            ps.setArray(8, arr(connection, "varchar", ibans));
            ps.setArray(9, arr(connection, "numeric", baseSalaries));
            ps.setArray(10, arr(connection, "numeric", overtimes));
            ps.setArray(11, arr(connection, "numeric", bonuses));
            ps.setArray(12, arr(connection, "numeric", grosses));
            ps.setArray(13, arr(connection, "numeric", irpfRates));
            ps.setArray(14, arr(connection, "numeric", irpfAmounts));
            ps.setArray(15, arr(connection, "numeric", ssEmployees));
            ps.setArray(16, arr(connection, "numeric", ssEmployers));
            ps.setArray(17, arr(connection, "numeric", nets));
            ps.setArray(18, arr(connection, "varchar", currencies));
            ps.setArray(19, arr(connection, "timestamptz", processed));
            return ps.executeUpdate();
        }
    }

    private static Array arr(Connection c, String type, Object[] values) throws SQLException {
        return c.createArrayOf(type, values);
    }

    private static Array arrLong(Connection c, long[] values) throws SQLException {
        Long[] boxed = new Long[values.length];
        for (int i = 0; i < values.length; i++) {
            boxed[i] = values[i];
        }
        return c.createArrayOf("bigint", boxed);
    }
}
