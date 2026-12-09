package com.nominarix.query;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Caso límite de {@link PayrollQueryService}: el motor de BD devuelve {@code null} al contar,
 * algo que no debería ocurrir con COUNT(*) pero que se trata como cero para no lanzar NPE.
 */
class PayrollQueryEmptyCountTest {

    @Test
    void aNullCountIsTreatedAsZeroJobs() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(anyString(), eq(Long.class))).thenReturn(null);
        when(jdbc.queryForList(anyString(), (Object[]) org.mockito.ArgumentMatchers.any())).thenReturn(java.util.List.of());

        PayrollQueryService.Page<java.util.Map<String, Object>> page = new PayrollQueryService(jdbc).listJobs(0, 20);

        assertThat(page.total()).isZero();
        assertThat(page.items()).isEmpty();
    }
}
