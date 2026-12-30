pub mod error;
pub mod io;
pub mod tree_json;

pub use error::{NbtError, Result};
pub use io::{
    read_le_root, read_le_root_with_len, read_le_stream, read_level_dat, write_le_root,
    write_le_stream, write_level_dat, TAG_BYTE, TAG_BYTE_ARRAY, TAG_COMPOUND, TAG_DOUBLE, TAG_END,
    TAG_FLOAT, TAG_INT, TAG_INT_ARRAY, TAG_LIST, TAG_LONG, TAG_LONG_ARRAY, TAG_SHORT, TAG_STRING,
};

#[derive(Debug, Clone, PartialEq)]
pub struct NbtList {
    pub elem_type: u8,
    pub items: Vec<NbtTag>,
}

impl NbtList {
    pub fn empty(elem_type: u8) -> Self {
        Self {
            elem_type,
            items: Vec::new(),
        }
    }

    pub fn of_compounds(items: Vec<NbtCompound>) -> Self {
        Self {
            elem_type: TAG_COMPOUND,
            items: items.into_iter().map(NbtTag::Compound).collect(),
        }
    }

    pub fn of_floats(items: Vec<f32>) -> Self {
        Self {
            elem_type: TAG_FLOAT,
            items: items.into_iter().map(NbtTag::Float).collect(),
        }
    }

    pub fn of_strings(items: Vec<String>) -> Self {
        Self {
            elem_type: TAG_STRING,
            items: items.into_iter().map(NbtTag::String).collect(),
        }
    }

    pub fn of_ints(items: Vec<i32>) -> Self {
        Self {
            elem_type: TAG_INT,
            items: items.into_iter().map(NbtTag::Int).collect(),
        }
    }
}

/// Insertion-order-preserving NBT Compound so round-tripped world files keep clean diffs.
#[derive(Debug, Clone, PartialEq, Default)]
pub struct NbtCompound {
    entries: Vec<(String, NbtTag)>,
}

impl NbtCompound {
    pub fn new() -> Self {
        Self {
            entries: Vec::new(),
        }
    }

    pub fn len(&self) -> usize {
        self.entries.len()
    }

    pub fn is_empty(&self) -> bool {
        self.entries.is_empty()
    }

    pub fn iter(&self) -> std::slice::Iter<'_, (String, NbtTag)> {
        self.entries.iter()
    }

    pub fn iter_mut(&mut self) -> std::slice::IterMut<'_, (String, NbtTag)> {
        self.entries.iter_mut()
    }

    pub fn get(&self, key: &str) -> Option<&NbtTag> {
        self.entries
            .iter()
            .find(|(k, _)| k == key)
            .map(|(_, v)| v)
    }

    pub fn get_mut(&mut self, key: &str) -> Option<&mut NbtTag> {
        self.entries
            .iter_mut()
            .find(|(k, _)| k == key)
            .map(|(_, v)| v)
    }

    pub fn insert(&mut self, key: impl Into<String>, value: NbtTag) {
        let key = key.into();
        if let Some((_, existing)) = self.entries.iter_mut().find(|(k, _)| k == &key) {
            *existing = value;
        } else {
            self.entries.push((key, value));
        }
    }

    pub fn remove(&mut self, key: &str) -> Option<NbtTag> {
        if let Some(pos) = self.entries.iter().position(|(k, _)| k == key) {
            Some(self.entries.remove(pos).1)
        } else {
            None
        }
    }

    pub fn get_byte(&self, key: &str) -> Option<i8> {
        match self.get(key) {
            Some(NbtTag::Byte(v)) => Some(*v),
            _ => None,
        }
    }

    pub fn get_bool(&self, key: &str) -> Option<bool> {
        self.get_byte(key).map(|v| v != 0)
    }

    pub fn get_short(&self, key: &str) -> Option<i16> {
        match self.get(key) {
            Some(NbtTag::Short(v)) => Some(*v),
            _ => None,
        }
    }

    pub fn get_int(&self, key: &str) -> Option<i32> {
        match self.get(key) {
            Some(NbtTag::Int(v)) => Some(*v),
            _ => None,
        }
    }

    pub fn get_long(&self, key: &str) -> Option<i64> {
        match self.get(key) {
            Some(NbtTag::Long(v)) => Some(*v),
            _ => None,
        }
    }

    pub fn get_float(&self, key: &str) -> Option<f32> {
        match self.get(key) {
            Some(NbtTag::Float(v)) => Some(*v),
            _ => None,
        }
    }

    pub fn get_str(&self, key: &str) -> Option<&str> {
        match self.get(key) {
            Some(NbtTag::String(s)) => Some(s.as_str()),
            _ => None,
        }
    }

    pub fn get_compound(&self, key: &str) -> Option<&NbtCompound> {
        match self.get(key) {
            Some(NbtTag::Compound(c)) => Some(c),
            _ => None,
        }
    }

    pub fn get_compound_mut(&mut self, key: &str) -> Option<&mut NbtCompound> {
        match self.get_mut(key) {
            Some(NbtTag::Compound(c)) => Some(c),
            _ => None,
        }
    }

    pub fn get_list(&self, key: &str) -> Option<&NbtList> {
        match self.get(key) {
            Some(NbtTag::List(l)) => Some(l),
            _ => None,
        }
    }

    pub fn get_list_mut(&mut self, key: &str) -> Option<&mut NbtList> {
        match self.get_mut(key) {
            Some(NbtTag::List(l)) => Some(l),
            _ => None,
        }
    }
}

