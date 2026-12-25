package com.terribleclient.client;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.fabricmc.loader.api.FabricLoader;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import com.terribleclient.TerribleClient;

/**
 * Block ESP: lets the player pick any block in the registry and draws boxes
 * (optionally tracers) around instances in already-loaded chunks. Purely local
 * rendering of chunks the server already sent; no packets are sent.
 */
public final class BlockEsp {
	private BlockEsp() {
	}

	public record BlockEntry(Identifier id, Block block, String displayName) {
	}

	/** A chunk section, its minimum corner and squared distance to the player. */
	private record Section(LevelChunkSection blocks, int x, int y, int z, double distSq) {
	}

	private static final int MAX_POSITIONS = 2048;

	private static final LinkedHashSet<Identifier> selectedIds = new LinkedHashSet<>();
	private static final Set<Block> selectedBlocks = new HashSet<>();
	private static boolean selectedDirty = true;
	private static final List<BlockPos> found = new ArrayList<>();

	private static boolean enabled = false;
	private static boolean throughWalls = true;
	private static boolean tracers = true;
	private static double range = 96.0;
	private static int color = 0x46E646;

	private static int scanTick;
	private static BlockPos lastPlayerPos;
	private static Object lastLevel;
	private static List<BlockEntry> allBlocksCache;

	// ---- Config ----

	private static Path configFile() {
		return FabricLoader.getInstance().getConfigDir().resolve("terribleclient-blockesp.properties");
	}

	public static void load() {
		Path f = configFile();
		if (!Files.exists(f)) {
			selectedDirty = true;
			return;
		}
		Properties p = new Properties();
		try (InputStream in = Files.newInputStream(f)) {
			p.load(in);
		} catch (IOException e) {
			TerribleClient.LOGGER.warn("Could not load Block ESP settings", e);
			return;
		}
		enabled = parseBool(p, "blockEsp.enabled", enabled);
		throughWalls = parseBool(p, "blockEsp.throughWalls", throughWalls);
		tracers = parseBool(p, "blockEsp.tracers", tracers);
		int version = parseInt(p, "blockEsp.version", 1);
		range = sanitizeRange(parseDouble(p, "blockEsp.range", range), 96.0, 8.0, 256.0);
		if (version < 2) {
			range = Math.max(range, 96.0);
		}
		color = parseInt(p, "blockEsp.color", color) & 0xFFFFFF;
		selectedIds.clear();
		String raw = p.getProperty("blockEsp.blocks", "");
		for (String part : raw.split(",")) {
			String s = part.trim();
			if (s.isEmpty()) {
				continue;
			}
			Identifier id = Identifier.tryParse(s);
			if (id != null) {
				selectedIds.add(id);
			}
		}
		selectedDirty = true;
	}

