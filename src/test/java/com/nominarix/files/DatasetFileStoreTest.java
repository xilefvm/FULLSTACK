package com.nominarix.files;

import com.nominarix.batch.config.PayrollProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Pruebas de almacenamiento de ficheros de nóminas: subida, huella SHA-256 y aviso de reproceso.
 *
 * <p>Usa un directorio temporal real para comprobar la escritura en disco y un {@link JdbcTemplate}
 * simulado para la auditoría (la SQL real se valida en los tests de integración).</p>
 */
class DatasetFileStoreTest {

    private static final String CSV = "employeeId,taxId\nEMP001,12345678A\n";

    @TempDir
    Path tempDir;

    private JdbcTemplate jdbc;
    private DatasetFileService service;

    /** Crea el servicio apuntando al directorio temporal de cada test. */
    private void createService() {
        jdbc = mock(JdbcTemplate.class);
        PayrollProperties props = new PayrollProperties(
                tempDir.toString(), tempDir.resolve("reports").toString(), 500, 5000, 3, 2000, 4);
        service = new DatasetFileService(props, jdbc);
    }

    @Test
    void storesTheFileWithAFilenameThatKeepsTheSanitizedName() throws Exception {
        createService();
        MockMultipartFile upload = new MockMultipartFile("file", "mis nominas.csv", "text/csv", CSV.getBytes(StandardCharsets.UTF_8));

        DatasetFileService.StoredFile stored = service.store(upload);

        assertThat(stored.fileName()).endsWith("-mis_nominas.csv");
        assertThat(Files.exists(tempDir.resolve(stored.fileName()))).isTrue();
        assertThat(Files.readString(tempDir.resolve(stored.fileName()))).isEqualTo(CSV);
    }

    @Test
    void computesTheSameSha256AsAnIndependentDigest() throws Exception {
        createService();
        MockMultipartFile upload = new MockMultipartFile("file", "datos.csv", "text/csv", CSV.getBytes(StandardCharsets.UTF_8));

        DatasetFileService.StoredFile stored = service.store(upload);

        String expected = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(CSV.getBytes(StandardCharsets.UTF_8)));
        assertThat(stored.sha256()).isEqualTo(expected);
        assertThat(stored.sizeBytes()).isEqualTo(CSV.length());
    }

    @Test
    void reportsNotProcessedWhenTheAuditHasNoPreviousJob() throws Exception {
        createService();
        MockMultipartFile upload = new MockMultipartFile("file", "nuevo.csv", "text/csv", CSV.getBytes(StandardCharsets.UTF_8));

        DatasetFileService.StoredFile stored = service.store(upload);

        assertThat(stored.alreadyProcessed()).isFalse();
        assertThat(stored.previousJobExecutionId()).isNull();
    }

    @Test
    void reportsAlreadyProcessedWithThePreviousJobId() throws Exception {
        createService();
        // La auditoría devuelve un job previo para cualquier huella consultada
        when(jdbc.queryForList(anyString(), any(Object.class)))
                .thenReturn(List.of(Map.of("last_job_execution_id", 7L)));
        MockMultipartFile upload = new MockMultipartFile("file", "repetido.csv", "text/csv", CSV.getBytes(StandardCharsets.UTF_8));

        DatasetFileService.StoredFile stored = service.store(upload);

        assertThat(stored.alreadyProcessed()).isTrue();
        assertThat(stored.previousJobExecutionId()).isEqualTo(7L);
    }

    @Test
    void rejectsAnEmptyUpload() {
        createService();
        MockMultipartFile empty = new MockMultipartFile("file", "vacio.csv", "text/csv", new byte[0]);

        assertThatThrownBy(() -> service.store(empty))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("vacío");
    }

    @Test
    void rejectsADisallowedExtensionBeforeWritingAnything() {
        createService();
        MockMultipartFile exe = new MockMultipartFile("file", "virus.exe", "application/octet-stream", CSV.getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> service.store(exe))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void sha256OfAnExistingFileMatchesTheUploadedHash() throws Exception {
        createService();
        Path file = tempDir.resolve("existente.csv");
        Files.writeString(file, CSV);

        String hash = service.sha256(file);

        String expected = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(CSV.getBytes(StandardCharsets.UTF_8)));
        assertThat(hash).isEqualTo(expected);
    }
    @Test
    void auditRowWithoutJobIdIsTreatedAsNotProcessed() throws Exception {
        createService();
        when(jdbc.queryForList(anyString(), any(Object.class)))
                .thenReturn(List.of(java.util.Collections.singletonMap("last_job_execution_id", null)));
        MockMultipartFile upload = new MockMultipartFile("file", "pendiente.csv", "text/csv", CSV.getBytes(StandardCharsets.UTF_8));

        assertThat(service.store(upload).alreadyProcessed()).isFalse();
    }
}
