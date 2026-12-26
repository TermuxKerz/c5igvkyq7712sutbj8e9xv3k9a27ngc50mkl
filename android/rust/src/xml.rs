//! Lightweight, allocation-bounded XML preset parser.
//!
//! Presets come from untrusted sources, so this parser is deliberately
//! strict where the Kotlin XmlPullParser path is lenient:
//! - hard caps on input size, nesting depth, layer/property/keyframe counts
//! - DOCTYPE ENTITY declarations are refused (XXE / entity expansion)
//! - mismatched tags are an error with a byte offset, not silent recovery
//!
//! It is lenient where real Alight Motion exports are sloppy: bare `&`
//! in attribute values (the Kotlin parser rewrites those too), single or
//! double quoted attributes, comments, processing instructions and CDATA.

use crate::error::{CoreError, Result};
use crate::model::{Bookmark, Effect, Keyframe, Layer, Media, Prop, Scene};

#[derive(Debug, Clone, Copy)]
pub struct ParseLimits {
    pub max_input_bytes: usize,
    pub max_depth: usize,
    pub max_layers: usize,
    pub max_props_per_layer: usize,
    pub max_keyframes_per_prop: usize,
    pub max_media: usize,
    pub max_text_bytes: usize,
    pub max_attr_value_bytes: usize,
    pub max_bookmarks: usize,
    pub max_effects_per_layer: usize,
    pub max_attrs_per_tag: usize,
}

impl Default for ParseLimits {
    fn default() -> Self {
        // Sized for 4-6 GB RAM phones: a 16 MiB preset is already far
        // beyond real exports, and the caps keep worst-case heap bounded.
        ParseLimits {
            max_input_bytes: 16 * 1024 * 1024,
            max_depth: 64,
            max_layers: 8192,
            max_props_per_layer: 512,
            max_keyframes_per_prop: 4096,
            max_media: 1024,
            max_text_bytes: 256 * 1024,
            max_attr_value_bytes: 64 * 1024,
            max_bookmarks: 4096,
            max_effects_per_layer: 256,
            max_attrs_per_tag: 128,
        }
    }
}

const LAYER_TAGS: &[&str] = &[
    "shape",
    "text",
    "drawing",
    "image",
    "video",
    "embedScene",
    "nullobj",
    "camera",
    "color",
    "audio",
];

pub fn parse_preset(xml: &str) -> Result<Scene> {
    parse_preset_with_limits(xml, &ParseLimits::default())
}

