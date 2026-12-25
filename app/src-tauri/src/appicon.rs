//! Settings → Appearance → App icon: the icon Flint's window and taskbar button show, and on Windows the icon of Flint's
//! own desktop, Start menu and pinned-taskbar shortcuts.
//!
//! A choice is a style and a colour (`classic-theme`, `pixel-moss`, ...): always the real Flint mark, never an outline, drawn
//! here when it is needed, so no picture files ship for it. The colours are the launcher's themes (each from its own logo
//! colours) and Charcoal; Match theme (the default) follows the launcher's theme. Every colour has two looks, one for a dark
//! taskbar and one for a light one (Windows' "default Windows mode"; elsewhere the window's own light or dark), so the mark
//! stands out on both: on a light taskbar its core takes the deep ink the launcher's light theme gives the logo. The picker
//! (src/ui/appIcons.ts) draws its previews from the same masters and colours, in the look for the taskbar this module reports
//! (`app_icon_taskbar`); its test keeps the two equal.
//!
//! Classic in Ember is the installed icon: on a dark taskbar nothing is changed for it; on a light one only the window takes
//! the light look, and the shortcuts keep the program's own icon. Any other look is also put on Flint's shortcuts (Windows).
//! Flint's installer writes them again on every update, so the choice is put back at each start, in the background, and again
//! when Windows switches between light and dark. Only shortcuts that open this Flint program are touched, and only their
//! icon. macOS has no per-window icon: the setting isn't offered there.
//! The tray icon (Flint hidden during a game) takes the choice too. On Linux it is also written as a per-user icon-theme
//! override under the .desktop file's icon name, which the dock and task switcher show on Wayland (`linux_icon_theme`).

use crate::core::*;
use std::path::{Path, PathBuf};
use std::sync::Mutex;
use tauri::{AppHandle, Emitter, Manager};

/// The styles, in the picker's order: the brand's three faces in a colour; the mark in flat tints of one ink of the colour;
/// the mark as pixel art in a colour; the mark as tinted glass the taskbar shows through, with a crisp 1 px edge.
pub const STYLES: &[&str] = &["classic", "flat", "pixel", "glass"];

/// The colours, in the picker's order after Match theme: one per launcher theme (its id), from the theme's own logo colours
/// (src/styles/tokens.css --logo-*), then Charcoal (flint-stone grey). Each: the mark's faces (dark face, light face, core) on
/// a dark taskbar and on a light one. On a light taskbar the core takes the launcher's ink, as its light theme draws the
/// logo, and Moss goes a step deeper, where its own green would be faint; Charcoal's stone is a step lighter on a dark
/// taskbar, where the darker stone sinks into it, and its core turns from white to ink on a light one; Bloodstone's light face is
/// a step lighter than its theme's (#bc4148), whose two reds are too close to read as two faces at icon sizes. Kept equal to
/// src/ui/appIcons.ts `APP_ICON_COLOURS`.
pub const COLOURS: &[Colour] = &[
    ("ember", [0xb45309, 0xd97706, 0xfef3e2], [0xb45309, 0xd97706, 0x2a211c]),
    ("icecream", [0xc95d6e, 0xe37c8e, 0xfbf6ee], [0xc95d6e, 0xe37c8e, 0x2a211c]),
    ("moss", [0x34a47d, 0x5cc9a0, 0xe6f1ec], [0x267a5c, 0x34a47d, 0x2a211c]),
    ("bloodstone", [0xa22d36, 0xcf5a60, 0xf3e8e7], [0xa22d36, 0xcf5a60, 0x2a211c]),
    ("raspberry", [0xc1618f, 0xe983b2, 0xf5ebef], [0xc1618f, 0xdc74a4, 0x2a211c]),
    ("dusk", [0x8569ab, 0xa98bd2, 0xede9f4], [0x8569ab, 0xa98bd2, 0x2a211c]),
    ("aurora", [0x6675cb, 0x8698f3, 0xe8eaf8], [0x6675cb, 0x8698f3, 0x2a211c]),
    ("charcoal", [0x857d76, 0xa39b94, 0xf3ede5], [0x6b645e, 0x8f8780, 0x1c1714]),
];

/// A colour: id, faces on a dark taskbar, faces on a light one.
pub type Colour = (&'static str, [u32; 3], [u32; 3]);

/// Match theme: the colour of the launcher's theme (`classic-theme`, ...).
pub const MATCH: &str = "theme";

/// Flat: one ink of each colour, its three faces three flat tints of it (dark face, light face, core). On a dark taskbar the
/// ink is the colour's light face a third of the way to white, the faces it deepened by 34 % and 12 % and itself; on a light
/// one the faces are the colour's dark face, it 28 % toward white and it 55 % toward black. Charcoal is the earlier Mono
/// (white tints on a dark taskbar, ink on a light one), which old Mono ids now name. Kept equal to src/ui/appIcons.ts
/// `APP_ICON_FLAT`.
pub const FLAT: &[Colour] = &[
    ("ember", [0x986e3d, 0xca9352, 0xe6a75d], [0xb45309, 0xc9834e, 0x512504]),
    ("icecream", [0x9c7078, 0xd196a0, 0xedaab6], [0xc95d6e, 0xd88a97, 0x5a2a31]),
    ("moss", [0x62917f, 0x83c2aa, 0x95dcc1], [0x267a5c, 0x639f8a, 0x113729]),
    ("bloodstone", [0x8b575a, 0xba7478, 0xd38488], [0xa22d36, 0xbc686e, 0x491418]),
    ("raspberry", [0x9f7387, 0xd499b4, 0xf1aecd], [0xc1618f, 0xd28dae, 0x572c40]),
    ("dusk", [0x837795, 0xaf9ec7, 0xc7b4e2], [0x8569ab, 0xa793c3, 0x3c2f4d]),
    ("aurora", [0x747ca3, 0x9ba5d9, 0xb0bcf7], [0x6675cb, 0x919cda, 0x2e355b]),
    ("charcoal", [0xa8a29c, 0xe6e1dc, 0xffffff], [0x5c534d, 0x857d76, 0x1c1714]),
];

/// What earlier builds' Mono ids (one ink, no colour) are now: Flat in Charcoal, the same look.
const OLD_MONO: &str = "flat-charcoal";

/// The faces an icon is drawn in (dark face, light face, core), and whether for a light taskbar (Glass's opacities and edge
/// differ there). Plain faces are a dark taskbar's.
#[derive(Clone, Copy, PartialEq, Eq, Hash, Debug)]
pub struct Paint {
    pub faces: [u32; 3],
    pub light: bool,
}

impl From<[u32; 3]> for Paint {
    fn from(faces: [u32; 3]) -> Self {
        Paint { faces, light: false }
    }
}

/// `a` mixed `t` of the way toward `b`, each channel rounded (src/ui/appIcons.ts `mixHex`).
fn mix(a: u32, b: u32, t: f64) -> u32 {
    [16, 8, 0].into_iter().fold(0, |out, shift| {
        let (x, y) = ((a >> shift & 255) as f64, (b >> shift & 255) as f64);
        out | ((x + (y - x) * t).round() as u32) << shift
    })
}

/// `colour` at `alpha` (0–255) over `bar`, each channel rounded (src/ui/appIcons.ts `overHex`).
#[cfg(test)]
fn over(colour: u32, alpha: u32, bar: u32) -> u32 {
    [16, 8, 0].into_iter().fold(0, |out, shift| {
        let (c, b) = ((colour >> shift & 255) as f64, (bar >> shift & 255) as f64);
        out | (((c * alpha as f64 + b * (255 - alpha) as f64) / 255.0).round() as u32) << shift
    })
}

/// Glass (src/ui/appIcons.ts `glassLook`): the faces as tints that let the taskbar through, each face's opacity (0–255), and
/// the edge's colour, exactly as in the owner-approved sample: the cap see-through, the core near-solid, and a crisp 1 px light
/// edge (Classic's light face toward white, solid) down the top facets. On a dark taskbar the dark face shows at 60 % (153), the
/// light face 15 % toward white at 78 % (199), the cream core at 90 % (230), the edge 75 % toward white; on a light taskbar the
/// colour's own faces show bright at 74 % and 84 % (189, 214) over the near-solid dark core at 92 % (235), the edge 60 % toward
/// white. No glow, bloom or blur.
pub fn glass(paint: Paint) -> ([u32; 3], [u32; 3], u32) {
    let f = paint.faces;
    if paint.light {
        return (f, [189, 214, 235], mix(f[1], 0xffffff, 0.6));
    }
    ([f[0], mix(f[1], 0xffffff, 0.15), f[2]], [153, 199, 230], mix(f[1], 0xffffff, 0.75))
}

/// The rows of a master that get Glass's edge: from the point to the first widest row, those whose light face ends the row at
/// least 3 cells wide, so the edge never takes the light face over (src/ui/appIcons.ts `glassEdgeRows`). None at 16 px, where
/// that leaves a short dash, not an edge.
fn master_edge_rows(grid: &[&str]) -> Vec<usize> {
    if grid.len() <= 16 {
        return Vec::new();
    }
    let widths: Vec<usize> = grid.iter().map(|line| line.bytes().filter(|&b| b != b'.').count()).collect();
    let widest = widths.iter().copied().max().unwrap_or(0);
    let wing = widths.iter().position(|&w| w == widest).unwrap_or(0);
    (0..=wing)
        .filter(|&r| {
            let line = grid[r].trim_end_matches('.');
            line.bytes().rev().take_while(|&b| b == b'l').count() >= 3
        })
        .collect()
}

pub const DEFAULT: &str = "classic-theme";

/// The mark drawn by hand on the pixel grid at 16, 20 and 24 px tall (9, 11 and 13 wide): a 1 px point, even two-row steps
/// down the cap, the light face right of the ridge, the core's point on its own axis (a cell left of the cap's). `d` the
/// dark face, `l` the light face, `c` the core. Pixel draws them at whole multiples at every size (32 px is 16 px twice);
/// Classic, Flat and Glass draw them at exactly their own sizes, where the brand's shapes scaled down would blur the faces
/// together. Kept equal to src/ui/appIcons.ts `MASTERS`.
pub const MASTERS: [&[&str]; 3] = [
    &[
        "....l....",
        "...dll...",
        "...dll...",
        "..ddlll..",
        "..ddlll..",
        ".dddllll.",
        ".ddccdll.",
        "dddccdddl",
        ".dccccdd.",
        "..ccccc..",
        "..ccccc..",
        "..cccc...",
        "..cccc...",
        "...cc....",
        "...cc....",
        "...c.....",
    ],
    &[
        ".....l.....",
        "....dll....",
        "....dll....",
        "...ddlll...",
        "...ddlll...",
        "..dddllll..",
        "..dddllll..",
        ".dddddllll.",
        ".dddccddll.",
        "dddccccdddl",
        ".ddccccddd.",
        "..ccccccd..",
        "..ccccccc..",
        "..ccccccc..",
        "..cccccc...",
        "...cccc....",
        "...cccc....",
        "....cc.....",
        "....cc.....",
        "....c......",
    ],
    &[
        "......l......",
        ".....dll.....",
        ".....dll.....",
        "....ddlll....",
        "....ddlll....",
        "...dddllll...",
        "...dddllll...",
        "..ddddlllll..",
        "..ddddlllll..",
        ".ddddccdllll.",
        ".dddcccdddll.",
        "ddddccccddddl",
        ".ddccccccddd.",
        "..dcccccccd..",
        "..ccccccccc..",
        "..ccccccccc..",
        "...ccccccc...",
        "...ccccccc...",
        "...cccccc....",
        "....cccc.....",
        "....cccc.....",
        "....ccc......",
        ".....cc......",
        ".....c.......",
    ],
];

/// Pixel's own marks, 8, 12 and 16 cells tall (5, 7 and 9 wide), each derived from the brand's vector (src/ui/pixelMark.ts):
/// the outline the evenly stepped diamond closest to the mark's (a one-cell point, widening a cell a side every one or two
/// rows, narrowing likewise to a one-cell tip), each cell the face that covers most of it. Kept equal to src/ui/appIcons.ts
/// `PIXEL_MASTERS`.
pub const PIXEL_MASTERS: [&[&str]; 3] = [
    &["..l..", ".dll.", ".dll.", "ddcdl", "dcccd", ".ccc.", ".ccc.", "..c.."],
    &["...l...", "..dll..", "..dll..", ".dddll.", ".dddll.", "ddccddd", "ddcccdd", ".ccccc.", ".ccccc.", "..ccc..", "..ccc..", "...c..."],
    &[
        "....l....", "...dll...", "...dll...", "..ddlll..", "..ddlll..", ".ddddlll.", ".ddccdll.", "dddccdddd", "ddccccddd",
        ".ccccccd.", ".ccccccc.", "..ccccc..", "..ccccc..", "...ccc...", "...ccc...", "....c....",
    ],
];

/// Classic's footprint at `size` px, width and height: its master's where it has one (plus a column: Pixel's marks are an odd
/// number of 2 px cells wide), else the shapes' at 92 % of the height.
pub fn classic_box(size: u32) -> (u32, u32) {
    match MASTERS.iter().find(|grid| grid.len() as u32 == size) {
        Some(grid) => (grid[0].len() as u32 + 1, size),
        None => (size * 236 * 212 / (256 * 370), size * 236 / 256),
    }
}

/// The master `style` draws at `size` px, and the pixels a cell takes. Pixel: of its marks at every whole cell of at least
/// 2 px that fits the icon, the most detailed one whose height is within a tenth (2 px at least) of Classic's at that size,
/// else the closest, so Pixel fills the same box as Classic (the smallest at 1 px where none fits). Classic, Flat and Glass:
/// a master only at its own size (None: the shapes). Kept equal to src/ui/appIcons.ts `appIconMaster`.
pub fn master(style: &str, size: u32) -> Option<(&'static [&'static str], u32)> {
    type Fit = (&'static [&'static str], u32);
    if style == "pixel" {
        let height = classic_box(size).1 as i64;
        let near = (height as f64 / 10.0).max(2.0);
        let off = |(grid, cell): Fit| (grid.len() as i64 * cell as i64 - height).abs();
        let better = |f: Fit, than: Fit| {
            let (a, b) = (off(f) as f64 <= near, off(than) as f64 <= near);
            if a != b {
                return a;
            }
            if a && f.0.len() != than.0.len() {
                return f.0.len() > than.0.len();
            }
            off(f) < off(than) || (off(f) == off(than) && f.0.len() > than.0.len())
        };
        let mut best: Option<Fit> = None;
        for grid in PIXEL_MASTERS {
            let mut cell = 2;
            while grid.len() as u32 * cell <= size && grid[0].len() as u32 * cell <= size {
                if best.is_none_or(|b| better((grid, cell), b)) {
                    best = Some((grid, cell));
                }
                cell += 1;
            }
        }
        return Some(best.unwrap_or((PIXEL_MASTERS[0], 1)));
    }
    MASTERS.into_iter().find(|grid| grid.len() as u32 == size).map(|grid| (grid, 1))
}

/// Ids saved by earlier 1.0.9 builds, and what they are now: the first picker's whole ids, then the second's colour names.
const OLD_IDS: &[(&str, &str)] = &[
    ("flint", DEFAULT),
    ("raspberry", "classic-raspberry"),
    ("blueberry", "classic-aurora"),
    ("midnight", "classic-charcoal"),
    ("snow", "classic-icecream"),
];
const OLD_COLOURS: &[(&str, &str)] =
    &[("orange", "ember"), ("mint", "moss"), ("cherry", "bloodstone"), ("cream", "icecream"), ("blueberry", "aurora"), ("passionfruit", "dusk")];

