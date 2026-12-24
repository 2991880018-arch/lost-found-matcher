-- ====================================================================
-- 失物招领智能匹配系统 - MySQL 建库与建表脚本 (schema.sql)
-- 说明：程序启动时 ItemDao.initTable() 也会通过 PreparedStatement 自动建表
-- ====================================================================

CREATE DATABASE IF NOT EXISTS lost_found
    DEFAULT CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;

USE lost_found;

CREATE TABLE IF NOT EXISTS lost_found_item (
    id            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '记录主键编号',
    item_type     VARCHAR(10)  NOT NULL                COMMENT '记录类型：LOST(寻物) / FOUND(招领)',
    category      VARCHAR(30)  NOT NULL                COMMENT '物品类别：数码电子/校园卡证/书籍文具/生活用品',
    title         VARCHAR(100) NOT NULL                COMMENT '物品名称',
    location      VARCHAR(100) NOT NULL                COMMENT '丢失或拾获地点',
    feature_desc  VARCHAR(300) NOT NULL                COMMENT '物品外观与特征描述',
    contact       VARCHAR(60)  NOT NULL                COMMENT '联系人与联系方式',
    status        VARCHAR(20)  NOT NULL DEFAULT 'OPEN' COMMENT '状态：OPEN(待匹配) / MATCHED(已匹配) / CLAIMED(已认领)',
    matched_id    BIGINT       DEFAULT NULL            COMMENT '智能匹配成功的对方记录ID',
    match_score   INT          NOT NULL DEFAULT 0      COMMENT '智能匹配综合得分(0-100)',
    match_summary VARCHAR(400) DEFAULT ''              COMMENT '匹配得分明细与线下认领核验建议（回写字段）',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '登记时间',
    PRIMARY KEY (id),
    INDEX idx_type_category (item_type, category),
    INDEX idx_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='校园失物招领与智能匹配结果表';
