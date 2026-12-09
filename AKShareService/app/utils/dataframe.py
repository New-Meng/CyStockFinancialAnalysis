"""DataFrame 通用处理工具。"""

from __future__ import annotations

from typing import Any

import pandas as pd


def dataframe_to_records(df: pd.DataFrame) -> list[dict[str, Any]]:
    """DataFrame 转记录列表，并把空值统一成 None。

    空值统一成 None 有两个作用：
      1. NaN 无法直接 JSON 序列化，转 None 才能输出 null；
      2. 让 Pydantic 把空值判为「缺省」而不是类型错误（NaN 不是 float 的合法输入）。
    """
    normalized_df = df.astype(object).where(pd.notna(df), None)
    return normalized_df.to_dict(orient="records")
