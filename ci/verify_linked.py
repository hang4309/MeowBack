"""Run only on a disposable, empty Android emulator with the signed preview installed."""
import re
import subprocess
import time
import xml.etree.ElementTree as ET

APP = "dev.meowback.android.linked"
COMPONENT = APP + "/dev.meowback.android."


def shell(*args):
    return subprocess.check_output(["adb", "shell", *map(str, args)], timeout=30, text=True)


def launch(activity, *args):
    print(shell("am", "start", "-W", "-n", COMPONENT + activity, *args), flush=True)
    time.sleep(1)
    assert COMPONENT + activity in shell("dumpsys", "activity", "activities"), activity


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
find("Continue with ChatGPT", tap=True)
find("使用 ChatGPT 登录")
find("取消", tap=True)
find("还没选择模型")
find("允许悬浮显示")
find("管理 X 联动权限", tap=True)
find("开启 X 读帖与填入")
find("取消", tap=True)
find("未开启 · 在无障碍设置")
find("离线样例", tap=True)
find("You cut my quota in half")
shell("am", "force-stop", APP)
launch("ShareActivity", "-a", "android.intent.action.SEND", "-t", "text/plain",
       "--es", "android.intent.extra.TEXT", "Sample_post_2026")
find("Sample_post_2026")
shell("am", "force-stop", APP)
launch("ShareActivity", "-a", "android.intent.action.SEND", "-t", "text/plain",
       "--es", "android.intent.extra.TEXT", "https://x.com/sample/status/1234")
find("这里收到的是链接")
shell("am", "force-stop", APP)
launch("ShareActivity", "-a", "android.intent.action.PROCESS_TEXT", "-t", "text/plain",
       "--ez", "android.intent.extra.PROCESS_TEXT_READONLY", "false",
       "--es", "android.intent.extra.PROCESS_TEXT", "Selected_word")
find("Selected_word")
shell("input", "keyevent", "KEYCODE_BACK")
shell("am", "force-stop", APP)
shell("appops", "set", APP, "SYSTEM_ALERT_WINDOW", "allow")
if int(shell("getprop", "ro.build.version.sdk").strip()) >= 33:
    shell("pm", "grant", APP, "android.permission.POST_NOTIFICATIONS")
launch("SettingsActivity")
find("开启悬浮球", tap=True)
time.sleep(2)
assert COMPONENT + "OverlayService" in shell("dumpsys", "activity", "services", APP)
assert "APPLICATION_OVERLAY" in shell("dumpsys", "window", "windows")
print("PASS floating service and overlay window")
shell("appops", "set", APP, "SYSTEM_ALERT_WINDOW", "deny")
for _ in range(12):
    time.sleep(1)
    if COMPONENT + "OverlayService" not in shell("dumpsys", "activity", "services", APP):
        break
else:
    raise AssertionError("Overlay service stayed alive after permission was revoked")
# Confirm the open screen refreshes without tapping Back or relaunching.
find("允许悬浮显示")
shell("am", "force-stop", APP)
launch("SettingsActivity")
find("允许悬浮显示")
print("PASS permission revocation and restart")
shell("am", "force-stop", APP)
