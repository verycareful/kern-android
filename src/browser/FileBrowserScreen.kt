package dev.kern.browser

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.kern.i18n.RelativeTime
import dev.kern.shared.DocumentFormat
import dev.kern.shared.io.DocumentIo
import dev.kern.shared.io.shareFile
import dev.kern.shared.ui.FileInfoSheet
import dev.kern.shared.ui.layout.BottomTabs
import dev.kern.shared.ui.layout.TabAction
import dev.kern.shared.ui.layout.TabSet
import dev.kern.shared.theme.KernRadius
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.theme.KernType
import dev.kern.shared.theme.QuicksandFamily
import dev.kern.shared.theme.monogram
import dev.kern.shared.ui.BrandMark
import dev.kern.shared.ui.FileBadge
import dev.kern.shared.ui.KernBottomSheet
import dev.kern.shared.ui.KernDivider
import dev.kern.shared.ui.KernIconButton
import dev.kern.shared.ui.KernIcons
import dev.kern.shared.ui.KernSearchField
import dev.kern.shared.ui.OnDevicePill
import dev.kern.shared.ui.SectionLabel
import dev.kern.shared.ui.ScrollingText
import dev.kern.shared.ui.SheetActionRow
import dev.kern.shared.ui.fileSizeText
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import dev.kern.R
import androidx.compose.ui.res.stringResource

/**
 * The shortest time the pull indicator shows. The box hides its indicator only
 * after a frame has seen it refreshing, and a scan can end sooner than that.
 */
private const val PULL_INDICATOR_MIN_MS = 300L

