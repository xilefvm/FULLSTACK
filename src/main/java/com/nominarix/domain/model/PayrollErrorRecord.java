package com.nominarix.domain.model;

/**
 * Domain representation of a skipped/failed payroll record for auditing and PDF reporting.
 */
public record PayrollErrorRecord(
        long jobExecutionId,
        String stepName,
        String phase,
        Long lineNumber,
        String employeeId,
        String errorCode,
        String errorMessage,
        String rawPayload
) {
}
