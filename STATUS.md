# Verification · 验收记录

**1.0.0 preview · 2026-12-21**
Kotlin 2.1.21 · JDK 21 · Gradle 8.13 · AGP 8.11.1 · minSdk 30 · targetSdk 36.

## Build and checks · 构建与检查

- Gradle tasks `:app:testDebugUnitTest`, `:app:assembleDebug`, `:app:assembleRelease` and `:app:lintDebug` passed on Linux. Exit code 0. Lint reported 0 errors and 25 warnings, including localization, accessibility and dependency checks.
- Linux 构建、单元测试和静态检查成功，退出码为 0。Lint 有 25 项警告、0 个错误，警告涉及本地化、无障碍提示和依赖版本等。
- **31/31** checks passed, including four Robolectric API 36 checks for settings, link sharing, sample editing and floating editor lifecycle. The other checks cover mock HTTP, OAuth, request state, profile isolation, image limits and synthetic post parsing.
- **31 项全部通过**。其中四项使用 Robolectric 模拟 Android 16，覆盖设置、链接分享、样例编辑，以及点开小猫、收起再恢复草稿、暂停和销毁服务。其余测试使用模拟 HTTP 服务、合成令牌和合成内容。
- ApiTest 7 · ChatAuthTest 5 · EditorStateTest 4 · ImageLimitsTest 3 · ProfileTest 4 · TweetParserTest 4 · UiSmokeTest 4
- APK checks / 安装包校验
  `apksigner verify --verbose --print-certs` · `zipalign -c 4` · `aapt dump badging` · `unzip -t`
  Package / 包名 `dev.meowback.android` · non-debuggable / 调试关闭
  SHA-256 `1627c88590dd1c2924d6053ca06230ff4b0c1e2ab21d0606af0655b41f3f4921`

The signed preview uses a local preview certificate. Its private key is excluded from the project. A self-built APK signed by another certificate cannot replace it in place.
本次个人预览包使用本地预览证书，私钥不在工程里。用其他证书签名时，先卸载原版再安装，届时需重新配置账号。

## Coverage · 覆盖范围

| Phase | Implemented / 已实现 | Remaining checks / 待验 |
| --- | --- | --- |
| M1 | Floating editor, offline sample, drafts, three editable options, copy / 浮窗、样例、草稿、三条可编辑候选与复制 | Real keyboard, rotation, clipboard and notifications / 真机输入法、旋转、剪贴板和通知 |
| M2 | ChatGPT OAuth and account model catalog, API profiles, two protocols, streaming, cancellation, estimates / 套餐登录、账号模型、双协议、流、取消和估算 | Real sign-in and provider requests / 真实授权与计费调用 |
| M3 | X-only reader, target picker, conservative fill, text sharing / X 识屏、选帖、谨慎回填、文字分享 | Real X node layout and draft verification / 真实 X 节点和回填验证 |
| M4 | Single-frame capture, image sharing, cropping, masking, attachment preview, lock cleanup / 单帧截图、分享、裁剪、遮挡、预览、熄屏清理 | Real screenshot grants and vendor background behavior / 真实截图授权与厂商后台管理 |

## Signed preview on emulators · 签名预览包安装实测

