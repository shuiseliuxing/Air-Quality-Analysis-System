# AQAS — 空气质量数据融合预警系统

基于 Spring Boot 3 + Vue 3 的前后端分离项目。用户上传室内空气质量检测数据后，系统按国家标准计算空气质量指数（AQI）与污染等级，结合室外实时天气和用户个人情况，由 AI 生成分析报告与健康建议，并提供带知识库引用来源的智能问答。

## 功能概览

- **数据上传与解析**：支持 Excel / CSV 数据文件，自动识别字段映射并批量入库。
- **空气质量分析**：依据 HJ 633-2012、GB 3095-2012 等标准计算 IAQI / AQI、超标率与健康风险等级，使用 ECharts 展示统计图表。
- **智能对话**：接入 DeepSeek 大模型，支持 SSE 流式输出；基于 Spring AI + pgvector 实现知识库检索增强问答（支持 PDF / Word / 扫描件 OCR），回答附带引用来源。
- **个性化记忆**：自动提取用户健康关注点、居住环境等信息形成个人档案，用于生成更贴合个人情况的建议。
- **融合预警报告**：综合室内监测数据、室外实时天气与用户记忆生成日报，支持手动、每日登录、定时任务三种触发方式，并带每日配额与订阅控制。
- **管理端**：用户管理、知识库管理、内容审核、操作日志、系统参数配置。
- **安全与稳定性**：Spring Security + JWT 鉴权，普通用户 / 审核员 / 管理员三种角色；Redis 缓存、接口限流与调用配额；AI 服务异常自动降级。

## 技术栈

| 层次 | 技术 |
| --- | --- |
| 后端 | Java 21、Spring Boot 3.4、Spring Security、MyBatis-Plus、Spring AI |
| 数据库 | PostgreSQL 18 + pgvector |
| 缓存 | Redis（Valkey） |
| AI 能力 | DeepSeek 对话与分析、阿里云百炼 Embedding、和风天气 API |
| 文档处理 | Apache POI、OpenCSV、Apache Tika、Tesseract OCR |
| 前端 | Vue 3、Vite、Element Plus、Pinia、Vue Router、ECharts |
| 部署 | Docker Compose、Nginx、SSE 流式输出 |

## 目录结构

```
.
├── AQAS/                  # 后端（Spring Boot）
│   ├── src/               # 源码与测试
│   ├── database.sql       # 数据库建表与初始化脚本
│   ├── Dockerfile
│   └── .env.example       # 本地运行环境变量示例
├── aqas-frontend/         # 前端（Vue 3 + Vite）
│   ├── src/
│   ├── nginx.conf
│   └── Dockerfile
├── docker-compose.yml     # 一键编排 frontend / backend / postgres / valkey
├── .env.docker.example    # Docker 部署环境变量示例
└── DEPLOY.md              # 云服务器部署指南
```

## 快速开始

### 方式一：Docker Compose 部署

```bash
cp .env.docker.example .env    # 填入数据库/Redis 密码、JWT 密钥、API Key 等
# 将和风天气 Ed25519 私钥放到 ./secrets/qweather-ed25519-private.pem
docker compose up -d
```

详细步骤（构建镜像、云服务器部署、初始化管理员）见 [DEPLOY.md](DEPLOY.md)。

### 方式二：本地开发

后端：

```bash
cd AQAS
cp .env.example .env           # 填入真实配置
./start-backend.sh             # Windows 可先手动加载环境变量后执行 mvn spring-boot:run
```

前端：

```bash
cd aqas-frontend
npm install
npm run dev
```

前端默认代理 `/api` 到 `http://localhost:8080`。

## 环境变量

所有密钥均通过环境变量注入，仓库不包含任何真实密钥。需要配置的项包括：

- 数据库：`DB_URL`、`DB_USERNAME`、`DB_PASSWORD`
- Redis：`REDIS_URL`
- 鉴权：`JWT_SECRET`
- AI：`DASHSCOPE_API_KEY`、`DEEPSEEK_API_KEY`
- 和风天气：`QWEATHER_API_HOST`、`QWEATHER_KID`、`QWEATHER_ISS`、`QWEATHER_SUB`、`QWEATHER_PRIVATE_KEY_PATH`

> 切勿将 `.env`、私钥文件或上传数据提交到仓库。
>
> `database.sql` 内置了用于演示的审核员账号 `audit`（默认密码 `audit123`），正式部署后请及时重置密码或禁用。
