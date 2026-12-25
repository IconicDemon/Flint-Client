mod ai;
mod appicon;
mod assetgate;
mod auth;
mod browser;
mod capemods;
mod channel;
mod content;
mod core;
mod curseforge;
mod custommods;
mod data;
mod defaultskin;
mod datadir;
mod discord;
mod fabricver;
mod diagnostics;
mod flintpack;
mod game;
mod gamelink;
mod gamewindow;
mod gpupref;
mod hosting;
mod gamesettings;
mod import;
mod integrity;
mod invite;
mod jobs;
mod javaplan;
mod jvmcache;
mod loader;
mod loginitem;
mod logshare;
mod lwjgl2_linux;
mod lwjgl2_mac;
mod mcnews;
mod mcproof;
mod media;
mod modarchives;
mod modicons;
mod modpack;
mod modrinth;
mod mojangjoin;
mod ornithe;
mod netprobe;
mod partners;
mod perfcore;
mod playstats;
mod recap_natives;
mod profilefolder;
mod profileicon;
mod quickplay;
mod redact;
mod repair;
mod resume;
mod rosetta;
mod runtime;
mod runtime_pack;
mod screenshots;
mod season;
mod servers;
// Measurement builds (Cargo feature `perf`) too, so download and launch benchmarks run on optimized code.
#[cfg(any(debug_assertions, feature = "perf"))]
mod selftest;
mod selfupdate;
mod showcase;
mod skin_library;
mod skins;
mod social;
mod startup;
mod storage;
mod store;
mod swap;
mod swapstill;
mod timing;
mod trash;
mod wallpaper;
mod troubleshoot;
mod vault;
mod webkitenv;
mod windowfit;
#[cfg(windows)]
mod winver;

