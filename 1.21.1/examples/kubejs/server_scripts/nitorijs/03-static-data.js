// kubejs/server_scripts/nitorijs/03-static-data.js
//
// NitoriJS 1.21.1 静态数据 API（A 路线）—— GLData
//
// 1.21.1 与 1.20.1 的唯一写法差异：
//   1.20.1:  ServerEvents.highPriorityData(event => { ... event.addJson(...) ... })
//   1.21.1:  ServerEvents.generateData('after_mods', event => { ... })   // stage 必填
// GLData 的方法名/参数形状不变，只是第一个参数从 DataPackEventJS 变成 KubeDataGenerator。
//
// 生效时机（1.21.1）：
//   - datapack registry（trade / dialog / dialog_starter / quest）只在**进入世界**时加载，
//     /reload 不会重建它们；
//   - data map（characterConfig / giftData / ...）现在是 NeoForge DataMap，**/reload 就会刷新**。
//
// 演示：
//   1) 静态交易报价（registry，全服共享，进世界生效）
//   2) 对话框 + 对话入口（registry）
//   3) data map：物品赠礼数据 + 角色配置（/reload 生效）

ServerEvents.generateData('after_mods', event => {

	// ------------------------------------------------------------------
	// 1) 静态交易报价：5 铜币买 1 钻石，限购 2，一天补货
	//    id 的命名空间是报价自己的 id；文件会写到
	//    data/nitorijs/gensokyolegacy/trade/pack/nitori/static_diamond.json
	// ------------------------------------------------------------------
	GLData.tradeOffer(event, {
		id: 'nitorijs:pack/nitori/static_diamond',
		character: 'gensokyolegacy:kawashiro_nitori',
		output: 'minecraft:diamond',
		coin: 5,
		stock: 2,
		restockTime: 24000
	})

	// 以物换物（PROCESSING）：4 铁锭 + 2 铜币 换 1 金锭
	// 注意 1.21.1 的 ingredient JSON 形态：{item:'id', count:n} 或 {tag:'#tag', count:n}
	GLData.tradeOffer(event, {
		id: 'nitorijs:pack/nitori/static_gold',
		character: 'gensokyolegacy:kawashiro_nitori',
		output: 'minecraft:gold_ingot',
		inputs: [{ item: 'minecraft:iron_ingot', count: 4 }],
		coin: 2,
		stock: 8,
		restockTime: 24000
	})

	// ------------------------------------------------------------------
	// 2) 对话树 + 对话入口（registry）
	// ------------------------------------------------------------------
	GLData.dialog(event, 'nitorijs:pack/nitori/hello', {
		text: 'nitorijs.pack.hello',
		animations: [],
		options: [{
			type: 'gensokyolegacy:simple',
			text: 'nitorijs.pack.hello.bye',
			conditions: [],
			actions: []
		}]
	})

	// 用 override=true 直接顶替她的默认对话入口（默认对话由 default_dialog data map 提供）
	GLData.dialogStarter(event, 'nitorijs:pack/nitori/starter', {
		character: 'gensokyolegacy:kawashiro_nitori',
		conditions: [],
		text: 'nitorijs.pack.starter',
		dialog: 'nitorijs:pack/nitori/hello',
		weight: 1,
		override: true
	})

	// ------------------------------------------------------------------
	// 3) data map（NeoForge DataMap）
	//    文件会写到 data/gensokyolegacy/data_maps/<registry>/<map>.json，
	//    同一 map 的多次调用由 NitoriJS 累积成一个文件。
	//    这里的 JSON 形状与 1.20.1 完全相同（字段名未变）。
	// ------------------------------------------------------------------

	// 让「曲奇」变成可赠礼物品，喜欢的角色额外获得好感
	GLData.giftData(event, 'minecraft:cookie', {
		favor: 8,
		cooldown: 1200,
		type: 'FOOD'
	})

	// 河取的角色配置：回家结构 / 刷新时间等
	GLData.characterConfig(event, 'gensokyolegacy:kawashiro_nitori', {
		structure: 'gensokyolegacy:nitori_house',
		discardTime: 6000,
		respawnTime: 12000,
		wanderRadius: 12,
		noPlayerVanishTime: 30
	})
})
