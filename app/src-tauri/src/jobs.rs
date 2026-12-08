use crate::core::*;
use serde::Serialize;
use serde_json::Value;
use sha1::Sha1;
use sha2::{Digest, Sha256, Sha512};
use std::collections::HashMap;
use std::io::Write;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};
use tauri::{AppHandle, Emitter, Manager, State};

pub const PART_SUFFIX: &str = ".flint-part";

#[derive(Serialize, Clone)]
#[serde(rename_all = "camelCase")]
pub struct Job {
    pub id: String,
    pub kind: String,
    pub profile_id: Option<String>,
    pub title: String,
    pub state: String,
    pub stage: String,
    pub file: Option<String>,
    pub bytes_done: u64,
    pub bytes_total: Option<u64>,
    pub items_done: usize,
    pub items_total: usize,
    pub message: Option<String>,
    pub result: Option<Value>,
    pub created_at: u64,
}

pub struct Jobs {
    map: Mutex<Vec<Job>>,
    cancel: Mutex<HashMap<String, Arc<AtomicBool>>>,
    last_emit: Mutex<HashMap<String, Instant>>,
    pub slots: Arc<tokio::sync::Semaphore>,
}

impl Default for Jobs {
    fn default() -> Self {
        Self::with_slots(crate::storage::INSTALLS_DEFAULT as usize)
    }
}

impl Jobs {
    /// Jobs that run `slots` at a time (Settings → Storage → "Installs at once", read when Flint starts).
    pub fn with_slots(slots: usize) -> Self {
        Self {
            map: Mutex::new(Vec::new()),
            cancel: Mutex::new(HashMap::new()),
            last_emit: Mutex::new(HashMap::new()),
            slots: Arc::new(tokio::sync::Semaphore::new(slots.max(1))),
        }
    }

    /// Whether any job is waiting or running.
    pub fn any_active(&self) -> bool {
        self.map.lock().unwrap().iter().any(|j| j.state == "queued" || j.state == "running")
    }

    pub fn create(&self, app: &AppHandle, kind: &str, profile_id: Option<&str>, title: &str, items_total: usize) -> (String, Arc<AtomicBool>) {
        let id = format!("j{}", random_hex(5));
        let job = Job {
            id: id.clone(),
            kind: kind.to_owned(),
            profile_id: profile_id.map(str::to_owned),
            title: title.chars().take(120).collect(),
            state: "queued".into(),
            stage: "Waiting".into(),
            file: None,
            bytes_done: 0,
            bytes_total: None,
            items_done: 0,
            items_total,
            message: None,
            result: None,
            created_at: now_secs(),
        };
        let flag = Arc::new(AtomicBool::new(false));
        {
            let mut map = self.map.lock().unwrap();
            map.retain(|j| j.state == "queued" || j.state == "running" || now_secs().saturating_sub(j.created_at) < 3600);
            if map.len() > 60 {
                map.remove(0);
            }
            map.push(job.clone());
        }
        self.cancel.lock().unwrap().insert(id.clone(), flag.clone());
        let _ = app.emit("job", &job);
        (id, flag)
    }

    /// Applies a change and emits it. Byte-progress updates are throttled; state changes are not.
    pub fn update(&self, app: &AppHandle, id: &str, throttle: bool, f: impl FnOnce(&mut Job)) {
        let snapshot = {
            let mut map = self.map.lock().unwrap();
            let Some(job) = map.iter_mut().find(|j| j.id == id) else { return };
            f(job);
            job.clone()
        };
        if throttle {
            let mut last = self.last_emit.lock().unwrap();
            let now = Instant::now();
            if last.get(id).is_some_and(|t| now.duration_since(*t) < Duration::from_millis(140)) {
                return;
            }
            last.insert(id.to_owned(), now);
        }
        let _ = app.emit("job", &snapshot);
    }

