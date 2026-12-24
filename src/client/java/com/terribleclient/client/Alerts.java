package com.terribleclient.client;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.phys.Vec3;

/** Tells the player about a find with a chat line only they can see, plus a sound. */
final class Alerts {
	private Alerts() {
	}

	static void show(String title, BlockPos at, Vec3 player, String details) {
		Minecraft mc = Minecraft.getInstance();
		int distance = (int) player.distanceTo(Vec3.atCenterOf(at));
		mc.player.displayClientMessage(Component.literal("[Terrible] ").withStyle(ChatFormatting.LIGHT_PURPLE)
				.append(Component.literal(title).withStyle(ChatFormatting.WHITE))
				.append(Component.literal(" at " + at.getX() + " " + at.getY() + " " + at.getZ()
						+ ", " + distance + "m away").withStyle(ChatFormatting.AQUA))
				.append(Component.literal(": " + details).withStyle(ChatFormatting.GRAY)), false);
		mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.EXPERIENCE_ORB_PICKUP, 0.8f, 0.6f));
	}
}
