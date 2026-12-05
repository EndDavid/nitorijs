// ============================================================================
// NitoriJS 功能自测 · 文案（en_us + zh_cn）
// 这些 key 被 server_scripts/nitorijs_test/*.js 里的对话/任务/赠礼引用。
// 如果界面显示的是 key 本身（如 nitorijs.test.dialog.root），说明本文件没加载。
// ============================================================================

ClientEvents.lang('en_us', event => {
	event.add('nitorijs.test.trade_label', 'NitoriJS Test Shop')
	event.add('nitorijs.test.dialog.label', 'NitoriJS test chat')
	event.add('nitorijs.test.dialog.root', 'Hi! This is a dialog written by the NitoriJS KubeJS test script. What do you need?')
	event.add('nitorijs.test.dialog.give', '[Test] Give me a diamond')
	event.add('nitorijs.test.dialog.thanks', 'Thanks! Here is a diamond for you. (test action)')
	event.add('nitorijs.test.dialog.bye', 'Bye')

	event.add('nitorijs.test.quest.title', 'Test Quest: Apple Purchase')
	event.add('nitorijs.test.quest.desc', 'Bring Kawashiro Nitori 2 apples to test the quest pipeline.')
	event.add('nitorijs.test.quest.initial', 'Test Quest: Apple Purchase')
	event.add('nitorijs.test.quest.initial.npc', 'I need 2 apples for my next experiment. Could you bring me 2 apples?')
	event.add('nitorijs.test.quest.accept', 'Accept')
	event.add('nitorijs.test.quest.decline', 'Not now')
	event.add('nitorijs.test.quest.follow', 'Test Quest: Apple Purchase (in progress)')
	event.add('nitorijs.test.quest.follow.npc', 'You still need 2 apples. Come back when you have them.')
	event.add('nitorijs.test.quest.bye', 'Bye')
	event.add('nitorijs.test.quest.complete', 'Test Quest: Apple Purchase (hand over)')
	event.add('nitorijs.test.quest.complete.npc', 'Great, you have the apples! Hand them over?')
	event.add('nitorijs.test.quest.handover', '[Hand over 2 apples]')

	event.add('nitorijs.test.gift.like', 'A cookie! I like this kind of gift. (test like reaction)')
	event.add('nitorijs.test.gift.neutral', 'Oh, a gift. Thank you. (test neutral reaction)')
	event.add('nitorijs.test.gift.dislike', 'Sorry, I do not want this. (test dislike reaction)')
	event.add('nitorijs.test.gift.bye', 'Bye')
})

ClientEvents.lang('zh_cn', event => {
	event.add('nitorijs.test.trade_label', 'NitoriJS 测试商店')
	event.add('nitorijs.test.dialog.label', 'NitoriJS 测试对话')
	event.add('nitorijs.test.dialog.root', '你好！这是 NitoriJS 测试脚本写出来的对话。你需要什么？')
	event.add('nitorijs.test.dialog.give', '[测试] 给我一颗钻石')
	event.add('nitorijs.test.dialog.thanks', '谢谢！这颗钻石给你。（测试动作）')
	event.add('nitorijs.test.dialog.bye', '再见')

	event.add('nitorijs.test.quest.title', '测试任务：采购苹果')
	event.add('nitorijs.test.quest.desc', '给河城荷取带 2 个苹果，用来测试任务系统。')
	event.add('nitorijs.test.quest.initial', '测试任务：采购苹果')
	event.add('nitorijs.test.quest.initial.npc', '我下次实验需要 2 个苹果，你能帮我带 2 个来吗？')
	event.add('nitorijs.test.quest.accept', '接受')
	event.add('nitorijs.test.quest.decline', '下次吧')
	event.add('nitorijs.test.quest.follow', '测试任务：采购苹果（进行中）')
	event.add('nitorijs.test.quest.follow.npc', '你还差 2 个苹果，拿到了再来找我。')
	event.add('nitorijs.test.quest.bye', '再见')
	event.add('nitorijs.test.quest.complete', '测试任务：采购苹果（交付）')
	event.add('nitorijs.test.quest.complete.npc', '很好，苹果带来了！要交给我吗？')
	event.add('nitorijs.test.quest.handover', '[交出 2 个苹果]')

	event.add('nitorijs.test.gift.like', '曲奇！我喜欢这种礼物。（测试：喜欢）')
	event.add('nitorijs.test.gift.neutral', '哦，礼物啊，谢谢。（测试：中立）')
	event.add('nitorijs.test.gift.dislike', '抱歉，这个我不要。（测试：讨厌）')
	event.add('nitorijs.test.gift.bye', '再见')
})
