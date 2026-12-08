//! The deeper download wins, shared by the game's files (game.rs) and content (jobs.rs), with every file still checked
//! against its published hash before it is moved into place:
//! - an interrupted download keeps its partial file and continues from where it stopped (`Range: bytes=N-`), with the
//!   hash taken over the whole file (the bytes already on disk are read into it first: reading is far cheaper than
//!   downloading again); a server that doesn't continue (no 206, or another range) gets the file from the start;
//! - a large file is fetched as a few ranges at once when its server serves ranges, each into its own partial file (which
//!   an interrupted download continues too), then joined and hashed in the same single pass;
//! - how many files download at once follows the computer (a slow CPU gets fewer) and the link (a slow one gets fewer, so
//!   each file finishes sooner and an interruption leaves fewer partial files).
//!
//! The Modrinth App (app-lib util/fetch.rs) restarts a failed download from zero and fetches each file as one stream, eight
//! game files at a time; Flint's partial files are kept only where the source's checksum checks the finished file.

use std::io::Read;
use std::path::Path;
use std::sync::atomic::{AtomicU64, AtomicUsize, Ordering};
use std::time::{Duration, Instant};

/// Partial files smaller than this are discarded rather than continued: fetching them again costs less than a request.
pub const RESUME_MIN: u64 = 512 * 1024;
/// Files at least this large are fetched in ranges (Java's module image, 26.x's client jar, shader and resource packs).
pub const RANGED_MIN: u64 = 16 * 1024 * 1024;
/// How many ranges a large file is split into, each at least [RANGED_MIN] / 2.
pub const RANGED_PARTS: u64 = 4;

/// Whether a partial file of `have` bytes may be continued for a file that is `size` bytes (when known).
pub fn resumable(have: u64, size: Option<u64>) -> bool {
    have >= RESUME_MIN && size.is_none_or(|size| have < size)
}

/// Feeds the first `have` bytes of `part` to `update` (the download's hashers), so the finished file is checked whole.
/// Fails when the partial file is shorter than that.
pub fn seed(part: &Path, have: u64, mut update: impl FnMut(&[u8])) -> std::io::Result<()> {
    let mut file = std::fs::File::open(part)?.take(have);
    let mut buf = vec![0u8; 1 << 16];
    let mut read = 0u64;
    loop {
        let n = file.read(&mut buf)?;
        if n == 0 {
            break;
        }
        update(&buf[..n]);
        read += n as u64;
    }
    if read == have {
        Ok(())
    } else {
        Err(std::io::Error::new(std::io::ErrorKind::UnexpectedEof, "the partial file is shorter than recorded"))
    }
}

/// The `Range` header asking for everything from byte `from`.
pub fn range_from(from: u64) -> String {
    format!("bytes={from}-")
}

/// The `Range` header for bytes `start..=end`.
pub fn range_of(start: u64, end: u64) -> String {
    format!("bytes={start}-{end}")
}

/// A `Content-Range` header (`bytes 100-199/1000`): (start, end, total when given).
pub fn parse_content_range(value: &str) -> Option<(u64, u64, Option<u64>)> {
    let rest = value.trim().strip_prefix("bytes")?.trim_start();
    let (span, total) = rest.split_once('/')?;
    let (start, end) = span.split_once('-')?;
    let (start, end): (u64, u64) = (start.trim().parse().ok()?, end.trim().parse().ok()?);
    let total = match total.trim() {
        "*" => None,
        t => Some(t.parse().ok()?),
    };
    (start <= end && total.is_none_or(|t| end < t)).then_some((start, end, total))
}

/// Whether a response to `Range: bytes=from-` continues the partial file: a 206 whose range starts exactly at `from`
/// (and runs to the end of a file of `size` bytes, when the size is known). Anything else (a 200 with the whole file, a
/// range elsewhere) means starting again from zero.
pub fn continues(status: u16, content_range: Option<&str>, from: u64, size: Option<u64>) -> bool {
    if status != 206 {
        return false;
    }
    match content_range.and_then(parse_content_range) {
        Some((start, end, total)) => start == from && size.is_none_or(|size| end + 1 == size && total.is_none_or(|t| t == size)),
        None => false,
    }
}

/// Whether a response to `Range: bytes=start-end` is exactly that range of a file of `size` bytes.
pub fn serves_range(status: u16, content_range: Option<&str>, start: u64, end: u64, size: u64) -> bool {
    status == 206 && content_range.and_then(parse_content_range).is_some_and(|(s, e, total)| s == start && e == end && total.is_none_or(|t| t == size))
}

