# MeowBack 1.1 · 喵击联动

[简体中文](README.zh-CN.md) · [Test record / 验收记录](STATUS.md) · [MITNC-1.0](LICENSE)

Android 11+ · **[MeowBack-1.1.3-APK.zip](https://github.com/hang4309/MeowBack/raw/refs/heads/downloads/MeowBack-1.1.3-APK.zip)** · [Integration checks and limitations](STATUS.md)

Extract the ZIP and open the APK on your Android device. Use the 1.1.3 link above for the linked editor. The 1.0 preview on Releases uses a separate package.

Write in Chinese without leaving the post you're replying to. MeowBack is a native Android floating editor for X. It turns your own words into three English drafts with Chinese back-translations. Pick a draft, edit it, then post it yourself.

> **Post**  “We cut the quota in half to give you more flexibility.”<br>
> **Your take**  额度砍了一半，管这叫给我更多自由？<br>
> **One possible reply**  “Half the quota. Twice the freedom?”

This example is built in for offline practice. Live suggestions depend on the selected model. The app UI is in Simplified Chinese. This is an independent project.

## Reply inside X

**First run** — 1.1 uses a separate package, `dev.meowback.android.linked`, so you can keep 1.0 installed. Stop the old bubble. In **喵击联动**, connect your model, allow the overlay and tap **开启悬浮球**. Tap **管理 X 联动权限** and enable **喵击联动 · X 读帖与填入** in Android Accessibility settings.

1. Open an empty reply composer in X with the original post and recipient visible.
2. Tap the floating cat. One clear post is selected automatically. Choose the intended post if there are several.
3. Type or dictate your thoughts in Chinese inside the overlay. Tap **生成 3 条**.
4. Tap **填入 X** under your favorite English draft. Check the text in X and send it yourself. You do not have to write a draft in X first, capture a screenshot or use the clipboard.

If you chose your reply before opening the composer and MeowBack can still identify the post, the cat changes to a green arrow. Open the matching empty reply box and tap the arrow within 60 seconds. Long-press to cancel. The app will explain why it stopped if the post, recipient or empty editor cannot be verified. Accessibility information varies by X version.

**Translate a selection** — In editors supporting Android text processing, select Chinese text and choose **喵击 · 翻译** in the text menu. Generate alternatives and tap **替换选中内容** to replace just the selection. No overlay or Accessibility permission is needed. Cancel to leave the text alone. Read-only selections become post context. Apps with custom text menus may omit this action.

**Try offline** — Use **直接试用 → 离线样例** to edit the built-in example. Manual entry and Android sharing are still available. Shared links are never fetched automatically.

## Connect a model

| Route | Setup | Usage |
| --- | --- | --- |
| ChatGPT | Tap **Continue with ChatGPT**, review the permissions in your system browser and return to MeowBack. Select a model from the account catalog. Tick **同时用于图片** for a suitable vision model. | Uses [authorized plan usage](https://developers.openai.com/siwc/token-sharing-open-source) or eligible credits under the account's rules. Access and models vary. The app cannot prioritize credits. |
| Your own key | **API 连接 → 添加连接**. Choose Responses or Chat Completions. Supply an HTTPS base such as https://api.openai.com/v1, a model ID and a key for that provider. Confirm the destination before saving. | Billed separately by your provider. **试一句** makes a live, potentially billable test request. The model picker is optional. |

ChatGPT authorization runs in the system browser. Allow a return to the app's temporary loopback listener on 127.0.0.1. Return to MeowBack manually after the browser acknowledges the callback. If a request times out, start a new login. Open **账号与模型** to switch accounts, sign out or remove a registration. Access can also be managed in ChatGPT settings. The client only sends ChatGPT inference credentials to the public OpenAI API. It never retries a failed ChatGPT generation on your API account.

For a custom service, supply the root path without the final endpoint. If the server rejects Schema, streaming or sampling options, edit the connection and retry explicitly. You can use separate text and image connections. The app has no built-in key or relay server.

## Optional controls

- **悬浮球** opens the system overlay permission. Return and tap **开启悬浮球**. Drag the cat to either edge. Tap to write, drag the panel header to move it or use **缩放**. Long-press the cat to pause, clear the draft, open settings or stop. The notification can resume or stop the service.
- **换帖** re-reads the current visible post in X. Before you type, reopening follows the screen. Once you write something, the post stays pinned until you choose to switch. **新一条** asks before discarding the session. **清空** asks before clearing just your opinion. Tap **保留** to cancel either action.
- **填入 X** requires a single visible, focused, empty and writable reply box in `com.twitter.android` with a matching post and recipient. Existing reply text is excluded from model input. If an attempted write cannot be verified, check the field yourself. The app never automatically repeats the write or silently copies the draft. Editing the Chinese input requires a fresh generation. You can edit an English draft, including line breaks, before filling it.
- **圈图** requests a single X frame. Drag to select, preview, drag again to black out sensitive areas, then tap **使用选区**. Only the selected image is attached on generation. If capture is blocked, share a permitted image or use text. Shared image input is limited to 12 MiB. Output is re-encoded to at most 1600 pixels on the longer edge and 3 MiB.

## Privacy and limitations

The opinions, selected context, optional cropped image, style and requested revision are sent to the selected provider when you ask for generation. Provider retention policies apply. Signing in, refreshing tokens and loading model lists also contact the relevant service. See [OpenAI's plan API limitations](https://developers.openai.com/siwc/token-sharing-open-source/preview-limitations).

Drafts live in memory and clear on screen-off, process death or ten minutes of editor inactivity. Copies leave the app and follow Android clipboard rules. Keyboard dictation is handled by your keyboard. Saved preferences, personal styles, encrypted credentials and aggregate usage persist locally. Costs are estimates for successful requests with reported usage and configured prices. They do not track your remaining subscription allowance. Use a scoped key on a trusted device.

Stop the ball in the app and revoke overlay and Accessibility access in Android settings at any time. On some devices, system policy can disable these features. Manual input and sharing stay available. Do not rely on direct insertion until you have tested it with your X version.

## Build from source

Use JDK 21, Android SDK Platform 36 and Build Tools 35.0.0 with the included Gradle 8.13 Wrapper. Set ANDROID_HOME or provide sdk.dir in local.properties.

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

On Windows, use `.\gradlew.bat` in PowerShell. The debug build is signed locally. Run `./gradlew :app:assembleRelease` and use your own Android signing key for distribution. Keep the key private and reuse it for updates. A build signed with a different certificate requires uninstalling the previous app, which removes local settings.

The single Kotlin module uses platform Views, WindowManager, Android Keystore, OkHttp and local preferences. Tests use mock HTTP requests and synthetic posts. Review [test coverage](STATUS.md) and [third-party licenses](third_party/README.md) before distributing.

## License

[MIT + NO CLAUDE (MITNC-1.0)](LICENSE) applies to the original work. This is a source-available, MIT-style license with an exclusion for Anthropic and the parties defined in section 2. Redistributors must preserve the exclusion. The SPDX custom identifier is `LicenseRef-MITNC-1.0`. See the [upstream license](https://github.com/the-shop/mitnc) and [third-party notices](third_party/README.md).
