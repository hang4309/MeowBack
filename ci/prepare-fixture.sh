#!/usr/bin/env bash
# Only patch the disposable test job's checkout. Other workflows never build
# or upload anything from this job. Production has no fixture switch.
set -eu
test "${GITHUB_ACTIONS:-}" = true
test "${GITHUB_JOB:-}" = reply
python3 - <<'PY'
from pathlib import Path
src = Path("app/src/main/java/dev/meowback/android")
bridge = src / "ScreenBridge.kt"
panel = src / "Panel.kt"
manifest = Path("app/src/main/AndroidManifest.xml")
def change(path, old, new):
    data = path.read_text()
    assert data.count(old) == 1, old
    path.write_text(data.replace(old,new))
change(bridge, 'const val X = "com.twitter.android"', 'const val X = "dev.meowback.fixture"')
overlay = src / "OverlayService.kt"
change(overlay, 'val delay = outcome.nextInspection(number, SystemClock.elapsedRealtime() - started)',
       'android.util.Log.i("FixtureInspection", "check=$number status=$outcome elapsed=" + (SystemClock.elapsedRealtime() - started))\n            val delay = outcome.nextInspection(number, SystemClock.elapsedRealtime() - started)')
change(manifest, '<uses-permission android:name="android.permission.INTERNET"/>', '')
change(panel, 'private fun profile() = Profiles.active(c, image != null)',
       'private fun profile() = Profile(id = "local-test", name = "Test", model = "offline", vision = true, base = "https://fixture.invalid/v1")')
s = panel.read_text()
start = s.index('                val key = Profiles.key(app, p)')
end = s.index('            main.post {\n                if (!state.finish(ticket)', start)
panel.write_text(s[:start] + '''                check(BuildConfig.DEBUG)
                check(q.author == "@sample" && q.quote.isEmpty() && q.parents.isEmpty())
                check(q.image == null && q.extraImages.isEmpty())
                if (q.intentZh != "验证原帖 series") check(q.thread.isEmpty())
                when (q.intentZh) {
                    "验证原帖 rich" -> check(q.target == "A joke for @bravo 👩🏽‍💻 😹😹 #Cats 𝕏")
                    "验证原帖 crowded" -> check(q.target == "Pick the mint plan.")
                    "验证原帖 lengthy" -> check(q.target ==
                        "Long post begins. " + "The quick fox jumped. ".repeat(350) + "Do not lose this ending 😹")
                    "验证原帖 series" -> {
                        check(q.target == "Part 3: ship it.")
                        check(q.thread.map { it.text } == listOf("Part 1: build it.", "Part 2: test it."))
                        check(q.thread.all { it.author == "@sample" && it.quote.isEmpty() })
                    }
                    else -> check(q.intentZh.isNotBlank() && q.target == "The price went up again.")
                }
                ResultData(items = listOf(
                    Item("faithful", "That is quite a jump.", "测试句一"),
                    Item("idiomatic", "Quite a leap.", "测试句二"),
                    Item("short", "Ouch.", "测试句三")
                ))
            }
''' + s[end:])
PY
