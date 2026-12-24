package com.terribleclient.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import org.lwjgl.glfw.GLFW;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderTypes;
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

	@Override
	public void onInitializeClient() {
		SpawnerEsp.load();
		StructureEsp.load();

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

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (spawnerKey.consumeClick()) {
				SpawnerEsp.setEnabled(!SpawnerEsp.enabled);
				SpawnerEsp.save();
			}
			while (structureKey.consumeClick()) {
				StructureEsp.setEnabled(!StructureEsp.enabled);
				StructureEsp.save();
			}
			SpawnerEsp.tick(client);
			StructureEsp.tick(client);
		});

		WorldRenderEvents.BEFORE_DEBUG_RENDER.register(context -> {
			if (!SpawnerEsp.enabled && !StructureEsp.enabled) {
				return;
			}
			Minecraft mc = Minecraft.getInstance();
			if (mc.level == null || mc.player == null) {
				return;
			}
			PoseStack ctxPose = context.matrices();
			MultiBufferSource ctxSource = context.consumers();
			final PoseStack pose = ctxPose != null ? ctxPose : new PoseStack();
			final MultiBufferSource source = ctxSource != null ? ctxSource : mc.renderBuffers().bufferSource();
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
				if (SpawnerEsp.enabled && SpawnerEsp.names) {
					safe("spawner labels", () -> SpawnerEsp.renderLabels(mc, pose, source),
							() -> SpawnerEsp.names = false);
				}
				if (StructureEsp.enabled && StructureEsp.names) {
					safe("structure labels", () -> StructureEsp.renderLabels(mc, pose, source),
							() -> StructureEsp.names = false);
				}
			} finally {
				pose.popPose();
			}
		});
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
