package javafx.utils;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads and formats rupiah amounts the Indonesian way, e.g. "Rp 25.000". */
public final class Rupiah {

    /** No real price or payment comes near this; anything bigger is a typo. */
    public static final long MAX_AMOUNT = 1_000_000_000_000L; // Rp 1 trillion

    // Optional "Rp" prefix, then either plain digits or digits grouped in threes by "." (or ",", which
    // people also type for thousands). Rupiah have no cents, so anything else is not accepted
    private static final Pattern AMOUNT = Pattern.compile(
            "(?i)^(?:rp\\.?\\s*)?(\\d+|\\d{1,3}(?:\\.\\d{3})+|\\d{1,3}(?:,\\d{3})+)$");

    private Rupiah() {}

    public static String format(long amount) {
        return "Rp " + group(amount);
    }

    /**
     * Digits grouped with dots, e.g. 25000 becomes "25.000". Done by hand rather than with the id-ID locale:
     * the installed app's trimmed Java runtime has no Indonesian locale data and would print "25,000".
     */
    public static String group(long amount) {
        String digits = Long.toString(Math.abs(amount));
        StringBuilder out = new StringBuilder(digits.length() + digits.length() / 3 + 1);
        int lead = digits.length() % 3 == 0 ? 3 : digits.length() % 3;
        out.append(digits, 0, lead);
        for (int i = lead; i < digits.length(); i += 3) {
            out.append('.').append(digits, i, i + 3);
        }
        return amount < 0 ? "-" + out : out.toString();
    }

    /**
     * Reads a typed rupiah amount. Accepts "15000", "15.000", "15,000", "Rp 15.000" and "Rp15.000".
     * Rejects negative amounts, decimals ("15.5", "15,50"), badly grouped numbers ("1.50.000") and
     * anything else, with a message that can be shown to the cashier as is.
     *
     * @throws IllegalArgumentException if the text is not a whole, non-negative rupiah amount
     */
    public static long parse(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("Please enter an amount.");
        }
        String trimmed = text.strip();
        if (trimmed.startsWith("-") || trimmed.matches("(?i)^rp\\.?\\s*-.*")) {
            throw new IllegalArgumentException("Amount can't be negative.");
        }
        Matcher m = AMOUNT.matcher(trimmed);
        if (!m.matches()) {
            throw new IllegalArgumentException("\"" + trimmed + "\" is not a valid amount. "
                    + "Use whole rupiah, for example 15000 or 15.000.");
        }
        String digits = m.group(1).replace(".", "").replace(",", "");
        // Longer than MAX_AMOUNT's digits can't fit; avoids overflow in parseLong
        if (digits.replaceFirst("^0+(?=\\d)", "").length() > 13 || Long.parseLong(digits) > MAX_AMOUNT) {
            throw new IllegalArgumentException("Amount is too large.");
        }
        return Long.parseLong(digits);
    }

    /** Like {@link #parse} but also rejects zero, for prices. */
    public static long parsePositive(String text) {
        long amount = parse(text);
        if (amount == 0) {
            throw new IllegalArgumentException("Amount must be more than Rp 0.");
        }
        return amount;
    }
}
