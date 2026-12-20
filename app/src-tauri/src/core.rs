use reqwest::{Client, Response};
use serde::{de::DeserializeOwned, Serialize};
use serde_json::Value;
use std::collections::HashMap;
use std::path::{Path, PathBuf};
use std::sync::atomic::AtomicBool;
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};

pub const USER_AGENT: &str = concat!(
    "FlintClient/",
    env!("CARGO_PKG_VERSION"),
    " (+https://github.com/flintclient; desktop launcher)"
);

pub struct Paths {
    pub root: PathBuf,
    /// Each profile's folder name under `profiles/`, by id (profilefolder.rs); a profile not listed is in a folder
    /// named by its id.
    folders: std::sync::RwLock<HashMap<String, String>>,
}

impl Paths {
    pub fn new(root: PathBuf) -> Self {
        Self { root, folders: Default::default() }
    }
    pub fn set_folder(&self, id: &str, folder: &str) {
        self.folders.write().unwrap_or_else(|e| e.into_inner()).insert(id.to_owned(), folder.to_owned());
    }
    pub fn set_folders(&self, profiles: &[crate::data::Profile]) {
        let mut folders = self.folders.write().unwrap_or_else(|e| e.into_inner());
        folders.clear();
        folders.extend(profiles.iter().filter_map(|p| Some((p.id.clone(), p.folder.clone()?))));
    }
    pub fn settings(&self) -> PathBuf {
        self.root.join("settings.json")
    }
    pub fn onboarding(&self) -> PathBuf {
        self.root.join("onboarding.json")
    }
    pub fn accounts(&self) -> PathBuf {
        self.root.join("accounts.json")
    }
    pub fn profiles(&self) -> PathBuf {
        self.root.join("profiles.json")
    }
    pub fn profile_dir(&self, id: &str) -> PathBuf {
        let folders = self.folders.read().unwrap_or_else(|e| e.into_inner());
        self.root.join("profiles").join(folders.get(id).map_or(id, String::as_str))
    }
    pub fn game(&self) -> PathBuf {
        self.root.join("minecraft")
    }
    pub fn runtimes(&self) -> PathBuf {
        self.root.join("runtimes")
    }
    pub fn cache(&self) -> PathBuf {
        self.root.join("cache")
    }
}

#[derive(Clone)]
pub struct CachedToken {
    pub token: String,
    pub expires: Instant,
}

pub struct RunningGame {
    pub kill: Option<tokio::sync::oneshot::Sender<()>>,
}

/// Lets concurrent callers share one in-flight operation per key. Whoever arrives while another
/// caller is working waits for it and then reuses its result (read back through `cached`) or its
/// failure, instead of repeating the work. Used so that simultaneous requests for an account's
/// token cause a single keychain read and a single Microsoft refresh.
#[derive(Default)]
pub struct SingleFlight {
    locks: Mutex<HashMap<String, Arc<tokio::sync::Mutex<()>>>>,
    failures: Mutex<HashMap<String, (Instant, String)>>,
}

impl SingleFlight {
    pub async fn run<T, Fut>(&self, key: &str, cached: impl Fn() -> Option<T>, work: impl FnOnce() -> Fut) -> CmdResult<T>
    where
        Fut: std::future::Future<Output = CmdResult<T>>,
    {
        if let Some(value) = cached() {
            return Ok(value);
        }
        let asked = Instant::now();
        let lock = self.locks.lock().unwrap().entry(key.to_owned()).or_default().clone();
        let _turn = lock.lock().await;
        if let Some(value) = cached() {
            return Ok(value);
        }
        if let Some((at, error)) = self.failures.lock().unwrap().get(key) {
            if *at >= asked {
                return Err(error.clone());
            }
        }
        let result = work().await;
        match &result {
            Ok(_) => {
                self.failures.lock().unwrap().remove(key);
            }
            Err(error) => {
                self.failures.lock().unwrap().insert(key.to_owned(), (Instant::now(), error.clone()));
            }
        }
        result
    }
}

pub struct AppState {
    pub http: Client,
    pub stream_http: Client,
    pub paths: Paths,
    pub qa: bool,
    pub force_onboarding: bool,
    pub keyring_service: String,
    pub file_lock: tokio::sync::Mutex<()>,
    pub sign_in_cancel: Mutex<Option<tokio::sync::oneshot::Sender<()>>>,
    pub minecraft_tokens: Mutex<HashMap<String, CachedToken>>,
    pub token_refresh: SingleFlight,
    pub credentials: Box<dyn crate::auth::CredentialStore>,
    /// Refresh tokens already read from (or written to) the credential store during this run.
    pub refresh_tokens: Mutex<HashMap<String, String>>,
    /// Accounts whose keychain read macOS refused this run; not retried automatically.
    pub keychain_blocked: Mutex<std::collections::HashSet<String>>,
    /// Flint AI's gateway session and the account (uuid) it was made for.
    pub gateway_session: Mutex<Option<(String, CachedToken)>>,
    pub profile_states: Mutex<HashMap<String, Value>>,
    pub install_cancel: Mutex<HashMap<String, Arc<AtomicBool>>>,
    pub running: Mutex<HashMap<String, RunningGame>>,
    pub ai_cancel: Mutex<HashMap<String, tokio::sync::oneshot::Sender<()>>>,
    pub modrinth: crate::modrinth::Modrinth,
    /// CurseForge through Flint's Store proxy (curseforge.rs).
    pub curseforge: crate::curseforge::CurseForge,
    pub jobs: crate::jobs::Jobs,
    /// The channel to the games Flint started (their account card).
    pub game_link: crate::gamelink::GameLink,
    /// The Flint Store: its address and this run's Store sessions (store/mod.rs).
    pub store: crate::store::StoreState,
    /// Friends: its server, this run's session and the last state (social.rs).
    pub social: crate::social::Social,
}

pub type CmdResult<T> = Result<T, String>;

pub fn now_secs() -> u64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_secs())
        .unwrap_or(0)
}

