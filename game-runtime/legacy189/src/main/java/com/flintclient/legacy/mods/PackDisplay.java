package com.flintclient.legacy.mods;

import com.flintclient.client.control.hud.render.HudLooks;
import com.flintclient.legacy.mixin.UnopenedPackAccessor;
import com.flintclient.legacy.module.HudBackend;
import com.flintclient.legacy.shared.Shared;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resource.pack.ResourcePacks;
import net.minecraft.text.LiteralText;

/**
 * Pack Displayer's pack: the top selected pack of your own (1.8.9's selected list holds only your folder's packs; the last one
 * wins, so it is the top), rechecked each second, with its icon made as the Resource Packs screen makes it. When your last pack
 * goes, the overlay turns itself off and says so in chat, as the original does. The shared view draws it. The 1.8.9 backend of
 * Pack Display.
 */
public final class PackDisplay extends HudBackend {
	private static HudLooks.Pack top;
	private static Object topFrom;
	private static long topAt;
	private static boolean hadPack;

	public PackDisplay() {
		super("pack_display", "packdisplay");
	}

	/** The top pack, or null with none of your own selected. Render thread (its icon is uploaded the first time). */
	public static HudLooks.Pack top() {
		long now = System.nanoTime();
		if (topAt != 0 && now - topAt < 1_000_000_000L) {
			return top;
		}
		topAt = now;
		Minecraft mc = Minecraft.getInstance();
		List<?> selected = mc.getResourcePacks().getSelectedPacks();
		Object last = selected.isEmpty() ? null : selected.get(selected.size() - 1);
		if (last == topFrom) {
			return top;
		}
		topFrom = last;
		top = null;
		if (last != null) {
			ResourcePacks.UnopenedPack pack = (ResourcePacks.UnopenedPack) last;
			Object icon = null;
			try {
				pack.bindIcon(mc.getTextureManager());
				icon = ((UnopenedPackAccessor) pack).flint$iconLocation();
			} catch (RuntimeException e) {
				// No icon: the name alone.
			}
			top = new HudLooks.Pack(pack.getName(), pack.getName(), "", icon);
		}
		return top;
	}

	@Override
	public void tick() {
		boolean has = top() != null;
		if (!has && hadPack && enabled()) {
			setEnabled(false);
			Shared.save();
			Minecraft.getInstance().gui.getChat().addMessage(new LiteralText("[Pack Displayer] No active texture pack detected, disabling overlay."));
		}
		hadPack = has;
	}

	/** QA: a small resource pack (an orange icon) made in the packs folder and turned on at the top, as the screen's Done does. */
	public static void qaTestPack() throws java.io.IOException {
		Minecraft mc = Minecraft.getInstance();
		ResourcePacks repository = mc.getResourcePacks();
		java.io.File dir = new java.io.File(repository.getDirectory(), "Flint QA Pack");
		dir.mkdirs();
		java.nio.file.Files.write(new java.io.File(dir, "pack.mcmeta").toPath(),
			"{\"pack\":{\"pack_format\":1,\"description\":\"Flint QA\"}}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
		java.awt.image.BufferedImage icon = new java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		for (int i = 0; i < 256; i++) {
			icon.setRGB(i % 16, i / 16, (i % 16 + i / 16) % 4 == 0 ? 0xFFFFFFFF : 0xFFF26B1D);
		}
		javax.imageio.ImageIO.write(icon, "png", new java.io.File(dir, "pack.png"));
		repository.reload();
		java.util.List<ResourcePacks.UnopenedPack> selected = new java.util.ArrayList<ResourcePacks.UnopenedPack>();
		for (Object o : repository.getAvailablePacks()) {
			if (((ResourcePacks.UnopenedPack) o).getName().equals(dir.getName())) {
				selected.add((ResourcePacks.UnopenedPack) o);
			}
		}
		repository.setSelectedPacks(selected);
		mc.reloadResources();
	}

	/** QA: no packs of your own on (Pack Display then turns itself off). */
	public static void qaNoPacks() {
		Minecraft mc = Minecraft.getInstance();
		mc.getResourcePacks().setSelectedPacks(new java.util.ArrayList<ResourcePacks.UnopenedPack>());
		mc.reloadResources();
	}
}
