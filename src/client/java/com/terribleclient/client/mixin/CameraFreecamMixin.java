package com.terribleclient.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import com.terribleclient.client.Freecam;
import com.terribleclient.client.Settings;

@Mixin(Camera.class)
public abstract class CameraFreecamMixin {
	@Shadow
	protected abstract void setPosition(Vec3 position);

	@Shadow
	protected abstract void setRotation(float yaw, float pitch);

	@Inject(method = "setup", at = @At("TAIL"))
	private void terribleclient$freecam(Level level, Entity entity, boolean thirdPerson,
										boolean inverseView, float partialTicks, CallbackInfo ci) {
		if (!Settings.freecam || Freecam.position() == null) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null) {
			return;
		}
		this.setPosition(Freecam.position());
		this.setRotation(mc.player.getYRot(), mc.player.getXRot());
	}
}
