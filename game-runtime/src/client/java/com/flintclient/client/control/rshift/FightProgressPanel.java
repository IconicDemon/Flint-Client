package com.flintclient.client.control.rshift;

import static com.flintclient.client.control.rshift.MenuStyle.d;
import static com.flintclient.client.control.rshift.MenuStyle.r;

import com.flintclient.client.control.feature.fight.FightHistory;
import com.flintclient.client.control.feature.fight.FightReport;
import com.flintclient.client.control.rshift.MenuStyle.Label;
import com.flintclient.client.control.rshift.MenuStyle.Type;
import com.flintclient.client.control.rshift.PageControls.TextButton;
import com.flintclient.client.platform.Clock;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.Icon;
import com.flintclient.client.render.Palette;
import com.flintclient.client.ui.kit.Node;
import java.util.Locale;

/**
 * Fight Progress's page, kept in view at its top: whether you're getting better. Your last 10 fights against the 10 before in
 * five numbers (sprint resets, best combo, hit rhythm, hits landed for each taken, click spread), each with how far it moved
 * and green when that's better; your last 20 fights' sprint resets as a chart (ember: won); and the habit your recent fights most
 * often said to work on. Before any fight, what it will show and how. The words are remade only when a fight is kept.
 */
final class FightProgressPanel extends Node {
	private static final float EMPTY_HEIGHT = 112;
	private static final long CONFIRM_MS = 5000;
	private static final int COLUMNS = 5;
	private static final String[] NAMES = {"Sprint resets", "Best combo", "Hit rhythm", "Hit trade", "Click spread"};

	private final Label title = new Label(Type.SENTENCE, "");
	private final Label subtitle = new Label(Type.ROW_NOTE, "");
	private final Label[] names = new Label[COLUMNS];
	private final Label[] values = new Label[COLUMNS];
	private final Label[] deltas = new Label[COLUMNS];
	private final int[] deltaColors = new int[COLUMNS];
	private final Label chartTitle = new Label(Type.ROW_NOTE, "Sprint resets, fight by fight");
	private final Label chartKey = new Label(Type.ROW_NOTE, "");
	private final Label half = new Label(Type.ROW_NOTE, "50%");
	private final Label focus = new Label(Type.ROW_LABEL, "");
	private final Label focusNote = new Label(Type.ROW_NOTE, "");
	private final Label emptyTitle = new Label(Type.SENTENCE, "No fights kept yet");
	private final Label emptyNote = new Label(Type.ROW_NOTE,
		"Fights of 3 or more hits are kept here while this is on");
	private final TextButton startOver;
	private FightHistory.Summary shown;
	private int revision = -1;
	private boolean empty = true;
	private long askedAt;

