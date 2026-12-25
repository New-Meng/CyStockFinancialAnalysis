-- ============================================================================
-- 本文件是 UTF-8 编码，含中文注释。
--
-- 用命令行导入时必须显式指定客户端字符集，否则中文注释会被双重编码成乱码
-- （UTF-8 字节按 latin1 解析后再存成 utf8，表现为「å…¨é‡åŒæ­¥」这种）：
--   mysql --default-character-set=utf8mb4 -uroot -p stock < 建表sql/stock.sql
--   docker exec -i kotlin_learn_db mysql -uroot -proot123 --default-character-set=utf8mb4 stock < 建表sql/stock.sql
-- 图形客户端（Navicat / DataGrip）在连接设置里把字符集设为 utf8mb4 即可。
--
-- 已经写坏的注释不会因为重跑本脚本恢复（CREATE TABLE IF NOT EXISTS 对已存在的表是空操作），
-- 修复方式是重建该表：建临时表 → 迁数据 → RENAME 换名，见 2026-12-07 的处理记录。
-- ============================================================================


-- 股票 code 和名称的映射表
-- 唯一索引 uk_code 是幂等落库（INSERT ... ON DUPLICATE KEY UPDATE）的前提，不能省略，
-- 否则每次同步都会插入一批重复行。
CREATE TABLE IF NOT EXISTS `stock_code_name`
(
    `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    `code`        VARCHAR(16)     NOT NULL COMMENT '股票代码',
    `name`        VARCHAR(64)     NOT NULL COMMENT '股票名称',
    `type`        VARCHAR(8)      NOT NULL DEFAULT 'A' COMMENT '证券类型 A/B',
    `bourse`      VARCHAR(32)     NOT NULL DEFAULT '' COMMENT '交易所代码 sh/sz/bj',
    `bourse_name` VARCHAR(64)     NOT NULL DEFAULT '' COMMENT '交易所名称',
    `created_at`  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_code` (`code`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT ='股票代码名称映射';


-- 股票基础信息 v2：三方 GET /api/v2/stocks/get-stock-list（tushare stock_basic）
-- 与 stock_code_name 并存而不是替换：v1 是 akshare 汇总的同花顺口径（A股+B股，code/type/bourse），
-- v2 是 tushare 口径（17 个原生英文字段），字段集合不兼容，各存一张表，互不干扰。
--
-- 落库原则是「原封不动」：接口返回什么就存什么，不做字段裁剪、单位换算、名字映射。
--   · list_date / delist_date 保持 tushare 原始的 "YYYYMMDD" 字符串 → VARCHAR(8)，
--     不转 DATE，是为了不丢「00000000 / 空串」这类原始形态（转 DATE 会失败或变成 0000-00-00）；
--     需要日期语义查询时用 STR_TO_DATE(list_date, '%Y%m%d')。
--   · area / industry / fullname / enname 等文档标注「可能为空」的列一律允许 NULL。
--
-- 幂等键用 ts_code（600519.SH）而不是 symbol：ts_code 才是 tushare 的主键，
-- symbol 只是去掉后缀的代码，跨市场理论上可能重复。
CREATE TABLE IF NOT EXISTS `stock_code_name_v2`
(
    `id`           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    `ts_code`      VARCHAR(16)     NOT NULL COMMENT 'TS 代码，如 600519.SH',
    `symbol`       VARCHAR(16)     NOT NULL COMMENT '股票代码（不带交易所后缀）',
    `name`         VARCHAR(64)     NOT NULL COMMENT '股票名称',
    `area`         VARCHAR(32)              DEFAULT NULL COMMENT '地域',
    `industry`     VARCHAR(64)              DEFAULT NULL COMMENT '所属行业',
    `fullname`     VARCHAR(128)             DEFAULT NULL COMMENT '股票全称',
    `enname`       VARCHAR(255)             DEFAULT NULL COMMENT '英文全称',
    `cnspell`      VARCHAR(32)              DEFAULT NULL COMMENT '拼音缩写',
    `market`       VARCHAR(32)              DEFAULT NULL COMMENT '市场类型：主板/创业板/科创板/CDR/北交所',
    `exchange`     VARCHAR(16)              DEFAULT NULL COMMENT '交易所：SSE/SZSE/BSE',
    `curr_type`    VARCHAR(16)              DEFAULT NULL COMMENT '交易货币，如 CNY',
    `list_status`  VARCHAR(8)               DEFAULT NULL COMMENT '上市状态：L上市/D退市/G过会未交易/P暂停上市/UN未上市',
    `list_date`    VARCHAR(8)               DEFAULT NULL COMMENT '上市日期，原始格式 YYYYMMDD',
    `delist_date`  VARCHAR(8)               DEFAULT NULL COMMENT '退市日期，原始格式 YYYYMMDD',
    `is_hs`        VARCHAR(8)               DEFAULT NULL COMMENT '是否沪深港通标的：N否/H沪股通/S深股通',
    `act_name`     VARCHAR(128)             DEFAULT NULL COMMENT '实控人名称',
    `act_ent_type` VARCHAR(64)              DEFAULT NULL COMMENT '实控人企业性质',
    `created_at`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_ts_code` (`ts_code`),
    KEY `idx_symbol` (`symbol`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT ='股票基础信息 v2（tushare 口径，字段原样落库）';


-- ============================================================================
-- 以下四张表对应四个「调用三方爬虫服务并落库」的接口
-- 共同约定：唯一索引是幂等落库（INSERT ... ON DUPLICATE KEY UPDATE）的前提，不能省略；
-- 可空列都允许 NULL，落库时 MyBatis 显式指定 jdbcType（否则 MySQL 会拒绝 null 的 DATE/DECIMAL）
-- ============================================================================

-- 股东户数明细：三方 GET /api/v1/stocks/get-shareholder-total
-- 幂等键 (code, end_date)：同一股票同一统计截止日只有一条，重复同步只更新指标值
CREATE TABLE IF NOT EXISTS `stock_shareholder_total`
(
    `id`                    BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    `code`                  VARCHAR(16)     NOT NULL COMMENT '股票代码',
    `end_date`              DATE            NOT NULL COMMENT '股东户数统计截止日',
    `name`                  VARCHAR(64)     NOT NULL DEFAULT '' COMMENT '股票名称',
    `interval_change_rate`  DECIMAL(16, 4)           DEFAULT NULL COMMENT '区间涨跌幅（%）',
    `holder_num`            BIGINT                   DEFAULT NULL COMMENT '本次股东户数',
    `prev_holder_num`       BIGINT                   DEFAULT NULL COMMENT '上次股东户数',
    `holder_num_change`     BIGINT                   DEFAULT NULL COMMENT '股东户数增减',
    `holder_num_ratio`      DECIMAL(16, 4)           DEFAULT NULL COMMENT '股东户数增减比例（%）',
    `avg_market_cap`        DECIMAL(24, 4)           DEFAULT NULL COMMENT '户均持股市值（元）',
    `avg_hold_num`          DECIMAL(24, 4)           DEFAULT NULL COMMENT '户均持股数量（股）',
    `total_market_cap`      DECIMAL(24, 4)           DEFAULT NULL COMMENT '总市值（元）',
    `total_shares`          DECIMAL(24, 4)           DEFAULT NULL COMMENT '总股本（股）',
    `share_change`          BIGINT                   DEFAULT NULL COMMENT '股本变动',
    `change_reason`         VARCHAR(255)             DEFAULT NULL COMMENT '股本变动原因',
    `notice_date`           DATE                     DEFAULT NULL COMMENT '股东户数公告日期',
    `created_at`            DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`            DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_code_end_date` (`code`, `end_date`),
    KEY `idx_code` (`code`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT ='股东户数明细';


-- 日线行情：三方 GET /api/v1/stocks/get-stock-price（增量落库见 StockPriceHistoryService）
-- 幂等键必须带 adjust：同一交易日在不复权/前复权/后复权下是三套价格，
-- 只用 (code, trade_date) 会让三种口径互相覆盖，历史序列直接算错
-- 只留唯一索引，不另建 KEY idx_code_date (code, trade_date)：那两列是唯一索引的最左前缀，
-- 按 code / code+日期区间 的查询直接走 uk 即可，重复一份只会多一次写放大和几百 MB 空间
CREATE TABLE IF NOT EXISTS `stock_price_daily`
(
    `id`           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    `code`         VARCHAR(16)     NOT NULL COMMENT '股票代码',
    `trade_date`   DATE            NOT NULL COMMENT '交易日',
    `adjust`       VARCHAR(8)      NOT NULL DEFAULT '' COMMENT '复权方式：空=不复权，qfq=前复权，hfq=后复权',
    `open_price`   DECIMAL(20, 4)           DEFAULT NULL COMMENT '开盘价',
    `close_price`  DECIMAL(20, 4)           DEFAULT NULL COMMENT '收盘价',
    `high_price`   DECIMAL(20, 4)           DEFAULT NULL COMMENT '最高价',
    `low_price`    DECIMAL(20, 4)           DEFAULT NULL COMMENT '最低价',
    `volume`       DECIMAL(24, 4)           DEFAULT NULL COMMENT '成交量（手）',
    `turnover`     DECIMAL(20, 8)           DEFAULT NULL COMMENT '换手率，小数形式（0.0123 = 1.23%）',
    `amount`       DECIMAL(24, 4)           DEFAULT NULL COMMENT '成交额（元）',
    `created_at`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_code_date_adjust` (`code`, `trade_date`, `adjust`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT ='日线行情';


-- 财务关键指标（长表）：三方 GET /api/v1/stocks/stock-data-single
-- 一行 = 一个报告期 × 一个指标。刻意不做行转列：
-- 指标集合会随数据源版本变化，固定成列的话上游一加指标就要改表结构
CREATE TABLE IF NOT EXISTS `stock_financial_indicator`
(
    `id`            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    `code`          VARCHAR(16)     NOT NULL COMMENT '股票代码',
    `report_date`   DATE            NOT NULL COMMENT '报告期，如 2025-12-31',
    `report_name`   VARCHAR(32)              DEFAULT NULL COMMENT '报告期名称，如 2025年报',
    `report_period` VARCHAR(32)              DEFAULT NULL COMMENT '报告期序号，如 2025-4',
    `quarter_name`  VARCHAR(32)              DEFAULT NULL COMMENT '季度名称，如 2025四季度',
    `metric_name`   VARCHAR(64)     NOT NULL COMMENT '指标英文名，如 parent_holder_net_profit',
    `metric_value`  DECIMAL(28, 6)           DEFAULT NULL COMMENT '报告期累计值（YTD）',
    `single_value`  DECIMAL(28, 6)           DEFAULT NULL COMMENT '单季值；存量类指标为空',
    `yoy`           DECIMAL(20, 8)           DEFAULT NULL COMMENT '同比增长率，小数',
    `mom`           DECIMAL(20, 8)           DEFAULT NULL COMMENT '环比增长率，小数',
    `single_yoy`    DECIMAL(20, 8)           DEFAULT NULL COMMENT '单季同比增长率，小数',
    `created_at`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_code_report_metric` (`code`, `report_date`, `metric_name`),
    KEY `idx_code_report` (`code`, `report_date`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT ='财务关键指标（长表）';


-- 历史分红：三方 GET /api/v1/stocks/get-share-out-bonus
-- report_period 用 VARCHAR 而不是 DATE：三方的这一列混格式
-- （既有 "2025年报"/"2025三季报"，也有 "2023-11-21" 这种临时分红按公告日标记的写法）
CREATE TABLE IF NOT EXISTS `stock_share_out_bonus`
(
    `id`                                 BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    `code`                               VARCHAR(16)     NOT NULL COMMENT '股票代码',
    `report_period`                      VARCHAR(32)     NOT NULL COMMENT '报告期文本，如 2025年报 / 2023-11-21',
    `board_date`                         DATE                     DEFAULT NULL COMMENT '董事会日期',
    `shareholder_meeting_notice_date`    DATE                     DEFAULT NULL COMMENT '股东大会预案公告日期',
    `implementation_notice_date`         DATE                     DEFAULT NULL COMMENT '实施公告日',
    `bonus_plan`                         VARCHAR(255)             DEFAULT NULL COMMENT '分红方案说明，如 10派20元(含税)',
    `a_share_record_date`                DATE                     DEFAULT NULL COMMENT 'A股股权登记日',
    `a_share_ex_dividend_date`           DATE                     DEFAULT NULL COMMENT 'A股除权除息日',
    `total_bonus`                        VARCHAR(64)              DEFAULT NULL COMMENT '分红总额，原始文本含单位（如 7.07亿）',
    `plan_progress`                      VARCHAR(32)              DEFAULT NULL COMMENT '方案进度：实施方案/董事会预案/股东大会预案/取消分红',
    `dividend_payout_ratio`              VARCHAR(32)              DEFAULT NULL COMMENT '股利支付率，原始文本含 %（如 35.86%）',
    `pre_tax_dividend_yield`             VARCHAR(32)              DEFAULT NULL COMMENT '税前分红率，原始文本含 %（如 1.01%）',
    `created_at`                         DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`                         DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_code_report_period` (`code`, `report_period`),
    KEY `idx_code_ex_date` (`code`, `a_share_ex_dividend_date`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT ='历史分红明细';


-- ============================================================================
-- 全量同步执行账本：POST /api/v1/reptile/sync-stock-full
-- 一次调用会给「该股票的每一块任务」upsert 一行，记录最近一次执行结果。
--
-- 唯一键 (code, task_type) 是关键：每只股票每块任务恒定一行，重复同步 / 手动重试
-- 只是覆盖状态，不会像日志表那样攒出一堆重复行。
--
-- 这张表的定位是「执行账本」，不是「调度队列」：
--   现状 —— 同步接口串行调几个爬虫，可能被网关超时掐断，此时接口返回值不可信，
--           账本是唯一可信的事实来源；失败由调用方看 status=FAILED 后调对应单接口补数。
--   将来 —— 加 next_retry_at + 定时扫描即可原地升级成补偿队列，表结构不用改。
--
-- status 先写 RUNNING 再写终态：进程被杀 / 请求被掐断时这行会停在 RUNNING，
-- 这正是「本次结果不可信、需要重跑」的信号。若只写最终状态，被掐断的请求
-- 会留下上一次的 SUCCESS，看起来一切正常，属于静默错误。
--
-- finished_at 与 last_success_at 是两个不同的问题，不要混用：
--   finished_at     —— 「最近一次执行是什么时候」，任何终态（SUCCESS/FAILED）都写，属于审计信息；
--   last_success_at —— 「数据是什么时候的」，只在一次全量同步「全部块都成功」时写，失败不覆盖。
-- 轮转调度（谁最该被重跑）必须按 last_success_at 排序。若按 finished_at 排，
-- 一只刚失败的股票看起来和刚成功的一样「新」，会被排到队尾，低频调度下等于长期失更。
-- 注意：last_success_at 刻意不参与 upsert —— 写 RUNNING 时若顺手带上它，
-- 会把上次的成功时间清成 NULL，让这只股票被误判成「从没跑过」。
CREATE TABLE IF NOT EXISTS `stock_sync_task`
(
    `id`              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    `code`            VARCHAR(16)     NOT NULL COMMENT '股票代码，6 位数字',
    `task_type`       VARCHAR(32)     NOT NULL COMMENT '任务类型：SHAREHOLDER_TOTAL / SHARE_OUT_BONUS / FINANCIAL_INDICATOR / PRICE_DAILY',
    `status`          VARCHAR(16)     NOT NULL COMMENT '执行状态：RUNNING / SUCCESS / FAILED',
    `saved`           INT             NOT NULL DEFAULT 0 COMMENT '本次落库条数',
    `skipped`         INT             NOT NULL DEFAULT 0 COMMENT '因缺主键被跳过的条数',
    `batches`         INT             NOT NULL DEFAULT 0 COMMENT '分批写入批次数',
    `cost_ms`         BIGINT          NOT NULL DEFAULT 0 COMMENT '耗时（毫秒）',
    `error_msg`       VARCHAR(500)             DEFAULT NULL COMMENT '失败原因，截断 500 字',
    `attempt_count`   INT             NOT NULL DEFAULT 1 COMMENT '累计执行次数（含手动重试）',
    `started_at`      DATETIME                 DEFAULT NULL COMMENT '本次开始时间',
    `finished_at`     DATETIME                 DEFAULT NULL COMMENT '本次结束时间，RUNNING 时为空',
    `last_success_at` DATETIME                 DEFAULT NULL COMMENT '最近一次全部任务都成功的时间；失败不覆盖，从没成功过为 NULL。轮转排序依据',
    `created_at`      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_code_task_type` (`code`, `task_type`),
    KEY `idx_code` (`code`),
    KEY `idx_status` (`status`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT ='全量同步执行账本';


-- ============================================================================
-- 批量同步游标（单行表）
--
-- 存在一行 = 有一个「未完成的本轮」；跑完（FINISHED）即 DELETE。
-- 所以「表里有行」本身就是「上一轮没跑完」的标志，不需要额外的 status 列。
--
-- 为什么只有 round_started_at 是真游标，而没有「上一次跑到第几只」：
-- 候选集是按 last_success_at 升序取的，而这一列在本轮成功的瞬间就会被刷成「现在」，
-- 排序键随之漂移 —— 用「上次跑到 code=X」去续跑，重启后重新查出来的列表顺序已经变了，
-- X 可能出现在新列表的任意位置，按位置续会漏跑或重跑。
--
-- 而 round_started_at 天然解决这个问题：本轮成功的股票 last_success_at > round_started_at，
-- 下次拿它当 since 重新查，成功的自动消失，剩下的正好是「没跑完的 + 失败的」。
-- 所以真正的断点续跑靠的仍然是水位线，这张表只负责「把本轮的身份记住」。
--
-- phase / last_code / handled_count 纯粹给人看（日志、状态接口），不参与取数。
-- ============================================================================
CREATE TABLE IF NOT EXISTS `stock_sync_batch_cursor`
(
    `id`               TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '固定 1，主键保证全表最多一行',
    `round_started_at` DATETIME         NOT NULL COMMENT '本轮起点，续跑时原样作为候选查询的 since。这是唯一真正的游标',
    `phase`            TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '当前阶段：1=全量，2=补失败。仅用于展示',
    `last_code`        VARCHAR(16)               DEFAULT NULL COMMENT '最近处理完的股票代码。仅展示断点位置，不参与取数',
    `handled_count`    INT UNSIGNED     NOT NULL DEFAULT 0 COMMENT '本轮累计处理只数（跨阶段累加，含成功/失败/跳过）',
    `resumed_count`    INT UNSIGNED     NOT NULL DEFAULT 0 COMMENT '本轮被续跑的次数，用于观察是否频繁中断',
    `created_at`       DATETIME         NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`       DATETIME         NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT ='批量同步单行游标：有行=有未完成的本轮';


-- ============================================================================
-- 财务关键指标 v2：三方 GET /api/v2/stocks/stock-data-single（tushare fina_indicator）
--
-- 与 stock_financial_indicator 的差别不是「加了几列」，而是**表形态完全不同**：
--   · v1 是东财口径的**长表**：一行 = 一个报告期 × 一个指标（metric_name / metric_value）；
--   · v2 是 tushare 原生**宽表**：一行 = 一个报告期，163 个指标各占一列。
-- 宽表更贴上游、按报告期查询不用行转列；代价是列多，新增指标要 ALTER TABLE，
-- 所以两张表并存而不是在一张表里做兼容。
--
-- 落库原则与 stock_code_name_v2 一致：字段名、字段值原封不动，不做裁剪和换算。
--   · ts_code 用接口返回的权威值（如 600519.SH），与 stock_code_name_v2 同一口径；
--   · ann_date / end_date 由 tushare 的 "YYYYMMDD" 转 DATE：财务报告期格式稳定，
--     转成 DATE 后区间查询、排序都不用再拼字符串（不像 list_date 可能出现 00000000）；
--   · 数值列统一 DECIMAL(28,6)：tushare 金额类到百亿级、比率类保留 4 位小数，
--     28 位整数 + 6 位小数足够容纳，且避免 FLOAT/DOUBLE 的二进制误差；
--   · update_flag 是 tushare 的更新标识（字符串），保持 VARCHAR。
--
-- 唯一键 uk_ts_code_end_date = (ts_code, end_date)：一期一行，重复同步靠 upsert 覆盖。
-- ============================================================================
CREATE TABLE IF NOT EXISTS `stock_financial_indicator_v2`
(
    `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    `ts_code`     VARCHAR(16)     NOT NULL COMMENT 'TS 代码，如 600519.SH',
    `ann_date`    DATE                     DEFAULT NULL COMMENT '公告日期，tushare YYYYMMDD 转 DATE',
    `end_date`    DATE            NOT NULL COMMENT '报告期，tushare YYYYMMDD 转 DATE',
    `eps`                   DECIMAL(28, 6)          DEFAULT NULL COMMENT '基本每股收益',
    `dt_eps`                DECIMAL(28, 6)          DEFAULT NULL COMMENT '稀释每股收益',
    `total_revenue_ps`      DECIMAL(28, 6)          DEFAULT NULL COMMENT '每股营业总收入',
    `revenue_ps`            DECIMAL(28, 6)          DEFAULT NULL COMMENT '每股营业收入',
    `capital_rese_ps`       DECIMAL(28, 6)          DEFAULT NULL COMMENT '每股资本公积',
    `surplus_rese_ps`       DECIMAL(28, 6)          DEFAULT NULL COMMENT '每股盈余公积',
    `undist_profit_ps`      DECIMAL(28, 6)          DEFAULT NULL COMMENT '每股未分配利润',
    `bps`                   DECIMAL(28, 6)          DEFAULT NULL COMMENT '每股净资产',
    `ocfps`                 DECIMAL(28, 6)          DEFAULT NULL COMMENT '每股经营活动产生的现金流量净额',
    `retainedps`            DECIMAL(28, 6)          DEFAULT NULL COMMENT '每股留存收益',
    `cfps`                  DECIMAL(28, 6)          DEFAULT NULL COMMENT '每股现金流量净额',
    `ebit_ps`               DECIMAL(28, 6)          DEFAULT NULL COMMENT '每股息税前利润',
    `fcff_ps`               DECIMAL(28, 6)          DEFAULT NULL COMMENT '每股企业自由现金流量',
    `fcfe_ps`               DECIMAL(28, 6)          DEFAULT NULL COMMENT '每股股东自由现金流量',
    `diluted2_eps`          DECIMAL(28, 6)          DEFAULT NULL COMMENT '期末摊薄每股收益',
    `extra_item`            DECIMAL(28, 6)          DEFAULT NULL COMMENT '非经常性损益',
    `profit_dedt`           DECIMAL(28, 6)          DEFAULT NULL COMMENT '扣除非经常性损益后的净利润',
    `gross_margin`          DECIMAL(28, 6)          DEFAULT NULL COMMENT '毛利',
    `current_ratio`         DECIMAL(28, 6)          DEFAULT NULL COMMENT '流动比率',
    `quick_ratio`           DECIMAL(28, 6)          DEFAULT NULL COMMENT '速动比率',
    `cash_ratio`            DECIMAL(28, 6)          DEFAULT NULL COMMENT '保守速动比率',
    `netdebt`               DECIMAL(28, 6)          DEFAULT NULL COMMENT '净债务',
    `interestdebt`          DECIMAL(28, 6)          DEFAULT NULL COMMENT '带息债务',
    `current_exint`         DECIMAL(28, 6)          DEFAULT NULL COMMENT '无息流动负债',
    `noncurrent_exint`      DECIMAL(28, 6)          DEFAULT NULL COMMENT '无息非流动负债',
    `tangible_asset`        DECIMAL(28, 6)          DEFAULT NULL COMMENT '有形资产',
    `working_capital`       DECIMAL(28, 6)          DEFAULT NULL COMMENT '营运资金',
    `networking_capital`    DECIMAL(28, 6)          DEFAULT NULL COMMENT '营运流动资本',
    `invest_capital`        DECIMAL(28, 6)          DEFAULT NULL COMMENT '全部投入资本',
    `retained_earnings`     DECIMAL(28, 6)          DEFAULT NULL COMMENT '留存收益',
    `debt_to_assets`        DECIMAL(28, 6)          DEFAULT NULL COMMENT '资产负债率',
    `assets_to_eqt`         DECIMAL(28, 6)          DEFAULT NULL COMMENT '权益乘数',
    `dp_assets_to_eqt`      DECIMAL(28, 6)          DEFAULT NULL COMMENT '权益乘数（杜邦分析）',
    `currentdebt_to_debt`   DECIMAL(28, 6)          DEFAULT NULL COMMENT '流动负债/负债合计',
    `longdeb_to_debt`       DECIMAL(28, 6)          DEFAULT NULL COMMENT '非流动负债/负债合计',
    `debt_to_eqt`           DECIMAL(28, 6)          DEFAULT NULL COMMENT '产权比率',
    `eqt_to_debt`           DECIMAL(28, 6)          DEFAULT NULL COMMENT '归属于母公司的股东权益/负债合计',
    `eqt_to_interestdebt`   DECIMAL(28, 6)          DEFAULT NULL COMMENT '归属于母公司的股东权益/带息债务',
    `eqt_to_talcapital`     DECIMAL(28, 6)          DEFAULT NULL COMMENT '归属于母公司的股东权益/全部投入资本',
    `int_to_talcap`         DECIMAL(28, 6)          DEFAULT NULL COMMENT '带息债务/全部投入资本',
    `tangibleasset_to_debt` DECIMAL(28, 6)          DEFAULT NULL COMMENT '有形资产/负债合计',
    `tangasset_to_intdebt`  DECIMAL(28, 6)          DEFAULT NULL COMMENT '有形资产/带息债务',
    `tangibleasset_to_netdebt` DECIMAL(28, 6)          DEFAULT NULL COMMENT '有形资产/净债务',
    `tbassets_to_totalassets` DECIMAL(28, 6)          DEFAULT NULL COMMENT '有形资产/总资产',
    `ocf_to_debt`           DECIMAL(28, 6)          DEFAULT NULL COMMENT '经营活动现金流量净额/负债合计',
    `ocf_to_shortdebt`      DECIMAL(28, 6)          DEFAULT NULL COMMENT '经营活动现金流量净额/流动负债',
    `ocf_to_interestdebt`   DECIMAL(28, 6)          DEFAULT NULL COMMENT '经营活动现金流量净额/带息债务',
    `ocf_to_netdebt`        DECIMAL(28, 6)          DEFAULT NULL COMMENT '经营活动现金流量净额/净债务',
    `ebit_to_interest`      DECIMAL(28, 6)          DEFAULT NULL COMMENT '已获利息倍数（EBIT/利息费用）',
    `longdebt_to_workingcapital` DECIMAL(28, 6)          DEFAULT NULL COMMENT '长期债务与营运资金比率',
    `ebitda_to_debt`        DECIMAL(28, 6)          DEFAULT NULL COMMENT '息税折旧摊销前利润/负债合计',
    `cash_to_liqdebt`       DECIMAL(28, 6)          DEFAULT NULL COMMENT '货币资金/流动负债',
    `cash_to_liqdebt_withinterest` DECIMAL(28, 6)          DEFAULT NULL COMMENT '货币资金/带息流动负债',
    `op_to_liqdebt`         DECIMAL(28, 6)          DEFAULT NULL COMMENT '营业利润/流动负债',
    `op_to_debt`            DECIMAL(28, 6)          DEFAULT NULL COMMENT '营业利润/负债合计',
    `inv_turn`              DECIMAL(28, 6)          DEFAULT NULL COMMENT '存货周转率',
    `invturn_days`          DECIMAL(28, 6)          DEFAULT NULL COMMENT '存货周转天数',
    `ar_turn`               DECIMAL(28, 6)          DEFAULT NULL COMMENT '应收账款周转率',
    `arturn_days`           DECIMAL(28, 6)          DEFAULT NULL COMMENT '应收账款周转天数',
    `ca_turn`               DECIMAL(28, 6)          DEFAULT NULL COMMENT '流动资产周转率',
    `fa_turn`               DECIMAL(28, 6)          DEFAULT NULL COMMENT '固定资产周转率',
    `total_fa_trun`         DECIMAL(28, 6)          DEFAULT NULL COMMENT '固定资产合计周转率',
    `assets_turn`           DECIMAL(28, 6)          DEFAULT NULL COMMENT '总资产周转率',
    `turn_days`             DECIMAL(28, 6)          DEFAULT NULL COMMENT '营业周期',
    `op_income`             DECIMAL(28, 6)          DEFAULT NULL COMMENT '经营活动净收益',
    `valuechange_income`    DECIMAL(28, 6)          DEFAULT NULL COMMENT '价值变动净收益',
    `interst_income`        DECIMAL(28, 6)          DEFAULT NULL COMMENT '利息费用',
    `daa`                   DECIMAL(28, 6)          DEFAULT NULL COMMENT '折旧与摊销',
    `ebit`                  DECIMAL(28, 6)          DEFAULT NULL COMMENT '息税前利润',
    `ebitda`                DECIMAL(28, 6)          DEFAULT NULL COMMENT '息税折旧摊销前利润',
    `fcff`                  DECIMAL(28, 6)          DEFAULT NULL COMMENT '企业自由现金流量',
    `fcfe`                  DECIMAL(28, 6)          DEFAULT NULL COMMENT '股权自由现金流量',
    `fixed_assets`          DECIMAL(28, 6)          DEFAULT NULL COMMENT '固定资产合计',
    `rd_exp`                DECIMAL(28, 6)          DEFAULT NULL COMMENT '研发投入合计',
    `netprofit_margin`      DECIMAL(28, 6)          DEFAULT NULL COMMENT '销售净利率',
    `grossprofit_margin`    DECIMAL(28, 6)          DEFAULT NULL COMMENT '销售毛利率',
    `cogs_of_sales`         DECIMAL(28, 6)          DEFAULT NULL COMMENT '销售成本率',
    `expense_of_sales`      DECIMAL(28, 6)          DEFAULT NULL COMMENT '销售期间费用率',
    `profit_to_gr`          DECIMAL(28, 6)          DEFAULT NULL COMMENT '净利润/营业总收入',
    `saleexp_to_gr`         DECIMAL(28, 6)          DEFAULT NULL COMMENT '销售费用/营业总收入',
    `adminexp_of_gr`        DECIMAL(28, 6)          DEFAULT NULL COMMENT '管理费用/营业总收入',
    `finaexp_of_gr`         DECIMAL(28, 6)          DEFAULT NULL COMMENT '财务费用/营业总收入',
    `impai_ttm`             DECIMAL(28, 6)          DEFAULT NULL COMMENT '资产减值损失/营业总收入',
    `gc_of_gr`              DECIMAL(28, 6)          DEFAULT NULL COMMENT '营业总成本/营业总收入',
    `op_of_gr`              DECIMAL(28, 6)          DEFAULT NULL COMMENT '营业利润/营业总收入',
    `ebit_of_gr`            DECIMAL(28, 6)          DEFAULT NULL COMMENT '息税前利润/营业总收入',
    `profit_to_op`          DECIMAL(28, 6)          DEFAULT NULL COMMENT '利润总额/营业收入',
    `profit_prefin_exp`     DECIMAL(28, 6)          DEFAULT NULL COMMENT '扣除财务费用前营业利润',
    `non_op_profit`         DECIMAL(28, 6)          DEFAULT NULL COMMENT '非营业利润',
    `op_to_ebt`             DECIMAL(28, 6)          DEFAULT NULL COMMENT '营业利润/利润总额',
    `nop_to_ebt`            DECIMAL(28, 6)          DEFAULT NULL COMMENT '非营业利润/利润总额',
    `ocf_to_profit`         DECIMAL(28, 6)          DEFAULT NULL COMMENT '经营活动现金流量净额/营业利润',
    `opincome_of_ebt`       DECIMAL(28, 6)          DEFAULT NULL COMMENT '经营活动净收益/利润总额',
    `investincome_of_ebt`   DECIMAL(28, 6)          DEFAULT NULL COMMENT '价值变动净收益/利润总额',
    `n_op_profit_of_ebt`    DECIMAL(28, 6)          DEFAULT NULL COMMENT '营业外收支净额/利润总额',
    `tax_to_ebt`            DECIMAL(28, 6)          DEFAULT NULL COMMENT '所得税/利润总额',
    `dtprofit_to_profit`    DECIMAL(28, 6)          DEFAULT NULL COMMENT '扣除非经常性损益后的净利润/净利润',
    `salescash_to_or`       DECIMAL(28, 6)          DEFAULT NULL COMMENT '销售商品提供劳务收到的现金/营业收入',
    `ocf_to_or`             DECIMAL(28, 6)          DEFAULT NULL COMMENT '经营活动现金流量净额/营业收入',
    `ocf_to_opincome`       DECIMAL(28, 6)          DEFAULT NULL COMMENT '经营活动现金流量净额/经营活动净收益',
    `capitalized_to_da`     DECIMAL(28, 6)          DEFAULT NULL COMMENT '资本支出/折旧和摊销',
    `roe`                   DECIMAL(28, 6)          DEFAULT NULL COMMENT '净资产收益率',
    `roe_waa`               DECIMAL(28, 6)          DEFAULT NULL COMMENT '加权平均净资产收益率',
    `roe_dt`                DECIMAL(28, 6)          DEFAULT NULL COMMENT '扣除非经常性损益后的净资产收益率',
    `roa`                   DECIMAL(28, 6)          DEFAULT NULL COMMENT '总资产报酬率',
    `npta`                  DECIMAL(28, 6)          DEFAULT NULL COMMENT '总资产净利润',
    `roic`                  DECIMAL(28, 6)          DEFAULT NULL COMMENT '投入资本回报率',
    `roe_yearly`            DECIMAL(28, 6)          DEFAULT NULL COMMENT '年化净资产收益率',
    `roa2_yearly`           DECIMAL(28, 6)          DEFAULT NULL COMMENT '年化总资产报酬率',
    `roa_yearly`            DECIMAL(28, 6)          DEFAULT NULL COMMENT '年化总资产净利率',
    `roa_dp`                DECIMAL(28, 6)          DEFAULT NULL COMMENT '总资产净利率（杜邦分析）',
    `roic_yearly`           DECIMAL(28, 6)          DEFAULT NULL COMMENT '年化投入资本回报率',
    `roe_avg`               DECIMAL(28, 6)          DEFAULT NULL COMMENT '平均净资产收益率（增发条件）',
    `ca_to_assets`          DECIMAL(28, 6)          DEFAULT NULL COMMENT '流动资产/总资产',
    `nca_to_assets`         DECIMAL(28, 6)          DEFAULT NULL COMMENT '非流动资产/总资产',
    `q_opincome`            DECIMAL(28, 6)          DEFAULT NULL COMMENT '经营活动单季度净收益',
    `q_investincome`        DECIMAL(28, 6)          DEFAULT NULL COMMENT '价值变动单季度净收益',
    `q_dtprofit`            DECIMAL(28, 6)          DEFAULT NULL COMMENT '扣非后单季度净利润',
    `q_eps`                 DECIMAL(28, 6)          DEFAULT NULL COMMENT '每股收益（单季度）',
    `q_netprofit_margin`    DECIMAL(28, 6)          DEFAULT NULL COMMENT '销售净利率（单季度）',
    `q_gsprofit_margin`     DECIMAL(28, 6)          DEFAULT NULL COMMENT '销售毛利率（单季度）',
    `q_exp_to_sales`        DECIMAL(28, 6)          DEFAULT NULL COMMENT '销售期间费用率（单季度）',
    `q_profit_to_gr`        DECIMAL(28, 6)          DEFAULT NULL COMMENT '净利润/营业总收入（单季度）',
    `q_saleexp_to_gr`       DECIMAL(28, 6)          DEFAULT NULL COMMENT '销售费用/营业总收入（单季度）',
    `q_adminexp_to_gr`      DECIMAL(28, 6)          DEFAULT NULL COMMENT '管理费用/营业总收入（单季度）',
    `q_finaexp_to_gr`       DECIMAL(28, 6)          DEFAULT NULL COMMENT '财务费用/营业总收入（单季度）',
    `q_impair_to_gr_ttm`    DECIMAL(28, 6)          DEFAULT NULL COMMENT '资产减值损失/营业总收入（单季度）',
    `q_gc_to_gr`            DECIMAL(28, 6)          DEFAULT NULL COMMENT '营业总成本/营业总收入（单季度）',
    `q_op_to_gr`            DECIMAL(28, 6)          DEFAULT NULL COMMENT '营业利润/营业总收入（单季度）',
    `q_roe`                 DECIMAL(28, 6)          DEFAULT NULL COMMENT '净资产收益率（单季度）',
    `q_dt_roe`              DECIMAL(28, 6)          DEFAULT NULL COMMENT '扣非净资产收益率（单季度）',
    `q_npta`                DECIMAL(28, 6)          DEFAULT NULL COMMENT '总资产净利润（单季度）',
    `q_opincome_to_ebt`     DECIMAL(28, 6)          DEFAULT NULL COMMENT '经营活动净收益/利润总额（单季度）',
    `q_investincome_to_ebt` DECIMAL(28, 6)          DEFAULT NULL COMMENT '价值变动净收益/利润总额（单季度）',
    `q_dtprofit_to_profit`  DECIMAL(28, 6)          DEFAULT NULL COMMENT '扣非净利润/净利润（单季度）',
    `q_salescash_to_or`     DECIMAL(28, 6)          DEFAULT NULL COMMENT '销售商品提供劳务收到的现金/营业收入（单季度）',
    `q_ocf_to_sales`        DECIMAL(28, 6)          DEFAULT NULL COMMENT '经营现金流/营业收入（单季度）',
    `q_ocf_to_or`           DECIMAL(28, 6)          DEFAULT NULL COMMENT '经营现金流/经营活动净收益（单季度）',
    `basic_eps_yoy`         DECIMAL(28, 6)          DEFAULT NULL COMMENT '基本每股收益同比增长率（%）',
    `dt_eps_yoy`            DECIMAL(28, 6)          DEFAULT NULL COMMENT '稀释每股收益同比增长率（%）',
    `cfps_yoy`              DECIMAL(28, 6)          DEFAULT NULL COMMENT '每股经营现金流同比增长率（%）',
    `op_yoy`                DECIMAL(28, 6)          DEFAULT NULL COMMENT '营业利润同比增长率（%）',
    `ebt_yoy`               DECIMAL(28, 6)          DEFAULT NULL COMMENT '利润总额同比增长率（%）',
    `netprofit_yoy`         DECIMAL(28, 6)          DEFAULT NULL COMMENT '归母净利润同比增长率（%）',
    `dt_netprofit_yoy`      DECIMAL(28, 6)          DEFAULT NULL COMMENT '扣非归母净利润同比增长率（%）',
    `ocf_yoy`               DECIMAL(28, 6)          DEFAULT NULL COMMENT '经营现金流同比增长率（%）',
    `roe_yoy`               DECIMAL(28, 6)          DEFAULT NULL COMMENT '净资产收益率（摊薄）同比增长率（%）',
    `bps_yoy`               DECIMAL(28, 6)          DEFAULT NULL COMMENT '每股净资产相对年初增长率（%）',
    `assets_yoy`            DECIMAL(28, 6)          DEFAULT NULL COMMENT '资产总计相对年初增长率（%）',
    `eqt_yoy`               DECIMAL(28, 6)          DEFAULT NULL COMMENT '归母股东权益相对年初增长率（%）',
    `tr_yoy`                DECIMAL(28, 6)          DEFAULT NULL COMMENT '营业总收入同比增长率（%）',
    `or_yoy`                DECIMAL(28, 6)          DEFAULT NULL COMMENT '营业收入同比增长率（%）',
    `equity_yoy`            DECIMAL(28, 6)          DEFAULT NULL COMMENT '净资产同比增长率（%）',
    `q_gr_yoy`              DECIMAL(28, 6)          DEFAULT NULL COMMENT '营业总收入同比增长率（%，单季度）',
    `q_gr_qoq`              DECIMAL(28, 6)          DEFAULT NULL COMMENT '营业总收入环比增长率（%，单季度）',
    `q_sales_yoy`           DECIMAL(28, 6)          DEFAULT NULL COMMENT '营业收入同比增长率（%，单季度）',
    `q_sales_qoq`           DECIMAL(28, 6)          DEFAULT NULL COMMENT '营业收入环比增长率（%，单季度）',
    `q_op_yoy`              DECIMAL(28, 6)          DEFAULT NULL COMMENT '营业利润同比增长率（%，单季度）',
    `q_op_qoq`              DECIMAL(28, 6)          DEFAULT NULL COMMENT '营业利润环比增长率（%，单季度）',
    `q_profit_yoy`          DECIMAL(28, 6)          DEFAULT NULL COMMENT '净利润同比增长率（%，单季度）',
    `q_profit_qoq`          DECIMAL(28, 6)          DEFAULT NULL COMMENT '净利润环比增长率（%，单季度）',
    `q_netprofit_yoy`       DECIMAL(28, 6)          DEFAULT NULL COMMENT '归母净利润同比增长率（%，单季度）',
    `q_netprofit_qoq`       DECIMAL(28, 6)          DEFAULT NULL COMMENT '归母净利润环比增长率（%，单季度）',
    `update_flag` VARCHAR(8)              DEFAULT NULL COMMENT '更新标识',
    `created_at`  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_ts_code_end_date` (`ts_code`, `end_date`),
    KEY `idx_end_date` (`end_date`),
    -- 选股用：uk 是 (ts_code, end_date)，只按期限筛时用不上它；
    -- idx_end_date 里只有 (end_date, id)，扫出来还得逐行回 pk 取 ts_code 和指标列。
    -- (end_date, ts_code) 让「某一期全市场」这个入口能只读索引就拿到 ts_code 集合，
    -- 且天然按 ts_code 有序，省掉 ORDER BY ts_code 的 filesort。
    KEY `idx_end_ts` (`end_date`, `ts_code`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT ='财务关键指标 v2（tushare 宽表，一期一行）';


-- ============================================================================
-- 以下三张是 v2 的「按 ts_code 落库」表，分别对应 Python 服务：
--   日线行情     GET /api/v2/stocks/get-stock-price      （tushare daily）
--   股东户数     GET /api/v2/stocks/get-shareholder-total（tushare stk_holdernumber）
--   分红送股     GET /api/v2/stocks/get-share-out-bonus  （tushare dividend）
--
-- 与 v1 四张表的三个差别（都是刻意的，不是历史包袱）：
--   1. 幂等键用 ts_code（600519.SH）而不是 6 位 code：v2 全程 tushare 口径，
--      用 code 做键会丢掉交易所后缀，与 stock_code_name_v2 无法直接 join；
--   2. 日期列一律 DATE：tushare 给的是 "YYYYMMDD" 文本，落库前解析。
--      解析失败的行直接跳过并计入 skipped —— 日期是唯一键的一部分，存不下就没法幂等；
--   3. 数值列一律 DECIMAL：价格、分红要参与收益率/股息率计算，FLOAT 的二进制误差会滚雪球。
--
-- 三张表都保留 created_at / updated_at：v1 的表也有，排查「这条是哪次同步写的」时唯一可依的线索。
-- ============================================================================


-- 每日指标（tushare daily_basic）
-- 幂等键 (ts_code, trade_date)：一只股票一个交易日只有一行。
-- 这张表**不是 K 线表**：daily_basic 只给收盘价 + 换手/量比 + PE/PB/PS/股息率 + 股本市值，
-- 没有开高低收、没有成交量额。要 K 线请另建 daily 表，两者不要混在一张表里。
-- 不建 adjust 列是刻意的：daily_basic 的 close 只有当日（不复权）口径。
-- 列名与 tushare 原生字段一一对应，便于和上游报文逐列对照；`close` 是 MySQL 关键字，SQL 里需反引号。
-- 单位保持上游原值：total_share/float_share/free_share 是**万股**，total_mv/circ_mv 是**万元**，
-- turnover_rate/dv_ratio 等是百分数（%）—— 落库不做换算，换算了就再也对不回上游。
CREATE TABLE IF NOT EXISTS `stock_price_daily_v2`
(
    `id`              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    `ts_code`         VARCHAR(16)     NOT NULL COMMENT 'TS 代码，如 600519.SH',
    `trade_date`      DATE            NOT NULL COMMENT '交易日',
    `close`           DECIMAL(20, 4)           DEFAULT NULL COMMENT '当日收盘价（元）',
    `turnover_rate`   DECIMAL(20, 4)           DEFAULT NULL COMMENT '换手率（%）：成交量/无限售流通股数',
    `turnover_rate_f` DECIMAL(20, 4)           DEFAULT NULL COMMENT '换手率（%，自由流通股）',
    `volume_ratio`    DECIMAL(20, 4)           DEFAULT NULL COMMENT '量比（VOL/MA）',
    `pe`              DECIMAL(20, 4)           DEFAULT NULL COMMENT '市盈率（总市值/净利润），亏损为 NULL',
    `pe_ttm`          DECIMAL(20, 4)           DEFAULT NULL COMMENT '市盈率 TTM，亏损为 NULL',
    `pb`              DECIMAL(20, 4)           DEFAULT NULL COMMENT '市净率（总市值/(净资产-其他权益工具)）',
    `ps`              DECIMAL(20, 4)           DEFAULT NULL COMMENT '市销率（总市值/营业收入，最新年报）',
    `ps_ttm`          DECIMAL(20, 4)           DEFAULT NULL COMMENT '市销率 TTM',
    `dv_ratio`        DECIMAL(20, 4)           DEFAULT NULL COMMENT '股息率（%），除息日在去年期间的派现',
    `dv_ttm`          DECIMAL(20, 4)           DEFAULT NULL COMMENT '股息率 TTM（%），近 12 个月派现',
    `total_share`     DECIMAL(24, 4)           DEFAULT NULL COMMENT '总股本（万股）',
    `float_share`     DECIMAL(24, 4)           DEFAULT NULL COMMENT '流通股本（万股）',
    `free_share`      DECIMAL(24, 4)           DEFAULT NULL COMMENT '自由流通股本（万股）',
    `total_mv`        DECIMAL(24, 4)           DEFAULT NULL COMMENT '总市值（万元）',
    `circ_mv`         DECIMAL(24, 4)           DEFAULT NULL COMMENT '流通市值（万元）',
    `created_at`      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_ts_code_trade_date` (`ts_code`, `trade_date`),
    -- 按交易日拉全市场（"某天所有股票"）时的入口；按股票查区间走上面的唯一索引最左前缀
    KEY `idx_trade_date` (`trade_date`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT ='每日指标 v2（tushare daily_basic）';


-- 历史股东户数（tushare stk_holdernumber）
-- 幂等键 (ts_code, end_date)：一只股票一个报告期末一条。
-- end_date 是「截止日期（报告期末）」，ann_date 是「公告日期」，两者含义不同，别混用：
-- 按公告日区间分批拉取时（上游单次上限 5500 行），落库仍然按截止日期做幂等键。
-- holder_num 允许 NULL：tushare 偶发给空值，置 0 会把「未知」当成「零股东」，是更糟的错误。
CREATE TABLE IF NOT EXISTS `stock_shareholder_total_v2`
(
    `id`         BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    `ts_code`    VARCHAR(16)     NOT NULL COMMENT 'TS 代码，如 600519.SH',
    `end_date`   DATE            NOT NULL COMMENT '截止日期（报告期末）',
    `ann_date`   DATE                     DEFAULT NULL COMMENT '公告日期',
    `holder_num` BIGINT                   DEFAULT NULL COMMENT '股东户数',
    `created_at` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at` DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_ts_code_end_date` (`ts_code`, `end_date`),
    -- 「某个报告期全市场股东户数」是最常见的横向对比查询
    KEY `idx_end_date` (`end_date`),
    -- 选股用：uk 里不含 holder_num，查「某期全市场股东户数」要回表；
    -- 带上 holder_num 之后，单期横向对比 / 排序 / 阈值过滤都能只读索引完成。
    KEY `idx_end_ts_holder` (`end_date`, `ts_code`, `holder_num`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT ='历史股东户数 v2（tushare stk_holdernumber）';


-- 分红送股（tushare dividend）
-- 幂等键不是 (ts_code, end_date)：同一分红年度会有多条进度记录
-- （预披露 / 预案 / 股东大会通过 / 实施），只用两列会把「实施」覆盖成「预案」。
-- 加上 div_proc 之后，一个分红年度最多留 4 行，语义正好是「同一方案的四个阶段」。
--
-- 刻意**不把 ann_date 放进唯一键**：上游对同一 (股票, 年度, 进度) 会给出同一公告日的两条记录，
-- 数值有微差（实测 600519.SH 的 2025 年报预案：cash_div_tax 28.02423 / 27.993），
-- 放进键里等于承认它们是两条不同数据，只会让表里堆积永远对不上的重复行。
-- 因此 ann_date 只作为普通列（后写覆盖），同一键的重复行在 service 层去重并计入 skipped。
--
-- 取最终方案请筛 div_proc='实施'：只有这一条的 ex_date / record_date / cash_div 是最终值。
-- div_proc 声明成 NOT NULL DEFAULT ''：唯一键里的 NULL 不参与去重（MySQL 允许多行 NULL），
-- 一旦上游漏给进度，重复同步就会不断插新行。
CREATE TABLE IF NOT EXISTS `stock_share_out_bonus_v2`
(
    `id`            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    `ts_code`       VARCHAR(16)     NOT NULL COMMENT 'TS 代码，如 600519.SH',
    `end_date`      DATE            NOT NULL COMMENT '分红年度（报告期末）',
    `ann_date`      DATE                     DEFAULT NULL COMMENT '公告日（预案、决案）',
    `div_proc`      VARCHAR(32)     NOT NULL DEFAULT '' COMMENT '实施进度：预披露/预案/股东大会通过/实施',
    `stk_div`       DECIMAL(20, 6)           DEFAULT NULL COMMENT '每股送转合计（股）',
    `stk_bo_rate`   DECIMAL(20, 6)           DEFAULT NULL COMMENT '每股送股比例（股）',
    `stk_co_rate`   DECIMAL(20, 6)           DEFAULT NULL COMMENT '每股转增比例（股）',
    `cash_div`      DECIMAL(20, 6)           DEFAULT NULL COMMENT '每股分红（税后，元）',
    `cash_div_tax`  DECIMAL(20, 6)           DEFAULT NULL COMMENT '每股分红（税前，元）',
    `record_date`   DATE                     DEFAULT NULL COMMENT '股权登记日',
    `ex_date`       DATE                     DEFAULT NULL COMMENT '除权除息日',
    `pay_date`      DATE                     DEFAULT NULL COMMENT '派息日',
    `div_listdate`  DATE                     DEFAULT NULL COMMENT '红股上市日',
    `imp_ann_date`  DATE                     DEFAULT NULL COMMENT '实施公告日',
    `base_date`     DATE                     DEFAULT NULL COMMENT '基准日（文档标N，默认不返回）',
    `base_share`    DECIMAL(24, 4)           DEFAULT NULL COMMENT '基准股本（万股，文档标N）',
    `created_at`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_ts_code_end_proc` (`ts_code`, `end_date`, `div_proc`),
    -- 「某天除权除息的所有股票」：算股息率、校正前复权价格都要按 ex_date 反查
    KEY `idx_ex_date` (`ex_date`),
    KEY `idx_ts_code_ex_date` (`ts_code`, `ex_date`),
    -- 选股用：uk 首列是 ts_code，`WHERE div_proc='实施' AND end_date>=?`（按分红年度筛）
    -- 用不上任何现有索引，只能全表扫。div_proc 打头让「只看最终方案」先命中，
    -- 第二列 ex_date 再收窄除权日区间 —— 股息率计算走的正是这个组合。
    KEY `idx_proc_ex` (`div_proc`, `ex_date`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT ='分红送股 v2（tushare dividend）';


-- ============================================================================
-- 选股补索引（幂等，可反复执行）
--
-- 为什么单独一段 ALTER 而不是只改上面的 CREATE TABLE：
-- CREATE TABLE IF NOT EXISTS 对已存在的表是空操作，光改建表语句不会给已有库补索引。
-- MySQL 8 没有 ADD INDEX IF NOT EXISTS（那是 MariaDB 的语法），
-- 所以先用 information_schema 探一下，没有才 ADD。
--
-- 三个索引都不是给同步用的（同步全靠各表的幂等键），是给「选股」用的：
--   idx_end_ts         (end_date, ts_code)                 单期全市场扫完直接拿 ts_code，不回表、不 filesort
--   idx_end_ts_holder  (end_date, ts_code, holder_num)     单期股东户数横向对比纯索引完成
--   idx_proc_ex        (div_proc, ex_date)                 按「实施 + 除权日区间」筛分红不再全表扫
--
-- 代价是写入：每期 5000+ 行 upsert 时，多一个二级索引就多一次索引维护。
-- 实测建表阶段为空表，所以现在补是零成本；数据铺满之后再补要等重建索引。
--
-- 如果客户端不支持 DELIMITER（部分图形工具会报错），直接手工执行这三句即可：
--   ALTER TABLE stock_financial_indicator_v2 ADD KEY idx_end_ts (`end_date`, `ts_code`);
--   ALTER TABLE stock_shareholder_total_v2  ADD KEY idx_end_ts_holder (`end_date`, `ts_code`, `holder_num`);
--   ALTER TABLE stock_share_out_bonus_v2    ADD KEY idx_proc_ex (`div_proc`, `ex_date`);
-- 重复执行会报 1061 Duplicate key name，忽略即可。
-- ============================================================================
DROP PROCEDURE IF EXISTS `sp_add_index_if_absent`;

DELIMITER $$

CREATE PROCEDURE `sp_add_index_if_absent`(
    IN p_table VARCHAR(64), IN p_index VARCHAR(64), IN p_cols VARCHAR(255))
BEGIN
    IF NOT EXISTS (SELECT 1
                   FROM information_schema.STATISTICS
                   WHERE TABLE_SCHEMA = DATABASE()
                     AND TABLE_NAME = p_table
                     AND INDEX_NAME = p_index) THEN
        SET @ddl = CONCAT('ALTER TABLE `', p_table, '` ADD KEY `', p_index, '` (', p_cols, ')');
        PREPARE stmt FROM @ddl;
        EXECUTE stmt;
        DEALLOCATE PREPARE stmt;
    END IF;
END$$

DELIMITER ;

CALL `sp_add_index_if_absent`('stock_financial_indicator_v2', 'idx_end_ts',        '`end_date`, `ts_code`');
CALL `sp_add_index_if_absent`('stock_shareholder_total_v2',   'idx_end_ts_holder', '`end_date`, `ts_code`, `holder_num`');
CALL `sp_add_index_if_absent`('stock_share_out_bonus_v2',     'idx_proc_ex',       '`div_proc`, `ex_date`');

DROP PROCEDURE IF EXISTS `sp_add_index_if_absent`;


-- ============================================================================
-- 通用同步任务体系（三张表）：任务主表 / 任务明细表 / 同步检查点表
--
-- 为什么不用旧的 stock_sync_task：
--   旧表是「每只股票 × 每类数据一行、覆盖式更新」的最近状态账本：没有任务号、没有历史、
--   也没有把几千次上游调用拆开。实际同步里一次任务可能展开成几千个上游调用
--   （历史股东户数 / 分红按股票逐只约 5500+ 次），任何一次超时只应重跑那一个调用，
--   而不是整批重新来过。所以单拆三张表，各管一件事：
--     sync_task_v2         一个同步任务（任务号、模式、数据窗口、总状态、汇总计数）
--     sync_task_detail_v2  一个上游调用 = 一条明细（最小可重试单元，任务内几千行）
--     sync_checkpoint_v2   每个数据域一条水位线（增量窗口的唯一输入）
--
-- 关键约定（改表/写代码前先看）：
-- 1. 任务进度（跑到第几条）以明细表 status 为准，不写 checkpoint；checkpoint 只存数据水位线。
--    执行时间（started_at / finished_at）与业务数据窗口（data_start_date / data_end_date）分列：
--    补历史任务可能今天跑、覆盖的是 2015 年的数据，两者不能互相冒充。
-- 2. 明细在任务创建时一次性展开（500 条一批批量插入）：detail_count 从开始就已知，
--    「重跑失败」只是按 status='FAILED' 查出来，进度 / 重跑都不用再推算。
-- 3. 明细五态：PENDING / RUNNING / SUCCESS / EMPTY / FAILED。
--    EMPTY = 上游正常返回 0 行（非交易日、无公告、报告期未披露），不算失败、不参与重跑；
--    单列出来是为了不让非交易日天天刷出 FAILED，也不让它冒充「有数据的成功」。
-- 4. 只有任务整体 SUCCESS 才推进水位线；PARTIAL_SUCCESS / FAILED / CANCELED 一律不推进，
--    否则失败的窗口会被下一轮增量当成「已同步」永久跳过。重跑沿用原任务的 data_end_date，
--    重跑全部成功后由同一任务推进原窗口的水位。
-- 5. 两种恢复动作不要混：
--    续跑（resume）：进程中断导致明细停在 RUNNING → 同一任务把 RUNNING 明细重置为 PENDING 继续，任务号不变；
--    重跑（retry）：已结束但有 FAILED 明细 → 同一任务把 FAILED 明细重置为 PENDING、状态打回 PENDING，
--                  已 SUCCESS / EMPTY 的明细不动；不新建任务，同一 task_no 重跑成功后直接变 SUCCESS。
--                  代价是首跑失败原因被覆盖，只保留 attempt_count 能看出重试次数。
-- 6. 明细执行不加事务包 HTTP（延续项目约定：20s 读超时不能占连接）；
--    任务收尾（重算计数 + 总状态 + 推进水位线）是纯本地写，放同一个事务。
-- 7. 表间不建物理外键，只靠 task_id / task_no 逻辑关联（与项目其它表一致）。
--
-- 五类数据域的明细拆分与水位口径（代码里按 task_type 分支）：
--   STOCK_BASIC          全市场快照 1 次调用            → 1 条明细 biz_key=ALL
--                        水位 cursor=SNAPSHOT，data_end_date=快照当天
--   PRICE_DAILY          每日指标（daily_basic）按交易日 → 每个工作日 1 条 biz_key=DATE:yyyyMMdd
--                        （非交易日上游返回空列表，记 EMPTY 不记 FAILED）
--                        水位 cursor=TRADE_DATE，data_end_date=区间止（默认今天）
--   FINANCIAL_INDICATOR  按报告期，一期约 7000 行（宽表）→ 每期 1 条 biz_key=PERIOD:yyyyMMdd
--                        水位 cursor=END_DATE，data_end_date=最后季末（注意不是今天）
--   SHAREHOLDER_TOTAL    全量：按股票逐只约 5600 次      → 每只 1 条 biz_key=TS:600519.SH
--                        增量：按公告日逐日               → 每天 1 条 biz_key=ANN:yyyyMMdd
--                        水位 cursor=ANN_DATE，data_end_date=公告已覆盖到的日期
--   SHARE_OUT_BONUS      全量：按股票逐只约 5600 次      → 每只 1 条 biz_key=TS:600519.SH
--                        增量：同一窗口双通道（ann_date + imp_ann_date）→ 每天 2 条
--                              biz_key=ANN:yyyyMMdd / IMP:yyyyMMdd
--                        水位 cursor=ANN_DATE，表示「两个通道都覆盖到该公告日」：
--                        同一 (ts_code,end_date,div_proc) 从预案变实施只改 imp_ann_date 不改 ann_date，
--                        只扫 ann_date 会漏掉状态推进，所以必须双通道都成功才推进。
--   扩展新数据域时按同样思路：选「调用次数可控 + 失败重跑粒度合适」的最小单元做明细。
-- ============================================================================

-- 任务主表：一次同步 = 一行。task_no 是对外展示和重跑的唯一凭据（id 只在库内用）。
-- task_name 是用户建任务时填的名称（纯展示/检索，不参与幂等）；状态多一个 PAUSED：
-- 暂停是「保留未执行明细、下次 start 原任务续跑」，不是终态也不是取消。
-- 幂等键 idempotency_key 只给定时任务用：唯一索引允许多个 NULL，手工任务不传可重复创建；
-- 同一个「类型+窗口」的定时任务撞键时直接取已有任务，不会重复刷出上千次上游请求。
CREATE TABLE IF NOT EXISTS `sync_task_v2`
(
    `id`                 BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    `task_no`            VARCHAR(40)     NOT NULL COMMENT '业务任务号，唯一；格式如 HLD20261224185000-7F3A（域前缀+时间+随机），重跑/排障凭此查询',
    `task_name`          VARCHAR(128)    NOT NULL COMMENT '任务名称（创建时必填）：给调用方展示/检索用，不参与幂等',
    `task_type`          VARCHAR(32)     NOT NULL COMMENT '数据域：STOCK_BASIC / PRICE_DAILY / FINANCIAL_INDICATOR / SHAREHOLDER_TOTAL / SHARE_OUT_BONUS',
    `sync_mode`          VARCHAR(16)     NOT NULL COMMENT '同步模式：FULL 全量 / INCREMENTAL 增量（水位到本次）/ RANGE 指定期间；重跑任务沿用原任务模式',
    `status`             VARCHAR(16)     NOT NULL DEFAULT 'PENDING' COMMENT '任务状态：PENDING 待执行 / RUNNING 执行中 / PAUSED 已暂停（保留未执行明细，可再次开始续跑）/ SUCCESS 全部明细成功或空结果 / PARTIAL_SUCCESS 有成功也有失败 / FAILED 全部失败或任务级异常 / CANCELED 人工取消',
    `idempotency_key`    VARCHAR(128)             DEFAULT NULL COMMENT '幂等键（可空）：定时任务用「数据域:窗口」防重，如 INCREMENTAL:SHAREHOLDER_TOTAL:2026-12-24；手工任务为 NULL',
    `params_json`        JSON                     DEFAULT NULL COMMENT '任务入参快照：创建时的请求口径（lookbackDays / 指定区间等），重跑与审计按此还原，不受后续配置变化影响',
    `data_start_date`    DATE                     DEFAULT NULL COMMENT '业务数据窗口起（含）；FULL 可为空，RANGE 为指定起日，INCREMENTAL 为窗口起点',
    `data_end_date`      DATE                     DEFAULT NULL COMMENT '业务数据窗口止（含），也是水位推进的目标值；指标类填最后报告期末，公告类填覆盖到的公告日，快照类填当天',
    `advance_checkpoint` TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '任务 SUCCESS 后是否推进水位线：FULL/INCREMENTAL=1，RANGE（补历史/指定期间）不改水位=0',
    `retry_of_task_id`   BIGINT UNSIGNED          DEFAULT NULL COMMENT '历史字段（旧版新建重跑任务模式用）：现在 retry 在原任务上就地重置，新任务恒为 NULL',
    `detail_count`       INT UNSIGNED    NOT NULL DEFAULT 0 COMMENT '明细总数（缓存值，权威值以明细表 COUNT(*) 为准，收尾时重算）',
    `success_count`      INT UNSIGNED    NOT NULL DEFAULT 0 COMMENT '成功明细数（status=SUCCESS，不含 EMPTY）',
    `empty_count`        INT UNSIGNED    NOT NULL DEFAULT 0 COMMENT '空结果明细数（status=EMPTY，正常完成但 0 行）',
    `failed_count`       INT UNSIGNED    NOT NULL DEFAULT 0 COMMENT '失败明细数（status=FAILED，可重跑）',
    `total_rows`         BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '上游返回行数合计（明细 total_rows 之和）',
    `saved_rows`         BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '可入库行数合计（明细 saved_rows 之和）',
    `skipped_rows`       BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '过滤/去重跳过行数合计（明细 skipped_rows 之和）',
    `attempt_count`      INT UNSIGNED    NOT NULL DEFAULT 0 COMMENT '任务被领取执行次数（含续跑与就地重跑，每次 start 进入 RUNNING 加 1）',
    `error_msg`          VARCHAR(500)             DEFAULT NULL COMMENT '任务级失败原因（展开明细失败 / 执行崩溃等），截断 500 字',
    `started_at`         DATETIME                 DEFAULT NULL COMMENT '最近一次开始执行时间',
    `finished_at`        DATETIME                 DEFAULT NULL COMMENT '最近一次进入终态的时间；未结束为 NULL',
    `created_at`         DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`         DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_task_no` (`task_no`),
    UNIQUE KEY `uk_idempotency_key` (`idempotency_key`),
    KEY `idx_retry_of` (`retry_of_task_id`),
    KEY `idx_status_created` (`status`, `created_at`),
    KEY `idx_type_status_created` (`task_type`, `status`, `created_at`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT ='同步任务主表：一次同步=一个任务';


-- 任务明细表：一个上游调用 = 一行，是执行与重跑的最小单元。
-- 唯一键 (task_id, biz_key) 保证同一任务内同一单元只有一行：重跑是在原任务上把 FAILED 明细重置为 PENDING，
-- 同一任务内重试只会更新同一行，不会攒重复明细。
-- biz_key 由业务域自己拼（调用前就能确定）：ALL / PERIOD:20250930 / TS:600519.SH / ANN:20261224 / IMP:20261224；
-- 结构化列 ts_code / biz_date 只用于排查（按股票看失败记录、按日期看覆盖），执行时一律读 params_json。
CREATE TABLE IF NOT EXISTS `sync_task_detail_v2`
(
    `id`            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    `task_id`       BIGINT UNSIGNED NOT NULL COMMENT '所属任务 id（sync_task_v2.id，逻辑关联，不建物理外键）',
    `biz_key`       VARCHAR(128)    NOT NULL COMMENT '任务内明细业务键（幂等键）：TS:600519.SH / PERIOD:20250930 / ANN:20261224 / IMP:20261224 / ALL',
    `ts_code`       VARCHAR(16)              DEFAULT NULL COMMENT '股票维度单元的 TS 代码（如 600519.SH）；按日期/期次展开的明细为 NULL',
    `biz_date`      DATE                     DEFAULT NULL COMMENT '业务日期：公告类=公告日；指标类=报告期末；行情类=交易日；整表快照/按股票全历史为 NULL',
    `params_json`   JSON                     DEFAULT NULL COMMENT '本次上游调用的入参快照（如 {"tsCode":"600519.SH"} / {"period":"20250930"} / {"annDate":"20261224"}），重跑原样使用',
    `status`        VARCHAR(16)     NOT NULL DEFAULT 'PENDING' COMMENT '明细状态：PENDING 待执行 / RUNNING 执行中 / SUCCESS 成功 / EMPTY 上游正常返回 0 行（非交易日/无公告等，不算失败、不重跑） / FAILED 失败（可重跑）',
    `total_rows`    INT UNSIGNED    NOT NULL DEFAULT 0 COMMENT '上游返回行数',
    `saved_rows`    INT UNSIGNED    NOT NULL DEFAULT 0 COMMENT '可入库/已入库行数',
    `skipped_rows`  INT UNSIGNED    NOT NULL DEFAULT 0 COMMENT '过滤/去重跳过行数',
    `cost_ms`       BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '本明细最近一次执行耗时（毫秒）',
    `attempt_count` INT UNSIGNED    NOT NULL DEFAULT 0 COMMENT '本明细累计执行次数，每次进入 RUNNING 加 1',
    `error_msg`     VARCHAR(500)             DEFAULT NULL COMMENT '最近一次失败原因，截断 500 字；SUCCESS/EMPTY 时为 NULL',
    `started_at`    DATETIME                 DEFAULT NULL COMMENT '最近一次开始执行时间',
    `finished_at`   DATETIME                 DEFAULT NULL COMMENT '最近一次结束时间（进入 SUCCESS/EMPTY/FAILED 时写）',
    `created_at`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`    DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_task_biz_key` (`task_id`, `biz_key`),
    KEY `idx_task_status_id` (`task_id`, `status`, `id`),
    KEY `idx_ts_code_status` (`ts_code`, `status`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT ='同步任务明细表：一次上游调用=一条最小可重试单元';


-- 同步检查点表：每个数据域一行水位线（增量窗口的唯一输入），不是任务游标。
-- 注意「无行」与「cursor_date IS NULL」都表示从未成功：增量任务没有基线时应拒绝并提示先跑全量，
-- 不要静默按默认起点扫一年。
-- 水位只进不退（乱序完成、补历史任务、重跑旧窗口都不能把它拉回去），更新用：
--   INSERT ... ON DUPLICATE KEY UPDATE
--     last_success_at = VALUES(last_success_at),
--     last_task_id    = CASE WHEN VALUES(cursor_date) IS NOT NULL
--                              AND (cursor_date IS NULL OR VALUES(cursor_date) >= cursor_date)
--                            THEN VALUES(last_task_id) ELSE last_task_id END,
--     cursor_date     = CASE WHEN VALUES(cursor_date) IS NULL THEN cursor_date
--                            WHEN cursor_date IS NULL OR cursor_date < VALUES(cursor_date) THEN VALUES(cursor_date)
--                            ELSE cursor_date END
--   注意：MySQL 按赋值从左到右求值，last_task_id 必须写在 cursor_date 前面（否则它看到的已是新值，
--   乱序旧任务会把 last_task_id 抢走）；last_task_id 只在「覆盖到当前水位或更晚」时更新，
--   含义是「把水位推到当前值的那个任务」。
-- 快照类（STOCK_BASIC）没有真正的日期水位：cursor_name='SNAPSHOT'，cursor_date 记快照基准日，
-- 新鲜度看 last_success_at；它不参与任何增量窗口推算。
CREATE TABLE IF NOT EXISTS `sync_checkpoint_v2`
(
    `id`              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
    `data_type`       VARCHAR(32)     NOT NULL COMMENT '数据域，与 sync_task_v2.task_type 同值：STOCK_BASIC / PRICE_DAILY / FINANCIAL_INDICATOR / SHAREHOLDER_TOTAL / SHARE_OUT_BONUS',
    `scope_key`       VARCHAR(64)     NOT NULL DEFAULT 'ALL' COMMENT '检查点范围键：全局水位固定 ALL；将来按股票等子范围维护水位时填对应键（如 ts_code）',
    `cursor_name`     VARCHAR(32)     NOT NULL COMMENT '水位线语义：ANN_DATE 公告日 / END_DATE 报告期末 / TRADE_DATE 交易日 / SNAPSHOT 全量快照基准日',
    `cursor_date`     DATE                     DEFAULT NULL COMMENT '已成功覆盖到的业务日期（含当天）；NULL=从未成功（无基线）',
    `last_success_at` DATETIME                 DEFAULT NULL COMMENT '最近一次成功同步完成时间（新鲜度）',
    `last_task_id`    BIGINT UNSIGNED          DEFAULT NULL COMMENT '把水位推到当前 cursor_date 的任务 id（乱序旧任务不覆盖；快照类为最近成功任务）',
    `created_at`      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at`      DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_data_scope` (`data_type`, `scope_key`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT ='同步检查点（数据水位线）：每个数据域一条，只进不退';
