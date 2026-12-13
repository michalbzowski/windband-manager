package pl.michalbzowski.windband.application.command.member;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;
import pl.michalbzowski.windband.BaseIntegrationTest;
import pl.michalbzowski.windband.domain.band.BandRepository;
import pl.michalbzowski.windband.domain.member.Instrument;
import pl.michalbzowski.windband.domain.member.Instrument.SubtagValidationException;
import pl.michalbzowski.windband.domain.member.InstrumentRepository;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 2026-12-ksiazeczki (T1/T2) — the sub-tag write path on PostgreSQL: parent-link rules
 * (self-parent and depth two are readable conflicts, ungrouping works) and the delete guard that
 * protects a root carrying attached sub-tags.
 */
@Transactional
class InstrumentSubtagTest extends BaseIntegrationTest {

    private static final Long BAND_A = 1L;    // V0 seed band

    @Autowired
    private InstrumentCommandService cmd;

    @Autowired
    private InstrumentRepository instruments;

    @Autowired
    private BandRepository bands;

    private long run;

    @BeforeEach
    void setUp() {
        assertThat(bands.findById(BAND_A)).isPresent();
        run = System.nanoTime();
    }

    @Test
    void aRootCanBeGroupedIntoAChildAndReadBackThroughThePort() {
        Instrument root = cmd.createInstrument("Korzeń " + run, "tag bazowy", 10, BAND_A);
        Instrument child = cmd.createInstrument("Korzeń 2 " + run, "", 11, BAND_A);

        Instrument updated = cmd.updateParentTag(child.getId(), root.getId(), BAND_A);
        assertThat(updated.isSubtag()).isTrue();

        Instrument reloaded = instruments.findByIdAndBandId(child.getId(), BAND_A).orElseThrow();
        assertThat(reloaded.getParentTag()).isNotNull();
        assertThat(reloaded.getParentTag().getId()).isEqualTo(updated.getParentTag().getId());
        List<Instrument> attached = instruments.findSubtagsByParent(root);
        assertThat(attached).extracting(Instrument::getName).contains("Korzeń 2 " + run);
    }

    @Test
    void ungroupingRemovesTheParentLinkAgain() {
        Instrument root = cmd.createInstrument("Macierz " + run, "", 10, BAND_A);
        Instrument child = cmd.createInstrument("Macierz 1 " + run, "", 11, BAND_A);
        cmd.updateParentTag(child.getId(), root.getId(), BAND_A);

        Instrument backToRoot = cmd.updateParentTag(child.getId(), null, BAND_A);
        assertThat(backToRoot.isSubtag()).isFalse();
        assertThat(instruments.findSubtagsByParent(root)).isEmpty();
    }

    @Test
    void aTagCannotBeItsOwnParent() {
        Instrument lonely = cmd.createInstrument("Samotny " + run, "", 12, BAND_A);
        assertThatThrownBy(() -> cmd.updateParentTag(lonely.getId(), lonely.getId(), BAND_A))
                .isInstanceOf(SubtagValidationException.class)
                .hasMessageContaining("rodzicem samego siebie");
    }

    @Test
    void aSubtagCannotGroupAnotherSubtag() {
        Instrument root = cmd.createInstrument("Głębokość " + run, "", 13, BAND_A);
        Instrument child = cmd.createInstrument("Głębokość 1 " + run, "", 14, BAND_A);
        Instrument grandchild = cmd.createInstrument("Głębokość 2 " + run, "", 15, BAND_A);
        cmd.updateParentTag(child.getId(), root.getId(), BAND_A);

        assertThatThrownBy(() -> cmd.updateParentTag(grandchild.getId(), child.getId(), BAND_A))
                .isInstanceOf(SubtagValidationException.class)
                .hasMessageContaining("Głębokość 1 " + run)
                .hasMessageContaining("pod-tagi nie grupują");
    }

    @Test
    void deletingARootWithAttachedSubtagsIsBlockedReadably() {
        Instrument root = cmd.createInstrument("Chroniony " + run, "", 16, BAND_A);
        String childName = "Chroniony 1 " + run;
        Instrument child = cmd.createInstrument(childName, "", 17, BAND_A);
        cmd.updateParentTag(child.getId(), root.getId(), BAND_A);

        assertThatThrownBy(() -> cmd.deleteInstrumentIfUnused(root.getId(), BAND_A))
                .isInstanceOf(InstrumentCommandService.InstrumentInUseException.class)
                .hasMessageContaining("Nie można usunąć tagu, który ma przypisane pod-tagi")
                .hasMessageContaining(childName);

        // the child survives untouched — the delete was refused before any row disappeared
        assertThat(instruments.findByIdAndBandId(child.getId(), BAND_A)).isPresent();
    }

    @Test
    void anUnlinkedRootDeletesNormally() {
        Instrument root = cmd.createInstrument("Wolny " + run, "", 18, BAND_A);
        Instrument child = cmd.createInstrument("Odepniany " + run, "", 19, BAND_A);
        cmd.updateParentTag(child.getId(), root.getId(), BAND_A);
        cmd.updateParentTag(child.getId(), null, BAND_A);

        assertThatCode(() -> cmd.deleteInstrumentIfUnused(root.getId(), BAND_A)).doesNotThrowAnyException();
        assertThat(instruments.findByIdAndBandId(root.getId(), BAND_A)).isNotPresent();
    }

    @Test
    void getParentTagIdReadsTheLinkInsideTheTransactionAndReportsRootsAsNull() {
        Instrument root = cmd.createInstrument("Przegląd " + run, "", 20, BAND_A);
        Instrument child = cmd.createInstrument("Przegląd 1 " + run, "", 21, BAND_A);

        // a root has no parent link — the read path must report exactly that
        assertThat(cmd.getParentTagId(root.getId(), BAND_A)).isNull();

        cmd.updateParentTag(child.getId(), root.getId(), BAND_A);
        assertThat(cmd.getParentTagId(child.getId(), BAND_A)).isEqualTo(root.getId());

        cmd.updateParentTag(child.getId(), null, BAND_A);
        assertThat(cmd.getParentTagId(child.getId(), BAND_A)).isNull();
    }
}
