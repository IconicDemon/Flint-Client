package com.flintclient.legacy.mods;

import com.flintclient.client.control.feature.Features;
import com.flintclient.legacy.module.HudBackend;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;

/**
 * Your speed in blocks a second: where you are at the end of each client tick goes to the shared {@code SpeedTracker}, as 26.x's
 * tick does, and the shared view shows it. The 1.8.9 backend of Momentum (1.8.9 always ticks at 20 a second).
 */
public final class Momentum extends HudBackend {
	public Momentum() {
		super("momentum", "speedmeter");
	}

	@Override
	public void tick() {
		LocalClientPlayerEntity p = Minecraft.getInstance().player;
		if (p == null) {
			Features.SPEED.reset();
			return;
		}
		Features.SPEED.sample(p.x, p.y, p.z, 20.0F);
	}

	@Override
	protected void onDisable() {
		Features.SPEED.reset();
	}
}
