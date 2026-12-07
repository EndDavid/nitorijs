// ============================================================================
// NitoriJS 功能自测 · 第 6 项（可选默认关闭）：货架定价 / 捐赠箱 data map
// 这两项需要特定场景，默认关闭；想测就把 ENABLED 改成 true，然后重进世界（registry/data map 都刷新）。
//
// A) 货架 morichika_offer：给煤矿设置 1-3 铜币、8-16 库存。
//    测试：找森近霖之助，等他把货架补上煤（或在他的商店结构里看货架），价格应落在 1-3。
//    注意：货架是玩家/森近上架的容器；没有货架场景时无法验证。
//
// B) 捐赠箱 donation_box：覆盖「博丽赛钱箱」的效果为速度 II。
//    测试：/give @s gensokyolegacy:donation_box → 放在博丽神社结构内 → 手持铜币右键投币
//    每 8 铜币触发一次效果；期望获得速度 II（而不是原版随机效果）。
//    注意：金币箱子必须确实位于 gensokyolegacy:hakurei_shrine (博丽神社) 结构内才生效。
// ============================================================================
var NJS_TEST_OPTIONAL_DATAMAPS = false

if (NJS_TEST_OPTIONAL_DATAMAPS) {
	ServerEvents.highPriorityData(event => {
		GLData.morichikaOffer(event, 'minecraft:coal', {
			minPrice: 1, maxPrice: 3, minStock: 8, maxStock: 16
		})
		GLData.donationBox(event, 'gensokyolegacy:donation_box', {
			structure: 'gensokyolegacy:hakurei_shrine',
			effects: [{ effect: 'minecraft:speed', level: 2, weight: 1 }]
		})
		console.info('[NITORIJS-TEST][optional] wrote morichika_offer + donation_box data maps')
	})
}
