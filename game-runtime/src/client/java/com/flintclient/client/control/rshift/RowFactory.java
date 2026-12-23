package com.flintclient.client.control.rshift;

import com.flintclient.client.control.ControlState;
import com.flintclient.client.control.model.Appearance;
import com.flintclient.client.control.model.BoolSetting;
import com.flintclient.client.control.model.ChoiceSetting;
import com.flintclient.client.control.model.FloatSetting;
import com.flintclient.client.control.model.IdKind;
import com.flintclient.client.control.model.IdListSetting;
import com.flintclient.client.control.model.IdSetting;
import com.flintclient.client.control.model.IdValuesSetting;
import com.flintclient.client.control.model.IntSetting;
import com.flintclient.client.control.model.KeyConflicts;
import com.flintclient.client.control.model.KeySetting;
import com.flintclient.client.control.model.Labelled;
import com.flintclient.client.control.model.ModuleDescriptor;
import com.flintclient.client.control.model.OptionSetting;
import com.flintclient.client.control.model.RgbSetting;
import com.flintclient.client.control.model.SettingDescriptor;
import com.flintclient.client.control.model.TextSetting;
import com.flintclient.client.control.model.VideoOptions;
import com.flintclient.client.platform.Clock;
import com.flintclient.client.platform.Ids;
import com.flintclient.client.platform.ItemPainter;
import com.flintclient.client.platform.MenuHost;
import com.flintclient.client.platform.MinecraftOptions;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.KitScreen;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.Wrap;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsBadge;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsColorPicker;
import com.flintclient.client.ui.kit.ds.DsDropdown;
import com.flintclient.client.ui.kit.ds.DsIcon;
import com.flintclient.client.ui.kit.ds.DsIconButton;
import com.flintclient.client.ui.kit.ds.DsIcons;
import com.flintclient.client.ui.kit.ds.DsInk;
import com.flintclient.client.ui.kit.ds.DsKeybind;
import com.flintclient.client.ui.kit.ds.DsLabel;
import com.flintclient.client.ui.kit.ds.DsListRow;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsSegmented;
import com.flintclient.client.ui.kit.ds.DsSlider;
import com.flintclient.client.ui.kit.ds.DsTextField;
import com.flintclient.client.ui.kit.ds.DsToggle;
import com.flintclient.client.ui.kit.ds.DsType;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * A catalog row ({@link Catalog.Row}) as a 1.0.9 settings row: a kit {@link DsListRow} with the kit control for its setting,
 * shared by the mod page ({@link ModPageView}) and the Settings tab. Each control reads the model every frame (a reset, another
 * profile, the HUD editor or a key press elsewhere shows at once) and writes it the moment it changes. The model access is
 * today's ({@link Rows.Access}: a module's setting, a HUD look field, a client setting, one of Minecraft's options, a module's
 * on/off), so every kind of row today's pages have keeps working:
 * <ul>
 * <li>switch ({@link DsToggle}), whole and decimal sliders with their unit and named values ({@link DsSlider}; one of
 * Minecraft's options that rebuilds the world applies when let go), short choices as {@link DsSegmented}, longer ones as a
 * {@link DsDropdown} (Render quality's "Auto 1.5x" label stays live);</li>
 * <li>colours with their opacity ({@link DsColorPicker} with alpha: the paired {@code fooOpacity} setting, the HUD look's
 * background opacity, or Transparent for a clearable colour), Flint's text-colour palette as a dropdown;</li>
 * <li>key binds ({@link DsKeybind}, with the clash warning), text fields ({@link DsTextField}), Recap's export folder (its own
 * checked field);</li>
 * <li>one id (a sound, an item), many ids, per-id values and the lists a player adds to (UHC Overlay's items, each a row of its
 * own with its value and a remove): today's searchable list ({@link ListPicker}) opened by a kit button;</li>
 * <li>slot locks and bindings (press twice to clear all), shortcuts to another mod (its switch and a way to its page), the
 * folder buttons, the Theme row, Music Player's accent discs, credit lines, and rows Flint doesn't have (dimmed, why).</li>
 * </ul>
 * Per-setting reset is the row's arrow; a setting another one makes moot is greyed out with the reason under its name. Controls
 * are silent (no slider detents, no switch sounds).
 */
final class RowFactory {
	/** The width of a dropdown, key field, list button or text field, in units (248 px at 1080p: "Move aside" and the like fit, so every dropdown in a card is one width): every row's control lines up. */
	static final float FIELD = 124;

	private RowFactory() {
	}

	/**
	 * Every slider's value box (D68, D69): 48 units, 96 px at 1080p, so "Unlimited", "8 chunks" and "Same as game" fit and every
	 * track starts at the same place (the slider keeps its width, the track takes the rest).
	 */
	static final float VALUE_W = 48;

	/**
	 * Whether a page leaves {@code row} out here: a row Flint doesn't have, or a setting this Minecraft can't use (1.8.9 has no
	 * shield, trident or mace slot): the page shows only what works on this version.
	 */
	static boolean hiddenHere(Catalog.Row row) {
		if (!row.inFlint()) {
			return true;
		}
		if (row.action() != null || row.setting() == null) {
			return false;
		}
		String why;
		try {
			why = Rows.Access.of(row).inactive();
		} catch (RuntimeException e) {
			return false;
		}
		return versionReason(why);
	}

	/** Whether {@code why} (a row's inactive reason) is about this Minecraft version, which doesn't change while playing. */
	static boolean versionReason(@Nullable String why) {
		return why != null && (why.startsWith("Not in Minecraft") || why.startsWith("Needs Minecraft") || why.startsWith("This Minecraft ")
			|| why.startsWith("Minecraft 1.8.9") || why.startsWith("Not on this Minecraft") || why.equals("Needs a seasons mod"));
	}


	/** Words a label keeps capitalized: names, not words ("Minecraft's", "OptiFine" and "FPS" keep theirs anyway). */
	private static final java.util.Set<String> NAMES = java.util.Set.of("Minecraft", "Minecraft's", "Flint", "Flint's", "Fabric", "Sodium",
		"Iris", "Discord", "Spotify", "Twitch", "Hypixel", "Windows", "Mac", "Linux", "Java", "Nether", "Overworld", "Ender", "Riptide",
		"Undying", "Recap", "Celsius", "Fahrenheit", "English", "Vulkan", "OpenGL",
		// Key names: "Right Shift opens", never "Right shift opens".
		"Shift");

	/**
	 * {@code label} in sentence case: "Show Main Hand Durability" reads "Show main hand durability", "Bottom Right" reads
	 * "Bottom right". Names ({@link #NAMES}), abbreviations ("FPS", "HUD") and words with capitals inside ("OptiFine", "PvP") keep
	 * theirs.
	 */
	static String sentence(String label) {
		String[] words = label.split(" ", -1);
		StringBuilder out = new StringBuilder(label.length());
		for (int i = 0; i < words.length; i++) {
			if (i > 0) {
				out.append(' ');
			}
			String[] parts = words[i].split("-", -1);
			for (int k = 0; k < parts.length; k++) {
				if (k > 0) {
					out.append('-');
				}
				out.append(i == 0 && k == 0 ? parts[k] : lower(parts[k]));
			}
		}
		return out.toString();
	}

	private static String lower(String word) {
		if (word.length() < 2 || !Character.isUpperCase(word.charAt(0))) {
			return word;
		}
		for (int i = 1; i < word.length(); i++) {
			char ch = word.charAt(i);
			if (Character.isUpperCase(ch) || Character.isDigit(ch)) {
				return word;
			}
		}
		String bare = word.replaceAll("[^A-Za-z']", "");
		return NAMES.contains(bare) ? word : Character.toLowerCase(word.charAt(0)) + word.substring(1);
	}

	/** The rows a page shows for {@code row}: usually one; a list the player adds to puts its added entries first. */
	static Node row(Host host, Catalog.Row row) {
		return row(host, row, null);
	}

	/** As {@link #row(Host, Catalog.Row)}, with {@code about} in place of the setting's own line when not null (a settings page's copy). */
	static Node row(Host host, Catalog.Row row, @Nullable String about) {
		if (!row.inFlint()) {
			return missing(row);
		}
		if (Catalog.CREDIT.equals(row.action())) {
			return new CreditRow(row.label());
		}
		if (Catalog.THEME.equals(row.action())) {
			return new DsListRow(row.label(), "Flint's colors are picked on the Theme tab").control(new DsButton("Open Theme", DsButton.Kind.SECONDARY,
				host::openTheme).size(DsButton.Size.SM));
		}
		if (row.action() != null && !row.action().equals(Catalog.LINK)) {
			String action = row.action();
			return new DsListRow(row.label(), folderNote(action)).control(new DsButton("Open folder", DsButton.Kind.SECONDARY,
				() -> MenuHost.openFolder(action)).size(DsButton.Size.SM));
		}
		Rows.Access access = Rows.Access.of(row);
		if (row.action() != null) {
			return link(host, row, access);
		}
		return setting(host, row, access, about);
	}

	/** A settings page's row: its description on one line, all of it in the (i) tooltip (D71); other nodes as they are. */
	static Node brief(Node row) {
		if (row instanceof SettingRow s) {
			s.brief();
		}
		return row;
	}

	/** Whether {@code row} (a node {@link #row} made) holds a setting that differs from its default. */
	static boolean changed(Node row) {
		return row instanceof SettingRow s && s.resettable && !s.access.isDefault();
	}

	/** Puts {@code row}'s setting back to its default (a page's Reset); a module switch, a button or a credit is left alone. */
	static void reset(Node row) {
		if (row instanceof SettingRow s && s.resettable) {
			s.access.reset();
		}
	}

	/** Whether {@code row} counts as a setting (for a section's "N settings"): everything but credits. */
	static boolean counts(Node row) {
		return !(row instanceof CreditRow);
	}

	private static String folderNote(String action) {
		return switch (action) {
			case "screenshots" -> "Opens Minecraft's screenshots folder (F2 saves there)";
			case "resourcepacks" -> "Opens the folder Minecraft reads resource packs from";
			case "flint" -> "Opens the folder with Flint's settings and profiles";
			case "logs" -> "Opens Minecraft's logs folder (useful for a bug report)";
			default -> action;
		};
	}

	/** A row Flint doesn't have (on a preview page): dimmed, with why, and a quiet tag where the control would be. */
	private static Node missing(Catalog.Row row) {
		String why = row.unavailable();
		String reason = why == null ? "Coming to Flint later" : why.isEmpty() ? "Unavailable in Flint" : why;
		// No setting behind it: a row that is always greyed out with its reason (wrapped like every row), nothing to reset.
		Rows.Access none = new Rows.Access() {
			@Override
			Object get() {
				return Boolean.FALSE;
			}

			@Override
			boolean set(Object value) {
				return false;
			}

			@Override
			boolean isDefault() {
				return true;
			}

			@Override
			boolean reset() {
				return false;
			}

			@Override
			@Nullable String inactive() {
				return reason;
			}
		};
		return new SettingRow(row.label(), null, none, new DsBadge(why == null ? "Not in Flint yet" : "Unavailable", DsBadge.Kind.NEUTRAL), false);
	}

	/** A shortcut to a mod: its switch, and its page a click away (the mod's own card still switches it too). */
	private static Node link(Host host, Catalog.Row row, Rows.Access access) {
		ModuleDescriptor module = Objects.requireNonNull(row.module());
		Catalog.Mod mod = Catalog.get().cardFor(module.id());
		if (mod == null) {
			mod = Catalog.get().modFor(module.id());
		}
		String name = mod != null ? mod.name() : module.name();
		DsToggle toggle = new DsToggle((Boolean) access.get(), on -> access.set(on));
		DsIconButton open = new DsIconButton(DsIcon.CHEVRON_RIGHT, "Open " + name + " settings", () -> host.openModule(module.id()))
			.kind(DsButton.Kind.GHOST).size(DsButton.Size.SM);
		SettingRow line = new SettingRow(row.label(), module.description(), access, new Inline(toggle, open), false);
		line.sync = () -> {
			boolean on = (Boolean) access.get();
			if (toggle.on() != on) {
				toggle.setOn(on);
			}
		};
		return line;
	}

	// ---------- settings ----------

	private static Node setting(Host host, Catalog.Row row, Rows.Access a, @Nullable String aboutOverride) {
		SettingDescriptor<?> setting = a.setting();
		String name = sentence(row.label());
		String about = aboutOverride != null ? aboutOverride : a.about();
		if (setting == null || setting instanceof BoolSetting) {
			DsToggle toggle = new DsToggle((Boolean) a.get(), on -> a.set(on));
			SettingRow line = new SettingRow(name, about, a, toggle, setting != null);
			line.sync = () -> {
				boolean on = (Boolean) a.get();
				if (toggle.on() != on) {
					toggle.setOn(on);
				}
			};
			return line;
		}
		if (setting instanceof IntSetting number) {
			return whole(name, about, a, number, row.minecraft());
		}
		if (setting instanceof FloatSetting number) {
			return decimal(name, about, a, number);
		}
		if (setting instanceof RgbSetting rgb) {
			return color(name, about, a, row, rgb);
		}
		if (setting instanceof ChoiceSetting<?> choice) {
			Node node = choice(name, about, a, choice);
			if (setting == com.flintclient.client.control.model.GameOptions.MENU_KEY_CHOICE && node instanceof SettingRow line) {
				menuKeyChoiceNote(line);
			}
			return node;
		}
		if (setting == com.flintclient.client.control.model.mods.MusicMods.MusicPlayer.ACCENT) {
			// Music Player's accent: discs (the HUD style's, the album art's, Flint's swatches); its own control, kept as it is.
			return new SettingRow(name, about, a, new AccentSwatches(), true);
		}
		if (setting instanceof OptionSetting option) {
			return option(name, about, a, option, row.minecraft());
		}
		if (setting instanceof KeySetting key) {
			return keyBind(name, about, a, key);
		}
		if (setting == com.flintclient.client.control.model.mods.ClipMods.Recap.EXPORT_PATH) {
			// Recap's export folder: pasted, checked and saved by itself; a bad paste is never kept (today's field, kept).
			ExportPathField field = new ExportPathField(() -> (String) a.get(), v -> a.set(v));
			SettingRow line = new SettingRow(name, about, a, field, true);
			// What the field says about the folder (why a paste wasn't kept, "Saved") is the line under the name; set only when it changes.
			line.sync = () -> line.note(field.note(), field.warning());
			return line;
		}
		if (setting instanceof TextSetting text) {
			return textField(name, about, a, text);
		}
		if (setting instanceof IdSetting id) {
			boolean sound = id.kind() == IdKind.SOUND;
			Picker pick = new Picker(() -> IdCatalog.name(id.kind(), (String) a.get()), null);
			pick.action = () -> host.openChooser(pick, name, IdCatalog.of(id.kind()), true, () -> (String) a.get(), v -> a.set(v),
				sound ? v -> IdCatalog.preview(v, 1F) : null);
			return new SettingRow(name, about, a, pick, true);
		}
		if (setting instanceof IdValuesSetting values) {
			return values(host, name, about, a, values);
		}
		if (setting instanceof IdListSetting list) {
			return list(host, name, about, a, list);
		}
		throw new IllegalArgumentException("no control for " + setting);
	}

	/**
	 * A whole-number setting: its named values by name ("Auto"); one of Minecraft's options stops where Minecraft does now
	 * (render distance on this PC, the GUI scale this window fits), and one that makes Minecraft rebuild the world or its GUI
	 * applies when the slider is let go.
	 */
	private static Node whole(String name, @Nullable String about, Rows.Access a, IntSetting number, boolean minecraft) {
		int max = minecraft ? MinecraftOptions.max(number) : number.max();
		boolean onRelease = minecraft && VideoOptions.appliesOnRelease(number);
		DsSlider.Listener write = v -> a.set(Math.round(v));
		DsSlider slider = new DsSlider(number.min(), max, number.step(), ((Integer) a.get()).floatValue(), onRelease ? null : write, onRelease ? write : null);
		if (number.hasNames()) {
			slider.format(v -> number.format(Math.round(v)));
		} else {
			slider.unit(number.unit());
		}
		slider.valueWidth(VALUE_W);
		SettingRow line = new SettingRow(name, about, a, slider, true);
		line.sync = () -> {
			if (!held(slider)) {
				float v = ((Integer) a.get()).floatValue();
				if (slider.value() != v) {
					slider.setValue(v);
				}
			}
		};
		return line;
	}

	/** A decimal setting in steps of its step size, shown with the step's decimals and its unit ("1.25×"). */
	static Node decimal(String name, @Nullable String about, Rows.Access a, FloatSetting number) {
		float min = number.min();
		float step = number.step();
		DsSlider slider = new DsSlider(min, number.max(), step, (Float) a.get(), v -> a.set(min + Math.round((v - min) / step) * step), null)
			.decimals(MenuMath.decimals(step)).unit(number.unit());
		slider.valueWidth(VALUE_W);
		SettingRow line = new SettingRow(name, about, a, slider, true);
		line.sync = () -> {
			if (!held(slider)) {
				float v = (Float) a.get();
				if (Math.abs(slider.value() - v) > step / 4) {
					slider.setValue(v);
				}
			}
		};
		return line;
	}

	static boolean held(Node node) {
		KitScreen s = node.screen();
		return s != null && s.captured() == node;
	}

	/**
	 * A colour with its opacity in one picker: the opacity setting beside it (a module's {@code fooColor} and {@code fooOpacity},
	 * its {@code backgroundColor} and background {@code opacity}, the HUD look's background colour and opacity), or Transparent for
	 * a clearable colour (stored as {@link RgbSetting#CLEAR}); a colour always drawn solid (text, borders) has no opacity bar.
	 */
	private static Node color(String name, @Nullable String about, Rows.Access a, Catalog.Row row, RgbSetting rgb) {
		Rows.Access opacity = null;
		IntSetting opacitySetting = null;
		if (row.look() && rgb == Appearance.BACKGROUND_COLOR) {
			opacitySetting = Appearance.BACKGROUND_OPACITY;
			opacity = Rows.Access.of(new Catalog.Row(name, "slider", row.module(), opacitySetting, false, true));
		} else if (!row.look() && !row.global() && row.module() != null) {
			opacitySetting = Rows.opacityFor(row.module(), rgb);
			opacity = opacitySetting == null ? null : Rows.Access.of(new Catalog.Row(name, "slider", row.module(), opacitySetting, false));
		}
		Rows.Access o = opacity;
		IntSetting os = opacitySetting;
		boolean clearable = rgb.clearable();
		DsColorPicker[] picker = new DsColorPicker[1];
		picker[0] = new DsColorPicker(argb(a, o, os), o != null || clearable, value -> {
			if (o != null && os != null) {
				int level = Math.round((value >>> 24) / 255F * os.max() / os.step()) * os.step();
				o.set(Math.max(os.min(), Math.min(os.max(), level)));
				a.set(value & 0xFFFFFF);
			} else if (clearable && (value >>> 24) == 0) {
				a.set(RgbSetting.CLEAR);
			} else {
				a.set(value & 0xFFFFFF);
			}
		});
		SettingRow line = new SettingRow(name, about, a, picker[0], true);
		line.sync = () -> {
			int now = argb(a, o, os);
			if (picker[0].color() != now) {
				picker[0].setColor(now);
			}
		};
		if (o != null) {
			// The row's reset puts the opacity back too.
			line.extraReset = o;
		}
		return line;
	}

	private static int argb(Rows.Access a, Rows.@Nullable Access opacity, @Nullable IntSetting os) {
		int value = (Integer) a.get();
		if (RgbSetting.isClear(value)) {
			return 0;
		}
		int alpha = 255;
		if (opacity != null && os != null && os.max() > 0) {
			alpha = Math.round((Integer) opacity.get() * 255F / os.max());
		}
		return Math.max(0, Math.min(255, alpha)) << 24 | (value & 0xFFFFFF);
	}

	/** Two or three short options side by side; more, or longer ones, in a dropdown. */
	private static boolean fits(String[] labels) {
		int total = 0;
		for (String label : labels) {
			total += label.length();
		}
		return labels.length >= 2 && labels.length <= 3 && total <= 30;
	}

	private static <E extends Enum<E> & Labelled> Node choice(String name, @Nullable String about, Rows.Access a, ChoiceSetting<E> choice) {
		List<E> options = choice.options();
		String[] labels = new String[options.size()];
		for (int i = 0; i < labels.length; i++) {
			labels[i] = sentence(options.get(i).label());
		}
		return pick(name, about, a, labels, () -> Math.max(0, options.indexOf(a.get())), i -> a.set(options.get(i)), null);
	}

	private static Node option(String name, @Nullable String about, Rows.Access a, OptionSetting option, boolean minecraft) {
		String[] labels = option.labels().toArray(new String[0]);
		for (int i = 0; i < labels.length; i++) {
			labels[i] = sentence(labels[i]);
		}
		if (minecraft) {
			// Only the choices this Minecraft has (1.8.9's graphics: Fast and Fancy).
			labels = java.util.Arrays.copyOf(labels, MinecraftOptions.choices(option));
		}
		if (option == com.flintclient.client.control.model.mods.VisualMods.VisualPolish.RENDER_QUALITY) {
			// Auto shows the scale it draws at now ("Auto 1.5x"), so the player sees it working: a dropdown whose first label is live.
			String[] base = labels;
			String[][] last = {null};
			return pick(name, about, a, labels, () -> (Integer) a.get(), i -> a.set(i), () -> {
				String auto = com.flintclient.client.control.fx.VisualPolish.autoLabel();
				if (auto == null || auto.equals(base[0])) {
					return null;
				}
				if (last[0] == null || !auto.equals(last[0][0])) {
					// A new array only when the label changes, so the dropdown is told once.
					last[0] = base.clone();
					last[0][0] = auto;
				}
				return last[0];
			});
		}
		return pick(name, about, a, labels, () -> (Integer) a.get(), i -> a.set(i), null);
	}

	/** {@code live}: the options as they read now (null: unchanged), asked each frame. */
	private static Node pick(String name, @Nullable String about, Rows.Access a, String[] labels, java.util.function.IntSupplier get,
		java.util.function.IntConsumer set, java.util.function.@Nullable Supplier<String @Nullable []> live) {
		int now = Math.max(0, Math.min(labels.length - 1, get.getAsInt()));
		if (live == null && fits(labels)) {
			DsSegmented seg = new DsSegmented(labels, now, set::accept);
			SettingRow line = new SettingRow(name, about, a, seg, true);
			line.sync = () -> {
				int i = get.getAsInt();
				if (seg.selected() != i && i >= 0 && i < labels.length) {
					seg.setSelected(i);
				}
			};
			return line;
		}
		FieldDropdown drop = new FieldDropdown(labels, now, set::accept);
		SettingRow line = new SettingRow(name, about, a, drop, true);
		String[][] shown = {labels};
		line.sync = () -> {
			int i = get.getAsInt();
			if (live != null) {
				String[] next = live.get();
				String[] want = next == null ? labels : next;
				if (!java.util.Arrays.equals(want, shown[0])) {
					shown[0] = want;
					drop.setOptions(want, Math.max(0, Math.min(want.length - 1, i)));
					line.invalidate();
				}
			}
			if (drop.selected() != i && i >= 0 && i < shown[0].length) {
				drop.setSelected(i);
			}
		};
		return line;
	}

	/**
	 * A setting's dropdown: one width for every dropdown, wider only for a label that needs it, and then the same for every
	 * dropdown in its card ({@link #oneWidth}: fit review 12-22, Armor's three were 185, 185 and 188 px at 1366 x 768).
	 */
	static final class FieldDropdown extends DsDropdown {
		private List<FieldDropdown> peers = List.of(this);

		FieldDropdown(String[] labels, int selected, java.util.function.IntConsumer listener) {
			super(labels, selected, listener::accept);
		}

		/** Its own width: the field width, or its widest option's. */
		private float own() {
			return Math.max(FIELD, super.prefWidth());
		}

		@Override
		public float prefWidth() {
			float widest = 0;
			for (FieldDropdown peer : peers) {
				widest = Math.max(widest, peer.own());
			}
			return widest;
		}
	}

	/** Gives the setting dropdowns among {@code rows} (one card's) one width: the widest one's. */
	static void oneWidth(List<? extends Node> rows) {
		List<FieldDropdown> drops = new ArrayList<>();
		for (Node row : rows) {
			if (row instanceof DsListRow r && r.control() instanceof FieldDropdown drop) {
				drops.add(drop);
			}
		}
		if (drops.size() < 2) {
			return;
		}
		List<FieldDropdown> peers = List.copyOf(drops);
		for (FieldDropdown drop : drops) {
			drop.peers = peers;
			drop.invalidate();
		}
	}

	/**
	 * "Right Shift opens": a muted line in place of the description while Flint has given Right Shift to another mod on this
	 * profile (picking Flint menu takes it back), or while the menu opens with another key (the choice then doesn't apply).
	 */
	private static void menuKeyChoiceNote(SettingRow line) {
		// The reset arrow also shows while Flint has given Right Shift away: "reset to ask again" (Other mods first, watching again).
		line.reset(() -> line.access.isDefault() && !com.flintclient.client.control.feature.MenuKeyYield.steppedAside(), () -> {
			line.access.reset();
			com.flintclient.client.control.feature.MenuKeyYield.askAgain();
		});
		Runnable inner = line.sync;
		// What the line was made from (the key's name is only made again when its binding changes): nothing is made per frame.
		Object[] seen = {null, null, null};
		String[] note = {null};
		line.sync = () -> {
			inner.run();
			com.flintclient.client.control.model.MenuKeyChoice choice = com.flintclient.client.control.feature.MenuKeyYield.choice();
			Boolean aside = com.flintclient.client.control.feature.MenuKeyYield.steppedAside();
			Object binding = MenuHost.openKeyBinding();
			if (choice != seen[0] || aside != seen[1] || binding != seen[2]) {
				seen[0] = choice;
				seen[1] = aside;
				seen[2] = binding;
				String key = MenuHost.openKeyBound() ? MenuHost.openKeyName() : "";
				boolean onRightShift = key.isEmpty() || com.flintclient.client.control.feature.MenuKeyYield.RIGHT_SHIFT.equals(MenuHost.menuKey());
				note[0] = com.flintclient.client.control.feature.MenuKeyYield.rowNote(choice, aside, key, onRightShift);
			}
			line.note(note[0], false);
		};
	}

	/** A key: "Press a key" while listening, Backspace clears; other Flint settings and Minecraft controls on the same key are named. */
	private static Node keyBind(String name, @Nullable String about, Rows.Access a, KeySetting key) {
		DsKeybind bind = new DsKeybind((String) a.get(), v -> a.set(v)) {
			@Override
			public float prefWidth() {
				return FIELD;
			}
		};
		SettingRow line = new SettingRow(name, about, a, bind, true);
		Object[] checkedFor = {"\0"};
		line.sync = () -> {
			String now = (String) a.get();
			if (!bind.listening() && !bind.keyName().equals(now)) {
				bind.setKey(now);
			}
			ModuleDescriptor module = a.module();
			if (module == null || now.equals(checkedFor[0])) {
				return;
			}
			checkedFor[0] = now;
			List<String> uses = KeyConflicts.flintUses(ControlState.layout(), now, module.id(), key.id());
			// Minecraft's controls don't act while chat is open.
			if (!key.chatOnly()) {
				for (String mapping : MenuHost.mappingsUsing(now, key.screensOnly())) {
					uses.add("Minecraft: " + mapping);
				}
			}
			String warning = KeyConflicts.warning(uses);
			bind.conflict(warning != null);
			line.note(warning);
		};
		return line;
	}

	private static Node textField(String name, @Nullable String about, Rows.Access a, TextSetting text) {
		DsTextField field = new DsTextField(text.label(), text.maxLength()) {
			@Override
			public float prefWidth() {
				return FIELD;
			}
		};
		field.masked(text.isSecret());
		field.setText((String) a.get());
		field.onChange(a::set);
		SettingRow line = new SettingRow(name, about, a, field, true);
		line.sync = () -> {
			// Follows the model (a reset, another profile) while it isn't being edited.
			KitScreen s = field.screen();
			boolean editing = s != null && s.focused() == field;
			if (!editing && !field.text().equals(a.get())) {
				field.setText((String) a.get());
			}
		};
		return line;
	}

	/** A value for each of many ids: how many are changed; pressing opens the list with − and + per row. */
	private static Node values(Host host, String name, @Nullable String about, Rows.Access a, IdValuesSetting values) {
		boolean sound = values.kind() == IdKind.SOUND;
		ListPicker.Values model = new ListPicker.Values() {
			@SuppressWarnings("unchecked")
			private java.util.Map<String, Integer> now() {
				return (java.util.Map<String, Integer>) a.get();
			}

			@Override
			public int get(String id) {
				return values.of(now(), id);
			}

			@Override
			public void set(String id, int value) {
				a.set(values.with(now(), id, value));
			}

			@Override
			public int min() {
				return values.min();
			}

			@Override
			public int max() {
				return values.max();
			}

			@Override
			public int step() {
				return values.step();
			}

			@Override
			public int defaultValue() {
				return values.entryDefault();
			}

			@Override
			public String unit() {
				return values.unit();
			}

			@Override
			public String format(int value) {
				return values.format(value);
			}

			@Override
			public int addValue() {
				return values.addValue();
			}
		};
		// A list the player adds to (UHC Overlay's items) reads as a search; the items added are rows of their own above it.
		Picker pick = new Picker(() -> {
			if (values.addable()) {
				return "Search items to add";
			}
			int n = ((java.util.Map<?, ?>) a.get()).size();
			return n == 0 ? "None changed" : n == 1 ? "1 changed" : n + " changed";
		}, values.addable() ? DsIcon.SEARCH : null);
		pick.action = () -> host.openValues(pick, name, IdCatalog.of(values.kind()), model, sound ? v -> IdCatalog.preview(v, model.get(v) / 100F) : null);
		// What it added are rows of their own, each with its remove: no reset (it would remove them all at once).
		return new SettingRow(name, about, a, pick, !values.addable());
	}

	/** A set of ids: how many are in it; pressing opens the list with a tick per row. Slots and slot bindings: press twice to clear. */
	private static Node list(Host host, String name, @Nullable String about, Rows.Access a, IdListSetting list) {
		if (list.kind() == IdKind.SLOT || list.kind() == IdKind.SLOT_BINDING) {
			boolean lock = list.kind() == IdKind.SLOT;
			String done = lock ? " locked" : " bound";
			String undo = lock ? "unlock" : "unbind";
			long[] askedAt = {0};
			Picker pick = new Picker(() -> {
				int n = ((List<?>) a.get()).size();
				if (n > 0 && Clock.millis() - askedAt[0] < 3000) {
					return "Press again to " + undo + " all";
				}
				return n == 0 ? "None" + done : n == 1 ? "1" + done + " · press to " + undo : n + done + " · press to " + undo + " all";
			}, null);
			pick.action = () -> {
				if (((List<?>) a.get()).isEmpty()) {
					return;
				}
				if (Clock.millis() - askedAt[0] < 3000) {
					askedAt[0] = 0;
					a.set(List.of());
				} else {
					askedAt[0] = Clock.millis();
				}
			};
			return new SettingRow(name, about, a, pick, true);
		}
		ListPicker.Values model = new ListPicker.Values() {
			@SuppressWarnings("unchecked")
			private List<String> now() {
				return (List<String>) a.get();
			}

			@Override
			public int get(String id) {
				return now().contains(id) ? 1 : 0;
			}

			@Override
			public void set(String id, int value) {
				a.set(list.with(now(), id, value == 1));
			}

			@Override
			public int min() {
				return 0;
			}

			@Override
			public int max() {
				return 1;
			}

			@Override
			public int step() {
				return 1;
			}

			@Override
			public int defaultValue() {
				return 0;
			}

			@Override
			public String unit() {
				return "";
			}
		};
		Picker pick = new Picker(() -> {
			int n = ((List<?>) a.get()).size();
			return n == 0 ? "None" : n == 1 ? "1 item" : n + " items";
		}, null);
		pick.action = () -> host.openValues(pick, name, IdCatalog.of(list.kind()), model, null);
		return new SettingRow(name, about, a, pick, true);
	}

	// ---------- the ids a player added to a list ----------

	/**
	 * The ids a player has added to a list (UHC Overlay's items), each a row of its own above the row that adds them: its picture
	 * and name, a slider for its value, and a button that removes it. The rows follow the list as ids come and go (a row of an id
	 * still there is kept, so a slider being dragged stays put).
	 */
	static final class Added {
		private final Rows.Access list;
		private final IdValuesSetting values;
		private final java.util.Map<String, Node> made = new java.util.HashMap<>();
		private java.util.Set<String> shown = java.util.Set.of();

		private Added(Rows.Access list, IdValuesSetting values) {
			this.list = list;
			this.values = values;
		}

		/** The added ids' rows for {@code row}, or null when it isn't a list the player adds to. */
		static @Nullable Added of(Catalog.Row row) {
			if (!row.inFlint() || row.action() != null || !(row.setting() instanceof IdValuesSetting values) || !values.addable()) {
				return null;
			}
			return new Added(Rows.Access.of(row), values);
		}

		@SuppressWarnings("unchecked")
		private java.util.Map<String, Integer> now() {
			return (java.util.Map<String, Integer>) list.get();
		}

		/** Whether ids were added or removed since the rows were last asked for. */
		boolean changed() {
			return !now().keySet().equals(shown);
		}

		/** A row per added id, by name. */
		List<Node> rows() {
			java.util.Map<String, Integer> now = now();
			shown = java.util.Set.copyOf(now.keySet());
			made.keySet().retainAll(shown);
			List<String> ids = new ArrayList<>(shown);
			ids.sort(java.util.Comparator.comparing((String id) -> IdCatalog.name(values.kind(), id), String.CASE_INSENSITIVE_ORDER));
			List<Node> out = new ArrayList<>(ids.size());
			for (String id : ids) {
				out.add(made.computeIfAbsent(id, this::row));
			}
			return out;
		}

		private Node row(String id) {
			Rows.Access entry = new Rows.Access() {
				@Override
				Object get() {
					return values.of(now(), id);
				}

				@Override
				boolean set(Object value) {
					return list.set(values.with(now(), id, (Integer) value));
				}

				@Override
				boolean isDefault() {
					return true;
				}

				@Override
				boolean reset() {
					return false;
				}

				@Override
				@Nullable String inactive() {
					return list.inactive();
				}

				@Override
				@Nullable ModuleDescriptor module() {
					return list.module();
				}
			};
			// The value the list leaves out (1.00×) isn't on the slider: the row's button removes the item instead.
			int low = values.entryDefault() == values.min() ? values.min() + values.step() : values.min();
			DsSlider slider = new DsSlider(low, values.max(), values.step(), ((Integer) entry.get()).floatValue(), v -> entry.set(Math.round(v)), null)
				.format(v -> values.format(Math.round(v)));
			slider.valueWidth(VALUE_W);
			DsIconButton remove = new DsIconButton(DsIcon.TRASH, "Remove", () -> list.set(values.with(now(), id, values.entryDefault())))
				.kind(DsButton.Kind.GHOST).size(DsButton.Size.SM);
			EntryRow line = new EntryRow(IdCatalog.name(values.kind(), id), values.kind() == IdKind.ITEM ? id : null, entry, new Inline(slider, remove));
			line.sync = () -> {
				if (!held(slider)) {
					float v = ((Integer) entry.get()).floatValue();
					if (slider.value() != v) {
						slider.setValue(v);
					}
				}
			};
			return line;
		}
	}

	// ---------- parts ----------

	/**
	 * A setting's row: the kit row with its control, synced from the model every frame ({@link #sync}), greyed out with the
	 * reason while another setting makes it moot, and a note under the name when one is due (a key another control uses).
	 * The name and the line under it wrap instead of being cut short (long German labels at 1280x720), and the row grows to fit
	 * them; the control stays clamped to half the row. (Composed here until the kit's {@link DsListRow} wraps.)
	 */
	static class SettingRow extends DsListRow {
		/** A description shows on at most this many lines (r1 review); a longer one shows its first sentence, never a "…". */
		private static final int MOST_LINES = 2;
		/**
		 * A dropdown's or a segmented control's description shows on one line, else its first sentence: the control names the options
		 * (fit review 12-22: Armor's Style, Show widget and Offhand slot read as two crowded lines each).
		 */
		private static final int PICK_LINES = 1;
		final Rows.Access access;
		final boolean resettable;
		Runnable sync = () -> {
		};
		/** A second setting the row's reset also puts back (a colour's opacity). */
		Rows.@Nullable Access extraReset;
		private @Nullable String shownReason;
		private @Nullable String note;
		private boolean noteWarns;
		private final @Nullable String about;
		private final Wrap name;
		private final Wrap sub = new Wrap(DsType.BODY, "");
		private boolean divides = true;
		/**
		 * Every row's description (mod pages and settings pages alike) wraps to at most {@value #MOST_LINES} lines. One that needs
		 * more (a list of what each option does: the dropdown shows the options) shows its first sentence instead, wrapped in full.
		 * Measured, so nothing that fits is shortened; no "…", no (i).
		 */
		private final Wrap firstSentence = new Wrap(DsType.BODY, "");
		private final boolean hasFirstSentence;
		/** Whether the control picks one of named options (a dropdown or a segmented control). */
		private final boolean picks;

		SettingRow(String label, @Nullable String about, Rows.Access access, Node control, boolean resettable) {
			super(label, null);
			this.name = new Wrap(DsType.LABEL, label);
			this.about = about == null || about.isEmpty() ? null : about;
			String first = this.about == null ? null : firstSentence(this.about);
			hasFirstSentence = first != null;
			picks = control instanceof DsDropdown || control instanceof DsSegmented;
			if (first != null) {
				firstSentence.set(first);
			}
			this.access = access;
			this.resettable = resettable;
			control(control);
			if (resettable) {
				reset(() -> access.isDefault() && (extraReset == null || extraReset.isDefault()), () -> {
					access.reset();
					if (extraReset != null) {
						extraReset.reset();
					}
				});
			}
			// Greyed out from the start when it is (so its height is right before the first frame).
			shownReason = access.inactive();
			if (shownReason != null) {
				unavailable(shownReason);
			}
			sub.set(subText());
		}

		/** A warning under the name while the setting is otherwise fine (a key another control uses), or null. */
		@Override
		public DsListRow note(@Nullable String text) {
			note(text, true);
			return this;
		}

		/** A line under the name in place of the description ({@code warns}: in the warning colour), or null for none. */
		void note(@Nullable String text, boolean warns) {
			if (Objects.equals(text, note) && warns == noteWarns) {
				return;
			}
			note = text;
			noteWarns = warns;
			subChanged();
		}

		@Override
		public DsListRow divider(boolean on) {
			divides = on;
			return super.divider(on);
		}

		/** One line of description, the rest in the (i) tooltip: every row does this now (kept for the settings pages that ask). */
		void brief() {
		}

		/** The description as shown: all of it within {@value #MOST_LINES} lines, else its first sentence (whole, wrapped). */
		private Wrap shownSub(Canvas c, float tw) {
			// Widths in pixels at the frame's own scale (1.5 at 720p, 2.5 at 1440p), the scale the words are measured at.
			if (shownReason != null || note != null || about == null || !hasFirstSentence
				|| sub.lines(c, Math.max(1, c.px(tw))).size() <= (picks ? PICK_LINES : MOST_LINES)) {
				return sub;
			}
			return firstSentence;
		}

		/** {@code text}'s first sentence when more follows ("The frame around the slots."), else null. */
		static @Nullable String firstSentence(String text) {
			int end = text.indexOf(". ");
			return end > 0 && end + 2 < text.length() ? text.substring(0, end + 1) : null;
		}

		/** What the line under the name says now: why it is greyed out, a note, or the description. */
		private String subText() {
			return shownReason != null ? shownReason : note != null ? note : about != null ? about : "";
		}

		private void subChanged() {
			String next = subText();
			if (!next.equals(sub.text())) {
				sub.set(next);
				invalidate();
				if (parent() != null) {
					parent().invalidate();
				}
			}
		}

		/**
		 * The text's width in a row {@code width} wide: up to the control. Every row keeps the reset slot at its right edge (empty
		 * when there is nothing to reset), so all controls end on one line and the text never rewraps on a change.
		 */
		private float textWidth(float width) {
			Node control = control();
			float cw = control == null ? 0 : Math.min(control.prefWidth(), width * 0.5F) + Ds.S16;
			return Math.max(Ds.S32, width - 2 * Ds.S24 - cw - RESET_SLOT);
		}

		@Override
		public float prefHeight(float width) {
			float tw = textWidth(width);
			Canvas c = measure();
			float text = name.height(c, tw) + (sub.text().isEmpty() ? 0 : shownSub(c, tw).height(c, tw));
			return Math.max(sub.text().isEmpty() ? Ds.ROW : Ds.ROW_DESC, text + 2 * Ds.S8);
		}

		@Override
		protected void layout() {
			super.layout();
			// Every control ends on the card's inner edge (24 px in, where the section switches end); the reset arrow waits just
			// left of it, in a slot every row keeps, so the text never rewraps on a change.
			float right = x + w - Ds.S24;
			Node control = control();
			float cw = 0;
			if (control != null) {
				cw = Math.min(control.prefWidth(), w * 0.5F);
				float ch = control.prefHeight(cw);
				control.setBounds(right - cw, y + (h - ch) / 2, cw, ch);
			}
			float slot = right - cw - (control != null ? Ds.S8 : 0) - Ds.H_SM;
			for (int i = 0; i < childCount(); i++) {
				if (child(i) instanceof com.flintclient.client.ui.kit.ds.DsReset r) {
					r.setBounds(slot, y + (h - Ds.H_SM) / 2, Ds.H_SM, Ds.H_SM);
				}
			}
		}

		@Override
		protected void paint(Canvas c) {
			sync.run();
			String reason = access.inactive();
			if (!Objects.equals(reason, shownReason)) {
				shownReason = reason;
				unavailable(reason);
				subChanged();
			}
			boolean off = shownReason != null || !enabled();
			Node control = control();
			if (hover > 0.01F && control != null && !off) {
				DsPaint.surface(c, x, y, w, h, Ds.rControl(), DsTheme.alpha(DsTheme.HOVER, hover * 0.6F), 0);
			}
			float tw = textWidth(w);
			float nameH = name.height(c, tw);
			Wrap shown = shownSub(c, tw);
			float subH = sub.text().isEmpty() ? 0 : shown.height(c, tw);
			float top = y + (h - nameH - subH) / 2;
			float left = x + Ds.S24;
			name.paint(c, left, top, tw, off ? DsTheme.TEXT_4 : DsTheme.TEXT);
			if (subH > 0) {
				int ink = off ? DsTheme.TEXT_4 : note != null && noteWarns ? DsTheme.WARNING : DsTheme.TEXT_3;
				shown.paint(c, left, top + nameH, tw, ink);
			}
			if (divides) {
				DsPaint.divider(c, x + Ds.S24, y + h - 0.5F, w - 2 * Ds.S24, DsTheme.LINE);
			}
		}
	}

	/** Room the reset arrow keeps at every row's right edge, in units. */
	static final float RESET_SLOT = Ds.H_SM + Ds.S8;

	/**
	 * An id the player added to a list (UHC Overlay's items), in the kit's row look: its picture (items, a whole multiple of 16
	 * pixels so it stays crisp) and name, then its value and remove. Greyed out with the list while the list is moot.
	 */
	static final class EntryRow extends Node {
		private final TextLine name;
		private final @Nullable String picture;
		private final Rows.Access access;
		private final Node control;
		Runnable sync = () -> {
		};
		private @Nullable String shownReason;

		EntryRow(String name, @Nullable String picture, Rows.Access access, Node control) {
			this.name = new TextLine(DsType.LABEL, name);
			this.picture = picture;
			this.access = access;
			this.control = add(control);
			name(name);
			control.name(name);
		}

		@Override
		public float prefHeight(float width) {
			return Ds.ROW;
		}

		@Override
		protected void layout() {
			float cw = Math.min(control.prefWidth(), w * 0.5F);
			float ch = control.prefHeight(cw);
			control.setBounds(x + w - Ds.S24 - cw, y + (h - ch) / 2, cw, ch);
		}

		@Override
		protected void paint(Canvas c) {
			sync.run();
			String reason = access.inactive();
			if (!Objects.equals(reason, shownReason)) {
				shownReason = reason;
				if (reason == null) {
					control.setEnabled(true);
				} else {
					control.setDisabled(reason);
				}
			}
			float left = x + Ds.S24;
			float cy = y + h / 2;
			if (picture != null) {
				// Its place is kept while the game can't draw items yet (the title screen on 26.x).
				int size = Math.max(16, Math.round(c.px(Ds.ICON_MD) / 16F) * 16);
				Object stack = Ids.stack(picture);
				if (stack != null) {
					ItemPainter.item(c.frame(), stack, c.px(left), c.px(cy) - size / 2, size, null, false);
				}
				left += Math.max(Ds.ICON_MD, size / (float) c.scale()) + Ds.S16;
			}
			DsPaint.text(c, name, left, cy, Math.max(0, control.x() - Ds.S16 - left), reason == null ? DsTheme.TEXT : DsTheme.TEXT_4);
			DsPaint.divider(c, x + Ds.S24, y + h - 0.5F, w - 2 * Ds.S24, DsTheme.LINE);
		}
	}

	/** Two controls side by side, right-aligned (a switch and a way to the mod's page; a slider and a remove). */
	static final class Inline extends Node {
		private final Node first;
		private final Node second;

		Inline(Node first, Node second) {
			this.first = add(first);
			this.second = add(second);
		}

		@Override
		public float prefWidth() {
			return first.prefWidth() + Ds.S8 + second.prefWidth();
		}

		@Override
		public float prefHeight(float width) {
			return Math.max(first.prefHeight(first.prefWidth()), second.prefHeight(second.prefWidth()));
		}

		@Override
		protected void layout() {
			float sw = second.prefWidth();
			float sh = second.prefHeight(sw);
			second.setBounds(x + w - sw, y + (h - sh) / 2, sw, sh);
			float fw = Math.max(0, w - sw - Ds.S8);
			float fh = first.prefHeight(fw);
			first.setBounds(x, y + (h - fh) / 2, fw, fh);
		}

		@Override
		public void setDisabled(String reason) {
			first.setDisabled(reason);
			second.setDisabled(reason);
		}

		@Override
		public void setEnabled(boolean value) {
			first.setEnabled(value);
			second.setEnabled(value);
		}
	}

	/** A kit button showing a value that opens a list (a sound, an item, how many are changed); its text follows the model. */
	static final class Picker extends DsButton {
		private final java.util.function.Supplier<String> text;
		@Nullable Runnable action;

		Picker(java.util.function.Supplier<String> text, @Nullable DsIcon icon) {
			super(text.get(), DsButton.Kind.SECONDARY, null);
			this.text = text;
			size(DsButton.Size.SM);
			if (icon != null) {
				icon(icon);
			} else {
				trailingIcon(DsIcon.CHEVRON_DOWN);
			}
		}

		@Override
		public float prefWidth() {
			// The same width as a dropdown, so the rows' controls line up.
			return Math.max(FIELD, super.prefWidth());
		}

		@Override
		public void activate() {
			if (enabled() && action != null) {
				action.run();
			}
		}

		@Override
		protected void paint(Canvas c) {
			String now = text.get();
			if (!now.equals(label())) {
				setLabel(now);
				if (parent() != null) {
					parent().invalidate();
				}
			}
			super.paint(c);
		}
	}

	/** A line of credits: small, quiet text wrapped to its column (never cut short), nothing to press. */
	static final class CreditRow extends Node {
		private final DsLabel text;

		CreditRow(String line) {
			text = add(new DsLabel(DsType.BODY, line, DsInk.TEXT_3).wrap(true));
			name(line);
		}

		@Override
		public float prefHeight(float width) {
			return Math.max(Ds.S32, text.prefHeight(width - 2 * Ds.S24) + Ds.S16);
		}

		@Override
		protected void layout() {
			float tw = w - 2 * Ds.S24;
			float th = text.prefHeight(tw);
			text.setBounds(x + Ds.S24, y + (h - th) / 2, tw, th);
		}
	}

	/** What a section's title says after it: "1 changed" once something is, else nothing (no counters for their own sake). */
	static String count(int settings, int changed) {
		return changed == 0 ? "" : changed + " changed";
	}
}
