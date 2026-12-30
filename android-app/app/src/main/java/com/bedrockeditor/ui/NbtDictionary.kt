package com.bedrockeditor.ui

import com.bedrockeditor.bridge.NativeWorldBridge

data class NbtKeyMeta(
    val zhName: String,
    val description: String = "",
    val dangerWarning: String? = null,
)

/**
 * Comprehensive Minecraft Bedrock Edition (1.18–26.x) NBT key & value Chinese translation dictionary.
 * Covers level.dat world settings, gamerules, player profiles, entities, items, and block entities.
 */
object NbtDictionary {
    private val itemNameLookup: Map<String, String> by lazy {
        runCatching { NativeWorldBridge.itemCatalog.associate { it.id to it.zhName } }
            .getOrDefault(emptyMap())
    }

    private val enchantNameLookup: Map<Int, String> by lazy {
        runCatching { NativeWorldBridge.enchantmentCatalog.associate { it.id to it.zhName } }
            .getOrDefault(emptyMap())
    }

    /** Keys whose deletion or malformed modification can corrupt the world or player profile. */
    val CRITICAL_KEYS: Set<String> = setOf(
        "RandomSeed",
        "StorageVersion",
        "InventoryVersion",
        "NetworkVersion",
        "MinimumCompatibleClientVersion",
        "lastOpenedWithVersion",
        "Pos",
        "DimensionId",
        "Inventory",
        "Armor",
        "Offhand",
        "EnderChestInventory",
        "Attributes",
        "UniqueID",
        "identifier",
        "abilities",
        "Generator",
        "FlatWorldLayers",
    )

