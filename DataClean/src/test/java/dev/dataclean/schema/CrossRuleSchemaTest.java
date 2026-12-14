package dev.dataclean.schema;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.dataclean.RuleViolation;
import dev.dataclean.schema.SchemaDefinition.Column;
import dev.dataclean.schema.SchemaDefinition.CrossRule;
import dev.dataclean.schema.SchemaDefinition.Type;
import java.util.List;
import org.junit.jupiter.api.Test;

class CrossRuleSchemaTest {
    private static final List<Column> COLUMNS = List.of(
            new Column("start", Type.DATE, true, null, null, null),
            new Column("end", Type.DATE, false, null, null, null),
            new Column("name", Type.STRING, false, null, null, null),
            new Column("total", Type.INTEGER, false, null, null, null),
            new Column("part", Type.INTEGER, false, null, null, null));

    private static void rejects(List<CrossRule> rules, String message) {
        assertThatThrownBy(() -> new SchemaDefinition(',', COLUMNS, false, rules))
                .isInstanceOf(RuleViolation.class)
                .hasMessage(message);
    }

    @Test
    void storesValidRulesAsAnImmutableList() {
        var schema = new SchemaDefinition(',', COLUMNS, false, List.of(
                new CrossRule("ORDER", "start", "end", null, null),
                new CrossRule("SUM", null, null, "total", List.of("part"))));
        assertThatThrownBy(() -> schema.rules().add(null)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void rejectsRulesThatNameUnknownColumns() {
        rejects(List.of(new CrossRule("ORDER", "start", "missing", null, null)),
                "Cross-column rules must name existing columns");
    }

    @Test
    void orderNeedsTwoDifferentColumnsOfTheSameOrderableType() {
        rejects(List.of(new CrossRule("ORDER", "start", "start", null, null)),
                "An ORDER rule compares two different DATE, INTEGER or DECIMAL columns of the same type");
        rejects(List.of(new CrossRule("ORDER", "start", "name", null, null)),
                "An ORDER rule compares two different DATE, INTEGER or DECIMAL columns of the same type");
    }

    @Test
    void sumNeedsNumericTotalAndPartsExcludingTheTotal() {
        rejects(List.of(new CrossRule("SUM", null, null, "name", List.of("part"))),
                "A SUM rule needs an INTEGER or DECIMAL total column");
        rejects(List.of(new CrossRule("SUM", null, null, "total", List.of("total"))),
                "SUM parts must be different INTEGER or DECIMAL columns, other than the total");
        rejects(List.of(new CrossRule("SUM", null, null, "total", List.of("name"))),
                "SUM parts must be different INTEGER or DECIMAL columns, other than the total");
        rejects(List.of(new CrossRule("SUM", null, null, "total", List.of())),
                "A SUM rule needs between 1 and 20 part columns");
    }

    @Test
    void rejectsUnknownRuleTypesAndTooManyRules() {
        rejects(List.of(new CrossRule("MAX", "start", "end", null, null)),
                "A cross-column rule type must be ORDER or SUM");
        var many = java.util.Collections.nCopies(21, new CrossRule("ORDER", "start", "end", null, null));
        rejects(many, "A schema allows at most 20 cross-column rules");
    }
}
