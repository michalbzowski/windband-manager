package pl.michalbzowski.windband.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * Kontrakt odpowiedzi serwisów web na błędy integralności (równoległa akceptacja
 * tej samej partii głosu): klient dostaje czytelne 409 po polsku, a NIGDY surowe
 * SQL z ciała wyjątku (regresja prod 2026-11-18: pełny komunikat "duplicate key ..."
 * trafiał do widżeta błędu w detal utworu).
 */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    @DisplayName("DataIntegrityViolationException → 409 z ludzką wiadomością PL, bez surowego SQL")
    void dataIntegrityConflictSurfacesAsPolish409WithoutRawSql() {
        DataIntegrityViolationException ex = new DataIntegrityViolationException(
                "ERROR: duplicate key value violates unique constraint \"uq_composition_instruments_role\" "
                        + "Detail: Key (composition_id, lower(instrument_role::text))=(12, sakshorn barytonowy b♭) already exists.");

        ResponseEntity<Map<String, Object>> response = handler.handleDataIntegrityConflict(ex);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        String error = String.valueOf(response.getBody().get("error"));
        assertThat(error).containsIgnoringCase("koliduje");
        assertThat(error).doesNotContain("duplicate key");
        assertThat(error).doesNotContain("uq_composition_instruments_role");
    }

    /**
     * Issue #353 — catch-all MUST return a plain Polish message: previously the body was
     * {@code ex.getMessage()}, so Java class names / internal paths from unhandled exceptions
     * (e.g. NPE trace) reached toasts and inline error boxes verbatim. Stack stays in logs only.
     */
    @Test
    @DisplayName("#353: nieobsłużony wyjątek → 500 'Wystąpił błąd'; treść wyjątku tylko w logu")
    void unexpectedExceptionSurfacesAsPolish500WithoutRawMessage() {
        RuntimeException ex = new RuntimeException(
                "java.lang.NullPointerException at pl.michalbzowski.windband.application.SomeService.java:12");

        ResponseEntity<Map<String, Object>> response = handler.handleGeneral(ex);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        String error = String.valueOf(response.getBody().get("error"));
        assertThat(error).as("500 MUSI być ogólnym komunikatem PL, bez treści wyjątku")
                .isEqualTo("Wystąpił błąd");
    }
}
