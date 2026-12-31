#include "generator.h"
#include "biomenoise.h"
#include <stdlib.h>
#include <string.h>

typedef struct CbGenerator {
    Generator g;
} CbGenerator;

/*
 * Creates an immutable cubiomes Generator configured for MC 1.21 Winter Drop (Pale Garden+)
 * and the requested dimension:
 *   dim =  0 -> Overworld
 *   dim = -1 -> Nether
 *   dim = +1 -> The End
 */
CbGenerator *cb_create_generator(int dim, uint64_t seed)
{
    CbGenerator *wrap = (CbGenerator *)calloc(1, sizeof(CbGenerator));
    if (!wrap) return NULL;

    setupGenerator(&wrap->g, MC_1_21_WD, 0);
    applySeed(&wrap->g, dim, seed);
    return wrap;
}

void cb_destroy_generator(CbGenerator *wrap)
{
    if (wrap) {
        free(wrap);
    }
}

/*
 * Zero-allocation single-point biome query at scale 1:4 (coords are quarter-blocks: bx>>2, by>>2, bz>>2).
 * Safe to call concurrently from multiple threads on the same immutable CbGenerator*.
 */
int cb_get_biome_q4(const CbGenerator *wrap, int qx, int qy, int qz)
{
    if (!wrap) return none;
    Range r;
    r.scale = 4;
    r.x = qx;
    r.z = qz;
    r.sx = 1;
    r.sz = 1;
    r.y = qy;
    r.sy = 1;
    int id = none;
    if (genBiomes(&wrap->g, &id, r) == 0) {
        return id;
    }
    return none;
}

/*
 * Fast surface biome + approximate surface height lookup at scale 1:4 for Overworld.
 * In 1.18+ multi-noise climate sampling, `sampleBiomeNoise(..., y=0, ...)` evaluates at
 * exact surface depth=0 and yields true surface biomes (including mountain peaks, meadows,
 * beaches, rivers, and oceans) plus approximate surface height from `np[NP_DEPTH] / 76.0`.
 * Falls back to y=64 (qy=16) for Nether / End.
 */
int cb_get_surface_biome_q4(const CbGenerator *wrap, int qx, int qz, float *out_y)
{
    if (!wrap) return none;
    if (wrap->g.dim == DIM_OVERWORLD) {
        int64_t np[6];
        int id = sampleBiomeNoise(&wrap->g.bn, np, qx, 0, qz, NULL, 0);
        if (out_y) {
            float est = (float)(np[NP_DEPTH] / 76.0);
            if (est < 62.0f) est = 62.0f;
            if (est > 256.0f) est = 256.0f;
            *out_y = est;
        }
        return id;
    }
    if (out_y) *out_y = 64.0f;
    return cb_get_biome_q4(wrap, qx, 16, qz);
}

/*
 * Batch 2D biome map generation at scale (4 or 16) into caller-provided `out_ids[sx * sz]`.
 * Coordinates `(x, z)` are in `scale`-block units (e.g. for scale=4: block/4; for scale=16: chunk coord).
 * For Overworld, evaluates exact 1.18+ surface biomes at depth=0 so peaks/rivers/beaches match terrain!
 * Returns 0 on success.
 */
int cb_gen_biomes_2d(
    const CbGenerator *wrap,
    int scale,
    int x,
    int z,
    int sx,
    int sz,
    int y_scaled,
    int *out_ids
)
{
    if (!wrap || !out_ids || sx <= 0 || sz <= 0) return -1;

    if (wrap->g.dim == DIM_OVERWORLD && scale >= 4 && (scale % 4) == 0) {
        int step_q4 = scale / 4;
        int mid_q4 = step_q4 / 2;
        int base_qx = x * step_q4;
        int base_qz = z * step_q4;
        uint32_t flags = (scale > 4) ? SAMPLE_NO_SHIFT : 0;
        for (int dz = 0; dz < sz; dz++) {
            int qz = base_qz + dz * step_q4 + mid_q4;
            int row = dz * sx;
            for (int dx = 0; dx < sx; dx++) {
                int qx = base_qx + dx * step_q4 + mid_q4;
                out_ids[row + dx] = sampleBiomeNoise(&wrap->g.bn, NULL, qx, 0, qz, NULL, flags);
            }
        }
        return 0;
    }

    Range r;
    r.scale = scale;
    r.x = x;
    r.z = z;
    r.sx = sx;
    r.sz = sz;
    r.y = y_scaled;
    r.sy = 1;

    size_t needed = getMinCacheSize(&wrap->g, scale, sx, 1, sz);
    if (needed <= (size_t)sx * (size_t)sz) {
        return genBiomes(&wrap->g, out_ids, r);
    }

    int *tmp = (int *)calloc(needed, sizeof(int));
    if (!tmp) return -2;
    int rc = genBiomes(&wrap->g, tmp, r);
    if (rc == 0) {
        memcpy(out_ids, tmp, (size_t)sx * (size_t)sz * sizeof(int));
    }
    free(tmp);
    return rc;
}
