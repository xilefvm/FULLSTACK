package com.nominarix.domain.model;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * Nómina validada y calculada, lista para persistirse de forma idempotente en PostgreSQL.
 *
 * @param idempotencyKey   Hash SHA-256 determinista ({@code employeeId + payrollPeriod + taxId}) que impide duplicados en reejecuciones.
 * @param jobExecutionId   ID de la ejecución de Spring Batch que generó este registro (trazabilidad).
 * @param employeeId       ID normalizado del empleado (mayúsculas, sin espacios).
 * @param taxId            Identificador fiscal normalizado.
 * @param fullName         Nombre completo del empleado.
 * @param payrollPeriod    Periodo de devengo ({@code YYYY-MM}).
 * @param contractType     Tipo de contrato validado.
 * @param iban             IBAN normalizado (sin espacios, mayúsculas).
 * @param baseSalary       Salario base escalado a 2 decimales.
 * @param overtimePay      Horas extra escaladas a 2 decimales.
 * @param bonuses          Bonus escalados a 2 decimales.
 * @param grossSalary      Salario bruto total ({@code base + overtime + bonuses}).
 * @param irpfRate         Tipo de retención IRPF aplicado (ej. {@code 0.1600} = 16%).
 * @param irpfAmount       Importe retenido por IRPF.
 * @param ssEmployeeAmount Aportación a la Seguridad Social a cargo del empleado.
 * @param ssEmployerAmount Aportación a la Seguridad Social a cargo de la empresa (coste patronal).
 * @param netSalary        Salario neto a percibir ({@code gross - ssEmployee - irpf}).
 * @param currency         Moneda ISO-4217.
 * @param processedAt      Marca temporal UTC/offset del cálculo.
 */
public record ProcessedPayroll(
        String idempotencyKey,
        long jobExecutionId,
        String employeeId,
        String taxId,
        String fullName,
        String payrollPeriod,
        ContractType contractType,
        String iban,
        BigDecimal baseSalary,
        BigDecimal overtimePay,
        BigDecimal bonuses,
        BigDecimal grossSalary,
        BigDecimal irpfRate,
        BigDecimal irpfAmount,
        BigDecimal ssEmployeeAmount,
        BigDecimal ssEmployerAmount,
        BigDecimal netSalary,
        String currency,
        OffsetDateTime processedAt
) {
}
