use crate::core::*;
use base64::engine::general_purpose::URL_SAFE_NO_PAD;
use base64::Engine;
use keyring::Entry;
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use sha2::{Digest, Sha256};
use std::time::{Duration, Instant};
use tauri::{AppHandle, Emitter, State};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};

pub const MICROSOFT_CLIENT_ID: &str = "e880af11-5316-40ad-a428-c15069a390f5";
const MICROSOFT_SCOPE: &str = "XboxLive.signin offline_access";
const AUTHORIZE_URL: &str = "https://login.microsoftonline.com/consumers/oauth2/v2.0/authorize";
const TOKEN_URL: &str = "https://login.microsoftonline.com/consumers/oauth2/v2.0/token";
/// Microsoft's device code sign-in ("Sign in with a code"): the player enters a short code at microsoft.com/link on any
/// device. Flint's app registration allows it (checked against the live endpoint: a poll answers authorization_pending).
const DEVICE_CODE_URL: &str = "https://login.microsoftonline.com/consumers/oauth2/v2.0/devicecode";
const SIGN_IN_TIMEOUT: Duration = Duration::from_secs(300);

#[derive(Serialize, Deserialize, Clone, Default)]
#[serde(rename_all = "camelCase")]
pub struct StoredAccount {
    pub uuid: String,
    pub username: String,
    #[serde(default)]
    pub skin_url: Option<String>,
    #[serde(default)]
    pub skin_model: Option<String>,
    #[serde(default)]
    pub added_at: u64,
    #[serde(default)]
    pub qa: bool,
    /// An offline account: a name the player chose, added from Settings → Accounts once a Microsoft account is signed in.
    /// It plays singleplayer, LAN and servers that let offline players in, with the default skin and no token.
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub offline: bool,
}

impl StoredAccount {
    /// No Microsoft sign-in behind it (an offline account, or the QA identity): it launches with no token, and Flint's
    /// online features (Store, Friends, skins, Flint AI) are closed to it.
    pub fn is_offline(&self) -> bool {
        self.qa || self.offline
    }
}

/// Why an account without a Microsoft sign-in can't do something (`what`, such as "use the Flint Store"); `None` for a
/// Microsoft account.
pub fn offline_refusal(account: &StoredAccount, what: &str) -> Option<String> {
    if account.qa {
        Some(format!("The test identity has no Minecraft account, so it can't {what}."))
    } else if account.offline {
        Some(format!("{} is an offline account. Switch to a Microsoft account to {what}.", account.username))
    } else {
        None
    }
}

/// The UUID Minecraft itself gives an offline player of this name (a name-based UUID of "OfflinePlayer:<name>", as the
/// game and offline-mode servers compute it), as 32 lowercase hex, so worlds and LAN games know the player again.
pub fn offline_uuid(name: &str) -> String {
    use md5::{Digest as _, Md5};
    let mut bytes: [u8; 16] = Md5::digest(format!("OfflinePlayer:{name}").as_bytes()).into();
    bytes[6] = (bytes[6] & 0x0f) | 0x30;
    bytes[8] = (bytes[8] & 0x3f) | 0x80;
    hex::encode(bytes)
}

/// Minecraft's own rule for a player name: 3 to 16 letters, digits or underscores.
#[cfg(test)]
fn valid_offline_name(name: &str) -> bool {
    offline_name_problem(name).is_none()
}

/// What's wrong with a name for an offline account, if anything: its length first, then its characters.
pub fn offline_name_problem(name: &str) -> Option<&'static str> {
    if !(3..=16).contains(&name.chars().count()) {
        Some("A username must be 3 to 16 characters.")
    } else if !name.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'_') {
        Some("A username may only contain letters, numbers and underscores.")
    } else {
        None
    }
}

const OFFLINE_NEEDS_MICROSOFT: &str = "Offline accounts need a Microsoft account signed in to Flint. Add one in Settings → Accounts.";

/// Whether Flint has a Microsoft account signed in (one that owns Minecraft), which offline accounts need, both to be
/// made and to play. QA builds also count the test identity, so the flow can be tried without one.
fn has_microsoft_account(state: &AppState, file: &AccountsFile) -> bool {
    file.accounts.iter().any(|a| !a.offline && (!a.qa || state.qa))
}

/// Before an offline account plays (Play, Instant Swap, or a game switching to it): a Microsoft account must still be
/// signed in to Flint. Microsoft accounts and the QA identity always pass.
pub fn check_offline_play(state: &AppState, account: &StoredAccount) -> CmdResult<()> {
    if account.offline && !has_microsoft_account(state, &load_accounts(state)) {
        return Err(OFFLINE_NEEDS_MICROSOFT.into());
    }
    Ok(())
}

#[derive(Serialize, Deserialize, Default)]
#[serde(rename_all = "camelCase")]
pub struct AccountsFile {
    #[serde(default)]
    pub active: Option<String>,
    #[serde(default)]
    pub accounts: Vec<StoredAccount>,
}

struct MinecraftSession {
    account: StoredAccount,
    access_token: String,
    expires_in: u64,
}

fn emit_stage(app: &AppHandle, stage: &str) {
    let _ = app.emit("auth-status", json!({ "stage": stage }));
}

/// Where Microsoft refresh tokens are kept. The real store is the OS credential vault (the macOS
/// Keychain); tests use an in-memory store so they never touch the user's keychain.
pub trait CredentialStore: Send + Sync {
    fn read(&self, service: &str, account: &str) -> Result<Option<String>, String>;
    fn write(&self, service: &str, account: &str, secret: &str) -> Result<(), String>;
    fn delete(&self, service: &str, account: &str) -> Result<(), String>;
}

pub struct SystemKeychain;

impl CredentialStore for SystemKeychain {
    fn read(&self, service: &str, account: &str) -> Result<Option<String>, String> {
        match Entry::new(service, account).map_err(|e| e.to_string())?.get_password() {
            Ok(secret) => Ok(Some(secret)),
            Err(keyring::Error::NoEntry) => Ok(None),
            Err(error) => Err(error.to_string()),
        }
    }
    fn write(&self, service: &str, account: &str, secret: &str) -> Result<(), String> {
        Entry::new(service, account).and_then(|e| e.set_password(secret)).map_err(|e| e.to_string())
    }
    fn delete(&self, service: &str, account: &str) -> Result<(), String> {
        match Entry::new(service, account).and_then(|e| e.delete_credential()) {
            Ok(()) | Err(keyring::Error::NoEntry) => Ok(()),
            Err(error) => Err(error.to_string()),
        }
    }
}

fn credential_account(uuid: &str) -> String {
    format!("msa-refresh:{uuid}")
}

const KEYCHAIN_BLOCKED: &str = "macOS didn't let Flint read your saved Microsoft sign-in. Press Play, or use Settings → Accounts → Refresh, and choose Allow when macOS asks.";

fn store_refresh_token(state: &AppState, uuid: &str, token: &str) -> CmdResult<()> {
    // Memory first: if the keychain write fails, this run still uses the newest token.
    state.refresh_tokens.lock().unwrap().insert(uuid.to_owned(), token.to_owned());
    state
        .credentials
        .write(&state.keyring_service, &credential_account(uuid), token)
        .map_err(|e| format!("Could not save the sign-in to the system credential store: {e}"))?;
    state.keychain_blocked.lock().unwrap().remove(uuid);
    Ok(())
}

/// True when a Minecraft token can be had without touching the keychain: a live access token, or a
/// refresh token already read this run. Pages that open by themselves (Skins) use this so that
/// merely opening them never causes a macOS keychain prompt.
pub fn session_ready(state: &AppState, uuid: &str) -> bool {
    cached_token(state, uuid).is_some() || state.refresh_tokens.lock().unwrap().contains_key(uuid)
}

/// Reads an account's refresh token. After the first read in a session it is served from memory,
/// so the keychain (and any macOS permission prompt) is involved at most once per run. If macOS
/// refuses access, automatic requests (such as opening the Skins page) don't ask again; only an
/// explicit action (`explicit`, e.g. Play or Refresh) retries.
fn load_refresh_token(state: &AppState, uuid: &str, explicit: bool) -> CmdResult<Option<String>> {
    if let Some(token) = state.refresh_tokens.lock().unwrap().get(uuid) {
        return Ok(Some(token.clone()));
    }
    if !explicit && state.keychain_blocked.lock().unwrap().contains(uuid) {
        return Err(KEYCHAIN_BLOCKED.into());
    }
    match state.credentials.read(&state.keyring_service, &credential_account(uuid)) {
        Ok(Some(token)) => {
            state.keychain_blocked.lock().unwrap().remove(uuid);
            state.refresh_tokens.lock().unwrap().insert(uuid.to_owned(), token.clone());
            Ok(Some(token))
        }
        Ok(None) => Ok(None),
        Err(_) => {
            state.keychain_blocked.lock().unwrap().insert(uuid.to_owned());
            Err(KEYCHAIN_BLOCKED.into())
        }
    }
}

pub fn load_accounts(state: &AppState) -> AccountsFile {
    let mut file: AccountsFile = read_json(&state.paths.accounts());
    if !state.qa {
        file.accounts.retain(|a| !a.qa);
        if file.active.as_ref().is_some_and(|id| !file.accounts.iter().any(|a| &a.uuid == id)) {
            file.active = file.accounts.first().map(|a| a.uuid.clone());
        }
    }
    file
}

fn save_accounts(state: &AppState, file: &AccountsFile) -> CmdResult<()> {
    write_json(&state.paths.accounts(), file)
}

fn pkce_pair() -> (String, String) {
    use rand::RngCore;
    let mut bytes = [0u8; 64];
    rand::thread_rng().fill_bytes(&mut bytes);
    let verifier = URL_SAFE_NO_PAD.encode(bytes);
    let challenge = URL_SAFE_NO_PAD.encode(Sha256::digest(verifier.as_bytes()));
    (verifier, challenge)
}

