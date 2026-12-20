package com.flintclient.client.control.hud.render;

import com.flintclient.client.control.feature.Features;
import com.flintclient.client.control.feature.Mods;
import com.flintclient.client.control.feature.fight.FightHistory;
import com.flintclient.client.control.feature.fight.FightLog;
import com.flintclient.client.control.feature.fight.FightReport;
import com.flintclient.client.control.feature.lag.LagSource;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.TrainingMods;
import com.flintclient.client.perf.FrameStats;
import com.flintclient.client.platform.HudData;
import com.flintclient.client.render.Palette;
import org.jspecify.annotations.Nullable;

/**
 * Fight Review's card and Lag Source's notice, and the one per-frame step that feeds both engines from the game
 * ({@link #frame}): your sprint to the fight log (which Fight Review shows and Fight Progress keeps), frame times, the window and
 * the server's numbers to Lag Source. Each engine runs only while a module that needs it is on; with them all off a frame costs a
 * few field reads. Render thread.
 */
final class TrainingViews {
	private static final int YOURS = 0xFFF28C28;
	private static final int THEIRS = 0xFFE0605A;
	private static final int WON = 0xFF62C98A;
	private static final int PC = 0xFFF2B33D;
	private static final int NET = 0xFF6CB2F5;
	private static final int SERVER = 0xFFE0605A;
	private static final long FADE_IN_MS = 180;
	private static final long FADE_OUT_MS = 450;

	private static boolean ready;
	private static int reviewIndex = -1;
	private static int highlightsIndex = -2;
	private static int lagIndex = -1;
	private static int progressIndex = -1;
	private static @Nullable FrameStats frames;
	private static long framesSeen;
	private static int frameNo;

	private TrainingViews() {
	}

	/**
	 * Every frame the HUD is drawn, before the modules: feeds the fight log and Lag Source. A fault here costs these two
	 * modules' engines (logged once), never the HUD.
	 */
	static void frame(long nowNanos) {
		if (failed) {
			return;
		}
		try {
			step(nowNanos);
		} catch (RuntimeException | LinkageError e) {
			failed = true;
			com.flintclient.client.FlintLog.LOGGER.warn("Flint: Fight Review and Lag Source stopped after an error", e);
		}
	}

	private static boolean failed;

	private static void step(long nowNanos) {
		if (!ready) {
			// Fight Review and Fight Progress are -1 in a release built without them (FlintFeatures.FIGHT_TOOLS).
			reviewIndex = com.flintclient.client.control.model.ModuleRegistry.indexOf(TrainingMods.FightReview.ID);
			lagIndex = Mods.index(TrainingMods.LagSource.ID);
			highlightsIndex = com.flintclient.client.FlintFeatures.RECAP ? Mods.index(TrainingMods.FightHighlights.ID) : -1;
			progressIndex = com.flintclient.client.control.model.ModuleRegistry.indexOf(TrainingMods.FightProgress.ID);
			com.flintclient.client.control.recap.AutoHighlights.listen();
			FightLog.SHARED.listen(TrainingViews::fightEnded);
			ready = true;
		}
		boolean inWorld = HudData.inWorld();
		if (reviewIndex >= 0 && Mods.on(reviewIndex) || progressIndex >= 0 && Mods.on(progressIndex)
			|| highlightsIndex >= 0 && Mods.on(highlightsIndex)) {
			if (inWorld) {
				FightLog log = FightLog.SHARED;
				log.frame(nowNanos / 1_000_000L, HudData.sprinting());
				// The opponent's name, as it comes under your crosshair (a few times a second is plenty).
				if (log.active() && (++frameNo & 7) == 0) {
					HudLooks.Target t = HudData.target(8);
					if (t != null) {
						log.sawName(t.id, t.name);
					}
				}
			}
		}
		if (Mods.on(lagIndex)) {
			FrameStats stats = frames;
			if (stats == null) {
				stats = FrameStats.acquire();
				frames = stats;
				framesSeen = stats.count();
			}
			ModuleState state = Mods.state(lagIndex);
			boolean watching = inWorld && (LagSource.qaWatchAlways || HudData.windowActive()) && !HudData.pausing();
			int minHitch = state.integer(TrainingMods.LagSource.MIN_HITCH);
			boolean multiplayer = HudData.multiplayer();
			int latency = HudData.latencyKnown() ? HudData.latencyMillis() : -1;
			double tps = Features.SERVER_TICKS.tps();
			long count = stats.count();
			int fresh = (int) Math.min(Math.min(count - framesSeen, 64), stats.size());
			framesSeen = count;
			if (fresh <= 0) {
				LagSource.SHARED.frame(nowNanos, 0, watching, multiplayer, latency, tps, minHitch);
			} else {
				// Oldest first; each frame ended when the frames after it began (the newest: now).
				long later = 0;
				for (int back = 0; back < fresh - 1; back++) {
					later += stats.last(back);
				}
				for (int back = fresh - 1; back >= 0; back--) {
					LagSource.SHARED.frame(nowNanos - later, stats.last(back), watching, multiplayer, latency, tps, minHitch);
					if (back > 0) {
						later -= stats.last(back - 1);
					}
				}
			}
		} else if (frames != null) {
			FrameStats.release();
			frames = null;
		}
	}

