//! Jam sessions: the messages sent over the relay, the shared queue and who
//! may do what. Pure logic, no network, so it can be tested on its own.
//!
//! One relay topic carries both directions. The host's app is the authority:
//! guests send requests ("add this song", "skip"), the host applies the ones
//! the rules allow and publishes the new state.

#![allow(dead_code)] // wired into the plugin in the next step

use serde::{Deserialize, Serialize};

/// The relay refuses messages over 4,096 bytes. Stay well under it.
pub const MAX_MESSAGE_BYTES: usize = 3800;
pub const MAX_QUEUE: usize = 50;
pub const MAX_MEMBERS: usize = 10;
/// How many of the host's upcoming songs guests are told about.
pub const MAX_AHEAD: usize = 5;
const MAX_TITLE: usize = 40;
const MAX_NAME: usize = 20;

/// Who may start, pause, skip and seek.
#[derive(Serialize, Deserialize, Clone, Copy, Debug, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum Control {
    Host,
    All,
}

/// The host picks these and can change them any time.
#[derive(Serialize, Deserialize, Clone, Copy, Debug, PartialEq, Eq)]
pub struct Rules {
    pub control: Control,
    /// Guests may add songs to the queue.
    pub guests_add: bool,
}

impl Default for Rules {
    fn default() -> Self {
        Self { control: Control::Host, guests_add: true }
    }
}

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq)]
pub struct Track {
    pub v: String,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub by: String,
}

#[derive(Serialize, Deserialize, Clone, Copy, Debug, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum Action {
    Play,
    Pause,
    Next,
    Seek,
}

/// The host's answer to a `Hello`, used to compare the two clocks.
#[derive(Serialize, Deserialize, Clone, Debug, PartialEq)]
pub struct Echo {
    pub by: String,
    /// The guest's clock when it said hello.
    pub sent: u64,
    /// The host's clock when it answered.
    pub host: u64,
}

/// Everything that travels over the relay.
#[derive(Serialize, Deserialize, Clone, Debug, PartialEq)]
#[serde(tag = "k", rename_all = "lowercase")]
pub enum Msg {
    /// Host to everyone: the full truth.
    State {
        rev: u64,
        v: Option<String>,
        t: f64,
        p: bool,
        at: u64,
        q: Vec<Track>,
        members: Vec<String>,
        rules: Rules,
        #[serde(default, skip_serializing_if = "Option::is_none")]
        echo: Option<Echo>,
        /// The host's next few songs, so guests can load them early.
        #[serde(default)]
        next: Vec<String>,
    },
    /// Guest to host. `sent` is the guest's clock, so the host can echo it.
    Hello {
        by: String,
        #[serde(default)]
        sent: u64,
    },
    Add { v: String, title: String, by: String },
    Ctl { a: Action, #[serde(default)] t: f64, by: String },
    Bye { by: String },
}

/// What the host's own player should do after a guest request.
#[derive(Debug, PartialEq)]
pub struct Outcome {
    /// The shared state changed, so publish it.
    pub changed: bool,
    /// Something for the host's player to carry out.
    pub command: Option<(Action, f64)>,
}

const NOTHING: Outcome = Outcome { changed: false, command: None };

/// The host's copy of the session.
#[derive(Debug, Clone)]
pub struct Session {
    pub rev: u64,
    pub now: Option<String>,
    pub t: f64,
    pub paused: bool,
    pub at: u64,
    pub queue: Vec<Track>,
    pub members: Vec<String>,
    pub rules: Rules,
    pub next: Vec<String>,
    /// The upcoming songs last posted just for their own sake.
    told: Vec<String>,
}

pub fn valid_video_id(id: &str) -> bool {
    id.len() == 11 && id.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_')
}

/// Trim, drop control characters and cut to `max` characters.
fn clean(s: &str, max: usize) -> String {
    s.chars().filter(|c| !c.is_control()).collect::<String>().trim().chars().take(max).collect()
}

impl Session {
    pub fn new(rules: Rules) -> Self {
        Self { rev: 0, now: None, t: 0.0, paused: true, at: 0, queue: Vec::new(), members: Vec::new(), rules, next: Vec::new(), told: Vec::new() }
    }

