package com.playx.player.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.WifiFind
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import com.playx.player.network.DiscoveredServer
import com.playx.player.network.NetworkEntry
import com.playx.player.network.NetworkProtocol
import com.playx.player.network.NetworkServerConfig
import com.playx.player.ui.theme.GravitBorderSubtle
import com.playx.player.ui.theme.GravitElevated
import com.playx.player.ui.theme.GravitSystemRed
import com.playx.player.ui.theme.GravitTextMuted
import com.playx.player.ui.theme.GravitTextPrimary
import com.playx.player.ui.theme.GravitTextSecondaryAccessible
import com.playx.player.ui.theme.GravitTitanium
import com.playx.player.ui.theme.GxTokens
import com.playx.player.ui.theme.GxType
import com.playx.player.ui.theme.LocalGravitColors
import kotlinx.coroutines.launch

@Composable
fun NetworkSharesSectionCard(
    servers: List<NetworkServerConfig>,
    onOpenAddServer: () -> Unit,
    onBrowseServer: (NetworkServerConfig) -> Unit,
    onDeleteServer: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    GravitBentoCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("network_shares_section"),
        fillColor = LocalGravitColors.current.surface
    ) {
        Column(modifier = Modifier.padding(GxTokens.Spacing.s16)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Dns,
                        contentDescription = null,
                        tint = GravitTextPrimary,
                        modifier = Modifier.size(GxTokens.Size.iconMedium)
                    )
                    Column {
                        Text(
                            text = "Network shares",
                            style = GxType.Headline,
                            color = GravitTextPrimary
                        )
                        Text(
                            text = "SMB v2/v3, WebDAV, and DLNA",
                            style = GxType.Footnote,
                            color = GravitTextSecondaryAccessible
                        )
                    }
                }
                GravitPillButton(
                    text = "Add server",
                    icon = Icons.Outlined.Add,
                    primary = false,
                    modifier = Modifier.testTag("add_server_button"),
                    onClick = onOpenAddServer
                )
            }

            if (servers.isEmpty()) {
                Spacer(Modifier.height(GxTokens.Spacing.s8))
                Text(
                    text = "No network servers saved yet.",
                    style = GxType.Footnote,
                    color = GravitTextSecondaryAccessible
                )
            } else {
                Spacer(Modifier.height(GxTokens.Spacing.s12))
                servers.forEachIndexed { idx, srv ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                            .clip(RoundedCornerShape(GxTokens.Radius.card))
                            .clickable { onBrowseServer(srv) }
                            .padding(vertical = GxTokens.Spacing.s6),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${srv.name} · ${srv.protocol.label}",
                                style = GxType.Subhead.copy(fontWeight = FontWeight.Medium),
                                color = GravitTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = srv.displayAddress(),
                                style = GxType.Footnote,
                                color = GravitTextSecondaryAccessible,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = { onDeleteServer(srv.id) },
                            modifier = Modifier.defaultMinSize(
                                minWidth = GxTokens.Size.touchTargetAndroid,
                                minHeight = GxTokens.Size.touchTargetAndroid
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = "Remove ${srv.name}",
                                tint = GravitTextSecondaryAccessible,
                                modifier = Modifier.size(GxTokens.Size.iconMedium)
                            )
                        }
                    }
                    if (idx < servers.lastIndex) {
                        HorizontalDivider(
                            thickness = GxTokens.Spacing.hairline,
                            color = GravitBorderSubtle
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AddNetworkServerSheet(
    onDiscover: suspend () -> List<DiscoveredServer>,
    onSaveServer: (NetworkServerConfig, String) -> Unit,
    onDismiss: () -> Unit
) {
    GravitModalSheet(
        onDismiss = onDismiss,
        title = "Add server",
        subtitle = "Connect to SMB (v2/v3), WebDAV, or DLNA on your network"
    ) {
        AddNetworkServerContent(
            onDiscover = onDiscover,
            onSaveServer = onSaveServer,
            cardFill = gravitSheetCardFill()
        )
    }
}

@Composable
fun AddNetworkServerContent(
    onDiscover: suspend () -> List<DiscoveredServer>,
    onSaveServer: (NetworkServerConfig, String) -> Unit,
    cardFill: androidx.compose.ui.graphics.Color = LocalGravitColors.current.surface,
    modifier: Modifier = Modifier
) {
    var selectedProto by remember { mutableStateOf(NetworkProtocol.SMB) }
    var name by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    var portText by remember { mutableStateOf(NetworkProtocol.SMB.defaultPort.toString()) }
    var share by remember { mutableStateOf("") }
    var useTls by remember { mutableStateOf(false) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    var discovering by remember { mutableStateOf(false) }
    var discovered by remember { mutableStateOf<List<DiscoveredServer>>(emptyList()) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        discovering = true
        discovered = runCatching { onDiscover() }.getOrDefault(emptyList())
        discovering = false
    }

    Column(
        modifier = modifier
            .semantics { testTagsAsResourceId = true }
            .testTag("add_server_sheet"),
        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
    ) {
        GravitBentoCard(fillColor = cardFill) {
                Column(
                    modifier = Modifier.padding(GxTokens.Spacing.s12),
                    verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s6)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.WifiFind,
                                contentDescription = null,
                                tint = GravitTextPrimary,
                                modifier = Modifier.size(GxTokens.Size.iconMedium)
                            )
                            Text(
                                text = if (discovering) "Scanning local network…" else "Discovered servers",
                                style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold),
                                color = GravitTextPrimary
                            )
                        }
                        GravitPillButton(
                            text = "Scan",
                            icon = Icons.Outlined.Refresh,
                            primary = false,
                            onClick = {
                                scope.launch {
                                    discovering = true
                                    discovered = runCatching { onDiscover() }.getOrDefault(emptyList())
                                    discovering = false
                                }
                            }
                        )
                    }
                    if (discovered.isEmpty() && !discovering) {
                        Text(
                            text = "No servers found yet. Enter details below.",
                            style = GxType.Footnote,
                            color = GravitTextSecondaryAccessible
                        )
                    } else {
                        discovered.forEach { srv ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(GxTokens.Radius.card))
                                    .background(GravitElevated)
                                    .clickable {
                                        selectedProto = srv.protocol
                                        name = srv.name
                                        host = srv.host
                                        portText = srv.port.toString()
                                        share = srv.share
                                        useTls = srv.useTls
                                        errorMsg = null
                                    }
                                    .padding(GxTokens.Spacing.s12),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${srv.name} (${srv.protocol.label})",
                                        style = GxType.Subhead,
                                        color = GravitTextPrimary
                                    )
                                    Text(
                                        text = "${srv.host}:${srv.port}",
                                        style = GxType.Footnote,
                                        color = GravitTextSecondaryAccessible
                                    )
                                }
                                Text(
                                    text = "Use",
                                    style = GxType.Footnote.copy(fontWeight = FontWeight.SemiBold),
                                    color = GravitTextPrimary
                                )
                            }
                        }
                    }
                }
            }

            GravitSegmentedPill(
                tabs = NetworkProtocol.entries.map {
                    when (it) {
                        NetworkProtocol.SMB -> "SMB"
                        NetworkProtocol.WEBDAV -> "WebDAV"
                        NetworkProtocol.DLNA -> "DLNA"
                    }
                },
                selectedIndex = NetworkProtocol.entries.indexOf(selectedProto).coerceAtLeast(0),
                onSelect = { idx ->
                    val next = NetworkProtocol.entries[idx]
                    selectedProto = next
                    portText = next.resolvedDefaultPort(useTls).toString()
                },
                modifier = Modifier.testTag("add_server_protocol_selector")
            )

            GravitBentoCard(fillColor = cardFill) {
                Column(
                    modifier = Modifier.padding(GxTokens.Spacing.s12),
                    verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                ) {
                    GravitTextField(
                        value = name,
                        onValueChange = { name = it },
                        placeholder = "Display name (e.g. Living Room NAS)",
                        fillColor = GravitElevated,
                        modifier = Modifier.testTag("add_server_name_input")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)) {
                        GravitTextField(
                            value = host,
                            onValueChange = { host = it; errorMsg = null },
                            placeholder = "Host or IP (192.168.1.50)",
                            fillColor = GravitElevated,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("add_server_host_input")
                        )
                        GravitTextField(
                            value = portText,
                            onValueChange = { portText = it.filter { ch -> ch.isDigit() } },
                            placeholder = "Port",
                            fillColor = GravitElevated,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            showClearButton = false,
                            modifier = Modifier.weight(0.38f)
                        )
                    }
                    GravitTextField(
                        value = share,
                        onValueChange = { share = it },
                        placeholder = when (selectedProto) {
                            NetworkProtocol.SMB -> "Share name (e.g. Media)"
                            NetworkProtocol.WEBDAV -> "Base path (e.g. /webdav)"
                            NetworkProtocol.DLNA -> "Control URL (auto-filled by discovery)"
                        },
                        fillColor = GravitElevated,
                        modifier = Modifier.testTag("add_server_share_input")
                    )
                    if (selectedProto == NetworkProtocol.WEBDAV) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Use HTTPS (TLS)",
                                style = GxType.Subhead,
                                color = GravitTextPrimary
                            )
                            GravitMonochromeSwitch(
                                checked = useTls,
                                onCheckedChange = {
                                    useTls = it
                                    portText = selectedProto.resolvedDefaultPort(it).toString()
                                }
                            )
                        }
                    }
                    if (selectedProto != NetworkProtocol.DLNA) {
                        GravitTextField(
                            value = username,
                            onValueChange = { username = it },
                            placeholder = "Username (optional)",
                            fillColor = GravitElevated
                        )
                        GravitTextField(
                            value = password,
                            onValueChange = { password = it },
                            placeholder = "Password (encrypted in Android Keystore)",
                            fillColor = GravitElevated,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                        )
                    }
                }
            }

            if (errorMsg != null) {
                Text(
                    text = errorMsg!!,
                    style = GxType.Footnote,
                    color = GravitSystemRed
                )
            }

            GravitPillButton(
                text = "Save server",
                primary = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("save_network_server_button"),
                onClick = {
                    val cleanHost = host.trim()
                    if (cleanHost.isEmpty()) {
                        errorMsg = "Enter a server host or IP address."
                        return@GravitPillButton
                    }
                    val parsedPort = portText.trim().toIntOrNull()
                        ?: selectedProto.resolvedDefaultPort(useTls)
                    val cfg = NetworkServerConfig(
                        id = NetworkServerConfig.newId(),
                        name = name.trim().ifBlank { cleanHost },
                        protocol = selectedProto,
                        host = cleanHost,
                        port = parsedPort,
                        share = share.trim(),
                        useTls = useTls,
                        username = username.trim()
                    )
                    onSaveServer(cfg, password)
                }
            )
    }
}

