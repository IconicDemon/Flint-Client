package com.flintclient.legacy.mods;

import com.flintclient.client.control.feature.HurtTints;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.PlayerMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.LocalClientPlayerEntity;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.client.render.texture.DynamicTexture;
import net.minecraft.client.render.vertex.BufferBuilder;
import net.minecraft.client.render.vertex.DefaultVertexFormat;
import net.minecraft.client.render.vertex.Tesselator;
import net.minecraft.entity.Entity;
import net.minecraft.entity.FishingBobberEntity;
import net.minecraft.entity.living.LivingEntity;
import net.minecraft.entity.living.effect.StatusEffect;
import net.minecraft.entity.projectile.ArrowEntity;
import net.minecraft.entity.projectile.ThrownEntity;
import net.minecraft.resource.Identifier;
import net.minecraft.util.math.Box;

/**
 * Damage Tint on 1.8.9: the hurt tint (a hurt player or mob flashes in your colour instead of Minecraft's red, for the tint time,
 * fading out if you like; 1.8.9's servers only tell a hit, and a critical one by its particles, so the other kinds are worked out
 * from what is around the entity as the hurt comes: a projectile, a swing, your landing, burning, your poison), and the screen's edges in the tint colour while your health is under Show below (stronger the lower it is),
 * and a short flash each time you're hurt; the same soft vignette (clear in the middle, gathering at the edges and corners) and
 * the same strengths as on every line, drawn in the HUD just before the hotbar (F1 hides it with the HUD).
 */
public final class DamageTint extends Module {
	private static final int SIZE = 128;
	public final Setting.Color color = color(PlayerMods.DamageTint.COLOR);
	public final Setting.Int intensity = integer(PlayerMods.DamageTint.INTENSITY);
	public final Setting.Int below = integer(PlayerMods.DamageTint.BELOW);
	public final Setting.Bool onHurt = bool(PlayerMods.DamageTint.ON_HURT);
	public final Setting.Bool vignetteOn = bool(PlayerMods.DamageTint.VIGNETTE);
	public final Setting.Bool entity = bool(PlayerMods.DamageTint.ENTITY);
	public final Setting.Color entityColor = color(PlayerMods.DamageTint.ENTITY_COLOR);
	public final Setting.Int entityOpacity = integer(PlayerMods.DamageTint.ENTITY_OPACITY);
	public final Setting.Bool fade = bool(PlayerMods.DamageTint.FADE);
	public final Setting.Int fadeTime = integer(PlayerMods.DamageTint.FADE_TIME);
	public final Setting.Choice dying = option(PlayerMods.DamageTint.DYING);
	public final Setting.Bool perType = bool(PlayerMods.DamageTint.PER_TYPE);
	public final Setting.Color hitColor = color(PlayerMods.DamageTint.HIT_COLOR);
	public final Setting.Color critColor = color(PlayerMods.DamageTint.CRIT_COLOR);
	public final Setting.Color projectileColor = color(PlayerMods.DamageTint.PROJECTILE_COLOR);
	public final Setting.Color fallColor = color(PlayerMods.DamageTint.FALL_COLOR);
	public final Setting.Color fireColor = color(PlayerMods.DamageTint.FIRE_COLOR);
	public final Setting.Color magicColor = color(PlayerMods.DamageTint.MAGIC_COLOR);
	public final Setting.Color explosionColor = color(PlayerMods.DamageTint.EXPLOSION_COLOR);
	public final Setting.Color otherColor = color(PlayerMods.DamageTint.OTHER_COLOR);
	/** Your last fall (blocks) and the tick you landed from it, for a fall hurt that follows. */
	private float falling;
	private int landedAt = Integer.MIN_VALUE;
	private Identifier vignette;
	/** The entity whose hurt tint Minecraft is setting up now, its tint's fade step and colour (ARGB, alpha the strength). */
	private LivingEntity current;
	private int currentStep = HurtTints.NONE;
	private int currentColor;

