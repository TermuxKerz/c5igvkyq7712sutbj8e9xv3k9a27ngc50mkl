//! Keyframe track evaluation.
//!
//! Semantics match the Kotlin `propAt` in Player.kt, plus easing: the
//! easing spec on a keyframe shapes the segment that starts at that
//! keyframe. Numeric vectors interpolate component-wise, `#AARRGGBB`
//! colours interpolate per channel, anything else switches at the
//! (eased) segment midpoint.

use crate::easing::Easing;
use crate::model::{Keyframe, Prop};

/// Sort a copy of the track by `t`; later duplicates at the same `t` win,
/// which matches "last keyframe written at this time" editor behaviour.
fn sorted_track(prop: &Prop) -> Vec<&Keyframe> {
    let mut kfs: Vec<&Keyframe> = prop.keyframes.iter().filter(|k| k.t.is_finite()).collect();
    kfs.sort_by(|a, b| a.t.partial_cmp(&b.t).unwrap_or(std::cmp::Ordering::Equal));
    kfs.dedup_by(|next, keep| {
        if (next.t - keep.t).abs() < f32::EPSILON {
            *keep = next;
            true
        } else {
            false
        }
    });
    kfs
}

/// Eased segment factor plus the bracketing keyframes for progress `t`.
fn segment<'a>(kfs: &[&'a Keyframe], t: f32) -> Option<(&'a Keyframe, &'a Keyframe, f32)> {
    if kfs.is_empty() {
        return None;
    }
    if t <= kfs[0].t {
        return Some((kfs[0], kfs[0], 0.0));
    }
    let last = kfs[kfs.len() - 1];
    if t >= last.t {
        return Some((last, last, 0.0));
    }
    for pair in kfs.windows(2) {
        let (a, b) = (pair[0], pair[1]);
        if t >= a.t && t <= b.t {
            let raw = if b.t > a.t {
                (t - a.t) / (b.t - a.t)
            } else {
                0.0
            };
            let easing =
                a.e.as_deref()
                    .and_then(|spec| Easing::parse(spec).ok())
                    .unwrap_or_default();
            return Some((a, b, easing.eval(raw)));
        }
    }
    Some((last, last, 0.0))
}

fn parse_vec(s: &str) -> Option<Vec<f32>> {
    let mut out = Vec::new();
    for part in s.split(',') {
        let n: f32 = part.trim().parse().ok()?;
        if !n.is_finite() {
            return None;
        }
        out.push(n);
    }
    if out.is_empty() {
        None
    } else {
        Some(out)
    }
}

fn parse_color(s: &str) -> Option<[f32; 4]> {
    let hex = s.trim().strip_prefix('#')?;
    let v = u32::from_str_radix(hex, 16).ok()?;
    match hex.len() {
        8 => Some([
            ((v >> 24) & 0xff) as f32,
            ((v >> 16) & 0xff) as f32,
            ((v >> 8) & 0xff) as f32,
            (v & 0xff) as f32,
        ]),
        6 => Some([
            255.0,
            ((v >> 16) & 0xff) as f32,
            ((v >> 8) & 0xff) as f32,
            (v & 0xff) as f32,
        ]),
        _ => None,
    }
}

/// Evaluate a property at normalised layer progress `t` (0..=1).
/// Returns `None` only when the property has neither value nor keyframes.
pub fn eval_prop(prop: &Prop, t: f32) -> Option<String> {
    if prop.keyframes.is_empty() {
        return prop.value.clone();
    }
    let kfs = sorted_track(prop);
    let (a, b, f) = segment(&kfs, t)?;
    if std::ptr::eq(a, b) || f == 0.0 {
        return Some(a.v.clone());
    }
    if f == 1.0 {
        return Some(b.v.clone());
    }
    if let (Some(av), Some(bv)) = (parse_vec(&a.v), parse_vec(&b.v)) {
        if av.len() == bv.len() {
            let parts: Vec<String> = av
                .iter()
                .zip(bv.iter())
                .map(|(x, y)| format_num(x + (y - x) * f))
                .collect();
            return Some(parts.join(","));
        }
    }
    if let (Some(ac), Some(bc)) = (parse_color(&a.v), parse_color(&b.v)) {
        let ch: Vec<u32> = ac
            .iter()
            .zip(bc.iter())
            .map(|(x, y)| (x + (y - x) * f).round().clamp(0.0, 255.0) as u32)
            .collect();
        return Some(format!(
            "#{:02X}{:02X}{:02X}{:02X}",
            ch[0], ch[1], ch[2], ch[3]
        ));
    }
    Some(if f < 0.5 { a.v.clone() } else { b.v.clone() })
}

