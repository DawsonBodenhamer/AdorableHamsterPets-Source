package net.dawson.adorablehamsterpets.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.dawson.adorablehamsterpets.client.sound.HamsterMixer;
import net.minecraft.client.sound.SoundInstance;
import net.minecraft.client.sound.SoundSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Applies hamster volume after Minecraft calculates the audible range and channel volume.
 */
@Mixin(SoundSystem.class)
abstract class HamsterSoundSystemMixin {
    @Inject(method = "play(Lnet/minecraft/client/sound/SoundInstance;)V", at = @At("HEAD"), cancellable = true)
    private void ahp$selectVariant(SoundInstance sound, CallbackInfo ci) {
        if (sound instanceof HamsterMixer.Voice voice && !voice.ahp$prepare()) ci.cancel();
    }

    @ModifyExpressionValue(method = "play(Lnet/minecraft/client/sound/SoundInstance;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/sound/SoundSystem;getAdjustedVolume(FLnet/minecraft/sound/SoundCategory;)F"))
    private float ahp$initialVolume(float volume, SoundInstance sound) {
        return HamsterMixer.scale(sound, volume);
    }

    @ModifyReturnValue(method = "getAdjustedVolume(Lnet/minecraft/client/sound/SoundInstance;)F", at = @At("RETURN"))
    private float ahp$updatedVolume(float volume, SoundInstance sound) {
        return HamsterMixer.scale(sound, volume);
    }

    @Inject(method = "reloadSounds", at = @At("HEAD"))
    private void ahp$reload(CallbackInfo ci) {
        HamsterMixer.invalidate();
    }
}