use crate::core::{build_clients, AppState, Paths};
use std::collections::HashMap;
use std::sync::Mutex;
use tauri::{Emitter, Manager};
#[cfg(not(windows))]
use tauri_plugin_autostart::MacosLauncher;

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    startup::started();
    webkitenv::prepare();
    let isolated = std::env::var_os("FLINT_DATA_DIR").is_some();
    let mut context = tauri::generate_context!();
    // Flint's data and the window's web data, in one folder named "Flint Client" (moved there from the folder older
    // versions used, when nothing is using it: datadir.rs). Before the builder: the window's web data folder is chosen
    // as the window is made. Isolated runs keep their web data with the rest of their data, away from the app's.
    let dirs = match std::env::var_os("FLINT_DATA_DIR").map(std::path::PathBuf::from) {
        Some(dir) if dir.is_absolute() => Some(datadir::DataDirs { data: dir.clone(), local: dir }),
        _ => datadir::settle(),
    };
    if let Some(dirs) = dirs {
        context.config_mut().app.app_directories_override =
            Some(tauri::utils::config::AppDirectoriesOverride::Directories(tauri::utils::config::AppDirectoryOverrides {
                data: Some(dirs.data),
                local_data: Some(dirs.local),
                ..Default::default()
            }));
    }
    let builder = tauri::Builder::default();
    // One Flint at a time: opening it again (a double-clicked .flintpack, the Start menu) brings the
    // running window forward and hands it the file. Development and isolated QA runs stay separate so
    // they can run beside the installed app.
    let builder = if cfg!(debug_assertions) || isolated {
        builder
    } else {
        builder.plugin(tauri_plugin_single_instance::init(|app, args, _cwd| {
            if let Some(path) = flintpack::pack_in_args(args) {
                flintpack::open(app, path);
            }
            if let Some(window) = app.get_webview_window("main") {
                let _ = window.unminimize();
                let _ = window.show();
                let _ = window.set_focus();
            }
        }))
    };
    // "Open at login" on macOS and Linux. Windows has Flint's own per-user entry with its path quoted (loginitem.rs).
    #[cfg(not(windows))]
    let builder = builder.plugin(tauri_plugin_autostart::init(MacosLauncher::LaunchAgent, None));
    builder
        .plugin(tauri_plugin_opener::init())
        // Signed self-updates from Flint's release channel (verified against the public key in tauri.conf.json).
        .plugin(tauri_plugin_updater::Builder::new().build())
        .plugin(tauri_plugin_process::init())
        .register_uri_scheme_protocol(startup::SCHEME, |ctx, request| {
            let dev_url = ctx.app_handle().config().build.dev_url.as_ref().map(|u| u.to_string()).unwrap_or_default();
            match startup::diagnostic_page(request.uri().path(), &dev_url) {
                Some(page) => tauri::http::Response::builder()
                    .header("Content-Type", "text/html; charset=utf-8")
                    .body(page.into_bytes())
                    .expect("static response is valid"),
                None => tauri::http::Response::builder().status(404).body(Vec::new()).expect("static response is valid"),
            }
        })
        // Instant Swap's still window (swapstill.rs): its page and the old game's last frame, from the launcher only.
        .register_uri_scheme_protocol(swapstill::SCHEME, |ctx, request| match swapstill::serve(ctx.app_handle(), request.uri().path()) {
            Some((body, kind)) => tauri::http::Response::builder().header("Content-Type", kind).header("Cache-Control", "no-store").body(body).expect("static response is valid"),
            None => tauri::http::Response::builder().status(404).body(Vec::new()).expect("static response is valid"),
        })
        // Home's winter video, from the files installed beside Flint, with byte ranges (season.rs), off the main thread.
        .register_asynchronous_uri_scheme_protocol(season::MEDIA_SCHEME, |_ctx, request, responder| {
            let path = request.uri().path().to_owned();
            let range = request.headers().get("range").and_then(|r| r.to_str().ok()).map(str::to_owned);
            std::thread::spawn(move || responder.respond(season::serve_media(&path, range.as_deref())));
        })
        // A mod's own logo, read from its jar (modicons.rs), off the main thread.
        .register_asynchronous_uri_scheme_protocol(modicons::SCHEME, |ctx, request, responder| {
            let app = ctx.app_handle().clone();
            let path = request.uri().path().to_owned();
            std::thread::spawn(move || {
                let state = app.state::<AppState>();
                let response = match modicons::requested_jar(&state, &path).and_then(|jar| modicons::jar_icon(&jar)) {
                    Some(png) => tauri::http::Response::builder().header("Content-Type", "image/png").header("Cache-Control", "max-age=3600").body(png),
                    None => tauri::http::Response::builder().status(404).body(Vec::new()),
                };
                responder.respond(response.expect("static response is valid"));
            });
        })
        // Partner pictures (partners/media.rs): only checksums the current feed lists, fetched and checked by Flint.
        .register_asynchronous_uri_scheme_protocol(partners::media::SCHEME, |ctx, request, responder| {
            let app = ctx.app_handle().clone();
            let path = request.uri().path().to_owned();
            tauri::async_runtime::spawn(async move {
                let state = app.state::<AppState>();
                let response = match partners::media::serve(&state, &path).await {
                    Some((bytes, kind)) => tauri::http::Response::builder().header("Content-Type", kind).header("Cache-Control", "max-age=86400, immutable").body(bytes),
                    None => tauri::http::Response::builder().status(404).body(Vec::new()),
                };
                responder.respond(response.expect("static response is valid"));
            });
        })
        // Minecraft news pictures (mcnews.rs): Mojang's, fetched once by the launcher and kept on disk for offline.
        .register_asynchronous_uri_scheme_protocol(mcnews::IMAGE_SCHEME, |ctx, request, responder| {
            let app = ctx.app_handle().clone();
            let path = request.uri().path().to_owned();
            tauri::async_runtime::spawn(async move {
                let state = app.state::<AppState>();
                let response = match mcnews::serve_image(&state, &path).await {
                    Some((bytes, kind)) => tauri::http::Response::builder().header("Content-Type", kind).header("Cache-Control", "max-age=86400").body(bytes),
                    None => tauri::http::Response::builder().status(404).body(Vec::new()),
                };
                responder.respond(response.expect("static response is valid"));
            });
        })
        .setup(move |app| {
            // Where the start-up's native part goes, as one log line (startup::setup_done).
            let (setup_began, steps) = (startup::since_start_ms(), timing::Steps::new());
            // Home's season loops are installed beside the app (season.rs).
            if let Ok(resources) = tauri::Manager::path(app).resource_dir() {
                // The Old UI title background's wallpapers are installed beside the app too (wallpaper.rs).
                wallpaper::set_resource_dir(resources.clone());
                season::set_resource_dir(resources);
            }
            let root = data::app_data_root(app.handle());
            std::fs::create_dir_all(&root)?;
            steps.step("data folder");
            jobs::clean_partials(&root);
            steps.step("partial downloads");
            // A database copy an import left behind when Flint stopped mid-read (import/adapters/mod.rs `DbCopy`).
            import::sweep_leftovers(&root);
            steps.step("import leftovers");
            // "Open at login" set by an earlier Flint: its path put in quotes, keeping the player's choice (loginitem.rs).
            // Not from isolated QA runs, which leave the computer's settings alone.
            #[cfg(windows)]
            if !isolated {
                loginitem::migrate_at_start(&app.package_info().name);
            }
            gamesettings::clean_interrupted_writes(&root);
            steps.step("sweeps");
            // Started by opening a .flintpack: the window picks it up once it is ready.
            app.manage(flintpack::Opened::default());
            if let Some(path) = flintpack::pack_in_args(std::env::args()) {
                flintpack::open(app.handle(), path);
            }
            // QA tooling (test identity, staging data) exists only in debug and measurement builds.
            let qa = (cfg!(debug_assertions) || cfg!(feature = "perf")) && isolated && std::env::var("FLINT_QA").is_ok_and(|v| v == "1");
            // End-to-end checks (QA builds, isolated data): the window never shows (nor takes focus) while someone uses the
            // computer, and a profile can be launched as Play does without clicking it.
            let qa_hidden = qa && std::env::var("FLINT_QA_HIDDEN").is_ok_and(|v| v == "1");
            if qa {
                if qa_hidden {
                    if let Some(window) = tauri::Manager::get_webview_window(app, "main") {
                        let _ = window.hide();
                    }
                }
                // A server joined from the Servers page, as one-click Play does it (servers/mod.rs).
                if let Ok(spec) = std::env::var("FLINT_QA_JOIN") {
                    let handle = app.handle().clone();
                    tauri::async_runtime::spawn(async move {
                        tokio::time::sleep(std::time::Duration::from_secs(4)).await;
                        let state = tauri::Manager::state::<AppState>(&handle);
                        if let Err(error) = servers::qa_join(&handle, &state, &spec).await {
                            eprintln!("[flint] QA join {spec} failed: {error}");
                        }
                    });
                }
                if let Ok(profile) = std::env::var("FLINT_QA_LAUNCH") {
                    let handle = app.handle().clone();
                    tauri::async_runtime::spawn(async move {
                        tokio::time::sleep(std::time::Duration::from_secs(4)).await;
                        let state = tauri::Manager::state::<AppState>(&handle);
                        if let Err(error) = game::qa_launch(&handle, &state, &profile).await {
                            eprintln!("[flint] QA launch of {profile} failed: {error}");
                        }
                    });
                }
            }
            // Endpoint and test overrides by environment: development builds, and measurement builds with isolated data.
            // Never a release build, isolated data or not (channel.rs).
            let env_overrides = crate::channel::isolated_overrides_allowed(isolated);
            let force_onboarding = env_overrides
                && (std::env::args().any(|a| a == "--onboarding") || std::env::var("FLINT_ONBOARDING").is_ok_and(|v| v == "1"));
            steps.step("qa");
            let (http, stream_http) = build_clients();
            // The Flint Store; development and isolated measurement builds may point at another one (FLINT_STORE_URL).
            let store_endpoints = store::Endpoints::from_env(env_overrides);
            // Friends (social.rs): Flint's Supabase project as the build names it; development builds may name another. Its
            // live socket and writes go through the same Store (social/live.rs).
            let social_endpoints = social::Endpoints::from_build(env_overrides);
            // Flint's own APIs send keys in custom headers: their requests are never redirected to another origin (core.rs).
            core::guard_api_redirects(store_endpoints.api("/api/"));
            if let Some(endpoints) = &social_endpoints {
                core::guard_api_redirects(endpoints.project.clone());
            }
            if let Some(gateway) = data::gateway_url().and_then(|g| reqwest::Url::parse(&g).ok()) {
                core::guard_api_redirects(gateway);
            }
            let social = social::Social::new(http.clone(), social_endpoints).with_store(store_endpoints.clone());
            // Settings → Storage → "Installs at once", read now (it applies from the next start).
            let install_slots = storage::install_slots(&core::read_json_opt(&root.join("settings.json")).unwrap_or_default());
            app.manage(AppState {
                http,
                stream_http,
                paths: Paths::new(root),
                qa,
                force_onboarding,
                // Isolated QA data and debug builds get their own items, so a rebuilt development
                // binary never changes who may read the installed app's saved sign-in.
                keyring_service: if isolated {
                    "com.flintclient.desktop.test".into()
                } else if cfg!(debug_assertions) {
                    "com.flintclient.desktop.dev".into()
                } else {
                    crate::channel::KEYRING_SERVICE.into()
                },
                file_lock: tokio::sync::Mutex::new(()),
                sign_in_cancel: Mutex::new(None),
                minecraft_tokens: Mutex::new(HashMap::new()),
                token_refresh: Default::default(),
                // macOS asks per Keychain item (and again after every update of an ad-hoc signed app): one vault item
                // keeps that to one question per run. Windows and Linux keep one item per secret.
                credentials: if cfg!(target_os = "macos") {
                    Box::new(vault::Vault::new(auth::SystemKeychain)) as Box<dyn auth::CredentialStore>
                } else {
                    Box::new(auth::SystemKeychain)
                },
                refresh_tokens: Mutex::new(HashMap::new()),
                keychain_blocked: Mutex::new(Default::default()),
                gateway_session: Mutex::new(None),
                profile_states: Mutex::new(HashMap::new()),
                install_cancel: Mutex::new(HashMap::new()),
                running: Mutex::new(HashMap::new()),
                ai_cancel: Mutex::new(HashMap::new()),
                modrinth: modrinth::Modrinth::new(qa || cfg!(debug_assertions)),
                // CurseForge through Flint's Store proxy; development and isolated builds may name another (FLINT_CURSEFORGE_URL).
                curseforge: curseforge::CurseForge::from_env(env_overrides),
                jobs: jobs::Jobs::with_slots(install_slots),
                game_link: Default::default(),
                store: store::StoreState::new(store_endpoints),
                social,
            });
            steps.step("state");
            // Profile folders take their profiles' names ("Daemon-26.2") before anything opens one.
            profilefolder::settle_all(&app.state::<AppState>());
            steps.step("profile folders");
            // Discord Rich Presence: dormant until a game runs (and the setting is on).
            let (settings, root) = {
                let state = app.state::<AppState>();
                (data::load_settings(&state), state.paths.root.clone())
            };
            let emitter = app.handle().clone();
            let presence = discord::Presence::start(&root, &settings, move |status| {
                let _ = emitter.emit("discord-status", status);
            });
            app.manage(presence);
            steps.step("discord");
            // Settings → Appearance → App icon: the chosen icon on the window before it shows (and back on the shortcuts).
            appicon::apply_at_start(app.handle(), &settings, isolated);
            // Home's sponsored card (showcase/): Flint Admin's launcher slides, kept for this run only.
            app.manage(showcase::ShowcaseState::default());
            let selftest = (cfg!(debug_assertions) || cfg!(feature = "perf")) && isolated && std::env::var_os("FLINT_SELFTEST").is_some();
            startup::prepare_window(app.handle(), selftest);
            // The window takes a size that fits its screen, then shows (a hidden QA window stays hidden); its interface zooms
            // with it (windowfit.rs).
            if let (false, Some(window)) = (selftest, app.get_webview_window("main")) {
                windowfit::start(window, !qa_hidden);
            }
            steps.step("window");
            if !selftest {
                game::prepare_first_play(app.handle());
                // Friends keeps in sync in the background (only while an account is signed in).
                social::start(app.handle());
                // Minecraft news and patch notes: read shortly after start, then every 30 minutes (mcnews.rs).
                mcnews::start(app.handle());
            }
            steps.step("background work");
            startup::setup_done(&steps, setup_began);
            #[cfg(any(debug_assertions, feature = "perf"))]
            if let (Ok(spec), true) = (std::env::var("FLINT_SELFTEST"), isolated) {
                selftest::run(app.handle().clone(), spec);
            }
            Ok(())
        })
        .invoke_handler(tauri::generate_handler![
            auth::auth_sign_in,
            auth::auth_cancel,
            auth::auth_open_again,
            auth::auth_qa_account,
            auth::accounts_list,
            auth::accounts_set_active,
            auth::accounts_refresh,
            auth::auth_status,
            auth::accounts_remove,
            auth::accounts_add_offline,
            discord::discord_status,
            data::settings_get,
            data::settings_set,
            data::onboarding_get,
            data::onboarding_set,
            data::app_info,
            data::perf_write,
            startup::app_started,
            game::perf_emit_load,
            data::open_external,
            data::reveal_folder,
            data::launch_at_login_get,
            data::launch_at_login_set,
            loginitem::login_item_machine_entry,
            loginitem::login_item_machine_entry_remove,
            storage::storage_overview,
            storage::storage_plan,
            storage::storage_clean,
            troubleshoot::error_history,
            troubleshoot::error_history_clear,
            troubleshoot::environment_info,
            troubleshoot::diagnostics_export,
            troubleshoot::diagnostics_reveal,
            data::profiles_list,
            data::profiles_create,
            data::profiles_rename,
            data::profiles_set_memory,
            data::profiles_set_flint_in_game,
            profileicon::profiles_set_icon,
            profileicon::profiles_choose_icon_picture,
            profileicon::profiles_icon_picture,
            profileicon::profiles_set_pinned,
            profileicon::profile_icon_textures,
            data::profiles_select,
            data::profiles_inspect,
            data::profiles_duplicate,
            data::profiles_delete,
            data::system_info,
            data::diagnostics_text,
            game::java_args_check,
            javaplan::java_overview,
            javaplan::java_args_review,
            data::java_validate,
            data::version_catalog,
            data::skin_texture,
            data::offline_skin,
            data::news_feed,
            mcnews::mc_news,
            mcnews::mc_patch_notes,
            mcnews::mc_patch_note,
            quickplay::quick_play_recent,
            quickplay::quick_play_launch,
            season::season_get,
            season::season_refresh,
            season::season_media_base,
            selfupdate::update_fallback_download,
            selfupdate::update_fallback_install,
            data::session_summary,
            game::profile_check,
            game::profile_install,
            loader::profile_loader_versions,
            loader::profile_set_loader,
            repair::profile_repair,
            repair::profile_repair_undo,
            game::profile_cancel,
            game::profile_states,
            game::profile_launch,
            game::profile_stop,
            modrinth::library_search,
            modrinth::library_project,
            modrinth::library_versions,
            modrinth::library_tags,
            modrinth::library_status,
            curseforge::curseforge_search,
            curseforge::curseforge_categories,
            curseforge::curseforge_changelog,
            curseforge::curseforge_status,
            jobs::jobs_list,
            jobs::job_cancel,
            jobs::job_dismiss,
            jobs::jobs_clear_finished,
            content::content_plan,
            content::mods_resolve,
            content::mods_install,
            content::content_install,
            content::content_list,
            content::content_identify,
            custommods::content_add_files,
            custommods::content_pick_mod_files,
            content::content_set_enabled,
            content::content_remove,
            content::enhanced_rendering,
            content::set_enhanced_rendering,
            content::packfeatures::pack_features,
            content::packfeatures::set_pack_features,
            content::content_reveal,
            content::content_rollback,
            content::updates::content_updates,
            content::updates::content_update,
            content::updates::content_pin,
            content::profile_worlds,
            content::profile_files,
            content::profile_logs,
            content::profile_log_read,
            logshare::profile_log_share,
            logshare::profile_log_save,
            appicon::app_icon_set,
            appicon::app_icon_taskbar,
            appicon::app_icon_look,
            screenshots::profile_screenshots,
            screenshots::profile_screenshot_picture,
            screenshots::profile_screenshot_open,
            screenshots::other_screenshots,
            screenshots::other_screenshot_picture,
            screenshots::other_screenshot_open,
            screenshots::other_screenshot_copy,
            playstats::play_sessions,
            modpack::modpack_install,
            flintpack::flintpack_scan,
            flintpack::flintpack_pick_save,
            flintpack::flintpack_pick_open,
            flintpack::flintpack_export,
            flintpack::flintpack_inspect,
            flintpack::flintpack_import,
            flintpack::flintpack_reveal,
            flintpack::flintpack_take_opened,
            import::import_launchers,
            import::import_profiles,
            import::import_pick_folder,
            import::import_preview,
            import::import_start,
            import::import_progress,
            skins::skin_profile,
            skins::skin_upload,
            skins::skin_reset,
            skins::cape_set,
            skin_library::skin_library_list,
            skin_library::skin_library_add,
            skin_library::skin_library_upload,
            skin_library::skin_library_remove,
            skin_library::skin_library_png,
            skin_library::skin_library_apply,
            ai::ai_suggest,
            ai::ai_cancel,
            ai::ai_status,
            ai::ai_quota,
            netprobe::server_ping,
            partners::partners_feed,
            partners::partners_favorites,
            partners::partners_set_favorite,
            partners::play::partners_play_preview,
            partners::play::partners_play,
            partners::play::partners_check_server,
            servers::servers_list,
            servers::servers_status,
            servers::servers_favorite,
            servers::servers_add,
            servers::servers_remove,
            servers::servers_play_plan,
            servers::servers_play,
            store::servers::servers_community,
            store::servers::servers_rate,
            store::servers::servers_report,
            showcase::showcase_slides,
            showcase::showcase_image,
            showcase::showcase_open,
            gamesettings::autosync::auto_sync_set_enabled,
            gamesettings::autosync::auto_sync_status,
            gamesettings::autosync::auto_sync_dismiss,
            gamesettings::autosync::auto_sync_overview,
            gamesettings::autosync::auto_sync_set_switch,
            gamesettings::autosync::auto_sync_set_excluded,
            gamesettings::autosync::auto_sync_open_backups,
            store::store_info,
            store::referral::store_supported_creator,
            store::referral::store_support_creator,
            store::referral::store_forget_supported_creator,
            store::store_inventory,
            store::store_sign_in,
            store::store_sign_out,
            store::store_changes,
            store::store_equip,
            capemods::cape_mod_conflicts,
            store::store_asset,
            store::store_set_emotes,
            store::store_model_file,
            store::anim::store_cape_strip,
            store::shop::store_shop,
            store::shop::store_shop_asset,
            store::shop::store_shop_strip,
            store::store_wallet,
            store::storefront::store_catalog,
            store::storefront::store_home,
            store::storefront::store_creators,
            store::storefront::store_creator,
            store::storefront::store_art,
            store::storefront::store_buy,
            store::storefront::store_gift_link,
            store::store_orders,
            store::badges::badge_list,
            store::badges::badge_set,
            store::store_approve_link,
            gamelink::game_link_answer,
            store::community::store_connections,
            store::community::store_discord_link_start,
            store::community::store_discord_link_reopen,
            store::community::store_discord_link_attempt,
            store::community::store_discord_unlink,
            store::community::store_rewards,
            store::community::store_rewards_recheck,
            store::community::store_community_catalog,
            store::community::store_reward_asset,
            store::community::store_reward_strip,
            store::community::store_open_discord_invite,
            store::creator_link::store_creator_link,
            social::social_snapshot,
            social::social_focus,
            social::social_typing,
            social::social_refresh,
            social::social_settings,
            social::social_search,
            social::social_request,
            social::social_respond,
            social::social_cancel,
            social::social_remove,
            social::social_pin,
            social::social_send,
            social::social_history,
            social::social_read,
            social::attachments::social_attach_check,
            social::attachments::social_attach_pick,
            social::attachments::social_attach_send,
            social::attachments::social_attach_cancel,
            social::attachments::social_attach_available,
            social::attachments::social_attachment_bytes,
            social::attachments::social_attachment_save,
            social::groups::social_groups_refresh,
            social::groups::social_group_create,
            social::groups::social_group_update,
            social::groups::social_group_add,
            social::groups::social_group_remove,
            social::groups::social_group_role,
            social::groups::social_group_leave,
            social::groups::social_group_mute,
            social::groups::social_group_history,
            social::groups::social_group_send,
            social::groups::social_group_attach_send,
            social::groups::social_group_read,
            social::groups::social_group_message_delete,
            social::groups::social_invites,
            social::groups::social_invite_claim,
            social::groups::social_invite_redeem,
            invite::invite_send,
            invite::invite_join,
        ])
        .build(context)
        .expect("Flint Client failed to start")
        .run(|app, event| {
            // Games keep running after Flint quits; a headless keeper keeps their Discord presence.
            if let tauri::RunEvent::Exit = event {
                if let Some(presence) = app.try_state::<discord::Presence>() {
                    presence.hand_off();
                }
            }
            // macOS: the red close button (and Cmd+W) hides the window and Flint stays in the Dock, like other Mac apps;
            // a click on the Dock icon brings it back. Cmd+Q quits as before (it never asks the window to close).
            #[cfg(target_os = "macos")]
            match &event {
                tauri::RunEvent::WindowEvent { label, event: tauri::WindowEvent::CloseRequested { api, .. }, .. } if label == "main" => {
                    if app.get_webview_window("main").is_some_and(|window| window.hide().is_ok()) {
                        api.prevent_close();
                    }
                }
                tauri::RunEvent::Reopen { .. } => gamewindow::bring_back(app),
                _ => {}
            }
            // macOS hands a double-clicked .flintpack to the running app instead of starting it again.
            #[cfg(target_os = "macos")]
            if let tauri::RunEvent::Opened { urls } = &event {
                let paths = urls.iter().filter_map(|u| u.to_file_path().ok()).map(|p| p.display().to_string());
                if let Some(path) = flintpack::pack_in_args(std::iter::once(String::new()).chain(paths)) {
                    flintpack::open(app, path);
                }
            }
        });
}

