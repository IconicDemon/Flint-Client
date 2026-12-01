//! Linking a Flint account to a creator with a one-time code (docs/LAUNCHER-API.md, "A creator's own cape"):
//! `POST /api/v1/me/creator-link/` `{ "code": "ABCD-EF23" }` with the account's Store session. A success grants the
//! creator's capes to the account at once (the inventory version is bumped server-side; the launcher then refetches
//! `/me/inventory` and wears the first cape if the slot was empty).
use super::*;

/// The creator a code linked to.
#[derive(Serialize, PartialEq, Debug, Clone)]
#[serde(rename_all = "camelCase")]
pub struct LinkedCreator {
    pub username: String,
    pub display_name: String,
}

/// A successful link: the creator, how many of their capes the account now owns and how many the creator has given out,
/// and the inventory version the Store bumped to (so the launcher knows its cached inventory is stale).
#[derive(Serialize, PartialEq, Debug, Clone)]
#[serde(rename_all = "camelCase")]
pub struct Linked {
    pub creator: LinkedCreator,
    pub capes_owned: u64,
    pub capes_given: u64,
    pub version: u64,
}

/// The outcome of a link attempt the launcher can act on. `Linked` carries the grant; the rest are the Store's friendly
/// refusals the UI explains without signing the account out (401/offline become an error string instead).
#[derive(Serialize, PartialEq, Debug, Clone)]
#[serde(tag = "status", rename_all = "camelCase")]
pub enum CreatorLink {
    /// 200: the code was accepted and the capes are owned now.
    Linked(Linked),
    /// 400 (`invalid` / `invalid_code`), or a code that isn't eight letters/digits (never sent).
    InvalidCode,
    /// 409: this account is already linked to a creator.
    AlreadyLinked,
    /// 403: creator linking is locked for this account.
    Locked,
    /// 429: too many attempts for now.
    Limited,
}

/// Normalizes a code for sending: case, spaces and dashes are ignored, and a valid code is exactly eight letters/digits,
/// sent as two dash-separated groups of four ("abcd ef23" → "ABCD-EF23"). `None` when the shape is wrong, so a plainly
/// malformed code never reaches the Store.
pub fn normalize_code(raw: &str) -> Option<String> {
    let cleaned: String = raw.chars().filter(char::is_ascii_alphanumeric).map(|c| c.to_ascii_uppercase()).collect();
    (cleaned.len() == 8).then(|| format!("{}-{}", &cleaned[..4], &cleaned[4..]))
}

/// Maps the Store's answer to a [`CreatorLink`], or a [`Failure`] for 401/offline/unexpected answers.
fn parse_link_reply(status: u16, body: &Value) -> Result<CreatorLink, Failure> {
    match status {
        200 => {
            let creator = &body["creator"];
            let username = creator["username"].as_str().unwrap_or_default().to_owned();
            if username.is_empty() {
                return Err(Failure::Invalid);
            }
            let display_name = creator["display_name"].as_str().or_else(|| creator["displayName"].as_str()).filter(|s| !s.is_empty()).unwrap_or(&username).to_owned();
            Ok(CreatorLink::Linked(Linked {
                creator: LinkedCreator { username, display_name },
                capes_owned: body["capesOwned"].as_u64().or_else(|| body["capes_owned"].as_u64()).unwrap_or(0),
                capes_given: body["capesGiven"].as_u64().or_else(|| body["capes_given"].as_u64()).unwrap_or(0),
                version: body["version"].as_u64().unwrap_or(0),
            }))
        }
        401 => Err(Failure::SignedOut),
        403 => Ok(CreatorLink::Locked),
        409 => Ok(CreatorLink::AlreadyLinked),
        429 => Ok(CreatorLink::Limited),
        400 => Ok(CreatorLink::InvalidCode),
        // The route answers no 404 of its own: one is a Store that doesn't have creator links yet (deployed after this
        // launcher), which reads as "not available right now", not "refused (HTTP 404)".
        404 => Err(Failure::Refused { status, code: "unavailable".into() }),
        status => Err(Failure::Refused { status, code: error_code(body) }),
    }
}

