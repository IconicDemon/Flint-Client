/*
 * Based on TierTagger (https://github.com/mctiers-dev/TierTagger), Copyright (c) 2025 MCTiers, mctiers.com.
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at http://mozilla.org/MPL/2.0/.
 */
package com.flintclient.client.control.rshift;

import static com.flintclient.client.control.rshift.MenuStyle.d;
import static com.flintclient.client.control.rshift.MenuStyle.r;

import com.flintclient.client.FlintLog;
import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.feature.tiers.TierLists;
import com.flintclient.client.control.feature.tiers.TierLists.Named;
import com.flintclient.client.control.feature.tiers.TierLists.Profile;
import com.flintclient.client.control.feature.tiers.TierLists.TierList;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.control.model.mods.PlayerMods;
import com.flintclient.client.control.rshift.MenuStyle.Label;
import com.flintclient.client.control.rshift.MenuStyle.Type;
import com.flintclient.client.platform.Clock;
import com.flintclient.client.platform.Faces;
import com.flintclient.client.platform.Frame;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.FontFace;
import com.flintclient.client.render.Palette;
import com.flintclient.client.ui.Motion;
import com.flintclient.client.ui.kit.KitScreen;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.TextField;
import com.flintclient.legacy.Flint;
import com.flintclient.legacy.mods.TierTagger;
import com.mojang.authlib.GameProfile;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.living.player.RemoteClientPlayerEntity;
import net.minecraft.client.gui.screen.game.inventory.SurvivalInventoryScreen;
import net.minecraft.client.render.platform.GlStateManager;
import net.minecraft.resource.Identifier;
import org.jspecify.annotations.Nullable;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

/**
 * Tier Tagger's player search on 1.8.9, as on the other lines: type a name, see that player's profile on the chosen tier list
 * (region, points, global rank and every gamemode's tier, best first, in its colour, with its peak). Opened from Tier Tagger's
 * page. Flint's own window (the Right Shift menu's look and font), since 1.8.9's GUI has none of newer Minecraft's widgets.
 * The answer comes off the game's thread and is taken in on the next frame.
 */
public final class TierSearchScreen extends KitScreen {
	private static final Map<String, Integer> REGIONS = new HashMap<String, Integer>();
	private static final long CLOSE_TIMEOUT_MILLIS = 400;
	private static final int ERROR = 0xFFFF6A6E;

	static {
		REGIONS.put("NA", 0xFF6A6E);
		REGIONS.put("EU", 0x6AFF6E);
		REGIONS.put("SA", 0xFF9900);
		REGIONS.put("AU", 0xF6B26B);
		REGIONS.put("ME", 0xFFD966);
		REGIONS.put("AS", 0xC27BA0);
		REGIONS.put("AF", 0x674EA7);
	}

	private final @Nullable Object parent;
	private final MenuMotion motion = new MenuMotion();
	private @Nullable Window window;
	private @Nullable CompletableFuture<?> pending;
	/** The answer, handed over from the network thread (a Profile, or a Throwable); taken in on the game's thread. */
	private volatile @Nullable Object answer;
	/** The searched player's picture (made for the world it was made in), and the skin last logged for it. */
	private @Nullable SkinModel model;
	private static final java.nio.FloatBuffer MODELVIEW = BufferUtils.createFloatBuffer(16);
	private @Nullable Object modelWorld;
	private @Nullable Identifier skinLogged;
	private boolean closing;
	private boolean framed;
	private long closingSince;

	/** Closing goes back to {@code parent} (null: the game). */
	public TierSearchScreen(@Nullable Object parent) {
		super("Player Search", 240, 160);
		this.parent = parent;
	}

	@Override
	protected void build(Node root) {
		window = root.add(new Window());
	}

	@Override
	protected void layoutContent(float width, float height) {
		if (window != null) {
			window.setBounds(0, 0, width, height);
		}
	}

	@Override
	protected int computeUiScale(int windowW, int windowH) {
		return MenuStyle.apply(windowW, windowH);
	}

	@Override
	protected int minecraftFontScale() {
		return MenuStyle.pixelScale();
	}

	@Override
	protected TooltipLook tooltipLook() {
		return MenuStyle.tooltipLook();
	}

	@Override
	protected void initialFocus(boolean keyboard) {
		if (window != null) {
			focus(window.name);
		}
	}

