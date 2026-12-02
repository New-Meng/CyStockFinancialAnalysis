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
