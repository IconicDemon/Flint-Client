use super::*;
use crate::core::TestDir;

#[test]
fn the_catalog_is_public_unique_and_tagged_from_its_own_list() {
    let cat = catalog();
    assert!(cat.servers.len() >= 15);
    let mut ids = std::collections::HashSet::new();
    let mut addresses = std::collections::HashSet::new();
    for s in &cat.servers {
        assert!(ids.insert(s.id.clone()), "duplicate id {}", s.id);
        assert!(addresses.insert(address_key(&s.address)), "duplicate address {}", s.address);
        assert!(crate::store::servers::wire_id(&format!("c:{}", s.id)).is_some(), "id {} must be a wire id", s.id);
        let (host, _) = crate::netprobe::parse_address(&s.address).unwrap();
        assert!(rules::check_host(&host, false).is_ok(), "{} must be a public name", s.address);
        assert!(rules::server_name(&s.name).as_deref() == Some(s.name.as_str()), "plain name {}", s.name);
        assert!(!s.tags.is_empty() && s.tags.iter().all(|t| cat.tags.contains(t)), "tags of {}", s.id);
        assert!(s.blurb.as_deref().is_some_and(|b| b.len() <= 80), "blurb of {}", s.id);
        match s.prefers.as_deref() {
            Some("latest") => {}
            Some(v) => assert!(rules::is_version(v) && fits(v, &s.fits), "{} prefers {v}", s.id),
            None => panic!("{} names no preferred version", s.id),
        }
        for r in &s.fits {
            assert!(r.min.as_deref().is_none_or(rules::is_version) && r.max.as_deref().is_none_or(rules::is_version), "versions of {}", s.id);
        }
    }
}

#[test]
fn version_ranges_let_in_the_right_versions() {
    let minemen = &catalog_server("c:minemen").unwrap().fits;
    for v in ["1.8.9", "1.21.4", "1.21.11", "26.4.1"] {
        assert!(fits(v, minemen), "{v}");
    }
    for v in ["1.19.2", "1.21.1"] {
        assert!(!fits(v, minemen), "{v}");
    }
    assert!(fits("1.8.9", &[]), "no ranges: any version");
    assert_eq!(versions_text(minemen).as_deref(), Some("up to 1.8.9, 1.21.4+"));
    assert_eq!(versions_text(&[Range { min: Some("1.20".into()), max: Some("26.4".into()) }]).as_deref(), Some("1.20–26.4"));
    assert_eq!(versions_text(&[]), None);
}

fn p(id: &str, version: &str, played: Option<u64>) -> (String, String, Option<u64>) {
    (id.into(), version.into(), played)
}

#[test]
fn play_picks_the_player_s_habit_then_the_server_s_version() {
    let minemen = catalog_server("c:minemen").unwrap();
    // The owner's case: last played 1.21.11, which Minemen lets in.
    let profiles = [p("a", "1.8.9", Some(10)), p("b", "1.21.11", Some(50)), p("c", "26.4", None)];
    assert_eq!(pick(&profiles, &minemen.fits, Some("1.8.9")).as_deref(), Some("b"));
    // Last played 1.21.1, which it doesn't: its players' 1.8.9.
    let profiles = [p("a", "1.8.9", Some(10)), p("b", "1.21.1", Some(50)), p("c", "26.4", None)];
    assert_eq!(pick(&profiles, &minemen.fits, Some("1.8.9")).as_deref(), Some("a"));
    // CubeCraft (1.20+) for someone who last played 1.8.9: the newest that fits.
    let cube = catalog_server("c:cubecraft").unwrap();
    let profiles = [p("a", "1.8.9", Some(99)), p("b", "1.21.11", None), p("c", "26.4", Some(1))];
    assert_eq!(pick(&profiles, &cube.fits, Some("latest")).as_deref(), Some("c"));
    // Nothing fits.
    assert_eq!(pick(&[p("a", "1.8.9", Some(1))], &cube.fits, Some("latest")), None);
    // No profile played yet, no preference: newest version.
    assert_eq!(pick(&[p("a", "1.19.2", None), p("b", "1.21.11", None)], &[], None).as_deref(), Some("b"));
}

