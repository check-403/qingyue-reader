# 青阅 · QingYue

本地优先的 Android 阅读器，Kotlin + Jetpack Compose 实现。支持 TXT / EPUB 导入、分页与滚动阅读、四种翻页效果、目录 / 书签 / 划线笔记、全文搜索、阅读统计与本地备份。不申请网络权限，数据只保存在本机。

代码、图标、封面与视觉均为独立实现，专注纯粹的本地阅读体验。

## 目录结构

| 路径 | 说明 |
| --- | --- |
| `reader/` | Android 应用主工程（Gradle + Kotlin + Compose） |
| `reader/docs/` | 设计文档、架构说明与界面截图 |
| `tools/uhid/` | 调试用的 UHID 虚拟触摸屏注入工具（MIUI 禁用了 `input` 命令时的替代方案） |

## 构建

```bash
# 首次构建前：拉取内置离线语音的运行时与模型（约 45MB，带 SHA-256 校验）
./scripts/fetch-tts-assets.sh

cd reader
./gradlew :app:assembleDebug
```

需要 JDK 17 与 Android SDK。构建产物位于 `reader/app/build/outputs/apk/debug/`。

`sherpa-onnx` 运行时（`jniLibs/`，25.6MB）与 Piper 中文模型（`assets/tts/`，19.8MB）不入库，由上述脚本下载。缺失时 `preBuild` 会直接失败并提示该命令，不会打出没有声音的包。下载源与校验和都写死在脚本里，二进制内容可复现。

若未配置 `reader/keystore/keystore.properties`，`debug` 与 `release` 构建会自动回退使用默认 `debug` 签名，克隆仓库后可直接编译；正式发布签名配置模板见 [reader/keystore.properties.example](reader/keystore.properties.example)。

## 文档

- [应用说明与功能清单](reader/README.md)
- [朗读 / 听书设计方案与实现进展](reader/docs/TTS_DESIGN.md)
- [第三方组件与许可](reader/app/src/main/assets/licenses/THIRD_PARTY_NOTICES.txt)（应用内「我的 → 开源许可」同源，含 Apache-2.0 / MIT 全文）

## 范围

仅覆盖本地阅读模块，不含书城、会员、支付、广告、云同步与 AI 功能。书籍格式仅支持 TXT 与 EPUB，不含 PDF / MOBI / DRM。

## 开源协议

- **源码许可**：本项目自身源码采用 [MIT License](LICENSE)。
- **第三方组件**：详见 [THIRD_PARTY_NOTICES.txt](reader/app/src/main/assets/licenses/THIRD_PARTY_NOTICES.txt)（`sherpa-onnx`、AndroidX、Jetpack Compose、Kotlin 为 Apache-2.0；`ONNX Runtime` 为 MIT）。
- **语音模型限制**：`scripts/fetch-tts-assets.sh` 默认下载的 Piper 中文语音模型 `zh_CN-xiao_ya-medium`（基于 BZNSYP 数据集训练）**仅限非商业用途**。MIT 协议仅覆盖本项目源码，不包含该第三方模型；如需商业使用，必须自行替换为商业许可的语音模型，或仅使用系统 TTS。
