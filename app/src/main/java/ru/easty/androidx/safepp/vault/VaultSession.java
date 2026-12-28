package ru.easty.androidx.safepp.vault;

import java.util.UUID;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.function.BooleanSupplier;
import ru.easty.androidx.safepp.database.Attachment;
import java.util.List;
import ru.easty.androidx.safepp.database.Card;
import ru.easty.androidx.safepp.database.CardField;
import ru.easty.androidx.safepp.database.Folder;

import ru.easty.androidx.safepp.database.VaultSetting;
import ru.easty.androidx.safepp.database.VaultStore;

/** Never expose the DAO: a retained reference could bypass locking. */
public final class VaultSession implements AutoCloseable {
    private final UUID id;
    private VaultStore store;

    VaultSession(UUID id, VaultStore store) {
        this.id = id;
        this.store = store;
    }

    public UUID id() {
        return id;
    }

    public synchronized boolean isLocked() {
        return store == null;
    }

    public synchronized String getSetting(String name) {
        return requireOpen().settings().get(name);
    }

    public synchronized void putSetting(String name, String value) {
        requireOpen().settings().put(new VaultSetting(name, value));
    }

    public synchronized List<Folder> children(String parentId) {
        return requireOpen().folders().children(parentId);
    }

    private static String validName(String name) {
        String clean = name.strip();
        if (clean.isEmpty()) throw new IllegalArgumentException("Empty folder name");
        return clean;
    }

    public synchronized Folder createFolder(String parentId, String name) {
        return createFolder(parentId, name, null);
    }

    public synchronized Folder createFolder(String parentId, String name, String icon) {
        Folder folder = new Folder(UUID.randomUUID().toString(), parentId, validName(name));
        folder.icon = icon;
        requireOpen().folders().insert(folder);
        return folder;
    }

    public synchronized void editFolder(String id, String name, String icon) {
        if (requireOpen().folders().edit(id, validName(name), icon) != 1) {
            throw new IllegalStateException("Folder not found");
        }
    }

    public synchronized void renameFolder(String id, String name) {
        if (requireOpen().folders().rename(id, validName(name)) != 1) {
            throw new IllegalStateException("Folder not found");
        }
    }

    public synchronized boolean deleteEmptyFolder(String id) {
        return requireOpen().folders().deleteEmpty(id) == 1;
    }

    public synchronized VaultSearch search(String query) {
        return new VaultSearch(requireOpen().search(), query);
    }

    public synchronized List<Card> cards(String folderId) {
        return requireOpen().cards().list(folderId);
    }

    public synchronized List<CardField> fields(String id) {
        return requireOpen().cards().fields(id);
    }

    public synchronized void saveCard(Card card, List<CardField> fields) {
        VaultStore db = requireOpen();
        if (card.title.isBlank() || fields.isEmpty()) throw new IllegalArgumentException("Empty card");
        for (int i = 0; i < fields.size(); i++) {
            CardField field = fields.get(i);
            if (!card.id.equals(field.cardId) || field.position != i || field.label.isBlank()
                    || !field.type.valid(field.value)) {
                throw new IllegalArgumentException("Invalid field");
            }
        }
        db.cards().save(card, fields);
    }

    public synchronized boolean deleteCard(String id) {
        return requireOpen().cards().delete(id) == 1;
    }

    public synchronized void importXml(ru.easty.androidx.safepp.importer.SafeBoxXml batch,
                                       BooleanSupplier cancelled) {
        importXml(batch, false, cancelled);
    }

    public synchronized boolean vaultEmpty() {
        return requireOpen().cards().vaultEmpty();
    }

    public synchronized void importXml(ru.easty.androidx.safepp.importer.SafeBoxXml batch,
                                       boolean root, BooleanSupplier cancelled) {
        var rows = batch.rows(root);
        requireOpen().cards().importRows(rows.folders(), rows.cards(), batch.fields, root, cancelled);
    }

    public synchronized Card card(String id) {
        return requireOpen().cards().get(id);
    }

    public synchronized List<Attachment> attachments(String cardId) {
        return requireOpen().attachments().list(cardId);
    }

    public synchronized void attach(String cardId, String name, String mime, InputStream input,
                                    BooleanSupplier cancelled) {
        requireOpen().attachments().add(cardId, name, mime, input, cancelled);
    }

    public synchronized void export(String cardId, String fileId, OutputStream output,
                                    BooleanSupplier cancelled) throws IOException {
        var dao = requireOpen().attachments();
        Attachment item = dao.get(cardId, fileId);
        if (item == null) throw new IOException("Unknown attachment");
        dao.write(item, output, cancelled);
    }

    public synchronized void removeAttachment(String cardId, String fileId) {
        if (requireOpen().attachments().remove(cardId, fileId) != 1) {
            throw new IllegalStateException("Unknown attachment");
        }
    }

    private VaultStore requireOpen() {
        if (store == null) throw new IllegalStateException("Vault is locked");
        return store;
    }

    @Override
    public synchronized void close() {
        VaultStore current = store;
        store = null;
        if (current != null) current.close();
    }
}
