ALTER TABLE `folders` ADD COLUMN `description` TEXT DEFAULT NULL;
CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT);
INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '95203538fd65735b348bd239f81dbf9b');
PRAGMA user_version=5;
