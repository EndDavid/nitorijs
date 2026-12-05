// ============================================================================
// NitoriJS 功能自测 · 第 4 项：任务（A 路线）GLData.quest
// 验证流程（找河城荷取对话）：
//   1. 话题列表出现「NitoriJS 测试任务：苹果采购」
//   2. 点它 → 她说需要 2 个苹果 → 选「接受」→ 任务开始（屏幕会有任务提示）
//   3. 聊天栏执行：/give @s minecraft:apple 2
//   4. 再和她对话 → 出现完成话题 → 点进去选「交给她」
//   5. 期望：苹果 -2、获得 20 经验、好感 +5、并随机得到一个礼物掉落
// 注意：quest 是 registry，需重进世界生效；改了要退出世界再进。
// 关闭：ENABLED 改 false 并重进世界。
// ============================================================================
var NJS_TEST_QUEST = true

if (NJS_TEST_QUEST) {
	ServerEvents.highPriorityData(event => {
		GLData.quest(event, 'nitorijs:test/nitori_apples', {
			character: 'gensokyolegacy:kawashiro_nitori',
			conditions: [],
			title: 'nitorijs.test.quest.title',
			description: 'nitorijs.test.quest.desc',
			requirements: {
				apples: {
					type: 'gensokyolegacy:submit_item',
					ingredients: [{ item: 'minecraft:apple', count: 2 }]
				}
			},
			rewards: [
				{ type: 'gensokyolegacy:exp', point: 20 },
				{ type: 'gensokyolegacy:reputation', reputation: 5, soft_cap: 300, cap_increase: 5, max_cap: 500 },
				{ type: 'gensokyolegacy:loot_table', table: 'gensokyolegacy:gift_return/kawashiro_nitori' }
			],
			initialDialog: {
				type: 'gensokyolegacy:simple',
				text: 'nitorijs.test.quest.initial',
				conditions: [],
				actions: [],
				next: {
					text: 'nitorijs.test.quest.initial.npc',
					animations: [],
					options: [
						{
							type: 'gensokyolegacy:simple',
							text: 'nitorijs.test.quest.accept',
							conditions: [],
							actions: [{ type: 'gensokyolegacy:start_quest' }]
						},
						{
							type: 'gensokyolegacy:simple',
							text: 'nitorijs.test.quest.decline',
							conditions: [],
							actions: []
						}
					]
				}
			},
			followUpDialog: {
				type: 'gensokyolegacy:simple',
				text: 'nitorijs.test.quest.follow',
				conditions: [],
				actions: [],
				next: {
					text: 'nitorijs.test.quest.follow.npc',
					animations: [],
					options: [
						{ type: 'gensokyolegacy:simple', text: 'nitorijs.test.quest.bye', conditions: [], actions: [] }
					]
				}
			},
			completionDialog: {
				type: 'gensokyolegacy:simple',
				text: 'nitorijs.test.quest.complete',
				conditions: [],
				actions: [],
				next: {
					text: 'nitorijs.test.quest.complete.npc',
					animations: [],
					options: [
						{
							type: 'gensokyolegacy:simple',
							text: 'nitorijs.test.quest.handover',
							conditions: [],
							actions: [{ type: 'gensokyolegacy:complete_quest' }]
						}
					]
				}
			}
		})
		console.info('[NITORIJS-TEST][quest] wrote quest nitorijs:test/nitori_apples')
	})
}
