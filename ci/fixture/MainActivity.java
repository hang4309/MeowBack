package dev.meowback.fixture;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Synthetic, offline UI for the isolated accessibility tests. There is no send action. */
public final class MainActivity extends Activity {
    static String readingMarker(String mode) {
        switch (mode) {
            case "rich": return "A joke for";
            case "crowded": return "Pick the mint plan";
            case "lengthy": return "Long post begins.";
            case "series": return "Part 3: ship it.";
            default: return null;
        }
    }

    private TextView post;
    private TextView recipient;
    private EditText reply;
    private EditText other;
    volatile boolean resumed;

    @Override protected void onResume() { super.onResume(); resumed = true; }
    @Override protected void onPause() { resumed = false; super.onPause(); }

    void addEditor() {
        other = new EditText(this);
        other.setHint("Post your reply");
        other.setShowSoftInputOnFocus(false);
        ((LinearLayout)reply.getParent()).addView(other, -1, -2);
        reply.requestFocus();
    }

    boolean secondFieldEmpty() { return other != null && other.length() == 0; }

    void switchToPassword() {
        reply.setInputType(android.text.InputType.TYPE_CLASS_TEXT |
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
    }

    void changeRecipient() { recipient.setText("Replying to @another"); }

    void changePost() { post.setText("A different post from the same account."); }
    void enterDraft() { reply.setText("Still typing"); }
    void switchToSearch() { reply.setHint("Search"); }

    void showReply() {
        recipient.setVisibility(View.VISIBLE);
        reply.setVisibility(View.VISIBLE);
        reply.requestFocus();
    }

    private int dp(int n) {
        return Math.round(n * getResources().getDisplayMetrics().density);
    }

    private TextView label(LinearLayout parent, String value) {
        TextView label = new TextView(this);
        label.setTextSize(18);
        label.setText(value);
        label.setPadding(0, dp(6), 0, dp(6));
        parent.addView(label, -1, -2);
        return label;
    }

    private LinearLayout postRow(LinearLayout parent, String handle) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setId(R.id.tweet_row);
        row.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        label(row, handle);
        parent.addView(row, -1, -2);
        return row;
    }

    private TextView body(LinearLayout root, String handle, String text) {
        TextView view = label(postRow(root, handle), text);
        view.setId(R.id.tweet_text);
        return view;
    }

    private void readingRows(LinearLayout root, String mode) {
        switch (mode) {
            case "rich":
                // Only fragments are exposed by the children. The body itself is authoritative.
                LinearLayout rich = new LinearLayout(this);
                rich.setOrientation(LinearLayout.VERTICAL);
                rich.setId(R.id.tweet_text);
                rich.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
                rich.setContentDescription("A joke for @bravo 👩🏽‍💻 😹😹 #Cats 𝕏");
                label(rich, "@bravo").setClickable(true);
                label(rich, "#Cats").setClickable(true);
                postRow(root, "@sample").addView(rich, -1, -2);
                break;
            case "crowded":
                body(root, "@neighbor", "I prefer the coral plan.");
                body(root, "@sample", "Pick the mint plan.");
                body(root, "@other", "The blue one is best.");
                break;
            case "lengthy":
                StringBuilder text = new StringBuilder("Long post begins. ");
                for (int i = 0; i < 350; i++) text.append("The quick fox jumped. ");
                text.append("Do not lose this ending 😹");
                // One compact view exposes the complete underlying text through accessibility.
                body(root, "@sample", text.toString()).setMaxLines(3);
                break;
            case "series":
                body(root, "@sample", "Part 1: build it.");
                body(root, "@sample", "Part 2: test it.");
                body(root, "@sample", "Part 3: ship it.");
                break;
            default: throw new IllegalArgumentException(mode);
        }
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        String mode = getIntent().getStringExtra("mode");
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(56), dp(20), dp(12));
        boolean reading = readingMarker(mode) != null;
        if (reading) readingRows(root, mode);
        else post = label(postRow(root, "@sample"), "The price went up again.");
        recipient = label(root, "wrong".equals(mode) ? "Replying to @another" : "Replying to @sample");
        reply = new EditText(this);
        reply.setId(R.id.reply_text);
        reply.setHint("Post your reply");
        reply.setShowSoftInputOnFocus(false);
        reply.setFocusableInTouchMode(true);
        reply.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        if ("occupied".equals(mode)) reply.setText("Original draft");
        root.addView(reply, -1, -2);
        setContentView(root);
        if ("pending".equals(mode) || reading) {
            recipient.setVisibility(View.GONE);
            reply.setVisibility(View.GONE);
        } else showReply();
    }
}
