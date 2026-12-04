//! What a host or a guest does, mirroring desktop Oxide's `music_together.rs`.
//! No network, clock or Android here: every call says what time it is and gets
//! back a list of things to do, so two phones can be played out in a test.

use oxide_jam::{self as jam, Action, Control, HostNow, Join, Local, Msg, Rules, Session, Track};
use serde_json::{json, Value};

/// A song a guest was just sent to needs this long to load.
const SETTLE_MS: u64 = 5000;

/// Something for the app to do.
#[derive(Debug, Clone, PartialEq)]
pub enum Out {
    /// Send `body` to the relay.
    Post { relay: String, topic: String, body: String },
    /// Start listening to the topic, from `since`.
    Follow { relay: String, topic: String, since: String },
    /// Stop listening.
    Unfollow,
    /// For the player and the screen, as JSON.
    App(Value),
}

/// What a guest last heard from the host.
struct View {
    queue: Vec<Track>,
    members: Vec<String>,
    rules: Rules,
    next: Vec<String>,
}

enum Role {
    Host(Session),
    Guest { rev: u64, view: Option<View>, hello: u64, offset: i64, now: Option<HostNow>, settle_until: u64 },
}

struct Active {
    relay: String,
    topic: String,
    name: String,
    role: Role,
}

/// The player's last report.
#[derive(Clone)]
struct Playing {
    v: String,
    elapsed: f64,
    duration: f64,
    paused: bool,
    at: u64,
}

impl Playing {
    /// Where the song is now: reports only come when something changes.
    fn elapsed_at(&self, now: u64) -> f64 {
        if self.paused {
            return self.elapsed;
        }
        let t = self.elapsed + now.saturating_sub(self.at) as f64 / 1000.0;
        if self.duration > 0.0 { t.min(self.duration) } else { t }
    }
}

#[derive(Default)]
pub struct Engine {
    active: Option<Active>,
    /// Kept outside a Jam too, so hosting starts from the current song.
    playing: Option<Playing>,
}

fn toast(out: &mut Vec<Out>, text: &str) {
    out.push(Out::App(json!({ "do": "toast", "text": text })));
}

fn play(out: &mut Vec<Out>, v: &str, t: f64, paused: bool) {
    out.push(Out::App(json!({ "do": "play", "v": v, "t": t, "paused": paused })));
}

fn post(out: &mut Vec<Out>, a: &Active, body: String) {
    out.push(Out::Post { relay: a.relay.clone(), topic: a.topic.clone(), body });
}

fn view(active: &Active) -> Value {
    let code = jam::share_code(&active.topic, &active.relay);
    let link = jam::link(&active.topic, &active.relay);
    let tracks = |q: &[Track]| serde_json::to_value(q).unwrap_or_default();
    match &active.role {
        Role::Host(s) => json!({
            "do": "view", "active": true, "host": true, "connecting": false, "code": code, "link": link,
            "name": active.name, "members": s.members, "queue": tracks(&s.queue), "rules": s.rules, "next": s.next,
        }),
        Role::Guest { view: Some(v), now, .. } => json!({
            "song": now.as_ref().map(|h| &h.v),
            "do": "view", "active": true, "host": false, "connecting": false, "code": code, "link": link,
            "name": active.name, "members": v.members, "queue": tracks(&v.queue), "rules": v.rules, "next": v.next,
        }),
        Role::Guest { view: None, .. } => json!({
            "do": "view", "active": true, "host": false, "connecting": true, "code": code, "link": link,
            "name": active.name, "members": [], "queue": [], "rules": Rules::default(), "next": [],
        }),
    }
}

impl Engine {
    /// Tell the screen how things stand.
    pub fn sync(&self, out: &mut Vec<Out>) {
        out.push(Out::App(self.active.as_ref().map(view).unwrap_or_else(|| json!({ "do": "view", "active": false }))));
    }

