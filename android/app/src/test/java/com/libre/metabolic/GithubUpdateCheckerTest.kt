package com.libre.metabolic

import com.libre.metabolic.data.remote.GithubUpdateChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GithubUpdateCheckerTest {

    @Test
    fun `parseReleaseNotes strips boilerplate markdown hashes backticks and footer links`() {
        val rawBody = """
            ## 💧 Leni — Metabolic Intelligence `v1.0.49`

            Automated on-device build (`app.leni.health` • versionCode `49`).

            ### ✨ Features
            - feat: add sensor glucose quick fill in calculator (`a1b2c3d`)

            ### 🐛 Bug Fixes
            - fix(widget): always refresh widget after sync (`1234567`)

            ### 🔧 Refactor, Tests, CI & Docs
            - test: focus field and disable pre-clear in Revyl E2E TypeText (`d01d252`)

            **Full Changelog:** https://github.com/Caio23364/leni/compare/v1.0.48...v1.0.49

            📖 See full history in [CHANGELOG.md](https://github.com/Caio23364/leni/blob/main/CHANGELOG.md)
        """.trimIndent()

        val parsed = GithubUpdateChecker.parseReleaseNotes(rawBody)

        assertEquals(3, parsed.totalItems)
        assertEquals(3, parsed.sections.size)

        assertEquals("Novidades", parsed.sections[0].title)
        assertEquals(listOf("Add sensor glucose quick fill in calculator"), parsed.sections[0].items)

        assertEquals("Correções", parsed.sections[1].title)
        assertEquals(listOf("Always refresh widget after sync"), parsed.sections[1].items)

        assertEquals("Melhorias e ajustes", parsed.sections[2].title)
        assertEquals(listOf("Focus field and disable pre-clear in Revyl E2E TypeText"), parsed.sections[2].items)

        val summary = parsed.toPlainSummary()
        assertFalse(summary.contains("##"))
        assertFalse(summary.contains("`"))
        assertFalse(summary.contains("**"))
        assertFalse(summary.contains("d01d252"))
        assertFalse(summary.contains("Full Changelog"))
        assertFalse(summary.contains("http"))
    }

    @Test
    fun `parseReleaseNotes handles plain text and blank input`() {
        assertEquals(0, GithubUpdateChecker.parseReleaseNotes("   ").totalItems)

        val plain = GithubUpdateChecker.parseReleaseNotes("Melhorias gerais de estabilidade e bateria.")
        assertEquals(1, plain.totalItems)
        assertEquals("Melhorias gerais de estabilidade e bateria.", plain.sections.first().items.first())
    }

    @Test
    fun `isNewerVersion compares semantic versions properly`() {
        assertTrue(GithubUpdateChecker.isNewerVersion("v1.0.50", "1.0.49"))
        assertTrue(GithubUpdateChecker.isNewerVersion("v2.0.0", "1.9.9"))
        assertFalse(GithubUpdateChecker.isNewerVersion("v1.0.49", "1.0.49"))
        assertFalse(GithubUpdateChecker.isNewerVersion("v1.0.48", "1.0.49"))
    }
}
