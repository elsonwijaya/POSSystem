package database;

import javafx.model.Product;
import javafx.model.Order;
import javafx.model.Payment;
import javafx.model.PaymentMethod;
import javafx.model.ProductType;
import javafx.model.Receipt;

import java.io.*;
import java.nio.file.*;
import java.sql.*;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;

// Handles all database operations and initialisation
public class Database {
    private static final Logger LOG = Logger.getLogger(Database.class.getName());
    private static Connection connection;
    private static String databaseUrl;

    private Database() {}

    public static void initialize() throws SQLException {
        try {
            setupDatabasePath();
            connection = getConnection();
            setup();
        } catch (Exception e) {
            LOG.log(Level.SEVERE, "Database initialization failed", e);
            throw new SQLException("Failed to initialize database: " + e.getMessage(), e);
        }
    }

    private static void setupDatabasePath() throws IOException, SQLException {
        try {
            // Define AppData path
            String appDataPath = System.getenv("APPDATA") + File.separator + "POSSystem";
            File appDataDir = new File(appDataPath);
            LOG.info("AppData directory exists: " + appDataDir.exists());
            LOG.info("AppData directory is writable: " + appDataDir.canWrite());
            Path dbDirectory = Paths.get(appDataPath);
            Path dbPath = dbDirectory.resolve("app_database.db");

            LOG.info("Setting up database...");
            LOG.info("AppData path: " + appDataPath);
            LOG.info("Database path: " + dbPath);
            LOG.info("Full database path: " + dbPath.toAbsolutePath().toString());

            // Create directory if it doesn't exist
            if (!Files.exists(dbDirectory)) {
                LOG.info("Creating database directory...");
                Files.createDirectories(dbDirectory);
            }

            // Check if database exists in AppData
            if (!Files.exists(dbPath)) {
                LOG.info("Database not found in AppData, copying from resources...");

                // Copy from resources if it doesn't exist
                try (InputStream is = Database.class.getResourceAsStream("/db/app_database.db")) {
                    if (is != null) {
                        Files.copy(is, dbPath, StandardCopyOption.REPLACE_EXISTING);
                        LOG.info("Database copied successfully to: " + dbPath);
                    } else {
                        LOG.info("No template database found in resources, creating new one...");
                        // Create an empty database file
                        Files.createFile(dbPath);
                        // Set the database URL and initialize it
                        databaseUrl = "jdbc:sqlite:" + dbPath.toString();
                        Connection conn = getConnection();
                        setup();  // This will create all necessary tables
                        LOG.info("Created and initialized new database file at: " + dbPath);
                        return; // Exit after creating new database
                    }
                }
            }

            // Set the database URL to the AppData location
            databaseUrl = "jdbc:sqlite:" + dbPath.toString();
            LOG.info("Database URL set to: " + databaseUrl);

        } catch (Exception e) {
            LOG.log(Level.SEVERE, "Error setting up database path", e);
            throw e; // Rethrow to handle in initialize()
        }
    }

    public static Connection getConnection() throws SQLException {
        if (connection == null || connection.isClosed()) {
            // Foreign keys are per connection in SQLite. Order lines are removed with their order,
            // and a product row that order lines point to can't be deleted.
            Properties props = new Properties();
            props.setProperty("foreign_keys", "true");
            connection = DriverManager.getConnection(databaseUrl, props);
        }
        return connection;
    }

    /** Opens the database file at the given path, creating and migrating it as needed. Used by tests. */
    public static void initializeAt(Path dbFile) throws SQLException {
        databaseUrl = "jdbc:sqlite:" + dbFile.toAbsolutePath();
        connection = null;
        setup();
    }

    /** Current schema version, stored in PRAGMA user_version. 0 is every database made before migrations existed. */
    public static final int SCHEMA_VERSION = 5;

    public static void setup() throws SQLException {
        try (Connection conn = getConnection()) {
            migrate(conn);
            LOG.info("Database setup complete. Schema version " + SCHEMA_VERSION + ".");
        } catch (SQLException e) {
            throw new SQLException("Error during database setup: " + e.getMessage(), e);
        }
    }