    /// The connection came back: anything sent meanwhile was lost, so the host
    /// says how things stand again and a guest asks to be told.
    pub fn reconnected(&mut self, now: u64) -> Vec<Out> {
        let mut out = Vec::new();
        let Some(active) = self.active.as_mut() else { return out };
        let body = match &mut active.role {
            Role::Host(session) => Some(session.encode()),
            Role::Guest { hello, .. } => {
                *hello = now;
                serde_json::to_string(&Msg::Hello { by: active.name.clone(), sent: now }).ok()
            }
        };
        if let Some(body) = body {
            post(&mut out, active, body);
        }
        out
    }

    /// `code` is a fresh random topic.
    pub fn host(&mut self, relay: &str, code: String, now: u64) -> Vec<Out> {
        let mut out = self.leave();
        let Some(relay) = jam::normalize_relay(relay) else {
            toast(&mut out, "That isn't a usable relay address.");
            return out;
        };
        let mut session = Session::new(Rules::default());
        if let Some(p) = &self.playing {
            session.set_playback(Some(p.v.clone()), p.elapsed_at(now), p.paused, now);
        }
        let first = session.encode();
        let active = Active { relay, topic: code, name: "Host".into(), role: Role::Host(session) };
        post(&mut out, &active, first);
        out.push(Out::Follow { relay: active.relay.clone(), topic: active.topic.clone(), since: (now / 1000).to_string() });
        self.active = Some(active);
        self.sync(&mut out);
        out
    }

    /// `text` is a code or an `oxide://join/...` link; `name` is how this phone
    /// shows up to the host.
    pub fn join(&mut self, text: &str, name: String, now: u64) -> Vec<Out> {
        let Some(Join { code, relay }) = jam::parse_join(text) else {
            let mut out = Vec::new();
            toast(&mut out, "That isn't a valid Jam code or link.");
            return out;
        };
        let mut out = self.leave();
        let active = Active {
            relay,
            topic: code,
            name: name.clone(),
            role: Role::Guest { rev: 0, view: None, hello: now, offset: 0, now: None, settle_until: 0 },
        };
        out.push(Out::Follow { relay: active.relay.clone(), topic: active.topic.clone(), since: "latest".into() });
        if let Ok(body) = serde_json::to_string(&Msg::Hello { by: name, sent: now }) {
            post(&mut out, &active, body);
        }
        self.active = Some(active);
        self.sync(&mut out);
        toast(&mut out, "Joined the Jam. Following the host.");
        out
    }

    pub fn leave(&mut self) -> Vec<Out> {
        let mut out = Vec::new();
        let Some(active) = self.active.take() else { return out };
        if matches!(active.role, Role::Guest { .. }) {
            if let Ok(body) = serde_json::to_string(&Msg::Bye { by: active.name.clone() }) {
                post(&mut out, &active, body);
            }
        }
        out.push(Out::Unfollow);
        self.sync(&mut out);
        out
    }

    /// A message arrived from the relay.
    pub fn incoming(&mut self, text: &str, now: u64) -> Vec<Out> {
        let mut out = Vec::new();
        let Some(msg) = jam::decode(text) else { return out };
        let playing = self.playing.clone();
        let Some(active) = self.active.as_mut() else { return out };
        match &mut active.role {
            Role::Host(session) => {
                if matches!(msg, Msg::State { .. }) {
                    return out;
                }
                let result = session.handle(&msg);
                if let Some((action, t)) = result.command {
                    out.push(Out::App(match action {
                        Action::Play => json!({ "do": "resume" }),
                        Action::Pause => json!({ "do": "pause" }),
                        Action::Next => json!({ "do": "next" }),
                        Action::Seek => json!({ "do": "seek", "t": t }),
                    }));
                }
                if result.changed {
                    let body = match &msg {
                        Msg::Hello { by, sent } => session.encode_reply(by, *sent, now),
                        _ => session.encode(),
                    };
                    post(&mut out, active, body);
                }
            }
            Role::Guest { rev, view: seen, hello, offset, now: host, settle_until } => {
                let Msg::State { rev: r, v, t, p, at, q, members, rules, echo, next } = msg else { return out };
                // Only the answer to our own hello says anything about our clock.
                if let Some(e) = echo.filter(|e| e.by == active.name && e.sent == *hello) {
                    if let Some(o) = jam::clock_offset(e.sent, e.host, now) {
                        *offset = o;
                    }
                }
                if r < *rev {
                    return out;
                }
                *rev = r;
                *seen = Some(View { queue: q, members, rules, next });
                *host = v.clone().map(|v| HostNow { v, t, paused: p, at });
                if let Some(v) = v.filter(|v| jam::valid_video_id(v)) {
                    let t = jam::position(t, p, at, now, *offset);
                    match playing {
                        Some(local) if local.v == v => {
                            if (local.elapsed_at(now) - t).abs() > 2.0 {
                                out.push(Out::App(json!({ "do": "seek", "t": t })));
                            }
                            if local.paused != p {
                                out.push(Out::App(json!({ "do": if p { "pause" } else { "resume" } })));
                            }
                        }
                        _ => {
                            play(&mut out, &v, t, p);
                            *settle_until = now + SETTLE_MS;
                        }
                    }
                }
            }
        }
        self.sync(&mut out);
        out
    }

