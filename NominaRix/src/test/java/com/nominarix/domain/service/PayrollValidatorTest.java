package com.nominarix.domain.service;

import com.nominarix.domain.exception.PayrollValidationException;
import com.nominarix.domain.model.ContractType;
import com.nominarix.domain.model.PayrollInputRecord;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Pruebas de cada regla del {@link PayrollValidator}.
 *
 * <p>Cada test parte de un registro válido y modifica un único campo, de modo que se verifica
 * exactamente el código de error de esa regla.</p>
 */
class PayrollValidatorTest {

    private final PayrollValidator validator = new PayrollValidator();

    /** Registro válido de referencia. */
    private static PayrollInputRecord valid() {
        return new PayrollInputRecord(2L, "EMP001", "12345678A", "Carlos Ruiz", "2026-12", "INDEFINIDO",
                "ES9121000418450200051332", new BigDecimal("2500.00"), new BigDecimal("100.00"),
                new BigDecimal("0.00"), "EUR");
    }

    /** Copia el registro válido sustituyendo un campo. */
    private static PayrollInputRecord with(String employeeId, String taxId, String fullName, String period,
                                           String contract, String iban, BigDecimal base,
                                           BigDecimal overtime, BigDecimal bonuses, String currency) {
        return new PayrollInputRecord(2L, employeeId, taxId, fullName, period, contract, iban, base, overtime, bonuses, currency);
    }

    private void assertRejected(PayrollInputRecord record, String expectedCode) {
        assertThatThrownBy(() -> validator.validateAndParseContract(record))
                .isInstanceOf(PayrollValidationException.class)
                .satisfies(ex -> assertThat(((PayrollValidationException) ex).getErrorCode()).isEqualTo(expectedCode));
    }

    @Test
    void acceptsAValidRecordAndReturnsItsContractType() {
        assertThat(validator.validateAndParseContract(valid())).isEqualTo(ContractType.INDEFINIDO);
    }

    @Test
    void rejectsNamesThatCannotBeStored() {
        var record = valid();
        for (String name : java.util.List.of("x".repeat(151), "Nombre" + (char) 0 + "prueba")) {
            assertRejected(with(record.employeeId(), record.taxId(), name, record.payrollPeriod(),
                    record.contractType(), record.iban(), record.baseSalary(), null, null, "EUR"), "INVALID_FULL_NAME");
        }
    }

    @Test
    void rejectsPeriodsThatExceedTheStorageFormat() {
        var record = valid();
        assertRejected(with(record.employeeId(), record.taxId(), record.fullName(), "+12026-12",
                record.contractType(), record.iban(), record.baseSalary(), null, null, "EUR"), "INVALID_PERIOD");
    }

    @Test
    void rejectsANullRecord() {
        assertRejected(null, "NULL_RECORD");
    }

    @Test
    void rejectsAnEmptyEmployeeId() {
        assertRejected(with("", "12345678A", "Carlos Ruiz", "2026-12", "INDEFINIDO", "ES9121000418450200051332",
                new BigDecimal("2500"), null, null, "EUR"), "INVALID_EMPLOYEE_ID");
    }

    @Test
    void rejectsATaxIdThatIsTooShort() {
        assertRejected(with("EMP001", "1", "Carlos Ruiz", "2026-12", "INDEFINIDO", "ES9121000418450200051332",
                new BigDecimal("2500"), null, null, "EUR"), "INVALID_TAX_ID");
    }

    @Test
    void rejectsAFullNameShorterThanThreeCharacters() {
        assertRejected(with("EMP001", "12345678A", "Al", "2026-12", "INDEFINIDO", "ES9121000418450200051332",
                new BigDecimal("2500"), null, null, "EUR"), "INVALID_FULL_NAME");
    }

    @Test
    void rejectsAMissingPeriod() {
        assertRejected(with("EMP001", "12345678A", "Carlos Ruiz", " ", "INDEFINIDO", "ES9121000418450200051332",
                new BigDecimal("2500"), null, null, "EUR"), "MISSING_PERIOD");
    }

    @Test
    void rejectsAPeriodThatIsNotYearMonth() {
        assertRejected(with("EMP001", "12345678A", "Carlos Ruiz", "2026/12", "INDEFINIDO", "ES9121000418450200051332",
                new BigDecimal("2500"), null, null, "EUR"), "INVALID_PERIOD");
    }

    @Test
    void rejectsAMissingContractType() {
        assertRejected(with("EMP001", "12345678A", "Carlos Ruiz", "2026-12", null, "ES9121000418450200051332",
                new BigDecimal("2500"), null, null, "EUR"), "MISSING_CONTRACT_TYPE");
    }

    @Test
    void rejectsAnUnsupportedContractType() {
        assertRejected(with("EMP001", "12345678A", "Carlos Ruiz", "2026-12", "FREELANCE", "ES9121000418450200051332",
                new BigDecimal("2500"), null, null, "EUR"), "INVALID_CONTRACT_TYPE");
    }

