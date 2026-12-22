package javafx.controller;

import database.Database;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.stage.Stage;
import javafx.model.Product;
import javafx.model.ProductType;
import javafx.utils.AppLog;
import javafx.utils.Rupiah;
import javafx.util.StringConverter;

import java.sql.SQLException;
import java.util.List;

import static javafx.utils.SceneUtil.DEFAULT_WINDOW_HEIGHT;
import static javafx.utils.SceneUtil.DEFAULT_WINDOW_WIDTH;

public class EditProductController {
    @FXML
    private ComboBox<Product> productComboBox;
    @FXML
    private ComboBox<ProductType> typeComboBox;
    @FXML
    private TextField variantField;
    @FXML
    private TextField priceField;
    @FXML
    private Label priceHint;
    @FXML
    private Label statusLabel;
    @FXML
    private Button backButton;

    private Product selectedProduct;

    @FXML
    public void initialize() {
        setupComboBoxes();
        priceField.textProperty().addListener((obs, oldText, newText) -> priceHint.setText(describePrice(newText)));
        loadProducts();
        setupProductSelectionListener();
    }

    private void setupComboBoxes() {
        // Setup product type combo box
        typeComboBox.getItems().addAll(ProductType.values());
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

        // Setup product combo box
        productComboBox.setCellFactory(lv -> createProductCell(null));
        productComboBox.setButtonCell(createProductCell(productComboBox.getPromptText()));
    }

    private static ListCell<Product> createProductCell(String emptyText) {
        return new ListCell<>() {
            @Override
            protected void updateItem(Product product, boolean empty) {
                super.updateItem(product, empty);
                if (empty || product == null) {
                    setText(emptyText);
                } else {
                    setText(String.format("%s - %s (%s)",
                            product.getType().getDisplayName(),
                            product.getVariant(),
                            Rupiah.format(product.getPrice())));
                }
            }
        };
    }

    /** The price as plain digits, ready to edit. */
    static String priceText(Product product) {
        return Long.toString(product.getPrice());
    }

    /** Shows how the typed price will be read. Informational only; saving does its own checks. */
    private static String describePrice(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        try {
            return "Will be saved as " + Rupiah.format(Rupiah.parsePositive(text));
        } catch (IllegalArgumentException e) {
            return e.getMessage();
        }
    }

    private void loadProducts() {
        productComboBox.getItems().clear();
        try {
            productComboBox.getItems().addAll(Database.getAllProducts());
        } catch (SQLException e) {
            AppLog.showError("Products not loaded", "The product list could not be loaded.\n\n" + e.getMessage(), e);
        }
    }

    private void setupProductSelectionListener() {
        productComboBox.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null) {
                selectedProduct = newVal;
                typeComboBox.setValue(newVal.getType());
                variantField.setText(newVal.getVariant());
                priceField.setText(priceText(newVal));
            }
        });
    }

    @FXML
    public void handleSaveChanges() {
        if (selectedProduct == null) {
            showAlert("Error", "Please select a product to edit.");
            return;
        }

        ProductType newType = typeComboBox.getValue();
        String newVariant = variantField.getText().trim();
        String priceText = priceField.getText().trim();

        // Validation
        if (newType == null) {
            showAlert("Error", "Please select a product type.");
            return;
        }
        if (newVariant.isEmpty()) {
            showAlert("Error", "Please enter a product variant.");
            return;
        }
        if (priceText.isEmpty()) {
            showAlert("Error", "Please enter a price.");
            return;
        }

        long newPrice;
        try {
            newPrice = Rupiah.parsePositive(priceText);
        } catch (IllegalArgumentException e) {
            showAlert("Error", "Price: " + e.getMessage());
            return;
        }

        try {
            // Update in place: same id, so sales history stays attached. Fails without changing anything
            Product updatedProduct = new Product(selectedProduct.getId(), newType, newVariant, newPrice);
            Database.updateProduct(updatedProduct);

            statusLabel.setText("Product updated successfully!");
            loadProducts(); // Refresh the product list
            clearFields();
        } catch (SQLException e) {
            showAlert("Error", "Error updating product: " + e.getMessage());
        }
    }

    private void clearFields() {
        productComboBox.setValue(null);
        typeComboBox.setValue(null);
        variantField.clear();
        priceField.clear();
        selectedProduct = null;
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

    private void showAlert(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }
}