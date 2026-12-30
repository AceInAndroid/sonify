package com.sonify.player.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.sonify.player.R
import com.sonify.player.data.DownloadedTrackEntity
import com.sonify.player.data.SubsonicServerEntity
import com.sonify.player.data.TrackEntity
import com.sonify.player.library.SortableTrack
import com.sonify.player.library.TrackSortField
import com.sonify.player.subsonic.SubsonicAlbum
import com.sonify.player.subsonic.SubsonicArtist
import com.sonify.player.subsonic.SubsonicPlaylist
import com.sonify.player.ui.SubsonicBrowseUiState
import com.sonify.player.ui.SubsonicDrillState
import com.sonify.player.ui.SubsonicTab
import com.sonify.player.ui.components.BatchSelectionBar
import com.sonify.player.ui.components.SonifyMotion
import com.sonify.player.ui.components.pressScale
import com.sonify.player.ui.components.sonifyPageSlideSpec
import com.sonify.player.ui.components.sonifyTabCrossfadeSpec
import com.sonify.player.ui.theme.CoverArtSupport
import com.sonify.player.ui.theme.LocalHiFiColors

/**
 * 音乐库内嵌的 Subsonic 远程按需浏览内容（Spotify Dark 风格）：
 * - 支持最新专辑 / 全部专辑（滚动分页）/ 艺术家 / 歌单（含服务器新建、编辑、删歌、加歌、排序、下载）/ 已收藏 / 随机发现；
 * - 支持多选批量加入歌单、批量离线下载、整张专辑与整张歌单下载以及已离线绿色徽标。
 */
