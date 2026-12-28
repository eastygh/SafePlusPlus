package ru.easty.androidx.safepp.database;

public interface VaultStore extends AutoCloseable {
    SettingsDao settings();
    FolderDao folders();
    CardDao cards();
    SearchDao search();
    AttachmentDao attachments();

    @Override
    void close();
}
