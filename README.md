# CyStockFinancialAnalysis

A 股数据采集、同步、存储与可视化分析平台。

| 目录 | 技术栈 | 职责 |
| --- | --- | --- |
| [AKShareService](./AKShareService) | Python 3.13 · FastAPI · akshare / tushare | 数据采集：统一封装上游数据源，输出 HTTP + JSON |
| [StocktKtService](./StocktKtService) | Kotlin · Spring Boot 2.6 · MyBatis · MySQL 8 | 业务服务：同步任务调度、数据落库、只读查询 |
| [AdminWeb](./AdminWeb) | React 18 · TypeScript · Vite · Ant Design · ECharts | 管理后台：任务管理、股票分析、申万行业浏览 |

```
上游数据源 → AKShareService(:8000) → StocktKtService(:8099) → MySQL(stock, :3308)
                                          ↑
                                      AdminWeb(:5173)
```

## 模块概览

### AKShareService

上游采集服务，提供 v1 / v2 两套接口（完整文档见启动后的 `/docs`）：

- **基础数据**：股票列表、每日指标、日线行情
- **财务数据**：关键财务指标、利润表、资产负债表、现金流量表
- **股本数据**：股东户数、分红送股
- **行业数据**：申万行业分类、申万成分股

### StocktKtService

| 模块 | 说明 |
| --- | --- |
| 同步任务（v2） | 统一任务中心：创建 / 启动 / 暂停 / 失败重试 / 状态与失败明细；按水位断点续跑，股票基础信息、申万行业为整表单快照替换 |
| 数据同步（v2） | 股票基础信息、每日指标、关键指标、股东户数、分红送股、利润表、资产负债表、现金流量表、申万行业 |
| 同步调用 | 手动触发单块数据拉取；保留 v1 单只全量、全市场批量等旧接口兼容 |
| 查询服务（v2） | 股票列表（支持按申万行业筛选、返回所属一/二/三级行业）、个股图表、财务三大报表、申万行业分类 / 层级路径 / 成分股 |
| 公共能力 | 统一响应与错误码、全局异常、Swagger、防重复并发、操作日志 |

数据统一落 MySQL `stock` 库，建表脚本见 [建表sql/stock.sql](./StocktKtService/建表sql/stock.sql)。

### AdminWeb

| 页面 | 说明 |
| --- | --- |
| 任务管理 | 任务列表、新建同步任务、失败明细查看与重试 |
| 股票 | 股票列表（含申万行业三级展示与跳转）、个股详情（行情走势、财务指标、三大报表图表） |
| 行业分类 | 申万行业 L1 / L2 / L3 下钻浏览、查看行业成分股 |

## 快速启动

前置：MySQL 8.0（3308 端口，库名 `stock`）已启动。

```bash
# 1. 建库建表（可重复执行）
mysql -h127.0.0.1 -P3308 -uroot -p stock < StocktKtService/建表sql/stock.sql

# 2. 启动采集服务（8000）
cd AKShareService && uv sync && uv run uvicorn app.main:app --host 127.0.0.1 --port 8000

# 3. 启动业务服务（8099）
cd StocktKtService && mvn spring-boot:run

# 4. 启动管理后台（5173，/api 代理到 8099）
cd AdminWeb && npm install && npm run dev
```

- 业务接口文档：http://localhost:8099/swagger-ui.html
- 采集接口文档：http://localhost:8000/docs
- 数据库与上游地址在 `StocktKtService/src/main/resources/application.properties` 中配置
