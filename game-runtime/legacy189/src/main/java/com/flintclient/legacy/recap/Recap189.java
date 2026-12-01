package com.flintclient.legacy.recap;

import com.flintclient.client.control.feature.clips.Clips;
import com.flintclient.client.control.feature.clips.RecapEngine;
import com.flintclient.client.control.recap.Recaps;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import net.minecraft.client.options.KeyBinding;
import net.minecraft.client.options.ServerListEntry;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jspecify.annotations.Nullable;
import org.lwjgl.input.Keyboard;

/**
 * Recap on 1.8.9: the link between the shared clips engine ({@link RecapEngine}, {@link Clips#service()}), the shared Recap UI
 * ({@link Recaps}: the card's settings, the save and its notice) and this game. Each frame, right before the buffer swap, the
 * engine hears whether a world is open and the frame grab ({@link RecapGrab189}) feeds its intake; the Save clip key is a
 * Minecraft key binding ("Save Recap", F8, under Flint Client in Controls, kept in step with the card's Save clip setting by
 * {@code Flint.syncKeys}). Render thread (1.8.9's one game thread).
 */
public final class Recap189 {
	private static final Logger LOG = LogManager.getLogger("Flint");
	private static @Nullable KeyBinding saveKey;
	private static @Nullable RecapEngine engine;
	private static boolean failed;

	private Recap189() {
	}

	/** Fabric's start: the engine (cheap: reads one small file; FFmpeg loads on Recap's worker when the buffer first starts). */
	public static void install(Path gameDir, Path configDir) {
		try {
			engine = RecapEngine.install(gameDir, configDir, "1.8.9", Recap189::server);
			// This line's key binding saves (Recaps.saveClip): the engine's own key watch stays out of it.
			Clips.keyHandledByUi = true;
			// POV export's frame copy on this line (the POV viewer calls it after each re-rendered world).
			PovGrab189.install();
		} catch (RuntimeException | LinkageError e) {
			LOG.warn("Flint: Recap couldn't start", e);
		}
	}

	/** Where the player is, for a clip's details. */
	private static String server() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.isIntegratedServerRunning()) {
			return "singleplayer";
		}
		ServerListEntry entry = mc.getCurrentServerEntry();
		return entry != null && entry.ip != null ? entry.ip : "";
	}

	/** The Save clip key binding (made on first use: Minecraft may read its options before Flint starts). */
	public static synchronized KeyBinding saveKey() {
		if (saveKey == null) {
			saveKey = new KeyBinding("Save Recap", Keyboard.KEY_F8, com.flintclient.legacy.Flint.KEY_CATEGORY);
		}
		return saveKey;
	}

	/** Right before the buffer swap: the engine's tick, then the frame grab into its intake (unless the QA probe holds it). */
	public static void beforePresent(Minecraft mc, int width, int height) {
		RecapEngine e = engine;
		if (e != null && !failed) {
			try {
				e.tick(mc.world != null && !Clips.povExporting());
				if (!(RecapGrab189.intake() instanceof RecapProbe189)) {
					RecapGrab189.intake(e);
				}
			} catch (RuntimeException | LinkageError ex) {
				failed = true;
				RecapGrab189.intake(null);
				LOG.warn("Flint: Recap stopped after an error", ex);
			}
		}
		RecapGrab189.beforePresent(width, height);
	}

	/** Every client tick: the card's settings to the engine (a revision compare unless they changed). */
	public static void tick() {
		if (engine != null && !failed) {
			Recaps.sync();
		}
	}

	/** After Minecraft handled this tick's input (so only while playing, no screen open): the Save clip key saves. */
	public static void afterInput(Minecraft mc) {
		KeyBinding key = saveKey;
		if (key == null) {
			return;
		}
		while (key.consumeClick()) {
			if (mc.world != null && mc.screen == null) {
				Recaps.saveClip(card -> mc.executeTask(() -> notice(card)));
			}
		}
	}

	// ---------- QA (tours call these by name: 1.8.9's QA mod passes int, boolean and String arguments) ----------

	public static String qaStatus() {
		return RecapEngine.qaStatus() + " grab=" + RecapGrab189.width() + "x" + RecapGrab189.height() + " delivered=" + RecapGrab189.delivered
			+ " dropped=" + RecapGrab189.dropped + " unsupported=" + RecapGrab189.unsupported() + " grabAvgMs="
			+ String.format(java.util.Locale.ROOT, "%.3f", RecapGrab189.cpuNanos / 1e6 / Math.max(1, RecapGrab189.calls)) + " grabMaxMs="
			+ String.format(java.util.Locale.ROOT, "%.3f", RecapGrab189.maxNanos / 1e6);
	}

	/** Opens the Right Shift menu as its key does. */
	public static String qaOpenMenu() {
		com.flintclient.client.control.ControlCenter.requestOpen(null);
		return "menu";
	}

	public static String qaVideo(String resolution, int fps) {
		return RecapEngine.qaVideo(resolution, fps);
	}

	public static String qaSave(int seconds) {
		return RecapEngine.qaSave(seconds);
	}

	/** Presses the Save clip key's path (Recaps.saveClip with the notice), as F8 does. */
	public static String qaSaveKey() {
		Minecraft mc = Minecraft.getInstance();
		Recaps.saveClip(card -> mc.executeTask(() -> {
			LOG.info("Recap notice: {} {} / {}", card.phase(), card.title(), card.subtitle());
			notice(card);
		}));
		return "save key";
	}

	/** Recap's clip card ({@code FriendNotices189}'s cards, as the Friends ones). */
	private static void notice(com.flintclient.client.render.NoticeCard.Recap card) {
		try {
			com.flintclient.legacy.FriendNotices189.postRecap(card);
		} catch (RuntimeException e) {
			LOG.debug("Flint Recap: couldn't show a notice", e);
		}
	}
}
