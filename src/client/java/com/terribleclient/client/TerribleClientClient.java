package com.terribleclient.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.joml.Quaternionf;
import org.lwjgl.glfw.GLFW;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;

import net.minecraft.client.Camera;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.level.block.entity.BedBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.ConduitBlockEntity;
import net.minecraft.world.level.block.entity.CrafterBlockEntity;
import net.minecraft.world.level.block.entity.DecoratedPotBlockEntity;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.entity.EnchantingTableBlockEntity;
import net.minecraft.world.level.block.entity.EnderChestBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import net.minecraft.world.level.block.entity.LecternBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import com.terribleclient.TerribleClient;

public class TerribleClientClient implements ClientModInitializer {
	// P toggles Player ESP (rebindable in Controls, category "Terrible Client")
	private static KeyMapping toggleKey;
	// Right Shift opens/closes the menu
	private static KeyMapping menuKey;
	private static boolean rawMenuKeyWasDown;
	private static KeyMapping freecamKey;
	private static KeyMapping blockEspKey;
	private static final Set<AbstractClientPlayer> glowing = new HashSet<>();
	// Container positions refreshed periodically while Container ESP is on
	private static final List<BlockPos> containers = new ArrayList<>();
	private static int containerScanTick;
	private static int baseScanTick;
	private static Object lastLevel;

	private record BaseCluster(AABB box, int blocks) {
	}

	private record Cell(int x, int y, int z) {
	}

	// Detected base clusters (groups of base-type block entities), refreshed periodically
	private static final List<BaseCluster> bases = new ArrayList<>();

