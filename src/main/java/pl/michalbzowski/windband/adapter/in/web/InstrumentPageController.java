package pl.michalbzowski.windband.adapter.in.web;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import pl.michalbzowski.windband.application.command.member.InstrumentCommandService;
import pl.michalbzowski.windband.application.query.instrument.InstrumentQueryService;
import pl.michalbzowski.windband.domain.member.Instrument;

import java.util.List;

@Controller
@RequestMapping("/instruments")
@RequiredArgsConstructor
public class InstrumentPageController {

    private final InstrumentCommandService instrumentCommandService;
    private final InstrumentQueryService instrumentQueryService;

    @GetMapping
    public String listPage(@ModelAttribute("activeTeamId") Long activeTeamId, Model model) {
        List<Instrument> instruments = instrumentQueryService.findAll(activeTeamId);
        model.addAttribute("instruments", instruments);
        return "instruments/list";
    }

    @GetMapping("/list")
    public String listFragment(@ModelAttribute("activeTeamId") Long activeTeamId, Model model) {
        List<Instrument> instruments = instrumentQueryService.findAll(activeTeamId);
        model.addAttribute("instruments", instruments);
        return "instruments/list :: #instruments-content";
    }

    @GetMapping("/new")
    public String newInstrumentForm(@ModelAttribute("activeTeamId") Long activeTeamId, Model model) {
        model.addAttribute("instrument", new InstrumentForm(null, "", "", 0, null));
        addParentTagOptions(model, activeTeamId);
        return "instruments/form";
    }

    @GetMapping("/{id}/edit")
    public String editInstrumentForm(@PathVariable Long id, @ModelAttribute("activeTeamId") Long activeTeamId, Model model) {
        Instrument instrument = instrumentCommandService.getInstrumentById(id, activeTeamId);
        Long parentTagId = instrumentCommandService.getParentTagId(id, activeTeamId);
        model.addAttribute("instrument", new InstrumentForm(instrument.getId(), instrument.getName(),
                instrument.getDescription(), instrument.getSortPriority(), parentTagId));
        addParentTagOptions(model, activeTeamId);
        return "instruments/form";
    }

    private void addParentTagOptions(Model model, Long activeTeamId) {
        List<Option> roots = instrumentCommandService.getRootInstruments(activeTeamId).stream()
                .map(i -> new Option(i.getId(), i.getName()))
                .toList();
        model.addAttribute("parentOptions", roots);
    }

    public record InstrumentForm(Long id, String name, String description, Integer sortPriority, Long parentTagId) {}

    /** A root tag offered as a sub-tag parent in the instrument form. */
    public record Option(Long id, String name) {}
}
