//! Music Together, a Jam: listen in sync with friends and build a queue
//! together. The host's app is the authority. Everyone shares one private,
//! randomly named topic on a relay (ntfy.sh unless the host picks another).
//! Guests post requests, the host applies the ones its rules allow and posts
//! the new state. The rules and message format live in `jam.rs`; the panel
//! is `scripts/plugins/music-together.js`.
//!
//! Only song ids, titles, positions, play state and display names are shared.

use serde_json::{json, Value};
use std::io::{BufRead, BufReader};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::time::{Duration, SystemTime, UNIX_EPOCH};
use tauri::{AppHandle, Manager};
use tauri_plugin_dialog::DialogExt;

use super::jam::{self, Action, Control, HostNow, Join, Local, Msg, Rules, Session, Track, DEFAULT_RELAY};
use super::{MenuAction, Plugin};
use crate::player::{Change, PlayerState, SongInfo};
use crate::window;

/// What a guest last heard from the host.
#[derive(Clone)]
struct GuestView {
    queue: Vec<Track>,
    members: Vec<String>,
    rules: Rules,
    next: Vec<String>,
}

enum Role {
    Host(Session),
    /// `hello` is when this guest said hello; `offset` is how far the host's
    /// clock is ahead, zero until the host has answered.
    /// `now` is what the host is playing; `settle_until` is when a song this
    /// guest was just sent to has had time to load.
    Guest { rev: u64, view: Option<GuestView>, hello: u64, offset: i64, now: Option<HostNow>, settle_until: u64 },
}

struct Active {
    relay: String,
    topic: String,
    name: String,
    run: Arc<AtomicBool>,
    role: Role,
    /// The last song reported (id, elapsed, duration), to tell a song that ran
    /// out from one that was skipped.
    last: Option<(String, f64, f64)>,
}

type Shared = Arc<Mutex<Option<Active>>>;

#[derive(Default)]
pub struct MusicTogether(Shared);

fn now_ms() -> u64 {
    SystemTime::now().duration_since(UNIX_EPOCH).unwrap_or_default().as_millis() as u64
}

fn new_code() -> String {
    // 12 characters from a v4 uuid: hard to guess, easy to read out.
    let raw = uuid::Uuid::new_v4().simple().to_string();
    format!("oxide-{}", &raw[..12])
}

fn relay_from(cfg: &Value) -> String {
    cfg.get("relay").and_then(Value::as_str).and_then(jam::normalize_relay).unwrap_or_else(|| DEFAULT_RELAY.to_string())
}

fn toast(app: &AppHandle, text: &str) {
    let text = serde_json::to_string(text).unwrap_or_default();
    window::eval(app, &format!("window.__pear && window.__pear.toast({text}, 5000);"));
}

fn publish_text(relay: &str, topic: &str, text: String) {
    let url = format!("{relay}{topic}");
    std::thread::spawn(move || {
        let c = reqwest::blocking::Client::builder().timeout(Duration::from_secs(5)).build().unwrap();
        // A refused post (the relay's rate limit) is an error too.
        if let Err(e) = c.post(url).body(text).send().and_then(|r| r.error_for_status()) {
            log::warn!("music together publish: {e}");
        }
    });
}

fn publish_msg(relay: &str, topic: &str, msg: &Msg) {
    if let Ok(text) = serde_json::to_string(msg) {
        publish_text(relay, topic, text);
    }
}

/// What the panel shows.
fn view(active: &Active) -> Value {
    let code = jam::share_code(&active.topic, &active.relay);
    let link = jam::link(&active.topic, &active.relay);
    match &active.role {
        Role::Host(s) => json!({
            "active": true, "host": true, "code": code, "link": link, "name": active.name,
            "members": s.members, "queue": s.queue, "rules": s.rules,
        }),
        Role::Guest { view: Some(v), .. } => json!({
            "active": true, "host": false, "code": code, "link": link, "name": active.name,
            "members": v.members, "queue": v.queue, "rules": v.rules, "next": v.next,
        }),
        Role::Guest { view: None, .. } => json!({
            "active": true, "host": false, "connecting": true, "code": code, "link": link, "name": active.name,
            "members": [], "queue": [], "rules": Rules::default(),
        }),
    }
}

