# PlanetPerf · 星布谷地帧率工坊 v2.3

《星布谷地》（`com.miHoYo.Planet`）运行时帧率 / 渲染分辨率工具。产品逻辑基于已验证可用的 `planet_120fps v2.3`：在游戏进程内找到 `libunity.so` 基址，直接改 `/proc/<pid>/mem` 里的帧率整数和渲染分辨率指令。

不修改 `playerprefs`，不用 `chattr`。Root 守护进程每秒检查一次，游戏重启后自动重打。

> 必须 Root。仅安装 LSPosed 无法完成 `/proc/<pid>/mem` 写入和守护进程启动。

## 已验证

Redmi K90 Pro Max / 游戏 1.0.0 / 屏幕 120 Hz：

| 操作 | 实测 |
| --- | --- |
| 60 FPS | **62.5 FPS** |
| 90 FPS | **92.9 FPS** |
| 120 FPS | **121.9 FPS** |
| 144 FPS | 可写入，但当前游戏版本会回落到约 **30 FPS** |
| 恢复 30 FPS | 内存写回 **30**，守护停止 |
| 自定义分辨率 2608×1200 | 日志写入成功，画面正常 |

> 官服、B服和国际服均按原版 v2.3 的偏移设置帧率。上表是游戏 1.0.0 的实测数据，其他版本和区服的实际效果需单独验证。
>
> 144 / 165 / 185 已提供选项，但游戏版本或屏幕可能不支持。应用会在写入前弹出提醒；实际帧率仍以「检测实际帧率」为准。

## 功能

- 支持官服 `com.miHoYo.Planet`
- 支持 B服 `com.miHoYo.Planet.bilibili` / `.bili`
- 支持国际服 `com.HoYoverse.Planet` / `gg.com.HoYoverse.Planet`
- 帧率：**30 / 60 / 90 / 120 / 144 / 165 / 185**
  - 60 / 90 / 120 立即写入
  - 30 恢复游戏默认、停止守护并清除帧率与分辨率自动配置
  - 144 / 165 / 185 超出屏幕时弹窗提醒，可「确认」「取消」或「不再提醒」
- 渲染分辨率（进阶）
  - 开关展开/收起有高度 + 透明度动画
  - 25%–200% 可拖动滑条，实时显示目标宽高
  - 1080P / 1.5K / 2K / 4K 固定预设（1920×1080 / 2712×1220 / 2560×1440 / 3840×2160）
  - 点预设时滑条同步到对应百分比，并显示「滑条 xx%」
  - 保存分辨率按钮与「应用帧率」相同，为主色填充按钮
  - 关闭开关时会先确认；确认后删除已保存的分辨率参数
  - 修改后重启游戏生效
- 应用帧率 / 保存分辨率统一流程
  - 点击后先弹「确认 / 取消」
  - 确认后执行
  - 成功后弹「启动游戏 / 稍后」
- Root 守护进程
  - 每秒重打，游戏重启自动恢复
  - 开机自动恢复（`BOOT_COMPLETED`）
- 实测帧率：自动切回游戏，读 6 秒 SurfaceFlinger 统计
- 停止守护 / 恢复 30 帧
- 隐藏桌面图标：可随时关闭/恢复；隐藏后从模块管理器 / LSPosed 打开
- 深色 / 浅色 / 跟随系统
  - 外观设置内可切换，立即重建界面
  - 状态栏、导航栏图标同步切换
- Material 3 UI
  - 大标题、tonal 卡片、分段选择、Material 开关
  - 28dp 圆角自定义对话框，确认按钮为椭圆形主色按钮
  - 启动「同意与许可」：完整风险告知，含「确认」「取消」「不再提示」
  - 确认按钮显示 2 秒倒计时，实际 1.5 秒后启用
- 深色模式跟随系统

## 产品逻辑

```text
选择 60/90/120/144/165/185
        │
        ▼
写 /data/adb/PlanetPerf/fps.conf
        │
        ├─ 启动/复用 root watchdog（每秒循环）
        └─ 立即执行一次 --once
                 │
                 ▼
      pidof com.miHoYo.Planet
                 │
                 ▼
   grep libunity.so /proc/<pid>/maps
   → 取 offset=00000000 的基址
                 │
                 ▼
         base + 0x19a2fd0
         写入 4 字节小端整数
```

- 游戏未运行：只保存档位，watchdog 等待游戏启动。
- 游戏重启：PID 变化，watchdog 重新找基址并重打。
- 选定受支持的帧率档位后，守护找到 libunity.so 基址即按固定偏移设置帧率，并读回确认结果。仅分辨率补丁要求三处原始指令全部匹配。
- 渲染分辨率使用原模块的指令补丁；重启游戏时由 watchdog 应用一次。

## 截图

| 主界面 | 渲染分辨率 |
| --- | --- |
| ![主界面](docs/screenshot-ui.png) | ![分辨率](docs/screenshot-resolution.png) |

| 保存确认 | 生效后启动游戏 |
| --- | --- |
| ![保存确认](docs/screenshot-confirm.png) | ![启动游戏](docs/screenshot-launch.png) |

| 关闭分辨率确认 | 已关闭并询问启动 |
| --- | --- |
| ![关闭确认](docs/screenshot-disable.png) | ![已关闭](docs/screenshot-disabled.png) |

