package com.flintclient.client.ui.widget;

import com.flintclient.client.compat.McCompat;
import com.flintclient.client.module.social.MenuArt;
import com.flintclient.client.module.social.MenuLink.Community;
import com.flintclient.client.module.social.MenuLink.Reward;
import com.flintclient.client.platform.Clock;
import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.FlintFonts;
import com.flintclient.client.render.Icon;
import com.flintclient.client.render.Palette;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.Motion;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/**
 * The main menu's "Join our Discord" card, above Daily Rewards: the player's own skin as a 3D player wearing the cape Flint's
 * Discord server gives its members, turning slowly so the cape shows, with a FREE COSMETICS tag. It is a preview, and says so:
 * the cape is drawn on the player here only, nothing is worn or owned by looking at it (the Store decides that, after Discord
 * says the player joined). What it asks for follows what the Store still needs: a player whose Discord isn't linked yet is
 * asked to link it ("Link your Discord": the Store can only give the reward to a Discord account it knows), a linked one to
 * join Flint's server ("Join our Discord", its invite after Minecraft's link confirmation). Once the linked account is in the
 * server, the card is gone.
 *
 * <p>The rewards and the invite are the Flint app's (its Store session; {@code community} on the game link); the card shows only
 * while the Store lists a Discord reward. Where the player can't be drawn, or while the
 * cape's picture loads, the cape's front stands in. Its text is always Flint's own face, never Minecraft's pixel font (the
 * font setting is for the HUD), and is never cut short.
 */
public final class DiscordCard extends FlintButton {
	/** One turn of the player, in milliseconds. */
	private static final float TURN_MILLIS = 14_000.0F;
	/** Where the player rests with motion reduced: from behind and a little to the side, the cape in view. */
	private static final float RESTING_YAW = 150.0F;
	/** How far the player stands out above the card, in menu units (the menu keeps that room free: MenuGeometry.DISCORD_POP). */
	public static final float POP = 12.0F;

	private final Supplier<@Nullable Community> community;
	private final TextLine tag = new TextLine(FlintFonts.CAPS, "FREE COSMETICS");
	private final TextLine title = new TextLine(FlintFonts.LABEL, "");
	/**
	 * The title in fewer words at the same size ("Join Discord"), for a card too narrow for it whole, and failing that the
	 * title a size down: it is never cut short ("Join our Dis…").
	 */
	private final TextLine titleShort = new TextLine(FlintFonts.LABEL, "");
	private final TextLine titleSmall = new TextLine(FlintFonts.SMALL_BOLD, "");
	/** Fewer words a size down: the last resort before anything is cut. */
	private final TextLine titleShortSmall = new TextLine(FlintFonts.SMALL_BOLD, "");
	private final TextLine summary = new TextLine(FlintFonts.SMALL, "");
	private final TextLine summary2 = new TextLine(FlintFonts.SMALL, "");
	private int wrappedFor = -1;
	private String shownTitle = "";
	private String shownSummary = "";
	private boolean previewFailed;
	private final long shownAt = Clock.millis();

	public DiscordCard(Supplier<@Nullable Community> community, Runnable action) {
		super(Component.translatable("flintclient.discord.open"), action);
		this.community = community;
		tooltip(Component.translatable("flintclient.discord.tooltip"));
	}

	/**
	 * Whether the card shows: the Store lists a Discord reward for this account and the player hasn't joined yet. Owner round 6:
	 * once the player's Discord is linked and in Flint's server (the card's "You're in!"), the card is gone from the menu.
	 */
	public static boolean shows(@Nullable Community c) {
		return com.flintclient.client.module.social.DiscordOffer.shows(c);
	}

	/**
	 * The Store doesn't know the player's Discord account yet and can link it: the card asks to link first (joining the server
	 * alone gives nothing, the Store can't tell who joined).
	 */
	public static boolean needsLink(@Nullable Community c) {
		return com.flintclient.client.module.social.DiscordOffer.needsLink(c);
	}

	/** The player's Discord account is linked and in Flint's server (or its rewards already say so). */
	public static boolean inServer(@Nullable Community c) {
		return com.flintclient.client.module.social.DiscordOffer.inServer(c);
	}

	/** The linked Discord account is in Flint's server, and its rewards are the player's. */
	public static boolean joined(@Nullable Community c) {
		return com.flintclient.client.module.social.DiscordOffer.joined(c);
	}

	/** The reward the card dresses the player in: the first Discord cape. */
	static @Nullable Reward cape(@Nullable Community c) {
		if (c == null) {
			return null;
		}
		for (Reward r : c.discordRewards()) {
			if ("cape".equals(r.kind())) {
				return r;
			}
		}
		return null;
	}

	private boolean broken;

