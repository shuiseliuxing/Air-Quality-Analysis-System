# AQAS 云服务器 Docker 部署指南

整套服务由 4 个容器组成，**仅对外暴露前端 HTTP 端口（默认 80）**，后端 `8080`、PostgreSQL `5432`、Valkey `6379` 均仅在 Docker 内网互通：

- `frontend`：`nginx:1.27-alpine`（托管 Vue 3 构建产物，代理 `/api/` 并针对 SSE 流式接口关闭缓冲）
- `backend`：`eclipse-temurin:21-jre-noble`（运行 Spring Boot JAR，内置 `tesseract-ocr` + 简体中文包）
- `postgres`：`pgvector/pgvector:pg18`（首次启动自动执行 `AQAS/database.sql`）
- `valkey`：`valkey/valkey:8-alpine`（开启密码校验与 AOF 持久化）

---

## 一、本地构建并导出镜像（Windows）

先启动 **Docker Desktop**，确认云服务器架构为 `x86_64 / amd64`（如为 ARM 服务器，将下面 `--platform linux/amd64` 改为 `linux/arm64`）。

在项目根目录的 PowerShell 中执行：

```powershell
# 1. 重新打包前后端产物（修改代码后需要重跑）
mvn.cmd -f AQAS\pom.xml -DskipTests package
npm.cmd --prefix aqas-frontend run build

# 2. 构建业务镜像（若不需要扫描件 PDF 的 OCR，可追加 --build-arg INSTALL_OCR=false 缩小镜像体积）
docker build --platform linux/amd64 -t aqas-backend:latest ./AQAS
docker build --platform linux/amd64 -t aqas-frontend:latest ./aqas-frontend

# 3. 导出并 gzip 压缩为标准 .tar.gz（不传源码，docker load -i 可直接读取）
docker save -o aqas-app-images.tar aqas-backend:latest aqas-frontend:latest
$in=[IO.File]::OpenRead("$PWD\aqas-app-images.tar");$out=[IO.File]::Create("$PWD\aqas-app-images.tar.gz");$gz=New-Object IO.Compression.GZipStream($out,'Optimal');$in.CopyTo($gz);$gz.Dispose();$out.Dispose();$in.Dispose();Remove-Item aqas-app-images.tar
```

> **提示：** 如果云服务器拉取 Docker Hub 较慢，基础镜像也可在本地一并拉取并按同样方式导出压缩为 `aqas-infra-images.tar.gz`：
> ```powershell
> docker pull --platform linux/amd64 pgvector/pgvector:pg18
> docker pull --platform linux/amd64 valkey/valkey:8-alpine
> docker save -o aqas-infra-images.tar pgvector/pgvector:pg18 valkey/valkey:8-alpine
> ```

---

## 二、准备阿里云服务器环境（2核2G / Alibaba Cloud Linux & yum 系）

> 注：Alibaba Cloud Linux 直接执行 Docker 官方一键脚本可能因系统 ID 不识别而失败，改用阿里云镜像源安装 `docker-ce` 更稳妥。

1. **先确认系统版本：**
   ```bash
   cat /etc/os-release
   ```
2. **安装 Docker 与 Compose 插件**（已安装可跳过）：
   ```bash
   sudo yum install -y yum-utils
   sudo yum-config-manager --add-repo https://mirrors.aliyun.com/docker-ce/linux/centos/docker-ce.repo
   # 若为 Alibaba Cloud Linux 3，需要把 repo 里的 $releasever 锁到 8（CentOS 8 兼容源）
   sudo sed -i 's/$releasever/8/g' /etc/yum.repos.d/docker-ce.repo
   sudo yum makecache
   sudo yum install -y docker-ce docker-ce-cli containerd.io docker-compose-plugin
   sudo systemctl enable --now docker
   docker compose version
   ```
   *(若你是 Alibaba Cloud Linux 2，把上面 `8` 改为 `7`；若报错找不到兼容包，也可先试 `sudo yum install -y dnf-plugin-releasever-adapter` 或安装 `docker` 自带包。)*
3. **2核2G 强烈建议开启 2GB Swap**（避免 PDFBox / Tesseract OCR 识别扫描件时触发 OOM）：
   ```bash
   free -h
   sudo fallocate -l 2G /swapfile
   sudo chmod 600 /swapfile
   sudo mkswap /swapfile
   sudo swapon /swapfile
   echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab
   ```
4. **创建部署目录：**
   ```bash
   sudo mkdir -p /opt/aqas/AQAS /opt/aqas/secrets /opt/aqas/data/uploads
   sudo chown -R $USER:$USER /opt/aqas
   ```
