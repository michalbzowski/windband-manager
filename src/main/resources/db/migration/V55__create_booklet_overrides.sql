-- 2026-12-ksiazeczki (T3b) — explicit per-(booklet, utwór, instrument) voice resolution.
--
-- An override row is written ONLY when the user decided manually:
--   * composition_instrument_id NOT NULL → this voice of the work plays for this instrument;
--   * composition_instrument_id NULL     → "brak w utworze" (REST — the player sits out the work).
-- No row = no decision yet: matching falls back to the normalized role-name comparison
-- (ZGODNY / BRAK / AMBIGUOS) computed by BookletResolutionQueryService. The generator is
-- fail-closed on that state (422) — see 2026-12-ksiazeczki proposal §2.

CREATE TABLE IF NOT EXISTS booklet_overrides (
    id                          BIGSERIAL PRIMARY KEY,
    booklet_id                  BIGINT NOT NULL REFERENCES booklets (id) ON DELETE CASCADE,
    composition_id              BIGINT NOT NULL REFERENCES compositions (id) ON DELETE CASCADE,
    instrument_id               BIGINT NOT NULL REFERENCES instruments (id) ON DELETE CASCADE,
    composition_instrument_id   BIGINT REFERENCES composition_instruments (id) ON DELETE CASCADE,
    created_at                  TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at                  TIMESTAMP WITH TIME ZONE NOT NULL
);

-- One decision per (booklet, utwór, instrument) — exactly the cell of the verification matrix.
DROP INDEX IF EXISTS uq_booklet_overrides;
CREATE UNIQUE INDEX uq_booklet_overrides ON booklet_overrides (booklet_id, composition_id, instrument_id);

COMMENT ON TABLE booklet_overrides IS
    '2026-12-ksiazeczki: manual voice resolution per matrix cell; NULL composition_instrument_id = "brak w utworze"';
