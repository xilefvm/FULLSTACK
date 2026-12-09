package com.nominarix.domain.service;

import com.nominarix.domain.model.ContractType;
import com.nominarix.domain.model.PayrollInputRecord;
import com.nominarix.domain.model.ProcessedPayroll;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class PayrollCalculatorTest {

    private final PayrollCalculator calculator = new PayrollCalculator();

    @Test
    void shouldCalculateGrossIrpfSocialSecurityAndNetWithHalfUpPrecision() {
        PayrollInputRecord input = new PayrollInputRecord(
                2L,
                "emp001",
                "12345678a",
                "Ana García",
                "2026-12",
                "INDEFINIDO",
                "ES91 2100 0418 4502 0005 1332",
                new BigDecimal("2500.00"),
                new BigDecimal("200.00"),
                new BigDecimal("300.00"),
                "eur"
        );

        ProcessedPayroll result = calculator.calculate(input, ContractType.INDEFINIDO, 10L);

        // Gross = 2500 + 200 + 300 = 3000.00
        // Bracket (2000, 3500] => IRPF 16% = 480.00
        // SS Employee INDEFINIDO 6.35% => 190.50
        // Net = 3000.00 - 480.00 - 190.50 = 2329.50
        assertThat(result.grossSalary()).isEqualByComparingTo("3000.00");
        assertThat(result.irpfRate()).isEqualByComparingTo("0.1600");
        assertThat(result.irpfAmount()).isEqualByComparingTo("480.00");
        assertThat(result.ssEmployeeAmount()).isEqualByComparingTo("190.50");
        assertThat(result.netSalary()).isEqualByComparingTo("2329.50");
        assertThat(result.employeeId()).isEqualTo("EMP001");
        assertThat(result.idempotencyKey()).hasSize(64);
    }
}
