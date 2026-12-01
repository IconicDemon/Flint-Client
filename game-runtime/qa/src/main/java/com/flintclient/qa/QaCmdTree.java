package com.flintclient.qa;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.CommandNode;
import net.minecraft.client.Minecraft;

/** QA: the server's command tree under one root ({@code call com.flintclient.qa.QaCmdTree.dump vexbot}), as the client got it. */
public final class QaCmdTree {
	private QaCmdTree() {
	}

	@SuppressWarnings({"unchecked", "rawtypes"})
	public static String dump(String root) {
		var conn = Minecraft.getInstance().getConnection();
		if (conn == null) {
			return "no connection";
		}
		CommandDispatcher d = (CommandDispatcher) conn.getCommands();
		CommandNode node = d.getRoot().getChild(root);
		if (node == null) {
			return "no " + root;
		}
		String[] usage = d.getAllUsage(node, conn.getSuggestionsProvider(), false);
		StringBuilder b = new StringBuilder(root + ": " + usage.length + " forms");
		for (String u : usage) {
			b.append(" | ").append(u);
		}
		return b.toString();
	}
}
