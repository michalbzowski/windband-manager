-- 2026-12-ksiazeczki (T3) — a band's printable score booklet ("książeczka"):
-- name + card format in millimetres + the two ordered lists it prints:
--   * compositions (utwory, from the score library)   → booklet_parts
--   * instruments / tags (sub-tags allowed)           → booklet_instruments
--
-- WHY millimetres (not cm): A4 = 210×297 is not an integer in cm; mm keeps "width_mm/height_mm
-- BETWEEN 10 AND 297" honest against the fixed A4 base sheet and needs no rounding in the DB.
-- The UI collects centimetres (one decimal) and converts at the service boundary.

CREATE TABLE IF NOT EXISTS booklets (
    id          BIGSERIAL PRIMARY KEY,
    name        VARCHAR(100)   NOT NULL,
    width_mm    INTEGER        NOT NULL,
    height_mm   INTEGER        NOT NULL,
    band_id     BIGINT         NOT NULL REFERENCES bands (id) ON DELETE CASCADE,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at  TIMESTAMP WITH TIME ZONE NOT NULL,

    CONSTRAINT chk_booklets_name_not_blank CHECK (char_length(trim(name)) > 0),
    CONSTRAINT chk_booklets_width_mm_range CHECK (width_mm BETWEEN 10 AND 297),
    CONSTRAINT chk_booklets_height_mm_range CHECK (height_mm BETWEEN 10 AND 297)
);

-- "Ksiazeczka" and "ksiąeczka" in the same band are ONE logical name (Issue #269 discipline:
-- the duplicate-name guard compares case-insensitively, so the index must match that contract).
DROP INDEX IF EXISTS uq_booklet_band_name;
CREATE UNIQUE INDEX uq_booklet_band_name ON booklets (band_id, lower(name));

-- Ordered list of compositions per booklet. position = 0-based order in the printed PDF;
-- uq(booklet_id, composition_id) — one entry per work, order changes renumber positions.
CREATE TABLE IF NOT EXISTS booklet_parts (
    id             BIGSERIAL PRIMARY KEY,
    booklet_id     BIGINT NOT NULL REFERENCES booklets (id) ON DELETE CASCADE,
    composition_id BIGINT NOT NULL REFERENCES compositions (id) ON DELETE CASCADE,
    position       INTEGER NOT NULL,
    created_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at     TIMESTAMP WITH TIME ZONE NOT NULL,

    CONSTRAINT chk_booklet_parts_position CHECK (position >= 0)
);

DROP INDEX IF EXISTS uq_booklet_parts_composition;
CREATE UNIQUE INDEX uq_booklet_parts_composition ON booklet_parts (booklet_id, composition_id);

-- Dominant read path: ordered part entries of one booklet.
DROP INDEX IF EXISTS idx_booklet_parts_booklet_position;
CREATE INDEX idx_booklet_parts_booklet_position ON booklet_parts (booklet_id, position);

-- Ordered list of instruments (tags / sub-tags) per booklet — the printable "głosy".
CREATE TABLE IF NOT EXISTS booklet_instruments (
    id            BIGSERIAL PRIMARY KEY,
    booklet_id    BIGINT NOT NULL REFERENCES booklets (id) ON DELETE CASCADE,
    instrument_id BIGINT NOT NULL REFERENCES instruments (id) ON DELETE CASCADE,
    position      INTEGER NOT NULL,
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at    TIMESTAMP WITH TIME ZONE NOT NULL,

    CONSTRAINT chk_booklet_instruments_position CHECK (position >= 0)
);

DROP INDEX IF EXISTS uq_booklet_instruments;
CREATE UNIQUE INDEX uq_booklet_instruments ON booklet_instruments (booklet_id, instrument_id);

-- Dominant read path: ordered instruments of one booklet.
DROP INDEX IF EXISTS idx_booklet_instruments_booklet_position;
CREATE INDEX idx_booklet_instruments_booklet_position ON booklet_instruments (booklet_id, position);

COMMENT ON TABLE booklets IS
    '2026-12-ksiazeczki: per-band printable score booklet — name, card format (mm), ordered lists';
COMMENT ON COLUMN booklets.width_mm IS 'Booklet card width in mm (fits the fixed A4 base sheet)';
COMMENT ON COLUMN booklets.height_mm IS 'Booklet card height in mm (fits the fixed A4 base sheet)';
COMMENT ON TABLE booklet_parts IS
    '2026-12-ksiazeczki: ordered composition list of a booklet (position = PDF order)';
COMMENT ON TABLE booklet_instruments IS
    '2026-12-ksiazeczki: ordered instrument (tag / sub-tag) list of a booklet';
