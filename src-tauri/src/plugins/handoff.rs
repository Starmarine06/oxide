//! Continue between devices: pair a phone once, then either one can pick up
//! where the other left off. The messages and rules are in
//! `oxide_jam::handoff`; this does the networking and talks to the page.
//!
//! The pairing is kept in its own file, not in the settings, because the
//! settings are handed to the web page.

use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use std::io::{BufRead, BufReader};
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, SystemTime, UNIX_EPOCH};
use tauri::{AppHandle, Manager};

use super::jam::handoff::{account_description, account_plan, Found, Handoff, Now, Offer, Pair, Plan, ACCOUNT_PLAYLIST};
use super::jam::DEFAULT_RELAY;
use super::{MenuAction, Plugin};
use crate::player::PlayerState;
use crate::window;

const PAIR_PAGE: &str = "https://starmarine06.github.io/oxide/pair/#";
const ASK_EVERY_MS: u64 = 30_000;
const SAVE_EVERY_MS: u64 = 30_000;
/// How often the page looks in the account for the pairing.
const LOOK_EVERY_MS: u64 = 10 * 60 * 1000;

#[derive(Serialize, Deserialize, Default)]
struct Saved {
    link: String,
    device: String,
    #[serde(default)]
    seen: u64,
    /// The name of the device on the other end, once it has been heard.
    #[serde(default)]
    other: Option<String>,
}

/// "ask" until the user says; then "on" or "off". Kept with the settings: it
/// holds nothing secret.
fn syncing(app: &AppHandle) -> String {
    let cfg = app.state::<super::Registry>().config_by_id(&app.state(), "continue");
    cfg["sync"].as_str().unwrap_or("ask").to_string()
}

fn set_syncing(app: &AppHandle, value: &str) {
    app.state::<super::Registry>().set_option(app, "continue", "sync", json!(value));
}

struct Active {
    handoff: Handoff,
    saved: Saved,
    run: Arc<AtomicBool>,
    /// What plays after the current song, as the page last said.
    queue: Vec<String>,
    shown: Option<Offer>,
    asked_at: u64,
    saved_at: u64,
}

type Shared = Arc<Mutex<Option<Active>>>;

#[derive(Default)]
pub struct ContinueHere(Shared, Mutex<u64>);

fn now_ms() -> u64 {
    SystemTime::now().duration_since(UNIX_EPOCH).unwrap_or_default().as_millis() as u64
}

fn toast(app: &AppHandle, text: &str) {
    let js = format!("window.__pear && window.__pear.toast({});", serde_json::to_string(text).unwrap());
    window::eval(app, &js);
}

fn file(app: &AppHandle) -> Option<PathBuf> {
    app.path().app_config_dir().ok().map(|d| d.join("continue.json"))
}

fn save(app: &AppHandle, active: &mut Active) {
    active.saved.seen = active.handoff.seen;
    active.saved_at = now_ms();
    let Some(path) = file(app) else { return };
    let written = serde_json::to_vec(&active.saved).ok().map(|bytes| std::fs::write(&path, bytes));
    if let Some(Err(e)) = written {
        log::warn!("continue: can't save the pairing: {e}");
    }
}

fn post(pair: &Pair, text: String) {
    let url = format!("{}{}", pair.relay, pair.topic);
    std::thread::spawn(move || {
        let sent = reqwest::blocking::Client::builder()
            .timeout(Duration::from_secs(10))
            .build()
            .and_then(|c| c.post(url).body(text).send())
            .and_then(|r| r.error_for_status());
        if let Err(e) = sent {
            log::warn!("continue: {e}");
        }
    });
}

/// The offer card, or its absence.
fn push_offer(app: &AppHandle, offer: Option<&Offer>) {
    window::page_emit(app, "handoff", &json!({ "offer": offer }));
}

/// Show the card when what's on offer changes, not as its position ticks on.
fn refresh(app: &AppHandle, active: &mut Active, force: bool) {
    let offer = active.handoff.offer(now_ms());
    let same = match (&offer, &active.shown) {
        (Some(a), Some(b)) => a.v == b.v && (a.t - b.t).abs() < 15.0,
        (None, None) => true,
        _ => false,
    };
    if force || !same {
        push_offer(app, offer.as_ref());
        active.shown = offer;
    }
}

