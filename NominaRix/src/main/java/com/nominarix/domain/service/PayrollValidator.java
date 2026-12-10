package com.nominarix.domain.service;

import com.nominarix.domain.exception.PayrollValidationException;
import com.nominarix.domain.model.ContractType;
import com.nominarix.domain.model.PayrollInputRecord;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.regex.Pattern;

/**
 * Validador de reglas estructurales y de negocio para registros de nómina entrantes.
 *
 * <p><b>Mantenimiento:</b> Si cambian los topes salariales o los formatos de identificación,
 * ajusta únicamente las constantes de esta clase. Cada validación falla rápido lanzando
 * {@link PayrollValidationException} con un código de error específico para el informe PDF.</p>
 */
@Component
public class PayrollValidator {

    private static final Pattern EMPLOYEE_ID_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{3,32}$");
    private static final Pattern TAX_ID_PATTERN = Pattern.compile("^[A-Za-z0-9]{8,15}$");
    private static final Pattern IBAN_PATTERN = Pattern.compile("^[A-Z]{2}[0-9]{2}[A-Z0-9]{11,30}$");
    private static final Pattern CURRENCY_PATTERN = Pattern.compile("^[A-Z]{3}$");

    // Topes de negocio configurables: actualizar aquí si cambian las políticas salariales.
    private static final BigDecimal MIN_BASE_SALARY = new BigDecimal("500.00");
    private static final BigDecimal MAX_BASE_SALARY = new BigDecimal("50000.00");
    private static final BigDecimal MAX_OVERTIME_PAY = new BigDecimal("15000.00");
    private static final BigDecimal MAX_BONUSES = new BigDecimal("30000.00");

    /**
     * Valida todos los campos obligatorios, formatos y límites financieros del registro.
     *
     * @param record Registro de entrada leído desde CSV o JSON.
     * @return El {@link ContractType} parseado y validado.
     * @throws PayrollValidationException si alguna regla estructural o de negocio no se cumple.
     */
    public ContractType validateAndParseContract(PayrollInputRecord record) {
        if (record == null) {
            throw new PayrollValidationException("NULL_RECORD", "El registro es nulo", null, null, null);
        }

        String raw = summarize(record);
        validateIdentity(record, raw);
        ContractType contractType = validatePeriodAndContract(record, raw);
        validateBankAndAmounts(record, raw);
        return contractType;
    }

    private void validateIdentity(PayrollInputRecord record, String raw) {
        if (isBlank(record.employeeId()) || !EMPLOYEE_ID_PATTERN.matcher(record.employeeId().trim()).matches()) {
            throw error("INVALID_EMPLOYEE_ID", "employeeId obligatorio (3-32 caracteres alfanuméricos)", record, raw);
        }
        if (isBlank(record.taxId()) || !TAX_ID_PATTERN.matcher(record.taxId().trim()).matches()) {
            throw error("INVALID_TAX_ID", "taxId (NIF/NIE/ID fiscal) inválido: " + record.taxId(), record, raw);
        }
        if (isBlank(record.fullName()) || record.fullName().trim().length() < 3) {
            throw error("INVALID_FULL_NAME", "Nombre completo obligatorio (mínimo 3 caracteres)", record, raw);
        }
        String name = record.fullName().trim();
        if (name.codePointCount(0, name.length()) > 150 || name.indexOf(0) >= 0) {
            throw error("INVALID_FULL_NAME", "Nombre completo no válido (máximo 150 caracteres)", record, raw);
        }
    }

    private ContractType validatePeriodAndContract(PayrollInputRecord record, String raw) {
        if (isBlank(record.payrollPeriod())) {
            throw error("MISSING_PERIOD", "payrollPeriod obligatorio en formato YYYY-MM", record, raw);
        }
        try {
            YearMonth.parse(record.payrollPeriod().trim());
        } catch (DateTimeParseException ex) {
            throw error("INVALID_PERIOD", "payrollPeriod debe tener formato YYYY-MM: " + record.payrollPeriod(), record, raw);
        }

        if (record.payrollPeriod().trim().length() != 7) {
            throw error("INVALID_PERIOD", "payrollPeriod debe tener formato YYYY-MM", record, raw);
        }

        if (isBlank(record.contractType())) {
            throw error("MISSING_CONTRACT_TYPE", "contractType obligatorio", record, raw);
        }
        try {
            return ContractType.valueOf(record.contractType().trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw error("INVALID_CONTRACT_TYPE", "contractType no soportado: " + record.contractType(), record, raw);
        }
    }

    private void validateBankAndAmounts(PayrollInputRecord record, String raw) {
        if (isBlank(record.iban()) || !IBAN_PATTERN.matcher(record.iban().replaceAll("\\s+", "").toUpperCase()).matches()) {
            throw error("INVALID_IBAN", "IBAN inválido: " + record.iban(), record, raw);
        }

        if (record.baseSalary() == null
                || record.baseSalary().compareTo(MIN_BASE_SALARY) < 0
                || record.baseSalary().compareTo(MAX_BASE_SALARY) > 0) {
            throw error("INVALID_BASE_SALARY",
                    "baseSalary fuera de rango [" + MIN_BASE_SALARY + ", " + MAX_BASE_SALARY + "]: " + record.baseSalary(),
                    record, raw);
        }

        BigDecimal overtime = record.overtimePay() == null ? BigDecimal.ZERO : record.overtimePay();
        if (overtime.compareTo(BigDecimal.ZERO) < 0 || overtime.compareTo(MAX_OVERTIME_PAY) > 0) {
            throw error("INVALID_OVERTIME", "overtimePay fuera de rango [0, " + MAX_OVERTIME_PAY + "]: " + overtime, record, raw);
        }

        BigDecimal bonuses = record.bonuses() == null ? BigDecimal.ZERO : record.bonuses();
        if (bonuses.compareTo(BigDecimal.ZERO) < 0 || bonuses.compareTo(MAX_BONUSES) > 0) {
            throw error("INVALID_BONUSES", "bonuses fuera de rango [0, " + MAX_BONUSES + "]: " + bonuses, record, raw);
        }

        String currency = isBlank(record.currency()) ? "EUR" : record.currency().trim().toUpperCase();
        if (!CURRENCY_PATTERN.matcher(currency).matches()) {
            throw error("INVALID_CURRENCY", "Código de moneda ISO-4217 inválido: " + record.currency(), record, raw);
        }
    }

    private static PayrollValidationException error(String code, String msg, PayrollInputRecord r, String raw) {
        return new PayrollValidationException(code, msg, r.lineNumber(), r.employeeId(), raw);
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    private static String summarize(PayrollInputRecord r) {
        return String.format("emp=%s, taxId=%s, period=%s, base=%s, contract=%s",
                r.employeeId(), r.taxId(), r.payrollPeriod(), r.baseSalary(), r.contractType());
    }
}
