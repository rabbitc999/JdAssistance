# AGENTS.md

## 1. 项目是什么

产品名：**求职陪跑**（仓库 / 包名仍为 JdAssistance）。

一个 Android 端的**求职陪跑**：以聊天为入口，以投递流程为骨架，以通勤和岗位评分为确定性工具，帮用户少投错、改准简历、准备面试。

一句话：

> 不是帮用户投更多，而是帮用户判断值不值得投、这份简历怎么改、面试前准备什么。

参考项目（同作者，先看思路，不直接搬未确认可复用的代码）：

- `../MetroAndroid`：JD 解析、90 分制评分、通勤计算、招呼语 / 简历、PDF 导出、本地优先。
- `../ai-companion`：AI provider 配置、Key 加密、流式、JSON Output、上下文组装、记忆与情绪系统。

本仓库当前是空项目，先立约束，再写代码。

## 2. 目标用户

优先做**通勤敏感、正在主动换工作的城市白领**，不是泛求职人群。

典型特征：

- 在一二线城市，地铁通勤是日常决策的一部分；
- 同时看多个岗位，信息散在截图、聊天记录、Excel 里；
- 愿意用 AI，但不想把简历和隐私交给一个陌生服务器；
- 求职周期 1～4 个月，情绪波动大，但不需要一个恋爱型陪伴 App。

不做“所有求职者”的通用工具。新用户第一次打开，应该能感觉到：**它懂我的通勤，也懂我在找什么工作。**

## 3. 产品原则

1. **工作流优先，聊天是入口**
   主界面是投递看板 / 今日动作，不是聊天框。聊天出现在岗位详情、简历修改、面试陪练这些具体动作里。

2. **确定性的交给代码，表达交给模型**
   通勤、评分、字段解析、状态流转必须可复现；模型只负责解释、改写、提问、复盘。禁止让模型“估”通勤时间或“算”分数。

3. **事实锁定**
   主简历是唯一事实源。AI 只能重组、压缩、换关键词、调整语气，**不能新增公司、项目、职责、数字、证书**。

4. **可解释，不装精确**
   评分必须给分项和理由；通勤必须给路线、耗时、换乘、步行；JD 解析不确定时让用户确认，不硬猜。

5. **本地优先**
   简历、JD、投递记录、聊天默认只在本机。联网只发生在调用用户配置的 AI 接口、可选地理编码、版本检查。

6. **不做平台对抗**
   不做岗位聚合、爬虫、自动投递、批量打招呼、模拟登录。岗位通过粘贴、分享、截图导入。

7. **情绪是暗线，不是主界面**
   可以有教练 / 搭子 / 面试官三种语气，但首次进入和主流程必须专业、克制。

## 4. 核心闭环（MVP 只做这一条）

```text
导入 JD（粘贴 / 分享 / 截图）
  → 结构化字段 + 通勤估算 + 可解释评分
  → 判断值不值得投
  → 基于主简历做定向改写（diff 确认）
  → 加入投递看板
  → 面试前速览 + 模拟面试
  → 面试后复盘，更新下一步
```

任何新功能先回答：它在这条闭环的哪一步？答不上来就往后放。

**成本控制是硬约束**：所有 AI 请求必须走 `ai/context/SceneContext.assemble()`，按场景预算裁剪；禁止在 ViewModel 或 Repository 里另拼完整聊天历史 + 完整简历 + 完整 JD。详见第 9.5 节。

## 5. 明确不做

- 岗位搜索引擎 / 职位聚合 / 公司库抓取；
- 自动投递、自动私聊 HR、批量打招呼；
- 招聘平台账号托管；
- 通用简历模板商城；
- 通用 AI 聊天首页；
- 恋爱 / 角色扮演作为主功能；
- 云端账号体系（第一阶段不做，后续如需同步再单独设计）；
- 付费内推、保 offer 等不可控承诺。

## 6. 技术栈

- 语言：Kotlin
- UI：Jetpack Compose + Material 3（新项目从 Compose 开始，不再用 XML 重写一遍）
- 架构：单 Activity + MVVM + Repository，必要时拆 use case
- 本地库：Room（结构化数据）+ DataStore（轻量设置）
- 网络：OkHttp + kotlinx.serialization
- 图片 / 截图：Android Photo Picker + 系统分享入口
- PDF：Android `PdfDocument` 或现有可靠方案，先保证 A4 排版稳定
- 异步：Kotlin Coroutines + Flow
- 最低版本：`minSdk 26`，`targetSdk 35`，`compileSdk 35`
- JDK：17；Windows 构建使用 Android Studio 自带 JBR
- 包名：`com.rabbitc.jdassistance`（暂定）

