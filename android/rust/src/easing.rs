//! Easing specs as written by Alight Motion in `<kf e="...">` attributes.
//!
//! The dominant form in real presets is `cubicBezier x1 y1 x2 y2`
//! (optionally prefixed with `local`). Named CSS-style easings and
//! hold/step are also accepted. Specs we cannot evaluate faithfully
//! (e.g. `cyclic ...`) parse as [`Easing::Unsupported`] and evaluate
//! linearly; scene validation reports them instead of guessing.

use crate::error::{CoreError, Result};

#[derive(Debug, Clone, PartialEq, Default)]
pub enum Easing {
    #[default]
    Linear,
    /// Hold the start value until the segment ends.
    Step,
    CubicBezier {
        x1: f32,
        y1: f32,
        x2: f32,
        y2: f32,
    },
    Unsupported(String),
}

impl Easing {
    pub fn parse(spec: &str) -> Result<Easing> {
        let trimmed = spec.trim();
        if trimmed.is_empty() {
            return Ok(Easing::Linear);
        }
        let body = trimmed
            .strip_prefix("local ")
            .map(str::trim_start)
            .unwrap_or(trimmed);
        let mut parts = body.split_whitespace();
        let head = parts.next().unwrap_or("");
        match head {
            "linear" | "none" => Ok(Easing::Linear),
            "step" | "hold" => Ok(Easing::Step),
            "ease" => Ok(Easing::CubicBezier {
                x1: 0.25,
                y1: 0.1,
                x2: 0.25,
                y2: 1.0,
            }),
            "easeIn" | "ease-in" => Ok(Easing::CubicBezier {
                x1: 0.42,
                y1: 0.0,
                x2: 1.0,
                y2: 1.0,
            }),
            "easeOut" | "ease-out" => Ok(Easing::CubicBezier {
                x1: 0.0,
                y1: 0.0,
                x2: 0.58,
                y2: 1.0,
            }),
            "easeInOut" | "ease-in-out" => Ok(Easing::CubicBezier {
                x1: 0.42,
                y1: 0.0,
                x2: 0.58,
                y2: 1.0,
            }),
            "cubicBezier" | "cubic-bezier" => {
                let nums: Vec<f32> = parts
                    .map(|p| p.parse::<f32>())
                    .collect::<std::result::Result<_, _>>()
                    .map_err(|_| CoreError::InvalidEasing(spec.to_string()))?;
                if nums.len() != 4 || nums.iter().any(|n| !n.is_finite()) {
                    return Err(CoreError::InvalidEasing(spec.to_string()));
                }
                // x control points outside [0,1] make x(t) non-monotonic and
                // the inverse ill-defined; y may overshoot (anticipation).
                if !(0.0..=1.0).contains(&nums[0]) || !(0.0..=1.0).contains(&nums[2]) {
                    return Err(CoreError::InvalidEasing(spec.to_string()));
                }
                // y may overshoot for anticipation, but absurd magnitudes
                // (1e38) would poison interpolation with inf/NaN downstream.
                if nums[1].abs() > 100.0 || nums[3].abs() > 100.0 {
                    return Err(CoreError::InvalidEasing(spec.to_string()));
                }
                Ok(Easing::CubicBezier {
                    x1: nums[0],
                    y1: nums[1],
                    x2: nums[2],
                    y2: nums[3],
                })
            }
            // Recognised-but-not-modelled AM forms: keep the raw spec so the
            // caller can warn, never silently invent semantics.
            "cyclic" | "bounce" | "elastic" | "spring" => {
                Ok(Easing::Unsupported(trimmed.to_string()))
            }
            _ => Err(CoreError::InvalidEasing(spec.to_string())),
        }
    }

    pub fn is_supported(&self) -> bool {
        !matches!(self, Easing::Unsupported(_))
    }

    /// Map normalised segment progress `t` (clamped to 0..=1) to eased progress.
    /// The result may overshoot [0,1] when the bezier y points do.
    pub fn eval(&self, t: f32) -> f32 {
        let t = if t.is_finite() {
            t.clamp(0.0, 1.0)
        } else {
            0.0
        };
        match *self {
            Easing::Linear | Easing::Unsupported(_) => t,
            Easing::Step => {
                if t >= 1.0 {
                    1.0
                } else {
                    0.0
                }
            }
            Easing::CubicBezier { x1, y1, x2, y2 } => cubic_bezier_y(x1, y1, x2, y2, t),
        }
    }
}

fn bezier_axis(p1: f32, p2: f32, u: f32) -> f32 {
    let v = 1.0 - u;
    3.0 * v * v * u * p1 + 3.0 * v * u * u * p2 + u * u * u
}

