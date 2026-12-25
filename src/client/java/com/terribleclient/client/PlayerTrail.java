package com.terribleclient.client;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.fabricmc.loader.api.FabricLoader;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import com.terribleclient.TerribleClient;

/**
 * Local player trails: records positions of players the client has already
 * received while they are within horizontal range, then draws fading breadcrumb
 * trails and last-seen markers/labels after they leave. Purely client-side
 * rendering of existing entity positions; sends no packets. Own config file.
 */
public final class PlayerTrail {
	private PlayerTrail() {
	}

	private record Point(Vec3 pos, long timeMs, boolean jump) {
	}

	public record Seen(UUID id, String name, Vec3 pos, long lastSeenMs, boolean visible) {
	}

	private static final class Trail {
		final UUID id;
		String name;
		boolean visible;
		boolean wasVisible;
		long lastSeenMs;
		Vec3 lastSample;
		final ArrayDeque<Point> points = new ArrayDeque<>();

		Trail(UUID id, String name, long now) {
			this.id = id;
			this.name = name;
			this.lastSeenMs = now;
		}
	}

	private static final int MAX_TRAILS = 64;
	private static final double SAMPLE_DIST_SQ = 0.75 * 0.75;
	private static final double JUMP_DIST_SQ = 24.0 * 24.0;

	// Public so the menu can bind rows directly later.
	public static boolean enabled = true;
	public static boolean throughWalls = true;
	public static boolean labels = true;
	public static boolean alerts = false;
	public static double range = 256.0; // horizontal recording radius
	public static double maxAgeSeconds = 90.0;
	public static int maxPoints = 160;
	public static int color = 0x3C78FF;

	private static final Map<UUID, Trail> trails = new LinkedHashMap<>();
	private static Object lastLevel;