/// Tries per file before a download fails: a dropped or stalled connection, a busy server (429, 5xx) and a corrupted
/// transfer are tried again (a partial file worth continuing is continued); a refusal such as 404 is not.
pub const ATTEMPTS: u32 = 6;
/// A file whose bytes fail their checksum is fetched at most this many times in all.
pub const CHECKSUM_ATTEMPTS: u32 = 2;
/// The longest Flint waits before trying again, whatever the server's `Retry-After` says.
pub const RETRY_WAIT_MAX: Duration = Duration::from_secs(60);
/// HTTP requests for files (game files, mods, pack files, ranges of large files) open at once across every download in
/// this run of Flint: two installs and a modpack at once share these instead of each opening its own 32.
pub const INFLIGHT_MAX: usize = 64;
/// A stream is judged over windows this long.
pub const STALL_WINDOW: Duration = Duration::from_secs(10);
/// A stream slower than this (bytes a second) over a window is reconnected, unless the whole link is slow (see [stalled]).
pub const STALL_RATE: u64 = 64 * 1024;

/// Why an attempt at a download failed, and whether (and when) it is tried again.
#[derive(Debug, Clone, PartialEq)]
pub struct Failure {
    pub message: String,
    pub retry: Retry,
}

#[derive(Debug, Clone, Copy, PartialEq)]
pub enum Retry {
    /// A refusal (404, 403, a cancelled download): no other attempt.
    Never,
    /// A dropped or stalled connection, a short or corrupted file: tried again after [backoff].
    Soon,
    /// A busy server (429, 503 with `Retry-After`): tried again after this long.
    After(Duration),
}

impl Failure {
    pub fn never(message: impl Into<String>) -> Self {
        Failure { message: message.into(), retry: Retry::Never }
    }
}

impl From<String> for Failure {
    fn from(message: String) -> Self {
        Failure { message, retry: Retry::Soon }
    }
}

impl From<&str> for Failure {
    fn from(message: &str) -> Self {
        Failure::from(message.to_owned())
    }
}

/// Statuses worth asking again: a timeout, rate limiting, and the server's own trouble.
pub fn retryable_status(status: u16) -> bool {
    matches!(status, 408 | 425 | 429 | 500 | 502 | 503 | 504)
}

/// A `Retry-After` header: seconds, or an HTTP date (`Sun, 06 Nov 1994 08:49:37 GMT`), as the wait from `now` (Unix
/// seconds).
pub fn retry_after(value: Option<&str>, now: u64) -> Option<Duration> {
    let value = value?.trim();
    if let Ok(seconds) = value.parse::<u64>() {
        return Some(Duration::from_secs(seconds));
    }
    // IMF-fixdate, the form HTTP servers send.
    let mut parts = value.split_whitespace().skip(1);
    let day: i64 = parts.next()?.parse().ok()?;
    let name = parts.next()?;
    let month = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"].iter().position(|m| *m == name)? as i64 + 1;
    let year: i64 = parts.next()?.parse().ok()?;
    let mut clock = parts.next()?.split(':').map(|n| n.parse::<i64>().ok());
    let (h, m, s) = (clock.next()??, clock.next()??, clock.next()??);
    // Days since 1970-01-01 of a civil date (Howard Hinnant's algorithm).
    let (y, mo) = if month <= 2 { (year - 1, month + 9) } else { (year, month - 3) };
    let era = y.div_euclid(400);
    let yoe = y - era * 400;
    let doy = (153 * mo + 2) / 5 + day - 1;
    let days = era * 146_097 + yoe * 365 + yoe / 4 - yoe / 100 + doy - 719_468;
    let at = days * 86_400 + h * 3600 + m * 60 + s;
    Some(Duration::from_secs(at.saturating_sub(now as i64).max(0) as u64))
}

/// `Ok` for a successful answer; otherwise the failure its status means (busy: tried again, after its `Retry-After` when
/// it gives one; refused: not).
pub fn check_status(response: &reqwest::Response) -> Result<(), Failure> {
    let status = response.status();
    if status.is_success() {
        return Ok(());
    }
    let message = format!("the server answered {status}");
    if !retryable_status(status.as_u16()) {
        return Err(Failure::never(message));
    }
    let now = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_secs());
    let after = retry_after(response.headers().get(reqwest::header::RETRY_AFTER).and_then(|v| v.to_str().ok()), now);
    Err(Failure { message, retry: after.map_or(Retry::Soon, Retry::After) })
}

/// How long to wait before attempt `attempt` (1 for the first retry): the server's `Retry-After` (at most
/// [RETRY_WAIT_MAX]), else an exponential backoff from 0.5 s to 8 s; each with up to a quarter more at random, so files
/// that failed together don't all ask again at the same moment. `None`: no other attempt.
pub fn backoff(attempt: u32, retry: Retry) -> Option<Duration> {
    use rand::Rng;
    let base = match retry {
        Retry::Never => return None,
        Retry::After(wait) => wait.min(RETRY_WAIT_MAX),
        Retry::Soon => Duration::from_millis(500u64 << attempt.saturating_sub(1).min(4)),
    };
    let jitter = rand::thread_rng().gen_range(0..=base.as_millis() as u64 / 4 + 50);
    Some(base + Duration::from_millis(jitter))
}