fn push_view(app: &AppHandle, shared: &Shared) {
    let v = match shared.lock().unwrap().as_ref() {
        Some(a) => view(a),
        None => json!({ "active": false }),
    };
    window::page_emit(app, "jam", &v);
}

/// Have the page play a song, without loading a new page.
fn play_song(app: &AppHandle, id: &str, t: f64, paused: bool) {
    window::page_command(app, "jam-play", Some(json!({ "v": id, "t": t, "paused": paused })));
}

/// Listen to the topic until `run` goes false. `since` is where to start:
/// a unix time for a host (only new requests), `latest` for a guest (the
/// host's most recent state).
fn follow(app: AppHandle, shared: Shared, relay: String, topic: String, run: Arc<AtomicBool>, since: String) {
    std::thread::spawn(move || {
        let mut since = since;
        while run.load(Ordering::SeqCst) {
            let url = format!("{relay}{topic}/json?since={since}");
            let client = reqwest::blocking::Client::builder().timeout(None).build().unwrap();
            let resp = match client.get(&url).send() {
                Ok(r) => r,
                Err(e) => {
                    log::warn!("music together: {e}");
                    std::thread::sleep(Duration::from_secs(5));
                    continue;
                }
            };
            for line in BufReader::new(resp).lines() {
                if !run.load(Ordering::SeqCst) {
                    return;
                }
                let Ok(line) = line else { break };
                let Ok(ev) = serde_json::from_str::<Value>(&line) else { continue };
                if let Some(id) = ev.get("id").and_then(Value::as_str) {
                    since = id.to_string();
                }
                if ev.get("event").and_then(Value::as_str) != Some("message") {
                    continue;
                }
                let Some(text) = ev.get("message").and_then(Value::as_str) else { continue };
                if let Some(msg) = jam::decode(text) {
                    on_incoming(&app, &shared, msg);
                }
            }
            // The stream ended; reconnect from where we were.
            std::thread::sleep(Duration::from_secs(2));
        }
    });
}

enum Next {
    Nothing,
    Host { command: Option<(Action, f64)>, publish: Option<(String, String, String)> },
    Guest(Value),
}

fn on_incoming(app: &AppHandle, shared: &Shared, msg: Msg) {
    let next = {
        let mut guard = shared.lock().unwrap();
        let Some(active) = guard.as_mut() else { return };
        let relay = active.relay.clone();
        let topic = active.topic.clone();
        match &mut active.role {
            Role::Host(session) => {
                if matches!(msg, Msg::State { .. }) {
                    Next::Nothing
                } else {
                    let out = session.handle(&msg);
                    let publish = out.changed.then(|| {
                        let text = match &msg {
                            Msg::Hello { by, sent } => session.encode_reply(by, *sent, now_ms()),
                            _ => session.encode(),
                        };
                        (relay, topic, text)
                    });
                    Next::Host { command: out.command, publish }
                }
            }
            Role::Guest { rev, view, hello, offset, now, .. } => match msg {
                Msg::State { rev: r, v, t, p, at, q, members, rules, echo, next } => {
                    // Only the answer to our own hello says anything about our clock.
                    if let Some(e) = echo.filter(|e| e.by == active.name && e.sent == *hello) {
                        if let Some(o) = jam::clock_offset(e.sent, e.host, now_ms()) {
                            *offset = o;
                        }
                    }
                    if r < *rev {
                        Next::Nothing
                    } else {
                        *rev = r;
                        *view = Some(GuestView { queue: q, members, rules, next });
                        *now = v.clone().map(|v| HostNow { v, t, paused: p, at });
                        match v {
                            Some(v) => Next::Guest(json!({ "v": v, "t": t, "p": p, "at": at, "offset": *offset })),
                            None => Next::Guest(Value::Null),
                        }
                    }
                }
                _ => Next::Nothing,
            },
        }
    };
    match next {
        Next::Nothing => {}
        Next::Host { command, publish } => {
            if let Some((action, t)) = command {
                run_command(app, action, t);
            }
            if let Some((relay, topic, text)) = publish {
                publish_text(&relay, &topic, text);
            }
            push_view(app, shared);
        }
        Next::Guest(state) => {
            if !state.is_null() && apply(app, &state) {
                if let Some(Active { role: Role::Guest { settle_until, .. }, .. }) = shared.lock().unwrap().as_mut() {
                    *settle_until = now_ms() + 5000;
                }
            }
            push_view(app, shared);
        }
    }
}