    private val exactKeys: Map<String, NbtKeyMeta> = mapOf(
        // === level.dat 核心世界字段 ===
        "LevelName" to NbtKeyMeta("世界名称", "存档列表显示的标题"),
        "RandomSeed" to NbtKeyMeta(
            "世界种子",
            "64 位有符号整数地形种子",
            dangerWarning = "修改种子仅影响未探索的新区块，新旧区块交界处会产生断崖或生物群系突变！",
        ),
        "GameType" to NbtKeyMeta(
            "默认游戏模式",
            "0=生存, 1=创造, 2=冒险",
            dangerWarning = "改为创造模式会导致该存档失去 Xbox 成就资格。",
        ),
        "Difficulty" to NbtKeyMeta("游戏难度", "0=和平, 1=简单, 2=普通, 3=困难"),
        "Time" to NbtKeyMeta("世界时间 (Tick)", "每日 24000 刻：1000清晨/6000正午/13000夜晚"),
        "currentTick" to NbtKeyMeta("累计运行刻", "自创建世界以来的总游戏刻数"),
        "LastPlayed" to NbtKeyMeta("最后游玩时间戳", "Unix 秒级时间戳"),
        "DayCycleStopTime" to NbtKeyMeta("昼夜锁定时刻", "正数时锁定时间，-1 表示正常流逝"),
        "SpawnX" to NbtKeyMeta("世界出生点 X", "新玩家或无床玩家的重生 X 坐标"),
        "SpawnY" to NbtKeyMeta("世界出生点 Y", "重生高度（建议留在地表安全高度）", dangerWarning = "Y 过低或卡在方块内会导致出生窒息或掉出世界！"),
        "SpawnZ" to NbtKeyMeta("世界出生点 Z", "新玩家或无床玩家的重生 Z 坐标"),
        "LimitedWorldOriginX" to NbtKeyMeta("有限世界原点 X"),
        "LimitedWorldOriginY" to NbtKeyMeta("有限世界原点 Y"),
        "LimitedWorldOriginZ" to NbtKeyMeta("有限世界原点 Z"),
        "limitedWorldWidth" to NbtKeyMeta("有限世界宽度"),
        "limitedWorldDepth" to NbtKeyMeta("有限世界深度"),
        "StorageVersion" to NbtKeyMeta(
            "存档存储版本",
            "现代基岩版通常为 10",
            dangerWarning = "高危内部字段：随意修改会导致 Minecraft 拒绝加载该存档！",
        ),
        "NetworkVersion" to NbtKeyMeta(
            "网络协议版本",
            "对应基岩版协议号",
            dangerWarning = "高危内部字段：请勿随意更改。",
        ),
        "InventoryVersion" to NbtKeyMeta("物品栏格式版本", "记录上次保存物品栏的游戏版本号"),
        "lastOpenedWithVersion" to NbtKeyMeta("上次打开的游戏版本", "主/次/修订版本号列表"),
        "MinimumCompatibleClientVersion" to NbtKeyMeta("最低兼容客户端版本", "限制旧版本打开的保护字段"),
        "Generator" to NbtKeyMeta(
            "世界生成器类型",
            "0=旧版有限, 1=无限世界, 2=超平坦",
            dangerWarning = "修改生成器类型会导致后续新区块地形剧烈错位！",
        ),
        "FlatWorldLayers" to NbtKeyMeta("超平坦层配置 JSON", "定义超平坦世界各层方块与群系"),
        "NetherScale" to NbtKeyMeta("下界坐标倍率", "默认 8（下界 1 格 = 主世界 8 格）"),
        "IsHardcore" to NbtKeyMeta("极限模式", "1=开启极限模式（死亡不可重生）", dangerWarning = "开启/关闭极限模式会直接影响死亡规则。"),
        "commandsEnabled" to NbtKeyMeta(
            "允许作弊 / 命令",
            "1=开启作弊，0=关闭",
            dangerWarning = "开启作弊将禁用该存档的 Xbox 成就。",
        ),
        "hasBeenLoadedInCreative" to NbtKeyMeta(
            "曾以创造模式加载",
            "为 1 时永久锁定成就；设为 0 且关闭作弊可尝试恢复成就",
        ),
        "hasLockedBehaviorPack" to NbtKeyMeta("锁定行为包"),
        "hasLockedResourcePack" to NbtKeyMeta("锁定资源包"),
        "isFromLockedTemplate" to NbtKeyMeta("来自锁定模板"),
        "isFromWorldTemplate" to NbtKeyMeta("来自世界模板"),
        "isSingleUseWorld" to NbtKeyMeta("一次性世界"),
        "immutableWorld" to NbtKeyMeta("不可修改世界", "1=禁止破坏/放置方块"),
        "bonusChestEnabled" to NbtKeyMeta("生成奖励箱"),
        "bonusChestSpawned" to NbtKeyMeta("奖励箱已生成"),
        "startWithMapEnabled" to NbtKeyMeta("初始地图"),
        "CenterMapsToOrigin" to NbtKeyMeta("地图居中于原点"),
        "ConfirmedPlatformLockedContent" to NbtKeyMeta("平台锁定内容确认"),
        "ForceGameType" to NbtKeyMeta("强制统一游戏模式", "1=玩家进入时强制设为世界默认模式"),
        "LANBroadcast" to NbtKeyMeta("局域网广播"),
        "LANBroadcastIntent" to NbtKeyMeta("局域网可见意图"),
        "MultiplayerGame" to NbtKeyMeta("多人游戏开启"),
        "MultiplayerGameIntent" to NbtKeyMeta("多人游戏意图"),
        "XBLBroadcastIntent" to NbtKeyMeta("Xbox Live 联机可见度"),
        "PlatformBroadcastIntent" to NbtKeyMeta("平台联机可见度"),
        "rainLevel" to NbtKeyMeta("降雨强度", "0.0=晴天, 1.0=大雨"),
        "rainTime" to NbtKeyMeta("降雨状态倒计时 (Tick)"),
        "lightningLevel" to NbtKeyMeta("雷暴强度", "0.0=无雷暴, 1.0=雷暴"),
        "lightningTime" to NbtKeyMeta("雷暴状态倒计时 (Tick)"),
        "BiomeOverride" to NbtKeyMeta("覆盖生物群系"),
        "experiments" to NbtKeyMeta("实验性玩法开关", "包含未发布特性实验选项", dangerWarning = "更改实验性开关可能引起方块/地形兼容问题！"),
        "eduOffer" to NbtKeyMeta("教育版标识"),
        "educationFeaturesEnabled" to NbtKeyMeta("教育版化学功能", "启用教育版化合物与实验台"),
        "WorldPolicies" to NbtKeyMeta("世界策略配置"),

        // === 游戏规则 (Gamerules) ===
        "keepinventory" to NbtKeyMeta("死亡不掉落", "1=保留物品与经验"),
        "mobgriefing" to NbtKeyMeta("生物破坏地形", "苦力怕爆炸、末影人搬方块、村民收割等"),
        "dodaylightcycle" to NbtKeyMeta("昼夜更替"),
        "doweathercycle" to NbtKeyMeta("天气更替"),
        "domobspawning" to NbtKeyMeta("自然生物生成"),
        "domobloot" to NbtKeyMeta("生物战利品掉落"),
        "doentitydrops" to NbtKeyMeta("非生物实体掉落"),
        "dotiledrops" to NbtKeyMeta("挖掘方块掉落"),
        "dofiretick" to NbtKeyMeta("火焰蔓延与熄灭"),
        "doimmediaterespawn" to NbtKeyMeta("立即重生", "跳过死亡界面直接复活"),
        "doinsomnia" to NbtKeyMeta("生成幻翼（失眠机制）"),
        "showcoordinates" to NbtKeyMeta("显示坐标"),
        "showdaysplayed" to NbtKeyMeta("显示已游玩天数"),
        "showdeathmessages" to NbtKeyMeta("显示死亡消息"),
        "showtags" to NbtKeyMeta("显示物品标签"),
        "pvp" to NbtKeyMeta("玩家间伤害 (PVP)"),
        "naturalregeneration" to NbtKeyMeta("自然生命恢复"),
        "randomtickspeed" to NbtKeyMeta(
            "随机刻速度",
            "原版默认值为 1",
            dangerWarning = "切勿设得过高（如 >100），否则会造成严重卡顿、火焰失控或存档卡死！",
        ),
        "spawnradius" to NbtKeyMeta("出生点随机半径"),
        "playerssleepingpercentage" to NbtKeyMeta("跳过夜晚入睡比例 (%)"),
        "recipesunlock" to NbtKeyMeta("配方解锁系统"),
        "dolimitedcrafting" to NbtKeyMeta("仅限已解锁配方合成"),
        "falldamage" to NbtKeyMeta("摔落伤害"),
        "firedamage" to NbtKeyMeta("火焰伤害"),
        "drowningdamage" to NbtKeyMeta("溺水伤害"),
        "freezedamage" to NbtKeyMeta("细雪冰冻伤害"),
        "tntexplodes" to NbtKeyMeta("允许 TNT 爆炸"),
        "respawnblocksexplode" to NbtKeyMeta("床/重生锚跨维度爆炸"),
        "commandblockoutput" to NbtKeyMeta("命令方块执行回显"),
        "commandblocksenabled" to NbtKeyMeta("启用命令方块"),
        "sendcommandfeedback" to NbtKeyMeta("发送命令反馈"),
        "maxcommandchainlength" to NbtKeyMeta("命令链最大长度"),
        "functioncommandlimit" to NbtKeyMeta("函数指令上限"),
        "projectilescanbreakblocks" to NbtKeyMeta("弹射物可破坏方块"),
        "locatorbar" to NbtKeyMeta("玩家定位条 (Locator Bar)"),

        // === 玩家与实体字段 ===
        "Pos" to NbtKeyMeta("坐标 [X, Y, Z]", "实体/玩家当前三维坐标", dangerWarning = "请确保目标 Y 坐标安全，避免卡墙窒息或坠落虚空！"),
        "Rotation" to NbtKeyMeta("视角朝向 [Yaw, Pitch]", "水平偏航角与俯仰角"),
        "Motion" to NbtKeyMeta("速度向量 [Vx, Vy, Vz]", "实体当前移动速度"),
        "DimensionId" to NbtKeyMeta("所在维度", "0=主世界, 1=下界, 2=末地", dangerWarning = "跨维度修改时请同步把 Pos 调整到目标维度的安全位置！"),
        "SpawnDimension" to NbtKeyMeta("个人重生点维度", "0=主世界, 1=下界, 2=末地"),
        "SpawnBlockPositionX" to NbtKeyMeta("重生床/锚方块 X"),
        "SpawnBlockPositionY" to NbtKeyMeta("重生床/锚方块 Y"),
        "SpawnBlockPositionZ" to NbtKeyMeta("重生床/锚方块 Z"),
        "PlayerLevel" to NbtKeyMeta("玩家经验等级"),
        "PlayerLevelProgress" to NbtKeyMeta("当前等级经验进度", "0.0 ~ 1.0 浮点数"),
        "PlayerGameMode" to NbtKeyMeta("玩家个人游戏模式", "0=生存, 1=创造, 2=冒险, 6=旁观"),
        "SelectedInventorySlot" to NbtKeyMeta("手持快捷栏槽位", "0–8"),
        "SelectedContainerId" to NbtKeyMeta("当前选中容器 ID"),
        "Inventory" to NbtKeyMeta("玩家背包 (36 格)", "0–8 快捷栏，9–35 主背包", dangerWarning = "高危容器节点：删除会清空玩家全部背包物品！"),
        "Armor" to NbtKeyMeta("护甲栏 (4 格)", "0头盔, 1胸甲, 2护腿, 3靴子", dangerWarning = "删除会清空玩家所有穿戴护甲！"),
        "Offhand" to NbtKeyMeta("副手槽位", "左手持有的盾牌/图腾等"),
        "EnderChestInventory" to NbtKeyMeta("末影箱物品 (27 格)", "跨维度随身末影箱存储", dangerWarning = "删除会清空末影箱内全部物品！"),
        "PlayerUIItems" to NbtKeyMeta("合成格/界面暂存物品"),
        "Attributes" to NbtKeyMeta("生物属性列表", "生命、饥饿、移速、攻击力、幸运值等", dangerWarning = "高危节点：删除或破坏结构会导致玩家血量/移动异常！"),
        "ActiveEffects" to NbtKeyMeta("生效中的药水效果"),
        "abilities" to NbtKeyMeta("玩家能力权限", "飞行、无敌、瞬毁、建造、传送等开关"),
        "flying" to NbtKeyMeta("正在飞行"),
        "mayfly" to NbtKeyMeta("允许飞行"),
        "invulnerable" to NbtKeyMeta("无敌模式"),
        "instabuild" to NbtKeyMeta("瞬间破坏 / 创造建造"),
        "build" to NbtKeyMeta("允许放置方块"),
        "mine" to NbtKeyMeta("允许挖掘方块"),
        "op" to NbtKeyMeta("管理员权限 (OP)"),
        "teleport" to NbtKeyMeta("允许传送"),
        "flySpeed" to NbtKeyMeta("飞行速度倍率", "默认 0.05"),
        "walkSpeed" to NbtKeyMeta("行走速度倍率", "默认 0.1"),
        "Air" to NbtKeyMeta("剩余氧气值", "满值 300 刻"),
        "Fire" to NbtKeyMeta("着火剩余刻"),
        "FallDistance" to NbtKeyMeta("累计坠落距离"),
        "OnGround" to NbtKeyMeta("是否站在地面"),
        "Invulnerable" to NbtKeyMeta("无敌状态"),
        "IsBaby" to NbtKeyMeta("幼年形态"),
        "IsTamed" to NbtKeyMeta("已被驯服"),
        "IsTrusting" to NbtKeyMeta("信任玩家"),
        "IsAngry" to NbtKeyMeta("激怒状态"),
        "IsGliding" to NbtKeyMeta("鞘翅滑翔中"),
        "IsSwimming" to NbtKeyMeta("游泳中"),
        "IsAutonomous" to NbtKeyMeta("自主行为模式"),
        "Sleeping" to NbtKeyMeta("正在睡觉"),
        "Sneaking" to NbtKeyMeta("正在潜行"),
        "Dead" to NbtKeyMeta("是否已死亡"),
        "Persistent" to NbtKeyMeta("持久化（不自然刷新消失）"),
        "CustomName" to NbtKeyMeta("自定义名称"),
        "CustomNameVisible" to NbtKeyMeta("始终显示名称铭牌"),
        "identifier" to NbtKeyMeta("实体类型 ID", "如 minecraft:villager_v2", dangerWarning = "修改实体 ID 可能导致实体消失或存档报错！"),
        "UniqueID" to NbtKeyMeta("实体唯一 64 位 ID", dangerWarning = "高危内部标识：请勿修改，否则会与区块索引脱节！"),
        "OwnerNew" to NbtKeyMeta("主人实体 UniqueID", "驯服宠物归属的玩家 ID"),
        "Health" to NbtKeyMeta("当前生命值"),
        "Variant" to NbtKeyMeta("生物变种编号", "如马毛色、猫品种、村民职业"),
        "MarkVariant" to NbtKeyMeta("次级外观变种"),
        "Color" to NbtKeyMeta("主颜色索引", "0–15 羊毛/项圈颜色"),
        "Color2" to NbtKeyMeta("副颜色索引"),
        "Tags" to NbtKeyMeta("实体标签列表", "用于命令选择器 @e[tag=...]"),
        "Offers" to NbtKeyMeta("村民交易表", "包含 Recipes 交易条目"),
        "Recipes" to NbtKeyMeta("交易配方列表"),
        "TradeTier" to NbtKeyMeta("村民交易等级", "0新手 ~ 4大师"),
        "TradeExperience" to NbtKeyMeta("村民交易经验值"),
        "WardenThreatLevel" to NbtKeyMeta("监守者威胁等级"),
        "DeathDimension" to NbtKeyMeta("上次死亡维度"),
        "DeathPositionX" to NbtKeyMeta("上次死亡 X"),
        "DeathPositionY" to NbtKeyMeta("上次死亡 Y"),
        "DeathPositionZ" to NbtKeyMeta("上次死亡 Z"),

        // === 物品与附魔字段 ===
        "Name" to NbtKeyMeta("命名空间 ID / 显示名", "物品、方块或属性名称"),
        "Count" to NbtKeyMeta("堆叠数量", "通常 1–64（Byte）"),
        "Damage" to NbtKeyMeta("耐久损耗 / 数据值", "0 表示满耐久或默认子类型"),
        "Slot" to NbtKeyMeta("容器槽位编号"),
        "WasPickedUp" to NbtKeyMeta("是否曾被拾取"),
        "tag" to NbtKeyMeta("物品附加 NBT 数据", "包含附魔、改名、耐久、纹饰与容器物品"),
        "display" to NbtKeyMeta("物品显示属性", "自定义名称与 Lore 描述"),
        "Lore" to NbtKeyMeta("物品描述文本列表"),
        "ench" to NbtKeyMeta("附魔列表", "每项含 id 与 lvl"),
        "id" to NbtKeyMeta("类型 / 附魔 ID"),
        "lvl" to NbtKeyMeta("附魔等级", "最高 32767（Short 上限）"),
        "RepairCost" to NbtKeyMeta("铁砧修复惩罚", "设为 0 可消除“过于昂贵”限制"),
        "Unbreakable" to NbtKeyMeta("无法破坏", "1=无限耐久"),
        "minecraft:keep_on_death" to NbtKeyMeta("死亡保留", "1=死亡时不掉落此物品"),
        "minecraft:item_lock" to NbtKeyMeta("物品锁定", "1=锁定在槽位, 2=锁定在背包"),
        "Items" to NbtKeyMeta("容器内部物品列表", "箱子/木桶/潜影盒/漏斗内物品"),
        "storage_item_component_content" to NbtKeyMeta("收纳袋内部物品 (1.21+)"),
        "Trim" to NbtKeyMeta("盔甲纹饰", "包含 Material 与 Pattern"),
        "Block" to NbtKeyMeta("方块完整状态数据"),
        "states" to NbtKeyMeta("方块属性状态"),
        "Current" to NbtKeyMeta("属性当前值"),
        "Base" to NbtKeyMeta("属性基础值"),
        "Max" to NbtKeyMeta("属性上限"),
        "Min" to NbtKeyMeta("属性下限"),
        "DefaultMax" to NbtKeyMeta("默认上限"),
        "DefaultMin" to NbtKeyMeta("默认下限"),

        // === 方块实体 (BlockEntity) 字段 ===
        "x" to NbtKeyMeta("方块 X 坐标"),
        "y" to NbtKeyMeta("方块 Y 坐标"),
        "z" to NbtKeyMeta("方块 Z 坐标"),
        "isMovable" to NbtKeyMeta("允许活塞推动"),
        "BurnTime" to NbtKeyMeta("熔炉剩余燃料刻"),
        "CookTime" to NbtKeyMeta("熔炉当前烧炼进度"),
        "BurnDuration" to NbtKeyMeta("燃料总燃烧时间"),
        "StoredXPInt" to NbtKeyMeta("熔炉储存经验值"),
        "Text" to NbtKeyMeta("告示牌文本"),
        "FrontText" to NbtKeyMeta("告示牌正面文本"),
        "BackText" to NbtKeyMeta("告示牌背面文本"),
        "Command" to NbtKeyMeta("命令方块指令"),
        "LastOutput" to NbtKeyMeta("命令方块上次输出"),
        "auto" to NbtKeyMeta("保持开启（无需红石）"),
        "powered" to NbtKeyMeta("已接收红石充能"),
        "EntityIdentifier" to NbtKeyMeta("刷怪笼生成生物 ID"),
        "Delay" to NbtKeyMeta("刷怪笼下次生成倒计时"),
        "SpawnCount" to NbtKeyMeta("每次刷怪数量"),
        "SpawnRange" to NbtKeyMeta("刷怪半径"),
        "RequiredPlayerRange" to NbtKeyMeta("激活所需玩家距离"),
        "Primary" to NbtKeyMeta("信标主效果 ID"),
        "Secondary" to NbtKeyMeta("信标副效果 ID"),
    )