@Composable
fun SubsonicLibraryContent(
    server: SubsonicServerEntity,
    state: SubsonicBrowseUiState,
    currentTrackPath: String?,
    isPlaying: Boolean = false,
    downloadsByPath: Map<String, DownloadedTrackEntity>,
    onSelectTab: (SubsonicTab) -> Unit,
    onSelectFolder: (String?) -> Unit,
    onRefresh: () -> Unit,
    onLoadMoreAlbums: () -> Unit,
    onOpenAlbum: (SubsonicAlbum) -> Unit,
    onOpenArtist: (SubsonicArtist) -> Unit,
    onOpenPlaylist: (SubsonicPlaylist) -> Unit,
    onCloseDrill: () -> Unit,
    onUpdateSearchQuery: (String) -> Unit,
    onCloseSearch: () -> Unit,
    onPlayTracks: (List<TrackEntity>, Int, String) -> Unit,
    onShufflePlay: (List<TrackEntity>, String) -> Unit,
    onOpenAccounts: () -> Unit,
    onTrackMenu: (TrackEntity) -> Unit,
    onBatchAddToPlaylist: (List<TrackEntity>) -> Unit,
    onDownloadTracks: (List<TrackEntity>) -> Unit,
    onCreateRemotePlaylist: () -> Unit,
    onEditRemotePlaylist: (SubsonicPlaylist) -> Unit,
    onDeleteRemotePlaylist: (SubsonicPlaylist) -> Unit,
    onAddTracksToRemotePlaylist: (SubsonicPlaylist, Set<String>) -> Unit,
    onRemoveRemotePlaylistIndexes: (SubsonicPlaylist, List<Int>) -> Unit,
    bottomPadding: Dp,
) {
    val colors = LocalHiFiColors.current

    // ==================== 二级钻取详情页（带平滑滑入/滑出过渡） ====================
    AnimatedContent(
        targetState = state.drill,
        transitionSpec = {
            sonifyPageSlideSpec(forward = targetState != SubsonicDrillState.None)
        },
        contentKey = { d ->
            when (d) {
                is SubsonicDrillState.AlbumDetail -> "album_${d.album.id}"
                is SubsonicDrillState.PlaylistDetail -> "pl_${d.playlist.id}"
                is SubsonicDrillState.ArtistDetail -> "artist_${d.artist.id}"
                SubsonicDrillState.None -> "none"
            }
        },
        label = "subsonic_drill_transition",
    ) { drill ->
    when (drill) {
        is SubsonicDrillState.AlbumDetail -> {
            SubsonicAlbumDetailScreen(
                title = drill.album.name,
                subtitle = listOfNotNull(
                    drill.album.artist.takeIf { it.isNotBlank() },
                    drill.album.year.takeIf { it > 0 }?.toString(),
                    stringResource(
                        R.string.common_tracks_short,
                        drill.tracks.size.takeIf { it > 0 } ?: drill.album.songCount,
                    ),
                ).joinToString(" · "),
                coverPath = drill.album.coverUri(server.id),
                tracks = drill.tracks,
                isLoading = drill.isLoading,
                error = drill.error,
                currentTrackPath = currentTrackPath,
                isPlaying = isPlaying,
                downloadsByPath = downloadsByPath,
                onBack = onCloseDrill,
                onRetry = { onOpenAlbum(drill.album) },
                onPlay = { list, idx -> onPlayTracks(list, idx, "${server.name} · ${drill.album.name}") },
                onShufflePlay = { list -> onShufflePlay(list, "${server.name} · ${drill.album.name}") },
                onTrackMenu = onTrackMenu,
                onBatchAddToPlaylist = onBatchAddToPlaylist,
                onDownloadTracks = onDownloadTracks,
                bottomPadding = bottomPadding,
            )
        }

        is SubsonicDrillState.PlaylistDetail -> {
            var remoteSortField by remember(drill.playlist.id) { mutableStateOf(TrackSortField.CUSTOM) }
            var remoteSortAsc by remember(drill.playlist.id) { mutableStateOf(true) }
            val sortableItems = remember(drill.tracks) {
                drill.tracks.mapIndexed { idx, t -> SortableTrack(t, t.addedAt, idx) }
            }
            val autoCovers = remember(drill.tracks, drill.playlist.coverArtId) {
                val trackCovers = drill.tracks.mapNotNull { it.coverPath?.takeIf { c -> c.isNotBlank() } }.distinct().take(4)
                if (trackCovers.isNotEmpty()) trackCovers
                else listOfNotNull(drill.playlist.coverUri(server.id))
            }
            PlaylistDetailScreen(
                title = drill.playlist.name,
                description = drill.playlist.comment.ifBlank {
                    drill.playlist.owner.takeIf { it.isNotBlank() }?.let {
                        stringResource(R.string.subsonic_creator_meta, it, server.name)
                    } ?: server.name
                },
                isRemotePlaylist = true,
                customCoverPath = null,
                autoCovers = autoCovers,
                items = sortableItems,
                sortField = remoteSortField,
                sortAscending = remoteSortAsc,
                isLoading = drill.isLoading,
                error = drill.error,
                currentTrackPath = currentTrackPath,
                isPlaying = isPlaying,
                downloadsByPath = downloadsByPath,
                onBack = onCloseDrill,
                onRetry = { onOpenPlaylist(drill.playlist) },
                onPlayTracks = { list, idx, label -> onPlayTracks(list, idx, "${server.name} · $label") },
                onShufflePlay = { list, label -> onShufflePlay(list, "${server.name} · $label") },
                onChangeSort = { f, asc ->
                    remoteSortField = f
                    remoteSortAsc = asc
                },
                onEditPlaylist = { onEditRemotePlaylist(drill.playlist) },
                onDeletePlaylist = { onDeleteRemotePlaylist(drill.playlist) },
                onOpenAddTracks = {
                    onAddTracksToRemotePlaylist(drill.playlist, drill.tracks.map { it.path }.toSet())
                },
                onDownloadPlaylist = onDownloadTracks,
                onTrackMenu = onTrackMenu,
                onBatchAddToPlaylist = onBatchAddToPlaylist,
                onBatchDownload = onDownloadTracks,
                onBatchRemoveFromPlaylist = { selectedItems ->
                    // Subsonic updatePlaylist 使用曲目在歌单中的原始 0-based position 索引删除
                    onRemoveRemotePlaylistIndexes(drill.playlist, selectedItems.map { it.position })
                },
                bottomPadding = bottomPadding,
            )
        }

        is SubsonicDrillState.ArtistDetail -> {
            SubsonicArtistDetail(
                server = server,
                artist = drill.artist,
                albums = drill.albums,
                isLoading = drill.isLoading,
                error = drill.error,
                onBack = onCloseDrill,
                onRetry = { onOpenArtist(drill.artist) },
                onOpenAlbum = onOpenAlbum,
                bottomPadding = bottomPadding,
            )
        }

        SubsonicDrillState.None -> {
    // ==================== 搜索模式 / 常规栏目浏览 ====================
    if (state.searchActive) {
        val searchResultsLabel = stringResource(R.string.subsonic_search_results_title, server.name)
        SubsonicSearchContent(
            server = server,
            state = state,
            currentTrackPath = currentTrackPath,
            isPlaying = isPlaying,
            downloadsByPath = downloadsByPath,
            onQueryChange = onUpdateSearchQuery,
            onCloseSearch = onCloseSearch,
            onOpenAlbum = onOpenAlbum,
            onOpenArtist = onOpenArtist,
            onPlayTracks = { list, idx -> onPlayTracks(list, idx, searchResultsLabel) },
            onTrackMenu = onTrackMenu,
            bottomPadding = bottomPadding,
        )
    } else {

    // ==================== 常规栏目浏览 ====================
    var multiSelect by remember(state.selectedTab) { mutableStateOf(false) }
    val selectedPaths = remember(state.selectedTab) { mutableStateListOf<String>() }
    val starredQueueLabel = stringResource(R.string.subsonic_starred_queue_label, server.name)
    val randomQueueLabel = stringResource(R.string.subsonic_random_queue_label, server.name)

    BackHandler(enabled = multiSelect) {
        multiSelect = false
        selectedPaths.clear()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 栏目横向胶囊
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(SubsonicTab.entries) { tab ->
                    val selected = tab == state.selectedTab
                    val tabBg by animateColorAsState(
                        targetValue = if (selected) colors.accent else colors.surface2,
                        animationSpec = tween(200, easing = SonifyMotion.DecelEasing),
                        label = "sub_tab_bg",
                    )
                    val tabFg by animateColorAsState(
                        targetValue = if (selected) colors.onAccent else colors.textPrimary,
                        animationSpec = tween(200, easing = SonifyMotion.DecelEasing),
                        label = "sub_tab_fg",
                    )
                    Box(
                        modifier = Modifier
                            .pressScale(0.95f)
                            .clip(RoundedCornerShape(999.dp))
                            .background(tabBg)
                            .clickable { onSelectTab(tab) }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(tab.labelRes),
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = tabFg,
                        )
                    }
                }
            }

            // 多音乐目录筛选条（仅服务器存在 >1 个 musicFolder 时展示）
            if (state.musicFolders.size > 1) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    item(key = "folder_all") {
                        FolderPill(
                            label = stringResource(R.string.subsonic_all_folders),
                            selected = state.selectedFolderId == null,
                            onClick = { onSelectFolder(null) },
                        )
                    }
                    items(state.musicFolders, key = { it.id }) { folder ->
                        FolderPill(
                            label = folder.name,
                            selected = state.selectedFolderId == folder.id,
                            onClick = { onSelectFolder(folder.id) },
                        )
                    }
                }
            }

            if (state.error != null) {
                SubsonicErrorState(
                    message = state.error,
                    onRetry = onRefresh,
                    onManageAccount = onOpenAccounts,
                )
                return@Column
            }

            if (state.isLoading) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = colors.accent, strokeWidth = 2.5.dp)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            stringResource(R.string.subsonic_loading_from, server.name),
                            fontSize = 12.sp,
                            color = colors.textSecondary,
                        )
                    }
                }
                return@Column
            }

            AnimatedContent(
                targetState = state.selectedTab,
                transitionSpec = { sonifyTabCrossfadeSpec() },
                label = "subsonic_tab_content",
                modifier = Modifier.weight(1f),
            ) { selectedTab ->
            when (selectedTab) {
                SubsonicTab.NEWEST, SubsonicTab.ALL_ALBUMS -> {
                    SubsonicAlbumGrid(
                        serverId = server.id,
                        albums = state.albums,
                        isLoadingMore = state.isLoadingMoreAlbums,
                        hasMore = state.hasMoreAlbums,
                        onLoadMore = onLoadMoreAlbums,
                        onOpenAlbum = onOpenAlbum,
                        bottomPadding = bottomPadding,
                    )
                }

                SubsonicTab.ARTISTS -> {
                    if (state.artists.isEmpty()) {
                        EmptyRemoteHint(stringResource(R.string.subsonic_empty_artists))
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = bottomPadding + 16.dp),
                        ) {
                            items(state.artists, key = { it.id }) { artist ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onOpenArtist(artist) }
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .background(colors.surface2),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        val model = CoverArtSupport.resolveCoilModel(artist.coverUri(server.id))
                                        if (model != null) {
                                            AsyncImage(
                                                model = model,
                                                contentDescription = null,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Rounded.Person,
                                                contentDescription = null,
                                                tint = colors.textSecondary,
                                                modifier = Modifier.size(24.dp),
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = artist.name,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = colors.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = stringResource(R.string.common_albums_count, artist.albumCount),
                                            fontSize = 12.sp,
                                            color = colors.textSecondary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                SubsonicTab.PLAYLISTS -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = bottomPadding + 16.dp),
                    ) {
                        item(key = "remote_pl_create") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = stringResource(R.string.subsonic_playlists_header, state.playlists.size),
                                    fontSize = 12.sp,
                                    color = colors.textSecondary,
                                )
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(colors.accent)
                                        .clickable { onCreateRemotePlaylist() }
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = null, tint = colors.onAccent, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        stringResource(R.string.subsonic_new_playlist),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.onAccent,
                                    )
                                }
                            }
                        }

                        if (state.playlists.isEmpty()) {
                            item(key = "remote_pl_empty") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 48.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        stringResource(R.string.subsonic_empty_playlists),
                                        fontSize = 13.sp,
                                        color = colors.textSecondary,
                                    )
                                }
                            }
                        } else {
                            items(state.playlists, key = { it.id }) { pl ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onOpenPlaylist(pl) }
                                        .padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    val cover = pl.coverUri(server.id)
                                    if (cover != null) {
                                        CoverSquare(
                                            coverPath = cover,
                                            modifier = Modifier.size(52.dp),
                                            cornerDp = 8,
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .size(52.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(colors.surface2),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                                contentDescription = null,
                                                tint = colors.accent,
                                                modifier = Modifier.size(24.dp),
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = pl.name,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = colors.textPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        val sub = listOfNotNull(
                                            stringResource(R.string.common_tracks_short, pl.songCount),
                                            pl.owner.takeIf { it.isNotBlank() },
                                        ).joinToString(" · ")
                                        Text(
                                            text = sub,
                                            fontSize = 12.sp,
                                            color = colors.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                SubsonicTab.STARRED -> {
                    if (state.starredTracks.isEmpty() && state.starredAlbums.isEmpty()) {
                        EmptyRemoteHint(stringResource(R.string.subsonic_empty_starred))
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = bottomPadding + if (multiSelect) 118.dp else 16.dp),
                        ) {
                            if (state.starredAlbums.isNotEmpty()) {
                                item(key = "starred_albums_title") {
                                    Text(
                                        text = stringResource(R.string.subsonic_starred_albums, state.starredAlbums.size),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.textSecondary,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                    )
                                }
                                item(key = "starred_albums_row") {
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        items(state.starredAlbums, key = { it.id }) { album ->
                                            Column(
                                                modifier = Modifier
                                                    .width(120.dp)
                                                    .clickable { onOpenAlbum(album) }
                                            ) {
                                                CoverSquare(
                                                    coverPath = album.coverUri(server.id),
                                                    modifier = Modifier.size(120.dp),
                                                    cornerDp = 8,
                                                )
                                                Spacer(Modifier.height(6.dp))
                                                Text(
                                                    text = album.name,
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = colors.textPrimary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = album.artist,
                                                    fontSize = 11.sp,
                                                    color = colors.textSecondary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            if (state.starredTracks.isNotEmpty()) {
                                item(key = "starred_songs_header") {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = stringResource(R.string.subsonic_starred_tracks, state.starredTracks.size),
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.textSecondary,
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Row(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .background(colors.surface2)
                                                    .clickable {
                                                        multiSelect = !multiSelect
                                                        if (!multiSelect) selectedPaths.clear()
                                                    }
                                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Icon(Icons.Rounded.Checklist, contentDescription = null, tint = if (multiSelect) colors.accent else colors.textSecondary, modifier = Modifier.size(15.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text(stringResource(R.string.common_multi_select), fontSize = 12.sp, color = colors.textPrimary)
                                            }
                                            Row(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .background(colors.surface2)
                                                    .clickable {
                                                        onPlayTracks(state.starredTracks, 0, starredQueueLabel)
                                                    }
                                                    .padding(horizontal = 12.dp, vertical = 5.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = colors.accent, modifier = Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text(stringResource(R.string.common_play), fontSize = 12.sp, color = colors.textPrimary)
                                            }
                                        }
                                    }
                                }
                                itemsIndexed(state.starredTracks, key = { _, t -> t.path }) { idx, track ->
                                    val isSel = selectedPaths.contains(track.path)
                                    val isCur = currentTrackPath == track.path
                                    Box(modifier = Modifier.animateItem()) {
                                        TrackRowItem(
                                            track = track,
                                            isCurrent = isCur,
                                            isPlaying = isPlaying && isCur,
                                            isDownloaded = downloadsByPath.containsKey(track.path),
                                            selectionMode = multiSelect,
                                            isSelected = isSel,
                                            onClick = {
                                                if (multiSelect) {
                                                    if (isSel) selectedPaths.remove(track.path) else selectedPaths.add(track.path)
                                                } else {
                                                    onPlayTracks(state.starredTracks, idx, starredQueueLabel)
                                                }
                                            },
                                            onLongClick = {
                                                if (!multiSelect) {
                                                    multiSelect = true
                                                    selectedPaths.clear()
                                                    selectedPaths.add(track.path)
                                                }
                                            },
                                            onMoreClick = { onTrackMenu(track) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                SubsonicTab.RANDOM -> {
                    if (state.randomTracks.isEmpty()) {
                        EmptyRemoteHint(stringResource(R.string.subsonic_empty_random))
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = bottomPadding + if (multiSelect) 118.dp else 16.dp),
                        ) {
                            item(key = "random_header") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = stringResource(R.string.subsonic_random_header, state.randomTracks.size),
                                        fontSize = 12.sp,
                                        color = colors.textSecondary,
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(colors.surface2)
                                                .clickable {
                                                    multiSelect = !multiSelect
                                                    if (!multiSelect) selectedPaths.clear()
                                                }
                                                .padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(Icons.Rounded.Checklist, contentDescription = null, tint = if (multiSelect) colors.accent else colors.textSecondary, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(3.dp))
                                            Text(stringResource(R.string.common_multi_select), fontSize = 12.sp, color = colors.textPrimary)
                                        }
                                        Row(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(colors.surface2)
                                                .clickable { onRefresh() }
                                                .padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(Icons.Rounded.Refresh, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(3.dp))
                                            Text(stringResource(R.string.subsonic_shuffle_refresh), fontSize = 12.sp, color = colors.textPrimary)
                                        }
                                        Row(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(colors.accent)
                                                .clickable { onPlayTracks(state.randomTracks, 0, randomQueueLabel) }
                                                .padding(horizontal = 11.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(Icons.Rounded.Shuffle, contentDescription = null, tint = colors.onAccent, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(3.dp))
                                            Text(stringResource(R.string.common_play), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.onAccent)
                                        }
                                    }
                                }
                            }
                            itemsIndexed(state.randomTracks, key = { _, t -> t.path }) { idx, track ->
                                val isSel = selectedPaths.contains(track.path)
                                val isCur = currentTrackPath == track.path
                                Box(modifier = Modifier.animateItem()) {
                                    TrackRowItem(
                                        track = track,
                                        isCurrent = isCur,
                                        isPlaying = isPlaying && isCur,
                                        isDownloaded = downloadsByPath.containsKey(track.path),
                                        selectionMode = multiSelect,
                                        isSelected = isSel,
                                        onClick = {
                                            if (multiSelect) {
                                                if (isSel) selectedPaths.remove(track.path) else selectedPaths.add(track.path)
                                            } else {
                                                onPlayTracks(state.randomTracks, idx, randomQueueLabel)
                                            }
                                        },
                                        onLongClick = {
                                            if (!multiSelect) {
                                                multiSelect = true
                                                selectedPaths.clear()
                                                selectedPaths.add(track.path)
                                            }
                                        },
                                        onMoreClick = { onTrackMenu(track) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            }
        }

        AnimatedVisibility(
            visible = multiSelect,
            enter = slideInVertically(tween(220, easing = SonifyMotion.DecelEasing)) { it } + fadeIn(tween(180)),
            exit = slideOutVertically(tween(180, easing = SonifyMotion.DecelEasing)) { it } + fadeOut(tween(140)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = bottomPadding + 6.dp),
        ) {
            val activeList = when (state.selectedTab) {
                SubsonicTab.STARRED -> state.starredTracks
                SubsonicTab.RANDOM -> state.randomTracks
                else -> emptyList()
            }
            val selectedTracks = activeList.filter { it.path in selectedPaths }
            BatchSelectionBar(
                selectedCount = selectedTracks.size,
                totalCount = activeList.size,
                hasRemoteSelected = selectedTracks.isNotEmpty(),
                showRemoveFromPlaylist = false,
                onToggleSelectAll = {
                    if (selectedPaths.size >= activeList.size) selectedPaths.clear()
                    else {
                        selectedPaths.clear()
                        selectedPaths.addAll(activeList.map { it.path })
                    }
                },
                onBatchAddToPlaylist = {
                    onBatchAddToPlaylist(selectedTracks)
                    multiSelect = false
                    selectedPaths.clear()
                },
                onBatchDownload = {
                    onDownloadTracks(selectedTracks)
                    multiSelect = false
                    selectedPaths.clear()
                },
                onBatchRemoveFromPlaylist = null,
                onExit = {
                    multiSelect = false
                    selectedPaths.clear()
                },
            )
        }
    }
    }
    }
    }
    }
}

@Composable
private fun FolderPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalHiFiColors.current
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) colors.surface3 else colors.surface1)
            .border(
                1.dp,
                if (selected) colors.accent.copy(alpha = 0.55f) else colors.hairline,
                RoundedCornerShape(8.dp),
            )
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.Folder,
            contentDescription = null,
            tint = if (selected) colors.accent else colors.textMuted,
            modifier = Modifier.size(13.dp),
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            color = if (selected) colors.textPrimary else colors.textSecondary,
        )
    }
}

@Composable
private fun SubsonicAlbumGrid(
    serverId: Long,
    albums: List<SubsonicAlbum>,
    isLoadingMore: Boolean,
    hasMore: Boolean,
    onLoadMore: () -> Unit,
    onOpenAlbum: (SubsonicAlbum) -> Unit,
    bottomPadding: Dp,
) {
    val colors = LocalHiFiColors.current
    if (albums.isEmpty()) {
        EmptyRemoteHint(stringResource(R.string.subsonic_empty_albums))
        return
    }
    val gridState = rememberLazyGridState()
    val shouldLoadMore by remember(albums.size, hasMore, isLoadingMore) {
        derivedStateOf {
            val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            hasMore && !isLoadingMore && albums.isNotEmpty() && lastVisible >= albums.size - 6
        }
    }
    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) onLoadMore()
    }

    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 8.dp,
            bottom = bottomPadding + 16.dp,
        ),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(albums, key = { it.id }) { album ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .pressScale(0.96f)
                    .clickable { onOpenAlbum(album) }
            ) {
                CoverSquare(
                    coverPath = album.coverUri(serverId),
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f),
                    cornerDp = 8,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = album.name,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val sub = listOfNotNull(
                    album.artist.takeIf { it.isNotBlank() },
                    album.songCount.takeIf { it > 0 }?.let { stringResource(R.string.common_tracks_short, it) },
                ).joinToString(" · ")
                Text(
                    text = sub,
                    fontSize = 12.sp,
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (isLoadingMore) {
            item(span = { GridItemSpan(2) }) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        color = colors.accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SubsonicSearchContent(
    server: SubsonicServerEntity,
    state: SubsonicBrowseUiState,
    currentTrackPath: String?,
    isPlaying: Boolean = false,
    downloadsByPath: Map<String, DownloadedTrackEntity>,
    onQueryChange: (String) -> Unit,
    onCloseSearch: () -> Unit,
    onOpenAlbum: (SubsonicAlbum) -> Unit,
    onOpenArtist: (SubsonicArtist) -> Unit,
    onPlayTracks: (List<TrackEntity>, Int) -> Unit,
    onTrackMenu: (TrackEntity) -> Unit,
    bottomPadding: Dp,
) {
    val colors = LocalHiFiColors.current
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = onQueryChange,
                placeholder = { Text(stringResource(R.string.subsonic_search_hint, server.name), fontSize = 13.sp) },
                leadingIcon = {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = colors.textSecondary)
                },
                trailingIcon = {
                    IconButton(onClick = {
                        if (state.searchQuery.isNotEmpty()) onQueryChange("") else onCloseSearch()
                    }) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.subsonic_close_search),
                            tint = colors.textSecondary,
                        )
                    }
                },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.accent,
                    unfocusedBorderColor = colors.hairline,
                    focusedTextColor = colors.textPrimary,
                    unfocusedTextColor = colors.textPrimary,
                    cursorColor = colors.accent,
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (state.isSearching) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = colors.accent, strokeWidth = 2.5.dp)
            }
            return
        }

        state.searchError?.let { err ->
            EmptyRemoteHint(err)
            return
        }

        if (state.searchQuery.isBlank()) {
            EmptyRemoteHint(stringResource(R.string.subsonic_search_prompt))
            return
        }

        val res = state.searchResult
        if (state.searchTracks.isEmpty() && res.albums.isEmpty() && res.artists.isEmpty()) {
            EmptyRemoteHint(stringResource(R.string.subsonic_search_empty, state.searchQuery))
            return
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = bottomPadding + 16.dp),
        ) {
            if (res.artists.isNotEmpty()) {
                item(key = "s_artists_h") {
                    Text(
                        text = stringResource(R.string.subsonic_search_artists, res.artists.size),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textSecondary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                item(key = "s_artists_row") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(res.artists, key = { it.id }) { artist ->
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(colors.surface2)
                                    .clickable { onOpenArtist(artist) }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.Person, contentDescription = null, tint = colors.accent, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(artist.name, fontSize = 13.sp, color = colors.textPrimary)
                            }
                        }
                    }
                }
            }

            if (res.albums.isNotEmpty()) {
                item(key = "s_albums_h") {
                    Text(
                        text = stringResource(R.string.subsonic_search_albums, res.albums.size),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textSecondary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                item(key = "s_albums_row") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(res.albums, key = { it.id }) { album ->
                            Column(
                                modifier = Modifier
                                    .width(116.dp)
                                    .clickable { onOpenAlbum(album) }
                            ) {
                                CoverSquare(
                                    coverPath = album.coverUri(server.id),
                                    modifier = Modifier.size(116.dp),
                                    cornerDp = 8,
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = album.name,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = album.artist,
                                    fontSize = 11.sp,
                                    color = colors.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            if (state.searchTracks.isNotEmpty()) {
                item(key = "s_songs_h") {
                    Text(
                        text = stringResource(R.string.subsonic_search_songs, state.searchTracks.size),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textSecondary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                itemsIndexed(state.searchTracks, key = { _, t -> t.path }) { idx, track ->
                    val isCur = currentTrackPath == track.path
                    TrackRowItem(
                        track = track,
                        isCurrent = isCur,
                        isPlaying = isPlaying && isCur,
                        isDownloaded = downloadsByPath.containsKey(track.path),
                        onClick = { onPlayTracks(state.searchTracks, idx) },
                        onMoreClick = { onTrackMenu(track) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SubsonicAlbumDetailScreen(
    title: String,
    subtitle: String,
    coverPath: String?,
    tracks: List<TrackEntity>,
    isLoading: Boolean,
    error: String?,
    currentTrackPath: String?,
    isPlaying: Boolean = false,
    downloadsByPath: Map<String, DownloadedTrackEntity>,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onPlay: (List<TrackEntity>, Int) -> Unit,
    onShufflePlay: (List<TrackEntity>) -> Unit,
    onTrackMenu: (TrackEntity) -> Unit,
    onBatchAddToPlaylist: (List<TrackEntity>) -> Unit,
    onDownloadTracks: (List<TrackEntity>) -> Unit,
    bottomPadding: Dp,
) {
    val colors = LocalHiFiColors.current
    var multiSelect by remember { mutableStateOf(false) }
    val selectedPaths = remember { mutableStateListOf<String>() }

    val downloadedCount = remember(tracks, downloadsByPath) {
        tracks.count { downloadsByPath.containsKey(it.path) }
    }
    val allDownloaded = tracks.isNotEmpty() && downloadedCount >= tracks.size

    BackHandler(enabled = multiSelect) {
        multiSelect = false
        selectedPaths.clear()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = {
                    if (multiSelect) {
                        multiSelect = false
                        selectedPaths.clear()
                    } else onBack()
                }) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.common_back),
                        tint = colors.textPrimary,
                    )
                }
                Text(
                    text = title,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (tracks.isNotEmpty()) {
                    IconButton(onClick = {
                        multiSelect = !multiSelect
                        if (!multiSelect) selectedPaths.clear()
                    }) {
                        Icon(
                            imageVector = Icons.Rounded.Checklist,
                            contentDescription = stringResource(R.string.subsonic_batch_select),
                            tint = if (multiSelect) colors.accent else colors.textPrimary,
                        )
                    }
                }
            }

            if (isLoading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.accent, strokeWidth = 2.5.dp)
                }
                return@Column
            }

            if (error != null) {
                SubsonicErrorState(message = error, onRetry = onRetry, onManageAccount = null)
                return@Column
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = bottomPadding + if (multiSelect) 118.dp else 16.dp),
            ) {
                item(key = "detail_header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CoverSquare(
                            coverPath = coverPath,
                            modifier = Modifier.size(96.dp),
                            cornerDp = 10,
                        )
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = title,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(text = subtitle, fontSize = 12.sp, color = colors.textSecondary)
                            if (tracks.isNotEmpty()) {
                                Spacer(Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(colors.accent)
                                            .clickable { onPlay(tracks, 0) }
                                            .padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = colors.onAccent, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(3.dp))
                                        Text(stringResource(R.string.common_play), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.onAccent)
                                    }
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(colors.surface2)
                                            .clickable { onShufflePlay(tracks) }
                                            .padding(horizontal = 10.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(Icons.Rounded.Shuffle, contentDescription = null, tint = colors.textPrimary, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(3.dp))
                                        Text(stringResource(R.string.common_shuffle), fontSize = 12.sp, color = colors.textPrimary)
                                    }
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(
                                                if (allDownloaded) colors.exclusiveGreen.copy(alpha = 0.16f)
                                                else colors.surface2
                                            )
                                            .clickable { onDownloadTracks(tracks) }
                                            .padding(horizontal = 10.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = if (allDownloaded) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
                                            contentDescription = stringResource(R.string.subsonic_download_album),
                                            tint = if (allDownloaded) colors.exclusiveGreen else colors.textPrimary,
                                            modifier = Modifier.size(15.dp),
                                        )
                                        Spacer(Modifier.width(3.dp))
                                        Text(
                                            text = stringResource(if (allDownloaded) R.string.common_downloaded else R.string.common_download),
                                            fontSize = 12.sp,
                                            color = if (allDownloaded) colors.exclusiveGreen else colors.textPrimary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                itemsIndexed(tracks, key = { _, t -> t.path }) { idx, track ->
                    val isSel = selectedPaths.contains(track.path)
                    val isCur = currentTrackPath == track.path
                    Box(modifier = Modifier.animateItem()) {
                        TrackRowItem(
                            track = track,
                            isCurrent = isCur,
                            isPlaying = isPlaying && isCur,
                            isDownloaded = downloadsByPath.containsKey(track.path),
                            selectionMode = multiSelect,
                            isSelected = isSel,
                            onClick = {
                                if (multiSelect) {
                                    if (isSel) selectedPaths.remove(track.path) else selectedPaths.add(track.path)
                                } else {
                                    onPlay(tracks, idx)
                                }
                            },
                            onLongClick = {
                                if (!multiSelect) {
                                    multiSelect = true
                                    selectedPaths.clear()
                                    selectedPaths.add(track.path)
                                }
                            },
                            onMoreClick = { onTrackMenu(track) },
                        )
                    }
                }
            }
        }

        if (multiSelect) {
            val selectedTracks = tracks.filter { it.path in selectedPaths }
            BatchSelectionBar(
                selectedCount = selectedTracks.size,
                totalCount = tracks.size,
                hasRemoteSelected = selectedTracks.isNotEmpty(),
                showRemoveFromPlaylist = false,
                onToggleSelectAll = {
                    if (selectedPaths.size >= tracks.size) selectedPaths.clear()
                    else {
                        selectedPaths.clear()
                        selectedPaths.addAll(tracks.map { it.path })
                    }
                },
                onBatchAddToPlaylist = {
                    onBatchAddToPlaylist(selectedTracks)
                    multiSelect = false
                    selectedPaths.clear()
                },
                onBatchDownload = {
                    onDownloadTracks(selectedTracks)
                    multiSelect = false
                    selectedPaths.clear()
                },
                onBatchRemoveFromPlaylist = null,
                onExit = {
                    multiSelect = false
                    selectedPaths.clear()
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = bottomPadding + 6.dp),
            )
        }
    }
}

@Composable
private fun SubsonicArtistDetail(
    server: SubsonicServerEntity,
    artist: SubsonicArtist,
    albums: List<SubsonicAlbum>,
    isLoading: Boolean,
    error: String?,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onOpenAlbum: (SubsonicAlbum) -> Unit,
    bottomPadding: Dp,
) {
    val colors = LocalHiFiColors.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.common_back),
                    tint = colors.textPrimary,
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = artist.name,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(
                        R.string.common_albums_count,
                        albums.size.takeIf { it > 0 } ?: artist.albumCount,
                    ),
                    fontSize = 11.sp,
                    color = colors.textSecondary,
                )
            }
        }

        if (isLoading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = colors.accent, strokeWidth = 2.5.dp)
            }
            return
        }
        if (error != null) {
            SubsonicErrorState(message = error, onRetry = onRetry, onManageAccount = null)
            return
        }

        SubsonicAlbumGrid(
            serverId = server.id,
            albums = albums,
            isLoadingMore = false,
            hasMore = false,
            onLoadMore = {},
            onOpenAlbum = onOpenAlbum,
            bottomPadding = bottomPadding,
        )
    }
}

