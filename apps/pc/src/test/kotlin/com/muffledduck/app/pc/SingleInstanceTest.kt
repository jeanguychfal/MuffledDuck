package com.muffledduck.app.pc

import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The other copy: holds the lock of the folder "data" in its working folder until it is killed. */
internal object OtherCopy {
    @JvmStatic
    fun main(args: Array<String>) {
        val instance = SingleInstance.acquire(File("data"))
        println(if (instance?.locked == true) "locked" else "refused")
        System.out.flush()
        Thread.sleep(60_000) // the parent kills it long before
        instance?.close()
    }
}

class SingleInstanceTest {
    @get:Rule
    val temporary = TemporaryFolder()

    private val data by lazy { File(temporary.root, "data") }

    @Test
    fun aSecondCopyIsRefusedUntilTheFirstCloses() {
        val first = SingleInstance.acquire(data)
        assertTrue(first!!.locked)
        assertNull(SingleInstance.acquire(data))
        first.close()
        SingleInstance.acquire(data)!!.close()
    }

    @Test
    fun aLockHeldByAnotherProcessIsRefusedAndFreedWhenItIsKilled() {
        val child = ProcessBuilder(
            File(System.getProperty("java.home"), "bin/java").path,
            "-cp",
            System.getProperty("java.class.path"),
            OtherCopy::class.java.name,
        ).directory(temporary.root).redirectErrorStream(true).start()
        try {
            // The JVM may say something of its own first.
            val lines = child.inputStream.bufferedReader().lineSequence()
            assertEquals("locked", lines.first { it == "locked" || it == "refused" })
            assertNull(SingleInstance.acquire(data))
        } finally {
            child.destroyForcibly()
            assertTrue(child.waitFor(10, TimeUnit.SECONDS))
        }
        // Windows may free the lock of a killed process a moment after the process has ended.
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        var next = SingleInstance.acquire(data)
        while (next == null && System.nanoTime() < deadline) {
            Thread.sleep(50)
            next = SingleInstance.acquire(data)
        }
        assertNotNull(next)
        next!!.close()
    }

    @Test
    fun aFolderThatCannotHoldTheLockDoesNotStopTheApp() {
        val instance = SingleInstance.acquire(temporary.newFile("a file"))
        assertTrue(instance != null && !instance.locked)
    }
}
