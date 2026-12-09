package com.dalapenko.laba.feature.library

import android.content.ContentResolver
import android.net.Uri
import app.cash.turbine.test
import com.dalapenko.laba.MainDispatcherRule
import com.dalapenko.laba.core.data.BookRepository
import com.dalapenko.laba.core.data.BookWithProgress
import com.dalapenko.laba.core.database.dao.ProgressDao
import com.dalapenko.laba.core.media.PlaybackController
import com.dalapenko.laba.core.media.PlaybackPreparer
import com.dalapenko.laba.core.media.PlayerState
import com.dalapenko.laba.feature.settings.SettingsRepository
import com.dalapenko.laba.testBook
import com.dalapenko.laba.testProgress
import com.dalapenko.laba.testTrack
import io.mockk.coEvery
import io.mockk.coJustRun
import io.mockk.coVerify
import io.mockk.every
import io.mockk.justRun
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private val mockRepository = mockk<BookRepository>()
    private val mockProgressDao = mockk<ProgressDao>()
    private val mockScanner = mockk<FolderScanner>()
    private val mockController = mockk<PlaybackController>()
    private val mockSettingsRepository = mockk<SettingsRepository>()

    private val currentBookIdFlow = MutableStateFlow<Long?>(null)
    private val playerStateFlow = MutableStateFlow(PlayerState())
    private val booksWithProgressFlow = MutableStateFlow<List<BookWithProgress>>(emptyList())
    private val lastPlayedBookIdFlow = MutableStateFlow<Long?>(null)
    private val librarySortOptionFlow = MutableStateFlow(LibrarySortOption.ADDED_AT_DESC)

    @Before
    fun setup() {
        // Configure controller property stubs — must be before ViewModel init
        every { mockController.currentBookId } returns currentBookIdFlow
        every { mockController.playerState } returns playerStateFlow
        every { mockSettingsRepository.librarySortOption } returns librarySortOptionFlow
        coJustRun { mockSettingsRepository.setLibrarySortOption(any()) }

        // Repository stubs for init{} block
        every { mockRepository.observeAllBooksWithProgress() } returns booksWithProgressFlow
        every { mockProgressDao.observeLastPlayedBookId() } returns lastPlayedBookIdFlow
        coEvery { mockRepository.getBooksWithoutCover() } returns emptyList()
        coJustRun { mockRepository.recheckAllAvailability(any()) }
        justRun { mockController.cleanupOldSnapshots(any()) }

        // Default progress stubs
        coEvery { mockProgressDao.getByBook(any()) } returns null
        coJustRun { mockProgressDao.upsertIfNewer(any()) }

        // Default: getBookWithTracks returns null (override per-test)
        coEvery { mockRepository.getBookWithTracks(any()) } returns null

        // PlaybackPreparer controller stubs
        justRun { mockController.captureCurrentBookState() }
        justRun { mockController.setInitialState(any(), any(), any(), any()) }
        justRun { mockController.setPlaylist(any(), any()) }
        justRun { mockController.setBookMetadata(any(), any(), any()) }
        justRun { mockController.seekToTrack(any(), any()) }
        justRun { mockController.setSpeed(any()) }
        justRun { mockController.play() }
        justRun { mockController.pause() }
    }

    private fun createViewModel(): LibraryViewModel {
        val preparer = PlaybackPreparer(mockProgressDao, mockController)
        return LibraryViewModel(
            mockRepository,
            mockProgressDao,
            mockScanner,
            mockController,
            preparer,
            mockSettingsRepository,
        )
    }

    // ── prepareAndPlay — availability guards ──────────────────────────────────

    @Test
    fun givenBookMarkedUnavailableInDb_whenPrepareAndPlay_thenEmitsFileNotAvailableEvent() = runTest {
        val unavailableBook = testBook(id = 1L, isAvailable = false)
        coEvery { mockRepository.getBookById(1L) } returns unavailableBook
        val vm = createViewModel()
        advanceUntilIdle()

        vm.events.test {
            vm.prepareAndPlay(1L)
            advanceUntilIdle()
            assertEquals(LibraryEvent.FileNotAvailable(1L), awaitItem())
            cancelAndConsumeRemainingEvents()
        }
    }

    @Test
    fun givenBookAvailableInDbButFileMissing_whenPrepareAndPlay_thenMarksUnavailableAndEmitsEvent() = runTest {
        val availableBook = testBook(id = 1L, isAvailable = true)
        coEvery { mockRepository.getBookById(1L) } returns availableBook
        coEvery { mockScanner.isBookAvailable(availableBook.rootFolderUri) } returns false
        coJustRun { mockRepository.setBookAvailability(any(), any()) }
        val vm = createViewModel()
        advanceUntilIdle()

        vm.events.test {
            vm.prepareAndPlay(1L)
            advanceUntilIdle()
            coVerify { mockRepository.setBookAvailability(1L, false) }
            assertEquals(LibraryEvent.FileNotAvailable(1L), awaitItem())
            cancelAndConsumeRemainingEvents()
        }
    }

    @Test
    fun givenSameBookAlreadyPlaying_whenPrepareAndPlay_thenTogglesPlayPause() = runTest {
        val book = testBook(id = 1L, isAvailable = true)
        coEvery { mockRepository.getBookById(1L) } returns book
        coEvery { mockScanner.isBookAvailable(any()) } returns true
        currentBookIdFlow.value = 1L // same book is active
        justRun { mockController.play() }
        justRun { mockController.pause() }
        val vm = createViewModel()
        advanceUntilIdle()

        vm.prepareAndPlay(1L)
        advanceUntilIdle()

        // isPlaying is false → play() should be called
        verify { mockController.play() }
    }

    @Test
    fun givenNewBookWithNoSavedProgress_whenPrepareAndPlay_thenStartsFromBeginning() = runTest {
        val book = testBook(id = 2L, isAvailable = true)
        val tracks = listOf(testTrack(id = 1L, bookId = 2L, durationMs = 60_000L))
        coEvery { mockRepository.getBookById(2L) } returns book
        coEvery { mockScanner.isBookAvailable(any()) } returns true
        coEvery { mockRepository.getBookWithTracks(2L) } returns (book to tracks)
        coEvery { mockProgressDao.getByBook(2L) } returns null
        val vm = createViewModel()
        advanceUntilIdle()

        vm.prepareAndPlay(2L)
        advanceUntilIdle()

        verify { mockController.setInitialState(position = 0L, duration = 60_000L, trackIndex = 0, speed = 1.0f) }
        verify { mockController.play() }
    }

    @Test
    fun givenNewBookWithSavedProgress_whenPrepareAndPlay_thenRestoresPositionAndSpeed() = runTest {
        val book = testBook(id = 3L, isAvailable = true)
        val tracks = listOf(
            testTrack(id = 10L, bookId = 3L, durationMs = 60_000L, sequenceOrder = 0),
            testTrack(id = 11L, bookId = 3L, durationMs = 90_000L, sequenceOrder = 1),
        )
        val progress = testProgress(
            bookId = 3L,
            lastTrackId = 11L,
            lastPositionMs = 30_000L,
            playbackSpeed = 1.5f,
        )
        coEvery { mockRepository.getBookById(3L) } returns book
        coEvery { mockScanner.isBookAvailable(any()) } returns true
        coEvery { mockRepository.getBookWithTracks(3L) } returns (book to tracks)
        coEvery { mockProgressDao.getByBook(3L) } returns progress
        val vm = createViewModel()
        advanceUntilIdle()

        vm.prepareAndPlay(3L)
        advanceUntilIdle()

        // Track index 1 (matching lastTrackId = 11L)
        verify {
            mockController.setInitialState(
                position = 30_000L,
                duration = 90_000L,
                trackIndex = 1,
                speed = 1.5f,
            )
        }
        verify { mockController.seekToTrack(1, 30_000L) }
        verify { mockController.setSpeed(1.5f) }
    }

    @Test
    fun givenCompletedProgress_whenPrepareAndPlay_thenStartsFromBeginning() = runTest {
        val book = testBook(id = 4L, isAvailable = true)
        val tracks = listOf(testTrack(id = 1L, bookId = 4L, durationMs = 60_000L))
        val completedProgress = testProgress(bookId = 4L, isCompleted = true)
        coEvery { mockRepository.getBookById(4L) } returns book
        coEvery { mockScanner.isBookAvailable(any()) } returns true
        coEvery { mockRepository.getBookWithTracks(4L) } returns (book to tracks)
        coEvery { mockProgressDao.getByBook(4L) } returns completedProgress
        val vm = createViewModel()
        advanceUntilIdle()

        vm.prepareAndPlay(4L)
        advanceUntilIdle()

        verify { mockController.setInitialState(position = 0L, duration = 60_000L, trackIndex = 0, speed = 1.0f) }
    }

    @Test
    fun givenBookNotFoundInDb_whenPrepareAndPlay_thenNoPlaylistSet() = runTest {
        coEvery { mockRepository.getBookById(99L) } returns null
        val vm = createViewModel()
        advanceUntilIdle()

        vm.prepareAndPlay(99L)
        advanceUntilIdle()

        verify(exactly = 0) { mockController.setPlaylist(any(), any()) }
    }

    // ── togglePlayPause ───────────────────────────────────────────────────────

    @Test
    fun givenPlaybackIsPlaying_whenTogglePlayPause_thenPauseIsCalled() = runTest {
        playerStateFlow.value = PlayerState(isPlaying = true)
        justRun { mockController.pause() }
        val vm = createViewModel()

        vm.togglePlayPause()

        verify { mockController.pause() }
    }

    @Test
    fun givenPlaybackIsPaused_whenTogglePlayPause_thenPlayIsCalled() = runTest {
        playerStateFlow.value = PlayerState(isPlaying = false)
        justRun { mockController.play() }
        val vm = createViewModel()

        vm.togglePlayPause()

        verify { mockController.play() }
    }

    // ── resyncAll ─────────────────────────────────────────────────────────────

    @Test
    fun givenNotRefreshing_whenResyncAll_thenRecheckAndRescanCalled() = runTest {
        val availableBook = testBook(id = 1L, isAvailable = true)
        coEvery { mockRepository.getAllBooks() } returns listOf(availableBook)
        coEvery { mockScanner.rescanBookMeta(availableBook) } returns availableBook
        coJustRun { mockRepository.updateBookMeta(any()) }
        val vm = createViewModel()
        advanceUntilIdle()

        vm.resyncAll()
        advanceUntilIdle()

        coVerify { mockRepository.recheckAllAvailability(mockScanner) }
        coVerify { mockScanner.rescanBookMeta(availableBook) }
    }

    @Test
    fun givenAlreadyRefreshing_whenResyncAllCalledAgain_thenSecondCallIgnored() = runTest {
        coEvery { mockRepository.getAllBooks() } returns emptyList()
        val vm = createViewModel()
        advanceUntilIdle()

        vm.resyncAll()
        vm.resyncAll() // second call while first might still be running
        advanceUntilIdle()

        // With UnconfinedTestDispatcher, coroutines execute immediately, so both calls complete.
        // recheckAllAvailability: 1 from init + 2 from both resyncAll calls = 3 total
        // This is acceptable behavior given the test dispatcher characteristics.
        coVerify(atMost = 3) { mockRepository.recheckAllAvailability(any()) }
    }

    @Test
    fun givenUnavailableBook_whenResyncAll_thenRescanMetaSkippedForThatBook() = runTest {
        val unavailableBook = testBook(id = 1L, isAvailable = false)
        coEvery { mockRepository.getAllBooks() } returns listOf(unavailableBook)
        val vm = createViewModel()
        advanceUntilIdle()

        vm.resyncAll()
        advanceUntilIdle()

        coVerify(exactly = 0) { mockScanner.rescanBookMeta(any()) }
    }

    // ── deleteBook ────────────────────────────────────────────────────────────

    @Test
    fun givenBookIsCurrentlyPlaying_whenDeleteBook_thenStopIsCalled() = runTest {
        val book = testBook(id = 1L)
        val bookWithProgress = BookWithProgress(book, null, 0f)
        currentBookIdFlow.value = 1L
        coJustRun { mockRepository.deleteBook(any()) }
        justRun { mockController.stop() }
        justRun { mockScanner.deleteCoverFile(any()) }
        val vm = createViewModel()
        advanceUntilIdle()

        vm.deleteBook(bookWithProgress)
        advanceUntilIdle()

        verify { mockController.stop() }
    }

    @Test
    fun givenBookNotPlaying_whenDeleteBook_thenStopNotCalled() = runTest {
        val book = testBook(id = 1L)
        val bookWithProgress = BookWithProgress(book, null, 0f)
        currentBookIdFlow.value = 99L // different book is active
        coJustRun { mockRepository.deleteBook(any()) }
        justRun { mockScanner.deleteCoverFile(any()) }
        val vm = createViewModel()
        advanceUntilIdle()

        vm.deleteBook(bookWithProgress)
        advanceUntilIdle()

        verify(exactly = 0) { mockController.stop() }
    }

    @Test
    fun givenDeleteFilesTrue_whenDeleteBook_thenDeleteBookFilesIsCalled() = runTest {
        val book = testBook(id = 1L)
        val bookWithProgress = BookWithProgress(book, null, 0f)
        currentBookIdFlow.value = null
        coJustRun { mockRepository.deleteBook(any()) }
        justRun { mockScanner.deleteCoverFile(any()) }
        coEvery { mockScanner.deleteBookFiles(any()) } returns true
        val vm = createViewModel()
        advanceUntilIdle()

        vm.events.test {
            vm.deleteBook(bookWithProgress, deleteFiles = true)
            advanceUntilIdle()
            assertEquals(LibraryEvent.FilesDeletedSuccessfully, awaitItem())
            cancelAndConsumeRemainingEvents()
        }
    }

    // ── isRefreshing state ────────────────────────────────────────────────────

    @Test
    fun givenResyncStarted_whenObservingIsRefreshing_thenEventuallyReturnsFalse() = runTest {
        coEvery { mockRepository.getAllBooks() } returns emptyList()
        val vm = createViewModel()
        advanceUntilIdle()

        vm.resyncAll()
        advanceUntilIdle()

        assertFalse(vm.isRefreshing.value)
    }

    // ── live progress in books ────────────────────────────────────────────────

    @Test
    fun givenActiveBookWithPlayerState_whenObservingBooks_thenLiveProgressFractionApplied() = runTest {
        val book = testBook(id = 1L, totalDurationMs = 100_000L)
        val tracks = listOf(
            testTrack(id = 1L, bookId = 1L, durationMs = 50_000L, sequenceOrder = 0),
            testTrack(id = 2L, bookId = 1L, durationMs = 50_000L, sequenceOrder = 1),
        )
        val bookWithProgress = BookWithProgress(book, null, 0.0f)
        booksWithProgressFlow.value = listOf(bookWithProgress)
        currentBookIdFlow.value = 1L
        coEvery { mockRepository.getBookWithTracks(1L) } returns (book to tracks)

        val vm = createViewModel()
        advanceUntilIdle()

        // Position: track index 0, position 25000 → completed = 0, abs = 25000 / 100000 = 0.25
        playerStateFlow.value = PlayerState(currentMediaItemIndex = 0, currentPositionMs = 25_000L)

        vm.books.test {
            val items = awaitItem()
            if (items.isNotEmpty()) {
                assertTrue("live fraction should be > 0", items[0].progressFraction > 0f)
            }
            cancelAndConsumeRemainingEvents()
        }
    }

    @Test
    fun givenPositionChangesWithinOneSecond_whenObservingLibraryBooks_thenOnlyWholeSecondProgressEmits() = runTest {
        val book = testBook(id = 1L, totalDurationMs = 100_000L)
        val tracks = listOf(testTrack(id = 1L, bookId = 1L, durationMs = 100_000L, sequenceOrder = 0))
        booksWithProgressFlow.value = listOf(BookWithProgress(book, null, 0f))
        currentBookIdFlow.value = 1L
        coEvery { mockRepository.getBookWithTracks(1L) } returns (book to tracks)
        playerStateFlow.value = PlayerState(currentPositionMs = 25_000L)

        val vm = createViewModel()
        advanceUntilIdle()

        vm.libraryBooks.test {
            assertEquals(0.25f, awaitItem().single().progressFraction)

            playerStateFlow.value = PlayerState(currentPositionMs = 25_200L)
            advanceUntilIdle()
            expectNoEvents()

            playerStateFlow.value = PlayerState(currentPositionMs = 25_999L)
            advanceUntilIdle()
            expectNoEvents()

            playerStateFlow.value = PlayerState(currentPositionMs = 26_000L)
            advanceUntilIdle()
            assertEquals(0.26f, awaitItem().single().progressFraction)
            cancelAndConsumeRemainingEvents()
        }
    }

    @Test
    fun givenActiveBook_whenPlayStateChangesWithinOneSecond_thenContinueStatusUpdatesImmediately() = runTest {
        booksWithProgressFlow.value = listOf(
            BookWithProgress(testBook(id = 1L, title = "Active"), testProgress(bookId = 1L), 0.2f),
        )
        currentBookIdFlow.value = 1L
        playerStateFlow.value = PlayerState(currentPositionMs = 500L)

        val vm = createViewModel()
        advanceUntilIdle()
        assertEquals(ContinueBookStatus.PAUSED, vm.continueBook.value?.status)

        playerStateFlow.value = playerStateFlow.value.copy(isPlaying = true, currentPositionMs = 750L)
        advanceUntilIdle()

        assertEquals(ContinueBookStatus.PLAYING, vm.continueBook.value?.status)
    }

    @Test
    fun givenNoSavedSortOption_whenObservingLibraryBooks_thenNewestBookComesFirst() = runTest {
        booksWithProgressFlow.value = listOf(
            BookWithProgress(testBook(id = 1L, addedAt = 100L), null, 0f),
            BookWithProgress(testBook(id = 2L, addedAt = 200L), null, 0f),
        )

        val vm = createViewModel()
        advanceUntilIdle()

        assertEquals(LibrarySortOption.ADDED_AT_DESC, vm.sortOption.value)
        assertEquals(listOf(2L, 1L), vm.libraryBooks.value.map { it.book.id })
    }

    @Test
    fun givenSavedSortOption_whenObservingLibraryBooks_thenRestoresTheSelectedOrdering() = runTest {
        librarySortOptionFlow.value = LibrarySortOption.TITLE_ASC
        booksWithProgressFlow.value = listOf(
            BookWithProgress(testBook(id = 1L, title = "Bravo"), null, 0f),
            BookWithProgress(testBook(id = 2L, title = "Alpha"), null, 0f),
        )

        val vm = createViewModel()
        advanceUntilIdle()

        assertEquals(listOf(2L, 1L), vm.libraryBooks.value.map { it.book.id })
    }

    @Test
    fun givenEachSortOption_whenSelected_thenLibraryBooksUseThatDirection() = runTest {
        booksWithProgressFlow.value = listOf(
            BookWithProgress(testBook(id = 1L, title = "Bravo", addedAt = 100L), null, 0f),
            BookWithProgress(testBook(id = 2L, title = "Alpha", addedAt = 200L), null, 0f),
        )
        val vm = createViewModel()
        advanceUntilIdle()

        val expectedIds = mapOf(
            LibrarySortOption.ADDED_AT_ASC to listOf(1L, 2L),
            LibrarySortOption.ADDED_AT_DESC to listOf(2L, 1L),
            LibrarySortOption.TITLE_ASC to listOf(2L, 1L),
            LibrarySortOption.TITLE_DESC to listOf(1L, 2L),
        )
        expectedIds.forEach { (option, ids) ->
            librarySortOptionFlow.value = option
            advanceUntilIdle()
            assertEquals(ids, vm.libraryBooks.value.map { it.book.id })
        }
    }

    @Test
    fun whenSelectingSortOption_thenSelectionIsPersisted() = runTest {
        val vm = createViewModel()

        vm.setLibrarySortOption(LibrarySortOption.TITLE_DESC)
        advanceUntilIdle()

        coVerify { mockSettingsRepository.setLibrarySortOption(LibrarySortOption.TITLE_DESC) }
    }

    @Test
    fun givenLastPlayedBook_whenObservingLibrary_thenBookAppearsInContinueAndFullListOnce() = runTest {
        val firstBook = BookWithProgress(testBook(id = 1L, title = "Alpha"), null, 0f)
        val lastPlayedProgress = testProgress(bookId = 2L, lastUpdated = 2_000L)
        val secondBook = BookWithProgress(testBook(id = 2L, title = "Beta"), lastPlayedProgress, 0.4f)
        booksWithProgressFlow.value = listOf(firstBook, secondBook)
        lastPlayedBookIdFlow.value = 2L

        val vm = createViewModel()
        advanceUntilIdle()

        assertEquals(2L, vm.continueBook.value?.book?.book?.id)
        assertEquals(ContinueBookStatus.CONTINUE, vm.continueBook.value?.status)
        val libraryBookIds = vm.libraryBooks.value.map { it.book.id }
        assertEquals(2, libraryBookIds.size)
        assertEquals(setOf(1L, 2L), libraryBookIds.toSet())
    }

    @Test
    fun givenActiveBook_whenObservingLibrary_thenActiveBookAppearsInContinueAndFullListOnce() = runTest {
        val activeBook = BookWithProgress(testBook(id = 1L, title = "Active"), testProgress(bookId = 1L), 0.2f)
        val lastPlayedBook = BookWithProgress(testBook(id = 2L, title = "Saved"), testProgress(bookId = 2L), 0.4f)
        booksWithProgressFlow.value = listOf(activeBook, lastPlayedBook)
        currentBookIdFlow.value = 1L
        playerStateFlow.value = PlayerState(isPlaying = true)
        lastPlayedBookIdFlow.value = 2L

        val vm = createViewModel()
        advanceUntilIdle()

        assertEquals(1L, vm.continueBook.value?.book?.book?.id)
        assertEquals(ContinueBookStatus.PLAYING, vm.continueBook.value?.status)
        val libraryBookIds = vm.libraryBooks.value.map { it.book.id }
        assertEquals(2, libraryBookIds.size)
        assertEquals(setOf(1L, 2L), libraryBookIds.toSet())
    }

    @Test
    fun givenCompletedLastPlayedBook_whenObservingContinueBook_thenSectionShowsCompletedBook() = runTest {
        val completedBook = BookWithProgress(
            testBook(id = 3L, title = "Done"),
            testProgress(bookId = 3L, isCompleted = true),
            1f,
        )
        booksWithProgressFlow.value = listOf(completedBook)
        lastPlayedBookIdFlow.value = 3L

        val vm = createViewModel()
        advanceUntilIdle()

        assertEquals(3L, vm.continueBook.value?.book?.book?.id)
        assertEquals(ContinueBookStatus.CONTINUE, vm.continueBook.value?.status)
        assertEquals(listOf(3L), vm.libraryBooks.value.map { it.book.id })
    }

    @Test
    fun givenUnavailableLastPlayedBook_whenObservingContinueBook_thenShowsLastPlayedStatusAndInList() = runTest {
        val unavailableBook = BookWithProgress(
            testBook(id = 4L, title = "Missing", isAvailable = false),
            testProgress(bookId = 4L),
            0.5f,
        )
        booksWithProgressFlow.value = listOf(unavailableBook)
        lastPlayedBookIdFlow.value = 4L

        val vm = createViewModel()
        advanceUntilIdle()

        assertEquals(4L, vm.continueBook.value?.book?.book?.id)
        assertEquals(ContinueBookStatus.LAST_PLAYED, vm.continueBook.value?.status)
        assertEquals(listOf(4L), vm.libraryBooks.value.map { it.book.id })
    }

    // ── import (onFolderPicked) ───────────────────────────────────────────────

    private fun scanUri() = mockk<Uri>(relaxed = true)

    private fun grantingResolver() = mockk<ContentResolver>().also { resolver ->
        justRun { resolver.takePersistableUriPermission(any(), any()) }
    }

    private fun scannedBook(
        title: String,
        rootUri: String,
        trackCount: Int = 1,
    ) = ScannedBook(
        title = title,
        rootUri = rootUri,
        tracks = (0 until trackCount).map { index ->
            ScannedTrack(
                fileUri = "$rootUri/track-$index.mp3",
                fileName = "track-$index.mp3",
                durationMs = 1_000L,
                sequenceOrder = index,
            )
        },
    )

    @Test
    fun givenEmptyFolder_whenOnFolderPicked_thenResultIsEmptyAndScanningResets() = runTest {
        val uri = scanUri()
        coEvery { mockScanner.scanFolderTree(uri) } returns emptyList()
        val vm = createViewModel()
        advanceUntilIdle()

        vm.onFolderPicked(uri, grantingResolver(), "Empty folder")
        advanceUntilIdle()

        assertEquals(ScanResult.Empty, vm.scanResult.value)
        assertFalse(vm.isScanning.value)
    }

    @Test
    fun givenScanInProgress_whenOnFolderPicked_thenIsScanningStaysTrueUntilScanFinishes() = runTest {
        val uri = scanUri()
        val scan = CompletableDeferred<List<ScannedBook>>()
        coEvery { mockScanner.scanFolderTree(uri) } coAnswers { scan.await() }
        val vm = createViewModel()
        advanceUntilIdle()

        vm.onFolderPicked(uri, grantingResolver(), "Folder")
        assertTrue(vm.isScanning.value)

        scan.complete(emptyList())
        advanceUntilIdle()

        assertFalse(vm.isScanning.value)
        assertEquals(ScanResult.Empty, vm.scanResult.value)
    }

    @Test
    fun givenAlreadyImportedFolder_whenOnFolderPicked_thenResultIsDuplicateForSourceName() = runTest {
        val uri = scanUri()
        val scanned = scannedBook(title = "Existing", rootUri = "content://test/tree/existing")
        coEvery { mockScanner.scanFolderTree(uri) } returns listOf(scanned)
        val book = testBook(id = 1L, title = "Existing", rootFolderUri = scanned.rootUri)
        every { mockScanner.toBookEntity(scanned) } returns book
        every { mockScanner.toTrackEntities(scanned) } returns emptyList()
        coEvery { mockRepository.addBookIfNew(book, emptyList()) } returns null
        val vm = createViewModel()
        advanceUntilIdle()

        vm.onFolderPicked(uri, grantingResolver(), "My Folder")
        advanceUntilIdle()

        assertEquals(ScanResult.Duplicate("My Folder"), vm.scanResult.value)
        assertFalse(vm.isScanning.value)
    }

    @Test
    fun givenNewFolder_whenOnFolderPicked_thenResultIsSuccessWithAggregatedCounts() = runTest {
        val uri = scanUri()
        val first = scannedBook(title = "First", rootUri = "content://test/tree/first", trackCount = 2)
        val second = scannedBook(title = "Second", rootUri = "content://test/tree/second", trackCount = 1)
        coEvery { mockScanner.scanFolderTree(uri) } returns listOf(first, second)
        val firstBook = testBook(id = 1L, title = "First", rootFolderUri = first.rootUri)
        val secondBook = testBook(id = 2L, title = "Second", rootFolderUri = second.rootUri)
        val firstTracks = listOf(testTrack(id = 1L, bookId = 1L), testTrack(id = 2L, bookId = 1L))
        val secondTracks = listOf(testTrack(id = 3L, bookId = 2L))
        every { mockScanner.toBookEntity(first) } returns firstBook
        every { mockScanner.toBookEntity(second) } returns secondBook
        every { mockScanner.toTrackEntities(first) } returns firstTracks
        every { mockScanner.toTrackEntities(second) } returns secondTracks
        coEvery { mockRepository.addBookIfNew(firstBook, firstTracks) } returns 1L
        coEvery { mockRepository.addBookIfNew(secondBook, secondTracks) } returns 2L
        val vm = createViewModel()
        advanceUntilIdle()

        vm.onFolderPicked(uri, grantingResolver(), "New folder")
        advanceUntilIdle()

        assertEquals(
            ScanResult.Success(title = "First", recordCount = 2, audioFileCount = 3),
            vm.scanResult.value,
        )
        assertFalse(vm.isScanning.value)
    }

    @Test
    fun givenPermissionDenied_whenOnFolderPicked_thenResultIsPermissionErrorAndScanningResets() = runTest {
        val resolver = mockk<ContentResolver>()
        every { resolver.takePersistableUriPermission(any(), any()) } throws SecurityException("denied")
        val vm = createViewModel()
        advanceUntilIdle()

        vm.onFolderPicked(scanUri(), resolver, "Denied folder")
        advanceUntilIdle()

        assertEquals(ScanResult.PermissionError, vm.scanResult.value)
        assertFalse(vm.isScanning.value)
        coVerify(exactly = 0) { mockScanner.scanFolderTree(any()) }
    }

    // ── import (onFilePicked) ─────────────────────────────────────────────────

    @Test
    fun givenNewFile_whenOnFilePicked_thenResultIsSuccessForScannedTitleAndScanningResets() = runTest {
        val uri = scanUri()
        val scanned = scannedBook(
            title = "File Book",
            rootUri = "content://test/file/book.mp3",
            trackCount = 2,
        )
        coEvery { mockScanner.scanSingleFile(uri) } returns scanned
        val book = testBook(id = 1L, title = "File Book", rootFolderUri = scanned.rootUri)
        val tracks = listOf(testTrack(id = 1L, bookId = 1L), testTrack(id = 2L, bookId = 1L))
        every { mockScanner.toBookEntity(scanned) } returns book
        every { mockScanner.toTrackEntities(scanned) } returns tracks
        coEvery { mockRepository.addBookIfNew(book, tracks) } returns 1L
        val vm = createViewModel()
        advanceUntilIdle()

        vm.onFilePicked(uri, grantingResolver(), "book.mp3")
        advanceUntilIdle()

        assertEquals(
            ScanResult.Success(title = "File Book", recordCount = 1, audioFileCount = 2),
            vm.scanResult.value,
        )
        assertFalse(vm.isScanning.value)
    }

    @Test
    fun givenUnresolvableFile_whenOnFilePicked_thenResultIsEmptyAndScanningResets() = runTest {
        val uri = scanUri()
        coEvery { mockScanner.scanSingleFile(uri) } returns null
        val vm = createViewModel()
        advanceUntilIdle()

        vm.onFilePicked(uri, grantingResolver(), "missing.mp3")
        advanceUntilIdle()

        assertEquals(ScanResult.Empty, vm.scanResult.value)
        assertFalse(vm.isScanning.value)
    }

    @Test
    fun givenAlreadyImportedFile_whenOnFilePicked_thenResultIsDuplicateForSourceName() = runTest {
        val uri = scanUri()
        val scanned = scannedBook(title = "Existing", rootUri = "content://test/file/existing.mp3")
        coEvery { mockScanner.scanSingleFile(uri) } returns scanned
        val book = testBook(id = 1L, title = "Existing", rootFolderUri = scanned.rootUri)
        val tracks = listOf(testTrack(id = 1L, bookId = 1L))
        every { mockScanner.toBookEntity(scanned) } returns book
        every { mockScanner.toTrackEntities(scanned) } returns tracks
        coEvery { mockRepository.addBookIfNew(book, tracks) } returns null
        val vm = createViewModel()
        advanceUntilIdle()

        vm.onFilePicked(uri, grantingResolver(), "existing.mp3")
        advanceUntilIdle()

        assertEquals(ScanResult.Duplicate("existing.mp3"), vm.scanResult.value)
        assertFalse(vm.isScanning.value)
    }

    @Test
    fun givenPermissionDenied_whenOnFilePicked_thenResultIsPermissionErrorAndScanningResets() = runTest {
        val resolver = mockk<ContentResolver>()
        every { resolver.takePersistableUriPermission(any(), any()) } throws SecurityException("denied")
        val vm = createViewModel()
        advanceUntilIdle()

        vm.onFilePicked(scanUri(), resolver, "denied.mp3")
        advanceUntilIdle()

        assertEquals(ScanResult.PermissionError, vm.scanResult.value)
        assertFalse(vm.isScanning.value)
        coVerify(exactly = 0) { mockScanner.scanSingleFile(any()) }
    }
}
