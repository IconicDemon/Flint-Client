package com.flintclient.client.control.rshift.chat;

import com.flintclient.client.module.social.SocialLink.Attachment;
import com.flintclient.client.module.social.chat.ChatFiles;
import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.KitScreen;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.Wrap;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsDialog;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsIconButton;
import com.flintclient.client.ui.kit.ds.DsIcons;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsScreen;
import com.flintclient.client.ui.kit.ds.DsSkeleton;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import java.nio.file.Path;

/**
 * A message's file in the in-game chat, as the app shows it (ChatFiles.tsx). A picture: its thumbnail in a box known before
 * it loads (so nothing below jumps), a click opens it large in a dialog. Any other file: a card with its type icon, name,
 * "Type · size", Save (into Downloads, through the app) and, once saved, Open folder; a resource pack adds the trust line
 * and a .zip the resource pack warning. A file that is gone says "File no longer available". Kit tokens, Tabler icons,
 * Poppins. Lay it out at its {@link #prefWidth}/{@link #prefHeight}.
 */
public final class AttachmentNode extends Node {
	/** The thumbnail's largest box (units: 240 × 180 design px). */
	static final float THUMB_W = 120;
	static final float THUMB_H = 90;
	/** A file card's width (280 px before the 12-20 type ramp, grown with it). */
	static final float CARD_W = 184;
	/** A file card's padding beside its text (12 px before the ramp, grown with it). */
	static final float PAD_X = Ds.S16;

	private final String playing;
	private final Attachment attachment;
	private final TextLine name;
	private final TextLine meta;
	/** The warnings and the save status wrap (the .zip warning is a whole sentence: never cut off). */
	private final Wrap trust = new Wrap(DsType.CAPTION, ChatFiles.packWarning());
	private final Wrap zip = new Wrap(DsType.CAPTION, ChatFiles.zipWarning());
	private final TextLine status = new TextLine(DsType.CAPTION, "");
	private final Wrap statusLines = new Wrap(DsType.CAPTION, "");
	/** The longest save status ({@link #paintCard}): its room is kept under the card so a status never moves anything. */
	private final Wrap statusRoom = new Wrap(DsType.CAPTION, "Couldn't save the file. Try again.");
	private final DsButton save;
	private final DsIconButton folder;
	private final DsSkeleton skeleton;
	private String shownStatus = "";
	/** The thumbnail asked for, kept with the pixel size it was asked at (asked again only when the GUI scale changes). */
	private ChatFiles.@org.jspecify.annotations.Nullable Picture thumb;
	private int thumbPx = -1;

	public AttachmentNode(String playing, Attachment attachment) {
		this.playing = playing;
		this.attachment = attachment;
		this.name = new TextLine(DsType.LABEL, attachment.name());
		this.meta = new TextLine(DsType.CAPTION, ChatFiles.typeLabel(attachment) + " \u00B7 " + ChatFiles.size(attachment.size()));
		save = add(new DsButton("Save", DsButton.Kind.GHOST, () -> {
			ChatFiles.get().clearSaveError(attachment.id());
			ChatFiles.get().save(playing, attachment);
		}).size(DsButton.Size.SM));
		folder = add(new DsIconButton(DsIcon.FOLDER_OPEN, "Open folder", () -> {
			String saved = ChatFiles.get().savedPath(attachment.id());
			if (saved != null) {
				ChatFiles.openFolder(Path.of(saved));
			}
		}).size(DsButton.Size.SM));
		skeleton = add(new DsSkeleton(THUMB_W, THUMB_H).radius(Ds.rCard()));
		boolean picture = picture();
		save.setVisible(!picture && !attachment.deleted());
		folder.setVisible(false);
		skeleton.setVisible(picture);
		name(attachment.name());
	}

	private boolean picture() {
		return attachment.image() && !attachment.deleted();
	}

	/** The picture's box in units: its own shape, scaled down to fit {@link #THUMB_W} × {@link #THUMB_H}, at least 24 a side. */
	float[] thumbBox() {
		float iw = attachment.width() > 0 ? attachment.width() : THUMB_W;
		float ih = attachment.height() > 0 ? attachment.height() : THUMB_H;
		float s = Math.min(1, Math.min(THUMB_W / iw, THUMB_H / ih));
		return new float[] {Math.max(24, Math.round(iw * s)), Math.max(24, Math.round(ih * s))};
	}

	@Override
	public float prefWidth() {
		return picture() ? thumbBox()[0] : CARD_W;
	}

	/** The name over "Type · size" with A's padding between them and the card's edge; at least a small button's height. */
	static float row() {
		return Math.max(Ds.H_SM, DsType.lineHeight(DsType.LABEL) + DsType.lineHeight(DsType.CAPTION) + Ds.S8);
	}

