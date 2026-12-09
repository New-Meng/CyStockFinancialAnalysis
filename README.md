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

做三件事：**把股票名单同步到本地库**、**按股票代码把四类数据拉回来落库**、
**编排单只全量与全市场批量同步并记账**。所有落库都按业务主键幂等写入。

上游每次返回全量快照，所以「增量」靠 `INSERT ... ON DUPLICATE KEY UPDATE`：code 不存在则新增，
已存在则更新，本次没返回的旧行保持不动，重复同步不产生重复行。
日线额外做了一层增量——库里已覆盖到结束日期就不调上游，没数据则从 2015-01-01 起拉。

### 接口一览

统一前缀 `/api/v1/reptile`，完整参数说明见 Swagger。

**单块接口**（指定一块数据拉一次）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/sync-stock-list` | 全量同步股票代码名称 → `stock_code_name` |
| POST | `/sync-shareholder-total?symbol=600519` | 股东户数 → `stock_shareholder_total` |
| POST | `/sync-share-out-bonus?symbol=600519` | 历史分红 → `stock_share_out_bonus` |
| POST | `/sync-stock-indicator?symbol=600519` | 关键指标长表 → `stock_financial_indicator` |
| POST | `/sync-stock-price?symbol=600519&startDate=&endDate=&adjust=` | 按指定区间同步日线（给什么拉什么） |
| POST | `/stock-price-history?symbol=600519&startDate=&endDate=&adjust=` | 日线**增量**落库：有数据从最近交易日续拉，无数据默认 2015-01-01，已覆盖则不打上游；只返回落库统计 |

**v2 接口**（前缀是 `/api/v2/reptile`，字段口径与 v1 不兼容，各存一张表）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/api/v2/reptile/sync-stock-list` | 调 Python `/api/v2/stocks/get-stock-list`（tushare）→ `stock_code_name_v2`，17 个字段原样落库，按 `ts_code` 幂等 |
| POST | `/api/v2/reptile/sync-stock-indicator?period=20250930` | 单期关键指标（全市场一期）→ `stock_financial_indicator_v2`，按 `(ts_code, end_date)` 幂等 |
| POST | `/api/v2/reptile/sync-stock-indicator/full?startDate=&endDate=` | **全量逐期**：区间展开成报告期（只取季度末）逐期拉，默认 2015-01-01 至今约 47 期；异步执行，立即返回快照 |
| POST | `/api/v2/reptile/sync-stock-indicator/stop` | 停止全量；协作式，当前这一期跑完才停，已入库的期保留 |
| GET | `/api/v2/reptile/sync-stock-indicator/status` | 全量进度快照（start/stop/status 同一结构）；结束后保留上一轮结果 |
| POST | `/api/v2/reptile/sync-stock-price?tsCode=&tradeDate=&startDate=&endDate=` | 日线行情（不复权）→ `stock_price_daily_v2`，按 `(ts_code, trade_date)` 幂等；不传 `tsCode` 即当日全市场 |
| POST | `/api/v2/reptile/sync-shareholder-total?tsCode=&annDate=&enddate=&startDate=&endDate=` | 历史股东户数 → `stock_shareholder_total_v2`，按 `(ts_code, end_date)` 幂等；`enddate` 是报告期末、`endDate` 是公告期末，两者不同 |
| POST | `/api/v2/reptile/sync-share-out-bonus?tsCode=&annDate=&recordDate=&exDate=&impAnnDate=&divProc=` | 分红送股 → `stock_share_out_bonus_v2`，按 `(ts_code, end_date, div_proc)` 幂等；取最终方案筛 `divProc=实施` |
| GET | `/api/v2/reptile/sync-ledger?batchId=&taskType=&status=&limit=` | **同步账本**：四类同步逐次一条（批次 / 期号 / 状态 / 尝试次数 / 行数 / 错误 / 时间），失败可追溯 |

全量逐期为什么要拆：tushare 单次上限 12000 行，一期约 5600~7200 行，两三期就触顶被静默截断，
所以只能一期一个请求。每期约 20~25 秒（报文约 16MB），47 期约 15~20 分钟；单期失败不中断整轮，
失败期进 `failedList`，用单期接口补即可。

**失败与重试**：上游 502（连接失败 / 超时 / 上游 5xx）自动重试一次，间隔 2 秒；
上游业务错（含 tushare 限流）与 400 入参错不重试 —— 重试只会再撞一次限流墙。
每次执行的结果都写进 `stock_sync_ledger_v2`：`status` 三态 SUCCESS / EMPTY / FAILED，
`attempts=2` 配 SUCCESS 表示「重试救回来了」。全量的一轮共享一个 `batchId`（在 status 里返回），
拿它查账本就能拿到「这一轮到底哪几期失败了」，不依赖内存快照也不依赖日志。

v2 的代码全部放在 `reptilecallv2` 包下（`model / client / mybatis.entity / mybatis.mapper / service / controller` 各一个同名子包），
类名与 v1 一致、靠包区分；`resources/mappers/reptilecallv2/` 下是对应的 XML。要整体下线 v2 时删掉这些目录即可。


