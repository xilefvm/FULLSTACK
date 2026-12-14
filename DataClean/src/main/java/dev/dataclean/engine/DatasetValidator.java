package dev.dataclean.engine;

import dev.dataclean.RuleViolation;

import dev.dataclean.schema.SchemaDefinition;
import dev.dataclean.schema.SchemaDefinition.Column;
import dev.dataclean.schema.SchemaDefinition.CrossRule;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.DuplicateHeaderMode;
import org.springframework.stereotype.Component;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.json.JsonMapper;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Component
public class DatasetValidator {
    private static final Pattern INTEGER = Pattern.compile("[+-]?[0-9]+");
    private static final Pattern DECIMAL = Pattern.compile("[+-]?[0-9]+(?:\\.[0-9]+)?");
    private static final Pattern EMAIL_LOCAL = Pattern.compile("[A-Za-z0-9!#$%&'*+/=?^_`{|}~.-]+");
    private static final Pattern DOMAIN_LABEL = Pattern.compile("[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?");
    private static final byte[] UTF8_BOM = {(byte) 0xef, (byte) 0xbb, (byte) 0xbf};
    private static final ObjectReader JSON_LINES = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY,
                    DeserializationFeature.FAIL_ON_TRAILING_TOKENS, DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .build().reader();

    public record Suggestion(String action, List<String> candidates, Long relatedRow) {}
    public record Issue(long row, int index, String column, String code, Suggestion suggestion) {
        public Issue(long row, int index, String column, String code) {
            this(row, index, column, code, null);
        }
    }
    public record Summary(long totalRows, long invalidRows, List<String> ignoredColumns) {
        public Summary(long totalRows, long invalidRows) {
            this(totalRows, invalidRows, List.of());
        }

        public Summary {
            ignoredColumns = ignoredColumns == null ? List.of() : List.copyOf(ignoredColumns);
        }
    }
    public record ValidatedRecord(long row, boolean valid, Object data) {}

    public static class InvalidDataset extends RuntimeException {
        public InvalidDataset(String message) {
            super(message);
        }
    }

    public Summary validate(byte[] payload, DatasetFormat format, String sheet, SchemaDefinition schema,
                            Consumer<Issue> issues) {
        return validate(payload, format, sheet, schema, issues, null);
    }

    public Summary validate(byte[] payload, DatasetFormat format, String sheet, SchemaDefinition schema,
                            Consumer<Issue> issues, Consumer<ValidatedRecord> records) {
        var rows = new Rows(schema.columns(), schema.ignoresExtraColumns(), schema.rules(), issues, records);
        switch (format) {
            case CSV -> readCsv(payload, schema.delimiter(), rows);
            case JSONL -> readJsonl(payload, rows);
            case JSON -> readJsonArray(payload, rows);
            case XML -> readXml(payload, rows);
            case FIXED_WIDTH -> readFixedWidth(payload, schema.columns(), rows);
            case XLSX -> ExcelRows.read(payload, sheet, rows);
            case XLS -> ExcelRows.readLegacy(payload, sheet, rows);
        }
        return new Summary(rows.total, rows.invalid, List.copyOf(rows.ignored));
    }

    private static int bomOffset(byte[] payload) {
        return Arrays.equals(payload, 0, Math.min(3, payload.length), UTF8_BOM, 0, 3) ? 3 : 0;
    }

    /** Fixed-width files have no header: each column is read from its declared position, in characters. */
    private void readFixedWidth(byte[] payload, List<Column> columns, Rows rows) {
        var byName = new HashMap<String, Column>();
        int width = 0;
        for (Column column : columns) {
            if (column.start() == null) {
                throw new InvalidDataset("Fixed-width format requires a start and length on every column");
            }
            byName.put(column.name(), column);
            width = Math.max(width, column.start() + column.length() - 1);
        }
        final int lineWidth = width;
        for (String line : decodeText(payload).split("\r?\n", -1)) {
            if (line.isBlank()) continue;
            if (line.stripTrailing().length() > lineWidth) {
                rows.columnCount(() -> line);
                continue;
            }
            rows.accept(name -> {
                Column column = byName.get(name);
                int from = Math.min(column.start() - 1, line.length());
                return line.substring(from, Math.min(line.length(), from + column.length()));
            });
        }
    }

    private void readJsonArray(byte[] payload, Rows rows) {
        JsonNode root;
        try {
            root = JSON_LINES.readTree(new ByteArrayInputStream(payload, bomOffset(payload),
                    payload.length - bomOffset(payload)));
        } catch (JacksonException e) {
            throw new InvalidDataset("Malformed JSON array");
        }
        if (root == null || !root.isArray()) throw new InvalidDataset("Expected a JSON array of objects");
        long position = 0;
        for (JsonNode record : root) {
            position++;
            if (!record.isObject()) throw new InvalidDataset("Expected a JSON object at array position " + position);
            acceptJsonObject(record, rows);
        }
    }