/// Carry out an allowed guest request on the host's own player.
fn run_command(app: &AppHandle, action: Action, t: f64) {
    match action {
        Action::Play => window::page_command(app, "play", None),
        Action::Pause => window::page_command(app, "pause", None),
        Action::Next => window::page_command(app, "next", None),
        Action::Seek => window::page_command(app, "seek", Some(json!(t))),
    }
}

/// Bring the local player in line with the host's state. True when that meant
/// loading another song.
fn apply(app: &AppHandle, state: &Value) -> bool {
    let Some(id) = state.get("v").and_then(Value::as_str) else { return false };
    if !jam::valid_video_id(id) {
        return false;
    }
    let paused = state.get("p").and_then(Value::as_bool).unwrap_or(false);
    let at = state.get("at").and_then(Value::as_u64).unwrap_or_else(now_ms);
    let offset = state.get("offset").and_then(Value::as_i64).unwrap_or(0);
    let t = state.get("t").and_then(Value::as_f64).unwrap_or(0.0);
    let t = jam::position(t, paused, at, now_ms(), offset);
    let current = app.state::<PlayerState>().current_live();
    match current {
        Some(s) if s.video_id == id => {
            if (s.elapsed - t).abs() > 2.0 {
                window::page_command(app, "seek", Some(json!(t)));
            }
            if s.paused != paused {
                window::page_command(app, if paused { "pause" } else { "play" }, None);
            }
            false
        }
        _ => {
            play_song(app, id, t, paused);
            true
        }
    }
}

