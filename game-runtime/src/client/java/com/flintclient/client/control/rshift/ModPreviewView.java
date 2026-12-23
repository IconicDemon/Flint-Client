package com.flintclient.client.control.rshift;

import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.hud.Anchor;
import com.flintclient.client.control.hud.HudPlacement;
import com.flintclient.client.control.hud.ScaleSteps;
import com.flintclient.client.control.hud.render.HudRenderer;
import com.flintclient.client.control.model.ModuleDescriptor;
import com.flintclient.client.control.model.ModuleState;
import com.flintclient.client.platform.Frame;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.KitScreen;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsDropdown;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsReset;
import com.flintclient.client.ui.kit.ds.DsSlider;
import com.flintclient.client.ui.kit.ds.DsTextField;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import java.util.Locale;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

/**
 * A HUD mod's big live preview on its page (the right column): the module drawn exactly as the HUD draws it (the same view,
 * settings and look, {@link HudRenderer#drawSample}) over a Minecraft day, as large as the column allows in whole multiples of
 * the game's GUI scale (so its pixel font stays crisp), redrawn every frame so a change shows at once; "Edit in HUD editor"
 * beside it. Under it, {@link Position}: the module's place and size in the layout (anchor, X and Y, scale), read from and
 * written to the module's layout entry, as the HUD editor moves it. Platform-free; allocation-free while drawn.
 */
final class ModPreviewView extends Node {
	/** The module shown: a single card's, or on a group card the member whose section is in view. */
	private final Supplier<ModuleDescriptor> module;
	private final TextLine title = DsType.line(DsType.TITLE, "Preview");
	private final TextLine size = DsType.line(DsType.BODY, "");
	private final TextLine none = DsType.line(DsType.BODY, "Shows in game once it has something to show");
	/** Armor's sample (it draws itself in game only): a diamond set and a sword at 70% durability. */
	private static final String[] ARMOR_ITEMS = {"minecraft:diamond_helmet", "minecraft:diamond_chestplate", "minecraft:diamond_leggings",
		"minecraft:diamond_boots", "minecraft:diamond_sword"};
	private static final int[] ARMOR_MAX = {363, 528, 495, 429, 1561};
	private static final float[] ARMOR_LEFT = {1, 1, 1, 1, 0.7F};
	private final TextLine[] armorText = new TextLine[ARMOR_ITEMS.length];
	/** The sample's slots in strip order (indexes into ARMOR_ITEMS), as the settings show them. */
	private final int[] order = new int[ARMOR_ITEMS.length];
	private int armorMode = -1;
	private final DsButton edit;
	private final PreviewBackdrop.Stage scene = new PreviewBackdrop.Stage("modpage_preview_scene");
	private int shownUnit = -1;

	ModPreviewView(Supplier<ModuleDescriptor> module, Runnable openHudEditor) {
		this.module = module;
		edit = add(new DsButton("Edit in HUD editor", DsButton.Kind.SECONDARY, openHudEditor).size(DsButton.Size.SM));
		name("Preview");
		for (int i = 0; i < armorText.length; i++) {
			armorText[i] = DsType.line(DsType.CAPTION, "");
		}
	}

	private float stageHeight(float width) {
		return Math.max(72, Math.min(160, (width - 2 * Ds.S16) * 0.5F));
	}

	@Override
	public float prefHeight(float width) {
		return Ds.S16 + Ds.H_SM + Ds.S12 + stageHeight(width) + Ds.S16;
	}

	@Override
	protected void layout() {
		float bw = edit.prefWidth();
		edit.setBounds(x + w - Ds.S16 - bw, y + Ds.S16, bw, Ds.H_SM);
	}

