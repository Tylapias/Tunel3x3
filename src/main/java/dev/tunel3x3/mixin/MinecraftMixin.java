package dev.tunel3x3.mixin;

import dev.tunel3x3.Tunel3x3Client;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public class MinecraftMixin {
    // Enquanto o mod está cavando, impede o jogo de cancelar a quebra
    // (o vanilla cancela a quebra a cada tick se você não segura o clique).
    @Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
    private void tunel3x3$pausarAtaqueVanilla(boolean leftClick, CallbackInfo ci) {
        if (Tunel3x3Client.estaMinerando()) {
            ci.cancel();
        }
    }
}
