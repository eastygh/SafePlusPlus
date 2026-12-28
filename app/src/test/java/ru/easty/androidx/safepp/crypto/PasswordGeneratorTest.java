package ru.easty.androidx.safepp.crypto;

import java.util.EnumSet;
import org.junit.Test;
import static org.junit.Assert.*;
import ru.easty.androidx.safepp.crypto.PasswordGenerator.Group;

public class PasswordGeneratorTest {
    @Test public void allFifteenCombinationsUseExactlyTheSelectedGroups() {
        for (int bits = 1; bits < 16; bits++) {
            EnumSet<Group> selected = EnumSet.noneOf(Group.class);
            for (Group group : Group.values()) {
                if ((bits & (1 << group.ordinal())) != 0) selected.add(group);
            }
            for (int length : new int[]{8, 20, 64}) {
                for (int attempt = 0; attempt < 20; attempt++) {
                    char[] password = PasswordGenerator.generate(length, selected);
                    assertEquals(length, password.length);
                    EnumSet<Group> seen = EnumSet.noneOf(Group.class);
                    for (char c : password) {
                        boolean valid = false;
                        for (Group group : selected) {
                            if (group.characters.indexOf(c) >= 0) {
                                seen.add(group);
                                valid = true;
                            }
                        }
                        assertTrue(valid);
                    }
                    assertEquals(selected, seen);
                }
            }
        }
    }

    @Test public void invalidOptionsAreRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> PasswordGenerator.generate(20, EnumSet.noneOf(Group.class)));
        for (int length : new int[]{-1, 0, 7, 65}) {
            assertThrows(IllegalArgumentException.class,
                    () -> PasswordGenerator.generate(length, EnumSet.allOf(Group.class)));
        }
    }
}
