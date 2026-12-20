package com.flintclient.client.cosmetics.platform;

import com.flintclient.client.FlintClient;
import com.flintclient.client.control.feature.EssentialSlots;
import com.flintclient.client.control.feature.StoreCapes;
import com.flintclient.client.control.platform.HookGuard;
import com.flintclient.client.control.platform.Mc263StoreCapes;
import com.flintclient.client.cosmetics.ModelCosmetics;
import com.flintclient.client.cosmetics.ModelCosmetics.Loaded;
import com.flintclient.client.platform.Texture;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.player.PlayerSkin;
import org.jspecify.annotations.Nullable;

/**
 * Flint's cape and cosmetics come first, whatever other cosmetics mod is on. Essential is the one that needs this (the Capes
 * mod and Minecraft's own cape give way at {@code PlayerInfo.getSkin}, {@code mixin/feature/PlayerInfoMixin}): read from its
 * 1.5.2 jars, it changes the cape in {@code AbstractClientPlayer.getSkin} after the player info answered (1.19.x:
 * {@code getCloakTextureLocation}) whenever its own outfit for that player names a cape: its cape's texture, a Minecraft cape
 * picked in Essential, or no cape at all for its "cape off" item (what turning the cape off in Skin Customization does while
 * Essential is on). That hid a Flint Store cape on every line Essential runs on.
 *
 * <p>Two steps, each enough for the cape on its own:
 * <ul>
 * <li>{@link #storeCapeSkin}: {@code mixin/feature/PlayerSkinFlintFirstMixin} wraps that whole method ({@code @WrapMethod}, around
 * every other mod's injections into it) and, for a player Flint shows a Store cape on, answers with the skin Flint chose at
 * the player info, so the cape layer, the elytra, Wavy Capes and the inventory doll draw the Flint cape on them, you and
 * everyone else, in every view. Minecraft's own method: it doesn't depend on Essential's code at all.</li>
 * <li>{@link #essentialCosmetics}: {@code thirdparty/mixin/EssentialCosmeticsMixin} (only with Essential, skipped if Essential
 * changes) leaves out of Essential's per-player list the slots a Flint item takes ({@link EssentialSlots}): Essential's cape
 * with its glowing layer and 3D parts, and its wings, hats, tops, pets, auras or arm items where Flint draws one.</li>
 * </ul>
 * A player without a Flint item keeps every Essential cosmetic as Essential shows it, and Essential's own wardrobe preview (its
 * stand-in players, classes of Essential's) is left alone. Fault-isolated: a failure turns this off for the session, which
 * leaves the skin and Essential's list exactly as they came. Game and render thread.
 */
public final class FlintFirst {
	private static final HookGuard GUARD = new HookGuard("Flint cosmetics over other mods",
		(path, error) -> FlintClient.LOGGER.warn("Flint: the {} hook failed; it's off for this session", path, error));
	/** Whether a player class is one of another mod's stand-ins (Essential's wardrobe preview players). */
	private static final ClassValue<Boolean> FOREIGN = new ClassValue<>() {
		@Override
		protected Boolean computeValue(Class<?> type) {
			return type.getName().startsWith("gg.essential.");
		}
	};

	private FlintFirst() {
	}

	/**
	 * The skin Flint chose at {@code info} for {@code player} when that skin carries a Flint Store cape and {@code given} (what
	 * {@code AbstractClientPlayer.getSkin} answered after every mod's hooks; null where only the cape's texture is asked, 1.19.x)
	 * no longer does; null otherwise (keep {@code given}). Allocation-free: the skin is the one Flint keeps for that player.
	 */
	public static @Nullable PlayerSkin storeCapeSkin(AbstractClientPlayer player, @Nullable PlayerInfo info, @Nullable PlayerSkin given) {
		if (info == null || !GUARD.on()) {
			return null;
		}
		try {
			StoreCapes<?> capes = StoreCapes.shared();
			if (capes == null || !capes.wears(player.getUUID()) || FOREIGN.get(player.getClass())
				|| !Minecraft.getInstance().isSameThread() || given != null && Mc263StoreCapes.storeCape(given) != null) {
				return null;
			}
			PlayerSkin chosen = info.getSkin();
			if (chosen == given || Mc263StoreCapes.storeCape(chosen) == null) {
				return null;
			}
			// Another mod drew this player with a whole other skin, not just another cape (Flashback's "Change skin" or "Upload
			// skin from file" in its replay editor, a skin changer): that is the player's own choice there, its cape included, so
			// it stands. Flint's cape only wins over a mod that changed the cape and kept the player's skin (Essential's).
			if (given != null && !java.util.Objects.equals(body(given), body(chosen))) {
				return null;
			}
			return chosen;
		} catch (RuntimeException | LinkageError | ReflectiveOperationException e) {
			GUARD.fail(e);
			return null;
		}
	}

	/**
	 * {@code PlayerSkin}'s first part, the skin's own texture on every line (a record: its accessor's name differs by line);
	 * reached only for a Store cape's wearer whose skin another mod changed.
	 */
	private static final ClassValue<java.util.Optional<java.lang.reflect.Method>> BODY = new ClassValue<>() {
		@Override
		protected java.util.Optional<java.lang.reflect.Method> computeValue(Class<?> type) {
			java.lang.reflect.RecordComponent[] parts = type.getRecordComponents();
			return parts == null || parts.length == 0 ? java.util.Optional.empty() : java.util.Optional.of(parts[0].getAccessor());
		}
	};

	/** The skin's texture; the same answer for any two skins where it can't be read (Flint's cape then wins, as before). */
	private static @Nullable Object body(PlayerSkin skin) throws ReflectiveOperationException {
		java.util.Optional<java.lang.reflect.Method> accessor = BODY.get(skin.getClass());
		return accessor.isEmpty() ? Boolean.TRUE : accessor.get().invoke(skin);
	}

	/**
	 * Essential's slot-to-item map for {@code player} this tick, without the slots a Flint item they show takes
	 * ({@link EssentialSlots}); the map itself when Flint takes none.
	 */
	public static <K, V> Map<K, V> essentialCosmetics(AbstractClientPlayer player, Map<K, V> cosmetics) {
		if (cosmetics == null || cosmetics.isEmpty() || !GUARD.on()) {
			return cosmetics;
		}
		try {
			if (FOREIGN.get(player.getClass())) {
				return cosmetics;
			}
			UUID id = player.getUUID();
			return EssentialSlots.without(cosmetics, item -> shows(id, item));
		} catch (RuntimeException | LinkageError e) {
			GUARD.fail(e);
			return cosmetics;
		}
	}

	/** Whether Flint shows {@code item} ({@link EssentialSlots#CAPE} or a worn kind's index) on player {@code id} now. */
	private static boolean shows(UUID id, int item) {
		if (item == EssentialSlots.CAPE) {
			StoreCapes<?> capes = StoreCapes.shared();
			return capes != null && capes.wears(id);
		}
		if (!Mc263Cosmetics.GUARD.on()) {
			return false;
		}
		ModelCosmetics<Texture> service = Mc263Cosmetics.service();
		Loaded<Texture>[] worn = service == null ? null : service.worn(id);
		Loaded<Texture> loaded = worn == null || item < 0 || item >= worn.length ? null : worn[item];
		return loaded != null && loaded.drawable();
	}
}
