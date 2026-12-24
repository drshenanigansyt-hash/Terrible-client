package com.terribleclient.client;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.shaders.UniformType;

import net.fabricmc.loader.api.FabricLoader;

import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;

import com.terribleclient.TerribleClient;
import com.terribleclient.client.mixin.RenderTypeAccessor;

/**
 * No-depth-test clones of the vanilla LINES and DEBUG_FILLED_BOX render types,
 * so ESP boxes stay visible through terrain (e.g. underground players/containers
 * seen from the surface). Built by cloning the vanilla pipelines and changing
 * only the depth test. Falls back to the vanilla types on any failure, and
 * whenever Iris is loaded (Iris rewrites pipelines, making clones risky there).
 */
public final class ThroughWallLines {
	private ThroughWallLines() {
	}

	private static RenderType cachedLines;
	private static RenderType cachedFilled;
	private static boolean triedLines;
	private static boolean triedFilled;

	public static synchronized RenderType get() {
		return resolve(true);
	}

	public static synchronized RenderType getFilled() {
		return resolve(false);
	}

	private static RenderType resolve(boolean lines) {
		boolean tried = lines ? triedLines : triedFilled;
		RenderType cached = lines ? cachedLines : cachedFilled;
		if (!tried) {
			if (lines) {
				triedLines = true;
			} else {
				triedFilled = true;
			}
			if (FabricLoader.getInstance().isModLoaded("iris")) {
				TerribleClient.LOGGER.info("Iris detected: through-wall {} disabled, using vanilla depth-tested type",
						lines ? "lines" : "filled box");
				cached = null;
			} else {
				try {
					cached = createClone(
							lines ? RenderPipelines.LINES : RenderPipelines.DEBUG_FILLED_BOX,
							lines ? "through_wall_lines" : "through_wall_filled",
							lines ? "terribleclient_through_wall_lines" : "terribleclient_through_wall_filled");
				} catch (Throwable t) {
					TerribleClient.LOGGER.warn("Could not create through-wall {} render type, falling back to vanilla type",
							lines ? "lines" : "filled box", t);
					cached = null;
				}
			}
			if (lines) {
				cachedLines = cached;
			} else {
				cachedFilled = cached;
			}
		}
		if (cached != null) {
			return cached;
		}
		return lines ? RenderTypes.LINES : RenderTypes.debugFilledBox();
	}

	private static RenderType createClone(RenderPipeline src, String location, String name) {
		RenderPipeline.Builder b = RenderPipeline.builder()
				.withLocation(TerribleClient.id(location))
				.withVertexShader(src.getVertexShader())
				.withFragmentShader(src.getFragmentShader())
				.withVertexFormat(src.getVertexFormat(), src.getVertexFormatMode())
				.withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
				.withPolygonMode(src.getPolygonMode())
				.withCull(src.isCull())
				.withDepthWrite(src.isWriteDepth())
				.withColorWrite(src.isWriteColor(), src.isWriteAlpha())
				.withDepthBias(src.getDepthBiasConstant(), src.getDepthBiasScaleFactor());
		src.getBlendFunction().ifPresentOrElse(b::withBlend, b::withoutBlend);
		for (String sampler : src.getSamplers()) {
			b.withSampler(sampler);
		}
		for (RenderPipeline.UniformDescription u : src.getUniforms()) {
			// Texture format is only legal for texel-buffer uniforms
			if (u.type() == UniformType.TEXEL_BUFFER) {
				b.withUniform(u.name(), u.type(), u.textureFormat());
			} else {
				b.withUniform(u.name(), u.type());
			}
		}
		for (String flag : src.getShaderDefines().flags()) {
			b.withShaderDefine(flag);
		}
		src.getShaderDefines().values().forEach((defName, value) -> {
			try {
				b.withShaderDefine(defName, Integer.parseInt(value));
				return;
			} catch (NumberFormatException ignored) {
			}
			try {
				b.withShaderDefine(defName, Float.parseFloat(value));
			} catch (NumberFormatException ignored) {
			}
		});
		RenderPipeline pipeline = b.build();
		RenderSetup setup = RenderSetup.builder(pipeline).createRenderSetup();
		return RenderTypeAccessor.terribleclient$create(name, setup);
	}
}