/// The style and colour `id` names (an older id as what it is now); None for the colour: Match theme.
fn parse(id: &str) -> Option<(&'static str, Option<&'static Colour>)> {
    let id = OLD_IDS.iter().find(|(old, _)| *old == id).map_or(id, |(_, now)| *now);
    // Earlier builds' Mono took no colour, whatever its id named: it is Flat in Charcoal now.
    let id = if id.starts_with("mono-") { OLD_MONO } else { id };
    let (style, colour) = id.split_once('-')?;
    let style = *STYLES.iter().find(|s| **s == style)?;
    let colour = OLD_COLOURS.iter().find(|(old, _)| *old == colour).map_or(colour, |(_, now)| *now);
    if colour == MATCH {
        return Some((style, None));
    }
    Some((style, Some(COLOURS.iter().find(|c| c.0 == colour)?)))
}

/// The saved choice (an older id as what it is now), or the default for a missing or unknown one.
pub fn chosen(settings: &serde_json::Value) -> String {
    settings["appIcon"]
        .as_str()
        .and_then(parse)
        .map_or_else(|| DEFAULT.to_string(), |(style, colour)| format!("{style}-{}", colour.map_or(MATCH, |c| c.0)))
}

/// A launcher theme's colour; Ember's for one it doesn't know.
fn theme_colour(theme: &str) -> &'static Colour {
    COLOURS.iter().find(|c| c.0 == theme && c.0 != "charcoal").unwrap_or(&COLOURS[0])
}

/// `id`'s style and colour, Match theme taking `theme`'s.
fn resolve(id: &str, theme: &str) -> CmdResult<(&'static str, &'static Colour)> {
    let (style, colour) = parse(id).ok_or_else(|| format!("Unknown app icon: {id}"))?;
    Ok((style, colour.unwrap_or_else(|| theme_colour(theme))))
}

/// The installed icon is Classic in Ember (its dark-taskbar look).
fn installed(style: &str, colour: &Colour) -> bool {
    style == "classic" && colour.0 == "ember"
}

/// A style's faces (dark face, light face, core) in a colour, on a light or a dark taskbar.
pub fn faces(style: &str, colour: &Colour, light: bool) -> Paint {
    let colour = match style {
        "flat" => FLAT.iter().find(|c| c.0 == colour.0).unwrap_or(&FLAT[FLAT.len() - 1]),
        _ => colour,
    };
    Paint { faces: if light { colour.2 } else { colour.1 }, light }
}

// ---------- drawing ----------

/// The mark's faces on the brand's 512-unit canvas (src/ui/Logo.tsx), painted in this order: the dark face, the light face
/// over it, the core over both.
const FACES: [&[(f32, f32)]; 3] = [
    &[(256.0, 60.0), (351.0, 228.0), (256.0, 312.0), (161.0, 228.0)],
    &[(256.0, 60.0), (351.0, 228.0), (256.0, 186.0)],
    &[(239.0, 172.0), (318.0, 284.0), (239.0, 410.0), (194.0, 284.0)],
];

fn inside(poly: &[(f32, f32)], x: f32, y: f32) -> bool {
    let mut odd = false;
    let mut j = poly.len() - 1;
    for i in 0..poly.len() {
        let ((xi, yi), (xj, yj)) = (poly[i], poly[j]);
        if (yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi {
            odd = !odd;
        }
        j = i;
    }
    odd
}

/// The icon `size` px square in `style` with these faces (dark, light, core): straight RGBA, transparent around the mark.
/// A hand-drawn master where `master` gives one, crisp and centred; otherwise the brand's shapes at 92 % of the height like
/// the installed icon, their edges smoothed. Glass: each face at its opacity, then the 1 px edge on whole pixels down the
/// outline's right side from the point to the widest row (on the faces' own coverage).
pub fn draw(style: &str, faces: impl Into<Paint>, size: u32) -> Vec<u8> {
    let (paint, opacity, edge) = match style {
        "glass" => {
            let (faces, opacity, edge) = glass(faces.into());
            (faces, opacity, Some(edge))
        }
        _ => (faces.into().faces, [255; 3], None),
    };
    let mut out = vec![0u8; (size * size * 4) as usize];
    let mut cover = vec![0u8; (size * size) as usize];
    let mut put = |x: u32, y: u32, rgb: u32, alpha: u32, covered: u32| {
        let at = ((y * size + x) * 4) as usize;
        out[at..at + 4].copy_from_slice(&[(rgb >> 16) as u8, (rgb >> 8) as u8, rgb as u8, alpha as u8]);
        cover[(y * size + x) as usize] = covered as u8;
    };
    if let Some((grid, cell)) = master(style, size) {
        let (w, h) = (grid[0].len() as u32 * cell, grid.len() as u32 * cell);
        let (ox, oy) = (size.saturating_sub(w) / 2, size.saturating_sub(h) / 2);
        for (row, line) in grid.iter().enumerate() {
            for (col, kind) in line.bytes().enumerate() {
                let face = match kind {
                    b'd' => 0,
                    b'l' => 1,
                    b'c' => 2,
                    _ => continue,
                };
                for dy in 0..cell {
                    for dx in 0..cell {
                        let (x, y) = (ox + col as u32 * cell + dx, oy + row as u32 * cell + dy);
                        if x < size && y < size {
                            put(x, y, paint[face], opacity[face], 255);
                        }
                    }
                }
            }
        }
        if let Some(edge) = edge {
            for r in master_edge_rows(grid) {
                let x = ox + grid[r].trim_end_matches('.').len() as u32 * cell - 1;
                for dy in 0..cell {
                    let y = oy + r as u32 * cell + dy;
                    if x < size && y < size {
                        let at = ((y * size + x) * 4) as usize;
                        out[at..at + 4].copy_from_slice(&[(edge >> 16) as u8, (edge >> 8) as u8, edge as u8, 255]);
                    }
                }
            }
        }
        return out;
    }
    // The brand canvas 150,50 212 × 370 (Logo.tsx's viewBox), 236/256 of the square tall, centred.
    let s = size as f32;
    let h = s * 236.0 / 256.0;
    let w = h * 212.0 / 370.0;
    let (x0, y0) = ((s - w) / 2.0, (s - h) / 2.0);
    let n: u32 = if size >= 128 { 4 } else { 6 };
    for py in 0..size {
        for px in 0..size {
            let (mut r, mut g, mut b, mut hits, mut seen) = (0u32, 0u32, 0u32, 0u32, 0u32);
            for sy in 0..n {
                for sx in 0..n {
                    let x = 150.0 + (px as f32 + (sx as f32 + 0.5) / n as f32 - x0) / w * 212.0;
                    let y = 50.0 + (py as f32 + (sy as f32 + 0.5) / n as f32 - y0) / h * 370.0;
                    if let Some(face) = (0..3).rev().find(|&f| inside(FACES[f], x, y)) {
                        let c = paint[face];
                        r += c >> 16 & 255;
                        g += c >> 8 & 255;
                        b += c & 255;
                        hits += 1;
                        seen += opacity[face];
                    }
                }
            }
            if let Some(div) = std::num::NonZeroU32::new(hits) {
                let rgb = (r / div) << 16 | (g / div) << 8 | (b / div);
                put(px, py, rgb, (seen + n * n / 2) / (n * n), (hits * 255 + n * n / 2) / (n * n));
            }
        }
    }
    glass_edge(out, &cover, size, edge)
}

/// Glass's edge: on each row from the top to the first widest one (counting pixels at least half covered), the rightmost
/// such pixel in `edge`, opaque. Other styles' pictures pass through.
fn glass_edge(mut out: Vec<u8>, cover: &[u8], size: u32, edge: Option<u32>) -> Vec<u8> {
    let Some(edge) = edge else { return out };
    let size = size as usize;
    let (mut wide, mut wing) = (0, 0);
    for (y, row) in cover.chunks_exact(size).enumerate() {
        let n = row.iter().filter(|&&c| c >= 128).count();
        if n > wide {
            (wide, wing) = (n, y);
        }
    }
    for (y, row) in cover.chunks_exact(size).enumerate().take(wing + 1) {
        if let Some(x) = row.iter().rposition(|&c| c >= 128) {
            let at = (y * size + x) * 4;
            out[at..at + 4].copy_from_slice(&[(edge >> 16) as u8, (edge >> 8) as u8, edge as u8, 255]);
        }
    }
    out
}

/// The sizes a Windows icon carries: the title bar's and Explorer's (16, 20, 32, 40, 48, 64…) and the taskbar's, 24 px at
/// each scaling (24, 30, 36, 42, 48), so no size is ever scaled from another.
#[cfg_attr(not(windows), allow(dead_code))] // Windows only: macOS and Linux get the window icon straight from `draw`.
const ICO_SIZES: [u32; 17] = [16, 20, 24, 28, 30, 32, 36, 40, 42, 48, 54, 60, 64, 72, 96, 128, 256];

/// The size Windows 11's taskbar draws a window's icon at: 24 px at 100 %, 30 at 125 %, 36 at 150 %…
fn taskbar_size(dpi: u32) -> u32 {
    (24 * dpi + 48) / 96
}

fn png(rgba: &[u8], size: u32) -> CmdResult<Vec<u8>> {
    let mut out = Vec::new();
    let mut encoder = png::Encoder::new(&mut out, size, size);
    encoder.set_color(png::ColorType::Rgba);
    encoder.set_depth(png::BitDepth::Eight);
    let mut writer = encoder.write_header().map_err(|e| format!("Couldn't draw the icon: {e}"))?;
    writer.write_image_data(rgba).map_err(|e| format!("Couldn't draw the icon: {e}"))?;
    writer.finish().map_err(|e| format!("Couldn't draw the icon: {e}"))?;
    Ok(out)
}

/// An uncompressed 32-bit icon image (what every icon reader takes, as Microsoft's guidance asks below 256 px): the header
/// with the height doubled for the mask, BGRA rows bottom up, then the 1-bit mask (set where the icon is clear), each mask
/// row padded to 4 bytes.
#[cfg_attr(not(windows), allow(dead_code))]
fn dib(rgba: &[u8], size: u32) -> Vec<u8> {
    let stride = size.div_ceil(32) * 4;
    let mut out = Vec::with_capacity((40 + size * size * 4 + stride * size) as usize);
    for value in [40u32, size, size * 2] {
        out.extend_from_slice(&value.to_le_bytes());
    }
    out.extend_from_slice(&1u16.to_le_bytes());
    out.extend_from_slice(&32u16.to_le_bytes());
    for value in [0u32, size * size * 4 + stride * size, 0, 0, 0, 0] {
        out.extend_from_slice(&value.to_le_bytes());
    }
    for y in (0..size).rev() {
        for p in rgba[(y * size * 4) as usize..][..(size * 4) as usize].as_chunks::<4>().0 {
            out.extend_from_slice(&[p[2], p[1], p[0], p[3]]);
        }
    }
    for y in (0..size).rev() {
        let mut row = vec![0u8; stride as usize];
        for x in 0..size {
            if rgba[((y * size + x) * 4 + 3) as usize] == 0 {
                row[(x / 8) as usize] |= 0x80 >> (x % 8);
            }
        }
        out.extend_from_slice(&row);
    }
    out
}

/// A Windows .ico of `style` with these faces, smallest first: uncompressed images to 48 px (so the shell, shortcuts and
/// older icon readers all draw the small sizes exactly), PNG above.
#[cfg_attr(not(windows), allow(dead_code))]
pub fn windows_icon(style: &str, faces: impl Into<Paint>) -> CmdResult<Vec<u8>> {
    let faces: Paint = faces.into();
    let images = ICO_SIZES
        .iter()
        .map(|&size| {
            let rgba = draw(style, faces, size);
            if size <= 48 { Ok(dib(&rgba, size)) } else { png(&rgba, size) }
        })
        .collect::<CmdResult<Vec<_>>>()?;
    let mut out = Vec::new();
    out.extend_from_slice(&[0, 0, 1, 0]);
    out.extend_from_slice(&(images.len() as u16).to_le_bytes());
    let mut offset = 6 + 16 * images.len() as u32;
    for (&size, data) in ICO_SIZES.iter().zip(&images) {
        let side = if size >= 256 { 0 } else { size as u8 };
        out.extend_from_slice(&[side, side, 0, 0]);
        out.extend_from_slice(&1u16.to_le_bytes());
        out.extend_from_slice(&32u16.to_le_bytes());
        out.extend_from_slice(&(data.len() as u32).to_le_bytes());
        out.extend_from_slice(&offset.to_le_bytes());
        offset += data.len() as u32;
    }
    for data in images {
        out.extend_from_slice(&data);
    }
    Ok(out)
}

// ---------- applying ----------

/// QA only: `FLINT_QA_TASKBAR=light` or `dark` stands in for the taskbar's mode, so the light look can be checked without
/// touching the computer's own settings. Development and measurement builds only; a release build never reads it.
fn forced_mode() -> Option<bool> {
    if !crate::channel::dev_overrides_allowed() {
        return None;
    }
    forced_from(std::env::var("FLINT_QA_TASKBAR").ok().as_deref())
}

fn forced_from(value: Option<&str>) -> Option<bool> {
    match value {
        Some("light") => Some(true),
        Some("dark") => Some(false),
        _ => None,
    }
}

/// Windows' default mode (the taskbar's and Start's): `Some(true)` when light; None when Windows doesn't say.
#[cfg(windows)]
fn registry_mode() -> Option<bool> {
    windows_registry::CURRENT_USER
        .open(r"Software\Microsoft\Windows\CurrentVersion\Themes\Personalize")
        .and_then(|key| key.get_u32("SystemUsesLightTheme"))
        .ok()
        .map(|light| light != 0)
}

/// The taskbar's mode as the app reads it: the QA stand-in, else Windows' default mode (dark when it doesn't say).
#[cfg(windows)]
fn windows_mode() -> Option<bool> {
    forced_mode().or_else(registry_mode)
}

/// Whether the taskbar is light: Windows' default mode (the taskbar's and Start's); elsewhere the window's own theme.
fn light_taskbar(app: &AppHandle) -> bool {
    #[cfg(windows)]
    {
        let _ = app;
        windows_mode().unwrap_or(false)
    }
    #[cfg(not(windows))]
    {
        forced_mode().unwrap_or_else(|| {
            app.get_webview_window("main").and_then(|w| w.theme().ok()).is_some_and(|theme| theme == tauri::Theme::Light)
        })
    }
}

/// Windows switching light and dark while Flint is open. Windows tells every window with WM_SETTINGCHANGE and
/// "ImmersiveColorSet"; the taskbar's mode can change without the apps' one (Custom mode), so the window's own theme event
/// isn't enough. The watcher reads the mode again on that message only, through `read` (the registry in the app, a stand-in in
/// tests), and calls `changed` when it differs from the last one it saw.
#[cfg(windows)]
pub(crate) mod mode_watch {
    use std::sync::atomic::{AtomicBool, Ordering};
    use std::sync::Mutex;
    use windows_sys::Win32::Foundation::{HWND, LPARAM, LRESULT, WPARAM};
    use windows_sys::Win32::UI::Shell::{DefSubclassProc, RemoveWindowSubclass, SetWindowSubclass};
    use windows_sys::Win32::UI::WindowsAndMessaging::{WM_NCDESTROY, WM_SETTINGCHANGE};

    const ID: usize = 0x464c_4943;

    pub struct Watch {
        pub read: Box<dyn Fn() -> Option<bool> + Send + Sync>,
        pub last: Mutex<Option<bool>>,
        pub changed: Box<dyn Fn(bool) + Send + Sync>,
        /// Set once the subclass is removed (the window's WM_NCDESTROY).
        pub removed: AtomicBool,
    }

    impl Watch {
        /// A WM_SETTINGCHANGE: when it is the colour mode's, the mode is read again and a change reported once.
        pub fn setting_changed(&self, area: Option<&str>) {
            if area != Some("ImmersiveColorSet") {
                return;
            }
            let Some(light) = (self.read)() else { return };
            let mut last = self.last.lock().unwrap_or_else(|e| e.into_inner());
            if *last != Some(light) {
                *last = Some(light);
                drop(last);
                (self.changed)(light);
            }
        }
    }

    /// The setting a WM_SETTINGCHANGE names: lParam is a NUL-terminated wide string or 0.
    ///
    /// # Safety
    /// `lparam` is 0 or points at a NUL-terminated UTF-16 string, as WM_SETTINGCHANGE promises.
    unsafe fn area(lparam: LPARAM) -> Option<String> {
        if lparam == 0 {
            return None;
        }
        let text = lparam as *const u16;
        // SAFETY: the caller's promise; names are short, so reading stops at 256 units even without a NUL.
        let len = (0..256).take_while(|&i| unsafe { *text.add(i) } != 0).count();
        Some(String::from_utf16_lossy(unsafe { std::slice::from_raw_parts(text, len) }))
    }

    unsafe extern "system" fn on_message(hwnd: HWND, msg: u32, wparam: WPARAM, lparam: LPARAM, _id: usize, data: usize) -> LRESULT {
        // SAFETY: `data` is the leaked Watch `install` gave.
        let watch = unsafe { &*(data as *const Watch) };
        // A panic must not unwind into Windows (that aborts): the message is passed on either way.
        let _ = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
            if msg == WM_SETTINGCHANGE {
                // SAFETY: WM_SETTINGCHANGE's lParam is as `area` needs.
                watch.setting_changed(unsafe { area(lparam) }.as_deref());
            } else if msg == WM_NCDESTROY {
                // SAFETY: removing this subclass from its own window, on the window's thread.
                let done = unsafe { RemoveWindowSubclass(hwnd, Some(on_message), ID) } != 0;
                watch.removed.store(done, Ordering::SeqCst);
            }
        }));
        // SAFETY: passing the message on to the window's own handler.
        unsafe { DefSubclassProc(hwnd, msg, wparam, lparam) }
    }

    /// Watches `hwnd` (from its own thread) until it is destroyed. The Watch is kept for the rest of the process (returned for
    /// tests), so `data` never dangles.
    pub fn install(hwnd: HWND, watch: Watch) -> Option<&'static Watch> {
        let watch: &'static Watch = Box::leak(Box::new(watch));
        // SAFETY: a subclass on a live window of this thread; `watch` lives for the rest of the process.
        (unsafe { SetWindowSubclass(hwnd, Some(on_message), ID, watch as *const Watch as usize) } != 0).then_some(watch)
    }
}

