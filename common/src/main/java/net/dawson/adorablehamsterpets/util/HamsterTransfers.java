package net.dawson.adorablehamsterpets.util;

import net.dawson.adorablehamsterpets.accessor.PlayerEntityAccessor;
import net.dawson.adorablehamsterpets.entity.ShoulderLocation;
import net.dawson.adorablehamsterpets.entity.custom.HamsterEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.server.world.ServerWorld;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Keeps each hamster's equipment and health separate from the shoulder and projectile data sent to clients.
 */
public final class HamsterTransfers {
    public static final String PETTING = "Petting";
    private static final String KEY = "AHPTransfers";
    private final Map<String, NbtCompound> records = new HashMap<>();
    private int recoveryDelay;

    public static HamsterTransfers of(PlayerEntity player) {
        return ((PlayerEntityAccessor) player).ahp$getTransfers();
    }

    public void read(NbtCompound player) {
        records.clear();
        recoveryDelay = 20;
        NbtCompound root = player.getCompound(KEY);
        readSlot(root, PETTING);
        for (ShoulderLocation slot : ShoulderLocation.values()) readSlot(root, slot.name());
    }

    private void readSlot(NbtCompound root, String slot) {
        if (root.contains(slot)) records.put(slot, readRecord(root, slot));
    }

    public static NbtCompound readRecord(NbtCompound root, String key) {
        NbtCompound entry = root.getCompound(key).copy();
        if (!RedomesticateCompat.installed()) entry.remove("Equipment");
        return entry;
    }

    public void write(NbtCompound player) {
        if (records.isEmpty()) return;
        NbtCompound root = new NbtCompound();
        records.forEach((slot, value) -> root.put(slot, value.copy()));
        player.put(KEY, root);
    }

    public boolean capture(PlayerEntity player, HamsterEntity hamster, String slot) {
        if (records.containsKey(slot) || hamster.isRemoved()) return false;
        NbtCompound equipment = RedomesticateCompat.capture(player, hamster);
        if (equipment == null) return false;
        if (equipment.isEmpty() && hamster.getTransferId() == null) return true;
        if (!player.getUuid().equals(hamster.getOwnerUuid())) return false;
        NbtCompound entry = new NbtCompound();
        entry.putInt("Schema", 1);
        entry.putString("Slot", slot);
        entry.putUuid("Move", UUID.randomUUID());
        if (hamster.getTransferId() != null) entry.putUuid("PreviousMove", hamster.getTransferId());
        entry.putUuid("Pet", hamster.getUuid());
        entry.putUuid("Owner", player.getUuid());
        entry.putFloat("Health", hamster.getHealth());
        if (!equipment.isEmpty()) entry.put("Equipment", equipment);
        if (!HamsterTransferJournal.prepare(player, hamster, entry, HamsterNbtUtil.saveToHamsterState(hamster).toNbt())) {
            player.sendMessage(net.minecraft.text.Text.translatable("message.adorablehamsterpets.transfer_unavailable"), true);
            return false;
        }
        records.put(slot, entry);
        return true;
    }

    public NbtCompound copy(String slot) {
        return records.containsKey(slot) ? records.get(slot).copy() : new NbtCompound();
    }

    public boolean isUnreadableLegacySlot(String slot, NbtCompound data) {
        return !records.containsKey(slot) && HamsterState.fromNbt(data.copy()).isEmpty();
    }

    public boolean stage(PlayerEntity player, String slot, Entity destination) {
        NbtCompound entry = records.get(slot);
        return entry == null || HamsterTransferJournal.stage(player, slot, entry, destination);
    }

    public void finish(PlayerEntity player, String slot) {
        NbtCompound entry = records.remove(slot);
        if (entry != null) HamsterTransferJournal.finish(player, slot, entry);
    }

    public void recoverAfterLoad(PlayerEntity player, boolean petting) {
        if (recoveryDelay <= 0 || --recoveryDelay != 0 || !(player.getWorld() instanceof ServerWorld world)) return;
        PlayerEntityAccessor accessor = (PlayerEntityAccessor) player;
        for (ShoulderLocation slot : ShoulderLocation.values()) {
            recoverSlot(world, player, slot.name(), accessor.getShoulderHamster(slot).isEmpty());
        }
        recoverSlot(world, player, PETTING, !petting);
    }

    private void recoverSlot(ServerWorld world, PlayerEntity player, String slot, boolean empty) {
        try {
            NbtCompound saved = HamsterTransferJournal.read(player, slot);
            if (saved.isEmpty() || !saved.contains("State") || HamsterTransferJournal.pending(world, saved)) return;
            UUID id = saved.getUuid("Pet");
            if (saved.containsUuid("Destination") && !empty) {
                NbtCompound held = records.get(slot);
                if (held == null || !HamsterTransferJournal.matches(saved, held)) return;
            } else if (!empty || records.containsKey(slot)) return;
            if (!HamsterTransferJournal.originLoaded(world, saved)) {
                recoveryDelay = 100;
                return;
            }
            if (world.getEntity(id) instanceof HamsterEntity live) {
                if (empty) HamsterTransferJournal.confirmOriginal(player, slot, saved, live);
                return;
            }
            if (world.getEntity(id) != null || HamsterTransferJournal.loadedElsewhere(world, id)) return;
            if (HamsterTransferJournal.hasCarrier(world, saved)) return;
            if (saved.containsUuid("Destination")) {
                HamsterTransferJournal.reopen(player, slot, saved);
                if (!empty) return;
            } else if (saved.getBoolean("Released")) return;
            NbtCompound data = saved.getCompound("State");
            var state = HamsterState.fromNbt(data.copy());
            if (state.isEmpty() || !id.equals(state.get().entityUuid())) return;
            PlayerEntityAccessor target = (PlayerEntityAccessor) player;
            if (target.ahp$getInTransitHamsters().stream().anyMatch(n -> n.containsUuid("UUID") && id.equals(n.getUuid("UUID")))) return;
            for (ShoulderLocation other : ShoulderLocation.values()) {
                var occupied = target.getShoulderHamster(other);
                if (!occupied.isEmpty() && HamsterState.fromNbt(occupied.copy()).map(s -> id.equals(s.entityUuid())).orElse(true)) return;
            }
            saved.remove("State");
            if (!RedomesticateCompat.installed()) saved.remove("Equipment");
            if (PETTING.equals(slot)) {
                if (!target.ahp$receivePetting(data)) return;
            } else {
                ShoulderLocation location = ShoulderLocation.valueOf(slot);
                target.adorablehamsterpets$getMountOrderQueue().addLast(location);
                target.setShoulderHamster(location, data.copy());
            }
            records.put(slot, saved);
        } catch (IOException failure) {
            net.dawson.adorablehamsterpets.AdorableHamsterPets.LOGGER.warn("Cannot recover hamster slot {}", slot, failure);
        }
    }

