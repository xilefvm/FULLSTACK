package dev.dataclean.api;

import dev.dataclean.RuleViolation;
import dev.dataclean.run.CorrectionException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

// Runs before Spring Boot's ProblemDetailsExceptionHandler so these handlers win for the same exception types.
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
class ApiErrors {
    @ExceptionHandler(RuleViolation.class)
    ProblemDetail ruleViolation(RuleViolation exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getMessage());
    }

    // Other IllegalArgumentExceptions come from libraries (e.g. UUID parsing); their messages stay generic.
    @ExceptionHandler(IllegalArgumentException.class)
    ProblemDetail invalidArgument(IllegalArgumentException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Invalid request");
    }

    // Jackson wraps the RuleViolation thrown by SchemaDefinition's constructors, which hid the
    // actual rule (e.g. "Delimiter must be comma, semicolon or tab") behind a generic "Failed to read request".
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ProblemDetail unreadable(HttpMessageNotReadableException exception) {
        for (Throwable cause = exception.getCause(); cause != null; cause = cause.getCause()) {
            if (cause instanceof RuleViolation rule) {
                return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, rule.getMessage());
            }
        }
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Failed to read request");
    }

    @ExceptionHandler(CorrectionException.class)
    ProblemDetail correction(CorrectionException exception) {
        HttpStatus status = switch (exception.reason()) {
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case NOT_RETAINED -> HttpStatus.CONFLICT;
            case EXPIRED -> HttpStatus.GONE;
            case INVALID_ROW -> HttpStatus.UNPROCESSABLE_CONTENT;
            case TOO_LARGE -> HttpStatus.PAYLOAD_TOO_LARGE;
        };
        return ProblemDetail.forStatusAndDetail(status, exception.getMessage());
    }
}
