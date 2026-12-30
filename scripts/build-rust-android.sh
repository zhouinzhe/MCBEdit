#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
RUST_DIR="$ROOT_DIR/rust-core"
JNILIBS_DIR="$ROOT_DIR/android-app/app/src/main/jniLibs/arm64-v8a"
PROFILE="${1:-release}"

mkdir -p "$JNILIBS_DIR"

cd "$RUST_DIR"
if [[ "$PROFILE" == "debug" ]]; then
    cargo build --package mcbe-ffi --target aarch64-linux-android
    cp "$RUST_DIR/target/aarch64-linux-android/debug/libmcbe_ffi.so" "$JNILIBS_DIR/libmcbe_ffi.so"
else
    cargo build --package mcbe-ffi --target aarch64-linux-android --release
    cp "$RUST_DIR/target/aarch64-linux-android/release/libmcbe_ffi.so" "$JNILIBS_DIR/libmcbe_ffi.so"
fi

echo "Built arm64-v8a native library -> $JNILIBS_DIR/libmcbe_ffi.so"
ls -lh "$JNILIBS_DIR/libmcbe_ffi.so"
