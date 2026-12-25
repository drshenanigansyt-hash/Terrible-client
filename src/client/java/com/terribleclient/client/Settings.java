package com.terribleclient.client;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import net.fabricmc.loader.api.FabricLoader;

import com.terribleclient.TerribleClient;

/** All user-facing settings, persisted to config/terribleclient.properties. */
public final class Settings {
	private Settings() {
	}

	// Colour palette the GUI colour rows cycle through (packed 0xRRGGBB).
	public static final int[] PALETTE = {
			0xFF3C3C, 0xFFA028, 0xFFE650, 0x46E646, 0x28C8FF,
			0x3C78FF, 0xB45CFF, 0xFF6CE6, 0xFFFFFF
	};
	public static final String[] PALETTE_NAMES = {
			"Red", "Orange", "Yellow", "Green", "Cyan",
			"Blue", "Purple", "Pink", "White"
	};

	public static String paletteName(int rgb) {
		for (int i = 0; i < PALETTE.length; i++) {
			if (PALETTE[i] == rgb) {
				return PALETTE_NAMES[i];
			}
		}
		return "Custom";
	}

	public static int cycleColor(int rgb, int dir) {
		int idx = -1;
		for (int i = 0; i < PALETTE.length; i++) {
			if (PALETTE[i] == rgb) {
				idx = i;
				break;
			}
		}
		int next = Math.floorMod(idx + dir, PALETTE.length);
		return PALETTE[next];
	}

	// ---- Player ESP ----
	public static boolean playerEsp = false;
	public static boolean playerBox = true;
	public static boolean playerFill = true;
	public static boolean playerTracers = true;
	public static boolean playerGlow = true;
	public static boolean playerNames = true;
	public static boolean playerDistanceColors = true;
	public static boolean playerThroughWalls = true;
	public static double playerRange = 256.0;
	public static int playerColor = 0xFF3C3C;
	public static boolean playerHealthBar = true;
	public static boolean playerHealthColors = false;
	public static boolean playerItems = true;
	public static boolean playerArmor = true;
	public static boolean playerEnchants = true;
	public static boolean playerFacing = true;
	public static boolean playerRangeRing = false;

	// ---- Container ESP ----
	public static boolean containerEsp = false;
	public static boolean containerBox = true;
	public static boolean containerTracers = false;
	public static boolean containerThroughWalls = true;
	public static double containerRange = 128.0;
	public static int containerColor = 0x28C8FF;

	public static boolean showChests = true;
	public static boolean showBarrels = true;
	public static boolean showShulkers = true;
	public static boolean showEnderChests = true;
	public static boolean showDispensers = true;
	public static boolean showHoppers = true;
	public static boolean showFurnaces = true;
	public static boolean showBrewingStands = true;

	// ---- Item ESP ----
	public static boolean itemEsp = false;
	public static boolean itemBox = true;
	public static boolean itemTracers = true;
	public static boolean itemNames = true;
	public static boolean itemThroughWalls = true;
	public static double itemRange = 128.0;
	public static int itemColor = 0xFFE650;

	// ---- Base Finder ----
	public static boolean baseFinder = false;
	public static boolean baseThroughWalls = true;
	public static double baseRange = 256.0;
	public static double baseMinScore = 16.0;
	public static int baseColor = 0xB45CFF;
	public static boolean baseShowBlocks = true;
	public static boolean baseLabels = true;
	public static boolean basePlayerMade = true;
	public static boolean baseTunnels = true;
	public static boolean baseAlerts = true;

	// ---- Sign Reader ----
	public static boolean signReader = false;
	public static double signRange = 64.0;
	public static boolean signAlerts = false;

	// ---- Freecam ----
	public static boolean freecam = false;
	public static double freecamSpeed = 25.0;

	// ---- Menu ----
	public static boolean uiSounds = true;

	private static Path file() {
		return FabricLoader.getInstance().getConfigDir().resolve("terribleclient.properties");
	}

