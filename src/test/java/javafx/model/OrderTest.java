package javafx.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class OrderTest {

    private static Order orderOf(long price, int qty) {
        Order order = new Order();
        order.addItem(new Product(1, ProductType.CUBE_CAKE, "Matcha", price), qty);
        return order;
    }

    @Test
    void noDiscountBelowThreshold() {
        Order order = orderOf(299_999, 1);
        assertEquals(0, order.getDiscount());
        assertEquals(299_999, order.getTotal());
        assertEquals("", order.getDiscountDescription());
    }

    @Test
    void fivePercentFrom300k() {
        Order order = orderOf(100_000, 3);
        assertEquals(5, order.getDiscountPercent());
        assertEquals(15_000, order.getDiscount());
        assertEquals(285_000, order.getTotal());
        assertEquals("5% Discount Applied", order.getDiscountDescription());
    }

    @Test
    void tenPercentFrom500k() {
        Order order = orderOf(250_000, 2);
        assertEquals(50_000, order.getDiscount());
        assertEquals(450_000, order.getTotal());
    }

    @Test
    void discountRoundsHalfUpToWholeRupiah() {
        // 5% of 300.010 = 15.000,5 -> 15.001
        assertEquals(15_001, orderOf(300_010, 1).getDiscount());
        // 5% of 300.009 = 15.000,45 -> 15.000
        assertEquals(15_000, orderOf(300_009, 1).getDiscount());
        // 10% of 500.005 = 50.000,5 -> 50.001
        assertEquals(50_001, orderOf(500_005, 1).getDiscount());
    }

    @Test
    void totalIsAlwaysSubtotalMinusDiscount() {
        for (long price = 299_990; price < 300_100; price++) {
            Order order = orderOf(price, 1);
            assertEquals(order.getSubtotal() - order.getDiscount(), order.getTotal());
        }
    }
}
