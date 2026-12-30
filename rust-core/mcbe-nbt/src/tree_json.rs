use serde::{Deserialize, Serialize};

use crate::error::{NbtError, Result};
use crate::io::*;
use crate::{NbtCompound, NbtList, NbtTag};

/// Typed JSON representation of an NBT node for lossless UI tree editing.
/// Int64 (`long`) values are encoded as decimal strings to avoid IEEE-754 precision loss.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct NbtTreeNode {
    pub name: String,
    pub tag_type: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub value: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub elem_type: Option<String>,
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub children: Vec<NbtTreeNode>,
}

pub fn tag_id_to_name(id: u8) -> &'static str {
    match id {
        TAG_BYTE => "byte",
        TAG_SHORT => "short",
        TAG_INT => "int",
        TAG_LONG => "long",
        TAG_FLOAT => "float",
        TAG_DOUBLE => "double",
        TAG_BYTE_ARRAY => "byte_array",
        TAG_STRING => "string",
        TAG_LIST => "list",
        TAG_COMPOUND => "compound",
        TAG_INT_ARRAY => "int_array",
        TAG_LONG_ARRAY => "long_array",
        _ => "end",
    }
}

pub fn name_to_tag_id(name: &str) -> Result<u8> {
    match name {
        "end" => Ok(TAG_END),
        "byte" => Ok(TAG_BYTE),
        "short" => Ok(TAG_SHORT),
        "int" => Ok(TAG_INT),
        "long" => Ok(TAG_LONG),
        "float" => Ok(TAG_FLOAT),
        "double" => Ok(TAG_DOUBLE),
        "byte_array" => Ok(TAG_BYTE_ARRAY),
        "string" => Ok(TAG_STRING),
        "list" => Ok(TAG_LIST),
        "compound" => Ok(TAG_COMPOUND),
        "int_array" => Ok(TAG_INT_ARRAY),
        "long_array" => Ok(TAG_LONG_ARRAY),
        other => Err(NbtError::PathError(format!("unknown tag type '{other}'"))),
    }
}

pub fn tag_to_tree_node(name: impl Into<String>, tag: &NbtTag) -> NbtTreeNode {
    let name = name.into();
    match tag {
        NbtTag::Byte(v) => NbtTreeNode {
            name,
            tag_type: "byte".into(),
            value: Some(v.to_string()),
            elem_type: None,
            children: Vec::new(),
        },
        NbtTag::Short(v) => NbtTreeNode {
            name,
            tag_type: "short".into(),
            value: Some(v.to_string()),
            elem_type: None,
            children: Vec::new(),
        },
        NbtTag::Int(v) => NbtTreeNode {
            name,
            tag_type: "int".into(),
            value: Some(v.to_string()),
            elem_type: None,
            children: Vec::new(),
        },
        NbtTag::Long(v) => NbtTreeNode {
            name,
            tag_type: "long".into(),
            value: Some(v.to_string()),
            elem_type: None,
            children: Vec::new(),
        },
        NbtTag::Float(v) => NbtTreeNode {
            name,
            tag_type: "float".into(),
            value: Some(v.to_string()),
            elem_type: None,
            children: Vec::new(),
        },
        NbtTag::Double(v) => NbtTreeNode {
            name,
            tag_type: "double".into(),
            value: Some(v.to_string()),
            elem_type: None,
            children: Vec::new(),
        },
        NbtTag::String(s) => NbtTreeNode {
            name,
            tag_type: "string".into(),
            value: Some(s.clone()),
            elem_type: None,
            children: Vec::new(),
        },
        NbtTag::ByteArray(arr) => NbtTreeNode {
            name,
            tag_type: "byte_array".into(),
            value: Some(
                arr.iter()
                    .map(|v| v.to_string())
                    .collect::<Vec<_>>()
                    .join(","),
            ),
            elem_type: None,
            children: Vec::new(),
        },
        NbtTag::IntArray(arr) => NbtTreeNode {
            name,
            tag_type: "int_array".into(),
            value: Some(
                arr.iter()
                    .map(|v| v.to_string())
                    .collect::<Vec<_>>()
                    .join(","),
            ),
            elem_type: None,
            children: Vec::new(),
        },
        NbtTag::LongArray(arr) => NbtTreeNode {
            name,
            tag_type: "long_array".into(),
            value: Some(
                arr.iter()
                    .map(|v| v.to_string())
                    .collect::<Vec<_>>()
                    .join(","),
            ),
            elem_type: None,
            children: Vec::new(),
        },
        NbtTag::List(list) => NbtTreeNode {
            name,
            tag_type: "list".into(),
            value: None,
            elem_type: Some(tag_id_to_name(list.elem_type).into()),
            children: list
                .items
                .iter()
                .enumerate()
                .map(|(i, item)| tag_to_tree_node(format!("[{i}]"), item))
                .collect(),
        },
        NbtTag::Compound(comp) => NbtTreeNode {
            name,
            tag_type: "compound".into(),
            value: None,
            elem_type: None,
            children: comp
                .iter()
                .map(|(k, v)| tag_to_tree_node(k.clone(), v))
                .collect(),
        },
    }
}

