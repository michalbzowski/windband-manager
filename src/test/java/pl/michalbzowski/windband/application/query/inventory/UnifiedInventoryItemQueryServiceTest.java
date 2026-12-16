package pl.michalbzowski.windband.application.query.inventory;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import pl.michalbzowski.windband.application.command.inventory.InventoryItemNotFoundException;
import pl.michalbzowski.windband.domain.band.Band;
import pl.michalbzowski.windband.domain.band.BandRepository;
import pl.michalbzowski.windband.domain.inventory.InventoryItem;
import pl.michalbzowski.windband.domain.inventory.InventoryItemRepository;
import pl.michalbzowski.windband.domain.inventory.ItemAttributeDef;
import pl.michalbzowski.windband.domain.inventory.ItemAttributeDefRepository;
import pl.michalbzowski.windband.domain.inventory.ItemAttributeValue;
import pl.michalbzowski.windband.domain.inventory.ItemAttributeValueRepository;
import pl.michalbzowski.windband.domain.inventory.ItemType;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UnifiedInventoryItemQueryServiceTest {

    @Mock
    private InventoryItemRepository inventoryItemRepository;

    @Mock
    private ItemAttributeDefRepository itemAttributeDefRepository;

    @Mock
    private ItemAttributeValueRepository itemAttributeValueRepository;

    @Mock
    private BandRepository bandRepository;

    @InjectMocks
    private UnifiedInventoryItemQueryService queryService;

    @Test
    void getAllItemsByBand_nullZespol_zwracaPustaListe() {
        List<InventoryItem> wynik = queryService.getAllItemsByBand(null);

        assertThat(wynik).isEmpty();
        verifyNoInteractions(inventoryItemRepository);
    }

    @Test
    void getAllItemsByBand_zwracaPrzedmiotyZespolu() {
        InventoryItem item = mock(InventoryItem.class);
        when(inventoryItemRepository.findWithMembersByBandId(3L)).thenReturn(List.of(item));

        List<InventoryItem> wynik = queryService.getAllItemsByBand(3L);

        assertThat(wynik).containsExactly(item);
    }

    @Test
    void getItemById_odnajdujePrzedmiotPoIdentyfikatorze() {
        InventoryItem item = mock(InventoryItem.class);
        when(inventoryItemRepository.findById(42L)).thenReturn(Optional.of(item));

        assertThat(queryService.getItemById(42L)).isSameAs(item);
    }

    @Test
    void getItemById_brakPrzedmiotu_rzucaWyjatkiemZIdentifikatorem() {
        when(inventoryItemRepository.findById(5L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> queryService.getItemById(5L))
                .isInstanceOf(InventoryItemNotFoundException.class)
                .hasMessageContaining("5");
    }

    @Test
    void getItemsByBandAndType_nullZespol_zwracaPustaListe() {
        List<InventoryItem> wynik = queryService.getItemsByBandAndType(null, ItemType.UNIFORM);

        assertThat(wynik).isEmpty();
        verifyNoInteractions(inventoryItemRepository);
    }

    @Test
    void getItemsByBandAndType_nullTyp_zwracaPustaListe() {
        List<InventoryItem> wynik = queryService.getItemsByBandAndType(1L, null);

        assertThat(wynik).isEmpty();
        verifyNoInteractions(inventoryItemRepository);
        verifyNoInteractions(bandRepository);
    }

    @Test
    void getItemsByBandAndType_zwracaPrzedmiotyWybranejKategorii() {
        InventoryItem item = mock(InventoryItem.class);
        when(inventoryItemRepository.findAllByBandIdAndType(1L, ItemType.UNIFORM)).thenReturn(List.of(item));

        List<InventoryItem> wynik = queryService.getItemsByBandAndType(1L, ItemType.UNIFORM);

        assertThat(wynik).containsExactly(item);
    }

    @Test
    void getAttributeDefsForType_nullTyp_zwracaPustaListe() {
        List<ItemAttributeDef> wynik = queryService.getAttributeDefsForType(null, null);

        assertThat(wynik).isEmpty();
        verifyNoInteractions(bandRepository);
        verifyNoInteractions(itemAttributeDefRepository);
    }

    @Test
    void getAttributeDefsForType_glowneDefinicje_gdyBrakZespolu() {
        ItemAttributeDef def = mock(ItemAttributeDef.class);
        when(itemAttributeDefRepository.findGlobalByItemType(ItemType.UNIFORM)).thenReturn(List.of(def));

        List<ItemAttributeDef> wynik = queryService.getAttributeDefsForType(null, ItemType.UNIFORM);

        assertThat(wynik).containsExactly(def);
        verifyNoInteractions(bandRepository);
    }

    @Test
    void getAttributeDefsForType_zwracaAktywneDefinicjeZespolu() {
        Band band = Band.create("Zespół Testowy", "test-band");
        ItemAttributeDef def = mock(ItemAttributeDef.class);
        when(bandRepository.findById(2L)).thenReturn(Optional.of(band));
        when(itemAttributeDefRepository.findActiveByItemTypeAndBand(ItemType.INSTRUMENT, band))
                .thenReturn(List.of(def));

        List<ItemAttributeDef> wynik = queryService.getAttributeDefsForType(2L, ItemType.INSTRUMENT);

        assertThat(wynik).containsExactly(def);
    }

    @Test
    void getAttributeDefsForType_zespolNieistnieje_fallbackDoGlownych() {
        ItemAttributeDef def = mock(ItemAttributeDef.class);
        when(bandRepository.findById(2L)).thenReturn(Optional.empty());
        when(itemAttributeDefRepository.findGlobalByItemType(ItemType.UNIFORM)).thenReturn(List.of(def));

        List<ItemAttributeDef> wynik = queryService.getAttributeDefsForType(2L, ItemType.UNIFORM);

        assertThat(wynik).containsExactly(def);
    }

    @Test
    void getBandItemCount_nullZespol_zwracaZero() {
        assertThat(queryService.getBandItemCount(null)).isZero();
        verifyNoInteractions(inventoryItemRepository);
    }

    @Test
    void getBandItemCount_zwracaLiczbePrzedmiotowZespolu() {
        InventoryItem a = mock(InventoryItem.class);
        InventoryItem b = mock(InventoryItem.class);
        when(inventoryItemRepository.findWithMembersByBandId(4L)).thenReturn(List.of(a, b));

        assertThat(queryService.getBandItemCount(4L)).isEqualTo(2L);
    }

    @Test
    void getAttributeValueMap_nullPrzedmiotu_zwracaPustaMape() {
        assertThat(queryService.getAttributeValueMap(null)).isEmpty();
        verifyNoInteractions(itemAttributeValueRepository);
    }

    @Test
    void getAttributeValueMap_mapujeIdDefinicjiNaTekstWartosci() {
        InventoryItem item = mock(InventoryItem.class);
        when(item.getId()).thenReturn(4L);

        ItemAttributeDef czerwony = mock(ItemAttributeDef.class);
        when(czerwony.getId()).thenReturn(10L);
        ItemAttributeValue wartoscCzerwony = mock(ItemAttributeValue.class);
        when(wartoscCzerwony.getAttributeDef()).thenReturn(czerwony);
        when(wartoscCzerwony.getValueText()).thenReturn("Czerwony");

        ItemAttributeDef rozmiar = mock(ItemAttributeDef.class);
        when(rozmiar.getId()).thenReturn(11L);
        ItemAttributeValue wartoscRozmiar = mock(ItemAttributeValue.class);
        when(wartoscRozmiar.getAttributeDef()).thenReturn(rozmiar);
        when(wartoscRozmiar.getValueText()).thenReturn("Rozmiar M");

        when(itemAttributeValueRepository.findByItemId(4L))
                .thenReturn(List.of(wartoscCzerwony, wartoscRozmiar));

        Map<Long, String> mapa = queryService.getAttributeValueMap(item);

        assertThat(mapa).containsExactlyInAnyOrderEntriesOf(Map.of(10L, "Czerwony", 11L, "Rozmiar M"));
    }

    @Test
    void getItemsAssignedToMember_nullCzlonka_zwracaPustaListe() {
        List<InventoryItem> wynik = queryService.getItemsAssignedToMember(null);

        assertThat(wynik).isEmpty();
        verifyNoInteractions(inventoryItemRepository);
    }

    @Test
    void getItemsAssignedToMember_zwracaPrzedmiotyPrzpisaneCzlonkowi() {
        InventoryItem item = mock(InventoryItem.class);
        when(inventoryItemRepository.findByAssignedMemberId(5L)).thenReturn(List.of(item));

        List<InventoryItem> wynik = queryService.getItemsAssignedToMember(5L);

        assertThat(wynik).containsExactly(item);
    }

    @Test
    void findFilterableDefs_nullTyp_zwracaPustaListe() {
        List<ItemAttributeDef> wynik = queryService.findFilterableDefs(null, null);

        assertThat(wynik).isEmpty();
        verifyNoInteractions(bandRepository);
        verifyNoInteractions(itemAttributeDefRepository);
    }

    @Test
    void findFilterableDefs_glowneDefinicje_filtrujeWidoczneWUjscie() {
        ItemAttributeDef widoczna = mock(ItemAttributeDef.class);
        when(widoczna.isFilterable()).thenReturn(true);

        ItemAttributeDef ukryta = mock(ItemAttributeDef.class);
        when(ukryta.isFilterable()).thenReturn(false);

        when(itemAttributeDefRepository.findGlobalByItemType(ItemType.UNIFORM))
                .thenReturn(List.of(widoczna, ukryta));

        List<ItemAttributeDef> wynik = queryService.findFilterableDefs(null, ItemType.UNIFORM);

        assertThat(wynik).containsExactly(widoczna);
    }

    @Test
    void findFilterableDefs_zespol_zwracaFiltrowaneDefinicjeZespolu() {
        Band band = Band.create("Zespół Testowy", "test-band");
        ItemAttributeDef def = mock(ItemAttributeDef.class);
        when(bandRepository.findById(3L)).thenReturn(Optional.of(band));
        when(itemAttributeDefRepository.findFilterableByItemTypeAndBand(ItemType.AWARD, band))
                .thenReturn(List.of(def));

        List<ItemAttributeDef> wynik = queryService.findFilterableDefs(3L, ItemType.AWARD);

        assertThat(wynik).containsExactly(def);
    }

    @Test
    void findFilterableDefs_zespolNieistnieje_fallbackDoGlownych() {
        ItemAttributeDef widoczna = mock(ItemAttributeDef.class);
        when(widoczna.isFilterable()).thenReturn(true);
        ItemAttributeDef ukryta = mock(ItemAttributeDef.class);
        when(ukryta.isFilterable()).thenReturn(false);
        when(bandRepository.findById(3L)).thenReturn(Optional.empty());
        when(itemAttributeDefRepository.findGlobalByItemType(ItemType.UNIFORM))
                .thenReturn(List.of(widoczna, ukryta));

        List<ItemAttributeDef> wynik = queryService.findFilterableDefs(3L, ItemType.UNIFORM);

        assertThat(wynik).containsExactly(widoczna);
    }
}
