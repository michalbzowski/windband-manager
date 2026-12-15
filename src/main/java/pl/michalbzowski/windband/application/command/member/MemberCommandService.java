package pl.michalbzowski.windband.application.command.member;

import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pl.michalbzowski.windband.application.security.CurrentUser;
import pl.michalbzowski.windband.application.service.MemberWelcomeService;
import pl.michalbzowski.windband.domain.band.Band;
import pl.michalbzowski.windband.domain.band.BandRepository;
import pl.michalbzowski.windband.domain.member.*;
import pl.michalbzowski.windband.domain.member.MemberActivatedEvent;
import pl.michalbzowski.windband.domain.member.MemberDeactivatedEvent;

import java.time.LocalDate;

@Service
@RequiredArgsConstructor
@Transactional
public class MemberCommandService {

    private final MemberRepository memberRepository;
    private final InstrumentRepository instrumentRepository;
    private final BandRepository bandRepository;
    private final MemberWelcomeService memberWelcomeService;
    private final ApplicationEventPublisher eventPublisher;

    public Member createMember(CreateMemberCommand cmd, Long teamId, CurrentUser currentUser) {
        Band band = bandRepository.findById(teamId)
                .orElseThrow(() -> new IllegalStateException("Band not found: " + teamId));
        Member member = Member.create(
                cmd.getFirstName(),
                cmd.getLastName(),
                cmd.getDateOfBirth(),
                band
        );
        if (cmd.getJoinedDate() != null) {
            member.setJoinedDate(cmd.getJoinedDate());
        }
        if (cmd.getEmail() != null || cmd.getPhone() != null) {
            member.updateContact(cmd.getEmail(), cmd.getPhone(), cmd.isEmailConsentGiven());
        }
        member = memberRepository.save(member);

        if (cmd.getInstrumentId() != null) {
            Instrument instrument = instrumentRepository.findByIdAndBandId(cmd.getInstrumentId(), band.getId())
                    .orElseGet(() -> instrumentRepository.findById(cmd.getInstrumentId())
                            .filter(i -> i.getBand() == null)
                            .orElseThrow(() -> new IllegalArgumentException("Instrument not found: " + cmd.getInstrumentId())));
            member.addInstrument(instrument, true);
            member = memberRepository.save(member);
        }

        // Send welcome email AFTER this transaction commits: the async worker inserts
        // member_consents rows whose FK references the new member row, so dispatching
        // inside the live transaction races with the commit (issue #354).
        Member created = member;
        dispatchAfterCommit(() -> memberWelcomeService.sendWelcomeIfNeeded(created, band.getName(), currentUser));

        return member;
    }

    public Member updateMember(UpdateMemberCommand cmd, CurrentUser currentUser) {
        Member member = memberRepository.findById(cmd.getMemberId())
                .orElseThrow(() -> new MemberNotFoundException(cmd.getMemberId()));
        Member memberBeforeUpdate = Member.create(member.getFirstName(), member.getLastName(), member.getDateOfBirth(), member.getBand());
        memberBeforeUpdate.update(member.getFirstName(), member.getLastName(), member.getDateOfBirth(), member.isActive());
        member.update(cmd.getFirstName(), cmd.getLastName(), cmd.getDateOfBirth(), cmd.isActive());
        member.updateContact(cmd.getEmail(), cmd.getPhone(), cmd.isEmailConsentGiven());
        if (cmd.getJoinedDate() != null) {
            member.setJoinedDate(cmd.getJoinedDate());
        }
        if (cmd.getResignedDate() != null) {
            member.setResignedDate(cmd.getResignedDate());
        } else if (!cmd.isActive()) {
            member.setResignedDate(LocalDate.now());
        } else {
            member.setResignedDate(null);
        }
        if (cmd.getInstrumentId() != null) {
            Instrument instrument = instrumentRepository.findByIdAndBandId(cmd.getInstrumentId(), member.getBand().getId())
                    .orElseGet(() -> instrumentRepository.findById(cmd.getInstrumentId())
                            .filter(i -> i.getBand() == null)
                            .orElseThrow(() -> new IllegalArgumentException("Instrument not found: " + cmd.getInstrumentId())));
            member.changeInstrument(instrument);
        }
        member = memberRepository.saveAndFlush(member);

        // Publish activation/deactivation domain events when the active flag flips,
        // so downstream listeners (dynamic group sync, future notifications) can react.
        boolean wasActive = memberBeforeUpdate.isActive();
        boolean isActive = member.isActive();
        if (wasActive && !isActive) {
            eventPublisher.publishEvent(new MemberDeactivatedEvent(member.getId(), member.getBand().getId()));
        } else if (!wasActive && isActive) {
            eventPublisher.publishEvent(new MemberActivatedEvent(member.getId(), member.getBand().getId()));
        }

        // Resolve team name BEFORE leaving the transaction (member.getBand() is lazy and
        // the welcome email runs in an async thread with no Hibernate session).
        String teamName = member.getBand() != null ? member.getBand().getName() : null;

        // Send welcome email if needed (only on update if email changed or first time),
        // after commit (same FK-race rationale as createMember, issue #354).
        Member saved = member;
        dispatchAfterCommit(() -> memberWelcomeService.sendWelcomeIfNeeded(saved, teamName, currentUser));

        return member;
    }

