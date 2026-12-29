package uk.mahiro.hrt.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.Text
import ui.feice.mochi.theme.MochiTheme
import uk.mahiro.hrt.data.AppLang
import uk.mahiro.hrt.data.HrtAppData
import uk.mahiro.hrt.domain.CalibrationPoint
import uk.mahiro.hrt.domain.CalibrationResult
import uk.mahiro.hrt.domain.DoseEvent
import uk.mahiro.hrt.domain.Ester
import uk.mahiro.hrt.domain.HRTMode
import uk.mahiro.hrt.domain.PkConstants
import uk.mahiro.hrt.domain.PkEngine
import uk.mahiro.hrt.domain.Route
import uk.mahiro.hrt.domain.SimulationResult
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * Horizontal ruler gauge beneath the hero hormone concentration readout.
 */
@Composable
fun HormoneRulerGauge(
    canonicalValue: Double,
    targetMin: Double,
    targetMax: Double,
    targetEnabled: Boolean,
    isTransmasc: Boolean,
    modifier: Modifier = Modifier,
) {
    val cs = MochiTheme.colorScheme
    val maxScale = if (isTransmasc) max(1200.0, max(canonicalValue * 1.2, targetMax * 1.2))
    else max(400.0, max(canonicalValue * 1.2, targetMax * 1.5))

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp)
                .drawWithCache {
                    val w = size.width
                    val h = size.height
                    val tickCount = 40
                    val primary = cs.primary
                    val primarySoft = cs.primary.copy(alpha = 0.7f)
                    val outline = cs.outlineVariant
                    val curX = (canonicalValue / maxScale).coerceIn(0.0, 1.0).toFloat() * w
                    onDrawBehind {
                        for (i in 0..tickCount) {
                            val frac = i.toFloat() / tickCount
                            val x = frac * w
                            val v = frac * maxScale
                            val inTarget = targetEnabled && v in targetMin..targetMax
                            val isMajor = i % 5 == 0
                            val tickH = if (isMajor) h * 0.65f else h * 0.38f
                            val top = (h - tickH) / 2f
                            drawLine(
                                color = if (inTarget) primarySoft else outline,
                                start = Offset(x, top),
                                end = Offset(x, top + tickH),
                                strokeWidth = if (isMajor) 2.2f else 1.4f,
                                cap = StrokeCap.Round,
                            )
                        }
                        if (canonicalValue > 0.0) {
                            drawLine(
                                color = primary,
                                start = Offset(curX, 0f),
                                end = Offset(curX, h),
                                strokeWidth = 5f,
                                cap = StrokeCap.Round,
                            )
                        }
                    }
                },
        )
        if (targetEnabled) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(text = "0", style = MochiTheme.textStyles.labelSmall, color = cs.onSurfaceVariant)
                Text(
                    text = "${Formatters.trimZero(targetMin)} – ${Formatters.trimZero(targetMax)}",
                    style = MochiTheme.textStyles.labelSmall,
                    color = cs.primary,
                )
                Text(text = Formatters.trimZero(maxScale), style = MochiTheme.textStyles.labelSmall, color = cs.onSurfaceVariant)
            }
        }
    }
}

private class CachedTimelinePlot(
    val minH: Double,
    val maxH: Double,
    val spanH: Double,
    val xs: DoubleArray,
    val pYs: DoubleArray,
    val sYs: DoubleArray?,
    val pMax: Double,
    val sMax: Double,
    val targetMinDisp: Double,
    val targetMaxDisp: Double,
    val showTarget: Boolean,
    val nowPrimary: Double,
    val nowSecondary: Double,
    val primaryDosePts: List<Pair<Double, Double>>,
    val secondaryDosePts: List<Pair<Double, Double>>,
    val visibleLabs: List<Pair<Double, Double>>,
)

/**
 * High-performance Split-Plot Hormone Level Timeline with cached sampling & Path objects
 * (zero per-frame Path allocations during scroll / liquid glass backdrop capture).
 */
