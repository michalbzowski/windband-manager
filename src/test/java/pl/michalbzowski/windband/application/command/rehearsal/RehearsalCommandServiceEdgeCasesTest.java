package pl.michalbzowski.windband.application.command.rehearsal;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import pl.michalbzowski.windband.domain.band.Band;
import pl.michalbzowski.windband.domain.band.BandRepository;
import pl.michalbzowski.windband.domain.band.MemberAttributeDef;
import pl.michalbzowski.windband.domain.band.MemberAttributeValue;
import pl.michalbzowski.windband.domain.band.MemberAttributeValueRepository;
import pl.michalbzowski.windband.domain.member.Group;
import pl.michalbzowski.windband.domain.member.GroupRepository;
import pl.michalbzowski.windband.domain.member.Member;
import pl.michalbzowski.windband.domain.member.MemberRepository;
import pl.michalbzowski.windband.domain.rehearsal.Rehearsal;
import pl.michalbzowski.windband.domain.rehearsal.RehearsalRepository;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Edge cases of {@link RehearsalCommandService} not covered by the happy-path
 * CTADE regressions: missing aggregates, dynamic-group resolution and the
 * already-invited guard in inviteGroup. (PIT: previously NO_COVERAGE survivors.)
 */
@ExtendWith(MockitoExtension.class)
class RehearsalCommandServiceEdgeCasesTest {

    @Mock RehearsalRepository rehearsalRepository;
    @Mock MemberRepository memberRepository;
    @Mock GroupRepository groupRepository;
    @Mock BandRepository bandRepository;
    @Mock MemberAttributeValueRepository memberAttributeValueRepository;

    @InjectMocks RehearsalCommandService commandService;

    private static Band band() {
        return Band.create("Test Band", "test-band");
    }

    private static Rehearsal rehearsal(long id, Band b) {
        Rehearsal r = Rehearsal.schedule(LocalDate.now(), LocalTime.of(18, 0), "Sala 1", b);
        org.springframework.test.util.ReflectionTestUtils.setField(r, "id", id);
        return r;
    }

    private static Member member(String first, long id) {
        Member m = Member.create(first, "T", LocalDate.now().minusYears(20), band());
        org.springframework.test.util.ReflectionTestUtils.setField(m, "id", id);
        return m;
    }

    @Test
    void scheduleRehearsal_bandMissing_throwsIllegalState() {
        when(bandRepository.findById(999L)).thenReturn(Optional.empty());
        ScheduleRehearsalCommand cmd = new ScheduleRehearsalCommand();
        cmd.setDate(LocalDate.now());
        cmd.setStartTime(LocalTime.of(18, 0));

        assertThatThrownBy(() -> commandService.scheduleRehearsal(cmd, 999L))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Band not found");
    }

    @Test
    void inviteMember_rehearsalMissing_throwsNotFound() {
        when(rehearsalRepository.findById(404L)).thenReturn(Optional.empty());
        InviteMemberCommand cmd = new InviteMemberCommand();
        cmd.setRehearsalId(404L);
        cmd.setMemberId(1L);

        assertThatThrownBy(() -> commandService.inviteMember(cmd))
                .isInstanceOf(RehearsalNotFoundException.class);
    }

    @Test
    void inviteMember_memberMissing_throwsMemberNotFound() {
        Rehearsal r = rehearsal(5L, band());
        when(rehearsalRepository.findById(5L)).thenReturn(Optional.of(r));
        when(memberRepository.findById(77L)).thenReturn(Optional.empty());

        InviteMemberCommand cmd = new InviteMemberCommand();
        cmd.setRehearsalId(5L);
        cmd.setMemberId(77L);

        assertThatThrownBy(() -> commandService.inviteMember(cmd))
                .isInstanceOf(pl.michalbzowski.windband.application.command.member.MemberNotFoundException.class);
    }

    @Test
    void inviteGroup_rehearsalMissing_throwsNotFound() {
        when(rehearsalRepository.findById(404L)).thenReturn(Optional.empty());
        InviteGroupCommand cmd = new InviteGroupCommand();
        cmd.setRehearsalId(404L);
        cmd.setGroupId(10L);

        assertThatThrownBy(() -> commandService.inviteGroup(cmd))
                .isInstanceOf(RehearsalNotFoundException.class);
    }

    @Test
    void inviteGroup_groupMissing_throwsIllegalArgument() {
        Rehearsal r = rehearsal(5L, band());
        when(rehearsalRepository.findById(5L)).thenReturn(Optional.of(r));
        when(groupRepository.findById(99L)).thenReturn(Optional.empty());

        InviteGroupCommand cmd = new InviteGroupCommand();
        cmd.setRehearsalId(5L);
        cmd.setGroupId(99L);

        assertThatThrownBy(() -> commandService.inviteGroup(cmd))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Group not found");
    }

