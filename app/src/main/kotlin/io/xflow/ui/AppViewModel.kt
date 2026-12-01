package io.xflow.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.xflow.AppContainer
import io.xflow.data.Item
import io.xflow.data.meta.MetadataWorker
import io.xflow.data.sync.SyncEngine
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.temporal.ChronoUnit

data class ListFilter(
    val query: String = "",
    val collection: String? = null,
    val tag: String? = null,
)

/** [aged]：超过安全期（默认 30 天）的墓碑；[total]：全部已推送的墓碑。 */
data class Purgeable(val total: Int = 0, val aged: Int = 0)

class AppViewModel(private val container: AppContainer) : ViewModel() {

    private val _items = MutableStateFlow<List<Item>>(emptyList())
    val items = _items.asStateFlow()

    private val _collections = MutableStateFlow<List<Pair<String, Int>>>(emptyList())
    val collections = _collections.asStateFlow()

    private val _tags = MutableStateFlow<List<Pair<String, Int>>>(emptyList())
    val tags = _tags.asStateFlow()

    private val _filter = MutableStateFlow(ListFilter())
    val filter = _filter.asStateFlow()

    private val _syncing = MutableStateFlow(false)
    val syncing = _syncing.asStateFlow()

    private val _status = MutableStateFlow<String?>(null)
    val status = _status.asStateFlow()

    val settings get() = container.settings

    private var pushJob: Job? = null

    init {
        // 搜索/筛选输入防抖
        viewModelScope.launch {
            _filter.collectLatest { f ->
                delay(120)
                reload(f)
            }
        }
        viewModelScope.launch { syncNow(announce = false) }
    }

    fun setQuery(q: String) = _filter.update { it.copy(query = q) }

    fun setCollection(name: String?) = _filter.update {
        it.copy(collection = name, tag = null)
    }

    fun setTag(name: String?) = _filter.update {
        it.copy(tag = name, collection = null)
    }

    fun clearStatus() {
        _status.value = null
    }

    fun announce(message: String) {
        _status.value = message
    }

    fun refresh() {
        viewModelScope.launch { reload(_filter.value) }
    }

    suspend fun load(id: String): Item? = container.store.get(id)

    private suspend fun reload(f: ListFilter = _filter.value) {
        _items.value = container.store.query(f.query, f.collection, f.tag)
        _collections.value = container.store.collections()
        _tags.value = container.store.tags()
    }

    // ------------------------------------------------------------ 同步

    fun syncNow(announce: Boolean = true) {
        if (_syncing.value) return
        viewModelScope.launch {
            _syncing.value = true
            if (announce) _status.value = "同步中…"
            val outcome = container.engine.sync()
            _syncing.value = false
            if (announce) {
                _status.value = when (outcome) {
                    is SyncEngine.Outcome.UpToDate -> "已是最新，无需同步"
                    is SyncEngine.Outcome.Synced ->
                        "同步完成：拉取 ${outcome.pulled} 条，推送 ${outcome.pushed} 条"
                    is SyncEngine.Outcome.Failure -> "同步失败：${outcome.message}"
                }
            }
            reload()
        }
    }

    /**
     * 本地改动后延迟推送 —— ADR D5 要求批量提交，逐条提交会打满
     * "500 次内容创建/小时"的限额。
     */
    private fun schedulePush() {
        pushJob?.cancel()
        pushJob = viewModelScope.launch {
            delay(PUSH_DEBOUNCE_MS)
            if (container.settings.isConfigured) syncNow(announce = false)
        }
    }

    /** App 退到后台时立刻把攒着的改动推上去，不用等防抖。 */
    fun flushPendingPush() {
        if (pushJob?.isActive == true) {
            pushJob?.cancel()
            if (container.settings.isConfigured) syncNow(announce = false)
        }
    }

    // ------------------------------------------------------------ 本地编辑

    fun addUrl(url: String, title: String? = null) {
        viewModelScope.launch {
            val item = runCatching {
                Item.create(
                    url = url,
                    title = title,
                    source = "manual",
                    device = container.settings.device,
                )
            }.getOrElse { error ->
                _status.value = error.message ?: "无法识别的 URL"
                return@launch
            }
            val existing = container.store.get(item.id)
            if (existing != null && !existing.deleted) {
                _status.value = "已在收藏中：${existing.title ?: existing.host}"
                return@launch
            }
            container.store.upsert(item, dirty = true)
            container.store.enqueueMeta(listOf(item.id))
            MetadataWorker.enqueue(container.appContext)
            _status.value = "已收藏，正在抓取标题…"
            reload()
            schedulePush()
        }
    }