    @Test
    void rejectsAnIbanWithoutCountryAndCheckDigits() {
        assertRejected(with("EMP001", "12345678A", "Carlos Ruiz", "2026-12", "INDEFINIDO", "BAD",
                new BigDecimal("2500"), null, null, "EUR"), "INVALID_IBAN");
    }

    @Test
    void acceptsAnIbanWithSpacesAndLowerCase() {
        PayrollInputRecord spaced = with("EMP001", "12345678A", "Carlos Ruiz", "2026-12", "INDEFINIDO",
                "es91 2100 0418 4502 0005 1332", new BigDecimal("2500"), null, null, "EUR");

        assertThat(validator.validateAndParseContract(spaced)).isEqualTo(ContractType.INDEFINIDO);
    }

    @Test
    void rejectsAMissingBaseSalary() {
        assertRejected(with("EMP001", "12345678A", "Carlos Ruiz", "2026-12", "INDEFINIDO", "ES9121000418450200051332",
                null, null, null, "EUR"), "INVALID_BASE_SALARY");
    }

    @Test
    void rejectsABaseSalaryBelowTheMinimum() {
        assertRejected(with("EMP001", "12345678A", "Carlos Ruiz", "2026-12", "INDEFINIDO", "ES9121000418450200051332",
                new BigDecimal("499.99"), null, null, "EUR"), "INVALID_BASE_SALARY");
    }

    @Test
    void rejectsABaseSalaryAboveTheMaximum() {
        assertRejected(with("EMP001", "12345678A", "Carlos Ruiz", "2026-12", "INDEFINIDO", "ES9121000418450200051332",
                new BigDecimal("50000.01"), null, null, "EUR"), "INVALID_BASE_SALARY");
    }

    @Test
    void rejectsNegativeOvertime() {
        assertRejected(with("EMP001", "12345678A", "Carlos Ruiz", "2026-12", "INDEFINIDO", "ES9121000418450200051332",
                new BigDecimal("2500"), new BigDecimal("-1"), null, "EUR"), "INVALID_OVERTIME");
    }

    @Test
    void rejectsOvertimeAboveTheMaximum() {
        assertRejected(with("EMP001", "12345678A", "Carlos Ruiz", "2026-12", "INDEFINIDO", "ES9121000418450200051332",
                new BigDecimal("2500"), new BigDecimal("15000.01"), null, "EUR"), "INVALID_OVERTIME");
    }

    @Test
    void rejectsNegativeBonuses() {
        assertRejected(with("EMP001", "12345678A", "Carlos Ruiz", "2026-12", "INDEFINIDO", "ES9121000418450200051332",
                new BigDecimal("2500"), null, new BigDecimal("-0.01"), "EUR"), "INVALID_BONUSES");
    }

    @Test
    void rejectsBonusesAboveTheMaximum() {
        assertRejected(with("EMP001", "12345678A", "Carlos Ruiz", "2026-12", "INDEFINIDO", "ES9121000418450200051332",
                new BigDecimal("2500"), null, new BigDecimal("30000.01"), "EUR"), "INVALID_BONUSES");
    }

    @Test
    void rejectsAnInvalidCurrencyCode() {
        assertRejected(with("EMP001", "12345678A", "Carlos Ruiz", "2026-12", "INDEFINIDO", "ES9121000418450200051332",
                new BigDecimal("2500"), null, null, "EURO"), "INVALID_CURRENCY");
    }

    @Test
    void treatsMissingOptionalAmountsAndCurrencyAsValid() {
        PayrollInputRecord minimal = with("EMP001", "12345678A", "Carlos Ruiz", "2026-12", "TEMPORAL",
                "ES9121000418450200051332", new BigDecimal("2500"), null, null, null);

        assertThat(validator.validateAndParseContract(minimal)).isEqualTo(ContractType.TEMPORAL);
    }
    @Test
    void rejectsAnEmployeeIdWithForbiddenCharacters() {
        assertRejected(with("EMP-001!", "12345678A", "Carlos Ruiz", "2026-12", "INDEFINIDO", "ES9121000418450200051332",
                new BigDecimal("2500"), null, null, "EUR"), "INVALID_EMPLOYEE_ID");
    }

    @Test
    void rejectsABlankTaxId() {
        assertRejected(with("EMP001", "", "Carlos Ruiz", "2026-12", "INDEFINIDO", "ES9121000418450200051332",
                new BigDecimal("2500"), null, null, "EUR"), "INVALID_TAX_ID");
    }

    @Test
    void rejectsABlankFullName() {
        assertRejected(with("EMP001", "12345678A", "   ", "2026-12", "INDEFINIDO", "ES9121000418450200051332",
                new BigDecimal("2500"), null, null, "EUR"), "INVALID_FULL_NAME");
    }

    @Test
    void rejectsABlankIban() {
        assertRejected(with("EMP001", "12345678A", "Carlos Ruiz", "2026-12", "INDEFINIDO", "",
                new BigDecimal("2500"), null, null, "EUR"), "INVALID_IBAN");
    }
}
