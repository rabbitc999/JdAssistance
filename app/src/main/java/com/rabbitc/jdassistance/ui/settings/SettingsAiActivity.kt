package com.rabbitc.jdassistance.ui.settings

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
import com.rabbitc.jdassistance.data.db.AiProviderEntity
import com.rabbitc.jdassistance.databinding.ActivitySettingsAiBinding
import com.rabbitc.jdassistance.databinding.ItemProviderBinding
import com.rabbitc.jdassistance.ui.base.BaseActivity
import com.rabbitc.jdassistance.ui.base.vmFactory
import kotlinx.coroutines.launch

/** AI 服务：预设芯片只负责填表，保存后立即测连通；列表项布局在 item_provider.xml。 */
class SettingsAiActivity : BaseActivity() {
    private lateinit var binding: ActivitySettingsAiBinding
    private val vm: SettingsViewModel by viewModels { vmFactory { SettingsViewModel(application) } }
    private val adapter = ProviderAdapter(
        onTest = { vm.checkProvider(it.id) },
        onDefault = { vm.setDefaultProvider(it.id) },
        onDelete = { vm.deleteProvider(it.id) },
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsAiBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnBack.setOnClickListener { finish() }

        binding.providerList.layoutManager = LinearLayoutManager(this)
        binding.providerList.adapter = adapter

        binding.presetDeepSeek.setOnClickListener { fillPreset(0) }
        binding.presetOpenAi.setOnClickListener { fillPreset(1) }
        binding.presetGlm.setOnClickListener { fillPreset(2) }
        binding.presetQwen.setOnClickListener { fillPreset(3) }
        binding.presetMoonshot.setOnClickListener { fillPreset(4) }

        binding.btnSaveProvider.setOnClickListener {
            vm.saveProvider(
                name = binding.fName.text?.toString()?.trim().orEmpty().ifBlank { "未命名服务" },
                baseUrl = binding.fBaseUrl.text?.toString()?.trim().orEmpty(),
                model = binding.fModel.text?.toString()?.trim().orEmpty(),
                key = binding.fKey.text?.toString().orEmpty(),
                contextWindow = binding.fContextWindow.text?.toString()?.toIntOrNull() ?: 0,
            )
            binding.fKey.setText("")
        }

        observe()
    }

    private fun fillPreset(index: Int) {
        val preset = ProviderPresets.getOrNull(index) ?: return
        binding.fName.setText(preset.name)
        binding.fBaseUrl.setText(preset.baseUrl)
        binding.fModel.setText(preset.model)
        binding.fKey.requestFocus()
    }

    private fun observe() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { vm.providers.collect { list ->
                    binding.providerEmpty.isVisible = list.isEmpty()
                    adapter.submit(list)
                } }
                launch { vm.status.collect { s ->
                    binding.statusBanner.isVisible = s.isNotBlank()
                    binding.statusBanner.text = s
                } }
            }
        }
    }
}

private class ProviderAdapter(
    private val onTest: (AiProviderEntity) -> Unit,
    private val onDefault: (AiProviderEntity) -> Unit,
    private val onDelete: (AiProviderEntity) -> Unit,
) : RecyclerView.Adapter<ProviderAdapter.VH>() {

    private val items = mutableListOf<AiProviderEntity>()

    fun submit(list: List<AiProviderEntity>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val item = ItemProviderBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(item)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.binding.providerName.text = item.name
        holder.binding.providerMeta.text = "${item.model} · ${item.baseUrl}"
        holder.binding.providerDefault.isVisible = item.isDefault
        holder.binding.btnTest.setOnClickListener { onTest(item) }
        holder.binding.btnMakeDefault.isVisible = !item.isDefault
        holder.binding.btnMakeDefault.setOnClickListener { onDefault(item) }
        holder.binding.btnDelete.isVisible = items.size > 1
        holder.binding.btnDelete.setOnClickListener { onDelete(item) }
    }

    class VH(val binding: ItemProviderBinding) : RecyclerView.ViewHolder(binding.root)
}
