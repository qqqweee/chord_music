-- Blend v2. Only adds things: no table or column is dropped or rewritten, so
-- existing Blends and members stay, and the v1 Worker keeps working if you roll back.

ALTER TABLE blends ADD COLUMN rev INTEGER NOT NULL DEFAULT 0;      -- bumps when the playlist must be rebuilt
ALTER TABLE blends ADD COLUMN tz_min INTEGER NOT NULL DEFAULT 0;   -- creator's UTC offset, decides when a new day starts
ALTER TABLE blends ADD COLUMN locked INTEGER NOT NULL DEFAULT 0;   -- owner can stop new joins
ALTER TABLE blends ADD COLUMN create_ref TEXT;                     -- makes "create" safe to retry
CREATE UNIQUE INDEX IF NOT EXISTS blends_create_ref ON blends(create_ref) WHERE create_ref IS NOT NULL;

ALTER TABLE members ADD COLUMN taste_ver INTEGER NOT NULL DEFAULT 0; -- compare-and-swap for taste uploads
ALTER TABLE members ADD COLUMN taste_basis TEXT;                     -- taste as of the last rebuild

CREATE TABLE IF NOT EXISTS removed (
  blend_id   TEXT NOT NULL,
  uid        TEXT NOT NULL,
  removed_at INTEGER NOT NULL,
  PRIMARY KEY (blend_id, uid)
);

CREATE TABLE IF NOT EXISTS daily_mix (
  blend_id TEXT    NOT NULL,
  day      INTEGER NOT NULL,
  rev      INTEGER NOT NULL,
  algo     INTEGER NOT NULL,
  gat      INTEGER NOT NULL,   -- newest genre row used
  score    INTEGER,
  ids      TEXT    NOT NULL,   -- song ids of that day, for freshness
  payload  TEXT    NOT NULL,   -- '' once old or after someone leaves
  built_at INTEGER NOT NULL,
  PRIMARY KEY (blend_id, day)
);

-- Shared cache. One row per artist, no user data.
CREATE TABLE IF NOT EXISTS artist_genres (
  artist_key TEXT PRIMARY KEY,
  genres     TEXT    NOT NULL,  -- JSON [[genre, strength 0..100]], [] = looked up, nothing reliable
  source     TEXT    NOT NULL,
  fetched_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS rate (
  bucket TEXT    NOT NULL,
  slot   INTEGER NOT NULL,
  n      INTEGER NOT NULL,
  PRIMARY KEY (bucket, slot)
);
