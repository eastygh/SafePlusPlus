package ru.easty.androidx.safepp.database;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;
import java.util.List;

@Dao
public interface FolderDao {
    @Query("SELECT * FROM folders WHERE parent_id IS :parentId ORDER BY name COLLATE NOCASE, id")
    List<Folder> children(String parentId);

    @Insert
    void insert(Folder folder);

    @Query("UPDATE folders SET name = :name WHERE id = :id")
    int rename(String id, String name);

    @Query("UPDATE folders SET name = :name, icon = :icon WHERE id = :id")
    int edit(String id, String name, @androidx.annotation.Nullable String icon);

    @Query("DELETE FROM folders WHERE id = :id AND NOT EXISTS (SELECT 1 FROM folders WHERE parent_id = :id) "
            + "AND NOT EXISTS (SELECT 1 FROM cards WHERE folder_id = :id)")
    int deleteEmpty(String id);
}