    /// Apply a guest's request under the current rules.
    pub fn handle(&mut self, msg: &Msg) -> Outcome {
        match msg {
            Msg::Hello { by, .. } => {
                let name = clean(by, MAX_NAME);
                if name.is_empty() || self.members.contains(&name) || self.members.len() >= MAX_MEMBERS {
                    // Still publish, so a guest who just joined gets the state.
                    return Outcome { changed: true, command: None };
                }
                self.members.push(name);
                self.bump()
            }
            Msg::Bye { by } => {
                let name = clean(by, MAX_NAME);
                let before = self.members.len();
                self.members.retain(|m| *m != name);
                if self.members.len() != before { self.bump() } else { NOTHING }
            }
            Msg::Add { v, title, by } => {
                if !self.rules.guests_add || !valid_video_id(v) || self.queue.len() >= MAX_QUEUE {
                    return NOTHING;
                }
                self.queue.push(Track { v: v.clone(), title: clean(title, MAX_TITLE), by: clean(by, MAX_NAME) });
                self.bump()
            }
            Msg::Ctl { a, t, .. } => {
                if self.rules.control != Control::All {
                    return NOTHING;
                }
                Outcome { changed: false, command: Some((*a, if t.is_finite() { t.max(0.0) } else { 0.0 })) }
            }
            Msg::State { .. } => NOTHING,
        }
    }

    /// The host adds a song to its own queue (always allowed).
    pub fn host_add(&mut self, v: &str, title: &str, by: &str) -> bool {
        if !valid_video_id(v) || self.queue.len() >= MAX_QUEUE {
            return false;
        }
        self.queue.push(Track { v: v.to_string(), title: clean(title, MAX_TITLE), by: clean(by, MAX_NAME) });
        self.bump();
        true
    }

    /// Drop the song at `index` (the host tidying the queue).
    pub fn remove_at(&mut self, index: usize) -> bool {
        if index >= self.queue.len() {
            return false;
        }
        self.queue.remove(index);
        self.bump();
        true
    }

    /// Take the song at `index` out of the queue to play it now.
    pub fn take_at(&mut self, index: usize) -> Option<Track> {
        if index >= self.queue.len() {
            return None;
        }
        let t = self.queue.remove(index);
        self.bump();
        Some(t)
    }

    /// A song just started. If it is the one at the front of the queue, that
    /// entry is used up.
    pub fn take_if_head(&mut self, id: &str) -> bool {
        if self.queue.first().map_or(false, |t| t.v == id) {
            self.queue.remove(0);
            self.bump();
            true
        } else {
            false
        }
    }

    /// Take the next song off the front of the queue.
    pub fn pop_next(&mut self) -> Option<Track> {
        if self.queue.is_empty() {
            return None;
        }
        let t = self.queue.remove(0);
        self.bump();
        Some(t)
    }

    /// Record the host's upcoming songs. True when guests need telling now:
    /// the next two aren't in what they already have. Otherwise the list
    /// goes out with whatever is posted next.
    pub fn set_next(&mut self, ids: Vec<String>) -> bool {
        self.next = ids.into_iter().filter(|v| valid_video_id(v)).take(MAX_AHEAD).collect();
        let soon = &self.next[..self.next.len().min(2)];
        if soon.is_empty() || self.told.windows(soon.len()).any(|w| w == soon) {
            return false;
        }
        self.told = self.next.clone();
        self.bump();
        true
    }

    pub fn set_rules(&mut self, rules: Rules) {
        if rules != self.rules {
            self.rules = rules;
            self.bump();
        }
    }

    /// Record what the host is playing right now.
    pub fn set_playback(&mut self, v: Option<String>, t: f64, paused: bool, at: u64) {
        self.now = v;
        self.t = t;
        self.paused = paused;
        self.at = at;
        self.bump();
    }

    fn bump(&mut self) -> Outcome {
        self.rev += 1;
        Outcome { changed: true, command: None }
    }

    /// The message to publish. Songs are dropped from the end of the queue
    /// until it fits under the relay's size limit.
    pub fn encode(&self) -> String {
        self.encode_with(None)
    }

    /// The state, plus the answer to a guest's `Hello`.
    pub fn encode_reply(&self, by: &str, sent: u64, now: u64) -> String {
        self.encode_with(Some(Echo { by: clean(by, MAX_NAME), sent, host: now }))
    }

