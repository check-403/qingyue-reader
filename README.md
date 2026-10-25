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
cd reader
./gradlew :app:assembleDebug
```

需要 JDK 21 与 Android SDK。构建产物位于 `reader/app/build/outputs/apk/debug/`。

## 文档

- [应用说明与功能清单](reader/README.md)

## 范围

仅覆盖本地阅读模块，不含书城、会员、支付、广告、云同步与 AI 功能。书籍格式仅支持 TXT 与 EPUB，不含 PDF / MOBI / DRM。
