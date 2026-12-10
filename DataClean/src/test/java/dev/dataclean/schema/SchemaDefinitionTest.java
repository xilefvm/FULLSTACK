package dev.dataclean.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.dataclean.RuleViolation;
import dev.dataclean.schema.SchemaDefinition.Column;
import dev.dataclean.schema.SchemaDefinition.Type;
import java.util.List;
import org.junit.jupiter.api.Test;

class SchemaDefinitionTest {
    private static final Column ID = new Column("id", Type.INTEGER, true, null, null, null);

    @Test
    void reportsBrokenRulesAsRuleViolations() {
        assertThatThrownBy(() -> new SchemaDefinition(':', List.of(ID)))
                .isInstanceOf(RuleViolation.class)
                .hasMessage("Delimiter must be comma, semicolon, tab or pipe");
    }

    @Test
    void ruleViolationsRemainIllegalArgumentExceptions() {
        assertThatThrownBy(() -> new SchemaDefinition(',', List.of(ID, ID)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Column names must be unique");
    }

    @Test
    void acceptsTheDefaultDelimiterWhenNoneIsGiven() {
        assertThat(new SchemaDefinition(null, List.of(ID)).delimiter()).isEqualTo(',');
    }
}
