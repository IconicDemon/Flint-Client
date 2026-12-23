//! Ratings and player history for the Servers page's popular servers (servers/catalog.json), from the Flint Store:
//! - `GET /api/v1/servers/community/?ids=a,b&days=1` (a session optional, for the player's own rating) →
//!   `{ servers: { "<id>": { rating: 4.5|null, ratings: 12, mine: 4|null, history: [{ hour: RFC 3339, players }] } } }`;
//!   `days` (1-7) is how much hourly history comes back.
//! - `PUT /api/v1/servers/rating/` `{ id, stars: 1-5 }` (signed in) → the same object for that server.
//! - `POST /api/v1/servers/samples/` `{ samples: [{ id, players }] }` (signed in): what this launcher's own status ping saw,
//!   at most once an hour per server; the Store keeps each hour's median of everyone's reports.
//!
//! Only while `servers::community_enabled()` (off until the Store has these): otherwise nothing is sent and the page shows
//! neither ratings nor history. Ids are catalog ids (`c:hypixel` here, `hypixel` on the wire); nothing else is ever sent.
use super::*;
use std::collections::HashMap;
use std::sync::Mutex;
use std::time::{Duration, Instant};

const REPORT_EVERY: Duration = Duration::from_secs(3600);
const MAX_POINTS: usize = 7 * 24 + 1;

#[derive(Serialize, Clone, Debug, Default, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Point {
    /// Unix seconds of the hour.
    pub at: i64,
    pub players: i64,
}

#[derive(Serialize, Clone, Debug, Default, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct Community {
    /// The average rating (1-5), None until someone rated it.
    pub rating: Option<f64>,
    pub ratings: i64,
    /// This player's own rating.
    pub mine: Option<u8>,
    pub history: Vec<Point>,
}

/// The wire id of a catalog server id (`c:hypixel` → `hypixel`).
pub fn wire_id(id: &str) -> Option<&str> {
    id.strip_prefix("c:").filter(|s| (1..=40).contains(&s.len()) && s.bytes().all(|b| b.is_ascii_lowercase() || b.is_ascii_digit() || b == b'-'))
}

fn one(raw: &Value) -> Community {
    let rating = raw["rating"].as_f64().filter(|r| (1.0..=5.0).contains(r)).map(|r| (r * 10.0).round() / 10.0);
    let ratings = raw["ratings"].as_i64().filter(|n| *n >= 0).unwrap_or(0);
    let mine = raw["mine"].as_u64().filter(|s| (1..=5).contains(s)).map(|s| s as u8);
    let mut history: Vec<Point> = raw["history"]
        .as_array()
        .into_iter()
        .flatten()
        .filter_map(|p| {
            let at = p["hour"].as_str().and_then(rfc3339_secs)?;
            let players = p["players"].as_i64().filter(|n| (0..=10_000_000).contains(n))?;
            Some(Point { at, players })
        })
        .collect();
    history.sort_by_key(|p| p.at);
    history.dedup_by_key(|p| p.at);
    if history.len() > MAX_POINTS {
        history.drain(..history.len() - MAX_POINTS);
    }
    Community { rating: rating.filter(|_| ratings > 0), ratings, mine, history }
}

/// The servers of a `community` answer, by app id (`c:<id>`), only for ids that were asked about.
pub fn parse(body: &Value, asked: &[&str]) -> HashMap<String, Community> {
    let mut out = HashMap::new();
    let Some(servers) = body["servers"].as_object() else { return out };
    for (wire, raw) in servers {
        if asked.contains(&wire.as_str()) {
            out.insert(format!("c:{wire}"), one(raw));
        }
    }
    out
}

fn token_if_signed_in(state: &AppState, uuid: Option<&str>) -> Option<String> {
    match load_session(state, uuid?, false) {
        Lookup::Found(session) if !session.expired() => Some(session.token),
        _ => None,
    }
}

/// Ratings and history of catalog servers `ids`, with `days` (1-7) of hourly player counts. Empty when the feature is off,
/// or the Store doesn't answer (the page then just leaves them out).
#[tauri::command]
pub async fn servers_community(state: State<'_, AppState>, uuid: Option<String>, ids: Vec<String>, days: Option<u8>) -> CmdResult<HashMap<String, Community>> {
    if !crate::servers::community_enabled() {
        return Ok(HashMap::new());
    }
    let wire: Vec<&str> = ids.iter().filter_map(|id| wire_id(id)).take(50).collect();
    if wire.is_empty() {
        return Ok(HashMap::new());
    }
    let days = days.unwrap_or(1).clamp(1, 7);
    let path = format!("/api/v1/servers/community/?ids={}&days={days}", wire.join(","));
    let token = token_if_signed_in(&state, uuid.as_deref());
    match call(&state, Method::GET, &path, token.as_deref(), None, None).await {
        Ok(answer) => Ok(parse(&answer.body, &wire)),
        Err(_) => Ok(HashMap::new()),
    }
}