impl Plugin for MusicTogether {
    fn id(&self) -> &'static str {
        "music-together"
    }
    fn name(&self) -> &'static str {
        "Music Together"
    }
    fn description(&self) -> &'static str {
        "Listen in sync with friends and build a queue together (a Jam)"
    }
    fn defaults(&self) -> Value {
        json!({ "enabled": true, "relay": DEFAULT_RELAY })
    }
    fn script(&self) -> Option<&'static str> {
        Some(include_str!("../../scripts/plugins/music-together.js"))
    }
    fn menu_actions(&self) -> Vec<MenuAction> {
        vec![
            MenuAction { id: "host", label: "Start a Jam", accelerator: None },
            MenuAction { id: "join", label: "Join a Jam…", accelerator: None },
            MenuAction { id: "toggle-control", label: "Jam: let everyone control playback (toggle)", accelerator: None },
            MenuAction { id: "toggle-add", label: "Jam: let guests add songs (toggle)", accelerator: None },
            MenuAction { id: "set-relay", label: "Jam: relay address…", accelerator: None },
            MenuAction { id: "leave", label: "Leave the Jam", accelerator: None },
        ]
    }
    fn on_menu_action(&self, app: &AppHandle, action: &str, cfg: &Value) {
        match action {
            "sync" => push_view(app, &self.0),
            "host" => self.start_hosting(app, relay_from(cfg)),
            "join" => {
                let app = app.clone();
                tauri::async_runtime::spawn(async move {
                    let Some(code) = crate::bridge::prompt(&app, "Join a Jam", "Paste the code or link from the host.", "", "text").await else { return };
                    join_via_registry(&app, &code);
                });
            }
            "toggle-control" => self.change_rules(app, |r| r.control = if r.control == Control::All { Control::Host } else { Control::All }),
            "toggle-add" => self.change_rules(app, |r| r.guests_add = !r.guests_add),
            "set-relay" => {
                let app = app.clone();
                let current = relay_from(cfg);
                tauri::async_runtime::spawn(async move {
                    let Some(text) = crate::bridge::prompt(
                        &app,
                        "Jam relay address",
                        "Leave empty for the free ntfy.sh relay, or enter your own, like ntfy.example.com. It applies to the next Jam you start.",
                        &current,
                        "text",
                    )
                    .await
                    else {
                        return;
                    };
                    match jam::normalize_relay(&text) {
                        Some(relay) => {
                            app.state::<super::Registry>().set_option(&app, "music-together", "relay", json!(relay));
                            toast(&app, &format!("Jam relay set to {relay}"));
                        }
                        None => toast(&app, "That isn't a usable relay address. Use https://, or http:// only for this computer."),
                    }
                });
            }
            // The host's page reporting what comes after this song.
            other if other.starts_with("upnext:") => self.set_upcoming(other["upnext:".len()..].split(',').map(String::from).collect()),
            // A guest pressed Next, or started a song of their own.
            "skip" => self.guest_left(app, true),
            "strayed" => self.guest_left(app, false),
            "leave" => {
                self.leave();
                push_view(app, &self.0);
                toast(app, "Left the Jam.");
            }
            other => {
                if let Some((v, title)) = other.strip_prefix("add-id:").and_then(parse_add) {
                    self.add_song(app, v, title);
                } else if let Some(rest) = other.strip_prefix("join-link:") {
                    match jam::parse_join(rest) {
                        Some(j) => self.join(app, j),
                        None => toast(app, "That isn't a valid Jam code or link."),
                    }
                } else if let Some(i) = other.strip_prefix("remove:").and_then(|n| n.parse::<usize>().ok()) {
                    self.host_edit(app, |s| s.remove_at(i).then_some(None));
                } else if let Some(i) = other.strip_prefix("play:").and_then(|n| n.parse::<usize>().ok()) {
                    self.host_edit(app, |s| s.take_at(i).map(|t| Some(t.v)));
                }
            }
        }
    }
    fn stop(&self, _app: &AppHandle) {
        self.leave();
    }
    fn on_config_change(&self, _app: &AppHandle, _cfg: &Value) {}
    fn on_player_change(&self, app: &AppHandle, song: &SongInfo, change: Change, _cfg: &Value) {
        let mut navigate = None;
        let mut publish = None;
        {
            let mut guard = self.0.lock().unwrap();
            let Some(active) = guard.as_mut() else { return };
            let previous = active.last.replace((song.video_id.clone(), song.elapsed, song.duration));
            let relay = active.relay.clone();
            let topic = active.topic.clone();
            if let Role::Guest { view, offset, now, settle_until, .. } = &active.role {
                // With "everyone controls playback" on, a guest's own play,
                // pause or seek goes to the host.
                let allowed = view.as_ref().map_or(false, |v| v.rules.control == Control::All);
                if allowed && !change.song && now_ms() >= *settle_until {
                    let local = Local {
                        v: &song.video_id,
                        elapsed: song.elapsed,
                        duration: song.duration,
                        paused: song.paused,
                        flipped: change.playback,
                        jumped: change.seek,
                    };
                    if let Some((a, t)) = now.as_ref().and_then(|h| jam::guest_request(h, local, now_ms(), *offset)) {
                        let msg = Msg::Ctl { a, t, by: active.name.clone() };
                        publish = serde_json::to_string(&msg).ok().map(|text| (relay.clone(), topic.clone(), text));
                    }
                }
            }
            if let Role::Host(session) = &mut active.role {
                if change.song {
                    let ended = previous.as_ref().map_or(false, |(id, e, d)| *id != song.video_id && jam::ended_naturally(*e, *d));
                    // A queued song starting uses up its entry. It is next in
                    // Up next, so the fallback below only runs if the page
                    // could not put it there.
                    if !session.take_if_head(&song.video_id) && ended {
                        if let Some(next) = session.pop_next() {
                            navigate = Some(next.v);
                        }
                    }
                }
                // Post real changes only. Guests work out the position
                // themselves, so there is no heartbeat to use up the relay's
                // daily message limit.
                if change.song || change.playback || change.seek {
                    session.set_playback(Some(song.video_id.clone()), song.elapsed, song.paused, now_ms());
                    if navigate.is_none() {
                        publish = Some((relay, topic, session.encode()));
                    }
                }
            }
        }
        if let Some(id) = navigate {
            // The queued song's own start posts the new state.
            play_song(app, &id, 0.0, false);
        }
        if let Some((relay, topic, text)) = publish {
            publish_text(&relay, &topic, text);
        }
        if change.song || change.playback {
            push_view(app, &self.0);
        }
    }
}

