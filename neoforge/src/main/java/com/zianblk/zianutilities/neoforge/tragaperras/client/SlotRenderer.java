package com.zianblk.zianutilities.neoforge.tragaperras.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.zianblk.zianutilities.neoforge.ZianUtilitiesMod;
import com.zianblk.zianutilities.neoforge.pase.SlotPrizes;
import com.zianblk.zianutilities.neoforge.tragaperras.SlotMachineBlock;
import com.zianblk.zianutilities.neoforge.tragaperras.SlotMachineBlockEntity;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public class SlotRenderer implements BlockEntityRenderer<SlotMachineBlockEntity> {
    private static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(ZianUtilitiesMod.MOD_ID, "textures/block/slot_machine.png");
    private static final RenderType RENDER_TYPE = RenderType.entityCutoutNoCull(TEXTURE);

    private static final int GROUP_MAIN = SlotGeometry.GROUP_MAIN;
    private static final int GROUP_REEL0 = SlotGeometry.GROUP_REEL0;
    private static final int GROUP_LEVER = SlotGeometry.GROUP_LEVER;
    private static final int GROUP_BULBS_A = SlotGeometry.GROUP_BULBS_A;
    private static final int GROUP_BULBS_B = SlotGeometry.GROUP_BULBS_B;
    private static final int GROUP_COINS = SlotGeometry.GROUP_COINS;

    public SlotRenderer(BlockEntityRendererProvider.Context context) {}

    /* The model is about 1.6 blocks tall and wider than the block: it is drawn even when the block itself is off screen (1.21.1 has no per-entity render box to widen). */
    @Override
    public boolean shouldRenderOffScreen(SlotMachineBlockEntity machine) {
        return true;
    }

    @Override
    public int getViewDistance() {
        return 96;
    }

    @Override
    public void render(SlotMachineBlockEntity machine, float partialTick, PoseStack pose,
                       MultiBufferSource buffers, int packedLight, int packedOverlay) {
        Level level = machine.getLevel();
        if (level == null) {
            return;
        }

        Direction facing = machine.getBlockState().getValue(SlotMachineBlock.FACING);
        float time = level.getGameTime() + partialTick;
        float remaining = machine.spinUntil() - time;
        boolean spinning = remaining > 0.0F;
        float progress = spinning
                ? clamp(1.0F - remaining / SlotPrizes.ANIMATION_TICKS)
                : 1.0F;

        Matrix4f[] groups = new Matrix4f[9];
        for (int i = 0; i < 3; i++) {
            float p = clamp((progress - i * 0.07F) / 0.86F);
            float eased = 1.0F - (1.0F - p) * (1.0F - p) * (1.0F - p);
            float angle = spinning ? eased * 360.0F * (7 + i * 2) : 0.0F;
            groups[GROUP_REEL0 + i] = rotateAround(SlotGeometry.REEL_PIVOTS[i], Axis.XP, angle);
        }

        float leverAngle = spinning ? -30.0F * (float) Math.sin(Math.PI * clamp(progress / 0.6F)) : 0.0F;
        groups[GROUP_LEVER] = rotateAround(SlotGeometry.LEVER_PIVOT, Axis.ZP, leverAngle);

        float pulse = 1.0F + (spinning
                ? 0.10F * (float) Math.sin(time * 0.9F)
                : 0.015F * (float) Math.sin(time * 0.12F));
        Matrix4f bulbs = scaleAround(SlotGeometry.BULBS_PIVOT, pulse);
        groups[GROUP_BULBS_A] = bulbs;
        groups[GROUP_BULBS_B] = bulbs;
        groups[GROUP_MAIN] = null;
        groups[SlotGeometry.GROUP_BEACON] = null;
        groups[GROUP_COINS] = null;

        pose.pushPose();
        pose.translate(0.5D, 0.0D, 0.5D);
        pose.mulPose(Axis.YP.rotationDegrees(180.0F - facing.toYRot()));
        pose.scale(0.5F, 0.5F, 0.5F);
        /* The body of the model sits 3.4 units towards the front of its own origin: this puts its depth in the middle of the block, like the collision box. */
        pose.translate(0.0F, 0.0F, 3.4F / 16.0F);

        VertexConsumer consumer = buffers.getBuffer(RENDER_TYPE);
        PoseStack.Pose last = pose.last();

        Vector3f[] corners = new Vector3f[8];
        for (int i = 0; i < corners.length; i++) {
            corners[i] = new Vector3f();
        }
        Vector3f edgeA = new Vector3f();
        Vector3f edgeB = new Vector3f();
        Vector3f normal = new Vector3f();
        Vector3f vertexPos = new Vector3f();

        for (int cube = 0; cube < SlotGeometry.COUNT; cube++) {
            float[] cubeCorners = SlotGeometry.CORNERS[cube];
            float[] uvs = SlotGeometry.UVS[cube];
            Matrix4f transform = groups[SlotGeometry.GROUPS[cube]];
            boolean glow = SlotGeometry.GLOW[cube];
            int light = glow ? LightTexture.FULL_BRIGHT : packedLight;

            for (int corner = 0; corner < 8; corner++) {
                Vector3f position = corners[corner];
                position.set(cubeCorners[corner * 3], cubeCorners[corner * 3 + 1], cubeCorners[corner * 3 + 2]);
                if (transform != null) {
                    transform.transformPosition(position);
                }
                position.div(16.0F);
            }

            for (int face = 0; face < 6; face++) {
                int[] indices = SlotGeometry.FACE_CORNERS[face];
                float shade = glow ? 1.0F : SlotGeometry.FACE_SHADE[face];

                edgeA.set(corners[indices[1]]).sub(corners[indices[0]]);
                edgeB.set(corners[indices[2]]).sub(corners[indices[0]]);
                normal.set(edgeA).cross(edgeB).normalize();
                last.normal().transform(normal);
                normal.normalize();

                for (int vertex = 0; vertex < 4; vertex++) {
                    vertexPos.set(corners[indices[vertex]]);
                    last.pose().transformPosition(vertexPos);
                    float u = uvs[face * 8 + vertex * 2] / 256.0F;
                    float v = uvs[face * 8 + vertex * 2 + 1] / 256.0F;

                    consumer.addVertex(vertexPos.x, vertexPos.y, vertexPos.z)
                            .setColor(shade, shade, shade, 1.0F)
                            .setUv(u, v)
                            .setOverlay(packedOverlay)
                            .setLight(light)
                            .setNormal(normal.x, normal.y, normal.z);
                }
            }
        }

        pose.popPose();
    }

    private static float clamp(float value) {
        return Math.max(0.0F, Math.min(1.0F, value));
    }

    private static Matrix4f rotateAround(float[] pivot, Axis axis, float degrees) {
        Matrix4f matrix = new Matrix4f();
        matrix.translate(pivot[0], pivot[1], pivot[2]);
        matrix.rotate(axis.rotationDegrees(degrees));
        matrix.translate(-pivot[0], -pivot[1], -pivot[2]);
        return matrix;
    }

    private static Matrix4f scaleAround(float[] pivot, float scale) {
        Matrix4f matrix = new Matrix4f();
        matrix.translate(pivot[0], pivot[1], pivot[2]);
        matrix.scale(scale, scale, scale);
        matrix.translate(-pivot[0], -pivot[1], -pivot[2]);
        return matrix;
    }
}