	@Override
	protected void shown() {
		super.shown();
		motion.open();
	}

	@Override
	protected void update() {
		Object got = answer;
		if (got != null && window != null) {
			answer = null;
			pending = null;
			window.answered(got);
		}
		if (closing && Clock.millis() - closingSince > CLOSE_TIMEOUT_MILLIS) {
			finish();
		}
	}

	@Override
	protected void closeRequested() {
		if (!closing) {
			closing = true;
			closingSince = Clock.millis();
			motion.close();
			CompletableFuture<?> asked = pending;
			if (asked != null) {
				asked.cancel(true);
				pending = null;
			}
		}
	}

	@Override
	protected void onEscape() {
		closeRequested();
	}

	@Override
	protected boolean acceptsInput() {
		return motion.opening();
	}

	/** Fading out, a key closes it now and is the game's, as after any closed screen (MenuClose). */
	@Override
	protected boolean keyDown(com.flintclient.client.platform.KeyInput event) {
		if (closing && MenuClose.press(false, false) == MenuClose.Press.LEAVE_NOW) {
			finish();
			return hostIsShown();
		}
		return super.keyDown(event);
	}

	private void finish() {
		closing = false;
		if (hostIsShown()) {
			hostShow(parent);
		}
	}

	private void search() {
		if (window == null || pending != null || closing) {
			return;
		}
		String query = window.name.text().trim();
		if (query.isEmpty()) {
			return;
		}
		TierTagger tagger = Flint.modules().tierTagger;
		ModuleState state = tagger.state();
		TierLists.use(TierList.values()[Math.max(0, Math.min(TierList.values().length - 1, state.option(PlayerMods.TierTagger.LIST)))]);
		window.loading(query);
		com.flintclient.client.ui.kit.Kit.clickSound();
		final String asked = query;
		pending = TierLists.search(query).handle((profile, error) -> {
			if (error != null) {
				FlintLog.LOGGER.info("Tier Tagger search: " + asked + " not found on " + TierLists.list().title() + " (" + error + ")");
				answer = error;
			} else {
				FlintLog.LOGGER.info("Tier Tagger search: " + profile.name() + " on " + TierLists.list().title() + ": " + profile.rankings().size()
					+ " gamemodes, region " + profile.region() + ", " + profile.points() + " points, global rank #" + profile.overall());
				answer = profile;
			}
			return null;
		});
	}

	/** The game behind, dimmed with the fade; the window rises in. */
	@Override
	protected void paintBackdrop(Canvas c) {
		boolean first = !framed;
		framed = true;
		MenuStyle.applyTheme(ControlState.settings().menuTheme());
		if (motion.advance(first ? 0 : Motion.frameSeconds())) {
			finish();
		}
		float shown = motion.shown();
		setOpacity(shown);
		setContentShift(motion.offset(r(12), r(6)));
		setContentZoom(motion.zoom(0.97F, 0.985F));
		if (!hostInWorld()) {
			hostPaintMenuBackdrop(c);
			c.frame().nextLayer();
		}
		float before = c.opacity();
		c.setOpacity(before * shown * 0.7F);
		c.fill(0, 0, c.px(hostGuiWidth()), c.px(hostGuiHeight()), MenuStyle.scrim(hostInWorld()));
		c.setOpacity(before);
	}

	/** The window: a magnifier and "Player Search", the name, what was found, and Close and Search. */
	private final class Window extends Node {
		private static final float W = 640;
		private static final float BASE_H = 340;
		private static final float ROW = 40;
		private static final float PAD = 32;
		private static final float MODEL_W = 150;
		private static final float MODEL_H = 230;
		private final Label title = new Label(Type.PAGE_TITLE, "Player Search");
		private final Label sub = new Label(Type.ROW_NOTE, "");
		private final Label nameCaption = new Label(Type.CAPTION, "USERNAME");
		private final Label status = new Label(Type.ROW_NOTE, "Type a Minecraft name, then Search");
		private final Label regionLabel = new Label(Type.ROW_LABEL, "");
		private final NameField name;
		private final PageControls.TextButton close;
		private final PageControls.TextButton search;
		private final List<Tier> tiers = new ArrayList<Tier>();
		private int statusColor = -1;
		private int regionColor = 0xFFFFFFFF;
		private @Nullable Profile found;
		private float px;
		private float py;
		private float pw;
		private float ph;
		private float mx;
		private float my;
		private float mw;
		private float mh;

