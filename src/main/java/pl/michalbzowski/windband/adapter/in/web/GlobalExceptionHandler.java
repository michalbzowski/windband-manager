package pl.michalbzowski.windband.adapter.in.web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.servlet.NoHandlerFoundException;
import pl.michalbzowski.windband.application.command.event.EventNotFoundException;
import pl.michalbzowski.windband.application.command.inventory.InventoryItemNotFoundException;
import pl.michalbzowski.windband.application.common.CrossTeamAccessDeniedException;
import pl.michalbzowski.windband.application.command.member.InstrumentCommandService.InstrumentInUseException;
import pl.michalbzowski.windband.application.command.member.MemberNotFoundException;
import pl.michalbzowski.windband.application.command.rehearsal.RehearsalNotFoundException;
import pl.michalbzowski.windband.application.query.team.BandInventoryApiQueryService;

import java.time.LocalDateTime;
import java.util.Map;

@ControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(MemberNotFoundException.class)
    public ResponseEntity<Map<String, Object>> handleNotFound(MemberNotFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(errorBody(ex.getMessage()));
    }

    @ExceptionHandler(RehearsalNotFoundException.class)
    public ResponseEntity<Map<String, Object>> handleNotFound(RehearsalNotFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(errorBody(ex.getMessage()));
    }

    @ExceptionHandler(EventNotFoundException.class)
    public ResponseEntity<Map<String, Object>> handleNotFound(EventNotFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(errorBody(ex.getMessage()));
    }

    @ExceptionHandler(InventoryItemNotFoundException.class)
    public ResponseEntity<Map<String, Object>> handleNotFound(InventoryItemNotFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(errorBody(ex.getMessage()));
    }

    /** US-7.11 — the public voice link: unknown / garbage / rotated token → uniform 404. */
    @ExceptionHandler(pl.michalbzowski.windband.application.query.composition.PublicPartLinkQueryService.TokenNotFoundException.class)
    public ResponseEntity<Map<String, Object>> handlePartTokenNotFound(
            pl.michalbzowski.windband.application.query.composition.PublicPartLinkQueryService.TokenNotFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(errorBody(ex.getMessage()));
    }

    /** Drzewo tag → głosy — the public TAG link: unknown / garbage / rotated token → uniform 404. */
    @ExceptionHandler(pl.michalbzowski.windband.application.query.composition.PublicTagLinkQueryService.TokenNotFoundException.class)
    public ResponseEntity<Map<String, Object>> handleTagTokenNotFound(
            pl.michalbzowski.windband.application.query.composition.PublicTagLinkQueryService.TokenNotFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(errorBody(ex.getMessage()));
    }

    /**
     * v1 inventory integration contract: requesting user has no membership in the
     * target band → 403 (uniform body, no band existence leak).
     */
    @ExceptionHandler(BandInventoryApiQueryService.NotBandMemberException.class)
    public ResponseEntity<Map<String, Object>> handleNotBandMember(
            BandInventoryApiQueryService.NotBandMemberException ex) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(errorBody(ex.getMessage()));
    }

    /**
     * Pentest P0 (A01/BOLA): zasób per-id należy do innego bandu niż aktywny zespół
     * żądającego → 403 z jednolita wiadomoscia (bez potwierdzania istnienia rekordu).
     */
    @ExceptionHandler(CrossTeamAccessDeniedException.class)
    public ResponseEntity<Map<String, Object>> handleCrossTeamAccess(CrossTeamAccessDeniedException ex) {
        log.warn("Cross-team access denied: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(errorBody("Brak dostępu do zasobów tego zespołu"));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleValidation(MethodArgumentNotValidException ex) {
        // #352: błąd walidacji komendy (np. brak imienia w CreateMemberCommand) ma być
        // 400 Bad Request — wcześniej NPE z konstruktora domeny ginął w catch-allu → 500.
        String msg = ex.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(org.springframework.validation.FieldError::getDefaultMessage)
                .orElse("Podane dane są niepoprawne");
        log.warn("Błąd walidacji pól: {}", msg);
        return ResponseEntity.badRequest().body(errorBody(msg));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Map<String, Object>> handleAccessDenied(AccessDeniedException ex) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(errorBody(ex.getMessage()));
    }

    @ExceptionHandler(InstrumentInUseException.class)
    public ResponseEntity<Map<String, Object>> handleInstrumentInUse(InstrumentInUseException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Map.of(
                        "timestamp", LocalDateTime.now().toString(),
                        "error", ex.getMessage(),
                        "instrumentName", ex.getInstrumentName(),
                        "memberNames", ex.getMemberNames()
                ));
    }

    @ExceptionHandler(pl.michalbzowski.windband.application.command.llmkey.LlmApiKeyCommandService.LlmVaultDisabledException.class)
    public ResponseEntity<Map<String, Object>> handleLlmVaultDisabled(
            pl.michalbzowski.windband.application.command.llmkey.LlmApiKeyCommandService.LlmVaultDisabledException ex) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(errorBody(ex.getMessage()));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, Object>> handleConflict(IllegalStateException ex) {
        log.warn("IllegalStateException → 409 Conflict: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(errorBody(ex.getMessage()));
    }

    /**
     * Równoległa akceptacja tego samego bloku głosu (dwa zlecenia, dwa zakładki):
     * wygrywa jedno, przegrane dostaje unikalny klucz z bazy. Klient ma zobaczyć
     * czytelnego 409 (PL), a nie surowe SQL w ciele 500 — po odświeżeniu ponowna
     * próba trafia w guard "partia już istnieje" i kończy się pominięciem.
     */
    @ExceptionHandler(org.springframework.dao.DataIntegrityViolationException.class)
    public ResponseEntity<Map<String, Object>> handleDataIntegrityConflict(
            org.springframework.dao.DataIntegrityViolationException ex) {
        log.warn("Data integrity conflict → 409 (raw: {})", ex.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(errorBody("Ta zmiana koliduje z równoległą akceptacją tej samej partii — "
                        + "odśwież widok utworu i spróbuj ponownie."));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> handleBadRequest(IllegalArgumentException ex) {
        // REGRESJA (prod 2026-11-18): biznesowy 400 nie zostawiał po stronie serwerowej żadnego
        // śladu, a front widział goły „HTTP 400" — komunikat w ciele był jedyną wskazówką.
        log.warn("Biznesowy 400 (IAE): {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(errorBody(ex.getMessage()));
    }

    @ExceptionHandler(pl.michalbzowski.windband.application.command.composition.UploadValidator.UploadRejectedException.class)
    public ResponseEntity<Map<String, Object>> handleUploadRejected(
            pl.michalbzowski.windband.application.command.composition.UploadValidator.UploadRejectedException ex) {
        return ResponseEntity.status(ex.getHttpStatus()).body(errorBody(ex.getMessage()));
    }

    @ExceptionHandler(pl.michalbzowski.windband.application.query.composition.ScoreFileDownloadQueryService.ScoreFileMissingException.class)
    public ResponseEntity<Map<String, Object>> handleScoreFileMissing(
            pl.michalbzowski.windband.application.query.composition.ScoreFileDownloadQueryService.ScoreFileMissingException ex) {
        return ResponseEntity.status(HttpStatus.GONE).body(errorBody(ex.getMessage()));
    }

    @ExceptionHandler(pl.michalbzowski.windband.application.query.composition.ScoreFileThumbQueryService.UnknownPageException.class)
    public ResponseEntity<Map<String, Object>> handleThumbUnknownPage(
            pl.michalbzowski.windband.application.query.composition.ScoreFileThumbQueryService.UnknownPageException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(errorBody(ex.getMessage()));
    }

    @ExceptionHandler(pl.michalbzowski.windband.application.query.composition.ScoreFileThumbQueryService.NotAPdfException.class)
    public ResponseEntity<Map<String, Object>> handleThumbNotAPdf(
            pl.michalbzowski.windband.application.query.composition.ScoreFileThumbQueryService.NotAPdfException ex) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(errorBody(ex.getMessage()));
    }

    @ExceptionHandler(pl.michalbzowski.windband.application.command.scoreanalysis.AiAnalysisRunner.RunnerNotConfiguredException.class)
    public ResponseEntity<Map<String, Object>> handleAiRunnerNotConfigured(
            pl.michalbzowski.windband.application.command.scoreanalysis.AiAnalysisRunner.RunnerNotConfiguredException ex) {
        log.warn("Analiza AI nie wystartowała (501): {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_IMPLEMENTED).body(errorBody(ex.getMessage()));
    }

    /** 2026-12-zestaw-druku — planowanie druku się nie udało (braki plików / brak dopasowań) → 422. */
    @ExceptionHandler({pl.michalbzowski.windband.application.query.printset.PrintSetQueryService.MissingFilesException.class,
                       pl.michalbzowski.windband.application.query.printset.PrintSetQueryService.EmptyPrintSetException.class,
                       pl.michalbzowski.windband.application.query.printset.PrintSetQueryService.ScoreFileUnavailableException.class})
    public ResponseEntity<Map<String, Object>> handlePrintSetPlanning(RuntimeException ex) {
        log.warn("Zestaw do druku odrzucony (422): {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(errorBody(ex.getMessage()));
    }

    /**
     * Issue #351: wyjątki frameworkowe HTTP (tutaj: metoda niedozwolona dla istniejącej
     * ścieżki, np. historyczne POST /login z przestarzałego action formularza) trafiały do
     * catch-all {@link #handleGeneral(Exception)} i kończyły się 500 + surowym JSON.
     * Poprawny kontrakt: jawne 405 z czytelną wiadomością PL.
     */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Map<String, Object>> handleMethodNotAllowed(
            HttpRequestMethodNotSupportedException ex) {
        log.warn("Metoda niedozwolona → 405: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
                .body(errorBody("Ta metoda żądania nie jest obsługiwana dla podanej ścieżki"));
    }

    /** Nieznana ścieżka = czytelny 404 (wcześniej: 500 + surowy JSON przez catch-all). */
    @ExceptionHandler(NoHandlerFoundException.class)
    public ResponseEntity<Map<String, Object>> handleNoHandlerFound(NoHandlerFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(errorBody("Nie znaleziono zasobu dla podanego adresu"));
    }

    /**
     * Boot 3.2+: żądanie bez matchingowego handlera (także brak zasobu statycznego) kończy się
     * {@link NoResourceFoundException} — osobnym wyjątkiem od NoHandlerFoundException.
     * Bez jawnego handleru wpadał do catch-all → 500 + surowy JSON (kategoria #351).
     */
    @ExceptionHandler(org.springframework.web.servlet.resource.NoResourceFoundException.class)
    public ResponseEntity<Map<String, Object>> handleNoResourceFound(
            org.springframework.web.servlet.resource.NoResourceFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(errorBody("Nie znaleziono zasobu dla podanego adresu"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleGeneral(Exception ex) {
        // A 500 with no log was unreadable in production (US-7.11 debugging); every unexpected
        // failure now leaves a stack trace behind.
        // Issue #353: the RAW exception text went verbatim into the response body and from
        // there straight into the UI toast/inline box ("Cannot deserialize ... java.time.LocalDate
        // ... at index 0"). Client body is now a fixed PL phrase — the full detail stays
        // server-side, where it belongs.
        log.error("Unhandled exception surfaced to the client as 500", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(errorBody("Wystąpił błąd"));
    }

    /**
     * Issue #353: nieczytelne ciało żądania (np. 5-cyfrowy rok w dacie "61101-02-20" przy
     * deserializacji LocalDate) wpadał do catch-all → 500 z surową wiadomością Jacksona/Java,
     * która trafiała dosłownie do komunikatu UI. To błąd wejścia klienta → jednolity kontrakt
     * 400 z wiadomością PL; nazwy klas, indeksy i stack zostają wyłącznie w logach serwera.
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> handleUnreadableBody(HttpMessageNotReadableException ex) {
        // #353: surowa wiadomość (z nazwami klas/kontechem Jacksona) tylko dla logów — nigdy
        // w ciało odpowiedzi.
        log.warn("Nieczytelne ciało żądania → 400: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(errorBody("Nieprawidłowy format danych — sprawdź poprawność pól, np. daty w formacie RRRR-MM-DD."));
    }

    /**
     * Issue #353: niepoprawny parametr ścieżki/query (np. PUT /api/members/abc przy oczekiwanej
     * Long) to ta sama rodzina błędów wejścia klienta — 400 z jednolitą wiadomością PL,
     * a nie surowe "Failed to convert value ... java.lang.String" ze stacku.
     */
    @ExceptionHandler(org.springframework.beans.TypeMismatchException.class)
    public ResponseEntity<Map<String, Object>> handleTypeMismatch(
            org.springframework.beans.TypeMismatchException ex) {
        log.warn("Niepoprawny parametr żądania → 400: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(errorBody("Nieprawidłowy format danych — sprawdź poprawność pól, np. daty w formacie RRRR-MM-DD."));
    }

    private Map<String, Object> errorBody(String message) {
        return Map.of(
                "timestamp", LocalDateTime.now().toString(),
                "error", message
        );
    }
}
