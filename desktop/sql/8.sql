ALTER TABLE `folders` ADD COLUMN `icon` TEXT DEFAULT NULL;
CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT);
INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '8cc8a5a70c2e779555da29fb14391de5');
PRAGMA user_version=8;
