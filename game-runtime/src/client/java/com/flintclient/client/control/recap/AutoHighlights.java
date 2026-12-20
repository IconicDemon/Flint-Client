package com.flintclient.client.control.recap;

import com.flintclient.client.FlintLog;
import com.flintclient.client.control.feature.Features;
import com.flintclient.client.control.feature.Mods;
import com.flintclient.client.control.feature.clips.ClipService;
import com.flintclient.client.control.feature.fight.FightLog;
import com.flintclient.client.control.feature.fight.FightReport;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.ClipMods.Recap;
import com.flintclient.client.control.model.mods.TrainingMods.FightHighlights;

/**
 * Fight Highlights: when a fight worth keeping ends (a win, a big combo, or every reviewed fight, as chosen), Recap keeps it
 * by itself, as if the Save clip key had been pressed then, and names it for what happened ("Won vs Steve · 6-hit combo").
 * Quietly: no notice over the game; the clip is in Recap's library. Only while Recap records (its card on, on a line and PC
 * where it can). Hears {@link FightLog}; the save and the rename run on the engine's own threads. Render thread.
 */
public final class AutoHighlights {
	private static boolean listening;
	private static int index = -1;
	/** QA: the last title asked for, and what became of it. */
	private static volatile String qaLast = "none";

	private AutoHighlights() {
	}

	/** Starts listening to the fight log (once; Fight Review's frame driver calls it). */
	public static void listen() {
		if (!listening) {
			listening = true;
			FightLog.SHARED.listen(AutoHighlights::fight);
		}
	}

	static void fight(FightReport report) {
		if (!com.flintclient.client.FlintFeatures.RECAP) {
			return;
		}
		if (index < 0) {
			index = Mods.index(FightHighlights.ID);
		}
		if (!Mods.on(index)) {
			return;
		}
		ModuleState state = Mods.state(index);
		if (!keep(state.option(FightHighlights.KEEP), state.integer(FightHighlights.MIN_COMBO), state.bool(FightHighlights.PLAYERS_ONLY), report)) {
			return;
		}
		ClipService e = Recaps.engine();
		if (e == null || !Recaps.recording()) {
			qaLast = "not recording";
			return;
		}
		int length = Recaps.settings().integer(Recap.LENGTH);
		long since = Math.max(0, Features.nowMs() - FightLog.SHARED.latestLastHitAt());
		// The whole fight, a little lead-in, and the moments since it ended; never more than Recap keeps.
		int seconds = (int) Math.clamp((report.durationMs + since) / 1000 + 4, 8, Math.max(8, length));
		String title = title(report);
		qaLast = "saving " + seconds + " s: " + title;
		try {
			e.saveLast(seconds).thenCompose(clip -> e.rename(clip.id(), title)).whenComplete((clip, error) -> {
				if (error != null) {
					qaLast = "failed: " + error;
					FlintLog.LOGGER.warn("Flint: Fight Highlights couldn't keep a fight: {}", error.toString());
				} else {
					qaLast = "saved: " + clip.title();
				}
			});
		} catch (RuntimeException | LinkageError ex) {
			qaLast = "failed: " + ex;
			FlintLog.LOGGER.warn("Flint: Fight Highlights couldn't keep a fight", ex);
		}
	}

	/** Whether {@code report} is one to keep: option 0 wins, 1 wins and big combos, 2 every reviewed fight. */
	static boolean keep(int option, int minCombo, boolean playersOnly, FightReport report) {
		if (playersOnly && !report.opponentPlayer) {
			return false;
		}
		return switch (option) {
			case 0 -> report.won;
			case 1 -> report.won || report.bestCombo >= minCombo;
			default -> true;
		};
	}

	/** "Won vs Steve · 6-hit combo", "Fight vs Steve · 11 hits to 4"... */
	static String title(FightReport r) {
		StringBuilder b = new StringBuilder(r.won ? "Won" : "Fight");
		if (!r.opponentName.isEmpty()) {
			b.append(" vs ").append(r.opponentName);
		}
		if (r.bestCombo >= 3) {
			b.append(" · ").append(r.bestCombo).append("-hit combo");
		} else {
			b.append(" · ").append(r.landed).append(" hits to ").append(r.taken);
		}
		return b.toString();
	}

	/** QA: what the last highlight came to. */
	public static String qaLast() {
		return qaLast;
	}
}
