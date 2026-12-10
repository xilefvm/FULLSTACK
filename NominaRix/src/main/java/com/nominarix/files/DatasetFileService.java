package com.nominarix.files;

import com.nominarix.batch.config.PayrollProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Gestiona los ficheros de entrada de nóminas: subida segura, huella SHA-256 y auditoría.
 *
 * <p><b>Seguridad de la subida:</b></p>
 * <ul>
 *   <li>Solo se aceptan extensiones {@code .csv} y {@code .json}.</li>
 *   <li>El nombre se reduce a su componente final y se sanea a {@code [A-Za-z0-9._-]}, lo que
 *       impide <i>path traversal</i> aunque el cliente envíe {@code ../../etc/passwd}.</li>
 *   <li>Tamaño máximo {@link #MAX_BYTES}; el fichero se escribe primero como {@code .part} y se
 *       renombra solo al completarse, de modo que nunca queda un fichero truncado visible.</li>
 * </ul>
 *
 * <p><b>Deduplicación:</b> el SHA-256 se calcula en streaming durante la escritura. Si el hash ya
 * consta en {@code payroll_file_audit} con un job asociado, la respuesta indica
 * {@code alreadyProcessed=true} con el id del job anterior. La idempotencia de BD evita duplicar
 * nóminas en cualquier caso; este aviso sirve para que el operador decida.</p>
 */
@Service
public class DatasetFileService {

    /** Tamaño máximo aceptado por fichero (100 MB). */
    public static final long MAX_BYTES = 100L * 1024 * 1024;

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final List<String> ALLOWED_EXTENSIONS = List.of(".csv", ".json");

    private static final String FIND_AUDIT_SQL =
            "SELECT last_job_execution_id FROM payroll_file_audit WHERE sha256_hash = ?";

    private static final String INSERT_AUDIT_SQL = """
            INSERT INTO payroll_file_audit (file_name, sha256_hash, file_size_bytes, last_job_execution_id)
            VALUES (?, ?, ?, NULL)
            ON CONFLICT (sha256_hash) DO NOTHING
            """;

    private static final String UPSERT_LAUNCH_SQL = """
            INSERT INTO payroll_file_audit (file_name, sha256_hash, file_size_bytes, last_job_execution_id)
            VALUES (?, ?, ?, ?)
            ON CONFLICT (sha256_hash) DO UPDATE SET
                last_job_execution_id = EXCLUDED.last_job_execution_id,
                file_name = EXCLUDED.file_name
            WHERE payroll_file_audit.last_job_execution_id IS NULL
               OR payroll_file_audit.last_job_execution_id < EXCLUDED.last_job_execution_id
            """;

    private final PayrollProperties properties;
    private final JdbcTemplate jdbcTemplate;

    public DatasetFileService(PayrollProperties properties, JdbcTemplate jdbcTemplate) {
        this.properties = properties;
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Resultado de una subida.
     *
     * @param fileName              nombre final dentro de {@code input-dir}, usable en el lanzamiento del job
     * @param sizeBytes             tamaño en bytes
     * @param sha256                huella SHA-256 hexadecimal
     * @param alreadyProcessed      {@code true} si el mismo contenido ya fue procesado por un job
     * @param previousJobExecutionId id del job anterior, o {@code null}
     */
    public record StoredFile(String fileName, long sizeBytes, String sha256,
                             boolean alreadyProcessed, Long previousJobExecutionId) {
    }

    /**
     * Guarda una subida multipart en {@code input-dir} y registra su huella en la auditoría.
     *
     * @param file fichero recibido
     * @return metadatos del fichero almacenado
     * @throws IOException              si falla la escritura en disco
     * @throws NoSuchAlgorithmException si el proveedor no soporta SHA-256 (no debería ocurrir)
     * @throws IllegalArgumentException si el nombre, extensión, tamaño o contenido no son válidos
     */
    public StoredFile store(MultipartFile file) throws IOException, NoSuchAlgorithmException {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("El fichero subido está vacío");
        }
        if (file.getSize() > MAX_BYTES) {
            throw new IllegalArgumentException("El fichero supera el tamaño máximo de 100 MB");
        }

        String safeName = sanitizeFileName(file.getOriginalFilename());
        Path inputDir = inputDir();
        Files.createDirectories(inputDir);

        Path partFile = Files.createTempFile(inputDir, "upload-", ".part");
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        long size;
        try (InputStream in = new DigestInputStream(file.getInputStream(), digest)) {
            size = Files.copy(in, partFile, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException e) {
            Files.deleteIfExists(partFile);
            throw e;
        }
        if (size > MAX_BYTES) {
            Files.deleteIfExists(partFile);
            throw new IllegalArgumentException("El fichero supera el tamaño máximo de 100 MB");
        }

        String sha = HexFormat.of().formatHex(digest.digest());
        String finalName = LocalDateTime.now().format(STAMP) + "-" + UUID.randomUUID() + "-" + safeName;
        Files.move(partFile, inputDir.resolve(finalName));

        Long previous = previousJobFor(sha).orElse(null);
        jdbcTemplate.update(INSERT_AUDIT_SQL, finalName, sha, size);
        return new StoredFile(finalName, size, sha, previous != null, previous);
    }

    /**
     * Calcula el SHA-256 de un fichero ya existente en disco, en streaming.
     *
     * @param path ruta absoluta y ya validada dentro de {@code input-dir}
     * @return hash hexadecimal en minúsculas
     */
    public String sha256(Path path) throws IOException, NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new DigestInputStream(Files.newInputStream(path), digest)) {
            in.transferTo(java.io.OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    /**
     * Busca el último job que procesó un fichero con esa huella.
     *
     * @param sha256 huella SHA-256 del contenido
     * @return id del job o vacío si nunca fue procesado
     */
    public java.util.Optional<Long> previousJobFor(String sha256) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(FIND_AUDIT_SQL, sha256);
        if (rows.isEmpty() || rows.get(0).get("last_job_execution_id") == null) {
            return java.util.Optional.empty();
        }
        return java.util.Optional.of(((Number) rows.get(0).get("last_job_execution_id")).longValue());
    }

    /**
     * Asocia la huella de un fichero con la ejecución de job que acaba de lanzarse.
     *
     * @param fileName       nombre del fichero dentro de {@code input-dir}
     * @param sha256         huella SHA-256 del contenido
     * @param sizeBytes      tamaño en bytes
     * @param jobExecutionId ejecución de job asociada
     */
    public void recordLaunch(String fileName, String sha256, long sizeBytes, long jobExecutionId) {
        jdbcTemplate.update(UPSERT_LAUNCH_SQL, fileName, sha256, sizeBytes, jobExecutionId);
    }

    /**
     * Reduce un nombre de cliente a un nombre seguro, con extensión permitida.
     *
     * @param raw nombre original enviado por el navegador (no confiable)
     * @return nombre saneado, solo con {@code [A-Za-z0-9._-]}
     * @throws IllegalArgumentException si la extensión no es {@code .csv} ni {@code .json}
     */
    public static String sanitizeFileName(String raw) {
        String base = raw == null || raw.isBlank() ? "dataset" : Path.of(raw).getFileName().toString();
        String ascii = Normalizer.normalize(base, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        String safe = ascii.replaceAll("[^A-Za-z0-9._-]", "_");
        if (safe.length() > 120) {
            safe = safe.substring(safe.length() - 120);
        }
        String lower = safe.toLowerCase(Locale.ROOT);
        if (ALLOWED_EXTENSIONS.stream().noneMatch(lower::endsWith)) {
            throw new IllegalArgumentException("Extensión no permitida. Solo se aceptan .csv o .json");
        }
        return safe;
    }

    /** Directorio de entrada absoluto y normalizado. */
    public Path inputDir() {
        return Path.of(properties.inputDir()).toAbsolutePath().normalize();
    }
}
