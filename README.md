# 呆萌定制安装器

买家先装这个安装器，输入卡密验证后，再下载微信安装包。

## 流程

1. 打开安装器 → 卡密验证界面：输入卡密 + 验证（底部有《用户守则》）。
2. 验证成功 → 弹窗提示该卡密的套餐与到期时间，然后显示“欢迎进入”。
3. 主界面 → 两个下载按钮：
   - **安全版**：只含本地只读功能（消息防撤回、朋友圈防撤回、消息时间增强、自定义气泡与主题、界面美化、聊天记录导出等）；不含群发、定时发送、自动回复、自动抢红包等一切碰网络的功能；风险最低。
   - **全功能版**：在安全版全部功能基础上，另含群发消息、定时发送、自动回复、自动抢红包（默认关闭，需手动开启；已做限频与随机延迟）；风险较高。
   - 点下载后下载对应 APK 并触发系统安装（PackageInstaller）。
4. 主界面还有“关于我 / 了解作者”入口，前往 https://111.bito.li/。

## 服务端

- 卡密验证：`POST https://www.yixiaodian.top/wx/activate`（`{card_key, device_id}`），成功返回租约，内含 `card_expires_at`（0 = 永久）。
- 下载地址（网站后端固定域名托管，`/dl/` 路由）：
  - 安装器：`https://www.yixiaodian.top/dl/daimeng-installer.apk`
  - 安全版：`https://www.yixiaodian.top/dl/daimeng-wechat-8.0.79-safe.apk`
  - 全功能版：`https://www.yixiaodian.top/dl/daimeng-wechat-8.0.79-full.apk`
- 两个微信包由另一条构建线产出，放到网站目录 `downloads/netease/web/dl/` 即可上线，安装器不用改。

## 更新机制（v1.1 起）

安装器启动进入主界面后，会在后台读服务端的 `version.json`（`https://www.yixiaodian.top/dl/version.json`，文件在网站目录 `downloads/netease/web/dl/`）：

- **安装器自更新**：`installer_version_code` 大于当前版本时，主界面顶部出现“安装器有新版本”提示卡，点“立即更新”直接下载新安装器并安装（同一把签名，原地升级，不用重新输卡密）。
- **微信包新版本提示**：买家下载过某个版本后，服务端换了新版（`safe_version` / `full_version` 变了），对应卡片上出现“有新版本”；点下载即下新版。
- **上线时间**：两个微信包的卡片上显示“上线时间：yyyy年MM月dd日 HH:mm”，取自 `safe_released_at` / `full_released_at`（unix 秒时间戳；为 0 时不显示）。
- **敬请期待（v1.3 起）**：读到 `version.json` 后，安装器会对两个微信包的 APK 地址各做一次 Range 探查（只取第 0 个字节）。某版本在 `version.json` 里没字段、或探查不到文件（404、没网），对应卡片的下载按钮就变成置灰的“敬请期待”，点不了，不会让顾客点到一半才报错。`version.json` 本身拉不到时不改按钮状态（静默逻辑不变）；下载时如果文件已下线，仍会显示“该版本即将上线，敬请期待”。
- 查不到版本信息（没网、服务端没文件）时不提示、不打扰。

发新版时改 `version.json` 即可（格式见网站目录 `web/dl/README.txt`）；发新版安装器时还要把 `AndroidManifest.xml` 里的 `versionCode` +1、`versionName` 改掉。

## 用户守则（安装器内全文）

1. 账号被封与卖家无关：使用定制版微信存在封号风险，账号一旦被封号、被限制功能，与卖家无关，卖家不承担任何责任。
2. 不承诺不封号：本店不承诺使用后不被封号，介意者请慎买。
3. 激活后不支持退款：卡密一经激活，不退不换；未激活的卡密，7 天内可退。
4. 每张卡密最多解绑 2 次（换手机），超出请联系客服处理。
5. 一张卡密只能绑一台手机（一机一码），不要把卡密发给别人。
6. 安装前必须先备份聊天记录，再卸载原版微信；未备份的聊天记录丢失，本店不负责恢复。
7. 支付、小程序、跨应用调起微信登录/分享不保证正常。
8. 部分功能可能随微信更新失效，以实际可用为准；功能缺失是个别情况，属正常现象。

## 技术

- 包名：`com.johnny.daimeng.installer`（与微信不冲突）
- 纯 Android 框架 API（Java 8，无 AndroidX、无 Gradle、无第三方依赖）
- 最低安卓 9（API 28），目标 API 34
- 图标复用呆萌定制粉色兔子风品牌图标

## 构建

本地构建（不用 Gradle，不用推 workflow 文件）：

```bash
./build.sh            # 编译 + 签名，产物 build/daimeng-installer.apk
./build.sh --deploy   # 另部署到网站下载目录 web/dl/daimeng-installer.apk
```

首次运行会自动下载 JDK 17 和 Android SDK 到 `~/workspace/tools/`（约 500MB）。签名用项目正式 keystore（`~/workspace/wcx-dist/keys/daimeng-release.jks`，口令文件同目录，不进仓库）。

云编译（GitHub Actions）需要 token 有 `workflow` 权限：请在浏览器里跑一次 `gh auth refresh -s workflow`，然后把下面这个 workflow 保存为 `.github/workflows/android.yml` 再推上去即可：

```yaml
name: Build installer
on:
  push:
    branches: [main]
  workflow_dispatch:
jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - name: Build APK
        run: |
          sudo apt-get update -qq && sudo apt-get install -y -qq unzip
          ./build.sh
      - name: Upload APK
        uses: actions/upload-artifact@v4
        with:
          name: daimeng-installer
          path: build/daimeng-installer.apk
```

注意：云编译的签名步骤需要把 keystore 设为仓库 Secrets（`DAIMENG_KEYSTORE_B64`、`DAIMENG_KEYSTORE_PASSWORD`），`build.sh` 目前只读本机 keystore 文件；走云编译时需另行适配。
