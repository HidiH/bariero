/*
 * Bariero, ein Fork von Blokada 5.
 * Teile davon: Copyright © 2021, 2022 Blocka AB. All rights reserved.
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package de.hidi.bariero.ui

import android.annotation.SuppressLint
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RawRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.hidi.bariero.AppGraph
import de.hidi.bariero.BuildConfig
import de.hidi.bariero.R
import de.hidi.bariero.core.Backup
import de.hidi.bariero.core.Settings
import de.hidi.bariero.core.ThemeMode
import de.hidi.bariero.data.DnsServers
import de.hidi.bariero.data.Journal
import de.hidi.bariero.data.SafeState
import de.hidi.bariero.data.createBackup
import de.hidi.bariero.data.readTextUpTo
import de.hidi.bariero.vpn.DnsEngine
import de.hidi.bariero.vpn.RefreshJob
import de.hidi.bariero.vpn.TileToggle
import de.hidi.bariero.vpn.TunnelState
import java.io.IOException
import java.text.DateFormat
import java.time.LocalDate
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(graph: AppGraph, open: (Screen) -> Unit) {
    val context = LocalContext.current
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    val dns by graph.engine.status.collectAsStateWithLifecycle()
    val messages = LocalMessages.current
    var askClear by rememberSaveable { mutableStateOf(false) }

    ScreenList(title = stringResource(R.string.tab_settings)) {
        item {
            SectionTitle(stringResource(R.string.settings_dns))
            Panel {
                SettingRow(
                    title = stringResource(R.string.dns_title), text = dnsName(settings, dns.detour),
                    icon = R.drawable.ic_dns, onClick = { open(Screen.DNS) },
                )
                SwitchRow(
                    title = stringResource(R.string.settings_local_names), text = stringResource(R.string.settings_local_names_text),
                    checked = settings.localNames, onChange = { on -> graph.settings.update { it.copy(localNames = on) } },
                )
            }
        }
        item {
            SectionTitle(stringResource(R.string.settings_backup))
            BackupPanel(graph)
        }
        item {
            SectionTitle(stringResource(R.string.settings_reliability))
            Panel {
                val missing = rememberSafeguards(graph).count { it.value == SafeState.MISSING }
                SettingRow(
                    title = stringResource(R.string.settings_keep_running),
                    text = if (missing == 0) stringResource(R.string.settings_keep_running_text)
                    else pluralStringResource(R.plurals.safe_notice_title, missing, missing),
                    icon = if (missing == 0) R.drawable.ic_shield else R.drawable.ic_warning,
                    onClick = { open(Screen.RELIABILITY) },
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) SettingRow(
                    title = stringResource(R.string.settings_tile), text = stringResource(R.string.settings_tile_text),
                    onClick = { requestTile(context) }, trailing = {},
                )
                SwitchRow(
                    title = stringResource(R.string.settings_wifi_only), text = stringResource(R.string.settings_wifi_only_text),
                    checked = settings.wifiOnly,
                    onChange = { on ->
                        graph.settings.update { it.copy(wifiOnly = on) }
                        RefreshJob.schedule(context, on)
                    },
                )
            }
        }
        item {
            SectionTitle(stringResource(R.string.settings_look))
            Panel {
                Column(Modifier.padding(16.dp)) {
                    Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.bodyLarge)
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                        ThemeMode.entries.forEachIndexed { i, mode ->
                            SegmentedButton(
                                settings.theme == mode, { graph.settings.update { it.copy(theme = mode) } },
                                SegmentedButtonDefaults.itemShape(i, ThemeMode.entries.size),
                            ) {
                                Text(
                                    stringResource(
                                        when (mode) {
                                            ThemeMode.SYSTEM -> R.string.theme_system
                                            ThemeMode.LIGHT -> R.string.theme_light
                                            ThemeMode.DARK -> R.string.theme_dark
                                        },
                                    ),
                                )
                            }
                        }
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) SwitchRow(
                    title = stringResource(R.string.settings_dynamic), text = stringResource(R.string.settings_dynamic_text),
                    checked = settings.dynamicColor, onChange = { on -> graph.settings.update { it.copy(dynamicColor = on) } },
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) SettingRow(
                    title = stringResource(R.string.settings_language),
                    onClick = { context.openOrIgnore(Intent(AndroidSettings.ACTION_APP_LOCALE_SETTINGS, packageUri(context))) },
                )
            }
        }
        item {
            SectionTitle(stringResource(R.string.settings_more))
            Panel {
                SwitchRow(
                    title = stringResource(R.string.settings_automation), text = stringResource(R.string.settings_automation_text),
                    checked = settings.automation, onChange = { on -> graph.settings.update { it.copy(automation = on) } },
                )
                SettingRow(
                    title = stringResource(R.string.settings_clear), text = stringResource(R.string.settings_clear_text),
                    onClick = { askClear = true }, trailing = {},
                )
                SettingRow(
                    title = stringResource(R.string.settings_journal), text = stringResource(R.string.settings_journal_text),
                    onClick = { shareJournal(context) }, trailing = {},
                )
                SettingRow(title = stringResource(R.string.about_title), text = BuildConfig.VERSION_NAME, onClick = { open(Screen.ABOUT) })
            }
        }
    }

    if (askClear) {
        val cleared = stringResource(R.string.message_cleared)
        AlertDialog(
            onDismissRequest = { askClear = false },
            title = { Text(stringResource(R.string.settings_clear)) },
            text = { Text(stringResource(R.string.settings_clear_question)) },
            confirmButton = {
                TextButton(onClick = {
                    graph.stats.clear()
                    askClear = false
                    messages.show(cleared)
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = { TextButton({ askClear = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

/** Antwortet der DNS-Server nicht, oder springt der des Netzes fuer ihn ein? */
@Composable
fun DnsNotice(graph: AppGraph, choose: (() -> Unit)?) {
    val dns by graph.engine.status.collectAsStateWithLifecycle()
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    val loss = if (DnsServers.filters(settings)) " " + stringResource(R.string.notice_dns_filters) else ""
    val lists = if (settings.isPaused(System.currentTimeMillis())) "" else " " + stringResource(R.string.notice_detour_lists)
    val back = stringResource(R.string.notice_detour_action)
    val detour = stringResource(R.string.action_network_dns)
    val takeDetour = { graph.engine.takeDetour(dns.offer) }
    when {
        dns.trouble && dns.detour -> NoticeCard(
            stringResource(R.string.notice_dns_both_title), stringResource(R.string.notice_dns_both_text), back, graph.engine::endDetour,
        )
        dns.portal -> NoticeCard(
            stringResource(R.string.notice_portal_title),
            stringResource(R.string.notice_portal_text) + if (dns.canDetour) " " + stringResource(R.string.notice_portal_detour) + loss else "",
            if (dns.canDetour) detour else null, takeDetour,
        )
        dns.trouble -> NoticeCard(
            stringResource(R.string.notice_dns_title),
            if (dns.canDetour) stringResource(R.string.notice_dns_offer) + loss else stringResource(R.string.notice_dns_text),
            if (choose != null) stringResource(R.string.notice_dns_action) else if (dns.canDetour) detour else null,
            choose ?: takeDetour,
            second = if (choose != null && dns.canDetour) detour else null,
            onSecond = takeDetour,
        )
        dns.detour -> NoticeCard(
            stringResource(R.string.notification_detour),
            stringResource(R.string.notice_detour_text) + lists + loss,
            back, graph.engine::endDetour,
        )
    }
}