const CALLBACK_PAGE: &str = r##"<!doctype html><html><head><meta charset="utf-8"><title>Flint Client</title>
<style>body{margin:0;height:100vh;display:grid;place-items:center;background:#0c0b0a;color:#fef3e2;font:16px/1.5 -apple-system,Segoe UI,sans-serif}
main{max-width:420px;text-align:center;padding:32px}h1{font-size:20px;font-weight:600;margin:16px 0 8px}p{margin:0;color:rgba(254,243,226,.64)}</style></head>
<body><main><svg width="40" height="40" viewBox="150 50 212 370"><polygon points="256,60 351,228 256,312 161,228" fill="#B45309"/><polygon points="256,60 351,228 256,186" fill="#D97706"/><polygon points="239,172 318,284 239,410 194,284" fill="#FEF3E2"/></svg>
<h1>{{TITLE}}</h1><p>{{BODY}}</p></main></body></html>"##;

async fn respond(stream: &mut TcpStream, status: &str, title: &str, body: &str) {
    let html = CALLBACK_PAGE
        .replace("{{TITLE}}", title)
        .replace("{{BODY}}", body);
    let response = format!(
        "HTTP/1.1 {status}\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: {}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n{html}",
        html.len()
    );
    let _ = stream.write_all(response.as_bytes()).await;
    let _ = stream.shutdown().await;
}

enum Callback {
    Code(String),
    Denied(String),
}

async fn handle_connection(mut stream: TcpStream, expected_state: &str) -> Option<Callback> {
    let mut buf = vec![0u8; 8192];
    let mut read = 0usize;
    loop {
        let n = tokio::time::timeout(Duration::from_secs(5), stream.read(&mut buf[read..]))
            .await
            .ok()?
            .ok()?;
        if n == 0 {
            break;
        }
        read += n;
        if buf[..read].windows(4).any(|w| w == b"\r\n\r\n") || read == buf.len() {
            break;
        }
    }
    let request = String::from_utf8_lossy(&buf[..read]);
    let target = request.lines().next()?.split_whitespace().nth(1)?.to_owned();
    let url = url::Url::parse(&format!("http://localhost{target}")).ok()?;
    if url.path() != "/" {
        respond(&mut stream, "404 Not Found", "Not found", "").await;
        return None;
    }
    let mut code = None;
    let mut state = None;
    let mut error = None;
    let mut description = None;
    for (key, value) in url.query_pairs() {
        match key.as_ref() {
            "code" => code = Some(value.into_owned()),
            "state" => state = Some(value.into_owned()),
            "error" => error = Some(value.into_owned()),
            "error_description" => description = Some(value.into_owned()),
            _ => {}
        }
    }
    if state.as_deref() != Some(expected_state) {
        respond(
            &mut stream,
            "400 Bad Request",
            "This sign-in link is no longer valid",
            "Return to Flint and start the sign-in again.",
        )
        .await;
        return None;
    }
    if let Some(error) = error {
        respond(
            &mut stream,
            "200 OK",
            "Sign-in was not completed",
            "You can close this tab and return to Flint.",
        )
        .await;
        let message = if error == "access_denied" {
            "Microsoft sign-in was cancelled.".to_owned()
        } else {
            description
                .map(|d| d.lines().next().unwrap_or_default().to_owned())
                .unwrap_or(error)
        };
        return Some(Callback::Denied(message));
    }
    let code = code?;
    respond(
        &mut stream,
        "200 OK",
        "You're signed in",
        "You can close this tab and return to Flint.",
    )
    .await;
    Some(Callback::Code(code))
}

/// How waiting for the browser ended.
enum Waited {
    /// Microsoft's redirect brought the authorization code.
    Code(String),
    /// The player entered the code at microsoft.com/link: Microsoft's token.
    Token(Value),
}

async fn wait_for_callback(
    v4: TcpListener,
    v6: Option<TcpListener>,
    expected_state: String,
    mut cancel: tokio::sync::oneshot::Receiver<()>,
    timeout: Duration,
    by_code: impl std::future::Future<Output = CmdResult<Value>>,
) -> CmdResult<Waited> {
    let deadline = tokio::time::sleep(timeout);
    tokio::pin!(deadline);
    tokio::pin!(by_code);
    loop {
        let accepted = tokio::select! {
            _ = &mut deadline => return Err("Sign-in timed out. Please try again.".into()),
            _ = &mut cancel => return Err("Sign-in was cancelled.".into()),
            token = &mut by_code => return token.map(Waited::Token),
            result = v4.accept() => result,
            result = async {
                match &v6 {
                    Some(listener) => listener.accept().await,
                    None => std::future::pending().await,
                }
            } => result,
        };
        let Ok((stream, _)) = accepted else { continue };
        match handle_connection(stream, &expected_state).await {
            Some(Callback::Code(code)) => return Ok(Waited::Code(code)),
            Some(Callback::Denied(message)) => return Err(message),
            None => continue,
        }
    }
}

async fn token_request(state: &AppState, form: &[(&str, &str)]) -> CmdResult<Value> {
    let response = state
        .http
        .post(TOKEN_URL)
        .form(form)
        .send()
        .await
        .map_err(|e| format!("Microsoft sign-in failed: {}", friendly_network(&e)))?;
    response_json(response, "Microsoft sign-in failed").await
}

fn xsts_message(value: &Value) -> Option<&'static str> {
    match value["XErr"].as_u64()? {
        2148916233 => Some("This Microsoft account has no Xbox profile yet. Sign in once at xbox.com, then try again."),
        2148916235 => Some("Xbox Live isn't available in this account's country or region."),
        2148916236 | 2148916237 => Some("This account needs adult verification on xbox.com before it can play."),
        2148916238 => Some("This is a child account. An adult must add it to a Microsoft family before it can sign in."),
        _ => None,
    }
}

async fn minecraft_session(
    app: &AppHandle,
    state: &AppState,
    microsoft_access_token: &str,
) -> CmdResult<MinecraftSession> {
    emit_stage(app, "xbox");
    let xbox = response_json(
        state
            .http
            .post("https://user.auth.xboxlive.com/user/authenticate")
            .header("Accept", "application/json")
            .json(&json!({
                "Properties": {
                    "AuthMethod": "RPS",
                    "SiteName": "user.auth.xboxlive.com",
                    "RpsTicket": format!("d={microsoft_access_token}")
                },
                "RelyingParty": "http://auth.xboxlive.com",
                "TokenType": "JWT"
            }))
            .send()
            .await
            .map_err(|e| format!("Xbox Live sign-in failed: {}", friendly_network(&e)))?,
        "Xbox Live sign-in failed",
    )
    .await?;
    let xbox_token = xbox["Token"].as_str().ok_or("Xbox Live returned no token")?;
    let user_hash = xbox["DisplayClaims"]["xui"][0]["uhs"]
        .as_str()
        .ok_or("Xbox Live returned no user hash")?;

    let xsts_response = state
        .http
        .post("https://xsts.auth.xboxlive.com/xsts/authorize")
        .header("Accept", "application/json")
        .json(&json!({
            "Properties": { "SandboxId": "RETAIL", "UserTokens": [xbox_token] },
            "RelyingParty": "rp://api.minecraftservices.com/",
            "TokenType": "JWT"
        }))
        .send()
        .await
        .map_err(|e| format!("Xbox authorization failed: {}", friendly_network(&e)))?;
    if xsts_response.status().as_u16() == 401 {
        let body: Value = xsts_response.json().await.unwrap_or_default();
        return Err(xsts_message(&body)
            .unwrap_or("Xbox authorization was refused for this account.")
            .into());
    }
    let xsts = response_json(xsts_response, "Xbox authorization failed").await?;
    let xsts_token = xsts["Token"].as_str().ok_or("Xbox authorization returned no token")?;

    emit_stage(app, "minecraft");
    let login_response = state
        .http
        .post("https://api.minecraftservices.com/authentication/login_with_xbox")
        .json(&json!({ "identityToken": format!("XBL3.0 x={user_hash};{xsts_token}") }))
        .send()
        .await
        .map_err(|e| format!("Minecraft sign-in failed: {}", friendly_network(&e)))?;
    if login_response.status().as_u16() == 403 {
        let body = login_response.text().await.unwrap_or_default();
        if body.contains("Invalid app registration") || body.contains("AppRegInfo") {
            return Err("Minecraft services haven't approved Flint's Microsoft app registration yet (Mojang review pending).".into());
        }
        return Err("Minecraft services refused the sign-in.".into());
    }
    let login = response_json(login_response, "Minecraft sign-in failed").await?;
    let access_token = login["access_token"]
        .as_str()
        .ok_or("Minecraft services returned no access token")?
        .to_owned();
    let expires_in = login["expires_in"].as_u64().unwrap_or(86_400);

    emit_stage(app, "ownership");
    let entitlements = response_json(
        state
            .http
            .get("https://api.minecraftservices.com/entitlements/mcstore")
            .bearer_auth(&access_token)
            .send()
            .await
            .map_err(|e| format!("Could not verify Minecraft ownership: {}", friendly_network(&e)))?,
        "Could not verify Minecraft ownership",
    )
    .await?;
    let owns_java = entitlements["items"].as_array().is_some_and(|items| {
        items.iter().any(|item| {
            matches!(item["name"].as_str(), Some("game_minecraft" | "product_minecraft"))
        })
    });
    emit_stage(app, "profile");
    let profile_response = state
        .http
        .get("https://api.minecraftservices.com/minecraft/profile")
        .bearer_auth(&access_token)
        .send()
        .await
        .map_err(|e| format!("Could not load the Minecraft profile: {}", friendly_network(&e)))?;
    if profile_response.status().as_u16() == 404 {
        if !owns_java {
            return Err("This Microsoft account doesn't own Minecraft: Java Edition.".into());
        }
        return Err("This account owns Minecraft but hasn't created a Java profile yet. Open the official launcher once to choose a name.".into());
    }
    let profile = response_json(profile_response, "Could not load the Minecraft profile").await?;
    let active_skin = profile["skins"]
        .as_array()
        .and_then(|skins| {
            skins
                .iter()
                .find(|s| s["state"].as_str() == Some("ACTIVE"))
                .or_else(|| skins.first())
        })
        .cloned()
        .unwrap_or(Value::Null);

    Ok(MinecraftSession {
        account: StoredAccount {
            uuid: profile["id"].as_str().ok_or("Profile has no UUID")?.to_owned(),
            username: profile["name"].as_str().ok_or("Profile has no name")?.to_owned(),
            skin_url: active_skin["url"].as_str().map(|u| u.replace("http://", "https://")),
            skin_model: active_skin["variant"]
                .as_str()
                .map(|v| if v.eq_ignore_ascii_case("slim") { "slim" } else { "classic" }.to_owned()),
            added_at: now_secs(),
            qa: false,
            offline: false,
        },
        access_token,
        expires_in,
    })
}

