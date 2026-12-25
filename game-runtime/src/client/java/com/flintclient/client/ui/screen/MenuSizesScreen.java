package com.flintclient.client.ui.screen;

import com.flintclient.client.FlintClient;
import com.flintclient.client.compat.ScreenBase;
import com.flintclient.client.compat.TitleScreenBase;
import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.model.GameOptions;
import com.flintclient.client.control.model.IntSetting;
import com.flintclient.client.platform.Frame;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.Icon;
import com.flintclient.client.render.MaskAtlas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.Backdrop;
import com.flintclient.client.ui.FlintFrame;
import com.flintclient.client.ui.FlintTooltip;
import com.flintclient.client.ui.MenuScale;
import com.flintclient.client.ui.Motion;
import com.flintclient.client.ui.screen.MenuGeometry.Part;
import com.flintclient.client.ui.widget.IconButton;
import com.flintclient.client.ui.widget.MenuButton;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/**
 * Utilities › Menu sizes: a size for each part of Flint's main menu, grouped (the centre: logo, main buttons, version line; the
 * top bar: the Flint | Vanilla switch, the account and its items; the cards), 50 % to 200 % in steps of 10, each with its own
 * reset once changed, and three presets for every part at once (Smaller, Default, Larger); drawn with the kit's tokens (1.0.9).
 * The main menu itself is drawn behind the page, laid out again at each change, so each size shows as it is picked;
 * the part a row changes is outlined while that row is under the pointer or focused. The page is a small card in the bottom-left
 * corner, the one corner the menu leaves free. Each change is saved at once (control-center.json's game options); Minecraft's own
 * title screen shows the switch and the cards at the same sizes.
 */
public final class MenuSizesScreen extends ScreenBase {
	private static final int PANEL_W = 224;
	private static final int PAD = 12;
	private static final int HEADER_H = 20;
	private static final int NOTE_H = 8;
	private static final int ROW_H = 18;
	private static final int STEP = 16;
	private static final int VALUE_W = 34;
	private static final int PRESET_H = 20;
	private static final int PRESET_GAP = 4;
	/** A group's caption above its rows. */
	private static final int CAPTION_H = 14;
	/** The card's distance from the window's corner. */
	private static final int MARGIN = 10;
	private static final String[] PART_KEYS = {"logo", "buttons", "version", "rewards", "news", "switch", "topRight", "discord", "showcase"};
	/** The groups, in order: their caption's key and parts. */
	private static final String[] GROUP_KEYS = {"centre", "topBar"};
	private static final Part[][] GROUPS = {
		{Part.LOGO, Part.BUTTONS, Part.VERSION},
		{Part.SWITCH, Part.TOP_RIGHT},
		// No cards on the title screen (1.0.9, owner 12-20), so no sizes for them.
	};
	/** The presets' sizes in percent (Default is each part's own default). */
	private static final int SMALLER = 80;
	private static final int LARGER = 120;

	private final Screen parent;
	/** The main menu drawn behind the page (the one Utilities was opened from), or null: then the page's own backdrop. */
	private final @Nullable TitleScreenBase menu;
	private final TextLine heading;
	private final TextLine note;
	private final List<Row> rows = new ArrayList<>();
	private final List<TextLine> captions = new ArrayList<>();
	private final List<Integer> captionY = new ArrayList<>();
	private MenuButton presetDefault;
	private int panelX;
	private int panelY;
	private int panelH;
	/** The outline round the part being sized: which part, and how far it is shown (eased). */
	private @Nullable Part outlined;
	private float outline;

	/** One part's row: its name, its size, and Smaller and Larger. */
	private static final class Row {
		final Part part;
		final IntSetting setting;
		final Component name;
		final TextLine label;
		final TextLine value = new TextLine(com.flintclient.client.ui.kit.ds.DsType.STRONG, "");
		IconButton reset;
		IconButton smaller;
		IconButton larger;
		int y;

		Row(Part part) {
			this.part = part;
			this.setting = GameOptions.MENU_SIZES.get(part.ordinal());
			this.name = Component.translatable("flintclient.menuSizes.part." + PART_KEYS[part.ordinal()]);
			this.label = new TextLine(com.flintclient.client.ui.kit.ds.DsType.LABEL, name.getString());
		}
	}

