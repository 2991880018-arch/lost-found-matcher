# 校园失物招领智能匹配系统 (Lost & Found Smart Matcher) v1.0

武汉商学院《Java 程序设计》期末综合设计项目。本系统针对高校校园内失物与招领信息分散、人工检索比对耗时的痛点，采用 **Java 集合框架 + MySQL JDBC (`PreparedStatement`) + 多维加权文本相似度匹配算法**，实现了从失物/招领登记、分类统计、智能匹配打分、结果回写数据库到二次查询核验与异常兜底的完整端到端闭环。

---

## 一、项目规模与核心特性

- **精简清晰的 5 类单表架构**（严格契合课程 3~5 个类、1~2 张表的设计要求）：
  1. `LostFoundItem`：失物/招领业务记录与匹配回写结果实体类；
  2. `DbUtil`：外置 `config.properties` 配置加载（支持环境变量覆盖）与 JDBC 连接工具类；
  3. `ItemDao`：统一使用 `PreparedStatement` + `?` 占位符 + `try-with-resources` 完成自动建表及增、查、改、删；
  4. `SmartMatcher`：基于 `List` / `Map` / `Set` 集合按物品类别统计，并按「类别一致性 40 分 + 地点重合度 30 分 + 名称特征二元词组相似度 30 分」计算 0~100 综合匹配分与认领核验建议；
  5. `Main`：一个 `main` 方法完整串联端到端业务链路，并内置异常配置/断连降级兜底演示与可选交互菜单。
- **配置安全脱敏**：仓库仅提交 `src/main/resources/config.example.properties`，真实数据库口令保存在本地 `config.properties`（已由 `.gitignore` 忽略，绝不入库）。

---

## 二、环境要求

- **编译器 / IDE**：Visual Studio Code（推荐安装 *Extension Pack for Java*）
- **JDK 版本**：JDK 17 或 JDK 21+
- **构建工具**：Apache Maven 3.9+
- **数据库**：MySQL 8.0+（驱动：`mysql-connector-j-8.0.33.jar`）
- **版本控制**：Git 2.x + GitHub 仓库

---

## 三、快速复现步骤（VS Code 编译与运行）

### 1. 启动本地 MySQL 服务
确保本机 MySQL 8.0 服务在默认端口 `3306` 运行。
> 注：程序首次启动时会自动执行建库与建表逻辑，也可手动执行根目录下的 `schema.sql`：
> ```bash
> mysql -u root -p < schema.sql
> ```

### 2. 配置本地 `config.properties`
将脱敏模板复制为本地配置文件，并填入本机 MySQL 密码：

```powershell
Copy-Item src\main\resources\config.example.properties src\main\resources\config.properties
```

打开 `src/main/resources/config.properties` 修改密码：
```properties
db.url=jdbc:mysql://localhost:3306/lost_found?useSSL=false&serverTimezone=Asia/Shanghai&characterEncoding=utf8&allowPublicKeyRetrieval=true
db.user=root
db.password=你的本地MySQL密码
match.threshold=60
```

### 3. 在 VS Code 中一键编译与运行

#### 方式 A：使用 VS Code 运行按钮（最直观，推荐录屏演示使用）
1. 在 VS Code 中点击 **文件 -> 打开文件夹**，选择本项目根目录 `lost-found-matcher`。
2. 打开 `src/main/java/com/lsh/lostfound/Main.java`，点击 `main` 方法上方的 **`Run`**（或按 `F5` 选择预设启动项）：
   - `1. 运行完整端到端链路 (Main)`：自动执行建表 → 增删 → 查询与类别统计 → 智能匹配计算 → 回写数据库 → 二次查询验证 → 异常兜底自检；
   - `2. 单独演示异常兜底链路 (--fault-demo)`：专门演示配置文件缺失、非法数据入参、数据库错误端口断连时的安全拦截与内存降级；
   - `3. 交互式菜单模式 (--interactive)`：支持在终端手动输入寻物/招领信息并触发匹配。

#### 方式 B：在 VS Code 终端使用一键脚本或 Maven 命令运行
```powershell
# 直接运行脚本（首次运行会自动调用 Maven 完成编译与 Classpath 生成）
.\run.cmd

# 单独运行异常兜底演示
.\run.cmd --fault-demo

# 运行交互式控制台菜单
.\run.cmd --interactive
```

---

## 四、GitHub 仓库地址与版本信息

- **仓库地址**：https://github.com/2991880018-arch/lost-found-matcher
- **默认分支**：`main`
- **发布标签**：`v1.0`

```bash
git clone https://github.com/2991880018-arch/lost-found-matcher.git
cd lost-found-matcher
git checkout v1.0
```

---

## 五、目录结构

```text
lost-found-matcher/
├── .vscode/
│   ├── launch.json                         # VS Code 三种预设一键运行配置
│   └── settings.json                       # VS Code JDK 与 UTF-8 编码配置
├── src/main/
│   ├── java/com/lsh/lostfound/
│   │   ├── entity/LostFoundItem.java       # 失物与招领实体类
│   │   ├── util/DbUtil.java                # 外置配置加载与数据库连接工具类
│   │   ├── dao/ItemDao.java                # PreparedStatement 建表与增删改查 DAO
│   │   ├── service/SmartMatcher.java       # 集合分类统计与多维加权智能匹配算法
│   │   └── Main.java                       # 端到端完整链路与异常兜底入口
│   └── resources/
│       └── config.example.properties       # 脱敏配置文件模板（真实 config.properties 已忽略）
├── pom.xml                                 # Maven 依赖与编译配置
├── run.cmd                                 # Windows UTF-8 一键启动脚本
├── schema.sql                              # MySQL 建库建表 SQL 脚本
└── README.md                               # 项目复现与说明文档
```
