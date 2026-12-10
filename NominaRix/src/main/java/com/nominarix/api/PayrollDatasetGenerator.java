package com.nominarix.api;

import com.nominarix.batch.config.PayrollProperties;
import org.springframework.stereotype.Service;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Random;
import java.util.UUID;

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

        String resolvedFormat = (format == null || format.isBlank()) ? "CSV" : format.trim().toUpperCase(Locale.ROOT);
        if (!"CSV".equals(resolvedFormat) && !"JSON".equals(resolvedFormat)) {
            throw new IllegalArgumentException("Formato de entrada no soportado: " + format);
        }
        try {
            YearMonth.parse(period);
        } catch (DateTimeParseException ex) {
            throw new IllegalArgumentException("El periodo debe tener formato YYYY-MM", ex);
        }
        if (!period.matches("[0-9]{4}-[0-9]{2}")) {
            throw new IllegalArgumentException("El periodo debe tener formato YYYY-MM");
        }
        String extension = "." + resolvedFormat.toLowerCase(Locale.ROOT);
        String resolvedName = (fileName == null || fileName.isBlank())
                ? "payroll-" + count + extension
                : fileName.trim();

        Path target = inputDir.resolve(resolvedName).normalize();
        if (!inputDir.equals(target.getParent()) || !resolvedName.equals(target.getFileName().toString())) {
            throw new IllegalArgumentException("Nombre de fichero inválido fuera de " + inputDir);
        }
        if (!resolvedName.toLowerCase(Locale.ROOT).endsWith(extension)) {
            throw new IllegalArgumentException("El nombre del fichero debe terminar en " + extension);
        }

        Files.createDirectories(inputDir);
        Path temporary = Files.createTempFile(inputDir, "dataset-", ".part");
        try {
            writeDataset(temporary, resolvedFormat, count, invalidRate, period);
            try {
                return Files.move(temporary, target);
            } catch (FileAlreadyExistsException ex) {
                // A previously generated file may still be queued for processing.
                String uniqueName = UUID.randomUUID() + "-" + resolvedName;
                return Files.move(temporary, inputDir.resolve(uniqueName));
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private void writeDataset(Path target, String format, int count, double invalidRate, String period)
            throws IOException {
        Random random = new Random(42L);
        try (BufferedWriter writer = Files.newBufferedWriter(target, StandardCharsets.UTF_8)) {
            if ("JSON".equals(format)) {
                writeJson(writer, count, invalidRate, period, random);
            } else {
                writeCsv(writer, count, invalidRate, period, random);
            }
        }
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