/// Keeps a fresh session: its token for this run and the account in the accounts file. `activate`: the account becomes Flint's
/// active one (a sign-in from the app); a renewal or a sign-in started from a game leaves the active account as it is (but
/// fills it in when there is none).
fn remember(state: &AppState, session: &MinecraftSession, activate: bool) -> CmdResult<StoredAccount> {
    state.minecraft_tokens.lock().unwrap().insert(
        session.account.uuid.clone(),
        CachedToken {
            token: session.access_token.clone(),
            expires: Instant::now() + Duration::from_secs(session.expires_in.saturating_sub(300)),
        },
    );
    let mut file = load_accounts(state);
    let mut account = session.account.clone();
    let activate = activate || file.active.is_none();
    let mut changed = activate && file.active.as_deref() != Some(account.uuid.as_str());
    if let Some(existing) = file.accounts.iter_mut().find(|a| a.uuid == account.uuid) {
        account.added_at = existing.added_at;
        changed |= serde_json::to_value(&*existing).ok() != serde_json::to_value(&account).ok();
        *existing = account.clone();
    } else {
        file.accounts.push(account.clone());
        changed = true;
    }
    if activate {
        file.active = Some(account.uuid.clone());
    }
    // A routine token refresh usually changes nothing on disk; skip the rewrite then.
    if changed {
        save_accounts(state, &file)?;
    }
    Ok(account)
}

#[tauri::command]
pub async fn auth_sign_in(app: AppHandle, state: State<'_, AppState>) -> CmdResult<StoredAccount> {
    let result = sign_in(&app, &state, true).await;
    if result.is_err() {
        // The waiting card closes (success ends with "done").
        emit_stage(&app, "failed");
    }
    result
}

/// Flint's Microsoft sign-in in the browser, from the app's Add account: Flint opens the page itself. `activate`: the new
/// account becomes Flint's active one.
pub async fn sign_in(app: &AppHandle, state: &AppState, activate: bool) -> CmdResult<StoredAccount> {
    let mut pending = begin_sign_in(state).await?;
    let _ = app.emit("auth-status", json!({ "stage": "browser", "url": pending.url }));
    // The code comes with the page: a player whose browser doesn't come up (or who'd rather use a phone) is never stuck.
    // No code (Microsoft unreachable for it) leaves the browser sign-in alone.
    let (opened, device) = tokio::join!(crate::browser::open_checked(app, &pending.url), request_device_code(state));
    pending.device = match device {
        Ok(device) => Some(device),
        Err(e) => {
            eprintln!("[flint] no sign-in code this time: {e}");
            None
        }
    };
    let status = |opened: Option<bool>| {
        let device = pending.device.as_ref();
        json!({
            "stage": "browser",
            "url": pending.url,
            "opened": opened,
            "code": device.map(|d| d.user_code.as_str()),
            "codeUrl": device.map(|d| d.link.as_str()),
        })
    };
    if let Err(e) = &opened {
        eprintln!("[flint] sign-in page not opened: {e}");
    }
    let _ = app.emit("auth-status", status(Some(opened.is_ok())));
    finish_sign_in(app, state, pending, activate).await
}

/// A sign-in waiting for the browser: Microsoft's page to open ([`PendingSignIn::url`]) and the loopback listener its
/// redirect comes back to. Whoever is in front opens the page: Flint for its own Add account, the game for a game's (a
/// background process can't bring a window forward on Windows, so a page Flint opened while the game is in front stays behind
/// it). Dropping it closes the listener.
pub struct PendingSignIn {
    /// Microsoft's sign-in page for this attempt (PKCE challenge and state included; no secret).
    pub url: String,
    v4: TcpListener,
    v6: Option<TcpListener>,
    redirect_uri: String,
    verifier: String,
    expected_state: String,
    cancel: tokio::sync::oneshot::Receiver<()>,
    /// Microsoft's device code for this attempt, when Flint shows "Sign in with a code" beside the browser (Flint's own
    /// Add account); whichever finishes first signs in.
    device: Option<DeviceCode>,
}

/// Starts a sign-in: the loopback listener, the PKCE pair and Microsoft's page for them. A sign-in already waiting is
/// cancelled (one at a time).
pub async fn begin_sign_in(state: &AppState) -> CmdResult<PendingSignIn> {
    let v4 = TcpListener::bind("127.0.0.1:0")
        .await
        .map_err(err("Could not start the sign-in listener"))?;
    let port = v4.local_addr().map_err(|e| e.to_string())?.port();
    let v6 = TcpListener::bind(("::1", port)).await.ok();
    let redirect_uri = format!("http://localhost:{port}");
    let (verifier, challenge) = pkce_pair();
    let expected_state = random_hex(16);

    let mut authorize = url::Url::parse(AUTHORIZE_URL).map_err(|e| e.to_string())?;
    authorize
        .query_pairs_mut()
        .append_pair("client_id", MICROSOFT_CLIENT_ID)
        .append_pair("response_type", "code")
        .append_pair("redirect_uri", &redirect_uri)
        .append_pair("response_mode", "query")
        .append_pair("scope", MICROSOFT_SCOPE)
        .append_pair("code_challenge", &challenge)
        .append_pair("code_challenge_method", "S256")
        .append_pair("state", &expected_state)
        .append_pair("prompt", "select_account");

    let cancel_rx = waiting_sign_in(state);
    Ok(PendingSignIn { url: authorize.into(), v4, v6, redirect_uri, verifier, expected_state, cancel: cancel_rx, device: None })
}

/// Registers a waiting sign-in (one at a time: one already waiting is cancelled) and returns what it listens on.
fn waiting_sign_in(state: &AppState) -> tokio::sync::oneshot::Receiver<()> {
    let (tx, rx) = tokio::sync::oneshot::channel();
    if let Some(previous) = state.sign_in_cancel.lock().unwrap().replace(tx) {
        let _ = previous.send(());
    }
    rx
}

/// Forgets the waiting sign-in's cancel handle once that sign-in has ended (its receiver is gone). A newer sign-in that
/// already replaced it keeps its handle: taking it here would drop its sender, which reads as "cancelled" on its side,
/// so a second Add account started while the first waited ended both.
fn clear_ended_sign_in(state: &AppState) {
    let mut slot = state.sign_in_cancel.lock().unwrap();
    if slot.as_ref().is_some_and(|tx| tx.is_closed()) {
        slot.take();
    }
}

/// Waits for Microsoft's redirect (up to five minutes) or, when the attempt shows a code, for whichever of the two comes
/// first (up to the code's lifetime), then signs in to Minecraft.
pub async fn finish_sign_in(app: &AppHandle, state: &AppState, pending: PendingSignIn, activate: bool) -> CmdResult<StoredAccount> {
    let PendingSignIn { v4, v6, redirect_uri, verifier, expected_state, cancel, device, .. } = pending;
    let timeout = device.as_ref().map_or(SIGN_IN_TIMEOUT, |d| d.lifetime.max(SIGN_IN_TIMEOUT));
    let by_code = async {
        match &device {
            Some(device) => poll_device_code(state, device).await,
            None => std::future::pending().await,
        }
    };
    let waited = wait_for_callback(v4, v6, expected_state, cancel, timeout, by_code).await;
    clear_ended_sign_in(state);
    let waited = waited?;
    emit_stage(app, "exchange");
    let token = match waited {
        Waited::Token(token) => token,
        Waited::Code(code) => {
            token_request(
                state,
                &[
                    ("client_id", MICROSOFT_CLIENT_ID),
                    ("grant_type", "authorization_code"),
                    ("code", &code),
                    ("redirect_uri", &redirect_uri),
                    ("code_verifier", &verifier),
                    ("scope", MICROSOFT_SCOPE),
                ],
            )
            .await?
        }
    };
    let microsoft_access = token["access_token"]
        .as_str()
        .ok_or("Microsoft returned no access token")?;
    let session = minecraft_session(app, state, microsoft_access).await?;
    if let Some(refresh) = token["refresh_token"].as_str() {
        // A keychain that refuses the write (macOS denies an unsigned or re-signed app, a locked Linux keyring) doesn't
        // undo a finished sign-in: the token is already kept in memory for this run, and the next save (a refresh) retries.
        if let Err(error) = store_refresh_token(state, &session.account.uuid, refresh) {
            eprintln!("[flint] sign-in kept for this run only: {error}");
        }
    }
    let account = remember(state, &session, activate)?;
    emit_stage(app, "done");
    Ok(account)
}

#[tauri::command]
pub fn auth_cancel(state: State<'_, AppState>) {
    cancel_sign_in(&state);
}

pub fn cancel_sign_in(state: &AppState) {
    if let Some(cancel) = state.sign_in_cancel.lock().unwrap().take() {
        let _ = cancel.send(());
    }
}

/// "Open again" on the waiting card. Only Microsoft's sign-in pages: the authorize page this sign-in made, or the code
/// page.
#[tauri::command]
pub async fn auth_open_again(app: AppHandle, url: String) -> CmdResult<()> {
    if !is_sign_in_page(&url) {
        return Err("That isn't Microsoft's sign-in page.".into());
    }
    crate::browser::open_checked(&app, &url)
        .await
        .map_err(|_| "Your browser didn't open. Copy the link and paste it into your browser.".to_string())
}

