package com.yuejing.reader.feature.library

import com.yuejing.reader.core.designsystem.component.rememberSheetClose
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.yuejing.reader.core.data.CatalogFilters
import com.yuejing.reader.core.data.CatalogOptions
import com.yuejing.reader.core.data.Minimum
import com.yuejing.reader.core.designsystem.component.YueJingBottomSheetScaffold
import com.yuejing.reader.core.designsystem.component.YueJingPrimaryButton
import com.yuejing.reader.core.designsystem.component.YueJingSearchBar
import com.yuejing.reader.core.designsystem.component.YueJingSecondaryButton
import com.yuejing.reader.core.designsystem.component.YueJingToggleableRow
import com.yuejing.reader.core.designsystem.theme.YueJingSpacing
import com.yuejing.reader.core.designsystem.theme.YueJingThemeTokens

private const val TAGS_SHOWN = 24

/** One choice on the find-books page. [excluded] marks a tag whose books are left out; [plain] drops the outline until chosen. */
@Composable
internal fun CatalogChip(
    text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier,
    excluded: Boolean = false, plain: Boolean = false, enabled: Boolean = true, trailing: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val tokens = YueJingThemeTokens.extendedColors
    Row(
        modifier.clip(CircleShape)
            .background(when {
                excluded -> colors.errorContainer.copy(alpha = 0.4f)
                selected -> colors.primaryContainer.copy(alpha = 0.55f)
                plain -> Color.Transparent
                else -> tokens.cardSurfaceElevated
            })
            .border(if (selected || excluded) 1.dp else 0.5.dp, when {
                excluded -> colors.error
                selected -> colors.primary
                plain -> Color.Transparent
                else -> tokens.divider
            }, CircleShape)
            .selectable(selected || excluded, enabled = enabled, role = Role.Checkbox, onClick = onClick)
            .heightIn(min = 40.dp).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
            fontWeight = if (selected || excluded) FontWeight.SemiBold else FontWeight.Normal,
            textDecoration = if (excluded) TextDecoration.LineThrough else null,
            color = when {
                !enabled -> colors.onSurface.copy(alpha = 0.38f)
                excluded -> colors.onErrorContainer
                selected -> colors.onPrimaryContainer
                plain -> colors.onSurfaceVariant
                else -> colors.onSurface
            })
        trailing?.invoke()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Section(title: String, note: String? = null, content: @Composable FlowRowScope.() -> Unit) {
    Column(Modifier.padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content)
    }
}