依赖原则：

- 能用系统能力就不引第三方；
- 地图 / 寻路先复用 MetroAndroid 的线网 JSON 与算法思路，不引入在线地图 SDK；
- 不引入需要登录、需要云端 Key 的 SDK 作为核心依赖。

## 7. 代码结构（建议）

```text
app/src/main/java/com/rabbitc/jdassistance/
├── app/             Application、导航、主题
├── data/
│   ├── db/          Room entities / dao / migrations
│   ├── repo/        Repository
│   └── prefs/       DataStore
├── domain/
│   ├── jd/          JD 结构化、字段校验
│   ├── score/       评分规则与解释
│   ├── commute/     城市线网、寻路、地址兜底
│   ├── resume/      主简历、改写 diff、导出
│   └── pipeline/    投递状态机、提醒
├── ai/
│   ├── context/     场景预算、稳定前缀、滚动摘要、窗口压力（唯一入口）
│   ├── provider/    OpenAI 兼容端点、多模态消息、模型列表、余额
│   ├── prompt/      分场景 system prompt 组装
│   ├── reply/       JSON Output 解析、流式
│   └── tools/       模型可调用的确定性工具契约
├── ui/
│   ├── home/        今日动作 / 看板
│   ├── job/         JD 导入 / 详情、评分、通勤、聊天
│   ├── resume/      主简历、定向改写、A4 PDF
│   ├── interview/   模拟面试、复盘
│   └── settings/    AI 服务、评分口径、隐私
└── core/            通用工具、错误、时间、日志
```

模块边界：

- `domain/` 不依赖 Android UI；
- `ai/` 不直接读写 Room，通过用例 / Repository；
- Compose 页面不直接拼 prompt，不直接调 OkHttp；
- 评分、通勤、JD 解析必须有纯函数入口，方便单测。

## 8. 数据模型（第一版）

只建闭环需要的表，不要提前做“大而全”：

- `user_profile`：城市、住处、通勤上限、期望薪资、经验、学历、求职状态；
- `master_resume`：主简历结构化字段 + 原始文本 + 版本；
- `job_posting`：公司、职位、JD 原文、结构化字段、来源、状态；
- `job_score`：总分、分项分、权重版本、解释、风险项；
- `commute_estimate`：起点、终点、城市、路线摘要、耗时、换乘、步行、口径、缓存时间；
- `application`：岗位、投递时间、当前阶段、下一步、跟进时间；
- `application_event`：状态变更、备注、时间线；
- `interview_session`：岗位、轮次、问题、回答、反馈、复盘；
- `ai_message`：会话、角色、内容、结构化附件、时间；
- `ai_provider`：端点、模型、加密后的 Key 引用、能力标记。

约定：

- 所有时间存 epoch millis；
- 金额存最小单位或明确 decimal 字符串，不用 Float；
- 评分权重带版本号，改口径后旧分数可追溯；
- 删除岗位时级联删除投递 / 面试 / 聊天，或明确软删除；
- 任何 schema 变更必须写 Migration，不能 destructive migration。

## 9. AI 规则

### 9.1 Provider

- 只支持 OpenAI 兼容 Chat Completions；
- Key 使用 Android Keystore 加密后存本地，不写日志、不进备份明文；
- 支持 `GET /models` 拉模型、`GET /user/balance` 查余额（可选）；
- 错误分类：401 / 402 / 408 / 413 / 422 / 429 / 5xx，给出可读文案；
- 402 余额不足不重试；网络错误有限重试。

### 9.2 三种模式

- `coach`：判断、评分解释、简历改写建议；
- `buddy`：面试前打气、被拒后复盘、节奏管理；
- `interviewer`：按 JD 模拟面试，追问、打分、给改进点。

三种模式独立 system prompt，不共享恋爱 / 角色扮演设定。可以共享用户事实，但必须经过权限和场景过滤。

