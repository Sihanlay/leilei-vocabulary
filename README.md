# 累累单词本 (Leilei Vocabulary)

包含 **macOS 客户端**、**Go + SQLite 云端服务端**（支持 Docker 部署）与 **Android 客户端** 的多端英语单词本。

## 目录结构

- `Sources/`、`Tests/`、`build.sh`：macOS 原生应用（Swift + SwiftUI + AppKit）
- `server/`：云端服务端（Go + SQLite + 邮箱注册登录 + `Dockerfile` + `docker-compose.yml`）
- `android/`：Android 客户端（Kotlin + Jetpack Compose + Material 3）

---

## 1. 服务端部署（SQLite + Docker）

服务端内置纯 Go SQLite（`modernc.org/sqlite`），支持邮箱注册/登录、单词与分类云端同步，以及可选的 AI 词义解析接口。

```bash
cd server
docker compose up -d --build
```

常用环境变量（可在 `server/docker-compose.yml` 中配置）：
- `PORT`：监听端口（默认 `8080`）
- `DB_PATH`：SQLite 数据库文件路径（默认 `/data/leilei.db`）
- `JWT_SECRET`：登录签名密钥（建议在生产环境显式设置）
- `AI_ENDPOINT` / `AI_API_KEY` / `AI_MODEL`：可选，用于服务端 AI 词义解析

本地运行服务端单元测试：

```bash
cd server
go test -v ./...
```

---

## 2. Android 客户端

使用 Android Studio 打开 `android/` 目录即可同步构建并安装到手机。

### 主要功能
- **邮箱注册与登录**：配置服务端地址后，使用邮箱注册或登录个人云端单词本。
- **多种快捷添加单词方式**：
  1. **划词快捷菜单**：在浏览器或任意应用中长按选中单词，点击系统文本菜单中的 **「添加到累累单词本」**。
  2. **下拉快捷磁贴**：在系统下拉控制中心添加 **「收藏剪贴板单词」** 磁贴，复制单词后下拉点一下即可收藏。
  3. **悬浮快捷按钮**：在 App 右上角闪电图标中开启 **「悬浮快捷按钮」**，复制单词后点击屏幕上的悬浮球 `词+`（或通知栏快捷按钮）即可从剪贴板一键收藏。
- **背单词模式**：默认遮盖中文释义，点击卡片显示翻译，支持左右滑动或点击「不熟悉 / 熟悉」标记卡片与乱序复习。
- **词条管理与朗读**：支持搜索、熟悉度/分类筛选、原生 TTS 朗读、复制及 AI 解析。

---

## 3. macOS 客户端

```bash
bash build.sh
```

构建产物位于 `build/累累单词本.app`，支持全局快捷键（默认 `⌃⌘L`，可在「快捷键设置」中自定义，同时兼容 Codex 的 `⌘L`）与背单词模式（`⌘R`）。
