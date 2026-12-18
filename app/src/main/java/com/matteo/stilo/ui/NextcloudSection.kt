package com.matteo.stilo.ui

import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.matteo.stilo.StiloApp
import com.matteo.stilo.data.Nextcloud
import com.matteo.stilo.data.WebDav
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import com.matteo.stilo.R
import com.matteo.stilo.str

/** Backup sul proprio Nextcloud: collegamento, backup automatico, backup e ripristino a mano. */
@Composable
fun NextcloudSection(app: StiloApp) {
    val cloud = app.cloud
    val s by cloud.status.collectAsState()
    var restoring by remember { mutableStateOf(false) }

    SectionLabel("Nextcloud", Modifier.padding(top = 24.dp))
    val account = s.account
    if (account == null) {
        ConnectForm(cloud, s)
    } else {
        val idle = s.busy == null
        Text(str(R.string.connected_as, account.name, account.host), style = MaterialTheme.typography.bodyMedium)
        Text(
            str(R.string.nextcloud_folder_info, WebDav.FOLDER, Nextcloud.KEEP),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        SwitchRow(str(R.string.auto_backup), s.auto, str(R.string.auto_backup_hint)) { cloud.setAuto(it) }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(cloud::backupNow, enabled = idle) { Text(str(R.string.backup_now)) }
            TextButton({ restoring = true }, enabled = idle) { Text(str(R.string.restore_more)) }
            Spacer(Modifier.weight(1f))
            TextButton(cloud::disconnect, enabled = idle) { Text(str(R.string.disconnect)) }
        }
        StatusLine(s, lastBackup(s.lastBackup))
    }
    if (restoring) RestoreDialog(cloud) { restoring = false }
}

@Composable
private fun ConnectForm(cloud: Nextcloud, s: Nextcloud.Status) {
    var server by rememberSaveable { mutableStateOf(cloud.lastServer) }
    var manual by rememberSaveable { mutableStateOf(false) }
    var login by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    val waiting = s.loginUrl != null
    val idle = s.busy == null && !waiting

    Text(
        str(R.string.nextcloud_intro),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    OutlinedTextField(
        server, { server = it }, label = { Text(str(R.string.server_address)) }, placeholder = { Text("cloud.esempio.it") },
        singleLine = true, enabled = !waiting, modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = if (manual) ImeAction.Next else ImeAction.Go,
        ),
        keyboardActions = KeyboardActions(onGo = { if (idle && server.isNotBlank()) cloud.connect(server) }),
    )
    when {
        waiting -> {
            Text(
                str(R.string.login_flow_hint),
                Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodyMedium,
            )
            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(cloud::reopenBrowser) { Text(str(R.string.reopen_page)) }
                TextButton(cloud::cancelLogin) { Text(str(R.string.cancel)) }
            }
        }
        manual -> {
            OutlinedTextField(
                login, { login = it }, label = { Text(str(R.string.username)) }, singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next),
            )
            OutlinedTextField(
                password, { password = it }, label = { Text(str(R.string.app_password)) }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = {
                    if (idle && server.isNotBlank() && login.isNotBlank() && password.isNotBlank()) cloud.connectWithPassword(server, login, password)
                }),
            )
            Text(
                str(R.string.app_password_hint),
                Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    { cloud.connectWithPassword(server, login, password) },
                    enabled = idle && server.isNotBlank() && login.isNotBlank() && password.isNotBlank(),
                ) { Text(str(R.string.connect)) }
                TextButton({ manual = false }) { Text(str(R.string.sign_in_browser)) }
            }
        }
        else -> Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button({ cloud.connect(server) }, enabled = idle && server.isNotBlank()) { Text(str(R.string.connect)) }
            TextButton({ manual = true }) { Text(str(R.string.use_app_password)) }
        }
    }
    StatusLine(s, null)
}

/** Operazione in corso, problema o esito; altrimenti [fallback]. */
@Composable
private fun StatusLine(s: Nextcloud.Status, fallback: String?) {
    val text = s.busy ?: s.error ?: s.notice ?: fallback ?: return
    val color = when {
        s.busy != null || s.notice != null && s.error == null -> MaterialTheme.colorScheme.primary
        s.error != null -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (s.busy != null) {
            CircularProgressIndicator(Modifier.padding(end = 10.dp).size(16.dp), strokeWidth = 2.dp)
        }
        Text(text, style = MaterialTheme.typography.bodyMedium, color = color)
    }
}

@Composable
private fun RestoreDialog(cloud: Nextcloud, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var items by remember { mutableStateOf<List<WebDav.Entry>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        try {
            items = cloud.backups()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            problem = cloud.describe(e)
        }
    }
    StiloDialog(str(R.string.restore_from_nextcloud), onDismiss, 540.dp) {
        Text(
            str(R.string.restore_pick_hint),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        val list = items
        val error = problem
        when {
            error != null -> Text(error, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            list == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.padding(end = 10.dp).size(16.dp), strokeWidth = 2.dp)
                Text(str(R.string.loading_list), style = MaterialTheme.typography.bodyMedium)
            }
            list.isEmpty() -> Text(
                str(R.string.no_backups_yet, WebDav.FOLDER),
                style = MaterialTheme.typography.bodyMedium,
            )
            else -> for (e in list) {
                Row(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                        .clickable(onClickLabel = str(R.string.restore)) {
                            cloud.restore(e)
                            onDismiss()
                        }
                        .padding(horizontal = 8.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(if (e.modified > 0) fullDate(e.modified) else e.name, style = MaterialTheme.typography.bodyLarge)
                        Text(e.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(
                        Formatter.formatShortFileSize(context, e.size), Modifier.padding(start = 12.dp),
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}


private fun lastBackup(time: Long): String {
    if (time == 0L) return str(R.string.no_backup_yet)
    val at = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault())
    val today = LocalDate.now()
    val time = at.format(DateTimeFormatter.ofLocalizedTime(java.time.format.FormatStyle.SHORT))
    return when (at.toLocalDate()) {
        today -> str(R.string.last_backup_today, time)
        today.minusDays(1) -> str(R.string.last_backup_yesterday, time)
        else -> str(R.string.last_backup_on, at.format(DateTimeFormatter.ofPattern(str(R.string.date_day_month), Locale.getDefault())), time)
    }
}

private fun fullDate(time: Long): String =
    Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofLocalizedDateTime(java.time.format.FormatStyle.LONG, java.time.format.FormatStyle.SHORT))
