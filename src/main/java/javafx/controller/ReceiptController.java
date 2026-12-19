package javafx.controller;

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
import javafx.model.PaymentMethod;
import javafx.utils.ReceiptPrinting;
import javafx.utils.Rupiah;

import java.time.format.DateTimeFormatter;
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
    @FXML
    private Button printButton;

    private Receipt receipt;

    /** Shows the receipt of a saved order. */
    public void setReceipt(Receipt receipt) {
        this.receipt = receipt;
        shopLabel.setText(receipt.getBusinessName());
        sloganLabel.setText(receipt.getSlogan() + "\nOrder #" + receipt.getOrderId() + "  \u00b7  "
                + receipt.getLocalDateTime().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")));

        itemsBox.getChildren().clear();
        receipt.getLines().forEach(line -> itemsBox.getChildren().add(createItemRow(line)));

        subtotalLabel.setText(Rupiah.format(receipt.getSubtotal()));

        boolean hasDiscount = receipt.getDiscount() > 0;
        discountRow.setVisible(hasDiscount);
        discountRow.setManaged(hasDiscount);
        discountNameLabel.setText(receipt.getDiscountDescription());
        discountLabel.setText("-" + Rupiah.format(receipt.getDiscount()));

        totalLabel.setText(Rupiah.format(receipt.getTotal()));
        PaymentMethod method = receipt.getPaymentMethod();
        paymentNameLabel.setText(method == null ? "Payment" : method.getDisplayName());
        paymentLabel.setText(method == null ? "not recorded" : Rupiah.format(receipt.getAmountReceived()));
        changeLabel.setText(method == null ? "-" : Rupiah.format(receipt.getChange()));
    }

    private HBox createItemRow(Receipt.Line line) {
        Label name = new Label(line.name());
        name.getStyleClass().add("receipt-item");
        name.setWrapText(true);

        Label detail = new Label(line.quantity() + " x " + Rupiah.format(line.unitPrice()));
        detail.getStyleClass().add("receipt-detail");

        VBox description = new VBox(2, name, detail);
        HBox.setHgrow(description, Priority.ALWAYS);

        Label lineTotal = new Label(Rupiah.format(line.total()));
        lineTotal.getStyleClass().add("receipt-amount");
        lineTotal.setMinWidth(Region.USE_PREF_SIZE);

        return new HBox(12, description, lineTotal);
    }

    @FXML
    public void handlePrint() {
        printButton.setDisable(true);
        backButton.setDisable(true);
        printButton.setText("Printing\u2026");
        ReceiptPrinting.printInBackground(receipt,
                pdf -> {
                    showSuccess("Receipt printed and PDF copy saved.");
                    handleBack();
                },
                error -> {
                    printButton.setText("Print");
                    printButton.setDisable(false);
                    backButton.setDisable(false);
                    showError(ReceiptPrinting.describeFailure(error));
                });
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