//! Cache budgeting for 4-6 GB RAM devices plus a byte-budgeted LRU.
//!
//! Budgets are derived from total device RAM (Kotlin passes
//! `ActivityManager.MemoryInfo.totalMem` / `isLowRamDevice`), never from
//! the Java heap alone, because decoded bitmaps and GL textures live
//! outside it. Every budget is capped so a flagship cannot make the app
//! hold unbounded memory either.

use std::collections::{HashMap, VecDeque};
use std::hash::Hash;

const MIB: u64 = 1024 * 1024;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct CacheBudget {
    /// GL textures / decoded layer bitmaps.
    pub texture_bytes: u64,
    /// Decoded media (photos, video poster frames) awaiting upload.
    pub media_bytes: u64,
    /// Parsed scenes + preset XML kept in memory.
    pub scene_bytes: u64,
    /// Decrypted effect-pack payloads.
    pub effect_pack_bytes: u64,
    /// Hard ceiling across all of the above.
    pub total_bytes: u64,
}

impl CacheBudget {
    pub fn for_device(total_ram_mb: u64, low_ram_device: bool) -> CacheBudget {
        // Unknown / implausible RAM reports fall back to the 4 GB profile,
        // the floor of the supported device range.
        let ram_mb = if (512..=65_536).contains(&total_ram_mb) {
            total_ram_mb
        } else {
            4096
        };
        let ram = ram_mb * MIB;
        let mut budget = CacheBudget {
            texture_bytes: (ram / 16).clamp(64 * MIB, 256 * MIB),
            media_bytes: (ram / 32).clamp(32 * MIB, 128 * MIB),
            scene_bytes: 16 * MIB,
            effect_pack_bytes: 32 * MIB,
            total_bytes: (ram / 8).clamp(128 * MIB, 512 * MIB),
        };
        if low_ram_device {
            budget.texture_bytes /= 2;
            budget.media_bytes /= 2;
            budget.scene_bytes /= 2;
            budget.effect_pack_bytes /= 2;
            budget.total_bytes /= 2;
        }
        // The parts must never promise more than the total ceiling.
        let parts = budget.texture_bytes
            + budget.media_bytes
            + budget.scene_bytes
            + budget.effect_pack_bytes;
        if parts > budget.total_bytes {
            let scale_num = budget.total_bytes;
            budget.texture_bytes = budget.texture_bytes * scale_num / parts;
            budget.media_bytes = budget.media_bytes * scale_num / parts;
            budget.scene_bytes = budget.scene_bytes * scale_num / parts;
            budget.effect_pack_bytes = budget.effect_pack_bytes * scale_num / parts;
        }
        budget
    }

    pub fn to_json(&self) -> String {
        format!(
            "{{\"textureBytes\":{},\"mediaBytes\":{},\"sceneBytes\":{},\"effectPackBytes\":{},\"totalBytes\":{}}}",
            self.texture_bytes,
            self.media_bytes,
            self.scene_bytes,
            self.effect_pack_bytes,
            self.total_bytes
        )
    }
}

/// Byte-budgeted LRU. Eviction is strict LRU; an item larger than the
/// whole budget is refused rather than flushing everything else.
pub struct ByteLru<K, V> {
    budget_bytes: usize,
    used_bytes: usize,
    entries: HashMap<K, (V, usize)>,
    order: VecDeque<K>,
}

impl<K: Eq + Hash + Clone, V> ByteLru<K, V> {
    pub fn new(budget_bytes: usize) -> Self {
        ByteLru {
            budget_bytes,
            used_bytes: 0,
            entries: HashMap::new(),
            order: VecDeque::new(),
        }
    }

    pub fn budget_bytes(&self) -> usize {
        self.budget_bytes
    }

    pub fn used_bytes(&self) -> usize {
        self.used_bytes
    }

    pub fn len(&self) -> usize {
        self.entries.len()
    }

    pub fn is_empty(&self) -> bool {
        self.entries.is_empty()
    }

    pub fn get(&mut self, key: &K) -> Option<&V> {
        if !self.entries.contains_key(key) {
            return None;
        }
        self.touch(key);
        self.entries.get(key).map(|(v, _)| v)
    }

    pub fn contains(&self, key: &K) -> bool {
        self.entries.contains_key(key)
    }

