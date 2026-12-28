package ru.easty.androidx.safepp;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;
import android.os.SystemClock;
import java.util.UUID;
import ru.easty.androidx.safepp.vault.ClipboardExpiry;

/** Tracks a single clipboard entry. Neither the text nor a hash of it is persisted. */
final class VaultClipboard {
    private static final String MARKER = "ru.easty.androidx.safepp.clip";
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable timer = this::check;
    private final ClipboardManager clipboard;
    private final SharedPreferences prefs;
    private final String label;
    private long copiedAt;
    private String token;

    VaultClipboard(Context context) {
        clipboard = context.getSystemService(ClipboardManager.class);
        label = context.getString(R.string.app_name);
        prefs = context.getSharedPreferences("clipboard", Context.MODE_PRIVATE);
        token = prefs.getString("token", null);
        long age = Math.max(0, System.currentTimeMillis() - prefs.getLong("created", 0));
        copiedAt = SystemClock.elapsedRealtime() - age;
    }

    int index() {
        return ClipboardExpiry.index(prefs.getInt("seconds", 30));
    }

    void select(int index) {
        prefs.edit().putInt("seconds", ClipboardExpiry.seconds(index)).apply();
        check();
    }

    void copy(String text) {
        String id = UUID.randomUUID().toString();
        ClipData clip = ClipData.newPlainText(label, text);
        PersistableBundle extras = new PersistableBundle();
        extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
        extras.putString(MARKER, id);
        clip.getDescription().setExtras(extras);
        clipboard.setPrimaryClip(clip);
        token = id;
        copiedAt = SystemClock.elapsedRealtime();
        prefs.edit().putString("token", token).putLong("created", System.currentTimeMillis()).apply();
        check();
    }

    private String currentMarker() {
        ClipDescription current = clipboard.getPrimaryClipDescription();
        if (current == null) return null;
        PersistableBundle extras = current.getExtras();
        return extras == null ? "" : extras.getString(MARKER, "");
    }

    void check() {
        main.removeCallbacks(timer);
        if (token == null) return;
        long wait = ClipboardExpiry.check(token, SystemClock.elapsedRealtime() - copiedAt,
                index(), this::currentMarker, clipboard::clearPrimaryClip);
        if (wait > 0) main.postDelayed(timer, wait);
        else if (wait == 0) {
            token = null;
            prefs.edit().remove("token").remove("created").apply();
        }
    }
}
