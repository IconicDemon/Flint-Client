use super::*;
use base64::Engine;
use serde_json::json;
use std::sync::{Arc, Mutex};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::TcpListener;

/// A PNG of `w` × `h`, every pixel `rgba` (the arm columns a slim skin leaves empty cleared when `slim`).
fn skin_png(w: u32, h: u32, slim: bool) -> Vec<u8> {
    let mut px = vec![200u8; (w * h * 4) as usize];
    if slim {
        for y in 20..32 {
            for x in 54..56 {
                px[((y * w + x) * 4 + 3) as usize] = 0;
            }
        }
    }
    let mut out = Vec::new();
    let mut encoder = png::Encoder::new(&mut out, w, h);
    encoder.set_color(png::ColorType::Rgba);
    encoder.set_depth(png::BitDepth::Eight);
    encoder.write_header().unwrap().write_image_data(&px).unwrap();
    out
}

/// Mojang's three services on this computer: the profile lookup, the session server and the textures.
struct FakeMojang {
    base: String,
    paths: Arc<Mutex<Vec<String>>>,
}

async fn fake_mojang(texture: Vec<u8>, slim: bool) -> FakeMojang {
    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let base = format!("http://{}", listener.local_addr().unwrap());
    let paths: Arc<Mutex<Vec<String>>> = Arc::default();
    let (seen, own) = (paths.clone(), base.clone());
    tokio::spawn(async move {
        while let Ok((mut stream, _)) = listener.accept().await {
            let (seen, own, texture) = (seen.clone(), own.clone(), texture.clone());
            tokio::spawn(async move {
                let mut buffer = Vec::new();
                let mut chunk = [0u8; 4096];
                while !buffer.windows(4).any(|w| w == b"\r\n\r\n") {
                    match stream.read(&mut chunk).await {
                        Ok(0) | Err(_) => return,
                        Ok(n) => buffer.extend_from_slice(&chunk[..n]),
                    }
                }
                let head = String::from_utf8_lossy(&buffer).to_string();
                let path = head.split(' ').nth(1).unwrap_or_default().to_owned();
                seen.lock().unwrap().push(path.clone());
                let id = "069a79f444e94726a5befca90e38aaf5";
                let (status, body): (u16, Vec<u8>) = if path == "/users/profiles/minecraft/Notch" || path == "/users/profiles/minecraft/notch" {
                    (200, json!({ "id": id, "name": "Notch" }).to_string().into_bytes())
                } else if path.starts_with("/users/profiles/minecraft/") {
                    (404, br#"{"errorMessage":"Couldn't find any profile with name"}"#.to_vec())
                } else if path == format!("/session/minecraft/profile/{id}") {
                    let mut skin = json!({ "url": format!("{own}/texture/abc") });
                    if slim {
                        skin["metadata"] = json!({ "model": "slim" });
                    }
                    let textures = json!({ "textures": { "SKIN": skin } }).to_string();
                    let value = base64::engine::general_purpose::STANDARD.encode(textures);
                    (200, json!({ "id": id, "name": "Notch", "properties": [{ "name": "textures", "value": value }] }).to_string().into_bytes())
                } else if path == "/texture/abc" || path == "/skins/mine.png" {
                    (200, texture)
                } else {
                    (404, Vec::new())
                };
                let out = format!("HTTP/1.1 {status} X\r\nContent-Length: {}\r\nConnection: close\r\n\r\n", body.len());
                let _ = stream.write_all(out.as_bytes()).await;
                let _ = stream.write_all(&body).await;
                let _ = stream.shutdown().await;
            });
        }
    });
    FakeMojang { base, paths }
}

fn local(m: &FakeMojang) -> Mojang {
    Mojang { api: m.base.clone(), session: m.base.clone(), loopback_textures: true }
}

fn temp_dir(name: &str) -> PathBuf {
    let dir = std::env::temp_dir().join(format!("flint-skin-library-{name}-{}", crate::core::random_hex(6)));
    let _ = std::fs::remove_dir_all(&dir);
    dir
}

#[tokio::test]
async fn a_username_adds_its_current_skin_to_the_list_with_mojang_s_arm_model() {
    let mojang = fake_mojang(skin_png(64, 64, false), true).await;
    let dir = temp_dir("username");
    let http = crate::core::test_client();
    let skin = add_in(&http, &local(&mojang), &dir, Source::Username("notch".into())).await.unwrap();
    assert_eq!((skin.name.as_str(), skin.source.as_str(), skin.variant.as_str(), skin.legacy), ("Notch", "username", "slim", false));
    assert_eq!(skin.id.len(), 64);
    assert_eq!(list_in(&dir), vec![skin.clone()]);
    assert_eq!(png_in(&dir, &skin.id).unwrap(), skin_png(64, 64, false));
    // The same picture again is one entry.
    add_in(&http, &local(&mojang), &dir, Source::Username("Notch".into())).await.unwrap();
    assert_eq!(list_in(&dir).len(), 1);
    let _ = std::fs::remove_dir_all(&dir);
}

#[tokio::test]
async fn a_username_that_doesn_t_exist_is_refused_in_words_and_nothing_is_kept() {
    let mojang = fake_mojang(skin_png(64, 64, false), false).await;
    let dir = temp_dir("missing");
    let http = crate::core::test_client();
    let error = add_in(&http, &local(&mojang), &dir, Source::Username("nobody_here".into())).await.unwrap_err();
    assert_eq!(error, "No Minecraft player is called nobody_here.");
    let error = add_in(&http, &local(&mojang), &dir, Source::Username("bad name!".into())).await.unwrap_err();
    assert!(error.contains("letters, digits"), "{error}");
    assert!(list_in(&dir).is_empty());
    assert!(!mojang.paths.lock().unwrap().iter().any(|p| p.contains("bad")), "an invalid name is never sent");
}

#[tokio::test]
async fn an_address_must_be_a_64_by_64_or_64_by_32_png() {
    let http = crate::core::test_client();
    for (texture, ok) in [(skin_png(64, 64, true), Some(("slim", false))), (skin_png(64, 32, false), Some(("classic", true))), (skin_png(128, 128, false), None), (b"<html>".to_vec(), None)] {
        let mojang = fake_mojang(texture, false).await;
        let dir = temp_dir("url");
        let got = add_in(&http, &local(&mojang), &dir, Source::Url(format!("{}/skins/mine.png", mojang.base))).await;
        match ok {
            Some((variant, legacy)) => {
                let skin = got.unwrap();
                assert_eq!((skin.name.as_str(), skin.variant.as_str(), skin.legacy, skin.source.as_str()), ("mine", variant, legacy, "url"));
            }
            None => {
                let error = got.unwrap_err();
                assert!(error.contains("64×64"), "{error}");
                assert!(list_in(&dir).is_empty());
            }
        }
        let _ = std::fs::remove_dir_all(&dir);
    }
}

#[test]
fn only_public_https_addresses_are_downloaded() {
    assert!(skin_url("https://example.com/skin.png", false).is_ok());
    for bad in ["http://example.com/s.png", "https://localhost/s.png", "https://192.168.1.2/s.png", "https://10.0.0.1/s.png", "https://127.0.0.1/s.png",
        "https://user:pw@example.com/s.png", "file:///C:/s.png", "not a url", "https://printer.local/s.png"] {
        assert!(skin_url(bad, false).is_err(), "{bad}");
    }
    assert!(skin_url("http://127.0.0.1:5000/s.png", true).is_ok(), "loopback only in tests and isolated runs");
}

#[test]
fn removing_takes_the_picture_too_and_the_list_keeps_its_newest_skins() {
    let dir = temp_dir("remove");
    let base = SavedSkin { id: String::new(), name: "a".into(), source: "url".into(), origin: "x".into(), variant: "classic".into(), legacy: false, added_at: 1 };
    let png = skin_png(64, 64, false);
    let first = keep_in(&dir, &png, base.clone()).unwrap();
    let png = skin_png(64, 64, true);
    let second = keep_in(&dir, &png, base.clone()).unwrap();
    assert_eq!(list_in(&dir).iter().map(|s| s.id.clone()).collect::<Vec<_>>(), vec![second.id.clone(), first.id.clone()], "newest first");
    let left = remove_in(&dir, &first.id).unwrap();
    assert_eq!(left.len(), 1);
    assert!(!dir.join(format!("{}.png", first.id)).exists());
    assert!(remove_in(&dir, "../library").is_err());
    assert!(png_in(&dir, &first.id).is_err());
    let _ = std::fs::remove_dir_all(&dir);
}

#[test]
fn one_unreadable_entry_is_skipped_and_the_rest_kept_without_rewriting_the_file() {
    let dir = temp_dir("lenient");
    let base = SavedSkin { id: String::new(), name: "a".into(), source: "url".into(), origin: "x".into(), variant: "classic".into(), legacy: false, added_at: 1 };
    let first = keep_in(&dir, &skin_png(64, 64, false), base.clone()).unwrap();
    let second = keep_in(&dir, &skin_png(64, 64, true), base.clone()).unwrap();
    // A hand edit or an older/newer Flint leaves one entry Flint can't read (a field of the wrong type, a missing field).
    let mut entries: Vec<Value> = serde_json::from_slice(&std::fs::read(dir.join("library.json")).unwrap()).unwrap();
    entries.insert(1, json!({ "id": first.id, "name": 5 }));
    entries.push(json!("junk"));
    let written = serde_json::to_vec_pretty(&entries).unwrap();
    std::fs::write(dir.join("library.json"), &written).unwrap();
    let listed = list_in(&dir);
    assert_eq!(listed.iter().map(|s| s.id.clone()).collect::<Vec<_>>(), vec![second.id.clone(), first.id.clone()]);
    assert_eq!(std::fs::read(dir.join("library.json")).unwrap(), written, "reading the list leaves the file as it was");
    // A change by the player saves the readable list.
    remove_in(&dir, &second.id).unwrap();
    assert_eq!(list_in(&dir), vec![first]);
    let _ = std::fs::remove_dir_all(&dir);
}

#[test]
fn a_session_profile_names_its_skin_and_arm_model() {
    let textures = json!({ "textures": { "SKIN": { "url": "http://textures.minecraft.net/texture/1", "metadata": { "model": "slim" } } } }).to_string();
    let profile = json!({ "properties": [{ "name": "textures", "value": base64::engine::general_purpose::STANDARD.encode(textures) }] });
    assert_eq!(texture_of(&profile), Some(("http://textures.minecraft.net/texture/1".into(), "slim")));
    assert_eq!(texture_of(&json!({ "properties": [] })), None);
}

#[test]
fn an_uploaded_png_is_kept_with_the_arm_model_chosen_and_its_file_name() {
    let dir = temp_dir("upload");
    let bytes = skin_png(64, 64, false);
    let skin = upload_in(&dir, r"C:\Users\Steve\Downloads\My Cool Skin.png", &bytes, "slim").unwrap();
    assert_eq!(skin.name, "My Cool Skin");
    assert_eq!(skin.source, "file");
    assert_eq!(skin.variant, "slim");
    assert!(!skin.legacy);
    assert_eq!(png_in(&dir, &skin.id).unwrap(), bytes);
    assert_eq!(list_in(&dir), vec![skin.clone()]);
    // A 64×32 (pre-1.8) skin is a skin too.
    let old = upload_in(&dir, "old.png", &skin_png(64, 32, false), "classic").unwrap();
    assert!(old.legacy);
    assert_eq!(list_in(&dir).len(), 2);
    let _ = std::fs::remove_dir_all(&dir);
}

#[test]
fn an_upload_that_is_not_a_skin_or_has_no_arm_model_is_refused_and_nothing_is_kept() {
    let dir = temp_dir("upload-bad");
    let wrong = upload_in(&dir, "big.png", &skin_png(128, 128, false), "classic").unwrap_err();
    assert!(wrong.contains("128×128"), "{wrong}");
    let not_png = upload_in(&dir, "skin.png", b"GIF89a not a png at all, really not", "classic").unwrap_err();
    assert!(not_png.starts_with("That file isn't a PNG"), "{not_png}");
    assert_eq!(upload_in(&dir, "a.png", &skin_png(64, 64, false), "wide").unwrap_err(), "Choose Classic or Slim.");
    assert!(list_in(&dir).is_empty());
    assert_eq!(name_from_file("/tmp/.png"), "Uploaded skin");
    assert_eq!(name_from_file("a/b/Steve<script>.PNG"), "Stevescript");
}

#[test]
fn only_public_addresses_count_as_public() {
    use crate::partners::rules::public_ip;
    for private in [
        "127.0.0.1", "127.8.9.10", "10.0.0.1", "172.16.0.1", "172.31.255.255", "192.168.1.2", "169.254.169.254", "100.64.0.1",
        "100.127.255.254", "0.0.0.0", "0.1.2.3", "224.0.0.1", "239.255.255.250", "255.255.255.255", "240.0.0.1",
        "::", "::1", "fe80::1", "fc00::1", "fd12:3456::1", "ff02::1", "::ffff:127.0.0.1", "::ffff:192.168.0.1", "::ffff:8.8.8.8",
        "64:ff9b::a00:1", "2002:c0a8:101::1", "2001:db8::1",
    ] {
        assert!(!public_ip(private.parse().unwrap()), "{private}");
    }
    for public in ["8.8.8.8", "1.1.1.1", "93.184.215.14", "172.32.0.1", "100.128.0.1", "2606:4700:4700::1111", "2a00:1450:4001::200e"] {
        assert!(public_ip(public.parse().unwrap()), "{public}");
    }
}

#[test]
fn private_ip_literals_are_refused_before_any_lookup() {
    for bad in [
        "https://100.64.0.1/s.png", "https://0.0.0.0/s.png", "https://224.0.0.1/s.png", "https://169.254.169.254/latest", "https://172.20.0.1/s.png",
        "https://[::1]/s.png", "https://[::ffff:127.0.0.1]/s.png", "https://[fd00::1]/s.png", "https://0x7f.1/s.png", "https://2130706433/s.png",
    ] {
        assert_eq!(skin_url(bad, false).unwrap_err(), LOCAL_NETWORK, "{bad}");
    }
    assert!(skin_url("https://8.8.8.8/s.png", false).is_ok());
}

#[tokio::test]
async fn a_name_is_only_downloaded_from_when_every_address_it_resolves_to_is_public() {
    for local in ["localhost", "127.0.0.1", "10.1.2.3", "192.168.0.10", "::1", "::ffff:192.168.0.1", "fd00::5"] {
        assert_eq!(public_addresses(local, 443).await.unwrap_err(), LOCAL_NETWORK, "{local}");
    }
    let found = public_addresses("8.8.8.8", 443).await.unwrap();
    assert_eq!(found, vec!["8.8.8.8:443".parse().unwrap()]);
    assert!(public_addresses("no-such-host.invalid", 443).await.unwrap_err().contains("wasn't found"));
}

/// A server on this computer whose `/r/<n>` paths redirect: to the skin, to private or plain-http addresses, or to itself.
async fn redirecting_server(texture: Vec<u8>) -> (String, Arc<Mutex<Vec<String>>>) {
    let listener = TcpListener::bind("127.0.0.1:0").await.unwrap();
    let base = format!("http://{}", listener.local_addr().unwrap());
    let paths: Arc<Mutex<Vec<String>>> = Arc::default();
    let seen = paths.clone();
    tokio::spawn(async move {
        while let Ok((mut stream, _)) = listener.accept().await {
            let (seen, texture) = (seen.clone(), texture.clone());
            tokio::spawn(async move {
                let mut buffer = Vec::new();
                let mut chunk = [0u8; 4096];
                while !buffer.windows(4).any(|w| w == b"\r\n\r\n") {
                    match stream.read(&mut chunk).await {
                        Ok(0) | Err(_) => return,
                        Ok(n) => buffer.extend_from_slice(&chunk[..n]),
                    }
                }
                let path = String::from_utf8_lossy(&buffer).split(' ').nth(1).unwrap_or_default().to_owned();
                seen.lock().unwrap().push(path.clone());
                let location = match path.as_str() {
                    "/r/skin" => Some("/r/skin-2"),
                    "/r/skin-2" => Some("/skins/mine.png"),
                    "/r/private" => Some("https://10.0.0.1/s.png"),
                    "/r/metadata" => Some("https://169.254.169.254/latest/meta-data/"),
                    "/r/localhost" => Some("https://localhost/s.png"),
                    "/r/plain" => Some("http://example.com/s.png"),
                    "/r/mapped" => Some("https://[::ffff:192.168.1.1]/s.png"),
                    "/r/loop" => Some("/r/loop"),
                    _ => None,
                };
                let out = match location {
                    Some(to) => format!("HTTP/1.1 302 Found\r\nLocation: {to}\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").into_bytes(),
                    None if path == "/skins/mine.png" => {
                        let mut out = format!("HTTP/1.1 200 OK\r\nContent-Length: {}\r\nConnection: close\r\n\r\n", texture.len()).into_bytes();
                        out.extend_from_slice(&texture);
                        out
                    }
                    None => b"HTTP/1.1 404 X\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".to_vec(),
                };
                let _ = stream.write_all(&out).await;
                let _ = stream.shutdown().await;
            });
        }
    });
    (base, paths)
}

#[tokio::test]
async fn a_pasted_address_follows_redirects_only_to_addresses_it_could_have_been_given() {
    let png = skin_png(64, 64, false);
    let (base, paths) = redirecting_server(png.clone()).await;
    let fetch = |path: &str| {
        let url = skin_url(&format!("{base}{path}"), true).unwrap();
        async move { download_pasted(&url, true).await }
    };
    assert_eq!(fetch("/r/skin").await.unwrap(), png, "redirects within allowed addresses are followed");
    for path in ["/r/private", "/r/metadata", "/r/localhost", "/r/mapped"] {
        assert_eq!(fetch(path).await.unwrap_err(), LOCAL_NETWORK, "{path}");
    }
    assert_eq!(fetch("/r/plain").await.unwrap_err(), "Use the picture's https:// address.");
    assert!(fetch("/r/loop").await.unwrap_err().contains("too many"));
    let loops = paths.lock().unwrap().iter().filter(|p| *p == "/r/loop").count();
    assert_eq!(loops, MAX_SKIN_REDIRECTS + 1, "the first request and each allowed redirect, then it stops");
}
