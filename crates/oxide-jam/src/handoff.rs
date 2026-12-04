//! "Continue here": two paired devices tell each other what they are playing,
//! so one can pick up where the other left off. Pure logic, like the Jam: the
//! apps do the networking.
//!
//! Messages go through the same public relay as the Jam, so they are sealed
//! with a key that only the two devices hold (it is part of the pairing link
//! and never sent to the relay). The relay keeps messages for about 12 hours,
//! which is why the other device doesn't have to be on at the same moment.

use base64::{engine::general_purpose::STANDARD as BASE64, Engine as _};
use chacha20poly1305::{aead::Aead, KeyInit, XChaCha20Poly1305, XNonce};
use serde::{Deserialize, Serialize};

use crate::{clean, normalize_relay, pct_decode, pct_encode, position, valid_video_id, DEFAULT_RELAY};

pub const PAIR_LINK: &str = "oxide://pair/";
const TOPIC_PREFIX: &str = "oxide-h-";
const KEY_LEN: usize = 32;
const NONCE_LEN: usize = 24;
/// Upcoming songs carried over.
pub const MAX_QUEUE_AHEAD: usize = 20;
const MAX_TEXT: usize = 80;
/// How long the relay keeps a message, and so how old an offer can be.
const KEPT_MS: u64 = 12 * 60 * 60 * 1000;
/// Requests older than this were meant for an earlier moment.
const FRESH_MS: u64 = 2 * 60 * 1000;

// The free relay allows 250 messages a day per network, shared with the Jam.
const SETTLE_MS: u64 = 3_000;
const GAP_PAUSE_MS: u64 = 15_000;
const GAP_PLAYING_MS: u64 = 180_000;
const GAP_ANSWER_MS: u64 = 3_000;
const MOST_A_DAY: u32 = 150;
const DAY_MS: u64 = 24 * 60 * 60 * 1000;
/// "Play this" is only meant for right now.
const PLAY_FRESH_MS: u64 = 30_000;
/// How long the other device gets to say it has started.
const ANSWER_MS: u64 = 15_000;
const MOST_DEVICES: usize = 6;

fn random(bytes: &mut [u8]) -> Option<()> {
    getrandom::getrandom(bytes).ok()
}

fn hex(bytes: &[u8]) -> String {
    bytes.iter().map(|b| format!("{b:02x}")).collect()
}

// Devices signed in to the same account find each other through a private
// playlist there, which holds the pairing link in its description.

/// The playlist's name. The apps look for exactly this.
pub const ACCOUNT_PLAYLIST: &str = "Oxide sync (keep private)";

/// What to put in its description.
pub fn account_description(link: &str) -> String {
    format!("Oxide uses this to carry your music between your devices. Don't share it or make it public. {link}")
}

/// A playlist of that name found among the account's own.
#[derive(Deserialize, Clone, Debug, Default)]
pub struct Found {
    pub id: String,
    #[serde(default)]
    pub description: String,
    /// "PRIVATE", "PUBLIC" or "UNLISTED"; empty if it isn't ours to edit.
    #[serde(default)]
    pub privacy: String,
}

/// What to do about what the account holds.
#[derive(Debug, PartialEq)]
pub enum Plan {
    /// Pair with this link.
    Use(String),
    /// Already paired with what the account holds.
    Keep,
    /// Nothing usable there: add a playlist, if the user wants syncing.
    Missing,
}

fn link_in(description: &str) -> Option<String> {
    let link = description.split_whitespace().find(|w| w.starts_with(PAIR_LINK))?;
    Pair::parse(link).map(|p| p.link())
}

/// `current` is the link this device is paired with, or empty. Only private
/// playlists count: a key others could read is no longer a key. With several,
/// every device picks the same one.
pub fn account_plan(found: &[Found], current: &str) -> Plan {
    let link = found
        .iter()
        .filter(|f| f.privacy == "PRIVATE")
        .filter_map(|f| link_in(&f.description).map(|link| (&f.id, link)))
        .min_by(|a, b| a.0.cmp(b.0));
    match link {
        Some((_, link)) if link == current => Plan::Keep,
        Some((_, link)) => Plan::Use(link),
        None => Plan::Missing,
    }
}

/// What two paired devices share.
#[derive(Clone, PartialEq)]
pub struct Pair {
    pub topic: String,
    key: [u8; KEY_LEN],
    pub relay: String,
}

