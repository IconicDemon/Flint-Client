package com.flintclient.client.ui.screen;

import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.model.GameOptions;
import com.flintclient.client.platform.Frame;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.screen.MenuGeometry.Box;
import com.flintclient.client.ui.screen.MenuGeometry.Part;
import com.flintclient.client.ui.widget.AccountPill;
import com.flintclient.client.ui.widget.FlintButton;
import com.flintclient.client.ui.widget.MenuButton;
import com.flintclient.client.ui.widget.MenuToggle;
import com.flintclient.client.ui.widget.ServerSlot;
import com.flintclient.client.ui.widget.TopBarItem;
import com.flintclient.client.ui.widget.WidgetVisibility;
import java.util.ArrayList;
import java.util.List;
import java.util.function.ToIntFunction;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import org.jspecify.annotations.Nullable;

/**
 * Places Flint's title screen's parts for any window, in the title's menu units ({@link #pixels}: the window's height over 540,
 * in half pixels; {@link MenuGeometry} does the arithmetic and the re-flow), whole units, so every visible edge lands on a pixel
 * and hit areas match what's drawn.
 *
 * <p>Each part is drawn at the size the player picked for it (Utilities › Menu sizes): its rectangle is that size, so the pointer
 * finds it where it is drawn, and the control draws itself crisply at that size ({@link FlintButton#drawScale}).
 */
final class MenuLayout {
	static final int ICON_BUTTON = MenuGeometry.ICON_BUTTON;

	final List<MenuButton> column = new ArrayList<>();
	/** The row of small squares under the halves (Friends, Mods, Screenshots, Library, other mods' buttons). */
	List<FlintButton> squares = List.of();
	MenuButton options;
	MenuButton quit;
	AccountPill account;
	/** The menu choice (Flint or Vanilla), top-left. */
	MenuToggle menuSwitch;
	/** The top bar's items between the switch and the account (each a {@link TopBarItem}). */
	List<FlintButton> topIcons = List.of();
	List<ServerSlot> slots = List.of();
	/** The version lines ("Flint 1.0.9", "Minecraft 26.4 (Fabric 0.20.1)"), both on one line, and Minecraft's copyright line. */
	@Nullable TextLine footer;
	@Nullable TextLine footer2;
	@Nullable TextLine footerOne;
	@Nullable TextLine copyright;
	/** How many version lines show (2, 1 or 0), and where the copyright line goes. */
	int footerLines = 2;
	boolean copyrightShown = true;
	boolean copyrightOnFirst;
	/** Whether the corner lines show (laid out). */
	boolean corners = true;
	/** The version lines' line height, in units. */
	float footerLine = 10.0F;

	/** Computed positions, read by the screen when drawing. The top bar's bottom edge (toasts start below it). */
	int topBarBottom;
	int logoY;
	/** Minecraft's logo: whole screen pixels per texel. */
	int logoPixels = 1;
	/** The sizes the logo's edition line and the version lines are drawn at (1: their design size). */
	float logoScale = 1.0F;
	float footerScale = 1.0F;
	int footerY;
	boolean railVisible;
	int railX;
	int railY;
	int railW;
	int railH;
	/** The Flint lockup (the mark over FLINT): shown, its top, and the size it is drawn at (1: its design size). */
	boolean heroShown = true;
	int heroTop;
	float heroScale = 1.0F;
	/** The corner lines: shown, their middle line, and whether the copyright fits beside the versions. */
	boolean cornerShown = true;
	int cornerY;
	boolean copyrightFits = true;
	/** The FLINT wordmark's width at its design size, in units (measured by the screen). */
	int wordmarkW = 120;
	/** The corner lines' widths, in units. */
	int cornerW;
	int copyrightW;

	/** Minecraft's logo's box and its picture's height, in units. */
	Box logo = new Box(0, 0, 0, 0, 1.0F, false);
	int logoHeight;

	/** The logo's pixels per texel. */
	float logoPx = 1.0F;

	/** The whole result, for the parts' areas (Menu sizes shows which part a size changes). */
	MenuGeometry.@Nullable Result result;