    pub fn finish(&self, app: &AppHandle, id: &str, outcome: &CmdResult<Value>) {
        let cancelled = self.is_cancelled(id);
        self.update(app, id, false, |job| match outcome {
            Ok(result) => {
                job.state = "done".into();
                job.stage = "Done".into();
                job.result = Some(result.clone());
            }
            Err(_) if cancelled => {
                job.state = "cancelled".into();
                job.stage = "Cancelled".into();
                job.message = Some("Cancelled. Nothing partial was kept.".into());
            }
            Err(e) => {
                job.state = "failed".into();
                job.stage = "Failed".into();
                job.message = Some(e.clone());
            }
        });
        self.cancel.lock().unwrap().remove(id);
        self.last_emit.lock().unwrap().remove(id);
        // Settings → Troubleshooting → Error history.
        if let (Err(error), false) = (outcome, cancelled) {
            let title = self.map.lock().unwrap().iter().find(|j| j.id == id).map(|j| j.title.clone()).unwrap_or_default();
            crate::troubleshoot::record(&app.state::<AppState>().paths.root, "job", &title, error, None);
        }
    }

    pub fn is_cancelled(&self, id: &str) -> bool {
        self.cancel.lock().unwrap().get(id).is_some_and(|f| f.load(Ordering::Relaxed))
    }

    /// Whether a job for profile `id` is waiting or running.
    pub fn active_for(&self, id: &str) -> bool {
        self.map.lock().unwrap().iter().any(|j| j.profile_id.as_deref() == Some(id) && (j.state == "queued" || j.state == "running"))
    }

    pub fn list(&self) -> Vec<Job> {
        self.map.lock().unwrap().clone()
    }

    pub fn cancel(&self, id: &str) {
        if let Some(flag) = self.cancel.lock().unwrap().get(id) {
            flag.store(true, Ordering::Relaxed);
        }
    }

    pub fn dismiss(&self, id: &str) {
        self.map.lock().unwrap().retain(|j| j.id != id || j.state == "queued" || j.state == "running");
    }

    /// The Downloads panel's Clear all: every finished entry (done, failed, cancelled) leaves the history; what is waiting or
    /// running stays. Only the list changes: nothing installed is touched.
    pub fn clear_finished(&self) {
        self.map.lock().unwrap().retain(|j| j.state == "queued" || j.state == "running");
    }
}

pub enum Expected<'a> {
    Sha512(&'a str),
    Sha1(&'a str),
    /// A hash Flint pins itself (the Recap encoder's Maven artifacts).
    Sha256(&'a str),
}

pub struct Fetch<'a> {
    pub url: &'a str,
    pub expected: Expected<'a>,
    pub max_bytes: u64,
    pub allowed_hosts: &'a [&'a str],
    /// One of several downloads running at once for this job: the job's file and byte counts are left to the caller (they
    /// would jump between files), only cancellation is honoured.
    pub quiet: bool,
}

/// Cap for a download whose source publishes no size. Every download is checked against its published hash,
/// so this only stops a misbehaving host from filling the disk.
pub const UNLISTED_MAX: u64 = 16 * 1024 * 1024 * 1024;

/// The most a download may be: exactly the size its source lists for it, whatever that is (Flashback is
/// about 200 MB, some resource packs are gigabytes), or `UNLISTED_MAX` when no size is listed.
pub fn listed_cap(listed: Option<u64>) -> u64 {
    listed.filter(|&size| size > 0).unwrap_or(UNLISTED_MAX)
}

pub fn host_allowed(url: &str, hosts: &[&str]) -> CmdResult<url::Url> {
    let parsed = url::Url::parse(url).map_err(|_| "Invalid download address".to_string())?;
    // Plain http only from this computer, and only when the list names it (a development CurseForge proxy, never a
    // release build's list).
    let loopback = matches!(parsed.host_str(), Some("127.0.0.1" | "localhost"));
    let scheme_ok = parsed.scheme() == "https" || (parsed.scheme() == "http" && loopback);
    if !scheme_ok || !parsed.host_str().is_some_and(|h| hosts.contains(&h)) {
        return Err(format!("Refused a download from an unverified source ({})", parsed.host_str().unwrap_or("unknown")));
    }
    Ok(parsed)
}

