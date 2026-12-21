package com.dalapenko.laba

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import com.dalapenko.laba.core.database.AppDatabase
import com.dalapenko.laba.core.database.dao.BookDao
import com.dalapenko.laba.core.database.dao.TrackDao
import com.dalapenko.laba.navigation.AppNavHost
import com.dalapenko.laba.navigation.Library
import com.dalapenko.laba.ui.theme.LabaTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.test.KoinTest
import org.koin.test.inject

@LargeTest
@RunWith(AndroidJUnit4::class)
class PlayerFilesPaneTest : KoinTest {
    private val book = TestFixtures.threeChapterBook()

    private val bookDao: BookDao by inject()
    private val trackDao: TrackDao by inject()
    private val database: AppDatabase by inject()

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun setupTestData() {
        runBlocking {
            bookDao.insert(book.bookEntity)
            trackDao.insertAll(book.trackEntities)
        }
    }

    @After
    fun tearDown() {
        database.clearAllTables()
    }

    @Test
    fun multiTrackBookOpensFilesPaneAndCloseReturnsToPlayer() {
        composeTestRule.setContent {
            LabaTheme {
                // Force a tablet-width window so the supporting Files pane is exercised on any device.
                DeviceConfigurationOverride(
                    DeviceConfigurationOverride.ForcedSize(DpSize(width = 1400.dp, height = 900.dp)),
                ) {
                    Box(Modifier.fillMaxSize().testTag("forced_window")) {
                        AppNavHost(rememberNavBackStack(Library))
                    }
                }
            }
        }
        composeTestRule.onNodeWithTag("forced_window").assertWidthIsAtLeast(1200.dp)

        composeTestRule.onNodeWithTag("book_card_${book.bookEntity.id}").performClick()

        composeTestRule.onNodeWithTag("player_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_content_bounds").assertHeightIsAtLeast(500.dp)
        composeTestRule.onNodeWithTag("player_track_file_name").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_file_position").assertIsDisplayed()
        val contentBounds = composeTestRule.onNodeWithTag("player_content_bounds").fetchSemanticsNode().boundsInRoot
        val bookProgressBounds = composeTestRule.onNodeWithTag("total_progress_info").fetchSemanticsNode().boundsInRoot
        val fileSeekBounds = composeTestRule.onNodeWithTag("position_slider").fetchSemanticsNode().boundsInRoot
        val speedBounds = composeTestRule.onNodeWithTag("speed_control").fetchSemanticsNode().boundsInRoot
        val playButtonBounds = composeTestRule.onNodeWithTag("play_pause_button").fetchSemanticsNode().boundsInRoot
        check(bookProgressBounds.center.x < contentBounds.center.x) {
            "Expected book progress on the left with cover and metadata"
        }
        check(fileSeekBounds.center.x < contentBounds.center.x) {
            "Expected current-file progress on the left with the book progress"
        }
        check(speedBounds.center.x > contentBounds.center.x) {
            "Expected playback controls and speed in the right column"
        }
        check(playButtonBounds.center.x > contentBounds.center.x) {
            "Expected transport controls on the right with playback speed"
        }
        composeTestRule.onNodeWithTag("speed_control").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_files_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_file_0").assertIsDisplayed()

        composeTestRule.onNodeWithTag("close_player_files_button").performClick()

        composeTestRule.onNodeWithTag("player_screen").assertIsDisplayed()
        check(composeTestRule.onAllNodesWithTag("player_files_screen").fetchSemanticsNodes().isEmpty()) {
            "Expected the Files pane to be absent after closing it"
        }
    }
}