	/** Pixels per title unit for the current window and Interface size (every Flint screen's rule, {@link MenuGeometry#unitFor}). */
	static float pixels() {
		return MenuGeometry.unitFor(com.flintclient.client.ui.kit.Kit.prefs().uiScaleDelta(), Frame.drawWidth(), Frame.drawHeight(), Frame.backingScale());
	}

	/** Sets {@code screen}'s width and height to the window in title units (from its {@code init()}). */
	static void adopt(Screen screen) {
		float px = pixels();
		screen.width = MenuGeometry.units(Frame.drawWidth(), px);
		screen.height = MenuGeometry.units(Frame.drawHeight(), px);
	}

	/**
	 * Whether {@code screen} was laid out ({@link #adopt}) for another window or title unit than now, on the title's own unit (fit
	 * audit 12-22: tested on the pages' unit, a window narrower than about 1:1 was stale every frame and rebuilt each one).
	 */
	static boolean stale(Screen screen) {
		return MenuGeometry.stale(screen.width, screen.height, Frame.drawWidth(), Frame.drawHeight(), pixels());
	}

	/** A position in GUI units (as Minecraft reports the mouse) in title units. */
	static double toMenu(double gui) {
		return gui * Frame.windowGuiRatio() / pixels();
	}

	static MouseButtonEvent toMenu(MouseButtonEvent event) {
		return new MouseButtonEvent(toMenu(event.x()), toMenu(event.y()), event.buttonInfo());
	}

	/** The size the player picked for {@code part} (1: its design size), from Utilities › Menu sizes. */
	static float asked(Part part) {
		try {
			return ControlState.settings().gameInt(GameOptions.MENU_SIZES.get(part.ordinal())) / 100.0F;
		} catch (RuntimeException | LinkageError e) {
			return 1.0F;
		}
	}

	/** The top bar's distance from the top and from the sides: close to the corners. */
	static int barTop(int height) {
		return MenuGeometry.barTop(height);
	}

	static int barSide(int width) {
		return MenuGeometry.barSide(width);
	}

	/** Where Minecraft's title screen's switch goes, how big it is and the size it is drawn at, in the title's units ({@link #pixels}). */
	static Box switchSpot(MenuToggle toggle, int width, int height) {
		Box flint = lastToggle;
		if (flint != null && lastWidth == width && lastHeight == height) {
			// Flint's menu was laid out in this window: exactly where it put its switch (the two blend into each other).
			return flint;
		}
		// The title's own unit, as Flint's menu (fit audit 12-22: on the pages' unit the switch changed size between the modes).
		float unit = pixels();
		float least = MenuGeometry.least(unit);
		// The title's own size for the window, as Flint's menu sizes its switch (MenuGeometry.compute).
		float sw = Math.max(least, asked(Part.SWITCH) * MenuGeometry.adaptive(Frame.drawWidth(), Frame.drawHeight()) / unit);
		return MenuGeometry.switchBox(s -> measured(toggle::preferredWidth, unit, s), width, height, sw);
	}

	/** Where Flint's menu last put its switch, and in which window (menu units): Minecraft's title screen puts its own there. */
	private static volatile Box lastToggle;
	private static volatile int lastWidth;
	private static volatile int lastHeight;

	/** Where a part goes, how big it is, the size it is drawn at, and whether it shows there. */
	interface Spot {
		void place(Box box);
	}

	/**
	 * A control's width in menu units at {@code scale} (its {@code preferredWidth}, measured at the size it is drawn at): at 100 %
	 * exactly what it always was.
	 */
	static int measured(ToIntFunction<Canvas> preferredWidth, float unit, float scale) {
		if (scale == 1.0F) {
			return preferredWidth.applyAsInt(Canvas.measuring(unit));
		}
		return Math.round(preferredWidth.applyAsInt(Canvas.measuring(unit * scale)) * scale);
	}

