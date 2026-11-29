package com.renaldi.colorimeter

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CaptureRequest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

private val Accent = Color(0xFF1D9E75)
private val Warn = Color(0xFFEF9F27)
private val Panel = Color(0xFF181C20)
private val Ink = Color(0xFFE8E6E1)
private val Dim = Color(0xFF9C9A92)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Accent,
                    background = Color(0xFF101418),
                    surface = Panel,
                    onSurface = Ink
                )
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    App()
                }
            }
        }
    }
}

@Composable
private fun App() {
    val context = LocalContext.current
    val state = remember { AppState(context) }

    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
    }
    LaunchedEffect(Unit) { if (!granted) ask.launch(Manifest.permission.CAMERA) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Colorimeter", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Medium)
        Text(
            "Beer-Lambert absorbance from the phone camera",
            color = Dim,
            fontSize = 13.sp
        )

        if (!granted) {
            Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                Column(Modifier.padding(16.dp)) {
                    Text("Camera permission is needed to measure.", color = Ink)
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { ask.launch(Manifest.permission.CAMERA) }) {
                        Text("Grant camera access")
                    }
                }
            }
            return@Column
        }

        CameraPane(state)
        ControlsRow(state)
        ReadoutCard(state)
        ActionsRow(state)
        CalibrationCard(state)
        LogCard(state)
        HelpCard()
        Spacer(Modifier.height(24.dp))
    }
}

@OptIn(ExperimentalCamera2Interop::class)
@Composable
private fun CameraPane(state: AppState) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val previewView = remember {
        PreviewView(context).apply { scaleType = PreviewView.ScaleType.FIT_CENTER }
    }
    var camera by remember { mutableStateOf<Camera?>(null) }
    val lastUpdate = remember { longArrayOf(0L) }

    DisposableEffect(Unit) {
        onDispose { executor.shutdown() }
    }

    LaunchedEffect(state.exposureLocked) {
        val provider = withContext(Dispatchers.IO) {
            ProcessCameraProvider.getInstance(context).get()
        }
        provider.unbindAll()

        val preview = Preview.Builder().build().also {
            it.setSurfaceProvider(previewView.surfaceProvider)
        }

        val builder = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)

        // Locking auto-exposure and auto-white-balance is what makes this a
        // measurement rather than a photo. Without it the camera brightens as the
        // sample darkens and the signal cancels itself out.
        Camera2Interop.Extender(builder)
            .setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, state.exposureLocked)
            .setCaptureRequestOption(CaptureRequest.CONTROL_AWB_LOCK, state.exposureLocked)

        val analysis = builder.build().also {
            it.setAnalyzer(executor, RoiAnalyzer { rgb ->
                val now = System.currentTimeMillis()
                if (now - lastUpdate[0] > 100) {
                    lastUpdate[0] = now
                    state.live = rgb
                }
            })
        }

        camera = try {
            provider.bindToLifecycle(
                lifecycleOwner,
                CameraSelector.DEFAULT_BACK_CAMERA,
                preview,
                analysis
            )
        } catch (_: Throwable) {
            null
        }
        camera?.cameraControl?.enableTorch(state.torch)
    }

    LaunchedEffect(state.torch) {
        camera?.cameraControl?.enableTorch(state.torch)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(3f / 4f)
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        // Guide box: the square that is actually averaged.
        Box(
            modifier = Modifier
                .fillMaxWidth(0.25f)
                .aspectRatio(1f)
                .border(2.dp, Accent, RoundedCornerShape(4.dp))
        )
    }
}

@Composable
private fun ControlsRow(state: AppState) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = state.exposureLocked,
            onClick = { state.exposureLocked = !state.exposureLocked },
            label = { Text(if (state.exposureLocked) "Exposure locked" else "Lock exposure") }
        )
        FilterChip(
            selected = state.torch,
            onClick = { state.torch = !state.torch },
            label = { Text("Flash") }
        )
    }
    if (!state.exposureLocked) {
        Text(
            "Lock the exposure before measuring, or the camera will cancel out the signal.",
            color = Warn,
            fontSize = 12.sp
        )
    }
}

