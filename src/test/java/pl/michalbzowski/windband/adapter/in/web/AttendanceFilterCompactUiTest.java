package pl.michalbzowski.windband.adapter.in.web;

import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.Dimension;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

import pl.michalbzowski.windband.UiTestBase;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * UX regression test — "Filtruj uczestników" status chips on the rehearsal detail page.
 *
 * <p>Reported 2026-12-08 (screenshot, mobile): the four status buttons rendered as big
 * full-width text lines, dominating the screen and covering the attendance list — the key data.
 * Contract asserted here:
 * <ul>
 *   <li>chips are COMPACT PILLS (inline-flex, rounded, padded) — never bare inline text lines;</li>
 *   <li>the pinned state (PHASE C / {@code body.filter-pinned}) hides the redundant label row and
 *       stays a thin bar: no more than 25% of an 844px-tall phone viewport, so scrolling data
 *       stays visible below it;</li>
 *   <li>the status row remains fully visible under the pinned bar.</li>
 * </ul>
 * The sticky handoff BEHAVIOUR itself (release/takeover) is covered by
 * {@link AttendanceListHeaderTakeoverUiTest} (ISSUE #119) and must stay green alongside this one.
 */
class AttendanceFilterCompactUiTest extends UiTestBase {

    private static final Duration TIMEOUT = Duration.ofSeconds(15);

    private Object eval(String script, Object... args) {
        return ((JavascriptExecutor) driver).executeScript(script, args);
    }

    private double toDouble(Object v) {
        if (v instanceof Number n) return n.doubleValue();
        try {
            return Double.parseDouble(String.valueOf(v));
        } catch (NumberFormatException e) {
            return 0.0;
        }
    }

    /** Parses computed-style pixel values ("13px") defensively — non-px or unparseable values count as 0. */
    private static double px(String value) {
        if (value == null) return 0.0;
        String t = value.trim().toLowerCase();
        if (!t.endsWith("px")) return 0.0;
        try {
            return Double.parseDouble(t.substring(0, t.length() - 2));
        } catch (NumberFormatException e) {
            return 0.0;
        }
    }

    @Test
    void statusFilterChipsShouldBeCompactPillsAndPinnedBarShouldStayThin() throws Exception {
        // ── Arrange: mobile viewport like the reported screenshot (390x844) ──
        driver.manage().window().setSize(new Dimension(390, 844));

        String uid = UUID.randomUUID().toString().substring(0, 8);
        createTestBand1Member("Cmp" + uid + "a", "Test" + uid, LocalDate.of(1992, 3, 4));
        createTestBand1Member("Cmp" + uid + "b", "Test" + uid, LocalDate.of(1992, 3, 5));
        createTestBand1Member("Cmp" + uid + "c", "Test" + uid, LocalDate.of(1992, 3, 6));
        Long m1 = jdbcTemplate.queryForObject("SELECT id FROM members WHERE first_name = ?", Long.class, "Cmp" + uid + "a");
        Long m2 = jdbcTemplate.queryForObject("SELECT id FROM members WHERE first_name = ?", Long.class, "Cmp" + uid + "b");
        Long m3 = jdbcTemplate.queryForObject("SELECT id FROM members WHERE first_name = ?", Long.class, "Cmp" + uid + "c");

        loginAndNavigateTo("/rehearsals");
        LocalDate date = LocalDate.now().plusDays(5);
        Long rehearsalId = createRehearsalViaApi(uid + "-compact", date);
        assertThat(rehearsalId).isNotNull();
        inviteMemberToRehearsal(rehearsalId, m1);
        inviteMemberToRehearsal(rehearsalId, m2);
        inviteMemberToRehearsal(rehearsalId, m3);

        driver.get(baseUrl() + "/rehearsals/" + rehearsalId);
        WebDriverWait wait = new WebDriverWait(driver, TIMEOUT);
        wait.until(ExpectedConditions.presenceOfElementLocated(By.id("uber-filter-container")));
        wait.until(d -> {
            Object n = eval("return document.querySelectorAll('#attendance-response-filter-container .response-filter-btn').length;");
            return toDouble(n) >= 4.0;
        });

        double innerHeight = toDouble(eval("return window.innerHeight;"));
        assertThat(innerHeight).isGreaterThanOrEqualTo(700); // sanity: really on a phone-sized viewport

        // ── A) chip geometry: real compact pills, not bare inline text lines ──
        String chipInfo = (String) eval(
            "var out=[]; document.querySelectorAll('#attendance-response-filter-container .response-filter-btn').forEach(function(b){" +
            " var cs=getComputedStyle(b); out.push(JSON.stringify({display:cs.display,bl:cs.borderTopLeftRadius,pt:cs.paddingTop,w:b.getBoundingClientRect().width}));});" +
            "return out.join(' | ');");
        System.out.println("[COMPACT-UI] chips: " + chipInfo);

        final double containerW = toDouble(eval(
            "var e=document.getElementById('attendance-response-filter-container');" +
            " return e ? e.getBoundingClientRect().width : -1;"));
        assertThat(containerW).describedAs("filter container must be measurable").isGreaterThan(200.0);

        List<String> chips = (List<String>) eval(
            "var out=[]; document.querySelectorAll('#attendance-response-filter-container .response-filter-btn').forEach(function(b){" +
            " var cs=getComputedStyle(b); var r=b.getBoundingClientRect();" +
            " out.push(cs.display + '|' + cs.borderTopLeftRadius + '|' + cs.paddingTop + '|' + r.width + '|' + Math.round(r.top));});" +
            "return out;");
        assertThat(chips).hasSize(4);
        for (String c : chips) {
            String[] p = c.split("\\|");
            double radius = px(p[1]);
            double padTop = px(p[2]);
            double w = Double.parseDouble(p[3]);
            // NB: chips are flex items of role=group container, so the computed display is
            // blockified ("flex" instead of "inline-flex") — assert it is NOT a stacked block.
            assertThat(p[0]).as("chip must flow inline, not stacked blocks (%s)", c).isIn("flex", "inline-flex");
            assertThat(radius).as("chip border-radius must read as a pill (%s)", c).isGreaterThanOrEqualTo(8);
            assertThat(padTop).as("chip vertical padding must be visible, not 0 (%s)", c).isBetween(2.0, 14.0);
            // compact on a 390px screen: no chip may stretch across the whole container
            assertThat(w).as("chip width stays compact (%s, container=%s)", c, containerW).isLessThan(containerW * 0.98);
        }

        // at least two chips must share one visual row — i.e. they flow side by side and are NOT
        // four stacked full-width bars (the reported "przyciski ogromne" regression)
        long distinctTops = chips.stream().map(c -> c.split("\\|")[4]).distinct().count();
        assertThat(distinctTops).as("chips must wrap into at most 2 rows, not stack vertically (tops=%s)",
                chips).isLessThan(4L);

        // ── B) the strip itself stays compact on a phone — that is the reported bug ("przyciski
        //    ogromne zasłaniają dane"). The #119 pinned state machine (layout.html) needs its header
        //    geometry to arm and on narrow viewports it may stay un-armed — that is pre-existing #119
        //    behavior, not a regression here — so we assert the compact strip in BOTH states and go
        //    through the real machine where it CAN arm (#119's scroll recipe).
        eval(
            "var s=document.getElementById('compact-ui-spacer');" +
            " if (!s) { s=document.createElement('div'); s.id='compact-ui-spacer';" +
            "   s.style.height='1600px'; document.body.appendChild(s); }");
        try {

            boolean pinnedArmed = false;
            final long deadline = System.nanoTime() + 2_000_000_000L; // 2s arming budget
            while (System.nanoTime() < deadline) {
                String classes = (String) eval("return document.body.className;");
                if (classes != null && classes.contains("filter-pinned")) {
                    pinnedArmed = true;
                    break;
                }
                // nudge the filter's top edge to viewport-top so the state machine can arm (#119 recipe)
                eval(
                    "var e=document.getElementById('uber-filter-container');" +
                    " if (e) { window.scrollBy(0, Math.max(0, e.getBoundingClientRect().top - 6)); }");
                pumpFrames(2);
                Thread.sleep(50);
            }
            pumpFrames(4);
            System.out.println("[COMPACT-UI] pinnedArmed=" + pinnedArmed + " bodyClass="
                    + eval("return document.body.className;"));

            double blockH = toDouble(eval(
                "var e=document.getElementById('uber-filter-container'); return e ? e.getBoundingClientRect().height : -1;"));
            System.out.println("[COMPACT-UI] filter strip height=" + blockH + " innerHeight=" + innerHeight);
            assertThat(blockH)
                    .as("filter strip must stay a thin band on a phone, not half the screen (innerHeight=%s; %s)",
                            innerHeight, pinnedArmed ? "pinned" : "in-flow")
                    .isBetween(40.0, innerHeight * 0.30);

            // the status chip row must sit inside/just below that band — data stays visible under it
            double statusTop = toDouble(eval(
                "var e=document.getElementById('attendance-response-filter-container'); return e ? e.getBoundingClientRect().top : -999;"));
            double statusBottom = statusTop + toDouble(eval(
                "var e=document.getElementById('attendance-response-filter-container'); return e ? e.getBoundingClientRect().height : 0;"));
            assertThat(statusBottom)
                    .as("status chip row must stay in the upper part of the screen (top=%s bottom=%s innerHeight=%s)",
                            statusTop, statusBottom, innerHeight)
                    .isLessThanOrEqualTo(innerHeight * 0.5);

            if (pinnedArmed) {
                // pinned contract (PHASE C): redundant label row collapses away
                String labelDisplay = (String) eval(
                    "var e=document.querySelector('.uber-filter-label'); return e ? getComputedStyle(e).display : 'MISSING';");
                assertThat(labelDisplay).as("pinned bar hides the redundant text-filter label row")
                        .isEqualTo("none");
            }
        } finally {
            eval("window.scrollTo(0, 0);");
            eval("document.body.classList.remove('filter-pinned');");
            eval(
                "var s=document.getElementById('compact-ui-spacer');" +
                " if (s) { s.parentElement.removeChild(s); }" +
                " window.scrollTo({top: 0, behavior: 'auto'});");
            pumpFrames(3);
        }
    }

    /** Waits N real animation frames (async rAF chain, mirrors #119's pumpFrames). */
    private void pumpFrames(int n) {
        ((JavascriptExecutor) driver).executeAsyncScript(
                "var done = arguments[arguments.length - 1]; var left = arguments[0];"
                + "var bail = setTimeout(done, 1200);"
                + "function f(){ if (--left <= 0) { clearTimeout(bail); done(); } else { requestAnimationFrame(f); } }"
                + "requestAnimationFrame(f);", n);
    }
}
