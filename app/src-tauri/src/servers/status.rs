//! A server's live status for the Servers page: the standard server-list ping (handshake, status request, ping/pong) as
//! the game's own Multiplayer screen does it, with the old 1.6 ping (`0xFE 0x01`) for servers that don't speak the
//! current protocol. Names without a port are looked up by SRV record first, as the game does. Answers are kept for a
//! minute, and at most `PARALLEL` servers are asked at once, so opening the page twice never floods anyone.

use super::motd::{self, Span};
use super::srv;
use crate::netprobe::{handshake, packet, read_varint};
use base64::Engine;
use serde::Serialize;
use serde_json::Value;
use std::collections::HashMap;
use std::sync::Mutex;
use std::time::{Duration, Instant};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::TcpStream;
use tokio::sync::Semaphore;

pub const TIMEOUT: Duration = Duration::from_secs(3);
pub const CACHE_FOR: Duration = Duration::from_secs(60);
/// A refresh the player asks for still reuses an answer younger than this.
pub const FRESH_ENOUGH: Duration = Duration::from_secs(10);
pub const PARALLEL: usize = 8;
/// Status answers carry the favicon and (on modded servers) long mod lists; the protocol allows up to 2 MiB.
const MAX_PACKET: usize = 2 * 1024 * 1024;
/// A 64x64 PNG; anything larger isn't a server icon.
const MAX_FAVICON: usize = 96 * 1024;

#[derive(Serialize, Clone, Debug, Default, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Status {
    pub online: bool,
    pub players_online: Option<i64>,
    pub players_max: Option<i64>,
    /// The version the server names (often a range, "Requires MC 1.8 / 1.21").
    pub version: Option<String>,
    pub protocol: Option<i64>,
    pub motd: Vec<Span>,
    /// `data:image/png;base64,...`, checked to be a PNG.
    pub favicon: Option<String>,
    pub ping_ms: Option<u32>,
    /// Answered only the old 1.6 ping.
    pub legacy: bool,
    /// Why it didn't answer, for the page.
    pub error: Option<String>,
    /// Unix milliseconds of the answer.
    pub checked_at: u64,
}

static LIMIT: Semaphore = Semaphore::const_new(PARALLEL);
static CACHE: Mutex<Option<HashMap<String, (Instant, Status)>>> = Mutex::new(None);

fn now_ms() -> u64 {
    std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_millis() as u64).unwrap_or(0)
}

fn cached(key: &str, max_age: Duration) -> Option<Status> {
    let cache = CACHE.lock().unwrap();
    let (at, status) = cache.as_ref()?.get(key)?;
    (at.elapsed() < max_age).then(|| status.clone())
}

fn remember(key: &str, status: &Status) {
    let mut cache = CACHE.lock().unwrap();
    let map = cache.get_or_insert_with(HashMap::new);
    // A long session pinging hundreds of servers keeps only the recent answers.
    if map.len() > 512 {
        map.retain(|_, (at, _)| at.elapsed() < CACHE_FOR);
    }
    map.insert(key.to_owned(), (Instant::now(), status.clone()));
}

#[cfg(test)]
pub fn forget_all() {
    *CACHE.lock().unwrap() = None;
}

/// The status of `host:port` (`port_given`: the address named a port, so no SRV lookup). `fresh` asks again unless the
/// last answer is under `FRESH_ENOUGH` old.
pub async fn status(host: &str, port: u16, port_given: bool, fresh: bool) -> Status {
    let key = format!("{}:{port}", host.to_ascii_lowercase());
    if let Some(hit) = cached(&key, if fresh { FRESH_ENOUGH } else { CACHE_FOR }) {
        return hit;
    }
    let _permit = LIMIT.acquire().await;
    // Another call may have answered it while this one waited.
    if let Some(hit) = cached(&key, if fresh { FRESH_ENOUGH } else { CACHE_FOR }) {
        return hit;
    }
    let (connect_host, connect_port) = match (port_given, srv::lookup(host).await) {
        (false, Some(target)) => target,
        _ => (host.to_owned(), port),
    };
    let answer = match tokio::time::timeout(TIMEOUT, modern(host, port, &connect_host, connect_port)).await {
        Ok(Ok(status)) => status,
        Ok(Err(Problem::Unreachable(why))) => offline(why),
        Ok(Err(Problem::Protocol(_))) => match tokio::time::timeout(TIMEOUT, legacy(&connect_host, connect_port)).await {
            Ok(Ok(status)) => status,
            _ => offline("The server answered in a way Flint doesn't understand.".into()),
        },
        Err(_) => offline("The server didn't answer in time.".into()),
    };
    remember(&key, &answer);
    answer
}

