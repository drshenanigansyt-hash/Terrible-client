package com.terribleclient.client;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import org.joml.Quaternionf;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.fabricmc.loader.api.FabricLoader;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.entity.TrialSpawnerBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import com.terribleclient.TerribleClient;

/**
 * Spawner Detector: finds mob spawners (normal and trial) in already-loaded
 * chunks and draws boxes, tracers and labels (with the mob type when known).
 * Purely local rendering of block entities the client already received.
 */
public final class SpawnerEsp {
	private SpawnerEsp() {
	}

	public record Target(AABB box, String label) {
	}

	private static final int MAX_TARGETS = 512;
	private static final List<Target> targets = new ArrayList<>();
	private static int scanTick;
	private static Object lastLevel;

	// Public so the menu can bind rows directly without touching Settings.java.
	public static boolean enabled = false;
	public static boolean boxes = true;
	public static boolean tracers = true;
	public static boolean names = true;
	public static boolean throughWalls = true;
	public static double range = 64.0;
	public static int color = 0xFFA028;

	private static Path configFile() {
		return FabricLoader.getInstance().getConfigDir().resolve("terribleclient-spawner.properties");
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
			TerribleClient.LOGGER.warn("Could not load Spawner Detector settings", e);
			return;
		}
		enabled = parseBool(p, "spawner.enabled", enabled);
		boxes = parseBool(p, "spawner.boxes", boxes);
		tracers = parseBool(p, "spawner.tracers", tracers);
		names = parseBool(p, "spawner.names", names);
		throughWalls = parseBool(p, "spawner.throughWalls", throughWalls);
		range = sanitizeRange(parseDouble(p, "spawner.range", range), 64.0, 16.0, 128.0);
		color = parseInt(p, "spawner.color", color) & 0xFFFFFF;
	}

	public static void save() {
		Properties p = new Properties();
		p.setProperty("spawner.enabled", Boolean.toString(enabled));
		p.setProperty("spawner.boxes", Boolean.toString(boxes));
		p.setProperty("spawner.tracers", Boolean.toString(tracers));
		p.setProperty("spawner.names", Boolean.toString(names));
		p.setProperty("spawner.throughWalls", Boolean.toString(throughWalls));
		p.setProperty("spawner.range", Double.toString(range));
		p.setProperty("spawner.color", Integer.toString(color));
		try (OutputStream out = Files.newOutputStream(configFile())) {
			p.store(out, "TerribleClient Spawner Detector settings");
		} catch (IOException e) {
			TerribleClient.LOGGER.warn("Could not save Spawner Detector settings", e);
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
		if (scanTick++ % 10 != 0) {
			return;
		}
		targets.clear();
		double rangeSq = range * range;
		Vec3 feet = mc.player.position();
		int chunkR = (int) Math.ceil(range / 16.0);
		int pcx = mc.player.blockPosition().getX() >> 4;
		int pcz = mc.player.blockPosition().getZ() >> 4;
		for (int cx = pcx - chunkR; cx <= pcx + chunkR; cx++) {
			for (int cz = pcz - chunkR; cz <= pcz + chunkR; cz++) {
				if (!(mc.level.getChunk(cx, cz, ChunkStatus.FULL, false) instanceof LevelChunk chunk)) {
					continue;
				}
				for (BlockEntity be : chunk.getBlockEntities().values()) {
					String label;
					if (be instanceof SpawnerBlockEntity spawner) {
						label = spawnerLabel(mc, spawner);
					} else if (be instanceof TrialSpawnerBlockEntity) {
						label = "Trial Spawner";
					} else {
						continue;
					}
					BlockPos pos = be.getBlockPos();
					double dx = pos.getX() + 0.5 - feet.x;
					double dy = pos.getY() + 0.5 - feet.y;
					double dz = pos.getZ() + 0.5 - feet.z;
					double distSq = dx * dx + dy * dy + dz * dz;
					if (distSq <= rangeSq) {
						targets.add(new Target(new AABB(pos).inflate(0.08),
								label + " (" + (int) Math.round(Math.sqrt(distSq)) + "m)"));
						if (targets.size() >= MAX_TARGETS) {
							return;
						}
					}
				}
			}
		}
	}

	private static String spawnerLabel(Minecraft mc, SpawnerBlockEntity spawner) {
		try {
			Entity display = spawner.getSpawner().getOrCreateDisplayEntity(mc.level, spawner.getBlockPos());
			if (display != null) {
				String mob = display.getName().getString();
				if (!mob.isEmpty()) {
					return mob + " Spawner";
				}
			}
		} catch (Throwable ignored) {
			// fall back to the generic label if the spawn data can't be read
		}
		return "Spawner";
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
				drawBox(buf, pose, box, r, g, b, 255, 2.5f);
			}
			if (tracers) {
				double cx = (box.minX + box.maxX) / 2.0;
				double cy = (box.minY + box.maxY) / 2.0;
				double cz = (box.minZ + box.maxZ) / 2.0;
				line(buf, pose, from.x, from.y, from.z, cx, cy, cz, r, g, b, 100, 1.25f);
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
			drawBillboardText(mc, pose, source, target.label(), cx, box.maxY + 0.3, cz);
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