	@Override
	protected void paint(Canvas c) {
		DsPaint.elevation(c, x, y, w, h, Ds.rCard(), 1);
		DsPaint.surface(c, x, y, w, h, Ds.rCard(), DsTheme.SURFACE_1, DsTheme.LINE);
		float headY = y + Ds.S16 + Ds.H_SM / 2;
		DsPaint.text(c, title, x + Ds.S16, headY, w, DsTheme.TEXT);
		float stageTop = y + Ds.S16 + Ds.H_SM + Ds.S12;
		int x0 = c.px(x + Ds.S16);
		int y0 = c.px(stageTop);
		int pw = c.px(x + w - Ds.S16) - x0;
		int ph = c.px(stageTop + stageHeight(w)) - y0;
		if (pw <= 8 || ph <= 8) {
			return;
		}
		int gs = Math.max(1, Frame.windowGuiScale());
		int unit;
		c.pushClip(x0, y0, x0 + pw, y0 + ph);
		try {
			// A real Minecraft day behind the module (made again only when the box's size changes, not per frame).
			scene.draw(c, x0, y0, pw, ph);
			// As big as fits, up to four times its size in game, in whole pixels per GUI unit.
			unit = HudRenderer.drawSample(c, ControlState.layout(), module.get().id(), x0, y0, pw, ph, gs * 4);
			if (unit <= 0 && com.flintclient.client.control.model.ModuleId.ARMOR.equals(module.get().id()) && armorSample(c, x0, y0, pw, ph, gs)) {
				unit = gs;
			}
		} finally {
			c.popClip();
		}
		int radius = c.px(Ds.rControl());
		c.roundCorners(x0, y0, pw, ph, radius, DsTheme.SURFACE_1);
		c.ring(x0, y0, pw, ph, radius, Math.max(1, c.px(0.5F)), DsTheme.LINE);
		if (unit != shownUnit) {
			shownUnit = unit;
			// What the number is: the preview's size against the real HUD (P2-5: a bare "100%" read as nothing).
			size.set(unit <= 0 ? "" : "Shown at " + Math.round(unit * 100F / gs) + "%");
		}
		if (unit <= 0) {
			// On a quiet pill, so it reads over the sky and the grass alike.
			float cy = stageTop + stageHeight(w) / 2;
			float noneW = Math.min(DsPaint.width(c, none), w - 2 * Ds.S32);
			float pw2 = noneW + 2 * Ds.S16;
			DsPaint.surface(c, x + (w - pw2) / 2, cy - Ds.H_SM / 2, pw2, Ds.H_SM, Ds.rControl(), DsTheme.SURFACE_2, DsTheme.LINE);
			DsPaint.textCentered(c, none, x + w / 2, cy, w - 2 * Ds.S32, DsTheme.TEXT_2);
		} else {
			float right = edit.x() - Ds.S12;
			float left = x + Ds.S16 + DsPaint.width(c, title) + Ds.S8;
			DsPaint.textRight(c, size, right, headY, Math.max(0, right - left), DsTheme.TEXT_3);
		}
	}

	/**
	 * Armor's sample: a diamond helmet, chestplate, leggings and boots and a diamond sword at 70%, side by side as the strip
	 * shows them, with the durability as the module's Durability display says (each item's bar, the number left, or the
	 * percentage). Items are drawn at whole multiples of 16 px so they stay crisp. False while the game can't draw items yet.
	 */
	private boolean armorSample(Canvas c, int x0, int y0, int pw, int ph, int gs) {
		Object[] stacks = new Object[ARMOR_ITEMS.length];
		for (int i = 0; i < stacks.length; i++) {
			stacks[i] = com.flintclient.client.platform.Ids.stack(ARMOR_ITEMS[i]);
			if (stacks[i] == null) {
				return false;
			}
		}
		ModuleState state = ControlState.layout().module(com.flintclient.client.control.model.ModuleId.ARMOR);
		int mode = state == null ? 0 : state.option(com.flintclient.client.control.model.ModuleSettings.Armor.DURABILITY);
		if (mode != armorMode) {
			armorMode = mode;
			for (int i = 0; i < armorText.length; i++) {
				int left = Math.round(ARMOR_MAX[i] * ARMOR_LEFT[i]);
				armorText[i].set(mode == 1 ? String.valueOf(left) : mode == 2 ? Math.round(ARMOR_LEFT[i] * 100) + "%" : "");
			}
		}
		boolean text = mode == 1 || mode == 2;
		// The slots as the strip shows them with the current settings: the sword only with Sword on; Show boots first turns the
		// armor round and puts the items before it.
		boolean sword = state == null || state.bool(com.flintclient.client.control.model.ModuleSettings.Armor.SWORD);
		boolean reversed = state != null && state.bool(com.flintclient.client.control.model.ModuleSettings.Armor.REVERSED);
		int n = sword ? stacks.length : stacks.length - 1;
		for (int j = 0; j < n; j++) {
			int armor = reversed ? 3 - (sword ? j - 1 : j) : j;
			order[j] = sword && (reversed ? j == 0 : j == 4) ? 4 : armor;
		}
		// The largest whole size that fits: five slots with a gap, and the text under them.
		int k = Math.max(1, gs * 3);
		for (; k > 1; k--) {
			int slot = 16 * k;
			int gap = 4 * k;
			int textH = text ? Math.round(c.px(DsType.lineHeight(DsType.CAPTION))) + 2 * k : 0;
			if (n * slot + (n - 1) * gap <= pw - 16 * gs && slot + textH <= ph - 8 * gs) {
				break;
			}
		}
		int slot = 16 * k;
		int gap = 4 * k;
		int textH = text ? Math.round(c.px(DsType.lineHeight(DsType.CAPTION))) + 2 * k : 0;
		int total = n * slot + (n - 1) * gap;
		int sx = x0 + (pw - total) / 2;
		int sy = y0 + (ph - slot - textH) / 2;
		for (int s = 0; s < n; s++) {
			int i = order[s];
			int ix = sx + s * (slot + gap);
			com.flintclient.client.platform.ItemPainter.item(c.frame(), stacks[i], ix, sy, slot, null, false);
			if (mode == 0) {
				// Minecraft's durability bar: 13 by 2 pixels near the item's foot, green to red as it wears.
				int bx = ix + 2 * k;
				int by = sy + 13 * k;
				c.fill(bx, by, bx + 13 * k, by + 2 * k, 0xFF000000);
				int fill = Math.round(13 * ARMOR_LEFT[i]);
				c.fill(bx, by, bx + fill * k, by + k, durabilityColor(ARMOR_LEFT[i]));
			} else {
				float cx = (ix + slot / 2F) / c.scale();
				float cy = (sy + slot + k) / c.scale() + DsType.lineHeight(DsType.CAPTION) / 2;
				DsPaint.textCentered(c, armorText[i], cx, cy, (slot + gap) / c.scale(), durabilityColor(ARMOR_LEFT[i]));
			}
		}
		return true;
	}

