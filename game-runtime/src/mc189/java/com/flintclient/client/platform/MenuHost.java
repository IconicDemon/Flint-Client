package com.flintclient.client.platform;

import com.flintclient.client.control.model.HudThemeId;
import com.flintclient.client.control.store.ControlSettings;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.legacy.Flint;
import com.flintclient.legacy.shared.KeyNames189;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.options.KeyBinding;
import net.minecraft.client.resource.language.I18n;
import org.apache.logging.log4j.LogManager;
import org.jspecify.annotations.Nullable;
import org.lwjgl.Sys;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * What the Right Shift menu's screens ask of the game around them, on Minecraft 1.8.9: the open key (Flint's own key binding,
 * {@code Flint.menuKey}), the menu and HUD editor bindings, folders, and reporting a screen that failed. 1.8.9 has no menu
 * blur, no generated open and close sounds and no gameplay motion blur of the 26.x kind (its Motion Blur mod reads its own
 * settings). Platform class (see {@link Clock}). Render thread.
 */
public final class MenuHost {
	/** Changes whenever the open key is rebound, so the menu remakes its name only then. */
	private static Object bindingToken = new Object();
	private static int boundCode = Integer.MIN_VALUE;
	private static boolean failed;

	private MenuHost() {
	}

	private static @Nullable KeyBinding menuBinding() {
		return Flint.ready() ? Flint.menuKey() : null;
	}

	private static int openCode() {
		KeyBinding binding = menuBinding();
		return binding == null ? 0 : binding.getKeyCode();
	}

	/** {@code key} is the menu's open key (a fresh press). */
	public static boolean isOpenKey(KeyInput key) {
		int code = openCode();
		return !failed && code > 0 && key.key() == code;
	}

	/** Mouse {@code button} is the menu's open key (1.8.9 keeps a mouse button as its number less 100). */
	public static boolean isOpenButton(double x, double y, int button) {
		int code = openCode();
		return !failed && code < 0 && button == code + 100;
	}

	/** {@code key} being let go is the open key's. */
	public static boolean isOpenKeyRelease(KeyInput key) {
		int code = openCode();
		return code > 0 && key.key() == code;
	}

	public static boolean isOpenButtonRelease(double x, double y, int button) {
		int code = openCode();
		return code < 0 && button == code + 100;
	}

	/** The open key is held down right now. */
	public static boolean openKeyHeld() {
		int code = openCode();
		return code > 0 ? Keyboard.isKeyDown(code) : code < 0 && Mouse.isButtonDown(code + 100);
	}

	/** An object that changes whenever the open key is rebound, or null without one. */
	public static @Nullable Object openKeyBinding() {
		if (menuBinding() == null) {
			return null;
		}
		int code = openCode();
		if (code != boundCode) {
			boundCode = code;
			bindingToken = new Object();
		}
		return bindingToken;
	}

	/** The open key's name ("Right Shift"). */
	public static String openKeyName() {
		String name = KeyNames189.name(openCode());
		return name.isEmpty() ? "None" : Keys.displayName(name);
	}

	/** Whether the game plays the menu's interface sounds (their settings show only then): 1.8.9 does, as every line. */
	public static boolean menuSounds() {
		return true;
	}

	/**
	 * Plays Flint's interface sound {@code event} (the 1.8.9 jar's sounds.json, as "ui.open") at {@code volume} (0 to 1),
	 * as 1.8.9 plays its button click: heard at the listener, no distance falloff, so its master volume applies on top
	 * (1.8.9 has no interface category). Only {@code control.sound.MenuSounds} calls it, having decided it plays.
	 */
	public static void playUiSound(String event, float volume) {
		Minecraft.getInstance().getSoundManager().play(new UiSound(new net.minecraft.resource.Identifier("flintclient", event), Math.min(volume, 1.0F)));
	}

