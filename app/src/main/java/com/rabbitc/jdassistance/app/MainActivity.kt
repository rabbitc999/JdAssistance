package com.rabbitc.jdassistance.app

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.activity.viewModels
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.rabbitc.jdassistance.R
import com.rabbitc.jdassistance.app.vm.HomeViewModel
import com.rabbitc.jdassistance.data.db.ApplicationEntity
import com.rabbitc.jdassistance.data.db.JobPostingEntity
import com.rabbitc.jdassistance.databinding.ActivityMainBinding
import com.rabbitc.jdassistance.databinding.ItemJobCardBinding
import com.rabbitc.jdassistance.databinding.ItemTodoBinding
import com.rabbitc.jdassistance.domain.pipeline.ApplicationStateMachine
import com.rabbitc.jdassistance.domain.pipeline.Stage
import com.rabbitc.jdassistance.ui.base.BaseActivity
import com.rabbitc.jdassistance.ui.job.JobDetailActivity
import com.rabbitc.jdassistance.ui.job.JobImportActivity
import com.rabbitc.jdassistance.ui.resume.ResumeStructureActivity
import com.rabbitc.jdassistance.ui.settings.SettingsActivity
import kotlinx.coroutines.launch

/**
 * 首页：只做数据绑定与跳转。
 * 界面结构（标题栏、搜索入口、卡片、统计瓷片、空状态）全部在 activity_main.xml，
 * 两个列表用 RecyclerView + item XML，代码里不 new 任何 View。
 */
class MainActivity : BaseActivity() {
    private lateinit var binding: ActivityMainBinding
    private val vm: HomeViewModel by viewModels()

    private val todoAdapter = TodoAdapter()
    private val jobAdapter = JobAdapter(
        onClick = { jobId ->
            startActivity(Intent(this, JobDetailActivity::class.java).putExtra("jobId", jobId))
        },
        onDelete = { jobId, title -> confirmDelete(jobId, title) },
    )

    private var sharedText = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        sharedText = intent?.takeIf { it.action == Intent.ACTION_SEND }
            ?.getStringExtra(Intent.EXTRA_TEXT).orEmpty()

        binding.todoList.layoutManager = LinearLayoutManager(this)
        binding.todoList.adapter = todoAdapter
        binding.jobList.layoutManager = LinearLayoutManager(this)
        binding.jobList.adapter = jobAdapter

        binding.btnResume.setOnClickListener { open(ResumeStructureActivity::class.java) }
        binding.btnSettings.setOnClickListener { open(SettingsActivity::class.java) }
        binding.btnAdd.setOnClickListener { openImport() }
        binding.btnImportMain.setOnClickListener { openImport() }
        binding.btnOnboardingSettings.setOnClickListener { open(SettingsActivity::class.java) }
        binding.btnEmptyImport.setOnClickListener { openImport() }
        binding.searchEntry.setOnClickListener { openImport() }

