package com.flintclient.client.control.rshift;

import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.Pressable;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsIcons;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsScreen;
import com.flintclient.client.ui.kit.ds.DsTextField;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import org.jspecify.annotations.Nullable;

/**
 * The waypoint key's question (1.0.9, direction A, picture 78 · M12): a small panel over the game asking what to call the
 * waypoint about to be made at the coordinates just picked (shown), with its colour, and Create or Cancel. The name starts as
 * the next free one, selected, so typing replaces it and Enter makes it as it is; Escape cancels. The kit's open and close
 * motion; silent (sound map). Same panel on every Minecraft line: each line's waypoints are saved by {@code onCreate}.
 */
public final class WaypointPromptScreen extends DsScreen {
	/** Makes the waypoint: its name (never blank) and colour (RGB). */
	public interface Create {
		void create(String name, int rgb);
	}

	/** The colours offered: Flint orange, the palette new waypoints cycle through, and white. */
	static final int[] COLORS = {0xFF8139, 0xFF2F20, 0xFF9F1C, 0xFFE530, 0x21D85B, 0x19B7FF, 0x5D38FF, 0xF045B7, 0xF2F2F2};
	/** The panel: 440 x 324 px at GUI scale 2 (the design picture). */
	static final float W = 220;
	static final float H = 162;
	static final float PAD = Ds.S20;
	static final float SWATCH = 16;

	private final @Nullable Object parent;
	private final String suggested;
	private final String where;
	private final int rgb;
	private final Create onCreate;
	private @Nullable Prompt prompt;
	private boolean closing;

	/**
	 * Asks about a waypoint at ({@code x}, {@code y}, {@code z}) in {@code place} ("Overworld"); {@code rgb} is the colour it
	 * would take. Closing goes back to {@code parent} (null: the game).
	 */
	public WaypointPromptScreen(@Nullable Object parent, String suggested, int x, int y, int z, String place, int rgb, Create onCreate) {
		super("New waypoint", 240, 170);
		this.parent = parent;
		this.suggested = suggested;
		this.where = "X " + x + "  ·  Y " + y + "  ·  Z " + z + (place.isEmpty() ? "" : "  ·  " + place);
		this.rgb = rgb & 0xFFFFFF;
		this.onCreate = onCreate;
	}

	/** QA captures: the panel as the waypoint key shows it ("Waypoint 4" at 128, 64, -340), making nothing. */
	public static void openPreview() {
		com.flintclient.client.platform.MenuHost.show(new WaypointPromptScreen(com.flintclient.client.platform.HostScreen.current(), "Waypoint 4",
			128, 64, -340, "Overworld", COLORS[4], (name, color) -> {
			}));
	}

	@Override
	protected void build(Node root) {
		prompt = root.add(new Prompt());
	}

	@Override
	protected void layoutContent(float width, float height) {
		if (prompt != null) {
			float pw = Math.min(W, width - 2 * Ds.S16);
			prompt.setBounds((width - pw) / 2, (height - H) / 2, pw, H);
		}
	}

	@Override
	protected void initialFocus(boolean keyboard) {
		if (prompt != null) {
			focus(prompt.name);
			prompt.name.state().selectAll();
		}
	}

	@Override
	protected void closeRequested() {
		closing = true;
		super.closeRequested();
	}

	/** Fading out (made or cancelled), a key closes it now and is the game's, as after any closed screen (MenuClose). */
	@Override
	protected boolean keyDown(com.flintclient.client.platform.KeyInput event) {
		if (closing && MenuClose.press(false, false) == MenuClose.Press.LEAVE_NOW) {
			finishClose();
			return hostIsShown();
		}
		return super.keyDown(event);
	}

	@Override
	protected void finishClose() {
		closing = false;
		if (hostIsShown()) {
			hostShow(parent);
		} else {
			super.finishClose();
		}
	}

	private void create() {
		if (prompt == null || closing) {
			return;
		}
		String name = prompt.name.text().strip();
		onCreate.create(name.isEmpty() ? suggested : name, COLORS[prompt.color]);
		closeRequested();
	}

