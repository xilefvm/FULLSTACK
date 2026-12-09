package com.nominarix.api;

import com.nominarix.batch.config.PayrollProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Pruebas del generador de datasets sintéticos para benchmarks.
 *
 * <p>El generador usa una semilla fija ({@code 42}), así que la salida es reproducible y se pueden
 * comprobar exactamente las filas inválidas que produce.</p>
 */
class PayrollDatasetGeneratorTest {

    @TempDir
    Path inputDir;

    private PayrollDatasetGenerator generator() {
        return new PayrollDatasetGenerator(new PayrollProperties(
                inputDir.toString(), inputDir.resolve("reports").toString(), 500, 5000, 3, 2000, 4));
    }

    @Test
    void generatesCsvWithHeaderAndOneRowPerRecordUsingDefaultName() throws IOException {
        Path file = generator().generate(null, "csv", 5, 0.0, "2026-12");

        assertThat(file.getFileName().toString()).isEqualTo("payroll-5.csv");
        List<String> lines = Files.readAllLines(file);
        assertThat(lines).hasSize(6);
        assertThat(lines.get(0)).startsWith("employeeId,taxId,fullName,payrollPeriod");
        assertThat(lines.get(1)).startsWith("EMP000001,10000001A,Empleado Test 1,2026-12,");
    }

    @Test
    void blankFormatDefaultsToCsv() throws IOException {
        Path file = generator().generate("sin-formato.csv", "  ", 2, 0.0, "2026-12");

        assertThat(Files.readAllLines(file)).hasSize(3);
    }

    @Test
    void generatesJsonArrayWithCommaSeparatedObjects() throws IOException {
        Path file = generator().generate("datos.json", "JSON", 3, 0.0, "2026-12");

        List<String> lines = Files.readAllLines(file);
        assertThat(lines.get(0)).isEqualTo("[");
        assertThat(lines.get(1)).startsWith("{\"employeeId\":\"EMP000001\"").endsWith("},");
        assertThat(lines.get(3)).endsWith("}");
        assertThat(lines.get(4)).isEqualTo("]");
    }

    @Test
    void injectsCsvErrorsWhenInvalidRateIsOne() throws IOException {
        Path file = generator().generate("errores.csv", "CSV", 10, 1.0, "2026-12");

        String content = Files.readString(file);
        assertThat(content).contains("-150.00");        // salario negativo
        assertThat(content).contains("INVALID_IBAN");   // IBAN inválido
        assertThat(content).contains("UNKNOWN_TYPE");   // tipo de contrato inválido
        assertThat(content).contains(",2026-99,");      // periodo inválido
    }

    @Test
    void injectsJsonErrorsWhenInvalidRateIsOne() throws IOException {
        Path file = generator().generate("errores.json", "JSON", 8, 1.0, "2026-12");

        String content = Files.readString(file);
        assertThat(content).contains("\"baseSalary\":-100.00");
        assertThat(content).contains("\"iban\":\"BAD\"");
        assertThat(content).contains("\"contractType\":\"INVALID\"");
        assertThat(content).contains("\"payrollPeriod\":\"BAD-PERIOD\"");
    }

    @Test
    void sameInputProducesTheSameFile() throws IOException {
        Path first = generator().generate("a.csv", "CSV", 20, 0.3, "2026-12");
        Path second = generator().generate("b.csv", "CSV", 20, 0.3, "2026-12");

        List<String> a = Files.readAllLines(first);
        List<String> b = Files.readAllLines(second);
        assertThat(a).containsExactlyElementsOf(b);
    }

    @Test
    void rejectsAFileNameThatEscapesTheInputDirectory() {
        assertThatThrownBy(() -> generator().generate("../fuera.csv", "CSV", 1, 0.0, "2026-12"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("inválido");
    }
    @Test
    void nullFormatDefaultsToCsv() throws IOException {
        Path file = generator().generate("nulo.csv", null, 1, 0.0, "2026-12");

        assertThat(Files.readAllLines(file)).hasSize(2);
    }

    @Test
    void blankFileNameFallsBackToTheDefaultName() throws IOException {
        Path file = generator().generate("   ", "csv", 2, 0.0, "2026-12");

        assertThat(file.getFileName().toString()).isEqualTo("payroll-2.csv");
    }
}
