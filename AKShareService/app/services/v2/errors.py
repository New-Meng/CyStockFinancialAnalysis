"""v2 业务层公共异常。

放在独立模块里，让多个 service（股票、爬虫同步）共用同一套异常类型，
路由层就能用同一组 `except` 做 400 / 502 映射，不必各自定义。
"""

from __future__ import annotations


class StockDataUnavailableError(Exception):
    """tushare 数据不可用：取数失败或返回为空。"""


class InvalidQueryError(ValueError):
    """查询条件不合法（缺少定位条件、日期区间颠倒等），属于调用方参数错误。"""
