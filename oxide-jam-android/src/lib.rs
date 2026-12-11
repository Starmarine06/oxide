//! Oxide Jam for Android. Kotlin makes two calls: `call` with a request as
//! JSON, and `next`, which waits for the next thing the player or the screen
//! should do. Everything else, the network included, happens here.

pub mod engine;
mod pairing;

use engine::{Engine, Out};
use serde_json::Value;
use std::io::{BufRead, BufReader};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::mpsc::{channel, Receiver, Sender};
use std::sync::{Arc, Mutex, OnceLock};
use std::time::{Duration, SystemTime, UNIX_EPOCH};

pub struct Jam {
    engine: Mutex<Engine>,
    /// Set false to end the thread listening to the relay.
    listening: Mutex<Option<Arc<AtomicBool>>>,
    to_app: Mutex<Sender<String>>,
    from_engine: Mutex<Receiver<String>>,
    pairing: pairing::Pairing,
}

fn now_ms() -> u64 {
    SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_millis() as u64).unwrap_or(0)
}

fn random_hex(n: usize) -> String {
    uuid::Uuid::new_v4().simple().to_string()[..n].to_string()
}

impl Jam {
    pub fn new() -> Arc<Self> {
        let (to_app, from_engine) = channel();
        Arc::new(Self {
            engine: Mutex::default(),
            listening: Mutex::default(),
            to_app: Mutex::new(to_app),
            from_engine: Mutex::new(from_engine),
            pairing: Default::default(),
        })
    }

    /// Run one step of the engine and carry out what it asks for.
    fn step(self: &Arc<Self>, f: impl FnOnce(&mut Engine) -> Vec<Out>) {
        // The lock is held while acting, so replies leave in order.
        let mut engine = self.engine.lock().unwrap_or_else(|e| e.into_inner());
        for out in f(&mut engine) {
            match out {
                Out::App(value) => {
                    let _ = self.to_app.lock().unwrap().send(value.to_string());
                }
                Out::Post { relay, topic, body } => post(format!("{relay}{topic}"), body),
                Out::Follow { relay, topic, since } => self.follow(relay, topic, since),
                Out::Unfollow => self.unfollow(),
            }
        }
    }

    fn emit(&self, event: Value) {
        let _ = self.to_app.lock().unwrap().send(event.to_string());
    }

    fn toast(&self, text: &str) {
        self.emit(serde_json::json!({ "do": "toast", "text": text }));
    }

    fn unfollow(&self) {
        if let Some(run) = self.listening.lock().unwrap().take() {
            run.store(false, Ordering::SeqCst);
        }
    }

    fn follow(self: &Arc<Self>, relay: String, topic: String, since: String) {
        self.unfollow();
        let run = Arc::new(AtomicBool::new(true));
        *self.listening.lock().unwrap() = Some(run.clone());
        let jam = self.clone();
        std::thread::spawn(move || {
            let mut since = since;
            // Said once per outage, so a lost connection doesn't nag.
            let mut warned = false;
            while run.load(Ordering::SeqCst) {
                let url = format!("{relay}{topic}/json?since={since}");
                let response = reqwest::blocking::Client::builder()
                    .timeout(None)
                    .connect_timeout(Duration::from_secs(10))
                    .build()
                    .and_then(|c| c.get(&url).send())
                    .and_then(|r| r.error_for_status());
                let Ok(response) = response else {
                    if !warned && run.load(Ordering::SeqCst) {
                        warned = true;
                        jam.toast("Can't reach the Jam. Check your connection; still trying.");
                    }
                    std::thread::sleep(Duration::from_secs(5));
                    continue;
                };
                if warned {
                    warned = false;
                    jam.toast("The Jam is connected again.");
                    // Others may have missed what happened meanwhile.
                    jam.step(|e| e.reconnected(now_ms()));
                }
                for line in BufReader::new(response).lines() {
                    if !run.load(Ordering::SeqCst) {
                        return;
                    }
                    let Ok(line) = line else { break };
                    let Ok(event) = serde_json::from_str::<Value>(&line) else { continue };
                    if let Some(id) = event["id"].as_str() {
                        since = id.to_string();
                    }
                    if event["event"] != "message" {
                        continue;
                    }
                    if let Some(text) = event["message"].as_str() {
                        jam.step(|e| {
                            // The Jam may have been left while we waited.
                            if run.load(Ordering::SeqCst) { e.incoming(text, now_ms()) } else { Vec::new() }
                        });
                    }
                }
                // The stream ended; carry on from where we were.
                std::thread::sleep(Duration::from_secs(2));
            }
        });
    }

