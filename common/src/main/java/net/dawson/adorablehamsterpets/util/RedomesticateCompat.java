package net.dawson.adorablehamsterpets.util;

import dev.architectury.platform.Platform;
import net.dawson.adorablehamsterpets.entity.custom.HamsterEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Preserves collars, enchantments, bed links and ability timers when Redomesticate is installed.
 * A Disc Jockey hamster can be picked up once both the hamster and its jukebox report an empty disc slot.
 */
public final class RedomesticateCompat {
    private static final String MOD = "redomesticate";
    private static final String COLLAR = "HasPetCollar";
    private static final String ENCHANTMENTS = "StoredPetEnchantments";
    private static final String DISC = "PetJukeboxFollowerDisc";
    private static final List<String> COUNTERS = List.of(
            "CollarSwapCooldown", "PetHealingAuraTime", "PetBlazingProtectionBars",
            "PetBlazingProtectionCooldown", "PetPsychicWallCooldown", "PetIntimidationCooldown",
            "PetShadowPunchCooldown");
    private static final List<String> BED = List.of("PetBedDimension", "PetBedX", "PetBedY", "PetBedZ");

    private RedomesticateCompat() {}

    private record Bridge(Method read, Method write, Class<?> follower, Method following, Method recordItem) {
        private static final Bridge INSTANCE = discover();

        @Nullable
        private static Bridge discover() {
            if (!installed()) return null;
            String version = Platform.getMod(MOD).getVersion();
            if (!Set.of("1.11.2", "2.2.1+1.21.1", "2.2.1").contains(version)) return null;
            try {
                Class<?> data = Class.forName("com.evandev.redomesticate.util.ModEntityData");
                Class<?> follower = Class.forName("com.evandev.redomesticate.content.entity.FollowingJukeboxEntity");
                return new Bridge(
                        data.getMethod("getEntityTag", LivingEntity.class),
                        data.getMethod("setEntityTag", LivingEntity.class, NbtCompound.class),
                        follower, follower.getMethod("getFollowing"), follower.getMethod("getRecordItem"));
            } catch (ReflectiveOperationException | LinkageError failure) {
                return null;
            }
        }

        private boolean hasEmptyFollower(HamsterEntity hamster) throws ReflectiveOperationException {
            int matches = 0;
            for (var entity : hamster.getWorld().getOtherEntities(hamster, hamster.getBoundingBox().expand(12))) {
                if (!follower.isInstance(entity) || following.invoke(entity) != hamster) continue;
                if (++matches > 1 || !(recordItem.invoke(entity) instanceof ItemStack stack) || !stack.isEmpty()) {
                    return false;
                }
            }
            return matches == 1;
        }
    }

    public static boolean installed() {
        return Platform.isModLoaded(MOD);
    }