#[test]
fn typed_servers_are_checked_like_the_game_s_list() {
    assert_eq!(check_added("  My SMP ", "Play.Example.net").unwrap(), ("My SMP".into(), "play.example.net".into()));
    assert_eq!(check_added("Home", "192.168.1.20:25570").unwrap(), ("Home".into(), "192.168.1.20:25570".into()), "the player's own network is fine");
    assert_eq!(check_added("NAS", "nas").unwrap().1, "nas");
    assert_eq!(check_added("v6", "[2606:4700::1]:25570").unwrap().1, "[2606:4700::1]:25570");
    assert!(check_added("", "play.example.net").is_err());
    for bad in ["http://x.y", "a b", "x:0", "x:70000", "", "a/b.example"] {
        assert!(check_added("Name", bad).is_err(), "{bad}");
    }
}

#[test]
fn ports_named_in_an_address_skip_the_srv_lookup() {
    assert!(explicit_port("play.example.net:25570"));
    assert!(explicit_port("[::1]:25570"));
    assert!(!explicit_port("play.example.net"));
    assert!(!explicit_port("[::1]"));
    assert!(!explicit_port("::1"));
}

#[test]
fn the_list_merges_catalog_added_and_the_game_s_lists() {
    let saved = Saved {
        favorites: vec!["c:hypixel".into(), "u:aaaa".into()],
        added: vec![
            Added { id: "u:aaaa".into(), name: "Friends SMP".into(), address: "smp.example.org".into(), added: 1 },
            // Already in the catalog: shown once, as the catalog's.
            Added { id: "u:bbbb".into(), name: "Hyp".into(), address: "MC.Hypixel.net.".into(), added: 2 },
        ],
        recent: vec![Recent { id: "c:minemen".into(), at: 77, profile_id: "x".into() }],
    };
    let listed = vec![
        Listed { name: "Hypixel!".into(), address: "mc.hypixel.net:25565".into(), icon: Some("data:image/png;base64,AA".into()), profile: "PvP".into() },
        Listed { name: "Home".into(), address: "192.168.1.20".into(), icon: None, profile: "Survival".into() },
        Listed { name: "Home again".into(), address: "192.168.1.20".into(), icon: None, profile: "Creative".into() },
        Listed { name: "Friends".into(), address: "smp.example.org".into(), icon: None, profile: "Survival".into() },
    ];
    let entries = build(&saved, listed);
    let by = |id: &str| entries.iter().find(|e| e.id == id).unwrap();
    let hypixel = by("c:hypixel");
    assert!(hypixel.favorite && hypixel.profiles == ["PvP"] && hypixel.icon.is_some(), "the catalog's entry takes the list's icon and profile");
    assert_eq!(entries.iter().filter(|e| address_key(&e.address) == "mc.hypixel.net").count(), 1);
    assert_eq!(by("c:minemen").last_played, Some(77));
    let smp = by("u:aaaa");
    assert!(smp.favorite && smp.source == Source::Added && smp.profiles == ["Survival"]);
    let home = entries.iter().find(|e| e.address == "192.168.1.20").unwrap();
    assert_eq!((home.source, home.name.as_str(), home.profiles.len()), (Source::Yours, "Home", 2));
    assert_eq!(home.id, yours_id("192.168.1.20:25565"), "the same id for the same server");
    assert!(entries.iter().all(|e| !e.id.is_empty()));
}

#[test]
fn servers_json_keeps_favourites_added_and_recent() {
    let dir = TestDir::new();
    update(&dir.0, |s| {
        s.favorites.push("c:hypixel".into());
        s.added.push(Added { id: "u:1".into(), name: "A".into(), address: "a.example".into(), added: 1 });
        Ok(())
    })
    .unwrap();
    let back: Saved = read_json(&file(&dir.0));
    assert_eq!(back.favorites, ["c:hypixel"]);
    assert_eq!(back.added.len(), 1);
    // A refused change writes nothing.
    assert!(update(&dir.0, |s| {
        s.favorites.clear();
        Err("no".into())
    })
    .is_err());
    let back: Saved = read_json(&file(&dir.0));
    assert_eq!(back.favorites, ["c:hypixel"]);
}

/// The real servers answer (run by hand: `cargo test servers::tests::live -- --ignored --nocapture`).
#[tokio::test]
#[ignore]
async fn live_catalog_servers_answer() {
    let mut answered = 0;
    for s in &catalog().servers {
        let (host, port) = crate::netprobe::parse_address(&s.address).unwrap();
        let st = status::status(&host, port, explicit_port(&s.address), true).await;
        println!("{:<16} online={} players={:?} ping={:?} version={:?} motd={:?}", s.id, st.online, st.players_online, st.ping_ms, st.version, motd::plain(&st.motd));
        answered += st.online as usize;
    }
    assert!(answered * 10 >= catalog().servers.len() * 8, "most listed servers answer");
}
