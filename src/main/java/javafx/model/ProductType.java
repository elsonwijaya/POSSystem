package javafx.model;

public enum ProductType {
    CUBE_CAKE("Cube Cake"),
    TART("Tart"),
    PUDDING("Pudding");

    private final String displayName;

    ProductType(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }

    /** Display name for a type as stored in the database, e.g. "CUBE_CAKE"; unknown names are shown as is. */
    public static String displayNameOf(String stored) {
        for (ProductType type : values()) {
            if (type.name().equals(stored)) return type.getDisplayName();
        }
        return stored == null ? "" : stored;
    }
}