	public static void load() {
		Path f = file();
		if (!Files.exists(f)) {
			return;
		}
		Properties p = new Properties();
		try (InputStream in = Files.newInputStream(f)) {
			p.load(in);
		} catch (IOException e) {
			TerribleClient.LOGGER.warn("Could not load TerribleClient settings", e);
			return;
		}
		playerEsp = bool(p, "player.esp", playerEsp);
		playerBox = bool(p, "player.box", playerBox);
		playerFill = bool(p, "player.fill", playerFill);
		playerTracers = bool(p, "player.tracers", playerTracers);
		playerGlow = bool(p, "player.glow", playerGlow);
		playerNames = bool(p, "player.names", playerNames);
		playerDistanceColors = bool(p, "player.distanceColors", playerDistanceColors);
		playerThroughWalls = bool(p, "player.throughWalls", playerThroughWalls);
		playerRange = dbl(p, "player.range", playerRange);
		playerColor = integer(p, "player.color", playerColor);
		playerHealthBar = bool(p, "player.healthBar", playerHealthBar);
		playerHealthColors = bool(p, "player.healthColors", playerHealthColors);
		playerItems = bool(p, "player.items", playerItems);
		playerArmor = bool(p, "player.armor", playerArmor);
		playerEnchants = bool(p, "player.enchants", playerEnchants);
		playerFacing = bool(p, "player.facing", playerFacing);
		playerRangeRing = bool(p, "player.rangeRing", playerRangeRing);

		containerEsp = bool(p, "container.esp", containerEsp);
		containerBox = bool(p, "container.box", containerBox);
		containerTracers = bool(p, "container.tracers", containerTracers);
		containerThroughWalls = bool(p, "container.throughWalls", containerThroughWalls);
		containerRange = dbl(p, "container.range", containerRange);
		containerColor = integer(p, "container.color", containerColor);
		showChests = bool(p, "container.chests", showChests);
		showBarrels = bool(p, "container.barrels", showBarrels);
		showShulkers = bool(p, "container.shulkers", showShulkers);
		showEnderChests = bool(p, "container.enderChests", showEnderChests);
		showDispensers = bool(p, "container.dispensers", showDispensers);
		showHoppers = bool(p, "container.hoppers", showHoppers);
		showFurnaces = bool(p, "container.furnaces", showFurnaces);
		showBrewingStands = bool(p, "container.brewingStands", showBrewingStands);

		itemEsp = bool(p, "item.enabled", itemEsp);
		itemBox = bool(p, "item.box", itemBox);
		itemTracers = bool(p, "item.tracers", itemTracers);
		itemNames = bool(p, "item.names", itemNames);
		itemThroughWalls = bool(p, "item.throughWalls", itemThroughWalls);
		itemRange = dbl(p, "item.range", itemRange);
		itemColor = integer(p, "item.color", itemColor);

		baseFinder = bool(p, "base.enabled", baseFinder);
		baseThroughWalls = bool(p, "base.throughWalls", baseThroughWalls);
		baseRange = dbl(p, "base.range", baseRange);
		baseMinScore = dbl(p, "base.minScore", baseMinScore);
		baseColor = integer(p, "base.color", baseColor);
		baseShowBlocks = bool(p, "base.showBlocks", baseShowBlocks);
		baseLabels = bool(p, "base.labels", baseLabels);
		basePlayerMade = bool(p, "base.playerMade", basePlayerMade);
		baseTunnels = bool(p, "base.tunnels", baseTunnels);
		baseAlerts = bool(p, "base.alerts", baseAlerts);

		signReader = bool(p, "sign.enabled", signReader);
		signRange = dbl(p, "sign.range", signRange);
		signAlerts = bool(p, "sign.alerts", signAlerts);

		freecam = bool(p, "freecam.enabled", freecam);
		freecamSpeed = dbl(p, "freecam.speed", freecamSpeed);
		uiSounds = bool(p, "ui.sounds", uiSounds);

		// v2: bump old saved ranges to more generous defaults
		int configVersion = integer(p, "settings.version", 1);
		if (configVersion < 2) {
			playerRange = Math.max(playerRange, 256.0);
			containerRange = Math.max(containerRange, 128.0);
			baseRange = Math.max(baseRange, 256.0);
			itemRange = Math.max(itemRange, 128.0);
		}

		// Sanitize hand-edited config values
		playerRange = sanitizeRange(playerRange, 256.0, 16.0, 512.0);
		containerRange = sanitizeRange(containerRange, 128.0, 8.0, 512.0);
		baseRange = sanitizeRange(baseRange, 256.0, 32.0, 512.0);
		baseMinScore = sanitizeRange(baseMinScore, 16.0, 16.0, 60.0);
		signRange = sanitizeRange(signRange, 64.0, 8.0, 256.0);
		playerColor &= 0xFFFFFF;
		containerColor &= 0xFFFFFF;
		baseColor &= 0xFFFFFF;
		itemRange = sanitizeRange(itemRange, 128.0, 8.0, 256.0);
		itemColor &= 0xFFFFFF;
		freecamSpeed = sanitizeRange(freecamSpeed, 25.0, 5.0, 120.0);
		baseMinScore = Math.max(16.0, baseMinScore);
	}

	private static double sanitizeRange(double v, double fallback, double lo, double hi) {
		if (Double.isNaN(v) || Double.isInfinite(v)) {
			return fallback;
		}
		return Math.max(lo, Math.min(hi, v));
	}