pub fn parse_preset_with_limits(xml: &str, limits: &ParseLimits) -> Result<Scene> {
    if xml.len() > limits.max_input_bytes {
        return Err(CoreError::TooLarge {
            what: "preset xml",
            limit: limits.max_input_bytes,
        });
    }
    let mut reader = Reader::new(xml, limits);
    let mut scene = Scene {
        title: "Preset".to_string(),
        width: 1080,
        height: 1920,
        bg_argb: 0xFF00_0000,
        total_ms: 10_000,
        fps: 60,
        ..Scene::default()
    };
    let mut layer_count = 0usize;
    let mut saw_scene = false;

    while let Some(event) = reader.next_event()? {
        match event {
            Event::Start {
                name,
                attrs,
                self_closing,
            } => match name.as_str() {
                "scene" if !saw_scene => {
                    saw_scene = true;
                    scene.title = attr(&attrs, "title").unwrap_or(&scene.title).to_string();
                    scene.width = attr_i32(&attrs, "width").unwrap_or(scene.width);
                    scene.height = attr_i32(&attrs, "height").unwrap_or(scene.height);
                    scene.total_ms = attr_i64(&attrs, "totalTime").unwrap_or(scene.total_ms);
                    scene.fps = attr_i32(&attrs, "fps").unwrap_or(scene.fps);
                    if let Some(bg) = attr(&attrs, "bgcolor").and_then(parse_color) {
                        scene.bg_argb = bg;
                    }
                }
                "media" => {
                    if scene.media.len() >= limits.max_media {
                        return Err(CoreError::TooLarge {
                            what: "media entries",
                            limit: limits.max_media,
                        });
                    }
                    scene.media.push(Media {
                        uri: attr(&attrs, "uri").unwrap_or_default().to_string(),
                        filename: attr(&attrs, "filename").unwrap_or_default().to_string(),
                        mime: attr(&attrs, "type").unwrap_or_default().to_string(),
                        size_bytes: attr_i64(&attrs, "size").unwrap_or(0),
                    });
                    if !self_closing {
                        reader.skip_subtree(&name)?;
                    }
                }
                "bookmark" => {
                    if scene.bookmarks.len() >= limits.max_bookmarks {
                        return Err(CoreError::TooLarge {
                            what: "bookmarks",
                            limit: limits.max_bookmarks,
                        });
                    }
                    scene.bookmarks.push(Bookmark {
                        time_ms: attr_i64(&attrs, "time")
                            .or_else(|| attr_i64(&attrs, "t"))
                            .unwrap_or(0),
                        label: attr(&attrs, "label")
                            .or_else(|| attr(&attrs, "title"))
                            .unwrap_or_default()
                            .to_string(),
                    });
                    if !self_closing {
                        reader.skip_subtree(&name)?;
                    }
                }
                tag if LAYER_TAGS.contains(&tag) => {
                    let layer = parse_layer(
                        &mut reader,
                        name,
                        attrs,
                        self_closing,
                        limits,
                        &mut layer_count,
                    )?;
                    scene.layers.push(layer);
                }
                _ => {
                    if !self_closing {
                        reader.skip_subtree(&name)?;
                    }
                }
            },
            Event::End { .. } | Event::Text(_) => {}
        }
    }

    if scene.layers.is_empty() {
        scene
            .warnings
            .push("Tidak ada layer yang bisa dibaca dari XML.".to_string());
    }
    let max_end = scene
        .layers
        .iter()
        .map(|l| l.end_ms)
        .max()
        .unwrap_or(scene.total_ms);
    scene.width = scene.width.max(16);
    scene.height = scene.height.max(16);
    scene.total_ms = scene.total_ms.max(max_end.min(MAX_TIME_MS)).max(100);
    scene.warnings.sort();
    scene.warnings.dedup();
    Ok(scene)
}

/// endTime values at/above this are AM's "until scene end" sentinel.
const MAX_TIME_MS: i64 = 1_000_000_000;

