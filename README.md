# Oyama's HRT Tracker (Android Local Client)

一个纯本地、无需登录的 **Oyama's HRT Tracker** Android 原生客户端，基于 Jetpack Compose 与 [mochi-compose](https://github.com/feice11/mochi-compose) 构建。

> [!WARNING]
> **非医疗建议（Not medical advice）**：本应用基于药代动力学数学模型提供浓度估算，结果可能与真实血药浓度存在较大差异，**不能替代血液化验或专业医生的临床诊疗**。请勿仅凭本应用开始、停止或调整任何药物。

---

## 致谢与缘起（Credits & Acknowledgements）

本项目源于对前代开源项目及算法作者的深深感谢：

- **前代项目**：[**SmirnovaOyama/Oyama-s-HRT-Tracker**](https://github.com/SmirnovaOyama/Oyama-s-HRT-Tracker)（以及 [xunxunProjects/Oyama-s-HRT-Tracker](https://github.com/xunxunProjects/Oyama-s-HRT-Tracker)）
  - 原项目为跨性别群体提供了私密、免费、开源且极为用心的 HRT 剂量记录与激素水平模拟工具，近期已停止更新并下线托管站点。
  - 本客户端延续其药代动力学模型、界面信息架构与数据备份格式，以**纯离线本地 Android 应用**的形式继续服务有需要的人。衷心感谢 [@SmirnovaOyama](https://github.com/SmirnovaOyama)、[@fantuanmtf](https://github.com/fantuanmtf) 及原项目全体贡献者的付出。
- **原始药代动力学模型**：[**@LaoZhong-Mihari**](https://github.com/LaoZhong-Mihari) — [**HRT-Recorder-PKcomponent-Test**](https://github.com/LaoZhong-Mihari/HRT-Recorder-PKcomponent-Test)
  - 雌二醇三室隔室结构、双库注射释放动力学与舌下吸收分档参数最初源自 `PKcore.swift` 与 `PKparameter.swift`。
- **UI 组件库**：[**feice11/mochi-compose**](https://github.com/feice11/mochi-compose)
  - 提供平滑连续圆角、弹簧动效、多套外观切换（Mochi / iOS / Material 3）及可选液态玻璃材质。

---

## 主要功能

- **纯本地优先 · 零登录 · 可选多目标自动备份与双向同步**
  - 不包含账号、登录与官方云服务，默认所有数据仅保存在本机。
  - 可自由添加多个 **WebDAV / SFTP / FTP（含 FTPS）** 备份目标，支持定时后台自动备份、数据变动后自动防抖同步、**双向同步（含删除墓碑传播）** 以及可视化**冲突管理**（手动逐条保留本地/采用远端，或自动保留较新/本地/远端）。
- **兼容原版的数据导入与导出**
  - 支持导出与原版网页/桌面端兼容的 `oyama-hrt-complete-backup` (v1) 完整 JSON 备份（含双模式用药、血检、常用模板、用药计划、库存与自定义 PK 参数）以及 CSV 表格。
  - 支持从文件或剪贴板导入 v1 完整备份及旧版平铺 JSON，导入前提供数据预览，支持 **合并导入** 或 **完全覆盖**。
- **完整药代动力学 (PK) 引擎**
  - **女性化模式**：雌二醇（E2 / EB / EV / EC / EN / EU，支持注射、口服、舌下、凝胶、贴片及移除贴片）、**醋酸环丙孕酮 (CPA)** 两相模型、螺内酯、黄体酮、比卡鲁胺（可选模型）、GnRH 激动剂（亮丙瑞林 / 曲普瑞林）及自定义药物。
  - **男性化模式**：睾酮（T / TC / TE / TU，支持肌注 IM、皮下 SC、凝胶、口服 TU、鼻喷、皮下埋植）、芳香化酶抑制剂（阿那曲唑 / 来曲唑 / 依西美坦）及自定义药物。
  - 支持体重异速标度与年龄清除率修正、舌下 4 档/自定义含服分钟滑块（1–60 分钟）、凝胶品牌换算器（爱斯妥计量尺 / Oestrogel 泵 / Sandrena / Divigel / 0.06% 凝胶）、注射液浓度×体积换算、原药与等效 E2/T 双向换算。
- **概览与双子图曲线**
  - 顶部主读数 + 辅助药物（CPA 等 `ng/mL`）或单位换算并排显示、水平参考刻度尺与目标范围状态。
  - 上下分图激素浓度曲线（上方 E2/T + 典型误差带 + 目标带 + 未来计划预测虚线；下方独立 Y 轴 CPA/辅助药曲线），支持 `7天 / 30天 / 全部`、历史平移与拖动读数。
  - 近 16 周用药热力图、安全剂量与血检组合预警（CPA > 12.5 mg/天、E2/T 过量、E2+CPA 组合预警、血检双低/双高预警）。
- **血检记录与 6 种校准算法**
  - 支持关闭、贝叶斯 MIPD、EKF、时变 OU-Kalman、全贝叶斯 (Full Bayes) 与个人 PK (分途径 MCMC)，支持回溯/前向模式、个人半衰期修正、典型误差带、模型 vs 实测对数散点图与一键复制 Markdown 表格。
- **用药计划、物资库存、方案推演 (What-if)、年度回顾与保存为图片**
  - 日历周期计划状态与一键打卡/撤销、自动扣减库存与低库存预警、4/8/12 周 What-if 稳态对比、按年统计与月度曲线回顾、可自定义显示项的高清 PNG 分享图导出。

---

## 本地构建

环境要求：
- JDK 17
- Android SDK（`compileSdk 36`，`minSdk 23`）

```bash
git clone https://github.com/FireGuo1145/Oyama-HRT-Android.git
cd Oyama-HRT-Android
# 如未设置 ANDROID_HOME，请创建 local.properties 写入 sdk.dir=/path/to/android/sdk
./gradlew :app:testDebugUnitTest :app:assembleRelease
```

生成的 APK 位于 `app/build/outputs/apk/release/app-release.apk`。

---

## 许可协议

本项目基于 [MIT License](./LICENSE) 开源。若公开二次分发或修改本代码，请继续保留对 [Oyama-s-HRT-Tracker](https://github.com/SmirnovaOyama/Oyama-s-HRT-Tracker) 及原始算法 [HRT-Recorder-PKcomponent-Test](https://github.com/LaoZhong-Mihari/HRT-Recorder-PKcomponent-Test) 的可见致谢与许可声明。
