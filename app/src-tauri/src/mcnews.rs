//! Minecraft's own news and Java Edition patch notes for the News page (1.0.9), from Mojang's launcher content feed: the
//! same public files the official launcher reads (`launchercontent.mojang.com/v2/news.json`, `javaPatchNotes.json`, and
//! one `javaPatchNotes/<id>.json` per note). Flint fetches them (never the window), checks every field and leaves out an
//! entry that fails a check (never repairs one), and keeps the last good answer for offline use. A note's body is HTML;
//! Flint turns it into plain blocks (headings, paragraphs, list items) so the page only ever shows text.

use crate::core::*;
use serde_json::{json, Value};
use sha2::Digest;
use std::collections::HashSet;
use std::path::{Path, PathBuf};
use std::sync::Mutex;
use std::time::Duration;
use tauri::{AppHandle, Emitter, Manager, State};

const BASE: &str = "https://launchercontent.mojang.com";
const NEWS_URL: &str = "https://launchercontent.mojang.com/v2/news.json";
const PATCHES_URL: &str = "https://launchercontent.mojang.com/v2/javaPatchNotes.json";
/// How many Java news articles and patch notes the page is given (newest first).
const NEWS_MAX: usize = 30;
const PATCHES_MAX: usize = 80;
/// A note's body bigger than this is not read (the biggest real ones are about 300 KB).
const BODY_MAX: usize = 2 * 1024 * 1024;
const BLOCKS_MAX: usize = 4000;

/// A feed text the page may show: line breaks kept as `\n` (a summary's paragraphs), any other control character (a tab)
/// made a space, trimmed, and cut at `max` characters on a word with "…" (review v5, P2-8: trimmed, never dropped).
/// None only when nothing is left.
fn feed_text(value: &Value, max: usize) -> Option<String> {
    let text: String = value.as_str()?.replace("\r\n", "\n").replace('\r', "\n").chars().map(|c| if c.is_control() && c != '\n' { ' ' } else { c }).collect();
    let text = text.trim();
    if text.is_empty() {
        return None;
    }
    if text.chars().count() <= max {
        return Some(text.to_owned());
    }
    let cut: String = text.chars().take(max.saturating_sub(1)).collect();
    let cut = match cut.rfind(char::is_whitespace) {
        Some(at) if at > cut.len() / 2 => &cut[..at],
        _ => cut.as_str(),
    };
    Some(format!("{}…", cut.trim_end_matches(|c: char| c.is_whitespace() || ",;:-–".contains(c))))
}

/// A picture on Mojang's content host: only a `/v2/images/...` path of plain characters, made absolute.
fn feed_image(value: &Value) -> Option<String> {
    let path = value["url"].as_str()?;
    let ok = path.starts_with("/v2/images/") && path.len() <= 300 && !path.contains("..") && path.bytes().all(|b| b.is_ascii_alphanumeric() || b"/._-".contains(&b));
    ok.then(|| format!("{BASE}{path}"))
}

/// A day the feed gives (`2026-12-17` or `2026-12-17T14:36:40.000Z`): kept as given when it starts with a real date.
fn feed_date(value: &Value) -> Option<String> {
    let d = value.as_str()?;
    let b = d.as_bytes();
    if d.len() > 40 || b.len() < 10 || b[4] != b'-' || b[7] != b'-' || !d.is_ascii() {
        return None;
    }
    let num = |from: usize, to: usize| d[from..to].parse::<u32>().ok().filter(|_| d[from..to].bytes().all(|c| c.is_ascii_digit()));
    let (Some(year), Some(month), Some(day)) = (num(0, 4), num(5, 7), num(8, 10)) else { return None };
    let tail_ok = d.len() == 10 || (b[10] == b'T' && d[10..].bytes().all(|c| c.is_ascii_digit() || b"T:.Z+-".contains(&c)));
    ((2009..=2999).contains(&year) && (1..=12).contains(&month) && (1..=31).contains(&day) && tail_ok).then(|| d.to_owned())
}

/// An article's page: only https on minecraft.net.
fn article_link(value: &Value) -> Option<String> {
    let link = value.as_str()?;
    let url = url::Url::parse(link).ok()?;
    let host = url.host_str()?;
    (url.scheme() == "https" && (host == "www.minecraft.net" || host == "minecraft.net") && link.len() <= 400).then(|| url.to_string())
}

/// An id of plain characters (a news article's hash, a patch note's `26-4-1`).
fn feed_id(value: &Value, max: usize) -> Option<String> {
    let id = value.as_str()?;
    (!id.is_empty() && id.len() <= max && id.bytes().all(|b| b.is_ascii_alphanumeric() || b"._-".contains(&b)) && !id.starts_with('.')).then(|| id.to_owned())
}

/// A spin-off's article that the feed also files under Java (Dungeons, Legends, Education): not news for this client.
/// Mojang's cross-edition drops ("Minecraft for Windows", listed for Java too) are kept: the official launcher shows them.
fn spin_off(category: &Value) -> bool {
    let c = category.as_str().unwrap_or_default().to_ascii_lowercase();
    ["dungeons", "legends", "education", "earth", "story mode"].iter().any(|k| c.contains(k))
}

/// Java Edition's news from the launcher feed (an entry whose `newsType` lists "Java", spin-offs left out), newest
/// first, one per id.
pub fn java_news(feed: &Value) -> Vec<Value> {
    let mut out: Vec<Value> = feed["entries"]
        .as_array()
        .map(|list| {
            list.iter()
                .take(1000)
                .filter(|e| e["newsType"].as_array().is_some_and(|t| t.iter().any(|k| k == "Java")) && !spin_off(&e["category"]))
                .filter_map(|e| {
                    let id = feed_id(&e["id"], 100)?;
                    let title = feed_text(&e["title"], 140)?;
                    let date = feed_date(&e["date"])?;
                    let category = feed_text(&e["category"], 60).unwrap_or_default();
                    let tag = feed_text(&e["tag"], 40).unwrap_or_default();
                    let text = feed_text(&e["text"], 800).unwrap_or_default();
                    let image = feed_image(&e["newsPageImage"]).or_else(|| feed_image(&e["playPageImage"]));
                    let url = article_link(&e["readMoreLink"]);
                    Some(json!({ "id": id, "title": title, "date": date, "category": category, "tag": tag, "text": text, "image": image, "url": url }))
                })
                .collect()
        })
        .unwrap_or_default();
    newest_first(&mut out);
    out.truncate(NEWS_MAX);
    out
}

