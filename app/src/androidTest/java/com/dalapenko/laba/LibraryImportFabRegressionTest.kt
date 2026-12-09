package com.dalapenko.laba

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.filters.LargeTest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Regression: the add-audio FAB must stay anchored in the bottom-end corner when the
 * import sheet opens. Users saw it jump to the top-left (or disappear) after the overlay
 * import flow replaced the bottom sheets.
 */
@LargeTest
class LibraryImportFabRegressionTest : BaseKaspressoTest() {

    private val book = TestFixtures.testBook(id = 1L, title = "Existing book")
    private val track = TestFixtures.testTrack(
        id = 1L,
        bookId = book.id,
        fileName = "Chapter 1.mp3",
        sequenceOrder = 0,
        durationMs = 60_000L,
    )

    @Before
    fun setupTestData() {
        runBlocking {
            bookDao.insert(book)
            trackDao.insertAll(listOf(track))
        }
        launchActivity()
    }

    @Test
    fun fabStaysInBottomEndCornerWhenImportSheetOpens() {
        composeTestRule.waitUntil(timeoutMillis = COMPOSE_RECOMPOSITION_TIMEOUT_MS) {
            composeTestRule.onAllNodesWithTag("fab_add").fetchSemanticsNodes().isNotEmpty()
        }
        val screen = composeTestRule.onNodeWithTag("library_screen")
            .fetchSemanticsNode().boundsInRoot
        val before = composeTestRule.onNodeWithTag("fab_add")
            .fetchSemanticsNode().boundsInRoot

        composeTestRule.onNodeWithTag("fab_add").performClick()
        composeTestRule.onNodeWithTag("fab_menu").assertIsDisplayed()

        val after = composeTestRule.onNodeWithTag("fab_add")
            .fetchSemanticsNode().boundsInRoot

        assertEquals(before.left, after.left, 1f)
        assertEquals(before.top, after.top, 1f)
        assertEquals(before.right, after.right, 1f)
        assertEquals(before.bottom, after.bottom, 1f)

        assertTrue(
            "FAB must stay in the bottom-end half, not the top-left corner: $after",
            after.left > screen.width / 2f && after.top > screen.height / 2f,
        )
    }
}