@Composable
private fun ReadoutCard(state: AppState) {
    val a = state.liveAbsorbance
    val c = state.liveConcentration

    Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
        Column(Modifier.padding(16.dp)) {
            Text("Absorbance (${state.channel.label})", color = Dim, fontSize = 13.sp)
            Text(
                a?.let { fmt(it, 4) } ?: "set a blank first",
                color = if (a == null) Dim else Ink,
                fontSize = if (a == null) 16.sp else 40.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = if (a == null) FontFamily.Default else FontFamily.Monospace
            )

            Spacer(Modifier.height(10.dp))
            Divider(color = Color(0xFF2A2F35))
            Spacer(Modifier.height(10.dp))

            Text("Concentration", color = Dim, fontSize = 13.sp)
            Text(
                if (c != null) "${fmt(c)} ${state.unit}" else "calibrate with 2+ standards",
                color = if (c == null) Dim else Accent,
                fontSize = if (c == null) 16.sp else 32.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = if (c == null) FontFamily.Default else FontFamily.Monospace
            )

            Spacer(Modifier.height(12.dp))
            Text(
                "live  R ${fmt(state.live.r, 1)}   G ${fmt(state.live.g, 1)}   B ${fmt(state.live.b, 1)}",
                color = Dim,
                fontSize = 13.sp,
                fontFamily = FontFamily.Monospace
            )
            state.blank?.let {
                Text(
                    "blank R ${fmt(it.r, 1)}   G ${fmt(it.g, 1)}   B ${fmt(it.b, 1)}",
                    color = Dim,
                    fontSize = 13.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}

@Composable
private fun ActionsRow(state: AppState) {
    var askStandard by remember { mutableStateOf(false) }
    var entry by remember { mutableStateOf("") }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { state.setBlank() }, modifier = Modifier.weight(1f)) {
            Text("Set blank")
        }
        OutlinedButton(
            onClick = { entry = ""; askStandard = true },
            modifier = Modifier.weight(1f),
            enabled = state.blank != null
        ) {
            Text("Add standard")
        }
        OutlinedButton(
            onClick = { state.record() },
            modifier = Modifier.weight(1f),
            enabled = state.liveAbsorbance != null
        ) {
            Text("Read")
        }
    }

    if (askStandard) {
        AlertDialog(
            onDismissRequest = { askStandard = false },
            title = { Text("Known concentration") },
            text = {
                Column {
                    Text(
                        "Hold the standard in the box, then enter its concentration.",
                        fontSize = 13.sp
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = entry,
                        onValueChange = { entry = it },
                        label = { Text("Concentration (${state.unit})") },
                        singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = KeyboardType.Decimal
                        )
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        entry.trim().toDoubleOrNull()?.let { state.addStandard(it) }
                        askStandard = false
                    }
                ) { Text("Add") }
            },
            dismissButton = {
                TextButton(onClick = { askStandard = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun CalibrationCard(state: AppState) {
    val context = LocalContext.current
    val fit = state.fit

    Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
        Column(Modifier.padding(16.dp)) {
            Text("Calibration", color = Ink, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(8.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = state.autoChannel,
                    onClick = { state.autoChannel = true },
                    label = { Text("Auto") }
                )
                Channel.entries.forEach { ch ->
                    FilterChip(
                        selected = !state.autoChannel && state.manualChannel == ch,
                        onClick = { state.autoChannel = false; state.manualChannel = ch },
                        label = { Text(ch.label.take(1)) }
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            if (fit == null) {
                Text(
                    "Set a blank, then add at least two standards of known concentration.",
                    color = Dim,
                    fontSize = 13.sp
                )
            } else {
                Text(
                    "A = ${fmt(fit.slope, 5)} x C + ${fmt(fit.intercept, 4)}",
                    color = Ink,
                    fontSize = 14.sp,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    "R squared ${fmt(fit.r2, 4)}   from ${fit.n} standards   channel ${state.channel.label}",
                    color = if (fit.r2 >= 0.98) Accent else Warn,
                    fontSize = 13.sp
                )
                if (fit.r2 < 0.98) {
                    Text(
                        "Below 0.98 the line is not straight enough to trust. Re-run the standards.",
                        color = Warn,
                        fontSize = 12.sp
                    )
                }
            }

            if (state.standards.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Divider(color = Color(0xFF2A2F35))
                state.standards.forEachIndexed { i, s ->
                    val b = state.blank
                    val a = if (b != null) {
                        absorbance(s.rgb.channel(state.channel), b.channel(state.channel))
                    } else null
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "${fmt(s.concentration)} ${state.unit}",
                            color = Ink,
                            fontSize = 14.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            a?.let { "A ${fmt(it, 4)}" } ?: "",
                            color = Dim,
                            fontSize = 14.sp,
                            fontFamily = FontFamily.Monospace
                        )
                        TextButton(onClick = { state.removeStandard(i) }) { Text("x") }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { state.clearCalibration() }) { Text("Clear") }
                OutlinedButton(onClick = { exportCsv(context, state) }) { Text("Export CSV") }
            }
        }
    }
}

@Composable
private fun LogCard(state: AppState) {
    if (state.log.isEmpty()) return
    Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
        Column(Modifier.padding(16.dp)) {
            Text("Readings", color = Ink, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(6.dp))
            state.log.take(8).forEach { r ->
                Text(
                    "A ${fmt(r.absorbance, 4)}" +
                        (r.concentration?.let { "   ${fmt(it)} ${state.unit}" } ?: ""),
                    color = Dim,
                    fontSize = 13.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun HelpCard() {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        border = BorderStroke(1.dp, Color(0xFF2A2F35))
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("How to use it", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(8.dp))
            listOf(
                "Put the phone and the sample in a closed box so outside light cannot change.",
                "Switch the flash on and lock the exposure.",
                "Hold the blank (plain water) in the green square and press Set blank.",
                "Hold each known standard in turn and press Add standard.",
                "Hold the unknown sample and read the concentration."
            ).forEachIndexed { i, line ->
                Text("${i + 1}.  $line", color = Dim, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "This measures transmitted light through a camera, not a true monochromatic " +
                    "spectrophotometer. Quote results as calibrated against your own standards.",
                color = Warn,
                fontSize = 12.sp
            )
        }
    }
}

private fun exportCsv(context: android.content.Context, state: AppState) {
    try {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, "colorimeter.csv")
        file.writeText(state.csv())
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val share = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(share, "Export readings"))
    } catch (_: Throwable) {
        // nothing to share
    }
}