        observe()
    }

    override fun onResume() {
        super.onResume()
        vm.refreshWeekly()
        if (sharedText.isNotBlank()) {
            val text = sharedText
            sharedText = ""
            openImport(text)
        }
    }

    private fun observe() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    vm.jobs.collect { render(vm.jobs.value, vm.applications.value, vm.profile.value?.onboarded != true) }
                }
                launch {
                    vm.applications.collect { render(vm.jobs.value, it, vm.profile.value?.onboarded != true) }
                }
                launch {
                    vm.profile.collect { p ->
                        binding.onboardingCard.isVisible = p?.onboarded != true
                        render(vm.jobs.value, vm.applications.value, p?.onboarded != true)
                    }
                }
                launch {
                    vm.todayTokens.collect { binding.tokenUsage.text = "近 24 小时 AI 估算用量：$it tokens" }
                }
                launch {
                    vm.weekly.collect { w ->
                        binding.weekCard.isVisible = w != null
                        if (w != null) {
                            binding.weekTotal.text = "共 ${w.total} 个岗位"
                            binding.statImported.text = w.imported.toString()
                            binding.statPrepared.text = w.prepared.toString()
                            binding.statApplied.text = w.applied.toString()
                            binding.statInterviews.text = w.interviews.toString()
                            binding.statOffers.text = w.offers.toString()
                        }
                    }
                }
            }
        }
    }

    private fun render(jobs: List<JobPostingEntity>, apps: List<ApplicationEntity>, onboarding: Boolean) {
        val todo = apps.filter { it.stage != Stage.ARCHIVED.name && it.stage != Stage.OFFER.name }
        binding.todoCount.text = "${todo.size} 项待办"
        binding.todoEmpty.isVisible = todo.isEmpty()
        binding.todoList.isVisible = todo.isNotEmpty()
        todoAdapter.submit(todo.take(3).map { app ->
            TodoRow(
                title = jobs.firstOrNull { it.id == app.jobId }?.title.orEmpty().ifBlank { "岗位 #${app.jobId}" },
                action = ApplicationStateMachine.nextAction(Stage.from(app.stage)),
            )
        })

        binding.emptyState.isVisible = jobs.isEmpty()
        jobAdapter.submit(jobs.map { job ->
            val app = apps.firstOrNull { it.jobId == job.id }
            JobRow(
                id = job.id,
                title = job.title.ifBlank { "未命名岗位" },
                company = job.company.ifBlank { "公司待确认" },
                nextAction = app?.nextAction.orEmpty(),
                stage = Stage.from(app?.stage.orEmpty()).label,
            )
        })
    }

    /** 删除不可撤销，必须先确认；确认文案明确列出会一起删掉的数据。 */
    private fun confirmDelete(jobId: Long, title: String) {
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.delete_job_confirm_title))
            .setMessage(
                "「${title}」\n\n" + getString(R.string.delete_job_confirm_message),
            )
            .setNegativeButton(R.string.delete_job_cancel, null)
            .setPositiveButton(R.string.delete_job_confirm) { _, _ -> vm.delete(jobId) }
            .show()
    }

    private fun openImport(text: String? = null) {
        val intent = Intent(this, JobImportActivity::class.java)
        if (!text.isNullOrBlank()) intent.putExtra("initialText", text)
        startActivity(intent)
    }

    private fun open(clazz: Class<*>) = startActivity(Intent(this, clazz))
}

private data class TodoRow(val title: String, val action: String)

private data class JobRow(
    val id: Long,
    val title: String,
    val company: String,
    val nextAction: String,
    val stage: String,
)

private class TodoAdapter : RecyclerView.Adapter<TodoAdapter.VH>() {
    private val items = mutableListOf<TodoRow>()

    fun submit(list: List<TodoRow>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemTodoBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val row = items[position]
        holder.binding.todoIndex.text = "${position + 1}"
        holder.binding.todoTitle.text = row.title
        holder.binding.todoAction.text = row.action
    }

    class VH(val binding: ItemTodoBinding) : RecyclerView.ViewHolder(binding.root)
}

private class JobAdapter(
    private val onClick: (Long) -> Unit,
    private val onDelete: (Long, String) -> Unit,
) : RecyclerView.Adapter<JobAdapter.VH>() {
    private val items = mutableListOf<JobRow>()

    fun submit(list: List<JobRow>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemJobCardBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val row = items[position]
        holder.binding.jobAvatar.text = row.company.take(1).ifBlank { "岗" }
        holder.binding.jobTitle.text = row.title
        holder.binding.jobCompany.text = row.company
        holder.binding.jobNextAction.isVisible = row.nextAction.isNotBlank()
        holder.binding.jobNextAction.text = row.nextAction
        holder.binding.jobStage.text = row.stage
        holder.binding.jobCard.setOnClickListener { onClick(row.id) }
        holder.binding.jobDelete.setOnClickListener { onDelete(row.id, row.title) }
    }

    class VH(val binding: ItemJobCardBinding) : RecyclerView.ViewHolder(binding.root)
}
