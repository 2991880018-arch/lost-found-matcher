package com.lsh.lostfound.service;

import com.lsh.lostfound.entity.LostFoundItem;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 失物招领智能匹配与分类统计核心服务类。
 * 职责：
 * 1. 使用集合（List / Map / Set）组织内存业务数据，完成按物品类别统计；
 * 2. 基于「物品类别权重(40分) + 地点重合度(30分) + 名称特征相似度(30分)」规则计算综合匹配得分；
 * 3. 自动筛选达到阈值的最佳配对并生成线下认领核验摘要，供 DAO 层回写数据库。
 */
public class SmartMatcher {

    private final int threshold;

    public SmartMatcher(int threshold) {
        this.threshold = (threshold >= 1 && threshold <= 100) ? threshold : 60;
    }

    public int getThreshold() {
        return threshold;
    }

    /**
     * 使用 Map 集合对全部失物招领记录按物品类别（category）进行分组计数，
     * 并按数量降序、类别名称升序返回有序 LinkedHashMap。
     */
    public Map<String, Integer> countByCategory(List<LostFoundItem> items) {
        Map<String, Integer> counter = new HashMap<>();
        if (items != null) {
            for (LostFoundItem item : items) {
                if (item != null && item.getCategory() != null) {
                    String cat = item.getCategory().trim();
                    counter.put(cat, counter.getOrDefault(cat, 0) + 1);
                }
            }
        }

        List<Map.Entry<String, Integer>> entries = new ArrayList<>(counter.entrySet());
        entries.sort((a, b) -> {
            int cmp = Integer.compare(b.getValue(), a.getValue());
            return (cmp != 0) ? cmp : a.getKey().compareTo(b.getKey());
        });

        Map<String, Integer> sortedResult = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> entry : entries) {
            sortedResult.put(entry.getKey(), entry.getValue());
        }
        return sortedResult;
    }

    /**
     * 计算单条寻物记录（lost）与单条招领记录（found）的综合匹配度得分（0~100 分）。
     * 评分规则：
     * - 物品类别一致：+40 分（类别不一致直接淘汰返回 0 分，避免跨品类误匹配）；
     * - 空间地点相似度：0~30 分（归一化中文楼层数字后计算子串包含或二元词组重合度）；
     * - 名称与特征描述相似度：0~30 分（合并物品名称与外观特征计算二元词组重合度）。
     */
    public int calculateScore(LostFoundItem lost, LostFoundItem found) {
        if (lost == null || found == null
                || lost.getCategory() == null || found.getCategory() == null) {
            return 0;
        }
        // 1. 类别硬过滤：不同类别直接判定 0 分
        if (!lost.getCategory().trim().equals(found.getCategory().trim())) {
            return 0;
        }
        int categoryScore = 40;

        // 2. 地点相似度得分（满分 30 分）
        String locLost = normalizeText(lost.getLocation());
        String locFound = normalizeText(found.getLocation());
        double locSim;
        if (!locLost.isEmpty() && !locFound.isEmpty()
                && (locLost.contains(locFound) || locFound.contains(locLost))) {
            locSim = 1.0;
        } else {
            locSim = calcBigramDice(locLost, locFound);
        }
        int locationScore = (int) Math.round(locSim * 30);

        // 3. 物品名称 + 外观特征相似度得分（满分 30 分）
        String featLost = normalizeText(lost.getTitle() + lost.getFeatureDesc());
        String featFound = normalizeText(found.getTitle() + found.getFeatureDesc());
        double featSim = calcBigramDice(featLost, featFound);
        int featureScore = (int) Math.round(featSim * 30);

        return Math.min(100, categoryScore + locationScore + featureScore);
    }

    /**
     * 对集合中所有处于 OPEN（待匹配）状态的寻物与招领记录执行贪心最优匹配。
     *
     * @param allItems 数据库查询出的全部记录集合
     * @return 本轮成功配对并更新了匹配字段的记录列表（含对应的 LOST 与 FOUND 记录，可直接回写数据库）
     */
    public List<LostFoundItem> executeBatchMatch(List<LostFoundItem> allItems) {
        List<LostFoundItem> openLostList = new ArrayList<>();
        List<LostFoundItem> openFoundList = new ArrayList<>();

        if (allItems != null) {
            for (LostFoundItem item : allItems) {
                if (!LostFoundItem.STATUS_OPEN.equalsIgnoreCase(item.getStatus())) {
                    continue;
                }
                if (LostFoundItem.TYPE_LOST.equalsIgnoreCase(item.getItemType())) {
                    openLostList.add(item);
                } else if (LostFoundItem.TYPE_FOUND.equalsIgnoreCase(item.getItemType())) {
                    openFoundList.add(item);
                }
            }
        }

        // 记录已被占用的招领单 ID，防止同一件拾获物重复配给多名失主
        Set<Long> occupiedFoundIds = new HashSet<>();
        List<LostFoundItem> updatedRecords = new ArrayList<>();

        for (LostFoundItem lost : openLostList) {
            LostFoundItem bestFound = null;
            int bestScore = -1;

            for (LostFoundItem found : openFoundList) {
                if (occupiedFoundIds.contains(found.getId())) {
                    continue;
                }
                int score = calculateScore(lost, found);
                if (score >= threshold && score > bestScore) {
                    bestScore = score;
                    bestFound = found;
                }
            }

            if (bestFound != null) {
                occupiedFoundIds.add(bestFound.getId());
                String grade = (bestScore >= 75) ? "高度疑似匹配" : "疑似匹配";

                String lostSummary = String.format(
                        "[%s %d分] 配对招领#%d(%s，拾获于%s) | 认领建议：请联系%s当面核对特征细节",
                        grade, bestScore, bestFound.getId(), bestFound.getTitle(),
                        bestFound.getLocation(), bestFound.getContact());

                String foundSummary = String.format(
                        "[%s %d分] 配对寻物#%d(%s，丢失于%s) | 核验建议：请向失主(%s)核实专属特征防冒领",
                        grade, bestScore, lost.getId(), lost.getTitle(),
                        lost.getLocation(), lost.getContact());

                lost.setStatus(LostFoundItem.STATUS_MATCHED);
                lost.setMatchedId(bestFound.getId());
                lost.setMatchScore(bestScore);
                lost.setMatchSummary(lostSummary);

                bestFound.setStatus(LostFoundItem.STATUS_MATCHED);
                bestFound.setMatchedId(lost.getId());
                bestFound.setMatchScore(bestScore);
                bestFound.setMatchSummary(foundSummary);

                updatedRecords.add(lost);
                updatedRecords.add(bestFound);
            }
        }
        return updatedRecords;
    }

    /**
     * 文本归一化清洗：转小写、统一中文楼层数字（如“三楼”->“3楼”）、去除标点与空白符。
     */
    private String normalizeText(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String text = raw.toLowerCase()
                .replace("一", "1")
                .replace("二", "2")
                .replace("三", "3")
                .replace("四", "4")
                .replace("五", "5")
                .replace("六", "6");
        // 仅保留中英文字符与数字
        return text.replaceAll("[^\\p{IsHan}a-z0-9]", "");
    }

    /**
     * 基于二元字符集合（Bigram Set）计算两段短文本的 Dice 重合系数（范围 0.0 ~ 1.0）。
     * 包含空串除零保护，适配中文口语化短文本比对。
     */
    private double calcBigramDice(String s1, String s2) {
        if (s1.isEmpty() || s2.isEmpty()) {
            return 0.0;
        }
        if (s1.equals(s2)) {
            return 1.0;
        }
        Set<String> set1 = toBigrams(s1);
        Set<String> set2 = toBigrams(s2);
        if (set1.isEmpty() || set2.isEmpty()) {
            return 0.0;
        }

        int intersection = 0;
        for (String token : set1) {
            if (set2.contains(token)) {
                intersection++;
            }
        }
        return (2.0 * intersection) / (set1.size() + set2.size());
    }

    private Set<String> toBigrams(String s) {
        Set<String> set = new HashSet<>();
        if (s.length() == 1) {
            set.add(s);
            return set;
        }
        for (int i = 0; i < s.length() - 1; i++) {
            set.add(s.substring(i, i + 2));
        }
        return set;
    }
}
