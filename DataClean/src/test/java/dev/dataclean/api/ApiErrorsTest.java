package dev.dataclean.api;

import static org.assertj.core.api.Assertions.assertThat;

import dev.dataclean.RuleViolation;
import dev.dataclean.run.CorrectionException;
import dev.dataclean.run.CorrectionException.Reason;
import org.junit.jupiter.api.Test;

class ApiErrorsTest {
    private final ApiErrors errors = new ApiErrors();

    @Test
    void mapsEachCorrectionReasonToItsHttpStatus() {
        assertThat(status(Reason.NOT_FOUND)).isEqualTo(404);
        assertThat(status(Reason.NOT_RETAINED)).isEqualTo(409);
        assertThat(status(Reason.EXPIRED)).isEqualTo(410);
        assertThat(status(Reason.INVALID_ROW)).isEqualTo(422);
        assertThat(status(Reason.TOO_LARGE)).isEqualTo(413);
    }

    @Test
    void exposesTheMessageOfRuleViolations() {
        var problem = errors.ruleViolation(new RuleViolation("Limit must be between 1 and 100"));
        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getDetail()).isEqualTo("Limit must be between 1 and 100");
    }

    @Test
    void hidesMessagesOfLibraryIllegalArgumentExceptions() {
        var problem = errors.invalidArgument(new IllegalArgumentException("Invalid UUID string: not-a-uuid"));
        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getDetail()).isEqualTo("Invalid request");
    }

    private int status(Reason reason) {
        return errors.correction(new CorrectionException(reason, "message")).getStatus();
    }
}