	/** Minecraft's durability colour: green when new, through yellow, to red as it wears ({@code left} 1 to 0). */
	private static int durabilityColor(float left) {
		// Hue from 0 (red) to 120 degrees (green) at full saturation and brightness.
		float t = Math.max(0, Math.min(1, left));
		float r = t <= 0.5F ? 1 : 2 - 2 * t;
		float g = t >= 0.5F ? 1 : 2 * t;
		return 0xFF000000 | Math.round(r * 255) << 16 | Math.round(g * 255) << 8;
	}

	// ---------- position and size ----------

	/**
	 * The module's place and size in the layout, as a card: Anchor (which corner or edge it keeps to), X and Y (from there, in GUI
	 * pixels) and Scale; the reset arrow puts the module back where it starts. Each control reads the layout every frame (the HUD
	 * editor or another profile moves it) and writes it at once. A new anchor keeps the module where it is on screen.
	 */
	static final class Position extends Node {
		private static final Anchor[] ANCHORS = Anchor.values();
		private static final String[] LABELS = {"Top left", "Top", "Top right", "Left", "Center", "Right", "Bottom left", "Bottom", "Bottom right"};
		private final Supplier<ModuleDescriptor> module;
		private @Nullable ModuleDescriptor shownModule;
		private final TextLine title = DsType.line(DsType.TITLE, "Position and size");
		private final TextLine summary = DsType.line(DsType.BODY, "");
		private final TextLine anchorLabel = DsType.line(DsType.LABEL, "Anchor");
		private final TextLine positionLabel = DsType.line(DsType.LABEL, "Position");
		private final TextLine scaleLabel = DsType.line(DsType.LABEL, "Scale");
		private final TextLine xLabel = DsType.line(DsType.BODY, "X");
		private final TextLine yLabel = DsType.line(DsType.BODY, "Y");
		private final DsDropdown anchor;
		private final DsTextField xField = new DsTextField("0", 7);
		private final DsTextField yField = new DsTextField("0", 7);
		private final DsSlider scale;
		private final DsReset reset;
		private final float[] rect = new float[4];
		private @Nullable HudPlacement shown;

		Position(Supplier<ModuleDescriptor> module) {
			this.module = module;
			HudPlacement now = state().placement();
			anchor = add(new DsDropdown(LABELS, now.anchor().ordinal(), this::anchor));
			add(xField);
			add(yField);
			xField.onChange(text -> offset(text, true));
			yField.onChange(text -> offset(text, false));
			xField.name("X position");
			yField.name("Y position");
			scale = add(new DsSlider(Math.round(ScaleSteps.step(0) * 100), Math.round(ScaleSteps.step(ScaleSteps.count() - 1) * 100), 5,
				Math.round(now.scale() * 100), v -> write(state().placement().withScale(ScaleSteps.snap(v / 100F))), null).unit("%"));
			scale.name("Scale");
			scale.valueWidth(32);
			reset = add(new DsReset(() -> state().placement().equals(module.get().defaultPlacement()), () -> {
				if (state().resetPlacement()) {
					ControlState.settings().recordChange(module.get().id());
				}
			}));
			name("Position and size");
		}

		private ModuleState state() {
			return ControlState.layout().module(module.get());
		}

		private void write(HudPlacement next) {
			if (state().setPlacement(next)) {
				ControlState.settings().recordChange(module.get().id());
			}
		}