/// Streams a file to `<target>.flint-part`, verifies its published hash, then moves it into place.
/// A mismatched file is always removed, so an interrupted download never looks installed; a dropped connection keeps a
/// large partial file to be continued (resume.rs). Two jobs downloading the same target take turns (`resume::claim`), so
/// neither writes into the other's partial file.
///
/// A dropped or stalled connection, a busy server (429, 5xx, after its `Retry-After`) and a corrupted transfer are tried
/// again (`resume::ATTEMPTS`, waiting `resume::backoff`), each try continuing what the last one kept; a refusal (404) is
/// not. The job's progress for the file never goes back between tries.
pub async fn download_verified(app: &AppHandle, state: &AppState, job: &str, fetch: Fetch<'_>, target: &Path) -> CmdResult<u64> {
    let parsed = host_allowed(fetch.url, fetch.allowed_hosts)?;
    let file_name = target.file_name().and_then(|n| n.to_str()).unwrap_or("file").to_owned();
    let _claim = crate::resume::claim(target).await;
    if let Some(parent) = target.parent() {
        std::fs::create_dir_all(parent).map_err(err("Could not create the folder"))?;
    }
    if !fetch.quiet {
        state.jobs.update(app, job, false, |j| {
            j.state = "running".into();
            j.stage = "Downloading".into();
            j.file = Some(file_name.clone());
            j.bytes_done = 0;
            j.bytes_total = (fetch.max_bytes < UNLISTED_MAX).then_some(fetch.max_bytes);
        });
    }
    let mut last = crate::resume::Failure::from("no attempt was made");
    let mut checksum_failures = 0;
    for attempt in 0..crate::resume::ATTEMPTS {
        if attempt > 0 {
            let Some(wait) = crate::resume::backoff(attempt, last.retry) else { break };
            let until = Instant::now() + wait;
            while Instant::now() < until {
                if state.jobs.is_cancelled(job) {
                    return Err("Cancelled".into());
                }
                tokio::time::sleep(until.saturating_duration_since(Instant::now()).min(Duration::from_millis(250))).await;
            }
        }
        match download_attempt(app, state, job, &fetch, &parsed, target).await {
            Ok(size) => return Ok(size),
            Err(e) if e.message == "Cancelled" => return Err(e.message),
            Err(mut e) => {
                if e.message.contains("failed its integrity check") {
                    checksum_failures += 1;
                    if checksum_failures >= crate::resume::CHECKSUM_ATTEMPTS {
                        e.retry = crate::resume::Retry::Never;
                    }
                }
                eprintln!("[flint] download attempt {} failed: {file_name}: {}", attempt + 1, e.message);
                last = e;
            }
        }
    }
    Err(last.message)
}