/// Sends the normalized code with the account's session and maps the answer. A malformed code is `InvalidCode` without a
/// request; a refused session signs the account out (handled by [`action_failure`]).
pub async fn link(state: &AppState, uuid: &str, code: &str) -> CmdResult<CreatorLink> {
    let Some(normalized) = normalize_code(code) else {
        return Ok(CreatorLink::InvalidCode);
    };
    let session = session_for_action(state, uuid)?;
    let raw = send(state, Method::POST, "/api/v1/me/creator-link/", Some(&session.token), Some(json!({ "code": normalized })), None)
        .await
        .map_err(|f| failure_text(&f))?;
    parse_link_reply(raw.status, &raw.body).map_err(|f| action_failure(state, uuid, f))
}

#[tauri::command]
pub async fn store_creator_link(state: State<'_, AppState>, uuid: String, code: String) -> CmdResult<CreatorLink> {
    let (uuid, account) = flint_account(&state, &uuid)?;
    if account.qa {
        return Err("The test identity has no Minecraft account, so it can't link a creator code.".into());
    }
    link(&state, &uuid, &code).await
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn normalizes_and_validates_the_code() {
        assert_eq!(normalize_code("abcd-ef23").as_deref(), Some("ABCD-EF23"));
        assert_eq!(normalize_code("  abcd ef23 ").as_deref(), Some("ABCD-EF23"));
        assert_eq!(normalize_code("ABCDEF23").as_deref(), Some("ABCD-EF23"));
        assert_eq!(normalize_code("a-b-c-d-e-f-2-3").as_deref(), Some("ABCD-EF23"));
        assert_eq!(normalize_code("abc"), None, "too short");
        assert_eq!(normalize_code("abcdef234"), None, "too long");
        assert_eq!(normalize_code("abcd ef2!"), None, "only seven letters/digits after the symbol is dropped");
        assert_eq!(normalize_code(""), None);
    }

    #[test]
    fn maps_each_status() {
        let ok = parse_link_reply(200, &json!({ "ok": true, "creator": { "username": "notzeox", "display_name": "NotZeox" }, "capesOwned": 4, "capesGiven": 1, "version": 37 })).unwrap();
        assert_eq!(
            ok,
            CreatorLink::Linked(Linked { creator: LinkedCreator { username: "notzeox".into(), display_name: "NotZeox".into() }, capes_owned: 4, capes_given: 1, version: 37 })
        );
        assert_eq!(parse_link_reply(400, &json!({ "error": "invalid_code" })).unwrap(), CreatorLink::InvalidCode);
        assert_eq!(parse_link_reply(400, &json!({ "error": "invalid" })).unwrap(), CreatorLink::InvalidCode);
        assert_eq!(parse_link_reply(403, &json!({ "error": "locked" })).unwrap(), CreatorLink::Locked);
        assert_eq!(parse_link_reply(409, &json!({ "error": "already_linked" })).unwrap(), CreatorLink::AlreadyLinked);
        assert_eq!(parse_link_reply(429, &json!({})).unwrap(), CreatorLink::Limited);
        assert_eq!(parse_link_reply(401, &json!({})).unwrap_err(), Failure::SignedOut);
        assert!(matches!(parse_link_reply(500, &json!({ "error": "boom" })).unwrap_err(), Failure::Refused { status: 500, .. }));
        // A Store without the route yet (an HTML 404): "not available right now".
        let missing = parse_link_reply(404, &Value::Null).unwrap_err();
        assert_eq!(failure_text(&missing), "The Flint Store isn't available right now. Try again in a few minutes.");
        assert_eq!(parse_link_reply(200, &json!({ "creator": {}, "version": 1 })).unwrap_err(), Failure::Invalid, "no creator username is not a valid success");
    }

    #[test]
    fn linked_serializes_camelcase_with_a_status_tag_and_falls_back_to_the_username() {
        let wire = serde_json::to_value(parse_link_reply(200, &json!({ "creator": { "username": "nsk" }, "capesOwned": 2, "version": 5 })).unwrap()).unwrap();
        assert_eq!(wire["status"], "linked");
        assert_eq!(wire["creator"]["displayName"], "nsk", "display name falls back to the username");
        assert_eq!((wire["capesOwned"].as_u64(), wire["capesGiven"].as_u64(), wire["version"].as_u64()), (Some(2), Some(0), Some(5)));
        assert_eq!(serde_json::to_value(CreatorLink::AlreadyLinked).unwrap(), json!({ "status": "alreadyLinked" }));
    }
}
