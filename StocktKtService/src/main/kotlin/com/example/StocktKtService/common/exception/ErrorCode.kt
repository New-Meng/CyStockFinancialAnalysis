package com.example.StocktKtService.common.exception

/**
 * 全局错误码字典。
 *
 * 约定（与参考项目一致）：
 * - HTTP 状态码恒为 200，业务结果看 body 里的 code；
 * - 200 表示成功，其余一律表示失败；
 * - 新增错误码在此登记，禁止在业务代码里写魔数。
 */
enum class ErrorCode(val code: Int, val message: String) {

    SUCCESS(200, "OK"),

    /** 参数缺失 / 类型错误 / 校验不通过 */
    BAD_REQUEST(400, "请求参数错误"),

    /** 未登录或登录态失效 */
    UNAUTHORIZED(401, "未登录或登录已过期"),

    /** 已登录但无权访问该资源 */
    FORBIDDEN(403, "没有操作权限"),

    /** 资源不存在 */
    NOT_FOUND(404, "请求的资源不存在"),

    /** 请求方法不支持 */
    METHOD_NOT_ALLOWED(405, "请求方法不支持"),

    /** 请求与当前状态冲突，例如同一个同步任务正在执行 */
    CONFLICT(409, "请求冲突，操作正在执行中"),

    /** 未捕获的系统异常，对外不暴露堆栈细节 */
    SYSTEM_ERROR(500, "系统繁忙，请稍后重试"),

    /**
     * 依赖的外部服务（如 akshare 爬虫服务）不可用、超时或返回异常。
     * 与 SYSTEM_ERROR 分开，调用方才能区分「我们自己挂了」还是「上游挂了」。
     */
    UPSTREAM_ERROR(502, "外部数据服务暂不可用，请稍后重试"),


    LOCAL_DB_ERROR(503, "本地数据库尚未就绪，请稍后重试");
}
