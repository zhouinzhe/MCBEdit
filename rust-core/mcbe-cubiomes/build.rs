use std::env;
use std::path::PathBuf;
use std::process::Command;

fn main() {
    let manifest_dir = PathBuf::from(env::var("CARGO_MANIFEST_DIR").unwrap());
    let out_dir = PathBuf::from(env::var("OUT_DIR").unwrap());
    let target = env::var("TARGET").unwrap();
    let opt_level = env::var("OPT_LEVEL").unwrap_or_else(|_| "2".to_string());

    let vendor_dir = manifest_dir.join("vendor/cubiomes");
    let csrc_dir = manifest_dir.join("csrc");

    let sources = [
        vendor_dir.join("noise.c"),
        vendor_dir.join("biomes.c"),
        vendor_dir.join("layers.c"),
        vendor_dir.join("biomenoise.c"),
        vendor_dir.join("generator.c"),
        csrc_dir.join("cubiomes_shim.c"),
    ];

    for src in &sources {
        println!("cargo:rerun-if-changed={}", src.display());
    }
    println!("cargo:rerun-if-changed={}", vendor_dir.join("biomes.h").display());
    println!("cargo:rerun-if-changed={}", vendor_dir.join("generator.h").display());
    println!("cargo:rerun-if-changed={}", vendor_dir.join("biomenoise.h").display());

    let (cc, ar) = if target == "aarch64-linux-android" {
        let ndk = env::var("ANDROID_NDK_HOME")
            .or_else(|_| env::var("NDK_HOME"))
            .unwrap_or_else(|_| "/opt/android-sdk/ndk/28.2.13676358".to_string());
        let bin_dir = PathBuf::from(ndk).join("toolchains/llvm/prebuilt/linux-x86_64/bin");
        (
            bin_dir.join("aarch64-linux-android26-clang"),
            bin_dir.join("llvm-ar"),
        )
    } else {
        (
            PathBuf::from(env::var("CC").unwrap_or_else(|_| "cc".to_string())),
            PathBuf::from(env::var("AR").unwrap_or_else(|_| "ar".to_string())),
        )
    };

    let opt_flag = match opt_level.as_str() {
        "0" => "-O1",
        "1" => "-O1",
        "s" | "z" => "-Os",
        _ => "-O3",
    };

    let mut objs = Vec::with_capacity(sources.len());
    for src in &sources {
        let stem = src.file_stem().unwrap().to_string_lossy();
        let obj = out_dir.join(format!("{stem}.o"));
        let status = Command::new(&cc)
            .arg("-c")
            .arg(opt_flag)
            .arg("-fPIC")
            .arg("-std=c99")
            .arg("-w")
            .arg("-I")
            .arg(&vendor_dir)
            .arg(src)
            .arg("-o")
            .arg(&obj)
            .status()
            .unwrap_or_else(|e| panic!("failed to invoke C compiler {}: {e}", cc.display()));
        assert!(
            status.success(),
            "C compiler {} failed compiling {}",
            cc.display(),
            src.display()
        );
        objs.push(obj);
    }

    let lib_path = out_dir.join("libmcbe_cubiomes.a");
    let mut ar_cmd = Command::new(&ar);
    ar_cmd.arg("crs").arg(&lib_path);
    for obj in &objs {
        ar_cmd.arg(obj);
    }
    let status = ar_cmd
        .status()
        .unwrap_or_else(|e| panic!("failed to invoke archiver {}: {e}", ar.display()));
    assert!(status.success(), "archiver {} failed", ar.display());

    println!("cargo:rustc-link-search=native={}", out_dir.display());
    println!("cargo:rustc-link-lib=static=mcbe_cubiomes");
    println!("cargo:rustc-link-lib=m");
}
