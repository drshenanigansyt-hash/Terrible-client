package com.terribleclient.client;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import net.fabricmc.loader.api.FabricLoader;

import com.terribleclient.TerribleClient;

/**
 * Named config profiles. A profile is a folder under config/terribleclient-profiles
 * containing copies of every module config file. Loading copies them back over
 * the live config files and reloads all modules in place. Purely local files.
 */
public final class Profiles {
	private Profiles() {
	}

	private static final String[] FILES = {
			"terribleclient.properties",
			"terribleclient-blockesp.properties",
			"terribleclient-spawner.properties",
			"terribleclient-structure.properties",
			"terribleclient-entity.properties",
			"terribleclient-trail.properties",
			"terribleclient-hud.properties"
	};

	private static Path configDir() {
		return FabricLoader.getInstance().getConfigDir();
	}

	private static Path profilesDir() {
		return configDir().resolve("terribleclient-profiles");
	}

	public static List<String> list() {
		List<String> out = new ArrayList<>();
		Path dir = profilesDir();
		if (!Files.isDirectory(dir)) {
			return out;
		}
		try (Stream<Path> stream = Files.list(dir)) {
			stream.filter(Files::isDirectory).forEach(p -> out.add(p.getFileName().toString()));
		} catch (IOException e) {
			TerribleClient.LOGGER.warn("Could not list config profiles", e);
		}
		out.sort(String.CASE_INSENSITIVE_ORDER);
		return out;
	}

	/** Trim and strip characters that aren't safe in a file name. */
	public static String cleanName(String raw) {
		if (raw == null) {
			return "";
		}
		String name = raw.trim().replaceAll("[^A-Za-z0-9 _-]", "");
		if (name.length() > 32) {
			name = name.substring(0, 32).trim();
		}
		return name;
	}

	/** Saves the current live settings into the named profile (overwriting it). */
	public static boolean saveCurrent(String rawName) {
		String name = cleanName(rawName);
		if (name.isEmpty()) {
			return false;
		}
		try {
			// Persist every module's live state first so all files exist to copy.
			Settings.save();
			BlockEsp.save();
			SpawnerEsp.save();
			StructureEsp.save();
			EntityEsp.save();
			PlayerTrail.save();
			PlayerHud.save();
			Path dir = profilesDir().resolve(name);
			Files.createDirectories(dir);
			for (String file : FILES) {
				Path src = configDir().resolve(file);
				if (Files.exists(src)) {
					Files.copy(src, dir.resolve(file), StandardCopyOption.REPLACE_EXISTING);
				}
			}
			return true;
		} catch (IOException e) {
			TerribleClient.LOGGER.warn("Could not save config profile " + name, e);
			return false;
		}
	}

	/** Copies the named profile over the live config files and reloads every module. */
	public static boolean load(String rawName) {
		String name = cleanName(rawName);
		Path dir = profilesDir().resolve(name);
		if (name.isEmpty() || !Files.isDirectory(dir)) {
			return false;
		}
		try {
			for (String file : FILES) {
				Path src = dir.resolve(file);
				Path dst = configDir().resolve(file);
				if (Files.exists(src)) {
					Files.copy(src, dst, StandardCopyOption.REPLACE_EXISTING);
				} else {
					Files.deleteIfExists(dst);
				}
			}
			Settings.load();
			BlockEsp.load();
			SpawnerEsp.load();
			StructureEsp.load();
			EntityEsp.load();
			PlayerTrail.load();
			PlayerHud.load();
			return true;
		} catch (IOException e) {
			TerribleClient.LOGGER.warn("Could not load config profile " + name, e);
			return false;
		}
	}

	public static boolean delete(String rawName) {
		String name = cleanName(rawName);
		Path dir = profilesDir().resolve(name);
		if (name.isEmpty() || !Files.isDirectory(dir)) {
			return false;
		}
		try (Stream<Path> walk = Files.walk(dir)) {
			walk.sorted(Comparator.reverseOrder()).forEach(p -> {
				try {
					Files.deleteIfExists(p);
				} catch (IOException e) {
					TerribleClient.LOGGER.warn("Could not delete profile file " + p, e);
				}
			});
			return true;
		} catch (IOException e) {
			TerribleClient.LOGGER.warn("Could not delete config profile " + name, e);
			return false;
		}
	}
}
