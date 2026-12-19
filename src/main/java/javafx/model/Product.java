package javafx.model;

public class Product {
    private final long id; // 0 until saved
    private String variant;
    private double price;
    private ProductType type;

    public Product(ProductType type, String variant, double price) {
        this(0, type, variant, price);
    }

    public Product(long id, ProductType type, String variant, double price) {
        this.id = id;
        this.type = type;
        this.variant = variant;
        this.price = price;
    }

    public long getId() {
        return id;
    }

    public String getVariant() {
        return variant;
    }

    public double getPrice() {
        return price;
    }

    public ProductType getType() {
        return type;
    }

    @Override
    public String toString() {
        return String.format("%s - %s (Rp %,.0f)", type.getDisplayName(), variant, price);
    }
}