fn parse_layer(
    reader: &mut Reader<'_>,
    tag: String,
    attrs: Vec<(String, String)>,
    self_closing: bool,
    limits: &ParseLimits,
    layer_count: &mut usize,
) -> Result<Layer> {
    *layer_count += 1;
    if *layer_count > limits.max_layers {
        return Err(CoreError::TooLarge {
            what: "layers",
            limit: limits.max_layers,
        });
    }
    let end_raw = attr_i64(&attrs, "endTime").unwrap_or(MAX_TIME_MS);
    let mut layer = Layer {
        tag: tag.clone(),
        id: attr(&attrs, "id").unwrap_or_default().to_string(),
        label: attr(&attrs, "label").unwrap_or_default().to_string(),
        parent: attr(&attrs, "parent").map(str::to_string),
        start_ms: attr_i64(&attrs, "startTime").unwrap_or(0),
        end_ms: if end_raw >= MAX_TIME_MS {
            MAX_TIME_MS
        } else {
            end_raw
        },
        hidden: attr(&attrs, "hidden") == Some("true"),
        blend: attr(&attrs, "blending").unwrap_or_default().to_string(),
        fill_type: attr(&attrs, "fillType").unwrap_or_default().to_string(),
        src: attr(&attrs, "fillImage")
            .or_else(|| attr(&attrs, "fillVideo"))
            .or_else(|| attr(&attrs, "src"))
            .unwrap_or_default()
            .to_string(),
        shape: attr(&attrs, "s").unwrap_or_default().to_string(),
        ..Layer::default()
    };
    if self_closing {
        return Ok(layer);
    }

    loop {
        match reader.next_event()? {
            None => return Err(reader.eof_error(&tag)),
            Some(Event::End { name }) if name == tag => break,
            Some(Event::End { name }) => return Err(reader.mismatch(&tag, &name)),
            Some(Event::Text(_)) => {}
            Some(Event::Start {
                name,
                attrs,
                self_closing,
            }) => match name.as_str() {
                "transform" => {
                    if !self_closing {
                        loop {
                            match reader.next_event()? {
                                None => return Err(reader.eof_error("transform")),
                                Some(Event::End { name }) if name == "transform" => break,
                                Some(Event::End { name }) => {
                                    return Err(reader.mismatch("transform", &name))
                                }
                                Some(Event::Text(_)) => {}
                                Some(Event::Start {
                                    name,
                                    attrs,
                                    self_closing,
                                }) => {
                                    let initial = attr(&attrs, "value").map(str::to_string);
                                    let prop =
                                        read_prop(reader, &name, initial, self_closing, limits)?;
                                    push_prop(&mut layer.props, name, prop, limits)?;
                                }
                            }
                        }
                    }
                }
                "property" => {
                    let prop_name = attr(&attrs, "name").unwrap_or_default().to_string();
                    let initial = attr(&attrs, "value").map(str::to_string);
                    let prop = read_prop(reader, "property", initial, self_closing, limits)?;
                    if !prop_name.is_empty() {
                        push_prop(&mut layer.props, prop_name, prop, limits)?;
                    }
                }
                "effect" => {
                    if layer.effects.len() >= limits.max_effects_per_layer {
                        return Err(CoreError::TooLarge {
                            what: "effects per layer",
                            limit: limits.max_effects_per_layer,
                        });
                    }
                    let effect = parse_effect(reader, &attrs, self_closing, limits)?;
                    layer.effects.push(effect);
                }
                "content" => {
                    layer.content = if self_closing {
                        String::new()
                    } else {
                        read_text(reader, "content", limits)?
                    };
                }
                "scene" => {
                    // embedScene payload: nested layers become children.
                    if !self_closing {
                        parse_nested_scene(reader, &mut layer.children, limits, layer_count)?;
                    }
                }
                "fillColor" | "gradient" | "border" | "shadow" | "stroke" | "path"
                | "path-stroke" => {
                    let initial = attr(&attrs, "value")
                        .or_else(|| attr(&attrs, "startColor"))
                        .map(str::to_string);
                    let prop = read_prop(reader, &name, initial, self_closing, limits)?;
                    push_prop(&mut layer.props, name, prop, limits)?;
                }
                _ => {
                    if !self_closing {
                        reader.skip_subtree(&name)?;
                    }
                }
            },
        }
    }
    Ok(layer)
}

fn parse_nested_scene(
    reader: &mut Reader<'_>,
    children: &mut Vec<Layer>,
    limits: &ParseLimits,
    layer_count: &mut usize,
) -> Result<()> {
    loop {
        match reader.next_event()? {
            None => return Err(reader.eof_error("scene")),
            Some(Event::End { name }) if name == "scene" => return Ok(()),
            Some(Event::End { name }) => return Err(reader.mismatch("scene", &name)),
            Some(Event::Text(_)) => {}
            Some(Event::Start {
                name,
                attrs,
                self_closing,
            }) => {
                if LAYER_TAGS.contains(&name.as_str()) {
                    let layer =
                        parse_layer(reader, name, attrs, self_closing, limits, layer_count)?;
                    children.push(layer);
                } else if !self_closing {
                    reader.skip_subtree(&name)?;
                }
            }
        }
    }
}

fn parse_effect(
    reader: &mut Reader<'_>,
    attrs: &[(String, String)],
    self_closing: bool,
    limits: &ParseLimits,
) -> Result<Effect> {
    let id = attr(attrs, "id").unwrap_or_default().to_string();
    let short = id.rsplit('.').next().unwrap_or_default().to_string();
    let mut effect = Effect {
        id,
        short,
        locally_applied: attr(attrs, "locallyApplied") == Some("true"),
        props: Vec::new(),
    };
    if self_closing {
        return Ok(effect);
    }
    loop {
        match reader.next_event()? {
            None => return Err(reader.eof_error("effect")),
            Some(Event::End { name }) if name == "effect" => break,
            Some(Event::End { name }) => return Err(reader.mismatch("effect", &name)),
            Some(Event::Text(_)) => {}
            Some(Event::Start {
                name,
                attrs,
                self_closing,
            }) => {
                if name == "property" {
                    let prop_name = attr(&attrs, "name").unwrap_or_default().to_string();
                    let initial = attr(&attrs, "value").map(str::to_string);
                    let prop = read_prop(reader, "property", initial, self_closing, limits)?;
                    if !prop_name.is_empty() {
                        push_prop(&mut effect.props, prop_name, prop, limits)?;
                    }
                } else if !self_closing {
                    reader.skip_subtree(&name)?;
                }
            }
        }
    }
    Ok(effect)
}

