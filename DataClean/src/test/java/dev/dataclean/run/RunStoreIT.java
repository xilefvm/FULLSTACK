package dev.dataclean.run;

import static org.assertj.core.api.Assertions.assertThat;

import dev.dataclean.engine.DatasetFormat;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.postgresql.PostgreSQLContainer;

// Without the worker, no dispatcher competes for the run, so the launch-failure SQL can be checked directly.
@SpringBootTest(properties = {"dataclean.worker.enabled=false", "dataclean.security.password=integration-test-password"})
class RunStoreIT {
    @TestConfiguration(proxyBeanMethods = false)
    static class TestDatabase {
        @Bean
        @ServiceConnection
        PostgreSQLContainer postgres() {
            return new PostgreSQLContainer("postgres:18.7");
        }
    }

    @Autowired
    RunStore runs;

    @Autowired
    JdbcClient jdbc;

    @Test
    void requeuesLaunchFailuresUntilTheLimitThenFailsTheRun() {
        jdbc.sql("""
                INSERT INTO schema_version(name, version, definition) VALUES ('launch', 1, CAST(? AS jsonb))
                """).param("{\"columns\":[{\"name\":\"id\",\"type\":\"STRING\"}]}").update();
        UUID id = runs.submit("launch", 1, "id\n1\n".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                DatasetFormat.CSV, null, false);

        for (int attempt = 1; attempt < 3; attempt++) {
            assertThat(runs.markRunning(id)).isTrue();
            runs.launchFailed(id, 3, 0, "Validation could not be launched");
            var run = runs.find(id).orElseThrow();
            assertThat(run.state()).isEqualTo(RunStore.State.QUEUED);
            assertThat(runs.pending()).contains(id);
        }

        assertThat(runs.markRunning(id)).isTrue();
        runs.launchFailed(id, 3, 0, "Validation could not be launched");
        var failed = runs.find(id).orElseThrow();
        assertThat(failed.state()).isEqualTo(RunStore.State.FAILED);
        assertThat(failed.error()).isEqualTo("Validation could not be launched");
        assertThat(failed.finishedAt()).isNotNull();
        assertThat(runs.pending()).doesNotContain(id);
    }

    @Test
    void holdsALaunchFailureUntilTheRetryDelayHasPassed() {
        jdbc.sql("""
                INSERT INTO schema_version(name, version, definition) VALUES ('delayed', 1, CAST(? AS jsonb))
                """).param("{\"columns\":[{\"name\":\"id\",\"type\":\"STRING\"}]}").update();
        UUID id = runs.submit("delayed", 1, "id\n1\n".getBytes(java.nio.charset.StandardCharsets.UTF_8),
                DatasetFormat.CSV, null, false);
        assertThat(runs.markRunning(id)).isTrue();

        runs.launchFailed(id, 3, 60, "Validation could not be launched");

        assertThat(runs.find(id).orElseThrow().state()).isEqualTo(RunStore.State.QUEUED);
        assertThat(runs.pending()).doesNotContain(id);
    }
}
