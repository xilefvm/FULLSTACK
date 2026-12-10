package dev.dataclean;

/** A rule the client broke (schema, request or edit). Its message is meant for the client; other exceptions are not. */
public class RuleViolation extends IllegalArgumentException {
    public RuleViolation(String message) {
        super(message);
    }
}
