package ru.easty.androidx.safepp.vault;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.IntFunction;

public final class VaultNames {
    private VaultNames() {}

    public static Map<UUID, String> assign(Collection<UUID> ids, Map<UUID, String> saved,
                                           IntFunction<String> label) {
        Map<UUID, String> result = new HashMap<>();
        var used = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
        for (UUID id : ids) {
            String name = saved.get(id);
            if (name != null && !name.isBlank() && used.add(name)) result.put(id, name);
        }
        int number = 1;
        for (UUID id : ids) {
            if (result.containsKey(id)) continue;
            String name;
            do { name = label.apply(number++); } while (!used.add(name));
            result.put(id, name);
        }
        return result;
    }

    public static boolean available(Map<UUID, String> names, UUID current, String name) {
        return !name.isBlank() && names.entrySet().stream().noneMatch(entry ->
                !entry.getKey().equals(current) && name.equalsIgnoreCase(entry.getValue()));
    }
}
