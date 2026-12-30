package net.dawson.adorablehamsterpets.mixin.client;

import net.dawson.adorablehamsterpets.client.sound.HamsterMixer;
import net.dawson.adorablehamsterpets.sound.HamsterAudio;
import net.minecraft.client.sound.AbstractSoundInstance;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/**
 * Selects the listener's recording before Minecraft loads the sound and its subtitle.
 */
@Mixin(AbstractSoundInstance.class)
abstract class HamsterVoiceMixin implements HamsterMixer.Voice {
    @Shadow @Final @Mutable protected Identifier id;
    @Unique private boolean ahp$hamster;

    @Override
    public boolean ahp$prepare() {
        if (ahp$hamster || !HamsterAudio.owns(id) || this instanceof HamsterMixer.Preview) return true;
        Identifier selected = HamsterMixer.resolve(id);
        if (selected == null) return false;
        id = selected;
        ahp$hamster = true;
        return true;
    }

    @Override
    public boolean ahp$isHamster() {
        return ahp$hamster;
    }
}
