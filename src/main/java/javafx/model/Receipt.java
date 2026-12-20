package javafx.model;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Everything printed on a receipt, as saved with the order. Built from a sale just made or read back from
 * the database for a reprint, so both print the same figures.
 */
public final class Receipt {

    /** One printed line: product name, quantity and the unit price it was sold at. */
    public record Line(String name, int quantity, long unitPrice) {
        public long total() {
            return unitPrice * quantity;
        }
    }

    private static final String BUSINESS_NAME = "secondcourse.";
    private static final String SLOGAN = "'CAUSE FIRST IS NEVER ENOUGH'";
    private static final String INSTAGRAM = "@secondcourse.id";
    private static final String PHONE = "0123456789";

    private final long orderId;
    private final Instant orderTime;
    private final List<Line> lines;
    private final long subtotal;
    private final int discountPercent;
    private final long discount;
    private final long total;
    private final PaymentMethod paymentMethod; // null for orders saved before payments were recorded
    private final Long amountReceived;
    private final Long change;

    public Receipt(long orderId, Instant orderTime, List<Line> lines, long subtotal, int discountPercent,
                   long discount, long total, PaymentMethod paymentMethod, Long amountReceived, Long change) {
        this.orderId = orderId;
        this.orderTime = orderTime;
        List<Line> sorted = new ArrayList<>(lines);
        sorted.sort(Comparator.comparing(Line::name, String.CASE_INSENSITIVE_ORDER));
        this.lines = List.copyOf(sorted);
        this.subtotal = subtotal;
        this.discountPercent = discountPercent;
        this.discount = discount;
        this.total = total;
        this.paymentMethod = paymentMethod;
        this.amountReceived = amountReceived;
        this.change = change;
    }

    /** Receipt for a sale that has just been saved as the given order number. */
    public static Receipt forSale(long orderId, Instant orderTime, Order order, Payment payment) {
        List<Line> lines = new ArrayList<>();
        for (Map.Entry<Product, Integer> entry : order.getItems().entrySet()) {
            Product p = entry.getKey();
            lines.add(new Line(p.getType().getDisplayName() + " - " + p.getVariant(), entry.getValue(), p.getPrice()));
        }
        return new Receipt(orderId, orderTime, lines, order.getSubtotal(), order.getDiscountPercent(),
                order.getDiscount(), order.getTotal(), payment.method(), payment.received(), payment.change());
    }

    public long getOrderId() { return orderId; }
    public Instant getOrderTime() { return orderTime; }
    /** Order time in this PC's time zone. */
    public LocalDateTime getLocalDateTime() { return LocalDateTime.ofInstant(orderTime, ZoneId.systemDefault()); }
    public List<Line> getLines() { return lines; }
    public long getSubtotal() { return subtotal; }
    public int getDiscountPercent() { return discountPercent; }
    public long getDiscount() { return discount; }
    public long getTotal() { return total; }
    public PaymentMethod getPaymentMethod() { return paymentMethod; }
    public Long getAmountReceived() { return amountReceived; }
    public Long getChange() { return change; }

    public String getDiscountDescription() {
        return discountPercent > 0 ? "Discount (" + discountPercent + "%)" : "Discount";
    }

    public String getBusinessName() { return BUSINESS_NAME; }
    public String getSlogan() { return SLOGAN; }
    public String getInstagram() { return INSTAGRAM; }
    public String getPhone() { return PHONE; }
}