fn bezier_axis_deriv(p1: f32, p2: f32, u: f32) -> f32 {
    let v = 1.0 - u;
    3.0 * v * v * p1 + 6.0 * v * u * (p2 - p1) + 3.0 * u * u * (1.0 - p2)
}

/// Solve x(u) = t for u (Newton with bisection fallback), then return y(u).
fn cubic_bezier_y(x1: f32, y1: f32, x2: f32, y2: f32, t: f32) -> f32 {
    if t <= 0.0 {
        return 0.0;
    }
    if t >= 1.0 {
        return 1.0;
    }
    // Identity curve fast path (also the common "linear-ish" preset curve).
    if x1 == y1 && x2 == y2 {
        return t;
    }
    let (mut lo, mut hi) = (0.0f32, 1.0f32);
    let mut u = t;
    for _ in 0..32 {
        let err = bezier_axis(x1, x2, u) - t;
        if err.abs() < 1e-6 {
            break;
        }
        if err > 0.0 {
            hi = u;
        } else {
            lo = u;
        }
        let slope = bezier_axis_deriv(x1, x2, u);
        let newton = if slope.abs() > 1e-6 {
            u - err / slope
        } else {
            f32::NAN
        };
        u = if newton.is_finite() && newton > lo && newton < hi {
            newton
        } else {
            (lo + hi) * 0.5
        };
    }
    bezier_axis(y1, y2, u)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_am_cubic_bezier() {
        let e = Easing::parse("cubicBezier 0.42 0.0 0.58 1.0").unwrap();
        assert_eq!(
            e,
            Easing::CubicBezier {
                x1: 0.42,
                y1: 0.0,
                x2: 0.58,
                y2: 1.0
            }
        );
        let local = Easing::parse("local cubicBezier 0.42 0.0 0.58 1.0").unwrap();
        assert_eq!(e, local);
    }

    #[test]
    fn ease_in_out_endpoints_and_midpoint() {
        let e = Easing::parse("cubicBezier 0.42 0.0 0.58 1.0").unwrap();
        assert_eq!(e.eval(0.0), 0.0);
        assert_eq!(e.eval(1.0), 1.0);
        assert!((e.eval(0.5) - 0.5).abs() < 1e-5);
        // Symmetric curve: eval(t) + eval(1-t) == 1.
        for t in [0.1, 0.25, 0.4, 0.7, 0.9] {
            assert!((e.eval(t) + e.eval(1.0 - t) - 1.0).abs() < 1e-4, "t={t}");
        }
    }

    #[test]
    fn ease_in_is_slower_than_linear_early() {
        let e = Easing::parse("easeIn").unwrap();
        assert!(e.eval(0.25) < 0.25);
        let out = Easing::parse("easeOut").unwrap();
        assert!(out.eval(0.25) > 0.25);
    }

    #[test]
    fn monotonic_for_standard_curves() {
        for spec in [
            "cubicBezier 0.0 0.0 0.58 1.0",
            "cubicBezier 0.42 0.0 1.0 1.0",
            "cubicBezier 0.0 0.57272726 0.58 1.0",
            "cubicBezier 1.0 0.0 1.0 1.0",
            "cubicBezier 0.0 0.0 0.0 1.0",
        ] {
            let e = Easing::parse(spec).unwrap();
            let mut prev = 0.0;
            for i in 1..=20 {
                let y = e.eval(i as f32 / 20.0);
                assert!(y >= prev - 1e-6, "{spec} not monotonic at {i}");
                prev = y;
            }
        }
    }

    #[test]
    fn rejects_bad_specs() {
        assert!(Easing::parse("cubicBezier 0.42 0.0 0.58").is_err());
        assert!(Easing::parse("cubicBezier 2.0 0.0 0.58 1.0").is_err());
        assert!(Easing::parse("cubicBezier a b c d").is_err());
        assert!(Easing::parse("wobble 1 2").is_err());
        assert!(Easing::parse("cubicBezier 0.42 1e38 0.58 1.0").is_err());
    }

    #[test]
    fn cyclic_is_unsupported_not_invented() {
        let e = Easing::parse("cyclic 0.33643895 0.0 0.5 0.0 0.0").unwrap();
        assert!(!e.is_supported());
        assert_eq!(e.eval(0.3), 0.3);
    }

    #[test]
    fn step_and_clamping() {
        let e = Easing::parse("step").unwrap();
        assert_eq!(e.eval(0.99), 0.0);
        assert_eq!(e.eval(1.0), 1.0);
        assert_eq!(Easing::Linear.eval(2.0), 1.0);
        assert_eq!(Easing::Linear.eval(f32::NAN), 0.0);
    }
}
