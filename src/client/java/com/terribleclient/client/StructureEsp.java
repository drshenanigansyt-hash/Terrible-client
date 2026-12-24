package com.terribleclient.client;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.fabricmc.loader.api.FabricLoader;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import com.terribleclient.TerribleClient;

/**
 * Structure Detector. Servers do not send structure starts to vanilla clients,
 * so this module detects structures client-side from rare signature blocks in
 * already-loaded chunks (e.g. reinforced deepslate -> Ancient City, trial
 * spawner/vault -> Trial Chambers). Purely local; no packets are sent.
 */
public final class StructureEsp {
	private StructureEsp() {
	}

	private record Rule(String name, int minBlocks, List<Block> blocks) {
	}

	private record Match(String name, AABB box, int distance) {
	}

	private record Cell(int x, int y, int z) {
	}

	private static final int MAX_PER_RULE = 1024;
	private static final int MAX_DISPLAYED = 64;
	private static final double CLUSTER_RADIUS_SQ = 32.0 * 32.0;
	private static final List<Match> found = new ArrayList<>();
	private static List<Rule> rules;
	private static Map<Block, Rule> blockToRule;
	private static int scanTick;
	private static Object lastLevel;

	// Public so the menu can bind rows directly without touching Settings.java.
	public static boolean enabled = false;
	public static boolean boxes = true;
	public static boolean tracers = false;
	public static boolean names = true;
	public static boolean throughWalls = true;
	public static double range = 12.0; // chunk radius
	public static int color = 0xFF6CE6;

	// Per-structure toggles (menu rows bind directly).
	public static boolean showAncientCity = true;
	public static boolean showTrialChambers = true;
	public static boolean showBastion = true;
	public static boolean showEndCity = true;
	public static boolean showNetherFortress = true;
	public static boolean showOceanMonument = true;
	public static boolean showDesertPyramid = true;
	public static boolean showStronghold = true;
	public static boolean showWoodlandMansion = true;
	public static boolean showRuinedPortal = true;
	public static boolean showVillage = true;
	public static boolean showRuins = true;

