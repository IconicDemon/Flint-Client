//! Fabric Loader's versions and version predicates, as `fabric.mod.json` writes them in `depends` and `breaks`
//! (Fabric's `SemanticVersionImpl` and `VersionPredicateParser`): `1.2.3`, `=1.2.3`, `>=0.19.5`, `<0.17`, `~1.21.1`,
//! `^3.0.0`, `1.21.x`, `*`, several terms in one string (all must hold) and a list of strings (one must hold).
//!
//! Used by Repair (repair.rs) and the Fabric loader picker (loader.rs) to tell whether a loader, Minecraft, Java or
//! another mod satisfies what a mod asks for. A predicate Flint can't read answers `None` ("don't know"), never a guess.

use serde_json::Value;
use std::cmp::Ordering;

/// A semantic version: its numbers and its pre-release part (`0.16.0-beta.3` → [0, 16, 0], "beta.3"); build metadata
/// (`+build.1`) is left out, as Fabric ignores it in comparisons.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Version {
    pub parts: Vec<u64>,
    pub pre: Option<String>,
}

impl Version {
    pub fn parse(text: &str) -> Option<Version> {
        let text = text.trim();
        let text = text.split('+').next().unwrap_or_default();
        let (core, pre) = match text.split_once('-') {
            Some((core, pre)) => (core, Some(pre.to_owned()).filter(|p| !p.is_empty())),
            None => (text, None),
        };
        if core.is_empty() {
            return None;
        }
        let parts: Option<Vec<u64>> = core.split('.').map(|p| p.parse().ok()).collect();
        Some(Version { parts: parts?, pre })
    }

    fn part(&self, i: usize) -> u64 {
        self.parts.get(i).copied().unwrap_or(0)
    }
}

impl Ord for Version {
    fn cmp(&self, other: &Self) -> Ordering {
        let n = self.parts.len().max(other.parts.len());
        for i in 0..n {
            match self.part(i).cmp(&other.part(i)) {
                Ordering::Equal => {}
                unequal => return unequal,
            }
        }
        match (&self.pre, &other.pre) {
            (None, None) => Ordering::Equal,
            (None, Some(_)) => Ordering::Greater,
            (Some(_), None) => Ordering::Less,
            (Some(a), Some(b)) => compare_pre(a, b),
        }
    }
}

impl PartialOrd for Version {
    fn partial_cmp(&self, other: &Self) -> Option<Ordering> {
        Some(self.cmp(other))
    }
}

/// Pre-release parts, as semver orders them: numbers below words, numbers by value, words by text, fewer parts first.
fn compare_pre(a: &str, b: &str) -> Ordering {
    let (mut x, mut y) = (a.split('.'), b.split('.'));
    loop {
        match (x.next(), y.next()) {
            (None, None) => return Ordering::Equal,
            (None, Some(_)) => return Ordering::Less,
            (Some(_), None) => return Ordering::Greater,
            (Some(p), Some(q)) => {
                let order = match (p.parse::<u64>(), q.parse::<u64>()) {
                    (Ok(p), Ok(q)) => p.cmp(&q),
                    (Ok(_), Err(_)) => Ordering::Less,
                    (Err(_), Ok(_)) => Ordering::Greater,
                    (Err(_), Err(_)) => p.cmp(q),
                };
                if order != Ordering::Equal {
                    return order;
                }
            }
        }
    }
}

/// Orders two version texts (unreadable ones by their text, below readable ones).
pub fn compare(a: &str, b: &str) -> Ordering {
    match (Version::parse(a), Version::parse(b)) {
        (Some(a), Some(b)) => a.cmp(&b),
        (Some(_), None) => Ordering::Greater,
        (None, Some(_)) => Ordering::Less,
        (None, None) => a.cmp(b),
    }
}

const OPERATORS: [&str; 7] = [">=", "<=", ">", "<", "=", "~", "^"];