/// The slot an HTTP request for a file holds while it runs (see [INFLIGHT_MAX]).
pub async fn slot() -> tokio::sync::SemaphorePermit<'static> {
    static INFLIGHT: tokio::sync::Semaphore = tokio::sync::Semaphore::const_new(INFLIGHT_MAX);
    INFLIGHT.acquire().await.expect("the download slots are never closed")
}

/// Bytes every download stream received, and how many streams are open: the link as a whole, which [stalled] compares a
/// stream against.
static LINK_BYTES: AtomicU64 = AtomicU64::new(0);
static STREAMS: AtomicUsize = AtomicUsize::new(0);

/// Whether a stream that got `mine` bytes over a [STALL_WINDOW], while every stream together got `link` over that window
/// with `streams` open, has stalled: nothing at all, or under [STALL_RATE] when the link could give it more. On a slow
/// line shared by many files (2 Mbit/s and 32 files: 8 KB/s each) a stream is only reconnected when it gets under an
/// eighth of its share (streams are never shared evenly: TCP and the servers favour some), so a slow but healthy download
/// is never cut.
pub fn stalled(mine: u64, link: u64, streams: usize) -> bool {
    let floor = STALL_RATE * STALL_WINDOW.as_secs();
    let share = link / streams.max(1) as u64;
    mine < floor.min(share / 8).max(1)
}

/// Watches one download stream: [Watch::next] gives its chunks and fails with a stall when [stalled] says so (the
/// attempt is then tried again, continuing the partial file) instead of waiting on a connection that delivers nothing.
pub struct Watch {
    since: Instant,
    window: Duration,
    mine: u64,
    link_at: u64,
    /// Rings at the end of the window; one timer per stream, moved when a window ends (not one per chunk).
    alarm: Option<std::pin::Pin<Box<tokio::time::Sleep>>>,
}

impl Default for Watch {
    fn default() -> Self {
        Self::new()
    }
}

impl Watch {
    pub fn new() -> Self {
        Self::with_window(STALL_WINDOW)
    }

    /// A watch judging windows of `window` (tests use short ones).
    pub fn with_window(window: Duration) -> Self {
        STREAMS.fetch_add(1, Ordering::Relaxed);
        Watch { since: Instant::now(), window, mine: 0, link_at: LINK_BYTES.load(Ordering::Relaxed), alarm: None }
    }

    /// Ends the window when it is over (`rung`: the alarm says so): `Err` when the stream stalled during it.
    fn judge(&mut self, rung: bool) -> Result<(), Failure> {
        if !rung && self.since.elapsed() < self.window {
            return Ok(());
        }
        let link = LINK_BYTES.load(Ordering::Relaxed).saturating_sub(self.link_at);
        if stalled(self.mine, link, STREAMS.load(Ordering::Relaxed)) {
            return Err(Failure::from(format!("the download stalled ({} KB in {} s)", self.mine / 1024, self.window.as_secs())));
        }
        (self.since, self.mine, self.link_at) = (Instant::now(), 0, LINK_BYTES.load(Ordering::Relaxed));
        let end = tokio::time::Instant::from_std(self.since + self.window);
        if let Some(alarm) = self.alarm.as_mut() {
            alarm.as_mut().reset(end);
        }
        Ok(())
    }

    /// The stream's next chunk (`None` at its end).
    pub async fn next<S, B>(&mut self, stream: &mut S) -> Result<Option<B>, Failure>
    where
        S: futures_util::Stream<Item = reqwest::Result<B>> + Unpin,
        B: AsRef<[u8]>,
    {
        use futures_util::StreamExt;
        loop {
            let end = tokio::time::Instant::from_std(self.since + self.window);
            let alarm = self.alarm.get_or_insert_with(|| Box::pin(tokio::time::sleep_until(end)));
            tokio::select! {
                biased;
                item = stream.next() => match item {
                    Some(Ok(chunk)) => {
                        let n = chunk.as_ref().len() as u64;
                        self.mine += n;
                        LINK_BYTES.fetch_add(n, Ordering::Relaxed);
                        self.judge(false)?;
                        return Ok(Some(chunk));
                    }
                    Some(Err(e)) => return Err(Failure::from(crate::core::friendly_network(&e))),
                    None => return Ok(None),
                },
                () = alarm.as_mut() => self.judge(true)?,
            }
        }
    }
}

impl Drop for Watch {
    fn drop(&mut self) {
        STREAMS.fetch_sub(1, Ordering::Relaxed);
    }
}

