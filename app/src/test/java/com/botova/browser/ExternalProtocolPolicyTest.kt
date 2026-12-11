package com.botova.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalProtocolPolicyTest {

    @Test
    fun internalWebSchemesAreAllowedDirectly() {
        assertEquals(ExternalProtocolPolicy.Action.ALLOW_INTERNAL, ExternalProtocolPolicy.classify("https://youtube.com/watch?v=123"))
        assertEquals(ExternalProtocolPolicy.Action.ALLOW_INTERNAL, ExternalProtocolPolicy.classify("http://example.com"))
        assertEquals(ExternalProtocolPolicy.Action.ALLOW_INTERNAL, ExternalProtocolPolicy.classify("about:blank"))
        assertEquals(ExternalProtocolPolicy.Action.ALLOW_INTERNAL, ExternalProtocolPolicy.classify("blob:https://example.com/uuid"))
        assertEquals(ExternalProtocolPolicy.Action.ALLOW_INTERNAL, ExternalProtocolPolicy.classify("data:text/html;charset=utf-8,hi"))
    }

    @Test
    fun dangerousAndMalformedSchemesAreBlocked() {
        assertEquals(ExternalProtocolPolicy.Action.BLOCK, ExternalProtocolPolicy.classify("file:///etc/passwd"))
        assertEquals(ExternalProtocolPolicy.Action.BLOCK, ExternalProtocolPolicy.classify("content://com.android.contacts/data"))
        assertEquals(ExternalProtocolPolicy.Action.BLOCK, ExternalProtocolPolicy.classify("javascript:alert(1)"))
        assertEquals(ExternalProtocolPolicy.Action.BLOCK, ExternalProtocolPolicy.classify("android-app://com.example.app"))
        assertEquals(ExternalProtocolPolicy.Action.BLOCK, ExternalProtocolPolicy.classify("chrome://settings"))
        assertEquals(ExternalProtocolPolicy.Action.BLOCK, ExternalProtocolPolicy.classify(""))
        assertEquals(ExternalProtocolPolicy.Action.BLOCK, ExternalProtocolPolicy.classify(null))
        assertEquals(ExternalProtocolPolicy.Action.BLOCK, ExternalProtocolPolicy.classify("://missing-scheme"))
        assertNull(ExternalProtocolPolicy.extractScheme("123invalid://host"))
    }

    @Test
    fun externalAppSchemesRequireExplicitConfirmation() {
        assertEquals(ExternalProtocolPolicy.Action.CONFIRM_EXTERNAL, ExternalProtocolPolicy.classify("mailto:user@example.com"))
        assertEquals(ExternalProtocolPolicy.Action.CONFIRM_EXTERNAL, ExternalProtocolPolicy.classify("tel:+1234567890"))
        assertEquals(ExternalProtocolPolicy.Action.CONFIRM_EXTERNAL, ExternalProtocolPolicy.classify("intent://watch?v=1#Intent;scheme=vnd.youtube;end"))
        assertEquals(ExternalProtocolPolicy.Action.CONFIRM_EXTERNAL, ExternalProtocolPolicy.classify("market://details?id=com.example"))
        assertEquals(ExternalProtocolPolicy.Action.CONFIRM_EXTERNAL, ExternalProtocolPolicy.classify("tg://resolve?domain=botova"))
    }

    @Test
    fun confirmationTargetIsSanitizedAndBounded() {
        val longUri = "mailto:test@example.com?subject=" + "a".repeat(200)
        val formatted = ExternalProtocolPolicy.formatConfirmationTarget(longUri)
        assertTrue(formatted.length <= 140)
        assertTrue(formatted.endsWith("..."))
        assertEquals("tel:123 456", ExternalProtocolPolicy.formatConfirmationTarget("tel:123\n\t456"))
    }
}
