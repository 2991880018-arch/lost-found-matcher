package com.lsh.lostfound.dao;

import com.lsh.lostfound.entity.LostFoundItem;
import com.lsh.lostfound.util.DbUtil;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * 失物招领数据访问类（DAO）。
 * 严格遵循规范：
 * 1. 建表及增、查、改、删全部使用 PreparedStatement 与 ? 占位符；
 * 2. 全部 Connection / PreparedStatement / ResultSet 均使用 try-with-resources 自动关闭；
 * 3. 数据库异常包装为清晰的中文业务诊断信息，供上层统一兜底处理。
 */
public class ItemDao {

    private final Properties props;

    public ItemDao(Properties props) {
        if (props == null) {
            throw new IllegalArgumentException("数据库配置 Properties 不能为空");
        }
        this.props = props;
    }

    /**
     * 自动建库并创建 lost_found_item 业务表（幂等执行）。
     */
    public void initTable() {
        String createTableSql = """
                CREATE TABLE IF NOT EXISTS lost_found_item (
                    id            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '记录主键编号',
                    item_type     VARCHAR(10)  NOT NULL                COMMENT '记录类型：LOST/FOUND',
                    category      VARCHAR(30)  NOT NULL                COMMENT '物品类别',
                    title         VARCHAR(100) NOT NULL                COMMENT '物品名称',
                    location      VARCHAR(100) NOT NULL                COMMENT '丢失或拾获地点',
                    feature_desc  VARCHAR(300) NOT NULL                COMMENT '物品外观与特征描述',
                    contact       VARCHAR(60)  NOT NULL                COMMENT '联系人与联系方式',
                    status        VARCHAR(20)  NOT NULL DEFAULT 'OPEN' COMMENT '状态：OPEN/MATCHED/CLAIMED',
                    matched_id    BIGINT       DEFAULT NULL            COMMENT '匹配成功的对方记录ID',
                    match_score   INT          NOT NULL DEFAULT 0      COMMENT '智能匹配综合得分(0-100)',
                    match_summary VARCHAR(400) DEFAULT ''              COMMENT '匹配得分明细与认领核验摘要',
                    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '登记时间',
                    PRIMARY KEY (id),
                    INDEX idx_type_category (item_type, category),
                    INDEX idx_status (status)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='校园失物招领与智能匹配结果表'
                """;
        try {
            DbUtil.ensureDatabaseExists(props);
            try (Connection conn = DbUtil.getConnection(props);
                 PreparedStatement ps = conn.prepareStatement(createTableSql)) {
                ps.executeUpdate();
            }
        } catch (SQLException e) {
            throw new RuntimeException("初始化数据库与建表失败：" + e.getMessage(), e);
        }
    }

