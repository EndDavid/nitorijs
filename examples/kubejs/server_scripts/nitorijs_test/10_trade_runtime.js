// ============================================================================
// NitoriJS 功能自测 · 第 1 项：运行期交易（B 路线）GL.trade / GL.tradeComplete
// 验证：找「河城荷取」对话 → 点「交易」。
//   1) 列表里原有的 buy_coal 消失
//   2) 出现 4 个测试商品：test/diamond、test/ingots（铁锭换金/黄铜）、test/sell_rotten、
//      test/process_apple
//   3) 条件永远不满足的 test/hidden 不出现
//   4) 卖腐肉给荷取会得到 3 铜币（BUYING）；成交后日志出现 [tradeComplete]
//   5) 成交任意 test/* 商品后背包会多 1 个苹果（自定义成交奖励）
// 关闭：把下面 ENABLED 改成 false，然后要重进世界（脚本在加载时执行）。
// ============================================================================
var NJS_TEST_TRADE_RUNTIME = true

if (NJS_TEST_TRADE_RUNTIME) {
	var njsTradeLog = msg => console.info('[NITORIJS-TEST][trade-runtime] ' + msg)
	njsTradeLog('registered')

	GL.trade(event => {
		if (event.characterId !== 'gensokyolegacy:kawashiro_nitori') return
		njsTradeLog('fire: player=' + event.player.getGameProfile().getName() + ' offers=' + event.offers.length)

		// (1) 改价：第一条「角色付钱给玩家」的报价，铜币收入 +5
		for (var i = 0; i < event.offers.length; i++) {
			var o = event.offers[i]
			if (o.getKind() === 'BUYING' && o.getCoin() > 0) {
				var before = o.getCoin()
				o.setCoin(before + 5)
				njsTradeLog('price change: ' + o.id + ' ' + before + ' -> ' + o.getCoin())
				break
			}
		}

		// (2) 删除原版报价：验证 removeOffer
		event.removeOffer('gensokyolegacy:nitori/buy_coal')

		// (3) 新增 TRADE：玩家花 7 铜币买钻石
		event.addOffer({ id: 'test/diamond', output: 'minecraft:diamond', coin: 7, stock: 3, restockTime: 24000 })

		// (4) 新增 TRADE：物物/标签原料，产物优先用其它模组物品
		// 标签直接写 Forge 习惯的 #forge:ingots/iron 即可：Fabric 上该标签为空时，NitoriJS 会自动
		// 换成等价 common tag（#c:iron_ingots）并打 INFO 日志；两者都不存在的标签会让该报价被丢弃
		// 并打出 WARN（这样的报价本来也无法成交，旧版还会让 GL 的交易界面 tooltip 崩溃）。
		if (Item.exists('create:brass_ingot')) {
			event.addOffer({ id: 'test/ingots', output: 'create:brass_ingot x2', inputs: [{ item: '#forge:ingots/iron', count: 4 }], stock: 5, restockTime: 24000 })
		} else {
			event.addOffer({ id: 'test/ingots', output: 'minecraft:gold_ingot x2', inputs: [{ item: '#forge:ingots/iron', count: 4 }], stock: 5, restockTime: 24000 })
		}

		// (5) 新增 BUYING：玩家卖 8 腐肉换 3 铜币
		event.addOffer({ id: 'test/sell_rotten', inputs: ['minecraft:rotten_flesh x8'], output: 'gensokyolegacy:coin x3', stock: 16, restockTime: 24000 })

		// (6) 新增 PROCESSING：3 苹果 -> 1 金苹果（无铜币）
		event.addOffer({ id: 'test/process_apple', inputs: ['minecraft:apple x3'], output: 'minecraft:golden_apple', stock: 2, restockTime: 24000 })

		// (7) 条件永远不满足：这条不应出现在界面里
		event.addOffer({ id: 'test/hidden', output: 'minecraft:nether_star', coin: 1, stock: 1, conditions: [{ type: 'gensokyolegacy:self_reputation', reputation: 1000000 }] })

		njsTradeLog('fire: after script adds offers=' + event.offers.length)
	})

	GL.tradeComplete(event => {
		var id = event.offerId ? String(event.offerId) : '(unknown)'
		njsTradeLog('tradeComplete: offerId=' + id)
		if (id.indexOf('test/') >= 0) {
			event.player.getInventory().placeItemBackInInventory(Item.of('minecraft:apple'))
			event.player.sendSystemMessage(Text.of('NitoriJS 测试：成交奖励 +1 苹果'))
		}
	})
}
