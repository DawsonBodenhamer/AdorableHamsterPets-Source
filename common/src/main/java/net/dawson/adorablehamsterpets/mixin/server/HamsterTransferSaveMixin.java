package net.dawson.adorablehamsterpets.mixin.server;

import net.dawson.adorablehamsterpets.util.HamsterTransferJournal;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.storage.StorageIoWorker;
import net.minecraft.world.storage.EntityChunkDataAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.concurrent.CompletableFuture;

@Mixin(EntityChunkDataAccess.class)
public abstract class HamsterTransferSaveMixin {
    @Shadow @Final private ServerWorld world;

    @Redirect(method = "writeChunkData", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/storage/StorageIoWorker;setResult(Lnet/minecraft/util/math/ChunkPos;Lnet/minecraft/nbt/NbtCompound;)Ljava/util/concurrent/CompletableFuture;"))
    private CompletableFuture<Void> ahp$observeEntitySave(StorageIoWorker storage, ChunkPos pos,
                                                         NbtCompound data) {
        CompletableFuture<Void> write = storage.setResult(pos, data);
        if (data != null) HamsterTransferJournal.onEntitySave(world, data, write);
        return write;
    }
}
