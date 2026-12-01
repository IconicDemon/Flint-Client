package com.flintclient.qa;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;

/**
 * Essential (the real mod, 1.5.x) in a tour, without its services or an account: a player's Essential outfit set the way
 * Essential's own wardrobe preview sets one ({@code AbstractClientPlayerExt.setCosmeticsSource}), so Essential's real per-tick
 * code ({@code PlayerWearableManager.updateCosmetics}) and its real cape mixin ({@code AbstractClientPlayer.getSkin}) act on it.
 * Reflection only: the QA mod doesn't build against Essential. Dev-only. WHO is {@code self} or {@code uuid:UUID} (a QaBots
 * player).
 *
 * <ul>
 * <li>{@code call com.flintclient.qa.QaEssential.outfit WHO CAPE,WINGS,…}: an outfit with one item per slot. The CAPE item is
 * Essential's own "cape off" item ({@code CAPE_DISABLED_COSMETIC}: what turning the cape off with Essential on gives, which hides
 * any cape); the others are copies of it in those slots (empty geometry: they draw nothing, but Essential counts them).
 * {@code none} clears the outfit.</li>
 * <li>{@code call com.flintclient.qa.QaEssential.cape WHO NAMESPACE:PATH}: Essential's own cape for WHO, as when its cape
 * finished loading (that texture, e.g. {@code minecraft:textures/block/orange_wool.png}); {@code none} takes it off.</li>
 * <li>{@code call com.flintclient.qa.QaEssential.state WHO}: what Essential shows on WHO (the slots of its outfit it draws, its
 * cape) and the cape in WHO's skin.</li>
 * </ul>
 */
public final class QaEssential {
	private QaEssential() {
	}

	public static String loaded() {
		try {
			Class.forName("gg.essential.cosmetics.PlayerWearableManager");
			return "Essential is loaded";
		} catch (ClassNotFoundException e) {
			return "no Essential";
		}
	}

	private static AbstractClientPlayer player(Object who) {
		Minecraft mc = Minecraft.getInstance();
		if (who == null || "self".equals(who)) {
			return mc.player;
		}
		UUID id = who instanceof UUID u ? u : UUID.fromString(who.toString());
		for (AbstractClientPlayer p : mc.level.players()) {
			if (p.getUUID().equals(id)) {
				return p;
			}
		}
		throw new IllegalArgumentException("no player " + id);
	}

	private static Method method(Class<?> c, String name) {
		for (Class<?> k = c; k != null; k = k.getSuperclass()) {
			for (Method m : k.getDeclaredMethods()) {
				if (m.getName().equals(name)) {
					m.setAccessible(true);
					return m;
				}
			}
		}
		for (Class<?> i : c.getInterfaces()) {
			for (Method m : i.getMethods()) {
				if (m.getName().equals(name)) {
					return m;
				}
			}
		}
		throw new IllegalArgumentException("no " + name + " on " + c.getName());
	}

	private static Object slot(String id) throws ReflectiveOperationException {
		Class<?> slotClass = Class.forName("gg.essential.mod.cosmetics.CosmeticSlot");
		Object companion = slotClass.getField("Companion").get(null);
		return companion.getClass().getMethod("of", String.class).invoke(companion, id);
	}

