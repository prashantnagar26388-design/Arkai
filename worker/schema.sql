CREATE TABLE IF NOT EXISTS licenses (
  key TEXT PRIMARY KEY,
  days INTEGER NOT NULL,
  note TEXT,
  device_id TEXT,
  activated_at INTEGER,
  expires_at INTEGER,
  revoked INTEGER DEFAULT 0,
  tier TEXT DEFAULT 'paid',
  created_at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS usage (
  key TEXT,
  bucket TEXT,
  count INTEGER DEFAULT 0,
  PRIMARY KEY (key, bucket)
);
CREATE TABLE IF NOT EXISTS orders (
  order_id TEXT PRIMARY KEY,
  plan TEXT,
  days INTEGER,
  amount INTEGER,
  payment_id TEXT,
  key TEXT,
  created_at INTEGER
);

-- If you already created the licenses table earlier, run this once instead of re-creating it:
-- ALTER TABLE licenses ADD COLUMN tier TEXT DEFAULT 'paid';

CREATE TABLE IF NOT EXISTS memories (key TEXT, fact TEXT, created_at INTEGER);
CREATE INDEX IF NOT EXISTS idx_mem_key ON memories(key);
