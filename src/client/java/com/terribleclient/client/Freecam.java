package com.terribleclient.client;

import org.lwjgl.glfw.GLFW;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

/**
 * Freecam: detaches the camera from the player so you can look around anywhere
 * in already-loaded chunks. Purely local — the player body stays still (input
 * is zeroed, see KeyboardInputFreecamMixin) and no extra packets are sent.
 */
public final class Freecam {
	private Freecam() {
	}

	private static Vec3 pos;
	private static Object lastLevel;
	private static Object lastPlayer;
	private static Vec3 velocity = Vec3.ZERO;

	public static Vec3 position() {
		return pos;
	}

	public static boolean isActive() {
		return Settings.freecam;
	}

	public static void setActive(Minecraft mc, boolean active) {
		Settings.freecam = active;
		Settings.save();
		velocity = Vec3.ZERO;
		if (active && mc != null) {
			// Start from wherever the camera currently is
			pos = mc.gameRenderer.getMainCamera().position();
			lastLevel = mc.level;
			lastPlayer = mc.player;
		}
	}

	public static void toggle(Minecraft mc) {
		setActive(mc, !Settings.freecam);
	}

	public static void tick(Minecraft mc) {
		if (!Settings.freecam || mc.level == null || mc.player == null) {
			return;
		}
		if (pos == null || mc.level != lastLevel || mc.player != lastPlayer) {
			// Reset when the world changes, or the player dies/respawns/joins as a new entity
			pos = mc.gameRenderer.getMainCamera().position();
			lastLevel = mc.level;
			lastPlayer = mc.player;
			velocity = Vec3.ZERO;
		}
		if (mc.screen != null) {
			velocity = Vec3.ZERO; // don't drift while a menu is open
			return;
		}
		float yaw = mc.player.getYRot();
		float pitch = mc.player.getXRot();
		double yawRad = Math.toRadians(yaw);
		double pitchRad = Math.toRadians(pitch);
		// Full look direction (W moves where you look)
		Vec3 forward = new Vec3(
				-Math.sin(yawRad) * Math.cos(pitchRad),
				-Math.sin(pitchRad),
				Math.cos(yawRad) * Math.cos(pitchRad));
		// Horizontal right vector
		Vec3 right = new Vec3(-Math.cos(yawRad), 0, -Math.sin(yawRad));

		Vec3 move = Vec3.ZERO;
		if (key(mc, GLFW.GLFW_KEY_W)) {
			move = move.add(forward);
		}
		if (key(mc, GLFW.GLFW_KEY_S)) {
			move = move.subtract(forward);
		}
		if (key(mc, GLFW.GLFW_KEY_D)) {
			move = move.add(right);
		}
		if (key(mc, GLFW.GLFW_KEY_A)) {
			move = move.subtract(right);
		}
		if (key(mc, GLFW.GLFW_KEY_SPACE)) {
			move = move.add(0, 1, 0);
		}
		if (key(mc, GLFW.GLFW_KEY_LEFT_SHIFT) || key(mc, GLFW.GLFW_KEY_RIGHT_SHIFT)
				|| key(mc, GLFW.GLFW_KEY_C)) {
			move = move.add(0, -1, 0);
		}
		double boost = key(mc, GLFW.GLFW_KEY_LEFT_CONTROL) ? 3.0 : 1.0;
		double perTick = Settings.freecamSpeed * boost / 20.0;
		Vec3 wish = move.lengthSqr() > 0 ? move.normalize().scale(perTick) : Vec3.ZERO;
		// Ease into the target velocity quickly, and settle a little faster when stopping,
		// so flying feels smooth without drifting far after releasing the keys.
		double blend = wish.lengthSqr() > 0 ? 0.45 : 0.72;
		velocity = velocity.add(wish.subtract(velocity).scale(blend));
		if (velocity.lengthSqr() < 1.0e-8) {
			velocity = Vec3.ZERO;
			return;
		}
		pos = pos.add(velocity);

		// Keep the camera near loaded chunks / the player so it can't get lost in the void
		Vec3 playerPos = mc.player.position();
		double maxDist = 512.0;
		if (pos.distanceToSqr(playerPos) > maxDist * maxDist) {
			pos = playerPos.add(pos.subtract(playerPos).normalize().scale(maxDist));
			velocity = Vec3.ZERO;
		}
	}

	private static boolean key(Minecraft mc, int glfwKey) {
		return InputConstants.isKeyDown(mc.getWindow(), glfwKey);
	}
}
