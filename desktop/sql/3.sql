CREATE TABLE IF NOT EXISTS `cards` (`id` TEXT NOT NULL, `folder_id` TEXT, `title` TEXT NOT NULL, `template` TEXT NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`folder_id`) REFERENCES `folders`(`id`) ON UPDATE NO ACTION ON DELETE RESTRICT );
CREATE INDEX IF NOT EXISTS `index_cards_folder_id` ON `cards` (`folder_id`);
CREATE TABLE IF NOT EXISTS `card_fields` (`card_id` TEXT NOT NULL, `position` INTEGER NOT NULL, `label` TEXT NOT NULL, `value` TEXT NOT NULL, `secret` INTEGER NOT NULL, PRIMARY KEY(`card_id`, `position`), FOREIGN KEY(`card_id`) REFERENCES `cards`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE );
CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT);
INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '8ef62f74deb1e776f18d30f96006b17c');
PRAGMA user_version=3;
