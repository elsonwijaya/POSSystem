package javafx.utils;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class RupiahTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "15000        | 15000",
            "15.000       | 15000",
            "15,000       | 15000",
            "Rp 15.000    | 15000",
            "Rp15.000     | 15000",
            "rp. 15.000   | 15000",
            "'  15.000  ' | 15000",
            "1.500.000    | 1500000",
            "0            | 0",
            "999          | 999",
            "100.000      | 100000",
    })
    void acceptsWholeRupiah(String text, long expected) {
        assertEquals(expected, Rupiah.parse(text));
    }

    @ParameterizedTest
    @ValueSource(strings = {"-15000", "-15.000", "Rp -15.000", "Rp-1"})
    void rejectsNegatives(String text) {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> Rupiah.parse(text));
        assertTrue(e.getMessage().contains("negative"), e.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {"15.5", "15,50", "15.00", "1.50.000", "15.000,00", "1,500.000", "abc", "15 000",
            "15k", "Rp", ".000", "15."})
    void rejectsDecimalsAndJunk(String text) {
        assertThrows(IllegalArgumentException.class, () -> Rupiah.parse(text));
    }

    @Test
    void rejectsEmptyAndHuge() {
        assertThrows(IllegalArgumentException.class, () -> Rupiah.parse(""));
        assertThrows(IllegalArgumentException.class, () -> Rupiah.parse("   "));
        assertThrows(IllegalArgumentException.class, () -> Rupiah.parse(null));
        assertThrows(IllegalArgumentException.class, () -> Rupiah.parse("99999999999999999999999"));
        assertThrows(IllegalArgumentException.class, () -> Rupiah.parse("1000000000001"));
        assertEquals(Rupiah.MAX_AMOUNT, Rupiah.parse("1.000.000.000.000"));
    }

    @Test
    void pricesMustBePositive() {
        assertThrows(IllegalArgumentException.class, () -> Rupiah.parsePositive("0"));
        assertEquals(15000, Rupiah.parsePositive("15.000"));
    }

    @Test
    void formatsWithDots() {
        assertEquals("Rp 15.000", Rupiah.format(15000));
        assertEquals("Rp 1.500.000", Rupiah.format(1_500_000));
        assertEquals("Rp 0", Rupiah.format(0));
        assertEquals("Rp 999", Rupiah.format(999));
        assertEquals("Rp 1.000", Rupiah.format(1000));
        assertEquals("Rp 100.000", Rupiah.format(100_000));
        assertEquals("-15.000", Rupiah.group(-15_000));
        assertEquals("Rp 1.000.000.000.000", Rupiah.format(Rupiah.MAX_AMOUNT));
    }
}
