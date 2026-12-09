package com.nominarix.files;

import com.nominarix.batch.config.PayrollProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Caminos de error y de borde de {@link DatasetFileService}: fallos de E/S, tamaño real superior al
 * declarado, registro de lanzamiento y truncado de nombres largos.
 */
class DatasetFileStoreErrorTest {

    @TempDir
    Path tempDir;

    private JdbcTemplate jdbc;
    private DatasetFileService service;

    private void createService() {
        jdbc = mock(JdbcTemplate.class);
        service = new DatasetFileService(new PayrollProperties(
                tempDir.toString(), tempDir.resolve("reports").toString(), 500, 5000, 3, 2000, 4), jdbc);
    }

    /** Cuenta los ficheros temporales {@code .part} que quedan en el directorio de entrada. */
    private long leftoverParts() throws IOException {
        try (Stream<Path> files = Files.list(tempDir)) {
            return files.filter(p -> p.getFileName().toString().endsWith(".part")).count();
        }
    }

    @Test
    void ioFailureWhileReadingTheUploadRemovesThePartialFile() throws Exception {
        createService();
        MultipartFile broken = mock(MultipartFile.class);
        when(broken.isEmpty()).thenReturn(false);
        when(broken.getSize()).thenReturn(10L);
        when(broken.getOriginalFilename()).thenReturn("roto.csv");
        when(broken.getInputStream()).thenThrow(new IOException("conexión cortada"));

        assertThatThrownBy(() -> service.store(broken)).isInstanceOf(IOException.class);
        assertThat(leftoverParts()).isZero();
    }

    @Test
    void realSizeAboveTheLimitIsRejectedEvenIfTheDeclaredSizeIsSmall() throws Exception {
        createService();
        MultipartFile liar = mock(MultipartFile.class);
        when(liar.isEmpty()).thenReturn(false);
        when(liar.getSize()).thenReturn(1L);
        when(liar.getOriginalFilename()).thenReturn("mentiroso.csv");
        when(liar.getInputStream()).thenReturn(new EndlessZeros(DatasetFileService.MAX_BYTES + 1));

        assertThatThrownBy(() -> service.store(liar))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("100 MB");
        assertThat(leftoverParts()).isZero();
    }

    @Test
    void recordLaunchUpsertsTheFingerprintWithTheJobId() {
        createService();

        service.recordLaunch("nominas.csv", "abc", 42L, 9L);

        assertThat(com.nominarix.support.JdbcInvocations.updates(jdbc)).hasSize(1);
    }

    @Test
    void overlongNamesAreTruncatedButKeepTheirExtension() {
        String longName = "a".repeat(150) + ".csv";

        String safe = DatasetFileService.sanitizeFileName(longName);

        assertThat(safe).hasSize(120).endsWith(".csv");
    }

    @Test
    void missingOriginalNameFallsBackToAGenericNameThatIsStillRejectedWithoutExtension() {
        assertThatThrownBy(() -> DatasetFileService.sanitizeFileName(null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /** Stream que produce {@code total} bytes a cero sin reservar memoria. */
    private static final class EndlessZeros extends InputStream {
        private long remaining;

        EndlessZeros(long total) {
            this.remaining = total;
        }

        @Override
        public int read() {
            if (remaining <= 0) {
                return -1;
            }
            remaining--;
            return 0;
        }

        @Override
        public int read(byte[] buffer, int off, int len) {
            if (remaining <= 0) {
                return -1;
            }
            int n = (int) Math.min(len, remaining);
            java.util.Arrays.fill(buffer, off, off + n, (byte) 0);
            remaining -= n;
            return n;
        }
    }

    @Test
    void declaredSizeAboveTheLimitIsRejectedBeforeReadingAnything() {
        createService();
        MultipartFile huge = mock(MultipartFile.class);
        when(huge.isEmpty()).thenReturn(false);
        when(huge.getSize()).thenReturn(DatasetFileService.MAX_BYTES + 1);

        assertThatThrownBy(() -> service.store(huge))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("100 MB");
    }
    @Test
    void aBlankNameIsRejectedBecauseItHasNoAllowedExtension() {
        assertThatThrownBy(() -> DatasetFileService.sanitizeFileName("   "))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aMissingFileIsRejectedAsEmpty() {
        createService();

        assertThatThrownBy(() -> service.store(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("vacío");
    }
}