/// Java Edition's patch notes (releases and snapshots), newest first, one per id.
pub fn patch_notes(feed: &Value) -> Vec<Value> {
    let mut out: Vec<Value> = feed["entries"]
        .as_array()
        .map(|list| {
            list.iter()
                .take(5000)
                .filter_map(|e| {
                    let id = feed_id(&e["id"], 64)?;
                    let title = feed_text(&e["title"], 140)?;
                    let version = feed_text(&e["version"], 40).filter(|v| v.bytes().all(|b| b.is_ascii_alphanumeric() || b" ._-".contains(&b)))?;
                    let kind = match e["type"].as_str()? {
                        "release" => "release",
                        "snapshot" => "snapshot",
                        _ => return None,
                    };
                    let date = feed_date(&e["date"])?;
                    let summary = feed_text(&e["shortText"], 1200).unwrap_or_default();
                    let image = feed_image(&e["image"]);
                    Some(json!({ "id": id, "title": title, "version": version, "type": kind, "date": date, "summary": summary, "image": image }))
                })
                .collect()
        })
        .unwrap_or_default();
    newest_first(&mut out);
    out.truncate(PATCHES_MAX);
    out
}

fn newest_first(list: &mut Vec<Value>) {
    list.sort_by(|a, b| b["date"].as_str().cmp(&a["date"].as_str()));
    let mut seen = std::collections::HashSet::new();
    list.retain(|e| seen.insert(e["id"].as_str().unwrap_or_default().to_owned()));
}

// ---------- a note's body: HTML to plain blocks ----------

fn entity(name: &str) -> Option<char> {
    if let Some(num) = name.strip_prefix('#') {
        let code = match num.strip_prefix(['x', 'X']) {
            Some(hex) => u32::from_str_radix(hex, 16).ok()?,
            None => num.parse().ok()?,
        };
        return char::from_u32(code).filter(|c| !c.is_control() || *c == '\n');
    }
    Some(match name {
        "amp" => '&',
        "lt" => '<',
        "gt" => '>',
        "quot" => '"',
        "apos" => '\'',
        "nbsp" => ' ',
        "ndash" => '–',
        "mdash" => '—',
        "lsquo" => '‘',
        "rsquo" => '’',
        "ldquo" => '“',
        "rdquo" => '”',
        "hellip" => '…',
        "times" => '×',
        "rarr" => '→',
        "larr" => '←',
        "deg" => '°',
        "middot" => '·',
        "bull" => '•',
        "copy" => '©',
        "reg" => '®',
        "trade" => '™',
        _ => return None,
    })
}

struct Blocks {
    out: Vec<Value>,
    text: String,
    /// What the text being read is: "h" (h1, h2), "s" (h3 and smaller), "li", or "p".
    kind: &'static str,
    depth: usize,
}

impl Blocks {
    fn flush(&mut self) {
        let text = self.text.split_whitespace().collect::<Vec<_>>().join(" ");
        self.text.clear();
        if text.is_empty() || self.out.len() >= BLOCKS_MAX {
            return;
        }
        let text: String = text.chars().take(4000).collect();
        let block = match self.kind {
            "li" => json!({ "t": "li", "text": text, "depth": self.depth.clamp(1, 4) }),
            kind => json!({ "t": kind, "text": text }),
        };
        self.out.push(block);
    }
}

/// A patch note's HTML as plain blocks: `{t: "h" | "s" | "p", text}` and `{t: "li", text, depth}`. Tags only shape the
/// blocks; links keep their text; scripts, styles and pictures are left out; entities are decoded.
pub fn note_blocks(html: &str) -> Vec<Value> {
    let mut b = Blocks { out: Vec::new(), text: String::new(), kind: "p", depth: 0 };
    let mut rest = html;
    while !rest.is_empty() {
        if let Some(after) = rest.strip_prefix('<') {
            if let Some(body) = after.strip_prefix("!--") {
                rest = body.find("-->").map(|i| &body[i + 3..]).unwrap_or("");
                continue;
            }
            // The tag runs to the first '>' outside quotes.
            let mut quote: Option<char> = None;
            let mut end = None;
            for (i, c) in after.char_indices() {
                match (quote, c) {
                    (Some(q), c) if c == q => quote = None,
                    (Some(_), _) => {}
                    (None, '"' | '\'') => quote = Some(c),
                    (None, '>') => {
                        end = Some(i);
                        break;
                    }
                    _ => {}
                }
            }
            let Some(end) = end else { break };
            let tag = &after[..end];
            rest = &after[end + 1..];
            let closing = tag.starts_with('/');
            let name: String = tag.trim_start_matches('/').chars().take_while(|c| c.is_ascii_alphanumeric()).collect::<String>().to_ascii_lowercase();
            match name.as_str() {
                "script" | "style" | "noscript" | "iframe" | "svg" if !closing => {
                    let close = format!("</{name}");
                    let lower = rest.to_ascii_lowercase();
                    rest = lower.find(&close).map(|i| &rest[i..]).unwrap_or("");
                }
                "h1" | "h2" | "h3" | "h4" | "h5" | "h6" => {
                    b.flush();
                    b.kind = if closing { "p" } else if name == "h1" || name == "h2" { "h" } else { "s" };
                }
                "ul" | "ol" => {
                    b.flush();
                    b.depth = if closing { b.depth.saturating_sub(1) } else { b.depth + 1 };
                    b.kind = if b.depth > 0 { "li" } else { "p" };
                }
                "li" => {
                    b.flush();
                    b.kind = if b.depth > 0 { "li" } else { "p" };
                }
                "p" | "div" | "blockquote" | "tr" | "table" | "section" | "article" | "pre" | "hr" => {
                    b.flush();
                    if b.kind != "li" || b.depth == 0 {
                        b.kind = "p";
                    }
                }
                "br" => b.text.push(' '),
                "td" | "th" => b.text.push(' '),
                _ => {}
            }
            continue;
        }
        let next = rest.find('<').unwrap_or(rest.len());
        let chunk = &rest[..next];
        rest = &rest[next..];
        let mut chars = chunk.char_indices().peekable();
        while let Some((i, c)) = chars.next() {
            if c == '&' {
                if let Some(semi) = chunk[i + 1..].find(';').filter(|s| *s <= 10) {
                    if let Some(decoded) = entity(&chunk[i + 1..i + 1 + semi]) {
                        b.text.push(decoded);
                        while chars.peek().is_some_and(|(j, _)| *j <= i + 1 + semi) {
                            chars.next();
                        }
                        continue;
                    }
                }
            }
            b.text.push(if c.is_control() { ' ' } else { c });
        }
    }
    b.flush();
    b.out
}

// ---------- fetching: the saved answer first, the feed read quietly behind it ----------

/// How often the launcher reads the feeds again while it runs (and how long a saved answer counts as current).
pub const REFRESH_EVERY: Duration = Duration::from_secs(30 * 60);
/// The first read after start waits this long, so it never competes with the window opening.
const FIRST_READ_AFTER: Duration = Duration::from_secs(4);
/// A read that failed this recently isn't tried again for the page (it shows the saved copy, marked offline).
const RETRY_AFTER_FAILURE: u64 = 60;
/// The event the page listens for: a new answer is in the cache (or, after the page's own read failed, that the copy it
/// shows is the saved one).
pub const UPDATED_EVENT: &str = "mc-news-updated";

