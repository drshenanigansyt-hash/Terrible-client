package com.terribleclient.client;

import java.util.ArrayList;
import java.util.List;

import org.joml.Quaternionf;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Item ESP: highlights dropped items in already-loaded chunks with boxes,
 * tracers and name tags (item name, stack count, distance). Purely local
 * rendering of entities the client already has; sends no packets.
 */
public final class ItemEsp {
	private ItemEsp() {
	}

	private record Target(AABB box, String label) {
	}

	private static final int MAX_TARGETS = 256;
	private static final List<Target> targets = new ArrayList<>();
	private static int scanTick;
	private static Object lastLevel;

	public static void tick(Minecraft mc) {
		if (!Settings.itemEsp) {
			if (!targets.isEmpty()) {
				targets.clear();
			}
			scanTick = 0;
			lastLevel = null;
			return;
		}
		if (mc.level == null || mc.player == null) {
			return;
		}
		if (mc.level != lastLevel) {
			lastLevel = mc.level;
			targets.clear();
			scanTick = 0;
		}
		if (scanTick++ % 2 != 0) {
			return;
		}
		targets.clear();
		double rangeSq = Settings.itemRange * Settings.itemRange;
		Vec3 center = mc.player.position();
		for (Entity entity : mc.level.entitiesForRendering()) {
			if (!(entity instanceof ItemEntity item) || !item.isAlive()) {
				continue;
			}
			Vec3 p = item.position();
			double dx = p.x - center.x;
			double dy = p.y - center.y;
			double dz = p.z - center.z;
			double distSq = dx * dx + dy * dy + dz * dz;
			if (distSq > rangeSq) {
				continue;
			}
			ItemStack stack = item.getItem();
			if (stack.isEmpty()) {
				continue;
			}
			String name = stack.getHoverName().getString();
			if (stack.getCount() > 1) {
				name = name + " x" + stack.getCount();
			}
			name = name + " (" + (int) Math.sqrt(distSq) + "m)";
			targets.add(new Target(item.getBoundingBox().inflate(0.06), name));
			if (targets.size() >= MAX_TARGETS) {
				break;
			}
		}
	}

	public static void renderLines(VertexConsumer buf, PoseStack pose) {
		if (targets.isEmpty()) {
			return;
		}
		int r = (Settings.itemColor >> 16) & 0xFF;
		int g = (Settings.itemColor >> 8) & 0xFF;
		int b = Settings.itemColor & 0xFF;
		Vec3 from = TerribleClientClient.tracerStart();
		for (Target target : targets) {
			AABB box = target.box();
			if (Settings.itemBox) {
				drawBox(buf, pose, box, r, g, b, 255, 2.0f);
			}
			if (Settings.itemTracers) {
				double cx = (box.minX + box.maxX) / 2.0;
				double cy = (box.minY + box.maxY) / 2.0;
				double cz = (box.minZ + box.maxZ) / 2.0;
				line(buf, pose, from.x, from.y, from.z, cx, cy, cz, r, g, b, 90, 1.0f);
			}
		}
	}

	public static void renderLabels(Minecraft mc, PoseStack pose, MultiBufferSource source) {
		for (Target target : targets) {
			AABB box = target.box();
			double cx = (box.minX + box.maxX) / 2.0;
			double cz = (box.minZ + box.maxZ) / 2.0;
			drawBillboardText(mc, pose, source, target.label(), cx, box.maxY + 0.2, cz);
		}
	}

	private static void drawBillboardText(Minecraft mc, PoseStack pose, MultiBufferSource source,
										  String text, double x, double y, double z) {
		pose.pushPose();
		pose.translate(x, y, z);
		pose.mulPose(mc.gameRenderer.getMainCamera().rotation().conjugate(new Quaternionf()));
		pose.last().pose().scale(-0.035f, -0.035f, 0.035f);
		mc.font.drawInBatch(text, -mc.font.width(text) / 2f, 0, -1, true,
				pose.last().pose(), source, Font.DisplayMode.SEE_THROUGH, 0xB0000000, 15728880);
		pose.popPose();
	}

	private static void line(VertexConsumer buf, PoseStack pose,
							 double x1, double y1, double z1,
							 double x2, double y2, double z2,
							 int r, int g, int b, int a, float width) {
		// The 1.21.11 lines shader requires Normal (segment direction) and LineWidth per vertex
		double dx = x2 - x1, dy = y2 - y1, dz = z2 - z1;
		double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
		float nx = len > 0 ? (float) (dx / len) : 0f;
		float ny = len > 0 ? (float) (dy / len) : 1f;
		float nz = len > 0 ? (float) (dz / len) : 0f;
		buf.addVertex(pose.last(), (float) x1, (float) y1, (float) z1)
				.setColor(r, g, b, a)
				.setNormal(pose.last(), nx, ny, nz)
				.setLineWidth(width);
		buf.addVertex(pose.last(), (float) x2, (float) y2, (float) z2)
				.setColor(r, g, b, a)
				.setNormal(pose.last(), -nx, -ny, -nz)
				.setLineWidth(width);
	}

	private static void drawBox(VertexConsumer buf, PoseStack pose, AABB box, int r, int g, int b, int a, float width) {
		double x0 = box.minX, x1 = box.maxX;
		double y0 = box.minY, y1 = box.maxY;
		double z0 = box.minZ, z1 = box.maxZ;
		// Bottom rectangle
		line(buf, pose, x0, y0, z0, x1, y0, z0, r, g, b, a, width);
		line(buf, pose, x1, y0, z0, x1, y0, z1, r, g, b, a, width);
		line(buf, pose, x1, y0, z1, x0, y0, z1, r, g, b, a, width);
		line(buf, pose, x0, y0, z1, x0, y0, z0, r, g, b, a, width);
		// Top rectangle
		line(buf, pose, x0, y1, z0, x1, y1, z0, r, g, b, a, width);
		line(buf, pose, x1, y1, z0, x1, y1, z1, r, g, b, a, width);
		line(buf, pose, x1, y1, z1, x0, y1, z1, r, g, b, a, width);
		line(buf, pose, x0, y1, z1, x0, y1, z0, r, g, b, a, width);
		// Vertical corners
		line(buf, pose, x0, y0, z0, x0, y1, z0, r, g, b, a, width);
		line(buf, pose, x1, y0, z0, x1, y1, z0, r, g, b, a, width);
		line(buf, pose, x1, y0, z1, x1, y1, z1, r, g, b, a, width);
		line(buf, pose, x0, y0, z1, x0, y1, z1, r, g, b, a, width);
	}
}
