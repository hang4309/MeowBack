package dev.meowback.fixture;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.EditText;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Predicate;

/** Only installed alongside a disposable CI build on an empty emulator. */
public final class Runner extends Instrumentation {
    private static final String APP = "dev.meowback.android.linked";
    private static final String HOST = "dev.meowback.fixture";
    private static final String RESPONSE = "That is quite a jump.";
    private static final String MULTILINE = "A sharp rise.\nWill it last?";
    private static final String POST = "The price went up again.";
    private final Set<String> labels = new LinkedHashSet<>();
    private UiAutomation ui;
    private String mode;
    private String phase = "start";

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        mode = args.getString("mode");
        start();
    }

    @Override public void onStart() {
        Bundle report = new Bundle();
        try {
            // A normal uiautomator dump can suspend the accessibility service under test.
            ui = getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
            AccessibilityServiceInfo info = ui.getServiceInfo();
            info.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                    | AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
            ui.setServiceInfo(info);
            exercise();
            report.putString("result", "PASS " + mode);
            finish(Activity.RESULT_OK, report);
        } catch (Throwable e) {
            report.putString("result", "FAIL " + mode + " at " + phase + ": " + e + " labels=" + labels);
            finish(Activity.RESULT_CANCELED, report);
        }
    }

    private static String value(CharSequence s) { return s == null ? "" : s.toString(); }

    private AccessibilityNodeInfo locate(AccessibilityNodeInfo n, String pkg,
                                         Predicate<AccessibilityNodeInfo> match) {
        if (n == null) return null;
        if (n.isVisibleToUser() && pkg.equals(value(n.getPackageName()))) {
            String text = value(n.getText()) + " " + value(n.getContentDescription());
            if (!text.trim().isEmpty()) labels.add(text.substring(0, Math.min(text.length(), 80)));
            if (match.test(n)) return n;
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo hit = locate(n.getChild(i), pkg, match);
            if (hit != null) return hit;
        }
        return null;
    }

    private AccessibilityNodeInfo await(String step, String pkg, Predicate<AccessibilityNodeInfo> match) {
        return await(step, pkg, match, false);
    }

    private AccessibilityNodeInfo await(String step, String pkg, Predicate<AccessibilityNodeInfo> match,
                                        boolean revealInPanel) {
        phase = step;
        long deadline = SystemClock.elapsedRealtime() + 12500;
        int scrolls = 0;
        do {
            labels.clear();
            AccessibilityNodeInfo panel = null;
            for (AccessibilityWindowInfo w : ui.getWindows()) {
                AccessibilityNodeInfo root = w.getRoot();
                if (root == null || !pkg.equals(value(root.getPackageName()))) continue;
                AccessibilityNodeInfo hit = locate(root, pkg, match);
                if (hit != null) return hit;
                if (revealInPanel && APP.equals(pkg) && scrolls < 3) {
                    panel = locate(root, APP, n -> n.isScrollable() &&
                            "android.widget.ScrollView".equals(value(n.getClassName())));
                }
            }
            if (panel != null && panel.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
                scrolls++;
                SystemClock.sleep(400);
            }
            SystemClock.sleep(230);
        } while (SystemClock.elapsedRealtime() < deadline);
        throw new AssertionError("Control unavailable");
    }

    private void click(String text) {
        AccessibilityNodeInfo n = await(text, APP, a -> a.isEnabled() && a.isClickable() &&
                (text.equals(value(a.getText())) || value(a.getContentDescription()).contains(text)));
        if (!n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) throw new AssertionError("Click refused");
        SystemClock.sleep(650);
    }

    private void setOpinion(String thought) {
        AccessibilityNodeInfo input = await("opinion", APP, a -> a.isEditable() &&
                (value(a.getHintText()) + value(a.getText())).contains("用中文写下观点"),
                MainActivity.readingMarker(mode) != null);
        Bundle text = new Bundle();
        text.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, thought);
        if (!input.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, text))
            throw new AssertionError("Opinion entry failed");
    }

    private void scroll(int direction) {
        AccessibilityNodeInfo panel = await("scroll editor", APP, n ->
                "android.widget.ScrollView".equals(value(n.getClassName())));
        if (panel.isScrollable()) panel.performAction(direction);
        SystemClock.sleep(550);
    }

    private void assertDraft(MainActivity screen, String expected) {
        String[] actual = {null};
        runOnMainSync(() -> actual[0] = ((EditText)screen.findViewById(R.id.reply_text)).getText().toString());
        if (!actual[0].equals(expected)) throw new AssertionError("Fixture draft did not match expectation");
    }

    private void waitUntilResumed(MainActivity screen, boolean expected) {
        long deadline = SystemClock.elapsedRealtime() + 8000;
        while (screen.resumed != expected) {
            if (SystemClock.elapsedRealtime() > deadline) throw new AssertionError("Activity switch timed out");
            SystemClock.sleep(100);
        }
        SystemClock.sleep(900);
    }

    private void leaveAndReturn(MainActivity screen) {
        phase = "switch away from pending reply";
        // Use the Settings landing page only. Never inspect labels or modify settings.
        runOnMainSync(() -> screen.startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS)));
        waitUntilResumed(screen, false);
        phase = "return to original reply";
        if (!ui.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK))
            throw new AssertionError("Could not navigate back");
        waitUntilResumed(screen, true);
        await("pending revoked on app change", APP, a -> value(a.getContentDescription()).contains("点开回复"));
    }

    private void readAndGenerate(MainActivity screen, String marker) {
        await("host exposes source post", HOST, a ->
                (value(a.getText()) + value(a.getContentDescription())).contains(marker));
        SystemClock.sleep(700);
        click("点开回复");
        if (mode.equals("series")) {
            click("连读同作者");
        } else {
            AccessibilityNodeInfo candidate = await("source in editor", APP, a ->
                    value(a.getText()).contains(marker) && (!mode.equals("crowded") || a.isClickable()));
            // A single certain post is already selected. Never tap the editable preview.
            if (mode.equals("crowded") || "android.widget.Button".equals(value(candidate.getClassName()))) {
                if (!candidate.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    throw new AssertionError("Could not select the source post");
                SystemClock.sleep(500);
            }
        }
        setOpinion("验证原帖 " + mode);
        click("生成 3 条");
        // The offline model verifies the exact selected material before returning a response.
        await("source verified by offline model", APP, a -> RESPONSE.equals(value(a.getText())));
        assertDraft(screen, "");
    }

    private AccessibilityNodeInfo postSummary() {
        return await("chosen post", APP, a -> value(a.getText()).contains(POST)
                && value(a.getText()).contains("@sample"));
    }

    private void dragSummary(int distanceDp) {
        Rect source = new Rect();
        postSummary().getBoundsInScreen(source);
        if (source.isEmpty()) throw new AssertionError("Missing post bounds");
        float density = getTargetContext().getResources().getDisplayMetrics().density;
        // For the tiny drag, use the card padding so even a tap cannot toggle editing.
        float x = distanceDp <= 10 ? source.left - 4 * density : source.exactCenterX();
        float y = source.exactCenterY();
        phase = "touchscreen drag " + distanceDp + "dp";
        long down = SystemClock.uptimeMillis();
        for (int i = 0; i <= 10; i++) {
            long delay = down + 20L * i - SystemClock.uptimeMillis();
            if (delay > 0) SystemClock.sleep(delay);
            int action = i == 0 ? MotionEvent.ACTION_DOWN :
                    i == 10 ? MotionEvent.ACTION_UP : MotionEvent.ACTION_MOVE;
            MotionEvent e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
                    x, y + density * distanceDp * i / 10f, 0);
            try {
                e.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                if (!ui.injectInputEvent(e, true)) throw new AssertionError("Touch refused");
            } finally {
                e.recycle();
            }
        }
        SystemClock.sleep(650);
    }

    private void verifySwipe(MainActivity screen) {
        String opinion = "Keep this thought";
        setOpinion(opinion);
        await("entered opinion", APP, a -> a.isEditable() && opinion.equals(value(a.getText())));
        SystemClock.sleep(650); // Let the keyboard finish resizing the overlay.
        scroll(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
        dragSummary(10);
        postSummary(); // A small movement must leave the panel open.
        dragSummary(120);
        await("cat restored by swipe", APP, a -> value(a.getContentDescription()).contains("点开回复"));
        assertDraft(screen, "");
        click("点开回复");
        postSummary();
        await("opinion preserved", APP, a -> a.isEditable() && opinion.equals(value(a.getText())), true);
        assertDraft(screen, "");
    }

    private void exercise() {
        // A settings write does not mean Android has bound the service. Require
        // the app's own onServiceConnected status before touching the cat.
        await("accessibility service connected", APP,
                a -> value(a.getText()).contains("已连接 · 点猫自动读帖"));
        click("开启悬浮球");
        phase = "start test host";
        boolean revoked = mode.equals("cancel") || mode.equals("switch");
        boolean pending = mode.equals("pending") || revoked;
        boolean writes = mode.equals("empty") || mode.equals("pending") || mode.equals("blank") || mode.equals("multiline");
        String marker = MainActivity.readingMarker(mode);
        Intent host = new Intent(getTargetContext(), MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra("mode", marker != null ? mode : pending ? "pending" : mode.equals("occupied") ? "occupied" : "empty");
        MainActivity screen = (MainActivity) startActivitySync(host);
        if (marker != null) {
            readAndGenerate(screen, marker);
            return;
        }
        if (pending) await("host post", HOST, a -> POST.equals(value(a.getText())));
        else await("host reply field", HOST, a -> a.isFocused() &&
                (HOST + ":id/reply_text").equals(a.getViewIdResourceName()));
        SystemClock.sleep(700);
        click("点开回复");
        postSummary();
        if (mode.equals("swipe")) {
            verifySwipe(screen);
            return;
        }
        if (mode.equals("blank")) {
            click("生成 3 条");
            await("empty submission refused", APP, a -> value(a.getText()).contains("先输入你的观点"));
            assertDraft(screen, "");
        }
        setOpinion("Too expensive");
        click("生成 3 条");
        AccessibilityNodeInfo candidate = await("synthetic answer", APP, a -> RESPONSE.equals(value(a.getText())));
        // Changes here happen after the preview appeared, before the user chooses Fill.
        switch (mode) {
            case "wrong": runOnMainSync(screen::changeRecipient); break;
            case "newpost": runOnMainSync(screen::changePost); break;
            case "late": runOnMainSync(screen::enterDraft); break;
            case "search": runOnMainSync(screen::switchToSearch); break;
            case "password": runOnMainSync(screen::switchToPassword); break;
            case "multiple": runOnMainSync(screen::addEditor); break;
            case "multiline":
                Bundle edited = new Bundle();
                edited.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, MULTILINE);
                if (!candidate.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, edited))
                    throw new AssertionError("Reply editing failed");
                await("edited reply", APP, a -> MULTILINE.equals(value(a.getText())));
                break;
            case "stale":
                scroll(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
                setOpinion("On second thought, this is fair.");
                await("thought edited", APP, a -> value(a.getText()).contains("On second thought"));
                scroll(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
                break;
        }
        SystemClock.sleep(450);
        click("填入 X");
        if (pending) {
            AccessibilityNodeInfo badge = await("pending badge", APP,
                    a -> value(a.getContentDescription()).contains("确认填入 X 草稿"));
            if (mode.equals("cancel")) {
                if (!badge.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK))
                    throw new AssertionError("Pending long press refused");
                await("badge cancelled", APP, a -> value(a.getContentDescription()).contains("点开回复"));
            }
            if (mode.equals("switch")) leaveAndReturn(screen);
            runOnMainSync(screen::showReply);
            await("new reply field", HOST, a -> a.isFocused() &&
                    (HOST + ":id/reply_text").equals(a.getViewIdResourceName()));
            SystemClock.sleep(400);
            assertDraft(screen, "");
            if (revoked) {
                click("点开回复");
                await("draft still available", APP, a -> "填入 X".equals(value(a.getText())));
                click("收起");
            } else click("确认填入 X 草稿");
        } else if (!writes) {
            // Verify the real input before testing the wording, even if a window
            // transition led to a different diagnostic than expected.
            phase = "check protected draft before checking refusal";
            SystemClock.sleep(650);
            assertDraft(screen, mode.equals("occupied") ? "Original draft" :
                    mode.equals("late") ? "Still typing" : "");
            System.out.println("Protected input unchanged in " + mode);
            String reason;
            switch (mode) {
                case "occupied": case "late": reason = "回复框里已有内容"; break;
                case "stale": reason = "旧结果只可复制"; break;
                case "multiple": case "password": case "search": reason = "当前不是唯一可写"; break;
                default: reason = "原帖或回复对象未匹配";
            }
            await("refusal", APP, a -> value(a.getText()).contains(reason));
            click("收起");
        }
        // Verify the host EditText itself, not just a preview in the overlay.
        phase = "verify final draft";
        String expected = mode.equals("multiline") ? MULTILINE : writes ? RESPONSE :
                mode.equals("occupied") ? "Original draft" :
                mode.equals("late") ? "Still typing" : "";
        if (writes) {
            // The test host may still be waiting on a binder callback on a cold emulator.
            // Wait on the actual field, never click Fill a second time.
            long started = SystemClock.elapsedRealtime();
            String[] value = {""};
            while (true) {
                runOnMainSync(() -> value[0] = ((EditText)screen.findViewById(R.id.reply_text)).getText().toString());
                if (!value[0].isEmpty()) break;
                if (SystemClock.elapsedRealtime() - started >= 12000) {
                    labels.clear();
                    for (AccessibilityWindowInfo win : ui.getWindows()) {
                        AccessibilityNodeInfo root = win.getRoot();
                        if (root != null && APP.equals(value(root.getPackageName()))) locate(root, APP, a -> false);
                    }
                    throw new AssertionError("Host still empty after 12s");
                }
                SystemClock.sleep(120);
            }
            System.out.println("Host populated after " + (SystemClock.elapsedRealtime() - started) + " ms observation");
        }
        assertDraft(screen, expected);
        // Preserve the original stability check as a second independent assertion.
        SystemClock.sleep(1700);
        assertDraft(screen, expected);
        if (mode.equals("multiple")) {
            boolean[] untouched = {false};
            runOnMainSync(() -> untouched[0] = screen.secondFieldEmpty());
            if (!untouched[0]) throw new AssertionError("Secondary editor was modified");
        }
        if (writes) await("visible inserted reply", HOST, a ->
                (HOST + ":id/reply_text").equals(a.getViewIdResourceName()) && expected.equals(value(a.getText())));
    }
}