/// One term (`>=0.19.5`) against a version. None when the term can't be read.
fn term_matches(term: &str, version: &Version) -> Option<bool> {
    let term = term.trim();
    if term == "*" || term.is_empty() {
        return Some(true);
    }
    let (op, rest) = OPERATORS.iter().find_map(|op| term.strip_prefix(op).map(|rest| (*op, rest.trim()))).unwrap_or(("", term));
    // A wildcard (`1.21.x`, `1.21.*`): the numbers before it must match.
    let pieces: Vec<&str> = rest.split('+').next().unwrap_or_default().split('-').next().unwrap_or_default().split('.').collect();
    if let Some(wild) = pieces.iter().position(|p| matches!(*p, "x" | "X" | "*")) {
        let fixed: Option<Vec<u64>> = pieces[..wild].iter().map(|p| p.parse().ok()).collect();
        let fixed = fixed?;
        let prefix_ok = fixed.iter().enumerate().all(|(i, n)| version.part(i) == *n);
        return Some(match op {
            "" | "=" | "~" | "^" => prefix_ok,
            _ => {
                let floor = Version { parts: fixed, pre: None };
                match op {
                    ">=" | ">" => *version >= floor,
                    _ => *version < floor || prefix_ok,
                }
            }
        });
    }
    let wanted = Version::parse(rest)?;
    // `>=0.15.0-` (an empty pre-release) means "from the first pre-release on": same as `>=0.15.0-0`.
    let floor_pre = rest.ends_with('-');
    let wanted = if floor_pre { Version { pre: Some("0".into()), ..wanted } } else { wanted };
    Some(match op {
        ">=" => *version >= wanted,
        "<=" => *version <= wanted,
        ">" => *version > wanted,
        "<" => *version < wanted,
        "~" => *version >= wanted && version.part(0) == wanted.part(0) && version.part(1) == wanted.part(1),
        "^" => *version >= wanted && version.part(0) == wanted.part(0),
        _ => *version == wanted,
    })
}

/// A predicate (a string of terms, all of which must hold, or a list of such strings, one of which must) against a
/// version text. None when either can't be read.
pub fn matches(predicate: &Value, version: &str) -> Option<bool> {
    let version = Version::parse(version)?;
    matches_version(predicate, &version)
}

fn matches_version(predicate: &Value, version: &Version) -> Option<bool> {
    match predicate {
        Value::String(text) => {
            let mut unknown = false;
            for term in text.split_whitespace() {
                match term_matches(term, version) {
                    Some(false) => return Some(false),
                    None => unknown = true,
                    Some(true) => {}
                }
            }
            if unknown {
                None
            } else {
                Some(true)
            }
        }
        Value::Array(list) if list.is_empty() => Some(true),
        Value::Array(list) => {
            let mut unknown = false;
            for item in list {
                match matches_version(item, version) {
                    Some(true) => return Some(true),
                    None => unknown = true,
                    Some(false) => {}
                }
            }
            if unknown {
                None
            } else {
                Some(false)
            }
        }
        Value::Null => Some(true),
        _ => None,
    }
}

/// A predicate in a few plain words for the player: "0.19.5 or newer", "1.21.11", "1.20.x", "any version".
pub fn describe(predicate: &Value) -> String {
    match predicate {
        Value::String(text) => {
            let terms: Vec<String> = text
                .split_whitespace()
                .map(|term| {
                    let (op, rest) = OPERATORS.iter().find_map(|op| term.strip_prefix(op).map(|rest| (*op, rest))).unwrap_or(("", term));
                    match op {
                        _ if rest == "*" => "any version".to_owned(),
                        ">=" => format!("{rest} or newer"),
                        ">" => format!("newer than {rest}"),
                        "<=" => format!("{rest} or older"),
                        "<" => format!("older than {rest}"),
                        "~" | "^" => format!("{rest} or a compatible newer one"),
                        _ => rest.to_owned(),
                    }
                })
                .collect();
            if terms.is_empty() {
                "any version".into()
            } else {
                terms.join(" and ")
            }
        }
        Value::Array(list) => list.iter().map(describe).collect::<Vec<_>>().join(" or "),
        _ => "any version".into(),
    }
}

/// The version a Modrinth or CurseForge build's `fabric.mod.json` most likely declares, from its file name
/// ("sodium-fabric-0.9.2+mc26.3.jar" → "0.9.2", "sodium-fabric-0.8.15-beta.2+mc1.21.11.jar" → "0.8.15-beta.2") or else its
/// version number ("1.11.7+26.3-fabric" → "1.11.7", "mc26.3-0.9.2-fabric" → "0.9.2"). Only a first guess before the jar is
/// downloaded (the install reads the real one); None when neither reads as a version.
pub fn guess_from_names(file_name: &str, version_number: &str) -> Option<String> {
    let looks_pre = |piece: &str| {
        let word = piece.to_ascii_lowercase();
        ["alpha", "beta", "rc", "pre"].iter().any(|w| word.strip_prefix(w).is_some_and(|rest| rest.chars().all(|c| c.is_ascii_digit() || c == '.')))
    };
    let from = |text: &str| -> Option<String> {
        let text = text.split('+').next().unwrap_or_default();
        let pieces: Vec<&str> = text.split(['-', '_']).collect();
        let at = pieces.iter().position(|p| p.starts_with(|c: char| c.is_ascii_digit()) && p.contains('.') && Version::parse(p).is_some())?;
        let mut out = pieces[at].to_owned();
        let pre: Vec<&str> = pieces[at + 1..].iter().copied().take_while(|p| looks_pre(p)).collect();
        if !pre.is_empty() {
            out.push('-');
            out.push_str(&pre.join("-"));
        }
        Some(out)
    };
    let stem = file_name.trim_end_matches(".jar").trim_end_matches(".zip");
    from(stem).or_else(|| from(version_number))
}

