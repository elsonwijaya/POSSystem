package javafx.controller;

import database.Database;
import javafx.event.ActionEvent;
import javafx.geometry.Insets;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import javafx.utils.AppLog;
import javafx.utils.ReceiptPrinting;
import javafx.utils.ThermalPrinter;

import java.sql.SQLException;
import java.util.List;

/** Shop settings: which printer prints receipts. */
public final class SettingsDialog {

    private static final String DEFAULT_PRINTER = "System default printer";

    private SettingsDialog() {}

    public static void show(Window owner) {
        String savedPrinter;
        try {
            savedPrinter = Database.getSetting(ReceiptPrinting.PRINTER_SETTING).orElse("");
        } catch (SQLException e) {
            AppLog.showError("Settings", "Could not read settings: " + e.getMessage(), e);
            return;
        }

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle("Settings");
        dialog.setHeaderText("Settings");

        // Receipt printer
        ComboBox<String> printer = new ComboBox<>();
        printer.getItems().add(DEFAULT_PRINTER);
        List<String> installed = ThermalPrinter.printerNames();
        printer.getItems().addAll(installed);
        if (!savedPrinter.isEmpty() && !installed.contains(savedPrinter)) {
            printer.getItems().add(savedPrinter); // keep showing it even while it's unplugged
        }
        printer.setValue(savedPrinter.isEmpty() ? DEFAULT_PRINTER : savedPrinter);
        printer.setMaxWidth(Double.MAX_VALUE);

        VBox content = new VBox(10);
        content.setPadding(new Insets(8, 24, 16, 24));
        content.setPrefWidth(440);
        content.getChildren().addAll(
                section("Receipt printer"),
                wrapped("Receipts print here. A PDF copy is always saved as well."),
                printer);
        dialog.getDialogPane().setContent(content);

        ButtonType save = new ButtonType("Save", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(save, ButtonType.CANCEL);

        // Keep the dialog open if saving fails
        dialog.getDialogPane().lookupButton(save).addEventFilter(ActionEvent.ACTION, event -> {
            try {
                String chosen = DEFAULT_PRINTER.equals(printer.getValue()) ? "" : printer.getValue();
                Database.putSetting(ReceiptPrinting.PRINTER_SETTING, chosen);
            } catch (SQLException e) {
                AppLog.showError("Settings", "Could not save settings: " + e.getMessage(), e);
                event.consume();
            }
        });

        dialog.showAndWait();
    }

    private static Label section(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("section-title");
        return label;
    }

    private static Label wrapped(String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        return label;
    }
}