	public MenuSizesScreen(Screen parent, @Nullable TitleScreenBase menu) {
		super(Component.translatable("flintclient.menuSizes.title"));
		this.parent = parent;
		this.menu = menu;
		this.heading = new TextLine(com.flintclient.client.ui.kit.ds.DsType.TITLE, getTitle().getString());
		this.note = new TextLine(com.flintclient.client.ui.kit.ds.DsType.CAPTION, Component.translatable(menu != null ? "flintclient.menuSizes.note" : "flintclient.menuSizes.noteAlone").getString());
	}

	@Override
	protected void init() {
		// Laid out in menu units, as the menu behind it (see MenuScale).
		MenuScale.adopt(this);
		if (menu != null) {
			// The window may have changed since the menu was last laid out.
			relayMenu();
		}
		rows.clear();
		captions.clear();
		captionY.clear();
		int parts = 0;
		for (Part[] group : GROUPS) {
			parts += group.length;
		}
		panelH = 2 * PAD + HEADER_H + 4 + NOTE_H + 8 + PRESET_H + 6 + GROUPS.length * CAPTION_H + parts * ROW_H;
		int panelW = Math.min(PANEL_W, width - 2 * MARGIN);
		if (menu != null) {
			// Bottom-left: clear of the logo and the buttons in the middle, the switch above and the cards at the right.
			panelX = Math.min(MARGIN, Math.max(0, width - panelW));
			panelY = Math.max(4, height - MARGIN - panelH);
		} else {
			panelX = (width - panelW) / 2;
			panelY = Math.max(4, (height - panelH) / 2);
		}
		int left = panelX + PAD;
		int right = panelX + panelW - PAD;

		IconButton back = addRenderableWidget(new IconButton(CommonComponents.GUI_BACK, Icon.CHEVRON_LEFT, this::onClose));
		back.tooltip(CommonComponents.GUI_BACK);
		back.setRectangle(HEADER_H, HEADER_H, left, panelY + PAD);

		// The presets: every part at once. Words only (lead 12-20): with the kit's type ramp an icon beside them cut them to "Smal…".
		int y = panelY + PAD + HEADER_H + 4 + NOTE_H + 8;
		int presetW = (right - left - 2 * PRESET_GAP) / 3;
		MenuButton smaller = addRenderableWidget(new MenuButton(Component.translatable("flintclient.menuSizes.preset.smaller"),
			(com.flintclient.client.ui.kit.ds.DsIcon) null, MenuButton.Style.NEUTRAL, () -> setAll(SMALLER)));
		presetDefault = addRenderableWidget(new MenuButton(Component.translatable("flintclient.menuSizes.preset.default"),
			(com.flintclient.client.ui.kit.ds.DsIcon) null, MenuButton.Style.NEUTRAL, this::resetAll));
		MenuButton larger = addRenderableWidget(new MenuButton(Component.translatable("flintclient.menuSizes.preset.larger"),
			(com.flintclient.client.ui.kit.ds.DsIcon) null, MenuButton.Style.NEUTRAL, () -> setAll(LARGER)));
		smaller.setRectangle(presetW, PRESET_H, left, y);
		presetDefault.setRectangle(presetW, PRESET_H, left + presetW + PRESET_GAP, y);
		larger.setRectangle(right - left - 2 * (presetW + PRESET_GAP), PRESET_H, left + 2 * (presetW + PRESET_GAP), y);
		y += PRESET_H + 6;

		IconButton first = null;
		for (int g = 0; g < GROUPS.length; g++) {
			captions.add(new TextLine(com.flintclient.client.ui.kit.ds.DsType.CAPTION,
				Component.translatable("flintclient.menuSizes.group." + GROUP_KEYS[g]).getString()));
			captionY.add(y + CAPTION_H / 2);
			y += CAPTION_H;
			for (Part part : GROUPS[g]) {
				Row row = new Row(part);
				row.y = y;
				row.smaller = addRenderableWidget(new IconButton(Component.translatable("flintclient.menuSizes.smaller", row.name), Icon.MINUS,
					() -> step(row, -1)));
				row.larger = addRenderableWidget(new IconButton(Component.translatable("flintclient.menuSizes.larger", row.name), Icon.PLUS,
					() -> step(row, 1)));
				row.reset = addRenderableWidget(new IconButton(Component.translatable("flintclient.menuSizes.resetOne", row.name), Icon.RESET,
					() -> set(List.of(row), -1)));
				row.reset.tooltip(Component.translatable("flintclient.menuSizes.resetOne", row.name));
				int buttonY = y + (ROW_H - STEP) / 2;
				row.larger.setRectangle(STEP, STEP, right - STEP, buttonY);
				row.smaller.setRectangle(STEP, STEP, right - STEP - VALUE_W - STEP, buttonY);
				row.reset.setRectangle(STEP, STEP, right - STEP - VALUE_W - STEP - 4 - STEP, buttonY);
				rows.add(row);
				if (first == null) {
					first = row.larger;
				}
				y += ROW_H;
			}
		}
		refresh();
		setInitialFocus(first);
	}

