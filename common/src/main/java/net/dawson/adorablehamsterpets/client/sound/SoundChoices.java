package net.dawson.adorablehamsterpets.client.sound;

import net.minecraft.util.Identifier;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntUnaryOperator;
import java.util.function.Predicate;

/**
 * Filters each sound pool for one listener. Repeated entries preserve the original selection weights.
 */
final class SoundChoices {
    private final Map<List<Identifier>, List<Identifier>> choices = new HashMap<>();
    private final Map<Identifier, List<Identifier>> unique = new HashMap<>();
    private final Set<Identifier> muted = new HashSet<>();
    private final SoundLevels levels;

    /* ──────────────────────────────────────────────────────────────────────────────
     *        Pool Filtering
     * ────────────────────────────────────────────────────────────────────────────*/

    SoundChoices(SoundLevels levels, List<List<Identifier>> pools, Predicate<Identifier> available) {
        this.levels = levels;
        Set<Identifier> ambiguous = new HashSet<>();
        for (List<Identifier> pool : pools) {
            for (Identifier id : pool) {
                List<Identifier> previous = unique.putIfAbsent(id, pool);
                if (previous != null && !previous.equals(pool)) ambiguous.add(id);
                if (!available.test(id) || levels.level(id) == 0) muted.add(id);
            }
            choices.put(pool, pool.stream().filter(id -> !muted.contains(id)).toList());
        }
        ambiguous.forEach(unique::remove);
    }

    /* ──────────────────────────────────────────────────────────────────────────────
     *        Selection
     * ────────────────────────────────────────────────────────────────────────────*/

    Identifier resolve(Identifier selected, IntUnaryOperator draw) {
        return resolve(selected, unique.get(selected), draw);
    }

    Identifier resolve(Identifier selected, List<Identifier> pool, IntUnaryOperator draw) {
        if (levels.overall() == 0) return null;
        if (selected != null && !muted.contains(selected) && levels.level(selected) > 0) return selected;
        if (pool == null) return null;
        List<Identifier> remaining = choices.getOrDefault(pool, List.of());
        return remaining.isEmpty() ? null : remaining.get(draw.applyAsInt(remaining.size()));
    }
}
