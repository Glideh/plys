package fr.plys.mobile.ui

import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.material.icons.outlined.Close
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.foundation.clickable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.layout
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import fr.plys.mobile.ui.PlysButton as Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import fr.plys.mobile.R
import fr.plys.mobile.data.CatalogFilters
import fr.plys.mobile.data.CatalogKind
import fr.plys.mobile.data.CatalogQuery
import fr.plys.mobile.data.ClientException
import fr.plys.mobile.data.FilterOption
import fr.plys.mobile.data.KindLibrary
import fr.plys.mobile.data.MIN_SEARCH_LENGTH
import fr.plys.mobile.data.SEARCH_ONLY_FILTERS
import fr.plys.mobile.data.searchFilterOptions
import fr.plys.mobile.data.PlysApi
import kotlinx.coroutines.delay

private val categories = listOf("genres", "excludeGenres", "actors", "creators", "languages", "countries")
private val choices = listOf("resolution", "audio")
private val pickerCriteria = categories + choices

/** Related bounds, shown side by side under one heading: title, then the label of each bound. */
private data class NumberGroup(val title: Int, val fields: List<Pair<String, Int>>)
private val numberGroups = listOf(
    NumberGroup(R.string.filter_group_year, listOf("yearMin" to R.string.filter_from, "yearMax" to R.string.filter_to)),
    NumberGroup(R.string.filter_group_runtime, listOf("runtimeMin" to R.string.filter_minimum, "runtimeMax" to R.string.filter_maximum)),
)

fun choiceValue(filters: CatalogFilters, key: String): String? = if (key == "resolution") filters.resolution else filters.audio

fun withChoice(filters: CatalogFilters, key: String, value: String?): CatalogFilters =
    if (key == "resolution") filters.copy(resolution = value) else filters.copy(audio = value)

@Composable
private fun choiceLabel(key: String, value: String): String = if (key == "resolution") when (value) {
    "2160p" -> stringResource(R.string.resolution_2160p)
    "1080p" -> stringResource(R.string.resolution_1080p)
    "720p" -> stringResource(R.string.resolution_720p)
    else -> value
} else when (value) {
    "atmos" -> "Dolby Atmos"
    "truehd" -> "Dolby TrueHD"
    "eac3" -> "Dolby Digital Plus"
    "ac3" -> "Dolby Digital"
    "dtsHdMa" -> "DTS-HD Master Audio"
    "dts" -> stringResource(R.string.audio_dts_all)
    "pcm" -> stringResource(R.string.audio_pcm)
    "opus" -> "Opus"
    else -> value.uppercase()
}

fun filterSelection(filters: CatalogFilters, key: String): List<String> = when (key) {
    "genres" -> filters.genres.map(Int::toString)
    "excludeGenres" -> filters.excludeGenres.map(Int::toString)
    "actors" -> filters.actors.map(Int::toString)
    "creators" -> filters.creators.map(Int::toString)
    "languages" -> filters.languages
    "countries" -> filters.countries
    else -> emptyList()
}

fun withFilterSelection(filters: CatalogFilters, key: String, values: List<String>): CatalogFilters = when (key) {
    "genres" -> filters.copy(genres = values.take(1).mapNotNull(String::toIntOrNull))
    "excludeGenres" -> filters.copy(excludeGenres = values.take(1).mapNotNull(String::toIntOrNull))
    "actors" -> filters.copy(actors = values.take(1).mapNotNull(String::toIntOrNull))
    "creators" -> filters.copy(creators = values.take(1).mapNotNull(String::toIntOrNull))
    "languages" -> filters.copy(languages = values.take(1))
    "countries" -> filters.copy(countries = values.take(1))
    else -> filters
}

@Composable
private fun filterLabel(key: String, kind: CatalogKind): String = stringResource(when (key) {
    "genres" -> R.string.filter_genres
    "excludeGenres" -> R.string.filter_excluded_genres
    "actors" -> R.string.filter_actors
    "creators" -> if (kind == CatalogKind.MOVIES) R.string.filter_directors else R.string.filter_creators
    "languages" -> R.string.filter_languages
    "countries" -> if (kind == CatalogKind.MOVIES) R.string.filter_countries else R.string.filter_origins
    "yearMin" -> R.string.filter_year_min
    "yearMax" -> R.string.filter_year_max
    "votesMin" -> R.string.filter_votes
    "runtimeMin" -> R.string.filter_runtime_min
    "resolution" -> R.string.filter_resolution
    "audio" -> R.string.filter_audio
    else -> R.string.filter_runtime_max
})

