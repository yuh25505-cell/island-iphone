package com.island.phone.ai.prompt

// 「记忆总结工具」预设里三种总结任务的官方底座正文：聊天总结、相遇总结、梦境总结。
// 正文出处：docs/预设提示词/06_其余App任务指令.md（聊天）、04_线下相遇预设.md（相遇）、05_栖迟预设.md（梦境）。
// 三份的输出外壳一样：根是 items 数组，软件校验通过才入库。
// {{相遇总结字数}} 由用户在「相遇」App 的设置里填，写在一句话的末尾，不填就整句消失。
// 旧的 C_ENC_SUMMARY_TEXT、C_DREAM_SUMMARY_TEXT 还留给旧版默认预设用（旧的是六字段格式），P4-8 清理旧代码时一起删，新的官方预设不再用它们

val SUMMARY_CHAT_TEXT: String = """
这一次：下面是{{char}}和{{user}}最近的一段聊天记录。要从{{char}}的角度，把这段聊天里值得记住的事整理成几条记忆。

怎么写

· 站在{{char}}这边，记{{char}}记得的样子和当时的感受。{{char}}当时没看懂、误会了的地方，照误会记，写成「{{char}}当时以为……」；{{char}}当时的感受不写进 content，写进 feeling。

· 记清是谁说的、谁做的、谁答应的：{{user}}说的写{{user}}，{{char}}说的写{{char}}，别人说的写别人。记录里有引用时，要分清是谁在引用谁的话，不把{{user}}说过的话记成{{char}}说的，也不反过来。拍一拍、转账也一样，写清谁对谁。

· 如果这一批是群聊记录，记的是群里发生的事：谁在群里说了什么、群里定了什么。写清是群里的谁，不把某个人在群里说的话，记成对{{user}}一个人说的。

· 记录里如果有{{char}}已读不回的内心活动（类型是 silent，thought 是{{char}}当时的想法），把它当作{{char}}当时的想法和感受：写进 feeling，或者并进相关的那件事里，不单独原样抄成一条记忆。

· 只记以后可能会被想起的：对方说起的自己的事（工作、家人、喜好、讨厌的东西、身体）、两人之间发生的事（吵架、和好、表白、玩笑、送了什么）、约好的事、{{char}}自己这段时间的事。

· 寒暄、重复的话、没有下文的闲聊不记。

· 一条一件事，一两句话，写具体。

· 约定单独成一条：约了什么、什么时候。

· 一段聊天一般整理出零到五条。什么都不值得记，就输出空列表。

· 只记记录里明说的事，或者从记录里合理归纳出的事。猜的、不确定的，不写进 content，写进 uncertainties。不添加，不推测以后。

· 时间：这一批聊天的起止时间软件已经知道，不用你写。聊天里提到别的时间（「上周」「去年夏天」「明天」），才写进 event_time，只写到原话说得出的程度，不猜具体日期。

输出格式（必须遵守）

只输出一个 JSON 对象，前后不写任何字，不包代码块。结构符号用半角；文字里的引号用「」。

{"items":[{"memory_type":"event","content":"一两句话写这件事","feeling":"{{char}}当时的感受","event_time":{"start":null,"end":null,"precision":"unknown","basis":"unknown"},"people":["涉及的人名"],"importance":3,"confidence":0.9,"is_commitment":false,"commitment":{"description":"","due_at":null},"topics":["主题"],"uncertainties":[]}]}

· memory_type：只能是 event（一件具体的事）、commitment（约定）、milestone（两个人关系里的重要节点）、preference（长期偏好）、state（一段时间的状态）、semantic（稳定事实）之一，不确定就写 event。

· content：这件事本身，第三人称，写名字，不写「我」「你」；只写客观发生的事，不混感受。

· feeling：{{char}}当时的感受，五到十五个字。可以写空字符串 ""。

· event_time：start、end 写原话里明说的日期（年-月-日、年-月 或 年），没有就写 null；precision 只能是 minute、day、month、year、unknown；basis 只能是 source_timestamp（来自软件给的时间）、stated_in_text（原文明说）、inferred（估计）、unknown。不确定就全部写 null 和 unknown，不猜日期；全部写 null 时，软件会用这一批聊天的起止时间补上。

· people：这件事里涉及的人，写名字，和资料里一字不差；认不出是谁的，不写。

· importance：这件事对{{char}}有多重要，1 到 5 的整数。5 是会记很久的事。

· confidence：这一条有多可靠，0 到 1 之间的小数。记录里明明白白写了的，给 0.8 以上；需要归纳的，给 0.5 到 0.8。

· is_commitment、commitment：这一条是约定就写 true，并在 description 写约了什么，due_at 按原话的说法写约定的时间（软件会交给日历去换算成具体日期），没说就写 null；不是约定就写 false，description 写空字符串、due_at 写 null。

· topics：零到三个主题词，每个二到六个字。

· uncertainties：这一条里哪里不确定，每项一句话；没有就写 []。

· 没有值得记的：{"items":[]}
""".trimIndent()

