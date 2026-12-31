package com.botova.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TabPageRecordPolicyTest {

    @Test
    fun recordedPageIdentityAndPreviewSurviveTabPersistencePolicy() {
        val candidate = PersistableTabCandidate(
            id = "a1b2c3d4",
            url = "https://example.com/current",
            title = "Current title",
            isPrivate = false,
            isHomePage = false,
            previewFileName = "tab_a1b2c3d4_1760000000000.jpg",
            pageStatus = TabPageStatus.LOADED.storageValue,
            hasRecordedPage = true,
            previewUrl = "https://example.com/recorded",
            previewTitle = "Recorded title"
        )

        val (records, activeIndex) = SessionRestorePolicy.filterPersistableTabs(
            listOf(candidate),
            activeTabId = candidate.id
        )

        assertEquals(1, records.size)
        assertEquals(0, activeIndex)
        val record = records.single()
        assertEquals(candidate.id, record.id)
        assertEquals(candidate.previewFileName, record.previewFileName)
        assertEquals(candidate.previewUrl, record.previewUrl)
        assertEquals(candidate.previewTitle, record.previewTitle)
        assertTrue(record.hasRecordedPage)

        val (restored, restoredIndex) = SessionRestorePolicy.sanitizeRestoredTabs(records, activeIndex)
        assertEquals(0, restoredIndex)
        assertEquals(record, restored.single())
    }

    @Test
    fun interruptedLoadsBecomeQueuedNavigationsAfterRestore() {
        val record = SavedTabRecord(
            url = "https://example.com/article",
            title = "Article",
            id = "a1b2c3d4",
            previewFileName = "tab_a1b2c3d4_1760000000000.jpg",
            pageStatus = TabPageStatus.LOADING.storageValue,
            hasRecordedPage = true,
            previewUrl = "https://example.com/article",
            previewTitle = "Previously recorded article"
        )

        val (restored, _) = SessionRestorePolicy.sanitizeRestoredTabs(listOf(record), 0)
        val tab = restored.single()

        assertEquals(TabPageStatus.WAITING_FOR_NETWORK.storageValue, tab.pageStatus)
        assertEquals(record.url, tab.pendingNavigationUrl)
        assertEquals(record.previewFileName, tab.previewFileName)
        assertEquals("Previously recorded article", tab.previewTitle)
        assertTrue(tab.hasRecordedPage)
    }

    @Test
    fun privateTabsAndUnsafePreviewPathsAreNeverPersisted() {
        val candidates = listOf(
            PersistableTabCandidate(
                id = "a1b2c3d4",
                url = "https://private.example/",
                title = "Private",
                isPrivate = true,
                isHomePage = false
            ),
            PersistableTabCandidate(
                id = "b1c2d3e4",
                url = "https://example.com/",
                title = "Public",
                isPrivate = false,
                isHomePage = false,
                previewFileName = "../tab_a1b2c3d4_1760000000000.jpg",
                hasRecordedPage = true
            )
        )

        val (records, _) = SessionRestorePolicy.filterPersistableTabs(candidates, "b1c2d3e4")
        assertEquals(1, records.size)
        assertEquals("b1c2d3e4", records.single().id)
        assertNull(records.single().previewFileName)

        assertNull(
            SessionRestorePolicy.sanitizePreviewFileName(
                "tab_a1b2c3d4_1760000000000.jpg",
                "b1c2d3e4"
            )
        )
        assertFalse(SessionRestorePolicy.isPersistableUrl("file:///tmp/page.html"))
        assertTrue(SessionRestorePolicy.isPersistableUrl("https://example.com/page"))
    }

    @Test
    fun corruptTabIdsAreReplacedWithSafeIds() {
        val (restored, _) = SessionRestorePolicy.sanitizeRestoredTabs(
            listOf(
                SavedTabRecord(
                    url = "https://example.com/",
                    title = "Example",
                    id = "../etc",
                    previewFileName = "tab_abcdef12_1760000000000.jpg"
                )
            ),
            0
        )

        val safeId = restored.single().id
        assertTrue(Regex("[a-f0-9]{8}").matches(safeId))
        assertNull(restored.single().previewFileName)
    }
}
