package pl.michalbzowski.windband.adapter.in.web;

import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.testcontainers.shaded.org.awaitility.Awaitility;
import pl.michalbzowski.windband.UiTestBase;

import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Issue #281 — po zaproszeniu grupy na wydarzenia zaproszone osoby muszą być
 * natychmiast widoczne w tabeli uczestników BEZ ręcznego przeładowania strony.
 *
 * <p>Existing guard ({@code EventInviteGroupUiTest}) re-navigates the page INSIDE its
 * Awaitility loop ({@code driver.get(...)}), i.e. it proves only that the invites were
 * persisted — it would still pass on a build where the live refresh regressed and the
 * user was forced to press F5 (exactly the reported symptom). This test asserts the
 * user-visible contract instead: after confirming the unified invite modal, both group
 * members show up in {@code #participants-table} in the LIVE DOM and the browser URL is
 * unchanged, i.e. the update came from the HTMX outerHTML swap, not a navigation.
 *
 * <p>Mirrors the proven-green pattern of {@code RehearsalInviteCountersRefreshUiTest}
 * (issue #272 / PR #304) on the event surface.
 */
class EventInviteGroupLiveRefreshUiTest extends UiTestBase {

    @Test
    void inviteGroup_showsParticipantsWithoutPageReload() {
        // Order matters: group/member/event XHRs run inside the browser, so they
        // need a loaded, authenticated page first.
        loginOnly();
        WebDriverWait wait = new WebDriverWait(driver, Duration.ofSeconds(20));
        JavascriptExecutor js = (JavascriptExecutor) driver;
        String uid = UUID.randomUUID().toString().substring(0, 8);

        Long alphaId = createTestBand1Member("LiveAlpha" + uid, "Kowalski" + uid, null);
        Long betaId = createTestBand1Member("LiveBeta" + uid, "Nowak" + uid, null);

        // Manual group holding exactly these two members (synchronous XHRs: the
        // invite-options read below must see the committed membership).
        String groupName = "GrupaLive" + uid;
        Long groupId = createGroupViaApi(groupName);
        addMemberToGroupViaApi(groupId, alphaId);
        addMemberToGroupViaApi(groupId, betaId);

        Long eventId = createEventViaApi("WydarzenieLive" + uid, LocalDate.now().plusDays(3));
        assertThat(eventId).isNotNull();

        loginAndNavigateTo("/events/" + eventId);
        wait.until(ExpectedConditions.presenceOfElementLocated(By.id("open-invite-btn")));

        // Baseline: brand-new event — no invited participants yet.
        assertThat(driver.findElements(By.cssSelector("#participants-table tbody tr[data-member-id]")))
                .as("no participants before the group invite")
                .isEmpty();

        // The whole point of the issue: the refresh after confirm must NOT be a page
        // navigation — URL before and after must match.
        String urlBefore = driver.getCurrentUrl().trim();

        // Open the unified invite modal (JS click: sticky nav can intercept).
        js.executeScript("document.getElementById('open-invite-btn').click();");
        wait.until(ExpectedConditions.presenceOfElementLocated(By.cssSelector(".invitation-row")));

        // Resolve the group row's data-id once, then click it at click time via a
        // fresh selector match (the component re-renders on every selection change).
        String groupIdAttr = wait.until(d -> d.findElements(By.cssSelector(".invitation-row[data-kind='group']")).stream()
                .filter(r -> r.getText().contains(groupName))
                .map(r -> r.getAttribute("data-id"))
                .filter(s -> s != null && !s.isEmpty())
                .findFirst().orElse(null));
        assertThat(groupIdAttr).as("group row present in the unified modal").isNotNull();
        js.executeScript(
                "var r=document.querySelector('.invitation-row[data-kind=\"group\"][data-id=\"" + groupIdAttr + "\"]');"
                        + " if(r) r.click();");

        WebElement confirm = wait.until(d -> {
            List<WebElement> all = d.findElements(By.cssSelector(".invitation-confirm"));
            return all.stream().filter(WebElement::isEnabled).findFirst().orElse(null);
        });
        assertThat(confirm).as("confirm button enabled after group selection").isNotNull();
        js.executeScript("arguments[0].click();", confirm);

        // THE CONTRACT (issue #281): both members land in the participants table of
        // the LIVE DOM — no driver.get() anywhere in this wait, so a regression that
        // drops the htmx swap (user forced to press F5) fails here.
        Awaitility.await().atMost(Duration.ofSeconds(40)).untilAsserted(() -> {
            List<WebElement> rows = driver.findElements(
                    By.cssSelector("#participants-table tbody tr[data-member-id]"));
            boolean hasAlpha = rows.stream()
                    .anyMatch(r -> String.valueOf(alphaId).equals(r.getAttribute("data-member-id")));
            boolean hasBeta = rows.stream()
                    .anyMatch(r -> String.valueOf(betaId).equals(r.getAttribute("data-member-id")));
            assertThat(hasAlpha).as("group member Alpha visible without page reload").isTrue();
            assertThat(hasBeta).as("group member Beta visible without page reload").isTrue();
            assertThat(rows).as("exactly the two invited members, no extras, no missing")
                    .hasSize(2);
        });

        // No full-page navigation happened between confirm and the swap.
        assertThat(driver.getCurrentUrl().trim())
                .as("the update came from an HTMX swap, not a reload")
                .isEqualTo(urlBefore);
    }

    private Long createGroupViaApi(String groupName) {
        String id = (String) ((JavascriptExecutor) driver).executeScript(
                "var xhr = new XMLHttpRequest();" +
                        "xhr.open('POST', '/api/groups', false);" +
                        "xhr.setRequestHeader('Content-Type', 'application/json');" +
                        "xhr.send(JSON.stringify({name: arguments[0], description: 'live-ref-test'}));" +
                        "var parsed = JSON.parse(xhr.responseText);" +
                        "return parsed.id !== undefined ? String(parsed.id) : null;", groupName);
        return id != null ? Long.valueOf(id) : null;
    }

    private void addMemberToGroupViaApi(Long groupId, Long memberId) {
        ((JavascriptExecutor) driver).executeScript(
                "var xhr = new XMLHttpRequest();" +
                        "xhr.open('POST', '/api/groups/' + arguments[0] + '/members/' + arguments[1], false);" +
                        "xhr.send();", String.valueOf(groupId), String.valueOf(memberId));
    }
}
