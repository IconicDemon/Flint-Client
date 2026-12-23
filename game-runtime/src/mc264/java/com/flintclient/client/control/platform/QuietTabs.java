package com.flintclient.client.control.platform;

/**
 * A tab bar's manager that picks tabs without Minecraft's button click (mixin/v264/TabManagerQuietMixin). Minecraft 26.4 gave
 * the creative inventory a tab bar ({@code TabNavigationBar}), whose manager clicks on every tab picked; only the creative
 * inventory's manager is made quiet (mixin/v264/CreativeTabsQuietMixin), every other tab bar (Create World...) still clicks.
 */
public interface QuietTabs {
	/** From now on this manager picks tabs without the click. */
	void flint$quiet();
}
