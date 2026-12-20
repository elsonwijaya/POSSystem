package javafx.utils;

import database.Database;
import javafx.concurrent.Task;
import javafx.model.Receipt;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Saves a PDF copy of a receipt and prints it on the receipt printer, for new sales and reprints alike.
 * The PDF is saved first, so there is a copy even when the printer is off or out of paper.
 */
public final class ReceiptPrinting {

    /** Settings key holding the receipt printer's name; empty or missing means the system default printer. */
    public static final String PRINTER_SETTING = "receipt_printer";

    private static final Logger LOG = Logger.getLogger(ReceiptPrinting.class.getName());

    private ReceiptPrinting() {}

    /** Thrown when the PDF was saved but printing failed. */
    public static final class PrintFailedException extends Exception {
        private final Path pdf;

        PrintFailedException(Path pdf, Exception cause) {
            super(cause.getMessage(), cause);
            this.pdf = pdf;
        }

        public Path pdf() {
            return pdf;
        }
    }

    /**
     * Saves the PDF and prints. Blocks while the printer is talking, so call it off the UI thread
     * (see {@link #printInBackground}).
     *
     * @return where the PDF copy was saved
     */
    public static Path print(Receipt receipt) throws Exception {
        ThermalPrinter printer = new ThermalPrinter(receipt);
        Path pdf = Paths.get(Database.getAppDirectory(),
                Database.generateReceiptFileName("order" + receipt.getOrderId()));
        printer.savePdf(pdf);
        LOG.info("Saved receipt for order #" + receipt.getOrderId() + " to " + pdf);

        try {
            printer.printToThermalPrinter(Database.getSetting(PRINTER_SETTING).orElse(""));
        } catch (Exception e) {
            throw new PrintFailedException(pdf, e);
        }
        return pdf;
    }

    /**
     * Prints on a background thread so the screen stays responsive while the printer works.
     * Both callbacks run on the UI thread.
     */
    public static void printInBackground(Receipt receipt, Consumer<Path> onPrinted, Consumer<Throwable> onFailed) {
        Task<Path> task = new Task<>() {
            @Override
            protected Path call() throws Exception {
                return print(receipt);
            }
        };
        task.setOnSucceeded(e -> onPrinted.accept(task.getValue()));
        task.setOnFailed(e -> {
            LOG.log(Level.SEVERE, "Printing order #" + receipt.getOrderId() + " failed", task.getException());
            onFailed.accept(task.getException());
        });
        Thread thread = new Thread(task, "receipt-printer");
        thread.setDaemon(true);
        thread.start();
    }

    /** A message for the user about a failed print. */
    public static String describeFailure(Throwable error) {
        if (error instanceof PrintFailedException failed) {
            return "The receipt could not be printed: " + failed.getMessage()
                    + "\n\nA PDF copy was saved to:\n" + failed.pdf();
        }
        return "The receipt could not be saved or printed: " + error.getMessage();
    }
}
