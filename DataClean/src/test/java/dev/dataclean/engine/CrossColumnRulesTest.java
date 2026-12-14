package dev.dataclean.engine;

import static org.assertj.core.api.Assertions.assertThat;

import dev.dataclean.engine.DatasetValidator.Issue;
import dev.dataclean.schema.SchemaDefinition;
import dev.dataclean.schema.SchemaDefinition.Column;
import dev.dataclean.schema.SchemaDefinition.CrossRule;
import dev.dataclean.schema.SchemaDefinition.Type;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class CrossColumnRulesTest {
    private final DatasetValidator validator = new DatasetValidator();

    private static SchemaDefinition schema() {
        return new SchemaDefinition(',', List.of(
                new Column("start", Type.DATE, true, null, null, null),
                new Column("end", Type.DATE, false, null, null, null),
                new Column("a", Type.DECIMAL, true, null, null, null),
                new Column("b", Type.DECIMAL, true, null, null, null),
                new Column("total", Type.DECIMAL, true, null, null, null)),
                false,
                List.of(new CrossRule("ORDER", "start", "end", null, null),
                        new CrossRule("SUM", null, null, "total", List.of("a", "b"))));
    }

    @Test
    void reportsOrderAndSumViolationsAndSkipsRowsWhereACellAlreadyFailed() {
        String csv = """
                start,end,a,b,total
                2026-01-01,2026-02-01,1.5,2.5,4.00
                2026-03-01,2026-02-01,1,1,2
                2026-01-01,2026-02-01,1,1,3
                2026-13-01,2026-02-01,1,1,2
                2026-01-01,,1,1,2
                """;
        var issues = new ArrayList<Issue>();
        var summary = validator.validate(csv.getBytes(StandardCharsets.UTF_8), DatasetFormat.CSV, null, schema(), issues::add);

        assertThat(summary.invalidRows()).isEqualTo(3);
        assertThat(issues).containsExactly(
                new Issue(2, 0, "end", "ORDER_VIOLATED"),
                new Issue(3, 0, "total", "SUM_MISMATCH"),
                new Issue(4, 0, "start", "TYPE"));
    }

    @Test
    void appliesTheSameRulesToJsonl() {
        String jsonl = "{\"start\":\"2026-03-01\",\"end\":\"2026-02-01\",\"a\":\"1\",\"b\":\"1\",\"total\":\"2\"}\n";
        var issues = new ArrayList<Issue>();
        validator.validate(jsonl.getBytes(StandardCharsets.UTF_8), DatasetFormat.JSONL, null, schema(), issues::add);
        assertThat(issues).containsExactly(new Issue(1, 0, "end", "ORDER_VIOLATED"));
    }
}
