# 求职陪跑

一个本地优先的 Android 求职助手：接你自己买的模型服务，帮你判断岗位值不值得投、算通勤、改简历、练面试、记投递进度。

岗位、简历、面试记录、评分都落在本机 Room 数据库；API Key 用 Android Keystore 加密。除了你配置的模型接口，没有任何服务器参与——离线线网、评分、通勤、PDF 全在本机算。

> 个人开发中的可侧载版本，尚未上架。`minSdk 26` / `targetSdk 35`。

## 能做什么

**先判断值不值得投**

- 粘贴 JD、截图识别，或者从别的 App 直接分享文本进来；AI 抽出的字段先给你确认，确认后才落库
- 五项加权评分（通勤 / 薪资 / 匹配 / 成长 / 风险，默认 20 / 25 / 30 / 15 / 10），每项都给依据；缺数据就在那一项上明说「未提供」，不硬凑分
- 权重可以改，合计必须 100；改权重会升口径版本，旧岗位的分数保留原版本，能追溯「当时是按什么标准打的」
- 单程通勤用 12 城离线地铁线网真算（上海 / 北京 / 深圳 / 广州 / 成都 / 重庆 / 南京 / 苏州 / 天津 / 郑州 / 合肥 / 徐州），不是让模型估分钟；没填站名也可以手填

**改简历不编造**

- 主简历是唯一事实源，所有改写都是对它的 diff：原文、改后、理由
- 只允许重组、压缩、对齐关键词；新增公司、项目、数字、证书的条目会被事实锁整条丢弃，不会送到你面前
- 逐条勾选后才写入，写入即生成新版本；可导出 A4 PDF，同一版本 + 同一文本永远得到同一排版

**练面试**

- 按 JD 出题、一次只问一个问题，你答完给一个改进点再问下一个
- 面试官模式有独立的上下文预算，不挤占你平时跟教练的对话
- 结束出一份复盘：3 个改进点 + 1 个下一步

**记投递进度**

- 8 个阶段的状态机（待判断 → 准备投递 → 已投递 → HR 沟通 → 面试中 → 已 offer / 已结束 / 已归档），非法流转会被拦
- 首页「今日动作」只显示还没归档、还没 offer 的岗位，每条都带「下一步该做什么」

**问问题**

- 教练模式（判断、解释评分、改写建议）和搭子模式（被拒后复盘、节奏管理）分开，人格不共用
- 回答只带当前岗位相关的上下文：简历只截相关片段，JD 只带摘要，历史按整轮压缩——省钱也省你的等待

## 快速开始

### 构建安装

前置：Android Studio、JDK 17+、Android SDK 35。

```bash
./gradlew :app:assembleDebug --offline --console=plain
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.rabbitc.jdassistance/.app.MainActivity
```

也可以把 APK 发到手机点击安装。

### 第一次使用

1. 首页右上角齿轮 →「AI 服务」→ 选一个预设（DeepSeek / OpenAI / 智谱 GLM / 通义 Qwen / Moonshot）或自己填端点，填模型名和 Key，点「保存并测试连接」。
2. 齿轮 →「我的信息」：城市、住处最近地铁站、单程通勤上限。这三样不填也能用，只是离线算通勤需要地铁站名。
3. 首页「导入一个新岗位」：粘贴 JD 或截图识别，确认字段后保存。
4. 进岗位详情看评分和通勤；再往下是「改简历」「模拟面试」「推进阶段」。

## 上下文与成本

每次请求只发这些，顺序固定：

```text
system（稳定前缀，可命中缓存）
→ 完整 user/assistant 轮（只发完整轮，不拆轮）
→ 动态快照 <system-reminder>（更早对话的摘要 + 当前岗位 + 相关简历片段 + 我的信息）
→ 一次性背景（工具结果，只活在这一轮）
→ 时间块（现在几点 + 距上一条消息多久）
→ 当前用户消息
```

