package com.nominarix.batch.reader;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;
import com.nominarix.domain.model.PayrollInputRecord;
import org.springframework.batch.infrastructure.item.ItemStreamReader;
import org.springframework.batch.infrastructure.item.file.FlatFileItemReader;
import org.springframework.batch.infrastructure.item.file.builder.FlatFileItemReaderBuilder;
import org.springframework.batch.infrastructure.item.file.transform.DelimitedLineTokenizer;
import org.springframework.batch.infrastructure.item.file.transform.FieldSet;
import org.springframework.batch.infrastructure.item.json.JacksonJsonObjectReader;
import org.springframework.batch.infrastructure.item.json.builder.JsonItemReaderBuilder;
import org.springframework.batch.infrastructure.item.support.builder.SynchronizedItemStreamReaderBuilder;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Factoría de lectores en <em>streaming</em> para ficheros masivos CSV y JSON.
 *
 * <p><b>Por qué streaming:</b> Tanto {@link FlatFileItemReader} como {@code JsonItemReader}
 * leen registro a registro desde disco sin cargar el fichero completo en memoria heap,
 * permitiendo procesar +100.000 nóminas con consumo de memoria constante.</p>
 */
@Component
public class PayrollItemReaderFactory {

    private final JsonMapper objectMapper;

    public PayrollItemReaderFactory(JsonMapper objectMapper) {
        this.objectMapper = objectMapper.rebuild()
                .disable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .build();
    }

    /**
     * Crea el {@link ItemStreamReader} adecuado según el formato indicado o la extensión del fichero.
     *
     * @param filePath Ruta al fichero CSV o JSON.
     * @param format   Formato explícito ({@code CSV} o {@code JSON}); si es vacío, se infiere de la extensión.
     * @return Lector en streaming listo para ser abierto por Spring Batch.
     * @throws IllegalArgumentException si el formato no está soportado.
     */
    public ItemStreamReader<PayrollInputRecord> createReader(String filePath, String format) {
        Resource resource = new FileSystemResource(Path.of(filePath));
        String resolvedFormat = (format == null || format.isBlank())
                ? (filePath.toLowerCase().endsWith(".json") ? "JSON" : "CSV")
                : format.trim().toUpperCase();

        ItemStreamReader<PayrollInputRecord> delegate = switch (resolvedFormat) {
            case "JSON" -> createJsonReader(resource);
            case "CSV" -> createCsvReader(resource);
            default -> throw new IllegalArgumentException("Formato de entrada no soportado: " + resolvedFormat);
        };
        // Envuelve el reader para garantizar thread-safety en modo PARALLEL.
        return new SynchronizedItemStreamReaderBuilder<PayrollInputRecord>()
                .delegate(delegate)
                .build();
    }

    private FlatFileItemReader<PayrollInputRecord> createCsvReader(Resource resource) {
        // La línea 1 es la cabecera CSV; los datos empiezan en la línea 2.
        DelimitedLineTokenizer tokenizer = new DelimitedLineTokenizer();
        tokenizer.setNames("employeeId", "taxId", "fullName", "payrollPeriod", "contractType",
                "iban", "baseSalary", "overtimePay", "bonuses", "currency");
        return new FlatFileItemReaderBuilder<PayrollInputRecord>()
                .name("payrollCsvReader")
                .resource(resource)
                .linesToSkip(1)
                .lineMapper((line, lineNumber) -> mapCsvRecord(tokenizer.tokenize(line), lineNumber))
                .build();
    }

    private ItemStreamReader<PayrollInputRecord> createJsonReader(Resource resource) {
        JacksonJsonObjectReader<PayrollInputRecord> jsonObjectReader =
                new JacksonJsonObjectReader<>(PayrollInputRecord.class);
        jsonObjectReader.setMapper(objectMapper);

        return new JsonItemReaderBuilder<PayrollInputRecord>()
                .name("payrollJsonReader")
                .jsonObjectReader(jsonObjectReader)
                .resource(resource)
                .build();
    }

    /**
     * Mapea cada fila CSV a {@link PayrollInputRecord} conservando el número de línea exacto.
     */
    private static PayrollInputRecord mapCsvRecord(FieldSet fs, int lineNumber) {
        return new PayrollInputRecord(
                (long) lineNumber,
                fs.readString("employeeId"),
                fs.readString("taxId"),
                fs.readString("fullName"),
                fs.readString("payrollPeriod"),
                fs.readString("contractType"),
                fs.readString("iban"),
                parseDecimal(fs.readString("baseSalary")),
                parseDecimal(fs.readString("overtimePay")),
                parseDecimal(fs.readString("bonuses")),
                fs.readString("currency")
        );
    }

    private static BigDecimal parseDecimal(String raw) {
        if (Objects.toString(raw, "").isBlank()) {
            return null;
        }
        return new BigDecimal(raw.trim());
    }
}
