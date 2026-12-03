//! Persistent settings stored as JSON in the platform config directory.

use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};
use std::path::PathBuf;
use std::sync::RwLock;

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct Options {
    /// Closing the window hides it to the tray instead of quitting.
    pub hide_to_tray: bool,
    /// Start hidden in the tray.
    pub start_minimized: bool,
    /// Present a desktop Chrome user agent (helps Google sign-in).
    pub override_user_agent: bool,
    /// Hide the menus in the title bar (press Alt to show them).
    pub hide_menu: bool,
    /// Turn off the effects that redraw all the time (visualizers, spinning
    /// records) without changing their own settings.
    pub low_resource: bool,
}

impl Default for Options {
    fn default() -> Self {
        Self {
            hide_to_tray: true,
            start_minimized: false,
            // Off everywhere. YouTube Music accepts each webview as-is, and on
            // WebKitGTK a Chrome user agent makes YouTube serve a player that
            // never starts (play does nothing). Turn it on from Options only
            // if Google sign-in refuses the webview.
            override_user_agent: false,
            hide_menu: false,
            low_resource: false,
        }
    }
}

/// Last window size and position, in logical pixels.
#[derive(Debug, Clone, Copy, Serialize, Deserialize)]
pub struct Geometry {
    pub x: f64,
    pub y: f64,
    pub width: f64,
    pub height: f64,
    pub maximized: bool,
}

/// Where the on-screen lyrics sit, in logical pixels.
#[derive(Debug, Clone, Copy, PartialEq, Serialize, Deserialize)]
pub struct Rect {
    pub x: f64,
    pub y: f64,
    pub width: f64,
    pub height: f64,
}

/// Where one part of the on-screen lyrics sits on the screen, as fractions
/// (0 to 1) of the screen's work area, turned by `rot` degrees about its
/// middle.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct LayoutBox {
    pub x: f64,
    pub y: f64,
    pub w: f64,
    pub h: f64,
    #[serde(default, skip_serializing_if = "is_zero")]
    pub rot: f64,
    /// Visualizer bars grow from the other side; the progress bar fills
    /// from the other end.
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub flip: bool,
    /// Text size, as a multiple of what fits the box (lyrics, title, artist).
    #[serde(default = "one", skip_serializing_if = "is_one")]
    pub size: f64,
    /// Text stays on one line, cut short with "…" (lyrics, title, artist).
    /// Off by default: long text carries on onto the next line.
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub nowrap: bool,
    /// Text alignment for the lyrics and title: "left", "center", "right".
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub align: Option<String>,
}

/// How the on-screen visualizer looks.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct VizSettings {
    /// "bars", "mirror", "wave", "circle" or "dots".
    pub style: String,
    /// "white", "accent", "cover" (the album cover's colour), "rainbow" or
    /// a "#rrggbb" colour.
    pub color: String,
    /// Number of bars (or points), 8 to 96.
    pub bars: u32,
    /// Level multiplier, 0.3 to 3.
    pub sensitivity: f64,
    /// 0.05 to 1.
    pub opacity: f64,
    /// How slowly bars fall back, 0 (instant) to 0.95.
    pub smoothing: f64,
}

impl Default for VizSettings {
    fn default() -> Self {
        Self { style: "bars".into(), color: "white".into(), bars: 32, sensitivity: 1.0, opacity: 0.35, smoothing: 0.6 }
    }
}

impl VizSettings {
    /// Keep values from the settings page in range.
    pub fn clean(mut self) -> Self {
        if !["bars", "mirror", "wave", "circle", "dots"].contains(&self.style.as_str()) {
            self.style = "bars".into();
        }
        if !valid_color(&self.color, true) {
            self.color = "white".into();
        }
        self.bars = self.bars.clamp(8, 96);
        self.sensitivity = if self.sensitivity.is_finite() { self.sensitivity.clamp(0.3, 3.0) } else { 1.0 };
        self.opacity = if self.opacity.is_finite() { self.opacity.clamp(0.05, 1.0) } else { 0.35 };
        self.smoothing = if self.smoothing.is_finite() { self.smoothing.clamp(0.0, 0.95) } else { 0.6 };
        self
    }
}

