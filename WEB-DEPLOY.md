# 累累单词本 Web 版

安卓和 Mac 共用同一个词库。Web 前端位于 `web/`，独立的 Node.js API 位于 `server/`。

## 部署

从仓库根目录构建 `Dockerfile`。服务监听容器的 `8080` 端口，`GET /healthz` 用于健康检查。为 `/data` 挂载持久卷并确保容器用户可写。使用当前网页或安卓客户端时，为后端设置 `WORDBOOK_ACCESS=public`，客户端可以直接调用词库接口。对外用 HTTPS 反向代理到容器端口。

默认部署由 API 进程提供 Web 静态文件，浏览器和 API 共用一个域名。要独立部署，给 API 设置 `SERVE_WEB=0` 和 `WEB_ORIGIN`（前端的完整 HTTPS origin），将 `web/` 发布到静态托管，再修改 `index.html` 的 `wordbook-api` 元标签为 API 的 HTTPS origin。单独部署时，API 域名需能从安卓设备访问。

当前 CI/CD 的独立前端使用 `deploy/Dockerfile.web`，入口是 `https://public-leilei.ryuryu.fun:8081/`。前端容器通过共享 Docker 网络将同域 `/api/` 请求代理到后端。

用 Node.js 24 本地运行时，设置 `WORDBOOK_ACCESS=public` 和 `HOST=127.0.0.1`，然后从仓库根目录执行 `node server/index.mjs`。可用 `DATABASE_PATH` 指定 SQLite 文件位置。

给后端设置 `AI_GATEWAY_TOKEN` 可启用 AI 释义。后端通过 `https://public-ai.ryuryu.fun:8081` 调用网关中的 `command-code/deepseek/deepseek-v4-flash` 模型。AI 密钥只需配置在后端。

## 从 Mac 迁移词库

在 Web 版的“管理”里导入现有 Mac 单词本 JSON。支持新版的 `{ words, categories }` 和旧版词条数组。同名词条会被跳过，原有数据保留。导入后的数据可在安卓和 Mac 的浏览器中共享。原 Mac 原生客户端继续使用其本地文件。网页支持手动编辑释义和导入已有释义。

## 接口

公开访问模式的 API 请求可直接访问。启用口令保护时，服务端需通过 `WORDBOOK_TOKEN` 配置至少 24 个字符的随机口令，客户端使用 `Authorization: Bearer <WORDBOOK_TOKEN>` 调用词库接口。写入请求使用 `application/json`。

| 请求 | 用途 |
| --- | --- |
| `GET /api/words` | 列出词条，可传 `q`、`category` 和 `familiarity` |
| `POST /api/words` | 保存 `{text, categoryID?, explanation?}`，重复词返回已有词条 |
| `PATCH /api/words/{id}` | 更新 `categoryID`、`familiarity` 或 `explanation` |
| `POST /api/words/{id}/explanation` | 生成并保存 AI 释义，已有释义时直接返回 |
| `DELETE /api/words/{id}` | 删除词条 |
| `GET /api/categories` | 列出分类 |
| `POST /api/categories` | 保存分类 `{name}` |
| `PATCH /api/categories/{id}` | 更新分类名称 `{name}` |
| `DELETE /api/categories/{id}` | 删除分类并将关联词条改为未分类 |
| `POST /api/import` | 导入 Mac 的 JSON 词库 |

`familiarity` 支持 `unmarked`、`unfamiliar` 和 `familiar`。释义格式为 `{pronunciation, meanings, usage, examples}`，其中 `meanings` 为字符串数组，`examples` 为 `{sentence, translation}` 对象数组。