	/** The panel: a pin and "New waypoint", the name, the colour, where it is, and Cancel and Create. */
	private final class Prompt extends Node {
		private final TextLine title = DsType.line(DsType.TITLE, "New waypoint");
		private final TextLine nameCaption = DsType.line(DsType.CAPTION, "Name");
		private final TextLine colorCaption = DsType.line(DsType.CAPTION, "Color");
		private final TextLine place = DsType.line(DsType.BODY, where);
		private final DsTextField name;
		private final Swatch[] swatches = new Swatch[COLORS.length];
		private final DsButton cancel;
		private final DsButton make;
		private int color;

		Prompt() {
			name = add(new DsTextField("Name", 32));
			name.name("Waypoint name");
			name.setText(suggested);
			name.onSubmit(text -> create());
			name.onEscape(WaypointPromptScreen.this::closeRequested);
			color = 0;
			for (int i = 0; i < COLORS.length; i++) {
				if (COLORS[i] == rgb) {
					color = i;
				}
			}
			for (int i = 0; i < COLORS.length; i++) {
				int index = i;
				swatches[i] = add(new Swatch(index, () -> color = index));
			}
			cancel = add(new DsButton("Cancel", DsButton.Kind.GHOST, WaypointPromptScreen.this::closeRequested));
			make = add(new DsButton("Create", DsButton.Kind.PRIMARY, WaypointPromptScreen.this::create));
		}

		@Override
		public boolean interactive() {
			return true;
		}

		@Override
		public boolean mouseDown(float mx, float my, int button) {
			return true;
		}

		@Override
		protected void layout() {
			float left = x + PAD;
			float inner = w - 2 * PAD;
			name.setBounds(left, y + 42, inner, Ds.H_MD);
			float gap = Math.min(Ds.S8, (inner - COLORS.length * SWATCH) / Math.max(1, COLORS.length - 1));
			for (int i = 0; i < swatches.length; i++) {
				swatches[i].setBounds(left + i * (SWATCH + gap), y + 80, SWATCH, SWATCH);
			}
			float mw = Math.max(make.prefWidth(), 44);
			float cw = cancel.prefWidth();
			make.setBounds(x + w - PAD - mw, y + h - Ds.S20 - Ds.H_MD, mw, Ds.H_MD);
			cancel.setBounds(make.x() - Ds.S8 - cw, make.y(), cw, Ds.H_MD);
		}

		@Override
		protected void paint(Canvas c) {
			DsPaint.elevation(c, x, y, w, h, Ds.rPanel(), 3);
			DsPaint.surface(c, x, y, w, h, Ds.rPanel(), DsTheme.SURFACE_1, DsTheme.LINE);
			float left = x + PAD;
			DsPaint.text(c, title, left, y + 16, w - 2 * PAD, DsTheme.TEXT);
			DsPaint.text(c, nameCaption, left, y + 35, w - 2 * PAD, DsTheme.TEXT_2);
			DsPaint.text(c, colorCaption, left, y + 73, w - 2 * PAD, DsTheme.TEXT_2);
			DsPaint.text(c, place, left, y + 110, w - 2 * PAD, DsTheme.TEXT_2);
		}
	}

	/** One colour: a rounded square, ringed while chosen. */
	private final class Swatch extends Pressable {
		private final int index;

		Swatch(int index, Runnable choose) {
			super(choose);
			this.index = index;
			name("Color " + (index + 1));
		}

		@Override
		protected void paint(Canvas c) {
			boolean chosen = prompt != null && prompt.color == index;
			float r = Ds.rTag();
			if (chosen) {
				float out = 2;
				DsPaint.surface(c, x - out, y - out, w + 2 * out, h + 2 * out, r + out, 0, DsTheme.TEXT);
			}
			int fill = 0xFF000000 | COLORS[index];
			DsPaint.surface(c, x, y, w, h, r, hover > 0 ? DsTheme.mix(fill, 0xFFFFFFFF, 0.12F * hover) : fill, DsTheme.alpha(0xFF000000, 0.25F));
			DsPaint.focusRing(c, x, y, w, h, r, focus);
		}
	}
}