	/** A fault while drawing takes the card off the menu (logged once); the menu itself carries on. */
	@Override
	protected void paint(Canvas c) {
		if (broken) {
			return;
		}
		int font = com.flintclient.client.render.PixelFace.begin(com.flintclient.client.render.PixelFace.OFF);
		try {
			paintCard(c);
		} catch (RuntimeException | LinkageError e) {
			broken = true;
			active = false;
			visible = false;
			com.flintclient.client.FlintClient.LOGGER.warn("Flint: the main menu's " + getClass().getSimpleName() + " failed and is hidden", e);
		} finally {
			com.flintclient.client.render.PixelFace.end(font);
		}
	}

	private void paintCard(Canvas c) {
		Community now = community.get();
		boolean joined = joined(now);
		Reward cape = cape(now);
		refresh(now, joined, cape);

		int x = c.px(getX());
		int y = c.px(getY());
		int w = c.px(getWidth());
		int h = c.px(getHeight());
		int borderPx = Math.max(1, Math.round(c.scale() / 4.0F));
		int radius = c.px(3.2F);
		int fill = Palette.lerp(Palette.SURFACE, Palette.SURFACE_HOVER, hover * 0.7F);
		int border = Palette.lerp(Palette.lerp(Palette.BORDER, Palette.BORDER_HOVER, hover), Palette.ACCENT, focus * 0.85F);
		c.panel(x, y, w, h, radius, borderPx + (focus > 0.5F ? borderPx : 0), border, fill);

		// The player, on the left: a quiet stage under it.
		int stageW = Math.round(h * 0.62F);
		int stageX = x + c.px(2.2F);
		int stageY = y + c.px(2.2F);
		int stageH = h - 2 * c.px(2.2F);
		c.roundRect(stageX, stageY, stageW, stageH, Math.max(1, radius - c.px(1.2F)), 0x2A000000);
		Texture capeTexture = null;
		MenuArt.Entry art = null;
		if (cape != null) {
			String id = cape.id();
			art = MenuArt.png("reward/" + id + "/" + cape.art(), link -> link.rewardArt(id));
			capeTexture = art.texture();
		}
		boolean drawn = false;
		if (capeTexture != null && !previewFailed) {
			// The player stands on the stage's floor and out above the card, head and shoulders over its edge.
			int pop = c.px(POP);
			drawn = player(c, capeTexture, stageX - c.px(2), stageY - pop, stageW + c.px(4), stageH + pop);
		}
		if (!drawn && capeTexture != null && art.width() >= 64) {
			capeFront(c, capeTexture, art.width(), art.height(), stageX, stageY, stageW, stageH);
		}

		// The words, on the right.
		int left = stageX + stageW + c.px(5);
		int right = x + w - c.px(NewsCard.PAD_X) + c.px(1.5F);
		if (joined) {
			int d = c.px(5.5F);
			c.roundRect(right - d, y + c.px(4.5F), d, d, d / 2, 0xFF3FBF4A);
			c.icon(Icon.CHECK, right - d + c.px(0.9F), y + c.px(4.5F) + c.px(0.9F), d - 2 * c.px(0.9F), 0xFF0B1A0C);
		} else {
			int tw = c.width(tag) + c.px(3.6F);
			int th = c.px(6.4F);
			int tx = right - tw;
			int ty = y + c.px(4.2F);
			c.roundRect(tx, ty, tw, th, th / 2, Palette.ACCENT);
			c.text(tag, tx + c.px(1.8F), c.baselineFor(tag, ty + th / 2), Palette.ACCENT_INK);
		}
		int inner = right - left;
		// The whole title always: in fewer words, else a size down, else both, where the card is too narrow for it (the card
		// keeps its height).
		TextLine heading = c.width(title) <= inner ? title
			: c.width(titleShort) <= inner ? titleShort
			: c.width(titleSmall) <= inner ? titleSmall
			: titleShortSmall;
		c.text(heading, left, y + c.px(18.5F), Palette.TEXT, inner);
		// The summary on up to two lines, the second clear of the arrow.
		int key = (inner * 31 + shownSummary.hashCode()) * 31 + com.flintclient.client.render.PixelFace.everywhere();
		if (key != wrappedFor) {
			wrappedFor = key;
			wrap(c, shownSummary, inner);
			// Too long for two lines on a small window: the cape's name alone, so nothing ends in an ellipsis.
			if (c.width(summary2) > inner - c.px(6.5F) && shownSummary.startsWith("Get ") && shownSummary.endsWith(" free")) {
				wrap(c, shownSummary.substring("Get ".length(), shownSummary.length() - " free".length()), inner);
			}
		}
		int ink = Palette.lerp(Palette.MUTED, Palette.TEXT_DIM, hover);
		c.text(summary, left, y + c.px(26.4F), ink, inner);
		c.text(summary2, left, y + c.px(32.6F), ink, inner - c.px(6.5F));
		int arrow = c.px(4.2F);
		float nudge = Motion.smooth(hover) * c.px(1.0F);
		c.icon(Icon.CHEVRON_RIGHT, right - arrow + Math.round(nudge), y + h - c.px(5.0F) - arrow, arrow,
			Palette.lerp(Palette.MUTED, Palette.TEXT, Math.max(hover, focus)));
	}