impl Pair {
    pub fn new(relay: &str) -> Option<Self> {
        let mut id = [0u8; 12];
        let mut key = [0u8; KEY_LEN];
        random(&mut id)?;
        random(&mut key)?;
        Some(Self { topic: format!("{TOPIC_PREFIX}{}", hex(&id)), key, relay: normalize_relay(relay)? })
    }

    /// The link to hand to the other device. It holds the key: treat it like a
    /// password.
    pub fn link(&self) -> String {
        let mut link = format!("{PAIR_LINK}{}.{}", self.topic, hex(&self.key));
        if self.relay != DEFAULT_RELAY {
            link.push_str("?relay=");
            link.push_str(&pct_encode(&self.relay));
        }
        link
    }

    /// Reads a pairing link, the same without `oxide://pair/`, or a web page
    /// address with it after the `#`.
    pub fn parse(input: &str) -> Option<Self> {
        let s = input.trim();
        let s = s.rsplit_once('#').map_or(s, |(_, after)| after);
        let s = s.strip_prefix(PAIR_LINK).unwrap_or(s);
        let (body, query) = match s.split_once('?') {
            Some((b, q)) => (b, Some(q)),
            None => (s, None),
        };
        let (topic, key_hex) = body.trim_end_matches('/').split_once('.')?;
        let id = topic.strip_prefix(TOPIC_PREFIX)?;
        if id.len() != 24 || !id.bytes().all(|b| b.is_ascii_hexdigit()) {
            return None;
        }
        if key_hex.len() != KEY_LEN * 2 || !key_hex.is_ascii() {
            return None;
        }
        let mut key = [0u8; KEY_LEN];
        for (i, byte) in key.iter_mut().enumerate() {
            *byte = u8::from_str_radix(&key_hex[i * 2..i * 2 + 2], 16).ok()?;
        }
        let relay = match query.and_then(|q| q.split('&').find_map(|kv| kv.strip_prefix("relay="))) {
            Some(r) => normalize_relay(&pct_decode(r))?,
            None => DEFAULT_RELAY.to_string(),
        };
        Some(Self { topic: topic.to_string(), key, relay })
    }

    fn seal(&self, envelope: &Envelope) -> Option<String> {
        let plain = serde_json::to_vec(envelope).ok()?;
        let mut nonce = [0u8; NONCE_LEN];
        random(&mut nonce)?;
        let cipher = XChaCha20Poly1305::new((&self.key).into());
        let sealed = cipher.encrypt(XNonce::from_slice(&nonce), plain.as_slice()).ok()?;
        let mut out = nonce.to_vec();
        out.extend(sealed);
        Some(BASE64.encode(out))
    }

    /// `None` for anything not sealed with our key.
    fn open(&self, text: &str) -> Option<Envelope> {
        let bytes = BASE64.decode(text.trim()).ok()?;
        if bytes.len() <= NONCE_LEN {
            return None;
        }
        let (nonce, sealed) = bytes.split_at(NONCE_LEN);
        let cipher = XChaCha20Poly1305::new((&self.key).into());
        let plain = cipher.decrypt(XNonce::from_slice(nonce), sealed).ok()?;
        serde_json::from_slice(&plain).ok()
    }
}

/// What a device is playing.
#[derive(Serialize, Deserialize, Clone, Debug, Default, PartialEq)]
pub struct Now {
    pub v: String,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub artist: String,
    /// Position in seconds at `at`.
    pub t: f64,
    /// Length in seconds, zero if unknown.
    #[serde(default)]
    pub d: f64,
    pub p: bool,
    pub at: u64,
    /// When it was last actually in use, to tell which device is newer.
    #[serde(default)]
    pub used: u64,
    /// The songs after this one.
    #[serde(default)]
    pub q: Vec<String>,
}

impl Now {
    fn tidy(mut self) -> Option<Self> {
        if !valid_video_id(&self.v) {
            return None;
        }
        self.title = clean(&self.title, MAX_TEXT);
        self.artist = clean(&self.artist, MAX_TEXT);
        self.t = if self.t.is_finite() { self.t.max(0.0) } else { 0.0 };
        self.d = if self.d.is_finite() { self.d.max(0.0) } else { 0.0 };
        self.q.retain(|v| valid_video_id(v));
        self.q.truncate(MAX_QUEUE_AHEAD);
        Some(self)
    }
}

