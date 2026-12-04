//! A Jam partner for testing a phone from a computer. It appends what it hears
//! to stdout, and takes requests (one JSON object a line) from the file named
//! by the first argument, as they are added to it.
//!
//! `cargo run --example peer -- requests.txt`

use oxide_jam_android::Jam;
use std::io::Write;
use std::time::Duration;

fn main() {
    let path = std::env::args().nth(1).expect("a file to read requests from");
    let jam = Jam::new();
    let mut done = 0;
    loop {
        let requests = std::fs::read_to_string(&path).unwrap_or_default();
        for line in requests.lines().skip(done) {
            if line.trim() == "quit" {
                return;
            }
            jam.call(line);
            done += 1;
        }
        while let Some(event) = jam.next(Duration::from_millis(200)) {
            println!("{event}");
            let _ = std::io::stdout().flush();
        }
    }
}