提示词一律是文本模板：`app/src/main/resources/prompts/` 下的 `.tmpl`，随 APK 打包，走 classpath 读取，改文案不用改 Kotlin。语法与 `ai-companion` 的 `TemplateEngine` 一致（`{{ }}` / `{% if %}` / `{% for %}` / `{% include %}` / `{# #}`）。`system_*` 是缓存前缀，不许塞随轮次变化的内容；改完跑 `PromptTemplateTest`。

### 9.3 输出

- 结构化任务优先 JSON Output，例如：

```json
{
  "text": "给用户看的自然语言",
  "score": {"total": 72, "breakdown": [], "risks": []},
  "resume_patch": [{"section": "projects", "before": "", "after": "", "reason": ""}],
  "questions": [{"q": "", "why": "", "good_answer_hint": ""}]
}
```

- 解析必须容错：代码围栏、前后解释、截断 JSON、纯文本回退；
- 返回空内容时关闭 `response_format` 重试一次；
- 正文不使用 Markdown（不加粗、不列表、不表格），除非用户明确要求导出文档。

### 9.4 工具，而不是 prompt

模型需要以下能力时，必须调本地工具，不得自由发挥：

- `parse_jd(text|image)`：结构化 JD；
- `estimate_commute(origin, destination, city)`：线网寻路；
- `score_job(job, profile, weights)`：确定性评分；
- `tailor_resume(master, job)`：生成 diff，不直接落稿；
- `track_application(job, stage)`：状态流转。

工具返回结构化结果，模型只负责解释和下一步建议。

### 9.5 成本与上下文

- 不把完整聊天历史 + 完整简历 + 完整 JD 每轮全塞；
- 按场景取：相关项目、最近 N 条、摘要、当前 JD；
- 后台任务（复盘、摘要、画像）单独预算，失败静默，不阻塞主流程；
- 所有 AI 调用记录 token / 耗时（本地统计即可），便于发现异常。

## 10. 通勤

- 只做地铁 + 步行 + 手填分钟三种口径；
- 城市线网数据复用 MetroAndroid 的 JSON 格式与 12 城数据；
- 地址解析顺序：详细地址 → 商圈 → 区名 → 站名直配；
- 没有地铁数据时降级：有坐标算直线步行，没坐标让用户手填；
- 通勤结果必须展示：耗时、换乘次数、步行距离、票价（有则显示）；
- 同一起终点缓存结果，线网版本变化时失效；
- 不允许模型生成通勤时间。

## 11. 评分

- 默认 100 分制，分项：通勤、薪资、匹配度、成长 / 稳定性、风险；
- 每项给权重、原始值、得分、理由；
- 用户可在设置里改权重，保存权重版本；
- 评分是辅助决策，不是录取概率；文案避免“你一定能进”；
- 风险项单独标红：通勤超上限、薪资区间异常、频繁出差、职责过宽、外包 / 派遣等。

## 12. 简历

- 主简历是事实源，AI 改写只能基于已有事实；
- 输出 diff（原文 / 改后 / 理由），用户确认后才写入版本；
- 导出 PDF 必须可复现：同版本、同模板、同内容，排版稳定；
- 不自动编造数字、公司、项目、证书；没有数据就留空或提示补充；
- 支持导出 / 导入 JSON 备份，防止用户被锁死。

## 13. UI / UX

- 首次进入：填写城市、住处、通勤上限、目标岗位、导入主简历；
- 首页：今日动作 + 投递看板，不做聊天首页；
- 岗位详情：评分卡、通勤卡、JD 原文、简历版本、聊天入口；
- 面试：一页速览 + 模拟面试 + 复盘记录；
- 空状态必须给出下一步动作，不出现空白页；
- 深色模式、字体缩放、无障碍描述从第一版就考虑；
- 不使用 emoji 作为功能图标；图标统一矢量。

## 14. 隐私与安全

- 简历、JD、聊天、投递记录默认本地；
- Key 加密存储，日志禁止打印 Key、完整简历、完整聊天；
- 调试日志只在 debug 构建输出请求 / 响应摘要，release 关闭；
- 导出备份默认不包含明文 Key；
- 删除数据必须真的删除，不做“假删除”；
- 如果未来加云同步，先做端到端加密设计，不能先传明文再补。

## 15. 测试

必须有的纯函数测试：

- JD 字段解析与缺失字段兜底；
- 评分：权重、边界、风险项、版本兼容；
- 通勤：直达、换乘、无数据降级、缓存失效；
- 简历 diff：不新增事实、不改数字、段落顺序；
- 状态机：投递阶段合法流转；
- prompt：三种模式不串味、事实边界、JSON 解析容错。