	public DamageTint() {
		super(PlayerMods.DamageTint.ID, "damage_tint");
	}

	private Object world;

	@Override
	public void tick() {
		// A new world (a world change, a new server) starts the table of hurts empty.
		Object level = Minecraft.getInstance().world;
		if (level != world) {
			world = level;
			HurtTints.clear();
		}
		LocalClientPlayerEntity player = Minecraft.getInstance().player;
		if (player != null && enabled() && entity.on()) {
			// Your falls, so a fall hurt just after landing is told apart.
			if (player.fallDistance > 0) {
				falling = Math.max(falling, player.fallDistance);
			} else if (player.onGround) {
				if (falling > 3.0F) {
					landedAt = player.ticks;
				}
				falling = 0;
			}
		}
	}

	/** The server's entity event {@code id} for {@code e}: 2 is a hurt. */
	public void event(LivingEntity e, byte id) {
		if (id == 2 && enabled() && entity.on() && e.world != null && e.world.isClient) {
			HurtTints.hurt(e.getNetworkId(), e.ticks, guess(e));
		}
	}

	/** 1.8.9's server only says "hurt": the kind, from what is around {@code e} as it comes ({@link HurtTints#guess}). */
	private int guess(LivingEntity e) {
		try {
			Box box = e.getShape();
			boolean projectile = !e.world.getEntitiesOfType(ArrowEntity.class, box.grown(1.5, 1.5, 1.5)).isEmpty()
				|| !e.world.getEntitiesOfType(ThrownEntity.class, box.grown(1.5, 1.5, 1.5)).isEmpty()
				|| !e.world.getEntitiesOfType(FishingBobberEntity.class, box.grown(1.5, 1.5, 1.5)).isEmpty();
			boolean swung = false;
			for (LivingEntity near : e.world.getEntitiesOfType(LivingEntity.class, box.grown(5, 5, 5))) {
				if (near != e && near.armSwinging) {
					swung = true;
					break;
				}
			}
			LocalClientPlayerEntity player = Minecraft.getInstance().player;
			boolean self = e == player;
			boolean fell = self && e.ticks - landedAt >= 0 && e.ticks - landedAt <= 3;
			boolean magic = self && (player.hasStatusEffect(StatusEffect.POISON) || player.hasStatusEffect(StatusEffect.WITHER));
			return HurtTints.guess(projectile, swung, fell, e.isOnFire(), magic);
		} catch (RuntimeException ex) {
			return HurtTints.HIT;
		}
	}

	/** The server showed critical hit particles on {@code e}: its hit was a critical one. */
	public void crit(Entity e) {
		if (e != null && enabled() && entity.on()) {
			HurtTints.crit(e.getNetworkId(), e.ticks);
		}
	}

	/** Minecraft starts setting up {@code e}'s overlay colour (its hurt tint) this frame. */
	public void begin(LivingEntity e, float tickDelta) {
		current = null;
		currentStep = HurtTints.NONE;
		if (!enabled() || !entity.on()) {
			return;
		}
		current = e;
		ModuleState s = state();
		currentStep = HurtTints.step(s, e.getNetworkId(), e.ticks, tickDelta, e.damagedTimer, Math.max(1, e.damagedTime), e.deathTicks > 0);
		if (currentStep != HurtTints.NONE) {
			int strength = Math.round(255 * HurtTints.strength(s, currentStep));
			int kind = HurtTints.kind(e.getNetworkId());
			currentColor = strength << 24 | HurtTints.rgb(s, kind);
			TINTED[kind]++;
		}
	}

	/** Minecraft's hurt timer (or death time, {@code death}) as read for the tint: above 0 while the tint shows. */
	public int hurtTimer(LivingEntity e, int value, boolean death) {
		if (current != e) {
			return value;
		}
		if (death) {
			// The death animation's own tint is decided with the hurt one below.
			return 0;
		}
		return currentStep == HurtTints.NONE ? 0 : 1;
	}

