//! Usage: cargo run --example preset_check -- <preset.xml> [more.xml...]
//! Prints one JSON summary line per file; exit code 1 if any file fails.

use std::process::ExitCode;

fn main() -> ExitCode {
    let mut failed = false;
    for path in std::env::args().skip(1) {
        match std::fs::read_to_string(&path) {
            Ok(xml) => {
                let json = youmotion_core::parse_summary_json(&xml);
                if json.contains("\"ok\":false") {
                    failed = true;
                }
                println!("{path}\t{json}");
            }
            Err(e) => {
                failed = true;
                println!("{path}\t{{\"ok\":false,\"error\":\"{e}\"}}");
            }
        }
    }
    if failed {
        ExitCode::FAILURE
    } else {
        ExitCode::SUCCESS
    }
}
