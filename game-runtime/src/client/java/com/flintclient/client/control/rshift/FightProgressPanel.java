package com.flintclient.client.control.rshift;

import static com.flintclient.client.control.rshift.MenuStyle.d;

import com.flintclient.client.control.feature.fight.FightHistory;
import com.flintclient.client.control.feature.fight.FightReport;
import com.flintclient.client.platform.Clock;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.Icon;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import java.util.Locale;

/**
 * Fight Progress's page, kept in view at its top: whether you're getting better. Your last 10 fights against the 10 before in
 * five numbers (sprint resets, best combo, hit rhythm, hits landed for each taken, click spread), each with how far it moved
 * and in the success colour when that's better; your last 20 fights' sprint resets as a chart (accent: won); and the habit
 * your recent fights most often said to work on. Before any fight, what it will show and how. The words are remade only when
 * a fight is kept.
 */
final class FightProgressPanel extends Node {
	private static final float EMPTY_HEIGHT = 112;
	private static final long CONFIRM_MS = 5000;
	private static final int COLUMNS = 5;
	private static final String[] NAMES = {"Sprint resets", "Best combo", "Hit rhythm", "Hit trade", "Click spread"};

	private final TextLine title = DsType.line(DsType.STRONG, "");
	private final TextLine subtitle = DsType.line(DsType.BODY, "");
	private final TextLine[] names = new TextLine[COLUMNS];
	private final TextLine[] values = new TextLine[COLUMNS];
	private final TextLine[] deltas = new TextLine[COLUMNS];
	private final int[] deltaColors = new int[COLUMNS];
	private final TextLine chartTitle = DsType.line(DsType.BODY, "Sprint resets, fight by fight");
	private final TextLine chartKey = DsType.line(DsType.CAPTION, "");
	private final TextLine half = DsType.line(DsType.CAPTION, "50%");
	private final TextLine focus = DsType.line(DsType.LABEL, "");
	private final TextLine focusNote = DsType.line(DsType.BODY, "");
	private final TextLine emptyTitle = DsType.line(DsType.STRONG, "No fights kept yet");
	private final TextLine emptyNote = DsType.line(DsType.BODY, "Fights of 3 or more hits are kept here while this is on");
	private final DsButton startOver;
	private FightHistory.Summary shown;
	private int revision = -1;
	private boolean empty = true;
	private long askedAt;

	FightProgressPanel() {
		for (int i = 0; i < COLUMNS; i++) {
			names[i] = DsType.line(DsType.CAPTION, NAMES[i]);
			values[i] = DsType.line(DsType.TITLE, "");
			deltas[i] = DsType.line(DsType.CAPTION, "");
		}
		// The kit's text-only ghost button; it turns into the danger button while it asks.
		startOver = add(new DsButton("Start over", DsButton.Kind.GHOST, this::startOver).size(DsButton.Size.SM));
		startOver.tooltip("Start over\nForgets every kept fight, on this PC too");
		startOver.setVisible(false);
		FightHistory.SHARED.load();
		shown = FightHistory.SHARED.summary();
	}

	private void startOver() {
		long now = Clock.millis();
		if (askedAt != 0 && now - askedAt < CONFIRM_MS) {
			askedAt = 0;
			FightHistory.SHARED.clear();
			startOver.setLabel("Start over");
			startOver.setKind(DsButton.Kind.GHOST);
			return;
		}
		askedAt = now;
		int n = FightHistory.SHARED.size();
		startOver.setLabel("Forget " + n + (n == 1 ? " fight?" : " fights?"));
		startOver.setKind(DsButton.Kind.DANGER);
		invalidate();
	}

	/** One line of the kit's type with room around it (the tallest, the numbers' title size). */
	private float line() {
		return Math.max(d(20), DsType.lineHeight(DsType.TITLE) + Ds.S4);
	}

	private float buttonH() {
		return Ds.H_SM;
	}

	private float chartH() {
		return d(58);
	}

	private float fullHeight() {
		float l = line();
		// Header, the five numbers (name, value, change), the chart with its title, the habit to work on.
		return d(18) + Math.max(buttonH(), 2 * l) + d(16) + 3 * l + d(18) + l + d(8) + chartH() + d(16) + 2 * l + d(14);
	}

	@Override
	public float prefHeight(float width) {
		refresh();
		return (empty ? d(EMPTY_HEIGHT) : fullHeight()) + d(16);
	}

	@Override
	protected void layout() {
		float bh = buttonH();
		float pad = d(24);
		startOver.setBounds(x + w - pad - startOver.prefWidth(), y + d(18) + (Math.max(bh, 2 * line()) - bh) / 2, startOver.prefWidth(), bh);
	}

