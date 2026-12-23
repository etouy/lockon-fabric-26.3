package net.reimaden.lockon;

import com.mojang.blaze3d.platform.InputConstants;
import me.shedaniel.autoconfig.AutoConfig;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.reimaden.lockon.config.LockOnConfig;
import net.reimaden.lockon.mixin.InteractionInvoker;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

public class LockOnHandler {

    private static final Minecraft INSTANCE = Minecraft.getInstance();
    private static final List<Entity> entityList = new ArrayList<>();

    private static final String KEY_LOCK_ON = "key." + LockOn.MOD_ID + ".lock_on";
    private static final String KEY_SWITCH_TARGETS = "key." + LockOn.MOD_ID + ".switchTargets";
    private static final String KEY_AUTO_KITE = "key." + LockOn.MOD_ID + ".auto_kite";

    // 26.3: 按键分类改为 KeyMapping.Category(Identifier)
    private static final KeyMapping.Category CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath(LockOn.MOD_ID, "main"));

    private static KeyMapping lockOn;
    private static KeyMapping switchTargets;
    private static KeyMapping autoKite;

    private static void tickLocking() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (autoKite.consumeClick()) {
                boolean enable = !LockOnAutoKite.isEnabled();
                if (enable) {
                    LockOnAutoKite.setEnabled(true);
                    if (!lockedOn || targeted == null) {
                        attemptAutoLock(INSTANCE.player);
                    }
                } else {
                    LockOnAutoKite.setEnabled(false);
                    leaveLockOn();
                }
                LockOnAutoKite.notifyToggle(INSTANCE.player, enable);
            }

            while (lockOn.consumeClick()) {
                if (LockOnAutoKite.isEnabled()) {
                    // 手动解除锁定同时退出自动战斗
                    LockOnAutoKite.setEnabled(false);
                    leaveLockOn();
                    LockOnAutoKite.notifyToggle(INSTANCE.player, false);
                } else if (lockedOn) {
                    leaveLockOn();
                } else {
                    attemptEnterLockOn(INSTANCE.player);
                }
            }

            while (switchTargets.consumeClick()) {
                if (lockedOn) switchToNextTarget(INSTANCE.player);
            }

            // Disable lock-on if the targeted entity is too far away
            if (lockedOn) {
                LockOnConfig config = AutoConfig.getConfigHolder(LockOnConfig.class).getConfig();
                // Check the distance between the player and the targeted entity
                int maxDistance = config.range * 2;
                if (targeted != null && targeted.distanceTo(INSTANCE.player) > maxDistance) {
                    leaveLockOn();
                }
            }

            tickLockedOn();

            // 自动走位：保持距离、自动重锁、按需重新选最近目标
            LockOnAutoKite.tick(INSTANCE);
        });
    }

    private static void logOff() {
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            LockOnAutoKite.setEnabled(false);
            leaveLockOn();
        });
    }

    public static void registerKeys() {
        // 26.3: InputConstants.Type.KEYSYM 已移除，默认键值改用官方 SDL scancode（同原版默认键）
        lockOn = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                KEY_LOCK_ON,
                InputConstants.Type.KEYBOARD,
                InputConstants.getKey("key.keyboard.g").getValue(),
                CATEGORY
        ));
        switchTargets = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                KEY_SWITCH_TARGETS,
                InputConstants.Type.KEYBOARD,
                InputConstants.getKey("key.keyboard.v").getValue(),
                CATEGORY
        ));
        autoKite = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                KEY_AUTO_KITE,
                InputConstants.Type.KEYBOARD,
                InputConstants.getKey("key.keyboard.r").getValue(),
                CATEGORY
        ));

        tickLocking();
        logOff();
    }

    private static boolean lockedOn;
    private static Entity targeted;

    public static boolean isLockedOn() {
        return lockedOn;
    }

    public static Entity getTargeted() {
        return targeted;
    }

    public static boolean handleKeyPress(Player player) {
        if (player != null && !INSTANCE.isPaused()) {
            if (targeted != null) {
                Vec3 targetPos;
                if (targeted instanceof Interaction interaction) {
                    targetPos = interaction.position().add(0, ((InteractionInvoker) interaction).lockon$getHeight() - ((InteractionInvoker) interaction).lockon$getHeight() / 2, 0);
                } else {
                    targetPos = targeted.position().add(0, targeted.getBbHeight() - targeted.getBbHeight() / 2, 0);
                }
                Vec3 targetVec = targetPos.subtract(player.position().add(0, player.getEyeHeight(), 0)).normalize();
                double targetAngleX = Mth.wrapDegrees(Math.atan2(-targetVec.x, targetVec.z) * 180 / Math.PI);
                double targetAngleY = Math.atan2(targetVec.y, targetVec.horizontalDistance()) * 180 / Math.PI;
                double xRot = Mth.wrapDegrees(player.getXRot());
                double yRot = Mth.wrapDegrees(player.getYRot());
                double toTurnX = Mth.wrapDegrees(yRot - targetAngleX);
                double toTurnY = Mth.wrapDegrees(xRot + targetAngleY);

                player.turn(-toTurnX, -toTurnY);
                return true;
            }
        }

        return false;
    }

    private static void attemptEnterLockOn(Player player) {
        switchToNextTarget(player);
        if (targeted != null) {
            lockedOn = true;
        }
    }

    /**
     * 自动走位模式用：直接选搜索范围内最近的合法目标（不追远处目标，被动等怪靠近）。
     */
    public static void attemptAutoLock(Player player) {
        if (player == null) return;
        List<Entity> candidates = getTargetCandidates(player);
        if (candidates.isEmpty()) return;
        Entity nearest = candidates.get(0);
        targeted = nearest;
        lockedOn = true;
        entityList.clear();
        entityList.add(nearest);
        cycle = 0;
    }

    /**
     * 自动走位模式用：当前目标仍有效时，若出现明显更近的目标（带滞回）就切换过去。
     */
    public static void considerAutoSwitch(Player player, double hysteresis) {
        if (player == null || !lockedOn || targeted == null) return;
        List<Entity> candidates = getTargetCandidates(player);
        if (candidates.isEmpty()) return;
        Entity nearest = candidates.get(0);
        if (nearest == targeted) return;
        if (!candidates.contains(targeted) || nearest.distanceTo(player) + hysteresis < targeted.distanceTo(player)) {
            targeted = nearest;
            entityList.clear();
            entityList.add(nearest);
            cycle = 0;
        }
    }

    private static void tickLockedOn() {
        entityList.removeIf(livingEntity -> !livingEntity.isAlive());
        if (targeted != null && !targeted.isAlive()) {
            targeted = null;
            lockedOn = false;
        }
    }

    // MythicMobs compatibility
    private static final Predicate<Entity> ENTITY_PREDICATE = entity ->
            !entity.is(INSTANCE.player) && entity.isAlive() && !entity.isInvisible() && (entity instanceof Enemy || entity instanceof Interaction);

    private static int cycle = -1;

    private static List<Entity> getTargetCandidates(Player player) {
        LockOnConfig config = AutoConfig.getConfigHolder(LockOnConfig.class).getConfig();
        final Predicate<Entity> lineOfSight = player::hasLineOfSight;
        final Predicate<Entity> interactionsEnabled = entity -> config.enableForInteractionEntities || !(entity instanceof Interaction);

        return player.level()
                .getEntitiesOfClass(Entity.class, player.getBoundingBox().inflate(config.range)).stream()
                .filter(interactionsEnabled)
                .filter(ENTITY_PREDICATE)
                // 先做低成本筛选，只对真正的候选怪做视线射线检测
                .filter(lineOfSight)
                .sorted(Comparator.comparingDouble(entity -> entity.distanceToSqr(player)))
                .toList();
    }

    private static Entity findNearby(Player player) {
        List<Entity> entities = getTargetCandidates(player);

        if (lockedOn) {
            cycle++;
            for (Entity entity : entities) {
                if (!entityList.contains(entity)) {
                    entityList.add(entity);
                    return entity;
                }
            }

            // Cycle existing entity
            if (cycle >= entityList.size()) {
                cycle = 0;
            }
            return entityList.get(cycle);
        } else {
            if (!entities.isEmpty()) {
                Entity first = entities.get(0);
                entityList.add(first);
                return entities.get(0);
            } else {
                return null;
            }
        }
    }

    private static void switchToNextTarget(Player player) {
        targeted = findNearby(player);
    }

    private static void leaveLockOn() {
        targeted = null;
        lockedOn = false;
        entityList.clear();
    }
}
