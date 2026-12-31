//! Safe Rust wrapper around MIT-licensed `Cubitect/cubiomes` for Minecraft 1.18–1.21+ / 26.x
//! Overworld, Nether, and End biome generation, normalized to Bedrock Edition numeric biome IDs.

use std::ffi::c_int;
use std::ptr::NonNull;

#[repr(C)]
struct CbGenerator {
    _private: [u8; 0],
}

extern "C" {
    fn cb_create_generator(dim: c_int, seed: u64) -> *mut CbGenerator;
    fn cb_destroy_generator(wrap: *mut CbGenerator);
    fn cb_get_biome_q4(wrap: *const CbGenerator, qx: c_int, qy: c_int, qz: c_int) -> c_int;
    fn cb_get_surface_biome_q4(
        wrap: *const CbGenerator,
        qx: c_int,
        qz: c_int,
        out_y: *mut f32,
    ) -> c_int;
    fn cb_gen_biomes_2d(
        wrap: *const CbGenerator,
        scale: c_int,
        x: c_int,
        z: c_int,
        sx: c_int,
        sz: c_int,
        y_scaled: c_int,
        out_ids: *mut c_int,
    ) -> c_int;
}

/// Dimension values expected by cubiomes C API.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub enum CubiomesDim {
    Overworld = 0,
    Nether = -1,
    End = 1,
}

/// Immutable, thread-safe 1.18–1.21+ biome generator backed by MIT `cubiomes`.
///
/// Safety: After creation (`setupGenerator` + `applySeed`), all query functions take
/// `const CbGenerator *` and perform zero mutation of generator state, so `Send + Sync` holds.
pub struct BiomeGenerator {
    ptr: NonNull<CbGenerator>,
    dim: CubiomesDim,
    seed: i64,
}

unsafe impl Send for BiomeGenerator {}
unsafe impl Sync for BiomeGenerator {}

impl Drop for BiomeGenerator {
    fn drop(&mut self) {
        unsafe {
            cb_destroy_generator(self.ptr.as_ptr());
        }
    }
}

impl BiomeGenerator {
    pub fn new(dim: CubiomesDim, seed: i64) -> Option<Self> {
        let raw = unsafe { cb_create_generator(dim as c_int, seed as u64) };
        NonNull::new(raw).map(|ptr| Self { ptr, dim, seed })
    }

    pub fn dim(&self) -> CubiomesDim {
        self.dim
    }

    pub fn seed(&self) -> i64 {
        self.seed
    }

    /// Queries the Bedrock-normalized biome ID at block coordinates `(bx, by, bz)` using 1:4 scale.
    #[inline]
    pub fn biome_at_block(&self, bx: i32, by: i32, bz: i32) -> i32 {
        let qx = bx >> 2;
        let qy = by >> 2;
        let qz = bz >> 2;
        let java_id = unsafe { cb_get_biome_q4(self.ptr.as_ptr(), qx, qy, qz) };
        cubiomes_to_bedrock_biome_id(java_id)
    }

    /// Queries the approximate surface biome (Bedrock ID) and estimated surface Y at `(bx, bz)`.
    #[inline]
    pub fn surface_biome_at_block(&self, bx: i32, bz: i32) -> (i32, i32) {
        let qx = bx >> 2;
        let qz = bz >> 2;
        let mut approx_y: f32 = 64.0;
        let java_id = unsafe { cb_get_surface_biome_q4(self.ptr.as_ptr(), qx, qz, &mut approx_y) };
        (cubiomes_to_bedrock_biome_id(java_id), approx_y.round() as i32)
    }

    /// Generates a 2D grid of Bedrock-normalized biome IDs of size `sx * sz` at the given scale
    /// (`scale = 4` -> 4 blocks/sample; `scale = 16` -> 16 blocks/sample).
    /// Layout: `out[z * sx + x]`.
    pub fn gen_biomes_2d(&self, scale: i32, x: i32, z: i32, sx: usize, sz: usize, y_scaled: i32) -> Vec<i32> {
        let mut out = vec![-1i32; sx * sz];
        let rc = unsafe {
            cb_gen_biomes_2d(
                self.ptr.as_ptr(),
                scale,
                x,
                z,
                sx as c_int,
                sz as c_int,
                y_scaled,
                out.as_mut_ptr(),
            )
        };
        if rc != 0 {
            out.fill(-1);
            return out;
        }
        for id in &mut out {
            *id = cubiomes_to_bedrock_biome_id(*id);
        }
        out
    }
}

/// Converts a cubiomes/Java numeric `BiomeID` into the canonical Minecraft Bedrock Edition
/// numeric biome ID used in `Data3D`, `mcbe-world::catalog::biome_name`, and `mcbe-render::palette`.
#[inline]
pub fn cubiomes_to_bedrock_biome_id(java_id: i32) -> i32 {
    match java_id {
        // 1.13 Ocean IDs differ slightly between Java & Bedrock
        44 => 42, // warm_ocean
        45 => 44, // lukewarm_ocean
        46 => 45, // cold_ocean
        47 => 43, // deep_warm_ocean
        48 => 46, // deep_lukewarm_ocean
        49 => 47, // deep_cold_ocean
        50 => 48, // deep_frozen_ocean

        // End sub-biomes: keep distinct IDs (40..=43 in Java -> map to 200..=203 or 9 so End map has rich detail!)
        // Note: 40..43 collide with Bedrock warm_ocean=42/deep_warm_ocean=43 if left raw!
        40 => 200, // small_end_islands
        41 => 201, // end_midlands
        42 => 202, // end_highlands
        43 => 203, // end_barrens

        // 1.16 Nether biomes
        170 => 178, // soul_sand_valley
        171 => 179, // crimson_forest
        172 => 180, // warped_forest
        173 => 181, // basalt_deltas

        // 1.17–1.21+ Overworld biomes
        174 => 189, // dripstone_caves
        175 => 188, // lush_caves
        177 => 182, // meadow
        178 => 183, // grove
        179 => 184, // snowy_slopes
        180 => 185, // jagged_peaks
        181 => 186, // frozen_peaks
        182 => 187, // stony_peaks
        183 => 190, // deep_dark
        184 => 191, // mangrove_swamp
        185 => 192, // cherry_grove
        186 => 193, // pale_garden

        // Classic 0..=39 and 128..=169 share identical IDs between Java & Bedrock
        other => other,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn generates_overworld_nether_and_end_biomes() {
        let ow = BiomeGenerator::new(CubiomesDim::Overworld, 12345).expect("overworld gen");
        let (b, y) = ow.surface_biome_at_block(0, 0);
        assert!(b >= 0, "expected valid biome id at (0,0), got {b}");
        assert!(y >= 30 && y <= 260, "expected plausible surface y, got {y}");

        let grid = ow.gen_biomes_2d(4, 0, 0, 32, 32, 16);
        assert_eq!(grid.len(), 32 * 32);
        assert!(grid.iter().all(|&id| id >= 0));

        let nether = BiomeGenerator::new(CubiomesDim::Nether, 12345).expect("nether gen");
        let nb = nether.biome_at_block(0, 64, 0);
        assert!(
            matches!(nb, 8 | 178 | 179 | 180 | 181),
            "expected valid Bedrock Nether biome id, got {nb}"
        );

        let end = BiomeGenerator::new(CubiomesDim::End, 12345).expect("end gen");
        let eb = end.biome_at_block(2000, 64, 2000);
        assert!(
            matches!(eb, 9 | 200 | 201 | 202 | 203),
            "expected valid End biome id, got {eb}"
        );
    }
}
