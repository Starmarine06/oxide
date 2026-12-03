mod audio_session;
mod bridge;
mod config;
mod library;
#[cfg(target_os = "linux")]
mod linux_env;
mod media;
mod menu;
mod overlay;
mod player;
mod plugins;
mod settings_window;
mod tray;
mod updater;
mod window;

use std::path::Path;
use std::sync::OnceLock;
use tauri::{Manager, RunEvent};
use tauri_plugin_deep_link::DeepLinkExt;

use config::ConfigStore;
use player::PlayerState;
use plugins::Registry;

/// Shared HTTP client for lyrics and the yt-dlp fetch.
pub(crate) fn http() -> &'static reqwest::Client {
    static CLIENT: OnceLock<reqwest::Client> = OnceLock::new();
    CLIENT.get_or_init(|| {
        reqwest::Client::builder()
            .user_agent(concat!("oxide/", env!("CARGO_PKG_VERSION")))
            .timeout(std::time::Duration::from_secs(60))
            .build()
            .expect("http client")
    })
}

/// Open a folder in the OS file manager.
pub(crate) fn open_path(path: &Path) {
    let program = if cfg!(target_os = "windows") {
        "explorer"
    } else if cfg!(target_os = "macos") {
        "open"
    } else {
        "xdg-open"
    };
    if let Err(e) = std::process::Command::new(program).arg(path).spawn() {
        log::error!("can't open {}: {e}", path.display());
    }
}

/// Open a web page in the default browser.
pub(crate) fn open_url(url: &str) {
    let result = if cfg!(target_os = "windows") {
        std::process::Command::new("rundll32").args(["url.dll,FileProtocolHandler", url]).spawn()
    } else if cfg!(target_os = "macos") {
        std::process::Command::new("open").arg(url).spawn()
    } else {
        std::process::Command::new("xdg-open").arg(url).spawn()
    };
    if let Err(e) = result {
        log::error!("can't open {url}: {e}");
    }
}

pub fn run() {
    #[cfg(target_os = "linux")]
    linux_env::apply();
    env_logger::Builder::from_env(env_logger::Env::default().default_filter_or("oxide_lib=info")).init();
    let quit_only = std::env::args().any(|a| a == "--quit");

    tauri::Builder::default()
        // `oxide --quit` closes the running copy (TabDash can do this on Screens off).
        .plugin(tauri_plugin_single_instance::init(|app, args, _cwd| {
            if args.iter().any(|a| a == "--quit") {
                window::save_geometry(app);
                app.exit(0);
            } else if args.iter().any(|a| a == "--toggle-overlay") {
                // For Wayland, where an app can't grab a global hotkey: bind
                // `oxide --toggle-overlay` to a key in the system settings.
                overlay::toggle(app);
            } else {
                window::show(app);
            }
        }))
        // `oxide://join/...` links. The single-instance plugin passes a link
        // opened while Oxide runs to this one, so both cases end in `on_open_url`.
        .plugin(tauri_plugin_deep_link::init())
        .plugin(tauri_plugin_notification::init())
        // Downloaded songs for the offline player (library::serve_media).
        .register_asynchronous_uri_scheme_protocol("media", |ctx, request, responder| {
            let app = ctx.app_handle().clone();
            tauri::async_runtime::spawn_blocking(move || responder.respond(library::serve_media(&app, &request)));
        })
        .plugin(tauri_plugin_dialog::init())
        .plugin(
            tauri_plugin_global_shortcut::Builder::new()
                .with_handler(plugins::shortcuts::on_shortcut)
                .build(),
        )
        .plugin(tauri_plugin_updater::Builder::new().build())
        .invoke_handler(tauri::generate_handler![
            player::player_update,
            plugins::lyrics::lyrics_get,
            plugins::lyrics::lyrics_lead_in,
            plugins::downloader::download,
            plugins::plugin_set_option,
            menu::menu_model,
            menu::menu_click,
            window::window_control,
            bridge::page_reply,
            bridge::http_get,
            plugins::window_plugins::pip_toggle,
            library::offline_library,
            overlay::overlay_levels,
            overlay::overlay_save_layout,
            overlay::overlay_save_group,
            overlay::overlay_hit_rects,
            settings_window::settings_get,
            settings_window::settings_set,
            library::go_online,
        ])
        // Tray menu clicks.
        .on_menu_event(|app, event| menu::handle(app, event.id().as_ref()))
        .setup(move |app| {
            // Nothing was running to receive `--quit`.
            if quit_only {
                app.handle().exit(0);
                return Ok(());
            }
            let handle = app.handle().clone();
            let config_path = app.path().app_config_dir()?.join("config.json");
            log::info!("config: {}", config_path.display());
            app.manage(ConfigStore::load(config_path));
            app.manage(Registry::new());
            let store = app.state::<ConfigStore>();
            let mut overlay = store.get().overlay;
            if overlay.add_presets() {
                store.update(|c| c.overlay = overlay);
            }
            app.manage(PlayerState::default());
            app.manage(media::Media::default());
            app.manage(updater::Declined::default());

            tray::create(&handle)?;
            let cfg = app.state::<ConfigStore>().get();
            window::create(&handle, window::START_URL, cfg.window, !cfg.options.start_minimized)?;
            app.state::<Registry>().start_enabled(&handle);
            overlay::restore(&handle);
            #[cfg(windows)]
            window::watch_hidden(handle.clone());
            library::check_at_startup(&handle);
            updater::start_background_checks(&handle);

            // Let the system hand `oxide://` links to this app. An installed
            // package registers it itself; the AppImage and a dev build can't.
            #[cfg(target_os = "linux")]
            {
                linux_env::warn_missing_tools(&handle);
                linux_env::warn_wayland_hotkeys(&handle);
                // Registering needs xdg-mime; without it the warning above
                // already says what to install.
                if linux_env::on_path("xdg-mime") {
                    if let Err(e) = handle.deep_link().register_all() {
                        log::warn!("can't register oxide:// links: {e}");
                    }
                }
            }
            let on_link = handle.clone();
            handle.deep_link().on_open_url(move |event| {
                for url in event.urls() {
                    plugins::music_together::join_from_url(&on_link, url.as_str());
                }
            });
            // Oxide was started by a link: wait for the page and plugins to be up.
            if let Ok(Some(urls)) = handle.deep_link().get_current() {
                let first = handle.clone();
                std::thread::spawn(move || {
                    std::thread::sleep(std::time::Duration::from_secs(5));
                    for url in urls {
                        plugins::music_together::join_from_url(&first, url.as_str());
                    }
                });
            }
            Ok(())
        })
        .build(tauri::generate_context!())
        .expect("error while building the app")
        .run(|app, event| {
            if let RunEvent::Exit = event {
                // Not there when `--quit` found nothing to close.
                if let Some(registry) = app.try_state::<Registry>() {
                    registry.stop_all(app);
                }
            }
        });
}
