package pl.michalbzowski.windband.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import pl.michalbzowski.windband.domain.member.Instrument;

import java.util.List;
import java.util.Optional;

public interface SpringDataInstrumentRepository extends JpaRepository<Instrument, Long> {

    Optional<Instrument> findByName(String name);

    List<Instrument> findAllByOrderBySortPriorityAsc();

    @Query("SELECT i FROM Instrument i WHERE i.band.id = :bandId ORDER BY i.sortPriority ASC, i.name ASC")
    List<Instrument> findAllByBandIdOrderBySortPriorityAsc(Long bandId);

    @Query("SELECT i FROM Instrument i WHERE i.aliasOf IS NOT NULL AND i.aliasOf.id = :canonicalId ORDER BY i.name ASC")
    List<Instrument> findByAliasOf_Id(@Param("canonicalId") Long canonicalId);

    /**
     * 2026-12-ksiazeczki (T1): inverse navigation of {@code Instrument.parentTag} — the sub-tags of a
     * parent tag, name-ordered. {@code i.parentTag.id = :parentId} (null-safe equality) instead of a
     * derived {@code findByParentTag(...)} keeps the comparison on the scalar FK, same discipline as
     * {@link #findByAliasOf_Id} above.
     */
    @Query("SELECT i FROM Instrument i WHERE i.parentTag.id = :parentId ORDER BY i.name ASC")
    List<Instrument> findAllByParentTagId(@Param("parentId") Long parentId);

    @Query("SELECT i FROM Instrument i WHERE i.band.id = :bandId AND i.aliasOf IS NULL ORDER BY i.sortPriority ASC, i.name ASC")
    List<Instrument> findRootInstrumentsByBandId(@Param("bandId") Long bandId);

    @Query("SELECT i FROM Instrument i WHERE i.name = :name AND i.band.id = :bandId")
    Optional<Instrument> findByNameAndBandId(String name, Long bandId);

    @Query("SELECT i FROM Instrument i WHERE LOWER(i.name) = LOWER(:name) AND i.band.id = :bandId")
    Optional<Instrument> findByNameIgnoreCaseAndBandId(String name, Long bandId);

    @Query("SELECT i FROM Instrument i WHERE i.id = :id AND i.band.id = :bandId")
    Optional<Instrument> findByIdAndBandId(Long id, Long bandId);
}
