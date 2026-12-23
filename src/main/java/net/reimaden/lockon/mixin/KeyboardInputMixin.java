package net.reimaden.lockon.mixin;

import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.world.entity.player.Input;
import net.reimaden.lockon.LockOnAutoKite;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 26.3 中 LocalPlayer 每 tick 调用 ClientInput.tick()（实际为 KeyboardInput.tick）采样键盘。
 * 在采样末尾覆盖为自动走位生成的输入（keyPresses + moveVector），走原版物理与移动包。
 */
@Mixin(KeyboardInput.class)
public class KeyboardInputMixin {

    @Inject(method = "tick", at = @At("TAIL"))
    private void lockon$applyAutoKiteInput(CallbackInfo ci) {
        Input synthetic = LockOnAutoKite.getSyntheticInput();
        if (synthetic == null) return;
        ((ClientInput) (Object) this).keyPresses = synthetic;
        ((ClientInputAccessor) (Object) this).lockon$setMoveVector(LockOnAutoKite.getSyntheticMove());
    }
}