/// The refresh period: 30 minutes; a development build run for QA may shorten it (`FLINT_QA_NEWS_REFRESH_SECS`, 5 s or
/// more) to watch the timer fire.
fn refresh_every() -> Duration {
    if cfg!(debug_assertions) {
        if let Some(secs) = std::env::var("FLINT_QA_NEWS_REFRESH_SECS").ok().and_then(|v| v.parse::<u64>().ok()).filter(|s| *s >= 5) {
            return Duration::from_secs(secs);
        }
    }
    REFRESH_EVERY
}

/// One of the two feeds the page lists.
pub struct Feed {
    url: &'static str,
    file: &'static str,
    context: &'static str,
    pick: fn(&Value) -> Vec<Value>,
}

pub static NEWS: Feed = Feed { url: NEWS_URL, file: "mc-news.json", context: "Minecraft news", pick: java_news };
pub static NOTES: Feed = Feed { url: PATCHES_URL, file: "mc-patch-notes.json", context: "Patch notes", pick: patch_notes };

/// One feed read at a time, so the page and the timer never fetch (and write) the same file at once.
static READING: tokio::sync::Mutex<()> = tokio::sync::Mutex::const_new(());
/// When each feed's last read failed (seconds), so a page reload offline doesn't start another read at once.
static FAILED_AT: Mutex<Vec<(&'static str, u64)>> = Mutex::new(Vec::new());

fn failed_recently(file: &str, now: u64) -> bool {
    FAILED_AT.lock().map(|f| f.iter().any(|(name, at)| *name == file && now.saturating_sub(*at) < RETRY_AFTER_FAILURE)).unwrap_or(false)
}

fn note_failure(file: &'static str, failed: bool) {
    if let Ok(mut list) = FAILED_AT.lock() {
        list.retain(|(name, _)| *name != file);
        if failed {
            list.push((file, now_secs()));
        }
    }
}

fn cache_file(state: &AppState, name: &str) -> PathBuf {
    state.paths.cache().join(name)
}

/// A saved answer read less than `every` ago (a clock that went backwards makes it stale, never fresh).
pub fn is_fresh_within(fetched_at: u64, now: u64, every: Duration) -> bool {
    now >= fetched_at && now - fetched_at < every.as_secs()
}

/// `is_fresh_within` the normal 30 minutes.
#[cfg(test)]
pub fn is_fresh(fetched_at: u64, now: u64) -> bool {
    is_fresh_within(fetched_at, now, REFRESH_EVERY)
}

/// What a feed read comes to: the new entries (to be saved) when there are any, otherwise the saved answer marked offline,
/// otherwise the error. `Ok((answer, save))`.
pub fn settle(fetched: CmdResult<Vec<Value>>, cached: Option<Value>, now: u64, context: &str) -> CmdResult<(Value, bool)> {
    let error = match fetched {
        Ok(entries) if !entries.is_empty() => return Ok((json!({ "source": "mojang", "entries": entries, "fetchedAt": now, "offline": false }), true)),
        Ok(_) => format!("{context}: the feed had nothing Flint could show"),
        Err(error) => error,
    };
    match usable(cached) {
        Some(mut cache) => {
            cache["offline"] = json!(true);
            Ok((cache, false))
        }
        None => Err(error),
    }
}

/// Flint's own saved answer with something in it.
fn usable(cached: Option<Value>) -> Option<Value> {
    cached.filter(|c| c["source"] == "mojang" && c["entries"].as_array().is_some_and(|e| !e.is_empty()))
}

/// Writes `value` as JSON beside `path` under a name no other write uses, then renames it over `path`, so two writes never
/// share a half-written file and the saved copy is always a whole one (review v5, P2-4).
pub fn write_json_unique(path: &Path, value: &Value) -> CmdResult<()> {
    let bytes = serde_json::to_vec(value).map_err(|e| e.to_string())?;
    write_unique(path, &bytes).map_err(|e| format!("Couldn't keep the news for offline use: {e}"))
}

/// `bytes` written beside `path` under a name no other write uses, flushed, then renamed over `path` (for the saved
/// answers and the pictures alike: review v6, P2-A).
fn write_unique(path: &Path, bytes: &[u8]) -> std::io::Result<()> {
    use std::io::Write;
    let name = path.file_name().and_then(|n| n.to_str()).ok_or_else(|| std::io::Error::other("invalid file name"))?;
    let parent = path.parent().ok_or_else(|| std::io::Error::other("invalid file name"))?;
    std::fs::create_dir_all(parent)?;
    let tmp = parent.join(format!(".{name}.{}.tmp", random_hex(6)));
    let done = (|| {
        let mut file = std::fs::File::create(&tmp)?;
        file.write_all(bytes)?;
        file.sync_all()?;
        drop(file);
        std::fs::rename(&tmp, path)
    })();
    if done.is_err() {
        let _ = std::fs::remove_file(&tmp);
    }
    done
}

/// Reads `feed` now, one read at a time; a new answer is saved. `Ok((answer, new))`; the answer has Mojang's picture
/// addresses (the page's come from `local_images`). A read that finds a just-saved current answer uses it.
async fn read_feed(state: &AppState, feed: &'static Feed) -> CmdResult<(Value, bool)> {
    let _one = READING.lock().await;
    let path = cache_file(state, feed.file);
    let cached = usable(read_json_opt::<Value>(&path));
    if let Some(cache) = cached.as_ref().filter(|c| is_fresh_within(c["fetchedAt"].as_u64().unwrap_or(0), now_secs(), refresh_every())) {
        return Ok((cache.clone(), false));
    }
    let fetched = get_json(&state.http, feed.url, feed.context).await.map(|answer| (feed.pick)(&answer));
    note_failure(feed.file, fetched.as_ref().map_or(true, |e| e.is_empty()));
    let (answer, save) = settle(fetched, cached, now_secs(), feed.context)?;
    if save {
        if let Err(error) = write_json_unique(&path, &answer) {
            eprintln!("[flint] {error}");
        }
    }
    remember_images(&answer);
    Ok((answer, save))
}

/// For the page: the saved answer at once when there is one (review v5, P2-1); when it is older than the refresh period,
/// the feed is read behind it and the page is told when a new answer is in (or, when that read fails, that the copy it
/// shows is the saved one). With nothing saved, the feed is read now.
async fn for_page(app: &AppHandle, state: &AppState, feed: &'static Feed) -> CmdResult<Value> {
    let now = now_secs();
    let Some(mut cache) = usable(read_json_opt::<Value>(&cache_file(state, feed.file))) else {
        return read_feed(state, feed).await.map(|(answer, _)| local_images(answer));
    };
    remember_images(&cache);
    let fresh = is_fresh_within(cache["fetchedAt"].as_u64().unwrap_or(0), now, refresh_every());
    let failed = failed_recently(feed.file, now);
    cache["offline"] = json!(!fresh && failed);
    if !fresh && !failed {
        let app = app.clone();
        tauri::async_runtime::spawn(async move {
            let state = app.state::<AppState>();
            let told = match read_feed(&state, feed).await {
                Ok((_, new)) => new || failed_recently(feed.file, now_secs()),
                Err(_) => true,
            };
            if told {
                let _ = app.emit(UPDATED_EVENT, json!({ "feed": feed.file }));
            }
        });
    }
    Ok(local_images(cache))
}

/// Java Edition news from Mojang's launcher feed: `{entries, fetchedAt, offline}`.
#[tauri::command]
pub async fn mc_news(app: AppHandle, state: State<'_, AppState>) -> CmdResult<Value> {
    for_page(&app, &state, &NEWS).await
}

/// Java Edition patch notes (releases and snapshots): `{entries, fetchedAt, offline}`.
#[tauri::command]
pub async fn mc_patch_notes(app: AppHandle, state: State<'_, AppState>) -> CmdResult<Value> {
    for_page(&app, &state, &NOTES).await
}

fn notes_dir(state: &AppState) -> PathBuf {
    state.paths.cache().join("mc-patch-notes")
}

/// Reads one patch note and keeps it: `{id, title, version, date, image, blocks, fetchedAt, offline}` (Mojang's picture).
async fn read_note(state: &AppState, id: &str) -> CmdResult<Value> {
    let url = format!("{BASE}/v2/javaPatchNotes/{id}.json");
    let note = get_json(&state.http, &url, "Patch notes").await?;
    let body = note["body"].as_str().filter(|b| b.len() <= BODY_MAX).ok_or("Patch notes: this note has no text Flint can show")?;
    let out = json!({
        "id": id,
        "title": feed_text(&note["title"], 140).unwrap_or_default(),
        "version": feed_text(&note["version"], 40).unwrap_or_default(),
        "date": feed_date(&note["date"]),
        "image": feed_image(&note["image"]),
        "blocks": note_blocks(body),
        "fetchedAt": now_secs(),
        "offline": false,
    });
    if let Err(error) = write_json_unique(&notes_dir(state).join(format!("{id}.json")), &out) {
        eprintln!("[flint] {error}");
    }
    Ok(out)
}

/// One patch note's text as plain blocks: `{id, title, version, date, image, blocks, offline}`. A note once read opens from
/// its saved copy at once (read again behind it after a day); one never read is read now.
#[tauri::command]
pub async fn mc_patch_note(app: AppHandle, state: State<'_, AppState>, id: String) -> CmdResult<Value> {
    let id = feed_id(&json!(id), 64).ok_or("That patch note isn't one Flint can open.")?;
    let saved = read_json_opt::<Value>(&notes_dir(&state).join(format!("{id}.json"))).filter(|c| c["id"] == id.as_str() && c["blocks"].is_array());
    let Some(mut note) = saved else {
        return read_note(&state, &id).await.map(|note| local_image(remember_note(note)));
    };
    if !is_fresh_within(note["fetchedAt"].as_u64().unwrap_or(0), now_secs(), Duration::from_secs(86_400)) {
        let app = app.clone();
        let id = id.clone();
        tauri::async_runtime::spawn(async move {
            let _ = read_note(&app.state::<AppState>(), &id).await;
        });
    }
    note["offline"] = json!(false);
    Ok(local_image(remember_note(note)))
}

/// Keeps the saved patch notes to the ones the current list names (review v5, P2-3).
fn prune_notes(state: &AppState, ids: &HashSet<String>) {
    let Ok(entries) = std::fs::read_dir(notes_dir(state)) else { return };
    for entry in entries.flatten() {
        let name = entry.file_name().to_string_lossy().into_owned();
        let keep = name.strip_suffix(".json").is_some_and(|id| ids.contains(id));
        if !keep {
            let _ = std::fs::remove_file(entry.path());
        }
    }
}

// ---------- pictures: Mojang's, fetched by the launcher and kept on disk ----------

/// The page loads a feed picture as `flint-mcnews://localhost/v2/images/<name>` (`http://flint-mcnews.localhost/...` on
/// Windows). Only a picture the current feeds list is served (review v5, P2-2): from the disk cache (`cache/mc-news/images`)
/// or fetched once from Mojang's content host, so pictures show offline too. Nothing of Mojang's is shipped with Flint.
pub const IMAGE_SCHEME: &str = "flint-mcnews";
const IMAGE_MAX: usize = 4 * 1024 * 1024;
const IMAGE_TIMEOUT: Duration = Duration::from_secs(20);
/// The picture cache stays under this: least recently shown first out (review v5, P1-2: every listed picture is kept).
const IMAGE_CACHE_MAX: u64 = 48 * 1024 * 1024;
/// A picture no list has named for this long goes, whatever the size.
const IMAGE_UNUSED_FOR: Duration = Duration::from_secs(30 * 86_400);
/// Pictures fetched at once while warming.
const WARM_AT_ONCE: usize = 4;

/// The paths the current feeds list (`/v2/images/...`): the only ones the scheme serves.
static LISTED: Mutex<Option<HashSet<String>>> = Mutex::new(None);

pub fn image_base() -> String {
    if cfg!(windows) || cfg!(target_os = "android") {
        format!("http://{IMAGE_SCHEME}.localhost")
    } else {
        format!("{IMAGE_SCHEME}://localhost")
    }
}

fn image_dir(state: &AppState) -> PathBuf {
    state.paths.cache().join("mc-news").join("images")
}

/// A feed picture's path on Mojang's host (`/v2/images/<name>`) from the address `feed_image` made, checked again: plain
/// characters only, so no `%` escapes and no dot segments.
fn image_path(path_or_url: &str) -> Option<&str> {
    let path = path_or_url.strip_prefix(BASE).unwrap_or(path_or_url);
    let ok = path.starts_with("/v2/images/")
        && path.len() <= 300
        && !path.contains("..")
        && !path.contains("//")
        && path.bytes().all(|b| b.is_ascii_alphanumeric() || b"/._-".contains(&b));
    ok.then_some(path)
}

/// The cache file's name for a picture path: a hash of the whole path (two paths never share a file), with its kind.
fn image_file(path: &str) -> String {
    let hash = hex::encode(sha2::Sha256::digest(path.as_bytes()));
    let ext = path.rsplit('.').next().map(str::to_ascii_lowercase).filter(|e| ["png", "jpg", "jpeg", "webp"].contains(&e.as_str())).unwrap_or_else(|| "img".into());
    format!("{}.{ext}", &hash[..40])
}

/// A Mojang picture address as the page loads it (through the launcher); anything else is dropped.
pub fn local_url(url: &str) -> Option<String> {
    image_path(url).map(|path| format!("{}{path}", image_base()))
}

fn local_image(mut item: Value) -> Value {
    let local = item["image"].as_str().and_then(local_url);
    item["image"] = json!(local);
    item
}

fn local_images(mut answer: Value) -> Value {
    if let Some(entries) = answer["entries"].as_array_mut() {
        for entry in entries.iter_mut() {
            let local = entry["image"].as_str().and_then(local_url);
            entry["image"] = json!(local);
        }
    }
    answer
}

/// The picture paths an answer lists (Mojang's addresses or the page's).
fn listed_paths(answer: &Value) -> Vec<String> {
    let base = image_base();
    answer["entries"].as_array().into_iter().flatten().filter_map(|e| e["image"].as_str()).filter_map(|u| image_path(u.strip_prefix(base.as_str()).unwrap_or(u))).map(str::to_owned).collect()
}

fn remember_images(answer: &Value) {
    let paths = listed_paths(answer);
    if let Ok(mut listed) = LISTED.lock() {
        listed.get_or_insert_with(HashSet::new).extend(paths);
    }
}

fn remember_note(note: Value) -> Value {
    if let Some(path) = note["image"].as_str().and_then(image_path) {
        if let Ok(mut listed) = LISTED.lock() {
            listed.get_or_insert_with(HashSet::new).insert(path.to_owned());
        }
    }
    note
}

fn is_listed(path: &str) -> bool {
    LISTED.lock().map(|l| l.as_ref().is_some_and(|set| set.contains(path))).unwrap_or(false)
}

/// What a picture is, by its first bytes.
fn picture_kind(bytes: &[u8]) -> Option<&'static str> {
    crate::partners::media::content_type(bytes)
}

