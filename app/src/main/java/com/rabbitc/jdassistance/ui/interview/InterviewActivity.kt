package com.rabbitc.jdassistance.ui.interview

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
import com.rabbitc.jdassistance.databinding.ActivityInterviewBinding
import com.rabbitc.jdassistance.databinding.ItemInterviewTurnBinding
import com.rabbitc.jdassistance.domain.interview.InterviewTurn
import com.rabbitc.jdassistance.ui.base.BaseActivity
import com.rabbitc.jdassistance.ui.base.vmFactory
import kotlinx.coroutines.launch

/** 模拟面试：界面在 activity_interview.xml，题目列表用 RecyclerView + item_interview_turn.xml。 */
class InterviewActivity : BaseActivity() {
    private lateinit var binding: ActivityInterviewBinding
    private val jobId: Long by lazy { intent.getLongExtra("jobId", 0L) }
    private val vm: InterviewViewModel by viewModels { vmFactory { InterviewViewModel(application, jobId) } }

    private val turnAdapter = TurnAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityInterviewBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.turnList.layoutManager = LinearLayoutManager(this)
        binding.turnList.adapter = turnAdapter

        binding.btnBack.setOnClickListener { finish() }
        binding.btnClearHistory.setOnClickListener {
            com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle("清空面试记录？")
                .setMessage("会删除该岗位的全部模拟面试记录与面试对话，删除后无法恢复。")
                .setNegativeButton("取消", null)
                .setPositiveButton("清空") { _, _ -> vm.clearHistory() }
                .show()
        }
        binding.btnStart.setOnClickListener { vm.start() }
        binding.btnFinish.setOnClickListener { vm.finish() }
        binding.btnSubmit.setOnClickListener {
            val answer = binding.answerInput.text?.toString().orEmpty()
            vm.submit(answer)
            binding.answerInput.setText("")
        }

        observe()
    }

    private fun observe() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { vm.turns.collect { turns ->
                    binding.emptyState.isVisible = turns.isEmpty()
                    binding.turnList.isVisible = turns.isNotEmpty()
                    binding.answerBar.isVisible = turns.isNotEmpty()
                    binding.btnFinish.isVisible = turns.isNotEmpty()
                    binding.btnStart.text = if (turns.isEmpty()) "开始面试" else "重新出题"
                    turnAdapter.submit(turns)
                } }
                launch { vm.sessions.collect { s ->
                    binding.sessionInfo.isVisible = s.isNotEmpty()
                    binding.sessionInfo.text = "本机已保存 ${s.size} 次面试记录"
                    binding.btnClearHistory.isVisible = s.isNotEmpty()
                } }
                launch { vm.review.collect {
                    binding.reviewCard.isVisible = it.isNotBlank()
                    binding.reviewText.text = it
                } }
                launch { vm.busy.collect {
                    binding.btnStart.isEnabled = !it
                    binding.btnSubmit.isEnabled = !it
                    binding.btnFinish.isEnabled = !it
                } }
                launch { vm.error.collect {
                    binding.errorBanner.isVisible = it != null
                    binding.errorBanner.text = it.orEmpty()
                } }
            }
        }
    }
}

private class TurnAdapter : RecyclerView.Adapter<TurnAdapter.VH>() {
    private val items = mutableListOf<InterviewTurn>()

    fun submit(list: List<InterviewTurn>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemInterviewTurnBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val turn = items[position]
        holder.binding.turnIndex.text = "模拟题目"
        holder.binding.questionText.text = turn.question
        holder.binding.turnHint.isVisible = turn.hint.isNotBlank()
        holder.binding.turnHint.text = "答题要点：${turn.hint}"
        holder.binding.answerRow.isVisible = turn.answer.isNotBlank()
        holder.binding.answerText.text = turn.answer
    }

    class VH(val binding: ItemInterviewTurnBinding) : RecyclerView.ViewHolder(binding.root)
}