    /**
     * XML layout: the root element holds one element per record, and each record holds one element per field.
     * Parsed as a stream, with DTDs and external entities disabled.
     */
    private void readXml(byte[] payload, Rows rows) {
        XMLStreamReader reader = null;
        try {
            var factory = XMLInputFactory.newFactory();
            factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
            factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
            reader = factory.createXMLStreamReader(new ByteArrayInputStream(payload));
            int depth = 0;
            Map<String, String> record = null;
            String field = null;
            StringBuilder text = null;
            while (reader.hasNext()) {
                switch (reader.next()) {
                    case XMLStreamConstants.START_ELEMENT -> {
                        depth++;
                        if (depth == 2) record = new LinkedHashMap<>();
                        else if (depth == 3) {
                            field = reader.getLocalName();
                            text = new StringBuilder();
                        } else if (depth > 3) throw new InvalidDataset("XML records nest more than two levels deep");
                    }
                    case XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA -> {
                        if (text != null) text.append(reader.getText());
                    }
                    case XMLStreamConstants.END_ELEMENT -> {
                        if (depth == 3) {
                            record.put(field, text.toString());
                            field = null;
                            text = null;
                        } else if (depth == 2) {
                            acceptRecord(record, rows);
                            record = null;
                        }
                        depth--;
                    }
                    default -> { }
                }
            }
        } catch (XMLStreamException | IllegalStateException e) {
            throw new InvalidDataset("Malformed XML");
        } finally {
            closeQuietly(reader);
        }
    }

    private static void closeQuietly(XMLStreamReader reader) {
        if (reader == null) return;
        try {
            reader.close();
        } catch (XMLStreamException ignored) {
            // The document has already been read; a failed close does not change the result.
        }
    }

    private void acceptRecord(Map<String, String> record, Rows rows) {
        if (!rows.names.containsAll(record.keySet())) {
            if (!rows.ignoreExtra) {
                rows.columnCount(() -> record);
                return;
            }
            record.keySet().stream().filter(name -> !rows.names.contains(name)).forEach(rows::ignore);
        }
        rows.accept(name -> record.getOrDefault(name, ""), () -> record);
    }

    private static InputStreamReader utf8(byte[] payload) {
        int offset = Arrays.equals(payload, 0, Math.min(3, payload.length), UTF8_BOM, 0, 3) ? 3 : 0;
        return new InputStreamReader(new ByteArrayInputStream(payload, offset, payload.length - offset),
                StandardCharsets.UTF_8.newDecoder());
    }

    private void readCsv(byte[] payload, char delimiter, Rows rows) {
        String text = decodeText(payload);
        var format = csvFormat(detectDelimiter(text, delimiter, rows));
        try (var parser = CSVParser.parse(text, format)) {
            var header = parser.getHeaderNames();
            var positions = rows.header(header);
            for (var record : parser) {
                if (record.stream().allMatch(String::isBlank)) continue;
                if (record.size() != header.size()) rows.columnCount(record::toList);
                else rows.accept(name -> record.get(positions.get(name)));
            }
        } catch (IOException | UncheckedIOException | IllegalArgumentException e) {
            throw new InvalidDataset("Malformed UTF-8 CSV or invalid header");
        }
    }

    private static CSVFormat csvFormat(char delimiter) {
        return CSVFormat.RFC4180.builder()
                .setDelimiter(delimiter)
                .setHeader()
                .setSkipHeaderRecord(true)
                .setIgnoreEmptyLines(true)
                // Excel exports often end the header with a delimiter; empty names are reported (or ignored) later.
                .setAllowMissingColumnNames(true)
                .setDuplicateHeaderMode(DuplicateHeaderMode.ALLOW_EMPTY)
                .get();
    }

    /**
     * Spreadsheet exports often differ from the schema's delimiter (Excel in Spanish locales writes ';').
     * Keep the declared delimiter when its header fits the schema, otherwise switch to the one that does.
     */
    private static char detectDelimiter(String text, char declared, Rows rows) {
        int end = text.indexOf('\n');
        String firstLine = end < 0 ? text : text.substring(0, end);
        if (rows.headerMatches(splitHeader(firstLine, declared))) return declared;
        for (char candidate : new char[]{',', ';', '\t', '|'}) {
            if (candidate != declared && rows.headerMatches(splitHeader(firstLine, candidate))) return candidate;
        }
        // Nothing fits: if the declared delimiter does not split the header at all, use the one that does,
        // so the error lists the file's real column names instead of one merged name.
        if (splitHeader(firstLine, declared).size() > 1) return declared;
        char best = declared;
        int cells = 1;
        for (char candidate : new char[]{',', ';', '\t', '|'}) {
            int size = splitHeader(firstLine, candidate).size();
            if (size > cells) {
                best = candidate;
                cells = size;
            }
        }
        return best;
    }

