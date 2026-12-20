package com.flintclient.legacy.mods;

import com.flintclient.client.control.model.mods.PlayerMods;
import com.flintclient.legacy.module.Module;
import com.flintclient.legacy.module.Setting;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * Hurt Cam on 1.8.9, as on every line: the multiplier scales the turns of Minecraft's hurt camera (the tilt when you're hurt and
 * the roll as you die), Hurtcam enabled off drops it all, and the three keys work while you play. 1.8.9's hurt tilt never turns
 * with the hit's direction (its server doesn't send one), which is the Old type, so the type row and the heart blinking row stay
 * out of sight on this line.
 */
public final class HurtCam extends Module {
	public final Setting.Bool shake = bool(PlayerMods.HurtCam.ENABLED);
	public final Setting.Decimal multiplier = decimal(PlayerMods.HurtCam.MULTIPLIER, 100, "");
	public final Setting.Bool heartBlinking = bool(PlayerMods.HurtCam.HEART_BLINK);
	public final Setting.Key toggle = key(PlayerMods.HurtCam.TOGGLE);
	public final Setting.Key plus = key(PlayerMods.HurtCam.PLUS);
	public final Setting.Key minus = key(PlayerMods.HurtCam.MINUS);
	private boolean toggleWas;
	private boolean plusWas;
	private boolean minusWas;
	/** For the dev tour: the last tilt asked for, as Minecraft's and as drawn, and how many hurt-camera frames were skipped. */
	private static float qaRaw = Float.NaN;
	private static float qaDrawn = Float.NaN;
	private static int qaSkipped;

	public HurtCam() {
		super(PlayerMods.HurtCam.ID, "hurt_cam");
	}

	/** Whether Minecraft's hurt camera runs this frame (Hurtcam enabled off: never). */
	public boolean runs() {
		if (enabled() && !shake.on()) {
			qaSkipped++;
			return false;
		}
		return true;
	}

	/** One of the hurt camera's turns, {@code degrees} as Minecraft has it, times the multiplier. */
	public float angle(float degrees) {
		float drawn = enabled() ? degrees * multiplier.decimal() : degrees;
		if (degrees != 0) {
			qaRaw = degrees;
			qaDrawn = drawn;
		}
		return drawn;
	}

	/** Whether the hearts flash this frame (Health bar blinking off: never). */
	public boolean heartBlink(boolean blinking) {
		if (blinking) {
			if (enabled() && !heartBlinking.on()) {
				qaBlinksHidden++;
				return false;
			}
			qaBlinksShown++;
		}
		return blinking;
	}

	/** Dev tour: fails unless the hearts flashed at least {@code shown} frames and were kept still at least {@code hidden}. */
	public static String qaExpectBlinks(int shown, int hidden) {
		String state = "blinksShown=" + qaBlinksShown + " blinksHidden=" + qaBlinksHidden;
		if (qaBlinksShown < shown || qaBlinksHidden < hidden) {
			throw new IllegalStateException("heart blinking: expected shown>=" + shown + " hidden>=" + hidden + ": " + state);
		}
		return state;
	}

	private static int qaBlinksShown;
	private static int qaBlinksHidden;

	@Override
	public void tick() {
		Minecraft mc = Minecraft.getInstance();
		boolean playing = mc.screen == null && mc.player != null;
		boolean t = playing && held(toggle);
		if (t && !toggleWas) {
			shake.set(!shake.on());
			mc.gui.setOverlayMessage("Hurtcam " + (shake.on() ? "\u00a7a\u00a7lON" : "\u00a7c\u00a7lOFF"), false);
		}
		toggleWas = t;
		boolean p = playing && held(plus);
		if (p && !plusWas) {
			step(mc, 10);
		}
		plusWas = p;
		boolean m = playing && held(minus);
		if (m && !minusWas) {
			step(mc, -10);
		}
		minusWas = m;
	}

	private void step(Minecraft mc, int hundredths) {
		multiplier.set(multiplier.value() + hundredths);
		mc.gui.setOverlayMessage("Hurtcam multiplier modified to \u00a73\u00a7l" + String.format(Locale.ROOT, "%.2f", multiplier.decimal()), false);
	}

	private static boolean held(Setting.Key key) {
		int code = key.code();
		return code != 0 && (code > 0 ? Keyboard.isKeyDown(code) : Mouse.isButtonDown(code + 100));
	}

	/** For the dev tour: what the hurt camera did last. */
	public static String qaState() {
		return "raw=" + qaRaw + " drawn=" + qaDrawn + " skipped=" + qaSkipped;
	}

	public static float qaRatio() {
		return Float.isNaN(qaRaw) || qaRaw == 0 ? Float.NaN : qaDrawn / qaRaw;
	}

	public static int qaSkipped() {
		return qaSkipped;
	}

	public static String qaReset() {
		qaRaw = Float.NaN;
		qaDrawn = Float.NaN;
		qaSkipped = 0;
		return "reset";
	}

	/** Dev tour: your hurt animation starts, as a hit's does (on this client only). */
	public static String qaHurt() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null) {
			throw new IllegalStateException("no player");
		}
		mc.player.damagedTime = 10;
		mc.player.damagedTimer = 10;
		return "hurt";
	}

	/** Dev tour: fails unless the last hurt tilt was drawn at {@code ratio} times Minecraft's. */
	public static String qaExpect(float ratio) {
		float r = qaRatio();
		if (Float.isNaN(r) || Math.abs(r - ratio) > 0.01F) {
			throw new IllegalStateException("hurt tilt not at " + ratio + "x: " + qaState());
		}
		return qaState();
	}

	/** Dev tour: fails unless the hurt camera was skipped (Hurtcam enabled off) and no tilt drew since the reset. */
	public static String qaExpectOff() {
		if (qaSkipped == 0 || !Float.isNaN(qaRaw)) {
			throw new IllegalStateException("hurt camera not skipped: " + qaState());
		}
		return qaState();
	}
}
