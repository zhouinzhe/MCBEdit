use crate::error::{NbtError, Result};
use crate::{LevelDat, NbtCompound, NbtList, NbtTag};

const MAX_DEPTH: usize = 128;

pub const TAG_END: u8 = 0;
pub const TAG_BYTE: u8 = 1;
pub const TAG_SHORT: u8 = 2;
pub const TAG_INT: u8 = 3;
pub const TAG_LONG: u8 = 4;
pub const TAG_FLOAT: u8 = 5;
pub const TAG_DOUBLE: u8 = 6;
pub const TAG_BYTE_ARRAY: u8 = 7;
pub const TAG_STRING: u8 = 8;
pub const TAG_LIST: u8 = 9;
pub const TAG_COMPOUND: u8 = 10;
pub const TAG_INT_ARRAY: u8 = 11;
pub const TAG_LONG_ARRAY: u8 = 12;

struct Cursor<'a> {
    data: &'a [u8],
    pos: usize,
}

impl<'a> Cursor<'a> {
    fn new(data: &'a [u8]) -> Self {
        Self { data, pos: 0 }
    }

    fn remaining(&self) -> usize {
        self.data.len().saturating_sub(self.pos)
    }

    fn read_bytes(&mut self, n: usize, ctx: &'static str) -> Result<&'a [u8]> {
        if n > self.remaining() {
            return Err(NbtError::UnexpectedEof(ctx));
        }
        let slice = &self.data[self.pos..self.pos + n];
        self.pos += n;
        Ok(slice)
    }

    fn read_u8(&mut self) -> Result<u8> {
        Ok(self.read_bytes(1, "u8")?[0])
    }

    fn read_i8(&mut self) -> Result<i8> {
        Ok(self.read_u8()? as i8)
    }

    fn read_u16(&mut self) -> Result<u16> {
        let b = self.read_bytes(2, "u16")?;
        Ok(u16::from_le_bytes([b[0], b[1]]))
    }

    fn read_i16(&mut self) -> Result<i16> {
        let b = self.read_bytes(2, "i16")?;
        Ok(i16::from_le_bytes([b[0], b[1]]))
    }

    fn read_i32(&mut self) -> Result<i32> {
        let b = self.read_bytes(4, "i32")?;
        Ok(i32::from_le_bytes([b[0], b[1], b[2], b[3]]))
    }

    fn read_i64(&mut self) -> Result<i64> {
        let b = self.read_bytes(8, "i64")?;
        Ok(i64::from_le_bytes(b.try_into().unwrap()))
    }

    fn read_f32(&mut self) -> Result<f32> {
        let b = self.read_bytes(4, "f32")?;
        Ok(f32::from_le_bytes([b[0], b[1], b[2], b[3]]))
    }

    fn read_f64(&mut self) -> Result<f64> {
        let b = self.read_bytes(8, "f64")?;
        Ok(f64::from_le_bytes(b.try_into().unwrap()))
    }

    fn read_string(&mut self) -> Result<String> {
        let len = self.read_u16()? as usize;
        let bytes = self.read_bytes(len, "string")?;
        Ok(String::from_utf8_lossy(bytes).into_owned())
    }

    fn read_payload(&mut self, tag_id: u8, depth: usize) -> Result<NbtTag> {
        if depth > MAX_DEPTH {
            return Err(NbtError::MaxDepthExceeded(MAX_DEPTH));
        }
        match tag_id {
            TAG_BYTE => Ok(NbtTag::Byte(self.read_i8()?)),
            TAG_SHORT => Ok(NbtTag::Short(self.read_i16()?)),
            TAG_INT => Ok(NbtTag::Int(self.read_i32()?)),
            TAG_LONG => Ok(NbtTag::Long(self.read_i64()?)),
            TAG_FLOAT => Ok(NbtTag::Float(self.read_f32()?)),
            TAG_DOUBLE => Ok(NbtTag::Double(self.read_f64()?)),
            TAG_BYTE_ARRAY => {
                let len = self.read_i32()?;
                if len < 0 || (len as usize) > self.remaining() {
                    return Err(NbtError::InvalidLength(format!("byte_array len={len}")));
                }
                let raw = self.read_bytes(len as usize, "byte_array")?;
                Ok(NbtTag::ByteArray(raw.iter().map(|&b| b as i8).collect()))
            }
            TAG_STRING => Ok(NbtTag::String(self.read_string()?)),
            TAG_LIST => {
                let elem_type = self.read_u8()?;
                let count = self.read_i32()?;
                if count < 0 {
                    return Err(NbtError::InvalidLength(format!("list count={count}")));
                }
                let count = count as usize;
                // Defensive check: every non-End tag takes at least 1 byte
                if count > 0 && elem_type != TAG_END && count > self.remaining() {
                    return Err(NbtError::InvalidLength(format!(
                        "list count {count} exceeds remaining {} bytes",
                        self.remaining()
                    )));
                }
                let mut items = Vec::with_capacity(count.min(4096));
                for _ in 0..count {
                    if elem_type == TAG_END {
                        break;
                    }
                    items.push(self.read_payload(elem_type, depth + 1)?);
                }
                Ok(NbtTag::List(NbtList { elem_type, items }))
            }
            TAG_COMPOUND => Ok(NbtTag::Compound(self.read_compound(depth + 1)?)),
            TAG_INT_ARRAY => {
                let len = self.read_i32()?;
                if len < 0 || (len as usize).saturating_mul(4) > self.remaining() {
                    return Err(NbtError::InvalidLength(format!("int_array len={len}")));
                }
                let mut out = Vec::with_capacity((len as usize).min(4096));
                for _ in 0..len {
                    out.push(self.read_i32()?);
                }
                Ok(NbtTag::IntArray(out))
            }
            TAG_LONG_ARRAY => {
                let len = self.read_i32()?;
                if len < 0 || (len as usize).saturating_mul(8) > self.remaining() {
                    return Err(NbtError::InvalidLength(format!("long_array len={len}")));
                }
                let mut out = Vec::with_capacity((len as usize).min(4096));
                for _ in 0..len {
                    out.push(self.read_i64()?);
                }
                Ok(NbtTag::LongArray(out))
            }
            other => Err(NbtError::UnknownTagId(other)),
        }
    }

    fn read_compound(&mut self, depth: usize) -> Result<NbtCompound> {
        if depth > MAX_DEPTH {
            return Err(NbtError::MaxDepthExceeded(MAX_DEPTH));
        }
        let mut comp = NbtCompound::new();
        loop {
            let tag_id = self.read_u8()?;
            if tag_id == TAG_END {
                break;
            }
            let name = self.read_string()?;
            let val = self.read_payload(tag_id, depth)?;
            comp.insert(name, val);
        }
        Ok(comp)
    }

    fn read_named_root(&mut self) -> Result<(String, NbtCompound)> {
        let tag_id = self.read_u8()?;
        if tag_id != TAG_COMPOUND {
            return Err(NbtError::InvalidRootTag(tag_id));
        }
        let name = self.read_string()?;
        let comp = self.read_compound(1)?;
        Ok((name, comp))
    }
}

fn write_string(s: &str, out: &mut Vec<u8>) {
    let bytes = s.as_bytes();
    let len = bytes.len().min(u16::MAX as usize);
    out.extend_from_slice(&(len as u16).to_le_bytes());
    out.extend_from_slice(&bytes[..len]);
}

fn write_payload(tag: &NbtTag, out: &mut Vec<u8>) {
    match tag {
        NbtTag::Byte(v) => out.push(*v as u8),
        NbtTag::Short(v) => out.extend_from_slice(&v.to_le_bytes()),
        NbtTag::Int(v) => out.extend_from_slice(&v.to_le_bytes()),
        NbtTag::Long(v) => out.extend_from_slice(&v.to_le_bytes()),
        NbtTag::Float(v) => out.extend_from_slice(&v.to_le_bytes()),
        NbtTag::Double(v) => out.extend_from_slice(&v.to_le_bytes()),
        NbtTag::ByteArray(arr) => {
            out.extend_from_slice(&(arr.len() as i32).to_le_bytes());
            out.extend(arr.iter().map(|&b| b as u8));
        }
        NbtTag::String(s) => write_string(s, out),
        NbtTag::List(list) => {
            let elem_type = list
                .items
                .first()
                .map(|t| t.tag_id())
                .unwrap_or(list.elem_type);
            out.push(elem_type);
            out.extend_from_slice(&(list.items.len() as i32).to_le_bytes());
            for item in &list.items {
                write_payload(item, out);
            }
        }
        NbtTag::Compound(comp) => write_compound(comp, out),
        NbtTag::IntArray(arr) => {
            out.extend_from_slice(&(arr.len() as i32).to_le_bytes());
            for &v in arr {
                out.extend_from_slice(&v.to_le_bytes());
            }
        }
        NbtTag::LongArray(arr) => {
            out.extend_from_slice(&(arr.len() as i32).to_le_bytes());
            for &v in arr {
                out.extend_from_slice(&v.to_le_bytes());
            }
        }
    }
}

fn write_compound(comp: &NbtCompound, out: &mut Vec<u8>) {
    for (k, v) in comp.iter() {
        out.push(v.tag_id());
        write_string(k, out);
        write_payload(v, out);
    }
    out.push(TAG_END);
}

/// Reads a single Little-Endian NBT root compound from `data`, returning `(root_name, compound, bytes_consumed)`.
pub fn read_le_root_with_len(data: &[u8]) -> Result<(String, NbtCompound, usize)> {
    let mut cursor = Cursor::new(data);
    let (name, comp) = cursor.read_named_root()?;
    Ok((name, comp, cursor.pos))
}

/// Reads a single Little-Endian NBT root compound.
pub fn read_le_root(data: &[u8]) -> Result<(String, NbtCompound)> {
    let (name, comp, _) = read_le_root_with_len(data)?;
    Ok((name, comp))
}

/// Serializes a single Little-Endian NBT root compound.
pub fn write_le_root(root_name: &str, compound: &NbtCompound) -> Vec<u8> {
    let mut out = Vec::with_capacity(256);
    out.push(TAG_COMPOUND);
    write_string(root_name, &mut out);
    write_compound(compound, &mut out);
    out
}

/// Reads a stream of concatenated Little-Endian NBT root compounds (used by BlockEntity 0x31 / legacy Entity 0x32).
pub fn read_le_stream(data: &[u8]) -> Result<Vec<(String, NbtCompound)>> {
    let mut cursor = Cursor::new(data);
    let mut out = Vec::new();
    while cursor.remaining() > 0 {
        out.push(cursor.read_named_root()?);
    }
    Ok(out)
}

/// Writes multiple concatenated Little-Endian NBT root compounds.
pub fn write_le_stream(roots: &[(String, NbtCompound)]) -> Vec<u8> {
    let mut out = Vec::new();
    for (name, comp) in roots {
        out.push(TAG_COMPOUND);
        write_string(name, &mut out);
        write_compound(comp, &mut out);
    }
    out
}

/// Reads Minecraft Bedrock `level.dat` (8-byte header + Little-Endian NBT root).
pub fn read_level_dat(data: &[u8]) -> Result<LevelDat> {
    if data.len() < 8 {
        return Err(NbtError::InvalidLevelDat(
            "file shorter than 8-byte header".into(),
        ));
    }
    let storage_version = i32::from_le_bytes(data[0..4].try_into().unwrap());
    let payload_len = i32::from_le_bytes(data[4..8].try_into().unwrap());
    if payload_len <= 0 || 8usize.saturating_add(payload_len as usize) > data.len() {
        return Err(NbtError::InvalidLevelDat(format!(
            "invalid payload length {payload_len} for file size {}",
            data.len()
        )));
    }
    let payload = &data[8..8 + payload_len as usize];
    let (root_name, root) = read_le_root(payload)?;
    Ok(LevelDat {
        storage_version,
        root_name,
        root,
    })
}

/// Serializes `level.dat` with accurate 8-byte Bedrock header.
pub fn write_level_dat(level_dat: &LevelDat) -> Vec<u8> {
    let nbt = write_le_root(&level_dat.root_name, &level_dat.root);
    let mut out = Vec::with_capacity(8 + nbt.len());
    out.extend_from_slice(&level_dat.storage_version.to_le_bytes());
    out.extend_from_slice(&(nbt.len() as i32).to_le_bytes());
    out.extend_from_slice(&nbt);
    out
}