/// Whether a picture's bytes run to their format's own end: PNG's IEND chunk, JPEG's end marker, WebP's RIFF length. A
/// download cut short fails this even though its first bytes look right (review v6, P2-A).
fn ends_whole(bytes: &[u8], kind: &str) -> bool {
    match kind {
        "image/png" => bytes.ends_with(b"IEND\xae\x42\x60\x82"),
        // A few encoders pad after the end marker; it is in the last bytes all the same.
        "image/jpeg" => bytes.len() > 4 && bytes[bytes.len().saturating_sub(32)..].windows(2).any(|w| w == [0xff, 0xd9]),
        "image/webp" => bytes.len() >= 12 && u64::from(u32::from_le_bytes([bytes[4], bytes[5], bytes[6], bytes[7]])) + 8 <= bytes.len() as u64,
        _ => false,
    }
}

/// Whether a fetched picture is whole and reads: its format's end is there, and a PNG or WebP decodes in full. Only such a
/// picture is kept on disk.
fn picture_whole(bytes: &[u8], kind: &str) -> bool {
    const MAX_PIXELS_BYTES: usize = 64 << 20;
    if !ends_whole(bytes, kind) {
        return false;
    }
    match kind {
        "image/png" => (|| {
            let mut reader = png::Decoder::new(std::io::Cursor::new(bytes)).read_info().ok()?;
            let mut buf = vec![0; reader.output_buffer_size().filter(|&n| n <= MAX_PIXELS_BYTES)?];
            reader.next_frame(&mut buf).ok()
        })()
        .is_some(),
        "image/webp" => (|| {
            let mut decoder = image_webp::WebPDecoder::new(std::io::Cursor::new(bytes)).ok()?;
            let mut buf = vec![0; decoder.output_buffer_size().filter(|&n| n <= MAX_PIXELS_BYTES)?];
            decoder.read_image(&mut buf).ok()
        })()
        .is_some(),
        _ => true,
    }
}