	private static Path configFile() {
		return FabricLoader.getInstance().getConfigDir().resolve("terribleclient-structure.properties");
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
			TerribleClient.LOGGER.warn("Could not load Structure Detector settings", e);
			return;
		}
		enabled = parseBool(p, "structure.enabled", enabled);
		boxes = parseBool(p, "structure.boxes", boxes);
		tracers = parseBool(p, "structure.tracers", tracers);
		names = parseBool(p, "structure.names", names);
		throughWalls = parseBool(p, "structure.throughWalls", throughWalls);
		int version = parseInt(p, "structure.version", 1);
		range = sanitizeRange(parseDouble(p, "structure.range", range), 12.0, 2.0, 32.0);
		if (version < 2) {
			range = Math.max(range, 12.0);
		}
		color = parseInt(p, "structure.color", color) & 0xFFFFFF;
		showAncientCity = parseBool(p, "structure.ancientCity", showAncientCity);
		showTrialChambers = parseBool(p, "structure.trialChambers", showTrialChambers);
		showBastion = parseBool(p, "structure.bastion", showBastion);
		showEndCity = parseBool(p, "structure.endCity", showEndCity);
		showNetherFortress = parseBool(p, "structure.netherFortress", showNetherFortress);
		showOceanMonument = parseBool(p, "structure.oceanMonument", showOceanMonument);
		showDesertPyramid = parseBool(p, "structure.desertPyramid", showDesertPyramid);
		showStronghold = parseBool(p, "structure.stronghold", showStronghold);
		showWoodlandMansion = parseBool(p, "structure.woodlandMansion", showWoodlandMansion);
		showRuinedPortal = parseBool(p, "structure.ruinedPortal", showRuinedPortal);
		showVillage = parseBool(p, "structure.village", showVillage);
		showRuins = parseBool(p, "structure.ruins", showRuins);
	}

	public static void save() {
		Properties p = new Properties();
		p.setProperty("structure.enabled", Boolean.toString(enabled));
		p.setProperty("structure.boxes", Boolean.toString(boxes));
		p.setProperty("structure.tracers", Boolean.toString(tracers));
		p.setProperty("structure.names", Boolean.toString(names));
		p.setProperty("structure.throughWalls", Boolean.toString(throughWalls));
		p.setProperty("structure.range", Double.toString(range));
		p.setProperty("structure.version", "2");
		p.setProperty("structure.color", Integer.toString(color));
		p.setProperty("structure.ancientCity", Boolean.toString(showAncientCity));
		p.setProperty("structure.trialChambers", Boolean.toString(showTrialChambers));
		p.setProperty("structure.bastion", Boolean.toString(showBastion));
		p.setProperty("structure.endCity", Boolean.toString(showEndCity));
		p.setProperty("structure.netherFortress", Boolean.toString(showNetherFortress));
		p.setProperty("structure.oceanMonument", Boolean.toString(showOceanMonument));
		p.setProperty("structure.desertPyramid", Boolean.toString(showDesertPyramid));
		p.setProperty("structure.stronghold", Boolean.toString(showStronghold));
		p.setProperty("structure.woodlandMansion", Boolean.toString(showWoodlandMansion));
		p.setProperty("structure.ruinedPortal", Boolean.toString(showRuinedPortal));
		p.setProperty("structure.village", Boolean.toString(showVillage));
		p.setProperty("structure.ruins", Boolean.toString(showRuins));
		try (OutputStream out = Files.newOutputStream(configFile())) {
			p.store(out, "TerribleClient Structure Detector settings");
		} catch (IOException e) {
			TerribleClient.LOGGER.warn("Could not save Structure Detector settings", e);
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
			found.clear();
			scanTick = 0;
		}
	}

	public static void disableForSession() {
		enabled = false;
		found.clear();
	}

	private static boolean ruleEnabled(String name) {
		return switch (name) {
			case "Ancient City" -> showAncientCity;
			case "Trial Chambers" -> showTrialChambers;
			case "Bastion Remnant" -> showBastion;
			case "End City" -> showEndCity;
			case "Nether Fortress" -> showNetherFortress;
			case "Ocean Monument" -> showOceanMonument;
			case "Desert Pyramid" -> showDesertPyramid;
			case "Stronghold" -> showStronghold;
			case "Woodland Mansion" -> showWoodlandMansion;
			case "Ruined Portal" -> showRuinedPortal;
			case "Village" -> showVillage;
			case "Ruins" -> showRuins;
			default -> true;
		};
	}

	private static void ensureRules() {
		if (rules != null) {
			return;
		}
		List<Rule> list = new ArrayList<>();
		addRule(list, "Ancient City", 1, "reinforced_deepslate");
		addRule(list, "Trial Chambers", 1, "trial_spawner", "vault");
		addRule(list, "Bastion Remnant", 1, "gilded_blackstone");
		addRule(list, "End City", 1, "purpur_block", "purpur_pillar", "end_stone_bricks");
		addRule(list, "Nether Fortress", 4, "nether_bricks");
		addRule(list, "Ocean Monument", 8, "prismarine_bricks", "dark_prismarine");
		addRule(list, "Desert Pyramid", 1, "blue_terracotta");
		addRule(list, "Stronghold", 1, "end_portal_frame");
		addRule(list, "Woodland Mansion", 12, "dark_oak_planks");
		addRule(list, "Ruined Portal", 1, "crying_obsidian");
		addRule(list, "Village", 1, "bell");
		addRule(list, "Ruins", 2, "suspicious_sand", "suspicious_gravel");
		rules = List.copyOf(list);
		blockToRule = new HashMap<>();
		for (Rule rule : rules) {
			for (Block block : rule.blocks()) {
				blockToRule.put(block, rule);
			}
		}
	}

	private static void addRule(List<Rule> list, String name, int minBlocks, String... ids) {
		List<Block> blocks = new ArrayList<>();
		for (String path : ids) {
			Identifier id = Identifier.fromNamespaceAndPath("minecraft", path);
			if (!BuiltInRegistries.BLOCK.containsKey(id)) {
				continue;
			}
			Block block = BuiltInRegistries.BLOCK.getValue(id);
			if (block != null) {
				blocks.add(block);
			}
		}
		if (!blocks.isEmpty()) {
			list.add(new Rule(name, minBlocks, List.copyOf(blocks)));
		}
	}

	public static void tick(Minecraft mc) {
		if (!enabled) {
			if (!found.isEmpty()) {
				found.clear();
			}
			scanTick = 0;
			return;
		}
		if (mc.level == null || mc.player == null) {
			return;
		}
		if (mc.level != lastLevel) {
			lastLevel = mc.level;
			found.clear();
			scanTick = 0;
		}
		ensureRules();
		if (rules.isEmpty()) {
			return;
		}
		if (scanTick++ % 40 != 0) {
			return;
		}
		scan(mc);
	}

	private static void scan(Minecraft mc) {
		found.clear();
		Map<Rule, List<BlockPos>> byRule = new HashMap<>();
		int chunkR = (int) Math.ceil(range);
		int pcx = mc.player.blockPosition().getX() >> 4;
		int pcz = mc.player.blockPosition().getZ() >> 4;
		// Scan nearest chunks first so per-rule budgets favour nearby structures.
		List<int[]> chunks = new ArrayList<>();
		for (int cx = pcx - chunkR; cx <= pcx + chunkR; cx++) {
			for (int cz = pcz - chunkR; cz <= pcz + chunkR; cz++) {
				int dx = cx - pcx;
				int dz = cz - pcz;
				if (dx * dx + dz * dz <= chunkR * chunkR) {
					chunks.add(new int[] {cx, cz});
				}
			}
		}
		chunks.sort(Comparator.comparingInt((int[] c) -> {
			int dx = c[0] - pcx;
			int dz = c[1] - pcz;
			return dx * dx + dz * dz;
		}));
		for (int[] coords : chunks) {
			int cx = coords[0];
			int cz = coords[1];
			if (!(mc.level.getChunk(cx, cz, ChunkStatus.FULL, false) instanceof LevelChunk chunk)) {
				continue;
			}
			int baseX = cx << 4;
			int baseZ = cz << 4;
			LevelChunkSection[] sections = chunk.getSections();
			for (int i = 0; i < sections.length; i++) {
				LevelChunkSection section = sections[i];
				if (section == null || section.hasOnlyAir()) {
					continue;
				}
				if (!section.maybeHas(state -> {
					Rule r = blockToRule.get(state.getBlock());
					return r != null && ruleEnabled(r.name());
				})) {
					continue;
				}
				int minY = mc.level.getSectionYFromSectionIndex(i) << 4;
				for (int y = 0; y < 16; y++) {
					for (int z = 0; z < 16; z++) {
						for (int x = 0; x < 16; x++) {
							Rule rule = blockToRule.get(section.getBlockState(x, y, z).getBlock());
							if (rule == null || !ruleEnabled(rule.name())) {
								continue;
							}
							List<BlockPos> list = byRule.computeIfAbsent(rule, k -> new ArrayList<>());
							if (list.size() >= MAX_PER_RULE) {
								continue; // capped per rule so one huge structure can't hide the rest
							}
							list.add(new BlockPos(baseX + x, minY + y, baseZ + z));
						}
					}
				}
			}
		}
		Vec3 feet = mc.player.position();
		for (Map.Entry<Rule, List<BlockPos>> entry : byRule.entrySet()) {
			Rule rule = entry.getKey();
			List<BlockPos> positions = entry.getValue();
			Map<Cell, List<Integer>> grid = new HashMap<>();
			for (int i = 0; i < positions.size(); i++) {
				BlockPos pos = positions.get(i);
				Cell cell = new Cell(Math.floorDiv(pos.getX(), 16),
						Math.floorDiv(pos.getY(), 16), Math.floorDiv(pos.getZ(), 16));
				grid.computeIfAbsent(cell, k -> new ArrayList<>()).add(i);
			}
			boolean[] visited = new boolean[positions.size()];
			for (int i = 0; i < positions.size(); i++) {
				if (visited[i]) {
					continue;
				}
				List<Integer> comp = new ArrayList<>();
				ArrayDeque<Integer> queue = new ArrayDeque<>();
				visited[i] = true;
				queue.add(i);
				while (!queue.isEmpty()) {
					int cur = queue.poll();
					comp.add(cur);
					BlockPos curPos = positions.get(cur);
					int gx = Math.floorDiv(curPos.getX(), 16);
					int gy = Math.floorDiv(curPos.getY(), 16);
					int gz = Math.floorDiv(curPos.getZ(), 16);
					// +-3 cells covers the 32-block link radius from anywhere in a cell
					for (int dx = -3; dx <= 3; dx++) {
						for (int dy = -3; dy <= 3; dy++) {
							for (int dz = -3; dz <= 3; dz++) {
								for (int next : grid.getOrDefault(new Cell(gx + dx, gy + dy, gz + dz), List.of())) {
									if (!visited[next]
											&& positions.get(next).distSqr(curPos) <= CLUSTER_RADIUS_SQ) {
										visited[next] = true;
										queue.add(next);
									}
								}
							}
						}
					}
				}
				if (comp.size() < rule.minBlocks()) {
					continue;
				}
				AABB union = null;
				for (int ci : comp) {
					AABB one = new AABB(positions.get(ci));
					union = union == null ? one : union.minmax(one);
				}
				if (union == null) {
					continue;
				}
				AABB box = union.inflate(0.5);
				double cx = (box.minX + box.maxX) / 2.0;
				double cy = (box.minY + box.maxY) / 2.0;
				double cz = (box.minZ + box.maxZ) / 2.0;
				int dist = (int) Math.round(Math.sqrt(
						(cx - feet.x) * (cx - feet.x)
								+ (cy - feet.y) * (cy - feet.y)
								+ (cz - feet.z) * (cz - feet.z)));
				found.add(new Match(rule.name(), box, dist));
			}
		}
		found.sort(Comparator.comparingInt(Match::distance));
		if (found.size() > MAX_DISPLAYED) {
			found.subList(MAX_DISPLAYED, found.size()).clear();
		}
	}

	public static void renderLines(VertexConsumer buf, PoseStack pose) {
		if (found.isEmpty()) {
			return;
		}
		int r = (color >> 16) & 0xFF;
		int g = (color >> 8) & 0xFF;
		int b = color & 0xFF;
		Vec3 from = TerribleClientClient.tracerStart();
		for (Match match : found) {
			AABB box = match.box();
			if (boxes) {
				drawBox(buf, pose, box, r, g, b, 255, 2.0f);
			}
			if (tracers) {
				double cx = (box.minX + box.maxX) / 2.0;
				double cy = (box.minY + box.maxY) / 2.0;
				double cz = (box.minZ + box.maxZ) / 2.0;
				line(buf, pose, from.x, from.y, from.z, cx, cy, cz, r, g, b, 95, 1.25f);
			}
		}
	}

	public static void renderLabels(Minecraft mc, PoseStack pose, MultiBufferSource source) {
		if (!names) {
			return;
		}
		for (Match match : found) {
			AABB box = match.box();
			double cx = (box.minX + box.maxX) / 2.0;
			double cz = (box.minZ + box.maxZ) / 2.0;
			TerribleClientClient.drawLabel(mc, pose, source, List.of(match.name() + " (" + match.distance() + "m)"),
					cx, box.maxY + 0.4, cz);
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
