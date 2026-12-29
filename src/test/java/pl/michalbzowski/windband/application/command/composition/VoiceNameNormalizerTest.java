package pl.michalbzowski.windband.application.command.composition;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Drzewo tag → głosy — the key-suffix rule shared by the merge suggestion (read) and the
 * explicit merge action (write): „Puzon 1 (Kl. Wiol)" and „Puzon 1" are ONE voice name.
 */
class VoiceNameNormalizerTest {

    @Test
    @DisplayName("strips a trailing key suffix, keeps the base name")
    void stripsKeySuffix() {
        assertThat(VoiceNameNormalizer.stripKeySuffix("Puzon 1 (Kl. Wiol)")).isEqualTo("Puzon 1");
        assertThat(VoiceNameNormalizer.stripKeySuffix("Flet 2 (alto)")).isEqualTo("Flet 2");
        assertThat(VoiceNameNormalizer.stripKeySuffix("Róg Es 1 (transpozycja)")).isEqualTo("Róg Es 1");
    }

    @Test
    @DisplayName("no suffix → unchanged (trim + whitespace collapse only)")
    void noSuffixUnchanged() {
        assertThat(VoiceNameNormalizer.stripKeySuffix("Puzon 1")).isEqualTo("Puzon 1");
        assertThat(VoiceNameNormalizer.stripKeySuffix("  Trąbka   B 1 ")).isEqualTo("Trąbka B 1");
        assertThat(VoiceNameNormalizer.stripKeySuffix("Sax. alt. 1")).isEqualTo("Sax. alt. 1");
    }

    @Test
    @DisplayName("multiple suffixes are all stripped")
    void multipleSuffixes() {
        assertThat(VoiceNameNormalizer.stripKeySuffix("Puzon 1 (Kl. Wiol) (alt.)")).isEqualTo("Puzon 1");
    }

    @Test
    @DisplayName("null / blank → empty string, never an exception")
    void nullSafe() {
        assertThat(VoiceNameNormalizer.stripKeySuffix(null)).isEmpty();
        assertThat(VoiceNameNormalizer.stripKeySuffix("   ")).isEmpty();
    }

    @Test
    @DisplayName("sameVoiceName: case-insensitive on the stripped name")
    void sameVoiceName() {
        assertThat(VoiceNameNormalizer.sameVoiceName("Puzon 1 (Kl. Wiol)", "Puzon 1")).isTrue();
        assertThat(VoiceNameNormalizer.sameVoiceName("PUZON 1", "puzon 1")).isTrue();
        assertThat(VoiceNameNormalizer.sameVoiceName("Puzon 1", "Puzon 2")).isFalse();
        // A parenthesised part that is NOT a trailing suffix stays part of the name.
        assertThat(VoiceNameNormalizer.sameVoiceName("Puzon (I) 1", "Puzon 1")).isFalse();
    }
}
