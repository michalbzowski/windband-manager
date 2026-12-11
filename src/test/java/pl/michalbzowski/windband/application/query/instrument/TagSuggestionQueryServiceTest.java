package pl.michalbzowski.windband.application.query.instrument;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;
import pl.michalbzowski.windband.BaseIntegrationTest;
import pl.michalbzowski.windband.application.command.member.InstrumentCommandService;
import pl.michalbzowski.windband.application.query.instrument.TagSuggestionQueryService.Suggestion;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 2026-12-ksiazeczki (T2) — "Zaproponuj grupowanie": word-prefix matching (case-/diacritic-
 * insensitive, boundary required, longest root wins), suggestion data is read-only and must never
 * apply the grouping by itself.
 */
@Transactional
class TagSuggestionQueryServiceTest extends BaseIntegrationTest {

    private static final Long BAND_A = 1L;    // V0 seed band

    @Autowired
    private TagSuggestionQueryService suggestions;

    @Autowired
    private InstrumentCommandService cmd;

    private long run;

    @BeforeEach
    void setUp() {
        run = System.nanoTime();
    }

    @Test
    void proposesTheLongestMatchingRootForFamilyNames() {
        // The child name must start with the root name (normalized) + a word boundary:
        // "Sugestia<run>" ⊂ "Sugestia<run> basowy".
        String root = "Sugestia" + run;
        String childName = root + " basowy";
        cmd.createInstrument(root, "", 20, BAND_A);
        Long childId = cmd.createInstrument(childName, "", 21, BAND_A).getId();

        List<Suggestion> rows = suggestions.suggestForBand(BAND_A);

        Optional<Suggestion> proposed = rows.stream()
                .filter(s -> s.childName().equals(childName))
                .findFirst();
        assertThat(proposed).isPresent();
        assertThat(proposed.get().parentId()).isNotNull();
        assertThat(proposed.get().childId()).isEqualTo(childId);
    }

    @Test
    void refusesBoundaryCrossingClaims() {
        // "SugestiaX<run>" must not claim "SugestiaX<run>cjonarz" — no word boundary after the prefix.
        String root = "SugestiaX" + run;
        cmd.createInstrument(root, "", 22, BAND_A);
        String notChild = root + "cjonarz";
        cmd.createInstrument(notChild, "", 23, BAND_A);

        List<Suggestion> rows = suggestions.suggestForBand(BAND_A);
        assertThat(rows).noneMatch(s -> s.childName().equals(notChild));
    }

    @Test
    void alreadyGroupedTagsAreNotProposedAgain() {
        String rootName = "Grupa" + run;
        String childName = rootName + " 1";
        Long rootId = cmd.createInstrument(rootName, "", 24, BAND_A).getId();
        Long childId = cmd.createInstrument(childName, "", 25, BAND_A).getId();

        List<Suggestion> before = suggestions.suggestForBand(BAND_A);
        assertThat(before).anyMatch(s -> s.childName().equals(childName));

        cmd.updateParentTag(childId, rootId, BAND_A);    // apply through the regular write path

        List<Suggestion> after = suggestions.suggestForBand(BAND_A);
        assertThat(after).noneMatch(s -> s.childName().equals(childName));
    }
}
