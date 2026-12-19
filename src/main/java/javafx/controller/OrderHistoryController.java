package javafx.controller;

import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.scene.Scene;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import database.Database;
import database.ManagerPin;
import javafx.geometry.Insets;
import javafx.collections.FXCollections;
import javafx.beans.property.SimpleStringProperty;
import javafx.model.PaymentMethod;
import javafx.model.ProductType;
import javafx.model.Receipt;
import javafx.utils.AppLog;
import javafx.utils.ReceiptPrinting;
import javafx.utils.Rupiah;

import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import static javafx.utils.SceneUtil.DEFAULT_WINDOW_HEIGHT;
import static javafx.utils.SceneUtil.DEFAULT_WINDOW_WIDTH;

public class OrderHistoryController {

    @FXML private TableView<Map<String, Object>> orderTable;
    @FXML private TableColumn<Map<String, Object>, String> orderIdColumn;
    @FXML private TableColumn<Map<String, Object>, String> dateColumn;
    @FXML private TableColumn<Map<String, Object>, String> totalColumn;

    @FXML private VBox orderDetailsPane;
    @FXML private Label detailsHint;
    @FXML private Label detailsTitle;
    @FXML private TableView<Map<String, Object>> orderItemsTable;
    @FXML private TableColumn<Map<String, Object>, String> productColumn;
    @FXML private TableColumn<Map<String, Object>, String> quantityColumn;
    @FXML private TableColumn<Map<String, Object>, String> priceColumn;

    @FXML private Button backButton;
    @FXML private Button voidButton;
    @FXML private Button reprintButton;
    @FXML private Label paymentDetails;

    @FXML
    private Label totalLabel;

    @FXML
    private DatePicker datePicker;
    private List<Map<String, Object>> allOrders = new ArrayList<>();

    private static final DateTimeFormatter DATE_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @FXML
    public void initialize() {
        setupColumns();
        detailsHint.visibleProperty().bind(orderDetailsPane.visibleProperty().not());
        totalLabel.visibleProperty().bind(totalLabel.textProperty().isNotEmpty());
        totalLabel.managedProperty().bind(totalLabel.visibleProperty());
        loadOrderHistory();

        orderTable.getSelectionModel().selectedItemProperty().addListener(
                (obs, oldSelection, newSelection) -> {
                    boolean voided = newSelection != null && (Boolean) newSelection.get("voided");
                    reprintButton.setDisable(newSelection == null || voided);
                    voidButton.setDisable(newSelection == null || voided);
                    if (newSelection != null) {
                        showOrderDetails(newSelection);
                    } else {
                        orderDetailsPane.setVisible(false);
                    }
                });
    }