fn is_sign_in_page(url: &str) -> bool {
    let Ok(parsed) = url::Url::parse(url) else { return false };
    let page = (parsed.scheme(), parsed.host_str().unwrap_or(""), parsed.path());
    page == ("https", "login.microsoftonline.com", "/consumers/oauth2/v2.0/authorize")
        || matches!(page, ("https", "www.microsoft.com" | "microsoft.com", "/link"))
}

/// One poll of the device code sign-in, from Microsoft's answer.
#[derive(Debug, PartialEq)]
enum DevicePoll {
    Done(Value),
    Wait,
    SlowDown,
    Failed(String),
}

fn device_poll(success: bool, body: Value) -> DevicePoll {
    if success && body["access_token"].is_string() {
        return DevicePoll::Done(body);
    }
    match body["error"].as_str() {
        Some("authorization_pending") => DevicePoll::Wait,
        Some("slow_down") => DevicePoll::SlowDown,
        Some("authorization_declined") => DevicePoll::Failed("Sign-in was cancelled.".into()),
        Some("expired_token") | Some("code_expired") => DevicePoll::Failed("The code expired. Please try again.".into()),
        _ => {
            let detail = body["error_description"].as_str().unwrap_or("no details").lines().next().unwrap_or("");
            DevicePoll::Failed(format!("Microsoft sign-in failed: {detail}"))
        }
    }
}

/// A device code sign-in in progress: what the card shows and what Flint polls with.
pub struct DeviceCode {
    device_code: String,
    user_code: String,
    link: String,
    interval: Duration,
    lifetime: Duration,
}

async fn request_device_code(state: &AppState) -> CmdResult<DeviceCode> {
    let response = state
        .http
        .post(DEVICE_CODE_URL)
        .form(&[("client_id", MICROSOFT_CLIENT_ID), ("scope", MICROSOFT_SCOPE)])
        .send()
        .await
        .map_err(|e| format!("Microsoft sign-in failed: {}", friendly_network(&e)))?;
    device_code_from(&response_json(response, "Microsoft sign-in failed").await?)
}

fn device_code_from(body: &Value) -> CmdResult<DeviceCode> {
    let text = |key: &str| body[key].as_str().filter(|v| !v.is_empty()).map(str::to_owned);
    Ok(DeviceCode {
        device_code: text("device_code").ok_or("Microsoft returned no sign-in code")?,
        user_code: text("user_code").ok_or("Microsoft returned no sign-in code")?,
        link: text("verification_uri").unwrap_or_else(|| "https://www.microsoft.com/link".into()),
        interval: Duration::from_secs(body["interval"].as_u64().unwrap_or(5).clamp(1, 30)),
        lifetime: Duration::from_secs(body["expires_in"].as_u64().unwrap_or(900).min(1800)),
    })
}

/// Polls Microsoft until the player has entered the code on microsoft.com/link (Microsoft's token) or it can't be used
/// any more (an error). Cancel and the overall deadline belong to [`wait_for_callback`].
async fn poll_device_code(state: &AppState, device: &DeviceCode) -> CmdResult<Value> {
    let mut interval = device.interval;
    loop {
        tokio::time::sleep(interval).await;
        let response = state
            .http
            .post(TOKEN_URL)
            .form(&[
                ("client_id", MICROSOFT_CLIENT_ID),
                ("grant_type", "urn:ietf:params:oauth:grant-type:device_code"),
                ("device_code", device.device_code.as_str()),
            ])
            .send()
            .await;
        // A dropped connection while the player types the code is retried at the next poll.
        let Ok(response) = response else { continue };
        let success = response.status().is_success();
        let body = response.json::<Value>().await.unwrap_or(Value::Null);
        match device_poll(success, body) {
            DevicePoll::Done(token) => return Ok(token),
            DevicePoll::Wait => {}
            DevicePoll::SlowDown => interval += Duration::from_secs(5),
            DevicePoll::Failed(message) => return Err(message),
        }
    }
}

async fn refresh_session(
    app: &AppHandle,
    state: &AppState,
    uuid: &str,
    explicit: bool,
) -> CmdResult<MinecraftSession> {
    let token = renew_refresh_token(state, uuid, explicit, |refresh| async move {
        let response = state
            .http
            .post(TOKEN_URL)
            .form(&[
                ("client_id", MICROSOFT_CLIENT_ID),
                ("grant_type", "refresh_token"),
                ("refresh_token", refresh.as_str()),
                ("scope", MICROSOFT_SCOPE),
            ])
            .send()
            .await
            .map_err(|e| format!("Couldn't reach Microsoft to renew your sign-in: {}", friendly_network(&e)))?;
        let status = response.status().as_u16();
        response_json(response, "Microsoft sign-in failed")
            .await
            .map_err(|_| refresh_failure_message(status))
    })
    .await?;
    let access = token["access_token"]
        .as_str()
        .ok_or("Microsoft returned no access token")?;
    let session = minecraft_session(app, state, access).await?;
    if session.account.uuid != uuid {
        return Err("The saved sign-in belongs to a different profile.".into());
    }
    Ok(session)
}

/// The keychain side of renewing a sign-in: the refresh token comes from memory after the first
/// read this run, `exchange` trades it with Microsoft, and the keychain is written only when
/// Microsoft rotated it. A failed exchange keeps the token in memory, so a retry never reads again.
async fn renew_refresh_token<Fut>(state: &AppState, uuid: &str, explicit: bool, exchange: impl FnOnce(String) -> Fut) -> CmdResult<Value>
where
    Fut: std::future::Future<Output = CmdResult<Value>>,
{
    let refresh = load_refresh_token(state, uuid, explicit)?
        .ok_or("This account needs to sign in again.")?;
    let token = exchange(refresh.clone()).await?;
    // A failed save doesn't fail the refresh: the new token is kept in memory for this run, and the
    // saved one stays usable for the next run (or the next rotation saves again). Failing here
    // instead would discard the new token and ask macOS again on every retry.
    if let Some(next) = token["refresh_token"].as_str().filter(|next| *next != refresh) {
        if let Err(error) = store_refresh_token(state, uuid, next) {
            eprintln!("[flint] keeping the renewed sign-in in memory only: {error}");
        }
    }
    Ok(token)
}

/// What to tell the player when Microsoft rejects or fails a refresh. Only a rejected grant
/// (HTTP 400/401) means the saved sign-in is no longer valid.
fn refresh_failure_message(status: u16) -> String {
    match status {
        400 | 401 => "This account's sign-in expired. Please sign in again.".into(),
        429 => "Microsoft is limiting sign-in requests right now. Try again in a minute.".into(),
        _ => format!("Microsoft's sign-in service returned an error (HTTP {status}). Try again shortly."),
    }
}

fn cached_token(state: &AppState, uuid: &str) -> Option<String> {
    state
        .minecraft_tokens
        .lock()
        .unwrap()
        .get(uuid)
        .filter(|cached| cached.expires > Instant::now())
        .map(|cached| cached.token.clone())
}

/// Returns a valid Minecraft access token, refreshing it if needed. Concurrent callers for the
/// same account share one refresh, so the keychain is read (and written) once rather than once
/// per caller. Background uses (skins, suggestions) never re-ask after macOS refused access.
pub async fn minecraft_token(app: &AppHandle, state: &AppState, uuid: &str) -> CmdResult<String> {
    token_for_account(app, state, uuid, false).await
}

/// Like `minecraft_token`, for actions the player started on purpose (such as Play): may ask macOS
/// for keychain access again after an earlier refusal.
pub async fn minecraft_token_explicit(app: &AppHandle, state: &AppState, uuid: &str) -> CmdResult<String> {
    token_for_account(app, state, uuid, true).await
}

/// A Minecraft token for a background task (Friends): renewed when the saved sign-in can be read without asking the player
/// (Windows), otherwise only one Flint already has this run, so nothing asks for the keychain unprompted.
pub async fn minecraft_token_quiet(app: &AppHandle, state: &AppState, uuid: &str) -> CmdResult<String> {
    if SILENT_CREDENTIAL_STORE {
        return minecraft_token(app, state, uuid).await;
    }
    cached_token(state, uuid).ok_or_else(|| "Flint hasn't read this account's saved sign-in yet.".into())
}

/// Whether reading the saved sign-in never asks the player anything: Windows' Credential Manager doesn't, while the macOS
/// Keychain may ask for permission and a locked Linux keyring asks to be unlocked (there, Play stays the first to read it).
const SILENT_CREDENTIAL_STORE: bool = cfg!(windows);

/// The account `renew_ahead` signs in again: the active one, unless it is the offline QA identity or its saved sign-in
/// can't be read without asking the player.
fn renew_ahead_for(silent_store: bool, active: Option<StoredAccount>) -> Option<String> {
    active.filter(|account| silent_store && !account.is_offline()).map(|account| account.uuid)
}

/// Signs the active account in again in the background when Flint opens, so the first Play of the session finds a fresh
/// Minecraft token instead of waiting for Microsoft, Xbox Live and Minecraft's services (six requests in a row, often one to
/// three seconds; the token then lasts the day). A Play pressed meanwhile joins the same refresh. A failure is only logged:
/// Play tries again and explains it.
pub fn renew_ahead(app: &AppHandle) {
    use tauri::Manager;
    let state = app.state::<AppState>();
    let Some(uuid) = renew_ahead_for(SILENT_CREDENTIAL_STORE, active_account(&state)) else { return };
    let app = app.clone();
    tauri::async_runtime::spawn(async move {
        let state = app.state::<AppState>();
        if let Err(error) = minecraft_token(&app, &state, &uuid).await {
            eprintln!("[flint] the sign-in wasn't renewed ahead of Play: {error}");
        }
    });
}

