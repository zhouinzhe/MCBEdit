package com.bedrockeditor.storage

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class VanillaTextureAtlasTest {

    @Serializable
    private data class AtlasMeta(
        val formatVersion: Int,
        val source: String,
        val tileSize: Int,
        val columns: Int,
        val rows: Int,
        val uniqueTiles: Int,
        val mappedItems: Int,
        val items: Map<String, Int>,
    )

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun bundledVanillaAtlasCoversFullCatalogAndMatchesPngDimensions() {
        val assetDir = File("src/main/assets/vanilla_textures")
        val atlasJsonFile = File(assetDir, "atlas.json")
        val atlasPngFile = File(assetDir, "atlas.png")

        assertTrue("Missing bundled atlas.json at ${atlasJsonFile.absolutePath}", atlasJsonFile.exists())
        assertTrue("Missing bundled atlas.png at ${atlasPngFile.absolutePath}", atlasPngFile.exists())

        val meta = json.decodeFromString<AtlasMeta>(atlasJsonFile.readText(Charsets.UTF_8))
        assertEquals(32, meta.tileSize)
        assertTrue("Expected >= 1400 mapped items, got ${meta.mappedItems}", meta.mappedItems >= 1450)
        assertEquals(meta.mappedItems, meta.items.size)

        // Verify PNG magic + IHDR dimensions without requiring Android BitmapFactory on JVM
        val header = atlasPngFile.inputStream().use { inp ->
            ByteArray(24).also { buf ->
                assertEquals(24, inp.read(buf))
            }
        }
        val expectedSig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        assertTrue("atlas.png is not a valid PNG", header.copyOfRange(0, 8).contentEquals(expectedSig))

        val bb = ByteBuffer.wrap(header, 16, 8).order(ByteOrder.BIG_ENDIAN)
        val pngWidth = bb.int
        val pngHeight = bb.int
        assertEquals(meta.columns * meta.tileSize, pngWidth)
        assertEquals(meta.rows * meta.tileSize, pngHeight)

        // Verify every single catalog item in rust-core/mcbe-world/src/items_catalog.tsv is mapped & in bounds
        val catalogFile = File("../../rust-core/mcbe-world/src/items_catalog.tsv")
        assertTrue("Missing items_catalog.tsv at ${catalogFile.absolutePath}", catalogFile.exists())

        val missing = mutableListOf<String>()
        var catalogCount = 0
        for (rawLine in catalogFile.readLines(Charsets.UTF_8)) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val short = line.substringBefore('\t').lowercase().removePrefix("minecraft:")
            catalogCount++
            val tileIdx = meta.items[short]
            if (tileIdx == null) {
                missing.add(short)
            } else {
                assertTrue("Tile index $tileIdx out of range for $short", tileIdx in 0 until meta.uniqueTiles)
            }
        }

        assertTrue("Expected >= 1450 catalog entries, got $catalogCount", catalogCount >= 1450)
        assertTrue("Missing vanilla textures for catalog items: $missing", missing.isEmpty())

        // Verify all 22 bundled ChunkBase-style pixel structure icons (`struct:<id>`)
        val expectedStructures = listOf(
            "village",
            "stronghold",
            "ancient_city",
            "trial_chamber",
            "mansion",
            "ocean_monument",
            "pillager_outpost",
            "desert_temple",
            "jungle_temple",
            "swamp_hut",
            "igloo",
            "trail_ruins",
            "shipwreck",
            "ocean_ruins",
            "buried_treasure",
            "mineshaft",
            "ruined_portal",
            "nether_fortress",
            "bastion",
            "nether_fossil",
            "ruined_portal_nether",
            "end_city",
        )
        val missingStructures = mutableListOf<String>()
        for (sid in expectedStructures) {
            val idx = meta.items["struct:$sid"]
            if (idx == null) {
                missingStructures.add(sid)
            } else {
                assertTrue("Structure icon tile index $idx out of range for $sid", idx in 0 until meta.uniqueTiles)
            }
        }
        assertTrue("Missing structure icons in atlas: $missingStructures", missingStructures.isEmpty())
    }
}