/// Where a look's Windows icon is kept for the window and the shortcuts: one file per style, colour, look and picture (a hash
/// of the .ico itself), so a new recipe never reuses an old file's name and Explorer's icon cache never shows an old picture.
#[cfg_attr(not(windows), allow(dead_code))]
fn icon_file(root: &Path, style: &str, colour: &Colour, light: bool, ico: &[u8]) -> PathBuf {
    // FNV-1a: stable across builds and platforms (the std hasher is not).
    let hash = ico.iter().fold(0x811c_9dc5u32, |h, &b| (h ^ u32::from(b)).wrapping_mul(0x0100_0193));
    root.join("app-icons").join(format!("{}{hash:08x}.ico", look_name(style, colour, light)))
}

/// The start of a look's icon file name ("pixel-moss-dark-"), whatever the picture's hash.
#[cfg_attr(not(windows), allow(dead_code))]
fn look_name(style: &str, colour: &Colour, light: bool) -> String {
    format!("{style}-{}-{}-", colour.0, if light { "light" } else { "dark" })
}

/// A look's icon for this taskbar, written to the data folder (when it isn't there already); its path.
#[cfg_attr(not(windows), allow(dead_code))]
fn icon_on_disk(root: &Path, style: &str, colour: &Colour, light: bool) -> CmdResult<PathBuf> {
    let ico = windows_icon(style, faces(style, colour, light))?;
    let file = icon_file(root, style, colour, light, &ico);
    if std::fs::read(&file).ok().as_deref() != Some(ico.as_slice()) {
        write_whole(&file, &ico).map_err(|e| format!("Couldn't save the icon: {e}"))?;
    }
    Ok(file)
}

/// Writes `bytes` to `file` whole or not at all: into a temporary file beside it, then renamed over it, so Explorer, Windows'
/// icon loader or the desktop never read half a picture.
#[cfg_attr(not(any(windows, target_os = "linux")), allow(dead_code))]
fn write_whole(file: &Path, bytes: &[u8]) -> std::io::Result<()> {
    std::fs::create_dir_all(file.parent().unwrap_or(Path::new(".")))?;
    // Unique per write: two writers of one file (in this process or another) never share a temporary file.
    static WRITES: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(0);
    let mut name = file.file_name().unwrap_or_default().to_os_string();
    name.push(format!(".{}-{}.tmp", std::process::id(), WRITES.fetch_add(1, std::sync::atomic::Ordering::Relaxed)));
    let temp = file.with_file_name(name);
    std::fs::write(&temp, bytes)?;
    std::fs::rename(&temp, file).inspect_err(|_| {
        let _ = std::fs::remove_file(&temp);
    })
}

/// How many older icon files app-icons/ keeps besides those in use: a shortcut Flint didn't scan (a copy elsewhere, a folder
/// deep in the Start menu) or another install sharing the data folder may still point at one.
const KEEP_NEWEST: usize = 4;

/// A file this young may be one a writer has just made (and is about to load or rename): never removed.
const KEEP_RECENT: std::time::Duration = std::time::Duration::from_secs(30);

/// Clears app-icons/ of old icons and leftover temporary files, never: the files in `keep`, any file of the looks in `looks`
/// (name starts, `look_name`), a file changed in the last 30 s, or the newest four of the rest. A file Windows still holds
/// open is left for next time.
#[cfg_attr(not(windows), allow(dead_code))]
fn prune(root: &Path, keep: &[&Path], looks: &[String], now: std::time::SystemTime) {
    let Ok(entries) = std::fs::read_dir(root.join("app-icons")) else { return };
    let mut old: Vec<(std::time::SystemTime, PathBuf, bool)> = entries
        .flatten()
        .filter_map(|entry| {
            let path = entry.path();
            let ico = path.extension().is_some_and(|e| e == "ico");
            if !(ico || path.extension().is_some_and(|e| e == "tmp")) || keep.contains(&path.as_path()) {
                return None;
            }
            let name = entry.file_name().to_string_lossy().into_owned();
            if looks.iter().any(|look| name.starts_with(look.as_str())) {
                return None;
            }
            let changed = entry.metadata().and_then(|m| m.modified()).ok()?;
            (now.duration_since(changed).unwrap_or_default() >= KEEP_RECENT).then_some((changed, path, ico))
        })
        .collect();
    old.sort_by_key(|a| std::cmp::Reverse(a.0));
    let mut kept = 0;
    for (_, path, ico) in old {
        if ico && kept < KEEP_NEWEST {
            kept += 1;
            continue;
        }
        let _ = std::fs::remove_file(&path);
    }
}

/// `prune` in turn with every icon writer: under the change lock (`held`: the caller has it; else only when it is free now, or
/// next time), keeping `shortcuts` (the icon the shortcuts were just given) and every file of the look on the window now.
#[cfg(windows)]
fn prune_in_turn(root: &Path, shortcuts: Option<&Path>, held: bool) {
    let _one = if held {
        None
    } else {
        match CHANGING.try_lock() {
            Ok(guard) => Some(guard),
            Err(std::sync::TryLockError::Poisoned(e)) => Some(e.into_inner()),
            Err(std::sync::TryLockError::WouldBlock) => return,
        }
    };
    let applied = APPLIED.lock().unwrap_or_else(|e| e.into_inner()).clone();
    let looks: Vec<String> = applied
        .and_then(|(id, theme, light)| resolve(&id, &theme).ok().map(|(style, colour)| look_name(style, colour, light)))
        .into_iter()
        .collect();
    prune(root, &shortcuts.into_iter().collect::<Vec<_>>(), &looks, std::time::SystemTime::now());
}

/// Background icon jobs (Flint's shortcuts on Windows, the icon-theme override on Linux) one at a time, the latest winning: each
/// takes a ticket when asked for, and one that finds a newer ticket taken when its turn comes is dropped (the newer one follows).
struct Latest {
    ticket: std::sync::atomic::AtomicU64,
    one: Mutex<()>,
}

impl Latest {
    const fn new() -> Self {
        Self { ticket: std::sync::atomic::AtomicU64::new(0), one: Mutex::new(()) }
    }

    fn ticket(&self) -> u64 {
        self.ticket.fetch_add(1, std::sync::atomic::Ordering::SeqCst) + 1
    }

    /// Runs `job` for `ticket` in its turn; None when a newer ticket was taken meanwhile.
    fn run<T>(&self, ticket: u64, job: impl FnOnce() -> T) -> Option<T> {
        let _one = self.one.lock().unwrap_or_else(|e| e.into_inner());
        (self.ticket.load(std::sync::atomic::Ordering::SeqCst) == ticket).then(job)
    }

    /// `job` on a thread of its own, in its turn.
    #[cfg_attr(not(any(windows, target_os = "linux")), allow(dead_code))]
    fn spawn(&'static self, job: impl FnOnce() + Send + 'static) {
        let ticket = self.ticket();
        std::thread::spawn(move || {
            self.run(ticket, job);
        });
    }
}

/// Flint's shortcuts (Windows): the start-up job, a mode switch's and a pick's, in order.
#[cfg_attr(not(windows), allow(dead_code))]
static SHORTCUT_JOBS: Latest = Latest::new();

/// The window's icons on Windows, from an .ico at the sizes this window's scaling wants: the big one at the taskbar's own
/// size (the taskbar draws the big icon at 24 px times the scaling; at SM_CXICON's 32 or 40 px it would shrink it and blur
/// the hand-drawn pixels), the small one at the title bar's. Each is drawn at its own size, never scaled.
#[cfg(windows)]
fn set_windows_icons(window: &tauri::WebviewWindow, ico: &Path) -> CmdResult<()> {
    use std::os::windows::ffi::OsStrExt;
    use windows_sys::Win32::UI::HiDpi::{GetDpiForWindow, GetSystemMetricsForDpi};
    use windows_sys::Win32::UI::WindowsAndMessaging::{
        DestroyIcon, LoadImageW, SendMessageW, ICON_BIG, ICON_SMALL, IMAGE_ICON, LR_LOADFROMFILE, SM_CXSMICON, WM_SETICON,
    };
    /// The icons this module gave the window, freed when replaced.
    static OURS: Mutex<Vec<isize>> = Mutex::new(Vec::new());
    let hwnd = window.hwnd().map_err(|e| format!("Couldn't change the window's icon: {e}"))?.0 as _;
    let path: Vec<u16> = ico.as_os_str().encode_wide().chain([0]).collect();
    // SAFETY: plain Win32 calls on our own window; the path is NUL-terminated and outlives the calls; an icon handle is only
    // destroyed once the window no longer uses it (WM_SETICON hands back the one it replaced).
    unsafe {
        let dpi = GetDpiForWindow(hwnd).max(96);
        let mut ours = OURS.lock().unwrap_or_else(|e| e.into_inner());
        // Both loaded first: one failing leaves the window as it was, with nothing to free.
        let mut loaded = Vec::new();
        for (kind, side) in [(ICON_BIG, taskbar_size(dpi) as i32), (ICON_SMALL, GetSystemMetricsForDpi(SM_CXSMICON, dpi))] {
            let icon = LoadImageW(std::ptr::null_mut(), path.as_ptr(), IMAGE_ICON, side, side, LR_LOADFROMFILE);
            if icon.is_null() {
                for (_, icon) in loaded {
                    DestroyIcon(icon);
                }
                return Err("Couldn't change the window's icon: Windows couldn't read it".into());
            }
            loaded.push((kind, icon));
        }
        let mut replaced = Vec::new();
        for (kind, icon) in loaded {
            let old = SendMessageW(hwnd, WM_SETICON, kind as usize, icon as isize);
            ours.push(icon as isize);
            replaced.push(old);
        }
        for old in replaced {
            if let Some(at) = ours.iter().position(|&h| h == old && old != 0) {
                DestroyIcon(ours.remove(at) as _);
            }
        }
    }
    Ok(())
}

/// Shows a look on the window and its taskbar button, for this taskbar.
fn apply_window(app: &AppHandle, style: &str, colour: &Colour, light: bool) -> CmdResult<()> {
    let Some(window) = app.get_webview_window("main") else { return Ok(()) };
    // On Windows the installed look gets its sized .ico too (the program's own icon is one picture the taskbar would scale).
    #[cfg(not(windows))]
    if installed(style, colour) && !light {
        // The installed icon itself.
        return match app.default_window_icon() {
            Some(icon) => window.set_icon(icon.clone().to_owned()).map_err(|e| format!("Couldn't change the window's icon: {e}")),
            None => Ok(()),
        };
    }
    #[cfg(windows)]
    {
        let root = app.state::<AppState>().paths.root.clone();
        match icon_on_disk(&root, style, colour, light).and_then(|file| set_windows_icons(&window, &file)) {
            Ok(()) => return Ok(()),
            Err(error) => eprintln!("[flint] app icon: {error}; drawn at one size instead"),
        }
    }
    // One size: Pixel at a whole multiple of its 16 px master, the others at full size.
    let size = if style == "pixel" { 64 } else { 256 };
    window
        .set_icon(tauri::image::Image::new_owned(draw(style, faces(style, colour, light), size), size, size))
        .map_err(|e| format!("Couldn't change the window's icon: {e}"))
}

/// What the last change put on the window and shortcuts (the choice, the launcher's theme, whether the taskbar was light), so
/// Windows switching light and dark can put the same choice back in its other look.
static APPLIED: Mutex<Option<(String, String, bool)>> = Mutex::new(None);

/// The tray icon (shown while Flint hides during a game) for the choice in use: drawn at the tray's own size (the small icon,
/// 16, 20 or 24 px with the scaling on Windows, so a master stays crisp; 32 px elsewhere), in the taskbar's look. None for the
/// installed look on a dark taskbar (the program's own icon), and on macOS (its menu bar takes the program's icon).
pub fn tray_image(app: &AppHandle) -> Option<tauri::image::Image<'static>> {
    if cfg!(target_os = "macos") {
        return None;
    }
    let (id, theme, light) = APPLIED.lock().unwrap_or_else(|e| e.into_inner()).clone()?;
    let (style, colour) = resolve(&id, &theme).ok()?;
    if installed(style, colour) && !light {
        return None;
    }
    let side = tray_size(app);
    Some(tauri::image::Image::new_owned(draw(style, faces(style, colour, light), side), side, side))
}

/// The tray icon's size: Windows' small icon at the scaling of the primary screen (where the notification area is), else the
/// main window's; 32 px elsewhere.
fn tray_size(app: &AppHandle) -> u32 {
    #[cfg(windows)]
    {
        use windows_sys::Win32::UI::HiDpi::GetSystemMetricsForDpi;
        use windows_sys::Win32::UI::WindowsAndMessaging::SM_CXSMICON;
        let scale = app
            .primary_monitor()
            .ok()
            .flatten()
            .map(|monitor| monitor.scale_factor())
            .or_else(|| app.get_webview_window("main").and_then(|w| w.scale_factor().ok()))
            .unwrap_or(1.0);
        // SAFETY: a plain metrics query.
        let side = unsafe { GetSystemMetricsForDpi(SM_CXSMICON, (scale * 96.0).round() as u32) };
        if side > 0 { side as u32 } else { 16 }
    }
    #[cfg(not(windows))]
    {
        let _ = app;
        32
    }
}

/// Puts the choice in use on the tray icon, when Flint is in the tray (a change made there, or Windows switching modes).
fn refresh_tray(app: &AppHandle) {
    let Some(tray) = app.tray_by_id(crate::gamewindow::TRAY_ID) else { return };
    let icon = tray_image(app).or_else(|| app.default_window_icon().map(|icon| icon.clone().to_owned()));
    if let Err(error) = tray.set_icon(icon) {
        eprintln!("[flint] app icon on the tray: {error}");
    }
}

