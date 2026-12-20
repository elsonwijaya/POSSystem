package javafx.controller;

import javafx.application.Platform;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.model.CartItem;
import javafx.model.ProductType;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.scene.Scene;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import database.Database;
import javafx.model.Order;
import javafx.model.Payment;
import javafx.model.PaymentMethod;
import javafx.model.Product;
import javafx.model.Receipt;
import javafx.utils.AppLog;
import javafx.utils.Rupiah;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import java.util.Set;
import javafx.util.StringConverter;

import java.sql.SQLException;
import java.util.List;

import static javafx.utils.SceneUtil.DEFAULT_WINDOW_HEIGHT;
import static javafx.utils.SceneUtil.DEFAULT_WINDOW_WIDTH;

public class CalculateTotalController {

    @FXML
    private ComboBox<ProductType> typeComboBox;
    @FXML
    private ComboBox<Product> variantComboBox;
    @FXML
    private TextField quantityTextField;
    @FXML
    private Label totalLabel;
    @FXML
    private Label changeLabel;
    @FXML
    private Label discountLabel;
    @FXML
    private Label finalTotalLabel;
    @FXML
    private Button checkoutButton;
    @FXML
    private Button backButton;
    @FXML
    private HBox typeFilterBar;
    @FXML
    private FlowPane productTiles;
    @FXML
    private VBox cartRows;
    @FXML
    private ScrollPane cartScroll;
    @FXML
    private Label emptyCartLabel;
    @FXML
    private HBox discountRow;
    @FXML
    private Label discountDescriptionLabel;

    private Order currentOrder;
    private long lastCashGiven = 0;
    private long lastChange = 0;
    private List<Product> allProducts;
    private boolean productsLoadFailed;

    public void initialize() {
        currentOrder = new Order();
        loadProducts();
        setupComboBoxes();
        setupTypeFilter();
        showTiles(null);

        // Hidden rows shouldn't leave gaps
        discountRow.visibleProperty().bind(discountLabel.visibleProperty());
        discountRow.managedProperty().bind(discountRow.visibleProperty());
        changeLabel.managedProperty().bind(changeLabel.visibleProperty());

        refreshCartRows();
        updateCheckoutButton();
    }

