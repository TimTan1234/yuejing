package com.yuejing.reader.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import com.yuejing.reader.core.designsystem.component.EmptyTabScreen
import com.yuejing.reader.core.designsystem.theme.YueJingTheme

@Composable
fun MineScreen(modifier: Modifier = Modifier) {
    EmptyTabScreen(
        title = stringResource(R.string.mine_title),
        emptyTitle = stringResource(R.string.mine_empty_title),
        emptySubtitle = stringResource(R.string.mine_empty_subtitle),
        modifier = modifier,
    )
}

@Preview(showBackground = true)
@Composable
private fun MineScreenLightPreview() {
    YueJingTheme(darkTheme = false) {
        MineScreen()
    }
}

@Preview(showBackground = true)
@Composable
private fun MineScreenDarkPreview() {
    YueJingTheme(darkTheme = true) {
        MineScreen()
    }
}
