package dev.meowback.fixture;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Synthetic, offline UI for the isolated accessibility tests. There is no send action. */
public final class MainActivity extends Activity {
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

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        String mode = getIntent().getStringExtra("mode");
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(56), dp(20), dp(12));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setId(R.id.tweet_row);
        row.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        label(row, "@sample");
        post = label(row, "The price went up again.");
        root.addView(row, -1, -2);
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
        if ("pending".equals(mode)) {
            recipient.setVisibility(View.GONE);
            reply.setVisibility(View.GONE);
        } else showReply();
    }
}