必须有的工程测试：

- Room migration（每版都测，不允许 destructive）；
- Repository / ViewModel 关键路径；
- Compose UI smoke：首页、JD 详情、简历 diff；
- 无网络时核心流程可用；
- 404 / 401 / 402 / 429 / 空回复的 UI 表现。

测试原则：

- 单元测试不依赖真实网络；
- 网络测试用 MockWebServer；
- 截图 / 图片 fixture 放 `src/test/resources`；
- 不为了覆盖率写无意义断言。

## 16. 构建与发布

```bash
# Windows / Git Bash
export JAVA_HOME="C:/Program Files/Android/Android Studio/jbr"
./gradlew :app:assembleDebug --offline --console=plain
./gradlew :app:testDebugUnitTest --offline --console=plain
```

发布约定：

- 版本号 `versionCode` 单调递增，`versionName` 用 `x.y.z`；
- 每次发布写 `tools/out/notes-x.y.z.md`；
- 先侧载，不冲应用商店；正式签名和 CI 在 MVP 稳定后再补；
- release 包不能包含调试入口、测试 Key、明文日志；
- 发布前必须：全量单测、release 构建、真机安装、冷启动、核心闭环走一遍。

## 17. 分阶段

### P0 骨架

- Compose 单 Activity + 导航；
- Room 基础表 + DataStore；
- AI provider 配置 + Key 加密 + 连通性测试；
- 手动录入 JD + 投递看板。

### P1 判断值不值得投

- 粘贴 / 分享 / 截图导入 JD；
- 结构化字段 + 用户确认；
- 评分 + 通勤 + 风险项；
- 岗位详情页。

### P2 改简历

- 主简历结构化；
- 按 JD 生成 diff；
- 用户确认、版本管理；
- PDF 导出。

### P3 面试

- 面试速览；
- 模拟面试（interviewer 模式）；
- 复盘记录与下一步。

### P4 增强

- 周报 / 求职节奏；
- 多端同步 / 备份；
- 更细的评分口径；
- 可选的 buddy 情绪支持。

## 18. Agent 工作约束

- 动手前先读本文件，再读相关模块代码；
- 不确定产品边界时，优先做闭环内最小的那一步；
- 不引入新的大依赖、新账号体系、新云服务，除非先更新本文件并说明理由；
- 不改 UI 设计语言不打招呼；新页面先复用已有组件；
- 所有 schema 变更必须带 migration 和测试；
- 不把 Key、简历原文、聊天原文写进日志或提交；
- 提交信息用中文，说明“改了什么 + 为什么”；
- 每完成一个阶段，更新本文件的路线图和测试数量。

## 19. 完成定义（DoD）

一个功能算完成，至少满足：

- 在核心闭环里有明确位置；
- 有纯函数 / 业务测试；
- 有错误态、空态、无网络态；
- 不泄露敏感数据；
- 真机走通；
- 文档和 AGENTS.md 同步更新。

---

当前状态：**P0–P3 主闭环已完成，P4 已完成本地可做的部分**（2026-12-08）。

