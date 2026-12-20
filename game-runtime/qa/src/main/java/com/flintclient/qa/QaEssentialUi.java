package com.flintclient.qa;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;

/**
 * Essential's own menus in a tour (black-box, reflection only: the QA mod doesn't build against Essential): what Essential draws
 * over the screen shown (its layers, each with the words on it and where), and a press on one of its buttons by its words, as a
 * real click through the window system ({@link QaOsMouse}), so Essential's own input handling takes it exactly as a player's.
 *
 * <ul>
 * <li>{@code call com.flintclient.qa.QaEssentialUi.texts}: every Essential layer over the screen, and the words drawn on it with
 * their place (GUI units).</li>
 * <li>{@code call com.flintclient.qa.QaEssentialUi.press WORDS}: moves the pointer onto the first Essential element showing
 * WORDS (any case) and clicks it (left, down then up). Says where, or that nothing shows those words.</li>
 * <li>{@code call com.flintclient.qa.QaEssentialUi.release}: lets go of the left button (after a press whose up got lost).</li>
 * </ul>
 */
public final class QaEssentialUi {
	private QaEssentialUi() {
	}

	/** Essential's layers, bottom first; empty without Essential. */
	private static List<Object> layers() throws ReflectiveOperationException {
		Class<?> manager = Class.forName("gg.essential.gui.overlay.OverlayManagerImpl");
		Object instance = manager.getField("INSTANCE").get(null);
		Field field = manager.getDeclaredField("layers");
		field.setAccessible(true);
		return new ArrayList<>((List<?>) field.get(instance));
	}

	private static Object call(Object target, String name) throws ReflectiveOperationException {
		Method method = null;
		for (Class<?> c = target.getClass(); c != null && method == null; c = c.getSuperclass()) {
			for (Method m : c.getDeclaredMethods()) {
				if (m.getName().equals(name) && m.getParameterCount() == 0) {
					method = m;
					break;
				}
			}
		}
		if (method == null) {
			method = target.getClass().getMethod(name);
		}
		method.setAccessible(true);
		return method.invoke(target);
	}

	/** One drawn piece of text: its words, its box (GUI units) and the layer it is on. */
	private record Text(String words, float left, float top, float right, float bottom, int layer) {
	}

	private static void walk(Object component, int layer, List<Text> out, int depth) throws ReflectiveOperationException {
		if (depth > 64) {
			return;
		}
		String type = component.getClass().getName();
		if (type.contains("Text")) {
			try {
				Object words = call(component, "getText");
				if (words != null && !words.toString().isBlank()) {
					out.add(new Text(words.toString().strip(), ((Number) call(component, "getLeft")).floatValue(), ((Number) call(component, "getTop")).floatValue(),
						((Number) call(component, "getRight")).floatValue(), ((Number) call(component, "getBottom")).floatValue(), layer));
				}
			} catch (ReflectiveOperationException | RuntimeException e) {
				// Not a text component after all.
			}
		}
		for (Object child : new ArrayList<>((List<?>) call(component, "getChildren"))) {
			walk(child, layer, out, depth + 1);
		}
	}

	private static List<Text> allTexts(StringBuilder header) throws ReflectiveOperationException {
		List<Text> out = new ArrayList<>();
		List<Object> layers = layers();
		for (int i = 0; i < layers.size(); i++) {
			Object layer = layers.get(i);
			if (header != null) {
				header.append(" [layer ").append(i).append(' ').append(call(layer, "getPriority")).append(']');
			}
			walk(call(layer, "getWindow"), i, out, 0);
		}
		return out;
	}

	public static String texts() {
		try {
			StringBuilder sb = new StringBuilder("essential ui on " + QaGame.screen(Minecraft.getInstance()) + ":");
			List<Text> texts = allTexts(sb);
			for (Text t : texts) {
				sb.append(" | L").append(t.layer).append(" '").append(t.words.replace('\n', ' ')).append("' ").append(Math.round(t.left)).append(',')
					.append(Math.round(t.top)).append(' ').append(Math.round(t.right - t.left)).append('x').append(Math.round(t.bottom - t.top));
			}
			return sb.toString();
		} catch (ClassNotFoundException e) {
			return "essential ui: no Essential";
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			return "essential ui: unreadable (" + e + ")";
		}
	}