/**
 * Home screen: a browser over the documents in Documents + Downloads (ADR 003).
 * Recent + pinned + all-files views, search, per-format filter, sort, list/grid,
 * and per-file actions. Falls back to the system picker for files elsewhere.
 *
 * @param onOpenDocument invoked with the resolved format and an encoded URI string.
 * @param onOpenSettings opens the Settings screen (from the header cog).
 * @param oldOfficeRefused "Open with" brought a .doc, .xls or .ppt file, which is said once.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileBrowserScreen(
    onOpenDocument: (format: DocumentFormat, filePath: String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenSettings: () -> Unit = {},
    oldOfficeRefused: Boolean = false,
    vm: FileBrowserViewModel = viewModel(),
) {
    val context = LocalContext.current
    val settings = dev.kern.shared.settings.LocalKernSettings.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var menuDoc by remember { mutableStateOf<ScannedDoc?>(null) }
    var infoDoc by remember { mutableStateOf<ScannedDoc?>(null) }
    var deleteDoc by remember { mutableStateOf<ScannedDoc?>(null) }
    var sortOpen by remember { mutableStateOf(false) }
    var creating by rememberSaveable { mutableStateOf(false) }

    // Resuming covers the first load, the return from another app or from the system
    // access page, and the return from an editor: this screen's lifecycle is its
    // navigation entry's. A changed scan toggle restarts the effect.
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner, settings.scanDocuments, settings.scanDownloads) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            vm.refresh(settings.scanDocuments, settings.scanDownloads)
        }
    }

    var pulled by remember { mutableStateOf(false) }
    fun refreshByPull() {
        pulled = true
        scope.launch {
            vm.refresh(settings.scanDocuments, settings.scanDownloads)
            delay(PULL_INDICATOR_MIN_MS)
            snapshotFlow { vm.scanning }.first { !it }
            pulled = false
        }
    }

    val manageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { vm.refresh(settings.scanDocuments, settings.scanDownloads) }
    val readLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { vm.refresh(settings.scanDocuments, settings.scanDownloads) }

    fun requestAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val intent = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}"),
            )
            runCatching { manageLauncher.launch(intent) }.onFailure {
                manageLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        } else {
            readLauncher.launch(android.Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    val unsupportedText = stringResource(R.string.browser_unsupported_type)
    val oldOfficeText = stringResource(R.string.open_old_office)
    var sayOldOffice by rememberSaveable { mutableStateOf(oldOfficeRefused) }
    LaunchedEffect(sayOldOffice) {
        if (sayOldOffice) {
            snackbar.showSnackbar(oldOfficeText, duration = SnackbarDuration.Long)
            sayOldOffice = false
        }
    }
    val shareFailedText = stringResource(R.string.file_share_failed)
    val pickLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val mime = context.contentResolver.getType(uri)
        val name = DocumentIo.displayName(context, uri)
        val format = DocumentFormat.resolve(mime, name)
        if (format == null) {
            val reason = if (DocumentFormat.isOldOffice(mime, name)) oldOfficeText else unsupportedText
            scope.launch { snackbar.showSnackbar(reason) }
        }
        else {
            DocumentIo.tryPersist(context, uri)
            onOpenDocument(format, Uri.encode(uri.toString()))
        }
    }

    fun openScanned(doc: ScannedDoc) {
        vm.recordOpen(doc)
        onOpenDocument(doc.format, Uri.encode(Uri.fromFile(File(doc.path)).toString()))
    }

    // The keyboard takes the bottom of the screen for the search field, so the tabs step aside.
    val keyboardOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0

    Scaffold(
        modifier = modifier,
        containerColor = KernTheme.colors.bg,
        // Not the camera cutout: the list uses the full width.
        contentWindowInsets = WindowInsets.systemBars,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (vm.hasAccess && !keyboardOpen) {
                BrowserBottomBar(
                    view = vm.view,
                    onSelect = vm::selectView,
                    onCreate = if (settings.scanDocuments || settings.scanDownloads) ({ creating = true }) else null,
                    onOpen = { pickLauncher.launch(arrayOf("*/*")) },
                )
            }
        },
    ) { innerPadding ->
        Column(Modifier.fillMaxSize().padding(innerPadding)) {
            BrowserHeader(
                layoutIsList = vm.layout == BrowserLayout.LIST,
                onToggleLayout = vm::toggleLayout,
                onOpenSettings = onOpenSettings,
            )
            if (!vm.hasAccess) {
                PermissionGate(onGrant = ::requestAccess, onPickFile = { pickLauncher.launch(arrayOf("*/*")) })
            } else {
                KernSearchField(vm.query, vm::updateQuery, stringResource(R.string.browser_search_hint))
                if (vm.view == BrowserView.ALL) FilterChipsRow(vm.filter, vm::selectFilter)

                PullToRefreshBox(
                    isRefreshing = pulled,
                    onRefresh = ::refreshByPull,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                ) {
                    when {
                        vm.loading -> CircularProgressIndicator(
                            Modifier.align(Alignment.Center),
                            color = KernTheme.colors.accent,
                        )
                        vm.view == BrowserView.RECENT -> RecentView(vm, ::openScanned) { menuDoc = it }
                        else -> AllView(vm, onSortClick = { sortOpen = true }, onOpen = ::openScanned) { menuDoc = it }
                    }
                }
            }
        }
    }

    if (sortOpen) SortSheet(vm, onClose = { sortOpen = false })

    if (creating) {
        val folders by produceState(emptyList<CreateFolder>(), settings.scanDocuments, settings.scanDownloads) {
            value = vm.createFolders(settings.scanDocuments, settings.scanDownloads)
        }
        CreateSheet(
            folders = folders,
            create = { kind, directory, typed, choice -> vm.create(kind, directory, typed, choice) },
            canMakePdf = vm.canMakePdf,
            canMakeBook = vm.canMakeBook,
            deckThemes = vm::deckThemes,
            onCreated = { made ->
                creating = false
                onOpenDocument(made.format, Uri.encode(Uri.fromFile(made.file).toString()))
            },
            onDismiss = { creating = false },
        )
    }

    menuDoc?.let { doc ->
        ActionsSheet(
            doc = doc,
            pinned = vm.isPinned(doc),
            onOpen = { openScanned(doc); menuDoc = null },
            onTogglePin = { vm.togglePin(doc); menuDoc = null },
            onShare = {
                val type = doc.format.mimeTypes.firstOrNull() ?: "application/octet-stream"
                if (!shareFile(context, Uri.fromFile(File(doc.path)), type)) {
                    scope.launch { snackbar.showSnackbar(shareFailedText) }
                }
                menuDoc = null
            },
            onInfo = { infoDoc = doc; menuDoc = null },
            onDelete = { deleteDoc = doc; menuDoc = null },
            onClose = { menuDoc = null },
        )
    }

    infoDoc?.let { doc -> FileInfoSheet(Uri.fromFile(File(doc.path))) { infoDoc = null } }

    deleteDoc?.let { doc ->
        val deletedText = stringResource(R.string.browser_deleted)
        val deleteFailedText = stringResource(R.string.browser_delete_failed)
        AlertDialog(
            onDismissRequest = { deleteDoc = null },
            containerColor = KernTheme.colors.surface,
            title = { Text(stringResource(R.string.browser_delete_title)) },
            text = { Text(stringResource(R.string.browser_delete_body, doc.name)) },
            confirmButton = {
                TextButton(onClick = {
                    val ok = vm.delete(doc)
                    deleteDoc = null
                    scope.launch { snackbar.showSnackbar(if (ok) deletedText else deleteFailedText) }
                }) { Text(stringResource(R.string.browser_delete), color = KernTheme.colors.danger) }
            },
            dismissButton = { TextButton(onClick = { deleteDoc = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

@Composable
private fun BrowserHeader(
    layoutIsList: Boolean,
    onToggleLayout: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val colors = KernTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.bg)
            .heightIn(min = 46.dp)
            .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BrandMark(Modifier.size(26.dp))
        Text(
            "kern",
            style = TextStyle(fontFamily = QuicksandFamily, fontWeight = FontWeight.Bold, fontSize = 21.sp),
            color = colors.text,
            modifier = Modifier.padding(start = 8.dp),
        )
        OnDevicePill(Modifier.padding(start = 10.dp))
        Spacer(Modifier.weight(1f))
        KernIconButton(KernIcons.Settings, stringResource(R.string.browser_settings), onOpenSettings)
        KernIconButton(
            if (layoutIsList) KernIcons.Grid else KernIcons.List,
            stringResource(R.string.browser_toggle_layout),
            onToggleLayout,
        )
    }
}

/** Recent and All Files at the bottom edge, with Create and Open beside them. */
@Composable
private fun BrowserBottomBar(view: BrowserView, onSelect: (BrowserView) -> Unit, onCreate: (() -> Unit)?, onOpen: () -> Unit) {
    val createLabel = stringResource(R.string.browser_create)
    val openLabel = stringResource(R.string.browser_action_open)
    Column(Modifier.fillMaxWidth().background(KernTheme.colors.bg).navigationBarsPadding()) {
        KernDivider()
        BottomTabs(
            TabSet(
                labels = listOf(stringResource(R.string.browser_recent), stringResource(R.string.browser_all_files)),
                selected = if (view == BrowserView.RECENT) 0 else 1,
                onSelect = { onSelect(if (it == 0) BrowserView.RECENT else BrowserView.ALL) },
                actions = listOfNotNull(
                    onCreate?.let { TabAction(KernIcons.Plus, createLabel, it) },
                    TabAction(KernIcons.Folder, openLabel, onOpen),
                ),
            ),
            Modifier.fillMaxWidth().padding(vertical = 4.dp),
        )
    }
}

@Composable
private fun FilterChipsRow(filter: DocumentFormat?, onSelect: (DocumentFormat?) -> Unit) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = KernTheme.density.screenPadding, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            BrowserFilterChip(label = stringResource(R.string.browser_filter_all), color = null, active = filter == null) { onSelect(null) }
        }
        items(DocumentFormat.entries) { fmt ->
            BrowserFilterChip(label = stringResource(fmt.labelRes), color = KernTheme.formatColor(fmt), active = filter == fmt) { onSelect(fmt) }
        }
    }
}