pub fn parse_scalar_tag(tag_type: &str, value_str: &str, elem_type: Option<&str>) -> Result<NbtTag> {
    let trimmed = value_str.trim();
    match tag_type {
        "byte" => Ok(NbtTag::Byte(
            trimmed
                .parse::<i8>()
                .map_err(|e| NbtError::PathError(format!("invalid byte: {e}")))?,
        )),
        "short" => Ok(NbtTag::Short(
            trimmed
                .parse::<i16>()
                .map_err(|e| NbtError::PathError(format!("invalid short: {e}")))?,
        )),
        "int" => Ok(NbtTag::Int(
            trimmed
                .parse::<i32>()
                .map_err(|e| NbtError::PathError(format!("invalid int: {e}")))?,
        )),
        "long" => Ok(NbtTag::Long(
            trimmed
                .parse::<i64>()
                .map_err(|e| NbtError::PathError(format!("invalid long: {e}")))?,
        )),
        "float" => Ok(NbtTag::Float(
            trimmed
                .parse::<f32>()
                .map_err(|e| NbtError::PathError(format!("invalid float: {e}")))?,
        )),
        "double" => Ok(NbtTag::Double(
            trimmed
                .parse::<f64>()
                .map_err(|e| NbtError::PathError(format!("invalid double: {e}")))?,
        )),
        "string" => Ok(NbtTag::String(value_str.to_string())),
        "byte_array" => {
            if trimmed.is_empty() {
                return Ok(NbtTag::ByteArray(Vec::new()));
            }
            let vals = trimmed
                .split(',')
                .map(|s| {
                    s.trim()
                        .parse::<i8>()
                        .map_err(|e| NbtError::PathError(format!("invalid byte_array elem: {e}")))
                })
                .collect::<Result<Vec<_>>>()?;
            Ok(NbtTag::ByteArray(vals))
        }
        "int_array" => {
            if trimmed.is_empty() {
                return Ok(NbtTag::IntArray(Vec::new()));
            }
            let vals = trimmed
                .split(',')
                .map(|s| {
                    s.trim()
                        .parse::<i32>()
                        .map_err(|e| NbtError::PathError(format!("invalid int_array elem: {e}")))
                })
                .collect::<Result<Vec<_>>>()?;
            Ok(NbtTag::IntArray(vals))
        }
        "long_array" => {
            if trimmed.is_empty() {
                return Ok(NbtTag::LongArray(Vec::new()));
            }
            let vals = trimmed
                .split(',')
                .map(|s| {
                    s.trim()
                        .parse::<i64>()
                        .map_err(|e| NbtError::PathError(format!("invalid long_array elem: {e}")))
                })
                .collect::<Result<Vec<_>>>()?;
            Ok(NbtTag::LongArray(vals))
        }
        "compound" => Ok(NbtTag::Compound(NbtCompound::new())),
        "list" => {
            let et = name_to_tag_id(elem_type.unwrap_or("compound"))?;
            Ok(NbtTag::List(NbtList {
                elem_type: et,
                items: Vec::new(),
            }))
        }
        other => Err(NbtError::PathError(format!("unknown tag type '{other}'"))),
    }
}

