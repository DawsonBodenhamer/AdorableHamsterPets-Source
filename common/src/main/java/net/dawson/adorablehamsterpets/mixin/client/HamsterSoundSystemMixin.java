package net.dawson.adorablehamsterpets.mixin.client;

import net.dawson.adorablehamsterpets.client.sound.HamsterMixer;
import net.minecraft.client.sound.SoundInstance;
import net.minecraft.client.sound.SoundSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Applies hamster volume after Minecraft calculates the audible range and channel volume.
 */
@Mixin(SoundSystem.class)
abstract class HamsterSoundSystemMixin {
    @Inject(method = "play(Lnet/minecraft/client/sound/SoundInstance;)V", at = @At("HEAD"), cancellable = true)
    private void ahp$selectVariant(SoundInstance sound, CallbackInfo ci) {
        if (sound instanceof HamsterMixer.Voice voice && !voice.ahp$prepare()) ci.cancel();
    }

    // Third float holds channel gain after raw volume and attenuation distance on 1.20.1
    @ModifyVariable(method = "play(Lnet/minecraft/client/sound/SoundInstance;)V", at = @At("STORE"), ordinal = 2)
    private float ahp$initialVolume(float volume, SoundInstance sound) {
        return HamsterMixer.scale(sound, volume);
    }

    @Inject(method = "getAdjustedVolume(Lnet/minecraft/client/sound/SoundInstance;)F", at = @At("RETURN"), cancellable = true)
    private void ahp$updatedVolume(SoundInstance sound, CallbackInfoReturnable<Float> cir) {
        float normal = cir.getReturnValueF();
        float adjusted = HamsterMixer.scale(sound, normal);
        if (adjusted != normal) cir.setReturnValue(adjusted);
    }

    @Inject(method = "reloadSounds", at = @At("HEAD"))
    private void ahp$reload(CallbackInfo ci) {
        HamsterMixer.invalidate();
    }
}
