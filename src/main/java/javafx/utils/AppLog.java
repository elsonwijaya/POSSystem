package javafx.utils;

import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.scene.control.TextArea;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.logging.FileHandler;
import java.util.logging.Level;
import java.util.logging.LogManager;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

/**
 * Logging to rotating files in %APPDATA%\POSSystem\logs (pos-0.log is the newest, up to 5 files of 1 MB),
 * plus a last-resort handler that logs and shows any error nobody caught.
 */
public final class AppLog {

    private static final Logger ROOT = Logger.getLogger("");
    private static final Logger LOG = Logger.getLogger(AppLog.class.getName());
    private static Path logDirectory;

    private AppLog() {}

    public static Path logDirectory() {
        String appData = System.getenv("APPDATA");
        String base = appData != null ? appData : System.getProperty("user.home");
        return Paths.get(base, "POSSystem", "logs");
    }

    /** Sets up file logging and the uncaught exception handler. Safe to call more than once. */
    public static synchronized void init() {
        if (logDirectory != null) return;
        System.setProperty("java.util.logging.SimpleFormatter.format",
                "%1$tF %1$tT %4$-7s %3$s: %5$s%6$s%n");
        logDirectory = logDirectory();
        try {
            Files.createDirectories(logDirectory);
            LogManager.getLogManager().reset();
            FileHandler file = new FileHandler(
                    logDirectory.resolve("pos-%g.log").toString(), 1_000_000, 5, true);
            file.setEncoding(StandardCharsets.UTF_8.name());
            file.setFormatter(new SimpleFormatter());
            file.setLevel(Level.INFO);
            ROOT.addHandler(file);
            ROOT.setLevel(Level.INFO);
        } catch (IOException e) {
            // Keep running without a log file rather than not at all
            System.err.println("Could not open log file in " + logDirectory + ": " + e);
        }

        // Older code prints to the console; keep those messages in the log too
        System.setOut(new PrintStream(new LogStream(System.out, Logger.getLogger("stdout"), Level.INFO), true, StandardCharsets.UTF_8));
        System.setErr(new PrintStream(new LogStream(System.err, Logger.getLogger("stderr"), Level.WARNING), true, StandardCharsets.UTF_8));

        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            LOG.log(Level.SEVERE, "Uncaught error on thread " + thread.getName(), error);
            showError("Unexpected error",
                    "Something went wrong: " + error + "\n\nThe details were saved in the log folder:\n" + logDirectory,
                    error);
        });
        LOG.info("Logging to " + logDirectory);
    }

    /** Logs the error and shows it to the user, from any thread. */
    public static void showError(String title, String message, Throwable error) {
        if (error != null) {
            LOG.log(Level.SEVERE, title + ": " + message, error);
        } else {
            LOG.severe(title + ": " + message);
        }
        Runnable show = () -> {
            try {
                Alert alert = new Alert(Alert.AlertType.ERROR);
                alert.setTitle(title);
                alert.setHeaderText(null);
                alert.setContentText(message);
                if (error != null) {
                    StringWriter trace = new StringWriter();
                    error.printStackTrace(new PrintWriter(trace));
                    TextArea details = new TextArea(trace.toString());
                    details.setEditable(false);
                    details.setWrapText(false);
                    alert.getDialogPane().setExpandableContent(details);
                }
                alert.showAndWait();
            } catch (RuntimeException e) {
                LOG.log(Level.SEVERE, "Could not show error dialog", e);
            }
        };
        try {
            if (Platform.isFxApplicationThread()) {
                show.run();
            } else {
                Platform.runLater(show);
            }
        } catch (IllegalStateException toolkitNotRunning) {
            // No UI (e.g. during startup or tests); the log has it
        }
    }

    /** Passes console output through and logs each complete line. */
    private static final class LogStream extends OutputStream {
        private final OutputStream console;
        private final Logger logger;
        private final Level level;
        private final ByteArrayOutputStream line = new ByteArrayOutputStream();

        LogStream(OutputStream console, Logger logger, Level level) {
            this.console = console;
            this.logger = logger;
            this.level = level;
        }

        @Override
        public synchronized void write(int b) throws IOException {
            console.write(b);
            if (b == '\n') {
                flushLine();
            } else if (b != '\r') {
                line.write(b);
            }
        }

        @Override
        public synchronized void flush() throws IOException {
            console.flush();
        }

        private void flushLine() {
            if (line.size() > 0) {
                logger.log(level, line.toString(StandardCharsets.UTF_8));
                line.reset();
            }
        }
    }

    /** For messages that should go to the log file only. */
    public static Logger logger(Class<?> type) {
        return Logger.getLogger(type.getName());
    }

    static File currentLogFile() {
        return logDirectory == null ? null : logDirectory.resolve("pos-0.log").toFile();
    }
}