| 场景 | 轮数 | 预算 | 用途 |
| --- | --- | --- | --- |
| 教练 | 6 轮 | 6000 token | 判断、评分解释、改写建议 |
| 搭子 | 4 轮 | 4000 token | 拒绝复盘、节奏管理 |
| 面试官 | 8 轮 | 7000 token | 出题、追问 |
| 后台 | 0 轮 | 1500 token | 摘要压缩、截图抽取、面试复盘 |

历史图片只留 `[图片]` 占位；更早的轮次由后台小预算压成滚动摘要，cutoff 之前的完整轮不再重复计费。首页显示近 24 小时估算用量。

## 提示词模板

所有喂给模型的提示词都是文本模板，在 `app/src/main/resources/prompts/` 下，共 14 个 `.tmpl`，语法与 ai-companion 的模板引擎一致。改文案不用改 Kotlin，详见[开发指南](doc/02-开发指南.md)。

## 数据与隐私

```text
databases/jd.db      Room：12 张表（schema v2）
files/resume/        导出的 A4 PDF
files/backup/        导出的 JSON 备份
files/               Keystore 引用（明文 Key 不落库）
assets/metro/        12 城精简线网，约 760KB，离线用
```

联网只发生在你配置的模型接口。没有账号、没有云同步；换机靠导出 / 导入 JSON 备份，备份不含 API Key（要重新配一次服务）。

`allowBackup=false`，系统备份规则也排除了数据库；v1 → v2 用显式 `MIGRATION_1_2`，禁止破坏性迁移。

## 目录

```text
app/src/main/java/com/rabbitc/jdassistance/
├── app/           Application、Activity、主题、ViewModel（一页一个 Activity）
├── data/db/       Room 实体、DAO、迁移
├── data/repo/     用例层：UI 不直接调 provider
├── domain/jd/     JD 结构化与字段合并
├── domain/score/  五项加权评分、口径版本
├── domain/commute/  线网、寻路、票价、降级
├── domain/resume/ 事实锁、diff、应用器
├── domain/interview/ 面试问答存储
├── domain/pipeline/ 投递状态机
├── ai/context/    预算、滚动摘要、组装（省钱核心）
├── ai/prompt/     模板引擎、加载入口、按用途取用
├── ai/reply/      JSON Output 容错解析
├── ai/tools/      确定性工具契约
├── ai/provider/   Keystore、OkHttp、多模态消息、错误分类
└── ui/            首页、JD、简历、面试、设置

app/src/main/resources/prompts/   14 个提示词模板
app/src/main/res/                layout / values / mipmap / drawable
design/icon/                     启动图标源图、提示词模板、导出脚本
tools/                          回归脚本、线网资产生成脚本
```

**写界面的纪律**：文案和结构一律写在 `res/layout` 的 XML，代码只做 ViewBinding + 观察 Flow + 渲染列表；没有 Compose，没有 `*Screen`，全部是 Activity。回归脚本会拦住违规改动。

## 测试

```bash
JAVA_HOME="C:/Program Files/Android/Android Studio/jbr" ./gradlew :app:testDebugUnitTest --offline
python tools/regression_check.py
```

当前 **50 项单测**全绿，**31 项架构与成本回归**全过（含 Gradle 单测 + 构建）。

回归重点：

- `ContextRegressionTest`：前缀稳定、整轮淘汰、重试不重复、摘要与窗口压力都进唯一入口
- `PromptTemplateTest`：事实锁语句、JSON 字段名、上下文标签、变量替换
- `tools/regression_check.py`：无 Compose / 全 Activity / 界面不在代码里建 / 提示词不在代码里内联 / 图标资源齐备

## 文档

- [使用指南](doc/01-使用指南.md)：每个页面怎么点、每个功能怎么用、常见问题
- [开发指南](doc/02-开发指南.md)：架构、上下文与成本、提示词模板、算法、数据、构建
- [文档索引](doc/00-索引.md)

## 许可证

个人项目，暂未选定开源许可证。引用代码前请联系作者。