    private static List<String> splitHeader(String line, char delimiter) {
        try (var parser = CSVParser.parse(line, CSVFormat.RFC4180.builder().setDelimiter(delimiter).get())) {
            var records = parser.getRecords();
            return records.isEmpty() ? List.of() : records.getFirst().toList();
        } catch (IOException | UncheckedIOException | IllegalArgumentException e) {
            return List.of();
        }
    }

    /** UTF-8 (with optional BOM) first; files saved by Excel on Windows are usually Windows-1252. */
    private static String decodeText(byte[] payload) {
        int offset = Arrays.equals(payload, 0, Math.min(3, payload.length), UTF8_BOM, 0, 3) ? 3 : 0;
        var buffer = java.nio.ByteBuffer.wrap(payload, offset, payload.length - offset);
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(buffer).toString();
        } catch (java.nio.charset.CharacterCodingException notUtf8) {
            if (offset == 3) throw new InvalidDataset("Malformed UTF-8 CSV or invalid header");
            try {
                return java.nio.charset.Charset.forName("windows-1252").newDecoder()
                        .decode(java.nio.ByteBuffer.wrap(payload)).toString();
            } catch (java.nio.charset.CharacterCodingException e) {
                throw new InvalidDataset("Malformed UTF-8 CSV or invalid header");
            }
        }
    }

    private void readJsonl(byte[] payload, Rows rows) {
        try (var reader = new BufferedReader(utf8(payload))) {
            String line;
            long number = 0;
            while ((line = reader.readLine()) != null) {
                number++;
                JsonNode record;
                try {
                    record = JSON_LINES.readTree(line);
                    if (record == null || !record.isObject()) {
                        throw new InvalidDataset("Expected a JSON object on line " + number);
                    }
                } catch (JacksonException e) {
                    throw new InvalidDataset("Malformed JSON on line " + number);
                }
                acceptJsonObject(record, rows);
            }
        } catch (IOException e) {
            throw new InvalidDataset("Malformed UTF-8 JSONL");
        }
    }

    private static void acceptJsonObject(JsonNode record, Rows rows) {
        if (!rows.names.containsAll(record.propertyNames())) {
            if (!rows.ignoreExtra) {
                rows.columnCount(() -> record);
                return;
            }
            record.propertyNames().stream().filter(name -> !rows.names.contains(name)).forEach(rows::ignore);
        }
        rows.accept(name -> jsonValue(record.get(name)), () -> record);
    }

    private static String jsonValue(JsonNode value) {
        if (value == null || value.isNull()) return "";
        if (value.isTextual() || value.isBoolean() || value.isIntegralNumber()) return value.asText();
        if (value.isFloatingPointNumber()) {
            var decimal = value.decimalValue().stripTrailingZeros();
            if (Math.abs((long) decimal.scale()) <= 10_000) return decimal.toPlainString();
        }
        return null;
    }

    static final class Rows {
        private final List<Column> columns;
        private final Set<String> names;
        private final boolean ignoreExtra;
        private final List<CrossRule> rules;
        private final Map<String, Column> byName = new HashMap<>();
        /** File columns skipped because the schema allows extra columns; capped to keep the run summary small. */
        private final Set<String> ignored = new java.util.LinkedHashSet<>();
        private final Consumer<Issue> issues;
        private final Consumer<ValidatedRecord> records;
        private final Map<String, Map<String, Long>> seen = new HashMap<>();
        private long total;
        private long invalid;

        Rows(List<Column> columns, boolean ignoreExtra, List<CrossRule> rules, Consumer<Issue> issues,
             Consumer<ValidatedRecord> records) {
            this.columns = columns;
            this.ignoreExtra = ignoreExtra;
            this.rules = rules;
            this.issues = issues;
            this.records = records;
            names = columns.stream().map(Column::name).collect(Collectors.toSet());
            for (Column column : columns) {
                byName.put(column.name(), column);
                if (column.unique()) seen.put(column.name(), new HashMap<>());
            }
        }

        Map<String, Integer> header(List<String> header) {
            Map<String, Integer> positions = new HashMap<>();
            var unexpected = new java.util.ArrayList<String>();
            for (int index = 0; index < header.size(); index++) {
                String cell = header.get(index) == null ? "" : header.get(index).strip();
                String name = resolve(cell);
                if (name == null && ignoreExtra) ignore(cell);
                else if (name == null || positions.putIfAbsent(name, index) != null) unexpected.add(cell);
            }
            var missing = columns.stream().map(Column::name).filter(name -> !positions.containsKey(name)).toList();
            if (!missing.isEmpty() || !unexpected.isEmpty()) {
                var message = new StringBuilder("Header does not match the schema.");
                if (!missing.isEmpty()) message.append(" Missing columns: ").append(list(missing)).append('.');
                if (!unexpected.isEmpty()) message.append(" Unexpected columns: ").append(list(unexpected)).append('.');
                throw new InvalidDataset(message.toString());
            }
            return positions;
        }

        boolean headerMatches(List<String> header) {
            if (ignoreExtra ? header.size() < names.size() : header.size() != names.size()) return false;
            var found = new HashSet<String>();
            for (String raw : header) {
                String name = resolve(raw);
                if (name == null && ignoreExtra) continue;
                if (name == null || !found.add(name)) return false;
            }
            return found.size() == names.size();
        }

        void ignore(String name) {
            if (ignored.size() < 100) ignored.add(name.isEmpty() ? "(vacía)" : name);
        }

        /** Header cells match a column ignoring outer spaces and, when unambiguous, letter case. */
        private String resolve(String raw) {
            if (raw == null) return null;
            String value = raw.strip();
            if (names.contains(value)) return value;
            var matches = names.stream().filter(name -> name.equalsIgnoreCase(value)).toList();
            return matches.size() == 1 ? matches.getFirst() : null;
        }

        private static String list(List<String> values) {
            String shown = values.stream().limit(10).map(value -> value.isEmpty() ? "(vacía)" : value)
                    .collect(Collectors.joining(", "));
            return values.size() > 10 ? shown + " (+" + (values.size() - 10) + ")" : shown;
        }

        void columnCount(Supplier<Object> data) {
            issues.accept(new Issue(++total, 0, "", "COLUMN_COUNT"));
            invalid++;
            if (records != null) records.accept(new ValidatedRecord(total, false, data.get()));
        }

        /**
         * Checks one rule on the row. The rule is skipped when one of its cells is empty or already failed its own
         * column rule, so every problem is reported once, where it starts.
         */
        private Issue crossRuleViolation(CrossRule rule, Map<String, String> clean, Set<String> failed, int index) {
            if ("ORDER".equals(rule.type())) {
                if (!usable(rule.before(), clean, failed) || !usable(rule.after(), clean, failed)) return null;
                int order = compare(byName.get(rule.before()), clean.get(rule.before()), clean.get(rule.after()));
                return order > 0 ? new Issue(total, index, rule.after(), "ORDER_VIOLATED", null) : null;
            }
            if (!usable(rule.total(), clean, failed)) return null;
            BigDecimal sum = BigDecimal.ZERO;
            for (String part : rule.parts()) {
                if (!usable(part, clean, failed)) return null;
                sum = sum.add(new BigDecimal(clean.get(part)));
            }
            return new BigDecimal(clean.get(rule.total())).compareTo(sum) != 0
                    ? new Issue(total, index, rule.total(), "SUM_MISMATCH", null) : null;
        }

        private static boolean usable(String column, Map<String, String> clean, Set<String> failed) {
            return column != null && !failed.contains(column) && !clean.getOrDefault(column, "").isEmpty();
        }

        private int compare(Column column, String left, String right) {
            if (column.type() == SchemaDefinition.Type.DATE) return LocalDate.parse(left).compareTo(LocalDate.parse(right));
            return new BigDecimal(left).compareTo(new BigDecimal(right));
        }

        void accept(Function<String, String> values) {
            accept(values, null);
        }

        void accept(Function<String, String> values, Supplier<Object> original) {
            total++;
            int index = 0;
            Map<String, String> data = records == null ? null : new LinkedHashMap<>();
            Map<String, String> clean = new HashMap<>();
            Set<String> failed = new HashSet<>();
            for (Column column : columns) {
                String raw = values.apply(column.name());
                String value = raw == null ? "" : raw.strip();
                String code = raw == null ? "TYPE" : failure(value, column);
                Long firstRow = code == null && column.unique() && !value.isEmpty()
                        ? seen.get(column.name()).putIfAbsent(value, total) : null;
                if (firstRow != null) {
                    code = "DUPLICATE";
                }
                if (code != null) issues.accept(new Issue(total, index++, column.name(), code,
                        suggest(code, raw == null ? null : value, column, firstRow)));
                if (code != null) failed.add(column.name());
                clean.put(column.name(), value);
                if (data != null) data.put(column.name(), raw == null ? null : value);
            }
            for (CrossRule rule : rules) {
                Issue violation = crossRuleViolation(rule, clean, failed, index);
                if (violation != null) {
                    issues.accept(violation);
                    index++;
                }
            }
            if (index != 0) invalid++;
            if (records != null) records.accept(new ValidatedRecord(total, index == 0,
                    index != 0 && original != null ? original.get() : data));
        }
    }

    public void validateDefaults(SchemaDefinition schema) {
        for (var column : schema.columns()) {
            if (column.defaultValue() != null && failure(column.defaultValue(), column) != null) {
                throw new RuleViolation("Default value fails rules for column " + column.name());
            }
        }
    }

    private static Suggestion suggest(String code, String value, Column column, Long firstRow) {
        if (firstRow != null) return new Suggestion("REVIEW_DUPLICATE", List.of(), firstRow);
        if (value == null) return null;
        if (code.equals("REQUIRED")) return proposal(column.defaultValue(), column);
        if (code.equals("NOT_ALLOWED")) {
            var matches = column.allowedValues().stream().distinct()
                    .filter(candidate -> candidate.equalsIgnoreCase(value)).toList();
            if (matches.size() == 1) return proposal(matches.getFirst(), column);
        }
        if (!code.equals("TYPE") || value.length() > 1000) return null;
        if (Character.valueOf(',').equals(column.inputDecimalSeparator())
                && value.matches("[+-]?[0-9]+,[0-9]+")) {
            return proposal(value.replace(',', '.'), column);
        }
        if (column.type() == SchemaDefinition.Type.DATE && value.matches("[0-9]{2}/[0-9]{2}/[0-9]{4}")) {
            String year = value.substring(6);
            String first = value.substring(0, 2);
            String second = value.substring(3, 5);
            var dates = java.util.stream.Stream.of(year + "-" + second + "-" + first,
                    year + "-" + first + "-" + second).distinct().filter(DatasetValidator::isDate).toList();
            if (!dates.isEmpty()) return new Suggestion("CONFIRM_DATE_FORMAT",
                    dates.stream().filter(date -> failure(date, column) == null).toList(), null);
        }
        return null;
    }

    private static Suggestion proposal(String candidate, Column column) {
        if (candidate == null || failure(candidate, column) != null) return null;
        return new Suggestion(column.unique() ? "REVIEW_UNIQUENESS" : "REPLACE", List.of(candidate), null);
    }

    private static String failure(String value, Column column) {
        if (value.isEmpty()) return column.required() ? "REQUIRED" : null;
        if (!matchesType(value, column.type())) return "TYPE";
        int length = value.codePointCount(0, value.length());
        if (column.minLength() != null && length < column.minLength()) return "MIN_LENGTH";
        if (column.maxLength() != null && length > column.maxLength()) return "MAX_LENGTH";
        if (!column.allowedValues().isEmpty() && !column.allowedValues().contains(value)) return "NOT_ALLOWED";
        if (column.format() == SchemaDefinition.Format.EMAIL && !isEmail(value)) return "FORMAT";
        if (column.min() != null || column.max() != null) {
            var number = new BigDecimal(value);
            if (column.min() != null && number.compareTo(column.min()) < 0) return "MIN";
            if (column.max() != null && number.compareTo(column.max()) > 0) return "MAX";
        }
        return null;
    }

    private static boolean isEmail(String value) {
        int at = value.indexOf('@');
        if (value.length() > 254 || at < 1 || at > 64) return false;
        String local = value.substring(0, at);
        if (local.startsWith(".") || local.endsWith(".") || local.contains("..")
                || !EMAIL_LOCAL.matcher(local).matches()) return false;
        String[] labels = value.substring(at + 1).split("\\.", -1);
        return labels.length > 1 && Arrays.stream(labels).allMatch(label -> DOMAIN_LABEL.matcher(label).matches());
    }

    private static boolean matchesType(String value, SchemaDefinition.Type type) {
        return switch (type) {
            case STRING -> true;
            case INTEGER -> INTEGER.matcher(value).matches();
            case DECIMAL -> DECIMAL.matcher(value).matches();
            case DATE -> isDate(value);
            case BOOLEAN -> value.equals("true") || value.equals("false");
        };
    }

    private static boolean isDate(String value) {
        try {
            LocalDate.parse(value);
            return true;
        } catch (DateTimeParseException e) {
            return false;
        }
    }
}