@Composable
private fun BrowserFilterChip(label: String, color: Color?, active: Boolean, onClick: () -> Unit) {
    val colors = KernTheme.colors
    val accent = color ?: colors.accent
    val bg = if (active) accent.copy(alpha = if (colors.dark) 0.22f else 0.14f) else Color.Transparent
    val contentColor = if (active) accent else colors.textMid
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(KernRadius.pill))
            .background(bg)
            .then(if (active) Modifier else Modifier.border(1.dp, colors.border, RoundedCornerShape(KernRadius.pill)))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (active && color != null) {
            Box(Modifier.size(7.dp).clip(androidx.compose.foundation.shape.CircleShape).background(color))
        }
        Text(
            label,
            style = KernType.chip.copy(fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium),
            color = contentColor,
        )
    }
}

@Composable
private fun RecentView(vm: FileBrowserViewModel, onOpen: (ScannedDoc) -> Unit, onMore: (ScannedDoc) -> Unit) {
    val pinned = vm.pinnedDocs
    val recent = vm.recentDocs
    val pad = KernTheme.density.screenPadding
    Column(Modifier.fillMaxSize()) {
        if (pinned.isNotEmpty() && vm.query.isBlank()) {
            SectionLabel(stringResource(R.string.browser_pinned), Modifier.padding(start = pad, end = pad, top = 16.dp, bottom = 8.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = pad),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(pinned, key = { it.path }) { doc ->
                    Box(Modifier.width(132.dp)) { FileCard(doc, pinned = true, onOpen, onMore) }
                }
            }
        }
        SectionLabel(
            stringResource(R.string.browser_recent),
            Modifier.padding(start = pad, end = pad, top = 16.dp, bottom = 8.dp),
            trailing = { Text("${recent.size}", style = KernType.meta, color = KernTheme.colors.textDim) },
        )
        if (recent.isEmpty()) {
            EmptyState(
                searching = vm.query.isNotBlank(),
                query = vm.query,
                modifier = Modifier.weight(1f),
            )
        } else {
            FilesList(recent, vm.layout, vm::isPinned, onOpen, onMore, Modifier.weight(1f))
        }
    }
}

