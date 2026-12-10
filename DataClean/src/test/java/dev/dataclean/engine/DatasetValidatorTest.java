package dev.dataclean.engine;

import dev.dataclean.engine.DatasetValidator.InvalidDataset;
import dev.dataclean.engine.DatasetValidator.Issue;
import dev.dataclean.schema.SchemaDefinition;
import dev.dataclean.schema.SchemaDefinition.Column;
import dev.dataclean.schema.SchemaDefinition.Type;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DatasetValidatorTest {
    private final DatasetValidator validator = new DatasetValidator();

    @Test
    void validatesReorderedHeadersAndCountsLogicalRecordsWithEmbeddedNewlines() {
        var schema = new SchemaDefinition(';', List.of(
                new Column("id", Type.INTEGER, true, null, null, null),
                new Column("title", Type.STRING, true, 2, 20, null)));
        var input = "\ufefftitle;id\r\n\"two\nlines\";1\r\n;x\r\nonly_one\r\n";
        var issues = new ArrayList<Issue>();
        var summary = validator.validate(input.getBytes(StandardCharsets.UTF_8), DatasetFormat.CSV, null, schema, issues::add);
        assertThat(summary).isEqualTo(new DatasetValidator.Summary(3, 2));
        assertThat(issues).containsExactly(new Issue(2, 0, "id", "TYPE"),
                new Issue(2, 1, "title", "REQUIRED"), new Issue(3, 0, "", "COLUMN_COUNT"));
    }

    @Test
    void rejectsDuplicateHeadersAndMalformedUtf8() {
        var schema = new SchemaDefinition(',', List.of(new Column("id", Type.STRING, true, null, null, null)));
        assertThatThrownBy(() -> validator.validate("id,id\na,b\n".getBytes(StandardCharsets.UTF_8),
                DatasetFormat.CSV, null, schema, issue -> {})).isInstanceOf(InvalidDataset.class);
        // 0x81 is undefined in both UTF-8 (as a lead byte) and Windows-1252.
        byte[] invalid = {'i', 'd', '\n', (byte) 0x81, '('};
        assertThatThrownBy(() -> validator.validate(invalid, DatasetFormat.CSV, null, schema, issue -> {})).isInstanceOf(InvalidDataset.class);
    }

    @Test
    void acceptsSpreadsheetExportsFromSpanishExcel() {
        var schema = new SchemaDefinition(',', List.of(
                new Column("id", Type.INTEGER, true, null, null, null),
                new Column("nombre", Type.STRING, true, null, null, null)));
        byte[] windows1252 = "ID ; Nombre\r\n1;José\r\n;;\r\n\r\n2;Núñez\r\n".getBytes(java.nio.charset.Charset.forName("windows-1252"));
        var issues = new ArrayList<Issue>();
        var rows = new ArrayList<DatasetValidator.ValidatedRecord>();
        var summary = validator.validate(windows1252, DatasetFormat.CSV, null, schema, issues::add, rows::add);
        assertThat(summary).isEqualTo(new DatasetValidator.Summary(2, 0));
        assertThat(issues).isEmpty();
        assertThat(rows.get(1).data()).isEqualTo(java.util.Map.of("id", "2", "nombre", "Núñez"));
    }

    @Test
    void namesMissingAndUnexpectedHeaderColumns() {
        var schema = new SchemaDefinition(',', List.of(
                new Column("id", Type.INTEGER, true, null, null, null),
                new Column("name", Type.STRING, true, null, null, null)));
        assertThatThrownBy(() -> validator.validate("id,email\n1,a@b.es\n".getBytes(StandardCharsets.UTF_8),
                DatasetFormat.CSV, null, schema, issue -> {}))
                .isInstanceOf(InvalidDataset.class)
                .hasMessage("Header does not match the schema. Missing columns: name. Unexpected columns: email.");
    }

    private static SchemaDefinition idAndName(boolean ignoreExtra) {
        return new SchemaDefinition(',', List.of(
                new Column("id", Type.INTEGER, true, null, null, null),
                new Column("name", Type.STRING, true, null, null, null)), ignoreExtra);
    }

    @Test
    void ignoresExtraCsvColumnsOnlyWhenTheSchemaAllowsIt() {
        byte[] csv = "email,id,name,\nx@y.es,1,Ana,\n,2,Luis,\n".getBytes(StandardCharsets.UTF_8);
        var rows = new ArrayList<DatasetValidator.ValidatedRecord>();
        var summary = validator.validate(csv, DatasetFormat.CSV, null, idAndName(true), issue -> {}, rows::add);
        assertThat(summary).isEqualTo(new DatasetValidator.Summary(2, 0, List.of("email", "(vacía)")));
        assertThat(rows.getFirst().data()).isEqualTo(java.util.Map.of("id", "1", "name", "Ana"));
        assertThatThrownBy(() -> validator.validate(csv, DatasetFormat.CSV, null, idAndName(false), issue -> {}))
                .isInstanceOf(InvalidDataset.class).hasMessageContaining("Unexpected columns: email");
        // Required schema columns must still be present.
        assertThatThrownBy(() -> validator.validate("id,email\n1,a\n".getBytes(StandardCharsets.UTF_8),
                DatasetFormat.CSV, null, idAndName(true), issue -> {}))
                .isInstanceOf(InvalidDataset.class).hasMessage("Header does not match the schema. Missing columns: name.");
    }

    @Test
    void ignoresExtraJsonlPropertiesOnlyWhenTheSchemaAllowsIt() {
        byte[] jsonl = "{\"id\":1,\"name\":\"Ana\",\"city\":\"Vic\"}\n{\"id\":2,\"name\":\"Luis\"}\n"
                .getBytes(StandardCharsets.UTF_8);
        var lenient = new ArrayList<Issue>();
        assertThat(validator.validate(jsonl, DatasetFormat.JSONL, null, idAndName(true), lenient::add))
                .isEqualTo(new DatasetValidator.Summary(2, 0, List.of("city")));
        assertThat(lenient).isEmpty();
        var strict = new ArrayList<Issue>();
        assertThat(validator.validate(jsonl, DatasetFormat.JSONL, null, idAndName(false), strict::add))
                .isEqualTo(new DatasetValidator.Summary(2, 1));
        assertThat(strict).containsExactly(new Issue(1, 0, "", "COLUMN_COUNT"));
    }

    @Test
    void ignoresExtraExcelColumnsOnlyWhenTheSchemaAllowsIt() throws Exception {
        byte[] xlsx;
        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(); var out = new java.io.ByteArrayOutputStream()) {
            var sheet = workbook.createSheet("Datos");
            var header = sheet.createRow(0);
            header.createCell(0).setCellValue("Notas");
            header.createCell(1).setCellValue("ID");
            header.createCell(2).setCellValue("name");
            var row = sheet.createRow(1);
            row.createCell(0).setCellValue("ok");
            row.createCell(1).setCellValue(7);
            row.createCell(2).setCellValue("Ana");
            workbook.write(out);
            xlsx = out.toByteArray();
        }
        assertThat(validator.validate(xlsx, DatasetFormat.XLSX, null, idAndName(true), issue -> {}))
                .isEqualTo(new DatasetValidator.Summary(1, 0, List.of("Notas")));
        assertThatThrownBy(() -> validator.validate(xlsx, DatasetFormat.XLSX, null, idAndName(false), issue -> {}))
                .isInstanceOf(InvalidDataset.class).hasMessageContaining("Unexpected columns: Notas");
    }
}