/**
 * A one-line text field in the colours of the web inputs, with a clear button once it holds text. [startEditing]
 * focuses it and opens the keyboard, as when the search section is opened from the bottom bar.
 */
@Composable
fun SearchField(
    value: String, onValueChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, height: Dp = 44.dp,
    startEditing: Boolean = false, onEditingStarted: () -> Unit = {},
) {
    var focused by remember { mutableStateOf(false) }
    val field = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    LaunchedEffect(startEditing) {
        if (startEditing) {
            field.requestFocus()
            keyboard?.show()
            onEditingStarted()
        }
    }
    BasicTextField(value, onValueChange,
        modifier = modifier.height(height).focusRequester(field).onFocusChanged { focused = it.isFocused }
            .semantics { contentDescription = label },
        singleLine = true, textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { keyboard?.hide(); focus.clearFocus() }),
        decorationBox = { input ->
            Row(Modifier.fillMaxSize()
                .background(if (focused) Plys.Surface700 else Plys.Surface800, Plys.Small)
                .border(if (focused) 2.dp else 1.dp, if (focused) Plys.Accent400 else Plys.Hairline, Plys.Small)
                .padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Search, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    input()
                }
                if (value.isNotEmpty()) androidx.compose.material3.IconButton(onClick = { onValueChange("") }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.cancel), modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
    )
}