/// `<video id>:<title>`, as the page sends it. Titles may hold colons.
fn parse_add(rest: &str) -> Option<(&str, &str)> {
    let (v, title) = rest.split_once(':')?;
    jam::valid_video_id(v).then_some((v, title))
}

/// Hand a pasted code or link to the plugin through the registry, so it runs
/// with the plugin's own settings (and only if the plugin is on).
pub fn join_via_registry(app: &AppHandle, text: &str) {
    app.state::<super::Registry>().on_menu_action(app, "music-together", &format!("join-link:{}", text.trim()));
}

/// An `oxide://join/...` link was opened from outside the app (a chat, a web
/// page). Anyone can send one, so it asks first, and it says which relay the
/// link points at because that server will see this computer's address.
pub fn join_from_url(app: &AppHandle, url: &str) {
    if !url.starts_with("oxide://join/") {
        return;
    }
    let Some(j) = jam::parse_join(url) else {
        toast(app, "That Jam link isn't valid.");
        return;
    };
    let registry = app.state::<super::Registry>();
    let store = app.state::<crate::config::ConfigStore>();
    let on = registry.get("music-together").map_or(false, |p| registry.is_enabled(&store, p.as_ref()));
    if !on {
        window::show(app);
        toast(app, "Turn on Music Together in the Plugins menu, then open the link again.");
        return;
    }
    window::show(app);
    let host = j.relay.trim_start_matches("https://").trim_start_matches("http://").trim_end_matches('/').to_string();
    let message = if j.relay == DEFAULT_RELAY {
        "Join this Jam? You'll hear what the host plays, and you can add songs to the queue.".to_string()
    } else {
        format!("Join this Jam? It runs on a custom relay ({host}), which will see your internet address. Only join if you trust whoever sent the link.")
    };
    let app = app.clone();
    let url = url.to_string();
    app.dialog()
        .message(message)
        .title("Music Together")
        .buttons(tauri_plugin_dialog::MessageDialogButtons::OkCancelCustom("Join".into(), "Cancel".into()))
        .show(move |join| {
            if join {
                join_via_registry(&app, &url);
            }
        });
}

impl MusicTogether {
    fn start_hosting(&self, app: &AppHandle, relay: String) {
        self.leave();
        let topic = new_code();
        let mut session = Session::new(Rules::default());
        if let Some(s) = app.state::<PlayerState>().current_live() {
            session.set_playback(Some(s.video_id), s.elapsed, s.paused, now_ms());
        }
        let first = session.encode();
        let run = Arc::new(AtomicBool::new(true));
        *self.0.lock().unwrap() = Some(Active {
            relay: relay.clone(),
            topic: topic.clone(),
            name: "Host".into(),
            run: run.clone(),
            role: Role::Host(session),
            last: None,
        });
        publish_text(&relay, &topic, first);
        let since = (now_ms() / 1000).to_string();
        follow(app.clone(), self.0.clone(), relay.clone(), topic.clone(), run, since);
        push_view(app, &self.0);
        let code = jam::share_code(&topic, &relay);
        let link = jam::link(&topic, &relay);
        let js = format!(
            "navigator.clipboard && navigator.clipboard.writeText({0}).catch(()=>{{}}); window.__pear && window.__pear.toast('Jam code copied: ' + {0}, 8000);",
            serde_json::to_string(&code).unwrap()
        );
        window::eval(app, &js);
        app.dialog()
            .message(format!("Your Jam is live. Share the code or the link:\n\n{code}\n{link}\n\nThe code is on your clipboard. Guests can add songs, and you control playback. Change that in the Jam panel."))
            .title("Music Together")
            .show(|_| {});
    }