fn push_prop(
    props: &mut Vec<(String, Prop)>,
    name: String,
    prop: Prop,
    limits: &ParseLimits,
) -> Result<()> {
    if let Some(slot) = props.iter_mut().find(|(n, _)| *n == name) {
        slot.1 = prop;
        return Ok(());
    }
    if props.len() >= limits.max_props_per_layer {
        return Err(CoreError::TooLarge {
            what: "properties per layer",
            limit: limits.max_props_per_layer,
        });
    }
    props.push((name, prop));
    Ok(())
}

fn read_prop(
    reader: &mut Reader<'_>,
    tag: &str,
    initial: Option<String>,
    self_closing: bool,
    limits: &ParseLimits,
) -> Result<Prop> {
    let mut prop = Prop {
        value: initial,
        keyframes: Vec::new(),
    };
    if self_closing {
        return Ok(prop);
    }
    loop {
        match reader.next_event()? {
            None => return Err(reader.eof_error(tag)),
            Some(Event::End { name }) if name == tag => break,
            Some(Event::End { name }) => return Err(reader.mismatch(tag, &name)),
            Some(Event::Text(text)) => {
                if prop.value.as_deref().unwrap_or("").is_empty() {
                    let trimmed = text.trim();
                    if !trimmed.is_empty() {
                        prop.value = Some(trimmed.to_string());
                    }
                }
            }
            Some(Event::Start {
                name,
                attrs,
                self_closing,
            }) => {
                if name == "kf" {
                    if prop.keyframes.len() >= limits.max_keyframes_per_prop {
                        return Err(CoreError::TooLarge {
                            what: "keyframes per property",
                            limit: limits.max_keyframes_per_prop,
                        });
                    }
                    prop.keyframes.push(Keyframe {
                        t: attr(&attrs, "t")
                            .and_then(|v| v.parse().ok())
                            .unwrap_or(0.0),
                        v: attr(&attrs, "v").unwrap_or_default().to_string(),
                        e: attr(&attrs, "e").map(str::to_string),
                    });
                }
                if !self_closing {
                    reader.skip_subtree(&name)?;
                }
            }
        }
    }
    Ok(prop)
}

fn read_text(reader: &mut Reader<'_>, tag: &str, limits: &ParseLimits) -> Result<String> {
    let mut out = String::new();
    loop {
        match reader.next_event()? {
            None => return Err(reader.eof_error(tag)),
            Some(Event::End { name }) if name == tag => break,
            Some(Event::End { name }) => return Err(reader.mismatch(tag, &name)),
            Some(Event::Text(text)) => {
                if out.len() + text.len() > limits.max_text_bytes {
                    return Err(CoreError::TooLarge {
                        what: "text content",
                        limit: limits.max_text_bytes,
                    });
                }
                out.push_str(&text);
            }
            Some(Event::Start {
                name, self_closing, ..
            }) => {
                if !self_closing {
                    reader.skip_subtree(&name)?;
                }
            }
        }
    }
    Ok(out)
}

/// Parse `#RGB`, `#ARGB`, `#RRGGBB` or `#AARRGGBB` into packed ARGB.
pub fn parse_color(s: &str) -> Option<u32> {
    let hex = s.trim().strip_prefix('#')?;
    let v = u32::from_str_radix(hex, 16).ok()?;
    match hex.len() {
        8 => Some(v),
        6 => Some(0xFF00_0000 | v),
        4 => {
            let (a, r, g, b) = ((v >> 12) & 0xf, (v >> 8) & 0xf, (v >> 4) & 0xf, v & 0xf);
            Some(((a * 17) << 24) | ((r * 17) << 16) | ((g * 17) << 8) | (b * 17))
        }
        3 => {
            let (r, g, b) = ((v >> 8) & 0xf, (v >> 4) & 0xf, v & 0xf);
            Some(0xFF00_0000 | ((r * 17) << 16) | ((g * 17) << 8) | (b * 17))
        }
        _ => None,
    }
}

