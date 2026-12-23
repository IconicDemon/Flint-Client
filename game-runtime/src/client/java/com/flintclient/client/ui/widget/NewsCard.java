package com.flintclient.client.ui.widget;

import com.flintclient.client.module.news.WhatsNew;
import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/**
 * The "What's new" card (direction A): the release's cover as a 16:9 thumbnail (the bundled cover, loaded once), "What's new",
 * "Flint 1.0.9" and the release's title under it, a chevron at the right. Opens the What's New page. Its full wording is the
 * tooltip, so nothing important is lost when the card is narrow.
 */
public final class NewsCard extends FlintButton {
	/** Kept for the pages that align with the card (menu units). */
	public static final float PAD_X = 8.0F;

	private final TextLine heading = DsType.line(DsType.CAPTION, "");
	private final TextLine title;
	private final TextLine summary;
	private final String version;
	private @Nullable Texture cover;
	private boolean coverTried;

	public NewsCard(WhatsNew.Note note, Runnable action) {
		super(Component.translatable("flintclient.news.open", "Flint " + note.version()), action);
		this.version = note.version();
		heading.set(Component.translatable("flintclient.news.heading").getString());
		this.title = DsType.line(DsType.STRONG, "Flint " + note.version());
		String summary = note.summary().isEmpty() && !note.points().isEmpty() ? note.points().get(0) : note.summary();
		String shown = note.title().isEmpty() ? summary : note.title();
		this.summary = DsType.line(DsType.BODY, shown);
		tooltip(Component.literal("Flint " + note.version() + "\n" + shown));
	}

	@Override
	protected void paint(Canvas c) {
		float x = getX();
		float y = getY();
		float w = getWidth();
		float h = getHeight();
		TitleSkin.card(c, x, y, w, h, hover, focus, 1);
		float pad = Ds.S8;
		float left = x + pad;
		if (!coverTried) {
			coverTried = true;
			cover = Texture.bundled(WhatsNew.coverPath(version));
		}
		float thumbH = h - 2 * pad;
		float thumbW = thumbH * 16 / 9;
		if (cover != null && w - thumbW > 110) {
			int tx = c.px(left);
			int ty = c.px(y + pad);
			int tw = c.px(left + thumbW) - tx;
			int th = c.px(y + pad + thumbH) - ty;
			c.texture(cover, tx, ty, tw, th, 480, 270, 0xFFFFFFFF);
			DsPaint.surface(c, left, y + pad, thumbW, thumbH, Ds.rTag(), 0, DsTheme.LINE);
			left += thumbW + Ds.S12;
		} else {
			left += Ds.S4;
		}
		float chevron = Ds.ICON_16;
		float room = x + w - pad - chevron - Ds.S8 - left;
		float cy = y + h / 2;
		float line = DsType.lineHeight(DsType.BODY);
		DsPaint.text(c, heading, left, cy - line, room, DsTheme.TEXT_3);
		DsPaint.text(c, title, left, cy, room, DsTheme.TEXT);
		DsPaint.text(c, summary, left, cy + line, room, DsTheme.mix(DsTheme.TEXT_2, DsTheme.TEXT, hover));
		TitleSkin.icon(c, DsIcon.CHEVRON_RIGHT, x + w - pad - chevron / 2, cy, chevron, DsTheme.mix(DsTheme.TEXT_3, DsTheme.TEXT, hover));
	}
}
