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

/**
 * 一条 Snackbar 消息。带 [actionLabel] 时界面会多一个按钮（目前只有删除后的「撤销」）。
 *
 * 是 data class 所以会被 StateFlow 判等去重：同文案 + 同动作不会重复弹。
 * 也正因如此，「撤销」的闭包必须捕获各自的快照（不同批次的 lambda 不相等）。
 */
data class UiStatus(
    val text: String,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null,
)

/** 首页每页渲染多少条。够填满 7~8 屏，同时把"几百条"挡在组合之外。 */
internal const val HOME_PAGE_SIZE = 100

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

    /** 回收站内的书签墓碑；只由回收站页面订阅。 */
    private val _deletedItems = MutableStateFlow<List<Item>>(emptyList())
    val deletedItems = _deletedItems.asStateFlow()

    /** 回收站条数；首页那张「回收站」卡片显示用，不加载整行。 */
    private val _deletedCount = MutableStateFlow(0)
    val deletedCount = _deletedCount.asStateFlow()

    private var browseFolderId: String? = null

    private val _filter = MutableStateFlow(ListFilter())
    val filter = _filter.asStateFlow()

    internal val _syncing = MutableStateFlow(false)
    val syncing = _syncing.asStateFlow()

    internal val _status = MutableStateFlow<UiStatus?>(null)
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

    /** 上一次全量刷新时看到的库版本；用来让 ON_RESUME 在没人写过库时直接跳过。 */
    private var seenVersion: Long = -1L

    init {
        refreshGithubOwner()
        // 搜索/筛选输入防抖
        viewModelScope.launch {
            _filter.collectLatest { f ->
                delay(120)
                reloadItems(f)
            }
        }
        viewModelScope.launch { syncNow(announce = false) }
    }

    // ---- 首页的视图偏好 ----
    // 屏幕内容会被 AnimatedContent 整体销毁重建（它不做 SaveableStateProvider），
    // rememberSaveable 在返回时不恢复；这些状态必须住在 ViewModel 里才能跨页面存活。

    private val _homeSortMode = MutableStateFlow(HomeSortMode.NEWEST)
    internal val homeSortMode = _homeSortMode.asStateFlow()

    private val _homeLayoutMode = MutableStateFlow(HomeLayoutMode.LIST)
    internal val homeLayoutMode = _homeLayoutMode.asStateFlow()

    /** 首页分页渲染的可见条数。进详情再回来丢掉它，滚动位置会被餉回顶部。 */
    private val _homeVisibleCount = MutableStateFlow(HOME_PAGE_SIZE)
    val homeVisibleCount = _homeVisibleCount.asStateFlow()

    /**
     * 首页的滚动位置。
     *
     * 必须住在这里：`LazyColumn` 默认用内部的 `rememberLazyListState()`，而根导航的
     * `AnimatedContent` 在离开首页时直接销毁整棵子树（它没有 `SaveableStateProvider`），
     * 滚动位置会跟着一起没——表现就是「进详情再返回，回到列表顶部」。
     */
    internal val homeListState = androidx.compose.foundation.lazy.LazyListState()

    /** 换排序等于换了结果集，回第一页（与换筛选同理）。 */
    internal fun setHomeSortMode(mode: HomeSortMode) {
        if (_homeSortMode.value == mode) return
        _homeSortMode.value = mode
        resetHomePaging()
    }

    /** 结果集变了：分页回第一页，并（在能拿到布局时）滚回顶部。 */
    internal fun resetHomePaging() {
        _homeVisibleCount.value = HOME_PAGE_SIZE
        viewModelScope.launch {
            runCatching { homeListState.scrollToItem(0) }
        }
    }

    internal fun setHomeLayoutMode(mode: HomeLayoutMode) {
        _homeLayoutMode.value = mode
    }

    /** 「加载更多」；进详情再回来不能重置，否则滚动位置被餉回顶部。 */
    fun homeLoadMore() {
        _homeVisibleCount.value += HOME_PAGE_SIZE
    }

    fun setQuery(q: String) = _filter.update {
        resetHomePaging()   // 换了结果集，回第一页
        it.copy(query = q)
    }

    fun setCollection(name: String?) = _filter.update {
        resetHomePaging()
        it.copy(collection = name, tag = null)
    }

    fun setTag(name: String?) = _filter.update {
        resetHomePaging()
        it.copy(tag = name, collection = null)
    }

    fun clearStatus() {
        _status.value = null
    }

    fun announce(message: String) {
        _status.value = UiStatus(message)
    }

    /** 带动作的提示（例如「已移入回收站 · 撤销」）。 */
    fun announce(status: UiStatus) {
        _status.value = status
    }

    fun refresh() {
        viewModelScope.launch { refreshIfChanged() }
    }

    /**
     * 回到前台时用：库里上一次全量刷新之后没人写过（分享目标/同步/抓元数据都在
     * 同进程写同一个 Store）就什么都不做。旧写法是一次 ON_RESUME 就全量重查四遍。
     */
    internal suspend fun refreshIfChanged() {
        if (container.store.version == seenVersion) return
        reload()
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

    /**
     * 只重查列表。搜索词/筛选条件变化走这里 ——
     * collections() / tags() 是全表扫描 + 逐行 JSON 解析，跟筛选毫无关系，
     * 以前却每敲一个字符就重跑两遍。
     */
    internal suspend fun reloadItems(f: ListFilter = _filter.value) {
        // 列表用 queryForUi：不拉 raw 列，省掉每条十几 KB 的原始 JSON
        _items.value = container.store.queryForUi(f.query, f.collection, f.tag)
        reloadBrowsed()
    }

    /** 全量刷新：写库之后用，聚合（标签/收藏夹计数）和收藏夹列表一并重算。 */
    internal suspend fun reload(f: ListFilter = _filter.value) {
        seenVersion = container.store.version
        // 列表用 queryForUi：不拉 raw 列，省掉每条十几 KB 的原始 JSON
        _items.value = container.store.queryForUi(f.query, f.collection, f.tag)
        val (tags, collections) = container.store.facets()
        _tags.value = tags
        _collections.value = collections
        _folders.value = container.store.folders()
        _deletedCount.value = container.store.countDeleted()
        reloadBrowsed()
    }

    /** 收藏夹内页的书签；不在收藏夹页时保持空列表（相等赋值不会触发重组）。 */
    private suspend fun reloadBrowsed() {
        val id = browseFolderId
        if (id == null) {
            _browsedItems.value = emptyList()
            return
        }
        val path = _folders.value.firstOrNull { it.id == id }?.path
        _browsedItems.value = path?.let { container.store.queryForUi(collection = it) } ?: emptyList()
    }

    /** 回收站进入时轻量刷新，不影响首页筛选状态。 */
    internal suspend fun reloadDeletedItems() {
        _deletedItems.value = container.store.deletedForUi()
    }

    fun refreshTrash() {
        viewModelScope.launch { reloadDeletedItems() }
    }

    companion object {
        /** ADR D5：距最后一次本地改动 60s 才合并推送。 */
        internal const val PUSH_DEBOUNCE_MS = 60_000L
    }
}
