package com.terribleclient.client;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.fabricmc.loader.api.FabricLoader;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import com.terribleclient.TerribleClient;

/**
 * Entity ESP: highlights non-player living entities (mobs, animals, armor
 * stands, etc.) in already-loaded chunks with boxes, crosshair tracers and
 * name tags (name, distance, health). Purely local rendering of entities the
 * client already has; sends no packets. Own config file so it stays
 * self-contained.
 */
public final class EntityEsp {
	private EntityEsp() {
	}

	private record Target(AABB box, String label) {
	}

	private static final int MAX_TARGETS = 512;
	private static final List<Target> targets = new ArrayList<>();
	private static int scanTick;
	private static Object lastLevel;

	// Public so the menu can bind rows directly.
	public static boolean enabled = false;
	public static boolean boxes = true;
	public static boolean tracers = true;
	public static boolean names = true;
	public static boolean throughWalls = true;
	public static double range = 128.0;
	public static int color = 0x46E646;

	private static Path configFile() {
		return FabricLoader.getInstance().getConfigDir().resolve("terribleclient-entity.properties");
	}

	public static void load() {
		Path f = configFile();
		if (!Files.exists(f)) {
			return;
		}
		Properties p = new Properties();
		try (InputStream in = Files.newInputStream(f)) {
			p.load(in);
		} catch (IOException e) {
			TerribleClient.LOGGER.warn("Could not load Entity ESP settings", e);
			return;
		}
		enabled = parseBool(p, "entity.enabled", enabled);
		boxes = parseBool(p, "entity.boxes", boxes);
		tracers = parseBool(p, "entity.tracers", tracers);
		names = parseBool(p, "entity.names", names);
		throughWalls = parseBool(p, "entity.throughWalls", throughWalls);
		int version = parseInt(p, "entity.version", 1);
		range = sanitizeRange(parseDouble(p, "entity.range", range), 128.0, 16.0, 256.0);
		if (version < 2) {
			range = Math.max(range, 128.0);
		}
		color = parseInt(p, "entity.color", color) & 0xFFFFFF;
	}

	public static void save() {
		Properties p = new Properties();
		p.setProperty("entity.enabled", Boolean.toString(enabled));
		p.setProperty("entity.boxes", Boolean.toString(boxes));
		p.setProperty("entity.tracers", Boolean.toString(tracers));
		p.setProperty("entity.names", Boolean.toString(names));
		p.setProperty("entity.throughWalls", Boolean.toString(throughWalls));
		p.setProperty("entity.range", Double.toString(range));
		p.setProperty("entity.version", "2");
		p.setProperty("entity.color", Integer.toString(color));
		try (OutputStream out = Files.newOutputStream(configFile())) {
			p.store(out, "TerribleClient Entity ESP settings");
		} catch (IOException e) {
			TerribleClient.LOGGER.warn("Could not save Entity ESP settings", e);
		}
	}

	private static boolean parseBool(Properties p, String key, boolean fallback) {
		String v = p.getProperty(key);
		return v == null ? fallback : Boolean.parseBoolean(v.trim());
	}

	private static double parseDouble(Properties p, String key, double fallback) {
		try {
			return Double.parseDouble(p.getProperty(key, "").trim());
		} catch (Exception e) {
			return fallback;
		}
	}

	private static int parseInt(Properties p, String key, int fallback) {
		try {
			return Integer.parseInt(p.getProperty(key, "").trim());
		} catch (Exception e) {
			return fallback;
		}
	}

	private static double sanitizeRange(double v, double fallback, double lo, double hi) {
		if (Double.isNaN(v) || Double.isInfinite(v)) {
			return fallback;
		}
		return Math.max(lo, Math.min(hi, v));
	}

	public static void setEnabled(boolean value) {
		enabled = value;
		if (!value) {
			targets.clear();
			scanTick = 0;
		}
	}

	public static void disableForSession() {
		enabled = false;
		targets.clear();
	}

	public static void tick(Minecraft mc) {
		if (!enabled) {
			if (!targets.isEmpty()) {
				targets.clear();
			}
			scanTick = 0;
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
		double rangeSq = range * range;
		Vec3 center = mc.player.position();
		for (Entity entity : mc.level.entitiesForRendering()) {
			if (!(entity instanceof LivingEntity living) || entity instanceof Player || !living.isAlive()) {
				continue;
			}
			Vec3 p = entity.position();
			double dx = p.x - center.x;
			double dy = p.y - center.y;
			double dz = p.z - center.z;
			double horizontalSq = dx * dx + dz * dz;
			if (horizontalSq > rangeSq) {
				continue; // horizontal range: surface sees mobs down to bedrock
			}
			double distSq = horizontalSq + dy * dy;
			String label = living.getName().getString()
					+ " (" + (int) Math.round(Math.sqrt(distSq)) + "m) "
					+ Math.round(living.getHealth()) + "hp";
			targets.add(new Target(entity.getBoundingBox().inflate(0.05), label));
			if (targets.size() >= MAX_TARGETS) {
				break;
			}
		}
	}

	public static void renderLines(VertexConsumer buf, PoseStack pose) {
		if (targets.isEmpty()) {
			return;
		}
		int r = (color >> 16) & 0xFF;
		int g = (color >> 8) & 0xFF;
		int b = color & 0xFF;
		Vec3 from = TerribleClientClient.tracerStart();
		for (Target target : targets) {
			AABB box = target.box();
			if (boxes) {
				TerribleClientClient.drawBox(buf, pose, box, r, g, b, 255, 2.5f);
			}
			if (tracers) {
				double cx = (box.minX + box.maxX) / 2.0;
				double cz = (box.minZ + box.maxZ) / 2.0;
				line(buf, pose, from.x, from.y, from.z, cx, box.minY, cz, r, g, b, 100, 1.25f);
			}
		}
	}

	public static void renderLabels(Minecraft mc, PoseStack pose, MultiBufferSource source) {
		if (!names) {
			return;
		}
		for (Target target : targets) {
			AABB box = target.box();
			double cx = (box.minX + box.maxX) / 2.0;
			double cz = (box.minZ + box.maxZ) / 2.0;
			TerribleClientClient.drawLabel(mc, pose, source, List.of(target.label()),
					cx, box.maxY + 0.3, cz);
		}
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
}
