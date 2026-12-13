package pl.michalbzowski.windband.adapter.in.web;

import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.bind.annotation.*;
import pl.michalbzowski.windband.adapter.in.security.WindbandOidcUser;
import pl.michalbzowski.windband.application.command.member.InstrumentCommandService;
import pl.michalbzowski.windband.application.dto.InstrumentDto;
import pl.michalbzowski.windband.application.query.team.TeamQueryService;
import pl.michalbzowski.windband.domain.member.Instrument;

import java.util.List;

@RestController
@RequestMapping("/api/instruments")
@RequiredArgsConstructor
public class InstrumentController {

    private final InstrumentCommandService instrumentCommandService;
    private final TeamQueryService teamQueryService;

    @GetMapping
    public List<InstrumentDto> getAllInstruments(@AuthenticationPrincipal OidcUser oidcUser, HttpSession session) {
        Long activeTeamId = resolveActiveTeamId(oidcUser, session);
        return instrumentCommandService.getAllInstruments(activeTeamId).stream()
                .map(InstrumentDto::from)
                .toList();
    }

    @PostMapping
    public ResponseEntity<InstrumentDto> createInstrument(@RequestBody InstrumentRequest request,
                                                          @AuthenticationPrincipal OidcUser oidcUser,
                                                          HttpSession session) {
        Long activeTeamId = resolveActiveTeamId(oidcUser, session);
        Instrument instrument = instrumentCommandService.createInstrument(request.name(), request.description(), request.sortPriority(), activeTeamId);
        applyParentTagChange(instrument.getId(), request.parentTagId(), activeTeamId, false);
        return ResponseEntity.status(HttpStatus.CREATED).body(InstrumentDto.from(instrument));
    }

    @PutMapping("/{id}")
    public InstrumentDto updateInstrument(@PathVariable Long id, @RequestBody InstrumentRequest request,
                                          @AuthenticationPrincipal OidcUser oidcUser,
                                          HttpSession session) {
        Long activeTeamId = resolveActiveTeamId(oidcUser, session);
        Instrument instrument = instrumentCommandService.updateInstrument(id, request.name(), request.description(), request.sortPriority(), activeTeamId);
        applyParentTagChange(id, request.parentTagId(), activeTeamId, true);
        return InstrumentDto.from(instrument);
    }

    /**
     * 2026-12-ksiazeczki (T4): explicit parent-link semantics on the wire.
     * {@code null} = no change (keeps existing REST clients working);
     * {@code 0} = clear the link; positive id = group under that root (service enforces the rules).
     */
    private void applyParentTagChange(Long instrumentId, Long parentTagId, Long activeTeamId, boolean allowClear) {
        if (parentTagId == null) {
            return;
        }
        if (parentTagId == 0L) {
            if (allowClear) {
                // null parent = ungroup (existing service contract, see InstrumentSubtagTest)
                instrumentCommandService.updateParentTag(instrumentId, null, activeTeamId);
            }
            return;
        }
        instrumentCommandService.updateParentTag(instrumentId, parentTagId, activeTeamId);
    }

    @PutMapping("/{id}/priority")
    public InstrumentDto updateSortPriority(@PathVariable Long id, @RequestBody PriorityRequest request,
                                            @AuthenticationPrincipal OidcUser oidcUser,
                                            HttpSession session) {
        Long activeTeamId = resolveActiveTeamId(oidcUser, session);
        Instrument instrument = instrumentCommandService.updateSortPriority(id, request.priority(), activeTeamId);
        return InstrumentDto.from(instrument);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteInstrument(@PathVariable Long id,
                                                 @AuthenticationPrincipal OidcUser oidcUser,
                                                 HttpSession session) {
        Long activeTeamId = resolveActiveTeamId(oidcUser, session);
        instrumentCommandService.deleteInstrument(id, activeTeamId);
        return ResponseEntity.noContent().build();
    }

    private Long resolveActiveTeamId(OidcUser oidcUser, HttpSession session) {
        if (oidcUser instanceof WindbandOidcUser wu) {
            Long sessionTeamId = (Long) session.getAttribute("activeTeamId");
            if (sessionTeamId != null && teamQueryService.getUserTeam(wu.getUserId(), sessionTeamId).isPresent()) {
                return sessionTeamId;
            }
            return wu.getActiveTeamId();
        }
        return null;
    }

    public record InstrumentRequest(String name, String description, Integer sortPriority, Long parentTagId) {}
    public record PriorityRequest(Integer priority) {}
}
