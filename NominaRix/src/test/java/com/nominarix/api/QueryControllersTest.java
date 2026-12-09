package com.nominarix.api;

import com.nominarix.query.PayrollQueryService;
import com.nominarix.query.PayrollQueryService.Page;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.io.Writer;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pruebas de los controladores de consulta (historial, errores y auditoría) en modo standalone.
 *
 * <p>El servicio de consulta se simula con Mockito: aquí se verifica el contrato HTTP
 * (parámetros, paginación, cabeceras, tipos de contenido y mapeo de errores a RFC 7807).
 * El SQL real se prueba en {@code PayrollQueryIntegrationTest}.</p>
 */
class QueryControllersTest {

    private PayrollQueryService service;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        service = Mockito.mock(PayrollQueryService.class);
        mvc = MockMvcBuilders
                .standaloneSetup(new JobHistoryController(service), new PayrollAuditController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void historyPassesPaginationParametersToTheService() throws Exception {
        when(service.listJobs(anyInt(), anyInt())).thenReturn(new Page<>(List.of(), 41, 1, 5));

        mvc.perform(get("/api/v1/jobs").param("page", "1").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(41));

        verify(service).listJobs(1, 5);
    }

    @Test
    void historyUsesDefaultPageAndSizeWhenNotProvided() throws Exception {
        when(service.listJobs(anyInt(), anyInt())).thenReturn(new Page<>(List.of(), 0, 0, 20));

        mvc.perform(get("/api/v1/jobs")).andExpect(status().isOk());

        verify(service).listJobs(0, 20);
    }

    @Test
    void errorSummaryReturnsTheGroupedPayloadAsJson() throws Exception {
        when(service.errorSummary(anyLong(), anyInt()))
                .thenReturn(Map.of("jobExecutionId", 7L, "totalErrors", 2L, "groups", List.of()));

        mvc.perform(get("/api/v1/jobs/7/errors/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalErrors").value(2));

        verify(service).errorSummary(7L, 3);
    }

    @Test
    void errorCsvIsStreamedAsAttachmentWithCsvContentType() throws Exception {
        when(service.writeErrorsCsv(anyLong(), any(Writer.class))).thenReturn(0L);

        MvcResult result = mvc.perform(get("/api/v1/jobs/9/errors/export-csv"))
                .andExpect(request().asyncStarted())
                .andReturn();

        mvc.perform(asyncDispatch(result))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"errors-job-9.csv\""))
                .andExpect(content().contentTypeCompatibleWith("text/csv"));

        verify(service).writeErrorsCsv(Mockito.eq(9L), any(Writer.class));
    }

    @Test
    void payrollAuditTreatsBlankFiltersAsAbsent() throws Exception {
        when(service.listPayrolls(any(), any(), anyInt(), anyInt())).thenReturn(new Page<>(List.of(), 0, 0, 20));

        mvc.perform(get("/api/v1/payrolls").param("period", " ").param("employeeId", "EMP001"))
                .andExpect(status().isOk());

        verify(service).listPayrolls(null, "EMP001", 0, 20);
    }

    @Test
    void serviceIllegalArgumentIsMappedToBadRequestProblemDetail() throws Exception {
        when(service.listJobs(anyInt(), anyInt())).thenThrow(new IllegalArgumentException("parámetro inválido"));

        mvc.perform(get("/api/v1/jobs"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("parámetro inválido"));
    }

    @Test
    void payrollAuditWithoutFiltersQueriesEverything() throws Exception {
        when(service.listPayrolls(any(), any(), anyInt(), anyInt())).thenReturn(new Page<>(List.of(), 0, 0, 20));

        mvc.perform(get("/api/v1/payrolls")).andExpect(status().isOk());

        verify(service).listPayrolls(null, null, 0, 20);
    }
    @Test
    void unexpectedFailuresAreReturnedAsInternalServerErrorProblemDetail() throws Exception {
        when(service.listJobs(anyInt(), anyInt())).thenThrow(new IllegalStateException("fallo inesperado"));

        mvc.perform(get("/api/v1/jobs"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.title").value("Error interno procesando la petición"));
    }
}
