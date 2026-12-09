package com.nominarix.domain.model;

/**
 * Tipos de contrato laboral soportados por Nominarix.
 *
 * <p><b>Por qué existe:</b> Cada modalidad contractual determina las cotizaciones a la Seguridad Social
 * aplicables tanto al empleado como a la empresa en {@link com.nominarix.domain.service.PayrollCalculator}.
 * Si se incorpora un nuevo régimen contractual, debe añadirse aquí y mapear sus tasas en el calculador.</p>
 */
public enum ContractType {
    /** Contrato indefinido estándar (régimen general). */
    INDEFINIDO,
    /** Contrato temporal de duración determinada (cotización ligeramente superior por desempleo). */
    TEMPORAL,
    /** Contrato formativo / en prácticas con cotización reducida. */
    PRACTICAS,
    /** Trabajador autónomo colaborador (sin retención de SS en nómina por cuenta ajena). */
    AUTONOMO_COLABORADOR
}
