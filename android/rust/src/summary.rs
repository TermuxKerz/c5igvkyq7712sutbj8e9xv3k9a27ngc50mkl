//! Compact JSON summaries for crossing the JNI boundary.
//!
//! Hand-rolled (no serde) to keep the .so small; every string goes
//! through [`escape_json`]. The full scene stays in Rust/Kotlin native
//! structures — JSON here is only for counts, metadata and issues.

use crate::model::Scene;
use crate::scene::{count_by_severity, Issue, Severity};
use std::collections::BTreeMap;

pub fn escape_json(s: &str) -> String {
    let mut out = String::with_capacity(s.len() + 2);
    for ch in s.chars() {
        match ch {
            '"' => out.push_str("\\\""),
            '\\' => out.push_str("\\\\"),
            '\n' => out.push_str("\\n"),
            '\r' => out.push_str("\\r"),
            '\t' => out.push_str("\\t"),
            c if (c as u32) < 0x20 => out.push_str(&format!("\\u{:04x}", c as u32)),
            c => out.push(c),
        }
    }
    out
}

fn quoted(s: &str) -> String {
    format!("\"{}\"", escape_json(s))
}

/// `{"ok":true,"title":...,"layerCount":...,"effects":{...},...}`
pub fn scene_summary_json(scene: &Scene, issues: &[Issue]) -> String {
    let all: Vec<_> = scene.layers.iter().flat_map(|l| l.walk()).collect();
    let keyframes: usize = all
        .iter()
        .flat_map(|l| {
            l.props
                .iter()
                .chain(l.effects.iter().flat_map(|e| e.props.iter()))
        })
        .map(|(_, p)| p.keyframes.len())
        .sum();
    let mut effects: BTreeMap<&str, usize> = BTreeMap::new();
    for layer in &all {
        for effect in &layer.effects {
            if !effect.short.is_empty() {
                *effects.entry(effect.short.as_str()).or_insert(0) += 1;
            }
        }
    }
    let effects_json: Vec<String> = effects
        .iter()
        .map(|(name, count)| format!("{}:{}", quoted(name), count))
        .collect();
    let (errors, warnings) = count_by_severity(issues);
    format!(
        "{{\"ok\":true,\"title\":{},\"width\":{},\"height\":{},\"bgArgb\":{},\"totalMs\":{},\"fps\":{},\"layerCount\":{},\"topLevelLayers\":{},\"mediaCount\":{},\"keyframeCount\":{},\"bookmarkCount\":{},\"effects\":{{{}}},\"issueErrors\":{},\"issueWarnings\":{}}}",
        quoted(&scene.title),
        scene.width,
        scene.height,
        scene.bg_argb as i32,
        scene.total_ms,
        scene.fps,
        all.len(),
        scene.layers.len(),
        scene.media.len(),
        keyframes,
        scene.bookmarks.len(),
        effects_json.join(","),
        errors,
        warnings,
    )
}

pub fn issues_json(issues: &[Issue]) -> String {
    let items: Vec<String> = issues
        .iter()
        .map(|issue| {
            format!(
                "{{\"severity\":{},\"code\":{},\"layerId\":{},\"message\":{}}}",
                quoted(match issue.severity {
                    Severity::Error => "error",
                    Severity::Warning => "warning",
                }),
                quoted(issue.code),
                issue
                    .layer_id
                    .as_deref()
                    .map(quoted)
                    .unwrap_or_else(|| "null".into()),
                quoted(&issue.message),
            )
        })
        .collect();
    format!("{{\"ok\":true,\"issues\":[{}]}}", items.join(","))
}

pub fn error_json(message: &str) -> String {
    format!("{{\"ok\":false,\"error\":{}}}", quoted(message))
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::scene::validate;
    use crate::xml::parse_preset;

    #[test]
    fn summary_counts_and_escapes() {
        let xml = r#"<scene title="Judul &quot;x&quot; \ tes" width="1080" height="1920" totalTime="5000" fps="60">
          <shape id="1" startTime="0" endTime="5000">
            <transform><opacity value="1"><kf t="0" v="0"/><kf t="1" v="1"/></opacity></transform>
            <effect id="com.alightcreative.effects.gaussianblur"/>
            <effect id="com.alightcreative.effects.gaussianblur"/>
          </shape></scene>"#;
        let scene = parse_preset(xml).unwrap();
        let json = scene_summary_json(&scene, &validate(&scene));
        assert!(json.contains("\"layerCount\":1"), "{json}");
        assert!(json.contains("\"keyframeCount\":2"), "{json}");
        assert!(json.contains("\"gaussianblur\":2"), "{json}");
        assert!(json.contains("\\\"x\\\""), "{json}");
        assert!(json.contains("\\\\ tes"), "{json}");
    }

    #[test]
    fn issues_and_error_json() {
        let scene = parse_preset(r#"<scene totalTime="1000"/>"#).unwrap();
        let json = issues_json(&validate(&scene));
        assert!(json.contains("\"code\":\"scene_empty\""), "{json}");
        assert_eq!(error_json("a\"b"), "{\"ok\":false,\"error\":\"a\\\"b\"}");
    }
}
