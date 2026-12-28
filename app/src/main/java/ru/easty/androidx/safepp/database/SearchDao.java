package ru.easty.androidx.safepp.database;

import androidx.room.Dao;
import androidx.room.Query;
import java.util.List;

@Dao
public interface SearchDao {
    @Query("SELECT * FROM folders ORDER BY name COLLATE NOCASE, id")
    List<Folder> folders();

    @Query("SELECT * FROM cards ORDER BY title COLLATE NOCASE, id")
    List<Card> cards();

    // Never materialize hidden field values during a search.
    @Query("SELECT * FROM card_fields WHERE secret = 0 ORDER BY card_id, position LIMIT :count OFFSET :offset")
    List<CardField> visibleFields(int count, int offset);
}
