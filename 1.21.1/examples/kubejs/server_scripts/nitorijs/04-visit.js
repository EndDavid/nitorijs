// kubejs/server_scripts/nitorijs/04-visit.js
//
// NitoriJS 运行期拜访事件 —— 调整“某角色今天会不会出现在某结构”的概率
//
// 例子：河城荷取原本在雾雨邸的拜访概率是 0.3；这里提高到 0.85，并把停留时间改成 3~5 分钟

GL.visit(event => {
	if (event.structureId !== 'gensokyolegacy:marisa_house') return
	if (event.guestId !== 'gensokyolegacy:kawashiro_nitori') return

	event.setChance(0.85)
	event.setStay(3600, 6000) // 20 ticks = 1 秒
})

// 完全禁止某组合今天的拜访：
// GL.visit(event => {
// 	if (event.structureId === 'gensokyolegacy:marisa_house' &&
// 		event.guestId === 'gensokyolegacy:kawashiro_nitori') {
// 		event.cancelVisit()
// 	}
// })