	@Override
	public void onInitializeClient() {
		Settings.load();
		BlockEsp.load();

		KeyMapping.Category category = KeyMapping.Category.register(TerribleClient.id("main"));
		// Feature toggles are unbound by default; the menu (Right Shift) is the main way in.
		// Assign keys in Controls -> Terrible Client if you want shortcuts.
		toggleKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.terribleclient.toggle_esp",
				InputConstants.Type.KEYSYM,
				GLFW.GLFW_KEY_UNKNOWN,
				category));
		menuKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.terribleclient.open_menu",
				InputConstants.Type.KEYSYM,
				GLFW.GLFW_KEY_RIGHT_SHIFT,
				category));
		freecamKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.terribleclient.freecam",
				InputConstants.Type.KEYSYM,
				GLFW.GLFW_KEY_UNKNOWN,
				category));
		blockEspKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.terribleclient.block_esp",
				InputConstants.Type.KEYSYM,
				GLFW.GLFW_KEY_UNKNOWN,
				category));

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			// Right Shift is a modifier key; poll it directly as a fallback so the menu
			// still opens even if the KeyMapping click isn't delivered.
			boolean rawMenuDown = InputConstants.isKeyDown(client.getWindow(), GLFW.GLFW_KEY_RIGHT_SHIFT);
			boolean rawMenuPressed = rawMenuDown && !rawMenuKeyWasDown;
			rawMenuKeyWasDown = rawMenuDown;
			boolean openMenu = rawMenuPressed;
			while (menuKey.consumeClick()) {
				// Closing is handled by ClickGuiScreen: keybinds don't fire while a screen is open
				openMenu = true;
			}
			if (openMenu && client.screen == null) {
				client.setScreen(new ClickGuiScreen());
			}
			while (toggleKey.consumeClick()) {
				setPlayerEsp(!Settings.playerEsp);
			}
			while (freecamKey.consumeClick()) {
				Freecam.toggle(client);
			}
			Freecam.tick(client);
			while (blockEspKey.consumeClick()) {
				// Keybinds don't fire while a screen is open; Esc closes the picker
				if (client.screen == null) {
					client.setScreen(new BlockEspScreen(null));
				}
			}
			BlockEsp.tick(client);
			ItemEsp.tick(client);
			if (Settings.playerEsp && Settings.playerGlow) {
				applyGlow();
			} else if (!glowing.isEmpty()) {
				clearGlow();
			}
			// Drop stale ESP state on disconnect / dimension change
			if (client.level != lastLevel) {
				lastLevel = client.level;
				containers.clear();
				bases.clear();
				clearGlow();
			}
			if (Settings.containerEsp) {
				// Scanning every tick at large ranges is wasteful; 2x/sec is plenty
				if (containerScanTick++ % 10 == 0) {
					safeUpdate("container scan", TerribleClientClient::updateContainers,
							() -> Settings.containerEsp = false);
				}
			} else {
				containerScanTick = 0;
				if (!containers.isEmpty()) {
					containers.clear();
				}
			}
			if (Settings.baseFinder) {
				if (baseScanTick++ % 10 == 0) {
					safeUpdate("base finder scan", TerribleClientClient::updateBases,
							() -> Settings.baseFinder = false);
				}
			} else {
				baseScanTick = 0;
				bases.clear();
			}
		});

		// 1.21.11: drawing event for lines/overlays, just before vanilla debug rendering.
		// IMPORTANT: BufferSource ends the previous builder when the render type switches,
		// so buffers must never be held across a switch. Draw in sequential passes
		// (all lines, then fills, then text), obtaining each buffer inside its pass.
		WorldRenderEvents.BEFORE_DEBUG_RENDER.register(context -> {
			if (!Settings.playerEsp && !Settings.containerEsp && !Settings.baseFinder && !BlockEsp.isEnabled()
					&& !Settings.itemEsp) {
				return;
			}
			Minecraft mc = Minecraft.getInstance();
			if (mc.level == null || mc.player == null) {
				return;
			}
			PoseStack pose = context.matrices();
			if (pose == null) {
				return; // Fabric has no matrices yet on the first frame after launch
			}
			MultiBufferSource source = context.consumers();

			Vec3 cam = mc.gameRenderer.getMainCamera().position();
			pose.pushPose();
			// Vertex coordinates must be relative to the camera
			pose.translate(-cam.x, -cam.y, -cam.z);
			try {
				if (Settings.playerEsp) {
					safeRender("player lines", () -> renderPlayerLines(mc,
							source.getBuffer(Settings.playerThroughWalls
									? ThroughWallLines.get() : RenderTypes.LINES), pose),
							() -> Settings.playerEsp = false);
				}
				if (Settings.containerEsp) {
					safeRender("container lines", () -> renderContainers(mc,
							source.getBuffer(Settings.containerThroughWalls
									? ThroughWallLines.get() : RenderTypes.LINES), pose),
							() -> Settings.containerEsp = false);
				}
				if (Settings.baseFinder) {
					safeRender("base lines", () -> renderBaseLines(
							source.getBuffer(Settings.baseThroughWalls
									? ThroughWallLines.get() : RenderTypes.LINES), pose),
							() -> Settings.baseFinder = false);
				}
				if (BlockEsp.isEnabled()) {
					safeRender("block esp lines", () -> BlockEsp.renderLines(
							source.getBuffer(BlockEsp.isThroughWalls()
									? ThroughWallLines.get() : RenderTypes.LINES), pose),
							BlockEsp::disableForSession);
				}
				if (Settings.itemEsp) {
					safeRender("item lines", () -> ItemEsp.renderLines(
							source.getBuffer(Settings.itemThroughWalls
									? ThroughWallLines.get() : RenderTypes.LINES), pose),
							() -> Settings.itemEsp = false);
				}
				if (Settings.playerEsp && Settings.playerFill) {
					safeRender("player fill", () -> renderPlayerFills(mc,
							source.getBuffer(Settings.playerThroughWalls
									? ThroughWallLines.getFilled() : RenderTypes.debugFilledBox()), pose),
							() -> Settings.playerFill = false);
				}
				if (Settings.playerEsp && Settings.playerNames) {
					safeRender("player name tags", () -> renderPlayerLabels(mc, pose, source),
							() -> Settings.playerNames = false);
				}
				if (Settings.baseFinder) {
					safeRender("base labels", () -> renderBaseLabels(mc, pose, source),
							() -> Settings.baseFinder = false);
				}
				if (Settings.itemEsp && Settings.itemNames) {
					safeRender("item labels", () -> ItemEsp.renderLabels(mc, pose, source),
							() -> Settings.itemNames = false);
				}
			} finally {
				pose.popPose();
			}
		});
	}

	static boolean isMenuKey(KeyEvent event) {
		return event.key() == GLFW.GLFW_KEY_RIGHT_SHIFT || menuKey.matches(event);
	}

	static boolean isMenuKeyDown() {
		return InputConstants.isKeyDown(Minecraft.getInstance().getWindow(), GLFW.GLFW_KEY_RIGHT_SHIFT)
				|| menuKey.isDown();
	}

	/** Keeps the raw Right Shift poll in sync when the menu is closed with that key. */
	static void onMenuClosedByKey(KeyEvent event) {
		if (event.key() == GLFW.GLFW_KEY_RIGHT_SHIFT) {
			rawMenuKeyWasDown = true;
		}
	}

	private static void safeUpdate(String what, Runnable scan, Runnable onError) {
		try {
			scan.run();
		} catch (Throwable t) {
			TerribleClient.LOGGER.error("TerribleClient " + what + " failed; disabling that feature for this session", t);
			onError.run();
		}
	}

	private static void safeRender(String what, Runnable pass, Runnable onError) {
		// Never let one ESP pass crash the game or take down the other features
		try {
			pass.run();
		} catch (Throwable t) {
			TerribleClient.LOGGER.error("TerribleClient " + what + " failed; disabling it for this session", t);
			onError.run();
		}
	}

	@FunctionalInterface
	private interface PlayerAction {
		void run(AbstractClientPlayer player, double dist);
	}

	private static void eachPlayer(Minecraft mc, PlayerAction action) {
		for (AbstractClientPlayer player : mc.level.players()) {
			if (player == mc.player || !player.isAlive()) {
				continue;
			}
			double dist = player.distanceTo(mc.player);
			if (dist <= Settings.playerRange) {
				action.run(player, dist);
			}
		}
	}

	private static int playerRgb(double dist) {
		if (!Settings.playerDistanceColors) {
			return Settings.playerColor;
		}
		// Color by distance: red (near) -> orange -> yellow (far)
		if (dist < 20.0) {
			return (255 << 16) | (60 << 8) | 60;
		}
		if (dist < 50.0) {
			return (255 << 16) | (160 << 8) | 40;
		}
		return (255 << 16) | (230 << 8) | 80;
	}

	/** World position just in front of the camera, so tracers start at the crosshair. */
	static Vec3 tracerStart() {
		Camera camera = Minecraft.getInstance().gameRenderer.getMainCamera();
		return camera.position().add(new Vec3(camera.forwardVector()));
	}

	private static AABB playerBox(AbstractClientPlayer player) {
		return player.getBoundingBox().inflate(0.05, 0.0, 0.05);
	}

	private static void renderPlayerLines(Minecraft mc, VertexConsumer buf, PoseStack pose) {
		Vec3 from = tracerStart();
		eachPlayer(mc, (player, dist) -> {
			int rgb = playerRgb(dist);
			int r = (rgb >> 16) & 0xFF;
			int g = (rgb >> 8) & 0xFF;
			int b = rgb & 0xFF;
			AABB box = playerBox(player);
			if (Settings.playerBox) {
				drawBox(buf, pose, box, r, g, b, 255, 3.0f);
			}
			if (Settings.playerTracers) {
				// Tracer line from the crosshair to the player's feet
				double cx = (box.minX + box.maxX) / 2.0;
				double cz = (box.minZ + box.maxZ) / 2.0;
				line(buf, pose, from.x, from.y, from.z, cx, box.minY, cz, r, g, b, 140, 1.5f);
			}
		});
	}

	private static void renderPlayerFills(Minecraft mc, VertexConsumer buf, PoseStack pose) {
		eachPlayer(mc, (player, dist) -> {
			int rgb = playerRgb(dist);
			drawFilledBox(buf, pose, playerBox(player),
					(rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF, 55);
		});
	}

	private static void renderPlayerLabels(Minecraft mc, PoseStack pose, MultiBufferSource source) {
		eachPlayer(mc, (player, dist) -> drawNameTag(mc, pose, source, player, playerBox(player), (int) dist));
	}

	private static void drawNameTag(Minecraft mc, PoseStack pose, MultiBufferSource source,
									AbstractClientPlayer player, AABB box, int dist) {
		String text = player.getName().getString() + " (" + dist + "m) " + Math.round(player.getHealth()) + "hp";
		double cx = (box.minX + box.maxX) / 2.0;
		double cz = (box.minZ + box.maxZ) / 2.0;
		drawBillboardText(mc, pose, source, text, cx, box.maxY + 0.35, cz);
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

	private static void renderBaseLines(VertexConsumer buf, PoseStack pose) {
		int r = (Settings.baseColor >> 16) & 0xFF;
		int g = (Settings.baseColor >> 8) & 0xFF;
		int b = Settings.baseColor & 0xFF;
		for (BaseCluster cluster : bases) {
			drawBox(buf, pose, cluster.box(), r, g, b, 255, 2.0f);
		}
	}

	private static void renderBaseLabels(Minecraft mc, PoseStack pose, MultiBufferSource source) {
		for (BaseCluster cluster : bases) {
			AABB box = cluster.box();
			drawBillboardText(mc, pose, source, cluster.blocks() + " base blocks",
					(box.minX + box.maxX) / 2.0, box.maxY + 0.4, (box.minZ + box.maxZ) / 2.0);
		}
	}

	private static void renderContainers(Minecraft mc, VertexConsumer buf, PoseStack pose) {
		int r = (Settings.containerColor >> 16) & 0xFF;
		int g = (Settings.containerColor >> 8) & 0xFF;
		int b = Settings.containerColor & 0xFF;
		Vec3 from = tracerStart();
		for (BlockPos pos : containers) {
			if (Settings.containerBox) {
				drawBox(buf, pose, new AABB(pos).inflate(0.02), r, g, b, 255, 2.0f);
			}
			if (Settings.containerTracers) {
				line(buf, pose, from.x, from.y, from.z,
						pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, r, g, b, 80, 1.0f);
			}
		}
	}

	private static void setPlayerEsp(boolean enabled) {
		Settings.playerEsp = enabled;
		Settings.save();
		if (!enabled) {
			clearGlow();
		}
		Minecraft mc = Minecraft.getInstance();
		if (mc.player != null) {
			mc.player.displayClientMessage(
					Component.literal("TerribleClient Player ESP " + (enabled ? "§aON" : "§cOFF")), false);
		}
	}

	private static void applyGlow() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.level == null || mc.player == null) {
			return;
		}
		// Through-wall outline for every other player in range
		Set<AbstractClientPlayer> now = new HashSet<>();
		for (AbstractClientPlayer player : mc.level.players()) {
			if (player == mc.player || !player.isAlive()) {
				continue;
			}
			if (player.distanceTo(mc.player) <= Settings.playerRange) {
				// Don't track (and later clear) glow the server itself applied
				if (!glowing.contains(player) && player.hasGlowingTag()) {
					continue;
				}
				player.setGlowingTag(true);
				now.add(player);
			}
		}
		// Stop glowing players who left range / disconnected
		for (AbstractClientPlayer p : glowing) {
			if (!now.contains(p)) {
				p.setGlowingTag(false);
			}
		}
		glowing.clear();
		glowing.addAll(now);
	}

	private static void clearGlow() {
		for (AbstractClientPlayer p : glowing) {
			p.setGlowingTag(false);
		}
		glowing.clear();
	}

	/** Rebuilds the container list from block entities in loaded chunks around the player. */
	private static void updateContainers() {
		containers.clear();
		Minecraft mc = Minecraft.getInstance();
		if (mc.level == null || mc.player == null) {
			return;
		}
		double rangeSq = Settings.containerRange * Settings.containerRange;
		Vec3 feet = mc.player.position();
		int chunkR = (int) Math.ceil(Settings.containerRange / 16.0);
		int pcx = mc.player.blockPosition().getX() >> 4;
		int pcz = mc.player.blockPosition().getZ() >> 4;
		for (int cx = pcx - chunkR; cx <= pcx + chunkR; cx++) {
			for (int cz = pcz - chunkR; cz <= pcz + chunkR; cz++) {
				if (!(mc.level.getChunk(cx, cz, ChunkStatus.FULL, false) instanceof LevelChunk chunk)) {
					continue;
				}
				for (BlockEntity be : chunk.getBlockEntities().values()) {
					if (!isEnabledContainer(be)) {
						continue;
					}
					BlockPos pos = be.getBlockPos();
					double dx = pos.getX() + 0.5 - feet.x;
					double dy = pos.getY() + 0.5 - feet.y;
					double dz = pos.getZ() + 0.5 - feet.z;
					if (dx * dx + dy * dy + dz * dz <= rangeSq) {
						containers.add(pos.immutable());
					}
				}
			}
		}
	}

	private static boolean isEnabledContainer(BlockEntity be) {
		if (be instanceof EnderChestBlockEntity) {
			return Settings.showEnderChests;
		}
		if (be instanceof ChestBlockEntity) { // includes trapped chests
			return Settings.showChests;
		}
		if (be instanceof BarrelBlockEntity) {
			return Settings.showBarrels;
		}
		if (be instanceof ShulkerBoxBlockEntity) {
			return Settings.showShulkers;
		}
		if (be instanceof HopperBlockEntity) {
			return Settings.showHoppers;
		}
		if (be instanceof AbstractFurnaceBlockEntity) {
			return Settings.showFurnaces;
		}
		if (be instanceof BrewingStandBlockEntity) {
			return Settings.showBrewingStands;
		}
		if (be instanceof DispenserBlockEntity || be instanceof CrafterBlockEntity) {
			// DispenserBlockEntity also covers droppers
			return Settings.showDispensers;
		}
		return false;
	}

	/** Block entities that indicate a player base (storage + utility blocks players place). */
	private static boolean isBaseBlock(BlockEntity be) {
		return be instanceof BaseContainerBlockEntity
				|| be instanceof EnderChestBlockEntity
				|| be instanceof BedBlockEntity
				|| be instanceof EnchantingTableBlockEntity
				|| be instanceof BeaconBlockEntity
				|| be instanceof LecternBlockEntity
				|| be instanceof ConduitBlockEntity
				|| be instanceof JukeboxBlockEntity
				|| be instanceof DecoratedPotBlockEntity;
	}

	/**
	 * Finds base clusters: groups of at least baseMinBlocks base-type block
	 * entities within 16 blocks of each other, in already-loaded chunks.
	 * Uses a 16-block spatial hash so dense areas (spawn) stay cheap.
	 */
	private static void updateBases() {
		bases.clear();
		Minecraft mc = Minecraft.getInstance();
		if (mc.level == null || mc.player == null) {
			return;
		}
		double rangeSq = Settings.baseRange * Settings.baseRange;
		Vec3 feet = mc.player.position();
		List<BlockPos> found = new ArrayList<>();
		int chunkR = (int) Math.ceil(Settings.baseRange / 16.0);
		int pcx = mc.player.blockPosition().getX() >> 4;
		int pcz = mc.player.blockPosition().getZ() >> 4;
		for (int cx = pcx - chunkR; cx <= pcx + chunkR; cx++) {
			for (int cz = pcz - chunkR; cz <= pcz + chunkR; cz++) {
				if (!(mc.level.getChunk(cx, cz, ChunkStatus.FULL, false) instanceof LevelChunk chunk)) {
					continue;
				}
				for (BlockEntity be : chunk.getBlockEntities().values()) {
					if (!isBaseBlock(be)) {
						continue;
					}
					BlockPos pos = be.getBlockPos();
					double dx = pos.getX() + 0.5 - feet.x;
					double dy = pos.getY() + 0.5 - feet.y;
					double dz = pos.getZ() + 0.5 - feet.z;
					if (dx * dx + dy * dy + dz * dz <= rangeSq) {
						found.add(pos.immutable());
					}
				}
			}
		}
		if (found.isEmpty()) {
			return;
		}
		Map<Cell, List<BlockPos>> grid = new HashMap<>();
		for (BlockPos pos : found) {
			Cell cell = new Cell(Math.floorDiv(pos.getX(), 16),
					Math.floorDiv(pos.getY(), 16), Math.floorDiv(pos.getZ(), 16));
			grid.computeIfAbsent(cell, k -> new ArrayList<>()).add(pos);
		}
		int min = (int) Settings.baseMinBlocks;
		double clusterRadiusSq = 24.0 * 24.0;
		Set<BlockPos> used = new HashSet<>();
		for (BlockPos seed : found) {
			if (used.contains(seed)) {
				continue;
			}
			List<BlockPos> members = new ArrayList<>();
			int sx = Math.floorDiv(seed.getX(), 16);
			int sy = Math.floorDiv(seed.getY(), 16);
			int sz = Math.floorDiv(seed.getZ(), 16);
			// +-2 cells so the 24-block radius is covered from any position in a cell
			for (int dx = -2; dx <= 2; dx++) {
				for (int dy = -2; dy <= 2; dy++) {
					for (int dz = -2; dz <= 2; dz++) {
						for (BlockPos pos : grid.getOrDefault(new Cell(sx + dx, sy + dy, sz + dz), List.of())) {
							if (!used.contains(pos) && pos.distSqr(seed) <= clusterRadiusSq) {
								members.add(pos);
							}
						}
					}
				}
			}
			if (members.size() >= min) {
				AABB union = new AABB(members.get(0));
				for (BlockPos pos : members) {
					union = union.minmax(new AABB(pos));
					used.add(pos);
				}
				bases.add(new BaseCluster(union.inflate(0.6), members.size()));
			} else {
				used.add(seed);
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

	/** Translucent filled box (POSITION_COLOR quads), emitted double-sided. */
	private static void drawFilledBox(VertexConsumer buf, PoseStack pose, AABB box, int r, int g, int b, int a) {
		double x0 = box.minX, x1 = box.maxX;
		double y0 = box.minY, y1 = box.maxY;
		double z0 = box.minZ, z1 = box.maxZ;
		quad(buf, pose, x0, y0, z0, x0, y0, z1, x1, y0, z1, x1, y0, z0, r, g, b, a); // bottom
		quad(buf, pose, x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1, r, g, b, a); // top
		quad(buf, pose, x0, y0, z0, x1, y0, z0, x1, y1, z0, x0, y1, z0, r, g, b, a); // front
		quad(buf, pose, x0, y0, z1, x0, y1, z1, x1, y1, z1, x1, y0, z1, r, g, b, a); // back
		quad(buf, pose, x0, y0, z0, x0, y1, z0, x0, y1, z1, x0, y0, z1, r, g, b, a); // left
		quad(buf, pose, x1, y0, z0, x1, y0, z1, x1, y1, z1, x1, y1, z0, r, g, b, a); // right
	}

	private static void quad(VertexConsumer buf, PoseStack pose,
							 double x1, double y1, double z1,
							 double x2, double y2, double z2,
							 double x3, double y3, double z3,
							 double x4, double y4, double z4,
							 int r, int g, int b, int a) {
		// Forward winding
		buf.addVertex(pose.last(), (float) x1, (float) y1, (float) z1).setColor(r, g, b, a);
		buf.addVertex(pose.last(), (float) x2, (float) y2, (float) z2).setColor(r, g, b, a);
		buf.addVertex(pose.last(), (float) x3, (float) y3, (float) z3).setColor(r, g, b, a);
		buf.addVertex(pose.last(), (float) x4, (float) y4, (float) z4).setColor(r, g, b, a);
		// Reverse winding (filled-box pipeline may cull)
		buf.addVertex(pose.last(), (float) x4, (float) y4, (float) z4).setColor(r, g, b, a);
		buf.addVertex(pose.last(), (float) x3, (float) y3, (float) z3).setColor(r, g, b, a);
		buf.addVertex(pose.last(), (float) x2, (float) y2, (float) z2).setColor(r, g, b, a);
		buf.addVertex(pose.last(), (float) x1, (float) y1, (float) z1).setColor(r, g, b, a);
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
