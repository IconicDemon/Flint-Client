package com.flintclient.client.control.rshift;

import com.flintclient.client.control.model.ModuleDescriptor;
import com.flintclient.client.module.social.LibraryLink;
import com.flintclient.client.module.social.LibraryLink.Counts;
import com.flintclient.client.module.social.LibraryLink.Hit;
import com.flintclient.client.module.social.LibraryLink.Item;
import com.flintclient.client.module.social.LibraryLink.Part;
import com.flintclient.client.module.social.MenuArt;
import com.flintclient.client.platform.Texture;
import com.flintclient.client.render.Canvas;
import com.flintclient.client.render.TextLine;
import com.flintclient.client.ui.kit.Node;
import com.flintclient.client.ui.kit.Wrap;
import com.flintclient.client.ui.kit.ds.Ds;
import com.flintclient.client.ui.kit.ds.DsButton;
import com.flintclient.client.ui.kit.ds.DsPaint;
import com.flintclient.client.ui.kit.ds.DsTheme;
import com.flintclient.client.ui.kit.ds.DsType;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * A Library result's detail sheet ({@link LibrarySheet}, opened from its row or its manage menu), top to bottom with one
 * 16 px gap between blocks and one section style (a 1 px border on the sheet's surface):
 * <ol>
 *   <li>one header row: the 64 px picture, the name (20 px) and the author line (author, downloads) beside it;</li>
 *   <li>the summary (sentences pointing at another client or launcher left out, {@link ModText});</li>
 *   <li>the one action (Install with its progress, Undo for a removal waiting on a restart, or Remove), Turn on for a pack,
 *       Flint's own mod where Flint has one;</li>
 *   <li>"Works with Minecraft 26.4 · Fabric" in body colour (the version the app would install, from its plan);</li>
 *   <li>what installs with it, only when the plan adds something;</li>
 *   <li>when the change applies;</li>
 *   <li>Open on Modrinth (or CurseForge) and Show in folder as secondary buttons on the content's left edge.</li>
 * </ol>
 * Only what the app answers is shown: no made-up versions or pictures. Platform-free. Render thread.
 */
final class LibraryDetail extends Node {
	private static final float ICON = 36;
	private static final float PART_H = 24;
	private final LibraryPage page;
	private Hit hit;
	private final String kind;
	private final Counts counts;
	private final @Nullable LibraryLink link;
	private final String artKey;
	/** Fetches the icon; built once so painting allocates nothing. */
	private final MenuArt.@Nullable ArtFetch artFetch;
	private final String sourceName;
	// The header's name wraps (never cut); its meta line is "by X · 267.5M downloads", or, when that doesn't fit, the author
	// and the count on lines of their own (a number is never cut).
	private final Wrap name = new Wrap(DsType.TITLE, "");
	private final TextLine meta = DsType.line(DsType.BODY, "");
	private final TextLine metaBy = DsType.line(DsType.BODY, "");
	private final TextLine metaCount = DsType.line(DsType.BODY, "");
	private boolean metaSplit;
	private float nameH;
	private float headerHeight = ICON;
	private final Wrap about = new Wrap(DsType.BODY, "");
	private final DsButton main;
	private final DsButton secondary;
	private final DsButton builtInButton;
	private final DsButton openPage;
	private final DsButton folder;
	private final @Nullable ModuleDescriptor builtIn;
	private final Wrap works = new Wrap(DsType.BODY, "");
	private int worksInk = DsTheme.TEXT_3;
	private final DsButton checkAgain;
	private boolean planRefused;
	private final TextLine withTitle = DsType.line(DsType.LABEL, "Installs with it");
	private final List<TextLine[]> parts = new ArrayList<>();
	private final TextLine whenTitle = DsType.line(DsType.LABEL, "");
	private final Wrap whenText = new Wrap(DsType.BODY, "");
	private boolean planned;
	private String rootVersion = "";
	private String planProblem = "";
	private float aboutY;
	private float actionsY;
	private float worksY;
	private float withY;
	private float whenY;
	private float whenH;
	private float linksY;

	LibraryDetail(LibraryPage page, Hit hit, String kind, Counts counts, @Nullable LibraryLink link, String sourceName) {
		this.page = page;
		this.sourceName = sourceName;
		this.hit = hit;
		this.kind = kind;
		this.counts = counts;
		this.link = link;
		this.artKey = hit.icon() == null ? "" : "library/" + hit.icon();
		String iconUrl = hit.icon();
		this.artFetch = iconUrl == null || link == null ? null : ignored -> link.art(iconUrl);
		this.builtIn = "mod".equals(kind) ? LibraryPage.builtIn(hit.slug(), hit.title()) : null;
		main = add(new DsButton("Install", DsButton.Kind.PRIMARY, this::mainPressed));
		secondary = add(new DsButton("Turn on", DsButton.Kind.SECONDARY, () -> page.turnOn(kind)));
		builtInButton = add(new DsButton("Use Flint's", DsButton.Kind.SECONDARY, this::builtInPressed));
		openPage = add(new DsButton("Open on Modrinth", DsButton.Kind.SECONDARY, () -> page.openPage(this.hit, kind)).size(DsButton.Size.SM));
		folder = add(new DsButton("Show in folder", DsButton.Kind.SECONDARY, () -> LibraryPage.showFolder(kind)).size(DsButton.Size.SM));
		checkAgain = add(new DsButton("Check again", DsButton.Kind.SECONDARY, this::plan).size(DsButton.Size.SM));
		checkAgain.name("Check again");
		checkAgain.setVisible(false);
		String text = ModText.description(hit.description());
		about.set(text.isEmpty() ? "No summary from its author." : text);
		syncWorks();
		refresh();
		plan();
	}

	Hit hit() {
		return hit;
	}

	void setHit(Hit next) {
		boolean wasInstalled = hit.installed() != null;
		hit = next;
		// Removed for good (no longer in the profile): what it works with is asked now (it was skipped while installed).
		if (wasInstalled && next.installed() == null) {
			plan();
		}
		syncWorks();
		refresh();
		invalidate();
	}

	/**
	 * The works line. Installed: "Installed · Version x" (no plan is asked). Before the plan answers: "Checking what it works
	 * with…" (nothing claimed). Then "Works with Minecraft 26.4 · Fabric · Version x"; or, when this profile can't take it, the
	 * reason in the danger colour (Install off); or, only when the check itself failed, "Couldn't check…" with Check again.
	 */
	private void syncWorks() {
		String game = counts.gameVersion().isEmpty() ? "this Minecraft" : "Minecraft " + counts.gameVersion();
		String loader = "resourcepack".equals(kind) ? "" : counts.fabric() ? " · Fabric" + ("shader".equals(kind) ? " with Iris" : "") : "";
		boolean installed = hit.installed() != null;
		worksInk = DsTheme.TEXT_2;
		checkAgain.setVisible(false);
		if (installed) {
			String file = hit.installed().fileName() == null ? "" : hit.installed().fileName();
			String stem = file.endsWith(".jar") || file.endsWith(".zip") ? file.substring(0, file.length() - 4) : file;
			String version = ModText.version(stem, counts.gameVersion());
			works.set("Installed" + (version.isEmpty() ? "" : " · " + version) + " · " + game + loader);
		} else if (!planned) {
			works.set("Checking what it works with…");
			worksInk = DsTheme.TEXT_3;
		} else if (planRefused) {
			works.set(planProblem);
			worksInk = DsTheme.DANGER;
		} else if (!planProblem.isEmpty()) {
			works.set("Couldn't check what it works with. " + planProblem);
			checkAgain.setVisible(true);
		} else {
			String version = rootVersion.isEmpty() ? "" : ModText.version(rootVersion, counts.gameVersion());
			works.set("Works with " + game + loader + (version.isEmpty() ? "" : " · " + version));
		}
	}

	/**
	 * Whether the app's answer to a plan is this profile refusing the project (no build for this Minecraft, a blocker, the
	 * wrong kind) rather than the check failing (unreachable, busy, a lookup that didn't load, rate limiting). Pure.
	 */
	static boolean refusal(String why) {
		String w = why.toLowerCase(java.util.Locale.ROOT);
		return !(w.equals("unreachable") || w.equals("busy") || w.startsWith("couldn't") || w.startsWith("flint couldn't")
			|| w.startsWith("flint sent") || w.contains("rate limit") || w.contains("try again") || w.contains("timed out"));
	}

	private void plan() {
		planned = false;
		planRefused = false;
		planProblem = "";
		if (hit.installed() != null) {
			// Installed: its state comes from the profile; a plan would only say it's already there.
			planned = true;
			syncWorks();
			return;
		}
		syncWorks();
		invalidate();
		page.ask(l -> l.plan(kind, hit.id()), list -> {
			planned = true;
			parts.clear();
			for (Part p : list) {
				if (p.root()) {
					rootVersion = p.version();
				} else {
					boolean have = has(p.title());
					String v = ModText.version(p.version(), counts.gameVersion());
					parts.add(new TextLine[] {DsType.line(DsType.LABEL, p.title()), DsType.line(DsType.BODY, v),
						DsType.line(DsType.BODY, have ? "Installed" : "Added with it")});
				}
			}
			syncWorks();
			invalidate();
		}, why -> {
			planned = true;
			planRefused = refusal(why);
			planProblem = planRefused ? why : LibraryPage.words(why);
			syncWorks();
			refresh();
			invalidate();
		});
	}

	/**
	 * An install from this sheet (or its row) was refused (a library it needs isn't made for this version, say): the sheet says
	 * why in place of "Works with" and Install stays off, so the reason outlives the notice. A failed connection changes nothing.
	 */
	void installRefused(String why) {
		if (!refusal(why)) {
			return;
		}
		planned = true;
		planRefused = true;
		planProblem = why;
		syncWorks();
		refresh();
		invalidate();
	}

	private boolean has(String title) {
		String want = LibraryPage.key(title);
		for (Item item : counts.items()) {
			if (LibraryPage.key(item.title()).equals(want)) {
				return true;
			}
		}
		return false;
	}

	private String pending() {
		return hit.installed() == null ? "" : hit.installed().pending();
	}

	/** The actions for what the result is now. */
	private void refresh() {
		String doing = page.busyFor(hit.id());
		boolean installed = hit.installed() != null;
		String waits = pending();
		main.loading(doing != null);
		if (doing != null) {
			main.setLabel(doing);
			main.setKind(DsButton.Kind.PRIMARY);
			main.setDisabled(doing);
		} else if (LibraryLink.REMOVED.equals(waits)) {
			main.setLabel("Undo removal");
			main.setKind(DsButton.Kind.SECONDARY);
			main.setEnabled(true);
		} else if (installed) {
			main.setLabel("Remove");
			main.setKind(DsButton.Kind.DANGER);
			main.setEnabled(true);
		} else {
			main.setLabel("Install");
			main.setKind(DsButton.Kind.PRIMARY);
			if (planRefused) {
				main.setDisabled("Doesn't work with this profile");
			} else {
				main.setEnabled(true);
			}
		}
		// Named as it reads (screen readers, the QA tours).
		main.name(main.label());
		boolean pack = !"mod".equals(kind);
		secondary.setVisible(pack && installed && doing == null && !LibraryLink.REMOVED.equals(waits));
		secondary.setLabel("shader".equals(kind) ? "Turn on in Shaders" : "Turn on in Resource packs");
		builtInButton.setVisible(builtIn != null);
		if (builtIn != null) {
			boolean on = LibraryPage.on(builtIn);
			builtInButton.setLabel(on ? "Flint's " + builtIn.name() + " is on" : "Use Flint's " + builtIn.name());
			if (on) {
				builtInButton.setDisabled("Already on in the Flint menu");
			} else {
				builtInButton.setEnabled(true);
			}
		}
		folder.setVisible(installed);
		openPage.setLabel("Open on " + sourceName);
		name.set(hit.title());
		String count = LibraryPage.downloadsText(hit.downloads()) + " downloads";
		meta.set((hit.author().isEmpty() ? "" : "by " + hit.author() + " · ") + count);
		metaBy.set(hit.author().isEmpty() ? "" : "by " + hit.author());
		metaCount.set(count);
		if ("mod".equals(kind)) {
			whenTitle.set(LibraryLink.ADDED.equals(waits) ? "Restart needed" : LibraryLink.REMOVED.equals(waits) ? "Removed after a restart" : "Applies after a restart");
			whenText.set("Mods load when Minecraft starts. Your world and chat stay as they are until you restart.");
		} else if ("shader".equals(kind)) {
			whenTitle.set("Turn it on in Shaders");
			whenText.set("Shader packs install switched off. Pick it in Iris' Shader Packs screen to use it.");
		} else {
			whenTitle.set("Turn it on in Resource packs");
			whenText.set("Resource packs install switched off. Move it to Selected in Minecraft's Resource Packs screen.");
		}
		invalidate();
	}

	private void mainPressed() {
		String waits = pending();
		if (LibraryLink.REMOVED.equals(waits)) {
			page.keep(hit.id(), hit.installed().fileName(), hit.title(), hit.id());
		} else if (hit.installed() != null) {
			// Asked first, as in Your mods (the dialog stacks over this sheet).
			String file = hit.installed().fileName() == null ? "" : hit.installed().fileName();
			page.confirmRemove(hit.title(), kind, () -> {
				page.uninstall(hit.id(), kind, file, hit.title(), hit.id());
				refresh();
			});
		} else {
			page.install(hit, kind);
		}
		refresh();
	}

	private void builtInPressed() {
		if (builtIn != null) {
			page.useBuiltIn(builtIn);
			refresh();
		}
	}

	@Override
	public float prefHeight(float width) {
		layoutAt(width);
		return linksY + Ds.H_SM;
	}

	/**
	 * The header row for a sheet {@code width} wide: the picture, then the name (wrapped) and the meta line(s), centred on the
	 * picture, or as tall as they are.
	 */
	private float headerH(float width) {
		float tw = Math.max(40, width - ICON - Ds.S12 - Ds.H_MD - Ds.S8);
		Canvas m = measure();
		nameH = name.height(m, tw);
		metaSplit = DsPaint.width(m, meta) > tw;
		int lines = metaSplit ? (metaBy.text().isEmpty() ? 1 : 2) : 1;
		headerHeight = Math.max(ICON, nameH + Ds.S4 / 2 + lines * DsType.lineHeight(DsType.BODY));
		return headerHeight;
	}

	/** The blocks' tops for a sheet {@code width} wide (relative to the content's top), 16 px apart. */
	private void layoutAt(float width) {
		float gap = Ds.S16;
		float yy = headerH(width) + gap;
		aboutY = yy;
		yy += about.height(measure(), width) + gap;
		actionsY = yy;
		yy += Ds.H_MD + gap;
		worksY = yy;
		yy += works.height(measure(), width) + (checkAgain.visible() ? Ds.S8 + Ds.H_SM : 0) + gap;
		withY = yy;
		if (!parts.isEmpty()) {
			yy += DsType.lineHeight(DsType.LABEL) + Ds.S8 + parts.size() * PART_H + gap;
		}
		whenY = yy;
		whenH = Ds.S12 + DsType.lineHeight(DsType.LABEL) + Ds.S4 + whenText.height(measure(), width - Ds.S24) + Ds.S12;
		yy += whenH + gap;
		linksY = yy;
	}

	@Override
	protected void layout() {
		if (page.busyFor(hit.id()) == null == main.isLoading()) {
			refresh();
		}
		layoutAt(w);
		float bx = x;
		for (DsButton b : new DsButton[] {main, secondary, builtInButton}) {
			if (!b.visible()) {
				continue;
			}
			float bw = Math.min(b.prefWidth(), x + w - bx);
			b.setBounds(bx, y + actionsY, bw, Ds.H_MD);
			bx += bw + Ds.S8;
		}
		float lx = x;
		if (checkAgain.visible()) {
			checkAgain.setBounds(x, y + worksY + works.height(measure(), w) + Ds.S8, checkAgain.prefWidth(), Ds.H_SM);
		} else {
			checkAgain.setBounds(x, y, 0, 0);
		}
		openPage.setBounds(lx, y + linksY, openPage.prefWidth(), Ds.H_SM);
		lx += openPage.prefWidth() + Ds.S8;
		if (folder.visible()) {
			folder.setBounds(lx, y + linksY, folder.prefWidth(), Ds.H_SM);
		}
	}

	@Override
	protected void paint(Canvas c) {
		if ((page.busyFor(hit.id()) != null) != main.isLoading()) {
			refresh();
			invalidate();
		}
		// The header row (the sheet's close button sits at its right end).
		paintIcon(c, x, y + (headerHeight - ICON) / 2, ICON);
		float tx = x + ICON + Ds.S12;
		float tw = w - ICON - Ds.S12 - Ds.H_MD - Ds.S8;
		float mh = DsType.lineHeight(DsType.BODY);
		int lines = metaSplit && !metaBy.text().isEmpty() ? 2 : 1;
		float top = y + (headerHeight - nameH - Ds.S4 / 2 - lines * mh) / 2;
		name.paint(c, tx, top, tw, DsTheme.TEXT);
		float my = top + nameH + Ds.S4 / 2 + mh / 2;
		if (!metaSplit) {
			DsPaint.text(c, meta, tx, my, tw, DsTheme.TEXT_3);
		} else {
			if (!metaBy.text().isEmpty()) {
				DsPaint.text(c, metaBy, tx, my, tw, DsTheme.TEXT_3);
				my += mh;
			}
			DsPaint.text(c, metaCount, tx, my, tw, DsTheme.TEXT_3);
		}
		about.paint(c, x, y + aboutY, w, DsTheme.TEXT_2);
		// What it works with (see syncWorks), wrapped: never cut.
		works.paint(c, x, y + worksY, w, worksInk);
		// What installs with it: only when the plan adds something.
		if (!parts.isEmpty()) {
			float yy = y + withY;
			DsPaint.text(c, withTitle, x, yy + DsType.lineHeight(DsType.LABEL) / 2, w, DsTheme.TEXT);
			yy += DsType.lineHeight(DsType.LABEL) + Ds.S8;
			DsPaint.surface(c, x, yy, w, parts.size() * PART_H, Ds.rCard(), DsTheme.SURFACE_3, DsTheme.LINE);
			for (int i = 0; i < parts.size(); i++) {
				TextLine[] p = parts.get(i);
				float ry = yy + i * PART_H;
				if (i > 0) {
					DsPaint.divider(c, x + Ds.S12, ry, w - Ds.S24, DsTheme.LINE);
				}
				// The name whole first; then the state at the right while both fit; the version only where room is left.
				float inner = w - Ds.S24;
				float nw = DsPaint.width(c, p[0]);
				float sw = DsPaint.width(c, p[2]);
				boolean state = nw + Ds.S12 + sw <= inner;
				float room = state ? inner - sw - Ds.S12 : inner;
				DsPaint.text(c, p[0], x + Ds.S12, ry + PART_H / 2, room, DsTheme.TEXT);
				float vw = DsPaint.width(c, p[1]);
				if (vw > 0 && nw + Ds.S8 + vw <= room) {
					DsPaint.text(c, p[1], x + Ds.S12 + nw + Ds.S8, ry + PART_H / 2, vw + 1, DsTheme.TEXT_3);
				}
				if (state) {
					DsPaint.textRight(c, p[2], x + w - Ds.S12, ry + PART_H / 2, 0, DsTheme.TEXT_3);
				}
			}
		}
		// When it applies.
		float yy = y + whenY;
		DsPaint.surface(c, x, yy, w, whenH, Ds.rCard(), DsTheme.SURFACE_3, DsTheme.LINE);
		DsPaint.text(c, whenTitle, x + Ds.S12, yy + Ds.S12 + DsType.lineHeight(DsType.LABEL) / 2, w - Ds.S24, DsTheme.TEXT);
		whenText.paint(c, x + Ds.S12, yy + Ds.S12 + DsType.lineHeight(DsType.LABEL) + Ds.S4, w - Ds.S24, DsTheme.TEXT_2);
	}

	/** The picture; a flat tile while it loads; the mod glyph on it when there is none. */
	private void paintIcon(Canvas c, float ix, float iy, float size) {
		Texture texture = null;
		MenuArt.Entry entry = null;
		if (!artKey.isEmpty() && artFetch != null) {
			entry = MenuArt.art(artKey, 128, 128, artFetch);
			texture = entry.texture();
		}
		LibraryPage.paintArt(c, ix, iy, size, entry, texture);
	}
}