/// Keeps a renewed session, unless the account was signed out while the renewal ran (a second or more with Microsoft):
/// then the renewal's own saves (the rotated sign-in in the keychain, the token for this run) are undone instead of the
/// signed-out account coming back with a working saved sign-in.
fn remember_renewal(state: &AppState, session: &MinecraftSession) -> CmdResult<StoredAccount> {
    let uuid = session.account.uuid.as_str();
    if !load_accounts(state).accounts.iter().any(|a| a.uuid == uuid) {
        let _ = state.credentials.delete(&state.keyring_service, &credential_account(uuid));
        state.minecraft_tokens.lock().unwrap().remove(uuid);
        state.refresh_tokens.lock().unwrap().remove(uuid);
        return Err("That account isn't signed in to Flint any more.".into());
    }
    remember(state, session, false)
}

async fn token_for_account(app: &AppHandle, state: &AppState, uuid: &str, explicit: bool) -> CmdResult<String> {
    state
        .token_refresh
        .run(uuid, || cached_token(state, uuid), || async {
            let session = refresh_session(app, state, uuid, explicit).await?;
            remember_renewal(state, &session)?;
            Ok(session.access_token)
        })
        .await
}

/// After a skin change: the arm model and, from Minecraft's answer (`profile`), the new skin's link, which heads load
/// straight from Mojang's texture server (data.rs `skin_texture`). Without a link in the answer the old one is kept.
pub fn update_skin(state: &AppState, uuid: &str, model: &str, profile: Option<&Value>) -> CmdResult<()> {
    let link = profile.and_then(|p| p["skins"].as_array()).and_then(|skins| {
        skins
            .iter()
            .find(|s| s["state"].as_str().is_some_and(|v| v.eq_ignore_ascii_case("active")))
            .or_else(|| skins.first())
            .and_then(|s| s["url"].as_str())
            .map(|u| u.replace("http://", "https://"))
    });
    let mut file = load_accounts(state);
    if let Some(account) = file.accounts.iter_mut().find(|a| a.uuid == uuid) {
        account.skin_model = Some(model.to_owned());
        if link.is_some() {
            account.skin_url = link;
        }
    }
    save_accounts(state, &file)
}

pub fn active_account(state: &AppState) -> Option<StoredAccount> {
    let file = load_accounts(state);
    let active = file.active.clone()?;
    file.accounts.into_iter().find(|a| a.uuid == active)
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct AccountsView {
    active: Option<String>,
    accounts: Vec<StoredAccount>,
}

#[tauri::command]
pub fn accounts_list(state: State<'_, AppState>) -> AccountsView {
    let file = load_accounts(&state);
    AccountsView {
        active: file.active,
        accounts: file.accounts,
    }
}

#[tauri::command]
pub fn accounts_set_active(state: State<'_, AppState>, uuid: String) -> CmdResult<()> {
    set_active(&state, &uuid)
}

/// Makes a signed-in account Flint's active one (the app's account menu, or a game that switched to it).
pub fn set_active(state: &AppState, uuid: &str) -> CmdResult<()> {
    let mut file = load_accounts(state);
    if !file.accounts.iter().any(|a| a.uuid == uuid) {
        return Err("That account isn't signed in to Flint any more.".into());
    }
    if file.active.as_deref() == Some(uuid) {
        return Ok(());
    }
    file.active = Some(uuid.to_owned());
    save_accounts(state, &file)
}

/// A Minecraft session for a game that asked through the game link: the account's token, renewed if it has expired (an
/// action the player started, so macOS may ask for the keychain). A test identity gets an offline session. Flint's active
/// account doesn't change here; the game says when it has switched.
pub async fn game_session(app: &AppHandle, state: &AppState, uuid: &str) -> CmdResult<crate::gamelink::GameSession> {
    let account = linked_account(state, uuid)?;
    check_offline_play(state, &account)?;
    if let Some(offline) = offline_session(&account) {
        return Ok(offline);
    }
    let access_token = minecraft_token_explicit(app, state, uuid).await?;
    // A renewal may have brought a new name.
    let username = load_accounts(state).accounts.into_iter().find(|a| a.uuid == uuid).map(|a| a.username).unwrap_or(account.username);
    Ok(crate::gamelink::GameSession { uuid: account.uuid, username, access_token, offline: false })
}

fn linked_account(state: &AppState, uuid: &str) -> CmdResult<StoredAccount> {
    load_accounts(state)
        .accounts
        .into_iter()
        .find(|a| a.uuid == uuid)
        .ok_or_else(|| "That account isn't signed in to Flint any more.".into())
}

/// A test identity's session: offline, with no token (as the QA identity launches).
fn offline_session(account: &StoredAccount) -> Option<crate::gamelink::GameSession> {
    account.is_offline().then(|| crate::gamelink::GameSession {
        uuid: account.uuid.clone(),
        username: account.username.clone(),
        access_token: "0".into(),
        offline: true,
    })
}

/// What a failed renewal says about the active account's sign-in, for the launcher's status chip: `signedOut` when the saved
/// sign-in is gone or Microsoft rejected it, `unreachable` when Microsoft, Xbox Live or Minecraft's sign-in services didn't
/// answer or answered with a server error, else `unknown` (nothing is shown for it).
fn sign_in_trouble(error: &str) -> &'static str {
    if error.contains("expired") || error.contains("needs to sign in again") {
        "signedOut"
    } else if error.contains("timed out") || error.contains("could not connect") || error.contains("Couldn't reach") || error.contains("HTTP 5") {
        "unreachable"
    } else {
        "unknown"
    }
}

/// Whether the active account can still play: its Minecraft token for this run (renewed only where reading the saved
/// sign-in never asks the player anything; see `minecraft_token_quiet`). Answers `none` without an account and for the
/// offline QA identity. No network request is made while a token from this run is still valid.
#[tauri::command]
pub async fn auth_status(app: AppHandle, state: State<'_, AppState>) -> CmdResult<Value> {
    let Some(account) = active_account(&state).filter(|a| !a.is_offline()) else { return Ok(json!({ "state": "none" })) };
    let health = match minecraft_token_quiet(&app, &state, &account.uuid).await {
        Ok(_) => "ok",
        Err(error) => sign_in_trouble(&error),
    };
    Ok(json!({ "state": health, "username": account.username }))
}

#[tauri::command]
pub async fn accounts_refresh(
    app: AppHandle,
    state: State<'_, AppState>,
    uuid: String,
) -> CmdResult<StoredAccount> {
    let file = load_accounts(&state);
    let existing = file
        .accounts
        .iter()
        .find(|a| a.uuid == uuid)
        .cloned()
        .ok_or("That account isn't signed in.")?;
    if existing.is_offline() {
        return Ok(existing);
    }
    // An explicit refresh always renews, but still queues behind any refresh already in flight.
    let account = state
        .token_refresh
        .run(&uuid, || None, || async {
            let session = refresh_session(&app, &state, &uuid, true).await?;
            remember_renewal(&state, &session)
        })
        .await?;
    let active = file.active.clone();
    if active.is_some() && active.as_deref() != Some(uuid.as_str()) {
        let mut file = load_accounts(&state);
        file.active = active;
        save_accounts(&state, &file)?;
    }
    Ok(account)
}

#[tauri::command]
pub fn accounts_remove(state: State<'_, AppState>, uuid: String) -> CmdResult<()> {
    remove_account(&state, &uuid).map(|_| ())
}

/// Signs an account out of Flint: its saved sign-in (keychain), its tokens for this run, its cached profile, its entry in the
/// accounts file; Flint's active account moves to the first one left. From the app's account menu, or a game's account card
/// through the game link. True when there was such an account.
pub fn remove_account(state: &AppState, uuid: &str) -> CmdResult<bool> {
    let uuid = uuid.to_owned();
    let mut file = load_accounts(state);
    let Some(account) = file.accounts.iter().find(|a| a.uuid == uuid).cloned() else {
        return Ok(false);
    };
    if !account.is_offline() {
        state
            .credentials
            .delete(&state.keyring_service, &credential_account(&uuid))
            .map_err(|e| format!("Could not remove the saved sign-in: {e}"))?;
    }
    state.minecraft_tokens.lock().unwrap().remove(&uuid);
    state.refresh_tokens.lock().unwrap().remove(&uuid);
    state.keychain_blocked.lock().unwrap().remove(&uuid);
    let _ = std::fs::remove_file(state.paths.cache().join("skins").join(format!("{uuid}-profile.json")));
    // Its Flint Store session (revoked at the Store in the background) and its cached Store inventory.
    crate::store::forget_account(state, &uuid);
    // Its Friends session (ended at Flint's server in the background) and its kept friends list.
    crate::social::forget_account(state, &uuid);
    file.accounts.retain(|a| a.uuid != uuid);
    if file.active.as_deref() == Some(uuid.as_str()) {
        file.active = file.accounts.first().map(|a| a.uuid.clone());
    }
    save_accounts(state, &file)?;
    Ok(true)
}

/// QA builds only: adds a local test identity so the onboarding flow can be exercised end to end
/// without a Microsoft account. It holds no token and can only launch the game in demo mode.
#[tauri::command]
pub fn auth_qa_account(state: State<'_, AppState>) -> CmdResult<StoredAccount> {
    if !state.qa {
        return Err("Not available.".into());
    }
    let account = StoredAccount {
        uuid: "00000000000040008000000000f11a7e".into(),
        username: "FlintQA".into(),
        skin_url: None,
        skin_model: Some("classic".into()),
        added_at: now_secs(),
        qa: true,
        offline: false,
    };
    let mut file = load_accounts(&state);
    file.accounts.retain(|a| a.uuid != account.uuid);
    file.accounts.push(account.clone());
    file.active = Some(account.uuid.clone());
    save_accounts(&state, &file)?;
    Ok(account)
}

/// Settings → Accounts → Add offline account: an account with a name the player picks and no Microsoft sign-in, made
/// Flint's active one. Only once a Microsoft account (one that owns Minecraft) is signed in to Flint; QA builds also
/// accept the test identity, so the flow can be tried without one.
#[tauri::command]
pub fn accounts_add_offline(state: State<'_, AppState>, username: String) -> CmdResult<StoredAccount> {
    add_offline(&state, &username)
}

