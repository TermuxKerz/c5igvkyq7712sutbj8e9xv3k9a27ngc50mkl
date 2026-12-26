//! Plain data model mirroring the Kotlin `Scene` / `Layer` / `Prop` shapes
//! in Player.kt, extended with effect properties, bookmarks and nested
//! (embedScene) children that the Kotlin parser currently skips.

#[derive(Debug, Clone, Default, PartialEq)]
pub struct Scene {
    pub title: String,
    pub width: i32,
    pub height: i32,
    /// ARGB packed background colour.
    pub bg_argb: u32,
    pub total_ms: i64,
    pub fps: i32,
    pub media: Vec<Media>,
    pub layers: Vec<Layer>,
    pub bookmarks: Vec<Bookmark>,
    pub warnings: Vec<String>,
}

#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct Media {
    pub uri: String,
    pub filename: String,
    pub mime: String,
    pub size_bytes: i64,
}

#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct Bookmark {
    pub time_ms: i64,
    pub label: String,
}

#[derive(Debug, Clone, Default, PartialEq)]
pub struct Layer {
    pub tag: String,
    pub id: String,
    pub label: String,
    pub parent: Option<String>,
    pub start_ms: i64,
    pub end_ms: i64,
    pub hidden: bool,
    pub blend: String,
    pub fill_type: String,
    /// fillImage / fillVideo / src, whichever the preset carries.
    pub src: String,
    /// Shape kind from the `s` attribute, e.g. ".rect".
    pub shape: String,
    /// Text content for text layers.
    pub content: String,
    /// Insertion-ordered properties (transform children, <property>, fills).
    pub props: Vec<(String, Prop)>,
    pub effects: Vec<Effect>,
    /// Nested layers of an embedScene.
    pub children: Vec<Layer>,
}

impl Layer {
    pub fn prop(&self, name: &str) -> Option<&Prop> {
        self.props.iter().find(|(n, _)| n == name).map(|(_, p)| p)
    }

    /// Depth-first iterator over this layer and all descendants.
    pub fn walk(&self) -> LayerWalk<'_> {
        LayerWalk { stack: vec![self] }
    }
}

pub struct LayerWalk<'a> {
    stack: Vec<&'a Layer>,
}

impl<'a> Iterator for LayerWalk<'a> {
    type Item = &'a Layer;
    fn next(&mut self) -> Option<Self::Item> {
        let layer = self.stack.pop()?;
        // Push reversed so document order is preserved.
        for child in layer.children.iter().rev() {
            self.stack.push(child);
        }
        Some(layer)
    }
}

#[derive(Debug, Clone, Default, PartialEq)]
pub struct Effect {
    /// Full id, e.g. "com.alightcreative.effects.gaussianblur".
    pub id: String,
    /// Short name after the last '.', e.g. "gaussianblur".
    pub short: String,
    pub locally_applied: bool,
    pub props: Vec<(String, Prop)>,
}

impl Effect {
    pub fn prop(&self, name: &str) -> Option<&Prop> {
        self.props.iter().find(|(n, _)| n == name).map(|(_, p)| p)
    }
}

#[derive(Debug, Clone, Default, PartialEq)]
pub struct Prop {
    pub value: Option<String>,
    pub keyframes: Vec<Keyframe>,
}

#[derive(Debug, Clone, Default, PartialEq)]
pub struct Keyframe {
    /// Normalised position within the layer, 0.0..=1.0 in well-formed presets.
    pub t: f32,
    pub v: String,
    /// Easing spec for the segment starting at this keyframe,
    /// e.g. "cubicBezier 0.42 0.0 0.58 1.0".
    pub e: Option<String>,
}
