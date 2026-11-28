# Java 项目部署模板

适用于 Maven 构建的可执行 Spring Boot JAR、systemd Linux 服务器。复制本目录到新项目的 deploy/。此模板独立于现有 ga-backend 部署，不会修改其工作流。

## 1. 每台服务器准备一次

安装对应 Java 运行时以及 curl、flock、systemd、Python 之外无需其他脚本运行时。非 root 部署需要 sudo/visudo。安装命令随发行版而异。用 Java 的绝对路径执行 `-version` 确认版本。

准备 SSH 部署账号、密钥及已核验的服务器主机指纹。部署账号须有 SSH 登录能力。项目运行账号由初始化脚本创建，不能用作 SSH 部署账号。

## 2. 每个项目初始化一次

编辑 project.conf：项目名、Java 主版本和绝对路径、未被占用的端口、健康检查路径、SSH 部署用户。配置文件是 Bash 代码，仅使用可信内容。不同项目必须使用不同项目名和端口。健康接口需要应用实际提供，默认要求 Spring Boot Actuator，且本机可无认证访问。

在本地上传整个目录（替换主机地址）：

```bash
scp -r deploy root@SERVER:/tmp/order-api-setup
ssh root@SERVER
```

以下在服务器 root 终端执行：

```bash
bash /tmp/order-api-setup/setup.sh
vi /etc/java-apps/order-api.env
```

填写真实数据库配置及密钥；按应用需要增删变量。`openssl rand -hex 32` 可生成密钥。不要提交真实 env 文件。初始化重复执行不会覆盖已有 env 文件，但会更新服务和发布脚本；不会自动重启正在运行的服务。修改端口后，在下一次发布时生效。

数据库必须预先存在且账号可连接。需要域名/HTTPS 时另外配置反向代理。数据库迁移和备份需要项目自行安排；JAR 回滚不回滚数据库。

## 3. 配置 GitHub 自动发布

复制 deploy.yml 为仓库的 `.github/workflows/deploy.yml`，避免与原有部署工作流重复启用。

模板默认 main 分支、Java 17、项目 order-api、构建产物 target/app.jar。修改工作流内两个 order-api，以及 Java 版本和构建产物路径以匹配项目。建议在 Maven 的 build 中配置 `<finalName>app</finalName>`，并确保 Spring Boot 插件生成可执行 JAR；否则同步修改 artifact 上传路径和 scp 文件名。多模块/Gradle 项目需自行调整构建命令与产物路径。

GitHub 创建 production Environment，填写 Secrets：

| Secret | 内容 |
| --- | --- |
| SSH_HOST | 服务器地址 |
| SSH_PORT | SSH 端口，例如 22 |
| SSH_USER | 与 DEPLOY_USER 一致 |
| SSH_PRIVATE_KEY | 对应账号的 SSH 私钥 |
| SSH_KNOWN_HOSTS | 经可信渠道核验的 known_hosts 内容 |

将对应公钥配置到部署用户的 authorized_keys。推送 main 或手动运行工作流即可发布。PR 只构建测试。部署会保留上一份 JAR，启动失败后尝试恢复并再次验证健康状态。首次发布失败没有可恢复版本，会停止服务。

同一服务只能由一个发布工作流管理；不要并行手动上传 incoming.jar。发布锁防止脚本并发，但不锁定外部 scp 上传。

## 4. 排查

以下在服务器执行，将 order-api 替换为项目名：

```bash
systemctl status order-api --no-pager
journalctl -u order-api -n 80 --no-pager
curl --fail http://127.0.0.1:8081/actuator/health
```

不要将含凭据的日志公开。Java 升级后若绝对路径改变，修改 project.conf 并重新执行 setup.sh，再发布。
