#!/usr/bin/env bash
set -euo pipefail
[[ $EUID == 0 && $# == 0 ]]
app=${0##*/deploy-}
[[ $app =~ ^[a-z][a-z0-9-]{0,30}$ ]]
source "/etc/java-apps/$app.conf"
BASE=/www/wwwroot/finacial-management
exec 9>"/run/lock/java-$APP_NAME.lock"
flock -n 9 || { echo '已有发布正在进行'; exit 1; }
[[ -s /etc/java-apps/$APP_NAME.env ]]
if grep -q CHANGE_ME "/etc/java-apps/$APP_NAME.env"; then
  echo '请先填写环境变量文件'; exit 1
fi
cd "$BASE/releases"
[[ -s $BASE/incoming/incoming.jar && ! -L $BASE/incoming/incoming.jar ]]
install -o root -g root -m 644 "$BASE/incoming/incoming.jar" candidate.jar
had_previous=false
if [[ -f app.jar ]]; then cp -p app.jar previous.jar; had_previous=true; fi
mv candidate.jar app.jar
healthy() {
  for ((i=0; i<60; i++)); do
    if systemctl is-active --quiet "$APP_NAME" && curl --fail --silent --max-time 2 "http://127.0.0.1:$PORT$HEALTH_PATH" >/dev/null; then
      return 0
    fi
    sleep 2
  done
  return 1
}
if systemctl restart "$APP_NAME" && healthy; then
  echo '发布成功'; exit 0
fi
echo '新版本启动失败，开始回滚'
if $had_previous; then
  cp -p previous.jar app.jar
  if systemctl restart "$APP_NAME" && healthy; then echo '已恢复上一版本'; else echo '回滚后仍不健康，请检查服务日志'; fi
else
  systemctl stop "$APP_NAME" || true
  echo '首次发布没有旧版本，已停止服务'
fi
exit 1