pub fn add_offline(state: &AppState, username: &str) -> CmdResult<StoredAccount> {
    let username = username.trim();
    let mut file = load_accounts(state);
    if !has_microsoft_account(state, &file) {
        return Err("Add a Microsoft account before creating offline accounts.".into());
    }
    if let Some(problem) = offline_name_problem(username) {
        return Err(problem.into());
    }
    // One account per name, whatever its kind: an offline twin of a Microsoft account would be told apart by nothing.
    if file.accounts.iter().any(|a| a.username.eq_ignore_ascii_case(username)) {
        return Err(format!("You already have an account called {username}."));
    }
    let account = StoredAccount {
        uuid: offline_uuid(username),
        username: username.to_owned(),
        skin_url: None,
        skin_model: Some("classic".into()),
        added_at: now_secs(),
        qa: false,
        offline: true,
    };
    file.accounts.push(account.clone());
    file.active = Some(account.uuid.clone());
    save_accounts(state, &file)?;
    Ok(account)
}

#[cfg(test)]
mod offline_tests {
    use super::*;

    #[test]
    fn offline_uuids_match_the_game() {
        // The UUIDs Minecraft and offline-mode servers give these names.
        assert_eq!(offline_uuid("Notch"), "b50ad385829d3141a2167e7d7539ba7f");
        assert_eq!(offline_uuid("jeb_"), offline_uuid("jeb_"));
        assert_ne!(offline_uuid("jeb_"), offline_uuid("Jeb_"), "names are case-sensitive, as in the game");
    }

    #[test]
    fn offline_names_follow_minecraft_rules() {
        for good in ["Steve", "abc", "Player_123", "ABCDEFGHIJKLMNOP"] {
            assert!(valid_offline_name(good), "{good}");
        }
        for bad in ["", "ab", "ABCDEFGHIJKLMNOPQ", "has space", "dash-name", "émile", "a.b"] {
            assert!(!valid_offline_name(bad), "{bad}");
        }
        // Length is reported before characters, as two separate problems.
        assert!(offline_name_problem("ab").unwrap().contains("3 to 16"));
        assert!(offline_name_problem("a-b").unwrap().contains("letters"));
        assert!(offline_name_problem("émile").unwrap().contains("letters"), "five characters, but not ASCII");
    }

    #[test]
    fn offline_accounts_need_a_microsoft_account_first() {
        let dir = TestDir::new();
        let state = AppState::for_tests(dir.0.clone());
        let refused = add_offline(&state, "Steve").err().expect("refused without a Microsoft account");
        assert!(refused.contains("Microsoft account"), "{refused}");

        let mut file = load_accounts(&state);
        file.accounts.push(StoredAccount { uuid: "aaaa".into(), username: "RealPlayer".into(), ..Default::default() });
        file.active = Some("aaaa".into());
        save_accounts(&state, &file).unwrap();

        let added = add_offline(&state, "  Steve ").unwrap();
        assert_eq!(added.username, "Steve");
        assert!(added.offline && added.is_offline() && !added.qa);
        assert_eq!(added.uuid, offline_uuid("Steve"));
        assert_eq!(active_account(&state).unwrap().uuid, added.uuid, "the new offline account becomes the active one");
        assert!(add_offline(&state, "steve").err().expect("a second Steve is refused").contains("already"));
        assert!(add_offline(&state, "realplayer").err().expect("a Microsoft account's name is refused").contains("already"));
        assert!(add_offline(&state, "no").is_err());
        assert!(check_offline_play(&state, &added).is_ok(), "plays while a Microsoft account is signed in");
        assert!(offline_refusal(&added, "use the Flint Store").unwrap().contains("offline account"));

        // Without a Microsoft account left, the offline account stays listed but can't play.
        let mut file = load_accounts(&state);
        file.accounts.retain(|a| a.uuid != "aaaa");
        save_accounts(&state, &file).unwrap();
        assert!(check_offline_play(&state, &added).expect_err("no Microsoft account left").contains("Microsoft account"));
        let real = StoredAccount { uuid: "bbbb".into(), username: "Other".into(), ..Default::default() };
        assert!(check_offline_play(&state, &real).is_ok(), "only offline accounts are checked");
        let mut file = load_accounts(&state);
        file.accounts.push(real);
        save_accounts(&state, &file).unwrap();

        // Removing it touches no saved sign-in (it has none) and hands the active slot back.
        assert!(remove_account(&state, &added.uuid).unwrap());
        assert_eq!(active_account(&state).unwrap().uuid, "bbbb");
    }