    private void setupColumns() {
        orderIdColumn.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().get("orderId")
                + ((Boolean) data.getValue().get("voided") ? "  VOID" : "")));

        dateColumn.setCellValueFactory(data -> {
            Instant when = (Instant) data.getValue().get("date");
            return new SimpleStringProperty(DATE_FORMATTER.format(when.atZone(ZoneId.systemDefault())));
        });

        totalColumn.setCellValueFactory(data ->
                new SimpleStringProperty(Rupiah.format((Long) data.getValue().get("total"))));

        // Voided orders stay listed, greyed out
        orderTable.setRowFactory(table -> new TableRow<>() {
            @Override
            protected void updateItem(Map<String, Object> order, boolean empty) {
                super.updateItem(order, empty);
                getStyleClass().remove("voided");
                if (!empty && order != null && (Boolean) order.get("voided")) {
                    getStyleClass().add("voided");
                }
            }
        });

        productColumn.setCellValueFactory(data ->
                new SimpleStringProperty(productDisplayName((String) data.getValue().get("productName"))));

        quantityColumn.setCellValueFactory(data ->
                new SimpleStringProperty(data.getValue().get("quantity").toString()));

        priceColumn.setCellValueFactory(data ->
                new SimpleStringProperty(Rupiah.format((Long) data.getValue().get("pricePerUnit"))));
    }

    /** "CUBE_CAKE - Matcha" becomes "Cube Cake - Matcha". */
    private static String productDisplayName(String rawName) {
        int separator = rawName.indexOf(" - ");
        if (separator < 0) return rawName;
        return typeDisplayName(rawName.substring(0, separator)) + rawName.substring(separator);
    }

    private static String typeDisplayName(String rawType) {
        return ProductType.displayNameOf(rawType);
    }

    @FXML
    private void handleFilterByDate() {
        if (datePicker.getValue() == null) {
            showAlert("Error", "Please select a date");
            return;
        }

        List<Map<String, Object>> filteredOrders = allOrders.stream()
                .filter(order -> {
                    // Orders are stored in UTC; the day is the shop's local day
                    Instant when = (Instant) order.get("date");
                    return when.atZone(ZoneId.systemDefault()).toLocalDate().equals(datePicker.getValue());
                })
                .collect(Collectors.toList());

        orderTable.setItems(FXCollections.observableArrayList(filteredOrders));
        handleShowTotal(); // Update total for filtered orders
    }

    @FXML
    private void handleClearFilter() {
        datePicker.setValue(null);
        orderTable.setItems(FXCollections.observableArrayList(allOrders));
        handleShowTotal(); // Update total for all orders
    }

    private void loadOrderHistory() {
        try {
            allOrders = Database.getOrderHistory(); 
            orderTable.setItems(FXCollections.observableArrayList(allOrders));
        } catch (Exception e) {
            AppLog.showError("Error", "Failed to load order history: " + e.getMessage(), e);
        }
    }

    private void showOrderDetails(Map<String, Object> order) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) order.get("items");
        orderItemsTable.setItems(FXCollections.observableArrayList(items));
        detailsTitle.setText("Order #" + order.get("orderId") + ((Boolean) order.get("voided") ? " (voided)" : ""));
        paymentDetails.setText(describePayment(order));
        orderDetailsPane.setVisible(true);
    }

    /** Subtotal, discount and payment of an order, as one line under its items. */
    static String describePayment(Map<String, Object> order) {
        StringBuilder text = new StringBuilder();
        if ((Boolean) order.get("voided")) {
            Instant when = (Instant) order.get("voidedAt");
            text.append("VOIDED ").append(DATE_FORMATTER.format(when.atZone(ZoneId.systemDefault())))
                    .append(": ").append(order.get("voidReason")).append(". Not counted in sales. ");
        }
        long discount = (Long) order.get("discount");
        if (discount > 0) {
            int percent = (Integer) order.get("discountPercent");
            text.append("Subtotal ").append(Rupiah.format((Long) order.get("subtotal")))
                    .append(", discount ").append(percent > 0 ? percent + "% " : "")
                    .append("\u2212").append(Rupiah.format(discount))
                    .append(", total ").append(Rupiah.format((Long) order.get("total"))).append(". ");
        }
        PaymentMethod method = (PaymentMethod) order.get("paymentMethod");
        if (method == null) {
            text.append("Payment not recorded (order made before version 1.5).");
        } else if (method == PaymentMethod.E_PAYMENT) {
            text.append("Paid by e-payment.");
        } else {
            text.append("Paid cash ").append(Rupiah.format((Long) order.get("cashReceived")))
                    .append(", change ").append(Rupiah.format((Long) order.get("change"))).append(".");
        }
        return text.toString();
    }

    @FXML
    private void handleReprint() {
        Map<String, Object> selected = orderTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            showAlert("Error", "Please select an order to reprint");
            return;
        }
        long orderId = (Long) selected.get("orderId");
        try {
            Optional<Receipt> receipt = Database.getReceipt(orderId);
            if (receipt.isEmpty()) {
                showAlert("Error", "Order #" + orderId + " no longer exists.");
                return;
            }
            reprintButton.setDisable(true);
            reprintButton.setText("Printing\u2026");
            Runnable restore = () -> {
                reprintButton.setText("Reprint Receipt");
                Map<String, Object> now = orderTable.getSelectionModel().getSelectedItem();
                reprintButton.setDisable(now == null || (Boolean) now.get("voided"));
            };
            ReceiptPrinting.printInBackground(receipt.get(),
                    pdf -> {
                        restore.run();
                        Alert done = new Alert(Alert.AlertType.INFORMATION,
                                "Receipt for order #" + orderId + " printed and PDF copy saved.");
                        done.setHeaderText(null);
                        done.setTitle("Reprinted");
                        done.showAndWait();
                    },
                    error -> {
                        restore.run();
                        showAlert("Print failed", ReceiptPrinting.describeFailure(error));
                    });
        } catch (SQLException e) {
            AppLog.showError("Print failed", "Could not read order #" + orderId + ": " + e.getMessage(), e);
        }
    }

    @FXML
    public void handleBack() {
        try {
            Stage stage = (Stage) backButton.getScene().getWindow();
            Parent root = FXMLLoader.load(getClass().getResource("/javafx/HomePage.fxml"));
            Scene scene = new Scene(root, DEFAULT_WINDOW_WIDTH, DEFAULT_WINDOW_HEIGHT);
            scene.getStylesheets().add(getClass().getResource("/css/HomePage.css").toExternalForm());
            stage.setScene(scene);
            stage.show();
        } catch (Exception e) {
            showAlert("Error", "Error returning to home page: " + e.getMessage());
        }
    }

    @FXML
    private void handleVoidOrder() {
        Map<String, Object> selectedOrder = orderTable.getSelectionModel().getSelectedItem();
        if (selectedOrder == null) {
            showAlert("Error", "Please select an order to void");
            return;
        }
        long orderId = (Long) selectedOrder.get("orderId");
        try {
            if (!ManagerPin.isSet()) {
                showAlert("Manager PIN needed",
                        "Set a manager PIN in Settings on the home screen before voiding orders.");
                return;
            }
        } catch (SQLException e) {
            showAlert("Error", "Could not read settings: " + e.getMessage());
            return;
        }

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Void Order");
        dialog.setHeaderText("Void order #" + orderId + " (" + Rupiah.format((Long) selectedOrder.get("total")) + ")");
        TextField reason = new TextField();
        reason.setPromptText("Reason, e.g. wrong item rung up");
        PasswordField pin = new PasswordField();
        pin.setPromptText("Manager PIN");
        Label explain = new Label("The order stays in history, marked as void, and no longer counts in sales or stats.");
        explain.setWrapText(true);
        VBox content = new VBox(10, explain, reason, pin);
        content.setPadding(new Insets(8, 24, 16, 24));
        content.setPrefWidth(420);
        dialog.getDialogPane().setContent(content);
        ButtonType voidType = new ButtonType("Void order", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(voidType, ButtonType.CANCEL);
        dialog.getDialogPane().lookupButton(voidType).disableProperty()
                .bind(reason.textProperty().isEmpty().or(pin.textProperty().isEmpty()));

        if (dialog.showAndWait().orElse(ButtonType.CANCEL) != voidType) {
            return;
        }
        try {
            if (!ManagerPin.verify(pin.getText())) {
                showAlert("Wrong PIN", "The manager PIN is wrong. The order was not voided.");
                return;
            }
            if (!Database.voidOrder(orderId, reason.getText(), Instant.now())) {
                showAlert("Error", "Order #" + orderId + " was already voided or no longer exists.");
            }
            loadOrderHistory();
            orderDetailsPane.setVisible(false);
        } catch (SQLException e) {
            showAlert("Error", "Failed to void order: " + e.getMessage());
        }
    }

    @FXML
    private void handleShowTotal() {
        // Calculate total from visible orders in the table
        long total = 0;
        for (Map<String, Object> order : orderTable.getItems()) {
            if (!(Boolean) order.get("voided")) {
                total += (Long) order.get("total");
            }
        }

        totalLabel.setText("Total Sales: " + Rupiah.format(total));
    }

    @FXML
    private void handleViewProductStats() {
        try {
            Dialog<ButtonType> dialog = new Dialog<>();
            dialog.setTitle("Product Sales Statistics");

            FXMLLoader loader = new FXMLLoader(getClass().getResource("/javafx/ProductStats.fxml"));
            DialogPane dialogPane = loader.load();
            dialog.setDialogPane(dialogPane);

            TableView<Map<String, Object>> statsTable = (TableView<Map<String, Object>>) dialogPane.lookup("#statsTable");
            setupStatsColumns(statsTable);

            List<Map<String, Object>> stats = Database.getProductSalesStats();
            statsTable.setItems(FXCollections.observableArrayList(stats));

            dialog.showAndWait();
        } catch (Exception e) {
            AppLog.showError("Error", "Failed to load product statistics: " + e.getMessage(), e);
        }
    }

    private void setupStatsColumns(TableView<Map<String, Object>> table) {
        TableColumn<Map<String, Object>, String> typeColumn = (TableColumn<Map<String, Object>, String>) table.getColumns().get(0);
        TableColumn<Map<String, Object>, String> variantColumn = (TableColumn<Map<String, Object>, String>) table.getColumns().get(1);
        TableColumn<Map<String, Object>, String> quantityColumn = (TableColumn<Map<String, Object>, String>) table.getColumns().get(2);
        TableColumn<Map<String, Object>, String> totalColumn = (TableColumn<Map<String, Object>, String>) table.getColumns().get(3);

        typeColumn.setCellValueFactory(data -> new SimpleStringProperty(typeDisplayName(data.getValue().get("type").toString())));
        variantColumn.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().get("variant").toString()));
        quantityColumn.setCellValueFactory(data -> new SimpleStringProperty(data.getValue().get("quantity").toString()));
        totalColumn.setCellValueFactory(data ->
                new SimpleStringProperty(Rupiah.format((Long) data.getValue().get("total"))));
    }

    private void showAlert(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }
}
