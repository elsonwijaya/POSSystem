package javafx.model;

public enum PaymentMethod {
    CASH("Cash"),
    E_PAYMENT("E-payment");

    private final String displayName;

    PaymentMethod(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}
