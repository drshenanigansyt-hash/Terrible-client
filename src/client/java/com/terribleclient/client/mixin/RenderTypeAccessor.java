package com.terribleclient.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;

/** Exposes the package-private RenderType.create factory needed for a custom through-wall lines type. */
@Mixin(RenderType.class)
public interface RenderTypeAccessor {
	@Invoker("create")
	static RenderType terribleclient$create(String name, RenderSetup setup) {
		throw new AssertionError();
	}
}
