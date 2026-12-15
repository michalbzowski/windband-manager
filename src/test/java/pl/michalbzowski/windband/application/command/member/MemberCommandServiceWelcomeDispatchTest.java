package pl.michalbzowski.windband.application.command.member;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pl.michalbzowski.windband.application.security.CurrentUser;
import pl.michalbzowski.windband.application.service.MemberWelcomeService;
import pl.michalbzowski.windband.domain.band.Band;
import pl.michalbzowski.windband.domain.band.BandRepository;
import pl.michalbzowski.windband.domain.member.InstrumentRepository;
import pl.michalbzowski.windband.domain.member.Member;
import pl.michalbzowski.windband.domain.member.MemberRepository;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Regression test for issue #354: the welcome email worker runs {@code @Async}
 * and inserts {@code member_consents} rows whose foreign key references the
 * new member row. When it was dispatched from inside the caller's live
 * transaction (class-level {@code @Transactional}), its INSERT raced with the
 * still-uncommitted member insert and failed with
 * {@code fk_member_consent_member ... Key (member_id)=(69) is not present in table "members"}
 * in production. The dispatch must therefore happen only AFTER commit: never
 * before, and not at all on rollback.
 */
@ExtendWith(MockitoExtension.class)
class MemberCommandServiceWelcomeDispatchTest {

    @Mock MemberRepository memberRepository;
    @Mock InstrumentRepository instrumentRepository;
    @Mock BandRepository bandRepository;
    @Mock MemberWelcomeService memberWelcomeService;
    @Mock ApplicationEventPublisher eventPublisher;
    @Mock CurrentUser currentUser;

    @InjectMocks MemberCommandService commandService;

    @AfterEach
    void clearTransactionState() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    private Band activeBand() {
        return Band.create("Orkiestra Test", "orkiestra-test");
    }

    private CreateMemberCommand command() {
        CreateMemberCommand cmd = new CreateMemberCommand();
        cmd.setFirstName("Ala");
        cmd.setLastName("Kowalska");
        cmd.setDateOfBirth(LocalDate.of(1990, 5, 1));
        cmd.setEmail("ala.kowalska@example.com");
        cmd.setJoinedDate(LocalDate.now());
        cmd.setEmailConsentGiven(true);
        return cmd;
    }

    private void simulateCommit() {
        List<TransactionSynchronization> syncs = TransactionSynchronizationManager.getSynchronizations();
        assertThat(syncs).hasSize(1);
        // Real commit executes afterCommit() exactly once per synchronization.
        for (TransactionSynchronization s : syncs) {
            s.afterCommit();
        }
    }

    @Test
    void createMember_welcomeIsDeferredUntilTheTransactionalCommit() {
        Band band = activeBand();
        when(bandRepository.findById(1L)).thenReturn(java.util.Optional.of(band));
        when(memberRepository.save(any(Member.class))).thenAnswer(inv -> inv.getArgument(0, Member.class));

        // Caller is inside its (uncommitted) transaction.
        TransactionSynchronizationManager.initSynchronization();

        Member returned = commandService.createMember(command(), 1L, currentUser);
        assertThat(returned).isNotNull();

        // Before commit the async worker must NOT have started: this was the
        // production FK race (member row not yet durable when member_consents
        // insert ran on the pool thread).
        verify(memberWelcomeService, never()).sendWelcomeIfNeeded(any(Member.class), any(), any(CurrentUser.class));

        simulateCommit();

        ArgumentCaptor<Member> memberCaptor = ArgumentCaptor.forClass(Member.class);
        verify(memberWelcomeService)
                .sendWelcomeIfNeeded(memberCaptor.capture(), eq("Orkiestra Test"), any(CurrentUser.class));
        // The worker receives exactly the member instance created by the service.
        assertThat(memberCaptor.getValue()).isSameAs(returned);
    }

    @Test
    void createMember_rollbackRunsNoWelcomeEmail() {
        Band band = activeBand();
        when(bandRepository.findById(1L)).thenReturn(java.util.Optional.of(band));
        when(memberRepository.save(any(Member.class))).thenAnswer(inv -> inv.getArgument(0, Member.class));

        TransactionSynchronizationManager.initSynchronization();

        commandService.createMember(command(), 1L, currentUser);

        // Simulate rollback: Spring clears the synchronization WITHOUT calling
        // afterCommit().
        assertThat(TransactionSynchronizationManager.getSynchronizations()).hasSize(1);
        TransactionSynchronizationManager.clearSynchronization();

        verify(memberWelcomeService, never()).sendWelcomeIfNeeded(any(Member.class), any(), any(CurrentUser.class));
    }

    @Test
    void createMember_withoutActiveTransaction_dispatchesImmediately() {
        Band band = activeBand();
        when(bandRepository.findById(1L)).thenReturn(java.util.Optional.of(band));
        when(memberRepository.save(any(Member.class))).thenAnswer(inv -> inv.getArgument(0, Member.class));

        // No synchronization active (e.g. caller runs without a transaction).
        assertThat(TransactionSynchronizationManager.isSynchronizationActive()).isFalse();

        commandService.createMember(command(), 1L, currentUser);

        verify(memberWelcomeService)
                .sendWelcomeIfNeeded(any(Member.class), eq("Orkiestra Test"), any(CurrentUser.class));
    }
}
