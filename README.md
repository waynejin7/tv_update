# 电视 APK 更新

面向 Android 9 及以上的安卓电视。使用遥控器方向键、OK、菜单和返回键操作。

## 功能

- 读取指定公开 GitHub 仓库的最新正式 Release，**列出其中所有 APK** 的文件名和大小，由用户选择下载哪一个。
- 在应用打开时监听局域网 API，接收 HTTP/HTTPS APK 下载链接。下载后在电视上按“安装”，再按系统提示确认。
- 每次打开或从后台回到前台时检查本项目 GitHub Release 中的 `tv-update.apk`，发现新版本后提示下载。
- 不需要在本地安装 Android Studio 或 Android SDK；GitHub Actions 编译并发布 APK。

首次使用前，电视需要允许本应用“安装未知应用”。普通应用无法跳过系统安装确认。

## 应用列表与更新源

首页显示应用、包名、本机版本和状态。右侧的「下载」用于首次安装或更新。按 OK 下载，多个附件时可选择文件。清单中的应用排在最前面，未检测到安装也能选择下载。本程序独立检查自身更新，不需要写进清单。应用列表仅在电视本地显示，不通过局域网接口提供。

本机版本列中，「未安装」表示已确认当前用户没有安装该包。「未检测到」表示系统限制了包查询，或应用没有可读的版本名。Android 11 及以上对在线新增的包可能限制查询。没有找到包但无法确认安装状态时，仍可下载，安装时由系统核对。

按「下载」打开进度小窗。已知文件大小时显示进度和百分比，否则显示已下载的数据量。按「取消」或返回键中断下载并删除临时文件。校验通过后在同一小窗按「安装」，或关闭后从菜单选择「安装已下载的 APK」找回最近下载的安装包。

在本仓库 `main` 分支维护 [catalog/apps.json](catalog/apps.json)。每次进入首页读取在线清单，失败时使用上次成功的缓存，首次离线使用构建时内置的清单。修改在线清单无需重新编译。只修改 catalog/ 和 apks/ 的分支推送会跳过 Android 构建。每个包名仅对应一个来源。以下第二项仅为示例。

```json
[
  {
    "package": "com.chinasoul.bt",
    "name": "BT",
    "repository": "chinasoul/BT",
    "asset": "universal.apk"
  },
  {
    "package": "com.example.player",
    "name": "播放器",
    "file": "player-2.0.apk",
    "version": "2.0.0"
  }
]
```

- 外部 Release 使用 `repository`，首页自动查询该公开仓库最新正式版本。可用 `asset` 精确指定附件名，省略则列出所有 APK。名称不匹配时不会改选其他包。
- 手动上传时将 APK 放在 [apks/](apks/) 下，`file` 只填文件名，支持中文和空格。替换文件时同步更新 `version` 及已配置的摘要，推荐使用带版本号的新文件名。每次进入首页用 HEAD 检查文件可达性，按下载时才读取 APK 内容。建议同时写入 `sha256`，取 `sha256sum apks/player-2.0.apk` 的 64 位摘要。请只上传有权公开分发的文件，切勿上传密钥或私有安装包。
- 首页用 Release 标签或手动包的可选 `version` 与本机版本名比较，支持 `1.2.3` 和 `v1.2.3`。缺少版本或格式不兼容时显示「版本未知」或「待核对」。状态只供参考，下载时仍以 APK 自身信息为准。
- 两种来源都用 Android 包名匹配。下载后校验包名，对可见的已安装应用要求版本码更高且签名一致。最终由 Android 确认安装。清单没有配置的应用只显示本机信息。
- 每次打开更新器时单独检查本仓库 Release。如果版本更新且找到自更新 APK，弹出「稍后 / 下载」。其他情况保持静默，不占首页位置。

## GitHub 访问和菜单

公开仓库使用 GitHub REST API（版本 2026-03-10），不需要在电视上保存个人令牌。触发限流时，指定了 `asset` 的项目和自身更新会尝试通过 GitHub 的最新发布重定向定位指定附件。没有指定文件名时需等待 API 额度恢复，按 OK 重试。备用链接不提供 API 摘要，仍会检查 APK 包名和已安装版本的签名。

按菜单键选择「检查自身更新」可手动查询本程序版本，显示当前版本、检查结果或下载提示。「手动查询 APK」用于查询其他应用的发布附件。存在已下载文件时，菜单还会显示「清理安装包」。确认后删除本应用下载目录内已完成的 APK，包括尚未安装的文件。不会卸载软件，也不会删除仓库文件。下载过程中不能清理。

## 局域网 API

电视首页显示 IP，端口固定为 `8765`。接口仅在应用打开时可用，不设密码；请仅在可信局域网中使用。

```http
GET /api/v1/status
PUT /api/v1/source
Content-Type: application/json

{"repository":"chinasoul/BT"}
```

```http
POST /api/v1/download
Content-Type: application/json

{"url":"https://example.com/app.apk"}
```

推送下载时可另传 `sha256`，值为 64 位十六进制摘要。API 返回 `202` 表示开始下载；下载和安装仍在电视界面完成。电视端目标仓库初始为 `chinasoul/BT`，可用 `PUT /api/v1/source` 修改为其他公开仓库的 `owner/repo`。

PowerShell 示例：

```powershell
Invoke-RestMethod -Method Put -Uri 'http://电视IP:8765/api/v1/source' -ContentType 'application/json' -Body '{"repository":"chinasoul/BT"}'
Invoke-RestMethod -Method Post -Uri 'http://电视IP:8765/api/v1/download' -ContentType 'application/json' -Body '{"url":"https://example.com/app.apk"}'
```

## GitHub Actions 发布

推送分支或手动运行工作流会生成供测试的 debug APK。推送 `v` 开头的标签（如 `v1.0.0`）会使用固定密钥生成签名 APK，并作为 `tv-update.apk` 发布到本仓库 Release。本程序更新源由工作流的 `github.repository` 自动写入。

发布前在仓库 Actions Secrets 中配置：

| Secret | 内容 |
| --- | --- |
| `SIGNING_KEYSTORE_BASE64` | Java keystore 文件的 Base64 内容 |
| `SIGNING_STORE_PASSWORD` | keystore 密码 |
| `SIGNING_KEY_ALIAS` | 密钥别名 |
| `SIGNING_KEY_PASSWORD` | 密钥密码 |

请离线保管同一份签名密钥的备份。Android 覆盖安装要求新旧 APK 签名一致。不要用 debug APK 安装后再尝试用 release APK 覆盖；首次真机安装应使用签名 release APK。

仓库已配置 Actions Secrets，并成功发布签名版本 [v0.1.1](https://github.com/waynejin7/tv_update/releases/tag/v0.1.1)。APK 尚未在 TCL T7M 真机上验证。Windows 创建密钥的本机备份位于 `%APPDATA%\tv_update-signing`：`tv-update.p12` 是签名密钥，`password.dpapi` 使用创建时的 Windows 用户配置文件加密。请保留这两个文件及对应 Windows 用户配置文件备份；丢失签名密钥后，已安装版本无法由新密钥签名的 APK 覆盖更新。
