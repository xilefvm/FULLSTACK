package dev.dataclean.run;

import dev.dataclean.engine.DatasetFormat;
import dev.dataclean.engine.DatasetValidator.Issue;
import dev.dataclean.engine.DatasetValidator.Summary;
import dev.dataclean.engine.DatasetValidator.Suggestion;
import dev.dataclean.engine.DatasetValidator.ValidatedRecord;
import tools.jackson.databind.ObjectMapper;

import java.sql.ResultSet;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.util.HexFormat;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class RunStore {
    private static final String SELECT_RUN = """
            SELECT id, schema_name, schema_version, state, submitted_at, finished_at,
                   total_rows, invalid_rows, error, input_format, sheet_name, records_expires_at, attempt_started_at,
                   parent_run_id, ignored_columns::text
            FROM validation_run
            """;

    public enum State { QUEUED, RUNNING, COMPLETED, FAILED }

    public record Run(UUID id, String schemaName, int schemaVersion, State state,
                      OffsetDateTime submittedAt, OffsetDateTime finishedAt,
                      Long totalRows, Long invalidRows, String error, DatasetFormat format, String sheet,
                      OffsetDateTime recordsExpiresAt, OffsetDateTime attemptStartedAt, UUID parentRunId,
                      List<String> ignoredColumns) {}
    public record Input(String schemaName, int schemaVersion, byte[] payload, DatasetFormat format, String sheet,
                        boolean retainRecords) {}

    private final JdbcClient jdbc;
    private final JdbcTemplate template;
    private final ObjectMapper json;

    public RunStore(JdbcClient jdbc, JdbcTemplate template, ObjectMapper json) {
        this.jdbc = jdbc;
        this.template = template;
        this.json = json;
    }

    public UUID submit(String name, int version, byte[] payload, DatasetFormat format, String sheet, boolean retainRecords) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                INSERT INTO validation_run(id, schema_name, schema_version, payload, state, input_format, sheet_name,
                    retain_records, file_sha256)
                VALUES (?, ?, ?, ?, 'QUEUED', ?, ?, ?, ?)
                """).params(id, name, version, payload, format.name(), sheet, retainRecords, sha256(payload)).update();
        return id;
    }

    public static String sha256(byte[] payload) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(payload));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    /**
     * The newest run for identical bytes, with the same schema version, format, sheet and retention option,
     * that has not failed. A failed run is never reused, so the same file can be sent again after a fix.
     */
    public Optional<UUID> reusable(String name, int version, String digest, DatasetFormat format, String sheet,
                                   boolean retainRecords) {
        return jdbc.sql("""
                SELECT id FROM validation_run
                WHERE file_sha256 = ? AND schema_name = ? AND schema_version = ? AND input_format = ?
                  AND COALESCE(sheet_name, '') = COALESCE(CAST(? AS text), '')
                  AND retain_records = ? AND state <> 'FAILED'
                ORDER BY submitted_at DESC, id DESC LIMIT 1
                """).params(digest, name, version, format.name(), sheet, retainRecords)
                .query(UUID.class).optional();
    }

    public Optional<Run> find(UUID id) {
        return jdbc.sql(SELECT_RUN + "WHERE id = ?").param(id).query(RunStore::mapRun).optional();
    }

    public Optional<UUID> correction(UUID parentId, String hash) {
        return jdbc.sql("SELECT id FROM validation_run WHERE parent_run_id = ? AND correction_hash = ?")
                .params(parentId, hash).query(UUID.class).optional();
    }

    public UUID submitCorrection(Run parent, String hash, byte[] payload) {
        UUID id = UUID.randomUUID();
        return jdbc.sql("""
                INSERT INTO validation_run(id, schema_name, schema_version, payload, state,
                    input_format, retain_records, parent_run_id, correction_hash)
                VALUES (?, ?, ?, ?, 'QUEUED', 'JSONL', true, ?, ?)
                ON CONFLICT (parent_run_id, correction_hash) DO NOTHING RETURNING id
                """).params(id, parent.schemaName(), parent.schemaVersion(), payload, parent.id(), hash)
                .query(UUID.class).optional().orElseGet(() -> correction(parent.id(), hash).orElseThrow());
    }

    public List<Run> recent(State state, int limit) {
        String order = " ORDER BY submitted_at DESC, id DESC LIMIT ?";
        var statement = state == null ? jdbc.sql(SELECT_RUN + order).param(limit)
                : jdbc.sql(SELECT_RUN + "WHERE state = ?" + order).params(state.name(), limit);
        return statement.query(RunStore::mapRun).list();
    }

    private static final ObjectMapper COLUMN_LIST = new ObjectMapper();

    private static Run mapRun(ResultSet rs, int rowNum) throws SQLException {
        String ignored = rs.getString("ignored_columns");
        List<String> ignoredColumns = ignored == null ? List.of()
                : List.of(COLUMN_LIST.readValue(ignored, String[].class));
        return new Run(rs.getObject("id", UUID.class),
                rs.getString("schema_name"), rs.getInt("schema_version"), State.valueOf(rs.getString("state")),
                rs.getObject("submitted_at", OffsetDateTime.class),
                rs.getObject("finished_at", OffsetDateTime.class),
                rs.getObject("total_rows", Long.class), rs.getObject("invalid_rows", Long.class),
                rs.getString("error"), DatasetFormat.valueOf(rs.getString("input_format")),
                rs.getString("sheet_name"), rs.getObject("records_expires_at", OffsetDateTime.class),
                rs.getObject("attempt_started_at", OffsetDateTime.class), rs.getObject("parent_run_id", UUID.class),
                ignoredColumns);
    }

    public List<Issue> preview(UUID id, int limit) {
        return jdbc.sql("""
                SELECT row_number, issue_index, column_name, code, suggestion::text
                FROM row_issue WHERE run_id = ? ORDER BY row_number, issue_index LIMIT ?
                """).params(id, limit).query((rs, n) ->
                new Issue(rs.getLong(1), rs.getInt(2), rs.getString(3), rs.getString(4),
                        rs.getString(5) == null ? null : json.readValue(rs.getString(5), Suggestion.class))).list();
    }

    public List<UUID> pending() {
        return jdbc.sql("""
                SELECT id FROM validation_run WHERE state IN ('QUEUED', 'RUNNING')
                  AND (launch_retry_at IS NULL OR launch_retry_at <= clock_timestamp())
                ORDER BY submitted_at, id LIMIT 64
                """).query(UUID.class).list();
    }

    public boolean markRunning(UUID id) {
        return jdbc.sql("""
                UPDATE validation_run SET state = 'RUNNING', attempt_started_at = clock_timestamp()
                WHERE id = ? AND state IN ('QUEUED', 'RUNNING')
                """).param(id).update() == 1;
    }

    public long countByState(State state) {
        return jdbc.sql("SELECT count(*) FROM validation_run WHERE state = ?")
                .param(state.name()).query(Long.class).single();
    }

    public double oldestQueuedSeconds() {
        return jdbc.sql("""
                SELECT COALESCE(EXTRACT(EPOCH FROM clock_timestamp() - min(submitted_at)), 0)::double precision
                FROM validation_run WHERE state = 'QUEUED'
                """).query(Double.class).single();
    }

    public double oldestRunningSeconds() {
        return jdbc.sql("""
                SELECT COALESCE(EXTRACT(EPOCH FROM clock_timestamp() - min(COALESCE(attempt_started_at, submitted_at))), 0)::double precision
                FROM validation_run WHERE state = 'RUNNING'
                """).query(Double.class).single();
    }

    public Optional<Input> lockInput(UUID id) {
        return jdbc.sql("""
                SELECT schema_name, schema_version, payload, input_format, sheet_name, retain_records
                FROM validation_run WHERE id = ? AND state = 'RUNNING' FOR UPDATE
                """).param(id).query((rs, n) -> new Input(rs.getString(1), rs.getInt(2), rs.getBytes(3),
                DatasetFormat.valueOf(rs.getString(4)), rs.getString(5), rs.getBoolean(6))).optional();
    }

    public void insertIssues(UUID id, List<Issue> issues) {
        template.batchUpdate("""
                INSERT INTO row_issue(run_id, row_number, issue_index, column_name, code, suggestion)
                VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb))
                """, issues, 500, (statement, issue) -> {
            statement.setObject(1, id);
            statement.setLong(2, issue.row());
            statement.setInt(3, issue.index());
            statement.setString(4, issue.column());
            statement.setString(5, issue.code());
            statement.setString(6, issue.suggestion() == null ? null : json.writeValueAsString(issue.suggestion()));
        });
    }

    public void complete(UUID id, Summary summary) {
        jdbc.sql("""
                UPDATE validation_run SET state = 'COMPLETED', finished_at = clock_timestamp(),
                    total_rows = ?, invalid_rows = ?, ignored_columns = CAST(? AS jsonb), payload = ''::bytea,
                    records_expires_at = CASE WHEN retain_records THEN clock_timestamp() + interval '7 days' END
                WHERE id = ?
                """).params(summary.totalRows(), summary.invalidRows(),
                        json.writeValueAsString(summary.ignoredColumns()), id).update();
    }

    public void insertRecords(UUID id, List<ValidatedRecord> records) {
        template.batchUpdate("""
                INSERT INTO validated_record(run_id, row_number, valid, data) VALUES (?, ?, ?, ?)
                """, records, 500, (statement, record) -> {
            statement.setObject(1, id);
            statement.setLong(2, record.row());
            statement.setBoolean(3, record.valid());
            statement.setString(4, json.writeValueAsString(record.data()));
        });
    }

    public void purgeExpiredRecords() {
        jdbc.sql("""
                DELETE FROM validated_record record USING validation_run run
                WHERE record.run_id = run.id AND run.records_expires_at <= now()
                """).update();
    }

    public record RetainedRow(long number, boolean valid, String data) {}

    @Transactional(readOnly = true)
    public void streamAllRecords(UUID id, Consumer<RetainedRow> sink) {
        template.query(connection -> {
            var statement = connection.prepareStatement("""
                    SELECT row_number, valid, data FROM validated_record
                    WHERE run_id = ? ORDER BY row_number
                    """);
            statement.setObject(1, id);
            statement.setFetchSize(500);
            return statement;
        }, rs -> {
            sink.accept(new RetainedRow(rs.getLong(1), rs.getBoolean(2), rs.getString(3)));
        });
    }

    @Transactional(readOnly = true)
    public void streamRecords(UUID id, boolean valid, Consumer<String> sink) {
        template.query(connection -> {
            var statement = connection.prepareStatement("""
                    SELECT row_number, data FROM validated_record
                    WHERE run_id = ? AND valid = ? ORDER BY row_number
                    """);
            statement.setObject(1, id);
            statement.setBoolean(2, valid);
            statement.setFetchSize(500);
            return statement;
        }, rs -> {
            String data = rs.getString(2);
            sink.accept(valid ? data : "{\"row\":" + rs.getLong(1) + ",\"data\":" + data + "}");
        });
    }

    /**
     * Records a launch that could not start the job. The run goes back to QUEUED for another attempt
     * until it has failed {@code maxAttempts} times, then it becomes FAILED. Each retry waits
     * {@code delaySeconds} times the number of failures so far.
     */
    public void launchFailed(UUID id, int maxAttempts, long delaySeconds, String message) {
        jdbc.sql("""
                UPDATE validation_run SET launch_failures = launch_failures + 1,
                    state = CASE WHEN launch_failures + 1 >= ? THEN 'FAILED' ELSE 'QUEUED' END,
                    launch_retry_at = CASE WHEN launch_failures + 1 >= ? THEN NULL
                        ELSE clock_timestamp() + make_interval(secs => CAST(? AS double precision) * (launch_failures + 1)) END,
                    finished_at = CASE WHEN launch_failures + 1 >= ? THEN now() END,
                    error = CASE WHEN launch_failures + 1 >= ? THEN ? END,
                    payload = CASE WHEN launch_failures + 1 >= ? THEN ''::bytea ELSE payload END
                WHERE id = ? AND state = 'RUNNING'
                """).params(maxAttempts, maxAttempts, delaySeconds, maxAttempts, maxAttempts, message, maxAttempts, id)
                .update();
    }

    public void fail(UUID id, String message) {
        jdbc.sql("""
                UPDATE validation_run SET state = 'FAILED', finished_at = now(),
                    error = ?, payload = ''::bytea WHERE id = ? AND state = 'RUNNING'
                """).params(message, id).update();
    }

    @Transactional(readOnly = true)
    public void streamIssues(UUID id, Consumer<Issue> sink) {
        template.query(connection -> {
            var statement = connection.prepareStatement("""
                    SELECT row_number, issue_index, column_name, code
                    FROM row_issue WHERE run_id = ? ORDER BY row_number, issue_index
                    """);
            statement.setObject(1, id);
            statement.setFetchSize(500);
            return statement;
        }, rs -> {
            sink.accept(new Issue(rs.getLong(1), rs.getInt(2), rs.getString(3), rs.getString(4)));
        });
    }
}
