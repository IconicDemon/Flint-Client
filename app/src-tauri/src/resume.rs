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
) -> Result<bool, String> {
    use futures_util::StreamExt;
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
    let request = |start: u64, end: u64| client.get(url).header(reqwest::header::RANGE, range_of(start, end)).send();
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
            while let Some(chunk) = stream.next().await {
                if let Some(error) = stop() {
                    return Err(error);
                }
                let chunk = chunk.map_err(|e| crate::core::friendly_network(&e))?;
                if offset + chunk.len() as u64 > end + 1 {
                    return Err("size mismatch".to_owned());
                }
                out.write_all(&chunk).map_err(|e| e.to_string())?;
                offset += chunk.len() as u64;
                progress(chunk.len() as u64);
            }
            if offset == end + 1 {
                Ok(())
            } else {
                Err("size mismatch".to_owned())
            }
        }
    };
    if let Some((first_file, first_from, first_end)) = todo.first() {
        // The first range still wanted asks whether the server serves ranges at all.
        let first = request(*first_from, *first_end).await.map_err(|e| crate::core::friendly_network(&e))?;
        if !serves(&first, *first_from, *first_end) {
            return Ok(false);
        }
        let rest = todo[1..].iter().map(|(file, from, end)| async move {
            let response = request(*from, *end).await.map_err(|e| crate::core::friendly_network(&e))?;
            if !serves(&response, *from, *end) {
                return Err(format!("the server stopped serving ranges ({})", response.status()));
            }
            take(file, response, *from, *end).await
        });
        let all = std::iter::once(futures_util::future::Either::Left(take(first_file, first, *first_from, *first_end))).chain(rest.map(futures_util::future::Either::Right));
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
        return Err("size mismatch".to_owned());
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