@Composable
fun CatalogToolbar(
    screen: Screen.Catalog, model: CatalogViewModel, libraries: List<KindLibrary>, firstCard: FocusRequester? = null,
    searchFocus: FocusRequester = remember { FocusRequester() }, onSearchFocus: (Boolean) -> Unit = {},
) {
    // Saveable: the toolbar scrolls out of the grid with the header, which must not drop a search still being debounced.
    var search by rememberSaveable(screen.query.kind, screen.query.libraryId) { mutableStateOf(screen.query.query) }
    var dialog by remember { mutableStateOf("") }
    LaunchedEffect(search) {
        if (search != screen.query.query) {
            delay(350)
            model.changeQuery(screen.query.copy(query = search, offset = 0))
        }
    }
    // The field takes the whole width of a phone; the library, sort and filters buttons follow on a line that scrolls sideways.
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SearchField(search, { search = it }, stringResource(R.string.search), Modifier.fillMaxWidth().focusRequester(searchFocus).onFocusChanged { onSearchFocus(it.hasFocus) })
        Row(Modifier.fillMaxWidth().outdentGutter().horizontalScroll(rememberScrollState()).padding(horizontal = FocusGutter),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (screen.query.kind != CatalogKind.OTHER) ToolbarButton(Icons.Outlined.FilterList, stringResource(R.string.filters_count, screen.query.filters.count),
                highlighted = screen.query.filters.count > 0) { dialog = "filters" }
            ToolbarButton(Icons.AutoMirrored.Outlined.Sort, sortButtonLabel(stringResource(R.string.sort), stringResource(sortLabel(screen.query.sort)),
                stringResource(R.string.sort_reversed).takeIf { screen.query.reverse }), highlighted = screen.query.reverse) { dialog = "sort" }
            if (libraries.size > 1 || screen.query.libraryId != null) ToolbarButton(Icons.Outlined.VideoLibrary,
                libraries.firstOrNull { it.id == screen.query.libraryId }?.label
                ?: stringResource(if (screen.query.libraryId == null) R.string.all_libraries else R.string.libraries)) { dialog = "library" }
        }
    }
    if (screen.query.filters.count > 0) {
        val filters = screen.query.filters
        val selected = categories.flatMap { key -> filterSelection(filters, key).map { key to it } }
        val bounds = numericFilterValues(filters).filterValues { it.isNotBlank() }
        val technical = choices.mapNotNull { key -> choiceValue(filters, key)?.let { key to it } }
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = FocusGutter),
            // Spans the grid's gutters, so the chips scroll to the edges of the screen and line up with the cards at rest.
            modifier = Modifier.padding(vertical = 4.dp).outdentGutter(),
        ) {
            items(selected, key = { "${it.first}:${it.second}" }) { (key, value) ->
                val label = "${filterLabel(key, screen.query.kind)}: ${model.api.filterOptionLabel(if (key == "excludeGenres") "genres" else key, value)}"
                Button(onClick = { model.changeQuery(screen.query.copy(filters = withFilterSelection(filters, key, filterSelection(filters, key) - value), offset = 0)) }) {
                    Text(stringResource(R.string.remove_filter, label), maxLines = 1, softWrap = false)
                }
            }
            items(technical, key = { it.first }) { (key, value) ->
                Button(onClick = { model.changeQuery(screen.query.copy(filters = withChoice(filters, key, null), offset = 0)) }) {
                    Text(stringResource(R.string.remove_filter, "${filterLabel(key, screen.query.kind)}: ${choiceLabel(key, value)}"))
                }
            }
            items(bounds.toList(), key = { it.first }) { (key, value) ->
                Button(onClick = { model.changeQuery(screen.query.copy(filters = withoutBound(filters, key), offset = 0)) }) {
                    Text(stringResource(R.string.remove_filter, "${filterLabel(key, screen.query.kind)}: $value"))
                }
            }
            item { Action(R.string.reset) { model.changeQuery(screen.query.copy(filters = CatalogFilters(), offset = 0)) } }
        }
    }
    when (dialog) {
        "library" -> ChoiceDialog(stringResource(R.string.libraries), { dialog = "" }) {
            item { Choice(stringResource(R.string.all_libraries), screen.query.libraryId == null) { model.changeQuery(screen.query.copy(libraryId = null, serverId = null, offset = 0)); dialog = "" } }
            // Named by server once a paired one shares some.
            val servers = libraries.groupBy { it.serverId }.values
            servers.forEach { group ->
                if (servers.size > 1 || !group.first().local) item(key = "server:${group.first().serverId}") {
                    Text(group.first().serverName, style = MaterialTheme.typography.titleSmall, color = Plys.Muted, modifier = Modifier.padding(top = 8.dp))
                }
                items(group, key = { "${it.serverId}:${it.id}" }) { library ->
                    Choice(library.name, library.id == screen.query.libraryId) {
                        model.changeQuery(screen.query.copy(libraryId = library.id, serverId = library.remoteServerId, offset = 0)); dialog = ""
                    }
                }
            }
        }
        // Reverse order, beside Back, applies at once and keeps the dialog open; it stays on when another sort is chosen.
        "sort" -> ChoiceDialog(stringResource(R.string.sort), { dialog = "" }, action = {
            Button(onClick = { model.changeQuery(screen.query.copy(reverse = !screen.query.reverse, offset = 0)) }, primary = screen.query.reverse,
                modifier = Modifier.semantics { role = Role.Switch; toggleableState = ToggleableState(screen.query.reverse) }) {
                Icon(Icons.Outlined.SwapVert, contentDescription = null, modifier = Modifier.size(20.dp), tint = androidx.compose.material3.LocalContentColor.current)
                androidx.compose.foundation.layout.Spacer(Modifier.size(8.dp))
                Text(stringResource(R.string.sort_reverse), maxLines = 1, softWrap = false)
            }
        }) {
            items(CATALOG_SORTS) { value ->
                Choice(stringResource(sortLabel(value)), value == screen.query.sort) { model.changeQuery(screen.query.copy(sort = value, offset = 0)); dialog = "" }
            }
        }
        "filters" -> FiltersDialog(screen.query, model.api, { dialog = "" }) {
            model.changeQuery(screen.query.copy(filters = it, offset = 0)); dialog = ""
        }
    }
}

/** Sorts offered in the catalog, as the API names them. */
internal val CATALOG_SORTS = listOf("title", "year", "added", "rating", "imdbRating", "watched", "duration")

/** "Sort : Duration", followed by [reversed] in parentheses when the order is reversed. */
internal fun sortButtonLabel(sort: String, value: String, reversed: String?): String =
    "$sort : $value" + if (reversed != null) " ($reversed)" else ""

