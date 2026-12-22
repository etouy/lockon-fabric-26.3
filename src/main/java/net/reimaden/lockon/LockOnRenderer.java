package net.reimaden.lockon;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * Draws the yellow lock-on indicator above the targeted entity.
 *
 * <p>The Fabric port (Maxmani/lock-on 1.20.x) skipped the indicator rendering that the
 * original Forge/NeoForge LockOn (Tfarcenim/LockOn) has. This restores the default
 * look: a spinning yellow four-pointed star (#FFFFFF00) above the target while locked.</p>
 */
public final class LockOnRenderer {
    private static final int INDICATOR_COLOR = 0xFFFFFF00; // opaque yellow
    private static final float HORIZONTAL_RADIUS = 0.5F;
    private static final float VERTICAL_RADIUS = 0.35F;
    private static final float INNER_RADIUS = 0.08F;

    private static final float[][] STAR = {
            {0.0F, VERTICAL_RADIUS},
            {INNER_RADIUS, INNER_RADIUS},
            {HORIZONTAL_RADIUS, 0.0F},
            {INNER_RADIUS, -INNER_RADIUS},
            {0.0F, -VERTICAL_RADIUS},
            {-INNER_RADIUS, -INNER_RADIUS},
            {-HORIZONTAL_RADIUS, 0.0F},
            {-INNER_RADIUS, INNER_RADIUS}
    };

    private LockOnRenderer() {
    }

    public static void register() {
        LevelRenderEvents.COLLECT_SUBMITS.register(LockOnRenderer::collect);
    }

    private static void collect(LevelRenderContext context) {
        if (!LockOnHandler.isLockedOn()) {
            return;
        }

        Entity target = LockOnHandler.getTargeted();
        if (target == null || !target.isAlive()) {
            return;
        }

        CameraRenderState camera = context.levelState().cameraRenderState;
        if (camera == null || !camera.initialized) {
            return;
        }

        float partialTick = context.levelState().worldPartialTicks;
        Vec3 pos = target.getPosition(partialTick);

        // Camera-relative world position (same space used by vanilla entity submission).
        final double centerX = pos.x - camera.pos.x;
        final double centerY = pos.y + target.getBbHeight() - camera.pos.y;
        final double centerZ = pos.z - camera.pos.z;

        // Billboard basis: camera orientation maps local right/up to camera-relative world space.
        final Vector3f right = camera.orientation.transform(new Vector3f(1.0F, 0.0F, 0.0F));
        final Vector3f up = camera.orientation.transform(new Vector3f(0.0F, 1.0F, 0.0F));

        // Same spin speed as the original LockOn indicator.
        double angle = System.nanoTime() / -8_000_000.0;
        final float cos = (float) Math.cos(Math.toRadians(angle));
        final float sin = (float) Math.sin(Math.toRadians(angle));

        PoseStack poseStack = new PoseStack();
        context.submitNodeCollector().submitCustomGeometry(poseStack, RenderTypes.debugTriangleFan(), (pose, consumer) -> {
            vertex(consumer, pose, centerX, centerY, centerZ, right, up, 0.0F, 0.0F);
            for (float[] point : STAR) {
                vertex(consumer, pose, centerX, centerY, centerZ, right, up,
                        point[0] * cos - point[1] * sin,
                        point[0] * sin + point[1] * cos);
            }
            // Close the triangle fan.
            vertex(consumer, pose, centerX, centerY, centerZ, right, up,
                    STAR[0][0] * cos - STAR[0][1] * sin,
                    STAR[0][0] * sin + STAR[0][1] * cos);
        });
    }

    private static void vertex(VertexConsumer consumer, PoseStack.Pose pose,
                               double centerX, double centerY, double centerZ,
                               Vector3f right, Vector3f up, float x, float y) {
        consumer.addVertex(pose,
                        (float) (centerX + right.x * x + up.x * y),
                        (float) (centerY + right.y * x + up.y * y),
                        (float) (centerZ + right.z * x + up.z * y))
                .setColor(INDICATOR_COLOR);
    }
}
