package com.nominarix.batch.reader;

import tools.jackson.databind.json.JsonMapper;
import com.nominarix.domain.model.PayrollInputRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.infrastructure.item.ExecutionContext;
import org.springframework.batch.infrastructure.item.ItemStreamReader;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Pruebas de la factoría de lectores en streaming para CSV y JSON.
 *
 * <p>Se abre cada lector sobre un fichero temporal real y se leen sus registros, de modo que se
 * verifican el mapeo de campos, los importes y el número de línea.</p>
 */
class PayrollItemReaderFactoryTest {

    @TempDir
    Path dir;

    private final PayrollItemReaderFactory factory = new PayrollItemReaderFactory(new JsonMapper());

    /** Lee todos los registros del lector y lo cierra. */
    private static java.util.List<PayrollInputRecord> readAll(ItemStreamReader<PayrollInputRecord> reader) throws Exception {
        reader.open(new ExecutionContext());
        java.util.List<PayrollInputRecord> out = new java.util.ArrayList<>();
        PayrollInputRecord r;
        while ((r = reader.read()) != null) {
            out.add(r);
        }
        reader.close();
        return out;
    }

    private static final String CSV_HEADER =
            "employeeId,taxId,fullName,payrollPeriod,contractType,iban,baseSalary,overtimePay,bonuses,currency\n";

    @Test
    void readsCsvRowsWithTypedAmountsAndLineNumbers() throws Exception {
        Path csv = dir.resolve("nominas.csv");
        Files.writeString(csv, CSV_HEADER
                + "EMP001,12345678A,Carlos Ruiz,2026-12,INDEFINIDO,ES9121000418450200051332,2500.00,100.50,,EUR\n"
                + "EMP002,87654321B,Laura Gomez,2026-12,TEMPORAL,ES9121000418450200051333,1800,0,200,EUR\n");

        var records = readAll(factory.createReader(csv.toString(), "CSV"));

        assertThat(records).hasSize(2);
        assertThat(records.get(0).lineNumber()).isEqualTo(2L);
        assertThat(records.get(0).employeeId()).isEqualTo("EMP001");
        assertThat(records.get(0).baseSalary()).isEqualByComparingTo("2500.00");
        assertThat(records.get(0).overtimePay()).isEqualByComparingTo("100.50");
        assertThat(records.get(0).bonuses()).isNull();
        assertThat(records.get(1).lineNumber()).isEqualTo(3L);
        assertThat(records.get(1).bonuses()).isEqualByComparingTo(new BigDecimal("200"));
    }

    @Test
    void preservesPhysicalLineNumberAfterAParseError() throws Exception {
        Path csv = dir.resolve("with-error.csv");
        Files.writeString(csv, CSV_HEADER + "incorrect,row\n"
                + "EMP001,12345678A,Carlos Ruiz,2026-12,INDEFINIDO,ES9121000418450200051332,2500.00,0,0,EUR\n");

        var reader = factory.createReader(csv.toString(), "CSV");
        reader.open(new ExecutionContext());
        try {
            assertThatThrownBy(reader::read)
                    .isInstanceOf(org.springframework.batch.infrastructure.item.file.FlatFileParseException.class);
            assertThat(reader.read().lineNumber()).isEqualTo(3L);
        } finally {
            reader.close();
        }
    }

    @Test
    void readsJsonRecordsWhenFormatIsInferredFromExtension() throws Exception {
        Path json = dir.resolve("nominas.json");
        Files.writeString(json, """
                [
                  {"employeeId":"EMP001","taxId":"12345678A","fullName":"Carlos Ruiz","payrollPeriod":"2026-12",
                   "contractType":"INDEFINIDO","iban":"ES9121000418450200051332","baseSalary":2500.00,
                   "overtimePay":0,"bonuses":0,"currency":"EUR"}
                ]
                """);

        var records = readAll(factory.createReader(json.toString(), null));

        assertThat(records).hasSize(1);
        assertThat(records.get(0).employeeId()).isEqualTo("EMP001");
        assertThat(records.get(0).baseSalary()).isEqualByComparingTo("2500.00");
    }

    @Test
    void readsJsonWhenFormatIsExplicit() throws Exception {
        Path json = dir.resolve("explicito.txt");
        Files.writeString(json, "[]");

        assertThat(readAll(factory.createReader(json.toString(), "json"))).isEmpty();
    }

    @Test
    void infersCsvForAnyNonJsonExtensionWhenFormatIsBlank() throws Exception {
        Path csv = dir.resolve("sin-extension");
        Files.writeString(csv, CSV_HEADER);

        assertThat(readAll(factory.createReader(csv.toString(), " "))).isEmpty();
    }

    @Test
    void rejectsAnUnsupportedFormat() {
        Path file = dir.resolve("datos.xml");

        assertThatThrownBy(() -> factory.createReader(file.toString(), "XML"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("XML");
    }

    @Test
    void mapperFailsWhenAJsonFieldHasTheWrongType() throws IOException {
        Path json = dir.resolve("roto.json");
        Files.writeString(json, "[{\"employeeId\":\"EMP001\",\"baseSalary\":\"no-es-numero\"}]");

        assertThatThrownBy(() -> readAll(factory.createReader(json.toString(), "JSON")))
                .isInstanceOf(Exception.class);
    }
    @Test
    void blankAmountsAreReadAsNull() throws Exception {
        Path csv = dir.resolve("blancos.csv");
        Files.writeString(csv, CSV_HEADER + "EMP001,12345678A,Carlos Ruiz,2026-12,INDEFINIDO,ES9121000418450200051332,2500.00,   ,,EUR\n");

        var records = readAll(factory.createReader(csv.toString(), "CSV"));

        assertThat(records.get(0).overtimePay()).isNull();
    }
}
