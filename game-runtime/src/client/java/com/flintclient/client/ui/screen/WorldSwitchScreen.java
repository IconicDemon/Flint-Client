package com.flintclient.client.ui.screen;

import com.flintclient.client.platform.Texture;
import com.flintclient.client.platform.WorldSwitch;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.Pixels;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Column;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsIconButton;
import com.flintclient.client.ui.kit.ds.DsInk;
import com.flintclient.client.ui.kit.ds.DsLabel;
import com.flintclient.client.ui.kit.ds.DsListRow;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsScreen;
import com.flintclient.client.ui.kit.ds.DsScroll;
import com.flintclient.client.ui.kit.ds.DsSegmented;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import org.jspecify.annotations.Nullable;

/**
 * Switch world / Switch server (the pause menu's, 1.0.9, owner 12-20): one panel over the paused game with the player's other
 * worlds (last played first: icon, name, game mode and when) and saved servers (favicon, name, host), the current kind first.
 * Picking one leaves this world or server the way the pause menu's Save and Quit / Disconnect does (the world saved) and goes
 * straight into the picked one, never through the title screen ({@link WorldSwitch#go}). Loading shows still placeholder rows;
 * an empty list or an unreadable saves folder says so in words (with Try again). Esc or the close button goes back to the pause
 * menu. Flat and text-first (owner's no-glow rule): no icon wells, washes or decorative glyphs; pictures are the worlds' and
 * servers' own.
 * Platform-free: the lists and the switch itself are platform/WorldSwitch's, on every line (1.8.9 included).
 */