    public boolean alreadyReleased(PlayerEntity player, String slot, NbtCompound compact) {
        NbtCompound entry = records.get(slot);
        if (entry == null || !entry.containsUuid("Move") || !entry.containsUuid("Pet")
                || !entry.containsUuid("Owner") || !entry.getUuid("Owner").equals(player.getUuid())
                || !(player.getWorld() instanceof ServerWorld world)) return false;
        UUID pet = entry.getUuid("Pet");
        if (!(world.getEntity(pet) instanceof HamsterEntity live) || !live.isAlive()
                || !player.getUuid().equals(live.getOwnerUuid()) || !entry.getUuid("Move").equals(live.getTransferId())
                || HamsterState.fromNbt(compact.copy()).filter(state -> pet.equals(state.entityUuid())).isEmpty()) return false;
        try {
            NbtCompound saved = HamsterTransferJournal.read(player, slot);
            if (!saved.getBoolean("Released") || !HamsterTransferJournal.matches(saved, entry)) return false;
            NbtCompound current = RedomesticateCompat.capture(player, live);
            NbtCompound expected = entry.getCompound("Equipment");
            return current != null && current.getBoolean("HasPetCollar") == expected.getBoolean("HasPetCollar")
                    && java.util.Objects.equals(current.get("StoredPetEnchantments"), expected.get("StoredPetEnchantments"));
        } catch (IOException failure) {
            return false;
        }
    }

    public void moveTo(HamsterTransfers destination, String slot) {
        NbtCompound record = records.remove(slot);
        if (record != null) destination.records.put(slot, record);
    }

    public boolean restore(PlayerEntity player, HamsterEntity hamster, String slot) {
        NbtCompound entry = records.get(slot);
        if (entry == null) return true;
        if (!slot.equals(entry.getString("Slot"))) return false;
        try {
            NbtCompound saved = HamsterTransferJournal.read(player, slot);
            if (!saved.isEmpty() && (!HamsterTransferJournal.matches(saved, entry) || saved.getBoolean("Released"))) return false;
            if (saved.containsUuid("Destination") && player.getWorld() instanceof ServerWorld world) {
                UUID destination = saved.getUuid("Destination");
                if (world.getEntity(destination) != null || HamsterTransferJournal.loadedElsewhere(world, destination)) return false;
            }
        } catch (IOException failure) {
            return false;
        }
        return restore(entry, hamster, player.getUuid());
    }

    public static boolean restore(NbtCompound entry, HamsterEntity hamster, UUID owner) {
        if (entry.getInt("Schema") != 1 || !entry.containsUuid("Pet") || !entry.containsUuid("Move")
                || !entry.containsUuid("Owner") || !entry.getUuid("Pet").equals(hamster.getUuid())
                || !entry.getUuid("Owner").equals(owner) || !owner.equals(hamster.getOwnerUuid())
                || !entry.contains("Health", NbtElement.FLOAT_TYPE)
                || entry.contains("Equipment") && !entry.contains("Equipment", NbtElement.COMPOUND_TYPE)) return false;
        float health = entry.getFloat("Health");
        if (!Float.isFinite(health) || health <= 0
                || !RedomesticateCompat.restore(hamster, entry.getCompound("Equipment"))) return false;
        hamster.setTransferId(entry.getUuid("Move"));
        hamster.setHealth(Math.min(health, hamster.getMaxHealth()));
        return true;
    }

    public static boolean spawn(ServerWorld world, HamsterEntity hamster) {
        if (world.getEntity(hamster.getUuid()) != null) return false;
        world.spawnEntityAndPassengers(hamster);
        return !hamster.isRemoved() && world.getEntity(hamster.getUuid()) == hamster;
    }

    public static void transferShoulder(PlayerEntity previous, PlayerEntity replacement,
                                        ShoulderLocation slot, NbtCompound data) {
        PlayerEntityAccessor source = (PlayerEntityAccessor) previous;
        PlayerEntityAccessor target = (PlayerEntityAccessor) replacement;
        if (!previous.getUuid().equals(replacement.getUuid()) || !target.getShoulderHamster(slot).isEmpty()) return;
        if (!target.adorablehamsterpets$getMountOrderQueue().contains(slot)) {
            target.adorablehamsterpets$getMountOrderQueue().addLast(slot);
        }
        target.setShoulderHamster(slot, data.copy());
        of(previous).moveTo(of(replacement), slot.name());
        source.adorablehamsterpets$getMountOrderQueue().remove(slot);
        source.setShoulderHamster(slot, new NbtCompound());
    }
}
