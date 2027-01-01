package pl.michalbzowski.windband.adapter.in.web;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.openqa.selenium.Dimension;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

import pl.michalbzowski.windband.UiTestBase;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Flaga M1 „raport spójności AI” (app.ai-verify-report.enabled): E2E nowego widoku
 * /bands/{b}/compositions/{id}/verify-ai — kolejka głosów z werdyktami spójności,
 * korekta zakresu przed akceptacją (HYBRID), masowe „bezmianowe” przyjęcie z
 * pełnym rollbackiem przy głosie poza pageCount, oraz stan pusty przy braku analizy.
 *
 * <p>Flaga jest włączona w suite UI (application-test.yml); domyślne OFF + 404
 * pilnują testy jednostkowe (REST i kontroler widoku).</p>
 */
class AiVerifyReportUiTest extends UiTestBase {

    private static final Duration WAIT = Duration.ofSeconds(30);
    private static final int PAGE_COUNT = 10;

    /** Pozy w stopce AKTYWNEJ karty (nawigacja i licznik mieszkają w karcie, nie w pływającym pasku). */
    private static final String ACTIVE_POS_JS = """
            var a=document.querySelector('#verify-queue .verify-row.is-active');
            var p=a?a.querySelector('.verify-nav-pos'):null;
            return p?p.textContent:'';""";

    private static final String CLICK_ACTIVE_NEXT_JS = """
            var b=document.querySelector('#verify-queue .verify-row.is-active [data-verify-nav="next"]');
            if(b){b.click();}""";

    private static final String CLICK_ACTIVE_PREV_JS = """
            var b=document.querySelector('#verify-queue .verify-row.is-active [data-verify-nav="prev"]');
            if(b){b.click();}""";

    private long compositionId;

    /** Plik nut seedowanej analizy (potrzebny do partii w TEJ przestrzeni stron). */
    private long scoreFileId;

    /** Instrument bandu 1 rozwiązany z teamTag wiersza „Saksofon altowy” (regresja białego ekranu). */
    private long resolvedSaxInstrumentId;

    /** Dedykowany teamTag rozwiązany do powyższego instrumentu (chip → instrument w karcie). */
    private String resolvedSaxTag;

    /** Instrument do wyboru w korekcie (nazwa „Klarnety raportowe …") — dokładny id ze seedu. */
    private long raportClarinetId;

    /** Instrument bandu 1 z seedu „dwa głosy tego samego tagu” (puzony basowy/wiolinowy). */
    private long sameTagInstrumentId;

    /** Utwór + nuty (10 stron) + SUCCEEDED analiza z czterema głosami: dwa czyste, luka, przekroczenie. */
    private void seedSucceededAnalysis() throws Exception {
        String title = "Raport spójności UI-" + UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO compositions (title, description, composer, arranger, status, band_id, created_at, updated_at) "
                        + "VALUES (?, 'UX — raport spójności AI', null, null, 'DRAFT', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                title);
        compositionId = jdbcTemplate.queryForObject(
                "SELECT id FROM compositions WHERE band_id = 1 AND title = ?", Long.class, title);

        Path pdf = Path.of(System.getProperty("java.io.tmpdir"), "windband-verify-report",
                UUID.randomUUID() + ".pdf");
        Files.createDirectories(pdf.getParent());
        Files.write(pdf, new byte[] {0x25, 0x50, 0x44, 0x46});
        jdbcTemplate.update(
                "INSERT INTO score_files (composition_id, mime_type, size_bytes, sha256, storage_path, original_name, page_count, created_at) "
                        + "VALUES (?, 'application/pdf', 1024, 'cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc', ?, 'Partytura (raport).pdf', ?, CURRENT_TIMESTAMP)",
                compositionId, pdf.toString(), PAGE_COUNT);
        long scoreFileId = jdbcTemplate.queryForObject(
                "SELECT id FROM score_files WHERE composition_id = ?", Long.class, compositionId);
        this.scoreFileId = scoreFileId;

        // 2-4 czysty; 5-7 sąsiedni (bez luki); 9-10 → luka po stronie 8 (ostrzeżenie);
        // 11-12 → poza pageCount=10 (błąd BEYOND_PAGES).
        // „Saksofon altowy” ma teamTag rozwiązany do dedykowanego instrumentu bandu 1 —
        // jedyny wiersz z przypisanym instrumentem (piastuje gałąź true renderowania wiersza).
        String saxTag = "Saksofony raportowe " + UUID.randomUUID().toString().substring(0, 6);
        Path artifact = Path.of(System.getProperty("java.io.tmpdir"), "windband-verify-report",
                UUID.randomUUID() + "_arrangement.json");
        Files.writeString(artifact, """
                [
                  {"role":"Trąbka I","pageFrom":2,"pageTo":4,"confidence":0.95},
                  {"role":"Tuba E","pageFrom":5,"pageTo":7,"confidence":0.85},
                  {"role":"Saksofon altowy","teamTag":"@@SAX_TAG@@","pageFrom":9,"pageTo":10,"confidence":0.8},
                  {"role":"Klarnet basowy","pageFrom":11,"pageTo":12,"confidence":0.75}
                ]
                """.replace("@@SAX_TAG@@", saxTag));

        jdbcTemplate.update(
                "INSERT INTO score_analysis (composition_id, score_file_id, phase, runner_ref, error_message, "
                        + "arrangement_json_path, arrangement_musicxml_path, arrangement_mid_path, validation_txt_path, "
                        + "started_at, finished_at, created_at) "
                        + "VALUES (?, ?, 'SUCCEEDED', 'sa-job-verify', NULL, ?, NULL, NULL, NULL, "
                        + "CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                compositionId, scoreFileId, artifact.toString());

        // Instrument ręcznie do wyboru w korekcie (wyraźna nazwa testowa).
        raportClarinetId = createTestBand1Instrument(
                "Klarnety raportowe " + UUID.randomUUID().toString().substring(0, 6), 85);
        // Dedykowany instrument równy teamTag — jedyny wiersz „rozwiązany” na stronie raportu.
        createTestBand1Instrument(saxTag, 90);
        resolvedSaxTag = saxTag;
        resolvedSaxInstrumentId = jdbcTemplate.queryForObject(
                "SELECT id FROM instruments WHERE band_id = 1 AND name = ?", Long.class, saxTag);
    }

    private void seedCompositionWithoutAnalysis() {
        String title = "Raport spójności pusty-" + UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO compositions (title, description, composer, arranger, status, band_id, created_at, updated_at) "
                        + "VALUES (?, 'UX — stan pusty raportu', null, null, 'DRAFT', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                title);
        compositionId = jdbcTemplate.queryForObject(
                "SELECT id FROM compositions WHERE band_id = 1 AND title = ?", Long.class, title);
    }

    @Test
    @DisplayName("dialog analizy: link do raportu spójności widoczny przy flamie ON i prowadzi do /verify-ai")
    void analyzeDialogLinksToVerifyAi() throws Exception {
        seedSucceededAnalysis();
        loginAndNavigateTo("/bands/1/compositions/" + compositionId);
        WebDriverWait wait = new WebDriverWait(driver, WAIT);
        // Link istnieje statycznie w szablonie detail (th:if="${aiVerifyReportEnabled}"), choć
        // panel akceptacji jest ukryty do JS — presenceOfElementLocated sprawdza DOM, nie widoczność.
        WebElement link = wait.until(ExpectedConditions.presenceOfElementLocated(
                org.openqa.selenium.By.cssSelector("#analyze-accept-panel a[href*='/verify-ai']")));
        assertThat(link.getAttribute("href"))
                .as("link z dialogu analizy prowadzi do raportu spójności tego utworu")
                .contains("/bands/1/compositions/" + compositionId + "/verify-ai");
    }

    private long partCount() {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM composition_instruments WHERE composition_id = ?",
                Long.class, compositionId);
    }

    /** Indeks wiersza kolejkowego po nazwie roli (nie ufa się porządkowi renderowania). */
    private long rowIndexByRole(JavascriptExecutor js, String role) {
        return (Long) js.executeScript("""
                var li = Array.from(document.querySelectorAll('#verify-queue .verify-row'));
                for (var i = 0; i < li.length; i++) {
                    var h = li[i].querySelector('.verify-role');
                    if (h && h.textContent.trim() === arguments[0]) { return i; }
                }
                return -1;""", role);
    }

