"""A/B 股代码规范化。

与数据源无关的纯函数放这里，避免各家适配器重复实现同一套规则。
只处理 A/B 股：基金、可转债、债券等非股票号段不收录。
"""

from __future__ import annotations

import re

_DIGITS_RE = re.compile(r"(\d{6})")

# 股票代码前缀 -> 交易所前缀，按声明顺序匹配，命中即返回（腾讯证券接口要求 sh600519 这种写法）。
_PREFIX_RULES: tuple[tuple[tuple[str, ...], str], ...] = (
    # 沪市 A 股：主板 600/601/603/605、科创板 688/689（含 CDR）；B 股 900
    (("600", "601", "603", "605", "688", "689", "900"), "sh"),
    # 深市 A 股：主板 000/001/002/003/004（002 为原中小板）、创业板 300/301/302；B 股 20x
    (("000", "001", "002", "003", "004", "300", "301", "302", "20"), "sz"),
    # 北交所：430/83x/87x/88x，以及 2024 年启用的 920 号段
    (("43", "83", "87", "88", "920"), "bj"),
)


def normalize_symbol(symbol: str) -> str:
    """兼容 600519 / sh600519 / 600519.SH 等写法，统一成 6 位纯数字代码。"""
    matched = _DIGITS_RE.search(symbol or "")
    if matched is None:
        raise ValueError(
            f"股票代码格式不正确：{symbol!r}，请传入 6 位数字代码，例如 600519"
        )
    return matched.group(1)


def _match_market_prefix(code: str) -> str | None:
    """按号段判定交易所前缀，未收录的号段返回 None。"""
    for heads, prefix in _PREFIX_RULES:
        if code.startswith(heads):
            return prefix
    return None


def market_of(symbol: str) -> str | None:
    """判断代码属于哪个交易所，返回 sh/sz/bj；格式非法或号段未收录时返回 None。

    与 to_market_symbol 的区别：这个函数不抛异常，供批量场景（如股票列表）逐个打标使用。
    """
    try:
        code = normalize_symbol(symbol)
    except ValueError:
        return None
    return _match_market_prefix(code)


# 交易所标识 -> 中文全称，用于对外展示 bourse_name 字段。
BOURSE_NAMES: dict[str, str] = {
    "sh": "上海证券交易所",
    "sz": "深圳证券交易所",
    "bj": "北京证券交易所",
    "unknown": "未知交易所",
}


def bourse_of(symbol: str) -> str:
    """返回交易所标识 sh/sz/bj，无法判定时返回 unknown（不抛异常）。"""
    return market_of(symbol) or "unknown"


def bourse_name_of(bourse: str) -> str:
    """把交易所标识转成中文全称，未收录的标识返回「未知交易所」。"""
    return BOURSE_NAMES.get(bourse, BOURSE_NAMES["unknown"])


def to_market_symbol(symbol: str) -> str:
    """把 A/B 股代码转成带市场前缀的写法，例如 600519 -> sh600519。"""
    code = normalize_symbol(symbol)
    prefix = _match_market_prefix(code)
    if prefix is None:
        # 判定不出来就直接报错，避免拼出错误前缀后静默查到空数据。
        raise ValueError(
            f"无法判断 {code} 所属市场（仅支持 A/B 股代码），"
            f"请确认代码是否正确，或显式传入带前缀的写法，"
            f"例如 sh{code} / sz{code} / bj{code}"
        )
    return f"{prefix}{code}"