	/** {@code text} on two lines: as many words as fit {@code maxPx} on the first, the rest on the second (cut short there). */
	private void wrap(Canvas c, String text, int maxPx) {
		String[] words = text.split(" ");
		StringBuilder first = new StringBuilder();
		int i = 0;
		for (; i < words.length; i++) {
			String next = first.isEmpty() ? words[i] : first + " " + words[i];
			summary.set(next);
			if (c.width(summary) > maxPx && !first.isEmpty()) {
				break;
			}
			first.setLength(0);
			first.append(next);
		}
		// No lone last word ("Preview: Discord Member / Cape" on a large window): the first line's last word moves down while the
		// second line still clears the arrow.
		if (i == words.length - 1 && i >= 2) {
			summary2.set(words[i - 1] + " " + words[i]);
			if (c.width(summary2) <= maxPx - c.px(6.5F)) {
				summary.set(String.join(" ", java.util.Arrays.copyOfRange(words, 0, i - 1)));
				return;
			}
		}
		summary.set(first.toString());
		summary2.set(i < words.length ? String.join(" ", java.util.Arrays.copyOfRange(words, i, words.length)) : "");
	}

	/** What the card says for the community view as it is now (remade only when it changes). */
	private void refresh(@Nullable Community now, boolean joined, @Nullable Reward cape) {
		String t;
		String shortTitle;
		String s;
		if (joined) {
			t = "You're in!";
			shortTitle = t;
			s = "Your Discord rewards are unlocked";
		} else if (now != null && now.pending()) {
			t = "Almost in";
			shortTitle = t;
			s = "Finish joining Flint's Discord";
		} else {
			boolean link = needsLink(now);
			t = link ? "Link your Discord" : "Join our Discord";
			shortTitle = link ? "Link Discord" : "Join Discord";
			List<Reward> rewards = now == null ? List.of() : now.discordRewards();
			// The player wears it here as a preview only: the words say it is to get, not had.
			s = cape != null ? "Get " + cape.name() + " free" : rewards.size() == 1 ? "Get a free cosmetic" : "Get " + rewards.size() + " free cosmetics";
		}
		if (!t.equals(shownTitle)) {
			shownTitle = t;
			title.set(t);
			titleShort.set(shortTitle);
			titleSmall.set(t);
			titleShortSmall.set(shortTitle);
			boolean link = !joined && needsLink(now);
			setMessage(Component.translatable(link ? "flintclient.discord.link" : "flintclient.discord.open"));
			tooltip(Component.translatable(link ? "flintclient.discord.link.tooltip" : "flintclient.discord.tooltip"));
		}
		if (!s.equals(shownSummary)) {
			shownSummary = s;
			wrappedFor = -1;
		}
	}

	/**
	 * The player wearing the cape, turning slowly (resting from behind with motion reduced): Minecraft's own player renderer at
	 * the GUI's scale. False (and the cape's front stands in from then on) where this Minecraft can't.
	 */
	private boolean player(Canvas c, Texture cape, int x, int y, int w, int h) {
		float yaw = Motion.reduced() ? RESTING_YAW : (Clock.millis() - shownAt) % (long) TURN_MILLIS / TURN_MILLIS * 360.0F + 120.0F;
		float lean = Motion.reduced() ? 6.0F : 6.0F + 5.0F * (float) Math.sin((Clock.millis() - shownAt) / 900.0);
		try {
			return McCompat.previewPlayer(c.frame(), cape, x, y, w, h, yaw, lean);
		} catch (RuntimeException | LinkageError e) {
			previewFailed = true;
			com.flintclient.client.FlintClient.LOGGER.warn("Flint: the Discord card's player preview failed; it shows the cape instead", e);
			return false;
		}
	}

	/** The cape's front (the part a player sees from behind), centred on the stage, as its own pixels. */
	private static void capeFront(Canvas c, Texture cape, int texW, int texH, int x, int y, int w, int h) {
		int unitX = Math.max(1, texW / 64);
		int unitY = Math.max(1, texH / 32);
		int fh = Math.round(h * 0.78F);
		int fw = Math.round(fh * 10.0F / 16.0F);
		c.textureRegion(cape, x + (w - fw) / 2, y + (h - fh) / 2, fw, fh, unitX, unitY, 10 * unitX, 16 * unitY, texW, texH, 0xFFFFFFFF);
	}

}
