# 喵击 · MeowBack

[English](README.md) · [验收记录](STATUS.md) · [MITNC-1.0 许可](LICENSE)

**[下载已签名的安卓预览版](https://github.com/hang4309/MeowBack/releases/download/v1.0.0-preview.1/MeowBack-1.0.0.apk)** · Android 11 及以上 · [版本说明与 SHA-256](https://github.com/hang4309/MeowBack/releases/tag/v1.0.0-preview.1)

在 X 看到一条英文帖子，点一下屏幕边上的猫，把自己的观点用中文讲清楚。喵击会给出贴近原意、地道改写和短句三个英文版本，每条都带中文回译。选好以后可以自己改，最后由你在 X 发送。

> **原帖**　We cut the quota in half to give you more flexibility.<br>
> **我的观点**　额度砍了一半，管这叫给我更多自由？<br>
> **短句**　Half the quota. Twice the freedom?

这是内置的固定样例。实际生成内容由选定模型决定。喵击是独立的原生安卓应用，界面使用简体中文。

## 第一次使用

1. 在 Android 11 或以上系统安装已签名的 APK。打开 **喵击 → 直接试用 → 离线样例** 就能编辑、复制三条示例，无需登录、联网或授权悬浮窗。
2. 在下面两种连接中任选一种，选好模型。生成按钮旁会标明订阅或 API、接收主机及是否附图。
3. 从 **手动输入** 进入，粘贴原帖。也可以在别的应用里点系统分享，选择喵击。如果 X 只分享了网址，请复制正文或分享截图。喵击不会自动打开链接。
4. 在「我的观点」打字，或用输入法听写。选语气，点 **生成 3 条**。没有原帖时先选 **只翻译我的话**。遇到澄清问题，在观点中补充后重新生成。
5. 点英文正文直接编辑。修改后可点 **刷新回译**，还可选 **再短点、更狠点、更像口语**。这些操作会再次请求模型。复制或填入后，请核对收件对象和内容再发送。

## 两种模型连接

**使用 ChatGPT 套餐**

- 点 **Continue with ChatGPT**，在系统浏览器核对 OpenAI 域名和授权项，允许使用套餐。登录会临时使用手机本机的 127.0.0.1 回调。浏览器显示收到授权后，手动返回喵击。
- 在返回的套餐模型列表里选一个。想用截图时，为支持图片的模型勾选 **同时用于图片**。授权超时可取消后重新发起。请勿把密码、会话令牌或回调网址发给别人。
- 在 **账号与模型** 里切换账号、重新授权、退出或移除账号。也可到 ChatGPT 设置管理授权。喵击使用[官方本地客户端登录流程](https://developers.openai.com/siwc/token-sharing-open-source)，通过官方 Responses API 流式请求。可用模型、套餐额度和符合条件的点数以账号实际授权为准，应用无法改变扣减顺序。详见[接口限制](https://developers.openai.com/siwc/token-sharing-open-source/preview-limitations)。
- 套餐请求失败时不会自动切换到自费 API。

**使用自己的 API Key**

- 打开 **API 连接 → 添加连接**。选择 OpenAI Responses 或兼容 Chat Completions。填写 HTTPS 根地址、模型 ID 和对应服务的密钥。官方地址为 `https://api.openai.com/v1`，不用附加接口路径。
- 模型列表不可用时仍可手填 ID。**试一句** 会发送固定测试句，可能计费。核对接收地址后保存，在列表中分别选择「用于文字」和「用于图片」。
- API 由对应服务商单独计费。兼容服务若不支持严格 Schema、流式或采样参数，可修改后手动重试。更改地址需要重新输入密钥。应用不自带密钥或中转服务。

## 悬浮球与 X

- 在设置中允许悬浮显示，返回点 **开启悬浮球**。小猫可以拖到两侧。点一下展开，拖顶部上下移动，点「缩放」调整高度。长按可暂停、清空、设置或关闭。通知栏可恢复或结束。
- **识屏与回填** 为可选授权。只在用户操作时读取 X（`com.twitter.android`）当前可见内容。多帖时选中要回复的一条，核对原作者和引用关系。换帖前点 **新一条**。可见片段可能缺上下文。
- **填入** 要求有唯一、聚焦、可编辑且空白的回复框，并核对可见原帖和回复对象。写入前证据不足就复制，写入后不能确认则提示检查，避免重复写入。**暂存待填** 仅保留 60 秒，打开目标回复框后要再点球确认。不会自动发送、点赞或覆盖现有草稿。
- **圈图** 每次只截一帧。在本机拖选范围，点 **预览**，在敏感内容上拖动涂黑，点 **使用选区**。只有点生成才会发送选区。若系统或 X 不允许截图，改用手动输入或分享允许使用的图片。分享输入上限 12 MiB，选区重新编码后长边最多 1600 像素，大小上限 3 MiB。

## 隐私、权限和排查

- 生成时会发送你选中的材料、观点、个人风格及本次要求。改写还会带上选中的英文稿。登录、令牌刷新、加载模型、测试连接也需要联系对应服务。各服务的数据保留规则仍适用。
- 原帖、图片和回复草稿只在内存中保留，熄屏、进程结束或编辑器空闲 10 分钟后清除。已经复制的内容由系统剪贴板管理，语音听写由输入法处理。偏好、主动保存的风格、加密凭据和用量汇总留在本机。建议仅在可信设备上使用受限密钥。
- 用量按成功请求汇总，有用量和单价时才估算费用。页内数字不能用来判断远端真实账单或剩余套餐额度。
- 随时可关闭小猫，并在系统设置中撤销悬浮显示和无障碍授权。vivo 等设备若回收后台服务，从设置页重新开启。通知被拒时仍可长按小猫管理。若系统限制无障碍，仍可使用粘贴、分享和复制。首次在 X 使用请先在草稿框测试。

## 从源码构建

使用 JDK 21、Android SDK Platform 36、Build Tools 35.0.0 和随附的 Gradle 8.13 Wrapper。配置 ANDROID_HOME 或在 local.properties 里设置 sdk.dir。

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
Get-FileHash .\app\build\outputs\apk\debug\app-debug.apk -Algorithm SHA256
```

macOS 或 Linux 使用 `./gradlew`。Debug 包会在本地签名。对外发布可运行 `./gradlew :app:assembleRelease`，用自己的签名密钥签署并妥善备份。旧版签名不同时需先卸载，卸载会删除本地配置。

工程采用 Kotlin 单模块、原生 View、WindowManager、Android Keystore、OkHttp 和私有偏好存储。请一并查看[验收记录](STATUS.md)和[第三方许可](third_party/README.md)。

## 许可

喵击原创部分采用 [MIT + NO CLAUDE（MITNC-1.0）](LICENSE)。源码公开，许可在 MIT 式授权的基础上排除了 Anthropic 和第 2 节定义的相关主体。再分发时需要保留排除条款。自定义标识为 `LicenseRef-MITNC-1.0`，不属于标准 MIT。详见[许可上游](https://github.com/the-shop/mitnc)和[第三方声明](third_party/README.md)。
