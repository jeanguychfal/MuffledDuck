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
        "" to setOf(),
        "model" to setOf(),
        "settings" to setOf("model"),
        "audio" to setOf("", "model", "settings"),
        // Until the next commit of 009-05: RecordController creates and drives the other controllers.
        "record" to setOf("audio", "edit", "model", "projects", "tracks"),
        "edit" to setOf("", "record"),
        "projects" to setOf("model", "record", "settings"),
        "tracks" to setOf("", "model", "projects", "record"),
        "wiring" to setOf("audio", "edit", "projects", "record", "tracks"),
    )

    @Test
    fun eachPackageUsesOnlyThoseBelowIt() {
        val name = Regex("""com\.muffledduck\.app\.((?:[a-z]+\.)*)\w+""")
        val found = root.walk().filter { it.extension == "kt" && "ui" !in it.relativeTo(root).path.split(File.separator) }
        val refused = found.flatMap { file ->
            val own = file.parentFile.relativeTo(root).path
            name.findAll(file.readText().substringAfter("\n")).map { it.groupValues[1].trimEnd('.') to it.value }
                .filter { (used, _) -> used != own && used !in allowed[own].orEmpty() }
                .map { (_, value) -> "${file.name}: $value" }
        }.toList()
        assertEquals(emptyList<String>(), refused)
        assertEquals(allowed.keys, found.map { it.parentFile.relativeTo(root).path }.toSet())
    }
}