	void apply(int width, int height) {
		float unit = pixels();
		MenuGeometry.Input in = new MenuGeometry.Input();
		in.width = width;
		in.height = height;
		in.unit = unit;
		// The window: the title's own size for it.
		in.adaptive = true;
		in.pxWidth = Frame.drawWidth();
		in.pxHeight = Frame.drawHeight();
		for (Part part : Part.values()) {
			in.asked[part.ordinal()] = asked(part);
		}
		in.logoTexels = com.flintclient.client.ui.widget.MinecraftLogo.width();
		in.pill = s -> measured(account::preferredWidth, unit, s);
		in.pillCompact = s -> measured(account::compactWidth, unit, s);
		in.toggle = s -> measured(menuSwitch::preferredWidth, unit, s);
		List<FlintButton> items = topIcons;
		in.iconWidth = i -> s -> measured(c -> ((TopBarItem) items.get(i)).preferredWidth(c, ICON_BUTTON), unit, s);
		in.iconCompact = i -> s -> measured(c -> ((TopBarItem) items.get(i)).compactWidth(c, ICON_BUTTON), unit, s);
		in.footer = s -> Math.max(textWidth(footer, unit, s), textWidth(footer2, unit, s));
		in.footerFirst = s -> textWidth(footer, unit, s);
		in.footerSecond = s -> textWidth(footer2, unit, s);
		in.footerOne = s -> textWidth(footerOne, unit, s);
		in.footerH = 2 * footerLine;
		in.copyrightW = s -> textWidth(copyright, unit, s);
		in.buttons = column.size();
		in.halves = Math.min(2, column.size());
		in.squares = squares.size();
		in.icons = topIcons.size();
		in.slots = slots.size();
		MenuGeometry.Result r = MenuGeometry.compute(in);
		result = r;
		logoPx = r.logoPx;

		topBarBottom = r.topBarBottom;
		logoY = r.logo.y();
		logoPixels = r.logoPixels;
		corners = r.corners;
		footerLines = r.footerLines;
		copyrightShown = r.copyrightShown;
		copyrightOnFirst = r.copyrightOnFirst;
		logoScale = r.scale(Part.LOGO);
		footerScale = r.scale(Part.VERSION);
		footerY = r.footerY;
		cornerW = textWidth(footerOne, unit, 1.0F);
		copyrightW = textWidth(copyright, unit, 1.0F);
		logo = r.logo;
		logoHeight = r.logoHeight;
		// The stack (r6): Minecraft's own layout, centred, as the geometry places it.
		for (int i = 0; i < column.size(); i++) {
			place(column.get(i), r.column[i]);
		}
		place(options, r.options);
		place(quit, r.quit);
		for (int i = 0; i < squares.size(); i++) {
			FlintButton square = squares.get(i);
			WidgetVisibility.set(square, r.squares[i].shown());
			place(square, r.squares[i]);
		}
		for (int i = 0; i < topIcons.size(); i++) {
			((TopBarItem) topIcons.get(i)).compact(r.compactBar);
			place(topIcons.get(i), r.icons[i]);
		}
		account.compact(r.compactBar);
		place(account, r.pill);
		place(menuSwitch, r.toggle);
		lastWidth = width;
		lastHeight = height;
		lastToggle = r.toggle;

		railVisible = r.railVisible;
		railX = r.railX;
		railY = r.railY;
		railW = r.railW;
		railH = r.railH;
		for (int i = 0; i < slots.size(); i++) {
			ServerSlot slot = slots.get(i);
			WidgetVisibility.set(slot, railVisible);
			slot.setRectangle(MenuGeometry.SLOT, MenuGeometry.SLOT, railX + MenuGeometry.RAIL_PAD,
				railY + MenuGeometry.RAIL_PAD + i * (MenuGeometry.SLOT + MenuGeometry.RAIL_GAP));
		}
	}

	private static int textWidth(@Nullable TextLine line, float unit, float scale) {
		if (line == null) {
			return 0;
		}
		return (int) Math.ceil(Canvas.measuring(unit * scale).width(line) / unit);
	}

	private static void place(AbstractWidget widget, Box box) {
		widget.setRectangle(box.w(), box.h(), box.x(), box.y());
		if (widget instanceof FlintButton button) {
			button.drawScale(box.scale());
		}
	}
}
