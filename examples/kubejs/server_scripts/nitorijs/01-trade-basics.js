// kubejs/server_scripts/nitorijs/01-trade-basics.js
//
// NitoriJS 运行期交易 API —— 基础示例
//
// 演示：
//   1) 全局涨价（铜币）
//   2) 按角色加货
//   3) 按角色删货
//   4) BUYING：角色收购
//   5) PROCESSING：加工（以物换物）
//   6) conditions：条件上架（服务端评估）
//   7) GL.tradeComplete：成交后的统计/额外奖励


GL.trade(event => {
	// 全局涨价 25%
	// 只处理玩家付铜币的 TRADE 报价
	for (let i = 0; i < event.offers.length; i++) {
		const offer = event.offers[i]

		// 只放大 TRADE；BUYING（角色付钱）和 PROCESSING（物物）保持原价
		if (offer.kind !== 'TRADE') continue

		const price = offer.coin
		if (price <= 0) continue

		// 向上取整，至少 1
		// （属性赋值 = JavaBean setter；若你的 KubeJS 版本不生效，改用 offer.setCoin(...)）
		offer.coin = Math.max(1, Math.ceil(price * 1.25))
	}

	// 按角色加货
	if (event.characterId === 'gensokyolegacy:kawashiro_nitori') {
		// 河城荷取：卖钻石
		event.addOffer({
			id: 'pack/nitori/diamond',
			output: 'minecraft:diamond',
			coin: 64,
			stock: 2,
			restockTime: 24000
		})

		// 只对 10 级以上的玩家卖下界合金碎片
		if (event.player.experienceLevel >= 10) {
			event.addOffer({
				id: 'pack/nitori/netherite_scrap',
				output: 'minecraft:netherite_scrap',
				coin: 48,
				stock: 1,
				restockTime: 24000
			})
		}

		// 其它模组的物品
		if (Item.exists('create:brass_ingot')) {
			event.addOffer({
				id: 'pack/nitori/brass_ingot',
				output: 'create:brass_ingot x8',
				coin: 16,
				stock: 4,
				restockTime: 24000
			})
		}
	}

	// 按角色删货
	// 例：荷取不再收煤炭（原报价 registry id 是 gensokyolegacy:nitori/buy_coal）
	if (event.characterId === 'gensokyolegacy:kawashiro_nitori') {
		event.removeOffer('gensokyolegacy:nitori/buy_coal')
	}

	// BUYING: 角色收购
	if (event.characterId === 'gensokyolegacy:hakurei_reimu') {
		event.addOffer({
			id: 'pack/reimu/rotten_flesh',
			output: 'gensokyolegacy:coin x2',
			inputs: ['minecraft:rotten_flesh x8'],
			stock: 16,
			restockTime: 24000
		})
	}

	// PROCESSING: 加工（以物换物）
	// 森近霖之助：3 个任意绿宝石（forge 标签）换 1 个钻石
	if (event.characterId === 'gensokyolegacy:morichika_rinnosuke') {
		event.addOffer({
			id: 'pack/rinnosuke/emerald_to_diamond',
			inputs: [{ item: '#forge:gems/emerald', count: 3, text: '任意绿宝石' }],
			output: 'minecraft:diamond',
			stock: 1,
			restockTime: 24000
		})
	}

	// 条件上架
	if (event.characterId === 'gensokyolegacy:kawashiro_nitori') {
		// 玩家挖到过钻石（进度）才卖绿宝石块
		event.addOffer({
			id: 'pack/nitori/emerald_block_after_diamond',
			output: 'minecraft:emerald_block x1',
			coin: 96,
			stock: 4,
			restockTime: 24000,
			conditions: [
				{ type: 'gensokyolegacy:has_advancement', advancement: 'minecraft:story/mine_diamond' }
			]
		})

		// 完成过灵梦的符纸材料任务才卖这张“联名货”（跨角色的条件也可以写在任意角色身上）
		event.addOffer({
			id: 'pack/nitori/lucky_charm',
			output: 'minecraft:name_tag x1',
			coin: 32,
			stock: 2,
			restockTime: 24000,
			conditions: [
				{ type: 'gensokyolegacy:has_quest_completed', quest: 'gensokyolegacy:reimu/talisman_materials' }
			]
		})
	}
})

GL.tradeComplete(event => {
	// 成交发生后触发
	// GL.trade 每次打开会触发多次
	// 可用上下文：event.player / event.output / event.characterId / event.offerId / event.offer
	console.info('[NitoriJS] trade complete: ' + event.characterId +
		' / ' + event.offerId +
		' -> ' + event.output.getHoverName().getString())

	// 例：和森近霖之助成交额外送 1 个绿宝石
	if (event.characterId === 'gensokyolegacy:morichika_rinnosuke') {
		event.player.addItem(Item.of('minecraft:emerald', 1))
	}
})