	/** One of Flint's interface sounds as 1.8.9 plays it (its SimpleSoundInstance has no volume with no falloff). */
	private static final class UiSound extends net.minecraft.client.sound.instance.AbstractSoundInstance {
		UiSound(net.minecraft.resource.Identifier location, float volume) {
			super(location);
			this.volume = volume;
			this.pitch = 1.0F;
			this.attenuation = net.minecraft.client.sound.instance.SoundInstance.Attenuation.NONE;
		}
	}

	/** Flint blurs what is behind its menus on 1.8.9 itself (legacy/ui/MenuBlur189; Minecraft 1.8.9 has no menu blur). */
	public static boolean menuBlurOn() {
		return com.flintclient.legacy.ui.MenuBlur189.on();
	}

	/**
	 * The Right Shift menu over a world shows the game and the HUD live around its panel, as on 26.3: the HUD mods stay sharp
	 * (with sample values where they have nothing to show) and only the panel is frosted (Frame's clipped blur).
	 */
	public static boolean livePreview() {
		return true;
	}

	/** 1.8.9's Motion Blur mod reads its own settings every frame: nothing to push. */
	public static void applyGameplayBlur(ControlSettings saved) {
	}

	/** Tier Tagger's panel under its settings (fetch every tier again); no other mod 1.8.9 runs has one. */
	public static @Nullable Node extraPanel(String moduleId) {
		return moduleId.equals(com.flintclient.client.control.model.mods.PlayerMods.TierTagger.ID)
			? new com.flintclient.client.control.rshift.TierTaggerPanel() : null;
	}

	/** The menu key's saved name ({@code key.keyboard.right.shift}), or "" when unbound. */
	public static String menuKey() {
		return KeyNames189.name(openCode());
	}

	/** Rebinds the menu key ("" unbinds it) and saves the game's options, as Controls does. */
	public static void setMenuKey(String name) {
		KeyBinding binding = menuBinding();
		if (binding == null) {
			return;
		}
		int code = KeyNames189.code(name);
		if (code != binding.getKeyCode()) {
			binding.setKeyCode(code);
			KeyBinding.resetMapping();
			Minecraft mc = Minecraft.getInstance();
			if (mc.options != null) {
				mc.options.save();
			}
		}
	}

	/** 1.8.9 opens the HUD editor from the menu only (no key of its own). */
	public static String hudEditorKey() {
		return "";
	}

	public static void setHudEditorKey(String name) {
	}

	/** The game's own key bindings bound to {@code keyName}, by name. */
	public static List<String> mappingsUsing(String keyName, boolean inScreens) {
		List<String> out = new ArrayList<>();
		int code = KeyNames189.code(keyName);
		Minecraft mc = Minecraft.getInstance();
		if (code == 0 || mc.options == null) {
			return out;
		}
		for (KeyBinding binding : mc.options.keyBindings) {
			if (binding.getKeyCode() == code && binding != menuBinding() && !Flint.KEY_CATEGORY.equals(binding.getCategory())) {
				out.add(I18n.translate(binding.getName()));
			}
		}
		return out;
	}

	public static @Nullable String noLabelReason(String moduleId, HudThemeId theme) {
		return com.flintclient.client.control.hud.render.HudRenderer.noLabelReason(moduleId, theme);
	}

	public static @Nullable String noPaddingReason(String moduleId) {
		return com.flintclient.client.control.hud.render.HudRenderer.noPaddingReason(moduleId);
	}

	public static @Nullable String noAccentReason(String moduleId) {
		return com.flintclient.client.control.hud.render.HudRenderer.noAccentReason(moduleId);
	}

	/** The id Minecraft's chat gives its link confirmation. */
	private static final int LINK_CONFIRM = 31_102_009;

