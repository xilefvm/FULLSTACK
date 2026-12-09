package com.nominarix.files;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Pruebas de la sanitización de nombres de fichero subidos (defensa anti path-traversal).
 */
class DatasetFileServiceTest {

    @Test
    void stripsDirectoryComponentsAndKeepsSafeName() {
        assertEquals("nominas.csv", DatasetFileService.sanitizeFileName("../../etc/nominas.csv"));
        assertEquals("nominas.csv", DatasetFileService.sanitizeFileName("C:\\Users\\x\\nominas.csv"));
    }

    @Test
    void replacesUnsafeCharacters() {
        assertEquals("mis_nominas__enero_.json", DatasetFileService.sanitizeFileName("mis nóminas (enero).json"));
    }

    @Test
    void rejectsDisallowedExtensions() {
        assertThrows(IllegalArgumentException.class, () -> DatasetFileService.sanitizeFileName("payload.exe"));
        assertThrows(IllegalArgumentException.class, () -> DatasetFileService.sanitizeFileName("payload.csv.exe"));
    }

    @Test
    void acceptsUppercaseExtensions() {
        assertEquals("DATOS.CSV", DatasetFileService.sanitizeFileName("DATOS.CSV"));
    }
}