pub fn err<E: std::fmt::Display>(context: &str) -> impl Fn(E) -> String + '_ {
    move |error| format!("{context}: {error}")
}

pub fn read_json<T: DeserializeOwned + Default>(path: &Path) -> T {
    std::fs::read(path)
        .ok()
        .and_then(|bytes| serde_json::from_slice(&bytes).ok())
        .unwrap_or_default()
}

pub fn read_json_opt<T: DeserializeOwned>(path: &Path) -> Option<T> {
    std::fs::read(path)
        .ok()
        .and_then(|bytes| serde_json::from_slice(&bytes).ok())
}

pub fn write_json<T: Serialize>(path: &Path, value: &T) -> CmdResult<()> {
    if let Some(parent) = path.parent() {
        std::fs::create_dir_all(parent).map_err(err("Could not create the data folder"))?;
    }
    let bytes = serde_json::to_vec_pretty(value).map_err(|e| e.to_string())?;
    let tmp = path.with_extension("json.tmp");
    std::fs::write(&tmp, bytes).map_err(err("Could not save data"))?;
    std::fs::rename(&tmp, path).map_err(err("Could not save data"))
}

/// Suffix of the temporary file `write_atomic` writes beside its target (`.<name>.flint-tmp`).
pub const TMP_SUFFIX: &str = ".flint-tmp";

/// Writes `bytes` to `path` so the file is always either the old one or the complete new one, even after a
/// crash or power cut: written beside it as `.<name>.flint-tmp`, flushed to disk, renamed over it, and the
/// folder flushed. The new file keeps the old one's permissions. A link is never replaced (that would quietly
/// unlink a file shared with something else). The temporary file never outlives a failed write; one left by
/// a crash is removed at the next start (`gamesettings::clean_interrupted_writes`).
pub fn write_atomic(path: &Path, bytes: &[u8]) -> CmdResult<()> {
    write_atomic_with(path, bytes, || Ok(()))
}

/// `write_atomic` with a step between writing the temporary file and renaming it, which tests use to
/// simulate a failure at that point.
pub fn write_atomic_with(path: &Path, bytes: &[u8], before_rename: impl FnOnce() -> std::io::Result<()>) -> CmdResult<()> {
    use std::io::Write;
    let name = path.file_name().and_then(|n| n.to_str()).ok_or("Invalid file name")?;
    let parent = path.parent().ok_or("Invalid file name")?;
    let existing = std::fs::symlink_metadata(path).ok();
    if existing.as_ref().is_some_and(|m| m.file_type().is_symlink()) {
        return Err(format!("{name} is a link to another file, so Flint won't replace it."));
    }
    std::fs::create_dir_all(parent).map_err(err("Could not create the folder"))?;
    let tmp = parent.join(format!(".{name}{TMP_SUFFIX}"));
    let written = (|| {
        let mut file = std::fs::File::create(&tmp)?;
        file.write_all(bytes)?;
        file.sync_all()?;
        drop(file);
        if let Some(meta) = &existing {
            std::fs::set_permissions(&tmp, meta.permissions())?;
        }
        before_rename()?;
        std::fs::rename(&tmp, path)?;
        sync_dir(parent);
        Ok::<_, std::io::Error>(())
    })();
    if written.is_err() {
        let _ = std::fs::remove_file(&tmp);
    }
    written.map_err(|e| format!("Could not save {name}: {e}"))
}

/// Flushes a folder's entries (a rename or a new file in it) to disk, where the system allows it.
pub fn sync_dir(dir: &Path) {
    #[cfg(unix)]
    if let Ok(handle) = std::fs::File::open(dir) {
        let _ = handle.sync_all();
    }
    #[cfg(not(unix))]
    let _ = dir;
}

/// The command lines of the processes running right now, read once per operation so several profiles can
/// be checked against one list.
pub struct ProcessScan {
    commands: Result<Vec<String>, String>,
}

impl ProcessScan {
    /// macOS and Linux: `ps -axww -o pid=,command=`. Windows: the command lines of the Java processes (java.exe,
    /// javaw.exe; a game is always one), read as `datadir.rs` reads them, so a game that outlived a Flint restart is seen.
    pub fn take() -> Self {
        #[cfg(unix)]
        {
            let run = |ps: &str| std::process::Command::new(ps).args(["-axww", "-o", "pid=,command="]).output();
            let commands = match run("/bin/ps").or_else(|_| run("ps")) {
                Ok(out) if out.status.success() => Ok(String::from_utf8_lossy(&out.stdout).lines().map(str::to_owned).collect()),
                Ok(out) => Err(format!("ps exited with {}", out.status)),
                Err(e) => Err(e.to_string()),
            };
            Self { commands }
        }
        #[cfg(windows)]
        {
            Self { commands: windows_java_command_lines() }
        }
        #[cfg(not(any(unix, windows)))]
        {
            Self { commands: Ok(Vec::new()) }
        }
    }

    /// Every process's line ("pid command"), or why the list couldn't be read.
    #[cfg_attr(windows, allow(dead_code))]
    pub fn lines(&self) -> Result<&[String], String> {
        self.commands.as_deref().map_err(String::clone)
    }

    #[cfg(test)]
    pub fn from(commands: Result<Vec<String>, String>) -> Self {
        Self { commands }
    }

    /// Whether a Java process was started with `--gameDir <dir>`: a game that outlived a Flint restart, or
    /// one another launcher started on this folder.
    fn runs_in(&self, dir: &Path) -> Result<bool, String> {
        let commands = self.commands.as_ref().map_err(String::clone)?;
        let mut forms = vec![dir.display().to_string()];
        if let Ok(real) = dir.canonicalize() {
            forms.push(real.display().to_string());
        }
        Ok(commands.iter().any(|command| forms.iter().any(|form| game_dir_in_command(command, form))))
    }
}