	/** The size {@code row} shows now, in percent. */
	private static int size(Row row) {
		try {
			return ControlState.settings().gameInt(row.setting);
		} catch (RuntimeException | LinkageError e) {
			return row.setting.defaultValue();
		}
	}

	/** One step smaller ({@code -1}) or larger ({@code 1}): saved, and the menu behind laid out for it. */
	private void step(Row row, int direction) {
		IntSetting setting = row.setting;
		int next = Math.clamp(size(row) + direction * setting.step(), setting.min(), setting.max());
		set(List.of(row), next);
	}

	private void resetAll() {
		set(rows, -1);
	}

	/** A preset: every part at {@code percent}, within each part's own range. */
	private void setAll(int percent) {
		boolean any = false;
		try {
			for (Row row : rows) {
				IntSetting setting = row.setting;
				any |= ControlState.settings().setGame(setting, Math.clamp(percent, setting.min(), setting.max()));
			}
			if (any) {
				ControlState.saveAll();
			}
		} catch (RuntimeException | LinkageError e) {
			FlintClient.LOGGER.warn("Flint: couldn't save the menu sizes", e);
		}
		if (any) {
			com.flintclient.client.ui.kit.ds.DsSound.confirm();
			relayMenu();
			refresh();
		}
	}

	/** Sets each of {@code changed} to {@code value} (-1: its default), saves, and lays the menu out again. */
	private void set(List<Row> changed, int value) {
		boolean any = false;
		try {
			for (Row row : changed) {
				any |= ControlState.settings().setGame(row.setting, value < 0 ? row.setting.defaultValue() : value);
			}
			if (any) {
				ControlState.saveAll();
			}
		} catch (RuntimeException | LinkageError e) {
			FlintClient.LOGGER.warn("Flint: couldn't save the menu sizes", e);
		}
		if (any) {
			relayMenu();
			refresh();
		}
	}

	/** The menu behind (the 1.0.9 menu, or the Old UI's 1.0.8 menu FlintTitleScreenOld) laid out for new sizes. */
	private static void sizesChangedOn(TitleScreenBase menu) {
		if (menu instanceof FlintTitleScreen flint) {
			flint.sizesChanged();
		} else if (menu instanceof FlintTitleScreenOld old) {
			old.sizesChanged();
		}
	}

	/** Where {@code part} sits on the menu behind, in either look (the Old UI's parts have the same names). */
	private static MenuGeometry.@Nullable Box boundsOn(TitleScreenBase menu, Part part) {
		if (menu instanceof FlintTitleScreen flint) {
			return flint.partBounds(part);
		}
		if (menu instanceof FlintTitleScreenOld old) {
			MenuGeometryOld.Box b = old.partBounds(MenuGeometryOld.Part.valueOf(part.name()));
			return b == null ? null : new MenuGeometry.Box(b.x(), b.y(), b.w(), b.h(), b.scale(), b.shown());
		}
		return null;
	}

	/** The menu behind, laid out again for the sizes (and the window) as they are now. */
	private void relayMenu() {
		if (menu == null) {
			return;
		}
		try {
			sizesChangedOn(menu);
		} catch (RuntimeException | LinkageError e) {
			FlintClient.LOGGER.warn("Flint: couldn't lay the main menu out for its new sizes", e);
		}
	}

