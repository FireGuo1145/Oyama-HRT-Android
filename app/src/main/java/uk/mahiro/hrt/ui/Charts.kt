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
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp),
        ) {
            val w = size.width
            val h = size.height
            val tickCount = 40
            for (i in 0..tickCount) {
                val frac = i.toFloat() / tickCount
                val x = frac * w
                val v = frac * maxScale
                val inTarget = targetEnabled && v in targetMin..targetMax
                val isMajor = i % 5 == 0
                val tickH = if (isMajor) h * 0.65f else h * 0.38f
                val top = (h - tickH) / 2f
                drawLine(
                    color = if (inTarget) cs.primary.copy(alpha = 0.7f) else cs.outlineVariant,
                    start = Offset(x, top),
                    end = Offset(x, top + tickH),
                    strokeWidth = if (isMajor) 2.2f else 1.4f,
                    cap = StrokeCap.Round,
                )
            }
            if (canonicalValue > 0.0) {
                val curX = (canonicalValue / maxScale).coerceIn(0.0, 1.0).toFloat() * w
                drawLine(
                    color = cs.primary,
                    start = Offset(curX, 0f),
                    end = Offset(curX, h),
                    strokeWidth = 5f,
                    cap = StrokeCap.Round,
                )
            }
        }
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

/**
 * Full-featured Split-Plot Hormone Level Timeline matching Oyama's ResultChart.tsx:
 * - Primary plot (E2 or T; or primary adjunct if only CPA/adjunct logged)
 * - Secondary split plot below for CPA / modeled adjuncts (independent Y axis in ng/mL, shared time axis & scrub)
 * - Typical error corridor band around calibrated E2
 * - Ahead dashed prediction curve after "now" when showPrediction is enabled
 * - Dose event dots & lab result diamonds
 * - Pan backward/forward controls for 7d / 30d windows
 */
