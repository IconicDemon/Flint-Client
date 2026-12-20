package com.flintclient.legacy.mods;

import com.flintclient.client.control.model.mods.PlayerMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiElement;
import net.minecraft.entity.Entity;
import net.minecraft.entity.living.player.PlayerEntity;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * Health Indicators on 1.8.9, as on every line: other players' health and absorption as the server sends them, as Minecraft's
 * own hearts above their nametag, up to 64 blocks away; ten to a row with Heart stacking (the rows closer together the more
 * there are), else one row; raised by the heart offset. Walls hide them (drawn with the name's depth test), invisible players get
 * none. Its keys toggle stacking and nudge the offset, and say so on the action bar.
 */
public final class HealthIndicators extends Module {
	public final Setting.Bool stacking = bool(PlayerMods.HealthIndicators.STACKING);
	public final Setting.Int offset = integer(PlayerMods.HealthIndicators.OFFSET);
	public final Setting.Key stackingKey = key(PlayerMods.HealthIndicators.STACKING_KEY);
	public final Setting.Key increaseKey = key(PlayerMods.HealthIndicators.INCREASE_KEY);
	public final Setting.Key decreaseKey = key(PlayerMods.HealthIndicators.DECREASE_KEY);
	private static final GuiElement GUI = new GuiElement();
	private boolean stackingDown;
	private boolean increaseDown;
	private boolean decreaseDown;
	// For the QA tour: the last player whose hearts were drawn, and how many.
	private static volatile String lastPlayer = "";
	private static volatile int lastHearts;
	private static volatile int drawn;

	public HealthIndicators() {
		super(PlayerMods.HealthIndicators.ID, "health_indicators");
	}

	@Override
	public void tick() {
		Minecraft mc = Minecraft.getInstance();
		if (!enabled() || mc.player == null || mc.screen != null) {
			return;
		}
		boolean s = down(stackingKey);
		if (s && !stackingDown) {
			boolean next = !stacking.on();
			stacking.set(next);
			mc.gui.setOverlayMessage("Heart Stacking " + (next ? "Enabled" : "Disabled"), false);
		}
		stackingDown = s;
		boolean up = down(increaseKey);
		if (up && !increaseDown) {
			nudge(mc, 1);
		}
		increaseDown = up;
		boolean dn = down(decreaseKey);
		if (dn && !decreaseDown) {
			nudge(mc, -1);
		}
		decreaseDown = dn;
	}

	private void nudge(Minecraft mc, int by) {
		int next = PlayerMods.HealthIndicators.OFFSET.clamp(offset.value() + by);
		offset.set(next);
		mc.gui.setOverlayMessage("Heart Offset: " + next, false);
	}

	/** A key the dev-only QA tour holds down (LWJGL 2 reads only the real keyboard), or 0. */
	public static int qaHeld;

	private static boolean down(Setting.Key key) {
		int code = key.code();
		return code != 0 && code == qaHeld || code != 0 && (code > 0 ? Keyboard.isKeyDown(code) : Mouse.isButtonDown(code + 100));
	}

	/**
	 * In a nametag's space (after its name is drawn, the name's depth test on): {@code entity}'s hearts above the name, when it is
	 * another player you can see within 64 blocks. {@code nameY} is where the name's text was drawn. Returns the top of what is drawn over the name (the hearts' top, else {@code nameY}).
	 */
	public int draw(Entity entity, int nameY) {
		Minecraft mc = Minecraft.getInstance();
		if (!enabled() || !(entity instanceof PlayerEntity) || mc.player == null || entity == mc.player || entity.isInvisibleTo(mc.player)
			|| entity.squaredDistanceTo(mc.player) > 4096.0) {
			return nameY;
		}
		PlayerEntity player = (PlayerEntity) entity;
		int healthRed = MathHelper.ceil(player.getHealth());
		int maxHealth = MathHelper.ceil(player.getMaxHealth());
		int healthYellow = MathHelper.ceil(player.getAbsorption());
		int heartsRed = MathHelper.ceil(healthRed / 2.0F);
		boolean lastRedHalf = (healthRed & 1) == 1;
		int heartsNormal = MathHelper.ceil(maxHealth / 2.0F);
		int heartsYellow = MathHelper.ceil(healthYellow / 2.0F);
		boolean lastYellowHalf = (healthYellow & 1) == 1;
		int heartsTotal = heartsNormal + heartsYellow;
		if (heartsTotal <= 0) {
			return nameY;
		}
		int heartsPerRow = stacking.on() ? 10 : heartsTotal;
		int rowsTotal = (heartsTotal + heartsPerRow - 1) / heartsPerRow;
		int rowOffset = Math.max(10 - (rowsTotal - 2), 3);
		int pixelsTotal = Math.min(heartsTotal, heartsPerRow) * 8 + 1;
		int left = -pixelsTotal / 2;
		// The bottom of the first row: two pixels over the name's plate, raised by the offset.
		int bottom = nameY - 2 - offset.value();
		net.minecraft.client.render.platform.GlStateManager.color4f(1.0F, 1.0F, 1.0F, 1.0F);
		mc.getTextureManager().bind(GuiElement.ICONS_LOCATION);
		for (int heart = 0; heart < heartsTotal; heart++) {
			int row = heart / heartsPerRow;
			int col = heart % heartsPerRow;
			int x = left + col * 8;
			int y = bottom - 9 - row * rowOffset;
			GUI.drawTexture(x, y, 16, 0, 9, 9);
			if (heart < heartsRed) {
				GUI.drawTexture(x, y, lastRedHalf && heart == heartsRed - 1 ? 61 : 52, 0, 9, 9);
			} else if (heart >= heartsNormal) {
				GUI.drawTexture(x, y, lastYellowHalf && heart == heartsTotal - 1 ? 169 : 160, 0, 9, 9);
			}
		}
		lastPlayer = player.getName();
		lastHearts = heartsTotal;
		drawn++;
		return bottom - 9 - (rowsTotal - 1) * rowOffset;
	}

	/** QA: the last player whose hearts were drawn, how many, and how many times. */
	public static String qaState() {
		return "player=" + lastPlayer + " hearts=" + lastHearts + " drawn=" + drawn;
	}

	public static String qaPlayer() {
		return lastPlayer;
	}

	public static int qaDrawn() {
		return drawn;
	}
}