    fn encode_with(&self, echo: Option<Echo>) -> String {
        let mut q = self.queue.clone();
        loop {
            let msg = Msg::State {
                rev: self.rev,
                v: self.now.clone(),
                t: self.t,
                p: self.paused,
                at: self.at,
                q: q.clone(),
                members: self.members.clone(),
                rules: self.rules,
                echo: echo.clone(),
                next: self.next.clone(),
            };
            let text = serde_json::to_string(&msg).unwrap_or_default();
            if text.len() <= MAX_MESSAGE_BYTES || q.is_empty() {
                return text;
            }
            q.pop();
        }
    }
}

/// Read a message from the relay, ignoring anything that isn't one of ours.
pub fn decode(text: &str) -> Option<Msg> {
    serde_json::from_str(text).ok()
}

const PREFIX: &str = "oxide-";

/// The free public relay, used unless the host picks another.
pub const DEFAULT_RELAY: &str = "https://ntfy.sh/";

fn valid_code(code: &str) -> bool {
    code.starts_with(PREFIX) && code.len() <= 40 && code.chars().all(|c| c.is_ascii_alphanumeric() || c == '-')
}

/// Check a relay address and return it in one shape (with a trailing slash).
/// Empty means the default. Plain `http` is only allowed for a relay on this
/// computer, and addresses with logins, queries or odd characters are refused.
pub fn normalize_relay(input: &str) -> Option<String> {
    let s = input.trim();
    if s.is_empty() {
        return Some(DEFAULT_RELAY.to_string());
    }
    let full = if s.contains("://") { s.to_string() } else { format!("https://{s}") };
    let (scheme, rest) = full.split_once("://")?;
    let local = rest.starts_with("localhost") || rest.starts_with("127.0.0.1");
    if !(scheme == "https" || (scheme == "http" && local)) {
        return None;
    }
    if rest.is_empty() || !rest.chars().all(|c| c.is_ascii_alphanumeric() || ".-:/_".contains(c)) {
        return None;
    }
    let host = rest.split('/').next().unwrap_or("");
    if host.is_empty() || host.starts_with('.') || host.starts_with('-') {
        return None;
    }
    let mut out = format!("{scheme}://{rest}");
    if !out.ends_with('/') {
        out.push('/');
    }
    Some(out)
}

fn pct_encode(s: &str) -> String {
    s.bytes()
        .map(|b| if b.is_ascii_alphanumeric() || b"-._~".contains(&b) { (b as char).to_string() } else { format!("%{b:02X}") })
        .collect()
}

fn pct_decode(s: &str) -> String {
    let b = s.as_bytes();
    let mut out = Vec::with_capacity(b.len());
    let mut i = 0;
    while i < b.len() {
        if b[i] == b'%' && i + 2 < b.len() {
            let hex = std::str::from_utf8(&b[i + 1..i + 3]).ok().and_then(|h| u8::from_str_radix(h, 16).ok());
            if let Some(v) = hex {
                out.push(v);
                i += 3;
                continue;
            }
        }
        out.push(b[i]);
        i += 1;
    }
    String::from_utf8_lossy(&out).into_owned()
}

/// Where a join request points.
#[derive(Debug, PartialEq, Clone)]
pub struct Join {
    pub code: String,
    pub relay: String,
}

/// What to read out to a friend: the bare code on the default relay,
/// `code@host` on another.
pub fn share_code(code: &str, relay: &str) -> String {
    if relay == DEFAULT_RELAY {
        code.to_string()
    } else {
        format!("{code}@{}", relay.trim_start_matches("https://").trim_end_matches('/'))
    }
}

/// The shareable link for a session.
pub fn link(code: &str, relay: &str) -> String {
    if relay == DEFAULT_RELAY {
        format!("oxide://join/{code}")
    } else {
        format!("oxide://join/{code}?relay={}", pct_encode(relay))
    }
}

/// Accept a bare code, `code@relay-host`, or an `oxide://join/<code>` link
/// (with an optional `?relay=` for a custom relay).
pub fn parse_join(input: &str) -> Option<Join> {
    let s = input.trim();
    let (body, query) = match s.strip_prefix("oxide://join/") {
        Some(r) => match r.split_once('?') {
            Some((b, q)) => (b, Some(q)),
            None => (r, None),
        },
        None => (s, None),
    };
    let body = body.trim_end_matches('/');
    let (code, host) = match body.split_once('@') {
        Some((c, h)) => (c, Some(h.to_string())),
        None => (body, None),
    };
    if !valid_code(code) {
        return None;
    }
    let from_query = query.and_then(|q| q.split('&').find_map(|kv| kv.strip_prefix("relay="))).map(pct_decode);
    let relay = match from_query.or(host) {
        Some(r) => normalize_relay(&r)?,
        None => DEFAULT_RELAY.to_string(),
    };
    Some(Join { code: code.to_string(), relay })
}

/// A hello that took longer than this to be answered says nothing useful.
const MAX_ROUND_TRIP_MS: u64 = 10_000;

/// How far the host's clock is ahead of the guest's, in milliseconds. `sent`
/// and `received` are the guest's clock, `host` is the host's, and the two
/// legs through the relay are assumed to take about as long as each other.
pub fn clock_offset(sent: u64, host: u64, received: u64) -> Option<i64> {
    let round_trip = received.checked_sub(sent)?;
    (round_trip <= MAX_ROUND_TRIP_MS).then(|| host as i64 - (sent + round_trip / 2) as i64)
}

/// Where the host's song is now, in seconds. It was at `t` when the host's
/// clock read `at`; `now` is the guest's clock and `offset` bridges the two.
pub fn position(t: f64, paused: bool, at: u64, now: u64, offset: i64) -> f64 {
    if paused {
        return t;
    }
    t + (now as i64 + offset - at as i64).max(0) as f64 / 1000.0
}

/// What the host was last heard playing.
#[derive(Debug, Clone, PartialEq)]
pub struct HostNow {
    pub v: String,
    pub t: f64,
    pub paused: bool,
    pub at: u64,
}

/// What a guest's player reports after a play, pause or seek.
#[derive(Debug, Clone, Copy)]
pub struct Local<'a> {
    pub v: &'a str,
    pub elapsed: f64,
    pub duration: f64,
    pub paused: bool,
    /// Play/pause flipped.
    pub flipped: bool,
    /// The position jumped.
    pub jumped: bool,
}