**编排接口**（自动串多块 + 记账 + 批量）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/sync-stock-full?symbol=600519` | 单只全量：股东户数 → 分红 → 关键指标 → 日线，串行跑完返回逐块明细 |
| GET | `/sync-task-status?symbol=600519` | 查该股票分块账本（状态 / 条数 / 失败原因 / 累计次数） |
| POST | `/sync-batch/start?intervalSeconds=3` | 全市场批量：第一阶段全量 + 第二阶段补本轮失败，支持断点续跑，立即返回不阻塞；`restart=true` 强制丢弃游标从头开始 |
| GET | `/sync-batch/status` | 批次进度（阶段、计划/已处理/成功/失败/跳过、预计耗时） |
| POST | `/sync-batch/pause` | 暂停（当前这只跑完就停，游标保留，再 start 接着跑） |

另有两个辅助接口：`GET /api/v1/sys/kt/health` 健康检查、`GET /single-stock` 主营信息（**仍是 mock**）。

统一响应结构由 `GlobalResponseAdvice` 自动包装成 `ApiResult`，Controller 只返回业务对象：

```json
{ "code": 200, "success": true, "message": "OK", "data": { ... } }
```

HTTP 状态码恒为 200，成功与否看 `code`（冲突 409、参数 400、上游异常 502）。

Swagger UI：http://localhost:8099/swagger-ui.html

### 代码结构

按「业务域」垂直分包，一个域内 controller / service / model / mybatis 路径对称：

```
controller/reptilecall   ← 路由，只做参数接收
service/reptilecall      ← 编排：调上游 → 整形 → 分批落库 / 全量 & 批量调度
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
- **有写副作用的接口用 POST**：同步接口都会改库，不用 GET，避免预取/缓存误触发真实爬虫。
- **账本是唯一可信来源**：全量同步可能被网关超时掐断，此时响应体不可信，
  以 `stock_sync_task` 的状态为准（`RUNNING` 表示被中断、结果不可信）。
- **单机互斥**：同步是重操作，用内存标记防重复触发；多实例部署时需换分布式锁。

### 本地启动

前置：MySQL 8.0 与 AKShareService（8000）都已就绪。

```bash
# 1. 建库建表（脚本幂等，可整份重灌）
mysql -h127.0.0.1 -P3308 -uroot -p stock < StocktKtService/建表sql/stock.sql

# 2. 启动业务服务（默认 8099）
cd StocktKtService
mvn spring-boot:run
```

数据库连接与上游地址在 `src/main/resources/application.properties` 配置
（默认 `localhost:3308/stock`、`http://127.0.0.1:8000`），建表脚本见
[StocktKtService/建表sql/stock.sql](./StocktKtService/建表sql/stock.sql)。

每张表的唯一索引就是幂等键，不能省：

| 表 | 幂等键 | 说明 |
| --- | --- | --- |
| `stock_code_name` | `code` | 股票代码名称映射，批量同步的候选全集 |
| `stock_code_name_v2` | `ts_code` | v2 股票基础信息（tushare 口径，17 字段原样存，与上一张表并存不替换） |
| `stock_shareholder_total` | `(code, end_date)` | 股东户数，一个统计截止日一条 |
| `stock_price_daily` | `(code, trade_date, adjust)` | 日线行情；`adjust` 必须进键，否则前复权/不复权互相覆盖 |
| `stock_financial_indicator` | `(code, report_date, metric_name)` | 关键指标长表（报告期 × 指标），透视宽表在查询侧做 |
| `stock_share_out_bonus` | `(code, report_period)` | 历史分红；`report_period` 是文本，三方混格式 |
| `stock_sync_task` | `(code, task_type)` | 执行账本：每只股票每块任务一行，只覆盖不累积 |
| `stock_sync_batch_cursor` | `id`（固定 1，最多一行） | 批量同步游标：有行 = 有未完成的本轮 |
| `stock_price_daily_v2` | `(ts_code, trade_date)` | v2 日线（不复权），`vol` 单位手、`amount` 单位千元，不做换算 |
| `stock_shareholder_total_v2` | `(ts_code, end_date)` | v2 股东户数，`holder_num` 允许 NULL（未知 ≠ 零股东） |
| `stock_share_out_bonus_v2` | `(ts_code, end_date, div_proc)` | v2 分红送股；键里刻意不放 `ann_date`，同键重复行保留第一条并计入 skipped |
| `stock_sync_ledger_v2` | `(batch_id, task_type, task_key)` | v2 同步账本（逐次执行流水）：状态 / 尝试次数 / 行数 / 错误 / 时间 |

### 操作同步步骤

1. **建表 + 启动两个服务**：灌 `stock.sql`，先起 AKShareService（访问 `/docs` 确认健康），再起 StocktKtService。
2. **同步股票列表**：`POST /api/v1/reptile/sync-stock-list`。这是批量同步的候选全集，必须先跑；
   表为空时 `/sync-batch/start` 直接返回 `code=503`。
3. **单只试跑**：`POST /api/v1/reptile/sync-stock-full?symbol=600519`，看 `data.items` 四块的
   `ok / saved / costMs`。首次最慢（日线要补 2015 年至今约 2800 行），之后走增量只需几百毫秒。
4. **失败定损**：`GET /api/v1/reptile/sync-task-status?symbol=600519` 看哪块 `FAILED`，
   只调对应单块接口补数即可，不用整只重来。
5. **全市场批量**：`POST /api/v1/reptile/sync-batch/start?intervalSeconds=3`。
   第一阶段跑全量，第二阶段从账本捞出本轮失败/中断的股票再补一轮，跑完即结束（不无限重试）。
6. **跟进度 / 暂停**：`GET /api/v1/reptile/sync-batch/status` 轮询；
   `POST /api/v1/reptile/sync-batch/pause` 在下一只开始前停下。游标留在库里，
   再调 `start` 会接着跑，不会从头扫。

口径提醒：全量同步里的日线固定跑**不复权**（`adjust=''`），前/后复权需要时用
`/stock-price-history?adjust=qfq|hfq` 单独补；四块里任一块失败，这只股票不算成功
（`last_success_at` 不更新），下一轮批量还会被选上。
