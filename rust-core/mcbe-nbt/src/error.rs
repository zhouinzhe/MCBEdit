use thiserror::Error;

#[derive(Debug, Error)]
pub enum NbtError {
    #[error("Unexpected EOF while decoding NBT: {0}")]
    UnexpectedEof(&'static str),

    #[error("Unknown NBT tag id: {0}")]
    UnknownTagId(u8),

    #[error("NBT nesting depth exceeded limit ({0})")]
    MaxDepthExceeded(usize),

    #[error("Invalid NBT length or bounds: {0}")]
    InvalidLength(String),

    #[error("Invalid root tag: expected Compound (10), got {0}")]
    InvalidRootTag(u8),

    #[error("Invalid level.dat header: {0}")]
    InvalidLevelDat(String),

    #[error("NBT path error: {0}")]
    PathError(String),
}

pub type Result<T> = std::result::Result<T, NbtError>;
