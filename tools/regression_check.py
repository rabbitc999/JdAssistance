#!/usr/bin/env python3
"""P0 回归：检查成本约束的代码级不变量 + 调用 Gradle 单测/构建。

用法：python tools/regression_check.py [--skip-gradle]
"""
import os
import subprocess
import sys

if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "app", "src", "main", "java", "com", "rabbitc", "jdassistance")


def read(path):
    with open(os.path.join(SRC, path), encoding="utf-8") as f:
        return f.read()


def check(name, ok, detail=""):
    print(("PASS " if ok else "FAIL ") + name + ((" :: " + detail) if detail else ""))
    return ok


def main():
    results = []

    ctx = read("ai/context/SceneContext.kt")
    results.append(check("上下文唯一入口含四段顺序",
                         "ScenePrompts.stable" in ctx and "buildDynamic" in ctx and "renderTime" in ctx))

    results.append(check("历史按整轮淘汰", "completeTurns" in ctx and "fitBudget" in ctx))
    results.append(check("重试时当前消息不重复", "currentId == null || it.id == 0L || it.id != currentId" in ctx))
    results.append(check("滚动摘要与窗口压力都进唯一入口",
                         "historySummary" in ctx and "contextWindow" in ctx and "clampToWindow" in ctx))

    summary = read("ai/context/ConversationSummary.kt")
    results.append(check("压缩按完整轮切分且后台生成",
                         "SceneContext.completeTurns" in summary and "shouldCompact" in summary))

    tools = read("ai/tools/DeterministicTools.kt")
    results.append(check("确定性工具契约存在",
                         all(n in tools for n in ["parse_jd", "estimate_commute", "score_job", "tailor_resume", "track_application"])))

    budget = read("ai/context/TokenBudget.kt")
    results.append(check("后台任务独立预算", "BACKGROUND" in budget and "maxTurns = 0" in budget))

    prompts = read("ai/prompt/ScenePrompts.kt")
    results.append(check("三种模式独立 prompt 且无恋爱设定",
                         all(s in prompts for s in ["COACH", "BUDDY", "INTERVIEWER"])
                         and "恋人" not in prompts.replace("不扮演恋人或角色", "")))

    repo = read("data/repo/AppRepository.kt")
    results.append(check("Repository 不直接 OkHttp 调用",
                         "SceneContext.assemble" in repo and "OkHttpClient(" not in repo))

    vault = read("ai/provider/KeyVault.kt")
    results.append(check("Key 使用 Keystore AES-GCM",
                         "AndroidKeyStore" in vault and "AES/GCM/NoPadding" in vault))

    results.append(check("溢出只重试一次且更紧预算",
                         "isOverflow" in repo and "tightened" in repo and "allowTools" in repo))
    results.append(check("截图识别仍走唯一上下文入口",
                         "extractJdFromImage" in repo and "SceneContext.assemble" in repo))

    provider = read("ai/provider/OpenAiClient.kt")
    results.append(check("多模态图片按OpenAI part发送",
                         "image_url" in provider and "buildJsonArray" in provider))

    db = read("data/db/AppDatabase.kt")
    results.append(check("数据库禁止破坏性迁移",
                         "fallbackToDestructiveMigration" not in db and "exportSchema = true" in db))
    results.append(check("迁移版本已升级且注册", "version = 2" in db and "addMigrations(MIGRATION_1_2)" in db))

    backup = read("data/repo/BackupManager.kt")
    results.append(check("JSON备份不含APIKey",
                         "AiProviderEntity" not in backup and "encryptedKey" not in backup))
    results.append(check("周报由纯函数统计", "JobCadence" in repo and "weeklyReport" in repo))

    metro_dir = os.path.join(SRC, "..", "..", "..", "..", "assets", "metro")
    assets = [f for f in os.listdir(os.path.normpath(metro_dir)) if f.endswith(".json")] if os.path.isdir(os.path.normpath(metro_dir)) else []
    results.append(check("12城精简线网资产齐备", len(assets) == 12, f"{len(assets)} 个"))

    # ===== 界面架构：全部 layout XML + 全 Activity，不引入 Compose =====
    root_read = lambda *parts: open(os.path.join(ROOT, *parts), encoding="utf-8").read()

    gradle_file = root_read("app", "build.gradle.kts")
    results.append(check("未引入 Compose（界面走 View + XML）",
                         "androidx.compose" not in gradle_file and "composeOptions" not in gradle_file))
    results.append(check("已开启 ViewBinding", "viewBinding = true" in gradle_file))

    kt_files = []
    for dirpath, _, files in os.walk(SRC):
        for name in files:
            if name.endswith(".kt"):
                kt_files.append(os.path.join(dirpath, name))
    results.append(check("没有 Screen 命名（全 Activity）",
                         not any(f.endswith("Screen.kt") for f in kt_files)))

    # 每个 Activity 必须：继承 BaseActivity + 在清单注册 + 有对应 activity_*.xml
    import re
    activity_classes = set()
    for f in kt_files:
        with open(f, encoding="utf-8") as fh:
            text = fh.read()
        activity_classes.update(re.findall(r"class\s+(\w+Activity)\s*:\s*BaseActivity", text))

    manifest = root_read("app", "src", "main", "AndroidManifest.xml")
    declared = set(re.findall(r'android:name="\.(?:[\w]+\.)*(\w+Activity)"', manifest))
    missing = sorted(activity_classes - declared)
    results.append(check("全部 Activity 已在清单注册", not missing, ",".join(missing) or f"{len(activity_classes)} 个"))

    def snake(name):
        base = name[: -len("Activity")] if name.endswith("Activity") else name
        return re.sub(r"(?<!^)(?=[A-Z])", "_", base).lower()

    layout_dir = os.path.join(ROOT, "app", "src", "main", "res", "layout")
    layouts = set(os.listdir(layout_dir))
    no_layout = [a for a in sorted(activity_classes) if f"activity_{snake(a)}.xml" not in layouts]
    results.append(check("每个 Activity 都有 layout XML", not no_layout, ",".join(no_layout) or f"{len(layouts)} 个布局"))

    # 代码里不允许自己 new View / 手写 addView
    programmatic = []
    for f in kt_files:
        with open(f, encoding="utf-8") as fh:
            text = fh.read()
        if "TextView(" in text or "addView(" in text:
            programmatic.append(os.path.basename(f))
    results.append(check("界面不在代码里创建（无 new View / addView）", not programmatic, ",".join(programmatic)))

    results.append(check("列表用 RecyclerView + item XML",
                         "RecyclerView" in read("app/MainActivity.kt")))

    # 启动图标：自适应 XML 指向前景位图 + 五档密度齐全 + 清单引用
    res = os.path.join(ROOT, "app", "src", "main", "res")
    adaptive = ""
    for name in ("ic_launcher.xml", "ic_launcher_round.xml"):
        p = os.path.join(res, "mipmap-anydpi-v26", name)
        if os.path.exists(p):
            with open(p, encoding="utf-8") as fh:
                adaptive += fh.read()
    results.append(check("自适应图标前景走 mipmap 位图",
                         "@mipmap/ic_launcher_foreground" in adaptive))
    missing_icon = [d for d in ("mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi")
                    if not os.path.exists(os.path.join(res, f"mipmap-{d}", "ic_launcher_foreground.png"))]
    results.append(check("五档密度都有图标前景", not missing_icon, ",".join(missing_icon)))
    results.append(check("清单同时声明 icon 与 roundIcon",
                         'android:icon="@mipmap/ic_launcher"' in manifest
                         and 'android:roundIcon="@mipmap/ic_launcher_round"' in manifest))

    # 提示词：全部走 resources/prompts 的 tmpl，代码里不允许再内联长提示词
    prompt_dir = os.path.join(ROOT, "app", "src", "main", "resources", "prompts")
    tmpl = sorted(f[:-5] for f in os.listdir(prompt_dir) if f.endswith(".tmpl")) if os.path.isdir(prompt_dir) else []
    required_tmpl = {
        "system_base", "system_coach", "system_buddy", "system_interviewer", "system_background",
        "context_header", "context_footer", "task_jd_ocr", "task_resume_patch",
        "task_interview_start", "task_interview_next", "task_interview_review",
        "task_summary", "tools_instruction",
    }
    results.append(check("提示词模板齐备", required_tmpl.issubset(set(tmpl)),
                         f"{len(tmpl)} 个"))

    inline = [
        rel for rel, needle in (
            ("data/repo/AppRepository.kt", "只输出包含 resume_patch"),
            ("data/repo/AppRepository.kt", "读取这张招聘截图"),
            ("ui/interview/InterviewViewModel.kt", "按 JD 开始第一轮面试"),
            ("ai/context/ConversationSummary.kt", "请把下面的对话压缩"),
            ("ai/prompt/ScenePrompts.kt", "你是求职教练"),
        ) if needle in read(rel)
    ]
    results.append(check("提示词不在代码里内联", not inline, ",".join(inline)))

    if "--skip-gradle" not in sys.argv:
        env = dict(os.environ)
        java_home = env.get("JAVA_HOME", "")
        if not java_home or not os.path.isdir(java_home):
            java_home = "C:/Program Files/Java/jdk-22"
        if os.path.basename(java_home.rstrip("\\/")).lower() == "bin":
            java_home = os.path.dirname(java_home.rstrip("\\/"))
        env["JAVA_HOME"] = java_home
        gradle = "gradlew.bat" if os.name == "nt" else "./gradlew"
        cmd = [os.path.join(ROOT, gradle), ":app:testDebugUnitTest", ":app:assembleDebug",
               "--offline", "--console=plain"]
        proc = subprocess.run(cmd, cwd=ROOT, env=env)
        results.append(check("Gradle 单测 + debug 构建", proc.returncode == 0))

    failed = sum(1 for r in results if not r)
    print(f"\n{len(results) - failed}/{len(results)} passed")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