@Composable
private fun AllView(
    vm: FileBrowserViewModel,
    onSortClick: () -> Unit,
    onOpen: (ScannedDoc) -> Unit,
    onMore: (ScannedDoc) -> Unit,
) {
    val docs = vm.allDocs
    val colors = KernTheme.colors
    val pad = KernTheme.density.screenPadding
    Column(Modifier.fillMaxSize()) {
        SectionLabel(
            stringResource(
                R.string.browser_section_count,
                vm.filter?.let { stringResource(it.labelRes) } ?: stringResource(R.string.browser_all_files),
                docs.size,
            ),
            Modifier.padding(start = pad, end = pad, top = 14.dp, bottom = 8.dp),
            trailing = {
                Row(
                    modifier = Modifier.clip(RoundedCornerShape(KernRadius.innerSmall)).clickable { onSortClick() }.padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        if (vm.sortAscending) KernIcons.ArrowUp else KernIcons.ArrowDown,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(stringResource(vm.sort.labelRes), style = KernType.meta, color = colors.textMid)
                }
            },
        )
        if (docs.isEmpty()) {
            EmptyState(searching = vm.query.isNotBlank() || vm.filter != null, query = vm.query, modifier = Modifier.weight(1f))
        } else {
            FilesList(docs, vm.layout, vm::isPinned, onOpen, onMore, Modifier.weight(1f))
        }
    }
}

