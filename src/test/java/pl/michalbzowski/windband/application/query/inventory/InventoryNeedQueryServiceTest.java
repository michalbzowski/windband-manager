package pl.michalbzowski.windband.application.query.inventory;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import pl.michalbzowski.windband.domain.inventory.InventoryNeed;
import pl.michalbzowski.windband.domain.inventory.InventoryNeedRepository;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InventoryNeedQueryServiceTest {

    @Mock
    private InventoryNeedRepository inventoryNeedRepository;

    @InjectMocks
    private InventoryNeedQueryService queryService;

    @Test
    void countActiveNeeds_bandNull_zwracaZeroBezDotykaniaRepozytorium() {
        long wynik = queryService.countActiveNeeds(null);

        assertThat(wynik).isZero();
        verifyNoInteractions(inventoryNeedRepository);
    }

    @Test
    void countActiveNeeds_zwracaLiczbeOtwartychPotrzebDlaZespolu() {
        InventoryNeed pierwsza = mock(InventoryNeed.class);
        InventoryNeed druga = mock(InventoryNeed.class);
        InventoryNeed trzecia = mock(InventoryNeed.class);
        when(inventoryNeedRepository.findOpenNeeds(7L)).thenReturn(List.of(pierwsza, druga, trzecia));

        long wynik = queryService.countActiveNeeds(7L);

        assertThat(wynik).isEqualTo(3L);
    }

    @Test
    void countActiveNeeds_brakOtwartychPotrzeb_zwracaZero() {
        when(inventoryNeedRepository.findOpenNeeds(9L)).thenReturn(List.of());

        long wynik = queryService.countActiveNeeds(9L);

        assertThat(wynik).isZero();
    }
}
