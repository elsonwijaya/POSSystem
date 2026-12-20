package javafx.utils;

import database.Database;
import javafx.model.Receipt;

import java.io.File;

/** Prints a receipt on the thermal printer and keeps a PDF copy, for new sales and reprints alike. */
public final class ReceiptPrinting {

    private ReceiptPrinting() {}

    /** @return where the PDF copy was saved */
    public static String print(Receipt receipt) throws Exception {
        ThermalPrinter printer = new ThermalPrinter(receipt);

        String receiptDir = Database.getAppDirectory();
        new File(receiptDir).mkdirs();
        String fullPath = receiptDir + File.separator
                + Database.generateReceiptFileName("order" + receipt.getOrderId());
        printer.printReceipt(fullPath);

        printer.printToThermalPrinter();
        return fullPath;
    }
}
