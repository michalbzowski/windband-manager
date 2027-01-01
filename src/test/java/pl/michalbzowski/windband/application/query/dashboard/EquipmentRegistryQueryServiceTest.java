package pl.michalbzowski.windband.application.query.dashboard;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import pl.michalbzowski.windband.domain.band.Band;
import pl.michalbzowski.windband.domain.inventory.InstrumentServiceRecord;
import pl.michalbzowski.windband.domain.inventory.InstrumentServiceRecordRepository;
import pl.michalbzowski.windband.domain.inventory.InventoryItem;
import pl.michalbzowski.windband.domain.inventory.InventoryItemRepository;
import pl.michalbzowski.windband.domain.inventory.InventoryNeed;
import pl.michalbzowski.windband.domain.inventory.InventoryNeedRepository;
import pl.michalbzowski.windband.domain.inventory.ItemLifecycleStatus;
import pl.michalbzowski.windband.domain.inventory.ItemType;
import pl.michalbzowski.windband.domain.inventory.NeedPriority;
import pl.michalbzowski.windband.domain.inventory.OwnershipStatus;
import pl.michalbzowski.windband.domain.inventory.ServiceStatus;
import pl.michalbzowski.windband.domain.inventory.ServiceType;
import pl.michalbzowski.windband.domain.member.Member;
import pl.michalbzowski.windband.domain.user.AppUser;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 2027-01-01-dashboards-band (T5) — contract of the "Ewidencja sprzętu"
 * dashboard aggregation: category × lifecycle counts, open service records
 * with the overdue flag, open needs ordered by priority.
 */
class EquipmentRegistryQueryServiceTest {

    private static final Long TEAM_ID = 1L;

    private InventoryItemRepository inventoryItemRepository;
    private InstrumentServiceRecordRepository serviceRecordRepository;
    private InventoryNeedRepository needRepository;
    private EquipmentRegistryQueryService service;
    private Band band;
    private AppUser appUser;
    private long nextId;

    @BeforeEach
    void setUp() {
        inventoryItemRepository = mock(InventoryItemRepository.class);
        serviceRecordRepository = mock(InstrumentServiceRecordRepository.class);
        needRepository = mock(InventoryNeedRepository.class);
        service = new EquipmentRegistryQueryService(
                inventoryItemRepository, serviceRecordRepository, needRepository);
        band = newBand();
        appUser = AppUser.create("admin1", "admin@example.com", "hash");
        nextId = 1000L;
    }

    @Test
    void buildSprzetReturnsEmptyViewWhenNoTeam() {
        EquipmentRegistryQueryService.SprzetView view = service.buildSprzet(null);

        assertThat(view.categories()).isEmpty();
        assertThat(view.openServices()).isEmpty();
        assertThat(view.openNeeds()).isEmpty();
        assertThat(view.totalItems()).isZero();
    }

    @Test
    void buildSprzetCountsItemsPerCategoryAndLifecycleStatus() {
        Member member = newMember("Jan", "Kowalski");
        InventoryItem trumpet = InventoryItem.create("Trąbka", ItemType.INSTRUMENT,
                OwnershipStatus.OWNED, band);
        InventoryItem flute = InventoryItem.create("Flet", ItemType.INSTRUMENT,
                OwnershipStatus.OWNED, band);
        flute.assignTo(member); // -> ASSIGNED lifecycle status
        InventoryItem stand = InventoryItem.create("Statyw", ItemType.EQUIPMENT,
                OwnershipStatus.OWNED, band);
        when(inventoryItemRepository.findAllByBandId(TEAM_ID))
                .thenReturn(List.of(stand, trumpet, flute));
        when(serviceRecordRepository.findByBandId(TEAM_ID)).thenReturn(List.of());
        when(needRepository.findOpenNeeds(TEAM_ID)).thenReturn(List.of());

        EquipmentRegistryQueryService.SprzetView view = service.buildSprzet(TEAM_ID);

        assertThat(view.totalItems()).isEqualTo(3);
        assertThat(view.categories()).hasSize(2);
        // rows sorted by ItemType declaration order: INSTRUMENT before EQUIPMENT
        assertThat(view.categories().get(0).itemType()).isEqualTo(ItemType.INSTRUMENT);
        assertThat(view.categories().get(0).total()).isEqualTo(2);
        assertThat(view.categories().get(0).statuses())
                .containsExactly(
                        new EquipmentRegistryQueryService.StatusCount("Dostępny", 1),
                        new EquipmentRegistryQueryService.StatusCount("Przypisany", 1));
        assertThat(view.categories().get(1).itemType()).isEqualTo(ItemType.EQUIPMENT);
        assertThat(view.categories().get(1).total()).isEqualTo(1);
        assertThat(view.categories().get(1).statuses()).hasSize(1);
        assertThat(view.categories().get(1).statuses().get(0).status())
                .isEqualTo(ItemLifecycleStatus.AVAILABLE.getDisplayName());
    }

