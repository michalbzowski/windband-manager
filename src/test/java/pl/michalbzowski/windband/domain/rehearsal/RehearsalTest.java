package pl.michalbzowski.windband.domain.rehearsal;

import org.junit.jupiter.api.Test;
import pl.michalbzowski.windband.domain.band.Band;
import pl.michalbzowski.windband.domain.member.Member;

import java.time.LocalDate;
import java.time.LocalTime;

import static org.assertj.core.api.Assertions.*;

class RehearsalTest {

    private static final Band DEFAULT_BAND = Band.create("Test Band", "test-band");

    @Test
    void shouldScheduleRehearsalForToday() {
        Rehearsal rehearsal = Rehearsal.schedule(
                LocalDate.now(),
                LocalTime.of(18, 0),
                "Sala 1",
                DEFAULT_BAND
        );

        assertThat(rehearsal.getDate()).isEqualTo(LocalDate.now());
        assertThat(rehearsal.getStartTime()).isEqualTo(LocalTime.of(18, 0));
        assertThat(rehearsal.getLocation()).isEqualTo("Sala 1");
    }

    @Test
    void shouldScheduleRehearsalForYesterday() {
        LocalDate yesterday = LocalDate.now().minusDays(1);

        Rehearsal rehearsal = Rehearsal.schedule(
                yesterday,
                LocalTime.of(18, 0),
                "Sala 1",
                DEFAULT_BAND
        );

        assertThat(rehearsal.getDate()).isEqualTo(yesterday);
        assertThat(rehearsal.getStartTime()).isEqualTo(LocalTime.of(18, 0));
        assertThat(rehearsal.getLocation()).isEqualTo("Sala 1");
    }

    @Test
    void shouldScheduleRehearsalForPastDate() {
        LocalDate lastWeek = LocalDate.now().minusDays(7);

        Rehearsal rehearsal = Rehearsal.schedule(
                lastWeek,
                LocalTime.of(19, 30),
                "Sala prób",
                DEFAULT_BAND
        );

        assertThat(rehearsal.getDate()).isEqualTo(lastWeek);
        assertThat(rehearsal.getStartTime()).isEqualTo(LocalTime.of(19, 30));
        assertThat(rehearsal.getLocation()).isEqualTo("Sala prób");
    }

    @Test
    void shouldScheduleRehearsalForFutureDate() {
        LocalDate nextWeek = LocalDate.now().plusDays(7);

        Rehearsal rehearsal = Rehearsal.schedule(
                nextWeek,
                LocalTime.of(18, 0),
                "Sala 2",
                DEFAULT_BAND
        );

        assertThat(rehearsal.getDate()).isEqualTo(nextWeek);
    }

    @Test
    void shouldFailWhenDateIsNull() {
        assertThatNullPointerException()
                .isThrownBy(() -> Rehearsal.schedule(null, LocalTime.of(18, 0), "Sala", DEFAULT_BAND))
                .withMessageContaining("date required");
    }

    @Test
    void shouldFailWhenStartTimeIsNull() {
        assertThatNullPointerException()
                .isThrownBy(() -> Rehearsal.schedule(LocalDate.now(), null, "Sala", DEFAULT_BAND))
                .withMessageContaining("startTime required");
    }

    @Test
    void shouldFailWhenBandIsNull() {
        assertThatNullPointerException()
                .isThrownBy(() -> Rehearsal.schedule(LocalDate.now(), LocalTime.of(18, 0), "Sala", null))
                .withMessageContaining("band required");
    }
    @Test
    void shouldUpdateTitle() {
        Rehearsal rehearsal = Rehearsal.schedule(
                LocalDate.now(), LocalTime.of(18, 0), "Sala 1", DEFAULT_BAND);

        rehearsal.updateTitle("Próba z akompaniamentem");

        assertThat(rehearsal.getTitle()).isEqualTo("Próba z akompaniamentem");
    }

    @Test
    void shouldClearTitleWhenUpdatedWithNull() {
        Rehearsal rehearsal = Rehearsal.schedule(
                LocalDate.now(), LocalTime.of(18, 0), "Sala 1", DEFAULT_BAND);

        rehearsal.updateTitle("Próba z akompaniamentem");
        rehearsal.updateTitle(null);

        assertThat(rehearsal.getTitle()).isNull();
    }

    @Test
    void recordAttendance_twiceForSameMember_throwsIllegalState() {
        // PIT: guard anyMatch (powtórne odnotowanie tego samego członka musi być odrzucone)
        Member kasia = Member.create("Kasia", "Kowalska", LocalDate.now().minusYears(20), DEFAULT_BAND);
        Rehearsal rehearsal = Rehearsal.schedule(LocalDate.now(), LocalTime.of(18, 0), "Sala 1", DEFAULT_BAND);
        rehearsal.recordAttendance(kasia, AttendanceStatus.PRESENT);

        assertThatThrownBy(() -> rehearsal.recordAttendance(kasia, AttendanceStatus.EXCUSED))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("already recorded");
    }

    @Test
    void inviteMember_twiceForSameMember_throwsIllegalState() {
        // PIT: guard anyMatch w inviteMember
        Member kasia = Member.create("Kasia", "Kowalska", LocalDate.now().minusYears(20), DEFAULT_BAND);
        Rehearsal rehearsal = Rehearsal.schedule(LocalDate.now(), LocalTime.of(18, 0), "Sala 1", DEFAULT_BAND);
        rehearsal.inviteMember(kasia);

        assertThatThrownBy(() -> rehearsal.inviteMember(kasia))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("already invited");
    }

    @Test
    void updateAttendance_changesOnlyTheRowOfTheNamedMember() {
        // PIT: filtr w updateAttendance (lambda porównująca członka) — inna osoba nie może zostać nadpisana
        // (Member.equals oparty na id → różne, ustalone identyfikatory)
        Member kasia = memberWithId("Kasia", 1L);
        Member asia = memberWithId("Asia", 2L);
        Rehearsal rehearsal = Rehearsal.schedule(LocalDate.now(), LocalTime.of(18, 0), "Sala 1", DEFAULT_BAND);

        rehearsal.updateAttendance(kasia, AttendanceStatus.EXCUSED);
        rehearsal.updateAttendance(asia, AttendanceStatus.PRESENT);
        rehearsal.updateAttendance(asia, AttendanceStatus.UNEXCUSED);

        assertThat(rehearsal.getAttendances()).hasSize(2);
        assertThat(rehearsal.getAttendances().stream()
                        .filter(a -> a.getMember() == kasia).findFirst().map(Attendance::getStatus))
                .contains(AttendanceStatus.EXCUSED);
        assertThat(rehearsal.getAttendances().stream()
                        .filter(a -> a.getMember() == asia).findFirst().map(Attendance::getStatus))
                .contains(AttendanceStatus.UNEXCUSED);
    }

    private static Member memberWithId(String first, long id) {
        Member m = Member.create(first, "T", LocalDate.now().minusYears(20), DEFAULT_BAND);
        org.springframework.test.util.ReflectionTestUtils.setField(m, "id", id);
        return m;
    }
}
