package com.terribleclient.client;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Finds likely player bases in already-loaded chunks. Each chunk is searched for clues
 * (storage, player-made blocks, dug tunnels), nearby clues are joined into sites, and a
 * site is shown once its score is high enough. Purely local; sends no packets.
 */
public final class BaseFinder {
	private BaseFinder() {
	}

	private enum Group {
		STORAGE, PLAYER_MADE, TUNNEL, NATURAL
	}

	/**
	 * What a block says about a place. Points are per block, up to {@code cap} blocks per
	 * site. Common clues also generate naturally, so they count for little near a NATURAL one.
	 */
	private enum Clue {
		SHULKER("shulkers", Group.STORAGE, 8, 16, false),
		BEACON("beacon", Group.STORAGE, 12, 2, false),
		CONDUIT("conduit", Group.STORAGE, 10, 2, false),
		ENDER_CHEST("ender chest", Group.STORAGE, 2, 6, false),
		ENCHANTING("enchanting", Group.STORAGE, 5, 2, false),
		CRAFTER("crafters", Group.STORAGE, 4, 8, false),
		JUKEBOX("jukebox", Group.STORAGE, 4, 2, false),
		ANVIL("anvil", Group.STORAGE, 3, 3, false),
		HOPPER("hoppers", Group.STORAGE, 2, 16, true),
		BREWING("brewing", Group.STORAGE, 2, 4, true),
		CHEST("chests", Group.STORAGE, 1, 64, true),
		BARREL("barrels", Group.STORAGE, 0.5, 64, true),
		UTILITY("utility blocks", Group.STORAGE, 0.5, 16, true),
		WORKSTATION("workstations", Group.STORAGE, 1.5, 4, true),
		FARM("farming", Group.STORAGE, 0.5, 4, true),

		RESPAWN_ANCHOR("respawn anchor", Group.PLAYER_MADE, 5, 2, false),
		VALUABLE("valuable blocks", Group.PLAYER_MADE, 3, 8, false),
		MACHINE("redstone machines", Group.PLAYER_MADE, 2, 8, false),
		SCAFFOLDING("scaffolding", Group.PLAYER_MADE, 2, 4, false),
		POWERED_RAIL("powered rails", Group.PLAYER_MADE, 1, 8, false),
		PORTAL("nether portal", Group.PLAYER_MADE, 1, 6, false),
		CONCRETE("concrete", Group.PLAYER_MADE, 0.5, 16, false),
		REDSTONE("redstone", Group.PLAYER_MADE, 0.5, 24, true),
		RAIL("rails", Group.PLAYER_MADE, 0.25, 16, true),

		TUNNEL("straight passage", Group.TUNNEL, 4, 1, true),
		ROOM("walled room", Group.TUNNEL, 4, 1, true),

		NATURAL("natural structure", Group.NATURAL, 0, 1, false);

		final String label;
		final Group group;
		final double points;
		final int cap;
		final boolean common;

		Clue(String label, Group group, double points, int cap, boolean common) {
			this.label = label;
			this.group = group;
			this.points = points;
			this.cap = cap;
			this.common = common;
		}
	}

	/** All blocks of one clue in one chunk section. */
	private record Evidence(Clue clue, int count, AABB box, List<AABB> blocks) {}

	private record ScannedChunk(List<Evidence> evidence, long tick) {
	}

	private record Site(AABB box, List<AABB> blocks, int score, String reasons) {
	}

	private static final int CHUNKS_PER_TICK = 4;
	private static final int RESCAN_TICKS = 200;
	private static final int REBUILD_TICKS = 10;
	private static final int MAX_BLOCK_BOXES = 32;
	private static final double LINK_DISTANCE = 24;
	private static final double ALERT_SPACING = 64;
	private static final double COMMON_NEAR_NATURAL = 0.2;

	private static Map<Block, Clue> clues;
	private static final Long2ObjectOpenHashMap<ScannedChunk> scanned = new Long2ObjectOpenHashMap<>();
	private static final LevelChunk[] candidates = new LevelChunk[CHUNKS_PER_TICK];
	private static final long[] priorities = new long[CHUNKS_PER_TICK];
	private static final List<Site> sites = new ArrayList<>();
	private static final List<Vec3> alerted = new ArrayList<>();
	private static Object level;
	private static long tick;

	// ---- Updating ----

