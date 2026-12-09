package com.dalapenko.laba

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.filters.LargeTest
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dalapenko.laba.feature.library.LibraryImportOverlay
import com.dalapenko.laba.feature.library.ScanResult
import com.dalapenko.laba.feature.player.ChapterBottomSheet
import com.dalapenko.laba.core.database.entity.TrackEntity
import com.dalapenko.laba.ui.theme.LabaTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@LargeTest
@RunWith(AndroidJUnit4::class)
class LibraryImportOutcomeTest {
    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun loadingOutcomeShowsScrimSpinnerAndFolderLabel() {
        composeTestRule.setContent {
            LabaTheme {
                LibraryImportOverlay(
                    isScanning = true,
                    result = null,
                    onDismiss = {},
                )
            }
        }

        composeTestRule.onNodeWithTag("import_loading_overlay").assertIsDisplayed()
        composeTestRule.onNodeWithTag("import_loading_label", useUnmergedTree = true).assertIsDisplayed()
        composeTestRule.onNodeWithTag("import_result_card").assertDoesNotExist()
    }

    @Test
    fun successOutcomeShowsRealSummaryAndNoAction() {
        val expectedTitle = composeTestRule.activity.getString(R.string.library_import_added_title)
        composeTestRule.setContent {
            LabaTheme {
                LibraryImportOverlay(
                    isScanning = false,
                    result = ScanResult.Success(
                        title = "Imported book",
                        recordCount = 2,
                        audioFileCount = 12,
                    ),
                    onDismiss = {},
                )
            }
        }

        composeTestRule.onNodeWithTag("import_result_card").assertIsDisplayed()
        composeTestRule.onNodeWithText(expectedTitle).assertIsDisplayed()
        val summary = composeTestRule.onNodeWithTag(
            "import_result_summary",
            useUnmergedTree = true,
        ).fetchSemanticsNode()
            .config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString("") { it.text }
        check(summary.contains("2")) { "Expected real record count in summary, got: $summary" }
        check(summary.contains("12")) { "Expected real file count in summary, got: $summary" }
        composeTestRule.onNodeWithTag("import_result_dismiss").assertDoesNotExist()
    }

    @Test
    fun errorOutcomeStaysUntilGotItDismissesIt() {
        var dismissed = false
        val expectedTitle = composeTestRule.activity.getString(R.string.library_import_no_audio_title)
        composeTestRule.setContent {
            LabaTheme {
                LibraryImportOverlay(
                    isScanning = false,
                    result = ScanResult.Empty,
                    onDismiss = { dismissed = true },
                )
            }
        }

        composeTestRule.onNodeWithTag("import_result_card").assertIsDisplayed()
        composeTestRule.onNodeWithText(expectedTitle).assertIsDisplayed()
        composeTestRule.onNodeWithTag("import_result_dismiss").assertIsDisplayed().performClick()
        check(dismissed) { "Expected Got it to dismiss the error card" }
    }

    @Test
    fun successOutcomeAutoHidesAfterVisibleWindow() {
        composeTestRule.mainClock.autoAdvance = false
        var result by mutableStateOf<ScanResult?>(
            ScanResult.Success(title = "Imported book", recordCount = 1, audioFileCount = 2),
        )
        composeTestRule.setContent {
            LabaTheme {
                LibraryImportOverlay(
                    isScanning = false,
                    result = result,
                    onDismiss = { result = null },
                )
            }
        }

        composeTestRule.mainClock.advanceTimeBy(2_000L)
        composeTestRule.onNodeWithTag("import_result_card").assertIsDisplayed()

        composeTestRule.mainClock.advanceTimeBy(1_000L)
        composeTestRule.onNodeWithTag("import_result_card").assertDoesNotExist()
        composeTestRule.mainClock.autoAdvance = true
    }

    @Test
    fun errorOutcomeDoesNotAutoHideAndOnlyDismissesOnGotIt() {
        composeTestRule.mainClock.autoAdvance = false
        var result by mutableStateOf<ScanResult?>(ScanResult.PermissionError)
        composeTestRule.setContent {
            LabaTheme {
                LibraryImportOverlay(
                    isScanning = false,
                    result = result,
                    onDismiss = { result = null },
                )
            }
        }

        composeTestRule.mainClock.advanceTimeBy(4_000L)
        composeTestRule.onNodeWithTag("import_result_card").assertIsDisplayed()

        composeTestRule.onNodeWithTag("import_result_dismiss").performClick()
        composeTestRule.mainClock.advanceTimeByFrame()
        composeTestRule.onNodeWithTag("import_result_card").assertDoesNotExist()
        composeTestRule.mainClock.autoAdvance = true
    }