	/** A warning's text width in a card {@code width} wide (after its sign). */
	private static float noteWidth(float width) {
		return Math.max(1, width - Ds.S24 - Ds.ICON_16);
	}

	/** A warning's height: its wrapped lines and A's space around them. */
	private static float noteHeight(Canvas m, Wrap note, float width) {
		return note.height(m, noteWidth(width)) + Ds.S8;
	}

	private static float statusWidth(float width) {
		return Math.max(1, width - Ds.S16);
	}

	@Override
	public float prefHeight(float width) {
		if (picture()) {
			return thumbBox()[1];
		}
		if (attachment.deleted()) {
			return row();
		}
		Canvas m = measure();
		float h = row() + Ds.S16;
		if (attachment.pack()) {
			h += noteHeight(m, trust, width);
		}
		if (attachment.zip()) {
			h += noteHeight(m, zip, width);
		}
		return h + statusRoom.height(m, statusWidth(width)) + Ds.S8;
	}

	@Override
	protected void layout() {
		skeleton.setBounds(x, y, w, h);
		float bw = save.prefWidth();
		save.setBounds(x + w - Ds.S8 - bw, y + Ds.S8 + (row() - Ds.H_SM) / 2, bw, Ds.H_SM);
		folder.setBounds(save.x() - Ds.S4 - Ds.H_SM, save.y(), Ds.H_SM, Ds.H_SM);
	}

	@Override
	public boolean interactive() {
		return picture();
	}

	@Override
	public boolean focusable() {
		return picture();
	}

	@Override
	public void activate() {
		if (!picture()) {
			return;
		}
		KitScreen screen = screen();
		if (screen instanceof DsScreen ds) {
			ImageViewNode view = new ImageViewNode(playing, attachment);
			DsDialog dialog = new DsDialog(attachment.name(), null).content(view).width(ImageViewNode.MAX_W + Ds.S48);
			dialog.secondary("Save", () -> ChatFiles.get().save(playing, attachment));
			dialog.primary("Close", () -> {
			});
			ds.openDialog(dialog);
		}
	}

	@Override
	public boolean mouseDown(float mx, float my, int button) {
		if (button == 0 && picture()) {
			activate();
		}
		return false;
	}

	@Override
	public String narration() {
		if (attachment.deleted()) {
			return "File no longer available";
		}
		return (picture() ? "Picture " : ChatFiles.typeLabel(attachment) + " ") + attachment.name() + ", " + ChatFiles.size(attachment.size());
	}

	@Override
	protected void paint(Canvas c) {
		if (attachment.deleted()) {
			DsPaint.surface(c, x, y, w, h, Ds.rCard(), DsTheme.WELL, DsTheme.LINE);
			setStatus("File no longer available");
			DsPaint.text(c, status, x + Ds.S12, y + h / 2, w - Ds.S24, DsTheme.TEXT_3);
			return;
		}
		if (picture()) {
			paintPicture(c);
			return;
		}
		paintCard(c);
	}

	private void paintPicture(Canvas c) {
		int size = c.px(THUMB_W);
		ChatFiles.Picture pic = thumb;
		if (pic == null || thumbPx != size) {
			pic = ChatFiles.get().picture(playing, attachment, size, c.px(THUMB_H));
			thumb = pic;
			thumbPx = size;
		}
		Texture tex = pic.texture();
		skeleton.setVisible(tex == null && !pic.failed());
		if (tex != null) {
			c.texture(tex, c.px(x), c.px(y), c.px(x + w) - c.px(x), c.px(y + h) - c.px(y), pic.width(), pic.height(), 0xFFFFFFFF);
			if (hover > 0) {
				DsPaint.surface(c, x, y, w, h, Ds.rCard(), DsTheme.alpha(DsTheme.HOVER, hover), 0);
			}
		} else if (pic.failed()) {
			DsPaint.surface(c, x, y, w, h, Ds.rCard(), DsTheme.WELL, DsTheme.LINE);
			setStatus("attachment_not_found".equals(pic.error()) ? "File no longer available" : "Couldn't load this file.");
			DsPaint.textCentered(c, status, x + w / 2, y + h / 2, w - Ds.S8, DsTheme.TEXT_3);
		}
		DsPaint.focusRing(c, x, y, w, h, Ds.rCard(), focus);
	}