public final class WorldSwitchScreen extends DsScreen {
	/** The panel's largest size (units: 800 × 660 px at GUI 2). */
	private static final float PANEL_W = 400;
	private static final float PANEL_H = 330;
	private static final int WORLDS = 0;
	private static final int SERVERS = 1;
	private static final int SKELETON_ROWS = 4;
	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH);

	private final Object pauseScreen;
	private final boolean onServer;
	private int kind;

	private final Panel panel = new Panel();
	private final DsLabel heading;
	private final DsLabel hint = new DsLabel(DsType.BODY, "", DsInk.TEXT_3);
	private final DsSegmented kinds;
	private final DsIconButton close = new DsIconButton(DsIcon.X, "Back to the game menu (Esc)", this::closeRequested)
		.kind(DsButton.Kind.GHOST).size(DsButton.Size.MD);
	private final Column list = new Column(0);
	private final DsScroll scroll = new DsScroll(list);

	private @Nullable CompletableFuture<List<WorldSwitch.Target>> worldsLoading;
	private @Nullable CompletableFuture<List<WorldSwitch.Target>> serversLoading;
	private @Nullable List<WorldSwitch.Target> worlds;
	private @Nullable List<WorldSwitch.Target> servers;
	private @Nullable String worldsError;
	private @Nullable String serversError;
	/** Each target's picture on the GPU, by kind and id (uploaded on this thread once its list is in; freed when hidden). */
	private final Map<String, Texture> textures = new HashMap<>();
	private static int uploads;
	/** The target picked, switched to on the next tick (not inside the click). */
	private WorldSwitch.@Nullable Target picked;
	private boolean switching;

	/**
	 * {@code pauseScreen} is the pause menu this opened over (an engine screen object, shown again on Back); {@code title} is
	 * {@link WorldSwitch#label()}; {@code onServer} opens it on the servers.
	 */
	public WorldSwitchScreen(Object pauseScreen, String title, boolean onServer) {
		super(title, 360, 240);
		this.pauseScreen = pauseScreen;
		this.onServer = onServer;
		this.kind = onServer ? SERVERS : WORLDS;
		this.heading = new DsLabel(DsType.TITLE, title, DsInk.TEXT);
		this.kinds = new DsSegmented(new String[] {"Worlds", "Servers"}, kind, this::showKind);
		kinds.name("Worlds or servers");
	}

	@Override
	protected void build(Node root) {
		root.add(panel);
		root.add(heading);
		root.add(hint);
		root.add(kinds);
		root.add(close);
		root.add(scroll);
		hint.wrap(true);
		load();
		rebuild();
	}

	@Override
	protected void layoutContent(float width, float height) {
		float pw = Math.min(PANEL_W, width - 2 * Ds.S32);
		float maxH = Math.min(PANEL_H, height - 2 * Ds.S24);
		float px = (float) Math.floor((width - pw) / 2);
		float pad = Ds.S24;
		float rowH = Ds.H_MD;

		// The panel is as tall as its rows (no empty block under one or two worlds), at most maxH (past it the rows scroll),
		// and centred on that height.
		float hintW = pw - 2 * pad;
		float hintH = hint.prefHeight(hintW);
		float segW = Math.min(kinds.prefWidth(), pw - 2 * pad);
		float segH = kinds.prefHeight(segW);
		float headH = pad + rowH + Ds.S4 + hintH + Ds.S16 + segH + Ds.S12;
		float listH = Math.max(0, Math.min(maxH - headH - Ds.S12, list.prefHeight(pw)));
		float ph = headH + listH + Ds.S12;
		float py = (float) Math.floor((height - ph) / 2);

		float top = py + pad;
		close.setBounds(px + pw - pad - rowH, top, rowH, rowH);
		// One close control (owner-eye audit 12-20): the X, its tooltip naming Esc; no key cap beside it.
		float capX = close.x();
		float textW = Math.max(0, capX - Ds.S16 - (px + pad));
		float headingH = heading.prefHeight(textW);
		heading.setBounds(px + pad, top + (rowH - headingH) / 2, textW, headingH);

		float hintY = top + rowH + Ds.S4;
		hint.setBounds(px + pad, hintY, hintW, hintH);

		float segY = hintY + hintH + Ds.S16;
		kinds.setBounds(px + pad, segY, segW, segH);

		// The rows keep their own 12-unit inset, so the list spans the panel and their text lines up with the heading.
		float listY = segY + segH + Ds.S12;
		scroll.setBounds(px, listY, pw, listH);
		panel.setBounds(px, py, pw, ph);
	}

	/** Single player keeps the game paused under the picker, as the pause menu did. */
	@Override
	protected boolean pausesGame() {
		return true;
	}

	@Override
	protected void shown() {
		super.shown();
		// Back from Minecraft's chat-report question (a draft kept): the rows answer again, their pictures come back.
		switching = false;
		uploadPictures();
	}

	@Override
	protected void hidden() {
		super.hidden();
		freePictures();
	}

	@Override
	protected void update() {
		super.update();
		WorldSwitch.Target go = picked;
		if (go != null) {
			picked = null;
			WorldSwitch.go(go, this);
			return;
		}
		boolean changed = false;
		if (worldsLoading != null && worldsLoading.isDone()) {
			try {
				worlds = worldsLoading.join();
			} catch (RuntimeException e) {
				worldsError = reason(e);
			}
			worldsLoading = null;
			changed |= kind == WORLDS;
		}
		if (serversLoading != null && serversLoading.isDone()) {
			try {
				servers = serversLoading.join();
			} catch (RuntimeException e) {
				serversError = reason(e);
			}
			serversLoading = null;
			changed |= kind == SERVERS;
		}
		if (changed) {
			uploadPictures();
			rebuild();
		}
	}

	/** Back to the pause menu this opened over, after the close motion. */
	@Override
	protected void finishClose() {
		if (hostIsShown()) {
			hostShow(pauseScreen);
			return;
		}
		super.finishClose();
	}

	// ---------- the lists ----------

	private void load() {
		worldsError = null;
		serversError = null;
		worlds = null;
		servers = null;
		try {
			worldsLoading = WorldSwitch.worlds();
		} catch (RuntimeException | LinkageError e) {
			worldsError = e.getMessage() == null ? "The saves folder couldn't be read." : e.getMessage();
		}
		try {
			serversLoading = WorldSwitch.servers();
		} catch (RuntimeException | LinkageError e) {
			serversError = e.getMessage() == null ? "servers.dat couldn't be read." : e.getMessage();
		}
	}

	private void reload() {
		freePictures();
		load();
		rebuild();
	}

	private void showKind(int index) {
		if (index == kind) {
			return;
		}
		kind = index;
		rebuild();
	}

	/** The hint and rows for the kind shown: skeletons while loading, the rows, or what to do when there are none. */
	private void rebuild() {
		hint.setText(hintText());
		list.clearChildren();
		scroll.scrollToTop();
		boolean showWorlds = kind == WORLDS;
		List<WorldSwitch.Target> items = showWorlds ? worlds : servers;
		String error = showWorlds ? worldsError : serversError;
		if (error != null) {
			list.add(new Notice(showWorlds ? "Couldn't read your worlds" : "Couldn't read your servers", error, this::reload));
		} else if (items == null) {
			for (int i = 0; i < SKELETON_ROWS; i++) {
				list.add(new SkeletonRow());
			}
		} else if (items.isEmpty()) {
			list.add(showWorlds
				? new Notice(onServer ? "No worlds yet" : "No other worlds", "Worlds you create in Singleplayer show up here.", null)
				: new Notice(onServer ? "No other saved servers" : "No saved servers", "Servers you add in Multiplayer show up here.", null));
		} else {
			for (int i = 0; i < items.size(); i++) {
				list.add(row(items.get(i)).divider(i < items.size() - 1));
			}
		}
		list.invalidate();
	}

	private String hintText() {
		if (kind == WORLDS) {
			return onServer ? "Leaves this server, then opens the world you pick." : "Saves this world, then opens the one you pick.";
		}
		return onServer ? "Leaves this server, then joins the one you pick." : "Saves this world, then joins the server you pick.";
	}

	private DsListRow row(WorldSwitch.Target target) {
		DsListRow row = new DsListRow(target.name(), describe(target)).leading(new Picture(target));
		if (target.unavailable() != null) {
			row.unavailable(target.unavailable());
			return row;
		}
		Runnable pick = () -> pick(target);
		DsButton go = new DsButton(target.server() ? "Join" : "Play", DsButton.Kind.SECONDARY, pick).size(DsButton.Size.SM);
		go.name((target.server() ? "Join " : "Play ") + target.name());
		return row.control(go).onClick(pick);
	}

	private void pick(WorldSwitch.Target target) {
		if (switching) {
			return;
		}
		switching = true;
		picked = target;
	}

	/** "Creative · 2 h ago" for a world; the host name (or nothing) for a server. */
	static String describe(WorldSwitch.Target target) {
		if (target.server()) {
			return target.detail();
		}
		String when = ago(target.lastPlayed(), System.currentTimeMillis());
		if (target.detail().isEmpty()) {
			return when;
		}
		return when.isEmpty() ? target.detail() : target.detail() + " · " + when;
	}

	/** "Just now", "12 min ago", "2 h ago", "3 days ago", else the date; "" when never played. */
	static String ago(long played, long now) {
		if (played <= 0) {
			return "";
		}
		long minutes = Math.max(0, now - played) / 60_000L;
		if (minutes < 1) {
			return "Just now";
		}
		if (minutes < 60) {
			return minutes + " min ago";
		}
		long hours = minutes / 60;
		if (hours < 24) {
			return hours + " h ago";
		}
		long days = hours / 24;
		if (days < 30) {
			return days == 1 ? "Yesterday" : days + " days ago";
		}
		return DATE.format(Instant.ofEpochMilli(played).atZone(ZoneId.systemDefault()));
	}

	private static String reason(RuntimeException e) {
		Throwable cause = e;
		while (cause instanceof CompletionException && cause.getCause() != null) {
			cause = cause.getCause();
		}
		String message = cause.getMessage();
		return message == null || message.isBlank() ? "Something went wrong reading them." : message;
	}

	// ---------- pictures ----------

	private static String key(WorldSwitch.Target target) {
		return (target.server() ? "s:" : "w:") + target.id();
	}

	/** Each loaded target's icon on the GPU once (render thread). */
	private void uploadPictures() {
		upload(worlds);
		upload(servers);
	}

	private void upload(@Nullable List<WorldSwitch.Target> items) {
		if (items == null) {
			return;
		}
		for (WorldSwitch.Target target : items) {
			Pixels icon = target.icon();
			if (icon == null || icon.width() <= 0 || icon.height() <= 0 || textures.containsKey(key(target))) {
				continue;
			}
			try {
				textures.put(key(target), Texture.upload("world_switch/icon_" + (++uploads), icon.width(), icon.height(), icon.argb(), false));
			} catch (RuntimeException | LinkageError e) {
				// No picture: the row shows the world or server glyph.
			}
		}
	}

	private void freePictures() {
		for (Texture texture : textures.values()) {
			texture.release();
		}
		textures.clear();
	}

	/** A row's 32 px picture: the world icon or server favicon as it is, else a flat tile with the name's first letter. */
	private final class Picture extends Node {
		private final WorldSwitch.Target target;
		private final TextLine letter;

		Picture(WorldSwitch.Target target) {
			this.target = target;
			String name = target.name().trim();
			this.letter = DsType.line(DsType.STRONG, name.isEmpty() ? "?" : name.substring(0, name.offsetByCodePoints(0, 1)).toUpperCase(Locale.ROOT));
		}

		@Override
		protected void paint(Canvas c) {
			float r = Ds.rTag();
			Texture texture = textures.get(key(target));
			Pixels icon = target.icon();
			if (texture != null && icon != null) {
				int x0 = c.px(x);
				int y0 = c.px(y);
				c.texture(texture, x0, y0, c.px(x + w) - x0, c.px(y + h) - y0, icon.width(), icon.height(), 0xFFFFFFFF);
				DsPaint.surface(c, x, y, w, h, r, 0, DsTheme.LINE);
				return;
			}
			DsPaint.surface(c, x, y, w, h, r, DsTheme.SURFACE_3, DsTheme.LINE);
			DsPaint.textCentered(c, letter, x + w / 2, y + h / 2, w, DsTheme.TEXT_2);
		}
	}

	/** A loading row: picture, name and detail as still flat blocks, the row's height and inset. */
	private static final class SkeletonRow extends Node {
		@Override
		public float prefHeight(float width) {
			return Ds.ROW_DESC;
		}

		@Override
		protected void paint(Canvas c) {
			float left = x + Ds.S24;
			float pic = 16;
			int fill = DsTheme.SURFACE_3;
			DsPaint.surface(c, left, y + (h - pic) / 2, pic, pic, Ds.rTag(), fill, 0);
			float tx = left + pic + Ds.S12;
			float tw = Math.max(0, w - (tx - x) - Ds.S24);
			DsPaint.surface(c, tx, y + h / 2 - 7, tw * 0.45F, 5, Ds.rTag(), fill, 0);
			DsPaint.surface(c, tx, y + h / 2 + 2, tw * 0.3F, 4, Ds.rTag(), fill, 0);
		}
	}

	/** An empty list or a read error in words: a title, one line, and Try again where it helps. Left-aligned with the rows' text. */
	private static final class Notice extends Node {
		private final DsLabel title;
		private final DsLabel text;
		private final @Nullable DsButton action;

		Notice(String title, String text, @Nullable Runnable retry) {
			this.title = add(new DsLabel(DsType.LABEL, title, DsInk.TEXT).wrap(true));
			this.text = add(new DsLabel(DsType.BODY, text, DsInk.TEXT_3).wrap(true));
			this.action = retry == null ? null : add(new DsButton("Try again", DsButton.Kind.SECONDARY, retry).size(DsButton.Size.SM));
		}

		private float textWidth(float width) {
			return Math.max(Ds.S24, width - 2 * Ds.S24);
		}

		@Override
		public float prefHeight(float width) {
			float tw = textWidth(width);
			float hgt = Ds.S12 + title.prefHeight(tw) + Ds.S4 + text.prefHeight(tw) + Ds.S12;
			if (action != null) {
				hgt += action.prefHeight(action.prefWidth()) + Ds.S12;
			}
			return hgt;
		}

		@Override
		protected void layout() {
			float tw = textWidth(w);
			float left = x + Ds.S24;
			float top = y + Ds.S12;
			float th = title.prefHeight(tw);
			title.setBounds(left, top, tw, th);
			top += th + Ds.S4;
			float bh = text.prefHeight(tw);
			text.setBounds(left, top, tw, bh);
			top += bh + Ds.S12;
			if (action != null) {
				float aw = action.prefWidth();
				action.setBounds(left, top, aw, action.prefHeight(aw));
			}
		}
	}

	private static final class Panel extends Node {
		@Override
		protected void paint(Canvas c) {
			float r = Ds.rPanel();
			DsPaint.elevation(c, x, y, w, h, r, 3);
			DsPaint.surface(c, x, y, w, h, r, DsTheme.SURFACE_1, DsTheme.LINE);
		}
	}
}
