package javafx.utils;

import atlantafx.base.theme.PrimerLight;
import javafx.application.Application;
import javafx.collections.ListChangeListener;
import javafx.scene.Scene;
import javafx.stage.PopupWindow;
import javafx.stage.Window;

/** Applies the app's look to every window, including dialogs and alerts. */
public final class Theme {

    private static final String APP_CSS = "/css/app.css";
    private static boolean installed = false;

    private Theme() {}

    public static void install() {
        if (installed) return;
        installed = true;

        Application.setUserAgentStylesheet(new PrimerLight().getUserAgentStylesheet());

        // Screens and dialogs each build their own Scene, so style them as their window opens
        Window.getWindows().addListener((ListChangeListener<Window>) change -> {
            while (change.next()) {
                for (Window window : change.getAddedSubList()) {
                    if (window instanceof PopupWindow) continue; // popups inherit their owner's styles
                    apply(window.getScene());
                    window.sceneProperty().addListener((obs, oldScene, newScene) -> apply(newScene));
                }
            }
        });
    }

    private static void apply(Scene scene) {
        if (scene == null) return;
        String css = Theme.class.getResource(APP_CSS).toExternalForm();
        if (!scene.getStylesheets().contains(css)) {
            scene.getStylesheets().add(0, css);
        }
    }
}
