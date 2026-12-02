CREATE TABLE IF NOT EXISTS blends (
  id         TEXT PRIMARY KEY,
  created_at INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS members (
  blend_id  TEXT NOT NULL,
  uid       TEXT NOT NULL,
  key_hash  TEXT NOT NULL,
  name      TEXT NOT NULL,
  avatar    TEXT NOT NULL,
  joined_at INTEGER NOT NULL,
  taste     TEXT,
  taste_at  INTEGER,
  PRIMARY KEY (blend_id, uid)
);
