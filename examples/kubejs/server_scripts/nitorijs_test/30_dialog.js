// ============================================================================
// NitoriJS 功能自测 · 第 3 项：对话（A 路线）GLData.dialog / dialogStarter / defaultDialog
// 验证：找「河城荷取」对话（右键她），话题列表应出现一条「NitoriJS 测试对话」。
//   点它 → 出现两句话的选择：
//     A.「给我一颗钻石」→ 立刻获得 1 钻石，然后她说谢谢，可结束
//     B.「再见」→ 直接结束
//   同时「交易」选项的文字应变成「NitoriJS 测试商店」。
// 注意：dialog/dialog_starter 是 registry，需重进世界生效；default_dialog 是 data map，
//       /reload 就能刷新（但为省事建议一起重进世界）。
// 关闭：ENABLED 改 false 并重进世界。
// ============================================================================
var NJS_TEST_DIALOG = true

if (NJS_TEST_DIALOG) {
	ServerEvents.highPriorityData(event => {
		// 1) 注册一个可被 id 引用的对话树
		GLData.dialog(event, 'nitorijs:test/nitori_chat_dialog', {
			text: 'nitorijs.test.dialog.root',
			animations: [],
			options: [
				{
					type: 'gensokyolegacy:simple',
					text: 'nitorijs.test.dialog.give',
					conditions: [],
					actions: [{ type: 'gensokyolegacy:give_item', item: 'minecraft:diamond', count: 1 }],
					next: {
						text: 'nitorijs.test.dialog.thanks',
						animations: [],
						options: [
							{ type: 'gensokyolegacy:simple', text: 'nitorijs.test.dialog.bye', conditions: [], actions: [] }
						]
					}
				},
				{ type: 'gensokyolegacy:simple', text: 'nitorijs.test.dialog.bye', conditions: [], actions: [] }
			]
		})

		// 2) 注册一个新话题（weight 100 保证被选中；conditions 空 = 永远可选）
		GLData.dialogStarter(event, 'nitorijs:test/nitori_chat', {
			character: 'gensokyolegacy:kawashiro_nitori',
			conditions: [],
			text: 'nitorijs.test.dialog.label',
			dialog: 'nitorijs:test/nitori_chat_dialog',
			weight: 100
		})

		// 3) 改话题表标签：交易选项文字 -> 自定义 lang key
		GLData.defaultDialog(event, 'gensokyolegacy:kawashiro_nitori', {
			greeting: 'gensokyolegacy/nitori/chat/greeting',
			visitGreeting: 'gensokyolegacy/nitori/chat/visit_greeting',
			partyGreeting: 'gensokyolegacy/nitori/chat/party_greeting',
			trade: 'nitorijs.test.trade_label'
		})

		console.info('[NITORIJS-TEST][dialog] wrote dialog + starter + default_dialog override')
	})
}
