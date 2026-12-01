package com.flintclient.legacy.mods;

import com.flintclient.client.control.model.mods.MoreHudMods;
import com.flintclient.legacy.Flint;
import com.flintclient.legacy.module.HudBackend;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import net.minecraft.entity.living.LivingEntity;

/**
 * How well you jump-reset a hit: the ticks between being hit and jumping (0 perfect, negative early, positive late), judged as
 * 26.x judges it. A hit is the hurt animation starting (1.8.9's damage status sets it to its full length before your tick), a
 * jump is {@code LivingEntity.jump} for you ({@code LivingEntityMixin}). The shared view shows the result. The 1.8.9 backend of
 * Jump Reset.
 */
public final class JumpReset extends HudBackend {
	private static int hurtTick = Integer.MIN_VALUE / 2;
	private static int jumpTick = Integer.MIN_VALUE / 2;
	private static boolean judged = true;
	private static int result;
	private static long resultAt;
	private static int lastHurtTime;

	public JumpReset() {
		super("jump_reset", "jumpreset");
	}

	/** Each client tick (before your own tick): a hurt animation that just started is a hit. */
	@Override
	public void tick() {
		LocalClientPlayerEntity p = Minecraft.getInstance().player;
		if (p == null) {
			return;
		}
		int now = p.damagedTimer;
		if (now > 0 && now == p.damagedTime && now != lastHurtTime) {
			hurt(p.ticks);
		}
		lastHurtTime = now;
	}

	private void hurt(int ticks) {
		hurtTick = ticks + 1;
		judged = false;
		// A jump before the hit (early) is judged now; a later one when it happens.
		if (hurtTick - jumpTick <= state().integer(MoreHudMods.JumpReset.MAX_TICKS) && jumpTick <= hurtTick) {
			judge(jumpTick - hurtTick);
		}
	}

	/** From {@code LivingEntity.jump}: you jumped (other entities are ignored). */
	public static void jumped(LivingEntity entity) {
		Minecraft mc = Minecraft.getInstance();
		if (entity != mc.player || !Flint.ready()) {
			return;
		}
		JumpReset m = Flint.modules().jumpReset;
		if (!m.enabled()) {
			return;
		}
		jumpTick = entity.ticks;
		if (!judged && jumpTick - hurtTick >= 0 && jumpTick - hurtTick <= m.state().integer(MoreHudMods.JumpReset.MAX_TICKS)) {
			judge(jumpTick - hurtTick);
		}
	}

	private static void judge(int ticks) {
		judged = true;
		result = ticks;
		resultAt = System.nanoTime();
	}

	public static int result() {
		return result;
	}

	public static long resultAt() {
		return resultAt;
	}

	/** QA: a judged result of {@code ticks}, as a hit and a jump that far apart would give. */
	public static void qaJudge(int ticks) {
		judge(ticks);
	}
}
