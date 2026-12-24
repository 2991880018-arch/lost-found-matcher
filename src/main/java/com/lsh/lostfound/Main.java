package com.lsh.lostfound;

import com.lsh.lostfound.dao.ItemDao;
import com.lsh.lostfound.entity.LostFoundItem;
import com.lsh.lostfound.service.SmartMatcher;
import com.lsh.lostfound.util.DbUtil;

import java.io.Console;
import java.io.PrintStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Scanner;

/**
 * 失物招领智能匹配系统 - 主程序入口类。
 * 一个 main 方法串联完整端到端业务链路：
 * 外置配置读取 -> 自动建表 -> JDBC 增与删 -> 查询入集合与按类别统计 ->
 * 多维加权智能匹配计算 -> 匹配结果回写数据库 -> 再次查询验证 -> 异常兜底不崩溃自检。
 */
public class Main {

    private static final String DEMO_TAG = "[演示]";

    public static void main(String[] args) {
        Charset consoleCharset = initConsoleEncoding();

        if (args != null && args.length > 0) {
            if ("--fault-demo".equalsIgnoreCase(args[0])) {
                runFaultToleranceDemo(new SmartMatcher(60));
                return;
            }
            if ("--interactive".equalsIgnoreCase(args[0])) {
                runInteractiveMenu(consoleCharset);
                return;
            }
        }

        runEndToEndPipeline();
    }