    /// A request from the app, such as `{"op":"join","code":"oxide-..."}`.
    pub fn call(self: &Arc<Self>, request: &str) {
        let Ok(r) = serde_json::from_str::<Value>(request) else { return };
        let text = |key: &str| r[key].as_str().unwrap_or_default().to_string();
        let flag = |key: &str| r[key].as_bool().unwrap_or(false);
        let number = |key: &str| r[key].as_f64().unwrap_or(0.0);
        let index = r["index"].as_u64().map(|i| i as usize);
        let now = now_ms();
        let op = r["op"].as_str().unwrap_or_default();
        if op.starts_with("pair_") {
            return self.pairing_call(op, &r, now);
        }
        match op {
            "host" => self.step(|e| e.host(&text("relay"), format!("oxide-{}", random_hex(12)), now)),
            "join" => self.step(|e| e.join(&text("code"), format!("Listener-{}", random_hex(4)), now)),
            "leave" => self.step(|e| e.leave()),
            "interrupted" => self.step(|e| e.interrupted(&text("v"), number("elapsed"), number("duration"), now)),
            "player" => self.step(|e| {
                e.player(&text("v"), number("elapsed"), number("duration"), flag("paused"), flag("seeked"), now)
            }),
            "add" => self.step(|e| e.add(&text("v"), &text("title"))),
            "remove" => self.step(|e| index.map(|i| e.remove(i)).unwrap_or_default()),
            "to_front" => self.step(|e| index.map(|i| e.to_front(i)).unwrap_or_default()),
            "play_queued" => self.step(|e| index.map(|i| e.play_queued(i)).unwrap_or_default()),
            "rules" => self.step(|e| e.set_rules(flag("control_all"), flag("guests_add"))),
            "up_next" => {
                let ids = r["ids"].as_array().map(|a| a.iter().filter_map(|v| v.as_str().map(String::from)).collect());
                self.step(|e| e.up_next(ids.unwrap_or_default()))
            }
            "skip" => self.step(|e| e.guest_left(true, now)),
            "strayed" => self.step(|e| e.guest_left(false, now)),
            "sync" => self.step(|e| {
                let mut out = Vec::new();
                e.sync(&mut out);
                out
            }),
            _ => {}
        }
    }

    /// Wait up to `timeout` for the next thing the app should do.
    pub fn next(&self, timeout: Duration) -> Option<String> {
        self.from_engine.lock().unwrap_or_else(|e| e.into_inner()).recv_timeout(timeout).ok()
    }
}

fn post(url: String, body: String) {
    std::thread::spawn(move || {
        // A refused post (the relay's rate limit) is an error too.
        let sent = reqwest::blocking::Client::builder()
            .timeout(Duration::from_secs(5))
            .build()
            .and_then(|c| c.post(url).body(body).send())
            .and_then(|r| r.error_for_status());
        if let Err(e) = sent {
            eprintln!("jam publish: {e}");
        }
    });
}

/// The one Jam the app has.
pub fn global() -> &'static Arc<Jam> {
    static JAM: OnceLock<Arc<Jam>> = OnceLock::new();
    JAM.get_or_init(Jam::new)
}

/// The same two calls for the iPhone app, as plain C.
#[cfg(not(target_os = "android"))]
mod c {
    use super::*;
    use std::ffi::{c_char, CStr, CString};
    use std::panic::{catch_unwind, AssertUnwindSafe};

    /// # Safety
    /// `request` must be a NUL-terminated string.
    #[no_mangle]
    pub unsafe extern "C" fn oxide_jam_call(request: *const c_char) {
        if request.is_null() {
            return;
        }
        let Ok(request) = CStr::from_ptr(request).to_str() else { return };
        // A panic must not cross into Swift.
        let _ = catch_unwind(AssertUnwindSafe(|| global().call(request)));
    }

    /// Null when nothing came in time.
    #[no_mangle]
    pub extern "C" fn oxide_jam_next(timeout_ms: u64) -> *mut c_char {
        catch_unwind(AssertUnwindSafe(|| global().next(Duration::from_millis(timeout_ms))))
            .ok()
            .flatten()
            .and_then(|event| CString::new(event).ok())
            .map(CString::into_raw)
            .unwrap_or(std::ptr::null_mut())
    }

    /// # Safety
    /// `event` must come from `oxide_jam_next`, and only once.
    #[no_mangle]
    pub unsafe extern "C" fn oxide_jam_free(event: *mut c_char) {
        if !event.is_null() {
            drop(CString::from_raw(event));
        }
    }
}

#[cfg(target_os = "android")]
mod android {
    use super::*;
    use jni::objects::{JObject, JString};
    use jni::sys::{jlong, jstring};
    use jni::JNIEnv;
    use std::panic::{catch_unwind, AssertUnwindSafe};

    /// `OxideJam.call(request)`
    #[no_mangle]
    pub extern "system" fn Java_com_auramusic_app_oxidejam_OxideJam_call<'a>(
        mut env: JNIEnv<'a>,
        _this: JObject<'a>,
        request: JString<'a>,
    ) {
        let Ok(request) = env.get_string(&request).map(String::from) else { return };
        // A panic must not cross into Java.
        let _ = catch_unwind(AssertUnwindSafe(|| global().call(&request)));
    }

    /// `OxideJam.next(timeoutMs)`: null when nothing came in time.
    #[no_mangle]
    pub extern "system" fn Java_com_auramusic_app_oxidejam_OxideJam_next<'a>(
        env: JNIEnv<'a>,
        _this: JObject<'a>,
        timeout_ms: jlong,
    ) -> jstring {
        let event = catch_unwind(AssertUnwindSafe(|| global().next(Duration::from_millis(timeout_ms.max(0) as u64))))
            .ok()
            .flatten();
        event
            .and_then(|e| env.new_string(e).ok())
            .map(|s| s.into_raw())
            .unwrap_or(std::ptr::null_mut())
    }
}