	public static String press(String words) {
		try {
			Text found = null;
			for (Text t : allTexts(null)) {
				// The top-most layer showing those words wins (a modal over the menu).
				if (t.words.toLowerCase(Locale.ROOT).equals(words.toLowerCase(Locale.ROOT)) && (found == null || t.layer >= found.layer)) {
					found = t;
				}
			}
			if (found == null) {
				return "essential press '" + words + "': nothing shows those words";
			}
			double scale = Minecraft.getInstance().getWindow().getGuiScale();
			int x = (int) Math.round((found.left + found.right) / 2.0 * scale);
			int y = (int) Math.round((found.top + found.bottom) / 2.0 * scale);
			allowClicks();
			String moved = QaOsMouse.move(x, y);
			String down = QaOsMouse.button("left", true);
			String up = QaOsMouse.button("left", false);
			return "essential press '" + words + "' at " + x + "," + y + " (layer " + found.layer + "): " + moved + "; " + down + "; " + up;
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			return "essential press '" + words + "': failed (" + e + ")";
		}
	}

	/** One of Essential's buttons (outermost element whose type names a button): its type, box (GUI units) and layer. */
	private record Part(String type, float left, float top, float right, float bottom, int layer) {
	}

	private static void walkParts(Object component, int layer, List<Part> out, int depth) throws ReflectiveOperationException {
		if (depth > 64) {
			return;
		}
		String type = component.getClass().getSimpleName();
		if (type.contains("Button") && depth > 0) {
			float left = ((Number) call(component, "getLeft")).floatValue();
			float top = ((Number) call(component, "getTop")).floatValue();
			float right = ((Number) call(component, "getRight")).floatValue();
			float bottom = ((Number) call(component, "getBottom")).floatValue();
			if (right - left >= 4 && bottom - top >= 4) {
				out.add(new Part(type, left, top, right, bottom, layer));
				return;
			}
		}
		for (Object child : new ArrayList<>((List<?>) call(component, "getChildren"))) {
			walkParts(child, layer, out, depth + 1);
		}
	}

	private static List<Part> allParts() throws ReflectiveOperationException {
		List<Part> out = new ArrayList<>();
		List<Object> layers = layers();
		for (int i = 0; i < layers.size(); i++) {
			walkParts(call(layers.get(i), "getWindow"), i, out, 0);
		}
		return out;
	}

	/**
	 * {@code call com.flintclient.qa.QaEssentialUi.parts}: Essential's buttons over the screen shown (its icon buttons carry no
	 * words), numbered, with their type and box (GUI units), for {@link #pressPart}.
	 */
	public static String parts() {
		try {
			StringBuilder sb = new StringBuilder("essential parts on " + QaGame.screen(Minecraft.getInstance()) + ":");
			List<Part> parts = allParts();
			for (int i = 0; i < parts.size(); i++) {
				Part p = parts.get(i);
				sb.append(" | #").append(i).append(" L").append(p.layer).append(' ').append(p.type).append(' ').append(Math.round(p.left)).append(',')
					.append(Math.round(p.top)).append(' ').append(Math.round(p.right - p.left)).append('x').append(Math.round(p.bottom - p.top));
			}
			return sb.toString();
		} catch (ClassNotFoundException e) {
			return "essential parts: no Essential";
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			return "essential parts: unreadable (" + e + ")";
		}
	}

	/** {@code call com.flintclient.qa.QaEssentialUi.pressPart N}: a real click (window system) on Essential's button #N ({@link #parts}). */
	public static String pressPart(int index) {
		try {
			int n = index;
			List<Part> parts = allParts();
			if (n < 0 || n >= parts.size()) {
				return "essential press #" + n + ": only " + parts.size() + " parts";
			}
			Part p = parts.get(n);
			double scale = Minecraft.getInstance().getWindow().getGuiScale();
			int x = (int) Math.round((p.left + p.right) / 2.0 * scale);
			int y = (int) Math.round((p.top + p.bottom) / 2.0 * scale);
			allowClicks();
			String moved = QaOsMouse.move(x, y);
			String down = QaOsMouse.button("left", true);
			String up = QaOsMouse.button("left", false);
			return "essential press #" + n + " " + p.type + " at " + x + "," + y + " (layer " + p.layer + "): " + moved + "; " + down + "; " + up;
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			return "essential press #" + index + ": failed (" + e + ")";
		}
	}

	/**
	 * The press is the tour's own: the QA mod drops real clicks that aren't (mixin/MouseHandlerMixin), and the window system
	 * delivers these a frame or more later (FlintQa.allowRealClicks; a line whose tour runner lacks it drops them).
	 */
	private static void allowClicks() {
		try {
			FlintQa.class.getMethod("allowRealClicks", long.class).invoke(null, 2000L);
		} catch (ReflectiveOperationException | RuntimeException e) {
			// This line's tour runner has no such window: the press is dropped as a stray click.
		}
	}

	public static String release() {
		return QaOsMouse.button("left", false);
	}
}