	private static Path configFile() {
		return FabricLoader.getInstance().getConfigDir().resolve("terribleclient-trail.properties");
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
			TerribleClient.LOGGER.warn("Could not load Player Trail settings", e);
			return;
		}
		enabled = parseBool(p, "trail.enabled", enabled);
		throughWalls = parseBool(p, "trail.throughWalls", throughWalls);
		labels = parseBool(p, "trail.labels", labels);
		alerts = parseBool(p, "trail.alerts", alerts);
		int version = parseInt(p, "trail.version", 1);
		range = sanitizeRange(parseDouble(p, "trail.range", range), range, 32.0, 512.0);
		if (version < 2) {
			range = Math.max(range, 256.0); // v2: match the raised Player ESP range
		}
		maxAgeSeconds = sanitizeRange(parseDouble(p, "trail.maxAgeSeconds", maxAgeSeconds), maxAgeSeconds, 10.0, 300.0);
		maxPoints = (int) sanitizeRange(parseInt(p, "trail.maxPoints", maxPoints), maxPoints, 16, 400);
		color = parseInt(p, "trail.color", color) & 0xFFFFFF;
	}

	public static void save() {
		Properties p = new Properties();
		p.setProperty("trail.version", "2");
		p.setProperty("trail.enabled", Boolean.toString(enabled));
		p.setProperty("trail.throughWalls", Boolean.toString(throughWalls));
		p.setProperty("trail.labels", Boolean.toString(labels));
		p.setProperty("trail.alerts", Boolean.toString(alerts));
		p.setProperty("trail.range", Double.toString(range));
		p.setProperty("trail.maxAgeSeconds", Double.toString(maxAgeSeconds));
		p.setProperty("trail.maxPoints", Integer.toString(maxPoints));
		p.setProperty("trail.color", Integer.toString(color));
		try (OutputStream out = Files.newOutputStream(configFile())) {
			p.store(out, "TerribleClient Player Trail settings");
		} catch (IOException e) {
			TerribleClient.LOGGER.warn("Could not save Player Trail settings", e);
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
			trails.clear();
			lastLevel = null;
		}
	}

	public static void disableForSession() {
		enabled = false;
		trails.clear();
	}

	public static void tick(Minecraft mc) {
		if (!enabled) {
			if (!trails.isEmpty()) {
				trails.clear();
			}
			lastLevel = null;
			return;
		}
		if (mc.level == null || mc.player == null) {
			if (lastLevel != null) {
				lastLevel = null;
				trails.clear();
			}
			return;
		}
		if (mc.level != lastLevel) {
			lastLevel = mc.level;
			trails.clear();
		}
		long now = System.currentTimeMillis();
		for (Trail trail : trails.values()) {
			trail.wasVisible = trail.visible;
			trail.visible = false;
		}
		double rangeSq = range * range;
		Vec3 center = mc.player.position();
		for (AbstractClientPlayer player : mc.level.players()) {
			if (player == mc.player || !player.isAlive()) {
				continue;
			}
			Vec3 pos = player.position();
			double dx = pos.x - center.x;
			double dz = pos.z - center.z;
			double distSq = dx * dx + dz * dz;
			if (distSq > rangeSq) {
				continue; // horizontal only, so surface players still track bedrock players
			}
			UUID id = player.getUUID();
			Trail trail = trails.get(id);
			if (trail == null) {
				removeOldestIfFull();
				trail = new Trail(id, player.getName().getString(), now);
				trails.put(id, trail);
			}
			trail.name = player.getName().getString();
			if (alerts && !trail.wasVisible) {
				notify(mc, "Player seen: " + trail.name + " (" + (int) Math.round(Math.sqrt(distSq)) + "m)");
			}
			trail.visible = true;
			trail.lastSeenMs = now;
			if (trail.lastSample == null) {
				addPoint(trail, pos, now, true);
			} else {
				double movedSq = pos.distanceToSqr(trail.lastSample);
				if (movedSq >= SAMPLE_DIST_SQ) {
					addPoint(trail, pos, now, movedSq > JUMP_DIST_SQ);
				}
			}
		}
		long maxAgeMs = (long) (maxAgeSeconds * 1000.0);
		Iterator<Map.Entry<UUID, Trail>> it = trails.entrySet().iterator();
		while (it.hasNext()) {
			Trail trail = it.next().getValue();
			if (alerts && trail.wasVisible && !trail.visible) {
				notify(mc, "Player left range: " + trail.name);
			}
			while (!trail.points.isEmpty() && now - trail.points.peekFirst().timeMs() > maxAgeMs) {
				if (trail.visible && trail.points.size() == 1) {
					break; // keep an anchor point while the player is still tracked
				}
				trail.points.removeFirst();
			}
			if (!trail.visible && trail.points.isEmpty()) {
				it.remove();
			}
		}
	}

	private static void notify(Minecraft mc, String message) {
		if (mc.player != null) {
			mc.player.displayClientMessage(Component.literal(message), true);
		}
	}

	private static void removeOldestIfFull() {
		while (trails.size() >= MAX_TRAILS) {
			UUID oldest = null;
			long oldestSeen = Long.MAX_VALUE;
			for (Map.Entry<UUID, Trail> e : trails.entrySet()) {
				if (e.getValue().lastSeenMs < oldestSeen) {
					oldestSeen = e.getValue().lastSeenMs;
					oldest = e.getKey();
				}
			}
			if (oldest == null) {
				return;
			}
			trails.remove(oldest);
		}
	}

	private static void addPoint(Trail trail, Vec3 pos, long now, boolean jump) {
		trail.points.addLast(new Point(pos, now, jump));
		trail.lastSample = pos;
		int cap = Math.max(2, maxPoints);
		while (trail.points.size() > cap) {
			trail.points.removeFirst();
		}
	}

	/** Snapshot of remembered players for local HUD/list use. */
	public static List<Seen> snapshot() {
		if (trails.isEmpty()) {
			return List.of();
		}
		List<Seen> out = new ArrayList<>(trails.size());
		for (Trail trail : trails.values()) {
			Point last = trail.points.peekLast();
			if (last == null) {
				continue;
			}
			out.add(new Seen(trail.id, trail.name, last.pos(), trail.lastSeenMs, trail.visible));
		}
		return out;
	}

	public static void renderLines(VertexConsumer buf, PoseStack pose) {
		if (trails.isEmpty()) {
			return;
		}
		long now = System.currentTimeMillis();
		long maxAgeMs = Math.max(1L, (long) (maxAgeSeconds * 1000.0));
		int r = (color >> 16) & 0xFF;
		int g = (color >> 8) & 0xFF;
		int b = color & 0xFF;
		for (Trail trail : trails.values()) {
			Point prev = null;
			for (Point point : trail.points) {
				if (prev != null && !point.jump()) {
					double remaining = 1.0 - (double) (now - point.timeMs()) / maxAgeMs;
					int alpha = (int) (35 + Math.max(0.0, Math.min(1.0, remaining)) * 205);
					line(buf, pose, prev.pos().x, prev.pos().y, prev.pos().z,
							point.pos().x, point.pos().y, point.pos().z, r, g, b, alpha, 2.0f);
				}
				prev = point;
			}
			Point last = trail.points.peekLast();
			if (last != null) {
				Vec3 p = last.pos();
				AABB marker = new AABB(p.x - 0.25, p.y, p.z - 0.25, p.x + 0.25, p.y + 1.4, p.z + 0.25);
				TerribleClientClient.drawBox(buf, pose, marker, r, g, b, trail.visible ? 190 : 140, 2.0f);
			}
		}
	}

	public static void renderLabels(Minecraft mc, PoseStack pose, MultiBufferSource source) {
		if (!labels || trails.isEmpty()) {
			return;
		}
		long now = System.currentTimeMillis();
		for (Trail trail : trails.values()) {
			if (trail.visible) {
				continue; // current players already have Player ESP tags
			}
			Point last = trail.points.peekLast();
			if (last == null) {
				continue;
			}
			long agoSec = Math.max(0L, (now - trail.lastSeenMs) / 1000L);
			TerribleClientClient.drawLabel(mc, pose, source,
					List.of(trail.name + " (seen " + agoSec + "s ago)"),
					last.pos().x, last.pos().y + 1.5, last.pos().z);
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