fn start_pairing(app: &AppHandle, shared: &Shared, saved: Saved) {
    let Some(pair) = Pair::parse(&saved.link) else { return };
    let run = Arc::new(AtomicBool::new(true));
    let handoff = Handoff::new(pair.clone(), &saved.device, "PC", saved.seen);
    if let Some(ask) = handoff.ask(now_ms()) {
        post(&pair, ask);
    }
    let old = shared.lock().unwrap().replace(Active {
        handoff,
        saved,
        run: run.clone(),
        queue: Vec::new(),
        shown: None,
        asked_at: now_ms(),
        saved_at: 0,
    });
    if let Some(old) = old {
        old.run.store(false, Ordering::SeqCst);
    }
    follow(app.clone(), shared.clone(), pair, run.clone());
    watch(app.clone(), shared.clone(), run);
}

/// Listen for the other device, starting with what it said while we were away.
fn follow(app: AppHandle, shared: Shared, pair: Pair, run: Arc<AtomicBool>) {
    std::thread::spawn(move || {
        let mut since = "12h".to_string();
        while run.load(Ordering::SeqCst) {
            let url = format!("{}{}/json?since={since}", pair.relay, pair.topic);
            // A time limit, so a connection that died quietly (the computer
            // slept) is replaced.
            let response = reqwest::blocking::Client::builder()
                .timeout(Duration::from_secs(300))
                .connect_timeout(Duration::from_secs(10))
                .build()
                .and_then(|c| c.get(&url).send())
                .and_then(|r| r.error_for_status());
            let Ok(response) = response else {
                std::thread::sleep(Duration::from_secs(15));
                continue;
            };
            for line in BufReader::new(response).lines() {
                if !run.load(Ordering::SeqCst) {
                    return;
                }
                let Ok(line) = line else { break };
                let Ok(event) = serde_json::from_str::<Value>(&line) else { continue };
                if event["event"] != "message" {
                    continue;
                }
                if let Some(id) = event["id"].as_str() {
                    since = id.to_string();
                }
                if let Some(text) = event["message"].as_str() {
                    incoming(&app, &shared, &run, text);
                }
            }
            std::thread::sleep(Duration::from_secs(2));
        }
    });
}

fn incoming(app: &AppHandle, shared: &Shared, run: &AtomicBool, text: &str) {
    let mut guard = shared.lock().unwrap();
    // Unpaired or paired again while this was on its way.
    if !run.load(Ordering::SeqCst) {
        return;
    }
    let Some(active) = guard.as_mut() else { return };
    let heard = active.handoff.incoming(text, now_ms());
    if let Some(name) = heard.paired {
        if active.saved.other.is_none() {
            toast(app, &format!("Paired with your {}.", name.to_lowercase()));
            window::page_emit(app, "handoff-paired", &Value::Null);
        }
        active.saved.other = Some(name);
        save(app, active);
    }
    if heard.pause {
        window::page_command(app, "pause", None);
        toast(app, "Carried on on your other device.");
    }
    if let Some(offer) = heard.play {
        if let Some(reply) = heard.reply {
            post(&active.handoff.pair, reply);
        }
        play(app, &offer);
    }
    if heard.unpaired {
        drop(guard);
        forget(app, shared);
        // Or the account would pair it again straight away.
        set_syncing(app, "off");
        toast(app, "Your phone ended the pairing.");
        return;
    }
    refresh(app, active, false);
}

fn play(app: &AppHandle, offer: &Offer) {
    window::page_command(app, "handoff-play", Some(json!({ "v": offer.v, "t": offer.t, "q": offer.q })));
}

/// Once a second: note what is playing and post it when it's time.
fn watch(app: AppHandle, shared: Shared, run: Arc<AtomicBool>) {
    std::thread::spawn(move || {
        while run.load(Ordering::SeqCst) {
            std::thread::sleep(Duration::from_secs(1));
            let song = app.state::<PlayerState>().current_live();
            let mut guard = shared.lock().unwrap();
            if !run.load(Ordering::SeqCst) {
                return;
            }
            let Some(active) = guard.as_mut() else { return };
            let now = now_ms();
            if let Some(song) = song {
                let queue = active.queue.clone();
                let state = Now {
                    v: song.video_id,
                    title: song.title,
                    artist: song.artist,
                    t: song.elapsed,
                    d: song.duration,
                    p: song.paused,
                    q: queue,
                    ..Now::default()
                };
                active.handoff.report(state, now);
            }
            if active.handoff.unanswered(now) {
                toast(&app, "Your other device didn't answer. Open Oxide on it and try again.");
            }
            // Nothing to tell until the other device has joined.
            if active.saved.other.is_some() {
                if let Some(text) = active.handoff.tick(now) {
                    post(&active.handoff.pair, text);
                }
            }
            if active.handoff.seen != active.saved.seen && now.saturating_sub(active.saved_at) >= SAVE_EVERY_MS {
                save(&app, active);
            }
            refresh(&app, active, false);
        }
    });
}