/// "white", "accent", "cover", a "#rrggbb" colour, or (where allowed)
/// "rainbow".
fn valid_color(c: &str, rainbow: bool) -> bool {
    let hex = c.len() == 7 && c.starts_with('#') && c[1..].chars().all(|ch| ch.is_ascii_hexdigit());
    hex || ["white", "accent", "cover"].contains(&c) || (rainbow && c == "rainbow")
}

/// Colours of the on-screen lyrics' text and progress bar.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct PartColors {
    pub lyrics: String,
    pub next: String,
    pub title: String,
    pub artist: String,
    pub progress: String,
}

impl Default for PartColors {
    fn default() -> Self {
        Self { lyrics: "white".into(), next: "white".into(), title: "white".into(), artist: "white".into(), progress: "white".into() }
    }
}

impl PartColors {
    pub fn clean(mut self) -> Self {
        for c in [&mut self.lyrics, &mut self.next, &mut self.title, &mut self.artist, &mut self.progress] {
            if !valid_color(c, false) {
                *c = "white".into();
            }
        }
        self
    }
}

/// How see-through each part of the on-screen lyrics is (1 = solid). The
/// visualizer has its own, in `VizSettings`.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct PartOpacity {
    pub cover: f64,
    pub title: f64,
    pub artist: f64,
    pub lyrics: f64,
    pub next: f64,
    pub progress: f64,
}

impl Default for PartOpacity {
    fn default() -> Self {
        Self { cover: 1.0, title: 1.0, artist: 1.0, lyrics: 1.0, next: 1.0, progress: 1.0 }
    }
}

impl PartOpacity {
    /// 5% to 100%; anything else back to solid.
    pub fn clean(mut self) -> Self {
        for v in [&mut self.cover, &mut self.title, &mut self.artist, &mut self.lyrics, &mut self.next, &mut self.progress] {
            *v = if v.is_finite() { v.clamp(0.05, 1.0) } else { 1.0 };
        }
        self
    }
}

fn one() -> f64 {
    1.0
}

fn is_one(v: &f64) -> bool {
    *v == 1.0
}

fn is_zero(v: &f64) -> bool {
    *v == 0.0
}

/// The on-screen lyrics (desktop overlay).
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct OverlaySettings {
    /// Clicks go through to whatever is underneath. Off: it can be dragged,
    /// resized and has its own buttons.
    pub click_through: bool,
    /// Hide while TabDash has this screen switched off.
    pub hide_when_screen_off: bool,
    pub show_cover: bool,
    /// The cover is drawn as a record spinning on a turntable.
    pub record_cover: bool,
    /// It was showing when last left, so it opens again at the next start.
    pub open: bool,
    /// System-wide shortcut that shows and hides it; empty for none.
    pub shortcut: String,
    /// Name of the screen to show on; None picks it automatically.
    pub monitor: Option<String>,
    pub show_title: bool,
    /// The artist, as its own part. Settings from before it was split from
    /// the title have none; it then follows `show_title`.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub show_artist: Option<bool>,
    /// The current lyric line (the next line has its own switch).
    pub show_lyrics: bool,
    pub show_next: bool,
    pub show_progress: bool,
    pub show_visualizer: bool,
    /// Last preset picked ("bottom", "top-left", ...); cleared by dragging.
    pub preset: Option<String>,
    /// "left", "center" or "right", from where it sits on the screen.
    pub align: String,
    /// Where the automatic layout sits (logical screen pixels); None until
    /// it's moved or a preset is picked.
    pub rect: Option<Rect>,
    /// Parts placed by hand in edit mode ("cover", "title", "lyrics",
    /// "progress", "visualizer"); None uses the automatic layout.
    pub layout: Option<std::collections::BTreeMap<String, LayoutBox>>,
    /// The layout is in screen fractions. Layouts saved before the overlay
    /// covered the whole screen were fractions of its old, smaller window;
    /// those settings have no such field, so it reads as false for them.
    #[serde(default)]
    pub screen_layout: bool,
    /// The layout is in fractions of the whole screen. Before the overlay
    /// covered the taskbar's strip too, it was fractions of the work area;
    /// those settings have no such field, so it reads as false for them.
    #[serde(default)]
    pub monitor_layout: bool,
    pub viz: VizSettings,
    pub colors: PartColors,
    pub opacity: PartOpacity,
    /// Saved setups. The active one follows the settings above: they're
    /// written back into it when another is picked.
    pub profiles: Vec<OverlayProfile>,
    /// Name of the active profile.
    pub profile: Option<String>,
    /// System-wide shortcut that switches to the next profile; empty for none.
    pub cycle_shortcut: String,
}