#[derive(Serialize, Deserialize, Clone, Debug, PartialEq)]
#[serde(tag = "k", rename_all = "lowercase")]
enum Body {
    Now { now: Now },
    /// "What are you playing?"
    Ask,
    /// "I've carried on from you, so stop."
    Took,
    /// "Play this." `to` is the device meant, or empty for whichever hears.
    Play { to: String, now: Now },
    Unpair,
}

#[derive(Serialize, Deserialize, Clone, Debug)]
struct Envelope {
    from: String,
    name: String,
    at: u64,
    body: Body,
}

/// Something to offer: carry on from the other device.
#[derive(Debug, Clone, PartialEq, Serialize)]
pub struct Offer {
    /// The other device's name.
    pub from: String,
    pub v: String,
    pub title: String,
    pub artist: String,
    /// Where to start, in seconds.
    pub t: f64,
    pub q: Vec<String>,
}

/// Another device in the pairing, as last heard.
#[derive(Debug, Clone, PartialEq, Serialize)]
pub struct Device {
    pub id: String,
    pub name: String,
    pub heard: u64,
}

/// What an incoming message means for this device.
#[derive(Debug, PartialEq, Default)]
pub struct Heard {
    /// The first message from the other device.
    pub paired: Option<String>,
    /// The other device carried on, so pause here.
    pub pause: bool,
    /// The other device ended the pairing.
    pub unpaired: bool,
    /// Music was sent here: play it, and post `reply`.
    pub play: Option<Offer>,
    pub reply: Option<String>,
}

/// One device's side of a pairing.
pub struct Handoff {
    pub pair: Pair,
    device: String,
    name: String,
    mine: Option<Now>,
    sent: Option<Now>,
    sent_at: u64,
    changed_at: u64,
    asked: bool,
    theirs: Option<(String, Now)>,
    /// Anything of the other device's no newer than this has been dealt with.
    /// The apps save it, so a restart doesn't offer old news.
    pub seen: u64,
    met: bool,
    day_start: u64,
    posted: u32,
    devices: Vec<Device>,
    /// When music was last sent away without an answer yet.
    waiting: Option<u64>,
    played: u64,
}

impl Handoff {
    /// `device` is a random id kept by the app; `name` is what the other side
    /// shows, such as "Phone" or "PC".
    pub fn new(pair: Pair, device: &str, name: &str, seen: u64) -> Self {
        Self {
            pair,
            device: device.to_string(),
            name: clean(name, 20),
            mine: None,
            sent: None,
            sent_at: 0,
            changed_at: 0,
            asked: false,
            theirs: None,
            seen,
            met: false,
            day_start: 0,
            posted: 0,
            devices: Vec::new(),
            waiting: None,
            played: 0,
        }
    }

    fn seal(&self, body: Body, now: u64) -> Option<String> {
        self.pair.seal(&Envelope { from: self.device.clone(), name: self.name.clone(), at: now, body })
    }

    /// Whether this device is playing right now.
    pub fn playing(&self) -> bool {
        self.mine.as_ref().is_some_and(|m| !m.p)
    }

    /// What this device's player is doing. Call it whenever that is known; the
    /// position is taken to be right at `now`.
    pub fn report(&mut self, state: Now, now: u64) {
        let Some(mut state) = Now { at: now, ..state }.tidy() else { return };
        let before = self.mine.as_ref();
        let flipped = before.is_some_and(|b| b.p != state.p);
        let moved = before.is_none_or(|b| {
            b.v != state.v || (position(b.t, b.p, b.at, now, 0) - state.t).abs() > 10.0
        });
        // A player that merely loaded a paused song hasn't been used.
        let used = !state.p || flipped;
        state.used = if used { now } else { before.map_or(0, |b| b.used) };
        if flipped || moved {
            self.changed_at = now;
        }
        if used {
            self.seen = self.seen.max(now);
        }
        self.mine = Some(state);
    }