@Composable
private fun FilesList(
    docs: List<ScannedDoc>,
    layout: BrowserLayout,
    isPinned: (ScannedDoc) -> Boolean,
    onOpen: (ScannedDoc) -> Unit,
    onMore: (ScannedDoc) -> Unit,
    modifier: Modifier = Modifier,
) {
    val pad = KernTheme.density.screenPadding
    if (layout == BrowserLayout.GRID) {
        val state = rememberLazyGridState()
        StayAtTop(docs, { state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0 }) {
            state.requestScrollToItem(0)
        }
        LazyVerticalGrid(
            state = state,
            columns = GridCells.Fixed(2),
            modifier = modifier.fillMaxWidth(),
            contentPadding = PaddingValues(start = pad, end = pad, top = 4.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(docs, key = { it.path }) { doc -> FileCard(doc, isPinned(doc), onOpen, onMore) }
        }
    } else {
        val state = rememberLazyListState()
        StayAtTop(docs, { state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0 }) {
            state.requestScrollToItem(0)
        }
        LazyColumn(modifier = modifier.fillMaxWidth(), state = state, contentPadding = PaddingValues(bottom = 8.dp)) {
            items(docs, key = { it.path }) { doc ->
                FileRow(doc, isPinned(doc), onOpen, onMore)
                KernDivider(startIndent = 76.dp)
            }
        }
    }
}

/**
 * Keeps a list that is at its top there when [docs] changes. A lazy list otherwise
 * holds on to its first item, which leaves a new file out of sight above it. The
 * effect runs before the layout that would do so.
 */
@Composable
private fun StayAtTop(docs: List<ScannedDoc>, atTop: () -> Boolean, scrollToTop: () -> Unit) {
    DisposableEffect(docs) {
        if (atTop()) scrollToTop()
        onDispose { }
    }
}

@Composable
private fun FileRow(doc: ScannedDoc, pinned: Boolean, onOpen: (ScannedDoc) -> Unit, onMore: (ScannedDoc) -> Unit) {
    val colors = KernTheme.colors
    val hue = KernTheme.formatColor(doc.format)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpen(doc) }
            .heightIn(min = KernTheme.density.rowMinHeight)
            .padding(horizontal = KernTheme.density.screenPadding, vertical = KernTheme.density.rowPaddingVertical),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FileBadge(doc.format, viewOnly = doc.viewOnly)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            ScrollingText(doc.name, style = KernType.fileName, color = colors.text)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(doc.format.monogram, style = KernType.meta.copy(fontWeight = FontWeight.SemiBold), color = hue)
                ScrollingText(
                    stringResource(
                        if (doc.viewOnly) R.string.browser_row_meta_view_only else R.string.browser_row_meta,
                        fileSizeText(doc.size),
                        prettyDate(doc.modified),
                    ),
                    style = KernType.meta,
                    color = colors.textMid,
                )
            }
        }
        if (pinned) {
            Icon(KernIcons.StarFilled, contentDescription = stringResource(R.string.browser_pinned), tint = colors.accent, modifier = Modifier.size(15.dp).padding(end = 2.dp))
        }
        KernIconButton(KernIcons.More, stringResource(R.string.browser_more), { onMore(doc) })
    }
}

@Composable
private fun FileCard(doc: ScannedDoc, pinned: Boolean, onOpen: (ScannedDoc) -> Unit, onMore: (ScannedDoc) -> Unit) {
    val colors = KernTheme.colors
    val hue = KernTheme.formatColor(doc.format)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(KernRadius.base))
            .border(1.dp, colors.borderSoft, RoundedCornerShape(KernRadius.base))
            .background(colors.surface)
            .clickable { onOpen(doc) },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(92.dp)
                .background(hue.copy(alpha = if (colors.dark) 0.16f else 0.10f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                doc.format.monogram,
                style = KernType.meta.copy(fontWeight = FontWeight.Bold, fontSize = 26.sp),
                color = hue,
            )
            if (pinned) {
                Icon(
                    KernIcons.StarFilled,
                    contentDescription = stringResource(R.string.browser_pinned),
                    tint = colors.accent,
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(15.dp),
                )
            }
            if (doc.viewOnly) {
                Icon(
                    KernIcons.Lock,
                    contentDescription = stringResource(R.string.browser_view_only),
                    tint = colors.textMid,
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp).size(14.dp),
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(start = 10.dp, top = 10.dp, bottom = 10.dp)) {
                ScrollingText(doc.name, style = KernType.body.copy(fontSize = 13.sp), color = colors.text)
                ScrollingText(
                    stringResource(R.string.browser_card_meta, fileSizeText(doc.size), prettyDate(doc.modified)),
                    style = KernType.caption,
                    color = colors.textMid,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            KernIconButton(KernIcons.More, stringResource(R.string.browser_more), { onMore(doc) }, iconSize = 18.dp)
        }
    }
}

@Composable
private fun EmptyState(searching: Boolean, query: String, modifier: Modifier = Modifier) {
    val colors = KernTheme.colors
    Column(
        // Scrollable so that it can be pulled to refresh.
        modifier = modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(44.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(64.dp).clip(RoundedCornerShape(KernRadius.field)).background(colors.sunken),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (searching) KernIcons.Search else KernIcons.Folder,
                contentDescription = null,
                tint = colors.textDim,
                modifier = Modifier.size(30.dp),
            )
        }
        Text(
            stringResource(if (searching) R.string.browser_empty_no_matches else R.string.browser_empty_none),
            style = KernType.sectionTitle,
            color = colors.text,
            modifier = Modifier.padding(top = 14.dp),
        )
        Text(
            if (searching) stringResource(R.string.browser_empty_no_matches_body, query) else stringResource(R.string.browser_empty_none_body),
            style = KernType.body.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Normal),
            color = colors.textMid,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp).width(240.dp),
        )
    }
}

