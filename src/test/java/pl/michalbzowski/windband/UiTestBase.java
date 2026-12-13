package pl.michalbzowski.windband;

import io.github.bonigarcia.wdm.WebDriverManager;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestInstance;
import org.openqa.selenium.By;
import org.openqa.selenium.TimeoutException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.FluentWait;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public abstract class UiTestBase {

    private static final Logger log = LoggerFactory.getLogger(UiTestBase.class);

    @LocalServerPort
    protected int port;

    @Autowired
    protected JdbcTemplate jdbcTemplate;

    protected WebDriver driver;

    @BeforeEach
    void setUp() {
        // UI tests share a single H2 database in the JVM. Reset it before each
        // test so stale rows from a previous test cannot leak in and break
        // ordering/assertions. TRUNCATE ... CASCADE removes child rows
        // (consent tokens, attendances, participations) without FK violations.
        // clean up stale DB state before every test method (see cleanDatabase below).
        // We cannot clear browser cookies here: the shared ChromeDriver session is
        // created in @BeforeAll and its JSESSIONID belongs to the Spring Security
        // session that will be re-issued by doLogin() if needed.  The DB-level reset
        // (cleanDatabase) is what guarantees test isolation — Spring sessions are
        // in-memory and survive TRUNCATE, so a stale login cookie is harmless:
        // Reset state flags before each test
        sessionEstablished = false; // Force re-authentication after cleanDatabase() TRUNCATE
        cleanDatabase();
        reseedDeletedMembersIfNeeded(); // Ensure members exist for FK references in consent tables
        cleanupOrphanMemberConsents(); // Drop orphaned consent/token rows left by prior tests
        // Pentest P1: establish the test CSRF header hook BEFORE the test body runs,
        // because some classes log in through their own private helper instead of
        // doLogin() (e.g. a local loginAsAdmin copy). The CDP registration itself is
        // once-per-browser (cdpHookRegistered flag) — per-test we only re-install the
        // current document, which is idempotent thanks to the window flag guard.
        installTestCsrfHeaderInterceptor(driver);
    }

    /**
     * Launches ONE browser session per test class (instead of one per test method),
     * sharing the chromedriver+Chromium process across every {@code @Test} in
     * the subclass. Test isolation is preserved by the {@code @BeforeEach}
     * database reset — the shared driver only carries the login/CSRF state,
     * which {@code doLogin()} re-establishes on each test as needed.
     */
    @BeforeAll
    void launchBrowser() {
        String browserPath = detectChromeBinary();
        String browserVersion = getMajorVersion(browserPath);
        System.out.println("[UiTestBase] Browser: " + browserPath + " version: " + browserVersion);

        // Try to find matching system chromedriver first
        String systemDriver = findSystemChromedriver(browserVersion);
        if (systemDriver != null) {
            System.setProperty("webdriver.chrome.driver", systemDriver);
            System.out.println("[UiTestBase] Using system chromedriver: " + systemDriver);
        } else {
            // Fall back to WebDriverManager — downloads matching version
            System.out.println("[UiTestBase] No matching system chromedriver, using WebDriverManager...");
            if (browserVersion != null) {
                WebDriverManager.chromedriver().browserVersion(browserVersion).setup();
            } else {
                WebDriverManager.chromedriver().setup();
            }
        }

        ChromeOptions options = new ChromeOptions();
        options.addArguments("--headless=new");
        options.addArguments("--no-sandbox");
        options.addArguments("--disable-dev-shm-usage");
        options.addArguments("--disable-gpu");
        // Enable browser console logging at all levels
        options.setCapability("goog:loggingPrefs", java.util.Map.of("browser", "ALL"));
        if (browserPath != null) {
            options.setBinary(browserPath);
        }
        customizeChromeOptions(options);
        driver = new ChromeDriver(options);
        System.out.println("[UiTestBase] ChromeDriver session created successfully");
    }

    /**
     * Extension point for test classes that need extra browser configuration
     * (e.g. a download sink via "prefs" -> "download.default_directory").
     * Default: no-op, so the existing suite is unaffected.
     */
    protected void customizeChromeOptions(ChromeOptions options) {
        // Intentionally empty — subclasses override when they need it.
    }

    /**
     * Detects Chrome/Chromium binary across different OS/distributions:
     * Linux (Fedora/RHEL/Debian/Arch), macOS, Snap, Flatpak
     */
    private static String detectChromeBinary() {
        String[] candidates = {
                "/usr/sbin/chromium-browser",       // Fedora/RHEL
                "/usr/bin/chromium-browser",         // Debian/Ubuntu
                "/usr/bin/chromium",                 // Arch/Manjaro
                "/usr/bin/google-chrome-stable",     // Fedora/RHEL Chrome
                "/usr/bin/google-chrome",            // Debian/Ubuntu/Arch Chrome
                "/snap/bin/chromium",               // Snap
                "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome", // macOS
                "/Applications/Chromium.app/Contents/MacOS/Chromium"           // macOS
        };
        for (String path : candidates) {
            if (new java.io.File(path).exists()) {
                return path;
            }
        }
        // Try flatpak
        try {
            Process p = new ProcessBuilder("flatpak", "info", "org.chromium.Chromium")
                    .redirectErrorStream(true).start();
            if (p.waitFor() == 0) {
                return "flatpak run org.chromium.Chromium";
            }
        } catch (Exception ignored) { /* intentionally ignored */ }
        return null;
    }

    /**
     * Extracts major version number from browser binary (e.g. "148" from "148.0.7778.96")
     */
    private static String getMajorVersion(String browserPath) {
        if (browserPath == null) return null;
        try {
            Process p = new ProcessBuilder(browserPath, "--version")
                    .redirectErrorStream(true).start();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line = reader.readLine();
                if (line != null) {
                    // Parse "Chromium 148.0.7778.96 ..." -> "148"
                    String[] parts = line.trim().split("\\s+");
                    for (String part : parts) {
                        if (part.matches("\\d+\\..*")) {
                            return part.split("\\.")[0];
                        }
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("[UiTestBase] Failed to detect browser version: " + e.getMessage());
        }
        return null;
    }

    /**
     * Looks for system chromedriver that matches the browser major version.
     * Checks common locations and system PATH.
     */
    private static String findSystemChromedriver(String browserMajorVersion) {
        if (browserMajorVersion == null) return null;
        String[] candidates = {
                "/usr/lib/chromium-browser/chromedriver",
                "/usr/bin/chromedriver",
                "/usr/local/bin/chromedriver"
        };
        for (String path : candidates) {
            if (new java.io.File(path).exists()) {
                String driverVersion = getChromedriverVersion(path);
                if (driverVersion != null && driverVersion.startsWith(browserMajorVersion + ".")) {
                    return path;
                } else {
                    System.out.println("[UiTestBase] Found chromedriver at " + path +
                            " but version mismatch (driver=" + driverVersion + ", browser=" + browserMajorVersion + ")");
                }
            }
        }
        return null;
    }

    /**
     * Gets chromedriver major version (e.g. "148.0.7778.96")
     */
    private static String getChromedriverVersion(String driverPath) {
        try {
            Process p = new ProcessBuilder(driverPath, "--version")
                    .redirectErrorStream(true).start();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line = reader.readLine();
                if (line != null) {
                    // Parse "ChromeDriver 148.0.7778.96 ..." -> "148.0.7778.96"
                    String[] parts = line.trim().split("\\s+");
                    for (String part : parts) {
                        if (part.matches("\\d+\\..*")) {
                            return part;
                        }
                    }
                }
            }
        } catch (Exception ignored) { /* intentionally ignored */ }
        return null;
    }

    @AfterAll
    void tearDownClass() {
        if (driver != null) {
            driver.quit();
            driver = null;
        }
    }

    protected String baseUrl() {
        return "http://localhost:" + port;
    }

    /**
     * Remove rows of {@code table} pointing at test-created members (ids outside the seeded set).
     * Each call is standalone: a table that does not exist in this schema (Flyway-only entities,
     * e.g. inventory_orders) is skipped silently; any other error is logged, never fatal — if a
     * blocking row ever survives, {@link #assertNoStrayMembers(String)} turns it into a clear failure.
     */
    private void deleteRowsForMembers(String table, String column, String keepIds) {
        try {
            jdbcTemplate.update("DELETE FROM " + table + " WHERE " + column + " NOT IN (" + keepIds + ")");
        } catch (Exception e) {
            log.debug("cleanDatabase: {} cleanup skipped: {}", table, String.valueOf(e.getMessage()));
        }
    }

    /**
     * Fail fast if any non-seeded member row survived cleanDatabase() — this used to accumulate
     * across the whole UI suite (shared H2, one context) and leak into later tests' member lists
     * and AI verify-ai chips (RoleInstrumentResolver resolves chips from live members).
     */
    protected void assertNoStrayMembers(String context) {
        try {
            Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM members", Integer.class);
            if (count == null || count != 4) {
                throw new IllegalStateException("cleanDatabase: expected exactly the 4 seeded members, found "
                        + count + " — a prior test left committed member rows (" + context + ")");
            }
        } catch (IllegalStateException ise) {
            throw ise;
        } catch (Exception e) {
            // Table missing or DB hiccup: don't mask the real failure as a leak.
        }
    }

    /**
     * Opens the {@code ⋮} overflow menu on the unified detail-actions-bar so
     * that a hidden inner action (e.g. {@code #delete-event-btn},
     * {@code #quick-attendance-btn}) becomes interactable, then clicks it.
     *
     * <p>The bar (fragments/detail-page-actions-bar.html) keeps only "Edytuj"
     * in the visible row on all viewports — every secondary action is tucked
     * under the 3-dot menu per product design (see DetailHeaderUnifiedUiTest).
     * The menu toggle is a native DOM click, so this helper just simulates that
     * click and then falls through to the inner button. Used by every UI test
     * that previously clicked a now-hidden inner action directly:
     * EventDeleteConfirmModalUiTest, QuickAttendanceModalUiTest,
     * RehearsalInviteAfterQuickAttendanceUiTest,
     * and EventRehearsalDetailActionsBarUiTest.</p>
     */
    protected void clickOverflowInnerButton(String innerButtonId) {
        driver.findElement(By.cssSelector(
                ".detail-actions-bar .icon-btn[data-detail-action='toggle-more']")).click();
        new WebDriverWait(driver, Duration.ofSeconds(5)).pollingEvery(Duration.ofMillis(100))
             .until(ExpectedConditions.visibilityOfElementLocated(By.id(innerButtonId)));
        driver.findElement(By.id(innerButtonId)).click();
    }

    /**
     * Reset the shared H2 test database. Called from {@link BeforeEach} so every
     * UI test starts from a clean state. Uses TRUNCATE ... CASCADE (per table —
     * H2 does not support multi-table TRUNCATE) to drop child rows (consent
     * tokens, attendances, participations, member_instruments) together with
     * their parents without tripping foreign-key constraints.
     *
     * <p>Members and seeded reference data (bands, instruments) are left intact
     * — the seed in data.sql provides the baseline members that several UI
     * tests rely on, and re-seeding is not available after TRUNCATE.</p>
     *
     * <p>The {@code member_groups} (and its junction {@code group_members})
     * tables <em>are</em> cleared and re-seeded with the 3 baseline groups
     * (Trąbki / Perkusja / Saksofony) from data.sql, because tests that create
     * manual groups leave them behind across the full suite — a sibling
     * selector that matches a partial group name then latches onto a previous
     * test's (stale) group and the wrong {@code groupId} is sent. See the
     * {@code EventInviteGroupSecondEventUiTest} fix commit for the bug this
     * caused. The 3 baseline groups are re-inserted so
     * {@code TeamIsolationRegressionUiTest} still finds them on the Test
     * Band page.</p>
     */
    protected void cleanDatabase() {
        // Clear manual-group state. Use DELETE (not TRUNCATE) because member_groups
        // has a FK to bands (which we keep) and H2's TRUNCATE ... CASCADE silently
        // no-ops on tables whose parent is not in the truncate list — the seed
        // groups then leak into the next test, breaking the unique constraint on
        // name when we try to re-seed. DELETE respects FKs without ceremony.
        try {
            jdbcTemplate.execute("DELETE FROM group_members");
            jdbcTemplate.execute("DELETE FROM member_groups");
        } catch (Exception e) {
            log.warn("cleanDatabase: cleanup group_members/member_groups failed: {}", String.valueOf(e.getMessage()));
        }

        // Only child tables — keep members/bands/teams/users seeded by data.sql so that
        // legacy UI tests that depend on them continue to work. FK-dependent rows
        // (participations, invitations, attendances) are cleared explicitly without
        // violating key constraints, so no per-database CASCADE semantics are needed.
        // IMPORTANT: do NOT delete from member_consent_tokens / member_consents — these are
        // required by Spring Security to authorize admin after each login. Deleting them
        // mid-test causes a 302 → /login loop (not terminated session).
        // The event child tables (V22/V43/V46) are included in the list above — if any of
        // them is left behind, the parent band_events wipe fails and stale events survive
        // for other tests (e.g. the dashboard list cap gets filled with events that have
        // no attendance records).
        // booklet children first (FKs: booklet_parts → booklets/compositions, …), then booklets, then
        // compositions last so no child table still references a wiped composition row.
        String allTables = "score_analysis, attendances, event_participations, event_invitations, event_compositions, " +
                "event_part_deliveries, member_instruments, rehearsals, band_events, " +
                "member_attribute_values, member_attribute_defs, team_members, " +
                "composition_instruments, score_files, " +
                "booklet_overrides, booklet_parts, booklet_instruments, booklets, compositions";
        // NOTE: DELETE FROM (not TRUNCATE) — the local test engine is H2, which rejects
        // Postgres TRUNCATE syntax entirely (every TRUNCATE failed silently before, so the
        // local suite ran on never-cleaned state while CI/Postgres really did wipe rows from
        // under parallel tests). Child-before-parent order keeps FKs happy on both engines.
        for (String table : allTables.split(", ")) {
            try {
                jdbcTemplate.execute("DELETE FROM " + table);
            } catch (Exception ee) {
                log.warn("cleanDatabase: DELETE FROM {} failed: {}",
                        String.valueOf(table), String.valueOf(ee.getMessage()));
            }
        }

        // Fail clearly if any residual row remains in the main child tables —
        // silent leaks previously turned into 60-second downstream timeouts with no state
        // visible anywhere.
        List<String> leftovers = new java.util.ArrayList<>();
        for (String table : List.of("band_events", "rehearsals", "attendances", "compositions")) {
            try {
                Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
                if (count != null && count > 0) leftovers.add(table + "=" + count);
            } catch (Exception e) {
                log.warn("cleanDatabase: post-check of {} failed: {}", String.valueOf(table), String.valueOf(e.getMessage()));
            }
        }
        if (!leftovers.isEmpty()) {
            throw new IllegalStateException(
                    "cleanDatabase: residual rows after wipe: " + String.join(", ", leftovers)
                            + " — a prior test class left committed state; see WARN logs above for the blocked TRUNCATE");
        }

        // Re-seed the 3 baseline groups from data.sql (lines 39-44) so the
        // team-isolation test still finds Trąbki / Perkusja on Test Band and
        // confirms Saksofony is hidden.
        jdbcTemplate.update(
                "INSERT INTO member_groups (name, description, band_id) VALUES (?, ?, ?)",
                "Trąbki", "Trębacze", 1L);
        jdbcTemplate.update(
                "INSERT INTO member_groups (name, description, band_id) VALUES (?, ?, ?)",
                "Perkusja", "Perkusyści", 1L);
        jdbcTemplate.update(
                "INSERT INTO member_groups (name, description, band_id) VALUES (?, ?, ?)",
                "Saksofony", "Saksofoniści", 2L);

        // Re-seed the data.sql schedule baseline (wiped above). Several legacy tests rely on
        // it — meetings list ("showsSeededEvents"), page-header edit forms, invite modal
        // ("seeded band-1 rehearsals in data.sql"). Historically CI kept these rows by
        // accident (FK-blocked TRUNCATE) and local H2 kept them because TRUNCATE never ran;
        // reseeding makes the baseline explicit and identical on both engines.
        reseedBaselineSchedule();

        // Wipe test-created members (all rows except the 4 data.sql seeds, identified by their
        // seeded emails — test helpers insert without an email). The shared H2 is NOT reset per
        // class and the members table is intentionally kept for the seed baseline, so rows created
        // by earlier test classes otherwise accumulate forever ("Busy-...", "TrumpetGuy-...") and
        // leak into UI lists; with an instrument assigned they also show up as extra chips on AI
        // verify-ai member lists (RoleInstrumentResolver resolves chips from live members).
        // Child rows: some FKs are ON DELETE CASCADE, but the test schema (Hibernate create-drop)
        // lacks several Flyway-only tables, so each child cleanup runs standalone and a missing
        // table is ignored — anything left behind trips assertNoStrayMembers below.
        try {
            List<Long> seededMemberIds = jdbcTemplate.queryForList(
                    "SELECT id FROM members WHERE email IN " +
                            "('jan@test.com', 'anna@test.com', 'piotr@other.com', 'maria@other.com')",
                    Long.class);
            if (seededMemberIds.size() != 4) {
                log.warn("cleanDatabase: expected 4 seeded members, found {} — identity check degraded",
                        seededMemberIds.size());
            } else {
                String keepIds = seededMemberIds.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(","));
                deleteRowsForMembers("member_consents", "member_id", keepIds);
                deleteRowsForMembers("member_consent_tokens", "member_id", keepIds);
                deleteRowsForMembers("inventory_needs", "requested_by_member_id", keepIds);
                deleteRowsForMembers("private_possession_declarations", "member_id", keepIds);
                // Flyway-only table; absent from the H2 UI-test schema (harmless when skipped).
                deleteRowsForMembers("inventory_orders", "member_id", keepIds);
                jdbcTemplate.update("DELETE FROM members WHERE id NOT IN (" + keepIds + ")");
                // A UI test may deactivate a seeded member (toggle flow) — re-normalize the
                // active flag so the baseline is identical before every test.
                jdbcTemplate.update("UPDATE members SET active = TRUE WHERE email IN " +
                        "('jan@test.com', 'anna@test.com', 'piotr@other.com', 'maria@other.com')");
            }
        } catch (Exception e) {
            log.warn("cleanDatabase: extra-member wipe failed: {}", String.valueOf(e.getMessage()));
        }

        // Restore the default member instruments from data.sql (Jan: Trąbka, Anna: Bęben).
        // member_instruments was wiped above and tests such as EventParticipationInstrument
        // assert these defaults; historically they only survived because the stale rows
        // from context startup were never cleaned on H2.
        restoreBaselineMemberInstruments();
        assertNoStrayMembers(getClass().getSimpleName() + " (po cleanDatabase)");
    }

    /** Re-inserts data.sql's fixed member→instrument defaults if the wipe removed them. */
    private void restoreBaselineMemberInstruments() {
        insertDefaultInstrumentIfMissing("Jan", "Kowalski", "Trąbka");
        insertDefaultInstrumentIfMissing("Anna", "Nowak", "Bęben");
    }

    private void insertDefaultInstrumentIfMissing(String firstName, String lastName, String instrumentName) {
        Integer present = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM member_instruments mi " +
                        "JOIN members m ON m.id = mi.member_id " +
                        "JOIN instruments i ON i.id = mi.instrument_id " +
                        "WHERE m.first_name = ? AND m.last_name = ? AND i.name = ?",
                Integer.class, firstName, lastName, instrumentName);
        if (present != null && present > 0) {
            return;
        }
        jdbcTemplate.update(
                "INSERT INTO member_instruments (member_id, instrument_id, is_primary) " +
                        "SELECT m.id, i.id, true FROM members m, instruments i " +
                        "WHERE m.first_name = ? AND m.last_name = ? AND i.name = ? AND i.band_id = 1",
                firstName, lastName, instrumentName);
    }

    /**
     * Mirrors the schedule part of {@code src/test/resources/data.sql}: two band_events
     * (Koncert Noworoczny at +30 days, Parada 3 Maja at -10 days), three rehearsals
     * (+1/+2/+5 days) and their attendance rows. Called from {@link #cleanDatabase} only —
     * tests that need extra rows use the dedicated seed helper on top of this baseline.
     */
    private void reseedBaselineSchedule() {
        LocalDate today = LocalDate.now();
        jdbcTemplate.update(
                "INSERT INTO band_events (name, date, start_time, location, event_type, payment_type, payment_amount, notes, band_id) "
                        + "VALUES (?, ?, ?, ?, 'CONCERT', 'FREE', NULL, 'Występ plenerowy', 1)",
                "Koncert Noworoczny", today.plusDays(30), "18:00", "Rynek");
        jdbcTemplate.update(
                "INSERT INTO band_events (name, date, start_time, location, event_type, payment_type, payment_amount, notes, band_id) "
                        + "VALUES (?, ?, ?, ?, 'PARADE', 'FREE', NULL, 'Uczestnictwo w paradzie', 1)",
                "Parada 3 Maja", today.minusDays(10), "10:00", "Park Miejski");
        Long r1 = seedRehearsal(today.plusDays(1), "18:00", "20:00", "Sala prób", "Próba regularna");
        Long r2 = seedRehearsal(today.plusDays(2), "18:00", "21:00", "Sala prób", "Próba przed koncertem");
        seedRehearsal(today.plusDays(5), "19:00", "22:00", "Sala prób", "Próba weekendowa");
        jdbcTemplate.update(
                "INSERT INTO attendances (rehearsal_id, member_id, status) VALUES (?, 1, 'PRESENT')", r1);
        jdbcTemplate.update(
                "INSERT INTO attendances (rehearsal_id, member_id, status) VALUES (?, 2, 'PRESENT')", r1);
        jdbcTemplate.update(
                "INSERT INTO attendances (rehearsal_id, member_id, status) VALUES (?, 1, 'PRESENT')", r2);
        jdbcTemplate.update(
                "INSERT INTO attendances (rehearsal_id, member_id, status) VALUES (?, 2, 'UNEXCUSED')", r2);
    }

    /** Inserts a rehearsal for band 1 and returns its generated id (single-threaded test use). */
    private Long seedRehearsal(LocalDate date, String startTime, String endTime, String location, String notes) {
        jdbcTemplate.update(
                "INSERT INTO rehearsals (date, start_time, end_time, location, notes, band_id) VALUES (?, ?, ?, ?, ?, 1)",
                date, startTime, endTime, location, notes);
        return jdbcTemplate.queryForObject("SELECT MAX(id) FROM rehearsals", Long.class);
    }

    private void reseedDeletedMembersIfNeeded() {
        String memberInsert = "INSERT INTO members (first_name, last_name, date_of_birth, email, phone, active, joined_date, email_consent_given, band_id) " +
                             "VALUES (?, ?, ?, ?, ?, ?, CURRENT_DATE, false, 1) RETURNING id";
        try {
            Long janExisting = jdbcTemplate.queryForObject(
                    "SELECT id FROM members WHERE first_name = 'Jan' AND last_name = 'Kowalski'",
                    Long.class);
            if (janExisting == null) {
                Object[] params = {"Jan", "Kowalski", "1990-05-15", "jan@test.com", "123456789", true};
                long janId = jdbcTemplate.queryForObject(memberInsert, Long.class, params);
                System.out.println("[seed] Re-seeded Jan Kowalski (id=" + janId + ")");
            }

            Long annaExisting = jdbcTemplate.queryForObject(
                    "SELECT id FROM members WHERE first_name = 'Anna' AND last_name = 'Nowak'",
                    Long.class);
            if (annaExisting == null) {
                Object[] params = {"Anna", "Nowak", "1985-03-20", "anna@test.com", "987654321", true};
                long annaId = jdbcTemplate.queryForObject(memberInsert, Long.class, params);
                System.out.println("[seed] Re-seeded Anna Nowak (id=" + annaId + ")");
            }

            Integer countBand1 = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM members WHERE band_id = 1", Integer.class);
            if (countBand1 == null || countBand1.intValue() < 2) {
                System.err.println("[seed] WARNING: Expected at least Jan+Anna in band 1, found " + countBand1);
            }
        } catch (Exception e) {
            // Non-fatal: log warning and continue — if seed fails, other tests might still pass via data.sql fallback
            System.err.println("[seed] Could not reseed members (ignoring): " + e.getMessage());
        }
    }


    /**
     * CRITICAL FIX (PostgreSQL CI): a previous test class may delete Member rows while the
     * async welcome/consent flow still holds references to them. Such orphaned rows in the
     * consent tables then violate FKs when Spring Security / listeners re-touch members, so we
     * remove consent + token rows whose parent member no longer exists. Runs before every test.
     */
    private void cleanupOrphanMemberConsents() {
        try {
            jdbcTemplate.update("DELETE FROM member_consents mc WHERE NOT EXISTS "
                    + "(SELECT 1 FROM members m WHERE m.id = mc.member_id)");
            jdbcTemplate.update("DELETE FROM member_consent_tokens mct WHERE NOT EXISTS "
                    + "(SELECT 1 FROM members m WHERE m.id = mct.member_id)");
        } catch (Exception e) {
            System.err.println("[cleanup] Could not remove orphan consent rows (ignoring): " + e.getMessage());
        }
    }

    /**
     * Login only, without navigating anywhere. Use before time-critical seeding: a cold CI
     * login inside {@link #loginAndNavigateTo} can take ~100s with retries — rows committed
     * in that gap are subject to a parallel test class's cleanDatabase() TRUNCATE.
     */
    protected void establishSessionOnly() {
        doLogin();
    }

    protected void loginAndNavigateTo(String path) {
        // Reuse the login flow for consistency, then navigate.
        doLogin();
        // Under shared-Chrome contention a fresh driver.get() can intermittently land on a
        // blank/redirect page (session cookie still propagating), so give the target page
        // one reload before declaring timeout — the page ids render on the second GET.
        for (int attempt = 1; attempt <= 2; attempt++) {
            driver.get(baseUrl() + path);
            try {
                new WebDriverWait(driver, Duration.ofSeconds(30)).pollingEvery(Duration.ofMillis(100))
                    .until(ExpectedConditions.or(
                            ExpectedConditions.presenceOfElementLocated(By.id("content")),
                            ExpectedConditions.presenceOfElementLocated(By.id("compositions-content")),
                            ExpectedConditions.presenceOfElementLocated(By.id("composition-detail"))));
                return;
            } catch (TimeoutException e) {
                if (attempt == 2) {
                    throw e;
                }
                // Session may have expired mid-suite — force re-auth for the retry.
                sessionEstablished = false;
            }
        }
    }

    /**
     * Performs the UI login. Waits for the username/password fields to be
     * visible before typing so we don't race Chrome-151 runner timing (which
     * used to cause NoSuchElementException in CI). Idempotent — if the session
     * is already established and the browser is NOT on /login, this short-circuits.
     */
    protected void loginViaUi() {
        doLogin();
        // Some tests call loginViaUi() expecting "session established, page ready"
        // without a specific destination. Navigate to root so we're safely somewhere.
        driver.get(baseUrl() + "/");
    }

    /**
     * Establishes the authenticated session WITHOUT navigating to any
     * destination page. After the login form submits, the browser already sits
     * on a same-origin page (Spring's default success URL), which is all the
     * synchronous XHR seed helpers ({@code createEventViaApi},
     * {@code inviteMemberToEvent}, {@code setRehearsalAttendance}, …) need for
     * their session + CSRF context. Use instead of
     * {@code loginAndNavigateTo("/some/list")} whenever the list page is NOT
     * the subject of the test — it skips one full server-rendered page load
     * (~0.5 s per test method). Login itself stays per-test on purpose:
     * {@code cleanDatabase()} TRUNCATEs shared tables, so the shared browser
     * session must be re-established for every test (see the false-green trap
     * documented in the spring-boot-selenium-tests skill).
     */
    protected void loginOnly() {
        doLogin();
    }

    private boolean sessionEstablished = false;

    // CDP Page.addScriptToEvaluateOnNewDocument accumulates registrations; add it once per browser.
    private boolean cdpHookRegistered = false;

    private void doLogin() {
        if (sessionEstablished) {
            return; // session persists across the test class's browser instance
        }
        // Under CI (forkCount=1, dozens of UI classes on one shared Chrome session) the
        // login form intermittently renders later than the single 10s window, producing
        // random TimeoutExceptions in loginAndNavigateTo. Retry the whole login — every
        // attempt is idempotent (re-GET /login), so the retry only pays off when the
        // first attempt timed out.
        TimeoutException last = null;
        for (int attempt = 1; attempt <= 3; attempt++) {
            try {
                driver.get(baseUrl() + "/login");
                new WebDriverWait(driver, Duration.ofSeconds(20)).pollingEvery(Duration.ofMillis(100))
                        .until(ExpectedConditions.presenceOfElementLocated(By.cssSelector("input[name='username']")));

                FluentWait<WebDriver> w = new WebDriverWait(driver, Duration.ofSeconds(15)).pollingEvery(Duration.ofMillis(100));
                WebElement usernameField = w.until(ExpectedConditions.visibilityOfElementLocated(By.cssSelector("input[name='username']")));
                usernameField.clear();
                usernameField.sendKeys("admin");

                WebElement passwordField = w.until(ExpectedConditions.visibilityOfElementLocated(By.name("password")));
                passwordField.clear();
                passwordField.sendKeys("admin");

                driver.findElement(By.cssSelector("button[type='submit']")).click();
                w.until(ExpectedConditions.not(ExpectedConditions.urlContains("/login")));
                installTestCsrfHeaderInterceptor(driver);
                sessionEstablished = true;
                return;
            } catch (TimeoutException e) {
                last = e;
                sessionEstablished = false;
            }
        }
        throw new IllegalStateException("UI login failed after 3 attempts", last);
    }

    /**
     * Pentest P1: the CSRF flow is enabled on the test chain (mirror of production), so
     * every state-changing request fired from test scripts must carry X-XSRF-TOKEN. The
     * shared helpers in this class set it inline, but many UI tests seed/cleanup data with
     * raw {@code XMLHttpRequest} blocks and plain {@code fetch(..., {method:'DELETE'})}.
     * Instead of editing all of them, install a one-time prototype-level interceptor that
     * adds the header from the XSRF-TOKEN cookie for POST/PUT/PATCH/DELETE. Test-only —
     * production JS (windband-utils.js, htmx:configRequest) already sends it explicitly.
     */
    private void installTestCsrfHeaderInterceptor(WebDriver driver) {
        // Test-only CSRF bridge: injects X-XSRF-TOKEN (from the readable XSRF-TOKEN cookie)
        // into state-changing XHR/fetch calls so that inline test scripts don't need to
        // repeat the header manually. Production JS (windband-utils.js, htmx:configRequest)
        // already sends it explicitly — this code never ships.
        String script = "(function () {" +
                "  if (window.__wmTestCsrfHook) return;" +
                "  window.__wmTestCsrfHook = true;" +
                "  function token() {" +
                "    var m = document.cookie.split('; ').find(function (c) { return c.indexOf('XSRF-TOKEN=') === 0; });" +
                "    return m ? m.substring(11) : null;" +
                "  }" +
                "  function mutating(method) {" +
                "    return method && 'POST PUT PATCH DELETE'.indexOf(String(method).toUpperCase()) >= 0;" +
                "  }" +
                "  var origOpen = XMLHttpRequest.prototype.open;" +
                "  var origSend = XMLHttpRequest.prototype.send;" +
                "  var origSetHeader = XMLHttpRequest.prototype.setRequestHeader;" +
                "  XMLHttpRequest.prototype.open = function (method, url) {" +
                "    this.__wmMethod = method; return origOpen.apply(this, arguments);" +
                "  };" +
                "  XMLHttpRequest.prototype.setRequestHeader = function (name, value) {" +
                "    this.__wmHdrs = this.__wmHdrs || {};" +
                "    this.__wmHdrs[String(name).toLowerCase()] = true;" +
                "    return origSetHeader.apply(this, arguments);" +
                "  };" +
                "  XMLHttpRequest.prototype.send = function (body) {" +
                "    if (mutating(this.__wmMethod)) {" +
                "      var t = token();" +
                "      if (t && !(this.__wmHdrs && this.__wmHdrs['x-xsrf-token'])) {" +
                "        origSetHeader.call(this, 'X-XSRF-TOKEN', t);" +
                "      }" +
                "    }" +
                "    return origSend.apply(this, arguments);" +
                "  };" +
                "  var origFetch = window.fetch;" +
                "  window.fetch = function (input, init) {" +
                "    try {" +
                "      var method = (init && init.method) || (input && input.method) || 'GET';" +
                "      if (mutating(method)) {" +
                "        var h;" +
                "        try { h = new Headers(init && init.headers ? init.headers : null); }" +
                "        catch (e1) { h = new Headers(); }" +
                "        if (!h.has('X-XSRF-TOKEN')) {" +
                "          var t2 = token();" +
                "          if (t2) h.set('X-XSRF-TOKEN', t2);" +
                "        }" +
                "        init = Object.assign({}, init, {headers: h});" +
                "      }" +
                "    } catch (e2) { /* interceptor must never break the caller */ }" +
                "    return origFetch.call(this, input, init);" +
                "  };" +
                "})()";
        if (!cdpHookRegistered && driver instanceof org.openqa.selenium.chromium.HasCdp hasCdp) {
            try {
                java.util.Map<String, Object> params = new java.util.LinkedHashMap<>();
                params.put("source", script);
                hasCdp.executeCdpCommand("Page.addScriptToEvaluateOnNewDocument", params);
                cdpHookRegistered = true; // registration is per-browser and persistent
            } catch (Throwable t) {
                // CDP unavailable — per-document install below is the best we can do.
                System.err.println("[UiTestBase] CDP hook failed, falling back: " + t);
            }
        } else if (!cdpHookRegistered) {
            System.err.println("[UiTestBase] driver does not implement HasCdp; per-document CSRF hook only");
        }
        // Install on the current document too — addScriptToEvaluateOnNewDocument covers
        // all FUTURE navigations in this tab (the login page may already be loaded here).
        try {
            ((org.openqa.selenium.JavascriptExecutor) driver).executeScript(script, "hook-install");
        } catch (RuntimeException e) {
            System.err.println("[UiTestBase] current-doc install failed: " + e);
        }
    }

    /**
     * Creates a test instrument scoped to band 1 (the default Test Band).
     *
     * <p>After V28 the {@code instruments.band_id} column is NOT NULL and the
     * band-scoped query in {@code MemberPageController} (which feeds the
     * {@code <select name="instrumentId">} on the member form) returns only
     * rows where {@code band_id = activeTeamId}. The test admin user always
     * belongs to band 1, so any test that needs an instrument to appear in
     * that dropdown MUST create the instrument with {@code band_id = 1}.
     * Plain {@code Instrument.create(name)} produces a {@code band = null}
     * row that the dropdown will never see, breaking the test.
     *
     * @param name unique instrument name (callers should include a UUID/random
     *             suffix to avoid collisions across tests in the shared H2 DB)
     * @return the auto-generated instrument id
     */
    protected Long createTestBand1Instrument(String name) {
        return createTestBand1Instrument(name, 0);
    }

    /**
     * Inserts a band-1 member directly into the shared H2 test database.
     * Used by UI tests whose purpose is NOT to verify the member form — they
     * need a deterministic, unique member row for tagging / filtering
     * scenarios and driving the form per-member adds ~250 ms of login/POST
     * overhead per seed (loginAndNavigateTo + submit wait). This helper is
     * the fast path; UI tests that genuinely test the member form keep their
     * own inline flow.
     *
     * <p>Required NOT-NULL columns are filled with sensible defaults
     * ({@code active=true}, {@code joinedDate=today}); the caller controls the
     * name and (optionally) date of birth so filter / search tests can rely on
     * exact strings. Callers should include a UUID suffix in the name, as with
     * every other seed helper in this class.
     *
     * @param firstName   required, stored verbatim
     * @param lastName    required, stored verbatim
     * @param dateOfBirth nullable; use null for "no DOB" rows
     * @return auto-generated member id
     */
    protected Long createTestBand1Member(String firstName, String lastName, java.time.LocalDate dateOfBirth) {
        org.springframework.jdbc.support.GeneratedKeyHolder kh =
                new org.springframework.jdbc.support.GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            var ps = con.prepareStatement(
                    "INSERT INTO members (first_name, last_name, date_of_birth, active, joined_date, email_consent_given, band_id) " +
                    "VALUES (?, ?, ?, TRUE, CURRENT_DATE, FALSE, 1)",
                    java.sql.Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, firstName);
            ps.setString(2, lastName);
            if (dateOfBirth != null) {
                ps.setDate(3, java.sql.Date.valueOf(dateOfBirth));
            } else {
                ps.setNull(3, java.sql.Types.DATE);
            }
            return ps;
        }, kh);
        Number key = kh.getKey();
        if (key == null) {
            throw new IllegalStateException("Failed to obtain generated id for test member: " + firstName);
        }
        return key.longValue();
    }

    protected Long createTestBand1Instrument(String name, int sortPriority) {
        // Plain INSERT + JdbcTemplate-generated key (works on every H2/PostgreSQL version)
        org.springframework.jdbc.support.GeneratedKeyHolder kh =
                new org.springframework.jdbc.support.GeneratedKeyHolder();
        jdbcTemplate.update(con -> {
            var ps = con.prepareStatement(
                    "INSERT INTO instruments (name, description, sort_priority, band_id) VALUES (?, ?, ?, 1)",
                    java.sql.Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, name);
            ps.setString(2, "test fixture");
            ps.setInt(3, sortPriority);
            return ps;
        }, kh);
        Number key = kh.getKey();
        if (key == null) {
            throw new IllegalStateException("Failed to obtain generated id for test instrument: " + name);
        }
        return key.longValue();
    }

    /**
     * Helper: invite a member to an event via API (synchronous XHR).
     * Used in UI tests that need to set up event participants before testing filters.
     */
    protected void inviteMemberToEvent(Long eventId, Long memberId) {
        org.openqa.selenium.JavascriptExecutor js = (org.openqa.selenium.JavascriptExecutor) driver;
        js.executeScript(
                "var xhr = new XMLHttpRequest();" +
                "xhr.open('POST', '/api/events/' + arguments[0] + '/invite', false);" +
                "xhr.setRequestHeader('Content-Type', 'application/json');" +
                "var csrf = document.cookie.split('; ').find(c => c.startsWith('XSRF-TOKEN='));" +
                "if (csrf) xhr.setRequestHeader('X-XSRF-TOKEN', csrf.split('=')[1]);" +
                "xhr.send(JSON.stringify({eventId: arguments[0], memberId: arguments[1]}));" +
                "return xhr.status;", eventId, memberId);
    }

    /**
     * Helper: set event response (CONFIRMED, DECLINED, LATER, NO_RESPONSE) via API.
     * Used in UI tests that need to configure participation responses before testing filters.
     */
    protected void setEventResponse(Long eventId, Long memberId, String response) {
        org.openqa.selenium.JavascriptExecutor js = (org.openqa.selenium.JavascriptExecutor) driver;
        js.executeScript(
                "var xhr = new XMLHttpRequest();" +
                "xhr.open('POST', '/api/events/' + arguments[0] + '/response', false);" +
                "xhr.setRequestHeader('Content-Type', 'application/json');" +
                "var csrf = document.cookie.split('; ').find(c => c.startsWith('XSRF-TOKEN='));" +
                "if (csrf) xhr.setRequestHeader('X-XSRF-TOKEN', csrf.split('=')[1]);" +
                "xhr.send(JSON.stringify({eventId: arguments[0], memberId: arguments[1], response: arguments[2]}));" +
                "return xhr.status;", eventId, memberId, response);
    }

    /**
     * Helper: invite a member to a rehearsal via API (synchronous XHR).
     * Used in UI tests that need to set up rehearsal participants before testing filters.
     */
    protected void inviteMemberToRehearsal(Long rehearsalId, Long memberId) {
        org.openqa.selenium.JavascriptExecutor js = (org.openqa.selenium.JavascriptExecutor) driver;
        js.executeScript(
                "var xhr = new XMLHttpRequest();" +
                "xhr.open('POST', '/api/rehearsals/' + arguments[0] + '/invite', false);" +
                "xhr.setRequestHeader('Content-Type', 'application/json');" +
                "var csrf = document.cookie.split('; ').find(c => c.startsWith('XSRF-TOKEN='));" +
                "if (csrf) xhr.setRequestHeader('X-XSRF-TOKEN', csrf.split('=')[1]);" +
                "xhr.send(JSON.stringify({rehearsalId: arguments[0], memberId: arguments[1]}));" +
                "return xhr.status;", rehearsalId, memberId);
    }

    /**
     * Helper: create a future-dated rehearsal via API (synchronous XHR) and
     * return its generated id. Used by UI tests that need a deterministic,
     * unique rehearsal instance without driving the whole form flow.
     */
    protected Long createRehearsalViaApi(String nameHint, LocalDate date) {
        org.openqa.selenium.JavascriptExecutor js = (org.openqa.selenium.JavascriptExecutor) driver;
        Object idObj = js.executeScript(
                "var xhr = new XMLHttpRequest();" +
                "xhr.open('POST', '/api/rehearsals', false);" +
                "xhr.setRequestHeader('Content-Type', 'application/json');" +
                "var csrf = document.cookie.split('; ').find(function (c) { return c.startsWith('XSRF-TOKEN='); });" +
                "if (csrf) xhr.setRequestHeader('X-XSRF-TOKEN', csrf.split('=')[1]);" +
                "xhr.send(JSON.stringify({date: arguments[0], startTime: '18:00', endTime: '20:00', location: arguments[1]}));" +
                "var parsed = JSON.parse(xhr.responseText); return parsed && parsed.id !== undefined ? String(parsed.id) : null;",
                date.toString(), nameHint == null ? "" : nameHint);
        if (idObj == null) return null;
        // Selenium returns a Long (for JSON number ids) or a String — normalise.
        String id = (idObj instanceof Number n) ? String.valueOf(n) : String.valueOf(idObj);
        return id.isEmpty() ? null : Long.valueOf(id);
    }

    /**
     * Helper: set rehearsal attendance status (PRESENT, EXCUSED, UNEXCUSED, NO_RESPONSE) via API.
     * Used in UI tests that need to configure attendance before testing filters.
     */
    protected void setRehearsalAttendance(Long rehearsalId, Long memberId, String status) {
        org.openqa.selenium.JavascriptExecutor js = (org.openqa.selenium.JavascriptExecutor) driver;
        js.executeScript(
                "var xhr = new XMLHttpRequest();" +
                "xhr.open('POST', '/api/rehearsals/' + arguments[0] + '/attendance', false);" +
                "xhr.setRequestHeader('Content-Type', 'application/json');" +
                "var csrf = document.cookie.split('; ').find(c => c.startsWith('XSRF-TOKEN='));" +
                "if (csrf) xhr.setRequestHeader('X-XSRF-TOKEN', csrf.split('=')[1]);" +
                "xhr.send(JSON.stringify({rehearsalId: arguments[0], memberId: arguments[1], status: arguments[2]}));" +
                "return xhr.status;", rehearsalId, memberId, status);
    }

    /**
     * Helper: create a band event via API (synchronous XHR) and return its generated id.
     * Used by UI tests that need a deterministic event row without driving the full form
     * flow — same pattern as {@link #createRehearsalViaApi}. The browser must already be
     * on a same-origin page; callers navigate to the target page right after.
     */
    protected Long createEventViaApi(String name, LocalDate date) {
        org.openqa.selenium.JavascriptExecutor js = (org.openqa.selenium.JavascriptExecutor) driver;
        Object idObj = js.executeScript(
                "var xhr = new XMLHttpRequest();" +
                "xhr.open('POST', '/api/events', false);" +
                "xhr.setRequestHeader('Content-Type', 'application/json');" +
                "var csrf = document.cookie.split('; ').find(function (c) { return c.startsWith('XSRF-TOKEN='); });" +
                "if (csrf) xhr.setRequestHeader('X-XSRF-TOKEN', csrf.split('=')[1]);" +
                "xhr.send(JSON.stringify({name: arguments[0], date: arguments[1], startTime: '18:00', location: 'Sala koncertowa', eventType: 'CONCERT'}));" +
                "var parsed = JSON.parse(xhr.responseText); return parsed && parsed.id !== undefined ? String(parsed.id) : null;",
                name, date.toString());
        if (idObj == null) return null;
        String id = (idObj instanceof Number n) ? String.valueOf(n) : String.valueOf(idObj);
        return id.isEmpty() ? null : Long.valueOf(id);
    }

    /**
     * Fills the {@code email}/{@code phone} columns of a member previously created by
     * {@link #createTestBand1Member}. Needed by UI tests whose form-edit flow pre-sets
     * those fields (the SQL insert leaves them null).
     */
    protected void addEmailPhoneToMember(Long memberId, String email, String phone) {
        jdbcTemplate.update(
                "UPDATE members SET email = ?, phone = ? WHERE id = ?",
                email, phone, memberId);
    }
}
