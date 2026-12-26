//! Scene / layer-graph validation.
//!
//! Validation never mutates the scene and never fails hard: it returns a
//! deterministic list of issues so the UI can warn ("preset ini punya
//! layer yatim") instead of crashing the player. Errors mean the scene
//! cannot render as authored; warnings mean it renders with a fallback.

use crate::easing::Easing;
use crate::model::{Layer, Scene};
use std::collections::{HashMap, HashSet};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Severity {
    Error,
    Warning,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Issue {
    pub severity: Severity,
    pub code: &'static str,
    pub layer_id: Option<String>,
    pub message: String,
}

impl Issue {
    fn error(code: &'static str, layer_id: Option<&str>, message: String) -> Issue {
        Issue {
            severity: Severity::Error,
            code,
            layer_id: layer_id.map(str::to_string),
            message,
        }
    }
    fn warning(code: &'static str, layer_id: Option<&str>, message: String) -> Issue {
        Issue {
            severity: Severity::Warning,
            code,
            layer_id: layer_id.map(str::to_string),
            message,
        }
    }
}

pub fn validate(scene: &Scene) -> Vec<Issue> {
    let mut issues = Vec::new();

    if !(16..=8192).contains(&scene.width) || !(16..=8192).contains(&scene.height) {
        issues.push(Issue::error(
            "scene_size",
            None,
            format!("ukuran scene tidak wajar: {}x{}", scene.width, scene.height),
        ));
    }
    if !(1..=240).contains(&scene.fps) {
        issues.push(Issue::warning(
            "scene_fps",
            None,
            format!("fps di luar rentang 1..=240: {}", scene.fps),
        ));
    }
    if scene.total_ms <= 0 || scene.total_ms > 3_600_000 {
        issues.push(Issue::warning(
            "scene_duration",
            None,
            format!("durasi scene tidak wajar: {} ms", scene.total_ms),
        ));
    }
    if scene.layers.is_empty() {
        issues.push(Issue::error(
            "scene_empty",
            None,
            "scene tidak punya layer".into(),
        ));
    }

    // Flatten once; ids must be unique across the whole graph because
    // `parent` references are global in AM presets.
    let all: Vec<&Layer> = scene.layers.iter().flat_map(|l| l.walk()).collect();
    let mut by_id: HashMap<&str, &Layer> = HashMap::new();
    for layer in &all {
        if layer.id.is_empty() {
            issues.push(Issue::warning(
                "layer_id_empty",
                None,
                format!("layer {} tanpa id", layer.tag),
            ));
        } else if by_id.insert(layer.id.as_str(), layer).is_some() {
            issues.push(Issue::error(
                "layer_id_duplicate",
                Some(&layer.id),
                format!("id layer duplikat: {}", layer.id),
            ));
        }
    }

    let media_uris: HashSet<&str> = scene.media.iter().map(|m| m.uri.as_str()).collect();

    for layer in &all {
        let id = if layer.id.is_empty() {
            None
        } else {
            Some(layer.id.as_str())
        };

        if let Some(parent) = layer.parent.as_deref() {
            if parent == layer.id {
                issues.push(Issue::error(
                    "parent_self",
                    id,
                    format!("layer {} menjadi parent dirinya sendiri", layer.id),
                ));
            } else if !by_id.contains_key(parent) {
                issues.push(Issue::warning(
                    "parent_missing",
                    id,
                    format!("parent {parent} tidak ditemukan, layer dianggap root"),
                ));
            } else if has_parent_cycle(layer, &by_id) {
                issues.push(Issue::error(
                    "parent_cycle",
                    id,
                    format!("rantai parent layer {} membentuk siklus", layer.id),
                ));
            }
        }

        if layer.start_ms < 0 {
            issues.push(Issue::warning(
                "layer_start_negative",
                id,
                format!("startTime negatif: {}", layer.start_ms),
            ));
        }
        if layer.end_ms <= layer.start_ms {
            issues.push(Issue::error(
                "layer_time_range",
                id,
                format!(
                    "endTime ({}) tidak setelah startTime ({})",
                    layer.end_ms, layer.start_ms
                ),
            ));
        }
        if layer.start_ms >= scene.total_ms && scene.total_ms > 0 {
            issues.push(Issue::warning(
                "layer_outside_scene",
                id,
                "layer mulai setelah scene selesai, tidak akan terlihat".into(),
            ));
        }

        if layer.src.starts_with("am-internal://") && !media_uris.contains(layer.src.as_str()) {
            issues.push(Issue::warning(
                "media_missing",
                id,
                format!("media {} tidak ada di daftar <media>", layer.src),
            ));
        }
        if layer.tag == "text" && layer.content.trim().is_empty() {
            issues.push(Issue::warning("text_empty", id, "layer teks kosong".into()));
        }

        for effect in &layer.effects {
            if effect.id.is_empty() {
                issues.push(Issue::warning(
                    "effect_id_empty",
                    id,
                    "effect tanpa id diabaikan".into(),
                ));
            }
            validate_props(&effect.props, id, &mut issues);
        }
        validate_props(&layer.props, id, &mut issues);
    }

    issues
}

fn validate_props(
    props: &[(String, crate::model::Prop)],
    layer_id: Option<&str>,
    issues: &mut Vec<Issue>,
) {
    for (name, prop) in props {
        let mut prev_t: Option<f32> = None;
        for kf in &prop.keyframes {
            // AM routinely writes keyframes a frame outside 0..=1
            // (pre/post-roll, e.g. t=-0.0165) and out of order; evaluation
            // sorts the track, so only grossly out-of-range t is reported.
            if !kf.t.is_finite() || !(-0.05..=1.05).contains(&kf.t) {
                issues.push(Issue::warning(
                    "keyframe_t_range",
                    layer_id,
                    format!("keyframe {name} t={} jauh di luar 0..=1", kf.t),
                ));
            }
            if let Some(prev) = prev_t {
                if (kf.t - prev).abs() < f32::EPSILON {
                    issues.push(Issue::warning(
                        "keyframe_duplicate_t",
                        layer_id,
                        format!("keyframe {name} duplikat di t={}", kf.t),
                    ));
                }
            }
            prev_t = Some(kf.t);
            if let Some(spec) = kf.e.as_deref() {
                match Easing::parse(spec) {
                    Ok(easing) if !easing.is_supported() => issues.push(Issue::warning(
                        "easing_unsupported",
                        layer_id,
                        format!("easing belum didukung, dipakai linear: {spec}"),
                    )),
                    Ok(_) => {}
                    Err(_) => issues.push(Issue::warning(
                        "easing_invalid",
                        layer_id,
                        format!("easing tidak valid, dipakai linear: {spec}"),
                    )),
                }
            }
        }
    }
}

fn has_parent_cycle(start: &Layer, by_id: &HashMap<&str, &Layer>) -> bool {
    let mut seen: HashSet<&str> = HashSet::new();
    let mut current = start;
    loop {
        if !seen.insert(current.id.as_str()) {
            return true;
        }
        match current.parent.as_deref().and_then(|p| by_id.get(p)) {
            Some(parent) => current = parent,
            None => return false,
        }
        if seen.len() > by_id.len() + 1 {
            return true;
        }
    }
}

/// Convenience counts for UI badges / summary JSON.
pub fn count_by_severity(issues: &[Issue]) -> (usize, usize) {
    let errors = issues
        .iter()
        .filter(|i| i.severity == Severity::Error)
        .count();
    (errors, issues.len() - errors)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::xml::parse_preset;

    fn codes(xml: &str) -> Vec<&'static str> {
        let scene = parse_preset(xml).unwrap();
        validate(&scene).iter().map(|i| i.code).collect()
    }

    #[test]
    fn clean_scene_has_no_issues() {
        let xml = r#"<scene width="1080" height="1920" totalTime="5000" fps="60">
          <shape id="1" startTime="0" endTime="5000">
            <transform><location value="1,2"><kf t="0" v="0,0" e="cubicBezier 0.42 0 0.58 1"/><kf t="1" v="9,9"/></location></transform>
          </shape></scene>"#;
        assert_eq!(codes(xml), Vec::<&str>::new());
    }

    #[test]
    fn duplicate_and_missing_parent() {
        let xml = r#"<scene totalTime="5000">
          <shape id="1" startTime="0" endTime="1000"/>
          <shape id="1" parent="99" startTime="0" endTime="1000"/>
        </scene>"#;
        let found = codes(xml);
        assert!(found.contains(&"layer_id_duplicate"), "{found:?}");
        assert!(found.contains(&"parent_missing"), "{found:?}");
    }

    #[test]
    fn parent_cycle_detected() {
        let xml = r#"<scene totalTime="5000">
          <shape id="1" parent="2" startTime="0" endTime="1000"/>
          <shape id="2" parent="1" startTime="0" endTime="1000"/>
        </scene>"#;
        assert!(codes(xml).contains(&"parent_cycle"));
    }

    #[test]
    fn bad_time_and_keyframes() {
        let xml = r#"<scene totalTime="5000">
          <shape id="1" startTime="2000" endTime="1000">
            <transform><opacity value="1">
              <kf t="0.8" v="1" e="cyclic 0.1 0 0.5 0 0"/>
              <kf t="0.2" v="0"/>
              <kf t="1.5" v="1"/>
            </opacity></transform>
          </shape></scene>"#;
        let found = codes(xml);
        for expected in ["layer_time_range", "keyframe_t_range", "easing_unsupported"] {
            assert!(found.contains(&expected), "missing {expected} in {found:?}");
        }
    }

    #[test]
    fn missing_media_warns() {
        let xml = r#"<scene totalTime="5000"><shape id="1" startTime="0" endTime="1000" fillType="media" fillImage="am-internal:///gone.png"/></scene>"#;
        assert!(codes(xml).contains(&"media_missing"));
    }
}