	static void tick(Minecraft mc) {
		if (mc.level != level) {
			level = mc.level;
			alerted.clear();
			clear();
		}
		if (!Settings.baseFinder || mc.level == null || mc.player == null) {
			clear();
			return;
		}
		tick++;
		scanChunks(mc);
		if (tick % REBUILD_TICKS == 0) {
			rebuildSites(mc.player.position());
			alertNewSites(mc.player.position());
		}
	}

	private static void clear() {
		java.util.Arrays.fill(candidates, null);
		scanned.clear();
		sites.clear();
	}

	/** Scans a few chunks per tick, nearest unseen ones first, then the ones scanned longest ago. */
	private static void scanChunks(Minecraft mc) {
		// Never look past the chunks the client actually has loaded.
		int radius = Math.min((int) Math.ceil(Settings.baseRange / 16.0),
				mc.options.getEffectiveRenderDistance() + 1);
		ChunkPos center = mc.player.chunkPosition();
		if (tick % REBUILD_TICKS == 0) {
			scanned.keySet().removeIf((long key) -> Math.abs(ChunkPos.getX(key) - center.x) > radius
					|| Math.abs(ChunkPos.getZ(key) - center.z) > radius
					|| mc.level.getChunk(ChunkPos.getX(key), ChunkPos.getZ(key), ChunkStatus.FULL, false) == null);
		}
		// Choose all four candidates in one pass. At 512m this avoids three more
		// walks of the 65x65 grid and boxing a Long on every lookup.
		java.util.Arrays.fill(priorities, Long.MAX_VALUE);
		for (int dx = -radius; dx <= radius; dx++) {
			for (int dz = -radius; dz <= radius; dz++) {
				int x = center.x + dx, z = center.z + dz;
				ScannedChunk old = scanned.get(ChunkPos.asLong(x, z));
				if (old != null && tick - old.tick() < RESCAN_TICKS) continue;
				long order = old == null ? dx * dx + dz * dz : 1_000_000L + old.tick();
				int slot = CHUNKS_PER_TICK - 1;
				if (order >= priorities[slot]
						|| !(mc.level.getChunk(x, z, ChunkStatus.FULL, false) instanceof LevelChunk chunk)) continue;
				while (slot > 0 && order < priorities[slot - 1]) {
					priorities[slot] = priorities[slot - 1];
					candidates[slot] = candidates[slot - 1];
					slot--;
				}
				priorities[slot] = order;
				candidates[slot] = chunk;
			}
		}
		for (int i = 0; i < CHUNKS_PER_TICK && priorities[i] != Long.MAX_VALUE; i++) {
			LevelChunk next = candidates[i];
			candidates[i] = null;
			scanned.put(next.getPos().toLong(), new ScannedChunk(scan(next), tick));
		}
	}

	private static List<Evidence> scan(LevelChunk chunk) {
		Map<Block, Clue> known = clues();
		List<Evidence> out = new ArrayList<>();
		LevelChunkSection[] sections = chunk.getSections();
		int baseX = chunk.getPos().getMinBlockX();
		int baseZ = chunk.getPos().getMinBlockZ();
		for (int i = 0; i < sections.length; i++) {
			LevelChunkSection section = sections[i];
			if (section.hasOnlyAir()) {
				continue;
			}
			int baseY = chunk.getSectionYFromSectionIndex(i) << 4;
			Map<Clue, List<AABB>> hits = new EnumMap<>(Clue.class);
			BlockPos hook = null;
			if (section.maybeHas(state -> known.containsKey(state.getBlock()))) {
				for (int y = 0; y < 16; y++) {
					for (int z = 0; z < 16; z++) {
						for (int x = 0; x < 16; x++) {
							Block block = section.getBlockState(x, y, z).getBlock();
							Clue clue = known.get(block);
							if (clue != null) {
								if (hook == null && block == Blocks.TRIPWIRE_HOOK) {
									hook = new BlockPos(baseX + x, baseY + y, baseZ + z);
								}
								hits.computeIfAbsent(clue, k -> new ArrayList<>())
										.add(new AABB(new BlockPos(baseX + x, baseY + y, baseZ + z)));
							}
						}
					}
				}
			}
			if (hook != null && !hits.containsKey(Clue.NATURAL) && StructureEsp.jungleTrapAt(chunk.getLevel(), hook)) {
				hits.put(Clue.NATURAL, List.of(new AABB(hook)));
			}
			// Geometry is corroboration only. No need to search every cave in empty terrain.
			if (Settings.baseTunnels && !hits.isEmpty() && !hits.containsKey(Clue.NATURAL)
					&& section.maybeHas(BlockState::isAir)) {
				addGeometry(chunk, section, baseX, baseY, baseZ, hits);
			}
			hits.forEach((clue, blocks) -> out.add(new Evidence(clue, blocks.size(), union(blocks),
					List.copyOf(blocks.subList(0, Math.min(blocks.size(), MAX_BLOCK_BOXES))))));
		}
		return out;
	}

