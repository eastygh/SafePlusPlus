package ru.easty.androidx.safepp.vault;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import ru.easty.androidx.safepp.database.Card;
import ru.easty.androidx.safepp.database.CardField;
import ru.easty.androidx.safepp.database.Folder;
import ru.easty.androidx.safepp.database.SearchDao;

public final class VaultSearch {
    public final List<Folder> folders = new ArrayList<>();
    public final List<Card> cards = new ArrayList<>();
    private final Map<String, Folder> parents = new HashMap<>();

    VaultSearch(SearchDao dao, String query) {
        String needle = query.strip().toLowerCase(Locale.ROOT);
        if (needle.isEmpty()) return;
        for (Folder folder : dao.folders()) {
            parents.put(folder.id, folder);
            if (matches(folder.name, needle)) folders.add(folder);
        }
        Set<String> ids = new HashSet<>();
        final int batch = 128;
        for (int offset = 0; ; offset += batch) {
            List<CardField> page = dao.visibleFields(batch, offset);
            for (CardField field : page) {
                if (!field.secret && (matches(field.label, needle) || matches(field.value, needle)
                        || (field.type == ru.easty.androidx.safepp.database.FieldType.DATE
                        && matches(field.type.display(field.value, Locale.forLanguageTag("ru")), needle)))) {
                    ids.add(field.cardId);
                }
            }
            if (page.size() < batch) break;
        }
        for (Card card : dao.cards()) {
            if (ids.contains(card.id) || matches(card.title, needle)) cards.add(card);
        }
    }

    private static boolean matches(String text, String needle) {
        return text.toLowerCase(Locale.ROOT).contains(needle);
    }

    /** Nearest folder first, matching the browser's stack. */
    public List<Folder> path(String id) {
        List<Folder> result = new ArrayList<>();
        while (id != null && result.size() < parents.size()) {
            Folder folder = parents.get(id);
            if (folder == null) break;
            result.add(folder);
            id = folder.parentId;
        }
        return result;
    }
}
