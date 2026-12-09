package com.nominarix.api;

import com.nominarix.query.PayrollQueryService;
import com.nominarix.query.PayrollQueryService.Page;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Auditoría de nóminas ya calculadas y persistidas en {@code payroll_records}.
 */
@RestController
@RequestMapping("/api/v1/payrolls")
@Validated
public class PayrollAuditController {

    private final PayrollQueryService queryService;

    public PayrollAuditController(PayrollQueryService queryService) {
        this.queryService = queryService;
    }

    /**
     * Lista nóminas con filtros opcionales por periodo y empleado.
     *
     * @param period     periodo {@code YYYY-MM} (opcional)
     * @param employeeId identificador de empleado (opcional)
     * @param page       página base 0
     * @param size       tamaño de página, entre 1 y 100
     */
    @GetMapping
    public ResponseEntity<Page<Map<String, Object>>> listPayrolls(
            @RequestParam(required = false) @Pattern(regexp = "\\d{4}-\\d{2}") String period,
            @RequestParam(required = false) @Pattern(regexp = "[A-Za-z0-9_-]{1,32}") String employeeId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(queryService.listPayrolls(
                blankToNull(period), blankToNull(employeeId), page, size));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