	private static final int GEO_LAYERS = 20;

	/**
	 * One 7+ block walled corridor or walled 4x4 flat room per section.
	 * Layer states are cached once per call so 512m geometry checks stay cheap.
	 * Row masks allow a feature to start anywhere, without retesting each window.
	 */
	private static void addGeometry(LevelChunk chunk, LevelChunkSection section,
									int bx, int by, int bz, Map<Clue, List<AABB>> hits) {
		boolean[][] open = new boolean[GEO_LAYERS][256];
		boolean[][] solid = new boolean[GEO_LAYERS][256];
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int layer = 0; layer < GEO_LAYERS; layer++) {
			int ly = layer - 1;
			for (int z = 0; z < 16; z++) {
				for (int x = 0; x < 16; x++) {
					BlockState state;
					if (ly >= 0 && ly < 16) {
						state = section.getBlockState(x, ly, z);
					} else {
						state = chunk.getBlockState(pos.set(bx + x, by + ly, bz + z));
					}
					int idx = x | (z << 4);
					solid[layer][idx] = state.isSolidRender();
					open[layer][idx] = !state.blocksMotion() && state.getFluidState().isEmpty();
				}
			}
		}
		int[] floors = new int[16];
		int[] halls = new int[16];
		int[] columns = new int[16];
		for (int ly = 0; ly < 16; ly++) {
			java.util.Arrays.fill(columns, 0);
			for (int z = 0; z < 16; z++) {
				int floor = 0, hall = 0;
				for (int x = 0; x < 16; x++) {
					int idx = x | (z << 4);
					if (!solid[ly][idx] || !open[ly + 1][idx] || !open[ly + 2][idx]) {
						continue;
					}
					boolean ceil2 = solid[ly + 3][idx];
					if (ceil2 || (open[ly + 3][idx] && solid[ly + 4][idx])) {
						floor |= 1 << x;
					}
					if (ceil2) {
						if (z > 0 && z < 15) {
							int a = x | ((z - 1) << 4);
							int b = x | ((z + 1) << 4);
							if (wallAt(solid, ly, a) && wallAt(solid, ly, b)) {
								hall |= 1 << x;
							}
						}
						if (x > 0 && x < 15) {
							int a = (x - 1) | (z << 4);
							int b = (x + 1) | (z << 4);
							if (wallAt(solid, ly, a) && wallAt(solid, ly, b)) {
								columns[x] |= 1 << z;
							}
						}
					}
				}
				halls[z] = hall;
				floors[z] = floor;
			}
			AABB room = findRoom(floors, open, ly, bx, by, bz);
			if (room != null) {
				hits.put(Clue.ROOM, List.of(room));
				return;
			}
			for (int i = 0; i < 16; i++) {
				int x = runStart(halls[i], 7);
				int z = runStart(columns[i], 7);
				if (x <= 9) {
					hits.put(Clue.TUNNEL, List.of(new AABB(
							bx + x, by + ly, bz + i, bx + x + 7, by + ly + 2, bz + i + 1)));
					return;
				}
				if (z <= 9) {
					hits.put(Clue.TUNNEL, List.of(new AABB(
							bx + i, by + ly, bz + z, bx + i + 1, by + ly + 2, bz + z + 7)));
					return;
				}
			}
		}
	}

	private static boolean wallAt(boolean[][] solid, int ly, int idx) {
		return solid[ly + 1][idx] && solid[ly + 2][idx];
	}

	/**
	 * Finds one connected flat-floored room at least 4x4 blocks across whose outer
	 * boundary is mostly closed (walls, furniture or doors). Natural cave floors
	 * usually open onto air on several sides, so they fail the 80% closure check.
	 */
	private static AABB findRoom(int[] floors, boolean[][] open,
								 int ly, int bx, int by, int bz) {
		boolean[] flat = new boolean[256];
		for (int z = 0; z < 16; z++) {
			int bits = floors[z];
			while (bits != 0) {
				int x = Integer.numberOfTrailingZeros(bits);
				flat[x | (z << 4)] = true;
				bits &= bits - 1;
			}
		}
		boolean[] seen = new boolean[256];
		int[] queue = new int[256];
		for (int start = 0; start < 256; start++) {
			if (!flat[start] || seen[start]) {
				continue;
			}
			int head = 0, tail = 0;
			queue[tail++] = start;
			seen[start] = true;
			int count = 0, minX = 15, maxX = 0, minZ = 15, maxZ = 0;
			while (head < tail) {
				int cur = queue[head++];
				int cx = cur & 15;
				int cz = cur >> 4;
				count++;
				if (cx < minX) minX = cx;
				if (cx > maxX) maxX = cx;
				if (cz < minZ) minZ = cz;
				if (cz > maxZ) maxZ = cz;
				if (cx > 0) {
					int n = cur - 1;
					if (flat[n] && !seen[n]) {
						seen[n] = true;
						queue[tail++] = n;
					}
				}
				if (cx < 15) {
					int n = cur + 1;
					if (flat[n] && !seen[n]) {
						seen[n] = true;
						queue[tail++] = n;
					}
				}
				if (cz > 0) {
					int n = cur - 16;
					if (flat[n] && !seen[n]) {
						seen[n] = true;
						queue[tail++] = n;
					}
				}
				if (cz < 15) {
					int n = cur + 16;
					if (flat[n] && !seen[n]) {
						seen[n] = true;
						queue[tail++] = n;
					}
				}
			}
			int width = maxX - minX + 1;
			int height = maxZ - minZ + 1;
			if (width < 4 || height < 4 || count < 16) {
				continue;
			}
			int boundary = 0, closed = 0;
			for (int i = 0; i < count; i++) {
				int cur = queue[i];
				int cx = cur & 15;
				int cz = cur >> 4;
				if (cx > 0 && !flat[cur - 1]) {
					boundary++;
					if (!open[ly + 1][cur - 1]) closed++;
				}
				if (cx < 15 && !flat[cur + 1]) {
					boundary++;
					if (!open[ly + 1][cur + 1]) closed++;
				}
				if (cz > 0 && !flat[cur - 16]) {
					boundary++;
					if (!open[ly + 1][cur - 16]) closed++;
				}
				if (cz < 15 && !flat[cur + 16]) {
					boundary++;
					if (!open[ly + 1][cur + 16]) closed++;
				}
			}
			if (boundary == 0 || closed * 100 < boundary * 80) {
				continue;
			}
			int center = ((minX + maxX) / 2) | (((minZ + maxZ) / 2) << 4);
			int heightBlocks = open[ly + 3][center] ? 3 : 2;
			return new AABB(bx + minX, by + ly, bz + minZ,
					bx + maxX + 1, by + ly + heightBlocks, bz + maxZ + 1);
		}
		return null;
	}

	private static int runStart(int bits, int length) {
		int starts = bits;
		for (int n = 1; n < length && starts != 0; n++) starts &= bits >>> n;
		return Integer.numberOfTrailingZeros(starts);
	}

	// ---- Scoring ----

	private static void rebuildSites(Vec3 player) {
		sites.clear();
		List<Evidence> pool = new ArrayList<>();
		// Horizontal-only range: a base deep underneath still counts when you're on the surface.
		double rangeSq = Settings.baseRange * Settings.baseRange;
		for (ScannedChunk chunk : scanned.values()) {
			for (Evidence e : chunk.evidence()) {
				boolean wanted = switch (e.clue().group) {
					case PLAYER_MADE -> Settings.basePlayerMade;
					case TUNNEL -> Settings.baseTunnels;
					default -> true;
				};
				if (!wanted) {
					continue;
				}
				Vec3 center = e.box().getCenter();
				double dx = center.x - player.x;
				double dz = center.z - player.z;
				if (dx * dx + dz * dz <= rangeSq) {
					pool.add(e);
				}
			}
		}
		while (!pool.isEmpty()) {
			List<Evidence> group = new ArrayList<>();
			ArrayDeque<Evidence> queue = new ArrayDeque<>();
			queue.add(pool.removeLast());
			while (!queue.isEmpty()) {
				Evidence current = queue.poll();
				group.add(current);
				Vec3 center = current.box().getCenter();
				pool.removeIf(other -> {
					boolean near = other.box().getCenter().distanceToSqr(center) <= LINK_DISTANCE * LINK_DISTANCE;
					if (near) {
						queue.add(other);
					}
					return near;
				});
			}
			Site site = score(group);
			if (site != null) {
				sites.add(site);
			}
		}
		sites.sort(Comparator.comparingInt(Site::score).reversed());
	}

	private static Site score(List<Evidence> group) {
		boolean natural = group.stream().anyMatch(e -> e.clue() == Clue.NATURAL);
		Map<Clue, Double> points = new EnumMap<>(Clue.class);
		Map<Clue, Integer> counts = new EnumMap<>(Clue.class);
		List<AABB> boxes = new ArrayList<>();
		List<AABB> blocks = new ArrayList<>();
		for (Evidence e : group) {
			if (e.clue() == Clue.NATURAL) {
				continue;
			}
			counts.merge(e.clue(), e.count(), Integer::sum);
			boxes.add(e.box());
			blocks.addAll(e.blocks());
		}
		// Cap the whole site so crossing a section border does not double a weak clue.
		counts.forEach((clue, count) -> points.put(clue,
				clue.points * Math.min(count, clue.cap) * (natural && clue.common ? COMMON_NEAR_NATURAL : 1)));
		int chests = counts.getOrDefault(Clue.CHEST, 0);
		int redstone = counts.getOrDefault(Clue.REDSTONE, 0)
				+ counts.getOrDefault(Clue.MACHINE, 0)
				+ counts.getOrDefault(Clue.POWERED_RAIL, 0)
				+ counts.getOrDefault(Clue.HOPPER, 0)
				+ counts.getOrDefault(Clue.CRAFTER, 0);
		// Small storage (one ender chest, a few chests) must not count as a base.
		// Real bases show up from bulk chests (6+) or lots of redstone (> 8), unless
		// we are standing in a natural structure whose loot explains the storage.
		boolean chestBase = !natural && chests >= 6;
		boolean redstoneBase = !natural && redstone > 8;
		boolean strong = chestBase || redstoneBase;
		int furnishings = 0;
		for (Clue clue : counts.keySet()) {
			if (clue.group != Group.TUNNEL) furnishings++;
		}
		if (!strong && furnishings < 2 && !counts.containsKey(Clue.SHULKER)
				&& !counts.containsKey(Clue.BEACON) && !counts.containsKey(Clue.CONDUIT)) return null;
		double total = points.values().stream().mapToDouble(Double::doubleValue).sum();
		// A fitted room provides stronger evidence than a passage next to a lone chest.
		// Keeps small 4x4 interiors (room + 2 chests + 3 workstations + crafting table) above threshold.
		if (!natural && furnishings >= 3 && (counts.containsKey(Clue.ROOM) || counts.containsKey(Clue.TUNNEL))
				&& (chests >= 2 || counts.containsKey(Clue.BARREL) || redstone >= 3)
				&& (counts.containsKey(Clue.WORKSTATION) || counts.containsKey(Clue.ENCHANTING))) {
			total += 6;
		}
		double threshold = Math.max(Settings.baseMinScore, 16.0);
		if (strong) {
			total = Math.max(total, threshold + 4.0);
		}
		if (total < threshold) {
			return null;
		}
		List<String> reasons = new ArrayList<>();
		if (chestBase) {
			reasons.add("chests x" + chests);
		}
		if (redstoneBase) {
			reasons.add("redstone x" + redstone);
		}
		points.entrySet().stream()
				.filter(e -> !(chestBase && e.getKey() == Clue.CHEST) && !(redstoneBase && e.getKey() == Clue.REDSTONE))
				.sorted(Map.Entry.<Clue, Double>comparingByValue().reversed())
				.forEach(e -> {
					if (reasons.size() < 3) {
						reasons.add(e.getKey().label);
					}
				});
		return new Site(union(boxes).inflate(0.6), blocks, (int) Math.round(total), String.join(", ", reasons));
	}

	private static void alertNewSites(Vec3 player) {
		for (Site site : sites) {
			Vec3 center = site.box().getCenter();
			if (alerted.stream().anyMatch(p -> p.distanceToSqr(center) < ALERT_SPACING * ALERT_SPACING)) {
				continue;
			}
			alerted.add(center);
			if (Settings.baseAlerts) {
				BlockPos at = BlockPos.containing(center);
				Alerts.show("Possible base (score " + site.score() + ")", at, player, site.reasons());
			}
		}
	}

	private static AABB union(List<AABB> boxes) {
		return boxes.stream().reduce(AABB::minmax).orElseThrow();
	}

	// ---- Rendering ----

	static void renderLines(VertexConsumer buf, PoseStack pose) {
		int r = (Settings.baseColor >> 16) & 0xFF;
		int g = (Settings.baseColor >> 8) & 0xFF;
		int b = Settings.baseColor & 0xFF;
		for (Site site : sites) {
			TerribleClientClient.drawBox(buf, pose, site.box(), r, g, b, 255, 2.0f);
			if (Settings.baseShowBlocks) {
				for (AABB block : site.blocks()) {
					TerribleClientClient.drawBox(buf, pose, block.inflate(0.015), r, g, b, 160, 1.25f);
				}
			}
		}
	}

	static void renderLabels(Minecraft mc, PoseStack pose, MultiBufferSource source) {
		for (Site site : sites) {
			AABB box = site.box();
			Vec3 center = box.getCenter();
			int distance = (int) mc.player.position().distanceTo(center);
			TerribleClientClient.drawLabel(mc, pose, source, List.of(
					"Base score " + site.score() + " | " + distance + "m", site.reasons()),
					center.x, box.maxY + 0.4, center.z);
		}
	}

	// ---- Block table ----

	private static Map<Block, Clue> clues() {
		if (clues == null) {
			Map<Block, Clue> map = new HashMap<>();
			for (Block block : BuiltInRegistries.BLOCK) {
				Clue clue = classify(BuiltInRegistries.BLOCK.getKey(block).getPath());
				if (clue != null) {
					map.put(block, clue);
				}
			}
			clues = map;
		}
		return clues;
	}

	private static Clue classify(String id) {
		if (id.endsWith("shulker_box")) {
			return Clue.SHULKER;
		}
		if (id.endsWith("_concrete") || id.endsWith("_concrete_powder")) {
			return Clue.CONCRETE;
		}
		if (id.endsWith("_bed")) {
			return Clue.UTILITY;
		}
		if (id.endsWith("copper_chest")) {
			return Clue.CHEST;
		}
		return switch (id) {
			case "beacon" -> Clue.BEACON;
			case "conduit" -> Clue.CONDUIT;
			case "ender_chest" -> Clue.ENDER_CHEST;
			case "enchanting_table" -> Clue.ENCHANTING;
			case "crafter" -> Clue.CRAFTER;
			case "jukebox" -> Clue.JUKEBOX;
			case "anvil", "chipped_anvil", "damaged_anvil" -> Clue.ANVIL;
			case "hopper" -> Clue.HOPPER;
			case "brewing_stand" -> Clue.BREWING;
			case "chest", "trapped_chest" -> Clue.CHEST;
			case "barrel" -> Clue.BARREL;
			case "furnace", "blast_furnace", "smoker", "crafting_table",
					"cauldron", "water_cauldron", "lava_cauldron", "powder_snow_cauldron" -> Clue.UTILITY;
			case "smithing_table", "grindstone", "stonecutter", "loom", "cartography_table",
					"fletching_table", "lectern" -> Clue.WORKSTATION;
			case "composter", "beehive" -> Clue.FARM;
			// Wild bee nests generate on trees and don't reliably indicate a build.
			case "bee_nest" -> null;
			case "respawn_anchor" -> Clue.RESPAWN_ANCHOR;
			case "netherite_block", "diamond_block", "emerald_block", "lodestone" -> Clue.VALUABLE;
			case "observer", "slime_block", "honey_block" -> Clue.MACHINE;
			case "scaffolding" -> Clue.SCAFFOLDING;
			case "powered_rail", "activator_rail", "detector_rail" -> Clue.POWERED_RAIL;
			case "nether_portal" -> Clue.PORTAL;
			case "redstone_wire", "redstone_torch", "redstone_wall_torch", "redstone_block",
					"repeater", "comparator", "piston", "sticky_piston", "redstone_lamp", "target",
					"daylight_detector", "tripwire_hook", "lever", "note_block", "dispenser", "dropper"
					-> Clue.REDSTONE;
			case "rail" -> Clue.RAIL;
			// Dungeons, mineshafts, villages, trial chambers, ancient cities, strongholds and bastions
			case "spawner", "cobweb", "bell", "trial_spawner", "vault", "sculk_shrieker",
					"sculk_catalyst", "sculk_sensor", "end_portal_frame", "gilded_blackstone" -> Clue.NATURAL;
			default -> null;
		};
	}
}
