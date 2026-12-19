package database;

import javafx.model.Order;
import javafx.model.Payment;
import javafx.model.PaymentMethod;
import javafx.model.Receipt;
import javafx.model.Product;
import javafx.model.ProductType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class DatabaseTest {

    @TempDir
    Path dir;
    Path dbFile;

    @BeforeEach
    void setUp() {
        dbFile = dir.resolve("app_database.db");
    }

    // ---- helpers ----

    private long scalar(String sql) throws SQLException {
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + dbFile);
             Statement st = c.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            return rs.next() ? rs.getLong(1) : -1;
        }
    }

    private String stringScalar(String sql) throws SQLException {
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + dbFile);
             Statement st = c.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            return rs.next() ? rs.getString(1) : null;
        }
    }

    private void exec(String... sql) throws SQLException {
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + dbFile);
             Statement st = c.createStatement()) {
            for (String s : sql) st.execute(s);
        }
    }

    private Product product(String variant) throws SQLException {
        return Database.getAllProducts().stream()
                .filter(p -> p.getVariant().equals(variant))
                .findFirst().orElseThrow();
    }

    private long sell(Product p, int qty) throws SQLException {
        Order order = new Order();
        order.addItem(p, qty);
        return Database.saveOrder(order, Payment.ePayment(order.getTotal()));
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> items(Map<String, Object> order) {
        return (List<Map<String, Object>>) order.get("items");
    }

    /** The schema every released version so far has created. */
    private void createLegacyV0Database() throws SQLException {
        exec("""
                CREATE TABLE products (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    type TEXT NOT NULL, variant TEXT NOT NULL, price REAL NOT NULL,
                    UNIQUE(type, variant))""",
             """
                CREATE TABLE orders (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    total REAL NOT NULL,
                    order_date TIMESTAMP DEFAULT CURRENT_TIMESTAMP)""",
             """
                CREATE TABLE order_items (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    order_id INTEGER NOT NULL, product_id INTEGER NOT NULL,
                    quantity INTEGER NOT NULL, price_per_unit REAL NOT NULL,
                    FOREIGN KEY (order_id) REFERENCES orders(id) ON DELETE CASCADE,
                    FOREIGN KEY (product_id) REFERENCES products(id) ON DELETE CASCADE)""",
             // Product 2 was "edited": deleted and re-inserted as 5. Products 3 and 4 were removed
             "INSERT INTO products (id, type, variant, price) VALUES (1, 'CUBE_CAKE', 'Matcha', 15000)",
             "INSERT INTO products (id, type, variant, price) VALUES (5, 'TART', 'Lemon', 22000)",
             "UPDATE sqlite_sequence SET seq = 5 WHERE name = 'products'",
             "INSERT INTO orders (id, total, order_date) VALUES (1, 52000, '2026-01-01 10:00:00')",
             "INSERT INTO order_items (order_id, product_id, quantity, price_per_unit) VALUES (1, 1, 2, 15000)",
             "INSERT INTO order_items (order_id, product_id, quantity, price_per_unit) VALUES (1, 2, 1, 20000)",
             "INSERT INTO orders (id, total, order_date) VALUES (2, 22000, '2026-01-02 10:00:00')",
             "INSERT INTO order_items (order_id, product_id, quantity, price_per_unit) VALUES (2, 5, 1, 22000)",
             // Order 3 was deleted, but with foreign keys off its line stayed behind
             "INSERT INTO order_items (order_id, product_id, quantity, price_per_unit) VALUES (3, 1, 9, 15000)");
    }

    // ---- schema and migration ----

    @Test
    void freshDatabaseGetsCurrentSchema() throws SQLException {
        Database.initializeAt(dbFile);
        assertEquals(Database.SCHEMA_VERSION, scalar("PRAGMA user_version"));
        assertEquals(1, scalar("SELECT COUNT(*) FROM pragma_table_info('products') WHERE name = 'active'"));
        assertEquals(1, scalar("SELECT COUNT(*) FROM pragma_table_info('order_items') WHERE name = 'product_variant'"));
    }

    @Test
    void legacyDatabaseIsMigratedWithoutLosingSales() throws SQLException {
        createLegacyV0Database();
        Database.initializeAt(dbFile);

        assertEquals(Database.SCHEMA_VERSION, scalar("PRAGMA user_version"));
        assertEquals(0, scalar("SELECT COUNT(*) FROM pragma_foreign_key_check"));

        // Products keep their ids and stay active
        assertEquals(List.of("Matcha", "Lemon"), Database.getAllProducts().stream().map(Product::getVariant).toList());
        assertEquals(1, product("Matcha").getId());
        assertEquals(5, product("Lemon").getId());

        // Order totals are untouched
        assertEquals(74000, Database.getTotalSales(), 0.001);

        // Both orders are visible, including the line whose product was lost by an old edit
        List<Map<String, Object>> history = Database.getOrderHistory();
        assertEquals(2, history.size());
        Map<String, Object> order1 = history.stream().filter(o -> (long) o.get("orderId") == 1).findFirst().orElseThrow();
        List<Map<String, Object>> lines = items(order1);
        assertEquals(2, lines.size());
        assertEquals("CUBE_CAKE - Matcha", lines.get(0).get("productName"));
        assertEquals(Database.UNKNOWN_PRODUCT, lines.get(1).get("productName"));
        assertEquals(20000L, lines.get(1).get("pricePerUnit"));
        assertEquals(1, scalar("SELECT COUNT(*) FROM order_items WHERE product_id IS NULL"));

        // The leftover line of the deleted order is gone
        assertEquals(0, scalar("SELECT COUNT(*) FROM order_items WHERE order_id = 3"));

        // Ids of deleted products are not handed out again
        Database.addProduct(new Product(ProductType.PUDDING, "Mango", 12000));
        assertEquals(6, product("Mango").getId());
    }

    @Test
    void moneyBecomesWholeRupiahIntegers() throws SQLException {
        createLegacyV0Database();
        // A discounted total with a fraction, as the double-based versions could store
        exec("INSERT INTO orders (id, total, order_date) VALUES (4, 285000.5, '2026-01-03 10:00:00')",
             "INSERT INTO order_items (order_id, product_id, quantity, price_per_unit) VALUES (4, 1, 19, 15000.0)",
             "UPDATE products SET price = 14999.6 WHERE id = 1");
        Database.initializeAt(dbFile);

        assertEquals(0, scalar("SELECT COUNT(*) FROM orders WHERE typeof(total) <> 'integer'"));
        assertEquals(0, scalar("SELECT COUNT(*) FROM order_items WHERE typeof(price_per_unit) <> 'integer'"));
        assertEquals(0, scalar("SELECT COUNT(*) FROM products WHERE typeof(price) <> 'integer'"));
        assertEquals(285001, scalar("SELECT total FROM orders WHERE id = 4"));
        assertEquals(15000, product("Matcha").getPrice());
        assertEquals(52000 + 22000 + 285001, Database.getTotalSales());
        // Row counts and ids survive
        assertEquals(3, scalar("SELECT COUNT(*) FROM orders"));
        assertEquals(4, scalar("SELECT COUNT(*) FROM order_items"));
    }

    @Test
    void savedOrderTotalIsTheDiscountedWholeRupiahTotal() throws SQLException {
        Database.initializeAt(dbFile);
        Database.addProduct(new Product(ProductType.CUBE_CAKE, "Big", 300_010));
        long id = sell(product("Big"), 1);
        assertEquals(300_010 - 15_001, scalar("SELECT total FROM orders WHERE id = " + id));
        assertEquals("integer", stringScalar("SELECT typeof(total) FROM orders WHERE id = " + id));
    }

    @Test
    void legacyOrderTimesAreReadAsUtc() throws SQLException {
        createLegacyV0Database();
        Database.initializeAt(dbFile);

        assertEquals("2026-01-01T10:00:00Z", stringScalar("SELECT order_date FROM orders WHERE id = 1"));
        Map<String, Object> order1 = Database.getOrderHistory().stream()
                .filter(o -> (long) o.get("orderId") == 1).findFirst().orElseThrow();
        Instant when = (Instant) order1.get("date");
        assertEquals(Instant.parse("2026-01-01T10:00:00Z"), when);
        // 10:00 UTC is 17:00 the same day in Jakarta
        assertEquals("2026-01-01T17:00", when.atZone(ZoneId.of("Asia/Jakarta")).toLocalDateTime().toString());
    }

    @Test
    void earlyMorningSaleBelongsToTheLocalDay() throws SQLException {
        Database.initializeAt(dbFile);
        Database.addProduct(new Product(ProductType.CUBE_CAKE, "Matcha", 15000));
        // 06:30 in Jakarta on 2 January is 23:30 UTC on 1 January
        Instant sale = Instant.parse("2026-01-01T23:30:00Z");
        Order order = new Order();
        order.addItem(product("Matcha"), 1);
        Database.saveOrder(order, Payment.ePayment(order.getTotal()), sale);

        assertEquals("2026-01-01T23:30:00Z", stringScalar("SELECT order_date FROM orders"));
        Instant stored = (Instant) Database.getOrderHistory().get(0).get("date");
        assertEquals(LocalDate.of(2026, 1, 2), stored.atZone(ZoneId.of("Asia/Jakarta")).toLocalDate());
    }

    @Test
    void numericLegacyTimesAreConverted() throws SQLException {
        createLegacyV0Database();
        exec("INSERT INTO orders (id, total, order_date) VALUES (7, 1000, 1767261600000)"); // ms, 2026-01-01T10:00Z
        Database.initializeAt(dbFile);
        assertEquals("2026-01-01T10:00:00Z", stringScalar("SELECT order_date FROM orders WHERE id = 7"));
    }

    @Test
    void unreadableOrderTimeStopsMigrationWithoutChanges() throws SQLException {
        createLegacyV0Database();
        exec("INSERT INTO orders (id, total, order_date) VALUES (8, 1000, 'yesterday')");
        SQLException e = assertThrows(SQLException.class, () -> Database.initializeAt(dbFile));
        assertTrue(e.getMessage().contains("#8"), e.getMessage());
        assertEquals(0, scalar("PRAGMA user_version"));
        assertEquals(1, scalar("SELECT COUNT(*) FROM orders WHERE order_date = 'yesterday'"));
    }

    @Test
    void legacyOrdersGetSubtotalAndDiscountButNoPayment() throws SQLException {
        createLegacyV0Database();
        // 20 x 15.000 = 300.000 with the 5% discount: total 285.000
        exec("INSERT INTO orders (id, total, order_date) VALUES (5, 285000, '2026-01-04 10:00:00')",
             "INSERT INTO order_items (order_id, product_id, quantity, price_per_unit) VALUES (5, 1, 20, 15000)");
        Database.initializeAt(dbFile);

        assertEquals(300000, scalar("SELECT subtotal FROM orders WHERE id = 5"));
        assertEquals(15000, scalar("SELECT discount FROM orders WHERE id = 5"));
        assertEquals(5, scalar("SELECT discount_percent FROM orders WHERE id = 5"));
        assertEquals(52000, scalar("SELECT subtotal FROM orders WHERE id = 1"));
        assertEquals(0, scalar("SELECT discount FROM orders WHERE id = 1"));
        assertEquals(0, scalar("SELECT COUNT(*) FROM orders WHERE payment_method IS NOT NULL"));

        Receipt receipt = Database.getReceipt(5).orElseThrow();
        assertNull(receipt.getPaymentMethod());
        assertEquals(285000, receipt.getTotal());
        assertEquals(15000, receipt.getDiscount());
    }

    @Test
    void migrationRunsOnlyOnce() throws SQLException {
        createLegacyV0Database();
        Database.initializeAt(dbFile);
        sell(product("Matcha"), 1);
        Database.initializeAt(dbFile);
        assertEquals(3, Database.getOrderHistory().size());
    }

    @Test
    void unknownLegacyLayoutIsLeftUntouched() throws SQLException {
        exec("CREATE TABLE products (id INTEGER PRIMARY KEY, name TEXT UNIQUE NOT NULL, price REAL NOT NULL)",
             "INSERT INTO products (name, price) VALUES ('Matcha', 15000)");
        assertThrows(SQLException.class, () -> Database.initializeAt(dbFile));
        assertEquals(0, scalar("PRAGMA user_version"));
        assertEquals(1, scalar("SELECT COUNT(*) FROM products WHERE name = 'Matcha'"));
    }

    @Test
    void newerSchemaIsRefused() throws SQLException {
        exec("PRAGMA user_version = " + (Database.SCHEMA_VERSION + 1));
        assertThrows(SQLException.class, () -> Database.initializeAt(dbFile));
    }

    // ---- products ----

    @Test
    void editingAProductKeepsItsSalesHistory() throws SQLException {
        Database.initializeAt(dbFile);
        Database.addProduct(new Product(ProductType.CUBE_CAKE, "Matcha", 15000));
        Product matcha = product("Matcha");
        sell(matcha, 2);

        Database.updateProduct(new Product(matcha.getId(), ProductType.CUBE_CAKE, "Matcha Latte", 18000));

        Product edited = product("Matcha Latte");
        assertEquals(matcha.getId(), edited.getId());
        assertEquals(18000, edited.getPrice(), 0.001);

        // History shows what was actually sold
        Map<String, Object> line = items(Database.getOrderHistory().get(0)).get(0);
        assertEquals("CUBE_CAKE - Matcha", line.get("productName"));
        assertEquals(15000L, line.get("pricePerUnit"));

        // Stats count it under the product's current name
        Map<String, Object> stat = Database.getProductSalesStats().get(0);
        assertEquals("Matcha Latte", stat.get("variant"));
        assertEquals(2, stat.get("quantity"));
        assertEquals(30000L, stat.get("total"));
    }

    @Test
    void renamingToATakenNameChangesNothing() throws SQLException {
        Database.initializeAt(dbFile);
        Database.addProduct(new Product(ProductType.CUBE_CAKE, "Matcha", 15000));
        Database.addProduct(new Product(ProductType.CUBE_CAKE, "Choco", 14000));
        Product choco = product("Choco");

        SQLException e = assertThrows(SQLException.class, () ->
                Database.updateProduct(new Product(choco.getId(), ProductType.CUBE_CAKE, "Matcha", 1)));
        assertTrue(e.getMessage().contains("already exists"), e.getMessage());

        assertEquals(2, Database.getAllProducts().size());
        assertEquals(14000, product("Choco").getPrice(), 0.001);
        assertEquals(15000, product("Matcha").getPrice(), 0.001);
    }

    @Test
    void removingAProductHidesItButKeepsSales() throws SQLException {
        Database.initializeAt(dbFile);
        Database.addProduct(new Product(ProductType.TART, "Lemon", 22000));
        Product lemon = product("Lemon");
        sell(lemon, 3);

        assertTrue(Database.removeProduct(lemon));
        assertTrue(Database.getAllProducts().isEmpty());
        assertFalse(Database.removeProduct(lemon));

        Map<String, Object> line = items(Database.getOrderHistory().get(0)).get(0);
        assertEquals("TART - Lemon", line.get("productName"));
        assertEquals(3, line.get("quantity"));
        assertEquals(1, Database.getProductSalesStats().size());

        // The name can be used again for a new product
        Database.addProduct(new Product(ProductType.TART, "Lemon", 25000));
        assertNotEquals(lemon.getId(), product("Lemon").getId());
    }

    // ---- orders ----

    @Test
    void orderAndLinesAreSavedTogether() throws SQLException {
        Database.initializeAt(dbFile);
        Database.addProduct(new Product(ProductType.CUBE_CAKE, "Matcha", 15000));
        Database.addProduct(new Product(ProductType.TART, "Lemon", 22000));
        Order order = new Order();
        order.addItem(product("Matcha"), 2);
        order.addItem(product("Lemon"), 1);

        long id = Database.saveOrder(order, Payment.cash(100_000, order.getTotal()));

        assertEquals(1, scalar("SELECT COUNT(*) FROM orders WHERE id = " + id));
        assertEquals(2, scalar("SELECT COUNT(*) FROM order_items WHERE order_id = " + id));
    }

    @Test
    void failedLineRollsBackTheWholeOrder() throws SQLException {
        Database.initializeAt(dbFile);
        Database.addProduct(new Product(ProductType.CUBE_CAKE, "Matcha", 15000));
        Order order = new Order();
        order.addItem(product("Matcha"), 1);
        // Points at a product that doesn't exist, so the foreign key rejects the line
        order.addItem(new Product(999, ProductType.TART, "Ghost", 1000), 1);

        assertThrows(SQLException.class, () -> Database.saveOrder(order, Payment.ePayment(order.getTotal())));

        assertEquals(0, scalar("SELECT COUNT(*) FROM orders"));
        assertEquals(0, scalar("SELECT COUNT(*) FROM order_items"));

        // The connection is usable again afterwards
        sell(product("Matcha"), 1);
        assertEquals(1, scalar("SELECT COUNT(*) FROM orders"));
    }

    @Test
    void emptyOrderIsRejected() throws SQLException {
        Database.initializeAt(dbFile);
        assertThrows(SQLException.class, () -> Database.saveOrder(new Order(), Payment.ePayment(0)));
        assertEquals(0, scalar("SELECT COUNT(*) FROM orders"));
    }

    @Test
    void voidedOrderStaysInHistoryButLeavesTheTotals() throws SQLException {
        Database.initializeAt(dbFile);
        Database.addProduct(new Product(ProductType.CUBE_CAKE, "Matcha", 15000));
        long keep = sell(product("Matcha"), 1);
        long voided = sell(product("Matcha"), 2);

        assertTrue(Database.voidOrder(voided, "  rang up twice ", Instant.parse("2026-02-01T05:00:00Z")));
        assertFalse(Database.voidOrder(voided, "again", Instant.now()));
        assertFalse(Database.voidOrder(999, "missing", Instant.now()));

        // Nothing is deleted
        assertEquals(2, scalar("SELECT COUNT(*) FROM orders"));
        assertEquals(1, scalar("SELECT COUNT(*) FROM order_items WHERE order_id = " + voided));
        assertEquals("rang up twice", stringScalar("SELECT void_reason FROM orders WHERE id = " + voided));
        assertEquals("2026-02-01T05:00:00Z", stringScalar("SELECT voided_at FROM orders WHERE id = " + voided));

        // History shows both, marked
        List<Map<String, Object>> history = Database.getOrderHistory();
        assertEquals(2, history.size());
        Map<String, Object> v = history.stream().filter(o -> (long) o.get("orderId") == voided).findFirst().orElseThrow();
        assertEquals(true, v.get("voided"));
        assertEquals("rang up twice", v.get("voidReason"));

        // Totals and stats count only the kept order
        assertEquals(15000, Database.getTotalSales());
        Map<String, Object> stat = Database.getProductSalesStats().get(0);
        assertEquals(1, stat.get("quantity"));
        assertEquals(15000L, stat.get("total"));
        assertTrue(Database.getReceipt(voided).isEmpty());
        assertTrue(Database.getReceipt(keep).isPresent());
    }

    @Test
    void voidNeedsAReason() throws SQLException {
        Database.initializeAt(dbFile);
        Database.addProduct(new Product(ProductType.CUBE_CAKE, "Matcha", 15000));
        long id = sell(product("Matcha"), 1);
        assertThrows(SQLException.class, () -> Database.voidOrder(id, " ", Instant.now()));
        assertEquals(15000, Database.getTotalSales());
    }

    @Test
    void managerPin() throws SQLException {
        Database.initializeAt(dbFile);
        assertFalse(ManagerPin.isSet());
        assertFalse(ManagerPin.verify("1234"));

        assertThrows(IllegalArgumentException.class, () -> ManagerPin.change(null, "12"));
        assertThrows(IllegalArgumentException.class, () -> ManagerPin.change(null, "12ab"));
        ManagerPin.change(null, "1234");
        assertTrue(ManagerPin.isSet());
        assertTrue(ManagerPin.verify("1234"));
        assertFalse(ManagerPin.verify("4321"));
        // Only a hash is stored
        assertFalse(stringScalar("SELECT value FROM settings WHERE key = 'manager_pin'").contains("1234"));

        // Changing needs the current PIN
        assertThrows(IllegalArgumentException.class, () -> ManagerPin.change("0000", "5678"));
        ManagerPin.change("1234", "567890");
        assertTrue(ManagerPin.verify("567890"));
        assertFalse(ManagerPin.verify("1234"));
    }

    // ---- payment details and receipts ----

    private Order bigOrder() throws SQLException {
        Database.addProduct(new Product(ProductType.CUBE_CAKE, "Matcha", 100_000));
        Database.addProduct(new Product(ProductType.TART, "Lemon", 50_000));
        Order order = new Order();
        order.addItem(product("Matcha"), 2);  // 200.000
        order.addItem(product("Lemon"), 2);   // 100.000 -> subtotal 300.000, 5% off, total 285.000
        return order;
    }

    @Test
    void cashPaymentIsSavedWithTheOrder() throws SQLException {
        Database.initializeAt(dbFile);
        Order order = bigOrder();
        long id = Database.saveOrder(order, Payment.cash(300_000, order.getTotal()));

        assertEquals("CASH", stringScalar("SELECT payment_method FROM orders WHERE id = " + id));
        assertEquals(300_000, scalar("SELECT cash_received FROM orders WHERE id = " + id));
        assertEquals(15_000, scalar("SELECT change_given FROM orders WHERE id = " + id));
        assertEquals(300_000, scalar("SELECT subtotal FROM orders WHERE id = " + id));
        assertEquals(15_000, scalar("SELECT discount FROM orders WHERE id = " + id));
        assertEquals(5, scalar("SELECT discount_percent FROM orders WHERE id = " + id));
        assertEquals(285_000, scalar("SELECT total FROM orders WHERE id = " + id));

        Map<String, Object> saved = Database.getOrderHistory().get(0);
        assertEquals(PaymentMethod.CASH, saved.get("paymentMethod"));
        assertEquals(300_000L, saved.get("cashReceived"));
        assertEquals(15_000L, saved.get("change"));
    }

    @Test
    void paymentThatDoesNotMatchTheTotalIsRejected() throws SQLException {
        Database.initializeAt(dbFile);
        Order order = bigOrder();
        assertThrows(SQLException.class, () ->
                Database.saveOrder(order, new Payment(PaymentMethod.CASH, 300_000, 0)));
        assertEquals(0, scalar("SELECT COUNT(*) FROM orders"));
    }

    @Test
    void reprintedReceiptMatchesTheSale() throws SQLException {
        Database.initializeAt(dbFile);
        Order order = bigOrder();
        Payment payment = Payment.cash(290_000, order.getTotal());
        Instant when = Instant.parse("2026-06-01T03:00:00Z");
        long id = Database.saveOrder(order, payment, when);

        Receipt atSale = Receipt.forSale(id, when, order, payment);
        Receipt reprint = Database.getReceipt(id).orElseThrow();

        assertEquals(atSale.getOrderId(), reprint.getOrderId());
        assertEquals(atSale.getOrderTime(), reprint.getOrderTime());
        assertEquals(atSale.getLines(), reprint.getLines());
        assertEquals(atSale.getSubtotal(), reprint.getSubtotal());
        assertEquals(atSale.getDiscount(), reprint.getDiscount());
        assertEquals(atSale.getDiscountPercent(), reprint.getDiscountPercent());
        assertEquals(atSale.getTotal(), reprint.getTotal());
        assertEquals(PaymentMethod.CASH, reprint.getPaymentMethod());
        assertEquals(290_000L, reprint.getAmountReceived());
        assertEquals(5_000L, reprint.getChange());
        assertTrue(Database.getReceipt(id + 1).isEmpty());
    }

    @Test
    void productStatsAreNetOfOrderDiscount() throws SQLException {
        Database.initializeAt(dbFile);
        Database.saveOrder(bigOrder(), Payment.ePayment(285_000));

        Map<String, Long> totals = new java.util.HashMap<>();
        for (Map<String, Object> stat : Database.getProductSalesStats()) {
            totals.put((String) stat.get("variant"), (Long) stat.get("total"));
        }
        // 5% off each line: 200.000 -> 190.000, 100.000 -> 95.000
        assertEquals(190_000L, totals.get("Matcha"));
        assertEquals(95_000L, totals.get("Lemon"));
        assertEquals(Database.getTotalSales(), totals.values().stream().mapToLong(Long::longValue).sum());
    }

    // ---- errors are reported, not hidden ----

    @Test
    void unreadableProductsAreAnErrorNotAnEmptyList() throws SQLException {
        Database.initializeAt(dbFile);
        Database.addProduct(new Product(ProductType.CUBE_CAKE, "Matcha", 15000));
        exec("DROP TABLE products");
        assertThrows(SQLException.class, Database::getAllProducts);
    }

    @Test
    void productWithUnknownTypeIsSkippedNotFatal() throws SQLException {
        Database.initializeAt(dbFile);
        Database.addProduct(new Product(ProductType.CUBE_CAKE, "Matcha", 15000));
        exec("INSERT INTO products (type, variant, price, active) VALUES ('CROISSANT', 'Plain', 9000, 1)");
        assertEquals(List.of("Matcha"), Database.getAllProducts().stream().map(Product::getVariant).toList());
    }
}