    /**
     * 默认一键端到端完整链路演示。
     */
    private static void runEndToEndPipeline() {
        System.out.println("==========================================================================");
        System.out.println("           校园失物招领智能匹配系统 v1.0 - 端到端完整链路运行");
        System.out.println("==========================================================================");

        Properties props;
        int threshold = 60;
        try {
            // 步骤 1：加载外置 config.properties 配置并初始化数据表
            System.out.println("\n【步骤 1/7】读取外置配置 config.properties 并执行 JDBC 自动建表...");
            props = DbUtil.loadDefaultProperties();
            threshold = DbUtil.parseMatchThreshold(props);
            ItemDao itemDao = new ItemDao(props);
            SmartMatcher matcher = new SmartMatcher(threshold);

            itemDao.initTable();
            int cleaned = itemDao.deleteDemoBatch(DEMO_TAG);
            System.out.printf("  -> 数据库连接成功！匹配阈值=%d 分，lost_found_item 表就绪（已清理历史演示记录 %d 条）。%n",
                    threshold, cleaned);

            // 步骤 2：JDBC 新增（INSERT）寻物与招领记录，并演示删除（DELETE）误录记录
            System.out.println("\n【步骤 2/7】通过 PreparedStatement 录入寻物/招领数据，并演示删除误录记录...");
            List<LostFoundItem> seedItems = buildDemoItems();
            for (LostFoundItem seed : seedItems) {
                LostFoundItem saved = itemDao.insert(seed);
                System.out.printf("  [新增成功] #%d %s [%s] %s (%s)%n",
                        saved.getId(), saved.getTypeLabel(), saved.getCategory(),
                        saved.getTitle(), saved.getLocation());
            }

            LostFoundItem draft = itemDao.insert(new LostFoundItem(
                    LostFoundItem.TYPE_LOST, "生活用品", "误录测试草稿水杯",
                    "操场看台", "测试误填记录待删除", "测试员-000" + DEMO_TAG));
            boolean deleted = itemDao.deleteById(draft.getId());
            System.out.printf("  [删除验证] 录入临时草稿记录 #%d 后执行 deleteById -> 删除结果：%s%n",
                    draft.getId(), deleted ? "成功" : "失败");

            // 步骤 3：JDBC 查询（SELECT）全部数据进内存 List 集合，并用 Map 按物品类别统计
            System.out.println("\n【步骤 3/7】查询数据库记录载入 List 集合，并使用 Map 按物品类别统计...");
            List<LostFoundItem> allItems = itemDao.findAll();
            System.out.println("  当前数据库中有效记录总数：" + allItems.size() + " 条");
            Map<String, Integer> categoryStats = matcher.countByCategory(allItems);
            System.out.println("  ---------------- 按物品类别统计结果 ----------------");
            for (Map.Entry<String, Integer> entry : categoryStats.entrySet()) {
                System.out.printf("  * 类别 [%-6s] : %d 条记录%n", entry.getKey(), entry.getValue());
            }

            // 步骤 4：程序自行计算 + 规则判断 —— 执行多维智能匹配评分
            System.out.println("\n【步骤 4/7】执行多维加权智能匹配计算（类别40分 + 地点30分 + 特征30分）...");
            List<LostFoundItem> matchedUpdates = matcher.executeBatchMatch(allItems);
            System.out.println("  ---------------- 智能匹配业务输出 ----------------");
            int pairIndex = 0;
            for (int i = 0; i < matchedUpdates.size(); i += 2) {
                pairIndex++;
                LostFoundItem lost = matchedUpdates.get(i);
                LostFoundItem found = matchedUpdates.get(i + 1);
                System.out.printf("  [配对 #%d] 综合得分：%d/100（阈值 >= %d）%n",
                        pairIndex, lost.getMatchScore(), matcher.getThreshold());
                System.out.printf("     寻物端：#%d [%s] %s | 丢失地点：%s | 特征：%s%n",
                        lost.getId(), lost.getCategory(), lost.getTitle(),
                        lost.getLocation(), lost.getFeatureDesc());
                System.out.printf("     招领端：#%d [%s] %s | 拾获地点：%s | 特征：%s%n",
                        found.getId(), found.getCategory(), found.getTitle(),
                        found.getLocation(), found.getFeatureDesc());
                System.out.printf("     输出摘要：%s%n", lost.getMatchSummary());
            }
            long remainOpen = allItems.stream()
                    .filter(it -> LostFoundItem.STATUS_OPEN.equals(it.getStatus()))
                    .count();
            System.out.printf("  -> 本轮共成功配对 %d 组（%d 条记录），另有 %d 条记录因未达匹配阈值保持 OPEN 待匹配状态。%n",
                    pairIndex, matchedUpdates.size(), remainOpen);

            // 步骤 5：将业务输出（匹配状态、配对ID、得分、核验摘要）通过 UPDATE 写回数据库
            System.out.println("\n【步骤 5/7】将智能匹配结果通过 PreparedStatement 回写至 MySQL 数据库...");
            int updatedCount = 0;
            for (LostFoundItem record : matchedUpdates) {
                boolean ok = itemDao.updateMatchResult(
                        record.getId(),
                        record.getStatus(),
                        record.getMatchedId(),
                        record.getMatchScore(),
                        record.getMatchSummary());
                if (ok) {
                    updatedCount++;
                }
            }
            System.out.printf("  -> 数据库回写完成：成功更新 %d/%d 条记录状态为 MATCHED。%n",
                    updatedCount, matchedUpdates.size());

            // 步骤 6：结果回写后再次从数据库 SELECT 查询出来进行持久化核验
            System.out.println("\n【步骤 6/7】回写后再次执行 SELECT WHERE status = 'MATCHED' 查询数据库验证：");
            List<LostFoundItem> dbMatchedList = itemDao.findByStatus(LostFoundItem.STATUS_MATCHED);
            System.out.println("  ---------------- 数据库二次查询验证结果 ----------------");
            for (LostFoundItem dbItem : dbMatchedList) {
                System.out.printf("  #%d %-11s [%s] %-11s | 状态=%s | 配对ID=#%d | 得分=%d | %s%n",
                        dbItem.getId(), dbItem.getTypeLabel(), dbItem.getCategory(),
                        dbItem.getTitle(), dbItem.getStatus(), dbItem.getMatchedId(),
                        dbItem.getMatchScore(), dbItem.getMatchSummary());
            }

            // 步骤 7：异常与错误配置兜底验证
            System.out.println("\n【步骤 7/7】执行异常输入、配置缺失与数据库断连兜底自检...");
            runFaultToleranceDemo(matcher);

        } catch (Exception e) {
            // 顶层兜底保护：即便本机 MySQL 未启动或首次未复制 config.properties，也不抛裸堆栈崩溃，自动降级内存演示
            System.out.println("  [顶层异常兜底] 检测到外部数据库环境未就绪：" + e.getMessage());
            System.out.println("  -> 自动切换至内存集合兜底通道完成智能匹配计算演示，保证链路完整跑完！");
            runInMemoryFallbackPipeline(new SmartMatcher(threshold));
        }

        System.out.println("\n==========================================================================");
        System.out.println("           全部链路执行完毕，资源已安全释放，程序正常退出 (Exit 0)");
        System.out.println("==========================================================================");
    }