/// One try of [download_verified].
async fn download_attempt(app: &AppHandle, state: &AppState, job: &str, fetch: &Fetch<'_>, parsed: &url::Url, target: &Path) -> Result<u64, crate::resume::Failure> {
    use crate::resume::Failure;
    let file_name = target.file_name().and_then(|n| n.to_str()).unwrap_or("file").to_owned();
    let part = part_path(target);
    let quiet = fetch.quiet;
    let listed = (fetch.max_bytes < UNLISTED_MAX).then_some(fetch.max_bytes);
    // Progress only grows within a file: a retry that starts lower doesn't take the bar back.
    let show = |done: u64, total: Option<u64>| {
        if !quiet {
            state.jobs.update(app, job, false, |j| {
                j.bytes_done = j.bytes_done.max(done);
                j.bytes_total = total;
            });
        }
    };
    // A large file with a listed size, from a server that serves ranges: a few ranges at once (resume.rs), hashed once whole.
    if let Some(size) = listed.filter(|size| *size >= crate::resume::RANGED_MIN) {
        show(0, Some(size));
        let done = std::sync::atomic::AtomicU64::new(0);
        let progress = |n: u64| {
            let now = done.fetch_add(n, Ordering::Relaxed) + n;
            if !quiet {
                state.jobs.update(app, job, true, |j| j.bytes_done = j.bytes_done.max(now));
            }
        };
        let stop = || state.jobs.is_cancelled(job).then(|| "Cancelled".to_owned());
        // Hashed as the ranges are joined, in the one pass the checksum needs.
        let (mut sha512, mut sha1, mut sha256) = (Sha512::new(), Sha1::new(), Sha256::new());
        let mut update = |b: &[u8]| match fetch.expected {
            Expected::Sha512(_) => sha512.update(b),
            Expected::Sha1(_) => sha1.update(b),
            Expected::Sha256(_) => sha256.update(b),
        };
        let fetched = crate::resume::fetch_ranges(&state.stream_http, parsed.as_str(), &part, size, &progress, &stop, &mut update).await;
        match fetched {
            Ok(true) => {
                let ok = match fetch.expected {
                    Expected::Sha512(h) => hex::encode(sha512.finalize()).eq_ignore_ascii_case(h),
                    Expected::Sha1(h) => hex::encode(sha1.finalize()).eq_ignore_ascii_case(h),
                    Expected::Sha256(h) => hex::encode(sha256.finalize()).eq_ignore_ascii_case(h),
                };
                if !ok {
                    let _ = std::fs::remove_file(&part);
                    crate::resume::discard_ranges(&part);
                    return Err(format!("{file_name} failed its integrity check, so it wasn't installed").into());
                }
                std::fs::rename(&part, target).map_err(err("Could not finish installing"))?;
                return Ok(size);
            }
            // The server doesn't serve ranges: one stream, below.
            Ok(false) => {}
            Err(e) => {
                let _ = std::fs::remove_file(&part);
                // Wrong bytes or a cancelled job keep nothing; a dropped connection keeps the ranges to be continued.
                if e.message == "Cancelled" || e.message == "size mismatch" {
                    crate::resume::discard_ranges(&part);
                }
                return Err(if e.message == "Cancelled" { e } else { Failure { message: format!("Download failed: {}", e.message), retry: e.retry } });
            }
        }
    }
    let mut sha512 = Sha512::new();
    let mut sha1 = Sha1::new();
    let mut sha256 = Sha256::new();
    // What an interrupted download of this file left (kept by `clean_partials` and by a failed attempt): continued.
    let have = std::fs::metadata(&part).map(|m| m.len()).unwrap_or(0);
    let mut from = 0;
    if crate::resume::resumable(have, listed)
        && crate::resume::seed(&part, have, |b| {
            sha512.update(b);
            sha1.update(b);
            sha256.update(b);
        })
        .is_ok()
    {
        from = have;
    } else {
        (sha512, sha1, sha256) = (Sha512::new(), Sha1::new(), Sha256::new());
    }
    let mut request = state.stream_http.get(parsed.clone());
    if from > 0 {
        request = request.header(reqwest::header::RANGE, crate::resume::range_from(from));
    }
    // A request slot shared with every other download (resume::INFLIGHT_MAX), held until this stream ends.
    let _slot = crate::resume::slot().await;
    let failed = |e: Failure| Failure { message: format!("Download failed: {}", e.message), retry: e.retry };
    let response = request.send().await.map_err(|e| failed(Failure::from(friendly_network(&e))))?;
    if from > 0 {
        let content_range = response.headers().get(reqwest::header::CONTENT_RANGE).and_then(|v| v.to_str().ok());
        if !crate::resume::continues(response.status().as_u16(), content_range, from, listed) {
            // A busy server keeps the partial file for the next try; the whole file coming instead (or something else)
            // starts from zero.
            crate::resume::check_status(&response).or_else(|e| if e.retry == crate::resume::Retry::Never { Ok(()) } else { Err(failed(e)) })?;
            let _ = std::fs::remove_file(&part);
            (sha512, sha1, sha256, from) = (Sha512::new(), Sha1::new(), Sha256::new(), 0);
            if response.status() != reqwest::StatusCode::OK {
                return Err(format!("Download failed: the server didn't continue it ({})", response.status()).into());
            }
        }
    }
    crate::resume::check_status(&response).map_err(failed)?;
    let total = response.content_length().map(|rest| rest + from);
    if total.is_some_and(|t| t > fetch.max_bytes) {
        return Err(Failure::never(format!("{file_name} is larger than its source said it would be, so it wasn't installed")));
    }
    show(from, total);
    let mut network_failure = false;
    let result: Result<u64, Failure> = async {
        let mut out = if from > 0 {
            std::fs::OpenOptions::new().append(true).open(&part).map_err(err("Could not write the download"))?
        } else {
            std::fs::File::create(&part).map_err(err("Could not write the download"))?
        };
        let mut done: u64 = from;
        let mut stream = response.bytes_stream();
        // A stream that stalls is cut (resume::Watch); the next try continues the partial file.
        let mut watch = crate::resume::Watch::new();
        loop {
            let chunk = match watch.next(&mut stream).await {
                Ok(Some(chunk)) => chunk,
                Ok(None) => break,
                Err(e) => {
                    network_failure = true;
                    return Err(failed(e));
                }
            };
            if state.jobs.is_cancelled(job) {
                return Err(Failure::never("Cancelled"));
            }
            done += chunk.len() as u64;
            if done > fetch.max_bytes {
                return Err(Failure::never(format!("{file_name} is larger than its source said it would be, so it wasn't installed")));
            }
            sha512.update(&chunk);
            sha1.update(&chunk);
            sha256.update(&chunk);
            out.write_all(&chunk).map_err(err("Could not write the download"))?;
            if !quiet {
                state.jobs.update(app, job, true, |j| j.bytes_done = j.bytes_done.max(done));
            }
        }
        out.flush().map_err(err("Could not write the download"))?;
        drop(out);
        if !quiet {
            state.jobs.update(app, job, false, |j| {
                j.stage = "Verifying".into();
                j.bytes_done = j.bytes_done.max(done);
            });
        }
        let ok = match fetch.expected {
            Expected::Sha512(h) => hex::encode(sha512.finalize()).eq_ignore_ascii_case(h),
            Expected::Sha1(h) => hex::encode(sha1.finalize()).eq_ignore_ascii_case(h),
            Expected::Sha256(h) => hex::encode(sha256.finalize()).eq_ignore_ascii_case(h),
        };
        if !ok {
            return Err(format!("{file_name} failed its integrity check, so it wasn't installed").into());
        }
        std::fs::rename(&part, target).map_err(err("Could not finish installing"))?;
        Ok(done)
    }
    .await;
    // A dropped or stalled connection keeps what arrived, to be continued (resume.rs); any other failure keeps nothing.
    let keep = network_failure && std::fs::metadata(&part).is_ok_and(|m| crate::resume::resumable(m.len(), listed));
    if result.is_err() && !keep {
        let _ = std::fs::remove_file(&part);
    }
    result
}

