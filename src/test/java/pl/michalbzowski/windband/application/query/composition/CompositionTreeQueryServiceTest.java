package pl.michalbzowski.windband.application.query.composition;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import pl.michalbzowski.windband.application.dto.composition.CompositionInstrumentDto;
import pl.michalbzowski.windband.domain.band.Band;
import pl.michalbzowski.windband.domain.member.Instrument;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Drzewo tag → głosy — the read model: K1 (tags in the band's defined order), K3 (single-voice
 * flag for Perkusja-style tags) and the merge suggestion (key-variant names under one tag).
 */
class CompositionTreeQueryServiceTest {

    private final CompositionTreeQueryService service = new CompositionTreeQueryService();

    private static Instrument instrument(long id, String name, int priority) {
        Instrument i = Instrument.create(name, Band.create("B" + id, "b" + id));
        i.updateSortPriority(priority);
        try {
            var f = Instrument.class.getDeclaredField("id");
            f.setAccessible(true);
            f.set(i, id);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        return i;
    }

    private static CompositionInstrumentDto part(long id, long tagId, String role, int from, int to) {
        return new CompositionInstrumentDto(id, 1L, role, "Tag", from, to, null,
                null, null, null, 1.0, null, null, tagId);
    }

    @Test
    @DisplayName("K1: tags render in the band's sort_priority order, not by first-seen voice")
    void tagsInDefinedOrder() {
        // Catalog order: Puzon (priority 1), Flet (priority 2) — even though Flet's voice comes first.
        List<Instrument> catalog = List.of(instrument(2L, "Flet", 2), instrument(1L, "Puzon", 1));
        List<CompositionInstrumentDto> parts = List.of(
                part(10, 2L, "Flet 1", 9, 9),
                part(11, 1L, "Puzon 1", 15, 16));

        var tree = service.build(parts, catalog);
        assertThat(tree.tags()).extracting(CompositionTreeQueryService.TagNode::name)
                .containsExactly("Puzon", "Flet");
    }

    @Test
    @DisplayName("K3: a single-voice tag (Perkusja) is flagged singleVoice — share action lives on the header")
    void singleVoiceTagFlagged() {
        List<Instrument> catalog = List.of(instrument(1L, "Perkusja", 1));
        var tree = service.build(List.of(part(10, 1L, "Perkusja", 14, 14)), catalog);

        assertThat(tree.tags()).hasSize(1);
        CompositionTreeQueryService.TagNode tag = tree.tags().get(0);
        assertThat(tag.singleVoice()).isTrue();
        assertThat(tag.voices()).hasSize(1);
    }

    @Test
    @DisplayName("merge suggestion: two key-variant names under one tag → badge on both voices")
    void mergeSuggestedForKeyVariants() {
        List<Instrument> catalog = List.of(instrument(1L, "Puzon", 1));
        var tree = service.build(List.of(
                part(10, 1L, "Puzon 1 (Kl. Wiol)", 15, 15),
                part(11, 1L, "Puzon 1", 16, 16),
                part(12, 1L, "Puzon 2", 17, 18)), catalog);

        CompositionTreeQueryService.TagNode tag = tree.tags().get(0);
        assertThat(tag.mergeSuggested()).isTrue();
        assertThat(tag.voices()).extracting(CompositionTreeQueryService.VoiceNode::mergeCandidate)
                .containsExactly(true, true, false);
    }

    @Test
    @DisplayName("voices inside a tag are ordered by page number")
    void voicesInPageOrder() {
        List<Instrument> catalog = List.of(instrument(1L, "Puzon", 1));
        var tree = service.build(List.of(
                part(10, 1L, "Puzon 2", 17, 18),
                part(11, 1L, "Puzon 1", 15, 16)), catalog);

        assertThat(tree.tags().get(0).voices()).extracting(CompositionTreeQueryService.VoiceNode::role)
                .containsExactly("Puzon 1", "Puzon 2");
    }

    @Test
    @DisplayName("a voice without a known tag lands in unassigned, never inside a tag")
    void unknownInstrumentUnassigned() {
        List<Instrument> catalog = List.of(instrument(1L, "Puzon", 1));
        var tree = service.build(List.of(
                part(10, 999L, "Mystery", 3, 4),
                part(11, 1L, "Puzon 1", 15, 16)), catalog);

        assertThat(tree.tags()).hasSize(1);
        assertThat(tree.unassigned()).extracting(CompositionTreeQueryService.VoiceNode::role).containsExactly("Mystery");
    }
}