@Composable
private fun dnsName(settings: Settings, detour: Boolean): String {
    val server = DnsServers.find(settings.dns) ?: DnsServers.default
    if (detour) return stringResource(R.string.dns_detour, if (settings.dns == Settings.CUSTOM_DNS) settings.customDns else server.name)
    if (settings.dns == Settings.NETWORK_DNS) return stringResource(R.string.dns_network)
    if (settings.dns == Settings.CUSTOM_DNS) return settings.customDns
    val encrypted = server.https != null && (settings.encryptDns || !server.plain)
    return server.name + " · " + stringResource(if (encrypted) R.string.dns_encrypted else R.string.dns_plain)
}

@Composable
private fun BackupPanel(graph: AppGraph) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val messages = LocalMessages.current
    val saved = stringResource(R.string.message_backup_saved)
    val failed = stringResource(R.string.message_backup_failed)
    val unreadable = stringResource(R.string.message_backup_unreadable)
    val restored = stringResource(R.string.message_backup_restored)
    var offered by remember { mutableStateOf<Backup?>(null) }

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) graph.scope.launch {
            val text = createBackup(graph.userLists.lists.value, graph.settings.current, System.currentTimeMillis()).encode()
            val ok = withContext(Dispatchers.IO) {
                try {
                    // "wt": eine laengere alte Datei sonst nur ueberschrieben, nicht gekuerzt
                    val stream = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()
                    stream.use { it.write(text.toByteArray()) }
                    true
                } catch (ex: IOException) {
                    Journal.warn("Sicherung nicht geschrieben", ex)
                    false
                } catch (ex: RuntimeException) {
                    // Was der Speicherort meldet, etwa ein Cloud-Dienst, reicht Android einfach durch
                    Journal.warn("Speicherort lehnt die Sicherung ab", ex)
                    false
                }
            }
            messages.show(if (ok) saved else failed)
        }
    }
    val restore = rememberLauncherForActivityResult(OpenFromDownloads) { uri ->
        if (uri != null) scope.launch {
            val backup = withContext(Dispatchers.IO) {
                try {
                    context.contentResolver.openInputStream(uri)?.use { Backup.decode(it.readTextUpTo(MAX_BACKUP)) }
                } catch (_: IOException) {
                    null
                } catch (_: RuntimeException) {
                    null
                }
            }
            if (backup == null) messages.show(unreadable) else offered = backup
        }
    }

    Panel {
        SettingRow(
            title = stringResource(R.string.backup_save), text = stringResource(R.string.backup_save_text), icon = R.drawable.ic_save,
            onClick = { save.launch("bariero-${LocalDate.now()}.bariero.json") }, trailing = {},
        )
        SettingRow(
            title = stringResource(R.string.backup_restore), text = stringResource(R.string.backup_restore_text), icon = R.drawable.ic_restore,
            // Dateimanager kennen die Endung nicht und melden mal dies, mal das
            onClick = { restore.launch(arrayOf("*/*")) }, trailing = {},
        )
    }

    offered?.let { backup ->
        RestoreDialog(backup, onClose = { offered = null }) { lists, options ->
            offered = null
            graph.scope.launch {
                if (lists) graph.changeRules(backup::mergeInto)
                if (options) graph.settings.update { DnsEngine.usable(backup.settingsFor(it)) }
                messages.show(restored)
            }
        }
    }
}