    @Test
    void inviteGroup_dynamicGroup_invitesOnlyMatchingActiveBandMembers() {
        Band b = band();
        MemberAttributeDef attr = MemberAttributeDef.create(b, "Grający", "BOOLEAN", false, 1, null);
        Group dyn = Group.createDynamic("Grający", b, attr);
        Member alfa = member("Alfa", 1L);
        Member beta = member("Beta", 2L);
        Rehearsal r = rehearsal(5L, b);

        when(rehearsalRepository.findById(5L)).thenReturn(Optional.of(r));
        when(groupRepository.findById(10L)).thenReturn(Optional.of(dyn));
        when(memberRepository.findAllActiveByBandId(any())).thenReturn(List.of(alfa, beta));
        MemberAttributeValue matching = MemberAttributeValue.create(alfa, attr, "true");
        when(memberAttributeValueRepository.findByMemberAndAttributeDef(alfa, attr))
                .thenReturn(Optional.of(matching));
        when(memberAttributeValueRepository.findByMemberAndAttributeDef(beta, attr))
                .thenReturn(Optional.empty());

        InviteGroupCommand cmd = new InviteGroupCommand();
        cmd.setRehearsalId(5L);
        cmd.setGroupId(10L);
        commandService.inviteGroup(cmd);

        // tylko pasujący członek dostał wiersz; użyto zapytania o aktywnych członków bandu
        assertThat(r.getAttendances()).hasSize(1);
        assertThat(r.getAttendances().get(0).getMember()).isSameAs(alfa);
        verify(memberRepository).findAllActiveByBandId(any());
        verify(rehearsalRepository).save(r);
    }

    @Test
    void inviteGroup_static_skipsAlreadyInvitedMembers_withoutDuplicating() {
        Band b = band();
        Member alfa = member("Alfa", 1L);
        Member beta = member("Beta", 2L);
        Rehearsal r = rehearsal(5L, b);
        r.inviteMember(alfa); // już zaproszony — musi zostać pominięty bez wyjątku

        Group g = new Group("Sekcja trąb", "Trąbki w sekcji", b);
        g.addMember(alfa);
        g.addMember(beta);

        when(rehearsalRepository.findById(5L)).thenReturn(Optional.of(r));
        when(groupRepository.findById(12L)).thenReturn(Optional.of(g));

        InviteGroupCommand cmd = new InviteGroupCommand();
        cmd.setRehearsalId(5L);
        cmd.setGroupId(12L);
        commandService.inviteGroup(cmd); // bez wyjątku mimo duplikatu

        assertThat(r.getAttendances()).hasSize(2);
        assertThat(r.getAttendances().stream().anyMatch(a -> a.getMember() == beta)).isTrue();
    }

    @Test
    void createAdHocRehearsal_bandMissing_throwsIllegalState() {
        when(bandRepository.findById(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> commandService.createAdHocRehearsal(999L))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Band not found");
    }

    @Test
    void createAdHocRehearsal_createsForTodayAndPersists() {
        Band b = band();
        when(bandRepository.findById(1L)).thenReturn(Optional.of(b));
        when(rehearsalRepository.save(any(Rehearsal.class))).thenAnswer(i -> i.getArgument(0));

        Rehearsal created = commandService.createAdHocRehearsal(1L);

        assertThat(created).isNotNull();
        assertThat(created.getDate()).isEqualTo(LocalDate.now());
        verify(rehearsalRepository).save(any(Rehearsal.class));
    }

    @Test
    void recordAttendance_rehearsalMissing_throwsNotFound() {
        when(rehearsalRepository.findById(404L)).thenReturn(Optional.empty());
        RecordAttendanceCommand cmd = new RecordAttendanceCommand();
        cmd.setRehearsalId(404L);
        cmd.setMemberId(1L);
        cmd.setStatus("PRESENT");

        assertThatThrownBy(() -> commandService.recordAttendance(cmd))
                .isInstanceOf(RehearsalNotFoundException.class);
    }

    @Test
    void recordAttendance_memberMissing_throwsMemberNotFound() {
        Rehearsal r = rehearsal(5L, band());
        when(rehearsalRepository.findById(5L)).thenReturn(Optional.of(r));
        when(memberRepository.findById(77L)).thenReturn(Optional.empty());

        RecordAttendanceCommand cmd = new RecordAttendanceCommand();
        cmd.setRehearsalId(5L);
        cmd.setMemberId(77L);
        cmd.setStatus("EXCUSED");

        assertThatThrownBy(() -> commandService.recordAttendance(cmd))
                .isInstanceOf(pl.michalbzowski.windband.application.command.member.MemberNotFoundException.class);
    }
}