    @Test
    @DisplayName("raport spójności: korekta zakresu → HYBRID; masa z błędem → rollback; głosy poprawne → przyjęte")
    void reportWithCorrectionAndBulkRollback() throws Exception {
        seedSucceededAnalysis();
        loginAndNavigateTo("/bands/1/compositions/" + compositionId);
        JavascriptExecutor js = (JavascriptExecutor) driver;
        WebDriverWait wait = new WebDriverWait(driver, WAIT);

        // (1) Wejście z karty utworu: link widoczny tylko przy zakończonej analizie i flamie ON.
        WebElement entry = wait.until(ExpectedConditions.visibilityOfElementLocated(org.openqa.selenium.By.id("ai-verify-entry")));
        entry.click();
        // Kolejka renderuje się przy wczesnym rysunku widoku; stan raportu (błędy/ostrzeżenia/linie)
        // mieszka teraz w data-* na <ol id="verify-queue"> — widoczny nagłówek podsumowania nie istnieje.
        WebElement queueEl = wait.until(ExpectedConditions.visibilityOfElementLocated(org.openqa.selenium.By.id("verify-queue")));
        // Seed nie ma przyjętych partii → całą przestrzeń 1–10 pokrywa jedna karta luki.
        long rowCount = (Long) js.executeScript(
                "return document.querySelectorAll('#verify-queue .verify-row').length;");
        assertThat(rowCount).as("kolejka pokazuje cztery głosy AI + jedną kartę luki (1–10)").isEqualTo(5L);

        // Jedna karta na raz: tylko aktywna jest widoczna; reszta dostępna ze stopki aktywnej karty.
        long activeCount = (Long) js.executeScript(
                "return document.querySelectorAll('#verify-queue .verify-row.is-active').length;");
        assertThat(activeCount).as("widoczna jest dokładnie jedna (aktywna) karta").isEqualTo(1L);
        String navPos = wait.until(d -> {
            String p = (String) js.executeScript(ACTIVE_POS_JS);
            return p != null && p.length() > 0 ? p : null;
        });
        assertThat(navPos).as("licznik pozycji w kolejkach (4 głosy + karta luki)").isEqualTo("Karta 1 z 5");
        assertThat(queueEl.getAttribute("data-errors")).as("jeden błąd spójności (Klarnet 11–12 > 10 stron)")
                .isEqualTo("1");
        // Luka na s. 8 jest pewna; niezmapowane głosy zależą od reszty suity (band 1) — „co najmniej”.
        assertThat(Integer.parseInt(queueEl.getAttribute("data-warnings")))
                .as("co najmniej jedno ostrzeżenie (luka na s. 8)")
                .isGreaterThanOrEqualTo(1);
        // Błąd i ostrzeżenie są widoczne przy właściwych rolach.
        assertThat((Boolean) js.executeScript(
                "var r = Array.from(document.querySelectorAll('#verify-queue .verify-row'))"
                        + ".find(function (l) { var h=l.querySelector('.verify-role');"
                        + " return h && h.textContent.trim()==='Klarnet basowy';});"
                        + "return !!(r && r.querySelector('.issue-error'));"))
                .as("głos Klarnet basowy ma czerwony błąd").isEqualTo(true);
        assertThat((Boolean) js.executeScript(
                "var r = Array.from(document.querySelectorAll('#verify-queue .verify-row'))"
                        + ".find(function (l) { var h=l.querySelector('.verify-role');"
                        + " return h && h.textContent.trim()==='Saksofon altowy';});"
                        + "return !!(r && r.querySelector('.issue-warn'));"))
                .as("głos Saksofon altowy ma ostrzeżenie (luka)").isEqualTo(true);

        // Wiersz Z przypisanym instrumentem: atrybut data-instrument i pre-selekcja selectu
        // piastują gałąź „rozwiaż” szablonu (regresja: SpEL po nieistniejącej własności → biały ekran).
        long saxResolvedIdx = rowIndexByRole(js, "Saksofon altowy");
        assertThat(saxResolvedIdx).isGreaterThanOrEqualTo(0L);
        assertThat((String) js.executeScript(
                "return document.getElementById('accept-row-' + arguments[0]).getAttribute('data-instrument');",
                Long.valueOf(saxResolvedIdx)))
                .as("sugestia AI (rozwiązany instrument) jawnie w atrybucie data-instrument")
                .isEqualTo(String.valueOf(resolvedSaxInstrumentId));
        assertThat((String) js.executeScript(
                "return document.getElementById('fix-inst-' + arguments[0]).value;",
                Long.valueOf(saxResolvedIdx)))
                .as("select instrumentu pre-selekcjonuje sugestię AI")
                .isEqualTo(String.valueOf(resolvedSaxInstrumentId));
        // I wiersz BEZ przypisania: atrybut pusty lub nieobecny (gałąź null; Thymeleaf znosi
        // atrybut z pustą wartością).
        long trumpetNullIdx = rowIndexByRole(js, "Trąbka I");
        assertThat(trumpetNullIdx).isGreaterThanOrEqualTo(0L);
        String trumpetDataInst = (String) js.executeScript(
                "return document.getElementById('accept-row-' + arguments[0]).getAttribute('data-instrument');",
                Long.valueOf(trumpetNullIdx));
        assertThat(Objects.toString(trumpetDataInst, ""))
                .as("wiersz bez przypisanego instrumentu: pusty data-instrument").isEmpty();

        // ── Elementy wizualne kolejki (jeden rząd od/do; podwójny podgląd świadomie nie istnieje) ─
        // Każdy głos ma jeden rząd podglądu stron od/do z pliku nut (miniatury przez endpoint /thumb).
        boolean everyRowHasImage = (boolean) js.executeScript(
                "var ok = true;"
                        + "document.querySelectorAll('#verify-queue .verify-row').forEach(function (r) {"
                        + "  if (!r.querySelector('.verify-lp-page img')) { ok = false; }"
                        + "}); return ok;");
        assertThat(everyRowHasImage).as("każdy wiersz ma jeden podgląd stron (od/do z pliku nut)").isTrue();
        String saxImgSrc = (String) js.executeScript(
                "return document.querySelectorAll('#verify-queue .verify-row')[arguments[0]]"
                        + ".querySelector('.verify-lp-page img').src;",
                Long.valueOf(saxResolvedIdx));
        assertThat(saxImgSrc).as("miniatury pochodzą z pliku nut (endpoint /thumb)").contains("/thumb");
        String saxImgAlt = (String) js.executeScript(
                "return document.querySelectorAll('#verify-queue .verify-row')[arguments[0]]"
                        + ".querySelector('.verify-lp-page img').alt;",
                Long.valueOf(saxResolvedIdx));
        assertThat(saxImgAlt).as("alt miniatury identyfikuje stronę „od”").startsWith("Strona od:");

        // Tag / mapowanie głosu widoczne w karcie: rozwiązany wiersz → chip instrumentu.
        String saxChip = (String) js.executeScript(
                "var e = document.querySelectorAll('#verify-queue .verify-row')[arguments[0]].querySelector('.verify-instchip');"
                        + "return e ? e.textContent : '';",
                Long.valueOf(saxResolvedIdx));
        assertThat(saxChip).as("wiersz rozwiązany pokazuje chip z instrumentem w zespole").contains(resolvedSaxTag);
        boolean trumpetChipMissing = (boolean) js.executeScript(
                "return !!document.querySelectorAll('#verify-queue .verify-row')[arguments[0]].querySelector('.verify-tagmiss');",
                Long.valueOf(trumpetNullIdx));
        assertThat(trumpetChipMissing).as("wiersz bez tagu i mapowania sygnałizuje brak mapowania").isTrue();

        // Tabela instruments NIE jest truncowana między testami (patrz UiTestBase.cleanDatabase),
        // więc LIKE po nazwie kumuluje wiersze z innych metod — bierzemy WŁASNY instrument seedu.
        long instrumentId = resolvedSaxInstrumentId;

        // (2) Korekta zakresu „Trąbka I” 2–4 → 3–4 + jawny wybór instrumentu → HYBRID.
        long trumpetIdx = rowIndexByRole(js, "Trąbka I");
        assertThat(trumpetIdx).isGreaterThanOrEqualTo(0L);
        js.executeScript("document.getElementById('fix-range-' + arguments[0]).value = '3-4';", Long.valueOf(trumpetIdx));
        js.executeScript(
                "var s = document.getElementById('fix-inst-' + arguments[0]);"
                        + "s.value = arguments[1]; s.dispatchEvent(new Event('change', {bubbles: true}));",
                Long.valueOf(trumpetIdx), String.valueOf(instrumentId));
        ((JavascriptExecutor) driver).executeScript(
                "document.getElementById('accept-row-' + arguments[0]).click();", Long.valueOf(trumpetIdx));
        wait.until(d -> (Boolean) js.executeScript("""
                var li = Array.from(document.querySelectorAll('#verify-queue .verify-row'));
                return !!li[arguments[0]] && li[arguments[0]].classList.contains('is-accepted');""",
                Long.valueOf(trumpetIdx)));

        // Akceptacja skróconego zakresu (3–4) odsłania luki: s. 1–2 oraz 5–10 stają się kartami do oznaczenia;
        // licznik odzwierciedla powiększoną kolejkę (4 głosy AI + 2 luki = 6 kart).
        long gapCards = wait.until(d -> {
            Long g = (Long) js.executeScript(
                    "return document.querySelectorAll('#verify-queue .gap-card').length;");
            return g != null && g >= 1 ? g : 0L;
        });
        assertThat(gapCards).as("luki pojawiły się jako karty do oznaczenia").isGreaterThanOrEqualTo(1L);
        String navPos2 = (String) js.executeScript(ACTIVE_POS_JS);
        assertThat(navPos2).as("licznik po rozszerzeniu kolejki o luki").isEqualTo("Karta 2 z 6");

        // Po przyjęciu skróconego zakresu (AI 2–4 → 3–4, odsłonięta s. 2) „Następny"
        // przenosi na nowo powstałą kartę luki (s. 1–2), nie po prostu o krok dalej:
        // analogicznie w scenariuszu użytkownika 1–14 → 1–13 trafia tam s. 14 z podglądem.
        js.executeScript(CLICK_ACTIVE_NEXT_JS);
        String navPosGap = wait.until(d -> {
            String p = (String) js.executeScript(ACTIVE_POS_JS);
            return "Karta 5 z 6".equals(p) ? p : null;
        });
        assertThat(navPosGap).as("„Następny” po skróceniu zakresu wskazuje kartę luki").isEqualTo("Karta 5 z 6");
        boolean gapCardReady = (Boolean) js.executeScript(
                "var li=document.getElementById('verify-queue').children[4];"
                        + "return !!li"
                        + " && li.classList.contains('gap-card')"
                        + " && !!li.querySelector('select')"
                        + " && !!li.querySelector('.verify-lp-page img');");
        assertThat(gapCardReady).as("karta luki ma podgląd strony i wybór instrumentu (tagu)").isEqualTo(true);

        Map<String, Object> createdPart = jdbcTemplate.queryForList(
                "SELECT instrument_role, instrument_id, page_from, page_to, source FROM composition_instruments "
                        + "WHERE composition_id = ?", compositionId).stream()
                .filter(p -> "Trąbka I".equals(p.get("instrument_role"))).findFirst().orElseThrow();
        assertThat(String.valueOf(createdPart.get("page_from"))).isEqualTo("3");
        assertThat(String.valueOf(createdPart.get("page_to"))).isEqualTo("4");
        assertThat(createdPart.get("instrument_id")).isEqualTo(instrumentId);
        assertThat(String.valueOf(createdPart.get("source")))
                .as("korekta zakresu zostawia ślad HYBRID (audyt: AI=2–4, ostatecznie 3–4)")
                .isEqualTo("HYBRID");

        // (3) Masowe „pozostałe bez zmian”: Klarnet 11–12 poza nutami → całe żądanie odrzucone
        // (@Transactional → zero częściowego zapisu). Hook na window.fetch daje deterministyczny
        // sygnał „odpowiedź odebrana” (nie racyjny stan przycisku).
        long beforeBulk = partCount();
        assertThat(beforeBulk).isEqualTo(1L);
        js.executeScript("""
                window.__bulkSettled = false;
                if (!window.__fetchHooked) {
                    var origFetch = window.fetch.bind(window);
                    window.fetch = function (url, opts) {
                        var p = origFetch(url, opts);
                        try {
                            if (String(url).indexOf('accept-corrected') >= 0
                                    && String((opts && opts.method) || 'GET').toUpperCase() === 'POST') {
                                p.then(function () { window.__bulkSettled = true; },
                                       function () { window.__bulkSettled = true; });
                            }
                        } catch (e) { /* flaga pozostaje false — nie psujemy żądania */ }
                        return p;
                    };
                    window.__fetchHooked = true;
                }
            """);
        // R4: przycisk masowy ukryty ze stopki — ta sama ścieżka kodu trafia przez jawny hook strony.
        js.executeScript("window.__verifyBulkAccept();");
        wait.until(d -> Boolean.TRUE.equals(js.executeScript("return window.__bulkSettled === true;")));
        awaitPageSettled();
        assertThat(partCount()).as("rollback: ani jeden głos z partii masowej nie wszedł do bazy")
                .isEqualTo(beforeBulk);

        // (4) Głosy poprawne przyjęte po kolei z jawnym instrumentem — licznik rośnie dokładnie o dwa.
        // Tuba E celowo trafia na WŁASNY instrument (nie na saksofon): Part C (tag = jeden głos)
        // scaliłaby sąsiedni zakres na tym samym instrumencie w jedną partię — to inny scenariusz,
        // zakryty testem unitowym secondRoleOfSameInstrumentMergesIntoExistingAdjacentPart.
        acceptRowByRoleOrSkip(js, "Tuba E", raportClarinetId);
        long tubaIdx = rowIndexByRole(js, "Tuba E");
        wait.until(d -> (Boolean) js.executeScript("""
                var li = Array.from(document.querySelectorAll('#verify-queue .verify-row'));
                return !!li[arguments[0]] && li[arguments[0]].classList.contains('is-accepted');""", Long.valueOf(tubaIdx)));

        acceptRowByRoleOrSkip(js, "Saksofon altowy", instrumentId);
        long saxIdx = rowIndexByRole(js, "Saksofon altowy");
        wait.until(d -> (Boolean) js.executeScript("""
                var li = Array.from(document.querySelectorAll('#verify-queue .verify-row'));
                return !!li[arguments[0]] && li[arguments[0]].classList.contains('is-accepted');""", Long.valueOf(saxIdx)));

        assertThat(partCount()).as("łącznie trzy zaakceptowane partie (Trąbka skorygowana + Tuba + Saksofon)")
                .isEqualTo(3L);
    }