/** Single choice; tapping the current value clears it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choice(title: String, values: List<String>, current: String?, change: (String?) -> Unit) {
    if (values.isNotEmpty()) Section(title) {
        values.forEach { value ->
            CatalogChip(catalogLabel(value), current == value, { change(value.takeUnless { it == current }) })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CatalogFilterSheet(o: CatalogOptions, original: CatalogFilters, close: () -> Unit, apply: (CatalogFilters) -> Unit) {
    var f by remember { mutableStateOf(original) }
    var search by remember { mutableStateOf("") }
    var excluding by remember { mutableStateOf(false) }
    val tokens = YueJingThemeTokens.extendedColors
    val colors = MaterialTheme.colorScheme
    val lengths = (o.lengths + listOfNotNull(f.minWords, f.maxWords)).distinct().sorted()
    val valid = (f.minWords ?: 0) <= (f.maxWords ?: Int.MAX_VALUE)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = sheetState,
        containerColor = tokens.cardSurface, contentColor = colors.onSurface,
    ) {
        YueJingBottomSheetScaffold(
            title = "筛选", onDismiss = rememberSheetClose(sheetState, close),
            // Stay below the status bar, whose icons are dark over a sheet.
            modifier = Modifier.fillMaxHeight(0.86f),
            footer = {
                if (!valid) Text("最少字数不能大于最多字数", Modifier.padding(bottom = 8.dp),
                    color = colors.error, style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    YueJingSecondaryButton("重置", { f = CatalogFilters() }, Modifier.weight(1f), enabled = f != CatalogFilters())
                    YueJingPrimaryButton("查看结果", { apply(f.supported(o)) }, Modifier.weight(2f), enabled = valid)
                }
            },
        ) {
            Column(Modifier.verticalScroll(rememberScrollState())
                .padding(start = YueJingSpacing.ScreenHorizontal, end = YueJingSpacing.ScreenHorizontal, bottom = 24.dp)) {
                Choice("状态", o.choices["status"].orEmpty(), f.status) { f = f.copy(status = it) }
                Choice("分类", o.genres.keys.toList(), f.genre) { f = f.copy(genre = it, subgenre = null) }
                Choice("子类", o.genres[f.genre].orEmpty(), f.subgenre) { f = f.copy(subgenre = it) }
                Choice("最少字数", lengths.map(::amount), f.minWords?.let(::amount)) { n ->
                    f = f.copy(minWords = lengths.find { amount(it) == n })
                }
                Choice("最多字数", lengths.map(::amount), f.maxWords?.let(::amount)) { n ->
                    f = f.copy(maxWords = lengths.find { amount(it) == n })
                }
                Tags(o.tags, f, search, { search = it }, excluding, { excluding = it }) { f = it }
                if (f.tags.size > 1) Choice("包含多个标签时", o.choices["tagMatch"].orEmpty(), f.tagMatch ?: "all") {
                    f = f.copy(tagMatch = it)
                }
                Choice("更新时间", o.choices["updated"].orEmpty(), f.updated) { f = f.copy(updated = it) }
                YueJingToggleableRow(f.hideDropped, { f = f.copy(hideDropped = it) }, "隐藏停更", Modifier.padding(top = 8.dp))
                o.minimums.forEach { (param, values) ->
                    Choice("最低${catalogLabel(param)}", values.map(::amount),
                        f.minimum?.takeIf { it.param == param }?.value?.let(::amount)) { n ->
                        f = f.copy(minimum = values.find { amount(it) == n }?.let { Minimum(param, it) })
                    }
                }
                Choice("频道", o.choices["audience"].orEmpty(), f.audience) { f = f.copy(audience = it) }
                Choice("视角", o.choices["pov"].orEmpty(), f.pov) { f = f.copy(pov = it) }
                Choice("收费", o.choices["access"].orEmpty(), f.access) { f = f.copy(access = it) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Tags(all: List<String>, f: CatalogFilters, search: String, onSearch: (String) -> Unit,
                 excluding: Boolean, onExcluding: (Boolean) -> Unit, change: (CatalogFilters) -> Unit) {
    if (all.isEmpty()) return
    val chosen = f.tags + f.excludeTags
    val matches = remember(search, all) { all.filter { it.contains(search.trim()) } }
    val shown = (if (search.isBlank()) chosen + (matches - chosen.toSet()) else matches).take(maxOf(TAGS_SHOWN, chosen.size))
    val hidden = (matches.toSet() - shown.toSet()).size
    Section("标签", "包含 ${f.tags.size}/10，排除 ${f.excludeTags.size}/10") {
        CatalogChip("点选为包含", !excluding, { onExcluding(false) })
        CatalogChip("点选为排除", excluding, { onExcluding(true) })
    }
    YueJingSearchBar(search, onSearch, "搜索标签", Modifier.padding(vertical = 10.dp), onClear = { onSearch("") })
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        shown.forEach { tag ->
            val included = tag in f.tags
            val excluded = tag in f.excludeTags
            CatalogChip(tag, included, {
                change(when {
                    included || excluded -> f.copy(tags = f.tags - tag, excludeTags = f.excludeTags - tag)
                    excluding -> f.copy(excludeTags = f.excludeTags + tag)
                    else -> f.copy(tags = f.tags + tag)
                })
            }, excluded = excluded,
                enabled = included || excluded || (if (excluding) f.excludeTags else f.tags).size < 10)
        }
    }
    val note = when {
        matches.isEmpty() -> "没有这个标签"
        hidden > 0 -> "还有 $hidden 个标签，可搜索查找"
        else -> return
    }
    Text(note, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}
