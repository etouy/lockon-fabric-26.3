package net.reimaden.lockon.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.reimaden.lockon.LockOnHandler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public class MouseHandlerMixin {

    @Shadow @Final private Minecraft minecraft;

    // 26.3: turnPlayer() 改为 turnPlayer(double)，无需再捕获旧版局部变量
    @Inject(method = "turnPlayer", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;turn(DD)V"), cancellable = true)
    private void lockon$onTurn(double deltaTime, CallbackInfo ci) {
        if (LockOnHandler.handleKeyPress(this.minecraft.player)) {
            ci.cancel();
        }
    }
}
