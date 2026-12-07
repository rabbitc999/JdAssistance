package com.rabbitc.jdassistance.ui.settings

import android.content.Intent
import android.os.Bundle
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.rabbitc.jdassistance.R
import com.rabbitc.jdassistance.ai.prompt.PromptTemplates
import com.rabbitc.jdassistance.ai.prompt.TemplateEngine
import com.rabbitc.jdassistance.databinding.ActivitySettingsTemplatesBinding
import com.rabbitc.jdassistance.data.repo.TemplateStore
import com.rabbitc.jdassistance.domain.jd.JdRules
import com.rabbitc.jdassistance.ui.base.BaseActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 模板与规则：把原先写死在代码 / .tmpl 里的东西搬到界面里改。
 *
 * 七项：解析规则（固定表单）+ 六段提示词（整段文本）。切换项时未保存的内容留在
 * [drafts] 里；「保存」一次写两份 JSON，「恢复默认」只重置当前项。
 *
 * 界面全部在 activity_settings_templates.xml，这里只用 ViewBinding 取控件。
 */
class SettingsTemplatesActivity : BaseActivity() {

    private enum class Item(
        val template: String?,
        val required: List<String>,
        val hint: String,
    ) {
        RULES(
            null, emptyList(),
            "词表一行一个；正则写坏会当场拦下，不会存进去。改完下次解析生效。",
        ),
        COACH(
            "system_coach", emptyList(),
            "教练模式的固定规则。这是缓存前缀，不要放随轮次变化的内容。",
        ),
        INTERVIEWER(
            "system_interviewer", emptyList(),
            "面试官模式的固定规则。同样不要放动态内容。",
        ),
        BUDDY(
            "system_buddy", emptyList(),
            "搭子语气：被拒后打气、节奏管理。保持专业克制。",
        ),
        JD_OCR(
            "task_jd_ocr", emptyList(),
            "截图识别后的结构化任务提示词，决定字段怎么抽。",
        ),
        RESUME(
            "task_resume_patch", emptyList(),
            "简历 diff 的 task 提示词。事实锁仍是硬约束，改这里不能绕过它。",
        ),
        REVIEW(
            "task_interview_review", listOf("transcript"),
            "面试复盘的 task 提示词。必须保留 {{transcript}}，运行时插入整段问答。",
        ),
    }

    private lateinit var binding: ActivitySettingsTemplatesBinding

    private var rules: JdRules = JdRules.DEFAULT
    private var overrides: Map<String, String> = emptyMap()
    private val drafts = HashMap<Item, String>()
    private var current: Item = Item.RULES
    private var loaded = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsTemplatesBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnBack.setOnClickListener { finish() }
        binding.btnSaveTemplates.setOnClickListener { save() }
        binding.btnResetTemplate.setOnClickListener { resetCurrent() }
        binding.btnCheckTemplate.setOnClickListener { check() }
        binding.btnExportTemplates.setOnClickListener { export() }
        chips().forEachIndexed { index, chip ->
            chip.setOnClickListener { switchTo(Item.entries[index]) }
        }

