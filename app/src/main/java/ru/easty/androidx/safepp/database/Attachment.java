package ru.easty.androidx.safepp.database;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(tableName = "attachments", indices = @Index("card_id"),
        foreignKeys = @ForeignKey(entity = Card.class, parentColumns = "id",
                childColumns = "card_id", onDelete = ForeignKey.CASCADE))
public final class Attachment {
    @PrimaryKey @NonNull public final String id;
    @ColumnInfo(name = "card_id") @NonNull public final String cardId;
    @NonNull public final String name;
    @NonNull public final String mime;
    public final long size;

    public Attachment(@NonNull String id, @NonNull String cardId, @NonNull String name,
                      @NonNull String mime, long size) {
        this.id = id;
        this.cardId = cardId;
        this.name = name;
        this.mime = mime;
        this.size = size;
    }
}
