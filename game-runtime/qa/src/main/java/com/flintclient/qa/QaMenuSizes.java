package com.flintclient.qa;

/**
 * QA only (the tour jar): opens Utilities › Menu sizes over the title screen shown now (either title: the New UI's or the Old
 * UI's), as the Utilities row does, for a picture of the menu behind the page. Reflection only, so the same source builds on
 * every line; meant for the 26.x lines (unobfuscated names). {@code call com.flintclient.qa.QaMenuSizes.open}
 */
public final class QaMenuSizes {
	private QaMenuSizes() {
	}

	public static String open() throws ReflectiveOperationException {
		Class<?> mcClass = Class.forName("net.minecraft.client.Minecraft");
		Object mc = mcClass.getMethod("getInstance").invoke(null);
		Object gui = mcClass.getField("gui").get(mc);
		Object title = gui.getClass().getMethod("screen").invoke(gui);
		Class<?> screen = Class.forName("net.minecraft.client.gui.screens.Screen");
		Class<?> base = Class.forName("com.flintclient.client.compat.TitleScreenBase");
		if (title == null || !base.isInstance(title)) {
			return "not on a Flint title screen: " + (title == null ? "none" : title.getClass().getName());
		}
		Object utilities = Class.forName("com.flintclient.client.ui.screen.UtilitiesScreen").getConstructor(screen).newInstance(title);
		Object sizes = Class.forName("com.flintclient.client.ui.screen.MenuSizesScreen").getConstructor(screen, base).newInstance(utilities, title);
		Class.forName("com.flintclient.client.platform.MenuHost").getMethod("show", Object.class).invoke(null, sizes);
		return "menu sizes over " + title.getClass().getSimpleName();
	}
}