fn attr<'a>(attrs: &'a [(String, String)], name: &str) -> Option<&'a str> {
    attrs
        .iter()
        .find(|(n, _)| n == name)
        .map(|(_, v)| v.as_str())
}

fn attr_i32(attrs: &[(String, String)], name: &str) -> Option<i32> {
    attr(attrs, name).and_then(|v| v.trim().parse().ok())
}

fn attr_i64(attrs: &[(String, String)], name: &str) -> Option<i64> {
    attr(attrs, name).and_then(|v| v.trim().parse().ok())
}

enum Event {
    Start {
        name: String,
        attrs: Vec<(String, String)>,
        self_closing: bool,
    },
    End {
        name: String,
    },
    Text(String),
}

struct Reader<'a> {
    input: &'a str,
    pos: usize,
    depth: usize,
    limits: &'a ParseLimits,
}

impl<'a> Reader<'a> {
    fn new(input: &'a str, limits: &'a ParseLimits) -> Self {
        Reader {
            input,
            pos: 0,
            depth: 0,
            limits,
        }
    }

    fn err(&self, message: impl Into<String>) -> CoreError {
        CoreError::Xml {
            offset: self.pos,
            message: message.into(),
        }
    }

    fn eof_error(&self, tag: &str) -> CoreError {
        self.err(format!("unexpected end of input inside <{tag}>"))
    }

    fn mismatch(&self, expected: &str, found: &str) -> CoreError {
        self.err(format!(
            "mismatched end tag </{found}>, expected </{expected}>"
        ))
    }

