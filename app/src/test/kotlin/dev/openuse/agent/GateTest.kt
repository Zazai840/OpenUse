package dev.openuse.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Source: owner's rules in the agents-drive spec: look/read/navigate always allowed, middle actions
// allowed per listed app, pay/send/delete/call/login always ask, URLs outside an allow list refused.
class GateTest {
    private val messages = "com.google.android.apps.messaging"
    private val rules = Rules(allowedApps = setOf(messages, "com.android.settings"))

    private fun tap(pkg: String, vararg labels: String, password: Boolean = false) =
        GateRequest("tap", Target(pkg, labels.toList(), password), pkg)

    @Test fun readingAndNavigatingAlwaysAllowed() {
        for (t in listOf("observe_screen", "screenshot", "list_apps", "read_notifications", "back", "home")) {
            assertEquals(t, Verdict.Allow, Gate.decide(GateRequest(t, foreground = "com.bank.app"), Rules()))
        }
        assertEquals(Verdict.Allow, Gate.decide(GateRequest("open_app"), Rules()))
    }

    @Test fun middleActionAllowedOnlyInListedApps() {
        assertEquals(Verdict.Allow, Gate.decide(tap(messages, "Start chat"), rules))
        assertTrue(Gate.decide(tap("com.shop.app", "Search"), rules) is Verdict.Ask)
    }

    @Test fun eachSensitiveClassAsksEvenInListedApps() {
        val cases = mapOf(
            Sensitive.SEND to listOf("Send", "Send message", "$messages:id/send_message_button"),
            Sensitive.PAY to listOf("Pay £12.99", "Buy now", "Place order", "Checkout"),
            Sensitive.DELETE to listOf("Delete", "Remove from cart", "Uninstall"),
            Sensitive.CALL to listOf("Call Mum", "Dial", "com.android.dialer:id/dialpad_voice_call_button"),
            Sensitive.LOGIN to listOf("Log in", "Sign in with Google", "Login"),
        )
        for ((kind, labels) in cases) for (label in labels) {
            assertEquals("$label", kind, Gate.classify(Target(messages, listOf(label))))
            assertTrue("$label", Gate.decide(tap(messages, label), rules) is Verdict.Ask)
        }
    }

    @Test fun slashesInRealLabelsDoNotHideTheSensitiveWord() {
        val cases = mapOf(
            Sensitive.PAY to listOf("Subscribe £4.99/month", "Buy now £9.99/mo", "Place your order", "Complete order", "Book", "Reserve table"),
            Sensitive.DELETE to listOf("Delete 2/3 photos", "Move to Trash", "Discard draft"),
            Sensitive.SEND to listOf("Send to Mum/Dad"),
        )
        for ((kind, labels) in cases) for (label in labels) assertEquals(label, kind, Gate.classify(Target(messages, listOf(label))))
    }

    @Test fun anUnknownWindowOrNoFocusedFieldIsRefused() {
        assertTrue(Gate.decide(GateRequest("tap", Target(null, listOf("Search")), messages), rules) is Verdict.Refuse)
        assertTrue(Gate.decide(GateRequest("tap", null, messages), rules) is Verdict.Refuse)
        assertTrue(Gate.decide(GateRequest("swipe", null, messages), rules) is Verdict.Refuse)
        assertTrue(Gate.decide(GateRequest("type", null, messages, text = "hi"), rules) is Verdict.Refuse)
    }

    @Test fun textTypedInPiecesIsCheckedAsTheFieldWouldHoldIt() {
        fun typing(current: String, text: String) = Gate.decide(GateRequest("type", Target(messages, listOf("Text message"), current = current), messages, text = text), rules)
        assertTrue(typing("tel", ":112") is Verdict.Refuse)
        assertTrue(typing("*#06", "#") is Verdict.Refuse)
        assertEquals(Verdict.Allow, typing("ht", "tps://example.com"))
        assertEquals(Verdict.Allow, typing("Back at ", "5:30"))
    }

    @Test fun displayLabelPrefersTheMatchingTextOverAnId() {
        val t = Target(messages, listOf("$messages:id/express_sign_in_layout", "Use without an account", "Sign in"))
        assertEquals("Sign in", Gate.display(t))
        assertEquals("Wi-Fi", Gate.display(Target(messages, listOf("x:id/title", "Wi-Fi"))))
        assertEquals("x:id/title", Gate.display(Target(messages, listOf("x:id/title"))))
    }

    @Test fun passwordFieldIsALoginEvenWithAPlainLabel() {
        assertEquals(Sensitive.LOGIN, Gate.classify(Target("com.shop.app", listOf("Enter text"), isPassword = true)))
    }

    @Test fun ordinaryLabelsAreNotSensitive() {
        for (label in listOf("Search", "Add alarm", "Wi-Fi", "Recall settings", "Postcode")) {
            assertEquals(label, null, Gate.classify(Target(messages, listOf(label))))
        }
    }

    @Test fun neverActsInSystemUiOrItsOwnApp() {
        for (pkg in listOf("com.android.systemui", "dev.openuse.agent")) {
            val v = Gate.decide(tap(pkg, "Approve"), Rules(allowedApps = setOf(pkg)))
            assertTrue("$pkg $v", v is Verdict.Refuse)
        }
    }

    @Test fun urlsOutsideTheAllowListAreRefused() {
        for (url in listOf("tel:112", "sms:07700900123?body=hi", "ussd:*21*0700#", "javascript:alert(1)", "intent://x#Intent;end", "no-scheme.example.com")) {
            assertTrue(url, Gate.decide(GateRequest("open_app", url = url), rules) is Verdict.Refuse)
        }
        assertEquals(Verdict.Allow, Gate.decide(GateRequest("open_app", url = "https://example.com/a?b=c:d"), rules))
        assertEquals(Verdict.Allow, Gate.decide(GateRequest("open_app", url = "HTTPS://example.com"), rules))
    }

    @Test fun typedUrlsAndUssdCodesAreCheckedToo() {
        val target = Target(messages, listOf("Text message"))
        assertTrue(Gate.decide(GateRequest("type", target, messages, text = "tel:112"), rules) is Verdict.Refuse)
        assertTrue(Gate.decide(GateRequest("type", target, messages, text = "*#06#"), rules) is Verdict.Refuse)
        assertEquals(Verdict.Allow, Gate.decide(GateRequest("type", target, messages, text = "Running late: back at 5"), rules))
    }

    @Test fun allowListCanOpenOtherSchemes() {
        val r = Rules(allowedUrlSchemes = setOf("https", "mailto"))
        assertEquals(Verdict.Allow, Gate.decide(GateRequest("open_app", url = "mailto:a@example.com"), r))
    }

    @Test fun unknownToolIsRefused() {
        assertTrue(Gate.decide(GateRequest("shell"), rules) is Verdict.Refuse)
    }

    @Test fun rulesFileParsingFailsClosed() {
        assertEquals(Rules(), Rules.parse(null))
        assertEquals(Rules(), Rules.parse("{not json"))
        val r = Rules.parse("""{"allowedApps":["a.b"],"allowedUrlSchemes":["HTTPS","mailto"],"askTimeoutSeconds":20}""")
        assertEquals(Rules(setOf("a.b"), setOf("https", "mailto"), 20), r)
        assertEquals(5, Rules.parse("""{"askTimeoutSeconds":0}""").askTimeoutSeconds)
    }
}
