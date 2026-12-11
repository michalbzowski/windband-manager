package pl.michalbzowski.windband.domain.member;

import java.util.List;
import java.util.Optional;

public interface InstrumentRepository {

    Instrument save(Instrument instrument);

    void delete(Instrument instrument);

    Optional<Instrument> findById(Long id);

    List<Instrument> findAll();

    List<Instrument> findAllOrderBySortPriority();

    List<Instrument> findAllOrderBySortPriorityByBandId(Long bandId);

    Optional<Instrument> findByName(String name);

    /** US-1.2: all instruments that have the given instrument as their alias target. */
    List<Instrument> findByAliasOf(Instrument canonical);

    /** US-1.2: all root (non-alias) instruments of a band, ordered by sort priority then name. */
    List<Instrument> findRootInstrumentsByBandId(Long bandId);

    Optional<Instrument> findByNameAndBandId(String name, Long bandId);

    /**
     * Issue #269: duplicate-name guard. Case-insensitive because "Flet" and "FLET" are the
     * same tag to a person reading the list, even though the database index compares exactly.
     */
    Optional<Instrument> findByNameIgnoreCaseAndBandId(String name, Long bandId);

    Optional<Instrument> findByIdAndBandId(Long id, Long bandId);

    /**
     * 2026-12-ksiazeczki (T1): all sub-tags whose parent is {@code parent} (inverse navigation of
     * {@link Instrument#getParentTag()}), ordered by name. Empty list when {@code parent} is null or
     * has no id yet — the delete guard and the tag-page grouping both rely on that leniency for
     * rows still being saved.
     */
    List<Instrument> findSubtagsByParent(Instrument parent);
}
