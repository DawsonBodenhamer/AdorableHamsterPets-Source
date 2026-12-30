package net.dawson.adorablehamsterpets.client.sound;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import net.minecraft.util.Identifier;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;

/**
 * Stores the overall volume and individual overrides. Overrides survive temporary changes to the active resource packs.
 */
public final class SoundLevels {
    private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();

    private int overall = 100;
    private Map<String, Integer> levels = new HashMap<>();

    /* ──────────────────────────────────────────────────────────────────────────────
     *        Volume Controls
     * ────────────────────────────────────────────────────────────────────────────*/

    public SoundLevels copy() {
        SoundLevels result = new SoundLevels();
        result.overall = overall;
        result.levels.putAll(levels);
        return result;
    }

    public int overall() {
        return overall;
    }

    public void overall(int value) {
        overall = Math.max(0, Math.min(value, 100));
    }

    public int level(Identifier id) {
        return levels.getOrDefault(id.toString(), 100);
    }

    public void set(Identifier id, int value) {
        if (value >= 100) levels.remove(id.toString());
        else levels.put(id.toString(), Math.max(0, value));
    }

    public void resetAll() {
        overall = 100;
        levels.clear();
    }

    public float gain(Identifier id, boolean preview) {
        int value = level(id);
        return overall * (preview && value == 0 ? 25 : value) / 10000f;
    }

    /* ──────────────────────────────────────────────────────────────────────────────
     *        Persistence
     * ────────────────────────────────────────────────────────────────────────────*/

    static SoundLevels read(Path file) throws IOException, JsonParseException {
        if (!Files.exists(file)) return new SoundLevels();
        SoundLevels data = JSON.fromJson(Files.readString(file), SoundLevels.class);
        if (data == null) return new SoundLevels();
        data.overall(data.overall);
        if (data.levels == null) data.levels = new HashMap<>();
        data.levels.values().removeIf(value -> value == null || value >= 100);
        data.levels.replaceAll((key, value) -> Math.max(value, 0));
        return data;
    }

    void write(Path file) throws IOException {
        Files.createDirectories(file.getParent());
        Path temp = Files.createTempFile(file.getParent(), "sounds-", ".tmp");
        try {
            Files.writeString(temp, JSON.toJson(this));
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
