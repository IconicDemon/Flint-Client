package com.flintclient.client.ui.kit.ds;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.kit.KitScreen;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.Wrap;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * A dialog over the screen: a 20 px title, one or a few lines of body, optional content, and the actions at the bottom right
 * (secondary first, the primary or danger action last). It appears over {@link DsMotion#SLOW}, scaling from 0.98 with a fade,
 * on the theme's scrim. Enter runs the last action, Esc (or a cancel) closes it. Shown with {@link #show}.
 */
public class DsDialog extends Node {
	private final DsLabel title;
	private final @Nullable Wrap body;
	private @Nullable Node content;
	private final List<DsButton> actions = new ArrayList<>();
	private final DsMotion.Tween appear = new DsMotion.Tween(0);
	private float panelW = 220;
	private @Nullable Runnable onCancel;
	private float px;
	private float py;
	private float pw;
	private float ph;
	private float opacityBefore = 1;

	public DsDialog(String title, @Nullable String body) {
		this.title = add(new DsLabel(DsType.TITLE, title, DsInk.TEXT));
		this.body = body == null || body.isEmpty() ? null : new Wrap(DsType.BODY, body);
	}

	public DsDialog width(float units) {
		this.panelW = units;
		invalidate();
		return this;
	}

	public DsDialog content(Node node) {
		if (content != null) {
			remove(content);
		}
		content = add(node);
		return this;
	}

	/** The secondary action (Cancel, Not now): closes the dialog, then runs {@code action} (may be null). */
	public DsDialog secondary(String label, @Nullable Runnable action) {
		actions.add(add(new DsButton(label, DsButton.Kind.GHOST, () -> {
			close();
			if (action != null) {
				action.run();
			}
		})));
		if (onCancel == null) {
			onCancel = action == null ? () -> { } : action;
		}
		return this;
	}

	/** The primary action (one per dialog): runs {@code action}, which closes the dialog itself or leaves it open (loading). */
	public DsDialog primary(String label, Runnable action) {
		actions.add(add(new DsButton(label, DsButton.Kind.PRIMARY, action)));
		return this;
	}

	/** A destructive action in place of the primary one. */
	public DsDialog danger(String label, Runnable action) {
		actions.add(add(new DsButton(label, DsButton.Kind.DANGER, action)));
		return this;
	}

	/** What Esc does besides closing (by default the secondary action's). */
	public DsDialog onCancel(@Nullable Runnable action) {
		this.onCancel = action;
		return this;
	}

	public List<DsButton> actions() {
		return actions;
	}

	public void show(KitScreen screen) {
		appear.entryCurve().snap(0);
		appear.to(1, DsMotion.SLOW);
		screen.showModal(this);
		if (!actions.isEmpty()) {
			screen.focus(actions.get(actions.size() - 1));
		}
	}

	public void close() {
		KitScreen s = screen();
		if (s != null) {
			s.closeModal(this);
		}
	}

	/** Esc: closes and runs the cancel action. */
	public void cancel() {
		close();
		if (onCancel != null) {
			onCancel.run();
		}
	}

	/** Closing: fades out and settles back to 0.98 over {@link DsMotion#LEAVE}, ease-in, taking no input. */
	@Override
	public boolean modalLeave() {
		appear.exitCurve().to(0, DsMotion.LEAVE);
		return true;
	}

	@Override
	public boolean modalGone() {
		return appear.done();
	}

	@Override
	public int modalScrim() {
		return DsTheme.alpha(DsTheme.SCRIM, appear.value());
	}

	@Override
	public boolean interactive() {
		return true;
	}

	@Override
	public boolean modalEscape() {
		cancel();
		return true;
	}

	@Override
	protected void layout() {
		float pad = Ds.S24;
		pw = Math.min(panelW, w - 2 * Ds.S16);
		float inner = pw - 2 * pad;
		float th = title.prefHeight(inner);
		float bh = body != null ? body.height(measure(), inner) : 0;
		float ch = content != null ? content.prefHeight(inner) : 0;
		float ah = actions.isEmpty() ? 0 : Ds.H_MD;
		ph = pad + th + (bh > 0 ? Ds.S8 + bh : 0) + (ch > 0 ? Ds.S16 + ch : 0) + (ah > 0 ? Ds.S24 + ah : 0) + pad;
		px = x + (w - pw) / 2;
		py = y + Math.max(Ds.S16, (h - ph) / 2);
		float cy = py + pad;
		title.setBounds(px + pad, cy, inner, th);
		cy += th;
		if (bh > 0) {
			cy += Ds.S8 + bh;
		}
		if (content != null) {
			cy += Ds.S16;
			content.setBounds(px + pad, cy, inner, ch);
			cy += ch;
		}
		float right = px + pw - pad;
		for (int i = actions.size() - 1; i >= 0; i--) {
			DsButton b = actions.get(i);
			float bw = b.prefWidth();
			b.setBounds(right - bw, py + ph - pad - ah, bw, ah);
			right -= bw + Ds.S8;
		}
	}

	@Override
	protected void paint(Canvas c) {
		float t = appear.value();
		opacityBefore = c.opacity();
		c.setOpacity(opacityBefore * t);
		float s = DsMotion.scaleIn(t);
		c.pushZoom(s, c.px(px + pw / 2), c.px(py + ph / 2));
		float r = Ds.rPanel();
		DsPaint.elevation(c, px, py, pw, ph, r, 3);
		DsPaint.surface(c, px, py, pw, ph, r, DsTheme.solid(DsTheme.SURFACE_2), DsTheme.LINE_STRONG);
		if (body != null) {
			float pad = Ds.S24;
			body.paint(c, px + pad, title.bottom() + Ds.S8, pw - 2 * pad, DsTheme.TEXT_2);
		}
	}

	@Override
	protected void paintOver(Canvas c) {
		c.popOffset();
		c.setOpacity(opacityBefore);
	}
}