/// The command lines ("pid command") of the Java processes running now. Only java.exe and javaw.exe are opened, with
/// the least access that reads a command line; one Flint can't open (another user's) is left out.
#[cfg(windows)]
fn windows_java_command_lines() -> Result<Vec<String>, String> {
    use windows_sys::Wdk::System::Threading::{NtQueryInformationProcess, ProcessCommandLineInformation};
    use windows_sys::Win32::Foundation::{CloseHandle, INVALID_HANDLE_VALUE, UNICODE_STRING};
    use windows_sys::Win32::System::Diagnostics::ToolHelp::{CreateToolhelp32Snapshot, Process32FirstW, Process32NextW, PROCESSENTRY32W, TH32CS_SNAPPROCESS};
    use windows_sys::Win32::System::Threading::{OpenProcess, PROCESS_QUERY_LIMITED_INFORMATION};

    let mut lines = Vec::new();
    // SAFETY: every handle is checked before use and closed; buffers are sized as the calls are told.
    unsafe {
        let snapshot = CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0);
        if snapshot == INVALID_HANDLE_VALUE {
            return Err("the process list couldn't be read".into());
        }
        let mut entry: PROCESSENTRY32W = std::mem::zeroed();
        entry.dwSize = std::mem::size_of::<PROCESSENTRY32W>() as u32;
        let mut more = Process32FirstW(snapshot, &mut entry) != 0;
        while more {
            let pid = entry.th32ProcessID;
            let exe_len = entry.szExeFile.iter().position(|&c| c == 0).unwrap_or(entry.szExeFile.len());
            let exe = String::from_utf16_lossy(&entry.szExeFile[..exe_len]).to_ascii_lowercase();
            if pid != 0 && (exe == "java.exe" || exe == "javaw.exe") {
                let process = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, 0, pid);
                if !process.is_null() {
                    let mut needed = 0u32;
                    NtQueryInformationProcess(process, ProcessCommandLineInformation, std::ptr::null_mut(), 0, &mut needed);
                    if needed > 0 && needed < 1 << 20 {
                        // u64s: the UNICODE_STRING at its start is pointer-aligned.
                        let mut buffer = vec![0u64; (needed as usize).div_ceil(8)];
                        if NtQueryInformationProcess(process, ProcessCommandLineInformation, buffer.as_mut_ptr().cast(), needed, &mut needed) >= 0 {
                            let text = &*(buffer.as_ptr() as *const UNICODE_STRING);
                            if !text.Buffer.is_null() {
                                let line = std::slice::from_raw_parts(text.Buffer, text.Length as usize / 2);
                                lines.push(format!("{pid} {}", String::from_utf16_lossy(line)));
                            }
                        }
                    }
                    CloseHandle(process);
                }
            }
            more = Process32NextW(snapshot, &mut entry) != 0;
        }
        CloseHandle(snapshot);
    }
    Ok(lines)
}

/// True when `command` is a Java process given `--gameDir <dir>` (exactly that folder, with or without a
/// trailing slash; on Windows also in quotes, as a folder with a space is passed, and in any letter case).
pub fn game_dir_in_command(command: &str, dir: &str) -> bool {
    let (command, dir) = if cfg!(windows) { (command.to_lowercase(), dir.to_lowercase()) } else { (command.to_owned(), dir.to_owned()) };
    let command = command.as_str();
    let dir = dir.trim_end_matches(['/', '\\']);
    let flag = if cfg!(windows) { "--gamedir " } else { "--gameDir " };
    [(format!("{flag}{dir}"), false), (format!("{flag}\"{dir}"), true)].iter().any(|(needle, quoted)| {
        command.match_indices(needle.as_str()).any(|(at, _)| {
            let after = &command[at + needle.len()..];
            let after = after.strip_prefix(['/', '\\']).unwrap_or(after);
            let after = if *quoted { after.strip_prefix('"') } else { Some(after) };
            let whole = after.is_some_and(|after| after.is_empty() || after.starts_with(char::is_whitespace));
            whole && command[..at].to_ascii_lowercase().contains("java")
        })
    })
}

/// Why a profile's files must not be written now: its game is running (or may be), or Flint is preparing
/// it. None when it is safe. Anything Flint can't rule out counts as running.
pub fn profile_running(state: &AppState, id: &str, scan: &ProcessScan) -> Option<String> {
    if state.running.lock().unwrap().contains_key(id) {
        return Some("Minecraft is running in this profile. Close it first, or Minecraft would overwrite these settings.".into());
    }
    if state.install_cancel.lock().unwrap().contains_key(id) {
        return Some("Flint is preparing this profile to play. Try again when it's done.".into());
    }
    started_elsewhere(state, id, scan)
}

/// The operating-system half of `profile_running`, for a profile Flint already holds (`ProfileHold`).
pub fn started_elsewhere(state: &AppState, id: &str, scan: &ProcessScan) -> Option<String> {
    match scan.runs_in(&state.paths.profile_dir(id)) {
        Ok(false) => None,
        Ok(true) => Some("Minecraft is running in this profile (started before Flint opened, or by another launcher). Close it first, or Minecraft would overwrite these settings.".into()),
        Err(e) => Some(format!("Flint couldn't check whether Minecraft is running in this profile ({e}), so it won't change its files.")),
    }
}

/// Play's check: a game already runs in this profile's folder that this Flint session didn't start (one that outlived a
/// Flint restart, or another launcher's), so a second one must not start there. Only a game seen counts: a process list
/// Flint couldn't read never blocks Play. Games this session runs or prepares are Play's own checks (`begin_job`).
pub fn game_running_outside(state: &AppState, id: &str, scan: &ProcessScan) -> Option<String> {
    if state.running.lock().unwrap().contains_key(id) || state.install_cancel.lock().unwrap().contains_key(id) {
        return None;
    }
    match scan.runs_in(&state.paths.profile_dir(id)) {
        Ok(true) => Some(
            "Minecraft is already running in this profile (started before Flint was restarted, or by another launcher). Close that game first: two games in one profile folder overwrite each other's worlds and settings.".into(),
        ),
        _ => None,
    }
}