/// The request a guest should send, if the change was the listener's own.
/// Changes made to follow the host leave the player matching the host, so
/// they ask for nothing.
pub fn guest_request(host: &HostNow, local: Local, now: u64, offset: i64) -> Option<(Action, f64)> {
    if local.v != host.v || ended_naturally(local.elapsed, local.duration) {
        return None;
    }
    if local.flipped && local.paused != host.paused {
        return Some((if local.paused { Action::Pause } else { Action::Play }, 0.0));
    }
    let expected = position(host.t, host.paused, host.at, now, offset);
    (local.jumped && (local.elapsed - expected).abs() > 2.5).then_some((Action::Seek, local.elapsed))
}

/// True when a song has played to its end, so the next one is up.
pub fn ended_naturally(elapsed: f64, duration: f64) -> bool {
    duration > 0.0 && elapsed >= duration - 3.0
}

#[cfg(test)]
mod tests {
    use super::*;

    const ID: &str = "dQw4w9WgXcQ";

    fn add(v: &str) -> Msg {
        Msg::Add { v: v.into(), title: "A song".into(), by: "Sam".into() }
    }

    #[test]
    fn guests_can_add_by_default() {
        let mut s = Session::new(Rules::default());
        let out = s.handle(&add(ID));
        assert!(out.changed);
        assert_eq!(s.queue.len(), 1);
        assert_eq!(s.queue[0].by, "Sam");
    }

    #[test]
    fn host_can_switch_adding_off() {
        let mut s = Session::new(Rules { guests_add: false, ..Rules::default() });
        assert_eq!(s.handle(&add(ID)), NOTHING);
        assert!(s.queue.is_empty());
        assert!(s.host_add(ID, "Mine", "Host"), "the host can always add");
    }

    #[test]
    fn rejects_bad_video_ids() {
        let mut s = Session::new(Rules::default());
        for bad in ["", "short", "has spaces!!", "waytoolongforavideoid", "../../etc/pw"] {
            assert_eq!(s.handle(&add(bad)), NOTHING, "{bad}");
        }
    }

