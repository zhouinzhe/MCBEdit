# MCBEdit — Minecraft 基岩版存档编辑器 & 种子遗迹查询 (Rust + Android arm64-v8a)

基于 **Rust 核心引擎** + **Kotlin / Jetpack Compose (Material 3)** 净室原创编写的 Minecraft Bedrock Edition（适配至 1.21–26.x 最新格式）Android `arm64-v8a` 存档编辑器，UI 交互思路借鉴 Blocktopograph，优先适配 **SukiSU Nova**（兼容 KernelSU / KSU-Next / Magisk / APatch）及免 Root SAF 导入导出。

## 核心特性

- **原汁原味 1:1 俯视地图 + 远景节能 LOD + 高稳定解码**：
  - 近景严格 **1 方块 = 1 像素**（无人工超分模糊/伪纹理），跳过矮草/花卉/落叶等非实体地表杂物避免噪点碎裂，平滑雪层高度差；缩小时自动切换至 LOD 1 (2×) / LOD 2 (4×) 节能渲染。
  - 修复 `cx & 0xFF == 126` 区块键误过滤、WAL 尾损容错恢复与单区块隔离防空白瓦片；支持主世界 / 下界 / 末地、地表 / 洞穴透视 / 生物群系 / 高度热力图层、史莱姆区块、实体图钉及区块裁剪。
- **内置离线 Mini-ChunkBase（`cubiomes` 群系底图 + 22 种像素遗迹图标，直接融入视图图层）**：
  - 集成纯 MIT 协议上游 `Cubitect/cubiomes` 1.18–26.x 离线群系引擎（`mcbe-cubiomes`），无需联网、无需网页 WebView：
    - **未探索区域种子群系底图**：在主世界 / 下界 / 末地俯视地图中，已探索区块显示原汁原味 1:1 真实地形，未生成空白区域无缝显示 ChunkBase 风格彩色群系底图与 1px 群系边界线（顶部 HUD 与「视图图层」抽屉一键开关），点击未探索区块也能离线预测群系与大致地表高度。
    - **22 种 ChunkBase 风格 32×32 像素遗迹图标**：内置村庄、要塞、古城、试炼密室、林地府邸、海底神殿、掠夺者前哨站、沙漠神殿、丛林神庙、女巫小屋、雪屋、古迹废墟、沉船、海底废墟、埋藏宝藏、废弃矿井、废弃传送门、下界要塞、堡垒遗迹、下界化石、末地城共 22 种高清像素遗迹图标，自动按 `cubiomes` 离线群系过滤假阳性坐标，已探索区块自动标绿点实测校验。
  - 独立「离线种子地图」支持 LOD 0–6 无限广角平移缩放，实时渲染全图离线群系底图、史莱姆区块、网格与像素遗迹图标，支持一键复制 `/tp`、地图居中、跳转存档地图与传送玩家（顶部保留可选外部浏览器打开按钮）。
- **可视化玩家与物品栏编辑器（全道具 + 游戏贴图 + 合法附魔开关）**：
  - 内置 **1,452+ 种基岩版全道具库**（武器/工具/装备/食物药水/材料唱片/全建筑方块/自然矿石/容器装饰/红石交通/全 80+ 刷怪蛋/技术命令方块，12 分类筛选 + 中英双语检索 + 自定义 Addon ID）。
  - **内置原版全道具图集（离线免提取）+ 自定义 `.mcpack` 覆盖**：基于官方 `Mojang/bedrock-samples` (`v1.26.70.3`) 预构建 32×32 单张图集（约 836 KB），内置 **1,452/1,452 全道具原版像素贴图 + 22 种像素遗迹图标**（完整方块自动渲染为 MC 背包风格 3D 立体等距方块、台阶/楼梯/栅栏/围墙独立形态、草方块与树叶原版绿染色），离线秒开零权限；仍支持按需导入自定义 `.mcpack`/`.zip` 材质包或从本机 APK 叠加覆盖。
  - **合法附魔开关**：支持一键切换「仅限合法附魔（原版兼容）」与「自由模式（最高 32767）」，精确区分剑/斧/弓/弩/三叉戟/重锤/护甲/工具兼容附魔并自动处理互斥附魔。
  - Rust 引擎预索引 `player_server_*` 玩家键；UI 采用固定单行切换栏 + 可搜索 `ModalBottomSheet` 懒加载列表，百人联机存档也能流畅展开编辑。
