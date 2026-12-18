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
import net.minecraft.world.phys.AABB;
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

    /* Reused every frame: the renderer is only called from the render thread. */
    private final Matrix4f[] groups = new Matrix4f[9];
    private final Matrix4f[] spare = {new Matrix4f(), new Matrix4f(), new Matrix4f(), new Matrix4f(), new Matrix4f()};
    private final Vector3f[] corners = new Vector3f[8];
    private final Vector3f edgeA = new Vector3f();
    private final Vector3f edgeB = new Vector3f();
    private final Vector3f normal = new Vector3f();
    private final Vector3f vertexPos = new Vector3f();

    public SlotRenderer(BlockEntityRendererProvider.Context context) {
        for (int i = 0; i < corners.length; i++) corners[i] = new Vector3f();
    }

    /* The machine is about 1 block wide and 1.6 tall (the lever sticks out a little): the box covers 2 blocks of height and half a block around, so it is not culled at the edge of the screen. */
    @Override
    public AABB getRenderBoundingBox(SlotMachineBlockEntity machine) {
        return new AABB(machine.getBlockPos()).inflate(0.5D, 0.0D, 0.5D).expandTowards(0.0D, 1.0D, 0.0D);
    }

    @Override
    public int getViewDistance() {
        return 48;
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

        java.util.Arrays.fill(groups, null);
        for (int i = 0; i < 3; i++) {
            float p = clamp((progress - i * 0.07F) / 0.86F);
            float eased = 1.0F - (1.0F - p) * (1.0F - p) * (1.0F - p);
            float angle = spinning ? eased * 360.0F * (7 + i * 2) : 0.0F;
            groups[GROUP_REEL0 + i] = rotateAround(spare[i], SlotGeometry.REEL_PIVOTS[i], Axis.XP, angle);
        }

        float leverAngle = spinning ? -30.0F * (float) Math.sin(Math.PI * clamp(progress / 0.6F)) : 0.0F;
        groups[GROUP_LEVER] = rotateAround(spare[3], SlotGeometry.LEVER_PIVOT, Axis.ZP, leverAngle);

        float pulse = 1.0F + (spinning
                ? 0.10F * (float) Math.sin(time * 0.9F)
                : 0.015F * (float) Math.sin(time * 0.12F));
        Matrix4f bulbs = scaleAround(spare[4], SlotGeometry.BULBS_PIVOT, pulse);
        groups[GROUP_BULBS_A] = bulbs;
        groups[GROUP_BULBS_B] = bulbs;

        pose.pushPose();
        pose.translate(0.5D, 0.0D, 0.5D);
        pose.mulPose(Axis.YP.rotationDegrees(180.0F - facing.toYRot()));
        pose.scale(0.5F, 0.5F, 0.5F);
        /* The body of the model sits 3.4 units towards the front of its own origin: this puts its depth in the middle of the block, like the collision box. */
        pose.translate(0.0F, 0.0F, 3.4F / 16.0F);

        VertexConsumer consumer = buffers.getBuffer(RENDER_TYPE);
        PoseStack.Pose last = pose.last();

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

    private static Matrix4f rotateAround(Matrix4f matrix, float[] pivot, Axis axis, float degrees) {
        matrix.identity();
        matrix.translate(pivot[0], pivot[1], pivot[2]);
        matrix.rotate(axis.rotationDegrees(degrees));
        matrix.translate(-pivot[0], -pivot[1], -pivot[2]);
        return matrix;
    }

    private static Matrix4f scaleAround(Matrix4f matrix, float[] pivot, float scale) {
        matrix.identity();
        matrix.translate(pivot[0], pivot[1], pivot[2]);
        matrix.scale(scale, scale, scale);
        matrix.translate(-pivot[0], -pivot[1], -pivot[2]);
        return matrix;
    }
}