    /// Insert `value` accounting `size_bytes`. Returns evicted keys in
    /// eviction order (oldest first), or `None` if the item alone exceeds
    /// the budget and was not stored.
    pub fn insert(&mut self, key: K, value: V, size_bytes: usize) -> Option<Vec<K>> {
        if size_bytes > self.budget_bytes {
            return None;
        }
        if let Some((_, old_size)) = self.entries.remove(&key) {
            self.used_bytes -= old_size;
            self.order.retain(|k| k != &key);
        }
        let mut evicted = Vec::new();
        while self.used_bytes + size_bytes > self.budget_bytes {
            match self.order.pop_front() {
                Some(victim) => {
                    if let Some((_, victim_size)) = self.entries.remove(&victim) {
                        self.used_bytes -= victim_size;
                        evicted.push(victim);
                    }
                }
                None => break,
            }
        }
        self.used_bytes += size_bytes;
        self.entries.insert(key.clone(), (value, size_bytes));
        self.order.push_back(key);
        Some(evicted)
    }

    pub fn remove(&mut self, key: &K) -> Option<V> {
        let (value, size) = self.entries.remove(key)?;
        self.used_bytes -= size;
        self.order.retain(|k| k != key);
        Some(value)
    }

    pub fn clear(&mut self) {
        self.entries.clear();
        self.order.clear();
        self.used_bytes = 0;
    }

    /// Shrink/grow the budget (e.g. on `onTrimMemory`); returns evicted keys.
    pub fn set_budget(&mut self, budget_bytes: usize) -> Vec<K> {
        self.budget_bytes = budget_bytes;
        let mut evicted = Vec::new();
        while self.used_bytes > self.budget_bytes {
            match self.order.pop_front() {
                Some(victim) => {
                    if let Some((_, victim_size)) = self.entries.remove(&victim) {
                        self.used_bytes -= victim_size;
                        evicted.push(victim);
                    }
                }
                None => break,
            }
        }
        evicted
    }

    fn touch(&mut self, key: &K) {
        self.order.retain(|k| k != key);
        self.order.push_back(key.clone());
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn budget_4gb_and_6gb() {
        let b4 = CacheBudget::for_device(4096, false);
        assert_eq!(b4.texture_bytes, 256 * MIB);
        assert_eq!(b4.media_bytes, 128 * MIB);
        assert!(b4.total_bytes <= 512 * MIB);
        let parts = b4.texture_bytes + b4.media_bytes + b4.scene_bytes + b4.effect_pack_bytes;
        assert!(
            parts <= b4.total_bytes,
            "parts {parts} > total {}",
            b4.total_bytes
        );

        let b6 = CacheBudget::for_device(6144, false);
        assert_eq!(b6.texture_bytes, 256 * MIB, "texture budget stays capped");
        assert!(b6.total_bytes >= b4.total_bytes);
    }

    #[test]
    fn budget_low_ram_and_unknown() {
        let low = CacheBudget::for_device(4096, true);
        let normal = CacheBudget::for_device(4096, false);
        assert!(low.total_bytes < normal.total_bytes);
        assert_eq!(
            CacheBudget::for_device(0, false),
            CacheBudget::for_device(4096, false),
            "unknown RAM falls back to the 4 GB profile"
        );
    }

    #[test]
    fn lru_evicts_oldest_and_promotes_on_get() {
        let mut cache: ByteLru<&str, i32> = ByteLru::new(100);
        assert_eq!(cache.insert("a", 1, 40), Some(vec![]));
        assert_eq!(cache.insert("b", 2, 40), Some(vec![]));
        assert_eq!(cache.get(&"a"), Some(&1)); // a now most-recent
        let evicted = cache.insert("c", 3, 40).unwrap();
        assert_eq!(evicted, vec!["b"]);
        assert!(cache.contains(&"a") && cache.contains(&"c"));
        assert_eq!(cache.used_bytes(), 80);
    }

    #[test]
    fn lru_refuses_oversize_and_replaces() {
        let mut cache: ByteLru<&str, i32> = ByteLru::new(50);
        assert_eq!(cache.insert("huge", 1, 51), None);
        assert!(cache.is_empty());
        cache.insert("a", 1, 50);
        cache.insert("a", 2, 10);
        assert_eq!(cache.used_bytes(), 10);
        assert_eq!(cache.get(&"a"), Some(&2));
    }

    #[test]
    fn lru_shrink_evicts() {
        let mut cache: ByteLru<&str, i32> = ByteLru::new(100);
        cache.insert("a", 1, 40);
        cache.insert("b", 2, 40);
        let evicted = cache.set_budget(40);
        assert_eq!(evicted, vec!["a"]);
        assert_eq!(cache.used_bytes(), 40);
    }
}