/// A picture by its path on Mojang's host: from the disk cache, otherwise fetched (at most 4 MB, a PNG, JPEG or WebP by
/// its bytes, whole) and kept. Disk work runs off the async threads (review v5, P2-13).
async fn image(http: &reqwest::Client, dir: &Path, path: &str) -> Option<(Vec<u8>, &'static str)> {
    let path = image_path(path)?.to_owned();
    let file = dir.join(image_file(&path));
    let cached = {
        let file = file.clone();
        tokio::task::spawn_blocking(move || {
            let bytes = std::fs::read(&file).ok()?;
            match picture_kind(&bytes).filter(|kind| ends_whole(&bytes, kind)) {
                Some(kind) => {
                    crate::partners::media::touch(&file);
                    Some((bytes, kind))
                }
                None => {
                    let _ = std::fs::remove_file(&file);
                    None
                }
            }
        })
        .await
        .ok()
        .flatten()
    };
    if cached.is_some() {
        return cached;
    }
    let response = http.get(format!("{BASE}{path}")).timeout(IMAGE_TIMEOUT).send().await.ok()?;
    if !response.status().is_success() {
        return None;
    }
    let expected = response.content_length();
    let bytes = crate::store::read_capped(response, IMAGE_MAX).await.ok()?;
    if expected.is_some_and(|n| n != bytes.len() as u64) {
        return None;
    }
    let kind = picture_kind(&bytes)?;
    let kept = bytes.clone();
    // Checked and written off the async threads; a picture that isn't whole is neither kept nor shown, so the next ask
    // fetches it again.
    let whole = tokio::task::spawn_blocking(move || {
        if !picture_whole(&kept, kind) {
            return false;
        }
        if let Err(error) = write_unique(&file, &kept) {
            eprintln!("[flint] couldn't keep a Minecraft news picture: {error}");
        }
        true
    })
    .await
    .unwrap_or(false);
    whole.then_some((bytes, kind))
}

/// Serves `/v2/images/<name>` for the page: only a picture the current feeds list.
pub async fn serve_image(state: &AppState, path: &str) -> Option<(Vec<u8>, &'static str)> {
    let path = image_path(path)?;
    if !is_listed(path) {
        return None;
    }
    image(&state.http, &image_dir(state), path).await
}

/// Keeps every listed picture on disk (the page lists 30 articles and 80 notes): the ones not yet kept are fetched, a few
/// at a time.
async fn warm(state: &AppState, paths: &[String]) {
    let dir = image_dir(state);
    let missing: Vec<&String> = paths.iter().filter(|p| !dir.join(image_file(p)).is_file()).collect();
    for group in missing.chunks(WARM_AT_ONCE) {
        let reads = group.iter().map(|p| image(&state.http, &dir, p));
        futures_util::future::join_all(reads).await;
    }
}

