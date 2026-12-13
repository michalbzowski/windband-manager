package pl.michalbzowski.windband.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import pl.michalbzowski.windband.domain.band.Band;
import pl.michalbzowski.windband.domain.band.BandRepository;
import pl.michalbzowski.windband.domain.booklet.Booklet;
import pl.michalbzowski.windband.domain.booklet.BookletRepository;
import pl.michalbzowski.windband.domain.composition.Composition;
import pl.michalbzowski.windband.domain.composition.CompositionInstrument;
import pl.michalbzowski.windband.domain.composition.CompositionInstrumentRepository;
import pl.michalbzowski.windband.domain.composition.CompositionRepository;
import pl.michalbzowski.windband.domain.composition.PartSource;
import pl.michalbzowski.windband.domain.member.Instrument;
import pl.michalbzowski.windband.domain.member.InstrumentRepository;

/**
 * Renders booklets/list.html through the REAL Spring Thymeleaf configuration (spring6 dialect,
 * sec: fragments, real admin session) with a NON-EMPTY booklet — the exact shape that failed in
 * the UI test ("stat.count cannot be found on null" while re-rendering after a form POST).
 */
@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class BookletsListTemplateRenderTest {

    @Autowired private MockMvc mvc;
    @Autowired private BandRepository bandRepository;
    @Autowired private CompositionRepository compositionRepository;
    @Autowired private CompositionInstrumentRepository partRepository;
    @Autowired private InstrumentRepository instrumentRepository;
    @Autowired private BookletRepository bookletRepository;

    private static final long BAND_A = 1L;

    private org.springframework.mock.web.MockHttpSession loginAsAdmin() throws Exception {
        MvcResult login = mvc.perform(post("/api/auth/login")
                        .param("username", "admin")
                        .param("password", "admin")
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andReturn();
        return (org.springframework.mock.web.MockHttpSession) login.getRequest().getSession();
    }

    @Test
    void bookletWithWorksAndVoiceRoleRendersWithoutSpelErrors() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Band band = bandRepository.findById(BAND_A).orElseThrow();

        Composition comp = compositionRepository.save(Composition.create(
                "Marsz renderowy " + suffix, "opis", "Test-arr.", null, band));
        Instrument ins = instrumentRepository.save(Instrument.create("Saksofon I " + suffix, band));
        partRepository.save(CompositionInstrument.forComposition(comp, ins, "solo", 5, 8, null, PartSource.MANUAL, 1.0));

        Booklet booklet = Booklet.create("Książeczka render " + suffix, 210, 297, band);
        booklet.addComposition(comp);
        booklet.addInstrument(ins); // voice role → matrix row with at least one cell per work
        bookletRepository.save(booklet);

        org.springframework.mock.web.MockHttpSession session = loginAsAdmin();

        MvcResult result = mvc.perform(get("/bands/1/booklets").session(session))
                .andExpect(status().isOk())
                .andReturn();
        String html = result.getResponse().getContentAsString();

        assertThat(html).contains("Książeczka render " + suffix);
        assertThat(html).contains("Marsz renderowy " + suffix);
        // print-order counter cell (Thymeleaf loop status: iterStat.count)
        assertThat(html).contains(">1</td>");
        // matrix table renders only when BOTH works and voice roles exist — proves the v/c loops executed
        assertThat(html).contains("id=\"matrix-" + booklet.getId() + "\"");
    }
}
