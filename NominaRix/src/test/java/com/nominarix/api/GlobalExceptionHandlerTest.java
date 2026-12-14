package com.nominarix.api;

import jakarta.validation.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void recursoInexistenteDevuelve404() {
        ResponseEntity<?> response = handler.handleGeneric(new NoResourceFoundException(HttpMethod.GET, "api/x", "/api/x"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void violacionDeValidacionDeParametrosDevuelve400() {
        ProblemDetail detail = handler.handleConstraintViolation(
                new ConstraintViolationException("listPayrolls.period: must match", Set.of()));

        assertThat(detail.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
    }

    @Test
    void errorInesperadoDevuelve500() {
        ResponseEntity<ProblemDetail> response = handler.handleGeneric(new IllegalStateException("boom"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getDetail()).doesNotContain("boom");
    }
}
