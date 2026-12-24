package com.terribleclient.client;

import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fc;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.gui.render.state.GuiElementRenderState;
import net.minecraft.client.renderer.RenderPipelines;

/**
 * Anti-aliased rounded shapes for the menu. Every shape is a single GUI element made of
 * concentric outlines whose alpha is interpolated, so edges stay smooth at any GUI scale.
 */
final class Shapes {
	private Shapes() {
	}

	/** Size of one physical pixel in GUI units; the width of an anti-aliased edge. */
	private static float pixel() {
		return 1f / Math.max(1, Minecraft.getInstance().getWindow().getGuiScale());
	}

	static void rect(GuiGraphics g, float x, float y, float w, float h, float radius, int color) {
		gradient(g, x, y, w, h, radius, color, color, false);
	}

	/** Rounded rectangle blending from one colour to another, downwards or left to right. */
	static void gradient(GuiGraphics g, float x, float y, float w, float h, float radius,
						 int from, int to, boolean horizontal) {
		float half = pixel() / 2f;
		submit(g, x, y, w, h, radius, from, to, horizontal, true,
				new float[] {-half, half}, new float[] {1f, 0f});
	}

	/** Outline drawn just inside the given bounds. */
	static void outline(GuiGraphics g, float x, float y, float w, float h, float radius,
						float thickness, int color) {
		float half = pixel() / 2f;
		submit(g, x, y, w, h, radius, color, color, false, false,
				new float[] {-thickness - half, -thickness + half, -half, half},
				new float[] {0f, 1f, 1f, 0f});
	}

	/** Soft halo or shadow fading out over {@code spread} units beyond the given bounds. */
	static void glow(GuiGraphics g, float x, float y, float w, float h, float radius,
					 float spread, int color) {
		submit(g, x, y, w, h, radius, color, color, false, true,
				new float[] {0f, spread * 0.25f, spread * 0.55f, spread},
				new float[] {1f, 0.55f, 0.18f, 0f});
	}

	static void circle(GuiGraphics g, float cx, float cy, float radius, int color) {
		rect(g, cx - radius, cy - radius, radius * 2, radius * 2, radius, color);
	}

	static void ring(GuiGraphics g, float cx, float cy, float radius, float thickness, int color) {
		outline(g, cx - radius, cy - radius, radius * 2, radius * 2, radius, thickness, color);
	}

	private static void submit(GuiGraphics g, float x, float y, float w, float h, float radius,
							   int from, int to, boolean horizontal, boolean filled,
							   float[] offsets, float[] alphas) {
		if (w <= 0 || h <= 0 || ((from >>> 24) == 0 && (to >>> 24) == 0)) {
			return;
		}
		float r = Math.max(0f, Math.min(radius, Math.min(w, h) / 2f));
		float reach = Math.max(0f, offsets[offsets.length - 1]);
		Matrix3x2f pose = new Matrix3x2f(g.pose());
		int bx = (int) Math.floor(x - reach);
		int by = (int) Math.floor(y - reach);
		ScreenRectangle bounds = new ScreenRectangle(bx, by,
				(int) Math.ceil(x + w + reach) - bx, (int) Math.ceil(y + h + reach) - by)
				.transformMaxBounds(pose);
		ScreenRectangle scissor = g.scissorStack.peek();
		if (scissor != null) {
			bounds = scissor.intersection(bounds);
			if (bounds == null) {
				return;
			}
		}
		g.guiRenderState.submitGuiElement(new RoundedShape(pose, x, y, w, h, r, from, to,
				horizontal, filled, offsets, alphas, scissor, bounds));
	}

	private record RoundedShape(Matrix3x2fc pose, float x, float y, float w, float h, float r,
								int from, int to, boolean horizontal, boolean filled,
								float[] offsets, float[] alphas,
								ScreenRectangle scissorArea, ScreenRectangle bounds)
			implements GuiElementRenderState {
		@Override
		public void buildVertices(VertexConsumer buf) {
			int seg = Math.max(4, Math.min(16, (int) Math.ceil(Math.sqrt(r / pixel()) * 2)));
			float[][] rings = new float[offsets.length][];
			for (int i = 0; i < offsets.length; i++) {
				rings[i] = outlinePoints(seg, Math.max(0f, r + offsets[i]));
			}
			int n = 4 * (seg + 1);
			if (filled) {
				// Horizontal bands joining the mirrored left and right halves of the inner outline
				float[] p = rings[0];
				int bands = 2 * (seg + 1);
				for (int i = 0; i < bands - 1; i++) {
					int l0 = Math.floorMod(seg - i, n);
					int l1 = Math.floorMod(seg - i - 1, n);
					vertex(buf, p, l0, alphas[0]);
					vertex(buf, p, l1, alphas[0]);
					vertex(buf, p, seg + 1 + i + 1, alphas[0]);
					vertex(buf, p, seg + 1 + i, alphas[0]);
				}
			}
			for (int k = 0; k < rings.length - 1; k++) {
				for (int i = 0; i < n; i++) {
					int j = (i + 1) % n;
					vertex(buf, rings[k + 1], i, alphas[k + 1]);
					vertex(buf, rings[k], i, alphas[k]);
					vertex(buf, rings[k], j, alphas[k]);
					vertex(buf, rings[k + 1], j, alphas[k + 1]);
				}
			}
		}

		/** Clockwise outline: top-left, top-right, bottom-right, then bottom-left corner arcs. */
		private float[] outlinePoints(int seg, float radius) {
			float[] out = new float[8 * (seg + 1)];
			int o = 0;
			for (int corner = 0; corner < 4; corner++) {
				float cx = corner == 0 || corner == 3 ? x + r : x + w - r;
				float cy = corner < 2 ? y + r : y + h - r;
				for (int i = 0; i <= seg; i++) {
					double angle = Math.PI + (corner + i / (double) seg) * Math.PI / 2;
					out[o++] = cx + (float) Math.cos(angle) * radius;
					out[o++] = cy + (float) Math.sin(angle) * radius;
				}
			}
			return out;
		}

		private void vertex(VertexConsumer buf, float[] points, int i, float alpha) {
			float px = points[i * 2];
			float py = points[i * 2 + 1];
			float t = horizontal ? (px - x) / w : (py - y) / h;
			int c = mix(from, to, Math.max(0f, Math.min(1f, t)));
			buf.addVertexWith2DPose(pose, px, py).setColor(fade(c, alpha));
		}

		@Override
		public RenderPipeline pipeline() {
			return RenderPipelines.GUI;
		}

		@Override
		public TextureSetup textureSetup() {
			return TextureSetup.noTexture();
		}
	}

	/** Multiplies a colour's alpha. */
	static int fade(int argb, float alpha) {
		int a = Math.round((argb >>> 24) * Math.max(0f, Math.min(1f, alpha)));
		return (a << 24) | (argb & 0xFFFFFF);
	}

	/** Blends two ARGB colours. */
	static int mix(int from, int to, float t) {
		if (from == to) {
			return from;
		}
		int out = 0;
		for (int shift = 0; shift <= 24; shift += 8) {
			int a = (from >>> shift) & 0xFF;
			int b = (to >>> shift) & 0xFF;
			out |= Math.round(a + (b - a) * t) << shift;
		}
		return out;
	}
}
