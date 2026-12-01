package com.flintclient.client.platform;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import org.jspecify.annotations.Nullable;

/**
 * Another mod's widget hosted on a Flint screen at another place and size ({@code HostScreen}'s guests) asks for its tooltip in
 * its own units: the GUI's deferred tooltip (Minecraft 1.21.6 and later keep the frame's one tooltip as a {@link Runnable} on the
 * GUI graphics, drawn after everything else without the widget's pose) would come out where the widget sat on the hidden menu,
 * not by the pointer (owner round 6: 159, 162). This takes the tooltip the widget set while it was drawn and moves it by the
 * distance between the pointer in the widget's units and the real pointer, so it shows beside the pointer as on Minecraft's own
 * menu. The field is found by its type (the only {@code Runnable} field), so it reads the same with any names. Render thread.
 */
public final class GuestTooltip {
	private static @Nullable Field field;
	private static boolean looked;

	private GuestTooltip() {
	}

	private static @Nullable Field field(Object graphics) {
		if (!looked) {
			looked = true;
			Field found = null;
			int count = 0;
			for (Class<?> type = graphics.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
				for (Field f : type.getDeclaredFields()) {
					if (f.getType() == Runnable.class && !Modifier.isStatic(f.getModifiers())) {
						found = f;
						count++;
					}
				}
			}
			if (count == 1) {
				try {
					found.setAccessible(true);
					field = found;
				} catch (RuntimeException e) {
					field = null;
				}
			}
		}
		return field;
	}

	/**
	 * Draws a guest ({@code draw}) and moves the tooltip it set by ({@code dx}, {@code dy}) GUI units, through {@code shift}
	 * (which runs a tooltip with the pose moved by that much). A tooltip already set this frame stays (Minecraft keeps the first).
	 */
	public static void around(Object graphics, float dx, float dy, Runnable draw, Shift shift) {
		Field f = field(graphics);
		Object before = null;
		if (f != null) {
			try {
				before = f.get(graphics);
				f.set(graphics, null);
			} catch (ReflectiveOperationException | RuntimeException e) {
				f = null;
			}
		}
		try {
			draw.run();
		} finally {
			if (f != null) {
				try {
					Object set = f.get(graphics);
					if (set == null || before != null) {
						f.set(graphics, before);
					} else {
						Runnable tip = (Runnable) set;
						f.set(graphics, (Runnable) () -> shift.run(dx, dy, tip));
					}
				} catch (ReflectiveOperationException | RuntimeException e) {
					// The tooltip stays where the widget put it.
				}
			}
		}
	}

	/** Runs {@code tooltip} with the GUI pose moved by ({@code dx}, {@code dy}). */
	@FunctionalInterface
	public interface Shift {
		void run(float dx, float dy, Runnable tooltip);
	}
}
