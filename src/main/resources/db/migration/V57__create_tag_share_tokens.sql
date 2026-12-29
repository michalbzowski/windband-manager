-- Migration V57: tag_share_tokens (drzewo tag → głosy).
--
-- One live share token per (composition, tag) pair: a random UUIDv4 used as the ONLY public
-- path segment of a TAG-level share link (/public/tags/{token}). The tag link serves ONE PDF
-- containing the union of all voices' page ranges under that tag — the group-level twin of
-- part_share_tokens (per-voice links stay untouched).
--
-- (composition_id, instrument_id) is UNIQUE: exactly one live credential per tag group.
-- Both FKs are ON DELETE CASCADE so deleting a voice's composition or renaming/removing the
-- tag removes its link — a stale token can never outlive the thing it points at.

CREATE TABLE IF NOT EXISTS tag_share_tokens (
    id              BIGSERIAL PRIMARY KEY,
    token           UUID         NOT NULL,
    composition_id  BIGINT       NOT NULL,
    instrument_id   BIGINT       NOT NULL,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    created_by      VARCHAR(255) DEFAULT NULL,

    CONSTRAINT uq_tag_share_tokens_token UNIQUE (token),
    CONSTRAINT uq_tag_share_tokens_composition_tag UNIQUE (composition_id, instrument_id),
    CONSTRAINT fk_tag_share_tokens_composition
        FOREIGN KEY (composition_id) REFERENCES compositions (id) ON DELETE CASCADE,
    CONSTRAINT fk_tag_share_tokens_instrument
        FOREIGN KEY (instrument_id) REFERENCES instruments (id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_tag_share_tokens_token
    ON tag_share_tokens (token);

COMMENT ON TABLE tag_share_tokens IS
    'Opaque public share tokens — one per (composition, tag) group; /public/tags/{token}.';
