package com.nominarix.api;

import com.nominarix.files.DatasetFileService;
import com.nominarix.files.DatasetFileService.StoredFile;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.security.NoSuchAlgorithmException;

/**
 * Subida segura de ficheros CSV/JSON de nóminas para su posterior procesamiento.
 */
@RestController
@RequestMapping("/api/v1/datasets")
public class DatasetUploadController {

    private final DatasetFileService fileService;

    public DatasetUploadController(DatasetFileService fileService) {
        this.fileService = fileService;
    }

    /**
     * Recibe un fichero {@code .csv} o {@code .json}, lo almacena en {@code input-dir} con nombre saneado
     * y devuelve su huella SHA-256 junto con el aviso de si ya fue procesado antes.
     *
     * @param file fichero multipart (campo {@code file})
     * @return metadatos del fichero; el campo {@code fileName} se usa en {@code POST /api/v1/jobs/payroll}
     */
    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<StoredFile> upload(@RequestParam("file") MultipartFile file)
            throws IOException, NoSuchAlgorithmException {
        return ResponseEntity.ok(fileService.store(file));
    }
}
