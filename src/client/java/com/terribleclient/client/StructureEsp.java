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

import org.joml.Quaternionf;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.fabricmc.loader.api.FabricLoader;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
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

	private static final int MAX_MATCHES = 2048;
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
	public static double range = 8.0; // chunk radius
	public static int color = 0xFF6CE6;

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
		range = sanitizeRange(parseDouble(p, "structure.range", range), 8.0, 2.0, 24.0);
		color = parseInt(p, "structure.color", color) & 0xFFFFFF;
	}

	public static void save() {
		Properties p = new Properties();
		p.setProperty("structure.enabled", Boolean.toString(enabled));
		p.setProperty("structure.boxes", Boolean.toString(boxes));
		p.setProperty("structure.tracers", Boolean.toString(tracers));
		p.setProperty("structure.names", Boolean.toString(names));
		p.setProperty("structure.throughWalls", Boolean.toString(throughWalls));
		p.setProperty("structure.range", Double.toString(range));
		p.setProperty("structure.color", Integer.toString(color));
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
		int total = 0;
		scan:
		for (int cx = pcx - chunkR; cx <= pcx + chunkR; cx++) {
			for (int cz = pcz - chunkR; cz <= pcz + chunkR; cz++) {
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
					if (!section.maybeHas(state -> blockToRule.containsKey(state.getBlock()))) {
						continue;
					}
					int minY = mc.level.getSectionYFromSectionIndex(i) << 4;
					for (int y = 0; y < 16; y++) {
						for (int z = 0; z < 16; z++) {
							for (int x = 0; x < 16; x++) {
								Rule rule = blockToRule.get(section.getBlockState(x, y, z).getBlock());
								if (rule == null) {
									continue;
								}
								byRule.computeIfAbsent(rule, k -> new ArrayList<>())
										.add(new BlockPos(baseX + x, minY + y, baseZ + z));
								if (++total >= MAX_MATCHES) {
									break scan;
								}
							}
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
			drawBillboardText(mc, pose, source, match.name() + " (" + match.distance() + "m)",
					cx, box.maxY + 0.4, cz);
		}
	}

	private static void drawBillboardText(Minecraft mc, PoseStack pose, MultiBufferSource source,
										  String text, double x, double y, double z) {
		pose.pushPose();
		pose.translate(x, y, z);
		pose.mulPose(mc.gameRenderer.getMainCamera().rotation().conjugate(new Quaternionf()));
		pose.last().pose().scale(-0.04f, -0.04f, 0.04f);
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
