package org.retros.console.frontend

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/** Navigation stays outside this viewport; all page content shares one scroll owner. */
data class PageChrome(
    val resetRequest: Int = 0,
    val scrolling: MutableState<Boolean>? = null,
    val showHeader: Boolean = true,
    val header: @Composable () -> Unit = {},
    val footer: @Composable () -> Unit = {}
)

val LocalPageChrome = compositionLocalOf { PageChrome() }

@Composable private fun ObserveScroll(state:androidx.compose.foundation.gestures.ScrollableState,target:MutableState<Boolean>?) {
    if(target==null)return
    LaunchedEffect(state,target) {
        try {snapshotFlow {state.isScrollInProgress}.collect {target.value=it}}
        finally {target.value=false}
    }
}

@Composable private fun ResetPageOnTab(request: Int, scrollToTop: suspend () -> Unit) {
    // Saved with the page, so Back restores its position while an explicit tab
    // selection resets it, including a selection of the already active tab.
    var handled by rememberSaveable { mutableIntStateOf(request) }
    LaunchedEffect(request) {
        if (handled != request) {
            scrollToTop()
            handled = request
        }
    }
}

@Composable fun PageLazyColumn(
    modifier: Modifier = Modifier,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    content: LazyListScope.() -> Unit
) {
    val chrome = LocalPageChrome.current
    val state = rememberLazyListState()
    ObserveScroll(state,chrome.scrolling)
    org.retros.console.input.ControllerScrollTarget(state)
    ResetPageOnTab(chrome.resetRequest) { state.scrollToItem(0) }
    LazyColumn(modifier.fillMaxSize().testTag("Page scroll"), state = state,
        verticalArrangement = verticalArrangement, contentPadding = contentPadding) {
        if(chrome.showHeader)item(key = "page:header", contentType = "page:chrome") { chrome.header() }
        content()
        item(key = "page:footer", contentType = "page:chrome") { chrome.footer() }
    }
}

@Composable fun PageLazyGrid(
    columns: GridCells,
    modifier: Modifier = Modifier,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Start,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    content: LazyGridScope.() -> Unit
) {
    val chrome = LocalPageChrome.current
    val state = rememberLazyGridState()
    ObserveScroll(state,chrome.scrolling)
    org.retros.console.input.ControllerScrollTarget(state)
    ResetPageOnTab(chrome.resetRequest) { state.scrollToItem(0) }
    LazyVerticalGrid(columns, modifier.fillMaxSize().testTag("Page scroll"), state = state,
        verticalArrangement = verticalArrangement, horizontalArrangement = horizontalArrangement,
        contentPadding = contentPadding) {
        if(chrome.showHeader)item(key = "page:header", span = { GridItemSpan(maxLineSpan) }, contentType = "page:chrome") { Column { chrome.header() } }
        content()
        item(key = "page:footer", span = { GridItemSpan(maxLineSpan) }, contentType = "page:chrome") { chrome.footer() }
    }
}

@Composable fun PageScrollColumn(
    modifier: Modifier = Modifier,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: @Composable ColumnScope.() -> Unit
) {
    val chrome = LocalPageChrome.current
    val state = rememberScrollState()
    ObserveScroll(state,chrome.scrolling)
    org.retros.console.input.ControllerScrollTarget(state)
    ResetPageOnTab(chrome.resetRequest) { state.scrollTo(0) }
    Column(modifier.fillMaxSize().testTag("Page scroll").verticalScroll(state), verticalArrangement = verticalArrangement) {
        if(chrome.showHeader)chrome.header()
        content()
        chrome.footer()
    }
}
