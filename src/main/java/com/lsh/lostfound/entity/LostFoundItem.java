package com.lsh.lostfound.entity;

/**
 * 失物与招领记录实体类（对应数据库表 lost_found_item）。
 * 统一承载寻物登记（LOST）与拾物招领（FOUND）两类业务记录，以及智能匹配回写结果。
 */
public class LostFoundItem {

    /** 记录类型常量：寻物登记 */
    public static final String TYPE_LOST = "LOST";
    /** 记录类型常量：拾物招领 */
    public static final String TYPE_FOUND = "FOUND";

    /** 状态常量：待匹配 */
    public static final String STATUS_OPEN = "OPEN";
    /** 状态常量：已匹配待认领 */
    public static final String STATUS_MATCHED = "MATCHED";
    /** 状态常量：已认领完结 */
    public static final String STATUS_CLAIMED = "CLAIMED";

    private Long id;
    private String itemType;      // LOST 或 FOUND
    private String category;      // 数码电子 / 校园卡证 / 书籍文具 / 生活用品
    private String title;         // 物品名称
    private String location;      // 丢失或拾获地点
    private String featureDesc;   // 外观与细节特征描述
    private String contact;       // 联系人及方式
    private String status;        // OPEN / MATCHED / CLAIMED
    private Long matchedId;       // 匹配成功的对方记录主键
    private int matchScore;       // 智能匹配综合得分（0~100）
    private String matchSummary;  // 匹配得分明细与认领核验摘要

    public LostFoundItem() {
    }

    /**
     * 新增登记时使用的构造方法（默认状态为 OPEN，尚未匹配）。
     */
    public LostFoundItem(String itemType, String category, String title,
                         String location, String featureDesc, String contact) {
        this(null, itemType, category, title, location, featureDesc,
                contact, STATUS_OPEN, null, 0, "");
    }

    /**
     * 从数据库完整读取时使用的全参构造方法。
     */
    public LostFoundItem(Long id, String itemType, String category, String title,
                         String location, String featureDesc, String contact,
                         String status, Long matchedId, int matchScore, String matchSummary) {
        this.id = id;
        this.itemType = itemType;
        this.category = category;
        this.title = title;
        this.location = location;
        this.featureDesc = featureDesc;
        this.contact = contact;
        this.status = (status == null || status.isBlank()) ? STATUS_OPEN : status;
        this.matchedId = matchedId;
        this.matchScore = matchScore;
        this.matchSummary = (matchSummary == null) ? "" : matchSummary;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getItemType() {
        return itemType;
    }

    public void setItemType(String itemType) {
        this.itemType = itemType;
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getLocation() {
        return location;
    }

    public void setLocation(String location) {
        this.location = location;
    }

    public String getFeatureDesc() {
        return featureDesc;
    }

    public void setFeatureDesc(String featureDesc) {
        this.featureDesc = featureDesc;
    }

    public String getContact() {
        return contact;
    }

    public void setContact(String contact) {
        this.contact = contact;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Long getMatchedId() {
        return matchedId;
    }

    public void setMatchedId(Long matchedId) {
        this.matchedId = matchedId;
    }

    public int getMatchScore() {
        return matchScore;
    }

    public void setMatchScore(int matchScore) {
        this.matchScore = matchScore;
    }

    public String getMatchSummary() {
        return matchSummary;
    }

    public void setMatchSummary(String matchSummary) {
        this.matchSummary = (matchSummary == null) ? "" : matchSummary;
    }

    /**
     * 返回中文可读类型标签，便于控制台直观展示。
     */
    public String getTypeLabel() {
        return TYPE_LOST.equalsIgnoreCase(itemType) ? "寻物[LOST]" : "招领[FOUND]";
    }

    @Override
    public String toString() {
        String matchInfo = (matchedId != null && matchedId > 0)
                ? String.format(" | 匹配ID=#%d, 得分=%d, 核验摘要=%s", matchedId, matchScore, matchSummary)
                : "";
        return String.format("#%d %-11s [%s] %-12s | 地点:%-12s | 特征:%s | 状态:%s%s",
                id, getTypeLabel(), category, title, location, featureDesc, status, matchInfo);
    }
}