/// A saved setup of the on-screen display.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct OverlayProfile {
    pub name: String,
    /// The overlay settings that make up the look, by their config names.
    pub look: Map<String, Value>,
}

/// Settings that belong to the app, not to a profile.
const NOT_IN_A_PROFILE: [&str; 6] = ["open", "shortcut", "cycleShortcut", "profiles", "profile", "hideWhenScreenOff"];
const MAX_PROFILES: usize = 20;

/// Profiles that come with the app (name and the settings they change from the
/// defaults). They can be edited and reset, not renamed or deleted.
static PRESETS: std::sync::LazyLock<Vec<OverlayProfile>> =
    std::sync::LazyLock::new(|| serde_json::from_str(include_str!("../presets.json")).expect("presets.json"));

pub fn is_preset(name: &str) -> bool {
    PRESETS.iter().any(|p| p.name == name)
}

/// A preset's whole look. It says nothing about which screen to use, so
/// picking or resetting it leaves that as it is.
fn preset_look(name: &str) -> Option<Map<String, Value>> {
    let preset = PRESETS.iter().find(|p| p.name == name)?;
    let mut look = OverlaySettings::default().look();
    look.remove("monitor");
    look.remove("rect");
    look.extend(preset.look.clone());
    Some(look)
}

impl OverlaySettings {
    fn look(&self) -> Map<String, Value> {
        let mut map = match serde_json::to_value(self) {
            Ok(Value::Object(m)) => m,
            _ => Map::new(),
        };
        map.retain(|k, _| !NOT_IN_A_PROFILE.contains(&k.as_str()));
        map
    }

    fn apply_look(&mut self, look: &Map<String, Value>) -> bool {
        let Ok(Value::Object(mut map)) = serde_json::to_value(&*self) else { return false };
        // Drop the current look first: unset values are left out when saved,
        // and mustn't be inherited from the profile being left.
        // The screen and spot stay unless the look names them.
        map.retain(|k, _| NOT_IN_A_PROFILE.contains(&k.as_str()) || k == "monitor" || k == "rect");
        map.extend(look.iter().filter(|(k, _)| !NOT_IN_A_PROFILE.contains(&k.as_str())).map(|(k, v)| (k.clone(), v.clone())));
        match serde_json::from_value(Value::Object(map)) {
            Ok(next) => {
                *self = next;
                true
            }
            Err(e) => {
                log::warn!("overlay profile can't be read: {e}");
                false
            }
        }
    }

    fn position_of(&self, name: &str) -> Option<usize> {
        self.profiles.iter().position(|p| p.name == name)
    }

    /// Write the current look into the active profile.
    fn keep_active(&mut self) {
        let Some(i) = self.profile.as_deref().and_then(|n| self.position_of(n)) else { return };
        self.profiles[i].look = self.look();
    }

    /// A usable, unused profile name; `except` is the one being renamed.
    fn new_name(&self, name: &str, except: Option<&str>) -> Result<String, String> {
        let name = name.trim();
        if name.is_empty() {
            return Err("Give the profile a name.".into());
        }
        if name.chars().count() > 40 {
            return Err("Keep the name under 40 characters.".into());
        }
        let lower = name.to_lowercase();
        if self.profiles.iter().any(|p| Some(p.name.as_str()) != except && p.name.to_lowercase() == lower) {
            return Err("There's already a profile with that name.".into());
        }
        Ok(name.to_string())
    }

