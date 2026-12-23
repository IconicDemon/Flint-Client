import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * Packs the emoji atlas pages from make_emoji_data.mjs's cells.txt: 32 px cells, 32 x 32 cells a page (1024 x 1024), cell i
 * on page i / 1024 at column i % 32, row (i / 32) % 32. Each picture is fitted into its cell keeping its shape (flags are wider
 * than tall), centred, area-averaged when it shrinks.
 *
 *   java PackAtlas.java <noto-emoji checkout> <cells.txt> <out folder>
 */
public final class PackAtlas {
	static final int CELL = 32;
	static final int GRID = 32;

	public static void main(String[] args) throws Exception {
		File root = new File(args[0]);
		List<String> cells = Files.readAllLines(new File(args[1]).toPath(), StandardCharsets.UTF_8);
		cells.removeIf(String::isBlank);
		File out = new File(args[2]);
		out.mkdirs();
		int perPage = GRID * GRID;
		int pages = (cells.size() + perPage - 1) / perPage;
		for (int p = 0; p < pages; p++) {
			int count = Math.min(perPage, cells.size() - p * perPage);
			int rows = (count + GRID - 1) / GRID;
			BufferedImage page = new BufferedImage(GRID * CELL, rows * CELL, BufferedImage.TYPE_INT_ARGB);
			Graphics2D g = page.createGraphics();
			for (int i = 0; i < count; i++) {
				File file = new File(root, cells.get(p * perPage + i));
				// A git symlink checked out as text (region-flags: BV.png is NO.png): its target, beside it.
				if (file.length() < 64) {
					file = new File(file.getParentFile(), Files.readString(file.toPath()).trim());
				}
				BufferedImage src = ImageIO.read(file);
				if (src == null) {
					throw new IllegalStateException("not a picture: " + file);
				}
				float s = Math.min(CELL / (float) src.getWidth(), CELL / (float) src.getHeight());
				int w = Math.max(1, Math.round(src.getWidth() * s));
				int h = Math.max(1, Math.round(src.getHeight() * s));
				Image fitted = w == src.getWidth() && h == src.getHeight() ? src : src.getScaledInstance(w, h, Image.SCALE_AREA_AVERAGING);
				int x = (i % GRID) * CELL + (CELL - w) / 2;
				int y = (i / GRID) * CELL + (CELL - h) / 2;
				g.drawImage(fitted, x, y, null);
			}
			g.dispose();
			ImageIO.write(page, "png", new File(out, "page" + p + ".png"));
		}
		System.out.println("cells " + cells.size() + ", pages " + pages);
	}
}
