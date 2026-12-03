//! Linux-only startup tweaks for WebKitGTK. Runs before the webview exists.
//! Anything the user already set in the environment wins.

/// What we learned about the machine.
#[derive(Default, Debug, PartialEq)]
pub struct Probe {
    pub wsl: bool,
    pub nvidia_proprietary: bool,
    /// A Wayland session that also has an X server (Xwayland) to fall back on.
    pub wayland_with_x: bool,
}

/// Env vars to set, given what the machine looks like. Pure, so it's testable.
pub fn plan(probe: &Probe, is_set: impl Fn(&str) -> bool) -> Vec<(&'static str, &'static str)> {
    let mut out = Vec::new();
    // The DMABUF renderer shows a blank or flickering window on WSLg and on
    // the NVIDIA proprietary driver.
    if (probe.wsl || probe.nvidia_proprietary) && !is_set("WEBKIT_DISABLE_DMABUF_RENDERER") {
        out.push(("WEBKIT_DISABLE_DMABUF_RENDERER", "1"));
    }
    // The on-screen display needs things Wayland gives no app: click-through,
    // staying on top and no taskbar entry. Through Xwayland it gets all three.
    if probe.wayland_with_x && !probe.wsl && !is_set("GDK_BACKEND") {
        out.push(("GDK_BACKEND", "x11"));
    }
    out
}

fn probe() -> Probe {
    let osrelease = std::fs::read_to_string("/proc/sys/kernel/osrelease").unwrap_or_default().to_lowercase();
    Probe {
        wsl: osrelease.contains("microsoft") || std::env::var_os("WSL_DISTRO_NAME").is_some(),
        nvidia_proprietary: std::path::Path::new("/proc/driver/nvidia/version").exists(),
        wayland_with_x: std::env::var("XDG_SESSION_TYPE").map_or(false, |t| t == "wayland")
            && std::env::var_os("WAYLAND_DISPLAY").is_some()
            && std::env::var_os("DISPLAY").is_some(),
    }
}

/// Call first thing in `run()`, before any other thread starts.
pub fn apply() {
    for (k, v) in plan(&probe(), |k| std::env::var_os(k).is_some()) {
        std::env::set_var(k, v);
    }
}

/// Is a program in one of the folders of this PATH string?
pub fn on_path_in(name: &str, path_var: &str) -> bool {
    std::env::split_paths(path_var).any(|dir| dir.join(name).is_file())
}

pub fn on_path(name: &str) -> bool {
    std::env::var("PATH").map_or(false, |p| on_path_in(name, &p))
}

/// The command that installs `xdg-utils` (it provides `xdg-open` and
/// `xdg-mime`) on this distro.
pub fn xdg_utils_hint(os_release: &str) -> String {
    let field = |key: &str| {
        os_release
            .lines()
            .find_map(|l| l.strip_prefix(key).and_then(|v| v.strip_prefix('=')))
            .map(|v| v.trim().trim_matches('"').to_lowercase())
            .unwrap_or_default()
    };
    let ids = format!("{} {}", field("ID"), field("ID_LIKE"));
    let has = |name: &str| ids.split_whitespace().any(|i| i == name);
    if has("fedora") || has("rhel") {
        "sudo dnf install xdg-utils"
    } else if has("arch") {
        "sudo pacman -S xdg-utils"
    } else if has("debian") || has("ubuntu") {
        "sudo apt install xdg-utils"
    } else if has("opensuse") || has("suse") {
        "sudo zypper install xdg-utils"
    } else {
        "install the xdg-utils package"
    }
    .to_string()
}

