# NitoriJS 1.21.1 脚本示例

把 `server_scripts/` 整个目录复制到实例的 `kubejs/server_scripts/` 下即可。三个文件互相独立，
可以只放其中一个。

| 文件 | 内容 | 生效方式 |
| --- | --- | --- |
| `nitorijs/01-trade-basics.js` | 运行期交易 API 基础：全局涨价、按角色加货/删货、BUYING、PROCESSING、conditions、`GL.tradeComplete` | 脚本加载即注册，重载后下次打开交易界面生效 |
| `nitorijs/02-nitori-shop.js` | 主题示例：重写荷取的商店（等级定价、标签收购、条件上架） | 同上 |
| `nitorijs/03-static-data.js` | 静态数据 API：`GLData.tradeOffer` / `dialog` / `dialogStarter` / data map | registry 类进世界生效；data map `/reload` 生效 |

## 1.20.1 → 1.21.1 的唯一脚本差异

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

`GL.trade` / `GL.tradeComplete` 的脚本写法**完全不变**。

## 常见坑

- 静态交易/对话/任务（datapack registry）**只在进入世界时读一次**，改了脚本要退出世界重进；
  `/reload` 不够。（data map 类则 `/reload` 就刷新。）
- 报价的 `inputs` 里不要再写 1.20.1 的 `{items: [...]}`；用 `{item: 'id', count: n}` 或
  `{tag: '#tag', count: n}`，或简写字符串 `'16x minecraft:coal'` / `'#forge:ingots/iron'`。
- `offer.coin` / `offer.stock` 这类 JavaBean setter 仍然可用；属性赋值不生效时用显式 setter。
