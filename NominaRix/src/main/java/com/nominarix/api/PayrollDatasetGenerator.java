package com.nominarix.api;

import com.nominarix.batch.config.PayrollProperties;
import org.springframework.stereotype.Service;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Random;

/**
 * Streaming synthetic dataset generator for high-volume CSV and JSON payroll benchmarks.
 */
@Service
public class PayrollDatasetGenerator {

    private static final String[] CONTRACTS = {"INDEFINIDO", "TEMPORAL", "PRACTICAS", "AUTONOMO_COLABORADOR"};
    private final PayrollProperties properties;

    public PayrollDatasetGenerator(PayrollProperties properties) {
        this.properties = properties;
    }

    public Path generate(String fileName, String format, int count, double invalidRate, String period) throws IOException {
        Path inputDir = Path.of(properties.inputDir()).toAbsolutePath().normalize();
        Files.createDirectories(inputDir);

        String resolvedFormat = (format == null || format.isBlank()) ? "CSV" : format.trim().toUpperCase();
        String resolvedName = (fileName == null || fileName.isBlank())
                ? "payroll-" + count + "." + resolvedFormat.toLowerCase()
                : fileName.trim();

        Path target = inputDir.resolve(resolvedName).normalize();
        if (!target.startsWith(inputDir)) {
            throw new IllegalArgumentException("Nombre de fichero inválido fuera de " + inputDir);
        }
        Random random = new Random(42L);

        try (BufferedWriter writer = Files.newBufferedWriter(target, StandardCharsets.UTF_8)) {
            if ("JSON".equals(resolvedFormat)) {
                writeJson(writer, count, invalidRate, period, random);
            } else {
                writeCsv(writer, count, invalidRate, period, random);
            }
        }
        return target;
    }

    private void writeCsv(BufferedWriter w, int count, double invalidRate, String period, Random rnd) throws IOException {
        w.write("employeeId,taxId,fullName,payrollPeriod,contractType,iban,baseSalary,overtimePay,bonuses,currency\n");
        for (int i = 1; i <= count; i++) {
            boolean invalid = rnd.nextDouble() < invalidRate;
            w.write(buildCsvRow(i, period, invalid, rnd));
            w.newLine();
        }
    }

    private void writeJson(BufferedWriter w, int count, double invalidRate, String period, Random rnd) throws IOException {
        w.write("[\n");
        for (int i = 1; i <= count; i++) {
            boolean invalid = rnd.nextDouble() < invalidRate;
            w.write(buildJsonRow(i, period, invalid, rnd));
            if (i < count) {
                w.write(",");
            }
            w.newLine();
        }
        w.write("]\n");
    }

    private String buildCsvRow(int idx, String period, boolean invalid, Random rnd) {
        String empId = String.format("EMP%06d", idx);
        String taxId = String.format("%08dA", 10000000 + idx);
        String name = "Empleado Test " + idx;
        String contract = CONTRACTS[idx % CONTRACTS.length];
        String iban = String.format("ES91210004184502000%05d", idx % 100000);
        String base = String.format(Locale.ROOT, "%.2f", 1400.0 + rnd.nextInt(3600));
        String overtime = String.format(Locale.ROOT, "%.2f", rnd.nextInt(400) * 1.0);
        String bonuses = String.format(Locale.ROOT, "%.2f", rnd.nextInt(500) * 1.0);

        if (invalid) {
            switch (idx % 5) {
                case 0 -> base = "-150.00";           // Negative salary
                case 1 -> iban = "INVALID_IBAN";      // Bad IBAN
                case 2 -> contract = "UNKNOWN_TYPE";  // Invalid contract
                case 3 -> period = "2026-99";         // Invalid period
                default -> taxId = "12";              // Invalid taxId
            }
        }

        return String.join(",", empId, taxId, name, period, contract, iban, base, overtime, bonuses, "EUR");
    }

    private String buildJsonRow(int idx, String period, boolean invalid, Random rnd) {
        String empId = String.format("EMP%06d", idx);
        String taxId = String.format("%08dA", 10000000 + idx);
        String name = "Empleado Test " + idx;
        String contract = CONTRACTS[idx % CONTRACTS.length];
        String iban = String.format("ES91210004184502000%05d", idx % 100000);
        double base = 1400.0 + rnd.nextInt(3600);
        double overtime = rnd.nextInt(400);
        double bonuses = rnd.nextInt(500);

        if (invalid) {
            switch (idx % 4) {
                case 0 -> base = -100.0;
                case 1 -> iban = "BAD";
                case 2 -> contract = "INVALID";
                default -> period = "BAD-PERIOD";
            }
        }

        return String.format(Locale.ROOT,
                "{\"employeeId\":\"%s\",\"taxId\":\"%s\",\"fullName\":\"%s\",\"payrollPeriod\":\"%s\","
                        + "\"contractType\":\"%s\",\"iban\":\"%s\",\"baseSalary\":%.2f,\"overtimePay\":%.2f,"
                        + "\"bonuses\":%.2f,\"currency\":\"EUR\"}",
                empId, taxId, name, period, contract, iban, base, overtime, bonuses
        );
    }
}