    fn join(&self, app: &AppHandle, j: Join) {
        self.leave();
        let name = format!("Listener-{}", &uuid::Uuid::new_v4().simple().to_string()[..4]);
        let run = Arc::new(AtomicBool::new(true));
        let hello = now_ms();
        *self.0.lock().unwrap() = Some(Active {
            relay: j.relay.clone(),
            topic: j.code.clone(),
            name: name.clone(),
            run: run.clone(),
            role: Role::Guest { rev: 0, view: None, hello, offset: 0, now: None, settle_until: 0 },
            last: None,
        });
        follow(app.clone(), self.0.clone(), j.relay.clone(), j.code.clone(), run, "latest".to_string());
        publish_msg(&j.relay, &j.code, &Msg::Hello { by: name, sent: hello });
        push_view(app, &self.0);
        toast(app, "Joined the Jam. Following the host.");
    }

    fn leave(&self) {
        let Some(active) = self.0.lock().unwrap().take() else { return };
        active.run.store(false, Ordering::SeqCst);
        if matches!(active.role, Role::Guest { .. }) {
            publish_msg(&active.relay, &active.topic, &Msg::Bye { by: active.name });
        }
    }

    fn set_upcoming(&self, ids: Vec<String>) {
        let mut guard = self.0.lock().unwrap();
        let Some(active) = guard.as_mut() else { return };
        let (relay, topic) = (active.relay.clone(), active.topic.clone());
        let Role::Host(session) = &mut active.role else { return };
        let text = session.set_next(ids).then(|| session.encode());
        drop(guard);
        if let Some(text) = text {
            publish_text(&relay, &topic, text);
        }
    }

    /// The host's queue decides what plays. A guest's Next moves the host on
    /// (when everyone controls playback); anything else brings the guest back.
    fn guest_left(&self, app: &AppHandle, skipped: bool) {
        let mut skip = None;
        let mut back = None;
        {
            let mut guard = self.0.lock().unwrap();
            let Some(active) = guard.as_mut() else { return };
            let Role::Guest { view, now, offset, settle_until, .. } = &mut active.role else { return };
            if skipped && view.as_ref().map_or(false, |v| v.rules.control == Control::All) {
                let msg = Msg::Ctl { a: Action::Next, t: 0.0, by: active.name.clone() };
                skip = serde_json::to_string(&msg).ok().map(|text| (active.relay.clone(), active.topic.clone(), text));
            } else if let Some(h) = now {
                *settle_until = now_ms() + 5000;
                back = Some((h.v.clone(), jam::position(h.t, h.paused, h.at, now_ms(), *offset), h.paused));
            }
        }
        if let Some((relay, topic, text)) = skip {
            publish_text(&relay, &topic, text);
        }
        if let Some((v, t, paused)) = back {
            play_song(app, &v, t, paused);
            toast(app, "The host picks what plays. Right-click a song to add it to the queue.");
        }
    }