    @Test
    fun noOutcomeShowsNoCardOrLoadingOverlay() {
        composeTestRule.setContent {
            LabaTheme {
                LibraryImportOverlay(
                    isScanning = false,
                    result = null,
                    onDismiss = {},
                )
            }
        }

        composeTestRule.onNodeWithTag("import_result_card").assertDoesNotExist()
        composeTestRule.onNodeWithTag("import_loading_overlay").assertDoesNotExist()
    }

    @Test
    fun eachOutcomeMapsToItsOwnCard() {
        val noAudioTitle = composeTestRule.activity.getString(R.string.library_import_no_audio_title)
        val duplicateTitle = composeTestRule.activity.getString(R.string.library_import_duplicate_title)
        val permissionTitle = composeTestRule.activity.getString(R.string.library_import_permission_title)
        val addedTitle = composeTestRule.activity.getString(R.string.library_import_added_title)
        var result by mutableStateOf<ScanResult?>(ScanResult.Empty)
        composeTestRule.setContent {
            LabaTheme {
                LibraryImportOverlay(
                    isScanning = false,
                    result = result,
                    onDismiss = {},
                )
            }
        }

        composeTestRule.onNodeWithText(noAudioTitle).assertIsDisplayed()

        result = ScanResult.Duplicate(sourceName = "Duplicate folder")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(duplicateTitle).assertIsDisplayed()
        composeTestRule.onNodeWithText(noAudioTitle).assertDoesNotExist()

        result = ScanResult.PermissionError
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(permissionTitle).assertIsDisplayed()
        composeTestRule.onNodeWithText(duplicateTitle).assertDoesNotExist()

        result = ScanResult.Success(title = "Imported book", recordCount = 1, audioFileCount = 2)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText(addedTitle).assertIsDisplayed()
        composeTestRule.onNodeWithText(permissionTitle).assertDoesNotExist()
        composeTestRule.onNodeWithTag("import_result_dismiss").assertDoesNotExist()
    }

    @Test
    fun backDuringScanningIsConsumedAndActivityStays() {
        composeTestRule.setContent {
            LabaTheme {
                LibraryImportOverlay(
                    isScanning = true,
                    result = null,
                    onDismiss = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        val dispatcher = composeTestRule.activity.onBackPressedDispatcher
        assertTrue(dispatcher.hasEnabledCallbacks())

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            dispatcher.onBackPressed()
        }
        composeTestRule.waitForIdle()

        assertFalse(composeTestRule.activity.isFinishing)
        composeTestRule.onNodeWithTag("import_loading_overlay").assertIsDisplayed()
    }

    @Test
    fun backIsNotInterceptedWhenNotScanning() {
        composeTestRule.setContent {
            LabaTheme {
                LibraryImportOverlay(
                    isScanning = false,
                    result = null,
                    onDismiss = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        assertFalse(composeTestRule.activity.onBackPressedDispatcher.hasEnabledCallbacks())
    }

    @Test
    fun chapterSheetTitleUsesTheSharedHandleGapAtActualSystemFontScale() {
        val fontScale = assertSystemFontScale(composeTestRule.activity, "ChapterGeometry")
        composeTestRule.setContent {
            LabaTheme {
                ChapterBottomSheet(
                    tracks = listOf(
                        TrackEntity(
                            bookId = 1L,
                            fileUri = "content://test",
                            fileName = "Chapter",
                            durationMs = 60_000L,
                            sequenceOrder = 0,
                        ),
                    ),
                    currentTrackIndex = 0,
                    onTrackSelected = {},
                    onDismiss = {},
                )
            }
        }
        composeTestRule.waitForIdle()
        val title = composeTestRule.onNodeWithTag("chapters_title").fetchSemanticsNode().boundsInRoot
        val handle = composeTestRule.onNodeWithTag(
            "app_modal_sheet_handle",
            useUnmergedTree = true,
        ).fetchSemanticsNode().boundsInRoot
        val gap = with(composeTestRule.density) { (title.top - handle.bottom).toDp().value }
        assertTextHeightGrows(fontScale, title.height, "chapterTitleHeightPx", "ChapterGeometry")
        android.util.Log.i(
            "ChapterGeometry",
            "systemFontScale=$fontScale titleHeight=${title.height}px handleToTitle=$gap dp",
        )
        check(kotlin.math.abs(gap - 16f) <= 1f) { "Chapter systemFontScale=$fontScale handle-to-title=$gap dp" }
        saveDeviceScreenshot("chapters-system-scale-$fontScale.png")
    }
}
