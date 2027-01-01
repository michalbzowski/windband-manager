package pl.michalbzowski.windband.domain.inventory;

/**
 * Lifecycle status of an inventory item controlling availability.
 * - AVAILABLE: in stock, can be assigned to members
 * - ASSIGNED: currently assigned to a member
 * - IN_SERVICE: sent for maintenance/repair
 * - RETIRED_FROM_STOCK: removed from active stock but still tracked (different counting)
 * - DISPOSED: physically destroyed/removed, cannot be assigned
 * - LOST: reported lost, investigation pending
 */
public enum ItemLifecycleStatus {
    AVAILABLE("Dostępny"),
    ASSIGNED("Przypisany"),
    IN_SERVICE("W serwisie"),
    RETIRED_FROM_STOCK("Wycofany ze stanu"),
    DISPOSED("Zutylizowany"),
    LOST("Zagubiony");

    private final String displayName;

    ItemLifecycleStatus(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}
