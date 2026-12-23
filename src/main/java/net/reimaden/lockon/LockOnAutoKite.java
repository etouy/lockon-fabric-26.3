package net.reimaden.lockon;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.AttackRange;
import net.minecraft.world.phys.Vec2;

/**
 * Auto-fight controller for mob farming on simple terrain (client-side).
 *
 * <p>While enabled it locks the nearest valid mob in the existing Lock On search range,
 * walks toward it, attacks with the main-hand melee weapon when the attack is charged and
 * the target is in reach, keeps the distance at the edge of melee reach, retreats when too
 * close, and strafes inside the tolerance band. One-block steps are handled by jumping when
 * horizontal collision is detected while moving. When the target dies the next nearest
 * target is locked automatically. Movement is injected as synthetic keyboard input through
 * {@code KeyboardInputMixin}; attack uses the ordinary multi-player attack path.</p>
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
    private static final int STUCK_TICKS_BEFORE_SLIDE = 5;

    private static boolean enabled;
    private static Input syntheticInput;
    private static Vec2 syntheticMove = Vec2.ZERO;
    private static int strafeDirection = 1; // 1 = right, -1 = left
    private static int ticks;
    private static int stuckTicks;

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
            stuckTicks = 0;
        }
    }

    public static void notifyToggle(Player player, boolean on) {
        if (player == null) return;
        player.sendOverlayMessage(Component.translatable(on
                ? "message.lockon.auto_kite.enabled"
                : "message.lockon.auto_kite.disabled"));
    }

    public static Input getSyntheticInput() {
        return syntheticInput;
    }

    public static Vec2 getSyntheticMove() {
        return syntheticMove;
    }

    public static void registerHud() {
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(LockOn.MOD_ID, "auto_kite"),
                (extractor, deltaTracker) -> {
                    Minecraft client = Minecraft.getInstance();
                    if (client.player == null || !enabled) return;
                    Component label = Component.translatable("hud.lockon.auto_kite");
                    extractor.fill(2, 2, 156, 16, 0x80000000);
                    extractor.text(client.font, label, 6, 6, 0xFFFFFF00);
                });
    }

    public static void tick(Minecraft client) {
        syntheticInput = null;
        syntheticMove = Vec2.ZERO;
        if (!enabled) return;

        LocalPlayer player = client.player;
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

        AttackRange attackRange = getAttackRange(player);
        double reach = attackRange.effectiveMaxRange(player);
        double desired = Math.max(0.25, reach - SAFETY_MARGIN);
        double distance = Math.sqrt(target.getBoundingBox().distanceToSqr(player.getEyePosition()));

        boolean forward = false;
        boolean backward = false;
        boolean left = false;
        boolean right = false;

        if (distance > desired + DEAD_ZONE) {
            // 目标在攻击距离之外：朝目标走过去（简化寻怪，直线接近）
            forward = true;
        } else if (distance < desired - DEAD_ZONE) {
            // 离太近：后退拉开距离
            backward = true;
        } else {
            // 距离带内：横向环绕保持身位
            if (strafeDirection > 0) {
                right = true;
            } else {
                left = true;
            }
        }

        // 1 格台阶/栅栏类障碍：移动中发生水平碰撞且在地面时跳一下；
        // 持续被挡时侧移绕行并每隔一段时间换方向。
        boolean jump = false;
        boolean moving = forward || backward || left || right;
        if (moving && player.horizontalCollision) {
            if (player.onGround()) {
                jump = true;
            }
            stuckTicks++;
            if (stuckTicks > STUCK_TICKS_BEFORE_SLIDE) {
                if (strafeDirection > 0) {
                    right = true;
                } else {
                    left = true;
                }
            }
            if (stuckTicks % 20 == 0) {
                strafeDirection = -strafeDirection;
            }
        } else if (!player.horizontalCollision) {
            stuckTicks = 0;
        }

        boolean sprint = forward && distance > desired + 1.5 && !player.isUsingItem();

        float x = (left ? 1.0F : 0.0F) - (right ? 1.0F : 0.0F);
        float y = (forward ? 1.0F : 0.0F) - (backward ? 1.0F : 0.0F);
        Vec2 move = new Vec2(x, y);
        if (move.lengthSquared() > 0.0F) {
            move = move.normalized();
        }

        syntheticInput = new Input(forward, backward, left, right, jump, false, sprint);
        syntheticMove = move;

        // 自动攻击：只对当前锁定的近战目标出手
        tryAttack(client, player, target, attackRange);
    }

    private static AttackRange getAttackRange(Player player) {
        ItemStack stack = player.getMainHandItem();
        AttackRange range = stack.get(DataComponents.ATTACK_RANGE);
        if (range == null) {
            range = AttackRange.defaultFor(player);
        }
        return range;
    }

    /**
     * 复现 26.3 原版近战攻击流程（满蓄力 + 距离/视线/使用物品检查），
     * 然后调用客户端攻击预测并发送挥手包。
     */
    private static void tryAttack(Minecraft client, LocalPlayer player, Entity target, AttackRange attackRange) {
        if (!target.isAlive() || !target.isAttackable() || target.is(player)) return;
        if (client.level == null || client.gameMode == null || player.connection == null) return;
        if (player.isSpectator() || player.isUsingItem() || player.isHandsBusy()) return;

        ItemStack stack = player.getMainHandItem();
        if (!stack.isItemEnabled(client.level.enabledFeatures())) return;
        if (player.cannotAttackWithItem(stack, 0)) return;
        // 等蓄力条满（与 AutoAttack 模组一致的满蓄力攻击节奏）
        if (player.getAttackStrengthScale(0.0F) < 1.0F) return;
        if (!player.hasLineOfSight(target)) return;
        if (!attackRange.isInRange(player, target.getBoundingBox(), 0.0)) return;

        client.gameMode.attack(player, target);
        player.swing(InteractionHand.MAIN_HAND, stack.getAttackAnimation(), false);
        player.connection.send(ServerboundPunchPacket.INSTANCE);
    }
}
