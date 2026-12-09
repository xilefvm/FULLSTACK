package com.nominarix.batch.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Propiedades tipadas de configuración del motor batch de Nominarix ({@code nominarix.batch.*}).
 *
 * @param inputDir       Directorio base permitido para ficheros de entrada CSV/JSON.
 * @param reportDir      Directorio donde se guardan los informes PDF de errores generados.
 * @param chunkSize      Número de registros procesados por transacción/chunk (ej. 500).
 * @param skipLimit      Límite máximo de registros inválidos tolerados antes de abortar el job.
 * @param retryLimit     Número máximo de reintentos ante fallos transitorios de BD.
 * @param maxErrorsInPdf Límite de filas de error incluidas en el PDF para acotar memoria y tamaño de archivo.
 * @param concurrency    Número de hilos paralelos para el modo {@code PARALLEL}.
 */
@ConfigurationProperties(prefix = "nominarix.batch")
public record PayrollProperties(
        String inputDir,
        String reportDir,
        int chunkSize,
        int skipLimit,
        int retryLimit,
        int maxErrorsInPdf,
        int concurrency
) {
}
