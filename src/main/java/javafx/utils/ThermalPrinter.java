package javafx.utils;

import com.github.anastaciocintra.escpos.EscPos;
import com.github.anastaciocintra.escpos.Style;
import com.github.anastaciocintra.output.PrinterOutputStream;
import javafx.model.Receipt;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

import javax.print.PrintService;
import javax.print.PrintServiceLookup;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

public class ThermalPrinter {
    private static final int PRINTER_WIDTH_MM = 58;
    private static final int CHAR_WIDTH = 32;
    private static final float POINTS_PER_MM = 72f / 25.4f;
    private List<String> lines;
    private Receipt receipt;

    public ThermalPrinter(Receipt receipt) {
        this.receipt = receipt;
        this.lines = new ArrayList<>();
    }

    private static final DateTimeFormatter RECEIPT_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private static String money(long amount) {
        return Rupiah.format(amount);
    }

    /** The totals block, shared by the paper and PDF receipts so they can't disagree. */
    private List<String> totalLines() {
        List<String> out = new ArrayList<>();
        out.add(String.format("Subtotal: %s", money(receipt.getSubtotal())));
        if (receipt.getDiscount() > 0) {
            out.add(String.format("%s: -%s", receipt.getDiscountDescription(), money(receipt.getDiscount())));
        }
        out.add(String.format("TOTAL: %s", money(receipt.getTotal())));
        if (receipt.getPaymentMethod() != null) {
            out.add(String.format("%s: %s", receipt.getPaymentMethod().getDisplayName(),
                    money(receipt.getAmountReceived())));
            out.add(String.format("Change: %s", money(receipt.getChange())));
        }
        return out;
    }

    private String orderLine() {
        return "Order #" + receipt.getOrderId();
    }

    private String dateLine() {
        return "Date: " + receipt.getLocalDateTime().format(RECEIPT_TIME);
    }

    private void generateReceiptContent() {
        String separator = "-".repeat(CHAR_WIDTH);
        lines.clear();

        // Header
        lines.add(centerText(receipt.getBusinessName()));
        lines.add(centerText(receipt.getSlogan()));
        lines.add(centerText("Instagram: " + receipt.getInstagram()));
        lines.add(separator);
        lines.add(centerText("INVOICE"));
        lines.add(centerText(orderLine()));
        lines.add(separator);

        lines.add(String.format("%-22s%10s", "Description", "Amount"));
        lines.add(separator);

        for (Receipt.Line line : receipt.getLines()) {
            lines.add(line.name());
            lines.add(rightAlign(line.quantity() + "x" + Rupiah.group(line.unitPrice()) + " = " + money(line.total())));
        }

        lines.add(separator);
        totalLines().forEach(text -> lines.add(rightAlign(text)));
        lines.add(separator);
        lines.add(separator);

        lines.add(dateLine());
        lines.add("");
        lines.add(centerText("Thank you for your purchase!"));
        lines.add("");
        lines.add(centerText("Best served cold"));
        lines.add(centerText("Please keep refrigerated"));
    }

    /** Prints on the receipt printer chosen in Settings, or the system default printer if none is chosen. */
    public void printToThermalPrinter(String printerName) throws Exception {
        PrintService printService = findPrinter(printerName);
        try {

            PrinterOutputStream printerOS = new PrinterOutputStream(printService);
            EscPos escpos = new EscPos(printerOS);

            Style centerStyle = new Style().setJustification(Style.Justification.Center);
            Style rightStyle = new Style().setJustification(Style.Justification.Right);
            Style titleStyle = new Style().setJustification(Style.Justification.Center).setFontSize(Style.FontSize._2, Style.FontSize._2);
            Style extraSmallStyle = new Style().setJustification(Style.Justification.Left_Default).setFontSize(Style.FontSize._1, Style.FontSize._1).setFontName(Style.FontName.Font_B);

            // Header
            escpos.writeLF(titleStyle, receipt.getBusinessName())
                    .writeLF(extraSmallStyle, receipt.getSlogan())
                    .writeLF(extraSmallStyle, "Instagram: " + receipt.getInstagram())
                    .writeLF(centerStyle, "-".repeat(32))
                    .writeLF(centerStyle, "INVOICE")
                    .writeLF(centerStyle, orderLine())
                    .writeLF(centerStyle, "-".repeat(32));

            // Description and Amount headers
            escpos.writeLF(extraSmallStyle, String.format("%-22s%10s", "Description", "Amount"))
                    .writeLF(centerStyle, "-".repeat(32));

            List<Receipt.Line> items = receipt.getLines();
            for (int i = 0; i < items.size(); i++) {
                Receipt.Line line = items.get(i);
                escpos.writeLF(extraSmallStyle, line.name());
                escpos.writeLF(extraSmallStyle, line.quantity() + "x" + Rupiah.group(line.unitPrice()) + " = " + money(line.total()));
                if (i < items.size() - 1) {
                    escpos.feed(1);
                }
            }

            escpos.writeLF(centerStyle, "-".repeat(32));
            for (String text : totalLines()) {
                escpos.writeLF(rightStyle, text);
            }

            escpos.writeLF(centerStyle, "-".repeat(32))
                    .writeLF(centerStyle, "-".repeat(32));

            escpos.writeLF(extraSmallStyle, dateLine())
                    .feed(1);

            escpos.writeLF(centerStyle, "Thank you for your purchase!")
                    .feed(1)
                    .writeLF(centerStyle, "Best served cold")
                    .writeLF(centerStyle, "Please keep refrigerated")
                    .feed(3)
                    .cut(EscPos.CutMode.FULL);

            escpos.close();
            printerOS.close();

        } catch (Exception e) {
            throw new Exception("Failed to print to thermal printer: " + e.getMessage(), e);
        }
    }

