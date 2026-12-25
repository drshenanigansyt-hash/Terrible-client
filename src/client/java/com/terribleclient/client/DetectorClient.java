package com.terribleclient.client;

import java.util.List;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;

import org.lwjgl.glfw.GLFW;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

import com.terribleclient.TerribleClient;

/**
 * Entry point for the newer detector modules (Spawner Detector and Structure
 * Detector). Kept separate from TerribleClientClient so each module stays
 * self-contained (own config files, no Settings.java changes) while still
 * rendering through the same world render event and through-wall line type.
 * Both toggle keybinds are unbound by default (set them in Controls).
 */
public class DetectorClient implements ClientModInitializer {
	private static KeyMapping spawnerKey;
	private static KeyMapping structureKey;
	private static KeyMapping entityKey;
	private static KeyMapping trailKey;

	@Override
	public void onInitializeClient() {
		SpawnerEsp.load();
		StructureEsp.load();
		EntityEsp.load();
		PlayerTrail.load();

		KeyMapping.Category category = KeyMapping.Category.register(TerribleClient.id("detectors"));
		spawnerKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.terribleclient.spawner_esp",
				InputConstants.Type.KEYSYM,
				GLFW.GLFW_KEY_UNKNOWN,
				category));
		structureKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.terribleclient.structure_esp",
				InputConstants.Type.KEYSYM,
				GLFW.GLFW_KEY_UNKNOWN,
				category));
		entityKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.terribleclient.entity_esp",
				InputConstants.Type.KEYSYM,
				GLFW.GLFW_KEY_UNKNOWN,
				category));
		trailKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.terribleclient.player_trail",
				InputConstants.Type.KEYSYM,
				GLFW.GLFW_KEY_UNKNOWN,
				category));

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (spawnerKey.consumeClick()) {
				boolean on = !SpawnerEsp.enabled;
				SpawnerEsp.setEnabled(on);
				SpawnerEsp.save();
				notifyToggle("Spawner Detector", on);
			}
			while (structureKey.consumeClick()) {
				boolean on = !StructureEsp.enabled;
				StructureEsp.setEnabled(on);
				StructureEsp.save();
				notifyToggle("Structure Detector", on);
			}
			while (entityKey.consumeClick()) {
				boolean on = !EntityEsp.enabled;
				EntityEsp.setEnabled(on);
				EntityEsp.save();
				notifyToggle("Entity ESP", on);
			}
			while (trailKey.consumeClick()) {
				boolean on = !PlayerTrail.enabled;
				PlayerTrail.setEnabled(on);
				PlayerTrail.save();
				notifyToggle("Player Trails", on);
			}
			SpawnerEsp.tick(client);
			StructureEsp.tick(client);
			EntityEsp.tick(client);
			PlayerTrail.tick(client);
		});

		WorldRenderEvents.END_MAIN.register(context -> {
			if (!SpawnerEsp.enabled && !StructureEsp.enabled && !EntityEsp.enabled && !PlayerTrail.enabled) {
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
			pose.translate(-cam.x, -cam.y, -cam.z);
			try {
				if (SpawnerEsp.enabled) {
					safe("spawner lines", () -> SpawnerEsp.renderLines(
							source.getBuffer(SpawnerEsp.throughWalls
									? ThroughWallLines.get() : RenderTypes.LINES), pose),
							() -> SpawnerEsp.enabled = false);
				}
				if (StructureEsp.enabled) {
					safe("structure lines", () -> StructureEsp.renderLines(
							source.getBuffer(StructureEsp.throughWalls
									? ThroughWallLines.get() : RenderTypes.LINES), pose),
							() -> StructureEsp.enabled = false);
				}
				if (EntityEsp.enabled) {
					safe("entity lines", () -> EntityEsp.renderLines(
							source.getBuffer(EntityEsp.throughWalls
									? ThroughWallLines.get() : RenderTypes.LINES), pose),
							() -> EntityEsp.enabled = false);
				}
				if (PlayerTrail.enabled) {
					safe("player trail lines", () -> PlayerTrail.renderLines(
							source.getBuffer(PlayerTrail.throughWalls
									? ThroughWallLines.get() : RenderTypes.LINES), pose),
							() -> PlayerTrail.enabled = false);
				}
				if (SpawnerEsp.enabled && SpawnerEsp.names) {
					safe("spawner labels", () -> SpawnerEsp.renderLabels(mc, pose, source),
							() -> SpawnerEsp.names = false);
				}
				if (StructureEsp.enabled && StructureEsp.names) {
					safe("structure labels", () -> StructureEsp.renderLabels(mc, pose, source),
							() -> StructureEsp.names = false);
				}
				if (EntityEsp.enabled && EntityEsp.names) {
					safe("entity labels", () -> EntityEsp.renderLabels(mc, pose, source),
							() -> EntityEsp.names = false);
				}
				if (PlayerTrail.enabled && PlayerTrail.labels) {
					safe("player trail labels", () -> PlayerTrail.renderLabels(mc, pose, source),
							() -> PlayerTrail.labels = false);
				}
			} finally {
				pose.popPose();
				if (source instanceof MultiBufferSource.BufferSource buffers) {
					buffers.endBatch();
				}
			}
		});
	}

	/** Detector module toggle keys shown in the in-menu Keybind Editor. */
	static List<KeyMapping> moduleKeys() {
		return List.of(spawnerKey, structureKey, entityKey, trailKey);
	}

	/** Brief action-bar message so a hotkey toggle is visible without opening the menu. */
	private static void notifyToggle(String feature, boolean on) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player != null) {
			mc.player.displayClientMessage(
					Component.literal("TerribleClient " + feature + (on ? " §aON" : " §cOFF")), true);
		}
	}

	private static void safe(String what, Runnable pass, Runnable onError) {
		try {
			pass.run();
		} catch (Throwable t) {
			TerribleClient.LOGGER.error("TerribleClient " + what + " failed; disabling it for this session", t);
			onError.run();
		}
	}
}
