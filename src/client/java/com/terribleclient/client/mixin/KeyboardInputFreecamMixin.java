package com.terribleclient.client.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;

import com.terribleclient.client.Settings;

/**
 * While freecam is active, zero the local player's movement input so the body
 * stays put (mouse look still rotates the player in place, which drives the
 * free camera). This sends the same idle player-input packet vanilla sends.
 */
@Mixin(KeyboardInput.class)
public abstract class KeyboardInputFreecamMixin {
	@Shadow
	public Input keyPresses;

	@Shadow
	protected Vec2 moveVector;

	@Inject(method = "tick", at = @At("TAIL"))
	private void terribleclient$freezePlayer(CallbackInfo ci) {
		if (Settings.freecam) {
			this.keyPresses = Input.EMPTY;
			this.moveVector = Vec2.ZERO;
		}
	}
}