	/**
	 * Opens a web address after Minecraft's own link confirmation (the one a chat link gets: Open, Copy to Clipboard, Cancel),
	 * over {@code parent} (a 1.8.9 screen, or null for the game), which comes back after it; Escape is Cancel. The links are
	 * Flint's own (the Flint Store), so it asks as for a trusted link, without the warning about people you don't trust.
	 */
	public static void openLink(@Nullable Object parent, String url) {
		net.minecraft.client.gui.screen.Screen back = parent instanceof net.minecraft.client.gui.screen.Screen screen ? screen : null;
		ConfirmLink confirm = new ConfirmLink((open, id) -> {
			if (open) {
				Sys.openURL(url);
			}
			show(back);
		}, url);
		confirm.noWarning();
		show(confirm);
	}

	/** Minecraft's link confirmation, with Escape as Cancel (Minecraft's own would close every screen). */
	private static final class ConfirmLink extends net.minecraft.client.gui.screen.game.ConfirmChatLinkScreen {
		private final net.minecraft.client.gui.screen.ConfirmationListener answer;

		ConfirmLink(net.minecraft.client.gui.screen.ConfirmationListener answer, String url) {
			super(answer, url, LINK_CONFIRM, true);
			this.answer = answer;
		}

		@Override
		protected void keyPressed(char chr, int key) {
			if (key == Keyboard.KEY_ESCAPE) {
				answer.confirmResult(false, LINK_CONFIRM);
			} else {
				super.keyPressed(chr, key);
			}
		}
	}

	// ---------- the HUD page ----------

	/** Shows {@code screen} (a 1.8.9 screen, or null for the game). */
	public static void show(@Nullable Object screen) {
		Minecraft.getInstance().openScreen((net.minecraft.client.gui.screen.Screen) screen);
	}

	/** Opens the Right Shift window over {@code parent} (the HUD page), which it returns to. */
	public static void openWindow(Object parent) {
		show(new com.flintclient.client.control.rshift.ModMenuScreen(parent));
	}

	/** Minecraft's Options screen, returning to {@code parent}. */
	public static Object optionsScreen(Object parent) {
		return new net.minecraft.client.gui.screen.menu.options.OptionsScreen((net.minecraft.client.gui.screen.Screen) parent,
			Minecraft.getInstance().options);
	}

	/** 1.8.9 has no screenshots screen of Flint's: the HUD page's tile opens the folder. */
	public static @Nullable Object screenshotsScreen(Object parent) {
		return null;
	}

	/** 1.8.9 has no pack organizer: the HUD page's Resource Packs tile opens Minecraft's own screen. */
	public static boolean packOrganizer() {
		return false;
	}

	/** The in-game Library (Right Shift tile, Utilities row): offered whenever the Flint app started this game, as on every line. */
	public static boolean libraryOffered() {
		return com.flintclient.client.module.social.LibraryLink.get() != null;
	}

	/** Minecraft's Resource Packs screen over {@code parent} (Done applies the choice and comes back). */
	public static @Nullable Object resourcePacksScreen(Object parent) {
		return packsScreen(parent);
	}

	/** 1.8.9 has no shader loader (no Iris; OptiFine isn't a Fabric mod): the Library has no Shaders tab here. */
	public static boolean shadersOffered() {
		return false;
	}

	/** Not on 1.8.9 (no Iris here). */
	public static @Nullable Object shaderPacksScreen(Object parent) {
		return null;
	}

	public static @Nullable Object packsScreen(Object parent) {
		return new net.minecraft.client.gui.screen.menu.resourcepacks.ResourcePacksScreen((net.minecraft.client.gui.screen.Screen) parent);
	}

	/** Opens the game's folder in the system's file browser. */
	public static void openGameFolder() {
		Sys.openURL(Minecraft.getInstance().gameDir.toURI().toString());
	}

	/** Opens one of the game's folders ({@code screenshots} or {@code resourcepacks}) in the file browser, made first if missing. */
	public static void openFolder(String which) {
		if (!which.equals("screenshots") && !which.equals("resourcepacks")) {
			return;
		}
		File folder = new File(Minecraft.getInstance().gameDir, which);
		if (!folder.isDirectory() && !folder.mkdirs()) {
			return;
		}
		Sys.openURL(folder.toURI().toString());
	}

