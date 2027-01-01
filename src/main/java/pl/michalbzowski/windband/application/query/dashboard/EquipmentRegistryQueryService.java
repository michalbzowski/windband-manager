package pl.michalbzowski.windband.application.query.dashboard;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.michalbzowski.windband.domain.inventory.InstrumentServiceRecord;
import pl.michalbzowski.windband.domain.inventory.InstrumentServiceRecordRepository;
import pl.michalbzowski.windband.domain.inventory.InventoryItem;
import pl.michalbzowski.windband.domain.inventory.InventoryItemRepository;
import pl.michalbzowski.windband.domain.inventory.InventoryNeed;
import pl.michalbzowski.windband.domain.inventory.InventoryNeedRepository;
import pl.michalbzowski.windband.domain.inventory.ItemLifecycleStatus;
import pl.michalbzowski.windband.domain.inventory.ItemType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Aggregation backend for the "Ewidencja sprzętu" admin dashboard: item counts
 * per category and lifecycle status, open instrument service records (with an
 * overdue flag) and open inventory needs ordered by priority.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class EquipmentRegistryQueryService {

    private final InventoryItemRepository inventoryItemRepository;
    private final InstrumentServiceRecordRepository serviceRecordRepository;
    private final InventoryNeedRepository needRepository;

    /** Lifecycle status counts inside one item category. */
    public record StatusCount(String status, long count) {}

    /** One item category row: total plus non-zero lifecycle breakdown. */
    public record CategoryRow(ItemType itemType, String displayName, long total,
                              List<StatusCount> statuses) {}

    /** One open instrument service record. */
    public record ServiceRow(String instrument, String serviceType, LocalDate serviceDate,
                              String status, String priority, boolean overdue) {}

    /** One open inventory need. */
    public record NeedRow(String itemName, String priority, String status, int quantity,
                           BigDecimal estimatedTotalCost) {}

    /** Flat view for the sprzet template. */
    public record SprzetView(List<CategoryRow> categories, List<ServiceRow> openServices,
                              List<NeedRow> openNeeds, long totalItems) {

        public static SprzetView empty() {
            return new SprzetView(List.of(), List.of(), List.of(), 0);
        }
    }

    public SprzetView buildSprzet(Long teamId) {
        if (teamId == null) {
            return SprzetView.empty();
        }
        List<InventoryItem> items = inventoryItemRepository.findAllByBandId(teamId);
        List<InstrumentServiceRecord> services = serviceRecordRepository.findByBandId(teamId);
        List<InventoryNeed> needs = needRepository.findOpenNeeds(teamId);

        return new SprzetView(buildCategories(items), buildOpenServices(services),
                buildOpenNeeds(needs), items.size());
    }

    private static List<CategoryRow> buildCategories(List<InventoryItem> items) {
        Map<ItemType, Map<ItemLifecycleStatus, Long>> byType = new LinkedHashMap<>();
        Map<ItemType, Long> totals = new LinkedHashMap<>();
        for (InventoryItem item : items) {
            if (item.getType() == null) {
                continue;
            }
            ItemLifecycleStatus status = item.getLifecycleStatus() == null
                    ? ItemLifecycleStatus.AVAILABLE : item.getLifecycleStatus();
            byType.computeIfAbsent(item.getType(), key -> new EnumMap<>(ItemLifecycleStatus.class))
                    .merge(status, 1L, Long::sum);
            totals.merge(item.getType(), 1L, Long::sum);
        }
        List<CategoryRow> rows = new ArrayList<>();
        for (Map.Entry<ItemType, Long> entry : totals.entrySet()) {
            Map<ItemLifecycleStatus, Long> statuses =
                    byType.getOrDefault(entry.getKey(), new EnumMap<>(ItemLifecycleStatus.class));
            List<StatusCount> statusRows = statuses.entrySet().stream()
                    .sorted(Comparator.comparing(e -> e.getKey().ordinal()))
                    .map(e -> new StatusCount(e.getKey().getDisplayName(), e.getValue()))
                    .toList();
            rows.add(new CategoryRow(entry.getKey(), entry.getKey().getDisplayName(),
                    entry.getValue(), statusRows));
        }
        rows.sort(Comparator.comparing((CategoryRow row) -> row.itemType().ordinal()));
        return rows;
    }

    private static List<ServiceRow> buildOpenServices(List<InstrumentServiceRecord> services) {
        List<ServiceRow> rows = new ArrayList<>();
        for (InstrumentServiceRecord record : services) {
            if (!record.isOpen()) {
                continue;
            }
            rows.add(new ServiceRow(
                    record.getInstrument() == null ? null : record.getInstrument().getName(),
                    record.getServiceType() == null ? null : record.getServiceType().getDisplayName(),
                    record.getServiceDate(),
                    record.getStatus().getDisplayName(),
                    record.getPriority() == null ? null : record.getPriority().getDisplayName(),
                    record.isOverdue()));
        }
        rows.sort(Comparator.comparing(ServiceRow::serviceDate,
                Comparator.nullsLast(Comparator.naturalOrder())));
        return rows;
    }

    private static List<NeedRow> buildOpenNeeds(List<InventoryNeed> needs) {
        List<InventoryNeed> sorted = new ArrayList<>(needs);
        sorted.sort(Comparator
                .comparingInt((InventoryNeed need) -> need.getPriority() == null
                        ? Integer.MIN_VALUE : need.getPriority().ordinal())
                .reversed()
                .thenComparing(InventoryNeed::getItemName,
                        Comparator.nullsLast(Comparator.naturalOrder())));
        List<NeedRow> rows = new ArrayList<>(sorted.size());
        for (InventoryNeed need : sorted) {
            rows.add(new NeedRow(need.getItemName(),
                    need.getPriority() == null ? null : need.getPriority().getDisplayName(),
                    need.getStatus() == null ? null : need.getStatus().getDisplayName(),
                    need.getQuantity(),
                    need.getEstimatedTotalCost()));
        }
        return rows;
    }
}