    /**
     * 异常兜底专项演示：验证配置缺失、非法数据、数据库连接失败时均有明确中文提示并自动降级跑完链路。
     */
    private static void runFaultToleranceDemo(SmartMatcher matcher) {
        System.out.println("--------------------------------------------------------------------------");
        System.out.println("                 异常兜底与故障降级运行测试 (Fault-Tolerance)");
        System.out.println("--------------------------------------------------------------------------");

        // 场景 1：配置文件缺失兜底
        try {
            DbUtil.loadProperties("not_exist_config.properties", false);
        } catch (IllegalStateException e) {
            System.out.println("  [兜底场景 1 - 配置文件缺失] 已安全捕获：" + e.getMessage());
        }

        // 场景 2：非法业务数据入参校验拦截
        try {
            Properties dummyProps = new Properties();
            dummyProps.setProperty("db.url", "jdbc:mysql://localhost:3306/lost_found");
            dummyProps.setProperty("db.user", "root");
            ItemDao validatorDao = new ItemDao(dummyProps);
            validatorDao.insert(new LostFoundItem("INVALID_TYPE", "数码电子", "", "图书馆", "", ""));
        } catch (IllegalArgumentException e) {
            System.out.println("  [兜底场景 2 - 非法数据拦截] 已安全捕获：" + e.getMessage());
        }

        // 场景 3：数据库端口错误 / 断网连接超时 -> 捕获异常并自动降级至内存集合跑完匹配链路
        Properties brokenProps = new Properties();
        brokenProps.setProperty("db.url", "jdbc:mysql://127.0.0.1:3399/lost_found?connectTimeout=1500");
        brokenProps.setProperty("db.user", "root");
        brokenProps.setProperty("db.password", "wrong_pass");
        ItemDao brokenDao = new ItemDao(brokenProps);

        try {
            brokenDao.findAll();
        } catch (RuntimeException e) {
            System.out.println("  [兜底场景 3 - 数据库断连/配置错误] 已安全捕获：" + e.getMessage());
            System.out.println("  -> 触发本地内存集合降级机制，继续跑完分类统计与智能匹配链路：");
            runInMemoryFallbackPipeline(matcher);
        }
    }

    /**
     * 当数据库不可用时的内存降级兜底链路：确保断网或配置出错时核心匹配算法与统计仍可跑完。
     */
    private static void runInMemoryFallbackPipeline(SmartMatcher matcher) {
        List<LostFoundItem> fallbackItems = buildDemoItems();
        long tempId = 100L;
        for (LostFoundItem item : fallbackItems) {
            item.setId(++tempId);
        }
        Map<String, Integer> stats = matcher.countByCategory(fallbackItems);
        System.out.println("     [内存兜底统计] 按类别计数：" + stats);
        List<LostFoundItem> matched = matcher.executeBatchMatch(fallbackItems);
        System.out.printf("     [内存兜底匹配] 成功完成 %d 组高分失物招领配对，程序平稳运行无崩溃！%n",
                matched.size() / 2);
        for (int i = 0; i < matched.size(); i += 2) {
            LostFoundItem lost = matched.get(i);
            System.out.printf("       * #%d(%s) -> %s%n",
                    lost.getId(), lost.getTitle(), lost.getMatchSummary());
        }
    }

    /**
     * 可选交互式控制台菜单（通过 --interactive 参数启动）。
     */
    private static void runInteractiveMenu(Charset consoleCharset) {
        System.out.println("=== 校园失物招领智能匹配系统（交互模式） ===");
        Properties props;
        try {
            props = DbUtil.loadDefaultProperties();
        } catch (Exception e) {
            System.out.println("[错误] 读取配置失败：" + e.getMessage());
            return;
        }
        ItemDao dao = new ItemDao(props);
        SmartMatcher matcher = new SmartMatcher(DbUtil.parseMatchThreshold(props));
        try {
            dao.initTable();
        } catch (Exception e) {
            System.out.println("[错误] 初始化数据表失败：" + e.getMessage());
            return;
        }

        try (Scanner scanner = new Scanner(System.in, consoleCharset)) {
            while (true) {
                System.out.println("\n请选择操作：1.登记寻物  2.登记招领  3.查看全部与类别统计  4.智能匹配并回写  5.删除记录  0.退出");
                System.out.print("输入选项 > ");
                if (!scanner.hasNextLine()) {
                    break;
                }
                String choice = scanner.nextLine().trim();
                try {
                    switch (choice) {
                        case "1" -> promptAndInsert(scanner, dao, LostFoundItem.TYPE_LOST);
                        case "2" -> promptAndInsert(scanner, dao, LostFoundItem.TYPE_FOUND);
                        case "3" -> {
                            List<LostFoundItem> all = dao.findAll();
                            all.forEach(it -> System.out.println("  " + it));
                            System.out.println("按类别统计：" + matcher.countByCategory(all));
                        }
                        case "4" -> {
                            List<LostFoundItem> updated = matcher.executeBatchMatch(dao.findAll());
                            for (LostFoundItem r : updated) {
                                dao.updateMatchResult(r.getId(), r.getStatus(),
                                        r.getMatchedId(), r.getMatchScore(), r.getMatchSummary());
                            }
                            System.out.println("已匹配并回写记录条数：" + updated.size());
                            dao.findByStatus(LostFoundItem.STATUS_MATCHED)
                                    .forEach(it -> System.out.println("  [二次查询] " + it));
                        }
                        case "5" -> {
                            System.out.print("请输入要删除的记录编号 ID：");
                            long id = Long.parseLong(scanner.nextLine().trim());
                            System.out.println(dao.deleteById(id) ? "删除成功！" : "未找到该编号记录。");
                        }
                        case "0" -> {
                            System.out.println("已退出交互模式。");
                            return;
                        }
                        default -> System.out.println("无效选项，请输入 0~5。");
                    }
                } catch (Exception ex) {
                    System.out.println("[操作异常拦截] " + ex.getMessage());
                }
            }
        }
    }