5. **阿里云安全组放行：** 在 ECS 控制台 → 安全组 → 入方向，放行 TCP `80`（或你自定义的 `HTTP_PORT`，授权对象 `0.0.0.0/0`）；**不要**对外放行 `5432`、`6379`、`8080`。如果系统启用了 `firewalld`（`sudo systemctl status firewalld`），也放行一下：
   ```bash
   sudo firewall-cmd --permanent --add-port=80/tcp
   sudo firewall-cmd --reload
   ```

---

## 三、上传文件到云服务器

在本地项目根目录执行 `scp`（将 `root@你的服务器IP` 替换为实际登录信息）：

```powershell
scp aqas-app-images.tar.gz aqas-infra-images.tar.gz docker-compose.yml .env.docker.example root@你的服务器IP:/opt/aqas/
scp AQAS\database.sql root@你的服务器IP:/opt/aqas/AQAS/database.sql
scp AQAS\.secrets\qweather-ed25519-private.pem root@你的服务器IP:/opt/aqas/secrets/qweather-ed25519-private.pem
```

---

## 四、导入镜像并启动

SSH 登录到云服务器后执行：

```bash
cd /opt/aqas

# 1. 导入全部镜像（docker load 支持直接读取 .tar.gz；导入完可删掉 tar.gz 省磁盘空间）
docker load -i aqas-app-images.tar.gz
docker load -i aqas-infra-images.tar.gz
rm -f aqas-app-images.tar.gz aqas-infra-images.tar.gz

# 2. 保护和风私钥权限
chmod 700 secrets
chmod 600 secrets/qweather-ed25519-private.pem

# 3. 填写环境变量（参考本地 AQAS/.env 填入真实密钥与强密码）
cp .env.docker.example .env
chmod 600 .env
nano .env   # 或 vim .env

# 4. 后台启动全部服务
docker compose up -d

# 5. 查看容器状态与后端启动日志
docker compose ps
docker compose logs -f backend
```

看到 `Started AqasApplication` 且 `aqas-postgres` / `aqas-valkey` 为 `healthy` 后，浏览器访问 `http://你的服务器IP` 即可打开系统。

> **注意：** `database.sql` 只会在 `./data/postgres` 为空（首次初始化）时自动执行；`vector_store` 向量表由 Spring AI 在后端首次启动时自动创建。

---

## 五、初始化管理员账号与安全提醒

1. 先在网页注册页注册你自己的账号（例如 `admin`）。
2. 在服务器上将其提权为 `ADMIN`，然后**在网页退出重新登录**以刷新前端路由角色（无需重启容器）：
   ```bash
   cd /opt/aqas
   source .env
   docker compose exec postgres psql -U "$DB_USERNAME" -d "$DB_NAME" \
     -c "UPDATE users SET role = 'ADMIN' WHERE username = 'admin';"
   ```
3. `database.sql` 内置了审核员演示账号 `audit`（默认密码 `audit123`），公网部署后请及时用管理员后台**重置密码或禁用**。

---

## 六、部署后验收清单

- [ ] 打开首页可正常登录/注册，刷新子路由（如 `/history`）不报 404
- [ ] 智能对话与数据分析呈逐字流式输出（若整段卡住后一次性出现，说明外层还有一层反代未关闭 `proxy_buffering`）
- [ ] 上传示例 CSV 并执行分析，ECharts 图表与国标统计正常显示
- [ ] 对话/分析能拉取到所在城市的和风实时天气（否则排查 `secrets/qweather-ed25519-private.pem` 挂载与 `.env` 中 `QWEATHER_*`）
- [ ] 管理员/审核员上传知识库文档后状态变为已完成（`status=1`），并在检索测试中命中

---

## 七、日常运维命令

```bash
# 查看日志
docker compose logs -f --tail=100 backend

# 重启单个服务（修改 .env 后需用 up -d 重建容器生效）
docker compose up -d backend

# 后续代码更新：本地重新构建导出 tar -> scp 上传 -> 服务器执行：
docker load -i aqas-app-images.tar
docker compose up -d frontend backend

# 备份 PostgreSQL 数据
source .env
docker compose exec -T postgres pg_dump -U "$DB_USERNAME" "$DB_NAME" > backup_$(date +%F).sql
```

*(如后续绑定了域名，建议在宿主机安装 Caddy 或 Nginx 签发 Let's Encrypt HTTPS 证书，并将 `.env` 中的 `HTTP_PORT` 改为 `127.0.0.1:8088` 后反代过去，记得在外层反代同样对流式路径关闭 `proxy_buffering`。)*
