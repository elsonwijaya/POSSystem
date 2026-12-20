package javafx.model;

/** How an order was paid. Amounts are whole rupiah; for e-payment the amount received is the total. */
public record Payment(PaymentMethod method, long received, long change) {

    public Payment {
        if (method == null) throw new IllegalArgumentException("Payment method is required.");
        if (received < 0 || change < 0) throw new IllegalArgumentException("Payment amounts can't be negative.");
    }

    /** Cash payment of the given amount for an order total; fails if the cash doesn't cover it. */
    public static Payment cash(long received, long total) {
        if (received < total) {
            throw new IllegalArgumentException("Not enough cash given!");
        }
        return new Payment(PaymentMethod.CASH, received, received - total);
    }

    public static Payment ePayment(long total) {
        return new Payment(PaymentMethod.E_PAYMENT, total, 0);
    }
}
