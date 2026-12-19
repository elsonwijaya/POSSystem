package javafx.model;

import java.util.HashMap;
import java.util.Map;

/**
 * A sale being rung up. All amounts are whole rupiah. The discount is a percentage of the subtotal,
 * rounded half up to the nearest rupiah, and the total is always subtotal minus discount, so the three
 * figures on screen, in the database and on the receipt always add up.
 */
public class Order {
    private final Map<Product, Integer> items;
    private static final long DISCOUNT_THRESHOLD_1 = 300_000;
    private static final long DISCOUNT_THRESHOLD_2 = 500_000;
    private static final int DISCOUNT_PERCENT_1 = 5;
    private static final int DISCOUNT_PERCENT_2 = 10;

    public Order() {
        this.items = new HashMap<>();
    }

    public void addItem(Product product, int quantity) {
        items.put(product, items.getOrDefault(product, 0) + quantity);
    }

    public Map<Product, Integer> getItems() {
        return items;
    }

    public long getSubtotal() {
        long subtotal = 0;
        for (Map.Entry<Product, Integer> entry : items.entrySet()) {
            subtotal = Math.addExact(subtotal, Math.multiplyExact(entry.getKey().getPrice(), (long) entry.getValue()));
        }
        return subtotal;
    }

    /** Discount percentage for the current subtotal: 0, 5 or 10. */
    public int getDiscountPercent() {
        return discountPercentFor(getSubtotal());
    }

    public static int discountPercentFor(long subtotal) {
        if (subtotal >= DISCOUNT_THRESHOLD_2) {
            return DISCOUNT_PERCENT_2;
        } else if (subtotal >= DISCOUNT_THRESHOLD_1) {
            return DISCOUNT_PERCENT_1;
        }
        return 0;
    }

    /** The one rounding rule for discounts: percent of subtotal, rounded half up to a whole rupiah. */
    public static long discountFor(long subtotal, int percent) {
        return (subtotal * percent + 50) / 100;
    }

    public long getDiscount() {
        long subtotal = getSubtotal();
        return discountFor(subtotal, discountPercentFor(subtotal));
    }

    public long getTotal() {
        return getSubtotal() - getDiscount();
    }

    public String getDiscountDescription() {
        int percent = getDiscountPercent();
        return percent > 0 ? percent + "% Discount Applied" : "";
    }
}