/// Oxide opens links and folders with `xdg-open`. Without it those clicks do
/// nothing, so say so once, with the command for this distro.
pub fn warn_missing_tools(app: &tauri::AppHandle) {
    if on_path("xdg-open") {
        return;
    }
    let os_release = std::fs::read_to_string("/etc/os-release").unwrap_or_default();
    let text = format!("Links and folders can't open because xdg-utils is missing. Run: {}", xdg_utils_hint(&os_release));
    log::warn!("{text}");
    let app = app.clone();
    std::thread::spawn(move || {
        // Wait for the page, or the toast has nowhere to show.
        std::thread::sleep(std::time::Duration::from_secs(6));
        let js = format!("window.__pear && window.__pear.toast({}, 30000);", serde_json::to_string(&text).unwrap_or_default());
        crate::window::eval(&app, &js);
    });
}

/// On Wayland an app can't register a global hotkey, so Ctrl+Alt+O never
/// fires. Say so once, and say what works instead.
pub fn warn_wayland_hotkeys(app: &tauri::AppHandle) {
    // Only when this process really is a native Wayland client. Through
    // Xwayland (the default, see `plan`) the hotkeys that Oxide uses work.
    if std::env::var("XDG_SESSION_TYPE").map_or(true, |t| t != "wayland") || std::env::var("GDK_BACKEND").map_or(false, |b| b.contains("x11")) {
        return;
    }
    let app = app.clone();
    std::thread::spawn(move || {
        std::thread::sleep(std::time::Duration::from_secs(8));
        let text = "Wayland blocks global hotkeys. Turn the on-screen display on from Options, or bind a system shortcut to: oxide --toggle-overlay";
        let js = format!("window.__pear && window.__pear.toast({}, 20000);", serde_json::to_string(text).unwrap_or_default());
        crate::window::eval(&app, &js);
    });
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn disables_dmabuf_on_wsl_and_nvidia() {
        assert_eq!(plan(&Probe { wsl: true, ..Default::default() }, |_| false).len(), 1);
        assert_eq!(plan(&Probe { nvidia_proprietary: true, ..Default::default() }, |_| false).len(), 1);
    }

    #[test]
    fn uses_x11_on_wayland_unless_told_otherwise() {
        let p = Probe { wayland_with_x: true, ..Default::default() };
        assert_eq!(plan(&p, |_| false), vec![("GDK_BACKEND", "x11")]);
        assert!(plan(&p, |k| k == "GDK_BACKEND").is_empty());
    }

    #[test]
    fn leaves_normal_machines_alone() {
        assert!(plan(&Probe::default(), |_| false).is_empty());
    }

    #[test]
    fn finds_a_program_on_a_path_string() {
        let dir = std::env::temp_dir().join(format!("oxide-path-test-{}", uuid::Uuid::new_v4().simple()));
        std::fs::create_dir_all(&dir).unwrap();
        std::fs::write(dir.join("fake-xdg-open"), b"").unwrap();
        let path = format!("/nonexistent-dir:{}", dir.display());
        assert!(on_path_in("fake-xdg-open", &path));
        assert!(!on_path_in("not-there", &path));
        assert!(!on_path_in("fake-xdg-open", ""));
        std::fs::remove_dir_all(&dir).unwrap();
    }

    #[test]
    fn xdg_utils_hint_matches_the_distro() {
        assert!(xdg_utils_hint("ID=ubuntu\nID_LIKE=debian\n").contains("apt install xdg-utils"));
        assert!(xdg_utils_hint("ID=linuxmint\nID_LIKE=\"ubuntu debian\"\n").contains("apt"));
        assert!(xdg_utils_hint("ID=fedora\n").contains("dnf install xdg-utils"));
        assert!(xdg_utils_hint("ID=manjaro\nID_LIKE=arch\n").contains("pacman -S xdg-utils"));
        assert!(xdg_utils_hint("ID=opensuse-tumbleweed\nID_LIKE=\"opensuse suse\"\n").contains("zypper"));
        assert!(xdg_utils_hint("").contains("xdg-utils package"));
    }

    #[test]
    fn respects_the_users_own_setting() {
        assert!(plan(&Probe { wsl: true, ..Default::default() }, |_| true).is_empty());
    }
}
