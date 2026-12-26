//! End-to-end checks across parser -> validation -> keyframe -> summary,
//! using a preset shaped like real Alight Motion exports.

use youmotion_core::keyframe::{eval_prop, eval_prop_at_ms};
use youmotion_core::{parse_preset, parse_summary_json, validate, validate_json, CacheBudget};

const PRESET: &str = r##"<?xml version='1.0' encoding='UTF-8' ?>
<scene title="jj jedag" width="1080" height="1920" exportWidth="1080" exportHeight="1920"
       bgcolor="#FF000000" totalTime="6033" fps="30" amver="146">
  <media uri="am-internal:///foto.png" filename="foto.PNG" type="image/png" size="41569"/>
  <shape id="1" label="foto" startTime="0" endTime="6033" fillType="media"
         fillImage="am-internal:///foto.png" s=".rect">
    <transform>
      <location value="540,960">
        <kf t="0" v="540,1400" e="cubicBezier 0.0 0.0 0.58 1.0"/>
        <kf t="0.5" v="540,960" e="cubicBezier 0.42 0.0 0.58 1.0"/>
        <kf t="1" v="540,960"/>
      </location>
      <scale value="1,1"/>
      <opacity value="1">
        <kf t="0" v="0"/>
        <kf t="0.2" v="1"/>
      </opacity>
    </transform>
    <property name="size" value="540,960"/>
    <effect id="com.alightcreative.effects.wavewarp2" locallyApplied="false">
      <property name="amplitude" value="0.25"/>
    </effect>
    <effect id="com.alightcreative.effects.gaussianblur" locallyApplied="false"/>
  </shape>
  <text id="2" parent="1" startTime="300" endTime="5800">
    <content>lirik contoh</content>
  </text>
</scene>"##;

#[test]
fn full_pipeline() {
    let scene = parse_preset(PRESET).unwrap();
    assert_eq!(scene.layers.len(), 2);
    assert_eq!(scene.layers[0].effects.len(), 2);
    assert!(validate(&scene).is_empty(), "{:?}", validate(&scene));

    let location = scene.layers[0].prop("location").unwrap();
    assert_eq!(eval_prop(location, 0.0).unwrap(), "540,1400");
    assert_eq!(eval_prop(location, 0.5).unwrap(), "540,960");
    // Ease-out segment: halfway in time is already most of the way there.
    let mid = eval_prop(location, 0.25).unwrap();
    let y: f32 = mid.split(',').nth(1).unwrap().parse().unwrap();
    assert!(y < 1180.0 && y > 960.0, "y={y}");

    let opacity = scene.layers[0].prop("opacity").unwrap();
    assert_eq!(eval_prop_at_ms(opacity, 0, 6033, 0).unwrap(), "0");
    assert_eq!(eval_prop_at_ms(opacity, 0, 6033, 6033).unwrap(), "1");

    let summary = parse_summary_json(PRESET);
    assert!(summary.contains("\"ok\":true"), "{summary}");
    assert!(summary.contains("\"wavewarp2\":1"), "{summary}");
    assert!(validate_json(PRESET).contains("\"issues\":[]"));
}

#[test]
fn duplicate_keyframe_time_last_wins() {
    let xml = r#"<scene totalTime="1000"><shape id="1" startTime="0" endTime="1000">
      <transform><opacity value="1">
        <kf t="0.5" v="0.1"/><kf t="0.5" v="0.9"/><kf t="1" v="1"/>
      </opacity></transform></shape></scene>"#;
    let scene = parse_preset(xml).unwrap();
    let opacity = scene.layers[0].prop("opacity").unwrap();
    assert_eq!(eval_prop(opacity, 0.5).unwrap(), "0.9");
}

#[test]
fn garbage_input_is_error_json_not_panic() {
    for input in ["", "bukan xml", "<scene><shape", "<><><>", "\u{0}\u{1}"] {
        let json = parse_summary_json(input);
        assert!(json.starts_with('{'), "{input:?} -> {json}");
    }
}

#[test]
fn cache_budget_json_shape() {
    let json = CacheBudget::for_device(6144, false).to_json();
    assert!(json.contains("\"textureBytes\":268435456"), "{json}");
    assert!(json.contains("\"totalBytes\":"), "{json}");
}
