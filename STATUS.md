# Verification · 验收记录

## 1.2.0 · 2026-12-21

[MeowBack-1.2.0-APK.zip](https://github.com/hang4309/MeowBack/raw/refs/heads/downloads/MeowBack-1.2.0-APK.zip) · [Android build](https://github.com/hang4309/MeowBack/actions/runs/50737569480) · [Android 16 cross-app tests](https://github.com/hang4309/MeowBack/actions/runs/50737569437) · [Signed APK](https://github.com/hang4309/MeowBack/actions/runs/50737911680)

| Check / 检查 | Result / 结果 | Scope / 范围 |
| --- | --- | --- |
| JVM + Robolectric | 105/105 | Post parsing, source switching, context limits, images, gestures and API mocks / 读帖、换帖、上文限制、图片、手势和模拟接口 |
| Android 16 · Reading / 读帖 | 5/5 | Linked spans and Unicode, a crowded feed, 7,700+ UTF-16 units, one author's series and swipe down / 链接和表情、多人同屏、长文、同作者连发和下滑收起 |
| Android 16 · Drafts / 草稿 | 9/9 | Empty, occupied, deferred, blank, late edit, cancel, multiline and changed posts / 空框、已有草稿、延迟确认、空观点、临时输入、取消、多行和换帖 |
| Android 16 · Protection / 防误填 | 9/9 | Wrong recipient, search, same-author switch, stale reply, leaving the app, multiple fields, password and control / 错对象、搜索、同作者换帖、旧回复、切应用、多输入框、密码及对照 |
| Signed APK / 签名包 | 3/3 | Android 11 and 14 clean install, Android 16 upgrade from 1.1.3 / 安卓 11、14 全新安装，安卓 16 从 1.1.3 覆盖升级 |

**Local build** — All 105 tests ran. Android Lint reported zero errors and 21 warnings covering localization, tooling, touch accessibility and other checks. APK signature verification, alignment checks and ZIP integrity checks passed. The certificate matches the published 1.1.3 APK.

**本地构建**　105 项测试均已执行。Android Lint 报告 0 个错误和 21 条警告，包括本地化、开发工具、触控无障碍等。APK 签名、对齐、ZIP 完整性检查通过。证书与已发布的 1.1.3 相同。

**What was measured** — The [test driver](ci/fixture/Runner.java) injects a short 10 dp movement, then a 120 dp swipe from the post summary, reopens the cat and checks the exact opinion and source while the host reply stays empty. For the four reading cases the [offline model](ci/prepare-fixture.sh) checks author, body, thread order and absence of unintended attachments before returning draft suggestions. No cross-app case sends a post. The independent signed APK run checks the actual ZIP, launch, login cancellation, offline sample, share, text selection, overlay and permission revocation.

**如何验证**　测试程序先轻划 10 dp，再从原帖预览中央向下划 120 dp，确认悬浮猫重新出现。点开后核对观点框里的测试文字和原帖，同时检查宿主回复框为空。四种读帖测试在生成前逐项核对作者、正文、上文顺序和附件。签名包另行从下载 ZIP 解压安装，检查启动、取消登录、离线样例、分享、选区、悬浮窗和撤销权限。

**Earlier failures** — On the [first run](https://github.com/hang4309/MeowBack/actions/runs/50736762327), the crowded-feed case encountered a disconnected accessibility service before reaching post selection. The driver now waits for the old service to unbind and the app to report a new connection before starting each case. A [unit test](https://github.com/hang4309/MeowBack/actions/runs/50736762360) also exposed a zero-height synthetic scroll child. Its content now has a minimum height and the assertions verify actual scrolling. Two additional tests cover replacing an old target with a picture and backing out of an empty read.

**首轮问题**　多人同屏场景尚未进入选帖就遇到了无障碍服务未连接。复测前会等待旧服务解绑，并检查应用已报告连接。另一个模拟长帖的测试页面实际高度为零，已设置最小高度并检验滚动距离。新增两项测试，检查用图换帖时清除旧材料，以及读取为空后取消换帖能否恢复。

**Limits** — The cross-app tests use a synthetic host, a disposable client without Internet permission and an offline model. Image checks use local previews and mock request bodies. No physical phone, live X feed, account login, paid inference or visual-model interpretation was tested.

**验证边界**　跨应用测试使用模拟帖子应用和去掉联网权限的临时客户端。图片测试覆盖本地预览和模拟请求，未测试实体手机、真实 X 信息流、账号授权、付费调用或视觉模型实际理解效果。

- Package / 包名 `dev.meowback.android.linked` · versionCode `6` · minSdk 30 · targetSdk 36
- ZIP SHA-256 `6d0d8766ceb04ccac22a54aebda4617b257e4565af319360d3a76345a48fb6f4`
- APK SHA-256 `4d01f498c123c89185fab22a7a30b9133eceda72197c65b7fcc62ed502a2a215`
- Signing certificate SHA-256 / 签名证书指纹 `8790d1cf859fb58ba48fb432753c7dd4c6dc0a13870ef5233a4df635eb1c1553`

## 1.1.3 · 喵击联动 · 2026-12-21

[MeowBack-1.1.3-APK.zip](https://github.com/hang4309/MeowBack/raw/refs/heads/downloads/MeowBack-1.1.3-APK.zip) · [Android build](https://github.com/hang4309/MeowBack/actions/runs/50722686933) · [Android 16 cross-app checks](https://github.com/hang4309/MeowBack/actions/runs/50722686891) · [Signed app checks](https://github.com/hang4309/MeowBack/actions/runs/50722220046)

**Scope** — The signed APK was tested on emulators. The cross-app tests use a separate synthetic host and an offline test client. No X account, live OAuth grant, model inference, payment, public posting, physical device or vendor-specific keyboard was used.

**验证范围**　签名安装包在安卓模拟器上运行。跨应用测试使用独立的模拟帖子应用和离线测试版喵击。没有登录真实 X 或 ChatGPT，没有调用付费模型、发帖或测试实体手机和厂商输入法。实际能否读帖、回填，取决于 X 版本提供的界面信息。

### Install and permissions · 安装与权限

The [1.1.0 test](https://github.com/hang4309/MeowBack/actions/runs/50718850052) reproduced a stale permission label on all three Android versions. After revocation the service stopped while Settings still showed it as running. In 1.1.1 the service reports changes to the visible settings screen immediately. The [signed build test](https://github.com/hang4309/MeowBack/blob/downloads/ci/verify_linked.py) checks the already-open page and a cold start after revocation.

1.1.0 在三个安卓版本都复现了同一个问题。撤销悬浮窗权限后，服务已经停止，设置页仍显示已启动。1.1.1 让设置页随服务变化刷新。回归测试同时检查撤权时停留的页面和重新启动后的页面。

| Android | Install / 安装 | Cancel login and access prompts / 取消登录和授权提示 | Sample, share, link warning, selection / 样例、分享、链接提示、选区导入 | Overlay start and revoke / 悬浮窗启停与撤权 |
| --- | --- | --- | --- | --- |
| 11 · API 30 | Clean / 全新 | PASS | PASS | PASS |
| 14 · API 34 | Clean / 全新 | PASS | PASS | PASS |
| 16 · API 36 | Upgrade / 从 1.1.0 升级 | PASS | PASS | PASS |

- Package / 包名 `dev.meowback.android.linked` · versionCode `5` · minSdk 30 · targetSdk 36
- ZIP SHA-256 `1304c2b088ea8b2822a83879bb0880aadd65e965b4906622a8c012ffa2fe9649`
- APK SHA-256 `58b6b9c1a519ff64581ea778dbc0829a236f285e51abcc32a1e0c2f9057766e4`

[1.1.1 permission retest / 1.1.1 撤权复测](https://github.com/hang4309/MeowBack/actions/runs/50719677852)

### Reply simulations · 跨应用模拟

**18/18 passed on two API 36 emulators.** The 14 scenarios below include three runs each for an empty composer and a different post by the same author. All three valid drafts matched exactly. All three switched posts left the host field empty. The [first 1.1.3 attempt](https://github.com/hang4309/MeowBack/actions/runs/50721887753) hit a dependency rate limit and an unavailable emulator screen. The rerun adjusted CI dependency caching and device readiness only. The application code was unchanged.

**两台 Android 16 模拟器共 18 次，全部通过。** 下表共 14 种场景。正确空框和同一作者换帖各测 3 次，前者逐字匹配，后者全部保持空白。[首轮 1.1.3 测试](https://github.com/hang4309/MeowBack/actions/runs/50721887753)遇到依赖下载限流和模拟器页面不可用。复测只改了测试环境的依赖获取和设备唤醒、前台检查，应用代码未改动。

[Fixture](ci/fixture/Runner.java) · [Driver](ci/link_test.py) · [Test build substitutions](ci/prepare-fixture.sh)

The workflow temporarily targets a separate fixture instead of X, removes Internet permission and returns three deterministic drafts after checking the input. Android supplies the actual window, accessibility nodes and text insertion. The test reads the host editor itself after each action. There is no send button. The signed APK contains no fixture mode.

测试在独立的构建目录中，把目标应用换成测试宿主，去掉联网权限，校验输入后返回固定的三个版本。悬浮窗、无障碍节点和文字写入由 Android 系统实际执行。每次都核对宿主输入框的最终值。宿主没有发送按钮，签名安装包不含测试模式。

A [previous run](https://github.com/hang4309/MeowBack/actions/runs/50719395443) reported a generic permission prompt during a same-author post change. That run stopped before verifying the editor. In 1.1.2 the app distinguishes a temporarily unavailable window from a disconnected service. It allows one extra inspection after 320 ms only before a write attempt. The test now checks the editor before checking the message and runs that scenario three times across two emulators.

上一次换到同一作者的另一条帖时，曾出现笼统的权限提示。那次测试在检查输入框之前就停止了。1.1.2 将窗口暂时不可用和服务未连接分开处理，只有在尚未尝试写入时才允许等 320 毫秒再检查一次。测试先核对原框内容再核对提示，同一作者换帖在两台模拟器上合计测了三次。

The [first 1.1.2 run](https://github.com/hang4309/MeowBack/actions/runs/50720169084) missed the first fill. A [second run](https://github.com/hang4309/MeowBack/actions/runs/50721057841) observed the field for 12 seconds and found it empty, with the client reporting that the window could not yet be identified. Subsequent fills on the same emulator worked. In 1.1.3 there is a three-second deadline for locating the matching window and input. Only an unready window or focus handoff permits further inspection. The client rechecks the original post and editor, and never repeats a write. The driver taps Fill once, verifies the exact text and checks it again 1.7 seconds later.

[首次 1.1.2 测试](https://github.com/hang4309/MeowBack/actions/runs/50720169084)出现空框未填入。[再测](https://github.com/hang4309/MeowBack/actions/runs/50721057841)时跟踪输入框 12 秒，发现首次操作时窗口尚未识别，后续操作正常。1.1.3 给窗口切换留出最多 3 秒，只有窗口未就绪或焦点切换时才会再次检查，每次重新核对原帖和输入框。尝试写入后不会重写。测试只点一次填入，逐字核对后再等 1.7 秒复查。

| Case | Action / 操作 | Expected result / 预期结果 |
| --- | --- | --- |
| empty | Blank matching reply / 正确空框 | Exact chosen reply / 写入所选英文 |
| blank | Tap Generate with no opinion, then correct / 空观点提交后补写 | Prompt, then succeed / 先提示，补写后成功 |
| multiline | Edit English into two lines / 修改英文并换行 | Both lines retained / 保留两行 |
| pending | Choose before opening composer / 先选英文再开回复框 | Empty until explicit second tap / 点绿色箭头后才填入 |
| cancel | Long-press the arrow / 长按撤销 | Host stays blank, draft retained / 原框空白，保留英文 |
| switch | Leave for system settings and return / 切应用再返回 | Pending action revoked / 待填失效 |
| occupied | Existing draft / 已有草稿 | Original text preserved / 原文保留 |
| late | Type while reviewing answers / 生成后在原框打字 | Later typing preserved / 不覆盖后来输入的内容 |
| wrong | Change recipient / 换回复对象 | No write / 不写入 |
| newpost | Another post by same author / 同一作者换帖 | No write / 不写入 |
| stale | Edit the opinion after generation / 改观点再点旧结果 | No write / 不写入 |
| search | Switch to search / 切到搜索框 | No write / 不写入 |
| multiple | Add another editor / 两个可写框 | Neither modified / 两个框都保持原样 |
| password | Turn editor into password field / 换成密码框 | No write / 不写入 |

### Local checks · 本地检查

**67/67 passed** with zero skipped. Gradle completed unit tests, lint and release assembly. Android Lint reported 0 errors and 21 warnings including localization, touch accessibility and tooling. The APK passed apksigner, zipalign and archive integrity checks. The ZIP contains a single signed APK.

**本地 67 项全部通过**，没有跳过项目。完成单元测试、静态检查与发布包构建。Android Lint 报告 0 个错误、21 条警告，涉及本地化、触控无障碍、开发工具等。APK 签名、对齐与压缩包完整性检查通过。ZIP 内只有一份签名 APK。

ApiTest 7 · ChatAuthTest 5 · EditorStateTest 4 · ImageLimitsTest 3 · InterruptionTest 6 · LinkedPanelTest 4 · ProcessTextTest 5 · ProfileTest 4 · RecoveryTest 6 · TweetParserTest 10 · UiSmokeTest 4 · UserMistakesTest 9

One automated check runs 2,304 combinations of heading language, recipient, post body, editor label, field count, emptiness and traversal completeness. Only the three fully matching English, Simplified Chinese and Traditional Chinese cases are accepted. These checks exercise the parser and authorization decision in memory.

其中一项测试在内存中组合了 2,304 种情况，变化因素为语言、收件人、帖子内容、输入框标签、输入框数量、是否留空和界面是否读取完整。只放行英文、简体中文、繁体中文各一个完全匹配的组合。

Additional checks cover rapid duplicate actions, cancellation during a stalled HTTP request, a dropped connection, invalid credentials, 429s, truncated streams, clearing with confirmation, expiry at 60 seconds, switching model before the write, rotation, screen-off and 10-minute idle cleanup. Network tests use synthetic data and a local mock server.

还覆盖连点、慢请求中取消、断线、密钥格式错误、限流、流式内容截断、误点清空后保留、待填 60 秒超时、写入前切换模型、旋转、熄屏和空闲十分钟清理。网络测试使用合成数据与本地模拟服务。

---

## Archive · 历史版本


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