@Composable
fun HormoneTimelineChart(
    sim: SimulationResult?,
    simAhead: SimulationResult?,
    calibration: CalibrationResult,
    data: HrtAppData,
    windowDays: Int?,
    modifier: Modifier = Modifier,
) {
    val cs = MochiTheme.colorScheme
    val isZh = data.lang == AppLang.ZH
    val nowH = remember(sim) { System.currentTimeMillis() / 3600_000.0 }
    var scrubFrac by remember(sim, windowDays) { mutableStateOf<Float?>(null) }
    var panShiftH by remember(windowDays) { mutableDoubleStateOf(0.0) }

    val events = data.activeModeData.events
    val isT = data.mode == HRTMode.TRANSMASC
    val hasPrimaryHormone = remember(events, isT) {
        if (isT) events.any { PkConstants.isTestosteroneEster(it.ester) }
        else events.any { PkConstants.isEstradiolEster(it.ester) }
    }

    val adjunctEsters = remember(events, data.bicaModelEnabled) {
        events
            .map { it.ester }
            .filter { PkConstants.isModeledAdjunct(it) && (it != Ester.BICA || data.bicaModelEnabled) }
            .distinct()
            .sortedBy { if (it == Ester.CPA) 0 else 1 }
    }
    var pickedAdjunct by remember(adjunctEsters) { mutableStateOf(adjunctEsters.firstOrNull()) }
    if (pickedAdjunct != null && pickedAdjunct !in adjunctEsters) pickedAdjunct = adjunctEsters.firstOrNull()

    val primaryAdjunct: Ester? = if (!hasPrimaryHormone) pickedAdjunct else null
    val secondaryAdjunct: Ester? = if (hasPrimaryHormone) pickedAdjunct else null

    if (sim == null || sim.timeH.size < 2) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(180.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (isZh) "记录一次用药后即可生成激素浓度曲线" else "Log a dose to see your hormone level timeline",
                style = MochiTheme.textStyles.subhead,
                color = cs.onSurfaceVariant,
            )
        }
        return
    }

    val useAhead = data.showPrediction && simAhead != null
    val errorSdFn = if (!isT && primaryAdjunct == null) calibration.errorSdFn else null

    val plot = remember(
        sim, simAhead, calibration, data.mode, data.usePmolForE2, data.useNmolForT,
        data.targetRanges, data.showPrediction, windowDays, panShiftH, primaryAdjunct, secondaryAdjunct, events,
    ) {
        val fullMin = sim.timeH.first()
        val fullMax = max(sim.timeH.last(), simAhead?.timeH?.last() ?: sim.timeH.last())
        val minH: Double
        val maxH: Double
        if (windowDays != null) {
            val span = windowDays * 24.0
            val center = (nowH + panShiftH).coerceIn(fullMin + span * 0.25, fullMax - span * 0.1)
            val halfFuture = min(windowDays * 0.35, 7.0) * 24.0
            maxH = center + halfFuture
            minH = maxH - span
        } else {
            minH = fullMin
            maxH = fullMax
        }
        val spanH = max(1.0, maxH - minH)

        fun evalP(t: Double): Double {
            val src = if (useAhead && t > nowH) simAhead else sim
            if (primaryAdjunct != null) return PkEngine.adjunctAt(src, primaryAdjunct, t)
            val raw = if (isT) PkEngine.tAt(src, t) else PkEngine.e2At(src, t)
            val calVal = if (isT) raw else raw * calibration.factorFn(t)
            return Formatters.convertPrimary(calVal, data)
        }

        fun evalS(t: Double): Double {
            val adj = secondaryAdjunct ?: return 0.0
            val src = if (useAhead && t > nowH) simAhead else sim
            return PkEngine.adjunctAt(src, adj, t)
        }

        val samples = 120
        val xs = DoubleArray(samples) { i -> minH + spanH * i / (samples - 1) }
        val pYs = DoubleArray(samples) { i -> evalP(xs[i]) }
        val sYs = if (secondaryAdjunct != null) DoubleArray(samples) { i -> evalS(xs[i]) } else null

        val range = if (isT) data.targetRanges.transmasc else data.targetRanges.transfem
        val showTarget = primaryAdjunct == null && range.enabled
        val targetMinDisp = Formatters.convertPrimary(range.min, data)
        val targetMaxDisp = Formatters.convertPrimary(range.max, data)

        val visibleLabs = if (primaryAdjunct == null) {
            calibration.points.filter { it.timeH in minH..maxH }.map { it.timeH to Formatters.convertPrimary(it.obsPgMl, data) }
        } else emptyList()
        val maxLabDisp = visibleLabs.maxOfOrNull { it.second } ?: 0.0
        val peakP = max(pYs.maxOrNull() ?: 0.0, maxLabDisp)
        val pStep = if (primaryAdjunct != null) max(1.0, ceil(peakP * 1.2 / 4.0)) else 50.0
        val pMax = if (primaryAdjunct != null) {
            max(1.0, ceil(peakP * 1.25 / pStep) * pStep)
        } else {
            max(if (showTarget) targetMaxDisp * 1.25 else 50.0, ceil(peakP * 1.18 / 50.0) * 50.0).coerceAtLeast(50.0)
        }
        val sMax = max(1.0, ceil((sYs?.maxOrNull() ?: 0.0) * 1.25 * 2.0) / 2.0)

        val pDoses = mutableListOf<Pair<Double, Double>>()
        val sDoses = mutableListOf<Pair<Double, Double>>()
        for (ev in events) {
            if (ev.timeH !in minH..maxH || ev.route == Route.PATCH_REMOVE || PkConstants.isUnmodelledDrug(ev.ester)) continue
            val belongsP = when {
                primaryAdjunct != null -> ev.ester == primaryAdjunct
                isT -> PkConstants.isTestosteroneEster(ev.ester)
                else -> PkConstants.isEstradiolEster(ev.ester)
            }
            if (belongsP) pDoses.add(ev.timeH to evalP(ev.timeH))
            if (secondaryAdjunct != null && ev.ester == secondaryAdjunct) sDoses.add(ev.timeH to evalS(ev.timeH))
        }

        CachedTimelinePlot(
            minH = minH, maxH = maxH, spanH = spanH, xs = xs, pYs = pYs, sYs = sYs,
            pMax = pMax, sMax = sMax, targetMinDisp = targetMinDisp, targetMaxDisp = targetMaxDisp,
            showTarget = showTarget, nowPrimary = evalP(nowH), nowSecondary = evalS(nowH),
            primaryDosePts = pDoses, secondaryDosePts = sDoses, visibleLabs = visibleLabs,
        )
    }

    val primaryUnit = if (primaryAdjunct != null) "ng/mL" else Formatters.primaryUnit(data)
    val primaryLabel = when {
        primaryAdjunct != null -> Formatters.esterLabel(primaryAdjunct, null, data.lang)
        isT -> if (isZh) "总睾酮" else "Testosterone"
        else -> if (isZh) "雌二醇" else "Estradiol"
    }

    Column(modifier = modifier.fillMaxWidth()) {
        if (adjunctEsters.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                adjunctEsters.forEach { adj ->
                    MochiChip(
                        selected = pickedAdjunct == adj,
                        onClick = { pickedAdjunct = adj },
                        label = Formatters.esterLabel(adj, null, data.lang),
                    )
                }
            }
        }

        // Scrub readout or legend
        val sf = scrubFrac
        if (sf != null) {
            val tQuery = plot.minH + sf * plot.spanH
            val pVal = PkEngine.interpolateSeries(plot.xs, plot.pYs, tQuery)
            val sVal = plot.sYs?.let { PkEngine.interpolateSeries(plot.xs, it, tQuery) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = Formatters.formatDateTime(tQuery, data.lang),
                    style = MochiTheme.textStyles.footnote,
                    color = cs.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "${String.format(Locale.US, "%.1f", pVal)} $primaryUnit",
                        style = MochiTheme.textStyles.footnote,
                        color = cs.primary,
                    )
                    if (sVal != null && secondaryAdjunct != null) {
                        Text(
                            text = "${secondaryAdjunct.wire} ${String.format(Locale.US, "%.1f", sVal)} ng/mL",
                            style = MochiTheme.textStyles.footnote,
                            color = cs.tertiary,
                        )
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "━ $primaryLabel ($primaryUnit)" + if (useAhead) (if (isZh) "  ┄ 预测" else "  ┄ Forecast") else "",
                    style = MochiTheme.textStyles.labelSmall,
                    color = cs.primary,
                )
                if (windowDays != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        MochiChip(selected = false, onClick = { panShiftH -= windowDays * 12.0 }, label = "‹")
                        if (panShiftH != 0.0) {
                            MochiChip(selected = false, onClick = { panShiftH = 0.0 }, label = if (isZh) "今" else "Now")
                        }
                        MochiChip(selected = false, onClick = { panShiftH += windowDays * 12.0 }, label = "›")
                    }
                }
            }
        }

        // ---- TOP PLOT (Path objects cached inside drawWithCache!) ----
        val pTicks = remember(plot.pMax) { listOf(plot.pMax, plot.pMax * 0.75, plot.pMax * 0.5, plot.pMax * 0.25, 0.0) }
        Row(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .height(185.dp)
                    .padding(end = 6.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                pTicks.forEach { v ->
                    Text(text = Formatters.trimZero(v), style = MochiTheme.textStyles.labelSmall, color = cs.onSurfaceVariant)
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(185.dp)
                    .pointerInput(plot.minH, plot.maxH) {
                        detectTapGestures { offset -> scrubFrac = (offset.x / size.width).coerceIn(0f, 1f) }
                    }
                    .pointerInput(plot.minH, plot.maxH) {
                        detectHorizontalDragGestures(
                            onDragEnd = { scrubFrac = null },
                            onDragCancel = { scrubFrac = null },
                            onHorizontalDrag = { change, _ -> scrubFrac = (change.position.x / size.width).coerceIn(0f, 1f) },
                        )
                    }
                    .drawWithCache {
                        val w = size.width
                        val h = size.height
                        fun xOf(t: Double): Float = ((t - plot.minH) / plot.spanH).toFloat().coerceIn(0f, 1f) * w
                        fun yOf(v: Double): Float = h - (v / plot.pMax).toFloat().coerceIn(0f, 1f) * h

                        val fillPath = Path().apply {
                            moveTo(0f, h)
                            for (i in plot.xs.indices) lineTo(xOf(plot.xs[i]), yOf(plot.pYs[i]))
                            lineTo(w, h)
                            close()
                        }
                        val bandPath = if (errorSdFn != null) {
                            Path().apply {
                                for (i in plot.xs.indices) {
                                    val sd = errorSdFn(plot.xs[i])
                                    val px = xOf(plot.xs[i])
                                    val py = yOf(plot.pYs[i] * exp(sd))
                                    if (i == 0) moveTo(px, py) else lineTo(px, py)
                                }
                                for (i in plot.xs.indices.reversed()) {
                                    val sd = errorSdFn(plot.xs[i])
                                    lineTo(xOf(plot.xs[i]), yOf(plot.pYs[i] * exp(-sd)))
                                }
                                close()
                            }
                        } else null

                        val solidPath = Path()
                        val dashedPath = Path()
                        var startedSolid = false
                        var startedDashed = false
                        for (i in plot.xs.indices) {
                            val px = xOf(plot.xs[i])
                            val py = yOf(plot.pYs[i])
                            if (!useAhead || plot.xs[i] <= nowH) {
                                if (!startedSolid) { solidPath.moveTo(px, py); startedSolid = true } else solidPath.lineTo(px, py)
                            }
                            if (useAhead && (plot.xs[i] >= nowH || (i + 1 < plot.xs.size && plot.xs[i + 1] > nowH))) {
                                if (!startedDashed) { dashedPath.moveTo(px, py); startedDashed = true } else dashedPath.lineTo(px, py)
                            }
                        }

                        val labPaths = plot.visibleLabs.map { (lt, lv) ->
                            val lx = xOf(lt)
                            val ly = yOf(lv)
                            val r = 8f
                            Path().apply {
                                moveTo(lx, ly - r); lineTo(lx + r, ly); lineTo(lx, ly + r); lineTo(lx - r, ly); close()
                            }
                        }

                        val solidStroke = Stroke(width = 4.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        val dashStroke = Stroke(width = 4f, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 9f)))
                        val nowDash = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))
                        val doseStroke = Stroke(width = 2.5f)
                        val labStroke = Stroke(width = 3f)

                        onDrawBehind {
                            pTicks.forEach { v ->
                                val y = yOf(v)
                                drawLine(cs.outlineVariant.copy(alpha = 0.45f), Offset(0f, y), Offset(w, y), 1f)
                            }
                            if (plot.showTarget && plot.targetMaxDisp > plot.targetMinDisp) {
                                val topY = yOf(plot.targetMaxDisp)
                                val botY = yOf(plot.targetMinDisp)
                                drawRect(cs.primary.copy(alpha = 0.09f), Offset(0f, topY), Size(w, max(0f, botY - topY)))
                            }
                            if (bandPath != null) drawPath(bandPath, color = cs.primary.copy(alpha = 0.14f))
                            drawPath(fillPath, color = cs.primary.copy(alpha = 0.06f))
                            if (startedSolid) drawPath(solidPath, color = cs.primary, style = solidStroke)
                            if (startedDashed) drawPath(dashedPath, color = cs.primary.copy(alpha = 0.72f), style = dashStroke)

                            for ((dt, dv) in plot.primaryDosePts) {
                                val c = Offset(xOf(dt), yOf(dv))
                                drawCircle(color = cs.surface, radius = 6.5f, center = c)
                                drawCircle(color = cs.primary, radius = 4.5f, center = c, style = doseStroke)
                            }

                            if (nowH in plot.minH..plot.maxH) {
                                val nx = xOf(nowH)
                                drawLine(cs.onSurfaceVariant.copy(alpha = 0.55f), Offset(nx, 0f), Offset(nx, h), 2f, pathEffect = nowDash)
                                val nc = Offset(nx, yOf(plot.nowPrimary))
                                drawCircle(color = cs.surface, radius = 9f, center = nc)
                                drawCircle(color = cs.primary, radius = 6f, center = nc)
                            }

                            for (diamond in labPaths) {
                                drawPath(diamond, color = cs.surface)
                                drawPath(diamond, color = cs.primary, style = labStroke)
                            }

                            val curSf = scrubFrac
                            if (curSf != null) {
                                val sx = curSf * w
                                drawLine(cs.primary.copy(alpha = 0.8f), Offset(sx, 0f), Offset(sx, h), 2.5f)
                            }
                        }
                    },
            )
        }

        // ---- BOTTOM SPLIT PLOT: CPA / Modeled Adjunct ----
        if (secondaryAdjunct != null && plot.sYs != null) {
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "━ ${Formatters.esterLabel(secondaryAdjunct, null, data.lang)} (ng/mL)",
                    style = MochiTheme.textStyles.labelSmall,
                    color = cs.tertiary,
                )
                Text(
                    text = if (plot.nowSecondary >= PkConstants.CPA_MIN_NGML) "${String.format(Locale.US, "%.1f", plot.nowSecondary)} ng/mL" else "--",
                    style = MochiTheme.textStyles.labelSmall,
                    color = cs.onSurfaceVariant,
                )
            }
            val sTicks = remember(plot.sMax) { listOf(plot.sMax, plot.sMax * 0.5, 0.0) }
            Row(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .height(92.dp)
                        .padding(end = 6.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End,
                ) {
                    sTicks.forEach { v ->
                        Text(text = Formatters.trimZero(v), style = MochiTheme.textStyles.labelSmall, color = cs.onSurfaceVariant)
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(92.dp)
                        .pointerInput(plot.minH, plot.maxH) {
                            detectTapGestures { offset -> scrubFrac = (offset.x / size.width).coerceIn(0f, 1f) }
                        }
                        .pointerInput(plot.minH, plot.maxH) {
                            detectHorizontalDragGestures(
                                onDragEnd = { scrubFrac = null },
                                onDragCancel = { scrubFrac = null },
                                onHorizontalDrag = { change, _ -> scrubFrac = (change.position.x / size.width).coerceIn(0f, 1f) },
                            )
                        }
                        .drawWithCache {
                            val w = size.width
                            val h = size.height
                            fun xOf(t: Double): Float = ((t - plot.minH) / plot.spanH).toFloat().coerceIn(0f, 1f) * w
                            fun yOf(v: Double): Float = h - (v / plot.sMax).toFloat().coerceIn(0f, 1f) * h

                            val fillS = Path().apply {
                                moveTo(0f, h)
                                for (i in plot.xs.indices) lineTo(xOf(plot.xs[i]), yOf(plot.sYs[i]))
                                lineTo(w, h)
                                close()
                            }
                            val solidS = Path()
                            val dashedS = Path()
                            var sSolid = false
                            var sDash = false
                            for (i in plot.xs.indices) {
                                val px = xOf(plot.xs[i])
                                val py = yOf(plot.sYs[i])
                                if (!useAhead || plot.xs[i] <= nowH) {
                                    if (!sSolid) { solidS.moveTo(px, py); sSolid = true } else solidS.lineTo(px, py)
                                }
                                if (useAhead && (plot.xs[i] >= nowH || (i + 1 < plot.xs.size && plot.xs[i + 1] > nowH))) {
                                    if (!sDash) { dashedS.moveTo(px, py); sDash = true } else dashedS.lineTo(px, py)
                                }
                            }
                            val solidStroke = Stroke(width = 3.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                            val dashStroke = Stroke(width = 3.5f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
                            val nowDash = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))
                            val doseStroke = Stroke(width = 2.2f)

                            onDrawBehind {
                                sTicks.forEach { v ->
                                    val y = yOf(v)
                                    drawLine(cs.outlineVariant.copy(alpha = 0.45f), Offset(0f, y), Offset(w, y), 1f)
                                }
                                drawPath(fillS, color = cs.tertiary.copy(alpha = 0.08f))
                                if (sSolid) drawPath(solidS, color = cs.tertiary, style = solidStroke)
                                if (sDash) drawPath(dashedS, color = cs.tertiary.copy(alpha = 0.72f), style = dashStroke)

                                for ((dt, dv) in plot.secondaryDosePts) {
                                    val c = Offset(xOf(dt), yOf(dv))
                                    drawCircle(color = cs.surface, radius = 5.5f, center = c)
                                    drawCircle(color = cs.tertiary, radius = 3.8f, center = c, style = doseStroke)
                                }
                                if (nowH in plot.minH..plot.maxH) {
                                    val nx = xOf(nowH)
                                    drawLine(cs.onSurfaceVariant.copy(alpha = 0.5f), Offset(nx, 0f), Offset(nx, h), 2f, pathEffect = nowDash)
                                    val nc = Offset(nx, yOf(plot.nowSecondary))
                                    drawCircle(color = cs.surface, radius = 7f, center = nc)
                                    drawCircle(color = cs.tertiary, radius = 4.8f, center = nc)
                                }
                                val curSf = scrubFrac
                                if (curSf != null) {
                                    val sx = curSf * w
                                    drawLine(cs.tertiary.copy(alpha = 0.8f), Offset(sx, 0f), Offset(sx, h), 2.5f)
                                }
                            }
                        },
                )
            }
        }

        // X-axis date ticks
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 32.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            listOf(0.0, 0.33, 0.67, 1.0).forEach { f ->
                Text(
                    text = Formatters.formatShortDate(plot.minH + plot.spanH * f, data.lang),
                    style = MochiTheme.textStyles.labelSmall,
                    color = cs.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 16-week dose activity heatmap (drawWithCache optimized).
 */
@Composable
fun DoseHeatmapGrid(
    events: List<DoseEvent>,
    lang: AppLang,
    modifier: Modifier = Modifier,
) {
    val cs = MochiTheme.colorScheme
    val weeks = 16
    val totalDays = weeks * 7
    val todayDay = remember { floor(System.currentTimeMillis() / 86400_000.0).toLong() }
    val startDay = todayDay - (totalDays - 1)

    val countsByDay = remember(events, startDay) {
        val map = HashMap<Long, Int>()
        for (e in events) {
            val d = floor(e.timeH / 24.0).toLong()
            if (d in startDay..todayDay) map[d] = (map[d] ?: 0) + 1
        }
        map
    }
    val totalCount = remember(countsByDay) { countsByDay.values.sum() }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = if (lang == AppLang.ZH) "近 16 周用药分布" else "16-week dose activity",
                style = MochiTheme.textStyles.footnote,
                color = cs.onSurfaceVariant,
            )
            Text(
                text = if (lang == AppLang.ZH) "共 $totalCount 次" else "$totalCount doses",
                style = MochiTheme.textStyles.footnote,
                color = cs.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(8.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(92.dp)
                .drawWithCache {
                    val gap = 4.dp.toPx()
                    val cellW = (size.width - gap * (weeks - 1)) / weeks
                    val cellH = (size.height - gap * 6) / 7
                    val radius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                    val c0 = cs.surfaceContainerHighest.copy(alpha = 0.6f)
                    val c1 = cs.primary.copy(alpha = 0.40f)
                    val c2 = cs.primary.copy(alpha = 0.72f)
                    val c3 = cs.primary
                    onDrawBehind {
                        for (col in 0 until weeks) {
                            for (row in 0 until 7) {
                                val dayNum = startDay + col * 7 + row
                                val cnt = countsByDay[dayNum] ?: 0
                                val color = when {
                                    cnt == 0 -> c0
                                    cnt == 1 -> c1
                                    cnt == 2 -> c2
                                    else -> c3
                                }
                                drawRoundRect(
                                    color = color,
                                    topLeft = Offset(col * (cellW + gap), row * (cellH + gap)),
                                    size = Size(cellW, cellH),
                                    cornerRadius = radius,
                                )
                            }
                        }
                    }
                },
        )
    }
}

/**
 * Model vs Lab scatter chart (log-log) matching Oyama's HRT Tracker Labs tab.
 */
@Composable
fun ModelVsLabScatterChart(
    points: List<CalibrationPoint>,
    calibration: CalibrationResult,
    data: HrtAppData,
    modifier: Modifier = Modifier,
) {
    val cs = MochiTheme.colorScheme
    val isZh = data.lang == AppLang.ZH

    if (points.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(140.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (isZh) "添加抽血检查记录后可查看模型对比散点图" else "Add lab results to compare with model estimates",
                style = MochiTheme.textStyles.footnote,
                color = cs.onSurfaceVariant,
            )
        }
        return
    }

    val values = points.flatMap { listOf(it.obsPgMl, it.predPgMl, it.predPgMl * calibration.factorFn(it.timeH)) }
    val minVal = max(10.0, (values.minOrNull() ?: 20.0) * 0.7)
    val maxVal = max(minVal * 2.0, (values.maxOrNull() ?: 200.0) * 1.3)
    val logMin = ln(minVal)
    val logMax = ln(maxVal)
    val logSpan = max(0.1, logMax - logMin)

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(text = if (isZh) "○ 原始模型" else "○ Raw model", style = MochiTheme.textStyles.labelSmall, color = cs.onSurfaceVariant)
            Text(text = if (isZh) "● 校准后" else "● Calibrated", style = MochiTheme.textStyles.labelSmall, color = cs.primary)
            Text(text = if (isZh) "┄ 理想一致线" else "┄ Perfect agreement", style = MochiTheme.textStyles.labelSmall, color = cs.onSurfaceVariant)
        }
        Spacer(Modifier.height(8.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp),
        ) {
            val w = size.width
            val h = size.height
            fun toX(v: Double): Float = ((ln(max(v, 1.0)) - logMin) / logSpan).toFloat().coerceIn(0f, 1f) * w
            fun toY(v: Double): Float = h - ((ln(max(v, 1.0)) - logMin) / logSpan).toFloat().coerceIn(0f, 1f) * h

            drawLine(cs.outlineVariant, Offset(0f, h), Offset(w, h), 1.5f)
            drawLine(cs.outlineVariant, Offset(0f, 0f), Offset(0f, h), 1.5f)

            drawLine(
                color = cs.primary.copy(alpha = 0.5f),
                start = Offset(0f, h),
                end = Offset(w, 0f),
                strokeWidth = 2f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)),
            )

            for (pt in points) {
                val py = toY(pt.obsPgMl)
                val rawX = toX(pt.predPgMl)
                val calX = toX(pt.predPgMl * calibration.factorFn(pt.timeH))
                drawCircle(color = cs.onSurfaceVariant.copy(alpha = 0.55f), radius = 6f, center = Offset(rawX, py), style = Stroke(width = 2.5f))
                drawCircle(color = cs.primary, radius = 6.5f, center = Offset(calX, py))
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(text = Formatters.trimZero(Formatters.convertPrimary(minVal, data)), style = MochiTheme.textStyles.labelSmall, color = cs.onSurfaceVariant)
            Text(
                text = if (isZh) "横轴：模型估算 · 纵轴：实测 (${Formatters.primaryUnit(data)})" else "X: Model · Y: Lab (${Formatters.primaryUnit(data)})",
                style = MochiTheme.textStyles.labelSmall,
                color = cs.onSurfaceVariant,
            )
            Text(text = Formatters.trimZero(Formatters.convertPrimary(maxVal, data)), style = MochiTheme.textStyles.labelSmall, color = cs.onSurfaceVariant)
        }
    }
}

