// ============================================================================
// NitoriJS 功能自测 · 第 7 项（默认关闭 + 仅示例）：其余 l2 data map
// 这些 map 都是「整值覆盖」，并且需要特定场景（床/宴会/角色结构）才能验证；乱写可能破坏存档数据。
// 下面是**可直接启用**的写法示例（each 都经过 GLData 校验），把 ENABLED 改 true 再重进世界。
// 建议：先只开一项，确认无报错后再开下一项。
// ============================================================================
var NJS_TEST_ADVANCED_MAPS = false

if (NJS_TEST_ADVANCED_MAPS) {
	ServerEvents.highPriorityData(event => {
		// 1) 角色配置：给荷取指定一个家结构 + 重生/消失时间
		//    验证：她会在该结构生成；改大 respawnTime 后杀死她，要等更久才重生。
		// GLData.characterConfig(event, 'gensokyolegacy:kawashiro_nitori', {
		// 	structure: 'gensokyolegacy:morichika_shop',
		// 	discardTime: 6000, respawnTime: 12000, wanderRadius: 12, noPlayerVanishTime: 30
		// })

		// 2) 床：把某张床绑定到某个角色（block id 形如 gensokyolegacy:<char>_bed，需确认具体 id）
		// GLData.bedData(event, 'gensokyolegacy:reimu_bed', { type: 'gensokyolegacy:hakurei_reimu' })

		// 3) 宴会食物：给蛋糕设 appeal；4) 宴会口味：让荷取有资格参加宴会
		// GLData.partyFood(event, 'minecraft:cake', { appeal: 10 })
		// GLData.partyTaste(event, 'gensokyolegacy:kawashiro_nitori', {
		// 	weight: 1, minReputation: 0, minAppeal: 1,
		// 	maxReputation: 500, repBonus: 0.5, maxAppeal: 100,
		// 	fulfillment: 20, hungrySeat: 60, fullSeat: 160, leaveChance: 0.05, repGain: 0.05
		// })

		// 5) 结构配置：最复杂、整值覆盖；查询 GL 自带 data/gensokyolegacy/gensokyolegacy_config/structure_config/main.json
		//    后整份复制 + 改 visitors 才安全。不要手写 interior/house。
		// GLData.structureConfig(event, 'gensokyolegacy:morichika_shop', { ...完整值... })

		console.info('[NITORIJS-TEST][advanced] enabled but all entries are commented out - uncomment one at a time')
	})
}
