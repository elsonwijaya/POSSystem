package javafx.utils;

import javafx.model.Order;
import javafx.model.Payment;
import javafx.model.Product;
import javafx.model.ProductType;
import javafx.model.Receipt;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ThermalPrinterTest {

    @TempDir
    Path dir;

    private Receipt discountedCashReceipt() {
        Order order = new Order();
        order.addItem(new Product(1, ProductType.CUBE_CAKE, "Matcha", 100_000), 2);
        order.addItem(new Product(2, ProductType.TART, "Lemon \u2603", 50_000), 2); // snowman isn't in the PDF font
        return Receipt.forSale(42, Instant.parse("2026-06-01T03:00:00Z"), order, Payment.cash(300_000, order.getTotal()));
    }

    @Test
    void receiptShowsOrderNumberDiscountAndFinalTotal() {
        List<String> lines = new ThermalPrinter(discountedCashReceipt()).textLines();
        String text = String.join("\n", lines);

        assertTrue(text.contains("Order #42"), text);
        assertTrue(text.contains("Subtotal: Rp 300.000"), text);
        assertTrue(text.contains("Discount (5%): -Rp 15.000"), text);
        assertTrue(text.contains("TOTAL: Rp 285.000"), text);
        assertTrue(text.contains("Cash: Rp 300.000"), text);
        assertTrue(text.contains("Change: Rp 15.000"), text);
        assertTrue(text.contains("2x100.000 = Rp 200.000"), text);
    }

    @Test
    void oldOrderWithoutPaymentOmitsPaymentLines() {
        Receipt old = new Receipt(7, Instant.now(), List.of(new Receipt.Line("Tart - Lemon", 1, 22_000)),
                22_000, 0, 0, 22_000, null, null, null);
        String text = String.join("\n", new ThermalPrinter(old).textLines());
        assertTrue(text.contains("TOTAL: Rp 22.000"), text);
        assertFalse(text.contains("Change"), text);
        assertFalse(text.contains("Discount"), text);
    }

    @Test
    void pdfIsARealPdfWithTheReceiptText() throws Exception {
        Path pdf = dir.resolve("sub").resolve("order42.pdf");
        new ThermalPrinter(discountedCashReceipt()).savePdf(pdf);

        byte[] bytes = Files.readAllBytes(pdf);
        assertEquals("%PDF", new String(bytes, 0, 4));
        try (PDDocument doc = Loader.loadPDF(bytes)) {
            assertEquals(1, doc.getNumberOfPages());
            String text = new PDFTextStripper().getText(doc);
            assertTrue(text.contains("Order #42"), text);
            assertTrue(text.contains("TOTAL: Rp 285.000"), text);
            assertTrue(text.contains("Lemon ?"), text);
        }
    }
}
