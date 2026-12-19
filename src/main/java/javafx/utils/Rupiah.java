package javafx.utils;

import java.util.Locale;

/** Formats amounts for the screen the Indonesian way, e.g. "Rp 25.000". */
public final class Rupiah {

    private static final Locale INDONESIA = new Locale("id", "ID");

    private Rupiah() {}

    public static String format(double amount) {
        return String.format(INDONESIA, "Rp %,d", (long) amount);
    }
}
