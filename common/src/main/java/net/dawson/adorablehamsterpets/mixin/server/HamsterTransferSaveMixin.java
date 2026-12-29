package net.dawson.adorablehamsterpets.mixin.server;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.dawson.adorablehamsterpets.util.HamsterTransferJournal;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.storage.ChunkPosKeyedStorage;
import net.minecraft.world.storage.EntityChunkDataAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.util.concurrent.CompletableFuture;

@Mixin(EntityChunkDataAccess.class)
public abstract class HamsterTransferSaveMixin {
    @Shadow @Final private ServerWorld world;

    @WrapOperation(method = "writeChunkData", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/storage/ChunkPosKeyedStorage;set(Lnet/minecraft/util/math/ChunkPos;Lnet/minecraft/nbt/NbtCompound;)Ljava/util/concurrent/CompletableFuture;"))
    private CompletableFuture<Void> ahp$observeEntitySave(ChunkPosKeyedStorage storage, ChunkPos pos,
                                                         NbtCompound data, Operation<CompletableFuture<Void>> original) {
        CompletableFuture<Void> write = original.call(storage, pos, data);
        if (data != null) HamsterTransferJournal.onEntitySave(world, data, write);
        return write;
    }
}