    @Test
    @DisplayName("UX: Poprzedni/Następny/masowe przyjęcie mieszczą się w stopce karty (brak pływającego paska, bez overflowu przy 390px)")
    void actionsJoinedToActiveCardAndMobileSafe() throws Exception {
        seedSucceededAnalysis();
        // R4: dodatkowy wiersz głosu z muzykami — rola trafia dokładnie na imię instrumentu bandu 1 („Trąbka”).
        // Anna→„Trąbka” wyłącznie na potrzeby tego testu (member_instruments czyśczone między testami → brak wycieku).
        jdbcTemplate.update(
                "INSERT INTO member_instruments (member_id, instrument_id, is_primary) "
                        + "SELECT m.id, i.id, false FROM members m, instruments i "
                        + "WHERE m.band_id = 1 AND m.active = true AND i.band_id = 1 AND i.name = 'Trąbka' "
                        + "AND NOT EXISTS (SELECT 1 FROM member_instruments x "
                        + "                 WHERE x.member_id = m.id AND x.instrument_id = i.id)");
        Path chipsArtifact = Path.of(System.getProperty("java.io.tmpdir"), "windband-verify-report",
                UUID.randomUUID() + "_arrangement.json");
        Files.writeString(chipsArtifact, """
                [
                  {"role":"Trąbka I","pageFrom":2,"pageTo":4,"confidence":0.95},
                  {"role":"Tuba E","pageFrom":5,"pageTo":7,"confidence":0.85},
                  {"role":"Saksofon altowy","teamTag":"@@SAX_TAG@@","pageFrom":9,"pageTo":10,"confidence":0.8},
                  {"role":"Klarnet basowy","pageFrom":11,"pageTo":12,"confidence":0.75},
                  {"role":"Trąbka","pageFrom":8,"pageTo":8,"confidence":0.9}
                ]
                """.replace("@@SAX_TAG@", resolvedSaxTag));
        jdbcTemplate.update("UPDATE score_analysis SET arrangement_json_path = ? WHERE composition_id = ?",
                chipsArtifact.toString(), compositionId);
        loginAndNavigateTo("/bands/1/compositions/" + compositionId);
        /* Deterministyczna geometria pomiaru „jedna linia muzyków": pin szerokości okna
           (headless na wirtualnej powłoce potrafi dawać absurdalne rozmiary między runami). */
        driver.manage().window().setSize(new Dimension(1400, 1000));
        JavascriptExecutor js = (JavascriptExecutor) driver;
        WebDriverWait wait = new WebDriverWait(driver, WAIT);
        WebElement entry = wait.until(
                ExpectedConditions.visibilityOfElementLocated(org.openqa.selenium.By.id("ai-verify-entry")));
        entry.click();
        wait.until(ExpectedConditions.visibilityOfElementLocated(org.openqa.selenium.By.id("verify-queue")));

        // (1) Przyciski „mieszkają” w karcie: stopka KAŻDEJ karty niesie własną nawigację, licznik
        //     pozycji i masowe przyjęcie (tak głosy, jak karty luki — one też ją dostają).
        boolean footersPresent = (Boolean) js.executeScript("""
                var rows = Array.from(document.querySelectorAll('#verify-queue .verify-row'));
                return rows.length > 0 && rows.every(function (r) {
                    var f = r.querySelector('.verify-footer');
                    if (!f || !f.contains(r.querySelector('[data-verify-nav="prev"]'))) { return false; }
                    return !!f.querySelector('[data-verify-nav="next"]')
                            && !!f.querySelector('.verify-nav-pos')
                            && !!f.querySelector('.verify-count');
                });""");
        assertThat(footersPresent)
                .as("w stopce każdej karty: Poprzedni/Następny, licznik pozycji i licznik przyjętych")
                .isEqualTo(true);

        // (1b) R4: przycisk „Przyjmij pozostałe głosy bez zmian” ukryty — brak śladu w całej kolejce;
        //      droga masowego przyjmania pokryta testem bulk przez hook window.__verifyBulkAccept.
        assertThat((Boolean) js.executeScript(
                "return document.querySelector('#verify-queue [data-verify-bulk]') === null;"))
                .as("przycisk masowego przyjęcia ukryty ze stopki (UX r4)")
                .isEqualTo(true);

        // (2) Stary „pływający pasek” dolny nie istnieje.
        assertThat((Boolean) js.executeScript("return document.getElementById('verify-actions') === null;"))
                .as("pływający pasek dolny (#verify-actions) usunięty")
                .isEqualTo(true);

        // (3) Stan początkowy pierwszej karty: „Poprzedni” wyłączony, „Następny” włączony — w stopce.
        assertThat((Boolean) js.executeScript("""
                var a = document.querySelector('#verify-queue .verify-row.is-active');
                if (!a) { return false; }
                return a.querySelector('[data-verify-nav="prev"]').disabled
                        && !a.querySelector('[data-verify-nav="next"]').disabled;"""))
                .as("pierwsza karta: Poprzedni disabled, Następny enabled")
                .isEqualTo(true);

        // (4) Nawigacja z wnętrza karty działa i przesuwa aktywność w obie strony.
        long total = (Long) js.executeScript(
                "return document.querySelectorAll('#verify-queue .verify-row').length;");
        js.executeScript(CLICK_ACTIVE_NEXT_JS);
        wait.until(d -> ("Karta 2 z " + total).equals(js.executeScript(ACTIVE_POS_JS)));
        js.executeScript(CLICK_ACTIVE_PREV_JS);
        wait.until(d -> ("Karta 1 z " + total).equals(js.executeScript(ACTIVE_POS_JS)));

        // (5) Widok mobilny (390px): brak poziomego przewijania; stopka renderuje się i ma wysokość.
        org.openqa.selenium.Dimension before = driver.manage().window().getSize();
        try {
            driver.manage().window().setSize(new org.openqa.selenium.Dimension(390, 844));
            awaitPageSettled();
            assertThat((Boolean) js.executeScript("return document.body.scrollWidth <= window.innerWidth + 1;"))
                    .as("brak poziomego overflowu w widoku mobilnym (390px)")
                    .isEqualTo(true);
            assertThat((Boolean) js.executeScript("""
                    var a = document.querySelector('#verify-queue .verify-row.is-active');
                    var f = a ? a.querySelector('.verify-footer') : null;
                    return !!f && f.getBoundingClientRect().height > 0;"""))
                    .as("stopka aktywnej karty renderuje się na mobile")
                    .isEqualTo(true);
        } finally {
            driver.manage().window().setSize(before);
        }

        // (5b) Szeroki ekran (1440px): kontener TRZYMA marginesy boczne — wycentrowana
        //      kolumna, a nie treść rozlana do samych krawędzi (regresja `max-width: none`
        //      z mobile-first pass; Pico od 1280px zawęża .container do 1200px).
        try {
            driver.manage().window().setSize(new org.openqa.selenium.Dimension(1440, 900));
            awaitPageSettled();
            assertThat((Boolean) js.executeScript("""
                    var c = document.querySelector('.verify-ai-page .container');
                    if (!c) { return false; }
                    var cs = getComputedStyle(c);
                    return cs.maxWidth !== 'none'
                            && c.getBoundingClientRect().width < window.innerWidth - 40;"""))
                    .as("szeroki ekran: kontener zawężony do kolumny (marginesy boczne)")
                    .isEqualTo(true);
        } finally {
            driver.manage().window().setSize(before);
        }

        // (6) Widok raportu jest smukly: bez listy muzykow i bez pewnosci modelu —
        //     pozostaja tylko glos, strony i akcje (decyzja z przegladu UX).
        Boolean slimOk = (Boolean) js.executeScript(
                "var row = document.querySelector('#verify-queue .verify-row.is-active');"
                        + "return !!row"
                        + " && !row.querySelector('.verify-members')"
                        + " && !row.querySelector('.verify-conf');");
        assertThat(slimOk).as("karta raportu: bez czlonkow zespolu i bez procentu AI").isEqualTo(true);

    }