    @Nullable
    private static NbtCompound select(HamsterEntity hamster, NbtCompound data) {
        NbtCompound result = new NbtCompound();
        for (String flag : List.of(COLLAR, "HasPetBed")) {
            if (data.contains(flag) && !data.contains(flag, NbtElement.BYTE_TYPE)) return null;
            if (data.getBoolean(flag)) result.putBoolean(flag, true);
        }
        if (data.getBoolean("HasPetBed")) {
            if (!data.contains("PetBedDimension", NbtElement.STRING_TYPE)
                    || data.getString("PetBedDimension").length() > 256
                    || Identifier.tryParse(data.getString("PetBedDimension")) == null) return null;
            for (String key : BED) {
                if (!key.equals("PetBedDimension") && !data.contains(key, NbtElement.INT_TYPE)) return null;
                result.put(key, data.get(key).copy());
            }
            BlockPos bed = new BlockPos(data.getInt("PetBedX"), data.getInt("PetBedY"), data.getInt("PetBedZ"));
            if (!BlockPos.fromLong(bed.asLong()).equals(bed)) return null;
        }
        if (data.contains(ENCHANTMENTS)) {
            if (!data.contains(ENCHANTMENTS, NbtElement.LIST_TYPE)) return null;
            var list = data.getList(ENCHANTMENTS, NbtElement.COMPOUND_TYPE);
            if (list != data.get(ENCHANTMENTS) || list.size() > 64 || !list.isEmpty() && !data.getBoolean(COLLAR)) return null;
            var registry = hamster.getWorld().getRegistryManager().get(RegistryKeys.ENCHANTMENT);
            Set<Identifier> seen = new HashSet<>();
            for (int i = 0; i < list.size(); i++) {
                var entry = list.getCompound(i);
                if (entry.getSize() != 2 || !entry.contains("lvl", NbtElement.SHORT_TYPE)
                        || entry.getString("id").length() > 256) return null;
                Identifier id = Identifier.tryParse(entry.getString("id"));
                if (id == null || !seen.add(id)) return null;
                var enchantment = registry.get(id);
                int level = entry.getShort("lvl");
                if (enchantment == null || level < 1 || level > enchantment.getMaxLevel()) return null;
            }
            if (!list.isEmpty()) result.put(ENCHANTMENTS, list.copy());
        }
        for (String key : COUNTERS) {
            if (!data.contains(key)) continue;
            if (!data.contains(key, NbtElement.INT_TYPE)) return null;
            int value = data.getInt(key);
            if (value > 1_728_000 || value < (key.equals("PetHealingAuraTime") ? -1_728_000 : 0)) return null;
            result.putInt(key, value);
        }
        return result;
    }

    /**
     * Returns an empty compound when there is nothing to carry, or null to block pickup.
     */
    @Nullable
    public static NbtCompound capture(PlayerEntity player, HamsterEntity hamster) {
        if (!installed()) return new NbtCompound();
        Bridge bridge = Bridge.INSTANCE;
        if (bridge == null) return refuse(player, false);
        try {
            NbtCompound data = (NbtCompound) bridge.read.invoke(null, hamster);
            if (data == null || data.isEmpty()) return new NbtCompound();
            if (data.contains(DISC)) return refuse(player, true);
            if (data.getInt("PetImmunityTimer") > 0 || data.getInt("PetFrozenTime") > 0) return refuse(player, false);
            var result = select(hamster, data);
            if (result == null) return refuse(player, false);
            for (var entry : result.getList(ENCHANTMENTS, NbtElement.COMPOUND_TYPE)) {
                if ("redomesticate:disc_jockey".equals(((NbtCompound) entry).getString("id"))
                        && !bridge.hasEmptyFollower(hamster)) return refuse(player, true);
            }
            return result;
        } catch (ReflectiveOperationException | LinkageError failure) {
            return refuse(player, false);
        }
    }

    private static NbtCompound refuse(PlayerEntity player, boolean disc) {
        player.sendMessage(Text.translatable(disc ? "message.adorablehamsterpets.eject_disc"
                : "message.adorablehamsterpets.transfer_unavailable"), true);
        return null;
    }

    static boolean restore(HamsterEntity hamster, NbtCompound saved) {
        if (saved.isEmpty() || !installed()) return true;
        Bridge bridge = Bridge.INSTANCE;
        if (bridge == null || !saved.equals(select(hamster, saved))) return false;
        try {
            NbtCompound current = (NbtCompound) bridge.read.invoke(null, hamster);
            if (current != null && (current.getBoolean(COLLAR) || current.contains(DISC)
                    || current.getBoolean("HasPetBed") || current.contains(ENCHANTMENTS))) return false;
            NbtCompound merged = current == null ? new NbtCompound() : current.copy();
            merged.copyFrom(saved.copy());
            bridge.write.invoke(null, hamster, merged);
            NbtCompound applied = (NbtCompound) bridge.read.invoke(null, hamster);
            return applied != null && saved.getKeys().stream().allMatch(key -> saved.get(key).equals(applied.get(key)));
        } catch (ReflectiveOperationException | LinkageError failure) {
            return false;
        }
    }
}
