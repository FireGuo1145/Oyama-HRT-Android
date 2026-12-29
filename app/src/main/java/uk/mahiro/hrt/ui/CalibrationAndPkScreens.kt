package uk.mahiro.hrt.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme
import uk.mahiro.hrt.data.AppLang
import uk.mahiro.hrt.data.HrtStore
import uk.mahiro.hrt.domain.CalibrationHistoryMode
import uk.mahiro.hrt.domain.CalibrationMethod
import uk.mahiro.hrt.domain.PKCustomParams
import java.util.Locale

@Composable
fun CalibrationSettingsScreen(
    store: HrtStore,
) {
    val data = store.data
    val cal = store.calibration
    val isZh = data.lang == AppLang.ZH

    MochiLazyCompactTitleScaffold(
        title = if (isZh) "校准设置" else "Calibration",
        navigationIcon = { MochiBackButton() },
    ) {
        item(key = "status") {
            MochiListSection(
                header = if (isZh) "当前校准状态" else "Current status",
                modifier = Modifier.padding(top = 8.dp),
            ) {
                MochiListRow(
                    title = if (isZh) "当前缩放系数" else "Current scale factor",
                    value = "×${String.format(Locale.US, "%.2f", cal.scale)}",
                )
                cal.latestInterval?.let { (lo, hi) ->
                    MochiListRow(
                        title = if (isZh) "90% 置信区间" else "90% credible interval",
                        value = "×${String.format(Locale.US, "%.2f", lo)}–×${String.format(Locale.US, "%.2f", hi)}",
                    )
                }
                if (cal.method != CalibrationMethod.OFF && cal.method != CalibrationMethod.OU_KALMAN) {
                    val sign = if (cal.halfLifeDeltaPct >= 0.0) "+" else ""
                    MochiListRow(
                        title = if (isZh) "个人半衰期修正" else "Half-life delta",
                        value = "$sign${String.format(Locale.US, "%.0f", cal.halfLifeDeltaPct)}%",
                    )
                }
                cal.routeScales?.forEach { (r, sc) ->
                    MochiListRow(
                        title = "${Formatters.routeLabel(r, data.lang)} " + (if (isZh) "途径倍率" else "scale"),
                        value = "×${String.format(Locale.US, "%.2f", sc)}",
                    )
                }
                MochiListRow(
                    title = if (isZh) "参与校准血检数" else "Lab samples used",
                    value = "${cal.n}",
                )
                MochiListRow(
                    title = if (isZh) "中位拟合误差" else "Median fit error",
                    value = cal.fitErrPct?.let { "±${String.format(Locale.US, "%.1f", it)}%" } ?: "--",
                )
            }
        }

        item(key = "method") {
            MochiListSection(
                header = if (isZh) "校准算法（6 种）" else "Calibration method",
                footer = if (isZh) "3 组以上不同时间点的血检可自动拟合个人清除半衰期；2 组以上在曲线图绘制典型误差带。" else "3+ spaced labs enable personal clearance fitting; 2+ labs draw the typical-error band.",
                modifier = Modifier.padding(top = 16.dp),
            ) {
                CalibrationMethod.entries.forEach { method ->
                    MochiListRow(
                        title = Formatters.calibrationMethodLabel(method, data.lang),
                        subtitle = Formatters.calibrationMethodDesc(method, data.lang),
                        checked = data.calibrationMethod == method,
                        onClick = { store.setCalibrationMethod(method) },
                    )
                }
            }
        }

        item(key = "history_mode") {
            MochiListSection(
                header = if (isZh) "历史曲线应用方式" else "History mode",
                footer = if (isZh) "回溯模式用全部血检拟合整条历史曲线；前向模式仅在每次血检之后生效。" else "Retrospective fits the entire curve; Forward only applies after each lab date.",
                modifier = Modifier.padding(top = 16.dp, bottom = 28.dp),
            ) {
                MochiListRow(
                    title = if (isZh) "回溯 (Retrospective)" else "Retrospective",
                    checked = data.calibrationHistoryMode == CalibrationHistoryMode.RETROSPECTIVE,
                    onClick = { store.setCalibrationHistoryMode(CalibrationHistoryMode.RETROSPECTIVE) },
                )
                MochiListRow(
                    title = if (isZh) "前向 (Forward)" else "Forward",
                    checked = data.calibrationHistoryMode == CalibrationHistoryMode.FORWARD,
                    onClick = { store.setCalibrationHistoryMode(CalibrationHistoryMode.FORWARD) },
                )
            }
        }
    }
}