		/** A new anchor; the module stays where it is on screen when the HUD drew it a moment ago, else it starts at the anchor. */
		private void anchor(int index) {
			HudPlacement now = state().placement();
			Anchor to = ANCHORS[Math.max(0, Math.min(ANCHORS.length - 1, index))];
			if (to == now.anchor()) {
				return;
			}
			int gs = Math.max(1, Frame.windowGuiScale());
			float sw = Frame.drawWidth() / (float) gs;
			float sh = Frame.drawHeight() / (float) gs;
			// The HUD isn't drawn under the menu: where the module is measured as the HUD would place it.
			boolean placed = HudRenderer.lastRect(module.get().id(), rect) || HudRenderer.placedRect(com.flintclient.client.render.Canvas.measuring(gs),
				com.flintclient.client.control.model.ModuleRegistry.indexOf(module.get().id()), sw, sh, rect);
			if (placed && sw > 0 && sh > 0) {
				write(HudPlacement.at(to, rect[0], rect[1], sw, sh, rect[2], rect[3], now.scale()));
			} else {
				write(new HudPlacement(to, 4, 4, now.scale()));
			}
		}

		private void offset(String text, boolean isX) {
			Double typed = MenuMath.parseNumber(text.trim());
			if (typed == null) {
				return;
			}
			HudPlacement now = state().placement();
			float v = (float) (double) typed;
			write(isX ? now.withOffset(v, now.y()) : now.withOffset(now.x(), v));
		}

		private static String number(float v) {
			return Math.abs(v - Math.round(v)) < 0.05F ? Integer.toString(Math.round(v)) : String.format(Locale.ROOT, "%.1f", v);
		}

		private float rowTop(int i) {
			return y + Ds.S16 + Ds.H_SM + Ds.S12 + i * (Ds.H_SM + Ds.S16);
		}

		@Override
		public float prefHeight(float width) {
			return rowTop(3) - y + Ds.S4;
		}

		@Override
		protected void layout() {
			float right = x + w - Ds.S16;
			reset.setBounds(right - Ds.H_SM, y + Ds.S16, Ds.H_SM, Ds.H_SM);
			float aw = anchor.prefWidth();
			anchor.setBounds(right - aw, rowTop(0), aw, Ds.H_SM);
			float fw = 36;
			yField.setBounds(right - fw, rowTop(1), fw, Ds.H_SM);
			xField.setBounds(right - fw - Ds.S24 - fw, rowTop(1), fw, Ds.H_SM);
			float sw = Math.min(DsSlider.WIDTH, w - 2 * Ds.S16 - 64);
			scale.setBounds(right - sw, rowTop(2), sw, Ds.H_SM);
		}

		@Override
		protected void paint(Canvas c) {
			ModuleDescriptor m = module.get();
			if (m != shownModule) {
				// Another member of a group card came into view: its own place.
				shownModule = m;
				shown = null;
			}
			HudPlacement now = state().placement();
			if (!now.equals(shown)) {
				shown = now;
				summary.set(LABELS[now.anchor().ordinal()] + " · " + number(now.x()) + ", " + number(now.y()));
				if (anchor.selected() != now.anchor().ordinal()) {
					anchor.setSelected(now.anchor().ordinal());
				}
				KitScreen s = screen();
				if (s == null || s.focused() != xField) {
					xField.setText(number(now.x()));
				}
				if (s == null || s.focused() != yField) {
					yField.setText(number(now.y()));
				}
			}
			KitScreen s = screen();
			if (s == null || s.captured() != scale) {
				float pct = Math.round(now.scale() * 100);
				if (scale.value() != pct) {
					scale.setValue(pct);
				}
			}
			DsPaint.elevation(c, x, y, w, h, Ds.rCard(), 1);
			DsPaint.surface(c, x, y, w, h, Ds.rCard(), DsTheme.SURFACE_1, DsTheme.LINE);
			float headY = y + Ds.S16 + Ds.H_SM / 2;
			DsPaint.text(c, title, x + Ds.S16, headY, w / 2, DsTheme.TEXT);
			float lx = x + Ds.S16;
			DsPaint.text(c, anchorLabel, lx, rowTop(0) + Ds.H_SM / 2, anchor.x() - lx - Ds.S8, DsTheme.TEXT);
			DsPaint.text(c, positionLabel, lx, rowTop(1) + Ds.H_SM / 2, xField.x() - lx - Ds.S24, DsTheme.TEXT);
			DsPaint.textRight(c, xLabel, xField.x() - Ds.S8, rowTop(1) + Ds.H_SM / 2, Ds.S16, DsTheme.TEXT_3);
			DsPaint.textRight(c, yLabel, yField.x() - Ds.S8, rowTop(1) + Ds.H_SM / 2, Ds.S16, DsTheme.TEXT_3);
			DsPaint.text(c, scaleLabel, lx, rowTop(2) + Ds.H_SM / 2, scale.x() - lx - Ds.S8, DsTheme.TEXT);
			for (int i = 0; i < 2; i++) {
				DsPaint.divider(c, x + Ds.S16, rowTop(i) + Ds.H_SM + Ds.S8 - 0.5F, w - 2 * Ds.S16, DsTheme.LINE);
			}
		}
	}
}
