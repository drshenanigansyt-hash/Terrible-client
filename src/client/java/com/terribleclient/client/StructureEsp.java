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

import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.fabricmc.loader.api.FabricLoader;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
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
	private static Sweep pending;
	private static final long SCAN_NANOS = 1_500_000L;
	private static final int CHUNKS_PER_SLICE = 128;
	private record Candidate(String rule, BlockPos anchor, AABB box) {}

	// No level, chunk or section references survive between ticks.
	private static final class Sweep {
		final Map<Rule, List<BlockPos>> byRule = new HashMap<>();
		final Map<Block, Rule> active = new HashMap<>(blockToRule);
		final int centerX, centerZ;
		int cursor;
		final ArrayDeque<Candidate> checks = new ArrayDeque<>();
		final List<Match> matches = new ArrayList<>();
		final int radius = (int) Math.ceil(range);

		Sweep(BlockPos center) {
			centerX = center.getX() >> 4;
			centerZ = center.getZ() >> 4;
		}
	}
	private static int plannedRadius = -1;
	private static final List<int[]> offsets = new ArrayList<>();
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
	public static boolean showTrailRuins = true;
	public static boolean showOceanRuins = true;
	public static boolean showIgloo = true;
	public static boolean showPillagerOutpost = true;
	public static boolean showJungleTemple = true;
	public static boolean showDesertWell = true;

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
		showTrailRuins = parseBool(p, "structure.trailRuins", true);
		showOceanRuins = parseBool(p, "structure.oceanRuins", true);
		showIgloo = parseBool(p, "structure.igloo", showIgloo);
		showPillagerOutpost = parseBool(p, "structure.pillagerOutpost", showPillagerOutpost);
		showJungleTemple = parseBool(p, "structure.jungleTemple", showJungleTemple);
		showDesertWell = parseBool(p, "structure.desertWell", showDesertWell);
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
		p.setProperty("structure.trailRuins", Boolean.toString(showTrailRuins));
		p.setProperty("structure.oceanRuins", Boolean.toString(showOceanRuins));
		p.setProperty("structure.igloo", Boolean.toString(showIgloo));
		p.setProperty("structure.pillagerOutpost", Boolean.toString(showPillagerOutpost));
		p.setProperty("structure.jungleTemple", Boolean.toString(showJungleTemple));
		p.setProperty("structure.desertWell", Boolean.toString(showDesertWell));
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
			pending = null;
		}
	}

	public static void disableForSession() {
		enabled = false;
		pending = null;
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
			case "Archaeology" -> showDesertWell || (showRuins && (showTrailRuins || showOceanRuins));
			case "Trail Ruins" -> showRuins && showTrailRuins;
			case "Ocean Ruins" -> showRuins && showOceanRuins;
			case "Igloo" -> showIgloo;
			case "Pillager Outpost" -> showPillagerOutpost;
			case "Jungle Temple" -> showJungleTemple;
			case "Desert Well" -> showDesertWell;
			default -> false;
		};
	}

	private static void ensureRules() {
		if (rules != null) {
			return;
		}
		List<Rule> list = new ArrayList<>();
		addRule(list, "Ancient City", 8, "reinforced_deepslate");
		addRule(list, "Trial Chambers", 1, "trial_spawner", "vault");
		addRule(list, "Bastion Remnant", 1, "gilded_blackstone");
		addRule(list, "End City", 8, "purpur_pillar", "purpur_stairs");
		addRule(list, "Nether Fortress", 6, "nether_brick_fence");
		addRule(list, "Ocean Monument", 8, "prismarine_bricks", "dark_prismarine");
		addRule(list, "Desert Pyramid", 1, "blue_terracotta");
		addRule(list, "Stronghold", 8, "end_portal_frame");
		addRule(list, "Woodland Mansion", 48, "dark_oak_planks");
		addRule(list, "Ruined Portal", 4, "obsidian", "crying_obsidian");
		addRule(list, "Village", 1, "bell");
		// Shared archaeology anchors are classified once, never shown as generic ruins.
		addRule(list, "Archaeology", 1, "suspicious_sand", "suspicious_gravel");
		addRule(list, "Igloo", 2, "red_bed");
		addRule(list, "Pillager Outpost", 2, "white_wall_banner");
		addRule(list, "Jungle Temple", 2, "tripwire_hook");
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

	/** Counts near one actual anchor, never the whole bounding box of a long chain. */
	private static final class Palette {
		final Object2IntOpenHashMap<Block> counts = new Object2IntOpenHashMap<>();
		boolean hasBed;

		int n(Block block) {
			return counts.getInt(block);
		}

		void add(Block block) {
			if (counts.addTo(block, 1) == 0 && block.defaultBlockState().is(BlockTags.BEDS)) {
				hasBed = true;
			}
		}

		boolean outpost() {
			return n(Blocks.WHITE_WALL_BANNER) >= 2 && n(Blocks.DARK_OAK_FENCE) >= 6
					&& n(Blocks.DARK_OAK_LOG) >= 8 && n(Blocks.BIRCH_PLANKS) >= 12;
		}

		// Shared anchors need a specific setting, even when only one toggle is enabled.
		String archaeology() {
			if (n(Blocks.SUSPICIOUS_GRAVEL) > 0 && n(Blocks.MUD_BRICKS) >= 4
					&& n(Blocks.GRAVEL) >= 5 && n(Blocks.BRICKS) + n(Blocks.PACKED_MUD)
					+ n(Blocks.RED_TERRACOTTA) + n(Blocks.WHITE_TERRACOTTA) + n(Blocks.MUD_BRICK_STAIRS) >= 2) {
				return "Trail Ruins";
			}
			int water = n(Blocks.WATER);
			if (n(Blocks.SUSPICIOUS_SAND) > 0 && n(Blocks.SANDSTONE) >= 20
					&& n(Blocks.SANDSTONE_SLAB) >= 6 && water >= 4 && water <= 20) {
				return "Desert Well";
			}
			int stone = n(Blocks.STONE_BRICKS) + n(Blocks.MOSSY_STONE_BRICKS) + n(Blocks.CRACKED_STONE_BRICKS);
			if (water >= 64 && ((n(Blocks.SUSPICIOUS_GRAVEL) > 0 && stone >= 6 && n(Blocks.GRAVEL) >= 4)
					|| (n(Blocks.SUSPICIOUS_SAND) > 0 && n(Blocks.CUT_SANDSTONE) >= 5
					&& n(Blocks.CHISELED_SANDSTONE) + n(Blocks.POLISHED_GRANITE) + n(Blocks.SEA_LANTERN) > 0))) {
				return "Ocean Ruins";
			}
			return null;
		}

		String classify(String name) {
			if (name.equals("Archaeology")) return archaeology();
			boolean matches = switch (name) {
				case "Ancient City" -> n(Blocks.REINFORCED_DEEPSLATE) >= 8
						&& n(Blocks.DEEPSLATE_BRICKS) + n(Blocks.DEEPSLATE_TILES) >= 12;
				case "Trial Chambers" -> n(Blocks.TUFF_BRICKS) >= 12
						&& n(Blocks.POLISHED_TUFF) + n(Blocks.CHISELED_TUFF_BRICKS) >= 3;
				case "Bastion Remnant" -> n(Blocks.POLISHED_BLACKSTONE_BRICKS) >= 16
						&& n(Blocks.BLACKSTONE) + n(Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS) >= 8;
				case "End City" -> n(Blocks.PURPUR_BLOCK) >= 16 && n(Blocks.PURPUR_PILLAR) >= 3
						&& n(Blocks.PURPUR_STAIRS) + n(Blocks.END_STONE_BRICKS) >= 6;
				case "Nether Fortress" -> n(Blocks.NETHER_BRICKS) >= 64 && n(Blocks.NETHER_BRICK_FENCE) >= 6;
				case "Ocean Monument" -> n(Blocks.PRISMARINE_BRICKS) >= 32 && n(Blocks.PRISMARINE) >= 12
						&& n(Blocks.DARK_PRISMARINE) + n(Blocks.SEA_LANTERN) >= 2 && n(Blocks.WATER) >= 32;
				case "Desert Pyramid" -> n(Blocks.ORANGE_TERRACOTTA) >= 6 && n(Blocks.SANDSTONE) >= 40
						&& n(Blocks.TNT) + n(Blocks.CHISELED_SANDSTONE) >= 2;
				case "Stronghold" -> n(Blocks.END_PORTAL_FRAME) >= 8 && n(Blocks.IRON_BARS) >= 4
						&& n(Blocks.STONE_BRICKS) + n(Blocks.MOSSY_STONE_BRICKS) >= 16;
				case "Woodland Mansion" -> n(Blocks.DARK_OAK_PLANKS) >= 48 && n(Blocks.DARK_OAK_LOG) >= 10
						&& n(Blocks.GLASS_PANE) >= 8 && n(Blocks.COBBLESTONE) >= 8
						&& n(Blocks.BIRCH_PLANKS) >= 12 && !outpost();
				case "Ruined Portal" -> n(Blocks.OBSIDIAN) + n(Blocks.CRYING_OBSIDIAN) >= 4
						&& n(Blocks.NETHERRACK) >= 8 && n(Blocks.MAGMA_BLOCK) + n(Blocks.CHEST) > 0
						&& n(Blocks.STONE_BRICKS) + n(Blocks.STONE_BRICK_SLAB)
						+ n(Blocks.POLISHED_BLACKSTONE_BRICKS) + n(Blocks.POLISHED_BLACKSTONE_BRICK_SLAB) >= 4;
				case "Village" -> (hasBed || n(Blocks.HAY_BLOCK) >= 3 || n(Blocks.COMPOSTER) > 0)
						&& (n(Blocks.DIRT_PATH) >= 6 || n(Blocks.FARMLAND) >= 4 || n(Blocks.HAY_BLOCK) >= 4);
				case "Igloo" -> n(Blocks.SNOW_BLOCK) >= 24 && n(Blocks.ICE) >= 1
						&& n(Blocks.WHITE_CARPET) >= 3 && n(Blocks.FURNACE) > 0 && n(Blocks.CRAFTING_TABLE) > 0;
				case "Pillager Outpost" -> outpost();
				case "Jungle Temple" -> n(Blocks.MOSSY_COBBLESTONE) >= 30 && n(Blocks.TRIPWIRE_HOOK) >= 2
						&& n(Blocks.DISPENSER) > 0 && n(Blocks.STICKY_PISTON) >= 2;
				default -> false;
			};
			return matches ? name : null;
		}
	}

	/** Temple traps contain enough redstone to trip the base threshold by themselves. */
	static boolean jungleTrapAt(Level level, BlockPos hook) {
		return nearby(level, hook, 10).classify("Jungle Temple") != null;
	}

	private static Palette nearby(Level level, BlockPos center, int radius) {
		Palette p = new Palette();
		int x0 = center.getX() - radius, x1 = center.getX() + radius;
		int z0 = center.getZ() - radius, z1 = center.getZ() + radius;
		for (int cx = x0 >> 4; cx <= x1 >> 4; cx++) {
			for (int cz = z0 >> 4; cz <= z1 >> 4; cz++) {
				if (!(level.getChunk(cx, cz, ChunkStatus.FULL, false) instanceof LevelChunk chunk)) continue;
				LevelChunkSection[] sections = chunk.getSections();
				for (int y = center.getY() - 8; y <= center.getY() + 8; y++) {
					int index = level.getSectionIndex(y);
					if (index < 0 || index >= sections.length || sections[index].hasOnlyAir()) continue;
					for (int z = Math.max(z0, cz << 4); z <= Math.min(z1, (cz << 4) + 15); z++) {
						for (int x = Math.max(x0, cx << 4); x <= Math.min(x1, (cx << 4) + 15); x++) {
							var state = sections[index].getBlockState(x & 15, y & 15, z & 15);
							if (!state.isAir()) p.add(state.getBlock());
						}
					}
				}
			}
		}
		return p;
	}

	public static void tick(Minecraft mc) {
		if (!enabled || mc.level == null || mc.player == null) {
			lastLevel = null;
			if (!found.isEmpty()) {
				found.clear();
			}
			scanTick = 0;
			pending = null;
			return;
		}
		if (mc.level != lastLevel) {
			lastLevel = mc.level;
			found.clear();
			scanTick = 0;
			pending = null;
		}
		ensureRules();
		if (rules.isEmpty()) {
			return;
		}
		if (plannedRadius != (int) Math.ceil(range) || (pending != null
				&& (Math.abs(mc.player.chunkPosition().x - pending.centerX) > pending.radius
				|| Math.abs(mc.player.chunkPosition().z - pending.centerZ) > pending.radius))) {
			pending = null;
			scanTick = 0;
			found.clear();
		}
		if (scanTick > 0) scanTick--;
		if (pending == null && scanTick > 0) return;
		scan(mc);
	}

	private static Sweep startSweep(Minecraft mc) {
		Sweep work = new Sweep(mc.player.blockPosition());
		Map<Block, Rule> active = work.active;
		active.values().removeIf(rule -> !ruleEnabled(rule.name())
				|| (mc.level.dimension() == Level.END && rule.name().equals("Ruined Portal")));
		if (plannedRadius == work.radius) return work;
		// Only the radius changes this order. Reuse it as the player moves.
		plannedRadius = work.radius;
		offsets.clear();
		for (int dx = -plannedRadius; dx <= plannedRadius; dx++) {
			for (int dz = -plannedRadius; dz <= plannedRadius; dz++) {
				if (dx * dx + dz * dz <= plannedRadius * plannedRadius) {
					offsets.add(new int[] {dx, dz});
				}
			}
		}
		offsets.sort(Comparator.comparingInt(c -> c[0] * c[0] + c[1] * c[1]));
		return work;
	}

	/** Keep the last complete result visible while processing the next one.
	 * Yield between chunks, rules and context checks, all on the client thread. */
	private static void scan(Minecraft mc) {
		long deadline = System.nanoTime() + SCAN_NANOS;
		if (pending == null) {
			pending = startSweep(mc);
			scanTick = 40;
		}
		Sweep work = pending;
		int remaining = CHUNKS_PER_SLICE;
		do {
			if (work.cursor < offsets.size() && !work.active.isEmpty()) {
				scanChunk(mc, work, offsets.get(work.cursor++));
				if (--remaining == 0) return;
			} else if (!work.checks.isEmpty()) {
				Candidate next = work.checks.removeFirst();
				int radius = next.rule().equals("Village") ? 16 : 10;
				String kind = nearby(mc.level, next.anchor(), radius).classify(next.rule());
				if (kind != null && ruleEnabled(kind)) {
					int distance = (int) Math.round(mc.player.position().distanceTo(next.box().getCenter()));
					work.matches.add(new Match(kind, next.box(), distance));
				}
			} else if (!work.byRule.isEmpty()) {
				Rule rule = work.byRule.keySet().iterator().next();
				cluster(rule, work.byRule.remove(rule), work.checks);
			} else {
				work.matches.sort(Comparator.comparingInt(Match::distance));
				found.clear();
				found.addAll(work.matches.subList(0, Math.min(MAX_DISPLAYED, work.matches.size())));
				pending = null;
				return;
			}
		} while (System.nanoTime() < deadline);
	}

	private static void scanChunk(Minecraft mc, Sweep work, int[] coords) {
		Map<Block, Rule> active = work.active;
		int cx = work.centerX + coords[0];
		int cz = work.centerZ + coords[1];
		if (!(mc.level.getChunk(cx, cz, ChunkStatus.FULL, false) instanceof LevelChunk chunk)) {
			return;
		}
		int baseX = cx << 4;
		int baseZ = cz << 4;
		LevelChunkSection[] sections = chunk.getSections();
		for (int i = 0; i < sections.length; i++) {
			LevelChunkSection section = sections[i];
			if (section == null || section.hasOnlyAir()) {
				continue;
			}
			if (!section.maybeHas(state -> active.containsKey(state.getBlock()))) {
				continue;
			}
			int minY = mc.level.getSectionYFromSectionIndex(i) << 4;
			for (int y = 0; y < 16; y++) {
				for (int z = 0; z < 16; z++) {
					for (int x = 0; x < 16; x++) {
						Block block = section.getBlockState(x, y, z).getBlock();
						Rule rule = active.get(block);
						if (rule == null) {
							continue;
						}
						List<BlockPos> list = work.byRule.computeIfAbsent(rule, k -> new ArrayList<>());
						list.add(new BlockPos(baseX + x, minY + y, baseZ + z));
						if (list.size() == MAX_PER_RULE) {
							for (Block b : rule.blocks()) active.remove(b);
						}
					}
				}
			}
		}
	}

	private static void cluster(Rule rule, List<BlockPos> positions, ArrayDeque<Candidate> checks) {
		if (positions.size() < rule.minBlocks()) return;
		Map<Cell, List<Integer>> grid = new HashMap<>();
		for (int i = 0; i < positions.size(); i++) {
			BlockPos pos = positions.get(i);
			Cell cell = new Cell(Math.floorDiv(pos.getX(), 16),
					Math.floorDiv(pos.getY(), 16), Math.floorDiv(pos.getZ(), 16));
			grid.computeIfAbsent(cell, k -> new ArrayList<>()).add(i);
		}
		boolean[] visited = new boolean[positions.size()];
		int unvisited = positions.size();
		for (int i = 0; i < positions.size(); i++) {
			if (visited[i]) {
				continue;
			}
			List<Integer> comp = new ArrayList<>();
			ArrayDeque<Integer> queue = new ArrayDeque<>();
			visited[i] = true;
			unvisited--;
			queue.add(i);
			while (!queue.isEmpty()) {
				int cur = queue.poll();
				comp.add(cur);
				if (unvisited == 0) continue;
				BlockPos curPos = positions.get(cur);
				int gx = Math.floorDiv(curPos.getX(), 16);
				int gy = Math.floorDiv(curPos.getY(), 16);
				int gz = Math.floorDiv(curPos.getZ(), 16);
				// Cell offsets of 3 or more are at least 33 blocks apart.
				for (int dx = -2; dx <= 2; dx++) {
					for (int dy = -2; dy <= 2; dy++) {
						for (int dz = -2; dz <= 2; dz++) {
							for (int next : grid.getOrDefault(new Cell(gx + dx, gy + dy, gz + dz), List.of())) {
								if (!visited[next]
										&& positions.get(next).distSqr(curPos) <= CLUSTER_RADIUS_SQ) {
									visited[next] = true;
									queue.add(next);
									unvisited--;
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
			Vec3 middle = union.getCenter();
			BlockPos anchor = positions.get(comp.getFirst());
			for (int index : comp) {
				BlockPos candidate = positions.get(index);
				if (candidate.distToCenterSqr(middle) < anchor.distToCenterSqr(middle)) anchor = candidate;
			}
			checks.add(new Candidate(rule.name(), anchor, union.inflate(0.5)));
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
