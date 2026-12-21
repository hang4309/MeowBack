# MeowBack · 喵击

[简体中文](README.zh-CN.md) · [Test record / 验收记录](STATUS.md) · [MITNC-1.0](LICENSE)

**[Download the signed Android preview](https://github.com/hang4309/MeowBack/releases/download/v1.0.0-preview.1/MeowBack-1.0.0.apk)** · Android 11+ · [Release notes and SHA-256](https://github.com/hang4309/MeowBack/releases/tag/v1.0.0-preview.1)

Write in Chinese without leaving the post you're replying to. MeowBack is a native Android floating editor for X. It turns your own words into three English drafts with Chinese back-translations. Pick a draft, edit it, then post it yourself.

> **Post**  “We cut the quota in half to give you more flexibility.”<br>
> **Your take**  额度砍了一半，管这叫给我更多自由？<br>
> **One possible reply**  “Half the quota. Twice the freedom?”

This example is built in for offline practice. Live suggestions depend on the selected model. The app UI is in Simplified Chinese. This is an independent project.

## Try it in a minute

1. Install a signed APK on Android 11 or newer. Open **喵击 → 直接试用 → 离线样例** to edit or copy the sample. No account, network or overlay permission is needed for this step.
2. Choose **one** connection below. The bottom of the editor shows the route, receiving host and whether an image is attached.
3. Select **手动输入** and paste a post, or share plain text or a screenshot from Android. X may share only a URL. In that case, paste the text or share an image. MeowBack never fetches the link.
4. Type or dictate your opinion with your keyboard. Choose a tone, then tap **生成 3 条**. Compare a faithful version, an idiomatic rewrite and a short alternative. If the model asks a question, clarify your opinion before generating again.
5. Edit an English draft directly. Use **刷新回译** to update its meaning, or request a shorter, sharper or more conversational rewrite. Each new model request may consume usage. Copy the result and review it in X.

## Connect a model

| Route | Setup | Usage |
| --- | --- | --- |
| ChatGPT | Tap **Continue with ChatGPT**, review the permissions in your system browser and return to MeowBack. Select a model from the account catalog. Tick **同时用于图片** for a suitable vision model. | Uses [authorized plan usage](https://developers.openai.com/siwc/token-sharing-open-source) or eligible credits under the account's rules. Access and models vary. The app cannot prioritize credits. |
| Your own key | **API 连接 → 添加连接**. Choose Responses or Chat Completions. Supply an HTTPS base such as https://api.openai.com/v1, a model ID and a key for that provider. Confirm the destination before saving. | Billed separately by your provider. **试一句** makes a live, potentially billable test request. The model picker is optional. |

ChatGPT authorization runs in the system browser. Allow a return to the app's temporary loopback listener on 127.0.0.1. Return to MeowBack manually after the browser acknowledges the callback. If a request times out, start a new login. Open **账号与模型** to switch accounts, sign out or remove a registration. Access can also be managed in ChatGPT settings. The client only sends ChatGPT inference credentials to the public OpenAI API. It never retries a failed ChatGPT generation on your API account.

For a custom service, supply the root path without the final endpoint. If the server rejects Schema, streaming or sampling options, edit the connection and retry explicitly. You can use separate text and image connections. The app has no built-in key or relay server.

## Optional controls

- **悬浮球** opens the system overlay permission. Return and tap **开启悬浮球**. Drag the cat to either edge. Tap to write, drag the panel header to move it or use **缩放**. Long-press the cat to pause, clear the draft, open settings or stop. The notification can resume or stop the service.
- **识屏与回填** uses Android Accessibility only with your consent. The reader checks visible X content in `com.twitter.android` on demand. Select a post when there are several. Tap **新一条** before changing posts. A visible fragment can lack context.
- **填入** requires a verified, single, focused empty reply box and matching post. If the checks fail before writing, the English draft goes to the clipboard. If verification after writing fails, inspect the box before pasting. **暂存待填** allows 60 seconds to open the reply box and confirm. Nothing is sent automatically.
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