	private void refresh() {
		FightHistory history = FightHistory.SHARED;
		if (history.revision() == revision) {
			return;
		}
		revision = history.revision();
		FightHistory.Summary s = history.summary();
		shown = s;
		boolean wasEmpty = empty;
		empty = s.total == 0;
		startOver.setVisible(!empty);
		if (empty) {
			if (!wasEmpty) {
				invalidate();
			}
			return;
		}
		boolean compare = s.before >= 3;
		title.set(s.recent == 1 ? "Your first fight" : (s.total <= FightHistory.WINDOW ? "Your first " : "Your last ") + s.recent + " fights");
		String won = "Won " + s.wins + " of " + s.recent;
		if (compare) {
			subtitle.set(won + " · against the " + s.before + " before them (won " + s.winsBefore + ")");
		} else {
			int more = FightHistory.WINDOW + 3 - s.total;
			subtitle.set(won + " · the comparison starts " + (more == 1 ? "after 1 more fight" : "after " + more + " more fights"));
		}
		values[0].set(s.resets < 0 ? "-" : Math.round(s.resets * 100) + "%");
		values[1].set(s.combo < 0 ? "-" : oneDecimal(s.combo));
		values[2].set(s.rhythmMs < 0 ? "-" : s.rhythmMs + " ms");
		values[3].set(s.trade < 0 ? "-" : oneDecimal(s.trade) + " : 1");
		values[4].set(s.spreadPct < 0 ? "-" : "±" + s.spreadPct + "%");
		delta(0, compare && s.resets >= 0 && s.resetsBefore >= 0, Math.round((s.resets - s.resetsBefore) * 100), 3, "%", true);
		delta(1, compare && s.combo >= 0 && s.comboBefore >= 0, s.combo - s.comboBefore, 0.25F, "", true);
		delta(2, compare && s.rhythmMs >= 0 && s.rhythmMsBefore >= 0, s.rhythmMs - s.rhythmMsBefore, 15, " ms", false);
		delta(3, compare && s.trade >= 0 && s.tradeBefore >= 0, s.trade - s.tradeBefore, 0.1F, "", true);
		delta(4, compare && s.spreadPct >= 0 && s.spreadPctBefore >= 0, s.spreadPct - s.spreadPctBefore, 2, "%", false);
		chartKey.set("Last " + s.bars.length + (s.bars.length == 1 ? " fight" : " fights") + " · ember: won");
		if (s.focus != FightReport.FOCUS_NONE) {
			focus.set("Work on: " + FightReport.focusName(s.focus));
			focusNote.set("It held back " + s.focusFights + " of your last " + s.recent + " fights");
		} else if (s.recent >= 3) {
			focus.set("No one habit is holding you back");
			focusNote.set("Fight Review's tip after each fight says what went best");
		} else {
			focus.set("What to work on shows after a few fights");
			focusNote.set("The habit your recent fights most often point to");
		}
		if (wasEmpty) {
			invalidate();
		}
	}

	private static String oneDecimal(float v) {
		return String.format(Locale.ROOT, "%.1f", v);
	}

	/** Column {@code i}'s change: "+18%", "-40 ms" or "same", green when it's better. */
	private void delta(int i, boolean known, float change, float same, String unit, boolean higherBetter) {
		if (!known) {
			deltas[i].set("");
			return;
		}
		if (Math.abs(change) < same) {
			deltas[i].set("same");
			deltaColors[i] = DsTheme.TEXT_3;
			return;
		}
		boolean whole = same >= 1;
		String number = whole ? Integer.toString(Math.round(Math.abs(change))) : oneDecimal(Math.abs(change));
		deltas[i].set((change > 0 ? "+" : "-") + number + unit);
		boolean better = change > 0 == higherBetter;
		deltaColors[i] = better ? DsTheme.SUCCESS : DsTheme.TEXT_2;
	}

