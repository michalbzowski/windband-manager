package pl.michalbzowski.windband.domain.member;

public enum ConsentType {
    EVENTS("Wydarzenia"),
    MANAGER_MESSAGES("Wiadomości od zarządzającego"),
    INVENTORY_SUMMARY("Podsumowania inwentaryzacji");

    private final String displayName;

    ConsentType(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}