	/** Essential's "cape off" item, or a copy of it in {@code slotId} with id QA_{@code slotId}. */
	private static Object item(String slotId) throws ReflectiveOperationException {
		Object capeOff = Class.forName("gg.essential.mod.cosmetics.CapeDisabledKt").getField("CAPE_DISABLED_COSMETIC").get(null);
		Class<?> cosmetic = capeOff.getClass();
		if (!slotId.equals("CAPE")) {
			Object base = cosmetic.getMethod("getBase").invoke(capeOff);
			Class<?> baseClass = base.getClass();
			Method copy = null;
			for (Method m : baseClass.getMethods()) {
				if (m.getName().equals("copy") && m.getParameterCount() == 6) {
					copy = m;
				}
			}
			Object newBase = copy.invoke(base, "QA_" + slotId, slot(slotId), baseClass.getMethod("component3").invoke(base),
				baseClass.getMethod("component4").invoke(base), baseClass.getMethod("component5").invoke(base),
				baseClass.getMethod("component6").invoke(base));
			Method cosmeticCopy = null;
			for (Method m : cosmetic.getMethods()) {
				if (m.getName().equals("copy") && m.getParameterCount() == 3) {
					cosmeticCopy = m;
				}
			}
			capeOff = cosmeticCopy.invoke(capeOff, newBase, cosmetic.getMethod("component2").invoke(capeOff),
				cosmetic.getMethod("component3").invoke(capeOff));
		}
		Class<?> equipped = Class.forName("gg.essential.cosmetics.EquippedCosmetic");
		Constructor<?> make = equipped.getConstructor(Class.forName("gg.essential.network.cosmetics.Cosmetic"), List.class);
		return make.newInstance(capeOff, List.of());
	}

	public static String outfit(Object who, String slots) throws ReflectiveOperationException {
		AbstractClientPlayer p = player(who);
		Map<Object, Object> outfit = new LinkedHashMap<>();
		if (!slots.equals("none")) {
			for (String s : slots.split(",")) {
				outfit.put(slot(s), item(s));
			}
		}
		Class<?> stateKt = Class.forName("gg.essential.gui.elementa.state.v2.StateKt");
		Object state = stateKt.getMethod("stateOf", Object.class).invoke(null, outfit);
		method(p.getClass(), "setCosmeticsSource").invoke(p, state);
		return p.getName().getString() + " wears Essential " + outfit.keySet();
	}

	public static String cape(Object who, String texture) throws ReflectiveOperationException {
		AbstractClientPlayer p = player(who);
		Method set = method(p.getClass(), "setEssentialCosmeticsCape");
		if (texture.equals("none")) {
			set.invoke(p, null, null);
			return p.getName().getString() + ": no Essential cape";
		}
		int colon = texture.indexOf(':');
		Object id = Class.forName("gg.essential.util.UIdentifier").getConstructor(String.class, String.class)
			.newInstance(texture.substring(0, colon), texture.substring(colon + 1));
		Object frames = Class.forName("kotlin.Pair").getConstructor(Object.class, Object.class).newInstance(List.of(id), null);
		set.invoke(p, "QA_ESSENTIAL_CAPE", frames);
		return p.getName().getString() + " wears Essential's cape " + texture;
	}

	public static String state(Object who) throws ReflectiveOperationException {
		AbstractClientPlayer p = player(who);
		Object cosmeticsState = method(p.getClass(), "getCosmeticsState").invoke(p);
		Object shown = method(cosmeticsState.getClass(), "getCosmetics").invoke(cosmeticsState);
		List<String> slots = new ArrayList<>();
		for (Object k : ((Map<?, ?>) shown).keySet()) {
			slots.add(k.toString().replace("CosmeticSlot(id=", "").replace(")", ""));
		}
		String essentialCape = "?";
		for (Class<?> k = p.getClass(); k != null; k = k.getSuperclass()) {
			try {
				Field f = k.getDeclaredField("essentialCosmeticsCape");
				f.setAccessible(true);
				essentialCape = String.valueOf(f.get(p));
				break;
			} catch (NoSuchFieldException next) {
				// up
			}
		}
		return p.getName().getString() + ": Essential draws " + slots + ", its cape " + essentialCape + "; skin cape " + skinCape(p);
	}

	/** The cape in the player's skin as everything that draws them asks for it. */
	private static String skinCape(AbstractClientPlayer p) {
		try {
			Method getSkin = QaNames.method(AbstractClientPlayer.class, "getSkin");
			return String.valueOf(getSkin.invoke(p));
		} catch (ReflectiveOperationException | RuntimeException e) {
			try {
				return String.valueOf(QaNames.method(AbstractClientPlayer.class, "getCloakTextureLocation").invoke(p));
			} catch (ReflectiveOperationException | RuntimeException e2) {
				return "? (" + e2 + ")";
			}
		}
	}
}
