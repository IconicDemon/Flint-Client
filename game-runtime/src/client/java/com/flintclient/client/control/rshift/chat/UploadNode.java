package com.flintclient.client.control.rshift.chat;

import com.flintclient.client.module.social.SocialLink.Upload;
import com.flintclient.client.module.social.chat.ChatFiles;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.Wrap;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsIconButton;
import com.flintclient.client.ui.kit.ds.DsIcons;
import com.flintclient.client.ui.kit.ds.DsMotion;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;

/**
 * A file on its way in the in-game chat (the app's PendingFileCard): its name, "Uploading" with a thin progress bar and
 * Cancel; once failed, why (the contract's words) in the danger ink. Give it each frame's {@link Upload} with {@link #set}
 * (from {@link ChatFiles#uploads}). Kit tokens.
 */
public final class UploadNode extends Node {
	/** The card's width (280 px before the 12-20 type ramp, grown with it, as the file card's). */
	public static final float WIDTH = 184;
	/** The padding above and below the text (A's 8-9 px before the ramp, grown with it). */
	static final float PAD_Y = Ds.S12;
	/** The progress bar's thickness. */
	static final float BAR = 2;

	private final String playing;
	private Upload upload;
	private final TextLine name;
	private final TextLine line = new TextLine(DsType.CAPTION, "");
	/** Once it stopped (failed): why, wrapped (the contract's words are a sentence; never cut off). */
	private final Wrap reason = new Wrap(DsType.CAPTION, "");
	private final DsIconButton cancel;
	private final DsMotion.Tween bar = new DsMotion.Tween(0);
	private String shown = "";

	public UploadNode(String playing, Upload upload) {
		this.playing = playing;
		this.upload = upload;
		this.name = new TextLine(DsType.LABEL, upload.name());
		cancel = add(new DsIconButton(DsIcon.X, "Cancel", () -> ChatFiles.get().cancel(this.playing, this.upload.clientId())).size(DsButton.Size.SM));
		name(upload.name());
		reason.set(words());
	}

	/** The upload's latest state (the same clientId). */
	public UploadNode set(Upload next) {
		if (!next.name().equals(upload.name())) {
			name.set(next.name());
		}
		boolean moved = next.running() != upload.running() || !java.util.Objects.equals(next.state(), upload.state());
		upload = next;
		if (!upload.running()) {
			reason.set(words());
		}
		if (moved) {
			// Running and stopped are laid out differently (a bar, or the reason wrapped).
			invalidate();
		}
		return this;
	}

	/** Where the text starts, from the card's left (after the failed sign). */
	private float textInset() {
		return "failed".equals(upload.state()) ? Ds.S8 + Ds.ICON_16 + Ds.S8 : Ds.S16;
	}

	/** The text's width in a card {@code width} wide (left of Cancel while it runs). */
	private float textWidth(float width) {
		float right = upload.running() ? Ds.S8 + Ds.H_SM + Ds.S8 : Ds.S8;
		return Math.max(1, width - textInset() - right);
	}

	public Upload upload() {
		return upload;
	}

	@Override
	public float prefWidth() {
		return WIDTH;
	}

	@Override
	public float prefHeight(float width) {
		float lt = DsType.lineHeight(DsType.LABEL);
		if (upload.running()) {
			// The name, "Uploading", then the bar under them; at least Cancel's height with room around it.
			float body = lt + DsType.lineHeight(DsType.CAPTION) + Ds.S4 + BAR;
			return Math.max(Ds.H_SM + Ds.S16, PAD_Y + body + PAD_Y);
		}
		return PAD_Y + lt + reason.height(measure(), textWidth(width)) + PAD_Y;
	}

	@Override
	protected void layout() {
		cancel.setBounds(x + w - Ds.S8 - Ds.H_SM, y + (h - Ds.H_SM) / 2, Ds.H_SM, Ds.H_SM);
	}

	@Override
	public String narration() {
		return upload.name() + ", " + words();
	}

	private String words() {
		return switch (upload.state()) {
			case "failed" -> ChatFiles.errorText(upload.error());
			case "sending" -> "Sending";
			case "done" -> "Sent";
			default -> "Uploading " + Math.round(upload.progress() * 100) + " %";
		};
	}

	@Override
	protected void paint(Canvas c) {
		boolean failed = "failed".equals(upload.state());
		cancel.setVisible(upload.running());
		DsPaint.surface(c, x, y, w, h, Ds.rCard(), DsTheme.SURFACE_2, failed ? DsTheme.alpha(DsTheme.DANGER, 0.5F) : DsTheme.LINE);
		// Only a failed upload leads with a sign (it says something the colour alone doesn't); otherwise text only.
		if (failed) {
			DsIcons.drawCentered(c, DsIcon.ALERT_CIRCLE, x + Ds.S8 + Ds.ICON_16 / 2, y + h / 2, Ds.ICON_16, DsTheme.DANGER);
		}
		float tx = x + textInset();
		float tw = textWidth(w);
		float lt = DsType.lineHeight(DsType.LABEL);
		DsPaint.text(c, name, tx, y + PAD_Y + lt / 2, tw, DsTheme.TEXT);
		if (upload.running()) {
			String text = "sending".equals(upload.state()) ? "Sending" : "Uploading";
			if (!text.equals(shown)) {
				shown = text;
				line.set(text);
			}
			// Uploading: "Uploading" under the name, then a thin bar eased toward the real progress (sending: full).
			float lb = DsType.lineHeight(DsType.CAPTION);
			DsPaint.text(c, line, tx, y + PAD_Y + lt + lb / 2, tw, DsTheme.TEXT_3);
			float target = "sending".equals(upload.state()) ? 1 : upload.progress();
			if (Math.abs(bar.target() - target) > 0.001F) {
				bar.to(target, DsMotion.FAST);
			}
			float by = y + PAD_Y + lt + lb + Ds.S4;
			DsPaint.surface(c, tx, by, tw, BAR, Ds.PILL, DsTheme.WELL, 0);
			DsPaint.surface(c, tx, by, Math.max(BAR, tw * bar.value()), BAR, Ds.PILL, DsTheme.ACCENT_MARK, 0);
		} else {
			String why = words();
			if (!why.equals(reason.text())) {
				reason.set(why);
				invalidate();
			}
			reason.paint(c, tx, y + PAD_Y + lt, tw, failed ? DsTheme.DANGER : DsTheme.TEXT_3);
		}
	}
}
