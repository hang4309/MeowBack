package dev.meowback.fixture;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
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
        phase = step;
        long deadline = SystemClock.elapsedRealtime() + 12500;
        do {
            labels.clear();
            for (AccessibilityWindowInfo w : ui.getWindows()) {
                AccessibilityNodeInfo root = w.getRoot();
                if (root == null || !pkg.equals(value(root.getPackageName()))) continue;
                AccessibilityNodeInfo hit = locate(root, pkg, match);
                if (hit != null) return hit;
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
                (value(a.getHintText()) + value(a.getText())).contains("用中文写下观点"));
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

    private void exercise() {
        click("开启悬浮球");
        phase = "start test host";
        boolean pending = mode.equals("pending") || mode.equals("cancel");
        boolean writes = mode.equals("empty") || mode.equals("pending") || mode.equals("blank");
        Intent host = new Intent(getTargetContext(), MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra("mode", pending ? "pending" : mode.equals("occupied") ? "occupied" : "empty");
        MainActivity screen = (MainActivity) startActivitySync(host);
        if (pending) await("host post", HOST, a -> POST.equals(value(a.getText())));
        else await("host reply field", HOST, a -> a.isFocused() &&
                (HOST + ":id/reply_text").equals(a.getViewIdResourceName()));
        SystemClock.sleep(700);
        click("点开回复");
        await("chosen post", APP, a -> value(a.getText()).contains(POST)
                && value(a.getText()).contains("@sample"));
        if (mode.equals("blank")) {
            click("生成 3 条");
            await("empty submission refused", APP, a -> value(a.getText()).contains("先输入你的观点"));
            assertDraft(screen, "");
        }
        setOpinion("Too expensive");
        click("生成 3 条");
        await("synthetic answer", APP, a -> RESPONSE.equals(value(a.getText())));
        // Changes here happen after the preview appeared, before the user chooses Fill.
        switch (mode) {
            case "wrong": runOnMainSync(screen::changeRecipient); break;
            case "newpost": runOnMainSync(screen::changePost); break;
            case "late": runOnMainSync(screen::enterDraft); break;
            case "search": runOnMainSync(screen::switchToSearch); break;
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
            runOnMainSync(screen::showReply);
            await("new reply field", HOST, a -> a.isFocused() &&
                    (HOST + ":id/reply_text").equals(a.getViewIdResourceName()));
            SystemClock.sleep(400);
            assertDraft(screen, "");
            if (mode.equals("cancel")) {
                click("点开回复");
                await("draft still available", APP, a -> "填入 X".equals(value(a.getText())));
                click("收起");
            } else click("确认填入 X 草稿");
        } else if (!writes) {
            String reason;
            switch (mode) {
                case "occupied": case "late": reason = "回复框里已有内容"; break;
                case "stale": reason = "旧结果只可复制"; break;
                case "search": reason = "当前不是唯一可写"; break;
                default: reason = "原帖或回复对象未匹配";
            }
            await("refusal", APP, a -> value(a.getText()).contains(reason));
            click("收起");
        }
        // Verify the host EditText itself, not just a preview in the overlay.
        phase = "verify final draft";
        SystemClock.sleep(1700);
        String expected = writes ? RESPONSE : mode.equals("occupied") ? "Original draft" :
                mode.equals("late") ? "Still typing" : "";
        assertDraft(screen, expected);
        if (writes) await("visible inserted reply", HOST, a ->
                (HOST + ":id/reply_text").equals(a.getViewIdResourceName()) && RESPONSE.equals(value(a.getText())));
    }
}
