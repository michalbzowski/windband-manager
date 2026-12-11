package pl.michalbzowski.windband.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import pl.michalbzowski.windband.domain.booklet.Booklet;

import java.util.List;
import java.util.Optional;

/**
 * 2026-12-ksiazeczki (T3, V52) — Spring Data interface behind the domain port
 * {@link Booklet}. Every read path is keyed by {@code bandId}, so cross-band ids yield "not found"
 * semantics instead of leaking existence between bands (BOLA discipline, Pentest P0).
 *
 * <p>The duplicate-name probe compares {@code LOWER(name)} to mirror the V54 unique index
 * {@code uq_booklet_band_name} on {@code (band_id, lower(name))} — same contract as
 * {@link SpringDataInstrumentRepository#findByNameIgnoreCaseAndBandId} for tags.
 */
public interface SpringDataBookletRepository extends JpaRepository<Booklet, Long> {

    @Query("SELECT b FROM Booklet b WHERE b.id = :id AND b.band.id = :bandId")
    Optional<Booklet> findBookletByIdAndBandId(@Param("id") Long id, @Param("bandId") Long bandId);

    @Query("SELECT b FROM Booklet b WHERE b.band.id = :bandId ORDER BY b.updatedAt DESC, b.name ASC")
    List<Booklet> findByBandIdOrderByUpdatedAtDesc(@Param("bandId") Long bandId);

    @Query("SELECT b FROM Booklet b WHERE LOWER(b.name) = LOWER(:name) AND b.band.id = :bandId")
    Optional<Booklet> findBookletByNameIgnoreCaseAndBandId(@Param("name") String name, @Param("bandId") Long bandId);
}