fn offline(why: String) -> Status {
    Status { online: false, error: Some(why), checked_at: now_ms(), ..Status::default() }
}

#[derive(Debug)]
enum Problem {
    /// No connection: the server is down or the address is wrong.
    Unreachable(String),
    /// Connected, but the answer wasn't a status answer.
    Protocol(String),
}

async fn read_packet(stream: &mut TcpStream) -> Result<(i32, Vec<u8>), Problem> {
    let mut header = Vec::with_capacity(5);
    let len = loop {
        let mut b = [0u8; 1];
        stream.read_exact(&mut b).await.map_err(|e| Problem::Protocol(e.to_string()))?;
        header.push(b[0]);
        if let Some((len, _)) = read_varint(&header) {
            break len;
        }
        if header.len() >= 5 {
            return Err(Problem::Protocol("bad length".into()));
        }
    };
    let len = usize::try_from(len).ok().filter(|l| *l > 0 && *l <= MAX_PACKET).ok_or(Problem::Protocol("bad length".into()))?;
    let mut data = vec![0u8; len];
    stream.read_exact(&mut data).await.map_err(|e| Problem::Protocol(e.to_string()))?;
    let (id, used) = read_varint(&data).ok_or(Problem::Protocol("bad id".into()))?;
    Ok((id, data[used..].to_vec()))
}

/// The handshake names the address as written (`host`, `port`), as the game does, so a network that routes by name
/// (one IP, many servers) answers for the right one; the connection goes where SRV pointed.
async fn modern(host: &str, port: u16, connect_host: &str, connect_port: u16) -> Result<Status, Problem> {
    let mut stream = TcpStream::connect((connect_host, connect_port)).await.map_err(|e| Problem::Unreachable(unreachable_text(&e)))?;
    let _ = stream.set_nodelay(true);
    let asked = Instant::now();
    let mut hello = handshake(host, port);
    hello.extend(packet(0x00, &[]));
    stream.write_all(&hello).await.map_err(|e| Problem::Protocol(e.to_string()))?;
    let (id, body) = read_packet(&mut stream).await?;
    let status_ms = asked.elapsed().as_millis() as u32;
    if id != 0x00 {
        return Err(Problem::Protocol("not a status answer".into()));
    }
    let (len, used) = read_varint(&body).ok_or(Problem::Protocol("bad status".into()))?;
    let text = usize::try_from(len).ok().and_then(|len| body.get(used..used + len)).ok_or(Problem::Protocol("bad status".into()))?;
    let json: Value = serde_json::from_slice(text).map_err(|_| Problem::Protocol("unreadable status".into()))?;
    if !json.is_object() {
        return Err(Problem::Protocol("unreadable status".into()));
    }

    // Latency from the ping/pong; a server that closes after the status (some proxies do) is timed by its status answer.
    let payload: i64 = rand::random();
    let sent = Instant::now();
    let ping_ms = match stream.write_all(&packet(0x01, &payload.to_be_bytes())).await {
        Ok(()) => match tokio::time::timeout(Duration::from_millis(1500), read_packet(&mut stream)).await {
            Ok(Ok((0x01, body))) if body.get(..8) == Some(&payload.to_be_bytes()[..]) => sent.elapsed().as_millis() as u32,
            _ => status_ms,
        },
        Err(_) => status_ms,
    };
    Ok(from_json(&json, ping_ms))
}

fn unreachable_text(e: &std::io::Error) -> String {
    use std::io::ErrorKind::*;
    match e.kind() {
        ConnectionRefused => "The server isn't accepting connections.".into(),
        TimedOut => "The server didn't answer in time.".into(),
        _ if e.to_string().contains("lookup") || e.to_string().contains("resolve") || e.raw_os_error() == Some(11001) => "This address doesn't lead to a server.".into(),
        _ => "Flint couldn't reach the server.".into(),
    }
}

