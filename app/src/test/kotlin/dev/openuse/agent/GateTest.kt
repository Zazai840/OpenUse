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
        for (t in listOf("observe_screen", "screenshot", "list_apps", "read_notifications", "find_contact", "back", "home")) {
            assertEquals(t, Verdict.Allow, Gate.decide(GateRequest(t, foreground = "com.bank.app"), Rules()))
        }
        assertEquals(Verdict.Allow, Gate.decide(GateRequest("open_app"), Rules()))
    }

    // Source: part 1 of the pack 1 plan: a reply through a notification's reply box is a send that asks, and a standing rule matches only the sender.
    @Test fun aNotificationReplyAsksUnlessTheSenderIsExactlyNamedAndNotInAGroup() {
        val named = Rules(standing = listOf(StandingRule(Sensitive.SEND, "Sam")))
        fun reply(sender: String, pkg: String = messages, group: Boolean = false) = GateRequest("reply_notification", Target(pkg, listOf(sender).filter { it.isNotEmpty() }), text = "ok", group = group)
        assertTrue(Gate.decide(reply("Sam"), Rules()) is Verdict.Ask)
        assertEquals(Verdict.Standing("send Sam"), Gate.decide(reply("sam "), named))
        for (r in listOf(reply("Sam's Pizza"), reply("Samantha"), reply("Sam", group = true), reply(""))) assertTrue(Gate.decide(r, named) is Verdict.Ask)
        assertTrue(Gate.decide(reply("Sam", pkg = "dev.openuse.agent"), named) is Verdict.Refuse)
        assertTrue(Gate.decide(GateRequest("reply_notification"), named) is Verdict.Refuse)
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
        val r = Rules.parse("""{"allowedApps":["a.b"],"allowedUrlSchemes":["HTTPS","mailto"],"batchTimes":["07:30","25:00","18:00"]}""")
        assertEquals(Rules(setOf("a.b"), setOf("https", "mailto"), listOf("07:30", "18:00")), r)
        assertEquals(listOf("08:00", "18:00"), Rules.parse("{}").batchTimes)
    }

    // Source: approve-only plan question 2: a pay rule needs a payee and a cap, and only send and pay can have rules.
    @Test fun standingRulesAreNarrowOrDropped() {
        val r = Rules.parse("""{"standing":[
            {"kind":"send","who":"Sam"},{"kind":"pay","who":"Acme","cap":20},{"kind":"pay","who":"Acme"},
            {"kind":"pay","who":"Acme","cap":-5},{"kind":"send","who":" "},{"kind":"call","who":"Sam"},{"kind":"delete","who":"Sam"}]}""")
        assertEquals(listOf(StandingRule(Sensitive.SEND, "Sam"), StandingRule(Sensitive.PAY, "Acme", 20.0)), r.standing)
    }

    @Test fun inboxBookkeepingToolsNeverTouchThePhoneAndAreAlwaysAllowed() {
        for (t in listOf("record_done", "check_approval")) assertEquals(Verdict.Allow, Gate.decide(GateRequest(t), Rules()))
    }

    // Source: approve-only plan question 2 ("under a cap"): an amount the reader cannot plainly parse must never pass a cap.
    @Test fun anUnreadableOrCutShortScreenNeverCoversAPayment() {
        val rules = Rules(allowedApps = setOf(messages), standing = listOf(StandingRule(Sensitive.PAY, "Acme", 20.0)))
        fun verdict(body: String) = Gate.decide(tap(messages, "Pay now").copy(screen = "window $messages\n  TextView \"Acme $body\" [0,0,1,1]\n"), rules)
        assertEquals(Verdict.Standing("pay Acme"), verdict("£5"))
        assertEquals(Verdict.Standing("pay Acme"), verdict("15 GBP"))
        assertTrue(verdict("GBP150.00 and £2") is Verdict.Ask)
        assertTrue(verdict("150.00USD and £2") is Verdict.Ask)
        for (bad in listOf("€1.234,56", "\$1 234", "50,00 €", "£5 and £1.234,56", "£1,23")) assertTrue(bad, verdict(bad) is Verdict.Ask)
        assertTrue(Gate.decide(tap(messages, "Pay now").copy(screen = "window $messages\n  TextView \"Acme £5\" [0,0,1,1]\n${Gate.TRUNCATED}\n"), rules) is Verdict.Ask)
    }

    @Test fun aSendIsOnlyStandingWhenTheNamedContactIsOnScreen() {
        val rules = Rules(allowedApps = setOf(messages), standing = listOf(StandingRule(Sensitive.SEND, "Sam")))
        val send = tap(messages, "Send")
        assertEquals(Verdict.Standing("send Sam"), Gate.decide(send.copy(screen = "window $messages\n  TextView \"Chat with Sam\" [0,0,1,1] heading\n"), rules))
        assertEquals(Verdict.Standing("send Sam"), Gate.decide(send.copy(screen = "window $messages Sam\n"), rules))
        assertTrue(Gate.decide(send.copy(screen = "window $messages Chat\n  TextView \"Sam: see you at 7\" [0,0,1,1]\n"), rules) is Verdict.Ask)
        assertTrue(Gate.decide(send.copy(screen = "window $messages\n  TextView \"Chat with Samantha\" [0,0,1,1] heading\n"), rules) is Verdict.Ask)
        assertTrue(Gate.decide(send, rules) is Verdict.Ask)
    }

    // Source: part 2 (calendar-alarms): read, add, move and the clock tools run unasked; delete and any event with guests ask first.
    @Test fun calendarAndClockToolsAllowExceptDeleteAndGuests() {
        val rules = Rules()
        for (t in listOf("calendar_events", "calendar_add", "calendar_move", "set_alarm", "set_timer", "cancel_alarm")) assertEquals(t, Verdict.Allow, Gate.decide(GateRequest(t), rules))
        for (t in listOf("calendar_add", "calendar_move")) assertTrue(t, Gate.decide(GateRequest(t, guests = true), rules) is Verdict.Ask)
        assertTrue(Gate.decide(GateRequest("calendar_delete"), rules) is Verdict.Ask)
        assertTrue(Gate.decide(GateRequest("calendar_delete", guests = false), rules.copy(allowedApps = setOf("calendar"))) is Verdict.Ask)
    }
}
