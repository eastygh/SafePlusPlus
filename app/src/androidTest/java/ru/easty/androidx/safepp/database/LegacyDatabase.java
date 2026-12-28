package ru.easty.androidx.safepp.database;

import android.content.Context;
import androidx.sqlite.db.SupportSQLiteDatabase;
import androidx.sqlite.db.SupportSQLiteOpenHelper;
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory;
import java.nio.file.Path;
import java.util.Arrays;

/** SQLCipher fixture matching the exported v1 Room schema. */
public final class LegacyDatabase {
    public static void create(Context context, Path directory, byte[] key) {
        System.loadLibrary("sqlcipher");
        var config = SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(directory.resolve("vault.db").toString())
                .callback(new SupportSQLiteOpenHelper.Callback(1) {
                    @Override public void onCreate(SupportSQLiteDatabase db) {
                        db.execSQL("CREATE TABLE settings (name TEXT NOT NULL PRIMARY KEY, value TEXT NOT NULL)");
                        db.execSQL("INSERT INTO settings VALUES ('marker', 'from-v1')");
                        db.execSQL("CREATE TABLE room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)");
                        db.execSQL("INSERT INTO room_master_table VALUES (42,'ee7d726ec4f309b802fa1a00085b7e2b')");
                    }
                    @Override public void onUpgrade(SupportSQLiteDatabase db, int from, int to) {
                        throw new AssertionError();
                    }
                }).build();
        byte[] spec = DatabaseManager.encodeKey(key);
        try (var helper = new SupportOpenHelperFactory(spec).create(config)) {
            helper.getWritableDatabase();
        } finally {
            Arrays.fill(spec, (byte) 0);
        }
    }
}
