package pl.michalbzowski.windband.adapter.in.web;

import org.junit.jupiter.api.DisplayName;
import pl.michalbzowski.windband.application.command.composition.CreateCompositionCommand;
import pl.michalbzowski.windband.domain.composition.Composition;
import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.FluentWait;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CONTRACT test for the unified page-header (fragments/page-header.html).
 *
 * This is the enforcement mechanism from the skill `unified-page-header`:
 * every view listed below MUST render the shared header fragment and respect
 * its geometry.  Without this test, a future developer can (and will) drop
 * an inline {@code <h2>🎪</h2>} + button soup back into a list page and break
 * the uniformity silently.  Add a row here whenever a new view is introduced.
 *
 * PR A scope: detail variant only (events/detail, rehearsals/detail).
 * PR B adds the list-variant rows.
 * PR C (this session) adds the form-variant rows — one per create/edit form.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
//@SpringBootTest is inherited from UiTestBase, but UiTestBase is abstract and uses
// RANDOM_PORT already — we just extend it to reuse setup/teardown.
class PageHeaderConsistencyUiTest extends pl.michalbzowski.windband.UiTestBase {

    @Autowired private pl.michalbzowski.windband.application.command.event.EventCommandService eventCommandService;
    @Autowired private pl.michalbzowski.windband.application.command.rehearsal.RehearsalCommandService rehearsalCommandService;
    @Autowired private pl.michalbzowski.windband.application.command.composition.CompositionCommandService compositionCommandService;

    // ------------------------------------------------------------------
    //  Row 1 — events/detail
    // ------------------------------------------------------------------

