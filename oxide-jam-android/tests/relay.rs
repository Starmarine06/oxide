//! Two Jams talking through the real relay. Run on purpose, as it uses the
//! internet: `cargo test --test relay -- --ignored`

use oxide_jam_android::Jam;
use serde_json::Value;
use std::time::{Duration, Instant};

fn wait_for(jam: &Jam, what: &str, ok: impl Fn(&Value) -> bool) -> Value {
    let end = Instant::now() + Duration::from_secs(20);
    while Instant::now() < end {
        if let Some(event) = jam.next(Duration::from_millis(500)) {
            let value: Value = serde_json::from_str(&event).unwrap();
            if ok(&value) {
                return value;
            }
        }
    }
    panic!("never saw {what}");
}

#[test]
#[ignore]
fn a_guest_follows_a_host_through_the_real_relay() {
    let (host, guest) = (Jam::new(), Jam::new());
    host.call(r#"{"op":"player","v":"dQw4w9WgXcQ","elapsed":5,"duration":200,"paused":false}"#);
    host.call(r#"{"op":"host"}"#);
    let code = wait_for(&host, "the code", |v| v["do"] == "view" && v["active"] == true)["code"].as_str().unwrap().to_string();
    std::thread::sleep(Duration::from_secs(2));
    guest.call(&format!(r#"{{"op":"join","code":"{code}"}}"#));
    wait_for(&guest, "the host's song", |v| v["do"] == "play" && v["v"] == "dQw4w9WgXcQ");
    guest.call(r#"{"op":"add","v":"aaaaaaaaaaa","title":"Test song"}"#);
    wait_for(&host, "the added song", |v| v["queue"][0]["v"] == "aaaaaaaaaaa");
    wait_for(&guest, "the queue", |v| v["queue"][0]["v"] == "aaaaaaaaaaa");
    guest.call(r#"{"op":"leave"}"#);
    wait_for(&host, "the guest leaving", |v| v["members"].as_array().is_some_and(|m| m.is_empty()));
    host.call(r#"{"op":"leave"}"#);
}
