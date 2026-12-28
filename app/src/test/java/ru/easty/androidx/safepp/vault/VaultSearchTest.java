package ru.easty.androidx.safepp.vault;

import java.util.List;
import java.util.ArrayList;
import org.junit.Test;
import static org.junit.Assert.*;
import ru.easty.androidx.safepp.database.*;

public class VaultSearchTest {
    private final Folder parent = new Folder("p", null, "Работа");
    private final Folder child = new Folder("c", "p", "Почта");
    private final Card mail = new Card("m", "c", "Почта", "LOGIN");
    private final Card root = new Card("r", null, "Bank", "NOTE");
    private final SearchDao dao = new SearchDao() {
        public List<Folder> folders() { return List.of(parent, child); }
        public List<Card> cards() { return List.of(mail, root); }
        public List<CardField> visibleFields(int limit, int offset) {
            if (offset > 0) return List.of(new CardField("r", 0, "Контакт", "John_42%", false));
            List<CardField> fields = new ArrayList<>();
            fields.add(new CardField("m", 0, "PIN", "hidden123", true));
            for (int i = 1; i < limit; i++) fields.add(new CardField("m", i, "Логин", "Почта", false));
            return fields;
        }
    };

    @Test public void globalCaseInsensitiveAndUnique() {
        VaultSearch result = new VaultSearch(dao, "  пОчТА ");
        assertEquals(List.of(child), result.folders);
        assertEquals(List.of(mail), result.cards);
        assertEquals(List.of(child, parent), result.path("c"));
        assertTrue(result.path(null).isEmpty());
        assertEquals(List.of(root), new VaultSearch(dao, "JOHN_42%").cards);
        assertEquals(List.of(root), new VaultSearch(dao, "контакт").cards);
        assertEquals(List.of(root), new VaultSearch(dao, "bank").cards);
    }

    @Test public void noSecretOrEmptyMatches() {
        for (String query : List.of("hidden123", "pin", "   ", "absent")) {
            assertTrue(new VaultSearch(dao, query).cards.isEmpty());
        }
    }
}
