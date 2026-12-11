-- 2026-12-ksiazeczki (T1) — sub-tag: a tag may point at its parent instrument
-- ("Klarnet" is the parent of "Klarnet 1", "Klarnet 2", "Klarnet 3", "Klarnet Basowy").
--
-- Nullable on purpose: existing tags stay roots; grouping is opt-in per tag (no backfill).
-- Depth <= 1 ("a sub-tag has no sub-tags") + band-scope + no self-parent are enforced at the
-- domain level by Instrument.setParentTag(...) and by the application write-path
-- InstrumentCommandService.updateParentTag(Long, Long, Long) — same split as US-1.2 aliasOf (V37).
ALTER TABLE instruments
    ADD COLUMN IF NOT EXISTS parent_tag_id BIGINT;

ALTER TABLE instruments
    ADD CONSTRAINT fk_instruments_parent_tag
        FOREIGN KEY (parent_tag_id) REFERENCES instruments(id) ON DELETE SET NULL;

CREATE INDEX IF NOT EXISTS idx_instruments_band_parent_tag
    ON instruments (band_id, parent_tag_id);

COMMENT ON COLUMN instruments.parent_tag_id IS
    'When non-null this tag is a SUB-TAG of the instrument with that id (same band required). '
    'Example: "Klarnet 1" -> "Klarnet". See Instrument.setParentTag + 2026-12-ksiazeczki T1.';
