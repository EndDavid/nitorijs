// ============================================================================
// NitoriJS 功能自测 · 第 5 项：赠礼（A 路线）GLData.giftData / giftPreference / giftDialog
// 验证（找河城荷取，手持物品右键她）：
//   1. 手持「曲奇 minecraft:cookie」右键 → 她收下并说「喜欢」的自定义台词（消耗 1 曲奇）
//   2. 手持「毒土豆 minecraft:poisonous_potato」右键 → 她拒绝并说「讨厌」的自定义台词（不消耗）
// 说明：gift_data 让这两件物品成为可赠礼物品；gift_preference 让荷取喜欢 FOOD 类别
//       （曲奇 factor 2.0 > 中立 1.0 → like），并单独把毒土豆的 factor 设成 0 → 拒绝。
//       gift_dialog 把她的三种反应指向我们注册的自定义对话。
// 生效：data map 在 /reload 就会刷新；为省事建议重进世界（顺便测其它项）。
// 注意：本项会整体覆盖荷取原有的 gift_dialog / gift_preference，关闭后恢复原版。
// 关闭：ENABLED 改 false，然后 /reload 或重进世界。
// ============================================================================
var NJS_TEST_GIFT = true

if (NJS_TEST_GIFT) {
	ServerEvents.highPriorityData(event => {
		// 1) 三个反应对话（可被 gift_dialog 按 id 引用）
		GLData.dialog(event, 'nitorijs:test/gift_like', {
			text: 'nitorijs.test.gift.like',
			animations: [],
			options: [{ type: 'gensokyolegacy:simple', text: 'nitorijs.test.gift.bye', conditions: [], actions: [] }]
		})
		GLData.dialog(event, 'nitorijs:test/gift_neutral', {
			text: 'nitorijs.test.gift.neutral',
			animations: [],
			options: [{ type: 'gensokyolegacy:simple', text: 'nitorijs.test.gift.bye', conditions: [], actions: [] }]
		})
		GLData.dialog(event, 'nitorijs:test/gift_dislike', {
			text: 'nitorijs.test.gift.dislike',
			animations: [],
			options: [{ type: 'gensokyolegacy:simple', text: 'nitorijs.test.gift.bye', conditions: [], actions: [] }]
		})

		// 2) 让两件物品成为可赠礼物品（type 必须是 TOY/FOOD/DRINK/ALCOHOL/BOOK/MAGIC/COLLECTION/TOOL/FROG）
		GLData.giftData(event, 'minecraft:cookie', { type: 'FOOD', favor: 5, cooldown: 1000 })
		GLData.giftData(event, 'minecraft:poisonous_potato', { type: 'FOOD', favor: 1, cooldown: 1000 })

		// 3) 荷取的喜好：FOOD 2.0（喜欢），毒土豆单独 0.0（拒绝）
		GLData.giftPreference(event, 'gensokyolegacy:kawashiro_nitori', {
			preference: { FOOD: 2.0 },
			override: { 'minecraft:poisonous_potato': 0.0 }
		})

		// 4) 三种反应指向自定义对话；threshold 0 = 不触发「回礼」流程
		GLData.giftDialog(event, 'gensokyolegacy:kawashiro_nitori', {
			like: 'nitorijs:test/gift_like',
			neutral: 'nitorijs:test/gift_neutral',
			dislike: 'nitorijs:test/gift_dislike',
			threshold: 0
		})

		console.info('[NITORIJS-TEST][gift] wrote gift_data x2 + gift_preference + gift_dialog + 3 reaction dialogs')
	})
}
