package com.nominarix.batch.reader;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nominarix.domain.model.PayrollInputRecord;
import org.springframework.batch.item.ItemStreamReader;
import org.springframework.batch.item.file.FlatFileItemReader;
import org.springframework.batch.item.file.builder.FlatFileItemReaderBuilder;
import org.springframework.batch.item.file.mapping.FieldSetMapper;
import org.springframework.batch.item.file.transform.FieldSet;
import org.springframework.batch.item.json.JacksonJsonObjectReader;
import org.springframework.batch.item.json.builder.JsonItemReaderBuilder;
import org.springframework.batch.item.support.builder.SynchronizedItemStreamReaderBuilder;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Factoría de lectores en <em>streaming</em> para ficheros masivos CSV y JSON.
 *
 * <p><b>Por qué streaming:</b> Tanto {@link FlatFileItemReader} como {@code JsonItemReader}
 * leen registro a registro desde disco sin cargar el fichero completo en memoria heap,
 * permitiendo procesar +100.000 nóminas con consumo de memoria constante.</p>
 */
@Component
public class PayrollItemReaderFactory {

    private final ObjectMapper objectMapper;

    public PayrollItemReaderFactory(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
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
        AtomicLong lineCounter = new AtomicLong(1);
        return new FlatFileItemReaderBuilder<PayrollInputRecord>()
                .name("payrollCsvReader")
                .resource(resource)
                .linesToSkip(1)
                .delimited()
                .delimiter(",")
                .names("employeeId", "taxId", "fullName", "payrollPeriod", "contractType",
                        "iban", "baseSalary", "overtimePay", "bonuses", "currency")
                .fieldSetMapper(new CsvPayrollFieldSetMapper(lineCounter))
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
    private static class CsvPayrollFieldSetMapper implements FieldSetMapper<PayrollInputRecord> {
        private final AtomicLong lineCounter;

        private CsvPayrollFieldSetMapper(AtomicLong lineCounter) {
            this.lineCounter = lineCounter;
        }

        @Override
        public PayrollInputRecord mapFieldSet(FieldSet fs) {
            long currentLine = lineCounter.incrementAndGet();
            return new PayrollInputRecord(
                    currentLine,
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
}