    fn rest(&self) -> &'a str {
        &self.input[self.pos..]
    }

    fn skip_subtree(&mut self, tag: &str) -> Result<()> {
        let mut depth = 1usize;
        while depth > 0 {
            match self.next_event()? {
                None => return Err(self.eof_error(tag)),
                Some(Event::Start {
                    self_closing: false,
                    ..
                }) => depth += 1,
                Some(Event::End { .. }) => depth -= 1,
                _ => {}
            }
        }
        Ok(())
    }

    fn next_event(&mut self) -> Result<Option<Event>> {
        loop {
            if self.pos >= self.input.len() {
                return Ok(None);
            }
            let rest = self.rest();
            if !rest.starts_with('<') {
                let end = rest.find('<').unwrap_or(rest.len());
                let raw = &rest[..end];
                self.pos += end;
                return Ok(Some(Event::Text(decode_entities(raw))));
            }
            if let Some(stripped) = rest.strip_prefix("<!--") {
                let end = stripped
                    .find("-->")
                    .ok_or_else(|| self.err("unterminated comment"))?;
                self.pos += 4 + end + 3;
                continue;
            }
            if let Some(stripped) = rest.strip_prefix("<![CDATA[") {
                let end = stripped
                    .find("]]>")
                    .ok_or_else(|| self.err("unterminated CDATA"))?;
                let text = stripped[..end].to_string();
                self.pos += 9 + end + 3;
                return Ok(Some(Event::Text(text)));
            }
            if let Some(stripped) = rest.strip_prefix("<?") {
                let end = stripped
                    .find("?>")
                    .ok_or_else(|| self.err("unterminated processing instruction"))?;
                self.pos += 2 + end + 2;
                continue;
            }
            if rest.starts_with("<!") {
                // DOCTYPE or other declaration. Internal entities are the
                // XXE / billion-laughs vector: refuse them outright.
                let end = rest
                    .find('>')
                    .ok_or_else(|| self.err("unterminated declaration"))?;
                let decl = &rest[..=end];
                if decl.to_ascii_uppercase().contains("ENTITY") {
                    return Err(CoreError::ForbiddenEntity);
                }
                // A DOCTYPE internal subset without ENTITY still contains
                // '[' before '>'; scan to the closing ']>' to stay in sync.
                if decl.contains('[') {
                    if let Some(close) = rest.find("]>") {
                        if rest[..close].to_ascii_uppercase().contains("ENTITY") {
                            return Err(CoreError::ForbiddenEntity);
                        }
                        self.pos += close + 2;
                        continue;
                    }
                }
                self.pos += end + 1;
                continue;
            }
            if let Some(stripped) = rest.strip_prefix("</") {
                let end = stripped
                    .find('>')
                    .ok_or_else(|| self.err("unterminated end tag"))?;
                let name = stripped[..end].trim().to_string();
                self.pos += 2 + end + 1;
                self.depth = self.depth.saturating_sub(1);
                return Ok(Some(Event::End { name }));
            }
            return self.parse_start_tag().map(Some);
        }
    }

    fn parse_start_tag(&mut self) -> Result<Event> {
        // self.rest() starts with '<' and is not a comment/PI/decl/end tag.
        let bytes = self.rest().as_bytes();
        let mut i = 1usize;
        let name_start = i;
        while i < bytes.len() && is_name_byte(bytes[i]) {
            i += 1;
        }
        if i == name_start {
            return Err(self.err("expected tag name after '<'"));
        }
        let name = self.rest()[name_start..i].to_string();
        let mut attrs: Vec<(String, String)> = Vec::new();
        loop {
            i = skip_ws(bytes, i);
            match bytes.get(i) {
                None => return Err(self.err("unterminated start tag")),
                Some(b'>') => {
                    self.pos += i + 1;
                    self.depth += 1;
                    if self.depth > self.limits.max_depth {
                        return Err(CoreError::TooLarge {
                            what: "xml nesting depth",
                            limit: self.limits.max_depth,
                        });
                    }
                    return Ok(Event::Start {
                        name,
                        attrs,
                        self_closing: false,
                    });
                }
                Some(b'/') if bytes.get(i + 1) == Some(&b'>') => {
                    self.pos += i + 2;
                    return Ok(Event::Start {
                        name,
                        attrs,
                        self_closing: true,
                    });
                }
                Some(_) => {
                    let attr_start = i;
                    while i < bytes.len() && is_name_byte(bytes[i]) {
                        i += 1;
                    }
                    if i == attr_start {
                        return Err(self.err("expected attribute name"));
                    }
                    let attr_name = self.rest()[attr_start..i].to_string();
                    i = skip_ws(bytes, i);
                    let mut value = String::new();
                    if bytes.get(i) == Some(&b'=') {
                        i = skip_ws(bytes, i + 1);
                        let quote = match bytes.get(i) {
                            Some(b'"') => b'"',
                            Some(b'\'') => b'\'',
                            _ => return Err(self.err("attribute value must be quoted")),
                        };
                        i += 1;
                        let value_start = i;
                        while i < bytes.len() && bytes[i] != quote {
                            i += 1;
                        }
                        if i >= bytes.len() {
                            return Err(self.err("unterminated attribute value"));
                        }
                        let raw = &self.rest()[value_start..i];
                        if raw.len() > self.limits.max_attr_value_bytes {
                            return Err(CoreError::TooLarge {
                                what: "attribute value",
                                limit: self.limits.max_attr_value_bytes,
                            });
                        }
                        value = decode_entities(raw);
                        i += 1;
                    }
                    // First occurrence wins, matching XmlPullParser behaviour.
                    // Count cap first: the dedup scan is O(n^2) on a tag
                    // stuffed with attributes, so bound n before scanning.
                    if attrs.len() >= self.limits.max_attrs_per_tag
                        && !attrs.iter().any(|(n, _)| *n == attr_name)
                    {
                        return Err(CoreError::TooLarge {
                            what: "attributes per tag",
                            limit: self.limits.max_attrs_per_tag,
                        });
                    }
                    if !attrs.iter().any(|(n, _)| *n == attr_name) {
                        attrs.push((attr_name, value));
                    }
                }
            }
        }
    }
}

fn is_name_byte(b: u8) -> bool {
    b.is_ascii_alphanumeric() || matches!(b, b'_' | b'-' | b'.' | b':')
}

fn skip_ws(bytes: &[u8], mut i: usize) -> usize {
    while i < bytes.len() && bytes[i].is_ascii_whitespace() {
        i += 1;
    }
    i
}