	public static void save() {
		Properties p = new Properties();
		p.setProperty("player.esp", Boolean.toString(playerEsp));
		p.setProperty("player.box", Boolean.toString(playerBox));
		p.setProperty("player.fill", Boolean.toString(playerFill));
		p.setProperty("player.tracers", Boolean.toString(playerTracers));
		p.setProperty("player.glow", Boolean.toString(playerGlow));
		p.setProperty("player.names", Boolean.toString(playerNames));
		p.setProperty("player.distanceColors", Boolean.toString(playerDistanceColors));
		p.setProperty("player.throughWalls", Boolean.toString(playerThroughWalls));
		p.setProperty("player.range", Double.toString(playerRange));
		p.setProperty("player.color", Integer.toString(playerColor));
		p.setProperty("player.healthBar", Boolean.toString(playerHealthBar));
		p.setProperty("player.healthColors", Boolean.toString(playerHealthColors));
		p.setProperty("player.items", Boolean.toString(playerItems));
		p.setProperty("player.armor", Boolean.toString(playerArmor));
		p.setProperty("player.enchants", Boolean.toString(playerEnchants));
		p.setProperty("player.facing", Boolean.toString(playerFacing));
		p.setProperty("player.rangeRing", Boolean.toString(playerRangeRing));

		p.setProperty("container.esp", Boolean.toString(containerEsp));
		p.setProperty("container.box", Boolean.toString(containerBox));
		p.setProperty("container.tracers", Boolean.toString(containerTracers));
		p.setProperty("container.throughWalls", Boolean.toString(containerThroughWalls));
		p.setProperty("container.range", Double.toString(containerRange));
		p.setProperty("container.color", Integer.toString(containerColor));
		p.setProperty("container.chests", Boolean.toString(showChests));
		p.setProperty("container.barrels", Boolean.toString(showBarrels));
		p.setProperty("container.shulkers", Boolean.toString(showShulkers));
		p.setProperty("container.enderChests", Boolean.toString(showEnderChests));
		p.setProperty("container.dispensers", Boolean.toString(showDispensers));
		p.setProperty("container.hoppers", Boolean.toString(showHoppers));
		p.setProperty("container.furnaces", Boolean.toString(showFurnaces));
		p.setProperty("container.brewingStands", Boolean.toString(showBrewingStands));

		p.setProperty("item.enabled", Boolean.toString(itemEsp));
		p.setProperty("item.box", Boolean.toString(itemBox));
		p.setProperty("item.tracers", Boolean.toString(itemTracers));
		p.setProperty("item.names", Boolean.toString(itemNames));
		p.setProperty("item.throughWalls", Boolean.toString(itemThroughWalls));
		p.setProperty("item.range", Double.toString(itemRange));
		p.setProperty("item.color", Integer.toString(itemColor));

		p.setProperty("base.enabled", Boolean.toString(baseFinder));
		p.setProperty("base.throughWalls", Boolean.toString(baseThroughWalls));
		p.setProperty("base.range", Double.toString(baseRange));
		p.setProperty("base.minScore", Double.toString(baseMinScore));
		p.setProperty("base.color", Integer.toString(baseColor));
		p.setProperty("base.showBlocks", Boolean.toString(baseShowBlocks));
		p.setProperty("base.labels", Boolean.toString(baseLabels));
		p.setProperty("base.playerMade", Boolean.toString(basePlayerMade));
		p.setProperty("base.tunnels", Boolean.toString(baseTunnels));
		p.setProperty("base.alerts", Boolean.toString(baseAlerts));

		p.setProperty("sign.enabled", Boolean.toString(signReader));
		p.setProperty("sign.range", Double.toString(signRange));
		p.setProperty("sign.alerts", Boolean.toString(signAlerts));

		p.setProperty("freecam.enabled", Boolean.toString(freecam));
		p.setProperty("freecam.speed", Double.toString(freecamSpeed));
		p.setProperty("ui.sounds", Boolean.toString(uiSounds));
		p.setProperty("settings.version", "2");

		try (OutputStream out = Files.newOutputStream(file())) {
			p.store(out, "TerribleClient settings (edited via the Right Shift menu)");
		} catch (IOException e) {
			TerribleClient.LOGGER.warn("Could not save TerribleClient settings", e);
		}
	}

	private static boolean bool(Properties p, String key, boolean fallback) {
		String v = p.getProperty(key);
		return v == null ? fallback : Boolean.parseBoolean(v.trim());
	}

	private static double dbl(Properties p, String key, double fallback) {
		try {
			return Double.parseDouble(p.getProperty(key, "").trim());
		} catch (Exception e) {
			return fallback;
		}
	}

	private static int integer(Properties p, String key, int fallback) {
		try {
			return Integer.parseInt(p.getProperty(key, "").trim());
		} catch (Exception e) {
			return fallback;
		}
	}
}
