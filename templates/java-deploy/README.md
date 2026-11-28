# 本项目部署说明

工作流已放在 `.github/workflows/deploy.yml`，推送 main 或手动运行触发发布。

- 服务名：finacial-management
- 部署目录：/www/wwwroot/finacial-management
- Java：17，绝对路径见 project.conf（服务器默认 java 为 11，不能替代）
- 应用端口：8081
- 健康检查：/actuator/health
- 构建产物：target/app.jar
- 日志：/www/wwwroot/finacial-management/logs/backend.log

## 服务器首次初始化

从项目根目录上传部署文件：

```bash
scp -r templates/java-deploy root@124.222.78.245:/tmp/finacial-management-setup
ssh root@124.222.78.245
bash /tmp/finacial-management-setup/setup.sh
vi /etc/java-apps/finacial-management.env
```

填写数据库密码、微信 App ID 和 App Secret。数据库 financial 必须已存在。
初始化不会覆盖已有 env，也不会启动或重启服务。发布脚本管理 systemd 服务，不要在宝塔重复启动同一个 JAR。

## GitHub Environment

创建 production，限制部署分支 main，添加以下 Environment secrets：

| 名称 | 值 |
| --- | --- |
| SSH_HOST | 124.222.78.245 |
| SSH_PORT | 22 |
| SSH_USER | root |
| SSH_PRIVATE_KEY | 已授权 SSH 私钥完整内容 |
| SSH_KNOWN_HOSTS | 已核验的服务器 known_hosts 记录 |

应用密钥保存在服务器 env，不提交到仓库。Environment variables 无需添加。

## 排查

```bash
systemctl status finacial-management --no-pager
journalctl -u finacial-management -n 80 --no-pager
curl --fail http://127.0.0.1:8081/actuator/health
```

发布失败会尝试恢复上一份 JAR；不会回滚数据库变更。域名代理的上游应指向 127.0.0.1:8081。