		Window() {
			name = add(new NameField());
			name.onSubmit(text -> TierSearchScreen.this.search());
			name.onEscape(TierSearchScreen.this::closeRequested);
			close = add(new PageControls.TextButton("Close", null, PageControls.Look.PLAIN, TierSearchScreen.this::closeRequested));
			search = add(new PageControls.TextButton("Search", Glyph.SEARCH, PageControls.Look.ACCENT, TierSearchScreen.this::search));
		}

		void loading(String query) {
			clearTiers();
			found = null;
			status.set("Looking " + query + " up on " + TierLists.list().title() + "...");
			statusColor = -1;
			invalidate();
		}

		void answered(Object got) {
			clearTiers();
			if (!(got instanceof Profile)) {
				found = null;
				status.set("Unknown player on " + TierLists.list().title());
				statusColor = ERROR;
				invalidate();
				return;
			}
			Profile profile = (Profile) got;
			found = profile;
			String region = profile.region() == null ? "?" : profile.region();
			regionColor = 0xFF000000 | REGIONS.getOrDefault(region.toUpperCase(Locale.ROOT), 0xFFFFFF);
			regionLabel.set(region);
			status.set(profile.name() + "   ·   " + profile.points() + (profile.points() == 1 ? " point" : " points") + "   ·   Global rank #" + profile.overall());
			statusColor = 0;
			name("Profile " + profile.name());
			List<Named> sorted = sorted(profile);
			TierTagger tagger = Flint.modules().tierTagger;
			for (Named n : sorted) {
				tiers.add(add(new Tier(n, tagger)));
			}
			if (sorted.isEmpty()) {
				status.set(profile.name() + " has no tiers on " + TierLists.list().title());
			}
			invalidate();
		}

		private void clearTiers() {
			for (Tier t : tiers) {
				remove(t);
			}
			tiers.clear();
			name("");
		}

		private int rows() {
			return (tiers.size() + 1) / 2;
		}

		@Override
		protected void layout() {
			sub.set(TierLists.list().title() + "   ·   every gamemode's tier");
			boolean model = found != null;
			pw = Math.min(w - d(32), d(model ? W + MODEL_W + 16 : W));
			float rowsH = Math.max(rows() * d(ROW) - d(6), model ? d(MODEL_H) : 0);
			float results = model || !tiers.isEmpty() ? d(16) + rowsH + d(6) : 0;
			ph = Math.min(h - d(16), d(BASE_H) + results);
			px = x + (w - pw) / 2;
			py = y + (h - ph) / 2;
			float left = px + d(PAD);
			float inner = pw - 2 * d(PAD);
			name.setBounds(left, py + d(150), inner, d(52));
			float top = py + d(256);
			mx = left;
			my = top;
			mw = model ? d(MODEL_W) : 0;
			mh = rowsH;
			float gridLeft = model ? left + mw + d(16) : left;
			float gridW = model ? inner - mw - d(16) : inner;
			float colW = (gridW - d(16)) / 2;
			for (int i = 0; i < tiers.size(); i++) {
				int col = i % 2;
				int row = i / 2;
				tiers.get(i).setBounds(gridLeft + col * (colW + d(16)), top + row * d(ROW), colW, d(ROW) - d(6));
			}
			float bh = r(PageControls.TextButton.H);
			float sw = Math.max(search.prefWidth(), d(150));
			float cw = Math.max(close.prefWidth(), d(130));
			search.setBounds(px + pw - d(PAD) - sw, py + ph - d(PAD) - bh, sw, bh);
			close.setBounds(search.x() - d(12) - cw, search.y(), cw, bh);
		}

