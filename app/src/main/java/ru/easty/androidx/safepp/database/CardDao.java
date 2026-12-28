package ru.easty.androidx.safepp.database;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;
import androidx.room.Transaction;
import androidx.room.Upsert;
import java.util.List;

@Dao
public abstract class CardDao {
    @Query("SELECT * FROM cards WHERE id = :id")
    public abstract Card get(String id);

    @Query("SELECT * FROM cards WHERE folder_id IS :folderId ORDER BY title COLLATE NOCASE, id")
    public abstract List<Card> list(String folderId);

    @Query("SELECT * FROM card_fields WHERE card_id = :id ORDER BY position")
    public abstract List<CardField> fields(String id);

    @Query("DELETE FROM cards WHERE id = :id")
    public abstract int delete(String id);

    @Insert protected abstract void insertFolders(List<Folder> folders);
    @Insert protected abstract void insertCards(List<Card> cards);

    @Query("SELECT NOT EXISTS(SELECT 1 FROM folders) AND NOT EXISTS(SELECT 1 FROM cards)")
    public abstract boolean vaultEmpty();

    @Transaction
    public void importRows(List<Folder> folders, List<Card> cards, List<CardField> fields,
                           boolean root, java.util.function.BooleanSupplier cancelled) {
        if (root && !vaultEmpty()) throw new IllegalStateException("Vault no longer empty");
        if (cancelled.getAsBoolean()) throw new java.util.concurrent.CancellationException();
        insertFolders(folders);
        insertCards(cards);
        insert(fields);
        if (cancelled.getAsBoolean()) throw new java.util.concurrent.CancellationException();
    }

    @Upsert protected abstract void put(Card card);
    @Insert protected abstract void insert(List<CardField> fields);
    @Query("DELETE FROM card_fields WHERE card_id = :id")
    protected abstract void clear(String id);

    @Transaction
    public void save(Card card, List<CardField> fields) {
        put(card);
        clear(card.id);
        insert(fields);
    }
}