    fun lookup(keyName: String): NbtKeyMeta? {
        exactKeys[keyName]?.let { return it }
        // Case-insensitive fallback for gamerules that vary in casing across versions
        val lower = keyName.lowercase()
        return exactKeys[lower]
    }

    /**
     * Produces a human-friendly Chinese annotation for well-known NBT values (enums, booleans,
     * minecraft:* item/attribute IDs, enchantment IDs).
     */
    fun explainValue(keyName: String, tagType: String, rawValue: String?): String? {
        if (rawValue.isNullOrBlank()) return null
        val v = rawValue.trim()

        // Dimension enums
        if (keyName == "DimensionId" || keyName == "SpawnDimension" || keyName == "DeathDimension") {
            return when (v) {
                "0" -> "主世界"
                "1" -> "下界"
                "2" -> "末地"
                else -> null
            }
        }
        // Game mode enums
        if (keyName == "GameType" || keyName == "PlayerGameMode") {
            return when (v) {
                "0" -> "生存模式"
                "1" -> "创造模式"
                "2" -> "冒险模式"
                "5" -> "默认模式"
                "6" -> "旁观模式"
                else -> null
            }
        }
        if (keyName == "Difficulty") {
            return when (v) {
                "0" -> "和平"
                "1" -> "简单"
                "2" -> "普通"
                "3" -> "困难"
                else -> null
            }
        }
        if (keyName == "Generator") {
            return when (v) {
                "0" -> "旧版有限"
                "1" -> "无限世界"
                "2" -> "超平坦"
                else -> null
            }
        }
        if (keyName == "Name" && v.startsWith("minecraft:")) {
            itemNameLookup[v]?.let { return it }
            return when (v) {
                "minecraft:health" -> "生命值属性"
                "minecraft:player.hunger" -> "饥饿值属性"
                "minecraft:player.saturation" -> "饱和度属性"
                "minecraft:player.exhaustion" -> "消耗度属性"
                "minecraft:player.level" -> "经验等级属性"
                "minecraft:player.experience" -> "经验进度属性"
                "minecraft:movement" -> "移动速度属性"
                "minecraft:attack_damage" -> "攻击伤害属性"
                "minecraft:absorption" -> "伤害吸收属性"
                "minecraft:luck" -> "幸运值属性"
                "minecraft:knockback_resistance" -> "击退抗性属性"
                else -> null
            }
        }
        if (keyName == "id" && tagType == "short") {
            v.toIntOrNull()?.let { enchId ->
                enchantNameLookup[enchId]?.let { return "附魔: $it" }
            }
        }
        if (tagType == "byte" && (v == "0" || v == "1")) {
            val meta = lookup(keyName)
            if (meta != null && keyName != "Count" && keyName != "Slot") {
                return if (v == "1") "开启 / 是" else "关闭 / 否"
            }
        }
        return null
    }
}
