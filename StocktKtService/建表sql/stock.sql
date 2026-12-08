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