fn clean(text: &str, max: usize) -> String {
    let no_codes: String = {
        let mut out = String::new();
        let mut chars = text.chars();
        while let Some(c) = chars.next() {
            if c == '§' {
                chars.next();
            } else if !c.is_control() {
                out.push(c);
            }
        }
        out
    };
    no_codes.split_whitespace().collect::<Vec<_>>().join(" ").chars().take(max).collect()
}

/// A status answer's fields, checked.
pub fn from_json(json: &Value, ping_ms: u32) -> Status {
    let count = |v: &Value| v.as_i64().filter(|n| (0..=10_000_000).contains(n));
    Status {
        online: true,
        players_online: count(&json["players"]["online"]),
        players_max: count(&json["players"]["max"]),
        version: json["version"]["name"].as_str().map(|v| clean(v, 48)).filter(|v| !v.is_empty()),
        protocol: json["version"]["protocol"].as_i64(),
        motd: motd::parse(&json["description"]),
        favicon: json["favicon"].as_str().and_then(favicon),
        ping_ms: Some(ping_ms),
        legacy: false,
        error: None,
        checked_at: now_ms(),
    }
}

/// A `data:image/png;base64,` favicon that really is a PNG of icon size, as a clean data URL (line breaks some servers
/// put in the base64 removed). Anything else: None.
pub fn favicon(raw: &str) -> Option<String> {
    let data = raw.strip_prefix("data:image/png;base64,")?;
    let data: String = data.chars().filter(|c| !c.is_whitespace()).collect();
    if data.len() > MAX_FAVICON * 4 / 3 + 4 {
        return None;
    }
    let bytes = base64::engine::general_purpose::STANDARD.decode(&data).ok()?;
    (bytes.len() <= MAX_FAVICON && bytes.starts_with(b"\x89PNG\r\n\x1a\n")).then(|| format!("data:image/png;base64,{data}"))
}

/// The 1.6 ping: `0xFE 0x01` (and the `MC|PingHost` plugin message 1.6 sends); the answer is a kick packet whose UTF-16
/// text is `§1\0protocol\0version\0motd\0online\0max`. Servers from before 1.4 answer `motd§online§max`.
async fn legacy(host: &str, port: u16) -> Result<Status, Problem> {
    let mut stream = TcpStream::connect((host, port)).await.map_err(|e| Problem::Unreachable(unreachable_text(&e)))?;
    let asked = Instant::now();
    stream.write_all(&legacy_request(host, port)).await.map_err(|e| Problem::Protocol(e.to_string()))?;
    let mut head = [0u8; 3];
    stream.read_exact(&mut head).await.map_err(|e| Problem::Protocol(e.to_string()))?;
    if head[0] != 0xff {
        return Err(Problem::Protocol("not a legacy answer".into()));
    }
    let chars = u16::from_be_bytes([head[1], head[2]]) as usize;
    if chars == 0 || chars > 4096 {
        return Err(Problem::Protocol("bad legacy answer".into()));
    }
    let mut body = vec![0u8; chars * 2];
    stream.read_exact(&mut body).await.map_err(|e| Problem::Protocol(e.to_string()))?;
    let ping_ms = asked.elapsed().as_millis() as u32;
    parse_legacy(&body, ping_ms).ok_or(Problem::Protocol("bad legacy answer".into()))
}

pub fn legacy_request(host: &str, port: u16) -> Vec<u8> {
    let utf16 = |s: &str| s.encode_utf16().flat_map(|u| u.to_be_bytes()).collect::<Vec<u8>>();
    let channel = "MC|PingHost";
    let mut out = vec![0xfe, 0x01, 0xfa];
    out.extend_from_slice(&(channel.encode_utf16().count() as u16).to_be_bytes());
    out.extend(utf16(channel));
    let host16 = utf16(host);
    out.extend_from_slice(&((7 + host16.len()) as u16).to_be_bytes());
    out.push(78); // the 1.6.4 protocol
    out.extend_from_slice(&(host.encode_utf16().count() as u16).to_be_bytes());
    out.extend(host16);
    out.extend_from_slice(&(port as i32).to_be_bytes());
    out
}

