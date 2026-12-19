package javafx.controller;

import database.ManagerPin;
import javafx.geometry.Insets;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.sql.SQLException;

/** Shop settings: the manager PIN that protects voiding orders. */
public final class SettingsDialog {

    private SettingsDialog() {}

    public static void show(Window owner) {
        boolean pinSet;
        try {
            pinSet = ManagerPin.isSet();
        } catch (SQLException e) {
            error(owner, "Could not read settings: " + e.getMessage());
            return;
        }

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle("Settings");
        dialog.setHeaderText("Manager PIN");

        PasswordField current = new PasswordField();
        current.setPromptText("Current PIN");
        PasswordField first = new PasswordField();
        first.setPromptText("New PIN (4 to 8 digits)");
        PasswordField second = new PasswordField();
        second.setPromptText("Repeat new PIN");

        VBox content = new VBox(10);
        content.setPadding(new Insets(8, 24, 16, 24));
        content.setPrefWidth(420);
        Label explain = new Label(pinSet
                ? "The PIN is needed to void an order. Enter the current PIN to change it."
                : "No PIN is set yet. Set one so that orders can only be voided by a manager.");
        explain.setWrapText(true);
        content.getChildren().add(explain);
        if (pinSet) content.getChildren().add(current);
        content.getChildren().addAll(first, second);
        dialog.getDialogPane().setContent(content);

        ButtonType save = new ButtonType(pinSet ? "Change PIN" : "Set PIN", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(save, ButtonType.CLOSE);

        // Keep the dialog open until the PIN is saved or the user closes it
        dialog.getDialogPane().lookupButton(save).addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            if (!first.getText().equals(second.getText())) {
                error(owner, "The new PINs don't match.");
                event.consume();
                return;
            }
            try {
                ManagerPin.change(current.getText(), first.getText());
            } catch (IllegalArgumentException e) {
                error(owner, e.getMessage());
                event.consume();
            } catch (SQLException e) {
                error(owner, "Could not save the PIN: " + e.getMessage());
                event.consume();
            }
        });

        dialog.showAndWait().filter(button -> button == save).ifPresent(button -> {
            Alert done = new Alert(Alert.AlertType.INFORMATION, "Manager PIN saved.");
            done.initOwner(owner);
            done.setHeaderText(null);
            done.showAndWait();
        });
    }

    private static void error(Window owner, String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR, message);
        alert.initOwner(owner);
        alert.setHeaderText(null);
        alert.showAndWait();
    }
}