    /// Add any preset that's missing. A setup made without profiles is saved
    /// first, so picking a preset can't lose it. Returns whether it changed.
    pub fn add_presets(&mut self) -> bool {
        let missing: Vec<&str> = PRESETS
            .iter()
            .map(|p| p.name.as_str())
            .filter(|n| !self.profiles.iter().any(|p| p.name.eq_ignore_ascii_case(n)))
            .collect();
        if missing.is_empty() {
            return false;
        }
        if self.profiles.is_empty() {
            let mut look = self.look();
            let mut usual = OverlaySettings::default().look();
            for map in [&mut look, &mut usual] {
                map.remove("monitor");
                map.remove("rect");
            }
            if look != usual {
                let _ = self.add_profile("My setup");
            }
        }
        for name in missing {
            if let Some(look) = preset_look(name) {
                self.profiles.push(OverlayProfile { name: name.to_string(), look });
            }
        }
        true
    }

    /// Put the active preset back the way it came.
    pub fn reset_profile(&mut self) -> Result<(), String> {
        let name = self.profile.clone().ok_or("Pick a preset to reset.")?;
        let look = preset_look(&name).ok_or("Only the built-in presets can be reset.")?;
        let i = self.position_of(&name).ok_or("Pick a preset to reset.")?;
        if !self.apply_look(&look) {
            return Err("That preset can't be read.".into());
        }
        self.profiles[i].look = self.look();
        Ok(())
    }

    /// Save the current look as a new profile and make it the active one.
    pub fn add_profile(&mut self, name: &str) -> Result<(), String> {
        let name = self.new_name(name, None)?;
        if self.profiles.len() >= MAX_PROFILES {
            return Err(format!("That's the limit of {MAX_PROFILES} profiles."));
        }
        self.keep_active();
        let look = self.look();
        self.profiles.push(OverlayProfile { name: name.clone(), look });
        self.profile = Some(name);
        Ok(())
    }

    /// Load a profile, keeping the changes made to the one being left.
    /// Returns false when nothing changed.
    pub fn switch_profile(&mut self, name: &str) -> bool {
        if self.profile.as_deref() == Some(name) {
            return false;
        }
        let Some(i) = self.position_of(name) else { return false };
        self.keep_active();
        let look = self.profiles[i].look.clone();
        if !self.apply_look(&look) {
            return false;
        }
        self.profile = Some(name.to_string());
        true
    }

    /// The profile after the active one, wrapping round.
    pub fn next_profile(&self) -> Option<String> {
        let active = self.profile.as_deref().and_then(|n| self.position_of(n));
        let next = active.map_or(0, |i| (i + 1) % self.profiles.len());
        if active == Some(next) {
            return None;
        }
        self.profiles.get(next).map(|p| p.name.clone())
    }

    pub fn rename_profile(&mut self, name: &str) -> Result<(), String> {
        let old = self.profile.clone().ok_or("Pick a profile to rename.")?;
        if is_preset(&old) {
            return Err("Built-in presets keep their names.".into());
        }
        let name = self.new_name(name, Some(&old))?;
        let i = self.position_of(&old).ok_or("Pick a profile to rename.")?;
        self.profiles[i].name = name.clone();
        self.profile = Some(name);
        Ok(())
    }

    /// Delete the active profile. What's on screen stays as it is.
    pub fn delete_profile(&mut self) -> Result<(), String> {
        if self.profile.as_deref().is_some_and(is_preset) {
            return Err("Built-in presets can't be deleted.".into());
        }
        if let Some(active) = self.profile.take() {
            self.profiles.retain(|p| p.name != active);
        }
        Ok(())
    }
}

