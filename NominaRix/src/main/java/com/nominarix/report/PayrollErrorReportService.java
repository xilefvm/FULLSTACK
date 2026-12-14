package com.nominarix.report;

import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import com.nominarix.batch.config.PayrollProperties;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Servicio generador del informe PDF de errores de procesamiento batch usando OpenPDF.
 *
 * <p><b>Decisiones de rendimiento:</b>
 * <ul>
 *   <li>Consulta los errores en streaming mediante {@link JdbcTemplate#query(String, org.springframework.jdbc.core.RowCallbackHandler, Object...)}
 *       para evitar cargar miles de filas en memoria antes de escribir el PDF.</li>
 *   <li>Acota la tabla de detalle a {@code nominarix.batch.max-errors-in-pdf} filas para garantizar
 *       que el PDF resultante sea manejable incluso ante ficheros masivamente corruptos.</li>
 * </ul></p>
 */
@Service
public class PayrollErrorReportService {

    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final Color HEADER_BG = new Color(30, 58, 95);
    private static final Color ALT_ROW_BG = new Color(245, 247, 250);

    private static final Font TITLE_FONT = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 16, HEADER_BG);
    private static final Font SUBTITLE_FONT = FontFactory.getFont(FontFactory.HELVETICA, 10, Color.DARK_GRAY);
    private static final Font SECTION_FONT = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 11, HEADER_BG);
    private static final Font CELL_FONT = FontFactory.getFont(FontFactory.HELVETICA, 8, Color.BLACK);
    private static final Font HEADER_FONT = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 8, Color.WHITE);

    private static final String SELECT_ERRORS_SQL = """
            SELECT line_number, employee_id, phase, error_code, error_message, raw_payload
            FROM payroll_processing_errors
            WHERE job_execution_id = ?
            ORDER BY id ASC
            LIMIT ?
            """;

    private static final String COUNT_ERRORS_SQL =
            "SELECT COUNT(*) FROM payroll_processing_errors WHERE job_execution_id = ?";

    private final JdbcTemplate jdbcTemplate;
    private final PayrollProperties properties;

    public PayrollErrorReportService(JdbcTemplate jdbcTemplate, PayrollProperties properties) {
        this.jdbcTemplate = jdbcTemplate;
        this.properties = properties;
    }

    /**
     * Genera el fichero PDF en {@code nominarix.batch.report-dir} para la ejecución indicada.
     *
     * @param jobExecution Ejecución de Spring Batch ya finalizada en su step de procesamiento.
     * @return Ruta absoluta del archivo PDF generado.
     * @throws IOException si falla la creación de directorios o la escritura en disco.
     */
    public Path generateReport(JobExecution jobExecution) throws IOException {
        Path reportDir = Path.of(properties.reportDir());
        Files.createDirectories(reportDir);

        Path outputPath = reportDir.resolve("error-report-job-" + jobExecution.getId() + ".pdf");

        StepExecution processStep = jobExecution.getStepExecutions().stream()
                .filter(se -> se.getStepName().startsWith("processPayrollStep"))
                .findFirst()
                .orElse(null);

        Long totalDbErrors = jdbcTemplate.queryForObject(COUNT_ERRORS_SQL, Long.class, jobExecution.getId());
        long totalErrors = Objects.requireNonNullElse(totalDbErrors, 0L);

        try (FileOutputStream fos = new FileOutputStream(outputPath.toFile())) {
            Document document = new Document(PageSize.A4.rotate(), 32, 32, 36, 36);
            PdfWriter.getInstance(document, fos);
            document.open();

            addHeaderAndMetadata(document, jobExecution);
            addSummaryTable(document, processStep);
            addErrorsSection(document, jobExecution.getId(), totalErrors);

            document.close();
        }

        return outputPath;
    }

    private void addHeaderAndMetadata(Document document, JobExecution jobExecution) {
        Paragraph title = new Paragraph("Nominarix — Informe de Errores de Procesamiento Batch", TITLE_FONT);
        title.setSpacingAfter(4);
        document.add(title);

        String inputFile = jobExecution.getJobParameters().getString("inputFile", "N/A");
        LocalDateTime start = jobExecution.getStartTime();
        LocalDateTime end = jobExecution.getEndTime();
        // El informe se genera dentro del propio job, antes de que exista hora de fin:
        // en ese caso la duración se mide hasta el instante de generación del informe.
        ZoneId zone = ZoneId.systemDefault();
        ZonedDateTime measuredUntil = end != null ? end.atZone(zone) : ZonedDateTime.now(zone);
        String startStr = start != null ? TS_FMT.format(start) : "N/A";
        String endStr = end != null
                ? TS_FMT.format(end)
                : TS_FMT.format(measuredUntil) + " (hasta la generación del informe)";
        long durationSec = start != null ? Duration.between(start.atZone(zone), measuredUntil).toSeconds() : 0;

        Paragraph meta = new Paragraph(
                String.format("JobExecution ID: %d  |  Estado: %s  |  Inicio: %s  |  Fin: %s (%ds)%nFichero: %s",
                        jobExecution.getId(), jobExecution.getStatus(), startStr, endStr, durationSec, inputFile),
                SUBTITLE_FONT
        );
        meta.setSpacingAfter(12);
        document.add(meta);
    }

    private void addSummaryTable(Document document, StepExecution processStep) {
        long readCount = processStep != null ? processStep.getReadCount() : 0;
        long writeCount = processStep != null ? processStep.getWriteCount() : 0;
        long skipCount = processStep != null ? processStep.getSkipCount() : 0;
        double successRate = readCount > 0 ? ((double) (readCount - skipCount) / readCount) * 100.0 : 100.0;

        PdfPTable summaryTable = new PdfPTable(4);
        summaryTable.setWidthPercentage(100);
        summaryTable.setSpacingAfter(14);
        addHeaderCell(summaryTable, "Registros Leídos");
        addHeaderCell(summaryTable, "Registros Persistidos");
        addHeaderCell(summaryTable, "Registros Omitidos (Skip)");
        addHeaderCell(summaryTable, "Tasa de Éxito");

        addBodyCell(summaryTable, String.valueOf(readCount), false, Element.ALIGN_CENTER);
        addBodyCell(summaryTable, String.valueOf(writeCount), false, Element.ALIGN_CENTER);
        addBodyCell(summaryTable, String.valueOf(skipCount), false, Element.ALIGN_CENTER);
        addBodyCell(summaryTable, String.format("%.2f%%", successRate), false, Element.ALIGN_CENTER);
        document.add(summaryTable);
    }

    private void addErrorsSection(Document document, Long jobExecutionId, long totalErrors) {
        Paragraph errTitle = new Paragraph(
                String.format("Detalle de Errores (mostrando hasta %d de %d)",
                        Math.min(totalErrors, properties.maxErrorsInPdf()), totalErrors),
                SECTION_FONT
        );
        errTitle.setSpacingAfter(6);
        document.add(errTitle);

        if (totalErrors == 0) {
            document.add(new Paragraph("No se registraron errores durante la ejecución de este lote.", SUBTITLE_FONT));
            return;
        }

        PdfPTable errorTable = new PdfPTable(new float[]{1.0f, 1.8f, 1.2f, 2.2f, 4.0f, 3.8f});
        errorTable.setWidthPercentage(100);
        errorTable.setHeaderRows(1); // Repite la cabecera automáticamente en cada página del PDF

        addHeaderCell(errorTable, "Línea");
        addHeaderCell(errorTable, "Empleado ID");
        addHeaderCell(errorTable, "Fase");
        addHeaderCell(errorTable, "Código");
        addHeaderCell(errorTable, "Motivo del Error");
        addHeaderCell(errorTable, "Datos Relevantes");

        AtomicInteger rowIdx = new AtomicInteger(0);
        jdbcTemplate.query(
                SELECT_ERRORS_SQL,
                rs -> {
                    boolean alt = rowIdx.getAndIncrement() % 2 == 1;
                    Object lineObj = rs.getObject("line_number");
                    addBodyCell(errorTable, lineObj != null ? lineObj.toString() : "-", alt, Element.ALIGN_CENTER);
                    addBodyCell(errorTable, safe(rs.getString("employee_id")), alt, Element.ALIGN_LEFT);
                    addBodyCell(errorTable, safe(rs.getString("phase")), alt, Element.ALIGN_CENTER);
                    addBodyCell(errorTable, safe(rs.getString("error_code")), alt, Element.ALIGN_LEFT);
                    addBodyCell(errorTable, safe(rs.getString("error_message")), alt, Element.ALIGN_LEFT);
                    addBodyCell(errorTable, safe(rs.getString("raw_payload")), alt, Element.ALIGN_LEFT);
                },
                jobExecutionId,
                properties.maxErrorsInPdf()
        );
        document.add(errorTable);
    }

    private static void addHeaderCell(PdfPTable table, String text) {
        PdfPCell cell = new PdfPCell(new Phrase(text, HEADER_FONT));
        cell.setBackgroundColor(HEADER_BG);
        cell.setPadding(6);
        cell.setHorizontalAlignment(Element.ALIGN_CENTER);
        table.addCell(cell);
    }

    private static void addBodyCell(PdfPTable table, String text, boolean alt, int align) {
        PdfPCell cell = new PdfPCell(new Phrase(text, CELL_FONT));
        if (alt) {
            cell.setBackgroundColor(ALT_ROW_BG);
        }
        cell.setPadding(5);
        cell.setHorizontalAlignment(align);
        table.addCell(cell);
    }

    private static String safe(String s) {
        return s == null ? "-" : s;
    }
}