    private static int userVersion(Connection conn) throws SQLException {
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("PRAGMA user_version")) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    private static boolean tableExists(Connection conn, String table) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?")) {
            ps.setString(1, table);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static List<String> columns(Connection conn, String table) throws SQLException {
        List<String> cols = new ArrayList<>();
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("PRAGMA table_info(" + table + ")")) {
            while (rs.next()) {
                cols.add(rs.getString("name"));
            }
        }
        return cols;
    }

    private static long sequence(Connection conn, String table) throws SQLException {
        if (!tableExists(conn, "sqlite_sequence")) return 0;
        try (PreparedStatement ps = conn.prepareStatement("SELECT seq FROM sqlite_sequence WHERE name = ?")) {
            ps.setString(1, table);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        }
    }

    /** Keeps AUTOINCREMENT from handing out an id that was used before the table was rebuilt. */
    private static void restoreSequence(Connection conn, String table, long seq) throws SQLException {
        if (seq <= 0) return;
        try (PreparedStatement update = conn.prepareStatement(
                "UPDATE sqlite_sequence SET seq = MAX(seq, ?) WHERE name = ?")) {
            update.setLong(1, seq);
            update.setString(2, table);
            if (update.executeUpdate() == 0) {
                try (PreparedStatement insert = conn.prepareStatement(
                        "INSERT INTO sqlite_sequence (name, seq) VALUES (?, ?)")) {
                    insert.setString(1, table);
                    insert.setLong(2, seq);
                    insert.executeUpdate();
                }
            }
        }
    }

    private static final String CREATE_PRODUCTS_V1 = """
        CREATE TABLE products (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            type TEXT NOT NULL,
            variant TEXT NOT NULL,
            price REAL NOT NULL,
            active INTEGER NOT NULL DEFAULT 1  -- 0 = removed; kept so past sales still point at it
        )
        """;

    // Only one active product per name; a removed product's name can be reused
    private static final String CREATE_PRODUCTS_NAME_INDEX_V1 =
            "CREATE UNIQUE INDEX idx_products_active_name ON products (type, variant) WHERE active = 1";

    private static final String CREATE_ORDERS_V1 = """
        CREATE TABLE orders (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            total REAL NOT NULL,
            order_date TIMESTAMP DEFAULT CURRENT_TIMESTAMP
        )
        """;

    // Each line keeps the product name and price at the time of sale, so history doesn't depend
    // on the product still existing. No cascade from products: removing a product never touches sales.
    private static final String CREATE_ORDER_ITEMS_V1 = """
        CREATE TABLE order_items (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            order_id INTEGER NOT NULL REFERENCES orders(id) ON DELETE CASCADE,
            product_id INTEGER REFERENCES products(id),  -- NULL if the product was lost by an older version
            product_type TEXT NOT NULL,
            product_variant TEXT NOT NULL,
            quantity INTEGER NOT NULL,
            price_per_unit REAL NOT NULL
        )
        """;

    private static final String CREATE_ORDER_ITEMS_INDEX_V1 =
            "CREATE INDEX idx_order_items_order ON order_items (order_id)";

    /** Shown for order lines whose product was deleted by a version before 1 of the schema. */
    public static final String UNKNOWN_PRODUCT = "Unknown product";

    /**
     * Brings the database up to {@link #SCHEMA_VERSION}. Each step runs in one transaction, so a failure
     * leaves the file exactly as it was.
     */
    static void migrate(Connection conn) throws SQLException {
        int version = userVersion(conn);
        if (version > SCHEMA_VERSION) {
            throw new SQLException("Database was created by a newer version of the app (schema "
                    + version + "). Please install the latest version.");
        }
        if (version == SCHEMA_VERSION) return;

        // Tables are rebuilt below; foreign keys must be off for that and can only change outside a transaction
        try (Statement st = conn.createStatement()) {
            st.execute("PRAGMA foreign_keys = OFF");
        }
        conn.setAutoCommit(false);
        try (Statement st = conn.createStatement()) {
            // A new database is created at version 1 and then goes through the same steps as an old one
            if (version < 1) {
                if (!tableExists(conn, "products")) {
                    createFreshV1(st, conn);
                } else {
                    migrateV0ToV1(st, conn);
                }
            }
            if (version < 2) {
                migrateV1ToV2(st, conn);
            }
            if (version < 3) {
                migrateV2ToV3(st, conn);
            }
            if (version < 4) {
                migrateV3ToV4(st);
            }
            if (version < 5) {
                migrateV4ToV5(st);
            }

            try (ResultSet rs = st.executeQuery("PRAGMA foreign_key_check")) {
                if (rs.next()) {
                    throw new SQLException("Migration left broken references in table " + rs.getString(1));
                }
            }
            st.execute("PRAGMA user_version = " + SCHEMA_VERSION);
            conn.commit();
            LOG.info("Database migrated from schema " + version + " to " + SCHEMA_VERSION);
        } catch (SQLException | RuntimeException e) {
            conn.rollback();
            throw e;
        } finally {
            conn.setAutoCommit(true);
            try (Statement st = conn.createStatement()) {
                st.execute("PRAGMA foreign_keys = ON");
            }
        }
    }

    private static void createFreshV1(Statement st, Connection conn) throws SQLException {
        st.execute(CREATE_PRODUCTS_V1);
        st.execute(CREATE_PRODUCTS_NAME_INDEX_V1);
        if (!tableExists(conn, "orders")) {
            st.execute(CREATE_ORDERS_V1);
        }
        if (tableExists(conn, "order_items")) {
            throw new SQLException("Found order lines but no products table; not touching this database.");
        }
        st.execute(CREATE_ORDER_ITEMS_V1);
        st.execute(CREATE_ORDER_ITEMS_INDEX_V1);
    }

    /**
     * Version 0 is the original schema: products with UNIQUE(type, variant), and order_items holding only
     * product_id with ON DELETE CASCADE. Editing a product used to delete and re-insert it, so some order
     * lines point at product ids that no longer exist.
     */
    private static void migrateV0ToV1(Statement st, Connection conn) throws SQLException {
        List<String> productCols = columns(conn, "products");
        if (!productCols.containsAll(List.of("id", "type", "variant", "price"))) {
            throw new SQLException("Products table has an unexpected layout " + productCols
                    + "; not migrating. The database file was left unchanged.");
        }
        if (!tableExists(conn, "orders")) {
            st.execute(CREATE_ORDERS_V1);
        }

        // Products: same rows and ids, plus the active flag, minus the table-wide UNIQUE
        long productSeq = sequence(conn, "products");
        st.execute(CREATE_PRODUCTS_V1.replace("CREATE TABLE products", "CREATE TABLE products_v1"));
        st.execute("INSERT INTO products_v1 (id, type, variant, price, active) "
                + "SELECT id, type, variant, price, 1 FROM products");
        st.execute("DROP TABLE products");
        st.execute("ALTER TABLE products_v1 RENAME TO products");
        st.execute(CREATE_PRODUCTS_NAME_INDEX_V1);
        restoreSequence(conn, "products", productSeq);

        // Order lines: copy the product name from the product it points to. Lines whose product is gone
        // keep their quantity and price and get a placeholder name. Lines of orders that were deleted
        // (the cascade never ran, foreign keys were off) are dropped, as the delete intended.
        st.execute(CREATE_ORDER_ITEMS_V1.replace("CREATE TABLE order_items", "CREATE TABLE order_items_v1"));
        if (tableExists(conn, "order_items")) {
            List<String> itemCols = columns(conn, "order_items");
            if (!itemCols.containsAll(List.of("id", "order_id", "product_id", "quantity", "price_per_unit"))) {
                throw new SQLException("Order items table has an unexpected layout " + itemCols
                        + "; not migrating. The database file was left unchanged.");
            }
            long itemSeq = sequence(conn, "order_items");
            st.execute("""
                INSERT INTO order_items_v1
                    (id, order_id, product_id, product_type, product_variant, quantity, price_per_unit)
                SELECT oi.id, oi.order_id, p.id,
                       COALESCE(p.type, ''), COALESCE(p.variant, '%s'),
                       oi.quantity, oi.price_per_unit
                FROM order_items oi
                LEFT JOIN products p ON p.id = oi.product_id
                WHERE oi.order_id IN (SELECT id FROM orders)
                """.formatted(UNKNOWN_PRODUCT));
            st.execute("DROP TABLE order_items");
            st.execute("ALTER TABLE order_items_v1 RENAME TO order_items");
            restoreSequence(conn, "order_items", itemSeq);
        } else {
            st.execute("ALTER TABLE order_items_v1 RENAME TO order_items");
        }
        st.execute(CREATE_ORDER_ITEMS_INDEX_V1);
    }

    // Version 2: money is whole rupiah stored as INTEGER instead of REAL
    private static final String CREATE_PRODUCTS_V2 = CREATE_PRODUCTS_V1.replace("price REAL", "price INTEGER");
    private static final String CREATE_ORDERS_V2 = CREATE_ORDERS_V1.replace("total REAL", "total INTEGER");
    private static final String CREATE_ORDER_ITEMS_V2 =
            CREATE_ORDER_ITEMS_V1.replace("price_per_unit REAL", "price_per_unit INTEGER");

    /**
     * Rebuilds the money columns as INTEGER. Amounts are rounded half away from zero to whole rupiah;
     * they were whole already except for totals after a discount, which could carry a fraction.
     * Ids, AUTOINCREMENT counters and every other value are kept as they are.
     */
    private static void migrateV1ToV2(Statement st, Connection conn) throws SQLException {
        rebuild(st, conn, "products", CREATE_PRODUCTS_V2,
                "id, type, variant, price, active",
                "id, type, variant, CAST(ROUND(price) AS INTEGER), active");
        st.execute(CREATE_PRODUCTS_NAME_INDEX_V1);
        rebuild(st, conn, "orders", CREATE_ORDERS_V2,
                "id, total, order_date",
                "id, CAST(ROUND(total) AS INTEGER), order_date");
        rebuild(st, conn, "order_items", CREATE_ORDER_ITEMS_V2,
                "id, order_id, product_id, product_type, product_variant, quantity, price_per_unit",
                "id, order_id, product_id, product_type, product_variant, quantity, CAST(ROUND(price_per_unit) AS INTEGER)");
        st.execute(CREATE_ORDER_ITEMS_INDEX_V1);
    }

    /**
     * Replaces a table with a new definition, copying every row: the usual SQLite way to change column
     * types. Indexes on the old table are dropped with it and must be created again by the caller.
     * Foreign keys must be off and a transaction open.
     */
    static void rebuild(Statement st, Connection conn, String table, String createSql,
                        String columns, String selectExpressions) throws SQLException {
        long seq = sequence(conn, table);
        long before = count(st, table);
        String temp = table + "_new";
        st.execute(createSql.replaceFirst("CREATE TABLE " + table + "\\b", "CREATE TABLE " + temp));
        st.execute("INSERT INTO " + temp + " (" + columns + ") SELECT " + selectExpressions + " FROM " + table);
        if (count(st, temp) != before) {
            throw new SQLException("Copying " + table + " lost rows; not migrating.");
        }
        st.execute("DROP TABLE " + table);
        st.execute("ALTER TABLE " + temp + " RENAME TO " + table);
        restoreSequence(conn, table, seq);
    }

    private static long count(Statement st, String table) throws SQLException {
        try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM " + table)) {
            return rs.next() ? rs.getLong(1) : 0;
        }
    }

    // Version 3: order time is an explicit UTC instant in ISO 8601, e.g. 2026-12-19T04:30:00Z
    private static final String CREATE_ORDERS_V3 = """
        CREATE TABLE orders (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            total INTEGER NOT NULL,
            order_date TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ', 'now'))  -- UTC
        )
        """;

    /** Formats instants the way order_date stores them: UTC, whole seconds, so text order is time order. */
    static final DateTimeFormatter UTC_TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'").withZone(ZoneOffset.UTC);

    /**
     * Older versions stored SQLite's CURRENT_TIMESTAMP: UTC, but as "2026-12-19 04:30:00" with no zone,
     * which was then read back as local time. Those values are UTC and are converted as such. A value
     * stored as a number (milliseconds since 1970, as the JDBC driver writes) is converted too. Anything
     * else stops the migration, leaving the file as it was.
     */
    private static void migrateV2ToV3(Statement st, Connection conn) throws SQLException {
        String converted = """
            CASE
                WHEN typeof(order_date) IN ('integer', 'real') AND order_date > 100000000000
                    THEN strftime('%Y-%m-%dT%H:%M:%SZ', order_date / 1000, 'unixepoch')
                WHEN typeof(order_date) IN ('integer', 'real')
                    THEN strftime('%Y-%m-%dT%H:%M:%SZ', order_date, 'unixepoch')
                ELSE strftime('%Y-%m-%dT%H:%M:%SZ', order_date)
            END""";
        try (ResultSet rs = st.executeQuery("SELECT id, order_date FROM orders WHERE (" + converted + ") IS NULL LIMIT 1")) {
            if (rs.next()) {
                throw new SQLException("Order #" + rs.getLong(1) + " has a date that can't be read ("
                        + rs.getString(2) + "); not migrating. The database file was left unchanged.");
            }
        }
        rebuild(st, conn, "orders", CREATE_ORDERS_V3, "id, total, order_date", "id, total, " + converted);
        st.execute("CREATE INDEX idx_orders_date ON orders (order_date)");
    }

    /**
     * Version 4: each order keeps its subtotal, discount and how it was paid. For older orders the subtotal
     * is rebuilt from their lines and the discount is subtotal minus total; how they were paid was never
     * recorded, so payment_method, cash_received and change_given stay NULL ("not recorded").
     */
    private static void migrateV3ToV4(Statement st) throws SQLException {
        st.execute("ALTER TABLE orders ADD COLUMN subtotal INTEGER");
        st.execute("ALTER TABLE orders ADD COLUMN discount INTEGER NOT NULL DEFAULT 0");
        st.execute("ALTER TABLE orders ADD COLUMN discount_percent INTEGER NOT NULL DEFAULT 0");
        st.execute("ALTER TABLE orders ADD COLUMN payment_method TEXT");  // CASH, E_PAYMENT; NULL = not recorded
        st.execute("ALTER TABLE orders ADD COLUMN cash_received INTEGER");
        st.execute("ALTER TABLE orders ADD COLUMN change_given INTEGER");
        st.execute("""
            UPDATE orders SET subtotal = COALESCE(
                (SELECT SUM(oi.quantity * oi.price_per_unit) FROM order_items oi WHERE oi.order_id = orders.id),
                total)
            """);
        st.execute("UPDATE orders SET subtotal = total WHERE subtotal < total");
        st.execute("UPDATE orders SET discount = subtotal - total");
        st.execute("""
            UPDATE orders SET discount_percent = CAST(ROUND(discount * 100.0 / subtotal) AS INTEGER)
            WHERE discount > 0 AND subtotal > 0
            """);
    }

    /**
     * Version 5: orders are voided, never deleted, and a settings table holds the manager PIN (and later
     * other preferences). A voided order keeps all its lines but no longer counts in any total.
     */
    private static void migrateV4ToV5(Statement st) throws SQLException {
        st.execute("ALTER TABLE orders ADD COLUMN voided_at TEXT");   // UTC, like order_date; NULL = not voided
        st.execute("ALTER TABLE orders ADD COLUMN void_reason TEXT");
        st.execute("""
            CREATE TABLE IF NOT EXISTS settings (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
            )
            """);
    }

    public static Optional<String> getSetting(String key) throws SQLException {
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT value FROM settings WHERE key = ?")) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(rs.getString(1)) : Optional.empty();
            }
        }
    }

    public static void putSetting(String key, String value) throws SQLException {
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "INSERT INTO settings (key, value) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value")) {
            ps.setString(1, key);
            ps.setString(2, value);
            ps.executeUpdate();
        }
    }

    public static void addProduct(Product product) throws SQLException {
        String sql = "INSERT INTO products (type, variant, price, active) VALUES (?, ?, ?, 1)";

        try (Connection connection = getConnection();
             PreparedStatement pstmt = connection.prepareStatement(sql)) {
            pstmt.setString(1, product.getType().name());
            pstmt.setString(2, product.getVariant());
            pstmt.setLong(3, product.getPrice());
            pstmt.executeUpdate();
        } catch (SQLException e) {
            throw friendlyProductError(e, product);
        }
    }

    /**
     * Changes a product in place. Its id stays the same, so it keeps its sales history, and past order
     * lines keep the name and price they were sold at. If the update fails (for example the new name is
     * taken) nothing changes.
     */
    public static void updateProduct(Product product) throws SQLException {
        if (product.getId() <= 0) {
            throw new SQLException("Product has no id; reload the product list and try again.");
        }
        String sql = "UPDATE products SET type = ?, variant = ?, price = ? WHERE id = ? AND active = 1";

        try (Connection conn = getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, product.getType().name());
            pstmt.setString(2, product.getVariant());
            pstmt.setLong(3, product.getPrice());
            pstmt.setLong(4, product.getId());
            if (pstmt.executeUpdate() == 0) {
                throw new SQLException("Product no longer exists; reload the product list and try again.");
            }
        } catch (SQLException e) {
            throw friendlyProductError(e, product);
        }
    }

    private static SQLException friendlyProductError(SQLException e, Product product) {
        String msg = e.getMessage();
        if (msg != null && msg.contains("UNIQUE")) {
            return new SQLException("A product named \"" + product.getType().getDisplayName() + " - "
                    + product.getVariant() + "\" already exists.", e);
        }
        return e;
    }

    /**
     * Hides a product from the product lists. The row stays so that past sales still point at it.
     */
    public static boolean removeProduct(Product product) throws SQLException {
        String sql = "UPDATE products SET active = 0 WHERE id = ? AND active = 1";

        try (Connection conn = getConnection();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setLong(1, product.getId());
            return pstmt.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new SQLException("Failed to remove product: " + e.getMessage(), e);
        }
    }

    /**
     * All active products. Throws instead of returning an empty list on failure, so the till never shows
     * "no products" when the database is actually unreadable.
     */
    public static List<Product> getAllProducts() throws SQLException {
        List<Product> products = new ArrayList<>();
        String sql = "SELECT id, type, variant, price FROM products WHERE active = 1 ORDER BY type, variant";

        try (Connection connection = getConnection();
             Statement stmt = connection.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {

            while (rs.next()) {
                ProductType type;
                try {
                    type = ProductType.valueOf(rs.getString("type"));
                } catch (IllegalArgumentException | NullPointerException e) {
                    LOG.warning("Skipping product " + rs.getLong("id") + " with unknown type " + rs.getString("type"));
                    continue;
                }
                products.add(new Product(rs.getLong("id"), type, rs.getString("variant"), rs.getLong("price")));
            }
        } catch (SQLException e) {
            throw new SQLException("Could not load products: " + e.getMessage(), e);
        }
        return products;
    }

    /**
     * Saves the order and all its lines in one transaction: either everything is stored or nothing is.
     * Each line records the product name and the price it was sold at.
     *
     * @return the new order's id
     */
    public static long saveOrder(Order order, Payment payment) throws SQLException {
        return saveOrder(order, payment, Instant.now());
    }

    /** Saves the order, with how it was paid, as made at the given moment. */
    public static long saveOrder(Order order, Payment payment, Instant when) throws SQLException {
        if (order.getItems().isEmpty()) {
            throw new SQLException("Order has no items.");
        }
        long total = order.getTotal();
        if (payment.received() - payment.change() != total) {
            throw new SQLException("Payment doesn't match the order total: received " + payment.received()
                    + ", change " + payment.change() + ", total " + total + ".");
        }
        String orderSql = """
            INSERT INTO orders (total, order_date, subtotal, discount, discount_percent,
                                payment_method, cash_received, change_given)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """;
        String itemSql = """
            INSERT INTO order_items (order_id, product_id, product_type, product_variant, quantity, price_per_unit)
            VALUES (?, ?, ?, ?, ?, ?)
            """;

        try (Connection conn = getConnection()) {
            conn.setAutoCommit(false);
            try {
                long orderId;
                try (PreparedStatement pstmt = conn.prepareStatement(orderSql, Statement.RETURN_GENERATED_KEYS)) {
                    pstmt.setLong(1, total);
                    pstmt.setString(2, UTC_TIMESTAMP.format(when));
                    pstmt.setLong(3, order.getSubtotal());
                    pstmt.setLong(4, order.getDiscount());
                    pstmt.setInt(5, order.getDiscountPercent());
                    pstmt.setString(6, payment.method().name());
                    pstmt.setLong(7, payment.received());
                    pstmt.setLong(8, payment.change());
                    if (pstmt.executeUpdate() != 1) {
                        throw new SQLException("Creating order failed, no rows affected.");
                    }
                    try (ResultSet keys = pstmt.getGeneratedKeys()) {
                        if (!keys.next()) {
                            throw new SQLException("Creating order failed, no ID obtained.");
                        }
                        orderId = keys.getLong(1);
                    }
                }

                try (PreparedStatement pstmt = conn.prepareStatement(itemSql)) {
                    for (Map.Entry<Product, Integer> entry : order.getItems().entrySet()) {
                        Product product = entry.getKey();
                        pstmt.setLong(1, orderId);
                        if (product.getId() > 0) {
                            pstmt.setLong(2, product.getId());
                        } else {
                            pstmt.setNull(2, Types.INTEGER);
                        }
                        pstmt.setString(3, product.getType().name());
                        pstmt.setString(4, product.getVariant());
                        pstmt.setInt(5, entry.getValue());
                        pstmt.setLong(6, product.getPrice());
                        if (pstmt.executeUpdate() != 1) {
                            throw new SQLException("Saving order line for " + product + " failed, no rows affected.");
                        }
                    }
                }

                conn.commit();
                return orderId;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        }
    }

    /**
     * Voids an order: it stays in history, marked, with the reason and time, but no longer counts in sales
     * or stats. Check the manager PIN before calling this.
     *
     * @return false if the order doesn't exist or was already voided
     */
    public static boolean voidOrder(long orderId, String reason, Instant when) throws SQLException {
        if (reason == null || reason.isBlank()) {
            throw new SQLException("A reason is needed to void an order.");
        }
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "UPDATE orders SET voided_at = ?, void_reason = ? WHERE id = ? AND voided_at IS NULL")) {
            ps.setString(1, UTC_TIMESTAMP.format(when));
            ps.setString(2, reason.strip());
            ps.setLong(3, orderId);
            return ps.executeUpdate() == 1;
        }
    }

    public static long getTotalSales() throws SQLException {
        String sql = "SELECT SUM(total) as total_sales FROM orders WHERE voided_at IS NULL";

        try (Connection conn = getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            if (rs.next()) {
                return rs.getLong("total_sales");
            }
            return 0;
        }
    }

    // Method to retrieve order history. Uses the name stored on each line, so it doesn't matter whether
    // the product was edited or removed since.
    public static List<Map<String, Object>> getOrderHistory() throws SQLException {
        List<Map<String, Object>> orderHistory = new ArrayList<>();

        String sql = """
    SELECT o.id, o.total, o.order_date, o.subtotal, o.discount, o.discount_percent,
           o.payment_method, o.cash_received, o.change_given, o.voided_at, o.void_reason,
           oi.quantity, oi.price_per_unit,
           oi.product_type, oi.product_variant
    FROM orders o
    LEFT JOIN order_items oi ON o.id = oi.order_id
    ORDER BY o.id DESC, oi.id  -- newest first; ids only ever go up
    """;

        try (Connection conn = getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {

            long currentOrderId = -1;
            List<Map<String, Object>> currentItems = null;

            while (rs.next()) {
                long orderId = rs.getLong("id");

                if (orderId != currentOrderId) {
                    Map<String, Object> currentOrder = new HashMap<>();
                    currentItems = new ArrayList<>();
                    currentOrder.put("orderId", orderId);
                    currentOrder.put("total", rs.getLong("total"));
                    currentOrder.put("date", Instant.parse(rs.getString("order_date"))); // UTC; convert for display
                    currentOrder.put("subtotal", rs.getLong("subtotal"));
                    currentOrder.put("discount", rs.getLong("discount"));
                    currentOrder.put("discountPercent", rs.getInt("discount_percent"));
                    currentOrder.put("paymentMethod", paymentMethod(rs.getString("payment_method")));
                    currentOrder.put("cashReceived", nullableLong(rs, "cash_received"));
                    currentOrder.put("change", nullableLong(rs, "change_given"));
                    String voidedAt = rs.getString("voided_at");
                    currentOrder.put("voided", voidedAt != null);
                    currentOrder.put("voidedAt", voidedAt == null ? null : Instant.parse(voidedAt));
                    currentOrder.put("voidReason", rs.getString("void_reason"));
                    currentOrder.put("items", currentItems);
                    orderHistory.add(currentOrder);
                    currentOrderId = orderId;
                }

                String productVariant = rs.getString("product_variant");
                if (productVariant == null) {
                    continue; // order without lines
                }
                Map<String, Object> item = new HashMap<>();
                String productType = rs.getString("product_type");
                // Format product display: "Type - Variant"
                item.put("productName", productType == null || productType.isEmpty()
                        ? productVariant
                        : productType + " - " + productVariant);
                item.put("quantity", rs.getInt("quantity"));
                item.put("pricePerUnit", rs.getLong("price_per_unit"));
                currentItems.add(item);
            }
        }

        return orderHistory;
    }

    /**
     * Quantity and sales per product. Sales of a product that was renamed since are counted under its
     * current name; lines whose product is gone are grouped by the name stored on the line. Active
     * products with no sales are listed with zero.
     */
    public static List<Map<String, Object>> getProductSalesStats() throws SQLException {
        String sql = """
        SELECT MAX(type) AS type, MAX(variant) AS variant,
               SUM(quantity) AS total_quantity, CAST(ROUND(SUM(sales)) AS INTEGER) AS total_sales
        FROM (
            SELECT CASE WHEN p.id IS NULL THEN 'n:' || oi.product_type || '|' || oi.product_variant
                        ELSE 'p:' || p.id END AS grp,
                   COALESCE(p.type, oi.product_type) AS type,
                   COALESCE(p.variant, oi.product_variant) AS variant,
                   oi.quantity AS quantity,
                   -- The line's share of the order after its discount
                   CASE WHEN o.subtotal > 0 THEN oi.quantity * oi.price_per_unit * 1.0 * o.total / o.subtotal
                        ELSE oi.quantity * oi.price_per_unit END AS sales
            FROM order_items oi
            JOIN orders o ON o.id = oi.order_id AND o.voided_at IS NULL  -- voided sales don't count
            LEFT JOIN products p ON p.id = oi.product_id
            UNION ALL
            SELECT 'p:' || id, type, variant, 0, 0 FROM products WHERE active = 1
        )
        GROUP BY grp
        ORDER BY (SUM(quantity) = 0), SUM(quantity) DESC, MAX(type), MAX(variant)
    """;

        List<Map<String, Object>> stats = new ArrayList<>();

        try (Connection conn = getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {

            while (rs.next()) {
                Map<String, Object> stat = new HashMap<>();
                stat.put("type", rs.getString("type"));
                stat.put("variant", rs.getString("variant"));
                stat.put("quantity", rs.getInt("total_quantity"));
                stat.put("total", rs.getLong("total_sales"));
                stats.add(stat);
            }
        }

        return stats;
    }

    private static PaymentMethod paymentMethod(String stored) {
        if (stored == null) return null;
        try {
            return PaymentMethod.valueOf(stored);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    /** The receipt of a saved order, for reprinting. Empty if there is no such order or it was voided. */
    public static Optional<Receipt> getReceipt(long orderId) throws SQLException {
        String orderSql = """
            SELECT id, order_date, subtotal, discount, discount_percent, total,
                   payment_method, cash_received, change_given
            FROM orders WHERE id = ? AND voided_at IS NULL
            """;
        String linesSql = """
            SELECT product_type, product_variant, quantity, price_per_unit
            FROM order_items WHERE order_id = ? ORDER BY id
            """;
        try (Connection conn = getConnection();
             PreparedStatement orderStmt = conn.prepareStatement(orderSql);
             PreparedStatement linesStmt = conn.prepareStatement(linesSql)) {
            orderStmt.setLong(1, orderId);
            linesStmt.setLong(1, orderId);
            List<Receipt.Line> lines = new ArrayList<>();
            try (ResultSet rs = linesStmt.executeQuery()) {
                while (rs.next()) {
                    String type = ProductType.displayNameOf(rs.getString("product_type"));
                    String variant = rs.getString("product_variant");
                    lines.add(new Receipt.Line(type.isEmpty() ? variant : type + " - " + variant,
                            rs.getInt("quantity"), rs.getLong("price_per_unit")));
                }
            }
            try (ResultSet rs = orderStmt.executeQuery()) {
                if (!rs.next()) return Optional.empty();
                return Optional.of(new Receipt(rs.getLong("id"), Instant.parse(rs.getString("order_date")), lines,
                        rs.getLong("subtotal"), rs.getInt("discount_percent"), rs.getLong("discount"),
                        rs.getLong("total"), paymentMethod(rs.getString("payment_method")),
                        nullableLong(rs, "cash_received"), nullableLong(rs, "change_given")));
            }
        }
    }

    public static String generateReceiptFileName(String type) {
        LocalDateTime now = LocalDateTime.now();
        String date = now.format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        String time = now.format(DateTimeFormatter.ofPattern("HHmm"));

        String baseFileName = String.format("%s_%s_%s", type, date, time);
        String fileName = baseFileName + ".pdf";
        int counter = 1;

        // Check if file exists and append counter if it does
        File file = new File(getAppDirectory() + File.separator + fileName);
        while (file.exists()) {
            fileName = baseFileName + "_" + counter + ".pdf";
            file = new File(getAppDirectory() + File.separator + fileName);
            counter++;
        }

        return fileName;
    }

    // Receipts live next to the database in %APPDATA%\POSSystem, never in the install folder:
    // an installer upgrade replaces the install folder and would delete them
    public static String getAppDirectory() {
        boolean isDevelopment = System.getProperty("java.class.path").contains("gradle");
        File receiptDir;
        if (isDevelopment) {
            receiptDir = new File(System.getProperty("user.dir") + File.separator + "build", "Receipt History");
        } else {
            String appData = System.getenv("APPDATA");
            String base = appData != null ? appData : System.getProperty("user.home");
            receiptDir = new File(base + File.separator + "POSSystem", "Receipt History");
        }
        if (!receiptDir.exists()) {
            receiptDir.mkdirs();
            if (!isDevelopment) {
                copyLegacyReceipts(receiptDir);
            }
        }
        return receiptDir.getAbsolutePath();
    }

    // Older builds saved receipts under the working directory (the install folder).
    // Copy them across once, when the new folder is first created. Copy, not move: nothing is deleted
    private static void copyLegacyReceipts(File receiptDir) {
        File legacy = new File(System.getProperty("user.dir"), "Receipt History");
        File[] files = legacy.listFiles(File::isFile);
        if (files == null || legacy.getAbsoluteFile().equals(receiptDir.getAbsoluteFile())) {
            return;
        }
        for (File f : files) {
            try {
                Files.copy(f.toPath(), receiptDir.toPath().resolve(f.getName()), StandardCopyOption.COPY_ATTRIBUTES);
            } catch (IOException e) {
                LOG.warning("Could not copy old receipt " + f + ": " + e.getMessage());
            }
        }
    }
}