impl Default for OverlaySettings {
    fn default() -> Self {
        Self {
            click_through: true,
            hide_when_screen_off: true,
            show_cover: false,
            record_cover: false,
            monitor: None,
            open: false,
            shortcut: "Ctrl+Alt+O".into(),
            show_title: false,
            show_artist: None,
            show_lyrics: true,
            show_next: true,
            show_progress: false,
            show_visualizer: false,
            preset: Some("bottom".into()),
            align: "center".into(),
            rect: None,
            layout: None,
            screen_layout: true,
            monitor_layout: true,
            viz: VizSettings::default(),
            colors: PartColors::default(),
            opacity: PartOpacity::default(),
            profiles: Vec::new(),
            profile: None,
            cycle_shortcut: "Ctrl+Alt+Shift+O".into(),
        }
    }
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct Config {
    /// Bumped on every save so the page can tell which copy is newer.
    pub rev: u64,
    pub options: Options,
    pub window: Option<Geometry>,
    pub overlay: OverlaySettings,
    /// Per-plugin settings keyed by plugin id. Every entry has an
    /// `enabled` bool plus whatever options that plugin defines.
    pub plugins: Map<String, Value>,
}

pub struct ConfigStore {
    path: PathBuf,
    inner: RwLock<Config>,
}

impl ConfigStore {
    pub fn load(path: PathBuf) -> Self {
        let cfg = std::fs::read_to_string(&path)
            .ok()
            .and_then(|s| match serde_json::from_str(&s) {
                Ok(c) => Some(c),
                Err(e) => {
                    log::warn!("config at {} is invalid ({e}), using defaults", path.display());
                    None
                }
            })
            .unwrap_or_default();
        Self {
            path,
            inner: RwLock::new(cfg),
        }
    }

    pub fn get(&self) -> Config {
        self.inner.read().unwrap().clone()
    }

    pub fn update(&self, f: impl FnOnce(&mut Config)) {
        let snapshot = {
            let mut cfg = self.inner.write().unwrap();
            f(&mut cfg);
            cfg.rev += 1;
            cfg.clone()
        };
        self.save(&snapshot);
    }

    fn save(&self, cfg: &Config) {
        if let Some(dir) = self.path.parent() {
            let _ = std::fs::create_dir_all(dir);
        }
        match serde_json::to_string_pretty(cfg) {
            Ok(s) => {
                // Write then rename so a crash never leaves a half-written file.
                let tmp = self.path.with_extension("json.tmp");
                if let Err(e) = std::fs::write(&tmp, s).and_then(|_| std::fs::rename(&tmp, &self.path)) {
                    log::error!("failed to save config: {e}");
                }
            }
            Err(e) => log::error!("failed to serialize config: {e}"),
        }
    }

    /// Returns the plugin's settings object merged over its defaults.
    pub fn plugin(&self, id: &str, defaults: &Value) -> Value {
        let mut merged = defaults.clone();
        if let (Some(target), Some(Value::Object(saved))) =
            (merged.as_object_mut(), self.inner.read().unwrap().plugins.get(id))
        {
            for (k, v) in saved {
                target.insert(k.clone(), v.clone());
            }
        }
        merged
    }

    pub fn set_plugin_value(&self, id: &str, key: &str, value: Value) {
        self.update(|cfg| {
            let entry = cfg
                .plugins
                .entry(id.to_string())
                .or_insert_with(|| Value::Object(Map::new()));
            if !entry.is_object() {
                *entry = Value::Object(Map::new());
            }
            entry.as_object_mut().unwrap().insert(key.to_string(), value);
        });
    }
}

#[cfg(test)]
mod profile_tests {
    use super::*;

    #[test]
    fn chrome_user_agent_is_off_by_default() {
        // On WebKitGTK a Chrome user agent leaves the YouTube player dead.
        assert!(!Options::default().override_user_agent);
    }