/// `flint-app --flint-discord-keeper …`: runs the Rich Presence keeper instead of the app.
pub fn run_discord_keeper() -> bool {
    discord::run_keeper_if_requested()
}

#[cfg(test)]
mod tests {
    use serde_json::Value;

    fn directives(csp: &str) -> Vec<(String, Vec<String>)> {
        csp.split(';')
            .map(str::trim)
            .filter(|d| !d.is_empty())
            .map(|d| {
                let mut words = d.split_whitespace().map(str::to_owned);
                (words.next().unwrap(), words.collect())
            })
            .collect()
    }

    /// The window's content security policy: scripts only from the app itself (no inline or eval'd code),
    /// network access only to the app's own IPC and its own season media scheme, and no plugins, `<base>` or form posts at all. Markdown from
    /// Modrinth is sanitized before it's shown; this is the layer behind that.
    #[test]
    fn the_content_security_policy_stays_strict() {
        let config: Value = serde_json::from_str(include_str!("../tauri.conf.json")).unwrap();
        for key in ["csp", "devCsp"] {
            let csp = config["app"]["security"][key].as_str().unwrap_or_else(|| panic!("{key} is set"));
            let list = directives(csp);
            let get = |name: &str| list.iter().find(|(n, _)| n == name).map(|(_, v)| v.clone());
            assert_eq!(get("default-src"), Some(vec!["'self'".to_owned()]), "{key}");
            assert!(get("script-src").is_none_or(|v| v == ["'self'"]), "{key}: scripts come from the app only");
            assert!(!csp.contains("unsafe-eval") && !csp.contains("wasm-unsafe-eval"), "{key}");
            let connect = get("connect-src").unwrap();
            // flint-media is Flint's own read-only scheme for the season loop (Linux fetches it into a blob: URL).
            assert!(
                connect.iter().all(|s| s == "'self'" || s == "ipc:" || s == "http://ipc.localhost" || s == "ws://localhost:1421" || s == "flint-media:" || s == "http://flint-media.localhost"),
                "{key}: {connect:?}"
            );
            for (name, value) in [("object-src", "'none'"), ("base-uri", "'none'"), ("form-action", "'none'")] {
                assert_eq!(get(name), Some(vec![value.to_owned()]), "{key}: {name}");
            }
        }
    }

    /// The window may only minimize, maximize, close, drag, update and restart; no shell, file system or
    /// opener access is granted to the interface (Flint's own commands check every path and link).
    #[test]
    fn the_window_gets_no_shell_file_or_opener_permissions() {
        let capability: Value = serde_json::from_str(include_str!("../capabilities/default.json")).unwrap();
        assert_eq!(capability["windows"], serde_json::json!(["main"]));
        assert!(capability.get("remote").is_none(), "no remote origin may call Flint");
        for permission in capability["permissions"].as_array().unwrap() {
            let name = permission.as_str().or_else(|| permission["identifier"].as_str()).unwrap();
            assert!(!["shell:", "fs:", "opener:", "http:"].iter().any(|p| name.starts_with(p)), "{name}");
        }
    }
}
