# 极空 BMS 蓝牙数据记录仪 (JkBmsLogger)

面向极空（JK）蓝牙主动均衡保护板（如 **JK-BD6A20S4PD**）的安卓**只读**数据采集软件，专为两轮车跨多天分段放电 + 单次长时充电循环分析设计。

## 核心特性

* **严格只读通信**：仅发送 `0x97`（查询设备信息）与 `0x96`（触发实时电芯帧推送），绝不修改任何保护板参数。
* **协议自动适配**：根据 `0x03` 设备信息帧中的软件版本号自动选择 `JK02_32S`（v11+）或 `JK02_24S`（v10 及以下），同时支持界面手动切换。
* **全手动控制**：手动扫描/连接/断开蓝牙、手动开始/停止记录，绝不自动连接或自动续录。
* **跨天手动追加同一循环文件**：可随时新建循环 CSV，或在后续骑行/充电时手动选中已有 CSV 文件继续追加写入。
* **灵活采样间隔**：
  * **来一帧写一帧（RAW）**：完整捕捉急加速、爬坡大电流下的瞬时压降。
  * **自定义周期**：预设 `1s / 2s / 5s / 10s` 或任意自定义秒数（支持小数，如 `0.5`、`3`、`15`）。
* **熄屏保活 & 本地日志管理**：使用 Android 前台服务（Foreground Service）保证熄屏稳定写入；支持分享导出 CSV、单个删除和一键清空全部本地日志。

---

## 本地没有安卓环境？如何用 GitHub 云端自动打包 APK

项目已内置 `.github/workflows/build-apk.yml`，推送到 GitHub 后即可免费在云端编译出可直接安装到安卓手机的 APK：

1. 在 GitHub 上新建一个仓库（公开或私有均可，例如 `JkBmsLogger`）。
2. 在本工程目录 `E:\JkBmsLogger` 打开终端（PowerShell），执行：
   ```powershell
   git init
   git branch -M main
   git add .
   git commit -m "Initial commit: JK BMS Android Logger"
   git remote add origin https://github.com/<你的用户名>/<你的仓库名>.git
   git push -u origin main
   ```
3. 打开 GitHub 仓库页面，点击顶部 **Actions** 标签页，等待 **Build Android APK** 任务运行完成（通常约 2–4 分钟）。
4. 点进该次构建记录，在底部 **Artifacts** 区域点击下载 **`JkBmsLogger-APK`** 压缩包。
5. 解压后得到 `JkBmsLogger-debug.apk`，传到安卓手机直接点击安装即可（无需额外签名）。

---

## 记录的 CSV 字段说明

导出的标准 UTF-8 CSV 可直接用 Excel 或 Python (`pandas`) 打开分析：

* **时间与模式**：`timestamp`, `epoch_ms`, `sample_mode`
* **总体电气**：`total_voltage_v`, `current_a`（正=充，负=放）, `power_w`, `soc_pct`, `remain_capacity_ah`, `nominal_capacity_ah`, `cycle_count`, `cycle_capacity_ah`
* **单体电压**：`cell_count`, `avg_cell_v`, `min_cell_v`, `min_cell_idx`, `max_cell_v`, `max_cell_idx`, `delta_cell_v`, `cell_01_v` ~ `cell_20_v`
* **温度**：`temp_mos_c`, `temp_bat1_c`, `temp_bat2_c`
* **开关、均衡与告警**：`charge_mos_on`, `discharge_mos_on`, `balance_action`, `balance_current_a`, `errors_bitmask`, `errors_text`

---

## 首次使用注意事项

1. 极空保护板蓝牙同一时间只允许 **1 台设备连接**，使用本软件前请先断开或关闭官方「极空 BMS」App。
2. 长时间充电（如 7 小时）记录时，建议在手机系统设置中将本 App 的电池策略设为「无限制 / 允许后台运行」，避免熄屏后被系统省电策略中断蓝牙。
