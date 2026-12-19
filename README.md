# 累累单词本 (Leilei Vocabulary)

包含 **macOS 客户端**、**Go + SQLite 云端服务端**（支持 Docker 部署）与 **Android 客户端** 的多端英语单词本。

> 本分支（`feat/web-wordbook-config`）保持 macOS / Go 服务端 / Android 客户端的全部功能不变，并对齐了 `codex/web-wordbook` 的 **API 网关配置** 与 **SQLite 数据库配置**。

## 目录结构

- `Sources/`、`Tests/`、`build.sh`：macOS 原生应用（Swift + SwiftUI + AppKit）
- `server/`：云端服务端（Go + SQLite + 邮箱注册登录 + `Dockerfile` + `docker-compose.yml`）
- `android/`：Android 客户端（Kotlin + Jetpack Compose + Material 3）

---

## 1. 服务端部署（对齐 `codex/web-wordbook` 配置）

服务端内置纯 Go SQLite（`modernc.org/sqlite`，WAL 模式 + `busy_timeout=5000` + `foreign_keys=ON`），支持邮箱注册/登录、单词与分类云端同步，以及 AI 词义解析接口。

```bash
cd server
AI_GATEWAY_TOKEN="你的网关密钥" JWT_SECRET="你的签名密钥" docker compose up -d --build
```

环境变量配置：
- `PORT`：监听端口（默认 `8080`），健康检查路径为 `GET /healthz`（同时兼容 `/health`）
- `DATABASE_PATH`：SQLite 数据库文件路径（Docker 默认 `/data/wordbook.sqlite`，本地默认 `./data/wordbook.sqlite`，兼容 `DB_PATH`）
- `JWT_SECRET`：登录签名密钥（建议在生产环境显式设置）
- `AI_GATEWAY_TOKEN`：AI 网关密钥（兼容 `AI_API_KEY`）
- `AI_ENDPOINT`：默认 `https://public-ai.ryuryu.fun:8081/v1/chat/completions`
- `AI_MODEL`：默认 `command-code/deepseek/deepseek-v4-flash`

本地运行服务端单元测试：

```bash
cd server
go test -v ./...
```

---

## 2. Android 客户端

使用 Android Studio 打开 `android/` 目录即可同步构建并安装到手机。

### 主要功能
- **邮箱注册与登录**：默认服务端地址为 `https://public-leilei.ryuryu.fun:8081`（可在登录页自由修改），使用邮箱注册或登录个人云端单词本。
- **多种快捷添加单词方式**：
  1. **划词快捷菜单**：在浏览器或任意应用中长按选中单词，点击系统文本菜单中的 **「添加到累累单词本」**。
  2. **下拉快捷磁贴**：在系统下拉控制中心添加 **「收藏剪贴板单词」** 磁贴，复制单词后下拉点一下即可收藏。
  3. **悬浮快捷按钮**：在 App 右上角闪电图标中开启 **「悬浮快捷按钮」**，复制单词后点击屏幕上的悬浮球 `词+`（或通知栏快捷按钮）即可从剪贴板一键收藏。
  4. **截图取词**：长按悬浮球后松开，按系统提示授权捕获目标应用或整个屏幕。在识别结果中点选一个英文单词即可收藏，取消则不保存。每次只截取一帧，截图仅在内存中由设备端 ML Kit 识别，只有选中的单词会发送到单词本服务。受保护的页面可能无法截取。
- **背单词模式**：默认遮盖中文释义，点击卡片显示翻译，支持左右滑动或点击「不熟悉 / 熟悉」标记卡片与乱序复习。
- **词条管理与朗读**：支持搜索、熟悉度/分类筛选、原生 TTS 朗读、复制及 AI 解析。

---

## 3. macOS 客户端

```bash
bash build.sh
```

构建产物位于 `build/累累单词本.app`，支持全局快捷键（默认 `⌃⌘L`，可在「快捷键设置」中自定义，同时兼容 Codex 的 `⌘L`）与背单词模式（`⌘R`）。
