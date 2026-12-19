package pl.michalbzowski.windband.application.query.inventory;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.michalbzowski.windband.domain.inventory.InventoryNeedRepository;

/**
 * Zapytania do potrzeb (zamówień) na ekwipunek i instrumenty (#364).
 */
@Service
@RequiredArgsConstructor
@Transactional
public class InventoryNeedQueryService {

    private final InventoryNeedRepository inventoryNeedRepository;

    /**
     * Liczba aktywnych zamówień zespołu — potrzeby z statusem od NEW po IN_PROGRESS,
     * tj. wszystko, co nie jest jeszcze zamknięte (REJECTED / COMPLETED / CANCELLED).
     *
     * @param bandId identyfikator zespołu lub {@code null}, gdy użytkownik nie ma aktywnego zespołu
     * @return liczba aktywnych zamówień; 0, gdy {@code bandId} to {@code null}
     */
    public long countActiveNeeds(Long bandId) {
        if (bandId == null) {
            return 0L;
        }
        return inventoryNeedRepository.findOpenNeeds(bandId).size();
    }
}