		@Override
		protected void paint(Canvas c) {
			search.setEnabled(pending == null && !name.text().trim().isEmpty());
			float rad = MenuStyle.radius();
			MenuStyle.block(c, px, py, pw, ph, rad, 0, 0);
			float left = px + d(PAD);
			float disc = d(44);
			float cy = py + d(PAD) + disc / 2;
			MenuStyle.box(c, left, cy - disc / 2, disc, disc, disc / 2, Palette.withAlpha(MenuStyle.ACCENT, 0.18F));
			Glyph.SEARCH.draw(c, left + disc / 2, cy, d(20), MenuStyle.ACCENT);
			float tx = left + disc + d(16);
			MenuStyle.text(c, title, tx, cy - d(10), MenuStyle.WORDMARK);
			MenuStyle.fitted(c, sub, tx, cy + d(14), MenuStyle.NEUTRAL, px + pw - d(PAD) - tx);
			MenuStyle.text(c, nameCaption, left, py + d(134), MenuStyle.NEUTRAL);
			float sy = py + d(228);
			float room = pw - 2 * d(PAD);
			if (found != null && statusColor == 0) {
				MenuStyle.text(c, regionLabel, left, sy, regionColor);
				float rw = regionLabel.width(c) + d(12);
				MenuStyle.fitted(c, status, left + rw, sy, MenuStyle.TAB_TEXT_SELECTED, room - rw);
			} else {
				MenuStyle.fitted(c, status, left, sy, statusColor == -1 ? MenuStyle.NEUTRAL : statusColor, room);
			}
			Profile shown = found;
			if (shown != null && mw > 0) {
				MenuStyle.box(c, mx, my, mw, mh, MenuStyle.radius() / 2, MenuStyle.CARD);
				paintModel(c, shown, mx, my + d(10), mw, mh - d(20));
			}
		}
	}

