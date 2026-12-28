package ru.easty.androidx.safepp.database;

import androidx.room.Dao;
import androidx.room.Query;
import androidx.room.Upsert;

@Dao
public interface SettingsDao {
    @Upsert
    void put(VaultSetting setting);

    @Query("SELECT value FROM settings WHERE name = :name")
    String get(String name);
}