    #[test]
    fn playback_control_follows_the_rule() {
        let ctl = Msg::Ctl { a: Action::Pause, t: 0.0, by: "Sam".into() };
        let mut host_only = Session::new(Rules::default());
        assert_eq!(host_only.handle(&ctl), NOTHING);
        let mut everyone = Session::new(Rules { control: Control::All, ..Rules::default() });
        assert_eq!(everyone.handle(&ctl).command, Some((Action::Pause, 0.0)));
    }

    #[test]
    fn seek_position_is_sanitised() {
        let mut s = Session::new(Rules { control: Control::All, ..Rules::default() });
        let c = |t: f64| Msg::Ctl { a: Action::Seek, t, by: "x".into() };
        assert_eq!(s.handle(&c(-5.0)).command, Some((Action::Seek, 0.0)));
        assert_eq!(s.handle(&c(f64::NAN)).command, Some((Action::Seek, 0.0)));
        assert_eq!(s.handle(&c(42.5)).command, Some((Action::Seek, 42.5)));
    }

    #[test]
    fn members_join_and_leave_without_duplicates() {
        let mut s = Session::new(Rules::default());
        s.handle(&Msg::Hello { by: "Sam".into(), sent: 0 });
        s.handle(&Msg::Hello { by: "Sam".into(), sent: 0 });
        s.handle(&Msg::Hello { by: "Alex".into(), sent: 0 });
        assert_eq!(s.members, vec!["Sam", "Alex"]);
        s.handle(&Msg::Bye { by: "Sam".into() });
        assert_eq!(s.members, vec!["Alex"]);
    }

    #[test]
    fn titles_and_names_are_cleaned_and_cut() {
        let mut s = Session::new(Rules::default());
        s.handle(&Msg::Add { v: ID.into(), title: format!("  evil\n\u{7}{}", "x".repeat(200)), by: "n\u{0}ame".into() });
        assert!(!s.queue[0].title.contains('\n'));
        assert_eq!(s.queue[0].title.chars().count(), 40);
        assert_eq!(s.queue[0].by, "name");
    }

    #[test]
    fn queue_has_a_hard_cap() {
        let mut s = Session::new(Rules::default());
        for _ in 0..MAX_QUEUE + 10 {
            s.handle(&add(ID));
        }
        assert_eq!(s.queue.len(), MAX_QUEUE);
    }

    #[test]
    fn state_message_always_fits_the_relay_limit() {
        let mut s = Session::new(Rules::default());
        for i in 0..MAX_QUEUE {
            s.handle(&Msg::Add { v: ID.into(), title: "Ж".repeat(60), by: format!("guest-with-a-long-name-{i}") });
        }
        for i in 0..MAX_MEMBERS {
            s.handle(&Msg::Hello { by: format!("member-number-{i:02}-xxxx"), sent: 0 });
        }
        let text = s.encode();
        assert!(text.len() <= MAX_MESSAGE_BYTES, "{} bytes", text.len());
        assert!(text.len() < 4096);
        // Whatever was cut, what remains still reads back.
        assert!(matches!(decode(&text), Some(Msg::State { .. })));
    }

    #[test]
    fn each_change_bumps_the_revision() {
        let mut s = Session::new(Rules::default());
        let r0 = s.rev;
        s.handle(&add(ID));
        s.set_playback(Some(ID.into()), 12.0, false, 1);
        s.set_rules(Rules { control: Control::All, guests_add: true });
        assert_eq!(s.rev, r0 + 3);
        s.set_rules(Rules { control: Control::All, guests_add: true });
        assert_eq!(s.rev, r0 + 3, "no change, no new revision");
    }

    #[test]
    fn pop_next_takes_from_the_front() {
        let mut s = Session::new(Rules::default());
        s.host_add("aaaaaaaaaaa", "one", "h");
        s.host_add("bbbbbbbbbbb", "two", "h");
        assert_eq!(s.pop_next().unwrap().v, "aaaaaaaaaaa");
        assert_eq!(s.queue.len(), 1);
    }