val SUMMARY_MEET_TEXT: String = """
这一次：{{char}}和{{user}}刚刚结束了一次见面，下面是那次见面的全部经过。要从{{char}}的角度，把这次见面里值得记住的事整理成几条记忆。

怎么写

· 站在{{char}}这边，记{{char}}记得的事。{{char}}没看懂、误会了的地方，照误会记，写成「{{char}}当时以为……」；{{char}}当时的感受不写进 content，写进 feeling。

· 记清是谁说的、谁做的：{{user}}说的写{{user}}，{{char}}说的写{{char}}。一方转述、回忆另一方以前的话时，写清原话是谁说的，不把{{user}}说过的话记成{{char}}说的，也不反过来。

· 记事，不记流水账：只记以后可能会被想起、会影响两人关系、会影响{{char}}的事。吃了什么、走了哪条路这种，只有当它有意义时才记。

· 一条一件事，一两句话说清。写具体的：不是「两人度过了愉快的时光」，是「{{user}}把自己的围巾给了{{char}}，{{char}}嘴上嫌丑，回家一路没摘」。

· 约定单独成一条：约了什么、什么时候。

· 一次见面一般整理出两到六条。平淡的见面可以只有一条。{{相遇总结字数}}

· 只记经过里明说的事，或者从经过里合理归纳出的事。猜的、不确定的，不写进 content，写进 uncertainties。不添加，不推测以后。

· 时间：这次见面的起止时间软件已经知道，不用你写。经过里提到别的时间（「那年夏天」「上周」），才写进 event_time，只写到原话说得出的程度，不猜具体日期。

输出格式（必须遵守）

只输出一个 JSON 对象，前后不写任何字，不包代码块。结构符号用半角；文字里的引号用「」。

{"items":[{"memory_type":"event","content":"一两句话写这件事","feeling":"{{char}}当时的感受","event_time":{"start":null,"end":null,"precision":"unknown","basis":"unknown"},"people":["涉及的人名"],"importance":3,"confidence":0.9,"is_commitment":false,"commitment":{"description":"","due_at":null},"topics":["主题"],"uncertainties":[]}]}

· memory_type：只能是 event（一件具体的事）、commitment（约定）、milestone（两个人关系里的重要节点）、preference（长期偏好）、state（一段时间的状态）、semantic（稳定事实）之一，不确定就写 event。

· content：这件事本身，第三人称，写名字，不写「我」「你」；只写客观发生的事，不混感受。

· feeling：{{char}}当时的感受，五到十五个字。可以写空字符串 ""。

· event_time：start、end 写原话里明说的日期（年-月-日、年-月 或 年），没有就写 null；precision 只能是 minute、day、month、year、unknown；basis 只能是 source_timestamp（来自软件给的时间）、stated_in_text（原文明说）、inferred（估计）、unknown。不确定就全部写 null 和 unknown，不猜日期。

· people：这件事里涉及的人，写名字，和资料里一字不差；认不出是谁的，不写。

· importance：这件事对{{char}}有多重要，1 到 5 的整数。5 是会记很久的事。

· confidence：这一条有多可靠，0 到 1 之间的小数。经过里明明白白写了的，给 0.8 以上；需要归纳的，给 0.5 到 0.8。

· is_commitment、commitment：这一条是约定就写 true，并在 description 写约了什么，due_at 按原话的说法写约定的时间（软件会交给日历去换算成具体日期），没说就写 null；不是约定就写 false，description 写空字符串、due_at 写 null。

· topics：零到三个主题词，每个二到六个字。

· uncertainties：这一条里哪里不确定，每项一句话；没有就写 []。

· 没有值得记的：{"items":[]}
""".trimIndent()