/// Linux: the dock, Alt+Tab and the window list under GNOME and KDE on Wayland take the icon from Flint's .desktop file
/// (`Icon=flint-app`), not the window, so the choice is also written as a per-user icon-theme override under that name:
/// ~/.local/share/icons/hicolor/<size>/apps/flint-app.png (XDG_DATA_HOME's when it is set), at the sizes Flint's package
/// installs (32, 128 and 256@2) and the common ones between. Always the dark-bar look: GNOME's and KDE's panels and docks are
/// dark by default, and one look keeps the dock from changing with the launcher's theme. The installed look takes the override
/// away. X11 also gets the window's own icon (`apply_window`).
///
/// Uninstalling Flint leaves these files in the user's home (a package can't reach it); they do nothing then, as no .desktop
/// file names `flint-app`, and a reinstalled Flint puts the choice back on its first start.
#[cfg_attr(not(target_os = "linux"), allow(dead_code))]
pub(crate) mod linux_icon_theme {
    use super::*;

    /// The icon name in Flint's .desktop file (the program's name, as its package installs it).
    pub const NAME: &str = "flint-app";

    /// Each override file under `data_home` (~/.local/share) and its side in pixels.
    pub fn paths(data_home: &Path) -> Vec<(PathBuf, u32)> {
        [("32x32", 32), ("48x48", 48), ("64x64", 64), ("128x128", 128), ("256x256", 256), ("256x256@2", 512)]
            .into_iter()
            .map(|(dir, side)| (data_home.join("icons").join("hicolor").join(dir).join("apps").join(format!("{NAME}.png")), side))
            .collect()
    }

    /// ~/.local/share: XDG_DATA_HOME when it is an absolute path, else under HOME.
    pub fn data_home(xdg: Option<std::ffi::OsString>, home: Option<std::ffi::OsString>) -> Option<PathBuf> {
        xdg.map(PathBuf::from).filter(|p| p.is_absolute()).or_else(|| home.map(|h| PathBuf::from(h).join(".local").join("share")))
    }

    /// Writes (or, for the installed look, removes) the override under `data_home`; says whether anything changed.
    pub fn write(data_home: &Path, style: &str, colour: &Colour) -> CmdResult<bool> {
        let mut changed = false;
        for (file, side) in paths(data_home) {
            if installed(style, colour) {
                if file.exists() {
                    std::fs::remove_file(&file).map_err(|e| format!("Couldn't remove the icon: {e}"))?;
                    changed = true;
                }
                continue;
            }
            let bytes = png(&draw(style, faces(style, colour, false), side), side)?;
            if std::fs::read(&file).ok().as_deref() != Some(bytes.as_slice()) {
                write_whole(&file, &bytes).map_err(|e| format!("Couldn't save the icon: {e}"))?;
                changed = true;
            }
        }
        Ok(changed)
    }

    /// The desktop reads the theme again: the hicolor folder's time changes (a file made and removed in it), and, only where this
    /// user already has an icon cache there, the cache is rebuilt (a failure is ignored). A cache is never made where there was
    /// none: GTK trusts one by the folder's time alone, so other apps' icons added later would go unseen.
    pub fn refresh(data_home: &Path) {
        let hicolor = data_home.join("icons").join("hicolor");
        let mark = hicolor.join(".flint-refresh");
        if std::fs::write(&mark, b"").is_ok() {
            let _ = std::fs::remove_file(&mark);
        }
        if !hicolor.join("icon-theme.cache").exists() {
            return;
        }
        let _ = std::process::Command::new("gtk-update-icon-cache")
            .args(["-f", "-t", "-q"])
            .arg(&hicolor)
            .stdin(std::process::Stdio::null())
            .stdout(std::process::Stdio::null())
            .stderr(std::process::Stdio::null())
            .status();
    }

    /// The writers, one at a time, the latest winning (two quick changes never leave sizes of two colours).
    static JOBS: Latest = Latest::new();

    /// `write` then `refresh` in the background, for this user.
    pub fn apply_in_background(style: &'static str, colour: &'static Colour) {
        let Some(home) = data_home(std::env::var_os("XDG_DATA_HOME"), std::env::var_os("HOME")) else { return };
        JOBS.spawn(move || match write(&home, style, colour) {
            Ok(true) => refresh(&home),
            Ok(false) => {}
            Err(error) => eprintln!("[flint] app icon in the icon theme: {error}"),
        });
    }
}

/// What a change did: the taskbar's look it was drawn for, and whether Flint's shortcuts didn't take it.
#[derive(serde::Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Shown {
    pub light: bool,
    pub shortcuts_failed: bool,
}

/// Puts `id` (Match theme as `theme`'s colour) on the window now, in its look for the taskbar as it is now, and on Windows with
/// real data on Flint's shortcuts: waiting for them when `wait` (a change in the picker, which reports a failure), in the
/// background otherwise. The installed icon's look keeps the program's own icon on the shortcuts.
fn apply(app: &AppHandle, id: &str, theme: &str, isolated: bool, wait: bool) -> CmdResult<Shown> {
    let light = light_taskbar(app);
    let (style, colour) = resolve(id, theme)?;
    apply_window(app, style, colour, light)?;
    *APPLIED.lock().unwrap_or_else(|e| e.into_inner()) = Some((id.to_string(), theme.to_string(), light));
    refresh_tray(app);
    #[cfg(target_os = "linux")]
    if !isolated {
        linux_icon_theme::apply_in_background(style, colour);
    }
    #[allow(unused_mut)]
    let mut shortcuts_failed = false;
    #[cfg(windows)]
    if !isolated {
        let root = app.state::<AppState>().paths.root.clone();
        // `held`: run where the change lock is held (a pick waits for it), for pruning in turn with the window's icon writer.
        let job = move |held: bool| -> CmdResult<()> {
            let icon = if installed(style, colour) { None } else { Some(icon_on_disk(&root, style, colour, light)?) };
            shortcuts::apply(icon.as_deref())?;
            prune_in_turn(&root, icon.as_deref(), held);
            Ok(())
        };
        if wait {
            // In its turn: an older background job finishing later can't put its icon back. Dropped for a newer one: not a failure.
            let ticket = SHORTCUT_JOBS.ticket();
            if let Some(Err(error)) = SHORTCUT_JOBS.run(ticket, || job(true)) {
                eprintln!("[flint] app icon on the shortcuts: {error}");
                shortcuts_failed = true;
            }
        } else {
            SHORTCUT_JOBS.spawn(move || {
                if let Err(error) = job(false) {
                    eprintln!("[flint] app icon on the shortcuts: {error}");
                }
            });
        }
    }
    let _ = (isolated, wait);
    Ok(Shown { light, shortcuts_failed })
}

/// Settings → Appearance → App icon: shows `id` now on the window, and on Windows on Flint's shortcuts; `theme` is the
/// launcher's theme, for Match theme. Says which taskbar look it drew and whether the shortcuts kept their old icon (the
/// window has the new one either way). The setting itself is saved by the app with the others.
#[tauri::command]
pub async fn app_icon_set(app: AppHandle, id: String, theme: String) -> CmdResult<Shown> {
    let (style, colour) = parse(&id).ok_or_else(|| format!("Unknown app icon: {id}"))?;
    let isolated = crate::channel::isolated();
    let id = format!("{style}-{}", colour.map_or(MATCH, |c| c.0));
    tokio::task::spawn_blocking(move || {
        let _one = CHANGING.lock().unwrap_or_else(|e| e.into_inner());
        apply(&app, &id, &theme, isolated, true)
    })
    .await
    .map_err(|e| e.to_string())?
}

/// The icon in use exactly as the taskbar gets it now: whether the taskbar is light, its colour (`bar`, "#rrggbb"), the size it
/// draws the icon at (24 px times the window's scaling), and that bitmap as a PNG data URL, for the picker to show pixel for
/// pixel.
#[derive(serde::Serialize)]
pub struct Look {
    pub light: bool,
    pub bar: String,
    pub size: u32,
    pub png: String,
}

#[tauri::command]
pub async fn app_icon_look(app: AppHandle, id: String, theme: String) -> CmdResult<Look> {
    use base64::Engine;
    tokio::task::spawn_blocking(move || {
        let light = light_taskbar(&app);
        let (style, colour) = resolve(&id, &theme)?;
        let size = window_taskbar_size(&app);
        let png = look_png(style, faces(style, colour, light), size)?;
        let bar = format!("#{:06x}", taskbar_bar(light));
        Ok(Look { light, bar, size, png: format!("data:image/png;base64,{}", base64::engine::general_purpose::STANDARD.encode(png)) })
    })
    .await
    .map_err(|e| e.to_string())?
}

/// The .ico frame the window's big icon is loaded from for a `size` px taskbar, as a PNG, drawn alone (not cut from a whole
/// .ico): the frame of that size (the .ico has every 24 px × scaling size to 48). Above 48 px Windows takes the next larger
/// frame and shrinks it, so this is that frame, unshrunk.
fn look_png(style: &str, faces: Paint, size: u32) -> CmdResult<Vec<u8>> {
    let side = ICO_SIZES.iter().copied().find(|&side| side >= size).unwrap_or(ICO_SIZES[ICO_SIZES.len() - 1]);
    png(&draw(style, faces, side), side)
}

/// The frame of `size` px in an .ico (or the smallest larger one, else the largest) and its side.
#[cfg(test)]
fn ico_frame(ico: &[u8], size: u32) -> Option<(u32, &[u8])> {
    let word = |at: usize| ico.get(at..at + 4).map(|b| u32::from_le_bytes(b.try_into().unwrap()));
    let count = u16::from_le_bytes([*ico.get(4)?, *ico.get(5)?]) as usize;
    let mut frames = Vec::with_capacity(count);
    for i in 0..count {
        let at = 6 + 16 * i;
        let side = match *ico.get(at)? { 0 => 256, s => u32::from(s) };
        let (len, offset) = (word(at + 8)? as usize, word(at + 12)? as usize);
        frames.push((side, ico.get(offset..offset.checked_add(len)?)?));
    }
    frames.sort_by_key(|f| f.0);
    frames.iter().find(|f| f.0 >= size).or(frames.last()).copied()
}

/// The taskbar's colour for the preview: this PC's own, measured on screen (Windows), else Windows 11's default for the mode.
fn taskbar_bar(light: bool) -> u32 {
    #[cfg(windows)]
    let measured = measured_taskbar();
    #[cfg(not(windows))]
    let measured = None;
    bar_or_default(measured, light)
}

/// A measured taskbar colour if it fits the mode (bright on a light taskbar, dark on a dark one), else the mode's default.
fn bar_or_default(measured: Option<u32>, light: bool) -> u32 {
    let bright = |rgb: u32| (rgb >> 16 & 255) * 299 + (rgb >> 8 & 255) * 587 + (rgb & 255) * 114 >= 128_000;
    match measured {
        Some(rgb) if bright(rgb) == light => rgb,
        _ if light => 0xf3f3f3,
        _ => 0x202020,
    }
}

/// The colour most of the pixels are, when it is at least a quarter of them (a plain bar, not a picture behind glass).
#[cfg(any(windows, test))]
fn most_common(pixels: &[u32]) -> Option<u32> {
    let mut counts = std::collections::HashMap::new();
    for &p in pixels {
        *counts.entry(p & 0xff_ffff).or_insert(0usize) += 1;
    }
    let (&rgb, &n) = counts.iter().max_by_key(|&(&rgb, &n)| (n, rgb))?;
    (n * 4 >= pixels.len()).then_some(rgb)
}

/// The primary taskbar's colour as it is on screen: its window's pixels copied from the screen (read only), the most common
/// one. None when it is hidden, off screen or the copy fails.
#[cfg(windows)]
fn measured_taskbar() -> Option<u32> {
    use windows_sys::Win32::Foundation::{POINT, RECT};
    use windows_sys::Win32::Graphics::Gdi::{
        BitBlt, CreateCompatibleBitmap, CreateCompatibleDC, DeleteDC, DeleteObject, GetDC, GetDIBits, ReleaseDC, SelectObject,
        BITMAPINFO, BITMAPINFOHEADER, BI_RGB, DIB_RGB_COLORS, SRCCOPY,
    };
    use windows_sys::Win32::UI::WindowsAndMessaging::{
        FindWindowW, GetAncestor, GetSystemMetrics, GetWindowRect, IsWindowVisible, WindowFromPoint, GA_ROOT, SM_CXSCREEN, SM_CYSCREEN,
    };
    let class: Vec<u16> = "Shell_TrayWnd".encode_utf16().chain([0]).collect();
    // SAFETY: plain Win32 calls; every handle made here is released before returning; the buffer is the bitmap's size.
    unsafe {
        let bar = FindWindowW(class.as_ptr(), std::ptr::null());
        if bar.is_null() || IsWindowVisible(bar) == 0 {
            return None;
        }
        let mut r = RECT { left: 0, top: 0, right: 0, bottom: 0 };
        if GetWindowRect(bar, &mut r) == 0 {
            return None;
        }
        // Only the part on the primary screen (an auto-hidden bar sits mostly off it).
        let (left, top) = (r.left.max(0), r.top.max(0));
        let (w, h) = (r.right.min(GetSystemMetrics(SM_CXSCREEN)) - left, r.bottom.min(GetSystemMetrics(SM_CYSCREEN)) - top);
        if w < 8 || h < 8 || w * h > 16_000_000 {
            return None;
        }
        // Not covered: a full-screen window over it would be measured instead.
        if GetAncestor(WindowFromPoint(POINT { x: left + w / 2, y: top + h / 2 }), GA_ROOT) != bar {
            return None;
        }
        let screen = GetDC(std::ptr::null_mut());
        if screen.is_null() {
            return None;
        }
        let dc = CreateCompatibleDC(screen);
        let bitmap = CreateCompatibleBitmap(screen, w, h);
        let mut pixels = vec![0u32; (w * h) as usize];
        let mut ok = !dc.is_null() && !bitmap.is_null();
        if ok {
            let old = SelectObject(dc, bitmap);
            ok = BitBlt(dc, 0, 0, w, h, screen, left, top, SRCCOPY) != 0;
            SelectObject(dc, old);
        }
        if ok {
            let mut info: BITMAPINFO = std::mem::zeroed();
            info.bmiHeader = BITMAPINFOHEADER {
                biSize: std::mem::size_of::<BITMAPINFOHEADER>() as u32,
                biWidth: w,
                biHeight: -h,
                biPlanes: 1,
                biBitCount: 32,
                biCompression: BI_RGB,
                ..std::mem::zeroed()
            };
            ok = GetDIBits(dc, bitmap, 0, h as u32, pixels.as_mut_ptr().cast(), &mut info, DIB_RGB_COLORS) == h;
        }
        if !bitmap.is_null() {
            DeleteObject(bitmap);
        }
        if !dc.is_null() {
            DeleteDC(dc);
        }
        ReleaseDC(std::ptr::null_mut(), screen);
        // 0x00RRGGBB in memory order B, G, R, X: the low 24 bits are already the colour.
        if ok { most_common(&pixels) } else { None }
    }
}

/// The size the taskbar draws Flint's icon at: 24 px times the main window's scaling.
fn window_taskbar_size(app: &AppHandle) -> u32 {
    let scale = app.get_webview_window("main").and_then(|w| w.scale_factor().ok()).unwrap_or(1.0);
    taskbar_size((scale * 96.0).round() as u32)
}

/// Whether the taskbar is light now, so the picker previews the look the taskbar gets. Windows switching it later sends
/// `app-icon-taskbar` with `{ light }`.
#[tauri::command]
pub fn app_icon_taskbar(app: AppHandle) -> bool {
    light_taskbar(&app)
}

