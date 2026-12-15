# NitoriJS 1.21.1 脚本示例

把 `server_scripts/` 整个目录复制到实例的 `kubejs/server_scripts/` 下即可。各文件互相独立，
可以只放其中一个。

| 文件 | 内容 | 生效方式 |
| --- | --- | --- |
| `nitorijs/01-trade-basics.js` | 运行期交易 API 基础：全局涨价、按角色加货/删货、BUYING、PROCESSING、conditions、`GL.tradeComplete` | 脚本加载即注册，重载后下次打开交易界面生效 |
| `nitorijs/02-nitori-shop.js` | 主题示例：重写荷取的商店（等级定价、标签收购、条件上架，0.4.0 起含「河童合金技术」铜锭+锌锭→黄铜锭） | 同上 |
| `nitorijs/03-party-gift.js` | 静态数据 API：`GLData.partyGift`（`party_gift` loot table；普通档抽 1 件、`bundle: true` 整包全掉） | `/reload` 生效（loot table 是 reload listener） |
| `nitorijs/04-visit.js` | 运行期 `GL.visit` 拜访事件：`setChance` / `setStay` / `cancelVisit` | 脚本加载即注册，下一次 GL 计算拜访时生效 |
| `nitorijs/05-static-data.js` | 1.21.1 专属示例：`GLData.tradeOffer` / `dialog` / `dialogStarter` / data map（演示 `ServerEvents.generateData`） | registry 类进世界生效；data map `/reload` 生效 |

`01`、`02`、`03`、`04` 与 Forge 1.20.1 根目录示例一一对应（名称相同）；`05-static-data.js` 是
1.21.1 独有的静态数据入口示例（1.20.1 用 `ServerEvents.highPriorityData`，1.21.1 用
`ServerEvents.generateData('after_mods', ...)`）。

## 1.20.1 和 1.21.1 的脚本差异

1. **静态数据入口**（`ServerEvents.highPriorityData` → `ServerEvents.generateData`）：

```js
// 1.20.1
ServerEvents.highPriorityData(event => {
    GLData.tradeOffer(event, { ... })
})

// 1.21.1
ServerEvents.generateData('after_mods', event => {
    GLData.tradeOffer(event, { ... })
})
```

2. **物品 tag 命名空间**：`#forge:...` → `#c:...`（见下方「常见坑」）。
3. **`party_gift` loot table 目录是单数** `loot_table`（1.20.1 是 `loot_tables`）——用
   `GLData.partyGift` 时无需关心，它会写到 `data/<实体命名空间>/loot_table/party_gift/<实体>.json`。

其他（`GL.trade` / `GL.tradeComplete` / `GL.visit` 的写法、`outputs` 多产出、`partyGift` 的 spec）
与 1.20.1 相同。

## 常见坑

- 静态交易/对话/任务（datapack registry）**只在进入世界时读一次**，改了脚本要退出世界重进；
  `/reload` 不够。（data map / loot table 类则 `/reload` 就刷新。）
- 报价的 `inputs` 里不要再写 1.20.1 的 `{items: [...]}`；用 `{item: 'id', count: n}` 或
  `{tag: '#tag', count: n}`，或简写字符串 `'16x minecraft:coal'` / `'#c:ingots/iron'`。
- **tag 命名空间变了**：1.20.1 Forge 的 `#forge:...` 在 1.21.1 不存在（NeoForge 公共 tag 用
  `#c:...`，例：`#c:ingots/iron`、`#c:gems/emerald`、`#c:ingots/zinc`；`#minecraft:wool` 仍然有效）。
  写错时会看到 NeoForge 的占位提示 `Empty Tag: forge:ingots/iron`，NitoriJS 会在日志里 WARN 并
  拒绝把该报价上架（避免出现永远换不了的条目）。
- 静态报价（`GLData.tradeOffer`）仍只有**单个** `result`；多产出请用运行期 `GL.trade` 的
  `outputs: [...]`（TRADE/BUYING 才支持，PROCESSING 只保留第一条并 WARN）。
