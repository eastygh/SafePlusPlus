package ru.easty.androidx.safepp.database;

import androidx.annotation.NonNull;
import androidx.room.ColumnInfo;
import androidx.room.Entity;
import androidx.room.ForeignKey;

@Entity(tableName = "attachment_parts", primaryKeys = {"attachment_id", "position"},
        foreignKeys = @ForeignKey(entity = Attachment.class, parentColumns = "id",
                childColumns = "attachment_id", onDelete = ForeignKey.CASCADE))
public final class AttachmentPart {
    @ColumnInfo(name = "attachment_id") @NonNull public final String attachmentId;
    public final int position;
    @NonNull public final byte[] data;

    public AttachmentPart(@NonNull String attachmentId, int position, @NonNull byte[] data) {
        this.attachmentId = attachmentId;
        this.position = position;
        this.data = data;
    }
}