@Composable
fun NetworkShareBrowserSheet(
    server: NetworkServerConfig,
    onBrowse: suspend (NetworkServerConfig, String) -> Result<List<NetworkEntry>>,
    onStreamVideo: (title: String, streamUrl: String) -> Unit,
    onDismiss: () -> Unit
) {
    val stack = remember(server.id) { mutableStateListOf(server.name to "") }
    GravitModalSheet(
        onDismiss = onDismiss,
        title = server.name,
        subtitle = stack.joinToString(" / ") { it.first }
    ) {
        NetworkShareBrowserContent(
            server = server,
            stack = stack,
            onBrowse = onBrowse,
            onStreamVideo = onStreamVideo
        )
    }
}

@Composable
fun NetworkShareBrowserContent(
    server: NetworkServerConfig,
    stack: androidx.compose.runtime.snapshots.SnapshotStateList<Pair<String, String>> = remember(server.id) {
        mutableStateListOf(server.name to "")
    },
    onBrowse: suspend (NetworkServerConfig, String) -> Result<List<NetworkEntry>>,
    onStreamVideo: (title: String, streamUrl: String) -> Unit,
    rowFill: androidx.compose.ui.graphics.Color = GravitElevated,
    modifier: Modifier = Modifier
) {
    var loading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var entries by remember { mutableStateOf<List<NetworkEntry>>(emptyList()) }
    val scope = rememberCoroutineScope()

    fun loadAt(pathOrId: String) {
        scope.launch {
            loading = true
            errorMsg = null
            onBrowse(server, pathOrId)
                .onSuccess { entries = it }
                .onFailure { errorMsg = it.localizedMessage ?: "Unable to connect to ${server.name}." }
            loading = false
        }
    }

    LaunchedEffect(server.id, stack.size) {
        loadAt(stack.last().second)
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s10)
    ) {
            if (stack.size > 1) {
                GravitNavBackButton(
                    contentDescription = "Back",
                    onClick = {
                        if (stack.size > 1) stack.removeAt(stack.lastIndex)
                    }
                )
            }
            when {
                loading -> {
                    repeat(3) { GravitSkeletonRow() }
                }
                errorMsg != null -> {
                    GravitBentoCard(fillColor = rowFill) {
                        Column(
                            modifier = Modifier.padding(GxTokens.Spacing.s16),
                            verticalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s8)
                        ) {
                            Text(errorMsg!!, style = GxType.Subhead, color = GravitTextPrimary)
                            GravitPillButton(
                                text = "Try again",
                                primary = true,
                                onClick = { loadAt(stack.last().second) }
                            )
                        }
                    }
                }
                entries.isEmpty() -> {
                    Text(
                        text = "No folders or playable videos here.",
                        style = GxType.Subhead,
                        color = GravitTextSecondaryAccessible
                    )
                }
                else -> {
                    entries.forEach { entry ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = GxTokens.Size.touchTargetAndroid)
                                .clip(RoundedCornerShape(GxTokens.Radius.card))
                                .background(rowFill)
                                .clickable {
                                    if (entry.isDir) {
                                        stack.add(entry.name to entry.pathOrId)
                                    } else {
                                        onStreamVideo(entry.name, entry.streamUrl)
                                    }
                                }
                                .padding(horizontal = GxTokens.Spacing.s12, vertical = GxTokens.Spacing.s10),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(GxTokens.Spacing.s12)
                        ) {
                            Icon(
                                imageVector = if (entry.isDir) Icons.Outlined.Folder else Icons.Outlined.Movie,
                                contentDescription = null,
                                tint = GravitTextPrimary,
                                modifier = Modifier.size(GxTokens.Size.iconMedium)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.name,
                                    style = GxType.Subhead,
                                    color = GravitTextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (!entry.isDir && entry.sizeBytes > 0L) {
                                    Text(
                                        text = "${(entry.sizeBytes / (1024L * 1024L)).coerceAtLeast(1)} MB",
                                        style = GxType.Footnote,
                                        color = GravitTextMuted
                                    )
                                }
                            }
                        }
                    }
                }
            }
    }
}