        load()
    }

    /** chip 顺序必须与 Item.entries 一致；顺序写在 XML 里，这里只取控件。 */
    private fun chips(): List<TextView> = listOf(
        binding.chipRules, binding.chipCoach, binding.chipInterviewer, binding.chipBuddy,
        binding.chipJdOcr, binding.chipResume, binding.chipReview,
    )

    private fun load() {
        lifecycleScope.launch {
            val snapshot = withContext(Dispatchers.IO) { TemplateStore.load(this@SettingsTemplatesActivity) }
            rules = snapshot.rules
            overrides = snapshot.overrides
            Item.entries.forEach { item ->
                val name = item.template ?: return@forEach
                drafts[item] = overrides[name]?.takeIf { it.isNotBlank() }
                    ?: PromptTemplates.defaultRaw(name)
            }
            fillRules(rules)
            switchTo(current, keepDraft = false)
            loaded = true
        }
    }

    private fun switchTo(item: Item, keepDraft: Boolean = true) {
        if (keepDraft && loaded && current.template != null) {
            drafts[current] = binding.tplEditor.text.toString()
        }
        current = item
        chips().forEachIndexed { index, chip ->
            val selected = Item.entries[index] == item
            chip.isSelected = selected
            chip.setTextColor(
                ContextCompat.getColor(this, if (selected) R.color.qq_blue_dark else R.color.qq_muted),
            )
        }
        val isRules = item == Item.RULES
        binding.ruleFormScroll.isVisible = isRules
        binding.tplEditor.isVisible = !isRules
        if (!isRules) {
            binding.tplEditor.setText(drafts[item].orEmpty())
            binding.tplEditor.setSelection(0)
            binding.tplEditor.scrollTo(0, 0)
        } else {
            binding.ruleFormScroll.post { binding.ruleFormScroll.scrollTo(0, 0) }
        }
        binding.tplHint.text = item.hint
    }

    private fun fillRules(r: JdRules) {
        binding.ruleCities.setText(r.cities.joinToString("\n"))
        binding.ruleSkills.setText(r.skillWords.joinToString("\n"))
        binding.ruleDuty.setText(r.dutyKeys.joinToString("\n"))
        binding.ruleRequire.setText(r.requireKeys.joinToString("\n"))
        binding.ruleSalary.setText(r.rxSalary)
        binding.ruleMonths.setText(r.rxMonths)
        binding.ruleExperience.setText(r.rxExperience)
        binding.ruleEducation.setText(r.rxEducation)
        binding.ruleDistrict.setText(r.rxDistrict)
    }

    private fun lines(edit: EditText): List<String> = edit.text.toString()
        .lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    private fun oneLine(edit: EditText, fallback: String): String {
        val value = edit.text.toString().replace("\n", "").trim()
        if (value.isEmpty()) {
            edit.setText(fallback)
            return fallback
        }
        if (value != edit.text.toString()) edit.setText(value)
        return value
    }

    /** 收集规则；正则写坏 / 词表空时给出提示并返回 null，不让坏配置写进文件。 */
    private fun collectRules(): JdRules? {
        val next = JdRules(
            cities = lines(binding.ruleCities),
            skillWords = lines(binding.ruleSkills),
            dutyKeys = lines(binding.ruleDuty),
            requireKeys = lines(binding.ruleRequire),
            rxSalary = oneLine(binding.ruleSalary, JdRules.DEFAULT.rxSalary),
            rxMonths = oneLine(binding.ruleMonths, JdRules.DEFAULT.rxMonths),
            rxExperience = oneLine(binding.ruleExperience, JdRules.DEFAULT.rxExperience),
            rxEducation = oneLine(binding.ruleEducation, JdRules.DEFAULT.rxEducation),
            rxDistrict = oneLine(binding.ruleDistrict, JdRules.DEFAULT.rxDistrict),
        )
        val error = JdRules.validate(next)
        if (error != null) {
            showStatus(error, ok = false)
            return null
        }
        return next
    }

    /**
     * 只存和打包默认不一样的项：把整份默认钉进 JSON 会让以后的模板升级到不了老用户手里。
     */
    private fun collectOverrides(): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        Item.entries.forEach { item ->
            val name = item.template ?: return@forEach
            val text = drafts[item].orEmpty()
            if (text.isBlank()) return@forEach
            if (text.trim() == PromptTemplates.defaultRaw(name).trim()) return@forEach
            out[name] = text
        }
        return out
    }

    private fun save() {
        if (!loaded) {
            toast("还在加载，稍等一下")
            return
        }
        if (current.template != null) drafts[current] = binding.tplEditor.text.toString()
        val nextRules = collectRules() ?: return
        val nextOverrides = collectOverrides()
        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                TemplateStore.save(this@SettingsTemplatesActivity, nextRules, nextOverrides)
            }
            rules = nextRules
            overrides = nextOverrides
            showStatus("已保存，下次解析 / 生成生效", ok = true)
        }
    }

    private fun resetCurrent() {
        if (!loaded) return
        if (current == Item.RULES) {
            fillRules(JdRules.DEFAULT)
            showStatus("已恢复默认规则，记得点保存", ok = true)
            return
        }
        val name = current.template ?: return
        val text = PromptTemplates.defaultRaw(name)
        drafts[current] = text
        binding.tplEditor.setText(text)
        binding.tplEditor.setSelection(0)
        showStatus("已恢复本项默认，记得点保存", ok = true)
    }

    private fun check() {
        if (current == Item.RULES) {
            val r = collectRules() ?: return
            toast("规则可用：${r.cities.size} 个城市 · ${r.skillWords.size} 个技能词 · ${r.dutyKeys.size} 个职责词")
            return
        }
        val text = binding.tplEditor.text.toString()
        val syntax = TemplateEngine { PromptTemplates.raw(it) }.validate(text)
        if (syntax != null) {
            showStatus("模板语法有问题：$syntax", ok = false)
            return
        }
        val found = Regex("""\{\{\s*([a-zA-Z_0-9.]+)\s*\}\}""")
            .findAll(text).map { it.groupValues[1] }.toSet()
        val missing = current.required.filter { it !in found }
        if (missing.isNotEmpty()) {
            showStatus("缺少占位符：${missing.joinToString("、") { "{{$it}}" }}（运行时不会自动填入）", ok = false)
        } else {
            showStatus("模板语法和占位符都没问题", ok = true)
        }
    }

    private fun export() {
        if (!loaded) return
        if (current.template != null) drafts[current] = binding.tplEditor.text.toString()
        val nextRules = collectRules() ?: return
        val nextOverrides = collectOverrides()
        lifecycleScope.launch {
            val file = withContext(Dispatchers.IO) {
                TemplateStore.exportFile(this@SettingsTemplatesActivity, nextRules, nextOverrides)
            }
            showStatus("已导出 ${file.name}", ok = true)
            runCatching {
                val uri = FileProvider.getUriForFile(this@SettingsTemplatesActivity, "$packageName.fileprovider", file)
                startActivity(
                    Intent.createChooser(
                        Intent(Intent.ACTION_SEND).apply {
                            type = "application/json"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        },
                        "导出模板配置",
                    ),
                )
            }.onFailure { toast("没有能分享的应用，文件在 ${file.absolutePath}") }
        }
    }

    private fun showStatus(message: String, ok: Boolean) {
        binding.statusBanner.isVisible = true
        binding.statusBanner.text = message
        binding.statusBanner.setTextColor(
            ContextCompat.getColor(this, if (ok) R.color.qq_success else R.color.qq_danger),
        )
    }

    private fun toast(message: String) =
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}
