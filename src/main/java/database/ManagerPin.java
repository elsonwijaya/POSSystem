package database;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.SQLException;
import java.util.Base64;

/**
 * The manager PIN that protects voiding orders. Only a salted PBKDF2 hash is stored, in the settings table.
 */
public final class ManagerPin {

    static final String SETTING = "manager_pin";
    private static final int ITERATIONS = 120_000;
    private static final int KEY_BITS = 256;

    private ManagerPin() {}

    /** A PIN is 4 to 8 digits. Returns a message to show, or null if it is fine. */
    public static String problemWith(String pin) {
        if (pin == null || !pin.matches("\\d{4,8}")) {
            return "The PIN must be 4 to 8 digits.";
        }
        return null;
    }

    public static boolean isSet() throws SQLException {
        return Database.getSetting(SETTING).isPresent();
    }

    /**
     * Sets a new PIN. If a PIN is already set, the current one must be given and correct.
     *
     * @throws IllegalArgumentException with a message for the user if the current PIN is wrong or the new one invalid
     */
    public static void change(String currentPin, String newPin) throws SQLException {
        if (isSet() && !verify(currentPin)) {
            throw new IllegalArgumentException("The current PIN is wrong.");
        }
        String problem = problemWith(newPin);
        if (problem != null) {
            throw new IllegalArgumentException(problem);
        }
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        Base64.Encoder b64 = Base64.getEncoder();
        Database.putSetting(SETTING, "pbkdf2-sha256$" + ITERATIONS + "$" + b64.encodeToString(salt) + "$"
                + b64.encodeToString(hash(newPin, salt, ITERATIONS)));
    }

    /** True if a PIN is set and this is it. */
    public static boolean verify(String pin) throws SQLException {
        if (pin == null) return false;
        String stored = Database.getSetting(SETTING).orElse(null);
        if (stored == null) return false;
        String[] parts = stored.split("\\$");
        if (parts.length != 4 || !parts[0].equals("pbkdf2-sha256")) {
            throw new SQLException("The stored manager PIN is unreadable.");
        }
        Base64.Decoder b64 = Base64.getDecoder();
        byte[] expected = b64.decode(parts[3]);
        byte[] actual = hash(pin, b64.decode(parts[2]), Integer.parseInt(parts[1]));
        return MessageDigest.isEqual(expected, actual);
    }

    private static byte[] hash(String pin, byte[] salt, int iterations) {
        try {
            PBEKeySpec spec = new PBEKeySpec(pin.toCharArray(), salt, iterations, KEY_BITS);
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("PBKDF2 is not available", e);
        }
    }
}
