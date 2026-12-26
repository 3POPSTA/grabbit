package com.grabbit.downloader.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.grabbit.downloader.ui.theme.MorphBlob
import com.grabbit.downloader.ui.theme.isLight
import kotlinx.coroutines.launch

/** Slides the sheet away first and then does something. */
typealias CloseSheet = (then: () -> Unit) -> Unit

/** Every sheet of the app. A sheet with a list of its own must not scroll as well. Buttons inside it leave through `close`, so the sheet never just vanishes. */
@Composable
fun GrabbitSheet(
    onDismiss: () -> Unit,
    scrolls: Boolean = true,
    content: @Composable ColumnScope.(close: CloseSheet) -> Unit,
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val close: CloseSheet = { then ->
        scope.launch { state.hide() }.invokeOnCompletion { if (!state.isVisible) then() }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        sheetMaxWidth = 640.dp,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        SheetSystemBars()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (scrolls) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) { content(close) }
    }
}

/** A sheet has its own window and follows the phone's theme, not the one chosen in the app. */
@Composable
private fun SheetSystemBars() {
    val view = LocalView.current
    val light = MaterialTheme.colorScheme.isLight
    SideEffect {
        val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = light
        }
    }
}

@Composable
fun SheetTitle(title: String, icon: ImageVector) {
    val scheme = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        MorphBlob(MaterialShapes.Cookie6Sided, scheme.primaryContainer) {
            Icon(icon, contentDescription = null, tint = scheme.onPrimaryContainer, modifier = Modifier.size(24.dp))
        }
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmallEmphasized,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
    }
}