/// Drop the pairing here, without telling the other side.
fn forget(app: &AppHandle, shared: &Shared) {
    if let Some(active) = shared.lock().unwrap().take() {
        active.run.store(false, Ordering::SeqCst);
    }
    if let Some(path) = file(app) {
        let _ = std::fs::remove_file(path);
    }
    push_offer(app, None);
}

fn load(app: &AppHandle) -> Option<Saved> {
    let bytes = std::fs::read(file(app)?).ok()?;
    serde_json::from_slice(&bytes).ok()
}

/// The same relay the Jam is set to use.
fn relay(app: &AppHandle) -> String {
    let cfg = app.state::<super::Registry>().config_by_id(&app.state(), "music-together");
    cfg["relay"].as_str().unwrap_or(DEFAULT_RELAY).to_string()
}

fn qr(text: &str) -> Option<String> {
    let code = qrcode::QrCode::new(text.as_bytes()).ok()?;
    Some(code.render::<qrcode::render::svg::Color>().min_dimensions(220, 220).build())
}

impl ContinueHere {
    /// Show the code for a phone to scan, making a pairing if there is none.
    fn show_pairing(&self, app: &AppHandle) {
        let link = self.0.lock().unwrap().as_ref().map(|a| a.saved.link.clone());
        let link = match link {
            Some(link) => link,
            None => {
                let Some(pair) = Pair::new(&relay(app)) else {
                    toast(app, "Couldn't make a pairing code.");
                    return;
                };
                let saved = Saved {
                    link: pair.link(),
                    device: uuid::Uuid::new_v4().simple().to_string(),
                    ..Saved::default()
                };
                start_pairing(app, &self.0, saved);
                let mut guard = self.0.lock().unwrap();
                let Some(active) = guard.as_mut() else { return };
                save(app, active);
                active.saved.link.clone()
            }
        };
        let page = format!("{PAIR_PAGE}{}", link.trim_start_matches(super::jam::handoff::PAIR_LINK));
        window::show(app);
        window::page_emit(app, "handoff-pair", &json!({ "svg": qr(&page), "link": link }));
    }

    fn take(&self, app: &AppHandle) {
        let mut guard = self.0.lock().unwrap();
        let Some(active) = guard.as_mut() else { return };
        let Some((offer, took)) = active.handoff.take(now_ms()) else {
            drop(guard);
            toast(app, "Nothing to carry on from.");
            return;
        };
        if let Some(text) = took {
            post(&active.handoff.pair, text);
        }
        save(app, active);
        refresh(app, active, true);
        drop(guard);
        play(app, &offer);
    }

    /// Have the page see what the account holds, if it's time.
    fn look_in_account(&self, app: &AppHandle, now_please: bool) {
        if syncing(app) == "off" {
            return;
        }
        let mut last = self.1.lock().unwrap();
        let now = now_ms();
        if now_please || now.saturating_sub(*last) >= LOOK_EVERY_MS {
            *last = now;
            window::page_emit(app, "handoff-account", &json!({ "title": ACCOUNT_PLAYLIST, "asked": now_please }));
        }
    }

    /// The page found these playlists of ours in the account.
    fn account(&self, app: &AppHandle, found: &[Found]) {
        let sync = syncing(app);
        if sync == "off" {
            return;
        }
        let current = self.0.lock().unwrap().as_ref().map(|a| a.saved.link.clone()).unwrap_or_default();
        match account_plan(found, &current) {
            Plan::Keep => {}
            Plan::Use(link) => {
                // Another device set this up, so there is one to talk to.
                self.adopt(app, link, Some("Phone".into()));
                set_syncing(app, "on");
                toast(app, "Synced with your other device.");
            }
            Plan::Missing if sync == "on" => {
                let Some(pair) = Pair::new(&relay(app)) else { return };
                let link = pair.link();
                self.adopt(app, link.clone(), None);
                window::page_emit(
                    app,
                    "handoff-create",
                    &json!({ "title": ACCOUNT_PLAYLIST, "description": account_description(&link) }),
                );
            }
            // Not paired by hand either: worth asking once.
            Plan::Missing if current.is_empty() => window::page_emit(app, "handoff-ask", &Value::Null),
            Plan::Missing => {}
        }
    }

    /// Pair with this link, in place of any other.
    fn adopt(&self, app: &AppHandle, link: String, other: Option<String>) {
        let device = load(app).map(|s| s.device).unwrap_or_else(|| uuid::Uuid::new_v4().simple().to_string());
        start_pairing(app, &self.0, Saved { link, device, seen: now_ms(), other });
        if let Some(active) = self.0.lock().unwrap().as_mut() {
            save(app, active);
        }
    }