- **NBT 中文翻译词典 & 危险修改项注意事项**：
  - 内置 150+ 基岩版常见 NBT 字段中文名称、作用说明与值解释（维度/游戏模式/附魔/物品/属性等），支持中英双语检索与一键开关翻译。
  - 在修改随机种子、出生点高度、随机刻速率、超限堆叠/附魔、跨维度坐标、裁剪区块、删除核心 NBT 节点与 Root 回写等高风险操作处提供分级安全警示与二次防误删确认。
- **应用全局设置 (`AppSettings`)**：
  - 支持主题模式（跟随系统 / 浅色 / 深色）、Material You 动态取色、默认地图图层开关（含未探索群系底图与遗迹图层）、瓦片缓存容量调节（128–1024）、遗迹扫描半径、NBT 中文翻译开关、高危警告提示开关与 Root 安全策略配置。
- **SukiSU Nova 安全直连 & 沙盒回收站**：
  - 冷启动不探测 `su`，按需授权连接 `RootService`；复杂解析全部在非特权沙盒完成；回写前自动校验游戏进程关闭、自动生成 `.mcworld` 备份、同分区临时目录精确恢复 `uid/gid/mode/SELinux context` 后原子替换。
  - 沙盒删除存档一步确认并移入内置回收站，随时一键还原。

## 目录结构

- `rust-core/` — 纯 Rust + C 核心引擎（编译为 `libmcbe_ffi.so`，16KB 页对齐）
  - `mcbe-cubiomes/`：封装纯 MIT 上游 `Cubitect/cubiomes`（1.18–26.x 主世界/下界/末地多噪声群系引擎 + Bedrock 群系 ID 标准化映射）
  - `mcbe-leveldb/`：纯 Rust Mojang LevelDB 读写引擎（None/Snappy/Zlib/ZlibRaw、有界 FD 文件池 + 块缓存、原子提交）
  - `mcbe-nbt/`：Bedrock Little-Endian NBT 编解码、`level.dat` 8 字节头、多 Compound 流与通用树编辑模型
  - `mcbe-world/`：SubChunk v0–v9 / Data3D / Data2D 解析、预索引多人玩家与物品栏、世界设置、实体与方块实体索引、**基岩版离线种子遗迹定位器 (`seed_finder`，22 种结构 + `cubiomes` 群系校验)**、区块裁剪与撤销/重做
  - `mcbe-render/`：Rayon 多线程自适应 LOD 瓦片渲染器（支持未探索区域种子群系底图与独立 LOD 0–6 离线群系图）、基岩版 MT19937 史莱姆算法、LRU 缓存
  - `mcbe-ffi/`：JNI 桥接层（`libmcbe_ffi.so`）
- `android-app/` — Android Gradle 工程（`minSdk 26`, `targetSdk 35`, `arm64-v8a`）
  - `root/`：`WorldBridgeRootService`（`libsu` Binder IPC）、`PathSecurityPolicy`（路径白名单与防穿越校验）、SukiSU Nova 环境诊断
  - `storage/`：`SandboxWorkspaceManager`（Zip Slip 防护 `.mcworld` 导入导出、SAF 目录导入、自动备份库、回收站）、`MinecraftTextureRepository`（内置原版 32×32 物品+遗迹图集 + 自定义材质覆盖）、`AppSettingsRepository`（全局偏好持久化）
  - `ui/`：Material 3 首页、俯视地图工作台（含未探索群系底图与像素遗迹图层）、离线种子地图、多玩家物品栏编辑器、世界设置、中英双语 NBT 树编辑器（`NbtDictionary`）、全局设置页与分级安全警示横幅
- `scripts/` — 构建与资源同步脚本
  - `build-rust-android.sh`：交叉编译 `arm64-v8a` Rust 动态库
  - `build-vanilla-textures.py`：从官方 `Mojang/bedrock-samples` 稀疏拉取并重打包内置 32×32 原版物品与 22 种像素遗迹图集（`assets/vanilla_textures/atlas.{png,json}`）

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

# 3. （可选）从 Mojang/bedrock-samples 拉取并更新内置原版贴图图集
python3 scripts/build-vanilla-textures.py

# 4. 运行 Android 单元测试并构建 arm64-v8a Debug APK
cd android-app && gradle :app:testDebugUnitTest :app:assembleDebug
```
