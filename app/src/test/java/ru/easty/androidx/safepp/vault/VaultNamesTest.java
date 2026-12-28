package ru.easty.androidx.safepp.vault;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class VaultNamesTest {
    @Test public void stableAcrossReorderingAndRestore() {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();
        var names = VaultNames.assign(List.of(a,b), Map.of(), n -> "Сейф " + n);
        assertEquals("Сейф 1", names.get(a));
        names.put(a, "Работа");
        var next = VaultNames.assign(List.of(c,b,a), names, n -> "Сейф " + n);
        assertEquals("Работа", next.get(a));
        assertEquals("Сейф 2", next.get(b));
        assertEquals("Сейф 1", next.get(c));
    }

    @Test public void uniqueIgnoringCase() {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        var names = Map.of(a, "Личный", b, "Работа");
        assertFalse(VaultNames.available(names, a, "  "));
        assertFalse(VaultNames.available(names, a, "работа"));
        assertTrue(VaultNames.available(names, a, "ЛИЧНЫЙ"));
    }
}
