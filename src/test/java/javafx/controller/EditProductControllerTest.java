package javafx.controller;

import javafx.model.Product;
import javafx.model.ProductType;
import javafx.utils.Rupiah;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EditProductControllerTest {

    // 1.5.0 threw here, so choosing a product left the price field blank
    @Test
    void priceFieldShowsTheProductsPriceAndReadsBackUnchanged() {
        String text = EditProductController.priceText(new Product(ProductType.TART, "Lemon", 32_000));
        assertEquals("32000", text);
        assertEquals(32_000, Rupiah.parsePositive(text));
    }
}