pub fn random_hex(bytes: usize) -> String {
    use rand::RngCore;
    let mut buf = vec![0u8; bytes];
    rand::thread_rng().fill_bytes(&mut buf);
    hex::encode(buf)
}

pub fn is_safe_id(id: &str) -> bool {
    !id.is_empty()
        && id.len() <= 64
        && id
            .chars()
            .all(|c| c.is_ascii_alphanumeric() || c == '-' || c == '_')
}

pub async fn response_json(response: Response, context: &str) -> CmdResult<Value> {
    let status = response.status();
    let body = response.text().await.map_err(|e| format!("{context}: {e}"))?;
    json_answer(status, &body, context)
}

/// An answer's JSON, or its error (the service's own message when it gives one).
pub fn json_answer(status: reqwest::StatusCode, body: &str, context: &str) -> CmdResult<Value> {
    if !status.is_success() {
        let detail = serde_json::from_str::<Value>(body)
            .ok()
            .and_then(|value| {
                value
                    .get("error_description")
                    .or_else(|| value.get("errorMessage"))
                    .or_else(|| value.get("message"))
                    .or_else(|| value.get("description"))
                    .and_then(Value::as_str)
                    .map(str::to_owned)
            })
            .unwrap_or_else(|| format!("HTTP {}", status.as_u16()));
        return Err(format!("{context}: {detail}"));
    }
    serde_json::from_str(body).map_err(|e| format!("{context}: {e}"))
}

pub async fn get_json(http: &Client, url: &str, context: &str) -> CmdResult<Value> {
    let (status, body) = get_body(http, url, Some("application/json")).await.map_err(|e| format!("{context}: {e}"))?;
    json_answer(status, &body, context)
}

/// Tries a metadata GET gets (the version list, a version's JSON, an asset index, the loaders' lists, Modrinth's API).
pub const GET_TRIES: u32 = 3;

/// GETs `url` and reads its whole answer: asked again (up to [GET_TRIES], waiting `resume::backoff`) when the connection
/// drops, or freezes for 20 s (a line that stopped delivering without closing), or the server is busy (429, 5xx, after
/// its `Retry-After`). The status and body of the last answer.
pub async fn get_body(http: &Client, url: &str, accept: Option<&str>) -> CmdResult<(reqwest::StatusCode, String)> {
    let mut tries = 0;
    loop {
        tries += 1;
        let mut request = http.get(url).header(reqwest::header::USER_AGENT, USER_AGENT).timeout(Duration::from_secs(20));
        if let Some(accept) = accept {
            request = request.header(reqwest::header::ACCEPT, accept);
        }
        let answer = async {
            let response = request.send().await?;
            let status = response.status();
            let after = response.headers().get(reqwest::header::RETRY_AFTER).and_then(|v| v.to_str().ok()).map(str::to_owned);
            Ok::<_, reqwest::Error>((status, after, response.text().await?))
        }
        .await;
        let retry = match &answer {
            Ok((status, after, _)) if crate::resume::retryable_status(status.as_u16()) => {
                let now = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0, |d| d.as_secs());
                crate::resume::retry_after(after.as_deref(), now).map_or(crate::resume::Retry::Soon, crate::resume::Retry::After)
            }
            Ok(_) => crate::resume::Retry::Never,
            Err(e) if e.is_builder() => crate::resume::Retry::Never,
            Err(_) => crate::resume::Retry::Soon,
        };
        match crate::resume::backoff(tries, retry).filter(|_| tries < GET_TRIES) {
            Some(wait) => {
                eprintln!("[flint] asking {} again ({})", url::Url::parse(url).ok().and_then(|u| u.host_str().map(str::to_owned)).unwrap_or_default(), answer.as_ref().map_or_else(friendly_network, |(s, _, _)| s.to_string()));
                tokio::time::sleep(wait.min(Duration::from_secs(20))).await;
            }
            None => return answer.map(|(status, _, body)| (status, body)).map_err(|e| friendly_network(&e)),
        }
    }
}

pub fn friendly_network(error: &reqwest::Error) -> String {
    if error.is_timeout() {
        "the request timed out".into()
    } else if error.is_connect() {
        "could not connect (check your internet connection)".into()
    } else {
        error.to_string()
    }
}

/// Flint's own APIs, as origin + path prefix (the Store's `/api/`, the Friends Supabase project, the AI gateway), registered
/// once at start (`guard_api_redirects`). Requests to them carry keys in custom headers (`apikey`, `x-flint-access`,
/// Cloudflare Access's client id and secret) which reqwest, unlike `Authorization` and `Cookie`, keeps when a redirect
/// leaves for another host, so a redirect from one of them may only stay on its own origin.
static GUARDED_APIS: std::sync::RwLock<Vec<reqwest::Url>> = std::sync::RwLock::new(Vec::new());

/// Registers `prefix` (e.g. `https://store.flintclient.com/api/`) as one of Flint's own APIs: a request under it is never
/// redirected to another origin (it gets the redirect answer itself, which its caller reports as a failure).
pub fn guard_api_redirects(prefix: reqwest::Url) {
    let mut guarded = GUARDED_APIS.write().unwrap_or_else(|e| e.into_inner());
    if !guarded.contains(&prefix) {
        guarded.push(prefix);
    }
}

/// Whether a redirect chain that began at `first` may go on to `next`: https only; for downloads (`hosts`) a trusted
/// download host only; and when `first` is under one of `guarded` (Flint's own APIs), the same origin only.
fn redirect_allowed(first: Option<&reqwest::Url>, next: &reqwest::Url, hosts: Option<&[&str]>, guarded: &[reqwest::Url]) -> bool {
    let host_ok = hosts.is_none_or(|list| next.host_str().is_some_and(|h| list.contains(&h)));
    let api = first.filter(|first| guarded.iter().any(|p| first.origin() == p.origin() && first.path().starts_with(p.path())));
    next.scheme() == "https" && host_ok && api.is_none_or(|first| first.origin() == next.origin())
}

