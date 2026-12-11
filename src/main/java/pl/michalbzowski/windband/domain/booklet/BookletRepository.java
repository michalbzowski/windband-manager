package pl.michalbzowski.windband.domain.booklet;

import java.util.List;
import java.util.Optional;

/**
 * 2026-12-ksiazeczki — domain port for the {@link Booklet} aggregate (V54). Every read path is
 * band-scoped so a cross-band id yields "not found" semantics instead of leaking existence.
 */
public interface BookletRepository {

    Booklet save(Booklet booklet);

    void delete(Booklet booklet);

    Optional<Booklet> findById(Long id);

    /** Band-scoped lookup: a cross-band id behaves the same as a missing one (no existence leak). */
    Optional<Booklet> findByIdAndBandId(Long id, Long bandId);

    /** Booklets of a band, newest activity first (list page). */
    List<Booklet> findAllByBandIdOrderByUpdatedAtDesc(Long bandId);

    /**
     * Issue #269 discipline: the duplicate-name guard compares case-insensitively ("ksiazeczka" =
     * "Ksiazeczka"), so this probe mirrors the V54 unique index {@code uq_booklet_band_name} on
     * {@code (band_id, lower(name))}.
     */
    Optional<Booklet> findByNameIgnoreCaseAndBandId(String name, Long bandId);
}
