package pl.michalbzowski.windband.application.command.composition;

/**
 * Display-name normalisation for voice roles in the tag→voice tree (drzewo tag → głosy).
 *
 * <p>The AI (and the librarian) often record the same voice twice under a key variant:
 * „Puzon 1 (Kl. Wiol)" and „Puzon 1" are ONE musical part in two transpositions. The merge
 * suggestion compares voices by their <b>key-suffix-stripped</b> name — this class is the single
 * source of that rule, shared by the suggestion badge (read path) and the explicit merge action
 * (write path), so both can never drift apart.</p>
 *
 * <p>Rules: trim; collapse inner whitespace runs to single spaces; strip a trailing parenthesised
 * suffix (repeatedly — „X (a) (b)" → „X"). Case and diacritics are PRESERVED (this is a display
 * name, not a matching key — matching keys live in {@code RoleInstrumentResolver.normalize}).</p>
 */
public final class VoiceNameNormalizer {

    private VoiceNameNormalizer() { }

    /** „Puzon 1 (Kl. Wiol)" → „Puzon 1"; „Flet 2" → „Flet 2"; null/blank → "". */
    public static String stripKeySuffix(String role) {
        if (role == null) {
            return "";
        }
        String s = role.trim().replaceAll("\\s+", " ");
        // Strip trailing parenthesised suffixes, one pass at a time („X (a) (b)" → „X").
        while (s.matches(".*\\([^()]*\\)$")) {
            s = s.replaceAll("\\s*\\([^()]*\\)$", "").trim();
        }
        return s;
    }

    /** Two voices are merge candidates when their key-stripped names agree (case-insensitive). */
    public static boolean sameVoiceName(String a, String b) {
        return stripKeySuffix(a).equalsIgnoreCase(stripKeySuffix(b));
    }
}
