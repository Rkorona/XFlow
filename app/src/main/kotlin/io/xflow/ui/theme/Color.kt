package io.xflow.ui.theme

import androidx.compose.ui.graphics.Color

// XFlow 品牌调色板 —— 「硅青」。
//
// 主色：深青绿（#004D41 / #006B5B）。选它是因为书签收藏这件事的关键词是「稳稳存着」：
//       青绿比蓝更沉、比黑白更有人味，大面积铺开（主容器、悬浮栏）也不刺眼。
// 二级：冷蓝灰，负责信息与元数据（同步状态、条目副信息）。
// 三级：暖琥珀，只用在「需要注意」的地方（封面渐变、标签、警告），当点缀。
// 中性：白底带一点绿调（#F5F8F6），暗色是带绿调的近黑（#101513），
//       这样整屏看起来是一套「同一块石头」，而不是 M3 默认的紫灰 gingham。

// ---------------------------------------------------------------- 固定角色
//
// M3 的 *Fixed 角色按规范在浅/深两套里取同一个值（用来在任意底色上保住品牌色），
// 所以不声明 Light/Dark 两份，也不从默认调色板继承（那会漏出 M3 官的蓝紫）。
val PrimaryFixed = Color(0xFF006B5B)
val PrimaryFixedDim = Color(0xFF004D41)
val OnPrimaryFixed = Color(0xFFFFFFFF)
val OnPrimaryFixedVariant = Color(0xFFBFF3E5)
val SecondaryFixed = Color(0xFFD7E5F8)
val SecondaryFixedDim = Color(0xFFB8C9E2)
val OnSecondaryFixed = Color(0xFF091D32)
val OnSecondaryFixedVariant = Color(0xFF364960)
val TertiaryFixed = Color(0xFFFFDEA6)
val TertiaryFixedDim = Color(0xFFEFC16F)
val OnTertiaryFixed = Color(0xFF291800)
val OnTertiaryFixedVariant = Color(0xFF624000)

// ---------------------------------------------------------------- Light

val PrimaryLight = Color(0xFF004D41)
val OnPrimaryLight = Color(0xFFFFFFFF)
val PrimaryContainerLight = Color(0xFF006B5B)
val OnPrimaryContainerLight = Color(0xFFFFFFFF)
val InversePrimaryLight = Color(0xFF70DCC2)

val SecondaryLight = Color(0xFF4D6078)
val OnSecondaryLight = Color(0xFFFFFFFF)
val SecondaryContainerLight = Color(0xFFD7E5F8)
val OnSecondaryContainerLight = Color(0xFF091D32)

val TertiaryLight = Color(0xFF805500)
val OnTertiaryLight = Color(0xFFFFFFFF)
val TertiaryContainerLight = Color(0xFFFFDEA6)
val OnTertiaryContainerLight = Color(0xFF291800)

val ErrorLight = Color(0xFFBA1A1A)
val OnErrorLight = Color(0xFFFFFFFF)
val ErrorContainerLight = Color(0xFFFFDAD6)
val OnErrorContainerLight = Color(0xFF410002)

val BackgroundLight = Color(0xFFF5F8F6)
val OnBackgroundLight = Color(0xFF171D1B)

val SurfaceLight = Color(0xFFF5F8F6)
val OnSurfaceLight = Color(0xFF171D1B)
val SurfaceVariantLight = Color(0xFFDCE5E0)
val OnSurfaceVariantLight = Color(0xFF404A45)
val SurfaceTintLight = PrimaryLight
val InverseSurfaceLight = Color(0xFF2C3330)
val InverseOnSurfaceLight = Color(0xFFEEF2EF)

val OutlineLight = Color(0xFF707B75)
val OutlineVariantLight = Color(0xFFC0CAC4)
val ScrimLight = Color(0xFF000000)

val SurfaceDimLight = Color(0xFFD6DED9)
val SurfaceBrightLight = Color(0xFFF5F8F6)
val SurfaceContainerLowestLight = Color(0xFFFFFFFF)
val SurfaceContainerLowLight = Color(0xFFEFF4F0)
val SurfaceContainerLight = Color(0xFFE9EFEB)
val SurfaceContainerHighLight = Color(0xFFE3EAE5)
val SurfaceContainerHighestLight = Color(0xFFDDE5E0)

// ---------------------------------------------------------------- Dark

val PrimaryDark = Color(0xFF79DCC2)
val OnPrimaryDark = Color(0xFF00382E)
val PrimaryContainerDark = Color(0xFF005143)
val OnPrimaryContainerDark = Color(0xFF9AF0D8)
val InversePrimaryDark = Color(0xFF004D41)

val SecondaryDark = Color(0xFFB8C9E2)
val OnSecondaryDark = Color(0xFF213247)
val SecondaryContainerDark = Color(0xFF364960)
val OnSecondaryContainerDark = Color(0xFFD7E5F8)

val TertiaryDark = Color(0xFFEFC16F)
val OnTertiaryDark = Color(0xFF452B00)
val TertiaryContainerDark = Color(0xFF624000)
val OnTertiaryContainerDark = Color(0xFFFFDEA6)

val ErrorDark = Color(0xFFFFB4AB)
val OnErrorDark = Color(0xFF690005)
val ErrorContainerDark = Color(0xFF93000A)
val OnErrorContainerDark = Color(0xFFFFDAD6)

val BackgroundDark = Color(0xFF101513)
val OnBackgroundDark = Color(0xFFE0E7E2)

val SurfaceDark = Color(0xFF101513)
val OnSurfaceDark = Color(0xFFE0E7E2)
val SurfaceVariantDark = Color(0xFF404A45)
val OnSurfaceVariantDark = Color(0xFFC0CAC4)
val SurfaceTintDark = PrimaryDark
val InverseSurfaceDark = Color(0xFFE0E7E2)
val InverseOnSurfaceDark = Color(0xFF2C3330)

val OutlineDark = Color(0xFF8A958F)
val OutlineVariantDark = Color(0xFF404A45)
val ScrimDark = Color(0xFF000000)

val SurfaceDimDark = Color(0xFF101513)
val SurfaceBrightDark = Color(0xFF363D39)
val SurfaceContainerLowestDark = Color(0xFF0B100E)
val SurfaceContainerLowDark = Color(0xFF191F1C)
val SurfaceContainerDark = Color(0xFF1D2420)
val SurfaceContainerHighDark = Color(0xFF272E2A)
val SurfaceContainerHighestDark = Color(0xFF323A35)
