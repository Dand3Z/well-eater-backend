package pl.well_eater.security.service;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;

/** Names that must not belong to a self-registered account. */
public final class ReservedUsernames {

    /** Author of shared catalogue products; also the database default of foods.added_by. */
    public static final String SYSTEM = "system";

    private static final Set<String> RESERVED = Set.of(
            SYSTEM, "admin", "administrator", "root", "moderator", "support", "welleater");

    private ReservedUsernames() {
    }

    /** Ignores case, accents and separators, because the database also treats e.g. "System" and "system" as equal. */
    public static boolean isReserved(String username) {
        return RESERVED.contains(normalize(username));
    }

    public static boolean isSystem(String username) {
        return SYSTEM.equals(normalize(username));
    }

    private static String normalize(String username) {
        return Normalizer.normalize(username, Normalizer.Form.NFKD)
                .replaceAll("[^\\p{L}\\p{N}]", "")
                .toLowerCase(Locale.ROOT);
    }
}
