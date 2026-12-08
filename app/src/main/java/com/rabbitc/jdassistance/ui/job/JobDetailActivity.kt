package com.rabbitc.jdassistance.ui.job

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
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
import com.rabbitc.jdassistance.app.ThemeStyle
import com.rabbitc.jdassistance.databinding.ActivityJobDetailBinding
import com.rabbitc.jdassistance.databinding.ItemChatBubbleBinding
import com.rabbitc.jdassistance.databinding.ItemScoreRowBinding
import com.rabbitc.jdassistance.domain.pipeline.ApplicationStateMachine
import com.rabbitc.jdassistance.domain.pipeline.PipelineEvent
import com.rabbitc.jdassistance.domain.pipeline.Stage
import com.rabbitc.jdassistance.domain.score.ScoreItem
import com.rabbitc.jdassistance.ui.base.BaseActivity
import com.rabbitc.jdassistance.ui.base.vmFactory
import com.rabbitc.jdassistance.ui.interview.InterviewActivity
import com.rabbitc.jdassistance.ui.resume.ResumeActivity
import kotlinx.coroutines.launch

/**
 * 岗位详情：界面全在 activity_job_detail.xml；
 * 评分明细与对话气泡分别用 RecyclerView + item XML 渲染。
 */
class JobDetailActivity : BaseActivity() {
    private lateinit var binding: ActivityJobDetailBinding
    private val jobId: Long by lazy { intent.getLongExtra("jobId", 0L) }
    private val vm: JobDetailViewModel by viewModels { vmFactory { JobDetailViewModel(application, jobId) } }

    private val scoreAdapter = ScoreAdapter()
    private val chatAdapter = ChatAdapter()

    private var buddy = false
    private var jdExpanded = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityJobDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.scoreBreakdown.layoutManager = LinearLayoutManager(this)
        binding.scoreBreakdown.adapter = scoreAdapter
        binding.chatList.layoutManager = LinearLayoutManager(this)
        binding.chatList.adapter = chatAdapter

        binding.btnBack.setOnClickListener { finish() }
        binding.btnResume.setOnClickListener {
            startActivity(Intent(this, ResumeActivity::class.java).putExtra("jobId", jobId))
        }
        binding.btnInterview.setOnClickListener {
            startActivity(Intent(this, InterviewActivity::class.java).putExtra("jobId", jobId))
        }
        binding.btnEstimateCommute.setOnClickListener {
            vm.estimateCommute(
                binding.commuteOrigin.text?.toString().orEmpty(),
                binding.commuteDestination.text?.toString().orEmpty(),
            )
        }
        binding.btnRescore.setOnClickListener { vm.rescore(binding.manualMinutes.text?.toString()?.toIntOrNull()) }
        binding.btnToggleJd.setOnClickListener {
            jdExpanded = !jdExpanded
            binding.btnToggleJd.text = if (jdExpanded) "收起" else "展开"
            renderJd()
        }
        binding.btnSend.setOnClickListener {
            val q = binding.questionInput.text?.toString().orEmpty()
            if (q.isBlank()) return@setOnClickListener
            vm.askCoach(q, buddy)
            binding.questionInput.setText("")
        }
        binding.btnClearChat.setOnClickListener {
            com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("清空当前对话？")
                .setMessage("会删除当前模式的聊天记录与上下文摘要，删除后无法恢复。另一种模式不受影响。")
                .setNegativeButton("取消", null)
                .setPositiveButton("清空") { _, _ -> vm.clearChat(buddy) }
                .show()
        }
        binding.chipCoach.setOnCheckedChangeListener { _, checked ->
            if (checked) {
                buddy = false
                binding.modeHint.text = "判断、解释、改写建议。"
            }
        }
        binding.chipBuddy.setOnCheckedChangeListener { _, checked ->
            if (checked) {
                buddy = true
                binding.modeHint.text = "克制陪伴，不替代情绪。"
            }
        }

