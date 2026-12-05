// NitoriJS in-game self test v2: static data route + dynamic event + conditions + price change
console.info('[NITORIJS-SELFTEST] server scripts loaded')

let stage = 0

ServerEvents.highPriorityData(event => {
  GLData.tradeOffer(event, {
    id: 'nitorijs:selftest/static_apple',
    character: 'gensokyolegacy:kawashiro_nitori',
    output: 'minecraft:apple',
    coin: 2,
    stock: 1,
    restockTime: 24000
  })
  console.info('[NITORIJS-SELFTEST] highPriorityData: static trade written')
})

GL.trade(event => {
  if (event.characterId !== 'gensokyolegacy:kawashiro_nitori') return
  let firstTrade = null
  for (let i = 0; i < event.offers.length; i++) {
    if (event.offers[i].kind === 'TRADE') { firstTrade = event.offers[i]; break }
  }
  console.info('[NITORIJS-SELFTEST] GL.trade offers=' + event.offers.length +
    ' firstTrade=' + (firstTrade ? firstTrade.id + '@' + firstTrade.coin : 'none'))
  if (firstTrade) {
    const before = firstTrade.coin
    firstTrade.coin = before + 7
    console.info('[NITORIJS-SELFTEST] price change ' + firstTrade.id + ' ' + before + ' -> ' + firstTrade.coin)
  }
  event.addOffer({ id: 'selftest/diamond', output: 'minecraft:diamond', coin: 1, stock: 2, restockTime: 24000 })
  event.addOffer({ id: 'selftest/gated_fail', output: 'minecraft:emerald', coin: 1, stock: 1,
    conditions: [{ type: 'gensokyolegacy:self_reputation', reputation: 100000 }] })
  event.addOffer({ id: 'selftest/gated_pass', output: 'minecraft:emerald', coin: 1, stock: 1,
    conditions: [{ type: 'gensokyolegacy:daily_chance', salt: 'selftest', chance: 1.0 }] })
})

GL.tradeComplete(event => console.info('[NITORIJS-SELFTEST] tradeComplete offerId=' + event.offerId))

PlayerEvents.tick(event => {
  if (stage !== 0) return
  const player = event.player
  if (!player || player.getGameProfile().getName() !== 'DevTest') return
  stage = 1
  player.server.runCommandSilent('/nitorijs selftest DevTest gensokyolegacy:kawashiro_nitori')
})

ServerEvents.loaded(event => console.info('[NITORIJS-SELFTEST] ServerEvents.loaded'))