#[derive(Debug, Clone, PartialEq)]
pub enum NbtTag {
    Byte(i8),
    Short(i16),
    Int(i32),
    Long(i64),
    Float(f32),
    Double(f64),
    ByteArray(Vec<i8>),
    String(String),
    List(NbtList),
    Compound(NbtCompound),
    IntArray(Vec<i32>),
    LongArray(Vec<i64>),
}

impl NbtTag {
    pub fn tag_id(&self) -> u8 {
        match self {
            NbtTag::Byte(_) => TAG_BYTE,
            NbtTag::Short(_) => TAG_SHORT,
            NbtTag::Int(_) => TAG_INT,
            NbtTag::Long(_) => TAG_LONG,
            NbtTag::Float(_) => TAG_FLOAT,
            NbtTag::Double(_) => TAG_DOUBLE,
            NbtTag::ByteArray(_) => TAG_BYTE_ARRAY,
            NbtTag::String(_) => TAG_STRING,
            NbtTag::List(_) => TAG_LIST,
            NbtTag::Compound(_) => TAG_COMPOUND,
            NbtTag::IntArray(_) => TAG_INT_ARRAY,
            NbtTag::LongArray(_) => TAG_LONG_ARRAY,
        }
    }

    pub fn as_compound(&self) -> Option<&NbtCompound> {
        match self {
            NbtTag::Compound(c) => Some(c),
            _ => None,
        }
    }

    pub fn as_compound_mut(&mut self) -> Option<&mut NbtCompound> {
        match self {
            NbtTag::Compound(c) => Some(c),
            _ => None,
        }
    }
}

#[derive(Debug, Clone, PartialEq)]
pub struct LevelDat {
    pub storage_version: i32,
    pub root_name: String,
    pub root: NbtCompound,
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::tree_json::{parse_scalar_tag, remove_by_path, set_by_path, tag_to_tree_node};

    #[test]
    fn roundtrip_level_dat_and_all_tags() {
        let mut root = NbtCompound::new();
        root.insert("LevelName", NbtTag::String("测试世界 26.70".into()));
        root.insert("GameType", NbtTag::Int(0));
        root.insert("Difficulty", NbtTag::Int(2));
        root.insert("RandomSeed", NbtTag::Long(-8827364512345678901));
        root.insert("hasBeenLoadedInCreative", NbtTag::Byte(0));
        root.insert("rainLevel", NbtTag::Float(0.25));
        root.insert("preciseVal", NbtTag::Double(123.456789));
        root.insert("bytes", NbtTag::ByteArray(vec![1, -2, 127]));
        root.insert("ints", NbtTag::IntArray(vec![10, -20, 30]));
        root.insert("longs", NbtTag::LongArray(vec![100, -200]));
        root.insert(
            "lastOpenedWithVersion",
            NbtTag::List(NbtList::of_ints(vec![26, 70, 0, 1, 0])),
        );

        let ld = LevelDat {
            storage_version: 10,
            root_name: String::new(),
            root: root.clone(),
        };

        let bytes = write_level_dat(&ld);
        let decoded = read_level_dat(&bytes).unwrap();
        assert_eq!(decoded, ld);
    }

    #[test]
    fn roundtrip_multi_compound_stream() {
        let mut c1 = NbtCompound::new();
        c1.insert("id", NbtTag::String("Chest".into()));
        c1.insert("x", NbtTag::Int(12));
        let mut c2 = NbtCompound::new();
        c2.insert("id", NbtTag::String("MobSpawner".into()));
        c2.insert("x", NbtTag::Int(15));

        let raw = write_le_stream(&[(String::new(), c1.clone()), (String::new(), c2.clone())]);
        let decoded = read_le_stream(&raw).unwrap();
        assert_eq!(decoded.len(), 2);
        assert_eq!(decoded[0].1, c1);
        assert_eq!(decoded[1].1, c2);
    }

    #[test]
    fn tree_path_mutations_preserve_types() {
        let mut root = NbtCompound::new();
        root.insert("GameType", NbtTag::Int(0));
        let mut item = NbtCompound::new();
        item.insert("Name", NbtTag::String("minecraft:diamond_sword".into()));
        item.insert("Count", NbtTag::Byte(1));
        root.insert("Inventory", NbtTag::List(NbtList::of_compounds(vec![item])));

        set_by_path(
            &mut root,
            &["Inventory".into(), "0".into(), "Count".into()],
            parse_scalar_tag("byte", "64", None).unwrap(),
        )
        .unwrap();

        let tree = tag_to_tree_node("root", &NbtTag::Compound(root.clone()));
        assert_eq!(tree.children[1].children[0].children[1].value.as_deref(), Some("64"));

        remove_by_path(&mut root, &["Inventory".into(), "0".into()]).unwrap();
        assert_eq!(root.get_list("Inventory").unwrap().items.len(), 0);
    }
}