private fun sortLabel(sort: String): Int = when (sort) {
    "year" -> R.string.sort_year
    "added" -> R.string.sort_added
    "rating" -> R.string.sort_rating
    "imdbRating" -> R.string.sort_imdb_rating
    "watched" -> R.string.sort_watched
    "duration" -> R.string.sort_duration
    else -> R.string.sort_title
}

/** Spans the grid's gutters: a row scrolling sideways reaches the edges of the screen instead of stopping at the gutter. */
private fun Modifier.outdentGutter() = layout { measurable, constraints ->
    val gutter = FocusGutter.roundToPx()
    val width = constraints.maxWidth + 2 * gutter
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-gutter, 0) }
}

@Composable
private fun ToolbarButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, highlighted: Boolean = false, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.height(36.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp)) {
        val content = androidx.compose.material3.LocalContentColor.current
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp),
            tint = if (highlighted && content == Plys.Text) Plys.Accent400 else content)
        androidx.compose.foundation.layout.Spacer(Modifier.size(8.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false)
    }
}

@Composable
fun ChoiceDialog(
    title: String,
    dismiss: () -> Unit,
    action: (@Composable () -> Unit)? = null,
    entries: androidx.compose.foundation.lazy.LazyListScope.() -> Unit,
) {
    Dialog(onDismissRequest = dismiss) {
        Surface(color = Plys.Surface900, shape = Plys.Large, border = androidx.compose.foundation.BorderStroke(1.dp, Plys.Hairline)) {
            Column(Modifier.widthIn(max = 700.dp).fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge, color = Plys.TextStrong)
                LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(8.dp), content = entries)
                // Back on the left, the dialog's one [action], if any, on the right.
                if (action == null) Action(R.string.back, onClick = dismiss)
                else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Action(R.string.back, onClick = dismiss)
                    androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                    action()
                }
            }
        }
    }
}