    #[test]
    fn profiles_keep_their_own_look() {
        let mut s = OverlaySettings { open: true, ..Default::default() };
        s.add_profile("Desk").unwrap();
        s.hide_when_screen_off = false;
        s.add_profile("Game").unwrap();
        // Edits go to the active profile ("Game").
        s.show_cover = true;
        s.viz.style = "wave".into();
        s.show_artist = Some(true);
        assert!(s.switch_profile("Desk"));
        assert!(!s.show_cover);
        assert_eq!(s.viz.style, "bars");
        // Unset values aren't inherited from the profile left behind.
        assert_eq!(s.show_artist, None);
        // App settings aren't part of a profile.
        assert!(s.open);
        assert!(!s.hide_when_screen_off);
        assert_eq!(s.profiles.len(), 2);
        assert!(s.switch_profile("Game"));
        assert!(s.show_cover);
        assert_eq!(s.viz.style, "wave");
        assert_eq!(s.show_artist, Some(true));
    }

    #[test]
    fn cycling_wraps_and_skips_when_there_is_nowhere_to_go() {
        let mut s = OverlaySettings::default();
        assert_eq!(s.next_profile(), None);
        s.add_profile("A").unwrap();
        assert_eq!(s.next_profile(), None);
        s.add_profile("B").unwrap();
        assert_eq!(s.next_profile().as_deref(), Some("A"));
        s.switch_profile("A");
        assert_eq!(s.next_profile().as_deref(), Some("B"));
        s.delete_profile().unwrap();
        assert_eq!(s.profile, None);
        assert_eq!(s.next_profile().as_deref(), Some("B"));
    }

    #[test]
    fn profile_names_are_checked() {
        let mut s = OverlaySettings::default();
        assert!(s.add_profile("  ").is_err());
        assert!(s.add_profile(&"x".repeat(41)).is_err());
        s.add_profile(" Desk ").unwrap();
        assert_eq!(s.profile.as_deref(), Some("Desk"));
        assert!(s.add_profile("desk").is_err());
        // Changing only the capitals is a fine rename.
        s.rename_profile("DESK").unwrap();
        assert_eq!(s.profiles[0].name, "DESK");
    }

    #[test]
    fn presets_are_added_once_and_keep_an_existing_setup() {
        let mut new_user = OverlaySettings::default();
        assert!(new_user.add_presets());
        let names: Vec<_> = new_user.profiles.iter().map(|p| p.name.as_str()).collect();
        assert_eq!(names, ["Main", "Chill", "Vinyl"]);
        assert_eq!(new_user.profile, None);
        assert!(!new_user.add_presets());

        let mut customised = OverlaySettings { show_progress: true, ..Default::default() };
        assert!(customised.add_presets());
        assert_eq!(customised.profile.as_deref(), Some("My setup"));
        assert!(customised.switch_profile("Vinyl") && customised.record_cover);
        assert!(customised.switch_profile("My setup") && customised.show_progress);
    }

    #[test]
    fn a_changed_preset_can_be_reset_but_not_removed() {
        let mut s = OverlaySettings { monitor: Some("second".into()), ..Default::default() };
        s.add_presets();
        assert!(s.switch_profile("Chill"));
        // Presets don't choose a screen.
        assert_eq!(s.monitor.as_deref(), Some("second"));
        let original = s.layout.clone();
        assert!(original.is_some());
        s.layout = None;
        s.show_cover = false;
        s.reset_profile().unwrap();
        assert_eq!(s.layout, original);
        assert!(s.show_cover);
        assert_eq!(s.monitor.as_deref(), Some("second"));
        assert!(s.delete_profile().is_err());
        assert!(s.rename_profile("Other").is_err());
        s.add_profile("Mine").unwrap();
        assert!(s.reset_profile().is_err());
    }

    #[test]
    fn old_configs_load_and_profiles_survive_saving() {
        let old: OverlaySettings = serde_json::from_str(r#"{"showCover":true}"#).unwrap();
        assert!(old.profiles.is_empty() && old.show_cover);
        let mut s = old;
        s.add_profile("One").unwrap();
        let back: OverlaySettings = serde_json::from_str(&serde_json::to_string(&s).unwrap()).unwrap();
        assert_eq!(back, s);
    }
}