pub fn part_path(target: &Path) -> PathBuf {
    let name = target.file_name().and_then(|n| n.to_str()).unwrap_or("file");
    target.with_file_name(format!(".{name}{PART_SUFFIX}"))
}

/// Whether a folder in `profiles/` is a staging folder Flint made for a profile still being copied in (an import, a
/// duplicate, a modpack): exactly `<id>.flint-importing` with a 12-character hex id. A profile's own folder can never look
/// like that (`profilefolder::wanted`), so a player's profile named "... .flint-importing" is never taken for one.
pub fn is_staging_name(name: &str) -> bool {
    name.strip_suffix(".flint-importing").is_some_and(|id| id.len() == 12 && id.bytes().all(|b| b.is_ascii_hexdigit()))
}

/// A partial download kept for the next try of the same file (resume.rs): large enough to be worth continuing and from
/// the last three days. The download checks the finished file's hash, so a partial of another file can't get through.
fn worth_continuing(entry: &std::fs::DirEntry) -> bool {
    entry.metadata().is_ok_and(|m| {
        m.len() >= crate::resume::RESUME_MIN && m.modified().ok().and_then(|t| t.elapsed().ok()).is_some_and(|age| age < Duration::from_secs(3 * 24 * 3600))
    })
}

/// Removes leftovers from downloads that were interrupted by a crash or forced quit (a large recent one is kept, to be
/// continued: `worth_continuing`).
pub fn clean_partials(root: &Path) {
    let Ok(profiles) = std::fs::read_dir(root.join("profiles")) else { return };
    for profile in profiles.flatten() {
        let dir = profile.path();
        let name = profile.file_name().to_string_lossy().to_string();
        if is_staging_name(&name) && dir.is_dir() {
            let _ = std::fs::remove_dir_all(&dir);
            continue;
        }
        let mut folders = vec![dir.join("mods"), dir.join("resourcepacks"), dir.join("shaderpacks")];
        if let Ok(worlds) = std::fs::read_dir(dir.join("saves")) {
            folders.extend(worlds.flatten().map(|w| w.path().join("datapacks")));
        }
        for folder in folders {
            if let Ok(entries) = std::fs::read_dir(&folder) {
                for entry in entries.flatten() {
                    if entry.file_name().to_string_lossy().ends_with(PART_SUFFIX) && !worth_continuing(&entry) {
                        let _ = std::fs::remove_file(entry.path());
                    }
                }
            }
        }
    }
}