    @Test
    void buildSprzetKeepsOnlyOpenServicesAndFlagsOverdue() {
        InventoryItem trumpet = InventoryItem.create("Trąbka", ItemType.INSTRUMENT,
                OwnershipStatus.OWNED, band);
        InstrumentServiceRecord overdue = InstrumentServiceRecord.create(trumpet,
                ServiceType.INSPECTION, LocalDate.now().minusDays(3), "Serwis.pl",
                "Przegląd szczelin", appUser, band);
        InstrumentServiceRecord future = InstrumentServiceRecord.create(trumpet,
                ServiceType.CLEANING, LocalDate.now().plusDays(10), "Serwis.pl",
                "Czyszczenie", appUser, band);
        InstrumentServiceRecord completed = InstrumentServiceRecord.create(trumpet,
                ServiceType.REPAIR, LocalDate.now().plusDays(20), "Serwis.pl",
                "Lutowanie", appUser, band);
        completed.complete(appUser, "gotowe", null, null); // -> COMPLETED, filtered out

        when(inventoryItemRepository.findAllByBandId(TEAM_ID)).thenReturn(List.of(trumpet));
        when(serviceRecordRepository.findByBandId(TEAM_ID))
                .thenReturn(List.of(completed, future, overdue));
        when(needRepository.findOpenNeeds(TEAM_ID)).thenReturn(List.of());

        EquipmentRegistryQueryService.SprzetView view = service.buildSprzet(TEAM_ID);

        assertThat(view.openServices()).hasSize(2);
        // sorted by service date asc: overdue (past) first
        assertThat(view.openServices().get(0).serviceDate()).isEqualTo(overdue.getServiceDate());
        assertThat(view.openServices().get(0).overdue()).isTrue();
        assertThat(view.openServices().get(0).status())
                .isEqualTo(ServiceStatus.SCHEDULED.getDisplayName());
        assertThat(view.openServices().get(1).serviceDate()).isEqualTo(future.getServiceDate());
        assertThat(view.openServices().get(1).overdue()).isFalse();
    }

    @Test
    void buildSprzetOrdersNeedsByPriorityDescThenName() {
        Member member = newMember("Jan", "Kowalski");
        InventoryNeed normal = InventoryNeed.create(member, appUser, ItemType.INSTRUMENT,
                "Metronom", 1, band);
        InventoryNeed urgent = InventoryNeed.create(member, appUser, ItemType.CONSUMABLE,
                "Muszle", 10, band);
        // the domain factory pins priority to NORMAL; the dashboard must still
        // order correctly when priorities diverge — set the field the way a
        // future domain API would (no public escalation method exists yet)
        setField(urgent, "priority", NeedPriority.URGENT);
        setField(urgent, "estimatedTotalCost", new BigDecimal("150.00"));

        when(inventoryItemRepository.findAllByBandId(TEAM_ID)).thenReturn(List.of());
        when(serviceRecordRepository.findByBandId(TEAM_ID)).thenReturn(List.of());
        when(needRepository.findOpenNeeds(TEAM_ID)).thenReturn(List.of(normal, urgent));

        EquipmentRegistryQueryService.SprzetView view = service.buildSprzet(TEAM_ID);

        assertThat(view.openNeeds()).hasSize(2);
        assertThat(view.openNeeds().get(0).priority()).isEqualTo("Pilna");
        assertThat(view.openNeeds().get(1).priority()).isEqualTo("Normalna");
        assertThat(view.openNeeds().get(0).itemName()).isEqualTo("Muszle");
        assertThat(view.openNeeds().get(1).itemName()).isEqualTo("Metronom");
        assertThat(view.openNeeds().get(1).status()).isEqualTo("Nowe");
        assertThat(view.openNeeds().get(0).estimatedTotalCost())
                .isEqualByComparingTo(new BigDecimal("150.00"));
    }

    // === helpers ===

    private Band newBand() {
        Band band = Band.create("Test band", "test-" + (++nextId));
        assignId(band, "id", nextId);
        return band;
    }

    private Member newMember(String firstName, String lastName) {
        Member member = Member.create(firstName, lastName, LocalDate.of(2000, 1, 1), band);
        assignId(member, "id", ++nextId);
        return member;
    }

    /**
     * Unsaved entities carry id == null; assign deterministic ids the way
     * persistence would (same pattern as AdminInsightsQueryServiceTest).
     */
    private static void assignId(Object entity, String fieldName, Long id) {
        setField(entity, fieldName, id);
    }

    private static void setField(Object entity, String fieldName, Object value) {
        try {
            java.lang.reflect.Field field = entity.getClass().getDeclaredField(fieldName);
            field.setAccessible(true);
            field.set(entity, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}