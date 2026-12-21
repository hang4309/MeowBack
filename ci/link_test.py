"""Offline cross-app smoke test. Run only on the disposable, clean CI emulator."""
import os
import subprocess
import time

APP = "dev.meowback.android.linked"
HOST = "dev.meowback.fixture"
BRIDGE = APP + "/dev.meowback.android.ScreenBridge"


def shell(*args):
    return subprocess.check_output(["adb", "shell", *args], timeout=90, text=True).strip()


def run(mode):
    shell("input", "keyevent", "KEYCODE_WAKEUP")
    shell("wm", "dismiss-keyguard")
    shell("settings", "delete", "secure", "enabled_accessibility_services")
    for _ in range(20):
        if BRIDGE not in shell("dumpsys", "activity", "services", APP):
            break
        time.sleep(0.25)
    else:
        raise AssertionError("Previous fixture accessibility binding still active")
    shell("am", "force-stop", APP)
    shell("appops", "set", APP, "SYSTEM_ALERT_WINDOW", "allow")
    shell("pm", "grant", APP, "android.permission.POST_NOTIFICATIONS")
    component = APP + "/dev.meowback.android.SettingsActivity"
    launch = shell("am", "start", "-W", "-n", component)
    if "Status: ok" not in launch:
        raise AssertionError("Could not start settings")
    for _ in range(12):
        focus = [line for line in shell("dumpsys", "window", "windows").splitlines()
                 if "mCurrentFocus=" in line]
        if not focus or any(component in line for line in focus):
            break
        time.sleep(0.4)
    else:
        raise AssertionError("Settings did not get focus: " + str(focus))
    shell("settings", "put", "secure", "enabled_accessibility_services", BRIDGE)
    shell("settings", "put", "secure", "accessibility_enabled", "1")
    # Only set up the disposable emulator. Never retry a scenario or a write.
    for _ in range(30):
        if BRIDGE in shell("dumpsys", "activity", "services", APP):
            break
        time.sleep(0.35)
    else:
        raise AssertionError("Emulator did not bind the accessibility service")
    print("Testing", mode, flush=True)
    result = shell("am", "instrument", "-w", "-e", "mode", mode, HOST + "/.Runner")
    print(result, flush=True)
    print(shell("logcat", "-d", "-t", "1000", "-s", "FixtureInspection:I").splitlines()[-6:], flush=True)
    if "result=PASS " + mode not in result:
        raise AssertionError(f"Cross-app check failed in mode {mode}")


if __name__ == "__main__":
    if os.environ.get("GITHUB_ACTIONS") != "true" or not any(
            shell("getprop", key) == "1" for key in ("ro.kernel.qemu", "ro.boot.qemu")):
        raise SystemExit("Use a clean GitHub Actions emulator for this test.")
    groups = {
        "reading": ("rich", "crowded", "lengthy", "series", "swipe"),
        "drafts": ("empty", "occupied", "pending", "blank", "late", "cancel", "multiline", "newpost", "empty"),
        "protection": ("wrong", "search", "newpost", "stale", "switch", "multiple", "password", "newpost", "empty"),
    }
    group = os.environ.get("TEST_GROUP")
    modes = groups[group] if group else tuple(mode for cases in groups.values() for mode in cases)
    failed = []
    try:
        for mode in modes:
            try:
                run(mode)
            except (AssertionError, subprocess.SubprocessError) as error:
                failed.append(mode)
                print(f"FAIL {mode}: {error}", flush=True)
                shell("am", "force-stop", HOST)
        if failed:
            raise SystemExit("Failures: " + ", ".join(failed))
    finally:
        shell("settings", "delete", "secure", "enabled_accessibility_services")
        shell("settings", "put", "secure", "accessibility_enabled", "0")
        shell("am", "force-stop", APP)