/// Runs a job in the background, limited to a couple at a time so installs never saturate the network.
pub fn spawn<F, Fut>(app: &AppHandle, id: String, work: F)
where
    F: FnOnce(AppHandle, String) -> Fut + Send + 'static,
    Fut: std::future::Future<Output = CmdResult<Value>> + Send + 'static,
{
    let app = app.clone();
    tauri::async_runtime::spawn(async move {
        let state = app.state::<AppState>();
        let permit = state.jobs.slots.clone().acquire_owned().await;
        let outcome = if state.jobs.is_cancelled(&id) {
            Err("Cancelled".to_string())
        } else {
            // Run as its own task so a panic inside the work still finishes the job (as failed)
            // instead of leaving it "running" forever.
            tauri::async_runtime::spawn(work(app.clone(), id.clone()))
                .await
                .unwrap_or_else(|_| Err("Something went wrong while working on this. Try again.".to_string()))
        };
        drop(permit);
        let state = app.state::<AppState>();
        state.jobs.finish(&app, &id, &outcome);
    });
}

#[tauri::command]
pub fn jobs_list(state: State<'_, AppState>) -> Vec<Job> {
    state.jobs.list()
}

#[tauri::command]
pub fn job_cancel(state: State<'_, AppState>, id: String) {
    state.jobs.cancel(&id);
}

#[tauri::command]
pub fn job_dismiss(state: State<'_, AppState>, id: String) {
    state.jobs.dismiss(&id);
}

#[tauri::command]
pub fn jobs_clear_finished(state: State<'_, AppState>) {
    state.jobs.clear_finished();
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn downloads_come_over_https_from_listed_hosts_or_a_listed_loopback() {
        assert!(host_allowed("https://cdn.modrinth.com/data/x.jar", &["cdn.modrinth.com"]).is_ok());
        assert!(host_allowed("http://cdn.modrinth.com/data/x.jar", &["cdn.modrinth.com"]).is_err(), "plain http from the internet");
        assert!(host_allowed("https://evil.example/x.jar", &["cdn.modrinth.com"]).is_err());
        // A development CurseForge proxy on this computer serves its own files, only when the list names it.
        let dev = crate::curseforge::CurseForge::from_env(false).download_hosts();
        assert!(host_allowed("http://127.0.0.1:4810/files/5/1/a.jar", dev).is_err(), "release lists never name loopback");
        assert!(host_allowed("http://127.0.0.1:4810/files/5/1/a.jar", &["edge.forgecdn.net", "127.0.0.1"]).is_ok());
        assert!(host_allowed("http://10.0.0.5/x.jar", &["10.0.0.5"]).is_err(), "http only on loopback");
        assert!(host_allowed("https://edge.forgecdn.net/files/1/2/a.jar", crate::curseforge::CDN).is_ok());
    }

    #[test]
    fn clear_all_empties_the_history_but_keeps_what_is_still_working() {
        let jobs = Jobs::with_slots(1);
        let job = |id: &str, state: &str| Job {
            id: id.into(),
            kind: "install".into(),
            profile_id: None,
            title: id.into(),
            state: state.into(),
            stage: String::new(),
            file: None,
            bytes_done: 0,
            bytes_total: None,
            items_done: 0,
            items_total: 0,
            message: None,
            result: None,
            created_at: 0,
        };
        jobs.map.lock().unwrap().extend([job("a", "done"), job("b", "running"), job("c", "failed"), job("d", "queued"), job("e", "cancelled")]);
        jobs.clear_finished();
        let left: Vec<String> = jobs.list().into_iter().map(|j| j.id).collect();
        assert_eq!(left, ["b", "d"]);
    }

    #[test]
    fn a_download_may_be_as_large_as_its_source_lists() {
        // Flashback 0.43.6 for 26.3 is about 200 MB; no kind of content has a fixed ceiling.
        assert_eq!(listed_cap(Some(205_000_000)), 205_000_000);
        assert_eq!(listed_cap(Some(3 * 1024 * 1024 * 1024)), 3 * 1024 * 1024 * 1024);
        assert_eq!(listed_cap(None), UNLISTED_MAX);
        assert_eq!(listed_cap(Some(0)), UNLISTED_MAX);
    }
}