    #[test]
    fn the_offline_flag_is_only_written_when_set() {
        let real = serde_json::to_value(StoredAccount { uuid: "u".into(), username: "P".into(), ..Default::default() }).unwrap();
        assert!(real.get("offline").is_none(), "older Flint versions read the file unchanged");
        let offline: StoredAccount = serde_json::from_value(json!({ "uuid": "u", "username": "P", "offline": true })).unwrap();
        assert!(offline.is_offline());
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_a_rejected_grant_reports_an_expired_sign_in() {
        assert!(refresh_failure_message(400).contains("expired"));
        assert!(refresh_failure_message(401).contains("expired"));
        assert!(!refresh_failure_message(503).contains("expired"));
        assert!(refresh_failure_message(503).contains("503"));
        assert!(refresh_failure_message(429).contains("limiting"));
    }

    #[test]
    fn sign_in_trouble_tells_a_lost_sign_in_from_unreachable_services() {
        assert_eq!(sign_in_trouble(&refresh_failure_message(400)), "signedOut");
        assert_eq!(sign_in_trouble("This account needs to sign in again."), "signedOut");
        assert_eq!(sign_in_trouble(&refresh_failure_message(503)), "unreachable");
        assert_eq!(sign_in_trouble("Couldn't reach Microsoft to renew your sign-in: the request timed out"), "unreachable");
        assert_eq!(sign_in_trouble("Xbox Live sign-in failed: could not connect (check your internet connection)"), "unreachable");
        // Rate limits and the keychain not being read yet aren't shown.
        assert_eq!(sign_in_trouble(&refresh_failure_message(429)), "unknown");
        assert_eq!(sign_in_trouble("Flint hasn't read this account's saved sign-in yet."), "unknown");
    }

    #[test]
    fn only_a_real_account_is_signed_in_ahead_and_only_where_that_never_asks() {
        let real = StoredAccount { uuid: "u1".into(), username: "Player".into(), ..Default::default() };
        let qa = StoredAccount { uuid: "qa".into(), username: "FlintQA".into(), qa: true, ..Default::default() };
        assert_eq!(renew_ahead_for(true, Some(real.clone())).as_deref(), Some("u1"));
        assert_eq!(renew_ahead_for(false, Some(real)), None, "the macOS Keychain or a Linux keyring may ask the player");
        assert_eq!(renew_ahead_for(true, Some(qa)), None, "the offline QA identity has nothing to renew");
        assert_eq!(renew_ahead_for(true, None), None);
        assert_eq!(SILENT_CREDENTIAL_STORE, cfg!(windows));
    }

    #[test]
    fn cached_tokens_are_used_until_they_expire() {
        let dir = TestDir::new();
        let state = AppState::for_tests(dir.0.clone());
        state.minecraft_tokens.lock().unwrap().insert("live".into(), CachedToken { token: "t1".into(), expires: Instant::now() + Duration::from_secs(60) });
        state.minecraft_tokens.lock().unwrap().insert("old".into(), CachedToken { token: "t0".into(), expires: Instant::now() - Duration::from_secs(1) });
        assert_eq!(cached_token(&state, "live").as_deref(), Some("t1"));
        assert_eq!(cached_token(&state, "old"), None);
        assert_eq!(cached_token(&state, "missing"), None);
    }

    fn state_with_store() -> (TestDir, AppState, std::sync::Arc<MemoryCredentials>) {
        let dir = TestDir::new();
        let mut state = AppState::for_tests(dir.0.clone());
        let store = std::sync::Arc::new(MemoryCredentials::default());
        state.credentials = Box::new(store.clone());
        (dir, state, store)
    }

    fn reads(store: &MemoryCredentials) -> usize {
        store.reads.load(std::sync::atomic::Ordering::SeqCst)
    }

    #[test]
    fn the_keychain_is_read_once_per_session() {
        let (_dir, state, store) = state_with_store();
        store.secrets.lock().unwrap().insert(credential_account("u1"), "refresh-1".into());
        assert_eq!(load_refresh_token(&state, "u1", false).unwrap().as_deref(), Some("refresh-1"));
        assert_eq!(load_refresh_token(&state, "u1", false).unwrap().as_deref(), Some("refresh-1"));
        assert_eq!(load_refresh_token(&state, "u1", true).unwrap().as_deref(), Some("refresh-1"));
        assert_eq!(reads(&store), 1, "later requests in the same run are served from memory");
    }

    #[test]
    fn a_refused_keychain_is_not_asked_again_automatically() {
        let (_dir, state, store) = state_with_store();
        store.secrets.lock().unwrap().insert(credential_account("u1"), "refresh-1".into());
        store.refuse.store(true, std::sync::atomic::Ordering::SeqCst);
        assert_eq!(load_refresh_token(&state, "u1", false).unwrap_err(), KEYCHAIN_BLOCKED);
        // Opening the Skins page again (automatic) must not trigger another macOS prompt.
        assert_eq!(load_refresh_token(&state, "u1", false).unwrap_err(), KEYCHAIN_BLOCKED);
        assert_eq!(reads(&store), 1);
        // Pressing Play or Refresh (explicit) asks again, and succeeds once access is allowed.
        store.refuse.store(false, std::sync::atomic::Ordering::SeqCst);
        assert_eq!(load_refresh_token(&state, "u1", true).unwrap().as_deref(), Some("refresh-1"));
        assert_eq!(reads(&store), 2);
        assert_eq!(load_refresh_token(&state, "u1", false).unwrap().as_deref(), Some("refresh-1"));
        assert_eq!(reads(&store), 2);
    }

    #[test]
    fn a_missing_sign_in_is_not_treated_as_refused() {
        let (_dir, state, store) = state_with_store();
        assert_eq!(load_refresh_token(&state, "nobody", false).unwrap(), None);
        assert!(!state.keychain_blocked.lock().unwrap().contains("nobody"));
        assert_eq!(reads(&store), 1);
    }

    #[test]
    fn written_tokens_are_reused_without_reading_back() {
        let (_dir, state, store) = state_with_store();
        store_refresh_token(&state, "u1", "refresh-2").unwrap();
        assert_eq!(load_refresh_token(&state, "u1", false).unwrap().as_deref(), Some("refresh-2"));
        assert_eq!(reads(&store), 0);
        assert_eq!(store.writes.load(std::sync::atomic::Ordering::SeqCst), 1);
    }

    #[test]
    fn a_failed_save_keeps_the_renewed_token_for_this_run() {
        let (_dir, state, store) = state_with_store();
        store.secrets.lock().unwrap().insert(credential_account("u1"), "refresh-1".into());
        store.refuse_writes.store(true, std::sync::atomic::Ordering::SeqCst);
        assert!(store_refresh_token(&state, "u1", "refresh-2").is_err());
        // The rotated token is used for the rest of the run, without asking macOS to read again.
        assert_eq!(load_refresh_token(&state, "u1", false).unwrap().as_deref(), Some("refresh-2"));
        assert_eq!(reads(&store), 0);
    }

    fn writes(store: &MemoryCredentials) -> usize {
        store.writes.load(std::sync::atomic::Ordering::SeqCst)
    }

    /// Stands in for Microsoft's token endpoint: counts calls and answers with `next` as the
    /// (possibly rotated) refresh token, or fails like an offline network.
    async fn fake_exchange(calls: &std::sync::atomic::AtomicUsize, next: Option<&str>) -> CmdResult<Value> {
        calls.fetch_add(1, std::sync::atomic::Ordering::SeqCst);
        tokio::time::sleep(Duration::from_millis(30)).await;
        next.map(|next| json!({ "access_token": "access", "refresh_token": next })).ok_or_else(|| "offline".to_string())
    }

    /// The same shape as `token_for_account` (single flight, cached access token, renew, remember),
    /// with the network replaced.
    async fn token(state: &AppState, explicit: bool, calls: &std::sync::atomic::AtomicUsize, next: Option<&str>) -> CmdResult<String> {
        state
            .token_refresh
            .run("u1", || cached_token(state, "u1"), || async {
                renew_refresh_token(state, "u1", explicit, |_| fake_exchange(calls, next)).await?;
                state.minecraft_tokens.lock().unwrap().insert("u1".into(), CachedToken { token: "access".into(), expires: Instant::now() + Duration::from_secs(600) });
                Ok("access".to_string())
            })
            .await
    }

    #[tokio::test]
    async fn simultaneous_first_requests_read_the_keychain_once() {
        let (_dir, state, store) = state_with_store();
        store.secrets.lock().unwrap().insert(credential_account("u1"), "refresh-1".into());
        let calls = std::sync::atomic::AtomicUsize::new(0);
        // Flint AI's quota, the Skins page and Play all asking at once in a fresh run.
        let (ai, skins, play) = tokio::join!(token(&state, false, &calls, Some("refresh-2")), token(&state, false, &calls, Some("refresh-2")), token(&state, true, &calls, Some("refresh-2")));
        assert_eq!((ai.unwrap(), skins.unwrap(), play.unwrap()), ("access".into(), "access".into(), "access".into()));
        assert_eq!(reads(&store), 1, "one keychain read for all three");
        assert_eq!(writes(&store), 1, "the rotated token is saved once");
        assert_eq!(calls.load(std::sync::atomic::Ordering::SeqCst), 1, "one Microsoft refresh");
        // Later requests in the run use the live access token: no keychain, no network.
        token(&state, true, &calls, Some("refresh-3")).await.unwrap();
        assert_eq!((reads(&store), writes(&store), calls.load(std::sync::atomic::Ordering::SeqCst)), (1, 1, 1));
    }

    #[tokio::test]
    async fn a_failed_refresh_is_retried_without_reading_the_keychain_again() {
        let (_dir, state, store) = state_with_store();
        store.secrets.lock().unwrap().insert(credential_account("u1"), "refresh-1".into());
        let calls = std::sync::atomic::AtomicUsize::new(0);
        assert_eq!(token(&state, false, &calls, None).await.unwrap_err(), "offline");
        assert_eq!(token(&state, true, &calls, None).await.unwrap_err(), "offline");
        assert_eq!(token(&state, true, &calls, Some("refresh-2")).await.unwrap(), "access");
        assert_eq!(reads(&store), 1, "network failures keep the token in memory");
        assert_eq!(writes(&store), 1);
        assert_eq!(store.secrets.lock().unwrap().get(&credential_account("u1")).map(String::as_str), Some("refresh-2"));
    }

    #[tokio::test]
    async fn the_keychain_is_written_only_when_microsoft_rotates_the_token() {
        let (_dir, state, store) = state_with_store();
        store.secrets.lock().unwrap().insert(credential_account("u1"), "refresh-1".into());
        let calls = std::sync::atomic::AtomicUsize::new(0);
        renew_refresh_token(&state, "u1", true, |_| fake_exchange(&calls, Some("refresh-1"))).await.unwrap();
        assert_eq!(writes(&store), 0, "an unchanged token is not rewritten");
        renew_refresh_token(&state, "u1", true, |_| fake_exchange(&calls, Some("refresh-2"))).await.unwrap();
        renew_refresh_token(&state, "u1", true, |_| fake_exchange(&calls, Some("refresh-2"))).await.unwrap();
        assert_eq!(writes(&store), 1);
        assert_eq!(reads(&store), 1);
        // A refused save after a rotation doesn't fail the refresh or cause another read.
        store.refuse_writes.store(true, std::sync::atomic::Ordering::SeqCst);
        renew_refresh_token(&state, "u1", false, |_| fake_exchange(&calls, Some("refresh-3"))).await.unwrap();
        assert_eq!(load_refresh_token(&state, "u1", false).unwrap().as_deref(), Some("refresh-3"));
        assert_eq!(reads(&store), 1);
    }

    /// A keychain whose read blocks for a while, like one waiting on a macOS permission prompt.
    struct PromptingKeychain(std::sync::Arc<MemoryCredentials>);

    impl CredentialStore for PromptingKeychain {
        fn read(&self, service: &str, account: &str) -> Result<Option<String>, String> {
            std::thread::sleep(Duration::from_millis(150));
            CredentialStore::read(&self.0, service, account)
        }
        fn write(&self, service: &str, account: &str, secret: &str) -> Result<(), String> {
            CredentialStore::write(&self.0, service, account, secret)
        }
        fn delete(&self, service: &str, account: &str) -> Result<(), String> {
            CredentialStore::delete(&self.0, service, account)
        }
    }

    #[tokio::test(flavor = "multi_thread", worker_threads = 4)]
    async fn a_refusal_during_simultaneous_requests_asks_only_once() {
        let (_dir, mut state, store) = state_with_store();
        state.credentials = Box::new(PromptingKeychain(store.clone()));
        let state = std::sync::Arc::new(state);
        store.secrets.lock().unwrap().insert(credential_account("u1"), "refresh-1".into());
        store.refuse.store(true, std::sync::atomic::Ordering::SeqCst);
        let calls = std::sync::Arc::new(std::sync::atomic::AtomicUsize::new(0));
        let ask = |explicit: bool| {
            let (state, calls) = (state.clone(), calls.clone());
            tokio::spawn(async move { token(&state, explicit, &calls, Some("refresh-2")).await })
        };
        // Flint AI asks first; the player presses Play while the macOS prompt is still showing,
        // then chooses Deny.
        let ai = ask(false);
        tokio::time::sleep(Duration::from_millis(30)).await;
        let play = ask(true);
        assert_eq!(ai.await.unwrap().unwrap_err(), KEYCHAIN_BLOCKED);
        assert_eq!(play.await.unwrap().unwrap_err(), KEYCHAIN_BLOCKED);
        assert_eq!(reads(&store), 1, "one prompt, its answer shared");
        // Automatic requests afterwards don't ask again; pressing Play again does.
        assert!(ask(false).await.unwrap().is_err());
        assert_eq!(reads(&store), 1);
        store.refuse.store(false, std::sync::atomic::Ordering::SeqCst);
        assert_eq!(ask(true).await.unwrap().unwrap(), "access");
        assert_eq!(reads(&store), 2);
    }

    #[test]
    fn checking_for_a_session_never_reads_the_keychain() {
        let (_dir, state, store) = state_with_store();
        store.secrets.lock().unwrap().insert(credential_account("u1"), "refresh-1".into());
        // Opening Skins in a fresh run: no session yet, and the keychain is left alone.
        assert!(!session_ready(&state, "u1"));
        assert_eq!(reads(&store), 0);
        // After Play (or any explicit action) read it once, pages can use the session freely.
        load_refresh_token(&state, "u1", true).unwrap();
        assert!(session_ready(&state, "u1"));
        state.minecraft_tokens.lock().unwrap().insert("u2".into(), CachedToken { token: "t".into(), expires: Instant::now() + Duration::from_secs(60) });
        assert!(session_ready(&state, "u2"));
        assert_eq!(reads(&store), 1);
    }

    #[test]
    fn an_unchanged_account_is_not_rewritten() {
        let (dir, state, _store) = state_with_store();
        let session = MinecraftSession {
            account: StoredAccount { uuid: "0123456789abcdef0123456789abcdef".into(), username: "Steve".into(), skin_model: Some("classic".into()), added_at: 1, ..Default::default() },
            access_token: "access".into(),
            expires_in: 86_400,
        };
        remember(&state, &session, true).unwrap();
        let path = dir.0.join("accounts.json");
        let old = std::time::SystemTime::now() - Duration::from_secs(3600);
        std::fs::File::options().write(true).open(&path).unwrap().set_modified(old).unwrap();
        remember(&state, &session, true).unwrap();
        assert_eq!(std::fs::metadata(&path).unwrap().modified().unwrap(), old, "no rewrite when nothing changed");
        assert_eq!(cached_token(&state, &session.account.uuid).as_deref(), Some("access"));
        let renamed = MinecraftSession { account: StoredAccount { username: "Alex".into(), ..session.account.clone() }, ..session };
        remember(&state, &renamed, true).unwrap();
        assert_ne!(std::fs::metadata(&path).unwrap().modified().unwrap(), old, "a real change is saved");
        assert_eq!(load_accounts(&state).accounts[0].username, "Alex");
    }

    #[test]
    fn only_a_sign_in_from_the_app_changes_the_active_account() {
        let (_dir, state, _store) = state_with_store();
        let session = |uuid: &str, name: &str| MinecraftSession {
            account: StoredAccount { uuid: uuid.into(), username: name.into(), ..Default::default() },
            access_token: "access".into(),
            expires_in: 86_400,
        };
        // The first account is active whatever asked for it.
        remember(&state, &session("a", "Alpha"), false).unwrap();
        assert_eq!(load_accounts(&state).active.as_deref(), Some("a"));
        // A sign-in started from a game, and a renewal, leave it.
        remember(&state, &session("b", "Beta"), false).unwrap();
        assert_eq!(load_accounts(&state).active.as_deref(), Some("a"));
        assert_eq!(load_accounts(&state).accounts.len(), 2);
        // The app's Add account makes the new one active; a game's switch says so through set_active.
        remember(&state, &session("c", "Gamma"), true).unwrap();
        assert_eq!(load_accounts(&state).active.as_deref(), Some("c"));
        set_active(&state, "b").unwrap();
        assert_eq!(load_accounts(&state).active.as_deref(), Some("b"));
        assert!(set_active(&state, "nobody").is_err());
        assert_eq!(load_accounts(&state).active.as_deref(), Some("b"));
    }

    #[test]
    fn a_test_identity_gets_an_offline_session_and_unknown_accounts_none() {
        let (_dir, state, _store) = state_with_store();
        let mut file = AccountsFile::default();
        file.accounts.push(StoredAccount { uuid: "q".into(), username: "FlintQA".into(), qa: true, ..Default::default() });
        file.accounts.push(StoredAccount { uuid: "m".into(), username: "Steve".into(), ..Default::default() });
        save_accounts(&state, &file).unwrap();
        // Outside QA builds a test identity isn't listed at all.
        assert!(linked_account(&state, "q").is_err());
        let mut qa = state;
        qa.qa = true;
        let session = offline_session(&linked_account(&qa, "q").unwrap()).unwrap();
        assert!(session.offline);
        assert_eq!(session.access_token, "0");
        // A Microsoft account always goes through its real sign-in.
        assert!(offline_session(&linked_account(&qa, "m").unwrap()).is_none());
        assert!(linked_account(&qa, "nobody").is_err());
    }

    #[test]
    fn device_code_polls_read_microsofts_answers() {
        assert_eq!(device_poll(false, json!({ "error": "authorization_pending" })), DevicePoll::Wait);
        assert_eq!(device_poll(false, json!({ "error": "slow_down" })), DevicePoll::SlowDown);
        let token = json!({ "access_token": "a", "refresh_token": "r" });
        assert_eq!(device_poll(true, token.clone()), DevicePoll::Done(token));
        assert_eq!(device_poll(false, json!({ "error": "expired_token" })), DevicePoll::Failed("The code expired. Please try again.".into()));
        assert_eq!(device_poll(false, json!({ "error": "authorization_declined" })), DevicePoll::Failed("Sign-in was cancelled.".into()));
        let other = device_poll(false, json!({ "error": "invalid_client", "error_description": "AADSTS7000218: nope
Trace ID: x" }));
        assert_eq!(other, DevicePoll::Failed("Microsoft sign-in failed: AADSTS7000218: nope".into()));
        // A 200 without a token is not a sign-in.
        assert!(matches!(device_poll(true, json!({})), DevicePoll::Failed(_)));
    }

    #[test]
    fn a_device_code_answer_becomes_what_the_card_shows() {
        let device = device_code_from(&json!({
            "device_code": "DC", "user_code": "ABCD1234", "verification_uri": "https://www.microsoft.com/link",
            "expires_in": 900, "interval": 5,
        }))
        .unwrap();
        assert_eq!((device.user_code.as_str(), device.link.as_str()), ("ABCD1234", "https://www.microsoft.com/link"));
        assert_eq!((device.interval, device.lifetime), (Duration::from_secs(5), Duration::from_secs(900)));
        assert!(device_code_from(&json!({ "user_code": "X" })).is_err());
    }

    #[test]
    fn open_again_only_opens_microsofts_sign_in_pages() {
        assert!(is_sign_in_page("https://login.microsoftonline.com/consumers/oauth2/v2.0/authorize?client_id=x"));
        assert!(is_sign_in_page("https://www.microsoft.com/link"));
        assert!(!is_sign_in_page("http://www.microsoft.com/link"));
        assert!(!is_sign_in_page("https://login.microsoftonline.com.evil.example/consumers/oauth2/v2.0/authorize"));
        assert!(!is_sign_in_page("https://example.com/"));
        assert!(!is_sign_in_page("file:///etc/passwd"));
    }

    #[tokio::test]
    async fn a_code_entered_on_another_device_ends_the_wait() {
        let v4 = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let (_tx, cancel) = tokio::sync::oneshot::channel();
        let token = json!({ "access_token": "a" });
        let waited = wait_for_callback(v4, None, "s".into(), cancel, Duration::from_secs(5), async { Ok(token.clone()) }).await;
        assert!(matches!(waited, Ok(Waited::Token(t)) if t == token));
        // Cancel still ends a wait whose code is pending.
        let v4 = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let (tx, cancel) = tokio::sync::oneshot::channel();
        tx.send(()).unwrap();
        let waited = wait_for_callback(v4, None, "s".into(), cancel, Duration::from_secs(5), std::future::pending()).await;
        assert_eq!(waited.err().as_deref(), Some("Sign-in was cancelled."));
    }

    #[tokio::test]
    async fn a_sign_in_hands_out_microsofts_page_and_listens_for_its_redirect() {
        let (_dir, state, _store) = state_with_store();
        let pending = begin_sign_in(&state).await.unwrap();
        // The page the game opens: Microsoft's authorize endpoint, this attempt's PKCE challenge and state, and the loopback
        // redirect Flint listens on (no secret in it: the verifier stays here).
        assert!(pending.url.starts_with(AUTHORIZE_URL), "{}", pending.url);
        let url = url::Url::parse(&pending.url).unwrap();
        let query: std::collections::HashMap<String, String> = url.query_pairs().into_owned().collect();
        assert_eq!(query["client_id"], MICROSOFT_CLIENT_ID);
        assert_eq!(query["code_challenge_method"], "S256");
        assert_eq!(query["code_challenge"], URL_SAFE_NO_PAD.encode(Sha256::digest(pending.verifier.as_bytes())));
        assert_eq!(query["state"], pending.expected_state);
        let port = pending.v4.local_addr().unwrap().port();
        assert_eq!(query["redirect_uri"], format!("http://localhost:{port}"));
        assert!(!pending.url.contains(&pending.verifier));
        // Cancel (the card's Cancel, through the link) stops the one waiting.
        assert!(state.sign_in_cancel.lock().unwrap().is_some());
        cancel_sign_in(&state);
        assert!(state.sign_in_cancel.lock().unwrap().is_none());
    }

    #[test]
    fn a_renewal_finishing_after_sign_out_does_not_bring_the_account_back() {
        let (_dir, state, store) = state_with_store();
        let session = MinecraftSession {
            account: StoredAccount { uuid: "u1".into(), username: "Steve".into(), ..Default::default() },
            access_token: "access".into(),
            expires_in: 86_400,
        };
        remember(&state, &session, true).unwrap();
        // Signed out while the renewal talked to Microsoft; the renewal then saved its rotated sign-in again.
        assert!(remove_account(&state, "u1").unwrap());
        store_refresh_token(&state, "u1", "rotated").unwrap();
        assert!(remember_renewal(&state, &session).is_err());
        assert!(load_accounts(&state).accounts.is_empty());
        assert!(!store.secrets.lock().unwrap().contains_key(&credential_account("u1")));
        assert!(cached_token(&state, "u1").is_none());
        // A renewal of an account that is still signed in is kept as before.
        remember(&state, &session, true).unwrap();
        assert_eq!(remember_renewal(&state, &session).unwrap().uuid, "u1");
    }

    #[tokio::test]
    async fn a_cancelled_sign_in_ending_keeps_the_newer_ones_handle() {
        let (_dir, state, _store) = state_with_store();
        let first = begin_sign_in(&state).await.unwrap();
        // A second Add account while the first waits: the first is told to stop...
        let second = begin_sign_in(&state).await.unwrap();
        let PendingSignIn { cancel: mut first_cancel, .. } = first;
        assert!(first_cancel.try_recv().is_ok());
        drop(first_cancel);
        // ...and its ending must not take the second one's handle (dropping it would cancel the second too).
        clear_ended_sign_in(&state);
        let PendingSignIn { cancel: mut second_cancel, .. } = second;
        assert!(state.sign_in_cancel.lock().unwrap().is_some());
        assert!(second_cancel.try_recv().is_err_and(|e| e == tokio::sync::oneshot::error::TryRecvError::Empty));
        drop(second_cancel);
        clear_ended_sign_in(&state);
        assert!(state.sign_in_cancel.lock().unwrap().is_none());
    }

    #[test]
    fn pkce_challenge_matches_its_verifier() {
        let (verifier, challenge) = pkce_pair();
        assert!(verifier.len() >= 43 && verifier.len() <= 128);
        assert_eq!(challenge, URL_SAFE_NO_PAD.encode(Sha256::digest(verifier.as_bytes())));
        assert_ne!(pkce_pair().0, verifier);
    }
}
