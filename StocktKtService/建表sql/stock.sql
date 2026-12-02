-- 股票code和名称的映射表
CREATE TABLE IF NOT EXISTS `stock_code_name`
(
    `id`
    BIGINT
    UNSIGNED
    NOT
    NULL
    AUTO_INCREMENT
    COMMENT
    '主键',
    `code`
    VARCHAR
(
    16
) NOT NULL COMMENT '股票代码',
    `name` VARCHAR
(
    64
) NOT NULL COMMENT '股票名称',
    `type` VARCHAR
(
    8
) NOT NULL DEFAULT 'A' COMMENT '市场类型 A/B',
    `created_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `updated_at` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
    ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY
(
    `id`
),
    UNIQUE KEY `uk_code`
(
    `code`
)
    ) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '股票代码名称映射';