    private static void promptAndInsert(Scanner sc, ItemDao dao, String type) {
        System.out.print("物品类别（数码电子/校园卡证/书籍文具/生活用品）：");
        String category = sc.nextLine();
        System.out.print("物品名称：");
        String title = sc.nextLine();
        System.out.print("丢失/拾获地点：");
        String location = sc.nextLine();
        System.out.print("特征描述：");
        String desc = sc.nextLine();
        System.out.print("联系方式：");
        String contact = sc.nextLine();
        LostFoundItem saved = dao.insert(new LostFoundItem(type, category, title, location, desc, contact));
        System.out.println("登记成功：" + saved);
    }

    /**
     * 构造贴近高校真实场景的 7 条寻物与招领测试样本（涵盖高分匹配、跨楼层同义表述与未达阈值保持待匹配情形）。
     */
    private static List<LostFoundItem> buildDemoItems() {
        List<LostFoundItem> list = new ArrayList<>();
        // 组 1：数码电子（“图书馆三楼自习区” vs “图书馆3楼靠窗自习桌”，中文数字归一化 + 特征高重合）
        list.add(new LostFoundItem(
                LostFoundItem.TYPE_LOST, "数码电子", "索尼无线降噪耳机",
                "图书馆三楼自习区", "黑色充电盒外壳贴有宇航员贴纸，左耳有轻微划痕",
                "陈同学-13800138001" + DEMO_TAG));
        list.add(new LostFoundItem(
                LostFoundItem.TYPE_FOUND, "数码电子", "黑色索尼蓝牙降噪耳机",
                "图书馆3楼自习区靠窗", "黑色充电盒带宇航员贴纸",
                "宿管王老师-84290011" + DEMO_TAG));

        // 组 2：校园卡证
        list.add(new LostFoundItem(
                LostFoundItem.TYPE_LOST, "校园卡证", "武汉商学院校园一卡通",
                "北区一食堂二楼窗口", "蓝色透明卡套背面夹有一张琴台地铁票",
                "李同学-13900139002" + DEMO_TAG));
        list.add(new LostFoundItem(
                LostFoundItem.TYPE_FOUND, "校园卡证", "校园一卡通学生卡",
                "北区1食堂2楼餐桌", "蓝色透明卡套，里面夹着地铁票",
                "食堂服务台-84290022" + DEMO_TAG));

        // 组 3：书籍文具
        list.add(new LostFoundItem(
                LostFoundItem.TYPE_LOST, "书籍文具", "Java程序设计教材",
                "致远楼三楼302教室", "封面右上角写有软工二班字样，内夹黄色便利贴笔记",
                "鲁同学-13700137003" + DEMO_TAG));
        list.add(new LostFoundItem(
                LostFoundItem.TYPE_FOUND, "书籍文具", "Java程序设计课本",
                "致远楼302阶梯教室", "封面有软工二班签名和黄色便利贴",
                "值班学长-13600136004" + DEMO_TAG));

        // 单边未匹配项：生活用品（验证低于阈值或无对应招领项时保持 OPEN 状态，绝不强行误配）
        list.add(new LostFoundItem(
                LostFoundItem.TYPE_LOST, "生活用品", "银色象印不锈钢保温杯",
                "南区篮球场器材室旁", "杯底贴有姓名缩写贴纸，杯盖有磕碰凹痕",
                "赵同学-13500135005" + DEMO_TAG));
        return list;
    }

    /**
     * 自适应终端编码：
     * - 若挂载在真实 Windows 终端（PowerShell 默认 GBK/936 或 CMD 65001），通过 System.console().charset()
     *   动态读取当前控制台真实代码页输出；
     * - 若运行在 VS Code 内部调试控制台（无 TTY 管道），则自动使用 UTF-8 输出。
     */
    private static Charset initConsoleEncoding() {
        try {
            Console console = System.console();
            Charset cs = (console != null) ? console.charset() : StandardCharsets.UTF_8;
            System.setOut(new PrintStream(System.out, true, cs));
            System.setErr(new PrintStream(System.err, true, cs));
            return cs;
        } catch (Exception ignored) {
            return Charset.defaultCharset();
        }
    }
}