    // "All" plus one filter button per product type
    private void setupTypeFilter() {
        ToggleGroup group = new ToggleGroup();
        ToggleButton all = filterButton("All", null, group);
        typeFilterBar.getChildren().add(all);
        allProducts.stream().map(Product::getType).distinct().sorted()
                .forEach(type -> typeFilterBar.getChildren().add(filterButton(type.getDisplayName(), type, group)));
        all.setSelected(true);

        // Keep one filter selected at all times
        group.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
            if (newToggle == null) {
                oldToggle.setSelected(true);
            }
        });
    }

    private ToggleButton filterButton(String text, ProductType type, ToggleGroup group) {
        ToggleButton button = new ToggleButton(text);
        button.getStyleClass().add("chip");
        button.setToggleGroup(group);
        button.setOnAction(e -> showTiles(type));
        return button;
    }

    private void showTiles(ProductType type) {
        productTiles.getChildren().clear();
        allProducts.stream()
                .filter(product -> type == null || product.getType() == type)
                .sorted(Comparator.comparing(Product::getType))
                .forEach(product -> productTiles.getChildren().add(createTile(product)));
        if (productTiles.getChildren().isEmpty()) {
            Label empty = new Label(productsLoadFailed
                    ? "Products could not be loaded. Go back and try again; see the log folder for details."
                    : "No products yet. Add some from the home screen.");
            empty.getStyleClass().add("hint");
            productTiles.getChildren().add(empty);
        }
    }

    private Button createTile(Product product) {
        Label typeLabel = styledLabel(product.getType().getDisplayName(), "tile-type");
        Label nameLabel = styledLabel(product.getVariant(), "tile-name");
        Label priceLabel = styledLabel(Rupiah.format(product.getPrice()), "tile-price");
        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);
        VBox content = new VBox(2, typeLabel, nameLabel, spacer, priceLabel);

        Button tile = new Button();
        tile.setGraphic(content);
        tile.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        tile.setAccessibleText("Add " + product.getVariant());
        tile.getStyleClass().addAll("product-tile", typeStyle(product.getType()));
        content.prefHeightProperty().bind(tile.heightProperty().subtract(32));
        tile.setOnAction(e -> {
            currentOrder.addItem(product, 1);
            cartChanged();
        });
        return tile;
    }

    private void cartChanged() {
        updateTotalDisplay();
        updateCheckoutButton();
    }

    // Redraws the cart panel, in a stable order so rows don't jump around
    private void refreshCartRows() {
        cartRows.getChildren().clear();
        currentOrder.getItems().entrySet().stream()
                .sorted(Comparator
                        .comparing((Map.Entry<Product, Integer> entry) -> entry.getKey().getType())
                        .thenComparing(entry -> entry.getKey().getVariant()))
                .forEach(entry -> cartRows.getChildren().add(createCartRow(entry.getKey(), entry.getValue())));

        boolean empty = currentOrder.getItems().isEmpty();
        emptyCartLabel.setVisible(empty);
        cartScroll.setVisible(!empty);
    }

    private HBox createCartRow(Product product, int quantity) {
        VBox name = new VBox(
                styledLabel(product.getVariant(), "cart-name"),
                styledLabel(product.getType().getDisplayName(), "cart-type"));
        name.setMinWidth(0);
        HBox.setHgrow(name, Priority.ALWAYS);

        Button less = stepButton("\u2212", "One less " + product.getVariant());
        less.setOnAction(e -> {
            if (quantity > 1) {
                currentOrder.getItems().put(product, quantity - 1);
            } else {
                currentOrder.getItems().remove(product);
            }
            cartChanged();
        });
        Button more = stepButton("+", "One more " + product.getVariant());
        more.setOnAction(e -> {
            currentOrder.addItem(product, 1);
            cartChanged();
        });

        Label quantityLabel = styledLabel(String.valueOf(quantity), "cart-qty");
        quantityLabel.setMinWidth(Region.USE_PREF_SIZE);
        Label lineTotal = styledLabel(Rupiah.format(product.getPrice() * quantity), "cart-line-total");
        lineTotal.setMinWidth(92);
        lineTotal.setAlignment(Pos.CENTER_RIGHT);

        HBox row = new HBox(name, less, quantityLabel, more, lineTotal);
        row.getStyleClass().addAll("cart-row", typeStyle(product.getType()));
        return row;
    }

    private Button stepButton(String text, String description) {
        Button button = new Button(text);
        button.getStyleClass().add("step");
        button.setAccessibleText(description);
        return button;
    }

    private static Label styledLabel(String text, String styleClass) {
        Label label = new Label(text);
        label.getStyleClass().add(styleClass);
        return label;
    }

    private static String typeStyle(ProductType type) {
        return "type-" + type.name().toLowerCase(Locale.ROOT);
    }

    private void loadProducts() {
        try {
            allProducts = Database.getAllProducts();
            productsLoadFailed = false;
        } catch (SQLException e) {
            allProducts = new ArrayList<>();
            productsLoadFailed = true;
            AppLog.showError("Products not loaded",
                    "The product list could not be loaded, so nothing can be sold right now.\n\n" + e.getMessage(), e);
        }

        // Populate type ComboBox
        Set<ProductType> types = allProducts.stream()
                .map(Product::getType)
                .collect(Collectors.toSet());
        typeComboBox.getItems().addAll(types);

        // Setup type ComboBox display
        typeComboBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(ProductType type) {
                return type != null ? type.getDisplayName() : "";
            }

            @Override
            public ProductType fromString(String string) {
                return null;
            }
        });
    }

    private void setupComboBoxes() {
        // When type is selected, update variant ComboBox
        typeComboBox.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null) {
                List<Product> variants = allProducts.stream()
                        .filter(p -> p.getType() == newVal)
                        .collect(Collectors.toList());
                variantComboBox.getItems().clear();
                variantComboBox.getItems().addAll(variants);
            }
        });

        // Show the prompt again after the selection is cleared
        typeComboBox.setButtonCell(new ListCell<ProductType>() {
            @Override
            protected void updateItem(ProductType type, boolean empty) {
                super.updateItem(type, empty);
                setText(empty || type == null ? typeComboBox.getPromptText() : type.getDisplayName());
            }
        });

        // Setup variant ComboBox display
        variantComboBox.setCellFactory(lv -> new ListCell<Product>() {
            @Override
            protected void updateItem(Product product, boolean empty) {
                super.updateItem(product, empty);
                if (empty || product == null) {
                    setText(null);
                } else {
                    setText(String.format("%s (%s)",
                            product.getVariant(),
                            Rupiah.format(product.getPrice())));
                }
            }
        });

        variantComboBox.setButtonCell(new ListCell<Product>() {
            @Override
            protected void updateItem(Product product, boolean empty) {
                super.updateItem(product, empty);
                if (empty || product == null) {
                    setText(variantComboBox.getPromptText());
                } else {
                    setText(String.format("%s (%s)",
                            product.getVariant(),
                            Rupiah.format(product.getPrice())));
                }
            }
        });
    }

    @FXML
    private void handleAddButton() {
        Product selectedProduct = variantComboBox.getSelectionModel().getSelectedItem();
        String quantityStr = quantityTextField.getText();

        if (!validateInput(selectedProduct, quantityStr)) {
            return;
        }

        int quantity = Integer.parseInt(quantityStr);
        currentOrder.addItem(selectedProduct, quantity);
        updateTotalDisplay();
        updateCheckoutButton();

        // Clear inputs after adding
        typeComboBox.getSelectionModel().clearSelection();
        variantComboBox.getItems().clear();
        quantityTextField.clear();
    }

    private void updateTotalDisplay() {
        long subtotal = currentOrder.getSubtotal();
        long discount = currentOrder.getDiscount();
        long finalTotal = currentOrder.getTotal();

        // Update labels
        totalLabel.setText(Rupiah.format(subtotal));

        if (discount > 0) {
            discountLabel.setVisible(true);
            discountDescriptionLabel.setText(currentOrder.getDiscountDescription());
            discountLabel.setText("\u2212" + Rupiah.format(discount));
        } else {
            discountLabel.setVisible(false);
        }

        finalTotalLabel.setText(Rupiah.format(finalTotal));
        refreshCartRows();

        // If we have previous cash/change information, update that display too
        if (lastCashGiven > 0) {
            changeLabel.setVisible(true);
            changeLabel.setText(String.format("Cash: %s | Change: %s",
                    Rupiah.format(lastCashGiven), Rupiah.format(lastChange)));
        }
    }

    private boolean validateInput(Product selectedProduct, String quantityStr) {
        if (typeComboBox.getValue() == null) {
            showAlert("Error", "Please select a product type.");
            return false;
        }
        if (selectedProduct == null) {
            showAlert("Error", "Please select a product variant.");
            return false;
        }
        try {
            int quantity = Integer.parseInt(quantityStr);
            if (quantity <= 0) {
                showAlert("Error", "Quantity must be greater than zero.");
                return false;
            }
        } catch (NumberFormatException e) {
            showAlert("Error", "Invalid quantity. Please enter a valid number.");
            return false;
        }
        return true;
    }

    @FXML
    private void handleCheckout() {
        if (currentOrder.getItems().isEmpty()) {
            showAlert("Error", "Cannot checkout, no items in the order.");
            return;
        }

        // Create a custom dialog
        Dialog<String> dialog = new Dialog<>();
        dialog.setTitle("Payment Method");
        dialog.setHeaderText("Select payment method or enter cash amount");

        long amountDue = currentOrder.getTotal();

        // Create a layout for the dialog content
        VBox layout = new VBox(12);
        layout.setPadding(new Insets(8, 24, 16, 24));
        layout.setPrefWidth(460);
        layout.getChildren().add(new VBox(
                styledLabel("Total to pay", "sum-label"),
                styledLabel(Rupiah.format(amountDue), "pay-due")));

        // Cash amount. Separators are dropped as they are typed, so "50.000" and "50,000" both mean 50000
        TextField cashInput = new TextField();
        cashInput.getStyleClass().add("cash-input");
        cashInput.setPromptText("Enter cash amount");
        cashInput.setTextFormatter(new TextFormatter<String>(change -> {
            String digits = change.getText().replaceAll("[^0-9]", "");
            if (!digits.equals(change.getText())) {
                change.setText(digits);
                int caret = change.getRangeStart() + digits.length();
                change.setCaretPosition(caret);
                change.setAnchor(caret);
            }
            return change;
        }));
        layout.getChildren().add(new VBox(6, styledLabel("Cash amount", "field-label"), cashInput));

        // One-tap amounts: the exact total, then the next round sums a customer is likely to hand over
        HBox quickAmounts = new HBox(8);
        Button correctAmountBtn = new Button("Exact Amount");
        correctAmountBtn.setOnAction(e -> cashInput.setText(String.valueOf(amountDue)));
        quickAmounts.getChildren().add(correctAmountBtn);
        LongStream.of(50_000, 100_000)
                .map(note -> (amountDue + note - 1) / note * note)
                .filter(amount -> amount > amountDue)
                .distinct()
                .forEach(amount -> {
                    Button quick = new Button(Rupiah.format(amount));
                    quick.setOnAction(e -> cashInput.setText(String.valueOf(amount)));
                    quickAmounts.getChildren().add(quick);
                });
        quickAmounts.getChildren().forEach(button -> {
            HBox.setHgrow(button, Priority.ALWAYS);
            ((Button) button).setMaxWidth(Double.MAX_VALUE);
        });
        layout.getChildren().add(quickAmounts);

        // Shows the change while typing
        Label changePreview = styledLabel(" ", "section-title");
        cashInput.textProperty().addListener((obs, oldText, newText) -> {
            if (newText.isEmpty()) {
                changePreview.setText(" ");
                return;
            }
            long cash;
            try {
                cash = Rupiah.parse(newText);
            } catch (IllegalArgumentException e) {
                changePreview.setText(e.getMessage());
                return;
            }
            changePreview.setText(cash < amountDue
                    ? Rupiah.format(cash) + " is not enough"
                    : "Cash " + Rupiah.format(cash) + ", change " + Rupiah.format(cash - amountDue));
        });
        layout.getChildren().add(changePreview);
        layout.getChildren().add(new Separator());

        // Add "E-Payment" button
        Button ePaymentBtn = new Button("E-Payment");
        ePaymentBtn.getStyleClass().add("big");
        ePaymentBtn.setMaxWidth(Double.MAX_VALUE); // Make button full width
        ePaymentBtn.setOnAction(e -> {
            cashInput.setText(String.valueOf(amountDue));
            dialog.setResult("epayment");
            dialog.close();
        });
        layout.getChildren().add(ePaymentBtn);

        // Set the custom layout to the dialog
        dialog.getDialogPane().setContent(layout);

        // Add OK and Cancel buttons
        ButtonType confirmButtonType = new ButtonType("Confirm", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(confirmButtonType, ButtonType.CANCEL);

        // Enable/Disable confirm button depending on whether a cash amount was entered
        Node confirmButton = dialog.getDialogPane().lookupButton(confirmButtonType);
        cashInput.textProperty().addListener((observable, oldValue, newValue) -> {
            confirmButton.setDisable(newValue.trim().isEmpty());
        });

        // Set the result converter
        dialog.setResultConverter(dialogButton -> {
            if (dialogButton == confirmButtonType) {
                return cashInput.getText();
            }
            return null;
        });

        Platform.runLater(cashInput::requestFocus);

        // Show dialog and process result
        dialog.showAndWait().ifPresent(result -> {
            try {
                if ("epayment".equals(result)) {
                    // Handle E-Payment case
                    processCheckout(Payment.ePayment(currentOrder.getTotal()));
                } else {
                    // Handle cash payment case
                    processCheckout(Payment.cash(Rupiah.parse(result), currentOrder.getTotal()));
                }
            } catch (IllegalArgumentException e) {
                showAlert("Error", e.getMessage());
            }
        });
    }

    private void processCheckout(Payment payment) {
        long finalTotal = currentOrder.getTotal(); // This is the discounted total
        long cashGiven = payment.received();
        long change = payment.change();
        boolean isEPayment = payment.method() == PaymentMethod.E_PAYMENT;

        // Save before anything else. If this fails nothing was recorded: no receipt, and the cart stays
        // as it is so the sale can be tried again
        Receipt receipt;
        try {
            Instant now = Instant.now();
            long orderId = Database.saveOrder(currentOrder, payment, now);
            receipt = Receipt.forSale(orderId, now, currentOrder, payment);
        } catch (SQLException e) {
            AppLog.logger(getClass()).log(java.util.logging.Level.SEVERE, "Sale not saved", e);
            showAlert("Sale not saved",
                    "The sale could not be saved, so it was not recorded and no receipt was made.\n\n"
                            + "Do not hand over goods as a recorded sale. Try checkout again.\n\nDetails: "
                            + e.getMessage());
            return;
        }

        // Store the values
        this.lastCashGiven = cashGiven;
        this.lastChange = change;

        // Update the display immediately
        changeLabel.setVisible(true);
        changeLabel.setText(String.format("%s: %s | Change: %s",
                isEPayment ? "E-payment" : "Cash",
                Rupiah.format(cashGiven), Rupiah.format(change)));

        // The sale is saved. Offer the receipt; declining just starts the next sale
        ButtonType viewReceipt = new ButtonType("View receipt", ButtonBar.ButtonData.OK_DONE);
        ButtonType newSale = new ButtonType("New sale", ButtonBar.ButtonData.CANCEL_CLOSE);
        Alert confirmReceipt = new Alert(Alert.AlertType.CONFIRMATION, "", viewReceipt, newSale);
        confirmReceipt.setTitle("Proceed to Receipt");
        confirmReceipt.setHeaderText("Sale saved as order #" + receipt.getOrderId());

        VBox summary = new VBox(8);
        summary.setPadding(new Insets(8, 24, 16, 24));
        summary.setPrefWidth(420);
        summary.getChildren().add(summaryRow("Subtotal", Rupiah.format(currentOrder.getSubtotal()), "sum-value"));
        if (currentOrder.getDiscount() > 0) {
            summary.getChildren().add(summaryRow(currentOrder.getDiscountDescription(),
                    "\u2212" + Rupiah.format(currentOrder.getDiscount()), "discount-text"));
        }
        summary.getChildren().addAll(
                summaryRow("Final total", Rupiah.format(finalTotal), "section-title"),
                summaryRow(isEPayment ? "E-payment" : "Cash", Rupiah.format(cashGiven), "sum-value"),
                new Separator(),
                summaryRow("Change", Rupiah.format(change), "pay-due"),
                styledLabel("Would you like to view the receipt?", "sum-label"));
        confirmReceipt.getDialogPane().setContent(summary);

        boolean showReceipt = confirmReceipt.showAndWait().orElse(newSale) == viewReceipt;
        if (showReceipt) {
            loadReceiptView(receipt);
        } else {
            startNewSale();
        }
    }

    /** Empties the cart after a saved sale, so the same sale can't be checked out twice. */
    private void startNewSale() {
        currentOrder = new Order();
        lastCashGiven = 0;
        lastChange = 0;
        // Keep showing the last sale's cash and change for the cashier
        changeLabel.setText("Last sale - " + changeLabel.getText());
        updateTotalDisplay();
        updateCheckoutButton();
    }

    private HBox summaryRow(String label, String value, String valueStyle) {
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox row = new HBox(styledLabel(label, "sum-label"), spacer, styledLabel(value, valueStyle));
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private void loadReceiptView(Receipt receipt) {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/javafx/Receipt.fxml"));
            Parent root = loader.load();
            ReceiptController receiptController = loader.getController();
            receiptController.setReceipt(receipt);

            Stage stage = (Stage) backButton.getScene().getWindow();
            Scene scene = new Scene(root, DEFAULT_WINDOW_WIDTH, DEFAULT_WINDOW_HEIGHT);
            stage.setScene(scene);
            stage.setTitle("Receipt");
            stage.show();
        } catch (Exception e) {
            AppLog.showError("Error", "Error loading receipt: " + e.getMessage(), e);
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
            stage.setTitle("POS");
            stage.show();
        } catch (Exception e) {
            showAlert("Error", "Error loading POS screen: " + e.getMessage());
        }
    }

    private void updateCheckoutButton() {
        checkoutButton.setDisable(currentOrder.getItems().isEmpty());
    }

    private void showAlert(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }

    @FXML
    private void handleViewCart() {
        try {
            Dialog<ButtonType> dialog = new Dialog<>();
            dialog.setTitle("View Cart");

            FXMLLoader loader = new FXMLLoader(getClass().getResource("/javafx/ViewCart.fxml"));
            DialogPane dialogPane = loader.load();
            dialog.setDialogPane(dialogPane);

            TableView<CartItem> cartTable = (TableView<CartItem>) dialogPane.lookup("#cartTable");
            setupCartColumns(cartTable);

            // Convert current order items to observable list
            List<CartItem> cartItems = new ArrayList<>();
            currentOrder.getItems().forEach((product, quantity) ->
                    cartItems.add(new CartItem(product, quantity)));

            // Use ObservableList instead of regular List
            var observableItems = FXCollections.observableArrayList(cartItems);
            cartTable.setItems(observableItems);

            Button removeButton = (Button) dialogPane.lookup("#removeButton");
            removeButton.setOnAction(event -> {
                CartItem selectedItem = cartTable.getSelectionModel().getSelectedItem();
                if (selectedItem != null) {
                    currentOrder.getItems().remove(selectedItem.getProduct());
                    observableItems.remove(selectedItem);  // This will update the display immediately
                    updateTotalDisplay();
                    updateCheckoutButton();
                }
            });

            dialog.showAndWait();

        } catch (IOException e) {
            showAlert("Error", "Failed to open cart view: " + e.getMessage());
        }
    }

    // Helper method to setup cart columns
    private void setupCartColumns(TableView<CartItem> cartTable) {
        TableColumn<CartItem, String> typeColumn = (TableColumn<CartItem, String>) cartTable.getColumns().get(0);
        TableColumn<CartItem, String> variantColumn = (TableColumn<CartItem, String>) cartTable.getColumns().get(1);
        TableColumn<CartItem, Integer> quantityColumn = (TableColumn<CartItem, Integer>) cartTable.getColumns().get(2);
        TableColumn<CartItem, String> priceColumn = (TableColumn<CartItem, String>) cartTable.getColumns().get(3);
        TableColumn<CartItem, String> totalColumn = (TableColumn<CartItem, String>) cartTable.getColumns().get(4);

        typeColumn.setCellValueFactory(data ->
                new SimpleStringProperty(data.getValue().getProduct().getType().getDisplayName()));
        variantColumn.setCellValueFactory(data ->
                new SimpleStringProperty(data.getValue().getProduct().getVariant()));
        quantityColumn.setCellValueFactory(data ->
                new SimpleIntegerProperty(data.getValue().getQuantity()).asObject());
        priceColumn.setCellValueFactory(data ->
                new SimpleStringProperty(Rupiah.format(
                        data.getValue().getProduct().getPrice())));
        totalColumn.setCellValueFactory(data ->
                new SimpleStringProperty(Rupiah.format(
                        data.getValue().getProduct().getPrice() * data.getValue().getQuantity())));
    }
}