	/** Fight Progress keeps each fight worth a review (with players only, unless it's set to keep mobs too). */
	private static void fightEnded(FightReport report) {
		if (progressIndex >= 0 && Mods.on(progressIndex)
			&& (report.opponentPlayer || !Mods.state(progressIndex).bool(TrainingMods.FightProgress.PLAYERS_ONLY))) {
			FightHistory.SHARED.record(report, System.currentTimeMillis());
		}
	}

	private static float fade(long sinceMs, long forMs) {
		if (sinceMs < 0 || sinceMs >= forMs) {
			return 0;
		}
		float in = Math.min(1, sinceMs / (float) FADE_IN_MS);
		float out = Math.min(1, (forMs - sinceMs) / (float) FADE_OUT_MS);
		return Math.min(in, out);
	}

	/**
	 * Fight Review: the card shown after a fight. Who and how long; four numbers (hits both ways, best combos both ways, sprint
	 * resets, the time between your hits in a combo); click pace, first hit and reset time; every hit on a timeline (yours above, theirs below); and one
	 * thing to work on.
	 */
	static final class ReviewView extends ModuleView {
		private final HudText title = new HudText("Fight Review", "FIGHT REVIEW", "Fight Review");
		private final HudText headline = new HudText("");
		private final HudText[] labels = {new HudText("Hits"), new HudText("Best combo"), new HudText("Sprint resets"),
			new HudText("Hit rhythm")};
		private final HudText[] values = {new HudText(""), new HudText(""), new HudText(""), new HudText("")};
		private final HudText detail = new HudText("");
		private final HudText tipHead = new HudText("");
		private final HudText tipLine = new HudText("");
		private @Nullable FightReport shown;
		private boolean visible;
		private boolean tip;
		private boolean timeline;
		private float alpha = 1;
		private int headlineColor;
		private int resetColor;
		private int summaryRevision = -1;
		private String summaryText = "";

		ReviewView(int surface) {
			super(TrainingMods.FightReview.ID, surface);
		}

		@Override
		void update(ModuleState state, int mode, long nowNanos) {
			FightReport report;
			alpha = 1;
			if (mode == HUD) {
				FightLog log = FightLog.SHARED;
				report = log.latest();
				long since = nowNanos / 1_000_000L - log.latestAt();
				long showFor = (long) (state.decimal(TrainingMods.FightReview.SHOW_FOR) * 1000);
				if (report == null || log.engaged() || state.bool(TrainingMods.FightReview.PLAYERS_ONLY) && !report.opponentPlayer) {
					report = null;
				} else {
					alpha = fade(since, showFor);
					if (alpha <= 0) {
						report = null;
					}
				}
			} else {
				FightReport real = mode == PREVIEW ? FightLog.SHARED.latest() : null;
				report = real != null ? real : FightReport.sample();
			}
			visible = report != null;
			tip = state.bool(TrainingMods.FightReview.TIP);
			timeline = state.bool(TrainingMods.FightReview.TIMELINE);
			if (report != null && report != shown) {
				shown = report;
				words(report);
			}
		}

		private void words(FightReport r) {
			String head = r.headline();
			String time = r.durationMs >= 1000 ? r.durationMs / 1000 + " s" : r.durationMs + " ms";
			headline.set(head.isEmpty() ? time : head + "  " + time);
			headlineColor = r.won ? WON : 0;
			values[0].set(r.landed + " - " + r.taken);
			values[1].set(r.bestCombo + " vs " + r.theirBestCombo);
			values[2].set(r.followUps == 0 ? "-" : r.sprintResets + " / " + r.followUps);
			values[3].set(r.rhythmMs < 0 ? "-" : r.rhythmMs + " ms");
			resetColor = r.followUps < 3 ? 0 : r.sprintResets * 2 < r.followUps ? THEIRS : r.sprintResets * 4 >= r.followUps * 3 ? WON : 0;
			StringBuilder d = new StringBuilder();
			if (r.cps > 0) {
				d.append("CPS ").append(Math.round(r.cps * 10) / 10.0F);
				if (r.cpsSpread >= 0) {
					d.append(" ±").append(Math.round(r.cpsSpread * 100)).append('%');
				}
			}
			if (r.firstHit != 0) {
				d.append(d.length() > 0 ? "   " : "").append("First hit: ").append(r.firstHit == FightReport.YOURS ? "you" : "them");
			}
			if (r.resetMs > 0) {
				d.append(d.length() > 0 ? "   " : "").append("Sprint back in ").append(r.resetMs).append(" ms");
			}
			detail.set(d.toString());
			String[] t = r.tip();
			tipHead.set(t[0]);
			tipLine.set(t[1]);
		}

