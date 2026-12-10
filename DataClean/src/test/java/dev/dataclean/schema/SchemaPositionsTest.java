package dev.dataclean.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.dataclean.RuleViolation;
import dev.dataclean.schema.SchemaDefinition.Column;
import dev.dataclean.schema.SchemaDefinition.Type;
import java.util.List;
import org.junit.jupiter.api.Test;

class SchemaPositionsTest {
    private static Column at(String name, int start, int length) {
        return new Column(name, Type.STRING, false, null, null, null, null, null, null, false, null, null, start, length);
    }

    @Test
    void acceptsAdjacentFixedWidthColumns() {
        var schema = new SchemaDefinition(',', List.of(at("a", 1, 9), at("b", 10, 40), at("c", 50, 11)));
        assertThat(schema.columns()).hasSize(3);
    }

    @Test
    void rejectsOverlappingPositions() {
        assertThatThrownBy(() -> new SchemaDefinition(',', List.of(at("a", 1, 10), at("b", 10, 5))))
                .isInstanceOf(RuleViolation.class)
                .hasMessage("Fixed-width columns overlap: a and b");
    }

    @Test
    void rejectsAStartWithoutALengthOrTheReverse() {
        assertThatThrownBy(() -> new Column("a", Type.STRING, false, null, null, null, null, null, null, false, null, null, 1, null))
                .isInstanceOf(RuleViolation.class)
                .hasMessage("Start and length must be declared together");
    }

    @Test
    void rejectsPositionsOutsideTheSupportedRange() {
        assertThatThrownBy(() -> new SchemaDefinition(',', List.of(at("a", 0, 3))))
                .isInstanceOf(RuleViolation.class)
                .hasMessage("Start position must be between 1 and 10000");
        assertThatThrownBy(() -> new SchemaDefinition(',', List.of(at("a", 1, 0))))
                .isInstanceOf(RuleViolation.class)
                .hasMessage("Length must be between 1 and 10000");
    }

    @Test
    void acceptsPipeAsDelimiterAndNamesAllowedOnesInTheError() {
        assertThat(new SchemaDefinition('|', List.of(at("a", 1, 1))).delimiter()).isEqualTo('|');
        assertThatThrownBy(() -> new SchemaDefinition(':', List.of(at("a", 1, 1))))
                .isInstanceOf(RuleViolation.class)
                .hasMessage("Delimiter must be comma, semicolon, tab or pipe");
    }
}
