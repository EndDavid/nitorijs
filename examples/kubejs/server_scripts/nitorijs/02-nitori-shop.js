// kubejs/server_scripts/nitorijs/02-nitori-shop.js
//
// NitoriJS 运行期交易 API —— 主题示例
//
// 演示：
//   1) 删掉荷取原有的收购（buy_*）报价，换成自己的目录
//   2) 稳定的脚本 id + 显式补货时间
//   3) 价格随玩家等级浮动
//   4) 各种物品来源：minecraft 原版、forge 标签、其它 mod
//   5) BUYING / TRADE / PROCESSING 三种报价各给一条
//   6) 修改原版报价（例如把水枪限购改成 2 把）
//   7) conditions：条件上架
//   8) GL.tradeComplete 交易完成


var NITORI = 'gensokyolegacy:kawashiro_nitori'

// 统一给“购买”的 TRADE 报价打折/涨价：等级越高越便宜
function playerPrice(event, base) {
	var level = event.player.experienceLevel
	var discount = Math.min(0.4, level * 0.01) // 100 级最多打 6 折
	return Math.max(1, Math.ceil(base * (1.0 - discount)))
}

GL.trade(event => {
	if (event.characterId !== NITORI) return

	// 清掉原有收购报价
	for (var i = event.offers.length - 1; i >= 0; i--) {
		var id = event.offers[i].id
		if (id.indexOf('gensokyolegacy:nitori/buy_') === 0) {
			event.offers[i].remove()
		}
	}

	// 改一条原版报价
	// 水枪原版每天 1 把；改成 2 把/2 天
	for (var i = 0; i < event.offers.length; i++) {
		var offer = event.offers[i]
		if (offer.id === 'gensokyolegacy:nitori/sell_water_pistol') {
			offer.setStock(2)
			offer.setRestockTime(48000)
		}
	}

	// 购买 TRADE
	var level = event.player.experienceLevel

	// 铜币价随等级下降
	event.addOffer({
		id: 'pack/nitori/gold_ingot_1',
		output: 'minecraft:gold_ingot x8',
		coin: playerPrice(event, 12),
		stock: 16,
		restockTime: 24000
	})

	// 等级限制：20 级才上架
	if (level >= 20) {
		event.addOffer({
			id: 'pack/nitori/redstone_block',
			output: 'minecraft:redstone_block x4',
			coin: playerPrice(event, 24),
			stock: 8,
			restockTime: 24000
		})
	}

	// 其它模组的物品
	if (Item.exists('create:brass_ingot')) {
		event.addOffer({
			id: 'pack/nitori/brass_bundle',
			output: 'create:brass_ingot x16',
			coin: playerPrice(event, 32),
			stock: 4,
			restockTime: 24000
		})
	}
	if (Item.exists('create:shaft')) {
		event.addOffer({
			id: 'pack/nitori/shaft',
			output: 'create:shaft x16',
			coin: playerPrice(event, 8),
			stock: 16,
			restockTime: 24000
		})
	}

	// 产出也可以直接给 KubeJS ItemStack（数量由 ItemStack 决定）
	event.addOffer({
		id: 'pack/nitori/gear_bundle',
		output: Item.of('minecraft:iron_ingot', 16),
		coin: playerPrice(event, 64),
		stock: 1,
		restockTime: 48000
	})

	// 条件上架：完成过灵梦的符纸材料任务才卖
	event.addOffer({
		id: 'pack/nitori/reimu_collab',
		output: 'minecraft:name_tag x1',
		coin: playerPrice(event, 40),
		stock: 2,
		restockTime: 48000,
		conditions: [
			{ type: 'gensokyolegacy:has_quest_completed', quest: 'gensokyolegacy:reimu/talisman_materials' }
		]
	})

	// 收购 BUYING
	// gensokyolegacy:coin → BUYING
	event.addOffer({
		id: 'pack/nitori/buy_copper',
		output: 'gensokyolegacy:coin x3',
		inputs: ['minecraft:copper_ingot x16'],
		stock: 8,
		restockTime: 12000
	})

	// 标签收购：任意羊毛 4 个 = 2 铜币
	event.addOffer({
		id: 'pack/nitori/buy_wool',
		output: 'gensokyolegacy:coin x2',
		inputs: [{ tag: '#minecraft:wool', count: 4, text: '任意羊毛' }],
		stock: 8,
		restockTime: 12000
	})

	// 加工（以物换物） PROCESSING
	// 2 个铁块 -> 1 个红石比较器
	event.addOffer({
		id: 'pack/nitori/iron_to_comparator',
		inputs: ['minecraft:iron_block x2'],
		output: 'minecraft:comparator',
		stock: 4,
		restockTime: 24000
	})

	// 河童合金技术
	if (Item.exists('create:brass_ingot')) {
		event.addOffer({
			id: 'pack/nitori/brass_from_copper_zinc',
			output: 'create:brass_ingot x2',
			inputs: [
				'minecraft:copper_ingot x1',
				'#forge:ingots/zinc x1'
			],
			stock: 8,
			restockTime: 24000
		})
	}
})

GL.tradeComplete(event => {
	if (event.characterId === NITORI) {
		// 每次和荷取成交给 5 点经验（vanilla Player#giveExperiencePoints）
		event.player.giveExperiencePoints(5)
		console.info('[NitoriJS] tradeComplete: ' + event.offerId + ' → ' +
			event.output.getHoverName().getString() + ' x' + event.output.getCount())
	}
})