	/** The searched player, drawn as the inventory draws you: their skin once it has loaded, the default skin until then. */
	private void paintModel(Canvas c, Profile profile, float bx, float by, float bw, float bh) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.world == null || mc.player == null || Frame.silent()) {
			return;
		}
		UUID id = Faces.uuid(profile.uuid());
		if (id == null) {
			return;
		}
		if (model == null || !id.equals(model.id) || modelWorld != mc.world) {
			model = new SkinModel(mc, new GameProfile(id, profile.name()), id);
			modelWorld = mc.world;
			skinLogged = null;
		}
		Identifier skin = model.getSkinTextureLocation();
		if (!skin.equals(skinLogged)) {
			skinLogged = skin;
			FlintLog.LOGGER.info("Tier Tagger search: " + profile.name() + "'s model drawn with skin " + skin);
		}
		int x = c.px(bx);
		int y = c.px(by);
		int w = c.px(bw);
		int h = c.px(bh);
		if (w < 4 || h < 8) {
			return;
		}
		int size = Math.max(4, Math.min(Math.round(h * 30 / 70.0F), Math.round(w * 30 / 36.0F)));
		Frame frame = c.frame();
		frame.pushGame();
		boolean fog = GL11.glIsEnabled(GL11.GL_FOG);
		try {
			// The menu's transform scales x and y only: scale depth the same, so the model's normals and Minecraft's two GUI
			// lights stay as the inventory has them (unevenly scaled, the lower body turned dark). Normals made unit length
			// too, and no fog (the world's, still set).
			MODELVIEW.clear();
			GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, MODELVIEW);
			float sx = (float) Math.sqrt(MODELVIEW.get(0) * MODELVIEW.get(0) + MODELVIEW.get(1) * MODELVIEW.get(1));
			if (sx > 0.001F && Math.abs(sx - 1) > 0.001F) {
				GL11.glScalef(1, 1, sx);
			}
			GL11.glEnable(GL11.GL_NORMALIZE);
			if (fog) {
				GL11.glDisable(GL11.GL_FOG);
			}
			GlStateManager.enableDepthTest();
			GlStateManager.color4f(1, 1, 1, 1);
			// Centred in the box (1.8 blocks tall at size pixels a block: feet 0.9 size below the middle), turned a little
			// towards the viewer.
			SurvivalInventoryScreen.renderEntity(x + w / 2, y + h / 2 + Math.round(size * 0.9F), size, 26, -8, model);
			GlStateManager.disableDepthTest();
		} finally {
			GL11.glDisable(GL11.GL_NORMALIZE);
			if (fog) {
				GL11.glEnable(GL11.GL_FOG);
			}
			frame.popGame();
		}
	}

	/**
	 * The searched player for the picture: never in the world (far above it, so no nametag), their skin by UUID through Flint's
	 * face lookups (Mojang's profile off the render thread, then Minecraft's skin cache; the default skin until then).
	 */
	private static final class SkinModel extends RemoteClientPlayerEntity {
		final UUID id;

		SkinModel(Minecraft mc, GameProfile profile, UUID id) {
			super(mc.world, profile);
			this.id = id;
			setPositionAndAngles(mc.player.x, mc.player.y + 100000, mc.player.z, 0, 0);
		}

		@Override
		public Identifier getSkinTextureLocation() {
			return Faces.skinOf(id);
		}
	}

	/** One gamemode's tier: its name, and the tier in its colour (with the peak when it was higher). */
	private static final class Tier extends Node {
		private final Label mode;
		private final Label tier;
		private final @Nullable Label peak;
		private final int color;

		Tier(Named n, TierTagger tagger) {
			String label = TierLists.label(n.ranking());
			mode = new Label(Type.ROW_LABEL, title(n.mode()));
			tier = new Label(Type.ROW_LABEL, label);
			color = 0xFF000000 | tagger.tierColor(label);
			if (!n.ranking().retired() && n.ranking().peakTier() != null && n.ranking().peakPos() != null
				&& n.ranking().comparablePeak() < n.ranking().comparableTier()) {
				peak = new Label(Type.ROW_NOTE, "peak " + TierLists.label(n.ranking().peakTier(), n.ranking().peakPos(), false));
			} else {
				peak = null;
			}
			name(title(n.mode()) + ": " + label);
			String date = n.ranking().attained() <= 0 ? "?"
				: DateTimeFormatter.ISO_LOCAL_DATE.withZone(ZoneOffset.UTC).format(Instant.ofEpochSecond(n.ranking().attained()));
			tooltip("Attained: " + date + "   ·   Points: " + TierLists.points(n.ranking()));
		}

		@Override
		protected void paint(Canvas c) {
			MenuStyle.box(c, x, y, w, h, MenuStyle.radius() / 2, MenuStyle.CARD);
			float cy = y + h / 2;
			float pad = d(14);
			float tw = tier.width(c);
			float pkw = peak == null ? 0 : peak.width(c) + d(10);
			MenuStyle.fitted(c, mode, x + pad, cy, MenuStyle.TAB_TEXT_SELECTED, w - 2 * pad - tw - pkw - d(10));
			if (peak != null) {
				MenuStyle.text(c, peak, x + w - pad - tw - pkw, cy, MenuStyle.NEUTRAL);
			}
			MenuStyle.text(c, tier, x + w - pad - tw, cy, color);
		}
	}

	private static List<Named> sorted(Profile profile) {
		List<Named> out = new ArrayList<Named>();
		for (Map.Entry<String, TierLists.Ranking> e : profile.rankings().entrySet()) {
			if (e.getKey() != null && e.getValue() != null) {
				out.add(new Named(e.getKey(), e.getValue()));
			}
		}
		out.sort(Comparator.comparing((Named n) -> n.ranking().retired()).thenComparingInt(n -> n.ranking().tier())
			.thenComparingInt(n -> n.ranking().pos()));
		return out;
	}

	private static String title(String mode) {
		for (TierLists.Mode m : TierLists.modes()) {
			if (m.id().equals(mode)) {
				return m.title();
			}
		}
		int at = PlayerMods.TierTagger.MODE.indexOf(mode);
		if (at >= 0) {
			return PlayerMods.TierTagger.MODE.labels().get(at);
		}
		at = PlayerMods.TierTagger.SUB_MODE.indexOf(mode);
		return at >= 0 ? PlayerMods.TierTagger.SUB_MODE.labels().get(at) : mode;
	}

	/** The name field in the window's look: only what a Minecraft name can hold. */
	private static final class NameField extends TextField {
		private @Nullable FontFace face;

		NameField() {
			super("Username", 16);
			name("Username");
			onChange(text -> {
				String clean = text.replaceAll("[^A-Za-z0-9_]", "");
				if (!clean.equals(text)) {
					setText(clean);
				}
			});
		}

		@Override
		protected void layout() {
			FontFace now = Type.VALUE.face();
			if (now != face) {
				face = now;
				look(new TextField.Look(now, MenuStyle.FIELD, MenuStyle.FIELD_EDGE, MenuStyle.SEARCH_EDGE_HOVER, MenuStyle.SEARCH_FOCUS, r(12), r(18), 0, 0,
					MenuStyle.ROW_TEXT, MenuStyle.LABEL, MenuStyle.LABEL));
			}
			super.layout();
		}
	}
}