    /// The message to post now, if it's time for one. Call every second or so.
    pub fn tick(&mut self, now: u64) -> Option<String> {
        if now.saturating_sub(self.day_start) >= DAY_MS {
            self.day_start = now;
            self.posted = 0;
        }
        let mine = self.mine.as_ref()?;
        if mine.used == 0 || self.posted >= MOST_A_DAY {
            return None;
        }
        let waited = now.saturating_sub(self.sent_at);
        let due = if self.asked {
            waited >= GAP_ANSWER_MS
        } else if now.saturating_sub(self.changed_at) < SETTLE_MS {
            false
        } else {
            match &self.sent {
                None => true,
                Some(s) if s.p != mine.p => waited >= GAP_PAUSE_MS,
                // The upcoming songs weren't known yet when we last posted.
                Some(s) if s.v == mine.v && s.q.is_empty() && !mine.q.is_empty() => waited >= GAP_PAUSE_MS,
                Some(s) => {
                    let jumped = (position(s.t, s.p, s.at, mine.at, 0) - mine.t).abs() > 10.0;
                    (s.v != mine.v || jumped) && waited >= GAP_PLAYING_MS
                }
            }
        };
        if !due {
            return None;
        }
        let mut state = mine.clone();
        // The position as of now, not as of the last report.
        state.t = position(state.t, state.p, state.at, now, 0);
        state.at = now;
        if !state.p {
            state.used = now;
        }
        let text = self.seal(Body::Now { now: state.clone() }, now)?;
        self.sent = Some(state);
        self.sent_at = now;
        self.asked = false;
        self.posted += 1;
        Some(text)
    }

    /// Posted when the app opens or comes forward, so the other device answers
    /// with exactly where it is.
    pub fn ask(&self, now: u64) -> Option<String> {
        self.seal(Body::Ask, now)
    }

    /// Posted when the user ends the pairing.
    pub fn goodbye(&self, now: u64) -> Option<String> {
        self.seal(Body::Unpair, now)
    }

    /// The other devices heard from lately.
    pub fn devices(&self) -> &[Device] {
        &self.devices
    }

    fn note_device(&mut self, id: &str, name: &str, at: u64) {
        if let Some(d) = self.devices.iter_mut().find(|d| d.id == id) {
            d.heard = d.heard.max(at);
        } else if self.devices.len() < MOST_DEVICES {
            self.devices.push(Device { id: id.to_string(), name: name.to_string(), heard: at });
        }
    }

    /// Move what this device has to another: the message to post. This one
    /// carries on until the other says it has started.
    pub fn send_to(&mut self, to: &str, now: u64) -> Option<String> {
        let mut state = self.mine.clone()?;
        state.t = position(state.t, state.p, state.at, now, 0);
        state.at = now;
        state.used = now;
        self.waiting = Some(now);
        self.seal(Body::Play { to: to.to_string(), now: state }, now)
    }

    /// True, once, when music was sent and nothing answered.
    pub fn unanswered(&mut self, now: u64) -> bool {
        let late = self.waiting.is_some_and(|at| now.saturating_sub(at) >= ANSWER_MS);
        if late {
            self.waiting = None;
        }
        late
    }

    pub fn incoming(&mut self, text: &str, now: u64) -> Heard {
        let mut heard = Heard::default();
        let Some(envelope) = self.pair.open(text) else { return heard };
        if envelope.from == self.device {
            return heard;
        }
        let name = clean(&envelope.name, 20);
        if !self.met {
            self.met = true;
            heard.paired = Some(name.clone());
        }
        let age = now.abs_diff(envelope.at);
        if age < KEPT_MS {
            self.note_device(&envelope.from, &name, envelope.at);
        }
        match envelope.body {
            Body::Now { now: state } => {
                if let Some(state) = state.tidy() {
                    if age < KEPT_MS && self.theirs.as_ref().is_none_or(|(_, t)| state.used >= t.used) {
                        self.theirs = Some((name, state));
                    }
                }
            }
            Body::Ask if age < FRESH_MS => self.asked = true,
            Body::Took if age < FRESH_MS => {
                heard.pause = self.playing();
                self.waiting = None;
            }
            Body::Play { to, now: state } if age < PLAY_FRESH_MS && envelope.at > self.played => {
                if to.is_empty() || to == self.device {
                    if let Some(state) = state.tidy() {
                        self.played = envelope.at;
                        self.seen = self.seen.max(now);
                        heard.play = Some(Offer {
                            from: name,
                            t: state.t,
                            v: state.v,
                            title: state.title,
                            artist: state.artist,
                            q: state.q,
                        });
                        heard.reply = self.seal(Body::Took, now);
                    }
                }
            }
            Body::Unpair if age < KEPT_MS => heard.unpaired = true,
            _ => {}
        }
        heard
    }

