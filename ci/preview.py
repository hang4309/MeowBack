"""Run only on a disposable, empty Android emulator with the signed preview installed."""
import re
import subprocess
import time
import xml.etree.ElementTree as ET

APP = "dev.meowback.android"


def shell(*args):
    return subprocess.check_output(["adb", "shell", *map(str, args)], timeout=30, text=True)


def launch(activity, *args):
    print(shell("am", "start", "-W", "-n", APP + "/." + activity, *args), flush=True)
    time.sleep(1)
    assert APP + "/." + activity in shell("dumpsys", "activity", "activities"), activity


def find(label, tap=False):
    labels = []
    for _ in range(5):
        time.sleep(1)
        result = shell("uiautomator", "dump", "/sdcard/preview.xml")
        if "dumped" not in result.lower():
            continue
        nodes = ET.fromstring(shell("cat", "/sdcard/preview.xml"))
        labels = []
        for node in nodes.iter("node"):
            text = node.get("text") or node.get("content-desc") or ""
            if text:
                labels.append(text[:70])
            if label not in text or node.get("package") != APP:
                continue
            if tap:
                x, y, r, b = map(int, re.findall(r"\d+", node.get("bounds")))
                shell("input", "tap", (x + r) // 2, (y + b) // 2)
            print("PASS", label, flush=True)
            return
    raise AssertionError((label, labels[:30]))


shell("am", "force-stop", APP)
launch("SettingsActivity")
find("Continue with ChatGPT")
find("离线样例", tap=True)
find("You cut my quota in half")
shell("am", "force-stop", APP)
launch("ShareActivity", "-a", "android.intent.action.SEND", "-t", "text/plain",
       "--es", "android.intent.extra.TEXT", "Sample_post_2026")
find("Sample_post_2026")
shell("am", "force-stop", APP)
shell("appops", "set", APP, "SYSTEM_ALERT_WINDOW", "allow")
if int(shell("getprop", "ro.build.version.sdk").strip()) >= 33:
    shell("pm", "grant", APP, "android.permission.POST_NOTIFICATIONS")
launch("SettingsActivity")
find("开启悬浮球", tap=True)
time.sleep(2)
assert APP + "/.OverlayService" in shell("dumpsys", "activity", "services", APP)
assert "APPLICATION_OVERLAY" in shell("dumpsys", "window", "windows")
print("PASS floating service and overlay window")
shell("am", "force-stop", APP)
