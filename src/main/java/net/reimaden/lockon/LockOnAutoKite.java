package net.reimaden.lockon;

import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.AttackRange;
import net.minecraft.world.phys.Vec2;

/**
 * Passive kiting controller for mob farming on simple terrain.
 *
 * <p>Runs entirely client-side by overriding the local player's keyboard input (the vanilla
 * movement packet path still applies). It never chases far targets: it waits for mobs to come
 * into the lock-on range, keeps the target at the edge of melee attack reach, retreats when
 * too close, strafes inside the dead zone and hops when blocked. When the target dies or is
 * lost the next nearest target is picked automatically (reused from LockOnHandler).</p>
 */
public final class LockOnAutoKite {
    // 目标身位 = 有效近战攻击距离 - 安全余量（应对延迟与服务端位置不同步）
    private static final double SAFETY_MARGIN = 0.5;
    // 容差带：误差小于该值时不前后移动，只在带内横向绕动
    private static final double DEAD_ZONE = 0.25;
    // 自动换更近目标时的滞回距离，避免两个距离相近的目标来回切换
    private static final double TARGET_SWITCH_HYSTERESIS = 1.0;
    private static final int TARGET_SWITCH_INTERVAL = 10; // ticks
    private static final int ACQUIRE_INTERVAL = 5;        // ticks, 无目标时等待重锁

    private static boolean enabled;
    private static Input syntheticInput;
    private static Vec2 syntheticMove = Vec2.ZERO;
    private static int strafeDirection = 1; // 1 = right, -1 = left
    private static int ticks;

    private LockOnAutoKite() {
    }

    public static boolean isEnabled() {
        return enabled;
    }

    public static void setEnabled(boolean value) {
        enabled = value;
        if (!value) {
            syntheticInput = null;
            syntheticMove = Vec2.ZERO;
            strafeDirection = 1;
        }
    }

    public static Input getSyntheticInput() {
        return syntheticInput;
    }

    public static Vec2 getSyntheticMove() {
        return syntheticMove;
    }

    public static void tick(Minecraft client) {
        syntheticInput = null;
        syntheticMove = Vec2.ZERO;
        if (!enabled) return;

        Player player = client.player;
        if (player == null || client.level == null || player.isPassenger()) return;
        // 打开背包/聊天/菜单时暂停自动输入，避免在 GUI 里被强制走动
        if (client.gui.screen() != null) return;

        ticks++;

        if (!LockOnHandler.isLockedOn() || LockOnHandler.getTargeted() == null) {
            if (ticks % ACQUIRE_INTERVAL == 0) {
                LockOnHandler.attemptAutoLock(player);
            }
            return;
        }

        Entity target = LockOnHandler.getTargeted();
        if (target == null || !target.isAlive()) return;

        if (ticks % TARGET_SWITCH_INTERVAL == 0) {
            LockOnHandler.considerAutoSwitch(player, TARGET_SWITCH_HYSTERESIS);
            target = LockOnHandler.getTargeted();
            if (target == null) return;
        }

        double reach = effectiveMeleeReach(player);
        double desired = Math.max(0.25, reach - SAFETY_MARGIN);
        double distance = Math.sqrt(target.getBoundingBox().distanceToSqr(player.getEyePosition()));

        boolean forward = false;
        boolean backward = false;
        boolean left = false;
        boolean right = false;
        boolean jump = false;

        if (distance < desired - DEAD_ZONE) {
            // 离太近：后退拉开距离
            backward = true;
            if (player.horizontalCollision && player.onGround()) {
                jump = true;
            }
        } else if (distance <= desired + DEAD_ZONE) {
            // 距离带内：横向环绕保持身位；被挡就跳一下并反向绕
            if (strafeDirection > 0) {
                right = true;
            } else {
                left = true;
            }
            if (player.horizontalCollision && player.onGround()) {
                jump = true;
                strafeDirection = -strafeDirection;
            }
        }
        // else: 距离偏远——被动等待怪物靠近，不主动追怪

        float x = (left ? 1.0F : 0.0F) - (right ? 1.0F : 0.0F);
        float y = (forward ? 1.0F : 0.0F) - (backward ? 1.0F : 0.0F);
        Vec2 move = new Vec2(x, y);
        if (move.lengthSquared() > 0.0F) {
            move = move.normalized();
        }

        syntheticInput = new Input(forward, backward, left, right, jump, false, false);
        syntheticMove = move;
    }

    /**
     * 26.3 近战攻击距离：优先主手物品的 ATTACK_RANGE 组件，没有则用实体交互距离属性的默认值。
     * effectiveMaxRange 会按创造/生存模式与属性计算有效上限。
     */
    private static double effectiveMeleeReach(Player player) {
        ItemStack stack = player.getMainHandItem();
        AttackRange range = stack.get(DataComponents.ATTACK_RANGE);
        if (range == null) {
            range = AttackRange.defaultFor(player);
        }
        return range.effectiveMaxRange(player);
    }
}
