package com.flintclient.qa;

import net.minecraft.client.Minecraft;

/**
 * Dev-only QA helper: turns the Flint GUI Scale module on and sets its scale to a catalog index, then refits the GUI, so a tour
 * can exercise the half-step scales (1.5, 2.5, 3.5). Flint's own classes aren't on the tour's compile path, so it reaches them
 * by reflection (as the {@code call} step does). Returns the window metrics it produced, logged by the tour, so the fractional
 * maths can be checked without a screenshot: {@code guiScaleField} is the whole scale Minecraft stores, {@code scaledWxH} the GUI
 * size recomputed to the fraction, {@code fb} the framebuffer; the effective scale is {@code fb.w / scaledW}.
 *
 * <p>Index: 0 Auto, 1 ×1, 2 ×1.5, 3 ×2, 4 ×2.5, 5 ×3, 6 ×3.5, 7 ×4, 8 ×5.
 */
public final class QaGuiScale {
	private QaGuiScale() {
	}

	public static String set(int index) throws Exception {
		Class<?> mods = Class.forName("com.flintclient.client.control.feature.Mods");
		Class<?> guiScale = Class.forName("com.flintclient.client.control.model.mods.VisualMods$GuiScale");
		Class<?> descriptor = Class.forName("com.flintclient.client.control.model.SettingDescriptor");
		String id = (String) guiScale.getField("ID").get(null);
		Object scaleSetting = guiScale.getField("SCALE").get(null);
		int modIndex = (int) mods.getMethod("index", String.class).invoke(null, id);
		Object state = mods.getMethod("state", int.class).invoke(null, modIndex);
		state.getClass().getMethod("setEnabled", boolean.class).invoke(state, Boolean.TRUE);
		state.getClass().getMethod("set", descriptor, Object.class).invoke(state, scaleSetting, Integer.valueOf(index));
		Minecraft mc = Minecraft.getInstance();
		QaGame.resizeGui(mc);
		var w = mc.getWindow();
		double effective = w.getGuiScaledWidth() > 0 ? (double) w.getWidth() / w.getGuiScaledWidth() : 0;
		return "gui_scale on idx=" + index + " guiScaleField=" + w.getGuiScale() + " scaledWxH=" + w.getGuiScaledWidth() + "x"
			+ w.getGuiScaledHeight() + " fb=" + w.getWidth() + "x" + w.getHeight() + String.format(java.util.Locale.ROOT, " effective=%.3f", effective);
	}
}
