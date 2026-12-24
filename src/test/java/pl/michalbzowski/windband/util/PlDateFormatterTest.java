package pl.michalbzowski.windband.util;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.TimeZone;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unitowe testy {@link PlDateFormatter} — bramka PIT na pakiecie util (jako
 * uzupełnienie do ByteSizeFormatterTest): pokryte są formaty daty/poro, gałąże null i
 * niezależność od domyślnego locale JVM. Data 11.12.2026 = piątek, 1.1.2024 = poniedziałek
 * (fakty kalendarzowe), więc asercje są bezwzględne, a nie cyrkularne przez formatter.
 */
class PlDateFormatterTest {

    private Locale defaultLocaleBackup;

    @AfterEach
    void restoreDefaultLocale() {
        if (defaultLocaleBackup != null) {
            Locale.setDefault(defaultLocaleBackup);
        }
    }

    @ParameterizedTest
    @CsvSource({
            "2026-12-11, 'piątek, 11 grudnia 2026'",     // przykład z QA: pełna data PL
            "2024-01-01, 'poniedziałek, 1 stycznia 2024'", // granica roku + styczeń
            "2000-02-29, 'wtorek, 29 lutego 2000'",        // rok przestępny (29 luty istnieje)
            "2026-03-26, 'czwartek, 26 marca 2026'",       // miesiąc "marca" (dopełniacz CLDR PL)
    })
    void fullDataPoPolsku(String isoDate, String expected) {
        assertThat(PlDateFormatter.full(LocalDate.parse(isoDate))).isEqualTo(expected);
    }

    @Test
    void fullPoraDodajeGodzineIMinute() {
        assertThat(PlDateFormatter.full(LocalDateTime.of(2026, 12, 11, 18, 30)))
                .isEqualTo("piątek, 11 grudnia 2026 18:30");
        // zerowanie pory — bez domyślnego "stosu" (np. "08:00")
        assertThat(PlDateFormatter.full(LocalDateTime.of(2024, 1, 1, 8, 5)))
                .isEqualTo("poniedziałek, 1 stycznia 2024 08:05");
    }

    @Test
    void nullOddajeMinusZamiastRzucic() {
        assertThat(PlDateFormatter.full((LocalDate) null)).isEqualTo("-");
        assertThat(PlDateFormatter.full((LocalDateTime) null)).isEqualTo("-");
    }

    @Test
    void wynikNieUzaleznionyOdDomyelnegoLocaleJVM() {
        defaultLocaleBackup = Locale.getDefault();
        Locale.setDefault(Locale.US);
        assertThat(PlDateFormatter.full(LocalDate.of(2026, 12, 11)))
                .as("format PL musi być niezależny od Locale.US (mutant: usunięty locale)")
                .isEqualTo("piątek, 11 grudnia 2026");
        Locale.setDefault(Locale.GERMANY);
        assertThat(PlDateFormatter.full(LocalDateTime.of(2024, 1, 1, 8, 5)))
                .isEqualTo("poniedziałek, 1 stycznia 2024 08:05");
    }

    @Test
    void fullInstantKonwertujeWStrefieDomyslnejJVM() {
        defaultLocaleBackup = Locale.getDefault();
        TimeZone original = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/Warsaw"));
            // 17:30 UTC zimą = 18:30 CET — deterministyczne niezależnie od środowiska testowego.
            assertThat(PlDateFormatter.full(java.time.Instant.parse("2026-12-11T17:30:00Z")))
                    .isEqualTo("piątek, 11 grudnia 2026 18:30");
            // letnia strefa (CEST, +2) — ta sama zasada konwersji.
            assertThat(PlDateFormatter.full(java.time.Instant.parse("2026-06-15T14:00:00Z")))
                    .isEqualTo("poniedziałek, 15 czerwca 2026 16:00");
        } finally {
            TimeZone.setDefault(original);
        }
    }

    @Test
    void fullInstantNullOddajeMinus() {
        assertThat(PlDateFormatter.full((java.time.Instant) null)).isEqualTo("-");
    }
}