/// Decides, while a whole install downloads, whether fewer files at once serve a slow link better: after 4 s of warm-up
/// it measures 6 s; when that is under 1.5 MB/s ([parallel_for_link]) it tries fewer for 8 s and keeps fewer only when
/// the speed held (within a fifth). A link that is slow because it is far away (each small file waits on round trips,
/// so many at once is what makes it fast) gets its files back instead of staying throttled for the whole install.
pub struct SlowLink {
    parallel: usize,
    phase: Phase,
}

enum Phase {
    Warmup,
    Measure { at: Duration, bytes: u64 },
    Trial { at: Duration, bytes: u64, rate: f64, lowered: usize },
    Done,
}

/// What [SlowLink::tick] asks of the download.
#[derive(Debug, PartialEq)]
pub enum LinkStep {
    Keep,
    /// Run this many fewer files at once.
    Lower(usize),
    /// Give back this many.
    Restore(usize),
}

impl SlowLink {
    pub fn new(parallel: usize) -> Self {
        SlowLink { parallel, phase: Phase::Warmup }
    }

    /// Called often with the time since the download started and the bytes it has so far.
    pub fn tick(&mut self, elapsed: Duration, bytes: u64) -> LinkStep {
        const WARMUP: Duration = Duration::from_secs(4);
        const MEASURE: Duration = Duration::from_secs(6);
        const TRIAL: Duration = Duration::from_secs(8);
        let rate = |at: Duration, from: u64| bytes.saturating_sub(from) as f64 / elapsed.saturating_sub(at).as_secs_f64().max(0.001);
        match self.phase {
            Phase::Warmup if elapsed >= WARMUP => self.phase = Phase::Measure { at: elapsed, bytes },
            Phase::Measure { at, bytes: from } if elapsed >= at + MEASURE => {
                let measured = rate(at, from);
                let lowered = self.parallel - parallel_for_link(self.parallel, measured);
                if lowered == 0 {
                    self.phase = Phase::Done;
                } else {
                    self.phase = Phase::Trial { at: elapsed, bytes, rate: measured, lowered };
                    return LinkStep::Lower(lowered);
                }
            }
            Phase::Trial { at, bytes: from, rate: before, lowered } if elapsed >= at + TRIAL => {
                self.phase = Phase::Done;
                if rate(at, from) < before * 0.8 {
                    return LinkStep::Restore(lowered);
                }
            }
            _ => {}
        }
        LinkStep::Keep
    }
}

/// The ranges (inclusive) a file of `size` bytes is fetched in: [RANGED_PARTS] of nearly equal size, fewer for a file
/// under [RANGED_MIN] * 2 (none at all under [RANGED_MIN]: one stream).
pub fn ranges(size: u64) -> Vec<(u64, u64)> {
    if size < RANGED_MIN {
        return Vec::new();
    }
    let parts = (size / (RANGED_MIN / 2)).clamp(2, RANGED_PARTS);
    let step = size.div_ceil(parts);
    (0..parts).map(|i| (i * step, ((i + 1) * step).min(size) - 1)).filter(|(s, e)| s <= e).collect()
}

/// The partial file of range `index` of a ranged download whose whole partial file is `part` (`.x.jar.flint-part` →
/// `.x.jar.r2.flint-part`: still a partial file to `jobs::clean_partials`).
pub fn range_part(part: &Path, index: usize) -> std::path::PathBuf {
    let name = part.file_name().and_then(|n| n.to_str()).unwrap_or("file");
    let stem = name.strip_suffix(crate::jobs::PART_SUFFIX).unwrap_or(name);
    part.with_file_name(format!("{stem}.r{index}{}", crate::jobs::PART_SUFFIX))
}

/// Removes a ranged download's range files (after it finished, or when its result failed the checksum).
pub fn discard_ranges(part: &Path) {
    for index in 0..RANGED_PARTS as usize {
        let _ = std::fs::remove_file(range_part(part, index));
    }
}

