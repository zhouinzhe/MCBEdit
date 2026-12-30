use thiserror::Error;

#[derive(Debug, Error)]
pub enum WorldError {
    #[error("LevelDB error: {0}")]
    LevelDb(#[from] mcbe_leveldb::error::LevelDbError),

    #[error("NBT error: {0}")]
    Nbt(#[from] mcbe_nbt::NbtError),

    #[error("I/O error: {0}")]
    Io(#[from] std::io::Error),

    #[error("Chunk decode error: {0}")]
    ChunkDecode(String),

    #[error("Invalid world directory: {0}")]
    InvalidWorld(String),

    #[error("Not found: {0}")]
    NotFound(String),

    #[error("Invalid edit operation: {0}")]
    InvalidOperation(String),
}

pub type Result<T> = std::result::Result<T, WorldError>;
