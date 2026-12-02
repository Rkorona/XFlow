package io.xflow.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.xflow.AppContainer
import io.xflow.data.Folder
import io.xflow.data.Item
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// 视图模型的状态与筛选入口；具体命令按职责分在同包文件里。

class AppViewModel(internal val container: AppContainer) : ViewModel() {

    private val _items = MutableStateFlow<List<Item>>(emptyList())
    val items = _items.asStateFlow()

    private val _collections = MutableStateFlow<List<Pair<String, Int>>>(emptyList())
    val collections = _collections.asStateFlow()

    private val _tags = MutableStateFlow<List<Pair<String, Int>>>(emptyList())
    val tags = _tags.asStateFlow()

    /** 活着的收藏夹（非删非墓碑）。 */
    private val _folders = MutableStateFlow<List<Folder>>(emptyList())
    val folders = _folders.asStateFlow()

    /** 收藏夹页正在浏览的收藏夹里的书签。 */
    private val _browsedItems = MutableStateFlow<List<Item>>(emptyList())
    val browsedItems = _browsedItems.asStateFlow()

    private var browseFolderId: String? = null

    private val _filter = MutableStateFlow(ListFilter())
    val filter = _filter.asStateFlow()

    internal val _syncing = MutableStateFlow(false)
    val syncing = _syncing.asStateFlow()

    internal val _status = MutableStateFlow<String?>(null)
    val status = _status.asStateFlow()

    val settings get() = container.settings

    /** 已配置同步时的仓库 owner，首页右上角用它加载 GitHub 头像；未配置为 null。 */
    private val _githubOwner = MutableStateFlow<String?>(null)
    val githubOwner = _githubOwner.asStateFlow()

    /** 配置变了就重算头像归属（没配置时首页显示占位人像）。 */
    internal fun refreshGithubOwner() {
        val s = container.settings
        _githubOwner.value = if (s.isConfigured) s.owner.takeIf { it.isNotBlank() } else null
    }

    internal var pushJob: Job? = null

    init {
        refreshGithubOwner()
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

    /** 收藏夹页切换到某个收藏夹（id）；传 null 表示离开该页。 */
    fun browseFolder(id: String?) {
        browseFolderId = id
        viewModelScope.launch { reload() }
    }

    /** 父收藏夹 id；父级不存在（如刚被另一台设备删掉）时返回 null。 */
    fun parentOf(folderId: String): String? {
        val folders = _folders.value
        val parent = folders.firstOrNull { it.id == folderId }?.parentId ?: return null
        return parent.takeIf { pid -> folders.any { it.id == pid } }
    }

    suspend fun load(id: String): Item? = container.store.get(id)

    internal suspend fun reload(f: ListFilter = _filter.value) {
        _items.value = container.store.query(f.query, f.collection, f.tag)
        _collections.value = container.store.collections()
        _tags.value = container.store.tags()
        val folderList = container.store.folders()
        _folders.value = folderList
        _browsedItems.value = browseFolderId
            ?.let { id -> folderList.firstOrNull { it.id == id }?.path }
            ?.let { path -> container.store.query(collection = path) }
            ?: emptyList()
    }

    companion object {
        /** ADR D5：距最后一次本地改动 60s 才合并推送。 */
        internal const val PUSH_DEBOUNCE_MS = 60_000L
    }
}