    /// The player reports: a new song, a play or pause, or a seek (`seeked`).
    pub fn player(&mut self, v: &str, elapsed: f64, duration: f64, paused: bool, seeked: bool, now: u64) -> Vec<Out> {
        let mut out = Vec::new();
        let report = Playing { v: v.to_string(), elapsed, duration, paused, at: now };
        let previous = self.playing.replace(report);
        let song = previous.as_ref().map_or(true, |p| p.v != v);
        let flipped = previous.as_ref().map_or(false, |p| p.paused != paused);
        let Some(active) = self.active.as_mut() else { return out };
        match &mut active.role {
            Role::Guest { view, now: host, offset, settle_until, .. } => {
                // With "everyone controls playback" on, a guest's own play,
                // pause or seek goes to the host.
                let allowed = view.as_ref().map_or(false, |v| v.rules.control == Control::All);
                if !allowed || song || now < *settle_until {
                    return out;
                }
                let local = Local { v, elapsed, duration, paused, flipped, jumped: seeked };
                if let Some((a, t)) = host.as_ref().and_then(|h| jam::guest_request(h, local, now, *offset)) {
                    if let Ok(body) = serde_json::to_string(&Msg::Ctl { a, t, by: active.name.clone() }) {
                        post(&mut out, active, body);
                    }
                }
            }
            Role::Host(session) => {
                let mut instead = None;
                if song {
                    let ended = previous.as_ref().map_or(false, |p| jam::ended_naturally(p.elapsed_at(now), p.duration));
                    // A queued song starting uses up its entry. Otherwise, when
                    // a song runs out, the queue decides what comes next.
                    if !session.take_if_head(v) && ended {
                        instead = session.pop_next();
                    }
                }
                // Post real changes only: guests work out the position
                // themselves, so there is no heartbeat to use up the relay's
                // daily message limit.
                if song || flipped || seeked {
                    // The song now playing is no longer "coming up".
                    if let Some(i) = session.next.iter().position(|id| id == v) {
                        session.next.drain(..=i);
                    }
                    session.set_playback(Some(v.to_string()), elapsed, paused, now);
                    match instead {
                        // Its own start will be reported and posted.
                        Some(track) => play(&mut out, &track.v, 0.0, false),
                        None => {
                            let body = session.encode();
                            post(&mut out, active, body);
                        }
                    }
                    self.sync(&mut out);
                }
            }
        }
        out
    }

    /// The phone paused by itself: a call, another app's sound, headphones
    /// pulled out. A guest keeps that to itself; for a host the music really
    /// has stopped, so everyone is told.
    pub fn interrupted(&mut self, v: &str, elapsed: f64, duration: f64, now: u64) -> Vec<Out> {
        if matches!(self.active, Some(Active { role: Role::Guest { .. }, .. })) {
            self.playing = Some(Playing { v: v.to_string(), elapsed, duration, paused: true, at: now });
            return Vec::new();
        }
        self.player(v, elapsed, duration, true, false, now)
    }

