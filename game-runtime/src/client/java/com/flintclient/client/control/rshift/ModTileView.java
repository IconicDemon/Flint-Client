package com.flintclient.client.control.rshift;

import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.feature.ServerRules;
import com.flintclient.client.control.model.ModuleDescriptor;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Kit;
import com.flintclient.client.ui.kit.KitScreen;
import com.flintclient.client.ui.kit.Pressable;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsMotion;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsSound;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * One mod on the 1.0.9 grid: Flint's own tile (r2 ruling, 12-20), corner-anchored, never a centred stack with a footer. 253 x 112
 * px at 1080p: the mod's pixel icon at the top left (48 px, whole scales, its accent pixels lit only when on: {@link ModIcons}; real
 * items only for Armor and Totem), the name at the bottom left (wrapped at a space onto a second line when it must, never cut),
 * and a small switch at the top right in a 56 x 32 px hit area. The switch, or a right-click anywhere, turns the mod on or off (a
 * click sound; the icon's accent cross-fades over 140 ms); the rest of the tile opens the mod's page. The favorite heart shows
 * left of the switch under the pointer (always when a favorite); a new mod has a 6 px accent square after its name. Flat surface,
 * 1 px border, no divider, no footer, no glow. A mod this line can't have: dashed edge, "Not on <version>" where the switch goes,
 * not clickable; one the server keeps off says "Off on this server" there (its page still opens). A favorite can be dragged onto
 * another to take its place. Render thread; nothing allocated per frame.
 */
final class ModTileView extends Pressable {
	/** A tile's height with a one-line name, in units (112 px at 1080p); a two-line name grows the row (ModGridView.tileH). */
	static final float HEIGHT = 56;
	/** Inner padding: 12 px at 1080p. */
	private static final float PAD = 6;
	/** The icon's box: 48 px at 1080p (the 16 px pictures at 3x). */
	private static final float ICON = 24;
	/** The switch's hit area at the top right: 56 x 32 px at 1080p. */
	private static final float HIT_W = 28;
	private static final float HIT_H = 16;
	/** The "New" square: 6 px. */
	/** Room kept after a new mod's name for its "New" tag (units). */
	private static final float NEW_W = 22;
	private static final TextLine NEW_TAG = DsType.line(DsType.CAPTION, "New");
	/** The on/off cross-fade: about 140 ms (D20). */
	private static final float FADE = 0.047F;
	/** Whether tiles show the icon (MenuQa.tileIcons shows either in a tour). Off: the name moves up to the top. */
	static volatile boolean plates = true;

	final Catalog.Mod mod;
	private final ModGridView view;
	private final ItemArt.Pic picture;
	final boolean works;
	final SearchMatch match;
	int order;
	int rank = SearchMatch.NONE;
	int favouriteAt = Integer.MAX_VALUE;
	boolean onWhenSorted;

	/** The name: one centred line when it fits, else two (split at a space), else one cut with "…" and the name as the tooltip. */
	private final TextLine name;
	private final TextLine nameTop = DsType.line(DsType.LABEL, "");
	private final TextLine nameBottom = DsType.line(DsType.LABEL, "");
	private final TextLine probeTop = DsType.line(DsType.LABEL, "");
	private final TextLine probeBottom = DsType.line(DsType.LABEL, "");
	/** 1: the name fits; 2: it takes two lines; 0: cut with "…" (the last resort). */
	private int nameRows = 1;
	private float nameFor = -1;
	private int nameInk = DsTheme.TEXT_2;
	private final boolean fresh;
	private final TextLine missingWord = DsType.line(DsType.CAPTION, "Not on " + com.flintclient.client.platform.MenuHost.minecraftVersion());
	private final TextLine serverWord = DsType.line(DsType.CAPTION, "Off on this server");
	private final Heart heart;
	private final com.flintclient.client.ui.kit.ds.DsToggle toggle;
	private final State state;

	/** On Home (a pinned mod): no grid around it, so no drag and the pointer counts anywhere over it. */
	private boolean home;
	/** Where the last press went down, until its release (NaN otherwise: Enter or Space opens the page, never the switch). */
	private float downX = Float.NaN;
	private float downY = Float.NaN;
	private boolean dragging;
	/** 0..1, eased: the pointer over the tile's body (not its switch). */
	private float pointer;
	/** 0..1, eased: the pointer anywhere over the tile (the heart shows). */
	private float anywhere;
	/** Whether the pointer was over the body / anywhere over the tile on the frame before (an arrival starts a step in). */
	private boolean pointerWas;
	private boolean anywhereWas;
	/** 0..1, eased over about 140 ms: off to on (the icon's colour, the name's ink). */
	private float lit;

	ModTileView(ModGridView view, Catalog.Mod mod) {
		super(null);
		this.view = view;
		this.mod = mod;
		this.works = ModGridView.works(mod);
		this.picture = ItemArt.of(mod.key());
		this.state = new State();
		name(mod.name());
		setAction(this::open);
		name = DsType.line(DsType.LABEL, mod.name());
		fresh = mod.categories().contains(Catalog.Category.NEW);
		heart = add(new Heart());
		toggle = add(new com.flintclient.client.ui.kit.ds.DsToggle(on(), value -> toggle()));
		toggle.name(mod.name() + " on or off");
		StringBuilder words = new StringBuilder(mod.searchText());
		for (Catalog.Section s : mod.sections()) {
			words.append(' ').append(s.title());
			for (Catalog.Row row : s.rows()) {
				words.append(' ').append(row.label());
			}
		}
		match = new SearchMatch(mod.name(), words.toString());
		lit = on() ? 1 : 0;
		if (!works) {
			// Not on this line: no hover, no press; why is its tooltip.
			setDisabled(state.reason());
			toggle.setVisible(false);
		}
	}

	/** Marks this tile as one of Home's pinned mods. */
	ModTileView onHome() {
		home = true;
		return this;
	}

	/** Whether it is on (a group card: any member), in the layout in use. */
	boolean on() {
		if (!works) {
			return false;
		}
		if (mod.group()) {
			return mod.membersOn() > 0;
		}
		ModuleDescriptor m = mod.module();
		return m != null && ControlState.layout().module(m).enabled();
	}

	/** The tile's click: the mod's page, with the click sound. */
	private void open() {
		if (!works) {
			return;
		}
		boolean onSwitch = inSwitch(downX, downY);
		downX = Float.NaN;
		downY = Float.NaN;
		if (onSwitch) {
			toggle();
			return;
		}
		DsSound.click();
		view.menu.openMod(mod);
	}

	/** Whether (mx, my) is in the switch's hit area at the top right. */
	private boolean inSwitch(float mx, float my) {
		return mx >= x + w - HIT_W - PAD / 2 && mx <= x + w && my >= y && my <= y + HIT_H + PAD / 2;
	}

	/** The switch: the mod on or off (a group: see {@link State#toggle}), with the click sound. */
	private void toggle() {
		if (!works || state.serverReason() != null) {
			return;
		}
		DsSound.click();
		state.toggle();
		view.changed(false);
	}

	/** 0: the pointer is elsewhere; 1: over the tile's body (or its heart); 2: over its switch. */
	private int pointerAt() {
		KitScreen s = screen();
		if (s == null || !works) {
			return 0;
		}
		com.flintclient.client.ui.kit.Node over = s.hovered();
		if (over == null || !contains(over) || (!home && !view.inGrid(s.mouseX(), s.mouseY()))) {
			return 0;
		}
		return over == toggle ? 2 : 1;
	}

	@Override
	public String narration() {
		return withReason(mod.name() + ", " + state.word() + (view.settings().isFavorite(mod.favoriteKey()) ? ", favorite" : "") + ", opens its settings");
	}

	// ---- drag a favourite onto another to reorder

	@Override
	public boolean mouseDown(float mx, float my, int button) {
		downX = mx;
		downY = my;
		dragging = false;
		if (button == 1) {
			// A right-click anywhere on the tile switches the mod.
			if (works) {
				toggle();
			}
			return true;
		}
		return super.mouseDown(mx, my, button);
	}

	@Override
	public void mouseDrag(float mx, float my) {
		if (!dragging && !home && !view.searching() && view.settings().isFavorite(mod.favoriteKey()) && Math.hypot(mx - downX, my - downY) > Ds.S8) {
			dragging = true;
			view.dragged = this;
		}
		if (dragging) {
			view.dragDx = mx - downX;
			view.dragDy = my - downY;
		}
	}

	@Override
	public void mouseUp(float mx, float my, int button) {
		if (!dragging) {
			super.mouseUp(mx, my, button);
			downX = Float.NaN;
			downY = Float.NaN;
			return;
		}
		dragging = false;
		boolean held = view.dragged == this;
		view.dragged = null;
		if (held) {
			view.dropFavourite(this, view.tileAt(mx, my, this));
		}
	}

	// ---- layout and paint

	/** The height this tile's content needs: the icon, then the name (one line or two) under it; at least {@link #HEIGHT}. */
	float contentHeight(float width) {
		int rows = splitName(nameRoom(width), false) == 2 ? 2 : 1;
		return Math.max(HEIGHT, PAD + (plates ? ICON + Ds.S4 : HIT_H) + rows * DsType.lineHeight(DsType.LABEL) + PAD);
	}

	/** The name's room: the tile's width less the padding and, for a new mod, its "New" tag. */
	private float nameRoom(float width) {
		return Math.max(1, width - 2 * PAD - (fresh ? NEW_W + Ds.S4 : 0));
	}

	/**
	 * How the name goes in {@code textW} units: 1 (it fits), 2 (two lines, split at the space that balances them best, each line
	 * fitting) or 0 (no split fits: cut with "…"). {@code keep} stores the two lines for painting.
	 */
	private int splitName(float textW, boolean keep) {
		Canvas c = measure();
		if (!DsPaint.overflows(c, name, textW)) {
			return 1;
		}
		String text = name.text();
		int best = -1;
		float bestWidest = Float.MAX_VALUE;
		for (int i = text.indexOf(' '); i > 0; i = text.indexOf(' ', i + 1)) {
			probeTop.set(text.substring(0, i));
			probeBottom.set(text.substring(i + 1));
			float widest = Math.max(DsPaint.width(c, probeTop), DsPaint.width(c, probeBottom));
			if (widest <= textW && widest < bestWidest) {
				best = i;
				bestWidest = widest;
			}
		}
		if (best < 0) {
			return 0;
		}
		if (keep) {
			nameTop.set(text.substring(0, best));
			nameBottom.set(text.substring(best + 1));
		}
		return 2;
	}

	/** The name's top: its last line sits on the bottom padding. */
	private float nameY() {
		return y + h - PAD - (nameRows == 2 ? 2 : 1) * DsType.lineHeight(DsType.LABEL);
	}

	@Override
	protected void layout() {
		// The switch at the top right, centred in its 56 x 32 px hit area; the heart left of it.
		float tw = com.flintclient.client.ui.kit.ds.DsToggle.TRACK_W;
		float th = com.flintclient.client.ui.kit.ds.DsToggle.TRACK_H;
		float sx = x + w - PAD - tw;
		float sy = y + PAD;
		toggle.setBounds(sx, sy, tw, th);
		float hs = Ds.S24;
		heart.setBounds(sx - Ds.S4 - hs, sy + th / 2 - hs / 2, hs, hs);
		float textW = nameRoom(w);
		if (textW != nameFor) {
			nameFor = textW;
			nameRows = splitName(textW, true);
			if (works) {
				tooltip(nameRows == 0 ? mod.name() : null);
			}
		}
	}

	@Override
	protected void paint(Canvas c) {
		int at = pointerAt();
		float pointerTo = at == 1 ? 1.0F : 0.0F;
		float anywhereTo = at != 0 ? 1.0F : 0.0F;
		if (!DsMotion.reduced()) {
			// The frame the pointer arrives already shows part of the tint, as every kit control's hover does (Node: Motion.HOVER_LEAD;
			// review 12-22, round 3: the tile's own ease showed nothing until the frame after).
			if (pointerTo > 0 && !pointerWas) {
				pointer = Math.max(pointer, com.flintclient.client.ui.Motion.HOVER_LEAD);
			}
			if (anywhereTo > 0 && !anywhereWas) {
				anywhere = Math.max(anywhere, com.flintclient.client.ui.Motion.HOVER_LEAD);
			}
		}
		pointerWas = pointerTo > 0;
		anywhereWas = anywhereTo > 0;
		pointer = Kit.approach(pointer, pointerTo, com.flintclient.client.ui.Motion.tau(pointer, pointerTo, com.flintclient.client.ui.Motion.HOVER_IN, com.flintclient.client.ui.Motion.HOVER_OUT));
		anywhere = Kit.approach(anywhere, anywhereTo, com.flintclient.client.ui.Motion.tau(anywhere, anywhereTo, com.flintclient.client.ui.Motion.HOVER_IN, com.flintclient.client.ui.Motion.HOVER_OUT));
		boolean on = on();
		lit = DsMotion.reduced() ? (on ? 1 : 0) : Kit.approach(lit, on ? 1.0F : 0.0F, FADE);
		String blocked = state.serverReason();
		float hover = Math.max(pointer, view.dragged == this ? 1 : 0);
		int ink = DsTheme.TEXT;
		boolean light = DsTheme.light();
		nameInk = !works || blocked != null ? DsTheme.TEXT_3 : DsTheme.TEXT;
		float r = Ds.rCard();
		if (view.dragged == this) {
			DsPaint.elevation(c, x, y, w, h, r, 2);
		}
		if (!works) {
			dashed(c, r, DsTheme.alpha(ink, 0.22F));
		} else {
			// One quiet flat surface in the theme's own colour (opaque unless the Glass option is on); the body under the pointer
			// lighter, pressed a touch darker. On is shown by the icon and the word, not by the tile.
			int fill = DsTheme.SURFACE_1;
			// Hover: surface 7 % lighter (5 % darker on a light theme), a clear step (review 12-22: 3 % read as nothing), and a
			// brighter edge; pressed 4 % darker.
			fill = DsTheme.mix(fill, light ? 0xFF000000 : 0xFFFFFFFF, (light ? 0.05F : 0.07F) * hover);
			fill = DsTheme.mix(fill, 0xFF000000, 0.04F * press);
			// The edge: at least 1.5:1 on light themes (Ice Cream), quiet on dark ones.
			float edge = light ? 0.30F + 0.14F * Math.max(hover, anywhere * 0.5F) : 0.10F + 0.16F * Math.max(hover, anywhere * 0.5F);
			DsPaint.surface(c, x, y, w, h, r, fill, DsTheme.alpha(ink, edge));
		}
		if (plates) {
			float cx = x + PAD + ICON / 2;
			float cy = y + PAD + ICON / 2;
			// Flint's own pixel icon in the accent when on, grey when off; else the mod's real item.
			int iconPx = ItemArt.fitPx(c.px(ICON), ItemArt.tilePx(c.unitScale()));
			if (!ModIcons.drawPx(c, mod, cx, cy, iconPx, ModIcons.tint(lit))) {
				ItemArt.drawPx(c, picture, cx, cy, iconPx);
			}
			if (!works) {
				int box = c.px(ICON);
				c.fill(c.px(cx) - box / 2, c.px(cy) - box / 2, c.px(cx) + box / 2, c.px(cy) + box / 2, DsTheme.alpha(DsTheme.SURFACE_1, 0.6F));
			}
		}
		// The name at the bottom left: one line, two (split at a space), or (last resort) cut with "…" and the name as the tooltip.
		float nh = DsType.lineHeight(DsType.LABEL);
		float tx = x + PAD;
		float textW = nameRoom(w);
		float ny = nameY();
		TextLine last = name;
		if (nameRows == 2) {
			DsPaint.text(c, nameTop, tx, ny + nh / 2, textW, nameInk);
			DsPaint.text(c, nameBottom, tx, ny + nh * 1.5F, textW, nameInk);
			last = nameBottom;
		} else {
			DsPaint.text(c, name, tx, ny + nh / 2, textW, nameInk);
		}
		// "New": the word, small, in the accent after the name (a mark that says what it means).
		if (fresh && works) {
			float lw = Math.min(textW, DsPaint.width(c, last));
			float dx = tx + lw + Ds.S4 + 1;
			float dy = ny + (nameRows == 2 ? nh : 0) + nh / 2;
			DsPaint.text(c, NEW_TAG, dx, dy, NEW_W, DsTheme.ACCENT_TEXT);
		}
		// The switch at the top right; a mod that can't be switched here says why in its place.
		boolean switchable = works && blocked == null;
		toggle.setVisible(switchable);
		toggle.setOn(on);
		if (!switchable) {
			TextLine why = blocked != null ? serverWord : missingWord;
			float ww = Math.min(DsPaint.width(c, why), Math.max(0, w - 2 * PAD - ICON - Ds.S8));
			DsPaint.text(c, why, x + w - PAD - ww, y + PAD + com.flintclient.client.ui.kit.ds.DsToggle.TRACK_H / 2, ww, DsTheme.TEXT_3);
		}
		DsPaint.focusRing(c, x, y, w, h, Ds.rCard(), focus);
	}

	/** A 1 px dashed edge (no glass under it): the straight runs dashed 6 px on, 4 px off; the corners left open. */
	private void dashed(Canvas c, float r, int argb) {
		int x0 = c.px(x);
		int y0 = c.px(y);
		int x1 = c.px(x + w);
		int y1 = c.px(y + h);
		int rad = Math.min(c.px(r), Math.min(x1 - x0, y1 - y0) / 2);
		int dash = Math.max(3, c.px(3));
		int step = dash + Math.max(2, c.px(2));
		for (int i = x0 + rad; i < x1 - rad; i += step) {
			int e = Math.min(i + dash, x1 - rad);
			c.fill(i, y0, e, y0 + 1, argb);
			c.fill(i, y1 - 1, e, y1, argb);
		}
		for (int j = y0 + rad; j < y1 - rad; j += step) {
			int e = Math.min(j + dash, y1 - rad);
			c.fill(x0, j, x0 + 1, e, argb);
			c.fill(x1 - 1, j, x1, e, argb);
		}
	}

	// ---- the heart

	/** The favorite heart: hidden at rest, an outline under the pointer, filled in the accent when a favorite; it pops when picked. */
	private final class Heart extends Pressable {
		private float pop;

		Heart() {
			super(null);
			name("Favorite " + mod.name());
			tooltip("Favorite");
			setAction(() -> {
				view.settings().toggleFavorite(mod.favoriteKey());
				pop = 1;
				view.changed(true);
			});
		}

		private boolean fav() {
			return view.settings().isFavorite(mod.favoriteKey());
		}

		@Override
		public String narration() {
			return accessibleName() + (fav() ? ", on" : ", off");
		}

		@Override
		protected void paint(Canvas c) {
			pop = Kit.approach(pop, 0, 0.065F);
			boolean fav = fav();
			float shown = fav ? 1 : works ? Math.max(Math.max(anywhere, hover), focus) : 0;
			if (shown <= 0.01F) {
				return;
			}
			// 1 -> 1.2 -> 1 over about 200 ms.
			float size = Ds.ICON_SM * (1 + 0.8F * pop * (1 - pop));
			int ink = fav ? DsTheme.mix(DsTheme.ACCENT, DsTheme.ACCENT_HOVER, hover) : DsTheme.mix(DsTheme.TEXT_3, DsTheme.TEXT, hover);
			PixelHeart.draw(c, x + w / 2, y + h / 2, size, fav, ink, shown);
			DsPaint.focusRing(c, x + 3, y + 3, w - 6, h - 6, Ds.rTag(), focus);
		}
	}

	// ---- the state

	/**
	 * What switching does. A single mod's turns its module on or off. A group card's is on while any member is on: turning it off
	 * switches every member off and remembers which were on; turning it on brings those back (or the first member, the first
	 * time). The server you play on may keep a mod off: then the tile says so and can't be switched.
	 */
	private final class State {
		private final Rows.@Nullable Enabled access;
		private final List<ModuleDescriptor> remembered = new ArrayList<>();
		private int rulesSeen = Integer.MIN_VALUE;
		private @Nullable String serverReason;

		State() {
			ModuleDescriptor m = mod.module();
			access = !mod.group() && m != null && m.status().usable() ? new Rows.Enabled(m) : null;
		}

		/** Why this line can't have the mod. */
		String reason() {
			ModuleDescriptor m = mod.module();
			String unavailable = mod.unavailable();
			String note = m == null ? null : m.statusNote();
			return unavailable != null ? unavailable : m == null ? "Flint doesn't have this mod yet"
				: note != null ? note : "Not on this Minecraft version";
		}

		void toggle() {
			if (mod.group()) {
				flipGroup();
			} else if (access != null) {
				access.set(!(Boolean) access.get());
			}
		}

		private void flipGroup() {
			if (mod.membersOn() > 0) {
				remembered.clear();
				for (ModuleDescriptor m : mod.members()) {
					if (m.status().usable() && ControlState.layout().module(m).enabled()) {
						remembered.add(m);
						new Rows.Enabled(m).set(Boolean.FALSE);
					}
				}
				return;
			}
			boolean any = false;
			for (ModuleDescriptor m : remembered) {
				if (m.status().usable()) {
					new Rows.Enabled(m).set(Boolean.TRUE);
					any = true;
				}
			}
			if (!any) {
				for (ModuleDescriptor m : mod.members()) {
					if (m.status().usable()) {
						new Rows.Enabled(m).set(Boolean.TRUE);
						break;
					}
				}
			}
		}

		/** Why the server you play on keeps this mod off, or null (read again only when the rules change). */
		@Nullable String serverReason() {
			int revision = ServerRules.revision();
			if (access == null || revision == rulesSeen) {
				return serverReason;
			}
			rulesSeen = revision;
			ModuleDescriptor m = mod.module();
			String reason = m == null ? null : ServerRules.reason(m.id());
			if (reason == null ? serverReason != null : !reason.equals(serverReason)) {
				serverReason = reason;
			}
			return serverReason;
		}

		String word() {
			if (!works) {
				return "unavailable";
			}
			if (mod.group()) {
				return mod.membersOn() + " of " + mod.members().size() + " on";
			}
			return on() ? "on" : "off";
		}
	}
}
