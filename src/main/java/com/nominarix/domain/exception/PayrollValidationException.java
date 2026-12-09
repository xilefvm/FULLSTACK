package com.nominarix.domain.exception;

/**
 * Excepción de dominio lanzada cuando un registro de nómina incumple reglas estructurales o de negocio.
 *
 * <p><b>Tolerancia a fallos:</b> Está registrada como excepción <em>skippable</em> y {@code noRollback}
 * en {@link com.nominarix.batch.config.BatchConfig}. De este modo, si un registro falla en validación,
 * Spring Batch lo omite sin abortar el chunk completo ni tumbar el job, delegando su registro al
 * {@link com.nominarix.batch.listener.PayrollSkipListener}.</p>
 */
public class PayrollValidationException extends RuntimeException {

    private final String errorCode;
    private final Long lineNumber;
    private final String employeeId;
    private final String rawPayload;

    /**
     * Construye una excepción de validación con contexto completo para auditoría y reporte PDF.
     *
     * @param errorCode  Código corto de error (ej. {@code INVALID_IBAN}, {@code INVALID_BASE_SALARY}).
     * @param message    Descripción legible del motivo del rechazo.
     * @param lineNumber Número de línea en el fichero origen, si está disponible.
     * @param employeeId Identificador del empleado afectado, si pudo leerse.
     * @param rawPayload Resumen de los datos de entrada para facilitar la depuración.
     */
    public PayrollValidationException(
            String errorCode,
            String message,
            Long lineNumber,
            String employeeId,
            String rawPayload
    ) {
        super(message);
        this.errorCode = errorCode;
        this.lineNumber = lineNumber;
        this.employeeId = employeeId;
        this.rawPayload = rawPayload;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public Long getLineNumber() {
        return lineNumber;
    }

    public String getEmployeeId() {
        return employeeId;
    }

    public String getRawPayload() {
        return rawPayload;
    }
}
