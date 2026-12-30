package net.dawson.adorablehamsterpets.sound;

import dev.architectury.registry.registries.RegistrySupplier;
import net.dawson.adorablehamsterpets.AdorableHamsterPets;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Collects hamster sound pools during registration and distinguishes shared sounds emitted by hamsters.
 */
public final class HamsterAudio {
    private static final Map<Identifier, Choice> CHOICES = new HashMap<>();
    private static final Map<List<RegistrySupplier<SoundEvent>>, Map<Identifier, Identifier>> SHARED = new IdentityHashMap<>();
    private static final Map<Identifier, List<RegistrySupplier<SoundEvent>>> FIRST_POOL = new HashMap<>();
    private static final String BORROWED = "hamster_audio/";
    private static final Set<Identifier> EVENTS = new HashSet<>();
    private static final List<List<RegistrySupplier<SoundEvent>>> POOLS = new ArrayList<>();

    private HamsterAudio() {}

    /* ──────────────────────────────────────────────────────────────────────────────
     *        Registration
     * ────────────────────────────────────────────────────────────────────────────*/

    static void register(Identifier id) {
        EVENTS.add(id);
    }

    @SafeVarargs
    static List<RegistrySupplier<SoundEvent>> pool(RegistrySupplier<SoundEvent>... variants) {
        List<RegistrySupplier<SoundEvent>> pool = List.of(variants);
        POOLS.add(pool);
        for (var variant : pool) {
            Identifier id = variant.getId();
            register(id);
            var first = FIRST_POOL.putIfAbsent(id, pool);
            if (first != null && first != pool) {
                markShared(first, id);
                markShared(pool, id);
            }
        }
        return pool;
    }

    public static List<List<RegistrySupplier<SoundEvent>>> pools() {
        return List.copyOf(POOLS);
    }

    /**
     * Preserves the source pool on the wire when the same recording belongs to several pools.
     * Unambiguous events retain their normal registry identity.
     */
    static SoundEvent fromPool(List<RegistrySupplier<SoundEvent>> pool, SoundEvent selected) {
        var aliases = SHARED.get(pool);
        if (aliases == null) return selected;
        Identifier alias = aliases.get(selected.getId());
        return alias == null ? selected : SoundEvent.of(alias);
    }

    public static Choice choice(Identifier id) {
        return CHOICES.get(id);
    }

    private static void markShared(List<RegistrySupplier<SoundEvent>> pool, Identifier id) {
        Identifier alias = Identifier.of(AdorableHamsterPets.MOD_ID,
                "hamster_choice/" + POOLS.indexOf(pool) + "/" + id.getNamespace() + "/" + id.getPath());
        CHOICES.put(alias, new Choice(pool, id));
        SHARED.computeIfAbsent(pool, key -> new HashMap<>()).put(id, alias);
    }

    public static boolean owns(Identifier id) {
        return id.getNamespace().equals(AdorableHamsterPets.MOD_ID)
                && (id.getPath().startsWith("hamster_") || EVENTS.contains(id));
    }

    /* ──────────────────────────────────────────────────────────────────────────────
     *        Shared Sound Events
     * ────────────────────────────────────────────────────────────────────────────*/

    /**
     * Tags a hamster's use of a shared event for the receiving client.
     * Vanilla still controls the sound packet's recipients, seed and audible range.
     */
    public static SoundEvent borrowed(SoundEvent original) {
        Identifier id = original.getId();
        if (owns(id)) return original;
        Identifier tagged = Identifier.of(AdorableHamsterPets.MOD_ID, BORROWED + id.getNamespace() + "/" + id.getPath());
        float range = original.getDistanceToTravel(1);
        return range == original.getDistanceToTravel(2) ? SoundEvent.of(tagged, range) : SoundEvent.of(tagged);
    }

    public static Identifier original(Identifier id) {
        Choice source = choice(id);
        if (source != null) return source.selected();
        String path = id.getPath();
        if (!id.getNamespace().equals(AdorableHamsterPets.MOD_ID) || !path.startsWith(BORROWED)) return id;
        int split = path.indexOf('/', BORROWED.length());
        if (split <= BORROWED.length() || split == path.length() - 1) return id;
        Identifier original = Identifier.tryParse(path.substring(BORROWED.length(), split) + ":" + path.substring(split + 1));
        return original == null ? id : original;
    }

    public record Choice(List<RegistrySupplier<SoundEvent>> pool, Identifier selected) {}
}
