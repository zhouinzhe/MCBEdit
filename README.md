# MCBEdit — Minecraft 基岩版存档编辑器 & 种子遗迹查询 (Rust + Android arm64-v8a)

基于 **Rust 核心引擎** + **Kotlin / Jetpack Compose (Material 3)** 净室原创编写的 Minecraft Bedrock Edition（适配至 1.21–26.x 最新格式）Android `arm64-v8a` 存档编辑器，UI 交互思路借鉴 Blocktopograph，优先适配 **SukiSU Nova**（兼容 KernelSU / KSU-Next / Magisk / APatch）及免 Root SAF 导入导出。

## 核心特性

- **原汁原味 1:1 俯视地图 + 远景节能 LOD**：
  - 近景严格 **1 方块 = 1 像素**（无人工超分模糊/伪纹理），保留真实 MC 方块质感与地形起伏阴影；缩小时自动切换至 LOD 1 (2×) / LOD 2 (4×) 节能渲染。
  - 支持主世界 / 下界 / 末地、地表 / 洞穴透视 / 生物群系 / 高度热力图层、基岩版 MT19937 史莱姆区块、实体与方块实体图钉及区块裁剪/重置。
- **基岩版种子与遗迹查询 (Seed Finder)**：
  - 内置 1.18–26.x 原生区域网格算法（MT19937 + 试炼密室/古迹废墟 Java LCG），支持查询主世界、下界与末地 **18 种结构/遗迹**（村庄、远古城市、试炼密室、林地府邸、海底神殿、掠夺者前哨站、沙漠/丛林神殿、女巫小屋、雪屋、古迹废墟、沉船、海底废墟、废弃传送门、下界要塞、堡垒遗迹、末地城）。
  - 打开存档时自动结合已生成区块的真实 LevelDB 生物群系进行交叉验证，支持一键复制 `/tp` 指令、地图菱形图钉定位与直接传送玩家。
- **可视化玩家与物品栏编辑器**：
  - 完整支持 36 格背包、护甲、副手、27 格末影箱、潜影盒/收纳袋嵌套物品、自定义名称/附魔（含 32767 超限）、现代 `tag.Damage` 耐久度与坐标/属性编辑。
- **通用 NBT 树 & 世界设置编辑**：
  - 支持 `level.dat` 快捷修改与任意玩家/方块实体/实体的全节点 NBT 增删改，内置撤销/重做栈。
- **SukiSU Nova 安全直连 & 沙盒回收站**：
  - 冷启动不探测 `su`，按需授权连接 `RootService`；复杂解析全部在非特权沙盒完成；回写前自动校验游戏进程关闭、自动生成 `.mcworld` 备份、同分区临时目录精确恢复 `uid/gid/mode/SELinux context` 后原子替换。
  - 沙盒删除存档一步确认并移入内置回收站，随时一键还原。

## 目录结构

- `rust-core/` — 纯 Rust 核心引擎（编译为 `libmcbe_ffi.so`，16KB 页对齐）
  - `mcbe-leveldb/`：纯 Rust Mojang LevelDB 读写引擎（None/Snappy/Zlib/ZlibRaw、有界 FD 文件池 + 块缓存、原子提交）
  - `mcbe-nbt/`：Bedrock Little-Endian NBT 编解码、`level.dat` 8 字节头、多 Compound 流与通用树编辑模型
  - `mcbe-world/`：SubChunk v0–v9 / Data3D / Data2D 解析、玩家与物品栏、世界设置、实体与方块实体索引、**基岩版种子遗迹定位器 (`seed_finder`)**、区块裁剪与撤销/重做
  - `mcbe-render/`：Rayon 多线程自适应 LOD 瓦片渲染器、基岩版 MT19937 史莱姆算法、LRU 缓存
  - `mcbe-ffi/`：JNI 桥接层（`libmcbe_ffi.so`）
- `android-app/` — Android Gradle 工程（`minSdk 26`, `targetSdk 35`, `arm64-v8a`）
  - `root/`：`WorldBridgeRootService`（`libsu` Binder IPC）、`PathSecurityPolicy`（路径白名单与防穿越校验）、SukiSU Nova 环境诊断
  - `storage/`：`SandboxWorkspaceManager`（Zip Slip 防护 `.mcworld` 导入导出、SAF 目录导入、自动备份库、回收站）
  - `ui/`：Material 3 首页、俯视地图工作台、种子遗迹查询、物品栏编辑器、世界设置、通用 NBT 树编辑器

## SukiSU Nova 推荐配置与安全说明

1. **按需授权**：应用冷启动时不会主动探测 `su`，避免干扰 Root 隐藏策略；仅在用户主动点击「授权并扫描游戏存档」时连接 `RootService`。
2. **SukiSU Nova App Profile 建议**：
   - 保持默认 Capabilities（至少保留 `CAP_DAC_OVERRIDE`、`CAP_CHOWN`、`CAP_FOWNER` 以在回写时精确还原存档属主与权限）。
   - 若扫描不到 `/data/media/0/Android/data/com.mojang.minecraftpe` 外部存储存档，可在 SukiSU Nova → **应用配置 (App Profile)** 中将 **挂载命名空间 (Mount namespace)** 设为 **Global**。
3. **零原地编辑 & 无损回写**：
   - LevelDB/NBT 解析完全运行在非特权 App 沙盒进程中；`RootService` 仅做白名单文件同步。
   - 回写前强制检测 Minecraft 进程存活、自动压缩原存档至备份库、使用同分区 `.mcbe_staging_*` 恢复 `uid/gid/mode/SELinux context` 后执行原子目录替换。

## 构建指南

```bash
# 1. 运行 Rust 全量单元测试
cd rust-core && cargo test --workspace

# 2. 交叉编译 arm64-v8a Release 动态库并复制至 jniLibs
./scripts/build-rust-android.sh release

# 3. 运行 Android 单元测试并构建 arm64-v8a Debug APK
cd android-app && gradle :app:testDebugUnitTest :app:assembleDebug
```