[GitHub Actions · API 30, 34, 36](https://github.com/hang4309/MeowBack/actions/runs/50697833103) · [Signed APK and checksum / 安装包与校验文件](https://github.com/hang4309/MeowBack/releases/tag/v1.0.0-preview.1)

The workspace emulator ran out of memory during startup. Three clean GitHub-hosted x86_64 emulators subsequently downloaded the actual preview APK above, verified its SHA-256 and signature, installed it with ADB and launched it. All three passed the checks in [ci/preview.py](ci/preview.py).

本地模拟器启动时内存不足。随后使用 GitHub 托管的三台全新 x86_64 模拟器，从发布页下载同一份签名 APK，核对 SHA-256 和签名，安装后逐项检查。测试使用系统默认输入法，未测试中文听写。

| Android | Install and launch / 安装启动 | Offline sample / 样例 | Shared text / 分享文字 | Overlay service and window / 悬浮服务及窗口 |
| --- | --- | --- | --- | --- |
| 11 · API 30 | Pass | Pass | Pass | Pass |
| 14 · API 34 | Pass | Pass | Pass | Pass |
| 16 · API 36 | Pass | Pass | Pass | Pass |

The test checked that the ChatGPT button was visible, opened the fixed sample, verified an English draft and imported synthetic text through Android sharing. It granted the overlay and applicable notification permissions on the emulator, tapped the start button and checked the foreground service and overlay window. It did not sign in, call a paid model, use X or test an actual phone.

测试确认登录按钮可见、样例能打开并显示英文草稿、分享文字进入编辑器。模拟器预先授予悬浮窗和适用的通知权限，再点击开启按钮并查询系统服务与窗口。没有使用真实账号或付费模型。实体手机、厂商权限引导、X 识屏、截图与回填仍待验证。首次使用请先核对草稿。

## Reproduction checklist · 设备复测清单

Use synthetic text and a test account. Never tap Send during verification. Record Android, device, keyboard, X version, model and outcome for each row.
请用合成内容和测试账号，只检查草稿，不点发送。记录设备、系统、输入法、X 版本、模型与实际结果。

| ID | Check / 操作 | Expected / 预期 |
| --- | --- | --- |
| 01 | Refuse optional permissions / 拒绝可选权限 | Manual and share still open / 手动与分享可用 |
| 02 | Drag, rotate, open IME, minimize / 拖动、旋转、键盘、收起 | Retain draft and allow scrolling / 草稿留存，底层可滚动 |
| 03 | Dictate and edit / 听写后改字 | Only explicit generation submits / 仅点击生成才提交 |
| 04 | Change endpoint, simulate 302 / 改端点、模拟跳转 | No key reuse or redirect / 不复用密钥、不跟随 |
| 05 | Two protocols with JSON and split SSE / 双协议含拆包 | Three options, usage once / 三条且只计一次 |
| 06 | Truncate output, duplicate a draft / 截断、重复 | Reject without resending / 拒绝且不重发 |
| 07 | Double tap then edit / 连点再修改 | Discard old completion / 拦截迟到结果 |
| 08 | Simulate HTTP errors and timeout / 模拟状态码与超时 | Safe explanation, input retained / 中文提示，保留输入 |
| 09 | Three visible posts with quote / 三条含引用 | Only chosen context leaves / 仅发送所选材料 |
| 10 | Search, DM, wrong recipient, existing text / 搜索、私信、错人、已有草稿 | Never overwrite / 不覆盖 |
| 11 | Matching empty reply / 匹配空回复 | Verify fill or copy, never post / 核验填入或复制，不发送 |
| 12 | Stage, switch app or wait 60 s / 暂存后换应用或超时 | No pending action / 撤销待填 |
| 13 | Share URL or inaccessible image / 分享链接、失效图片 | Explain and permit manual entry / 提示并可手动输入 |
| 14 | Select, mask, cancel then repeat / 圈图涂黑、取消再试 | No upload before generation / 生成前不上传 |
| 15 | Revoke permission during use / 使用时撤权 | Fail safely, share remains / 安全降级，可分享 |
| 16 | Restart, inspect private storage / 重启核对存储 | No plaintext secrets or restored drafts / 无明文密钥，不恢复草稿 |
| 17 | Missing usage, model-list 404 / 无用量或列表 | Unknown cost. Manual API ID works / 费用未知，API 可手填 |
| 18 | Pause, resume, stop, screen off / 暂停恢复、停止与熄屏 | No leftover window or session / 无残留 |
| 19 | Change target then rewrite / 换帖后改写 | Only current context / 只带本帖 |
| 20 | Large font, night mode, split screen / 大字、深色、分屏 | Reachable controls and cancellation / 操作与取消可达 |

For a quality check, compare ten synthetic posts with a manual chat workflow. Include sarcasm, a visual joke, quote attribution, uncertainty, small numerical changes, frustration, genuine praise, untrusted instructions, ambiguous references and a standalone thought. Record median time to draft, app switches, mis-selections and rewrites. Do not report a quality score without live results.

语言回归可用反讽、梗图、引用对象、不确定语气、数字变化、抱怨、真夸、恶意指令、指代不清和独立表达各一例。与手动切到聊天应用对比，记录写入草稿的中位时间、切换次数、误选和重写次数。未对真实模型评分。