    /**
     * 新增一条寻物（LOST）或招领（FOUND）记录，并回填数据库生成的自增主键。
     */
    public LostFoundItem insert(LostFoundItem item) {
        validateItem(item);
        String sql = """
                INSERT INTO lost_found_item
                (item_type, category, title, location, feature_desc, contact, status)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """;

        try (Connection conn = DbUtil.getConnection(props);
             PreparedStatement ps = conn.prepareStatement(sql, PreparedStatement.RETURN_GENERATED_KEYS)) {

            ps.setString(1, item.getItemType().trim().toUpperCase());
            ps.setString(2, item.getCategory().trim());
            ps.setString(3, item.getTitle().trim());
            ps.setString(4, item.getLocation().trim());
            ps.setString(5, item.getFeatureDesc().trim());
            ps.setString(6, item.getContact().trim());
            ps.setString(7, LostFoundItem.STATUS_OPEN);
            ps.executeUpdate();

            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    item.setId(keys.getLong(1));
                    item.setStatus(LostFoundItem.STATUS_OPEN);
                    return item;
                }
            }
            throw new RuntimeException("新增记录失败：未获取到数据库自增主键");
        } catch (SQLException e) {
            throw new RuntimeException("新增失物招领记录失败：" + e.getMessage(), e);
        }
    }

    /**
     * 查询全部有效记录，按主键升序返回集合。
     */
    public List<LostFoundItem> findAll() {
        String sql = """
                SELECT id, item_type, category, title, location, feature_desc,
                       contact, status, matched_id, match_score, match_summary
                FROM lost_found_item
                WHERE id > ?
                ORDER BY id ASC
                """;
        List<LostFoundItem> list = new ArrayList<>();

        try (Connection conn = DbUtil.getConnection(props);
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setLong(1, 0L);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapRow(rs));
                }
            }
            return list;
        } catch (SQLException e) {
            throw new RuntimeException("查询全部记录失败：" + e.getMessage(), e);
        }
    }

    /**
     * 按主键编号查询单条记录。
     */
    public LostFoundItem findById(long id) {
        String sql = """
                SELECT id, item_type, category, title, location, feature_desc,
                       contact, status, matched_id, match_score, match_summary
                FROM lost_found_item
                WHERE id = ?
                """;

        try (Connection conn = DbUtil.getConnection(props);
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapRow(rs);
                }
            }
            return null;
        } catch (SQLException e) {
            throw new RuntimeException("按编号查询记录失败(id=" + id + ")：" + e.getMessage(), e);
        }
    }

    /**
     * 按状态（如 MATCHED / OPEN）查询记录，用于结果回写后的再次查询验证。
     */
    public List<LostFoundItem> findByStatus(String status) {
        String sql = """
                SELECT id, item_type, category, title, location, feature_desc,
                       contact, status, matched_id, match_score, match_summary
                FROM lost_found_item
                WHERE status = ?
                ORDER BY match_score DESC, id ASC
                """;
        List<LostFoundItem> list = new ArrayList<>();

        try (Connection conn = DbUtil.getConnection(props);
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setString(1, status);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapRow(rs));
                }
            }
            return list;
        } catch (SQLException e) {
            throw new RuntimeException("按状态查询记录失败(status=" + status + ")：" + e.getMessage(), e);
        }
    }

    /**
     * 将程序计算出的智能匹配得分、配对编号与认领核验摘要回写到数据库（改 UPDATE）。
     */
    public boolean updateMatchResult(long id, String status, long matchedId, int matchScore, String matchSummary) {
        String sql = """
                UPDATE lost_found_item
                SET status = ?, matched_id = ?, match_score = ?, match_summary = ?
                WHERE id = ?
                """;

        try (Connection conn = DbUtil.getConnection(props);
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setString(1, status);
            ps.setLong(2, matchedId);
            ps.setInt(3, matchScore);
            ps.setString(4, matchSummary);
            ps.setLong(5, id);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new RuntimeException("回写智能匹配结果失败(id=" + id + ")：" + e.getMessage(), e);
        }
    }

    /**
     * 按主键删除指定记录（删 DELETE）。
     */
    public boolean deleteById(long id) {
        String sql = "DELETE FROM lost_found_item WHERE id = ?";

        try (Connection conn = DbUtil.getConnection(props);
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setLong(1, id);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new RuntimeException("删除记录失败(id=" + id + ")：" + e.getMessage(), e);
        }
    }

    /**
     * 按联系方式标识清理历史演示批次数据，确保端到端演示每次运行可稳定复现。
     */
    public int deleteDemoBatch(String contactSuffix) {
        String sql = "DELETE FROM lost_found_item WHERE contact LIKE ?";

        try (Connection conn = DbUtil.getConnection(props);
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setString(1, "%" + contactSuffix);
            return ps.executeUpdate();
        } catch (SQLException e) {
            throw new RuntimeException("清理历史演示批次数据失败：" + e.getMessage(), e);
        }
    }

    /**
     * 业务入参合法性校验：拦截空字段或非法记录类型。
     */
    private void validateItem(LostFoundItem item) {
        if (item == null) {
            throw new IllegalArgumentException("登记记录对象不能为空");
        }
        String type = (item.getItemType() == null) ? "" : item.getItemType().trim().toUpperCase();
        if (!LostFoundItem.TYPE_LOST.equals(type) && !LostFoundItem.TYPE_FOUND.equals(type)) {
            throw new IllegalArgumentException("记录类型非法：仅支持 LOST（寻物）或 FOUND（招领），当前为：" + item.getItemType());
        }
        if (isBlank(item.getCategory()) || isBlank(item.getTitle())
                || isBlank(item.getLocation()) || isBlank(item.getFeatureDesc())
                || isBlank(item.getContact())) {
            throw new IllegalArgumentException("登记失败：类别、物品名称、地点、特征描述与联系方式均不能为空");
        }
    }

    private boolean isBlank(String str) {
        return str == null || str.isBlank();
    }

    private LostFoundItem mapRow(ResultSet rs) throws SQLException {
        long rawMatchedId = rs.getLong("matched_id");
        Long matchedId = rs.wasNull() ? null : rawMatchedId;
        return new LostFoundItem(
                rs.getLong("id"),
                rs.getString("item_type"),
                rs.getString("category"),
                rs.getString("title"),
                rs.getString("location"),
                rs.getString("feature_desc"),
                rs.getString("contact"),
                rs.getString("status"),
                matchedId,
                rs.getInt("match_score"),
                rs.getString("match_summary")
        );
    }
}