/// At start, before the window shows: the chosen icon on the window, then (Windows, in the background) back on the
/// shortcuts an update may have rewritten. The installed icon on a dark taskbar leaves the shortcuts alone (they carry the
/// program's icon), and isolated (QA) data never touches the computer's shortcuts. When Windows switches between light and
/// dark, the look follows and the picker is told; when the window moves to a screen with other scaling, its icon is
/// redrawn at that taskbar's size.
pub fn apply_at_start(app: &AppHandle, settings: &serde_json::Value, isolated: bool) {
    let id = chosen(settings);
    let theme = crate::perfcore::ui_theme(settings).to_string();
    let light = light_taskbar(app);
    let installed_look = resolve(&id, &theme).is_ok_and(|(style, colour)| installed(style, colour));
    if !installed_look || light {
        if let Err(error) = apply(app, &id, &theme, isolated, false) {
            eprintln!("[flint] app icon: {error}");
        }
    } else {
        if let Err(error) = resolve(&id, &theme).and_then(|(style, colour)| apply_window(app, style, colour, false)) {
            eprintln!("[flint] app icon: {error}");
        }
        // The installed look: the program's own icon back on the shortcuts (a reset that failed before is tried again; nothing
        // is written when they already have it) and no icon-theme override (an earlier choice's is taken away).
        #[cfg(windows)]
        if !isolated {
            let root = app.state::<AppState>().paths.root.clone();
            SHORTCUT_JOBS.spawn(move || match shortcuts::apply(None) {
                Ok(()) => prune_in_turn(&root, None, false),
                Err(error) => eprintln!("[flint] app icon on the shortcuts: {error}"),
            });
        }
        #[cfg(target_os = "linux")]
        if !isolated {
            if let Ok((style, colour)) = resolve(&id, &theme) {
                linux_icon_theme::apply_in_background(style, colour);
            }
        }
        *APPLIED.lock().unwrap_or_else(|e| e.into_inner()) = Some((id, theme, false));
    }
    let Some(window) = app.get_webview_window("main") else { return };
    // Windows' own message for a mode switch (the taskbar's mode can change alone, which the window's theme event misses).
    #[cfg(windows)]
    if let Ok(hwnd) = window.hwnd() {
        let handle = app.clone();
        let watch = mode_watch::Watch {
            read: Box::new(windows_mode),
            last: Mutex::new(Some(light)),
            changed: Box::new(move |_| {
                let handle = handle.clone();
                std::thread::spawn(move || follow_mode(&handle, isolated));
            }),
            removed: Default::default(),
        };
        if mode_watch::install(hwnd.0 as _, watch).is_none() {
            eprintln!("[flint] app icon: couldn't watch for Windows switching light and dark");
        }
    }
    let handle = app.clone();
    window.on_window_event(move |event| {
        if matches!(event, tauri::WindowEvent::ScaleFactorChanged { .. }) {
            // Off the event loop (the .ico is drawn and written), in turn with a pick or a mode switch.
            let handle = handle.clone();
            std::thread::spawn(move || {
                let _one = CHANGING.lock().unwrap_or_else(|e| e.into_inner());
                let _ = handle.emit("app-icon-taskbar", serde_json::json!({ "light": light_taskbar(&handle) }));
                let current = APPLIED.lock().unwrap_or_else(|e| e.into_inner()).clone();
                if let Some((id, theme, light)) = current {
                    if let Err(error) = resolve(&id, &theme).and_then(|(style, colour)| apply_window(&handle, style, colour, light)) {
                        eprintln!("[flint] app icon: {error}");
                    }
                }
                refresh_tray(&handle);
            });
            return;
        }
        if !matches!(event, tauri::WindowEvent::ThemeChanged(_)) {
            return;
        }
        let handle = handle.clone();
        std::thread::spawn(move || follow_mode(&handle, isolated));
    });
}

/// The taskbar's mode may have changed: when it differs from the look last applied, the same choice goes back on in its
/// other look and the picker is told.
fn follow_mode(app: &AppHandle, isolated: bool) {
    follow(
        || light_taskbar(app),
        |id, theme, light| {
            let _ = app.emit("app-icon-taskbar", serde_json::json!({ "light": light }));
            apply(app, id, theme, isolated, false).map(|_| ())
        },
    );
}

/// One change at a time: Windows' WM_SETTINGCHANGE and the window's ThemeChanged both report a switch, and a pick may be
/// applying, so each waits for the other and the second finds the look already on.
static CHANGING: Mutex<()> = Mutex::new(());

/// Reads the mode (`read`) and, when it differs from what APPLIED has, puts the choice on in it (`put`, which updates
/// APPLIED). Says whether it put anything on.
fn follow(read: impl FnOnce() -> bool, put: impl FnOnce(&str, &str, bool) -> CmdResult<()>) -> bool {
    let _one = CHANGING.lock().unwrap_or_else(|e| e.into_inner());
    let light = read();
    let current = APPLIED.lock().unwrap_or_else(|e| e.into_inner()).clone();
    let Some((id, theme, was_light)) = current else { return false };
    if was_light == light {
        return false;
    }
    if let Err(error) = put(&id, &theme, light) {
        eprintln!("[flint] app icon: {error}");
    }
    true
}

#[cfg(windows)]
mod shortcuts {
    use super::*;
    use windows::core::{Interface, HSTRING, PCWSTR};
    use windows::Win32::System::Com::{CoCreateInstance, CoInitializeEx, CoUninitialize, IPersistFile, CLSCTX_INPROC_SERVER, COINIT_APARTMENTTHREADED, STGM_READ, STGM_READWRITE};
    use windows::Win32::UI::Shell::{IShellLinkW, ShellLink, SHChangeNotify, SHCNE_ASSOCCHANGED, SHCNF_IDLIST};

    /// The folders Flint's shortcuts live in: the Start menu (and its folders), the desktop and the taskbar's pins.
    fn folders() -> Vec<PathBuf> {
        let mut out = Vec::new();
        if let Some(roaming) = dirs::data_dir() {
            out.push(roaming.join(r"Microsoft\Windows\Start Menu\Programs"));
            out.push(roaming.join(r"Microsoft\Internet Explorer\Quick Launch\User Pinned\TaskBar"));
            out.push(roaming.join(r"Microsoft\Internet Explorer\Quick Launch\User Pinned\StartMenu"));
        }
        if let Some(desktop) = dirs::desktop_dir() {
            out.push(desktop);
        }
        out
    }

    /// Every `.lnk` in `folders`, and one level of folders below them (a Start menu group).
    fn links(folders: &[PathBuf]) -> Vec<PathBuf> {
        let mut out = Vec::new();
        for folder in folders {
            let Ok(entries) = std::fs::read_dir(folder) else { continue };
            for entry in entries.flatten() {
                let path = entry.path();
                if path.is_dir() {
                    if let Ok(inner) = std::fs::read_dir(&path) {
                        out.extend(inner.flatten().map(|e| e.path()).filter(|p| is_link(p)));
                    }
                } else if is_link(&path) {
                    out.push(path);
                }
            }
        }
        out
    }

    fn is_link(path: &Path) -> bool {
        path.extension().is_some_and(|e| e.eq_ignore_ascii_case("lnk"))
    }

    /// COM on this thread for as long as it lives.
    struct Com;
    impl Com {
        fn start() -> CmdResult<Self> {
            unsafe { CoInitializeEx(None, COINIT_APARTMENTTHREADED) }.ok().map_err(|e| format!("Windows' shell isn't available: {e}"))?;
            Ok(Com)
        }
    }
    impl Drop for Com {
        fn drop(&mut self) {
            unsafe { CoUninitialize() };
        }
    }

    fn same_file(a: &Path, b: &Path) -> bool {
        match (std::fs::canonicalize(a), std::fs::canonicalize(b)) {
            (Ok(a), Ok(b)) => a == b,
            _ => a.to_string_lossy().eq_ignore_ascii_case(&b.to_string_lossy()),
        }
    }

    /// Points the icon of every shortcut in `links` that opens `exe` at `icon` (index 0); `None` puts back the program's
    /// own icon. Returns how many shortcuts changed, or an error when one of Flint's couldn't be changed (the others still
    /// are). Other shortcuts, and everything else about these, stay as they are; one that can't be read isn't Flint's concern.
    pub fn retarget(links: &[PathBuf], exe: &Path, icon: Option<&Path>) -> CmdResult<usize> {
        let _com = Com::start()?;
        let (mut changed, mut failed) = (0, 0);
        for link in links {
            let mut ours = false;
            // A closure, so `?` and an early answer end this shortcut, not the whole loop.
            let result = (|| -> windows::core::Result<bool> { unsafe {
                // Read first: only a shortcut that opens Flint is opened for writing.
                let shell: IShellLinkW = CoCreateInstance(&ShellLink, None, CLSCTX_INPROC_SERVER)?;
                let file: IPersistFile = shell.cast()?;
                file.Load(&HSTRING::from(link.as_os_str()), STGM_READ)?;
                let mut target = [0u16; 1024];
                shell.GetPath(&mut target, std::ptr::null_mut(), 0)?;
                let target = PathBuf::from(String::from_utf16_lossy(&target[..target.iter().position(|&c| c == 0).unwrap_or(target.len())]));
                if target.as_os_str().is_empty() || !same_file(&target, exe) {
                    return Ok(false);
                }
                ours = true;
                let wanted = icon.unwrap_or(exe);
                let mut current = [0u16; 1024];
                let mut index = 0i32;
                shell.GetIconLocation(&mut current, &mut index)?;
                let current = String::from_utf16_lossy(&current[..current.iter().position(|&c| c == 0).unwrap_or(current.len())]);
                // The installer leaves the icon empty (the program's own); an empty one already is the default.
                let already = if icon.is_none() { current.is_empty() || same_file(Path::new(&current), exe) } else { same_file(Path::new(&current), wanted) };
                if already && index == 0 {
                    return Ok(false);
                }
                let shell: IShellLinkW = CoCreateInstance(&ShellLink, None, CLSCTX_INPROC_SERVER)?;
                let file: IPersistFile = shell.cast()?;
                file.Load(&HSTRING::from(link.as_os_str()), STGM_READWRITE)?;
                shell.SetIconLocation(&HSTRING::from(wanted.as_os_str()), 0)?;
                file.Save(PCWSTR::null(), true)?;
                Ok(true)
            } })();
            match result {
                Ok(true) => changed += 1,
                Ok(false) => {}
                Err(error) => {
                    eprintln!("[flint] app icon: {} wasn't changed: {error}", link.display());
                    failed += usize::from(ours);
                }
            }
        }
        if changed > 0 {
            unsafe { SHChangeNotify(SHCNE_ASSOCCHANGED, SHCNF_IDLIST, None, None) };
        }
        if failed > 0 {
            return Err(format!("{failed} of Flint's shortcuts kept their icon"));
        }
        Ok(changed)
    }

    /// Points Flint's shortcuts at `icon` (None: back at the program's own icon).
    pub fn apply(icon: Option<&Path>) -> CmdResult<()> {
        let exe = std::env::current_exe().map_err(|e| format!("Flint's program wasn't found: {e}"))?;
        retarget(&links(&folders()), &exe, icon).map(|_| ())
    }

    #[cfg(test)]
    pub(super) fn make_link(path: &Path, target: &Path) {
        let _com = Com::start().unwrap();
        unsafe {
            let shell: IShellLinkW = CoCreateInstance(&ShellLink, None, CLSCTX_INPROC_SERVER).unwrap();
            shell.SetPath(&HSTRING::from(target.as_os_str())).unwrap();
            let file: IPersistFile = shell.cast().unwrap();
            file.Save(&HSTRING::from(path.as_os_str()), true).unwrap();
        }
    }

    #[cfg(test)]
    pub(super) fn icon_of(path: &Path) -> String {
        let _com = Com::start().unwrap();
        unsafe {
            let shell: IShellLinkW = CoCreateInstance(&ShellLink, None, CLSCTX_INPROC_SERVER).unwrap();
            let file: IPersistFile = shell.cast().unwrap();
            file.Load(&HSTRING::from(path.as_os_str()), STGM_READWRITE).unwrap();
            let mut current = [0u16; 1024];
            let mut index = 0i32;
            shell.GetIconLocation(&mut current, &mut index).unwrap();
            String::from_utf16_lossy(&current[..current.iter().position(|&c| c == 0).unwrap_or(current.len())])
        }
    }