/**
 * Dual-curve comparison chart for What-If simulator.
 */
@Composable
fun WhatIfComparisonChart(
    nowH: Double,
    endH: Double,
    currentSim: SimulationResult?,
    planSim: SimulationResult?,
    data: HrtAppData,
    modifier: Modifier = Modifier,
) {
    val cs = MochiTheme.colorScheme
    val isT = data.mode == HRTMode.TRANSMASC
    val spanH = max(24.0, endH - nowH)
    val samples = 120
    val xs = DoubleArray(samples) { i -> nowH + spanH * i / (samples - 1) }

    val curYs = DoubleArray(samples) { i ->
        val v = if (isT) PkEngine.tAt(currentSim, xs[i]) else PkEngine.e2At(currentSim, xs[i])
        Formatters.convertPrimary(v, data)
    }
    val planYs = DoubleArray(samples) { i ->
        val v = if (isT) PkEngine.tAt(planSim, xs[i]) else PkEngine.e2At(planSim, xs[i])
        Formatters.convertPrimary(v, data)
    }

    val range = if (isT) data.targetRanges.transmasc else data.targetRanges.transfem
    val tMin = Formatters.convertPrimary(range.min, data)
    val tMax = Formatters.convertPrimary(range.max, data)
    val yMax = max(
        if (range.enabled) tMax * 1.25 else 50.0,
        max(curYs.maxOrNull() ?: 0.0, planYs.maxOrNull() ?: 0.0) * 1.15,
    ).coerceAtLeast(50.0)

    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(190.dp),
        ) {
            val w = size.width
            val h = size.height
            fun xOf(t: Double): Float = ((t - nowH) / spanH).toFloat().coerceIn(0f, 1f) * w
            fun yOf(v: Double): Float = h - (v / yMax).toFloat().coerceIn(0f, 1f) * h

            if (range.enabled && tMax > tMin) {
                val topY = yOf(tMax)
                val botY = yOf(tMin)
                drawRect(cs.primary.copy(alpha = 0.09f), Offset(0f, topY), Size(w, max(0f, botY - topY)))
            }

            val curPath = Path().apply {
                for (i in 0 until samples) {
                    val px = xOf(xs[i])
                    val py = yOf(curYs[i])
                    if (i == 0) moveTo(px, py) else lineTo(px, py)
                }
            }
            drawPath(curPath, cs.onSurfaceVariant.copy(alpha = 0.65f), style = Stroke(width = 3.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))))

            val planPath = Path().apply {
                for (i in 0 until samples) {
                    val px = xOf(xs[i])
                    val py = yOf(planYs[i])
                    if (i == 0) moveTo(px, py) else lineTo(px, py)
                }
            }
            drawPath(planPath, cs.primary, style = Stroke(width = 4.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            listOf(0.0, 0.33, 0.67, 1.0).forEach { f ->
                Text(text = Formatters.formatShortDate(nowH + spanH * f, data.lang), style = MochiTheme.textStyles.labelSmall, color = cs.onSurfaceVariant)
            }
        }
    }
}