        observe()
    }

    override fun onResume() {
        super.onResume()
        vm.reloadStage()
    }

    private fun observe() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { vm.job.collect { job ->
                    binding.titleText.text = job?.title?.takeIf { it.isNotBlank() } ?: "岗位详情"
                    binding.companyText.text = job?.company?.ifBlank { "公司待确认" } ?: "公司待确认"
                    binding.jobAvatar.text = job?.company?.take(1)?.ifBlank { "岗" } ?: "岗"
                    renderJd()
                } }
                launch { vm.stage.collect { stage ->
                    binding.stageChip.text = stage.label
                    binding.nextAction.text = "下一步：${ApplicationStateMachine.nextAction(stage)}"
                    renderAdvance(stage)
                } }
                launch { vm.score.collect { score ->
                    binding.scoreEmpty.isVisible = score == null
                    binding.scoreBody.isVisible = score != null
                    if (score != null) {
                        binding.scoreChip.text = "${score.total} / 100"
                        binding.scoreTotal.text = score.total.toString()
                        binding.scoreVersion.text = " / 100 · 口径 ${score.weightsVersion}"
                        binding.scoreProgress.progress = score.total.coerceIn(0, 100)
                        scoreAdapter.submit(vm.breakDown(score.breakdownJson))
                        val risks = vm.risks(score.risksJson)
                        binding.scoreRisks.isVisible = risks.isNotEmpty()
                        binding.scoreRisks.text = "风险：" + risks.joinToString("；")
                    }
                } }
                launch { vm.profile.collect { p ->
                    val home = p?.homeStation?.takeIf { it.isNotBlank() } ?: p?.homeAddress.orEmpty()
                    if (home.isNotBlank() && binding.commuteOrigin.text.isNullOrBlank()) {
                        binding.commuteOrigin.setText(home)
                    }
                } }
                launch { vm.commute.collect { c ->
                    binding.commuteEmpty.isVisible = c == null
                    binding.commuteBody.isVisible = c != null
                    if (c != null) {
                        binding.commuteMinutes.text = "${c.minutes} 分钟"
                        binding.commuteMeta.text = "换乘 ${c.transfers} 次 · 步行 ${c.walkKm} km" +
                            if (c.fare.isBlank()) "" else " · ${c.fare}"
                        binding.commuteRoute.text = c.routeSummary
                    }
                } }
                launch { vm.lastQuestion.collect { q -> renderChat(q, vm.answer.value) } }
                launch { vm.answer.collect { a -> renderChat(vm.lastQuestion.value, a) } }
                launch { vm.toolNote.collect {
                    binding.toolNote.isVisible = it.isNotBlank()
                    binding.toolNote.text = it
                } }
                launch { vm.busy.collect {
                    binding.btnSend.isEnabled = !it
                    binding.btnEstimateCommute.isEnabled = !it
                } }
                launch { vm.error.collect { e ->
                    val text = e ?: vm.notice.value
                    binding.errorBanner.isVisible = !text.isNullOrBlank()
                    binding.errorBanner.text = text.orEmpty()
                } }
                launch { vm.notice.collect {
                    val text = vm.error.value ?: it
                    binding.errorBanner.isVisible = !text.isNullOrBlank()
                    binding.errorBanner.text = text.orEmpty()
                } }
            }
        }
    }

    private fun renderJd() {
        val jd = vm.job.value?.jdText.orEmpty()
        binding.jdText.maxLines = if (jdExpanded) Int.MAX_VALUE else 3
        binding.jdText.text = if (jdExpanded || jd.length <= 120) jd else jd.take(120) + "…"
    }

    private fun renderChat(question: String, answer: String) {
        val empty = question.isBlank() && answer.isBlank()
        binding.chatEmpty.isVisible = empty
        binding.chatList.isVisible = !empty
        chatAdapter.submit(
            buildList {
                if (question.isNotBlank()) add(Bubble(question, true))
                if (answer.isNotBlank()) add(Bubble(answer, false))
            },
        )
    }

    private fun renderAdvance(stage: Stage) {
        val next = ApplicationStateMachine.next(stage, PipelineEvent.EVALUATE)
            ?: ApplicationStateMachine.next(stage, PipelineEvent.APPLY)
            ?: ApplicationStateMachine.next(stage, PipelineEvent.HR_CONTACT)
            ?: ApplicationStateMachine.next(stage, PipelineEvent.INTERVIEW)
        binding.btnAdvance.isVisible = next != null
        if (next == null) return
        val event = when (stage) {
            Stage.SAVED -> PipelineEvent.EVALUATE
            Stage.READY -> PipelineEvent.APPLY
            Stage.APPLIED -> PipelineEvent.HR_CONTACT
            Stage.HR -> PipelineEvent.INTERVIEW
            Stage.INTERVIEW -> PipelineEvent.OFFER
            else -> PipelineEvent.ARCHIVE
        }
        binding.btnAdvance.text = "推进到 ${next.label}"
        binding.btnAdvance.setOnClickListener { vm.advance(event) }
    }
}

private data class Bubble(val text: String, val user: Boolean)

private class ScoreAdapter : RecyclerView.Adapter<ScoreAdapter.VH>() {
    private val items = mutableListOf<ScoreItem>()

    fun submit(list: List<ScoreItem>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemScoreRowBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.binding.scoreName.text = item.name
        holder.binding.scoreValue.text = "${item.score}/${item.weight}"
        holder.binding.scoreReason.text = item.reason
    }

    class VH(val binding: ItemScoreRowBinding) : RecyclerView.ViewHolder(binding.root)
}

private class ChatAdapter : RecyclerView.Adapter<ChatAdapter.VH>() {
    private val items = mutableListOf<Bubble>()

    fun submit(list: List<Bubble>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemChatBubbleBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        val context = holder.itemView.context
        holder.binding.bubbleRow.gravity = if (item.user) Gravity.END else Gravity.START
        holder.binding.bubbleText.text = item.text
        holder.binding.bubbleText.setBackgroundResource(
            if (item.user) R.drawable.bg_bubble_user else R.drawable.bg_bubble_ai,
        )
        holder.binding.bubbleText.setTextColor(
            androidx.core.content.ContextCompat.getColor(
                context,
                if (item.user) R.color.white else R.color.qq_bubble_ai_text,
            ),
        )
    }

    class VH(val binding: ItemChatBubbleBinding) : RecyclerView.ViewHolder(binding.root)
}