#[tauri::command]
pub async fn servers_rate(state: State<'_, AppState>, uuid: String, id: String, stars: u8) -> CmdResult<Community> {
    if !crate::servers::community_enabled() {
        return Err("Ratings aren't available yet.".into());
    }
    let wire = wire_id(&id).ok_or("Only Flint's listed servers can be rated.")?;
    if !(1..=5).contains(&stars) {
        return Err("A rating is 1 to 5 stars.".into());
    }
    let session = session_for_action(&state, &uuid)?;
    let answer = call(&state, Method::PUT, "/api/v1/servers/rating/", Some(&session.token), Some(json!({ "id": wire, "stars": stars })), None)
        .await
        .map_err(|f| match &f {
            Failure::Refused { status: 429, .. } => "You're rating too often. Wait a minute and try again.".to_owned(),
            _ => action_failure(&state, &uuid, f),
        })?;
    Ok(one(&answer.body))
}

static REPORTED: Mutex<Option<HashMap<String, Instant>>> = Mutex::new(None);

/// The samples due now (one per server an hour), marking them sent.
pub fn due(samples: &[(String, i64)]) -> Vec<(String, i64)> {
    let mut reported = REPORTED.lock().unwrap();
    let map = reported.get_or_insert_with(HashMap::new);
    let mut out = Vec::new();
    for (id, players) in samples {
        let Some(wire) = wire_id(id) else { continue };
        if !(0..=10_000_000).contains(players) || out.iter().any(|(w, _): &(String, i64)| w == wire) {
            continue;
        }
        if map.get(wire).is_some_and(|at| at.elapsed() < REPORT_EVERY) {
            continue;
        }
        map.insert(wire.to_owned(), Instant::now());
        out.push((wire.to_owned(), *players));
    }
    out
}

/// What this launcher's own pings saw, for the Store's hourly history. Signed-in players only; failures are ignored.
#[tauri::command]
pub async fn servers_report(state: State<'_, AppState>, uuid: Option<String>, samples: Vec<(String, i64)>) -> CmdResult<()> {
    if !crate::servers::community_enabled() {
        return Ok(());
    }
    let Some(token) = token_if_signed_in(&state, uuid.as_deref()) else { return Ok(()) };
    let due = due(&samples);
    if due.is_empty() {
        return Ok(());
    }
    let body = json!({ "samples": due.iter().map(|(id, players)| json!({ "id": id, "players": players })).collect::<Vec<_>>() });
    let _ = call(&state, Method::POST, "/api/v1/servers/samples/", Some(&token), Some(body), None).await;
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn only_catalog_ids_go_on_the_wire() {
        assert_eq!(wire_id("c:hypixel"), Some("hypixel"));
        assert_eq!(wire_id("c:mcc-island2"), Some("mcc-island2"));
        for bad in ["hypixel", "u:abc", "y:0123", "c:", "c:Hypixel", "c:a/b", "c:a,b"] {
            assert_eq!(wire_id(bad), None, "{bad}");
        }
    }

    #[test]
    fn answers_are_checked() {
        let body = json!({ "servers": {
            "hypixel": { "rating": 4.567, "ratings": 120, "mine": 5, "history": [
                { "hour": "2026-12-20T15:00:00Z", "players": 33000 },
                { "hour": "2026-12-20T14:00:00Z", "players": 31000 },
                { "hour": "2026-12-20T14:00:00Z", "players": 1 },
                { "hour": "nope", "players": 5 },
                { "hour": "2026-12-20T13:00:00Z", "players": -4 }
            ] },
            "minemen": { "rating": 9, "ratings": 3, "mine": 0 },
            "unasked": { "rating": 5, "ratings": 1 }
        } });
        let out = parse(&body, &["hypixel", "minemen"]);
        assert_eq!(out.len(), 2, "never one that wasn't asked about");
        let h = &out["c:hypixel"];
        assert_eq!((h.rating, h.ratings, h.mine), (Some(4.6), 120, Some(5)));
        assert_eq!(h.history.iter().map(|p| p.players).collect::<Vec<_>>(), [31000, 33000], "sorted, one per hour, bad points out");
        let m = &out["c:minemen"];
        assert_eq!((m.rating, m.mine), (None, None), "out-of-range values dropped");
        assert!(parse(&json!({ "servers": [] }), &["hypixel"]).is_empty());
    }

    #[test]
    fn each_server_is_reported_at_most_once_an_hour() {
        let first = due(&[("c:hypixel".into(), 30_000), ("c:hypixel".into(), 1), ("u:mine".into(), 3), ("c:minemen".into(), -1)]);
        assert_eq!(first, [("hypixel".to_owned(), 30_000)]);
        assert!(due(&[("c:hypixel".into(), 31_000)]).is_empty(), "again within the hour");
    }
}