    /// What to offer right now: nothing while this device is playing, or when
    /// it has been used more recently than the other one.
    pub fn offer(&self, now: u64) -> Option<Offer> {
        let (from, theirs) = self.theirs.as_ref()?;
        if self.playing() || theirs.used <= self.seen || now.saturating_sub(theirs.used) >= KEPT_MS {
            return None;
        }
        let mut offer = Offer {
            from: from.clone(),
            v: theirs.v.clone(),
            title: theirs.title.clone(),
            artist: theirs.artist.clone(),
            t: position(theirs.t, theirs.p, theirs.at, now, 0),
            q: theirs.q.clone(),
        };
        // Played past the end with nothing more heard: start it again.
        if theirs.d > 0.0 && offer.t >= theirs.d - 3.0 {
            offer.t = 0.0;
        }
        Some(offer)
    }

    /// The user chose "not now".
    pub fn dismiss(&mut self) {
        if let Some((_, theirs)) = &self.theirs {
            self.seen = self.seen.max(theirs.used);
        }
    }

    /// The user chose "continue here": what to play, and the message telling
    /// the other device to stop.
    pub fn take(&mut self, now: u64) -> Option<(Offer, Option<String>)> {
        let offer = self.offer(now)?;
        self.seen = self.seen.max(now);
        Some((offer, self.seal(Body::Took, now)))
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const T: u64 = 1_800_000_000_000;

    fn two() -> (Handoff, Handoff) {
        let pair = Pair::new("").unwrap();
        let again = Pair::parse(&pair.link()).unwrap();
        (Handoff::new(pair, "phone", "Phone", 0), Handoff::new(again, "pc", "PC", 0))
    }

    fn song(v: &str, t: f64, paused: bool) -> Now {
        Now { v: v.into(), title: "Title".into(), t, d: 200.0, p: paused, q: vec!["bbbbbbbbbbb".into()], ..Now::default() }
    }

    /// The phone plays, then the message reaches the PC.
    fn played(phone: &mut Handoff, pc: &mut Handoff) -> u64 {
        phone.report(song("aaaaaaaaaaa", 10.0, false), T);
        let text = phone.tick(T + SETTLE_MS).unwrap();
        pc.incoming(&text, T + SETTLE_MS);
        T + SETTLE_MS
    }

    #[test]
    fn a_pairing_link_reads_back_and_bad_ones_do_not() {
        let pair = Pair::new("ntfy.example.com").unwrap();
        let read = Pair::parse(&pair.link()).unwrap();
        assert!(read == pair);
        let web = format!("https://starmarine06.github.io/oxide/pair/#{}", pair.link().trim_start_matches(PAIR_LINK));
        assert!(Pair::parse(&web).unwrap() == pair);
        assert!(Pair::parse("oxide://pair/oxide-h-123.abc").is_none());
        assert!(Pair::parse("oxide://join/oxide-abcdef").is_none());
        let plain_http = pair.link().replace("https%3A", "http%3A");
        assert!(Pair::parse(&plain_http).is_none());
    }

    #[test]
    fn the_relay_sees_nothing_and_others_cannot_write() {
        let (mut phone, mut pc) = two();
        phone.report(song("aaaaaaaaaaa", 10.0, false), T);
        let text = phone.tick(T + SETTLE_MS).unwrap();
        assert!(!text.contains("aaaaaaaaaaa") && !text.contains("Title"));
        let mut stranger = Handoff::new(Pair::new("").unwrap(), "x", "X", 0);
        assert_eq!(stranger.incoming(&text, T), Heard::default());
        assert_eq!(pc.incoming("not a message", T), Heard::default());
        let mut broken = text.clone();
        broken.replace_range(40..44, if &text[40..44] == "AAAA" { "BBBB" } else { "AAAA" });
        assert_eq!(pc.incoming(&broken, T), Heard::default());
        assert!(pc.offer(T).is_none());
    }

    #[test]
    fn the_other_device_is_offered_where_you_got_to() {
        let (mut phone, mut pc) = two();
        let at = played(&mut phone, &mut pc);
        let offer = pc.offer(at + 30_000).unwrap();
        assert_eq!(offer.from, "Phone");
        assert_eq!(offer.v, "aaaaaaaaaaa");
        assert!((offer.t - 43.0).abs() < 0.1, "{}", offer.t);
        assert_eq!(offer.q, vec!["bbbbbbbbbbb".to_string()]);
        // A song that has run out since starts over.
        assert_eq!(pc.offer(at + 400_000).unwrap().t, 0.0);
        // Too old to mean anything.
        assert!(pc.offer(at + KEPT_MS).is_none());
    }

    #[test]
    fn a_message_never_reaches_back_to_its_sender() {
        let (mut phone, _) = two();
        phone.report(song("aaaaaaaaaaa", 10.0, false), T);
        let text = phone.tick(T + SETTLE_MS).unwrap();
        assert_eq!(phone.incoming(&text, T), Heard::default());
        assert!(phone.offer(T).is_none());
    }

    #[test]
    fn nothing_is_offered_over_what_you_are_listening_to() {
        let (mut phone, mut pc) = two();
        let at = played(&mut phone, &mut pc);
        pc.report(song("ccccccccccc", 0.0, false), at + 1000);
        assert!(pc.offer(at + 2000).is_none());
        // Still nothing after pausing: this device is the newer one.
        pc.report(song("ccccccccccc", 5.0, true), at + 6000);
        assert!(pc.offer(at + 7000).is_none());
    }

    #[test]
    fn a_song_merely_loaded_paused_hides_nothing() {
        let (mut phone, mut pc) = two();
        pc.report(song("ccccccccccc", 0.0, true), T - 1000);
        assert!(pc.tick(T).is_none());
        let at = played(&mut phone, &mut pc);
        assert!(pc.offer(at).is_some());
    }

    #[test]
    fn dismissed_stays_dismissed_even_after_a_restart() {
        let (mut phone, mut pc) = two();
        let at = played(&mut phone, &mut pc);
        pc.dismiss();
        assert!(pc.offer(at).is_none());
        let mut restarted = Handoff::new(pc.pair.clone(), "pc", "PC", pc.seen);
        phone.report(song("aaaaaaaaaaa", 20.0, true), at + 7000);
        let paused = phone.tick(at + 20_000).unwrap();
        restarted.incoming(&paused, at + 20_000);
        // Something new happened on the phone, so it is worth offering again.
        assert!(restarted.offer(at + 21_000).is_some());
    }

    #[test]
    fn taking_over_pauses_the_other_one() {
        let (mut phone, mut pc) = two();
        let at = played(&mut phone, &mut pc);
        let (offer, took) = pc.take(at + 1000).unwrap();
        assert_eq!(offer.v, "aaaaaaaaaaa");
        let took = took.unwrap();
        assert!(phone.incoming(&took, at + 1500).pause);
        assert!(pc.offer(at + 2000).is_none());
        // Read again from the relay hours later, it does nothing.
        assert!(!phone.incoming(&took, at + 3_600_000).pause);
    }

    #[test]
    fn asking_gets_an_answer_straight_away() {
        let (mut phone, mut pc) = two();
        let at = played(&mut phone, &mut pc);
        assert!(phone.tick(at + 20_000).is_none());
        let ask = pc.ask(at + 20_000).unwrap();
        assert_eq!(phone.incoming(&ask, at + 20_000).paired.as_deref(), Some("PC"));
        assert!(phone.tick(at + 20_000).is_some());
    }

    #[test]
    fn it_is_sparing_with_the_relay() {
        let (mut phone, _) = two();
        let mut sent = 0;
        // Eight hours of three-and-a-half minute songs, ticking every second.
        for second in 0..8 * 3600u64 {
            let now = T + second * 1000;
            let v = format!("song{:07}", second / 210);
            phone.report(song(&v, (second % 210) as f64, false), now);
            sent += u32::from(phone.tick(now).is_some());
        }
        assert!(sent <= 140, "{sent}");
        // Skipping through songs posts nothing until it settles.
        for second in 0..60u64 {
            let now = T + DAY_MS + second * 1000;
            phone.report(song(&format!("skip{second:07}"), 0.0, false), now);
            assert!(phone.tick(now).is_none());
        }
    }

    #[test]
    fn pausing_is_told_soon() {
        let (mut phone, mut pc) = two();
        let at = played(&mut phone, &mut pc);
        phone.report(song("aaaaaaaaaaa", 40.0, true), at + 30_000);
        assert!(phone.tick(at + 31_000).is_none());
        let text = phone.tick(at + 34_000).unwrap();
        pc.incoming(&text, at + 34_000);
        let offer = pc.offer(at + 900_000).unwrap();
        assert!((offer.t - 40.0).abs() < 0.1);
    }

    #[test]
    fn a_queue_that_turns_up_late_is_still_sent() {
        let (mut phone, mut pc) = two();
        phone.report(Now { q: Vec::new(), ..song("aaaaaaaaaaa", 0.0, false) }, T);
        pc.incoming(&phone.tick(T + SETTLE_MS).unwrap(), T + SETTLE_MS);
        phone.report(song("aaaaaaaaaaa", 5.0, false), T + 5000);
        assert!(phone.tick(T + 10_000).is_none());
        let later = T + SETTLE_MS + GAP_PAUSE_MS;
        phone.report(song("aaaaaaaaaaa", (later - T) as f64 / 1000.0, false), later);
        pc.incoming(&phone.tick(later).unwrap(), later);
        assert_eq!(pc.offer(later).unwrap().q.len(), 1);
    }

    #[test]
    fn the_account_playlist_pairs_only_while_private() {
        let link = Pair::new("").unwrap().link();
        let other = Pair::new("").unwrap().link();
        let found = |id: &str, link: &str, privacy: &str| Found {
            id: id.into(),
            description: account_description(link),
            privacy: privacy.into(),
        };
        assert_eq!(account_plan(&[], ""), Plan::Missing);
        assert_eq!(account_plan(&[found("b", &link, "PRIVATE")], ""), Plan::Use(link.clone()));
        assert_eq!(account_plan(&[found("b", &link, "PRIVATE")], &link), Plan::Keep);
        // Made public, shared by link, or somebody else's.
        for privacy in ["PUBLIC", "UNLISTED", ""] {
            assert_eq!(account_plan(&[found("b", &link, privacy)], &link), Plan::Missing);
        }
        // Two devices made one each: both settle on the same.
        let both = [found("z", &link, "PRIVATE"), found("a", &other, "PRIVATE")];
        assert_eq!(account_plan(&both, &link), Plan::Use(other.clone()));
        let junk = Found { id: "a".into(), description: "my mix".into(), privacy: "PRIVATE".into() };
        assert_eq!(account_plan(&[junk], ""), Plan::Missing);
    }

    #[test]
    fn music_can_be_sent_to_the_other_device() {
        let (mut phone, mut pc) = two();
        let at = played(&mut phone, &mut pc);
        assert_eq!(pc.devices().len(), 1);
        assert_eq!(pc.devices()[0].name, "Phone");
        // The phone sends what it has to the PC.
        pc.incoming(&phone.ask(at).unwrap(), at);
        let send = phone.send_to("pc", at + 1000).unwrap();
        let heard = pc.incoming(&send, at + 1500);
        let offer = heard.play.unwrap();
        assert_eq!(offer.v, "aaaaaaaaaaa");
        assert!((offer.t - 14.0).abs() < 0.1, "{}", offer.t);
        // The phone keeps playing until the PC says it has started.
        assert!(phone.incoming(&heard.reply.unwrap(), at + 2000).pause);
        assert!(!phone.unanswered(at + 60_000));
        // Heard again from the relay, it does nothing.
        assert!(pc.incoming(&send, at + 2500).play.is_none());
        assert!(pc.incoming(&send, at + 3_600_000).play.is_none());
    }

    #[test]
    fn sending_to_a_device_that_is_not_there_is_noticed() {
        let (mut phone, mut pc) = two();
        phone.report(song("aaaaaaaaaaa", 10.0, false), T);
        let send = phone.send_to("some-other-device", T).unwrap();
        assert!(pc.incoming(&send, T).play.is_none());
        assert!(!phone.unanswered(T + 1000));
        assert!(phone.unanswered(T + ANSWER_MS));
        assert!(!phone.unanswered(T + ANSWER_MS + 1000));
        assert!(pc.send_to("phone", T).is_none(), "nothing to send");
    }

    #[test]
    fn unpairing_is_passed_on() {
        let (phone, mut pc) = two();
        let bye = phone.goodbye(T).unwrap();
        assert!(pc.incoming(&bye, T + 3_600_000).unpaired);
    }
}
