package net.reimaden.lockon.mixin;

import net.minecraft.client.player.ClientInput;
import net.minecraft.world.phys.Vec2;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ClientInput.class)
public interface ClientInputAccessor {

    @Accessor("moveVector")
    void lockon$setMoveVector(Vec2 value);

    @Accessor("moveVector")
    Vec2 lockon$getMoveVector();
}