/// Numeric evaluation for hot paths (transform/opacity): avoids string
/// formatting when both bracketing values are numeric vectors.
pub fn eval_prop_vec(prop: &Prop, t: f32) -> Option<Vec<f32>> {
    if prop.keyframes.is_empty() {
        return prop.value.as_deref().and_then(parse_vec);
    }
    let kfs = sorted_track(prop);
    let (a, b, f) = segment(&kfs, t)?;
    let av = parse_vec(&a.v)?;
    if std::ptr::eq(a, b) || f == 0.0 {
        return Some(av);
    }
    let bv = parse_vec(&b.v)?;
    if av.len() != bv.len() {
        return Some(if f < 0.5 { av } else { bv });
    }
    Some(
        av.iter()
            .zip(bv.iter())
            .map(|(x, y)| x + (y - x) * f)
            .collect(),
    )
}

/// Evaluate at an absolute scene time for a layer spanning start..end ms.
pub fn eval_prop_at_ms(
    prop: &Prop,
    layer_start_ms: i64,
    layer_end_ms: i64,
    ms: i64,
) -> Option<String> {
    let dur = (layer_end_ms - layer_start_ms).max(1) as f32;
    let t = ((ms - layer_start_ms) as f32 / dur).clamp(0.0, 1.0);
    eval_prop(prop, t)
}

fn format_num(n: f32) -> String {
    if n == n.trunc() && n.abs() < 1e7 {
        format!("{}", n as i64)
    } else {
        let s = format!("{n:.4}");
        s.trim_end_matches('0').trim_end_matches('.').to_string()
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::model::Keyframe;

    fn prop(kfs: Vec<(f32, &str, Option<&str>)>) -> Prop {
        Prop {
            value: None,
            keyframes: kfs
                .into_iter()
                .map(|(t, v, e)| Keyframe {
                    t,
                    v: v.to_string(),
                    e: e.map(str::to_string),
                })
                .collect(),
        }
    }

    #[test]
    fn linear_vector_interpolation() {
        let p = prop(vec![(0.0, "0,100", None), (1.0, "200,300", None)]);
        assert_eq!(eval_prop(&p, 0.0).unwrap(), "0,100");
        assert_eq!(eval_prop(&p, 0.5).unwrap(), "100,200");
        assert_eq!(eval_prop(&p, 1.0).unwrap(), "200,300");
        assert_eq!(eval_prop_vec(&p, 0.25).unwrap(), vec![50.0, 150.0]);
    }

    #[test]
    fn easing_shapes_segment() {
        let p = prop(vec![
            (0.0, "0", Some("cubicBezier 0.42 0.0 1.0 1.0")),
            (1.0, "100", None),
        ]);
        let early: f32 = eval_prop(&p, 0.25).unwrap().parse().unwrap();
        assert!(early < 25.0, "ease-in should lag, got {early}");
        let mid: f32 = eval_prop(&p, 0.5).unwrap().parse().unwrap();
        assert!(mid < 50.0 && mid > 20.0, "got {mid}");
    }

    #[test]
    fn holds_outside_track_and_sorts() {
        let p = prop(vec![(0.8, "80", None), (0.2, "20", None)]);
        assert_eq!(eval_prop(&p, 0.0).unwrap(), "20");
        assert_eq!(eval_prop(&p, 1.0).unwrap(), "80");
        assert_eq!(eval_prop(&p, 0.5).unwrap(), "50");
    }

    #[test]
    fn color_interpolation() {
        let p = prop(vec![(0.0, "#FF000000", None), (1.0, "#FFFFFFFF", None)]);
        assert_eq!(eval_prop(&p, 0.5).unwrap(), "#FF808080");
    }

    #[test]
    fn non_numeric_switches_at_midpoint() {
        let p = prop(vec![(0.0, "left", None), (1.0, "right", None)]);
        assert_eq!(eval_prop(&p, 0.4).unwrap(), "left");
        assert_eq!(eval_prop(&p, 0.6).unwrap(), "right");
    }

    #[test]
    fn static_value_and_empty() {
        let p = Prop {
            value: Some("540,960".into()),
            keyframes: vec![],
        };
        assert_eq!(eval_prop(&p, 0.3).unwrap(), "540,960");
        assert_eq!(eval_prop(&Prop::default(), 0.3), None);
    }

    #[test]
    fn at_ms_uses_layer_span() {
        let p = prop(vec![(0.0, "0", None), (1.0, "10", None)]);
        assert_eq!(eval_prop_at_ms(&p, 1000, 3000, 2000).unwrap(), "5");
        assert_eq!(eval_prop_at_ms(&p, 1000, 3000, 500).unwrap(), "0");
    }
}
