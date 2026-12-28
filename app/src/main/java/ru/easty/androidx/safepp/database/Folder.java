package ru.easty.androidx.safepp.database;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(tableName = "folders", indices = @Index("parent_id"),
        foreignKeys = @ForeignKey(entity = Folder.class, parentColumns = "id",
                childColumns = "parent_id", onDelete = ForeignKey.RESTRICT))
public final class Folder {
    @PrimaryKey @NonNull public final String id;
    @Nullable @ColumnInfo(name = "parent_id") public final String parentId;
    @NonNull public final String name;

    @Nullable public String description;
    @Nullable public String icon;

    public Folder(@NonNull String id, @Nullable String parentId, @NonNull String name) {
        this.id = id;
        this.parentId = parentId;
        this.name = name;
    }
}