	FightProgressPanel() {
		for (int i = 0; i < COLUMNS; i++) {
			names[i] = new Label(Type.ROW_NOTE, NAMES[i]);
			values[i] = new Label(Type.NAME, "");
			deltas[i] = new Label(Type.ROW_NOTE, "");
		}
		startOver = add(new TextButton("Start over", Glyph.RESET, PageControls.Look.PLAIN, this::startOver));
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
			startOver.setText("Start over");
			startOver.setLook(PageControls.Look.PLAIN);
			return;
		}
		askedAt = now;
		int n = FightHistory.SHARED.size();
		startOver.setText("Forget " + n + (n == 1 ? " fight?" : " fights?"));
		startOver.setLook(PageControls.Look.DANGER);
		invalidate();
	}

	/** One line of the menu's font with room around it (Minecraft's font keeps its pixel size on a small window). */
	private float line() {
		return Math.max(d(20), 9F * MenuStyle.pixelScale() / measure().scale() * 1.3F);
	}

	private float buttonH() {
		return r(TextButton.H) * 0.62F;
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
			deltaColors[i] = MenuStyle.LABEL;
			return;
		}
		boolean whole = same >= 1;
		String number = whole ? Integer.toString(Math.round(Math.abs(change))) : oneDecimal(Math.abs(change));
		deltas[i].set((change > 0 ? "+" : "-") + number + unit);
		boolean better = change > 0 == higherBetter;
		deltaColors[i] = better ? MenuStyle.SUCCESS_TEXT : MenuStyle.NEUTRAL;
	}

	@Override
	protected void paint(Canvas c) {
		refresh();
		if (askedAt != 0 && Clock.millis() - askedAt >= CONFIRM_MS) {
			askedAt = 0;
			startOver.setText("Start over");
			startOver.setLook(PageControls.Look.PLAIN);
			invalidate();
		}
		float bh = empty ? d(EMPTY_HEIGHT) : fullHeight();
		MenuStyle.block(c, x, y, w, bh, MenuStyle.radius(), 0, 0);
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
		MenuStyle.box(c, x + pad, cy - tile / 2, tile, tile, MenuStyle.radius(), Palette.withAlpha(MenuStyle.ACCENT, 0.14F));
		MenuStyle.icon(c, Icon.TREND, x + pad + tile / 2, cy, tile * 0.55F, MenuStyle.ACCENT);
		float tx = x + pad + tile + d(16);
		float room = startOver.x() - d(16) - tx;
		MenuStyle.fitted(c, title, tx, cy - l / 2, MenuStyle.TEXT, room);
		MenuStyle.fitted(c, subtitle, tx, cy + l / 2, MenuStyle.LABEL, room);
		top += headH + d(16);
		// The five numbers: name, value, change.
		float colW = (w - 2 * pad) / COLUMNS;
		for (int i = 0; i < COLUMNS; i++) {
			float cx = x + pad + i * colW;
			float maxW = colW - d(12);
			MenuStyle.fitted(c, names[i], cx, top + l / 2, MenuStyle.LABEL, maxW);
			MenuStyle.fitted(c, values[i], cx, top + l + l / 2, MenuStyle.TEXT, maxW);
			if (!deltas[i].text().isEmpty()) {
				MenuStyle.fitted(c, deltas[i], cx, top + 2 * l + l / 2, deltaColors[i], maxW);
			}
		}
		top += 3 * l + d(18);
		// The chart: each fight's sprint resets, oldest on the left; won fights in ember.
		MenuStyle.fitted(c, chartTitle, x + pad, top + l / 2, MenuStyle.NEUTRAL, (w - 2 * pad) / 2);
		MenuStyle.text(c, chartKey, right - chartKey.width(c), top + l / 2, MenuStyle.LABEL);
		top += l + d(8);
		float chartH = chartH();
		float gap = d(6);
		float barW = Math.min(d(22), (w - 2 * pad - d(48) - (FightHistory.BARS - 1) * gap) / FightHistory.BARS);
		float base = top + chartH;
		float chartW = FightHistory.BARS * barW + (FightHistory.BARS - 1) * gap;
		int rule = Palette.withAlpha(MenuStyle.TEXT, 0.10F);
		MenuStyle.box(c, x + pad, base, chartW, Math.max(d(1), 1F / c.scale()), 0, rule);
		MenuStyle.box(c, x + pad, top + chartH / 2, chartW, Math.max(d(1), 1F / c.scale()), 0, Palette.withAlpha(MenuStyle.TEXT, 0.05F));
		MenuStyle.text(c, half, x + pad + chartW + d(8), top + chartH / 2, MenuStyle.LABEL);
		// Right-aligned, so the newest fight is always at the same place.
		int n = s.bars.length;
		for (int i = 0; i < n; i++) {
			float bx = x + pad + (FightHistory.BARS - n + i) * (barW + gap);
			float share = s.bars[i];
			if (share < 0) {
				float dot = Math.min(barW, d(4));
				MenuStyle.box(c, bx + (barW - dot) / 2, base - dot - d(2), dot, dot, dot / 2, Palette.withAlpha(MenuStyle.TEXT, 0.16F));
				continue;
			}
			float barH = Math.max(d(3), share * chartH);
			int color = s.barsWon[i] ? MenuStyle.ACCENT : Palette.withAlpha(MenuStyle.NEUTRAL, 0.45F);
			MenuStyle.box(c, bx, base - barH, barW, barH, Math.min(d(3), barW / 2), color);
		}
		top += chartH + d(16);
		// What to work on.
		MenuStyle.fitted(c, focus, x + pad, top + l / 2, s.focus != FightReport.FOCUS_NONE ? MenuStyle.TEXT : MenuStyle.NEUTRAL, w - 2 * pad);
		MenuStyle.fitted(c, focusNote, x + pad, top + l + l / 2, MenuStyle.LABEL, w - 2 * pad);
	}

	private void paintEmpty(Canvas c, float bh, float pad) {
		float cy = y + bh / 2;
		float tile = d(56);
		MenuStyle.box(c, x + pad, cy - tile / 2, tile, tile, MenuStyle.radius(), Palette.withAlpha(MenuStyle.ACCENT, 0.14F));
		MenuStyle.icon(c, Icon.TREND, x + pad + tile / 2, cy, d(30), MenuStyle.ACCENT);
		float tx = x + pad + tile + d(18);
		float room = x + w - pad - tx;
		float l = line();
		MenuStyle.fitted(c, emptyTitle, tx, cy - l / 2, MenuStyle.TEXT, room);
		MenuStyle.fitted(c, emptyNote, tx, cy + l / 2 + d(2), MenuStyle.NEUTRAL, room);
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