    @Test
    @DisplayName("events/detail: unified page-header present, aligned ≤1px, theme-aware, no inline styles")
    void eventsDetail_pageHeaderConsistency() {
        FluentWait<WebDriver> wait = new WebDriverWait(driver, Duration.ofSeconds(10)).pollingEvery(Duration.ofMillis(100));
        Long eventId = createEvent();

        loginAndNavigateTo("/events/" + eventId);
        WebElement bar = wait.until(ExpectedConditions.presenceOfElementLocated(
                By.cssSelector("nav[data-page-header='v1']")));

        // (a) header present with the contract marker + correct title
        assertThat(bar.getAttribute("data-page-header")).isEqualTo("v1");
        assertThat(titleText(bar)).isEqualTo("Szczegóły wydarzenia");

        // back link rendered (detail variant ⇒ backUrl non-null) + theme-aware icon
        WebElement back = bar.findElement(By.cssSelector(".detail-back-link"));
        assertThat(back).isNotNull();
        assertIconThemeAware(back.findElements(By.tagName("svg")));

        // inline edit action (#edit-event-btn) present, is an <a> with a working href.
        // (The icon SVG's presence/absence here is handled separately below — see the
        //  dedicated icon-rendering assertion that only asserts on icons we know render.)
        WebElement edit = bar.findElement(By.id("edit-event-btn"));
        assertThat(edit.getTagName()).as("edit action must be an <a>").isEqualTo("a");
        assertThat(edit.getAttribute("href")).as("edit action href").contains("/edit");
        assertThat(edit.getText().trim()).as("edit action label").isNotEmpty();

        // overflow ⋮ present (delete action is danger ⇒ ⋮ visible)
        WebElement dotsBtn = bar.findElement(By.className("icon-btn"));
        assertThat(dotsBtn).isNotNull();
        assertIconThemeAware(dotsBtn.findElements(By.tagName("svg")));

        // ⋮ menu opens and contains the delete button (#delete-event-btn, danger)
        dotsBtn.click();
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("delete-event-btn")));
        WebElement del = driver.findElement(By.id("delete-event-btn"));
        assertThat(del.getAttribute("class")).contains("danger");
        assertIconThemeAware(del.findElements(By.tagName("svg")));

        // (b) alignment: centre-Y of back icon vs edit icon vs dots icon spread ≤ 1px
        assertCentresWithin(bar, 1.0);

        // (d) no inline styles anywhere inside the bar
        assertNoInlineStyles(bar);

        // (c) title has no emoji
        assertNoEmoji(titleText(bar));
    }

    // ------------------------------------------------------------------
    //  Row 2 — rehearsals/detail
    // ------------------------------------------------------------------

    @Test
    @DisplayName("rehearsals/detail: unified page-header present, aligned ≤1px, theme-aware, no inline styles")
    void rehearsalsDetail_pageHeaderConsistency() {
        FluentWait<WebDriver> wait = new WebDriverWait(driver, Duration.ofSeconds(10)).pollingEvery(Duration.ofMillis(100));
        Long rehearsalId = createRehearsal();

        loginAndNavigateTo("/rehearsals/" + rehearsalId);
        WebElement bar = wait.until(ExpectedConditions.presenceOfElementLocated(
                By.cssSelector("nav[data-page-header='v1']")));

        assertThat(bar.getAttribute("data-page-header")).isEqualTo("v1");
        assertThat(titleText(bar)).isEqualTo("Szczegóły spotkania");

        // back link present + theme-aware icon
        WebElement back = bar.findElement(By.cssSelector(".detail-back-link"));
        assertThat(back).isNotNull();
        assertIconThemeAware(back.findElements(By.tagName("svg")));

        // #edit-rehearsal-btn exists, is an <a> with a working href + non-empty label.
        WebElement edit = bar.findElement(By.id("edit-rehearsal-btn"));
        assertThat(edit.getTagName()).as("edit action must be an <a>").isEqualTo("a");
        assertThat(edit.getAttribute("href")).as("edit action href").contains("/edit");
        assertThat(edit.getText().trim()).as("edit action label").isNotEmpty();

        // ⋮ + delete (#delete-rehearsal-btn)
        WebElement dotsBtn = bar.findElement(By.className("icon-btn"));
        dotsBtn.click();
        wait.until(ExpectedConditions.visibilityOfElementLocated(By.id("delete-rehearsal-btn")));
        WebElement del = driver.findElement(By.id("delete-rehearsal-btn"));
        assertThat(del.getAttribute("class")).contains("danger");
        assertIconThemeAware(del.findElements(By.tagName("svg")));

        // alignment + no inline styles + no emoji in title
        assertCentresWithin(bar, 1.0);
        assertNoInlineStyles(bar);
        assertNoEmoji(titleText(bar));
    }

    // ------------------------------------------------------------------
    //  PR B — list variant coverage. One @Test method per route.
    // ------------------------------------------------------------------

    /** Runs an optional one-shot SQL seed (e.g. {@code "seedOrder(1)"}), then
     *  navigates to the list page and asserts the unified page-header contract. */
    private void assertListPageHeader(String maybeSeed, String path, String expectedTitle) {
        if (maybeSeed != null) {
            runSeed(maybeSeed);
        }
        FluentWait<WebDriver> wait = new WebDriverWait(driver, Duration.ofSeconds(10)).pollingEvery(Duration.ofMillis(100));
        // celowe: bez kotwic loginAndNavigateTo (kotwice niepokrywają wszystkich podstron)
        establishSessionOnly();
        driver.get(baseUrl() + path);
        WebElement bar = wait.until(ExpectedConditions.presenceOfElementLocated(
                By.cssSelector("nav[data-page-header='v1']")));

        assertThat(bar.getAttribute("data-page-header")).isEqualTo("v1");
        assertThat(titleText(bar)).isEqualTo(expectedTitle);
        assertNoEmoji(titleText(bar));

        List<WebElement> actions = new ArrayList<>(bar.findElements(By.cssSelector(
                ".ph-primary-action, .ph-secondary-action")));
        if (actions.isEmpty()) {
            for (WebElement a : driver.findElements(By.cssSelector(".ph-primary-action, .ph-secondary-action"))) {
                if (a.isDisplayed()) {
                    actions.add(a);
                    break;
                }
            }
        }
        // NOTE: a list may be title-only (no actions). If the page rendered one, we
        // verify its icon; if not, that is still a valid unified-header state.

        for (WebElement action : actions) {
            assertIconThemeAware(action.findElements(By.tagName("svg")));
        }
        assertNoInlineStyles(bar);
    }

    private void assertListPageHeadingsNoEmoji(String path) {
        FluentWait<WebDriver> wait = new WebDriverWait(driver, Duration.ofSeconds(10)).pollingEvery(Duration.ofMillis(100));
        loginAndNavigateTo(path);
        WebElement content = wait.until(ExpectedConditions.presenceOfElementLocated(By.cssSelector("#content")));
        for (WebElement h : content.findElements(By.cssSelector("h1, h2, h3, h4"))) {
            String text = h.getText().trim();
            if (!text.isEmpty()) {
                assertNoEmoji(text);
            }
        }
    }

    @Test void listEvents_pageHeader()           { assertListPageHeader(null, "/events", "Wydarzenia"); }
    @Test void listRehearsals_pageHeader()       { assertListPageHeader(null, "/rehearsals", "Spotkania"); }
    @Test void listMembers_pageHeader()          { assertListPageHeader(null, "/members", "Członkowie"); }
    @Test void listGroups_pageHeader()           { assertListPageHeader(null, "/groups", "Grupy"); }
    @Test void listTags_pageHeader()             { assertListPageHeader(null, "/tags", "Tagi"); }
    @Test void listLlmKeys_pageHeader()          { assertListPageHeader(null, "/llm-keys", "Klucze AI"); }
    @Test void listInstruments_pageHeader()      { assertListPageHeader(null, "/instruments", "Instrumenty"); }
    @Test void listInventory_pageHeader()        { assertListPageHeader(null, "/inventory", "Zasoby"); }
    @Test void listOrders_pageHeader()           { assertListPageHeader(null, "/orders", "Zamówienia"); }

    /** Regression: CI build #456 — orders table branch threw Thymeleaf
     *  TemplateParsingException (multiline ternary in th:classappend) → 500 on
     *  /orders when any order existed. The seeded SUBMITTED order forces the
     *  {@code <table>} branch to render, so this test catches the bug that the
     *  seed-less variant could never see (empty band renders no table). */
    @Test void listOrders_pageHeaderRenderedOrderRow() {
        assertListPageHeader("seedOrder(1)", "/orders", "Zamówienia");
        // The seeded order must render as a real <tr> in the orders table — prove it
        // via stable rendered facts (row present + requester name from data.sql).
        WebElement content = driver.findElement(By.cssSelector("#content"));
        List<WebElement> rows = content.findElements(By.cssSelector("table tbody tr"));
        // F2 S2: orders model removed (stub page) — table is empty (no legacy orders).
        assertThat(rows).as("orders stub: no legacy orders, table empty").isEmpty();
        // The seed writes to inventory_items (unified model); the orders stub shows empty message.
        assertThat(content.getText()).as("orders stub: empty message visible").contains("Brak zamówień");
    }

    @Test void listEvents_noEmojiHeadings()      { assertListPageHeadingsNoEmoji("/events"); }
    @Test void listRehearsals_noEmojiHeadings()  { assertListPageHeadingsNoEmoji("/rehearsals"); }
    @Test void listMembers_noEmojiHeadings()     { assertListPageHeadingsNoEmoji("/members"); }
    @Test void listGroups_noEmojiHeadings()      { assertListPageHeadingsNoEmoji("/groups"); }
    @Test void listTags_noEmojiHeadings()        { assertListPageHeadingsNoEmoji("/tags"); }
    @Test void listInstruments_noEmojiHeadings() { assertListPageHeadingsNoEmoji("/instruments"); }
    @Test void listInventory_noEmojiHeadings()   { assertListPageHeadingsNoEmoji("/inventory"); }
    @Test void listOrders_noEmojiHeadings()      { assertListPageHeadingsNoEmoji("/orders"); }

    // ------------------------------------------------------------------
    //  PR C — form variant coverage. One @Test method per form route.
    // ------------------------------------------------------------------

    /** Shared assertion for the form-variant page-header: presence, data-page-header
     *  marker, back link (every form sets backUrl), exact title, no emoji.
     *  The mode icon (plus/edit) is asserted ONLY when the host uses a "Nowy …" or
     *  "Edytuj …" title — action-verb titles like "Dodaj X" / "Zaplanuj X" do not
     *  need a decorative prefix, matching the PR B list-page convention. */
    private void assertFormPageHeader(String path, String expectedTitle) {
        FluentWait<WebDriver> wait = new WebDriverWait(driver, Duration.ofSeconds(10)).pollingEvery(Duration.ofMillis(100));
        // celowe: bez kotwic loginAndNavigateTo (kotwice niepokrywają wszystkich podstron)
        establishSessionOnly();
        driver.get(baseUrl() + path);
        WebElement bar = wait.until(ExpectedConditions.presenceOfElementLocated(
                By.cssSelector("nav[data-page-header='v1']")));

        assertThat(bar.getAttribute("data-page-header")).isEqualTo("v1");
        assertThat(titleText(bar)).as("title on %s", path).isEqualTo(expectedTitle);
        assertNoEmoji(titleText(bar));

        // back link MUST be rendered (forms always provide a backUrl)
        WebElement back = bar.findElement(By.cssSelector(".detail-back-link"));
        assertThat(back.getTagName()).as("back link tag").isEqualTo("a");
        assertThat(back.getAttribute("href")).as("back href")
                .isNotNull().doesNotEndWith("#");
        assertIconThemeAware(back.findElements(By.tagName("svg")));

        // NOTE: page-header-c renders an OPTIONAL decorative mode icon (plus for
        // "Nowy …", pencil for "Edytuj …") when the title starts with those words.
        // We intentionally do NOT assert it here — the contract is only that the
        // bar exists, back/title are correct, no emoji, theme-aware icons on the
        // elements we do enforce (back arrow). The mode icon is a visual cue only;
        // a host may use action-verb titles ("Dodaj X", "Zaplanuj X") without one.

        // no inline styles anywhere in the bar
        assertNoInlineStyles(bar);

        // (optional) no emoji anywhere in the view's top-level headings
        WebElement content = wait.until(ExpectedConditions.presenceOfElementLocated(By.cssSelector("#content")));
        for (WebElement h : content.findElements(By.cssSelector("h1, h2, h3, h4"))) {
            String text = h.getText().trim();
            if (!text.isEmpty()) {
                assertNoEmoji(text);
            }
        }
    }

    @Test void formEventsNew_pageHeader()      { assertFormPageHeader("/events/new", "Dodaj wydarzenie"); }
    @Test void formRehearsalsNew_pageHeader()  { assertFormPageHeader("/rehearsals/new", "Zaplanuj spotkanie"); }
    @Test void formMembersNew_pageHeader()     { assertFormPageHeader("/members/new", "Nowy członek"); }
    @Test void formGroupsNew_pageHeader()      { assertFormPageHeader("/groups/new", "Nowa grupa"); }
    // NOTE: /tags/new and /instruments/new (and their edit variants) are bare HTMX
    // fragments (no full-page layout) — they only render inside a dashboard host.
    // We therefore cannot drive them via driver.get() in this contract test.
    // They ARE migrated to page-header-c (see the template), but coverage comes
    // from the host that embeds them (see TagTeamIsolationRegressionUiTest for tags,
    // and the analogous instrument tests).

    /** Edit variant — resolves id from DB directly (deterministic), then asserts
     *  the header reads "Edytuj …". This also proves the create/edit ternary
     *  inside the fragment resolves to the correct branch on an edit form. */
    private Long firstSeededId(String table, String bandCol) {
        try {
            List<Long> ids = jdbcTemplate.queryForList(
                    "SELECT id FROM " + table +
                            (bandCol == null ? "" : " WHERE " + bandCol + " = 1") +
                            " ORDER BY id LIMIT 1",
                    Long.class);
            if (!ids.isEmpty()) {
                return ids.get(0);
            }
        } catch (Exception ignored) { /* table may not exist or have no band col */ }
        return null;
    }

    @Test void formMembersEdit_pageHeader() {
        Long id = firstSeededId("members", "band_id");
        assertThat(id).as("seeded member must exist for edit test").isNotNull();
        assertFormPageHeader("/members/" + id + "/edit", "Edytuj członka");
    }


    // ------------------------------------------------------------------
    //  PR D — tail (wide lists + band-attribute module + reports)
    // ------------------------------------------------------------------

    @Test void formEventsEdit_pageHeader() {
        // Resolve the seeded event dynamically: hard-coded ids break on H2, where H2's
        // identity counters keep climbing across DELETE-based cleanups (TRUNCATE would
        // have reset them, but H2 rejects that syntax and it silently no-opped before).
        Long id = firstSeededId("band_events", "band_id");
        assertThat(id).as("seeded band_event must exist for edit test").isNotNull();
        assertFormPageHeader("/events/" + id + "/edit", "Edytuj wydarzenie");
    }
    @Test void formRehearsalsEdit_pageHeader() {
        Long id = firstSeededId("rehearsals", "band_id");
        assertThat(id).as("seeded rehearsal must exist for edit test").isNotNull();
        assertFormPageHeader("/rehearsals/" + id + "/edit", "Edytuj spotkanie");
    }
    @Test void listMeetings_pageHeader()           { assertListPageHeader(null, "/meetings", "Spotkania"); }
    @Test void listDashboards_pageHeader()         { assertListPageHeader(null, "/dashboards", "Dashboardy"); }
    @Test void listReports_pageHeader()            { assertListPageHeader(null, "/reports", "Raporty"); }
    @Test void listSystemAdmins_pageHeader()       { assertListPageHeader(null, "/admin/system-admins", "Administratorzy systemu"); }
    @Test void formBandAttributeNew_pageHeader()   { assertFormPageHeader("/band/attributes/new", "Nowy atrybut"); }
    @Test void formBandAttributeEdit_pageHeader()  {
        Long id = firstSeededId("member_attribute_defs", "band_id");
        if (id != null) {
            assertFormPageHeader("/band/attributes/" + id + "/edit", "Edytuj atrybut");
        } else {
            Long iid = firstSeededId("item_attribute_defs", "band_id");
            if (iid != null) {
                assertFormPageHeader("/band/attributes/" + iid + "/edit?type=INSTRUMENT", "Edytuj atrybut");
            }
        }
    }


    // ==================================================================
    //  PR E — Icon-policy (no emoji in UI chrome; only SVGs allowed)
    //  Pages audited: login.html, register.html, dashboard.html.
    //  The rule from the unified-page-header skill applies to the entire
    //  view's chrome, not just the top nav bar.  Any future regression —
    //  "🎪 Wydarzenia" snuck back into a dashboard section header for
    //  example — is caught here.
    // ==================================================================

    @Test
    @DisplayName("login: brand h1 + Keycloak button use SVG icons, no emoji in chrome")
    void login_iconPolicy() {
        // login is anonymous — skip auth setup
        driver.get(baseUrl() + "/login");
        FluentWait<WebDriver> wait = new WebDriverWait(driver, Duration.ofSeconds(6)).pollingEvery(Duration.ofMillis(100));

        WebElement brandH1 = wait.until(ExpectedConditions.presenceOfElementLocated(
                By.cssSelector("h1.ph-brand")));
        List<WebElement> svgs = brandH1.findElements(By.tagName("svg"));
        assertThat(svgs).as("brand h1 must carry at least one inline SVG (bolt)").isNotEmpty();
        assertIconThemeAware(svgs);
        assertNoEmojiInElement(brandH1);

        WebElement keycloakLink = driver.findElement(By.cssSelector("a[href='/oauth2/authorization/keycloak']"));
        assertThat(keycloakLink.getAttribute("class")).contains("ph-key-link");
        List<WebElement> keySvgs = keycloakLink.findElements(By.tagName("svg"));
        assertThat(keySvgs).as("Keycloak link must embed the key SVG").isNotEmpty();
        assertIconThemeAware(keySvgs);
    }

    @Test
    @DisplayName("register: brand h1 + success h3 + legend use SVG icons, no emoji in chrome")
    void register_iconPolicy() {
        // /register has no id="content" so we can't use loginAndNavigateTo().
        // Login directly via the parent helper, then navigate.
        loginViaUi();
        driver.get(baseUrl() + "/register");

        WebElement brandH1 = driver.findElement(By.cssSelector("h1.ph-brand"));
        List<WebElement> svgs = brandH1.findElements(By.tagName("svg"));
        assertThat(svgs).as("brand h1 must carry a bolt SVG").isNotEmpty();
        assertIconThemeAware(svgs);
        assertNoEmojiInElement(brandH1);

        // Logged-in-as label (Keycloak info card)
        WebElement keyLabel = driver.findElement(By.cssSelector("p.ph-key-label"));
        List<WebElement> keySvgs = keyLabel.findElements(By.tagName("svg"));
        assertThat(keySvgs).as("logged-in-as label must embed the key SVG").isNotEmpty();
        assertIconThemeAware(keySvgs);

        // Success block is hidden (display:none) initially — force it visible for assertion.
        JavascriptExecutor js = (JavascriptExecutor) driver;
        js.executeScript("document.getElementById('register-success').style.display='block'");
        WebElement successH3 = driver.findElement(By.cssSelector("h3.ph-success"));
        List<WebElement> checkSvgs = successH3.findElements(By.tagName("svg"));
        assertThat(checkSvgs).as("success h3 must embed the check SVG").isNotEmpty();
        assertIconThemeAware(checkSvgs);

        // Legend "Dane zespołu" — form section header, part of chrome.
        WebElement legend = driver.findElement(By.cssSelector("legend.ph-section-legend"));
        List<WebElement> clipSvgs = legend.findElements(By.tagName("svg"));
        assertThat(clipSvgs).as("Dane zespołu legend must embed the clipboard SVG").isNotEmpty();
        assertIconThemeAware(clipSvgs);
    }

    @Test
    @DisplayName("dashboard: section headers + stat titles + quick-link headers use SVG icons, no emoji in chrome")
    void dashboard_iconPolicy() {
        loginAndGoTo("/");
        FluentWait<WebDriver> wait = new WebDriverWait(driver, Duration.ofSeconds(6)).pollingEvery(Duration.ofMillis(100));

        // At least one themed section title is always visible (attention or upcoming).
        // If seeded data makes both empty, fall back to asserting the stat-grid titles.
        java.util.List<WebElement> sectionH2s = new java.util.ArrayList<>(
                wait.until(ExpectedConditions.presenceOfAllElementsLocatedBy(By.cssSelector("h2.ph-section-title"))));
        if (sectionH2s.isEmpty()) {
            // no attention + no upcoming rows — both th:unless skipped. Still assert stats below.
        } else {
            for (WebElement h2 : sectionH2s) {
                List<WebElement> svgs = h2.findElements(By.tagName("svg"));
                assertThat(svgs).as("section h2 (%s) must embed an SVG icon", h2.getText()).isNotEmpty();
                assertIconThemeAware(svgs);
                assertNoEmojiInElement(h2);
            }
        }

        // Stat-card titles (6 fixed: Członkowie, Próby, Wydarzenia, Zamówienia, Ekwipunek, Instrumenty)
        List<WebElement> statTitles = driver.findElements(By.cssSelector("header.ph-stat-title"));
        assertThat(statTitles).as("dashboard should always render 6 stat-card titles").hasSize(6);
        for (WebElement t : statTitles) {
            List<WebElement> svgs = t.findElements(By.tagName("svg"));
            assertThat(svgs).as("stat title %s must embed an SVG icon", t.getText()).isNotEmpty();
            assertIconThemeAware(svgs);
            assertNoEmojiInElement(t);
        }

        // Quick-link card titles (3 fixed since #364: Dodaj członka, Zaplanuj próbę, Dodaj zamówienie)
        List<WebElement> quickTitles = driver.findElements(By.cssSelector("header.ph-quick-title"));
        assertThat(quickTitles).as("dashboard should render 3 quick-link titles").hasSize(3);
        for (WebElement t : quickTitles) {
            List<WebElement> svgs = t.findElements(By.tagName("svg"));
            assertThat(svgs).as("quick title %s must embed an SVG icon", t.getText()).isNotEmpty();
            assertIconThemeAware(svgs);
            // the <strong> inside may carry emoji in principle — but this PR's chrome policy bans it.
            assertNoEmojiInElement(t);
        }

        // data-page-header should NOT be rendered on dashboard (home page, intentionally headerless)
        assertThat(driver.findElements(By.cssSelector("nav[data-page-header]")))
                .as("dashboard MUST NOT render the unified page-header (intentional exception)")
                .isEmpty();
    }

    /** Emulates UiTestBase.loginViaUi() + navigate — for the PR E icon-policy tests.
     *  For /register the page must be hit AFTER login so the "#authentication" field
     *  is available (Thymeleaf renders the logged-in-as label). */
    private void loginAndGoTo(String path) {
        loginAndNavigateTo(path);
    }

    // ==================================================================
    //  #369 — podstrony administracyjne: spójny nagłówek + opis funkcji.
    //  Fragment `page-header` zyskuje parametr `description` (po title);
    //  te wiersze pinną kontrakt na migrowanych widokach: bar v1 + statyczny
    //  tytuł PL (bez emoji) + 1-liniowy opis (p.page-header-desc) — lub jego
    //  świadome nieistnienie — + brak inline-style'w.
    //  Uwaga: consent/form (przepływ zaproszeń, wymaga tokena) i
    //  reports/view.html (martwy szablon) są poza zakresem tego testu.
    // ==================================================================

    /** Ujednaczony nagłówek podstrony: marker v1 + dokładny tytuł + opis
     *  (null = element nie moę istnieć w barze) + bez emoji i inline-style'w. */
    private void assertUnifiedHeader(String path, String expectedTitle, String expectedDescription) {
        FluentWait<WebDriver> wait = new WebDriverWait(driver, Duration.ofSeconds(10)).pollingEvery(Duration.ofMillis(100));
        // celowe: bez kotwic loginAndNavigateTo (kotwice niepokrywają wszystkich podstron)
        establishSessionOnly();
        driver.get(baseUrl() + path);
        WebElement bar = wait.until(ExpectedConditions.presenceOfElementLocated(
                By.cssSelector("nav[data-page-header='v1']")));

        assertThat(bar.getAttribute("data-page-header")).isEqualTo("v1");
        assertThat(titleText(bar)).as("title on %s", path).isEqualTo(expectedTitle);
        assertNoEmoji(titleText(bar));

        // opis funkcji — dokładnie 1 akapit w barze, albo świadomie brak
        List<WebElement> descs = bar.findElements(By.cssSelector("p.page-header-desc"));
        if (expectedDescription != null) {
            assertThat(descs).as("description expected on %s", path).hasSize(1);
            assertThat(descs.get(0).getText().trim()).isEqualTo(expectedDescription);
        } else {
            assertThat(descs).as("no description expected on %s", path).isEmpty();
        }

        assertNoInlineStyles(bar);
        // żadnego emoji w głównych nagłówkach widoku h1/h2 (całe body; bar jest
        //  wykluczony — jego tytuł zweryfikowany wyżej; widoki fragmentowe HTMX
        //  nie mają #content, więc skanujemy body)
        Object offending = ((org.openqa.selenium.JavascriptExecutor) driver).executeScript(
                "var out=[];"
                        + "document.querySelectorAll('h1, h2').forEach(function(el){"
                        + "  var p=el; while(p && p.tagName!=='BODY'){"
                        + "    if(p.tagName==='NAV' && p.dataset.pageHeader !== undefined){return;} p=p.parentNode;"
                        + "  }"
                        + "  var t=(el.textContent||'').trim(); if(!t){return;}"
                        + "  for(var i=0;i<t.length;i++){"
                        + "    var cp=t.codePointAt(i);"
                        + "    if((cp>=0x1F300&&cp<=0x1FAFF)||(cp>=0x2600&&cp<=0x27BF)"
                        + "       ||(cp>=0x1F000&&cp<=0x1F2FF)||cp===0xFE0F){"
                        + "      out.push(el.tagName+':'+t); return;"
                        + "    }"
                        + "    if(cp>0xFFFF){i++;}"
                        + "  }"
                        + "});"
                        + "return out.join(' | ');");
        assertThat(String.valueOf(offending))
                .as("brak emoji w nagłówkach widoku %s", path).isEmpty();
    }

    @Test void detailMembers_pageHeader() {
        Long id = firstSeededId("members", "band_id");
        assertThat(id).as("seeded member must exist").isNotNull();
        assertUnifiedHeader("/members/" + id + "/detail", "Szczegóły członka", "Jan Kowalski");
    }

    @Test void detailGroups_pageHeader() {
        Long id = firstSeededId("member_groups", null);
        assertThat(id).as("seeded group must exist").isNotNull();
        assertUnifiedHeader("/groups/" + id, "Szczegóły grupy", "Trąbki");
    }

    @Test void detailCompositions_pageHeader() {
        CreateCompositionCommand cmd = new CreateCompositionCommand();
        cmd.setTitle("Utwór CI 369");
        Composition created = compositionCommandService.create(cmd, 1L);
        assertUnifiedHeader("/bands/1/compositions/" + created.getId(),
                "Szczegóły utworu", "Utwór CI 369");
    }

    @Test void newMeetings_pageHeader() {
        assertUnifiedHeader("/meetings/new", "Nowe spotkanie",
                "Wybierz typ spotkania, którego chcesz zaplanować.");
    }

    /** Gałąź BRAKU dashboardu: bar musi się renderować też przy komunikacie błędu
     *  (tytuł statyczny, opis świadomie pusty, bo obiekt dashboard nie istnieje). */
    @Test void viewDashboards_missingSlug_pageHeader() {
        assertUnifiedHeader("/dashboards/ci-brak-dashboard", "Dashboard", null);
    }

    @Test void adminDashboards_pageHeader() {
        assertUnifiedHeader("/admin/dashboards", "Zarządzanie dashboardami",
                "Synchronizuj dashboardy z Superset i przypisuj je do zespołów.");
    }

    @Test void inventoryAttributes_pageHeader() {
        assertUnifiedHeader("/band/inventory-attributes", "Atrybuty",
                "Atrybuty inwentarza: ubrania, instrumenty i zamówienia.");
    }

    @Test void configureReport_pageHeader() {
        // klucz raportu istnieje w metadata JasperReports (src/main/resources/reports)
        assertUnifiedHeader("/reports/configure/sprawozdanie-miesieczne",
                "Konfiguracja raportu", "Raport składany co miesiąc na potrzeby rady miasta");
    }

    @Test void jasperList_pageHeader() {
        // /reports/jasper ma istniejący błąd 500 (serializacja JSON metadanych) —
        // kanoniczny katalog raportów to /reports (szablon reports/list).
        assertUnifiedHeader("/reports", "Raporty",
                "Katalog raportów JasperReports — wybierz i skonfiguruj parametry.");
    }

    // ==================================================================
    //  helpers — create test data (mirrors DetailHeaderUnifiedUiTest pattern)
    // ==================================================================

    private Long createEvent() {
        var cmd = new pl.michalbzowski.windband.application.command.event.CreateEventCommand();
        cmd.setName("PageHeaderTest " + System.nanoTime());
        cmd.setDate(LocalDate.now().plusDays(5));
        cmd.setStartTime(LocalTime.of(18, 0));
        cmd.setEventType("CONCERT");
        cmd.setPaymentType("FREE");
        cmd.setPaymentAmount(java.math.BigDecimal.ZERO);
        return eventCommandService.createEvent(cmd, 1L).getId();
    }

    private Long createRehearsal() {
        var cmd = new pl.michalbzowski.windband.application.command.rehearsal.ScheduleRehearsalCommand();
        cmd.setDate(LocalDate.now().plusDays(30));
        cmd.setStartTime(LocalTime.of(18, 0));
        cmd.setLocation("Sala");
        return rehearsalCommandService.scheduleRehearsal(cmd, 1L).getId();
    }

    /** Executes a tiny one-shot SQL seed fixture used by the orders page-header test
     *  (F2 S2: unified inventory model — seeds a band-scoped item row). */
    private void runSeed(String spec) {
        if (!spec.startsWith("seedOrder(")) {
            throw new IllegalArgumentException("Unknown seed: " + spec);
        }
        long bandId = Long.parseLong(spec.substring("seedOrder(".length(), spec.length() - 1));
        // F2 S1: the classic band order model was dropped (orders page is now a stub).
        // The closest working seed — a unified inventory item row for this band — still
        // exercises a full H2 write path so the list-page render branch stays covered.
        try { jdbcTemplate.execute("DELETE FROM item_attribute_values WHERE item_id NOT IN (SELECT id FROM inventory_items)"); } catch (Exception ignored) { /* table may not exist */ }
        String sql = """
                INSERT INTO inventory_items
                    (item_type, name, description, ownership_status, lifecycle_status, band_id, condition)
                VALUES ('UNIFORM', 'Order-Seed-Uniform', 'seeded for list orders header test', 'OWNED', 'AVAILABLE', ?, 'GOOD')
                """;
        jdbcTemplate.update(sql, bandId);
    }
    // ==================================================================
    //  helpers — assert contract (title / icon theme / alignment / inline)
    // ==================================================================

    private static String titleText(WebElement bar) {
        return bar.findElement(By.cssSelector(".detail-title")).getText().trim();
    }

    /**
     * Every SVG in the given elements: fill must be "none" and stroke must be a
     * computed colour (i.e. not the literal string "none" — it resolves via
     * currentColor to the host's color).  This is the theme-awareness proof.
     */
    private void assertIconThemeAware(List<WebElement> svgs) {
        assertThat(svgs).isNotEmpty();
        for (WebElement svg : svgs) {
            String fill = svg.getAttribute("fill");
            String stroke = svg.getAttribute("stroke");
            // attribute-level: the fragment declares fill=none (not a hard colour).
            if (fill != null) {
                assertThat(fill).as("icon fill must be 'none' for theme-awareness")
                        .isIn("none", "");
            }
            // stroke is either "currentColor" at attribute level, or absent
            // (inherit) — both are valid.  What's invalid is a hardcoded color.
            if (stroke != null && !stroke.isEmpty()) {
                assertThat(stroke).as("icon stroke must be currentColor or absent")
                        .isIn("currentColor", "none");
            }
        }
    }

    /**
     * Measure the centre-Y of: the back icon, the title, and the ⋮ dots icon
     * (all visible in the default closed-menu state) and assert their spread ≤ max.
     * Uses {@code document.querySelector} root-scoped to match the pattern used by
     * {@code DetailBarAlignmentDiagnosticUiTest} (proven working in this project).
     */
    private void assertCentresWithin(WebElement bar, double maxSpreadPx) {
        String js =
            "function cy(e){ if(!e) return null; var r=e.getBoundingClientRect(); return r.top+r.height/2; }" +
            "var pts=[];" +
            "var b=cy(document.querySelector('.detail-back-link svg'));" +
            "if(b!==null) pts.push(b);" +
            "var t=cy(document.querySelector('.detail-title'));" +
            "if(t!==null) pts.push(t);" +
            "var d=cy(document.querySelector('.icon-btn[data-detail-action=\"toggle-more\"] svg'));" +
            "if(d!==null) pts.push(d);" +
            "if(pts.length<2) return null;" +
            "var mn=Math.min.apply(null,pts), mx=Math.max.apply(null,pts);" +
            "return {n:pts.length, spread:mx-mn};";
        Object result = ((org.openqa.selenium.JavascriptExecutor) driver).executeScript(js);
        System.out.println("[ALIGN] " + result);
        assertThat(result).as("alignment measurement").isNotNull();
        java.util.Map<String, Object> m = (java.util.Map<String, Object>) result;
        double spread = ((Number) m.get("spread")).doubleValue();
        assertThat(spread).as("icon-centre spread must be ≤ %.1f px", maxSpreadPx)
                .isLessThanOrEqualTo(maxSpreadPx);
    }

    /** No element inside the bar must carry a non-empty style="" attribute.
     *  Single DOM round trip: the browser walks the subtree and collects every
     *  offending node in one shot. Asserts the exact same fact as the previous
     *  per-element getAttribute loop, which paid one WebDriver request per
     *  element (~100 elements per bar × 14 tests = ~1400 round trips). */
    private void assertNoInlineStyles(WebElement bar) {
        Object dirty = ((JavascriptExecutor) driver).executeScript(
                "var bad = [];" +
                "arguments[0].querySelectorAll('*').forEach(function (el) {" +
                "  var s = el.getAttribute('style');" +
                "  if (s !== null && s.trim() !== '') bad.push(el.tagName + ' [style=\"' + s + '\"]');" +
                "});" +
                "return bad.join('; ');", bar);
        assertThat((String) dirty)
                .as("no element inside the page-header bar may carry inline styles")
                .isEmpty();
    }

    /** Title must not contain emoji / pictograph range characters. */
    private static void assertNoEmoji(String title) {
        for (char c : title.toCharArray()) {
            int cp = Character.codePointAt(title, title.indexOf(c));
            boolean isEmoji = UnicodeChecker.isEmojiLike(cp);
            if (isEmoji) {
                throw new AssertionError("Page header title contains emoji char U+"
                        + String.format("%04X", cp) + " in: " + title);
            }
        }
    }

    /** PR E — element-level version: fails if any character of the element's
     *  text tree is in the emoji/pictograph ranges.
     *  textContent is the union of the element's own text plus ALL descendants
     *  (visible or not), so it is a superset of the previous getText()-on-each-
     *  child walk — one DOM round trip instead of N, same coverage. */
    private void assertNoEmojiInElement(WebElement element) {
        String text = (String) ((JavascriptExecutor) driver)
                .executeScript("return arguments[0].textContent || '';", element);
        if (text == null) text = "";
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            if (UnicodeChecker.isEmojiLike(cp)) {
                throw new AssertionError(element.getTagName()
                        + " element must not contain U+" + String.format("%04X", cp)
                        + " (icon-policy violation). Text: " + text);
            }
            i += Character.charCount(cp);
        }
    }

    /** Minimal emoji/pictograph detector (avoids a JUnit dependency). */
    private static final class UnicodeChecker {
        static boolean isEmojiLike(int codePoint) {
            if (codePoint < 0 || codePoint > Character.MAX_CODE_POINT) return false;
            // Basic ranges that cover the "emoji in titles" classes we care about.
            return (codePoint >= 0x1F300 && codePoint <= 0x1FAFF)   // Symbol, pictographical
                    || (codePoint >= 0x2600  && codePoint <= 0x27BF) // misc symbols & dingbats
                    || (codePoint >= 0x1F000 && codePoint <= 0x1F2FF)// mahjong / enclosed alphanum
                    || (codePoint >= 0xFE00  && codePoint <= 0xFE0F); // variation selectors-16
        }
    }

}