		@Override
		float opacity() {
			return alpha;
		}

		private int cell(HudPen p, int i) {
			return p.width(labels[i], HudFaces.LABEL) + p.s.px(4) + p.width(values[i], HudFaces.VALUE);
		}

		@Override
		void measure(HudPen p, ModuleState state) {
			if (!visible) {
				width = 0;
				height = 0;
				return;
			}
			HudStyle s = p.s;
			int gutter = s.px(12);
			int w = s.px(200);
			w = Math.max(w, p.width(title, HudFaces.LABEL) + gutter + p.width(headline, HudFaces.VALUE));
			w = Math.max(w, 2 * (Math.max(Math.max(cell(p, 0), cell(p, 2)), Math.max(cell(p, 1), cell(p, 3)))) + gutter);
			w = Math.max(w, p.width(detail, HudFaces.LABEL));
			if (tip) {
				w = Math.max(w, p.width(tipHead, HudFaces.VALUE));
				w = Math.max(w, p.width(tipLine, HudFaces.LABEL));
			}
			width = w;
			int h = s.lineH + s.px(6) + s.lineH + s.px(2) + s.lineH + s.px(5) + s.lineH;
			if (timeline) {
				h += s.px(5) + s.px(9);
			}
			if (tip) {
				h += s.px(7) + s.lineH + s.px(1) + s.lineH;
			}
			height = h;
		}

		@Override
		void draw(HudPen p, ModuleState state, int x, int y) {
			HudStyle s = p.s;
			FightReport r = shown;
			if (r == null) {
				return;
			}
			int line = Math.max(1, s.px(0.5F));
			// Title, and who and how long.
			int base = p.baseline(y);
			p.text(title, HudFaces.LABEL, x, base, s.muted);
			int hw = p.width(headline, HudFaces.VALUE);
			p.text(headline, HudFaces.VALUE, x + width - hw, base, headlineColor != 0 ? headlineColor : s.text);
			// The four numbers, two by two: a label, then its value.
			int top = y + s.lineH + s.px(6);
			int half = width / 2;
			for (int i = 0; i < 4; i++) {
				int cx = x + (i % 2) * half;
				int cy = top + (i / 2) * (s.lineH + s.px(2));
				int b = p.baseline(cy);
				int at = p.text(labels[i], HudFaces.LABEL, cx, b, s.muted) + s.px(4);
				int color = i == 2 && resetColor != 0 ? resetColor : s.text;
				p.text(values[i], HudFaces.VALUE, at, b, color, cx + half - s.px(4) - at);
			}
			top += 2 * s.lineH + s.px(2) + s.px(5);
			p.text(detail, HudFaces.LABEL, x, p.baseline(top), s.muted);
			top += s.lineH;
			if (timeline) {
				top += s.px(5);
				int barH = s.px(9);
				int mid = top + barH / 2;
				p.fill(x, mid, x + width, mid + line, Palette.withAlpha(s.text, 0.22F));
				int tick = Math.max(1, s.px(1));
				for (int i = 0; i < r.marks.length; i++) {
					int mx = x + Math.round(Math.clamp(r.marks[i], 0, 1) * (width - tick));
					if (r.markKinds[i] == FightReport.YOURS) {
						p.fill(mx, top, mx + tick, mid, YOURS);
					} else {
						p.fill(mx, mid + line, mx + tick, top + barH, THEIRS);
					}
				}
				top += barH;
			}
			if (tip) {
				top += s.px(7);
				p.text(tipHead, HudFaces.VALUE, x, p.baseline(top), s.text);
				top += s.lineH + s.px(1);
				p.text(tipLine, HudFaces.LABEL, x, p.baseline(top), s.muted);
			}
		}

		@Override
		String emptyReason() {
			return "Shows after a fight";
		}

		@Override
		int summary(ModuleState state, char[] out, long nowNanos) {
			FightReport r = FightLog.SHARED.latest();
			if (r == null) {
				return -1;
			}
			if (summaryRevision != FightLog.SHARED.revision()) {
				summaryRevision = FightLog.SHARED.revision();
				summaryText = "Last fight " + r.landed + " - " + r.taken;
			}
			int n = Math.min(out.length, summaryText.length());
			summaryText.getChars(0, n, out, 0);
			return n;
		}
	}


