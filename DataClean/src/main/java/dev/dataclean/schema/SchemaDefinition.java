package dev.dataclean.schema;

import dev.dataclean.RuleViolation;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

public record SchemaDefinition(Character delimiter, List<Column> columns, Boolean ignoreExtraColumns) {
    private static final Pattern NAME = Pattern.compile("[a-zA-Z][a-zA-Z0-9_-]{0,63}");
    private static final int MAX_POSITION = 10_000;

    public enum Type { STRING, INTEGER, DECIMAL, DATE, BOOLEAN }
    public enum Format { EMAIL }

    /** {@code start} (1-based) and {@code length} locate the value in fixed-width files; both or neither. */
    public record Column(String name, Type type, Boolean required,
                         Integer minLength, Integer maxLength, List<String> allowedValues,
                         BigDecimal min, BigDecimal max, Format format, Boolean unique,
                         String defaultValue, Character inputDecimalSeparator,
                         Integer start, Integer length) {
        public Column(String name, Type type, Boolean required, Integer minLength, Integer maxLength,
                      List<String> allowedValues) {
            this(name, type, required, minLength, maxLength, allowedValues, null, null, null, false, null, null,
                    null, null);
        }

        public Column {
            requireColumnName(name);
            required = Boolean.TRUE.equals(required);
            unique = Boolean.TRUE.equals(unique);
            if (type == null) throw new RuleViolation("Every column needs a type");
            if ((start == null) != (length == null)) {
                throw new RuleViolation("Start and length must be declared together");
            }
            if (start != null && (start < 1 || start > MAX_POSITION)) {
                throw new RuleViolation("Start position must be between 1 and " + MAX_POSITION);
            }
            if (length != null && (length < 1 || length > MAX_POSITION)) {
                throw new RuleViolation("Length must be between 1 and " + MAX_POSITION);
            }
            if (defaultValue != null && (defaultValue.isBlank() || defaultValue.length() > 1000
                    || !defaultValue.equals(defaultValue.strip()) || defaultValue.indexOf(0) >= 0)) {
                throw new RuleViolation("Invalid default value");
            }
            if (inputDecimalSeparator != null && (type != Type.DECIMAL
                    || inputDecimalSeparator != ',' && inputDecimalSeparator != '.')) {
                throw new RuleViolation("Decimal input separator requires a DECIMAL column and comma or dot");
            }
            if (format != null && type != Type.STRING) {
                throw new RuleViolation("Format requires a STRING column");
            }
            if ((min != null || max != null) && type != Type.INTEGER && type != Type.DECIMAL) {
                throw new RuleViolation("Numeric bounds require INTEGER or DECIMAL");
            }
            min = min == null ? null : min.stripTrailingZeros();
            max = max == null ? null : max.stripTrailingZeros();
            if (type == Type.INTEGER && (min != null && min.scale() > 0 || max != null && max.scale() > 0)) {
                throw new RuleViolation("INTEGER bounds must be integers");
            }
            if (min != null && max != null && min.compareTo(max) > 0) {
                throw new RuleViolation("Minimum must not exceed maximum");
            }
            if (minLength != null && (minLength < 0 || minLength > 100_000)
                    || maxLength != null && (maxLength < 0 || maxLength > 100_000)
                    || minLength != null && maxLength != null && minLength > maxLength) {
                throw new RuleViolation("Invalid column length constraints");
            }
            if (allowedValues != null && (allowedValues.size() > 100
                    || allowedValues.stream().anyMatch(value -> value == null || value.isBlank()
                            || value.length() > 1000 || !value.equals(value.strip())))) {
                throw new RuleViolation("Invalid allowed values");
            }
            allowedValues = allowedValues == null ? List.of() : List.copyOf(allowedValues);
        }
    }

    public SchemaDefinition(Character delimiter, List<Column> columns) {
        this(delimiter, columns, false);
    }

    /** When true, file columns that are not in the schema are skipped and reported as a warning instead of failing. */
    public boolean ignoresExtraColumns() {
        return ignoreExtraColumns;
    }

    public SchemaDefinition {
        ignoreExtraColumns = Boolean.TRUE.equals(ignoreExtraColumns);
        delimiter = delimiter == null ? ',' : delimiter;
        if (delimiter != ',' && delimiter != ';' && delimiter != '\t' && delimiter != '|') {
            throw new RuleViolation("Delimiter must be comma, semicolon, tab or pipe");
        }
        if (columns == null || columns.isEmpty() || columns.size() > 100) {
            throw new RuleViolation("A schema requires between 1 and 100 columns");
        }
        Set<String> names = new HashSet<>();
        for (Column column : columns) {
            if (column == null || !names.add(column.name())) {
                throw new RuleViolation("Column names must be unique");
            }
        }
        requireNoOverlap(columns);
        columns = List.copyOf(columns);
    }

    /** Fixed-width positions must not share characters; columns without a position are not compared. */
    private static void requireNoOverlap(List<Column> columns) {
        var placed = columns.stream().filter(column -> column.start() != null).sorted(
                java.util.Comparator.comparingInt(Column::start)).toList();
        for (int index = 1; index < placed.size(); index++) {
            Column previous = placed.get(index - 1);
            Column current = placed.get(index);
            if (previous.start() + previous.length() > current.start()) {
                throw new RuleViolation("Fixed-width columns overlap: " + previous.name() + " and " + current.name());
            }
        }
    }

    /** Column names follow the source files, so they may contain accents and spaces (e.g. "Teléfono móvil"). */
    public static void requireColumnName(String name) {
        if (name == null || name.isBlank() || name.length() > 128 || !name.equals(name.strip())
                || name.chars().anyMatch(Character::isISOControl)) {
            throw new RuleViolation("Column names must have 1 to 128 characters, without outer spaces or control characters");
        }
    }

    public static void requireName(String name) {
        if (name == null || !NAME.matcher(name).matches()) {
            throw new RuleViolation("Names must start with a letter and use up to 64 ASCII letters, digits, underscores or hyphens");
        }
    }
}
