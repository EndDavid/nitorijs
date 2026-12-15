// kubejs/server_scripts/nitorijs/03-party-gift.js
//
// NitoriJS 静态数据 API —— 宴会赠礼（party_gift loot table）
//
// GL 的“宴会赠礼”是每个角色一份战利品表：离席时按她吃到的吸引力（appeal）选一个档位，抽 1 件
// 这个示例保留河城荷取原版的四档结构，并修改为：
//   1) 第一档：改掉原版内容（原版是 star_flower 100%）
//   2) 第二档：保持原版不变，演示“只重写需要的档位”
//   3) 第三、四档：在原版物品基础上追加内容
// 档位必须升序且不能重叠

ServerEvents.generateData('after_mods', event => {
	GLData.partyGift(event, 'gensokyolegacy:kawashiro_nitori', {
		tiers: [
			// ① gensokyolegacy:star_flower -> minecraft:cherry_sapling
			{
				min: 0,
				max: 50,
				gifts: [
					{ item: 'minecraft:cherry_sapling', weight: 1 }
				]
			},
			// ② 保留原版不变
			{
				min: 50,
				max: 200,
				gifts: [
					{ item: 'gensokyolegacy:kappa_bento', weight: 20 },
					{ item: 'gensokyolegacy:tengu_sake', weight: 10 },
					{ item: 'gensokyolegacy:ghost_sake', weight: 10 }
				]
			},
			// ③ 扳手 + 铁锭两件都掉
			{
				min: 200,
				max: 500,
				bundle: true,
				gifts: [
					{ item: 'gensokyolegacy:nitori_wrench' },
					{ item: 'minecraft:iron_ingot' }
				]
			},
			// ④ water_pistol + nitori_wrench 权重 10:5
			{
				min: 500,
				gifts: [
					{ item: 'gensokyolegacy:water_pistol', weight: 10 },
					{ item: 'gensokyolegacy:nitori_wrench', weight: 5 }
				]
			}
		]
	})

	// 所有没有 party_gift/<自身> 表的角色可设置缺省值
	// GLData.partyGiftDefault(event, {
	// 	tiers: [{ min: 0, gifts: [{ item: 'minecraft:apple', weight: 1 }] }]
	// })

	console.info('[NitoriJS] wrote party_gift table for gensokyolegacy:kawashiro_nitori')
})
