package javafx.utils;

import com.github.anastaciocintra.escpos.EscPos;
import com.github.anastaciocintra.escpos.EscPosConst;
import com.github.anastaciocintra.escpos.Style;
import com.github.anastaciocintra.output.PrinterOutputStream;
import javafx.model.Receipt;

import javax.print.PrintService;
import javax.print.PrintServiceLookup;
import javax.print.attribute.HashPrintRequestAttributeSet;
import javax.print.attribute.standard.Destination;
import java.awt.*;
import java.awt.print.PageFormat;
import java.awt.print.Paper;
import java.awt.print.Printable;
import java.awt.print.PrinterJob;
import java.io.File;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

public class ThermalPrinter implements Printable {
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
        return String.format("Rp %,d", amount);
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
            lines.add(rightAlign(String.format("%dx%,d = %s", line.quantity(), line.unitPrice(), money(line.total()))));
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

    public void printToThermalPrinter() throws Exception {
        try {
            PrintService printService = PrintServiceLookup.lookupDefaultPrintService();
            if (printService == null) throw new Exception("No printer found");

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
                escpos.writeLF(extraSmallStyle, String.format("%dx%,d = %s",
                        line.quantity(), line.unitPrice(), money(line.total())));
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

    private String centerText(String text) {
        if (text.length() >= CHAR_WIDTH) return text;
        int spaces = (CHAR_WIDTH - text.length()) / 2;
        return " ".repeat(spaces) + text;
    }

    private String rightAlign(String text) {
        if (text.length() >= CHAR_WIDTH) return text;
        return " ".repeat(CHAR_WIDTH - text.length()) + text;
    }

    // PDF Printing and Generation methods remain unchanged...
    @Override
    public int print(Graphics graphics, PageFormat pageFormat, int pageIndex) {
        if (pageIndex > 0) return NO_SUCH_PAGE;

        Graphics2D g2d = (Graphics2D) graphics;
        g2d.translate(pageFormat.getImageableX(), pageFormat.getImageableY());

        Font font = new Font(Font.MONOSPACED, Font.PLAIN, 8);
        g2d.setFont(font);

        float y = g2d.getFontMetrics().getHeight();

        for (String line : lines) {
            g2d.drawString(line, 0, y);
            y += g2d.getFontMetrics().getHeight();
        }

        return PAGE_EXISTS;
    }

    public void printReceipt(String outputPath) throws Exception {
        generateReceiptContent();

        PrinterJob job = PrinterJob.getPrinterJob();
        PageFormat pageFormat = job.defaultPage();
        Paper paper = new Paper();

        double width = PRINTER_WIDTH_MM * POINTS_PER_MM;
        double height = (lines.size() + 5) * 12;
        paper.setSize(width, height);
        paper.setImageableArea(0, 0, width, height);

        pageFormat.setPaper(paper);
        pageFormat.setOrientation(PageFormat.PORTRAIT);
        job.setPrintable(this, pageFormat);

        HashPrintRequestAttributeSet attributes = new HashPrintRequestAttributeSet();
        attributes.add(new Destination(new File(outputPath).toURI()));

        job.print(attributes);
    }
}