	/** A menu screen threw while building, drawing or handling input: logged once, and the menu stays shut for the session. */
	public static void screenFailed(Throwable error) {
		if (!failed) {
			failed = true;
			LogManager.getLogger("Flint").error("Flint's menu failed and is switched off for this session", error);
		}
	}

	/** The menu failed this session (Right Shift then leaves it shut). */
	public static boolean failed() {
		return failed;
	}

	// ---------- the main menu's pages (Discover, Friends) ----------

	/** This game's Minecraft version (the partner servers it can join). */
	public static String minecraftVersion() {
		return "1.8.9";
	}

	/** Minecraft's language (1.8.9 writes it "en_US"): the wardrobe writes prices the player's way. */
	public static @Nullable String languageCode() {
		net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
		String code = mc == null || mc.options == null ? null : mc.options.language;
		return code == null ? null : code.toLowerCase(java.util.Locale.ROOT);
	}

	/** 1.8.9 has no online restrictions of Minecraft's own to report. */
	public static @Nullable String multiplayerBlocked() {
		return null;
	}

	/** Joins {@code address} through Minecraft's own connection screen, coming back to {@code parent} when it fails. */
	public static void joinServer(Object parent, String name, String address) {
		String host = address;
		int port = 25565;
		int colon = address.lastIndexOf(':');
		if (colon > 0 && address.indexOf(']') < colon && (address.startsWith("[") || address.indexOf(':') == colon)) {
			try {
				port = Integer.parseInt(address.substring(colon + 1));
				host = address.substring(0, colon);
			} catch (NumberFormatException e) {
				return;
			}
		}
		if (host.startsWith("[") && host.endsWith("]")) {
			host = host.substring(1, host.length() - 1);
		}
		// As the server list joins one (the game then knows the server it is on: Instant Swap rejoins it, the emote room opens).
		show(new net.minecraft.client.gui.screen.menu.multiplayer.ConnectScreen((net.minecraft.client.gui.screen.Screen) parent,
			Minecraft.getInstance(), new net.minecraft.client.options.ServerListEntry(name, address, false)));
	}

	/** 1.8.9 has no friends list of Minecraft's own. */
	public static boolean minecraftFriends() {
		return false;
	}

	public static void openMinecraftFriends(Object parent) {
	}

	/** Opens Flint's own Discord sign-in page (the launcher checked it, and the game checked it again) in the browser. */
	public static void openTrusted(String url) {
		Sys.openURL(url);
	}

	// ---------- the wardrobe ----------

	/**
	 * Draws the player as a whole 3D model in the pixel box ({@code x}, {@code y}, {@code w}, {@code h}) of the frame's canvas
	 * (1.8.9's player model, lit as the inventory's doll; legacy/cosmetics/Wardrobe189), wearing {@code skin} (null: the
	 * account's own) and {@code cape}, the wardrobe's selection and your emote.
	 */
	public static boolean previewPlayer(Frame frame, @Nullable Texture skin, boolean slim, @Nullable Texture cape, int x, int y, int w, int h,
		float yaw, float capeLean) {
		return com.flintclient.legacy.cosmetics.Wardrobe189.previewPlayer(frame, skin, slim, cape, x, y, w, h, yaw, capeLean);
	}

	/** 1.8.9 has the wardrobe (8 kinds, outfits, emotes, Skin Changer), as 26.3 does. */
	public static boolean wardrobe() {
		return true;
	}

	/** The wardrobe's Apply: the new skin on your own player at once, until the next join (legacy/cosmetics/OwnSkin189). */
	public static boolean wearOwnSkin(Texture skin, boolean slim) {
		return com.flintclient.legacy.cosmetics.OwnSkin189.wear(skin, slim);
	}
}
