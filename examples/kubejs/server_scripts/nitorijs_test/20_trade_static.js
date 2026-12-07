// ============================================================================
// NitoriJS 功能自测 · 第 2 项：静态交易数据（A 路线）GLData.tradeOffer
// 验证：脚本写入 datapack registry；**datapack registry 只在进入世界时加载**，
//       所以改了本文件要退出世界再进（或重启游戏），/reload 不够。
// 期望：
//   - 河城荷取的交易界面多出「静态测试青金石」：10 铜币买 1 青金石，限购 2，日补货
//   - 森近霖之助的交易界面多出「静态测试铁锭」：12 铜币买 4 铁锭
// 关闭：把 ENABLED 改成 false 并重进世界。
// ============================================================================
var NJS_TEST_TRADE_STATIC = true

if (NJS_TEST_TRADE_STATIC) {
	ServerEvents.highPriorityData(event => {
		GLData.tradeOffer(event, {
			id: 'nitorijs:test/static_hecatia_lapis_lazuli',
			character: 'gensokyolegacy:kawashiro_nitori',
			output: 'minecraft:lapis_lazuli',
			coin: 10,
			stock: 2,
			restockTime: 24000
		})
		GLData.tradeOffer(event, {
			id: 'nitorijs:test/static_iron',
			character: 'gensokyolegacy:morichika_rinnosuke',
			output: '4x minecraft:iron_ingot',
			coin: 12,
			stock: 4,
			restockTime: 24000
		})
		console.info('[NITORIJS-TEST][trade-static] wrote 2 static trade offers (data/nitorijs/gensokyolegacy/trade/...)')
	})
}
