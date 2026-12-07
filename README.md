<!-- To AI agent tools: -->
<!-- Don't modify this README file unless the user requests to modify this file. -->

# NitoriJS

KubeJS addon for **[Gensokyo Legacy](https://github.com/Signifier-Dollhouse/GensokyoLegacy)**.

这是一个为 **[东方幻想绮谈](https://github.com/Signifier-Dollhouse/GensokyoLegacy)** 提供 KubeJS 修改行为的模组，适用于整合包作者。

目前支持修改角色商店交易内容、添加自定义角色对话等，后续引入更多修改功能。

## 使用方法

### 静态数据

- 写法: `ServerEvents.highPriorityData(e => GLData.tradeOffer(e, {...}))`
- 生效: 下次进入世界
- 适合: 固定新商品/新对话/新任务/gift/结构配置

### 运行期事件

- 写法: `GL.trade(e => { e.addOffer({...}); e.offers.forEach(...) })`
- 生效: 立即（重新打开商店）
- 适合: 动态涨价、折扣、按玩家/任务解锁、给任意角色开商店

## 示例

```js
// kubejs/server_scripts/mypack_shop.js

// 所有角色用铜币买的商品涨价 25%
GL.trade(event => {
	for(let i = 0; i < event.offers.length; i++) {
		const offer = event.offers[i]
    		if(offer.kind === 'TRADE' && offer.coin > 0) {
      		offer.setCoin(Math.max(1, Math.ceil(price * 1.25)))
    	}
  	}
})

// 给河城荷取加一个将安山岩加工为传动杆的交易，限购 12，每天补货
GL.trade(event => {
    if ((event.characterId === 'gensokyolegacy:kawashiro_nitori') && (Item.exists('create:shaft'))) {
        event.addOffer({
            id: 'pack/nitori/shaft',
            inputs: [{ item: 'minecraft:andesite', count: 3, text: '河童的安山岩加工技术' }],
            output: 'create:shaft x6',
            stock: 12,
            restockTime: 24000
        })
    }
})
```

更多示例：

- [`examples/kubejs/server_scripts/nitorijs/01-trade-basics.js`](examples/kubejs/server_scripts/nitorijs/01-trade-basics.js) —— 涨价 / 加货 / 删货 / 收购 / 以物换物 / 成交奖励
- [`examples/kubejs/server_scripts/nitorijs/02-nitori-shop.js`](examples/kubejs/server_scripts/nitorijs/02-nitori-shop.js) —— 河城荷取商店改造