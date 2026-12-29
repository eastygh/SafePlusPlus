CREATE TABLE IF NOT EXISTS `folders` (`id` TEXT NOT NULL, `parent_id` TEXT, `name` TEXT NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`parent_id`) REFERENCES `folders`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT );
CREATE INDEX IF NOT EXISTS `index_folders_parent_id` ON `folders` (`parent_id`);
CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT);
INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, 'ba2efe2c8bbb4d3561dd01648d8a5e96');
PRAGMA user_version=2;
