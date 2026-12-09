package com.nominarix.domain.model;

import java.math.BigDecimal;

/**
 * Representación inmutable de un registro de nómina tal como entra desde el fichero CSV o JSON.
 *
 * <p><b>Decisión de diseño:</b> Se utiliza un {@code record} de Java 21 para garantizar inmutabilidad
 * durante el paso entre {@code ItemReader} e {@code ItemProcessor} sin sobrecarga de getters/setters.
 * Los campos monetarios usan {@link BigDecimal} desde la lectura para evitar pérdida de precisión
 * en coma flotante ({@code double}/{@code float}).</p>
 *
 * @param lineNumber    Número de línea en el fichero origen (útil para trazabilidad en el informe PDF; puede ser {@code null} en JSON).
 * @param employeeId    Identificador único del empleado en la empresa.
 * @param taxId         NIF, NIE o identificador fiscal del empleado.
 * @param fullName      Nombre y apellidos completos del empleado.
 * @param payrollPeriod Periodo de devengo en formato ISO {@code YYYY-MM}.
 * @param contractType  Modalidad contractual en texto (se valida contra {@link ContractType}).
 * @param iban          Cuenta bancaria de abono en formato IBAN.
 * @param baseSalary    Salario base mensual bruto.
 * @param overtimePay   Importe por horas extraordinarias (opcional, por defecto 0).
 * @param bonuses       Complementos o bonus variables (opcional, por defecto 0).
 * @param currency      Código de moneda ISO-4217 (por defecto {@code EUR}).
 */
public record PayrollInputRecord(
        Long lineNumber,
        String employeeId,
        String taxId,
        String fullName,
        String payrollPeriod,
        String contractType,
        String iban,
        BigDecimal baseSalary,
        BigDecimal overtimePay,
        BigDecimal bonuses,
        String currency
) {
}