/// Keeps the picture cache under its size, least recently shown first out; a picture no list names goes after 30 days.
pub fn prune_images(dir: &Path, keep: &HashSet<String>) {
    let Ok(entries) = std::fs::read_dir(dir) else { return };
    let mut files: Vec<(std::time::SystemTime, u64, PathBuf, bool)> = Vec::new();
    let mut total = 0;
    for entry in entries.flatten() {
        let Ok(meta) = entry.metadata() else { continue };
        if !meta.is_file() {
            continue;
        }
        let name = entry.file_name().to_string_lossy().into_owned();
        // Another write's picture on its way in: left alone unless something stopped it long ago.
        if name.starts_with('.') {
            if meta.modified().ok().and_then(|m| m.elapsed().ok()).is_some_and(|age| age > Duration::from_secs(3600)) {
                let _ = std::fs::remove_file(entry.path());
            }
            continue;
        }
        total += meta.len();
        files.push((meta.modified().unwrap_or(std::time::UNIX_EPOCH), meta.len(), entry.path(), keep.contains(&name)));
    }
    files.sort_by_key(|f| f.0);
    for (modified, size, path, kept) in files {
        let stale = !kept && modified.elapsed().is_ok_and(|age| age > IMAGE_UNUSED_FOR);
        if (stale || total > IMAGE_CACHE_MAX) && std::fs::remove_file(&path).is_ok() {
            total = total.saturating_sub(size);
        }
    }
}

/// Reads both feeds again, keeps every listed picture on disk, prunes what no list names, and tells the page when a new
/// answer is in (only then: review v5, P2-5).
async fn refresh(app: &AppHandle) {
    let state = app.state::<AppState>();
    let news = read_feed(&state, &NEWS).await;
    let notes = read_feed(&state, &NOTES).await;
    let new = news.as_ref().is_ok_and(|(_, new)| *new) || notes.as_ref().is_ok_and(|(_, new)| *new);
    if new {
        let _ = app.emit(UPDATED_EVENT, json!({ "feed": "both" }));
    }
    let news_paths = news.as_ref().map(|(a, _)| listed_paths(a)).unwrap_or_default();
    let note_paths = notes.as_ref().map(|(a, _)| listed_paths(a)).unwrap_or_default();
    warm(&state, &news_paths.iter().chain(&note_paths).cloned().collect::<Vec<_>>()).await;
    let keep: HashSet<String> = news_paths.iter().chain(&note_paths).map(|p| image_file(p)).collect();
    if !keep.is_empty() {
        let dir = image_dir(&state);
        let _ = tokio::task::spawn_blocking(move || prune_images(&dir, &keep)).await;
    }
    if let Ok((answer, _)) = &notes {
        let ids: HashSet<String> = answer["entries"].as_array().into_iter().flatten().filter_map(|e| e["id"].as_str().map(str::to_owned)).collect();
        if !ids.is_empty() {
            prune_notes(&state, &ids);
        }
    }
}