    #[cfg(test)]
    pub(super) fn links_in(folders: &[PathBuf]) -> Vec<PathBuf> {
        links(folders)
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    /// sRGB relative luminance (WCAG).
    fn luminance(rgb: u32) -> f64 {
        let channel = |c: u32| {
            let c = c as f64 / 255.0;
            if c <= 0.04045 { c / 12.92 } else { ((c + 0.055) / 1.055).powf(2.4) }
        };
        0.2126 * channel(rgb >> 16 & 255) + 0.7152 * channel(rgb >> 8 & 255) + 0.0722 * channel(rgb & 255)
    }

    fn contrast(a: u32, b: u32) -> f64 {
        let (a, b) = (luminance(a), luminance(b));
        (a.max(b) + 0.05) / (a.min(b) + 0.05)
    }

    /// Windows 11's taskbar, light and dark.
    const LIGHT_BAR: u32 = 0xf3f3f3;
    const DARK_BAR: u32 = 0x202020;

    fn rgb(p: &[u8]) -> u32 {
        u32::from(p[0]) << 16 | u32::from(p[1]) << 8 | u32::from(p[2])
    }

    /// Every look stands out on the taskbar it is drawn for: both faces clearly (neither half of the cap fades), one of them
    /// strongly, the core strongly and apart from the body it sits on.
    #[test]
    fn every_look_reads_on_its_taskbar() {
        for style in STYLES {
            for colour in COLOURS {
                let id = format!("{style}-{}", colour.0);
                for (paint, bar, name) in [(faces(style, colour, false), DARK_BAR, "dark"), (faces(style, colour, true), LIGHT_BAR, "light")] {
                    if *style == "glass" {
                        // Glass as it shows: each face at its opacity over the bar.
                        let (glassy, alpha, _) = glass(paint);
                        let shown: Vec<u32> = (0..3).map(|i| over(glassy[i], alpha[i], bar)).collect();
                        // Glass is the owner-approved sample's on both bars (its pixels are matched in the sample tests), not a 3:1 rule.
                        assert!(contrast(shown[2], shown[0]) >= 1.8, "{id} on a {name} taskbar: the core is lost on the body");
                        continue;
                    }
                    let faces = paint.faces;
                    for (face, what) in [(faces[0], "body"), (faces[1], "light face")] {
                        assert!(contrast(face, bar) >= 2.2, "{id} on a {name} taskbar: the {what} is {:.2}:1", contrast(face, bar));
                    }
                    assert!(contrast(faces[0], bar).max(contrast(faces[1], bar)) >= 3.0, "{id} on a {name} taskbar: no face reaches 3:1");
                    assert!(contrast(faces[2], bar) >= 3.0, "{id} on a {name} taskbar: the core is {:.2}:1", contrast(faces[2], bar));
                    assert!(contrast(faces[2], faces[0]) >= 1.8, "{id} on a {name} taskbar: the core is lost on the body ({:.2}:1)", contrast(faces[2], faces[0]));
                }
            }
        }
    }

    /// No two choices look the same on a taskbar.
    #[test]
    fn every_look_is_its_own() {
        for light in [false, true] {
            let mut seen = std::collections::HashMap::new();
            for style in ["classic", "flat"] {
                for colour in COLOURS {
                    if let Some(other) = seen.insert(faces(style, colour, light).faces, format!("{style}-{}", colour.0)) {
                        panic!("{style}-{} looks like {other} (light {light})", colour.0);
                    }
                }
            }
        }
    }

    #[test]
    fn every_choice_draws_a_bare_mark_with_a_full_windows_icon() {
        for style in STYLES {
            for entry in COLOURS {
                let colour = entry.0;
                for faces in [faces(style, entry, false), faces(style, entry, true)] {
                    for size in [16, 20, 24, 32, 48, 256] {
                        let pixels = draw(style, faces, size);
                        assert_eq!(pixels.len(), (size * size * 4) as usize);
                        // No tile: every corner is clear, and the mark itself is there.
                        for (x, y) in [(0, 0), (size - 1, 0), (0, size - 1), (size - 1, size - 1)] {
                            assert_eq!(pixels[((y * size + x) * 4 + 3) as usize], 0, "{style}-{colour} {size} px has a background");
                        }
                        // At least half covered (Glass's faces are see-through).
                        let opaque = pixels.chunks_exact(4).filter(|p| p[3] >= 128).count() as u32;
                        assert!(opaque * 10 >= size * size, "{style}-{colour} {size} px: the mark is too small ({opaque} px)");
                    }
                    let ico = windows_icon(style, faces).unwrap();
                    assert_eq!(&ico[..4], &[0, 0, 1, 0], "{style}-{colour}.ico header");
                    let count = u16::from_le_bytes([ico[4], ico[5]]) as usize;
                    let sizes: Vec<u32> = (0..count).map(|i| match ico[6 + 16 * i] { 0 => 256, s => s as u32 }).collect();
                    for wanted in [16, 20, 24, 28, 30, 32, 36, 40, 42, 48, 54, 60, 64, 72, 256] {
                        assert!(sizes.contains(&wanted), "{style}-{colour}.ico has {wanted} px ({sizes:?})");
                    }
                }
            }
        }
    }

    /// Both sets of masters: odd widths, only the three faces, a 1 px point at the top on the centre column and one at the
    /// bottom; as tall as their size where they have one.
    fn the_grid_is_the_mark(grid: &[&str], name: &str) -> usize {
        let width = grid[0].len();
        assert!(width % 2 == 1, "{name}: an odd width, so the point sits on one pixel");
        assert!(grid.iter().all(|line| line.len() == width && line.bytes().all(|b| b".dlc".contains(&b))), "{name}: the grid");
        let filled = |line: &str| line.bytes().filter(|&b| b != b'.').count();
        assert_eq!(filled(grid[0]), 1, "{name}: a 1 px point at the top");
        assert_eq!(grid[0].find('l'), Some(width / 2), "{name}: the point on the centre column");
        assert_eq!(filled(grid[grid.len() - 1]), 1, "{name}: a 1 px point at the bottom");
        width
    }

    #[test]
    fn the_masters_are_the_mark_on_the_pixel_grid() {
        for (grid, size) in MASTERS.iter().zip([16usize, 20, 24]) {
            assert_eq!(grid.len(), size);
            let width = the_grid_is_the_mark(grid, &format!("classic {size}"));
            assert_eq!(grid[size - 1].find('c'), Some(width / 2 - 1), "{size}: the core's point on its own axis, a cell left of the cap's");
            // The core starts two cells wide, so it never shows as a lone dot in the cap.
            let first = grid.iter().find(|line| line.contains('c')).unwrap();
            assert!(first.contains("cc"), "{size}: the core's first row {first}");
        }
    }

    /// Pixel's marks (derived from the vector in src/ui/pixelMark.ts, which src/ui/appIcons.test.ts checks; these are the same
    /// grids): each an evenly stepped diamond, every row one run symmetric about the apex's column, a one-cell point and tip,
    /// widening and then narrowing a cell a side at a time, the core's point inside the cap.
    #[test]
    fn pixel_is_an_evenly_stepped_diamond() {
        for grid in PIXEL_MASTERS {
            let name = format!("pixel {}x{}", grid.len(), grid[0].len());
            let width = the_grid_is_the_mark(grid, &name);
            let half: Vec<usize> = grid
                .iter()
                .map(|line| {
                    let (left, right) = (line.find(|c| c != '.').unwrap(), line.rfind(|c| c != '.').unwrap());
                    assert_eq!(left, width - 1 - right, "{name}: {line} is lopsided");
                    assert!(!line[left..=right].contains('.'), "{name}: {line} is one run");
                    (right - left) / 2
                })
                .collect();
            let top = half.iter().position(|&h| h == *half.iter().max().unwrap()).unwrap();
            assert_eq!(half[grid.len() - 2], 1, "{name}: the tip is one row");
            for r in 1..grid.len() {
                assert!(half[r].abs_diff(half[r - 1]) <= 1, "{name}: a cell a side at a time");
                assert!(if r <= top { half[r] >= half[r - 1] } else { half[r] <= half[r - 1] }, "{name}: widening, then narrowing");
            }
            let first = grid.iter().position(|line| line.contains('c')).unwrap();
            assert!(first > 0 && first <= top, "{name}: the core's point meets the cap");
        }
    }

    /// Pixel fits the icon and fills the height Classic does: exactly at 16, 24 and 36 px, within a tenth at the rest (5 px at
    /// most from 20 to 23 px, where the 5-wide mark is 16 px tall).
    #[test]
    fn pixel_fills_classics_box() {
        for size in 16u32..=256 {
            let (grid, cell) = master("pixel", size).unwrap();
            let (w, h) = (grid[0].len() as u32 * cell, grid.len() as u32 * cell);
            assert!(w <= size && h <= size, "pixel at {size} px is {w}x{h}");
            let ch = classic_box(size).1;
            assert!(h.abs_diff(ch) as f64 <= (ch as f64 / 10.0).max(5.0), "pixel at {size} px is {h} tall, Classic {ch}");
        }
        for size in [16, 24, 36] {
            let (grid, cell) = master("pixel", size).unwrap();
            assert!((grid.len() as u32 * cell).abs_diff(classic_box(size).1) <= 1, "pixel at {size} px");
        }
    }

    /// Pixel takes its marks at whole cells of 2 px or more; Classic, Flat and Glass take a master only at its own size.
    #[test]
    fn each_size_takes_its_own_master() {
        let pick = |style: &str, size: u32| master(style, size).map(|(grid, cell)| (grid.len() as u32, cell));
        for (size, wanted) in [(16, (8, 2)), (20, (8, 2)), (24, (12, 2)), (30, (12, 2)), (32, (16, 2)), (36, (16, 2)), (40, (12, 3)), (42, (12, 3)), (48, (16, 3)), (64, (16, 4)), (96, (16, 5)), (256, (16, 15))] {
            assert_eq!(pick("pixel", size), Some(wanted), "pixel at {size} px");
        }
        for style in ["classic", "flat", "glass"] {
            for size in [16, 20, 24] {
                assert_eq!(pick(style, size), Some((size, 1)), "{style} at {size} px");
            }
            for size in [32, 40, 48, 256] {
                assert_eq!(pick(style, size), None, "{style} at {size} px: the brand's shapes");
            }
        }
        // 24 px fills its height, and Pixel differs from Classic at every taskbar size.
        let rows = draw("pixel", COLOURS[0].1, 24).chunks_exact(24 * 4).filter(|row| row.chunks_exact(4).any(|p| p[3] == 255)).count();
        assert_eq!(rows, 24);
        for size in [16, 20, 24, 30, 36, 48] {
            assert_ne!(draw("pixel", COLOURS[0].1, size), draw("classic", COLOURS[0].1, size), "pixel and classic alike at {size} px");
        }
    }

    /// The window's big icon is the taskbar's own size at each scaling, which the .ico carries, so the taskbar never scales it.
    #[test]
    fn the_taskbar_gets_its_own_size() {
        for (dpi, size) in [(96, 24), (120, 30), (144, 36), (168, 42), (192, 48)] {
            assert_eq!(taskbar_size(dpi), size, "at {dpi} dpi");
            assert!(ICO_SIZES.contains(&size), "the .ico has {size} px");
        }
    }

    /// The .ico's images to 48 px are plain 32-bit bitmaps (header, BGRA bottom up, the clear mask) holding exactly what `draw`
    /// draws; bigger ones are PNG.
    #[test]
    fn small_icon_sizes_are_plain_bitmaps() {
        let word = |b: &[u8], at: usize| u32::from_le_bytes(b[at..at + 4].try_into().unwrap());
        for (style, light) in [("pixel", true), ("classic", false), ("flat", true), ("glass", true), ("glass", false)] {
            let faces = faces(style, &COLOURS[2], light);
            let ico = windows_icon(style, faces).unwrap();
            let count = u16::from_le_bytes([ico[4], ico[5]]) as usize;
            assert_eq!(count, ICO_SIZES.len());
            for i in 0..count {
                let entry = &ico[6 + 16 * i..][..16];
                let size = match entry[0] { 0 => 256, s => s as u32 };
                let image = &ico[word(entry, 12) as usize..][..word(entry, 8) as usize];
                if size > 48 {
                    assert_eq!(&image[..4], b"\x89PNG", "{style} {size} px is PNG");
                    continue;
                }
                assert_eq!((word(image, 0), word(image, 4), word(image, 8)), (40, size, size * 2), "{style} {size} px header");
                assert_eq!((u16::from_le_bytes([image[14], image[15]]), word(image, 16)), (32, 0), "{style} {size} px: 32-bit, uncompressed");
                let stride = size.div_ceil(32) * 4;
                assert_eq!(image.len() as u32, 40 + size * size * 4 + stride * size);
                let rgba = draw(style, faces, size);
                for y in 0..size {
                    for x in 0..size {
                        let want = &rgba[((y * size + x) * 4) as usize..][..4];
                        let got = &image[(40 + ((size - 1 - y) * size + x) * 4) as usize..][..4];
                        assert_eq!([got[2], got[1], got[0], got[3]], [want[0], want[1], want[2], want[3]], "{style} {size} px at {x},{y}");
                        let clear = image[(40 + size * size * 4 + (size - 1 - y) * stride + x / 8) as usize] & (0x80 >> (x % 8)) != 0;
                        assert_eq!(clear, want[3] == 0, "{style} {size} px mask at {x},{y}");
                    }
                }
            }
        }
    }

    /// The QA stand-in for the taskbar's mode takes only "light" and "dark".
    #[test]
    fn the_qa_taskbar_mode_is_light_or_dark_only() {
        assert_eq!(forced_from(Some("light")), Some(true));
        assert_eq!(forced_from(Some("dark")), Some(false));
        for other in [None, Some(""), Some("Light"), Some("1")] {
            assert_eq!(forced_from(other), None, "{other:?}");
        }
    }

    /// Windows switching light and dark while Flint is open: WM_SETTINGCHANGE "ImmersiveColorSet" sent to a real (message-only,
    /// never shown) window with the watcher on it. The mode is read through a stand-in for the registry, so the computer's own
    /// settings are never touched. A switch is reported once; the same mode again, another setting, or no name reads nothing.
    /// The report goes through `follow` as in the app, with a stand-in for applying: the window's ThemeChanged reporting the
    /// same switch (after it, before it, or at the same time) puts nothing on again. Destroying the window removes the watcher.
    #[cfg(windows)]
    #[test]
    fn a_mode_switch_message_puts_the_other_look_on() {
        use std::sync::atomic::{AtomicU8, AtomicUsize, Ordering};
        use std::sync::Arc;
        use windows_sys::Win32::UI::WindowsAndMessaging::{CreateWindowExW, DestroyWindow, SendMessageW, HWND_MESSAGE, WM_SETTINGCHANGE};
        let registry = Arc::new(AtomicU8::new(0)); // 0 dark, 1 light, 2 not set
        let reads = Arc::new(AtomicUsize::new(0));
        let seen = Arc::new(Mutex::new(Vec::new()));
        let puts = Arc::new(Mutex::new(Vec::new()));
        *APPLIED.lock().unwrap() = Some(("pixel-moss".into(), "icecream".into(), false));
        // `follow` as the app runs it, putting the look on through a stand-in that records it and updates APPLIED.
        let follow_now = {
            let (registry, puts) = (registry.clone(), puts.clone());
            move || {
                follow(
                    || registry.load(Ordering::SeqCst) == 1,
                    |id, theme, light| {
                        std::thread::sleep(std::time::Duration::from_millis(20));
                        puts.lock().unwrap().push(light);
                        *APPLIED.lock().unwrap() = Some((id.to_string(), theme.to_string(), light));
                        Ok(())
                    },
                )
            }
        };
        let watch = mode_watch::Watch {
            read: Box::new({
                let (registry, reads) = (registry.clone(), reads.clone());
                move || {
                    reads.fetch_add(1, Ordering::SeqCst);
                    match registry.load(Ordering::SeqCst) {
                        0 => Some(false),
                        1 => Some(true),
                        _ => None,
                    }
                }
            }),
            last: Mutex::new(Some(false)),
            changed: Box::new({
                let (seen, follow_now) = (seen.clone(), follow_now.clone());
                move |light| {
                    seen.lock().unwrap().push(light);
                    follow_now();
                }
            }),
            removed: Default::default(),
        };
        let wide = |s: &str| s.encode_utf16().chain([0]).collect::<Vec<u16>>();
        let class = wide("STATIC");
        // SAFETY: a message-only window of this thread, destroyed at the end; the strings outlive each call.
        unsafe {
            let hwnd = CreateWindowExW(0, class.as_ptr(), std::ptr::null(), 0, 0, 0, 0, 0, HWND_MESSAGE, std::ptr::null_mut(), std::ptr::null_mut(), std::ptr::null());
            assert!(!hwnd.is_null(), "a message-only window");
            let watch = mode_watch::install(hwnd, watch).expect("the watcher is on");
            let send = |area: Option<&str>| {
                let text = area.map(wide);
                SendMessageW(hwnd, WM_SETTINGCHANGE, 0, text.as_ref().map_or(0, |t| t.as_ptr() as isize));
            };
            send(Some("ImmersiveColorSet"));
            assert_eq!(*seen.lock().unwrap(), Vec::<bool>::new(), "still dark: nothing to do");
            registry.store(1, Ordering::SeqCst);
            send(Some("ImmersiveColorSet"));
            assert_eq!(*seen.lock().unwrap(), vec![true], "dark to light: the light look goes on");
            assert_eq!(*puts.lock().unwrap(), vec![true]);
            send(Some("ImmersiveColorSet"));
            assert_eq!(*seen.lock().unwrap(), vec![true], "light again: once only");
            assert!(!follow_now(), "ThemeChanged after it: the light look is already on");
            assert_eq!(*puts.lock().unwrap(), vec![true], "applied once");
            registry.store(0, Ordering::SeqCst);
            let before = reads.load(Ordering::SeqCst);
            send(Some("Environment"));
            send(None);
            assert_eq!(reads.load(Ordering::SeqCst), before, "other settings never read the mode");
            assert_eq!(*seen.lock().unwrap(), vec![true]);
            // ThemeChanged first, from two threads at once: one puts the dark look on, the other finds it on.
            let both = [follow_now.clone(), follow_now.clone()].map(std::thread::spawn);
            let did = both.map(|t| t.join().unwrap());
            assert_eq!(did.iter().filter(|&&d| d).count(), 1, "two reports at once: applied once ({did:?})");
            assert_eq!(*puts.lock().unwrap(), vec![true, false]);
            registry.store(2, Ordering::SeqCst);
            send(Some("ImmersiveColorSet"));
            assert_eq!(*seen.lock().unwrap(), vec![true], "Windows not saying keeps the look");
            registry.store(0, Ordering::SeqCst);
            send(Some("ImmersiveColorSet"));
            assert_eq!(*seen.lock().unwrap(), vec![true, false], "light to dark reported");
            assert_eq!(*puts.lock().unwrap(), vec![true, false], "then WM_SETTINGCHANGE: the dark look is already on");
            assert!(!watch.removed.load(Ordering::SeqCst));
            DestroyWindow(hwnd);
            assert!(watch.removed.load(Ordering::SeqCst), "WM_NCDESTROY removed the watcher");
        }
    }

    /// The picker's "On your taskbar" bitmap is the .ico's own frame at each taskbar size (read here straight from the .ico's
    /// bytes), and above 48 px the next larger frame, the one Windows shrinks.
    #[test]
    fn the_preview_is_the_icos_own_frame() {
        let word = |b: &[u8], at: usize| u32::from_le_bytes(b[at..at + 4].try_into().unwrap());
        for (style, colour, light) in [("pixel", &COLOURS[3], false), ("classic", &COLOURS[0], true), ("flat", &COLOURS[0], false), ("glass", &COLOURS[2], true)] {
            let faces = faces(style, colour, light);
            let ico = windows_icon(style, faces).unwrap();
            for size in [24, 30, 36, 42, 48] {
                let entry = (0..ICO_SIZES.len()).map(|i| &ico[6 + 16 * i..][..16]).find(|e| u32::from(e[0]) == size).unwrap();
                let image = &ico[word(entry, 12) as usize..][..word(entry, 8) as usize];
                let decoder = png::Decoder::new(std::io::Cursor::new(look_png(style, faces, size).unwrap()));
                let mut reader = decoder.read_info().unwrap();
                let mut rgba = vec![0; reader.output_buffer_size().unwrap()];
                let info = reader.next_frame(&mut rgba).unwrap();
                assert_eq!((info.width, info.height), (size, size), "{style} {size} px");
                for y in 0..size {
                    for x in 0..size {
                        let got = &rgba[((y * size + x) * 4) as usize..][..4];
                        let bgra = &image[(40 + ((size - 1 - y) * size + x) * 4) as usize..][..4];
                        assert_eq!(got, [bgra[2], bgra[1], bgra[0], bgra[3]], "{style} {size} px at {x},{y}");
                    }
                }
            }
            // Every scaling's own frame (225 % is 54 px), and between them the next larger one as it is.
            assert_eq!(ico_frame(&ico, 54).unwrap().0, 54, "225 %: its own frame");
            let (side, bigger) = ico_frame(&ico, 66).unwrap();
            assert_eq!(side, 72, "275 %: the 72 px frame");
            assert_eq!(look_png(style, faces, 66).unwrap(), bigger, "{style} at 66 px: that frame as it is");
        }
    }

    /// The preview's bar is the measured taskbar colour when it fits the mode, else Windows 11's default for it.
    #[test]
    fn the_preview_bar_is_the_measured_taskbar() {
        assert_eq!(bar_or_default(Some(0x000000), false), 0x000000);
        assert_eq!(bar_or_default(Some(0xeeeeee), true), 0xeeeeee);
        assert_eq!(bar_or_default(None, false), DARK_BAR);
        assert_eq!(bar_or_default(None, true), LIGHT_BAR);
        assert_eq!(bar_or_default(Some(0x000000), true), LIGHT_BAR, "a dark reading on a light taskbar: not the taskbar");
        assert_eq!(bar_or_default(Some(0xffffff), false), DARK_BAR);
        let mut bar = vec![0x101010u32; 70];
        bar.extend([0xff8800; 20]);
        bar.extend([0xffffff; 10]);
        assert_eq!(most_common(&bar), Some(0x101010));
        assert_eq!(most_common(&[0xff00_0000 | 0x202020; 4]), Some(0x202020), "the unused top byte is ignored");
        let noisy: Vec<u32> = (0..100).collect();
        assert_eq!(most_common(&noisy), None, "no colour is a quarter: a picture, not a bar");
        assert_eq!(most_common(&[]), None);
    }

    /// Masters are drawn cell for cell: every pixel is one of the three faces or clear, never a blend.
    #[test]
    fn the_masters_stay_sharp() {
        let faces = COLOURS[0].1;
        let sharp = |style: &str, size: u32| {
            for p in draw(style, faces, size).chunks_exact(4) {
                assert!(p[3] == 0 || (p[3] == 255 && faces.contains(&rgb(p))), "{style} at {size} px has a blended pixel");
            }
        };
        for size in [16u32, 20, 24, 30, 32, 36, 40, 42, 48, 64, 96, 128, 256] {
            sharp("pixel", size);
        }
        for size in [16u32, 20, 24] {
            sharp("classic", size);
        }
        let faces = super::faces("flat", &COLOURS[2], true).faces;
        for size in [16u32, 20, 24] {
            for p in draw("flat", faces, size).chunks_exact(4) {
                assert!(p[3] == 0 || (p[3] == 255 && faces.contains(&rgb(p))), "flat at {size} px has a blended pixel");
            }
        }
    }

    #[test]
    fn every_style_is_the_three_faced_mark() {
        for style in STYLES {
            for light in [false, true] {
                let paint = faces(style, &COLOURS[1], light);
                let (faces, alpha) = if *style == "glass" { (glass(paint).0, 1) } else { (paint.faces, 255) };
                assert!(faces[0] != faces[1] && faces[1] != faces[2] && faces[0] != faces[2], "{style}: three distinct faces");
                for size in [16, 64] {
                    let colours: std::collections::HashSet<u32> = draw(style, paint, size).chunks_exact(4).filter(|p| p[3] >= alpha).map(rgb).collect();
                    assert!(faces.iter().all(|f| colours.contains(f)), "{style} at {size} px: every face is drawn");
                }
            }
        }
        // Flat: the colour's own ink in three tints; Charcoal is the earlier Mono, white on a dark taskbar, ink on a light one.
        for colour in COLOURS {
            let flat = FLAT.iter().find(|f| f.0 == colour.0).unwrap();
            assert_eq!(faces("flat", colour, false).faces, flat.1);
            assert_eq!(faces("flat", colour, true).faces, flat.2);
        }
        assert_eq!(faces("flat", &COLOURS[7], false).faces, [0xa8a29c, 0xe6e1dc, 0xffffff]);
        assert_eq!(faces("flat", &COLOURS[7], true).faces, [0x5c534d, 0x857d76, 0x1c1714]);
        assert_eq!(FLAT.iter().map(|f| f.0).collect::<Vec<_>>(), COLOURS.iter().map(|c| c.0).collect::<Vec<_>>());
    }

    /// Glass: the faces see-through (the core the strongest), and a 1 px opaque edge in a lighter tint on a dark taskbar, a
    /// darker one on a light taskbar, down the right side of the cap from the point to its widest row.
    #[test]
    fn glass_is_see_through_with_a_crisp_edge() {
        let sum = |c: u32| (c >> 16 & 255) + (c >> 8 & 255) + (c & 255);
        for colour in COLOURS {
            for light in [false, true] {
                let paint = faces("glass", colour, light);
                let (shown, opacity, edge) = glass(paint);
                assert!(opacity[0] >= 150 && opacity[0] < opacity[1] && opacity.iter().all(|&a| a < 255), "{}: see-through", colour.0);
                assert!(light || opacity[2] >= 225, "{}: the core is near-solid on a dark bar, as in the approved sample", colour.0);
                let bar = if light { LIGHT_BAR } else { DARK_BAR };
                let classic = super::faces("classic", colour, light).faces;
                assert!(contrast(over(shown[2], opacity[2], bar), bar) >= 4.5, "{} light {light}: the core reads", colour.0);
                // The edge: Classic's light face 60 % (light bar) or 75 % (dark) toward white, as in the sample; lighter than the face.
                assert_eq!(edge, mix(classic[1], 0xffffff, if light { 0.6 } else { 0.75 }), "{} light {light}: the edge", colour.0);
                assert!(sum(edge) > sum(over(shown[1], opacity[1], bar)), "{} light {light}: a light edge", colour.0);
                for size in [16u32, 24, 30, 36, 48, 64] {
                    let pixels = draw("glass", paint, size);
                    let at = |x: u32, y: u32| &pixels[((y * size + x) * 4) as usize..][..4];
                    let edges: Vec<(u32, u32)> = (0..size).flat_map(|y| (0..size).map(move |x| (x, y))).filter(|&(x, y)| at(x, y)[3] == 255).collect();
                    assert_eq!(edges.is_empty(), size == 16, "{} {size} px: an edge (none at 16 px)", colour.0);
                    for &(x, y) in &edges {
                        assert_eq!(rgb(at(x, y)), edge, "{} {size} px: only the edge is opaque", colour.0);
                        assert!(x >= size / 2 - 1, "{} {size} px: the edge is on the right side ({x},{y})", colour.0);
                        assert!((x + 1..size).all(|r| at(r, y)[3] < 128), "{} {size} px: the edge is the outline", colour.0);
                    }
                    let rows: std::collections::HashSet<u32> = edges.iter().map(|e| e.1).collect();
                    assert_eq!(rows.len(), edges.len(), "{} {size} px: one edge pixel a row", colour.0);
                }
            }
        }
    }

    /// Every colour's Glass, as src/ui/appIcons.ts `glassLook` makes it (its test reads this table): faces, then the edge.
    const GLASS_LOOKS: &[(&str, bool, [u32; 3], u32)] = &[
        ("ember", false, [0xb45309, 0xdf8b2b, 0xfef3e2], 0xf6ddc1),
        ("ember", true, [0xb45309, 0xd97706, 0x2a211c], 0xf0c99b),
        ("icecream", false, [0xc95d6e, 0xe7909f, 0xfbf6ee], 0xf8dee3),
        ("icecream", true, [0xc95d6e, 0xe37c8e, 0x2a211c], 0xf4cbd2),
        ("moss", false, [0x34a47d, 0x74d1ae, 0xe6f1ec], 0xd6f2e7),
        ("moss", true, [0x267a5c, 0x34a47d, 0x2a211c], 0xaedbcb),
        ("bloodstone", false, [0xa22d36, 0xd67378, 0xf3e8e7], 0xf3d6d7),
        ("bloodstone", true, [0xa22d36, 0xcf5a60, 0x2a211c], 0xecbdbf),
        ("raspberry", false, [0xc1618f, 0xec96be, 0xf5ebef], 0xfae0ec),
        ("raspberry", true, [0xc1618f, 0xdc74a4, 0x2a211c], 0xf1c7db),
        ("dusk", false, [0x8569ab, 0xb69cd9, 0xede9f4], 0xeae2f4),
        ("dusk", true, [0x8569ab, 0xa98bd2, 0x2a211c], 0xddd1ed),
        ("aurora", false, [0x6675cb, 0x98a7f5, 0xe8eaf8], 0xe1e5fc),
        ("aurora", true, [0x6675cb, 0x8698f3, 0x2a211c], 0xcfd6fa),
        ("charcoal", false, [0x857d76, 0xb1aaa4, 0xf3ede5], 0xe8e6e4),
        ("charcoal", true, [0x6b645e, 0x8f8780, 0x1c1714], 0xd2cfcc),
    ];

    #[test]
    fn glass_on_a_dark_taskbar_is_the_approved_sample() {
        // Read from the approved styles4 sample sheet (48 px, #202020 bar): the core as it shows, and the 1 px edge.
        // Each face as it shows (dark face, light face, core) and the edge.
        let sample = [
            ("moss", [0x2c6f58, 0x62aa8f, 0xd2dcd8], 0xd6f2e7),
            ("ember", [0x793f12, 0xb57329, 0xe8decf], 0xf6ddc1),
            ("aurora", [0x4a5387, 0x7e89c6, 0xd4d6e2], 0xe1e5fc),
            ("charcoal", [0x5d5854, 0x918c87, 0xded9d1], 0xe8e6e4),
        ];
        let ch = |c: u32| [c >> 16 & 255, c >> 8 & 255, c & 255].map(|v| v as i32);
        let near = |a: u32, b: u32, by: i32| ch(a).iter().zip(ch(b)).all(|(x, y)| (x - y).abs() <= by);
        for (name, want, edge) in sample {
            let colour = COLOURS.iter().find(|c| c.0 == name).unwrap();
            let (faces, opacity, drawn) = glass(super::faces("glass", colour, false));
            for i in 0..3 {
                let shown = over(faces[i], opacity[i], DARK_BAR);
                assert!(near(shown, want[i], 3), "{name}: face {i} {shown:06x} vs the sample's {:06x}", want[i]);
            }
            assert!(near(drawn, edge, 2), "{name}: edge {drawn:06x} vs the sample's {edge:06x}");
        }
    }

    #[test]
    fn glass_on_a_light_taskbar_is_the_approved_sample() {
        // Read from the approved styles4 sample sheet (48 px, #f3f3f3 bar): each face as it shows, and the 1 px edge.
        let sample = [
            ("moss", [0x5b9983, 0x53b190, 0x3a322d], 0xaedbcb),
            ("ember", [0xc47d46, 0xdd8b2c, 0x3a322d], 0xf0c99b),
            ("aurora", [0x8b96d5, 0x97a7f3, 0x3a322d], 0xcfd6fa),
            ("charcoal", [0x8e8985, 0x9f9892, 0x2d2926], 0xd2cfcc),
        ];
        let ch = |c: u32| [c >> 16 & 255, c >> 8 & 255, c & 255].map(|v| v as i32);
        let near = |a: u32, b: u32, by: i32| ch(a).iter().zip(ch(b)).all(|(x, y)| (x - y).abs() <= by);
        for (name, want, edge) in sample {
            let colour = COLOURS.iter().find(|c| c.0 == name).unwrap();
            let (faces, opacity, drawn) = glass(super::faces("glass", colour, true));
            for i in 0..3 {
                let shown = over(faces[i], opacity[i], LIGHT_BAR);
                assert!(near(shown, want[i], 3), "{name}: face {i} {shown:06x} vs the sample's {:06x}", want[i]);
            }
            assert!(near(drawn, edge, 2), "{name}: edge {drawn:06x} vs the sample's {edge:06x}");
        }
    }

    #[test]
    fn glass_is_the_same_as_the_pickers() {
        assert_eq!(GLASS_LOOKS.len(), COLOURS.len() * 2);
        for &(id, light, want, edge) in GLASS_LOOKS {
            let colour = COLOURS.iter().find(|c| c.0 == id).unwrap();
            let (got, _, got_edge) = glass(super::faces("glass", colour, light));
            assert_eq!((got, got_edge), (want, edge), "{id} light {light}");
        }
    }

    /// Glass at 16, 20 and 24 px: the edge only on rows where the light face is 3 cells wide, so it never takes the face over.
    #[test]
    fn glass_edge_leaves_the_light_face_whole() {
        assert_eq!(master_edge_rows(MASTERS[0]), Vec::<usize>::new(), "no edge at 16 px: it would be a dash");
        assert_eq!(master_edge_rows(MASTERS[1]), vec![3, 4, 5, 6, 7]);
        for grid in MASTERS {
            for r in master_edge_rows(grid) {
                assert!(grid[r].trim_end_matches('.').ends_with("lll"), "{} px row {r}", grid.len());
            }
        }
    }

    /// Linux: the icon-theme override's files, under XDG_DATA_HOME (absolute) or ~/.local/share, written for a choice and
    /// taken away for the installed look.
    #[test]
    fn the_linux_icon_theme_override() {
        use std::ffi::OsString;
        let home = linux_icon_theme::data_home(None, Some(OsString::from("/home/u"))).unwrap();
        assert_eq!(home, PathBuf::from("/home/u/.local/share"));
        if cfg!(unix) {
            assert_eq!(linux_icon_theme::data_home(Some(OsString::from("/x/data")), Some(OsString::from("/home/u"))), Some(PathBuf::from("/x/data")));
        }
        assert_eq!(linux_icon_theme::data_home(Some(OsString::from("relative")), Some(OsString::from("/home/u"))), Some(home.clone()));
        assert_eq!(linux_icon_theme::data_home(None, None), None);
        let paths = linux_icon_theme::paths(&home);
        let rel: Vec<(String, u32)> = paths.iter().map(|(p, side)| (p.strip_prefix(&home).unwrap().to_string_lossy().replace('\\', "/"), *side)).collect();
        for (dir, side) in [("32x32", 32), ("128x128", 128), ("256x256@2", 512)] {
            assert!(rel.contains(&(format!("icons/hicolor/{dir}/apps/flint-app.png"), side)), "the package's {dir} ({rel:?})");
        }
        let root = std::env::temp_dir().join(format!("flint-icon-theme-test-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&root);
        assert!(linux_icon_theme::write(&root, "pixel", &COLOURS[2]).unwrap(), "written");
        for (file, side) in linux_icon_theme::paths(&root) {
            let bytes = std::fs::read(&file).unwrap();
            let info = png::Decoder::new(std::io::Cursor::new(bytes)).read_info().unwrap().info().clone();
            assert_eq!((info.width, info.height), (side, side), "{}", file.display());
        }
        assert!(!linux_icon_theme::write(&root, "pixel", &COLOURS[2]).unwrap(), "the same again: nothing to write");
        assert!(linux_icon_theme::write(&root, "classic", &COLOURS[0]).unwrap(), "the installed look takes it away");
        assert!(linux_icon_theme::paths(&root).iter().all(|(file, _)| !file.exists()));
        let _ = std::fs::remove_dir_all(&root);
    }

    #[test]
    fn the_choice_is_read_from_the_settings_and_unknown_ones_fall_back() {
        assert_eq!(chosen(&json!({})), "classic-theme");
        for (saved, now) in [
            ("pixel-moss", "pixel-moss"),
            ("flat-moss", "flat-moss"),
            ("glass-theme", "glass-theme"),
            ("glass-cream", "glass-icecream"),
            // Earlier builds' Mono, whatever colour its id named, is Flat in Charcoal (the same look).
            ("mono-charcoal", "flat-charcoal"),
            ("mono-cream", "flat-charcoal"),
            ("mono-theme", "flat-charcoal"),
            // The first 1.0.9 picker's ids, and the second's colour names: blueberry is Aurora (Blueberry), never Orange.
            ("snow", "classic-icecream"),
            ("midnight", "classic-charcoal"),
            ("flint", "classic-theme"),
            ("blueberry", "classic-aurora"),
            ("classic-blueberry", "classic-aurora"),
            ("classic-orange", "classic-ember"),
            ("pixel-mint", "pixel-moss"),
            ("classic-cherry", "classic-bloodstone"),
            ("classic-passionfruit", "classic-dusk"),
            // Unknown.
            ("../../evil", DEFAULT),
            ("pixel-../evil", DEFAULT),
            ("neon-moss", DEFAULT),
            ("glass-../evil", DEFAULT),
            ("classic-", DEFAULT),
        ] {
            assert_eq!(chosen(&json!({ "appIcon": saved })), now, "{saved}");
        }
        assert_eq!(chosen(&json!({ "appIcon": 3 })), DEFAULT);
        assert!(resolve("nope", "ember").is_err());
    }

    /// Match theme takes the launcher theme's colour (Ember's for one it doesn't know); only Classic in Ember is the installed icon.
    #[test]
    fn match_theme_follows_the_launcher() {
        assert_eq!(resolve("classic-theme", "bloodstone").unwrap(), ("classic", &COLOURS[3]));
        assert_eq!(resolve("pixel-theme", "icecream").unwrap(), ("pixel", &COLOURS[1]));
        assert_eq!(resolve("flat-theme", "unknown").unwrap().1 .0, "ember");
        assert_eq!(resolve("glass-theme", "charcoal").unwrap().1 .0, "ember", "Charcoal isn't a launcher theme");
        assert_eq!(resolve("mono-theme", "dusk").unwrap(), ("flat", &COLOURS[7]), "an old Mono id is Flat in Charcoal");
        assert_eq!(resolve("classic-moss", "bloodstone").unwrap().1 .0, "moss", "a colour picked stays");
        for (id, theme, yes) in [("classic-theme", "ember", true), ("classic-ember", "dusk", true), ("classic-theme", "dusk", false), ("pixel-ember", "ember", false), ("flat-theme", "ember", false), ("glass-ember", "ember", false)] {
            let (style, colour) = resolve(id, theme).unwrap();
            assert_eq!(installed(style, colour), yes, "{id} with {theme}");
        }
    }

    #[test]
    fn each_look_has_its_own_icon_file_in_the_data_folder() {
        let root = Path::new("C:/data");
        let file = |style: &str, light: bool, ico: &[u8]| icon_file(root, style, &COLOURS[1], light, ico);
        let name = file("pixel", true, b"one").file_name().unwrap().to_string_lossy().into_owned();
        assert!(name.starts_with("pixel-icecream-light-") && name.ends_with(".ico") && name.len() == "pixel-icecream-light-".len() + 12, "{name}");
        assert_eq!(file("pixel", true, b"one").parent().unwrap(), root.join("app-icons"));
        assert_eq!(file("pixel", true, b"one"), file("pixel", true, b"one"), "the same picture, the same name");
        assert_ne!(file("pixel", true, b"one"), file("pixel", true, b"two"), "a new recipe's picture never reuses an old name");
        assert_ne!(file("pixel", true, b"one"), file("pixel", false, b"one"));
        assert_ne!(file("pixel", false, b"one"), file("flat", false, b"one"));
    }

    /// Icon files are written whole (a temporary file renamed over), and pruning keeps only the one in use.
    #[test]
    fn icon_files_are_written_whole_and_old_ones_pruned() {
        let dir = std::env::temp_dir().join(format!("flint-appicon-prune-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&dir);
        let icons = dir.join("app-icons");
        write_whole(&icons.join("a.ico"), b"old").unwrap();
        write_whole(&icons.join("a.ico"), b"new").unwrap();
        assert_eq!(std::fs::read(icons.join("a.ico")).unwrap(), b"new");
        assert!(std::fs::read_dir(&icons).unwrap().flatten().all(|e| !e.file_name().to_string_lossy().ends_with(".tmp")), "no temporary file left");

        // Files changed 1 to 9 minutes ago (old-1 the newest), one just now, the shortcuts' icon, the window's look, a leftover
        // temporary file and someone else's file.
        let now = std::time::SystemTime::now();
        let ago = |minutes: u64| now - std::time::Duration::from_secs(60 * minutes);
        let put = |name: &str, minutes: u64| {
            std::fs::write(icons.join(name), b"x").unwrap();
            std::fs::File::options().write(true).open(icons.join(name)).unwrap().set_modified(ago(minutes)).unwrap();
        };
        for minutes in 1..=7 {
            put(&format!("old-{minutes}.ico"), minutes);
        }
        put("shortcuts.ico", 9);
        put("pixel-moss-dark-0badf00d.ico", 9);
        put("half.ico.1-0.tmp", 9);
        put("notes.txt", 9);
        std::fs::write(icons.join("fresh.ico"), b"x").unwrap();
        let shortcuts = icons.join("shortcuts.ico");
        prune(&dir, &[shortcuts.as_path()], &["pixel-moss-dark-".to_string()], now);
        let mut left: Vec<String> = std::fs::read_dir(&icons).unwrap().flatten().map(|e| e.file_name().to_string_lossy().into_owned()).collect();
        left.sort();
        assert_eq!(
            left,
            ["a.ico", "fresh.ico", "notes.txt", "old-1.ico", "old-2.ico", "old-3.ico", "old-4.ico", "pixel-moss-dark-0badf00d.ico", "shortcuts.ico"],
            "in use, the window's look, the last 30 s and the newest four of the rest stay"
        );
        let _ = std::fs::remove_dir_all(&dir);
    }

    /// Background icon jobs run one at a time, and an older one is dropped once a newer one is asked for.
    #[test]
    fn the_latest_icon_job_wins() {
        let jobs = Latest::new();
        let (first, second) = (jobs.ticket(), jobs.ticket());
        assert_eq!(jobs.run(first, || "old"), None, "a newer job was asked for: the older one is dropped");
        assert_eq!(jobs.run(second, || "new"), Some("new"));
        let third = jobs.ticket();
        assert_eq!(jobs.run(third, || 3), Some(3));
    }

    /// By hand: this PC's taskbar colour as the preview reads it (a read-only copy of the screen; no setting is touched).
    /// `cargo test appicon::tests::measure_this_taskbar -- --ignored --nocapture`
    #[cfg(windows)]
    #[test]
    #[ignore]
    fn measure_this_taskbar() {
        let light = registry_mode().unwrap_or(false);
        let measured = measured_taskbar().map(|c| format!("#{c:06x}"));
        println!("taskbar: {} mode, measured {measured:?}, preview bar #{:06x}", if light { "light" } else { "dark" }, taskbar_bar(light));
    }

    /// Classic beside Glass for the owner: a row per colour; on the dark taskbar, then the light one, at 16, 24, 30 and 48 px, each
    /// size Classic then Glass, in 56 px cells. Written where FLINT_GLASS_COMPARE says. Run by hand with `-- --ignored`.
    #[test]
    #[ignore]
    fn write_the_glass_comparison() {
        let Some(out) = std::env::var_os("FLINT_GLASS_COMPARE") else { return };
        let sizes = [16u32, 24, 30, 48];
        let cell = 56u32;
        let (cols, rows) = (2 * sizes.len() as u32 * 2, COLOURS.len() as u32);
        let (w, h) = (cols * cell, rows * cell);
        let mut sheet = vec![0u8; (w * h * 4) as usize];
        for (ci, colour) in COLOURS.iter().enumerate() {
            for (li, light) in [false, true].into_iter().enumerate() {
                let bar = if light { LIGHT_BAR } else { DARK_BAR };
                for (zi, &size) in sizes.iter().enumerate() {
                    for (si, style) in ["classic", "glass"].into_iter().enumerate() {
                        let icon = draw(style, super::faces(style, colour, light), size);
                        let (cx, cy) = (((li * sizes.len() + zi) * 2 + si) as u32 * cell, ci as u32 * cell);
                        for y in 0..cell {
                            for x in 0..cell {
                                let mut px = [(bar >> 16) as u8, (bar >> 8) as u8, bar as u8];
                                let (ix, iy) = (x as i32 - ((cell - size) / 2) as i32, y as i32 - ((cell - size) / 2) as i32);
                                if ix >= 0 && iy >= 0 && (ix as u32) < size && (iy as u32) < size {
                                    let p = &icon[((iy as u32 * size + ix as u32) * 4) as usize..][..4];
                                    let a = u32::from(p[3]);
                                    for k in 0..3 {
                                        px[k] = ((u32::from(p[k]) * a + u32::from(px[k]) * (255 - a) + 127) / 255) as u8;
                                    }
                                }
                                let at = (((cy + y) * w + cx + x) * 4) as usize;
                                sheet[at..at + 4].copy_from_slice(&[px[0], px[1], px[2], 255]);
                            }
                        }
                    }
                }
            }
        }
        let mut bytes = Vec::new();
        {
            let mut encoder = png::Encoder::new(&mut bytes, w, h);
            encoder.set_color(png::ColorType::Rgba);
            encoder.set_depth(png::BitDepth::Eight);
            let mut writer = encoder.write_header().unwrap();
            writer.write_image_data(&sheet).unwrap();
            writer.finish().unwrap();
        }
        std::fs::write(out, bytes).unwrap();
    }

    /// The taskbar sheet for review: every style and colour on Windows 11's light and dark taskbars at 16, 20, 24, 30, 36 and 48 px,
    /// written where FLINT_ICON_SHEET says. Run by hand: `cargo test appicon -- --ignored`.
    #[test]
    #[ignore]
    fn write_the_taskbar_sheet() {
        let Some(out) = std::env::var_os("FLINT_ICON_SHEET") else { return };
        let sizes = [16u32, 20, 24, 30, 36, 48];
        let cell = 56u32;
        let (cols, rows) = (COLOURS.len() as u32 * 2, STYLES.len() as u32 * sizes.len() as u32);
        let (w, h) = (cols * cell, rows * cell);
        let mut sheet = vec![0u8; (w * h * 4) as usize];
        for (si, style) in STYLES.iter().enumerate() {
            for (zi, &size) in sizes.iter().enumerate() {
                for (ci, colour) in COLOURS.iter().enumerate() {
                    for (li, (faces, bar)) in [(faces(style, colour, true), LIGHT_BAR), (faces(style, colour, false), DARK_BAR)].into_iter().enumerate() {
                        let (cx, cy) = ((ci as u32 * 2 + li as u32) * cell, (si as u32 * sizes.len() as u32 + zi as u32) * cell);
                        let icon = draw(style, faces, size);
                        for y in 0..cell {
                            for x in 0..cell {
                                let mut px = [(bar >> 16) as u8, (bar >> 8) as u8, bar as u8];
                                let (ix, iy) = (x as i32 - ((cell - size) / 2) as i32, y as i32 - ((cell - size) / 2) as i32);
                                if ix >= 0 && iy >= 0 && (ix as u32) < size && (iy as u32) < size {
                                    let p = &icon[((iy as u32 * size + ix as u32) * 4) as usize..][..4];
                                    let a = u32::from(p[3]);
                                    for k in 0..3 {
                                        px[k] = ((u32::from(p[k]) * a + u32::from(px[k]) * (255 - a) + 127) / 255) as u8;
                                    }
                                }
                                let at = (((cy + y) * w + cx + x) * 4) as usize;
                                sheet[at..at + 4].copy_from_slice(&[px[0], px[1], px[2], 255]);
                            }
                        }
                    }
                }
            }
        }
        let mut bytes = Vec::new();
        {
            let mut encoder = png::Encoder::new(&mut bytes, w, h);
            encoder.set_color(png::ColorType::Rgba);
            encoder.set_depth(png::BitDepth::Eight);
            let mut writer = encoder.write_header().unwrap();
            writer.write_image_data(&sheet).unwrap();
            writer.finish().unwrap();
        }
        std::fs::write(out, bytes).unwrap();
        // The Windows icons themselves, for a real taskbar check, where FLINT_ICON_FILES says.
        if let Some(dir) = std::env::var_os("FLINT_ICON_FILES") {
            let dir = Path::new(&dir);
            std::fs::create_dir_all(dir).unwrap();
            for style in STYLES {
                for colour in COLOURS.iter() {
                    for light in [true, false] {
                        let ico = windows_icon(style, faces(style, colour, light)).unwrap();
                        let file = icon_file(dir, style, colour, light, &ico);
                        std::fs::create_dir_all(file.parent().unwrap()).unwrap();
                        std::fs::write(file, ico).unwrap();
                    }
                }
            }
        }
    }

    /// Only shortcuts that open Flint's program change, the default puts the program's own icon back, and a shortcut of
    /// Flint's that Windows won't let change is reported (the others still change).
    #[cfg(windows)]
    #[test]
    fn only_flints_shortcuts_change_their_icon() {
        let dir = TestDir::new();
        let exe = dir.0.join("Flint Client").join("flint-app.exe");
        let other = dir.0.join("Other").join("other.exe");
        for file in [&exe, &other] {
            std::fs::create_dir_all(file.parent().unwrap()).unwrap();
            std::fs::write(file, b"MZ").unwrap();
        }
        let menu = dir.0.join("Programs");
        std::fs::create_dir_all(menu.join("Group")).unwrap();
        let ours = menu.join("Flint Client.lnk");
        let grouped = menu.join("Group").join("Flint Client.lnk");
        let theirs = menu.join("Other.lnk");
        shortcuts::make_link(&ours, &exe);
        shortcuts::make_link(&grouped, &exe);
        shortcuts::make_link(&theirs, &other);
        let links = shortcuts::links_in(&[menu.clone()]);
        assert_eq!(links.len(), 3, "{links:?}");

        let icon = icon_on_disk(&dir.0, "pixel", &COLOURS[1], true).unwrap();
        let name = icon.file_name().unwrap().to_string_lossy().into_owned();
        assert!(icon.parent().unwrap().ends_with("app-icons") && name.starts_with("pixel-icecream-light-") && name.ends_with(".ico"), "{icon:?}");
        assert_eq!(shortcuts::retarget(&links, &exe, Some(&icon)).unwrap(), 2);
        assert!(shortcuts::icon_of(&ours).eq_ignore_ascii_case(&icon.to_string_lossy()), "{}", shortcuts::icon_of(&ours));
        assert!(shortcuts::icon_of(&grouped).eq_ignore_ascii_case(&icon.to_string_lossy()));
        assert_eq!(shortcuts::icon_of(&theirs), "", "another program's shortcut keeps its icon");
        assert_eq!(shortcuts::retarget(&links, &exe, Some(&icon)).unwrap(), 0, "nothing to do the second time");

        assert_eq!(shortcuts::retarget(&links, &exe, None).unwrap(), 2);
        assert!(shortcuts::icon_of(&ours).eq_ignore_ascii_case(&exe.to_string_lossy()), "{}", shortcuts::icon_of(&ours));
        assert_eq!(shortcuts::retarget(&links, &exe, None).unwrap(), 0);

        // A read-only shortcut of Flint's: the error reaches the caller; the other one still changes.
        let mut readonly = std::fs::metadata(&grouped).unwrap().permissions();
        readonly.set_readonly(true);
        std::fs::set_permissions(&grouped, readonly.clone()).unwrap();
        let result = shortcuts::retarget(&links, &exe, Some(&icon));
        assert!(result.is_err(), "{result:?}");
        assert!(shortcuts::icon_of(&ours).eq_ignore_ascii_case(&icon.to_string_lossy()));
        #[allow(clippy::permissions_set_readonly_false)]
        readonly.set_readonly(false);
        std::fs::set_permissions(&grouped, readonly).unwrap();
    }
}
