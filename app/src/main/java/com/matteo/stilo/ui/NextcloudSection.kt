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
        Text("Collegato come ${account.name} su ${account.host}", style = MaterialTheme.typography.bodyMedium)
        Text(
            "I backup vanno nella cartella ${WebDav.FOLDER} del tuo Nextcloud; restano gli ultimi ${Nextcloud.KEEP}.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        SwitchRow("Backup automatico", s.auto, "Una volta al giorno, con il Wi-Fi, se hai cambiato qualcosa") { cloud.setAuto(it) }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(cloud::backupNow, enabled = idle) { Text("Fai il backup ora") }
            TextButton({ restoring = true }, enabled = idle) { Text("Ripristina…") }
            Spacer(Modifier.weight(1f))
            TextButton(cloud::disconnect, enabled = idle) { Text("Scollega") }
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
        "Salva i backup sul tuo server Nextcloud. Accedi dal browser: Stilo riceve un accesso tutto suo, che puoi revocare quando vuoi, e non vede la tua password.",
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    OutlinedTextField(
        server, { server = it }, label = { Text("Indirizzo del server") }, placeholder = { Text("cloud.esempio.it") },
        singleLine = true, enabled = !waiting, modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = if (manual) ImeAction.Next else ImeAction.Go,
        ),
        keyboardActions = KeyboardActions(onGo = { if (idle && server.isNotBlank()) cloud.connect(server) }),
    )
    when {
        waiting -> {
            Text(
                "Accedi nella pagina che si è aperta e concedi l'accesso a Stilo, poi torna qui: il collegamento si completa da solo.",
                Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodyMedium,
            )
            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(cloud::reopenBrowser) { Text("Riapri la pagina") }
                TextButton(cloud::cancelLogin) { Text("Annulla") }
            }
        }
        manual -> {
            OutlinedTextField(
                login, { login = it }, label = { Text("Nome utente") }, singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next),
            )
            OutlinedTextField(
                password, { password = it }, label = { Text("Password per app") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = {
                    if (idle && server.isNotBlank() && login.isNotBlank() && password.isNotBlank()) cloud.connectWithPassword(server, login, password)
                }),
            )
            Text(
                "La crei in Nextcloud, in Impostazioni personali › Sicurezza › Dispositivi e sessioni.",
                Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    { cloud.connectWithPassword(server, login, password) },
                    enabled = idle && server.isNotBlank() && login.isNotBlank() && password.isNotBlank(),
                ) { Text("Collega") }
                TextButton({ manual = false }) { Text("Accedi dal browser") }
            }
        }
        else -> Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button({ cloud.connect(server) }, enabled = idle && server.isNotBlank()) { Text("Collega") }
            TextButton({ manual = true }) { Text("Usa una password per app") }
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
    StiloDialog("Ripristina da Nextcloud", onDismiss, 540.dp) {
        Text(
            "Scegli un backup. I quaderni che hai già restano: si aggiungono quelli che mancano e si aggiornano quelli più vecchi.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        val list = items
        val error = problem
        when {
            error != null -> Text(error, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            list == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.padding(end = 10.dp).size(16.dp), strokeWidth = 2.dp)
                Text("Carico l'elenco…", style = MaterialTheme.typography.bodyMedium)
            }
            list.isEmpty() -> Text(
                "Nella cartella ${WebDav.FOLDER} del tuo Nextcloud non ci sono ancora backup.",
                style = MaterialTheme.typography.bodyMedium,
            )
            else -> for (e in list) {
                Row(
                    Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
                        .clickable(onClickLabel = "Ripristina") {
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

private val ITALIAN = Locale.ITALIAN

private fun lastBackup(time: Long): String {
    if (time == 0L) return "Ancora nessun backup."
    val at = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault())
    val today = LocalDate.now()
    val day = when (at.toLocalDate()) {
        today -> "oggi"
        today.minusDays(1) -> "ieri"
        else -> at.format(DateTimeFormatter.ofPattern("d MMMM", ITALIAN))
    }
    return "Ultimo backup: $day alle ${at.format(DateTimeFormatter.ofPattern("HH:mm"))}"
}

private fun fullDate(time: Long): String =
    Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMMM yyyy, HH:mm", ITALIAN))