/// Keeps the News page current while the launcher runs: a read shortly after start, then every 30 minutes.
pub fn start(app: &AppHandle) {
    let app = app.clone();
    tauri::async_runtime::spawn(async move {
        tokio::time::sleep(FIRST_READ_AFTER).await;
        let every = refresh_every();
        loop {
            eprintln!("[flint] Minecraft news: reading the feeds (every {} s)", every.as_secs());
            refresh(&app).await;
            tokio::time::sleep(every).await;
        }
    });
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn news_keeps_java_articles_only_newest_first_with_checked_fields() {
        let feed = json!({ "version": 2, "entries": [
            { "id": "aaa", "title": "Bedrock only", "date": "2026-12-18", "newsType": ["News page", "Bedrock"], "text": "x" },
            { "id": "bbb", "title": "Deep Freeze", "category": "Minecraft: Java Edition", "date": "2026-12-08", "newsType": ["Java", "News page"], "text": "Snow.\r\n\r\nMore snow.",
              "newsPageImage": { "url": "/v2/images/DeepFreeze772x350.png" }, "readMoreLink": "https://www.minecraft.net/article/deep-freeze?OCID=Launcher" },
            { "id": "ccc", "title": "Newer", "date": "2026-12-17", "newsType": ["Java"], "playPageImage": { "url": "/v2/images/a.png" }, "readMoreLink": "https://evil.example/article" },
            { "id": "ddd", "title": "Bad picture", "date": "2026-12-01", "newsType": ["Java"], "newsPageImage": { "url": "https://evil.example/x.png" } },
            { "id": "../x", "title": "Bad id", "date": "2026-12-01", "newsType": ["Java"] },
            { "id": "eee", "title": "Bad date", "date": "yesterday", "newsType": ["Java"] },
            { "id": "bbb", "title": "Duplicate", "date": "2026-12-08", "newsType": ["Java"] }
        ]});
        let news = java_news(&feed);
        let ids: Vec<&str> = news.iter().map(|n| n["id"].as_str().unwrap()).collect();
        assert_eq!(ids, ["ccc", "bbb", "ddd"]);
        assert_eq!(news[0]["image"], "https://launchercontent.mojang.com/v2/images/a.png");
        assert_eq!(news[0]["url"], Value::Null, "a link off minecraft.net is dropped");
        assert_eq!(news[1]["text"], "Snow.\n\nMore snow.");
        assert_eq!(news[1]["url"], "https://www.minecraft.net/article/deep-freeze?OCID=Launcher");
        assert_eq!(news[2]["image"], Value::Null, "a picture off Mojang's content host is dropped");
    }

    #[test]
    fn patch_notes_are_releases_and_snapshots_newest_first() {
        let feed = json!({ "version": 1, "entries": [
            { "id": "26-4", "title": "Minecraft: Java Edition 26.4", "version": "26.4", "type": "release", "date": "2026-12-08T09:55:40.000Z", "image": { "url": "/v2/images/26.4.jpg" }, "shortText": "Deep Freeze." },
            { "id": "26-4-1", "title": "Minecraft: Java Edition 26.4.1", "version": "26.4.1", "type": "release", "date": "2026-12-17T14:36:40.000Z" },
            { "id": "26-4-1-rc-1", "title": "RC 1", "version": "26.4.1-rc-1", "type": "snapshot", "date": "2026-12-10T10:08:56.000Z" },
            { "id": "x", "title": "Other", "version": "1", "type": "beta", "date": "2026-12-10" }
        ]});
        let notes = patch_notes(&feed);
        let ids: Vec<&str> = notes.iter().map(|n| n["id"].as_str().unwrap()).collect();
        assert_eq!(ids, ["26-4-1", "26-4-1-rc-1", "26-4"]);
        assert_eq!(notes[2]["image"], "https://launchercontent.mojang.com/v2/images/26.4.jpg");
        assert_eq!(notes[1]["type"], "snapshot");
    }

    #[test]
    fn a_notes_html_becomes_plain_blocks() {
        let html = "<p>Today's forecast: No more <b>underground</b> rain!<p>Happy &amp; dry mining&hellip;<h1>Changes</h1><ul><li>Fixed crashes<li>FOV is now <i>limited</i> to 135<ul><li>Nested</ul></ul><h3>Small</h3><script>alert(1)</script><!-- note --><ul><li><a href=https://bugs.mojang.com/browse/MC-1 rel=\"noopener noreferrer\"target=_blank>MC-1</a> - It rains&#x20;in caves</ul>";
        let blocks = note_blocks(html);
        let shown: Vec<String> = blocks.iter().map(|b| format!("{}{}:{}", b["t"].as_str().unwrap(), b["depth"].as_u64().map(|d| d.to_string()).unwrap_or_default(), b["text"].as_str().unwrap())).collect();
        assert_eq!(
            shown,
            [
                "p:Today's forecast: No more underground rain!",
                "p:Happy & dry mining…",
                "h:Changes",
                "li1:Fixed crashes",
                "li1:FOV is now limited to 135",
                "li2:Nested",
                "s:Small",
                "li1:MC-1 - It rains in caves",
            ]
        );
    }

    #[test]
    fn dates_and_ids_are_checked() {
        assert!(feed_date(&json!("2026-12-17")).is_some());
        assert!(feed_date(&json!("2026-12-17T14:36:40.000Z")).is_some());
        assert!(feed_date(&json!("2026-13-01")).is_none());
        assert!(feed_date(&json!("2026-12-17<script>")).is_none());
        assert!(feed_id(&json!("26-4-1"), 64).is_some());
        assert!(feed_id(&json!("../../etc"), 64).is_none());
        assert!(feed_id(&json!(".hidden"), 64).is_none());
    }
    /// Mojang's real feeds as saved on 2026-12-21 (testdata/, trimmed): the parser keeps what the official launcher shows.
    #[test]
    fn the_saved_real_feeds_parse_as_the_official_launcher_shows_them() {
        let feed: Value = serde_json::from_str(include_str!("testdata/mojang-news-v2.json")).unwrap();
        let news = java_news(&feed);
        let titles: Vec<&str> = news.iter().map(|n| n["title"].as_str().unwrap()).collect();
        assert_eq!(news.len(), 10, "the ten Java articles; Bedrock-only and Dungeons pre-orders left out: {titles:?}");
        assert_eq!(titles[0], "The Deep Freeze is available now!", "a cross-edition drop is Java news too");
        assert!(!titles.iter().any(|t| t.contains("Pre-order")), "spin-offs are not Java news");
        assert!(news.windows(2).all(|w| w[0]["date"].as_str() >= w[1]["date"].as_str()), "newest first");
        for n in &news {
            assert!(n["image"].as_str().is_some_and(|i| i.starts_with("https://launchercontent.mojang.com/v2/images/")), "every article has its banner: {n}");
            assert!(n["url"].as_str().is_some_and(|u| u.starts_with("https://www.minecraft.net/")), "every article opens on minecraft.net: {n}");
            assert!(!n["text"].as_str().unwrap().is_empty());
        }
        assert!(news[0]["image"].as_str().unwrap().ends_with("772x350.png"), "the news page's own banner first");
        let notes: Value = serde_json::from_str(include_str!("testdata/mojang-java-patch-notes.json")).unwrap();
        let notes = patch_notes(&notes);
        assert_eq!(notes.len(), 8);
        assert_eq!(notes[0]["id"], "26-4-1");
        assert!(notes.iter().all(|n| n["image"].is_string()));
    }

    #[test]
    fn a_failed_or_empty_read_falls_back_to_the_saved_answer_marked_offline() {
        let saved = json!({ "source": "mojang", "entries": [{ "id": "a" }], "fetchedAt": 100, "offline": false });
        let (answer, save) = settle(Ok(vec![json!({ "id": "b" })]), Some(saved.clone()), 500, "News").unwrap();
        assert!(save);
        assert_eq!((answer["entries"][0]["id"].as_str(), answer["fetchedAt"].as_u64(), answer["offline"].as_bool()), (Some("b"), Some(500), Some(false)));
        let (answer, save) = settle(Err("no connection".into()), Some(saved.clone()), 500, "News").unwrap();
        assert!(!save, "the saved answer is never rewritten from itself");
        assert_eq!((answer["entries"][0]["id"].as_str(), answer["fetchedAt"].as_u64(), answer["offline"].as_bool()), (Some("a"), Some(100), Some(true)));
        let (answer, _) = settle(Ok(vec![]), Some(saved), 500, "News").unwrap();
        assert_eq!(answer["offline"], true, "a feed with nothing usable keeps the last good answer");
        assert_eq!(settle(Err("no connection".into()), None, 500, "News").unwrap_err(), "no connection");
        assert!(settle(Ok(vec![]), None, 500, "News").unwrap_err().contains("nothing Flint could show"));
        let foreign = json!({ "source": "other", "entries": [{ "id": "x" }] });
        assert!(settle(Err("down".into()), Some(foreign), 500, "News").is_err(), "only Flint's own saved copy stands in");
    }

    #[test]
    fn the_feeds_are_read_again_every_30_minutes() {
        assert_eq!(REFRESH_EVERY.as_secs(), 30 * 60);
        assert!(is_fresh(1_000, 1_000));
        assert!(is_fresh(1_000, 1_000 + 29 * 60 + 59));
        assert!(!is_fresh(1_000, 1_000 + 30 * 60), "at 30 minutes the feed is read again");
        assert!(!is_fresh(1_000, 999), "a clock that went back never makes an answer current");
        assert!(!is_fresh(0, 1_000_000));
    }

    #[test]
    fn pictures_load_through_the_launcher_and_only_from_mojangs_host() {
        let base = image_base();
        assert_eq!(local_url("https://launchercontent.mojang.com/v2/images/A_772x350.png"), Some(format!("{base}/v2/images/A_772x350.png")));
        assert_eq!(local_url("https://evil.example/v2/images/a.png"), None);
        assert_eq!(local_url("https://launchercontent.mojang.com/v2/images/../secret"), None);
        assert_eq!(local_url("https://launchercontent.mojang.com/v1/other.png"), None);
        assert_eq!(local_url("https://launchercontent.mojang.com/v2/images/%2e%2e/%2e%2e/x.png"), None, "no escapes, so no dot segments");
        assert_eq!(local_url("https://launchercontent.mojang.com/v2/images//x.png"), None);
        assert_ne!(image_file("/v2/images/a_b.png"), image_file("/v2/images/a/b.png"), "two paths never share a cache file");
        assert!(image_file("/v2/images/A_772x350.png").ends_with(".png"));
        assert!(image_file("/v2/images/x.svg").ends_with(".img"));
        let answer = local_images(json!({ "entries": [{ "image": "https://launchercontent.mojang.com/v2/images/b.jpg" }, { "image": null }] }));
        assert_eq!(answer["entries"][0]["image"], format!("{base}/v2/images/b.jpg"));
        assert_eq!(answer["entries"][1]["image"], Value::Null);
    }

    /// A small real PNG (16 x 8, RGBA).
    fn png_bytes() -> Vec<u8> {
        let mut out = Vec::new();
        {
            let mut encoder = png::Encoder::new(&mut out, 16, 8);
            encoder.set_color(png::ColorType::Rgba);
            encoder.set_depth(png::BitDepth::Eight);
            let mut writer = encoder.write_header().unwrap();
            writer.write_image_data(&[7u8; 16 * 8 * 4]).unwrap();
        }
        out
    }

    #[test]
    fn only_a_whole_picture_is_kept() {
        let png = png_bytes();
        assert!(picture_whole(&png, "image/png"));
        for cut in [png.len() - 1, png.len() - 12, png.len() / 2, 40] {
            assert!(!picture_whole(&png[..cut], "image/png"), "a PNG cut at {cut} of {} is not kept", png.len());
            assert!(!ends_whole(&png[..cut], "image/png"));
        }
        // A PNG that ends right but whose pixels are broken doesn't decode.
        let mut broken = png.clone();
        let mid = broken.len() / 2;
        broken[mid..mid + 6].copy_from_slice(&[0xde, 0xad, 0xbe, 0xef, 0, 1]);
        assert!(!picture_whole(&broken, "image/png"));
        let jpeg = [&[0xff, 0xd8, 0xff, 0xe0][..], &[0x11; 200], &[0xff, 0xd9]].concat();
        assert!(picture_whole(&jpeg, "image/jpeg"));
        assert!(!picture_whole(&jpeg[..150], "image/jpeg"), "a JPEG without its end marker is cut short");
        let mut webp = b"RIFF\0\0\0\0WEBPVP8 ".to_vec();
        webp.extend([0u8; 40]);
        let size = (webp.len() - 8) as u32;
        webp[4..8].copy_from_slice(&size.to_le_bytes());
        assert!(ends_whole(&webp, "image/webp"));
        assert!(!ends_whole(&webp[..30], "image/webp"), "a WebP shorter than its RIFF length is cut short");
    }

    #[test]
    fn pictures_written_at_once_end_whole_and_leave_no_temp_files() {
        let dir = std::env::temp_dir().join(format!("flint-mcnews-pictures-{}", random_hex(6)));
        let file = dir.join(image_file("/v2/images/same.png"));
        let png = png_bytes();
        let writers: Vec<_> = (0..8).map(|_| { let (file, png) = (file.clone(), png.clone()); std::thread::spawn(move || write_unique(&file, &png)) }).collect();
        for w in writers {
            let _ = w.join().unwrap();
        }
        let kept = std::fs::read(&file).unwrap();
        assert_eq!(kept, png);
        assert!(picture_whole(&kept, "image/png"));
        let left: Vec<_> = std::fs::read_dir(&dir).unwrap().flatten().filter(|e| e.file_name().to_string_lossy().ends_with(".tmp")).collect();
        assert!(left.is_empty(), "no temp file is left behind");
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn the_scheme_serves_only_pictures_the_current_feeds_list() {
        assert!(!is_listed("/v2/images/never-listed-1.png"));
        remember_images(&json!({ "entries": [{ "image": "https://launchercontent.mojang.com/v2/images/listed-1.png" }, { "image": format!("{}/v2/images/listed-2.jpg", image_base()) }] }));
        assert!(is_listed("/v2/images/listed-1.png"));
        assert!(is_listed("/v2/images/listed-2.jpg"));
        remember_note(json!({ "image": "https://launchercontent.mojang.com/v2/images/note-1.jpg" }));
        assert!(is_listed("/v2/images/note-1.jpg"));
    }

    #[test]
    fn long_or_odd_feed_text_is_trimmed_never_dropped() {
        let title = "Word ".repeat(60);
        let cut = feed_text(&json!(title), 140).unwrap();
        assert!(cut.chars().count() <= 140 && cut.ends_with('…') && !cut.contains("  "), "{cut}");
        assert_eq!(feed_text(&json!("A\ttabbed\u{7}title"), 140).unwrap(), "A tabbed title");
        assert_eq!(feed_text(&json!("  \t "), 140), None);
        let feed = json!({ "entries": [{ "id": "a", "title": "T\tab ".repeat(40), "date": "2026-12-01", "newsType": ["Java"], "text": "x ".repeat(600) }] });
        let news = java_news(&feed);
        assert_eq!(news.len(), 1, "a long title or text no longer drops the article");
        assert!(news[0]["text"].as_str().unwrap().chars().count() <= 800);
    }

    #[test]
    fn saved_answers_are_written_whole_under_a_name_of_their_own() {
        let dir = std::env::temp_dir().join(format!("flint-mcnews-{}", random_hex(6)));
        let path = dir.join("mc-news.json");
        let writers: Vec<_> = (0..8).map(|i| { let path = path.clone(); std::thread::spawn(move || write_json_unique(&path, &json!({ "source": "mojang", "entries": [i] }))) }).collect();
        for w in writers {
            let _ = w.join().unwrap();
        }
        let saved: Value = serde_json::from_slice(&std::fs::read(&path).unwrap()).unwrap();
        assert_eq!(saved["source"], "mojang", "the file is one whole answer");
        assert!(std::fs::read_dir(&dir).unwrap().flatten().all(|e| !e.file_name().to_string_lossy().ends_with(".tmp")), "no temporary file is left");
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn the_picture_cache_stays_under_its_size_least_recently_shown_first_out() {
        let dir = std::env::temp_dir().join(format!("flint-mcnews-img-{}", random_hex(6)));
        std::fs::create_dir_all(&dir).unwrap();
        let mb = vec![0u8; 1024 * 1024];
        let base = std::time::SystemTime::now() - Duration::from_secs(3600);
        for i in 0..52u64 {
            let p = dir.join(format!("{i:02}.png"));
            std::fs::write(&p, &mb).unwrap();
            std::fs::File::options().append(true).open(&p).unwrap().set_modified(base + Duration::from_secs(i)).unwrap();
        }
        let keep: HashSet<String> = (0..52u64).map(|i| format!("{i:02}.png")).collect();
        prune_images(&dir, &keep);
        let left: Vec<String> = std::fs::read_dir(&dir).unwrap().flatten().map(|e| e.file_name().to_string_lossy().into_owned()).collect();
        assert_eq!(left.len(), 48, "under 48 MB");
        assert!(!left.contains(&"00.png".to_owned()) && left.contains(&"51.png".to_owned()), "the least recently shown went first");
        let _ = std::fs::remove_dir_all(&dir);
    }
}