/**
 * Beginnt im Ordner "Downloads". Unter "Zuletzt verwendet", womit Android sonst anfaengt, fehlen
 * Dateien, die von einem anderen Geraet herueberkopiert wurden.
 */
private object OpenFromDownloads : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent = super.createIntent(context, input).putExtra(
        DocumentsContract.EXTRA_INITIAL_URI,
        DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download"),
    )
}

@Composable
private fun RestoreDialog(backup: Backup, onClose: () -> Unit, onRestore: (lists: Boolean, settings: Boolean) -> Unit) {
    val hasLists = backup.blocked.isNotEmpty() || backup.allowed.isNotEmpty()
    var lists by rememberSaveable { mutableStateOf(hasLists) }
    var options by rememberSaveable { mutableStateOf(backup.settings != null) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.backup_restore)) },
        text = {
            Column {
                if (backup.created > 0) Text(
                    stringResource(R.string.backup_from, DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(backup.created))),
                )
                if (hasLists) CheckRow(
                    lists, { lists = it },
                    stringResource(R.string.backup_lists, backup.blocked.size.formatted(), backup.allowed.size.formatted()),
                    stringResource(R.string.backup_lists_text),
                )
                if (backup.settings != null) CheckRow(
                    options, { options = it }, stringResource(R.string.backup_settings), stringResource(R.string.backup_settings_text),
                )
            }
        },
        confirmButton = {
            TextButton(enabled = lists || options, onClick = { onRestore(lists, options) }) { Text(stringResource(R.string.action_restore)) }
        },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun CheckRow(checked: Boolean, onChange: (Boolean) -> Unit, title: String, text: String) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox, onValueChange = onChange).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Checkbox(checked, onCheckedChange = null)
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(text, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun DnsScreen(graph: AppGraph, onBack: () -> Unit) {
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    var editing by rememberSaveable { mutableStateOf(false) }
    val selected = DnsServers.find(settings.dns)
    val canChoose = selected?.https != null && selected.plain
    val dns by graph.engine.status.collectAsStateWithLifecycle()
    val state by graph.tunnel.state.collectAsStateWithLifecycle()
    fun choose(change: (Settings) -> Settings) {
        graph.settings.update(change)
        // Auch wer den schon gewaehlten antippt, will zu ihm zurueck
        graph.engine.endDetour()
    }

    ScreenList(title = stringResource(R.string.dns_title), onBack = onBack) {
        if (state == TunnelState.ON && (dns.detour || dns.trouble)) item { DnsNotice(graph, choose = null) }
        item {
            Text(
                stringResource(R.string.dns_explanation), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        item {
            Panel {
                SwitchRow(
                    title = stringResource(R.string.dns_encrypt),
                    text = stringResource(
                        when {
                            dns.detour -> R.string.dns_encrypt_detour
                            settings.dns == Settings.CUSTOM_DNS -> R.string.dns_encrypt_custom
                            selected == null || selected.https == null -> R.string.dns_encrypt_never
                            !selected.plain -> R.string.dns_encrypt_always
                            else -> R.string.dns_encrypt_text
                        },
                    ),
                    checked = !dns.detour &&
                        if (canChoose) settings.encryptDns else (selected?.https != null || settings.customDns.startsWith("https") && settings.dns == Settings.CUSTOM_DNS),
                    enabled = canChoose && !dns.detour,
                    onChange = { on -> graph.settings.update { it.copy(encryptDns = on) } },
                )
            }
        }
        item {
            Panel {
                ServerRow(stringResource(R.string.dns_network), stringResource(R.string.dns_network_text), settings.dns == Settings.NETWORK_DNS) {
                    choose { it.copy(dns = Settings.NETWORK_DNS) }
                }
                ServerRow(
                    stringResource(R.string.dns_custom),
                    settings.customDns.ifEmpty { stringResource(R.string.dns_custom_text) },
                    settings.dns == Settings.CUSTOM_DNS,
                ) { editing = true }
            }
        }
        item { SectionTitle(stringResource(R.string.dns_providers)) }
        items(DnsServers.all, key = { it.id }) { server ->
            Panel {
                ServerRow(
                    server.name + if (server.https == null) " · " + stringResource(R.string.dns_plain) else "",
                    stringResource(server.description), settings.dns == server.id,
                ) { choose { it.copy(dns = server.id) } }
            }
        }
    }

    if (editing) CustomDnsDialog(settings.customDns, onClose = { editing = false }) { value ->
        choose { it.copy(dns = Settings.CUSTOM_DNS, customDns = value) }
        editing = false
    }
}

@Composable
private fun ServerRow(name: String, text: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onSelect).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        RadioButton(selected, onClick = null)
        Column {
            Text(name, style = MaterialTheme.typography.bodyLarge)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun CustomDnsDialog(current: String, onClose: () -> Unit, onSave: (String) -> Unit) {
    var value by rememberSaveable { mutableStateOf(current) }
    val valid = remember(value) { DnsEngine.custom(value) != null }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.dns_custom)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.dns_custom_help))
                OutlinedTextField(
                    value, { value = it }, Modifier.fillMaxWidth(), singleLine = true,
                    isError = value.isNotBlank() && !valid,
                    supportingText = { if (value.isNotBlank() && !valid) Text(stringResource(R.string.dns_custom_invalid)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                )
            }
        },
        confirmButton = { TextButton(enabled = valid, onClick = { onSave(value.trim()) }) { Text(stringResource(R.string.action_use)) } },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var shown by rememberSaveable { mutableStateOf<Int?>(null) }
    ScreenList(title = stringResource(R.string.about_title), onBack = onBack) {
        item {
            Panel {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Bariero ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.about_text))
                    Text(stringResource(R.string.about_origin))
                }
            }
        }
        item {
            Panel {
                SettingRow(
                    title = stringResource(R.string.about_source), text = SOURCE_URL.removePrefix("https://"), icon = R.drawable.ic_open,
                    onClick = { context.openLink(SOURCE_URL) },
                )
            }
        }
        item { SectionTitle(stringResource(R.string.about_privacy_title)) }
        item { Panel { Text(stringResource(R.string.about_privacy), Modifier.padding(16.dp)) } }
        item { SectionTitle(stringResource(R.string.about_licenses)) }
        item {
            Panel {
                LICENSES.forEachIndexed { i, it -> SettingRow(title = it.name, text = it.license, onClick = { shown = i }) }
            }
        }
    }

    shown?.let { LicenseDialog(LICENSES[it]) { shown = null } }
}

