package io.xflow.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.ui.graphics.vector.ImageVector
import io.xflow.ui.Screen

/**
 * 顶层页签。
 *
 * 详情页 / 收藏夹子页不单独占一个页签，而是高亮父级页签（见 [of]）。
 */
enum class Destination(
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
) {
    Bookmarks("首页", Icons.Outlined.Bookmarks, Icons.Filled.Bookmarks),
    Collections("收藏夹", Icons.Outlined.Folder, Icons.Filled.Folder),
    Settings("设置", Icons.Outlined.Settings, Icons.Filled.Settings),
    ;

    /** 点这个页签要切的根页面。 */
    fun rootScreen(): Screen = when (this) {
        Bookmarks -> Screen.BookmarkList
        Collections -> Screen.Collections
        Settings -> Screen.Settings
    }

    companion object {
        /** 当前页面归属的页签；非顶层页面（详情页）返回 null。 */
        fun of(screen: Screen): Destination? = when (screen) {
            Screen.BookmarkList -> Bookmarks
            Screen.Collections, is Screen.FolderPage -> Collections
            // 回收站 / 标签 / 查重 / 坏链 / 设置子页是二级页：导航栏在那里隐藏，靠左上角返回
            Screen.Trash, Screen.Tags, Screen.Duplicates, Screen.BrokenLinks,
            Screen.SettingsAppearance, Screen.SettingsSync, Screen.SettingsData -> null
            Screen.Settings -> Settings
            is Screen.Detail -> null
        }
    }
}
