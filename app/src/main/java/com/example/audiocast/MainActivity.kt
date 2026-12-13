package com.ghani.audiocast

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Base64
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.delay
import java.net.Inet4Address
import java.net.NetworkInterface

private val Base = Color(0xFF101827)
private val Surface1 = Color(0xFF182235)
private val Surface2 = Color(0xFF223049)
private val Ink = Color(0xFFF4F1EC)
private val Dim = Color(0xA3F4F1EC)
private val Accent = Color(0xFFA9C4F0)

private data class Ui(
    val running: Boolean = false,
    val listenerOk: Boolean = false,
    val micOk: Boolean = false,
    val urls: List<String> = emptyList(),
    val active: Boolean = false,
    val title: String = "",
    val artist: String = "",
    val app: String = "",
    val playing: Boolean = false,
    val art: String? = null
)

class MainActivity : ComponentActivity() {

    private val projectionLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val d = r.data
        if (r.resultCode == RESULT_OK && d != null) {
            startForegroundService(
                Intent(this, CastService::class.java).putExtra("code", r.resultCode).putExtra("data", d)
            )
        }
    }

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasMic()) askProjection()
        else Toast.makeText(this, "Izin mikrofon dibutuhkan oleh mesin WebRTC", Toast.LENGTH_LONG).show()
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent { App() }
    }

    // ---------- logika ----------

    private fun hasMic() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun onMain() {
        if (CastService.running) {
            startService(Intent(this, CastService::class.java).setAction(CastService.ACTION_STOP))
            return
        }
        val need = mutableListOf<String>()
        if (!hasMic()) need += Manifest.permission.RECORD_AUDIO
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) need += Manifest.permission.POST_NOTIFICATIONS
        if (need.isEmpty()) askProjection() else permLauncher.launch(need.toTypedArray())
    }

    private fun askProjection() {
        projectionLauncher.launch(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent())
    }

    private fun openListenerSettings() {
        startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }

    private fun readUi(): Ui {
        val s = NowPlaying.snapshot()
        return Ui(
            running = CastService.running,
            listenerOk = NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName),
            micOk = hasMic(),
            urls = localUrls(),
            active = s.optBoolean("active"),
            title = s.optString("title"),
            artist = s.optString("artist"),
            app = s.optString("app"),
            playing = s.optBoolean("playing"),
            art = if (s.isNull("art")) null else s.optString("art")
        )
    }

    private fun localUrls(): List<String> = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .sortedByDescending { it.name.startsWith("ap") || it.name.startsWith("swlan") || it.name == "wlan1" }
            .flatMap { n ->
                n.inetAddresses.toList().filterIsInstance<Inet4Address>().filter { it.isSiteLocalAddress }
                    .map { "http://${it.hostAddress}:${CastService.PORT}" }
            }
    } catch (e: Exception) { emptyList() }

    // ---------- tampilan ----------

    @Composable
    private fun App() {
        var ui by remember { mutableStateOf(readUi()) }
        LaunchedEffect(Unit) { while (true) { ui = readUi(); delay(1000) } }

        MaterialTheme(colorScheme = darkColorScheme(primary = Accent, background = Base, surface = Surface1, onSurface = Ink)) {
            Column(
                Modifier.fillMaxSize().background(Base).systemBarsPadding()
                    .verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 14.dp)
            ) {
                Header(ui.running)
                Spacer(Modifier.height(26.dp))
                NowPlayingCard(ui)
                Spacer(Modifier.height(16.dp))
                MainButton(ui.running) { onMain() }
                if (ui.running) {
                    Spacer(Modifier.height(16.dp))
                    AddressCard(ui.urls)
                }
                Spacer(Modifier.height(16.dp))
                Checklist(ui) { openListenerSettings() }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

private fun Modifier.card(): Modifier =
    this.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Surface1).padding(18.dp)

@Composable
private fun Header(live: Boolean) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Audiocast", color = Ink, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Text("Suara Android, didengar di iPhone", color = Dim, fontSize = 14.sp)
        }
        Row(
            Modifier.clip(RoundedCornerShape(50)).background(Surface1)
                .padding(start = 10.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PulseDot(live)
            Spacer(Modifier.width(6.dp))
            Text(
                if (live) "Siaran aktif" else "Siaran mati",
                color = if (live) Ink else Dim, fontSize = 13.sp, fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun PulseDot(on: Boolean) {
    val t = rememberInfiniteTransition(label = "pulse")
    val s by t.animateFloat(1f, 2.6f, infiniteRepeatable(tween(1500, easing = LinearOutSlowInEasing), RepeatMode.Restart), label = "s")
    val a by t.animateFloat(0.55f, 0f, infiniteRepeatable(tween(1500, easing = LinearOutSlowInEasing), RepeatMode.Restart), label = "a")
    Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
        if (on) Box(Modifier.size(8.dp).scale(s).alpha(a).background(Accent, CircleShape))
        Box(Modifier.size(8.dp).background(if (on) Accent else Dim, CircleShape))
    }
}

@Composable
private fun NowPlayingCard(ui: Ui) {
    val bmp = remember(ui.art) {
        ui.art?.let {
            runCatching {
                val b = Base64.decode(it, Base64.DEFAULT)
                BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap()
            }.getOrNull()
        }
    }
    Row(Modifier.card(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(88.dp).clip(RoundedCornerShape(16.dp)).background(Surface2),
            contentAlignment = Alignment.Center
        ) {
            if (bmp != null) Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Text("♪", color = Dim, fontSize = 32.sp)
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            when {
                ui.active -> {
                    Text(ui.title.ifBlank { "Tanpa judul" }, color = Ink, fontSize = 19.sp, fontWeight = FontWeight.Bold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 24.sp)
                    if (ui.artist.isNotBlank())
                        Text(ui.artist, color = Dim, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        if (ui.playing) "Dari ${ui.app}" else "Dari ${ui.app} (dijeda)",
                        color = Dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                !ui.listenerOk -> {
                    Text("Lagu belum terbaca", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("Aktifkan akses notifikasi di bagian bawah.", color = Dim, fontSize = 14.sp, lineHeight = 19.sp)
                }
                else -> {
                    Text("Belum ada lagu", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("Putar musik di Android, tampilannya sama dengan yang muncul di iPhone.",
                        color = Dim, fontSize = 14.sp, lineHeight = 19.sp)
                }
            }
        }
    }
}

@Composable
private fun MainButton(live: Boolean, onClick: () -> Unit) {
    val bg by animateColorAsState(if (live) Surface2 else Ink, label = "bg")
    val fg by animateColorAsState(if (live) Ink else Base, label = "fg")
    Button(
        onClick, Modifier.fillMaxWidth().height(60.dp), shape = RoundedCornerShape(30.dp),
        colors = ButtonDefaults.buttonColors(containerColor = bg, contentColor = fg)
    ) {
        Text(if (live) "Berhenti siarkan" else "Mulai siarkan", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun AddressCard(urls: List<String>) {
    val ctx = LocalContext.current
    Column(Modifier.card()) {
        if (urls.isEmpty()) {
            Text("Alamat belum tersedia", color = Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text("Nyalakan hotspot Android, alamat untuk iPhone akan muncul di sini.", color = Dim, fontSize = 14.sp, lineHeight = 19.sp)
        } else {
            Text("Buka alamat ini di Safari iPhone", color = Dim, fontSize = 13.sp)
            Spacer(Modifier.height(6.dp))
            Text(urls.first(), color = Ink, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace)
            urls.drop(1).forEach { Text(it, color = Dim, fontSize = 14.sp, fontFamily = FontFamily.Monospace) }
            Spacer(Modifier.height(10.dp))
            TextButton(
                onClick = {
                    ctx.getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(ClipData.newPlainText("url", urls.first()))
                    Toast.makeText(ctx, "Alamat disalin", Toast.LENGTH_SHORT).show()
                },
                contentPadding = PaddingValues(0.dp)
            ) { Text("Salin alamat", color = Accent, fontWeight = FontWeight.SemiBold, fontSize = 15.sp) }
        }
    }
}

@Composable
private fun Checklist(ui: Ui, onAccess: () -> Unit) {
    Column(Modifier.card()) {
        Text("Sebelum mulai", color = Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(6.dp))
        CheckRow(
            ok = ui.urls.isNotEmpty(),
            title = "Jaringan hotspot",
            sub = if (ui.urls.isNotEmpty()) "Terdeteksi, iPhone tinggal konek ke hotspot ini."
            else "Nyalakan hotspot Android lalu sambungkan iPhone ke sana."
        )
        HorizontalDivider(color = Color(0x14FFFFFF))
        CheckRow(
            ok = ui.listenerOk,
            title = "Akses notifikasi",
            sub = if (ui.listenerOk) "Judul dan sampul lagu bisa dibaca."
            else "Dibutuhkan supaya lagu yang diputar tampil di iPhone. Notifikasi lain tidak dibaca.",
            action = if (ui.listenerOk) null else "Aktifkan",
            onAction = onAccess
        )
        HorizontalDivider(color = Color(0x14FFFFFF))
        CheckRow(
            ok = ui.micOk,
            title = "Izin rekam audio",
            sub = "Android akan menanyakan izin rekam layar, tapi yang diambil hanya audio. Layar tidak disiarkan."
        )
    }
}

@Composable
private fun CheckRow(ok: Boolean, title: String, sub: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.Top) {
        Box(
            Modifier.size(26.dp).clip(CircleShape)
                .background(if (ok) Accent else Color.Transparent)
                .then(if (ok) Modifier else Modifier.border(1.5.dp, Dim, CircleShape)),
            contentAlignment = Alignment.Center
        ) {
            if (ok) Text("✓", color = Base, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(sub, color = Dim, fontSize = 13.sp, lineHeight = 18.sp)
            if (action != null) {
                TextButton(onAction, contentPadding = PaddingValues(0.dp)) {
                    Text(action, color = Accent, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
            }
        }
    }
}
