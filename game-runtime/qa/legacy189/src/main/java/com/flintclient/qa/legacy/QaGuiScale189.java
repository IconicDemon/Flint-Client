package com.flintclient.qa.legacy;

import net.minecraft.client.Minecraft;

/**
 * Dev-only QA helper (1.8.9): turns the Flint GUI Scale module on and sets its scale to a catalog index (0 Auto, 1 x1, 2 x1.5,
 * 3 x2, 4 x2.5, 5 x3, 6 x3.5, 7 x4, 8 x5), then refits the GUI, so a tour can draw at the half-step scales. Flint's classes are
 * reached by reflection (as the call step does). Returns the GUI size it produced.
 */
public final class QaGuiScale189 {
	private QaGuiScale189() {
	}

	/** Opens Minecraft's own Options screen (over the game). */
	public static String options() {
		Minecraft mc = Minecraft.getInstance();
		mc.openScreen(new net.minecraft.client.gui.screen.menu.options.OptionsScreen(null, mc.options));
		return "options open";
	}

	public static String set(int index) throws Exception {
		Class<?> mods = Class.forName("com.flintclient.client.control.feature.Mods");
		Class<?> guiScale = Class.forName("com.flintclient.client.control.model.mods.VisualMods$GuiScale");
		Class<?> descriptor = Class.forName("com.flintclient.client.control.model.SettingDescriptor");
		String id = (String) guiScale.getField("ID").get(null);
		Object scaleSetting = guiScale.getField("SCALE").get(null);
		int modIndex = (Integer) mods.getMethod("index", String.class).invoke(null, id);
		Object state = mods.getMethod("state", int.class).invoke(null, modIndex);
		state.getClass().getMethod("setEnabled", boolean.class).invoke(state, Boolean.TRUE);
		state.getClass().getMethod("set", descriptor, Object.class).invoke(state, scaleSetting, Integer.valueOf(index));
		Minecraft mc = Minecraft.getInstance();
		java.lang.reflect.Method refit = Class.forName("com.flintclient.legacy.GuiScale189").getDeclaredMethod("refit", Minecraft.class);
		refit.setAccessible(true);
		refit.invoke(null, mc);
		net.minecraft.client.render.Window w = new net.minecraft.client.render.Window(mc);
		return "gui_scale on idx=" + index + " scaled=" + w.getScaledWidth() + "x" + w.getScaledHeight() + " units=" + w.getWidth() + "x"
			+ w.getHeight() + " fb=" + mc.width + "x" + mc.height;
	}
}
