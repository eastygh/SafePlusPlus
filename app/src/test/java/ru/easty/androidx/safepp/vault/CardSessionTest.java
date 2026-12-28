package ru.easty.androidx.safepp.vault;

import java.util.List;
import java.util.UUID;
import org.junit.Test;
import static org.junit.Assert.*;

import ru.easty.androidx.safepp.database.*;

public class CardSessionTest {
    private final Card card = new Card("id", null, "Почта", "LOGIN");
    private final CardField login = new CardField("id", 0, "Login", "user", false);
    private final CardField secret = new CardField("id", 1, "Password", " a\nb ", true);
    private final MemoryCards cards = new MemoryCards();
    private final VaultSession session = new VaultSession(UUID.randomUUID(), new VaultStore() {
        public SettingsDao settings() { throw new AssertionError(); }
        public FolderDao folders() { throw new AssertionError(); }
        public SearchDao search() { throw new AssertionError(); }
        public AttachmentDao attachments() { throw new AssertionError(); }
        public CardDao cards() { return cards; }
        public void close() {}
    });

    @Test public void preservesOrderAndSecretWhitespaceUntilLocked() {
        session.saveCard(card, List.of(login, secret));
        assertEquals("Почта", session.cards(null).get(0).title);
        assertEquals(" a\nb ", session.fields("id").get(1).value);
        assertTrue(session.fields("id").get(1).secret);
        session.close();
        assertThrows(IllegalStateException.class, () -> session.fields("id"));
        assertThrows(IllegalStateException.class, () -> session.cards(null));
        assertThrows(IllegalStateException.class, () -> session.saveCard(card, List.of(login)));
        assertThrows(IllegalStateException.class, () -> session.deleteCard("id"));
    }

    @Test public void rejectsInvalidReplacementBeforeWriting() {
        session.saveCard(card, List.of(login));
        assertThrows(IllegalArgumentException.class, () -> session.saveCard(card, List.of()));
        assertThrows(IllegalArgumentException.class, () -> session.saveCard(card, List.of(secret)));
        assertThrows(IllegalArgumentException.class, () -> session.saveCard(card,
                List.of(new CardField("other", 0, "X", "x", false))));
        assertThrows(IllegalArgumentException.class, () -> session.saveCard(card,
                List.of(new CardField("id", 0, " ", "x", false))));
        assertEquals(List.of(login), session.fields("id"));
    }

    private static final class MemoryCards extends CardDao {
        public boolean vaultEmpty() { return saved == null; }
        private Card saved;
        private List<CardField> values;
        public Card get(String id) { return saved; }
        public List<Card> list(String parent) { return List.of(saved); }
        public List<CardField> fields(String id) { return values; }
        public int delete(String id) { throw new AssertionError(); }
        protected void insertFolders(List<Folder> folders) { throw new AssertionError(); }
        protected void insertCards(List<Card> cards) { throw new AssertionError(); }
        protected void put(Card card) { saved = card; }
        protected void insert(List<CardField> fields) { values = fields; }
        protected void clear(String id) { values = List.of(); }
    }
}
