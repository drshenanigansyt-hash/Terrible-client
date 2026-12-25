package com.terribleclient.client;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

import net.fabricmc.loader.api.FabricLoader;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import com.terribleclient.TerribleClient;

/**
 * Local-only nearby players list drawn as a compact HUD panel. Shows loaded
 * players within horizontal range (distance, vertical offset, health and held
 * item) and recently seen players remembered by PlayerTrail. Reads client-side
 * state only and sends no packets.
 */
public final class PlayerHud {
	private PlayerHud() {
	}

	private record Entry(String name, int dist, double dy, float health, float maxHealth,
						 float absorption, String item, int seenAgoSec) {
	}

	private record Part(String text, int color) {
	}

	public static boolean enabled = false;
	public static double range = 256.0;
	public static int maxRows = 12;
	public static boolean includeLastSeen = true;
	public static boolean showHeader = true;
	public static boolean background = true;
	public static boolean showHealth = true;
	public static boolean showVertical = true;
	public static boolean showItems = true;
	public static int color = 0xFF6B6B;

	private static List<Entry> entries = List.of();
	private static Object lastLevel;

	private static Path configFile() {
		return FabricLoader.getInstance().getConfigDir().resolve("terribleclient-hud.properties");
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
			TerribleClient.LOGGER.warn("Could not load Nearby HUD settings", e);
			return;
		}
		enabled = parseBool(p, "hud.enabled", enabled);
		range = sanitizeRange(parseDouble(p, "hud.range", range), range, 32.0, 512.0);
		maxRows = (int) sanitizeRange(parseInt(p, "hud.maxRows", maxRows), maxRows, 2, 24);
		includeLastSeen = parseBool(p, "hud.includeLastSeen", includeLastSeen);
		showHeader = parseBool(p, "hud.showHeader", showHeader);
		background = parseBool(p, "hud.background", background);
		showHealth = parseBool(p, "hud.showHealth", showHealth);
		showVertical = parseBool(p, "hud.showVertical", showVertical);
		showItems = parseBool(p, "hud.showItems", showItems);
		color = parseInt(p, "hud.color", color) & 0xFFFFFF;
	}

	public static void save() {
		Properties p = new Properties();
		p.setProperty("hud.enabled", Boolean.toString(enabled));
		p.setProperty("hud.range", Double.toString(range));
		p.setProperty("hud.maxRows", Integer.toString(maxRows));
		p.setProperty("hud.includeLastSeen", Boolean.toString(includeLastSeen));
		p.setProperty("hud.showHeader", Boolean.toString(showHeader));
		p.setProperty("hud.background", Boolean.toString(background));
		p.setProperty("hud.showHealth", Boolean.toString(showHealth));
		p.setProperty("hud.showVertical", Boolean.toString(showVertical));
		p.setProperty("hud.showItems", Boolean.toString(showItems));
		p.setProperty("hud.color", Integer.toString(color));
		try (OutputStream out = Files.newOutputStream(configFile())) {
			p.store(out, "TerribleClient Nearby HUD settings");
		} catch (IOException e) {
			TerribleClient.LOGGER.warn("Could not save Nearby HUD settings", e);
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
			entries = List.of();
			lastLevel = null;
		}
	}

	public static void tick(Minecraft mc) {
		if (!enabled) {
			if (!entries.isEmpty()) {
				entries = List.of();
			}
			lastLevel = null;
			return;
		}
		if (mc.level == null || mc.player == null) {
			if (lastLevel != null) {
				lastLevel = null;
				entries = List.of();
			}
			return;
		}
		if (mc.level != lastLevel) {
			lastLevel = mc.level;
			entries = List.of();
		}
		Vec3 self = mc.player.position();
		double rangeSq = range * range;
		List<Entry> next = new ArrayList<>();
		Set<UUID> visible = new HashSet<>();
		for (AbstractClientPlayer player : mc.level.players()) {
			if (player == mc.player || !player.isAlive()) {
				continue;
			}
			Vec3 pos = player.position();
			double dx = pos.x - self.x;
			double dz = pos.z - self.z;
			double distSq = dx * dx + dz * dz;
			if (distSq > rangeSq) {
				continue;
			}
			visible.add(player.getUUID());
			String item = "";
			if (showItems) {
				ItemStack held = player.getMainHandItem();
				if (held.isEmpty()) {
					held = player.getOffhandItem();
				}
				item = itemLabel(held);
			}
			next.add(new Entry(player.getName().getString(), (int) Math.round(Math.sqrt(distSq)),
					pos.y - self.y, player.getHealth(), Math.max(1f, player.getMaxHealth()),
					player.getAbsorptionAmount(), item, -1));
		}
		if (includeLastSeen) {
			long now = System.currentTimeMillis();
			long maxAgeMs = Math.max(1L, (long) (PlayerTrail.maxAgeSeconds * 1000.0));
			for (PlayerTrail.Seen seen : PlayerTrail.snapshot()) {
				if (seen.visible() || visible.contains(seen.id())) {
					continue;
				}
				Vec3 pos = seen.pos();
				double dx = pos.x - self.x;
				double dz = pos.z - self.z;
				double distSq = dx * dx + dz * dz;
				if (distSq > rangeSq) {
					continue;
				}
				long age = Math.max(0L, now - seen.lastSeenMs());
				if (age > maxAgeMs) {
					continue;
				}
				next.add(new Entry(seen.name(), (int) Math.round(Math.sqrt(distSq)),
						pos.y - self.y, 0f, 1f, 0f, "", (int) (age / 1000L)));
			}
		}
		next.sort(Comparator.comparingInt(Entry::dist)
				.thenComparingInt(e -> e.seenAgoSec() < 0 ? 0 : 1));
		int cap = Math.max(2, maxRows);
		if (next.size() > cap) {
			next = new ArrayList<>(next.subList(0, cap));
		}
		entries = next;
	}

	private static String itemLabel(ItemStack stack) {
		if (stack.isEmpty()) {
			return "";
		}
		String name = stack.getHoverName().getString();
		if (name.length() > 28) {
			name = name.substring(0, 25) + "...";
		}
		if (stack.getCount() > 1) {
			name = name + " x" + stack.getCount();
		}
		return name;
	}

	private static int accent() {
		return 0xFF000000 | (color & 0xFFFFFF);
	}

	private static int healthColor(Entry e) {
		float frac = e.maxHealth() > 0f ? Math.max(0f, Math.min(1f, e.health() / e.maxHealth())) : 0f;
		if (frac > 0.6f) {
			return 0xFF6BE66B;
		}
		if (frac > 0.3f) {
			return 0xFFFFE650;
		}
		return 0xFFFF6B6B;
	}

	private static List<Part> parts(Entry e) {
		List<Part> out = new ArrayList<>(5);
		if (e.seenAgoSec() >= 0) {
			out.add(new Part(e.name() + " (seen " + e.seenAgoSec() + "s ago)", 0xFF9AA0AA));
		} else {
			out.add(new Part(e.name(), 0xFFFFFFFF));
		}
		out.add(new Part(" " + e.dist() + "m", 0xFFC8D0DC));
		if (showVertical) {
			long dy = Math.round(e.dy());
			String v = dy == 0 ? " y0" : (dy > 0 ? " y+" + dy : " y" + dy);
			out.add(new Part(v, 0xFF7FD4FF));
		}
		if (showHealth && e.seenAgoSec() < 0) {
			String hp = " " + Math.round(e.health())
					+ (e.absorption() >= 0.5f ? "+" + Math.round(e.absorption()) : "") + "hp";
			out.add(new Part(hp, healthColor(e)));
		}
		if (showItems && !e.item().isEmpty()) {
			out.add(new Part(" [" + e.item() + "]", 0xFFE6D28A));
		}
		return out;
	}

	public static void render(GuiGraphics g) {
		try {
			renderHud(g);
		} catch (Throwable t) {
			enabled = false;
			entries = List.of();
			TerribleClient.LOGGER.error("TerribleClient Nearby HUD failed; disabling it for this session", t);
		}
	}

	private static void renderHud(GuiGraphics g) {
		if (!enabled) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.level == null || mc.options.hideGui) {
			return;
		}
		List<Entry> rows = entries;
		if (rows.isEmpty() && !showHeader) {
			return;
		}
		List<List<Part>> rendered = new ArrayList<>(rows.size());
		for (Entry e : rows) {
			rendered.add(parts(e));
		}
		Font font = mc.font;
		String header = "Nearby Players (" + rows.size() + ")";
		int width = showHeader ? font.width(header) : 0;
		for (List<Part> parts : rendered) {
			int w = 0;
			for (Part part : parts) {
				w += font.width(part.text());
			}
			if (w > width) {
				width = w;
			}
		}
		int pad = 4;
		int line = 10;
		int headerH = showHeader ? line + 1 : 0;
		int height = pad * 2 + headerH + rows.size() * line;
		width += pad * 2 + 2;
		int screenW = mc.getWindow().getGuiScaledWidth();
		int x = 6;
		int y = 6;
		if (width > screenW - 12) {
			width = Math.max(40, screenW - 12);
		}
		if (background) {
			g.fill(x, y, x + width, y + height, 0xA8000000);
			g.fill(x, y, x + 2, y + height, accent());
		}
		int ty = y + pad;
		int textX = x + pad + 2;
		if (showHeader) {
			g.drawString(font, header, textX, ty, accent(), true);
			ty += line + 1;
		}
		for (List<Part> parts : rendered) {
			int tx = textX;
			for (Part part : parts) {
				if (tx >= x + width - 1) {
					break;
				}
				g.drawString(font, part.text(), tx, ty, part.color(), true);
				tx += font.width(part.text());
			}
			ty += line;
		}
	}
}