/// Fetches `url` (`size` bytes) as [ranges] at once, each into its own partial file ([range_part]) that an interrupted
/// download continues from, then joins them into `part`, feeding every byte to `update` (the hashers) on the way: the one
/// read the checksum needs, no second pass. `progress` gets each chunk's length (and the bytes already kept); `stop` is
/// asked between chunks (Some(error): the download stops with it). `Ok(false)`: the server doesn't serve ranges (nothing
/// is written). On an error the range files stay to be continued; the caller discards them when the result fails its hash.
pub async fn fetch_ranges(
    client: &reqwest::Client,
    url: &str,
    part: &Path,
    size: u64,
    progress: &(dyn Fn(u64) + Sync),
    stop: &(dyn Fn() -> Option<String> + Sync),
    update: &mut (dyn FnMut(&[u8]) + Send),
) -> Result<bool, Failure> {
    use std::io::Write;
    let ranges = ranges(size);
    if ranges.is_empty() {
        return Ok(false);
    }
    // What each range already has (a range file longer than its range is from something else: started again).
    let mut todo = Vec::new();
    for (index, &(start, end)) in ranges.iter().enumerate() {
        let file = range_part(part, index);
        let have = std::fs::metadata(&file).map(|m| m.len()).unwrap_or(0);
        let have = if have > end + 1 - start {
            let _ = std::fs::remove_file(&file);
            0
        } else {
            have
        };
        progress(have);
        if start + have <= end {
            todo.push((file, start + have, end));
        }
    }
    // Each range holds a request slot ([slot]) while it downloads.
    let request = |start: u64, end: u64| async move {
        let slot = slot().await;
        let response = client.get(url).header(reqwest::header::RANGE, range_of(start, end)).send().await.map_err(|e| Failure::from(crate::core::friendly_network(&e)))?;
        Ok::<_, Failure>((slot, response))
    };
    let serves = |response: &reqwest::Response, start: u64, end: u64| {
        let content_range = response.headers().get(reqwest::header::CONTENT_RANGE).and_then(|v| v.to_str().ok());
        serves_range(response.status().as_u16(), content_range, start, end, size)
    };
    let take = |file: &std::path::Path, response: reqwest::Response, from: u64, end: u64| {
        let file = file.to_path_buf();
        async move {
            let mut out = std::fs::OpenOptions::new().create(true).append(true).open(&file).map_err(|e| e.to_string())?;
            let mut offset = from;
            let mut stream = response.bytes_stream();
            let mut watch = Watch::new();
            while let Some(chunk) = watch.next(&mut stream).await? {
                if let Some(error) = stop() {
                    return Err(Failure::never(error));
                }
                if offset + chunk.len() as u64 > end + 1 {
                    return Err(Failure::from("size mismatch"));
                }
                out.write_all(&chunk).map_err(|e| e.to_string())?;
                offset += chunk.len() as u64;
                progress(chunk.len() as u64);
            }
            if offset == end + 1 {
                Ok(())
            } else {
                Err(Failure::from("size mismatch"))
            }
        }
    };
    if let Some((first_file, first_from, first_end)) = todo.first() {
        // The first range still wanted asks whether the server serves ranges at all. A busy server (429, 5xx) is not a
        // server without ranges: that attempt fails, to be tried again.
        let (first_slot, first) = request(*first_from, *first_end).await?;
        if !serves(&first, *first_from, *first_end) {
            check_status(&first).or_else(|e| if e.retry == Retry::Never { Ok(()) } else { Err(e) })?;
            return Ok(false);
        }
        let rest = todo[1..].iter().map(|(file, from, end)| async move {
            let (_slot, response) = request(*from, *end).await?;
            check_status(&response)?;
            if !serves(&response, *from, *end) {
                return Err(Failure::from(format!("the server stopped serving ranges ({})", response.status())));
            }
            take(file, response, *from, *end).await
        });
        let first = async move {
            let _slot = first_slot;
            take(first_file, first, *first_from, *first_end).await
        };
        let all = std::iter::once(futures_util::future::Either::Left(first)).chain(rest.map(futures_util::future::Either::Right));
        futures_util::future::try_join_all(all).await?;
    }
    // Joined in order into the whole partial file, hashed as it goes.
    let mut out = std::io::BufWriter::new(std::fs::File::create(part).map_err(|e| e.to_string())?);
    for index in 0..ranges.len() {
        let mut input = std::fs::File::open(range_part(part, index)).map_err(|e| e.to_string())?;
        let mut buf = vec![0u8; 1 << 16];
        loop {
            let n = input.read(&mut buf).map_err(|e| e.to_string())?;
            if n == 0 {
                break;
            }
            update(&buf[..n]);
            out.write_all(&buf[..n]).map_err(|e| e.to_string())?;
        }
    }
    out.into_inner().map_err(|e| e.to_string())?.sync_data().map_err(|e| e.to_string())?;
    if std::fs::metadata(part).map(|m| m.len()).ok() != Some(size) {
        return Err(Failure::from("size mismatch"));
    }
    discard_ranges(part);
    Ok(true)
}

/// The downloads in progress, by target: two installs that want the same file (two profiles of one Minecraft version, the
/// same mod in two jobs) share its partial file name, so one waits for the other instead of writing into its partial file
/// (which failed the other's checksum, or with resuming, would have continued someone else's bytes).
type Busy = std::collections::HashMap<std::path::PathBuf, std::sync::Arc<tokio::sync::Mutex<()>>>;
static BUSY: std::sync::LazyLock<std::sync::Mutex<Busy>> = std::sync::LazyLock::new(Default::default);