    /// The window came forward: get the other device's position exactly.
    fn look(&self) {
        let mut guard = self.0.lock().unwrap();
        let Some(active) = guard.as_mut() else { return };
        let now = now_ms();
        if active.saved.other.is_none() || active.handoff.playing() || now.saturating_sub(active.asked_at) < ASK_EVERY_MS {
            return;
        }
        active.asked_at = now;
        if let Some(ask) = active.handoff.ask(now) {
            post(&active.handoff.pair, ask);
        }
    }
}

impl Plugin for ContinueHere {
    fn id(&self) -> &'static str {
        "continue"
    }
    fn name(&self) -> &'static str {
        "Continue Between Devices"
    }
    fn description(&self) -> &'static str {
        "Pair your phone and carry on where you left off"
    }
    /// Does nothing until a phone is paired.
    fn defaults(&self) -> Value {
        json!({ "enabled": true })
    }
    fn script(&self) -> Option<&'static str> {
        Some(include_str!("../../scripts/plugins/continue.js"))
    }
    fn menu_actions(&self) -> Vec<MenuAction> {
        vec![
            MenuAction { id: "account-on", label: "Sync with my Google account", accelerator: None },
            MenuAction { id: "pair", label: "Pair your phone…", accelerator: None },
            MenuAction { id: "take", label: "Continue from your phone", accelerator: None },
            MenuAction { id: "unpair", label: "Unpair your phone", accelerator: None },
        ]
    }
    fn on_menu_action(&self, app: &AppHandle, action: &str, _cfg: &Value) {
        match action {
            "pair" => self.show_pairing(app),
            "take" => self.take(app),
            "unpair" => {
                if let Some(active) = self.0.lock().unwrap().as_ref() {
                    if let Some(bye) = active.handoff.goodbye(now_ms()) {
                        post(&active.handoff.pair, bye);
                    }
                }
                forget(app, &self.0);
                // Or the account would pair it again straight away.
                set_syncing(app, "off");
                toast(app, "Unpaired.");
            }
            "dismiss" => {
                if let Some(active) = self.0.lock().unwrap().as_mut() {
                    active.handoff.dismiss();
                    save(app, active);
                    refresh(app, active, true);
                }
            }
            // What the devices button's panel shows.
            "panel" => {
                let state = match self.0.lock().unwrap().as_ref() {
                    Some(a) => json!({
                        "paired": true,
                        "other": a.saved.other,
                        "offer": a.handoff.offer(now_ms()),
                        "devices": a.handoff.devices(),
                        "playing": a.handoff.playing(),
                    }),
                    None => json!({ "paired": false }),
                };
                window::page_emit(app, "handoff-panel", &state);
            }
            send if send.starts_with("send:") => {
                if let Some(active) = self.0.lock().unwrap().as_mut() {
                    match active.handoff.send_to(&send["send:".len()..], now_ms()) {
                        Some(text) => {
                            post(&active.handoff.pair, text);
                            toast(app, "Moving your music…");
                        }
                        None => toast(app, "Play something first."),
                    }
                }
            }
            "look" => {
                self.look();
                self.look_in_account(app, false);
            }
            "account-on" => {
                set_syncing(app, "on");
                self.look_in_account(app, true);
            }
            "account-off" => set_syncing(app, "off"),
            // A freshly loaded page asking what to show.
            "sync" => {
                if let Some(active) = self.0.lock().unwrap().as_mut() {
                    refresh(app, active, true);
                }
                self.look_in_account(app, false);
            }
            other => {
                if let Some(json) = other.strip_prefix("found:") {
                    if let Ok(found) = serde_json::from_str::<Vec<Found>>(json) {
                        self.account(app, &found);
                    }
                } else if let Some(ids) = other.strip_prefix("queue:") {
                    if let Some(active) = self.0.lock().unwrap().as_mut() {
                        active.queue = ids.split(',').filter(|v| !v.is_empty()).map(String::from).collect();
                    }
                }
            }
        }
    }
    fn start(&self, app: &AppHandle, _cfg: &Value) {
        if let Some(saved) = load(app) {
            start_pairing(app, &self.0, saved);
        }
    }
    fn stop(&self, app: &AppHandle) {
        if let Some(mut active) = self.0.lock().unwrap().take() {
            active.run.store(false, Ordering::SeqCst);
            save(app, &mut active);
        }
        push_offer(app, None);
    }
    fn on_config_change(&self, _app: &AppHandle, _cfg: &Value) {}
}
