package com.botova.browser

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mozilla.geckoview.GeckoSession

class SitePermissionStoreTest {

    private class FakeSharedPreferences : SharedPreferences {
        private val map = linkedMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = map
        override fun getString(key: String?, defValue: String?): String? = (map[key] as? String) ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String?, defValue: Int): Int = (map[key] as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = (map[key] as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = (map[key] as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = (map[key] as? Boolean) ?: defValue
        override fun contains(key: String?): Boolean = map.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = linkedMapOf<String, Any?>()
            private val removals = mutableSetOf<String>()
            private var clearAll = false

            override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = this
            override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?): SharedPreferences.Editor = apply { if (key != null) removals.add(key) }
            override fun clear(): SharedPreferences.Editor = apply { clearAll = true }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                if (clearAll) map.clear()
                removals.forEach { map.remove(it) }
                map.putAll(pending)
            }
        }
    }

    @Test
    fun normalizeOriginAcceptsHttpHttpsAndRejectsUnsafeSchemes() {
        assertEquals("https://example.com", SitePermissionStore.normalizeOrigin("https://EXAMPLE.com:443/path?q=1#top"))
        assertEquals("http://localhost:8080", SitePermissionStore.normalizeOrigin("http://localhost:8080/app"))
        assertNull(SitePermissionStore.normalizeOrigin("javascript:alert(1)"))
        assertNull(SitePermissionStore.normalizeOrigin("file:///etc/passwd"))
        assertNull(SitePermissionStore.normalizeOrigin("data:text/html,hi"))
        assertNull(SitePermissionStore.normalizeOrigin("   "))
    }

    @Test
    fun privateModeDecisionsAreNeverPersisted() {
        val store = SitePermissionStore(FakeSharedPreferences())
        val geo = GeckoSession.PermissionDelegate.PERMISSION_GEOLOCATION

        store.saveDecision("https://maps.example.com/view", geo, allowed = true, privateMode = true)
        assertNull(store.getDecision("https://maps.example.com", geo))

        store.saveDecision("https://maps.example.com/view", geo, allowed = true, privateMode = false)
        assertEquals(true, store.getDecision("https://maps.example.com/other", geo))

        store.clearOrigin("https://maps.example.com")
        assertNull(store.getDecision("https://maps.example.com", geo))
    }

    @Test
    fun unknownPermissionTypeFailsClosed() {
        assertTrue(SitePermissionStore.isKnownPromptablePermission(GeckoSession.PermissionDelegate.PERMISSION_GEOLOCATION))
        assertFalse(SitePermissionStore.isKnownPromptablePermission(-999))
        assertNull(SitePermissionStore.permissionLabel(99999))
    }

    @Test
    fun rememberedDenyPersistsAndCanBeReversedIndividually() {
        val store = SitePermissionStore(FakeSharedPreferences())
        val geo = GeckoSession.PermissionDelegate.PERMISSION_GEOLOCATION
        val cam = SitePermissionStore.PERMISSION_MEDIA_CAMERA

        store.saveDecision("https://news.example.com/article", geo, allowed = false, privateMode = false)
        store.saveDecision("https://news.example.com/call", cam, allowed = true, privateMode = false)

        assertEquals(false, store.getDecision("https://news.example.com", geo))
        assertEquals(true, store.getDecision("https://news.example.com", cam))
        assertEquals("Camera", SitePermissionStore.permissionLabel(cam))

        // Reversing only Location leaves Camera intact
        store.clearPermission("https://news.example.com", geo)
        assertNull(store.getDecision("https://news.example.com", geo))
        assertEquals(true, store.getDecision("https://news.example.com", cam))

        // Reversing Camera removes the origin entry cleanly
        store.clearPermission("https://news.example.com", cam)
        assertNull(store.getDecision("https://news.example.com", cam))
        assertTrue(store.listAll().isEmpty())
    }
}