/// Held while a download writes `target`'s partial file (see [claim]).
pub struct Claim {
    target: std::path::PathBuf,
    guard: Option<tokio::sync::OwnedMutexGuard<()>>,
    /// Another download had the target first (it may have put the file in place meanwhile).
    pub waited: bool,
}

impl Drop for Claim {
    fn drop(&mut self) {
        let lock = self.guard.take().map(|guard| tokio::sync::OwnedMutexGuard::mutex(&guard).clone());
        let mut busy = BUSY.lock().unwrap_or_else(|e| e.into_inner());
        // Forgotten once nobody else holds or waits for it (the map's copy and `lock` are the last two).
        if let Some(lock) = lock {
            if std::sync::Arc::strong_count(&lock) <= 2 {
                busy.remove(&self.target);
            }
        }
    }
}

/// Waits until no other download in this run of Flint is writing `target`, then holds it until the claim is dropped.
pub async fn claim(target: &Path) -> Claim {
    let lock = BUSY.lock().unwrap_or_else(|e| e.into_inner()).entry(target.to_path_buf()).or_default().clone();
    let (guard, waited) = match lock.clone().try_lock_owned() {
        Ok(guard) => (guard, false),
        Err(_) => (lock.lock_owned().await, true),
    };
    Claim { target: target.to_path_buf(), guard: Some(guard), waited }
}

/// How many files download at once: the setting (or caller's cap), but never more than this computer's cores can feed
/// while staying usable (four per core, at least eight: a two-core PC gets eight, as the Modrinth App always uses).
pub fn parallel_for(cap: usize, cores: usize) -> usize {
    cap.min((cores * 4).max(8)).max(1)
}

