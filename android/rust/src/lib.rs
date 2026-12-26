//! YouMotion native core (Rust) for the Kotlin/Rust hybrid app.
//!
//! Ownership split: Kotlin owns UI, playback surface and storage; this
//! crate owns the CPU-bound, untrusted-input work — preset XML parsing,
//! keyframe/easing evaluation, scene-graph validation, cache budgeting
//! and effect-pack decryption/verification.
//!
//! Everything here is safe Rust except the thin JNI shim in
//! [`jni_bridge`], which contains panics and validates every argument
//! before touching it.

pub mod cache;
pub mod easing;
pub mod error;
pub mod keyframe;
pub mod model;
pub mod pack;
pub mod scene;
pub mod summary;
pub mod xml;

#[cfg(feature = "jni")]
mod jni_bridge;

pub use cache::{ByteLru, CacheBudget};
pub use easing::Easing;
pub use error::{CoreError, Result};
pub use model::{Effect, Keyframe, Layer, Media, Prop, Scene};
pub use scene::{validate, Issue, Severity};
pub use xml::{parse_preset, parse_preset_with_limits, ParseLimits};

pub const VERSION: &str = env!("CARGO_PKG_VERSION");

/// Parse + validate + summarise in one call; the main JNI entry point.
/// Always returns JSON: `{"ok":true,...}` or `{"ok":false,"error":...}`.
pub fn parse_summary_json(xml: &str) -> String {
    match parse_preset(xml) {
        Ok(scene) => {
            let issues = validate(&scene);
            summary::scene_summary_json(&scene, &issues)
        }
        Err(e) => summary::error_json(&e.to_string()),
    }
}

/// Parse + validate, returning the issue list as JSON.
pub fn validate_json(xml: &str) -> String {
    match parse_preset(xml) {
        Ok(scene) => summary::issues_json(&validate(&scene)),
        Err(e) => summary::error_json(&e.to_string()),
    }
}
