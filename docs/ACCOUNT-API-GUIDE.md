# 房贷和信用卡调用规则

本文对应尚未部署的本地新版代码。公网 baseURL 为 `https://124.222.78.245/financial-api`，本机直连为 `http://localhost:8081/api`（端口以运行配置为准）。两种前缀不可叠加。请求使用 `Authorization: Bearer <accessToken>`，JSON 请求使用 `Content-Type: application/json`。登录不带 Token。

| 操作 | Method | baseURL 后的路径 |
| --- | --- | --- |
| 创建账户 | POST | /accounts |
| 修改账户 | PUT | /accounts/{id} |
| 账户列表 | GET | /accounts |
| 账户详情 | GET | /accounts/{id} |

响应使用现有 `{code,message,data}` 包装，账户字段位于 data 中。金额单位为元，允许 JSON 数字或十进制字符串，非负、最多两位小数。账户字段更新时省略保留原值；账户类型不可修改。不要将整个列表响应原样作为修改请求。

## 房贷

创建示例（登记日为 2026-12-19）：

```json
{
  "name": "房贷",
  "type": "MORTGAGE",
  "openingBalance": 0,
  "openingDebt": 0,
  "openingDate": "2026-12-19",
  "mortgageStartDate": "2026-01-20",
  "loanPeriods": 240,
  "installmentAmount": "3000.00"
}
```

- `mortgageStartDate`：首期应还日期，与会计期初日期独立。
- `loanPeriods`：总期数，1～1200。
- `installmentAmount`：固定每期还款金额。
- `remainingPeriods`：后端计算，客户端不必传；即使传入也以计算值为准。
- `remainingLoan`：创建时可选；不传按剩余期数 × 月供计算，传入则作为实际期初负债。`openingDebt` 会被该金额覆盖。
- `openingDate`：当前接口仍要求提供合法且不晚于今天的日期；新自动房贷最终由后端使用登记当天作为基准，不追扣登记前的期数。

列表、详情返回 `mortgageStartDate`、`repaymentEndDate`、`remainingPeriods`、`remainingLoan`、`debt`、`netAssets` 等。上述示例当日剩余 229 期、余额 687000 元、截止日 2045-12-20。

北京时间还款日当天不扣，次日默认已还。原日期在该月不存在时用月末，下一月恢复原日。每日 00:01 重算，查询列表、详情也即时补算。负债每期减月供，最低为 0；金额取实际 debt，不以期数再次估算。自动扣减不扣其他资产账户、不生成收入或支出流水。

本期手动转入或收入（上一应还日之后至本期应还日，含本期日）抵扣本期自动还款额度。重复查询不重复扣款；手动流水修改或删除后重算。跨期补记需填写对应实际还款日期。

旧房贷无 `mortgageStartDate` 时仍为手动模式。PUT 提交首期日期可启用，从启用日开始扣减，不追扣历史。启用后首期日期、总期数、月供及期初基准不可修改；剩余期数和剩余金额用于只读展示。可通过 `PUT /accounts/{id}` 提交 `{"name":"新名称"}` 修改名称。

## 信用卡

创建示例：额度 10000、剩余 8000，默认欠款 2000，净资产 -2000。

```json
{
  "name": "信用卡",
  "type": "CREDIT_CARD",
  "openingDate": "2026-12-19",
  "creditLimit": "10000.00",
  "availableCredit": "8000.00",
  "openingBalance": 0,
  "openingDebt": "2000.00",
  "billDay": 10,
  "repaymentDay": 28
}
```

- 新增 `creditLimit`：信用卡总额度，支持创建、编辑、列表和详情回显；旧数据允许为空。
- `availableCredit`：剩余额度。两者均有值时，剩余额度不能超过总额度；额度字段仅信用卡可用。
- 前端默认计算 `net = availableCredit - creditLimit`，允许手动修改。保存时 `openingBalance = max(net, 0)`、`openingDebt = max(-net, 0)`。
- 表单删除“期初待还负债”输入项，但请求仍保留 `openingDebt` 字段作为记账基准。后端不会用额度差覆盖用户手动金额。
- 例如用户把净资产改为 -1500，应提交 `openingBalance: 0, openingDebt: 1500`，额度仍可为 10000/8000。
- `netAssets` 为后端返回的当前净资产，不接受其作为写入字段。已有流水时，修改期初资产负债会重算当前余额，不代表直接把当前净资产设为输入值。
- PUT 只改额度时省略期初金额，原负债保留；若希望同步修改记账基准，明确提交上述两个金额字段。
- `billDay`、`repaymentDay` 可选，范围 1～31。信用卡额度是登记信息，不随消费或还款流水自动更新；房贷自动还款不适用于信用卡。

## 部署

已有数据库先执行 `docs/database/add-mortgage-schedule.sql` 和 `docs/database/add-credit-limit.sql`（各一次），再部署后端和前端。当前代码尚未部署，旧服务不支持完整规则。
