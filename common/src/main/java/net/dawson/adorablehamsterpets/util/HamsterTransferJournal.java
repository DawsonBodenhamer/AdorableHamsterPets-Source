package net.dawson.adorablehamsterpets.util;

import net.dawson.adorablehamsterpets.AdorableHamsterPets;
import net.dawson.adorablehamsterpets.entity.ModEntities;
import net.dawson.adorablehamsterpets.entity.ShoulderLocation;
import net.dawson.adorablehamsterpets.entity.custom.HamsterEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.nbt.NbtElement;
import net.minecraft.server.MinecraftServer;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.BlockPos;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;

/**
 * Records pickup and release for each slot so recovery can tell whether a transfer finished.
 */
public final class HamsterTransferJournal {
    private static final Map<MinecraftServer, Map<UUID, Path>> PENDING = new WeakHashMap<>();
    private static final int MAX_BYTES = 1024 * 1024;

    private HamsterTransferJournal() {}

    private static Path file(PlayerEntity player, String slot) {
        if (!slot.equals(HamsterTransfers.PETTING)) ShoulderLocation.valueOf(slot);
        return player.getWorld().getServer().getSavePath(WorldSavePath.ROOT)
                .resolve("data/adorablehamsterpets/transfers")
                .resolve(player.getUuid() + "-" + slot + ".dat");
    }

