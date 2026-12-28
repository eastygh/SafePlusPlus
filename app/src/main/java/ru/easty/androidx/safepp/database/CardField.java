package ru.easty.androidx.safepp.database;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;

@Entity(tableName = "card_fields", primaryKeys = {"card_id", "position"},
        foreignKeys = @ForeignKey(entity = Card.class, parentColumns = "id",
                childColumns = "card_id", onDelete = ForeignKey.CASCADE))
public final class CardField {
    @ColumnInfo(name = "card_id") @NonNull public final String cardId;
    public final int position;
    @NonNull public final String label;
    @NonNull public final String value;
    public final boolean secret;

    @NonNull @ColumnInfo(defaultValue = "'TEXT'") public final FieldType type;

    @androidx.room.Ignore
    public CardField(@NonNull String cardId, int position, @NonNull String label,
                     @NonNull String value, boolean secret) {
        this(cardId, position, label, value, secret, FieldType.TEXT);
    }

    public CardField(@NonNull String cardId, int position, @NonNull String label,
                     @NonNull String value, boolean secret, @NonNull FieldType type) {
        this.type = type;
        this.cardId = cardId;
        this.position = position;
        this.label = label;
        this.value = value;
        this.secret = secret;
    }
}