	/** Lag Source: one line naming the cause of the hitch just felt. */
	static final class LagView extends ModuleView {
		private final HudText who = new HudText("");
		private final HudText what = new HudText("");
		private final HudText session = new HudText("");
		private int seenRevision = -1;
		private long shownAt;
		private byte kind;
		private int value;
		private boolean visible;
		private boolean withSession;
		private float alpha = 1;
		private int summaryRevision = -1;
		private String summaryText = "";

		LagView(int surface) {
			super(TrainingMods.LagSource.ID, surface);
		}

		@Override
		void update(ModuleState state, int mode, long nowNanos) {
			LagSource lag = LagSource.SHARED;
			alpha = 1;
			withSession = false;
			if (mode == HUD) {
				if (lag.revision() != seenRevision) {
					seenRevision = lag.revision();
					if (lag.size() > 0 && shows(state, lag.kind(0))) {
						kind = lag.kind(0);
						value = lag.value(0);
						shownAt = lag.at(0);
						words();
					}
				}
				long showFor = (long) (state.decimal(TrainingMods.LagSource.SHOW_FOR) * 1000);
				alpha = kind == 0 ? 0 : fade((nowNanos - shownAt) / 1_000_000L, showFor);
				visible = alpha > 0;
				return;
			}
			if (mode == PREVIEW && lag.size() > 0) {
				kind = lag.kind(0);
				value = lag.value(0);
			} else {
				kind = LagSource.CONNECTION;
				value = 820;
			}
			words();
			withSession = mode == PREVIEW;
			if (withSession) {
				int pc = lag.count(LagSource.PC) + lag.count(LagSource.MEMORY);
				int net = lag.count(LagSource.CONNECTION) + lag.count(LagSource.PING);
				int server = lag.count(LagSource.SERVER) + lag.count(LagSource.SERVER_SLOW) + lag.count(LagSource.WORLD)
					+ lag.count(LagSource.WORLD_SLOW);
				session.set("This session: " + pc + " PC, " + net + " connection, " + server + " server");
			}
			visible = true;
		}

		private static boolean shows(ModuleState state, byte kind) {
			return switch (kind) {
				case LagSource.PC, LagSource.MEMORY -> state.bool(TrainingMods.LagSource.PC);
				case LagSource.CONNECTION, LagSource.PING -> state.bool(TrainingMods.LagSource.CONNECTION);
				default -> state.bool(TrainingMods.LagSource.SERVER);
			};
		}

		private void words() {
			who.set(LagSource.who(kind));
			what.set(LagSource.what(kind, value));
		}

		private int color() {
			return switch (kind) {
				case LagSource.CONNECTION, LagSource.PING -> NET;
				case LagSource.SERVER, LagSource.SERVER_SLOW -> SERVER;
				default -> PC;
			};
		}

		@Override
		float opacity() {
			return alpha;
		}

		@Override
		void measure(HudPen p, ModuleState state) {
			if (!visible) {
				width = 0;
				height = 0;
				return;
			}
			HudStyle s = p.s;
			int dot = Math.max(3, s.px(4));
			width = dot + s.px(5) + p.width(who, HudFaces.VALUE) + s.px(3) + p.width(DOT, HudFaces.VALUE) + s.px(3) + p.width(what, HudFaces.VALUE);
			height = s.lineH;
			if (withSession) {
				width = Math.max(width, p.width(session, HudFaces.LABEL));
				height += s.px(3) + s.lineH;
			}
		}

		@Override
		void draw(HudPen p, ModuleState state, int x, int y) {
			HudStyle s = p.s;
			int dot = Math.max(3, s.px(4));
			int base = p.baseline(y);
			p.box(x, y + (s.lineH - dot) / 2, dot, dot, dot / 2, color());
			int at = x + dot + s.px(5);
			at = p.text(who, HudFaces.VALUE, at, base, s.text);
			at += s.px(3);
			at = p.text(DOT, HudFaces.VALUE, at, base, s.muted);
			at += s.px(3);
			p.text(what, HudFaces.VALUE, at, base, s.muted);
			if (withSession) {
				p.text(session, HudFaces.LABEL, x, p.baseline(y + s.lineH + s.px(3)), s.muted);
			}
		}

		@Override
		String emptyReason() {
			return "Shows when the game hitches";
		}

		@Override
		int summary(ModuleState state, char[] out, long nowNanos) {
			LagSource lag = LagSource.SHARED;
			if (lag.size() == 0) {
				return -1;
			}
			if (summaryRevision != lag.revision()) {
				summaryRevision = lag.revision();
				summaryText = LagSource.who(lag.kind(0)) + ": " + LagSource.what(lag.kind(0), lag.value(0));
			}
			int n = Math.min(out.length, summaryText.length());
			summaryText.getChars(0, n, out, 0);
			return n;
		}
	}
}
