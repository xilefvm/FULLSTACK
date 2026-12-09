package com.nominarix.domain.service;

import com.nominarix.domain.model.ContractType;
import com.nominarix.domain.model.PayrollInputRecord;
import com.nominarix.domain.model.ProcessedPayroll;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Calculador financiero determinista de nóminas usando {@link BigDecimal} y redondeo explícito.
 *
 * <p><b>Decisiones de ingeniería:</b>
 * <ul>
 *   <li>Todos los importes se redondean a 2 decimales con {@link RoundingMode#HALF_UP} (estándar contable).</li>
 *   <li>Los tramos de IRPF están declarados en una tabla ordenada ({@link #IRPF_BRACKETS}) para facilitar
 *       actualizaciones fiscales anuales sin modificar la lógica de cálculo.</li>
 * </ul></p>
 */
@Component
public class PayrollCalculator {

    private static final RoundingMode ROUNDING = RoundingMode.HALF_UP;
    private static final int MONETARY_SCALE = 2;

    // Tasas de Seguridad Social por tipo de contrato (actualizar aquí ante cambios normativos).
    private static final BigDecimal SS_EMPLOYEE_GENERAL = new BigDecimal("0.0635");
    private static final BigDecimal SS_EMPLOYEE_TEMPORAL = new BigDecimal("0.0640");
    private static final BigDecimal SS_EMPLOYEE_PRACTICAS = new BigDecimal("0.0470");
    private static final BigDecimal SS_EMPLOYEE_AUTONOMO = BigDecimal.ZERO;

    private static final BigDecimal SS_EMPLOYER_GENERAL = new BigDecimal("0.2990");
    private static final BigDecimal SS_EMPLOYER_PRACTICAS = new BigDecimal("0.2360");
    private static final BigDecimal SS_EMPLOYER_AUTONOMO = BigDecimal.ZERO;

    /**
     * Tramo fiscal mensual: si {@code monthlyGross <= maxGross} se aplica {@code rate}.
     */
    private record IrpfBracket(BigDecimal maxGross, BigDecimal rate) {
    }

    // Tabla de tramos IRPF ordenada ascendentemente por salario bruto mensual.
    // El último tramo usa null como límite superior abierto.
    private static final List<IrpfBracket> IRPF_BRACKETS = List.of(
            new IrpfBracket(new BigDecimal("1200.00"), new BigDecimal("0.0200")),
            new IrpfBracket(new BigDecimal("2000.00"), new BigDecimal("0.1100")),
            new IrpfBracket(new BigDecimal("3500.00"), new BigDecimal("0.1600")),
            new IrpfBracket(new BigDecimal("5500.00"), new BigDecimal("0.2200")),
            new IrpfBracket(null, new BigDecimal("0.2800"))
    );

    /**
     * Calcula el desglose completo de la nómina (bruto, SS empleado/empresa, IRPF y neto)
     * y genera su clave de idempotencia SHA-256.
     *
     * @param input          Registro de entrada previamente validado.
     * @param contractType   Modalidad contractual validada.
     * @param jobExecutionId ID de la ejecución de Spring Batch actual.
     * @return {@link ProcessedPayroll} listo para persistencia batch.
     */
    public ProcessedPayroll calculate(PayrollInputRecord input, ContractType contractType, long jobExecutionId) {
        BigDecimal base = scale(input.baseSalary());
        BigDecimal overtime = scale(input.overtimePay() == null ? BigDecimal.ZERO : input.overtimePay());
        BigDecimal bonuses = scale(input.bonuses() == null ? BigDecimal.ZERO : input.bonuses());

        BigDecimal grossSalary = base.add(overtime).add(bonuses).setScale(MONETARY_SCALE, ROUNDING);

        BigDecimal ssEmployeeAmount = grossSalary.multiply(resolveEmployeeSsRate(contractType)).setScale(MONETARY_SCALE, ROUNDING);
        BigDecimal ssEmployerAmount = grossSalary.multiply(resolveEmployerSsRate(contractType)).setScale(MONETARY_SCALE, ROUNDING);

        BigDecimal irpfRate = resolveProgressiveIrpfRate(grossSalary);
        BigDecimal irpfAmount = grossSalary.multiply(irpfRate).setScale(MONETARY_SCALE, ROUNDING);

        // Neto = Bruto - SS Empleado - IRPF (el coste patronal no se descuenta al trabajador)
        BigDecimal netSalary = grossSalary
                .subtract(ssEmployeeAmount)
                .subtract(irpfAmount)
                .setScale(MONETARY_SCALE, ROUNDING);

        String normalizedEmpId = input.employeeId().trim().toUpperCase();
        String normalizedTaxId = input.taxId().trim().toUpperCase();
        String normalizedPeriod = input.payrollPeriod().trim();
        String normalizedIban = input.iban().replaceAll("\\s+", "").toUpperCase();
        String currency = (input.currency() == null || input.currency().isBlank())
                ? "EUR"
                : input.currency().trim().toUpperCase();

        String idempotencyKey = IdempotencyKeyGenerator.generate(normalizedEmpId, normalizedPeriod, normalizedTaxId);

        return new ProcessedPayroll(
                idempotencyKey,
                jobExecutionId,
                normalizedEmpId,
                normalizedTaxId,
                input.fullName().trim(),
                normalizedPeriod,
                contractType,
                normalizedIban,
                base,
                overtime,
                bonuses,
                grossSalary,
                irpfRate,
                irpfAmount,
                ssEmployeeAmount,
                ssEmployerAmount,
                netSalary,
                currency,
                OffsetDateTime.now()
        );
    }

    private BigDecimal resolveEmployeeSsRate(ContractType type) {
        return switch (type) {
            case INDEFINIDO -> SS_EMPLOYEE_GENERAL;
            case TEMPORAL -> SS_EMPLOYEE_TEMPORAL;
            case PRACTICAS -> SS_EMPLOYEE_PRACTICAS;
            case AUTONOMO_COLABORADOR -> SS_EMPLOYEE_AUTONOMO;
        };
    }

    private BigDecimal resolveEmployerSsRate(ContractType type) {
        return switch (type) {
            case INDEFINIDO, TEMPORAL -> SS_EMPLOYER_GENERAL;
            case PRACTICAS -> SS_EMPLOYER_PRACTICAS;
            case AUTONOMO_COLABORADOR -> SS_EMPLOYER_AUTONOMO;
        };
    }

    /**
     * Devuelve la tasa del primer tramo cuyo límite cubre el bruto. El último tramo tiene límite
     * {@code null} (abierto), así que siempre existe una coincidencia.
     */
    private BigDecimal resolveProgressiveIrpfRate(BigDecimal monthlyGross) {
        return IRPF_BRACKETS.stream()
                .filter(bracket -> bracket.maxGross() == null || monthlyGross.compareTo(bracket.maxGross()) <= 0)
                .findFirst()
                .orElseThrow()
                .rate();
    }

    private static BigDecimal scale(BigDecimal value) {
        return value.setScale(MONETARY_SCALE, ROUNDING);
    }
}
