package com.medlenssafe.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.RectF
import android.media.Image
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.mlkit.vision.MlKitAnalyzer
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LocalPharmacy
import androidx.compose.material.icons.filled.MedicalServices
import androidx.compose.material.icons.filled.Medication
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.medlenssafe.model.MedicationKnowledgeReport
import com.medlenssafe.model.PackageSide
import com.medlenssafe.model.TextBlockUi
import com.medlenssafe.viewmodel.ScannerViewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalGetImage::class)
@Composable
fun ScannerScreen(
    viewModel: ScannerViewModel,
    onBack: () -> Unit,
    onHistory: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val executor = remember(context) { ContextCompat.getMainExecutor(context) }

    var hasCameraPermission by rememberSaveable {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted
        if (!granted) viewModel.onCaptureError("Permissão de câmara recusada.")
    }

    val liveTextRecognizer = remember {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    val cameraController = remember {
        LifecycleCameraController(context).apply {
            cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
            setEnabledUseCases(CameraController.IMAGE_CAPTURE or CameraController.IMAGE_ANALYSIS)
            setImageAnalysisBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            setTapToFocusEnabled(true)
            setPinchToZoomEnabled(true)
        }
    }

    // Keep torch in sync
    LaunchedEffect(uiState.torchEnabled) {
        if (hasCameraPermission) {
            cameraController.enableTorch(uiState.torchEnabled)
        }
    }

    DisposableEffect(Unit) {
        viewModel.startSensorMonitoring()
        onDispose {
            viewModel.stopSensorMonitoring()
            cameraController.clearImageAnalysisAnalyzer()
            liveTextRecognizer.close()
        }
    }

    DisposableEffect(lifecycleOwner, hasCameraPermission) {
        if (hasCameraPermission) {
            cameraController.bindToLifecycle(lifecycleOwner)
            cameraController.setImageAnalysisAnalyzer(
                executor,
                MlKitAnalyzer(
                    listOf(liveTextRecognizer),
                    ImageAnalysis.COORDINATE_SYSTEM_VIEW_REFERENCED,
                    executor,
                ) { result ->
                    val text = result?.getValue(liveTextRecognizer)
                    if (text != null) {
                        val blocks = text.textBlocks.mapNotNull { block ->
                            block.boundingBox?.let { rect -> TextBlockUi(text = block.text, rect = RectF(rect)) }
                        }
                        viewModel.onLiveRecognition(text.text, blocks)
                    } else {
                        viewModel.onLiveRecognition("", emptyList())
                    }
                }
            )
        }
        onDispose { cameraController.clearImageAnalysisAnalyzer() }
    }

    LaunchedEffect(uiState.snackbarMessage) {
        val message = uiState.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.consumeSnackbar()
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("MedLens Safe", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "${uiState.capturedSideCount}/${PackageSide.entries.size} faces concluídas",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Voltar") }
                },
                actions = {
                    IconButton(onClick = {
                        val next = !uiState.torchEnabled
                        viewModel.onTorchChanged(next)
                    }) {
                        Icon(
                            if (uiState.torchEnabled) Icons.Default.FlashOff else Icons.Default.FlashOn,
                            contentDescription = "Lanterna",
                        )
                    }
                    IconButton(onClick = onHistory) { Icon(Icons.Default.History, contentDescription = "Histórico") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (!uiState.allSidesCaptured) {
                Surface(shadowElevation = 8.dp, color = MaterialTheme.colorScheme.surface) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Button(
                            onClick = {
                                viewModel.onCaptureStarted()
                                cameraController.takePicture(
                                    executor,
                                    object : ImageCapture.OnImageCapturedCallback() {
                                        override fun onCaptureSuccess(image: ImageProxy) {
                                            val mediaImage = image.image
                                            if (mediaImage == null) {
                                                image.close()
                                                viewModel.onCaptureError("Não foi possível obter a imagem.")
                                                return
                                            }
                                            processCapturedImage(
                                                mediaImage = mediaImage,
                                                rotationDegrees = image.imageInfo.rotationDegrees,
                                                recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS),
                                                onSuccess = { viewModel.onSideCaptured(it) },
                                                onFailure = { viewModel.onCaptureError("Falha ao analisar a captura.") },
                                                onComplete = { image.close() },
                                            )
                                        }

                                        override fun onError(exception: ImageCaptureException) {
                                            viewModel.onCaptureError("Falha: ${exception.message ?: "erro"}")
                                        }
                                    }
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = hasCameraPermission && !uiState.isCaptureInProgress,
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            if (uiState.isCaptureInProgress) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            } else {
                                Icon(Icons.Default.CameraAlt, contentDescription = null)
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(if (uiState.isCaptureInProgress) "A captar…" else "Captar ${uiState.currentSide.label}")
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        if (!hasCameraPermission) {
            Column(
                modifier = Modifier.fillMaxSize().padding(innerPadding).padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(24.dp))
                Text("Acesso à câmara necessário", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                Text("O MedLens Safe precisa da câmara para ler as embalagens de medicamentos.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(24.dp))
                Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                    Text("Conceder permissão")
                }
            }
        } else {
            val cameraClosed = uiState.allSidesCaptured

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (!cameraClosed) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(260.dp)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    ) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                PreviewView(ctx).apply {
                                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                                    scaleType = PreviewView.ScaleType.FILL_CENTER
                                    controller = cameraController
                                }
                            },
                            update = { it.controller = cameraController },
                        )

                        TextOverlay(textBlocks = uiState.textBlocks, modifier = Modifier.fillMaxSize())

                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.88f))
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                        ) {
                            Text(
                                uiState.currentSide.hint,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Side progress chips
                    SideProgressBar(
                        capturedSides = uiState.sideCaptures.map { it.side },
                        currentSide = uiState.currentSide,
                    )

                    if (!cameraClosed) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { viewModel.skipCurrentSide() }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) {
                                Icon(Icons.Default.SkipNext, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Saltar face", style = MaterialTheme.typography.labelLarge)
                            }
                            OutlinedButton(onClick = { viewModel.resetSession() }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Reiniciar", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    } else {
                        OutlinedButton(onClick = { viewModel.resetSession() }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Nova leitura", style = MaterialTheme.typography.labelLarge)
                        }
                    }

                    // Medication identification
                    val hasReport = uiState.enrichmentState.report != null || uiState.aiState.aiSummary.isNotBlank()
                    val hasIdentification = uiState.extractedInfo.medicineName.isNotBlank()

                    if (hasIdentification || hasReport) {
                        MedicationResultCard(
                            medicineName = uiState.extractedInfo.medicineName,
                            databaseReference = uiState.extractedInfo.databaseReference,
                            dosage = uiState.extractedInfo.dosage,
                            expiry = uiState.extractedInfo.expiry,
                        )
                    }

                    // Loading
                    if (uiState.enrichmentState.isLoading || uiState.aiState.isLoading) {
                        Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                            Row(
                                modifier = Modifier.padding(24.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 3.dp)
                                Text("A analisar medicamento…", style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }

                    // Report
                    if (hasReport) {
                        ReportCard(
                            report = uiState.enrichmentState.report,
                            aiSummary = uiState.aiState.aiSummary,
                            instructions = uiState.extractedInfo.instructions,
                            onShare = { shareCurrentResult(context, uiState.sharePayload()) },
                        )
                    }

                    // Errors
                    uiState.enrichmentState.factualError?.takeIf { it.isNotBlank() }?.let { error ->
                        ErrorCard(error)
                    }
                    uiState.aiState.errorMessage?.takeIf { it.isNotBlank() }?.let { error ->
                        ErrorCard(error)
                    }

                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
private fun ErrorCard(error: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Row(modifier = Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
            Text(error, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SideProgressBar(capturedSides: List<PackageSide>, currentSide: PackageSide) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PackageSide.entries.forEach { side ->
            val isDone = side in capturedSides
            val isCurrent = side == currentSide
            val bgColor = when {
                isDone -> MaterialTheme.colorScheme.primary
                isCurrent -> MaterialTheme.colorScheme.primaryContainer
                else -> MaterialTheme.colorScheme.surfaceContainerHigh
            }
            val textColor = when {
                isDone -> MaterialTheme.colorScheme.onPrimary
                isCurrent -> MaterialTheme.colorScheme.onPrimaryContainer
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            Surface(shape = RoundedCornerShape(20.dp), color = bgColor) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (isDone) Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(14.dp), tint = textColor)
                    Text(side.label, style = MaterialTheme.typography.labelMedium, color = textColor)
                }
            }
        }
    }
}

@Composable
private fun TextOverlay(textBlocks: List<TextBlockUi>, modifier: Modifier = Modifier) {
    val strokeColor = MaterialTheme.colorScheme.primary
    val fillColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
    Canvas(modifier = modifier) {
        textBlocks.take(6).forEach { block ->
            drawRoundRect(
                color = fillColor,
                topLeft = Offset(block.rect.left, block.rect.top),
                size = androidx.compose.ui.geometry.Size(block.rect.width(), block.rect.height()),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(10f, 10f),
            )
            drawRoundRect(
                color = strokeColor,
                topLeft = Offset(block.rect.left, block.rect.top),
                size = androidx.compose.ui.geometry.Size(block.rect.width(), block.rect.height()),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(10f, 10f),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2f),
            )
        }
    }
}

@Composable
private fun MedicationResultCard(medicineName: String, databaseReference: String, dosage: String, expiry: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Default.Medication, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                Text("Medicamento identificado", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            Text(medicineName.ifBlank { "Não identificado" }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            if (databaseReference.isNotBlank()) Text("Referência pública: $databaseReference", style = MaterialTheme.typography.bodyMedium)
            if (dosage.isNotBlank()) Text("Dosagem: $dosage", style = MaterialTheme.typography.bodyLarge)
            if (expiry.isNotBlank()) Text("Validade: $expiry", style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun ReportCard(
    report: MedicationKnowledgeReport?,
    aiSummary: String,
    instructions: List<String>,
    onShare: () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {

            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.MedicalServices, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                    Text("Análise completa", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                FilledTonalButton(onClick = onShare, shape = RoundedCornerShape(12.dp)) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Partilhar")
                }
            }

            // AI Summary
            if (aiSummary.isNotBlank()) {
                TopicCard(
                    icon = Icons.Default.AutoAwesome,
                    title = "Resumo da IA",
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(aiSummary, style = MaterialTheme.typography.bodyMedium)
                }
            }

            // Structured info from AI extraction
            if (instructions.isNotEmpty()) {
                val grouped = instructions.groupBy { line ->
                    val prefix = line.substringBefore(":", "").trim()
                    when {
                        prefix.startsWith("Uso habitual", ignoreCase = true) -> "Para que serve"
                        prefix.startsWith("Frequência", ignoreCase = true) -> "Posologia"
                        prefix.startsWith("Duração", ignoreCase = true) -> "Posologia"
                        prefix.startsWith("Alimentação", ignoreCase = true) -> "Alimentação e álcool"
                        prefix.startsWith("Conservação", ignoreCase = true) -> "Conservação"
                        prefix.startsWith("Efeito secundário", ignoreCase = true) -> "Efeitos secundários"
                        prefix.startsWith("Aviso", ignoreCase = true) -> "Precauções"
                        prefix.startsWith("Evitar", ignoreCase = true) -> "Precauções"
                        else -> "Informação adicional"
                    }
                }
                grouped.forEach { (topic, lines) ->
                    val icon = when (topic) {
                        "Para que serve" -> Icons.Default.Info
                        "Posologia" -> Icons.Default.Medication
                        "Alimentação e álcool" -> Icons.Default.LocalPharmacy
                        "Efeitos secundários" -> Icons.Default.Warning
                        "Precauções" -> Icons.Default.Warning
                        "Conservação" -> Icons.Default.Info
                        else -> Icons.Default.Info
                    }
                    ReportTopicSection(icon = icon, title = topic, items = lines.map { it.substringAfter(":").trim().ifBlank { it } })
                }
            }

            // Factual data from openFDA
            report?.let { r ->
                HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                Text("Dados clínicos oficiais", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)

                // Identification
                val names = (r.brandNames + r.genericNames).distinct()
                if (names.isNotEmpty() || r.manufacturer.isNotBlank()) {
                    ReportTopicSection(
                        icon = Icons.Default.Medication,
                        title = "Identificação",
                        items = buildList {
                            if (names.isNotEmpty()) add("Nomes: ${names.joinToString(", ")}")
                            if (r.manufacturer.isNotBlank()) add("Fabricante: ${r.manufacturer}")
                            if (r.productType.isNotBlank()) add("Tipo: ${r.productType}")
                            if (r.route.isNotEmpty()) add("Via: ${r.route.joinToString(", ")}")
                        }
                    )
                }

                ReportTopicSection(Icons.Default.Info, "Para que serve", r.purpose + r.indications)
                ReportTopicSection(Icons.Default.Medication, "Como tomar", r.dosageAndAdministration)
                ReportTopicSection(Icons.Default.Warning, "Contraindicações", r.contraindications)
                ReportTopicSection(Icons.Default.Warning, "Efeitos secundários", r.adverseReactions)
                ReportTopicSection(Icons.Default.LocalPharmacy, "Interações medicamentosas", r.drugInteractions)
                ReportTopicSection(Icons.Default.Warning, "Advertências", r.warnings + r.doNotUse)
                ReportTopicSection(Icons.Default.MedicalServices, "Consultar médico se", r.askDoctor + r.askDoctorOrPharmacist)
                ReportTopicSection(Icons.Default.Warning, "Parar utilização se", r.stopUse)
                ReportTopicSection(Icons.Default.Info, "Gravidez e amamentação", r.pregnancy)
                ReportTopicSection(Icons.Default.Info, "Conservação", r.storage)
                ReportTopicSection(Icons.Default.LocalPharmacy, "Substâncias e ingredientes", r.ingredients)
                ReportTopicSection(Icons.Default.Info, "Informação ao doente", r.patientInformation)

                Text(
                    "Fonte: ${r.source}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Disclaimer
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(12.dp),
            ) {
                Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                    Icon(Icons.Default.Info, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onErrorContainer)
                    Text(
                        "Esta informação é de apoio e não substitui o folheto informativo, a bula nem o aconselhamento de um profissional de saúde. Confirme sempre a posologia e indicações com o seu médico ou farmacêutico.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        }
    }
}

@Composable
private fun TopicCard(
    icon: ImageVector,
    title: String,
    containerColor: androidx.compose.ui.graphics.Color,
    content: @Composable () -> Unit,
) {
    Card(colors = CardDefaults.cardColors(containerColor = containerColor), shape = RoundedCornerShape(12.dp)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
            }
            content()
        }
    }
}

@Composable
private fun ReportTopicSection(icon: ImageVector, title: String, items: List<String>) {
    val cleaned = items.map { it.trim() }.filter { it.isNotBlank() }.distinct().take(5)
    if (cleaned.isEmpty()) return

    var expanded by remember { mutableStateOf(false) }
    val showToggle = cleaned.size > 2

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .let { if (showToggle) it.clickable { expanded = !expanded } else it },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
            }
            if (showToggle) {
                Icon(
                    if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = null, modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        val visible = if (expanded || !showToggle) cleaned else cleaned.take(2)
        visible.forEach { item ->
            Text("• $item", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 26.dp))
        }
        if (!expanded && showToggle) {
            Text("Ver mais…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 26.dp))
        }
    }
}

private fun processCapturedImage(
    mediaImage: Image,
    rotationDegrees: Int,
    recognizer: com.google.mlkit.vision.text.TextRecognizer,
    onSuccess: (String) -> Unit,
    onFailure: () -> Unit,
    onComplete: () -> Unit,
) {
    val inputImage = InputImage.fromMediaImage(mediaImage, rotationDegrees)
    recognizer.process(inputImage)
        .addOnSuccessListener { text -> onSuccess(text.text) }
        .addOnFailureListener { onFailure() }
        .addOnCompleteListener { recognizer.close(); onComplete() }
}

private fun shareCurrentResult(context: Context, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        putExtra(Intent.EXTRA_TEXT, text)
        type = "text/plain"
    }
    context.startActivity(Intent.createChooser(intent, "Partilhar análise"))
}