@Composable
private fun FiltersDialog(query: CatalogQuery, api: PlysApi, dismiss: () -> Unit, apply: (CatalogFilters) -> Unit) {
    var draft by remember { mutableStateOf(categories.fold(query.filters) { filters, key -> withFilterSelection(filters, key, filterSelection(filters, key)) }) }
    var numeric by remember { mutableStateOf(numericFilterValues(query.filters)) }
    var picker by remember { mutableStateOf<String?>(null) }
    var choosing by remember { mutableStateOf<String?>(null) }
    var editingNumber by remember { mutableStateOf<String?>(null) }
    var invalid by remember { mutableStateOf(false) }
    // Nearly the whole screen on a phone: the platform default width squeezed the actions.
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(12.dp), color = Plys.Surface900, shape = Plys.Large, border = androidx.compose.foundation.BorderStroke(1.dp, Plys.Hairline)) {
            BoxWithConstraints {
            // Criteria two a line once there is room for them, one a line on a phone held upright.
            val perLine = if (maxWidth < 560.dp) 1 else 2
            Column(Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.advanced_filters), style = MaterialTheme.typography.titleLarge)
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(4.dp)) {
                    items((pickerCriteria.size + perLine - 1) / perLine) { rowIndex ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            repeat(perLine) { columnIndex ->
                                val index = rowIndex * perLine + columnIndex
                                if (index < pickerCriteria.size) {
                                    val key = pickerCriteria[index]
                                    val isCategory = key in categories
                                    val value = if (isCategory) {
                                        filterSelection(draft, key).firstOrNull()?.let {
                                            api.filterOptionLabel(if (key == "excludeGenres") "genres" else key, it)
                                        }
                                    } else choiceValue(draft, key)?.let { choiceLabel(key, it) }
                                    FilterRow(
                                        label = filterLabel(key, query.kind), value = value,
                                        open = { if (isCategory) picker = key else choosing = key },
                                        modifier = Modifier.weight(1f),
                                    )
                                } else {
                                    Box(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                    item {
                        FilterRow(stringResource(R.string.filter_votes), numeric["votesMin"]?.takeIf { it.isNotBlank() }, { editingNumber = "votesMin" })
                    }
                    items(numberGroups.filter { query.kind == CatalogKind.MOVIES || it.title != R.string.filter_group_runtime }) { group ->
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(stringResource(group.title), style = MaterialTheme.typography.titleSmall, color = Plys.TextStrong)
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                group.fields.forEach { (key, label) ->
                                    FilterRow(stringResource(label), numeric[key]?.takeIf { it.isNotBlank() }, { editingNumber = key }, Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
                if (invalid) Text(stringResource(R.string.invalid_filters), color = MaterialTheme.colorScheme.error)
                // Back closes the dialog on the left, as in every dialog; Reset, only when there is something to clear,
                // sits beside Apply, the primary action on the right. On a phone held upright Reset is a bare cross.
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Action(R.string.back, onClick = dismiss)
                    androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                    if (draft.count > 0 || numeric.values.any { it.isNotBlank() }) {
                        Action(R.string.reset, iconOnly = perLine == 1) { draft = CatalogFilters(); numeric = numericFilterValues(draft); invalid = false }
                    }
                    Action(R.string.apply, primary = true) {
                        val valuesValid = numeric.all { (_, value) -> value.isBlank() || value.toIntOrNull() != null }
                        val result = draft.copy(yearMin = numeric["yearMin"]?.toIntOrNull(), yearMax = numeric["yearMax"]?.toIntOrNull(),
                            votesMin = numeric["votesMin"]?.toIntOrNull(),
                            runtimeMin = if (query.kind == CatalogKind.MOVIES) numeric["runtimeMin"]?.toIntOrNull() else null,
                            runtimeMax = if (query.kind == CatalogKind.MOVIES) numeric["runtimeMax"]?.toIntOrNull() else null)
                        if (valuesValid && result.valid) apply(result) else invalid = true
                    }
                }
            }
            }
        }
    }
    choosing?.let { key ->
        ChoiceDialog(filterLabel(key, query.kind), { choosing = null }) {
            items(if (key == "resolution") CatalogFilters.RESOLUTIONS else CatalogFilters.AUDIO_FORMATS) { value ->
                Choice(choiceLabel(key, value), choiceValue(draft, key) == value) { draft = withChoice(draft, key, value); choosing = null }
            }
        }
    }
    picker?.let { key ->
        FilterPickerDialog(query, key, draft, api, { picker = null }) { draft = withFilterSelection(draft, key, it); picker = null }
    }
    editingNumber?.let { key ->
        FilterInputDialog(filterLabel(key, query.kind), numeric[key].orEmpty(), KeyboardType.Number,
            dismiss = { editingNumber = null },
            apply = { numeric = numeric + (key to it); invalid = false; editingNumber = null },
        )
    }
}

/** A filter criterion button in the two-column picker grid. */
@Composable
private fun FilterRow(label: String, value: String?, open: () -> Unit, modifier: Modifier = Modifier) {
    Button(onClick = open, modifier = modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 10.dp)) {
        // A set value reads in the accent colour, like on the web; a pressed light button keeps its dark content.
        val content = androidx.compose.material3.LocalContentColor.current
        Text(filterRowText(label, value, if (content == Plys.Text) Plys.Accent400 else content), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** "Label : value", the value in [valueColor]; the label alone while no value is set. */
internal fun filterRowText(label: String, value: String?, valueColor: androidx.compose.ui.graphics.Color) = buildAnnotatedString {
    append(label)
    if (value != null) {
        append(" : ")
        withStyle(SpanStyle(color = valueColor)) { append(value) }
    }
}

@Composable
private fun FilterInputDialog(title: String, initial: String, keyboardType: KeyboardType, dismiss: () -> Unit, apply: (String) -> Unit) {
    var value by remember { mutableStateOf(initial) }
    val keyboard = LocalSoftwareKeyboardController.current
    // The value is typed right away: the field takes the focus and the keyboard opens with the dialog.
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { field.requestFocus() }
    val close = { keyboard?.hide(); dismiss() }
    val save = { keyboard?.hide(); apply(value) }
    Dialog(onDismissRequest = close) {
        Surface(color = Plys.Surface900, shape = Plys.Large, border = androidx.compose.foundation.BorderStroke(1.dp, Plys.Hairline)) {
            Column(Modifier.widthIn(max = 600.dp).fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(value, { value = it }, Modifier.fillMaxWidth().focusRequester(field), singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { save() }),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Action(R.string.back, onClick = close)
                    androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                    Action(R.string.apply, primary = true, onClick = save)
                }
            }
        }
    }
}

private fun numericFilterValues(filters: CatalogFilters): Map<String, String> = mapOf(
    "yearMin" to filters.yearMin, "yearMax" to filters.yearMax,
    "votesMin" to filters.votesMin, "runtimeMin" to filters.runtimeMin, "runtimeMax" to filters.runtimeMax,
).mapValues { it.value?.toString() ?: "" }

private fun withoutBound(filters: CatalogFilters, key: String): CatalogFilters = when (key) {
    "yearMin" -> filters.copy(yearMin = null)
    "yearMax" -> filters.copy(yearMax = null)
    "votesMin" -> filters.copy(votesMin = null)
    "runtimeMin" -> filters.copy(runtimeMin = null)
    else -> filters.copy(runtimeMax = null)
}

@Composable
private fun FilterPickerDialog(query: CatalogQuery, category: String, draft: CatalogFilters, api: PlysApi, dismiss: () -> Unit, apply: (List<String>) -> Unit) {
    var search by remember { mutableStateOf("") }
    val selected = remember { filterSelection(draft, category).take(1) }
    var options by remember { mutableStateOf(emptyList<FilterOption>()) }
    var error by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val locale = filterLocale(LocalConfiguration.current.locales[0].language)
    val excluded = when (category) { "genres" -> filterSelection(draft, "excludeGenres"); "excludeGenres" -> filterSelection(draft, "genres"); else -> emptyList() }
    val apiCategory = if (category == "excludeGenres") "genres" else category
    val searchOnly = apiCategory in SEARCH_ONLY_FILTERS
    // Long lists wait for a real search instead of showing a truncated start of the list.
    val waiting = searchOnly && search.trim().let { it.codePointCount(0, it.length) } < MIN_SEARCH_LENGTH
    LaunchedEffect(search, locale) {
        error = ""
        if (waiting) {
            loading = false
            options = selected.map { FilterOption(it, api.filterOptionLabel(apiCategory, it)) }
            return@LaunchedEffect
        }
        // Servers released before pt-BR support reject that locale: fall back to English names.
        suspend fun fetch(term: String, selection: List<String>) =
            try { api.filterOptions(query.kind, apiCategory, term, query.libraryId, selection, locale, query.serverId) }
            catch (failure: ClientException) { if (locale == "pt-BR") api.filterOptions(query.kind, apiCategory, term, query.libraryId, selection, "en", query.serverId) else throw failure }
        try {
            options = if (searchOnly) {
                delay(300)
                loading = true
                fetch(search, selected).options[apiCategory].orEmpty()
            } else {
                // Short lists are read whole once, then searched here.
                if (options.isEmpty()) loading = true
                val page = api.cachedFilterOptions(query.kind, apiCategory, query.libraryId, locale) { fetch("", emptyList()) }
                searchFilterOptions(page.options[apiCategory].orEmpty(), search, selected)
            }
        }
        catch (failure: ClientException) { error = context.errorMessage(failure) }
        finally { loading = false }
    }
    Dialog(onDismissRequest = dismiss) {
        Surface(color = Plys.Surface900, shape = Plys.Large, border = androidx.compose.foundation.BorderStroke(1.dp, Plys.Hairline)) {
            Column(Modifier.widthIn(max = 700.dp).fillMaxWidth().fillMaxHeight(0.8f).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(filterLabel(category, query.kind), style = MaterialTheme.typography.titleLarge)
                // With a current value, its entry takes the focus instead.
                SearchField(search, { search = it }, stringResource(R.string.search), Modifier.fillMaxWidth())
                if (waiting) Text(stringResource(R.string.search_hint, MIN_SEARCH_LENGTH), color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (loading) Text(stringResource(R.string.loading))
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(4.dp)) {
                    if (!waiting && !loading && options.isEmpty()) item { Text(stringResource(R.string.empty)) }
                    items(options, key = { it.id }) { option ->
                        Choice(option.label, option.id in selected, enabled = option.id !in excluded) { apply(listOf(option.id)) }
                    }
                }
                Action(R.string.back, onClick = dismiss)
            }
        }
    }
}

/** Maps the device language to a filter locale the server understands. */
internal fun filterLocale(language: String): String = when (language) {
    "fr" -> "fr"
    "pt" -> "pt-BR"
    else -> "en"
}
