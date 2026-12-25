package com.flintclient.qa.legacy;

import java.lang.reflect.Method;
import java.util.EnumSet;
import java.util.Set;

/**
 * QA only (the tour jar, never in a release): the New vs Old switch ({@code control.LookChoice}) for this launch, so one tour shows
 * both looks of a part side by side. {@code call com.flintclient.qa.legacy.QaLook.set logo,toasts} turns those parts Old and every other part New;
 * {@code set none} is all New. The launch config's {@code ui.look} is what a player's game reads; this only replaces it in memory.
 */
public final class QaLook {
	private QaLook() {
	}

	@SuppressWarnings({"unchecked", "rawtypes"})
	public static String set(String parts) throws ReflectiveOperationException {
		Class<?> look = Class.forName("com.flintclient.client.control.LookChoice");
		Class part = Class.forName("com.flintclient.client.control.LookChoice$Part");
		Set picked = EnumSet.noneOf(part);
		for (String key : parts.split(",")) {
			String k = key.trim();
			if (k.isEmpty() || k.equals("none")) {
				continue;
			}
			for (Object p : part.getEnumConstants()) {
				if (part.getField("key").get(p).equals(k)) {
					picked.add(p);
				}
			}
		}
		Method m = look.getDeclaredMethod("setForTest", Set.class);
		m.setAccessible(true);
		m.invoke(null, picked);
		return "old parts " + picked;
	}
}