/// The text of a legacy kick answer (UTF-16 big-endian).
pub fn parse_legacy(body: &[u8], ping_ms: u32) -> Option<Status> {
    let units: Vec<u16> = body.chunks_exact(2).map(|c| u16::from_be_bytes([c[0], c[1]])).collect();
    let text = String::from_utf16_lossy(&units);
    let num = |s: &str| s.trim().parse::<i64>().ok().filter(|n| (0..=10_000_000).contains(n));
    let (version, motd_text, online, max) = if let Some(rest) = text.strip_prefix("§1\0") {
        let parts: Vec<&str> = rest.split('\0').collect();
        if parts.len() < 5 {
            return None;
        }
        (Some(clean(parts[1], 48)), parts[2].to_owned(), num(parts[3]), num(parts[4]))
    } else {
        let parts: Vec<&str> = text.rsplitn(3, '§').collect();
        if parts.len() < 3 {
            return None;
        }
        (None, parts[2].to_owned(), num(parts[1]), num(parts[0]))
    };
    Some(Status {
        online: true,
        players_online: online,
        players_max: max,
        version: version.filter(|v| !v.is_empty()),
        protocol: None,
        motd: motd::parse_legacy(&motd_text),
        favicon: None,
        ping_ms: Some(ping_ms),
        legacy: true,
        error: None,
        checked_at: now_ms(),
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::netprobe::write_varint;
    use tokio::net::TcpListener;

    /// A 1x1 PNG.
    const PNG: &str = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==";

    enum Kind {
        Modern { close_after_status: bool },
        Legacy,
        Garbage,
    }

    async fn fake(kind: Kind) -> u16 {
        let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
        let port = listener.local_addr().unwrap().port();
        tokio::spawn(async move {
            loop {
                let Ok((mut s, _)) = listener.accept().await else { return };
                match kind {
                    Kind::Modern { close_after_status } => {
                        let (id, body) = read_packet(&mut s).await.unwrap();
                        assert_eq!(id, 0x00);
                        // The handshake names the address as written.
                        let (_, used) = read_varint(&body).unwrap();
                        let (host_len, used2) = read_varint(&body[used..]).unwrap();
                        let host = String::from_utf8(body[used + used2..used + used2 + host_len as usize].to_vec()).unwrap();
                        assert_eq!(host, "127.0.0.1");
                        let (id, _) = read_packet(&mut s).await.unwrap();
                        assert_eq!(id, 0x00);
                        let status = serde_json::json!({
                            "version": { "name": "§cPaper 1.21.11", "protocol": 774 },
                            "players": { "online": 1234, "max": 5000 },
                            "description": { "text": "Hello ", "color": "gold", "extra": [{ "text": "world", "bold": true }] },
                            "favicon": format!("data:image/png;base64,{}\n", &PNG),
                        })
                        .to_string();
                        let mut body = Vec::new();
                        write_varint(&mut body, status.len() as i32);
                        body.extend_from_slice(status.as_bytes());
                        s.write_all(&packet(0x00, &body)).await.unwrap();
                        if close_after_status {
                            drop(s);
                            continue;
                        }
                        let (id, payload) = read_packet(&mut s).await.unwrap();
                        assert_eq!(id, 0x01);
                        s.write_all(&packet(0x01, &payload)).await.unwrap();
                    }
                    Kind::Legacy => {
                        let mut first = [0u8; 2];
                        s.read_exact(&mut first).await.unwrap();
                        if first != [0xfe, 0x01] {
                            // The modern handshake: an old server just drops it.
                            drop(s);
                            continue;
                        }
                        // A 1.6 server reads the whole request (with its MC|PingHost part) before it answers. (Closing a
                        // socket with unread bytes resets it on Windows, and the reset discards the answer on the way.)
                        let mut rest = vec![0u8; legacy_request("127.0.0.1", port).len() - 2];
                        s.read_exact(&mut rest).await.unwrap();
                        let text = "§1\078\01.6.4\0§aOld §lserver\042\0100";
                        let units: Vec<u16> = text.encode_utf16().collect();
                        let mut out = vec![0xff];
                        out.extend_from_slice(&(units.len() as u16).to_be_bytes());
                        for u in units {
                            out.extend_from_slice(&u.to_be_bytes());
                        }
                        s.write_all(&out).await.unwrap();
                    }
                    Kind::Garbage => {
                        let mut buf = [0u8; 64];
                        let _ = s.read(&mut buf).await;
                        let _ = s.write_all(b"HTTP/1.1 400 Bad Request\r\n\r\n").await;
                    }
                }
            }
        });
        port
    }

    #[tokio::test]
    async fn a_modern_server_answers_with_everything_the_page_shows() {
        let port = fake(Kind::Modern { close_after_status: false }).await;
        let s = status("127.0.0.1", port, true, true).await;
        assert!(s.online && !s.legacy, "{s:?}");
        assert_eq!((s.players_online, s.players_max), (Some(1234), Some(5000)));
        assert_eq!(s.version.as_deref(), Some("Paper 1.21.11"), "formatting codes removed");
        assert_eq!(s.protocol, Some(774));
        assert_eq!(motd::plain(&s.motd), "Hello world");
        assert!(s.motd[1].bold && s.motd[1].color.as_deref() == Some("#ffaa00"));
        assert_eq!(s.favicon.as_deref(), Some(format!("data:image/png;base64,{PNG}").as_str()), "line break removed");
        assert!(s.ping_ms.is_some());
    }

    #[tokio::test]
    async fn a_server_that_closes_after_its_status_is_still_online() {
        let port = fake(Kind::Modern { close_after_status: true }).await;
        let s = status("127.0.0.1", port, true, true).await;
        assert!(s.online && s.ping_ms.is_some(), "{s:?}");
    }

    #[tokio::test]
    async fn an_old_server_is_read_with_the_legacy_ping() {
        let port = fake(Kind::Legacy).await;
        let s = status("127.0.0.1", port, true, true).await;
        assert!(s.online && s.legacy, "{s:?}");
        assert_eq!((s.players_online, s.players_max), (Some(42), Some(100)));
        assert_eq!(s.version.as_deref(), Some("1.6.4"));
        assert_eq!(motd::plain(&s.motd), "Old server");
    }

    #[tokio::test]
    async fn something_that_isn_t_a_minecraft_server_is_offline_with_a_reason() {
        let port = fake(Kind::Garbage).await;
        let s = status("127.0.0.1", port, true, true).await;
        assert!(!s.online && s.error.is_some(), "{s:?}");
    }

    #[tokio::test]
    async fn a_closed_port_is_offline_and_answers_are_cached() {
        let listener = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
        let port = listener.local_addr().unwrap().port();
        drop(listener);
        let s = status("127.0.0.1", port, true, false).await;
        assert!(!s.online);
        assert_eq!(s.error.as_deref(), Some("The server isn't accepting connections."));
        // Now something listens there, but the minute-old answer stands unless a fresh one is asked for...
        let listener = TcpListener::bind(("127.0.0.1", port)).await;
        if listener.is_ok() {
            let again = status("127.0.0.1", port, true, false).await;
            assert_eq!(again.checked_at, s.checked_at, "cached");
        }
    }

    #[test]
    fn favicons_must_be_pngs() {
        assert!(favicon(&format!("data:image/png;base64,{PNG}")).is_some());
        assert!(favicon("data:image/svg+xml;base64,PHN2Zz4=").is_none());
        assert!(favicon("data:image/png;base64,R0lGODlhAQABAAAAACw=").is_none(), "a GIF named PNG");
        assert!(favicon("data:image/png;base64,!!!").is_none());
        let huge = format!("data:image/png;base64,{}", "A".repeat(200_000));
        assert!(favicon(&huge).is_none());
    }

    #[test]
    fn hostile_counts_and_versions_are_dropped() {
        let s = from_json(&serde_json::json!({ "players": { "online": -5, "max": 1e12 }, "version": { "name": "\u{0007}§k" } }), 1);
        assert_eq!((s.players_online, s.players_max, s.version), (None, None, None));
    }

    #[test]
    fn the_legacy_request_is_the_1_6_ping() {
        let r = legacy_request("a.b", 25565);
        assert_eq!(&r[..3], &[0xfe, 0x01, 0xfa]);
        assert_eq!(&r[r.len() - 4..], &25565i32.to_be_bytes());
        // Pre-1.4 answer form.
        let units: Vec<u8> = "A server§3§20".encode_utf16().flat_map(|u| u.to_be_bytes()).collect();
        let s = parse_legacy(&units, 5).unwrap();
        assert_eq!((motd::plain(&s.motd).as_str(), s.players_online, s.players_max), ("A server", Some(3), Some(20)));
    }
}