/// Fabric's own wording of a version range in its error messages (`resolution.version.*` in its Messages.properties)
/// back into a predicate: "version 0.19.5 or later" → ">=0.19.5". None when the words aren't Fabric's.
pub fn from_fabric_words(words: &str) -> Option<String> {
    let w = words.trim();
    if w == "any version" {
        return Some("*".into());
    }
    if let Some(v) = w.strip_prefix("version ").and_then(|r| r.strip_suffix(" or later")) {
        return Some(format!(">={v}"));
    }
    if let Some(v) = w.strip_prefix("version ").and_then(|r| r.strip_suffix(" or earlier")) {
        return Some(format!("<={v}"));
    }
    if let Some(v) = w.strip_prefix("any version after ") {
        return Some(format!(">{v}"));
    }
    if let Some(v) = w.strip_prefix("any version before ") {
        return Some(format!("<{v}"));
    }
    if let Some(range) = w.strip_prefix("any version between ") {
        // "{0} (inclusive) and {1} (exclusive)"
        let (low, high) = range.split_once(" and ")?;
        let bound = |b: &str, lower: bool| -> Option<String> {
            let (v, kind) = b.trim().split_once(' ')?;
            let inclusive = kind.contains("inclusive") && !kind.contains("exclusive");
            Some(match (lower, inclusive) {
                (true, true) => format!(">={v}"),
                (true, false) => format!(">{v}"),
                (false, true) => format!("<={v}"),
                (false, false) => format!("<{v}"),
            })
        };
        return Some(format!("{} {}", bound(low, true)?, bound(high, false)?));
    }
    if let Some(v) = w.strip_prefix("any ").and_then(|r| r.strip_suffix(" version")) {
        return Some(v.to_owned());
    }
    if let Some(v) = w.strip_prefix("version ") {
        return Some(v.to_owned());
    }
    None
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn orders_versions_as_fabric_does() {
        assert_eq!(compare("0.19.5", "0.19.2"), Ordering::Greater);
        assert_eq!(compare("0.16.10", "0.16.9"), Ordering::Greater);
        assert_eq!(compare("0.16.0-beta.3", "0.16.0"), Ordering::Less);
        assert_eq!(compare("0.16.0-beta.10", "0.16.0-beta.3"), Ordering::Greater);
        assert_eq!(compare("1.21", "1.21.0"), Ordering::Equal);
        assert_eq!(compare("3.0.8+mc1.21.11", "3.0.8"), Ordering::Equal);
    }

    #[test]
    fn reads_every_predicate_form() {
        let m = |p: Value, v: &str| matches(&p, v);
        assert_eq!(m(json!(">=0.19.5"), "0.19.2"), Some(false));
        assert_eq!(m(json!(">=0.19.5"), "0.19.5"), Some(true));
        assert_eq!(m(json!(">=0.20.1"), "0.19.5"), Some(false));
        assert_eq!(m(json!("~1.21.11"), "1.21.11"), Some(true));
        assert_eq!(m(json!("~1.21.1"), "1.22"), Some(false));
        assert_eq!(m(json!("^3.0.0"), "3.9.1"), Some(true));
        assert_eq!(m(json!("^3.0.0"), "4.0.0"), Some(false));
        assert_eq!(m(json!("1.21.x"), "1.21.11"), Some(true));
        assert_eq!(m(json!("1.20.x"), "1.21.11"), Some(false));
        assert_eq!(m(json!("*"), "26.3"), Some(true));
        assert_eq!(m(json!(">=1.21.2 <1.21.12"), "1.21.11"), Some(true));
        assert_eq!(m(json!(">=1.21.2 <1.21.11"), "1.21.11"), Some(false));
        assert_eq!(m(json!(["1.20", "1.20.1"]), "1.21.11"), Some(false));
        assert_eq!(m(json!(["1.20", "1.21.11"]), "1.21.11"), Some(true));
        assert_eq!(m(json!("1.21.11"), "1.21.11"), Some(true));
        assert_eq!(m(json!("=1.21.10"), "1.21.11"), Some(false));
        assert_eq!(m(json!(">=0.15.0-"), "0.15.0-beta.1"), Some(true));
        assert_eq!(m(json!(">=25"), "21"), Some(false));
        assert_eq!(m(json!("not-a-version"), "1.0"), None);
    }

    #[test]
    fn ranges_ignore_build_metadata_and_take_every_operator() {
        let m = |p: &str, v: &str| matches(&json!(p), v);
        // Sodium 0.9.3 for 26.3 declares `breaks: { iris: "<=1.12.0" }`; the newest Iris for 26.3 is 1.11.7+mc26.3.
        assert_eq!(m("<=1.12.0", "1.11.7+mc26.3"), Some(true));
        assert_eq!(m("<=1.12.0", "1.12.0+mc26.3"), Some(true));
        assert_eq!(m("<=1.12.0", "1.12.1+mc26.3"), Some(false));
        assert_eq!(m("<=1.11.2", "1.11.7+mc26.3"), Some(false), "Sodium 0.9.2's own range lets Iris 1.11.7 in");
        assert_eq!(m("<1.12", "1.11.7+mc26.3"), Some(true));
        assert_eq!(m(">1.11.7", "1.11.7+other"), Some(false));
        assert_eq!(m(">=1.11.7", "1.11.7+mc26.3"), Some(true));
        assert_eq!(m("=0.9.2", "0.9.2+mc26.3"), Some(true));
        assert_eq!(m("0.9.2+mc1.21.11", "0.9.2+mc26.3"), Some(true), "build metadata never counts");
        assert_eq!(m("~0.9.2", "0.9.3+mc26.3"), Some(true));
        assert_eq!(m("~0.9.2", "0.10.0+mc26.3"), Some(false));
        assert_eq!(m("^0.9.2", "0.10.0"), Some(true), "Fabric's ^ keeps the major version only, even at 0");
        assert_eq!(m("0.9.x", "0.9.3+mc26.3"), Some(true));
        assert_eq!(m("0.9.x", "0.10.0+mc26.3"), Some(false));
        assert_eq!(m(">=0.9.0 <0.9.3", "0.9.3+mc26.3"), Some(false));
        assert_eq!(m(">=0.9.0 <0.9.3", "0.9.2+mc26.3"), Some(true));
        assert_eq!(m("<0.9.3", "0.9.3-beta.5+mc26.3"), Some(true), "a pre-release comes before its release");
        assert_eq!(m("<=1.12.0", "unknown"), None);
    }

    #[test]
    fn guesses_the_mod_version_from_a_builds_names() {
        assert_eq!(guess_from_names("sodium-fabric-0.9.2+mc26.3.jar", "mc26.3-0.9.2-fabric").as_deref(), Some("0.9.2"));
        assert_eq!(guess_from_names("sodium-fabric-0.8.15-beta.2+mc1.21.11.jar", "").as_deref(), Some("0.8.15-beta.2"));
        assert_eq!(guess_from_names("iris-fabric-1.11.7+mc26.3.jar", "1.11.7+26.3-fabric").as_deref(), Some("1.11.7"));
        assert_eq!(guess_from_names("entityculling-fabric-1.11.3-mc26.3.jar", "").as_deref(), Some("1.11.3"));
        assert_eq!(guess_from_names("dynamic-fps-3.11.10+minecraft-26.3.0-fabric.jar", "").as_deref(), Some("3.11.10"));
        assert_eq!(guess_from_names("odd.jar", "mc26.3-0.9.2-fabric").as_deref(), Some("0.9.2"));
        assert_eq!(guess_from_names("odd.jar", "latest").as_deref(), None);
    }

    #[test]
    fn turns_fabrics_words_back_into_predicates() {
        assert_eq!(from_fabric_words("version 0.19.5 or later").as_deref(), Some(">=0.19.5"));
        assert_eq!(from_fabric_words("any version").as_deref(), Some("*"));
        assert_eq!(from_fabric_words("version 1.20.1").as_deref(), Some("1.20.1"));
        assert_eq!(from_fabric_words("any 1.21.x version").as_deref(), Some("1.21.x"));
        assert_eq!(from_fabric_words("any version between 1.21.2 (inclusive) and 1.21.12 (exclusive)").as_deref(), Some(">=1.21.2 <1.21.12"));
        assert_eq!(from_fabric_words("any version before 0.17").as_deref(), Some("<0.17"));
        assert_eq!(describe(&json!(">=0.19.5")), "0.19.5 or newer");
        assert_eq!(describe(&json!(["1.20", "1.20.1"])), "1.20 or 1.20.1");
    }
}