    /**
     * The printer with this name, or the default printer if the name is empty.
     *
     * @throws Exception with a message for the user if it can't be found
     */
    public static PrintService findPrinter(String printerName) throws Exception {
        if (printerName == null || printerName.isBlank()) {
            PrintService service = PrintServiceLookup.lookupDefaultPrintService();
            if (service == null) {
                throw new Exception("No default printer is set. Choose the receipt printer in Settings.");
            }
            return service;
        }
        for (PrintService service : PrintServiceLookup.lookupPrintServices(null, null)) {
            if (service.getName().equals(printerName)) return service;
        }
        throw new Exception("Printer \"" + printerName + "\" was not found. Check it is connected and switched on, "
                + "or choose another printer in Settings.");
    }

    /** Names of all installed printers, for the Settings screen. */
    public static List<String> printerNames() {
        List<String> names = new ArrayList<>();
        for (PrintService service : PrintServiceLookup.lookupPrintServices(null, null)) {
            names.add(service.getName());
        }
        return names;
    }

    private String centerText(String text) {
        if (text.length() >= CHAR_WIDTH) return text;
        int spaces = (CHAR_WIDTH - text.length()) / 2;
        return " ".repeat(spaces) + text;
    }

    private String rightAlign(String text) {
        if (text.length() >= CHAR_WIDTH) return text;
        return " ".repeat(CHAR_WIDTH - text.length()) + text;
    }

    /** The receipt as plain text lines, 32 characters wide, as saved in the PDF copy. */
    public List<String> textLines() {
        generateReceiptContent();
        return List.copyOf(lines);
    }

    /**
     * Saves the receipt as a PDF on 58 mm paper. Written directly with PDFBox, so it doesn't depend on any
     * printer being installed or on which printer is the default.
     */
    public void savePdf(Path outputPath) throws IOException {
        generateReceiptContent();
        PDType1Font font = new PDType1Font(Standard14Fonts.FontName.COURIER);
        float fontSize = 7f;          // Courier at 7 pt fits 32 characters in 58 mm with margins
        float leading = fontSize * 1.25f;
        float margin = 8f;
        float width = PRINTER_WIDTH_MM * POINTS_PER_MM;
        float height = margin * 2 + leading * (lines.size() + 1);

        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(new PDRectangle(width, height));
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.beginText();
                content.setFont(font, fontSize);
                content.setLeading(leading);
                content.newLineAtOffset(margin, height - margin - fontSize);
                for (String line : lines) {
                    content.showText(encodable(font, line));
                    content.newLine();
                }
                content.endText();
            }
            Files.createDirectories(outputPath.toAbsolutePath().getParent());
            document.save(outputPath.toFile());
        }
    }

    /** The built-in PDF fonts only cover Western European characters; others are shown as "?". */
    private static String encodable(PDType1Font font, String text) {
        StringBuilder out = new StringBuilder(text.length());
        text.codePoints().forEach(cp -> {
            String ch = new String(Character.toChars(cp));
            try {
                font.encode(ch);
                out.append(ch);
            } catch (IOException | IllegalArgumentException e) {
                out.append('?');
            }
        });
        return out.toString();
    }
}