    @Test
    @DisplayName("skrócenie zakresu JUŻ PRZYJĘTEGO głosu → aktualizacja partii, nie 400; strona luki do oznaczenia")
    void correctionOfAlreadyAcceptedVoiceUpdatesPart() throws Exception {
        // Regresja prod 2026-11-21 („Amerland”: AI wyznaczyła „Partytura” na 1–14, user skracając
        // do 1–13 dostawał 400 „nachodzi na partię str. 1–14 („Partytura”)” — własna partia
        // blokowała własną korektę). Analogicznie tu: Tuba E już zaakceptowana na 5–7.
        seedSucceededAnalysis();
        jdbcTemplate.update("""
                INSERT INTO composition_instruments
                    (composition_id, instrument_id, instrument_role, page_from, page_to,
                     score_file_id, source, confidence_score, verified_by, verified_at,
                     created_at, updated_at)
                VALUES (?, ?, 'Tuba E', 5, 7, ?, 'AI', 0.85, 'seed', CURRENT_TIMESTAMP,
                        CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)""",
                compositionId, resolvedSaxInstrumentId, scoreFileId);

        loginAndNavigateTo("/bands/1/compositions/" + compositionId);
        JavascriptExecutor js = (JavascriptExecutor) driver;
        WebDriverWait wait = new WebDriverWait(driver, WAIT);
        WebElement entry = wait.until(
                ExpectedConditions.visibilityOfElementLocated(org.openqa.selenium.By.id("ai-verify-entry")));
        entry.click();
        wait.until(ExpectedConditions.visibilityOfElementLocated(org.openqa.selenium.By.id("verify-queue")));

        long tubaIdx = rowIndexByRole(js, "Tuba E");
        assertThat(tubaIdx).isGreaterThanOrEqualTo(0L);
        // Dokładny id ze seedu — nie LIKE po nazwie (instruments nie czyszczony między testami).
        long instrumentId = raportClarinetId;

        // Korekta zakresu 5–7 → 5–6 + jawny wybór instrumentu → akceptacja = aktualizacja partii.
        js.executeScript("document.getElementById('fix-range-' + arguments[0]).value = '5-6';",
                Long.valueOf(tubaIdx));
        js.executeScript(
                "var s = document.getElementById('fix-inst-' + arguments[0]);"
                        + "s.value = arguments[1]; s.dispatchEvent(new Event('change', {bubbles: true}));",
                Long.valueOf(tubaIdx), String.valueOf(instrumentId));
        ((JavascriptExecutor) driver).executeScript(
                "document.getElementById('accept-row-' + arguments[0]).click();", Long.valueOf(tubaIdx));
        wait.until(d -> (Boolean) js.executeScript("""
                var li = Array.from(document.querySelectorAll('#verify-queue .verify-row'));
                return !!li[arguments[0]] && li[arguments[0]].classList.contains('is-accepted');""",
                Long.valueOf(tubaIdx)));

        assertThat(partCount()).as("korekta = aktualizacja istniejącej partii, zero nowych wierszy")
                .isEqualTo(1L);
        Map<String, Object> tuba = jdbcTemplate.queryForList(
                        "SELECT instrument_role, page_from, page_to FROM composition_instruments "
                                + "WHERE composition_id = ?",
                        compositionId).stream()
                .filter(p -> "Tuba E".equals(p.get("instrument_role"))).findFirst().orElseThrow();
        assertThat(String.valueOf(tuba.get("page_from"))).isEqualTo("5");
        assertThat(String.valueOf(tuba.get("page_to")))
                .as("zakres skorygowany 5–7 → 5–6 (przed naprawą: HTTP 400 „nachodzi na partię ...”)")
                .isEqualTo("6");

        // Strona 7 — zwolniona przez skrócony zakres — stała się kartą luki do oznaczenia.
        wait.until(d -> {
            Long g = (Long) js.executeScript(
                    "return document.querySelectorAll('#verify-queue .gap-card').length;");
            return g != null && g >= 1 ? g : 0L;
        });
        boolean gapCoversPage7 = (Boolean) js.executeScript("""
                return Array.from(document.querySelectorAll('#verify-queue .gap-card'))
                        .some(function (g) { return g.textContent.indexOf('7') >= 0; });""");
        assertThat(gapCoversPage7).as("strona 7 pojawiła się jako karta luki").isEqualTo(true);
    }

