package pl.michalbzowski.windband.application.query.printset;

import java.util.List;

/**
 * 2026-12-zestaw-druku — one booklet of the print set: its card format (mm), the resolved
 * voices with their pre-sliced score bytes, and the cells that did NOT make it into the print.
 * Skipped lines stay visible on the section header page so the conductor sees what still needs
 * a decision before the physical insert goes to rehearsal.
 */
public record PrintSection(String bookletName, int widthMm, int heightMm,
                           List<VoiceSlice> voices, List<String> skipped) {

    /** One printed voice of this booklet: role, source page range and that PDF slice (standalone bytes). */
    public record VoiceSlice(String role, long partId, int pageFrom, int pageTo,
                             byte[] scoreSliceBytes) {}
}
