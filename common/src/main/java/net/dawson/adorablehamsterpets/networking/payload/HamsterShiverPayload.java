package net.dawson.adorablehamsterpets.networking.payload;

import net.dawson.adorablehamsterpets.AdorableHamsterPets;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * Carries the intended sound peak so each client can align its chosen recording with the same tremor.
 */
public record HamsterShiverPayload(int entityId, Identifier selected, double audioPeak, float pitch) implements CustomPayload {
    public static final Id<HamsterShiverPayload> ID = new Id<>(Identifier.of(AdorableHamsterPets.MOD_ID, "shiver"));
    public static final PacketCodec<RegistryByteBuf, HamsterShiverPayload> CODEC = PacketCodec.ofStatic(
            (buf, cue) -> {
                buf.writeVarInt(cue.entityId);
                buf.writeIdentifier(cue.selected);
                buf.writeDouble(cue.audioPeak);
                buf.writeFloat(cue.pitch);
            },
            buf -> new HamsterShiverPayload(buf.readVarInt(), buf.readIdentifier(), buf.readDouble(), buf.readFloat())
    );

    @Override
    public Id<HamsterShiverPayload> getId() {
        return ID;
    }
}
