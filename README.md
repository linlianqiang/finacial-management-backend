# 有数 · Java 基础后端

基于 `assets/preview.html` 的微信小程序场景，已实现微信登录与退出、账本、账户、流水、转账/还款、月度/年度统计、共享邀请与成员、默认账本与主题、反馈，共 35 个接口。静态设计稿尚未连接后端。

完整字段、权限与业务规则见 [API 对接文档](docs/API.md)，直接请求示例见 [业务 API 请求集合](assets/finance-api.http) 和 [登录请求集合](assets/auth-api.http)。

技术栈：Java 17+、Spring Boot 3.5.16、Maven、Spring JDBC、H2 文件数据库。默认数据库文件位于 `data/`，重启保留用户与会话，适用于本地开发及单实例验证。

## 启动

```bash
export WECHAT_APP_ID='你的小程序 AppID'
export WECHAT_APP_SECRET='你的小程序 AppSecret'
mvn spring-boot:run
```

默认地址 `http://localhost:8080`。可通过 `SERVER_PORT` 修改端口，通过 `DB_PASSWORD` 设置数据库密码。环境变量由运行环境注入，项目不自动读取 `.env`。未配置微信凭证时项目仍可启动，登录返回 HTTP 503，不会伪造登录成功。

```bash
mvn test
mvn package
java -jar target/financial-management-backend-0.0.1-SNAPSHOT.jar
```

## API

统一响应：`{"code":"OK","message":"成功","data":...}`。异常使用对应 HTTP 状态码及业务错误码。

| 方法 | 路径 | 说明 | 是否需要 Token |
| --- | --- | --- | --- |
| POST | `/api/auth/wechat/login` | 微信小程序 code 登录，首次自动注册 | 否 |
| POST | `/api/auth/logout` | 立即注销当前 Token | 是 |
| GET | `/api/auth/me` | 当前用户资料 | 是 |

### 微信登录

小程序调用 `wx.login` 获取临时 code，立即将其发送给后端，每次登录获取新 code。

```http
POST /api/auth/wechat/login
Content-Type: application/json

{"code":"wx.login 返回的临时 code"}
```

成功示例（Token 和用户 ID 仅为示意）：

```json
{
  "code": "OK",
  "message": "成功",
  "data": {
    "accessToken": "服务端签发的随机Token",
    "tokenType": "Bearer",
    "expiresIn": 604800,
    "expiresAt": "2026-11-19T12:00:00Z",
    "user": {"id": "用户UUID", "nickname": "微信用户"}
  }
}
```

仅信任服务端通过微信 code2Session 换取的 OpenID，不接受前端指定身份。登录本身不提供微信头像、昵称或手机号，当前昵称为默认值。AppSecret、session_key、OpenID 均不返回前端。此实现为小程序登录，不是公众号网页授权或网站扫码登录。

### 当前用户与退出

```bash
curl http://localhost:8080/api/auth/me \
  -H 'Authorization: Bearer 替换为accessToken'

curl -X POST http://localhost:8080/api/auth/logout \
  -H 'Authorization: Bearer 替换为accessToken'
```

退出成功：`{"code":"OK","message":"成功","data":null}`。服务端删除当前会话，前端同时清理本地 Token；其他设备或其他登录会话不受影响。重复使用已退出的 Token（包括重复退出）返回 401。退出不撤销微信侧授权，也不删除用户数据。

Token 默认固定有效期 7 天，不自动续期；过期后重新调用 `wx.login`。请求头统一使用 `Authorization: Bearer <accessToken>`，不支持 URL 参数或 Cookie 登录。数据库仅保存 SHA-256 Token 摘要，每小时清理过期会话。

| HTTP | code | 处理方式 |
| --- | --- | --- |
| 400 | INVALID_REQUEST | 检查 JSON；code 必填且至多 256 字符 |
| 401 | WECHAT_CODE_INVALID | 重新调用 wx.login |
| 401 | UNAUTHORIZED | 清理本地 Token 并重新登录 |
| 429 | WECHAT_RATE_LIMITED | 稍后重试 |
| 502 | WECHAT_UNAVAILABLE | 微信响应异常或网络失败，稍后重试 |
| 503 | WECHAT_NOT_CONFIGURED | 配置服务端微信凭证 |
| 500 | INTERNAL_ERROR | 服务内部异常 |

## 小程序对接示例

```javascript
const baseUrl = 'https://你的后端域名';
wx.login({
  success({ code }) {
    if (!code) return;
    wx.request({
      url: `${baseUrl}/api/auth/wechat/login`,
      method: 'POST',
      data: { code },
      success(res) {
        if (res.statusCode === 200 && res.data.code === 'OK') {
          wx.setStorageSync('accessToken', res.data.data.accessToken);
        } else {
          wx.showToast({ title: res.data.message || '登录失败', icon: 'none' });
        }
      },
      fail() { wx.showToast({ title: '网络异常', icon: 'none' }); }
    });
  },
  fail() { wx.showToast({ title: '微信登录失败', icon: 'none' }); }
});

function logout() {
  wx.request({
    url: `${baseUrl}/api/auth/logout`,
    method: 'POST',
    header: { Authorization: `Bearer ${wx.getStorageSync('accessToken')}` },
    success(res) {
      if (res.statusCode === 200 || res.statusCode === 401) {
        wx.removeStorageSync('accessToken');
      } else {
        wx.showToast({ title: '退出失败，请重试', icon: 'none' });
      }
    },
    fail() { wx.showToast({ title: '网络异常，请重试', icon: 'none' }); }
  });
}
```

## 目录与验证

- `auth/`：微信客户端、登录服务、会话鉴权、接口。
- `finance/`：记账业务接口、校验模型、权限与事务处理。
- `common/`：响应格式及异常处理。
- `src/main/resources/schema.sql`：用户、会话、账本、账户、流水、邀请、偏好、反馈、审计与防重复提交表初始化；已有登录数据库会追加业务表。
- `src/test/`：使用模拟微信响应及内存数据库验证；不会调用真实微信服务。

业务验证覆盖账户余额和负债、历史流水重算、并发防超扣、转账失败回滚、防重复记账、乐观版本冲突、共享权限、归档与历史保留、统计、偏好和反馈。数据使用整数分存储；账户独立归用户所有，共享账本不会共享私人账户。业务写事务使用数据库锁，适用于当前基础项目规模，扩容建议见 API 文档。

真实联调需要有效的小程序 AppID/AppSecret 和实时 `wx.login` code。上线时配置 HTTPS 和小程序 request 合法域名，并在网关配置登录限流；多实例部署需迁移到共享数据库并采用数据库版本迁移工具。当前不开放跨域浏览器访问或 H2 控制台。

参考：[微信 code2Session 官方文档](https://developers.weixin.qq.com/miniprogram/dev/api-backend/open-api/login/auth.code2Session.html)、[Spring Boot 文档](https://docs.spring.io/spring-boot/3.5/)。
