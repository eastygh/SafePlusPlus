package ru.easty.androidx.safepp.database;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(tableName = "cards", indices = @Index("folder_id"),
        foreignKeys = @ForeignKey(entity = Folder.class, parentColumns = "id",
                childColumns = "folder_id", onDelete = ForeignKey.RESTRICT))
public final class Card {
    @PrimaryKey @NonNull public final String id;
    @Nullable @ColumnInfo(name = "folder_id") public final String folderId;
    @NonNull public final String title;
    @NonNull public final String template;

    @Nullable public final String icon;

    @androidx.room.Ignore
    public Card(@NonNull String id, @Nullable String folderId, @NonNull String title,
                @NonNull String template) {
        this(id, folderId, title, template, null);
    }

    public Card(@NonNull String id, @Nullable String folderId, @NonNull String title,
                @NonNull String template, @Nullable String icon) {
        this.icon = icon;
        this.id = id;
        this.folderId = folderId;
        this.title = title;
        this.template = template;
    }
}