@Composable
fun PkParamsScreen(
    store: HrtStore,
    onShowToast: (String) -> Unit,
) {
    val data = store.data
    val isZh = data.lang == AppLang.ZH
    val p = data.pkParams

    var e2Clear by remember(p) { mutableStateOf(p.e2_kClear.toString()) }
    var e2ClearInj by remember(p) { mutableStateOf(p.e2_kClearInj.toString()) }
    var e2OralBio by remember(p) { mutableStateOf(p.e2_oral_bio.toString()) }
    var e2FfEb by remember(p) { mutableStateOf(p.e2_ff_EB.toString()) }
    var e2FfEv by remember(p) { mutableStateOf(p.e2_ff_EV.toString()) }
    var e2FfEc by remember(p) { mutableStateOf(p.e2_ff_EC.toString()) }
    var e2FfEn by remember(p) { mutableStateOf(p.e2_ff_EN.toString()) }
    var e2FfEu by remember(p) { mutableStateOf(p.e2_ff_EU.toString()) }
    var e2SlQuick by remember(p) { mutableStateOf(p.e2_sl_quick.toString()) }
    var e2SlCasual by remember(p) { mutableStateOf(p.e2_sl_casual.toString()) }
    var e2SlStandard by remember(p) { mutableStateOf(p.e2_sl_standard.toString()) }
    var e2SlStrict by remember(p) { mutableStateOf(p.e2_sl_strict.toString()) }
    var e2GelArm by remember(p) { mutableStateOf(p.e2_gel_arm.toString()) }
    var e2GelThigh by remember(p) { mutableStateOf(p.e2_gel_thigh.toString()) }
    var e2GelScrotal by remember(p) { mutableStateOf(p.e2_gel_scrotal.toString()) }
    var tClear by remember(p) { mutableStateOf(p.t_kClear.toString()) }
    var tClearInj by remember(p) { mutableStateOf(p.t_kClearInj.toString()) }
    var tFfTc by remember(p) { mutableStateOf(p.t_ff_TC.toString()) }
    var tFfTe by remember(p) { mutableStateOf(p.t_ff_TE.toString()) }
    var tFfTu by remember(p) { mutableStateOf(p.t_ff_TU.toString()) }
    var tGelArm by remember(p) { mutableStateOf(p.t_gel_arm.toString()) }
    var tGelThigh by remember(p) { mutableStateOf(p.t_gel_thigh.toString()) }
    var tGelScrotal by remember(p) { mutableStateOf(p.t_gel_scrotal.toString()) }

    fun saveAll() {
        val next = p.copy(
            e2_kClear = e2Clear.toDoubleOrNull()?.takeIf { it > 0 } ?: p.e2_kClear,
            e2_kClearInj = e2ClearInj.toDoubleOrNull()?.takeIf { it > 0 } ?: p.e2_kClearInj,
            e2_oral_bio = e2OralBio.toDoubleOrNull()?.takeIf { it > 0 } ?: p.e2_oral_bio,
            e2_ff_EB = e2FfEb.toDoubleOrNull()?.takeIf { it > 0 } ?: p.e2_ff_EB,
            e2_ff_EV = e2FfEv.toDoubleOrNull()?.takeIf { it > 0 } ?: p.e2_ff_EV,
            e2_ff_EC = e2FfEc.toDoubleOrNull()?.takeIf { it > 0 } ?: p.e2_ff_EC,
            e2_ff_EN = e2FfEn.toDoubleOrNull()?.takeIf { it > 0 } ?: p.e2_ff_EN,
            e2_ff_EU = e2FfEu.toDoubleOrNull()?.takeIf { it > 0 } ?: p.e2_ff_EU,
            e2_sl_quick = e2SlQuick.toDoubleOrNull()?.takeIf { it > 0 } ?: p.e2_sl_quick,
            e2_sl_casual = e2SlCasual.toDoubleOrNull()?.takeIf { it > 0 } ?: p.e2_sl_casual,
            e2_sl_standard = e2SlStandard.toDoubleOrNull()?.takeIf { it > 0 } ?: p.e2_sl_standard,
            e2_sl_strict = e2SlStrict.toDoubleOrNull()?.takeIf { it > 0 } ?: p.e2_sl_strict,
            e2_gel_arm = e2GelArm.toDoubleOrNull()?.takeIf { it > 0 } ?: p.e2_gel_arm,
            e2_gel_thigh = e2GelThigh.toDoubleOrNull()?.takeIf { it > 0 } ?: p.e2_gel_thigh,
            e2_gel_scrotal = e2GelScrotal.toDoubleOrNull()?.takeIf { it > 0 } ?: p.e2_gel_scrotal,
            t_kClear = tClear.toDoubleOrNull()?.takeIf { it > 0 } ?: p.t_kClear,
            t_kClearInj = tClearInj.toDoubleOrNull()?.takeIf { it > 0 } ?: p.t_kClearInj,
            t_ff_TC = tFfTc.toDoubleOrNull()?.takeIf { it > 0 } ?: p.t_ff_TC,
            t_ff_TE = tFfTe.toDoubleOrNull()?.takeIf { it > 0 } ?: p.t_ff_TE,
            t_ff_TU = tFfTu.toDoubleOrNull()?.takeIf { it > 0 } ?: p.t_ff_TU,
            t_gel_arm = tGelArm.toDoubleOrNull()?.takeIf { it > 0 } ?: p.t_gel_arm,
            t_gel_thigh = tGelThigh.toDoubleOrNull()?.takeIf { it > 0 } ?: p.t_gel_thigh,
            t_gel_scrotal = tGelScrotal.toDoubleOrNull()?.takeIf { it > 0 } ?: p.t_gel_scrotal,
        )
        store.setPkParams(next)
        onShowToast(if (isZh) "已应用全部自定义 PK 参数" else "PK parameters saved")
    }

    MochiLazyCompactTitleScaffold(
        title = if (isZh) "自定义 PK 参数" else "PK Parameters",
        navigationIcon = { MochiBackButton() },
        actions = {
            MochiBarButton(text = if (isZh) "保存" else "Save", onClick = ::saveAll)
        },
    ) {
        item(key = "fields") {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ParamField("E2 非注射清除率 kClear (h⁻¹)", e2Clear) { e2Clear = it }
                ParamField("E2 注射清除率 kClearInj (h⁻¹)", e2ClearInj) { e2ClearInj = it }
                ParamField("E2 口服生物利用度", e2OralBio) { e2OralBio = it }
                ParamField("EB 苯甲酸雌二醇注射形成分数", e2FfEb) { e2FfEb = it }
                ParamField("EV 戊酸雌二醇注射形成分数", e2FfEv) { e2FfEv = it }
                ParamField("EC 环戊丙酸雌二醇注射形成分数", e2FfEc) { e2FfEc = it }
                ParamField("EN 庚酸雌二醇注射形成分数", e2FfEn) { e2FfEn = it }
                ParamField("EU 十一酸雌二醇注射形成分数 (Beta)", e2FfEu) { e2FfEu = it }
                ParamField("E2 舌下 θ — 快速 (2 min)", e2SlQuick) { e2SlQuick = it }
                ParamField("E2 舌下 θ — 随意 (5 min)", e2SlCasual) { e2SlCasual = it }
                ParamField("E2 舌下 θ — 标准 (10 min)", e2SlStandard) { e2SlStandard = it }
                ParamField("E2 舌下 θ — 严格 (15 min)", e2SlStrict) { e2SlStrict = it }
                ParamField("E2 凝胶吸收率（手臂）", e2GelArm) { e2GelArm = it }
                ParamField("E2 凝胶吸收率（大腿）", e2GelThigh) { e2GelThigh = it }
                ParamField("E2 凝胶吸收率（阴囊）", e2GelScrotal) { e2GelScrotal = it }
                ParamField("T 非注射清除率 (h⁻¹)", tClear) { tClear = it }
                ParamField("T 注射清除率 (h⁻¹)", tClearInj) { tClearInj = it }
                ParamField("TC 环戊丙酸睾酮形成分数", tFfTc) { tFfTc = it }
                ParamField("TE 庚酸睾酮形成分数", tFfTe) { tFfTe = it }
                ParamField("TU 十一酸睾酮形成分数", tFfTu) { tFfTu = it }
                ParamField("T 凝胶吸收率（手臂）", tGelArm) { tGelArm = it }
                ParamField("T 凝胶吸收率（大腿）", tGelThigh) { tGelThigh = it }
                ParamField("T 凝胶吸收率（阴囊）", tGelScrotal) { tGelScrotal = it }

                Spacer(Modifier.height(8.dp))
                MochiButton(
                    onClick = {
                        store.resetPkParams()
                        val d = PKCustomParams()
                        e2Clear = d.e2_kClear.toString()
                        e2ClearInj = d.e2_kClearInj.toString()
                        e2OralBio = d.e2_oral_bio.toString()
                        e2FfEb = d.e2_ff_EB.toString()
                        e2FfEv = d.e2_ff_EV.toString()
                        e2FfEc = d.e2_ff_EC.toString()
                        e2FfEn = d.e2_ff_EN.toString()
                        e2FfEu = d.e2_ff_EU.toString()
                        e2SlQuick = d.e2_sl_quick.toString()
                        e2SlCasual = d.e2_sl_casual.toString()
                        e2SlStandard = d.e2_sl_standard.toString()
                        e2SlStrict = d.e2_sl_strict.toString()
                        e2GelArm = d.e2_gel_arm.toString()
                        e2GelThigh = d.e2_gel_thigh.toString()
                        e2GelScrotal = d.e2_gel_scrotal.toString()
                        tClear = d.t_kClear.toString()
                        tClearInj = d.t_kClearInj.toString()
                        tFfTc = d.t_ff_TC.toString()
                        tFfTe = d.t_ff_TE.toString()
                        tFfTu = d.t_ff_TU.toString()
                        tGelArm = d.t_gel_arm.toString()
                        tGelThigh = d.t_gel_thigh.toString()
                        tGelScrotal = d.t_gel_scrotal.toString()
                        onShowToast(if (isZh) "已恢复全部默认 PK 参数" else "Reset to defaults")
                    },
                    style = MochiButtonStyle.Tonal,
                ) {
                    Text(if (isZh) "恢复全部默认值" else "Reset to defaults")
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun ParamField(label: String, value: String, onChange: (String) -> Unit) {
    Column {
        Text(label, style = MochiTheme.textStyles.footnote, color = MochiTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        MochiTextField(
            value = value,
            onValueChange = onChange,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