@Composable
private fun SubsonicErrorState(
    message: String,
    onRetry: () -> Unit,
    onManageAccount: (() -> Unit)?,
) {
    val colors = LocalHiFiColors.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Rounded.CloudOff,
            contentDescription = null,
            tint = colors.danger.copy(alpha = 0.85f),
            modifier = Modifier.size(48.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.subsonic_connect_failed_title),
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.textPrimary,
        )
        Spacer(Modifier.height(6.dp))
        Text(text = message, fontSize = 12.sp, color = colors.textSecondary)
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(colors.accent)
                    .clickable { onRetry() }
                    .padding(horizontal = 20.dp, vertical = 10.dp)
            ) {
                Text(
                    stringResource(R.string.subsonic_retry_connect),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onAccent,
                )
            }
            if (onManageAccount != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(colors.surface2)
                        .clickable { onManageAccount() }
                        .padding(horizontal = 18.dp, vertical = 10.dp)
                ) {
                    Text(
                        stringResource(R.string.subsonic_check_account),
                        fontSize = 13.sp,
                        color = colors.textPrimary,
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyRemoteHint(message: String) {
    val colors = LocalHiFiColors.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Rounded.Album, contentDescription = null, tint = colors.textMuted, modifier = Modifier.size(40.dp))
            Spacer(Modifier.height(10.dp))
            Text(message, fontSize = 13.sp, color = colors.textSecondary)
        }
    }
}