    public void assignInstrument(AssignInstrumentCommand cmd) {
        Member member = memberRepository.findById(cmd.getMemberId())
                .orElseThrow(() -> new MemberNotFoundException(cmd.getMemberId()));

        Instrument instrument = instrumentRepository.findByNameAndBandId(cmd.getInstrumentName(), member.getBand().getId())
                .orElseGet(() -> instrumentRepository.findByName(cmd.getInstrumentName())
                        .filter(i -> i.getBand() == null)
                        .orElseGet(() -> instrumentRepository.save(Instrument.create(cmd.getInstrumentName(), member.getBand()))));

        if (instrument.getBand() == null) {
            instrument.assignBand(member.getBand());
            instrument = instrumentRepository.save(instrument);
        }

        member.addInstrument(instrument, cmd.isPrimary());
        memberRepository.save(member);
    }

    public void changeInstrument(ChangeInstrumentCommand cmd) {
        Member member = memberRepository.findById(cmd.getMemberId())
                .orElseThrow(() -> new MemberNotFoundException(cmd.getMemberId()));

        Instrument instrument = instrumentRepository.findByIdAndBandId(cmd.getInstrumentId(), member.getBand().getId())
                .orElseGet(() -> instrumentRepository.findById(cmd.getInstrumentId())
                        .filter(i -> i.getBand() == null)
                        .orElseThrow(() -> new IllegalArgumentException("Instrument not found: " + cmd.getInstrumentId())));

        if (instrument.getBand() == null) {
            instrument.assignBand(member.getBand());
            instrument = instrumentRepository.save(instrument);
        }

        member.changeInstrument(instrument);
        memberRepository.save(member);
    }

    public void deactivateMember(Long memberId) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new MemberNotFoundException(memberId));
        member.deactivate();
        memberRepository.save(member);
        eventPublisher.publishEvent(new MemberDeactivatedEvent(member.getId(), member.getBand().getId()));
    }

    public void activateMember(Long memberId) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new MemberNotFoundException(memberId));
        member.activate();
        memberRepository.save(member);
        eventPublisher.publishEvent(new MemberActivatedEvent(member.getId(), member.getBand().getId()));
    }

    /**
     * Resends the welcome/consent email to a member.
     * This is useful when a member hasn't clicked the consent link yet.
     */
    public void resendWelcomeEmail(Long memberId, CurrentUser currentUser) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new MemberNotFoundException(memberId));

        String teamName = member.getBand() != null ? member.getBand().getName() : null;
        dispatchAfterCommit(() -> memberWelcomeService.sendWelcomeIfNeeded(member, teamName, currentUser));
    }

    /**
     * Runs {@code work} after the surrounding transaction commits, so that any
     * rows created by this method (which other tables foreign-key against) are
     * durable before the asynchronous welcome worker runs. If there is no active
     * transaction on the current thread, the work runs immediately.
     */
    private void dispatchAfterCommit(Runnable work) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    work.run();
                }
            });
        } else {
            work.run();
        }
    }
}