/// Redirects may never downgrade to plain HTTP. Downloads may additionally only be redirected to
/// hosts that are trusted for downloads; file contents are still verified against their hashes.
/// Requests to Flint's own APIs may only be redirected within their origin (`GUARDED_APIS`).
fn redirect_policy(hosts: Option<&'static [&'static str]>) -> reqwest::redirect::Policy {
    reqwest::redirect::Policy::custom(move |attempt| {
        if attempt.previous().len() >= 5 {
            return attempt.error("too many redirects");
        }
        let allowed = {
            let guarded = GUARDED_APIS.read().unwrap_or_else(|e| e.into_inner());
            redirect_allowed(attempt.previous().first(), attempt.url(), hosts, &guarded)
        };
        if !allowed {
            return attempt.stop();
        }
        attempt.follow()
    })
}

pub const DOWNLOAD_REDIRECT_HOSTS: &[&str] = &[
    "piston-data.mojang.com",
    "piston-meta.mojang.com",
    "launchermeta.mojang.com",
    "launcher.mojang.com",
    "libraries.minecraft.net",
    "resources.download.minecraft.net",
    "maven.fabricmc.net",
    "cdn.modrinth.com",
    "edge.forgecdn.net",
    "mediafilez.forgecdn.net",
    "github.com",
    "objects.githubusercontent.com",
    "release-assets.githubusercontent.com",
    "raw.githubusercontent.com",
    "gitlab.com",
];

/// The TLS of every connection Flint makes itself (both HTTP clients and the Friends socket): rustls with ring and the
/// webpki roots, TLS 1.2 and 1.3, HTTP/1.1. It is what reqwest 0.12's `rustls-tls` built for these clients before the
/// app moved to the updater's reqwest 0.13, given to 0.13 whole (its own choice would be the system's verifier).
pub fn tls_config() -> rustls::ClientConfig {
    static CONFIG: std::sync::OnceLock<rustls::ClientConfig> = std::sync::OnceLock::new();
    CONFIG
        .get_or_init(|| {
            let roots = rustls::RootCertStore { roots: webpki_roots::TLS_SERVER_ROOTS.to_vec() };
            let mut config = rustls::ClientConfig::builder_with_provider(Arc::new(rustls::crypto::ring::default_provider()))
                .with_safe_default_protocol_versions()
                .expect("ring has the default TLS versions")
                .with_root_certificates(roots)
                .with_no_client_auth();
            config.alpn_protocols = vec![b"http/1.1".to_vec()];
            config
        })
        .clone()
}

/// The TLS settings of file downloads: [tls_config]'s HTTP/1.1. Measured on Mojang's asset host (1,500 objects, 133 MB):
/// the pooled keep-alive connections fill the link (4.5-4.9 s) while one shared HTTP/2 connection, even with 16 MB
/// stream and 64 MB connection windows, took 6.8-8.8 s, so downloads stay on HTTP/1.1. Measurement builds can still
/// offer HTTP/2 to re-check that on other hosts and networks (see [http2_trial]).
fn download_tls_config() -> rustls::ClientConfig {
    let mut config = tls_config();
    config.alpn_protocols = download_alpn(http2_trial());
    config
}

fn download_alpn(http2: bool) -> Vec<Vec<u8>> {
    if http2 {
        vec![b"h2".to_vec(), b"http/1.1".to_vec()]
    } else {
        vec![b"http/1.1".to_vec()]
    }
}

/// Measurement builds only: `FLINT_BENCH_HTTP2=1` offers HTTP/2 to the download hosts, to compare it with HTTP/1.1.
fn http2_trial() -> bool {
    cfg!(feature = "perf") && std::env::var("FLINT_BENCH_HTTP2").is_ok_and(|v| v == "1")
}

pub fn build_clients() -> (Client, Client) {
    let http = Client::builder()
        .tls_backend_preconfigured(tls_config())
        .connect_timeout(Duration::from_secs(10))
        .timeout(Duration::from_secs(45))
        .user_agent(USER_AGENT)
        .redirect(redirect_policy(None))
        .build()
        .expect("HTTP client configuration is valid");
    let stream_http = Client::builder()
        .tls_backend_preconfigured(download_tls_config())
        // Only used when a measurement build offers HTTP/2: its flow-control window then follows the measured link.
        .http2_adaptive_window(true)
        .connect_timeout(Duration::from_secs(10))
        .read_timeout(Duration::from_secs(30))
        .user_agent(USER_AGENT)
        .redirect(redirect_policy(Some(DOWNLOAD_REDIRECT_HOSTS)))
        .build()
        .expect("HTTP client configuration is valid");
    (http, stream_http)
}

/// Tests: a plain client (no timeouts, user agent or redirect rules) with the app's TLS.
#[cfg(test)]
pub fn test_client() -> Client {
    Client::builder().tls_backend_preconfigured(tls_config()).build().expect("HTTP client configuration is valid")
}

pub fn mojang_os() -> &'static str {
    match std::env::consts::OS {
        "macos" => "osx",
        "windows" => "windows",
        _ => "linux",
    }
}

#[cfg(test)]
impl AppState {
    /// A real application state rooted in a throwaway directory, for tests.
    pub fn for_tests(root: PathBuf) -> Self {
        let (http, stream_http) = build_clients();
        let social = crate::social::Social::new(http.clone(), None);
        Self {
            http,
            stream_http,
            paths: Paths::new(root),
            qa: false,
            force_onboarding: false,
            keyring_service: "com.flintclient.desktop.unit-test".into(),
            file_lock: tokio::sync::Mutex::new(()),
            sign_in_cancel: Mutex::new(None),
            minecraft_tokens: Mutex::new(HashMap::new()),
            token_refresh: SingleFlight::default(),
            credentials: Box::new(MemoryCredentials::default()),
            refresh_tokens: Mutex::new(HashMap::new()),
            keychain_blocked: Mutex::new(Default::default()),
            gateway_session: Mutex::new(None),
            profile_states: Mutex::new(HashMap::new()),
            install_cancel: Mutex::new(HashMap::new()),
            running: Mutex::new(HashMap::new()),
            ai_cancel: Mutex::new(HashMap::new()),
            modrinth: crate::modrinth::Modrinth::new(false),
            curseforge: crate::curseforge::CurseForge::production(),
            jobs: crate::jobs::Jobs::default(),
            game_link: Default::default(),
            store: crate::store::StoreState::new(crate::store::Endpoints::production()),
            social,
        }
    }
}