    /// Put a song in the shared queue.
    pub fn add(&mut self, v: &str, title: &str) -> Vec<Out> {
        let mut out = Vec::new();
        let Some(active) = self.active.as_mut() else {
            toast(&mut out, "Start or join a Jam first.");
            return out;
        };
        let message = match &mut active.role {
            Role::Host(session) => {
                if session.host_add(v, title, "Host") {
                    let body = session.encode();
                    post(&mut out, active, body);
                    "Added to the Jam queue."
                } else {
                    "The queue is full or that song can't be added."
                }
            }
            Role::Guest { view, .. } => {
                if view.as_ref().map_or(true, |v| v.rules.guests_add) {
                    let msg = Msg::Add { v: v.to_string(), title: title.to_string(), by: active.name.clone() };
                    if let Ok(body) = serde_json::to_string(&msg) {
                        post(&mut out, active, body);
                    }
                    "Asked the host to add it."
                } else {
                    "The host has turned off adding songs."
                }
            }
        };
        self.sync(&mut out);
        toast(&mut out, message);
        out
    }

    /// Host only: change the queue or the rules, then tell everyone.
    fn host_edit(&mut self, edit: impl FnOnce(&mut Session) -> Option<Option<String>>) -> Vec<Out> {
        let mut out = Vec::new();
        let Some(active) = self.active.as_mut() else { return out };
        let Role::Host(session) = &mut active.role else {
            toast(&mut out, "Only the host can do that.");
            return out;
        };
        if let Some(now_play) = edit(session) {
            let body = session.encode();
            post(&mut out, active, body);
            if let Some(v) = now_play {
                play(&mut out, &v, 0.0, false);
            }
        }
        self.sync(&mut out);
        out
    }

    pub fn remove(&mut self, index: usize) -> Vec<Out> {
        self.host_edit(|s| s.remove_at(index).then_some(None))
    }

    /// Move a queued song to the front, so it plays next.
    pub fn to_front(&mut self, index: usize) -> Vec<Out> {
        self.host_edit(|s| {
            (index > 0 && index < s.queue.len()).then(|| {
                let track = s.queue.remove(index);
                s.queue.insert(0, track);
                None
            })
        })
    }

    pub fn play_queued(&mut self, index: usize) -> Vec<Out> {
        self.host_edit(|s| s.take_at(index).map(|t| Some(t.v)))
    }

    pub fn set_rules(&mut self, control_all: bool, guests_add: bool) -> Vec<Out> {
        let control = if control_all { Control::All } else { Control::Host };
        self.host_edit(|s| {
            s.set_rules(Rules { control, guests_add });
            Some(None)
        })
    }

    /// The host's upcoming songs, so guests can load them early.
    pub fn up_next(&mut self, ids: Vec<String>) -> Vec<Out> {
        let mut out = Vec::new();
        let Some(active) = self.active.as_mut() else { return out };
        let Role::Host(session) = &mut active.role else { return out };
        if session.set_next(ids) {
            let body = session.encode();
            post(&mut out, active, body);
        }
        out
    }