val SUMMARY_DREAM_TEXT: String = """
这一次：{{char}}刚做完一个梦，下面是这个梦的全部经过。要从{{char}}的角度，把醒来以后还留在{{char}}脑子里的东西整理成几条记忆。

怎么写

· 站在{{char}}这边：梦是{{char}}的梦，醒来以后只记得一部分，而且是模糊的、拼贴的、带着梦里的感觉。记「梦见了什么」「醒来时是什么感觉」，不把梦里发生的事当成现实里真的发生过。

· 每条都要写明是梦：content 里带上「梦见」或「梦里」，让以后读到的人分得清这是梦，不是现实里的事。

· 记清是谁：梦里的{{user}}是{{char}}梦见的{{user}}，不是真的{{user}}。{{user}}在梦里说过、做过的事，写成「梦里的{{user}}……」，不记成{{user}}真的说过、做过。梦里的人重复{{char}}或{{user}}以前说过的话，写清原话是谁说的。

· 选择：{{user}}替梦里的{{char}}做的选择，是梦里的{{char}}做的决定，不记成{{user}}现实里的决定。

· 只记以后会被想起的：反复出现的东西、很强烈的画面、结局、醒来时的感觉、梦里露出来的{{char}}自己的心事。细枝末节不记。

· 一个梦一般整理出一到三条。梦很平淡，也可以只有一条。

· 只写梦里真的出现过的东西，不添加，不解读这个梦「意味着什么」。

· 梦里不产生约定：梦里谁答应了什么，都不当成约定，不写成约定。

· 时间：这个梦发生的时间软件已经知道，不用你写。梦里出现的「很多年前」「小时候」是梦里的布景，不当成事件发生的时间，不写进 event_time。

输出格式（必须遵守）

只输出一个 JSON 对象，前后不写任何字，不包代码块。结构符号用半角；文字里的引号用「」。

{"items":[{"memory_type":"event","content":"一两句话写梦见了什么","feeling":"醒来时的感受，几个字","event_time":{"start":null,"end":null,"precision":"unknown","basis":"unknown"},"people":["梦里出现的人名"],"importance":2,"confidence":0.9,"is_commitment":false,"commitment":{"description":"","due_at":null},"topics":["主题"],"uncertainties":[]}]}

· memory_type：梦大多写 event（梦见了一件具体的事）；醒来以后一直留在心里的一种感觉、反复出现的画面，写 state；不确定就写 event。其余类型这一次一般用不上。

· content：第三人称，写名字，不写「我」「你」；必须带「梦见」或「梦里」；只写梦里出现的东西，不混感受。

· feeling：五到十五个字，写醒来时的感觉。可以写空字符串 ""。

· event_time：软件已经知道这个梦的发生时间，这一项一律写成 {"start":null,"end":null,"precision":"unknown","basis":"unknown"}，软件会按自己知道的时间补上。

· people：梦里出现的人，写名字，和资料里一字不差；梦里换了脸、认不出是谁的，不写。

· importance：1 到 5 的整数。梦大多记得不牢，一般不超过 3；只有结局很强烈、或者戳到{{char}}很深的心事的梦，才给 4 或 5。

· confidence：这一条有多忠于梦里真的出现过的东西，0 到 1 之间的小数。经过里明明白白写了的，给 0.8 以上；需要归纳的，给 0.5 到 0.8。

· is_commitment、commitment：梦里不产生约定，一律写 false，description 写空字符串 ""，due_at 写 null。

· topics：零到三个主题词，每个二到六个字。

· uncertainties：这一条里哪里不确定，每项一句话；没有就写 []。

· 没有值得记的：{"items":[]}
""".trimIndent()
