package net.dawson.adorablehamsterpets.client.sound;

import com.google.gson.JsonParseException;
import dev.architectury.platform.Platform;
import dev.architectury.registry.registries.RegistrySupplier;
import net.dawson.adorablehamsterpets.AdorableHamsterPets;
import net.dawson.adorablehamsterpets.entity.custom.HamsterEntity;
import net.dawson.adorablehamsterpets.networking.payload.HamsterShiverPayload;
import net.dawson.adorablehamsterpets.sound.HamsterAudio;
import net.dawson.adorablehamsterpets.sound.ModSounds;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.sound.SoundInstance;
import net.minecraft.client.sound.WeightedSoundSet;
import net.minecraft.registry.Registries;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.Identifier;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Applies the local player's volume settings and selects playable variants from each hamster sound pool.
 */
public final class HamsterMixer {
    /* ──────────────────────────────────────────────────────────────────────────────
     *        Settings and Sound Resources
     * ────────────────────────────────────────────────────────────────────────────*/

    private static final Path FILE = Platform.getConfigFolder().resolve(AdorableHamsterPets.MOD_ID).resolve("sounds.json");
    private static final Map<List<RegistrySupplier<SoundEvent>>, List<Identifier>> POOLS = new IdentityHashMap<>();
    private static SoundLevels levels = new SoundLevels();
    private static SoundChoices choices;
    private static int generation;

    private HamsterMixer() {}

    /* ──────────────────────────────────────────────────────────────────────────────
     *        Settings Lifecycle
     * ────────────────────────────────────────────────────────────────────────────*/

    public static void init() {
        try {
            levels = SoundLevels.read(FILE);
        } catch (IOException | JsonParseException error) {
            AdorableHamsterPets.LOGGER.warn("Cannot read hamster audio preferences", error);
        }
    }

    public static SoundLevels draft() {
        return levels.copy();
    }

    public static void apply(SoundLevels draft) throws IOException {
        draft.write(FILE);
        levels = draft.copy();
        invalidate();
        MinecraftClient client = MinecraftClient.getInstance();
        // Refreshing a non-master channel recalculates all active sources at their own channel levels
        client.getSoundManager().updateSoundVolume(SoundCategory.NEUTRAL, client.options.getSoundVolume(SoundCategory.NEUTRAL));
    }

    public static void invalidate() {
        choices = null;
        generation++;
    }

    public static int generation() {
        return generation;
    }

    public static boolean enabled(Identifier id, SoundCategory category) {
        var options = MinecraftClient.getInstance().options;
        return levels.gain(id, false) > 0 && options.getSoundVolume(SoundCategory.MASTER) > 0
                && options.getSoundVolume(category) > 0 && available(id);
    }

    public static boolean available(Identifier id) {
        WeightedSoundSet set = MinecraftClient.getInstance().getSoundManager().get(id);
        return set != null && set.getWeight() > 0;
    }

    /* ──────────────────────────────────────────────────────────────────────────────
     *        Clip Selection and Playback
     * ────────────────────────────────────────────────────────────────────────────*/

    public static void playShiver(HamsterShiverPayload cue) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.world == null || !(client.world.getEntityById(cue.entityId()) instanceof HamsterEntity hamster)) return;
        SoundChoices current = choices();
        Identifier selected = current.resolve(cue.selected(), POOLS.get(ModSounds.HAMSTER_SHIVER_SOUNDS),
                ThreadLocalRandom.current()::nextInt);
        if (selected == null) return;
        for (ModSounds.TimedSound clip : ModSounds.HAMSTER_SHIVER_TIMED_SOUNDS) {
            if (!clip.sound().getId().equals(selected)) continue;
            long delay = (long) Math.ceil(cue.audioPeak() - clip.clipPeakOffsetTicks()) - client.world.getTime();
            if (delay <= -clip.durationTicks() || delay > 20) return;
            var sound = new PositionedSoundInstance(clip.sound().get(), hamster.getSoundCategory(), 0.03f,
                    cue.pitch(), SoundInstance.createRandom(), hamster.getX(), hamster.getY(), hamster.getZ());
            if (delay > 0) client.getSoundManager().play(sound, (int) delay);
            else client.getSoundManager().play(sound);
            return;
        }
    }

    public static SoundEvent choose(List<RegistrySupplier<SoundEvent>> pool) {
        Identifier selected = draw(pool);
        return selected == null ? null : Registries.SOUND_EVENT.get(selected);
    }

    public static ModSounds.TimedSound nextBreath() {
        Identifier selected = draw(ModSounds.HAMSTER_LABORED_BREATHING_SOUNDS);
        if (selected == null) return null;
        for (ModSounds.TimedSound clip : ModSounds.HAMSTER_LABORED_BREATHING_TIMED_SOUNDS) {
            if (clip.sound().getId().equals(selected)) return clip;
        }
        return null;
    }

    public static Identifier resolve(Identifier id) {
        HamsterAudio.Choice source = HamsterAudio.choice(id);
        if (source != null) {
            SoundChoices current = choices();
            return current.resolve(source.selected(), POOLS.get(source.pool()), ThreadLocalRandom.current()::nextInt);
        }
        Identifier original = HamsterAudio.original(id);
        if (!hasIndividualControl(original)) return levels.overall() > 0 ? original : null;
        if (id != original) return levels.gain(original, false) > 0 ? original : null;
        return choices().resolve(id, ThreadLocalRandom.current()::nextInt);
    }

    public static float scale(SoundInstance instance, float normal) {
        if (instance instanceof Voice voice && voice.ahp$isHamster()) {
            Identifier id = instance.getId();
            return normal * (hasIndividualControl(id) ? levels.gain(id, false) : levels.overall() / 100f);
        }
        return normal;
    }

    /* ──────────────────────────────────────────────────────────────────────────────
     *        Sound Catalog
     * ────────────────────────────────────────────────────────────────────────────*/

    public static Set<Identifier> catalog() {
        Set<Identifier> ids = new HashSet<>();
        Registries.SOUND_EVENT.getIds().stream().filter(HamsterMixer::hasIndividualControl).forEach(ids::add);
        return ids;
    }

    private static boolean hasIndividualControl(Identifier id) {
        if (!id.getNamespace().equals(AdorableHamsterPets.MOD_ID) || id.equals(ModSounds.ALARM_ORCHESTRA_HIT.getId())) {
            return false;
        }
        return HamsterAudio.owns(id) || id.equals(ModSounds.CHEESE_USE_SOUND.getId()) || id.equals(ModSounds.HAMSTER_DING.getId());
    }

    private static SoundChoices choices() {
        if (choices == null) {
            POOLS.clear();
            HamsterAudio.pools().forEach(pool -> POOLS.put(pool, pool.stream().map(RegistrySupplier::getId).toList()));
            choices = new SoundChoices(levels, List.copyOf(POOLS.values()), HamsterMixer::available);
        }
        return choices;
    }

    private static Identifier draw(List<RegistrySupplier<SoundEvent>> pool) {
        SoundChoices current = choices();
        return current.resolve(null, POOLS.get(pool), ThreadLocalRandom.current()::nextInt);
    }

    /* ──────────────────────────────────────────────────────────────────────────────
     *        Sound Instance Contracts
     * ────────────────────────────────────────────────────────────────────────────*/

    public interface Voice {
        boolean ahp$prepare();

        boolean ahp$isHamster();
    }

    /**
     * Marks previews that play the requested clip at its draft volume without applying saved settings.
     */
    public interface Preview {}
}