    /// Add a song, picked from its menu on the page, to the shared queue.
    fn add_song(&self, app: &AppHandle, v: &str, title: &str) {
        let mut guard = self.0.lock().unwrap();
        let Some(active) = guard.as_mut() else {
            drop(guard);
            toast(app, "Start or join a Jam first.");
            return;
        };
        let relay = active.relay.clone();
        let topic = active.topic.clone();
        let message = match &mut active.role {
            Role::Host(session) => {
                if session.host_add(v, title, "Host") {
                    publish_text(&relay, &topic, session.encode());
                    "Added to the Jam queue."
                } else {
                    "The queue is full or that song can't be added."
                }
            }
            Role::Guest { view, .. } => {
                if view.as_ref().map_or(true, |v| v.rules.guests_add) {
                    publish_msg(&relay, &topic, &Msg::Add { v: v.to_string(), title: title.to_string(), by: active.name.clone() });
                    "Asked the host to add it."
                } else {
                    "The host has turned off adding songs."
                }
            }
        };
        drop(guard);
        push_view(app, &self.0);
        toast(app, message);
    }

    /// Host only: change one of the Jam rules and tell everyone.
    fn change_rules(&self, app: &AppHandle, change: impl FnOnce(&mut Rules)) {
        let mut guard = self.0.lock().unwrap();
        let Some(active) = guard.as_mut() else {
            drop(guard);
            toast(app, "Start or join a Jam first.");
            return;
        };
        let relay = active.relay.clone();
        let topic = active.topic.clone();
        let text = match &mut active.role {
            Role::Host(session) => {
                let mut rules = session.rules;
                change(&mut rules);
                session.set_rules(rules);
                publish_text(&relay, &topic, session.encode());
                format!(
                    "Everyone can control playback: {}. Guests can add songs: {}.",
                    if rules.control == Control::All { "yes" } else { "no" },
                    if rules.guests_add { "yes" } else { "no" }
                )
            }
            Role::Guest { .. } => "Only the host can change the Jam rules.".to_string(),
        };
        drop(guard);
        push_view(app, &self.0);
        toast(app, &text);
    }

    /// Host only: edit the queue. The closure returns `Some(None)` for "done,
    /// nothing to play" and `Some(Some(id))` for "done, play this now".
    fn host_edit(&self, app: &AppHandle, edit: impl FnOnce(&mut Session) -> Option<Option<String>>) {
        let mut play = None;
        let mut publish = None;
        {
            let mut guard = self.0.lock().unwrap();
            let Some(active) = guard.as_mut() else { return };
            let relay = active.relay.clone();
            let topic = active.topic.clone();
            let Role::Host(session) = &mut active.role else { return };
            if let Some(result) = edit(session) {
                play = result;
                publish = Some((relay, topic, session.encode()));
            }
        }
        if let Some((relay, topic, text)) = publish {
            publish_text(&relay, &topic, text);
        }
        if let Some(id) = play {
            play_song(app, &id, 0.0, false);
        }
        push_view(app, &self.0);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_song_picked_on_the_page_is_read_back() {
        assert_eq!(parse_add("dQw4w9WgXcQ:Song: the sequel"), Some(("dQw4w9WgXcQ", "Song: the sequel")));
        assert_eq!(parse_add("dQw4w9WgXcQ:"), Some(("dQw4w9WgXcQ", "")));
        assert_eq!(parse_add("nope:title"), None);
        assert_eq!(parse_add("dQw4w9WgXcQ"), None);
    }

    #[test]
    fn codes_are_validated() {
        let c = new_code();
        let j = |code: &str| Some(Join { code: code.to_string(), relay: DEFAULT_RELAY.into() });
        assert_eq!(jam::parse_join(&format!("  {c} ")), j(&c));
        assert_eq!(jam::parse_join(&jam::link(&c, DEFAULT_RELAY)), j(&c));
        assert_eq!(jam::parse_join("oxide-../x"), None);
        assert_eq!(jam::parse_join("other-topic"), None);
    }

    #[test]
    fn the_relay_setting_falls_back_to_the_free_one() {
        assert_eq!(relay_from(&json!({})), DEFAULT_RELAY);
        assert_eq!(relay_from(&json!({ "relay": "" })), DEFAULT_RELAY);
        assert_eq!(relay_from(&json!({ "relay": "ntfy.example.com" })), "https://ntfy.example.com/");
        assert_eq!(relay_from(&json!({ "relay": "http://evil.com" })), DEFAULT_RELAY);
    }
}
