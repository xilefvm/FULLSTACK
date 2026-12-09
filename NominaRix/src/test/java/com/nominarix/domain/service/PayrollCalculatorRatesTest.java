package com.nominarix.domain.service;

import com.nominarix.domain.model.ContractType;
import com.nominarix.domain.model.PayrollInputRecord;
import com.nominarix.domain.model.ProcessedPayroll;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pruebas de las tasas de Seguridad Social por contrato, de los tramos de IRPF y de la normalización
 * de datos del {@link PayrollCalculator}. Los importes esperados se calculan a mano con {@code BigDecimal}.
 */
class PayrollCalculatorRatesTest {

    private final PayrollCalculator calculator = new PayrollCalculator();

    private static PayrollInputRecord salary(String base, String overtime, String bonuses, String currency) {
        return new PayrollInputRecord(1L, "EMP001", "12345678A", "Carlos Ruiz", "2026-12", "INDEFINIDO",
                "ES9121000418450200051332",
                new BigDecimal(base),
                overtime == null ? null : new BigDecimal(overtime),
                bonuses == null ? null : new BigDecimal(bonuses),
                currency);
    }

    private ProcessedPayroll calc(String base, ContractType type) {
        return calculator.calculate(salary(base, null, null, "EUR"), type, 1L);
    }

    @Test
    void indefiniteContractPaysGeneralEmployeeAndEmployerRates() {
        ProcessedPayroll p = calc("2000.00", ContractType.INDEFINIDO);

        // 2000 × 6,35 % = 127,00 ; 2000 × 29,90 % = 598,00
        assertThat(p.ssEmployeeAmount()).isEqualByComparingTo("127.00");
        assertThat(p.ssEmployerAmount()).isEqualByComparingTo("598.00");
    }

    @Test
    void temporaryContractPaysItsOwnEmployeeRate() {
        ProcessedPayroll p = calc("2000.00", ContractType.TEMPORAL);

        // 2000 × 6,40 % = 128,00 ; cuota patronal general 29,90 %
        assertThat(p.ssEmployeeAmount()).isEqualByComparingTo("128.00");
        assertThat(p.ssEmployerAmount()).isEqualByComparingTo("598.00");
    }

    @Test
    void internshipContractUsesReducedEmployeeAndEmployerRates() {
        ProcessedPayroll p = calc("2000.00", ContractType.PRACTICAS);

        // 2000 × 4,70 % = 94,00 ; 2000 × 23,60 % = 472,00
        assertThat(p.ssEmployeeAmount()).isEqualByComparingTo("94.00");
        assertThat(p.ssEmployerAmount()).isEqualByComparingTo("472.00");
    }

    @Test
    void selfEmployedCollaboratorPaysNoSocialSecurity() {
        ProcessedPayroll p = calc("2000.00", ContractType.AUTONOMO_COLABORADOR);

        assertThat(p.ssEmployeeAmount()).isEqualByComparingTo("0.00");
        assertThat(p.ssEmployerAmount()).isEqualByComparingTo("0.00");
    }

    @Test
    void irpfUsesTheBracketWhoseLimitCoversTheGross() {
        // Límites inclusivos: 1200 → 2 %, 2000 → 11 %, 3500 → 16 %, 5500 → 22 %, resto → 28 %
        assertThat(calc("1000.00", ContractType.INDEFINIDO).irpfRate()).isEqualByComparingTo("0.0200");
        assertThat(calc("1200.00", ContractType.INDEFINIDO).irpfRate()).isEqualByComparingTo("0.0200");
        assertThat(calc("1200.01", ContractType.INDEFINIDO).irpfRate()).isEqualByComparingTo("0.1100");
        assertThat(calc("3000.00", ContractType.INDEFINIDO).irpfRate()).isEqualByComparingTo("0.1600");
        assertThat(calc("5500.00", ContractType.INDEFINIDO).irpfRate()).isEqualByComparingTo("0.2200");
        assertThat(calc("6000.00", ContractType.INDEFINIDO).irpfRate()).isEqualByComparingTo("0.2800");
    }

    @Test
    void netSalaryIsGrossMinusEmployeeSocialSecurityAndIrpf() {
        ProcessedPayroll p = calc("2000.00", ContractType.INDEFINIDO);

        // Bruto 2000 − SS 127,00 − IRPF 11 % (220,00) = 1653,00 ; el coste patronal no se descuenta
        assertThat(p.grossSalary()).isEqualByComparingTo("2000.00");
        assertThat(p.irpfAmount()).isEqualByComparingTo("220.00");
        assertThat(p.netSalary()).isEqualByComparingTo("1653.00");
    }

    @Test
    void overtimeAndBonusesAreAddedToTheGross() {
        ProcessedPayroll p = calculator.calculate(salary("2000", "100", "50", "EUR"), ContractType.INDEFINIDO, 9L);

        assertThat(p.grossSalary()).isEqualByComparingTo("2150.00");
        assertThat(p.overtimePay()).isEqualByComparingTo("100.00");
        assertThat(p.bonuses()).isEqualByComparingTo("50.00");
        assertThat(p.jobExecutionId()).isEqualTo(9L);
    }

    @Test
    void missingOvertimeAndBonusesCountAsZero() {
        ProcessedPayroll p = calculator.calculate(salary("2000", null, null, "EUR"), ContractType.INDEFINIDO, 1L);

        assertThat(p.overtimePay()).isEqualByComparingTo("0.00");
        assertThat(p.bonuses()).isEqualByComparingTo("0.00");
    }

    @Test
    void normalizesIdentifiersIbanAndCurrency() {
        PayrollInputRecord raw = new PayrollInputRecord(1L, "  emp001 ", " 12345678a ", " Carlos Ruiz ",
                " 2026-12 ", "INDEFINIDO", "es91 2100 0418 4502", new BigDecimal("2000"), null, null, " usd ");

        ProcessedPayroll p = calculator.calculate(raw, ContractType.INDEFINIDO, 1L);

        assertThat(p.employeeId()).isEqualTo("EMP001");
        assertThat(p.taxId()).isEqualTo("12345678A");
        assertThat(p.fullName()).isEqualTo("Carlos Ruiz");
        assertThat(p.payrollPeriod()).isEqualTo("2026-12");
        assertThat(p.iban()).isEqualTo("ES91210004184502");
        assertThat(p.currency()).isEqualTo("USD");
    }

    @Test
    void defaultsTheCurrencyToEuroWhenMissing() {
        ProcessedPayroll p = calculator.calculate(salary("2000", null, null, null), ContractType.INDEFINIDO, 1L);

        assertThat(p.currency()).isEqualTo("EUR");
    }

    @Test
    void idempotencyKeyIsStableForTheSameBusinessKey() {
        ProcessedPayroll a = calc("2000.00", ContractType.INDEFINIDO);
        ProcessedPayroll b = calc("3100.00", ContractType.TEMPORAL);

        // La clave depende solo de empleado, periodo y NIF, no del importe ni del contrato
        assertThat(a.idempotencyKey()).isEqualTo(b.idempotencyKey()).hasSize(64);
    }
    @Test
    void aBlankCurrencyFallsBackToEuro() {
        ProcessedPayroll p = calculator.calculate(salary("2000", null, null, "   "), ContractType.INDEFINIDO, 1L);

        assertThat(p.currency()).isEqualTo("EUR");
    }
}
