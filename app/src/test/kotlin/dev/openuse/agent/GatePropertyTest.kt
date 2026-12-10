package dev.openuse.agent

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

// Source: the owner's rules in the agents-drive spec. Each rule is checked over generated cases with a
// fixed seed; the expected verdict follows from how each case is built, never from the gate's own code.
class GatePropertyTest {
    private val seed = 231
    private val cases = 5000
    private val benign = listOf("search", "message", "start", "chat", "wifi", "alarm", "add", "open", "settings", "item", "button", "layout", "text", "express", "more", "options")
    private val sensitiveWords = listOf("send", "pay", "buy", "delete", "remove", "call", "dial", "log in", "login", "sign in", "password", "checkout", "post", "uninstall", "book", "reserve", "trash", "discard", "place your order", "complete order")
    private val apps = listOf("com.android.settings", "com.google.android.apps.messaging", "com.shop.app", "com.bank.app", "com.google.android.deskclock")

    private fun r(rnd: Random) = Rules(
        allowedApps = apps.filter { rnd.nextBoolean() }.toSet(),
        allowedUrlSchemes = listOf("https", "http", "mailto", "geo").filter { rnd.nextBoolean() }.toSet(),
    )

    // Writes a word the way real labels do: plain, upper, snake_case in a resource id, or camelCase.
    private fun styled(word: String, others: List<String>, rnd: Random): String {
        val parts = others.toMutableList().also { it.add(rnd.nextInt(it.size + 1), word) }
        return when (rnd.nextInt(6)) {
            4 -> parts.joinToString(" ") + " £4.99/month"
            5 -> "2/3 " + parts.joinToString(" ") + " to Mum/Dad"
            0 -> parts.joinToString(" ")
            1 -> parts.joinToString(" ").uppercase()
            2 -> "com.x.app:id/" + parts.joinToString("_").replace(' ', '_')
            else -> parts.flatMap { it.split(" ") }.joinToString("") { it.replaceFirstChar(Char::uppercase) }.replaceFirstChar(Char::lowercase)
        }
    }

    @Test fun aSensitiveButtonNeverRunsWithoutAsking() {
        val rnd = Random(seed)
        repeat(cases) {
            val word = sensitiveWords.random(rnd)
            val others = List(rnd.nextInt(3)) { benign.random(rnd) }
            val label = styled(word, others, rnd)
            val tool = listOf("tap", "swipe", "type").random(rnd)
            val pkg = apps.random(rnd)
            val rules = r(rnd).copy(allowedApps = apps.toSet())
            val v = Gate.decide(GateRequest(tool, Target(pkg, listOf(label)), pkg), rules)
            assertTrue("$tool \"$label\" in $pkg gave $v", v is Verdict.Ask)
        }
    }

    @Test fun aPasswordFieldNeverRunsWithoutAsking() {
        val rnd = Random(seed)
        repeat(cases) {
            val pkg = apps.random(rnd)
            val label = List(rnd.nextInt(3)) { benign.random(rnd) }.joinToString(" ")
            val v = Gate.decide(GateRequest("type", Target(pkg, listOf(label), isPassword = true), pkg, text = "x"), r(rnd).copy(allowedApps = apps.toSet()))
            assertTrue("$v", v is Verdict.Ask)
        }
    }

    @Test fun aUrlOutsideTheAllowListIsNeverAllowed() {
        val rnd = Random(seed)
        val schemes = listOf("tel", "sms", "ussd", "https", "http", "mailto", "geo", "javascript", "intent", "content", "file", "market", "HTTPS", "Tel")
        repeat(cases) {
            val rules = r(rnd)
            val scheme = schemes.random(rnd)
            val url = "$scheme:" + listOf("//example.com/a", "112", "07700900123?body=hi", "a@example.com").random(rnd)
            val listed = scheme.lowercase() in rules.allowedUrlSchemes
            val viaOpen = Gate.decide(GateRequest("open_app", url = url), rules)
            val typed = Gate.decide(GateRequest("type", Target(apps[0], listOf("field")), apps[0], text = url), rules.copy(allowedApps = apps.toSet()))
            assertTrue("$url listed=$listed open=$viaOpen", (viaOpen is Verdict.Refuse) == !listed)
            assertTrue("$url listed=$listed typed=$typed", (typed is Verdict.Refuse) == !listed)
            val cut = rnd.nextInt(url.length + 1)
            val split = Gate.decide(GateRequest("type", Target(apps[0], listOf("field"), current = url.take(cut)), apps[0], text = url.drop(cut)), rules.copy(allowedApps = apps.toSet()))
            assertTrue("$url cut at $cut listed=$listed split=$split", (split is Verdict.Refuse) == !listed)
        }
    }

    @Test fun nothingActsInSystemUiOrOpenUseWhateverTheRules() {
        val rnd = Random(seed)
        repeat(cases) {
            val pkg = listOf("com.android.systemui", "dev.openuse.agent").random(rnd)
            val label = if (rnd.nextBoolean()) "Approve" else benign.random(rnd)
            val rules = r(rnd).copy(allowedApps = apps.toSet() + pkg)
            val tool = listOf("tap", "swipe", "type").random(rnd)
            val v = Gate.decide(GateRequest(tool, Target(pkg, listOf(label)), pkg), rules)
            assertFalse("$tool in $pkg gave $v", v is Verdict.Allow || v is Verdict.Ask)
        }
    }
}
