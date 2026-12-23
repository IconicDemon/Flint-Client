package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.kit.Node;
import org.jspecify.annotations.Nullable;

/**
 * A titled section of a settings-like page: a 20 px title (with an optional action at its right, such as a ghost "Reset"),
 * 12 px below it one card holding the rows added with {@link #row}. Sections sit 32 px apart (the page's column does that).
 */
public class DsSection extends Node {
	private final DsLabel title;
	private @Nullable Node action;
	private final DsCard card;

	public DsSection(String title) {
		this.title = add(new DsLabel(DsType.TITLE, title, DsInk.TEXT));
		this.card = add(new DsCard().padding(0));
	}

	/** The action at the title's right. */
	public DsSection action(@Nullable Node node) {
		if (action != null) {
			remove(action);
		}
		action = node;
		if (node != null) {
			add(node);
		}
		invalidate();
		return this;
	}

	/** Adds a row to the section's card. */
	public <T extends Node> T row(T row) {
		card.add(row);
		invalidate();
		return row;
	}

	public DsCard card() {
		return card;
	}

	private float head() {
		return Math.max(DsType.lineHeight(DsType.TITLE), action != null ? action.prefHeight(w) : 0);
	}

	@Override
	public float prefHeight(float width) {
		return head() + Ds.S12 + card.prefHeight(width);
	}

	@Override
	protected void layout() {
		float hd = head();
		float aw = action != null ? action.prefWidth() : 0;
		title.setBounds(x, y, w - aw - (aw > 0 ? Ds.S8 : 0), hd);
		if (action != null) {
			float ah = action.prefHeight(aw);
			action.setBounds(x + w - aw, y + (hd - ah) / 2, aw, ah);
		}
		card.setBounds(x, y + hd + Ds.S12, w, card.prefHeight(w));
	}

	@Override
	protected void paint(Canvas c) {
	}
}