	/** Each row's size, Smaller and Larger available only short of the ends, Reset all only with a size changed. */
	private void refresh() {
		boolean changed = false;
		for (Row row : rows) {
			int now = size(row);
			row.value.set(row.setting.format(now));
			row.smaller.active = now > row.setting.min();
			row.larger.active = now < row.setting.max();
			boolean own = now != row.setting.defaultValue();
			// A row's reset shows only once its size is changed.
			com.flintclient.client.ui.widget.WidgetVisibility.set(row.reset, own);
			row.reset.active = own;
			changed |= own;
		}
		presetDefault.active = changed;
	}

	/** The row under the pointer, else (from the keyboard) the one whose buttons have the focus, or null. */
	private @Nullable Row litRow(int mouseX, int mouseY) {
		int panelW = Math.min(PANEL_W, width - 2 * MARGIN);
		for (Row row : rows) {
			if (mouseX >= panelX && mouseX < panelX + panelW && mouseY >= row.y && mouseY < row.y + ROW_H) {
				return row;
			}
		}
		if (!minecraft.getLastInputType().isKeyboard()) {
			return null;
		}
		for (Row row : rows) {
			if (row.smaller.isFocused() || row.larger.isFocused() || row.reset.isFocused()) {
				return row;
			}
		}
		return null;
	}

