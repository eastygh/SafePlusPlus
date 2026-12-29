CREATE TABLE IF NOT EXISTS `attachments` (`id` TEXT NOT NULL, `card_id` TEXT NOT NULL, `name` TEXT NOT NULL, `mime` TEXT NOT NULL, `size` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`card_id`) REFERENCES `cards`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE );
CREATE INDEX IF NOT EXISTS `index_attachments_card_id` ON `attachments` (`card_id`);
CREATE TABLE IF NOT EXISTS `attachment_parts` (`attachment_id` TEXT NOT NULL, `position` INTEGER NOT NULL, `data` BLOB NOT NULL, PRIMARY KEY(`attachment_id`, `position`), FOREIGN KEY(`attachment_id`) REFERENCES `attachments`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE );
CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT);
INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '729bdd1d78aec9750043badaea5b107a');
PRAGMA user_version=4;