/// An in-memory credential store for tests. Counts reads and can be told to refuse access, like a
/// denied macOS keychain prompt.
#[cfg(test)]
#[derive(Default)]
pub struct MemoryCredentials {
    pub secrets: Mutex<HashMap<String, String>>,
    pub reads: std::sync::atomic::AtomicUsize,
    pub writes: std::sync::atomic::AtomicUsize,
    pub refuse: AtomicBool,
    pub refuse_writes: AtomicBool,
}

#[cfg(test)]
impl crate::auth::CredentialStore for std::sync::Arc<MemoryCredentials> {
    fn read(&self, _service: &str, account: &str) -> Result<Option<String>, String> {
        self.reads.fetch_add(1, std::sync::atomic::Ordering::SeqCst);
        if self.refuse.load(std::sync::atomic::Ordering::SeqCst) {
            return Err("User canceled the operation.".into());
        }
        Ok(self.secrets.lock().unwrap().get(account).cloned())
    }
    fn write(&self, _service: &str, account: &str, secret: &str) -> Result<(), String> {
        self.writes.fetch_add(1, std::sync::atomic::Ordering::SeqCst);
        if self.refuse_writes.load(std::sync::atomic::Ordering::SeqCst) {
            return Err("The specified item already exists in the keychain.".into());
        }
        self.secrets.lock().unwrap().insert(account.to_owned(), secret.to_owned());
        Ok(())
    }
    fn delete(&self, _service: &str, account: &str) -> Result<(), String> {
        self.secrets.lock().unwrap().remove(account);
        Ok(())
    }
}

#[cfg(test)]
impl crate::auth::CredentialStore for MemoryCredentials {
    fn read(&self, _service: &str, account: &str) -> Result<Option<String>, String> {
        Ok(self.secrets.lock().unwrap().get(account).cloned())
    }
    fn write(&self, _service: &str, account: &str, secret: &str) -> Result<(), String> {
        self.secrets.lock().unwrap().insert(account.to_owned(), secret.to_owned());
        Ok(())
    }
    fn delete(&self, _service: &str, account: &str) -> Result<(), String> {
        self.secrets.lock().unwrap().remove(account);
        Ok(())
    }
}

/// A unique empty directory under the system temp folder, removed when dropped.
#[cfg(test)]
pub struct TestDir(pub PathBuf);

#[cfg(test)]
impl TestDir {
    pub fn new() -> Self {
        let dir = std::env::temp_dir().join(format!("flint-test-{}", random_hex(8)));
        std::fs::create_dir_all(&dir).unwrap();
        Self(dir)
    }
}