	@Override
	protected void paint(Canvas c) {
		refresh();
		if (askedAt != 0 && Clock.millis() - askedAt >= CONFIRM_MS) {
			askedAt = 0;
			startOver.setLabel("Start over");
			startOver.setKind(DsButton.Kind.GHOST);
			invalidate();
		}
		float bh = empty ? d(EMPTY_HEIGHT) : fullHeight();
		// The same card surface as the other mods' previews.
		DsPaint.surface(c, x, y, w, bh, Ds.rCard(), DsTheme.SURFACE_1, DsTheme.LINE);
		float pad = d(24);
		if (empty) {
			paintEmpty(c, bh, pad);
			return;
		}
		FightHistory.Summary s = shown;
		float l = line();
		float right = x + w - pad;
		// Header: the trend icon, how many fights and how they went.
		float headH = Math.max(buttonH(), 2 * l);
		float top = y + d(18);
		float tile = Math.min(headH, d(44));
		float cy = top + headH / 2;
		DsPaint.surface(c, x + pad, cy - tile / 2, tile, tile, Ds.rControl(), DsTheme.SURFACE_2, DsTheme.LINE);
		MenuStyle.icon(c, Icon.TREND, x + pad + tile / 2, cy, tile * 0.55F, DsTheme.TEXT_2);
		float tx = x + pad + tile + d(16);
		float room = startOver.x() - d(16) - tx;
		DsPaint.text(c, title, tx, cy - l / 2, room, DsTheme.TEXT);
		DsPaint.text(c, subtitle, tx, cy + l / 2, room, DsTheme.TEXT_2);
		top += headH + d(16);
		// The five numbers: name, value, change.
		float colW = (w - 2 * pad) / COLUMNS;
		for (int i = 0; i < COLUMNS; i++) {
			float cx = x + pad + i * colW;
			float maxW = colW - d(12);
			DsPaint.text(c, names[i], cx, top + l / 2, maxW, DsTheme.TEXT_3);
			DsPaint.text(c, values[i], cx, top + l + l / 2, maxW, DsTheme.TEXT);
			if (!deltas[i].text().isEmpty()) {
				DsPaint.text(c, deltas[i], cx, top + 2 * l + l / 2, maxW, deltaColors[i]);
			}
		}
		top += 3 * l + d(18);
		// The chart: each fight's sprint resets, oldest on the left; won fights in ember.
		DsPaint.text(c, chartTitle, x + pad, top + l / 2, (w - 2 * pad) / 2, DsTheme.TEXT_2);
		DsPaint.textRight(c, chartKey, right, top + l / 2, (w - 2 * pad) / 2, DsTheme.TEXT_3);
		top += l + d(8);
		float chartH = chartH();
		float gap = d(6);
		float barW = Math.min(d(22), (w - 2 * pad - d(48) - (FightHistory.BARS - 1) * gap) / FightHistory.BARS);
		float base = top + chartH;
		float chartW = FightHistory.BARS * barW + (FightHistory.BARS - 1) * gap;
		float hair = Math.max(d(1), 1F / c.scale());
		DsPaint.surface(c, x + pad, base, chartW, hair, 0, DsTheme.LINE_STRONG, 0);
		DsPaint.surface(c, x + pad, top + chartH / 2, chartW, hair, 0, DsTheme.LINE, 0);
		DsPaint.text(c, half, x + pad + chartW + d(8), top + chartH / 2, d(48), DsTheme.TEXT_3);
		// Right-aligned, so the newest fight is always at the same place.
		int n = s.bars.length;
		for (int i = 0; i < n; i++) {
			float bx = x + pad + (FightHistory.BARS - n + i) * (barW + gap);
			float share = s.bars[i];
			if (share < 0) {
				float dot = Math.min(barW, d(4));
				DsPaint.surface(c, bx + (barW - dot) / 2, base - dot - d(2), dot, dot, dot / 2, DsTheme.LINE_STRONG, 0);
				continue;
			}
			float barH = Math.max(d(3), share * chartH);
			// Won fights in the accent, the rest a quiet neutral.
			int color = s.barsWon[i] ? DsTheme.ACCENT | 0xFF000000 : DsTheme.TEXT_4;
			DsPaint.surface(c, bx, base - barH, barW, barH, Math.min(d(3), barW / 2), color, 0);
		}
		top += chartH + d(16);
		// What to work on.
		DsPaint.text(c, focus, x + pad, top + l / 2, w - 2 * pad, s.focus != FightReport.FOCUS_NONE ? DsTheme.TEXT : DsTheme.TEXT_2);
		DsPaint.text(c, focusNote, x + pad, top + l + l / 2, w - 2 * pad, DsTheme.TEXT_3);
	}

	private void paintEmpty(Canvas c, float bh, float pad) {
		float cy = y + bh / 2;
		float tile = d(56);
		DsPaint.surface(c, x + pad, cy - tile / 2, tile, tile, Ds.rControl(), DsTheme.SURFACE_2, DsTheme.LINE);
		MenuStyle.icon(c, Icon.TREND, x + pad + tile / 2, cy, d(30), DsTheme.TEXT_2);
		float tx = x + pad + tile + d(18);
		float room = x + w - pad - tx;
		float l = line();
		DsPaint.text(c, emptyTitle, tx, cy - l / 2, room, DsTheme.TEXT);
		DsPaint.text(c, emptyNote, tx, cy + l / 2 + d(2), room, DsTheme.TEXT_2);
	}

	@Override
	public String narration() {
		refresh();
		if (empty) {
			return "Fight Progress. " + emptyTitle.text() + ". " + emptyNote.text();
		}
		StringBuilder b = new StringBuilder("Fight Progress. ").append(title.text()).append(". ").append(subtitle.text()).append(". ");
		for (int i = 0; i < COLUMNS; i++) {
			b.append(NAMES[i]).append(' ').append(values[i].text());
			if (!deltas[i].text().isEmpty()) {
				b.append(", ").append(deltas[i].text());
			}
			b.append(". ");
		}
		return b.append(focus.text()).append('.').toString();
	}
}