/// Navigates into a Compound along `path` (list indices encoded as `"0"` or `"[0]"`) and updates/inserts a value.
pub fn set_by_path(root: &mut NbtCompound, path: &[String], new_tag: NbtTag) -> Result<()> {
    if path.is_empty() {
        return Err(NbtError::PathError("empty NBT path".into()));
    }
    if path.len() == 1 {
        root.insert(path[0].clone(), new_tag);
        return Ok(());
    }

    let first = &path[0];
    let child = root
        .get_mut(first)
        .ok_or_else(|| NbtError::PathError(format!("missing key '{first}'")))?;
    set_in_tag(child, &path[1..], new_tag)
}

fn parse_list_index(seg: &str) -> Result<usize> {
    let clean = seg.trim_start_matches('[').trim_end_matches(']');
    clean
        .parse::<usize>()
        .map_err(|_| NbtError::PathError(format!("invalid list index '{seg}'")))
}

fn set_in_tag(target: &mut NbtTag, path: &[String], new_tag: NbtTag) -> Result<()> {
    if path.is_empty() {
        *target = new_tag;
        return Ok(());
    }
    match target {
        NbtTag::Compound(comp) => {
            if path.len() == 1 {
                comp.insert(path[0].clone(), new_tag);
                Ok(())
            } else {
                let next = comp
                    .get_mut(&path[0])
                    .ok_or_else(|| NbtError::PathError(format!("missing key '{}'", path[0])))?;
                set_in_tag(next, &path[1..], new_tag)
            }
        }
        NbtTag::List(list) => {
            if path.len() == 1 && (path[0] == "+" || path[0] == "append") {
                if list.items.is_empty() {
                    list.elem_type = new_tag.tag_id();
                } else if list.elem_type != new_tag.tag_id() {
                    return Err(NbtError::PathError(format!(
                        "list element type mismatch: expected {}, got {}",
                        tag_id_to_name(list.elem_type),
                        tag_id_to_name(new_tag.tag_id())
                    )));
                }
                list.items.push(new_tag);
                return Ok(());
            }
            let idx = parse_list_index(&path[0])?;
            let elem = list
                .items
                .get_mut(idx)
                .ok_or_else(|| NbtError::PathError(format!("list index {idx} out of bounds")))?;
            set_in_tag(elem, &path[1..], new_tag)
        }
        _ => Err(NbtError::PathError(format!(
            "cannot descend into primitive tag at '{}'",
            path[0]
        ))),
    }
}

/// Removes a tag at `path` from a root Compound.
pub fn remove_by_path(root: &mut NbtCompound, path: &[String]) -> Result<()> {
    if path.is_empty() {
        return Err(NbtError::PathError("cannot remove root compound".into()));
    }
    if path.len() == 1 {
        root.remove(&path[0]);
        return Ok(());
    }
    let child = root
        .get_mut(&path[0])
        .ok_or_else(|| NbtError::PathError(format!("missing key '{}'", path[0])))?;
    remove_in_tag(child, &path[1..])
}

fn remove_in_tag(target: &mut NbtTag, path: &[String]) -> Result<()> {
    match target {
        NbtTag::Compound(comp) => {
            if path.len() == 1 {
                comp.remove(&path[0]);
                Ok(())
            } else {
                let next = comp
                    .get_mut(&path[0])
                    .ok_or_else(|| NbtError::PathError(format!("missing key '{}'", path[0])))?;
                remove_in_tag(next, &path[1..])
            }
        }
        NbtTag::List(list) => {
            let idx = parse_list_index(&path[0])?;
            if path.len() == 1 {
                if idx >= list.items.len() {
                    return Err(NbtError::PathError(format!(
                        "list index {idx} out of bounds"
                    )));
                }
                list.items.remove(idx);
                Ok(())
            } else {
                let elem = list.items.get_mut(idx).ok_or_else(|| {
                    NbtError::PathError(format!("list index {idx} out of bounds"))
                })?;
                remove_in_tag(elem, &path[1..])
            }
        }
        _ => Err(NbtError::PathError(format!(
            "cannot descend into primitive tag at '{}'",
            path[0]
        ))),
    }
}
