# CyStockFinancialAnalysis

A 股财务数据分析项目，包含两个服务：

| 目录 | 技术栈 | 职责 |
| --- | --- | --- |
| [AKShareService](./AKShareService) | Python 3.13 · FastAPI · akshare | 股票数据采集服务，从各大数据源爬取后统一成 HTTP + JSON 输出 |
| [StocktKtService](./StocktKtService) | Kotlin · Spring Boot 2.6 | 下游业务服务（当前为骨架），消费 AKShareService 的数据 |

## AKShareService：股票数据爬取服务

基于 [akshare](https://akshare.akfamily.xyz/) 封装，把多个数据源的原始结果清洗成统一 JSON：

| 数据源 | 采集内容 |
| --- | --- |
| 同花顺 | 关键财务指标（按报告期）、历史分红送配 |
| 腾讯 | A 股日线行情（支持不复权 / 前复权 / 后复权） |
| 东方财富 | 股东户数统计 |
| akshare 汇总 | A 股 + 沪深 B 股代码名称列表 |

代码按三层拆分，替换数据源或写单测都不需要改动上层：

- `app/api/v1/endpoints` —— 路由层，只负责参数校验与异常转换
- `app/services` —— 业务编排层，做字段映射（中文列名 → 英文字段）与结构组装
- `app/providers/akshare/client.py` —— 爬取层，只负责调用 akshare 拿原始 DataFrame

### 接口一览

统一前缀 `/api/v1`，完整文档见启动后的 `/docs`：

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/health` | 健康检查 |
| GET | `/stocks/get-stock-list` | 获取股票列表（A 股 + 沪深 B 股） |
| GET | `/stocks/stock-data-single` | 获取关键财务指标 |
| GET | `/stocks/get-share-out-bonus` | 获取历史分红数据 |
| GET | `/stocks/get-stock-price` | 获取指定时间的股价 |
| GET | `/stocks/get-shareholder-total` | 获取股东户数 |

### 本地启动

需要 Python 3.13 与 [uv](https://docs.astral.sh/uv/)：

```bash
cd AKShareService
uv sync
uv run uvicorn app.main:app --host 127.0.0.1 --port 8000 --reload
```

启动后访问 http://127.0.0.1:8000/docs 查看并调试接口。