/// Decode the five predefined entities and numeric character references.
/// A bare `&` that does not form a known entity is kept literally, which
/// matches how the Kotlin parser pre-rewrites preset XML.
fn decode_entities(raw: &str) -> String {
    if !raw.contains('&') {
        return raw.to_string();
    }
    let mut out = String::with_capacity(raw.len());
    let mut rest = raw;
    while let Some(idx) = rest.find('&') {
        out.push_str(&rest[..idx]);
        let tail = &rest[idx..];
        // Bounded window: scanning for ';' across the whole remaining
        // input per '&' is quadratic on ampersand-stuffed presets.
        let mut wend = tail.len().min(13);
        while wend > 0 && !tail.is_char_boundary(wend) {
            wend -= 1;
        }
        let window = &tail[..wend];
        let semi = window.find(';').filter(|&s| s <= 12);
        let decoded = semi.and_then(|s| {
            let entity = &tail[1..s];
            let ch = match entity {
                "amp" => Some('&'),
                "lt" => Some('<'),
                "gt" => Some('>'),
                "quot" => Some('"'),
                "apos" => Some('\''),
                _ => entity
                    .strip_prefix("#x")
                    .or_else(|| entity.strip_prefix("#X"))
                    .and_then(|h| u32::from_str_radix(h, 16).ok())
                    .or_else(|| entity.strip_prefix('#').and_then(|d| d.parse::<u32>().ok()))
                    .and_then(char::from_u32),
            };
            ch.map(|c| (c, s + 1))
        });
        match decoded {
            Some((ch, consumed)) => {
                out.push(ch);
                rest = &tail[consumed..];
            }
            None => {
                out.push('&');
                rest = &tail[1..];
            }
        }
    }
    out.push_str(rest);
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    const SAMPLE: &str = r##"<?xml version='1.0' encoding='UTF-8' ?>
<!-- Created by Alight Motion -->
<scene title="Tes &amp; Uji" width="1080" height="1920" totalTime="5000" fps="60" bgcolor="#FF102030">
  <media uri="am-internal:///abc.png" filename="abc.PNG" type="image/png" size="1234"/>
  <bookmark time="1000" label="beat"/>
  <shape id="1" label="kotak" startTime="0" endTime="5000" fillType="color" s=".rect">
    <transform>
      <location value="540,960">
        <kf t="0" v="540,1200" e="cubicBezier 0.42 0.0 0.58 1.0"/>
        <kf t="1" v="540,960"/>
      </location>
      <opacity value="1"/>
    </transform>
    <property name="size" value="540,960"/>
    <effect id="com.alightcreative.effects.gaussianblur" locallyApplied="false">
      <property name="radius" value="12"/>
    </effect>
  </shape>
  <text id="2" parent="1" startTime="500" endTime="4500">
    <content><![CDATA[Halo <dunia> & semua]]></content>
  </text>
</scene>"##;

    #[test]
    fn parses_scene_like_kotlin_test() {
        let scene = parse_preset(SAMPLE).unwrap();
        assert_eq!(scene.title, "Tes & Uji");
        assert_eq!(scene.width, 1080);
        assert_eq!(scene.height, 1920);
        assert_eq!(scene.bg_argb, 0xFF10_2030);
        assert_eq!(scene.total_ms, 5000);
        assert_eq!(scene.layers.len(), 2);
        assert_eq!(scene.media.len(), 1);
        assert_eq!(scene.media[0].size_bytes, 1234);
        assert_eq!(scene.bookmarks[0].label, "beat");
        let shape = &scene.layers[0];
        assert_eq!(shape.prop("location").unwrap().keyframes.len(), 2);
        assert_eq!(
            shape.prop("size").unwrap().value.as_deref(),
            Some("540,960")
        );
        assert_eq!(shape.effects[0].short, "gaussianblur");
        assert_eq!(
            shape.effects[0].prop("radius").unwrap().value.as_deref(),
            Some("12")
        );
        assert_eq!(scene.layers[1].content, "Halo <dunia> & semua");
        assert_eq!(scene.layers[1].parent.as_deref(), Some("1"));
    }

    #[test]
    fn bare_ampersand_is_tolerated() {
        let xml = r#"<scene title="Rock & Roll" width="720" height="1280" totalTime="1000" fps="30"><shape id="1" startTime="0" endTime="1000"/></scene>"#;
        assert_eq!(parse_preset(xml).unwrap().title, "Rock & Roll");
    }

    #[test]
    fn xxe_is_refused() {
        let xml = r#"<?xml version="1.0"?><!DOCTYPE scene [<!ENTITY xxe SYSTEM "file:///etc/passwd">]><scene title="&xxe;"/>"#;
        assert_eq!(parse_preset(xml), Err(CoreError::ForbiddenEntity));
    }

    #[test]
    fn mismatched_tags_error_with_offset() {
        let xml = "<scene><shape id=\"1\"></text></scene>";
        match parse_preset(xml) {
            Err(CoreError::Xml { message, .. }) => assert!(message.contains("mismatched")),
            other => panic!("expected xml error, got {other:?}"),
        }
    }

    #[test]
    fn limits_are_enforced() {
        let limits = ParseLimits {
            max_layers: 1,
            ..ParseLimits::default()
        };
        let xml = r#"<scene totalTime="1000"><shape id="1"/><shape id="2"/></scene>"#;
        assert!(matches!(
            parse_preset_with_limits(xml, &limits),
            Err(CoreError::TooLarge { what: "layers", .. })
        ));
        let tiny = ParseLimits {
            max_input_bytes: 8,
            ..ParseLimits::default()
        };
        assert!(matches!(
            parse_preset_with_limits(xml, &tiny),
            Err(CoreError::TooLarge {
                what: "preset xml",
                ..
            })
        ));
    }

    #[test]
    fn deep_nesting_is_capped() {
        let mut xml = String::from("<scene totalTime=\"1000\">");
        for _ in 0..100 {
            xml.push_str("<shape id=\"x\">");
        }
        assert!(matches!(
            parse_preset(&xml),
            Err(CoreError::TooLarge {
                what: "xml nesting depth",
                ..
            })
        ));
    }

    #[test]
    fn nested_embed_scene_children() {
        let xml = r#"<scene totalTime="4000"><embedScene id="9" startTime="0" endTime="4000"><scene title="inner" totalTime="4000"><shape id="10" startTime="0" endTime="4000"/></scene></embedScene></scene>"#;
        let scene = parse_preset(xml).unwrap();
        assert_eq!(scene.layers.len(), 1);
        assert_eq!(scene.layers[0].children.len(), 1);
        assert_eq!(scene.layers[0].children[0].id, "10");
    }

    #[test]
    fn bookmark_effect_attr_caps() {
        let mut xml = String::from("<scene totalTime=\"1000\">");
        for _ in 0..5000 {
            xml.push_str("<bookmark/>");
        }
        xml.push_str("</scene>");
        assert!(matches!(
            parse_preset(&xml),
            Err(CoreError::TooLarge {
                what: "bookmarks",
                ..
            })
        ));

        let mut xml = String::from("<scene totalTime=\"1000\"><shape id=\"1\">");
        for _ in 0..300 {
            xml.push_str("<effect/>");
        }
        xml.push_str("</shape></scene>");
        assert!(matches!(
            parse_preset(&xml),
            Err(CoreError::TooLarge {
                what: "effects per layer",
                ..
            })
        ));

        let mut xml = String::from("<scene totalTime=\"1000\"><shape");
        for i in 0..200 {
            xml.push_str(&format!(" a{i}=\"1\""));
        }
        xml.push_str("/></scene>");
        assert!(matches!(
            parse_preset(&xml),
            Err(CoreError::TooLarge {
                what: "attributes per tag",
                ..
            })
        ));
    }

    #[test]
    fn ampersand_stuffing_stays_linear_and_literal() {
        let filler = "&".repeat(200_000);
        let xml = format!("<scene title=\"{filler}\" totalTime=\"1000\"><shape id=\"1\"/></scene>");
        // Attr value cap (64 KiB) rejects it before entity decoding blows up.
        assert!(parse_preset(&xml).is_err());
        let xml = "<scene title=\"a &amp;&amp; b &unknown; c\" totalTime=\"1000\"><shape id=\"1\"/></scene>";
        assert_eq!(parse_preset(xml).unwrap().title, "a && b &unknown; c");
    }

    #[test]
    fn color_forms() {
        assert_eq!(parse_color("#FF000000"), Some(0xFF00_0000));
        assert_eq!(parse_color("#00FF00"), Some(0xFF00_FF00));
        assert_eq!(parse_color("#F00"), Some(0xFFFF_0000));
        assert_eq!(parse_color("red"), None);
    }
}