    @Test
    @DisplayName("oznaczenie luki „nie używam”: karta z przypinką + audyt w bazie; Przywróć przywraca lukę i czyści bazę")
    void unusedPageMarkingRoundtrip() throws Exception {
        seedSucceededAnalysis();
        loginAndNavigateTo("/bands/1/compositions/" + compositionId);
        JavascriptExecutor js = (JavascriptExecutor) driver;
        WebDriverWait wait = new WebDriverWait(driver, WAIT);
        WebElement entry = wait.until(
                ExpectedConditions.visibilityOfElementLocated(org.openqa.selenium.By.id("ai-verify-entry")));
        entry.click();
        wait.until(ExpectedConditions.visibilityOfElementLocated(org.openqa.selenium.By.id("verify-queue")));

        // Seed nie ma przyjętych partii → cała przestrzeń 1–10 jest jedną kartą luki.
        boolean gapCardPresent = (Boolean) js.executeScript("""
                var g = Array.from(document.querySelectorAll('#verify-queue .gap-card'))
                        .find(function (g) { return g.dataset.gapFrom === '1' && g.dataset.gapTo === '10'; });
                return !!g;""");
        assertThat(gapCardPresent).as("niepokryte strony renderują się jako karta luki już na starcie").isTrue();

        // (1) „Nie używam tych stron” → POST /pages/exclude: karta dostaje przypinkę, audyt leci do bazy.
        js.executeScript("""
                var g = Array.from(document.querySelectorAll('#verify-queue .gap-card'))
                        .find(function (g) { return g.dataset.gapFrom === '1' && g.dataset.gapTo === '10'; });
                g.querySelector('.gap-unused-btn').click();""");
        wait.until(d -> (Boolean) js.executeScript("""
                var g = Array.from(document.querySelectorAll('#verify-queue .gap-card'))
                        .find(function (g) { return g.dataset.gapFrom === '1' && g.dataset.gapTo === '10'; });
                return !!g && g.classList.contains('gap-excluded')
                        && !!g.querySelector('.verify-exclbadge');"""));
        Map<String, Object> exclusion = jdbcTemplate.queryForList("""
                SELECT page_from, page_to, marked_by FROM score_page_exclusions
                WHERE composition_id = ? AND score_file_id = ?""", compositionId, scoreFileId)
                .stream().findFirst().orElseThrow();
        assertThat(String.valueOf(exclusion.get("page_from"))).isEqualTo("1");
        assertThat(String.valueOf(exclusion.get("page_to"))).isEqualTo("10");
        assertThat(Objects.toString(exclusion.get("marked_by")))
                .as("oznaczenie niesie parę audytową (autor)").isNotEmpty();

        // (2) „Przywróć” → POST /pages/restore: znaczenie znika i z karty, i z bazy (odwracalność).
        js.executeScript("""
                var g = Array.from(document.querySelectorAll('#verify-queue .gap-card'))
                        .find(function (g) { return g.dataset.gapFrom === '1' && g.dataset.gapTo === '10'; });
                g.querySelector('.gap-restore-btn').click();""");
        wait.until(d -> (Boolean) js.executeScript("""
                var g = Array.from(document.querySelectorAll('#verify-queue .gap-card'))
                        .find(function (g) { return g.dataset.gapFrom === '1' && g.dataset.gapTo === '10'; });
                return !!g && !g.classList.contains('gap-excluded')
                        && !!g.querySelector('.gap-unused-btn');"""));
        long marksLeft = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM score_page_exclusions WHERE composition_id = ? AND score_file_id = ?""",
                Long.class, compositionId, scoreFileId);
        assertThat(marksLeft).as("przywrócenie usuwa oznaczenie z bazy (działanie w pełni odwracalne)").isEqualTo(0L);
    }

    @Test
    @DisplayName("bez zakończonej analizy: brak linku wejściowego; raport renderuje stan pusty")
    void emptyStateWithoutAnalysis() throws Exception {
        seedCompositionWithoutAnalysis();
        loginAndNavigateTo("/bands/1/compositions/" + compositionId);
        JavascriptExecutor js = (JavascriptExecutor) driver;
        WebDriverWait wait = new WebDriverWait(driver, WAIT);
        wait.until(ExpectedConditions.invisibilityOfElementLocated(org.openqa.selenium.By.id("ai-verify-entry")));
        // Nawet przy bezpośrednim adresie strona musi dać stan pusty, nie 500.
        driver.get(baseUrl() + "/bands/1/compositions/" + compositionId + "/verify-ai");
        WebElement empty = wait.until(ExpectedConditions.presenceOfElementLocated(org.openqa.selenium.By.cssSelector(".verify-empty")));
        assertThat(empty.getText()).contains("Brak gotowej propozycji AI");
    }

    @Test
    @DisplayName("raport spójności: długie trzymanie miniatury nie wzywa menu kontekstowego (mobile)")
    void thumbLongPress_doesNotInvokeNativeContextMenu() throws Exception {
        seedSucceededAnalysis();
        loginAndNavigateTo("/bands/1/compositions/" + compositionId);
        JavascriptExecutor js = (JavascriptExecutor) driver;
        WebDriverWait wait = new WebDriverWait(driver, WAIT);

        WebElement entry = wait.until(ExpectedConditions.visibilityOfElementLocated(org.openqa.selenium.By.id("ai-verify-entry")));
        entry.click();
        wait.until(ExpectedConditions.visibilityOfElementLocated(org.openqa.selenium.By.id("verify-queue")));

        // Warstwa miniaturki: contextmenu musłoby być zablokowane, inaczej na mobile dłuęsze trzymanie
        // otwiera natywne menu i zasłania podgląd.
        Boolean queueSuppressed = (Boolean) js.executeScript(
                "var el = document.querySelector('#verify-queue img');"
                        + "if (!el) { return null; }"
                        + "var ev = new MouseEvent('contextmenu', {bubbles: true, cancelable: true});"
                        + "el.dispatchEvent(ev); return ev.defaultPrevented;");
        assertThat(queueSuppressed).as("menu kontekstowe na miniaturce nut musi być zablokowane").isEqualTo(true);

        // Warstwa pełnoekranowa (aktywna w ciągu trzymania) — ten sam obowiązek blokady.
        Boolean zoomSuppressed = (Boolean) js.executeScript(
                "var el = document.getElementById('verify-zoom');"
                        + "if (!el) { return null; }"
                        + "var ev = new MouseEvent('contextmenu', {bubbles: true, cancelable: true});"
                        + "el.dispatchEvent(ev); return ev.defaultPrevented;");
        assertThat(zoomSuppressed).as("menu kontekstowe na powiększonym podglądzie musi być zablokowane").isEqualTo(true);

        // CSS: touch-callout/selection w ciągu tego samego bloku — regresja stylu teŤ podlega kontroli.
        Boolean stylesOff = (Boolean) js.executeScript(
                "var el = document.querySelector('#verify-queue img');"
                        + "if (!el) { return null; }"
                        + "var cs = window.getComputedStyle(el);"
                        + "return (cs.webkitTouchCallout || 'none') === 'none' && cs.userSelect === 'none';");
        assertThat(stylesOff).as("miniaturka musi mieć wycięty touch-callout i selection").isEqualTo(true);
    }

    @Test
    @DisplayName("ponowne otwarcie raportu: przyjęte głosy od razu oznaczone (zaznaczenie, zakres i wybór instrumentu z partii); licznik startuje od przyjętych, nie od zera")
    void reopenedReportReflectsAcceptedVoices() throws Exception {
        seedSucceededAnalysis();
        // Dwa głosy zaakceptowane z raportu w POPRZEDNIEJ sesji (regresja zgłoszenia użytkownika:
        // po powrocie widok pokazywał „Przyjęte: 0 z N” mimo przyjętych partii). Jeden dosłownie
        // („Saksofon altowy” — AI 9–10 = przyjęte 9–10), drugi z korektą („Trąbka I” — AI 2–4 → przyjęte 3–4).
        jdbcTemplate.update(
                "INSERT INTO composition_instruments (composition_id, instrument_id, instrument_role,"
                        + " page_from, page_to, score_file_id, source, confidence_score, verified_by,"
                        + " verified_at, created_at, updated_at)"
                        + " VALUES (?, ?, 'Saksofon altowy', 9, 10, ?, 'HYBRID', 0.8, 'seed',"
                        + " CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                compositionId, resolvedSaxInstrumentId, scoreFileId);
        jdbcTemplate.update(
                "INSERT INTO composition_instruments (composition_id, instrument_id, instrument_role,"
                        + " page_from, page_to, score_file_id, source, confidence_score, verified_by,"
                        + " verified_at, created_at, updated_at)"
                        + " VALUES (?, ?, 'Trąbka I', 3, 4, ?, 'HYBRID', 0.9, 'seed',"
                        + " CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                compositionId, raportClarinetId, scoreFileId);

        loginAndNavigateTo("/bands/1/compositions/" + compositionId);
        driver.get(baseUrl() + "/bands/1/compositions/" + compositionId + "/verify-ai");
        JavascriptExecutor js = (JavascriptExecutor) driver;
        WebDriverWait wait = new WebDriverWait(driver, WAIT);
        wait.until(ExpectedConditions.visibilityOfElementLocated(org.openqa.selenium.By.id("verify-queue")));

        // (1) Oba przyjęte głosy renderowane jako „przyjęte” od razu po rysunku — bez ponownego klikania.
        long saxIdx = rowIndexByRole(js, "Saksofon altowy");
        long trumpetIdx = rowIndexByRole(js, "Trąbka I");
        assertThat(saxIdx).isGreaterThanOrEqualTo(0L);
        assertThat(trumpetIdx).isGreaterThanOrEqualTo(0L);

        Boolean saxChipPresent = (Boolean) js.executeScript(
                "var li = document.querySelectorAll('#verify-queue .verify-row')[arguments[0]];"
                        + "return !!li && !!li.querySelector('.verify-accept-chip');", Long.valueOf(saxIdx));
        assertThat(saxChipPresent).as("głos przyjęty dosłownie: chip stanów w nagłówku (bez ponownego klikania)").isEqualTo(true);

        String saxPrefill = (String) js.executeScript(
                "var li = document.querySelectorAll('#verify-queue .verify-row')[arguments[0]];"
                        + "var ins = li.querySelector('input[type=text]');"
                        + "return (ins ? ins.value : '') + '|' + li.querySelector('select').value;", Long.valueOf(saxIdx));
        assertThat(saxPrefill).as("pole korekty pre-wczytane z ostatecznych wartości przyjętych partii (jeden zapis zakresu)")
                .contains("9-10").contains(String.valueOf(resolvedSaxInstrumentId));

        String saxChip = (String) js.executeScript(
                "return document.querySelectorAll('#verify-queue .verify-row')[arguments[0]]"
                        + ".querySelector('.verify-accept-chip').textContent;", Long.valueOf(saxIdx));
        assertThat(saxChip).as("chip niesie ostateczny zakres i instrument z partii")
                .contains("Przyjęte").contains("s. 9\u201310").contains("\u201e" + resolvedSaxTag + "\u201d");

        String trumpetChip = (String) js.executeScript(
                "return document.querySelectorAll('#verify-queue .verify-row')[arguments[0]]"
                        + ".querySelector('.verify-accept-chip').textContent;", Long.valueOf(trumpetIdx));
        assertThat(trumpetChip).as("korekta AI widoczna: zakres ostateczny (3\u20134), nie sugestia (2\u20134)")
                .contains("Przyjęte").contains("korygowano zakres").contains("s. 3\u20134");

        // (2) Korekta przyjętego głosu pozostaje możliwa („Amerland”): akcja włączona;
        // instrument już przyjęty — pre-wczytany także jako dane wyjściowe akcji.
        Boolean trumpetPrefillOk = (Boolean) js.executeScript(
                "var li = document.querySelectorAll('#verify-queue .verify-row')[arguments[0]];"
                        + "var btn = li.querySelector('.verify-accept-btn');"
                        + "return !btn.disabled && btn.getAttribute('data-instrument') === arguments[1]"
                        + " && li.querySelector('select').value === arguments[1];",
                Long.valueOf(trumpetIdx), String.valueOf(raportClarinetId));
        assertThat(trumpetPrefillOk).as("przyjęty głos: akcja możliwa, instrument z partii w selekcie i akcji").isEqualTo(true);

        // (3) Głos NIEPRZYJĘTY pozostaje aktywny (akcja możliwa, chipu brak).
        long tubaIdx = rowIndexByRole(js, "Tuba E");
        Boolean tubaOpen = (Boolean) js.executeScript(
                "var li = document.querySelectorAll('#verify-queue .verify-row')[arguments[0]];"
                        + "return !!li && !li.querySelector('.verify-accept-chip')"
                        + " && !li.querySelector('.verify-accept-btn').disabled;", Long.valueOf(tubaIdx));
        assertThat(tubaOpen).as("nieprzyjęty głos: bez znaczenia przyjęcia, akcja dostępna").isEqualTo(true);

        // (4) Sygnał „brak mapowania” nie kłóci się ze stanem „przyjęte” głosu bez mapowania AI.
        boolean trumpetNoMiss = !(Boolean) js.executeScript(
                "return !!document.querySelectorAll('#verify-queue .verify-row')[arguments[0]]"
                        + ".querySelector('.verify-tagmiss');", Long.valueOf(trumpetIdx));
        assertThat(trumpetNoMiss).as("głos przyjęty: sygnał „brak mapowania” stłumiony").isEqualTo(true);

        // (5) Licznik przyjętych startuje od stanu serwera — nie od zera;
        // po rozszerzeniu kolejki o karty luk docelowo „2 z 6”.
        String counter = wait.until(d -> {
            org.openqa.selenium.WebElement c = d.findElement(org.openqa.selenium.By.cssSelector("#verify-queue .verify-count"));
            String t = c.getText();
            return t.contains("z") ? t : null;
        });
        assertThat(counter).as("licznik po ponownym otwarzeniu").contains("Przyjęte: 2");

        // Baza: zero dubli — raport jest stanem tylko-do-odczytu dla przyjętych partii.
        assertThat(partCount()).isEqualTo(2L);
    }

    @Test
    @DisplayName("etap przyjmowania głosów: „Ten głos nie będzie używany” bezpośrednio na karcie głosu — odwracalne; na głosie przyjętym akcji brak")
    void unusedVoiceButtonOnAcceptanceStage() throws Exception {
        seedSucceededAnalysis();
        // Głos przyjęty w poprzedniej sesji (chip na karcie) — na nim akcja „nie używam” nie może istnieć.
        jdbcTemplate.update(
                "INSERT INTO composition_instruments (composition_id, instrument_id, instrument_role,"
                        + " page_from, page_to, score_file_id, source, confidence_score, verified_by,"
                        + " verified_at, created_at, updated_at)"
                        + " VALUES (?, ?, 'Saksofon altowy', 9, 10, ?, 'HYBRID', 0.85, 'seed',"
                        + " CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                compositionId, resolvedSaxInstrumentId, scoreFileId);

        loginAndNavigateTo("/bands/1/compositions/" + compositionId);
        driver.get(baseUrl() + "/bands/1/compositions/" + compositionId + "/verify-ai");
        JavascriptExecutor js = (JavascriptExecutor) driver;
        WebDriverWait wait = new WebDriverWait(driver, WAIT);
        wait.until(ExpectedConditions.visibilityOfElementLocated(org.openqa.selenium.By.id("verify-queue")));

        // Wzajemna wykluczalność: karta głosu PRZYJĘTEGO nie oferuje oznaczenia „nie używam”.
        Boolean acceptedRowsWithoutBtn = (Boolean) js.executeScript(
                "var rows = Array.prototype.filter.call(document.querySelectorAll('#verify-queue .verify-row'),"
                        + " function (li) { return !!li.querySelector('.verify-accept-chip'); });"
                        + "return rows.length > 0 && rows.every(function (li) {"
                        + "      return !li.querySelector('button.voice-exclude-btn'); });");
        assertThat(acceptedRowsWithoutBtn).as("głos przyjęty: brak akcji „nie używam”").isEqualTo(true);

        // Karta głosu do oznaczenia: pierwszy wiersz z aktywnym przyciskiem (lista przycisków
        // pomija głosy przyjęte — indeks przycisku ≠ indeks wiersza, więc zawsze operuję na SWYM wierszu).
        Boolean rowFound = (Boolean) js.executeScript(
                "var rows = Array.prototype.slice.call(document.querySelectorAll('#verify-queue .verify-row'));"
                        + "var li = null;"
                        + "for (var i = 0; i < rows.length; i++) { if (rows[i].querySelector('button.voice-exclude-btn')) { li = rows[i]; break; } }"
                        + "if (!li) { return false; }"
                        + "window.__verifyRowUnderTest = li;"
                        + "return true;");
        assertThat(rowFound).as("karta głosu z akcją „nie używam” dostępna").isEqualTo(true);

        // Oznaczenie → wiersz w score_page_exclusions + wizualny stan karty (klasa + chip).
        js.executeScript("window.__verifyRowUnderTest.querySelector('button.voice-exclude-btn').click();");
        waitForVoiceExcludeState(js, true);
        Integer exCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM score_page_exclusions", Integer.class);
        assertThat(exCount).as("znaczenie „nie używam” zapisane po stronie serwera").isEqualTo(1);

        // Odwrócenie: „Przywróć ten głos” → znaczenie znika z tabeli i ze stanu karty.
        js.executeScript("window.__verifyRowUnderTest.querySelector('button.voice-exclude-btn').click();");
        waitForVoiceExcludeState(js, false);
        Integer exCount2 = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM score_page_exclusions", Integer.class);
        assertThat(exCount2).as("po „Przywróć” znaczenie znika z tabeli").isEqualTo(0);
    }

    // ───────────── Jedno pole zakresu stron — składnia jak w druku („9-10", „9 -10", „3,6", „9") ─────────────

    @Test
    @DisplayName("pole zakresu: „9-10” = przyjęcie głosu na tym zakresie (jeden zapis zamiast dwóch pól)")
    void rangeField_acceptsContinuousRange() throws Exception {
        seedSucceededAnalysis();
        loginAndNavigateTo("/bands/1/compositions/" + compositionId);
        JavascriptExecutor js = (JavascriptExecutor) driver;
        WebDriverWait wait = new WebDriverWait(driver, WAIT);
        WebElement entry = wait.until(
                ExpectedConditions.visibilityOfElementLocated(org.openqa.selenium.By.id("ai-verify-entry")));
        entry.click();
        wait.until(ExpectedConditions.visibilityOfElementLocated(org.openqa.selenium.By.id("verify-queue")));

        long idx = rowIndexByRole(js, "Saksofon altowy");
        assertThat(idx).isGreaterThanOrEqualTo(0L);
        js.executeScript("document.getElementById('fix-range-' + arguments[0]).value = '9-10';", Long.valueOf(idx));
        js.executeScript("document.getElementById('accept-row-' + arguments[0]).click();", Long.valueOf(idx));
        wait.until(d -> (Boolean) js.executeScript(
                "return !!document.querySelectorAll('#verify-queue .verify-row')[arguments[0]]"
                        + ".classList.contains('is-accepted');",
                Long.valueOf(idx)));

        Map<String, Object> part = jdbcTemplate.queryForList(
                        "SELECT page_from, page_to FROM composition_instruments WHERE composition_id = ?",
                        compositionId).stream().findFirst().orElseThrow();
        assertThat(String.valueOf(part.get("page_from"))).as("„9-10” → strona od").isEqualTo("9");
        assertThat(String.valueOf(part.get("page_to"))).as("„9-10” → strona do").isEqualTo("10");
    }

    @Test
    @DisplayName("pole zakresu: samotna cyfra „9” (także otoczona spacjami) = przyjęcie pojedynczej strony")
    void rangeField_acceptsSinglePage() throws Exception {
        seedSucceededAnalysis();
        loginAndNavigateTo("/bands/1/compositions/" + compositionId);
        JavascriptExecutor js = (JavascriptExecutor) driver;
        WebDriverWait wait = new WebDriverWait(driver, WAIT);
        WebElement entry = wait.until(
                ExpectedConditions.visibilityOfElementLocated(org.openqa.selenium.By.id("ai-verify-entry")));
        entry.click();
        wait.until(ExpectedConditions.visibilityOfElementLocated(org.openqa.selenium.By.id("verify-queue")));

        long idx = rowIndexByRole(js, "Saksofon altowy");
        assertThat(idx).isGreaterThanOrEqualTo(0L);
        js.executeScript("document.getElementById('fix-range-' + arguments[0]).value = ' 9 ';", Long.valueOf(idx));
        js.executeScript("document.getElementById('accept-row-' + arguments[0]).click();", Long.valueOf(idx));
        wait.until(d -> (Boolean) js.executeScript(
                "return !!document.querySelectorAll('#verify-queue .verify-row')[arguments[0]]"
                        + ".classList.contains('is-accepted');",
                Long.valueOf(idx)));

        Map<String, Object> part = jdbcTemplate.queryForList(
                        "SELECT page_from, page_to FROM composition_instruments WHERE composition_id = ?",
                        compositionId).stream().findFirst().orElseThrow();
        assertThat(String.valueOf(part.get("page_from"))).as("„9” → strona od").isEqualTo("9");
        assertThat(String.valueOf(part.get("page_to"))).as("„9” → pojedyncza strona").isEqualTo("9");
    }

    /** Dwa głosy tego samego tagu: puzon basowy s. 3–4, wiolinowy s. 6–7 (scenariusz puzonów z 2026-12-28). */
    private void seedTwoVoicesSameTag() throws Exception {
        String title = "Puzony UI-" + UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO compositions (title, description, composer, arranger, status, band_id, created_at, updated_at) VALUES (?, 'UX — dwa głosy jednego tagu', null, null, 'DRAFT', 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                title);
        compositionId = jdbcTemplate.queryForObject(
                "SELECT id FROM compositions WHERE band_id = 1 AND title = ?", Long.class, title);
        Path pdf = Path.of(System.getProperty("java.io.tmpdir"), "windband-verify-report", UUID.randomUUID() + ".pdf");
        Files.createDirectories(pdf.getParent());
        Files.write(pdf, new byte[] {0x25, 0x50, 0x44, 0x46});
        jdbcTemplate.update(
                "INSERT INTO score_files (composition_id, mime_type, size_bytes, sha256, storage_path, original_name, page_count, created_at) VALUES (?, 'application/pdf', 1024, 'cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc', ?, 'Dwa puzony.pdf', ?, CURRENT_TIMESTAMP)",
                compositionId, pdf.toString(), PAGE_COUNT);
        scoreFileId = jdbcTemplate.queryForObject(
                "SELECT id FROM score_files WHERE composition_id = ?", Long.class, compositionId);
        String tag = "Puzony testowe " + UUID.randomUUID().toString().substring(0, 6);
        Path artifact = Path.of(System.getProperty("java.io.tmpdir"), "windband-verify-report",
                UUID.randomUUID() + "_arrangement.json");
        Files.writeString(artifact, "[{\"role\":\"Puzon basowy\",\"teamTag\":\"" + tag + "\","
                + "\"pageFrom\":3,\"pageTo\":4,\"confidence\":0.9},"
                + "{\"role\":\"Puzon wiolinowy\",\"teamTag\":\"" + tag + "\","
                + "\"pageFrom\":6,\"pageTo\":7,\"confidence\":0.88}]");
        jdbcTemplate.update(
                "INSERT INTO score_analysis (composition_id, score_file_id, phase, runner_ref, error_message, arrangement_json_path, arrangement_musicxml_path, arrangement_mid_path, validation_txt_path, started_at, finished_at, created_at) VALUES (?, ?, 'SUCCEEDED', 'sa-job-verify', NULL, ?, NULL, NULL, NULL, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                compositionId, scoreFileId, artifact.toString());
        sameTagInstrumentId = createTestBand1Instrument(tag, 96);
    }

    @Test
    @DisplayName("pole zakresu: „3,6” = DWA osobne przyjęcia (każdy wpis w swoim głosie tego samego tagu)")
    void rangeField_commaList_splitsIntoSeparateAcceptances() throws Exception {
        seedTwoVoicesSameTag();
        loginAndNavigateTo("/bands/1/compositions/" + compositionId);
        JavascriptExecutor js = (JavascriptExecutor) driver;
        WebDriverWait wait = new WebDriverWait(driver, WAIT);
        WebElement entry = wait.until(
                ExpectedConditions.visibilityOfElementLocated(org.openqa.selenium.By.id("ai-verify-entry")));
        entry.click();
        wait.until(ExpectedConditions.visibilityOfElementLocated(org.openqa.selenium.By.id("verify-queue")));

        long idx = rowIndexByRole(js, "Puzon basowy");
        assertThat(idx).as("karta głosu „Puzon basowy” musi istnieć").isGreaterThanOrEqualTo(0L);
        js.executeScript("document.getElementById('fix-range-' + arguments[0]).value = '3,6';", Long.valueOf(idx));
        js.executeScript("document.getElementById('accept-row-' + arguments[0]).click();", Long.valueOf(idx));
        wait.until(d -> (Boolean) js.executeScript(
                "var li = Array.from(document.querySelectorAll('#verify-queue .verify-row:not(.gap-card)'));"
                        + "return li.length >= 2 && li.every(function (r) { return r.classList.contains('is-accepted'); });"));

        List<Map<String, Object>> parts = jdbcTemplate.queryForList(
                        "SELECT instrument_role, page_from, page_to, instrument_id FROM composition_instruments "
                                + "WHERE composition_id = ? ORDER BY page_from",
                        compositionId);
        assertThat(parts)
                .as("lista po przecinku = osobne przyjęcia (nie łączenie w jeden ciągły zakres 3–6)")
                .extracting(p -> p.get("instrument_role") + ":" + p.get("page_from") + "-" + p.get("page_to"))
                .containsExactly("Puzon basowy:3-3", "Puzon wiolinowy:6-6");
        assertThat(parts).allSatisfy(pp -> assertThat(pp.get("instrument_id")).isEqualTo(sameTagInstrumentId));
    }

    @Test
    @DisplayName("pole zakresu: litera i strona poza plikiem → błąd inline, nic nie jest przyjmowane")
    void rangeField_invalidSpec_rejectedWithInlineError() throws Exception {
        seedSucceededAnalysis();
        loginAndNavigateTo("/bands/1/compositions/" + compositionId);
        JavascriptExecutor js = (JavascriptExecutor) driver;
        WebDriverWait wait = new WebDriverWait(driver, WAIT);
        WebElement entry = wait.until(
                ExpectedConditions.visibilityOfElementLocated(org.openqa.selenium.By.id("ai-verify-entry")));
        entry.click();
        wait.until(ExpectedConditions.visibilityOfElementLocated(org.openqa.selenium.By.id("verify-queue")));

        long idx = rowIndexByRole(js, "Saksofon altowy");
        assertThat(idx).isGreaterThanOrEqualTo(0L);
        js.executeScript("document.getElementById('fix-range-' + arguments[0]).value = 'abc';", Long.valueOf(idx));
        js.executeScript("document.getElementById('accept-row-' + arguments[0]).click();", Long.valueOf(idx));
        String statusText = wait.until(d -> (String) js.executeScript(
                "var st = document.getElementById('row-status-' + arguments[0]);"
                        + "return st && st.textContent.trim() ? st.textContent.trim() : null;",
                Long.valueOf(idx)));
        assertThat(statusText).as("błąd podany inline, tuż przy polu").isNotEmpty();
        boolean accepted = (Boolean) js.executeScript(
                "return !!document.querySelectorAll('#verify-queue .verify-row')[arguments[0]]"
                        + ".classList.contains('is-accepted');",
                Long.valueOf(idx));
        assertThat(accepted).as("zła składnia nie akceptuje głosu").isFalse();
        assertThat(partCount()).isEqualTo(0L);

        // Strona 15 > pageCount (10) → również błąd, partii nadal brak.
        js.executeScript("document.getElementById('fix-range-' + arguments[0]).value = '15';", Long.valueOf(idx));
        js.executeScript("document.getElementById('accept-row-' + arguments[0]).click();", Long.valueOf(idx));
        wait.until(d -> (Boolean) js.executeScript(
                "var st = document.getElementById('row-status-' + arguments[0]);"
                        + "return st && st.textContent.trim().length > 0;",
                Long.valueOf(idx)));
        assertThat(partCount()).as("zakres poza stronami pliku nie tworzy partii").isEqualTo(0L);
    }

    private void waitForVoiceExcludeState(JavascriptExecutor js, boolean expectedExcluded) throws Exception {
        long deadline = System.currentTimeMillis() + 15_000;
        while (System.currentTimeMillis() < deadline) {
            Boolean st = (Boolean) js.executeScript(
                    "var li = window.__verifyRowUnderTest;"
                            + "return !!li && li.classList.contains('voice-excluded') == arguments[0]"
                            + " && !!li.querySelector('.voice-exclude-chip') == arguments[0];",
                    Boolean.valueOf(expectedExcluded));
            if (Boolean.TRUE.equals(st)) { return; }
            awaitPageSettled();
        }
        String diag = (String) js.executeScript(
                "var li = window.__verifyRowUnderTest;"
                        + "if (!li) { return 'STALE ROW REF'; }"
                        + "var st = li.querySelector('[id^=row-status]');"
                        + "return 'class=' + li.className + ' | status=' + (st ? st.textContent : '(brak)') + ' | btn=' + (li.querySelector('button.voice-exclude-btn') || {}).textContent;");
        throw new AssertionError("Stan „nie używany” (" + expectedExcluded + ") po 15 s. DIAG: " + diag);
    }

    private void awaitPageSettled() {
        try {
            Thread.sleep(250);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void acceptRowByRoleOrSkip(JavascriptExecutor js, String role, long instrumentId) {
        long idx = rowIndexByRole(js, role);
        if (idx < 0) {
            return;
        }
        js.executeScript(
                "var s = document.getElementById('fix-inst-' + arguments[1]);"
                        + "if (s) { s.value = String(arguments[0]); s.dispatchEvent(new Event('change', {bubbles: true})); }",
                instrumentId, Long.valueOf(idx));
        js.executeScript("document.getElementById('accept-row-' + arguments[0]).click();", Long.valueOf(idx));
    }
}
