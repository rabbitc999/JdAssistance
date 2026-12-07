package com.rabbitc.jdassistance.ui.settings

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rabbitc.jdassistance.app.PaletteId
import com.rabbitc.jdassistance.app.ThemeStyle
import com.rabbitc.jdassistance.data.db.UserProfileEntity
import com.rabbitc.jdassistance.data.repo.AmapGeoClient
import com.rabbitc.jdassistance.data.repo.AmapKeyStore
import com.rabbitc.jdassistance.data.repo.AppRepository
import com.rabbitc.jdassistance.data.repo.CommuteSettings
import com.rabbitc.jdassistance.data.repo.CommuteSettingsStore
import com.rabbitc.jdassistance.data.repo.MetroDataSource
import com.rabbitc.jdassistance.domain.commute.MetroPlaces
import com.rabbitc.jdassistance.domain.commute.MetroRouter
import com.rabbitc.jdassistance.domain.score.ScoreWeights
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

data class ProviderPreset(val name: String, val baseUrl: String, val model: String)

val ProviderPresets = listOf(
    ProviderPreset("DeepSeek", "https://api.deepseek.com", "deepseek-chat"),
    ProviderPreset("OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"),
    ProviderPreset("智谱 GLM", "https://open.bigmodel.cn/api/paas/v4", "glm-4-flash"),
    ProviderPreset("通义 Qwen", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-plus"),
    ProviderPreset("Moonshot", "https://api.moonshot.cn/v1", "moonshot-v1-8k"),
)

class SettingsViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = AppRepository.get(app)
    val profile = repo.profile
    val providers = repo.providers

    private val _status = MutableStateFlow("")
    val status: StateFlow<String> = _status
    private val _weights = MutableStateFlow(ScoreWeights())
    val weights: StateFlow<ScoreWeights> = _weights
    private val _palette = MutableStateFlow(ThemeStyle.current(app))
    val palette: StateFlow<PaletteId> = _palette

    private val keyStore = AmapKeyStore(getApplication<Application>())
    private val geo = AmapGeoClient()
    private val metro = MetroDataSource(getApplication<Application>())

    private val _amapKey = MutableStateFlow("")
    val amapKey: StateFlow<String> = _amapKey
    private val _commute = MutableStateFlow(CommuteSettings())
    val commute: StateFlow<CommuteSettings> = _commute

    init {
        viewModelScope.launch { _weights.value = repo.weights() }
        _amapKey.value = keyStore.read()
        _commute.value = CommuteSettingsStore.load(getApplication())
    }

    fun saveAmapKey(key: String) {
        keyStore.save(key)
        _amapKey.value = key.trim()
        _status.value = if (key.isBlank()) "高德 Key 已清空，将走手填兜底" else "高德 Key 已加密保存"
    }

    fun saveCommute(settings: CommuteSettings, homeStation: String) {
        viewModelScope.launch {
            CommuteSettingsStore.save(getApplication(), settings)
            val profile = repo.profile.first() ?: UserProfileEntity()
            repo.saveProfile(profile.copy(homeStation = homeStation))
            _commute.value = settings
            _status.value = "住处通勤设置已保存"
        }
    }

    /**
     * 用高德把详细地址解析成最近站 + 步行距离。
     * 无 Key、无网络、无线网、找不到站，任何一步失败都只给可读提示，交给用户手填兜底。
     */
    fun resolveHome(address: String, city: String) {
        viewModelScope.launch {
            if (address.isBlank()) {
                _status.value = "先填住处详细地址"
                return@launch
            }
            val key = keyStore.read()
            if (key.isBlank()) {
                _status.value = "未配置高德 Key，请直接手填最近站和步行距离"
                return@launch
            }
            _status.value = "正在解析住址…"
            val point = withContext(Dispatchers.IO) { geo.resolve(address, city, key) }
            if (point == null) {
                _status.value = "地址解析失败，请手填最近站和步行距离"
                return@launch
            }
            val network = withContext(Dispatchers.IO) { metro.find(city) }
            if (network == null) {
                _status.value = "$city 暂无离线线网，请手填最近站和步行距离"
                return@launch
            }
            val hit = MetroPlaces.nearestStation(network, point.lon, point.lat)
            if (hit == null) {
                _status.value = "没找到最近地铁站，请手填"
                return@launch
            }
            val meters = (hit.distanceMeters * MetroRouter.WALK_DETOUR / 10).roundToInt() * 10
            saveCommute(
                CommuteSettings(
                    homeStation = hit.station, homeWalkMeters = meters,
                    lon = point.lon, lat = point.lat,
                ),
                hit.station,
            )
        }
    }

    fun saveProfile(p: UserProfileEntity) {
        viewModelScope.launch { repo.saveProfile(p) }
    }

    fun saveWeights(w: ScoreWeights) {
        viewModelScope.launch {
            runCatching { repo.saveWeights(w) }
                .onSuccess { _weights.value = w; _status.value = "评分权重已保存（${w.version}）" }
                .onFailure { _status.value = it.message ?: "权重保存失败" }
        }
    }

    fun savePalette(context: Context, id: PaletteId) {
        ThemeStyle.set(context, id)
        _palette.value = id
        _status.value = "配色已切换为${id.label}"
    }

    fun saveProvider(name: String, baseUrl: String, model: String, key: String, contextWindow: Int) {
        viewModelScope.launch {
            val id = repo.saveProvider(name, baseUrl, model, key, contextWindow)
            _status.value = repo.checkProvider(id).fold(
                onSuccess = { "保存并连通：$it" },
                onFailure = { "已保存，但连通失败：${it.message}" },
            )
        }
    }

    fun checkProvider(id: Long) {
        viewModelScope.launch {
            _status.value = repo.checkProvider(id).fold(
                onSuccess = { "测试连接成功：$it" },
                onFailure = { "测试连接失败：${it.message}" },
            )
        }
    }

    fun setDefaultProvider(id: Long) {
        viewModelScope.launch {
            repo.setDefaultProvider(id)
            _status.value = "已设为默认服务"
        }
    }

    fun deleteProvider(id: Long) {
        viewModelScope.launch {
            repo.deleteProvider(id)
            _status.value = "服务已删除"
        }
    }

    fun exportBackup(context: Context) {
        viewModelScope.launch {
            repo.exportBackup().fold(
                onSuccess = { text ->
                    val dir = java.io.File(context.filesDir, "backup").apply { mkdirs() }
                    val file = java.io.File(dir, "jdassistance-backup.json")
                    file.writeText(text, Charsets.UTF_8)
                    val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                    context.startActivity(Intent(Intent.ACTION_SEND).apply {
                        type = "application/json"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    })
                    _status.value = "备份已导出（不含 API Key）"
                },
                onFailure = { _status.value = it.message ?: "导出失败" },
            )
        }
    }

    fun importBackup(context: Context, uri: Uri) {
        viewModelScope.launch {
            val text = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            }.getOrNull()
            if (text == null) {
                _status.value = "读取备份文件失败"
                return@launch
            }
            repo.importBackup(text).fold(
                onSuccess = { _status.value = "备份已导入；请重新配置 AI 服务" },
                onFailure = { _status.value = it.message ?: "导入失败" },
            )
        }
    }
}
