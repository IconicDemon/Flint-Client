package com.flintclient.client.control.rshift;

import com.flintclient.client.FlintLog;
import com.flintclient.client.control.feature.CapePng;
import com.flintclient.client.control.feature.StoreCapes;
import com.flintclient.client.control.store.CapeAnimation;
import com.flintclient.client.module.social.SocialLink.Cosmetics;
import com.flintclient.client.module.social.SocialLink.Item;
import com.flintclient.client.platform.Texture;
import com.flintclient.client.ui.kit.Kit;
import org.jspecify.annotations.Nullable;

/**
 * The Flint cape the account wears, for menus outside the Cosmetics window (the main menu's account card): its name and the
 * texture a preview player wears, from the list the title screen warms up ({@link CosmeticShelf#warmUp}). Null until that list
 * and the cape's picture are in (a frame or two after the menu opens), and for an account wearing no Flint cape. Render thread.
 */
public final class WornLook {
	private static @Nullable Item item;
	private static CosmeticShelf.@Nullable CapeArt art;
	private static @Nullable CapeAnimation animation;
	private static @Nullable Texture still;
	private static @Nullable String stillFor;
	private static boolean previewFailed;

	private WornLook() {
	}

	/** The worn cape's name ("Silent Night"), or null. */
	public static @Nullable String capeName() {
		Item cape = cape();
		return cape == null ? null : cape.name();
	}

	/**
	 * The worn cape as a preview player's texture, made for {@code unitPixels} screen pixels per cape unit (sharp, as the
	 * wardrobe's), animated unless motion is reduced; null while its picture loads or with none worn.
	 */
	public static @Nullable Texture texture(float unitPixels) {
		Item cape = cape();
		if (cape == null) {
			return null;
		}
		CosmeticShelf shelf = CosmeticShelf.get();
		if (cape != item || art == null) {
			item = cape;
			art = shelf.capeArt(cape);
			animation = shelf.animation(cape);
		}
		CosmeticShelf.CapeArt a = art;
		if (a == null) {
			return null;
		}
		StoreCapes<?> capes = StoreCapes.shared();
		if (capes != null && !previewFailed) {
			try {
				Texture t = CosmeticShelf.capeTexture(capes.preview(a.sha256(), a.image(), Kit.reduced() ? null : animation,
					System.currentTimeMillis(), unitPixels));
				if (t != null) {
					return t;
				}
			} catch (RuntimeException | LinkageError e) {
				previewFailed = true;
				FlintLog.LOGGER.warn("Flint: the Store capes' preview failed; the account card shows the cape still", e);
			}
		}
		if (!a.sha256().equals(stillFor)) {
			Texture old = still;
			if (old != null) {
				old.release();
			}
			CapePng.Image image = a.image();
			still = Texture.upload("account/cape/" + a.sha256().substring(0, 16), image.width(), image.height(), image.argb(), false);
			stillFor = a.sha256();
		}
		return still;
	}

	private static @Nullable Item cape() {
		String who = FlintFriendsScreen.playing();
		Cosmetics list = CosmeticShelf.get().list(who);
		String id = list == null ? null : list.worn("cape");
		if (list == null || id == null) {
			return null;
		}
		for (Item i : list.items()) {
			if (i.id().equals(id)) {
				return i;
			}
		}
		return null;
	}
}
