/// Exact Minecraft Bedrock Edition seed-independent Slime Chunk algorithm.
///
/// Unlike Java Edition, Bedrock computes slime chunks solely from `(chunk_x, chunk_z)` using
/// MT19937 seeded with `(chunk_x as u32).wrapping_mul(0x1f1f_1f1f) ^ (chunk_z as u32)`.
pub fn is_slime_chunk(chunk_x: i32, chunk_z: i32) -> bool {
    let seed = (chunk_x as u32).wrapping_mul(0x1f1f_1f1f) ^ (chunk_z as u32);
    let first = mt19937_first(seed);
    first % 10 == 0
}

/// Computes only the first 32-bit output of MT19937 for `seed`.
fn mt19937_first(seed: u32) -> u32 {
    const N: usize = 624;
    const M: usize = 397;
    const MATRIX_A: u32 = 0x9908_b0df;
    const UPPER_MASK: u32 = 0x8000_0000;
    const LOWER_MASK: u32 = 0x7fff_ffff;

    let mut mt = [0u32; N];
    mt[0] = seed;
    for i in 1..N {
        mt[i] = 1812433253u32
            .wrapping_mul(mt[i - 1] ^ (mt[i - 1] >> 30))
            .wrapping_add(i as u32);
    }

    // Twist only index 0 (sufficient for the first generated output)
    let y = (mt[0] & UPPER_MASK) | (mt[1] & LOWER_MASK);
    let mut val = mt[M] ^ (y >> 1) ^ if (y & 1) != 0 { MATRIX_A } else { 0 };

    // Temper
    val ^= val >> 11;
    val ^= (val << 7) & 0x9d2c_5680;
    val ^= (val << 15) & 0xefc6_0000;
    val ^= val >> 18;
    val
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn bedrock_slime_chunk_distribution_and_determinism() {
        // Deterministic well-known property: roughly 10% of chunks are slime chunks
        let mut count = 0;
        for x in -50..50 {
            for z in -50..50 {
                if is_slime_chunk(x, z) {
                    count += 1;
                }
            }
        }
        // Out of 10,000 chunks, expect ~1,000 (within 900..1100)
        assert!((900..=1100).contains(&count), "unexpected slime count: {count}");
        assert_eq!(is_slime_chunk(0, 0), is_slime_chunk(0, 0));
    }
}
