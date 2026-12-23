package com.flintclient.client.control.rshift;

import com.flintclient.client.control.feature.tiers.TierLists;
import com.flintclient.client.control.platform.Mc263ControlPlatform;
import com.flintclient.client.control.platform.TierSearchScreen;
import net.minecraft.client.Minecraft;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsCard;
import com.flintclient.client.ui.kit.ds.DsListRow;

/** Under Tier Tagger's settings, as a kit row on the page's card surface: the player search, and fetching every tier again. */
public final class TierTaggerPanel extends Node {
	private final DsCard card;

	public TierTaggerPanel() {
		DsButton search = new DsButton("Search a player", DsButton.Kind.SECONDARY,
			() -> Minecraft.getInstance().gui.setScreen(new TierSearchScreen(Mc263ControlPlatform.currentScreen()))).size(DsButton.Size.SM);
		DsButton refresh = new DsButton("Refresh tiers", DsButton.Kind.SECONDARY, TierLists::clear).size(DsButton.Size.SM);
		DsListRow row = new DsListRow("Players", "Look a player's tiers up, or fetch everyone's again").control(new RowFactory.Inline(search, refresh));
		row.divider(false);
		card = add(new DsCard().padding(0));
		card.add(row);
	}

	@Override
	public float prefHeight(float width) {
		return card.prefHeight(width);
	}

	@Override
	protected void layout() {
		card.setBounds(x, y, w, card.prefHeight(w));
	}

	@Override
	protected void paint(Canvas c) {
		// The card draws itself: the mod page's own surface and row.
	}
}
