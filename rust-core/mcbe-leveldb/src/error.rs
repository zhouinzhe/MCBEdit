use thiserror::Error;

#[derive(Debug, Error)]
pub enum LevelDbError {
    #[error("I/O error: {0}")]
    Io(#[from] std::io::Error),

    #[error("Database corruption: {0}")]
    Corruption(String),

    #[error("Unsupported compression type: {0}")]
    UnsupportedCompression(u8),

    #[error("Invalid or missing CURRENT/MANIFEST: {0}")]
    InvalidManifest(String),

    #[error("Database is locked by another process")]
    LockBusy,
}

pub type Result<T> = std::result::Result<T, LevelDbError>;
