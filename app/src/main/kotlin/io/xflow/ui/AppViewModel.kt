package io.xflow.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.xflow.AppContainer
import io.xflow.data.Folder
import io.xflow.data.Item
import io.xflow.data.SyncRecord
import io.xflow.data.deriveFolders
import io.xflow.ui.theme.AppTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray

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

    /** 「未分类」条数：收藏夹根页顶部那个伪收藏夹显示用。 */
    private val _unfiledCount = MutableStateFlow(0)
    val unfiledCount = _unfiledCount.asStateFlow()

    /** 坏链管理页专用的全量列表（不受首页搜索/筛选影响）。 */
    private val _linkItems = MutableStateFlow<List<Item>>(emptyList())
    val linkItems = _linkItems.asStateFlow()

    /** 回收站内的书签墓碑；只由回收站页面订阅。 */
    private val _deletedItems = MutableStateFlow<List<Item>>(emptyList())
    val deletedItems = _deletedItems.asStateFlow()

    /** 回收站条数；首页那张「回收站」卡片显示用，不加载整行。 */
    private val _deletedCount = MutableStateFlow(0)
    val deletedCount = _deletedCount.asStateFlow()

    /** 待推送的本地改动数（条目 + 收藏夹）。首页 sync chip 用。 */
    internal val _pendingChanges = MutableStateFlow(0)
    val pendingChanges = _pendingChanges.asStateFlow()

    /** 最近一次同步尝试（成功或失败）。首页/设置页用来说明"上次到底怎么了"。 */
    internal val _lastSync = MutableStateFlow<SyncRecord?>(null)
    val lastSync = _lastSync.asStateFlow()

    /** 最近搜索（本地 kv，不上传、不进 git）。 */
    private val _recentSearches = MutableStateFlow<List<String>>(emptyList())
    val recentSearches = _recentSearches.asStateFlow()

    internal val _linkChecking = MutableStateFlow(false)
    val linkChecking = _linkChecking.asStateFlow()
    internal val _linkCheckProgress = MutableStateFlow<LinkCheckProgress?>(null)
    internal val linkCheckProgress = _linkCheckProgress.asStateFlow()
    internal var linkCheckJob: kotlinx.coroutines.Job? = null

    private var browseFolderId: String? = null

    /** 收藏夹内页的本地搜索/排序/布局。放 ViewModel 才能从详情页返回时不丢（AnimatedContent 会重建页面）。 */
    private val _folderQuery = MutableStateFlow("")
    val folderQuery = _folderQuery.asStateFlow()
    private val _folderSort = MutableStateFlow(HomeSortMode.NEWEST)
    internal val folderSort = _folderSort.asStateFlow()
    private val _folderLayoutMode = MutableStateFlow(HomeLayoutMode.LIST)
    internal val folderLayoutMode = _folderLayoutMode.asStateFlow()

    /** 未筛选的总条数：搜索时概览/快速访问仍显示真实总量。 */
    private val _totalCount = MutableStateFlow(0)
    val totalCount = _totalCount.asStateFlow()

    private val _filter = MutableStateFlow(ListFilter())
    val filter = _filter.asStateFlow()

    internal val _syncing = MutableStateFlow(false)
    val syncing = _syncing.asStateFlow()

    internal val _status = MutableStateFlow<UiStatus?>(null)
    val status = _status.asStateFlow()

    val settings get() = container.settings

    /** 当前主题：设置页改 `appThemeId` 后映射成枚举，全 App 共用这一份 StateFlow。 */
    val appTheme: StateFlow<AppTheme> = settings.appThemeIdFlow
        .map(AppTheme::fromId)
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppTheme.fromId(settings.appThemeId))

    /** 已配置同步时的仓库 owner，首页右上角用它加载 GitHub 头像；未配置为 null。 */
    private val _githubOwner = MutableStateFlow<String?>(null)
    val githubOwner = _githubOwner.asStateFlow()

    /** 配置变了就重算头像归属（没配置时首页显示占位人像）。 */
    internal fun refreshGithubOwner() {
        val s = container.settings
        _githubOwner.value = if (s.isConfigured) s.owner.takeIf { it.isNotBlank() } else null
    }

    internal var pushJob: Job? = null

    /** 同步进行中收到的再次同步请求：本轮结束后补跑一次（防抖推送不能丢）。 */
    internal var syncRerunRequested: Boolean = false
    internal var syncRerunAnnounce: Boolean = false

    /** 上一次全量刷新时看到的库版本；用来让 ON_RESUME 在没人写过库时直接跳过。 */
    private var seenVersion: Long = -1L

    init {
        refreshGithubOwner()
        _lastSync.value = container.settings.lastSyncRecord
        viewModelScope.launch { loadRecentSearches() }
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

    /** 换排序只重置分页条数，保持当前滚动位置不跳回全页顶部。 */
    internal fun setHomeSortMode(mode: HomeSortMode) {
        if (_homeSortMode.value == mode) return
        _homeSortMode.value = mode
        resetHomePaging(scrollToTop = false)
    }

    /** 结果集变了：分页回第一页，按需滚回顶部。 */
    internal fun resetHomePaging(scrollToTop: Boolean = true) {
        _homeVisibleCount.value = HOME_PAGE_SIZE
        if (scrollToTop) {
            viewModelScope.launch {
                runCatching { homeListState.scrollToItem(0) }
            }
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
        val parsed = SearchQuery.parse(q)
        // 操作符优先于旧 chip：输入 #tag / folder: 后清掉显式筛选，避免两者打架。
        it.copy(
            query = q,
            tag = if (parsed.tag != null) null else it.tag,
            collection = if (parsed.folder != null) null else it.collection,
        )
    }

    fun setCollection(name: String?) = _filter.update {
        resetHomePaging()
        // 标签 + 收藏夹可以叠加；以前这里顺手清掉另一个，用户没法组合筛选。
        it.copy(collection = name)
    }

    fun setTag(name: String?) = _filter.update {
        resetHomePaging()
        it.copy(tag = name)
    }

    /** 打开一条搜索结果时记录这次查询；只有长度 ≥2 才记，避免存下每个按键。 */
    fun rememberSearch(raw: String) {
        val q = raw.trim()
        if (q.length < 2) return
        val next = (listOf(q) + _recentSearches.value).distinct().take(MAX_RECENT_SEARCHES)
        if (next == _recentSearches.value) return
        _recentSearches.value = next
        viewModelScope.launch {
            container.store.setKv(KEY_RECENT_SEARCHES, JSONArray(next).toString())
        }
    }

    fun clearRecentSearches() {
        _recentSearches.value = emptyList()
        viewModelScope.launch { container.store.setKv(KEY_RECENT_SEARCHES, null) }
    }

    private suspend fun loadRecentSearches() {
        val raw = container.store.kv(KEY_RECENT_SEARCHES) ?: return
        val list = runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { arr.optString(it).takeIf(String::isNotBlank) }
        }.getOrNull() ?: return
        _recentSearches.value = list.take(MAX_RECENT_SEARCHES)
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
        if (browseFolderId != id) _folderQuery.value = ""
        browseFolderId = id
        viewModelScope.launch { reload() }
    }

    fun setFolderQuery(value: String) {
        _folderQuery.value = value
    }

    /**
     * 收藏夹根页的「未分类」伪收藏夹：回首页、按 `is:unfiled` 过滤。
     *
     * 不建真的收藏夹（也不写 `collections.json`）：「未分类」= `collections` 为空，
     * 一旦条目被移进收藏夹就自动离开这个视图，不需要额外状态，也不会两边打架。
     */
    fun openUnfiled() = _filter.update {
        resetHomePaging()
        it.copy(query = UNFILED_QUERY, tag = null, collection = null)
    }

    internal fun setFolderSort(mode: HomeSortMode) {
        _folderSort.value = mode
    }

    internal fun setFolderLayoutMode(mode: HomeLayoutMode) {
        _folderLayoutMode.value = mode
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
        val q = SearchQuery.parse(f.query)
        _items.value = container.store.queryForUi(
            search = q.text,
            collection = f.collection ?: q.folder,
            tag = f.tag ?: q.tag,
            site = q.site,
            untagged = q.untagged,
            favorite = q.favorite,
            readState = q.readState,
            highlighted = q.highlighted,
            broken = q.broken,
            unfiled = q.unfiled,
        )
        _totalCount.value = container.store.count()
        reloadBrowsed()
    }

    /** 全量刷新：写库之后用，聚合（标签/收藏夹计数）和收藏夹列表一并重算。 */
    internal suspend fun reload(f: ListFilter = _filter.value) {
        seenVersion = container.store.version
        // 列表用 queryForUi：不拉 raw 列，省掉每条十几 KB 的原始 JSON
        val q = SearchQuery.parse(f.query)
        _items.value = container.store.queryForUi(
            search = q.text,
            collection = f.collection ?: q.folder,
            tag = f.tag ?: q.tag,
            site = q.site,
            untagged = q.untagged,
            favorite = q.favorite,
            readState = q.readState,
            highlighted = q.highlighted,
            broken = q.broken,
            unfiled = q.unfiled,
        )
        val (tags, collections) = container.store.facets()
        _tags.value = tags
        _collections.value = collections
        // 树 = 注册表 ∪ 条目引用的路径：扩展只写条目、不写 collections.json，
        // 不派生的话在扩展里手填的收藏夹在 App 里就永远看不见（见 deriveFolders）。
        _folders.value = deriveFolders(
            registry = container.store.allFolders(),
            referencedPaths = collections.map { it.first },
        )
        _unfiledCount.value = container.store.countUnfiled()
        _totalCount.value = container.store.count()
        _deletedCount.value = container.store.countDeleted()
        _pendingChanges.value = container.store.pendingChangeCount()
        _lastSync.value = container.settings.lastSyncRecord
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

    internal suspend fun reloadLinkItems() {
        _linkItems.value = container.store.queryForUi()
    }

    fun refreshTrash() {
        viewModelScope.launch { reloadDeletedItems() }
    }

    companion object {
        /** ADR D5：距最后一次本地改动 60s 才合并推送。 */
        internal const val PUSH_DEBOUNCE_MS = 60_000L
        private const val MAX_RECENT_SEARCHES = 8
        private const val KEY_RECENT_SEARCHES = "ui.recent_searches"
    }
}