    private static synchronized void write(Path path, NbtCompound record) throws IOException {
        Files.createDirectories(path.getParent());
        Path pending = Files.createTempFile(path.getParent(), "transfer-", ".tmp");
        try {
            NbtIo.write(record, pending.toFile());
            if (Files.size(pending) > MAX_BYTES) throw new IOException("Transfer exceeds storage limit");
            try (FileChannel channel = FileChannel.open(pending, StandardOpenOption.WRITE)) {
                channel.force(true);
            }
            Files.move(pending, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    static NbtCompound read(PlayerEntity player, String slot) throws IOException {
        Path path = file(player, slot);
        if (Files.notExists(path)) return new NbtCompound();
        if (Files.size(path) > MAX_BYTES) throw new IOException("Oversized transfer");
        NbtCompound record = NbtIo.read(path.toFile());
        if (record == null || !record.containsUuid("Owner") || !record.getUuid("Owner").equals(player.getUuid())
                || !record.containsUuid("Move") || !record.containsUuid("Pet")
                || !slot.equals(record.getString("Slot")) || record.getInt("Schema") != 1) {
            throw new IOException("Invalid transfer for " + slot);
        }
        return record;
    }

    static boolean prepare(PlayerEntity player, HamsterEntity pet, NbtCompound entry, NbtCompound compact) {
        String slot = entry.getString("Slot");
        try {
            NbtCompound previous = read(player, slot);
            if (!previous.isEmpty() && !previous.getBoolean("Released")) {
                // A crash before pickup can leave the original pet in the world
                if (!previous.getUuid("Pet").equals(pet.getUuid()) || !player.getUuid().equals(pet.getOwnerUuid())
                        || previous.containsUuid("Destination")
                        || !java.util.Objects.equals(previous.get("PreviousMove"), entry.get("PreviousMove"))
                        || !sameCollar(previous, entry)) return false;
            }
            NbtCompound record = entry.copy();
            record.putString("Dimension", pet.getWorld().getRegistryKey().getValue().toString());
            record.putLong("Origin", pet.getBlockPos().asLong());
            record.put("State", compact.copy());
            write(file(player, slot), record);
            Map<UUID, Path> moves = PENDING.get(player.getServer());
            if (moves != null && previous.containsUuid("Move")) moves.remove(previous.getUuid("Move"));
            return true;
        } catch (IOException failure) {
            AdorableHamsterPets.LOGGER.warn("Could not save hamster transfer for {}", player.getUuid(), failure);
            return false;
        }
    }

    static boolean matches(NbtCompound saved, NbtCompound entry) {
        return entry.containsUuid("Move") && entry.containsUuid("Pet") && entry.containsUuid("Owner")
                && saved.getUuid("Move").equals(entry.getUuid("Move"))
                && saved.getUuid("Pet").equals(entry.getUuid("Pet"))
                && saved.getUuid("Owner").equals(entry.getUuid("Owner"))
                && saved.getString("Slot").equals(entry.getString("Slot"));
    }

    private static boolean sameCollar(NbtCompound first, NbtCompound second) {
        NbtCompound a = first.getCompound("Equipment");
        NbtCompound b = second.getCompound("Equipment");
        return a.getBoolean("HasPetCollar") == b.getBoolean("HasPetCollar")
                && java.util.Objects.equals(a.get("StoredPetEnchantments"), b.get("StoredPetEnchantments"));
    }

    static void confirmOriginal(PlayerEntity player, String slot, NbtCompound record, HamsterEntity live) {
        if (record.containsUuid("Destination") || !live.isAlive() || !live.getUuid().equals(record.getUuid("Pet"))
                || !player.getUuid().equals(live.getOwnerUuid())) return;
        UUID prior = record.containsUuid("PreviousMove") ? record.getUuid("PreviousMove") : null;
        if (!java.util.Objects.equals(prior, live.getTransferId())) return;
        NbtCompound equipment = RedomesticateCompat.capture(player, live);
        if (equipment == null) return;
        NbtCompound current = new NbtCompound();
        current.put("Equipment", equipment);
        if (sameCollar(record, current)) retire(file(player, slot), record.getUuid("Move"));
    }

    static boolean stage(PlayerEntity player, String slot, NbtCompound entry, Entity destination) {
        try {
            NbtCompound record = read(player, slot);
            if (record.isEmpty()) return true;
            if (!matches(record, entry) || record.getBoolean("Released")) return false;
            record.putUuid("Destination", destination.getUuid());
            record.putString("Dimension", destination.getWorld().getRegistryKey().getValue().toString());
            record.putLong("Origin", destination.getBlockPos().asLong());
            if (!entry.contains("Equipment")) record.remove("Equipment");
            write(file(player, slot), record);
            return true;
        } catch (IOException failure) {
            AdorableHamsterPets.LOGGER.warn("Could not stage hamster transfer for {}", player.getUuid(), failure);
            return false;
        }
    }

    static void finish(PlayerEntity player, String slot, NbtCompound entry) {
        try {
            NbtCompound record = read(player, slot);
            if (record.isEmpty() || !matches(record, entry) || record.getBoolean("Released")) return;
            UUID move = entry.getUuid("Move");
            Path path = file(player, slot);
            PENDING.computeIfAbsent(player.getServer(), server -> new ConcurrentHashMap<>()).put(move, path);
            record.putBoolean("Released", true);
            write(path, record);
        } catch (IOException failure) {
            AdorableHamsterPets.LOGGER.error("Could not mark hamster transfer for {}", player.getUuid(), failure);
        }
    }

    // Only a successful write containing this exact move can retire its backup
    public static void onEntitySave(ServerWorld world, NbtCompound chunk, CompletableFuture<Void> write) {
        Map<UUID, Path> moves = PENDING.get(world.getServer());
        if (moves == null || moves.isEmpty()) return;
        for (NbtElement element : chunk.getList("Entities", NbtElement.COMPOUND_TYPE)) {
            NbtCompound entity = (NbtCompound) element;
            UUID move;
            if (entity.containsUuid("AHPTransferId")) {
                move = entity.getUuid("AHPTransferId");
            } else if (entity.contains("AHPTransfer") && entity.getCompound("AHPTransfer").containsUuid("Move")) {
                move = entity.getCompound("AHPTransfer").getUuid("Move");
            } else if (entity.contains("HamsterNBT") && entity.getCompound("HamsterNBT").containsUuid("AHPTransferId")) {
                move = entity.getCompound("HamsterNBT").getUuid("AHPTransferId");
            } else {
                continue;
            }
            Path path = moves.get(move);
            if (path == null) continue;
            write.thenRun(() -> {
                if (retire(path, move)) moves.remove(move, path);
            });
        }
    }

    private static synchronized boolean retire(Path path, UUID move) {
        try {
            NbtCompound record = NbtIo.read(path.toFile());
            if (record == null || !record.containsUuid("Move") || !move.equals(record.getUuid("Move"))) return true;
            record.remove("Equipment");
            record.remove("State");
            record.putBoolean("Released", true);
            write(path, record);
            return true;
        } catch (IOException failure) {
            AdorableHamsterPets.LOGGER.error("Could not retire hamster transfer {}", move, failure);
            return false;
        }
    }

    static boolean pending(ServerWorld world, NbtCompound record) {
        Map<UUID, Path> moves = PENDING.get(world.getServer());
        return moves != null && moves.containsKey(record.getUuid("Move"));
    }

    static void reopen(PlayerEntity player, String slot, NbtCompound record) throws IOException {
        record.remove("Released");
        record.remove("Destination");
        if (!RedomesticateCompat.installed()) record.remove("Equipment");
        write(file(player, slot), record);
    }

    static boolean originLoaded(ServerWorld world, NbtCompound record) {
        if (!world.getRegistryKey().getValue().toString().equals(record.getString("Dimension"))) return false;
        BlockPos origin = BlockPos.fromLong(record.getLong("Origin"));
        return world.isChunkLoaded(origin.getX() >> 4, origin.getZ() >> 4)
                && world.shouldTickEntity(origin);
    }

    static boolean hasCarrier(ServerWorld world, NbtCompound saved) {
        UUID move = saved.getUuid("Move");
        for (ServerWorld level : world.getServer().getWorlds()) {
            if (saved.containsUuid("Destination") && level.getEntity(saved.getUuid("Destination")) != null) return true;
            // A failed handoff may leave only the original pickup record
            if (!level.getEntitiesByType(ModEntities.HAMSTER_PROJECTILE.get(), p -> p.carriesTransfer(move)).isEmpty()
                    || !level.getEntitiesByType(ModEntities.HAMSTER_TREE_SEARCHER.get(), t -> t.carriesTransfer(move)).isEmpty()) return true;
        }
        return false;
    }

    static boolean loadedElsewhere(ServerWorld world, UUID pet) {
        for (ServerWorld other : world.getServer().getWorlds()) {
            if (other != world && other.getEntity(pet) != null) return true;
        }
        return false;
    }
}
