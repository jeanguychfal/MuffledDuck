package com.muffledduck.app

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Which package of shared/ may use which (ADR 0021). A line that this test refuses is a loop, or the start of one: move
 * what is shared to a package below, or join the two above both.
 */
class PackagesTest {
    private val root = File("../../shared/src/main/kotlin/com/muffledduck/app")

    /** "" is com.muffledduck.app itself: the native library, the sound of the Piano. */
    private val allowed = mapOf(
        // Until 009-05: RecordWiring.kt is here, and RecordController creates and drives the other controllers.
        "" to setOf("audio", "edit", "projects", "record", "tracks"),
        "model" to setOf(),
        "settings" to setOf("model"),
        "audio" to setOf("", "model", "settings"),
        "record" to setOf("audio", "edit", "model", "projects", "tracks"),
        "edit" to setOf("", "record"),
        "projects" to setOf("model", "record", "settings"),
        "tracks" to setOf("", "model", "projects", "record"),
    )

    @Test
    fun eachPackageUsesOnlyThoseBelowIt() {
        // A name, or the * of a wildcard import, which counts for its package.
        val name = Regex("""com\.muffledduck\.app\.((?:[a-z]+\.)*)(?:\w+|\*)""")
        val found = root.walk().filter { it.extension == "kt" && "ui" !in it.relativeTo(root).path.split(File.separator) }
        val refused = found.flatMap { file ->
            val own = file.parentFile.relativeTo(root).path
            val (header, body) = file.readText().lines().partition { it.startsWith("package ") }
            val moved = header - "package com.muffledduck.app${if (own.isEmpty()) "" else ".$own"}"
            val used = name.findAll(body.joinToString("\n"))
                .filter { it.groupValues[1].trimEnd('.').let { to -> to != own && to !in allowed[own].orEmpty() } }
            (moved + used.map { it.value }).map { "${file.name}: $it" }
        }.toList()
        assertEquals(emptyList<String>(), refused)
        assertEquals(allowed.keys, found.map { it.parentFile.relativeTo(root).path }.toSet())
    }
}
