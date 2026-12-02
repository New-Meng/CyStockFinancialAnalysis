# CyStockFinancialAnalysis

A 股财务数据分析项目，由两个服务组成：

| 目录 | 技术栈 | 职责 |
| --- | --- | --- |
| [AKShareService](./AKShareService) | Python 3.13 · FastAPI · akshare | 数据采集：从各大数据源爬取后统一成 HTTP + JSON 输出 |
| [StocktKtService](./StocktKtService) | Kotlin · Spring Boot 2.6 · MyBatis · MySQL | 业务服务：调用 AKShareService 取数，整形后落库 |

数据流向很简单，一条直线：

```
数据源（同花顺 / 腾讯 / 东方财富 …）
        ↓  akshare
AKShareService   :8000   ← 采集 + 清洗成统一 JSON
        ↓  HTTP
StocktKtService  :8099   ← 业务整形 + 幂等写入
        ↓  MyBatis
MySQL  stock 库（宿主机 3308）
```

---

## AKShareService：股票数据爬取服务

基于 [akshare](https://akshare.akfamily.xyz/) 封装，把多个数据源的原始结果清洗成统一 JSON：

| 数据源 | 采集内容 |
| --- | --- |
| 同花顺 | 关键财务指标（按报告期）、历史分红送配 |
| 腾讯 | A 股日线行情（支持不复权 / 前复权 / 后复权） |
| 东方财富 | 股东户数统计 |
| akshare 汇总 | A 股 + 沪深 B 股代码名称列表（含交易所信息） |

接口一览，统一前缀 `/api/v1`，完整文档见启动后的 `/docs`：

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/health` | 健康检查 |
| GET | `/stocks/get-stock-list` | 获取股票列表（A 股 + 沪深 B 股） |
| GET | `/stocks/stock-data-single` | 获取关键财务指标 |
| GET | `/stocks/get-share-out-bonus` | 获取历史分红数据 |
| GET | `/stocks/get-stock-price` | 获取指定时间的股价 |
| GET | `/stocks/get-shareholder-total` | 获取股东户数 |

启动方式（需要 Python 3.13 与 [uv](https://docs.astral.sh/uv/)）：

```bash
cd AKShareService
uv sync
uv run uvicorn app.main:app --host 127.0.0.1 --port 8000 --reload
```

启动后访问 http://127.0.0.1:8000/docs 查看并调试接口。

---

## StocktKtService：业务服务

当前做两件事：**把 AKShareService 的股票名单同步到本地库**，以及**按股票代码把股东户数、
日线行情、关键指标、历史分红拉回来落库**，全部按业务主键幂等写入。
上游每次返回的是全量快照，所以「增量」靠 `INSERT ... ON DUPLICATE KEY UPDATE` 实现——
code 不存在则新增，已存在则只更新名称/类型/交易所，本次没返回的旧代码保持不动。
同一份数据重复同步不会产生重复行。

### 接口一览

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/v1/sys/kt/health` | 健康检查 |
| POST | `/api/v1/reptile/sync-stock-list` | 全量同步股票代码名称映射，返回条数 / 批次数 / 耗时 |
| POST | `/api/v1/reptile/sync-shareholder-total?symbol=600519` | 同步股东户数 → `stock_shareholder_total` |
| POST | `/api/v1/reptile/sync-stock-price?symbol=600519&startDate=2025-01-01&endDate=2025-12-31&adjust=` | 同步区间日线行情 → `stock_price_daily` |
| POST | `/api/v1/reptile/sync-stock-indicator?symbol=600519` | 同步关键指标长表 → `stock_financial_indicator` |
| POST | `/api/v1/reptile/sync-share-out-bonus?symbol=600519` | 同步历史分红 → `stock_share_out_bonus` |
| GET | `/api/v1/reptile/single-stock` | 单只股票主营信息（**仍是 mock**，固定返回 `true`） |

统一响应结构由 `GlobalResponseAdvice` 自动包装成 `ApiResult`，Controller 只返回业务对象：

```json
{ "code": 200, "success": true, "message": "OK", "data": { ... } }
```

Swagger UI：http://localhost:8099/swagger-ui.html

### 代码结构

按「业务域」垂直分包，一个域内 controller / service / model / mybatis 路径对称：

```
controller/reptilecall   ← 路由，只做参数接收
service/reptilecall      ← 编排：调上游 → 整形 → 分批落库
client/                  ← 调 AKShareService 的 HTTP 客户端
model/reptilecall        ← 三方报文模型 + 对外的请求/响应 DTO
mybatis/entity           ← 表实体
mybatis/mapper           ← Mapper 接口
resources/mappers        ← Mapper XML（classpath:mappers/**/*.xml 递归扫描）
common/                  ← 统一响应、全局异常、错误码、连接池等横切能力
```

### 关键约定

- **实体不外泄**：`mybatis/entity` 只给 Mapper 用，对外一律走 `model/` 下的 DTO。
- **外部调用不包事务**：HTTP 读超时 20s，一旦包进 `@Transactional` 会长时间占住连接（Hikari 池 10 个）。
  现在是「先调上游拿全量 → 再分批写库」，每批 500 条，单条 multi-values INSERT 本身原子。
- **错误码区分责任方**：上游挂了返回 `502 UPSTREAM_ERROR`，不与自己内部异常的 `500` 混淆；
  三方返回的原始 msg 只进日志，不拼进对外 message。
- **单机互斥**：同步是重操作，用 `AtomicBoolean` 防止重复触发；多实例部署时需换分布式锁。

### 本地启动

前置：MySQL 8.0 与 AKShareService（8000）都已就绪。

```bash
cd StocktKtService
mvn spring-boot:run
```

数据库连接在 `src/main/resources/application.properties` 中配置（默认 `localhost:3308/stock`），
建表脚本见 [StocktKtService/建表sql/stock.sql](./StocktKtService/建表sql/stock.sql)。
`stock_code_name` 表上的 `uk_code` 唯一索引是幂等落库的前提，不能省。

四张数据表同理，各自的唯一索引就是幂等键：

| 表 | 幂等键 | 说明 |
| --- | --- | --- |
| `stock_shareholder_total` | `(code, end_date)` | 股东户数，一个统计截止日一条 |
| `stock_price_daily` | `(code, trade_date, adjust)` | 日线行情；`adjust` 必须进键，否则前复权/不复权互相覆盖 |
| `stock_financial_indicator` | `(code, report_date, metric_name)` | 关键指标长表（报告期 × 指标），透视宽表在查询侧做 |
| `stock_share_out_bonus` | `(code, report_period)` | 历史分红；`report_period` 是文本，三方混格式 |
