package javafx.controller;

import database.Database;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.model.Receipt;
import javafx.scene.Parent;
import javafx.scene.control.*;
import javafx.scene.Scene;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.model.Order;
import javafx.model.Product;
import javafx.utils.Rupiah;
import javafx.utils.ThermalPrinter;

import java.io.File;
import java.util.Comparator;
import java.util.Map;
import static javafx.utils.SceneUtil.DEFAULT_WINDOW_HEIGHT;
import static javafx.utils.SceneUtil.DEFAULT_WINDOW_WIDTH;

public class ReceiptController {
    @FXML private Label shopLabel;
    @FXML private Label sloganLabel;
    @FXML private Label subtotalLabel;
    @FXML private Label discountNameLabel;
    @FXML private Label discountLabel;
    @FXML private Label totalLabel;
    @FXML private Label paymentNameLabel;
    @FXML private Label paymentLabel;
    @FXML private Label changeLabel;
    @FXML private VBox itemsBox;
    @FXML private HBox discountRow;
    @FXML
    private Button backButton;

    private Order order;
    private double cashGiven;
    private double change;
    private boolean isEPayment;

    public void setOrder(Order order) {
        this.order = order;
        if (order != null) {
            generateAndUpdateReceipt();
        }
    }

    public void setCashDetails(double cashGiven, double change, boolean isEPayment) {
        this.cashGiven = cashGiven;
        this.change = change;
        this.isEPayment = isEPayment;
        generateAndUpdateReceipt();
    }

    private void generateAndUpdateReceipt() {
        if (order == null) return;

        Receipt receipt = new Receipt(order, cashGiven, change, isEPayment);
        shopLabel.setText(receipt.getBusinessName());
        sloganLabel.setText(receipt.getSlogan());

        itemsBox.getChildren().clear();
        order.getItems().entrySet().stream()
                .sorted(Comparator
                        .comparing((Map.Entry<Product, Integer> entry) -> entry.getKey().getType())
                        .thenComparing(entry -> entry.getKey().getVariant(), String.CASE_INSENSITIVE_ORDER))
                .forEach(entry -> itemsBox.getChildren().add(createItemRow(entry.getKey(), entry.getValue())));

        subtotalLabel.setText(Rupiah.format(order.getSubtotal()));

        boolean hasDiscount = order.getDiscount() > 0;
        discountRow.setVisible(hasDiscount);
        discountRow.setManaged(hasDiscount);
        discountNameLabel.setText(order.getDiscountDescription());
        discountLabel.setText("-" + Rupiah.format(order.getDiscount()));

        totalLabel.setText(Rupiah.format(order.getTotal()));
        paymentNameLabel.setText(isEPayment ? "E-payment" : "Cash");
        paymentLabel.setText(Rupiah.format(cashGiven));
        changeLabel.setText(Rupiah.format(change));
    }

    private HBox createItemRow(Product product, int quantity) {
        Label name = new Label(product.getType().getDisplayName() + " - " + product.getVariant());
        name.getStyleClass().add("receipt-item");
        name.setWrapText(true);

        Label detail = new Label(quantity + " x " + Rupiah.format(product.getPrice()));
        detail.getStyleClass().add("receipt-detail");

        VBox description = new VBox(2, name, detail);
        HBox.setHgrow(description, Priority.ALWAYS);

        Label lineTotal = new Label(Rupiah.format(product.getPrice() * quantity));
        lineTotal.getStyleClass().add("receipt-amount");
        lineTotal.setMinWidth(Region.USE_PREF_SIZE);

        return new HBox(12, description, lineTotal);
    }

    @FXML
    public void handlePrint() {
        try {
            Receipt receipt = new Receipt(order, cashGiven, change, isEPayment);
            ThermalPrinter printer = new ThermalPrinter(receipt);

            // Save PDF copy
            String fileName = Database.generateReceiptFileName("thermal");
            String receiptPath = Database.getAppDirectory();
            File receiptDir = new File(receiptPath);
            if (!receiptDir.exists()) {
                receiptDir.mkdirs();
            }

            String fullPath = receiptPath + File.separator + fileName;
            printer.printReceipt(receipt, fullPath);

            // Print to thermal printer
            printer.printToThermalPrinter();

            showSuccess("Receipt printed successfully and PDF copy saved!");
            handleBack();
        } catch (Exception e) {
            showError("Error printing receipt: " + e.getMessage());
        }
    }

    @FXML
    public void handleBack() {
        try {
            Stage stage = (Stage) backButton.getScene().getWindow();
            Parent root = FXMLLoader.load(getClass().getResource("/javafx/CalculateTotal.fxml"));
            Scene scene = new Scene(root, DEFAULT_WINDOW_WIDTH, DEFAULT_WINDOW_HEIGHT);
            scene.getStylesheets().add(getClass().getResource("/css/HomePage.css").toExternalForm());
            stage.setScene(scene);
            stage.setTitle("POS");
            stage.show();
        } catch (Exception e) {
            showError("Error loading POS screen: " + e.getMessage());
        }
    }

    private void showSuccess(String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle("Success");
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }

    private void showError(String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle("Error");
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }
}