ALTER TABLE `card_fields` ADD COLUMN `type` TEXT NOT NULL DEFAULT 'TEXT';
CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT);
INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, 'ff0740d2640659347e950477090dde65');
PRAGMA user_version=6;