	private static final int[] TINTED = new int[HurtTints.KINDS];

	/** For the dev tour: tinted draws by kind since the last call. */
	public static String qaProbe() {
		String out = "tinted=" + java.util.Arrays.toString(TINTED);
		java.util.Arrays.fill(TINTED, 0);
		return out;
	}

	/** One part of the hurt tint (0 red, 1 green, 2 blue, 3 strength), else {@code original}. */
	public float part(int index, float original) {
		if (current == null || currentStep == HurtTints.NONE) {
			return original;
		}
		switch (index) {
			case 0:
				return ((currentColor >> 16) & 255) / 255F;
			case 1:
				return ((currentColor >> 8) & 255) / 255F;
			case 2:
				return (currentColor & 255) / 255F;
			default:
				return (currentColor >>> 24) / 255F;
		}
	}

	public void draw(int width, int height, float tickDelta) {
		if (!vignetteOn.on()) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		LocalClientPlayerEntity player = mc.player;
		if (player == null) {
			return;
		}
		float health = player.getHealth();
		float limit = below.value() * 2.0F;
		float strength = health < limit ? 1 - health / limit : 0;
		if (onHurt.on() && player.damagedTimer > 0 && player.damagedTime > 0) {
			// Minecraft's hurt time counts down from its start over half a second: the flash fades with it.
			strength = Math.max(strength, 0.6F * Math.max(0, (player.damagedTimer - tickDelta) / player.damagedTime));
		}
		if (strength <= 0.01F || health <= 0) {
			return;
		}
		float alpha = Math.min(1, strength * Math.min(1, intensity.value() / 100.0F * 1.6F));
		if (alpha <= 0) {
			return;
		}
		int rgb = color.rgb();
		mc.getTextureManager().bind(texture(mc));
		GlStateManager.enableBlend();
		GlStateManager.disableAlphaTest();
		GlStateManager.blendFuncSeparate(770, 771, 1, 0);
		GlStateManager.depthMask(false);
		GlStateManager.color4f(((rgb >> 16) & 255) / 255F, ((rgb >> 8) & 255) / 255F, (rgb & 255) / 255F, alpha);
		Tesselator tesselator = Tesselator.getInstance();
		BufferBuilder buffer = tesselator.getBuffer();
		buffer.begin(7, DefaultVertexFormat.POSITION_TEX);
		buffer.vertex(0, height, -90).texture(0.0, 1.0).nextVertex();
		buffer.vertex(width, height, -90).texture(1.0, 1.0).nextVertex();
		buffer.vertex(width, 0, -90).texture(1.0, 0.0).nextVertex();
		buffer.vertex(0, 0, -90).texture(0.0, 0.0).nextVertex();
		tesselator.end();
		GlStateManager.depthMask(true);
		GlStateManager.color4f(1, 1, 1, 1);
		GlStateManager.enableAlphaTest();
	}

	/** A white radial fade (transparent in the middle, opaque at the corners), made once and smoothly stretched. */
	private Identifier texture(Minecraft mc) {
		if (vignette == null) {
			DynamicTexture texture = new DynamicTexture(SIZE, SIZE);
			int[] pixels = texture.getPixels();
			for (int y = 0; y < SIZE; y++) {
				for (int x = 0; x < SIZE; x++) {
					float dx = (x + 0.5F) / (SIZE / 2.0F) - 1;
					float dy = (y + 0.5F) / (SIZE / 2.0F) - 1;
					float d = (float) Math.sqrt((dx * dx + dy * dy) / 2);
					float t = Math.max(0, Math.min(1, (d - 0.35F) / 0.65F));
					int a = Math.round(255 * t * t * (3 - 2 * t));
					pixels[y * SIZE + x] = a << 24 | 0xFFFFFF;
				}
			}
			texture.upload();
			vignette = new Identifier("flintclient", "damage_vignette");
			mc.getTextureManager().register(vignette, texture);
		}
		return vignette;
	}
}