	public static void save() {
		Properties p = new Properties();
		p.setProperty("blockEsp.enabled", Boolean.toString(enabled));
		p.setProperty("blockEsp.throughWalls", Boolean.toString(throughWalls));
		p.setProperty("blockEsp.tracers", Boolean.toString(tracers));
		p.setProperty("blockEsp.range", Double.toString(range));
		p.setProperty("blockEsp.version", "2");
		p.setProperty("blockEsp.color", Integer.toString(color));
		StringBuilder sb = new StringBuilder();
		for (Identifier id : selectedIds) {
			if (sb.length() > 0) {
				sb.append(',');
			}
			sb.append(id);
		}
		p.setProperty("blockEsp.blocks", sb.toString());
		try (OutputStream out = Files.newOutputStream(configFile())) {
			p.store(out, "TerribleClient Block ESP settings");
		} catch (IOException e) {
			TerribleClient.LOGGER.warn("Could not save Block ESP settings", e);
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

	// ---- State ----

	public static boolean isEnabled() {
		return enabled;
	}

	public static void setEnabled(boolean value) {
		enabled = value;
		if (!value) {
			found.clear();
			scanTick = 0;
			lastPlayerPos = null;
		}
	}

	public static void disableForSession() {
		enabled = false;
		found.clear();
	}

	public static boolean isThroughWalls() {
		return throughWalls;
	}

	public static void setThroughWalls(boolean value) {
		throughWalls = value;
	}

	public static boolean hasTracers() {
		return tracers;
	}

	public static void setTracers(boolean value) {
		tracers = value;
	}

	public static double getRange() {
		return range;
	}

	public static void setRange(double value) {
		double next = sanitizeRange(value, 96.0, 8.0, 256.0);
		if (next != range) {
			range = next;
			rescanSoon();
		}
	}

	public static int getColor() {
		return color;
	}

	public static void setColor(int value) {
		color = value & 0xFFFFFF;
	}

	public static int selectedCount() {
		return selectedIds.size();
	}

	public static boolean isSelected(Block block) {
		Identifier id = BuiltInRegistries.BLOCK.getKey(block);
		return id != null && selectedIds.contains(id);
	}

	public static void toggleBlock(Block block) {
		Identifier id = BuiltInRegistries.BLOCK.getKey(block);
		if (id == null) {
			return;
		}
		if (!selectedIds.remove(id)) {
			selectedIds.add(id);
		}
		selectedDirty = true;
		rescanSoon();
	}

	public static void clearSelection() {
		if (!selectedIds.isEmpty()) {
			selectedIds.clear();
			selectedDirty = true;
			rescanSoon();
		}
	}

	private static void rescanSoon() {
		found.clear();
		scanTick = 0;
		lastPlayerPos = null;
	}

	// ---- Registry ----

	public static List<BlockEntry> allBlocks() {
		if (allBlocksCache == null) {
			List<BlockEntry> list = new ArrayList<>();
			BuiltInRegistries.BLOCK.stream().forEach(block -> {
				if (block.defaultBlockState().isAir()) {
					return;
				}
				Identifier id = BuiltInRegistries.BLOCK.getKey(block);
				if (id == null) {
					return;
				}
				list.add(new BlockEntry(id, block, block.getName().getString()));
			});
			list.sort(Comparator.comparing(BlockEntry::displayName, String.CASE_INSENSITIVE_ORDER)
					.thenComparing(e -> e.id().toString()));
			allBlocksCache = List.copyOf(list);
		}
		return allBlocksCache;
	}

	private static void rebuildSelectedIfNeeded() {
		if (!selectedDirty) {
			return;
		}
		selectedDirty = false;
		selectedBlocks.clear();
		for (Identifier id : selectedIds) {
			if (!BuiltInRegistries.BLOCK.containsKey(id)) {
				continue;
			}
			Block block = BuiltInRegistries.BLOCK.getValue(id);
			if (block != null && block != Blocks.AIR) {
				selectedBlocks.add(block);
			}
		}
	}

	// ---- Scanning ----

	public static void tick(Minecraft mc) {
		if (!enabled) {
			if (!found.isEmpty()) {
				found.clear();
			}
			scanTick = 0;
			lastPlayerPos = null;
			return;
		}
		if (mc.level == null || mc.player == null) {
			return;
		}
		if (mc.level != lastLevel) {
			lastLevel = mc.level;
			rescanSoon();
		}
		rebuildSelectedIfNeeded();
		if (selectedBlocks.isEmpty()) {
			if (!found.isEmpty()) {
				found.clear();
			}
			return;
		}
		BlockPos ppos = mc.player.blockPosition();
		boolean moved = lastPlayerPos == null || distSqr(ppos, lastPlayerPos) >= 16;
		scanTick++;
		if (moved) {
			if (scanTick < 4) {
				return;
			}
		} else if (scanTick < 20) {
			return;
		}
		scanTick = 0;
		lastPlayerPos = ppos.immutable();
		scan(mc, ppos);
	}

	private static int distSqr(BlockPos a, BlockPos b) {
		int dx = a.getX() - b.getX();
		int dy = a.getY() - b.getY();
		int dz = a.getZ() - b.getZ();
		return dx * dx + dy * dy + dz * dz;
	}

	private static void scan(Minecraft mc, BlockPos center) {
		found.clear();
		int chunkR = (int) Math.ceil(range / 16.0);
		int pcx = center.getX() >> 4;
		int pcz = center.getZ() >> 4;
		Vec3 feet = mc.player.position();
		List<Section> sections = new ArrayList<>();
		for (int cx = pcx - chunkR; cx <= pcx + chunkR; cx++) {
			for (int cz = pcz - chunkR; cz <= pcz + chunkR; cz++) {
				if (!(mc.level.getChunk(cx, cz, ChunkStatus.FULL, false) instanceof LevelChunk chunk)) {
					continue;
				}
				LevelChunkSection[] all = chunk.getSections();
				for (int i = 0; i < all.length; i++) {
					if (all[i] == null || all[i].hasOnlyAir()) {
						continue;
					}
					int x = cx << 4;
					int y = mc.level.getSectionYFromSectionIndex(i) << 4;
					int z = cz << 4;
					double hdx = feet.x < x ? x - feet.x : (feet.x > x + 16 ? feet.x - (x + 16) : 0.0);
					double hdz = feet.z < z ? z - feet.z : (feet.z > z + 16 ? feet.z - (z + 16) : 0.0);
					double distSq = hdx * hdx + hdz * hdz;
					if (distSq <= range * range) {
						sections.add(new Section(all[i], x, y, z, distSq));
					}
				}
			}
		}
		// Nearest first, so common blocks fill the limit around the player
		sections.sort(Comparator.comparingDouble(Section::distSq));
		for (Section s : sections) {
			if (found.size() >= MAX_POSITIONS) {
				return;
			}
			if (s.blocks().maybeHas(state -> selectedBlocks.contains(state.getBlock()))) {
				scanSection(s, feet);
			}
		}
	}

	private static void scanSection(Section s, Vec3 feet) {
		for (int y = 0; y < 16; y++) {
			for (int z = 0; z < 16; z++) {
				for (int x = 0; x < 16; x++) {
					if (!selectedBlocks.contains(s.blocks().getBlockState(x, y, z).getBlock())) {
						continue;
					}
					BlockPos pos = new BlockPos(s.x() + x, s.y() + y, s.z() + z);
					double dx = s.x() + x + 0.5 - feet.x;
					double dz = s.z() + z + 0.5 - feet.z;
					if (dx * dx + dz * dz <= range * range) {
						found.add(pos);
						if (found.size() >= MAX_POSITIONS) {
							return;
						}
					}
				}
			}
		}
	}

	// ---- Rendering ----

	public static void renderLines(VertexConsumer buf, PoseStack pose) {
		if (found.isEmpty()) {
			return;
		}
		int r = (color >> 16) & 0xFF;
		int g = (color >> 8) & 0xFF;
		int b = color & 0xFF;
		Vec3 from = TerribleClientClient.tracerStart();
		for (BlockPos pos : found) {
			drawBox(buf, pose, new AABB(pos), r, g, b, 255, 2.0f);
			if (tracers) {
				line(buf, pose, from.x, from.y, from.z,
						pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, r, g, b, 75, 1.0f);
			}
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
