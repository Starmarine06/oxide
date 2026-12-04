//! "Continue here" on the phone: the networking around
//! `oxide_jam::handoff`. Kotlin sends `pair_*` requests and gets `pair_*`
//! events back on the same queue as the Jam's.

use crate::{now_ms, post, Jam};
use oxide_jam::handoff::{account_description, account_plan, Found, Handoff, Now, Offer, Pair, Plan};
use oxide_jam::DEFAULT_RELAY;
use serde_json::{json, Value};
use std::io::{BufRead, BufReader};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex};
use std::time::Duration;

struct Active {
    handoff: Handoff,
    run: Arc<AtomicBool>,
    shown: Option<Offer>,
    seen: u64,
    devices: Value,
}

#[derive(Default)]
pub struct Pairing(Mutex<Option<Active>>);

fn send(pair: &Pair, text: Option<String>) {
    if let Some(text) = text {
        post(format!("{}{}", pair.relay, pair.topic), text);
    }
}

impl Jam {
    /// Tell the app what changed: the offer on show and how far we have read.
    fn pair_update(&self, active: &mut Active, now: u64, force: bool) {
        let offer = active.handoff.offer(now);
        // Not again for a position that is merely ticking on.
        let same = match (&offer, &active.shown) {
            (Some(a), Some(b)) => a.v == b.v && (a.t - b.t).abs() < 15.0,
            (None, None) => true,
            _ => false,
        };
        if force || !same {
            self.emit(json!({ "do": "pair_offer", "offer": offer }));
            active.shown = offer;
        }
        let devices = json!(active.handoff.devices().iter().map(|d| json!({ "id": d.id, "name": d.name })).collect::<Vec<_>>());
        if force || devices != active.devices {
            self.emit(json!({ "do": "pair_devices", "devices": devices }));
            active.devices = devices;
        }
        // Saved by the app now and then, not on every second of playing.
        if force || active.handoff.seen.saturating_sub(active.seen) >= 30_000 {
            active.seen = active.handoff.seen;
            self.emit(json!({ "do": "pair_seen", "seen": active.seen }));
        }
    }

    fn pair_end(&self) -> Option<Active> {
        let old = self.pairing.0.lock().unwrap_or_else(|e| e.into_inner()).take();
        if let Some(old) = &old {
            old.run.store(false, Ordering::SeqCst);
        }
        old
    }

    pub(crate) fn pairing_call(self: &Arc<Self>, op: &str, r: &Value, now: u64) {
        let text = |key: &str| r[key].as_str().unwrap_or_default().to_string();
        if op == "pair_start" {
            let Some(pair) = Pair::parse(&text("link")) else {
                self.emit(json!({ "do": "pair_bad" }));
                return;
            };
            self.pair_end();
            let seen = r["seen"].as_u64().unwrap_or(0);
            let handoff = Handoff::new(pair.clone(), &text("device"), "Phone", seen);
            // Also how the computer learns we joined.
            send(&pair, handoff.ask(now));
            let run = Arc::new(AtomicBool::new(true));
            *self.pairing.0.lock().unwrap_or_else(|e| e.into_inner()) =
                Some(Active { handoff, run: run.clone(), shown: None, seen, devices: Value::Null });
            self.pair_follow(pair, run);
            return;
        }
        if op == "pair_stop" {
            if let Some(old) = self.pair_end() {
                send(&old.handoff.pair, old.handoff.goodbye(now));
            }
            self.emit(json!({ "do": "pair_offer", "offer": null }));
            return;
        }
        // What the app found in the account, and what to do about it.
        if op == "pair_account" {
            let Ok(found) = serde_json::from_value::<Vec<Found>>(r["found"].clone()) else { return };
            let event = match account_plan(&found, &text("current")) {
                Plan::Keep => return,
                Plan::Use(link) => json!({ "do": "pair_account", "plan": "use", "link": link }),
                // A fresh pairing, in case the app is to add the playlist.
                Plan::Missing => {
                    let Some(pair) = Pair::new(DEFAULT_RELAY) else { return };
                    let link = pair.link();
                    let description = account_description(&link);
                    json!({ "do": "pair_account", "plan": "missing", "link": link, "description": description })
                }
            };
            self.emit(event);
            return;
        }
        let mut guard = self.pairing.0.lock().unwrap_or_else(|e| e.into_inner());
        let Some(active) = guard.as_mut() else { return };
        let mut force = false;
        match op {
            // Once a second while the player is alive.
            "pair_report" => {
                if let Ok(state) = serde_json::from_value::<Now>(r["now"].clone()) {
                    active.handoff.report(state, now);
                }
                if active.handoff.unanswered(now) {
                    self.emit(json!({ "do": "pair_unanswered" }));
                }
                let message = active.handoff.tick(now);
                send(&active.handoff.pair, message);
            }
            "pair_look" if !active.handoff.playing() => send(&active.handoff.pair, active.handoff.ask(now)),
            "pair_dismiss" => {
                active.handoff.dismiss();
                force = true;
            }
            "pair_send" => match active.handoff.send_to(&text("to"), now) {
                Some(message) => send(&active.handoff.pair, Some(message)),
                None => self.emit(json!({ "do": "pair_nothing" })),
            },
            "pair_take" => {
                if let Some((offer, took)) = active.handoff.take(now) {
                    send(&active.handoff.pair, took);
                    self.emit(json!({ "do": "pair_play", "v": offer.v, "t": offer.t, "q": offer.q }));
                    force = true;
                }
            }
            _ => {}
        }
        self.pair_update(active, now, force);
    }

    fn pair_heard(&self, run: &AtomicBool, text: &str) {
        let mut guard = self.pairing.0.lock().unwrap_or_else(|e| e.into_inner());
        // Unpaired while this was on its way.
        if !run.load(Ordering::SeqCst) {
            return;
        }
        let Some(active) = guard.as_mut() else { return };
        let now = now_ms();
        let heard = active.handoff.incoming(text, now);
        if heard.pause {
            self.emit(json!({ "do": "pair_pause" }));
        }
        if let Some(offer) = heard.play {
            send(&active.handoff.pair, heard.reply);
            self.emit(json!({ "do": "pair_play", "v": offer.v, "t": offer.t, "q": offer.q }));
        }
        if heard.unpaired {
            run.store(false, Ordering::SeqCst);
            *guard = None;
            self.emit(json!({ "do": "pair_gone" }));
            return;
        }
        self.pair_update(active, now, false);
    }

    /// Listen for the computer, starting with what it said while we were away.
    fn pair_follow(self: &Arc<Self>, pair: Pair, run: Arc<AtomicBool>) {
        let jam = self.clone();
        std::thread::spawn(move || {
            let mut since = "12h".to_string();
            while run.load(Ordering::SeqCst) {
                let url = format!("{}{}/json?since={since}", pair.relay, pair.topic);
                // A time limit, so a connection that died quietly is replaced.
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
                        jam.pair_heard(&run, text);
                    }
                }
                std::thread::sleep(Duration::from_secs(2));
            }
        });
    }
}