    /// The host's queue decides what plays. A guest's Next moves the host on
    /// (when everyone controls playback); anything else brings the guest back.
    pub fn guest_left(&mut self, skipped: bool, now: u64) -> Vec<Out> {
        let mut out = Vec::new();
        let Some(active) = self.active.as_mut() else { return out };
        let Role::Guest { view, now: host, offset, settle_until, .. } = &mut active.role else { return out };
        if skipped && view.as_ref().map_or(false, |v| v.rules.control == Control::All) {
            if let Ok(body) = serde_json::to_string(&Msg::Ctl { a: Action::Next, t: 0.0, by: active.name.clone() }) {
                post(&mut out, active, body);
            }
        } else if let Some(h) = host {
            *settle_until = now + SETTLE_MS;
            play(&mut out, &h.v, jam::position(h.t, h.paused, h.at, now, *offset), h.paused);
            toast(&mut out, "The host picks what plays. Add songs to the Jam queue instead.");
        }
        out
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const CODE: &str = "oxide-a1b2c3d4e5f6";
    const A: &str = "aaaaaaaaaaa";
    const B: &str = "bbbbbbbbbbb";

    fn posts(out: &[Out]) -> Vec<String> {
        out.iter().filter_map(|o| match o { Out::Post { body, .. } => Some(body.clone()), _ => None }).collect()
    }

    fn app<'a>(out: &'a [Out], what: &str) -> Option<&'a Value> {
        out.iter().rev().find_map(|o| match o { Out::App(v) if v["do"] == what => Some(v), _ => None })
    }

    /// Carry everything one side posted to the other.
    fn deliver(out: &[Out], to: &mut Engine, now: u64) -> Vec<Out> {
        posts(out).iter().flat_map(|body| to.incoming(body, now)).collect()
    }

    #[test]
    fn the_host_can_put_a_queued_song_next() {
        let (mut host, mut guest) = pair();
        host.add(B, "second");
        let out = host.add("ccccccccccc", "third");
        deliver(&out, &mut guest, 3_000);
        let out = host.to_front(1);
        let seen = deliver(&out, &mut guest, 4_000);
        let view = app(&seen, "view").expect("the guest hears of it");
        assert_eq!(view["queue"][0]["v"], "ccccccccccc");
        assert_eq!(view["queue"][1]["v"], B);
        assert!(posts(&host.to_front(0)).is_empty(), "already next: nothing to say");
        assert!(posts(&host.to_front(9)).is_empty(), "no such song");
    }

    /// A host playing `A`, and a guest who has joined and caught up.
    fn pair() -> (Engine, Engine) {
        let (mut host, mut guest) = (Engine::default(), Engine::default());
        host.player(A, 10.0, 200.0, false, false, 1_000);
        host.host("", CODE.into(), 1_000);
        let hello = guest.join(CODE, "Listener-1".into(), 2_000);
        let reply = deliver(&hello, &mut host, 2_100);
        let heard = deliver(&reply, &mut guest, 2_200);
        let start = app(&heard, "play").expect("the guest is told to play");
        assert_eq!(start["v"], A);
        assert!((start["t"].as_f64().unwrap() - 11.2).abs() < 0.2, "{start}");
        assert_eq!(app(&heard, "view").unwrap()["members"], json!(["Listener-1"]));
        assert_eq!(app(&heard, "view").unwrap()["song"], A);
        // The song has loaded where it should.
        guest.player(A, 11.2, 200.0, false, false, 2_200);
        (host, guest)
    }

    #[test]
    fn a_guest_adds_a_song_and_it_plays_when_the_hosts_song_runs_out() {
        let (mut host, mut guest) = pair();
        let ask = guest.add(B, "A song");
        let got = deliver(&ask, &mut host, 3_000);
        assert_eq!(app(&got, "view").unwrap()["queue"][0]["v"], B);
        let seen = deliver(&got, &mut guest, 3_100);
        assert_eq!(app(&seen, "view").unwrap()["queue"][0]["by"], "Listener-1");
        assert!(app(&seen, "play").is_none(), "no reload for a queue change");

        // Song A runs out and the player rolls on to something else.
        let end = host.player("ccccccccccc", 0.0, 180.0, false, false, 192_000);
        assert_eq!(app(&end, "play").unwrap()["v"], B);
        let started = host.player(B, 0.0, 180.0, false, false, 192_500);
        let follow = deliver(&started, &mut guest, 192_700);
        assert_eq!(app(&follow, "play").unwrap()["v"], B);
        assert_eq!(app(&follow, "view").unwrap()["queue"], json!([]));
    }

    #[test]
    fn the_song_now_playing_is_not_listed_as_coming_up() {
        let (mut host, _) = pair();
        host.up_next(vec![B.into(), "ccccccccccc".into()]);
        let moved = host.player(B, 0.0, 180.0, false, false, 20_000);
        let Some(Msg::State { next, .. }) = jam::decode(&posts(&moved)[0]) else { panic!("no state") };
        assert_eq!(next, vec!["ccccccccccc".to_string()]);
    }

    #[test]
    fn after_an_outage_both_sides_speak_up_again() {
        let (mut host, mut guest) = pair();
        assert!(matches!(jam::decode(&posts(&host.reconnected(30_000))[0]), Some(Msg::State { .. })));
        assert!(matches!(jam::decode(&posts(&guest.reconnected(30_000))[0]), Some(Msg::Hello { sent: 30_000, .. })));
        assert!(Engine::default().reconnected(30_000).is_empty());
    }

    #[test]
    fn a_call_on_a_guest_phone_pauses_nobody_else() {
        let (mut host, mut guest) = pair();
        let rules = host.set_rules(true, true);
        deliver(&rules, &mut guest, 11_000);
        guest.player(A, 1.0, 180.0, false, false, 20_000);
        assert!(guest.interrupted(A, 2.0, 180.0, 21_000).is_empty());
        // Carrying on afterwards asks nothing of the host either.
        assert!(posts(&guest.player(A, 2.0, 180.0, false, false, 30_000)).is_empty());
        // The host's own interruption is everyone's.
        assert!(!posts(&host.interrupted(A, 5.0, 180.0, 31_000)).is_empty());
    }

    #[test]
    fn a_skip_by_the_host_leaves_the_queue_alone() {
        let (mut host, mut guest) = pair();
        deliver(&guest.add(B, "A song"), &mut host, 3_000);
        let skipped = host.player("ccccccccccc", 0.0, 180.0, false, false, 20_000);
        assert!(app(&skipped, "play").is_none());
    }

    #[test]
    fn pause_and_seek_reach_the_guest() {
        let (mut host, mut guest) = pair();
        let paused = host.player(A, 30.0, 200.0, true, false, 20_000);
        let heard = deliver(&paused, &mut guest, 20_100);
        assert!(app(&heard, "pause").is_some());
        assert!(app(&heard, "seek").is_none(), "under two seconds out is left alone");
        let jumped = host.player(A, 90.0, 200.0, true, true, 21_000);
        let heard = deliver(&jumped, &mut guest, 21_100);
        assert!((app(&heard, "seek").unwrap()["t"].as_f64().unwrap() - 90.0).abs() < 0.1);
    }

    #[test]
    fn a_guest_controls_playback_only_when_allowed() {
        let (mut host, mut guest) = pair();
        assert!(posts(&guest.player(A, 20.0, 200.0, true, false, 30_000)).is_empty());
        guest.player(A, 20.0, 200.0, false, false, 31_000);
        deliver(&host.set_rules(true, true), &mut guest, 32_000);
        let ask = guest.player(A, 33.0, 200.0, true, false, 40_000);
        assert!(app(&deliver(&ask, &mut host, 40_100), "pause").is_some());
        let skip = guest.guest_left(true, 41_000);
        assert!(app(&deliver(&skip, &mut host, 41_100), "next").is_some());
    }

    #[test]
    fn a_guest_who_wanders_off_is_brought_back() {
        let (_, mut guest) = pair();
        let back = guest.guest_left(false, 10_000);
        assert_eq!(app(&back, "play").unwrap()["v"], A);
    }

    #[test]
    fn leaving_says_goodbye() {
        let (mut host, mut guest) = pair();
        let bye = guest.leave();
        assert!(bye.contains(&Out::Unfollow));
        assert_eq!(app(&bye, "view").unwrap()["active"], false);
        let seen = deliver(&bye, &mut host, 50_000);
        assert_eq!(app(&seen, "view").unwrap()["members"], json!([]));
    }

    #[test]
    fn a_bad_code_keeps_the_current_jam() {
        let (mut host, _) = pair();
        let out = host.join("nonsense", "x".into(), 1);
        assert!(app(&out, "toast").is_some());
        assert!(!out.contains(&Out::Unfollow));
    }
}
