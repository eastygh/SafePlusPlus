package ru.easty.androidx.safepp.database;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "settings")
public final class VaultSetting {
    @PrimaryKey @NonNull public final String name;
    @NonNull public final String value;

    public VaultSetting(@NonNull String name, @NonNull String value) {
        this.name = name;
        this.value = value;
    }
}
