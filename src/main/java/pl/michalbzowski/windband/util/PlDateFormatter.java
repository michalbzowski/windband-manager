package pl.michalbzowski.windband.util;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Centralny format dat po polsku (issue #360) — jedno miejsce prawdy dla wszystkich
 * widoków, list i raportów: "piątek, 11 grudnia 2026". Wcześniej formaty się
 * przewijały między widokami ("piątek, 11 grudnia 2026" vs "01-11-2026"), co
 * zgłosziła QA produkcyjna; teraz szablony Thymeleaf wywołują tę funkcję statycznie przez
 * {@code T(pl.michalbzowski.windband.util.PlDateFormatter).full(data)} — analogicznie do
 * {@link ByteSizeFormatter}.
 *
 * <p>Lokale formaterów są jawne (język polski, nie {@code Locale.getDefault()}), więc wynik jest
 * deterministyczny niezależnie od ustawień JVM / serwera. Null oddaje "-" zamiast rzucić,
 * żeby brakująca data nigdy nie łamała szablonu.</p>
 */
public final class PlDateFormatter {

    private static final Locale PL = Locale.forLanguageTag("pl");
    private static final DateTimeFormatter FULL_DATE = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", PL);
    private static final DateTimeFormatter FULL_DATE_TIME = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy HH:mm", PL);

    private PlDateFormatter() {
        // utility — no instances
    }

    /**
     * Spójny format pełnej daty po polsku: "piątek, 11 grudnia 2026". Null → "-"
     * (brakująca data w danych źródłowych musi być renderowalna, nie łamiąca szablonu).
     */
    public static String full(LocalDate date) {
        if (date == null) {
            return "-";
        }
        return FULL_DATE.format(date);
    }

    /**
     * Godzina i minuta są dołączone do pełnej daty: "piątek, 11 grudnia 2026 18:30". Null → "-".
     */
    public static String full(LocalDateTime dateTime) {
        if (dateTime == null) {
            return "-";
        }
        return FULL_DATE_TIME.format(dateTime);
    }

    /**
     * Moment czasu (Instant) konwertowany w systemowym strefie czasu — spójnie z dotychczasowym
     * konwencją szablonów (<code>#temporals.format(x, ...)</code> korzysta ze strefy domyślnej JVM).
     * Null → "-".
     */
    public static String full(Instant instant) {
        if (instant == null) {
            return "-";
        }
        return FULL_DATE_TIME.format(instant.atZone(ZoneId.systemDefault()).toLocalDateTime());
    }
}