    #[test]
    fn messages_survive_a_round_trip_and_junk_is_ignored() {
        let m = add(ID);
        assert_eq!(decode(&serde_json::to_string(&m).unwrap()), Some(m));
        assert_eq!(decode("not json"), None);
        assert_eq!(decode("{\"k\":\"launch-missiles\"}"), None);
        // The old plugin's plain state message is not a Jam message.
        assert_eq!(decode("{\"v\":\"dQw4w9WgXcQ\",\"t\":1,\"p\":false,\"at\":1}"), None);
    }

    fn join(code: &str, relay: &str) -> Option<Join> {
        Some(Join { code: code.into(), relay: relay.into() })
    }

    #[test]
    fn join_accepts_codes_and_links() {
        assert_eq!(parse_join("oxide-a1b2c3d4e5f6"), join("oxide-a1b2c3d4e5f6", DEFAULT_RELAY));
        assert_eq!(parse_join("  oxide://join/oxide-a1b2c3d4e5f6/ "), join("oxide-a1b2c3d4e5f6", DEFAULT_RELAY));
        assert_eq!(parse_join(&link("oxide-abc123", DEFAULT_RELAY)), join("oxide-abc123", DEFAULT_RELAY));
        assert_eq!(parse_join("oxide://join/other"), None);
        assert_eq!(parse_join("oxide-../x"), None);
        assert_eq!(parse_join(""), None);
    }

    #[test]
    fn a_custom_relay_travels_with_the_code_and_the_link() {
        let relay = "https://ntfy.example.com/";
        let code = "oxide-a1b2c3d4e5f6";
        assert_eq!(share_code(code, relay), "oxide-a1b2c3d4e5f6@ntfy.example.com");
        assert_eq!(parse_join(&share_code(code, relay)), join(code, relay));
        let l = link(code, relay);
        assert!(l.starts_with("oxide://join/oxide-a1b2c3d4e5f6?relay=https%3A%2F%2Fntfy.example.com%2F"), "{l}");
        assert_eq!(parse_join(&l), join(code, relay));
        assert_eq!(share_code(code, DEFAULT_RELAY), code, "default relay needs no suffix");
    }

    #[test]
    fn bad_relays_in_a_code_are_refused() {
        assert_eq!(parse_join("oxide-abc123@evil.com/x?y"), None);
        assert_eq!(parse_join("oxide-abc123@user:pw@host.com"), None);
        assert_eq!(parse_join("oxide://join/oxide-abc123?relay=http%3A%2F%2Fevil.com"), None);
    }

    #[test]
    fn relay_addresses_are_checked() {
        assert_eq!(normalize_relay(""), Some(DEFAULT_RELAY.into()));
        assert_eq!(normalize_relay("  "), Some(DEFAULT_RELAY.into()));
        assert_eq!(normalize_relay("ntfy.example.com"), Some("https://ntfy.example.com/".into()));
        assert_eq!(normalize_relay("https://ntfy.example.com:8443/sub"), Some("https://ntfy.example.com:8443/sub/".into()));
        assert_eq!(normalize_relay("http://localhost:8080"), Some("http://localhost:8080/".into()));
        assert_eq!(normalize_relay("http://example.com"), None, "plain http only for this computer");
        assert_eq!(normalize_relay("https://user:pw@example.com"), None);
        assert_eq!(normalize_relay("https://exa mple.com"), None);
        assert_eq!(normalize_relay("https://example.com/?x=1"), None);
        assert_eq!(normalize_relay("ftp://example.com"), None);
        assert_eq!(normalize_relay("https://-bad.com"), None);
    }

    #[test]
    fn percent_decoding_never_panics() {
        assert_eq!(pct_decode("a%2Fb"), "a/b");
        assert_eq!(pct_decode("100%"), "100%");
        assert_eq!(pct_decode("%zz%"), "%zz%");
        assert_eq!(pct_decode("é%"), "é%");
        assert_eq!(pct_decode(&pct_encode("https://x.y/z?q=é")), "https://x.y/z?q=é");
    }

