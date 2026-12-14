package com.flintclient.qa;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.spongepowered.asm.mixin.MixinEnvironment;

/**
 * Loads every class a mixin targets that hasn't loaded yet, one at a time, so every mixin that doesn't fit this Minecraft is
 * reported in one run (a failing one only fails its own class here instead of ending the game). Classes are loaded, not
 * initialised.
 */
public final class QaMixinAudit {
	private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("FlintQA");
	private QaMixinAudit() {
	}

	public static String run() throws Exception {
		Object transformer = MixinEnvironment.getCurrentEnvironment().getActiveTransformer();
		Object processor = field(transformer, "processor");
		Collection<?> configs = (Collection<?>) field(processor, "configs");
		Set<String> targets = new TreeSet<>();
		for (Object config : configs) {
			Method unhandled = config.getClass().getDeclaredMethod("getUnhandledTargets");
			unhandled.setAccessible(true);
			for (Object t : (Collection<?>) unhandled.invoke(config)) {
				targets.add(t.toString().replace('/', '.'));
			}
		}
		ClassLoader loader = Thread.currentThread().getContextClassLoader();
		List<String> failed = new ArrayList<>();
		for (String target : targets) {
			try {
				Class.forName(target, false, loader);
			} catch (Throwable th) {
				Throwable root = th;
				StringBuilder chain = new StringBuilder();
				while (root != null) {
					if (root.getMessage() != null && (root.getMessage().contains("Mixin") || root.getMessage().contains("mixin")
						|| root.getMessage().contains("descriptor") || root.getMessage().contains("target"))) {
						chain.append(" | ").append(root.getClass().getSimpleName()).append(": ").append(root.getMessage());
					}
					root = root.getCause();
				}
				failed.add(target + chain);
				LOG.info("MIXIN-AUDIT FAIL " + target + chain);
			}
		}
		String summary = "MIXIN-AUDIT targets=" + targets.size() + " failed=" + failed.size();
		LOG.info(summary);
		return summary;
	}

	private static Object field(Object owner, String name) throws ReflectiveOperationException {
		for (Class<?> c = owner.getClass(); c != null; c = c.getSuperclass()) {
			try {
				Field f = c.getDeclaredField(name);
				f.setAccessible(true);
				return f.get(owner);
			} catch (NoSuchFieldException ignored) {
			}
		}
		throw new NoSuchFieldException(name);
	}
}
