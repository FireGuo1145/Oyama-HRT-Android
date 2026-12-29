package uk.mahiro.hrt.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme
import uk.mahiro.hrt.data.AppLang
import uk.mahiro.hrt.data.HrtAppData
import uk.mahiro.hrt.data.HrtStore
import uk.mahiro.hrt.domain.CalibrationResult
import uk.mahiro.hrt.domain.Ester
import uk.mahiro.hrt.domain.HRTMode
import uk.mahiro.hrt.domain.PkConstants
import uk.mahiro.hrt.domain.PkEngine
import uk.mahiro.hrt.domain.SimulationResult
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Save Overview as Picture page matching Oyama-s-HRT-Tracker's PicturePage / phone-zh-light.png:
 * toggles for showing current level, adjunct (CPA), date/time, chart title, target range,
 * dose markers, ahead forecast, and app footer, with live bitmap preview and PNG save.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PictureScreen(
    store: HrtStore,
    onShowToast: (String) -> Unit,
) {
    val context = LocalContext.current
    val data = store.data
    val sim = store.simulation
    val simAhead = store.simulationAhead
    val cal = store.calibration
    val isZh = data.lang == AppLang.ZH
    val cs = MochiTheme.colorScheme

    var showLevel by remember { mutableStateOf(true) }
    var showAdjunct by remember { mutableStateOf(true) }
    var showDateTime by remember { mutableStateOf(true) }
    var showTitle by remember { mutableStateOf(true) }
    var showTarget by remember { mutableStateOf(true) }
    var showDoses by remember { mutableStateOf(true) }
    var showAhead by remember { mutableStateOf(data.showPrediction) }
    var showFooter by remember { mutableStateOf(false) }
    var rangeIdx by remember { mutableIntStateOf(0) } // 7d / 30d

    val bgColor = cs.surface.toArgb()
    val fgColor = cs.onSurface.toArgb()
    val mutedColor = cs.onSurfaceVariant.toArgb()
    val primaryColor = cs.primary.toArgb()
    val tertiaryColor = cs.tertiary.toArgb()
    val gridColor = cs.outlineVariant.toArgb()

    val previewBitmap = remember(
        sim, simAhead, cal, data, showLevel, showAdjunct, showDateTime, showTitle, showTarget, showDoses, showAhead, showFooter, rangeIdx, bgColor, primaryColor,
    ) {
        renderOverviewBitmap(
            data = data,
            sim = sim,
            simAhead = simAhead,
            cal = cal,
            windowDays = if (rangeIdx == 0) 7 else 30,
            showLevel = showLevel,
            showAdjunct = showAdjunct,
            showDateTime = showDateTime,
            showTitle = showTitle,
            showTarget = showTarget,
            showDoses = showDoses,
            showAhead = showAhead,
            showFooter = showFooter,
            bgColor = bgColor,
            fgColor = fgColor,
            mutedColor = mutedColor,
            primaryColor = primaryColor,
            tertiaryColor = tertiaryColor,
            gridColor = gridColor,
        )
    }

    val savePngLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("image/png"),
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    previewBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
            }.onSuccess {
                onShowToast(if (isZh) "图片已保存" else "Picture saved")
            }.onFailure {
                onShowToast(if (isZh) "保存失败：${it.message}" else "Save failed")
            }
        }
    }

    val dateStamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    MochiLazyCompactTitleScaffold(
        title = if (isZh) "保存为图片" else "Save as Picture",
        navigationIcon = { MochiBackButton() },
    ) {
        item(key = "preview") {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MochiListCard {
                    Image(
                        bitmap = previewBitmap.asImageBitmap(),
                        contentDescription = if (isZh) "图片预览" else "Picture preview",
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(previewBitmap.width.toFloat() / previewBitmap.height.toFloat()),
                    )
                }

                MochiSegmentedControl(
                    selectedIndex = rangeIdx,
                    onSelect = { rangeIdx = it },
                    items = if (isZh) persistentListOf("近 7 天", "近 30 天") else persistentListOf("7 days", "30 days"),
                    modifier = Modifier.fillMaxWidth(),
                )

                Text(
                    text = if (isZh) "显示内容" else "Include in picture",
                    style = MochiTheme.textStyles.footnote,
                    color = cs.onSurfaceVariant,
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MochiChip(selected = showLevel, onClick = { showLevel = !showLevel }, label = if (isZh) "当前浓度" else "Current level")
                    MochiChip(selected = showAdjunct, onClick = { showAdjunct = !showAdjunct }, label = if (isZh) "CPA / 辅助药" else "CPA / Adjunct")
                    MochiChip(selected = showDateTime, onClick = { showDateTime = !showDateTime }, label = if (isZh) "日期和时间" else "Date & time")
                    MochiChip(selected = showTitle, onClick = { showTitle = !showTitle }, label = if (isZh) "图表标题" else "Chart title")
                    MochiChip(selected = showTarget, onClick = { showTarget = !showTarget }, label = if (isZh) "目标范围" else "Target range")
                    MochiChip(selected = showDoses, onClick = { showDoses = !showDoses }, label = if (isZh) "用药标记" else "Dose markers")
                    MochiChip(selected = showAhead, onClick = { showAhead = !showAhead }, label = if (isZh) "此刻之后的预测" else "Forecast ahead")
                    MochiChip(selected = showFooter, onClick = { showFooter = !showFooter }, label = if (isZh) "应用名称" else "App name")
                }

                Spacer(Modifier.height(6.dp))
                MochiButton(
                    onClick = { savePngLauncher.launch("oyama-hrt-$dateStamp.png") },
                    style = MochiButtonStyle.Filled,
                ) {
                    Text(if (isZh) "保存图片 (.png)" else "Save PNG")
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

private fun renderOverviewBitmap(
    data: HrtAppData,
    sim: SimulationResult?,
    simAhead: SimulationResult?,
    cal: CalibrationResult,
    windowDays: Int,
    showLevel: Boolean,
    showAdjunct: Boolean,
    showDateTime: Boolean,
    showTitle: Boolean,
    showTarget: Boolean,
    showDoses: Boolean,
    showAhead: Boolean,
    showFooter: Boolean,
    bgColor: Int,
    fgColor: Int,
    mutedColor: Int,
    primaryColor: Int,
    tertiaryColor: Int,
    gridColor: Int,
): Bitmap {
    val w = 1080
    val h = 1120
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    canvas.drawColor(bgColor)

    val isZh = data.lang == AppLang.ZH
    val isT = data.mode == HRTMode.TRANSMASC
    val nowH = System.currentTimeMillis() / 3600_000.0
    val pad = 72f
    var y = 84f

    val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = mutedColor; textSize = 34f }
    val heroPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fgColor; textSize = 96f; isFakeBoldText = false }
    val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = mutedColor; textSize = 40f }
    val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tertiaryColor; textSize = 42f }

    if (showDateTime) {
        canvas.drawText(Formatters.formatDateTime(nowH, data.lang), pad, y, titlePaint)
        y += 52f
    }

    val rawNow = if (isT) PkEngine.tAt(sim, nowH) else PkEngine.e2At(sim, nowH)
    val canonNow = if (isT) rawNow else rawNow * cal.factorFn(nowH)
    val dispNow = Formatters.convertPrimary(canonNow, data)
    val unit = Formatters.primaryUnit(data)

    val adjunct = data.activeModeData.events.map { it.ester }
        .firstOrNull { PkConstants.isModeledAdjunct(it) && (it != Ester.BICA || data.bicaModelEnabled) }

    if (showLevel) {
        val hName = if (isT) (if (isZh) "总睾酮" else "Testosterone") else (if (isZh) "雌二醇" else "Estradiol")
        canvas.drawText(hName, pad, y, titlePaint)
        y += 96f
        val valStr = if (canonNow > 0.05) String.format(Locale.US, "%.1f", dispNow) else "--"
        canvas.drawText(valStr, pad, y, heroPaint)
        val valW = heroPaint.measureText(valStr)
        canvas.drawText(" $unit", pad + valW, y - 6f, unitPaint)

        if (showAdjunct && adjunct != null) {
            val adjNow = PkEngine.adjunctAt(sim, adjunct, nowH)
            if (adjNow >= PkConstants.CPA_MIN_NGML) {
                val adjStr = "${adjunct.wire} ${String.format(Locale.US, "%.1f", adjNow)} ng/mL"
                val aw = subPaint.measureText(adjStr)
                canvas.drawText(adjStr, w - pad - aw, y - 8f, subPaint)
            }
        }
        y += 58f
    }

    if (showTitle) {
        val chartTitle = if (isZh) "激素浓度曲线（近 ${windowDays} 天）" else "Hormone level timeline (${windowDays}d)"
        canvas.drawText(chartTitle, pad, y, titlePaint)
        y += 42f
    }

    // Plot box
    val plotLeft = pad + 78f
    val plotRight = w - pad
    val plotTop = y + 20f
    val plotBottom = h - (if (showFooter) 130f else 84f)
    val plotW = plotRight - plotLeft
    val plotH = plotBottom - plotTop

    if (sim != null && sim.timeH.size >= 2) {
        val halfFuture = min(windowDays * 0.35, 7.0) * 24.0
        val maxH = nowH + halfFuture
        val minH = maxH - windowDays * 24.0
        val spanH = max(1.0, maxH - minH)
        val useAhead = showAhead && simAhead != null

        fun evalP(t: Double): Double {
            val src = if (useAhead && t > nowH) simAhead!! else sim
            val raw = if (isT) PkEngine.tAt(src, t) else PkEngine.e2At(src, t)
            return Formatters.convertPrimary(if (isT) raw else raw * cal.factorFn(t), data)
        }

        val samples = 120
        val xs = DoubleArray(samples) { i -> minH + spanH * i / (samples - 1) }
        val ys = DoubleArray(samples) { i -> evalP(xs[i]) }
        val range = if (isT) data.targetRanges.transmasc else data.targetRanges.transfem
        val tMin = Formatters.convertPrimary(range.min, data)
        val tMax = Formatters.convertPrimary(range.max, data)
        val yMax = max(if (showTarget && range.enabled) tMax * 1.25 else 50.0, ceil((ys.maxOrNull() ?: 50.0) * 1.18 / 50.0) * 50.0).coerceAtLeast(50.0)

        fun xOf(t: Double) = plotLeft + ((t - minH) / spanH).toFloat().coerceIn(0f, 1f) * plotW
        fun yOf(v: Double) = plotBottom - (v / yMax).toFloat().coerceIn(0f, 1f) * plotH

        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = gridColor; strokeWidth = 2f }
        val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = mutedColor; textSize = 28f; textAlign = Paint.Align.RIGHT }

        for (i in 0..4) {
            val v = yMax * i / 4.0
            val gy = yOf(v)
            canvas.drawLine(plotLeft, gy, plotRight, gy, gridPaint)
            canvas.drawText(Formatters.trimZero(v), plotLeft - 14f, gy + 10f, axisPaint)
        }

        if (showTarget && range.enabled && tMax > tMin) {
            val bandPaint = Paint().apply { color = primaryColor; alpha = 28 }
            canvas.drawRect(plotLeft, yOf(tMax), plotRight, yOf(tMin), bandPaint)
        }

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryColor
            style = Paint.Style.STROKE
            strokeWidth = 7f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val dashPaint = Paint(linePaint).apply {
            alpha = 180
            pathEffect = DashPathEffect(floatArrayOf(18f, 14f), 0f)
        }

        val pSolid = Path()
        val pDash = Path()
        var s0 = false
        var d0 = false
        for (i in 0 until samples) {
            val px = xOf(xs[i])
            val py = yOf(ys[i])
            if (!useAhead || xs[i] <= nowH) {
                if (!s0) { pSolid.moveTo(px, py); s0 = true } else pSolid.lineTo(px, py)
            }
            if (useAhead && (xs[i] >= nowH || (i + 1 < samples && xs[i + 1] > nowH))) {
                if (!d0) { pDash.moveTo(px, py); d0 = true } else pDash.lineTo(px, py)
            }
        }
        if (s0) canvas.drawPath(pSolid, linePaint)
        if (d0) canvas.drawPath(pDash, dashPaint)

        // Now vertical dashed line
        val nx = xOf(nowH)
        val nowLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = mutedColor
            strokeWidth = 3f
            pathEffect = DashPathEffect(floatArrayOf(12f, 12f), 0f)
        }
        canvas.drawLine(nx, plotTop, nx, plotBottom, nowLinePaint)
        val dotFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = primaryColor }
        canvas.drawCircle(nx, yOf(evalP(nowH)), 11f, dotFill)

        // Dose dots
        if (showDoses) {
            val dotStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = primaryColor; style = Paint.Style.STROKE; strokeWidth = 4f }
            val dotBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bgColor }
            for (ev in data.activeModeData.events) {
                if (ev.timeH in minH..maxH) {
                    val mx = xOf(ev.timeH)
                    val my = yOf(evalP(ev.timeH))
                    canvas.drawCircle(mx, my, 9f, dotBg)
                    canvas.drawCircle(mx, my, 7f, dotStroke)
                }
            }
        }

        // X date ticks
        val xPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = mutedColor; textSize = 28f; textAlign = Paint.Align.CENTER }
        listOf(0.0, 0.33, 0.67, 1.0).forEach { f ->
            canvas.drawText(Formatters.formatShortDate(minH + spanH * f, data.lang), plotLeft + plotW * f.toFloat(), plotBottom + 42f, xPaint)
        }
    }

    if (showFooter) {
        val footPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = mutedColor; textSize = 28f }
        canvas.drawText("Oyama's HRT Tracker (Local)", pad, h - 38f, footPaint)
    }

    return bmp
}
