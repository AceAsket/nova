package io.github.nofuturekid.nova.data.alerts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * WHY (#359): the DataStore behind the settings is one object per test JVM, so a write that one class
 * leaves behind can make any later class wait for ever. Without [StallWatch] such a hang says nothing and
 * blocks the run until somebody kills it. Six classes that open the store had been added without the rule.
 */
class StallWatchCoverageTest {
    @Test fun everyTestClassThatOpensTheSettingsStoreIsWatched() {
        val users = File("src/test/kotlin").walk()
            .filter { it.name.endsWith("Test.kt") && "SettingsStore(" in it.readText() }.toList()
        assertTrue("no test class found, the search is broken", users.size > 1)

        val unwatched = users.filter { "= StallWatch()" !in it.readText() }.map { it.name }
        assertEquals("add `@get:Rule val stallWatch = StallWatch()` to", emptyList<String>(), unwatched)
    }
}