	private void paintCard(Canvas c) {
		DsPaint.surface(c, x, y, w, h, Ds.rCard(), DsTheme.SURFACE_2, DsTheme.LINE);
		float iy = y + Ds.S8;
		// The name over "Type · size", text only (owner rule: no decorative type icon in a tile), centred in the row.
		float row = row();
		float lt = DsType.lineHeight(DsType.LABEL);
		float lb = DsType.lineHeight(DsType.CAPTION);
		float top = iy + (row - lt - lb) / 2;
		float tx = x + PAD_X;
		float textW = Math.max(10, save.x() - (folder.visible() ? Ds.S4 + folder.width() : 0) - Ds.S8 - tx);
		DsPaint.text(c, name, tx, top + lt / 2, textW, DsTheme.TEXT);
		DsPaint.text(c, meta, tx, top + lt + lb / 2, textW, DsTheme.TEXT_3);
		float ny = iy + row + Ds.S8;
		if (attachment.pack()) {
			ny = paintNote(c, trust, ny);
		}
		if (attachment.zip()) {
			ny = paintNote(c, zip, ny);
		}
		// What saving did.
		ChatFiles files = ChatFiles.get();
		String saved = files.savedPath(attachment.id());
		String state = files.saveState(attachment.id());
		folder.setVisible(saved != null);
		save.loading("saving".equals(state));
		if (saved != null) {
			setStatus("Saved to Downloads");
		} else if (state != null && !"saving".equals(state)) {
			setStatus("attachment_not_found".equals(state) ? "File no longer available." : "Couldn't save the file. Try again.");
		} else {
			setStatus("");
		}
		if (!shownStatus.isEmpty()) {
			statusLines.paint(c, x + Ds.S8, ny + Ds.S4, statusWidth(w), saved != null ? DsTheme.TEXT_3 : DsTheme.DANGER);
		}
	}

	/** A warning under the card's head: its sign beside the first line, the sentence wrapped. Returns where the next starts. */
	private float paintNote(Canvas c, Wrap note, float ny) {
		float pitch = note.lineHeight();
		DsIcons.drawCentered(c, DsIcon.ALERT_TRIANGLE, x + Ds.S8 + Ds.ICON_16 / 2, ny + Ds.S4 + pitch / 2, Ds.ICON_16, DsTheme.WARNING);
		note.paint(c, x + Ds.S8 + Ds.ICON_16 + Ds.S4, ny + Ds.S4, noteWidth(w), DsTheme.TEXT_2);
		return ny + noteHeight(c, note, w);
	}

	private void setStatus(String text) {
		if (!text.equals(shownStatus)) {
			shownStatus = text;
			status.set(text);
			statusLines.set(text);
		}
	}

	/** A picture large in a dialog: fitted into {@link #MAX_W} × {@link #MAX_H} units, loading skeleton until it comes. */
	public static final class ImageViewNode extends Node {
		public static final float MAX_W = 320;
		public static final float MAX_H = 200;
		private final String playing;
		private final Attachment attachment;
		private final TextLine status = new TextLine(DsType.BODY, "");
		private ChatFiles.@org.jspecify.annotations.Nullable Picture large;
		private int largePx = -1;

		public ImageViewNode(String playing, Attachment attachment) {
			this.playing = playing;
			this.attachment = attachment;
			name(attachment.name());
		}

		@Override
		public float prefWidth() {
			return MAX_W;
		}

		@Override
		public float prefHeight(float width) {
			float iw = attachment.width() > 0 ? attachment.width() : MAX_W;
			float ih = attachment.height() > 0 ? attachment.height() : MAX_H;
			float s = Math.min(Math.min(width, MAX_W) / iw, MAX_H / ih);
			return Math.max(40, Math.round(ih * Math.min(1.5F, s)));
		}

		@Override
		protected void paint(Canvas c) {
			int size = c.px(MAX_W);
			ChatFiles.Picture pic = large;
			if (pic == null || largePx != size) {
				pic = ChatFiles.get().picture(playing, attachment, size, c.px(MAX_H));
				large = pic;
				largePx = size;
			}
			Texture tex = pic.texture();
			if (tex == null) {
				DsPaint.surface(c, x, y, w, h, Ds.rCard(), DsTheme.WELL, 0);
				if (pic.failed()) {
					if (status.text().isEmpty()) {
						status.set("attachment_not_found".equals(pic.error()) ? "File no longer available" : "Couldn't load this file.");
					}
					DsPaint.textCentered(c, status, x + w / 2, y + h / 2, w - Ds.S16, DsTheme.TEXT_3);
				}
				return;
			}
			// Fitted into the box, centred.
			float s = Math.min(w / pic.width() * c.unitScale(), h / pic.height() * c.unitScale());
			s = Math.min(s, 1.5F);
			int pw = Math.round(pic.width() * s);
			int ph = Math.round(pic.height() * s);
			int px = c.px(x) + (c.px(x + w) - c.px(x) - pw) / 2;
			int py = c.px(y) + (c.px(y + h) - c.px(y) - ph) / 2;
			c.texture(tex, px, py, pw, ph, pic.width(), pic.height(), 0xFFFFFFFF);
		}
	}
}