    #[test]
    fn queue_edits_by_position() {
        let mut s = Session::new(Rules::default());
        for id in ["aaaaaaaaaaa", "bbbbbbbbbbb", "ccccccccccc"] {
            s.host_add(id, id, "h");
        }
        assert!(!s.remove_at(9));
        assert!(s.remove_at(1));
        assert_eq!(s.queue.iter().map(|t| t.v.as_str()).collect::<Vec<_>>(), ["aaaaaaaaaaa", "ccccccccccc"]);
        assert_eq!(s.take_at(1).unwrap().v, "ccccccccccc");
        assert!(s.take_at(5).is_none());
    }

    #[test]
    fn starting_the_front_song_uses_up_its_queue_entry() {
        let mut s = Session::new(Rules::default());
        s.host_add("aaaaaaaaaaa", "one", "h");
        s.host_add("bbbbbbbbbbb", "two", "h");
        assert!(!s.take_if_head("bbbbbbbbbbb"), "only the front entry counts");
        assert!(s.take_if_head("aaaaaaaaaaa"));
        assert_eq!(s.queue.len(), 1);
    }

    #[test]
    fn a_song_that_ran_out_counts_as_ended() {
        assert!(ended_naturally(198.0, 200.0));
        assert!(ended_naturally(200.0, 200.0));
        assert!(!ended_naturally(60.0, 200.0), "skipped part way");
        assert!(!ended_naturally(5.0, 0.0), "no duration known");
    }

    #[test]
    fn a_guest_asks_only_for_its_own_changes() {
        let host = HostNow { v: ID.into(), t: 10.0, paused: false, at: 1_000 };
        let base = Local { v: ID, elapsed: 12.0, duration: 200.0, paused: false, flipped: false, jumped: false };
        let ask = |l: Local| guest_request(&host, l, 3_000, 0);
        assert_eq!(ask(Local { paused: true, flipped: true, ..base }), Some((Action::Pause, 0.0)));
        assert_eq!(ask(Local { elapsed: 90.0, jumped: true, ..base }), Some((Action::Seek, 90.0)));
        // Following the host must not echo back to it.
        assert_eq!(ask(Local { flipped: true, ..base }), None);
        assert_eq!(ask(Local { jumped: true, ..base }), None);
        // Nor another song, or the pause when a song runs out.
        assert_eq!(ask(Local { v: "bbbbbbbbbbb", paused: true, flipped: true, ..base }), None);
        assert_eq!(ask(Local { elapsed: 199.0, paused: true, flipped: true, ..base }), None);
        let paused = HostNow { paused: true, ..host.clone() };
        assert_eq!(guest_request(&paused, Local { flipped: true, ..base }, 3_000, 0), Some((Action::Play, 0.0)));
    }

    #[test]
    fn upcoming_songs_are_posted_only_every_few_songs() {
        let ids: Vec<String> = (0..9).map(|i| format!("song-numbr{i}")).collect();
        let mut s = Session::new(Rules::default());
        assert!(s.set_next(ids[0..5].to_vec()), "first list goes at once");
        assert!(!s.set_next(ids[1..6].to_vec()), "guests already have the next two");
        assert!(!s.set_next(ids[3..8].to_vec()));
        assert!(s.set_next(ids[4..9].to_vec()), "running out");
        assert!(s.set_next(vec![ID.into()]), "a different song is next");
        assert!(!s.set_next(vec!["bad".into()]));
        assert!(s.next.is_empty());
        s.set_next(ids.clone());
        assert!(matches!(decode(&s.encode()), Some(Msg::State { next, .. }) if next.len() == MAX_AHEAD));
    }

    #[test]
    fn a_wrong_guest_clock_does_not_move_the_position() {
        // The guest's clock is 5 s ahead. Each leg through the relay takes 200 ms.
        let offset = clock_offset(105_000, 100_200, 105_400).unwrap();
        assert_eq!(offset, -5_000);
        // 3 s after the host reported 10 s into the song.
        assert_eq!(position(10.0, false, 100_000, 108_000, offset), 13.0);
        // And 5 s behind.
        let offset = clock_offset(95_000, 100_200, 95_400).unwrap();
        assert_eq!(position(10.0, false, 100_000, 98_000, offset), 13.0);
        assert_eq!(position(10.0, true, 100_000, 108_000, offset), 10.0, "paused stays put");
        assert_eq!(clock_offset(0, 100_000, 20_000), None, "too slow to trust");
        assert_eq!(clock_offset(2_000, 100_000, 1_000), None, "clock jumped back");
    }
}