@Composable
fun HormoneTimelineChart(
    sim: SimulationResult?,
    simAhead: SimulationResult?,
    calibration: CalibrationResult,
    data: HrtAppData,
    windowDays: Int?, // 7, 30, or null for All
    modifier: Modifier = Modifier,
) {
    val cs = MochiTheme.colorScheme
    val isZh = data.lang == AppLang.ZH
    val nowH = remember(sim) { System.currentTimeMillis() / 3600_000.0 }
    var scrubFrac by remember(sim, windowDays) { mutableStateOf<Float?>(null) }
    var panShiftH by remember(windowDays) { mutableDoubleStateOf(0.0) }

    val events = data.activeModeData.events
    val isT = data.mode == HRTMode.TRANSMASC
    val hasPrimaryHormone = if (isT) {
        events.any { PkConstants.isTestosteroneEster(it.ester) }
    } else {
        events.any { PkConstants.isEstradiolEster(it.ester) }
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

    val useAhead = data.showPrediction && simAhead != null

    fun evalPrimary(t: Double): Double {
        val src = if (useAhead && t > nowH) simAhead!! else sim
        if (primaryAdjunct != null) return PkEngine.adjunctAt(src, primaryAdjunct, t)
        val raw = if (isT) PkEngine.tAt(src, t) else PkEngine.e2At(src, t)
        val calVal = if (isT) raw else raw * calibration.factorFn(t)
        return Formatters.convertPrimary(calVal, data)
    }

    fun evalSecondary(t: Double): Double {
        val adj = secondaryAdjunct ?: return 0.0
        val src = if (useAhead && t > nowH) simAhead!! else sim
        return PkEngine.adjunctAt(src, adj, t)
    }

    val samples = 140
    val xs = DoubleArray(samples) { i -> minH + spanH * i / (samples - 1) }
    val pYs = DoubleArray(samples) { i -> evalPrimary(xs[i]) }
    val sYs = if (secondaryAdjunct != null) DoubleArray(samples) { i -> evalSecondary(xs[i]) } else null

    val primaryUnit = if (primaryAdjunct != null) "ng/mL" else Formatters.primaryUnit(data)
    val primaryLabel = when {
        primaryAdjunct != null -> Formatters.esterLabel(primaryAdjunct, null, data.lang)
        isT -> if (isZh) "总睾酮" else "Testosterone"
        else -> if (isZh) "雌二醇" else "Estradiol"
    }

    val range = if (isT) data.targetRanges.transmasc else data.targetRanges.transfem
    val showTarget = primaryAdjunct == null && range.enabled
    val targetMinDisp = Formatters.convertPrimary(range.min, data)
    val targetMaxDisp = Formatters.convertPrimary(range.max, data)

    val visibleLabs = if (primaryAdjunct == null) calibration.points.filter { it.timeH in minH..maxH } else emptyList()
    val maxLabDisp = visibleLabs.maxOfOrNull { Formatters.convertPrimary(it.obsPgMl, data) } ?: 0.0
    val peakP = max(pYs.maxOrNull() ?: 0.0, maxLabDisp)
    val pStep = if (primaryAdjunct != null) max(1.0, ceil(peakP * 1.2 / 4.0)) else 50.0
    val pMax = if (primaryAdjunct != null) {
        max(1.0, ceil(peakP * 1.25 / pStep) * pStep)
    } else {
        max(
            if (showTarget) targetMaxDisp * 1.25 else 50.0,
            ceil(peakP * 1.18 / 50.0) * 50.0,
        ).coerceAtLeast(50.0)
    }

    val sPeak = sYs?.maxOrNull() ?: 0.0
    val sMax = max(1.0, ceil(sPeak * 1.25 * 2.0) / 2.0)

    val errorSdFn = if (!isT && primaryAdjunct == null) calibration.errorSdFn else null
    val visibleDoses = remember(events, minH, maxH) {
        events.filter { it.timeH in minH..maxH && it.route != Route.PATCH_REMOVE && !PkConstants.isUnmodelledDrug(it.ester) }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        // Multi-adjunct switcher if >1 adjunct logged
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
            val tQuery = minH + sf * spanH
            val pVal = evalPrimary(tQuery)
            val sVal = if (secondaryAdjunct != null) evalSecondary(tQuery) else null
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
                        MochiChip(
                            selected = false,
                            onClick = { panShiftH -= windowDays * 12.0 },
                            label = "‹",
                        )
                        if (panShiftH != 0.0) {
                            MochiChip(
                                selected = false,
                                onClick = { panShiftH = 0.0 },
                                label = if (isZh) "今" else "Now",
                            )
                        }
                        MochiChip(
                            selected = false,
                            onClick = { panShiftH += windowDays * 12.0 },
                            label = "›",
                        )
                    }
                }
            }
        }

        // ---- TOP PLOT: Primary hormone (or sole adjunct) ----
        val pTicks = listOf(pMax, pMax * 0.75, pMax * 0.5, pMax * 0.25, 0.0)
        Row(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .height(185.dp)
                    .padding(end = 6.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                pTicks.forEach { v ->
                    Text(
                        text = Formatters.trimZero(v),
                        style = MochiTheme.textStyles.labelSmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }

            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .height(185.dp)
                    .pointerInput(minH, maxH) {
                        detectTapGestures { offset ->
                            scrubFrac = (offset.x / size.width).coerceIn(0f, 1f)
                        }
                    }
                    .pointerInput(minH, maxH) {
                        detectHorizontalDragGestures(
                            onDragEnd = { scrubFrac = null },
                            onDragCancel = { scrubFrac = null },
                            onHorizontalDrag = { change, _ ->
                                scrubFrac = (change.position.x / size.width).coerceIn(0f, 1f)
                            },
                        )
                    },
            ) {
                val w = size.width
                val h = size.height
                fun xOf(t: Double): Float = ((t - minH) / spanH).toFloat().coerceIn(0f, 1f) * w
                fun yOf(v: Double): Float = h - (v / pMax).toFloat().coerceIn(0f, 1f) * h

                // Horizontal grid
                pTicks.forEach { v ->
                    val y = yOf(v)
                    drawLine(cs.outlineVariant.copy(alpha = 0.45f), Offset(0f, y), Offset(w, y), 1f)
                }

                // Target range band
                if (showTarget && targetMaxDisp > targetMinDisp) {
                    val topY = yOf(targetMaxDisp)
                    val botY = yOf(targetMinDisp)
                    drawRect(
                        color = cs.primary.copy(alpha = 0.09f),
                        topLeft = Offset(0f, topY),
                        size = Size(w, max(0f, botY - topY)),
                    )
                }

                // Typical error corridor band around calibrated E2
                if (errorSdFn != null) {
                    val bandPath = Path().apply {
                        for (i in 0 until samples) {
                            val sd = errorSdFn(xs[i])
                            val hiVal = pYs[i] * exp(sd)
                            val px = xOf(xs[i])
                            val py = yOf(hiVal)
                            if (i == 0) moveTo(px, py) else lineTo(px, py)
                        }
                        for (i in samples - 1 downTo 0) {
                            val sd = errorSdFn(xs[i])
                            val loVal = pYs[i] * exp(-sd)
                            lineTo(xOf(xs[i]), yOf(loVal))
                        }
                        close()
                    }
                    drawPath(bandPath, color = cs.primary.copy(alpha = 0.14f))
                }

                // Area fill under curve
                val fillPath = Path().apply {
                    moveTo(0f, h)
                    for (i in 0 until samples) lineTo(xOf(xs[i]), yOf(pYs[i]))
                    lineTo(w, h)
                    close()
                }
                drawPath(fillPath, color = cs.primary.copy(alpha = 0.06f))

                // Curve before now (solid) and after now (dashed if forecast enabled)
                val solidPath = Path()
                val dashedPath = Path()
                var startedSolid = false
                var startedDashed = false
                for (i in 0 until samples) {
                    val px = xOf(xs[i])
                    val py = yOf(pYs[i])
                    if (!useAhead || xs[i] <= nowH) {
                        if (!startedSolid) { solidPath.moveTo(px, py); startedSolid = true }
                        else solidPath.lineTo(px, py)
                    }
                    if (useAhead && (xs[i] >= nowH || (i + 1 < samples && xs[i + 1] > nowH))) {
                        if (!startedDashed) { dashedPath.moveTo(px, py); startedDashed = true }
                        else dashedPath.lineTo(px, py)
                    }
                }
                if (startedSolid) {
                    drawPath(
                        solidPath,
                        color = cs.primary,
                        style = Stroke(width = 4.5f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                }
                if (startedDashed) {
                    drawPath(
                        dashedPath,
                        color = cs.primary.copy(alpha = 0.72f),
                        style = Stroke(
                            width = 4f,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 9f)),
                        ),
                    )
                }

                // Dose markers on primary curve
                for (ev in visibleDoses) {
                    val belongsPrimary = when {
                        primaryAdjunct != null -> ev.ester == primaryAdjunct
                        isT -> PkConstants.isTestosteroneEster(ev.ester)
                        else -> PkConstants.isEstradiolEster(ev.ester)
                    }
                    if (belongsPrimary) {
                        val mx = xOf(ev.timeH)
                        val my = yOf(evalPrimary(ev.timeH))
                        drawCircle(color = cs.surface, radius = 6.5f, center = Offset(mx, my))
                        drawCircle(color = cs.primary, radius = 4.5f, center = Offset(mx, my), style = Stroke(width = 2.5f))
                    }
                }

                // Vertical "now" line + dot
                if (nowH in minH..maxH) {
                    val nx = xOf(nowH)
                    drawLine(
                        color = cs.onSurfaceVariant.copy(alpha = 0.55f),
                        start = Offset(nx, 0f),
                        end = Offset(nx, h),
                        strokeWidth = 2f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)),
                    )
                    val ny = yOf(evalPrimary(nowH))
                    drawCircle(color = cs.surface, radius = 9f, center = Offset(nx, ny))
                    drawCircle(color = cs.primary, radius = 6f, center = Offset(nx, ny))
                }

                // Lab diamond markers
                for (pt in visibleLabs) {
                    val lx = xOf(pt.timeH)
                    val ly = yOf(Formatters.convertPrimary(pt.obsPgMl, data))
                    val r = 8f
                    val diamond = Path().apply {
                        moveTo(lx, ly - r)
                        lineTo(lx + r, ly)
                        lineTo(lx, ly + r)
                        lineTo(lx - r, ly)
                        close()
                    }
                    drawPath(diamond, color = cs.surface)
                    drawPath(diamond, color = cs.primary, style = Stroke(width = 3f))
                }

                if (sf != null) {
                    val sx = sf * w
                    drawLine(cs.primary.copy(alpha = 0.8f), Offset(sx, 0f), Offset(sx, h), 2.5f)
                }
            }
        }

        // ---- BOTTOM SPLIT PLOT: CPA / Modeled Adjunct (ng/mL) ----
        if (secondaryAdjunct != null && sYs != null) {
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
                val nowS = evalSecondary(nowH)
                Text(
                    text = if (nowS >= PkConstants.CPA_MIN_NGML) "${String.format(Locale.US, "%.1f", nowS)} ng/mL" else "--",
                    style = MochiTheme.textStyles.labelSmall,
                    color = cs.onSurfaceVariant,
                )
            }
            val sTicks = listOf(sMax, sMax * 0.5, 0.0)
            Row(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .height(92.dp)
                        .padding(end = 6.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End,
                ) {
                    sTicks.forEach { v ->
                        Text(
                            text = Formatters.trimZero(v),
                            style = MochiTheme.textStyles.labelSmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
                Canvas(
                    modifier = Modifier
                        .weight(1f)
                        .height(92.dp)
                        .pointerInput(minH, maxH) {
                            detectTapGestures { offset -> scrubFrac = (offset.x / size.width).coerceIn(0f, 1f) }
                        }
                        .pointerInput(minH, maxH) {
                            detectHorizontalDragGestures(
                                onDragEnd = { scrubFrac = null },
                                onDragCancel = { scrubFrac = null },
                                onHorizontalDrag = { change, _ -> scrubFrac = (change.position.x / size.width).coerceIn(0f, 1f) },
                            )
                        },
                ) {
                    val w = size.width
                    val h = size.height
                    fun xOf(t: Double): Float = ((t - minH) / spanH).toFloat().coerceIn(0f, 1f) * w
                    fun yOf(v: Double): Float = h - (v / sMax).toFloat().coerceIn(0f, 1f) * h

                    sTicks.forEach { v ->
                        val y = yOf(v)
                        drawLine(cs.outlineVariant.copy(alpha = 0.45f), Offset(0f, y), Offset(w, y), 1f)
                    }

                    val fillS = Path().apply {
                        moveTo(0f, h)
                        for (i in 0 until samples) lineTo(xOf(xs[i]), yOf(sYs[i]))
                        lineTo(w, h)
                        close()
                    }
                    drawPath(fillS, color = cs.tertiary.copy(alpha = 0.08f))

                    val solidS = Path()
                    val dashedS = Path()
                    var sSolid = false
                    var sDash = false
                    for (i in 0 until samples) {
                        val px = xOf(xs[i])
                        val py = yOf(sYs[i])
                        if (!useAhead || xs[i] <= nowH) {
                            if (!sSolid) { solidS.moveTo(px, py); sSolid = true } else solidS.lineTo(px, py)
                        }
                        if (useAhead && (xs[i] >= nowH || (i + 1 < samples && xs[i + 1] > nowH))) {
                            if (!sDash) { dashedS.moveTo(px, py); sDash = true } else dashedS.lineTo(px, py)
                        }
                    }
                    if (sSolid) {
                        drawPath(solidS, color = cs.tertiary, style = Stroke(width = 3.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                    if (sDash) {
                        drawPath(
                            dashedS,
                            color = cs.tertiary.copy(alpha = 0.72f),
                            style = Stroke(width = 3.5f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))),
                        )
                    }

                    for (ev in visibleDoses) {
                        if (ev.ester == secondaryAdjunct) {
                            val mx = xOf(ev.timeH)
                            val my = yOf(evalSecondary(ev.timeH))
                            drawCircle(color = cs.surface, radius = 5.5f, center = Offset(mx, my))
                            drawCircle(color = cs.tertiary, radius = 3.8f, center = Offset(mx, my), style = Stroke(width = 2.2f))
                        }
                    }

                    if (nowH in minH..maxH) {
                        val nx = xOf(nowH)
                        drawLine(
                            color = cs.onSurfaceVariant.copy(alpha = 0.5f),
                            start = Offset(nx, 0f),
                            end = Offset(nx, h),
                            strokeWidth = 2f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)),
                        )
                        val ny = yOf(evalSecondary(nowH))
                        drawCircle(color = cs.surface, radius = 7f, center = Offset(nx, ny))
                        drawCircle(color = cs.tertiary, radius = 4.8f, center = Offset(nx, ny))
                    }

                    if (sf != null) {
                        val sx = sf * w
                        drawLine(cs.tertiary.copy(alpha = 0.8f), Offset(sx, 0f), Offset(sx, h), 2.5f)
                    }
                }
            }
        }

        // X-axis date ticks (shared by both plots)
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 32.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            listOf(0.0, 0.33, 0.67, 1.0).forEach { f ->
                Text(
                    text = Formatters.formatShortDate(minH + spanH * f, data.lang),
                    style = MochiTheme.textStyles.labelSmall,
                    color = cs.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 16-week dose activity heatmap matching Oyama's HRT Tracker overview.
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
    val todayDay = floor(System.currentTimeMillis() / 86400_000.0).toLong()
    val startDay = todayDay - (totalDays - 1)

    val countsByDay = remember(events, startDay) {
        val map = HashMap<Long, Int>()
        for (e in events) {
            val d = floor(e.timeH / 24.0).toLong()
            if (d in startDay..todayDay) {
                map[d] = (map[d] ?: 0) + 1
            }
        }
        map
    }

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
                text = if (lang == AppLang.ZH) "共 ${countsByDay.values.sum()} 次" else "${countsByDay.values.sum()} doses",
                style = MochiTheme.textStyles.footnote,
                color = cs.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(8.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(92.dp),
        ) {
            val gap = 4.dp.toPx()
            val cellW = (size.width - gap * (weeks - 1)) / weeks
            val cellH = (size.height - gap * 6) / 7
            val radius = CornerRadius(3.dp.toPx(), 3.dp.toPx())

            for (col in 0 until weeks) {
                for (row in 0 until 7) {
                    val dayNum = startDay + col * 7 + row
                    val cnt = countsByDay[dayNum] ?: 0
                    val color = when {
                        cnt == 0 -> cs.surfaceContainerHighest.copy(alpha = 0.6f)
                        cnt == 1 -> cs.primary.copy(alpha = 0.40f)
                        cnt == 2 -> cs.primary.copy(alpha = 0.72f)
                        else -> cs.primary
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
    val samples = 140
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
                drawRect(
                    color = cs.primary.copy(alpha = 0.09f),
                    topLeft = Offset(0f, topY),
                    size = Size(w, max(0f, botY - topY)),
                )
            }

            val curPath = Path().apply {
                for (i in 0 until samples) {
                    val px = xOf(xs[i])
                    val py = yOf(curYs[i])
                    if (i == 0) moveTo(px, py) else lineTo(px, py)
                }
            }
            drawPath(
                path = curPath,
                color = cs.onSurfaceVariant.copy(alpha = 0.65f),
                style = Stroke(width = 3.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))),
            )

            val planPath = Path().apply {
                for (i in 0 until samples) {
                    val px = xOf(xs[i])
                    val py = yOf(planYs[i])
                    if (i == 0) moveTo(px, py) else lineTo(px, py)
                }
            }
            drawPath(
                path = planPath,
                color = cs.primary,
                style = Stroke(width = 4.5f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            listOf(0.0, 0.33, 0.67, 1.0).forEach { f ->
                Text(
                    text = Formatters.formatShortDate(nowH + spanH * f, data.lang),
                    style = MochiTheme.textStyles.labelSmall,
                    color = cs.onSurfaceVariant,
                )
            }
        }
    }
}
