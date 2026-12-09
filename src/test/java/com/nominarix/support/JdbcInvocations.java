package com.nominarix.support;

import org.mockito.invocation.Invocation;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static org.mockito.Mockito.mockingDetails;

/**
 * Utilidades para inspeccionar las llamadas a un {@link JdbcTemplate} simulado.
 *
 * <p>Mockito no casa bien los argumentos variádicos ({@code update(sql, Object...)}) con matchers,
 * así que se leen directamente las invocaciones registradas y sus valores.</p>
 */
public final class JdbcInvocations {

    private JdbcInvocations() {
    }

    /** Todas las invocaciones del método {@code update} registradas en el mock. */
    public static List<Invocation> updates(JdbcTemplate jdbc) {
        return mockingDetails(jdbc).getInvocations().stream()
                .filter(i -> i.getMethod().getName().equals("update"))
                .collect(Collectors.toList());
    }

    /**
     * Parámetros de la sentencia de una invocación de {@code update}, en el orden de la SQL.
     *
     * @param invocation invocación obtenida con {@link #updates(JdbcTemplate)}
     * @return parámetros de la sentencia, sin el SQL
     */
    public static List<Object> parameters(Invocation invocation) {
        Object[] args = invocation.getArguments();
        // Mockito entrega los varargs ya desplegados: [sql, v1, v2, ...]
        return args.length < 2 ? List.of() : Arrays.asList(Arrays.copyOfRange(args, 1, args.length));
    }
}
