from typing import Any


def success_response(data: Any = None, msg: str = "success") -> dict[str, Any]:
    # 统一返回结构，方便下游服务稳定解析接口结果。
    return {"code": 0, "msg": msg, "data": data}