- P0：View/XML 骨架（无 Compose）、Room 12 表、AI provider + Keystore + 连通性测试、JD 导入 + 投递看板 —— 已落地。
- P1：本地解析 + AI 结构化确认（粘贴 / 系统分享 / 截图视觉识别）、100 分制可解释评分、12 城离线地铁通勤（工具 `tools/build_metro_assets.py` 从 MetroAndroid 生成约 738KB 精简线网，Kotlin 纯函数 Dijkstra）、手填兜底 —— 已落地。
- P2：主简历事实源与版本、AI 生成 diff + 事实锁校验 + 用户勾选确认、A4 PDF 导出、不含 API Key 的 JSON 备份 / 导入（防锁死）—— 已落地。
- P3：面试官模式一问一答、回答本地落库、后台小预算复盘、下一步动作 —— 已落地。
- P4 本地部分：近 7 天求职节奏周报（纯函数统计状态机事件）、评分权重可视化调整、可选的 buddy 语气开关 —— 已落地；多端同步按第 5 / 14 节约束继续不做（需要先做端到端加密设计）。
- 模板与规则（2026-12-08）：设置新增「模板与规则」页（参考 MetroAndroid 的 `JdTemplateActivity`，按本仓库架构重写）。JD 解析词表 / 正则与六段 AI 提示词可在界面改，保存到本地 JSON 并覆盖打包默认；支持校验、单条恢复默认、导出 JSON，不含简历 / Key / 聊天等隐私内容。规则校验失败不写盘，避免坏配置静默退回默认值。
- 结构化简历与 md 主稿（2026-12-08）：简历页新增「简历结构」（基本信息 / 个人优势 / 项目 / 工作 / 教育，RecyclerView + item XML 增删改，单条编辑独立 Activity）与「全屏编辑 md 主稿」。事实库存 `master_resume.structuredJson`，`ResumeRenderer` 纯函数渲染成 md2resume 格式底稿；改结构或生成主稿都升版本，PDF 导出能正确解析 md 标记。事实锁仍独立于结构，AI 不能往事实库新增内容。
- 自定义经历分区（2026-12-08）：「其他经历」支持用户任意命名的分区（内置社团 / 志愿 / 竞赛 / 证书 / 实习快捷入口），分区下条目复用同一个经历编辑器。存在 `ResumeStructure.customSections`，不新增表；`ResumeRenderer.normalizeCustomSections` 过滤空名与空分区、压平换行、同名合并，固定三类之后按分区顺序渲染，条目用中性小标题。空分区不进主稿，删除分区会真的删掉条目。结构页对 `repo.resume` 持续 collect，子页保存后列表即时刷新。
- 通勤助手与高德（2026-12-08）：设置新增「通勤助手」页。高德 Key 复用 Keystore 加密，密文存 `filesDir/settings/amap_key.txt`；地址 → POI / geocode → 最近站 + 步行距离（GCJ-02 与线网坐标同口径，步行按 1.3 绕行系数）。无 Key、无网络、无对应线网、解析失败一律给可读提示并降级到手填最近站 / 分钟数，不编造坐标或时间；地铁耗时仍由离线线网确定性计算。
- 结构页加载时序与布局修复（2026-12-08）：ViewModel 用 `loaded` 标记 Room 首次返回，页面只在加载完成后首次填充表单，避免 `EMPTY` 占位值提前把 `filled` 锁死导致二次进入空白。`QqChipButton` 自带 `layout_weight=1`，在结构页 / 分区页局部覆盖为 `wrap_content`，避免「添加」按钮撑满半屏；列表 item 统一加 8dp 上边距，条目之间不再贴在一起。
- 结构化简历 JSON 导入（2026-12-08）：简历结构页新增「导入结构化 JSON 简历」，走系统文件选择器；`ResumeImport.parse` 同时接受纯 `ResumeStructure` JSON 与本地备份 JSON 里的 `resume.structuredJson`，坏 JSON / 空内容拒绝写盘。导入只替换事实库，不动主稿、岗位数据和 AI Key；成功后刷新表单，用户再点「按结构生成主稿」得到新底稿。
- UI 架构（硬约束）：**界面信息一律写在 `res/layout/*.xml`，不在 Kotlin 里构建界面**——代码只用 ViewBinding 取控件、绑数据、发 Intent；列表用 RecyclerView + item XML；禁止 `TextView(this)`、`findViewById` 手拼布局、`addView`。**全部页面都是 Activity**（`MainActivity` + `JobImport/JobDetail/Resume/Interview` + `Settings/SettingsProfile/SettingsPalette/SettingsAi/SettingsWeights/SettingsTemplates/SettingsCommute/SettingsBackup` + `ResumeStructure/ResumeEntryEdit/ResumeOtherSection/ResumeDraft`），不使用 Fragment 与 Compose，不允许 `*Screen` 命名；每个 Activity 必须在 `AndroidManifest.xml` 注册，并存在同名 `activity_*.xml`。
- 首页简历快捷入口与主简历去版本号（2026-12-08）：首页标题栏「设置」左侧新增简历图标（`ic_resume.xml`），点击直达 `ResumeStructureActivity` 编辑事实库。主简历相关界面对用户不再展示版本号：标题固定「主简历」、按钮「保存主简历」/「导出 A4 PDF」、状态提示去掉 `vN`、PDF 页眉不再写「简历 vN」、导出文件名按模板命名不带版本号；数据库 `master_resume.version` 仍单调递增，仅内部追溯用，不在 UI / PDF 出现。已在真机点击图标并走「岗位详情 → 改简历」确认。
- AI 回复容错与灰色气泡（2026-12-08）：`JsonReply` 新增线上兼容层——`questions` 同时接受字符串数组 `["问题？"]` 与对象数组 `[{"q":...}]`，`repair()` 按括号栈补齐 `}` / `]`，截断 JSON 也只把 `text` 字段显示给用户，**绝不把 JSON 源码丢进气泡**。面试官提示词同步说明两种 `questions` 写法都收。AI 气泡背景改固定中性灰（`qq_bubble_ai`），正文深灰（`qq_bubble_ai_text`），不随五套主题变化，与用户侧彩色气泡区分。
- 模拟面试断点续接（2026-12-08）：出题成功后立即把题目落 `interview_session`，`submit` / `finish` 用同一条记录更新而不是重复插入；页面进入时从 Room 最近一条恢复题目与复盘，退出再进来不用重新出题。
- PDF 模板（2026-12-08）：`PdfTemplates` 内置经典单栏 / 现代简约 / 紧凑一页三款， margins、字号、行距、分隔线、姓名居中、项目符号各不同；`ResumePdfExporter` 按模板参数排版，导出文件名 `resume-<模板id>.pdf`。选择存 `filesDir/settings/pdf_template.json`，设置新增「简历模板」页，三款卡片带 XML 样例预览，选中后设置主页摘要即时刷新。调研确认继续用 Android 原生 `PdfDocument`（无依赖、离线、排版可控），不引入 iText / HTML 转 PDF。
- 地铁里程与站名落点修复（2026-12-08）：`tools/build_metro_assets.py` 原来用 `b.next` 作 A→B 距离，整体错位一站（应人石→百旺 记成 4.852km，实际 2.913km），改用 `a.next` 后 12 城资产重生成、双向里程一致；真机确认应人石→后海为「13号线 · 9 站 · 33 分钟」，不再是「9 分钟 1 站」。`MetroPlaces.matchStation` 从宽松 `contains` 改为独立地名片段判定（末尾精确 + 楼栋后缀 + 行政区前缀放行），「深圳市南山区」不再误命中「南山站」。通勤起点以用户设置的家为准，AI 工具与详情页 JD 地址都不能塞进 origin（避免被 JD 地址覆盖）；详情页起点输入框预填家。
- 面试出题与首页联动（2026-12-08）：`JsonReply.parse` 支持裸 `questions` 数组（面试官提示词要求「只输出 questions 数组」，模型返回裸数组时原来会把数组里第一个问题对象当成整个回复，导致「没有拿到题目」）；`AppRepository.ask` 落库时把 questions 写进 assistant content，避免上下文丢失。首次出题发 `PipelineEvent.INTERVIEW` 推进岗位阶段（已在 OFFER 的岗位不会再回退）；`HomeViewModel.refreshWeekly()` 在首页 `onResume` 与状态变更后重算周报，岗位详情 `onResume` 重读阶段，统计瓷片 / 待办 / 卡片随状态机实时变化。真机验证：出题成功、题目落库、退出再进恢复题目、首页统计同步。
- UI 视觉：按 `../ai-companion` 的视觉语言，浅色语义配色（浅蓝标题栏 / 白卡片 / 灰底输入框 / 圆角与语义色按钮），全部走 `?attr/mc*` 令牌 + `ThemeOverlay.Job.*`；五套配色只改强调色，正文灰阶与危险色不变；首页不显示底部导航，标题栏依次为简历图标 / 设置齿轮 / 加号；设置拆成七个独立 Activity，列表行用彩色图标块 + 箭头；Coach / 面试官用聊天气泡。
- 系统栏：`BaseActivity` 统一 `WindowCompat.setDecorFitsSystemWindows(false)`，给 `@id/headBar` 加顶部 inset（标题栏底色延伸进状态栏），根布局加底部 inset 让出手势导航条；targetSdk 35 强制 edge-to-edge，新增页面必须给顶栏加 `@id/headBar`。
- 上下文成本：唯一入口 `ai/context/SceneContext.assemble()`；在 DSH 原四道闸之外补齐滚动摘要压缩（`ConversationSummary`，按完整轮切分，后台静默失败）、上一条消息间隔、模型窗口压力裁剪与溢出一次重试、确定性工具契约与一次性工具结果。任何组装逻辑改动必须跑 `ContextRegressionTest` 与 `FeatureTest`。
- 数据：Room 升到 v2，新增 `ai_session_summary` 与 `user_profile.homeStation / scoreWeightsJson`，显式 `MIGRATION_1_2`，无破坏性迁移；schema `2.json` 已导出。模板配置、通勤补充设置与高德 Key 密文另存 `filesDir/settings/` 下三个文件，不进 Room、不需要 migration；结构化简历事实库复用 `master_resume.structuredJson`，不新增表；只持久化与打包默认不同的提示词，避免升级后老默认值被钉在用户文件里。
- 投递看板删除岗位（2026-12-08）：看板卡片右侧箭头换成删除图标（`ic_delete`，危险色），点击弹 `MaterialAlertDialogBuilder` 确认框，文案列明会一并删除投递 / 面试 / 聊天 / 摘要，取消不删。Repository `deleteJob` 用 `db.withTransaction` 显式删 `ai_message` / `ai_session_summary` 后再删岗位（Room 外键只级联有 FK 的表，聊天靠 sessionKey 关联，不显式删会留下孤立聊天）；前缀 `jobSessionPrefix(id)` 带结尾冒号，避免删 job 1 时误伤 job 12。ViewModel 已有 `delete()` 会在删后重算周报。
- 全模块删除能力（2026-12-08）：除看板删岗位外补齐三处——① 简历：结构页三类经历卡 + 自定义分区卡各有危险色删除图标，条目编辑页新建时不显示删除、已存在时显示；删除前统一 `MaterialAlertDialogBuilder` 确认。领域纯函数 `ResumeStructure.withoutEntry(section,index,sectionIndex)` / `withoutCustomSection(index)` 按索引精确移除、越界原样返回，删除走 `saveResumeStructure` 升版本；自定义分区页删条目前先 `persistName()`，避免把用户未保存的改名吞掉。② 模拟面试：`InterviewDao.deleteForJob(jobId)` + `Repository.clearInterviewHistory(jobId)` 在同一事务删面试记录与面试官/复盘会话（**不用岗位前缀**，否则会误删教练/搭子对话），面试页有「清空面试记录」确认入口，清空后 VM 复位到可重新出题的初始态。③ 教练/搭子对话：详情页「清空对话」只清当前模式的 `sessionKey`，另一种模式不受影响。所有删除均「先确认、后真删、失败给可读错误」。
- 测试基线：JVM 单测 **88 项全绿**（上下文 10 + 领域 11 + 新功能 20 + provider 2 + prompt 10 + 模板与规则 7 + 简历与通勤 10 + 回复与模板 7 + 地铁与面试联动 5 + 删除相关 6，含删除前缀 / 事务级联 / 看板入口 / 简历按索引精确删除 / 分区删除 / 面试精确清会话 / 对话只清当前模式 / 确认框存在）；`tools/regression_check.py` **31/31** 通过（30 项代码级不变量 + 单测 + debug 构建，其中 5 项专门守「界面在 XML / 全 Activity / 无 Compose / 无 Screen / 无代码建 View」）；`assembleDebug` 与 `assembleRelease` 均通过。
- 模拟器：已在 AVD `metro-test-api35` 逐页走查——首页（齿轮 + 加号、无底部导航）、导入（粘贴保存）、岗位详情（评分明细 RecyclerView、手填 35 分钟算分 67、聊天气泡空态）、主简历、模拟面试、设置五页、配色切换（薄荷生效后回首页）；无 FATAL 崩溃，测试数据已清理。**模板与规则、通勤助手、简历结构 / 其他经历分区 / 结构化 JSON 导入 / 主稿页未做模拟器走查，留待自测；首页简历快捷入口、主简历去版本号、设置中简历模板入口与三款预览、地铁通勤、模拟面试出题与断点续接、首页统计联动均已在真机点击验证。**
- 已知偏差：DataStore 未引入（设置项仍存 `user_profile`）；截图识别依赖用户自配的视觉模型，未配置时给出可读错误并允许手动粘贴；评分权重可改但口径版本串用时间戳而非递增整数；高德 Key 需用户自配，未配置时通勤助手只做手填兜底，不联网；高德坐标与线网坐标都按 GCJ-02 使用，未做 WGS-84 转换。