/// The concurrency for a measured link: under 1.5 MB/s (a slow line or one shared with a stream) many files at once only
/// slow each other down, so at most six run; faster links keep `parallel`.
pub fn parallel_for_link(parallel: usize, bytes_per_second: f64) -> usize {
    if bytes_per_second > 0.0 && bytes_per_second < 1_500_000.0 {
        parallel.min(6)
    } else {
        parallel
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_a_worthwhile_partial_short_of_the_file_is_continued() {
        assert!(!resumable(0, Some(10 << 20)));
        assert!(!resumable(RESUME_MIN - 1, Some(10 << 20)));
        assert!(resumable(RESUME_MIN, Some(10 << 20)));
        assert!(resumable(RESUME_MIN, None));
        // Already whole (or longer than the source says): nothing to continue, it is fetched again.
        assert!(!resumable(10 << 20, Some(10 << 20)));
        assert!(!resumable(11 << 20, Some(10 << 20)));
    }

    #[test]
    fn content_range_is_read_strictly() {
        assert_eq!(parse_content_range("bytes 100-199/1000"), Some((100, 199, Some(1000))));
        assert_eq!(parse_content_range("bytes 0-0/*"), Some((0, 0, None)));
        assert_eq!(parse_content_range("bytes 200-100/1000"), None);
        assert_eq!(parse_content_range("bytes 100-1000/1000"), None);
        assert_eq!(parse_content_range("items 1-2/3"), None);
        assert_eq!(parse_content_range("bytes */1000"), None);
    }

    #[test]
    fn a_partial_is_only_continued_by_exactly_its_rest() {
        let size = Some(1000);
        assert!(continues(206, Some("bytes 600-999/1000"), 600, size));
        // The whole file again, a range elsewhere, or a different file size: start from zero.
        assert!(!continues(200, None, 600, size));
        assert!(!continues(206, Some("bytes 0-999/1000"), 600, size));
        assert!(!continues(206, Some("bytes 600-899/1000"), 600, size));
        assert!(!continues(206, Some("bytes 600-1199/1200"), 600, size));
        assert!(!continues(206, None, 600, size));
        assert!(continues(206, Some("bytes 600-1199/*"), 600, None));
    }

    #[test]
    fn a_range_must_be_exactly_the_one_asked_for() {
        assert!(serves_range(206, Some("bytes 0-99/1000"), 0, 99, 1000));
        assert!(!serves_range(200, Some("bytes 0-99/1000"), 0, 99, 1000));
        assert!(!serves_range(206, Some("bytes 0-98/1000"), 0, 99, 1000));
        assert!(!serves_range(206, Some("bytes 0-99/999"), 0, 99, 1000));
    }

    #[test]
    fn large_files_split_into_ranges_that_cover_every_byte_once() {
        assert!(ranges(RANGED_MIN - 1).is_empty());
        for size in [RANGED_MIN, RANGED_MIN + 1, 66_000_123, 1 << 32] {
            let parts = ranges(size);
            assert!((2..=RANGED_PARTS as usize).contains(&parts.len()), "{size}: {parts:?}");
            assert_eq!(parts[0].0, 0);
            assert_eq!(parts.last().unwrap().1, size - 1);
            for pair in parts.windows(2) {
                assert_eq!(pair[0].1 + 1, pair[1].0, "{size}: {parts:?}");
            }
        }
    }

    #[test]
    fn seeding_reads_exactly_the_kept_bytes() {
        let dir = std::env::temp_dir().join(format!("flint-resume-{}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        let part = dir.join("x.part");
        std::fs::write(&part, b"hello world").unwrap();
        let mut seen = Vec::new();
        seed(&part, 5, |b| seen.extend_from_slice(b)).unwrap();
        assert_eq!(seen, b"hello");
        assert!(seed(&part, 50, |_| {}).is_err());
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn each_range_has_its_own_partial_file() {
        let part = Path::new("/mc/versions/26.3/.26.3.jar.flint-part");
        assert_eq!(range_part(part, 0), Path::new("/mc/versions/26.3/.26.3.jar.r0.flint-part"));
        assert_eq!(range_part(part, 3), Path::new("/mc/versions/26.3/.26.3.jar.r3.flint-part"));
        assert!(range_part(part, 1).to_string_lossy().ends_with(crate::jobs::PART_SUFFIX), "cleaned up as a partial file");
    }

    #[tokio::test]
    async fn one_download_at_a_time_writes_a_target() {
        let target = std::env::temp_dir().join(format!("flint-claim-{}", std::process::id())).join("same.jar");
        let first = claim(&target).await;
        let order = std::sync::Arc::new(std::sync::Mutex::new(Vec::new()));
        let second = {
            let (target, order) = (target.clone(), order.clone());
            tokio::spawn(async move {
                let claim = claim(&target).await;
                assert!(claim.waited);
                order.lock().unwrap().push("second");
            })
        };
        tokio::time::sleep(std::time::Duration::from_millis(50)).await;
        order.lock().unwrap().push("first done");
        drop(first);
        second.await.unwrap();
        assert_eq!(*order.lock().unwrap(), ["first done", "second"], "the second waited for the first");
        // Another file isn't held up, and a finished target is forgotten.
        let _other = claim(&target.with_file_name("other.jar")).await;
        assert!(!BUSY.lock().unwrap().contains_key(&target));
    }


    #[test]
    fn retry_after_reads_seconds_and_http_dates() {
        assert_eq!(retry_after(Some("30"), 0), Some(Duration::from_secs(30)));
        assert_eq!(retry_after(Some(" 0 "), 0), Some(Duration::ZERO));
        // 1994-11-06 08:49:37 UTC is 784111777.
        assert_eq!(retry_after(Some("Sun, 06 Nov 1994 08:49:37 GMT"), 784_111_777 - 45), Some(Duration::from_secs(45)));
        assert_eq!(retry_after(Some("Sun, 06 Nov 1994 08:49:37 GMT"), 784_111_777 + 10), Some(Duration::ZERO), "a date gone by: now");
        assert_eq!(retry_after(Some("Thu, 01 Jan 1970 00:00:00 GMT"), 0), Some(Duration::ZERO));
        assert_eq!(retry_after(Some("Wed, 29 Feb 2028 12:00:00 GMT"), 1_835_438_400 - 5), Some(Duration::from_secs(5)));
        assert_eq!(retry_after(Some("soon"), 0), None);
        assert_eq!(retry_after(None, 0), None);
    }

    #[test]
    fn busy_and_broken_servers_are_asked_again_refusals_are_not() {
        for status in [408, 425, 429, 500, 502, 503, 504] {
            assert!(retryable_status(status), "{status}");
        }
        for status in [400, 401, 403, 404, 410, 416, 501] {
            assert!(!retryable_status(status), "{status}");
        }
    }

    #[test]
    fn backoff_grows_with_jitter_and_honours_retry_after() {
        assert_eq!(backoff(1, Retry::Never), None);
        for attempt in 1..=8 {
            let base = Duration::from_millis(500u64 << (attempt - 1).min(4));
            let wait = backoff(attempt, Retry::Soon).unwrap();
            assert!(wait >= base && wait <= base + base / 4 + Duration::from_millis(50), "{attempt}: {wait:?}");
        }
        let wait = backoff(1, Retry::After(Duration::from_secs(7))).unwrap();
        assert!(wait >= Duration::from_secs(7) && wait < Duration::from_secs(9), "{wait:?}");
        assert!(backoff(1, Retry::After(Duration::from_secs(3600))).unwrap() < RETRY_WAIT_MAX + Duration::from_secs(16), "capped");
    }

    #[test]
    fn a_slow_but_fair_stream_is_never_cut() {
        let window = STALL_WINDOW.as_secs();
        // Nothing at all in a window: stalled, however slow the link.
        assert!(stalled(0, 0, 1));
        assert!(stalled(0, 50_000_000, 32));
        // A fast line: a stream far behind the others (10 KB/s while each other gets 2 MB/s) is reconnected...
        assert!(stalled(10_000 * window, 2_000_000 * window * 32, 32));
        // ...but not one doing well under 64 KB/s when the whole link is that slow: 2 Mbit/s shared by 32 files is 8 KB/s
        // each.
        assert!(!stalled(8_000 * window, 250_000 * window, 32));
        assert!(!stalled(3_000 * window, 250_000 * window, 32), "a stream at a third of its share is still fine");
        assert!(!stalled(1_000 * window, 250_000 * window, 32), "nor at an eighth");
        assert!(stalled(500 * window, 250_000 * window, 32), "a sixteenth is not");
        // At or above 64 KB/s a stream is never stalled.
        assert!(!stalled(STALL_RATE * window, 100_000_000 * window, 4));
    }

    #[tokio::test]
    async fn a_stream_that_stops_delivering_is_cut() {
        use futures_util::StreamExt;
        let chunks = vec![Ok::<Vec<u8>, reqwest::Error>(vec![1u8; 1000])];
        let mut stream = futures_util::stream::iter(chunks).chain(futures_util::stream::pending());
        let mut watch = Watch::with_window(Duration::from_millis(200));
        assert_eq!(watch.next(&mut stream).await.unwrap().map(|c| c.len()), Some(1000));
        let started = Instant::now();
        let error = watch.next(&mut stream).await.unwrap_err();
        assert!(error.message.contains("stalled"), "{error:?}");
        assert_eq!(error.retry, Retry::Soon, "tried again");
        assert!(started.elapsed() < Duration::from_secs(2), "{:?}", started.elapsed());
    }

    #[tokio::test]
    async fn a_stream_that_keeps_delivering_is_left_alone() {
        use futures_util::StreamExt;
        // A chunk every 50 ms for a second: windows of 200 ms each see bytes.
        let mut stream = Box::pin(futures_util::stream::iter(0..20).then(|_| async {
            tokio::time::sleep(Duration::from_millis(50)).await;
            Ok::<Vec<u8>, reqwest::Error>(vec![0u8; 100 * 1024])
        }));
        let mut watch = Watch::with_window(Duration::from_millis(200));
        let mut got = 0;
        while let Some(chunk) = watch.next(&mut stream).await.unwrap() {
            got += chunk.len();
        }
        assert_eq!(got, 20 * 100 * 1024);
    }

    #[test]
    fn fewer_files_at_once_stay_only_when_the_speed_holds() {
        let s = Duration::from_secs;
        // A fast link: decided after the measuring window, nothing changes.
        let mut link = SlowLink::new(32);
        let mut steps = Vec::new();
        for t in 0..30 {
            steps.push(link.tick(s(t), t * 20_000_000));
        }
        assert!(steps.iter().all(|step| *step == LinkStep::Keep));
        // A slow line (1 MB/s whatever the number of files): lowered, and kept lowered.
        let mut link = SlowLink::new(32);
        let steps: Vec<LinkStep> = (0..30).map(|t| link.tick(s(t), t * 1_000_000)).filter(|s| *s != LinkStep::Keep).collect();
        assert_eq!(steps, [LinkStep::Lower(26)]);
        // A far-away link (slow because of round trips): lowering halves the speed, so the files come back.
        let mut link = SlowLink::new(32);
        let (mut bytes, mut rate, mut steps) = (0u64, 1_000_000u64, Vec::new());
        for t in 0..30 {
            let step = link.tick(s(t), bytes);
            if step == LinkStep::Lower(26) {
                rate = 400_000;
            }
            if step == LinkStep::Restore(26) {
                rate = 1_000_000;
            }
            if step != LinkStep::Keep {
                steps.push(step);
            }
            bytes += rate;
        }
        assert_eq!(steps, [LinkStep::Lower(26), LinkStep::Restore(26)]);
        // Few files at once already: nothing to lower.
        let mut link = SlowLink::new(4);
        assert!((0..30).all(|t| link.tick(s(t), t * 100_000) == LinkStep::Keep));
    }

    #[test]
    fn concurrency_follows_cores_and_the_link() {
        assert_eq!(parallel_for(32, 2), 8);
        assert_eq!(parallel_for(32, 4), 16);
        assert_eq!(parallel_for(32, 12), 32);
        assert_eq!(parallel_for(4, 12), 4);
        assert_eq!(parallel_for(0, 2), 1);
        assert_eq!(parallel_for_link(32, 800_000.0), 6);
        assert_eq!(parallel_for_link(4, 800_000.0), 4);
        assert_eq!(parallel_for_link(32, 5_000_000.0), 32);
        assert_eq!(parallel_for_link(32, 0.0), 32);
    }
}
