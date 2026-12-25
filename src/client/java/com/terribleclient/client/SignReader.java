package com.terribleclient.client;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;

/** Shows the text of written signs in loaded chunks, readable from a distance and through walls. */
final class SignReader {
	private SignReader() {
	}

	private record Sign(BlockPos pos, List<String> lines, double distSq) {
	}

	private static final int MAX_SIGNS = 48;

	private static final List<Sign> signs = new ArrayList<>();
	private static final Set<BlockPos> alerted = new HashSet<>();
	private static Object level;
	private static int scanTick;

	static void tick(Minecraft mc) {
		if (mc.level != level) {
			level = mc.level;
			alerted.clear();
			signs.clear();
		}
		if (!Settings.signReader || mc.level == null || mc.player == null) {
			signs.clear();
			scanTick = 0;
			return;
		}
		if (scanTick++ % 10 == 0) {
			scan(mc);
		}
	}

	private static void scan(Minecraft mc) {
		signs.clear();
		Vec3 player = mc.player.position();
		int radius = (int) Math.ceil(Settings.signRange / 16.0);
		ChunkPos center = mc.player.chunkPosition();
		for (int cx = center.x - radius; cx <= center.x + radius; cx++) {
			for (int cz = center.z - radius; cz <= center.z + radius; cz++) {
				if (!(mc.level.getChunk(cx, cz, ChunkStatus.FULL, false) instanceof LevelChunk chunk)) {
					continue;
				}
				for (BlockEntity be : chunk.getBlockEntities().values()) {
					if (!(be instanceof SignBlockEntity sign)) {
						continue;
					}
					Vec3 signPos = Vec3.atCenterOf(sign.getBlockPos());
					double dx = signPos.x - player.x;
					double dz = signPos.z - player.z;
					if (dx * dx + dz * dz > Settings.signRange * Settings.signRange) {
						continue; // horizontal range so deep underground signs still show
					}
					double distSq = signPos.distanceToSqr(player);
					List<String> lines = new ArrayList<>();
					addLines(lines, sign.getFrontText());
					addLines(lines, sign.getBackText());
					if (!lines.isEmpty()) {
						signs.add(new Sign(sign.getBlockPos().immutable(), lines, distSq));
					}
				}
			}
		}
		// Nearest first, so a room full of signs can't hide the closest ones
		signs.sort(Comparator.comparingDouble(Sign::distSq));
		if (signs.size() > MAX_SIGNS) {
			signs.subList(MAX_SIGNS, signs.size()).clear();
		}
		alertNewSigns(player);
	}

	private static void addLines(List<String> lines, SignText text) {
		for (Component message : text.getMessages(Minecraft.getInstance().isTextFilteringEnabled())) {
			String line = message.getString().strip();
			if (!line.isEmpty()) {
				lines.add(line);
			}
		}
	}

	/** One alert per scan at most, so a wall of signs doesn't flood the chat. */
	private static void alertNewSigns(Vec3 player) {
		Sign first = null;
		int fresh = 0;
		for (Sign sign : signs) {
			if (alerted.add(sign.pos())) {
				first = first == null ? sign : first;
				fresh++;
			}
		}
		if (first != null && Settings.signAlerts) {
			Alerts.show(fresh == 1 ? "Sign" : fresh + " signs, nearest", first.pos(), player,
					String.join(" / ", first.lines()));
		}
	}

	static void renderLabels(Minecraft mc, PoseStack pose, MultiBufferSource source) {
		for (Sign sign : signs) {
			Vec3 at = Vec3.atCenterOf(sign.pos());
			TerribleClientClient.drawLabel(mc, pose, source, sign.lines(), at.x, at.y + 0.8, at.z);
		}
	}
}
