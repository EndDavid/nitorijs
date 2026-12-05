// ============================================================================
// NitoriJS 功能自测 · 第 0 项：加载自检（无需操作）
// 进游戏后看日志 logs/latest.log，搜索 [NITORIJS-TEST]
// 期望看到本文件 4 行输出；GL / GLData 都不是 undefined。
// ============================================================================
console.info('[NITORIJS-TEST][wiring] scripts loaded')
console.info('[NITORIJS-TEST][wiring] GL = ' + (typeof GL))
console.info('[NITORIJS-TEST][wiring] GL.trade = ' + (typeof GL.trade) + ', GL.tradeComplete = ' + (typeof GL.tradeComplete))
console.info('[NITORIJS-TEST][wiring] GLData = ' + (typeof GLData))