#[cfg(test)]
impl Drop for TestDir {
    fn drop(&mut self) {
        let _ = std::fs::remove_dir_all(&self.0);
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::atomic::{AtomicUsize, Ordering};

    #[test]
    fn downloads_stay_on_http1_unless_a_measurement_build_offers_http2() {
        assert_eq!(download_alpn(false), vec![b"http/1.1".to_vec()]);
        assert_eq!(download_alpn(true), vec![b"h2".to_vec(), b"http/1.1".to_vec()], "the measurement switch offers HTTP/2");
        // The Friends socket and the other clients share tls_config: a WebSocket upgrade needs HTTP/1.1.
        assert_eq!(tls_config().alpn_protocols, vec![b"http/1.1".to_vec()]);
        if std::env::var("FLINT_BENCH_HTTP2").is_err() {
            assert_eq!(download_tls_config().alpn_protocols, vec![b"http/1.1".to_vec()]);
        }
    }

    #[tokio::test]
    async fn single_flight_shares_one_refresh_between_concurrent_callers() {
        let flight = Arc::new(SingleFlight::default());
        let cache: Arc<Mutex<Option<String>>> = Arc::new(Mutex::new(None));
        let calls = Arc::new(AtomicUsize::new(0));
        let mut tasks = Vec::new();
        for _ in 0..8 {
            let (flight, cache, calls) = (flight.clone(), cache.clone(), calls.clone());
            tasks.push(tokio::spawn(async move {
                let read = cache.clone();
                flight
                    .run("account", move || read.lock().unwrap().clone(), || async move {
                        calls.fetch_add(1, Ordering::SeqCst);
                        tokio::time::sleep(Duration::from_millis(40)).await;
                        *cache.lock().unwrap() = Some("token-1".into());
                        Ok("token-1".to_string())
                    })
                    .await
            }));
        }
        for task in tasks {
            assert_eq!(task.await.unwrap().unwrap(), "token-1");
        }
        assert_eq!(calls.load(Ordering::SeqCst), 1, "the refresh must run exactly once");
    }

    #[tokio::test]
    async fn single_flight_shares_a_failure_with_waiting_callers_but_retries_later() {
        let flight = Arc::new(SingleFlight::default());
        let calls = Arc::new(AtomicUsize::new(0));
        let mut tasks = Vec::new();
        for _ in 0..5 {
            let (flight, calls) = (flight.clone(), calls.clone());
            tasks.push(tokio::spawn(async move {
                flight
                    .run("account", || None::<String>, || async move {
                        calls.fetch_add(1, Ordering::SeqCst);
                        tokio::time::sleep(Duration::from_millis(40)).await;
                        Err("offline".to_string())
                    })
                    .await
            }));
        }
        for task in tasks {
            assert_eq!(task.await.unwrap().unwrap_err(), "offline");
        }
        assert_eq!(calls.load(Ordering::SeqCst), 1, "callers waiting on a failed refresh reuse its error");

        // A request made after the failure is a new attempt.
        let again = flight.run("account", || None::<String>, || async { Ok("token-2".to_string()) }).await;
        assert_eq!(again.unwrap(), "token-2");
    }

    #[tokio::test]
    async fn single_flight_keys_are_independent() {
        let flight = SingleFlight::default();
        let a = flight.run("a", || None::<u8>, || async { Ok(1) }).await.unwrap();
        let b = flight.run("b", || None::<u8>, || async { Ok(2) }).await.unwrap();
        assert_eq!((a, b), (1, 2));
    }

    #[test]
    fn safe_ids() {
        assert!(is_safe_id("9296a900e257"));
        assert!(is_safe_id("a-b_c"));
        assert!(!is_safe_id(""));
        assert!(!is_safe_id("../x"));
        assert!(!is_safe_id("a/b"));
        assert!(!is_safe_id(&"a".repeat(65)));
    }

    #[test]
    fn write_atomic_replaces_the_file_and_leaves_no_temporary_file() {
        let dir = TestDir::new();
        let path = dir.0.join("nested/options.txt");
        write_atomic(&path, b"version:5023\n").unwrap();
        write_atomic(&path, b"version:5023\nfov:0.5\n").unwrap();
        assert_eq!(std::fs::read(&path).unwrap(), b"version:5023\nfov:0.5\n");
        assert!(!dir.0.join("nested/.options.txt.flint-tmp").exists());
    }

    #[test]
    fn a_failure_before_the_rename_keeps_the_original_and_removes_the_temporary_file() {
        let dir = TestDir::new();
        let path = dir.0.join("options.txt");
        std::fs::write(&path, b"original").unwrap();
        let tmp = dir.0.join(".options.txt.flint-tmp");
        let result = write_atomic_with(&path, b"replacement", || {
            assert_eq!(std::fs::read(&tmp).unwrap(), b"replacement", "the new bytes are on disk beside the file");
            Err(std::io::Error::other("simulated power cut"))
        });
        assert!(result.unwrap_err().contains("simulated power cut"));
        assert_eq!(std::fs::read(&path).unwrap(), b"original");
        assert!(!tmp.exists());
    }

    #[cfg(unix)]
    #[test]
    fn write_atomic_keeps_permissions_and_never_replaces_a_link() {
        use std::os::unix::fs::PermissionsExt;
        let dir = TestDir::new();
        let path = dir.0.join("options.txt");
        std::fs::write(&path, b"original").unwrap();
        std::fs::set_permissions(&path, std::fs::Permissions::from_mode(0o600)).unwrap();
        write_atomic(&path, b"replacement").unwrap();
        assert_eq!(std::fs::metadata(&path).unwrap().permissions().mode() & 0o777, 0o600);
        let shared = dir.0.join("shared.txt");
        std::fs::write(&shared, b"shared").unwrap();
        let link = dir.0.join("linked.txt");
        std::os::unix::fs::symlink(&shared, &link).unwrap();
        assert!(write_atomic(&link, b"new").unwrap_err().contains("link"));
        assert_eq!(std::fs::read(&shared).unwrap(), b"shared");
        assert!(std::fs::symlink_metadata(&link).unwrap().file_type().is_symlink());
        assert!(!dir.0.join(".linked.txt.flint-tmp").exists());
    }

    #[test]
    fn a_java_process_counts_only_for_its_exact_game_folder() {
        let dir = "/Users/x/Library/Application Support/com.flintclient.desktop/profiles/abc123";
        let java = format!("4242 /Users/x/Library/Application Support/com.flintclient.desktop/runtimes/java-runtime-epsilon/bin/java -Xmx4G net.fabricmc.loader.impl.launch.knot.KnotClient --username Steve --gameDir {dir} --assetsDir /a");
        assert!(game_dir_in_command(&java, dir));
        assert!(game_dir_in_command(&format!("1 /usr/bin/java --gameDir {dir}"), dir), "at the end of the line");
        assert!(game_dir_in_command(&format!("1 /usr/bin/java --gameDir {dir}/ --width 854"), dir), "with a trailing slash");
        assert!(!game_dir_in_command(&format!("1 /usr/bin/java --gameDir {dir}4 --width 854"), dir), "another profile whose id starts the same");
        assert!(!game_dir_in_command(&format!("1 /usr/bin/grep --gameDir {dir}"), dir), "not Java");
        assert!(!game_dir_in_command("1 /usr/bin/java --gameDir /elsewhere", dir));
    }

    #[test]
    fn running_profiles_are_found_in_memory_and_in_the_process_list() {
        let dir = TestDir::new();
        let state = AppState::for_tests(dir.0.clone());
        let none = ProcessScan::from(Ok(Vec::new()));
        assert_eq!(profile_running(&state, "p1", &none), None);
        state.running.lock().unwrap().insert("p1".into(), RunningGame { kill: None });
        assert!(profile_running(&state, "p1", &none).unwrap().contains("running"));
        state.running.lock().unwrap().clear();
        state.install_cancel.lock().unwrap().insert("p1".into(), Arc::new(AtomicBool::new(false)));
        assert!(profile_running(&state, "p1", &none).unwrap().contains("preparing"));
        state.install_cancel.lock().unwrap().clear();
        let game = format!("77 /opt/java/bin/java -cp x Main --gameDir {}", state.paths.profile_dir("p1").display());
        let scan = ProcessScan::from(Ok(vec![game]));
        assert!(profile_running(&state, "p1", &scan).unwrap().contains("another launcher"));
        assert_eq!(profile_running(&state, "p2", &scan), None);
        let failed = ProcessScan::from(Err("ps: not permitted".into()));
        assert!(profile_running(&state, "p2", &failed).unwrap().contains("couldn't check"), "doubt counts as running");
        // Play's check: only a game seen blocks it, and never one this session runs or prepares.
        assert!(game_running_outside(&state, "p1", &scan).unwrap().contains("already running"));
        assert_eq!(game_running_outside(&state, "p2", &scan), None);
        assert_eq!(game_running_outside(&state, "p2", &failed), None, "a list that couldn't be read never blocks Play");
        state.running.lock().unwrap().insert("p1".into(), RunningGame { kill: None });
        assert_eq!(game_running_outside(&state, "p1", &scan), None);
    }

    /// Windows passes a folder with a space in quotes, and its paths ignore letter case.
    #[cfg(windows)]
    #[test]
    fn a_windows_command_line_names_its_game_folder_in_quotes() {
        let dir = r"C:\Users\x\AppData\Roaming\Flint Client\profiles\My Profile-1.21.11";
        let line = format!(r#"4242 "C:\Users\x\AppData\Roaming\Flint Client\runtimes\java-runtime-delta\bin\javaw.exe" -Xmx4G -cp a;b net.fabricmc.loader.impl.launch.knot.KnotClient --gameDir "{dir}" --assetsDir "C:\a""#);
        assert!(game_dir_in_command(&line, dir));
        assert!(game_dir_in_command(&line.to_uppercase(), dir), "any letter case");
        assert!(game_dir_in_command(r"1 C:\java\bin\java.exe --gameDir C:\games\p1 --width 854", r"C:\games\p1"), "no space, no quotes");
        assert!(!game_dir_in_command(&line.replace("1.21.11\"", "1.21.11 (2)\""), dir), "another profile whose name starts the same");
        assert!(!game_dir_in_command(&line.replace("javaw.exe", "notepad.exe").replace("java-runtime", "rt"), dir), "not Java");
    }

    /// The real process list: a process named java.exe (a copy of Windows' cmd, waiting on ping) given a --gameDir in a
    /// folder with a space is seen by the scan Play uses.
    #[cfg(windows)]
    #[test]
    fn a_java_process_running_in_a_profile_folder_is_seen_on_windows() {
        let dir = TestDir::new();
        let game_dir = dir.0.join("Flint Client").join("profiles").join("My Profile-1.21.11");
        std::fs::create_dir_all(&game_dir).unwrap();
        let system = std::env::var("SystemRoot").unwrap_or_else(|_| r"C:\Windows".into());
        let java = dir.0.join("java.exe");
        std::fs::copy(Path::new(&system).join(r"System32\cmd.exe"), &java).unwrap();
        assert_eq!(ProcessScan::take().runs_in(&game_dir), Ok(false));
        let mut child = std::process::Command::new(&java)
            .args(["/d", "/c", "ping -n 4 127.0.0.1 > nul & rem", "--gameDir"])
            .arg(&game_dir)
            .stdout(std::process::Stdio::null())
            .stderr(std::process::Stdio::null())
            .spawn()
            .unwrap();
        std::thread::sleep(std::time::Duration::from_millis(300));
        let seen = ProcessScan::take().runs_in(&game_dir);
        let other = ProcessScan::take().runs_in(&dir.0.join("Flint Client").join("profiles").join("Other-1.21.11"));
        let _ = child.kill();
        let _ = child.wait();
        assert_eq!(seen, Ok(true));
        assert_eq!(other, Ok(false));
    }

    #[test]
    fn write_json_is_atomic_and_readable() {
        let dir = TestDir::new();
        let path = dir.0.join("nested/file.json");
        write_json(&path, &serde_json::json!({ "a": 1 })).unwrap();
        assert!(!path.with_extension("json.tmp").exists());
        let back: Value = read_json(&path);
        assert_eq!(back["a"], 1);
    }

    #[test]
    fn api_requests_are_only_redirected_within_their_origin_and_others_as_before() {
        let url = |s: &str| reqwest::Url::parse(s).unwrap();
        let guarded = [url("https://store.flintclient.com/api/"), url("https://abc.supabase.co/"), url("https://gateway.example.dev/")];
        let allowed = |first: &str, next: &str| redirect_allowed(Some(&url(first)), &url(next), None, &guarded);
        // Flint's APIs: same origin only, so their keys never follow a redirect elsewhere.
        assert!(allowed("https://store.flintclient.com/api/v1/me/cosmetics/", "https://store.flintclient.com/api/v1/me/cosmetics"));
        assert!(!allowed("https://store.flintclient.com/api/v1/catalog/", "https://evil.example/api/v1/catalog/"));
        assert!(!allowed("https://store.flintclient.com/api/v1/catalog/", "https://cdn.flintclient.com/x"), "another host of the same site too");
        assert!(!allowed("https://store.flintclient.com/api/v1/catalog/", "https://store.flintclient.com:8443/api/"), "another port");
        assert!(!allowed("https://abc.supabase.co/rest/v1/rpc/friends", "https://other.supabase.co/rest/v1/rpc/friends"));
        assert!(!allowed("https://gateway.example.dev/v1/session", "https://attacker.example/v1/session"));
        assert!(allowed("https://gateway.example.dev/v1/session", "https://gateway.example.dev/v2/session"));
        // The rest of the Store's site (pictures, media) and every other service keep following https redirects anywhere.
        assert!(allowed("https://store.flintclient.com/media/cape.png", "https://cdn.flintclient.com/cape.png"));
        assert!(allowed("https://api.modrinth.com/v2/project/sodium", "https://cdn.modrinth.com/x"));
        assert!(redirect_allowed(None, &url("https://anywhere.example/"), None, &guarded));
        // Never plain http, from anywhere.
        assert!(!allowed("https://api.modrinth.com/v2/x", "http://cdn.modrinth.com/x"));
        assert!(!allowed("https://store.flintclient.com/api/v1/x", "http://store.flintclient.com/api/v1/x"));
        // Downloads: their trusted hosts only, as before.
        let hosts = Some(DOWNLOAD_REDIRECT_HOSTS);
        assert!(redirect_allowed(Some(&url("https://github.com/a/b/releases/download/x")), &url("https://release-assets.githubusercontent.com/x"), hosts, &guarded));
        assert!(!redirect_allowed(Some(&url("https://github.com/a/b/releases/download/x")), &url("https://evil.example/x"), hosts, &guarded));
    }
}
