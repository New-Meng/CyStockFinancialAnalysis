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


-- 日线行情：三方 GET /api/v1/stocks/get-stock-price
-- 幂等键必须带 adjust：同一交易日在不复权/前复权/后复权下是三套价格，
-- 只用 (code, trade_date) 会让三种口径互相覆盖，历史序列直接算错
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
    UNIQUE KEY `uk_code_date_adjust` (`code`, `trade_date`, `adjust`),
    KEY `idx_code_date` (`code`, `trade_date`)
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