	@Override
	public void onClose() {
		minecraft.gui.setScreen(parent);
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		if (menu != null) {
			// The main menu as it is now, without the pointer: what each size looks like.
			menu.extractBackground(graphics, -1, -1, partialTick);
			menu.extractRenderState(graphics, -1, -1, partialTick);
			FlintFrame.begin(graphics);
			return;
		}
		FlintFrame.begin(graphics);
		Canvas c = Canvas.beginAtGuiScale(Frame.of(graphics), MenuScale.pixels());
		try {
			Backdrop.paint(c, width, height, Backdrop.PAGE);
		} finally {
			c.end();
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int guiMouseX, int guiMouseY, float partialTick) {
		// Laid out for another scale than now (a resize reported in two steps): laid out again before it draws.
		if (MenuScale.stale(this)) {
			rebuildWidgets();
		}
		int mouseX = (int) MenuScale.toMenu(guiMouseX);
		int mouseY = (int) MenuScale.toMenu(guiMouseY);
		// Over the menu behind: the card and its text come above the menu's own text.
		graphics.nextStratum();
		Canvas c = Canvas.beginAtGuiScale(Frame.of(graphics), MenuScale.pixels());
		try {
			Row lit = litRow(mouseX, mouseY);
			paintOutline(c, lit == null ? null : lit.part);
			paintPanel(c, lit);
			super.extractRenderState(graphics, mouseX, mouseY, partialTick);
			FlintTooltip.draw(graphics, width, height);
		} finally {
			c.end();
		}
		MaskAtlas.get().endFrame();
	}

	/** An ember outline round the part the lit row sizes, on the menu behind; it fades in and out, following the part. */
	private void paintOutline(Canvas c, @Nullable Part part) {
		if (menu == null) {
			return;
		}
		if (part != null) {
			outlined = part;
		}
		outline = Motion.toward(outline, part != null ? 1.0F : 0.0F, 140.0F);
		if (outline <= 0.0F || outlined == null) {
			return;
		}
		MenuGeometry.Box box = boundsOn(menu, outlined);
		if (box == null) {
			return;
		}
		float t = Motion.smooth(outline);
		int pad = c.px(2.5F);
		// The menu is laid out in its own units (MenuLayout.pixels): its boxes in screen pixels.
		// The Old UI menu is laid out at 1.0.8's scale (MenuScaleOld).
		float k = menu instanceof FlintTitleScreenOld ? com.flintclient.client.ui.MenuScaleOld.pixels() : MenuLayout.pixels();
		int x = Math.round(box.x() * k) - pad;
		int y = Math.round(box.y() * k) - pad;
		int w = Math.round(box.w() * k) + 2 * pad;
		int h = Math.round(box.h() * k) + 2 * pad;
		int line = Math.max(1, Math.round(c.scale() / 3.0F));
		c.ring(x, y, w, h, c.px(3.5F), line, com.flintclient.client.ui.kit.ds.DsTheme.alpha(com.flintclient.client.ui.kit.ds.DsTheme.focusRing(), t));
	}

	private void paintPanel(Canvas c, @Nullable Row lit) {
		int panelW = Math.min(PANEL_W, width - 2 * MARGIN);
		// The kit's popover card: SURFACE_1, a strong edge, a soft shadow.
		com.flintclient.client.ui.kit.ds.DsPaint.elevation(c, panelX, panelY, panelW, panelH, com.flintclient.client.ui.kit.ds.Ds.rPanel(), 3);
		com.flintclient.client.ui.kit.ds.DsPaint.surface(c, panelX, panelY, panelW, panelH, com.flintclient.client.ui.kit.ds.Ds.rPanel(),
			com.flintclient.client.ui.kit.ds.DsTheme.SURFACE_1, com.flintclient.client.ui.kit.ds.DsTheme.LINE_STRONG);
		int left = panelX + PAD;
		int inner = panelW - 2 * PAD;
		com.flintclient.client.ui.kit.ds.DsPaint.text(c, heading, left + HEADER_H + 8, panelY + PAD + HEADER_H / 2.0F, inner - HEADER_H - 8,
			com.flintclient.client.ui.kit.ds.DsTheme.TEXT);
		int noteY = panelY + PAD + HEADER_H + 4;
		com.flintclient.client.ui.kit.ds.DsPaint.text(c, note, left, noteY + NOTE_H / 2.0F, inner, com.flintclient.client.ui.kit.ds.DsTheme.TEXT_3);
		for (int g = 0; g < captions.size(); g++) {
			com.flintclient.client.ui.kit.ds.DsPaint.text(c, captions.get(g), left, captionY.get(g), inner, com.flintclient.client.ui.kit.ds.DsTheme.TEXT_3);
		}
		for (Row row : rows) {
			boolean on = row == lit;
			float middle = row.y + ROW_H / 2.0F;
			if (on) {
				com.flintclient.client.ui.kit.ds.DsPaint.surface(c, left - 4, row.y, inner + 8, ROW_H, com.flintclient.client.ui.kit.ds.Ds.rControl(),
					com.flintclient.client.ui.kit.ds.DsTheme.HOVER, 0);
			}
			float labelRoom = row.reset.getX() - 4 - left;
			com.flintclient.client.ui.kit.ds.DsPaint.text(c, row.label, left, middle, labelRoom,
				on ? com.flintclient.client.ui.kit.ds.DsTheme.TEXT : com.flintclient.client.ui.kit.ds.DsTheme.TEXT_2);
			float valueCenter = row.smaller.getX() + STEP + VALUE_W / 2.0F;
			com.flintclient.client.ui.kit.ds.DsPaint.textCentered(c, row.value, valueCenter, middle, VALUE_W,
				size(row) == row.setting.defaultValue() ? com.flintclient.client.ui.kit.ds.DsTheme.TEXT_2 : com.flintclient.client.ui.kit.ds.DsTheme.ACCENT_TEXT);
		}
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		return super.mouseClicked(MenuScale.toMenu(event), doubleClick);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		return super.mouseReleased(MenuScale.toMenu(event));
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		return super.mouseDragged(MenuScale.toMenu(event), MenuScale.toMenu(dx), MenuScale.toMenu(dy));
	}

	/** The wheel over a row steps its size, as Smaller and Larger do. */
	@Override
	public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
		double mx = MenuScale.toMenu(x);
		double my = MenuScale.toMenu(y);
		int panelW = Math.min(PANEL_W, width - 2 * MARGIN);
		if (scrollY != 0 && mx >= panelX && mx < panelX + panelW) {
			for (Row row : rows) {
				if (my >= row.y && my < row.y + ROW_H) {
					step(row, scrollY > 0 ? 1 : -1);
					return true;
				}
			}
		}
		return super.mouseScrolled(mx, my, scrollX, scrollY);
	}

	@Override
	public void mouseMoved(double x, double y) {
		super.mouseMoved(MenuScale.toMenu(x), MenuScale.toMenu(y));
	}
}
