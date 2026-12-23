package com.flintclient.client.module.social;

import com.flintclient.client.module.social.MenuLink.Community;
import com.flintclient.client.module.social.MenuLink.Reward;
import org.jspecify.annotations.Nullable;

/**
 * What the main menu's Discord card asks of the player, from the Store's community view (no Minecraft classes, so it is tested
 * on its own). The Store can only give Discord rewards to a Discord account it knows, so a player whose Discord isn't linked is
 * asked to link it first; a linked player who isn't in Flint's server is asked to join; once in, the card is gone.
 */
public final class DiscordOffer {
	/** What the card asks for. */
	public enum Ask {
		/** Nothing: the card isn't shown. */
		NONE,
		/** Link Discord to the Minecraft account (the Store's Discord page), then join. */
		LINK,
		/** Join Flint's Discord server (its invite). */
		JOIN,
		/** Joining is under way: the Store is still checking. */
		PENDING
	}

	private DiscordOffer() {
	}

	public static Ask ask(@Nullable Community c) {
		if (!shows(c)) {
			return Ask.NONE;
		}
		if (c.pending()) {
			return Ask.PENDING;
		}
		return needsLink(c) ? Ask.LINK : Ask.JOIN;
	}

	/** The card shows: the Store lists a Discord reward for this account and the player isn't in Flint's server yet. */
	public static boolean shows(@Nullable Community c) {
		return c != null && c.discordEnabled() && !"off".equals(c.state()) && !c.discordRewards().isEmpty() && !inServer(c);
	}

	/** The Store doesn't know the player's Discord account yet and can link it (joining alone gives nothing then). */
	public static boolean needsLink(@Nullable Community c) {
		return c != null && !c.linked() && c.canLink() && !c.pending();
	}

	/** The player's Discord account is linked and in Flint's server (or its rewards already say so). */
	public static boolean inServer(@Nullable Community c) {
		return c != null && (c.linked() && c.member() || joined(c));
	}

	/** The linked Discord account is in Flint's server, and its rewards are the player's. */
	public static boolean joined(@Nullable Community c) {
		return c != null && c.member() && c.discordRewards().stream().anyMatch(Reward::unlocked);
	}
}