@Composable
private fun LicenseDialog(component: Component, onClose: () -> Unit) {
    val context = LocalContext.current
    val text = remember(component) {
        // Die Dateien sind fest auf 80 Zeichen umbrochen, auf dem Telefon gaebe das Treppen
        context.resources.openRawResource(component.text).use { it.reader().readText() }.replace(LINE_BREAK, " ")
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(component.name) },
        text = { Text(text, Modifier.verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodySmall) },
        confirmButton = { TextButton(onClose) { Text(stringResource(R.string.action_close)) } },
        dismissButton = { TextButton({ context.openLink(component.url) }) { Text(stringResource(R.string.action_homepage)) } },
    )
}

/** Mehr als hunderttausend Regeln; wer versehentlich ein Video antippt, bekommt eine Meldung statt eines Absturzes. */
private const val MAX_BACKUP = 4 * 1024 * 1024
private const val SOURCE_URL = "https://github.com/HidiH/bariero"
private val LINE_BREAK = Regex("(?<!\n)\r?\n[ \t]*(?=[^\\s=-])")

/** @param text der volle Wortlaut der Lizenz, den die meisten Lizenzen beim Weitergeben verlangen */
private class Component(val name: String, val license: String, @param:RawRes val text: Int, val url: String)

private val LICENSES = listOf(
    Component("Blokada 5 (Blocka AB)", "MPL 2.0", R.raw.license_mpl, "https://github.com/blokadaorg/five-android"),
    Component("AndroidX, Jetpack Compose", "Apache 2.0", R.raw.license_apache, "https://developer.android.com/jetpack"),
    Component("Kotlin, kotlinx", "Apache 2.0", R.raw.license_apache, "https://kotlinlang.org"),
    Component("OkHttp, Okio", "Apache 2.0", R.raw.license_apache, "https://square.github.io/okhttp/"),
    Component("Public Suffix List", "MPL 2.0", R.raw.license_mpl, "https://publicsuffix.org"),
    Component("Material Icons", "Apache 2.0", R.raw.license_apache, "https://fonts.google.com/icons"),
    Component("AutoStarter", "MIT", R.raw.license_autostarter, "https://github.com/judemanutd/AutoStarter"),
    Component("i2pd-android", "BSD 3-Clause", R.raw.license_i2pd, "https://github.com/PurpleI2P/i2pd-android"),
)

private fun packageUri(context: Context) = Uri.fromParts("package", context.packageName, null)

private fun shareJournal(context: Context) {
    val text = "Bariero ${BuildConfig.VERSION_NAME}, Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}\n\n" + Journal.text()
    val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.openOrIgnore(Intent.createChooser(intent, null))
}

@SuppressLint("NewApi")
private fun requestTile(context: Context) {
    context.getSystemService(StatusBarManager::class.java).requestAddTileService(
        ComponentName(context, TileToggle::class.java),
        context.getString(R.string.app_name),
        Icon.createWithResource(context, R.drawable.ic_stat_bariero),
        context.mainExecutor,
    ) {}
}
