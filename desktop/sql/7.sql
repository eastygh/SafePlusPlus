ALTER TABLE `cards` ADD COLUMN `icon` TEXT DEFAULT NULL;
CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT);
INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, 'c8a9794f5079556bf3a879644f7310b7');
PRAGMA user_version=7;