    /**
     * 给存量条目补元数据（例如分享进来时标题为空的那些）。
     * 轮询队列长度只是为了让列表在后台 worker 干完后自己刷新，
     * 不想为此引入 WorkManager 的 Flow API。
     */
    fun fillMissingMetadata() {
        viewModelScope.launch {
            val ids = container.store.idsMissingMeta()
            if (ids.isEmpty()) {
                _status.value = "没有需要补全的条目"
                return@launch
            }
            container.store.enqueueMeta(ids)
            MetadataWorker.enqueue(container.appContext)
            _status.value = "已排入 ${ids.size} 条，后台抓取中…"

            for (attempt in 0 until 30) {
                delay(2_000)
                if (container.store.pendingMeta(1).isEmpty()) break
            }
            reload()
        }
    }

    /** 可清理的墓碑条数：`aged` 是超过安全期的，`total` 是全部。 */
    suspend fun purgeable(): Purgeable = Purgeable(
        total = container.store.countTombstones(),
        aged = container.store.countDeletedOlderThan(cutoffIso(SyncEngine.DEFAULT_PURGE_DAYS)),
    )

    /** 从仓库里真正删掉已删除项（ADR D6 补充）。`days = 0` 表示不分年龄全部清理。 */
    fun purgeDeleted(days: Int = SyncEngine.DEFAULT_PURGE_DAYS) {
        viewModelScope.launch {
            _status.value = "清理中…"
            _status.value = when (val outcome = container.engine.purgeDeleted(days)) {
                is SyncEngine.Outcome.UpToDate -> "没有需要清理的已删除项"
                is SyncEngine.Outcome.Synced -> "已从仓库清理 ${outcome.pushed} 条已删除项"
                is SyncEngine.Outcome.Failure -> "清理失败：${outcome.message}"
            }
            reload()
        }
    }

    private fun cutoffIso(days: Int): String =
        Instant.now().minus(days.toLong(), ChronoUnit.DAYS).toString()

    fun save(
        item: Item,
        title: String?,
        excerpt: String?,
        tags: List<String>,
        collections: List<String>,
    ) {
        viewModelScope.launch {
            val edited = item.withEdits(
                title = title?.trim()?.takeIf { it.isNotEmpty() },
                excerpt = excerpt?.trim()?.takeIf { it.isNotEmpty() },
                tags = tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
                collections = collections.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
            )
            container.store.upsert(edited, dirty = true)
            reload()
            schedulePush()
        }
    }

    fun setDeleted(item: Item, deleted: Boolean) {
        viewModelScope.launch {
            container.store.upsert(item.withEdits(deleted = deleted), dirty = true)
            reload()
            schedulePush()
        }
    }

    fun addTagTo(items: List<Item>, tag: String) {
        val clean = tag.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            items.forEach { item ->
                if (clean !in item.tags) {
                    container.store.upsert(item.withEdits(tags = item.tags + clean), dirty = true)
                }
            }
            reload()
            schedulePush()
        }
    }

    fun setCollectionFor(items: List<Item>, name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            items.forEach { item ->
                if (clean !in item.collections) {
                    container.store.upsert(
                        item.withEdits(collections = item.collections + clean),
                        dirty = true,
                    )
                }
            }
            reload()
            schedulePush()
        }
    }

    fun deleteMany(items: List<Item>) {
        viewModelScope.launch {
            items.forEach { container.store.upsert(it.withEdits(deleted = true), dirty = true) }
            reload()
            schedulePush()
        }
    }

    // ------------------------------------------------------------ 设置

    fun saveSettings(owner: String, repo: String, branch: String, token: String?, device: String) {
        viewModelScope.launch {
            container.settings.owner = owner
            container.settings.repo = repo
            container.settings.branch = branch
            container.settings.device = device
            if (!token.isNullOrBlank()) container.settings.token = token
            _status.value = "已保存配置"
            syncNow()
        }
    }

    fun testConnection() {
        viewModelScope.launch {
            _status.value = "测试中…"
            _status.value = container.engine.testConnection() ?: "连通正常"
        }
    }

    fun clearToken() {
        container.settings.token = null
        _status.value = "已清除 PAT"
    }

    companion object {
        /** ADR D5：距最后一次本地改动 60s 才合并推送。 */
        private const val PUSH_DEBOUNCE_MS = 60_000L
    }
}
