package ru.easty.androidx.safepp.database;

import androidx.room.Database;
import androidx.room.RoomDatabase;

@Database(entities = {VaultSetting.class, Folder.class, Card.class, CardField.class,
        Attachment.class, AttachmentPart.class}, version = 8, exportSchema = true,
        autoMigrations = {@androidx.room.AutoMigration(from = 1, to = 2),
                @androidx.room.AutoMigration(from = 2, to = 3),
                @androidx.room.AutoMigration(from = 3, to = 4),
                @androidx.room.AutoMigration(from = 4, to = 5),
                @androidx.room.AutoMigration(from = 5, to = 6),
                @androidx.room.AutoMigration(from = 6, to = 7),
                @androidx.room.AutoMigration(from = 7, to = 8)})
public abstract class VaultDatabase extends RoomDatabase {
    public abstract AttachmentDao attachments();
    public abstract SearchDao search();
    public abstract CardDao cards();
    public abstract FolderDao folders();
    public abstract SettingsDao settings();
}
