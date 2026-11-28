#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
[[ $EUID == 0 ]] || { echo '请以 root 执行'; exit 1; }
source ./project.conf
[[ $APP_NAME =~ ^[a-z][a-z0-9-]{0,30}$ ]]
[[ $DEPLOY_USER =~ ^[a-z_][a-z0-9_-]*$ ]]
[[ $JAVA_MAJOR =~ ^[0-9]+$ && $PORT =~ ^[0-9]+$ ]]
(( PORT > 0 && PORT < 65536 ))
[[ $JAVA_BIN =~ ^/[a-zA-Z0-9/._-]+$ && -x $JAVA_BIN ]]
[[ $HEALTH_PATH =~ ^/[a-zA-Z0-9/_-]*$ ]]
for cmd in systemctl curl flock useradd install; do command -v "$cmd" >/dev/null; done
id "$DEPLOY_USER" >/dev/null
version=$("$JAVA_BIN" -version 2>&1)
[[ $version == *"version \"$JAVA_MAJOR."* ]] || { echo "Java 版本不匹配：$version"; exit 1; }
id "$APP_NAME" >/dev/null 2>&1 || useradd --system --no-create-home --shell /sbin/nologin "$APP_NAME"
BASE=/www/wwwroot/finacial-management
install -d -o root -g root -m 755 "$BASE" "$BASE/releases"
install -d -o "$DEPLOY_USER" -g root -m 700 "$BASE/incoming"
install -d -o "$APP_NAME" -g root -m 750 "$BASE/logs"
install -d -o root -g root -m 755 /etc/java-apps
if [[ ! -e /etc/java-apps/$APP_NAME.env ]]; then
  install -o root -g root -m 600 application.env.example "/etc/java-apps/$APP_NAME.env"
fi
# 服务及部署配置均由 root 控制，避免部署用户改写提权脚本。
install -o root -g root -m 600 project.conf "/etc/java-apps/$APP_NAME.conf"
install -o root -g root -m 755 deploy.sh "/usr/local/sbin/deploy-$APP_NAME"
cat > "/etc/systemd/system/$APP_NAME.service" <<UNIT
[Unit]
Description=$APP_NAME
After=network.target
[Service]
User=$APP_NAME
WorkingDirectory=$BASE/releases
EnvironmentFile=/etc/java-apps/$APP_NAME.env
Environment=LOG_FILE=$BASE/logs/backend.log
ExecStart=$JAVA_BIN -jar $BASE/releases/app.jar --server.port=$PORT
Restart=on-failure
RestartSec=5
NoNewPrivileges=true
[Install]
WantedBy=multi-user.target
UNIT
if [[ $DEPLOY_USER != root ]]; then
  command -v visudo >/dev/null
  rule=$(mktemp)
  printf '%s ALL=(root) NOPASSWD: /usr/local/sbin/deploy-%s ""\n' "$DEPLOY_USER" "$APP_NAME" > "$rule"
  visudo -cf "$rule"
  install -o root -g root -m 440 "$rule" "/etc/sudoers.d/java-$APP_NAME"
  rm -f "$rule"
fi
systemctl daemon-reload
systemctl enable "$APP_NAME"
echo "初始化完成。请编辑 /etc/java-apps/$APP_NAME.env 中的真实配置，然后发布。未启动服务。"