## 安装

1. 手机需要 **Root**（KernelSU / Magisk / APatch）；仅 LSPosed 不够。
2. 安装 `out/PlanetPerf-v2.3.apk`。
3. 首次打开会显示「同意与许可」；确认按钮需等 1.5 秒后启用。
4. 打开游戏、进入游戏世界；回到 App 选帧率点应用，确认后可在弹窗直接「启动游戏」。
5. 隐藏桌面图标后，请从模块管理器 / LSPosed 打开本应用。

### ColorOS 17 官服原生 120 Hz 开关

安装含此功能的构建，在 LSPosed 中启用本模块，给它勾选「设置」应用（`com.android.settings`），再强行停止并重新打开「设置」。在「显示与亮度 → 屏幕刷新率」选中普通高刷新率 120 Hz，进入应用列表，找到「星布谷地」并按需打开开关。此功能可以单独使用，无需启动 PlanetPerf 的游戏守护。

适配依据为 `PLG110_17.0.1.201(CN01)`。设置生成普通 120 Hz 列表时，模块从本次读取的 `NotSupportOverrideList` 副本中移除官服包名 `com.miHoYo.Planet`。开关由系统保存，游戏实际渲染帧率另受游戏自身设置影响。

## 自动构建 / Release

GitHub 本身不会自动编译 APK，需要配置 Actions 工作流。之前没有工作流，且本地 `build.ps1` 写死了 Windows 路径和签名 keystore，所以只能本地打包。

仓库现在包含：

- `.github/workflows/build-apk.yml`
- `build-ci.sh`（Ubuntu / JDK 21 / build-tools 35.0.0）

触发方式：

- **手动测试**：Actions → Build APK → Run workflow。未配置 secrets 时会用临时 CI key 生成测试 APK，仅上传 artifact。
- **正式发布**：推送 `v*` tag，自动构建、签名并创建 GitHub Release。

### 配置签名 Secrets

在 GitHub 仓库 `Settings → Secrets and variables → Actions` 添加：

| Secret | 内容 |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | `planetperf.keystore` 的 Base64 |
| `ANDROID_KEYSTORE_PASSWORD` | keystore 密码 |
| `ANDROID_KEY_ALIAS` | key alias，默认 `planetperf` |
| `ANDROID_KEY_PASSWORD` | key 密码 |

PowerShell 生成 Base64：

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("planetperf.keystore")) | Set-Clipboard
```

### 发布新版本

```bash
git tag v2.3
git push origin v2.3
```

工作流会产出 `PlanetPerf-v2.3.apk` 并挂到 Release。tag 构建强制要求签名 secrets，避免自动发布使用临时 key。

## 本地构建

无需 Gradle：

- JDK 25（Android Studio 自带 JBR）
- Android SDK build-tools 36.1.0
- `platforms/android-35/android.jar`
- Windows PowerShell + 7-Zip

```powershell
cd PlanetPerf
powershell -ExecutionPolicy Bypass -File .\build.ps1
```

产物：`out/PlanetPerf-v2.3.apk`。首次构建生成 `planetperf.keystore`（口令 `planetperf`），发布请替换。

## 目录

```
PlanetPerf/
├── assets/
│   ├── watchdog.sh          root 守护 + fps/resolution 补丁
│   └── xposed_init
├── src/io/github/shuimoqingzhu/planetperf/
│   ├── MainActivity.java    Material 3 UI 与交互
│   ├── PatchEngine.java     status / apply / stop / resolution / FPS 检测
│   ├── RootShell.java       su -M 脚本执行
│   ├── MaterialDialog.java  圆角 M3 对话框 + 倒计时按钮
│   ├── MaterialSwitch.java  M3 开关
│   ├── Ui.java              M3 tokens 与组件
│   ├── BootReceiver.java    开机重新启动守护
│   ├── Prefs.java
│   └── xposed/PlanetHook.java
├── .github/workflows/build-apk.yml
├── res/
├── build.ps1
├── build-ci.sh
├── LICENSE
└── docs/
```

## 关键偏移

- 帧率：`libunity.so + 0x19a2fd0`，4 字节小端整数。
- 渲染分辨率：`0x15b3d40/0x15b3d94/0xda0874` 三处指令，对应写入 `0x191a160/0x191a1a0/0x191a280`。

游戏更新后固定偏移可能变化。帧率设置不检查游戏版本号，偏移失效时可能写错位置。

## 风险

- 本工具必须依赖 Root；仅安装 LSPosed 无法完成内存写入。
- 修改游戏进程内存可能违反用户协议、触发反作弊，存在账号受限或封禁风险。
- 部分机型有云控限制，只有白名单里的游戏才能跑高刷。
- 144 / 165 / 185 受屏幕和游戏版本限制，可能回落到 30 帧。
- 隐藏桌面图标后，如果没有模块管理器，只能通过 adb 打开。
- 本工具按现状提供，不保证所有场景都能跑满目标帧率。
- 仅供学习研究，风险自负。

## 许可

MIT。产品逻辑参考 `planet_120fps v2.3`（用户提供）；UI 布局参考 DFM-Perf（MIT）。