@Composable
private fun PermissionGate(onGrant: () -> Unit, onPickFile: () -> Unit) {
    val colors = KernTheme.colors
    Column(
        modifier = Modifier.fillMaxSize().padding(36.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(64.dp).clip(RoundedCornerShape(KernRadius.field)).background(colors.accentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(KernIcons.Shield, contentDescription = null, tint = colors.accent, modifier = Modifier.size(30.dp))
        }
        Text(stringResource(R.string.browser_storage_title), style = KernType.sectionTitle, color = colors.text, modifier = Modifier.padding(top = 14.dp))
        Text(
            stringResource(R.string.browser_storage_body),
            style = KernType.body.copy(fontWeight = FontWeight.Normal),
            color = colors.textMid,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp),
        )
        TextButton(onClick = onGrant, modifier = Modifier.padding(top = 16.dp)) { Text(stringResource(R.string.browser_grant_access), color = colors.accent) }
        TextButton(onClick = onPickFile) { Text(stringResource(R.string.browser_open_single_file), color = colors.textMid) }
    }
}

@Composable
private fun SortSheet(vm: FileBrowserViewModel, onClose: () -> Unit) {
    KernBottomSheet(onDismiss = onClose, title = stringResource(R.string.browser_sort_title)) {
        for (key in SortKey.entries) {
            val selected = vm.sort == key
            SheetActionRow(
                icon = if (selected && !vm.sortAscending) KernIcons.ArrowDown else KernIcons.ArrowUp,
                label = stringResource(key.labelRes),
                sublabel = if (selected) sortDirectionLabel(key, vm.sortAscending) else null,
                onClick = { vm.pickSort(key) },
                trailing = {
                    if (selected) {
                        Icon(KernIcons.Check, contentDescription = null, tint = KernTheme.colors.accent, modifier = Modifier.size(18.dp))
                    }
                },
            )
        }
        Text(
            stringResource(R.string.browser_sort_hint),
            style = KernType.caption,
            color = KernTheme.colors.textDim,
            modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp),
        )
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun sortDirectionLabel(key: SortKey, ascending: Boolean): String = stringResource(
    when (key) {
        SortKey.RECENT -> if (ascending) R.string.sort_oldest_first else R.string.sort_newest_first
        SortKey.NAME, SortKey.TYPE -> if (ascending) R.string.sort_a_to_z else R.string.sort_z_to_a
        SortKey.SIZE -> if (ascending) R.string.sort_smallest_first else R.string.sort_largest_first
    },
)

@Composable
private fun ActionsSheet(
    doc: ScannedDoc,
    pinned: Boolean,
    onOpen: () -> Unit,
    onTogglePin: () -> Unit,
    onShare: () -> Unit,
    onInfo: () -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit,
) {
    KernBottomSheet(onDismiss = onClose, title = doc.name) {
        SheetActionRow(KernIcons.Doc, stringResource(R.string.browser_action_open), onOpen)
        SheetActionRow(
            if (pinned) KernIcons.StarFilled else KernIcons.Star,
            stringResource(if (pinned) R.string.browser_action_unpin else R.string.browser_action_pin),
            onTogglePin,
        )
        SheetActionRow(KernIcons.Share, stringResource(R.string.browser_action_share), onShare)
        SheetActionRow(KernIcons.Info, stringResource(R.string.browser_action_info), onInfo)
        SheetActionRow(KernIcons.Trash, stringResource(R.string.browser_delete), onDelete, danger = true)
        Spacer(Modifier.height(12.dp))
    }
}

/** EPUB is read-only in this alpha; everything else is editable. */
private val ScannedDoc.viewOnly: Boolean get() = format == DocumentFormat.EPUB

@Composable
private fun prettyDate(ms: Long): String =
    RelativeTime.format(ms, System.currentTimeMillis(), LocalResources.current, LocalConfiguration.current.locales[0])
