package dev.dataclean.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.dataclean.engine.DatasetValidator.InvalidDataset;
import dev.dataclean.engine.DatasetValidator.Issue;
import dev.dataclean.schema.SchemaDefinition;
import dev.dataclean.schema.SchemaDefinition.Column;
import dev.dataclean.schema.SchemaDefinition.Type;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.junit.jupiter.api.Test;

class InputFormatsTest {
    private final DatasetValidator validator = new DatasetValidator();

    private static Column column(String name, Type type, boolean required, int start, int length) {
        return new Column(name, type, required, null, null, null, null, null, null, false, null, null, start, length);
    }

    private static Column plain(String name, Type type, boolean required) {
        return new Column(name, type, required, null, null, null);
    }

    private List<Issue> validate(byte[] payload, DatasetFormat format, SchemaDefinition schema) {
        var issues = new ArrayList<Issue>();
        validator.validate(payload, format, null, schema, issues::add);
        return issues;
    }

    private static byte[] utf8(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void readsPipeDelimitedCsv() {
        var schema = new SchemaDefinition('|', List.of(plain("id", Type.INTEGER, true), plain("title", Type.STRING, true)));
        var issues = new ArrayList<Issue>();
        var summary = validator.validate(utf8("id|title\n1|Ana\nx|Luis\n"), DatasetFormat.CSV, null, schema, issues::add);
        assertThat(summary.totalRows()).isEqualTo(2);
        assertThat(issues).containsExactly(new Issue(2, 0, "id", "TYPE"));
    }

    @Test
    void readsFixedWidthRecordsFromDeclaredPositions() {
        var schema = new SchemaDefinition(',', List.of(
                column("dni", Type.STRING, true, 1, 9),
                column("nombre", Type.STRING, true, 10, 40),
                column("importe", Type.DECIMAL, true, 50, 11)));
        String line1 = "12345678A" + pad("ANA LOPEZ", 40) + pad("1250.50", 11);
        String line2 = "87654321B" + pad("LUIS PEREZ", 40) + pad("12O.00", 11);
        String payload = line1 + "\n" + line2 + "\n\n";

        var issues = validate(utf8(payload), DatasetFormat.FIXED_WIDTH, schema);

        assertThat(issues).containsExactly(new Issue(2, 0, "importe", "TYPE"));
    }

    @Test
    void reportsFixedWidthLinesWithTextBeyondTheLayout() {
        var schema = new SchemaDefinition(',', List.of(column("codigo", Type.STRING, true, 1, 3)));
        var issues = validate(utf8("ABC\nDEFGHI\n"), DatasetFormat.FIXED_WIDTH, schema);
        assertThat(issues).containsExactly(new Issue(2, 0, "", "COLUMN_COUNT"));
    }

    @Test
    void fixedWidthNeedsAPositionForEveryColumn() {
        var schema = new SchemaDefinition(',', List.of(plain("id", Type.INTEGER, true)));
        assertThatThrownBy(() -> validate(utf8("1\n"), DatasetFormat.FIXED_WIDTH, schema))
                .isInstanceOf(InvalidDataset.class)
                .hasMessage("Fixed-width format requires a start and length on every column");
    }

    @Test
    void readsXmlRecordsAndReportsUnknownFields() {
        var schema = new SchemaDefinition(',', List.of(plain("id", Type.INTEGER, true), plain("name", Type.STRING, true)));
        String xml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <rows>
                  <row><id>1</id><name>Ana &amp; Co</name></row>
                  <row><id>x</id><name>Luis</name></row>
                  <row><id>3</id><name>Eva</name><extra>1</extra></row>
                </rows>
                """;

        var issues = new ArrayList<Issue>();
        var summary = validator.validate(utf8(xml), DatasetFormat.XML, null, schema, issues::add);

        assertThat(summary.totalRows()).isEqualTo(3);
        assertThat(issues).containsExactly(new Issue(2, 0, "id", "TYPE"), new Issue(3, 0, "", "COLUMN_COUNT"));
    }

    @Test
    void xmlMissingFieldsAreEmptyValues() {
        var schema = new SchemaDefinition(',', List.of(plain("id", Type.INTEGER, true), plain("name", Type.STRING, true)));
        var issues = validate(utf8("<rows><row><id>1</id></row></rows>"), DatasetFormat.XML, schema);
        assertThat(issues).containsExactly(new Issue(1, 0, "name", "REQUIRED"));
    }

    @Test
    void xmlDoesNotExpandEntityDeclarations() {
        var schema = new SchemaDefinition(',', List.of(plain("id", Type.STRING, true)));
        String xxe = """
                <?xml version="1.0"?>
                <!DOCTYPE rows [<!ENTITY secret "LEAKED">]>
                <rows><row><id>&secret;</id></row></rows>
                """;
        assertThatThrownBy(() -> validate(utf8(xxe), DatasetFormat.XML, schema))
                .isInstanceOf(InvalidDataset.class)
                .hasMessage("Malformed XML");
    }

    @Test
    void xmlRejectsRecordsNestedTooDeep() {
        var schema = new SchemaDefinition(',', List.of(plain("id", Type.STRING, false)));
        assertThatThrownBy(() -> validate(utf8("<rows><row><id><deep>1</deep></id></row></rows>"),
                DatasetFormat.XML, schema))
                .isInstanceOf(InvalidDataset.class)
                .hasMessage("XML records nest more than two levels deep");
    }

    @Test
    void readsJsonArrayOfObjects() {
        var schema = new SchemaDefinition(',', List.of(plain("id", Type.INTEGER, true), plain("name", Type.STRING, true)));
        var issues = new ArrayList<Issue>();
        var summary = validator.validate(utf8("[{\"id\":1,\"name\":\"Ana\"},{\"id\":\"x\",\"name\":\"Luis\"}]"),
                DatasetFormat.JSON, null, schema, issues::add);
        assertThat(summary.totalRows()).isEqualTo(2);
        assertThat(issues).containsExactly(new Issue(2, 0, "id", "TYPE"));
    }

    @Test
    void jsonArrayMustBeAnArrayOfObjects() {
        var schema = new SchemaDefinition(',', List.of(plain("id", Type.INTEGER, true)));
        assertThatThrownBy(() -> validate(utf8("{\"id\":1}"), DatasetFormat.JSON, schema))
                .isInstanceOf(InvalidDataset.class)
                .hasMessage("Expected a JSON array of objects");
        assertThatThrownBy(() -> validate(utf8("[1]"), DatasetFormat.JSON, schema))
                .isInstanceOf(InvalidDataset.class)
                .hasMessage("Expected a JSON object at array position 1");
    }

    @Test
    void readsLegacyXlsWorkbooks() throws Exception {
        byte[] xls;
        try (var workbook = new HSSFWorkbook(); var out = new ByteArrayOutputStream()) {
            var sheet = workbook.createSheet("Clientes");
            var header = sheet.createRow(0);
            header.createCell(0).setCellValue("id");
            header.createCell(1).setCellValue("name");
            var first = sheet.createRow(1);
            first.createCell(0).setCellValue(1);
            first.createCell(1).setCellValue("Ana");
            var second = sheet.createRow(2);
            second.createCell(0).setCellValue("x");
            second.createCell(1).setCellValue("Luis");
            workbook.write(out);
            xls = out.toByteArray();
        }
        var schema = new SchemaDefinition(',', List.of(plain("id", Type.INTEGER, true), plain("name", Type.STRING, true)));

        var issues = new ArrayList<Issue>();
        var summary = validator.validate(xls, DatasetFormat.XLS, "Clientes", schema, issues::add);

        assertThat(summary.totalRows()).isEqualTo(2);
        assertThat(issues).containsExactly(new Issue(2, 0, "id", "TYPE"));
    }

    @Test
    void rejectsBytesThatAreNotAnXlsWorkbook() {
        var schema = new SchemaDefinition(',', List.of(plain("id", Type.STRING, true)));
        assertThatThrownBy(() -> validate(utf8("id\n1\n"), DatasetFormat.XLS, schema))
                .isInstanceOf(InvalidDataset.class)
                .hasMessage("Malformed or unsupported XLS workbook");
    }

    private static String pad(String value, int width) {
        return String.format("%-" + width + "s", value).substring(0, width);
    }
}
