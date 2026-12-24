package com.terribleclient.client;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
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
	 * What a block says about a place. Points are per block, up to {@code cap} blocks per chunk
	 * section. Common clues also generate naturally, so they count for little near a NATURAL one.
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

		RESPAWN_ANCHOR("respawn anchor", Group.PLAYER_MADE, 5, 2, false),
		VALUABLE("valuable blocks", Group.PLAYER_MADE, 3, 8, false),
		MACHINE("redstone machines", Group.PLAYER_MADE, 2, 8, false),
		SCAFFOLDING("scaffolding", Group.PLAYER_MADE, 2, 4, false),
		POWERED_RAIL("powered rails", Group.PLAYER_MADE, 1, 8, false),
		PORTAL("nether portal", Group.PLAYER_MADE, 1, 6, false),
		CONCRETE("concrete", Group.PLAYER_MADE, 0.5, 16, false),
		REDSTONE("redstone", Group.PLAYER_MADE, 0.5, 24, true),
		RAIL("rails", Group.PLAYER_MADE, 0.25, 16, true),

		TUNNEL("tunnel", Group.TUNNEL, 6, 2, false),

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
	private record Evidence(Clue clue, int count, AABB box, List<AABB> blocks) {
		double points() {
			return clue.points * Math.min(count, clue.cap);
		}
	}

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
	private static final Map<Long, ScannedChunk> scanned = new HashMap<>();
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
		scanned.clear();
		sites.clear();
	}

	/** Scans a few chunks per tick, nearest unseen ones first, then the ones scanned longest ago. */
	private static void scanChunks(Minecraft mc) {
		// Never look past the chunks the client actually has loaded.
		int radius = Math.min((int) Math.ceil(Settings.baseRange / 16.0),
				mc.options.getEffectiveRenderDistance() + 1);
		ChunkPos center = mc.player.chunkPosition();
		scanned.keySet().removeIf(key -> Math.abs(ChunkPos.getX(key) - center.x) > radius
				|| Math.abs(ChunkPos.getZ(key) - center.z) > radius);
		for (int n = 0; n < CHUNKS_PER_TICK; n++) {
			LevelChunk next = null;
			long best = Long.MAX_VALUE;
			for (int dx = -radius; dx <= radius; dx++) {
				for (int dz = -radius; dz <= radius; dz++) {
					ScannedChunk old = scanned.get(ChunkPos.asLong(center.x + dx, center.z + dz));
					if (old != null && tick - old.tick() < RESCAN_TICKS) {
						continue;
					}
					// Unseen chunks sort by distance and always come before rescans
					long order = old == null ? dx * dx + dz * dz : 1_000_000L + old.tick();
					if (order < best && mc.level.getChunk(center.x + dx, center.z + dz,
							ChunkStatus.FULL, false) instanceof LevelChunk chunk) {
						best = order;
						next = chunk;
					}
				}
			}
			if (next == null) {
				return;
			}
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
			if (section.maybeHas(state -> known.containsKey(state.getBlock()))) {
				for (int y = 0; y < 16; y++) {
					for (int z = 0; z < 16; z++) {
						for (int x = 0; x < 16; x++) {
							Clue clue = known.get(section.getBlockState(x, y, z).getBlock());
							if (clue != null) {
								hits.computeIfAbsent(clue, k -> new ArrayList<>())
										.add(new AABB(new BlockPos(baseX + x, baseY + y, baseZ + z)));
							}
						}
					}
				}
			}
			if (section.maybeHas(BlockState::isAir)) {
				List<AABB> tunnels = tunnels(chunk, baseX, baseY, baseZ);
				if (!tunnels.isEmpty()) {
					hits.put(Clue.TUNNEL, tunnels);
				}
			}
			hits.forEach((clue, blocks) -> out.add(new Evidence(clue, blocks.size(), union(blocks),
					List.copyOf(blocks.subList(0, Math.min(blocks.size(), MAX_BLOCK_BOXES))))));
		}
		return out;
	}

	/** Straight one-wide, two-high passages crossing the whole chunk; caves and mineshafts don't do that. */
	private static List<AABB> tunnels(LevelChunk chunk, int baseX, int baseY, int baseZ) {
		List<AABB> out = new ArrayList<>();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int y = baseY; y < baseY + 16; y++) {
			for (int side = 1; side < 15; side++) {
				if (isTunnel(chunk, pos, baseX, y, baseZ + side, 1, 0)) {
					out.add(new AABB(baseX, y, baseZ + side, baseX + 16, y + 2, baseZ + side + 1));
				}
				if (isTunnel(chunk, pos, baseX + side, y, baseZ, 0, 1)) {
					out.add(new AABB(baseX + side, y, baseZ, baseX + side + 1, y + 2, baseZ + 16));
				}
			}
		}
		return out;
	}

	private static boolean isTunnel(LevelChunk chunk, BlockPos.MutableBlockPos pos,
									int x, int y, int z, int stepX, int stepZ) {
		for (int i = 0; i < 16; i++) {
			int px = x + i * stepX;
			int pz = z + i * stepZ;
			if (!open(chunk, pos.set(px, y, pz)) || !open(chunk, pos.set(px, y + 1, pz))
					|| !solid(chunk, pos.set(px, y - 1, pz)) || !solid(chunk, pos.set(px, y + 2, pz))) {
				return false;
			}
			for (int h = 0; h < 2; h++) {
				if (!solid(chunk, pos.set(px + stepZ, y + h, pz + stepX))
						|| !solid(chunk, pos.set(px - stepZ, y + h, pz - stepX))) {
					return false;
				}
			}
		}
		return true;
	}

	private static boolean open(LevelChunk chunk, BlockPos pos) {
		BlockState state = chunk.getBlockState(pos);
		return !state.blocksMotion() && state.getFluidState().isEmpty(); // torches and rails are fine
	}

	private static boolean solid(LevelChunk chunk, BlockPos pos) {
		return chunk.getBlockState(pos).isSolidRender();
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
			points.merge(e.clue(), e.points() * (natural && e.clue().common ? COMMON_NEAR_NATURAL : 1), Double::sum);
			boxes.add(e.box());
			blocks.addAll(e.blocks());
		}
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
		double total = points.values().stream().mapToDouble(Double::doubleValue).sum();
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
			case "furnace", "blast_furnace", "smoker", "lectern" -> Clue.UTILITY;
			case "respawn_anchor" -> Clue.RESPAWN_ANCHOR;
			case "netherite_block", "diamond_block", "emerald_block" -> Clue.VALUABLE;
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
					"end_portal_frame", "gilded_blackstone" -> Clue.NATURAL;
			default -> null;
		};
	}
}
